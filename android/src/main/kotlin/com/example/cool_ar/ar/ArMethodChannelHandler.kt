package com.example.cool_ar.ar

import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.util.Log
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.io.FileNotFoundException
import java.util.concurrent.Executors

/**
 * Handles Flutter MethodChannel calls and delegates them to [ArManager].
 *
 * Spatial commands run on the renderer thread. Results return on the main thread.
 */
class ArMethodChannelHandler(
    messenger: BinaryMessenger,
    private val arManager: ArManager,
    private val loadAsset: (String?) -> ByteArray,
    private val queueCommand: (() -> Unit) -> Boolean,
    private val stopSession: () -> Unit,
    private val sceneFile: AtomicFile,
) : MethodChannel.MethodCallHandler {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val assetWorker = Executors.newSingleThreadExecutor()
    private var pendingModel: MethodChannel.Result? = null
    private var pendingScene: MethodChannel.Result? = null
    private val channel = MethodChannel(messenger, "cool_ar/ar/session")

    init {
        channel.setMethodCallHandler(this)
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "placeObject" -> {
                try {
                    val colorMap = call.argument<Map<String, Double>>("color")
                    val size = call.argument<Double>("size") ?: 0.1

                    val color = if (colorMap != null) {
                        floatArrayOf(
                            colorMap["r"]?.toFloat() ?: 0.3f,
                            colorMap["g"]?.toFloat() ?: 0.7f,
                            colorMap["b"]?.toFloat() ?: 0.3f,
                            colorMap["a"]?.toFloat() ?: 1.0f,
                        )
                    } else {
                        floatArrayOf(0.3f, 0.7f, 0.3f, 1.0f) // default green
                    }

                    runOnRenderer(result) {
                        arManager.placeObject(color, size.toFloat())
                        null
                    }
                } catch (e: Exception) {
                    result.error("PLACE_ERROR", e.message, null)
                }
            }

            "prepareModel" -> prepareModel(call, result)

            "duplicateSelected" -> runOnRenderer(result) { arManager.duplicateSelected() }

            "removeObject" -> {
                val id = (call.arguments as? Map<*, *>)?.get("id") as? String
                if (id.isNullOrBlank()) {
                    result.error("INVALID_ID", "A placed object ID is required.", null)
                } else {
                    runOnRenderer(result) { arManager.removeObject(id) }
                }
            }

            "clearObjects" -> runOnRenderer(result) { arManager.clearObjects() }

            "exportScene" -> runOnRenderer(result) { arManager.exportScene() }
            "resetScene" -> runOnRenderer(result) { arManager.clearObjects(); null }
            "saveScene" -> sceneCommand(result) { done ->
                dispatchScene(done) {
                    val json = arManager.exportScene()
                    assetWorker.execute {
                        done(runCatching<Nothing?> {
                            writeScene(json)
                            Log.i("SceneManager", "Saved layout to local storage")
                            null
                        })
                    }
                }
            }
            "restoreScene", "restoreSavedScene" -> sceneCommand(result) { done ->
                val json = call.argument<String>("json")
                assetWorker.execute {
                    val snapshot = runCatching {
                        val source = if (call.method == "restoreSavedScene") readScene()
                            else requireNotNull(json) { "Scene JSON is required." }
                        SceneSnapshot.decode(source)
                    }
                    mainHandler.post {
                        if (pendingScene === result) snapshot.fold(
                            onSuccess = { scene -> dispatchScene(done) {
                                arManager.restoreScene(scene, ::loadSceneAsset) { loaded ->
                                    done(loaded.map { mapOf("awaitingOrigin" to it) })
                                }
                            } },
                            onFailure = { done(Result.failure(it)) },
                        )
                    }
                }
            }
            "undoScene", "redoScene" -> sceneCommand(result) { done ->
                val offset = if (call.method == "undoScene") -1 else 1
                dispatchScene(done) { arManager.navigateScene(offset, ::loadSceneAsset, done) }
            }

            "dispose" -> {
                stopSession()
                result.success(null)
            }

            else -> result.notImplemented()
        }
    }

    private fun prepareModel(call: MethodCall, result: MethodChannel.Result) {
        val arguments = call.arguments as? Map<*, *>
        val width = (arguments?.get("targetWidthMeters") as? Number)?.toFloat()
        val source = arguments?.get("url")
        if (width == null || !width.isFinite() || width !in 0.01f..20f ||
            (source != null && (source !is String || source.isBlank()))) {
            result.error("INVALID_MODEL", "Provide an optional HTTPS URL and a width from 0.01 to 20 meters.", null)
            return
        }
        if (pendingModel != null || pendingScene != null) {
            result.error("MODEL_BUSY", "Another model or layout is loading.", null)
            return
        }
        val url = source as? String
        pendingModel = result
        assetWorker.execute {
            val bytes = runCatching { loadAsset(url) }
            mainHandler.post {
                if (pendingModel !== result) return@post
                bytes.fold(
                    onSuccess = { data ->
                        if (!queueCommand {
                                arManager.prepareModel(url, data, width) { loaded ->
                                    mainHandler.post { finishModel(result, loaded.map { it.toMap() }) }
                                }
                            }) {
                            finishModel(result, Result.failure(IllegalStateException("The AR view is not active.")))
                        }
                    },
                    onFailure = { finishModel(result, Result.failure(it)) },
                )
            }
        }
    }

    private fun finishModel(result: MethodChannel.Result, loaded: Result<Map<String, Double>>) {
        if (pendingModel !== result) return
        pendingModel = null
        loaded.fold(
            onSuccess = { result.success(it) },
            onFailure = { result.error("MODEL_LOAD_FAILED", it.message, null) },
        )
    }

    private fun runOnRenderer(result: MethodChannel.Result, command: () -> Any?) {
        if (!queueCommand {
            try {
                val value = command()
                mainHandler.post { result.success(value) }
            } catch (e: Exception) {
                mainHandler.post { result.error("AR_COMMAND_FAILED", e.message, null) }
            }
        }) {
            result.error("AR_UNAVAILABLE", "The AR view is not active.", null)
        }
    }

    private fun sceneCommand(result: MethodChannel.Result, start: ((Result<Any?>) -> Unit) -> Unit) {
        if (pendingScene != null || pendingModel != null) {
            result.error("SCENE_BUSY", "Another model or layout command is running.", null)
            return
        }
        pendingScene = result
        val done: (Result<Any?>) -> Unit = { value ->
            mainHandler.post {
                if (pendingScene === result) {
                    pendingScene = null
                    value.fold(
                        onSuccess = { result.success(it) },
                        onFailure = { result.error("SCENE_ERROR", it.message, null) },
                    )
                }
            }
        }
        try {
            start(done)
        } catch (error: Exception) {
            done(Result.failure(error))
        }
    }

    private fun dispatchScene(done: (Result<Any?>) -> Unit, command: () -> Unit) {
        if (!queueCommand {
            try { command() } catch (error: Exception) { done(Result.failure(error)) }
        }) done(Result.failure(IllegalStateException("The AR view is not active.")))
    }

    private fun loadSceneAsset(url: String?, done: (Result<ByteArray>) -> Unit) {
        assetWorker.execute {
            val bytes = runCatching { loadAsset(url) }
            mainHandler.post { queueCommand { done(bytes) } }
        }
    }

    private fun writeScene(json: String) {
        val stream = sceneFile.startWrite()
        try {
            stream.write(json.encodeToByteArray())
            sceneFile.finishWrite(stream)
        } catch (error: Exception) {
            sceneFile.failWrite(stream)
            throw error
        }
    }

    private fun readScene() = try {
        sceneFile.readFully().decodeToString()
    } catch (_: FileNotFoundException) {
        error("No saved layout. Use Save Layout first.")
    }

    fun dispose() {
        pendingScene?.error("AR_UNAVAILABLE", "The AR view was closed.", null)
        pendingScene = null
        pendingModel?.let {
            finishModel(it, Result.failure(IllegalStateException("The AR view was closed.")))
        }
        assetWorker.shutdownNow()
        channel.setMethodCallHandler(null)
    }
}
