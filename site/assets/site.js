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
      get lang() { return lang; }, index: function () { return Math.max(0, LANGS.indexOf(lang)); },
      on: function (f) { listeners.push(f); }, localize: function (root) { localize(root, lang); },
    };
  })();

  // Text written by this script, in the three languages ({0}, {1} are arguments).
  var S = {
    strokesOf: ["Stroke order of {0}", "{0}的笔顺", "{0}的筆順"],
    oneWord: ["1 word", "1 个词语", "1 個詞語"],
    words: ["{0} words", "{0} 个词语", "{0} 個詞語"],
    firstShown: [", the first {0} shown", "，显示前 {0} 个", "，顯示前 {0} 個"],
    noHsk: ["No HSK word matches “{0}”.", "没有与“{0}”匹配的 HSK 词语。", "沒有與「{0}」相符的 HSK 詞語。"],
    noneMatch: ["No words match.", "没有匹配的词语。", "沒有相符的詞語。"],
    ofWords: ["{0} of {1} words", "{0} / {1} 个词语", "{0} / {1} 個詞語"],
    dictZh: ["Mandarin dictionary", "普通话词典", "普通話詞典"],
    dictYue: ["Cantonese dictionary", "粤语词典", "粵語詞典"],
    segmentation: ["Word segmentation", "分词模型", "分詞模型"],
    theApp: ["The app", "应用", "應用程式"],
    recognition: ["Text recognition", "文字识别", "文字辨識"],
    total: ["Total", "合计", "合計"],
    chip: ["Downloading the dictionary · {0}%", "正在下载词典 · {0}%", "正在下載詞典 · {0}%"],
    toast: ["Dictionary downloaded: search, Reading and OCR work offline now.", "词典已下载：搜索、阅读和 OCR 现在可离线使用。",
      "詞典已下載：搜尋、閱讀和 OCR 現在可離線使用。"],
    mbOf: ["{0} of {1} MB", "{0} / {1} MB", "{0} / {1} MB"],
    downloading: ["Downloading", "正在下载", "正在下載"],
    downloadingDict: ["Downloading the dictionary", "正在下载词典", "正在下載詞典"],
    search: ["Search", "搜索", "搜尋"], reading: ["Reading", "阅读", "閱讀"], ocr: ["OCR", "OCR", "OCR"],
    searchText: ["Download it once and search, Reading and OCR work offline from then on. Your search runs as soon as it’s ready.",
      "只需下载一次，搜索、阅读和 OCR 此后均可离线使用。下载完成后立即为你搜索。",
      "只需下載一次，搜尋、閱讀和 OCR 此後均可離線使用。下載完成後立即為你搜尋。"],
    readingText: ["Download it once and Reading, search and OCR work offline from then on. Nothing you paste is uploaded.",
      "只需下载一次，阅读、搜索和 OCR 此后均可离线使用。你粘贴的内容不会上传。",
      "只需下載一次，閱讀、搜尋和 OCR 此後均可離線使用。你貼上的內容不會上傳。"],
    ocrText: ["Text is read right here on your device, then every word is looked up in the dictionary. Images are never uploaded.",
      "文字在你的设备上识别，然后逐词在词典中查询。图片绝不会上传。",
      "文字在你的裝置上辨識，然後逐詞在詞典中查詢。圖片絕不會上傳。"],
    mobile: ["You seem to be on mobile data.", "你似乎正在使用移动数据。", "你似乎正在使用行動數據。"],
    notNow: ["Not now", "暂不", "暫不"],
    keepBrowsing: ["Keep browsing", "继续浏览", "繼續瀏覽"],
    tryAgain: ["Try again", "重试", "重試"],
    close: ["Close", "关闭", "關閉"],
    opensWhenReady: ["{0} opens when the dictionary is ready", "词典就绪后将打开{0}", "詞典就緒後將開啟{0}"],
    stopped: ["The download stopped", "下载已中断", "下載已中斷"],
    needs: ["{0} needs the offline dictionary", "{0}需要离线词典", "{0}需要離線詞典"],
    downloadMb: ["Download {0} MB", "下载 {0} MB", "下載 {0} MB"],
    once: ["This happens once. {0} opens by itself when it’s done.", "只需一次。完成后会自动打开{0}。", "只需一次。完成後會自動開啟{0}。"],
    checkConnection: ["Check the connection and try again. What was already downloaded is kept.",
      "请检查网络连接后重试。已下载的部分会保留。", "請檢查網路連線後重試。已下載的部分會保留。"],
    resultsSoon: ["Results for “{0}” open as soon as it’s ready.", "就绪后立即显示“{0}”的结果。", "就緒後立即顯示「{0}」的結果。"],
    searchSoon: ["Search opens as soon as it’s ready.", "就绪后立即打开搜索。", "就緒後立即開啟搜尋。"],
    keepReading: [" You can keep reading meanwhile.", "你可以先继续阅读。", "你可以先繼續閱讀。"],
    stoppedLong: ["The download stopped. Check the connection and try again; what was downloaded is kept.",
      "下载已中断。请检查网络连接后重试；已下载的部分会保留。", "下載已中斷。請檢查網路連線後重試；已下載的部分會保留。"],
    searchNeeds: ["Search needs the offline dictionary", "搜索需要离线词典", "搜尋需要離線詞典"],
    getApp: ["Get the app instead", "改为获取应用", "改為取得應用程式"],
  };
  function L(key) {
    var row = S[key], text = row[UI.index()] || row[0];
    for (var i = 1; i < arguments.length; i++) text = text.split("{" + (i - 1) + "}").join(arguments[i]);
    return text;
  }
  function num(n) { return Number(n).toLocaleString("en"); }

  var ICONS = {
    download: '<path d="M12 4v11M7 10l5 5 5-5M5 20h14"/>',
    search: '<circle cx="11" cy="11" r="6.5"/><path d="M16 16l4 4"/>',
    reading: '<path d="M4 5.5C6.5 4.5 9.5 4.5 12 6c2.5-1.5 5.5-1.5 8-.5V19c-2.5-1-5.5-1-8 .5-2.5-1.5-5.5-1.5-8-.5z"/><path d="M12 6v13.5"/>',
    ocr: '<path d="M4 8V5.5A1.5 1.5 0 0 1 5.5 4H8M16 4h2.5A1.5 1.5 0 0 1 20 5.5V8M20 16v2.5a1.5 1.5 0 0 1-1.5 1.5H16M8 20H5.5A1.5 1.5 0 0 1 4 18.5V16"/><path d="M8 10h8M8 14h5"/>',
    signal: '<path d="M5 19v-3M10 19v-7M15 19V9M20 19V5"/>',
    close: '<path d="M6 6l12 12M18 6L6 18"/>',
    check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
    play: '<path d="M8 5.5v13l11-6.5z" fill="currentColor" stroke="none"/>',
  };
  function icon(name, size) {
    size = size || 22;
    return '<svg class="icon" width="' + size + '" height="' + size + '" viewBox="0 0 24 24" fill="none" stroke="currentColor" ' +
      'stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + (ICONS[name] || "") + "</svg>";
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
  (function () {
    var input = $('[data-hsk-search="all"]'), box = $("[data-hsk-results]");
    if (!input || !box) return;
    var words = null, loading = null;
    function load() {
      if (!loading) {
        loading = fetch("/zh/hsk/words.json").then(function (r) { return r.json(); }).then(function (list) {
          words = list.map(function (w) {
            return { w: w, han: w[0] + " " + w[6], py: fold(w[2]).replace(/\s+/g, ""), en: w[3].toLowerCase() };
          });
        });
      }
      return loading;
    }
    var LABEL = { 1: "HSK 1", 2: "HSK 2", 3: "HSK 3", 4: "HSK 4", 5: "HSK 5", 6: "HSK 6", 7: "HSK 7–9" };
    function run() {
      var q = input.value.trim();
      if (!q) { box.hidden = true; box.innerHTML = ""; return; }
      load().then(function () {
        if (input.value.trim() !== q) return;
        var han = /[㐀-鿿豈-﫿]/.test(q), fq = fold(q).replace(/\s+/g, ""), lq = q.toLowerCase();
        var ranked = [];
        words.forEach(function (x) {
          var score = -1;
          if (han) {
            if (x.w[0] === q || x.w[6] === q) score = 0;
            else if (x.han.indexOf(q) >= 0) score = 2;
          } else {
            if (x.py === fq) score = 0;
            else if (x.py.indexOf(fq) === 0) score = 1;
            else if (new RegExp("(^|[^a-z])" + lq.replace(/[.*+?^${}()|[\]\\]/g, "\\$&") + "($|[^a-z])").test(x.en)) score = 2;
            else if (x.en.indexOf(lq) >= 0) score = 3;
          }
          if (score >= 0) ranked.push([score, x.w[4], x.w]);
        });
        ranked.sort(function (a, b) { return a[0] - b[0] || a[1] - b[1]; });
        var shown = ranked.slice(0, 40);
        box.innerHTML = shown.length ? '<p class="note">' + (ranked.length === 1 ? L("oneWord") : L("words", num(ranked.length))) +
          (ranked.length > shown.length ? L("firstShown", shown.length) : "") + "</p><ol class=\"hsk-results-list\">" +
          shown.map(function (r) {
            var w = r[2];
            return '<li><a href="' + esc(w[5]) + '"><span class="hl-head" lang="zh-Hans">' + esc(w[0]) + '</span>' +
              '<span class="hl-reading">' + esc(w[1]) + '</span><span class="hl-gloss">' + esc(w[3]) + "</span>" +
              '<span class="hsk-pill hsk' + w[4] + '">' + LABEL[w[4]] + "</span></a></li>";
          }).join("") + "</ol>"
          : '<p class="note">' + esc(L("noHsk", q)) + "</p>";
        UI.localize(box);
        box.hidden = false;
      });
    }
    var timer = null;
    input.addEventListener("focus", load);
    input.addEventListener("input", function () { clearTimeout(timer); timer = setTimeout(run, 120); });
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
        var label = f === DATASET[MODE] ? L(MODE === "yue" ? "dictYue" : "dictZh") : L("segmentation");
        rows.push([label, (sizes && sizes[f]) || 0]);
      });
      if (rows.length && navigator.serviceWorker && !navigator.serviceWorker.controller) rows.push([L("theApp"), APP_MB * 1e6]);
      if (feature === "ocr" && ocrPhase !== "done") rows.push([L("recognition"), ocrBytes]);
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
    chipEl.innerHTML = '<span class="ring" style="--p:' + pct + '"></span>' + esc(L("chip", pct));
  }
  Store.on(chip);
  UI.on(chip);

  var toastShown = false;
  Store.on(function () {
    if (Store.phase === "ready" && Store.canStore && wasDownloading && !toastShown && !pending) {
      toastShown = true;
      var t = el("div", "toast", esc(L("toast")));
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
      '<div class="progress-row"><span>' + L("mbOf", Store.mb(pr.loaded), Store.mb(pr.total)) + "</span></div>";
  }

  var FEATURES = {
    search: { name: "search", icon: "search", url: function (q) { return appUrl("/" + MODE + "/search", q ? { q: q } : null); },
      text: "searchText" },
    reading: { name: "reading", icon: "reading", url: function () { return appUrl("/reading"); }, text: "readingText" },
    ocr: { name: "ocr", icon: "ocr", url: function () { return appUrl("/ocr"); }, text: "ocrText" },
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
      '<button class="icon-btn" type="button" data-close data-s-label="close">' + icon("close") + "</button></div>" +
      '<h2 id="need-title" data-title></h2>' +
      '<div data-state="idle"><p data-text></p><div class="size-table" data-sizes></div>' +
      '<p class="net-note" data-net>' + icon("signal", 18) + '<span data-s="mobile"></span></p>' +
      '<button class="btn btn-primary btn-block" type="button" data-download></button>' +
      '<button class="btn btn-text btn-block" type="button" data-close data-s="notNow"></button></div>' +
      '<div data-state="downloading"><p data-wait></p><div data-progress></div>' +
      '<button class="btn btn-outline btn-block" type="button" data-close data-s="keepBrowsing"></button></div>' +
      '<div data-state="failed"><p data-error></p><button class="btn btn-primary btn-block" type="button" data-retry data-s="tryAgain"></button></div>' +
      "</div>";
    document.body.appendChild(sheet);
    $$("[data-close]", sheet).forEach(function (b) { b.addEventListener("click", closeSheet); });
    $("[data-download]", sheet).addEventListener("click", function () { handOver({ feature: sheetFeature, url: FEATURES[sheetFeature].url() }); });
    $("[data-retry]", sheet).addEventListener("click", function () { handOver({ feature: sheetFeature, url: FEATURES[sheetFeature].url() }); });
    document.addEventListener("keydown", function (e) { if (e.key === "Escape" && !sheet.hidden) closeSheet(); });
    Store.on(renderSheet);
    UI.on(renderSheet);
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
    $("[data-net]", sheet).hidden = auto;
    sheet.hidden = false;
    renderSheet();
    var focus = $("[data-state]:not([hidden]) button", sheet);
    if (focus) focus.focus();
  }
  function renderSheet() {
    if (!sheet || sheet.hidden || !sheetFeature) return;
    var f = FEATURES[sheetFeature], downloading = !!pending && pending.feature === sheetFeature, name = L(f.name);
    var state = Store.failed && !downloading ? "failed" : downloading ? "downloading" : "idle";
    $$("[data-s]", sheet).forEach(function (x) { x.textContent = L(x.getAttribute("data-s")); });
    $$("[data-s-label]", sheet).forEach(function (x) { x.setAttribute("aria-label", L(x.getAttribute("data-s-label"))); });
    $("[data-text]", sheet).textContent = L(f.text);
    $("[data-title]", sheet).textContent = state === "downloading" ? L("opensWhenReady", name)
      : state === "failed" ? L("stopped") : L("needs", name);
    $$("[data-state]", sheet).forEach(function (x) { x.hidden = x.getAttribute("data-state") !== state; });
    if (state === "idle") {
      var n = Store.need(sheetFeature);
      $("[data-sizes]", sheet).innerHTML = n.rows.map(function (r) {
        return "<div><span>" + esc(r[0]) + "</span><span>" + r[1] + " MB</span></div>";
      }).join("") + (n.rows.length > 1 ? '<div class="total"><span>' + esc(L("total")) + "</span><span>" + n.total + " MB</span></div>" : "");
      $("[data-download]", sheet).textContent = L("downloadMb", n.total);
    } else if (state === "downloading") {
      $("[data-wait]", sheet).textContent = L("once", name);
      $("[data-progress]", sheet).innerHTML = progressHtml(sheetFeature, L("downloading"));
    } else {
      $("[data-error]", sheet).textContent = L("checkConnection");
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
        panel.innerHTML = progressHtml("search", L("downloadingDict")) +
          "<p class=\"sp-note\">" + esc((typed ? L("resultsSoon", typed) : L("searchSoon")) + L("keepReading")) + "</p>";
      } else if (Store.failed) {
        panel.innerHTML = "<p>" + esc(L("stoppedLong")) + "</p>" +
          '<button class="btn btn-primary btn-block" type="button" data-dl>' + esc(L("tryAgain")) + "</button>";
      } else {
        var n = Store.need("search");
        panel.innerHTML =
          '<div class="sp-head"><span class="need-icon">' + icon("download", 24) + "</span><div>" +
          "<h3>" + esc(L("searchNeeds")) + "</h3><p>" + esc(L("searchText")) + "</p></div></div>" +
          '<div class="size-table">' + n.rows.map(function (r) { return "<div><span>" + esc(r[0]) + "</span><span>" + r[1] + " MB</span></div>"; }).join("") + "</div>" +
          (auto ? "" : '<p class="net-note">' + icon("signal", 18) + "<span>" + esc(L("mobile")) + "</span></p>") +
          '<button class="btn btn-primary btn-block" type="button" data-dl>' + esc(L("downloadMb", n.total)) + "</button>" +
          '<a class="btn btn-text btn-block" href="#get-app" data-get-app>' + esc(L("getApp")) + "</a>";
      }
      panel.hidden = false;
    }
    function go() {
      var q = input.value.trim();
      return handOver({ feature: "search", url: FEATURES.search.url(q) });
    }
    UI.on(render);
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
    panel.addEventListener("click", function (e) {
      if (e.target.closest("[data-dl]")) { go(); render(); input.focus(); }
      if (e.target.closest("[data-get-app]")) {
        e.preventDefault();
        var card = $(".app-card");
        if (card) card.scrollIntoView({ behavior: reduceMotion ? "auto" : "smooth", block: "center" });
      }
    });
  });

  // Start on its own when allowed, once the page has settled.
  Promise.all([Store.ready, Store.manifests]).then(function () {
    chip();
    if (auto && Store.phase === "idle" && Store.canStore) {
      (window.requestIdleCallback || function (f) { setTimeout(f, 1500); })(function () { setTimeout(function () { Store.start("search"); }, 800); });
    }
  });
})();
