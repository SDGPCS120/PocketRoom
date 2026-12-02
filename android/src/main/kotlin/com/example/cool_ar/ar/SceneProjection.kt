package com.example.cool_ar.ar

import android.graphics.RectF
import android.opengl.Matrix
import com.google.ar.core.TrackingState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Projects and picks the same grounded bounds used by the scene renderer. */
internal class SceneProjection {
    var width = 0
    var height = 0
    private val clip = FloatArray(16)
    private val inverseClip = FloatArray(16)
    private val objectMatrix = FloatArray(16)
    private val inverseObject = FloatArray(16)
    private val clipObject = FloatArray(16)
    private var valid = false

    fun update(view: FloatArray, projection: FloatArray) {
        Matrix.multiplyMM(clip, 0, projection, 0, view, 0)
        valid = width > 0 && height > 0 && Matrix.invertM(inverseClip, 0, clip, 0)
    }

    fun pick(x: Float, y: Float, objects: Collection<PlacedObject>): PlacedObject? {
        val ray = ray(x, y) ?: return null
        var nearest: PlacedObject? = null
        var distance = 1f
        for (objectInScene in objects) {
            if (objectInScene.anchor.trackingState != TrackingState.TRACKING) continue
            objectInScene.writeMatrix(objectMatrix)
            if (!Matrix.invertM(inverseObject, 0, objectMatrix, 0)) continue
            val origin = transform(inverseObject, ray.first, 1f)
            val delta = transform(inverseObject, ray.second, 0f)
            val bounds = objectInScene.bounds
            val lower = floatArrayOf(-bounds.width / 2, bounds.bottom, -bounds.depth / 2)
            val upper = floatArrayOf(bounds.width / 2, bounds.bottom + bounds.height, bounds.depth / 2)
            val hit = intersect(origin, delta, lower, upper) ?: continue
            if (hit < distance) {
                nearest = objectInScene
                distance = hit
            }
        }
        return nearest
    }

    fun floorPoint(x: Float, y: Float, floor: Float): FloatArray? {
        val (origin, delta) = ray(x, y) ?: return null
        if (abs(delta[1]) < 1e-5f) return null
        val t = (floor - origin[1]) / delta[1]
        if (t !in 0f..1f) return null
        val dx = delta[0] * t
        val dz = delta[2] * t
        if (dx * dx + dz * dz > 64f) return null
        return floatArrayOf(origin[0] + dx, floor, origin[2] + dz)
    }

    fun outline(objectInScene: PlacedObject): RectF? {
        if (!valid || objectInScene.anchor.trackingState != TrackingState.TRACKING) return null
        objectInScene.writeMatrix(objectMatrix)
        Matrix.multiplyMM(clipObject, 0, clip, 0, objectMatrix, 0)
        val bounds = objectInScene.bounds
        val input = FloatArray(4).apply { this[3] = 1f }
        val point = FloatArray(4)
        val rect = RectF(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY)
        for (corner in 0..7) {
            input[0] = bounds.width / 2 * if (corner and 1 == 0) -1 else 1
            input[1] = bounds.bottom + if (corner and 2 == 0) 0f else bounds.height
            input[2] = bounds.depth / 2 * if (corner and 4 == 0) -1 else 1
            Matrix.multiplyMV(point, 0, clipObject, 0, input, 0)
            if (point[3] <= 0.01f) return null
            val px = (point[0] / point[3] + 1f) * width / 2
            val py = (1f - point[1] / point[3]) * height / 2
            rect.left = min(rect.left, px)
            rect.top = min(rect.top, py)
            rect.right = max(rect.right, px)
            rect.bottom = max(rect.bottom, py)
        }
        return rect.takeIf { it.intersect(0f, 0f, width.toFloat(), height.toFloat()) }
    }

    private fun ray(x: Float, y: Float): Pair<FloatArray, FloatArray>? {
        if (!valid) return null
        val nx = 2f * x / width - 1f
        val ny = 1f - 2f * y / height
        val near = transform(inverseClip, floatArrayOf(nx, ny, -1f), 1f)
        val far = transform(inverseClip, floatArrayOf(nx, ny, 1f), 1f)
        return near to FloatArray(3) { far[it] - near[it] }
    }

    private fun transform(matrix: FloatArray, xyz: FloatArray, w: Float): FloatArray {
        val out = FloatArray(4)
        Matrix.multiplyMV(out, 0, matrix, 0, floatArrayOf(xyz[0], xyz[1], xyz[2], w), 0)
        if (w != 0f) for (axis in 0..2) out[axis] /= out[3]
        return out
    }

    private fun intersect(origin: FloatArray, delta: FloatArray, lower: FloatArray, upper: FloatArray): Float? {
        var near = 0f
        var far = 1f
        for (axis in 0..2) {
            if (abs(delta[axis]) < 1e-6f) {
                if (origin[axis] !in lower[axis]..upper[axis]) return null
                continue
            }
            val first = (lower[axis] - origin[axis]) / delta[axis]
            val second = (upper[axis] - origin[axis]) / delta[axis]
            near = max(near, min(first, second))
            far = min(far, max(first, second))
            if (far < near) return null
        }
        return near
    }
}
