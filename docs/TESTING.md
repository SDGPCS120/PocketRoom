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

1. Place a chair and a cube at different floor positions. Tap each object and verify that the outline surrounds it and the ring sits on the floor as you walk around it. Tap empty floor to deselect, then select the chair again.
2. Start a one-finger drag on the chair. Move it to another floor position, release, and walk around it. Verify that the ring follows the drag and that the chair stays grounded and anchored at the new position. The object count should stay the same.
3. Pinch to resize and twist to rotate. Verify yaw turns around the vertical axis, scale stops at half and twice the original size, and the ring follows the footprint.
4. Tap **Duplicate**, then tap a different tracked spot. Verify that a new object appears with the same rotation and scale and becomes selected. Tap **Delete Selected** and confirm that the original remains.
5. Interrupt a drag by covering the camera until tracking pauses. Release, uncover, and verify on recovery that the unfinished drag was discarded. Confirm selection and gestures still work.

In Logcat, `ArManager` reports placements, completed transforms, and removals. A completed drag should show `moved=true`. Record the outcome in [STATE.md](STATE.md).

---

### Phase 5 layout retest

1. From a fresh AR session, place a chair and a cube. Drag, rotate, and resize the chair. Use **Room layout → Undo** and **Redo** to check that the committed transform changes as one edit.
2. Duplicate or delete the selected chair. Undo and redo the edit, checking that IDs and positions stay consistent. Undo again, make a new placement, and confirm Redo becomes disabled.
3. Choose **Save Layout**, then **Reset Layout**. Undo the reset, then **Restore Layout** after making an edit. Verify the restored count, model, positions, yaw, and scale.
4. Force-stop and reopen the app while preserving its data. Choose **Restore Layout**, scan a floor, then tap to establish the layout origin. Verify that objects keep their positions and orientations relative to one another.
5. Through the Dart API, restore a version 1 scene with a nested rotated and scaled group. Check the visible transform. Then attempt a scene with an invalid group cycle or an unavailable model and verify the existing layout stays intact.

For local scene graph and history tests, run `gradlew.bat :cool_ar:testDebugUnitTest` from `example/android` on Windows. In device Logcat, `SceneManager` logs successful saves, scene replacements, and history direction (`-1` for undo and `1` for redo). After saving, confirm that the **Layout saved** message appears and the app stays open.

---

### Google Drive model retest

Upload an approved self-contained GLB up to 12 MiB to a shared Drive folder, then enable link-view access and downloads. Open **Room layout → Load Model from Link** and paste the folder link. One GLB directly inside the folder should prepare automatically. With several GLBs, choose a file from the picker. The scan ignores child folders and `.gltf` source files. Tap a tracked floor after the model is ready. Save the layout and restore it in a fresh session to check the resolved file link. Repeat with an individual file link to check direct loading.

---

### Phase 6 catalog models

With a default demo build, open **Room layout → Catalog Models** and verify that each GLB placed directly in the shared `Models` folder appears. Choose an entry and tap the floor after it is ready. After uploading another GLB, close and reopen the picker to refresh the list. For a different folder, build with `--dart-define=POCKETROOM_DRIVE_MODELS_URL=https://drive.google.com/drive/folders/FOLDER_ID`.

To test model records in Firestore, configure the backend with an identity authorized to read `pocketroom-mobile`. Check that `GET /ar-models` returns `modelUrl`, `targetWidthMeters`, and numeric width, height, and length from the `Models` collection. Build the demo with `--dart-define=POCKETROOM_AR_CATALOG_URL=https://YOUR_API_HOST/ar-models`. Verify the three measurements appear in **Catalog Models**, select the chair, and tap the floor. Its placement width should match `W` in Firestore.

To test the Firestore-backed product catalog instead:

1. In `pocketroom-mobile`, add a self-contained GLB file link to a product's `modelURL`. Set `modelWidthMeters` to the model's desired placement width in meters. The catalog also accepts the older `dimensions.width` field in centimeters.
2. Serve the PocketRoom backend over HTTPS with an identity authorized to read the Firebase project. Confirm that `GET /products/ar-models` includes the product's `id`, `name`, `modelUrl`, and `targetWidthMeters`.
3. Build the standalone demo with the catalog endpoint.

   ```sh
   cd example
   flutter build apk --release --target-platform android-arm64 --split-per-abi \
     --dart-define=POCKETROOM_AR_CATALOG_URL=https://YOUR_API_HOST/products/ar-models
   ```

4. Open **Room layout → Catalog Models**, select the product, and tap the floor once it is ready. Verify the model and width. Try **Load More** with a catalog that spans multiple pages.
5. Try a product with an unavailable Drive file and verify that the demo shows an error. Existing placed objects should remain available.

A USB test can use a loopback backend pointed at the Firestore emulator. Run `adb reverse tcp:18787 tcp:18787` and build with `--profile --dart-define=POCKETROOM_AR_CATALOG_URL=http://127.0.0.1:18787/products/ar-models`. Choose a build number that can upgrade the installed example. Debug and profile builds permit loopback HTTP for the catalog. The release catalog and model URLs require HTTPS.

For a placement failure, inspect `ArManager` in Logcat. `ARCore tracking: PAUSED` includes ARCore's current reason. `Placement tap missed a tracked horizontal plane` means camera tracking was active when the tap was processed. Watch for `VIO frequency low` during the scan and note whether the run used a debug, profile, or release APK.

On the Galaxy M31, use the ARM64 release for placement sign-off. When a USB profile run lists the catalog but repeatedly loses tracking, compare against the release with the same GLB from Drive on a well-lit floor with visible detail. A successful `Placed model` log confirms a native anchor. The Firestore catalog can be tested in the release after an HTTPS backend is available.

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
