# Project State & Implementation Log

**Last Updated:** December 23, 2026

**Current implementation milestone:** Phase 6 (Catalog Models) is complete on the engine side. By decision on 2026-12-23, the engine stays standalone: shopping app integration (`FurnitureMapper`, `ProductAdapter`, "View Cart in Room") is the final step after the engine phases. Open items: the live HTTPS catalog check (Cloud Run billing is disabled) and the remaining device sign-off checks from earlier phases.

---

## 1. Current Status

The Phase 1 Android prototype was previously verified on device for camera passthrough, horizontal plane detection, and cube placement. The engine is now a reusable `cool_ar` Flutter plugin with a local dependency from `example/`.

### Phase 1.5 Verification

- Plugin registration and the camera permission were confirmed in the Android example build outputs.
- Flutter 3.41.2 analysis reported no issues. All four Dart tests passed.
- The example debug APK built and its Android signature verified.
- The initial build checks were run without a phone. The December 2 M31 test below records the subsequent device results.

### Galaxy M31 Device Feedback

- A user reported that Place Cube repeatedly appeared and disappeared. The demo had tied button visibility to camera tracking, which can fluctuate independently of whether a plane has been found.
- The example now keeps the button visible, disables it immediately when tracking drops, and re-enables it after tracking is steady for 400 ms. The guidance suggests moving slowly over a brightly lit surface with visible detail.
- Example analysis and the pause/recovery widget test passed. The rebuilt debug APK passed signature verification. The widget test covers the button behavior with simulated tracking events.

### Galaxy M31 Release Comparison (December 2, 2026)

- In the debug run on the M31, ARCore reported low visual-inertial tracking frequency (about 6 to 9 Hz), skipped frames, and repeated loss of tracking. Logcat contained no successful cube placement.
- Built, signature-verified, and installed the ARM64 release example on the same M31. Logcat confirmed ARCore session startup.
- In the release scan, Logcat confirmed seven successful anchored cube placements. The capture contained no low VIO frequency warnings or skipped-frame messages and one tracking loss event. This verifies surface placement on the M31 in release mode. Pause/resume and the rest of the device runbook still need sign-off.

### Phase 2 Verification

- The Android registry gives every successfully placed cube a native UUID and a distinct local anchor. Flutter receives its position in meters and updates the example from native events.
- Removal and clearing detach anchors on the GL thread. The engine keeps the registry when rebuilding only the GL resources and clears it when the AR session is destroyed.
- Flutter analysis passed with no issues. Four package tests and two example widget tests passed. The Android debug APK and ARM64 release APK built successfully, and the release passed signature verification.
- M31 release Logcat confirmed multiple placements, individual removals down to zero, Clear All with up to 17 cubes, and successful placement after clearing. Multi-cube stability while moving still needs visual confirmation.

### Phase 3 Verification

- Android can prepare the bundled chair or download a self-contained HTTPS GLB. Raw bytes are cached in bounded memory and disk caches. Filament decodes resources asynchronously and reuses model instances.
- Width normalization preserves proportions, grounds the model using its bounds, and returns width, height, and depth in meters. Placed models use the existing UUID, anchor, and removal contract.
- Flutter analysis and all six tests passed. Debug and release example builds passed. The signed release installed on the Galaxy M31. The ARM64-only distribution APK verified at 21.2 MiB.
- A Galaxy M31 user confirmed the chair was visible and reported lag after placement. Logcat confirmed placement and clearing, with some skipped UI frames before placement. It did not isolate the source of the lag.
- The performance update reduces the furniture overlay to half resolution per axis, paces steady furniture draws at roughly 30 frames per second, and registers the camera texture only on surface creation or resume. The camera preview stays at its original size.
- Analysis, all six tests, and both Android builds passed for the performance update. The signed ARM64 release was installed on the M31. A device performance retest, a live HTTPS catalog model, and the disk cache check remain open.

### Phase 3.5 Verification

- The [catalog validator](ASSET_VALIDATION.md) checks self-contained GLB files against the glTF specification and PocketRoom's mobile limits. It emits a pass/fail report with the asset digest, geometry, textures, and material counts.
- The bundled chair passed with 84 drawn triangles, seven draw calls, and two materials. Six validator tests passed, including rejection of oversized geometry and textures.
- The `ar-engine` asset workflow checks bundled GLBs. Host catalog upload integration is open.

### Phase 4 Verification

- Flutter analysis reported no issues. Five package tests and two example widget tests passed. The Android debug APK and ARM64 release APK built successfully.
- The December 2 build on the Galaxy M31 confirmed ARCore startup, cube placement, drag commits, yaw changes, and scaling up to the 2× limit in Logcat.
- The December 3 build adds a projected floor ring next to the selection outline. Both indicators use the same native transform and clear on tracking loss. The signed ARM64 release installed on the Galaxy M31.
- On the December 3 Galaxy M31 run, a device screenshot showed the outline and ring aligned with the selected chair. Logcat confirmed chair dragging, rotation, scaling, a duplicate with a distinct ID and matching yaw and scale, and removal down to zero objects.
- Gesture cancellation during tracking loss remains in the [Phase 4 device runbook](TESTING.md#phase-4-interaction-retest).

### Phase 5 Implementation

- Android captures immutable room-relative layouts on committed edits and keeps up to 50 undo steps. Undo and redo stage assets and anchors before replacing the visible layout. A new edit after undo clears redo history.
- Scene JSON version 1 supports nested transform groups, cubes, bundled and HTTPS furniture, and room metadata. The Flutter example’s **Room layout** menu saves one app-private layout and can restore it in the same session or at a new tapped floor origin.
- Flutter analysis, eight Flutter tests, three Android scene and history tests, a JSON round-trip smoke check, and both Android builds passed. The ARM64 release signature verified.
- The first Galaxy M31 layout run caught a crash after writing a layout. Android sent `kotlin.Unit` as the `saveScene` success result. The updated build sends a codec-supported null result, and Logcat now records completed saves under `SceneManager`.
- On the corrected ARM64 release, Galaxy M31 Logcat confirmed saving, clearing the layout, restoring a chair in the same session, and undoing and redoing an edit. The fresh-session restore check is still open in the [Phase 5 device runbook](TESTING.md#phase-5-layout-retest).

- Temporary catalog storage accepts an individual Google Drive link for a self-contained GLB. App-private scene exports preserve the original file URL so a saved layout can load the model again.
- Drive URL and redirect tests passed. The supplied Drive chair downloaded as glTF JSON with external files. A self-contained GLB built from the matching Poly Haven assets passed the catalog validator. Live GLB placement awaits the uploaded file link. The `pocketroom-mobile` backend configuration awaits authorized Firebase credentials for a live product write.

### Phase 6 Model Catalog

- The standalone Flutter demo lists models through a paginated Firestore-backed catalog endpoint. Selecting an entry passes its HTTPS or Drive link and width to Android, which prepares the model for the next floor tap.
- Product records use `modelURL` and an optional `modelWidthMeters`. Existing products can use `dimensions.width` in centimeters. The engine package stays independent of Firestore and the shopping app.
- A Nest smoke test read 52 items across two pages from the local Firestore emulator. It verified width precedence, response fields, and exclusion of an obsolete `.gltf` URL. The Flutter widget test verified that the selected URL and width reach the native method channel.
- The Galaxy M31 fetched the test catalog over USB from the Firestore emulator and cached a GLB with the same SHA-256 as the source. Catalog browsing and preparation now work while tracking is paused. ARCore reported no tracking during the placement retest, including on the profile build.
- Floor placement diagnosis on the M31 found camera and motion tracking dropping below 9 Hz and ARCore reporting `INSUFFICIENT_FEATURES`. Android now waits for new camera images on the GL thread and logs tracking reasons and floor-tap misses separately. The camera-paced profile run continued to lose tracking.
- The signed camera-paced release entered tracking and anchored one model and four cubes on the M31. The run also confirmed movement, rotation, scaling, and model removal. The normal release requires an HTTPS catalog endpoint. The placement comparison used the local demo controls.
- The live Firebase and Android placement check needs a deployed HTTPS catalog endpoint and a Firestore product with a downloadable GLB. See the [catalog device runbook](TESTING.md#phase-6-catalog-models).
- The demo also accepts a public Drive folder link through **Load Model from Link** or a catalog record. A live resolver check found the uploaded lounge chair GLB directly in the shared `Models` folder. The resolver uses Drive's public embedded listing and skips subfolders and `.gltf` files.
- The signed release on the Galaxy M31 resolved the shared `Models` folder and prepared the lounge chair at 50 cm wide. Logcat confirmed placement after a floor tap.
- **Catalog Models** in a default demo build lists the GLBs directly inside the shared Drive `Models` folder. A live test of the default catalog returned the lounge chair. The signed release installed on the M31. A build configured with `POCKETROOM_AR_CATALOG_URL` can still use the Firestore-backed catalog.
- The live `pocketroom-mobile/Models` chair document contains `W`, `H`, and `L` in meters, its display name, and its Drive file URL. The authenticated backend maps those fields through `GET /ar-models`. The emulator test confirmed the complete response, and the Flutter test confirmed the measurements and the URL sent for placement. The live demo needs the deployed HTTPS endpoint.
- The standalone catalog process in the `Dev` worktree starts in production mode without Redis. The emulator smoke test verified the `/ar-models` response and confirmed that the shopping API routes are absent. The Cloud Run source deployment is documented in the backend README and is pending.
- In the December 3 M31 comparison, the Firestore-over-USB profile APK repeatedly lost camera tracking and logged floor-tap misses. ARCore reported insufficient visual features and visual-inertial tracking at about 5–9 Hz. After installing the signed release with the Drive catalog, the same phone reached `TRACKING` and logged a successful model placement. Catalog-backed placement with the deployed Firestore API still needs a release retest.

### Previously Verified Phase 1 Capabilities
- [x] **Platform Channel Bridge:** Flutter hosts native `AndroidView` via `ArPlatformViewFactory` / `ArPlatformView`.
- [x] **Channel Communication:**
  - `MethodChannel`: `cool_ar/ar/session` (commands: `placeObject`, `dispose`).
  - `EventChannel`: `cool_ar/ar/events` (events: `sessionReady`, `trackingStateChanged`, `error`).
- [x] **Lifecycle & Thread Safety:**
  - `ArEventEmitter` posts events safely to Android's main looper.
  - ARCore `Session.resume()` called synchronously on the GL thread upon surface creation to prevent `SessionPausedException`.
  - Guarded frame loop with volatile `sessionResumed` flag.
  - Pause/resume forwarding from `MainActivity` to `ArPlatformView` and `ArManager`.
- [x] **Camera Background Feed:**
  - `BackgroundRenderer.kt` samples ARCore's external OES camera texture.
  - Proper UV coordinates mapping via separate `quadTexCoordsOriginal` and `quadTexCoords` buffers to prevent single-color feed collapse.
- [x] **Horizontal Plane Detection:**
  - ARCore configured for `PlaneFindingMode.HORIZONTAL`.
  - Hit testing against detected polygon plane surfaces.

---

## 2. Technical Debt & Planned Transitions

| Item | Current State | Planned Target | Target Phase |
|---|---|---|---|
| **Renderer Engine** | Filament for furniture over the existing ARCore camera surface. Cube rendering remains available in the demo. | Device rendering and performance verification | Phase 3 |
| **Object Management** | `ObjectRegistry` and `AnchorManager` with native UUIDs, per-object anchors, and remove/clear operations | Verify multiple anchors and removal on a phone | Phase 2 |
| **Object Interaction** | Native selection with outline and floor ring, floor drag, constrained pinch, twist, duplicate, and delete | Verify the remaining gestures and visual checks on a phone | Phase 4 |
| **Package Structure** | Android plugin with a standalone `example/` harness | Physical device sign-off for the packaged plugin | Phase 1.5 |

---

## 3. Active Roadmap Tasks

### Immediate (Phase 1.5: Plugin Restructuring)
- [x] Package the Dart API and Android library as a Flutter plugin. Reserve `ios/` for the future native iOS implementation.
- [x] Move the demo to `example/lib/main.dart` and consume the plugin via a path dependency.
- [x] Run Flutter analysis and tests, and build the example Android debug APK.
- [x] Verify camera startup, floor detection, and cube placement on a Galaxy M31 using the ARM64 release example.
- [ ] Verify fresh install and the camera permission prompt.
- [ ] Verify background and resume, plus recovery after deliberately covering the camera.
- [ ] Run the anchor drift and five-minute memory/performance checks in [TESTING.md](TESTING.md#5-tier-4-physical-device-verification-runbook).

### Phase 2: Object Placement & Registry
- [x] Extract `AnchorManager` and `ObjectRegistry` from `ArManager`.
- [x] Generate native UUIDs and emit `objectPlaced(id, position)` after successful placement.
- [x] Add `removeObject(id)` and `clearObjects()` to the Dart API and Android channel handler.
- [x] Exercise placement and removal event handling in automated tests and build the Android debug and ARM64 release APKs.
- [x] Verify multiple placements, Remove Last, Clear All, and placement after clearing on the M31 with Logcat.
- [ ] Confirm independent anchors stay in place while moving around multiple cubes.

### Phase 4: Interaction System

- [x] Select cubes or furniture using a native ray test and show a bounding outline and floor ring.
- [x] Preview movement on the object's floor plane and commit the new anchor on release. Support twist and pinch with a 0.5×–2× scale range.
- [x] Add Duplicate and Delete Selected in the example and publish committed transforms through the Dart API.
- [x] Verify chair gestures, duplicate and delete, and the selection indicators on the Galaxy M31.
- [ ] Verify cancellation on tracking loss with the [Phase 4 device checks](TESTING.md#phase-4-interaction-retest).

### Current (Phase 5: Scene System)

- [x] Capture room-relative snapshots and compose nested group transforms.
- [x] Export and import versioned JSON and add local save, restore, reset, undo, and redo.
- [x] Verify save, reset, undo, redo, and in-session restore on the Galaxy M31.
- [ ] Verify restoring to a new floor origin after restarting the app.
