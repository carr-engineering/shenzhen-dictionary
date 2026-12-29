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
// - Interface language (GLB-115): English, 简体中文 or 繁體中文. The page is rendered in the language of
//   its `?hl=`; without one, the visitor's saved choice or browser language is applied here, in place.
//   The switch changes every label without a reload (the page carries its labels in all three
//   languages, #ui-labels), and updates <html lang>, the URL (?hl=, replaceState) and the saved choice.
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

  // ---- Interface language
  var UI = (function () {
    var LANGS = ["en", "zh-Hans", "zh-Hant"], KEY = "szdict.ui.lang";
    var node = document.getElementById("ui-labels"), labels = {};
    try { if (node) labels = JSON.parse(node.textContent).labels || {}; } catch (e) {}
    var lang = doc.getAttribute("data-ui") || "en", listeners = [];

    function parse(v) {
      v = String(v || "").replace(/_/g, "-").toLowerCase();
      return v === "en" ? "en" : v === "zh-hans" ? "zh-Hans" : v === "zh-hant" ? "zh-Hant" : null;
    }
    function fromBrowser() {
      var list = navigator.languages && navigator.languages.length ? navigator.languages : [navigator.language || "en"];
      for (var i = 0; i < list.length; i++) {
        var l = String(list[i]).toLowerCase();
        if (/^zh\b/.test(l)) return /hant|-tw|-hk|-mo/.test(l) ? "zh-Hant" : "zh-Hans";
        if (/^en\b/.test(l)) return "en";
      }
      return "en";
    }
    function saved() { try { return parse(localStorage.getItem(KEY)); } catch (e) { return null; } }
    function fill(tpl, args) {
      Object.keys(args || {}).forEach(function (k) { tpl = tpl.split("{" + k + "}").join(args[k]); });
      return tpl;
    }
    function json(el, name) { try { return JSON.parse(el.getAttribute(name) || "{}"); } catch (e) { return {}; } }
    function apply(el, i) {
      var row = labels[el.getAttribute("data-t")];
      if (!row) return;
      var tpl = row[i];
      el.innerHTML = fill(tpl.indexOf("<b>") >= 0 ? tpl : esc(tpl), json(el, "data-a"));
      $$("[data-t]", el).forEach(function (x) { apply(x, i); });   // labels inside the arguments
    }
    // Same-site links to pages carry the language, as the server writes them.
    function localize(root, code) {
      $$("a[href^='/']", root || document).forEach(function (a) {
        if (a.hasAttribute("data-hl")) return;
        var href = a.getAttribute("href");
        if (/^\/\//.test(href)) return;
        var u = new URL(href, location.origin);
        if (/\.[^/]*$/.test(u.pathname)) return;
        if (code === "en") u.searchParams.delete("hl"); else u.searchParams.set("hl", code);
        a.setAttribute("href", u.pathname + u.search + u.hash);
      });
    }
    function set(code) {
      var i = LANGS.indexOf(code);
      if (i < 0) return;
      lang = code;
      $$("[data-t]").forEach(function (el) { if (document.contains(el)) apply(el, i); });
      $$("[data-ta]").forEach(function (el) {
        var args = json(el, "data-aa");
        el.getAttribute("data-ta").split("|").forEach(function (pair) {
          var at = pair.indexOf(":"), row = labels[pair.slice(at + 1)];
          if (row) el.setAttribute(pair.slice(0, at), fill(row[i], args));
        });
      });
      if (labels._title) document.title = labels._title[i];
      doc.lang = code;
      doc.setAttribute("data-ui", code);
      localize(document, code);
      $$(".lang-switch [data-hl]").forEach(function (a) {
        if (a.getAttribute("data-hl") === code) a.setAttribute("aria-current", "true"); else a.removeAttribute("aria-current");
      });
      try {
        var u = new URL(location.href);
        if (code === "en") u.searchParams.delete("hl"); else u.searchParams.set("hl", code);
        history.replaceState(history.state, "", u.pathname + u.search + u.hash);
      } catch (e) {}
      listeners.forEach(function (f) { f(code); });
    }
    // The language to show: the URL's, else the saved choice, else the browser's.
    var asked = parse(new URLSearchParams(location.search).get("hl"));
    var wanted = asked || saved() || fromBrowser();
    if (wanted !== lang) set(wanted);
    $$(".lang-switch [data-hl]").forEach(function (a) {
      a.addEventListener("click", function (e) {
        e.preventDefault();
        var code = a.getAttribute("data-hl");
        try { localStorage.setItem(KEY, code); } catch (err) {}
        if (code !== lang) set(code);
      });
    });
    return {
      get lang() { return lang; }, label: function (key) { var row = labels[key]; return row ? row[Math.max(0, LANGS.indexOf(lang))] : null; }, index: function () { return Math.max(0, LANGS.indexOf(lang)); },
      on: function (f) { listeners.push(f); }, localize: function (root) { localize(root, lang); },
    };
  })();

  // Text written by this script, in the three languages ({0}, {1} are arguments).
  var S = {
    strokesOf: ["Stroke order of {0}", "{0}的笔顺", "{0}的筆順"],
    fromHsk1: [", from HSK 1 up", "，从 HSK 1 起", "，從 HSK 1 起"],
    showMore: ["Show {0} more", "再显示 {0} 个", "再顯示 {0} 個"],
    noHsk: ["No HSK word matches “{0}”.", "没有与“{0}”匹配的 HSK 词语。", "沒有與「{0}」相符的 HSK 詞語。"],
    noneMatch: ["No words match.", "没有匹配的词语。", "沒有相符的詞語。"],
    ofWords: ["{0} of {1} words", "{0} / {1} 个词语", "{0} / {1} 個詞語"],
    chip: ["Downloading the dictionary · {0}%", "正在下载词典 · {0}%", "正在下載詞典 · {0}%"],
    toast: ["Dictionary downloaded: the web app opens at once now, also offline.", "词典已下载：网页版现在可立即打开，也可离线使用。", "詞典已下載：網頁版現在可立即開啟，也可離線使用。"],
    inApp: ["Results open in the web app", "结果在网页版中显示", "結果在網頁版中顯示"],
    firstTime: ["{0} MB the first time. After that it opens at once, also offline.", "首次需下载 {0} MB，此后可立即打开，也可离线使用。", "首次需下載 {0} MB，此後可立即開啟，也可離線使用。"],
    downloads: ["The web app downloads {0} MB the first time.", "网页版首次使用需下载 {0} MB。", "網頁版首次使用需下載 {0} MB。"],
    ready: ["The web app is ready on this device", "网页版已可在此设备上使用", "網頁版已可在此裝置上使用"],
    nothingLeft: ["Nothing left to download. Works offline.", "无需再下载，可离线使用。", "無需再下載，可離線使用。"],
    searchFor: ["Search “{0}” in the web app", "在网页版中搜索“{0}”", "在網頁版中搜尋「{0}」"],
    openSearch: ["Open search in the web app", "在网页版中打开搜索", "在網頁版中開啟搜尋"],
  };
  function L(key) {
    var row = S[key], text = row[UI.index()] || row[0];
    for (var i = 1; i < arguments.length; i++) text = text.split("{" + (i - 1) + "}").join(arguments[i]);
    return text;
  }
  function num(n) { return Number(n).toLocaleString("en"); }

  // Material Symbols (outlined, 24 px; Apache License 2.0), as in generate.py.
  var ICONS = {
    open: "M212-241 172-281 623-732H407v-60h317v317h-60v-216L212-241Z",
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
    // An English word without a clip is spoken by the browser's voice (data-tts, GLB-116).
    var clips = b.getAttribute("data-audio").split(" ").filter(Boolean), i = 0, tts = b.getAttribute("data-tts");
    if (window.speechSynthesis) speechSynthesis.cancel();
    function stop() { b.classList.remove("playing"); }
    function speak() {
      if (!tts || !window.speechSynthesis || !window.SpeechSynthesisUtterance) return stop();
      var u = new SpeechSynthesisUtterance(tts);
      u.lang = b.getAttribute("data-tts-lang") || "en-US";
      u.onend = u.onerror = stop;
      speechSynthesis.speak(u);
    }
    function next() {
      if (i >= clips.length) return i === 0 ? speak() : stop();
      var p = player = new Audio(clips[i++]);
      p.onended = function () { if (player === p) next(); };
      p.onerror = function () { if (player === p) { if (tts) speak(); else stop(); } };
      p.play().catch(function () { if (player === p) { if (tts) speak(); else stop(); } });
    }
    b.classList.add("playing");
    next();
  });

  // ---- Examples: the pill button shows the rest.
  // (The button holds both labels; the stylesheet shows the one for the list's state.)
  $$("[data-more]").forEach(function (b) {
    b.addEventListener("click", function () {
      var list = b.previousElementSibling;
      var open = list.classList.toggle("open");
      list.classList.toggle("collapsed", !open);
      b.setAttribute("aria-expanded", String(open));
    });
  });

  // ---- Grammar lessons: Simplified or Traditional in place (GLB-117). The page is in Simplified; its
  // Chinese carries the Traditional text (data-hant). Chosen here, else the app's setting, else the
  // interface language (Traditional in Cantonese).
  (function () {
    var box = $(".g-script"), current = "hans";
    var yue = document.documentElement.getAttribute("data-mode") === "yue";
    var KEY = "szdict.lesson.script" + (yue ? ".yue" : "");   // one choice per mode, as in the app
    if (!box) return;
    function set(script) {
      if (script === current) return;
      current = script;
      $$("[data-hant]").forEach(function (x) {
        if (x._hans == null) x._hans = x.textContent;
        x.textContent = script === "hant" ? x.getAttribute("data-hant") : x._hans;
        x.lang = script === "hant" ? "zh-Hant" : "zh-Hans";
      });
      $$("[data-hant-href]").forEach(function (a) {
        if (a._hans == null) a._hans = a.getAttribute("href");
        a.setAttribute("href", script === "hant" ? a.getAttribute("data-hant-href") : a._hans);
      });
      UI.localize(document);
      $$("[data-script-set]", box).forEach(function (b) {
        b.setAttribute("aria-pressed", String(b.getAttribute("data-script-set") === script));
      });
    }
    var saved = "";
    try { saved = localStorage.getItem(KEY) || localStorage.getItem("szdict.setting.script." + (yue ? "cantonese" : "mandarin")) || ""; } catch (e) {}
    set(/^(hant|trad)/i.test(saved) || (!saved && (yue || UI.lang === "zh-Hant")) ? "hant" : "hans");
    $$("[data-script-set]", box).forEach(function (b) {
      b.addEventListener("click", function () {
        var script = b.getAttribute("data-script-set");
        try { localStorage.setItem(KEY, script); } catch (e) {}
        set(script);
      });
    });
    box.hidden = false;
  })();

  // ---- Word of the Day: the page carries the picks of the days around its build; show the visitor's day.
  (function () {
    var box = $("[data-wotd]"), picks = $("[data-wotd-picks]");
    if (!box || !picks) return;
    try {
      var day = Math.floor((Date.now() - new Date().getTimezoneOffset() * 60000) / 86400000);
      var card = JSON.parse(picks.textContent)[String(day)];
      if (card && box.innerHTML !== card) { box.innerHTML = card; UI.localize(box); }
    } catch (e) {}
  })();

  // ---- Stroke order, from the stroke library's drawings as HZB1 archives (one per code point % 4096).
  var Strokes = (function () {
    var COORDS = [2, 2, 4, 6, 0], LETTERS = "MLQCZ", Y_BASE = 900, SHARDS = 4096, shards = {};

    function shard(index) {
      if (!shards[index]) {
        shards[index] = fetch("/strokes/" + index + ".hzb?of=" + SHARDS).then(function (r) {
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
      shard(cp % SHARDS).then(function (s) {
        var strokes = parse(s, cp);
        if (!strokes || !strokes.length) return;
        var stage = $(".stroke-stage", card);
        var glyph = $(".stroke-glyph", stage);
        glyph.insertAdjacentHTML("afterend", svg(strokes, L("strokesOf", ch)));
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
    // Parts of speech come in English; their labels are in the page (hskpos.*), marked for the language switch.
    function posLabels(text) {
      return text.split(", ").map(function (p) {
        var label = UI.label("hskpos." + p);
        return label ? '<span data-t="hskpos.' + esc(p) + '">' + esc(label) + "</span>" : esc(p);
      }).join(", ");
    }
    function row(w) {
      return '<li data-pos="' + esc(w[7]) + '"><a href="' + esc(w[5]) + '"><span class="hl-head"><span lang="zh-Hans">' +
        tonedHead(w[0], w[9] || "") + '</span></span><span class="hl-reading">' + tonedReading(w[1], w[9] || "") + '</span><span class="hl-pos">' +
        w[4].map(function (l, i) {
          return '<span class="hsk-pill hsk' + l + '">' + LABEL[l] + (i === 0 && w[8] ? " · " + posLabels(w[8]) : "") + "</span>";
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
        UI.localize(list);
        count.textContent = found.length === 0 ? (q ? L("noHsk", q) : L("noneMatch")) :
          L("ofWords", num(shown.length), num(found.length)) +
          (q || pos || sort !== "level" ? "" : L("fromHsk1"));
        more.hidden = found.length <= shown.length;
        more.textContent = L("showMore", Math.min(step, found.length - shown.length));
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
    UI.on(function () { if (words) render(); });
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
      count.textContent = shown === 0 ? L("noneMatch") : L("ofWords", num(shown), num(rows.length));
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

  // ---- The web app's dictionary: what is stored, and storing it ahead of the app (GLB-113).
  var Store = (function () {
    var DATASET = MODE === "yue" ? "data/cantonese.db" : "data/mandarin.db";
    var APP_BYTES = 7.6e6; // the app itself (code and fonts), kept by the service worker
    var stored = false, transfer = 0, share = 0, worker = null;
    var phase = "checking", listeners = [];
    var canStore = !!(window.Worker && navigator.storage && navigator.storage.getDirectory);
    function emit() { listeners.forEach(function (f) { f(); }); }

    // The installed files, from the store worker's pointer file (written only after verification).
    var checked = (canStore ? navigator.storage.getDirectory().then(function (root) {
      return root.getFileHandle("szdict-datasets.json");
    }).then(function (h) { return h.getFile(); }).then(function (f) { return f.text(); }).then(function (t) {
      stored = !!(JSON.parse(t) || {})[DATASET];
    }).catch(function () {}) : Promise.resolve()).then(function () {
      phase = stored ? "ready" : "idle";
      // The size of the transfer: the server sends the dictionary compressed.
      return stored ? null : fetch("/" + DATASET, { method: "HEAD" }).then(function (r) {
        transfer = r.ok && Number(r.headers.get("Content-Length")) || 0;
      }).catch(function () {});
    }).then(emit);

    /** Stores the dictionary, and the app itself through the service worker, so the app opens at once. */
    function start() {
      if (!canStore || phase !== "idle") return;
      if (navigator.serviceWorker && !navigator.serviceWorker.controller) {
        navigator.serviceWorker.register("/sw.js").catch(function () {});
      }
      phase = "downloading";
      worker = new Worker("/sqlite-worker.js", { type: "module" });
      worker.onmessage = function (event) {
        var m = event.data && event.data.id === -1 ? event.data.data : null;
        if (!m || m.file !== DATASET) return;
        if (m.evt === "download" && !m.background) share = m.total ? Math.min(1, m.loaded / m.total) : 0;
        else if (m.evt === "installed") {
          stored = !m.error && !!m.persistent;
          phase = stored ? "ready" : "failed";
        }
        emit();
      };
      // The store's files can be open in one worker only: let the app's worker have them at once.
      addEventListener("pagehide", function () { if (worker) { worker.terminate(); worker = null; } });
      worker.postMessage({ install: [DATASET] });
      emit();
    }

    return {
      ready: checked, start: start, on: function (f) { listeners.push(f); },
      get phase() { return phase; }, get stored() { return stored; }, get canStore() { return canStore; },
      get percent() { return Math.round(share * 100); },
      /** What opening the app still downloads, in MB; 0 when that is not known. */
      get megabytes() {
        var app = navigator.serviceWorker && navigator.serviceWorker.controller ? 0 : APP_BYTES;
        return transfer ? Math.max(1, Math.round((transfer + app) / 1e6)) : 0;
      },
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

  // Small progress chip while the dictionary downloads on its own, so the page can be read meanwhile.
  var chipEl = null;
  function chip() {
    var busy = Store.phase === "downloading";
    if (!busy) { if (chipEl) { chipEl.remove(); chipEl = null; } return; }
    if (!chipEl) {
      chipEl = el("div", "dl-chip");
      chipEl.setAttribute("role", "status");
      document.body.appendChild(chipEl);
    }
    var pct = Store.percent;
    chipEl.innerHTML = '<span class="ring" style="--p:' + pct + '"></span>' + esc(L("chip", pct));
  }
  Store.on(chip);
  UI.on(chip);

  var toastShown = false;
  Store.on(function () {
    if (Store.phase === "ready" && Store.canStore && wasDownloading && !toastShown) {
      toastShown = true;
      var t = el("div", "toast", esc(L("toast")));
      t.setAttribute("role", "status");
      document.body.appendChild(t);
      setTimeout(function () { t.remove(); }, 5000);
    }
  });
  var wasDownloading = false;
  Store.on(function () { if (Store.phase === "downloading") wasDownloading = true; });

  // The first download beside the buttons that open the app; nothing once it is stored.
  function appSize() {
    var mb = Store.megabytes;
    $$("[data-app-size]").forEach(function (p) {
      p.hidden = Store.stored || !mb;
      p.textContent = p.hidden ? "" : L("downloads", mb);
    });
  }
  Store.on(appSize);
  UI.on(appSize);

  // Search runs in the web app: a panel under the field says so, and its button opens the app with what is
  // typed. The page never opens the app by itself (GLB-113).
  $$("form[data-search]").forEach(function (form) {
    var panel = $("[data-search-panel]", form), input = $("input", form), shown = false;
    function url() {
      var query = new URLSearchParams(), q = input.value.trim();
      if (q) query.set("q", q);
      query.set("app", "1");
      return "/" + MODE + "/search?" + query;
    }
    panel.innerHTML = '<div class="sp-text"><b></b><span></span></div><a class="btn btn-primary"><span></span> ' + icon("open", 18) + "</a>";
    function render() {
      if (!shown) return;
      var q = input.value.trim(), mb = Store.megabytes, link = $("a", panel);
      $(".sp-text b", panel).textContent = L(Store.stored ? "ready" : "inApp");
      $(".sp-text span", panel).textContent = Store.stored ? L("nothingLeft") : mb ? L("firstTime", mb) : "";
      $("span", link).textContent = q ? L("searchFor", q) : L("openSearch");
      link.href = url();
      panel.hidden = false;
    }
    function show() { shown = true; render(); }
    UI.on(render);
    Store.on(render);
    input.addEventListener("focus", show);
    input.addEventListener("input", show);
    form.addEventListener("submit", function (e) { e.preventDefault(); location.assign(url()); });
    // /zh/search?q= serves this page: the query waits in the field, with the panel open.
    var asked = /\/search\/?$/.test(location.pathname) && new URLSearchParams(location.search).get("q");
    if (asked && form === $("form.search")) { input.value = asked; show(); }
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

  // "Open web app": opens the app here when this page has an app route (GLB-110), else where the link says.
  var HAS_APP_ROUTE = /^\/(|zh|yue|(zh|yue)\/search|zh\/hsk(\/[1-7])?|reading|ocr|privacy|(zh|yue)-(hans|hant)\/word\/[^/]+(\/[^/]+)?|en\/word\/[^/]+|(zh|yue)\/grammar\/[^/]+)\/?$/;
  $$("a[data-open-app]").forEach(function (a) {
    if (HAS_APP_ROUTE.test(location.pathname)) a.href = location.pathname + "?app=1";
  });

  // Store the app ahead when the connection allows it, once the page has settled.
  Store.ready.then(function () {
    // The dictionary is stored but no service worker controls the site (cleared, or a failed update):
    // install it again, so the app opens at once.
    if (Store.stored && navigator.serviceWorker && !navigator.serviceWorker.controller) {
      navigator.serviceWorker.register("/sw.js").catch(function () {});
    }
    if (auto && Store.phase === "idle" && Store.canStore) {
      (window.requestIdleCallback || function (f) { setTimeout(f, 1500); })(function () { setTimeout(Store.start, 800); });
    }
  });
})();
