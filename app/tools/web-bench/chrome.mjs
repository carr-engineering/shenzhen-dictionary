// A headless Chrome over the DevTools protocol, with nothing to install (Node 22 has WebSocket).
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

const CHROME = process.env.CHROME || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';
export const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

export async function launch({ width, height }) {
  const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'szdict-bench-'));
  const child = spawn(CHROME, [
    '--headless=new', '--remote-debugging-port=0', `--user-data-dir=${profile}`, `--window-size=${width},${height}`,
    '--no-first-run', '--no-default-browser-check', '--disable-background-networking', '--disable-component-update',
    '--disable-background-timer-throttling', '--disable-renderer-backgrounding', '--disable-backgrounding-occluded-windows',
    '--disable-extensions', '--disable-sync', '--mute-audio', '--lang=en-US',
    // The runs must not depend on the font host.
    '--host-resolver-rules=MAP cdn.jsdelivr.net 127.0.0.1:9',
    'about:blank',
  ], { stdio: ['ignore', 'ignore', 'pipe'] });
  // Stopped from outside: leave through `exit`, so that Chrome and its profile go too.
  for (const signal of ['SIGINT', 'SIGTERM', 'SIGHUP']) process.on(signal, () => process.exit(130));
  process.on('exit', () => { child.kill('SIGKILL'); try { fs.rmSync(profile, { recursive: true, force: true, maxRetries: 10, retryDelay: 50 }); } catch (e) { /* Chrome is still writing */ } });
  const url = await new Promise((resolve, reject) => {
    let text = '';
    child.stderr.on('data', (d) => { text += d; const m = /ws:\/\/[^\s]+/.exec(text); if (m) resolve(m[0]); });
    child.on('exit', () => reject(new Error('Chrome ended: ' + text)));
    setTimeout(() => reject(new Error('Chrome did not start')), 20000).unref();
  });
  const socket = new WebSocket(url);
  await new Promise((r, j) => { socket.onopen = r; socket.onerror = j; });
  let id = 0;
  const waiting = new Map();
  const listeners = new Set();
  socket.onmessage = ({ data }) => {
    const m = JSON.parse(data);
    if (m.id) { const w = waiting.get(m.id); waiting.delete(m.id); m.error ? w.reject(new Error(w.method + ': ' + m.error.message)) : w.resolve(m.result); }
    else if (m.method === 'Inspector.targetCrashed' || m.method === 'Target.targetCrashed') { console.error('the page crashed', JSON.stringify(m.params)); for (const w of waiting.values()) w.reject(new Error('the page crashed')); waiting.clear(); }
    else for (const l of listeners) l(m);
  };
  const send = (method, params = {}, sessionId) => new Promise((resolve, reject) => {
    waiting.set(++id, { resolve, reject, method });
    socket.send(JSON.stringify({ id, method, params, sessionId }));
  });
  return {
    send, listeners,
    async page() {
      const { targetId } = await send('Target.createTarget', { url: 'about:blank' });
      const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true });
      const call = (method, params) => send(method, params, sessionId);
      await call('Inspector.enable'); await call('Page.enable'); await call('Runtime.enable'); await call('Performance.enable');
      const page = {
        call, sessionId, targetId,
        async eval(expression) {
          const r = await call('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
          if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description || r.exceptionDetails.text);
          return r.result.value;
        },
        async busy() {
          const { metrics } = await call('Performance.getMetrics');
          return 1000 * metrics.find((m) => m.name === 'TaskDuration').value;
        },
        close: () => send('Target.closeTarget', { targetId }),
      };
      return page;
    },
    async close() {
      await Promise.race([send('Browser.close').catch(() => {}), sleep(2000)]);
      child.kill();
      await sleep(200);
      fs.rmSync(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
    },
  };
}
