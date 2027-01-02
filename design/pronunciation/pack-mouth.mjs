// The data half of mouth.mjs and the layout of the chart, for app/tools/pronunciation-data.py.
import { POSES, INITIAL, FINAL } from "./mouth.mjs";
const round = v => Math.round(v * 10) / 10;
const poses = Object.fromEntries(Object.entries(POSES).map(([k, p]) => [k, { tongue: p.tongue.flat().map(round), under: p.under.flat().map(round), shape: [p.jaw, p.lips, p.round, p.spread, p.velum, p.bite] }]));
const rows = ["", "b", "p", "m", "f", "d", "t", "n", "l", "g", "k", "h", "j", "q", "x", "zh", "ch", "sh", "r", "z", "c", "s"];
const groups = { "a o e": "a o e ai ei ao ou an en ang eng ong er".split(" "), i: "i ia ie iao iu ian in iang ing iong".split(" "), u: "u ua uo uai ui uan un uang ueng".split(" "), "ü": "v ve van vn".split(" ") };
console.log(JSON.stringify({ rows, groups, poses, initials: INITIAL, finals: FINAL }));
