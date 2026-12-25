#!/usr/bin/env node
// node tree.mjs profile.cpuprofile [min ms] [--app]   — where the time went, top down; chains of single calls are folded
import fs from 'node:fs';
const [file, min = '8', appOnly] = process.argv.slice(2);
const p = JSON.parse(fs.readFileSync(file));
const nodes = new Map(p.nodes.map((n) => [n.id, { ...n, own: 0 }]));
p.samples.forEach((id, i) => { nodes.get(id).own += p.timeDeltas[i] / 1000; });
const label = (n) => n.callFrame.functionName || `(${n.callFrame.url.split('/').pop()}:${n.callFrame.lineNumber}:${n.callFrame.columnNumber})`;
const isApp = (l) => /szdict|hanzianimator|^\((idle|program|garbage collector)\)/.test(l);
/** Merges calls of one name under one parent; with --app only the project's own functions are shown. */
function merge(list) {
  const out = new Map();
  const add = (n) => {
    const l = label(n);
    if (appOnly && !isApp(l) && l !== '(root)') { const own = { name: '(libraries)', own: n.own, kids: [] }; push(own); (n.children || []).forEach((c) => add(nodes.get(c))); return; }
    push({ name: l, own: n.own, kids: n.children || [] });
  };
  const push = (x) => { const o = out.get(x.name) || { name: x.name, own: 0, kids: [] }; o.own += x.own; o.kids.push(...x.kids); out.set(x.name, o); };
  list.forEach((id) => add(nodes.get(id)));
  return [...out.values()].map((o) => { const kids = merge(o.kids); return { ...o, kids, total: o.own + kids.reduce((s, k) => s + k.total, 0) }; });
}
function print(list, depth) {
  for (const n of list.sort((a, b) => b.total - a.total)) {
    if (n.total < +min) continue;
    let x = n, name = [n.name.slice(0, 110)];
    while (x.kids.length && x.own < 1) { const big = x.kids.filter((k) => k.total >= +min); if (big.length !== 1 || big[0].total < x.total * 0.93) break; x = big[0]; name.push(x.name); }
    if (name.length > 3) name = [name[0], '…', name.at(-1).slice(0, 110)];
    console.log(`${n.total.toFixed(0).padStart(6)} ${x.own.toFixed(0).padStart(5)} ${'  '.repeat(depth)}${name.join(' > ')}`);
    print(x.kids, depth + 1);
  }
}
print(merge([p.nodes[0].id]), 0);
