package com.example.cool_ar.ar

import android.util.Log
import com.google.ar.core.Pose
import com.google.ar.core.Session
import kotlin.math.atan2

internal typealias SceneAssetLoader = (String?, (Result<ByteArray>) -> Unit) -> Unit

/** Owns the room origin and immutable edits. Native replacements are staged before the registry changes. */
internal class SceneManager(
    private val objects: ObjectRegistry,
    private val events: ArEventEmitter,
    private val activeSession: () -> Session?,
    private val renderer: () -> FurnitureRenderer,
    private val beforeReplace: () -> Unit,
) {
    private var history = HistoryManager()
    private var origin: SceneTransform? = null
    private var loading: Replacement? = null
    private var armed: Replacement? = null
    val isLoading get() = loading != null
    val awaitingOrigin get() = armed != null

    fun export() = history.current.encode()

    fun placed(placed: PlacedObject) {
        if (origin == null) origin = placed.anchor.pose.floorTransform()
        val content = when (val current = placed.content) {
            is PlacedContent.Cube -> SceneContent.Cube(current.size, current.color.toList())
            is PlacedContent.Furniture -> with(current.instance) {
                SceneContent.Model(model.source, targetWidth)
            }
        }
        val node = SceneNode(placed.id, null, requireNotNull(origin).localOf(placed.worldTransform()), content)
        record(history.current.copy(nodes = history.current.nodes + node))
    }

    fun transformed(placed: PlacedObject) {
        val snapshot = history.current
        val node = snapshot.nodes.firstOrNull { it.id == placed.id } ?: return
        val room = requireNotNull(origin)
        val parent = node.parentId?.let { room.compose(snapshot.transforms().getValue(it)) } ?: room
        val replacement = node.copy(transform = parent.localOf(placed.worldTransform()))
        record(snapshot.copy(nodes = snapshot.nodes.map { if (it.id == node.id) replacement else it }))
    }

    fun removed(id: String) = record(history.current.copy(nodes = history.current.nodes.filterNot { it.id == id }))
    fun cleared() = record(SceneSnapshot())

    fun restore(snapshot: SceneSnapshot, assets: SceneAssetLoader, done: (Result<Boolean>) -> Unit) =
        stage(snapshot, 0, assets, done)

    fun navigate(offset: Int, assets: SceneAssetLoader, done: (Result<Boolean>) -> Unit) {
        val target = history.snapshot(offset)
        if (target == null) done(Result.success(false))
        else stage(target, offset, assets) { done(it.map { true }) }
    }

    fun placeAt(pose: Pose) {
        val replacement = armed ?: return
        armed = null
        try {
            apply(replacement, pose.floorTransform())
        } catch (error: Exception) {
            replacement.release()
            events.emitError("Could not restore the layout: ${error.message}")
            emitState()
        }
    }

    fun discardArmed() {
        val pending = armed ?: return
        armed = null
        pending.release()
        emitState()
    }

    fun close() {
        discardArmed()
        loading?.let { fail(it, IllegalStateException("The AR session was closed.")) }
        history = HistoryManager()
        origin = null
    }

    private fun stage(snapshot: SceneSnapshot, offset: Int, assets: SceneAssetLoader, done: (Result<Boolean>) -> Unit) {
        check(!isLoading) { "A layout is already loading." }
        val replacement = Replacement(snapshot, snapshot.transforms(), offset, done)
        discardArmed()
        loading = replacement
        advance(replacement, assets)
    }

    private fun advance(replacement: Replacement, assets: SceneAssetLoader) {
        try {
            val entries = replacement.snapshot.nodes
            while (replacement.next < entries.size) {
                val node = entries[replacement.next++]
                when (val content = node.content) {
                    SceneContent.Group -> Unit
                    is SceneContent.Cube -> replacement.contents[node.id] = PlacedContent.Cube(content.color.toFloatArray(), content.size)
                    is SceneContent.Model -> {
                        val output = renderer()
                        val cached = output.sceneInstance(content.url, content.width)
                        if (cached != null) replacement.contents[node.id] = PlacedContent.Furniture(cached)
                        else {
                            assets(content.url) { loaded ->
                                if (loading === replacement) {
                                    try {
                                        output.loadSceneInstance(content.url, loaded.getOrThrow(), content.width) { instance ->
                                            if (loading === replacement) instance.fold(
                                                onSuccess = {
                                                    replacement.contents[node.id] = PlacedContent.Furniture(it)
                                                    advance(replacement, assets)
                                                },
                                                onFailure = { fail(replacement, it) },
                                            )
                                        }
                                    } catch (error: Exception) { fail(replacement, error) }
                                }
                            }
                            return
                        }
                    }
                }
            }
            val needsOrigin = origin == null && replacement.contents.isNotEmpty()
            if (needsOrigin) {
                armed = replacement
                emitState()
            } else apply(replacement, origin)
            loading = null
            replacement.done(Result.success(needsOrigin))
        } catch (error: Exception) {
            fail(replacement, error)
        } catch (error: LinkageError) {
            fail(replacement, error)
        }
    }

    private fun apply(replacement: Replacement, room: SceneTransform?) {
        val next = mutableListOf<PlacedObject>()
        try {
            if (replacement.contents.isNotEmpty()) {
                val session = checkNotNull(activeSession()) { "Scan the room until AR tracking is ready, then try again." }
                for ((id, content) in replacement.contents) {
                    val world = requireNotNull(room).compose(replacement.transforms.getValue(id))
                    require(world.isFinite()) { "Scene object position is outside the supported range." }
                    val anchor = session.createAnchor(Pose.makeTranslation(world.x, world.y, world.z))
                    next.add(PlacedObject(id, anchor, content).apply {
                        yaw = world.yaw
                        scale = world.scale
                    })
                }
            }
        } catch (error: Exception) {
            for (placed in next) placed.anchor.detach()
            throw error
        }
        beforeReplace()
        for (old in objects.replace(next)) release(old.content)
        origin = room
        if (replacement.offset == 0) history.record(replacement.snapshot) else history.advance(replacement.offset)
        events.emitObjectsCleared()
        for (placed in next) {
            val pose = placed.anchor.pose
            events.emitObjectPlaced(placed.id, pose.tx(), pose.ty(), pose.tz())
            events.emitTransform(placed)
        }
        emitState()
        Log.i("SceneManager", "Applied scene with ${next.size} objects. History offset: ${replacement.offset}")
    }

    private fun fail(replacement: Replacement, error: Throwable) {
        loading = null
        replacement.release()
        replacement.done(Result.failure(error))
    }

    private fun record(snapshot: SceneSnapshot) {
        history.record(snapshot)
        emitState()
    }

    private fun emitState() = events.emitSceneChanged(history.canUndo, history.canRedo, awaitingOrigin)

    private fun release(content: PlacedContent) {
        if (content is PlacedContent.Furniture) renderer().release(content.instance)
    }

    private fun Replacement.release() = contents.values.forEach(::release)

    private fun Pose.floorTransform(): SceneTransform {
        val matrix = FloatArray(16)
        toMatrix(matrix, 0)
        return SceneTransform(tx(), ty(), tz(), atan2(matrix[8], matrix[10]))
    }

    private fun PlacedObject.worldTransform() = anchor.pose.floorTransform().let { it.copy(yaw = it.yaw + yaw, scale = scale) }

    private class Replacement(
        val snapshot: SceneSnapshot, val transforms: Map<String, SceneTransform>, val offset: Int,
        val done: (Result<Boolean>) -> Unit,
    ) {
        val contents = linkedMapOf<String, PlacedContent>()
        var next = 0
    }
}
