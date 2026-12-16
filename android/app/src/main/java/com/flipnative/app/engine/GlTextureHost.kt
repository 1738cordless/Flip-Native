package com.flipnative.app.engine

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.view.TextureView
import com.flipnative.app.data.LogManager
import java.util.concurrent.locks.LockSupport

/**
 * TextureView-backed GLES 3.0 host. Unlike GLSurfaceView (a SurfaceView whose separate
 * surface sits behind the app window and can be hidden by Compose layers), TextureView
 * renders into a regular view texture so the game is always composited in-order beneath
 * Compose overlays (touch controls, quick menu, HUD).
 */
class GlTextureHost(
    context: Context,
    private val renderer: DsScreenRenderer
) : TextureView(context), TextureView.SurfaceTextureListener {

    @Volatile private var running = false
    private var renderThread: Thread? = null
    @Volatile private var pendingW = 1
    @Volatile private var pendingH = 1
    @Volatile private var resizePending = false
    private val wakeLock = Object()

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(surfaceTexture: android.graphics.SurfaceTexture, width: Int, height: Int) {
        startRenderThread(width, height)
    }

    override fun onSurfaceTextureSizeChanged(surfaceTexture: android.graphics.SurfaceTexture, width: Int, height: Int) {
        pendingW = width.coerceAtLeast(1)
        pendingH = height.coerceAtLeast(1)
        resizePending = true
        synchronized(wakeLock) { wakeLock.notifyAll() }
    }

    override fun onSurfaceTextureDestroyed(surfaceTexture: android.graphics.SurfaceTexture): Boolean {
        stopRenderThread()
        return true
    }

    override fun onSurfaceTextureUpdated(surfaceTexture: android.graphics.SurfaceTexture) {}

    fun stopRenderThread() {
        running = false
        synchronized(wakeLock) { wakeLock.notifyAll() }
        val t = renderThread
        renderThread = null
        runCatching { t?.join(600) }
    }

    private fun startRenderThread(width: Int, height: Int) {
        stopRenderThread()
        running = true
        renderThread = Thread({
            var display: EGLDisplay? = null
            var context: EGLContext? = null
            var surface: EGLSurface? = null
            try {
                display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                val version = IntArray(2)
                if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) {
                    LogManager.e("GLRenderer", "EGL initialize failed")
                    return@Thread
                }
                val configAttrs = intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_NONE
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val numConfigs = IntArray(1)
                if (!EGL14.eglChooseConfig(display, configAttrs, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] < 1) {
                    LogManager.e("GLRenderer", "EGL choose config failed")
                    return@Thread
                }
                val config = configs[0]!!
                val contextAttrs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
                context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttrs, 0)
                val st = this.surfaceTexture
                surface = EGL14.eglCreateWindowSurface(display, config, st, intArrayOf(EGL14.EGL_NONE), 0)
                if (context == EGL14.EGL_NO_CONTEXT || surface == EGL14.EGL_NO_SURFACE) {
                    LogManager.e("GLRenderer", "EGL context/surface creation failed")
                    return@Thread
                }
                if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                    LogManager.e("GLRenderer", "EGL makeCurrent failed")
                    return@Thread
                }
                pendingW = width.coerceAtLeast(1)
                pendingH = height.coerceAtLeast(1)
                renderer.onSurfaceCreated(null, null)
                renderer.onSurfaceChanged(null, pendingW, pendingH)
                resizePending = false
                val frameWake = { synchronized(wakeLock) { wakeLock.notifyAll() } }
                renderer.addFrameSignal(frameWake)
                try {
                    var resizeLogged = false
                    var lastSeq = -1L
                    var lastRedraw = -1L
                    while (running) {
                        var didResize = false
                        if (resizePending) {
                            resizePending = false
                            didResize = true
                            renderer.onSurfaceChanged(null, pendingW, pendingH)
                            if (!resizeLogged) {
                                resizeLogged = true
                                LogManager.i("GLRenderer", "TextureView resized: ${pendingW}x${pendingH}")
                            }
                        }
                        val seq = renderer.frameSequence()
                        val redraw = renderer.redrawGeneration()
                        if (!didResize && seq == lastSeq && redraw == lastRedraw) {
                            // No new game frame or shader change: park instead of redrawing/uploading.
                            synchronized(wakeLock) {
                                if (running && !resizePending && renderer.frameSequence() == lastSeq && renderer.redrawGeneration() == lastRedraw) {
                                    runCatching { wakeLock.wait(200L) }
                                }
                            }
                            continue
                        }
                        renderer.onDrawFrame(null)
                        EGL14.eglSwapBuffers(display, surface)
                        lastSeq = renderer.frameSequence()
                        lastRedraw = renderer.redrawGeneration()
                    }
                } finally {
                    renderer.removeFrameSignal(frameWake)
                }
            } catch (t: Throwable) {
                LogManager.e("GLRenderer", "GL render thread error", t)
            } finally {
                runCatching { EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT) }
                runCatching { surface?.let { if (it != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, it) } }
                runCatching { context?.let { if (it != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, it) } }
                runCatching { display?.let { if (it != EGL14.EGL_NO_DISPLAY) EGL14.eglTerminate(it) } }
            }
        }, "FlipNativeGL").apply {
            priority = Thread.MAX_PRIORITY - 2
            start()
        }
    }

    companion object {
        private const val EGL_OPENGL_ES3_BIT = 0x40
    }
}
