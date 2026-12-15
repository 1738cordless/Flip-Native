package com.flipnative.app.engine

import android.app.Presentation
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.Display
import android.view.MotionEvent
import android.widget.FrameLayout
import com.flipnative.app.data.LogManager

/**
 * Secondary display Presentation for dual-screen Android handhelds
 * (e.g. AYN Thor, Ayaneo Pocket DS, Surface Duo, LG Dual Screen).
 * Renders the Bottom DS Touch Screen natively on Display 1 and forwards stylus touch directly!
 */
class DualScreenPresentation(
    outerContext: Context,
    display: Display,
    private val session: FlipSessionController,
    private val shaderSource: String
) : Presentation(outerContext, display) {

    private var glView: GLSurfaceView? = null
    private var renderer: DsScreenRenderer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val r = DsScreenRenderer(session, SingleDisplayRole.BOTTOM_ONLY).apply {
            setFragmentShaderSource(shaderSource)
        }
        renderer = r

        val view = GLSurfaceView(context).apply {
            setEGLContextClientVersion(3)
            setRenderer(r)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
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
        setContentView(FrameLayout(context).apply { addView(view) })
        LogManager.i("DualScreen", "Presentation active on secondary display '${display.name}' (id=${display.displayId})")
    }

    fun setSwapped(swapped: Boolean) {
        renderer?.screensSwapped = swapped
    }

    fun updateShader(glsl: String) {
        renderer?.setFragmentShaderSource(glsl)
    }

    override fun onStop() {
        glView?.onPause()
        super.onStop()
    }
}
