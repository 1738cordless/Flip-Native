package com.flipnative.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import com.flipnative.app.R
import com.flipnative.app.data.ArtworkManager
import com.flipnative.app.model.GameEntry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

private const val TAG = "Cartridge3D"

/**
 * Photorealistic 3D Nintendo DS / DSi Game Card renderer (OpenGL ES 3.0).
 *
 * Renders the authentic sculpted Nintendo DS cartridge mesh (`assets/cart3d/cart_model.bin`, FNC2):
 *  - Prim 0 (353 tris): 3D front plastic bezel with physical cutout pocket, bottom-left chamfer & side walls
 *  - Prim 1 (942 tris): 3D sculpted back shell with 18 real recessed contact-pin guard fins & latch notch
 *  - Prim 2 (34 tris):  Recessed metallic gold PCB contact pins behind the plastic guard fins (Cook-Torrance PBR)
 *  - Prim 3 (30 tris):  Embossed clearcoat "NINTENDO DS™" header banner
 *  - Prim 4 (2 tris):   Recessed per-game artwork sticker tucked inside the 3D bezel pocket
 *
 * Features true alpha-transparent EGL rendering with 3×3 SSAA resolve, 3-point studio PBR lighting +
 * clearcoat + metallic reflections, DSi obsidian-black vs DS charcoal plastic differentiation,
 * zero artificial background bloom, and optional 360° interactive touch-drag inspection.
 *
 * Bloom/halo note: the fragment shader is deliberately exposure-tamed (ACES gain 1.18, roughness-aware
 * environment Fresnel, softer rim/softbox energy) so highlights no longer clip to pure white along the
 * spinning silhouette. Loading screens should also render OPAQUE (`transparent = false`,
 * `backgroundColor` == screen background) so the 3D layer is never alpha-composited: that fully
 * removes any edge halo/bloom around the cartridge while it spins.
 */
@Composable
fun Cartridge3D(
    game: GameEntry,
    backgroundColor: Color = Color.Transparent,
    modifier: Modifier = Modifier,
    spin: Boolean = true,
    spinPeriodMs: Long = 14000L,
    transparent: Boolean = true,
    interactive: Boolean = false,
    artworkRevision: Int = 0
) {
    val hostState = remember { arrayOfNulls<CartridgeRenderHost>(1) }
    DisposableEffect(Unit) {
        onDispose {
            hostState[0]?.release()
            hostState[0] = null
        }
    }
    val dragMod = if (interactive) {
        Modifier.pointerInput(game.id) {
            detectDragGestures(
                onDragEnd = { hostState[0]?.endDrag() },
                onDragCancel = { hostState[0]?.endDrag() }
            ) { change, dragAmount ->
                change.consume()
                hostState[0]?.onDrag(dragAmount.x, dragAmount.y)
            }
        }
    } else Modifier

    Box(modifier = modifier.then(dragMod)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val textureView = TextureView(ctx).apply { isOpaque = !transparent }
                val host = CartridgeRenderHost(ctx, textureView, transparent)
                hostState[0] = host
                host.update(game, backgroundColor, spin, spinPeriodMs, artworkRevision)
                textureView
            },
            update = { tv ->
                if (tv.isOpaque == transparent) tv.isOpaque = !transparent
                hostState[0]?.update(game, backgroundColor, spin, spinPeriodMs, artworkRevision)
            }
        )
    }
}

private data class CoverSpec(
    val key: String,
    val code: String,
    val title: String,
    val system: String,
    val icon: Bitmap?
)

private class CartridgeRenderHost(
    context: Context,
    private val textureView: TextureView,
    private val transparent: Boolean
) : TextureView.SurfaceTextureListener {

    private val appContext = context.applicationContext
    private val glThread = HandlerThread("Cartridge3DGL").apply { start() }
    private val glHandler = Handler(glThread.looper)

    @Volatile private var released = false
    @Volatile private var surfaceReady = false
    @Volatile private var viewWidth = 1
    @Volatile private var viewHeight = 1
    @Volatile private var clearR = 0f
    @Volatile private var clearG = 0f
    @Volatile private var clearB = 0f
    @Volatile private var clearA = if (transparent) 0f else 1f
    @Volatile private var spinEnabled = true
    @Volatile private var spinPeriodMs = 14000L
    @Volatile private var latestSpec: CoverSpec? = null
    @Volatile private var userYawOffset = 0f
    @Volatile private var userPitchOffset = 0f
    @Volatile private var isDragging = false

    private var eglDisplay: EGLDisplay? = null
    private var eglContext: EGLContext? = null
    private var eglSurface: EGLSurface? = null
    private var windowSurface: Surface? = null
    private var surfaceTexture: SurfaceTexture? = null
    private var renderer: CartridgeGlRenderer? = null
    private var generation = 0
    private var frameCallbackPosted = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            frameCallbackPosted = false
            if (released || !surfaceReady) return
            if (!isDragging) {
                userPitchOffset *= 0.92f
                if (kotlin.math.abs(userPitchOffset) < 0.05f) userPitchOffset = 0f
            }
            val gen = generation
            glHandler.post {
                if (!released && surfaceReady && gen == generation) {
                    drawFrame(frameTimeNanos)
                }
            }
            if (!released && surfaceReady) {
                Choreographer.getInstance().postFrameCallback(this)
                frameCallbackPosted = true
            }
        }
    }

    init {
        textureView.surfaceTextureListener = this
        if (textureView.isAvailable) {
            val st = textureView.surfaceTexture
            if (st != null) onSurfaceTextureAvailable(st, textureView.width, textureView.height)
        }
    }

    fun onDrag(dx: Float, dy: Float) {
        isDragging = true
        userYawOffset = (userYawOffset + dx * 0.55f) % 360f
        userPitchOffset = (userPitchOffset + dy * 0.35f).coerceIn(-38f, 38f)
    }

    fun endDrag() {
        isDragging = false
    }

    fun update(
        game: GameEntry,
        bg: Color,
        spin: Boolean,
        periodMs: Long,
        artworkRevision: Int
    ) {
        if (transparent) {
            clearR = 0f; clearG = 0f; clearB = 0f; clearA = 0f
        } else {
            clearR = bg.red; clearG = bg.green; clearB = bg.blue; clearA = 1f
        }
        spinEnabled = spin
        spinPeriodMs = periodMs.coerceAtLeast(1200L)
        val newSpec = CoverSpec(
            key = "${game.id}|${game.gameCode}|${game.cleanTitle}|rev$artworkRevision",
            code = game.gameCode,
            title = game.cleanTitle,
            system = game.system,
            icon = game.icon
        )
        if (latestSpec?.key != newSpec.key) {
            latestSpec = newSpec
        }
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        surfaceTexture = st
        generation++
        val gen = generation
        glHandler.post {
            if (!released && gen == generation) startGl(st)
        }
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        generation++
        surfaceReady = false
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
            if (display == null || display == EGL14.EGL_NO_DISPLAY) return
            val ver = IntArray(2)
            if (!EGL14.eglInitialize(display, ver, 0, ver, 1)) return
            // Opaque renderers ask for an alpha-less config so the swap-chain buffer itself has no
            // alpha channel for the compositor to blend (belt-and-braces against edge halos); the
            // transparent renderer still wants 8-bit alpha for the SSAA coverage resolve.
            val preferredAlpha = if (transparent) 8 else 0
            val config = chooseConfig(display, preferredAlpha, 24)
                ?: chooseConfig(display, 8, 24)
                ?: chooseConfig(display, 8, 16)
                ?: chooseConfig(display, 0, 16)
                ?: return
            val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            if (context == null || context == EGL14.EGL_NO_CONTEXT) return
            surface = Surface(st)
            eglSurf = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
            if (eglSurf == null || eglSurf == EGL14.EGL_NO_SURFACE) return
            if (!EGL14.eglMakeCurrent(display, eglSurf, eglSurf, context)) return
            eglDisplay = display
            eglContext = context
            eglSurface = eglSurf
            windowSurface = surface
            val r = renderer ?: CartridgeGlRenderer(appContext).also { renderer = it }
            if (!r.initGl()) {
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
            runCatching { r.uploadCover(appContext, spec) }
        }
        val isDsi = spec?.system?.contains("DSi", ignoreCase = true) == true
        val timeMs = frameTimeNanos / 1_000_000L
        r.draw(
            width = w, height = h,
            r = clearR, g = clearG, b = clearB, a = clearA,
            spin = spinEnabled && !isDragging,
            periodMs = spinPeriodMs,
            timeMs = timeMs,
            userYaw = userYawOffset,
            userPitch = userPitchOffset,
            isDsi = isDsi
        )
        val swapped = EGL14.eglSwapBuffers(display, surface)
        if (!swapped) {
            val err = EGL14.eglGetError()
            if (err == EGL14.EGL_CONTEXT_LOST || err == EGL14.EGL_BAD_SURFACE) {
                stopGl(releaseSurfaceTexture = false)
            }
        }
    }

    private fun stopGl(releaseSurfaceTexture: Boolean = true) {
        surfaceReady = false
        runCatching {
            if (frameCallbackPosted) {
                Choreographer.getInstance().removeFrameCallback(frameCallback)
                frameCallbackPosted = false
            }
        }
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
        }
        windowSurface?.release()
        windowSurface = null
        if (releaseSurfaceTexture) {
            runCatching { surfaceTexture?.release() }
            surfaceTexture = null
        }
        eglSurface = null; eglContext = null; eglDisplay = null
    }
}

private data class BakedMeshPart(
    val materialType: Int, // 0=front bezel/sides, 1=back shell/18 fins, 2=metallic pins, 3=clearcoat header, 4=game sticker
    val vertices: FloatArray,
    val indices: ShortArray
)

private class GpuPart(
    val materialType: Int,
    val vbo: Int,
    val ibo: Int,
    val indexCount: Int
)

/**
 * Loads the baked FNC2 3D Nintendo DS Game Card binary (`assets/cart3d/cart_model.bin`)
 * generated from the sculpted glTF source model.
 */
private object CartModelLoader {
    fun load(context: Context): List<BakedMeshPart> {
        val raw = context.assets.open("cart3d/cart_model.bin").use { it.readBytes() }
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        if (raw.size < 12) error("cart_model.bin truncated")
        val magic = ByteArray(4).also { buf.get(it) }.toString(Charsets.US_ASCII)
        val version = buf.int
        val primCount = buf.int
        if (magic != "FNC2" || version != 2 || primCount <= 0) {
            error("Unexpected cart_model.bin header: $magic v$version ($primCount prims)")
        }
        val parts = ArrayList<BakedMeshPart>(primCount)
        repeat(primCount) {
            val matType = buf.int
            val vCount = buf.int
            val iCount = buf.int
            val verts = FloatArray(vCount * 8)
            for (i in verts.indices) verts[i] = buf.float
            val idx = ShortArray(iCount)
            for (i in idx.indices) idx[i] = buf.short
            parts.add(BakedMeshPart(matType, verts, idx))
        }
        return parts
    }
}

private class CartridgeGlRenderer(private val context: Context) {
    private var program = 0
    private var uMvpLoc = -1
    private var uModelLoc = -1
    private var uTexLoc = -1
    private var uMatTypeLoc = -1
    private var uIsDsiLoc = -1
    private var uCamPosLoc = -1

    private var resolveProgram = 0
    private var uResolveTex = -1
    private var uResolveSS = -1
    private var resolveVao = 0

    private var fbo = 0
    private var fboColorTex = 0
    private var fboDepthRb = 0
    private var fboW = 0
    private var fboH = 0
    private var fboSS = 1

    private val parts = mutableListOf<GpuPart>()
    private var frontShellTex = 0
    private var backShellTex = 0
    private var labelTex = 0
    var uploadedCoverKey: String? = null
        private set

    private var animStartMs = 0L
    private val projM = FloatArray(16)
    private val viewM = FloatArray(16)
    private val modelM = FloatArray(16)
    private val vpM = FloatArray(16)
    private val mvpM = FloatArray(16)

    private val vertSrc = """
        #version 300 es
        precision highp float;
        layout(location = 0) in vec3 aPos;
        layout(location = 1) in vec3 aNrm;
        layout(location = 2) in vec2 aUv;
        uniform mat4 uMvp;
        uniform mat4 uModel;
        out vec3 vWorldPos;
        out vec3 vNormal;
        out vec2 vUv;
        out vec3 vLocalPos;
        void main() {
            vLocalPos = aPos;
            vWorldPos = (uModel * vec4(aPos, 1.0)).xyz;
            vNormal = normalize(mat3(uModel) * aNrm);
            vUv = aUv;
            gl_Position = uMvp * vec4(aPos, 1.0);
        }
    """.trimIndent()

    // Cook-Torrance microfacet PBR + KHR_materials_clearcoat + 3-point studio environment lighting.
    // Outputs premultiplied alpha so transparent EGL 3x3 SSAA compositing has zero dark fringes.
    private val fragSrc = """
        #version 300 es
        precision highp float;
        in vec3 vWorldPos;
        in vec3 vNormal;
        in vec2 vUv;
        in vec3 vLocalPos;
        uniform sampler2D uTex;
        uniform int uMatType;
        uniform float uIsDsi;
        uniform vec3 uCamPos;
        out vec4 fragColor;

        const float PI = 3.14159265;

        float hash31(vec3 p) {
            p = fract(p * vec3(443.8975, 397.2973, 491.1871));
            p += dot(p, p.yxz + 19.19);
            return fract((p.x + p.y) * p.z);
        }

        // GGX normal distribution
        float D_GGX(float NoH, float r) {
            float a = r * r;
            float a2 = a * a;
            float d = (NoH * NoH) * (a2 - 1.0) + 1.0;
            return a2 / max(PI * d * d, 0.0001);
        }

        // Schlick-GGX geometry term
        float G_Smith(float NoV, float NoL, float r) {
            float k = (r + 1.0) * (r + 1.0) * 0.125;
            float g1 = NoV / max(NoV * (1.0 - k) + k, 0.0001);
            float g2 = NoL / max(NoL * (1.0 - k) + k, 0.0001);
            return g1 * g2;
        }

        vec3 F_Schlick(float cosTheta, vec3 F0) {
            return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
        }

        // Roughness-aware Fresnel for environment reflections. Without the roughness cap, grazing
        // angles pushed F to 1.0 and the sky reflection blew out to pure white along the silhouette,
        // which is what read as a glow/bloom halo around the cartridge while it spun.
        vec3 F_SchlickRough(float cosTheta, vec3 F0, float r) {
            vec3 fMax = max(vec3(1.0 - r), F0);
            return F0 + (fMax - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
        }

        vec3 evalLight(vec3 L, vec3 radiance, vec3 N, vec3 V, vec3 albedo, float metallic, float rough, float clearcoat, float ccRough) {
            float NoL = max(dot(N, L), 0.0);
            if (NoL <= 0.0001) return vec3(0.0);
            float NoV = max(dot(N, V), 0.001);
            vec3 H = normalize(L + V);
            float NoH = max(dot(N, H), 0.0);
            float VoH = max(dot(V, H), 0.0);

            vec3 F0 = mix(vec3(0.04), albedo, metallic);
            float D = D_GGX(NoH, rough);
            float G = G_Smith(NoV, NoL, rough);
            vec3 F = F_Schlick(VoH, F0);
            vec3 spec = (D * G * F) / max(4.0 * NoV * NoL, 0.001);
            vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);
            vec3 res = (kD * albedo / PI + spec) * radiance * NoL;

            if (clearcoat > 0.01) {
                float Dc = D_GGX(NoH, ccRough);
                float Gc = G_Smith(NoV, NoL, ccRough);
                float Fc = 0.04 + 0.96 * pow(clamp(1.0 - VoH, 0.0, 1.0), 5.0);
                float ccSpec = (Dc * Gc * Fc) / max(4.0 * NoV * NoL, 0.001);
                res += vec3(ccSpec * clearcoat) * radiance * NoL;
            }
            return res;
        }

        // Smooth synthetic studio softbox environment reflection (brings metallic gold pins & glossy vinyl to life!)
        vec3 studioEnv(vec3 R, float rough) {
            float up = R.y * 0.5 + 0.5;
            vec3 sky = mix(vec3(0.11, 0.12, 0.145), vec3(0.46, 0.49, 0.55), smoothstep(0.0, 1.0, up));
            // Overhead softbox reflection strip
            float box1 = smoothstep(0.55 - rough * 0.4, 0.92, dot(R, normalize(vec3(0.35, 0.72, 0.58))));
            float box2 = smoothstep(0.65 - rough * 0.4, 0.95, dot(R, normalize(vec3(-0.62, 0.35, 0.65))));
            return sky + vec3(1.0, 0.98, 0.94) * box1 * (1.0 - rough * 0.55) * 0.80
                       + vec3(0.84, 0.90, 1.0) * box2 * (1.0 - rough * 0.55) * 0.42;
        }

        void main() {
            vec3 N = normalize(vNormal);
            if (!gl_FrontFacing) N = -N;
            vec3 V = normalize(uCamPos - vWorldPos);
            float NoV = max(dot(N, V), 0.001);

            vec4 tex = texture(uTex, vUv);
            // Authentic charcoal DS ABS plastic vs sleek obsidian-black DSi/IR cartridge plastic
            vec3 plasticBase = mix(vec3(0.165, 0.175, 0.190), vec3(0.085, 0.090, 0.105), uIsDsi);

            vec3 albedo = plasticBase;
            float metallic = 0.0;
            float rough = 0.46;
            float clearcoat = 0.0;
            float ccRough = 0.16;
            float ao = 1.0;

            if (uMatType == 0) {
                // Sculpted 3D front plastic bezel & solid outer side walls
                vec3 shellSample = tex.rgb;
                // Keep side walls & outer silhouette cleanly solid dark ABS (zero transparent edge leak)
                albedo = mix(plasticBase, shellSample * mix(1.0, 0.68, uIsDsi), smoothstep(0.20, 0.85, tex.a));
                // Subtle fine injection-molded ABS micro-grain
                float grain = (hash31(floor(vLocalPos * 140.0)) - 0.5) * 0.018;
                albedo = clamp(albedo + grain, 0.03, 0.95);
                rough = mix(0.42, 0.34, uIsDsi);
                clearcoat = mix(0.10, 0.28, uIsDsi);
                ccRough = 0.22;
            } else if (uMatType == 1) {
                // 942-triangle 3D sculpted back shell with 18 recessed contact-pin guard fins!
                albedo = mix(plasticBase, tex.rgb * mix(1.0, 0.72, uIsDsi), smoothstep(0.15, 0.80, tex.a));
                float grain = (hash31(floor(vLocalPos * 155.0)) - 0.5) * 0.015;
                albedo = clamp(albedo + grain, 0.03, 0.95);
                rough = mix(0.46, 0.36, uIsDsi);
                clearcoat = mix(0.08, 0.22, uIsDsi);
                ccRough = 0.24;
                // Natural crevice ambient occlusion inside the 18 recessed pin guard channels
                if (vLocalPos.y < -0.78 && abs(vLocalPos.x) < 1.38) {
                    float depth = clamp((-vLocalPos.z - 0.04) / 0.11, 0.0, 1.0);
                    ao = mix(0.68, 1.0, depth);
                }
            } else if (uMatType == 2) {
                // Recessed metallic gold PCB contact pins behind the 18 plastic fins!
                albedo = tex.rgb;
                // Precisely isolate warm gold/copper contact pads from green solder mask & white silkscreen text
                float isGoldPad = smoothstep(0.08, 0.24, albedo.r - albedo.b);
                metallic = mix(0.08, 0.94, isGoldPad);
                rough = mix(0.40, 0.16, isGoldPad);
                albedo = mix(albedo * 1.04, albedo * vec3(1.18, 1.07, 0.88), isGoldPad);
                // Soft contact shadow from the surrounding 18 plastic guard ribs
                ao = 0.92;
            } else if (uMatType == 3) {
                // Embossed "NINTENDO DS™" clearcoat top header strip
                albedo = mix(vec3(0.95, 0.96, 0.97), tex.rgb, smoothstep(0.15, 0.85, tex.a));
                rough = 0.32;
                clearcoat = 0.78;
                ccRough = 0.10;
            } else {
                // Recessed per-game artwork sticker (satin-gloss vinyl laminate)
                albedo = tex.rgb;
                rough = 0.36;
                clearcoat = 0.52;
                ccRough = 0.15;
                // Subtle realistic inner bezel pocket shadow along top/left/right/bottom perimeter
                float edgeX = smoothstep(0.0, 0.035, min(vUv.x, 1.0 - vUv.x));
                float edgeY = smoothstep(0.0, 0.035, min(vUv.y, 1.0 - vUv.y));
                ao = mix(0.84, 1.0, edgeX * edgeY);
            }

            // Convert sRGB albedo -> linear for accurate physically-based lighting
            vec3 linAlbedo = pow(max(albedo, vec3(0.001)), vec3(2.2));

            // 3-point balanced studio lighting rig (neutral-warm key, cool fill, crisp rim)
            vec3 L1 = normalize(vec3(0.50, 0.65, 0.92));
            vec3 L2 = normalize(vec3(-0.78, 0.25, 0.62));
            vec3 L3 = normalize(vec3(0.08, 0.90, -0.45));

            vec3 Lo = vec3(0.0);
            Lo += evalLight(L1, vec3(2.20, 2.16, 2.10), N, V, linAlbedo, metallic, rough, clearcoat, ccRough);
            Lo += evalLight(L2, vec3(0.95, 1.00, 1.10), N, V, linAlbedo, metallic, rough, clearcoat, ccRough);
            // Cool back/kicker rim: kept for silhouette definition, energy modestly reduced so the
            // spinning edge no longer burns to white.
            Lo += evalLight(L3, vec3(0.58, 0.60, 0.66), N, V, linAlbedo, metallic, rough, clearcoat, ccRough);

            // Soft studio hemisphere ambient + reflection (crucial for metallic gold pins & satin bezel!)
            vec3 R = reflect(-V, N);
            vec3 F0 = mix(vec3(0.04), linAlbedo, metallic);
            vec3 Fenv = F_SchlickRough(NoV, F0, rough);
            vec3 envSpec = studioEnv(R, rough) * Fenv * (1.0 - rough * 0.48) * 0.88;
            vec3 envDiff = (vec3(1.0) - Fenv) * (1.0 - metallic) * linAlbedo * mix(vec3(0.30), vec3(0.42), N.y * 0.5 + 0.5);
            vec3 Fcc = F_SchlickRough(NoV, vec3(0.04), ccRough);
            vec3 ccEnv = studioEnv(R, ccRough) * Fcc * clearcoat * 0.26;

            vec3 color = (Lo + (envDiff + envSpec + ccEnv)) * ao;

            // Gentle ACES-inspired filmic curve + sRGB gamma encode (preserves vibrant game art!).
            // Gain 1.18 (was 1.38): clearcoat header, gold pins and rim highlights stay bright and
            // satin but no longer clip to pure white, which was the bloom-like halo when spinning.
            color = color / (color + vec3(0.42)) * 1.18;
            color = pow(clamp(color, 0.0, 1.0), vec3(1.0 / 2.2));

            fragColor = vec4(color, 1.0);
        }
    """.trimIndent()

    private val resolveVertSrc = """
        #version 300 es
        const vec2 P[3] = vec2[3](vec2(-1.0, -1.0), vec2(3.0, -1.0), vec2(-1.0, 3.0));
        void main() { gl_Position = vec4(P[gl_VertexID], 0.0, 1.0); }
    """.trimIndent()

    private val resolveFragSrc = """
        #version 300 es
        precision highp float;
        uniform sampler2D uSrc;
        uniform int uSS;
        out vec4 fragColor;
        void main() {
            ivec2 base = ivec2(gl_FragCoord.xy) * uSS;
            vec4 sum = vec4(0.0);
            for (int dy = 0; dy < uSS; dy++) {
                for (int dx = 0; dx < uSS; dx++) {
                    sum += texelFetch(uSrc, base + ivec2(dx, dy), 0);
                }
            }
            fragColor = sum / float(uSS * uSS);
        }
    """.trimIndent()

    fun initGl(): Boolean {
        destroyGlResources()
        program = buildProgram(vertSrc, fragSrc)
        if (program == 0) return false
        uMvpLoc = GLES30.glGetUniformLocation(program, "uMvp")
        uModelLoc = GLES30.glGetUniformLocation(program, "uModel")
        uTexLoc = GLES30.glGetUniformLocation(program, "uTex")
        uMatTypeLoc = GLES30.glGetUniformLocation(program, "uMatType")
        uIsDsiLoc = GLES30.glGetUniformLocation(program, "uIsDsi")
        uCamPosLoc = GLES30.glGetUniformLocation(program, "uCamPos")

        resolveProgram = buildProgram(resolveVertSrc, resolveFragSrc)
        if (resolveProgram != 0) {
            uResolveTex = GLES30.glGetUniformLocation(resolveProgram, "uSrc")
            uResolveSS = GLES30.glGetUniformLocation(resolveProgram, "uSS")
            val vaos = IntArray(1)
            GLES30.glGenVertexArrays(1, vaos, 0)
            resolveVao = vaos[0]
        }

        val meshParts = runCatching { CartModelLoader.load(context) }.onFailure {
            Log.e(TAG, "Failed loading cart_model.bin", it)
        }.getOrNull() ?: return false

        for (mp in meshParts) {
            val vBuf = ByteBuffer.allocateDirect(mp.vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            vBuf.put(mp.vertices).position(0)
            val iBuf = ByteBuffer.allocateDirect(mp.indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
            iBuf.put(mp.indices).position(0)
            val bufs = IntArray(2)
            GLES30.glGenBuffers(2, bufs, 0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, bufs[0])
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, mp.vertices.size * 4, vBuf, GLES30.GL_STATIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, bufs[1])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, mp.indices.size * 2, iBuf, GLES30.GL_STATIC_DRAW)
            parts.add(GpuPart(mp.materialType, bufs[0], bufs[1], mp.indices.size))
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)

        frontShellTex = uploadAssetTexture("cart3d/front_shell.png")
        backShellTex = uploadAssetTexture("cart3d/back.png")
        labelTex = createEmptyTexture()
        animStartMs = 0L
        return true
    }

    private fun uploadAssetTexture(assetPath: String): Int {
        val bmp = runCatching {
            context.assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return createEmptyTexture()
        val id = createEmptyTexture()
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        bmp.recycle()
        return id
    }

    private fun createEmptyTexture(): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return ids[0]
    }

    fun uploadCover(context: Context, spec: CoverSpec) {
        if (labelTex == 0) return
        val bmp = buildStickerTexture(context, spec)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, labelTex)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        bmp.recycle()
        uploadedCoverKey = spec.key
    }

    private fun ensureFbo(width: Int, height: Int, ss: Int): Boolean {
        if (resolveProgram == 0) return false
        val tw = width * ss
        val th = height * ss
        if (fbo != 0 && fboW == tw && fboH == th && fboSS == ss) return true
        destroyFbo()
        val fbos = IntArray(1); val texs = IntArray(1); val rbs = IntArray(1)
        GLES30.glGenFramebuffers(1, fbos, 0)
        GLES30.glGenTextures(1, texs, 0)
        GLES30.glGenRenderbuffers(1, rbs, 0)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texs[0])
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, tw, th, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rbs[0])
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, tw, th)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbos[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texs[0], 0)
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, rbs[0])

        val ok = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, 0)
        if (!ok) {
            GLES30.glDeleteFramebuffers(1, fbos, 0)
            GLES30.glDeleteTextures(1, texs, 0)
            GLES30.glDeleteRenderbuffers(1, rbs, 0)
            return false
        }
        fbo = fbos[0]; fboColorTex = texs[0]; fboDepthRb = rbs[0]
        fboW = tw; fboH = th; fboSS = ss
        return true
    }

    private fun destroyFbo() {
        if (fbo != 0) { GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0); fbo = 0 }
        if (fboColorTex != 0) { GLES30.glDeleteTextures(1, intArrayOf(fboColorTex), 0); fboColorTex = 0 }
        if (fboDepthRb != 0) { GLES30.glDeleteRenderbuffers(1, intArrayOf(fboDepthRb), 0); fboDepthRb = 0 }
        fboW = 0; fboH = 0
    }

    fun destroyGlResources() {
        destroyFbo()
        for (p in parts) {
            GLES30.glDeleteBuffers(2, intArrayOf(p.vbo, p.ibo), 0)
        }
        parts.clear()
        val texList = listOf(frontShellTex, backShellTex, labelTex).filter { it != 0 }.toIntArray()
        if (texList.isNotEmpty()) GLES30.glDeleteTextures(texList.size, texList, 0)
        frontShellTex = 0; backShellTex = 0; labelTex = 0
        uploadedCoverKey = null
        if (resolveVao != 0) { GLES30.glDeleteVertexArrays(1, intArrayOf(resolveVao), 0); resolveVao = 0 }
        if (resolveProgram != 0) { GLES30.glDeleteProgram(resolveProgram); resolveProgram = 0 }
        if (program != 0) { GLES30.glDeleteProgram(program); program = 0 }
    }

    fun draw(
        width: Int, height: Int,
        r: Float, g: Float, b: Float, a: Float,
        spin: Boolean, periodMs: Long, timeMs: Long,
        userYaw: Float, userPitch: Float,
        isDsi: Boolean
    ) {
        if (program == 0 || parts.isEmpty()) return
        if (animStartMs == 0L) animStartMs = timeMs
        val elapsed = (timeMs - animStartMs).coerceAtLeast(0L)
        val autoYaw = if (spin) ((elapsed % periodMs).toFloat() / periodMs.toFloat()) * 360f else 0f
        val yaw = autoYaw + userYaw
        val pitch = (if (spin) 7.5f + 5.5f * sin((elapsed / 2900.0) * PI).toFloat() else 7.5f) + userPitch
        val roll = if (spin) 2.6f * sin((elapsed / 3800.0) * PI).toFloat() else 0f

        val maxDim = maxOf(width, height)
        val ss = when {
            maxDim <= 520 -> 3
            maxDim <= 900 -> 2
            else -> 1
        }
        val useFbo = ss > 1 && ensureFbo(width, height, ss)
        if (useFbo) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glViewport(0, 0, fboW, fboH)
        } else {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, width, height)
        }

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glClearColor(r * a, g * a, b * a, a)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        Matrix.perspectiveM(projM, 0, 36f, aspect, 0.5f, 30f)
        val camDist = if (aspect < 1f) 6.95f / aspect else 6.95f
        Matrix.setLookAtM(viewM, 0, 0f, 0.08f, camDist, 0f, 0f, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(vpM, 0, projM, 0, viewM, 0)

        Matrix.setIdentityM(modelM, 0)
        Matrix.rotateM(modelM, 0, pitch, 1f, 0f, 0f)
        Matrix.rotateM(modelM, 0, yaw, 0f, 1f, 0f)
        Matrix.rotateM(modelM, 0, roll, 0f, 0f, 1f)
        Matrix.multiplyMM(mvpM, 0, vpM, 0, modelM, 0)

        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uMvpLoc, 1, false, mvpM, 0)
        GLES30.glUniformMatrix4fv(uModelLoc, 1, false, modelM, 0)
        GLES30.glUniform1f(uIsDsiLoc, if (isDsi) 1f else 0f)
        GLES30.glUniform3f(uCamPosLoc, 0f, 0.08f, camDist)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glUniform1i(uTexLoc, 0)

        for (part in parts) {
            // Double-sided for the sculpted outer shell & 18 thin 3D back guard fins;
            // back-face culled for metallic pins, front header, and recessed game sticker.
            if (part.materialType == 0 || part.materialType == 1) {
                GLES30.glDisable(GLES30.GL_CULL_FACE)
            } else {
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glCullFace(GLES30.GL_BACK)
            }

            val texId = when (part.materialType) {
                0, 3 -> frontShellTex
                1, 2 -> backShellTex
                else -> labelTex
            }
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glUniform1i(uMatTypeLoc, part.materialType)

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, part.vbo)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, part.ibo)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES20.GL_FLOAT, false, 32, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 3, GLES20.GL_FLOAT, false, 32, 12)
            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(2, 2, GLES20.GL_FLOAT, false, 32, 24)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, part.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
            GLES30.glDisableVertexAttribArray(0)
            GLES30.glDisableVertexAttribArray(1)
            GLES30.glDisableVertexAttribArray(2)
        }

        if (useFbo) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, width, height)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            GLES30.glUseProgram(resolveProgram)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, fboColorTex)
            GLES30.glUniform1i(uResolveTex, 0)
            GLES30.glUniform1i(uResolveSS, ss)
            GLES30.glBindVertexArray(resolveVao)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            GLES30.glBindVertexArray(0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            GLES30.glUseProgram(0)
        }
    }

    private fun buildProgram(vs: String, fs: String): Int {
        val v = compileShader(GLES30.GL_VERTEX_SHADER, vs)
        val f = compileShader(GLES30.GL_FRAGMENT_SHADER, fs)
        if (v == 0 || f == 0) return 0
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, v); GLES30.glAttachShader(p, f)
        GLES30.glLinkProgram(p)
        val status = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(v); GLES30.glDeleteShader(f)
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

/** Sticker texture geometry — matches the 1024×900 recessed sticker quad of Prim 4. */
private const val STICKER_WIDTH = 1024
private const val STICKER_HEIGHT = 900

/**
 * Top of the printed white footer inside the sticker texture. 11.5% matches the proportion of the
 * serial strip on the retail scans bundled in `assets/carts`, and leaves a ~1024×796 art window
 * (same aspect as the box cover artwork once its spine & rating band are cropped away).
 */
private const val STICKER_FOOTER_TOP = 0.885f

/**
 * GameTDB DS covers are flat scans of the whole box sleeve:
 *  - a white "NINTENDO DS" spine band down the left edge (~14% of the width), and
 *  - a bottom band (~24% of the height) carrying the box's own ESRB badge, rating notices,
 *    publisher / Nintendo logos and serial code.
 * Both bands are cropped off before the artwork is fitted into the cartridge label.
 */
private const val SLEEVE_SPINE_FRACTION = 0.142f
private const val SLEEVE_FOOTER_CUT = 0.76f

private val STICKER_ESRB_DRAWABLE = mapOf(
    "E" to R.drawable.esrb_e,
    "E10" to R.drawable.esrb_e10,
    "T" to R.drawable.esrb_t,
    "M" to R.drawable.esrb_m
)

/** ESRB rating by 4-character ROM code (same table as the 2D cartridge cover in DsCartridge.kt). */
private val STICKER_RATING_BY_CODE = mapOf(
    "A2DE" to "E", "A6FE" to "E10", "A8TE" to "E", "AB3E" to "E",
    "ADAE" to "E", "ADME" to "E", "AFFE" to "E10", "AMCE" to "E",
    "AMHE" to "T", "AMQE" to "E", "ANUE" to "E", "AOSE" to "E10",
    "APAE" to "E", "APDE" to "E", "APHE" to "E", "APTE" to "E",
    "ARGE" to "E", "ARME" to "E", "AWLE" to "T", "AWRE" to "E",
    "B3RE" to "E", "B6ZE" to "E", "BMUE" to "E10", "BSKE" to "M",
    "BWBE" to "E10", "C2SE" to "E", "CLJE" to "E", "COLE" to "E",
    "CPUE" to "E", "IPGE" to "E", "IPKE" to "E", "IRAO" to "E",
    "IRDO" to "E", "IREO" to "E", "TATE" to "E10", "V2GE" to "E",
    "VPYT" to "E", "YAYE" to "E", "YF4E" to "E10", "YFTE" to "E",
    "YFYE" to "E", "YM7E" to "T", "YNGE" to "T", "YP2E" to "E",
    "YQUE" to "E10", "YW2E" to "E10"
)

/**
 * Builds the crisp 1024×900 recessed sticker texture for Prim 4 (`substituir foto`),
 * which sits physically behind the sculpted 3D bezel and below the clearcoat "NINTENDO DS™" banner!
 *
 * Priority:
 *  1. Bundled retail DS cart scan (`assets/carts/<CODE>.webp`) cropped cleanly to the label art window
 *     (preserving game logo, ESRB badge, red Nintendo logo, Official Seal & NTR/TWL serial code!)
 *  2. Scraped high-res GameTDB box art, stripped of the box sleeve's spine and its own
 *     rating/seal/footer band, top-anchored so the title logo & key art survive, seated under soft
 *     edge scrims, above a freshly printed authentic white Nintendo DS footer strip
 *  3. Sleek generated DS sticker featuring the game's 32×32 ROM banner icon, title typography and the
 *     same official footer
 */
private fun buildStickerTexture(context: Context, spec: CoverSpec): Bitmap {
    val w = STICKER_WIDTH
    val h = STICKER_HEIGHT
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(AndroidColor.rgb(248, 249, 250))

    val filterPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    val bundledScan = runCatching { loadBundledCartScan(context, spec.code, spec.title) }.getOrNull()
    if (bundledScan != null) {
        // Exact label window below the "NINTENDO DS™" top header in our 517×564 retail cart scans
        val sx0 = (bundledScan.width * 0.088f).toInt().coerceIn(0, bundledScan.width - 1)
        val sx1 = (bundledScan.width * 0.909f).toInt().coerceIn(sx0 + 1, bundledScan.width)
        val sy0 = (bundledScan.height * 0.184f).toInt().coerceIn(0, bundledScan.height - 1)
        val sy1 = (bundledScan.height * 0.878f).toInt().coerceIn(sy0 + 1, bundledScan.height)
        canvas.drawBitmap(bundledScan, Rect(sx0, sy0, sx1, sy1), Rect(0, 0, w, h), filterPaint)
        bundledScan.recycle()
        return out
    }

    val footerTop = h * STICKER_FOOTER_TOP
    val scrapedBox = ArtworkManager.loadCachedBoxArt(context, spec.code)
    if (scrapedBox != null && !scrapedBox.isRecycled && scrapedBox.width > 0 && scrapedBox.height > 0) {
        // scrapedBox is owned by ArtworkManager's bitmap cache — read it, never recycle it.
        drawScrapedBoxArt(canvas, scrapedBox, w, footerTop, filterPaint)
    } else {
        drawGeneratedSticker(canvas, spec, w, footerTop)
    }
    drawArtBlendScrims(canvas, w, footerTop)
    drawOfficialFooter(context, canvas, w, h, footerTop, spec, filterPaint)
    return out
}

/**
 * Fits scraped GameTDB box art into the sticker art window above the white footer.
 *
 * The sleeve's white spine and the bottom band carrying the box's own ESRB badge / notices /
 * publisher & Nintendo logos / serial are removed first. The remaining artwork is fitted with a
 * top-anchored, aspect-preserving crop: when the cover is taller than the window the top is kept
 * so the title logo and key art survive and the leftover bottom sliver stays hidden, and when it
 * is wider the sides are trimmed evenly.
 */
private fun drawScrapedBoxArt(canvas: Canvas, box: Bitmap, w: Int, artBottom: Float, paint: Paint) {
    val bw = box.width
    val bh = box.height
    val srcLeft = detectSleeveSpineWidth(box)
    val srcRight = bw
    val srcBottom = (bh * SLEEVE_FOOTER_CUT).toInt().coerceIn(1, bh)
    val srcW = (srcRight - srcLeft).coerceAtLeast(1)
    val dstW = w.toFloat()
    val dstH = artBottom.coerceAtLeast(1f)
    val dstAspect = dstW / dstH
    val srcAspect = srcW.toFloat() / srcBottom.toFloat()
    val srcRect = if (srcAspect > dstAspect) {
        // Wider than the label window: trim the sides evenly and keep the full cropped height.
        val cropW = (srcBottom * dstAspect).toInt().coerceIn(1, srcW)
        val x = srcLeft + (srcW - cropW) / 2
        Rect(x, 0, x + cropW, srcBottom)
    } else {
        // Taller than the label window: top-anchored crop (title logo & key art are at the top).
        val cropH = (srcW / dstAspect).toInt().coerceIn(1, srcBottom)
        Rect(srcLeft, 0, srcRight, cropH)
    }
    canvas.drawBitmap(box, srcRect, RectF(0f, 0f, dstW, dstH), paint)
}

/**
 * GameTDB ships DS covers as flat scans of the whole box sleeve, with a white "NINTENDO DS" spine
 * band down the left edge (~14% of the width). Returns the x offset where the front-cover art
 * starts, or 0 when the bitmap doesn't look like a retail sleeve (e.g. a user-supplied cover).
 */
private fun detectSleeveSpineWidth(box: Bitmap): Int {
    val bw = box.width
    val bh = box.height
    if (bw < 96 || bh < 96) return 0
    val aspect = bw.toFloat() / bh.toFloat()
    if (aspect < 1.05f || aspect > 1.22f) return 0
    val y0 = (bh * 0.12f).toInt()
    val y1 = (bh * 0.88f).toInt().coerceAtMost(bh - 1)
    if (y1 <= y0) return 0
    val stepY = ((y1 - y0) / 16).coerceAtLeast(1)
    val leftEnd = (bw * 0.07f).toInt().coerceAtLeast(1)
    val artStart = (bw * 0.16f).toInt()
    val artEnd = (bw * 0.30f).toInt().coerceAtLeast(artStart + 1).coerceAtMost(bw)
    val stepL = (leftEnd / 6).coerceAtLeast(1)
    val stepA = ((artEnd - artStart) / 6).coerceAtLeast(1)
    var leftBright = 0
    var leftTotal = 0
    var artBright = 0
    var artTotal = 0
    var y = y0
    while (y < y1) {
        var x = 0
        while (x < leftEnd) {
            if (luminanceOf(box, x, y) >= 200f) leftBright++
            leftTotal++
            x += stepL
        }
        x = artStart
        while (x < artEnd) {
            if (luminanceOf(box, x, y) >= 200f) artBright++
            artTotal++
            x += stepA
        }
        y += stepY
    }
    if (leftTotal == 0 || artTotal == 0) return 0
    val leftFrac = leftBright.toFloat() / leftTotal.toFloat()
    val artFrac = artBright.toFloat() / artTotal.toFloat()
    // A sleeve spine is almost solid white and clearly brighter than the artwork beside it.
    if (leftFrac < 0.72f || leftFrac - artFrac < 0.35f) return 0
    return (bw * SLEEVE_SPINE_FRACTION).toInt().coerceIn(0, bw / 3)
}

private fun luminanceOf(bitmap: Bitmap, x: Int, y: Int): Float {
    val px = runCatching { bitmap.getPixel(x, y) }.getOrDefault(0)
    return AndroidColor.red(px) * 0.299f + AndroidColor.green(px) * 0.587f + AndroidColor.blue(px) * 0.114f
}

/** Subtle top / bottom gradient scrims that seat the artwork inside the cartridge's bezel pocket. */
private fun drawArtBlendScrims(canvas: Canvas, w: Int, artBottom: Float) {
    val wf = w.toFloat()
    val hf = artBottom.coerceAtLeast(1f)
    val clear = AndroidColor.argb(0, 0, 0, 0)

    val topH = hf * 0.16f
    val topScrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, 0f, topH,
            intArrayOf(AndroidColor.argb(0x58, 0, 0, 0), AndroidColor.argb(0x22, 0, 0, 0), clear),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, wf, topH, topScrim)

    val bottomH = hf * 0.24f
    val bottomScrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, hf - bottomH, 0f, hf,
            intArrayOf(clear, AndroidColor.argb(0x33, 0, 0, 0), AndroidColor.argb(0x8C, 0, 0, 0)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, hf - bottomH, wf, hf, bottomScrim)
}

/**
 * Generates a premium-looking DS label when neither a bundled scan nor scraped box art exists:
 * an accent-tinted gradient with radial glow and laminate sheen, the game's 32×32 ROM banner
 * icon on a frosted plate, wrapped title typography and an accent rule — finished by the same
 * official footer, so the cartridge reads as intentional rather than blank.
 */
private fun drawGeneratedSticker(canvas: Canvas, spec: CoverSpec, w: Int, artBottom: Float) {
    val wf = w.toFloat()
    val hf = artBottom.coerceAtLeast(1f)
    val accent = ArtworkManager.extractAccentColor(spec.icon)
    val aR = AndroidColor.red(accent)
    val aG = AndroidColor.green(accent)
    val aB = AndroidColor.blue(accent)

    val topColor = AndroidColor.rgb(
        (aR * 0.55f).toInt().coerceIn(20, 132),
        (aG * 0.55f).toInt().coerceIn(22, 136),
        (aB * 0.55f).toInt().coerceIn(28, 150)
    )
    canvas.drawRect(
        0f, 0f, wf, hf,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, hf,
                topColor, AndroidColor.rgb(11, 13, 19), Shader.TileMode.CLAMP
            )
        }
    )

    // Soft accent glow behind the icon plate
    canvas.drawRect(
        0f, 0f, wf, hf,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                wf * 0.5f, hf * 0.36f, hf * 0.78f,
                intArrayOf(
                    AndroidColor.argb(118, aR, aG, aB),
                    AndroidColor.argb(44, aR, aG, aB),
                    AndroidColor.argb(0, aR, aG, aB)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
    )

    // Diagonal laminate sheen
    canvas.drawPath(
        Path().apply {
            moveTo(wf * 0.52f, 0f)
            lineTo(wf * 0.80f, 0f)
            lineTo(wf * 0.40f, hf)
            lineTo(wf * 0.12f, hf)
            close()
        },
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.argb(14, 255, 255, 255) }
    )
    canvas.drawPath(
        Path().apply {
            moveTo(wf * 0.86f, 0f)
            lineTo(wf * 0.92f, 0f)
            lineTo(wf * 0.52f, hf)
            lineTo(wf * 0.46f, hf)
            close()
        },
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.argb(9, 255, 255, 255) }
    )

    // Frosted icon plate with a soft drop shadow
    val plateSize = hf * 0.395f
    val plateRx = plateSize * 0.17f
    val icx = wf * 0.5f
    val icy = hf * 0.35f
    val plate = RectF(icx - plateSize / 2f, icy - plateSize / 2f, icx + plateSize / 2f, icy + plateSize / 2f)
    canvas.drawRoundRect(plate, plateRx, plateRx, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(118, 0, 0, 0)
        setShadowLayer(plateSize * 0.07f, 0f, plateSize * 0.045f, AndroidColor.argb(150, 0, 0, 0))
    })
    canvas.drawRoundRect(plate, plateRx, plateRx, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(28, 255, 255, 255)
    })
    canvas.drawRoundRect(plate, plateRx, plateRx, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = plateSize * 0.013f
        color = AndroidColor.argb(96, 255, 255, 255)
    })

    // 32×32 ROM banner icon, crisp nearest-neighbour scaling, clipped to the plate radius
    val iconSize = plateSize * 0.80f
    val iconRect = RectF(icx - iconSize / 2f, icy - iconSize / 2f, icx + iconSize / 2f, icy + iconSize / 2f)
    val iconClip = Path().apply {
        addRoundRect(iconRect, iconSize * 0.13f, iconSize * 0.13f, Path.Direction.CW)
    }
    val ico = spec.icon
    if (ico != null && !ico.isRecycled && ico.width > 0 && ico.height > 0) {
        val save = canvas.save()
        canvas.clipPath(iconClip)
        val iconPaint = Paint().apply {
            isAntiAlias = false
            isFilterBitmap = false
            isDither = false
        }
        canvas.drawBitmap(ico, Rect(0, 0, ico.width, ico.height), iconRect, iconPaint)
        canvas.restoreToCount(save)
    } else {
        // No banner icon: an accent "DS" monogram plate keeps the label intentional
        val save = canvas.save()
        canvas.clipPath(iconClip)
        canvas.drawRect(iconRect, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                iconRect.left, iconRect.top, iconRect.right, iconRect.bottom,
                accent, AndroidColor.rgb(15, 17, 24), Shader.TileMode.CLAMP
            )
        })
        val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(235, 255, 255, 255)
            textAlign = Paint.Align.CENTER
            textSize = iconSize * 0.46f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            isFakeBoldText = true
        }
        val fm = mono.fontMetrics
        canvas.drawText("DS", icx, icy - (fm.ascent + fm.descent) / 2f, mono)
        canvas.restoreToCount(save)
    }

    // Title lock-up, word-wrapped and auto-shrunk to fit the label width
    val title = spec.title.trim().ifEmpty { "Nintendo DS" }
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        isFakeBoldText = true
        setShadowLayer(hf * 0.014f, 0f, hf * 0.006f, AndroidColor.argb(175, 0, 0, 0))
    }
    val (lines, textSize) = wrapTitleLines(
        title = title,
        paint = titlePaint,
        maxWidth = wf * 0.82f,
        maxLines = 2,
        startSize = hf * 0.086f,
        minSize = hf * 0.050f
    )
    val lineHeight = textSize * 1.12f
    val blockH = lineHeight * lines.size
    val areaTop = hf * 0.635f
    val areaBottom = hf * 0.905f
    val firstBaseline = areaTop + ((areaBottom - areaTop) - blockH) / 2f - titlePaint.fontMetrics.ascent
    for (index in lines.indices) {
        canvas.drawText(lines[index], wf * 0.5f, firstBaseline + index * lineHeight, titlePaint)
    }

    // Accent rule under the title
    val pillW = hf * 0.165f
    val pillH = hf * 0.010f
    val pillTop = hf - hf * 0.062f
    val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.rgb(
            (aR * 0.55f + 255f * 0.45f).toInt().coerceIn(0, 255),
            (aG * 0.55f + 255f * 0.45f).toInt().coerceIn(0, 255),
            (aB * 0.55f + 255f * 0.45f).toInt().coerceIn(0, 255)
        )
        alpha = 225
    }
    canvas.drawRoundRect(
        RectF(wf * 0.5f - pillW / 2f, pillTop, wf * 0.5f + pillW / 2f, pillTop + pillH),
        pillH / 2f, pillH / 2f, pillPaint
    )
}

/**
 * Word-wraps [title] into at most [maxLines] lines and shrinks the type from [startSize] down to
 * [minSize] until every line fits [maxWidth]; the last line is ellipsized if it still overflows.
 */
private fun wrapTitleLines(
    title: String,
    paint: Paint,
    maxWidth: Float,
    maxLines: Int,
    startSize: Float,
    minSize: Float
): Pair<List<String>, Float> {
    val words = title.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return Pair(listOf("Nintendo DS"), startSize)
    var size = startSize
    while (true) {
        paint.textSize = size
        val lines = ArrayList<String>(maxLines)
        var current = ""
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (current.isNotEmpty() && lines.size < maxLines - 1 && paint.measureText(candidate) > maxWidth) {
                lines.add(current)
                current = word
            } else {
                current = candidate
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        val overflow = lines.size > maxLines || lines.any { paint.measureText(it) > maxWidth }
        if (!overflow) return Pair(lines, size)
        if (size <= minSize) {
            val trimmed = lines.take(maxLines).mapIndexed { index, line ->
                if (index == maxLines - 1) ellipsizeToWidth(line, paint, maxWidth) else line
            }
            return Pair(trimmed, size)
        }
        size = (size * 0.92f).coerceAtLeast(minSize)
    }
}

private fun ellipsizeToWidth(text: String, paint: Paint, maxWidth: Float): String {
    if (paint.measureText(text) <= maxWidth) return text
    var end = text.length
    while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) end--
    return text.substring(0, end).trimEnd() + "…"
}

/**
 * Prints the official white Nintendo DS footer strip that sits under every sticker:
 * the ESRB badge (when the 4-character ROM code is in the rating table), the red Nintendo logo,
 * the Official Nintendo Seal and the NTR/TWL-<CODE>-USA serial code.
 */
private fun drawOfficialFooter(
    context: Context,
    canvas: Canvas,
    w: Int,
    h: Int,
    footerTop: Float,
    spec: CoverSpec,
    filterPaint: Paint
) {
    val wf = w.toFloat()
    val hf = h.toFloat()
    val footerH = (hf - footerTop).coerceAtLeast(1f)
    val margin = wf * 0.047f
    val rightEdge = wf - margin

    // Paper-white strip with a whisper of shading and a printed hairline edge under the artwork
    canvas.drawRect(0f, footerTop, wf, hf, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, footerTop, 0f, hf,
            AndroidColor.rgb(253, 254, 254), AndroidColor.rgb(241, 243, 246),
            Shader.TileMode.CLAMP
        )
    })
    canvas.drawRect(0f, footerTop, wf, footerTop + (footerH * 0.02f).coerceAtLeast(1.5f), Paint().apply {
        color = AndroidColor.argb(30, 0, 0, 0)
    })

    val code = spec.code.trim().uppercase().filter { it.isLetterOrDigit() }.take(4)
    val rating = STICKER_RATING_BY_CODE[code]
    val esrbRes = rating?.let { STICKER_ESRB_DRAWABLE[it] }
    if (esrbRes != null) {
        decodeResourceSafely(context, esrbRes)?.let { badge ->
            val badgeH = footerH * 0.76f
            val badgeW = badgeH * (badge.width.toFloat() / badge.height.coerceAtLeast(1).toFloat())
            val top = footerTop + (footerH - badgeH) / 2f
            canvas.drawBitmap(badge, null, RectF(margin, top, margin + badgeW, top + badgeH), filterPaint)
            badge.recycle()
        }
    }

    decodeResourceSafely(context, R.drawable.nintendo_logo)?.let { logo ->
        val logoH = footerH * 0.36f
        val logoW = logoH * (logo.width.toFloat() / logo.height.coerceAtLeast(1).toFloat())
        val cx = wf * 0.5f
        val cy = footerTop + footerH * 0.48f
        canvas.drawBitmap(logo, null, RectF(cx - logoW / 2f, cy - logoH / 2f, cx + logoW / 2f, cy + logoH / 2f), filterPaint)
        logo.recycle()
    }

    decodeResourceSafely(context, R.drawable.nintendo_seal)?.let { seal ->
        val sealH = footerH * 0.56f
        val sealW = sealH * (seal.width.toFloat() / seal.height.coerceAtLeast(1).toFloat())
        val top = footerTop + footerH * 0.055f
        canvas.drawBitmap(seal, null, RectF(rightEdge - sealW, top, rightEdge, top + sealH), filterPaint)
        seal.recycle()
    }

    val prefix = if (spec.system.contains("DSi", ignoreCase = true)) "TWL" else "NTR"
    val serial = "$prefix-${code.ifEmpty { "XXXX" }}-USA"
    val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.rgb(38, 38, 42)
        textSize = footerH * 0.235f
        isFakeBoldText = true
        textAlign = Paint.Align.RIGHT
    }
    val maxSerialW = wf * 0.34f
    val serialW = codePaint.measureText(serial)
    if (serialW > maxSerialW && serialW > 0f) {
        codePaint.textSize = codePaint.textSize * (maxSerialW / serialW)
    }
    canvas.drawText(serial, rightEdge, footerTop + footerH * 0.90f, codePaint)
}

private fun decodeResourceSafely(context: Context, resId: Int): Bitmap? =
    runCatching { BitmapFactory.decodeResource(context.resources, resId) }.getOrNull()
