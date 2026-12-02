# Catalog GLB validation

Run the Phase 3.5 validator before publishing a furniture model to the catalog.
It uses the [Khronos glTF Validator](https://github.com/KhronosGroup/glTF-Validator)
for format and buffer checks, then applies PocketRoom's mobile policy. The
[Scene Viewer asset guidance](https://developers.google.com/ar/develop/scene-viewer#file_requirements_for_models)
informed the policy. These limits are PocketRoom's starting budgets and
remain subject to physical device measurements.

## Run the intake check

From the engine repository root with Node.js 24 or newer:

```sh
npm --prefix tools/asset-validation ci --ignore-scripts
node tools/asset-validation/validate.mjs path/to/chair.glb
node tools/asset-validation/validate.mjs --json path/to/chair.glb
```

Exit codes are `0` for pass, `1` for a rejected asset, and `2` for missing or
unreadable inputs or invalid CLI usage. Pass multiple paths in one invocation
to check a batch. JSON reports contain findings and any available metrics.
For catalog intake, require `passed: true` and attach the report with its
SHA-256 digest and policy version to the exact GLB being published.

The backend can call `validateAsset(bytes)` from the validator package
instead of shelling out. The current `ar-engine` branch has no catalog
upload service. The GitHub Actions workflow runs the validator tests and
checks all bundled Android GLBs. Wiring the same gate into the catalog
upload endpoint is a host-app integration step.

## Mobile limits

| Rule | Limit |
|---|---|
| File format | One static scene in a self-contained GLB 2.0 file |
| Transfer size | 12 MiB, matching the Android loader |
| Geometry | Triangle lists, up to 50,000 triangles in the file and 50,000 drawn in the scene |
| Draw calls | Up to 32 mesh primitives drawn per model |
| Materials | Up to 8, including the implicit default, and at most 2 alpha-blended materials |
| Textures | Up to 8 embedded PNG or JPEG images, each up to 2048 by 2048 |
| Combined texture area | Up to 8,388,608 source pixels |
| Extensions | Core glTF materials, plus `KHR_materials_unlit` and `KHR_texture_transform` |
| Animation | Static meshes without animations, skinning, or morph targets |

Repeated node instances count toward scene triangles and draw calls each
time they are drawn. A passing asset is within the intake budget. Real
performance also depends on the phone and how many models are visible at
once.

## Fix rejected exports

- **Triangles or draw calls:** simplify unseen geometry and merge primitives
  that share a material.
- **Textures:** resize large images, remove duplicates, and use JPEG for
  opaque color textures where appropriate.
- **Materials:** consolidate similar materials and keep transparent surfaces
  to a minimum.
- **External resources or extensions:** export a single binary GLB with
  images embedded and remove unsupported features.
