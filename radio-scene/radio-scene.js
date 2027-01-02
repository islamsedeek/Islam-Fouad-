/* مشهد الإذاعة: الراديو على الرف، ولمبتين الجاز، وساعة الحائط.
 * var scene = RadioScene(element, options)  — شوف README.md
 * مفيهوش أي مكتبات. بيشتغل على متصفحات 2017 وأحدث (webOS 4 / Android WebView).
 * كل المقاسات بوحدات الرسم: 1280 بعرض الراديو واللمبتين، والصفر في نص الحافة اللي تحت. */
(function (root) {
"use strict";
var W = 1800, H = 1320, HALF = W / 2;           // the whole wall
var DIAL = [-482, 256, 964, 245], SPEAKER = [-310, 162, 620, 80], KEYS = [-310, 92, 620, 60];
var KNOBS = [[-415.3, 151.8], [415.3, 151.8]], LAMPS = [[-580, 158], [580, 158]], LAMP = 385;
var FACE = [0, 1004, 136], WINDOW = [-139, 614, 278, 174], CLOCK = [-192, 552, 384, 664];
var STRENGTH = [0, .14, .29, .48, .72, 1], SHADE = [.42, .38, .32, .23, .11, 0], BARS = 48;
var INK = "#2c180d", RED = "#a81f06", TAU = Math.PI * 2;

function el(parent, tag, css) { var e = document.createElement(tag || "div"); if (css) e.style.cssText = css; parent.appendChild(e); return e; }
function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }
function load(src) { return new Promise(function (ok, no) { var i = new Image(); i.onload = function () { ok(i); }; i.onerror = function () { no(new Error("image: " + src)); }; i.src = src; }); }
function rr(c, x, y, w, h, r) { r = Math.min(r, w / 2, h / 2); c.beginPath(); c.moveTo(x + r, y); c.arcTo(x + w, y, x + w, y + h, r); c.arcTo(x + w, y + h, x, y + h, r); c.arcTo(x, y + h, x, y, r); c.arcTo(x, y, x + w, y, r); c.closePath(); }

/* One flame: a slow breath, a faint tremble, and now and then a dip. 0.6 to 1. */
function flame(s) {
  var breath = .065 * Math.sin(1.3 * s) + .055 * Math.sin(2.9 * s + 1), tremble = .056 * Math.sin(8.3 * s + 2) + .028 * Math.sin(13.1 * s + .5);
  return clamp(.82 + breath + tremble - Math.max(0, Math.sin(.53 * s) * Math.sin(.91 * s + 2) - .55) * .28, .6, 1);
}

function RadioScene(host, options) {
  var o = options || {}, font = o.font || "Cairo", dir = o.images || "radio/", save = o.storageKey || "radio-scene-light";
  var stations = o.stations || [], at = o.index || 0, state = "off", message = "", level = +read(save, 3), up = false, shown = true, dead = false;
  var bars = new Float32Array(BARS), fed = null, fedAt = 0, needle = -1, target = -1, pick = -1, pickTimer = 0;
  var k = 1, ratio = 1, stageW = 0, stageH = 0, marks = [], flames = [], timer = 0, frame = 0, began = Date.now(), minuteShown = -1;

  if (getComputedStyle(host).position === "static") host.style.position = "relative";
  var box = el(host, "div", "position:absolute;left:0;top:0;right:0;bottom:0;overflow:hidden;background:#2a1c10;direction:ltr;user-select:none;-webkit-user-select:none");
  var world = el(box, "div", "position:absolute;transform-origin:0 0;will-change:transform");

  /* Places a box given in scene units, and keeps it in the list that [layout] goes through. */
  var placed = [];
  function put(tag, r, css, parent) { var e = el(parent || world, tag, "position:absolute;" + (css || "")); placed.push([e, r]); return e; }
  function canvas(r, css) { var c = put("canvas", r, "pointer-events:none;" + (css || "")); c.r = r; return c; }

  var wall = canvas([-HALF, 0, W, H]), front = canvas([-740, 0, 1480, 670]), clockPic = canvas([-230, 540, 460, 700]);
  var swing = put("div", WINDOW, "overflow:hidden");
  var bob = el(swing, "img", "position:absolute;will-change:transform;animation:rs-swing .6s ease-in-out infinite alternate"); bob.src = dir + "pendulum.webp";
  var glass = canvas(WINDOW), face = canvas([-142, 862, 284, 284]);
  /* What the flames take away when they sink: two soft masks whose opacity moves. The browser's own compositor does the work. */
  var masks = ["left", "right"].map(function (n) { var i = put("img", [-HALF, 0, W, H], "pointer-events:none;opacity:0;will-change:opacity"); i.src = dir + "mask_" + n + ".webp"; return i; });
  var lights = LAMPS.map(function (p) { return canvas([p[0] - 60, p[1] + LAMP * .27, 120, LAMP * .32]); });
  var dial = canvas(DIAL), speaker = canvas(SPEAKER), keys = canvas(KEYS), turns = KNOBS.map(function (p) { return canvas([p[0] - 76, p[1] - 76, 152, 152]); });

  /* Touch and mouse: everything the remote does can also be pressed. */
  function press(r, fn) { var d = put("div", r, "cursor:pointer"); d.onclick = function (e) { e.stopPropagation(); fn(e, d); }; return d; }
  press(CLOCK, function () { look(!up); });
  press([LAMPS[0][0] - 62, LAMPS[0][1], 124, LAMP], function () { light(1); });
  press([LAMPS[1][0] - 62, LAMPS[1][1], 124, LAMP], function () { light(-1); });
  press(DIAL, function (e, d) { var b = d.getBoundingClientRect(), x = (e.clientX - b.left) / b.width; choose(nearest(x), true); });
  press(KEYS, function () { toggle(); });
  press([KNOBS[0][0] - 76, KNOBS[0][1] - 76, 152, 152], function () { step(-1); });
  press([KNOBS[1][0] - 76, KNOBS[1][1] - 76, 152, 152], function () { step(1); });

  if (!document.getElementById("rs-style")) { var st = document.createElement("style"); st.id = "rs-style"; st.textContent = "@keyframes rs-swing{from{transform:rotate(8.5deg)}to{transform:rotate(-8.5deg)}}"; document.head.appendChild(st); }

  function read(key, other) { try { var v = localStorage.getItem(key); return v === null ? other : v; } catch (e) { return other; } }
  function on() { return state === "playing" || state === "connecting"; }

  /* ---- sizes ---- */
  function layout() {
    stageW = box.clientWidth; stageH = box.clientHeight; if (!stageW || !stageH) return;
    k = Math.min(stageW / 1280, stageH / 665); ratio = Math.min(root.devicePixelRatio || 1, o.maxPixelRatio || 2);
    world.style.width = W * k + "px"; world.style.height = H * k + "px";
    placed.forEach(function (p) { var s = p[0].style, r = p[1];
      s.left = (r[0] + HALF) * k + "px"; s.top = (H - r[1] - r[3]) * k + "px"; s.width = r[2] * k + "px"; s.height = r[3] * k + "px"; });
    [glass, face, dial, speaker, keys].concat(turns, lights).forEach(function (c) { c.width = Math.round(c.r[2] * k * ratio); c.height = Math.round(c.r[3] * k * ratio); });
    bob.style.width = 96 * k + "px"; bob.style.height = 390 * k + "px"; bob.style.left = (139 - 48) * k + "px"; bob.style.top = (788 - 1010) * k + "px"; bob.style.transformOrigin = 48 * k + "px " + 6 * k + "px";
    // Beyond the pictures, on tall screens, the wall and the front of the shelf go on in plain colours.
    var tall = spare() > 0; box.style.background = tall ? "linear-gradient(#33261a 0%,#4a351f 55%,#3b2110 " + (100 - spare() / stageH * 100 - .2) + "%,#1d1008 100%)" : "#2a1c10";
    wall.style.webkitMaskImage = wall.style.maskImage = tall ? "linear-gradient(transparent 0%,#000 18%)" : "none";
    measure(); camera(false); drawAll(); room();
  }
  function pen(c) { var x = c.getContext("2d"), s = k * ratio; x.setTransform(1, 0, 0, 1, 0, 0); x.clearRect(0, 0, c.width, c.height); x.setTransform(s, 0, 0, s, 0, 0); x.direction = "rtl"; return x; }

  /* ---- the camera ---- */
  function spare() { return Math.max(0, stageH - 800 * k) * .42; } // on an upright phone the radio stands in the middle
  function camera(slowly) {
    var z = up ? stageH / (740 * k) : 1, x = stageW / 2 - z * HALF * k, y = up ? stageH / 2 - z * (H - 884) * k : stageH - H * k - spare();
    world.style.transition = slowly ? "transform 1.1s cubic-bezier(.45,.05,.3,1)" : "none";
    world.style.transform = "translate(" + x + "px," + y + "px) scale(" + z + ")";
  }
  function look(yes) { if (yes === up) return; up = yes; camera(true); if (o.onClock) o.onClock(up); }

  /* ---- the room: painted once for each step of the lamps, in full sharpness ---- */
  var painting = 0;
  function room() {
    var mine = ++painting, lit = level > 0;
    [["wall", wall], ["front", front], ["clock", clockPic]].reduce(function (wait, p) {
      return wait.then(function () {
        var names = lit ? ["low", "left", "right"] : ["dark"];
        return Promise.all(names.map(function (n) { return load(dir + p[0] + "_" + n + ".webp"); }));
      }).then(function (im) {
        if (mine !== painting || dead) return;
        var c = p[1], x = c.getContext("2d"), full = c === wall ? .8 : Math.min(k * ratio, 1.5); // no larger than the pictures
        c.width = Math.round(c.r[2] * full); c.height = Math.round(c.r[3] * full);
        x.globalCompositeOperation = "source-over"; x.drawImage(im[0], 0, 0, c.width, c.height);
        if (!lit) return;
        x.globalCompositeOperation = "lighter"; x.globalAlpha = STRENGTH[level] * .95;
        x.drawImage(im[1], 0, 0, c.width, c.height); x.drawImage(im[2], 0, 0, c.width, c.height); x.globalAlpha = 1;
      });
    }, Promise.resolve()).catch(function (e) { if (root.console) console.error(e); });
    var b = "brightness(" + (1 - SHADE[level] * 1.25) + ")";
    bob.style.filter = glass.style.filter = b;
    if (!lit) masks.forEach(function (m) { m.style.opacity = 0; });
    lights.forEach(function (c) { c.style.display = lit ? "" : "none"; });
  }
  function light(by) { level = clamp(level + by, 0, 5); try { localStorage.setItem(save, level); } catch (e) { } room(); drawAll(); if (o.onLight) o.onLight(level); }

  function drawFlame(i, t) {
    var c = lights[i], f = flame(t) * (.45 + .55 * level / 5), x = pen(c), u = LAMP / 100, cx = 60, foot = LAMP * .32 - 4.5 * u;
    var sway = (Math.sin(2.7 * t) + .6 * Math.sin(6.1 * t + 1)) * 1.2 * u, high = u * (8 + 10 * f), half = u * (4 + .8 * f), wide = u * (12 + 5 * f);
    var g = x.createRadialGradient(cx, foot - 7 * u, 0, cx, foot - 7 * u, wide); g.addColorStop(0, "rgba(255,138,56,.56)"); g.addColorStop(.45, "rgba(255,106,28,.25)"); g.addColorStop(1, "rgba(255,90,16,0)");
    x.fillStyle = g; x.fillRect(0, 0, 120, LAMP * .32);
    x.beginPath(); x.moveTo(cx - half, foot); x.bezierCurveTo(cx - half * 1.25, foot - high * .45, cx - half * .35 + sway * .5, foot - high * .6, cx + sway, foot - high);
    x.bezierCurveTo(cx + half * .35 + sway * .5, foot - high * .6, cx + half * 1.25, foot - high * .45, cx + half, foot); x.quadraticCurveTo(cx, foot + u * 1.2, cx - half, foot);
    g = x.createLinearGradient(0, foot - high, 0, foot + u); g.addColorStop(0, "rgba(255,154,48,.63)"); g.addColorStop(.3, "#ffdf90"); g.addColorStop(.65, "#fffbee"); g.addColorStop(.88, "#ffe9a8"); g.addColorStop(1, "rgba(240,138,48,.8)");
    x.fillStyle = g; x.fill();
  }

  /* ---- the dial ---- */
  function label(i) { return stations[i] ? stations[i].short || stations[i].name : ""; }
  function measure() {
    var x = dial.getContext("2d"), size = 20, sum, widths; x.setTransform(1, 0, 0, 1, 0, 0);
    do { x.font = "800 " + size + "px " + font + ",sans-serif"; widths = stations.map(function (s, i) { return x.measureText(label(i)).width + 12; }); sum = widths.reduce(function (a, b) { return a + b; }, 0); } while (sum > DIAL[2] - 8 && --size > 11);
    dial.size = size; var run = 0;
    if (sum < DIAL[2] * .8) { widths = stations.map(function () { return 1; }); sum = stations.length || 1; } // few stations: even places
    marks = widths.map(function (w) { var m = (run + w / 2) / sum; run += w; return m; });
    target = marks[at] === undefined ? .5 : marks[at]; if (needle < 0) needle = target;
  }
  function nearest(x) { var b = 0; marks.forEach(function (m, i) { if (Math.abs(m - x) < Math.abs(marks[b] - x)) b = i; }); return b; }
  var sheet = null; // the dial without its needle
  function drawDialSheet() {
    sheet = sheet || document.createElement("canvas"); sheet.width = dial.width; sheet.height = dial.height;
    var x = pen(sheet), w = DIAL[2], h = DIAL[3], lit = on(), now = pick < 0 ? at : pick;
    rr(x, 0, 0, w, h, 26); x.save(); x.clip();
    x.save(); x.translate(w / 2, h / 2); x.scale(w * .62, h * .95);
    var g = x.createRadialGradient(0, 0, 0, 0, 0, 1), c = lit ? ["#ffecc2", "#f2c27a", "#c07a3c", "#6d3a1b"] : ["#cdb791", "#b0915f", "#82592f", "#4a2b17"];
    [0, .45, .8, 1].forEach(function (p, i) { g.addColorStop(p, c[i]); }); x.fillStyle = g; x.fillRect(-2, -2, 4, 4); x.restore();
    var top = h - 134, i;
    function rail(y, tall) { x.fillStyle = "rgba(44,24,13,.63)"; for (i = 0; i <= 70; i++) x.fillRect(18 + i * (w - 36) / 70 - .8, y + tall * .4, 1.6, tall * .6);
      x.fillStyle = INK; marks.forEach(function (m) { x.fillRect(m * w - 1.8, y, 3.6, tall); }); }
    rail(top + 14, 26); rail(top + 80, 16);
    x.fillStyle = "rgba(179,68,26,.75)"; x.fillRect(18, top + 43, w - 36, 3);
    x.fillStyle = "rgba(44,24,13,.75)"; x.textAlign = "center"; x.font = "700 20px " + font + ",sans-serif";
    for (i = 0; i < 14; i++) x.fillText(String(530 + i * 80), (i + .5) * w / 14, top + 71);
    x.font = "800 " + dial.size + "px " + font + ",sans-serif";
    marks.forEach(function (m, n) { x.fillStyle = n === now ? RED : INK; x.fillText(label(n), m * w, top - 8); });
    x.textAlign = "right"; x.fillStyle = INK; x.font = "800 35px " + font + ",sans-serif";
    var title = stations[now] ? stations[now].name : "", wide = x.measureText(title).width; x.fillText(title, w - 30, 52);
    x.font = "700 19px " + font + ",sans-serif"; x.fillText(pick >= 0 ? "" : message, w - 52 - wide, 50, w - wide - 250);
    x.textAlign = "left"; x.direction = "ltr"; x.font = "800 27px " + font + ",sans-serif"; var playing = state === "playing";
    x.fillStyle = playing ? "#b01c08" : "rgba(44,24,13,.63)"; x.fillText(playing ? "ON" : "OFF", 94, 50);
    if (playing) { g = x.createRadialGradient(56, 41, 8, 56, 41, 34); g.addColorStop(0, "rgba(255,74,26,.55)"); g.addColorStop(1, "rgba(255,74,26,0)"); x.fillStyle = g; x.fillRect(20, 5, 72, 72); }
    x.fillStyle = playing ? "#ff2a1f" : "#4a1712"; x.beginPath(); x.arc(56, 41, 18, 0, TAU); x.fill(); x.fillStyle = "rgba(255,255,255," + (playing ? .6 : .12) + ")"; x.beginPath(); x.arc(51, 35, 3.6, 0, TAU); x.fill();
    x.restore(); x.strokeStyle = "rgba(0,0,0,.15)"; for (i = 1; i < 6; i++) { x.lineWidth = i * 4; rr(x, 0, 0, w, h, 26); x.save(); x.clip(); x.stroke(); x.restore(); }
  }
  function drawDial() {
    if (!sheet) drawDialSheet();
    var x = pen(dial), w = DIAL[2], h = DIAL[3], top = h - 134, n = needle * w, g;
    x.save(); x.setTransform(1, 0, 0, 1, 0, 0); x.drawImage(sheet, 0, 0); x.restore();
    x.save(); rr(x, 0, 0, w, h, 26); x.clip();
    x.fillStyle = "rgba(0,0,0,.27)"; x.fillRect(n + 2, top + 8, 5, 102); x.fillStyle = "#d93a10"; x.fillRect(n - 2.5, top + 8, 5, 102);
    g = x.createLinearGradient(n - 9, 0, n + 9, 0); g.addColorStop(0, "#f4733a"); g.addColorStop(1, "#b92c08"); x.fillStyle = g; rr(x, n - 9, top + 4, 18, 38, 6); x.fill();
    g = x.createLinearGradient(0, h - 30, 0, h - 10); g.addColorStop(0, "#d9b79a"); g.addColorStop(1, "#6b4026"); x.fillStyle = g; rr(x, n - 46, h - 30, 92, 20, 6); x.fill(); rr(x, n - 11, h - 44, 22, 32, 4); x.fill();
    shade(x, w, h, on() ? .45 : 1, 26); x.restore();
    drawKnob(0, (needle - .5) * 360); drawKnob(1, -140 + level * 56);
  }
  function shade(x, w, h, share, r) { x.fillStyle = "rgba(18,10,5," + SHADE[level] * share + ")"; rr(x, 0, 0, w, h, r); x.fill(); }
  function drawKnob(i, angle) { var x = pen(turns[i]); x.translate(76, 76); x.rotate(angle * Math.PI / 180); x.lineCap = "round"; x.lineWidth = 7;
    x.strokeStyle = "rgba(255,255,255,.4)"; x.beginPath(); x.moveTo(1.2, -46); x.lineTo(1.2, -25); x.stroke(); x.strokeStyle = INK; x.beginPath(); x.moveTo(0, -47); x.lineTo(0, -26); x.stroke(); }
  function drawKeys() {
    var x = pen(keys), lit = on(), g = x.createLinearGradient(0, 0, 0, 60), w = 260, l = 180;
    x.fillStyle = "#1a120d"; rr(x, l, 0, w, 60, 12); x.fill(); g.addColorStop(0, lit ? "#d9a55c" : "#faf2e2"); g.addColorStop(1, lit ? "#f0cd8e" : "#cbb592"); x.fillStyle = g; rr(x, l, lit ? 5 : 0, w, lit ? 55 : 54, 11); x.fill();
    if (focused) { x.strokeStyle = "#ffd75e"; x.lineWidth = 5; rr(x, l + 2.5, lit ? 7 : 2.5, w - 5, 49, 9); x.stroke(); }
    x.fillStyle = INK; x.textAlign = "center"; x.font = "800 27px " + font + ",sans-serif"; x.fillText(lit ? "وقّف" : "شغّل", l + w / 2, lit ? 42 : 37);
    x.save(); rr(x, l, 0, w, 60, 12); x.clip(); x.fillStyle = "rgba(18,10,5," + SHADE[level] * .9 + ")"; x.fillRect(l, 0, w, 60); x.restore();
  }
  function drawBars(now) {
    var lit = on(), i, h, x, w = SPEAKER[2], tall = SPEAKER[3], g, real = fed && now - fedAt < 400, s = (now - began) / 1000;
    for (i = 0; i < BARS; i++) { h = state !== "playing" ? 0 : real ? fed[Math.floor(i * fed.length / BARS)] : clamp((.42 + .22 * Math.sin(2.2 * s + i * .55) + .16 * Math.sin(5.3 * s + i * 1.3) - .004 * i) * (.55 + .45 * Math.sin(3.1 * s) * Math.sin(1.7 * s + 1)), .03, 1); bars[i] += (h - bars[i]) * (h > bars[i] ? .45 : .18); }
    x = pen(speaker); g = x.createLinearGradient(0, 0, 0, tall); (lit ? ["#e9dcc2", "#fdf3de", "#e3d0ac"] : ["#85795f", "#a5967a", "#887a60"]).forEach(function (c, n) { g.addColorStop(n / 2, c); }); x.fillStyle = g; rr(x, 0, 0, w, tall, 11); x.fill();
    var step = (w - 28) / BARS; x.fillStyle = "#a83208"; x.beginPath(); for (i = 0; i < BARS; i++) { h = Math.max(step * .68, bars[i] * 50); x.rect(14 + (i + .16) * step, tall - 5 - h, step * .68, h); } x.fill(); shade(x, w, tall, lit ? .7 : 1, 11);
  }

  /* ---- the clock ---- */
  var ONE = "M-.21-.33L-.03-.5L.14-.5L.14.5L-.14.5L-.14-.24L-.21-.19Z", TWO = "M-.37-.16C-.37-.39-.21-.5.01-.5C.25-.5.39-.38.39-.19C.39-.03.28.07.12.21L.42.21L.42.5L-.4.5L-.4.26L0-.09C.06-.14.08-.17.08-.2C.08-.25.05-.27.01-.27C-.05-.27-.08-.23-.08-.16Z",
    THREE = "M-.37-.5L.37-.5L.37-.37L.15-.13C.33-.08.4.04.4.16C.4.38.22.5-.01.5C-.21.5-.34.42-.39.29L-.11.14C-.09.21-.05.24 0 .24C.06.24.1.2.1.15C.1.09.05.05-.04.05L-.15.05L-.15-.08L.01-.25L-.37-.25Z",
    SIX = "M-.385.12C-.385-.17-.2-.41.1-.53L.29-.37C.17-.31.12-.25.09-.16L.2.0A.385.385 0 1 1-.385.12ZM.125.13A.115.115 0 1 0-.105.13A.115.115 0 1 0 .125.13Z";
  function drawFace() {
    var d = new Date(), x = pen(face), r = FACE[2], i, b = 1 - 1.4 * SHADE[level]; minuteShown = d.getMinutes(); x.translate(142, 142); x.direction = "ltr";
    x.fillStyle = "#15110d"; for (i = 0; i < 60; i++) { x.save(); x.rotate(i * TAU / 60); if (i % 5) x.fillRect(-r * .0045, -r * .905, r * .009, r * .05); else x.fillRect(-r * .012, -r * .91, r * .024, r * .024); x.restore(); }
    [[2.6, 3.4, "rgba(0,0,0,.13)"], [1.5, 2.1, "rgba(0,0,0,.24)"], [-.75, -.75, "rgb(" + [0, 0, 0].map(function () { return Math.round(255 * (.16 + .34 * b)); }) + ")"], [0, 0, "#0b0907"]].forEach(function (q) {
      x.save(); x.translate(q[0] * r * .0075, q[1] * r * .0075); x.fillStyle = q[2];
      for (i = 0; i < 12; i++) if (i % 3) { x.save(); x.rotate(i * TAU / 12); x.fillRect(-r * .032, -r * .845, r * .064, r * .195); x.restore(); }
      [[ONE, -.42 * .235, -.735, 0], [TWO, .17 * .235, -.735, 0], [THREE, .745, 0, 0], [SIX, 0, .735, 0], [SIX, -.745, 0, Math.PI]].forEach(function (n) { x.save(); x.translate(r * n[1], r * n[2]); x.rotate(n[3]); x.scale(r * .235, r * .235); x.fill(new Path2D(n[0]), "evenodd"); x.restore(); });
      x.restore();
    });
    var red = "#860f12"; x.textAlign = "center";
    [[0, -.455], [-.047, -.373], [.047, -.373]].forEach(function (p) { x.fillStyle = red; x.beginPath(); x.arc(r * p[0], r * p[1], r * .058, 0, TAU); x.fill(); });
    x.fillStyle = "#ddd"; x.font = "700 " + r * .098 + "px Arial,sans-serif"; [[0, -.455], [-.047, -.373], [.047, -.373]].forEach(function (p) { x.fillText("5", r * p[0], r * (p[1] + .035)); });
    x.fillStyle = red; x.font = r * .07 + "px Arial,sans-serif"; x.fillText("15天", 0, -r * .235); x.font = r * .078 + "px sans-serif"; x.fillText("中 国 上 海", 0, r * .345); x.font = r * .083 + "px 'Roboto Condensed','Arial Narrow',Arial,sans-serif"; x.fillText("SHANGHAI, CHINA", 0, r * .45, r * .72);
    function hand(a, long, half, tail) { [1, 0].forEach(function (shadow) { x.save(); if (shadow) x.translate(r * .022, r * .035); x.rotate(a); [-1, 1].forEach(function (s) { x.fillStyle = shadow ? "rgba(0,0,0,.28)" : s < 0 ? "#2b2621" : "#0b0908"; x.beginPath(); x.moveTo(0, -long); x.lineTo(s * half, 0); x.lineTo(0, tail); x.closePath(); x.fill(); }); x.restore(); }); }
    var m = d.getMinutes() + d.getSeconds() / 60; hand((d.getHours() % 12 + m / 60) * TAU / 12, r * .6, r * .062, r * .12); hand(m * TAU / 60, r * .86, r * .05, r * .14);
    x.fillStyle = "#b5b2ac"; x.beginPath(); x.arc(0, 0, r * .032, 0, TAU); x.fill(); x.fillStyle = "#444"; x.beginPath(); x.arc(0, 0, r * .012, 0, TAU); x.fill();
  }
  function drawGlass() {
    var x = pen(glass), w = WINDOW[2], h = WINDOW[3], L = [.12, .33, .45, .56, .655, .74, .815, .88, .935, .98]; x.fillStyle = "rgba(240,240,240,.75)";
    [-1, 1].forEach(function (s) { L.forEach(function (l, i) { var cx = w / 2 * (1 + s * l), a = i ? w / 2 * (l - L[i - 1]) * (i === 1 ? .25 : .44) : 0; x.fillRect(cx - .55, 0, 1.1, h); if (!i) return;
      [1, -1].forEach(function (f) { function y(p) { return h * (.575 - f * (.575 - p)); } function shape(q) { x.beginPath(); q.forEach(function (p, n) { x[n ? "lineTo" : "moveTo"](cx + a * p[0], y(p[1])); }); x.closePath(); x.fill(); }
        shape([[-1, .315], [0, .335], [1, .315], [0, .325]]); shape([[0, .335], [1, .4], [1, .45], [.3, .42], [0, .47], [-.3, .42], [-1, .45], [-1, .4]]); shape([[0, .475], [.6, .51], [0, .565], [-.6, .51]]); }); }); });
  }

  /* ---- what moves ---- */
  function drawAll() { if (!stageW) return; drawDialSheet(); drawDial(); drawKeys(); drawBars(Date.now()); drawFace(); drawGlass(); }
  function beat() {
    clearTimeout(timer); if (dead || !shown) return;
    var now = Date.now(), t = (now - began) / 1000 * .62; frame++;
    if (level) LAMPS.forEach(function (p, i) { var s = t + i * 37.3; drawFlame(i, s); masks[i].style.opacity = clamp((1 - flame(s)) / .4, 0, 1) * (.25 + .15 * level) ; });
    if (!up && (on() || bars[3] > .02)) drawBars(now);
    if (Math.abs(target - needle) > .0008) { needle += (target - needle) * .28; drawDial(); }
    if (new Date().getMinutes() !== minuteShown || up && frame % 15 === 0) drawFace();
    timer = setTimeout(beat, 1000 / (o.fps || 15));
  }

  /* ---- stations ---- */
  function choose(i, now) { // the needle goes there; the station starts when it has rested a moment
    if (!stations.length) return; pick = clamp(i, 0, stations.length - 1); target = marks[pick]; drawDialSheet(); drawDial(); clearTimeout(pickTimer);
    pickTimer = setTimeout(function () { var p = pick; pick = -1; if (p !== at || !on()) { at = p; if (o.onTune) o.onTune(p, stations[p]); } drawAll(); }, now ? 0 : o.restMs || 700);
  }
  function step(by) { var n = stations.length; if (n) choose(((pick < 0 ? at : pick) + by + n) % n); }
  function toggle() { if (o.onToggle) o.onToggle(at, stations[at], on()); }
  var focused = false;

  var api = {
    /** {index, state: "off"|"connecting"|"playing"|"failed", message} — أي واحدة منهم */
    set: function (s) {
      var changed = false; if (s.index !== undefined && s.index !== at && pick < 0) { at = s.index; target = marks[at]; changed = true; }
      if (s.state !== undefined && s.state !== state) { state = s.state; changed = true; } if (s.message !== undefined && s.message !== message) { message = s.message; changed = true; }
      if (changed) { drawDialSheet(); drawDial(); drawKeys(); drawBars(Date.now()); }
    },
    stations: function (list, index) { stations = list; at = index || 0; needle = -1; measure(); drawAll(); },
    /** ارتفاعات الأعمدة من 0 لـ 1، لو عندك قياس حقيقي للصوت */
    columns: function (a) { fed = a; fedAt = Date.now(); },
    left: function () { if (up) return; step(-1); }, right: function () { if (up) return; step(1); },
    ok: function () { if (up) look(false); else toggle(); }, light: light, lightLevel: function () { return level; },
    clock: look, atClock: function () { return up; }, focus: function (yes) { if (focused !== !!yes) { focused = !!yes; drawKeys(); } },
    /** وقّف الحركة لما الصفحة تستخبى، علشان المعالج */
    show: function () { if (!shown) { shown = true; bob.style.animationPlayState = "running"; } if (box.clientWidth !== stageW || !stageW) layout(); beat(); },
    hide: function () { shown = false; clearTimeout(timer); bob.style.animationPlayState = "paused"; if (up) { up = false; camera(false); } },
    resize: layout, destroy: function () { dead = true; clearTimeout(timer); clearTimeout(pickTimer); host.removeChild(box); }
  };
  layout(); beat();
  if (document.fonts && document.fonts.load) Promise.all(["800", "700"].map(function (w) { return document.fonts.load(w + " 20px " + font, "الإذاعة"); })).then(function () { if (!dead) { measure(); needle = target; drawAll(); } }, function () { });
  return api;
}
root.RadioScene = RadioScene;
})(window);
