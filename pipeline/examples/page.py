"""Review page for the example sentences.
usage: uv run pipeline/examples/check.py --out ex.json && python3 pipeline/examples/page.py ex.json index.html"""
import json, re, sys

MARKS = {"a": "āáǎà", "e": "ēéěè", "i": "īíǐì", "o": "ōóǒò", "u": "ūúǔù", "ü": "ǖǘǚǜ"}
def marked(num):
    def one(m):
        s, t = m[1].replace("u:", "ü").replace("v", "ü"), int(m[2])
        if t == 5: return s
        v = next((c for c in "ae" if c in s), None) or ("o" if "ou" in s else [c for c in s if c in MARKS][-1])
        i = s.rindex(v)
        return s[:i] + MARKS[v][t - 1] + s[i + 1:]
    return re.sub(r"([a-zü:]+)([1-5])", one, num).replace("r5", "r")

data = []
for w in json.load(open(sys.argv[1])):
    groups = []
    for g in w["meanings"]:
        rows = []
        for s in g["sentences"]:
            pys, pos, lines, before = iter(s["words"]), 0, [[]], ""
            for tok in s["zh"].split():
                body = tok
                py = marked(next(pys)[1]) if re.search(r"[\u3400-\u9fff]", body) else ""
                # punctuation stays with its word, so that no line starts with a comma
                if py: lines[-1].append([body, s["trad"][pos:pos + len(body)], py, before, ""]); before = ""
                else:
                    close = body.rstrip("“"); before = body[len(close):]
                    if close: lines[-1][-1][4] += close
                pos += len(tok)
            rows.append(dict(id=s["id"], lines=lines, en=s["en"], note=s.get("note", ""), rev=s["reviewed"], extra=s.get("extra", {})))
        groups.append(dict(gloss=g["cedict"], labels=["classifier" if x == "measure_word" else x.replace("_", " ") for x in g["labels"]], level=g.get("syllabus"), rows=rows))
    data.append(dict(word=w["word"], py=marked(w["reading"].replace(" ", "")), note=w.get("note", ""), level=w["level"], rev=bool(w["reviewed"]), groups=groups))

ns = sum(len(g["rows"]) for w in data for g in w["groups"]); ng = sum(len(w["groups"]) for w in data)
html = """<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><title>First example words</title>
<meta name="claude:search" content="Draft example sentences for HSK 1 Chinese words, one set per dictionary meaning, with pinyin, English and short usage notes. A reader checks the sentences, switches between simplified and traditional characters, and reads the editorial rules. Looks like a dictionary page on warm paper.">
<meta name="viewport" content="width=device-width,initial-scale=1"><style>
:root{color-scheme:light dark;--bg:light-dark(#faf7f1,#16130f);--soft:light-dark(#f2eee5,#242019);--ink:light-dark(#221f1a,#eae4d8);--mut:light-dark(#6d675c,#a69e8f);--line:light-dark(#ddd6c8,#3c362b);--red:light-dark(#a53a2b,#d87969);--on:light-dark(#fff,#1b0e0b);--hi:light-dark(#f4e9c8,#4a3510)}
:root[data-theme=light]{color-scheme:light}:root[data-theme=dark]{color-scheme:dark}
*{box-sizing:border-box;min-width:0}html{scroll-padding-top:64px}
body{margin:0;background:var(--bg);color:var(--ink);font:16px/1.55 "Noto Sans",system-ui,sans-serif;overflow-x:clip}
.in{max-width:1080px;margin:auto;padding-inline:max(5vw,16px)}
header{background:var(--red);color:var(--on);padding-block:clamp(28px,5vw,56px)}
h1{font-size:clamp(30px,5vw,44px);line-height:1.08;margin:0 0 12px}header p{margin:0;max-width:62ch}
nav{position:sticky;top:0;z-index:2;background:var(--bg);border-bottom:1px solid var(--line)}
nav .in{display:flex;gap:4px;overflow-x:auto;align-items:center}
nav a,nav button{flex:none;min-height:48px;display:flex;align-items:center;padding:0 10px;font:500 19px var(--zh);color:var(--ink);text-decoration:none;background:none;border:0;cursor:pointer}
nav button{margin-left:auto;position:sticky;right:0;background:var(--bg);font-size:16px;color:var(--red)}
:root{--zh:"PingFang SC","Noto Sans SC","Microsoft YaHei",sans-serif}:root.t{--zh:"PingFang TC","Noto Sans TC","Microsoft JhengHei",sans-serif}
#bar{display:flex;gap:8px;padding-top:24px}#bar button{min-height:44px;padding:0 16px;font:inherit;color:var(--ink);background:none;border:1px solid var(--line);border-radius:22px;cursor:pointer}#bar button[aria-pressed=true]{background:var(--ink);color:var(--bg)}
section{display:grid;grid-template-columns:220px 1fr;gap:20px 40px;padding-block:44px;border-bottom:1px solid var(--line)}
.head{align-self:start}h2{font:500 clamp(46px,7vw,68px)/1.1 var(--zh);margin:0}.head i{font-style:normal;font-size:20px;color:var(--red)}.head p{font-size:15px;color:var(--mut);margin:12px 0 0}
h3{font-size:17px;margin:0 0 4px;display:flex;gap:10px;align-items:baseline;flex-wrap:wrap}h3 small{font-weight:400;font-size:13px;color:var(--mut)}
.g+.g{margin-top:34px}.s{padding:14px 0 16px;border-top:1px solid var(--line);margin-top:10px}
.zh{font:400 24px/1.3 var(--zh);display:flex;white-space:nowrap;align-items:flex-end;row-gap:8px}
.zh span{flex:none;display:inline-flex;flex-direction:column;align-items:center}.zh em{font:400 .54em/1.4 "Noto Sans",system-ui,sans-serif;color:var(--mut);padding:0 2px}.zh u{text-decoration:none}.zh b{font-weight:500;background:var(--hi);border-radius:4px}
.zh+.zh{margin-top:8px}.en{margin:8px 0 0}.n{margin:6px 0 0;font-size:15px;color:var(--mut);max-width:68ch}.x{font-size:14px;margin:6px 0 0}.id{float:right;font-size:13px;color:var(--mut)}
.out{font-size:14px;color:var(--mut);margin:26px 0 0}
#rules{display:block}#rules h2{font:700 30px/1.15 "Noto Sans",system-ui,sans-serif;margin-bottom:16px}ul{columns:2 320px;column-gap:48px;margin:0;padding-left:18px}li{break-inside:avoid;margin-bottom:10px}
a:focus-visible,button:focus-visible{outline:2px solid var(--red);outline-offset:-2px}
@media(max-width:760px){section{grid-template-columns:minmax(0,1fr);padding-block:32px}ul{columns:1}}
</style></head><body><header><div class="in"><h1>First example words</h1>
<p>%d draft sentences for all %d CC-CEDICT meanings of these words, in the dictionary's own words and order. Levels are those of the HSK syllabus. Machine-checked for level and pinyin and reviewed by AI; no native speaker has read them yet. Notes in grey are for review only and will not be in the app.</p></div></header>
<nav><div class="in" id="nav"></div></nav><div class="in" id="bar"><button data-a="0"></button><button data-a="1"></button></div><main class="in" id="main"></main>
<div class="in"><section id="rules"><h2>The rules behind them</h2><ul>
<li><b>One lesson per sentence.</b> If it teaches two things, it becomes two sentences.</li>
<li><b>Start where learners go wrong:</b> 两 or 二, 想 as "want" or "miss".</li>
<li><b>Something people really say,</b> in the situation where they say it.</li>
<li><b>Words at or below the headword's HSK level.</b> Two harder words at most, shown with their own level.</li>
<li><b>Every CC-CEDICT meaning gets its own sentence,</b> with none merged, renamed, added or left out.</li>
<li><b>One line, 16 characters at most.</b> If an idea needs more, it is the wrong idea.</li>
<li><b>Dialogue has one form:</b> two turns, each in quotation marks, in Chinese and English.</li>
<li><b>The English must make sense alone.</b></li>
<li><b>The plainest sentence comes first,</b> the funny one second.</li>
<li><b>Funny when it comes by itself.</b> The humour is in a situation people recognise, not in wordplay.</li>
<li><b>Notes are not in the app,</b> so anything a learner needs to avoid a mistake is a sentence of its own.</li>
<li><b>Popular stories are called stories.</b> A word history is a fact only with a source.</li>
<li><b>Nothing enters the app</b> before a native speaker has approved it.</li>
</ul></section></div>
<script>{
const ALL=%s;const open=ALL.map(w=>({...w,total:w.groups.length,groups:w.groups.map(g=>({...g,rows:g.rows.filter(s=>!s.rev)})).filter(g=>g.rows.length)})).filter(w=>w.groups.length);
for(const w of ALL)w.total=w.groups.length;const count=d=>d.reduce((n,w)=>n+w.groups.reduce((m,g)=>m+g.rows.length,0),0);let D=open.length?open:ALL;const bar=document.getElementById('bar');
const e=s=>String(s).replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'})[c]);let t=0;
const line=(w,l)=>`<div class="zh" lang="${t?'zh-Hant':'zh-Hans'}">`+l.map(p=>`<span><em>${e(p[2])||'&nbsp;'}</em><u>${e(p[3])}${p[0]==w?`<b>${e(p[t])}</b>`:e(p[t])}${e(p[4])}</u></span>`).join('')+'</div>';
const sent=(w,s)=>`<div class="s">${s.lines.map(l=>line(w,l)).join('')}<p class="en"><span class="id">${s.id}${s.rev?', reviewed':''}</span>${e(s.en)}</p>${Object.entries(s.extra).map(([k,v])=>`<p class="x">Harder word: <span lang="zh-Hans">${e(k)}</span>, ${e(v.en)} (${v.level?'HSK '+v.level:'not in the HSK list'})</p>`).join('')}${s.note?`<p class="n">${e(s.note)}</p>`:''}</div>`;
// a sentence is always one line: on a narrow screen it gets smaller
function fit(){for(const z of document.querySelectorAll('.zh')){z.style.fontSize='';const w=z.scrollWidth,c=z.clientWidth;if(w>c)z.style.fontSize=24*c/w*.98+'px'}}addEventListener('resize',fit);
function draw(){for(const b of bar.children){const d=b.dataset.a=='1'?ALL:open;b.textContent=(d==ALL?'All ':'To review ')+count(d);b.setAttribute('aria-pressed',d==D);b.disabled=!d.length;b.onclick=()=>{D=d;draw()}}document.documentElement.classList.toggle('t',!!t);
const name=w=>{for(const g of w.groups)for(const s of g.rows)for(const l of s.lines)for(const p of l)if(p[0]==w.word)return p[t];return w.word};
nav.innerHTML=D.map((w,i)=>`<a href="#word-${i+1}">${e(name(w))}</a>`).join('')+`<button id="script">${t?'简体':'繁體'}</button>`;
main.innerHTML=D.map((w,i)=>`<section id="word-${i+1}"><div class="head"><h2>${e(name(w))}</h2><i>${e(w.py)}</i><p>HSK ${w.level}, ${w.total} meanings${w.rev?', reviewed':''}</p>${w.note?`<p>${e(w.note)}</p>`:''}</div><div>${w.groups.map(g=>`<div class="g"><h3>${e(g.gloss)}${g.labels.length?`<small>${g.labels.join(', ')}</small>`:''}${g.level?`<small>HSK ${g.level.level} as ${g.level.pos} in the syllabus</small>`:''}</h3>${g.rows.map(s=>sent(w.word,s)).join('')}</div>`).join('')}</div></section>`).join('');
fit();document.getElementById('script').onclick=()=>{t=1-t;draw();document.getElementById('script').focus()}}
const nav=document.getElementById('nav'),main=document.getElementById('main');draw()}</script></body></html>"""
open(sys.argv[2], "w").write(html.replace("%d", str(ns), 1).replace("%d", str(ng), 1).replace("%s", json.dumps(data, ensure_ascii=False).replace("</", "<\\/"), 1))
print(ns, ng)
