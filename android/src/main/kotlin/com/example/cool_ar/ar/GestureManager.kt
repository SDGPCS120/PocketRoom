package com.example.cool_ar.ar

import android.view.MotionEvent
import com.google.ar.core.TrackingState
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Captures immutable input and coalesces moves until the next tracking frame. */
internal class GestureManager {
    private val pending = ArrayDeque<Touch>()
    private var active: Gesture? = null
    private var ignoredUntilDown = false
    private var changed = false

    fun capture(event: MotionEvent) {
        val touch = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> Touch(Kind.DOWN, event.x, event.y)
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) pair(event, Kind.PAIR_MOVE)
                else Touch(Kind.MOVE, event.x, event.y)
            }
            MotionEvent.ACTION_POINTER_DOWN ->
                if (event.pointerCount == 2) pair(event, Kind.PAIR_START) else Touch(Kind.CANCEL)
            MotionEvent.ACTION_POINTER_UP ->
                if (event.pointerCount == 2) Touch(Kind.PAIR_END) else null
            MotionEvent.ACTION_UP -> Touch(Kind.UP, event.x, event.y)
            MotionEvent.ACTION_CANCEL -> Touch(Kind.CANCEL)
            else -> null
        } ?: return
        synchronized(pending) {
            if ((touch.kind == Kind.MOVE || touch.kind == Kind.PAIR_MOVE) &&
                pending.lastOrNull()?.kind == touch.kind) pending.removeLast()
            pending.addLast(touch)
        }
    }

    fun reset() {
        synchronized(pending) { pending.clear() }
        cancel()
        ignoredUntilDown = true
    }

    fun process(
        projection: SceneProjection,
        objects: ObjectRegistry,
        selection: SelectionManager,
        placementArmed: Boolean,
        slop: Float,
        tap: (Float, Float) -> Unit,
        commit: (PlacedObject) -> Unit,
    ) {
        val input = synchronized(pending) {
            if (pending.isEmpty()) return
            pending.toList().also { pending.clear() }
        }
        for (touch in input) {
            if (touch.kind == Kind.DOWN) {
                ignoredUntilDown = false
                cancel()
                val target = if (placementArmed) null else projection.pick(touch.x, touch.y, objects.placedObjects)
                active = Gesture(touch, target)
            }
            if (ignoredUntilDown) continue
            val gesture = active ?: continue
            val target = gesture.objectInScene?.takeIf {
                objects[it.id] === it && it.anchor.trackingState == TrackingState.TRACKING
            }
            when (touch.kind) {
                Kind.DOWN -> if (target != null) {
                    gesture.floorStart = projection.floorPoint(touch.x, touch.y, target.anchor.pose.ty())
                }
                Kind.MOVE -> {
                    if (gesture.paired) continue
                    val distance = hypot(touch.x - gesture.down.x, touch.y - gesture.down.y)
                    if (!gesture.dragged && distance < slop) continue
                    gesture.dragged = true
                    if (target == null) continue
                    selection.select(target.id)
                    val start = gesture.floorStart ?: continue
                    val end = projection.floorPoint(touch.x, touch.y, target.anchor.pose.ty()) ?: continue
                    val pose = target.anchor.pose
                    target.preview = floatArrayOf(pose.tx() + end[0] - start[0], pose.ty(), pose.tz() + end[2] - start[2])
                    changed = true
                }
                Kind.PAIR_START -> {
                    gesture.paired = true
                    val selected = target ?: if (!placementArmed) {
                        selection.id?.let { objects[it] }?.takeIf { it.anchor.trackingState == TrackingState.TRACKING }
                    } else null
                    if (selected != null) {
                        gesture.objectInScene = selected
                        gesture.startYaw = selected.yaw
                        gesture.startScale = selected.scale
                        gesture.baseSpan = touch.span.coerceAtLeast(1f)
                        gesture.previousAngle = touch.angle
                        selection.select(selected.id)
                    }
                }
                Kind.PAIR_MOVE -> if (target != null && gesture.baseSpan > 0f) {
                    val delta = touch.angle - gesture.previousAngle
                    val yaw = target.yaw + atan2(sin(delta), cos(delta))
                    target.yaw = atan2(sin(yaw), cos(yaw))
                    target.scale = (gesture.startScale * touch.span / gesture.baseSpan).coerceIn(0.5f, 2f)
                    gesture.previousAngle = touch.angle
                    changed = true
                }
                Kind.PAIR_END, Kind.UP -> {
                    if (changed && target != null) commit(target)
                    else if (changed) cancel()
                    else if (touch.kind == Kind.UP && !gesture.paired && !gesture.dragged) tap(touch.x, touch.y)
                    active = null
                    changed = false
                    if (touch.kind == Kind.PAIR_END) ignoredUntilDown = true
                }
                Kind.CANCEL -> cancel()
            }
        }
    }

    private fun cancel() {
        if (changed) active?.let { gesture ->
            gesture.objectInScene?.let {
                it.preview = null
                it.yaw = gesture.startYaw
                it.scale = gesture.startScale
            }
        }
        active = null
        changed = false
    }

    private fun pair(event: MotionEvent, kind: Kind): Touch {
        val dx = event.getX(1) - event.getX(0)
        val dy = event.getY(1) - event.getY(0)
        return Touch(kind, span = hypot(dx, dy), angle = atan2(dy, dx))
    }

    private enum class Kind { DOWN, MOVE, PAIR_START, PAIR_MOVE, PAIR_END, UP, CANCEL }
    private data class Touch(val kind: Kind, val x: Float = 0f, val y: Float = 0f, val span: Float = 0f, val angle: Float = 0f)
    private class Gesture(val down: Touch, var objectInScene: PlacedObject?) {
        var startYaw = objectInScene?.yaw ?: 0f
        var startScale = objectInScene?.scale ?: 1f
        var floorStart: FloatArray? = null
        var dragged = false
        var paired = false
        var baseSpan = 0f
        var previousAngle = 0f
    }
}
