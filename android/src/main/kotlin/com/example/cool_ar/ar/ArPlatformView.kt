package com.example.cool_ar.ar

import android.annotation.SuppressLint
import android.app.Activity
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import android.view.View
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.platform.PlatformView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Flutter PlatformView that hosts a GLSurfaceView for ARCore rendering.
 *
 * Each instance owns its own [ArManager] and [ArMethodChannelHandler].
 * The GLSurfaceView is the "surface" that ARCore renders the camera and
 * 3D content onto.
 *
 * Touch events are forwarded to [ArManager] for hit-testing.
 */
class ArPlatformView(
    private val activity: Activity,
    messenger: BinaryMessenger,
    eventEmitter: ArEventEmitter,
    private val onDisposed: (ArPlatformView) -> Unit,
) : PlatformView {

    private val glSurfaceView: GLSurfaceView
    private val arManager: ArManager
    private val methodChannelHandler: ArMethodChannelHandler
    private var disposed = false
    private var sessionStopped = false
    private var shouldResume = false
    private var renderThreadDetached = false
    private var releaseStarted: CountDownLatch? = null

    init {
        arManager = ArManager(activity, eventEmitter)

        // Set up MethodChannel handler — it delegates calls to arManager

        // Configure GLSurfaceView for ARCore
        glSurfaceView = object : GLSurfaceView(activity) {
            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                if (renderThreadDetached) releaseStarted = null
                renderThreadDetached = false
                if (!shouldResume || sessionStopped) onPause()
            }

            override fun onDetachedFromWindow() {
                // A platform view can be reattached to a new surface. Release
                // the old session before GLSurfaceView shuts down its GL thread.
                releaseNativeSession()
                releaseStarted?.await(500, TimeUnit.MILLISECONDS)
                renderThreadDetached = true
                super.onDetachedFromWindow()
            }
        }
        glSurfaceView.preserveEGLContextOnPause = true
        glSurfaceView.setEGLContextClientVersion(2)
        glSurfaceView.setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        glSurfaceView.setRenderer(arManager)
        glSurfaceView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        methodChannelHandler = ArMethodChannelHandler(
            messenger, arManager, ::queueCommand, ::stopSession,
        )

        // Forward touch events to ArManager for hit-testing
        @SuppressLint("ClickableViewAccessibility")
        glSurfaceView.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP && shouldResume) {
                val x = event.x
                val y = event.y
                queueCommand { arManager.onTap(x, y) }
            }
            true
        }
    }

    private fun queueCommand(command: () -> Unit): Boolean {
        if (sessionStopped || renderThreadDetached) return false
        glSurfaceView.queueEvent { command() }
        return true
    }

    override fun getView(): View = glSurfaceView

    override fun dispose() {
        if (disposed) return
        disposed = true
        stopSession()
        methodChannelHandler.dispose()
        onDisposed(this)
    }

    fun onResume() {
        if (sessionStopped) return
        shouldResume = true
        if (renderThreadDetached) return
        glSurfaceView.queueEvent(arManager::resume)
        glSurfaceView.onResume()
    }

    fun onPause() {
        if (sessionStopped) return
        shouldResume = false
        if (renderThreadDetached) return
        glSurfaceView.queueEvent(arManager::pause)
        glSurfaceView.onPause()
    }

    private fun stopSession() {
        if (sessionStopped) return
        sessionStopped = true
        shouldResume = false
        releaseNativeSession()
    }

    private fun releaseNativeSession() {
        if (releaseStarted != null || renderThreadDetached) return
        val started = CountDownLatch(1)
        releaseStarted = started
        glSurfaceView.queueEvent {
            started.countDown()
            arManager.destroy()
        }
        glSurfaceView.onPause()
    }
}
