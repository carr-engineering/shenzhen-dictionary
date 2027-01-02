// The mouth drawn closer to a person (round 4): the teeth nearly meet, the back teeth are seen behind the tongue, the lips are
// shapes instead of lines, and the jaw opens about half as far. Positions and their timing still come from mouth.mjs.
// usage: node human.mjs > human.html   (every colour set in a few positions, the drawing of round 3 first)
import { smooth, breath, POSES, plan, at } from "./mouth.mjs";
const r = v => Math.round(v * 10) / 10, mix = (a, b, t) => a + (b - a) * t;
const OPEN = 15;                                            // how far the jaw goes down; it was 24
/** The same position with the jaw less far down: the tongue comes up with it. */
export function nearer(p) {
  const up = p.jaw * 9, lift = ([x, y]) => [x, y - up * Math.max(0, Math.min(1, (y - 175) / 45))];
  return { ...p, tongue: p.tongue.map(lift), under: p.under.map(([x, y]) => [x, y - up - 3]) };
}
const rr = (x, y, w, h, top, bottom) => {                    // a tooth: rounder at the chewing end
  const [a, b] = [Math.min(top, w / 2), Math.min(bottom, w / 2)];
  return `M${r(x + a)} ${r(y)}L${r(x + w - a)} ${r(y)}Q${r(x + w)} ${r(y)} ${r(x + w)} ${r(y + a)}L${r(x + w)} ${r(y + h - b)}Q${r(x + w)} ${r(y + h)} ${r(x + w - b)} ${r(y + h)}L${r(x + b)} ${r(y + h)}Q${r(x)} ${r(y + h)} ${r(x)} ${r(y + h - b)}L${r(x)} ${r(y + a)}Q${r(x)} ${r(y)} ${r(x + a)} ${r(y)}Z`;
};
const ROW = [[121, 14], [136, 15], [152, 17], [170, 20], [191, 21], [213, 20]];
/** Lips and chin. */
function face(p) {
  const J = p.jaw * OPEN, jx = p.jaw * 3, R = p.round * 12, gap = p.lips * 10 * (1 - p.bite), shut = Math.max(0, 1 - p.lips * 12);
  const mid = 207 + J * .4, uy = mix(mid - gap * .5, 207.5, shut * .5), ly = mix(Math.max(mid + gap * .5, 210 + J * .85), uy, shut) - p.bite * (J + 3), b = p.bite * 11;
  const up = [[80, 171], [78 - R * .3, 179], [74 - R * .7, 187 - p.lips], [68.500 - R, uy - 9], [67 - R, uy - 4], [71 - R * .9, uy - .5], [82 - R * .5, uy - .5], [97, 199], [107, 187]];
  const low = [[109 + jx, 226 + J * .9], [99 + jx, ly + 8 + b * .2], [88 + jx - R * .4 + b * .5, ly + 1.500], [77 + jx * .7 - R * .8 + b, ly + .5], [70 + jx * .6 - R + b, ly + 4], [69.500 + jx * .6 - R + b * .8, ly + 10], [76 + jx * .8 - R * .6 + b * .3, ly + 17], [81 + jx * .9 - R * .2, ly + 23]];
  const chin = [[82 + jx, 243 + J * .97], [78 + jx, 255 + J], [77 + jx, 270 + J], [86 + jx, 287 + J], [110 + jx, 300 + J * .9], [152, 310 + J * .7], [190, 323 + J * .4], [212, 346], [220, 380]];
  const upRed = [[75.500 - R * .7, 185 - p.lips], [68.500 - R, uy - 9], [67 - R, uy - 4], [71 - R * .9, uy - .5], [82 - R * .5, uy - .5], [93 - R * .2, uy - 4], [86 - R * .4, uy - 11]];
  const lowRed = [[95 + jx, ly + 6 + b * .2], [88 + jx - R * .4 + b * .5, ly + 1.500], [77 + jx * .7 - R * .8 + b, ly + .5], [70 + jx * .6 - R + b, ly + 4], [69.500 + jx * .6 - R + b * .8, ly + 10], [76 + jx * .8 - R * .6 + b * .3, ly + 17], [87 + jx - R * .2 + b * .2, ly + 13]];
  return { J, jx, up, low, chin, upRed: smooth(upRed, true), lowRed: smooth(lowRed, true), lowLine: smooth([...low.slice(3), ...chin]), mouth: [66 - R, (uy + ly) / 2] };
}
const HEAD = "M104 20C104 44 103 60 99 76C94 94 83 110 73 125C66 134 59 141 56 148C52 156 56 164 64 166C70 167 77 166 80 171";
const PALATE = [[119, 203], [125, 191], [135, 180], [151, 168], [172, 157], [198, 150], [228, 149], [250, 154]];
/** Everything to draw, in order: [colour name, path, width of the line or 0 for a filled shape, opacity]. */
export function human(pose, air = true) {
  const p = nearer(pose), f = face(p), { J, jx } = f, v = p.velum, out = [], add = (...l) => out.push(...l);
  const vel = [[240, 139], [270, mix(147, 153, v)], [mix(294, 287, v), mix(153, 181, v)], [mix(311, 292, v), mix(146, 204, v)], [mix(320, 289, v), mix(151, 213, v)], [mix(312, 279, v), mix(166, 201, v)], [mix(290, 268, v), mix(172, 181, v)], [262, 166], [240, 157]];
  const head = HEAD + smooth(f.up, false, false) + "L112 172L250 172L322 172L322 380L420 380L420 20Z";
  const cavity = `M96 196L108 190L119 203` + smooth(PALATE, false, false) + `L322 150L322 380L272 380L264 326L190 ${r(302 + J * .6)}L${r(134 + jx)} ${r(276 + J)}L${r(112 + jx)} ${r(256 + J)}L${r(96 + jx)} ${r(214 + J)}Z`;
  const jaw = smooth([...f.low, ...f.chin]) + `L278 380C284 344 294 322 290 300L262 302L170 ${r(286 + J * .7)}L${r(140 + jx)} ${r(264 + J)}L${r(124 + jx)} ${r(246 + J)}Z`;
  const gumLine = "M118 204C121 192 130 184 146 176C170 166 206 160 236 166L240 199L118 201Z";
  const lowGum = `M${r(116 + jx)} ${r(230 + J)}L${r(238 + jx)} ${r(229 + J * .8)}L${r(240 + jx)} ${r(262 + J * .6)}L${r(128 + jx)} ${r(262 + J)}Z`;
  const toothUp = "M100 184C97 195 96.500 205 97.500 211C98.500 216.500 104 217 107 212C111 205 115 196 117 186Z";
  const toothLow = `M${r(106 + jx)} ${r(250 + J)}C${r(102 + jx)} ${r(240 + J)} ${r(101 + jx)} ${r(228 + J)} ${r(102.500 + jx)} ${r(219 + J)}C${r(104 + jx)} ${r(213.500 + J)} ${r(109.500 + jx)} ${r(213.500 + J)} ${r(112 + jx)} ${r(219 + J)}C${r(116 + jx)} ${r(229 + J)} ${r(119 + jx)} ${r(240 + J)} ${r(120 + jx)} ${r(250 + J)}Z`;
  const palate = "M98 186C97 178 103 171 113 165C133 149 163 140 199 136.500C223 135.500 241 138 250 141L250 154" + smooth([...PALATE].reverse(), false, false) + "C117 201 112 195 107 196C101 197 98 192 98 186Z";
  const tongue = smooth([...p.tongue, [287, 300], [268, 312], [222, 310], [180, 294 + J * .4], ...p.under.slice().reverse()], true);
  add(["skin", head, 0, 1], ["nose", "M78 170C83 158 98 145 112 131C130 107 188 96 246 99C292 101 322 111 322 137L322 156L312 148C296 145 272 140 246 136C206 130 160 136 132 152C114 163 100 170 94 173Z", 0, 1],
    ["fold", "M150 123C176 111 214 109 246 117C236 125 190 126 150 123Z", 0, 1], ["fold", "M130 142C156 128 206 123 246 127C230 136 168 138 130 142Z", 0, 1],
    ["dark", cavity, 0, 1], ["cheek", gumLine, 0, 1], ["cheek", lowGum, 0, 1]);
  for (const [x, w] of ROW) add(["back", rr(x, 192 - (x - 120) * .03, w, 22 - (x - 120) * .03, 3, 5), 0, 1], ["edge", rr(x, 192 - (x - 120) * .03, w, 22 - (x - 120) * .03, 3, 5), .9, .55]);
  for (const [x, w] of ROW) add(["back", rr(x + jx, 216 + J * (1 - (x - 120) / 420), w, 22, 5, 3), 0, 1], ["edge", rr(x + jx, 216 + J * (1 - (x - 120) / 420), w, 22, 5, 3), .9, .55]);
  add(["skin", jaw, 0, 1], ["tooth", toothUp, 0, 1], ["edge", toothUp, 1.100, .8], ["gum", palate, 0, 1], ["tooth", toothLow, 0, 1], ["edge", toothLow, 1.100, .8],
    ["gum", `M${r(99 + jx)} ${r(242 + J)}C${r(104 + jx)} ${r(236 + J)} ${r(110 + jx)} ${r(241 + J)} ${r(116 + jx)} ${r(238 + J)}C${r(127 + jx)} ${r(235 + J)} ${r(134 + jx)} ${r(245 + J)} ${r(139 + jx)} ${r(257 + J)}C${r(145 + jx)} ${r(271 + J)} ${r(120 + jx)} ${r(273 + J)} ${r(108 + jx)} ${r(265 + J)}C${r(99 + jx)} ${r(259 + J)} ${r(96 + jx)} ${r(249 + J)} ${r(99 + jx)} ${r(242 + J)}Z`, 0, 1],
    ["tongue", tongue, 0, 1], ["shine", smooth(p.tongue.slice(1, 7).map(([x, y]) => [x + 2, y + 7])), 5, .5], ["top", smooth(p.tongue), 2.600, 1],
    ["velum", smooth(vel, true), 0, 1], ["line", "M322 150L322 380", 1.400, .7], ["lip", f.upRed, 0, 1], ["lip", f.lowRed, 0, 1], ["line", HEAD + smooth(f.up.slice(0, 6), false, false), 1.800, 1], ["line", f.lowLine, 1.800, 1]);
  if (air) for (const b of breath(p)) out.push([b.inside && !b.nose ? "stream" : "breath", b.d, b.w, b.o]);
  return out.filter(l => l[1]);
}
/** What a view shows: nose to chin and the throat, with room for the air in front. */
export const BOX = "-66 72 416 260";
export const SETS = {
  /** Warm, as in the picture the user sent. */
  warm: { skin: "#F2C6A5", line: "#B87F5C", nose: "#E7A48F", fold: "#D68D7B", dark: "#6E2F30", cheek: "#C9716B", back: "#EFE6D6", tooth: "#FFFFFF", edge: "#A98C7C", gum: "#DB8B7F", tongue: "#DE6F6C", shine: "#F2A19B", top: "#A83E42", velum: "#C9716B", lip: "#C95F5C", stream: "#BFE3FF", breath: "#2F7DC0", ground: "#DCEBF2" },
  /** The same drawing without a skin colour. */
  paper: { skin: "#E4DCCD", line: "#8F8470", nose: "#F3EEE4", fold: "#DFD5C4", dark: "#5A3A35", cheek: "#A9756A", back: "#F1EBDF", tooth: "#FFFFFF", edge: "#9A8E7B", gum: "#CDAA9C", tongue: "#CB7666", shine: "#E3A497", top: "#8F3B2E", velum: "#BE8E80", lip: "#B5695C", stream: "#BFE3FF", breath: "#2F7DC0", ground: "#F6F2EA" },
  /** For a dark page. */
  night: { skin: "#57483D", line: "#A08B7A", nose: "#3B2D28", fold: "#6A4F46", dark: "#1C0F0E", cheek: "#7B4742", back: "#CFC6B6", tooth: "#F5EFE4", edge: "#7D6C5E", gum: "#8E5E56", tongue: "#C9625E", shine: "#E39A92", top: "#F0A596", velum: "#9C6058", lip: "#B0605A", stream: "#9CCBEE", breath: "#7DB6E6", ground: "#211C16" },
};
export const svg = (p, L, attrs = `viewBox="${BOX}"`, extra = "", air = true) => `<svg ${attrs}>${human(p, air).map(([c, d, w, o]) => `<path d="${d}" ${w ? `fill="none" stroke="${L[c]}" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round"` : `fill="${L[c]}"`}${o < 1 ? ` opacity="${o}"` : ""}></path>`).join("")}${extra}</svg>`;
if (globalThis.process?.argv[1]?.endsWith("human.mjs")) {
  const { readFileSync } = await import("node:fs"), { asSvg, LOOKS } = await import("./styles.mjs"), T = JSON.parse(readFileSync(new URL("timings.json", import.meta.url)));
  const show = [["ü", at(plan("n", "v", T.nv3), T.nv3[3] - 200)], ["a", at(plan("m", "a", T.ma3), T.ma3[3] - 180)], ["m", at(plan("m", "a", T.ma3), T.ma3[1] + 30)], ["q", at(plan("q", "i", T.qi1), 140)], ["sh", at(plan("sh", "ir", T.shi4), T.shi4[1] + 90)], ["f", POSES.lipTeeth], ["ou", POSES.o]];
  const cell = (b, g) => `<div style="background:${g}">${b}</div>`;
  console.log(`<!doctype html><meta charset="utf-8"><body style="margin:0;background:#888;font:13px system-ui"><div style="display:grid;grid-template-columns:repeat(${show.length},1fr);gap:6px;padding:6px">${show.map(([, p]) => cell(asSvg("plain", p, LOOKS.plain, `viewBox="${BOX}" style="display:block;width:100%"`), LOOKS.plain.back)).join("")}${Object.values(SETS).flatMap(L => show.map(([, p]) => cell(svg(p, L, `viewBox="${BOX}" style="display:block;width:100%"`), L.ground))).join("")}</div>`);
}
