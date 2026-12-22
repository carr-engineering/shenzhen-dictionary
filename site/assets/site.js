// szdict.com's static pages (GLB-113): everything here is an enhancement of a page that reads
// complete without it.
//
// - Store banner, audio, the examples' "more" button, Word of the Day for the visitor's own day.
// - Stroke order, drawn from the app's own stroke archives (strokes/<n>.hzb).
// - HSK: search across every level, and the filter and part-of-speech chips of a level's list.
// - The download: search, Reading and OCR need the offline dictionary. The page stores it with the
//   app's own store worker (sqlite-worker.js, `install`), and OCR's models with the recognition
//   worker (`fetch`), exactly as the app would; it starts on its own only on Wi-Fi, Ethernet or a
//   desktop that does not say (never with Save-Data, on mobile data, or on a phone that does not say).
// - The handover: when the visitor asks for something only the app does and the dictionary is
//   stored, the page opens the app at that place (the URL with ?app, which serves the app shell;
//   index.html drops the parameter). The app never replaces a page the visitor is reading.
(function () {
  "use strict";
  var doc = document.documentElement;
  var MODE = doc.getAttribute("data-mode") === "yue" ? "yue" : "zh";
  var reduceMotion = matchMedia("(prefers-reduced-motion: reduce)").matches;

  function $(sel, root) { return (root || document).querySelector(sel); }
  function $$(sel, root) { return Array.prototype.slice.call((root || document).querySelectorAll(sel)); }
  function esc(s) {
    return String(s).replace(/[&<>"]/g, function (c) { return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]; });
  }
  function el(tag, cls, html) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (html != null) e.innerHTML = html;
    return e;
  }

  // Material Symbols (outlined, 24 px; Apache License 2.0), as in generate.py.
  var ICONS = {
    download: "M480-320 280-520l56-58 104 104v-326h80v326l104-104 56 58-200 200ZM240-160q-33 0-56.5-23.5T160-240v-120h80v120h480v-120h80v120q0 33-23.5 56.5T720-160H240Z",
    search: "M784-120 532-372q-30 24-69 38t-83 14q-109 0-184.5-75.5T120-580q0-109 75.5-184.5T380-840q109 0 184.5 75.5T640-580q0 44-14 83t-38 69l252 252-56 56ZM380-400q75 0 127.5-52.5T560-580q0-75-52.5-127.5T380-760q-75 0-127.5 52.5T200-580q0 75 52.5 127.5T380-400Z",
    reading: "M560-564v-68q33-14 67.5-21t72.5-7q26 0 51 4t49 10v64q-24-9-48.5-13.5T700-600q-38 0-73 9.5T560-564Zm0 220v-68q33-14 67.5-21t72.5-7q26 0 51 4t49 10v64q-24-9-48.5-13.5T700-380q-38 0-73 9t-67 27Zm0-110v-68q33-14 67.5-21t72.5-7q26 0 51 4t49 10v64q-24-9-48.5-13.5T700-490q-38 0-73 9.5T560-454ZM260-320q47 0 91.5 10.5T440-278v-394q-41-24-87-36t-93-12q-36 0-71.5 7T120-692v396q35-12 69.5-18t70.5-6Zm260 42q44-21 88.5-31.5T700-320q36 0 70.5 6t69.5 18v-396q-33-14-68.5-21t-71.5-7q-47 0-93 12t-87 36v394Zm-40 118q-48-38-104-59t-116-21q-42 0-82.5 11T100-198q-21 11-40.5-1T40-234v-482q0-11 5.5-21T62-752q46-24 96-36t102-12q58 0 113.5 15T480-740q51-30 106.5-45T700-800q52 0 102 12t96 36q11 5 16.5 15t5.5 21v482q0 23-19.5 35t-40.5 1q-37-20-77.5-31T700-240q-60 0-116 21t-104 59ZM280-494Z",
    ocr: "M480-260q75 0 127.5-52.5T660-440q0-75-52.5-127.5T480-620q-75 0-127.5 52.5T300-440q0 75 52.5 127.5T480-260Zm0-80q-42 0-71-29t-29-71q0-42 29-71t71-29q42 0 71 29t29 71q0 42-29 71t-71 29ZM160-120q-33 0-56.5-23.5T80-200v-480q0-33 23.5-56.5T160-760h126l74-80h240l74 80h126q33 0 56.5 23.5T880-680v480q0 33-23.5 56.5T800-120H160Zm0-80h640v-480H638l-73-80H395l-73 80H160v480Zm320-240Z",
    signal: "M200-160v-240h120v240H200Zm240 0v-440h120v440H440Zm240 0v-640h120v640H680Z",
    close: "m256-200-56-56 224-224-224-224 56-56 224 224 224-224 56 56-224 224 224 224-56 56-224-224-224 224Z",
    check: "M382-240 154-468l57-57 171 171 367-367 57 57-424 424Z",
    play: "M320-200v-560l440 280-440 280Zm80-280Zm0 134 210-134-210-134v268Z",
  };
  function icon(name, size) {
    size = size || 22;
    return '<svg class="icon" width="' + size + '" height="' + size + '" viewBox="0 -960 960 960" fill="currentColor" ' +
      'aria-hidden="true"><path d="' + (ICONS[name] || "") + '"/></svg>';
  }

  // ---- Store banner: closing it is remembered on this device (the head script hides it before paint).
  $$("[data-banner-close]").forEach(function (b) {
    b.addEventListener("click", function () {
      doc.classList.add("no-banner");
      try { localStorage.setItem("szdict.banner", "closed"); } catch (e) {}
    });
  });

  // ---- Audio
  var player = null;
  document.addEventListener("click", function (e) {
    var b = e.target.closest && e.target.closest("[data-audio]");
    if (!b) return;
    e.preventDefault();
    if (player) { player.onended = player.onerror = null; player.pause(); }
    $$(".playing").forEach(function (x) { x.classList.remove("playing"); });
    // A word recording, or its syllables one after another when it has none (MED-003…MED-007).
    var clips = b.getAttribute("data-audio").split(" ").filter(Boolean), i = 0;
    function stop() { b.classList.remove("playing"); }
    function next() {
      if (i >= clips.length) return stop();
      var p = player = new Audio(clips[i++]);
      p.onended = function () { if (player === p) next(); };
      p.onerror = function () { if (player === p) stop(); };
      p.play().catch(function () { if (player === p) stop(); });
    }
    b.classList.add("playing");
    next();
  });

  // ---- Examples: the pill button shows the rest.
  $$("[data-more]").forEach(function (b) {
    var label = b.innerHTML;
    b.addEventListener("click", function () {
      var list = b.previousElementSibling;
      var open = list.classList.toggle("open");
      list.classList.toggle("collapsed", !open);
      b.setAttribute("aria-expanded", String(open));
      b.innerHTML = open ? "− Fewer examples" : label;
    });
  });

  // ---- Word of the Day: the page carries the picks of the days around its build; show the visitor's day.
  (function () {
    var box = $("[data-wotd]"), picks = $("[data-wotd-picks]");
    if (!box || !picks) return;
    try {
      var day = Math.floor((Date.now() - new Date().getTimezoneOffset() * 60000) / 86400000);
      var card = JSON.parse(picks.textContent)[String(day)];
      if (card && box.innerHTML !== card) box.innerHTML = card;
    } catch (e) {}
  })();

  // ---- Stroke order, from the animator library's HZB1 archives (one per code point % 1024).
  var Strokes = (function () {
    var COORDS = [2, 2, 4, 6, 0], LETTERS = "MLQCZ", Y_BASE = 900, shards = {};

    function shard(index) {
      if (!shards[index]) {
        shards[index] = fetch("/strokes/" + index + ".hzb").then(function (r) {
          if (!r.ok) throw new Error("HTTP " + r.status);
          return r.arrayBuffer();
        }).then(function (buf) {
          var view = new DataView(buf), bytes = new Uint8Array(buf);
          if (String.fromCharCode(bytes[0], bytes[1], bytes[2], bytes[3]) !== "HZB1") throw new Error("not HZB1");
          var count = view.getUint32(4, true), dirLen = view.getUint32(8, true), dir = {};
          for (var i = 0; i < count; i++) {
            var at = 20 + 12 * i;
            dir[view.getUint32(at, true)] = [view.getUint32(at + 4, true), view.getUint32(at + 8, true)];
          }
          return { view: view, bytes: bytes, dir: dir, payload: 20 + dirLen };
        });
      }
      return shards[index];
    }

    function zigzag(v) { return (v >>> 1) ^ -(v & 1); }

    function parse(s, cp) {
      var entry = s.dir[cp];
      if (!entry) return null;
      var pos = s.payload + entry[0], end = pos + entry[1], bytes = s.bytes;
      function u8() { if (pos >= end) throw new Error("truncated"); return bytes[pos++]; }
      function uv() {
        var value = 0;
        for (var i = 0; i < 5; i++) {
          var b = u8();
          value += (b & 127) * Math.pow(2, 7 * i);
          if (!(b & 128)) return value;
        }
        throw new Error("varint");
      }
      function deltas(n) {
        var out = [], prev = 0;
        for (var i = 0; i < n; i++) { prev += zigzag(uv()); out.push(prev); }
        return out;
      }
      var count = uv(), components = uv();
      for (var c = 0; c < components - 1; c++) { var skip = uv(); pos += skip; } // (not pos += uv(): uv moves pos)
      var strokes = [];
      for (var k = 0; k < count; k++) {
        var flags = uv(), header = uv();
        var n = Math.floor(header / 2), scale = header & 1 ? 2 : 1;
        var packedLen = Math.floor((n * 3 + 7) / 8), bits = [];
        for (var p = 0; p < packedLen; p++) bits.push(u8());
        var commands = [], points = 0;
        for (var i = 0; i < n; i++) {
          var bit = 3 * i, cmd = 0;
          for (var j = 0; j < 3; j++) cmd |= ((bits[(bit + j) >> 3] >> ((bit + j) & 7)) & 1) << j;
          commands.push(cmd);
          points += COORDS[cmd] / 2;
        }
        var xs = deltas(points), ys = deltas(points), path = "", q = 0;
        commands.forEach(function (cmd) {
          path += LETTERS[cmd];
          for (var t = 0; t < COORDS[cmd] / 2; t++, q++) path += (t ? " " : "") + xs[q] / scale + " " + (Y_BASE - ys[q] / scale);
        });
        var medians = [], px = 0, py = 0, m = uv();
        for (var t = 0; t < m; t++) {
          var xy = [];
          [0, 1].forEach(function (axis) {
            var v = uv(), value;
            if (v === 0xFFFFFFFF) {
              value = s.view.getFloat64(pos, true);
              pos += 8;
              if (axis) py = Math.trunc(value); else px = Math.trunc(value);
            } else {
              value = (axis ? py : px) + zigzag(v);
              if (axis) py = value; else px = value;
            }
            xy.push(axis ? Y_BASE - value : value);
          });
          medians.push(xy);
        }
        strokes.push({ outline: path, median: medians, radical: !!(flags & 1) });
      }
      return strokes;
    }

    var uid = 0;
    function svg(strokes, label) {
      var id = "st" + (uid++), defs = "", ghosts = "", draws = "", delay = 0;
      strokes.forEach(function (s, i) {
        var length = 0;
        for (var j = 1; j < s.median.length; j++) {
          length += Math.hypot(s.median[j][0] - s.median[j - 1][0], s.median[j][1] - s.median[j - 1][1]);
        }
        var dur = Math.round((0.25 + length / 1400) * 100) / 100;
        var median = "M" + s.median.map(function (p) { return Math.round(p[0] * 10) / 10 + " " + Math.round(p[1] * 10) / 10; }).join(" L");
        defs += '<clipPath id="' + id + "c" + i + '"><path d="' + s.outline + '"/></clipPath>';
        ghosts += '<path d="' + s.outline + '"/>';
        draws += '<path class="s' + (s.radical ? " rad" : "") + '" clip-path="url(#' + id + "c" + i + ')" d="' + median +
          '" style="--len:' + Math.round(length + 120) + ";--delay:" + delay.toFixed(2) + "s;--dur:" + dur + 's"/>' +
          '<path class="f' + (s.radical ? " rad" : "") + '" d="' + s.outline + '" style="--at:' + (delay + dur).toFixed(2) + 's"/>';
        delay += dur + 0.12;
      });
      return '<svg class="strokes" viewBox="0 0 1024 1024" role="img" aria-label="' + esc(label) + '">' +
        "<defs>" + defs + "</defs>" +
        '<g class="grid" aria-hidden="true"><path d="M0 512H1024M512 0V1024M0 0L1024 1024M1024 0L0 1024"/></g>' +
        '<g class="ghost">' + ghosts + '</g><g class="draw">' + draws + "</g></svg>";
    }

    function play(svgEl) {
      svgEl.classList.remove("playing");
      void svgEl.getBoundingClientRect();
      svgEl.classList.add("playing");
    }

    var seen = !reduceMotion && "IntersectionObserver" in window ? new IntersectionObserver(function (items) {
      items.forEach(function (it) {
        if (it.isIntersecting) { play(it.target); seen.unobserve(it.target); }
      });
    }, { threshold: 0.6 }) : null;

    function fill(card) {
      var ch = card.getAttribute("data-strokes"), cp = ch.codePointAt(0);
      shard(cp % 1024).then(function (s) {
        var strokes = parse(s, cp);
        if (!strokes || !strokes.length) return;
        var stage = $(".stroke-stage", card);
        var glyph = $(".stroke-glyph", stage);
        glyph.insertAdjacentHTML("afterend", svg(strokes, "Stroke order of " + ch));
        glyph.remove();
        var svgEl = $("svg.strokes", stage), button = $("[data-play]", stage);
        button.hidden = false;
        button.addEventListener("click", function () { svgEl.classList.add("armed"); play(svgEl); });
        if (seen) { svgEl.classList.add("armed"); seen.observe(svgEl); }
      }).catch(function (e) { console.warn("Stroke order of " + ch + " is unavailable:", e); /* the glyph stays */ });
    }

    return { fillAll: function () { $$("[data-strokes]").forEach(fill); } };
  })();
  Strokes.fillAll();

  // ---- HSK: search every level (overview), filter a level's list (level pages).
  function fold(s) {
    return s.normalize("NFD").replace(/[̀-ͯ]/g, "").replace(/ü/g, "v").toLowerCase();
  }
  // HSK overview: every word of the syllabus, from HSK 1 up. The page carries the first rows; the whole
  // catalogue (words.json, the same rows as data) loads on the first search, filter or "Show more".
  // Rows: [word, pinyin, toneless, gloss, levels, url, traditional, POS groups, POS label].
  (function () {
    var section = $("[data-catalogue]");
    if (!section) return;
    var input = $('[data-hsk-search="all"]', section), list = $(".catalogue-list", section);
    var more = $("[data-catalogue-more]", section), count = $("[data-catalogue-count]", section);
    var sortSelect = $("[data-catalogue-sort]", section);
    var step = +section.getAttribute("data-step") || 50, pos = "", words = null, loading = null;
    // "Show more" and the sort are remembered on this device: later searches show as many rows.
    function saved(key) { try { return localStorage.getItem("szdict.hsk." + key); } catch (e) { return null; } }
    function save(key, value) { try { localStorage.setItem("szdict.hsk." + key, String(value)); } catch (e) {} }
    var limit = Math.max(step, +saved("limit") || 0);
    var sort = saved("sort") || "level";
    if (sortSelect.querySelector('option[value="' + sort + '"]')) sortSelect.value = sort; else sort = "level";
    var LABEL = { 1: "HSK 1", 2: "HSK 2", 3: "HSK 3", 4: "HSK 4", 5: "HSK 5", 6: "HSK 6", 7: "HSK 7–9" };
    function load() {
      if (!loading) {
        loading = fetch("/zh/hsk/words.json").then(function (r) { return r.json(); }).then(function (rows) {
          words = rows.map(function (w, i) {
            return { w: w, i: i, toneless: fold(w[2]).replace(/\s+/g, ""), han: w[0] + " " + w[6], py: fold(w[2]).replace(/\s+/g, ""), en: w[3].toLowerCase(), pos: " " + w[7] + " " };
          });
        });
      }
      return loading;
    }
    var HAN = /[㐀-鿿豈-﫿]/;
    // Tone colours as generate.py's toned() and toned_reading(): only when they pair up one to one.
    function tonedHead(text, tones) {
      var chars = Array.from(text), han = chars.filter(function (c) { return HAN.test(c); });
      if (han.length !== tones.length) return esc(text);
      var i = 0;
      return chars.map(function (c) { return HAN.test(c) ? '<span class="t' + tones[i++] + '">' + esc(c) + "</span>" : esc(c); }).join("");
    }
    function tonedReading(display, tones) {
      var syl = display.split(/\s+/);
      if (syl.length !== tones.length) return esc(display);
      return syl.map(function (x, i) { return '<span class="t' + tones[i] + '">' + esc(x) + "</span>"; }).join(" ");
    }
    function row(w) {
      return '<li data-pos="' + esc(w[7]) + '"><a href="' + esc(w[5]) + '"><span class="hl-head"><span lang="zh-Hans">' +
        tonedHead(w[0], w[9] || "") + '</span></span><span class="hl-reading">' + tonedReading(w[1], w[9] || "") + '</span><span class="hl-pos">' +
        w[4].map(function (l, i) {
          return '<span class="hsk-pill hsk' + l + '">' + LABEL[l] + (i === 0 && w[8] ? " · " + esc(w[8]) : "") + "</span>";
        }).join("") +
        '</span><span class="hl-gloss">' + esc(w[3]) + "</span></a></li>";
    }
    // Ranked like the app's search: exact form or reading first, then prefixes, then meanings.
    function matches() {
      var q = input.value.trim(), out = [];
      var han = /[㐀-鿿豈-﫿]/.test(q), fq = fold(q).replace(/\s+/g, ""), lq = q.toLowerCase();
      var word = new RegExp("(^|[^a-z])" + lq.replace(/[.*+?^${}()|[\]\\]/g, "\\$&") + "($|[^a-z])");
      words.forEach(function (x) {
        if (pos && x.pos.indexOf(" " + pos + " ") < 0) return;
        var score = 0;
        if (q) {
          score = -1;
          if (han) {
            if (x.w[0] === q || x.w[6] === q) score = 0;
            else if (x.han.indexOf(q) >= 0) score = 2;
          } else {
            if (x.py === fq) score = 0;
            else if (x.py.indexOf(fq) === 0) score = 1;
            else if (word.test(x.en)) score = 2;
            else if (x.en.indexOf(lq) >= 0) score = 3;
          }
        }
        if (score >= 0) out.push([score, x.i, x.w, x]);
      });
      // A search keeps the best matches first (exact, then prefix, then meaning), each group in the chosen order.
      var byScore = !!q;
      function level(a) { return a[2][4][0]; }
      function pinyin(a, b) { return a[3].toneless < b[3].toneless ? -1 : a[3].toneless > b[3].toneless ? 1 : (a[2][1] < b[2][1] ? -1 : a[2][1] > b[2][1] ? 1 : 0); }
      return out.sort(function (a, b) {
        if (byScore && a[0] !== b[0]) return a[0] - b[0];
        if (sort === "level-desc") return level(b) - level(a) || a[1] - b[1];
        if (sort === "pinyin") return pinyin(a, b) || a[1] - b[1];
        if (sort === "pinyin-desc") return pinyin(b, a) || a[1] - b[1];
        return a[1] - b[1];
      });
    }
    function render() {
      load().then(function () {
        var found = matches(), shown = found.slice(0, limit), q = input.value.trim();
        list.innerHTML = shown.map(function (r) { return row(r[2]); }).join("");
        count.textContent = found.length === 0 ? (q ? "No HSK word matches “" + q + "”." : "No words.") :
          shown.length.toLocaleString("en") + " of " + found.length.toLocaleString("en") + " words" +
          (q || pos || sort !== "level" ? "" : ", from HSK 1 up");
        more.hidden = found.length <= shown.length;
        more.textContent = "Show " + Math.min(step, found.length - shown.length) + " more";
      });
    }
    var timer = null;
    input.addEventListener("focus", load);
    input.addEventListener("input", function () { clearTimeout(timer); timer = setTimeout(render, 120); });
    sortSelect.addEventListener("change", function () { sort = sortSelect.value; save("sort", sort); render(); });
    $$("[data-pos-filter]", section).forEach(function (chip) {
      chip.addEventListener("click", function () {
        pos = chip.getAttribute("data-pos-filter");
        $$("[data-pos-filter]", section).forEach(function (c) { c.setAttribute("aria-pressed", String(c === chip)); });
        render();
      });
    });
    more.addEventListener("click", function () { limit += step; save("limit", limit); render(); });
    // A visitor who showed more rows, or chose another order, sees the list that way on arrival too.
    if (limit > step || sort !== "level") render();
  })();

  (function () {
    var input = $('[data-hsk-search="level"]'), list = $(".hsk-list");
    if (!input || !list) return;
    var rows = $$("li", list), tiles = $$(".char-tiles [data-q]"), count = $("[data-filter-count]");
    var pos = "";
    function apply() {
      var q = fold(input.value.trim()), shown = 0;
      rows.forEach(function (li) {
        var ok = (!q || fold(li.getAttribute("data-q")).indexOf(q) >= 0) &&
          (!pos || (" " + li.getAttribute("data-pos") + " ").indexOf(" " + pos + " ") >= 0);
        li.hidden = !ok;
        if (ok) shown++;
      });
      tiles.forEach(function (t) { t.hidden = !!q && fold(t.getAttribute("data-q")).indexOf(q) < 0; });
      var filtered = !!q || !!pos;
      count.hidden = !filtered;
      count.textContent = shown === 0 ? "No words match." : shown.toLocaleString("en") + " of " + rows.length.toLocaleString("en") + " words";
    }
    input.addEventListener("input", apply);
    $$("[data-pos-filter]").forEach(function (chip) {
      chip.addEventListener("click", function () {
        pos = chip.getAttribute("data-pos-filter");
        $$("[data-pos-filter]").forEach(function (c) { c.setAttribute("aria-pressed", String(c === chip)); });
        apply();
      });
    });
  })();

  // ---- The offline dictionary: what is stored, downloading it, and handing over to the app.
  var Store = (function () {
    var DATASET = { zh: "data/mandarin.db", yue: "data/cantonese.db" };
    var MODEL = { zh: "data/mandarin-lm.db", yue: "data/cantonese-lm.db" };
    var APP_MB = 7; // the app itself (code and fonts), precached by the service worker
    var sizes = null, ocrBytes = 0, stored = {}, progress = {}, worker = null, ocrWorker = null;
    var phase = "checking", ocrPhase = "idle", failed = null, listeners = [];
    var canStore = !!(window.Worker && navigator.storage && navigator.storage.getDirectory);

    function files(feature) {
      var list = [DATASET[MODE]];
      if (feature === "reading" || feature === "ocr") list.push(MODEL[MODE]);
      return list;
    }
    function emit() { listeners.forEach(function (f) { f(); }); }

    var manifests = Promise.all([
      fetch("/data/manifest.json", { cache: "no-cache" }).then(function (r) { return r.json(); }).catch(function () { return null; }),
      fetch("/models/manifest.json").then(function (r) { return r.json(); }).catch(function () { return null; }),
    ]).then(function (m) {
      sizes = {};
      if (m[0] && m[0].files) Object.keys(m[0].files).forEach(function (k) { sizes["data/" + k] = m[0].files[k].size; });
      if (m[1] && m[1].sets && m[1].files) {
        (m[1].sets.ocr2 || []).forEach(function (f) { ocrBytes += (m[1].files[f] || {}).size || 0; });
      }
    });

    // The installed files, from the store worker's pointer file (written only after verification).
    var checked = (canStore ? navigator.storage.getDirectory().then(function (root) {
      return root.getFileHandle("szdict-datasets.json");
    }).then(function (h) { return h.getFile(); }).then(function (f) { return f.text(); }).then(function (t) {
      var p = JSON.parse(t) || {};
      Object.keys(p).forEach(function (k) { if (p[k]) stored[k] = true; });
    }).catch(function () {}) : Promise.resolve()).then(function () {
      phase = has(files("search")) ? "ready" : "idle";
      emit();
    });

    function has(list) { return list.every(function (f) { return stored[f]; }); }

    function mb(bytes) { return Math.max(1, Math.round(bytes / 1e6)); }
    function need(feature) {
      var rows = [];
      files(feature).forEach(function (f) {
        if (stored[f]) return;
        var label = f === DATASET[MODE] ? (MODE === "yue" ? "Cantonese dictionary" : "Mandarin dictionary") : "Word segmentation";
        rows.push([label, (sizes && sizes[f]) || 0]);
      });
      if (rows.length && navigator.serviceWorker && !navigator.serviceWorker.controller) rows.push(["The app", APP_MB * 1e6]);
      if (feature === "ocr" && ocrPhase !== "done") rows.push(["Text recognition", ocrBytes]);
      var total = rows.reduce(function (a, r) { return a + r[1]; }, 0);
      return { rows: rows.map(function (r) { return [r[0], mb(r[1])]; }), total: mb(total) };
    }

    function ensureWorker() {
      if (worker) return worker;
      worker = new Worker("/sqlite-worker.js", { type: "module" });
      worker.onmessage = function (event) {
        var m = event.data && event.data.id === -1 ? event.data.data : null;
        if (!m) return;
        if (m.evt === "download" && !m.background) {
          progress[m.file] = { loaded: m.loaded, total: m.total || (sizes && sizes[m.file]) || 0 };
          if (m.error) failed = m.error;
          emit();
        } else if (m.evt === "installed") {
          if (m.error) failed = m.error;
          else if (m.persistent) stored[m.file] = true;
          else canStore = false;
          progress[m.file] = progress[m.file] || { loaded: 1, total: 1 };
          progress[m.file].done = true;
          settle();
        }
      };
      // The store's files can be open in one worker only: let the app's worker have them at once.
      addEventListener("pagehide", function () { if (worker) { worker.terminate(); worker = null; } });
      return worker;
    }

    var wanted = {};
    function start(feature) {
      feature = feature || "search";
      if (!canStore) { settle(); return; }
      var list = files(feature).filter(function (f) { return !stored[f] && !wanted[f]; });
      // The app itself, so it opens at once (the service worker precaches its shell when installed).
      if (navigator.serviceWorker && !navigator.serviceWorker.controller) {
        navigator.serviceWorker.register("/sw.js").catch(function () {});
      }
      if (list.length) {
        failed = null;
        phase = "downloading";
        list.forEach(function (f) { wanted[f] = true; progress[f] = { loaded: 0, total: (sizes && sizes[f]) || 0 }; });
        ensureWorker().postMessage({ install: list });
      }
      if (feature === "ocr" && ocrPhase === "idle") fetchOcr();
      emit();
    }

    function fetchOcr() {
      ocrPhase = "downloading";
      progress.ocr = { loaded: 0, total: ocrBytes };
      ocrWorker = new Worker("/recognition-worker.js");
      ocrWorker.onmessage = function (event) {
        var m = event.data || {};
        if (m.progress && m.loaded >= 0) progress.ocr = { loaded: m.loaded, total: m.total || ocrBytes };
        if (m.done || m.error) {
          ocrPhase = m.error ? "idle" : "done";
          if (m.error) failed = String(m.error);
          ocrWorker.terminate();
          ocrWorker = null;
          settle();
        }
        emit();
      };
      ocrWorker.postMessage({ id: 1, op: "fetch", kind: "ocr2" });
    }

    function settle() {
      var busy = Object.keys(wanted).some(function (f) { return !stored[f] && !(progress[f] && progress[f].done); }) ||
        ocrPhase === "downloading";
      if (!busy) phase = has(files("search")) || !canStore ? "ready" : (failed ? "failed" : "idle");
      emit();
    }

    function percent(feature) {
      var keys = files(feature).filter(function (f) { return wanted[f] || stored[f]; });
      if (feature === "ocr") keys.push("ocr");
      var loaded = 0, total = 0;
      keys.forEach(function (k) {
        var p = progress[k];
        var size = k === "ocr" ? ocrBytes : (sizes && sizes[k]) || 0;
        total += p && p.total ? p.total : size;
        loaded += stored[k] || (k === "ocr" && ocrPhase === "done") ? (p && p.total ? p.total : size) : (p ? p.loaded : 0);
      });
      return { loaded: loaded, total: total, p: total ? Math.min(1, loaded / total) : 0 };
    }

    function readyFor(feature) {
      if (!canStore) return true; // the app downloads by itself
      return has(files(feature)) && (feature !== "ocr" || ocrPhase === "done");
    }

    return {
      ready: checked, manifests: manifests, start: start, need: need, percent: percent, readyFor: readyFor,
      on: function (f) { listeners.push(f); }, get phase() { return phase; }, get failed() { return failed; },
      get canStore() { return canStore; }, mb: mb,
    };
  })();

  // When the download may start without asking.
  function isPhone() {
    return /Android|iPhone|iPad|iPod|Mobi/.test(navigator.userAgent) ||
      (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
  }
  function mayAutoDownload() {
    var forced = (location.search.match(/[?&]net=(\w+)/) || [])[1]; // ?net=cellular|wifi, for trying the page
    if (forced) return forced === "wifi" || forced === "ethernet";
    var c = navigator.connection;
    if (c) {
      if (c.saveData) return false;
      if (c.type === "cellular") return false;
      if (c.type === "wifi" || c.type === "ethernet") return true;
    }
    return !isPhone();
  }
  var auto = mayAutoDownload();

  // ---- The handover: open the app at the place the visitor asked for.
  var pending = null; // { feature, url }
  function appUrl(path, params) {
    var query = new URLSearchParams(params || {});
    query.set("app", "1");
    return path + "?" + query.toString();
  }
  function handOver(intent) {
    pending = intent;
    if (Store.readyFor(intent.feature)) { location.assign(intent.url); return true; }
    Store.start(intent.feature);
    return false;
  }
  Store.on(function () {
    if (pending && Store.readyFor(pending.feature)) {
      var url = pending.url;
      pending = null;
      location.assign(url);
    }
  });

  // Small progress chip while the dictionary downloads on its own, so the page can be read meanwhile.
  var chipEl = null;
  function chip() {
    var busy = Store.phase === "downloading" && !pending && !$(".need-app:not([hidden])") &&
      !$(".search-panel:not([hidden]) .progress");
    if (!busy) { if (chipEl) { chipEl.remove(); chipEl = null; } return; }
    if (!chipEl) {
      chipEl = el("div", "dl-chip");
      chipEl.setAttribute("role", "status");
      document.body.appendChild(chipEl);
    }
    var pct = Math.round(Store.percent("search").p * 100);
    chipEl.innerHTML = '<span class="ring" style="--p:' + pct + '"></span>Downloading the dictionary · ' + pct + "%";
  }
  Store.on(chip);

  var toastShown = false;
  Store.on(function () {
    if (Store.phase === "ready" && Store.canStore && wasDownloading && !toastShown && !pending) {
      toastShown = true;
      var t = el("div", "toast", "Dictionary downloaded: search, Reading and OCR work offline now.");
      t.setAttribute("role", "status");
      document.body.appendChild(t);
      setTimeout(function () { t.remove(); }, 5000);
    }
  });
  var wasDownloading = false;
  Store.on(function () { if (Store.phase === "downloading") wasDownloading = true; });

  function progressHtml(feature, title) {
    var pr = Store.percent(feature), pct = Math.round(pr.p * 100);
    return '<div class="progress-row"><span class="pr-title">' + esc(title) + "</span><b>" + pct + "%</b></div>" +
      '<div class="progress"><div style="width:' + pct + '%"></div></div>' +
      '<div class="progress-row"><span>' + Store.mb(pr.loaded) + " of " + Store.mb(pr.total) + " MB</span></div>";
  }

  var FEATURES = {
    search: { name: "Search", icon: "search", url: function (q) { return appUrl("/" + MODE + "/search", q ? { q: q } : null); },
      text: "Download it once and search, Reading and OCR work offline from then on. Your search runs as soon as it’s ready." },
    reading: { name: "Reading", icon: "reading", url: function () { return appUrl("/reading"); },
      text: "Download it once and Reading, search and OCR work offline from then on. Nothing you paste is uploaded." },
    ocr: { name: "OCR", icon: "ocr", url: function () { return appUrl("/ocr"); },
      text: "Text is read right here on your device, then every word is looked up in the dictionary. Images are never uploaded." },
  };

  // Reading and OCR: a sheet on phones, a dialog on wide screens.
  var sheet = null, sheetFeature = null;
  function buildSheet() {
    sheet = el("div", "need-app");
    sheet.hidden = true;
    sheet.innerHTML =
      '<div class="need-app-scrim" data-close></div>' +
      '<div class="need-app-sheet" role="dialog" aria-modal="true" aria-labelledby="need-title">' +
      '<span class="sheet-handle"></span>' +
      '<div class="need-head"><span class="need-icon" data-icon></span>' +
      '<button class="icon-btn" type="button" aria-label="Close" data-close>' + icon("close") + "</button></div>" +
      '<h2 id="need-title" data-title></h2>' +
      '<div data-state="idle"><p data-text></p><div class="size-table" data-sizes></div>' +
      '<p class="net-note" data-net>' + icon("signal", 18) + "<span>You seem to be on mobile data.</span></p>" +
      '<button class="btn btn-primary btn-block" type="button" data-download></button>' +
      '<button class="btn btn-text btn-block" type="button" data-close>Not now</button></div>' +
      '<div data-state="downloading"><p data-wait></p><div data-progress></div>' +
      '<button class="btn btn-outline btn-block" type="button" data-close>Keep browsing</button></div>' +
      '<div data-state="failed"><p data-error></p><button class="btn btn-primary btn-block" type="button" data-retry>Try again</button></div>' +
      "</div>";
    document.body.appendChild(sheet);
    $$("[data-close]", sheet).forEach(function (b) { b.addEventListener("click", closeSheet); });
    $("[data-download]", sheet).addEventListener("click", function () { handOver({ feature: sheetFeature, url: FEATURES[sheetFeature].url() }); });
    $("[data-retry]", sheet).addEventListener("click", function () { handOver({ feature: sheetFeature, url: FEATURES[sheetFeature].url() }); });
    document.addEventListener("keydown", function (e) { if (e.key === "Escape" && !sheet.hidden) closeSheet(); });
    Store.on(renderSheet);
  }
  function closeSheet() {
    sheet.hidden = true;
    // The download goes on; the app opens only when the visitor asks again.
    if (pending && pending.feature === sheetFeature) pending = null;
    sheetFeature = null;
    chip();
  }
  function openSheet(feature) {
    if (!sheet) buildSheet();
    sheetFeature = feature;
    var f = FEATURES[feature];
    $("[data-icon]", sheet).innerHTML = icon(f.icon, 26);
    $("[data-text]", sheet).textContent = f.text;
    $("[data-net]", sheet).hidden = auto;
    sheet.hidden = false;
    renderSheet();
    var focus = $("[data-state]:not([hidden]) button", sheet);
    if (focus) focus.focus();
  }
  function renderSheet() {
    if (!sheet || sheet.hidden || !sheetFeature) return;
    var f = FEATURES[sheetFeature], downloading = !!pending && pending.feature === sheetFeature;
    var state = Store.failed && !downloading ? "failed" : downloading ? "downloading" : "idle";
    $("[data-title]", sheet).textContent = state === "downloading" ? f.name + " opens when the dictionary is ready"
      : state === "failed" ? "The download stopped" : f.name + " needs the offline dictionary";
    $$("[data-state]", sheet).forEach(function (x) { x.hidden = x.getAttribute("data-state") !== state; });
    if (state === "idle") {
      var n = Store.need(sheetFeature);
      $("[data-sizes]", sheet).innerHTML = n.rows.map(function (r) {
        return "<div><span>" + esc(r[0]) + "</span><span>" + r[1] + " MB</span></div>";
      }).join("") + (n.rows.length > 1 ? '<div class="total"><span>Total</span><span>' + n.total + " MB</span></div>" : "");
      $("[data-download]", sheet).textContent = "Download " + n.total + " MB";
    } else if (state === "downloading") {
      $("[data-wait]", sheet).textContent = "This happens once. " + f.name + " opens by itself when it’s done.";
      $("[data-progress]", sheet).innerHTML = progressHtml(sheetFeature, "Downloading");
    } else {
      $("[data-error]", sheet).textContent = "Check the connection and try again. What was already downloaded is kept.";
    }
  }
  $$("button[data-needs]").forEach(function (b) {
    b.addEventListener("click", function () {
      var feature = b.getAttribute("data-needs");
      if (Store.readyFor(feature)) { location.assign(FEATURES[feature].url()); return; }
      if (Store.phase === "downloading" || auto) handOver({ feature: feature, url: FEATURES[feature].url() });
      openSheet(feature);
    });
  });
  $$("textarea[data-needs-input]").forEach(function (t) {
    t.addEventListener("keydown", function (e) {
      if (e.key === "Enter" && (e.metaKey || e.ctrlKey)) $('button[data-needs="' + t.getAttribute("data-needs-input") + '"]').click();
    });
  });

  // Search: an inline panel under the field that keeps what was typed; the search runs in the app.
  $$("form[data-needs=search]").forEach(function (form) {
    var panel = $("[data-search-panel]", form), input = $("input", form), shown = false;
    function render() {
      if (!shown) return;
      var typed = input.value.trim(), downloading = !!pending && pending.feature === "search";
      if (Store.phase === "checking") return;
      if (downloading || (Store.phase === "downloading" && !Store.readyFor("search"))) {
        panel.innerHTML = progressHtml("search", "Downloading the dictionary") +
          "<p class=\"sp-note\">" + (typed ? "Results for “" + esc(typed) + "” open as soon as it’s ready."
            : "Search opens as soon as it’s ready.") + " You can keep reading meanwhile.</p>";
      } else if (Store.failed) {
        panel.innerHTML = "<p>The download stopped. Check the connection and try again; what was downloaded is kept.</p>" +
          '<button class="btn btn-primary btn-block" type="button" data-dl>Try again</button>';
      } else {
        var n = Store.need("search");
        panel.innerHTML =
          '<div class="sp-head"><span class="need-icon">' + icon("download", 24) + "</span><div>" +
          "<h3>Search needs the offline dictionary</h3><p>" + FEATURES.search.text + "</p></div></div>" +
          '<div class="size-table">' + n.rows.map(function (r) { return "<div><span>" + esc(r[0]) + "</span><span>" + r[1] + " MB</span></div>"; }).join("") + "</div>" +
          (auto ? "" : '<p class="net-note">' + icon("signal", 18) + "<span>You seem to be on mobile data.</span></p>") +
          '<button class="btn btn-primary btn-block" type="button" data-dl>Download ' + n.total + " MB</button>" +
          '<a class="btn btn-text btn-block" href="#get-app" data-get-app>Get the app instead</a>';
      }
      panel.hidden = false;
    }
    function go() {
      var q = input.value.trim();
      return handOver({ feature: "search", url: FEATURES.search.url(q) });
    }
    Store.on(function () {
      // Keep the URL in step with what is typed, so the app opens on the latest query.
      if (pending && pending.feature === "search") pending.url = FEATURES.search.url(input.value.trim());
      render();
    });
    function show() {
      if (Store.readyFor("search")) return; // typing happens here; Enter opens the app
      shown = true;
      if (Store.phase === "downloading" || auto) go();
      render();
    }
    input.addEventListener("focus", show);
    input.addEventListener("input", function () {
      if (pending && pending.feature === "search") pending.url = FEATURES.search.url(input.value.trim());
      render();
    });
    form.addEventListener("submit", function (e) {
      e.preventDefault();
      if (Store.readyFor("search")) { location.assign(FEATURES.search.url(input.value.trim())); return; }
      shown = true;
      go();
      render();
    });
    // /zh/search?q= serves this page (the app opens only on request): the query is the visitor's
    // search, so it is run as if typed here. The panel asks before a download where it would ask anyway.
    var asked = /\/search\/?$/.test(location.pathname) && new URLSearchParams(location.search).get("q");
    if (asked && form === $("form.search")) {
      input.value = asked;
      Promise.all([Store.ready, Store.manifests]).then(function () {
        if (Store.readyFor("search")) { location.replace(FEATURES.search.url(asked)); return; }
        shown = true;
        if (Store.phase === "downloading" || auto) go();
        render();
      });
    }
    panel.addEventListener("click", function (e) {
      if (e.target.closest("[data-dl]")) { go(); render(); input.focus(); }
      if (e.target.closest("[data-get-app]")) {
        e.preventDefault();
        var card = $(".app-card");
        if (card) card.scrollIntoView({ behavior: reduceMotion ? "auto" : "smooth", block: "center" });
      }
    });
  });

  // The Simplified/Traditional switch is the visitor's script setting, shared with the app
  // (szdict.setting.script.*, "simplified" | "traditional"). A link opens the other script's page;
  // a button (home) switches the page's words in place.
  var scriptKey = "szdict.setting.script." + (MODE === "yue" ? "cantonese" : "mandarin");
  function syncSwitch(view) {
    $$(".script-switch button[data-script-pick]").forEach(function (b) {
      b.setAttribute("aria-pressed", b.getAttribute("data-script-pick") === view ? "true" : "false");
    });
  }
  if ($(".script-switch button")) syncSwitch(doc.getAttribute("data-view"));
  $$("[data-script-pick]").forEach(function (pick) {
    pick.addEventListener("click", function () {
      var view = pick.getAttribute("data-script-pick");
      try { localStorage.setItem(scriptKey, view === "hant" ? "traditional" : "simplified"); } catch (e) {}
      if (pick.tagName === "BUTTON") { doc.setAttribute("data-view", view); syncSwitch(view); }
    });
  });

  // "Web app": opens the app here when this page has an app route (GLB-110), else at the start.
  var HAS_APP_ROUTE = /^\/(|zh|yue|(zh|yue)\/search|zh\/hsk(\/[1-7])?|reading|ocr|privacy|(zh|yue)-(hans|hant)\/word\/[^/]+(\/[^/]+)?)\/?$/;
  $$("a[data-open-app]").forEach(function (a) {
    if (HAS_APP_ROUTE.test(location.pathname)) a.href = location.pathname + "?app=1";
  });

  // Start on its own when allowed, once the page has settled.
  Promise.all([Store.ready, Store.manifests]).then(function () {
    // The dictionary is stored but no service worker controls the site (cleared, or a failed update):
    // install it again, so the visitor's next step opens the app (GLB-113).
    if (Store.readyFor("search") && navigator.serviceWorker && !navigator.serviceWorker.controller) {
      navigator.serviceWorker.register("/sw.js").catch(function () {});
    }
    chip();
    if (auto && Store.phase === "idle" && Store.canStore) {
      (window.requestIdleCallback || function (f) { setTimeout(f, 1500); })(function () { setTimeout(function () { Store.start("search"); }, 800); });
    }
  });
})();
