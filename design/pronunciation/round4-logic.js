// The working part of every board of round 4; build with round4.mjs. Scores are examples: the first try has a mistake, the second is better.
const M = (() => { /*LIB*/
return { human, SETS, POSES, plan, at, smooth, blend, ease }; })();
const D = /*DATA*/;
const INK = /*INK*/;
const parts = k => { const b = k.slice(0, -1); if (D.split[b]) return D.split[b]; const m = /^(zh|ch|sh|[bpmfdtnlgkhjqxrzcs])?(.*)$/.exec(b); return [m[1] || "", m[2]]; };
const Y = l => 32 - (l - 3) * 11.2;
const pathOf = (v, a = 4, b = 96) => v.length ? M.smooth(v.map((l, i) => [a + (b - a) * i / (v.length - 1), Y(l)])) : "";
const bandOf = (v, w, a = 4, b = 96) => { const up = v.map((l, i) => [a + (b - a) * i / (v.length - 1), Y(Math.min(5.4, l + w[i]))]), lo = v.map((l, i) => [a + (b - a) * i / (v.length - 1), Y(Math.max(.6, l - w[i]))]).reverse(); return M.smooth(up) + "L" + M.smooth(lo).slice(1) + "Z"; };
const wob = (v, s) => v.map((l, i) => l + .2 * Math.sin(i * .42 + s) + .08 * Math.sin(i * .9 + s * 3));
const grade = n => n >= 80 ? "good" : n >= 60 ? "mid" : "bad";
const WORD = { good: "Good", mid: "Close", bad: "Work on it" };
const TAPE = { px: .2, head: 176 };       // the long sentence: pixels for one ms, and where the line stands
class Component extends DCLogic {
  constructor(props) { super(props); const s = /*START*/; this.ref = {}; this.el = {}; this.state = { item: 0, pick: 0, tries: 0, phase: "idle", playing: "", slow: false, tone: 3, note: "", ...s }; this.t = null; }
  componentDidMount() { this.timer = []; this.paint(); this.show(); }
  componentDidUpdate() { this.paint(); this.show(); }
  componentWillUnmount() { this.halt(); cancelAnimationFrame(this.next); cancelAnimationFrame(this.roll); this.timer.forEach(clearTimeout); }
  items() { return this.state.set === "sheet" ? D.sheet[this.state.tone] : D.sets[this.state.set]; }
  word() { const l = this.items(); return l[Math.min(this.state.item, l.length - 1)]; }
  /** What the picture shows: the whole word, or in a sheet the syllable until a word is picked. */
  scope() { const w = this.word(); return w; }

  // ---------- time: where each syllable is in the recording, and how the mouth moves through it
  track(w = this.scope()) {
    if (w.track) return w.track; let last = 0; const spans = w.at || (() => { let x = 120; return w.syl.map(k => { const T = D.times[k], n = Math.min(560, T[3] - T[1]), a = x; x += n + 40; return [a, a + n]; }); })();
    const ps = w.syl.map((k, i) => { const T = D.times[k], [a, b] = spans[i], q = (b - a) / Math.max(200, T[3] - T[1]), v = a + Math.min((b - a) * .45, Math.max(0, ((T[2] ?? T[1]) - T[1]) * Math.min(1, q + .25))), [ini, fin] = parts(k); last = b; return { ...M.plan(ini, fin, [b + 60, a, v, b]), a, b }; });
    let keys = []; ps.forEach((p, i) => { let mine = p.keys.slice(i ? 1 : 0, i < ps.length - 1 ? -2 : undefined);
      // in the middle of a word a consonant is held for a moment only, and the mouth gets time to move there
      if (i) { mine = mine.map((k, j) => j ? k : [Math.max(k[0], p.a - 45), k[1]]); const c = Math.max(keys[0][0] + 1, mine[0][0] - 95), there = M.at({ keys, air: null, voice: [0, 0] }, c); keys = [...keys.filter(k => k[0] < c - 12), [c, there]]; }
      keys = [...keys, ...mine]; });
    return w.track = { keys, ps, spans, from: Math.max(ps[0].from, ps[0].a - 220), till: ps.at(-1).b + 270 };
  }
  pose(ms) { const T = this.track(), p = T.ps.findLast((q, i) => !i || ms >= q.a - 60); return M.at({ keys: T.keys, air: p.air, voice: p.voice }, ms); }
  restAt(i) { const q = this.track().ps[i]; return q.air || q.voice[0] > q.a + 30 ? (q.a + q.voice[0]) / 2 + 10 : q.a + (q.b - q.a) * .3; }
  now() { return this.t ?? this.restAt(Math.min(this.state.pick, this.scope().syl.length - 1)); }
  paint() {
    const ms = this.now(), T = this.track(), L = M.SETS[this.props.mouth ?? "warm"], share = (ms - T.from) / (T.till - T.from);
    for (const n of ["mouth", "mouth0", "mouth1"]) { const el = this.el[n]; if (!el) continue; const i = n === "mouth" ? null : +n.at(-1), q = i === null ? null : T.ps[i], [ea, eb] = q ? this.edge(i) : [], m = q && (ms < ea || ms > eb) ? this.restAt(i) : ms; el.innerHTML = M.human(this.soft(n, m, T)).map(([c, d, w, o]) => `<path d="${d}" ${w ? `fill="none" stroke="${L[c]}" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round"` : `fill="${L[c]}"`} opacity="${o}"></path>`).join(""); el.parentNode.style.background = L.ground; }
    if (this.el.tape) { const el = this.el.tape, now = performance.now(), calm = matchMedia("(prefers-reduced-motion: reduce)").matches; if (this.tapeMs !== undefined && Math.abs(ms - this.tapeMs) > 90 && !this.drag && !calm) this.tapeTill = now + 300; this.tapeMs = ms; el.style.transition = now < (this.tapeTill || 0) ? "transform .3s ease-out" : "none"; el.style.transform = `translateX(${TAPE.head - (ms - T.from) * TAPE.px}px)`; }
    if (this.el.seek) this.el.seek.value = Math.round(share * 1000);
    if (this.el.fill) this.el.fill.style.width = share * 100 + "%";
    if (this.el.head) this.el.head.style.left = share * 100 + "%";
    for (const i of [0, 1]) { const q = T.ps[i]; if (this.el["seek" + i] && q) { const [a, b] = this.edge(i), own = ms < a || ms > b ? this.restAt(i) : ms, s = Math.max(0, Math.min(1, (own - a) / (b - a))); this.el["seek" + i].value = Math.round(s * 1000); this.el["fill" + i].style.width = s * 100 + "%"; if (this.el["head" + i]) this.el["head" + i].style.left = (.04 + .92 * Math.max(0, Math.min(1, (own - q.a) / (q.b - q.a)))) * 100 + "%"; } }
  }
  /** The position to show in picture n. Where the picture would jump (play, another word, the end), the mouth moves there instead. */
  soft(n, ms, T) {
    const to = this.pose(ms), now = performance.now(), was = (this.was ??= {})[n], jump = was && (was.T !== T || Math.abs(ms - was.ms) > 70), calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
    let go = jump && !calm ? { from: was.shown, at: now } : was?.go; if (go && now - go.at >= 240) go = null;
    const shown = go ? { ...to, ...M.blend(go.from, to, M.ease((now - go.at) / 240)) } : to; this.was[n] = { T, ms, shown, go };
    if (go && !this.next) this.next = requestAnimationFrame(() => { this.next = 0; this.paint(); });
    return shown;
  }
  /** The tape follows the finger, and rolls on a little when it is let go. */
  hold(el) {
    if (!el || el.held) return; el.held = true; let from = null, last = null, speed = 0;
    const put = ms => { const T = this.track(); this.seekTo(Math.max(T.from, Math.min(T.till, ms))); };
    el.addEventListener("pointerdown", e => { cancelAnimationFrame(this.roll); from = { x: e.clientX, ms: this.now(), id: e.pointerId, k: el.getBoundingClientRect().width / el.offsetWidth || 1 }; last = { x: e.clientX, t: e.timeStamp }; speed = 0; this.dragged = false; });
    el.addEventListener("pointermove", e => { if (!from || e.pointerId !== from.id) return; const dx = (e.clientX - from.x) / from.k; if (!this.drag && Math.abs(dx) < 6) return; if (!this.drag) { this.drag = this.dragged = true; el.setPointerCapture(e.pointerId); } speed = .7 * speed + .3 * (e.clientX - last.x) / from.k / Math.max(1, e.timeStamp - last.t); last = { x: e.clientX, t: e.timeStamp }; put(from.ms - dx / TAPE.px); });
    const end = () => { if (!from) return; from = null; if (!this.drag) return; let v = speed, then = performance.now(); const on = () => { const now = performance.now(), dt = now - then; then = now; v *= .994 ** dt; if (Math.abs(v) < .03 || this.state.playing) { this.drag = false; return; } put(this.now() - v * dt / TAPE.px); this.roll = requestAnimationFrame(on); }; on(); };
    el.addEventListener("pointerup", end); el.addEventListener("pointercancel", end);
  }
  /** Brings the card of the picked syllable into view. */
  show() { const row = this.el.row, i = this.state.pick; if (!row || this.seen === i + "/" + this.state.tries) return; this.seen = i + "/" + this.state.tries; const card = row.children[i]; if (card) row.scrollLeft = card.offsetLeft - row.offsetLeft - (row.clientWidth - card.clientWidth) / 2; }
  edge(i) { const T = this.track(), q = T.ps; return [i ? q[i].a - 90 : T.from, i < q.length - 1 ? q[i + 1].a - 60 : T.till]; }
  seekTo(ms) { this.halt(); this.t = ms; const T = this.track(), i = T.ps.findLastIndex((q, j) => !j || ms >= q.a - 60); if (i !== this.state.pick || this.state.playing) this.setState({ pick: i, playing: "" }); else this.paint(); }

  // ---------- sound
  halt() { cancelAnimationFrame(this.raf); this.turn = (this.turn || 0) + 1; try { this.src?.stop(); } catch (e) { } this.src = null; cancelAnimationFrame(this.raf); }
  async clip(k) { this.all ??= fetch("CLIPS_URL").then(r => r.json()); const b = (await this.all)[k]; if (!b) throw new Error(k); this.got ??= {}; return this.got[k] ??= await this.ctx.decodeAudioData(Uint8Array.from(atob(b), x => x.charCodeAt(0)).buffer); }
  /** The sounds of some syllables after each other, each at its place in ms. */
  async joined(keys, spans) { const rate = this.ctx.sampleRate, out = this.ctx.createBuffer(1, Math.ceil((spans.at(-1)[1] + 250) / 1000 * rate), rate), y = out.getChannelData(0); for (let i = 0; i < keys.length; i++) { const x = (await this.clip(keys[i])).getChannelData(0), T = D.times[keys[i]], from = Math.floor((T[1] - 15) / 1000 * rate), at = Math.floor((spans[i][0] - 15) / 1000 * rate), n = Math.floor((spans[i][1] - spans[i][0] + 70) / 1000 * rate), fade = .05 * rate; for (let j = 0; j < n && from + j < x.length && at + j < y.length; j++) y[at + j] += x[from + j] * Math.min(1, j / 200, (n - j) / fade); } return out; }
  stretch(buf) { const x = buf.getChannelData(0), R = this.ctx.sampleRate, N = Math.round(.03 * R) & ~1, H = N / 2, y = new Float32Array(x.length * 2 + N), W = Math.round(.01 * R); let p = 0; for (let o = 0; o + N < y.length; o += H) { const c = Math.min(x.length - N - 1, o / 2) | 0; if (c < 0) break; let best = c, top = -1e9; if (o) for (let d = -W; d <= W; d += 4) { const q = c + d; if (q < 0 || q + N >= x.length) continue; let s = 0; for (let i = 0; i < H; i += 4) s += x[q + i] * x[Math.min(x.length - 1, p + H + i)]; if (s > top) { top = s; best = q; } } for (let i = 0; i < N; i++) y[o + i] += x[best + i] * .5 * (1 - Math.cos(2 * Math.PI * i / N)); p = best; } const out = this.ctx.createBuffer(1, y.length, R); out.copyToChannel(y, 0); return out; }
  /** name: what is shown as playing. only: one syllable. you: the voice of the learner, with the mouth at rest. */
  async play(name, { slow = false, only = null, you = false } = {}) {
    if (this.state.playing === name) { this.halt(); this.t = null; this.setState({ playing: "" }); return; }
    this.halt(); const turn = this.turn, w = this.scope(), T = this.track(w), rate = slow ? .5 : 1, take = this.take(); this.ctx ??= new AudioContext(); this.ctx.resume(); this.setState({ playing: name, note: "", ...(only !== null ? { pick: only } : {}) });
    let buf; try { buf = you ? take.clip ? await this.clip(take.clip) : await this.joined(take.said, T.spans) : w.clip ? await this.clip(w.clip) : await this.joined(w.syl, T.spans); } catch (e) { if (turn === this.turn) this.setState({ playing: "", note: "The sound could not be loaded." }); return; }
    if (turn !== this.turn) return; if (slow) buf = this.stretch(buf);
    const [a, b] = only === null ? [T.from, T.till] : [only ? T.ps[only].a - 90 : T.from, only < T.ps.length - 1 ? T.ps[only + 1].a - 20 : T.till], lead = Math.max(0, -a), off = Math.max(0, a), start = this.ctx.currentTime + .05 + lead / 1000 / rate, src = this.src = this.ctx.createBufferSource(), gain = this.ctx.createGain(); src.buffer = buf; src.connect(gain).connect(this.ctx.destination); src.start(start, off / 1000 / rate, (b - off) / 1000 / rate);
    const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;
    const step = () => { if (turn !== this.turn) return; const ms = off + (this.ctx.currentTime - start - (this.ctx.outputLatency || 0)) * 1000 * rate; if (ms >= b) { this.t = only === null ? b : null; this.setState({ playing: "" }); return; } if (!calm) { this.t = Math.max(a, ms); const i = T.ps.findLastIndex((q, j) => !j || ms >= q.a - 60); if (only === null && i !== this.state.pick) this.setState({ pick: i }); this.paint(); } this.raf = requestAnimationFrame(step); }; step();
  }
  record() {
    if (this.state.phase === "rec") { this.score(); return; } this.halt(); this.t = null; this.timer.forEach(clearTimeout); this.setState({ phase: "rec", playing: "" }); this.timer = [setTimeout(() => this.score(), 1700)];
  }
  score() { this.timer.forEach(clearTimeout); this.setState({ phase: "wait" }); this.timer = [setTimeout(() => { const tries = this.state.tries + 1; this.setState({ phase: "done", tries }, () => this.setState({ pick: this.worst() })); }, 450)]; }
  take() { const w = this.word(); return w.takes[Math.max(0, this.state.tries - 1) % w.takes.length]; }
  /** The weakest part counts double, so one wrong tone cannot hide behind a good consonant. */
  sum(p) { const v = [p.ini, p.fin, p.tone].filter(x => x !== undefined), low = Math.min(...v); return Math.round((v.reduce((a, b) => a + b, 0) + low) / (v.length + 1)); }
  worst() { const s = this.take().s.map(p => this.sum(p)); return s.indexOf(Math.min(...s)); }
  total() { const s = this.take().s.map(p => this.sum(p)); return Math.round((s.reduce((a, b) => a + b, 0) + Math.min(...s)) / (s.length + 1)); }

  renderVals() {
    const st = this.state, w = this.word(), T = this.track(), done = st.phase === "done", take = this.take(), n = w.syl.length, pick = Math.min(st.pick, n - 1), C = INK.c, ink = k => INK.t[+k.slice(-1) - 1];
    const seen = k => D.shown[k] || k, one = (p, i) => {
      const k = w.syl[i], [ini, fin] = parts(k), t = +k.slice(-1), g = D.guide(w.syl, i), mark = x => grade(x), off = p.heard && p.tone < 60, near = p.tone >= 60 && p.tone < 80;
      const whole = k.slice(0, -1), row = (name, letters, v, word) => ({ name, letters, v, w: v + "%", ink: C[mark(v)], word, say: `${name} ${letters}: ${v} of 100, ${word}` });
      return { rows: [...(ini && p.ini !== undefined ? [row("Consonant", ini, p.ini, p.as ? "sounded like " + p.as : WORD[mark(p.ini)])] : []), row("Vowel", ini ? { v: "ü", ir: "i", iz: "i" }[fin] || fin : whole, p.fin, WORD[mark(p.fin)]), row("Tone", ["1st", "2nd", "3rd", "4th", "neutral"][t - 1], p.tone, off ? `sounded like a ${["1st", "2nd", "3rd", "4th"][p.heard - 1]} tone` : near ? "Close" : "Good")] };
    };
    // The colour and the word follow the weakest part: an average would hide a tone that was off.
    const markOf = p => grade(Math.min(...[p.ini, p.fin, p.tone].filter(x => x !== undefined)));
    const sy = w.syl.map((k, i) => {
      const g = D.guide(w.syl, i), p = take.s[i], sc = this.sum(p), on = i === pick, span = T.spans[i], W = T.till - T.from, learner = p.heard ? D.like(p.heard) : g.v, mark = markOf(p), bad = done && mark === 'bad';
      return { i, c: w.c[i], p: seen(k), ink: ink(k), line: pathOf(g.v), band: bandOf(g.v, g.w), you: done ? pathOf(wob(learner.map((l, j) => p.heard ? l : l + (80 - Math.min(80, p.tone)) / 32 * (j > 5 ? 1 : .4)), i + st.tries)) : "", score: done ? sc : "", sink: done ? C[mark] : C.muted, sword: done ? WORD[mark] : "", on, wash: on ? INK.wash : "transparent", edge: on ? INK.edge : INK.line, weight: on ? 700 : 500, cell: done ? C[mark + "Soft"] : INK.soft,
        label: `${w.c[i]}, ${seen(k)}${done ? ", " + sc + " of 100" : ""}`, left: (span[0] - T.from) / W * 100 + "%", width: (span[1] - span[0]) / W * 100 + "%", tag: (span[0] - T.from) / W * 100 + "%",
        tapeL: (span[0] - T.from) * TAPE.px + "px", tapeW: (span[1] - span[0]) * TAPE.px + "px", after: w.after?.[i] || "", stripInk: !done ? INK.fg : mark === "good" ? INK.fg : C[mark], stripW: on || done && mark !== "good" ? 700 : 400, stripLine: on ? INK.edge : "transparent", tap: () => { if (this.dragged) { this.dragged = false; return; } done ? this.play("you" + i, { only: i, you: true }) : this.play("one" + i, { only: i }); },
        pickIt: () => { this.halt(); this.t = null; this.setState({ pick: i, playing: "" }); }, hear: () => this.play("one" + i, { only: i }), slow: () => this.play("slow" + i, { only: i, slow: true }), mine: () => this.play("you" + i, { only: i, you: true }),
        hearing: st.playing === "one" + i, slowing: st.playing === "slow" + i, mining: st.playing === "you" + i, hearInk: st.playing === "one" + i ? INK.edge : INK.fg, slowInk: st.playing === "slow" + i ? INK.edge : INK.fg, mineInk: st.playing === "you" + i ? INK.edge : INK.fg, done,
        rows: done ? one(p, i).rows : [], seek: e => { const [a, b] = this.edge(i); this.seekTo(a + e.target.value / 1000 * (b - a)); }, mref: el => { this.el["mouth" + i] = el; }, sref: el => { this.el["seek" + i] = el; }, fref: el => { this.el["fill" + i] = el; }, href: el => { this.el["head" + i] = el; }, title: done ? p.title : "", tip: done ? p.tip : "", cardEdge: bad ? C.bad : INK.line, cols: done ? { a: p.ini ?? "–", b: p.fin, c: p.tone, ai: p.ini ? C[grade(p.ini)] : C.muted, bi: C[grade(p.fin)], ci: C[grade(p.tone)] } : { a: "", b: "", c: "", ai: C.muted, bi: C.muted, ci: C.muted } };
    });
    const cur = sy[pick], total = done ? this.total() : 0, whole_ = total < 60 ? 'bad' : done && take.s.some(p => markOf(p) !== 'good') ? 'mid' : 'good', set = (o) => () => { this.halt(); this.t = null; this.timer.forEach(clearTimeout); this.setState({ playing: "", phase: "idle", tries: 0, pick: 0, ...o }); };
    return {
      sy, cur, n, cols: `repeat(${n}, minmax(0, 1fr))`, fresh: !done, done, rows: done ? cur.rows : [], word: w.c, en: w.en, pinyin: w.syl.map(seen).join(w.syl.length > 2 ? " " : ""), many: n > 1, lone: n === 1,
      total, totalInk: C[whole_], ring: `${total * 1.005} 200`, totalWord: { good: "Good", mid: "Nearly there", bad: "Try it again" }[whole_], title: done ? take.s[pick].title : "", tip: done ? take.s[pick].tip : "", tipInk: done ? C[markOf(take.s[pick])] : C.muted,
      items: this.items().map((x, i) => ({ c: x.c, p: x.syl.map(seen).join(""), en: x.en, on: i === st.item, bg: i === st.item ? INK.fg : INK.panel, fg: i === st.item ? INK.panel : INK.fg, sub: i === st.item ? INK.onSoft : INK.muted, line: i === st.item ? INK.fg : INK.line, go: set({ item: i }) })),
      tones: [1, 2, 3, 4, 5].map(t => { const g = D.alone[t], on = t === st.tone; return { t, text: D.sylTone[t], c: D.sheet[t][0].c, on, line: pathOf(g.v, 8, 92), ink: INK.t[t - 1], fade: on ? 1 : .55, bg: on ? INK.panel : "transparent", fg: on ? INK.fg : INK.muted, w: on ? 700 : 500, shade: on ? "0 1px 3px rgba(34,31,26,.18)" : "none", rule: on ? INK.t[t - 1] : "transparent", thick: on ? 4 : 2.6, dot: on ? INK.fg : INK.line, go: set({ tone: t, item: 0 }) }; }), toneText: D.sylTone[st.tone], toneName: D.toneName[st.tone], toneInk: INK.t[st.tone - 1], toneChar: D.sheet[st.tone][0].c, toneMeans: D.sheet[st.tone][0].en, prevTone: st.tone > 1 ? D.sylTone[st.tone - 1] : "", nextTone: st.tone < 5 ? D.sylTone[st.tone + 1] : "", prev: set({ tone: Math.max(1, st.tone - 1), item: 0 }), next: set({ tone: Math.min(5, st.tone + 1), item: 0 }),
      play: () => this.play("all", { slow: st.slow }), playing: st.playing === "all", stopped: st.playing !== "all", hear: () => this.play("all"), slowly: () => this.play("slow", { slow: true }), slowing: st.playing === "slow", notSlowing: st.playing !== "slow", mine: () => this.play("you", { you: true }), mining: st.playing === "you",
      fast: () => this.setState({ slow: false }), half: () => this.setState({ slow: true }), fastBg: st.slow ? "transparent" : INK.panel, halfBg: st.slow ? INK.panel : "transparent", isFast: !st.slow, isSlow: st.slow,
      record: () => this.record(), recording: st.phase === "rec", ready: st.phase !== "rec", micName: st.phase === "rec" ? "Listening…" : st.phase === "wait" ? "One moment…" : done ? "Say it again" : n > 6 ? "Say the sentence" : "Say " + w.c, glow: st.phase === "rec" ? `0 0 0 9px ${INK.glow}` : "none",
      seek: e => this.seekTo(T.from + e.target.value / 1000 * (T.till - T.from)), tapeH: done ? "209px" : "134px", sheetH: done || st.phase === "wait" ? "792px" : "700px", ref: { band: el => this.hold(el), tape: el => { this.el.tape = el; }, row: el => { this.el.row = el; }, mouth: el => { this.el.mouth = el; }, seek: el => { this.el.seek = el; }, fill: el => { this.el.fill = el; }, head: el => { this.el.head = el; } }, note: st.note, moment: seen(w.syl[pick]),
    };
  }
}
