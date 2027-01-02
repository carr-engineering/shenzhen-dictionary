// The colours of the mouth, and the mouth as SVG. usage: node look.mjs [dark] > positions.html   (every position side by side)
import { POSES, INITIAL, FINAL, picture, lipsFront, plan, at } from "./mouth.mjs";
import { readFileSync } from "node:fs";
export const LIGHT = { body: "#E4DED1", line: "#9A8F7B", inside: "#FCFAF5", nose: "#F3EFE6", gum: "#D9CFBD", palate: "#CDA294", tooth: "#FFFFFF", rim: "#B8AC96", tongue: "#C75D4D", edge: "#8F3426", lip: "#C98B7C", stream: "#3E86C4", breath: "#3E86C4", back: "#F2EEE5" };
export const DARK = { body: "#4A4338", line: "#8C8170", inside: "#1A1712", nose: "#39332A", gum: "#655B4B", palate: "#94695D", tooth: "#F1EBDF", rim: "#8C8170", tongue: "#CF6A59", edge: "#F0A596", lip: "#96665A", stream: "#7DB6E6", breath: "#7DB6E6", back: "#242019" };
export const BOX = "-74 86 410 238";
export const mouthSvg = (p, L = LIGHT, { box = BOX, attrs = "", extra = "", air = true } = {}) => `<svg viewBox="${box}" ${attrs}>${picture(p, air).map(([c, d, w, o]) => `<path d="${d}" ${w ? `fill="none" stroke="${L[c]}" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round"` : `fill="${L[c]}"`}${o < 1 ? ` opacity="${o}"` : ""}></path>`).join("")}${extra}</svg>`;
export const lipsSvg = (p, L = LIGHT, attrs = "") => { const f = lipsFront(p); return `<svg viewBox="8 4 104 72" ${attrs}><path d="${f.out}" fill="${L.lip}"></path><path d="${f.hole}" fill="#4A201C"></path></svg>`; };
if (process.argv[1]?.endsWith("look.mjs")) {
  const L = process.argv[2] === "dark" ? DARK : LIGHT, T = JSON.parse(readFileSync(new URL("timings.json", import.meta.url)));
  const cell = (p, t) => `<div style="background:${L.back};border-radius:12px;overflow:hidden;position:relative">${mouthSvg(p, L, { attrs: 'width="100%" style="display:block"' })}<b style="position:absolute;left:8px;bottom:5px">${t}</b></div>`;
  const film = (k, i, f, ts) => ts.map(t => cell(at(plan(i, f, T[k]), t), `${k} ${t}`)).join("");
  console.log(`<!doctype html><meta charset="utf-8"><body style="margin:0;background:${L === DARK ? "#17140F;color:#fff" : "#FAF7F1"};font:14px system-ui"><div style="display:grid;grid-template-columns:repeat(5,1fr);gap:8px;padding:8px">${film("qi1", "q", "i", [-200, 40, 90, 180, 330])}${film("pa1", "p", "a", [-100, T.pa1[1] - 5, T.pa1[1] + 50, T.pa1[1] + 110, T.pa1[1] + 260])}${film("shi1", "sh", "ir", [T.shi1[1] + 20, T.shi1[1] + 100])}${film("ma1", "m", "a", [T.ma1[1] + 20])}${film("yang1", "", "iang", [T.yang1[3] - 50])}${film("zhu1", "zh", "u", [T.zhu1[3] - 100])}${["rest", "ridge", "side", "back", "behind", "bunched", "teethGap", "lipTeeth", "a", "o", "e", "i", "u", "v", "er"].map(k => cell({ ...POSES[k], ms: 0 }, k)).join("")}</div>`);
}
