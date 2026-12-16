package com.flipnative.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLExt
import android.opengl.GLES20
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.viewinterop.AndroidView
import com.flipnative.app.model.GameEntry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private const val TAG = "Cartridge3D"

/**
 * Real 3D Nintendo DS cartridge renderer.
 *
 * Uses the LittleNGVFX DS cartridge glTF template (body, bevel, contacts and back shell)
 * preprocessed into `assets/cart3d/cart_model.bin`, and replaces the front face with the
 * same authentic 517×564 cartridge cover the rest of Flip Native already uses.
 */
@Composable
fun Cartridge3D(
    game: GameEntry,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    spin: Boolean = true,
    spinPeriodMs: Long = 16000L
) {
    val hostState = remember { arrayOfNulls<CartridgeRenderHost>(1) }
    DisposableEffect(Unit) {
        onDispose {
            hostState[0]?.release()
            hostState[0] = null
        }
    }
    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val textureView = TextureView(ctx).apply { isOpaque = true }
                val host = CartridgeRenderHost(ctx, textureView)
                hostState[0] = host
                host.update(game, backgroundColor, spin, spinPeriodMs)
                textureView
            },
            update = { _ ->
                hostState[0]?.update(game, backgroundColor, spin, spinPeriodMs)
            }
        )
    }
}

private data class CoverSpec(
    val key: String,
    val code: String,
    val title: String,
    val icon: Bitmap?
)

private class CartridgeRenderHost(
    private val appContext: Context,
    private val textureView: TextureView
) : TextureView.SurfaceTextureListener {

    private val glThread = HandlerThread("Cartridge3D").apply { start() }
    private val glHandler = Handler(glThread.looper)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var released = false
    @Volatile private var viewWidth = 1
    @Volatile private var viewHeight = 1
    @Volatile private var spinEnabled = true
    @Volatile private var spinPeriodMs = 16000L
    @Volatile private var clearR = 0.05f
    @Volatile private var clearG = 0.05f
    @Volatile private var clearB = 0.05f
    @Volatile private var pendingCover: CoverSpec? = null

    // GL-thread owned state
    private var renderer: CartridgeGlRenderer? = null
    private var eglDisplay: EGLDisplay? = null
    private var eglContext: EGLContext? = null
    private var eglSurface: EGLSurface? = null
    private var eglConfig: EGLConfig? = null
    private var windowSurface: Surface? = null
    private var surfaceReady = false
    private var frameCallbackPosted = false
    private var surfaceTexture: SurfaceTexture? = null

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!surfaceReady || released) {
                frameCallbackPosted = false
                return
            }
            drawFrame(frameTimeNanos)
            if (surfaceReady && !released) {
                Choreographer.getInstance().postFrameCallback(this)
                frameCallbackPosted = true
            } else {
                frameCallbackPosted = false
            }
        }
    }

    init {
        textureView.isOpaque = true
        textureView.surfaceTextureListener = this
    }

    fun update(game: GameEntry, background: Color, spin: Boolean, periodMs: Long) {
        clearR = background.red
        clearG = background.green
        clearB = background.blue
        spinEnabled = spin
        spinPeriodMs = periodMs.coerceAtLeast(4000L)
        val icon = game.icon
        val key = "${game.id}|${game.gameCode}|${game.cleanTitle}|${game.sizeBytes}|${game.isBuilt}"
        val spec = CoverSpec(key, game.gameCode, game.cleanTitle, icon)
        if (pendingCover?.key != key) pendingCover = spec
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        if (released) return
        viewWidth = width
        viewHeight = height
        surfaceTexture = st
        glHandler.post { startGl(st, width, height) }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
        viewWidth = width
        viewHeight = height
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        surfaceReady = false
        glHandler.post { stopGl() }
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit

    fun release() {
        if (released) return
        released = true
        surfaceReady = false
        glHandler.post {
            stopGl()
            renderer?.destroy()
            renderer = null
            glThread.quitSafely()
        }
    }

    private fun startGl(st: SurfaceTexture, width: Int, height: Int) {
        if (released || surfaceReady) return
        try {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return
            val ver = IntArray(2)
            if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) return
            val configAttribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16,
                EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] <= 0) return
            val config = configs[0] ?: return
            val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            if (context == null || context == EGL14.EGL_NO_CONTEXT) return
            val surface = Surface(st)
            val eglSurf = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
            if (eglSurf == null || eglSurf == EGL14.EGL_NO_SURFACE) {
                surface.release(); EGL14.eglDestroyContext(display, context); return
            }
            if (!EGL14.eglMakeCurrent(display, eglSurf, eglSurf, context)) {
                EGL14.eglDestroySurface(display, eglSurf); surface.release(); EGL14.eglDestroyContext(display, context); return
            }
            eglDisplay = display
            eglConfig = config
            eglContext = context
            eglSurface = eglSurf
            windowSurface = surface
            if (renderer == null) renderer = CartridgeGlRenderer(appContext)
            renderer?.destroyGlResources()
            renderer?.initGl()
            surfaceReady = true
            viewWidth = width.coerceAtLeast(1)
            viewHeight = height.coerceAtLeast(1)
            if (!frameCallbackPosted) {
                Choreographer.getInstance().postFrameCallback(frameCallback)
                frameCallbackPosted = true
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not start 3D cartridge surface: ${t.message}")
            stopGl()
        }
    }

    private fun drawFrame(frameTimeNanos: Long) {
        val r = renderer ?: return
        val display = eglDisplay ?: return
        val surface = eglSurface ?: return
        val context = eglContext ?: return
        if (EGL14.eglGetCurrentContext() != context || EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW) != surface) {
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return
        }
        val w = viewWidth.coerceAtLeast(1)
        val h = viewHeight.coerceAtLeast(1)
        // Apply a pending cover swap on the GL thread
        pendingCover?.let { spec ->
            if (r.uploadedCoverKey != spec.key) {
                r.uploadCover(context = appContext, spec = spec)
                pendingCover = null
            } else {
                pendingCover = null
            }
        }
        r.draw(w, h, clearR, clearG, clearB, spinEnabled, spinPeriodMs)
        EGL14.eglSwapBuffers(display, surface)
    }

    private fun stopGl() {
        surfaceReady = false
        try {
            if (frameCallbackPosted) {
                Choreographer.getInstance().removeFrameCallback(frameCallback)
                frameCallbackPosted = false
            }
        } catch (_: Throwable) {}
        val display = eglDisplay
        val surface = eglSurface
        val context = eglContext
        if (display != null && display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != null && surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (context != null && context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
        windowSurface?.release()
        windowSurface = null
        surfaceTexture = null
        eglSurface = null
        eglContext = null
        eglConfig = null
        eglDisplay = null
    }
}

private class GpuPrimitive(
    val material: Int,
    val vbo: Int,
    val ibo: Int,
    val indexCount: Int
)

private class CartridgeGlRenderer(private val appContext: Context) {
    private var program = 0
    private var uMvp = 0
    private var uModel = 0
    private var uTex = 0
    private var uDiscard = 0
    private var uTint = 0
    private var aPos = 0
    private var aNormal = 0
    private var aUv = 0

    private val primitives = ArrayList<GpuPrimitive>()
    private var frontTex = 0
    private var backTex = 0
    private var trimTex = 0
    private var coverTex = 0
    private var coverVbo = 0
    private var coverIbo = 0
    private var glReady = false
    var uploadedCoverKey: String? = null

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private val tmp = FloatArray(16)

    private val vertexShader = """
        #version 300 es
        precision highp float;
        layout(location = 0) in vec3 aPos;
        layout(location = 1) in vec3 aNormal;
        layout(location = 2) in vec2 aUv;
        uniform mat4 uMvp;
        uniform mat4 uModel;
        out vec3 vNormal;
        out vec2 vUv;
        void main() {
            gl_Position = uMvp * vec4(aPos, 1.0);
            vNormal = (uModel * vec4(aNormal, 0.0)).xyz;
            vUv = aUv;
        }
    """.trimIndent()

    private val fragmentShader = """
        #version 300 es
        precision highp float;
        in vec3 vNormal;
        in vec2 vUv;
        uniform sampler2D uTex;
        uniform float uDiscard;
        uniform float uTint;
        out vec4 fragColor;
        void main() {
            vec4 texel = texture(uTex, vUv);
            if (uDiscard > 0.5 && texel.a < 0.04) discard;
            vec3 n = normalize(vNormal);
            vec3 lightA = normalize(vec3(0.28, 0.62, 0.73));
            float diff = abs(dot(n, lightA));
            float shade = mix(0.70 + 0.34 * diff, 0.90 + 0.16 * diff, uTint);
            // subtle cool rim so the plastic edges read three-dimensional
            float rim = pow(1.0 - abs(n.z), 2.0) * 0.10;
            vec3 col = texel.rgb * shade + vec3(0.55, 0.72, 0.95) * rim;
            fragColor = vec4(col, texel.a);
        }
    """.trimIndent()

    fun destroy() {
        destroyGlResources()
    }

    fun destroyGlResources() {
        if (!glReady) { primitives.clear(); return }
        primitives.forEach { p ->
            runCatching { GLES30.glDeleteBuffers(1, intArrayOf(p.vbo), 0); GLES30.glDeleteBuffers(1, intArrayOf(p.ibo), 0) }
        }
        primitives.clear()
        listOf(frontTex, backTex, trimTex, coverTex).forEach { t ->
            if (t != 0) runCatching { GLES30.glDeleteTextures(1, intArrayOf(t), 0) }
        }
        frontTex = 0; backTex = 0; trimTex = 0; coverTex = 0
        if (coverVbo != 0) runCatching { GLES30.glDeleteBuffers(1, intArrayOf(coverVbo), 0) }
        if (coverIbo != 0) runCatching { GLES30.glDeleteBuffers(1, intArrayOf(coverIbo), 0) }
        coverVbo = 0; coverIbo = 0
        if (program != 0) runCatching { GLES30.glDeleteProgram(program) }
        program = 0
        uploadedCoverKey = null
        glReady = false
    }

    fun initGl() {
        program = buildProgram(vertexShader, fragmentShader)
        if (program == 0) return
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uTex = GLES30.glGetUniformLocation(program, "uTex")
        uDiscard = GLES30.glGetUniformLocation(program, "uDiscard")
        uTint = GLES30.glGetUniformLocation(program, "uTint")
        aPos = 0
        aNormal = 1
        aUv = 2

        loadModel()
        frontTex = loadAssetTexture("cart3d/front.png", linear = true)
        backTex = loadAssetTexture("cart3d/back.png", linear = true)
        trimTex = loadAssetTexture("cart3d/trim.png", linear = false)

        // Cover quad buffers (dynamic positions fixed once)
        val buf = ByteBuffer.allocateDirect(4 * 8 * 4).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val idx = ByteBuffer.allocateDirect(6 * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val vboIds = IntArray(1)
        val iboIds = IntArray(1)
        GLES30.glGenBuffers(1, vboIds, 0); GLES30.glGenBuffers(1, iboIds, 0)
        coverVbo = vboIds[0]; coverIbo = iboIds[0]
        coverIndexBuffer = idx
        glReady = true
    }

    private var coverIndexBuffer: ShortBuffer? = null

    private fun loadModel() {
        val bytes = runCatching { appContext.assets.open("cart3d/cart_model.bin").use { it.readBytes() } }.getOrNull() ?: return
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(4); bb.get(magic)
        if (String(magic) != "FN3D") return
        val version = bb.getInt(); val primCount = bb.getInt()
        if (version != 1) return
        repeat(primCount) {
            val material = bb.getInt()
            val vertexCount = bb.getInt()
            val indexCount = bb.getInt()
            val vertexBytes = ByteArray(vertexCount * 8 * 4)
            bb.get(vertexBytes)
            val indexBytes = ByteArray(indexCount * 2)
            bb.get(indexBytes)
            val vboIds = IntArray(1); val iboIds = IntArray(1)
            GLES30.glGenBuffers(1, vboIds, 0); GLES30.glGenBuffers(1, iboIds, 0)
            val vb = ByteBuffer.allocateDirect(vertexBytes.size).order(ByteOrder.LITTLE_ENDIAN)
            vb.put(vertexBytes); vb.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboIds[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertexBytes.size, vb, GLES30.GL_STATIC_DRAW)
            val ib = ByteBuffer.allocateDirect(indexBytes.size).order(ByteOrder.LITTLE_ENDIAN)
            ib.put(indexBytes); ib.position(0)
            GLES30.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, iboIds[0])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indexBytes.size, ib, GLES30.GL_STATIC_DRAW)
            primitives.add(GpuPrimitive(material, vboIds[0], iboIds[0], indexCount))
        }
    }

    private fun loadAssetTexture(path: String, linear: Boolean): Int {
        val bmp = runCatching { appContext.assets.open(path).use { BitmapFactory.decodeStream(it) } }.getOrNull() ?: return 0
        val tex = uploadBitmap(bmp, linear)
        bmp.recycle()
        return tex
    }

    private fun uploadBitmap(bmp: Bitmap, linear: Boolean): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val id = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        val filter = if (linear) GLES30.GL_LINEAR else GLES30.GL_NEAREST
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, filter)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, filter)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return id
    }

    fun uploadCover(context: Context, spec: CoverSpec) {
        if (!glReady) return
        val cover = buildCoverBitmap(context, spec)
        if (coverTex != 0) GLES30.glDeleteTextures(1, intArrayOf(coverTex), 0)
        coverTex = uploadBitmap(cover, linear = true)
        cover.recycle()
        uploadedCoverKey = spec.key
        updateCoverQuadGeometry()
    }

    private fun updateCoverQuadGeometry() {
        // Cover fills the DS cartridge front face with true 517×564 proportions, gently
        // inset inside the 3D shell bevel so the plastic edge stays visible when spinning.
        val height = 3.94f
        val width = height * (517f / 564f)
        val halfW = width / 2f
        val halfH = height / 2f
        val z = 0.151f + 0.022f
        val data = floatArrayOf(
            -halfW, halfH, z, 0f, 0f, 1f, 0f, 0f,
            halfW, halfH, z, 0f, 0f, 1f, 1f, 0f,
            -halfW, -halfH, z, 0f, 0f, 1f, 0f, 1f,
            halfW, -halfH, z, 0f, 0f, 1f, 1f, 1f
        )
        val vb = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        vb.put(data); vb.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, coverVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, vb, GLES30.GL_STATIC_DRAW)
        val indices = shortArrayOf(0, 1, 2, 2, 1, 3)
        val ib = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        ib.put(indices); ib.position(0)
        GLES30.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, coverIbo)
        GLES30.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, ib, GLES30.GL_STATIC_DRAW)
    }

    fun draw(width: Int, height: Int, r: Float, g: Float, b: Float, spin: Boolean, periodMs: Long) {
        if (!glReady || program == 0) return
        GLES30.glViewport(0, 0, width, height)
        GLES30.glClearColor(r, g, b, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        // Projection + a slightly raised camera so the cartridge thickness reads in 3D
        val aspect = width.toFloat() / height.toFloat()
        Matrix.perspectiveM(proj, 0, 30f, aspect, 0.1f, 60f)
        Matrix.setLookAtM(view, 0, 0f, 0.55f, 9.35f, 0f, 0.02f, 0f, 0f, 1f, 0f)

        val timeMs = System.currentTimeMillis()
        val angle = if (spin) {
            ((timeMs % periodMs).toFloat() / periodMs.toFloat()) * 360f - 16f
        } else -22f
        Matrix.setIdentityM(model, 0)
        Matrix.rotateM(model, 0, angle, 0f, 1f, 0f)
        Matrix.rotateM(model, 0, -4.5f, 1f, 0f, 0f)
        // tiny gentle bob so the spin feels alive
        Matrix.translateM(model, 0, 0f, if (spin) sin(timeMs / 1300.0).toFloat() * 0.035f else 0f, 0f)
        Matrix.multiplyMM(tmp, 0, view, 0, model, 0)
        Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0)
        GLES30.glUniform1i(uTex, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

        // Draw opaque body pieces first
        for (p in primitives) {
            val tex = when (p.material) {
                0 -> frontTex
                1, 2 -> backTex
                3 -> trimTex
                else -> backTex
            }
            if (tex == 0) continue
            val discard = if (p.material == 0) 1f else 0f
            val tint = if (p.material == 2) 1f else 0f
            drawPrimitive(p.vbo, p.ibo, p.indexCount, tex, discard, tint)
        }

        // Draw the authentic cover face last, slightly proud of the shell.
        // Only when the front is turned toward the camera, so the real back shell
        // with its contacts is visible for the second half of the spin.
        val frontVisible = cos(Math.toRadians(angle.toDouble())).toFloat() > 0.02f
        if (coverTex != 0 && coverVbo != 0 && frontVisible) {
            drawPrimitive(coverVbo, coverIbo, 6, coverTex, 0f, 1f, forceOpaque = false)
        }
    }

    private fun drawPrimitive(vbo: Int, ibo: Int, indexCount: Int, texture: Int, discardAlpha: Float, tint: Float, forceOpaque: Boolean = false) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glUniform1f(uDiscard, discardAlpha)
        GLES30.glUniform1f(uTint, tint)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        val stride = 8 * 4
        GLES30.glEnableVertexAttribArray(aPos)
        GLES30.glVertexAttribPointer(aPos, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(aNormal)
        GLES30.glVertexAttribPointer(aNormal, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(aUv)
        GLES30.glVertexAttribPointer(aUv, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
        GLES30.glDepthMask(!(discardAlpha > 0.5f && false))
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glDisableVertexAttribArray(aPos)
        GLES30.glDisableVertexAttribArray(aNormal)
        GLES30.glDisableVertexAttribArray(aUv)
    }

    private fun buildProgram(vs: String, fs: String): Int {
        val v = compileShader(GLES30.GL_VERTEX_SHADER, vs)
        val f = compileShader(GLES30.GL_FRAGMENT_SHADER, fs)
        if (v == 0 || f == 0) return 0
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, v)
        GLES30.glAttachShader(p, f)
        GLES30.glLinkProgram(p)
        val status = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
        if (status[0] == 0) {
            Log.w(TAG, "Program link failed: ${GLES30.glGetProgramInfoLog(p)}")
            GLES30.glDeleteProgram(p)
            return 0
        }
        return p
    }

    private fun compileShader(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val status = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.w(TAG, "Shader compile failed: ${GLES30.glGetShaderInfoLog(s)}")
            GLES30.glDeleteShader(s)
            return 0
        }
        return s
    }
}

/**
 * Builds the authentic 517×564 front cover texture:
 *  - known games: crops the label sticker from the bundled cart scan (or user override)
 *    and rounds the cartridge silhouette corners with alpha.
 *  - unknown games: draws a clean DS-style placeholder label from the title and ROM icon.
 */
private fun buildCoverBitmap(context: Context, spec: CoverSpec): Bitmap {
    val w = 517
    val h = 564
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val scan = runCatching { loadCartScan(context, spec.code, spec.title) }.getOrNull()
    if (scan != null) {
        val src = android.graphics.Rect(0, 0, scan.width, scan.height)
        val dst = android.graphics.Rect(0, 0, w, h)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(scan, src, dst, paint)
    } else {
        // Shell
        val shell = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(37, 41, 48) }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), shell)
        val hash = abs(spec.title.hashCode())
        val hues = floatArrayOf((hash % 360).toFloat(), ((hash / 360) % 360).toFloat())
        android.graphics.Color.HSVToColor(floatArrayOf(hues[0], 0.55f, 0.42f))
        val c1 = AndroidColor.HSVToColor(floatArrayOf(hues[0], 0.55f, 0.48f))
        val c2 = AndroidColor.HSVToColor(floatArrayOf(hues[1], 0.62f, 0.20f))
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(38f, 60f, 480f, 520f, c1, c2, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(RectF(34f, 36f, w - 34f, h - 30f), 18f, 18f, label)
        // Header strip
        val header = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE }
        canvas.drawRoundRect(RectF(34f, 36f, w - 34f, 96f), 18f, 18f, header)
        val hText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(22, 22, 26); textSize = 30f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("NINTENDO DS", w / 2f, 78f, hText)
        // Title
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE; textSize = 44f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER; setShadowLayer(6f, 0f, 3f, AndroidColor.BLACK)
        }
        val words = spec.title.uppercase().split(" ").filter { it.isNotBlank() }
        val lines = ArrayList<String>()
        var cur = ""
        for (word in words) {
            val test = if (cur.isEmpty()) word else "$cur $word"
            if (titlePaint.measureText(test) > w - 110f && cur.isNotEmpty()) {
                lines.add(cur); cur = word
            } else cur = test
        }
        if (cur.isNotEmpty()) lines.add(cur)
        var ty = 300f
        for (line in lines.take(4)) {
            canvas.drawText(line, w / 2f, ty, titlePaint)
            ty += 52f
        }
        // Footer strip
        val footer = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE }
        canvas.drawRoundRect(RectF(34f, h - 88f, w - 34f, h - 30f), 14f, 14f, footer)
        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(25, 25, 28); textSize = 24f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("NTR-${spec.code.uppercase()}-USA", w / 2f, h - 48f, codePaint)
        // ROM icon near center if present
        spec.icon?.let { icon ->
            val size = 132
            val left = (w - size) / 2
            val top = 142
            val r = android.graphics.Rect(left, top, left + size, top + size)
            val ip = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(icon, null, r, ip)
        }
    }

    // Round the cartridge silhouette corners (small top corners, larger bottom-left like DS shell)
    val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    val path = Path()
    val radii = floatArrayOf(22f, 22f, 22f, 22f, 22f, 22f, 42f, 42f)
    path.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), radii, Path.Direction.CW)
    canvas.drawPath(path, maskPaint)
    return out
}
