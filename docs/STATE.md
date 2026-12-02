# Project State & Implementation Log

**Last Updated:** December 2, 2026

**Current Milestone:** Phase 1.5 (Plugin Restructuring). Implementation and automated checks passed. Camera startup, floor detection, and anchored placement passed on the Galaxy M31 in release mode. The remaining device checks are open before Phase 2.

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
| **Renderer Engine** | Handwritten OpenGL ES 2.0 (`BackgroundRenderer`, `CubeRenderer`) | Google Filament (`SurfaceView` integration) | Phase 3 |
| **Object Management** | Single `pendingCubeConfig` / basic `placedCubes` list | Formal `ObjectRegistry` & `AnchorManager` with native UUIDs | Phase 2 |
| **Tap Handling** | Raw `queuedTap` touch event in `ArManager` | Dedicated `GestureManager` with hit-test coordinate translation | Phase 2 / Phase 4 |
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

### Next (Phase 2: Object Placement & Registry)
- [ ] Refactor `ArManager` to extract `AnchorManager` and `ObjectRegistry`.
- [ ] Implement native UUID generation for placed objects and emit `objectPlaced(id, position)` to Flutter.
- [ ] Add `removeObject(id)` and `clearObjects()` to Dart `ARSession` and native `ArMethodChannelHandler`.
- [ ] Verify multi-cube placement stability with independent anchors under continuous tracking movement.
