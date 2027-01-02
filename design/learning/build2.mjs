// Builds the boards of the second round and puts their pages in front of the first round's.
// usage: node build2.mjs <folder> <url of more.json> <url of clips.json> <canvas.json of the first round>
import { readFileSync, writeFileSync, mkdirSync } from "node:fs";
import { C, FONT, col } from "./kit.mjs";
import * as core from "./core.mjs"; import * as home from "./home.mjs"; import * as lists from "./lists.mjs"; import * as cards from "./cards.mjs"; import * as words from "./words.mjs"; import * as listen from "./listen.mjs"; import * as pron from "./pron.mjs"; import * as misc from "./misc.mjs";
import * as logic from "./r2logic.mjs"; import * as v from "./r2view.mjs";
const [, , OUT, MORE, CLIPS, OLD] = process.argv, J = f => JSON.parse(readFileSync(new URL(f, import.meta.url))), D = J("data.json"), D2 = J("data2.json"), T = J("../pronunciation/curves.json").typical;
mkdirSync(OUT + "/project", { recursive: true });
const DOT = ["。"], sentences = [{ w: [["我", "wo3"], ["在", "zai4"], ["等", "deng3"], ["火车", "huo3 che1"], DOT], en: "I'm waiting for the train." }, { w: [["请", "qing3"], ["给", "gei3"], ["我", "wo3"], ["菜单", "cai4 dan1"], DOT], en: "Please give me the menu." }, { w: [["这", "zhe4"], ["方便", "fang1 bian4"], ["得", "de5"], ["多", "duo1"], ["了", "le5"], DOT], en: "This is much more convenient." }, { w: [["我", "wo3"], ["的", "de5"], ["行李", "xing2 li5"], ["丢", "diu1"], ["了", "le5"], DOT], en: "I lost my luggage." }, { w: [["到", "dao4"], ["机场", "ji1 chang3"], ["有", "you3"], ["多", "duo1"], ["远", "yuan3"], ["？"]], en: "How far is it to the airport?" }];
/* half a year of made-up practice, the same on every build */
let seed = 7; const rnd = () => (seed = (seed * 16807) % 2147483647) / 2147483647, cardsN = [], learnt = []; for (let i = 0; i < 182; i++) { const g = .35 + .65 * i / 181, off = rnd() < .3 - .12 * g || (i > 70 && i < 79); cardsN.push(off ? 0 : Math.round(5 + rnd() * 27 * g)); learnt.push(off ? 0 : Math.round(rnd() * 2.700 * g)); }
D.words["机场"].d = ["airport; airfield"];
const LIB = { words: D.words, groups: D.groups, examples: D.examples, hsk: D.hsk, sentences, tones: T, pairs: Object.fromEntries(Object.entries(T).filter(([k]) => k.includes(" "))), pos: D2.pos, ex: D2.ex, chars: D2.chars, charN: D2.charN, gram: D2.gram, gramN: D2.gramN, practice: { cards: cardsN, learned: learnt } };
const SIZE = { phone: { w: 360, h: 800, nav: 0, min: 0, def: 0, cw: 296, ch: 128, cal: 18 }, side: { w: 800, h: 360, nav: 76, min: 300, def: 372, cw: 360, ch: 116, cal: 21 }, pad: { w: 1376, h: 1032, nav: 206, min: 380, def: 540, cw: 544, ch: 230, cal: 26 }, tall: { w: 1032, h: 1376, nav: 76, min: 340, def: 478, cw: 428, ch: 200, cal: 24 } };
const PICK = { home: "b", card: "c", save: "a", lists: "d", deck: "a", answer: "a", miss: "a", fresh: "a", known: "b", rad: "a", subs: "a", land: "d", pron: "f", ex: "a", first: "d", note: "a", page: "b", tabs: "b", find: "a", two: "a", shelf: "a", lhead: "b", chart: "a" };
const NAMES = {
  first: ["Message on the first page", { a: "Set up", b: "What is new", c: "Review", d: "None" }], note: ["Style of the message", { a: "Card", b: "One thing at a time", c: "One line", d: "Under the search field" }], page: ["Word page", { a: "Icons", b: "List name in the bar", c: "Lists under the HSK line", d: "One status", e: "Bar at the thumb" }], tabs: ["HSK tabs", { a: "Tabs under the title", b: "Tabs are the bar", c: "Level as the title" }],
  find: ["Finding a radical", { a: "Icon in the bar", b: "Pull down", c: "Always there", d: "At the thumb" }], two: ["Radicals in two panes", { a: "The list stays", b: "The pages move along" }], shelf: ["Saved", { a: "Small cards", b: "One panel per list", c: "The newest three" }], lhead: ["Top of a list", { a: "Yes and no", b: "Settings behind a button", c: "Rows on a card", d: "Words and sentences as tabs" }], chart: ["Progress", { a: "Line", b: "Weeks", c: "Days", d: "On the first page" }] };
const KEYS = new Set(Object.keys(NAMES)), again = ["first", "W", "S", "v_shell", "press"];
const fn = (r, rename = []) => Object.entries(r).map(([k, f]) => { let s = f.toString(); if (!/^(async\s+)?[\w$]+\s*\(/.test(s)) throw Error("not a method: " + k); if (rename.includes(k)) s = s.replace(k + "(", k + "1("); return s.replaceAll(/this\.setState\(\{ sheet: \{ kind: "word", w: (\w+) \} \}\)/g, "this.peek($1)"); }).join("\n");
const mark = `mark(k) { return k.split(" ").map(s => { const t = +s.slice(-1); let b = s.slice(0, -1); if (t === 5) return b; const i = /[ae]/.test(b) ? b.search(/[ae]/) : b.includes("ou") ? b.indexOf("o") : b.length - 1 - [...b].reverse().findIndex(c => "iouü".includes(c)); return b.slice(0, i) + (b[i] + "\\u0304\\u0301\\u030c\\u0300"[t - 1]).normalize("NFC") + b.slice(i + 1); }).join(" "); }`;
const PAGES2 = { search: v.search, settings: v.settings, saved: v.saved, list: v.list, hsk: v.hsk, radicals: v.radicals, cards: v.deck, ocr: () => v.ocr(misc.ocr), subs: listen.subs, read: misc.read }, NARROW = { session: cards.session, lesson: listen.lesson, ex: listen.ex, pron: pron.pron, drill: pron.drill }, RIGHT = { word: v.word, radical: v.radical, known: v.known };
const MODS = { cards: "cards", session: "cards", subs: "listen", lesson: "listen", ex: "listen", pron: "pron", drill: "pron" }, boards = {};
function board(name, { title, size = "phone", has = [], v: own = {}, start = {}, all = false }) {
  const Z = SIZE[size], V = { ...PICK, ...own }, two = size !== "phone"; Object.assign(core.ctx, { V, all, keys: KEYS, land: two, size, nav: Z.nav, chartH: Z.ch, card: v.card2 });
  const screens = [...new Set(["search", "word", ...has])], mods = [...new Set(["home", "lists", "words", "misc", "cards", ...screens.map(s => MODS[s]).filter(Boolean)])], in_ = o => screens.filter(s => o[s]);
  const narrow = in_(NARROW).map(s => size === "phone" ? NARROW[s]() : size === "side" ? "" : `<sc-if value="{{ at.${s} }}" hint-placeholder-val="{{ false }}"><div style="flex:1;min-height:0;display:flex;justify-content:center"><div style="width:420px;${col}">${NARROW[s]()}</div></div></sc-if>`).join("\n");
  const left = in_(PAGES2).map(s => PAGES2[s]()).join("\n") + narrow + (two ? (screens.includes("radical") ? v.radical(false) : "") : in_(RIGHT).map(s => RIGHT[s](false)).join("\n")), right = two ? in_(RIGHT).map(s => RIGHT[s](true)).join("\n") : "";
  const props = { ...(all ? Object.fromEntries(Object.entries(NAMES).map(([k, [, m]]) => [k, { editor: "enum", options: Object.entries(m).map(([l, t]) => l.toUpperCase() + " · " + t), default: V[k].toUpperCase() + " · " + m[V[k]] }])) : {}), $preview: { width: Z.w, height: Z.h } };
  const js = `class Component extends DCLogic {
LAND = false; TWO = ${two}; ROOM = ${Z.w - Z.nav}; MINW = ${Z.min}; DEFW = ${Z.def}; CW = ${Z.cw}; CH = ${Z.ch}; CALW = ${Z.cal};
HAS = ${JSON.stringify(Object.fromEntries(screens.map(s => [s, 1])))};
LATER = ${JSON.stringify(size === "side" ? { session: 1, lesson: 1, ex: 1, pron: 1, drill: 1 } : {})};
${mark}
lib() { return this._lib ??= { ...${JSON.stringify(LIB)}, mark: k => this.mark(k) }; }
C() { return ${JSON.stringify(C)}; }
base() { return ${JSON.stringify(V)}; }
url(k) { return k === "clips" ? "${CLIPS}" : "${MORE}"; }
${fn(core.run, again)}
${mods.map(m => fn({ home, lists, cards, words, listen, pron, misc }[m].run, ["L"])).join("\n")}
${fn(logic.run)}
V(k) { const own = (this.props || {})[k]; return own ? String(own)[0].toLowerCase() : this.base()[k]; }
state = this.first(${JSON.stringify(start)});
renderVals() { const o = this.v_shell(), r = this.rt(); this.fill(o, this.at()); if (r) this.fill(o, r); return o; }
}`;
  if (js.includes("</script")) throw Error("script end in " + name);
  const html = `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<title>${title}</title>
<script src="./support.js"></script>
</head>
<body>
<x-dc>
<helmet>
<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Source+Sans+3:wght@400;500;600;700&display=swap">
<style>
body{margin:0}
button{cursor:pointer;-webkit-tap-highlight-color:transparent}
button:focus-visible,input:focus-visible,[tabindex]:focus-visible{outline:3px solid ${C.blue};outline-offset:2px}
input::placeholder{color:${C.muted};opacity:1}
*{scrollbar-width:none}
*::-webkit-scrollbar{display:none}
@keyframes rise{from{transform:translateY(40px);opacity:0}to{transform:none;opacity:1}}
@keyframes side{from{transform:translateX(40px);opacity:0}to{transform:none;opacity:1}}
@keyframes open{from{transform:translateY(-6px);opacity:0}to{transform:none;opacity:1}}
@keyframes beat{50%{opacity:.35;transform:scale(1.050)}}
@keyframes draw{from{opacity:0}to{opacity:1}}
@media (prefers-reduced-motion:reduce){*{animation:none!important;transition:none!important}}
</style>
</helmet>
<div ref="{{ root }}" style="position:relative;width:${Z.w}px;height:${Z.h}px;overflow:hidden;background:${C.bg};color:${C.fg};font-family:${FONT};font-size:16px;${col}">
${v.frame(left, right)}
${v.overlays()}
</div>
</x-dc>
<script type="text/x-dc" data-dc-script data-props='${JSON.stringify(props).replaceAll("'", "&#39;")}'>
${js}
</script>
</body>
</html>
`;
  writeFileSync(`${OUT}/project/${name}.dc.html`, html); boards[name] = { title, w: Z.w, h: Z.h, size: html.length };
}

/* ---------- the boards, page by page ---------- */
const PAGES = [], page = (id, name, rows) => PAGES.push({ id, name, rows }), at = (...s) => ({ stack: s }), TAG = { phone: "", side: "Side", pad: "Pad", tall: "Tall" }, WORD = { phone: "Phone", side: "Phone held sideways", pad: "13-inch iPad", tall: "13-inch iPad, upright" };
/** The variants of one thing in one size. Notes only stand under the first size they are shown in. */
const set = (prefix, key, size, opt, notes, only) => Object.entries(NAMES[key][1]).filter(([k]) => (only || Object.keys(notes)).includes(k)).map(([k, t]) => { const n = prefix + k.toUpperCase() + TAG[size]; const more = typeof opt === "function" ? opt(k, size) : opt; board(n, { ...more, size, title: `${k.toUpperCase()} · ${t}`, v: { ...more.v, [key]: k } }); return [n, notes[k] || ""]; });
const one = (name, size, title, opt, note = "") => { const n = name + TAG[size]; board(n, { ...opt, size, title }); return [n, note]; };
const EVERY = [...Object.keys(PAGES2), ...Object.keys(NARROW), ...Object.keys(RIGHT)], BOOK = ["settings", "saved", "list", "hsk", "radicals", "radical", "known", "cards"];

page("r2", "New: everything together", [
  ["Everything together, with your choices", [one("Next", "phone", "Phone", { all: true, has: EVERY, v: { first: "a" }, start: { level: 0 } }, "Press Play and use it like the app. Tweaks swaps the parts that still have variants."), one("Next", "side", "Phone held sideways", { all: true, has: EVERY, v: { first: "a" }, start: { level: 0 } }, "One panel until you tap a word. Then pull the line between the two: it stops at 300 points on either side.")]],
  ["On a 13-inch iPad", [one("Next", "pad", "13-inch iPad", { all: true, has: EVERY, v: { first: "a" }, start: { level: 0 } }, "Same rule as sideways: the second pane only comes with something to show, and each side keeps at least 380 points."), one("Next", "tall", "13-inch iPad, upright", { all: true, has: EVERY, v: { first: "a" }, start: { level: 0 } }, "Two halves to begin with. Names under the icons, because there is less width.")]]]);

const noteN = { a: "My pick. All three questions at once, answered where they stand. Everything else on the page keeps its place.", b: "One question, large answers. Friendliest for a new user, but it changes while you use it.", c: "Takes one line. The questions open in a sheet. Easy to overlook, which for a review is fine.", d: "One sentence you correct by tapping the red words. Part of the search field, so it can't be mistaken for a word card." }, kind = m => () => ({ has: [...BOOK], v: { first: m }, start: m === "a" ? { level: 0 } : {} });
page("r2home", "New: messages on the first page", [
  ["Set up: stays until you press Done", set("Setup", "note", "phone", kind("a"), noteN)],
  ["What is new: after an update", set("News", "note", "phone", kind("b"), { a: "Three lines. Tapping one goes there.", b: "One feature at a time, with a small picture of it.", c: "One line. Tap for the whole list.", d: "Three buttons under the search field." })],
  ["A review: only if the app came from a store", set("Rate", "note", "phone", kind("c"), { a: "Says why, then one button. The cross closes it for good.", b: "Same words, more colour. Asks for more attention than it should.", c: "My pick here: smallest request, smallest card.", d: "One sentence under the search field." })],
  ["Phone held sideways", set("Setup", "note", "side", kind("a"), noteN).map(([n]) => [n, ""])],
  ["13-inch iPad", set("Setup", "note", "pad", kind("a"), noteN).map(([n]) => [n, ""])]]);

const pg = (k, s) => ({ has: ["saved", "list", "settings"], start: s === "phone" ? { stack: [{ s: "word", w: "方便" }] } : { query: "fang", right: [{ s: "word", w: "方便" }] } }), pageN = { a: "Two icons beside Share. A filled star means saved, and tapping it shows the lists.", b: "My pick. Like A, and the star carries the name of the list. Tap it to change the list.", c: "Icons above, the lists in full below the HSK line. Only there when the word is saved.", d: "One button for both: Add, Learning or Known. Calm, but everything takes two taps.", e: "Your thumb reaches them, and there is room for words. Costs a strip at the bottom." };
page("r2word", "New: word card and word page", [
  ["The word card, with a bubble that names the tick", [one("Tick", "phone", "Phone", { has: ["settings", "saved", "list"], start: { query: "nh", mine: { 买单: 1, 女孩: 1 } } }, "Tap a tick. The bubble floats above it for a second and a half, and nothing moves. Tapping again takes it back, so there is no message at the bottom."), one("Tick", "side", "Phone held sideways", { has: ["settings", "saved", "list"], start: { query: "nh", mine: { 女孩: 1 } } })]],
  ["The word page: known and saved in the top bar, HSK back under the reading", set("Page", "page", "phone", pg, pageN)], ["Phone held sideways", set("Page", "page", "side", pg, pageN).map(([n]) => [n, ""])], ["13-inch iPad", set("Page", "page", "pad", pg, pageN).map(([n]) => [n, ""])]]);

const hk = (k, s) => ({ has: ["hsk", "known", "settings"], start: { stack: [{ s: "hsk" }], hskAt: 2, level: 1, ...(s === "phone" ? {} : { right: [{ s: "word", w: "机场" }] }) } }), hskN = { a: "Title, then tabs, then levels. Familiar, but three rows before the first word.", b: "My pick. The tabs stand in the bar. The levels say HSK themselves, so the title can go.", c: "The quietest. The level is the title, and tapping it shows the others. Changing level takes two taps." };
page("r2hsk", "New: HSK and known words", [
  ["Tabs instead of a switch, no ticks on the levels", set("Level", "tabs", "phone", hk, hskN)], ["Phone held sideways", set("Level", "tabs", "side", hk, hskN).map(([n]) => [n, ""])], ["13-inch iPad", set("Level", "tabs", "pad", hk, hskN).map(([n]) => [n, ""])],
  ["Marking whole levels: only here, from Settings or the first page", [one("Wall", "phone", "Phone", { has: ["known", "settings", "hsk"], start: { stack: [{ s: "settings" }, { s: "known" }], level: 2 } }, "Your choice, unchanged. Pull the line or tap a level."), one("Wall", "side", "Phone held sideways", { has: ["known", "settings", "hsk"], start: { stack: [{ s: "settings" }], right: [{ s: "known" }], level: 2 } }), one("Wall", "pad", "13-inch iPad", { has: ["known", "settings", "hsk"], start: { stack: [{ s: "settings" }], right: [{ s: "known" }], level: 2 } })]]]);

const nh = (o, t) => ({ has: ["saved", "list", "settings"], start: { query: "nh", put: "男孩", ...o, toast: t } }), svN = { a: "My pick. Yours, tidied: tone colours on characters and pinyin, room above the meaning.", b: "Each list is one panel. Fewer borders, so it looks calmer.", c: "No sliding sideways: the newest three as lines, the rest behind More." }, lsN = { a: "Two buttons that are either filled with a tick or not. Tapping the filled one asks where new words should go instead.", b: "My pick. The count and “new words land here” are one line under the name. The switches sit behind the button at the right.", c: "Everything in rows, nothing hidden. Pushes the words down.", d: "The counts become tabs when a list has both kinds. A list of only words looks like B." }, li = (k, s) => ({ has: ["saved", "list", "settings", "cards", "session"], start: { tab2: k === "d" ? "sentences" : "words", ...at({ s: "saved" }, { s: "list", id: "travel" }), ...(s === "pad" ? { right: [{ s: "word", w: "机场" }] } : {}) } });
page("r2saved", "New: saving and lists", [
  ["The message names the word and the list", [one("Said", "phone", "Saved", nh({}, { w: "男孩", text: "saved to My words", act: "Change" }), "Tap the star on any card. Hold it to choose lists."), (board("SaidOut", { title: "Removed, in one list", ...nh({ put: null }, { w: "男孩", text: "removed from My words", act: "Undo" }) }), ["SaidOut", "The same message when it goes."]), (board("SaidTwo", { title: "Removed from one of two lists", has: ["saved", "list", "settings"], start: { into: { mine: ["机场"] }, out: { travel: ["机场"] }, ...at({ s: "saved" }, { s: "list", id: "travel" }), toast: { w: "机场", text: "removed from Travel. Still in My words", act: "Undo" } } }), ["SaidTwo", "On the page of a list the star only takes the word out of that list, and says where it still is. Elsewhere it takes it out of all, and names them."]), one("Said", "side", "Phone held sideways", nh({}, { w: "男孩", text: "saved to My words", act: "Change" }))]],
  ["Saved: your shelves, tidied", set("Shelf", "shelf", "phone", { has: ["saved", "list", "settings", "cards", "session"], start: at({ s: "saved" }) }, svN)], ["The top of a list, and sentences built like word cards", set("Top", "lhead", "phone", li, lsN)],
  ["Phone held sideways", [...set("Shelf", "shelf", "side", { has: ["saved", "list", "settings", "cards", "session"], start: at({ s: "saved" }) }, svN, ["a", "b"]), ...set("Top", "lhead", "side", li, lsN, ["b", "d"])].map(([n]) => [n, ""])], ["Saved on a 13-inch iPad", set("Shelf", "shelf", "pad", { has: ["saved", "list", "settings", "cards", "session"], start: at({ s: "saved" }) }, svN).map(([n]) => [n, ""])], ["One list on a 13-inch iPad", set("Top", "lhead", "pad", li, lsN).map(([n]) => [n, ""])]]);

const rd = (k, s) => ({ has: ["radicals", "radical", "settings"], start: { ...at({ s: "radicals" }), ...(k === "a" ? { finding: false } : {}), ...(s === "pad" || s === "side" ? { right: [{ s: "radical", n: 85 }] } : {}) } }), fdN = { a: "My pick. One icon. It turns the bar into the field, so nothing has to slide under a see-through bar.", b: "Your first idea: pull the list down and the field appears above it. Nothing on the screen says so.", c: "Always visible. Simple, and costs one row of radicals.", d: "Where the thumb is, floating over the list. New to this app." };
page("r2rad", "New: radicals", [
  ["Finding a radical: by meaning, pinyin, or any character that has it", set("Find", "find", "phone", rd, fdN)], ["One radical: no HSK, as many columns as fit", [one("Rows", "phone", "Phone", { has: ["radicals", "radical", "settings"], start: at({ s: "radicals" }, { s: "radical", n: 85 }) }, "One column, grouped by the strokes that remain."), one("Rows", "side", "Phone held sideways", { has: ["radicals", "radical", "settings"], start: { ...at({ s: "radicals" }), right: [{ s: "radical", n: 85 }], rw: 420 } }, "Two when the pane is wide enough.")]],
  ["Phone held sideways", set("Find", "find", "side", rd, fdN).map(([n]) => [n, ""])],
  ["Two panes on a 13-inch iPad: where does a character open?", set("Both", "two", "pad", { has: ["radicals", "radical", "settings"], start: { ...at({ s: "radicals" }), right: [{ s: "radical", n: 85 }] } }, { a: "My pick. The list of radicals stays at the left. A character opens over the radical, and the arrow goes back.", b: "The radical moves to the left and the character opens at the right. You see both, and the list is one step back." })],
  ["Before anything is open", [one("Wide", "pad", "The list alone", { has: ["radicals", "radical", "settings"], start: at({ s: "radicals" }) }, "Three columns until you tap a radical."), ["BothBMoved", "B after tapping 海: the radical at the left, the character at the right."]].map(x => { if (x[0] === "BothBMoved") board("BothBMoved", { title: "B, one step further", size: "pad", v: { two: "b" }, has: ["radicals", "radical", "settings"], start: { ...at({ s: "radicals" }, { s: "radical", n: 85 }), right: [{ s: "word", w: "海" }] } }); return x; })]]);

const ch = { has: ["cards", "session", "saved", "list", "settings"], start: { tab: "cards" } }, chN = { a: "My pick. One number that grows, and the line it came along. Slide over it for any day.", b: "How much stuck each week. Shows effort, also in a week without much.", c: "Which days you practised. Good for habit, but an empty week looks like a reproach." };
page("r2prog", "New: progress", [
  ["On the flashcards page, once there is something to show", [...set("Grow", "chart", "phone", ch, chN), (board("GrowD", { title: "D · On the first page", v: { chart: "d" }, has: ["settings", "cards"], start: {} }), ["GrowD", "A small version on the first page. Goes with any of the three. Tap it for the whole picture."]), (board("GrowNone", { title: "Before there is progress", v: { chart: "d" }, ...ch }), ["GrowNone", "A new user sees only the cards. The numbers on this page are examples."])]],
  ["Phone held sideways", set("Grow", "chart", "side", ch, chN).map(([n]) => [n, ""])], ["13-inch iPad", set("Grow", "chart", "pad", ch, chN).map(([n]) => [n, ""])]]);

/* ---------- the canvas: new pages first, the first round behind them ---------- */
const canvas = JSON.parse(readFileSync(OLD, "utf8")), AFTER = { start: "First round: everything", home: "First round: home and card", saving: "First round: saving and lists", deck: "Waiting for you: flashcards", more: "First round: listening, known words", radicals: "First round: radicals", subs: "First round: subtitles, sideways", pron: "Waiting for you: pronunciation" };
canvas.pages = [...PAGES.map(({ id, name }) => ({ id, name })), ...canvas.pages.filter(p => !p.id.startsWith("r2")).map(p => ({ ...p, name: AFTER[p.id] || p.name }))]; let i = 0;
for (const { id, rows } of PAGES) { let y = 0; for (const [t, l] of rows) { let x = 0, high = 0; const noted = l.some(b => b[1]); canvas.notes["r2t" + ++i] = { kind: "title1", text: t, x: 0, y: y - 240, w: 1400, page: id }; for (const [n, note] of l) { const b = boards[n]; canvas.boards[n + ".dc.html"] = { x, y, w: b.w, h: b.h, title: b.title, page: id, is_interactive: true }; canvas.order.push(n + ".dc.html"); if (note) canvas.notes["r2n" + ++i] = { text: note, x, y: y + b.h + 40, w: b.w > 400 ? 300 : 240, page: id }; x += b.w + 80; high = Math.max(high, b.h); } y += high + 40 + (noted ? 260 : 40) + 280; } }
canvas.launch = { ...canvas.launch, page: "r2" };
writeFileSync(OUT + "/project/canvas.json", JSON.stringify(canvas, null, 1)); writeFileSync(OUT + "/boards2.json", JSON.stringify(PAGES.map(p => ({ name: p.name, rows: p.rows.map(([t, l]) => [t, l.map(([n]) => [n, boards[n].w, boards[n].h])]) }))));
const sizes = Object.values(boards).map(b => b.size); console.log(sizes.length, "boards,", Math.round(sizes.reduce((a, b) => a + b) / 1e5) / 10, "MB, largest", Math.max(...sizes), "canvas", JSON.stringify(canvas).length);
