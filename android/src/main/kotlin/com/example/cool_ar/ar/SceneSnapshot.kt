package com.example.cool_ar.ar

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

internal data class SceneTransform(
    val x: Float = 0f, val y: Float = 0f, val z: Float = 0f,
    val yaw: Float = 0f, val scale: Float = 1f,
) {
    fun compose(local: SceneTransform): SceneTransform {
        val cosine = cos(yaw)
        val sine = sin(yaw)
        return SceneTransform(
            x + scale * (cosine * local.x + sine * local.z), y + scale * local.y,
            z + scale * (-sine * local.x + cosine * local.z), angle(yaw + local.yaw), scale * local.scale,
        )
    }

    fun localOf(world: SceneTransform): SceneTransform {
        val dx = (world.x - x) / scale
        val dz = (world.z - z) / scale
        val cosine = cos(yaw)
        val sine = sin(yaw)
        return SceneTransform(
            cosine * dx - sine * dz, (world.y - y) / scale, sine * dx + cosine * dz,
            angle(world.yaw - yaw), world.scale / scale,
        )
    }

    fun isFinite() = x.isFinite() && y.isFinite() && z.isFinite() && yaw.isFinite() && scale.isFinite() && scale > 0f

    private fun angle(value: Float) = atan2(sin(value), cos(value))
}

internal sealed interface SceneContent {
    data object Group : SceneContent
    data class Cube(val size: Float, val color: List<Float>) : SceneContent
    data class Model(val url: String?, val width: Float) : SceneContent
}

internal data class SceneNode(
    val id: String, val parentId: String?, val transform: SceneTransform, val content: SceneContent,
)

/** Immutable, room-relative nodes. Parents are groups and may occur after their children in JSON. */
internal data class SceneSnapshot(val nodes: List<SceneNode> = emptyList(), val metadata: String = "{}") {
    fun transforms(): Map<String, SceneTransform> {
        val byId = nodes.associateBy { it.id }
        require(byId.size == nodes.size && nodes.none { it.id.isBlank() }) { "Scene node IDs must be unique and nonempty." }
        val resolved = mutableMapOf<String, SceneTransform>()
        for (node in nodes) {
            var current = node
            val chain = linkedMapOf<String, SceneNode>()
            while (current.id !in resolved) {
                require(chain.put(current.id, current) == null) { "Scene groups contain a cycle." }
                val parent = current.parentId ?: break
                current = requireNotNull(byId[parent]) { "Missing scene parent: $parent." }
                require(current.content == SceneContent.Group) { "A scene parent must be a group." }
            }
            for (entry in chain.values.toList().asReversed()) {
                val transform = entry.parentId?.let { resolved.getValue(it).compose(entry.transform) } ?: entry.transform
                require(transform.isFinite()) { "Invalid transform for ${entry.id}." }
                if (entry.content != SceneContent.Group) {
                    require(transform.scale in 0.49999f..2.00001f) { "Object scale must be between 0.5 and 2." }
                }
                resolved[entry.id] = transform
            }
        }
        return resolved
    }

    fun encode(): String {
        val objects = JSONArray()
        for (node in nodes) {
            val transform = node.transform
            val json = JSONObject().put("id", node.id).put("parentId", node.parentId)
                .put("transform", JSONObject().put("x", transform.x).put("y", transform.y).put("z", transform.z)
                    .put("yawRadians", transform.yaw).put("scale", transform.scale))
            when (val content = node.content) {
                SceneContent.Group -> json.put("kind", "group")
                is SceneContent.Cube -> json.put("kind", "cube").put("size", content.size).put("color", JSONArray(content.color))
                is SceneContent.Model -> json.put("kind", "model").put("url", content.url).put("targetWidthMeters", content.width)
            }
            objects.put(json)
        }
        return JSONObject().put("version", 1).put("objects", objects).put("metadata", JSONObject(metadata)).toString()
    }

    companion object {
        fun decode(source: String): SceneSnapshot {
            val root = JSONObject(source)
            require(root.get("version") == 1) { "Unsupported scene version." }
            val objects = root.getJSONArray("objects")
            val nodes = List(objects.length()) { index ->
                val node = objects.getJSONObject(index)
                val transform = node.getJSONObject("transform")
                val content = when (node.getString("kind")) {
                    "group" -> SceneContent.Group
                    "cube" -> {
                        val size = node.number("size")
                        val color = node.getJSONArray("color")
                        require(size > 0f && color.length() == 4) { "Invalid cube dimensions or color." }
                        SceneContent.Cube(size, List(4) { component ->
                            ((color.get(component) as? Number)?.toFloat() ?: Float.NaN).also {
                                require(it in 0f..1f) { "Invalid cube color component." }
                            }
                        })
                    }
                    "model" -> {
                        val width = node.number("targetWidthMeters")
                        require(width in 0.01f..20f) { "Model width must be from 0.01 to 20 meters." }
                        SceneContent.Model(node.optionalString("url"), width)
                    }
                    else -> error("Unknown scene object kind.")
                }
                SceneNode(node.getString("id"), node.optionalString("parentId"), SceneTransform(
                    transform.number("x"), transform.number("y"), transform.number("z"),
                    transform.number("yawRadians"), transform.number("scale"),
                ), content)
            }
            return SceneSnapshot(nodes, root.getJSONObject("metadata").toString()).also { it.transforms() }
        }

        private fun JSONObject.number(key: String): Float =
            ((get(key) as? Number)?.toFloat() ?: Float.NaN).also { require(it.isFinite()) { "Invalid $key." } }

        private fun JSONObject.optionalString(key: String): String? =
            if (isNull(key)) null else (get(key) as? String)?.takeIf { it.isNotBlank() } ?: error("Invalid $key.")
    }
}
