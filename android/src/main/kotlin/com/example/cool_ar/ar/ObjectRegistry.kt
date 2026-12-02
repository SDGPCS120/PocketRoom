package com.example.cool_ar.ar

import com.google.ar.core.Anchor
import java.util.UUID

/** Holds the placed objects for one AR session. Called only on the GL thread. */
internal class ObjectRegistry(private val anchors: AnchorManager) {
    private val cubes = linkedMapOf<String, PlacedCube>()
    val placedCubes: Collection<PlacedCube> get() = cubes.values

    fun add(anchor: Anchor, color: FloatArray, size: Float): PlacedCube {
        val cube = PlacedCube(UUID.randomUUID().toString(), anchor, color, size)
        cubes[cube.id] = cube
        return cube
    }

    fun remove(id: String): Boolean {
        val cube = cubes.remove(id) ?: return false
        anchors.release(cube.anchor)
        return true
    }

    fun clear(): Int {
        val count = cubes.size
        for (cube in cubes.values) anchors.release(cube.anchor)
        cubes.clear()
        return count
    }
}

internal data class PlacedCube(
    val id: String,
    val anchor: Anchor,
    val color: FloatArray,
    val size: Float,
)
