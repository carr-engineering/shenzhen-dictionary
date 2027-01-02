"""Speaks the lines of talk.py with the app's own voices (NeuTTS) and packs them.  usage: python3 voices.py lines.tsv <work folder> <neutts tool> <model folder> talk.json"""
import base64, json, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
tsv, work, tool, model, dest = sys.argv[1:]; work = Path(work); work.mkdir(exist_ok=True); V = json.load(open(f"{model}/voices/voices.json"))
def one(l):
    id, who, text = l.split("\t"); v = "oscar" if who == "you" else who; wav = work / f"{id}.wav"
    subprocess.run([tool, "--backbone", f"{model}/neutts-backbone-q8_0.gguf", "--decoder", f"{model}/neutts-decoder-q8_0.gguf", "--voice", f"{model}/voices/{v}.mtv", "--voice-text", V[v]["transcript"], "--voice-lang", V[v]["language"], "--lang", "zh", "--seed", "7", "--threads", "2", "--neural-engine", "off", "--data", f"{model}/neutts-data", "--text", text, "--out", str(wav)], check=True, capture_output=True)
    mp3 = subprocess.run(["ffmpeg", "-v", "error", "-i", str(wav), "-af", "atempo=0.8", "-ac", "1", "-ar", "22050", "-b:a", "32k", "-write_xing", "0", "-f", "mp3", "-"], capture_output=True, check=True).stdout
    return id, base64.b64encode(mp3).decode()
lines = open(tsv).read().splitlines()
with ThreadPoolExecutor(4) as p: out = dict(p.map(one, lines))
json.dump(out, open(dest, "w")); print(len(out), Path(dest).stat().st_size)
