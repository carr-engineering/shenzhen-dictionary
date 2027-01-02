// The recordings the page plays, as one JSON file of MP3s. usage: node clips.mjs <folder>
import { readFileSync, writeFileSync, existsSync } from "node:fs";
import { execFile } from "node:child_process";
import { promisify } from "node:util";
const run = promisify(execFile), A = new URL("../../pipeline/out/packs/audio/", import.meta.url).pathname, D = JSON.parse(readFileSync(new URL("data.json", import.meta.url)));
const need = new Set(), clips = {}, file = k => A + (k.includes("_") ? "cmn-word/" : "cmn-syl/") + k + ".ogg";
for (const w of Object.values(D.words)) { const k = w.k.replaceAll(" ", "_").replaceAll("ü", "v"); if (existsSync(file(k))) need.add(k); else for (const s of k.split("_")) if (existsSync(file(s))) need.add(s); else console.log("no recording", w.s, s); }
for (const r of D.radicals) { const k = (r.k || "").replaceAll("ü", "v"); if (k && existsSync(file(k))) need.add(k); }
for (const s of "wo3 xiang3 qu4 dao4 zai4 shen2 me5 de5 le5 ma5 shi4 yi4 bei1 bei4 ting2 tang1 tang2 mai3 mai4 xing1 xin1 san1 shan1 si4 chuang2 chuan2 shui4 shui3 nin2 ge4 ne5 na3 gei3 hen3 deng3 zhe4 duo1 diu1 yuan3 qian2 bu2_yao4 qian2_mian5 ting2_che1 nan2_shan1 nin2 you3 ren2 qing3 la4 zhao3 jiao4 ni3 ban1".split(" ")) if (existsSync(file(s))) need.add(s);
const list = [...need]; let i = 0;
await Promise.all(Array.from({ length: 6 }, async () => { while (i < list.length) { const k = list[i++], { stdout } = await run("ffmpeg", ["-v", "error", "-i", file(k), "-ac", "1", "-ar", "24000", "-b:a", "24k", "-write_xing", "0", "-f", "mp3", "-"], { encoding: "buffer", maxBuffer: 1 << 24 }); clips[k] = stdout.toString("base64"); } }));
writeFileSync(process.argv[2] + "/clips.json", JSON.stringify(clips)); console.log(list.length, "clips");
