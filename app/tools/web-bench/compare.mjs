#!/usr/bin/env node
// node compare.mjs before.json after.json   — medians side by side
import fs from 'node:fs';
const [a, b] = process.argv.slice(2, 4).map((f) => JSON.parse(fs.readFileSync(f)));
const n = (v) => (v === null || v === undefined ? '–' : String(Math.round(v))).padStart(6);
const pair = (x, y) => `${n(x)} →${n(y)} ${x > 0 && y !== null && y !== undefined ? ((y - x) / x * 100).toFixed(0).padStart(4) + '%' : '     '}`;
console.log(`${a.profile}: median ms`.padEnd(36) + ['shown', 'shown p95', 'ready', 'ready p95', 'settled', 'busy', 'requests'].map((h) => h.padStart(20)).join(''));
for (const r of b.rows) {
  const o = a.rows.find((x) => x.name === r.name) || {};
  const cells = 'ready' in r ? [[o.shown, r.shown], [o.shown95, r.shown95], [o.ready, r.ready], [o.ready95, r.ready95], [o.settled, r.settled], [o.busy, r.busy], [o.requests, r.requests]] : [[o.p50, r.p50], [o.p95, r.p95], [null, null], [null, null], [o.worst, r.worst], [o.busy, r.busy]];
  console.log(r.name.padEnd(36) + cells.map(([x, y]) => pair(x, y).padStart(20)).join(''));
}
