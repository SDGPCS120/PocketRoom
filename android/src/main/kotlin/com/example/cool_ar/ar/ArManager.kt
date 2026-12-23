package com.example.cool_ar.ar

import android.app.Activity
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import com.google.ar.core.*
import com.google.ar.core.exceptions.*
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Manages the ARCore session, rendering, plane detection, and cube placement.
 *
 * This class is NOT a singleton. Each [ArPlatformView] owns its own instance.
 * It implements [GLSurfaceView.Renderer] to handle the OpenGL draw loop.
 *
 * Responsibilities:
 * - Create and configure an ARCore [Session]
 * - Render the camera background
 * - Detect planes and report tracking state
 * - Handle tap → hit-test → anchor → draw cube
 */
class ArManager internal constructor(
    private val activity: Activity,
    private val eventEmitter: ArEventEmitter,
    private val gestures: GestureManager,
    private val touchSlop: Float,
    private val showSelection: (ProjectedSelection?) -> Unit,
) : GLSurfaceView.Renderer {

    companion object {
        private const val TAG = "ArManager"
    }

    private var session: Session? = null
    private var sessionConfigured = false
    private var sessionReadySent = false
    private var sessionResumed = false

    // Display rotation helper
    private var displayRotationHelper: DisplayRotationHelper? = null

    // Camera background renderer
    private var backgroundRenderer: BackgroundRenderer? = null
    private var cameraTextureBound = false

    private val anchors = AnchorManager()
    private val objects = ObjectRegistry(anchors)
    private val selection = SelectionManager(eventEmitter)
    private val picking = SceneProjection()
    private val scene = SceneManager(objects, eventEmitter,
        activeSession = { session.takeIf { sessionResumed && lastTrackingState == TrackingState.TRACKING } },
        renderer = ::requireFurnitureRenderer,
        beforeReplace = ::resetInteraction,
    )
    private var duplicateId: String? = null
    private val viewMatrix = FloatArray(16)
    private val projectionMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val cameraMatrix = FloatArray(16)
    private var furnitureRenderer: FurnitureRenderer? = null
    private var furnitureSurface: Surface? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0

    // Pending cube config from Flutter (set by placeObject, consumed on next frame)
    private var pendingCubeConfig: CubeConfig? = null

    // Track previous tracking state to avoid spamming events
    private var lastTrackingState: TrackingState? = null
    private var lastTrackingLog: Pair<TrackingState, TrackingFailureReason>? = null
    private var nextTrackingLogAt = 0L

    // Simple cube renderer
    private var cubeRenderer: CubeRenderer? = null

    /**
     * Called by Flutter via MethodChannel to place a cube at the next tap hit-test.
     */
    fun placeObject(color: FloatArray, size: Float) {
        requireSceneAvailable()
        require(size.isFinite() && size > 0 && color.all { it in 0f..1f }) { "Invalid cube dimensions or color." }
        scene.discardArmed()
        furnitureRenderer?.disarm()
        duplicateId = null
        pendingCubeConfig = CubeConfig(color, size)
    }

    // ─── GLSurfaceView.Renderer ───────────────────────────────────────────

    fun setFurnitureSurface(surface: Surface?, width: Int, height: Int) {
        furnitureSurface = surface
        surfaceWidth = width
        surfaceHeight = height
        furnitureRenderer?.setSurface(surface, width, height)
    }

    fun resizeFurnitureSurface(width: Int, height: Int) {
        surfaceWidth = width
        surfaceHeight = height
        furnitureRenderer?.resize(width, height)
    }

    internal fun prepareModel(
        source: String?, bytes: ByteArray, width: Float,
        done: (Result<FurnitureRenderer.Bounds>) -> Unit,
    ) {
        try {
            requireSceneAvailable()
            scene.discardArmed()
            val renderer = requireFurnitureRenderer()
            pendingCubeConfig = null
            duplicateId = null
            renderer.prepare(source, bytes, width, done)
        } catch (error: Exception) {
            done(Result.failure(error))
        } catch (error: LinkageError) {
            done(Result.failure(error))
        }
    }

    private fun requireFurnitureRenderer(): FurnitureRenderer {
        furnitureRenderer?.let { return it }
        val surface = furnitureSurface?.takeIf { it.isValid }
            ?: error("The model display is not ready yet.")
        return FurnitureRenderer.create().also {
            furnitureRenderer = it
            it.setSurface(surface, surfaceWidth, surfaceHeight)
        }
    }

    private fun requireSceneAvailable() = check(!scene.isLoading) { "A layout is loading." }

    fun exportScene() = scene.export()

    internal fun restoreScene(snapshot: SceneSnapshot, assets: SceneAssetLoader, done: (Result<Boolean>) -> Unit) {
        requireSceneAvailable()
        gestures.reset()
        scene.restore(snapshot, assets, done)
    }

    internal fun navigateScene(offset: Int, assets: SceneAssetLoader, done: (Result<Boolean>) -> Unit) {
        requireSceneAvailable()
        gestures.reset()
        scene.navigate(offset, assets, done)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.1f, 0.1f, 0.1f, 1.0f)

        try {
            backgroundRenderer = BackgroundRenderer()
            cameraTextureBound = false
            cubeRenderer = CubeRenderer()

            if (session == null) {
                val arSession = Session(activity)
                session = arSession
                val arConfig = Config(arSession).apply {
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                    // Let the camera pace frame processing on the GL thread.
                    updateMode = Config.UpdateMode.BLOCKING
                    depthMode = Config.DepthMode.DISABLED
                }
                arSession.configure(arConfig)
                sessionConfigured = true
                displayRotationHelper = DisplayRotationHelper(activity)
            }
            resume()
        } catch (e: UnavailableArcoreNotInstalledException) {
            eventEmitter.emitError("ARCore is not installed")
            Log.e(TAG, "ARCore not installed", e)
        } catch (e: UnavailableApkTooOldException) {
            eventEmitter.emitError("ARCore APK is too old, please update")
            Log.e(TAG, "ARCore APK too old", e)
        } catch (e: UnavailableSdkTooOldException) {
            eventEmitter.emitError("App SDK is too old for this ARCore version")
            Log.e(TAG, "SDK too old", e)
        } catch (e: UnavailableDeviceNotCompatibleException) {
            eventEmitter.emitError("This device does not support AR")
            Log.e(TAG, "Device not compatible", e)
        } catch (e: Exception) {
            eventEmitter.emitError("Failed to create AR session: ${e.message}")
            Log.e(TAG, "Session creation failed", e)
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        displayRotationHelper?.onSurfaceChanged(width, height)
        GLES20.glViewport(0, 0, width, height)
        picking.width = width
        picking.height = height
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val currentSession = session ?: return
        if (!sessionConfigured || !sessionResumed) return

        displayRotationHelper?.updateSessionIfNeeded(currentSession)

        try {
            val background = backgroundRenderer ?: return
            if (!cameraTextureBound) {
                currentSession.setCameraTextureName(background.textureId)
                cameraTextureBound = true
            }
            val frame = currentSession.update()
            val camera = frame.camera

            // Draw camera background
            background.draw(frame)

            // Report tracking state changes
            val currentTrackingState = camera.trackingState
            val failureReason = camera.trackingFailureReason
            val now = SystemClock.elapsedRealtime()
            if (now >= nextTrackingLogAt && (currentTrackingState != lastTrackingLog?.first ||
                    failureReason != lastTrackingLog?.second)) {
                lastTrackingLog = currentTrackingState to failureReason
                nextTrackingLogAt = now + 1000L
                Log.i(TAG, "ARCore tracking: $currentTrackingState ($failureReason)")
            }
            if (currentTrackingState != lastTrackingState) {
                lastTrackingState = currentTrackingState
                val stateStr = when (currentTrackingState) {
                    TrackingState.TRACKING -> "tracking"
                    TrackingState.PAUSED -> "paused"
                    TrackingState.STOPPED -> "stopped"
                }
                eventEmitter.emitTrackingStateChanged(stateStr)
            }

            val modelRenderer = furnitureRenderer
            modelRenderer?.advanceLoading()
            val tracking = currentTrackingState == TrackingState.TRACKING
            camera.getProjectionMatrix(projectionMatrix, 0, 0.1f, 100.0f)
            if (tracking) {
                camera.getViewMatrix(viewMatrix, 0)
                picking.update(viewMatrix, projectionMatrix)
                if (!scene.isLoading) gestures.process(
                    picking, objects, selection, placementArmed(), touchSlop,
                    tap = { x, y -> handleTap(frame, x, y) },
                    commit = { placed -> commitTransform(currentSession, placed) },
                ) else gestures.reset()
                val selected = selection.id?.let { objects[it] }
                showSelection(selected?.let(picking::selection))
            } else {
                gestures.reset()
                showSelection(null)
            }
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            var hasVisibleModels = false
            for (placed in objects.placedObjects) {
                val visible = tracking && placed.anchor.trackingState == TrackingState.TRACKING
                if (visible) placed.writeMatrix(modelMatrix)
                when (val content = placed.content) {
                    is PlacedContent.Cube -> if (visible) {
                        cubeRenderer?.draw(modelMatrix, viewMatrix, projectionMatrix, content.color, content.size)
                    }
                    is PlacedContent.Furniture -> {
                        modelRenderer?.update(content.instance, modelMatrix, visible)
                        hasVisibleModels = hasVisibleModels || visible
                    }
                }
            }
            if (modelRenderer != null) {
                camera.displayOrientedPose.toMatrix(cameraMatrix, 0)
                modelRenderer.draw(frame.timestamp, cameraMatrix, projectionMatrix, hasVisibleModels)
            }

        } catch (e: CameraNotAvailableException) {
            eventEmitter.emitError("Camera not available: ${e.message}")
            Log.e(TAG, "Camera not available", e)
        } catch (e: Exception) {
            Log.e(TAG, "Error during frame update", e)
        }
    }

    private fun placementArmed() =
        scene.awaitingOrigin || pendingCubeConfig != null || duplicateId != null || furnitureRenderer?.hasArmedModel() == true

    private fun handleTap(frame: Frame, x: Float, y: Float) {
        if (scene.awaitingOrigin) {
            val hit = anchors.createAtTap(frame, x, y) ?: run {
                Log.i(TAG, "Room origin tap missed a tracked horizontal plane")
                return
            }
            val pose = hit.pose
            anchors.release(hit)
            scene.placeAt(pose)
            return
        }
        if (!placementArmed()) {
            val picked = picking.pick(x, y, objects.placedObjects)
            if (picked != null || selection.id != null) {
                selection.select(picked?.id)
                return
            }
        }
        val anchor = anchors.createAtTap(frame, x, y) ?: run {
            Log.i(TAG, "Placement tap missed a tracked horizontal plane")
            return
        }
        val original = duplicateId?.let { objects[it] }
        val modelRenderer = furnitureRenderer
        val content = try {
            when {
                original != null -> when (val previous = original.content) {
                    is PlacedContent.Cube -> previous
                    is PlacedContent.Furniture -> PlacedContent.Furniture(
                        checkNotNull(modelRenderer).duplicate(previous.instance),
                    )
                }
                modelRenderer != null && modelRenderer.hasArmedModel() ->
                    PlacedContent.Furniture(modelRenderer.placeArmed())
                else -> {
                    val config = pendingCubeConfig ?: CubeConfig(
                        floatArrayOf(0.3f, 0.7f, 0.3f, 1.0f), 0.1f,
                    )
                    PlacedContent.Cube(config.color, config.size)
                }
            }
        } catch (error: Exception) {
            anchors.release(anchor)
            modelRenderer?.disarm()
            duplicateId = null
            eventEmitter.emitError("Could not place the object: ${error.message}")
            return
        }
        duplicateId = null
        pendingCubeConfig = null
        val placed = objects.add(anchor, content)
        val position = anchor.pose
        eventEmitter.emitObjectPlaced(placed.id, position.tx(), position.ty(), position.tz())
        if (original != null) {
            placed.yaw = original.yaw
            placed.scale = original.scale
            eventEmitter.emitTransform(placed)
        }
        scene.placed(placed)
        selection.select(placed.id)
        Log.i(TAG, "Placed ${if (content is PlacedContent.Furniture) "model" else "cube"}. Total objects: ${objects.placedObjects.size}")
    }

    private fun commitTransform(currentSession: Session, placed: PlacedObject) {
        val position = placed.preview
        placed.preview = null
        var moved = false
        if (position != null) {
            val previous = placed.anchor
            try {
                val pose = Pose(position, previous.pose.rotationQuaternion)
                placed.anchor = currentSession.createAnchor(pose)
                anchors.release(previous)
                moved = true
            } catch (error: Exception) {
                eventEmitter.emitError("Could not move the object: ${error.message}")
            }
        }
        eventEmitter.emitTransform(placed)
        scene.transformed(placed)
        Log.i(TAG, "Transformed object ${placed.id}: yaw=${placed.yaw}, scale=${placed.scale}, moved=$moved")
    }

    fun duplicateSelected(): Boolean {
        requireSceneAvailable()
        val id = selection.id ?: return false
        if (objects[id] == null) return false
        pendingCubeConfig = null
        furnitureRenderer?.disarm()
        duplicateId = id
        return true
    }

    private fun releaseModel(placed: PlacedObject) {
        val content = placed.content
        if (content is PlacedContent.Furniture) furnitureRenderer?.release(content.instance)
    }

    fun removeObject(id: String): Boolean {
        requireSceneAvailable()
        val removed = objects.remove(id) ?: return false
        releaseModel(removed)
        if (selection.id == id) selection.select(null)
        if (duplicateId == id) duplicateId = null
        eventEmitter.emitObjectRemoved(id)
        scene.removed(id)
        Log.i(TAG, "Removed object. Total objects: ${objects.placedObjects.size}")
        return true
    }

    private fun resetInteraction() {
        gestures.reset()
        selection.select(null)
        showSelection(null)
        duplicateId = null
        pendingCubeConfig = null
        furnitureRenderer?.disarm()
    }

    fun clearObjects(): Int {
        requireSceneAvailable()
        scene.discardArmed()
        val count = clearRegistry()
        scene.cleared()
        return count
    }

    private fun clearRegistry(): Int {
        resetInteraction()
        val removed = objects.clear()
        for (placed in removed) releaseModel(placed)
        if (removed.isNotEmpty()) {
            eventEmitter.emitObjectsCleared()
            Log.i(TAG, "Cleared ${removed.size} objects")
        }
        return removed.size
    }

    fun resume() {
        if (sessionResumed || !sessionConfigured) return
        session?.let { s ->
            try {
                s.resume()
                sessionResumed = true
                displayRotationHelper?.onResume()
                if (!sessionReadySent) {
                    sessionReadySent = true
                    eventEmitter.emitSessionReady()
                    Log.i(TAG, "ARCore session created and resumed successfully")
                }
            } catch (e: CameraNotAvailableException) {
                eventEmitter.emitError("Camera not available on resume")
                Log.e(TAG, "Camera not available on resume", e)
            }
        }
    }

    fun pause() {
        gestures.reset()
        showSelection(null)
        if (!sessionResumed) return
        sessionResumed = false
        lastTrackingState = null
        lastTrackingLog = null
        nextTrackingLogAt = 0L
        cameraTextureBound = false
        displayRotationHelper?.onPause()
        session?.pause()
    }

    fun destroy() {
        scene.close()
        clearRegistry()
        furnitureRenderer?.destroy()
        furnitureRenderer = null
        pause()
        session?.close()
        session = null
        sessionConfigured = false
        sessionReadySent = false
        lastTrackingState = null
    }

    private data class CubeConfig(val color: FloatArray, val size: Float)
}
