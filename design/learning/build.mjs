// Builds the design page: every board is the same small app, opened at another place with another variant.
// usage: node build.mjs <folder> <url of more.json> <url of clips.json>
import { readFileSync, writeFileSync, mkdirSync, rmSync } from "node:fs";
import { C, FONT, col } from "./kit.mjs";
import * as core from "./core.mjs"; import * as home from "./home.mjs"; import * as lists from "./lists.mjs"; import * as cards from "./cards.mjs"; import * as words from "./words.mjs"; import * as listen from "./listen.mjs"; import * as pron from "./pron.mjs"; import * as misc from "./misc.mjs";
import * as M from "../pronunciation/mouth.mjs"; import { LOOKS, asSvg } from "../pronunciation/styles.mjs";
const [, , OUT, MORE, CLIPS] = process.argv, J = f => JSON.parse(readFileSync(new URL(f, import.meta.url))), D = J("data.json"), T = J("../pronunciation/curves.json").typical;
const DOT = ["。"], sentences = [{ w: [["我", "wo3"], ["在", "zai4"], ["等", "deng3"], ["火车", "huo3 che1"], DOT], en: "I'm waiting for the train." }, { w: [["请", "qing3"], ["给", "gei3"], ["我", "wo3"], ["菜单", "cai4 dan1"], DOT], en: "Please give me the menu." }, { w: [["这", "zhe4"], ["方便", "fang1 bian4"], ["得", "de5"], ["多", "duo1"], ["了", "le5"], DOT], en: "This is much more convenient." }, { w: [["我", "wo3"], ["的", "de5"], ["行李", "xing2 li5"], ["丢", "diu1"], ["了", "le5"], DOT], en: "I lost my luggage." }, { w: [["到", "dao4"], ["机场", "ji1 chang3"], ["有", "you3"], ["多", "duo1"], ["远", "yuan3"], ["？"]], en: "How far is it to the airport?" }];
const LIB = { words: D.words, groups: D.groups, examples: D.examples, hsk: D.hsk, sentences, tones: T, pairs: Object.fromEntries(Object.entries(T).filter(([k]) => k.includes(" "))) };
mkdirSync(OUT + "/project", { recursive: true });
/* the mouth as a list of shapes, so that the page can draw it in its own markup */
const shapes = p => [...asSvg("plain", { ...M.POSES[p], ms: 0 }, LOOKS.plain, "").matchAll(/<path ([^>]*)>/g)].map(m => { const a = k => m[1].match(new RegExp(`(?:^| )${k}="([^"]*)"`))?.[1]; return { d: a("d"), f: a("fill") || "none", s: a("stroke") || "none", w: a("stroke-width") || 0 }; });
writeFileSync(OUT + "/more.json", JSON.stringify({ radicals: D.radicals, strokes: D.strokes, mouths: Object.fromEntries("lipsShut lipTeeth ridge side teethGap behindGap frontGap back backGap a o e i u v".split(" ").map(p => [p, shapes(p)])) }));

const MODS = { home, lists, cards, words, listen, pron, misc };
const SCREENS = { search: ["home", home.search], settings: ["home", home.settings], word: ["", core.wordPage], saved: ["lists", lists.saved], list: ["lists", lists.listPage], cards: ["cards", cards.deck], session: ["cards", cards.session], known: ["words", words.known], hsk: ["words", words.hsk], radicals: ["words", words.radicals], radical: ["words", words.radical], subs: ["listen", listen.subs], lesson: ["listen", listen.lesson], ex: ["listen", listen.ex], pron: ["pron", pron.pron], drill: ["pron", pron.drill], ocr: ["misc", misc.ocr], read: ["misc", misc.read], names: ["misc", misc.names] };
const PICK = { home: "c", card: "c", save: "a", lists: "a", deck: "a", answer: "a", miss: "a", fresh: "a", known: "a", rad: "a", subs: "a", land: "a", pron: "f", ex: "a" };
const NAMES = {
  home: ["Home", { a: "Four tiles", b: "Word of the day first", c: "Live tiles", d: "Big characters", e: "Contents table" }], card: ["Word card", { a: "Three round buttons", b: "Row with names", c: "Listen above, two below", d: "Tick and bookmark", e: "Swipe", f: "One status" }], save: ["Saving", { a: "Message and sheet", b: "Hold and slide", c: "Lists in the card", d: "Shelf at the thumb" }], lists: ["Saved lists", { a: "Rows with a switch", b: "Covers", c: "Filter", d: "Shelves" }],
  deck: ["Flashcards", { a: "One stack", b: "Straight in", c: "Timeline", d: "Pick how", e: "Main deck and others" }], answer: ["Answering", { a: "Write, then pinyin", b: "Both at once", c: "Say it", d: "Turn it over" }], miss: ["After a mistake", { a: "Pick from four", b: "Trace it", c: "Side by side" }], fresh: ["New words", { a: "Ask first", b: "Meet first", c: "Sort first" }],
  known: ["Known words", { a: "Ladder", b: "Wall", c: "Quick check", d: "On the HSK page" }], rad: ["Radicals", { a: "A to Z rows", b: "Stroke grid", c: "Dense index", d: "Most used first" }], subs: ["Subtitles", { a: "Whole screen", b: "Film", c: "Pinyin and replay" }], pron: ["Pronunciation", { a: "Check-up", b: "Something to say", c: "Two sounds", d: "Echo", e: "Map of sounds", f: "Together" }] };
const fn = r => Object.values(r).map(f => { const s = f.toString(); return /^(async\s+)?[\w$]+\s*\(/.test(s) ? s : (() => { throw Error("not a method: " + s.slice(0, 80)); })(); }).join("\n");
const mark = `mark(k) { return k.split(" ").map(s => { const t = +s.slice(-1); let b = s.slice(0, -1); if (t === 5) return b; const i = /[ae]/.test(b) ? b.search(/[ae]/) : b.includes("ou") ? b.indexOf("o") : b.length - 1 - [...b].reverse().findIndex(c => "iouü".includes(c)); return b.slice(0, i) + (b[i] + "\\u0304\\u0301\\u030c\\u0300"[t - 1]).normalize("NFC") + b.slice(i + 1); }).join(" "); }`;
const boards = {};
function board(name, { title, has, v = {}, start = {}, land = false, all = false, w = land ? 800 : 360, h = land ? 360 : 800 }) {
  const V = { ...PICK, ...v }; core.ctx.V = V; core.ctx.all = all; core.ctx.land = land;
  const screens = [...new Set(["search", "word", ...has])], mods = [...new Set(screens.map(s => SCREENS[s][0]).filter(Boolean))]; if (mods.includes("listen") && !mods.includes("cards")) mods.push("cards"); if (land && !mods.includes("misc")) mods.push("misc");
  const pages = land ? misc.land() + screens.filter(s => s !== "search").map(s => core.ctx.V && `${`<sc-if value="{{ at.${s} }}" hint-placeholder-val="{{ false }}">${misc.landPage(SCREENS[s][1]())}</sc-if>`}`).join("") : screens.map(s => SCREENS[s][1]()).join("\n");
  const props = { ...(all ? Object.fromEntries(Object.entries(NAMES).map(([k, [, m]]) => [k, { editor: "enum", options: Object.entries(m).map(([l, t]) => l.toUpperCase() + " · " + t), default: V[k].toUpperCase() + " · " + m[V[k]] }])) : {}), $preview: { width: w, height: h } };
  const sub = { ...LIB }; if (!screens.includes("hsk") && !screens.includes("known")) sub.hsk = {};
  const js = `class Component extends DCLogic {
LAND = ${land};
HAS = ${JSON.stringify(Object.fromEntries(screens.map(s => [s, 1])))};
${mark}
lib() { return this._lib ??= { ...${JSON.stringify(sub)}, mark: k => this.mark(k) }; }
C() { return ${JSON.stringify(C)}; }
base() { return ${JSON.stringify(V)}; }
url(k) { return k === "clips" ? "${CLIPS}" : "${MORE}"; }
startSession() { this.go("session"); }
${fn(core.run)}
${mods.map(m => fn(MODS[m].run)).join("\n")}
state = this.first(${JSON.stringify(start)});
renderVals() {
  const a = this.at().s, o = this.v_shell();
  if (a === "cards" && this.V("deck") === "b") Object.assign(o, this.v_session());
  if (this["v_" + a]) Object.assign(o, this["v_" + a]());
  if (this.LAND && a === "search") Object.assign(o, this.v_word(), this.v_land());
  return o;
}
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
button:focus-visible,input:focus-visible{outline:3px solid ${C.blue};outline-offset:2px}
input::placeholder{color:${C.muted};opacity:1}
*{scrollbar-width:none}
*::-webkit-scrollbar{display:none}
@keyframes rise{from{transform:translateY(40px);opacity:0}to{transform:none;opacity:1}}
@keyframes side{from{transform:translateX(60px);opacity:0}to{transform:none;opacity:1}}
@keyframes open{from{transform:translateY(-6px);opacity:0}to{transform:none;opacity:1}}
@keyframes beat{50%{opacity:.35;transform:scale(1.050)}}
@keyframes draw{from{opacity:0}to{opacity:1}}
@media (prefers-reduced-motion:reduce){*{animation:none!important;transition:none!important}}
</style>
</helmet>
<div ref="{{ root }}" style="position:relative;width:${w}px;height:${h}px;overflow:hidden;background:${C.bg};color:${C.fg};font-family:${FONT};font-size:16px;${col}">
${pages}
${land ? "" : core.navBar()}
${core.overlays()}
</div>
</x-dc>
<script type="text/x-dc" data-dc-script data-props='${JSON.stringify(props).replaceAll("'", "&#39;")}'>
${js}
</script>
</body>
</html>
`;
  writeFileSync(`${OUT}/project/${name}.dc.html`, html); boards[name] = { title, w, h, size: html.length };
}

/* ---------- the boards, page by page ---------- */
const PAGES = [];
const page = (id, name, rows) => PAGES.push({ id, name, rows });
/** A row: title, boards, and under each board what it is good and bad at. */
const set = (prefix, key, opt, notes) => Object.entries(NAMES[key][1]).filter(([k]) => notes[k]).map(([k, t]) => { const n = prefix + k.toUpperCase(); board(n, { ...opt, title: `${k.toUpperCase()} · ${t}`, v: { ...opt.v, [key]: k }, ...(opt.each?.(k) || {}) }); return [n, notes[k]]; });
const at = (...s) => ({ stack: s });

board("Main", { title: "Everything together", all: true, has: Object.keys(SCREENS).filter(s => s !== "names"), start: {} });
page("start", "Start here", [["Everything together", [["Main", "Press Play and use it like the app. Tweaks swaps every part for another variant."]]]]);
page("home", "Home and card", [
  ["Home before you type", set("Home", "home", { has: ["settings", "hsk", "radicals", "radical", "saved", "list"] }, { a: "The plainest. HSK, radicals, saved and pronunciation in four equal tiles, settings slim below.", b: "Something new comes first every day. Tiles are small, so grammar fits too.", c: "My pick. Each tile shows what is inside: your last words, the levels you know, real tones.", d: "The most colour. Shows the least about your own words.", e: "Six places in the space of two tiles. Quiet, but nothing pulls you in." })],
  ["The card: listen, known, save", set("Card", "card", { has: ["settings"], start: { query: "nh" }, each: k => k === "e" ? { start: { query: "nh", drag: { id: "女孩", dx: 92 } } } : k === "f" ? { start: { query: "nh", chip: "女孩" } } : {} }, { a: "All three in one row. Fast, but long words lose room.", b: "Every button has its name. Each card grows by 44 points, so fewer fit on the screen.", c: "My pick. Listen stays where it is today, known and save share the HSK line, so the card keeps its height.", d: "Tick at the left like a to-do list, ribbon at the corner, pinyin is the play button.", e: "The cleanest card. Swipe right for known, left to save. People have to be told once.", f: "One label instead of two buttons: Not yet, Learning, Known." })],
  ["Card C in other places", [["Page", ["word", { stack: [{ s: "word", w: "缘分" }] }, "Word page", "The same three with their names, right under the reading."]], ["Hsk", ["hsk", { stack: [{ s: "hsk" }] }, "HSK page", "A level can be marked as known in one tap."]], ["Ocr", ["ocr", { tab: "ocr" }, "Camera", "Tap a word in the picture or use its card."]], ["Read", ["read", { tab: "read", sheet: { kind: "word", w: "喜欢" } }, "Reading", "Tap a word in the text. Its card comes up with the same three buttons."]]].map(([n, [s, start, title, note]]) => { board("In" + n, { title, has: [s], start }); return ["In" + n, note]; })]]);
page("saving", "Saving and lists", [
  ["Tap the star to save, hold it to choose", set("Save", "save", { has: ["settings", "saved", "list"], each: k => ({ start: { query: "nh", ...{ a: { put: "男孩", toast: { text: "Saved to My words", act: "Change", w: "男孩" } }, b: { menu: { w: "男孩", top: 506, h: 44, hot: 1 } }, c: { put: "男孩", inline: "男孩" }, d: { put: "男孩", shelf: "男孩" } }[k] } }) }, { a: "My pick. Tap saves, the message offers Change. Holding opens the same sheet. Everybody finds it.", b: "Hold, slide to a list, let go. One movement, but there is nothing on the screen that tells you.", c: "Lists open inside the card. You see where the word went, and the cards below move down.", d: "The lists come to your thumb, wherever the card was." })],
  ["The saved words", set("Lists", "lists", { has: ["saved", "list", "settings"], start: at({ s: "saved" }) }, { a: "My pick. The flashcard switch is right on the list, so it is clear which lists feed your deck.", b: "Like albums. Pretty with many lists, but the switch is one tap away.", c: "Straight to the words. Lists are filters on top.", d: "Look into every list without opening it. Long with many lists." })]]);
page("deck", "Flashcards", [
  ["The flashcards tab: one main deck", set("Deck", "deck", { has: ["cards", "session", "lesson", "ex", "saved", "list"], start: { tab: "cards" } }, { a: "My pick. One number, one button. The lists that feed the deck are one tap below.", b: "No start page. The tab opens on the first question.", c: "Shows when each word returns. Good for trust, busy for daily use.", d: "Choose how to answer today: write, say, type both, or turn the card.", e: "The main deck is big, single lists can be studied on their own." })],
  ["Answering", set("Answer", "answer", { has: ["cards", "session"], start: { tab: "cards", stack: [{ s: "session" }] } }, { a: "My pick. Write with your finger (or the keyboard), then pinyin. A wrong tone gives a note and still counts. Try da1 for 大人.", b: "Both on one card. Faster, but the pinyin helps with the characters.", c: "Say it as often as you need. It names the syllable that is off, never the answer. Listening is acted here.", d: "Like Anki. Quick, but you judge yourself." })],
  ["After a mistake", set("Miss", "miss", { has: ["cards", "session"], start: { tab: "cards", stack: [{ s: "session" }] }, each: k => ({ start: { tab: "cards", stack: [{ s: "session" }], ses: "wrong" } }) }, { a: "My pick, and your idea: pick it out of four, then it comes back two cards later.", b: "Write over the character stroke by stroke. Slower, best for remembering how it is written.", c: "Your answer beside the right one, with the differing characters marked." })],
  ["Words you have never seen", set("Fresh", "fresh", { has: ["cards", "session"], each: k => ({ start: { tab: "cards", stack: [{ s: "session" }], ses: "fresh" } }) }, { a: "My pick. Every word is asked, with It's new to me as the way out. Words you already know take one answer.", b: "The word is shown and traced first, then asked two cards later. Kind, but slow for words you know.", c: "Swipe through the new words first. Only those you claim to know are asked at once." })]]);
page("more", "Listening and known words", [
  ["Practice beyond cards", [["ExL", "All four in a row, with your place kept.", "The lesson", { stack: [{ s: "lesson" }] }], ["ExA", "Tells tones and sounds apart. A wrong tap plays that one, so you hear the difference.", "A · Which one was it?", { stack: [{ s: "ex", k: "a" }] }], ["ExB", "Listening without any help from the screen. Characters or pinyin both count.", "B · Write what you hear", { stack: [{ s: "ex", k: "b" }] }], ["ExC", "Draw how the voice moves, then see the recording's line over yours.", "C · Draw the tone", { stack: [{ s: "ex", k: "c" }] }], ["ExD", "Uses the sentences you saved.", "D · Fill the gap", { stack: [{ s: "ex", k: "d" }] }]].map(([n, note, title, start]) => { board(n, { title, has: ["cards", "lesson", "ex"], start: { tab: "cards", ...start } }); return [n, note]; })],
  ["Which words do you know already?", set("Known", "known", { has: ["known", "settings", "hsk"], start: at({ s: "settings" }, { s: "known" }), each: k => k === "d" ? { start: { stack: [{ s: "hsk" }], hskAt: 2 } } : {} }, { a: "My pick. One tap on a level. Going down keeps the words you marked yourself.", b: "Pull the line to where the words get hard. You decide by looking at real words.", c: "For people who don't know their level: eight words, yes or no.", d: "No separate page: mark a level where you see its words. Goes well with A." })]]);
page("radicals", "Radicals", [
  ["The list", set("Rad", "rad", { has: ["radicals", "radical"], start: at({ s: "radicals" }) }, { a: "My pick. A to Z with the letter rail you know from HSK, and a switch to strokes.", b: "By stroke count, four in a row. For looking up a character you can't read.", c: "All of them on two screens, like the first page of a paper dictionary. Small to hit.", d: "The most useful first, with characters that contain it. No rail." })],
  ["One radical: characters by the strokes that remain", set("One", "rad", { has: ["radicals", "radical"], start: at({ s: "radicals" }, { s: "radical", n: 85 }) }, { a: "Reading and meaning on every row.", b: "More on the screen, meanings one tap away.", c: "Only characters. Fastest when you know the shape.", d: "Coloured by HSK level, with a filter." })]]);
page("subs", "Subtitles and sideways", [
  ["Listening gets the whole screen again", [...set("Subs", "subs", { has: ["subs"], start: { tab: "subs", said: 13 } }, { a: "My pick. As it was before: microphone on top, large text, every word can be tapped.", b: "Dark, the newest line largest. To lay between two people. Buttons fade while it listens.", c: "Pinyin above every word and a button to hear each sentence again. For studying, less for talking." }), (board("Names", { title: "Names for the tab", has: ["names", "subs"], start: { stack: [{ s: "names" }] } }), ["Names", "Subtitles is my pick too. It says what you get."])]],
  ["A phone held sideways", (board("Land0", { title: "Before you tap", land: true, has: ["settings", "hsk", "radicals", "radical", "saved", "list"], start: { query: "nh" } }), [["Land0", "One panel, the whole width. Nothing stands empty. Tap a word."]]).concat(Object.entries({ a: ["Panel when needed", "My pick. The list has the full width until you tap a word, then it moves over."], b: ["Card on top", "The list never moves. Part of it is covered."], c: ["Nothing at the side", "No bar and no panel. A word takes the whole width."], d: ["Pull the line", "Like A, and you choose the width. Pull it to the edge to close."] }).map(([k, [t, n]]) => { board("Land" + k.toUpperCase(), { title: `${k.toUpperCase()} · ${t}`, land: true, has: ["settings", "hsk", "radicals", "radical", "saved", "list"], v: { land: k }, start: { query: "nh", side: "女孩" } }); return ["Land" + k.toUpperCase(), n]; }))]]);
page("pron", "Pronunciation", [
  ["What do people come for?", set("Pron", "pron", { has: ["pron", "drill"], start: at({ s: "pron" }) }, { a: "People don't understand me, and I don't know why. Six words show which sounds to work on.", b: "I have to say something in a minute. Find the sentence, say it, fix the words that are off.", c: "I can't tell them apart. First hear it, then say it, and see which one the phone heard.", d: "I want to sound natural. Listen, repeat at once, compare the two lines. No right or wrong.", e: "How do I make this sound? A map with the mouth, tones and words for each.", f: "My pick. Start from something to say. The app collects your weak sounds from it." })],
  ["Saying it", [["DrillW", "Each syllable shows consonant, vowel and tone. Red comes with the one thing to change.", "One word", { stack: [{ s: "pron" }, { s: "drill", ids: ["知道", "老师", "车站"], t: "zh" }] }], ["DrillP", "Every word is judged. Tap a red one to work on it alone, then say the whole sentence.", "A sentence", { stack: [{ s: "pron" }, { s: "drill", ph: { w: sentences[3].w, en: sentences[3].en } }] }], ["DrillC", "You learn that you said the other word, which is what happens on the street.", "Two sounds", { stack: [{ s: "pron" }, { s: "drill", pair: ["买", "卖"] }], dr: "say" }]].map(([n, note, title, start]) => { board(n, { title, has: ["pron", "drill"], start }); return [n, note]; })]]);

/* ---------- the canvas ---------- */
const canvas = { v: 3, createdOnFiles: { v: 1, at: new Date().toISOString() }, title: "Learning in the app", launch: { view: "canvas" }, pages: PAGES.map(({ id, name }) => ({ id, name })), attachments: {}, designSystems: [], boards: {}, order: [], notes: {} }; let i = 0;
for (const { id, rows } of PAGES) { let y = 0; for (const [t, list] of rows) { let x = 0, high = 0; if (list.length > 1) canvas.notes["t" + ++i] = { kind: "title1", text: t, x: 0, y: y - 240, w: 1400, page: id }; for (const [n, note] of list) { const b = boards[n]; canvas.boards[n + ".dc.html"] = { x, y, w: b.w, h: b.h, title: b.title, page: id, is_interactive: true }; canvas.order.push(n + ".dc.html"); if (note) canvas.notes["n" + ++i] = { text: note, x, y: y + b.h + 40, w: 240, page: id }; x += b.w + 80; high = Math.max(high, b.h); } y += high + 40 + 320 + 280; } }
canvas.notes.guide = { text: "The other pages go topic by topic, with the variants side by side. Under each one: what it is good at and what it costs.", x: 440, y: 0, w: 300, page: "start" };
canvas.notes.acted = { text: "Real here: words, recordings, tone curves, handwriting, lists. Acted: everything that listens to you. The first try is always a little off, the second is right.", x: 440, y: 440, w: 300, page: "start" };
writeFileSync(OUT + "/project/canvas.json", JSON.stringify(canvas, null, 1));
writeFileSync(OUT + "/boards.json", JSON.stringify(PAGES.map(p => ({ name: p.name, rows: p.rows.map(([t, l]) => [t, l.map(([n]) => [n, boards[n].w, boards[n].h])]) }))));
const sizes = Object.values(boards).map(b => b.size); console.log(sizes.length, "boards,", Math.round(sizes.reduce((a, b) => a + b) / 1e6 * 10) / 10, "MB, largest", Math.max(...sizes));
