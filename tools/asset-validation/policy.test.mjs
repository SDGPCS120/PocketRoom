import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {test} from 'node:test';
import {crc32, deflateSync} from 'node:zlib';
import {policies, validateAsset} from './policy.mjs';

const chair = await readFile(new URL('../../android/src/main/assets/cool_ar/chair.glb', import.meta.url));
const jsonEnd = 20 + chair.readUInt32LE(12);
const source = JSON.parse(chair.toString('utf8', 20, jsonEnd));
const sourceBin = chair.subarray(jsonEnd + 8);

test('accepts the chair and counts repeated mesh instances', async () => {
  const result = await validateAsset(chair);
  assert.equal(result.passed, true);
  assert.equal(result.metrics.sceneTriangles, 84);
  assert.equal(result.metrics.meshTriangles, 24);
  assert.equal(result.metrics.drawCalls, 7);
  assert.match(result.sha256, /^[a-f0-9]{64}$/);
});

test('rejects oversized files and invalid GLB containers', async () => {
  const oversized = await validateAsset(new Uint8Array(policies.maxBytes + 1));
  assert.equal(oversized.errors[0].code, 'FILE_SIZE');
  const malformed = Buffer.from(chair);
  malformed.writeUInt32LE(12, 8);
  assert.equal((await validateAsset(malformed)).errors[0].code, 'INVALID_GLB');
});

test('rejects structural errors inside a valid GLB container', async () => {
  const model = structuredClone(source);
  model.nodes[0].mesh = 99;
  const result = await validateAsset(glb(model));
  assert.equal(result.passed, false);
  assert.ok(result.errors.some(({code}) => code === 'UNRESOLVED_REFERENCE'));
});

test('rejects excess triangles and draw calls from reused geometry', async () => {
  const model = structuredClone(source);
  const instances = Math.floor(policies.maxTriangles / 12) + 1;
  model.nodes = Array.from({length: instances}, () => ({mesh: 0}));
  model.scenes[0].nodes = model.nodes.map((_, index) => index);
  const result = await validateAsset(glb(model));
  assert.equal(result.passed, false);
  assert.equal(result.metrics.sceneTriangles, instances * 12);
  for (const expected of ['SCENE_TRIANGLES', 'DRAW_CALLS']) {
    assert.ok(result.errors.some(({code}) => code === expected));
  }
});

test('counts implicit materials and rejects excess blended materials', async () => {
  const model = structuredClone(source);
  model.materials = Array.from({length: policies.maxMaterials}, (_, index) =>
    index < 3 ? {alphaMode: 'BLEND'} : {});
  delete model.meshes[0].primitives[0].material;
  const result = await validateAsset(glb(model));
  assert.equal(result.metrics.materials, policies.maxMaterials + 1);
  assert.equal(result.metrics.blendedMaterials, 3);
  for (const expected of ['MATERIAL_COUNT', 'BLENDED_MATERIALS']) {
    assert.ok(result.errors.some(({code}) => code === expected));
  }
});

test('measures embedded PNG dimensions and enforces the texture edge limit', async () => {
  for (const width of [policies.maxTextureEdge, policies.maxTextureEdge + 1]) {
    const model = structuredClone(source);
    const png = pngRow(width);
    model.bufferViews.push({buffer: 0, byteOffset: sourceBin.length, byteLength: png.length});
    model.images = [{bufferView: model.bufferViews.length - 1, mimeType: 'image/png'}];
    const bin = Buffer.concat([sourceBin, png]);
    model.buffers[0].byteLength = bin.length;
    const result = await validateAsset(glb(model, bin));
    assert.equal(result.metrics.texturePixels, width);
    assert.equal(result.passed, width <= policies.maxTextureEdge);
    if (!result.passed) assert.ok(result.errors.some(({code}) => code === 'IMAGE_DIMENSIONS'));
  }
});

function glb(model, bin = sourceBin) {
  const json = Buffer.from(JSON.stringify(model));
  const padded = Buffer.concat([json, Buffer.alloc((4 - json.length % 4) % 4, 0x20)]);
  const paddedBin = Buffer.concat([bin, Buffer.alloc((4 - bin.length % 4) % 4)]);
  const header = Buffer.alloc(20);
  header.write('glTF');
  header.writeUInt32LE(2, 4);
  header.writeUInt32LE(28 + padded.length + paddedBin.length, 8);
  header.writeUInt32LE(padded.length, 12);
  header.write('JSON', 16);
  const binHeader = Buffer.alloc(8);
  binHeader.writeUInt32LE(paddedBin.length, 0);
  binHeader.writeUInt32LE(0x004e4942, 4);
  return Buffer.concat([header, padded, binHeader, paddedBin]);
}

function pngRow(width) {
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0);
  header.writeUInt32BE(1, 4);
  header[8] = 8;
  header[9] = 2;
  return Buffer.concat([
    Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]),
    pngChunk('IHDR', header),
    pngChunk('IDAT', deflateSync(Buffer.alloc(1 + width * 3))),
    pngChunk('IEND', Buffer.alloc(0)),
  ]);
}

function pngChunk(type, data) {
  const content = Buffer.concat([Buffer.from(type), data]);
  const length = Buffer.alloc(4);
  const crc = Buffer.alloc(4);
  length.writeUInt32BE(data.length);
  crc.writeUInt32BE(crc32(content));
  return Buffer.concat([length, content, crc]);
}
