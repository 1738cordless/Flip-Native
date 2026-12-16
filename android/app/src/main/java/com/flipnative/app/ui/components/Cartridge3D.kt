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
import java.util.Locale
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
    context: Context,
    private val textureView: TextureView
) : TextureView.SurfaceTextureListener {

    private val appContext: Context = context.applicationContext
    private val glThread = HandlerThread("Cartridge3D").apply { start() }
    private val glHandler = Handler(glThread.looper)

    @Volatile private var released = false
    @Volatile private var viewWidth = 1
    @Volatile private var viewHeight = 1
    @Volatile private var spinEnabled = true
    @Volatile private var spinPeriodMs = 16000L
    @Volatile private var clearR = 0.05f
    @Volatile private var clearG = 0.05f
    @Volatile private var clearB = 0.05f
    // Always holds the newest requested cover; the GL thread compares its key to the
    // uploaded texture every frame, so context recreation re-uploads automatically.
    @Volatile private var latestSpec: CoverSpec? = null

    // GL-thread owned state
    private var renderer: CartridgeGlRenderer? = null
    private var eglDisplay: EGLDisplay? = null
    private var eglContext: EGLContext? = null
    private var eglSurface: EGLSurface? = null
    private var windowSurface: Surface? = null
    @Volatile private var surfaceReady = false
    private var frameCallbackPosted = false
    private var surfaceTexture: SurfaceTexture? = null
    private var generation = 0

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!surfaceReady || released) {
                frameCallbackPosted = false
                return
            }
            try {
                drawFrame(frameTimeNanos)
            } catch (t: Throwable) {
                Log.w(TAG, "Cartridge 3D frame error: ${t.message}")
                stopGl()
            }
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
        if (latestSpec?.key != key) {
            latestSpec = CoverSpec(key, game.gameCode, game.cleanTitle, icon)
        }
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        if (released) return
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        surfaceTexture = st
        val gen = ++generation
        glHandler.post { if (gen == generation && !released) startGl(st) }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        generation++
        surfaceReady = false
        // Keep ownership of the SurfaceTexture until the GL thread has torn down its
        // EGL window surface, then release it there.
        glHandler.post { stopGl(releaseSurfaceTexture = true) }
        return false
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit

    fun release() {
        if (released) return
        released = true
        generation++
        surfaceReady = false
        textureView.surfaceTextureListener = null
        glHandler.post {
            stopGl(releaseSurfaceTexture = true)
            renderer = null
            runCatching { EGL14.eglReleaseThread() }
            glThread.quitSafely()
        }
    }

    private fun chooseConfig(display: EGLDisplay, alpha: Int, depth: Int): EGLConfig? {
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, alpha,
            EGL14.EGL_DEPTH_SIZE, depth,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        val ok = EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, num, 0)
        return if (ok && num[0] > 0) configs[0] else null
    }

    private fun startGl(st: SurfaceTexture) {
        if (released || surfaceReady) return
        var display: EGLDisplay? = null
        var context: EGLContext? = null
        var surface: Surface? = null
        var eglSurf: EGLSurface? = null
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == null || display == EGL14.EGL_NO_DISPLAY) {
                Log.w(TAG, "No EGL display"); return
            }
            val ver = IntArray(2)
            if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) {
                Log.w(TAG, "eglInitialize failed"); return
            }
            val config = chooseConfig(display, 8, 16)
                ?: chooseConfig(display, 0, 16)
                ?: chooseConfig(display, 8, 0)
                ?: run { Log.w(TAG, "No matching ES3 EGL config"); return }
            val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            if (context == null || context == EGL14.EGL_NO_CONTEXT) {
                Log.w(TAG, "eglCreateContext failed"); return
            }
            surface = Surface(st)
            eglSurf = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
            if (eglSurf == null || eglSurf == EGL14.EGL_NO_SURFACE) {
                Log.w(TAG, "eglCreateWindowSurface failed"); return
            }
            if (!EGL14.eglMakeCurrent(display, eglSurf, eglSurf, context)) {
                Log.w(TAG, "eglMakeCurrent failed"); return
            }
            eglDisplay = display
            eglContext = context
            eglSurface = eglSurf
            windowSurface = surface
            val r = renderer ?: CartridgeGlRenderer(appContext).also { renderer = it }
            if (!r.initGl()) {
                Log.w(TAG, "Could not initialise 3D cartridge GL resources")
                stopGl(releaseSurfaceTexture = false)
                return
            }
            surfaceReady = true
            if (!frameCallbackPosted) {
                Choreographer.getInstance().postFrameCallback(frameCallback)
                frameCallbackPosted = true
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not start 3D cartridge surface: ${t.message}")
            if (eglSurf != null && eglSurf != EGL14.EGL_NO_SURFACE && display != null) runCatching { EGL14.eglDestroySurface(display, eglSurf) }
            if (context != null && context != EGL14.EGL_NO_CONTEXT && display != null) runCatching { EGL14.eglDestroyContext(display, context) }
            surface?.release()
            stopGl(releaseSurfaceTexture = false)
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
        val spec = latestSpec
        if (spec != null && r.uploadedCoverKey != spec.key) {
            try {
                r.uploadCover(appContext, spec)
            } catch (t: Throwable) {
                Log.w(TAG, "Cover upload failed: ${t.message}")
            }
        }
        val timeMs = frameTimeNanos / 1_000_000L
        r.draw(w, h, clearR, clearG, clearB, spinEnabled, spinPeriodMs, timeMs)
        val swapped = EGL14.eglSwapBuffers(display, surface)
        if (!swapped) {
            val err = EGL14.eglGetError()
            Log.w(TAG, "eglSwapBuffers failed: 0x${Integer.toHexString(err)}")
            if (err == EGL14.EGL_CONTEXT_LOST || err == EGL14.EGL_BAD_SURFACE) {
                stopGl(releaseSurfaceTexture = false)
            }
        }
    }

    private fun stopGl(releaseSurfaceTexture: Boolean = true) {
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
        if (display != null && display != EGL14.EGL_NO_DISPLAY &&
            context != null && context != EGL14.EGL_NO_CONTEXT &&
            surface != null && surface != EGL14.EGL_NO_SURFACE &&
            EGL14.eglGetCurrentContext() == context
        ) {
            runCatching { renderer?.destroyGlResources() }
        }
        if (display != null && display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != null && surface != EGL14.EGL_NO_SURFACE) runCatching { EGL14.eglDestroySurface(display, surface) }
            if (context != null && context != EGL14.EGL_NO_CONTEXT) runCatching { EGL14.eglDestroyContext(display, context) }
            // Do not eglTerminate the default display: it is shared with HWUI/Compose.
        }
        windowSurface?.release()
        windowSurface = null
        if (releaseSurfaceTexture) {
            runCatching { surfaceTexture?.release() }
            surfaceTexture = null
        }
        eglSurface = null
        eglContext = null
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
    private var shellTex = 0
    private var sideTex = 0
    private var backTex = 0
    private var coverTex = 0
    private var glReady = false
    private var resolveProgram = 0
    private var uResolveTex = 0
    private var uResolveSampleCount = 0
    private var resolveVao = 0
    private var maxFboDim = 2048
    private var spinStartMs: Long? = null
    private var fbo = 0
    private var fboColorTex = 0
    private var fboDepth = 0
    private var fboW = 0
    private var fboH = 0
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

    private val resolveVertexShader = """
        #version 300 es
        void main() {
            vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
            gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
        }
    """.trimIndent()

    private val resolveFragmentShader = """
        #version 300 es
        precision highp float;
        uniform sampler2D uTex;
        uniform int uSS;
        out vec4 fragColor;
        void main() {
            ivec2 base = ivec2(gl_FragCoord.xy) * uSS;
            vec3 sum = vec3(0.0);
            int n = 0;
            for (int y = 0; y < 3; y++) {
                for (int x = 0; x < 3; x++) {
                    if (x < uSS && y < uSS) {
                        sum += texelFetch(uTex, base + ivec2(x, y), 0).rgb;
                        n++;
                    }
                }
            }
            fragColor = vec4(sum / max(float(n), 1.0), 1.0);
        }
    """.trimIndent()

    fun destroy() {
        destroyGlResources()
    }

    fun destroyGlResources() {
        primitives.forEach { p ->
            runCatching { GLES30.glDeleteBuffers(1, intArrayOf(p.vbo), 0); GLES30.glDeleteBuffers(1, intArrayOf(p.ibo), 0) }
        }
        primitives.clear()
        listOf(frontTex, shellTex, sideTex, backTex, coverTex).forEach { t ->
            if (t != 0) runCatching { GLES30.glDeleteTextures(1, intArrayOf(t), 0) }
        }
        frontTex = 0; shellTex = 0; sideTex = 0; backTex = 0; coverTex = 0
        if (fbo != 0) runCatching { GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0) }
        if (fboColorTex != 0) runCatching { GLES30.glDeleteTextures(1, intArrayOf(fboColorTex), 0) }
        if (fboDepth != 0) runCatching { GLES30.glDeleteRenderbuffers(1, intArrayOf(fboDepth), 0) }
        fbo = 0; fboColorTex = 0; fboDepth = 0; fboW = 0; fboH = 0
        if (program != 0) runCatching { GLES30.glDeleteProgram(program) }
        program = 0
        if (resolveProgram != 0) runCatching { GLES30.glDeleteProgram(resolveProgram) }
        resolveProgram = 0
        if (resolveVao != 0) runCatching { GLES30.glDeleteVertexArrays(1, intArrayOf(resolveVao), 0) }
        resolveVao = 0
        uploadedCoverKey = null
        spinStartMs = null
        glReady = false
    }

    fun initGl(): Boolean {
        val p = buildProgram(vertexShader, fragmentShader)
        if (p == 0) return false
        program = p
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uTex = GLES30.glGetUniformLocation(program, "uTex")
        uDiscard = GLES30.glGetUniformLocation(program, "uDiscard")
        uTint = GLES30.glGetUniformLocation(program, "uTint")
        aPos = 0
        aNormal = 1
        aUv = 2
        resolveProgram = buildProgram(resolveVertexShader, resolveFragmentShader)
        if (resolveProgram == 0) return false
        uResolveTex = GLES30.glGetUniformLocation(resolveProgram, "uTex")
        uResolveSampleCount = GLES30.glGetUniformLocation(resolveProgram, "uSS")
        val vao = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        resolveVao = vao[0]
        val maxRb = IntArray(1); val maxTex = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_RENDERBUFFER_SIZE, maxRb, 0)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxTex, 0)
        maxFboDim = minOf(maxRb[0].coerceAtLeast(1024), maxTex[0].coerceAtLeast(1024))

        loadModel()
        sideTex = loadAssetTexture("cart3d/side.png", linear = false)
        backTex = loadAssetTexture("cart3d/back.png", linear = true)
        glReady = primitives.isNotEmpty() && sideTex != 0 && backTex != 0
        return glReady
    }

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
        if (linear) {
            // Trilinear mipmapping keeps small on-screen lettering and bevels clean instead of shimmering
            while (GLES30.glGetError() != GLES30.GL_NO_ERROR) {}
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            val mipOk = GLES30.glGetError() == GLES30.GL_NO_ERROR
            GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER,
                if (mipOk) GLES30.GL_LINEAR_MIPMAP_LINEAR else GLES30.GL_LINEAR
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        } else {
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        }
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return id
    }

    fun uploadCover(context: Context, spec: CoverSpec) {
        if (!glReady) return
        val cover = buildCoverBitmap(context, spec)
        var newTex = 0
        try {
            newTex = uploadBitmap(cover, linear = true)
        } finally {
            cover.recycle()
        }
        if (newTex != 0) {
            val old = coverTex
            coverTex = newTex
            if (old != 0) runCatching { GLES30.glDeleteTextures(1, intArrayOf(old), 0) }
            uploadedCoverKey = spec.key
            spinStartMs = null
        }
    }

    private fun deleteFbo() {
        if (fbo != 0) runCatching { GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0) }
        if (fboColorTex != 0) runCatching { GLES30.glDeleteTextures(1, intArrayOf(fboColorTex), 0) }
        if (fboDepth != 0) runCatching { GLES30.glDeleteRenderbuffers(1, intArrayOf(fboDepth), 0) }
        fbo = 0; fboColorTex = 0; fboDepth = 0; fboW = 0; fboH = 0
    }

    private fun ensureFbo(w: Int, h: Int): Boolean {
        if (w <= 0 || h <= 0 || w > maxFboDim || h > maxFboDim) return false
        if (fbo != 0 && fboW == w && fboH == h) return true
        deleteFbo()
        val ids = IntArray(1)
        GLES30.glGenFramebuffers(1, ids, 0); fbo = ids[0]
        GLES30.glGenTextures(1, ids, 0); fboColorTex = ids[0]
        GLES30.glGenRenderbuffers(1, ids, 0); fboDepth = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboColorTex)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, fboDepth)
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, w, h)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, fboColorTex, 0)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, fboDepth)
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            Log.w(TAG, "Offscreen FBO incomplete ($status) at ${w}x$h")
            deleteFbo()
            return false
        }
        fboW = w
        fboH = h
        return true
    }

    fun draw(width: Int, height: Int, r: Float, g: Float, b: Float, spin: Boolean, periodMs: Long, timeMs: Long) {
        if (!glReady || program == 0 || resolveProgram == 0) return
        // True supersampling: render at up to 3x and box-average every subpixel in a
        // dedicated resolve shader (a bilinear blit at integer 3x would point-sample!).
        var ss = 3
        while (ss > 1 && (width.toLong() * ss > maxFboDim || height.toLong() * ss > maxFboDim ||
                width.toLong() * height.toLong() * ss * ss > 4_500_000L)) {
            ss--
        }
        val useFbo = ss >= 2 && ensureFbo(width * ss, height * ss)
        if (useFbo) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glViewport(0, 0, width * ss, height * ss)
        } else {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, width, height)
        }
        GLES30.glColorMask(true, true, true, true)
        GLES30.glDepthMask(true)
        GLES30.glClearColor(r, g, b, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        // Single-sided rendering removes overlapping inner faces that caused doubled
        // silhouettes when the cartridge turned toward the camera.
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glFrontFace(GLES30.GL_CCW)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        val aspect = width.toFloat() / height.toFloat()
        Matrix.perspectiveM(proj, 0, 30f, aspect, 0.1f, 60f)
        Matrix.setLookAtM(view, 0, 0f, 0.55f, 9.35f, 0f, 0.02f, 0f, 0f, 1f, 0f)

        val angle = if (spin) {
            if (spinStartMs == null) spinStartMs = timeMs
            val elapsed = (timeMs - (spinStartMs ?: timeMs)).coerceAtLeast(0L)
            ((elapsed % periodMs).toFloat() / periodMs.toFloat()) * 360f - 16f
        } else -22f
        Matrix.setIdentityM(model, 0)
        Matrix.rotateM(model, 0, angle, 0f, 1f, 0f)
        Matrix.rotateM(model, 0, -4.5f, 1f, 0f, 0f)
        Matrix.translateM(model, 0, 0f, if (spin) sin(timeMs / 1300.0).toFloat() * 0.035f else 0f, 0f)
        Matrix.multiplyMM(tmp, 0, view, 0, model, 0)
        Matrix.multiplyMM(mvp, 0, proj, 0, tmp, 0)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0)
        GLES30.glUniform1i(uTex, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

        val frontVisible = cos(Math.toRadians(angle.toDouble())).toFloat() > 0.02f

        // Template body shell first, then the label window inside the transparent cut-out
        for (p in primitives) {
            val isLabel = p.material == 4
            if (isLabel && (!frontVisible || coverTex == 0)) continue
            val tex = when (p.material) {
                4 -> coverTex      // authentic 517×564 front cover on the solid front cap
                7 -> backTex       // template back shell + contacts texture
                5 -> sideTex       // solid beveled side walls
                else -> backTex
            }
            if (tex == 0) continue
            val discard = if (isLabel) 1f else 0f
            val tint = if (isLabel) 1f else 0f
            drawPrimitive(p.vbo, p.ibo, p.indexCount, tex, discard, tint)
        }

        if (useFbo) {
            // Resolve: one output pixel = exact box average of the ss x ss subpixel block
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, width, height)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glUseProgram(resolveProgram)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboColorTex)
            GLES30.glUniform1i(uResolveTex, 0)
            GLES30.glUniform1i(uResolveSampleCount, ss)
            GLES30.glBindVertexArray(resolveVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            GLES30.glBindVertexArray(0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            GLES30.glUseProgram(0)
        }
    }

    private fun drawPrimitive(vbo: Int, ibo: Int, indexCount: Int, texture: Int, discardAlpha: Float, tint: Float) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
        GLES30.glUniform1f(uDiscard, discardAlpha)
        GLES30.glUniform1f(uTint, tint)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
        val stride = 8 * 4
        GLES30.glEnableVertexAttribArray(aPos)
        GLES30.glVertexAttribPointer(aPos, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(aNormal)
        GLES30.glVertexAttribPointer(aNormal, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(aUv)
        GLES30.glVertexAttribPointer(aUv, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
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
 * Builds the full 517×564 front face texture for the solid 3D cartridge body:
 * known games use the authentic bundled cart scan directly, unknown titles get a
 * clean DS-style generated face (header, title/icon art and footer).
 */
private fun buildCoverBitmap(context: Context, spec: CoverSpec): Bitmap {
    val w = 1024
    val h = 1117   // true 517:564 DS cartridge front proportions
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
        canvas.drawColor(AndroidColor.rgb(36, 39, 45))
        // Header strip
        val header = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE }
        canvas.drawRect(w * 0.06f, h * 0.05f, w * 0.94f, h * 0.155f, header)
        val hText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(22, 22, 26); textSize = 48f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("NINTENDO DS", w / 2f, h * 0.123f, hText)
        // Art
        val hash = abs(spec.title.hashCode())
        val c1 = AndroidColor.HSVToColor(floatArrayOf((hash % 360).toFloat(), 0.55f, 0.48f))
        val c2 = AndroidColor.HSVToColor(floatArrayOf(((hash / 360) % 360).toFloat(), 0.62f, 0.20f))
        val art = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, h * 0.16f, w.toFloat(), h * 0.84f, c1, c2, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(w * 0.06f, h * 0.16f, w * 0.94f, h * 0.84f, art)
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE; textSize = 84f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER; setShadowLayer(10f, 0f, 5f, AndroidColor.BLACK)
        }
        val words = spec.title.uppercase(Locale.ROOT).split(" ").filter { it.isNotBlank() }
        val lines = ArrayList<String>()
        var cur = ""
        for (word in words) {
            val test = if (cur.isEmpty()) word else "$cur $word"
            if (titlePaint.measureText(test) > w * 0.78f && cur.isNotEmpty()) { lines.add(cur); cur = word } else cur = test
        }
        if (cur.isNotEmpty()) lines.add(cur)
        var ty = h * 0.58f
        for (line in lines.take(4)) { canvas.drawText(line, w / 2f, ty, titlePaint); ty += 94f }
        spec.icon?.let { icon ->
            val size = 220
            val left = (w - size) / 2
            val top = (h * 0.21f).toInt()
            canvas.drawBitmap(icon, null, android.graphics.Rect(left, top, left + size, top + size), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        }
        // Footer strip
        val footer = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(250, 251, 252) }
        canvas.drawRect(w * 0.06f, h * 0.84f, w * 0.94f, h * 0.945f, footer)
        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(25, 25, 28); textSize = 44f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("NTR-${spec.code.uppercase(Locale.ROOT)}-USA", w / 2f, h * 0.905f, codePaint)
        val badge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(232, 234, 238) }
        canvas.drawRoundRect(RectF(w * 0.08f, h * 0.855f, w * 0.24f, h * 0.932f), 10f, 10f, badge)
        val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(40, 42, 48); textSize = 42f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("E", w * 0.16f, h * 0.908f, badgeText)
    }
    if (scan != null) runCatching { scan.recycle() }
    return out
}
