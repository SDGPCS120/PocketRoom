# AR Furniture Engine — 10-Phase Roadmap

> **Project Goal**  
> Build a lightweight, commercial-grade, cross-platform AR engine that replaces Unity inside a Flutter furniture e-commerce platform.  
> Flutter owns business logic and UI. Native Android (ARCore/Filament) and iOS (ARKit/RealityKit) own spatial computing.

---

## Strategic Principles

1. **Flutter never knows platform internals.** No ARCore, ARKit, SceneView, RealityKit, Anchors, or HitResults exposed to Dart.
2. **Rendering is delegated, not written.** Delegate rendering to Filament (Android) and RealityKit (iOS). We are building an AR engine, not a game engine.
3. **Composition over inheritance.** `FurnitureObject` composed of `Transform`, `Renderable`, `Metadata`, `SelectionState`, `SynchronizationState`.
4. **Single-responsibility subsystems.** No monolithic god objects. Separate managers for Tracking, Gestures, Selection, Assets, Scene, Persistence.
5. **Only ship what we use.** Zero unused bloat (e.g. no unnecessary face/mesh tracking or heavy frameworks).

---

## The 10 Phases

### Phase 0: Architecture Contracts
- **Goal:** Define the public Dart API contracts before implementation.
- **Deliverables:** API surface (`ARSession`, `ARView`, `CubeConfig`/`FurnitureConfig`, events, state models).
- **Status:** Completed.

### Phase 1: Session Foundation
- **Goal:** Prove Flutter communicates cleanly with native ARCore via Platform Channels.
- **Deliverables:**
  - `ARView` (PlatformView hosting native GL surface)
  - `MethodChannel` (`cool_ar/ar/session`) & `EventChannel` (`cool_ar/ar/events`)
  - Camera lifecycle, session resume/pause synchronization
  - Horizontal plane detection
  - Basic camera background feed & prototype cube rendering
- **Status:** Completed & Verified.

### Phase 1.5: Plugin Package Restructuring
- **Goal:** Establish the reusable Flutter Plugin package boundary early rather than deferring to Phase 10.
- **Deliverables:**
  - Convert project structure to standard Flutter Plugin format (`lib/`, `android/`, `ios/`).
  - Move standalone demo screen into `example/lib/main.dart` for isolated local testing.
  - Allows the existing e-commerce app to consume the engine via `path: ../cool_ar` at any stage without copying native code.
- **Status:** Plugin and Android example implemented. Analysis, tests, and APK builds passed.
- **Completion checks:** The example app passes analysis, tests, and an Android debug build. A supported Android device confirms camera startup, plane detection, cube placement, and pause/resume.

### Phase 2: Object Placement
- **Goal:** Native anchor management and procedural object placement.
- **Deliverables:**
  - Native hit testing on plane polygon
  - Native UUID generation passed up to Flutter (Flutter never generates spatial IDs)
  - One anchor per placed object for independent movement and persistence
  - Placed object registry (`ObjectRegistry`, `AnchorManager`)
  - Remove / clear placed objects via MethodChannel
- **Status:** Implemented and verified by analysis, tests, and Android builds. On the Galaxy M31, the ARM64 release placed and removed multiple cubes, cleared up to 17 at once, and placed new cubes after clearing. Visual anchor stability and the remaining device runbook checks are open.

### Phase 3: GLB Asset Pipeline
- **Goal:** Replace procedural cubes with real 3D furniture models.
- **Architectural Shift:** Use **Google Filament** for Android furniture rendering. Keep the existing ARCore camera feed and cube test path.
- **Deliverables:**
  - Asynchronous `.glb` downloading, decoding, and instancing
  - Multi-tier `AssetRepository` (Memory Cache $\to$ Disk Cache $\to$ Network)
  - Scale normalization (normalizing vendor CAD/3D model scales on load)
  - Bounding box calculation for accurate spatial footprints
- **Status:** Implemented. Flutter analysis, tests, and Android debug/release builds passed. The bundled chair appeared on the Galaxy M31. Device performance and a hosted catalog GLB test are open.

### Phase 3.5: Asset Validation Pipeline
- **Goal:** Pre-processing and asset optimization.
- **Deliverables:**
  - Automated [catalog GLB validator](ASSET_VALIDATION.md) with structural checks, mobile geometry and material limits, and a JSON report for intake.
  - GitHub Actions validates bundled assets and runs the policy tests.
- **Status:** Intake validator implemented. Catalog upload enforcement belongs in the host backend.

### Phase 4: Interaction System
- **Goal:** Manipulate furniture in AR space.
- **Deliverables:**
  - One-finger drag along the object's floor plane, two-finger twist for yaw, and two-finger pinch within 0.5×–2× scale
  - Native `SelectionManager` with a projected bounding outline and floor ring around the selected object
  - Delete the selected object, place a duplicate with the next floor tap, and receive committed transforms in Flutter
- **Status:** Implemented on Android. Verified selection indicators, gestures, duplicate, and delete on the Galaxy M31. The tracking-loss cancellation check is open. Contact shadows remain part of Phase 9.

### Phase 5: Scene System
- **Goal:** The engine understands an entire room layout.
- **Deliverables:**
  - Scene graph with hierarchical transforms
  - Versioned JSON scene serialization (`version`, `objects`, `metadata`)
  - Immutable snapshot-based Undo/Redo (`HistoryManager`)
  - Scene save, restore, and reset
- **Status:** Implemented on Android. The example saves one local layout. In a new session, restoring it prompts for a floor origin. Nested groups can be authored through the JSON API.

### Phase 6: Catalog Models (Current Implementation)
- **Goal:** Prove the engine can load catalog models. Connecting it to the existing Flutter e-commerce app (catalog, cart) is deferred to the final integration step (see below).
- **Deliverables:**
  - Standalone AR demo loads Firestore model metadata through the catalog API and places a selected model at its configured width.
  - Strict dependency inversion: `Product != FurnitureObject`
  - `FurnitureMapper` and `ProductAdapter` in the application layer
  - App depends on AR engine; AR engine has zero imports from e-commerce app
  - **Deferred to final integration:** `FurnitureMapper` and `ProductAdapter` in the shopping app, "View in Room" from product details, and "View Cart in Room" (every cart item becomes placeable furniture)
- **Status:** The standalone demo reads the model name, dimensions, and Google Drive file link through the Firestore-backed catalog API. The Firestore emulator verified the read path. Live catalog checks require a deployed HTTPS backend. **Engine side complete (2026-12-23).** Shopping app and cart integration moved to the final integration step. The engine stays standalone until then.

### Phase 7: Collaboration (Multiplayer)
- **Goal:** Shared AR sessions between multiple users in the same room.
- **Two-Tier Architecture:**
  - **Tier 1 (Spatial Alignment):** Google Cloud Anchors (or physical QR code/marker on floor) to align both devices to the exact same $(0,0,0)$ origin.
  - **Tier 2 (Real-Time State Sync):** Real-time network transport (Local Wi-Fi / WebSockets / Firebase) streaming 60 FPS delta messages (`place`, `move`, `rotate`, `scale`, `delete`).
- **Deliverables:**
  - Coordinate origin resolver (Cloud Anchors Android + iOS)
  - Network sync adapter for lightweight JSON delta messages
  - Object ownership management (`ownerId`) for conflict resolution during concurrent manipulation

### Phase 8: Persistence
- **Goal:** Saved rooms persist across days and app restarts.
- **Deliverables:**
  - Unified `PersistenceProvider` interface
  - Android: Google Cloud Anchors / Geospatial
  - iOS: ARWorldMap / RealityKit persistence
  - Decoupling furniture layout metadata from tracking anchor data

### Phase 9: Rendering Quality & Realism
- **Goal:** Photorealistic furniture rendering for purchase confidence.
- **Deliverables:**
  - Real-time contact shadows and plane shadows
  - Depth API / environment occlusion (furniture hidden behind walls and real objects)
  - Image-Based Lighting (IBL) & HDR environment reflection probes
  - Distance-based Level of Detail (LOD)

### Phase 10: Production Engine Polish & Release
- **Goal:** Commercial release hardening and production telemetry.
- **Deliverables:**
  - In-engine performance monitoring (FPS HUD, memory budget, tracking telemetry)
  - Automated unit and integration test suite in CI
  - Public API documentation and comprehensive example showcase app

### Final Integration: Shopping App Connection
- **Decision (2026-12-23):** The AR engine stays standalone and is not connected to the shopping app until the engine phases are finished.
- **Deliverables:**
  - `FurnitureMapper` and `ProductAdapter` in the shopping app's application layer (`Product != FurnitureObject`)
  - "View in Room" from product details and "View Cart in Room"
  - Live HTTPS catalog check on a physical device (needs the catalog backend deployed; Cloud Run billing is currently disabled on `pocketroom-mobile`)
- **Status:** Not started.
