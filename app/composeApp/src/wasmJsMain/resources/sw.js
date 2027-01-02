// The service worker of the Web build (ARCH-145, PROD-070).
//
// Offline set: the app shell — start page, code, WebAssembly (the app, Skia, SQLite), worker
// scripts, the privacy page, the manifest and icons — is kept whole in a cache named after the
// build, so the app starts and every route opens without the network. The datasets are not here:
// the store worker keeps them (and the decomposition pack) in OPFS. The recognition models are
// kept by the recognition worker.
//
// Everything else is fetched when the app asks for it and kept as it passes through, without
// being promised offline (ARCH-143): recorded audio, OpenCC dictionaries, font files. The stroke
// graphics a Characters section has drawn go to their own cache, which no update clears — with
// the decomposition pack in OPFS they are the "once first used" members of the offline set.
//
// Update: a new build installs beside the running one and waits; the start page activates it on
// the next load, before the app starts (index.html). The previous build's shell is kept through
// that hand-over: a page that began on it (its start page and code came from the old worker, and
// the app can start before the reload that follows activation) still asks for that build's
// content-hashed WebAssembly, which the server no longer has. It is deleted once a page starts on
// this build.
//
// Static pages (GLB-113): szdict.com answers navigations with indexable HTML pages, which store the
// dataset ahead of the app. The app opens when the visitor asks for it, with `?app` (the pages' "web app"
// buttons, the installed app's start URL). A visitor who has opened it here once (USED_KEY) stays in it: a
// navigation to an app route gets the app shell when the route's dataset is stored (the store
// worker's pointer file in OPFS names it), or offline. Before that it goes to the network, which serves
// the static page (or the shell for the routes without a page, /settings and /voice). Routes outside
// the route table (/credits) are always the network's. Where this worker is missing (its install was cut
// off, or the browser removed it) the page itself opens the app (HEAD_SCRIPT in site/generate.py).
//
// The distribution task replaces the next line with this build's version and shell file list.
// Left as it is (the development server), the worker caches nothing and only passes requests on.
const BUILD = null;

const SHELL_PREFIX = 'szdict-shell-';
const SHELL_CACHE = BUILD ? SHELL_PREFIX + BUILD.version : null;
const KEEP_CACHE = 'szdict-keep-v1';
const LAZY_CACHE = 'szdict-lazy-v1';
const FONT_HOSTS = ['cdn.jsdelivr.net'];
// Small files the app reads while it starts — before a first install controls the page — kept
// here so the first offline start finds which clips are recorded. The font index is in the shell.
const START_FILES = ['data/packs/audio/catalog.json'];
const scope = new URL(self.registration.scope);
// The routes of the route table (GLB-110), relative to the scope.
const APP_ROUTE = /^(|zh|yue|(zh|yue)\/(search|word\/[^/]+|hsk(\/[^/]+)?|radicals(\/[^/]+)?|history)|(zh|yue)-(hans|hant)\/word\/[^/]+(\/[^/]+)?|en\/word\/[^/]+|(zh|yue)\/grammar\/[^/]+|reading|ocr|voice|settings|privacy)\/?$/;

const POINTER_FILE = 'szdict-datasets.json';
/** In KEEP_CACHE once this browser has opened the app; the start page (index.html) writes it too. */
const USED_KEY = new URL('app-used', scope).href;

const markUsed = async () => (await caches.open(KEEP_CACHE)).put(USED_KEY, new Response('1'));
const hasUsedApp = async () => !!(await (await caches.open(KEEP_CACHE)).match(USED_KEY));

/** The dataset files the store worker has installed (sqlite-worker.js), or none when OPFS cannot say. */
async function storedDatasets() {
  try {
    const root = await navigator.storage.getDirectory();
    const file = await (await root.getFileHandle(POINTER_FILE)).getFile();
    const pointers = JSON.parse(await file.text());
    return new Set(Object.keys(pointers || {}).filter((name) => pointers[name]));
  } catch (e) {
    return new Set();
  }
}

/** Whether a navigation to an app route opens the app: it is asked for, or the visitor has used it and its data is stored. */
async function opensApp(url, path) {
  if (url.searchParams.has('app')) return true;
  if (!await hasUsedApp().catch(() => false)) return false;
  const stored = await storedDatasets();
  // A page whose content is in a pack stays the page until the pack is stored: the app would open empty.
  if (path.startsWith('en/') && !stored.has('data/packs/english.db')) return false;
  if (/^(zh|yue)\/grammar\//.test(path) && !stored.has('data/packs/grammar.db')) return false;
  const mode = path.split(/[/-]/)[0];
  if (mode === 'zh') return stored.has('data/mandarin.db');
  if (mode === 'yue') return stored.has('data/cantonese.db');
  return stored.has('data/mandarin.db') || stored.has('data/cantonese.db');
}

/** The app shell once the visitor has the app (opensApp), else the static page from the network (the shell when offline). */
async function appOrPage(event, url, path) {
  const shell = new URL('index.html', scope).href;
  if (await opensApp(url, path)) {
    if (url.searchParams.has('app')) event.waitUntil(markUsed().catch(() => {}));
    // A page starts on this build: no page needs an earlier build's shell any more.
    event.waitUntil(deleteOlderShells().catch(() => {}));
    return fromShell(event.request, shell);
  }
  try {
    return await fetch(event.request);
  } catch (e) {
    return fromShell(event.request, shell);
  }
}

self.addEventListener('install', (event) => {
  if (!BUILD) return;
  event.waitUntil((async () => {
    const cache = await caches.open(SHELL_CACHE);
    // Revalidated with the server, so a copy the HTTP cache holds from the page load is reused
    // when it is current and never trusted when it is not.
    // The cache is named after the content, so what an install that was cut off has kept is still good:
    // the next one fetches only the rest.
    await Promise.all(BUILD.shell.map(async (path) => {
      if (await cache.match(new URL(path, scope).href)) return;
      const response = await fetch(new Request(path, { cache: 'no-cache' }));
      if (!response.ok) throw new Error('precache failed for ' + path + ': HTTP ' + response.status);
      await cache.put(new URL(path, scope).href, response);
    }));
    const lazy = await caches.open(LAZY_CACHE);
    await Promise.all(START_FILES.map((path) => fetch(new Request(path, { cache: 'no-cache' }))
      .then((response) => (isOk(response) ? lazy.put(new URL(path, scope).href, response) : null))
      .catch(() => {})));
  })());
});

self.addEventListener('activate', (event) => {
  // The first install starts keeping lazily fetched files for the page that registered it. Older
  // shells stay until a page starts on this build (deleteOlderShells).
  event.waitUntil((async () => {
    // An earlier build did not record who had used the app: whoever had its shell is taken to have.
    if ((await olderShells()).length) await markUsed().catch(() => {});
    await self.clients.claim();
  })());
});

const olderShells = async () => (await caches.keys()).filter((name) => name.startsWith(SHELL_PREFIX) && name !== SHELL_CACHE);

async function deleteOlderShells() {
  for (const name of await olderShells()) await caches.delete(name);
}

/** A file of an earlier build, for a page that started on it: from that build's shell, else the network. */
async function fromOlderShell(request) {
  for (const name of await olderShells()) {
    const hit = await (await caches.open(name)).match(request, { ignoreSearch: true });
    if (hit) return hit;
  }
  return fetch(request);
}

self.addEventListener('message', (event) => {
  if (event.data === 'activate') self.skipWaiting();
});

const isOk = (response) => response && response.status === 200 && (response.type === 'basic' || response.type === 'cors');

async function fromShell(request, key) {
  const cache = await caches.open(SHELL_CACHE);
  const hit = await cache.match(key || request, { ignoreSearch: true });
  return hit || fetch(request);
}

/** The stored copy when there is one; otherwise the network, keeping what arrives. */
async function cacheFirst(request, cacheName) {
  const cache = await caches.open(cacheName);
  const hit = await cache.match(request.url);
  if (hit) return hit;
  const response = await fetch(request.url, { mode: request.mode === 'no-cors' ? 'no-cors' : 'cors', credentials: 'omit' });
  if (isOk(response)) cache.put(request.url, response.clone()).catch(() => {});
  return response;
}

/** The stored copy at once, refreshed from the network behind it; the network when nothing is stored. */
async function staleWhileRevalidate(event, cacheName) {
  const request = event.request;
  const cache = await caches.open(cacheName);
  const hit = await cache.match(request.url);
  const refresh = fetch(request.url).then((response) => {
    if (isOk(response)) return cache.put(request.url, response.clone()).then(() => response);
    return response;
  });
  if (!hit) return refresh;
  event.waitUntil(refresh.catch(() => {}));
  return hit;
}

/** Media elements ask for byte ranges: answered from the whole stored clip. */
async function ranged(request, cacheName) {
  const whole = await cacheFirst(new Request(request.url), cacheName);
  const header = /^bytes=(\d+)-(\d*)$/.exec(request.headers.get('range') || '');
  if (!header || whole.status !== 200) return whole;
  const bytes = await whole.arrayBuffer();
  const start = Number(header[1]);
  const end = header[2] ? Math.min(Number(header[2]), bytes.byteLength - 1) : bytes.byteLength - 1;
  if (start > end) return new Response(null, { status: 416, headers: { 'Content-Range': 'bytes */' + bytes.byteLength } });
  return new Response(bytes.slice(start, end + 1), {
    status: 206,
    headers: {
      'Content-Type': whole.headers.get('Content-Type') || 'application/octet-stream',
      'Content-Range': 'bytes ' + start + '-' + end + '/' + bytes.byteLength,
      'Content-Length': String(end - start + 1),
      'Accept-Ranges': 'bytes',
    },
  });
}

self.addEventListener('fetch', (event) => {
  const request = event.request;
  if (!BUILD || request.method !== 'GET') return;
  const url = new URL(request.url);

  if (url.origin !== scope.origin) {
    // The CJK font from its host (ARCH-005): versioned files, kept once fetched.
    if (FONT_HOSTS.includes(url.hostname) && /\.(otf|ttf|woff2?)$/.test(url.pathname)) event.respondWith(cacheFirst(request, LAZY_CACHE));
    return;
  }
  if (!url.pathname.startsWith(scope.pathname)) return;
  const path = url.pathname.slice(scope.pathname.length);

  if (request.mode === 'navigate') {
    // A route of the route table is the app or its static page (GLB-110, GLB-113); a navigation to
    // a file is that file.
    const file = /\.[a-z0-9]+$/i.test(path);
    if (!file) {
      if (APP_ROUTE.test(path)) event.respondWith(appOrPage(event, url, path));
    } else if (BUILD.shell.includes(path)) event.respondWith(fromShell(request));
    return;
  }
  if (BUILD.shell.includes(path)) {
    event.respondWith(fromShell(request));
    return;
  }
  // Content-hashed code (the app's and Skia's WebAssembly) of an earlier build.
  if (/^[0-9a-f]{16,}\.wasm$/.test(path)) {
    event.respondWith(fromOlderShell(request));
    return;
  }
  // Datasets and packs live in OPFS, models with the recognition worker, and their manifests are always asked fresh.
  if (path.startsWith('models/') || /^data\/[^/]+$/.test(path) || /^data\/packs\/[^/]+\.db$/.test(path)) return;

  if (path.startsWith('data/packs/audio/') && !path.endsWith('.json')) {
    event.respondWith(request.headers.has('range') ? ranged(request, LAZY_CACHE) : cacheFirst(request, LAZY_CACHE));
  } else if (path.startsWith('strokes/')) {
    event.respondWith(staleWhileRevalidate(event, KEEP_CACHE));
  } else if (path.startsWith('fonts/') && /-[0-9a-f]{12}\.(otf|ttf)$/.test(path)) {
    event.respondWith(cacheFirst(request, LAZY_CACHE));
  } else if (path.startsWith('data/packs/audio/') || path.startsWith('opencc/') || path.startsWith('fonts/')) {
    event.respondWith(staleWhileRevalidate(event, LAZY_CACHE));
  }
});
