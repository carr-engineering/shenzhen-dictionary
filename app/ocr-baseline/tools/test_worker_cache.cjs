// Run with `node --test tools/test_worker_cache.cjs` from ocr-baseline.
// Exercise the production model-cache code without loading either inference runtime.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const { createContext, runInContext } = require('node:vm');
const { webcrypto, createHash } = require('node:crypto');

test('OCR2 survives offline reopen, handwriting load and a model update', async () => {
  const entries = new Map();
  const key = (request) => typeof request === 'string' ? request : request.url;
  const cache = {
    match: async (request) => entries.get(key(request))?.clone(),
    put: async (request, response) => entries.set(key(request), response.clone()),
    delete: async (request) => entries.delete(key(request)),
    keys: async () => [...entries.keys()].map((url) => ({ url })),
  };
  const assets = { 'ocr2/rec.onnx': 'recogniser v1', 'ink/model.tflite': 'handwriting' };
  const manifest = () => ({ version: 'test', sets: { ocr2: ['ocr2/rec.onnx'], ink: ['ink/model.tflite'] },
    files: Object.fromEntries(Object.entries(assets).map(([path, text]) => [path, {
      size: Buffer.byteLength(text), sha256: createHash('sha256').update(text).digest('hex'),
    }])) });
  let online = true, requests = 0;
  const context = createContext({ URL, Response, TextDecoder, crypto: webcrypto,
    self: { location: { href: 'https://szdict.test/recognition-worker.js' }, caches: true, crypto: webcrypto },
    caches: { open: async () => cache },
    fetch: async (url) => {
      requests++;
      if (!online) throw Error('offline');
      const path = new URL(url).pathname.slice('/models/'.length);
      return new Response(path === 'manifest.json' ? JSON.stringify(manifest()) : assets[path]);
    },
  });
  runInContext(readFileSync(resolve(__dirname, '../../composeApp/src/wasmJsMain/resources/recognition-worker.js'), 'utf8'), context);
  const obtain = (kind) => runInContext(`obtain('${kind}', false, null)`, context);
  const initial = await obtain('ocr2');
  assert.equal(initial.stored, false);
  online = false;
  const downloaded = requests;
  assert.equal((await obtain('ocr2')).stored, true);
  assert.equal(requests, downloaded, 'offline reopen must use only cached files');
  online = true;
  await obtain('ink');
  online = false;
  assert.equal((await obtain('ocr2')).stored, true, 'loading ink must retain OCR2');
  online = true;
  assets['ocr2/rec.onnx'] = 'recogniser v2';
  const updated = runInContext("subsetOf", context)(manifest(), 'ocr2');
  await runInContext('download', context)(cache, updated, null);
  await runInContext('storeSubset', context)(cache, 'ocr2', updated);
  online = false;
  assert.equal(new TextDecoder().decode((await obtain('ocr2')).files['ocr2/rec.onnx']), 'recogniser v2');
  assert.equal((await obtain('ink')).stored, true, 'updating OCR2 must retain ink');
  const oldHash = initial.subset.files['ocr2/rec.onnx'].sha256;
  assert.ok(![...entries.keys()].some((url) => url.endsWith(oldHash)), 'retired model bytes must be evicted');
});
