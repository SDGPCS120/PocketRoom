package com.example.cool_ar.ar

import com.google.ar.core.Anchor
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.TrackingState

/** Owns native anchor creation and release. Called only on the GL thread. */
internal class AnchorManager {
    fun createAtTap(frame: Frame, x: Float, y: Float): Anchor? {
        val hit = frame.hitTest(x, y).firstOrNull {
            val plane = it.trackable as? Plane
            plane != null &&
                plane.trackingState == TrackingState.TRACKING &&
                plane.isPoseInPolygon(it.hitPose)
        }
        return hit?.createAnchor()
    }

    fun release(anchor: Anchor) = anchor.detach()
}
