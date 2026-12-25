// Runs in the page before its own scripts: counts store requests, notices drawing, and times from an
// input event to the first frame that shows what the state hook (window.szdictState) reports.
(() => {
  if (window !== window.top) return;
  try {
    localStorage.setItem('szdict.debug', '1');
    // Every page starts with an empty search field, whatever the page before it left.
    for (const key of Object.keys(localStorage)) if (key.includes('last_search_query')) localStorage.removeItem(key);
  } catch (e) { return; }
  const B = window.__bench = { requests: 0, pending: 0, waited: 0, bytes: 0, lastDraw: 0, longest: 0, blocked: 0, marks: {} };
  const Native = window.Worker;
  window.Worker = class extends Native {
    constructor(url, options) {
      super(url, options);
      if (!String(url).includes('sqlite-worker')) return;
      this.sent = new Map(); this.traced = new Map(); this.prepared = new Map(); this.sql = new Map();
      this.addEventListener('message', (e) => {
        const id = e.data && e.data.id;
        if (id === undefined || id < 0) return;
        const at = this.sent.get(id);
        if (at === undefined) return;
        this.sent.delete(id);
        const t = this.traced.get(id);
        if (t) {   // [request, sent at, ms, rows]
          this.traced.delete(id);
          const data = e.data.data;
          t[2] = performance.now() - at;
          t[3] = data && data.rows ? data.rows.length ?? data.rows : 0;
        }
        if (this.prepared.has(id)) { if (e.data.data) this.sql.set(e.data.data.statementId, this.prepared.get(id)); this.prepared.delete(id); }
        B.pending--;
        B.waited += performance.now() - at;
        if (B.marks.store === undefined) B.marks.store = performance.now();
      });
    }
    postMessage(message, ...rest) {
      if (this.sent && message && message.data && message.data.cmd && message.data.cmd !== 'close') {
        this.sent.set(message.id, performance.now());
        B.requests++; B.pending++;
        const d = message.data;
        if (d.cmd === 'prepare') this.prepared.set(message.id, d.sql);
        if (d.cmd === 'query') { d.statementId = d.databaseId + ':' + d.statement; if (d.sql) this.sql.set(d.statementId, d.sql); }
        if (B.trace) {
          const t = [d.cmd + ' ' + (d.sql || d.fileName || this.sql.get(d.statementId)), performance.now(), null, 0];
          B.trace.push(t);
          this.traced.set(message.id, t);
        }
      }
      return super.postMessage(message, ...rest);
    }
  };
  for (const type of [window.WebGL2RenderingContext, window.WebGLRenderingContext]) {
    if (!type) continue;
    for (const name of ['drawArrays', 'drawElements', 'drawArraysInstanced', 'drawElementsInstanced', 'clear']) {
      const original = type.prototype[name];
      if (original) type.prototype[name] = function () { B.lastDraw = performance.now(); return original.apply(this, arguments); };
    }
  }
  new PerformanceObserver((list) => {
    for (const e of list.getEntries()) { B.longest = Math.max(B.longest, e.duration); B.blocked += Math.max(0, e.duration - 50); }
  }).observe({ type: 'longtask', buffered: true });

  // The clock of an interaction starts with the input event itself (its hardware time stamp).
  let armed = null, result = null;
  for (const type of ['keydown', 'pointerdown', 'beforeinput', 'wheel']) {
    window.addEventListener(type, (e) => { if (armed) { const go = armed; armed = null; go(Math.min(e.timeStamp, performance.now())); } }, true);
  }
  const QUIET = 220;   // shorter than half a caret blink (500 ms)
  /** Resolves with { ready, settled, … } once `test(state)` holds and a frame has been drawn since. */
  B.measure = (test, { timeout = 20000, start, shows } = {}) => new Promise((resolve, reject) => {
    const before = { requests: B.requests, waited: B.waited };
    B.longest = 0; B.blocked = 0;
    const run = (t0) => {
      let at = 0, ready = 0, first = 0, seen = 0, shown = 0;
      const tick = () => {
        const now = performance.now();
        if (now - t0 > timeout) return reject(new Error('timeout; state ' + JSON.stringify(window.szdictState && window.szdictState())));
        if (!first && B.lastDraw > t0) first = B.lastDraw;
        // A search shows its words first and adds the combinations group when that is ready: `shown` is the words' frame.
        if (shows && !shown) {
          if (!seen) { let state = null; try { state = window.szdictState(); } catch (e) { /* not started yet */ } if (state && shows(state)) seen = now; }
          else if (B.lastDraw >= seen) shown = B.lastDraw;
          else if (now - seen > 120) shown = seen;
        }
        if (!at) {
          let state = null;
          try { state = window.szdictState && window.szdictState(); } catch (e) { /* not started yet */ }
          if (state && test(state)) at = now;
        } else if (!ready && B.lastDraw >= at) ready = B.lastDraw;
        else if (!ready && now - at > 120) ready = at;   // it was on screen before the state was asked for
        if (ready && B.pending === 0 && now - Math.max(B.lastDraw, ready) > QUIET) {
          return resolve({ first: first - t0, shown: (shown && shown < ready ? shown : ready) - t0, ready: ready - t0, settled: Math.max(B.lastDraw, ready) - t0,
            requests: B.requests - before.requests, waited: B.waited - before.waited, longest: B.longest, blocked: B.blocked });
        }
        // A caret blink or an endless animation must not hold a finished step up for ever.
        if (ready && now - ready > 8000) {
          return resolve({ first: first - t0, shown: (shown && shown < ready ? shown : ready) - t0, ready: ready - t0, settled: null,
            requests: B.requests - before.requests, waited: B.waited - before.waited, longest: B.longest, blocked: B.blocked });
        }
        requestAnimationFrame(tick);
      };
      requestAnimationFrame(tick);
    };
    if (start !== undefined) run(start); else armed = run;
  });
  /** `arm` first, then the input, then `result`: an input event can overtake a script sent with it. */
  B.arm = (test, shows) => {
    result = B.measure(test, { shows }); result.catch(() => {});
    const mine = armed;   // the timer of an earlier step must not disarm this one: its clock would never start
    setTimeout(() => { if (armed === mine) armed = null; }, 20000);
    return true;
  };
  B.result = () => result;
  B.isArmed = () => armed !== null;
})();
