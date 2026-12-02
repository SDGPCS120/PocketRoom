package com.example.cool_ar.ar

import android.app.Activity
import android.content.Context
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.StandardMessageCodec
import io.flutter.plugin.platform.PlatformView
import io.flutter.plugin.platform.PlatformViewFactory

/** The existing session and event channels support one AR view per Flutter engine. */
class ArPlatformViewFactory(
    private val currentActivity: () -> Activity?,
    private val messenger: BinaryMessenger,
    private val eventEmitter: ArEventEmitter,
    private val onViewStarted: () -> Unit,
) : PlatformViewFactory(StandardMessageCodec.INSTANCE) {
    private var activeView: ArPlatformView? = null

    override fun create(context: Context, viewId: Int, args: Any?): PlatformView {
        val activity = checkNotNull(currentActivity()) { "AR requires an attached Activity." }
        check(activeView == null) { "Close the active AR view before opening another." }

        return ArPlatformView(activity, messenger, eventEmitter) { view ->
            if (activeView === view) activeView = null
        }.also {
            activeView = it
            onViewStarted()
        }
    }

    fun onResume() {
        activeView?.onResume()
    }

    fun onPause() {
        activeView?.onPause()
    }

    fun disposeActiveView() {
        activeView?.dispose()
    }
}
