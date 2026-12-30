// The five steps as papers and tools on the baize, joined by one thread. The words on them are the saved reply's own.
// Each step is a small stack that opens when you reach it. Nothing is drawn unless something is moving.
import * as T from "/assets/vendor/three.module.min.js";

const INK = "#12211c", SOFT = "#4b5d55", BLUE = "#2346c4", MARK = "#f7e463", GOOD = "#12693a", BAD = "#b8291f",
  PAPER = "#fbfdf8", LEDGER = "#eef4e8", RULE = "#cddbc8", CHALK = "#b9cfc2";
const FONT = '"Franklin","Segoe UI",system-ui,sans-serif';
const FOV = 32;

/** Where each step sits on the desk, and the space the camera should show around it. */
const PLACES = [
  { x: -3.3, z: -5.2, w: 6.4, h: 6.0 },
  { x: 3.3, z: -4.3, w: 5.9, h: 3.9 },
  { x: -3.0, z: 0.9, w: 5.6, h: 4.9 },
  { x: 3.2, z: 1.9, w: 6.0, h: 5.7 },
  { x: -1.6, z: 6.5, w: 5.9, h: 4.2 }
];
const ALL = { x: 0.1, y: 0, z: 0.7, w: 13.2, h: 14.4, pitch: 1.12, turn: 0 };

export function createWalk(host, data, { calm, onPick, onLost }) {
  const renderer = new T.WebGLRenderer({ alpha: true, antialias: true });
  renderer.setClearColor(0, 0);
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = T.PCFSoftShadowMap;
  host.appendChild(renderer.domElement);
  const scene = new T.Scene(), camera = new T.PerspectiveCamera(FOV, 1, 0.5, 90);

  scene.add(new T.HemisphereLight(0xffffff, 0xdfeee2, 1.75));
  const lamp = new T.DirectionalLight(0xfffdf4, 1.75);
  lamp.position.set(-7, 15, -6);
  lamp.castShadow = true;
  lamp.shadow.mapSize.set(2048, 2048);
  lamp.shadow.radius = 5;
  lamp.shadow.bias = -0.0006;
  Object.assign(lamp.shadow.camera, { left: -10, right: 10, top: 11, bottom: -11, near: 2, far: 34 });
  scene.add(lamp);
  const cloth = new T.Mesh(new T.PlaneGeometry(60, 60), new T.ShadowMaterial({ color: 0x03130e, opacity: 0.42 }));
  cloth.rotation.x = -Math.PI / 2;
  cloth.receiveShadow = true;
  scene.add(cloth);

  // ---------------------------------------------------------------- paper

  function canvas(w, h, paint, scale) {
    const c = document.createElement("canvas"), s = scale || 200;
    c.width = Math.round(w * s); c.height = Math.round(h * s);
    const g = c.getContext("2d");
    g.scale(s / 100, s / 100);                            // 100 units of drawing to one unit of desk
    g.textBaseline = "alphabetic";
    paint(g, w * 100, h * 100);
    const t = new T.CanvasTexture(c);
    t.colorSpace = T.SRGBColorSpace;
    t.anisotropy = Math.min(8, renderer.capabilities.getMaxAnisotropy());
    return t;
  }
  function font(g, size, weight) { g.font = (weight || 400) + " " + size + "px " + FONT; }
  function wrap(g, text, max) {
    const lines = []; let line = "";
    text.split(/\s+/).forEach(w => {
      const next = line ? line + " " + w : w;
      if (line && g.measureText(next).width > max) { lines.push(line); line = w; } else line = next;
    });
    if (line) lines.push(line);
    return lines;
  }
  function write(g, text, x, y, max, gap) {
    wrap(g, text, max).forEach(l => { g.fillText(l, x, y); y += gap; });
    return y;
  }
  function fill(g, w, h, colour) { g.fillStyle = colour; g.fillRect(0, 0, w, h); }

  /** A flat card with a little thickness, printed on top. */
  function card(w, h, paint, { thick = 0.03, side = "#dfe8d8", scale } = {}) {
    const edge = new T.MeshLambertMaterial({ color: side });
    const top = new T.MeshLambertMaterial({ map: canvas(w, h, paint, scale) });
    const m = new T.Mesh(new T.BoxGeometry(w, thick, h), [edge, edge, top, edge, edge, edge]);
    m.castShadow = m.receiveShadow = true;
    return m;
  }
  /** A thin sheet whose near right corner lifts a little. */
  function sheet(w, h, paint) {
    const geo = new T.PlaneGeometry(w, h, 14, 18), p = geo.attributes.position;
    for (let i = 0; i < p.count; i++) {
      const d = Math.max(0, (p.getX(i) / w + 0.5) * 0.6 + (0.5 - p.getY(i) / h) * 0.7 - 0.86);
      p.setZ(i, d * d * 2.2);
    }
    geo.computeVertexNormals();
    const m = new T.Mesh(geo, new T.MeshLambertMaterial({ map: canvas(w, h, paint, 240), side: T.DoubleSide }));
    m.rotation.x = -Math.PI / 2;
    m.castShadow = m.receiveShadow = true;
    const g = new T.Group();
    g.add(m);
    return g;
  }

  // ---------------------------------------------------------------- the five stacks. open(e) places them, e from 0 to 1.

  const stacks = PLACES.map(p => { const g = new T.Group(); g.position.set(p.x, 0, p.z); scene.add(g); return g; });
  const open = [];
  function put(m, x, y, z, turn) { m.position.set(x, y + 0.07, z); m.rotation.y = turn || 0; }

  // the document, laid out page by page
  const PW = 3.5, PH = 4.7, LINE = 11.4, SIZE = 8.6;
  const probe = document.createElement("canvas").getContext("2d");
  font(probe, SIZE);
  const pages = [[]];
  let used = 0;
  data.text.split(/\n\s*\n/).forEach(par => {
    const lines = wrap(probe, par.trim(), PW * 100 - 64), room = lines.length * LINE + 6;
    if (used + room > PH * 100 - 78) { pages.push([]); used = 0; }
    pages[pages.length - 1].push(lines);
    used += room;
  });
  function pagePaint(n) {
    return (g, w, h) => {
      fill(g, w, h, PAPER);
      g.strokeStyle = RULE; g.lineWidth = 0.5;
      for (let y = 40; y < h - 26; y += LINE) { g.beginPath(); g.moveTo(22, y + 2.4); g.lineTo(w - 22, y + 2.4); g.stroke(); }
      let y = 40;
      (pages[n] || []).forEach((lines, k) => {
        const text = lines.join(" "), hot = text.indexOf(data.quote);
        let seen = 0;
        font(g, n === 0 && k === 0 ? SIZE + 1 : SIZE, n === 0 && k === 0 ? 750 : 420);
        lines.forEach(l => {
          if (hot >= 0) {                                 // the sentence the AI used as proof, in highlighter
            const a = Math.max(hot, seen), b = Math.min(hot + data.quote.length, seen + l.length);
            if (b > a) {
              const x = 32 + g.measureText(l.slice(0, a - seen)).width;
              g.fillStyle = MARK; g.fillRect(x - 1.5, y - 8.2, g.measureText(l.slice(a - seen, b - seen)).width + 3, 11);
            }
          }
          g.fillStyle = INK; g.fillText(l, 32, y);
          y += LINE; seen += l.length + 1;
        });
        y += 6;
      });
      g.fillStyle = SOFT; font(g, 8); g.fillText(String(n + 1), w / 2, h - 14);
    };
  }
  const hotPage = Math.max(0, pages.findIndex(p => p.some(l => l.join(" ").includes(data.quote))));
  {
    const back = sheet(PW, PH, pagePaint(hotPage === 0 ? Math.min(1, pages.length - 1) : 0)), front = sheet(PW, PH, pagePaint(hotPage));
    const ask = card(3.1, 1.18, (g, w, h) => {
      fill(g, w, h, LEDGER);
      g.fillStyle = SOFT; font(g, 14, 550); g.fillText("The question", 20, 28);
      g.fillStyle = INK; font(g, 20, 700); write(g, data.question, 20, 54, w - 36, 24);
    });
    stacks[0].add(back, front, ask);
    open[0] = e => {
      put(back, 0.15 + 1.2 * e, 0.02 + 0.1 * e, -0.3 - 0.1 * e, -0.05 - 0.05 * e);
      put(front, -0.15 - 0.75 * e, 0.06 + 0.42 * e, -0.1, 0.04);
      put(ask, 0.5 + 0.5 * e, 0.42 + 0.75 * e, 1.75 + 0.35 * e, 0.07 - 0.05 * e);
    };
  }

  // the AI's reply: an answer slip and a proof slip
  const proofPaint = (g, w, h) => {
    fill(g, w, h, PAPER);
    g.fillStyle = SOFT; font(g, 14, 550); g.fillText("Its proof", 20, 27);
    font(g, 19, 620);
    let y = 54;
    wrap(g, data.quote, w - 40).forEach(l => {
      g.fillStyle = MARK; g.fillRect(17, y - 17, g.measureText(l).width + 6, 23);
      g.fillStyle = INK; g.fillText(l, 20, y); y += 26;
    });
  };
  {
    const said = card(3.5, 1.6, (g, w, h) => {
      fill(g, w, h, BLUE);
      g.fillStyle = "#dfe6ff"; font(g, 14, 550); g.fillText("The AI’s answer", 22, 32);
      g.fillStyle = "#ffffff"; font(g, 58, 800);
      const size = Math.min(58, 58 * (w - 44) / g.measureText(data.answer).width);
      font(g, size, 800); g.fillText(data.answer, 21, 106);
    }, { side: "#1a3596", thick: 0.05 });
    const proof = card(4.1, 1.0, proofPaint);
    stacks[1].add(proof, said);
    open[1] = e => {
      put(said, -0.35 + 0.05 * e, 0.12 + 0.75 * e, -0.45 - 0.25 * e, 0.05 - 0.03 * e);
      put(proof, 0.2, 0.03 + 0.25 * e, 0.45 + 0.55 * e, -0.05);
    };
  }

  // the checker: a lens over the proof, and one card for each check
  function tick(g, ok, x, y, s) {
    g.strokeStyle = ok ? GOOD : BAD; g.lineWidth = s * 0.2; g.lineCap = g.lineJoin = "round"; g.beginPath();
    if (ok) { g.moveTo(x, y + s * 0.55); g.lineTo(x + s * 0.36, y + s * 0.92); g.lineTo(x + s, y + s * 0.08); }
    else { g.moveTo(x, y); g.lineTo(x + s, y + s); g.moveTo(x + s, y); g.lineTo(x, y + s); }
    g.stroke();
  }
  {
    const proof = card(4.1, 1.0, proofPaint);
    const checks = [["Is the quote in the document?", true], ["Does it give this answer?", true], ["Is it about the question?", false]]
      .map(([text, ok]) => card(3.7, 0.78, (g, w, h) => {
        fill(g, w, h, ok ? "#dff0e2" : "#fae4e0");
        tick(g, ok, 20, h / 2 - 11, 22);
        g.fillStyle = INK; font(g, 19.5, 620); g.fillText(text, 60, h / 2 + 7);
      }, { side: "#c4d6c4" }));
    const lens = new T.Group(), brass = new T.MeshStandardMaterial({ color: 0xc9a24b, roughness: 0.32, metalness: 0.55 });
    const ring = new T.Mesh(new T.TorusGeometry(0.72, 0.065, 14, 56), brass);
    ring.rotation.x = Math.PI / 2;
    const glass = new T.Mesh(new T.CircleGeometry(0.7, 48), new T.MeshLambertMaterial({ color: 0xf4fbff, transparent: true, opacity: 0.16, depthWrite: false }));
    glass.rotation.x = -Math.PI / 2;
    const grip = new T.Mesh(new T.CylinderGeometry(0.085, 0.12, 1.35, 20), new T.MeshLambertMaterial({ color: 0x173f34 }));
    grip.rotation.z = Math.PI / 2; grip.position.x = 1.46;
    const neck = new T.Mesh(new T.CylinderGeometry(0.075, 0.075, 0.14, 16), brass);
    neck.rotation.z = Math.PI / 2; neck.position.x = 0.8;
    [ring, grip, neck].forEach(m => { m.castShadow = true; });
    lens.add(ring, glass, grip, neck);
    stacks[2].add(proof, ...checks, lens);
    open[2] = e => {
      put(proof, 0, 0.03 + 0.12 * e, -1.35, 0.03);
      checks.forEach((c, i) => {
        const mine = Math.min(1, Math.max(0, e * 1.7 - i * 0.35));      // one after another
        put(c, -0.2 + i * (0.12 + 0.1 * mine), 0.03 + i * 0.05 + mine * (0.16 + i * 0.2), -0.35 + i * (0.2 + 0.78 * mine) + 0.2 * mine, 0.03 - 0.03 * mine);
      });
      put(lens, 1.7 - 2.35 * e, 0.34 + 0.55 * e, -1.35 + 0.05 * e, -0.55 + 0.1 * e);
    };
  }

  // the second try: only the best passages, and a new reply
  {
    const strips = data.passages.map(text => {
      font(probe, 13.4);
      const h = (wrap(probe, text, 372).length * 17 + 26) / 100;
      const m = card(4.1, h, (g, w, hh) => {
        fill(g, w, hh, PAPER); g.fillStyle = INK; font(g, 13.4, 430); write(g, text, 18, 25, 372, 17);
      });
      m.userData.h = h;
      return m;
    });
    const again = card(2.7, 0.92, (g, w, h) => {
      fill(g, w, h, BLUE);
      g.fillStyle = "#dfe6ff"; font(g, 14, 550); g.fillText("Its second reply", 20, 29);
      g.fillStyle = "#ffffff"; font(g, 28, 750); g.fillText(data.second, 20, 66);
    }, { side: "#1a3596", thick: 0.05 });
    stacks[3].add(...strips, again);
    open[3] = e => {
      let z = -2.0;
      strips.forEach((s, i) => {
        const h = s.userData.h;
        put(s, (i % 2 ? 0.12 : -0.1), 0.03 + i * 0.045 + e * (0.12 + 0.09 * i), (-0.55 + i * 0.22) * (1 - e) + (z + h / 2) * e, (i % 2 ? -0.05 : 0.06) * (1 - 0.75 * e));
        z += h + 0.24;
      });
      put(again, 0.55 + 0.35 * e, 0.2 + 0.5 * e, 0.55 * (1 - e) + (z + 0.62) * e, -0.06);
    };
  }

  // what the reader sees: a card, stamped
  {
    const shown = card(4.2, 2.3, (g, w, h) => {
      fill(g, w, h, PAPER);
      g.strokeStyle = RULE; g.lineWidth = 1;
      for (let y = 46; y < h; y += 28) { g.beginPath(); g.moveTo(0, y); g.lineTo(w, y); g.stroke(); }
      g.fillStyle = SOFT; font(g, 14, 550); g.fillText("What you see", 24, 38);
      g.fillStyle = INK; font(g, 29, 750); g.fillText("The document", 24, 80); g.fillText("does not say.", 24, 113);
    });
    const ink = new T.Mesh(new T.PlaneGeometry(2.0, 0.86), new T.MeshBasicMaterial({
      transparent: true, depthWrite: false, polygonOffset: true, polygonOffsetFactor: -2,
      map: canvas(2.0, 0.86, (g, w, h) => {
        g.strokeStyle = g.fillStyle = GOOD; g.lineWidth = 5; g.beginPath(); g.roundRect(6, 6, w - 12, h - 12, 9); g.stroke();
        font(g, 36, 800); g.textAlign = "center"; g.fillText("Holds up", w / 2, h / 2 + 13);
      })
    }));
    ink.rotation.x = -Math.PI / 2; ink.rotation.z = 0.12;
    const stamp = new T.Group(), wood = new T.MeshStandardMaterial({ color: 0x8c5a33, roughness: 0.55 });
    const block = new T.Mesh(new T.BoxGeometry(2.0, 0.34, 0.86), wood), rubber = new T.Mesh(new T.BoxGeometry(1.96, 0.1, 0.82), new T.MeshLambertMaterial({ color: 0x12693a }));
    const stem = new T.Mesh(new T.CylinderGeometry(0.13, 0.2, 0.7, 24), wood), knob = new T.Mesh(new T.SphereGeometry(0.31, 28, 20), wood);
    block.position.y = 0.27; rubber.position.y = 0.05; stem.position.y = 0.76; knob.position.y = 1.24;
    [block, rubber, stem, knob].forEach(m => { m.castShadow = true; stamp.add(m); });
    stacks[4].add(shown, ink, stamp);
    open[4] = e => {
      put(shown, 0, 0.03, 0, -0.03);
      ink.position.set(0.95, 0.122, 0.62);
      // down onto the card in the first half, then up and away to the side
      const down = Math.min(1, e / 0.5), up = Math.max(0, (e - 0.55) / 0.45), s = up * up * (3 - 2 * up);
      ink.material.opacity = e > 0.48 ? 0.92 : 0;
      put(stamp, 2.0 - 1.05 * down + 1.0 * s, 1.0 - 0.955 * down * down + Math.sin(Math.PI * s) * 0.75, -0.35 + 0.97 * down - 1.75 * s, 0.12 + 0.35 * s);
    };
  }

  // ---------------------------------------------------------------- numbers in chalk, and the thread

  PLACES.forEach((p, i) => {
    const m = new T.Mesh(new T.PlaneGeometry(1.1, 1.1), new T.MeshBasicMaterial({
      transparent: true, depthWrite: false, map: canvas(1.1, 1.1, (g, w, h) => {
        g.fillStyle = CHALK; font(g, 92, 800); g.textAlign = "center"; g.fillText(String(i + 1), w / 2, 86);
      })
    }));
    m.rotation.x = -Math.PI / 2;
    const at = [[-2.75, -2.1], [-2.5, -1.15], [-2.75, -1.35], [2.65, -1.5], [-2.75, -0.65]][i];
    m.position.set(p.x + at[0], 0.012, p.z + at[1]);
    m.renderOrder = -1;
    scene.add(m);
  });
  const knots = [[-3.6, -4.2], [-0.8, -2.6], [1.1, -4.1], [3.4, -3.9], [5.7, -2.4], [2.4, -1.35], [-1.6, -1.9], [-3.0, -0.3], [-4.3, 2.4],
    [-1.2, 3.75], [0.9, 1.6], [3.2, 1.7], [5.5, 4.6], [2.6, 5.2], [0.6, 6.2], [-1.6, 6.5]];
  const path = new T.CatmullRomCurve3(knots.map(k => new T.Vector3(k[0], 0.02, k[1])), false, "centripetal");
  const SEG = 420, RAD = 6;
  function tube(r, colour, y) {
    const m = new T.Mesh(new T.TubeGeometry(path, SEG, r, RAD, false), new T.MeshLambertMaterial({ color: colour }));
    m.position.y = y;
    m.castShadow = true;
    scene.add(m);
    return m;
  }
  tube(0.026, 0x2f6656, -0.01);
  const thread = tube(0.045, 0xf7e463, 0);
  // how far along the thread each step lies
  const reach = PLACES.map(p => {
    let best = 0, near = 1e9;
    for (let k = 0; k <= 400; k++) {
      const v = path.getPointAt(k / 400), d2 = (v.x - p.x) ** 2 + (v.z - p.z) ** 2;
      if (d2 < near) { near = d2; best = k / 400; }
    }
    return best;
  });
  reach[4] = 1;

  // ---------------------------------------------------------------- movement

  const views = PLACES.map(p => ({ x: p.x, y: 0.3, z: p.z + 0.12, w: p.w, h: p.h, pitch: 0.98, turn: p.x < 0 ? -0.1 : 0.1 }));
  const now = Object.assign({ sew: 0, dragX: 0, dragY: 0 }, ALL), want = Object.assign({}, now);
  const isOpen = [0, 0, 0, 0, 0], wantOpen = [0, 0, 0, 0, 0];
  let step = -1, raf = 0, last = 0, slow = 0, visible = true, dead = false, width = 1, height = 1;

  function pose() {
    open.forEach((f, i) => f(isOpen[i]));
    thread.geometry.setDrawRange(0, Math.round(SEG * now.sew) * RAD * 6);
    const tan = Math.tan(FOV * Math.PI / 360), aspect = width / height, pitch = Math.min(1.45, Math.max(0.5, now.pitch + now.dragY)), turn = now.turn + now.dragX;
    const dist = Math.max(now.h * Math.sin(pitch) / (2 * tan), now.w / (2 * tan * aspect)) * 1.12;
    camera.position.set(now.x + dist * Math.cos(pitch) * Math.sin(turn), now.y + dist * Math.sin(pitch), now.z + dist * Math.cos(pitch) * Math.cos(turn));
    camera.lookAt(now.x, now.y, now.z);
    renderer.render(scene, camera);
  }
  function move(dt) {
    const k = 1 - Math.exp(-dt * 4.6), ko = 1 - Math.exp(-dt * 3.4);
    let busy = false;
    for (const key in want) {
      const gap = want[key] - now[key];
      if (Math.abs(gap) < 0.0008) now[key] = want[key]; else { now[key] += gap * k; busy = true; }
    }
    for (let i = 0; i < 5; i++) {
      const gap = wantOpen[i] - isOpen[i];
      if (Math.abs(gap) < 0.002) isOpen[i] = wantOpen[i];
      else if (i === 4 && gap > 0) { isOpen[i] = Math.min(1, isOpen[i] + dt / 1.15); busy = true; }   // the stamp falls at its own pace
      else { isOpen[i] += gap * ko; busy = true; }
    }
    return busy;
  }
  function frame(t) {
    raf = 0;
    if (dead || !visible) return;
    const dt = last ? Math.min(0.09, (t - last) / 1000) : 0.016;
    // A weak graphics chip gets a plainer picture instead of a jerky one.
    if (last && slow >= 0) {
      slow = t - last > 45 ? slow + 1 : Math.max(0, slow - 0.5);
      if (slow > 5) { slow = -1; lamp.shadow.radius = 2; lamp.shadow.mapSize.set(1024, 1024); if (lamp.shadow.map) { lamp.shadow.map.dispose(); lamp.shadow.map = null; } resize(); }
    }
    last = t;
    const busy = move(dt);
    pose();
    if (busy) raf = requestAnimationFrame(frame); else last = 0;
  }
  function wake() {
    if (dead) return;
    if (calm()) { finish(); return; }
    if (!raf && visible) raf = requestAnimationFrame(frame);
  }
  function finish() {
    Object.assign(now, want);
    for (let i = 0; i < 5; i++) isOpen[i] = wantOpen[i];
    pose();
  }
  function go(i) {
    step = i;
    Object.assign(want, i < 0 ? ALL : views[i], { sew: i < 0 ? 0 : reach[i], dragX: 0, dragY: 0 });
    for (let k = 0; k < 5; k++) wantOpen[k] = k === i ? 1 : 0;
    wake();
  }

  // drag to look around, click a stack to go to it
  const el = renderer.domElement;
  let grab = null;
  el.addEventListener("pointerdown", e => { if (!grab && e.isPrimary) grab = { x: e.clientX, y: e.clientY, far: 0, dx: want.dragX, dy: want.dragY }; });
  el.addEventListener("pointermove", e => {
    if (!grab || !e.isPrimary) return;
    const dx = e.clientX - grab.x, dy = e.clientY - grab.y;
    grab.far = Math.max(grab.far, Math.hypot(dx, dy));
    if (grab.far < 6) return;
    if (!el.hasPointerCapture(e.pointerId)) el.setPointerCapture(e.pointerId);
    want.dragX = Math.max(-0.7, Math.min(0.7, grab.dx - dx * 0.005));
    if (e.pointerType === "mouse") want.dragY = Math.max(-0.4, Math.min(0.4, grab.dy + dy * 0.004));
    wake();
  });
  const drop = e => {
    if (grab && e.type === "pointerup" && grab.far < 6) pick(e);
    grab = null;
  };
  el.addEventListener("pointerup", drop);
  el.addEventListener("pointercancel", drop);
  const ray = new T.Raycaster();
  function pick(e) {
    const r = el.getBoundingClientRect();
    ray.setFromCamera(new T.Vector2((e.clientX - r.left) / r.width * 2 - 1, 1 - (e.clientY - r.top) / r.height * 2), camera);
    const hit = ray.intersectObjects(stacks, true)[0];
    if (!hit) return;
    let o = hit.object;
    while (o && stacks.indexOf(o) < 0) o = o.parent;
    const i = stacks.indexOf(o);
    if (i >= 0 && i !== step) onPick(i);
  }

  // ---------------------------------------------------------------- the page around it

  function resize() {
    width = Math.max(1, host.clientWidth); height = Math.max(1, host.clientHeight);
    renderer.setPixelRatio(Math.min(slow < 0 ? 1 : 2, window.devicePixelRatio || 1));
    renderer.setSize(width, height, false);
    camera.aspect = width / height;
    camera.updateProjectionMatrix();
    pose();
  }
  const sizer = new ResizeObserver(resize);
  sizer.observe(host);
  const eye = new IntersectionObserver(list => { visible = list[list.length - 1].isIntersecting; if (visible) wake(); else last = 0; });
  eye.observe(host);
  el.addEventListener("webglcontextlost", e => { e.preventDefault(); dispose(); onLost(); });

  function dispose() {
    if (dead) return;
    dead = true;
    cancelAnimationFrame(raf);
    sizer.disconnect(); eye.disconnect();
    scene.traverse(o => {
      if (o.geometry) o.geometry.dispose();
      [].concat(o.material || []).forEach(m => { if (m.map) m.map.dispose(); m.dispose(); });
    });
    renderer.dispose();
    el.remove();
  }
  resize();
  return { go, resize, dispose, finish, count: () => renderer.info.render.calls };
}
