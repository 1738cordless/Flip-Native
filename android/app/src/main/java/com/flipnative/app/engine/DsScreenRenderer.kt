package com.flipnative.app.engine

import android.graphics.RectF
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import com.flipnative.app.data.LogManager
import com.flipnative.app.model.ScreenLayoutMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

enum class SingleDisplayRole {
    DUAL_PANEL,        // Standard single-screen phone/handheld: renders both DS screens according to layout
    TOP_ONLY,          // Dual-screen handheld Display 0
    BOTTOM_ONLY        // Dual-screen handheld Display 1
}

/**
 * Hardware-accelerated OpenGL ES 3.0 renderer for Flip Native.
 * Supports pre-warmed GLSL ES 3.00 shader profiles, single-screen multi-layout modes,
 * instant screen swapping, dual-screen handheld roles, and exact stylus touch unprojection.
 */
class DsScreenRenderer(
    private val session: FlipSessionController,
    private val role: SingleDisplayRole = SingleDisplayRole.DUAL_PANEL
) : GLSurfaceView.Renderer {

    @Volatile var layoutMode: ScreenLayoutMode = ScreenLayoutMode.STACKED
    @Volatile var screensSwapped: Boolean = false
    @Volatile var keepAspectRatio: Boolean = true
    @Volatile var integerScaling: Boolean = false
    @Volatile var outputScale: Int = 1
    @Volatile private var pendingShaderSource: String? = null

    @Volatile var bottomScreenRectPx: RectF = RectF()
        private set

    private var surfaceW = 1
    private var surfaceH = 1
    private var program = 0
    private var drawLogCounter = 0
    private var nonBlackLogged = false
    private var uTexLoc = -1
    private var uTexSizeLoc = -1
    @Volatile private var redrawGeneration: Long = 0L
    private val texIds = IntArray(2)

    private val quadBuf: FloatBuffer = ByteBuffer.allocateDirect(4 * 4 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    private val vertexShaderSrc = """
        #version 300 es
        layout(location = 0) in vec2 aPos;
        layout(location = 1) in vec2 aTex;
        out vec2 vTexCoord;
        void main() {
            vTexCoord = aTex;
            gl_Position = vec4(aPos, 0.0, 1.0);
        }
    """.trimIndent()

    private val DEFAULT_FRAGMENT_SRC = """
        #version 300 es
        precision mediump float;
        in vec2 vTexCoord;
        out vec4 fragColor;
        uniform sampler2D uTexture;
        uniform vec2 uTexSize;
        void main() {
            fragColor = vec4(texture(uTexture, vTexCoord).bgr, 1.0);
        }
    """.trimIndent()

    private var activeFragmentSrc = DEFAULT_FRAGMENT_SRC

    fun setFragmentShaderSource(glslSource: String) {
        pendingShaderSource = glslSource
        redrawGeneration++
    }

    fun frameSequence(): Long = session.currentFrameSequence()
    fun addFrameSignal(listener: () -> Unit) { session.addFrameListener(listener) }
    fun removeFrameSignal(listener: () -> Unit) { session.removeFrameListener(listener) }
    fun redrawGeneration(): Long = redrawGeneration

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Pure OLED black behind every single-screen layout (stacked, side-by-side, hybrid, single focus)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_DITHER)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glGenTextures(2, texIds, 0)
        for (i in 0..1) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIds[i])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, 256, 192, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )
        }
        rebuildProgram(pendingShaderSource ?: activeFragmentSrc)
        pendingShaderSource = null
        LogManager.i(
            "GLRenderer",
            "Surface created • ${GLES30.glGetString(GLES30.GL_RENDERER)} • ${GLES30.glGetString(GLES30.GL_VERSION)} • program=$program"
        )
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceW = width.coerceAtLeast(1)
        surfaceH = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, surfaceW, surfaceH)
        LogManager.i("GLRenderer", "Surface resized: ${surfaceW}x${surfaceH}")
    }

    override fun onDrawFrame(gl: GL10?) {
        pendingShaderSource?.let {
            rebuildProgram(it)
            pendingShaderSource = null
        }

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        if (program == 0) {
            if (drawLogCounter == 0) LogManager.e("GLRenderer", "Draw skipped: shader program is 0")
            drawLogCounter++
            return
        }

        // Zero-copy upload straight from FlipSessionController's Direct ByteBuffers.
        // Single-display roles upload only the screen texture they actually draw.
        val needTopTex = role == SingleDisplayRole.DUAL_PANEL ||
            (role == SingleDisplayRole.TOP_ONLY && !screensSwapped) ||
            (role == SingleDisplayRole.BOTTOM_ONLY && screensSwapped)
        val needBottomTex = role == SingleDisplayRole.DUAL_PANEL ||
            (role == SingleDisplayRole.TOP_ONLY && screensSwapped) ||
            (role == SingleDisplayRole.BOTTOM_ONLY && !screensSwapped)
        session.withLatestFrameBuffers { topBuf, botBuf ->
            if (needTopTex) {
                topBuf.position(0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIds[0])
                GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, 256, 192, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, topBuf)
            }
            if (needBottomTex) {
                botBuf.position(0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIds[1])
                GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, 256, 192, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, botBuf)
            }

            if (!nonBlackLogged && needTopTex) {
                var nonZero = 0
                for (i in 0 until 256 * 192 step 97) {
                    if ((topBuf.getInt(i * 4) and 0x00FFFFFF) != 0) { nonZero++; break }
                }
                if (nonZero > 0) {
                    nonBlackLogged = true
                    LogManager.i("GLRenderer", "First non-black game frame received from core")
                }
            }
        }

        GLES30.glUseProgram(program)
        if (uTexLoc >= 0) GLES30.glUniform1i(uTexLoc, 0)
        if (uTexSizeLoc >= 0) GLES30.glUniform2f(uTexSizeLoc, 256f, 192f)

        val primaryTex = if (!screensSwapped) texIds[0] else texIds[1]
        val secondaryTex = if (!screensSwapped) texIds[1] else texIds[0]

        when (role) {
            SingleDisplayRole.TOP_ONLY -> {
                val rect = fitAspect(0f, 0f, surfaceW.toFloat(), surfaceH.toFloat(), 256f / 192f)
                drawQuad(primaryTex, rect)
                bottomScreenRectPx = if (screensSwapped) rect else RectF()
            }
            SingleDisplayRole.BOTTOM_ONLY -> {
                val rect = fitAspect(0f, 0f, surfaceW.toFloat(), surfaceH.toFloat(), 256f / 192f)
                drawQuad(secondaryTex, rect)
                bottomScreenRectPx = if (!screensSwapped) rect else RectF()
            }
            SingleDisplayRole.DUAL_PANEL -> {
                val (r1, r2) = computeLayoutRects(surfaceW.toFloat(), surfaceH.toFloat(), layoutMode)
                if (r1 != null) drawQuad(primaryTex, r1)
                if (r2 != null) drawQuad(secondaryTex, r2)
                bottomScreenRectPx = when {
                    layoutMode == ScreenLayoutMode.SINGLE_FOCUS -> if (screensSwapped) (r1 ?: RectF()) else RectF()
                    !screensSwapped -> r2 ?: RectF()
                    else -> r1 ?: RectF()
                }
            }
        }
        drawLogCounter++
        if (drawLogCounter == 1 || drawLogCounter % 180 == 0) {
            val err = GLES30.glGetError()
            LogManager.i("GLRenderer", "Draw #$drawLogCounter program=$program glError=$err frame=${surfaceW}x${surfaceH}")
        }
    }

    /**
     * Converts a view touch coordinate (px) into DS touch screen space (0..255, 0..191),
     * or returns null if the touch is outside the bottom screen.
     */
    fun mapTouchToDs(xPx: Float, yPx: Float): Pair<Int, Int>? {
        val r = bottomScreenRectPx
        if (r.isEmpty || !r.contains(xPx, yPx)) return null
        val nx = ((xPx - r.left) / r.width()).coerceIn(0f, 1f)
        val ny = ((yPx - r.top) / r.height()).coerceIn(0f, 1f)
        return (nx * 255f).toInt() to (ny * 191f).toInt()
    }

    private fun computeLayoutRects(w: Float, h: Float, mode: ScreenLayoutMode): Pair<RectF?, RectF?> {
        val aspect = 256f / 192f
        val gap = 8f
        return when (mode) {
            ScreenLayoutMode.SINGLE_FOCUS -> {
                fitAspect(0f, 0f, w, h, aspect) to null
            }
            ScreenLayoutMode.SIDE_BY_SIDE, ScreenLayoutMode.BOOK_VERTICAL -> {
                val halfW = (w - gap) / 2f
                val r1 = fitAspect(0f, 0f, halfW, h, aspect)
                val r2 = fitAspect(halfW + gap, 0f, halfW, h, aspect)
                r1 to r2
            }
            ScreenLayoutMode.HYBRID_TOP -> {
                if (w >= h) {
                    val mainW = w * 0.68f
                    val subW = w - mainW - gap
                    val r1 = fitAspect(0f, 0f, mainW, h, aspect)
                    val r2 = fitAspect(mainW + gap, h * 0.15f, subW, h * 0.7f, aspect)
                    r1 to r2
                } else {
                    val mainH = h * 0.62f
                    val r1 = fitAspect(0f, 0f, w, mainH, aspect)
                    val r2 = fitAspect(0f, mainH + gap, w, h - mainH - gap, aspect)
                    r1 to r2
                }
            }
            ScreenLayoutMode.HYBRID_BOTTOM -> {
                if (w >= h) {
                    val subW = w * 0.32f
                    val mainW = w - subW - gap
                    val r1 = fitAspect(0f, h * 0.15f, subW, h * 0.7f, aspect)
                    val r2 = fitAspect(subW + gap, 0f, mainW, h, aspect)
                    r1 to r2
                } else {
                    val subH = h * 0.38f
                    val r1 = fitAspect(0f, 0f, w, subH, aspect)
                    val r2 = fitAspect(0f, subH + gap, w, h - subH - gap, aspect)
                    r1 to r2
                }
            }
            ScreenLayoutMode.STACKED -> {
                val halfH = (h - gap) / 2f
                val r1 = fitAspect(0f, 0f, w, halfH, aspect)
                val r2 = fitAspect(0f, halfH + gap, w, halfH, aspect)
                r1 to r2
            }
        }
    }

    private fun fitAspect(x: Float, y: Float, boxW: Float, boxH: Float, aspect: Float): RectF {
        if (boxW <= 0f || boxH <= 0f) return RectF()
        if (!keepAspectRatio) return RectF(x, y, x + boxW, y + boxH)
        if (integerScaling) {
            val nativeW = 256f
            val nativeH = 192f
            val scale = minOf(boxW / nativeW, boxH / nativeH).toInt()
            if (scale >= 1) {
                val drawW = nativeW * scale
                val drawH = nativeH * scale
                val left = x + (boxW - drawW) / 2f
                val top = y + (boxH - drawH) / 2f
                return RectF(left, top, left + drawW, top + drawH)
            }
        }
        val boxAspect = boxW / boxH
        return if (boxAspect > aspect) {
            val drawH = boxH
            val drawW = drawH * aspect
            val left = x + (boxW - drawW) / 2f
            RectF(left, y, left + drawW, y + drawH)
        } else {
            val drawW = boxW
            val drawH = drawW / aspect
            val top = y + (boxH - drawH) / 2f
            RectF(x, top, x + drawW, top + drawH)
        }
    }

    private fun drawQuad(texId: Int, rect: RectF) {
        val leftNdc = (rect.left / surfaceW) * 2f - 1f
        val rightNdc = (rect.right / surfaceW) * 2f - 1f
        val topNdc = 1f - (rect.top / surfaceH) * 2f
        val bottomNdc = 1f - (rect.bottom / surfaceH) * 2f

        val verts = floatArrayOf(
            leftNdc, topNdc, 0f, 0f,
            leftNdc, bottomNdc, 0f, 1f,
            rightNdc, topNdc, 1f, 0f,
            rightNdc, bottomNdc, 1f, 1f
        )
        quadBuf.clear()
        quadBuf.put(verts)
        quadBuf.position(0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, quadBuf)
        quadBuf.position(2)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, quadBuf)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
    }

    private fun rebuildProgram(fragmentSrc: String) {
        if (program != 0) {
            GLES30.glDeleteProgram(program)
            program = 0
        }
        // Inject BGRA->RGBA swizzle helper if shader samples uTexture directly
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertexShaderSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSrc)
        if (vs == 0 || fs == 0) {
            LogManager.w("ShaderPipeline", "Custom shader failed to compile; falling back to default")
            val fallbackFs = compileShader(GLES30.GL_FRAGMENT_SHADER, activeFragmentSrc)
            program = linkProgram(vs, fallbackFs)
            return
        }
        activeFragmentSrc = fragmentSrc
        program = linkProgram(vs, fs)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (program == 0) {
            LogManager.w("ShaderPipeline", "Shader program failed to link; using built-in passthrough shader")
            val safeVs = compileShader(GLES30.GL_VERTEX_SHADER, vertexShaderSrc)
            val safeFs = compileShader(GLES30.GL_FRAGMENT_SHADER, DEFAULT_FRAGMENT_SRC)
            program = linkProgram(safeVs, safeFs)
            GLES30.glDeleteShader(safeVs)
            GLES30.glDeleteShader(safeFs)
        }
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, src)
        GLES30.glCompileShader(id)
        val status = IntArray(1)
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            LogManager.e("ShaderPipeline", "Shader compile error: ${GLES30.glGetShaderInfoLog(id)}")
            GLES30.glDeleteShader(id)
            return 0
        }
        return id
    }

    private fun linkProgram(vs: Int, fs: Int): Int {
        if (vs == 0 || fs == 0) return 0
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, vs)
        GLES30.glAttachShader(p, fs)
        GLES30.glLinkProgram(p)
        val status = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            LogManager.e("ShaderPipeline", "Program link error: ${GLES30.glGetProgramInfoLog(p)}")
            GLES30.glDeleteProgram(p)
            return 0
        }
        uTexLoc = GLES30.glGetUniformLocation(p, "uTexture")
        uTexSizeLoc = GLES30.glGetUniformLocation(p, "uTexSize")
        return p
    }
}
