# Project State & Implementation Log

**Last Updated:** December 2, 2026

**Current implementation milestone:** Phase 4 (Interaction System). Remaining device sign-off checks from earlier phases are still open.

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
- The signed ARM64 release was installed on the Galaxy M31. Logcat confirmed ARCore startup, cube placement, drag commits, yaw changes, and scaling up to the 2× limit.
- The remaining checks are tracked in the [Phase 4 device runbook](TESTING.md#phase-4-interaction-retest).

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
| **Object Interaction** | Native selection, floor drag, constrained pinch, twist, duplicate, and delete | Verify gestures and the selection outline on a phone | Phase 4 |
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

### Current (Phase 4: Interaction System)

- [x] Select cubes or furniture using a native ray test and show a bounding outline.
- [x] Preview movement on the object's floor plane and commit the new anchor on release. Support twist and pinch with a 0.5×–2× scale range.
- [x] Add Duplicate and Delete Selected in the example and publish committed transforms through the Dart API.
- [ ] Verify gestures, outline alignment, and cancellation on tracking loss with the [Phase 4 device checks](TESTING.md#phase-4-interaction-retest).
