# Developer & AI Session Handoff Log

> **How to Use This File:**  
> When starting a development session with an AI agent, instruct the agent:  
> *"Read `docs/HANDOFF.md` and `docs/STATE.md` before starting."*  
> At the end of your session, have your agent update this file with what was finished, what is currently in-flight, and any notes for the other developer.

---

## Active Workstreams & Ownership

| Developer | Current Branch | Active Focus | Owned Files / Subsystems |
|---|---|---|---|
| **Dev 1** | `ar-engine` | Phase 2: Anchor & Object Registry | `ArManager.kt`, `AnchorManager.kt` |
| **Dev 2** | `(Branch Name)` | `(Focus Area)` | `(Subsystems / Files)` |

---

## Latest Session Handoff Notes

### Phase 6 closed on the engine side (2026-12-23)

- Decision: do not connect the AR engine to the shopping app yet. `FurnitureMapper`, `ProductAdapter`, "View in Room", and "View Cart in Room" are the final integration step. The `Dev` worktree needs no AR changes until then.
- Still open: live HTTPS catalog check (backend deploy blocked by disabled billing on `pocketroom-mobile`), Phase 4 tracking-loss cancellation, Phase 5 fresh-session restore, and the Phase 3 performance retest on the Galaxy M31.
- Docs updated: ROADMAP, STATE, README, PRD, and the human guide.

### Firestore model measurements (2026-12-03)

- In the live `pocketroom-mobile` database, `Models/yl0vANCYhH3VuvCEl8ps` contains the verified Drive file URL and the GLB's measured `W`, `H`, and `L` in meters.
- The standalone demo displays those measurements when configured to use the authenticated backend's `GET /ar-models` endpoint. The Node seed script and HTTP route were verified against the Firestore emulator. The live HTTPS backend URL is pending.
- The `Dev` worktree now has a standalone catalog entry point (`npm run start:catalog`) and a Cloud Run source deployment recipe in `backend/README.md`. A production-mode smoke test against the Firestore emulator returned the chair and verified that shopping API routes are absent. Deploy with a Firestore read-only service identity before building the live catalog APK.
- Google Cloud CLI authentication confirmed access to `pocketroom-mobile`. The `pocketroom-ar-catalog-dev` service account has the Firestore Viewer role. Cloud Run deployment in `us-central1` is pending because billing is disabled on the project.
- The Galaxy M31 profile build could list catalog models over USB but showed repeated tracking loss and horizontal-plane misses. The signed release using the Drive catalog reached tracking and placed a model on the same device. Use an ARM64 release for placement sign-off and repeat the check with the live HTTPS catalog when available.

### Shared Drive folder model links (2026-12-03)

- The standalone demo can resolve direct GLB children of a link-shared Drive folder through Drive's public embedded listing. A single GLB prepares automatically and several GLBs show a picker. The resolved file link goes through the existing loader and is retained in saved layouts.
- The existing catalog fields also accept a Drive folder link. The shopping app has no AR integration.
- **Catalog Models** defaults to the shared Drive `Models` folder and refreshes on each open. `POCKETROOM_DRIVE_MODELS_URL` changes the default folder. An explicit `POCKETROOM_AR_CATALOG_URL` selects the Firestore-backed catalog.

### Phase 6 standalone catalog (2026-12-03)

- The standalone AR example reads model metadata from the Firestore-backed `GET /products/ar-models` endpoint. See the [catalog contract](ARCHITECTURE.md#phase-6-model-catalog-contract).
- The backend read 52 models across two pages from a local Firestore emulator. The demo widget test verified pagination and passing the selected URL and width to Android. Live verification requires an authenticated backend for `pocketroom-mobile`, an HTTPS catalog URL, and a downloadable GLB in a product record.
- Galaxy M31 USB testing confirmed a catalog response and the cached GLB's digest. The profile APK was installed over the existing example. Neither the debug nor profile run recorded a placement while ARCore tracking was paused.
- A later M31 comparison installed a signed camera-paced release. Logcat confirmed stable tracking during the captured placement sequence, one model placement and four cube placements. The release used local demo controls. Retest catalog placement with a deployed HTTPS endpoint.

### Temporary Drive model storage (2026-12-03)

- Android recognizes link-shared Drive files and follows download redirects limited to Google Drive hosts. Other HTTPS model sources continue to use direct links. Downloads must pass the existing 12 MiB and self-contained GLB checks.
- The AR demo can load a link from the **Room layout** menu. The seller forms in the `Dev` worktree store the Drive URL in the existing Firestore `modelURL` field. The backend environment specifies `FIREBASE_PROJECT_ID=pocketroom-mobile`.

### Phase 5 scene implementation (2026-12-03)

- See the [scene channel contract](ARCHITECTURE.md#phase-5-scene-contract) for JSON export, local save and restore, reset, and snapshot-based undo and redo.
- The room graph supports nested group transforms in JSON. The demo exposes the layout operations in its **Room layout** menu. Restoring after restarting the app requires a tracked floor tap to place the layout.
- The app-private slot stores the layout file. Undo history lives in the active session.
- Analysis, eight Flutter tests, three Android tests, and both APK builds passed. The first M31 layout run found a crash after saving. The Android `saveScene` handler now writes the file and replies with null through the platform channel.
- Logcat on the corrected M31 build confirmed save, reset, undo, redo, and in-session restore. Use the [device runbook](TESTING.md#phase-5-layout-retest) for the remaining fresh-session restore check.

### Phase 4 floor ring (2026-12-03)

- The Android overlay draws a floor ring projected from the selected object's anchor, yaw, and scale. The ring and bounding outline follow gesture previews and hide when tracking is lost.
- Flutter analysis and seven tests passed. Built both APKs, verified the ARM64 release signature, and installed the release on the Galaxy M31.
- Verified the chair outline and ring in a device screenshot. Logcat confirmed chair movement, rotation, scaling, a separate duplicate with matching yaw and scale, and object deletion. The [tracking-loss cancellation check](TESTING.md#phase-4-interaction-retest) is open.

### Phase 4 implementation (2026-12-02)

- Android owns picking, the bounding outline, and all gesture previews. A completed drag replaces the anchor and preserves the object's ID. Pinch and twist apply on the same gesture. See the [interaction contract](ARCHITECTURE.md#phase-4-interaction-contract).
- **Duplicate** prepares a copy with the selected object's yaw and scale. A valid floor tap places it with its own ID and anchor. **Delete Selected** removes the object identified by the native selection event.
- Flutter analysis and seven tests passed. Both Android APKs built, and the signed ARM64 release was tested on the Galaxy M31. Logcat confirmed cube drag, rotation, and pinch scaling.
- Run the [Phase 4 device checks](TESTING.md#phase-4-interaction-retest) for gesture, visual, and tracking-loss sign-off.

### Phase 3.5 implementation (2026-12-02)

- Added the catalog GLB intake tool and a GitHub Actions check for bundled assets. The report describes the policy version, exact asset digest, measured budgets, and validation findings.
- The six validator tests and bundled chair check passed locally.
- The host backend should call the shared validator before publishing a catalog GLB. See the [intake guide](ASSET_VALIDATION.md) for the command, limits, and integration contract.

### Phase 3 implementation (2026-12-02)

- Added `prepareModel`, a bounded GLB cache, Filament model rendering, and a bundled chair prepared at 0.5 m wide. See the [Phase 3 model contract](ARCHITECTURE.md#phase-3-model-contract).
- Flutter analysis and six tests passed. Built the debug and ARM64 release examples, verified the release signature, and installed it on the Galaxy M31.
- The chair appeared and was cleared on the M31. The tester reported lag once it was placed.
- The model overlay now uses one quarter of the pixels and submits at roughly 30 FPS during steady drawing. Retest the M31 by comparing movement before placement, with one chair present, and after clearing. The HTTPS download and cache checks remain open.

### Phase 2 implementation (2026-12-02)

- Android owns cube UUIDs and anchors. See the [channel contract](ARCHITECTURE.md#phase-2-channel-contract) for the placement, removal, and clear events. The example shows confirmed placements and exposes Remove Last and Clear All.
- Flutter analysis, four package tests, two example widget tests, and both Android builds passed. Installed the signed ARM64 release APK and confirmed ARCore startup on the Galaxy M31.
- M31 Logcat confirmed multiple placements, individual removals down to zero, clearing up to 17 cubes at once, and successful placement after clearing. Confirm visual anchor stability while moving around multiple cubes. Phase 1.5 device sign-off remains open.

### Date: 2026-12-02

- Captured the M31 debug Logcat baseline and installed the ARM64 release example. ARCore startup was confirmed on the device.
- The release scan produced seven anchored cube placements, with no low VIO frequency or skipped-frame messages in the captured window. There was one tracking loss event. Surface placement is verified on the M31 in release mode.
- **Next:** On the same release build, check background and resume, deliberate tracking loss and recovery, anchor drift, and five-minute stability. Verify the camera permission prompt with a fresh install before Phase 1.5 sign-off. See [STATE.md](STATE.md#immediate-phase-15-plugin-restructuring) for the checklist.

### Date: 2026-11-23

- **Branch:** `ar-engine`.
- **Status:** Phase 1.5 implementation is complete. `cool_ar` is a reusable Android Flutter plugin. The demo runs from `example/`, and the exported Dart API is `package:cool_ar/cool_ar.dart`.
- **Contract:** The existing view type, channel names, methods, and event payloads are unchanged. The plugin now owns Android registration and lifecycle wiring. The example uses an ordinary `FlutterActivity`.
- **Verification:** Flutter 3.41.2 analysis passed with no issues, all four tests passed, and the example debug APK built and passed signature verification.
- **Next:** Run the [physical device checks](TESTING.md) on a supported Android phone, then sign off Phase 1.5 in [STATE.md](STATE.md) and proceed to the Phase 2 object registry.

### Galaxy M31 follow-up

- Stabilized the example's Place Cube control after reported tracking flicker. The native tracking and hit-test implementation is unchanged.
- Example analysis, the tracking pause/recovery widget test, and the example debug APK build passed. Retest on the Galaxy M31 to check whether tracking and placement hold in a well-lit room.

### Date: 2026-11-22
- **Author / Agent:** Lead Architect Agent
- **Branch:** `ar-engine` (commit `6f26ae4`)
- **Status Summary:**
  - Groundwork, governance, and documentation complete.
  - Initial Phase 1 Flutter-to-ARCore bridge verified and pushed to `origin/ar-engine`.
  - Master documents in place: [README.md](../README.md), [docs/PRD.md](PRD.md), [docs/ROADMAP.md](ROADMAP.md), [docs/ARCHITECTURE.md](ARCHITECTURE.md), [docs/STATE.md](STATE.md), [docs/TESTING.md](TESTING.md).
- **Next Immediate Tasks:**
  1. (Optional/Recommended) Restructure repository into standard Flutter Plugin layout (`example/` harness) per ADR-003.
  2. Implement Phase 2: Object placement registry, native UUID generation, independent anchors.
- **Contract / Architectural Notes for Other Developer:**
  - MethodChannel: `cool_ar/ar/session`
  - EventChannel: `cool_ar/ar/events`
  - Zero ARCore/ARKit types may be imported in `lib/`. Keep Dart platform-agnostic.
- **Blockers / Open Questions:** None.

---

## Previous Handoff Archive

*(Older handoff entries can be kept below for historical context or pruned when merged into main).*
