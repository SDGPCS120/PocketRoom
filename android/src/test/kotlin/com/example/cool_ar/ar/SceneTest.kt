package com.example.cool_ar.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTest {
    private val cube = SceneContent.Cube(0.1f, listOf(0f, 1f, 0f, 1f))

    @Test fun `nested group transforms compose regardless of node order`() {
        val room = SceneNode("room", null, SceneTransform(x = 3f, yaw = (Math.PI / 2).toFloat(), scale = 2f), SceneContent.Group)
        val group = SceneNode("group", "room", SceneTransform(z = 1f, scale = 0.5f), SceneContent.Group)
        val chair = SceneNode("chair", "group", SceneTransform(x = 1f, y = 1f), cube)
        val transforms = SceneSnapshot(listOf(chair, group, room)).transforms()
        val world = transforms.getValue("chair")
        assertEquals(5f, world.x, 0.0001f)
        assertEquals(1f, world.y, 0.0001f)
        assertEquals(-1f, world.z, 0.0001f)
        assertEquals(1f, world.scale, 0.0001f)
        val local = transforms.getValue("group").localOf(world)
        assertEquals(chair.transform.x, local.x, 0.0001f)
        assertEquals(chair.transform.y, local.y, 0.0001f)
        assertEquals(chair.transform.z, local.z, 0.0001f)
    }

    @Test fun `cycles and non group parents are rejected`() {
        val a = SceneNode("a", "b", SceneTransform(), SceneContent.Group)
        val b = SceneNode("b", "a", SceneTransform(), SceneContent.Group)
        assertThrows(IllegalArgumentException::class.java) { SceneSnapshot(listOf(a, b)).transforms() }
        assertThrows(IllegalArgumentException::class.java) {
            SceneSnapshot(listOf(a, b.copy(parentId = null, content = cube))).transforms()
        }
    }

    @Test fun `history advances only on commit and a new edit drops redo`() {
        val history = HistoryManager()
        val placed = SceneNode("cube", null, SceneTransform(), cube)
        val start = SceneSnapshot(listOf(placed))
        val moved = SceneSnapshot(listOf(placed.copy(transform = SceneTransform(x = 1f))))
        history.record(start)
        history.record(moved)
        assertEquals(start, history.snapshot(-1))
        assertEquals(moved, history.current)
        history.advance(-1)
        assertTrue(history.canRedo)
        history.record(start)
        assertTrue(history.canRedo)
        history.record(SceneSnapshot())
        assertFalse(history.canRedo)
        assertEquals(start, history.snapshot(-1))
    }
}
