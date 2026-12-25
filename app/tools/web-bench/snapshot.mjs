#!/usr/bin/env node
// Keeps a build of the Web app to compare with: `node snapshot.mjs <name> [dist]`.
// Copies the distribution to build/web-bench/<name> and writes the .br files a release has, reusing
// the compressed copy of every file that did not change.
import { execFileSync } from 'node:child_process';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { promisify } from 'node:util';
import { fileURLToPath } from 'node:url';
import zlib from 'node:zlib';

const app = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const root = path.join(app, 'build/web-bench');
const [name, dist = path.join(app, 'composeApp/build/dist/wasmJs/productionExecutable')] = process.argv.slice(2);
if (!name) throw new Error('usage: node snapshot.mjs <name> [dist]');
const target = path.join(root, name);
const cache = path.join(root, '.br');
fs.mkdirSync(cache, { recursive: true });
fs.rmSync(target, { recursive: true, force: true });
execFileSync('cp', [process.platform === 'darwin' ? '-cR' : '-R', dist, target]);
fs.rmSync(path.join(target, 'pages'), { recursive: true, force: true });
const brotli = promisify(zlib.brotliCompress);
const types = new Set(['.html', '.js', '.mjs', '.wasm', '.json', '.webmanifest', '.svg', '.otf', '.ttf', '.db', '.hzp']);
const files = fs.readdirSync(target, { recursive: true, withFileTypes: true })
  .filter((e) => e.isFile() && types.has(path.extname(e.name))).map((e) => path.join(e.parentPath, e.name));
const used = new Set();
const next = files.values();
await Promise.all(Array.from({ length: 3 }, async () => {
  for (const file of next) {
    const bytes = fs.readFileSync(file);
    if (bytes.length < 1024) continue;
    const kept = path.join(cache, crypto.createHash('sha256').update(bytes).digest('hex'));
    if (!fs.existsSync(kept)) {
      const quality = bytes.length > 12e6 ? 9 : 11;   // as tools/web-precompress.mjs
      fs.writeFileSync(kept, await brotli(bytes, { params: { [zlib.constants.BROTLI_PARAM_QUALITY]: quality, [zlib.constants.BROTLI_PARAM_SIZE_HINT]: bytes.length, [zlib.constants.BROTLI_PARAM_LGWIN]: 24 } }));
    }
    used.add(kept);
    if (fs.statSync(kept).size < bytes.length * 0.95) fs.copyFileSync(kept, file + '.br', fs.constants.COPYFILE_FICLONE);
  }
}));
console.log(`${target}: ${files.length} files`);
