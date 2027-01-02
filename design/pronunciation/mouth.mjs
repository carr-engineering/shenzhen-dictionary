// A side view of the mouth that speaks pinyin. Everything is data: one list of points for each position, and positions in
// time for each sound. All positions have the same points, so any two can be blended. No library; draws SVG path strings,
// which Compose's canvas can draw as well. The face looks to the left, in a box of 400 x 380.

// ---------- positions ----------
/** The underside of the tongue, from the tip to the floor of the mouth, where a position does not say it. */
function underOf(p) { const [x, y] = p.tongue[0], J = p.jaw * 24; return [[x + 1, Math.min(y + 13, 266 + J)], [Math.max(x + 6, 138), Math.min(Math.max(y + 30, 246 + J * .6), 272 + J)], [Math.max(x + 10, 154), 268 + J * .8]]; }
// tongue: 9 points along its top, from the tip to the root. jaw: how far it is down (0 to 1). lips: how far apart (0 to 1).
// round: pushed forward (0 to 1). spread: smiling (front view only). velum: 1 = the soft palate hangs down, air goes through the nose.
const T = (...v) => { const p = []; for (let i = 0; i < v.length; i += 2) p.push([v[i], v[i + 1]]); return p; };
export const POSES = {
  rest: { tongue: T(128,222, 141,208, 160,199, 184,193, 210,191, 236,196, 260,212, 276,238, 284,272), jaw: .1, lips: 0, velum: 1 },
  // closed or nearly closed: consonants
  lipsShut: { tongue: T(130,228, 143,217, 162,209, 186,204, 211,203, 237,208, 260,222, 276,246, 284,276), jaw: .15, lips: 0 },
  lipTeeth: { tongue: T(130,228, 143,217, 162,209, 186,204, 211,203, 237,208, 260,222, 276,246, 284,276), jaw: .18, lips: .12, bite: 1 },
  ridge:    { tongue: T(131,195, 141,196, 156,198, 180,198, 207,199, 234,205, 259,219, 276,243, 284,274), jaw: .22, lips: .35 },
  side:     { tongue: T(131,195, 141,200, 157,206, 181,206, 208,204, 235,207, 259,220, 276,243, 284,274), jaw: .3, lips: .45 },
  teeth:    { tongue: T(120,212, 132,197, 148,195, 174,199, 204,203, 233,208, 258,221, 275,244, 284,274), jaw: .08, lips: .3, spread: .5 },
  teethGap: { tongue: T(122,216, 134,203, 149,199, 174,201, 204,204, 233,208, 258,221, 275,244, 284,274), jaw: .1, lips: .32, spread: .5 },
  behind:   { under: T(143,184, 143,206, 150,238), tongue: T(149,174, 158,181, 168,193, 186,199, 210,198, 236,203, 259,218, 276,243, 284,274), jaw: .16, lips: .35, round: .3 },
  behindGap:{ under: T(145,191, 144,211, 150,240), tongue: T(151,182, 160,188, 170,198, 188,202, 211,200, 236,204, 259,219, 276,243, 284,274), jaw: .18, lips: .38, round: .3 },
  bunched:  { tongue: T(147,204, 153,191, 168,179, 189,172, 212,179, 236,196, 258,217, 274,243, 283,274), jaw: .18, lips: .4, round: .3 },
  front:    { tongue: T(125,229, 133,209, 145,181, 166,165, 193,167, 224,184, 252,209, 273,240, 284,274), jaw: .1, lips: .3, spread: .8 },
  frontGap: { tongue: T(125,230, 134,212, 147,187, 167,171, 193,171, 224,186, 252,210, 273,240, 284,274), jaw: .12, lips: .34, spread: .8 },
  back:     { tongue: T(146,228, 157,214, 175,203, 199,191, 225,177, 252,167, 275,173, 290,206, 290,262), jaw: .22, lips: .4 },
  backGap:  { tongue: T(144,229, 156,216, 175,206, 199,196, 225,185, 252,177, 274,184, 288,213, 289,264), jaw: .28, lips: .45 },
  // open: vowels
  a:  { tongue: T(128,252, 143,247, 163,243, 187,236, 213,230, 240,230, 264,240, 281,260, 288,284), jaw: 1, lips: 1 },
  aFront: { tongue: T(127,249, 142,241, 161,233, 185,225, 211,222, 238,226, 262,239, 278,260, 286,284), jaw: .9, lips: .9 },
  aBack:  { tongue: T(138,254, 152,250, 171,246, 195,238, 221,230, 248,226, 272,234, 288,256, 291,284), jaw: .95, lips: .9 },
  o:  { tongue: T(144,240, 157,232, 176,225, 200,213, 226,201, 253,196, 275,206, 288,232, 289,270), jaw: .5, lips: .5, round: .7 },
  e:  { tongue: T(142,237, 156,227, 175,217, 199,206, 225,196, 251,193, 273,204, 287,231, 289,270), jaw: .42, lips: .5, spread: .3 },
  uh: { tongue: T(130,235, 144,224, 163,215, 187,209, 213,208, 239,213, 262,227, 278,250, 285,278), jaw: .4, lips: .5 },
  eh: { tongue: T(126,236, 138,219, 155,204, 179,195, 206,196, 234,206, 259,223, 276,247, 285,277), jaw: .5, lips: .6, spread: .5 },
  i:  { tongue: T(125,229, 134,211, 147,190, 168,175, 194,173, 225,186, 253,210, 273,240, 284,274), jaw: .12, lips: .35, spread: 1 },
  u:  { tongue: T(148,232, 160,221, 178,210, 201,197, 227,185, 253,180, 275,189, 288,217, 289,265), jaw: .16, lips: .2, round: 1 },
  v:  { tongue: T(125,229, 134,211, 147,190, 168,175, 194,173, 225,186, 253,210, 273,240, 284,274), jaw: .12, lips: .18, round: 1 },
  er: { tongue: T(153,206, 157,196, 170,187, 190,182, 213,189, 238,204, 260,223, 276,248, 285,277), jaw: .35, lips: .5, round: .15 },
  // the end of a syllable
  n:  { tongue: T(131,195, 141,197, 156,200, 180,201, 207,202, 234,207, 259,220, 276,243, 284,274), jaw: .24, lips: .4, velum: 1 },
  ng: { tongue: T(144,232, 156,220, 175,208, 199,195, 225,180, 252,170, 275,176, 290,208, 290,262), jaw: .32, lips: .5, velum: 1 },
};
POSES.m = { ...POSES.lipsShut, velum: 1 };
POSES.nStart = { ...POSES.ridge, velum: 1 };
for (const p of Object.values(POSES)) { p.round ??= 0; p.spread ??= 0; p.velum ??= 0; p.bite ??= 0; p.under ??= underOf(p); }

// ---------- sounds ----------
/** shut: the position before the release. go: the position while air rushes out. air: puff = a burst with a lot of breath, hiss = a narrow gap.
    voice: the voice is on from the start. at: where the air is squeezed. */
export const INITIAL = {
  b: { shut: "lipsShut", at: "lips" }, p: { shut: "lipsShut", at: "lips", air: "puff" }, m: { shut: "m", voice: 1 }, f: { go: "lipTeeth", at: "lips", air: "hiss" },
  d: { shut: "ridge", at: "ridge" }, t: { shut: "ridge", at: "ridge", air: "puff" }, n: { shut: "nStart", voice: 1 }, l: { shut: "side", voice: 1 },
  g: { shut: "back", at: "back" }, k: { shut: "back", at: "back", air: "puff" }, h: { go: "backGap", at: "back", air: "hiss" },
  j: { shut: "front", go: "frontGap", at: "front" }, q: { shut: "front", go: "frontGap", at: "front", air: "puff" }, x: { go: "frontGap", at: "front", air: "hiss" },
  zh: { shut: "behind", go: "behindGap", at: "behind" }, ch: { shut: "behind", go: "behindGap", at: "behind", air: "puff" }, sh: { go: "behindGap", at: "behind", air: "hiss" }, r: { shut: "bunched", voice: 1 },
  z: { shut: "teeth", go: "teethGap", at: "teeth" }, c: { shut: "teeth", go: "teethGap", at: "teeth", air: "puff" }, s: { go: "teethGap", at: "teeth", air: "hiss" },
};
/** Positions of a final, each with its place in time from 0 to 1. */
export const FINAL = {
  a: "a0 a1", o: "u0 o.2 o1", e: "e0 e1", eh: "eh0 eh1", ai: "aFront0 aFront.35 i1", ei: "eh0 eh.3 i1", ao: "aBack0 aBack.35 u1", ou: "o0 o.35 u1",
  an: "aFront0 aFront.5 n.8 n1", en: "uh0 uh.45 n.75 n1", ang: "aBack0 aBack.5 ng.8 ng1", eng: "e0 e.45 ng.75 ng1", er: "uh0 er.45 er1",
  i: "i0 i1", iz: "teethGap0 teethGap1", ir: "behindGap0 behindGap1", ia: "i0 i.12 a.5 a1", ie: "i0 i.15 eh.5 eh1", iao: "i0 i.1 aBack.45 u1", iu: "i0 i.12 o.5 u1",
  ian: "i0 i.15 eh.45 eh.6 n.85 n1", in: "i0 i.55 n.8 n1", iang: "i0 i.12 aBack.45 aBack.6 ng.85 ng1", ing: "i0 i.45 ng.8 ng1", iong: "v0 v.15 u.5 ng.8 ng1", io: "i0 i.15 o.5 o1",
  u: "u0 u1", ua: "u0 u.12 a.5 a1", uo: "u0 u.15 o.5 o1", uai: "u0 u.1 aFront.45 i1", ui: "u0 u.12 eh.5 i1", uan: "u0 u.1 aFront.45 aFront.6 n.85 n1", un: "u0 u.15 uh.45 n.8 n1",
  uang: "u0 u.1 aBack.45 aBack.6 ng.85 ng1", ueng: "u0 u.12 e.45 ng.8 ng1", ong: "u0 u.5 ng.8 ng1", v: "v0 v1", ve: "v0 v.15 eh.5 eh1", van: "v0 v.12 eh.45 eh.6 n.85 n1", vn: "v0 v.5 n.8 n1",
};
const track = s => FINAL[s].split(" ").map(p => { const m = /^([a-zA-Z]+?)([01]|\.\d+)$/.exec(p); return [m[1], +m[2]]; });

// ---------- time ----------
/** The tongue on its way to a vowel while the lips are still shut. It lies on the jaw, so it can only be as low as the jaw lets it: it goes down together with the jaw, not before it. */
function carried(vowel, jaw) {
  const up = Math.max(0, vowel.jaw - jaw) * 22, lift = ([x, y]) => [x, y - up * Math.max(.3, Math.min(1, (300 - x) / 60))], toRest = (p, q, t) => p.map((c, i) => [mix(c[0], q[i][0], t), mix(c[1], q[i][1], t)]);
  return { tongue: toRest(vowel.tongue.map(c => lift(c)), POSES.rest.tongue, .35), under: toRest(vowel.under.map(c => lift(c)), POSES.rest.under, .35) };
}
/** The positions of one recorded syllable. clip: [length, open, voice, end] in ms (timings.json): when sound starts, when the voice starts, when it stops. */
export function plan(ini, fin, clip) {
  const [length, open, voice, end] = clip, I = ini && INITIAL[ini], keys = [], last = Math.max(end, (voice ?? open) + 150);
  let v = Math.max(voice ?? open, open);
  if (I?.voice) v = open + Math.min(90, (last - open) * .2);
  const vowels = track(fin), first = vowels[0][0];
  if (I) {
    const shut = I.shut ?? I.go, before = open - 90, early = p => I.at === "lips" || I.shut === "m" ? { ...POSES[p], ...carried(POSES[first], POSES[p].jaw), round: POSES[first].round * .6 } : { ...POSES[p], round: Math.max(POSES[p].round, POSES[first].round * .7) };
    keys.push([before, early(shut)], [open, early(shut)]);
    if (I.voice) keys.push([v - 25, early(shut)]);          // m, n, l: closed for as long as the sound hums
    if (I.go && v - open > 45) keys.push([open + 25, early(I.go)], [v - 15, early(I.go)]);
    else if (I.air === "puff" && v - open > 45) keys.push([v - 10, blend(early(shut), POSES[first], .75)]);
  } else keys.push([open - 70, blend(POSES.rest, POSES[first], .8)]);
  const glide = I ? Math.min(105, (last - v) * .34) : 0;
  vowels.forEach(([p, t]) => keys.push([Math.round(v + glide + (last - v - glide) * t), POSES[p]]));
  const from = keys[0][0] - 210, till = last + 280;   // the mouth moves into place before the recording starts, and closes after it
  keys.unshift([from, POSES.rest]);
  keys.push([last + 10, keys.at(-1)[1]], [till, POSES.rest]);
  return { length, from, till, keys, air: I?.air ? { kind: I.air, at: I.at, from: open, till: Math.max(v, open + 40) } : null, voice: [I?.voice ? open : v, last] };
}
const ease = t => t * t * (3 - 2 * t), mix = (a, b, t) => a + (b - a) * t;
export function blend(a, b, t) {
  const o = { tongue: a.tongue.map((p, i) => [mix(p[0], b.tongue[i][0], t), mix(p[1], b.tongue[i][1], t)]), under: a.under.map((p, i) => [mix(p[0], b.under[i][0], t), mix(p[1], b.under[i][1], t)]) };
  for (const k of ["jaw", "lips", "round", "spread", "velum", "bite"]) o[k] = mix(a[k], b[k], t);
  return o;
}
const LINGER = 260;                                        // a puff is over in a tenth of a second: it stays in sight a little longer
// Every part has its own weight. The lips and the tip of the tongue are quick, the jaw is heavy and slow: it starts earlier and arrives later.
const SHAPE = ["jaw", "lips", "round", "spread", "velum", "bite"], flat = p => [...p.tongue.flat(), ...p.under.flat(), ...SHAPE.map(k => p[k])];
const SLOW = [...Array(24).fill(46), 66, 20, 45, 45, 40, 24], HANN = [[-.8, .1], [-.4, .24], [0, .32], [.4, .24], [.8, .1]], curves = new WeakMap();
/** One curve through all positions of each part: it does not stop at a position it only passes, and never swings past one. */
function curve(keys) {
  const K = keys.filter((k, i) => !i || k[0] > keys[i - 1][0]), t = K.map(k => k[0]), V = K.map(k => flat(k[1])), D = V.map(() => []);
  for (let c = 0; c < V[0].length; c++) for (let i = 0; i < t.length; i++) {
    if (!i || i === t.length - 1) { D[i][c] = 0; continue; }
    const h = t[i] - t[i - 1], g = t[i + 1] - t[i], a = (V[i][c] - V[i - 1][c]) / h, b = (V[i + 1][c] - V[i][c]) / g;
    D[i][c] = a * b <= 0 ? 0 : 3 * (h + g) / ((2 * g + h) / a + (g + 2 * h) / b);
  }
  return (ms, c) => {
    if (ms <= t[0]) return V[0][c]; if (ms >= t.at(-1)) return V.at(-1)[c];
    let i = 1; while (t[i] < ms) i++; const h = t[i] - t[i - 1], u = (ms - t[i - 1]) / h, w = u * u * (3 - 2 * u);
    return V[i - 1][c] * (1 - w) + V[i][c] * w + h * (u * (1 - u) ** 2 * D[i - 1][c] - u * u * (1 - u) * D[i][c]);
  };
}
/** What the mouth looks like at one moment, in ms. */
export function at(p, ms) {
  let f = curves.get(p.keys); if (!f) curves.set(p.keys, f = curve(p.keys));
  const v = SLOW.map((w, c) => HANN.reduce((s, [o, k]) => s + k * f(ms + o * w, c), 0)), pairs = (a, b) => Array.from({ length: (b - a) / 2 }, (_, i) => [v[a + i * 2], v[a + i * 2 + 1]]);
  const pose = { tongue: pairs(0, 18), under: pairs(18, 24), ...Object.fromEntries(SHAPE.map((k, i) => [k, v[24 + i]])) };
  return { ...pose, ms, voiced: ms >= p.voice[0] && ms <= p.voice[1], air: p.air && ms >= p.air.from && ms <= p.air.till + LINGER ? { ...p.air, t: (ms - p.air.from) / Math.max(140, p.air.till - p.air.from), left: Math.min(1, 1 - (ms - p.air.till) / LINGER) } : null };
}

// ---------- drawing ----------
const n = v => Math.round(v * 10) / 10;
/** A smooth line through points. */
export function smooth(pts, closed = false, move = true) {
  const P = i => closed ? pts[(i + pts.length) % pts.length] : pts[Math.max(0, Math.min(pts.length - 1, i))];
  let d = move ? `M${n(pts[0][0])} ${n(pts[0][1])}` : "";
  for (let i = 0; i < pts.length - (closed ? 0 : 1); i++) {
    const [a, b, c, e] = [P(i - 1), P(i), P(i + 1), P(i + 2)], k = 1 / 6;
    d += `C${n(b[0] + (c[0] - a[0]) * k)} ${n(b[1] + (c[1] - a[1]) * k)} ${n(c[0] - (e[0] - b[0]) * k)} ${n(c[1] - (e[1] - b[1]) * k)} ${n(c[0])} ${n(c[1])}`;
  }
  return d + (closed ? "Z" : "");
}
const PALATE = [[121,205],[127,193],[137,182],[152,170],[172,159],[198,152],[228,151],[250,155]];
/** The shapes of one position. Draw them in this order: skin, air, nose, palate, jaw, tongue, top, velum, teeth, lips, profile. */
export function shapes(p) {
  const J = p.jaw * 24, jx = p.jaw * 5, R = p.round * 13, gap = p.lips * 11 * (1 - p.bite), v = p.velum, shut = Math.max(0, 1 - p.lips * 12);
  const mid = 207 + J * .35, uy = mix(mid - gap * .5, 207, shut * .5), ly = mix(Math.max(mid + gap * .5, 211 + J * .9), uy, shut) - p.bite * (J + 4);       // where the lips part
  const up = [[80,176],[73 - R * .7, 184],[66 - R, 194 - p.lips * 2],[69 - R, uy - 2],[80 - R * .8, uy],[96 - R * .4, uy - 5],[108, 194]];
  const b = p.bite * 13, low = [[110 + jx, 224 + J * .9],[98 + jx - R * .4 + b * .4, ly + 5],[82 + jx * .6 - R * .8 + b, ly],[70 + jx * .6 - R + b, ly + 3],[67 + jx * .6 - R + b * .8, ly + 13],[76 + jx - R * .4, 234 + J],[84 + jx, 244 + J]];
  const chin = [[84 + jx, 244 + J],[77 + jx, 256 + J],[75 + jx, 272 + J],[86 + jx, 291 + J],[112 + jx, 303 + J * .9],[158, 313 + J * .7],[200, 330 + J * .3],[218, 352],[222, 380]];
  const face = "M130 0C124 26 114 44 109 62C105 78 106 90 101 102C91 120 62 142 50 153C44 160 48 170 60 171C69 171 77 170 80 176";
  const vel = [[240,141],[270, mix(148,154,v)],[mix(294,287,v), mix(154,182,v)],[mix(312,293,v), mix(146,205,v)],[mix(321,290,v), mix(150,214,v)],[mix(314,280,v), mix(166,202,v)],[mix(290,269,v), mix(173,182,v)],[262,167],[240,158]];
  return {
    skin: face + smooth(up, false, false) + "L112 172L250 172L322 172L322 380L400 380L400 0Z",
    air: `M100 ${n(uy)}L108 194L121 205` + smooth(PALATE, false, false) + `L322 150L322 380L272 380L264 326L190 ${n(306 + J * .7)}L${n(134 + jx)} ${n(284 + J)}L${n(112 + jx)} ${n(262 + J)}L${n(100 + jx)} ${n(ly + 6)}Z`,
    nose: `M79 173C83 160 98 146 112 132C130 108 188 97 246 100C292 102 322 112 322 138L322 152L312 148C296 146 272 141 246 137C206 131 160 137 132 153C114 164 100 172 95 175Z`,
    palate: "M99 188C98 180 104 172 114 166C134 150 164 141 200 138C224 137 242 139 250 142L250 155" + smooth([...PALATE].reverse(), false, false) + "C118 203 113 197 108 198C102 199 99 194 99 188Z",
    jaw: smooth(low) + smooth(chin, false, false) + `L278 380C282 340 292 322 286 300L262 306L170 ${n(290 + J * .7)}L${n(140 + jx)} ${n(268 + J)}L${n(124 + jx)} ${n(248 + J)}Z`,
    toothUp: "M101 186C98 198 97 209 98 216C99 223 107 223 110 216C114 208 117 198 118 188Z",
    toothLow: `M${n(108 + jx)} ${n(252 + J)}C${n(105 + jx)} ${n(242 + J)} ${n(104 + jx)} ${n(233 + J)} ${n(106 + jx)} ${n(226 + J)}C${n(108 + jx)} ${n(220 + J)} ${n(115 + jx)} ${n(220 + J)} ${n(117 + jx)} ${n(226 + J)}C${n(120 + jx)} ${n(234 + J)} ${n(122 + jx)} ${n(243 + J)} ${n(122 + jx)} ${n(252 + J)}Z`,
    gumLow: `M${n(101 + jx)} ${n(243 + J)}C${n(106 + jx)} ${n(238 + J)} ${n(112 + jx)} ${n(243 + J)} ${n(117 + jx)} ${n(240 + J)}C${n(127 + jx)} ${n(236 + J)} ${n(133 + jx)} ${n(246 + J)} ${n(138 + jx)} ${n(258 + J)}C${n(144 + jx)} ${n(272 + J)} ${n(120 + jx)} ${n(274 + J)} ${n(108 + jx)} ${n(266 + J)}C${n(100 + jx)} ${n(260 + J)} ${n(98 + jx)} ${n(250 + J)} ${n(101 + jx)} ${n(243 + J)}Z`,
    tongue: smooth([...p.tongue, [285, 300], [268, 314], [222, 312], [180, 297 + J * .4], ...p.under.slice().reverse()], true),
    top: smooth(p.tongue), velum: smooth(vel, true),
    lipUp: smooth([[78,186],...up.slice(2, 6),[98,196],[86,190]], true), lipLow: smooth([...low.slice(1, 5),[78 + jx - R * .4, 227 + J * .95],[90 + jx, 222 + J * .9]], true),
    profile: face + smooth(up.slice(0, 3), false, false), chin: smooth(low.slice(4)) + smooth(chin, false, false),
    mouth: [70 - R, (uy + ly) / 2],
  };
}
/** The lips from the front, in a box of 120 x 80: the only place where smiling and rounding can be told apart. */
export function lipsFront(p) {
  const w = 34 + p.spread * 10 - p.round * 17, gap = p.lips * 17 * (1 - p.bite) * (1 - p.round * .35), up = 9 + p.round * 3, low = 11 + p.round * 3, x = 60, y = 38, c = a => n(a);
  const out = `M${c(x - w)} ${y}C${c(x - w * .6)} ${c(y - gap * .5 - up)} ${c(x - w * .25)} ${c(y - gap * .5 - up - 4)} ${x} ${c(y - gap * .5 - up)}C${c(x + w * .25)} ${c(y - gap * .5 - up - 4)} ${c(x + w * .6)} ${c(y - gap * .5 - up)} ${c(x + w)} ${y}C${c(x + w * .55)} ${c(y + gap * .8 + low + 2)} ${c(x - w * .55)} ${c(y + gap * .8 + low + 2)} ${c(x - w)} ${y}Z`;
  const q = w * .8, hole = `M${c(x - q)} ${y}C${c(x - q * .5)} ${c(y - gap * .62)} ${c(x + q * .5)} ${c(y - gap * .62)} ${c(x + q)} ${y}C${c(x + q * .5)} ${c(y + gap)} ${c(x - q * .5)} ${c(y + gap)} ${c(x - q)} ${y}Z`;
  return { out, hole };
}
export const PLACE = { lips: [84, 208], teeth: [122, 206], ridge: [130, 192], behind: [150, 178], front: [160, 172], back: [254, 172] };

// ---------- air ----------
const level = (pts, x) => { let i = pts.findIndex((q, k) => k && Math.min(q[0], pts[k - 1][0]) <= x && Math.max(q[0], pts[k - 1][0]) >= x); if (i < 0) return pts[x < pts[0][0] ? 0 : pts.length - 1][1]; const [a, b] = [pts[i - 1], pts[i]]; return mix(a[1], b[1], (x - a[0]) / ((b[0] - a[0]) || 1)); };
/** A piece of a line of points, from one share of its length to another. */
export function piece(pts, from, to) {
  const at = [0]; for (let i = 1; i < pts.length; i++) at.push(at[i - 1] + Math.hypot(pts[i][0] - pts[i - 1][0], pts[i][1] - pts[i - 1][1]));
  const L = at.at(-1), a = Math.max(0, from) * L, b = Math.min(1, to) * L, on = v => { let i = at.findIndex(q => q >= v); if (i < 1) i = 1; const t = (v - at[i - 1]) / ((at[i] - at[i - 1]) || 1); return [mix(pts[i - 1][0], pts[i][0], t), mix(pts[i - 1][1], pts[i][1], t)]; };
  if (b - a < 1) return ""; return smooth([on(a), ...pts.filter((_, i) => at[i] > a + 2 && at[i] < b - 2), on(b)]);
}
/** The way of the air through the mouth, between the tongue and the palate, as far as the teeth. */
export function wayOut(p) {
  const way = [[299, 330], [299, 270], [297, 222]];
  for (let x = 282; x >= 134; x -= 12) { const roof = x > 250 ? 160 : level(PALATE, x), floor = level(p.tongue, x); way.push([x, x > 268 ? 188 : Math.min((roof + floor) / 2, roof + 22)]); }
  return way;
}
export const NOSE = [[299, 330], [300, 260], [306, 190], [304, 140], [270, 121], [210, 115], [150, 122], [112, 144], [88, 164], [72, 180], [52, 198], [26, 210]];
/** A breath that curls at its end: dir -1 upwards, 1 downwards, 0 straight. */
function gust([x, y], length, dir, spread) {
  const pts = []; for (let i = 0; i <= 10; i++) { const t = i / 10; pts.push([x - length * t, y + dir * spread * Math.sin(t * Math.PI / 2) + Math.sin(t * 6) * 1.500]); }
  if (dir) { const R = 11, [ex, ey] = pts.at(-1); for (let a = 0.35; a <= 4.6; a += .35) { const k = R * (1 - a / 11); pts.push([ex - Math.sin(a) * k, ey + dir * (R - Math.cos(a) * k)]); } }
  return pts;
}
/** The air as lines: { d, w, o, inside }. A puff bursts out and curls away, a hiss streams, and m, n, ng go through the nose. */
export function breath(p, nose = NOSE) {
  const out = [], flow = (way, t, o) => { for (let i = 0; i < 9; i++) { const s = ((t + i / 9) % 1 + 1) % 1; out.push({ d: piece(way, s - .035, s + .02), w: 4.500, o: n(o * Math.min(1, s * 6, (1 - s) * 8)), inside: true, nose: way === nose }); } };
  if (p.air) {
    const { t, left, kind } = p.air, m = shapes(p).mouth, from = [m[0] - 9, m[1]], puff = kind === "puff", k = Math.max(0, left);
    if (t < 1.1) flow(wayOut(p), p.ms / (puff ? 260 : 420), .95 * k);
    const head = Math.min(1, puff ? t * 2.6 : t * 3), tail = puff ? Math.max(0, 1 - k) * .75 : 0;
    const lines = puff ? [[96, -1, 20, 7], [112, 0, 0, 7.500], [90, 1, 22, 7]] : [[44, -.0, 0, 4], [54, 0, 0, 4], [42, 0, 0, 4]];
    lines.forEach(([len, dir, spread, w], i) => { const line = puff ? gust([from[0], from[1] + (i - 1) * 6], len, dir, spread) : Array.from({ length: 12 }, (_, j) => [from[0] - len * j / 11, from[1] + (i - 1) * (5 + j * .5) + Math.sin(j * .9 - p.ms / 38 + i) * 1.800]); out.push({ d: piece(line, tail, head), w, o: n(Math.min(1, k * 1.300)) }); });
  }
  if (p.voiced && p.velum > .4) flow(nose, p.ms / 520, Math.min(1, (p.velum - .4) * 3));
  return out.filter(q => q.d && q.o > 0);
}

// ---------- the picture ----------
/** Everything there is to draw, in order: [colour name, path, width of the line or 0 for a filled shape, opacity]. */
export function picture(p, air = true) {
  const s = shapes(p), out = [["body", s.skin, 0, 1], ["inside", s.air, 0, 1], ["nose", s.nose, 0, 1], ["tooth", s.toothUp, 0, 1], ["rim", s.toothUp, 1.300, 1], ["gum", s.palate, 0, 1], ["body", s.jaw, 0, 1], ["tooth", s.toothLow, 0, 1], ["rim", s.toothLow, 1.300, 1], ["gum", s.gumLow, 0, 1], ["tongue", s.tongue, 0, 1], ["edge", s.top, 3, 1], ["palate", s.velum, 0, 1], ["lip", s.lipUp, 0, 1], ["lip", s.lipLow, 0, 1], ["line", s.profile, 2.200, 1], ["line", s.chin, 2.200, 1]];
  if (air) for (const b of breath(p)) out.push([b.inside && !b.nose ? "stream" : "breath", b.d, b.w, b.o]);
  return out.filter(l => l[1]);
}
