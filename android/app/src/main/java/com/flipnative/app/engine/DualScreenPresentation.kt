package com.flipnative.app.engine

import android.app.Presentation
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.Display
import android.view.MotionEvent
import android.widget.FrameLayout
import com.flipnative.app.data.LogManager
import com.flipnative.app.model.ExternalDisplayMode
import com.flipnative.app.model.TextureFilterMode

class DualScreenPresentation(
    outerContext: Context,
    display: Display,
    private val session: FlipSessionController,
    private val shaderSource: String,
    private val mode: ExternalDisplayMode = ExternalDisplayMode.SECOND_SCREEN,
    private val integerScale: Boolean = false,
    private val textureFilter: TextureFilterMode = TextureFilterMode.SHARP
) : Presentation(outerContext, display) {

    private var glView: GLSurfaceView? = null
    private var renderer: DsScreenRenderer? = null
    private var frameListener: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val role = when (mode) {
            ExternalDisplayMode.CLONE -> SingleDisplayRole.DUAL_PANEL
            ExternalDisplayMode.TOP_ONLY -> SingleDisplayRole.TOP_ONLY
            ExternalDisplayMode.BOTTOM_ONLY, ExternalDisplayMode.SECOND_SCREEN -> SingleDisplayRole.BOTTOM_ONLY
            ExternalDisplayMode.OFF -> SingleDisplayRole.BOTTOM_ONLY
        }
        val r = DsScreenRenderer(session, role).apply {
            setFragmentShaderSource(shaderSource)
            integerScaling = integerScale
            this.textureFilter = textureFilter
        }
        renderer = r

        val view = GLSurfaceView(context).apply {
            setEGLContextClientVersion(3)
            setRenderer(r)
            setBackgroundColor(android.graphics.Color.BLACK)
            renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        val pt = r.mapTouchToDs(event.x, event.y)
                        if (pt != null) {
                            FlipNativeBridge.nativeTouchScreen(pt.first, pt.second)
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        FlipNativeBridge.nativeReleaseScreen()
                    }
                }
                true
            }
        }
        glView = view
        val listener: () -> Unit = { view.requestRender() }
        frameListener = listener
        session.addFrameListener(listener)
        setContentView(FrameLayout(context).apply { addView(view) })
        LogManager.i("DualScreen", "Presentation active on '${display.name}' (mode=${mode.id})")
    }

    fun setSwapped(swapped: Boolean) {
        renderer?.screensSwapped = swapped
        glView?.requestRender()
    }

    fun updateShader(glsl: String) {
        renderer?.setFragmentShaderSource(glsl)
        glView?.requestRender()
    }

    fun updateFilter(filter: TextureFilterMode) {
        renderer?.updateFilter(filter)
        glView?.requestRender()
    }

    override fun onStop() {
        frameListener?.let { session.removeFrameListener(it) }
        frameListener = null
        glView?.onPause()
        super.onStop()
    }
}
