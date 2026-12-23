package com.example.cool_ar.ar

import android.opengl.Matrix
import android.view.Surface
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.SwapChain
import com.google.android.filament.SwapChainFlags
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.FilamentInstance
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import java.nio.ByteBuffer

/** Owns model GPU resources. All methods run on the AR render thread. */
internal class FurnitureRenderer {
    private val entities = EntityManager.get()
    private val engine = Engine.create(Engine.Backend.OPENGL)
    private val renderer = engine.createRenderer()
    private val scene = engine.createScene()
    private val view = engine.createView()
    private val cameraEntity = entities.create()
    private val camera = engine.createCamera(cameraEntity)
    private val light = entities.create()
    private val materials = UbershaderProvider(engine)
    private val assets = AssetLoader(engine, materials, entities)
    private val resources = ResourceLoader(engine)
    private var chain: SwapChain? = null
    private val models = mutableMapOf<String?, Model>()
    private var loading: Load? = null
    private var armed: Armed? = null
    private val projection = DoubleArray(16)
    private var lastCameraFrame = Long.MIN_VALUE
    private var lastSubmission = 0L
    private var dirty = true

    init {
        view.scene = scene
        view.camera = camera
        view.blendMode = View.BlendMode.TRANSLUCENT
        view.isPostProcessingEnabled = false
        view.setShadowingEnabled(false)
        renderer.clearOptions = Renderer.ClearOptions().apply {
            clear = true
            clearColor = floatArrayOf(0f, 0f, 0f, 0f)
        }
        camera.setExposure(16f, 1f / 125f, 100f)
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .direction(-0.4f, -1f, -0.5f).intensity(100_000f).build(engine, light)
        scene.addEntity(light)
    }

    fun prepare(source: String?, data: ByteArray, width: Float, done: (Result<Bounds>) -> Unit) {
        load(source, data) { done(it.mapCatching { model -> arm(model, width) }) }
    }

    fun sceneInstance(source: String?, width: Float): Instance? = models[source]?.let { model ->
        instanceOf(model, width)
    }

    fun loadSceneInstance(source: String?, data: ByteArray, width: Float, done: (Result<Instance>) -> Unit) {
        load(source, data) { result ->
            done(result.mapCatching { model ->
                try {
                    instanceOf(model, width)
                } catch (error: Exception) {
                    releaseUnused(model)
                    throw error
                }
            })
        }
    }

    private fun load(source: String?, data: ByteArray, done: (Result<Model>) -> Unit) {
        val cached = models[source]
        if (cached != null) {
            done(Result.success(cached))
            return
        }
        check(loading == null) { "Another model is loading." }
        val asset = assets.createAsset(ByteBuffer.wrap(data))
        if (asset == null) {
            done(Result.failure(IllegalArgumentException("Could not decode the GLB model.")))
            return
        }

        try {
            require(asset.resourceUris.isEmpty()) { "Use a GLB with embedded resources." }
            require(asset.renderableEntities.isNotEmpty()) { "The GLB has no renderable geometry." }
            val extent = asset.boundingBox.halfExtent
            val center = asset.boundingBox.center
            require(extent.all { it.isFinite() && it > 0 } && center.all { it.isFinite() }) {
                "The GLB must have finite, nonzero dimensions."
            }
            check(resources.asyncBeginLoad(asset)) { "Could not load GLB resources." }
            loading = Load(Model(source, asset, extent, center), done)
        } catch (error: Exception) {
            resources.asyncCancelLoad()
            assets.destroyAsset(asset)
            done(Result.failure(error))
        }
    }

    fun advanceLoading() {
        val current = loading ?: return
        try {
            resources.asyncUpdateLoad()
            if (resources.asyncGetLoadProgress() < 1f) return
            loading = null
            models[current.model.source] = current.model
        } catch (error: Exception) {
            loading = null
            resources.asyncCancelLoad()
            assets.destroyAsset(current.model.asset)
            current.done(Result.failure(error))
            return
        }
        current.done(Result.success(current.model))
    }

    private fun arm(model: Model, width: Float): Bounds {
        val previous = armed?.model
        val scale = width / (2 * model.extent[0])
        val height = 2 * model.extent[1] * scale
        val depth = 2 * model.extent[2] * scale
        require(scale.isFinite() && height.isFinite() && depth.isFinite()) { "Invalid scaled model bounds." }
        models[model.source] = model
        armed = Armed(model, width)
        if (previous != null && previous !== model) releaseUnused(previous)
        return Bounds(width, height, depth)
    }

    fun hasArmedModel() = armed != null

    fun placeArmed(): Instance {
        val selected = checkNotNull(armed)
        val instance = instanceOf(selected.model, selected.width)
        armed = null
        return instance
    }

    fun duplicate(instance: Instance): Instance = instanceOf(instance.model, instance.targetWidth)

    private fun instanceOf(model: Model, width: Float): Instance {
        val scale = width / (2 * model.extent[0])
        require(scale.isFinite() && scale > 0f && model.extent.all { (2 * it * scale).isFinite() }) {
            "Invalid scaled model bounds."
        }
        val instance = model.free.removeFirstOrNull()
            ?: checkNotNull(assets.createInstance(model.asset)) { "Could not instance the GLB model." }
        model.active++
        return Instance(model, instance, scale, width)
    }

    fun disarm() {
        val model = armed?.model ?: return
        armed = null
        releaseUnused(model)
    }

    fun update(instance: Instance, matrix: FloatArray, visible: Boolean) {
        if (visible != instance.visible) {
            instance.visible = visible
            if (visible) scene.addEntities(instance.native.entities)
            else scene.removeEntities(instance.native.entities)
            dirty = true
        }
        if (!visible) return
        val model = instance.model
        Matrix.translateM(matrix, 0, -model.center[0] * instance.scale,
            (model.extent[1] - model.center[1]) * instance.scale, -model.center[2] * instance.scale)
        Matrix.scaleM(matrix, 0, instance.scale, instance.scale, instance.scale)
        val transforms = engine.transformManager
        transforms.setTransform(transforms.getInstance(instance.native.root), matrix)
    }

    fun release(instance: Instance) {
        if (instance.visible) scene.removeEntities(instance.native.entities)
        dirty = true
        val model = instance.model
        model.active--
        model.free.addLast(instance.native)
        releaseUnused(model)
    }

    private fun releaseUnused(model: Model) {
        if (model.active > 0 || armed?.model === model) return
        models.remove(model.source)
        assets.destroyAsset(model.asset)
    }

    fun setSurface(surface: Surface?, width: Int, height: Int) {
        chain?.let { engine.destroySwapChain(it); engine.flushAndWait() }
        chain = surface?.let { engine.createSwapChain(it, SwapChainFlags.CONFIG_TRANSPARENT) }
        if (surface != null && width > 0 && height > 0) resize(width, height)
        dirty = true
    }

    fun resize(width: Int, height: Int) {
        if (width > 0 && height > 0) view.viewport = Viewport(0, 0, width, height)
        dirty = true
    }

    fun draw(timestamp: Long, cameraMatrix: FloatArray, projectionMatrix: FloatArray, hasObjects: Boolean) {
        val output = chain ?: return
        if (!dirty && (!hasObjects || lastCameraFrame == timestamp)) return
        val now = System.nanoTime()
        // A small margin avoids skipping every other camera frame on a 30 Hz stream.
        if (!dirty && now - lastSubmission < MIN_SUBMISSION_INTERVAL_NS) return
        camera.setModelMatrix(cameraMatrix)
        for (index in projection.indices) projection[index] = projectionMatrix[index].toDouble()
        camera.setCustomProjection(projection, 0.1, 100.0)
        if (renderer.beginFrame(output, 0L)) {
            renderer.render(view)
            renderer.endFrame()
            lastSubmission = now
            lastCameraFrame = timestamp
            dirty = false
        }
    }

    fun destroy() {
        loading?.let {
            resources.asyncCancelLoad()
            assets.destroyAsset(it.model.asset)
            it.done(Result.failure(IllegalStateException("The AR session was closed.")))
        }
        loading = null
        for (model in models.values) assets.destroyAsset(model.asset)
        models.clear()
        setSurface(null, 0, 0)
        resources.destroy()
        assets.destroy()
        materials.destroyMaterials()
        materials.destroy()
        engine.destroyEntity(light)
        entities.destroy(light)
        engine.destroyCameraComponent(cameraEntity)
        entities.destroy(cameraEntity)
        engine.destroyView(view)
        engine.destroyScene(scene)
        engine.destroyRenderer(renderer)
        engine.destroy()
    }

    data class Bounds(val width: Float, val height: Float, val depth: Float) {
        fun toMap() = mapOf("width" to width.toDouble(), "height" to height.toDouble(), "depth" to depth.toDouble())
    }

    class Model(val source: String?, val asset: FilamentAsset, val extent: FloatArray, val center: FloatArray) {
        val free = ArrayDeque<FilamentInstance>().apply { add(asset.instance) }
        var active = 0
    }

    class Instance(val model: Model, val native: FilamentInstance, val scale: Float, val targetWidth: Float) {
        var visible = false
    }

    private data class Armed(val model: Model, val width: Float)
    private data class Load(val model: Model, val done: (Result<Model>) -> Unit)

    companion object {
        private const val MIN_SUBMISSION_INTERVAL_NS = 31_000_000L

        fun create(): FurnitureRenderer {
            Filament.init()
            Gltfio.init()
            return FurnitureRenderer()
        }
    }
}
