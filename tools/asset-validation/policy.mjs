import {createHash} from 'node:crypto';
import validator from 'gltf-validator';

export const policies = Object.freeze({
  maxBytes: 12 * 1024 * 1024,
  maxTriangles: 50_000,
  maxDrawCalls: 32,
  maxMaterials: 8,
  maxBlendedMaterials: 2,
  maxImages: 8,
  maxTextureEdge: 2048,
  maxTexturePixels: 8 * 1024 * 1024,
});

const policyVersion = 1;
const supportedExtensions = new Set(['KHR_materials_unlit', 'KHR_texture_transform']);
const imageTypes = new Set(['image/png', 'image/jpeg']);

export async function validateAsset(bytes) {
  const errors = [];
  const warnings = [];
  const metrics = {bytes: bytes.byteLength};
  const fail = (code, message, pointer) => errors.push({code, message, pointer});
  const summary = {policyVersion, limits: policies, metrics, errors, warnings};
  const result = () => ({...summary, passed: errors.length === 0});

  function limit(value, maximum, code, name, pointer) {
    if (value > maximum) fail(code, `${name} is ${value}; the limit is ${maximum}.`, pointer);
  }

  limit(bytes.byteLength, policies.maxBytes, 'FILE_SIZE', 'File size in bytes');
  if (errors.length) return result();

  let model;
  try {
    model = readGlbJson(Buffer.from(bytes.buffer, bytes.byteOffset, bytes.byteLength));
  } catch (error) {
    fail('INVALID_GLB', error.message);
    return result();
  }

  // No file or network lookup is provided to the spec validator.
  let report;
  try {
    report = await validator.validateBytes(bytes, {format: 'glb', maxIssues: 50, writeTimestamp: false});
  } catch {
    fail('INVALID_GLTF', 'The asset could not be validated as a glTF 2.0 binary.');
    return result();
  }
  for (const {code, message, pointer, severity} of report.issues.messages) {
    if (severity === 0) fail(code, message, pointer);
    if (severity === 1) warnings.push({code, message, pointer});
  }
  if (report.issues.truncated) fail('VALIDATION_INCOMPLETE', 'Fix the reported glTF issues and validate again.');
  if (report.issues.numErrors || errors.length) return result();

  const {buffers = [], images = [], nodes = [], scenes = [], materials = [], meshes = [], accessors = []} = model;
  if (buffers.length !== 1 || buffers[0].uri !== undefined) {
    fail('EXTERNAL_RESOURCES', 'Use one embedded binary buffer without a URI.', '/buffers');
  }
  if (scenes.length !== 1) fail('SCENE_COUNT', 'Export exactly one scene.', '/scenes');
  if (model.animations?.length || model.skins?.length || report.info?.hasMorphTargets) {
    fail('STATIC_FURNITURE', 'Export static geometry without animations, skinning, or morph targets.');
  }
  for (const extension of model.extensionsUsed ?? []) {
    if (!supportedExtensions.has(extension)) {
      fail('UNSUPPORTED_EXTENSION', `Remove extension ${extension} for the mobile catalog.`, '/extensionsUsed');
    }
  }

  let usesDefaultMaterial = false;
  const geometry = meshes.map(({primitives}, mesh) => {
    let triangles = 0;
    for (const [index, primitive] of primitives.entries()) {
      const pointer = `/meshes/${mesh}/primitives/${index}`;
      if ((primitive.mode ?? 4) !== 4) {
        fail('TRIANGLES_ONLY', 'Export mesh primitives as triangle lists.', pointer);
        continue;
      }
      triangles += accessors[primitive.indices ?? primitive.attributes.POSITION].count / 3;
      usesDefaultMaterial ||= primitive.material === undefined;
    }
    return {triangles, drawCalls: primitives.length};
  });

  const scene = scenes[model.scene ?? 0];
  const pending = [...(scene?.nodes ?? [])];
  const visited = new Set();
  metrics.sceneTriangles = 0;
  metrics.meshTriangles = geometry.reduce((sum, mesh) => sum + mesh.triangles, 0);
  metrics.drawCalls = 0;
  while (pending.length) {
    const index = pending.pop();
    if (visited.has(index)) continue;
    visited.add(index);
    const {mesh, children} = nodes[index];
    if (mesh !== undefined) {
      metrics.sceneTriangles += geometry[mesh].triangles;
      metrics.drawCalls += geometry[mesh].drawCalls;
    }
    for (const child of children ?? []) pending.push(child);
  }
  if (!metrics.sceneTriangles) fail('EMPTY_SCENE', 'The scene needs renderable triangle geometry.', '/scenes');
  limit(metrics.sceneTriangles, policies.maxTriangles, 'SCENE_TRIANGLES', 'Triangles drawn per model', '/scenes');
  limit(metrics.meshTriangles, policies.maxTriangles, 'MESH_TRIANGLES', 'Triangles in the file', '/meshes');
  limit(metrics.drawCalls, policies.maxDrawCalls, 'DRAW_CALLS', 'Mesh primitives drawn per model', '/scenes');

  metrics.materials = materials.length + Number(usesDefaultMaterial);
  metrics.blendedMaterials = materials.filter(({alphaMode}) => alphaMode === 'BLEND').length;
  limit(metrics.materials, policies.maxMaterials, 'MATERIAL_COUNT', 'Materials', '/materials');
  limit(metrics.blendedMaterials, policies.maxBlendedMaterials, 'BLENDED_MATERIALS', 'Alpha-blended materials', '/materials');

  const resources = new Map((report.info?.resources ?? []).map(resource => [resource.pointer, resource]));
  metrics.images = images.length;
  metrics.texturePixels = 0;
  limit(metrics.images, policies.maxImages, 'IMAGE_COUNT', 'Texture images', '/images');
  for (const [index, image] of images.entries()) {
    const pointer = `/images/${index}`;
    const resource = resources.get(pointer);
    if (image.uri !== undefined || image.bufferView === undefined || !imageTypes.has(image.mimeType)) {
      fail('IMAGE_FORMAT', 'Embed PNG or JPEG texture images as binary buffer views.', pointer);
      continue;
    }
    const dimensions = resource?.image;
    if (!dimensions?.width || !dimensions?.height || resource.mimeType !== image.mimeType) {
      fail('IMAGE_METADATA', 'Could not verify image type and dimensions.', pointer);
      continue;
    }
    const {width, height} = dimensions;
    metrics.texturePixels += width * height;
    if (Math.max(width, height) > policies.maxTextureEdge) {
      fail('IMAGE_DIMENSIONS', `Texture is ${width} x ${height}; each side must be at most ${policies.maxTextureEdge} pixels.`, pointer);
    }
  }
  limit(metrics.texturePixels, policies.maxTexturePixels, 'TEXTURE_PIXELS', 'Combined source texture pixels', '/images');

  summary.sha256 = createHash('sha256').update(bytes).digest('hex');
  return result();
}

function readGlbJson(bytes) {
  if (bytes.length < 20 || bytes.toString('ascii', 0, 4) !== 'glTF' ||
      bytes.readUInt32LE(4) !== 2 || bytes.readUInt32LE(8) !== bytes.length) {
    throw new Error('Expected a complete GLB 2.0 file.');
  }
  const size = bytes.readUInt32LE(12);
  if (bytes.readUInt32LE(16) !== 0x4e4f534a || size % 4 !== 0 || 20 + size > bytes.length) {
    throw new Error('Invalid GLB JSON chunk.');
  }
  const text = new TextDecoder('utf-8', {fatal: true}).decode(bytes.subarray(20, 20 + size));
  return JSON.parse(text);
}
