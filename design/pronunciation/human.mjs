// The mouth drawn closer to a person (round 5). Two kinds of things are drawn, and they must not be mixed up: what is cut through
// the middle (lips, front teeth, palate, tongue, chin) and what lies behind the cut (the other half of the teeth, which curves away
// from the eye, and the vault of the palate above it). Every shape is closed and runs on under the next one, so no end or corner
// is ever in sight. Positions and their timing still come from mouth.mjs.
// usage: node human.mjs > human.html   (every colour set in a few positions, the drawing of round 3 first)
import { smooth, breath, POSES, plan, at } from "./mouth.mjs";
const r = v => Math.round(v * 10) / 10, mix = (a, b, t) => a + (b - a) * t;
const OPEN = 15;                                            // how far the jaw goes down; it was 24
/** The same position with the jaw less far down: the tongue comes up with it. */
export function nearer(p) {
  const up = p.jaw * 9, lift = ([x, y]) => [x, y - up * Math.max(0, Math.min(1, (y - 175) / 45))];
  return { ...p, tongue: p.tongue.map(lift), under: p.under.map(([x, y]) => [x, y - up - 3]) };
}
/** Points close together along the curve that smooth() draws. */
function dense(pts, k = 8) {
  const P = i => pts[Math.max(0, Math.min(pts.length - 1, i))], out = [];
  for (let i = 0; i < pts.length - 1; i++) for (let j = 0; j < k; j++) { const t = j / k, [a, b, c, d] = [P(i - 1), P(i), P(i + 1), P(i + 2)]; out.push([0, 1].map(q => .5 * (2 * b[q] + (c[q] - a[q]) * t + (2 * a[q] - 5 * b[q] + 4 * c[q] - d[q]) * t * t + (3 * b[q] - a[q] - 3 * c[q] + d[q]) * t ** 3))); }
  return [...out, pts.at(-1)];
}
/** A band along one side of a line, thin at both ends. from: how far inside the line it starts. */
function band(pts, thick, from = 0, full = .6) {
  const q = dense(pts), side = k => q.map((c, i) => { const a = q[Math.max(0, i - 1)], b = q[Math.min(q.length - 1, i + 1)], l = Math.hypot(b[0] - a[0], b[1] - a[1]) || 1, s = i / (q.length - 1), w = from + k * thick * Math.sin(Math.PI * s) ** full; return [c[0] - (b[1] - a[1]) / l * w, c[1] + (b[0] - a[0]) / l * w]; });
  return "M" + [...side(0), ...side(1).reverse()].map(([x, y]) => `${r(x)} ${r(y)}`).join("L") + "Z";
}
/** A line as a pen draws it: it grows out of nothing and thins out to nothing. a, b: how much of its length that takes at the start and at the end. */
function pen(pts, w, a, b) {
  const q = dense(pts), len = q.map(() => 0); for (let i = 1; i < q.length; i++) len[i] = len[i - 1] + Math.hypot(q[i][0] - q[i - 1][0], q[i][1] - q[i - 1][1]);
  const ease = t => { const u = Math.max(0, Math.min(1, t)); return u * u * (3 - 2 * u); }, all = len.at(-1) || 1;
  const side = k => q.map((c, i) => { const p = q[Math.max(0, i - 1)], n = q[Math.min(q.length - 1, i + 1)], l = Math.hypot(n[0] - p[0], n[1] - p[1]) || 1, s = len[i] / all, h = k * w / 2 * (a ? ease(s / a) : 1) * (b ? ease((1 - s) / b) : 1); return [c[0] - (n[1] - p[1]) / l * h, c[1] + (n[0] - p[0]) / l * h]; });
  return "M" + [...side(1), ...side(-1).reverse()].map(([x, y]) => `${Math.round(x * 100) / 100} ${Math.round(y * 100) / 100}`).join("L") + "Z";
}

// ---------- the other half of the teeth ----------
// In mm: where each tooth starts and ends along the cut, how far it is from the eye, and how high its crown is.
const ARCH = [["cut", 0, 3.400, 4, 9.500], ["flat", 3.200, 8.400, 11, 8.800], ["point", 8.300, 15.200, 15.500, 9.600], ["one", 15.200, 21.800, 19.500, 7.800], ["one", 21.900, 28.200, 22.500, 7.200], ["two", 28.400, 38.600, 26, 6.700], ["two", 38.900, 48.400, 29.500, 6.100]];
const MM = 2.350, far = z => 1 / (1 + z / 125);             // things further away are smaller
/** One row, from the back to the front: [path of the crown, path of its shaded side, how far back from 0 to 1]. way: 1 for the upper teeth, -1 for the lower ones. */
function row(x0, bite, way, drop = () => 0) {
  const out = [], margin = [];
  for (const [kind, a, b, z, high] of ARCH.slice(1)) {
    const s = far(z), X = mm => 190 + (x0 + mm * MM - 190) * mix(1, s, .35), l = X(a), q = X(b), w = q - l, y = k => r(bite + drop((l + q) / 2) - way * high * MM * s * k), c = k => l + w * k;
    const edge = { flat: [[.9, .1], [.66, 0], [.3, 0], [.08, .1]], point: [[.9, .24], [.62, .05], [.46, 0], [.3, .05], [.07, .22]], one: [[.92, .2], [.68, .02], [.42, 0], [.1, .18]], two: [[.95, .2], [.8, .02], [.64, .03], [.51, .16], [.37, .02], [.2, 0], [.04, .18]] }[kind];
    const neck = kind === "two" ? .070 : .1, pts = [[c(neck), y(.96)], [c(.5), y(1.160)], [c(1 - neck), y(.96)], [c(1.010), y(.55)], ...edge.map(([u, v]) => [c(u), y(v)]), [c(-.010), y(.55)]];
    out.unshift([smooth(pts, true), band([[c(1 - neck), y(1)], [c(1.010), y(.55)], [c(edge[0][0]), y(edge[0][1])]], w * .24 * 1), (z - 11) / 18.500, kind]);
    margin.push([c(.02), y(.9)], [c(.5), y(1.060)]); if (z < 12) margin.unshift([c(-1), y(1)]); if (z > 29) margin.push([c(1), y(.92)]);
  }
  return { teeth: out, margin };
}

/** Lips and chin, each as one line that starts and ends out of sight behind the teeth. */
function face(p) {
  const J = p.jaw * OPEN, jx = p.jaw * 3, R = p.round * 12, gap = p.lips * 10 * (1 - p.bite), shut = Math.max(0, 1 - p.lips * 12);
  const mid = 207 + J * .4, uy = mix(mid - gap * .5, 207.5, shut * .5), ly = mix(Math.max(mid + gap * .5, 210 + J * .85), uy, shut) - p.bite * (J + 3), b = p.bite * 11;
  const up = [[80, 171], [78.500 - R * .25, 178], [74.500 - R * .65, 186 - p.lips], [68.500 - R, uy - 11], [66.500 - R, uy - 5.500], [70.500 - R * .9, uy - 1], [80 - R * .6, uy - .2], [91 - R * .2, uy - 4], [100, 196], [106, 184]];
  const low = [[108 + jx, 228 + J], [100 + jx, ly + 12 + b * .1], [90 + jx - R * .3 + b * .5, ly + 3.500], [79 + jx * .7 - R * .8 + b, ly + .2], [71 + jx * .6 - R + b, ly + 2.500], [68.500 + jx * .6 - R + b * .8, ly + 8.500], [73 + jx * .8 - R * .7 + b * .4, ly + 16], [80 + jx * .9 - R * .2, ly + 23]];
  const chin = [[82 + jx, 243 + J * .97], [78 + jx, 255 + J], [77 + jx, 270 + J], [86 + jx, 287 + J], [110 + jx, 300 + J * .9], [152, 310 + J * .7], [190, 323 + J * .4], [212, 346], [220, 380]];
  return { J, jx, R, b, uy, ly, up, low, chin };
}
const HEAD = [[104, 20], [103, 48], [98.500, 77], [88, 104], [73, 125], [61, 139], [55.500, 150], [57, 161], [65, 166.500], [74, 167]];
const NOSTRIL = [[299, 330], [300, 260], [306, 190], [304, 140], [270, 117], [210, 114], [150, 120], [112, 137], [86, 153], [68, 168], [52, 184], [34, 196], [14, 206]];
/** Everything to draw, in order: [colour name, path, width of the line or 0 for a filled shape, opacity]. */
export function human(pose, air = true) {
  const p = nearer(pose), f = face(p), { J, jx } = f, v = p.velum, out = [], add = (...l) => out.push(...l), drop = x => J * (1 - (x - 105) / 430);
  // the roof of the mouth in one piece: gum, hard palate and the soft palate at its end, which moves
  const roof = [[97, 193], [99, 184], [110, 172], [131, 157], [161, 145], [200, 138.500], [240, 139], [270, mix(146, 152, v)], [mix(294, 288, v), mix(152, 180, v)], [mix(312, 293, v), mix(147, 204, v)], [mix(319, 289, v), mix(153, 213, v)], [mix(311, 279, v), mix(166, 200, v)], [mix(289, 267, v), mix(172, 180, v)], [263, 165], [240, 156], [212, 151.500], [186, 154.500], [163, 163], [146, 175], [135, 188], [126, 196.500], [117, 198], [109, 195], [102, 197]];
  const U = row(103, 214, 1), D = row(106 + jx, 212.500, -1, drop), last = U.margin.at(-1), low = D.margin.at(-1);
  const collar = (m, k) => smooth([...m, ...m.slice().reverse().map(([x, y], i) => [x - (i ? 0 : 2), y - k * Math.min(1, .6 + i / 6)])], true);
  const vault = smooth([[112, 190], [135, 165], [180, 146], [235, 148], [262, 160], [258, 184], [240, 200], ...U.margin.slice().reverse()], true);
  // behind the last teeth the cheek runs down from the upper to the lower gum
  const cheek = smooth([[last[0] + 1, last[1] - 9], [last[0] + 15, last[1] - 15], [244, 176], [251, 160], [266, 158], [269, 184], [268, 214], [262, 250], [240, 276], [205, low[1] + 14], [low[0] - 6, low[1]], [226, mix(last[1], low[1], .62)], [226, mix(last[1], low[1], .38)], [last[0] - 4, last[1]]], true);
  const mouth = smooth([[104, 200], [112, 180], [140, 158], [190, 142], [244, 146], [264, 158], [273, 182], [278, 210], [282, 250], [280, 310], [200, 312], [134 + jx, 276 + J], [110 + jx, 236 + J], [102 + jx * .5, 214 + J * .5]], true);
  const nose = smooth([[67, 164], [72, 155], [86, 142], [106, 126], [132, 110], [166, 101], [206, 98], [248, 99], [286, 102], [311, 109], [323, 124], [326, 150], [325, 200], [323, 260], [322, 400], [268, 400], [262, 250], [258, 160], [247, 147], [239, 136], [224, 132], [200, 131], [164, 137], [132, 148], [108, 157], [90, 163], [77, 165.500]], true);
  // between the lips the eye sees the other half of the lips, which goes back to the corner of the mouth
  const { uy, ly } = f, mid = (uy + ly) / 2, far_ = smooth([[74 - f.R * .8, uy - 4], [79 - f.R * .7 + jx * .3, mid], [75 - f.R * .8 + jx, ly + 5], [92 + jx, ly + 13], [104 + jx, 236 + J], [112 + jx, 228 + J], [115 + jx * .5, mid], [111, 196], [100, 189]], true);
  const toothUp = "M101.500 188C98 196 96.500 205 97.500 211.500C98.500 217 103.500 217.500 106.500 212.500C110 206 114 199 115.500 188Z";
  const t = (x, y) => `${r(x + jx)} ${r(y + J)}`, toothLow = `M${t(105, 252)}C${t(102, 241)} ${t(101.500, 229)} ${t(103, 219.500)}C${t(104.500, 214)} ${t(109, 214)} ${t(111.500, 219.500)}C${t(115, 229)} ${t(118.500, 240)} ${t(121, 252)}Z`;
  // gum and floor of the mouth in one piece, which runs on under the tongue
  const floor = smooth([[98 + jx, 250 + J], [100.500 + jx, 241 + J], [108 + jx, 239.500 + J], [117 + jx, 237 + J], [127 + jx, 243 + J], [137 + jx, 257 + J], [153 + jx, 268 + J * .9], [182, 276 + J * .7], [226, 290], [250, 306], [214, 308 + J * .2], [176, 300 + J * .5], [140 + jx, 288 + J], [114 + jx, 274 + J], [102 + jx, 262 + J]], true);
  const lowGum = smooth([...D.margin, [235, 262], [150, 276 + J], [110 + jx, 254 + J]], true);
  const [tx, ty] = p.tongue[0], under = p.under.map(([x, y], i) => i ? [x, y] : [x + 1, Math.min(y, ty + 10)]);
  // a round tip
  const [t1x, t1y] = p.tongue[1], tl = Math.hypot(tx - t1x, ty - t1y) || 1, [dx, dy] = [(tx - t1x) / tl, (ty - t1y) / tl], [wx, wy] = [dy, .8 - dx].map((q, i, l) => q / Math.hypot(...l)), at_ = (along, down) => [tx - dx * along + wx * down, ty - dy * along + wy * down], near = Math.min(5.5, tl * .48), tip = [at_(.4, near * 1.800), at_(near * .35, near * .65), at_(near * 1.200, .1)], top = [...tip, ...p.tongue.slice(1)];
  { const q = at_(3.500, 14); under[0] = under[0].map((c, i) => mix(c, q[i], .7)); under[1] = under[1].map((c, i) => mix(c, (under[0][i] + under[2][i]) / 2, .6)); }
  const tongue = smooth([...top, [289, 302], [290, 400], [244, 400], [228, 334], [204, 306 + J * .2], [177, 288 + J * .5], ...under.slice().reverse()], true);
  const chin = smooth([...f.low, ...f.chin]) + `L300 420L288 330L244 298C206 ${r(292 + J * .3)} ${r(140 + jx)} ${r(276 + J)} ${r(112 + jx)} ${r(256 + J)}Z`;
  const upLip = [...f.up.slice(3, 8), [90 - f.R * .3, uy - 8], [82 - f.R * .5, uy - 13]], lowLip = [...f.low.slice(2, 7), [84 + jx - f.R * .4 + f.b * .3, ly + 16], [91 + jx - f.R * .3 + f.b * .4, ly + 10]];
  add(["skin", smooth(HEAD) + smooth([HEAD.at(-1), ...f.up.slice(0, 2)], false, false) + "L112 190L322 190L322 420L440 420L440 20Z", 0, 1], ["throat", nose, 0, 1], ["dark", mouth, 0, 1], ["lipFar", far_, 0, 1], ["vault", vault, 0, 1], ["cheek", cheek, 0, 1]);
  const teeth = R => { for (const [d, side, z] of R) { const k = Math.max(0, Math.min(5, Math.round(z * 5))); add(["gap", d, 1, 1], ["t" + k, d, 0, 1], ["s" + k, side, 0, 1]); } };
  teeth(U.teeth); add(["collar", collar(U.margin, 7), 0, 1], ["vaultLow", lowGum, 0, 1]); teeth(D.teeth); add(["collar", collar(D.margin, -7), 0, 1]);
  add(["skin", smooth(f.up) + "L108 172L82 170Z", 0, 1], ["skin", chin, 0, 1], ["lip", smooth(upLip, true), 0, 1], ["lip", smooth(lowLip, true), 0, 1],
    ["line", pen([...HEAD, ...f.up.slice(0, 9)], 2, 0, .070), 0, 1], ["line", pen([...f.low.slice(1), ...f.chin], 2, .1, 0), 0, 1],
    ["tooth", toothUp, 0, 1], ["gum", smooth(roof, true), 0, 1], ["tooth", toothLow, 0, 1], ["gum", floor, 0, 1],
    ["tongue", tongue, 0, 1], ["shine", band(p.tongue.slice(1, 8), 6, 4.500), 0, .6], ["top", pen([under[0], ...top], 3, .3, .4), 0, 1]);
  if (air) for (const b of breath(p, NOSTRIL)) out.push([b.inside && !(b.nose && +/M(-?[\d.]+)/.exec(b.d)[1] < 78) ? "stream" : "breath", b.d, b.w, b.o]);
  return out.filter(l => l[1]);
}
/** What a view shows: nose to chin and the throat, with room for the air in front. */
export const BOX = "-66 72 416 260";
const hex = c => [1, 3, 5].map(i => parseInt(c.slice(i, i + 2), 16)), blendHex = (a, b, t) => "#" + hex(a).map((v, i) => Math.round(mix(v, hex(b)[i], t)).toString(16).padStart(2, "0")).join("");
/** The teeth get darker towards the back of the mouth, and each has a side in the shade. */
const withTeeth = s => ({ ...s, ...Object.fromEntries([0, 1, 2, 3, 4, 5].flatMap(k => [["t" + k, blendHex(s.near, s.dark, .050 + k * .065)], ["s" + k, blendHex(s.near, s.dark, .150 + k * .070)]])), gap: blendHex(s.vault, s.dark, .45), collar: blendHex(s.vault, s.gum, .45), cheek: blendHex(s.vault, s.dark, .4), lipFar: blendHex(s.lip, s.dark, .35) });
export const SETS = {
  /** Warm, as in the picture the user sent. */
  warm: withTeeth({ line: "#B0714F", top: "#AE4247", skin: "#F4C9A8", throat: "#A65B52", dark: "#5E2629", vault: "#B9625D", vaultLow: "#B9625D", near: "#FBF4E8", tooth: "#FFFFFF", gum: "#E08F84", tongue: "#DD6B69", shine: "#F09C97", lip: "#CC6660", stream: "#CDE9FF", breath: "#2F7DC0", ground: "#DCEBF2" }),
  /** The same drawing without a skin colour. */
  paper: withTeeth({ line: "#8C806B", top: "#8F3F33", skin: "#DCD2C0", throat: "#9C8175", dark: "#4F322D", vault: "#A06B60", vaultLow: "#A06B60", near: "#F8F3E9", tooth: "#FFFFFF", gum: "#CFA497", tongue: "#C66F60", shine: "#E0A093", lip: "#B5695C", stream: "#CDE9FF", breath: "#2F7DC0", ground: "#F6F2EA" }),
  /** For a dark page. */
  night: withTeeth({ line: "#A98F7C", top: "#EFA095", skin: "#5E4D41", throat: "#3A2422", dark: "#1A0D0C", vault: "#6E3D39", vaultLow: "#6E3D39", near: "#DDD4C5", tooth: "#F5EFE4", gum: "#96625A", tongue: "#C7605C", shine: "#E39A92", lip: "#B0605A", stream: "#9CCBEE", breath: "#7DB6E6", ground: "#211C16" }),
};
export const svg = (p, L, attrs = `viewBox="${BOX}"`, extra = "", air = true) => `<svg ${attrs}>${human(p, air).map(([c, d, w, o]) => `<path d="${d}" ${w ? `fill="none" stroke="${L[c]}" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round"` : `fill="${L[c]}"`}${o < 1 ? ` opacity="${o}"` : ""}></path>`).join("")}${extra}</svg>`;
if (globalThis.process?.argv[1]?.endsWith("human.mjs")) {
  const { readFileSync } = await import("node:fs"), { asSvg, LOOKS } = await import("./styles.mjs"), T = JSON.parse(readFileSync(new URL("timings.json", import.meta.url)));
  const show = [["ü", at(plan("n", "v", T.nv3), T.nv3[3] - 200)], ["a", at(plan("m", "a", T.ma3), T.ma3[3] - 180)], ["m", at(plan("m", "a", T.ma3), T.ma3[1] + 30)], ["q", at(plan("q", "i", T.qi1), 140)], ["sh", at(plan("sh", "ir", T.shi4), T.shi4[1] + 90)], ["f", POSES.lipTeeth], ["ou", POSES.o]];
  const cell = (b, g) => `<div style="background:${g}">${b}</div>`;
  console.log(`<!doctype html><meta charset="utf-8"><body style="margin:0;background:#888;font:13px system-ui"><div style="display:grid;grid-template-columns:repeat(${show.length},1fr);gap:6px;padding:6px">${show.map(([, p]) => cell(asSvg("plain", p, LOOKS.plain, `viewBox="${BOX}" style="display:block;width:100%"`), LOOKS.plain.back)).join("")}${Object.values(SETS).flatMap(L => show.map(([, p]) => cell(svg(p, L, `viewBox="${BOX}" style="display:block;width:100%"`), L.ground))).join("")}</div>`);
}
