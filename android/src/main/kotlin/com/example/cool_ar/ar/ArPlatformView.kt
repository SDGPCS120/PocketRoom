package com.example.cool_ar.ar

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.SurfaceTexture
import android.opengl.GLSurfaceView
import android.util.AtomicFile
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.platform.PlatformView
import java.io.File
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

    private val root = FrameLayout(activity)
    private val glSurfaceView: GLSurfaceView
    private val arManager: ArManager
    private val methodChannelHandler: ArMethodChannelHandler
    private var disposed = false
    private var sessionStopped = false
    private var shouldResume = false
    private var renderThreadDetached = false
    private var releaseStarted: CountDownLatch? = null

    init {
        val gestures = GestureManager()
        val outline = SelectionOutline(activity)
        arManager = ArManager(
            activity, eventEmitter, gestures,
            ViewConfiguration.get(activity).scaledTouchSlop.toFloat(), outline::show,
        )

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
            messenger, arManager, AssetRepository(activity.applicationContext)::load,
            ::queueCommand, ::stopSession, AtomicFile(File(activity.filesDir, "cool_ar_scene.json")),
        )

        // Forward touch events to ArManager for hit-testing
        @SuppressLint("ClickableViewAccessibility")
        glSurfaceView.setOnTouchListener { _, event ->
            if (shouldResume && !sessionStopped) gestures.capture(event)
            true
        }
        root.addView(glSurfaceView, FrameLayout.LayoutParams(-1, -1))
        root.addView(createModelOverlay(), FrameLayout.LayoutParams(-1, -1))
        root.addView(outline, FrameLayout.LayoutParams(-1, -1))
    }

    private fun createModelOverlay(): TextureView = TextureView(activity).apply {
        isOpaque = false
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            private var output: Surface? = null

            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                val bufferWidth = modelBufferSize(width)
                val bufferHeight = modelBufferSize(height)
                texture.setDefaultBufferSize(bufferWidth, bufferHeight)
                val surface = Surface(texture)
                if (queueCommand { arManager.setFurnitureSurface(surface, bufferWidth, bufferHeight) }) {
                    output = surface
                } else {
                    surface.release()
                }
            }

            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                val bufferWidth = modelBufferSize(width)
                val bufferHeight = modelBufferSize(height)
                texture.setDefaultBufferSize(bufferWidth, bufferHeight)
                queueCommand { arManager.resizeFurnitureSurface(bufferWidth, bufferHeight) }
            }

            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit

            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                val surface = output ?: return true
                output = null
                if (queueCommand {
                    try {
                        arManager.setFurnitureSurface(null, 0, 0)
                    } finally {
                        surface.release()
                        texture.release()
                    }
                }) return false
                surface.release()
                return true
            }
        }
    }

    // TextureView scales this buffer to the camera view; both keep the same aspect ratio.
    private fun modelBufferSize(size: Int) = (size / 2).coerceAtLeast(1)

    private fun queueCommand(command: () -> Unit): Boolean {
        if (sessionStopped || renderThreadDetached) return false
        glSurfaceView.queueEvent { command() }
        return true
    }

    override fun getView(): View = root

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
