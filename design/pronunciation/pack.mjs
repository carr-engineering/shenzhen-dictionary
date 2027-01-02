// Files for the design page: data.json (characters, words, times) and clips.json (sound). usage: node pack.mjs <folder>
import { readFileSync as read, writeFileSync, existsSync } from "node:fs";
import { execFile } from "node:child_process";
import { promisify } from "node:util";
const out = process.argv[2], run = promisify(execFile), A = new URL("../../pipeline/out/packs/audio/", import.meta.url).pathname, J = f => JSON.parse(read(new URL(f, import.meta.url)));
const words = J("words.json"), syl = J("syllables.json"), t = J("timings.json"), clips = {};
const need = [...Object.keys(syl).filter(k => syl[k].length).map(k => ["cmn-syl/" + k, k]), ...new Set(Object.values(words).flatMap(w => w.slice(0, 1)).filter(w => w[5]).map(w => w[2].replace(" ", "_")))].map(x => Array.isArray(x) ? x : ["cmn-word/" + x, x]);
let i = 0; await Promise.all(Array.from({ length: 6 }, async () => { while (i < need.length) { const [p, k] = need[i++]; const { stdout } = await run("ffmpeg", ["-v", "error", "-i", A + p + ".ogg", "-ac", "1", "-ar", "24000", "-b:a", "32k", "-write_xing", "0", "-f", "mp3", "-"], { encoding: "buffer", maxBuffer: 1 << 24 }); clips[k] = stdout.toString("base64"); } }));
writeFileSync(out + "/clips.json", JSON.stringify(clips));
const times = Object.fromEntries(Object.entries(t).filter(([k]) => syl[k]?.length).map(([k, v]) => [k, v.slice(0, 4)])), chars = Object.fromEntries(Object.entries(syl).filter(([, v]) => v.length));
const V = J("curves.json"), extra = {}, asOgg = w => w.replaceAll(" ", "_"), first = new Set(Object.values(words).filter(w => w.length).map(w => asOgg(w[0][2])));
// Two tones together: a common word for each pair, with a recording.
const pairs = [[["今天", "jin1_tian1", "today"], ["中文", "zhong1_wen2", "Chinese"], ["身体", "shen1_ti3", "body"], ["高兴", "gao1_xing4", "happy"], ["妈妈", "ma1_ma5", "mum"]], [["明天", "ming2_tian1", "tomorrow"], ["学习", "xue2_xi2", "to study"], ["牛奶", "niu2_nai3", "milk"], ["学校", "xue2_xiao4", "school"], ["名字", "ming2_zi5", "name"]], [["老师", "lao3_shi1", "teacher"], ["起床", "qi3_chuang2", "to get up"], ["水果", "shui3_guo3", "fruit"], ["马上", "ma3_shang4", "right away"], ["我们", "wo3_men5", "we"]], [["汽车", "qi4_che1", "car"], ["地图", "di4_tu2", "map"], ["电影", "dian4_ying3", "film"], ["再见", "zai4_jian4", "goodbye"], ["爸爸", "ba4_ba5", "dad"]]];
const book = [{ text: "早上，他很早就起床了。", en: "In the morning he got up very early.", words: [["早上", "zao3 shang5", "early morning", "，"], ["他", "ta1", "he"], ["很", "hen3", "very"], ["早", "zao3", "early"], ["就", "jiu4", "already; then"], ["起床", "qi3 chuang2", "to get out of bed; to get up"], ["了", "le5", "(shows that something has happened)", "。"]] },
  { text: "他喝了一杯热茶，然后去车站。", en: "He drank a cup of hot tea and then went to the station.", words: [["他", "ta1", "he"], ["喝", "he1", "to drink"], ["了", "le5", "(shows that something has happened)"], ["一", "yi4", "one"], ["杯", "bei1", "cup"], ["热", "re4", "hot"], ["茶", "cha2", "tea", "，"], ["然后", "ran2 hou4", "then"], ["去", "qu4", "to go"], ["车站", "che1 zhan4", "station", "。"]] }];
const P = JSON.parse(read("/Users/marc/Documents/code/shenzhen-pronunciation/web/data/pinyin.json")).chars, gb = new TextDecoder("gb2312"), common = []; for (let a = 0xB0; a <= 0xD7; a++) for (let b = 0xA1; b <= 0xFE; b++) common.push(gb.decode(new Uint8Array([a, b])));
const chars_ = Object.fromEntries(common.filter(c => /^[\d-z]?$/.test(P[c]?.at(-1) ?? "x")).map(c => [c, P[c].split(/[ ,|]/)[0]]));
const more = new Set([...pairs.flat().map(p => p[1]), ...book.flatMap(b => b.words.map(w => asOgg(w[1])))]);
for (const k of more) if (!clips[k]) { const f = A + (k.includes("_") ? "cmn-word/" : "cmn-syl/") + k + ".ogg"; if (!existsSync(f)) { console.log("no recording:", k); continue; } extra[k] = (await run("ffmpeg", ["-v", "error", "-i", f, "-ac", "1", "-ar", "24000", "-b:a", "32k", "-write_xing", "0", "-f", "mp3", "-"], { encoding: "buffer", maxBuffer: 1 << 24 })).stdout.toString("base64"); }
for (const w of [...first, ...more]) if (w.includes("_") && !V.words[w] && words) console.log("no curve:", w);
const curves = { syllables: V.syllables, words: Object.fromEntries(Object.entries(V.words).filter(([k]) => first.has(k) || more.has(k))), typical: V.typical, spread: Object.fromEntries([1, 2, 3, 4, 5].map(t => [t, V.spread[t]])) };
writeFileSync(out + "/data.json", JSON.stringify({ chars, words: Object.fromEntries(Object.entries(words).map(([k, v]) => [k, v[0]])), times, curves, pairs, book, sentences: J("sentences.json").sentences.slice(0, 6), read: chars_, clips: extra }));
console.log(need.length, "clips");
