package com.example.cool_ar.ar

import android.opengl.Matrix
import com.google.ar.core.Anchor
import java.util.UUID

/** Holds the placed objects for one AR session. Called only on the GL thread. */
internal class ObjectRegistry(private val anchors: AnchorManager) {
    private val objects = linkedMapOf<String, PlacedObject>()
    val placedObjects: Collection<PlacedObject> get() = objects.values

    operator fun get(id: String): PlacedObject? = objects[id]

    fun add(anchor: Anchor, content: PlacedContent): PlacedObject {
        val cube = PlacedObject(UUID.randomUUID().toString(), anchor, content)
        objects[cube.id] = cube
        return cube
    }

    fun remove(id: String): PlacedObject? {
        val cube = objects.remove(id) ?: return null
        anchors.release(cube.anchor)
        return cube
    }

    fun clear(): List<PlacedObject> {
        val removed = objects.values.toList()
        for (cube in removed) anchors.release(cube.anchor)
        objects.clear()
        return removed
    }

    fun replace(replacement: List<PlacedObject>): List<PlacedObject> {
        val previous = clear()
        for (placed in replacement) objects[placed.id] = placed
        return previous
    }
}

internal class PlacedObject(
    val id: String,
    var anchor: Anchor,
    val content: PlacedContent,
) {
    var yaw = 0f
    var scale = 1f
    var preview: FloatArray? = null
    val bounds = when (content) {
        is PlacedContent.Cube -> LocalBounds(content.size, content.size, content.size, -content.size / 2)
        is PlacedContent.Furniture -> {
            val instance = content.instance
            val extents = instance.model.extent
            LocalBounds(
                2 * extents[0] * instance.scale,
                2 * extents[1] * instance.scale,
                2 * extents[2] * instance.scale,
                0f,
            )
        }
    }

    fun writeMatrix(out: FloatArray) {
        anchor.pose.toMatrix(out, 0)
        preview?.copyInto(out, destinationOffset = 12)
        if (yaw != 0f) Matrix.rotateM(out, 0, Math.toDegrees(yaw.toDouble()).toFloat(), 0f, 1f, 0f)
        if (scale != 1f) Matrix.scaleM(out, 0, scale, scale, scale)
    }
}

internal data class LocalBounds(val width: Float, val height: Float, val depth: Float, val bottom: Float)

internal sealed interface PlacedContent {
    data class Cube(val color: FloatArray, val size: Float) : PlacedContent
    data class Furniture(val instance: FurnitureRenderer.Instance) : PlacedContent
}
