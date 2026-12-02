# Testing Strategy & Quality Assurance Protocol

> **Core Principle**  
> We cannot bring a physical living room into a continuous integration runner. Therefore, testing in this project is divided into **automated offline verification** (Dart unit tests, platform channel mocks, compilation gates) and **deterministic hardware verification** (ARCore playback, physical device runbook).

---

## 1. The 4-Tier Testing Pyramid

```
                ┌─────────────────────────────────┐
                │     Physical Device Runbook     │  Manual protocol before phase sign-off
                │    (Camera, Plane stability)    │
                ├─────────────────────────────────┤
                │   ARCore Recording & Playback   │  Deterministic sensor replay
                │     (Repeatable AR testing)     │
                ├─────────────────────────────────┤
                │     Native Android Unit Tests   │  Kotlin math, handlers, event emitter
                │      (Robolectric / JUnit)      │
                ├─────────────────────────────────┤
                │    Dart Unit & Widget Tests     │  Models, channel mocks, UI overlays
                │         (flutter test)          │  Runs in milliseconds on CI
                └─────────────────────────────────┘
```

---

## 2. Tier 1: Dart Unit & Channel Mocking

Dart logic must be testable in complete isolation without connecting an Android device or starting an AR session.

### Running Automated Dart Tests
```bash
flutter test
```

### Mocking Platform Channels in Tests
When testing `ARSession` or widgets that communicate with native AR, use `TestDefaultBinaryMessengerBinding` to intercept platform channel calls:

```dart
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:cool_ar/ar/ar_session.dart';
import 'package:cool_ar/ar/models.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('ARSession.placeObject dispatches correct method call', () async {
    final session = ARSession();
    MethodCall? capturedCall;

    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(
      const MethodChannel('cool_ar/ar/session'),
      (MethodCall call) async {
        capturedCall = call;
        return null;
      },
    );

    await session.placeObject(const CubeConfig(color: Color(0xFF4CAF50), size: 0.1));

    expect(capturedCall, isNotNull);
    expect(capturedCall!.method, 'placeObject');
    expect(capturedCall!.arguments['size'], 0.1);
  });
}
```

---

## 3. Tier 2: Native Android Unit Testing

Native subsystems that do not require an active camera sensor must be tested via JUnit on the JVM:
- **`ArEventEmitter`:** Verify thread dispatching (ensuring events called from background threads post to the Android Main Looper).
- **`ArMethodChannelHandler`:** Verify argument validation and error code propagation.
- **Math & Matrix Utilities:** Model-View-Projection matrix calculations, scale normalization, and bounding box math.

---

## 4. Tier 3: ARCore Recording & Playback

ARCore provides a deterministic testing mechanism through the **Recording and Playback API**:
1. A physical walk-through of a room is recorded once onto an `.mp4` dataset containing synchronized video and 6-DoF IMU data using `session.startRecording()`.
2. In test environments or local development, ARCore is configured via `session.setPlaybackDatasetUri()`.
3. ARCore replays the recorded sensor streams, producing repeatable planes, feature points, and hit-test results at exact frame timestamps. This allows regression testing of spatial calculations without moving a physical device.

---

## 5. Tier 4: Physical Device Verification Runbook

Before closing any phase milestone in [docs/ROADMAP.md](ROADMAP.md), the code must pass this 5-point manual protocol on a physical ARCore-supported device:

| Test Case | Scenario | Expected Outcome |
|---|---|---|
| **1. Cold Boot & Permissions** | Fresh install, launch app. | Prompts camera permission. Status transitions from *"Starting AR session"* $\to$ *"Move device to detect surfaces"* without crashing. |
| **2. Background Cycle** | App in active AR tracking $\to$ press Home $\to$ wait 5 seconds $\to$ resume. | Camera feed resumes instantly. Zero `SessionPausedException`, zero black screen. |
| **3. Tracking Loss & Recovery** | Cover camera lens with hand for 3 seconds, then uncover. | State transitions `TRACKING` $\to$ `PAUSED` $\to$ `TRACKING`. Anchored objects remain in their physical positions upon recovery. |
| **4. Anchor Drift Check** | Place an object on the floor $\to$ walk 3 meters away $\to$ turn 180° $\to$ walk back. | Placed object remains locked to the exact physical spot on the floor. |
| **5. Memory & Performance** | Run active AR session continuously for 5 minutes. | Frame rate remains stable (~60 FPS). No native texture leaks or runaway heap allocation. |

---

### Galaxy M31 performance retest

Use the release example for tracking and performance sign-off on the M31. Keep
the same phone, floor, and lighting when comparing build modes.

```bash
cd example
flutter build apk --release --target-platform android-arm64 --split-per-abi
adb install -r build/app/outputs/flutter-apk/app-arm64-v8a-release.apk
```

The reinstall preserves app data, so use a fresh install for the camera
permission check. In Logcat, look for `Cube placed at anchor` and watch for
`VIO frequency low`, skipped frames, and tracking loss. Record the build
mode and which device checks passed in [STATE.md](STATE.md).

---

### Phase 2 object registry retest

On the ARM64 release example, place three cubes at visibly different floor
locations. Move around them and confirm each stays in place. Tap **Remove
Last** and confirm only the most recent cube disappears and the count becomes
two. Tap **Clear All** and confirm the remaining cubes disappear. Place one
more cube to verify that clearing leaves the session usable.

In Logcat, check for the `ArManager` placement, removal, and clear messages.

---

### Phase 3 model retest

Open the release example, tap **Place Chair**, and wait for the 50 cm width
confirmation. Tap a tracked floor. Verify that the camera stays visible and
the chair sits on the floor. Prepare and place another chair with the same
asset, then use **Remove Last** and **Clear All**. Check that a mixed chair
and cube scene can be cleared and used again.

For network verification, prepare a trusted self-contained HTTPS GLB through
the Dart API, then reopen the session and prepare the same URL again with the
device offline. Confirm the returned dimensions and a successful placement.

---

### Phase 3.5 asset intake checks

```sh
npm --prefix tools/asset-validation ci --ignore-scripts
npm --prefix tools/asset-validation test
npm --prefix tools/asset-validation run check:bundled
```

Use the [intake guide](ASSET_VALIDATION.md) to check individual catalog assets
and attach the machine-readable report before publication.

---

### Phase 4 interaction retest

Use the ARM64 release example on a supported phone. On the Galaxy M31, also compare camera responsiveness before placing the chair, while manipulating it, and after clearing the scene.

1. Place a chair and a cube at different floor positions. Tap each object and verify that the outline follows the selection as you walk around it. Tap empty floor to deselect, then select the chair again.
2. Start a one-finger drag on the chair. Move it to another floor position, release, and walk around it. Verify that it stays grounded and anchored at the new position and the object count stays the same.
3. Pinch to resize and twist to rotate. Verify yaw turns around the vertical axis and scale stops at half and twice the original size.
4. Tap **Duplicate**, then tap a different tracked spot. Verify that a new object appears with the same rotation and scale and becomes selected. Tap **Delete Selected** and confirm that the original remains.
5. Interrupt a drag by covering the camera until tracking pauses. Release, uncover, and verify on recovery that the unfinished drag was discarded. Confirm selection and gestures still work.

In Logcat, `ArManager` reports placements, completed transforms, and removals. A completed drag should show `moved=true`. Record the outcome in [STATE.md](STATE.md).

---

## 6. Pre-Commit Verification Gate

Before committing any code or declaring a task complete:
```bash
# Must pass with 0 errors and 0 warnings:
flutter analyze

# Must pass all automated tests:
flutter test

# Must compile the example app with the native plugin:
cd example
flutter build apk --debug
```
