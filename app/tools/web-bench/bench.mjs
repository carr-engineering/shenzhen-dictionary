#!/usr/bin/env node
// Speed benchmark of the Web app: common use, driven through a real Chrome.
//
//   node snapshot.mjs base                              keep the current build
//   node bench.mjs base [--profile laptop|phone] [--runs 5] [--only start,type] [--out file.json]
//   node compare.mjs a.json b.json                      two results side by side
//
// What is measured, per step: `shown` — for a search, to the first frame with its words (PERF-020), before the
// combinations group is added (PERF-025); `ready` — from the input event (or the navigation) to the first frame
// drawn with the answer; `settled` — to the last frame drawn before the page is still; `busy` — work on
// the page's thread; `requests` — round trips to the store worker; `longest` — the longest block.
import { spawn, spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import net from 'node:net';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseArgs } from 'node:util';
import { launch, sleep } from './chrome.mjs';

const here = path.dirname(fileURLToPath(import.meta.url));
const { values: opt, positionals } = parseArgs({ allowPositionals: true, options: {
  profile: { type: 'string', default: 'laptop' }, runs: { type: 'string', default: '5' }, only: { type: 'string' },
  out: { type: 'string' }, shots: { type: 'string' }, port: { type: 'string', default: '8765' }, limit: { type: 'string', default: '300' }, wait: { type: 'string', default: '240' }, quiet: { type: 'boolean' },
  explain: { type: 'string' },   // for steps whose name holds this text: hottest functions and store requests
} });
const PROFILES = {
  // The page's thread is slowed to stand for the reference Web (docs/08 PERF-001): a 2020 laptop and a mid-range phone.
  laptop: { width: 1280, height: 900, scale: 1, mobile: false, cpu: 2 },
  phone: { width: 412, height: 870, scale: 2, mobile: true, cpu: 5 },
};
const profile = PROFILES[opt.profile];
const RUNS = +opt.runs;
const only = opt.only ? new Set(opt.only.split(',')) : null;
const wants = (group) => warming || !only || only.has(group);
// On a low battery Chrome saves energy and macOS slows down: runs crawl and their numbers mean nothing.
if (process.platform === 'darwin' && !process.env.ON_BATTERY) {
  const battery = spawnSync('pmset', ['-g', 'batt'], { encoding: 'utf8' }).stdout || '';
  const charge = +(/(\d+)%/.exec(battery)?.[1] ?? 100);
  if (/'Battery Power'/.test(battery) && charge < 30) { console.error(`the battery is at ${charge}%: plug the computer in (or set ON_BATTERY=1)`); process.exit(3); }
}
/** One or more builds: with more, their runs alternate, so both meet the same load on this computer. */
const builds = positionals.map((b, i) => ({ name: path.basename(b), dist: fs.existsSync(b) ? path.resolve(b) : path.resolve(here, '../../build/web-bench', b), port: +opt.port + 2 * i, samples: {} }));
let build = builds[0];
const probe = fs.readFileSync(path.join(here, 'probe.js'), 'utf8');
let waitingFor = 'Chrome', warming = false;
// A step that hangs must not leave Chrome behind.
// Time spent waiting for a quiet computer does not count.
let watched = null, since = 0, told = false, page0 = null, used = 0, resting = false, ticked = performance.now();
setInterval(() => {
  const now = performance.now(); if (!resting) used += now - ticked; ticked = now;
  if (waitingFor !== watched) { watched = waitingFor; since = used; told = false; }
  if (page0 && !told && used - since > 30000) { told = true; diagnose(page0, waitingFor).catch((e) => console.error('no diagnosis:', e.message)); }
  if (used < 1000 * +opt.limit) return;
  console.error(`gave up after ${opt.limit} s, waiting for: ${waitingFor}`); try { report(); } catch (e) { /* nothing measured yet */ } process.exit(2);
}, 500).unref();
/** A step that stands still for 30 s: does the page still run, does it still draw, and if not, where is it stuck? */
async function diagnose(page, name) {
  const within = (promise, ms) => Promise.race([promise, sleep(ms).then(() => 'no answer')]);
  console.error(`-- "${name}" has stood still for 30 s`);
  const state = await within(page.eval('JSON.stringify(window.szdictState && window.szdictState())'), 5000);
  console.error('-- main thread:', state);
  if (state !== 'no answer') {
    console.error('-- frames in 1 s:', await within(page.eval(`new Promise((r) => { let n = 0; const f = () => { n++; requestAnimationFrame(f); }; requestAnimationFrame(f); setTimeout(() => r(n), 1000); })`), 5000),
      'hidden:', await page.eval('document.hidden'), 'last frame ms ago:', await page.eval('Math.round(performance.now() - __bench.lastDraw)'), 'requests open:', await page.eval('__bench.pending'));
    return;
  }
  const paused = new Promise((resolve) => { const l = (m) => { if (m.method === 'Debugger.paused' && m.sessionId === page.sessionId) { page.listeners.delete(l); resolve(m.params.callFrames.slice(0, 25).map((f) => f.functionName || f.url).join(' < ')); } }; page.listeners.add(l); });
  page.call('Debugger.enable').catch(() => {}); page.call('Debugger.pause').catch(() => {});
  console.error('-- stuck in:', await within(paused, 8000));
}
/** Waits (at most --wait seconds in all) until other programs leave the processor alone: a build next door doubles every time. */
let rested = 0, busyStarts = 0;
async function quiet() {
  const times = () => os.cpus().reduce(([idle, all], { times: t }) => [idle + t.idle, all + t.idle + t.user + t.sys + t.nice + t.irq], [0, 0]);
  resting = true;
  for (let calm = 0; calm < 2;) {
    const [idle, all] = times(); await sleep(500); const [idle2, all2] = times();
    if (1 - (idle2 - idle) / (all2 - all) < 0.3) { calm++; continue; }
    calm = 0; rested += 0.5;
    if (rested >= +opt.wait) { busyStarts++; break; }
  }
  resting = false;
}
const record = (name, m) => { if (warming) return; (build.samples[name] ||= []).push(m); if (!opt.quiet) process.stderr.write(`${String(Math.round(performance.now() / 1000)).padStart(4)} s ${build.name} ${name}: ${fmt(m)}\n`); };
const fmt = (m) => Object.entries(m).map(([k, v]) => `${k} ${v === null ? '–' : Math.round(v)}`).join('  ');

/** Serves a build on the first free port from the given one; the address. */
async function serve(dist, port, env = {}) {
  while (await new Promise((r) => { const s = net.connect(port, 'localhost', () => { s.destroy(); r(true); }).on('error', () => r(false)); })) port += 10;
  const child = spawn(process.execPath, [path.join(here, '../serve-web.mjs'), dist, String(port)], { env: { ...process.env, ...env }, stdio: ['ignore', 'pipe', 'inherit'] });
  process.on('exit', () => child.kill());
  servers.push(child);
  await new Promise((resolve, reject) => { child.stdout.once('data', resolve); child.once('exit', () => reject(new Error(`no server for ${dist}`))); });
  return `http://localhost:${port}`;
}

const chromes = new Set();
async function browser() { const c = await launch(profile); chromes.add(c); return c; }

async function open(chrome, url, { cpu = profile.cpu, explain = false } = {}) {
  const page = await chrome.page(); page.listeners = chrome.listeners; page0 = page;
  await page.call('Emulation.setDeviceMetricsOverride', { width: profile.width, height: profile.height, deviceScaleFactor: profile.scale, mobile: profile.mobile });
  if (profile.mobile) await page.call('Emulation.setTouchEmulationEnabled', { enabled: true });
  await page.call('Page.addScriptToEvaluateOnNewDocument', { source: probe });
  await page.call('Emulation.setCPUThrottlingRate', { rate: cpu });
  if (explain) {
    await page.call('Page.addScriptToEvaluateOnNewDocument', { source: '__bench.trace = []' });
    await page.call('Profiler.enable'); await page.call('Profiler.setSamplingInterval', { interval: 500 }); await page.call('Profiler.start');
  }
  // Chrome's own quota shrinks with the free disk space, and the service worker then fails to install.
  await page.call('Storage.overrideQuotaForOrigin', { origin: new URL(url).origin, quotaSize: 2e9 });
  await page.call('Page.navigate', { url });
  return page;
}

/** One step: arms the clock, does the input, waits for the answer on screen. */
async function step(page, name, test, act) {
  waitingFor = name;
  const before = await page.busy();
  const explain = opt.explain && !warming && (opt.explain === '*' || name?.includes(opt.explain));
  if (explain) await profiling(page);
  const shows = test.includes(' && !s.searching') ? test.replace(' && !s.searching', '') : 'null';
  await page.eval(`__bench.arm(${test}, ${shows})`);
  await act();
  await sleep(50);
  if (await page.eval('__bench.isArmed()')) throw new Error(`${name}: no input event reached the page`);
  const m = await page.eval('__bench.result()').catch((e) => { throw new Error(`${name}: ${e.message}`); });
  m.busy = await page.busy() - before;
  if (explain) await explained(page, name);
  if (name) record(name, m);
  return m;
}

async function profiling(page) {
  await page.call('Profiler.enable');
  await page.call('Profiler.setSamplingInterval', { interval: 200 });
  await page.eval('__bench.trace = []');
  await page.call('Profiler.start');
}
let explainedSteps = 0;
async function explained(page, name) {
  const { profile: p } = await page.call('Profiler.stop');
  const trace = await page.eval('__bench.trace');
  const nodes = new Map(p.nodes.map((n) => [n.id, { ...n, own: 0 }]));
  p.samples.forEach((id, i) => { nodes.get(id).own += p.timeDeltas[i] / 1000; });
  const parent = new Map();
  for (const n of nodes.values()) for (const c of n.children || []) parent.set(c, n.id);
  const label = (n) => n.callFrame.functionName || `(${n.callFrame.url.split('/').pop()}:${n.callFrame.lineNumber}:${n.callFrame.columnNumber})`;
  const own = new Map(), total = new Map();
  for (const n of nodes.values()) {
    if (!n.own) continue;
    own.set(label(n), (own.get(label(n)) || 0) + n.own);
    const seen = new Set();
    for (let id = n.id; id !== undefined; id = parent.get(id)) { const l = label(nodes.get(id)); if (!seen.has(l)) { seen.add(l); total.set(l, (total.get(l) || 0) + n.own); } }
  }
  const top = (map, n) => [...map].filter(([k]) => !['(idle)', '(root)', '(program)'].includes(k)).sort((a, b) => b[1] - a[1]).slice(0, n).map(([k, v]) => `${v.toFixed(1).padStart(8)}  ${k.slice(0, 150)}`).join('\n');
  console.log(`\n== ${name}\n-- own ms\n${top(own, 30)}\n-- total ms\n${top(total, +(process.env.TOTAL || 60))}\n-- requests: sent at, answered after ms, rows`);
  let last = trace[0]?.[1] ?? 0;
  for (const [what, at, ms, rows] of trace) { console.log(`${at.toFixed(0).padStart(8)} ${(at - last).toFixed(1).padStart(7)} ${(ms ?? -1).toFixed(1).padStart(7)} ${String(rows).padStart(5)}  ${what.replace(/\s+/g, ' ').slice(0, 230)}`); last = at; }
  if (process.env.CPUPROFILE) fs.writeFileSync(`${process.env.CPUPROFILE}-${name.replace(/\W+/g, '-')}-${++explainedSteps}.cpuprofile`, JSON.stringify(p));
}

const key = async (page, ch) => {
  const code = ch === ' ' ? 'Space' : 'Key' + ch.toUpperCase();
  await page.call('Input.dispatchKeyEvent', { type: 'keyDown', key: ch, code, text: ch, unmodifiedText: ch, windowsVirtualKeyCode: ch.toUpperCase().charCodeAt(0) });
  await page.call('Input.dispatchKeyEvent', { type: 'keyUp', key: ch, code, windowsVirtualKeyCode: ch.toUpperCase().charCodeAt(0) });
};
const insert = (page, text) => page.call('Input.insertText', { text });
async function tap(page, x, y) {
  if (profile.mobile) {
    await page.call('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x, y }] });
    await page.call('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
  } else {
    await page.call('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', clickCount: 1 });
    await page.call('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button: 'left', clickCount: 1 });
  }
}
async function shot(page, name) {
  if (!opt.shots) return;
  fs.mkdirSync(opt.shots, { recursive: true });
  const { data } = await page.call('Page.captureScreenshot', { format: 'jpeg', quality: 60 });
  fs.writeFileSync(path.join(opt.shots, `${opt.profile}-${name}.jpg`), Buffer.from(data, 'base64'));
}

const HOME = `(s) => s.wordOfDay && s.popular > 0 && !document.getElementById('loading')`;
const FOUND = (q) => `(s) => s.query === ${JSON.stringify(q)} && s.countsCurrent && !s.searching`;
const ENTRY = `(s) => s.entryReady && !document.getElementById('loading')`;
/** No state to ask for: the step is done when the page is still (see `settled`). */
const STILL = `() => true`;
const until = (page, test) => (waitingFor = test, page.eval(`__bench.measure(${test}, { start: performance.now(), timeout: 40000 })`));
const started = (page, name, test) => page.eval(`__bench.measure(${test}, { start: 0, timeout: 90000 })`).then(async (m) => {
  record(name, { ...m, busy: await page.busy(), store: await page.eval('__bench.marks.store || 0') });
});

async function firstVisit(base) {
  // A new visitor on 20 Mbit/s with 40 ms per request (PERF-060).
  const chrome = await browser();
  const page = await open(chrome, base + '/zh/search?app=1');
  await started(page, 'start: first visit, 20 Mbit/s', HOME);
  await chrome.close();
  chromes.delete(chrome);
}

/** The visits before the measured ones: the shell, dataset and fonts are stored, and the app has been used
 *  long enough for the browser to keep its compiled code (Chrome does so after a while of real use). */
async function warmUp(chrome, base) {
  const first = await open(chrome, base + '/zh/search?app=1', { cpu: 1 });
  await until(first, HOME);
  waitingFor = 'the service worker';
  await first.eval(`navigator.serviceWorker.ready.then(() => 1)`);
  await sleep(4500);   // the further font tiers arrive
  await leave(first);
  await session(chrome, base, { cpu: 1, stay: 3500 });
}
/** Leaving the page first lets its store go. */
async function leave(page) { await page.call('Page.navigate', { url: 'about:blank' }); await page.close(); await sleep(150); }

async function starts(chrome, base, i) {
    for (const [name, url, test] of [
      ['start: return to Search', '/zh/search', HOME],
      ['start: open a word link', '/zh-hans/word/%E5%9B%BE%E4%B9%A6%E9%A6%86/tu2-shu1-guan3', ENTRY],
      ['start: open a search link', '/zh/search?q=zhongguo', FOUND('zhongguo')],
    ]) {
      const explain = opt.explain && !warming && (opt.explain === '*' || name.includes(opt.explain));
      const page = await open(chrome, base + url, { explain });
      await started(page, name, test);
      if (explain) await explained(page, name);
      if (!i) await shot(page, name.replace(/\W+/g, '-'));
      await leave(page);
    }
}

const FIELD = profile.mobile ? [180, 40] : [440, 40];
async function clear(page) {
  await page.call('Input.dispatchKeyEvent', { type: 'keyDown', key: 'a', code: 'KeyA', windowsVirtualKeyCode: 65, modifiers: 4, commands: ['selectAll'] });
  await page.call('Input.dispatchKeyEvent', { type: 'keyUp', key: 'a', code: 'KeyA', windowsVirtualKeyCode: 65, modifiers: 4 });
  await page.call('Input.dispatchKeyEvent', { type: 'keyDown', key: 'Backspace', code: 'Backspace', windowsVirtualKeyCode: 8 });
  await page.call('Input.dispatchKeyEvent', { type: 'keyUp', key: 'Backspace', code: 'Backspace', windowsVirtualKeyCode: 8 });
}

const PASSAGE = '今天天气很好，我和朋友一起去图书馆看书。图书馆里有很多学生，大家都在安静地学习。中午我们在学校附近的一家小饭馆吃饭，老板很热情，给我们介绍了几个特色菜。下午我们去公园散步，看到很多老人在打太极拳，还有孩子在放风筝。晚上回家以后，我给妈妈打了一个电话，告诉她我最近的生活和工作情况。';

async function session(chrome, base, { cpu = profile.cpu, stay = 0 } = {}) {
  const page = await open(chrome, base + '/zh/search', { cpu });
  await until(page, HOME);
  await shot(page, 'home');
  await tap(page, ...FIELD);
  await sleep(600);
  // The language model is fetched when a query first needs it: not part of the typing rows.
  await insert(page, 'nihao'); await until(page, FOUND('nihao')); await sleep(2500);
  await clear(page); await until(page, `(s) => s.query === ''`); await sleep(300);
  if (wants('type')) {
    for (const [label, query] of [['pinyin', 'zhongguoren'], ['English', 'water'], ['initials', 'zgr']]) {
      let q = '';
      for (const ch of query) { q += ch; await step(page, `type ${label}, per key`, FOUND(q), () => key(page, ch)); }
      await clear(page); await until(page, `(s) => s.query === ''`); await sleep(100);
    }
    // At typing speed: from the last of the keys, 90 ms apart, to its answer.
    const fast = 'pengyou';
    for (const ch of fast.slice(0, -1)) { await key(page, ch); await sleep(90); }
    await step(page, 'type fast, last key', FOUND(fast), () => key(page, fast.at(-1)));
    await clear(page); await until(page, `(s) => s.query === ''`); await sleep(100);
    for (const [label, text] of [['a word in Hanzi', '学习'], ['a common character', '人'], ['a common English word', 'to'], ['a sentence', '我昨天在图书馆看了一本很有意思的书。']]) {
      await step(page, `search ${label}`, FOUND(text), () => insert(page, text));
      if (label === 'a sentence') await shot(page, 'sentence');
      await clear(page); await until(page, `(s) => s.query === ''`); await sleep(100);
    }
  }
  if (wants('entry')) {
    for (const word of ['中国', '图书馆', '好', '打']) {
      await insert(page, word); await until(page, FOUND(word)); await sleep(150);
      await step(page, 'open an entry', `(s) => s.routes === 1 && s.entryReady`, () => tap(page, ...CARD));
      if (word === '图书馆') {
        await shot(page, 'entry');
        await step(page, 'entry: Strokes tab', STILL, () => tap(page, ...TABS.strokes));
        await shot(page, 'strokes');
        await step(page, 'entry: Words tab', STILL, () => tap(page, ...TABS.words));
        await shot(page, 'words');
      }
      if (profile.mobile) { await page.eval('history.back()'); await until(page, `(s) => s.routes === 0`); await sleep(150); await tap(page, ...FIELD); await sleep(100); }
      else await tap(page, ...FIELD);
      await clear(page); await until(page, `(s) => s.query === '' && s.routes === 0`); await sleep(100);
    }
  }
  if (wants('scroll')) {
    await insert(page, 'shi'); await until(page, FOUND('shi')); await sleep(200);
    record('scroll results', await scroll(page));
    await clear(page); await until(page, `(s) => s.query === ''`);
  }
  if (wants('hsk')) {
    const card = await placeOf(page, 'HSK');
    await step(page, 'open HSK, first time', `(s) => s.topRoute === 'Hsk' && s.hskItems > 0`, () => tap(page, ...card));
    await until(page, `(s) => !s.hskLoading`);
    await shot(page, 'hsk');
    record('scroll HSK', await scroll(page));
    await step(page, 'back to Search', `(s) => s.routes === 0`, () => tap(page, ...NAV.search));
    await sleep(300);
    await step(page, 'open HSK, again', `(s) => s.topRoute === 'Hsk'`, () => tap(page, ...card));
    await tap(page, ...NAV.search); await until(page, `(s) => s.routes === 0`);
  }
  if (wants('read')) {
    await step(page, 'open Reading', `(s) => s.destination === 'READING'`, () => tap(page, ...NAV.reading));
    await sleep(300); await shot(page, 'reading-empty');
    await tap(page, ...DRAFT); await sleep(400);
    await step(page, 'read a passage (140 characters)', `(s) => s.passage >= ${PASSAGE.length}`, () => insert(page, PASSAGE));
    await sleep(300);
    await shot(page, 'reading');
    await step(page, 'look up a word in the passage', `(s) => s.wordSheet || s.routes > 0`, () => tap(page, ...PASSAGE_WORD));
    await shot(page, 'reading-word');
  }
  await sleep(stay);
  await leave(page);
}

/** The middle of what has this name on the first page: its cards stand below the word of the day, whose height changes daily. */
async function placeOf(page, name) {
  const place = await page.eval(`(() => {
    const roots = [document];
    while (roots.length) for (const e of roots.pop().querySelectorAll('*')) {
      if (e.shadowRoot) roots.push(e.shadowRoot);
      if (e.childElementCount || e.textContent !== ${JSON.stringify(name)}) continue;
      const box = e.getBoundingClientRect();
      if (box.width) return [box.x + box.width / 2, box.y + box.height / 2];
    }
  })()`);
  if (!place) throw new Error(`no ${name} on the first page`);
  return place;
}

/** Wheel or finger scrolling for about a second: how long the frames were. */
async function scroll(page) {
  const [x, y] = [profile.mobile ? 200 : 480, profile.height * 0.6 | 0];
  const before = await page.busy();
  await page.eval(`(() => { const f = __bench.frames = []; let last = performance.now(); __bench.scrolling = true;
    const tick = () => { const now = performance.now(); f.push(now - last); last = now; if (__bench.scrolling) requestAnimationFrame(tick); }; requestAnimationFrame(tick); })()`);
  for (let i = 0; i < 40; i++) { page.call('Input.dispatchMouseEvent', { type: 'mouseWheel', x, y, deltaX: 0, deltaY: 160 }); await sleep(25); }
  await sleep(200);
  const frames = (await page.eval('(__bench.scrolling = false, __bench.frames)')).slice(1).sort((a, b) => a - b);
  return { p50: frames[frames.length >> 1], p95: frames[Math.floor(frames.length * 0.95)], worst: frames.at(-1), late: 100 * frames.filter((f) => f > 25).length / frames.length, busy: await page.busy() - before };
}

const CARD = profile.mobile ? [120, 175] : [420, 160];
const NAV = profile.mobile
  ? { search: [48, 840], reading: [258, 840] }
  : { search: [110, 172], reading: [110, 268] };
const DRAFT = profile.mobile ? [200, 75] : [440, 90];
const TABS = profile.mobile ? { strokes: [206, 214], words: [345, 214] } : { strokes: [1015, 197], words: [1193, 197] };
const PASSAGE_WORD = profile.mobile ? [147, 527] : [300, 500];

const servers = [];
const inOrder = (i) => (i % 2 ? [...builds].reverse() : builds);
const sessions = !only || [...only].some((g) => g !== 'first' && g !== 'start');
let failed = null;
try {
  if (wants('first')) for (const b of builds) b.slow = await serve(b.dist, b.port + 1, { RATE: '20000000', LATENCY: '40' });
  if (wants('first')) for (let i = 0; i < Math.min(RUNS, 2); i++) for (build of inOrder(i)) await firstVisit(build.slow);
  if (wants('start') || sessions) {
    // One Chrome and one page at a time (each build is an origin of its own): two browsers side by side
    // push a 16 GB computer into swapping, and then every step crawls.
    const chrome = await browser();
    warming = true;
    for (const b of builds) { b.chrome = chrome; b.url = await serve(b.dist, b.port); await quiet(); await warmUp(chrome, b.url); }
    warming = false;
    if (wants('start')) for (let i = 0; i < RUNS; i++) for (build of inOrder(i)) { await quiet(); await starts(build.chrome, build.url, i); }
    if (sessions) for (let i = 0; i < Math.max(1, Math.round(RUNS / 2)); i++) for (build of inOrder(i)) { await quiet(); await session(build.chrome, build.url); }
  }
} catch (e) { failed = e; } finally {
  for (const c of chromes) await c.close().catch(() => {});
  for (const s of servers) s.kill();
}
function report() {
const quantile = (list, q) => { const s = list.filter((v) => v !== null && v !== undefined).sort((a, b) => a - b); return s.length ? s[Math.min(s.length - 1, Math.ceil(q * s.length) - 1)] : null; };
for (const { name, samples } of builds) {
  const rows = Object.entries(samples).map(([name, list]) => {
    const row = { name, n: list.length };
    for (const k of Object.keys(list[0])) { row[k] = quantile(list.map((m) => m[k]), 0.5); row[k + '95'] = quantile(list.map((m) => m[k]), 0.95); }
    return row;
  });
  // --out results/x.json with builds a and b: results/x-a.json and results/x-b.json
  if (opt.out) { const file = builds.length > 1 ? opt.out.replace(/(\.json)?$/, `-${name}.json`) : opt.out; fs.mkdirSync(path.dirname(path.resolve(file)), { recursive: true }); fs.writeFileSync(file, JSON.stringify({ build: name, profile: opt.profile, date: new Date().toISOString(), rows, samples }, null, 1)); }
  const cell = (v) => (v === null || v === undefined ? '–' : String(Math.round(v))).padStart(8);
  console.log(`${opt.profile}, ${name} (ms; median, p95)`.padEnd(40) + ['shown', 'p95', 'ready', 'p95', 'settled', 'busy', 'longest', 'requests'].map((h) => h.padStart(8)).join(''));
  for (const r of rows) console.log(r.name.padEnd(40) + ('ready' in r ? [r.shown, r.shown95, r.ready, r.ready95, r.settled, r.busy, r.longest, r.requests] : [r.p50, r.p95, null, null, r.worst, r.busy, null, null]).map(cell).join(''));
}
if (rested) console.log(`waited ${Math.round(rested)} s for other programs` + (busyStarts ? `; ${busyStarts} visits were measured beside them all the same` : ''));
}
report();
if (failed) { console.error(failed); process.exit(1); }
process.exit(0);
