# System Architecture & Technical Specifications

## 1. High-Level Topology

```
┌────────────────────────────────────────────────────────┐
│                      Flutter UI                        │
│          (ARDemoScreen, Furniture Catalog, Cart)       │
└───────────────────────────┬────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────┐
│                   AR Engine (Dart)                     │
│               ARView (StatefulWidget)                  │
│                      ARSession                         │
└───────────────┬────────────────────────┬───────────────┘
                │                        │
   MethodChannel("session")     EventChannel("events")
                │                        │
                ▼                        ▼
┌────────────────────────────────────────────────────────┐
│              Native Bridge (Kotlin/Android)            │
│                 ArPlatformViewFactory                  │
│                    ArPlatformView                      │
│                ArMethodChannelHandler                  │
│                    ArEventEmitter                      │
└───────────────────────────┬────────────────────────────┘
                            │ owns (1:1 per view)
                            ▼
┌────────────────────────────────────────────────────────┐
│                    ArManager                           │
│  ├── Tracking & Session (ARCore Session)               │
│  ├── Spatial Anchors & Hit Testing                     │
│  └── Rendering Pipeline (GLSurfaceView / Filament)     │
└────────────────────────────────────────────────────────┘
```

---

## 2. Ownership & Invariants

1. **Non-Singleton `ArManager`:**
   - Every `ArPlatformView` creates and owns its own `ArManager`.
   - Never use global singletons for AR state to ensure clean view lifecycle, testing isolation, and zero memory leaks upon widget unmounting.
2. **Platform Abstraction Boundary:**
   - Flutter code must **never** import or mention ARCore, ARKit, Filament, RealityKit, Anchors, or HitResults.
   - Flutter only communicates in domain primitives: `CubeConfig`, `FurnitureConfig`, `Transform`, `ARTrackingState`.
3. **Native Spatial Authority:**
   - Touch coordinates and screen taps are converted into spatial anchors entirely in native code.
   - Spatial IDs (UUIDs) are generated natively and reported to Dart. Dart is a consumer and command dispatcher, not the spatial coordinator.
4. **Thread Safety & Lifecycle:**
   - ARCore session updates and OpenGL rendering execute on Android's `GLThread`.
   - Method channel commands arrive on the Android UI/Main thread.
   - Event channel emissions are always dispatched on the Main thread via `ArEventEmitter` (`Handler(Looper.getMainLooper())`).
   - Session lifecycle (`resume()` / `pause()`) is guarded by thread-safe flags (`sessionResumed`) to prevent race conditions during cold start.

---

### Phase 2 channel contract

The existing channels remain `cool_ar/ar/session` and `cool_ar/ar/events`.
Placement and registry mutations execute on the render thread. The event
channel delivers successful changes in that order.

| Command | Arguments | Result |
|---|---|---|
| `placeObject` | Existing cube configuration | `null` after arming the next tap. Placement is confirmed separately. |
| `removeObject` | `{id: String}` | `bool`, true when an existing object and its anchor were removed. |
| `clearObjects` | None | `int` count of removed objects. |

| Event type | Data |
|---|---|
| `objectPlaced` | `{id: String, position: {x: double, y: double, z: double}}`, coordinates in session meters at placement. |
| `objectRemoved` | `{id: String}` |
| `objectsCleared` | Empty map. Sent when objects are cleared, including during session teardown. |

Each cube has its own local anchor. IDs and positions are scoped to the
current session.

### Phase 3 model contract

| Command | Arguments | Result |
|---|---|---|
| `prepareModel` | `{url?: String, targetWidthMeters: double}`. Omit URL for the bundled chair. Supply an HTTPS URL for a self-contained GLB or a downloadable Google Drive file link. | `{width: double, height: double, depth: double}` in meters after the model is decoded and ready to place. Failures return a platform error. |

A successful prepare arms the next valid floor tap. Existing placement and
removal events carry the same UUID and position payloads. Native Android
normalizes the width uniformly, grounds the bottom of the model bounds at the
anchor, and lets Filament render the model over the existing camera surface.
File loading runs off the render thread. The renderer owns decoded model
resources and releases them when no placed or pending object uses them.

### Phase 4 interaction contract

Use the existing session and event channels. Android owns selection,
gestures, and committed transforms. Flutter receives:

| Event | Data |
|---|---|
| `selectionChanged` | `{id: String}` for selection, or an empty map when cleared. |
| `objectTransformed` | `{id: String, position: {x, y, z}, yawRadians: double, scale: double}` after a completed gesture or duplication. Position is in session meters, yaw is relative to the object's anchor, and scale is relative to its original prepared dimensions. |

`duplicateSelected` takes no arguments and returns a boolean. A true result
arms a copy of the selected object for the next valid floor tap. It receives
an independent anchor and a new ID via the existing placement event.
Delete uses the existing `removeObject(id)` command.

The native view picks the closest object intersected by the touch ray using
its transformed bounds. The Android overlay draws a bounding outline and a
floor ring projected from the same transform as the selected object. Drag
previews stay at the original floor height and
move the anchor once when committed. A two-finger gesture adjusts yaw and
uniform scale together, with scale constrained to 0.5 through 2 times the
original dimensions. Tracking loss cancels an unfinished gesture.

### Phase 5 scene contract

The existing session channel adds these commands.

| Command | Arguments | Result |
|---|---|---|
| `exportScene` | None | Versioned scene JSON string |
| `saveScene` | None | Null after the app-private saved layout is written |
| `restoreScene` | `{json: String}` | `{awaitingOrigin: bool}` after loading. A fresh session with a nonempty layout waits for a floor tap. |
| `restoreSavedScene` | None | Same result as `restoreScene`, or an error if there is no saved layout |
| `undoScene`, `redoScene` | None | Boolean indicating whether a history entry was applied |
| `resetScene` | None | Null after clearing the current layout. Reset is undoable. |

`sceneChanged {canUndo: bool, canRedo: bool, awaitingOrigin: bool}` reports history availability and whether a restored layout is waiting for a floor tap. Scene replacement sends the existing clear, placement, and transform events after the replacement succeeds.

Scene JSON version `1` has `version`, `objects`, and `metadata`. Nodes have a unique `id`, optional `parentId`, a `kind` of `group`, `cube`, or `model`, and `transform` with `x`, `y`, `z`, `yawRadians`, and uniform `scale`. Node transforms are relative to their parent or the room origin. Cubes carry `size` and four `color` components. Models carry `targetWidthMeters` and an optional HTTPS `url` for catalog assets. Omitting `url` uses the bundled chair. The layout stores room-relative geometry and metadata. A new AR session establishes its physical origin from a new tracked floor tap.

### Phase 6 model catalog contract

By default, **Catalog Models** in the standalone example lists the GLBs directly inside the shared Drive `Models` folder. The example scans the folder each time the picker opens and uses a 0.5 m placement width for Drive-only entries. Set `POCKETROOM_DRIVE_MODELS_URL` at build time to select a different public folder.

Set `POCKETROOM_AR_CATALOG_URL` to the backend's `GET /ar-models` endpoint for standalone Firestore model records. Each `Models` document stores `name`, `modelURL`, and numeric `W`, `H`, and `L` in meters. The backend returns `id`, `name`, `modelUrl`, `targetWidthMeters`, and `dimensionsMeters` with `width`, `height`, and `length`. The picker displays all three dimensions. Android loads the file URL and uses the stored width with uniform scaling. The optional `after` query parameter takes the previous page's `nextCursor`.

The existing `GET /products/ar-models` endpoint remains available for product-backed catalogs. It returns `id`, `name`, `modelUrl`, and `targetWidthMeters` from `products`.

Firestore product metadata uses `modelURL`, an HTTPS GLB, Drive file link, or public Drive folder link, and optional `modelWidthMeters` from 0.01 to 20. Legacy `dimensions.width` is in centimeters. The backend uses a valid model width first, then the product width in meters, then 0.5 m. The model bytes live at their file URL. The standalone demo resolves a Drive folder through its public listing and looks for GLBs directly inside it. It selects the single result automatically or asks the user to choose when there are several. Only the resolved file URL and width reach `prepareModel`. Saved layouts retain that file URL.

## 3. Technology Stack Decisions

| Subsystem | Android Choice | iOS Choice (Future) | Justification |
|---|---|---|---|
| **Tracking Engine** | ARCore (`com.google.ar:core:1.46.0`) | ARKit | Native OS spatial computing engine; lowest latency and zero overhead. |
| **Renderer (Phase 1-2)** | OpenGL ES 2.0 (`GLSurfaceView`) | RealityKit / Metal | Minimal dependencies for initial platform channel bridge verification. |
| **Renderer (Phase 3+)** | Google Filament | Apple RealityKit | High-performance mobile PBR, GLB model loading, shadows, and environment lighting without writing a custom game engine. |
| **Bridge Mechanism** | Flutter PlatformView (`AndroidView`) | `UiKitView` | Native hardware rendering surface required for camera passthrough and 3D overlay. |
| **Messaging** | `MethodChannel` & `EventChannel` | Same | Idiomatic, robust, decoupled boundary between Dart and platform runtimes. |

---

## 4. Package & Integration Architecture

The project is structured as a **reusable Flutter Plugin**:

```
cool_ar/
├── lib/                        <-- Reusable Dart API exported to consumers
│   ├── cool_ar.dart            <-- Public export contract (ARSession, ARView, models)
│   └── ar/...
├── android/                    <-- Self-contained native Android library
│   ├── build.gradle.kts        <-- ARCore / Filament dependencies
│   └── src/main/...            <-- ArPlatformView, ArManager, renderers
├── ios/                        <-- Reserved for the future iOS implementation
└── example/                    <-- Standalone test harness application
    ├── lib/main.dart           <-- Demo screen used for physical device validation
    └── android/                <-- Runner app executing tests without host app
```

### Host E-Commerce App Consumption
The existing e-commerce application adds this engine as a dependency:
```yaml
dependencies:
  cool_ar:
    path: ../cool_ar # or git repo
```
Flutter registers `CoolArPlugin` and merges the Android library manifest into the host app. The plugin attaches lifecycle and camera permission handling to the current Activity and registers the existing view type and event channel. The shared channel names support one active `ARView` per Flutter engine. The example runner has no AR-specific native setup.

---

## 5. Multi-User Collaboration Topology

Shared AR sessions require decoupling **spatial coordinate alignment** from **live interaction streaming**:

```
┌────────────────────────────────────────────────────────────────────────┐
│                      Tier 1: Spatial Alignment                         │
│                    (Establish Shared Coordinate (0,0,0))               │
│                                                                        │
│   • Primary: Google Cloud Anchors (cross-platform Android + iOS)      │
│   • Offline Fallback: Physical QR Code / Image Marker on room floor    │
│   • Responsibility: Once at session start to align world origins       │
└───────────────────────────────────┬────────────────────────────────────┘
                                    │
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                   Tier 2: Real-Time Interaction Sync                   │
│                     (Live 60 FPS Delta Streaming)                      │
│                                                                        │
│   • Transport: Local Wi-Fi (WebSockets / WebRTC) or Cloud (Firebase)   │
│   • Payload: Minimal JSON deltas (move, rotate, scale, place, delete)  │
│   • Note: Cloud Anchors do NOT stream continuous movement deltas       │
└────────────────────────────────────────────────────────────────────────┘
```

