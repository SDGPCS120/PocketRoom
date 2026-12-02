import {open, readdir} from 'node:fs/promises';
import {relative, resolve} from 'node:path';
import {fileURLToPath} from 'node:url';
import {policies, validateAsset} from './policy.mjs';

const args = process.argv.slice(2);
const json = args.includes('--json');
const bundled = args.includes('--bundled');
const paths = args.filter(arg => !arg.startsWith('--'));

if (args.some(arg => arg.startsWith('--') && !['--json', '--bundled'].includes(arg)) ||
    (bundled && paths.length) || (!bundled && !paths.length)) {
  console.error('Usage: node validate.mjs [--json] <file.glb> ... | --bundled');
  process.exitCode = 2;
} else {
  if (bundled) {
    const directory = fileURLToPath(new URL('../../android/src/main/assets/', import.meta.url));
    for (const dirent of await readdir(directory, {withFileTypes: true, recursive: true})) {
      if (dirent.isFile() && /\.glb$/i.test(dirent.name)) {
        paths.push(relative(process.cwd(), resolve(dirent.parentPath, dirent.name)));
      }
    }
    paths.sort();
  }

  if (!paths.length) {
    console.error('No bundled GLB files found.');
    process.exitCode = 2;
  } else {
    const results = [];
    for (const path of paths) {
      results.push({path, ...await inspect(path)});
    }
    if (json) {
      console.log(JSON.stringify(results, null, 2));
    } else {
      for (const item of results) {
        console.log(`${item.passed ? 'PASS' : 'FAIL'} ${item.path}`);
        if (item.metrics?.sceneTriangles !== undefined) {
          const {sceneTriangles, drawCalls, materials, images} = item.metrics;
          console.log(`  ${sceneTriangles} triangles, ${drawCalls} draw calls, ${materials} materials, ${images} images`);
        }
        for (const issue of [...item.errors, ...item.warnings]) {
          console.log(`  ${issue.code}${issue.pointer ? ` ${issue.pointer}` : ''} ${issue.message}`);
        }
      }
    }
    process.exitCode = results.some(item => item.errors.some(error => error.code === 'FILE_IO')) ? 2
      : results.every(item => item.passed) ? 0 : 1;
  }
}

async function inspect(path) {
  try {
    const handle = await open(path, 'r');
    try {
      const stat = await handle.stat();
      if (!stat.isFile()) throw new Error('Expected a file.');
      if (stat.size > policies.maxBytes) {
        return {
          passed: false, metrics: {bytes: stat.size}, warnings: [],
          errors: [{code: 'FILE_SIZE', message: `File exceeds ${policies.maxBytes} bytes.`}],
        };
      }
      const buffer = Buffer.alloc(stat.size + 1);
      let offset = 0;
      while (offset < buffer.length) {
        const {bytesRead} = await handle.read(buffer, offset, buffer.length - offset, offset);
        if (!bytesRead) break;
        offset += bytesRead;
      }
      if (offset !== stat.size) throw new Error('The file changed while it was being read.');
      return await validateAsset(buffer.subarray(0, offset));
    } finally {
      await handle.close();
    }
  } catch (error) {
    return {
      passed: false, warnings: [],
      errors: [{code: 'FILE_IO', message: error.message}],
    };
  }
}
