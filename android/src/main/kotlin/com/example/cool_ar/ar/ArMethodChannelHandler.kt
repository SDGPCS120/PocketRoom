package com.example.cool_ar.ar

import android.os.Handler
import android.os.Looper
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

/**
 * Handles Flutter MethodChannel calls and delegates them to [ArManager].
 *
 * Spatial commands run on the renderer thread. Results return on the main thread.
 */
class ArMethodChannelHandler(
    messenger: BinaryMessenger,
    private val arManager: ArManager,
    private val queueCommand: (() -> Unit) -> Boolean,
    private val stopSession: () -> Unit,
) : MethodChannel.MethodCallHandler {

    private val mainHandler = Handler(Looper.getMainLooper())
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

            "removeObject" -> {
                val id = (call.arguments as? Map<*, *>)?.get("id") as? String
                if (id.isNullOrBlank()) {
                    result.error("INVALID_ID", "A placed object ID is required.", null)
                } else {
                    runOnRenderer(result) { arManager.removeObject(id) }
                }
            }

            "clearObjects" -> runOnRenderer(result) { arManager.clearObjects() }

            "dispose" -> {
                stopSession()
                result.success(null)
            }

            else -> result.notImplemented()
        }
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

    fun dispose() {
        channel.setMethodCallHandler(null)
    }
}
