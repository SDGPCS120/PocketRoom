package com.example.cool_ar

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.os.Bundle
import com.example.cool_ar.ar.ArEventEmitter
import com.example.cool_ar.ar.ArPlatformViewFactory
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.embedding.engine.plugins.activity.ActivityAware
import io.flutter.embedding.engine.plugins.activity.ActivityPluginBinding
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.PluginRegistry

class CoolArPlugin : FlutterPlugin, ActivityAware, Application.ActivityLifecycleCallbacks {
    private var activityBinding: ActivityPluginBinding? = null
    private val activity: Activity? get() = activityBinding?.activity
    private var factory: ArPlatformViewFactory? = null
    private var eventChannel: EventChannel? = null
    private var eventEmitter: ArEventEmitter? = null
    private var permissionRequestPending = false

    private val permissionListener = PluginRegistry.RequestPermissionsResultListener { code, _, _ ->
        if (code != CAMERA_PERMISSION_REQUEST || !permissionRequestPending) {
            false
        } else {
            permissionRequestPending = false
            if (hasCameraPermission()) {
                factory?.onResume()
            } else {
                eventEmitter?.emitError("Camera permission is required to use AR.")
            }
            true
        }
    }

    override fun onAttachedToEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        val emitter = ArEventEmitter()
        eventEmitter = emitter
        eventChannel = EventChannel(binding.binaryMessenger, "cool_ar/ar/events").also {
            it.setStreamHandler(emitter)
        }
        val viewFactory = ArPlatformViewFactory(
            { activity }, binding.binaryMessenger, emitter, ::startView,
        )
        factory = viewFactory
        binding.platformViewRegistry.registerViewFactory("cool_ar/ar_view", viewFactory)
    }

    override fun onDetachedFromEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        onDetachedFromActivity()
        factory = null
        eventChannel?.setStreamHandler(null)
        eventEmitter?.onCancel(null)
        eventChannel = null
        eventEmitter = null
    }

    override fun onAttachedToActivity(binding: ActivityPluginBinding) {
        activityBinding = binding
        binding.addRequestPermissionsResultListener(permissionListener)
        binding.activity.application.registerActivityLifecycleCallbacks(this)
    }

    override fun onDetachedFromActivity() {
        activity?.application?.unregisterActivityLifecycleCallbacks(this)
        activityBinding?.removeRequestPermissionsResultListener(permissionListener)
        activityBinding = null
        permissionRequestPending = false
        factory?.disposeActiveView()
    }

    override fun onDetachedFromActivityForConfigChanges() = onDetachedFromActivity()

    override fun onReattachedToActivityForConfigChanges(binding: ActivityPluginBinding) =
        onAttachedToActivity(binding)

    override fun onActivityResumed(activity: Activity) {
        if (activity === this.activity && hasCameraPermission()) factory?.onResume()
    }

    override fun onActivityPaused(activity: Activity) {
        if (activity === this.activity) factory?.onPause()
    }

    private fun hasCameraPermission(): Boolean =
        activity?.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun startView() {
        val current = activity ?: return
        if (hasCameraPermission()) {
            factory?.onResume()
        } else {
            factory?.onPause()
            if (!permissionRequestPending) {
                permissionRequestPending = true
                current.requestPermissions(arrayOf(Manifest.permission.CAMERA), CAMERA_PERMISSION_REQUEST)
            }
        }
    }

    private companion object {
        const val CAMERA_PERMISSION_REQUEST = 0x4341
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
