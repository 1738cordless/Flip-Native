package com.flipnative.app.engine

import android.graphics.RectF
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import com.flipnative.app.data.LogManager
import com.flipnative.app.model.ScreenLayoutMode
import com.flipnative.app.model.TextureFilterMode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicLong
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

enum class SingleDisplayRole {
    DUAL_PANEL,
    TOP_ONLY,
    BOTTOM_ONLY
}

/**
 * Hardware-accelerated OpenGL ES 3.0 DS Screen Renderer.
 * Supports 13 GLSL ES 3.00 shaders, all 7 single-screen layouts (including true rotated Book Mode),
 * configurable screen gap & hybrid ratio, Nearest/Linear/Sharp filtering, integer scaling,
 * dual-screen Presentation roles, and exact stylus touch unprojection.
 */
class DsScreenRenderer(
    private val session: FlipSessionController,
    private val role: SingleDisplayRole = SingleDisplayRole.DUAL_PANEL
) : GLSurfaceView.Renderer {

    /** Immutable snapshot of the touch surface so rect + rotation are always read together. */
    private data class TouchTarget(val rect: RectF, val rotatedBook: Boolean)

    @Volatile private var layoutModeRaw: ScreenLayoutMode = ScreenLayoutMode.STACKED
    @Volatile private var screensSwappedRaw: Boolean = false
    @Volatile private var keepAspectRatioRaw: Boolean = true
    @Volatile private var integerScalingRaw: Boolean = false
    @Volatile private var screenGapPxRaw: Float = 8f
    @Volatile private var hybridRatioRaw: Float = 0.68f
    @Volatile private var textureFilterRaw: TextureFilterMode = TextureFilterMode.SHARP
    @Volatile private var pendingShaderSource: String? = null
    @Volatile private var pendingFilterUpdate: Boolean = false

    @Volatile private var touchTarget: TouchTarget = TouchTarget(RectF(), false)

    /** Rect (surface pixels) of the DS touch screen for the current layout + swap state; empty if not shown. */
    val bottomScreenRectPx: RectF get() = touchTarget.rect
    val bottomScreenRotatedBook: Boolean get() = touchTarget.rotatedBook

    /**
     * Display settings are observable: changing any of them schedules a redraw so a parked
     * render thread (e.g. quick menu open, no new game frames) still repaints immediately.
     */
    var layoutMode: ScreenLayoutMode
        get() = layoutModeRaw
        set(value) {
            if (layoutModeRaw != value) {
                layoutModeRaw = value
                requestRedraw()
            }
        }

    var screensSwapped: Boolean
        get() = screensSwappedRaw
        set(value) {
            if (screensSwappedRaw != value) {
                screensSwappedRaw = value
                requestRedraw()
            }
        }

    var keepAspectRatio: Boolean
        get() = keepAspectRatioRaw
        set(value) {
            if (keepAspectRatioRaw != value) {
                keepAspectRatioRaw = value
                requestRedraw()
            }
        }

    var integerScaling: Boolean
        get() = integerScalingRaw
        set(value) {
            if (integerScalingRaw != value) {
                integerScalingRaw = value
                requestRedraw()
            }
        }

    var screenGapPx: Float
        get() = screenGapPxRaw
        set(value) {
            val safe = if (value.isFinite()) value else 0f
            if (screenGapPxRaw != safe) {
                screenGapPxRaw = safe
                requestRedraw()
            }
        }

    var hybridRatio: Float
        get() = hybridRatioRaw
        set(value) {
            val safe = if (value.isFinite()) value.coerceIn(0.55f, 0.82f) else 0.68f
            if (hybridRatioRaw != safe) {
                hybridRatioRaw = safe
                requestRedraw()
            }
        }

    var textureFilter: TextureFilterMode
        get() = textureFilterRaw
        set(value) {
            if (textureFilterRaw != value) {
                textureFilterRaw = value
                pendingFilterUpdate = true
                requestRedraw()
            }
        }

    private var surfaceW = 1
    private var surfaceH = 1
    private var program = 0
    private var uTexLoc = -1
    private var uTexSizeLoc = -1
    private val redrawCounter = AtomicLong(0L)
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
        requestRedraw()
    }

    fun updateFilter(mode: TextureFilterMode) {
        textureFilterRaw = mode
        pendingFilterUpdate = true
        requestRedraw()
    }

    fun requestRedraw() {
        redrawCounter.incrementAndGet()
    }

    fun frameSequence(): Long = session.currentFrameSequence()
    fun addFrameSignal(listener: () -> Unit) { session.addFrameListener(listener) }
    fun removeFrameSignal(listener: () -> Unit) { session.removeFrameListener(listener) }
    fun redrawGeneration(): Long = redrawCounter.get()

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_DITHER)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glGenTextures(2, texIds, 0)
        for (i in 0..1) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIds[i])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, 256, 192, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )
        }
        applyTextureFilterParams()
        rebuildProgram(pendingShaderSource ?: activeFragmentSrc)
        pendingShaderSource = null
    }

    private fun applyTextureFilterParams() {
        val glFilter = if (textureFilter == TextureFilterMode.NEAREST) GLES30.GL_NEAREST else GLES30.GL_LINEAR
        for (i in 0..1) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIds[i])
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, glFilter)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, glFilter)
        }
        pendingFilterUpdate = false
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceW = width.coerceAtLeast(1)
        surfaceH = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, surfaceW, surfaceH)
        // Geometry changed: drop the stale touch mapping until the next layout pass.
        touchTarget = TouchTarget(RectF(), false)
        requestRedraw()
    }

    override fun onDrawFrame(gl: GL10?) {
        pendingShaderSource?.let {
            rebuildProgram(it)
            pendingShaderSource = null
        }
        if (pendingFilterUpdate) {
            applyTextureFilterParams()
        }

        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        if (program == 0) {
            publishTouchTarget(RectF(), false)
            return
        }

        val swapped = screensSwapped
        val needTopTex = role == SingleDisplayRole.DUAL_PANEL ||
            (role == SingleDisplayRole.TOP_ONLY && !swapped) ||
            (role == SingleDisplayRole.BOTTOM_ONLY && swapped)
        val needBottomTex = role == SingleDisplayRole.DUAL_PANEL ||
            (role == SingleDisplayRole.TOP_ONLY && swapped) ||
            (role == SingleDisplayRole.BOTTOM_ONLY && !swapped)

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
        }

        GLES30.glUseProgram(program)
        if (uTexLoc >= 0) GLES30.glUniform1i(uTexLoc, 0)
        if (uTexSizeLoc >= 0) GLES30.glUniform2f(uTexSizeLoc, 256f, 192f)

        val primaryTex = if (!swapped) texIds[0] else texIds[1]
        val secondaryTex = if (!swapped) texIds[1] else texIds[0]

        val w = surfaceW.coerceAtLeast(1).toFloat()
        val h = surfaceH.coerceAtLeast(1).toFloat()

        var touchRect = RectF()
        var touchRotated = false

        when (role) {
            SingleDisplayRole.TOP_ONLY -> {
                val rect = fitAspect(0f, 0f, w, h, LANDSCAPE_ASPECT)
                if (rect.isDrawable()) drawQuad(primaryTex, rect)
                // Only the bottom DS screen accepts stylus input.
                if (swapped && rect.isDrawable()) {
                    touchRect = rect
                    touchRotated = false
                }
            }
            SingleDisplayRole.BOTTOM_ONLY -> {
                val rect = fitAspect(0f, 0f, w, h, LANDSCAPE_ASPECT)
                if (rect.isDrawable()) drawQuad(secondaryTex, rect)
                if (!swapped && rect.isDrawable()) {
                    touchRect = rect
                    touchRotated = false
                }
            }
            SingleDisplayRole.DUAL_PANEL -> {
                val mode = layoutMode
                if (mode == ScreenLayoutMode.BOOK_VERTICAL) {
                    val gap = sanitizedGap(w)
                    val halfW = ((w - gap) / 2f).coerceAtLeast(0f)
                    // Rotated 90° CCW book mode: aspect is 192/256 = 0.75
                    val r1 = fitAspect(0f, 0f, halfW, h, BOOK_ASPECT)
                    val r2 = fitAspect(halfW + gap, 0f, halfW, h, BOOK_ASPECT)
                    if (r1.isDrawable()) drawQuadRotatedBook(primaryTex, r1)
                    if (r2.isDrawable()) drawQuadRotatedBook(secondaryTex, r2)
                    val touch = if (!swapped) r2 else r1
                    if (touch.isDrawable()) {
                        touchRect = touch
                        touchRotated = true
                    }
                } else {
                    val (r1, r2) = computeLayoutRects(w, h, mode)
                    when (mode) {
                        ScreenLayoutMode.SINGLE_TOP -> {
                            if (r1 != null && r1.isDrawable()) drawQuad(primaryTex, r1)
                            if (swapped && r1 != null && r1.isDrawable()) touchRect = r1
                        }
                        ScreenLayoutMode.SINGLE_BOTTOM -> {
                            if (r1 != null && r1.isDrawable()) drawQuad(secondaryTex, r1)
                            if (!swapped && r1 != null && r1.isDrawable()) touchRect = r1
                        }
                        else -> {
                            if (r1 != null && r1.isDrawable()) drawQuad(primaryTex, r1)
                            if (r2 != null && r2.isDrawable()) drawQuad(secondaryTex, r2)
                            val touch = if (!swapped) r2 else r1
                            if (touch != null && touch.isDrawable()) touchRect = touch
                        }
                    }
                }
            }
        }

        publishTouchTarget(touchRect, touchRotated)
    }

    fun mapTouchToDs(xPx: Float, yPx: Float): Pair<Int, Int>? {
        if (!xPx.isFinite() || !yPx.isFinite()) return null
        val target = touchTarget
        val r = target.rect
        if (!r.isDrawable()) return null
        if (!r.contains(xPx, yPx)) return null
        val nx = ((xPx - r.left) / r.width()).coerceIn(0f, 1f)
        val ny = ((yPx - r.top) / r.height()).coerceIn(0f, 1f)
        return if (target.rotatedBook) {
            ((1f - ny) * 255f).toInt().coerceIn(0, 255) to (nx * 191f).toInt().coerceIn(0, 191)
        } else {
            (nx * 255f).toInt().coerceIn(0, 255) to (ny * 191f).toInt().coerceIn(0, 191)
        }
    }

    private fun publishTouchTarget(rect: RectF, rotated: Boolean) {
        touchTarget = if (rect.isDrawable()) {
            TouchTarget(RectF(rect), rotated)
        } else {
            TouchTarget(RectF(), false)
        }
    }

    /** Gap is clamped so the available axis always retains a positive half; no negative box sizes. */
    private fun sanitizedGap(available: Float): Float {
        val raw = screenGapPx
        val gap = if (raw.isFinite()) raw.coerceAtLeast(0f) else 0f
        return gap.coerceAtMost((available - 2f).coerceAtLeast(0f))
    }

    private fun computeLayoutRects(w: Float, h: Float, mode: ScreenLayoutMode): Pair<RectF?, RectF?> {
        val safeW = if (w.isFinite() && w > 0f) w else 1f
        val safeH = if (h.isFinite() && h > 0f) h else 1f
        val mainFrac = hybridRatio.coerceIn(0.55f, 0.82f)
        return when (mode) {
            ScreenLayoutMode.SINGLE_TOP, ScreenLayoutMode.SINGLE_BOTTOM -> {
                fitAspect(0f, 0f, safeW, safeH, LANDSCAPE_ASPECT) to null
            }
            ScreenLayoutMode.SIDE_BY_SIDE, ScreenLayoutMode.BOOK_VERTICAL -> {
                val gap = sanitizedGap(safeW)
                val halfW = ((safeW - gap) / 2f).coerceAtLeast(0f)
                val r1 = fitAspect(0f, 0f, halfW, safeH, LANDSCAPE_ASPECT)
                val r2 = fitAspect(halfW + gap, 0f, halfW, safeH, LANDSCAPE_ASPECT)
                r1 to r2
            }
            ScreenLayoutMode.HYBRID_TOP -> {
                if (safeW >= safeH) {
                    val gap = sanitizedGap(safeW)
                    val avail = (safeW - gap).coerceAtLeast(1f)
                    val mainW = avail * mainFrac
                    val subW = (avail - mainW).coerceAtLeast(1f)
                    val r1 = fitAspect(0f, 0f, mainW, safeH, LANDSCAPE_ASPECT)
                    val r2 = fitAspect(mainW + gap, 0f, subW, safeH, LANDSCAPE_ASPECT)
                    r1 to r2
                } else {
                    val gap = sanitizedGap(safeH)
                    val avail = (safeH - gap).coerceAtLeast(1f)
                    val mainH = avail * mainFrac
                    val subH = (avail - mainH).coerceAtLeast(1f)
                    val r1 = fitAspect(0f, 0f, safeW, mainH, LANDSCAPE_ASPECT)
                    val r2 = fitAspect(0f, mainH + gap, safeW, subH, LANDSCAPE_ASPECT)
                    r1 to r2
                }
            }
            ScreenLayoutMode.HYBRID_BOTTOM -> {
                if (safeW >= safeH) {
                    val gap = sanitizedGap(safeW)
                    val avail = (safeW - gap).coerceAtLeast(1f)
                    val subW = avail * (1f - mainFrac)
                    val mainW = (avail - subW).coerceAtLeast(1f)
                    val r1 = fitAspect(0f, 0f, subW, safeH, LANDSCAPE_ASPECT)
                    val r2 = fitAspect(subW + gap, 0f, mainW, safeH, LANDSCAPE_ASPECT)
                    r1 to r2
                } else {
                    val gap = sanitizedGap(safeH)
                    val avail = (safeH - gap).coerceAtLeast(1f)
                    val subH = avail * (1f - mainFrac)
                    val mainH = (avail - subH).coerceAtLeast(1f)
                    val r1 = fitAspect(0f, 0f, safeW, subH, LANDSCAPE_ASPECT)
                    val r2 = fitAspect(0f, subH + gap, safeW, mainH, LANDSCAPE_ASPECT)
                    r1 to r2
                }
            }
            ScreenLayoutMode.STACKED -> {
                val gap = sanitizedGap(safeH)
                val halfH = ((safeH - gap) / 2f).coerceAtLeast(0f)
                val r1 = fitAspect(0f, 0f, safeW, halfH, LANDSCAPE_ASPECT)
                val r2 = fitAspect(0f, halfH + gap, safeW, halfH, LANDSCAPE_ASPECT)
                r1 to r2
            }
        }
    }

    private fun fitAspect(x: Float, y: Float, boxW: Float, boxH: Float, aspect: Float): RectF {
        if (!x.isFinite() || !y.isFinite() || !boxW.isFinite() || !boxH.isFinite()) return RectF()
        if (!aspect.isFinite() || aspect <= 0f) return RectF()
        if (boxW <= 0f || boxH <= 0f) return RectF()
        if (!keepAspectRatio) return sanitizeRect(RectF(x, y, x + boxW, y + boxH))
        if (integerScaling) {
            val nativeW = if (aspect < 1f) 192f else 256f
            val nativeH = if (aspect < 1f) 256f else 192f
            val scale = minOf(boxW / nativeW, boxH / nativeH).toInt().coerceAtMost(4096)
            if (scale >= 1) {
                val drawW = nativeW * scale
                val drawH = nativeH * scale
                val left = x + (boxW - drawW) / 2f
                val top = y + (boxH - drawH) / 2f
                return sanitizeRect(RectF(left, top, left + drawW, top + drawH))
            }
        }
        val boxAspect = boxW / boxH
        return if (boxAspect > aspect) {
            val drawH = boxH
            val drawW = drawH * aspect
            val left = x + (boxW - drawW) / 2f
            sanitizeRect(RectF(left, y, left + drawW, y + drawH))
        } else {
            val drawW = boxW
            val drawH = drawW / aspect
            val top = y + (boxH - drawH) / 2f
            sanitizeRect(RectF(x, top, x + drawW, top + drawH))
        }
    }

    private fun sanitizeRect(r: RectF): RectF {
        if (!r.left.isFinite() || !r.top.isFinite() || !r.right.isFinite() || !r.bottom.isFinite()) return RectF()
        if (r.right <= r.left || r.bottom <= r.top) return RectF()
        return r
    }

    private fun RectF.isDrawable(): Boolean =
        !isEmpty && width() > 0f && height() > 0f &&
            left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite()

    private fun drawQuad(texId: Int, rect: RectF) {
        if (!rect.isDrawable()) return
        val leftNdc = (rect.left / surfaceW) * 2f - 1f
        val rightNdc = (rect.right / surfaceW) * 2f - 1f
        val topNdc = 1f - (rect.top / surfaceH) * 2f
        val bottomNdc = 1f - (rect.bottom / surfaceH) * 2f
        drawVerts(
            texId,
            floatArrayOf(
                leftNdc, topNdc, 0f, 0f,
                leftNdc, bottomNdc, 0f, 1f,
                rightNdc, topNdc, 1f, 0f,
                rightNdc, bottomNdc, 1f, 1f
            )
        )
    }

    private fun drawQuadRotatedBook(texId: Int, rect: RectF) {
        if (!rect.isDrawable()) return
        val leftNdc = (rect.left / surfaceW) * 2f - 1f
        val rightNdc = (rect.right / surfaceW) * 2f - 1f
        val topNdc = 1f - (rect.top / surfaceH) * 2f
        val bottomNdc = 1f - (rect.bottom / surfaceH) * 2f
        // 90° CCW rotation for vertical book-mode DS titles (Brain Age, Hotel Dusk, Ninja Gaiden)
        drawVerts(
            texId,
            floatArrayOf(
                leftNdc, topNdc, 1f, 0f,
                leftNdc, bottomNdc, 0f, 0f,
                rightNdc, topNdc, 1f, 1f,
                rightNdc, bottomNdc, 0f, 1f
            )
        )
    }

    private fun drawVerts(texId: Int, verts: FloatArray) {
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
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertexShaderSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSrc)
        if (vs == 0 || fs == 0) {
            LogManager.w("ShaderPipeline", "Custom shader failed; falling back")
            val fallbackFs = compileShader(GLES30.GL_FRAGMENT_SHADER, activeFragmentSrc)
            program = linkProgram(vs, fallbackFs)
            return
        }
        activeFragmentSrc = fragmentSrc
        program = linkProgram(vs, fs)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (program == 0) {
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

    companion object {
        private const val LANDSCAPE_ASPECT = 256f / 192f
        private const val BOOK_ASPECT = 192f / 256f
    }
}
