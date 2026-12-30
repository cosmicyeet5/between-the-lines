// The desk in 3D: paper pads, attack tiles, the thread from the answer to its proof, and the stamp.
// The page's own layout stays in charge. The camera is set so that one unit on the desk is one CSS pixel, and .desk gets the
// same perspective in CSS, so real text sits exactly on the paper. The camera looks from the visitor's side of the desk
// (its centre is below the screen, like a shift lens): flat things stay flat and sharp, tall things show their front.
import * as THREE from "./vendor/three.module.min.js";

const D = 1500, DEEP = 12, NODES = 30;                       // camera height, how far the baize is below the paper, thread joints
const C = { slip: "#fbfdf8", sheet: "#eef4e8", edge: "#d9e2d3", tile: "#2346c4", hover: "#1a3596", off: "#1f5647", thread: "#f7e463", brass: "#c9a24a", wood: "#9a6236", dark: "#6b3f22", red: "#b8291f", tin: "#22302b" };
const clamp = (x, a, b) => Math.min(b, Math.max(a, x));
const out3 = u => 1 - Math.pow(1 - u, 3), inOut = u => u < 0.5 ? 4 * u * u * u : 1 - Math.pow(-2 * u + 2, 3) / 2;

export function createBench(at, opts) {
  const { bench, desk, slip, sheet, text, pad } = at, calm = () => opts.reducedMotion();
  const under = document.createElement("canvas"), over = document.createElement("canvas");
  under.className = "under"; over.className = "over";
  under.setAttribute("aria-hidden", "true"); over.setAttribute("aria-hidden", "true");
  const renderer = new THREE.WebGLRenderer({ canvas: under, antialias: true, alpha: true });   // throws when there is no WebGL
  const front = over.getContext("2d");
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = THREE.PCFSoftShadowMap;
  renderer.shadowMap.autoUpdate = false;
  renderer.setClearColor(0, 0);
  bench.prepend(under);
  desk.append(over);

  const scene = new THREE.Scene(), camera = new THREE.Camera(), world = new THREE.Group();
  scene.add(world, new THREE.HemisphereLight("#ffffff", "#dfe9e0", 1.9));
  const sun = new THREE.DirectionalLight("#fffdf6", 1.95);
  sun.castShadow = true;
  sun.shadow.mapSize.set(2048, 2048);
  sun.shadow.radius = 5;
  sun.shadow.normalBias = 0.6;
  scene.add(sun, sun.target);
  const paint = (color, roughness = 0.9, more) => new THREE.MeshStandardMaterial(Object.assign({ color, roughness }, more));
  const mats = { edge: paint(C.edge), slip: paint(C.slip, 0.95, { side: THREE.DoubleSide }), sheet: paint(C.sheet, 0.95, { side: THREE.DoubleSide }), tile: paint(C.tile, 0.42), hover: paint(C.hover, 0.42), off: paint(C.off, 0.95),
    thread: paint(C.thread, 0.75), brass: paint(C.brass, 0.34, { metalness: 0.55 }), wood: paint(C.wood, 0.45), dark: paint(C.dark, 0.5), red: paint(C.red, 0.8), tin: paint(C.tin, 0.5) };
  const mesh = (geo, mat, parent, cast = true) => {
    const m = new THREE.Mesh(geo, mat);
    m.castShadow = cast; m.receiveShadow = true;
    (parent || world).add(m);
    return m;
  };
  const baize = mesh(new THREE.PlaneGeometry(1, 1), new THREE.ShadowMaterial({ color: "#03140f", opacity: 0.5 }), null, false);
  baize.position.z = -DEEP;

  // ---------------------------------------------------------------- things on the desk

  /** A pad of paper. Its top is at z = 0 and has one corner lifting. */
  function pile(mat, loose) {
    const g = new THREE.Group(), box = new THREE.BoxGeometry(1, 1, 1), layers = [];
    for (let i = 0; i < 4; i++) {
      const m = mesh(box, i % 2 ? mat : mats.edge, g);
      m.position.z = -DEEP + 1.4 + i * 2.8;
      layers.push(m);
    }
    const top = mesh(new THREE.BufferGeometry(), mat, g);
    world.add(g);
    let w = 0, h = 0;
    return { g, fit(nw, nh) {
      if (nw === w && nh === h) return;
      w = nw; h = nh;
      layers.forEach((m, i) => {
        m.scale.set(w - 2, h - 2, 2.7);
        const k = loose * (3 - i);
        m.position.x = k * (i % 2 ? 1.5 : -0.9); m.position.y = -k * 1.1; m.rotation.z = k * (i % 2 ? 0.0028 : -0.0022);
      });
      const geo = new THREE.PlaneGeometry(w, h, 36, 36), p = geo.attributes.position, R = Math.min(96, w * 0.24);
      for (let i = 0; i < p.count; i++) {
        const d = (w / 2 - p.getX(i)) + (h / 2 + p.getY(i));                  // distance from the bottom right corner
        p.setZ(i, d < R ? 15 * Math.pow(1 - d / R, 2) : 0);
      }
      geo.computeVertexNormals();
      top.geometry.dispose();
      top.geometry = geo;
    } };
  }
  const slipPad = pile(mats.slip, 1), sheetPad = pile(mats.sheet, 1.7);

  function plank(w, h, depth, r) {
    const s = new THREE.Shape(), x = w / 2 - 1.6, y = h / 2 - 1.6;
    s.moveTo(-x + r, -y); s.lineTo(x - r, -y); s.quadraticCurveTo(x, -y, x, -y + r); s.lineTo(x, y - r); s.quadraticCurveTo(x, y, x - r, y);
    s.lineTo(-x + r, y); s.quadraticCurveTo(-x, y, -x, y - r); s.lineTo(-x, -y + r); s.quadraticCurveTo(-x, -y, -x + r, -y);
    const g = new THREE.ExtrudeGeometry(s, { depth: depth - 3.2, bevelSize: 1.6, bevelThickness: 1.6, bevelSegments: 3, curveSegments: 5 });
    g.translate(0, 0, 1.6 - depth);                                            // top at z = 0
    return g;
  }
  const tiles = at.tiles.map(el => {
    const t = { el, m: mesh(new THREE.BufferGeometry(), mats.tile), size: "", x: 0, y: 0, dx: 0, dy: 0, dz: 0, off: false, hot: false };
    el.addEventListener("pointerenter", e => { if (e.pointerType === "mouse") { t.hot = true; skin(t); draw(); } });
    el.addEventListener("pointerleave", () => { t.hot = false; skin(t); draw(); });
    return t;
  });
  const skin = t => { t.m.material = t.off ? mats.off : t.hot ? mats.hover : mats.tile; };

  // brass: an eyelet on the slip, a pin in the document's margin
  const eyelet = mesh(new THREE.TorusGeometry(6, 2, 10, 24), mats.brass, slipPad.g), pin = new THREE.Group();
  mesh(new THREE.SphereGeometry(5.5, 20, 14), mats.brass, pin).position.z = 9;
  mesh(new THREE.CylinderGeometry(2.2, 2.2, 9, 12).rotateX(Math.PI / 2), mats.brass, pin).position.z = 4;
  mesh(new THREE.CylinderGeometry(6.5, 7, 2.4, 20).rotateX(Math.PI / 2), mats.brass, pin).position.z = 1;
  world.add(pin);

  // the stamp and its ink pad
  const stamp = new THREE.Group(), inkPad = new THREE.Group();
  mesh(plank(116, 42, 6, 3).translate(0, 0, 6), mats.red, stamp);
  mesh(plank(122, 48, 18, 5).translate(0, 0, 24), mats.wood, stamp);
  mesh(new THREE.LatheGeometry([[0, 0], [13, 0], [13, 3], [9, 6], [8, 22], [9, 34], [14, 46], [21, 58], [23, 68], [19, 79], [9, 85], [0, 86]].map(p => new THREE.Vector2(...p)), 32).rotateX(Math.PI / 2), mats.dark, stamp).position.z = 24;
  mesh(plank(150, 74, 9, 8).translate(0, 0, 9), mats.tin, inkPad);
  mesh(plank(134, 58, 3, 5).translate(0, 0, 11), mats.red, inkPad);
  inkPad.position.z = -DEEP;
  world.add(stamp, inkPad);

  // ---------------------------------------------------------------- the thread

  const P = Array.from({ length: NODES }, () => new THREE.Vector3()), O = P.map(p => p.clone()), mid = NODES >> 1;
  const A = new THREE.Vector3(), Z = new THREE.Vector3();
  const rope = { shown: false, broken: false, slack: 1.06, calm: 0 };
  const RINGS = 48, SIDES = 7;
  const halves = [0, 1].map(() => {
    const g = new THREE.BufferGeometry(), index = [];
    g.setAttribute("position", new THREE.BufferAttribute(new Float32Array(RINGS * SIDES * 3), 3).setUsage(THREE.DynamicDrawUsage));
    g.setAttribute("normal", new THREE.BufferAttribute(new Float32Array(RINGS * SIDES * 3), 3).setUsage(THREE.DynamicDrawUsage));
    for (let i = 0; i < RINGS - 1; i++) for (let j = 0; j < SIDES; j++) {
      const a = i * SIDES + j, b = i * SIDES + (j + 1) % SIDES;
      index.push(a, b, a + SIDES, b, b + SIDES, a + SIDES);
    }
    g.setIndex(index);
    const m = mesh(g, mats.thread);
    m.frustumCulled = false;
    return m;
  });
  let boxes = [];
  const floor = p => boxes.some(b => p.x > b.l && p.x < b.r && -p.y > b.t && -p.y < b.b) ? 1.8 : 1.8 - DEEP;

  /** Lays the thread loosely between its two ends. */
  function lay() {
    const side = new THREE.Vector3(Z.y - A.y, A.x - Z.x, 0).normalize(), len = A.distanceTo(Z), bow = Math.min(26, len * 0.12);
    P.forEach((p, i) => {
      const u = i / (NODES - 1);
      p.lerpVectors(A, Z, u).addScaledVector(side, Math.sin(u * Math.PI * 2) * bow * 0.6 + Math.sin(u * Math.PI) * bow);
      O[i].copy(p);
    });
    rope.broken = false; rope.slack = 1.06; rope.pull = false; rope.calm = 0;
  }
  function snap() {
    if (rope.broken || !rope.shown) return;
    rope.broken = true; rope.calm = 0; rope.pull = false;
    P.forEach((p, i) => {                                                     // both ends spring back the way they were pulled
      const home = i <= mid ? A : Z, far = i <= mid ? i / mid : (NODES - 1 - i) / (NODES - 2 - mid), kick = 0.9 * far;
      const dir = home.clone().sub(p).normalize();
      O[i].copy(p).addScaledVector(dir, -kick).add(new THREE.Vector3(Math.sin(i * 0.9) * 1.2 * far, Math.cos(i * 0.55) * 2.6 * far, -3 * far));
    });
  }
  const v = new THREE.Vector3();
  function swing() {                                                          // one 1/120 s step; returns how much still moves
    const seg = A.distanceTo(Z) * rope.slack / (NODES - 1);
    let most = 0;
    if (rope.pull) rope.slack += (0.992 - rope.slack) * 0.12;
    if (rope.broken) rope.slack += (0.84 - rope.slack) * 0.03;
    for (let i = 0; i < NODES; i++) {
      const p = P[i], low = p.z < floor(p) + 0.4;
      v.subVectors(p, O[i]).multiplyScalar(low ? 0.9 : rope.broken ? 0.95 : 0.985);
      most = Math.max(most, Math.abs(v.x) + Math.abs(v.y));   // read it here: v is used again below
      O[i].copy(p);
      p.add(v);
      p.z -= 0.09;
      if (rope.pull && !rope.broken && rope.slack < 1.004) p.lerp(v.lerpVectors(A, Z, i / (NODES - 1)), 0.045);      // taut
    }
    for (let k = 0; k < 14; k++) {
      P[0].copy(A); P[NODES - 1].copy(Z);
      for (let i = 0; i < NODES - 1; i++) {
        if (rope.broken && i === mid) continue;
        v.subVectors(P[i + 1], P[i]);
        const len = v.length() || 1, want = seg;
        if (rope.broken && len < want) continue;
        v.multiplyScalar((len - want) / len * 0.5);
        if (i > 0) P[i].add(v);
        if (i < NODES - 2) P[i + 1].sub(v);
      }
    }
    P[0].copy(A); P[NODES - 1].copy(Z);
    for (let i = 1; i < NODES - 1; i++) {
      P[i].z = Math.max(P[i].z, floor(P[i]));
      if (small) P[i].x = clamp(P[i].x, 2, A.x + 9);                          // stay in the left gutter, off the tiles
    }
    return most;
  }
  const curvePoint = new THREE.Vector3(), tan = new THREE.Vector3(), nor = new THREE.Vector3(), bin = new THREE.Vector3(), UP = new THREE.Vector3(0, 0, 1);
  function skinThread() {
    halves.forEach((m, h) => {
      m.visible = rope.shown;
      if (!rope.shown) return;
      const from = h ? (rope.broken ? mid + 1 : mid) : 0, to = h ? NODES - 1 : mid, curve = new THREE.CatmullRomCurve3(P.slice(from, to + 1));
      const pos = m.geometry.attributes.position, nrm = m.geometry.attributes.normal;
      for (let i = 0; i < RINGS; i++) {
        const u = i / (RINGS - 1);
        curve.getPoint(u, curvePoint); curve.getTangent(u, tan);
        nor.crossVectors(UP, tan).normalize(); bin.crossVectors(tan, nor);
        const r = rope.broken && ((h === 0 && i === RINGS - 1) || (h === 1 && i === 0)) ? 0.5 : 1.75;
        for (let j = 0; j < SIDES; j++) {
          const a = j / SIDES * Math.PI * 2, x = Math.cos(a), y = Math.sin(a), n = i * SIDES + j;
          nrm.setXYZ(n, nor.x * x + bin.x * y, nor.y * x + bin.y * y, nor.z * x + bin.z * y);
          pos.setXYZ(n, curvePoint.x + nrm.getX(n) * r, curvePoint.y + nrm.getY(n) * r, curvePoint.z + nrm.getZ(n) * r);
        }
      }
      pos.needsUpdate = nrm.needsUpdate = true;
    });
  }

  // ---------------------------------------------------------------- layout: measure the page, put things under it

  let W = 0, H = 0, ox = 0, oy = 0, box = null, target = null, small = false, slipAt = { x: 0, y: 0 }, hitAt = new THREE.Vector3(), rest = new THREE.Vector3();
  const rectIn = el => {                                                      // layout position, untouched by our own transforms
    let x = 0, y = 0, e = el;
    while (e && e !== bench) { x += e.offsetLeft; y += e.offsetTop; e = e.offsetParent; }
    return { l: x, t: y, w: el.offsetWidth, h: el.offsetHeight, r: x + el.offsetWidth, b: y + el.offsetHeight };
  };
  function layout() {
    let fresh = false;
    const w = bench.clientWidth, h = Math.ceil((bench.clientHeight + 40) / 120) * 120;      // in steps, so a longer verdict does not rebuild it
    if (!w || !h) return;
    small = desk.dataset.stacked === "yes";
    box = rectIn(desk);
    const ratio = Math.min(devicePixelRatio || 1, 2);
    if (w !== W || h !== H || ratio !== renderer.getPixelRatio()) {
      W = w; H = h; fresh = true;
      renderer.setPixelRatio(ratio);
      renderer.setSize(W, H);
      over.width = under.width; over.height = under.height;
      over.style.width = W + "px"; over.style.height = H + "px";
      baize.scale.set(W * 1.4, H * 1.4, 1);
      baize.position.set(W / 2, -H / 2, -DEEP);
      const half = Math.max(W, H) / 2 + 60, s = sun.shadow.camera;
      sun.target.position.set(W / 2, -H / 2, 0);
      sun.position.set(W / 2 - 620, -H / 2 + 780, 1300);
      s.left = -half; s.right = half; s.top = half; s.bottom = -half; s.near = 300; s.far = 3000;
      s.updateProjectionMatrix();
    }
    over.style.left = -box.l + "px"; over.style.top = -box.t + "px";
    ox = W / 2; oy = small ? box.t + slip.offsetHeight + 500 : box.t + 760;
    const near = 200, k = near / D;
    camera.projectionMatrix.makePerspective(-ox * k, (W - ox) * k, oy * k, -(H - oy) * k, near, D + 200);
    camera.projectionMatrixInverse.copy(camera.projectionMatrix).invert();
    camera.position.set(ox, -oy, D);
    desk.style.perspective = D + "px";
    desk.style.perspectiveOrigin = ox - box.l + "px " + (oy - box.t) + "px";

    const s = rectIn(slip), d = rectIn(sheet);
    boxes = [s, d];
    slipPad.fit(s.w, s.h); sheetPad.fit(d.w, d.h);
    slipAt = { x: s.l + s.w / 2, y: -s.t - s.h / 2 };
    sheetPad.g.position.set(d.l + d.w / 2, -d.t - d.h / 2, 0);
    const q = rectIn(document.getElementById("quote"));
    eyelet.position.set(17 - s.w / 2, s.h / 2 - (q.t - s.t) - 14, 1);
    A.set(s.l + 17, -(q.t + 14), 3);
    const ink = rectIn(document.getElementById("inked"));
    hitAt.set(ink.l + ink.w / 2, -(ink.t + ink.h / 2), 0);

    for (const t of tiles) {
      const r = rectIn(t.el), size = r.w + "x" + r.h + (t.el.getAttribute("aria-disabled") === "true" ? "-" : "+");
      t.x = r.l + r.w / 2; t.y = r.t + r.h / 2;
      if (size !== t.size) {
        t.size = size; t.off = size.endsWith("-");
        t.m.geometry.dispose();
        t.m.geometry = plank(r.w, r.h, t.off ? 5 : DEEP, 6).translate(0, 0, t.off ? 5 - DEEP : 0);
        skin(t);
      }
      seat(t);
    }
    const p = rectIn(pad), was = rest.clone();
    inkPad.visible = !small;
    inkPad.position.set(p.l + p.w / 2, -(p.t + 58), -DEEP);
    rest.set(p.l + p.w / 2, -(p.t + 58), 11 - DEEP);
    if (small) rest.set(s.r + 160, -s.t + 60, 260);
    if (!fly.on || was.equals(stamp.position)) { stamp.position.copy(rest); stamp.rotation.z = small ? 0 : 0.12; }
    stamp.visible = !small || fly.on;
    aim();
    if (fresh) render(); else draw();                                         // a new size clears the canvas, so paint it before the page does
  }
  function seat(t) { t.m.position.set(t.x + t.dx, -(t.y + t.dy), t.dz); }

  /** Where the pin goes: beside the sentence, or at the edge of the sheet when that sentence is scrolled away. */
  function aim() {
    rope.shown = !!target && rope.want;
    pin.visible = rope.shown;
    if (!rope.shown) return;
    const base = bench.getBoundingClientRect(), v = text.getBoundingClientRect(), r = target.getClientRects()[0] || v, d = boxes[1];
    const y = clamp(r.top + r.height / 2, v.top + 10, v.bottom - 10) - base.top, x = small ? d.l + 17 : d.r - 30;
    const moved = Math.hypot(Z.x - x, Z.y + y);
    Z.set(x, -y, 3);
    pin.position.set(x, -y, 0);
    if (moved > 1 || Math.abs(P[0].x - A.x) + Math.abs(P[0].y - A.y) > 1) {
      if (rope.broken) { lay(); rope.broken = true; rope.slack = 0.86; }                          // keep it broken, only move it along
      else { if (moved > 60 || !P[0].x) lay(); rope.pull = true; }
      rope.calm = 0;
      wake();
    }
  }
  function settle(steps) { for (let i = 0; i < steps; i++) swing(); }

  // ---------------------------------------------------------------- motion

  const fly = { on: false, t: 0, from: new THREE.Vector3(), turn: 0, hit: false, done: null };
  const body = { z: 0, rx: 0, ry: 0, rz: 0, vz: 0, vrx: 0, vry: 0, vrz: 0 };
  let raf = 0, last = 0, left = 0, shown = true, live = true;

  function land() {
    fly.hit = true;
    snap();
    const side = clamp((hitAt.x - slipAt.x) / 200, -1, 1);
    body.vz = -150; body.vry = side * 0.9; body.vrx = 0.55; body.vrz = -0.5 * side;
    if (fly.done) { fly.done(); fly.done = null; }
  }
  function moveStamp(dt) {
    fly.t += dt;
    const DOWN = 0.3, HOLD = 0.36, HOME = 0.86, t = fly.t, tilt = 9 * Math.PI / 180;
    if (t < DOWN) {
      const u = t / DOWN, a = inOut(clamp(u / 0.8, 0, 1));
      stamp.position.lerpVectors(fly.from, hitAt, a);
      stamp.position.z = u < 0.62 ? THREE.MathUtils.lerp(fly.from.z, 150, out3(u / 0.62)) : 150 * (1 - Math.pow((u - 0.62) / 0.38, 2));
      stamp.rotation.z = THREE.MathUtils.lerp(fly.turn, tilt, a);
    } else if (t < HOLD) { if (!fly.hit) land(); stamp.position.copy(hitAt); stamp.rotation.z = tilt; }
    else if (t < HOME) {
      if (!fly.hit) land();
      const u = (t - HOLD) / (HOME - HOLD), a = inOut(clamp((u - 0.12) / 0.88, 0, 1));
      stamp.position.lerpVectors(hitAt, rest, a);
      stamp.position.z = THREE.MathUtils.lerp(0, rest.z, a) + Math.sin(Math.PI * Math.pow(u, 0.7)) * 105;
      stamp.rotation.z = THREE.MathUtils.lerp(tilt, small ? 0 : 0.12, a);
    } else { if (!fly.hit) land(); fly.on = false; stamp.position.copy(rest); stamp.rotation.z = small ? 0 : 0.12; stamp.visible = !small; }
  }
  function moveSlip(dt) {
    let busy = false;
    for (const [k, stiff, damp, still] of [["z", 420, 24, 0.05], ["rx", 300, 15, 0.0004], ["ry", 300, 15, 0.0004], ["rz", 300, 15, 0.0004]]) {
      const vk = "v" + k;
      body[vk] += (-body[k] * stiff - body[vk] * damp) * dt;
      body[k] += body[vk] * dt;
      if (Math.abs(body[k]) < still && Math.abs(body[vk]) < still * 20) body[k] = body[vk] = 0; else busy = true;
    }
    return busy;
  }
  function placeSlip() {
    slipPad.g.position.set(slipAt.x, slipAt.y, body.z);
    slipPad.g.rotation.set(body.rx, body.ry, body.rz);
    const flat = !body.z && !body.rx && !body.ry && !body.rz;
    slip.style.transform = flat ? "" : "translateZ(" + body.z.toFixed(2) + "px) rotateX(" + -body.rx + "rad) rotateY(" + body.ry + "rad) rotateZ(" + -body.rz + "rad)";
  }

  function frame(now) {
    raf = 0;
    if (!live) return;
    const real = Math.max(0.001, (now - last) / 1000), dt = Math.min(real, 0.034);   // springs need short steps; the stamp keeps real time
    last = now;
    let busy = false;
    if (fly.on) { moveStamp(Math.min(real, 0.12)); busy = true; }
    if (moveSlip(dt)) busy = true;
    if (rope.shown && rope.calm < 40) {
      for (left += dt; left > 1 / 120; left -= 1 / 120) rope.calm = swing() < 0.03 ? rope.calm + 1 : 0;
      busy = true;
    }
    render();
    if (busy && shown) raf = requestAnimationFrame(frame);
  }
  const wake = () => { if (!raf && shown && live) { last = performance.now(); raf = requestAnimationFrame(frame); } };
  const draw = wake;                                                          // one frame, or more if something is moving

  let dirty = false;
  function render() {
    if (!W) return;
    placeSlip();
    skinThread();
    const high = [fly.on ? stamp : null, ...tiles.filter(t => t.dz > 1).map(t => t.m)].filter(Boolean);
    if (high.length) {                                                        // things held above the paper go on a second canvas, in front of the text
      const keep = world.children.map(c => c.visible);
      world.children.forEach(c => { c.visible = high.includes(c); });
      renderer.render(scene, camera);
      front.clearRect(0, 0, over.width, over.height);
      front.drawImage(under, 0, 0);
      world.children.forEach((c, i) => { c.visible = keep[i]; });
      dirty = true;
    } else if (dirty) { front.clearRect(0, 0, over.width, over.height); dirty = false; }
    // On the main canvas those things leave only their shadow. Lifted tiles use their own material so the others stay visible.
    if (fly.on) for (const m of [mats.wood, mats.dark]) { m.colorWrite = false; m.depthWrite = false; }
    const swap = high.filter(m => m !== stamp).map(m => { const was = m.material; m.material = shade; return [m, was]; });
    if (fly.on) stamp.children[0].material = shade;
    renderer.shadowMap.needsUpdate = true;
    renderer.render(scene, camera);
    for (const m of [mats.wood, mats.dark]) { m.colorWrite = true; m.depthWrite = true; }
    stamp.children[0].material = mats.red;
    swap.forEach(([m, was]) => { m.material = was; });
  }
  const shade = new THREE.MeshBasicMaterial({ colorWrite: false, depthWrite: false });

  // ---------------------------------------------------------------- what the page can ask for

  function verdict({ state, target: to, stamp: bang, onHit }) {
    if (fly.done) fly.done = null;
    const changed = to !== target;
    target = to; rope.want = state !== "none";
    if (state !== "stop") rope.pull = true;
    layout();
    if (!rope.shown) { rope.broken = false; if (onHit) onHit(); draw(); return; }
    if (rope.broken || changed) lay();
    rope.pull = true;
    if (calm() || !shown) {
      fly.on = false; stamp.position.copy(rest); stamp.visible = !small;
      settle(160);
      if (state === "stop") { snap(); settle(240); }
      Object.keys(body).forEach(k => { body[k] = 0; });
      rope.calm = 99;
      if (onHit) onHit();
      render();
      return;
    }
    if (state === "stop" && bang) {
      fly.from.copy(stamp.position); fly.turn = stamp.rotation.z; fly.t = 0; fly.on = true; fly.hit = false; fly.done = onHit;
      stamp.visible = true;
    } else {
      if (state === "stop") snap();
      else P.forEach((p, i) => { O[i].y = p.y - Math.sin(i / (NODES - 1) * Math.PI) * 2.6; });   // pulled taut, it hums for a moment
      if (onHit) onHit();
    }
    wake();
  }

  /** Moves a tile. Returns where its text must go, so that the lifted tile stays under the pointer. */
  function tile(i, x, y, z) {
    const t = tiles[i], k = (D - z) / D;
    t.dx = (t.x + x - ox) * k + ox - t.x; t.dy = (t.y + y - oy) * k + oy - t.y; t.dz = z;
    seat(t);
    draw();
    return [t.dx, t.dy];
  }

  const sizes = new ResizeObserver(() => layout());
  for (const e of [bench, slip, sheet, ...at.tiles]) sizes.observe(e);
  const onScroll = () => { aim(); draw(); };
  text.addEventListener("scroll", onScroll, { passive: true });
  const seen = new IntersectionObserver(e => { shown = e[e.length - 1].isIntersecting; if (shown) wake(); });
  seen.observe(bench);
  function dispose() {
    if (!live) return;
    live = false;
    cancelAnimationFrame(raf);
    sizes.disconnect(); seen.disconnect();
    text.removeEventListener("scroll", onScroll);
    scene.traverse(o => { if (o.geometry) o.geometry.dispose(); });
    Object.values(mats).forEach(m => m.dispose());
    renderer.dispose();
    under.remove(); over.remove();
    slip.style.transform = desk.style.perspective = desk.style.perspectiveOrigin = "";
  }
  under.addEventListener("webglcontextlost", e => { e.preventDefault(); dispose(); opts.onLost(); });
  layout();
  return { layout, verdict, tile, dispose, render };
}
