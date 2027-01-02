// Round 4 (2 January 2027): Speak as a tab of the word page, one surface for a sound, the mouth drawn closer to a person, tones closer
// to the textbook, and scores that say what was heard. Every board is the same working part (round4-logic.js) in another layout.
// usage: node round4.mjs <folder> <url of clips4.json>      (the first time without a url: writes <folder>/clips4.json to upload)
import { readFileSync as read, writeFileSync, mkdirSync, existsSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { svg as humanSvg, SETS, BOX } from "./human.mjs";
import { asSvg, LOOKS } from "./styles.mjs";
import { POSES, plan, at, smooth } from "./mouth.mjs";
const [, , OUT, CLIPS = ""] = process.argv, here = f => read(new URL(f, import.meta.url), "utf8"), J = f => JSON.parse(here(f)), CURVES = J("curves.json"), TIMES = J("timings.json"); TIMES.fan5 = TIMES.fan1; TIMES.you5 = TIMES.you3;   // no light fan or you was recorded
mkdirSync(OUT + "/project", { recursive: true });

// ---------- tones: two thirds the textbook line, one third what the recordings do; the band is how far recordings stray
const N = 16, seq = f => Array.from({ length: N }, (_, i) => f(i / (N - 1))), mix = (a, b, t) => a + (b - a) * t, ease = t => t * t * (3 - 2 * t);
const line = (...p) => seq(x => { const j = Math.max(1, p.findIndex(q => q[0] >= x)), [a, b] = [p[j - 1], p[j]]; return mix(a[1], b[1], ease((x - a[0]) / (b[0] - a[0]))); });
const BOOK = { 1: line([0, 4.7], [1, 4.7]), 2: seq(x => 3 + 2 * x ** 1.35), 3: line([0, 2.2], [.45, 1], [1, 4]), low: line([0, 2.3], [.7, 1], [1, 1]), end: line([0, 2.2], [.6, 1], [1, 1.9]), 4: seq(x => 5 - 4 * x ** 1.1) }, LIGHT = { 1: 2.4, 2: 2.9, 3: 3.7, 4: 1.3 };
const blend = (book, real) => book.map((v, i) => +(real ? mix(v, real[i], 1 / 3) : v).toFixed(2));
const wide = t => CURVES.spread[t] ? CURVES.spread[t][0].map((lo, i) => +Math.max(.32, Math.min(.75, (CURVES.spread[t][1][i] - lo) / 2)).toFixed(2)) : seq(() => .4);
const ALONE = Object.fromEntries([1, 2, 3, 4, 5].map(t => [t, { v: blend(t === 5 ? line([0, 3], [1, 2.4]) : BOOK[t], CURVES.typical[t]), w: wide(t) }]));
function guideOf(tones, i) {
  const t = tones[i], a = tones[i - 1], b = tones[i + 1]; if (tones.length === 1) return ALONE[t];
  const real = [a && CURVES.typical[`${a} ${t}`]?.[1], b && CURVES.typical[`${t} ${b}`]?.[0]].filter(Boolean), one = real.length === 2 ? real[0].map((v, j) => mix(v, real[1][j], j / 15)) : real[0];
  const book = t === 5 ? line([0, LIGHT[a] ?? 3], [1, (LIGHT[a] ?? 3) - .4]) : t === 3 ? (b ? BOOK.low : BOOK.end) : BOOK[t];
  return { v: blend(book, one), w: wide(t) };
}

// ---------- words, with example scores: the first try has one mistake, the second is better
const ok = (ini, fin, tone, more = {}) => ({ ini, fin, tone, title: "", tip: "", ...more });
const good = c => ({ title: `${c} was clear`, tip: "Consonant, vowel and tone all came across." });
const W = (c, syl, en, clip, at, said, t1, t2) => ({ c, syl, en, clip, at, takes: [{ s: t1, said }, { s: t2, said: syl }] });
const SETS_ = {
  meiyou: [W("没有", ["mei2", "you3"], "not to have; there is not", "mei2_you3", [[290, 600], [610, 960]], ["mei2", "you2"],
    [{ ...ok(96, 93, 91), ...good("méi") }, { ...ok(undefined, 92, 38, { heard: 2 }), title: "yǒu sounded like the 2nd tone", tip: "Your voice went up. Let it drop low and stay there." }], [{ ...ok(97, 94, 90), ...good("méi") }, { ...ok(undefined, 93, 86), ...good("yǒu") }])],
  hao: [W("好吃", ["hao3", "chi1"], "tasty", "hao3_chi1", [[310, 610], [650, 1000]], ["hao3", "qi1"], [{ ...ok(95, 92, 90), ...good("hǎo") }, { ...ok(44, 81, 93, { as: "q" }), title: "We heard qi, not chi", tip: "Curl the tip of your tongue up, further back." }], [{ ...ok(95, 92, 90), ...good("hǎo") }, { ...ok(88, 90, 94), ...good("chī") }])],
  sentence: [W("这个很好吃", ["zhe4", "ge5", "hen2", "hao3", "chi1"], "This is very tasty.", "", null, ["zhe4", "ge5", "hen2", "hao2", "chi1"],
    [{ ...ok(92, 90, 94), ...good("zhè") }, { ...ok(91, 88, 86), ...good("ge") }, { ...ok(94, 89, 83), ...good("hén") }, { ...ok(93, 91, 42, { heard: 2 }), title: "hǎo sounded like the 2nd tone", tip: "Your voice went up. Let it drop low and stay there." }, { ...ok(84, 86, 92), ...good("chī") }], [[92, 90, 94, "zhè"], [91, 88, 86, "ge"], [94, 89, 83, "hén"], [94, 92, 87, "hǎo"], [86, 88, 93, "chī"]].map(([a, b, c, n]) => ({ ...ok(a, b, c), ...good(n) })))],
};
const SHEET = {
  1: [W("妈妈", ["ma1", "ma5"], "mum", "ma1_ma5", [[190, 590], [610, 800]], ["ma1", "ma5"], [{ ...ok(95, 94, 91), ...good("mā") }, { ...ok(94, 92, 88), ...good("ma") }], [{ ...ok(95, 94, 91), ...good("mā") }, { ...ok(94, 92, 90), ...good("ma") }])],
  2: [W("麻烦", ["ma2", "fan5"], "trouble", "ma2_fan5", [[50, 430], [450, 720]], ["ma3", "fan5"], [{ ...ok(95, 92, 45, { heard: 3 }), title: "má sounded like the 3rd tone", tip: "Start in the middle, not at the bottom, and climb at once." }, { ...ok(90, 91, 88), ...good("fan") }], [{ ...ok(95, 93, 88), ...good("má") }, { ...ok(90, 91, 89), ...good("fan") }])],
  3: [W("马上", ["ma3", "shang4"], "right away", "ma3_shang4", [[30, 380], [430, 810]], ["ma2", "shang4"], [{ ...ok(96, 93, 40, { heard: 2 }), title: "mǎ sounded like the 2nd tone", tip: "Your voice went up. Let it drop low and stay there." }, { ...ok(89, 92, 93), ...good("shàng") }], [{ ...ok(96, 94, 87), ...good("mǎ") }, { ...ok(90, 92, 94), ...good("shàng") }])],
  4: [W("骂人", ["ma4", "ren2"], "to swear at someone", "", null, ["ma4", "ren2"], [{ ...ok(96, 93, 92), ...good("mà") }, { ...ok(74, 88, 84), title: "The r was close", tip: "Keep the tongue off the roof of the mouth." }], [{ ...ok(96, 93, 92), ...good("mà") }, { ...ok(87, 89, 86), ...good("rén") }])],
  5: [{ ...W("不是吗", ["bu2", "shi4", "ma5"], "isn't it?", "bu4_shi4_ma5", [[40, 190], [190, 540], [540, 740]], ["bu2", "shi4", "ma5"], [{ ...ok(93, 92, 90), ...good("bú") }, { ...ok(90, 91, 92), ...good("shì") }, { ...ok(94, 91, 68), title: "The tone of ma was close", tip: "Keep it short and light, without any push." }], [{ ...ok(93, 92, 90), ...good("bú") }, { ...ok(90, 91, 92), ...good("shì") }, { ...ok(95, 94, 89), ...good("ma") }]), start: 2 }],
};
// ---------- a sentence too long for the screen: put together from recordings of its words and syllables, a little faster
const RATE = 24000, LONG = [["jin1_tian1", 620], ["tian1_qi4", 620], ["hen2", 270], ["hao3", 430], 260, ["ta1", 280], ["xiang3", 330], ["he2", 260], ["peng2_you5", 560], ["qu4", 280], ["he1", 290], ["cha2", 440]];
const AUDIO = new URL("../../pipeline/out/packs/audio/", import.meta.url).pathname, WORDS = J("curves-all.json").words;
/** Where each syllable is, and the samples when they are asked for. */
function joinUp(list, sound) {
  let x = 150; const spans = [], out = sound && new Float32Array(RATE * 8);
  for (const e of list) {
    if (typeof e === "number") { x += e; continue; } const [k, ms] = e, word = k.includes("_"), at = word ? WORDS[k].at : [[TIMES[k][1], TIMES[k][3]]], a = at[0][0] - 12, b = at.at(-1)[1] + 12, tempo = Math.max(.8, Math.min(2.7, (b - a) / ms)), len = (b - a) / tempo;
    if (word) { const mid = Math.max(.42, Math.min(.58, (at[0][1] - a) / (b - a))); spans.push([x, x + len * mid], [x + len * mid, x + len]); } else spans.push([x, x + len]);
    if (sound) { const raw = execFileSync("ffmpeg", ["-v", "error", "-i", AUDIO + (word ? "cmn-word/" : "cmn-syl/") + k + ".ogg", "-af", `atrim=${a / 1000}:${b / 1000},asetpts=PTS-STARTPTS,atempo=${Math.sqrt(tempo).toFixed(4)},atempo=${Math.sqrt(tempo).toFixed(4)}`, "-ac", "1", "-ar", RATE, "-f", "f32le", "-"], { maxBuffer: 1e8 }), y = new Float32Array(raw.buffer.slice(raw.byteOffset, raw.byteOffset + (raw.length & ~3))), o = Math.round(x / 1000 * RATE), f = .012 * RATE; y.forEach((v, i) => { out[o + i] += v * Math.min(1, i / f, (y.length - i) / (f * 2)); }); }
    x += len;
  }
  return { spans: spans.map(p => p.map(Math.round)), mp3: () => execFileSync("ffmpeg", ["-v", "error", "-f", "f32le", "-ar", RATE, "-ac", "1", "-i", "-", "-b:a", "48k", "-write_xing", "0", "-f", "mp3", "-"], { input: Buffer.from(out.buffer, 0, Math.round((x + 300) / 1000 * RATE) * 4) }).toString("base64") };
}
const LONG_SYL = LONG.filter(Array.isArray).flatMap(e => e[0].split("_")), LONG_SAID = LONG.map(e => e[0] === "xiang3" ? ["xiang2", 330] : e[0] === "cha2" ? ["zha2", 440] : e);
const NAMES = ["jīn", "tiān", "tiān", "qì", "hén", "hǎo", "tā", "xiǎng", "hé", "péng", "you", "qù", "hē", "chá"], MARKS = [[93, 90, 92], [91, 92, 90], [92, 90, 94], [88, 90, 71], [94, 89, 86], [95, 92, 84], [93, 94, 95], [90, 91, 41], [92, 88, 87], [89, 90, 91], [undefined, 90, 86], [87, 82, 93], [94, 90, 92], [47, 92, 88]];
const LONG_1 = MARKS.map(([a, b, c], i) => ({ ...ok(a, b, c), ...good(NAMES[i]), ...({ 3: { title: "The tone of qì was close", tip: "Start higher and fall all the way down." }, 7: { heard: 2, title: "xiǎng sounded like the 2nd tone", tip: "Your voice went up. Let it drop low and stay there." }, 13: { as: "zh", title: "We heard zha, not cha", tip: "Same tongue, but let out a strong puff of air." } })[i] }));
SETS_.long = [{ ...W("今天天气很好他想和朋友去喝茶", LONG_SYL, "The weather is nice today, he wants to have tea with friends.", "long", joinUp(LONG).spans, LONG_SYL, LONG_1, MARKS.map(([a, b, c], i) => ({ ...ok(a && Math.max(a, 86), b, Math.max(c, 85)), ...good(NAMES[i]) }))), after: { 5: "，", 13: "。" } }];
SETS_.long[0].takes[0].clip = "long_you"; SETS_.long[0].takes[1].clip = "long";
Object.assign(TIMES, { xiang2: TIMES.xiang2 });
const SHOWN = { bu2: "bú", shi4: "shì", jin1: "jīn", tian1: "tiān", qi4: "qì", ta1: "tā", xiang3: "xiǎng", he2: "hé", peng2: "péng", you5: "you", qu4: "qù", he1: "hē", cha2: "chá",  mei2: "méi", you3: "yǒu", hao3: "hǎo", chi1: "chī", kan4: "kàn", zui4: "zuì", zhe4: "zhè", ge5: "ge", hen2: "hén", ma1: "mā", ma2: "má", ma3: "mǎ", ma4: "mà", ma5: "ma", fan5: "fan", shang4: "shàng", ren2: "rén" };
const all = [...Object.values(SETS_).flat(), ...Object.values(SHEET).flat()], sylls = [...new Set(all.flatMap(w => [...w.syl, ...w.takes.flatMap(t => t.said)]))], guides = {};
for (const w of all) w.syl.forEach((_, i) => { const t = w.syl.map(k => +k.at(-1)); guides[t.join("") + i] = guideOf(t, i); });
if (!CLIPS) {
  const clips = {}; const short = all.filter(w => w.clip !== "long"); for (const k of new Set([...short.flatMap(w => [...w.syl, ...w.takes.flatMap(t => t.said)]), ...short.map(w => w.clip).filter(Boolean)])) { const f = AUDIO + (k.includes("_") ? "cmn-word/" : "cmn-syl/") + (k === "fan5" ? "fan1" : k) + ".ogg"; if (!existsSync(f)) { console.log("no recording:", k); continue; } clips[k] = execFileSync("ffmpeg", ["-v", "error", "-i", f, "-ac", "1", "-ar", "24000", "-b:a", "48k", "-write_xing", "0", "-f", "mp3", "-"]).toString("base64"); }
  clips.long = joinUp(LONG, true).mp3(); clips.long_you = joinUp(LONG_SAID, true).mp3();
  writeFileSync(OUT + "/clips4.json", JSON.stringify(clips)); console.log(Object.keys(clips).length, "clips");
}
const DATA = `{ split: { qu: ["q", "v"], you: ["", "iu"], zui: ["z", "ui"], ren: ["r", "en"], zhi: ["zh", "ir"], chi: ["ch", "ir"] }, times: ${JSON.stringify(Object.fromEntries(sylls.map(k => [k, TIMES[k]?.slice(0, 4)])))}, shown: ${JSON.stringify(SHOWN)}, guides: ${JSON.stringify(guides)}, guide(s, i) { return this.guides[s.map(k => k.slice(-1)).join("") + i]; }, alone: ${JSON.stringify(ALONE)}, like(t) { return ${JSON.stringify({ 2: BOOK[2].map(v => +(v - .5).toFixed(2)), 3: ALONE[3].v, 1: BOOK[1], 4: BOOK[4] })}[t]; }, sets: ${JSON.stringify(SETS_)}, sheet: ${JSON.stringify(SHEET)}, sylTone: ["", "mā", "má", "mǎ", "mà", "ma"], toneName: ["", "1st tone", "2nd tone", "3rd tone", "4th tone", "neutral tone"] }`;

// ---------- looks
const LIGHT_PAGE = { look: "paper", bg: "#FAF7F1", soft: "#F2EEE5", panel: "#FFFDF8", fg: "#221F1A", muted: "#6D675C", line: "#DDD6C8", accent: "#A53A2B", on: "#FFFFFF", wash: "#F3E9E0", glow: "rgba(165,58,43,.22)", head: "#EFEADF", handle: "rgba(34,31,26,.42)", tones: ["#B3382C", "#8D5E10", "#2E7439", "#2B5F9E", "#6A665F"] };
const DARK_PAGE = { look: "night", bg: "#171310", soft: "#2C2620", panel: "#211C16", fg: "#EDE7DC", muted: "#B0A799", line: "#40382F", accent: "#E58571", on: "#2B0E08", wash: "#382D24", glow: "rgba(229,133,113,.26)", head: "#241F19", handle: "rgba(255,250,240,.5)", tones: ["#F0897B", "#DDB056", "#7FC48A", "#8DB6EE", "#B3AC9F"] };
let C = LIGHT_PAGE;
const ink = () => ({ look: C.look, t: C.tones, fg: C.fg, muted: C.muted, soft: C.soft, panel: C.panel, line: C.line, edge: C.accent, wash: C.wash, glow: C.glow, c: { good: C.tones[2], mid: C.tones[1], bad: C.tones[0], muted: C.muted } });
const FONT = "'Source Sans 3', 'PingFang SC', 'Noto Sans SC', system-ui, sans-serif";
const I = (d, s = 22, w = 1.9) => `<svg aria-hidden="true" width="${s}" height="${s}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round" style="flex: none">${d}</svg>`;
const ic = {
  mic: s => I(`<rect x="9" y="3" width="6" height="11" rx="3"></rect><path d="M5 11a7 7 0 0 0 14 0M12 18v3"></path>`, s), stop: s => I(`<rect x="6.5" y="6.5" width="11" height="11" rx="2" fill="currentColor"></rect>`, s), go: s => I(`<path d="M8 5.500v13l10.500-6.500Z" fill="currentColor"></path>`, s),
  ear: s => I(`<path d="M4 9.500v5h3.500L12 18.500v-13L7.500 9.500Z" fill="currentColor"></path><path d="M15.500 9a4.500 4.500 0 0 1 0 6M18 6.500a8 8 0 0 1 0 11"></path>`, s), you: s => I(`<circle cx="12" cy="8" r="3.600"></circle><path d="M5 20c.6-4 3.300-6 7-6s6.400 2 7 6"></path>`, s), back: s => I(`<path d="M20 12H5M11 6l-6 6 6 6"></path>`, s), star: s => I(`<path d="M12 4l2.500 5.200 5.700.8-4.100 4 1 5.700L12 17l-5.100 2.700 1-5.700-4.100-4 5.700-.8Z"></path>`, s), share: s => I(`<path d="M12 15V4M8 7.500 12 3.500l4 4M5 12v7h14v-7"></path>`, s), prev: s => I(`<path d="M15 5l-7 7 7 7"></path>`, s), next: s => I(`<path d="M9 5l7 7-7 7"></path>`, s), x: s => I(`<path d="M6 6l12 12M18 6L6 18"></path>`, s),
};
const loop = (list, as, inner, n = 2) => `<sc-for list="{{ ${list} }}" as="${as}" hint-placeholder-count="${n}">${inner}</sc-for>`, when = (v, inner, hint = false) => `<sc-if value="{{ ${v} }}" hint-placeholder-val="{{ ${hint} }}">${inner}</sc-if>`;
const btn = (inner, name, click, style = "") => `<button type="button" aria-label="${name}" onClick="{{ ${click} }}" style="border: 0; background: none; color: ${C.fg}; padding: 0; min-width: 44px; min-height: 44px; display: grid; place-items: center; flex: none; ${style}">${inner}</button>`;

// ---------- the parts
const rules = () => `<path d="M0 9.600H100M0 32H100M0 54.400H100" stroke="${C.line}" stroke-width="1" vector-effect="non-scaling-stroke" fill="none"></path>`;
const stroke = (d, ink, w) => `<path d="${d}" fill="none" stroke="${ink}" stroke-width="${w}" vector-effect="non-scaling-stroke" stroke-linecap="round" stroke-linejoin="round"></path>`;
/** One tone: the band natives stay in, the line to aim for, and the learner over it. */
const field = (v, { you = true, rule = true, w = 4 } = {}) => `<svg aria-hidden="true" viewBox="0 0 100 64" preserveAspectRatio="none" style="position: absolute; inset: 0; width: 100%; height: 100%; display: block">${rule ? rules() : ""}<path d="{{ ${v}.band }}" fill="{{ ${v}.ink }}" opacity=".15"></path>${stroke(`{{ ${v}.line }}`, `{{ ${v}.ink }}`, w)}${you ? stroke(`{{ ${v}.you }}`, C.fg, 2.600) : ""}</svg>`;
const VIEW = "-66 78 416 246";
const mouth = (h, { ref = "ref.mouth", over = "", round = 0 } = {}) => `<div style="position: relative; flex: none; height: ${h}px; overflow: hidden; border-radius: ${round}px; background: ${SETS[C.look].ground}"><svg ref="{{ ${ref} }}" role="img" aria-label="The mouth from the side, cut through the middle" viewBox="${VIEW}" preserveAspectRatio="xMaxYMid meet" style="display: block; width: 100%; height: 100%"></svg>${over}</div>`;
const range = (ref, change, label, style = "") => `<input type="range" min="0" max="1000" step="1" aria-label="${label}" ref="{{ ${ref} }}" onInput="{{ ${change} }}" onChange="{{ ${change} }}" style="margin: 0; ${style}">`;
const speed = () => `<span role="group" aria-label="Speed" style="flex: none; display: flex; padding: 3px; border-radius: 22px; background: ${C.soft}"><button type="button" aria-pressed="{{ isFast }}" onClick="{{ fast }}" style="border: 0; width: 44px; height: 38px; border-radius: 19px; background: {{ fastBg }}; color: ${C.fg}; font-size: 15px; font-weight: 600">1×</button><button type="button" aria-pressed="{{ isSlow }}" aria-label="Half speed" onClick="{{ half }}" style="border: 0; width: 44px; height: 38px; border-radius: 19px; background: {{ halfBg }}; color: ${C.fg}; font-size: 15px; font-weight: 600">½×</button></span>`;
const playBtn = (s = 44, fill = C.fg, ink = C.panel) => `<button type="button" aria-label="Play the word" onClick="{{ play }}" style="flex: none; width: ${s}px; height: ${s}px; border: 0; border-radius: ${s / 2}px; background: ${fill}; color: ${ink}; display: grid; place-items: center; padding: 0">${when("stopped", ic.go(22), true)}${when("playing", ic.stop(22))}</button>`;
const mic = (s = 72) => `<button type="button" aria-label="{{ micName }}" onClick="{{ record }}" style="flex: none; width: ${s}px; height: ${s}px; border: 0; border-radius: ${s / 2}px; background: ${C.accent}; color: ${C.on}; box-shadow: {{ glow }}; display: grid; place-items: center; padding: 0">${when("ready", ic.mic(Math.round(s * .44)), true)}${when("recording", ic.stop(Math.round(s * .44)))}</button>`;
const micWide = () => `<button type="button" onClick="{{ record }}" style="flex: 1; min-width: 0; height: 56px; border: 0; border-radius: 28px; background: ${C.accent}; color: ${C.on}; box-shadow: {{ glow }}; font-size: 18px; font-weight: 600; display: flex; align-items: center; justify-content: center; gap: 10px">${when("ready", ic.mic(25), true)}${when("recording", ic.stop(25))}{{ micName }}</button>`;
const youAll = (s = 52) => when("done", `<button type="button" aria-label="Hear your whole recording" onClick="{{ mine }}" style="flex: none; height: ${s}px; padding: 0 16px; border: 1px solid ${C.line}; border-radius: ${s / 2}px; background: ${C.panel}; color: ${C.fg}; font-size: 16px; font-weight: 600; display: flex; align-items: center; gap: 7px">${when("mining", ic.stop(19))}${ic.you(19)}You</button>`);
const ring = (s = 64) => `<span role="img" aria-label="Score {{ total }} of 100" style="position: relative; flex: none; width: ${s}px; height: ${s}px; display: grid; place-items: center"><svg aria-hidden="true" viewBox="0 0 40 40" style="position: absolute; inset: 0; transform: rotate(-90deg)"><circle cx="20" cy="20" r="16" fill="none" stroke="${C.line}" stroke-width="4"></circle><circle cx="20" cy="20" r="16" fill="none" stroke="{{ totalInk }}" stroke-width="4" stroke-linecap="round" stroke-dasharray="{{ ring }}"></circle></svg><b style="font-size: ${Math.round(s * .34)}px; color: {{ totalInk }}">{{ total }}</b></span>`;
const note = () => `<span role="status" style="font-size: 13px; color: ${C.accent}">{{ note }}</span>`;

const legend = (pad = "0 18px") => `<div style="flex: none; height: 18px; display: flex; justify-content: flex-end; align-items: center; gap: 14px; padding: ${pad}; font-size: 13px; color: ${C.muted}">${when("done", `<span style="display: flex; align-items: center; gap: 5px"><span style="width: 16px; height: 8px; border-radius: 4px; background: {{ cur.ink }}; opacity: .45"></span>native</span><span style="display: flex; align-items: center; gap: 5px"><span style="width: 16px; height: 3px; border-radius: 2px; background: ${C.fg}"></span>you</span>`)}</div>`;

// ---------- the word page around it
const TABS = ["DICT", "STROKES", "SPEAK", "WORDS"];
const page = (word, inner) => `<div style="box-sizing: border-box; width: 390px; height: 844px; background: ${C.bg}; color: ${C.fg}; font-family: ${FONT}; display: flex; flex-direction: column; overflow: hidden; padding-top: 40px">
<div style="flex: none; height: 48px; display: flex; align-items: center; padding: 0 6px">${btn(ic.back(23), "Back", "noop")}<h1 style="margin: 0 0 0 4px; flex: 1; font-size: 22px; font-weight: 600">${word}</h1>${btn(ic.star(23), "Save", "noop")}${btn(ic.share(22), "Share", "noop")}</div>
<div style="flex: none; display: flex; border-bottom: 1px solid ${C.line}">${TABS.map(t => `<span style="flex: 1; height: 41px; display: grid; place-items: center; font-size: 14px; font-weight: 600; letter-spacing: .03em; color: ${t === "SPEAK" ? C.accent : C.muted}; border-bottom: 3px solid ${t === "SPEAK" ? C.accent : "transparent"}">${t}</span>`).join("")}</div>${inner}</div>`;

// ---------- a sound under the chart
const chart = () => { const f = ["a", "o", "e", "ai", "ei", "ao"], r = [["b", "ba bo - bai bei bao"], ["p", "pa po - pai pei pao"], ["m", "ma mo me mai mei mao"]]; return `<div aria-hidden="true" style="flex: none"><div style="height: 48px; display: flex; align-items: center; padding-left: 16px; font-size: 21px; font-weight: 600">Pronunciation</div>${[["", f], ...r.map(([a, b]) => [a, b.split(" ")])].map(([h, c], i) => `<div style="display: grid; grid-template-columns: 38px repeat(6, 1fr); height: 40px; font-size: 15px">${[h, ...c].map((t, j) => `<span style="margin: 1.500px; border-radius: 8px; display: grid; place-items: center; background: ${t === "ma" ? C.accent : !i || !j ? C.head : t === "-" ? "transparent" : C.soft}; color: ${t === "ma" ? C.on : C.fg}; font-weight: ${!i || !j ? 600 : 400}">${t === "-" ? "" : t}</span>`).join("")}</div>`).join("")}</div>`; };
// the picture runs up to the top edge of the sheet, and the handle lies on it
const sheet = (inner, behind) => `<div style="position: relative; box-sizing: border-box; width: 390px; height: 844px; background: ${C.bg}; color: ${C.fg}; font-family: ${FONT}; overflow: hidden; padding-top: 40px">${behind}<div style="position: absolute; left: 0; right: 0; bottom: 0; height: 742px; background: ${C.panel}; border-radius: 24px 24px 0 0; box-shadow: 0 -2px 22px rgba(0,0,0,.18); display: flex; flex-direction: column; overflow: hidden"><div aria-hidden="true" style="position: absolute; left: 0; right: 0; top: 0; z-index: 2; pointer-events: none; height: 20px; display: grid; place-items: center"><span style="width: 38px; height: 4px; border-radius: 2px; background: ${C.handle}"></span></div>${inner}</div></div>`;
const foot = () => `<div style="flex: none; display: flex; padding: 6px 16px 18px">${micWide()}</div>`;
const scroll = inner => `<div style="flex: 1; min-height: 0; overflow-y: auto; display: flex; flex-direction: column">${inner}</div>`;
// a sentence from reading, search or the camera
const reader = (text = "他尝了一口。“这个很好吃！”") => `<div aria-hidden="true" style="flex: none; padding: 4px 20px"><div style="height: 48px; display: flex; align-items: center; font-size: 21px; font-weight: 600">Chapter 3</div><p style="margin: 0; font-size: 22px; line-height: 1.7">${text}</p></div>`;
// ---------- the one layout: picture, tones with the scores under them, play, what to change, microphone
/** What fits stays, and the line moves over it. What does not fit slides under a line that stands still. */
const tape = h => { const text = 50, row = 25, top = h + text, label = (name, i) => `<span style="position: absolute; left: 16px; top: ${top + i * row}px; height: ${row}px; line-height: ${row}px">${name}</span>`;
  return `<div ref="{{ ref.band }}" style="position: relative; flex: none; height: ${top + 3 * row}px; overflow: hidden; touch-action: pan-y; cursor: {{ grab }}; user-select: none; -webkit-user-select: none"><svg aria-hidden="true" viewBox="0 0 100 64" preserveAspectRatio="none" style="position: absolute; left: 0; top: 0; width: 100%; height: ${h}px">${rules()}</svg>
<div ref="{{ ref.tape }}" style="position: absolute; left: 0; top: 0; bottom: 0; will-change: transform">${loop("sy", "s", `<button type="button" aria-label="{{ s.label }}" aria-pressed="{{ s.on }}" onClick="{{ s.tap }}" style="position: absolute; top: 0; bottom: 0; left: {{ s.tapeL }}; width: {{ s.tapeW }}; border: 0; border-radius: 12px; padding: 0; background: {{ s.wash }}; cursor: inherit"><span style="position: absolute; left: 3px; right: 3px; top: 0; height: ${h}px">${field("s", { rule: false })}</span><span style="position: absolute; left: -10px; right: -10px; top: ${h}px; color: {{ s.ink }}; line-height: 1.12"><span style="display: block; font-size: 16px; font-weight: {{ s.weight }}">{{ s.p }}</span><span style="display: block; font-size: 26px">{{ s.c }}</span></span>${["a", "b", "c"].map((k, i) => `<span style="position: absolute; left: -8px; right: -8px; top: ${top + i * row}px; line-height: ${row}px; white-space: nowrap; font-size: {{ s.cols.size }}; font-weight: {{ s.cols.bold }}; color: {{ s.cols.${k}i }}">{{ s.cols.${k} }}</span>`).join("")}</button>`, 3)}</div>
${when("slides", `<span aria-hidden="true" style="position: absolute; top: 0; bottom: 0; right: 0; width: 26px; background: linear-gradient(to left, ${C.sheet}, ${C.sheet}00); pointer-events: none"></span><span aria-hidden="true" style="position: absolute; left: 0; top: ${top}px; bottom: 0; width: 118px; background: linear-gradient(to right, ${C.sheet} 74%, ${C.sheet}00); pointer-events: none"></span>`)}<span style="position: absolute; left: 0; top: 0; font-size: 15px; color: ${C.muted}; pointer-events: none">${["Consonant", "Vowel", "Tone"].map(label).join("")}</span>
<span ref="{{ ref.head }}" aria-hidden="true" style="position: absolute; top: 0; height: ${h}px; left: 176px; width: 2px; margin-left: -1px; background: ${C.accent}; pointer-events: none">${when("fits", `<span style="position: absolute; left: -6px; bottom: -7px; width: 14px; height: 14px; border-radius: 7px; background: ${C.accent}"></span>`)}</span>${range("ref.seek", "seek", "Move through the sounds", "position: absolute; left: 0; top: 0; width: 100%; height: 20px; opacity: 0; pointer-events: none")}</div>`; };
/** A row of small choices, the one in use underlined: the sentence to jump in, or the tones of a sound. */
const pick = (list, x, label, ink, bold, rule, size, gap) => `<div role="group" aria-label="${label}" style="flex: none; display: flex; justify-content: center; padding: 0 12px">${loop(list, "x", `<button type="button" aria-label="{{ x.label }}" aria-pressed="{{ x.on }}" onClick="{{ x.${x} }}" style="border: 0; background: none; padding: 0 ${gap}px; min-width: 22px; height: 44px; font-size: ${size}px; line-height: 44px; color: {{ x.${ink} }}; font-weight: {{ x.${bold} }}"><span style="padding-bottom: 3px; border-bottom: 2px solid {{ x.${rule} }}">{{ x.name }}</span><span style="font-weight: 400; color: ${C.fg}">{{ x.after }}</span></button>`, 5)}</div>`;
const strip = () => when("slides", pick("sy", "pickIt", "The whole sentence", "stripInk", "stripW", "stripLine", 20, 0)), toneRow = () => pick("tones", "go", "Tone", "ink", "w", "rule", 24, 14);
const practice = ({ pic = 214, label = 22, h = 110, above = "", below = "" }) => `<div style="flex: 1; min-height: 0; overflow-y: auto; display: flex; flex-direction: column">${mouth(pic, { over: `<b style="position: absolute; left: 16px; top: ${label}px; font-size: 38px; line-height: 1.1; color: ${C.fg}">{{ moment }}</b>` })}${above}${legend()}${tape(h)}${below}<div style="flex: none; display: flex; align-items: center; gap: 10px; padding: 6px 14px 4px">${playBtn(48)}${speed()}<span style="flex: 1"></span>${when("done", ring(46))}${youAll(46)}</div>
<div role="status" style="flex: none; display: flex; align-items: center; gap: 2px; padding: 4px 8px 0 18px">${when("fresh", `<span style="font-size: 16px; line-height: 1.4; color: ${C.muted}">{{ en }}</span>`, true)}${when("done", `<span style="flex: 1; min-width: 0"><b style="display: block; font-size: 17px; line-height: 1.3; color: {{ tipInk }}">{{ title }}</b><span style="display: block; font-size: 15px; line-height: 1.33">{{ tip }}</span></span>${btn(ic.ear(22), "Hear this syllable", "cur.hear", "color: {{ cur.hearInk }}")}${btn(ic.you(22), "Hear yourself say this syllable", "cur.mine", "color: {{ cur.mineInk }}")}`)}${note()}</div></div>${foot()}`;
const on = (sheet_, f) => { C = { ...C, sheet: sheet_ ? C.panel : C.bg }; return f(); };
const SCREENS = [
  ["Main", "The word page", () => on(false, () => page("没有", practice({ pic: 228, label: 12, h: 128 }))), { set: "meiyou" }, 1],
  ["One", "A single character: one common word with it", () => on(false, () => page("好", practice({ pic: 228, label: 12, h: 128 }))), { set: "hao" }, 1],
  ["Sound", "A sound in the pronunciation chart", () => on(true, () => sheet(practice({ above: toneRow(), h: 106 }), chart())), { set: "sheet", tone: 3 }, 0],
  ["Sentence", "A sentence, from reading", () => on(true, () => sheet(practice({ h: 106, below: strip() }), reader())), { set: "sentence" }, 3],
  ["SentenceLong", "A longer sentence", () => on(true, () => sheet(practice({ h: 106, below: strip() }), reader("今天天气很好，他想和朋友去喝茶。"))), { set: "long" }, 7],
];

// ---------- boards
const bareCode = f => here(f).split("if (globalThis.process")[0].replace(/^import .*$/gm, "").replace(/^export /gm, "");
const LIB = `${bareCode("mouth.mjs")}\nconst { human, SETS } = (() => { ${bareCode("human.mjs")}\nreturn { human, SETS }; })();`;
const file = (title, body, logic, w, h, props = {}) => `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<title>${title}</title>
<script src="./support.js"></script>
</head>
<body>
<x-dc>
<helmet>
<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Source+Sans+3:wght@400;500;600;700&amp;display=swap">
<style>
body{margin:0}
button{font-family:inherit;cursor:pointer}
a{color:#A53A2B}a:hover{color:#7E2B22}
button:focus-visible,input:focus-visible{outline:3px solid #2B5F9E;outline-offset:2px}
</style>
</helmet>
${body}
</x-dc>
<script type="text/x-dc" data-dc-script data-props='${JSON.stringify({ ...props, $preview: { width: w, height: h } })}'>
${logic}
</script>
</body>
</html>
`;
const LOGIC = here("round4-logic.js").replace("/*LIB*/", () => LIB).replace("/*DATA*/", () => DATA).replace("CLIPS_URL", CLIPS).replace("note: st.note,", "note: st.note, noop: () => {},");
const boards = {}, put = (name, page_, x, y, w, h, title, body, start, live = true) => { writeFileSync(`${OUT}/project/${name}.dc.html`, file(title, body, start ? LOGIC.replace("/*START*/", () => JSON.stringify(start)).replace("/*INK*/", () => JSON.stringify(ink())) : "class Component extends DCLogic { renderVals() { return {}; } }", w, h)); boards[name + ".dc.html"] = { x, y, w, h, title, page: page_, ...(live ? { is_interactive: true } : {}) }; };
const ROWS = [["", "after one try", LIGHT_PAGE, true], ["Start", "before the first try", LIGHT_PAGE, false], ["Dark", "dark", DARK_PAGE, true]];
ROWS.forEach(([end, when_, look, tried], r) => SCREENS.forEach(([name, title, draw, start, worst], i) => { C = look; put(name + end, "screens", i * 470, r * 1000, 390, 844, `${title}, ${when_}`, draw(), { ...start, ...(tried ? { tries: 1, phase: "done", pick: worst } : {}) }); }));
C = LIGHT_PAGE;

// the mouth: before and after, still pictures
const shots = [["ü", at(plan("n", "v", TIMES.nv3), TIMES.nv3[3] - 200)], ["a", at(plan("m", "a", TIMES.ma3), TIMES.ma3[3] - 180)], ["q", at(plan("q", "i", TIMES.qi1), 140)], ["sh", at(plan("sh", "ir", TIMES.shi4), TIMES.shi4[1] + 90)], ["m", at(plan("m", "a", TIMES.ma3), TIMES.ma3[1] + 30)]];
const pics = (name, sub, draw, ground) => `<section style="display: flex; flex-direction: column; gap: 10px"><div style="display: flex; align-items: baseline; gap: 12px"><h2 style="margin: 0; font-size: 24px">${name}</h2><span style="font-size: 17px; color: ${C.muted}">${sub}</span></div><div style="display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 12px">${shots.map(([t, p]) => `<div style="position: relative; border-radius: 16px; overflow: hidden; background: ${ground}">${draw(p)}<b style="position: absolute; left: 12px; top: 6px; font-size: 26px; color: ${ground === SETS.night.ground ? "#EAE4D8" : "#2B3A40"}">${t}</b></div>`).join("")}</div></section>`;
const at5 = `viewBox="${VIEW}" aria-hidden="true" style="display: block; width: 100%"`;
put("Mouth", "drawing", 0, 0, 1480, 750, "The mouth", `<div style="box-sizing: border-box; width: 1480px; height: 750px; padding: 36px 40px; background: ${C.bg}; color: ${C.fg}; font-family: ${FONT}; display: flex; flex-direction: column; gap: 26px">${pics("Now in the app", "The jaw drops far, and nothing is seen behind the front teeth", p => asSvg("plain", p, LOOKS.plain, `viewBox="-74 86 410 238" preserveAspectRatio="xMidYMid slice" aria-hidden="true" style="display: block; width: 100%; height: 161px"`), LOOKS.plain.back)}${pics("New", "The teeth curve away into the mouth, the lips are soft, one line runs around the whole face, and there is no skin colour", p => humanSvg(p, SETS.paper, at5), SETS.paper.ground)}${pics("New, on a dark page", "The same drawing in the colours of the dark theme", p => humanSvg(p, SETS.night, at5), SETS.night.ground)}</div>`, null, false);

// the tones: before and after
const Y = l => 32 - (l - 3) * 11.2, path = (v, a = 5, b = 95) => smooth(v.map((l, i) => [a + (b - a) * i / (v.length - 1), Y(l)])), band = ({ v, w }) => path(v.map((l, i) => Math.min(5.4, l + w[i]))) + "L" + smooth(v.map((l, i) => [5 + 90 * i / 15, Y(Math.max(.6, l - w[i]))]).reverse()).slice(1) + "Z";
const graph = (g, t, withBand, h = 150) => `<svg aria-hidden="true" viewBox="0 0 100 64" preserveAspectRatio="none" style="display: block; width: 100%; height: ${h}px">${rules()}${withBand ? `<path d="${band(g)}" fill="${C.tones[t - 1]}" opacity=".15"></path>` : ""}${stroke(path(g.v), C.tones[t - 1], 5)}</svg>`;
const real = CURVES.words.mei2_you3, cut = (a, b) => { const p = real.runs.flatMap(q => q.slice(1).map((l, i) => [q[0] + i * 20, l])).filter(q => q[0] >= a && q[0] <= b); return seq(x => p[Math.round(x * (p.length - 1))][1]); };
const names = ["1st", "2nd", "3rd", "4th"], rowOf = (name, sub, cells) => `<section style="display: flex; flex-direction: column; gap: 10px"><div style="display: flex; align-items: baseline; gap: 12px"><h2 style="margin: 0; font-size: 24px">${name}</h2><span style="font-size: 17px; color: ${C.muted}">${sub}</span></div><div style="display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)) 28px minmax(0, 1fr) minmax(0, 1fr); gap: 12px">${cells.map(c => c ? `<div style="border: 1px solid ${C.line}; border-radius: 16px; background: ${C.panel}; padding: 12px 10px 8px">${c[0]}<div style="text-align: center; font-size: 18px; font-weight: 600; margin-top: 6px">${c[1]}</div></div>` : "<span></span>").join("")}</div></section>`;
put("Tones", "drawing", 0, 870, 1480, 620, "The tones", `<div style="box-sizing: border-box; width: 1480px; height: 620px; padding: 36px 40px; background: ${C.bg}; color: ${C.fg}; font-family: ${FONT}; display: flex; flex-direction: column; gap: 30px">${rowOf("Now in the app", "One speaker's recordings. In 没有 the cut is in the wrong place, so the 2nd tone falls again", [...[1, 2, 3, 4].map(t => [graph({ v: CURVES.typical[t] }, t, false), names[t - 1]]), null, [graph({ v: cut(290, 690) }, 2, false), "没 méi"], [graph({ v: CURVES.typical["2 3"][1] }, 3, false), "有 yǒu"]])}${rowOf("New", "Two thirds textbook, one third recordings. The band is how far native speech strays from its own middle", [...[1, 2, 3, 4].map(t => [graph(ALONE[t], t, true), names[t - 1]]), null, [graph(guideOf([2, 3], 0), 2, true), "没 méi"], [graph(guideOf([2, 3], 1), 3, true), "有 yǒu"]])}</div>`, null, false);

const notes = {
  n1: { page: "screens", x: 0, y: -240, w: 390, text: "Every screen is the same layout. A word fits, so it stays and you drag the line over it. A sentence does not fit, so the line stays and the sounds slide by: drag those." },
  n2: { page: "screens", x: 470, y: -240, w: 390, text: "A single character is never scored alone: the tab takes one common word with it. In the chart, each tone has a word of its own too." },
  n3: { page: "screens", x: 940, y: -240, w: 390, text: "Play, tap a sound, then the microphone: the second try is better. The scores and your voice are examples; nothing is recorded." },
};
const canvas = { v: 3, createdOnFiles: { v: 1, at: new Date().toISOString().slice(0, 19) + "Z" }, title: "Pronunciation practice: word tab, sounds and tones", launch: { view: "canvas", page: "screens" }, pages: [{ id: "screens", name: "Screens" }, { id: "drawing", name: "Mouth and tones" }], boards, order: Object.keys(boards), notes, designSystems: [] };
writeFileSync(OUT + "/project/canvas.json", JSON.stringify(canvas, null, 1));
console.log(Object.keys(boards).length, "boards");
