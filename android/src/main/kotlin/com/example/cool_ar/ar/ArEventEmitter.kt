package com.example.cool_ar.ar

import android.os.Handler
import android.os.Looper
import io.flutter.plugin.common.EventChannel

/**
 * Thread-safe wrapper around [EventChannel.EventSink].
 *
 * ARCore callbacks may fire on the GL thread. This class ensures
 * all events are dispatched on the main thread so Flutter can receive them.
 *
 * Event format (Map):
 *   { "type": eventName,
 *     "data": { ... } }
 */
class ArEventEmitter : EventChannel.StreamHandler {

    private var eventSink: EventChannel.EventSink? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
        eventSink = events
    }

    override fun onCancel(arguments: Any?) {
        eventSink = null
    }

    fun emitSessionReady() {
        emit(mapOf("type" to "sessionReady", "data" to emptyMap<String, Any>()))
    }

    fun emitTrackingStateChanged(state: String) {
        emit(mapOf("type" to "trackingStateChanged", "data" to mapOf("state" to state)))
    }

    fun emitObjectPlaced(id: String, x: Float, y: Float, z: Float) {
        emit(mapOf(
            "type" to "objectPlaced",
            "data" to mapOf(
                "id" to id,
                "position" to mapOf("x" to x.toDouble(), "y" to y.toDouble(), "z" to z.toDouble()),
            ),
        ))
    }

    fun emitSelectionChanged(id: String?) {
        val data = if (id == null) emptyMap() else mapOf("id" to id)
        emit(mapOf("type" to "selectionChanged", "data" to data))
    }

    internal fun emitTransform(placed: PlacedObject) {
        val pose = placed.anchor.pose
        emit(mapOf(
            "type" to "objectTransformed",
            "data" to mapOf(
                "id" to placed.id,
                "position" to mapOf("x" to pose.tx().toDouble(), "y" to pose.ty().toDouble(), "z" to pose.tz().toDouble()),
                "yawRadians" to placed.yaw.toDouble(),
                "scale" to placed.scale.toDouble(),
            ),
        ))
    }

    fun emitObjectRemoved(id: String) {
        emit(mapOf("type" to "objectRemoved", "data" to mapOf("id" to id)))
    }

    fun emitObjectsCleared() {
        emit(mapOf("type" to "objectsCleared", "data" to emptyMap<String, Any>()))
    }

    fun emitSceneChanged(canUndo: Boolean, canRedo: Boolean, awaitingOrigin: Boolean) {
        emit(mapOf("type" to "sceneChanged", "data" to mapOf(
            "canUndo" to canUndo, "canRedo" to canRedo, "awaitingOrigin" to awaitingOrigin,
        )))
    }

    fun emitError(message: String) {
        emit(mapOf("type" to "error", "data" to mapOf("message" to message)))
    }

    private fun emit(event: Map<String, Any>) {
        mainHandler.post {
            eventSink?.success(event)
        }
    }
}
