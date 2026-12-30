// The field of answers: one block on the desk for every answer we tested.
// Low paper tile = right answer. Tall red block = wrong answer a reader would see. Frame with a small chip = held back.
// Blocks are full height and sit partly below the desk; standing up is only a move, so their edges never stretch.
import * as THREE from "/assets/vendor/three.module.min.js";

const TALL = 2.4, LOW = 0.16, SIZE = 0.84, FOV = 9;
const WHITE = new THREE.Color("#fbfdf8"), RED = new THREE.Color("#dd3a2c"), YELLOW = new THREE.Color("#f7e463");
const TILE = { h: LOW, s: 1, c: WHITE, f: 0 }, STAND = { h: TALL, s: 1, c: RED, f: 0 }, FIXED = { h: LOW, s: 1, c: YELLOW, f: 0 };
const HELD_WRONG = { h: 0.1, s: 0.52, c: RED, f: 1 }, HELD_RIGHT = { h: 0.1, s: 0.52, c: WHITE, f: 1 };
// Order inside a group: wrong ones first (at the back, so nothing hides), then right ones that were stopped, then the rest.
const ORDER = ["missed", "wrongAgain", "fixed", "heldWrong", "turnedWrong", "heldRight", "rightAgain", "right"];
const WITH = { right: TILE, rightAgain: TILE, fixed: FIXED, missed: STAND, wrongAgain: STAND, turnedWrong: STAND, heldWrong: HELD_WRONG, heldRight: HELD_RIGHT };
const isWrong = p => p === "heldWrong" || p === "fixed" || p === "wrongAgain" || p === "missed";
const isStopped = p => p !== "right" && p !== "missed";
const without = p => isWrong(p) ? STAND : TILE;
const out = t => 1 - Math.pow(1 - t, 4);

export function createField(host, o) {
  const n = o.answers.length, path = o.answers.map(a => a.path);
  let mode = o.mode, still = o.reducedMotion, groups = o.groups, layout = null;

  const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, powerPreference: "low-power" });
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = THREE.PCFSoftShadowMap;
  renderer.shadowMap.autoUpdate = false;
  const canvas = renderer.domElement;
  canvas.setAttribute("aria-hidden", "true");
  host.appendChild(canvas);
  const labels = div("labels"), tip = div("tip");
  labels.setAttribute("aria-hidden", "true");
  tip.hidden = true;
  host.append(labels, tip);
  function div(cls) { const e = document.createElement("div"); e.className = cls; return e; }

  // ---------------------------------------------------------------- the scene
  const scene = new THREE.Scene(), camera = new THREE.PerspectiveCamera(FOV, 1, 1, 1000);
  scene.add(new THREE.HemisphereLight(0xf4fbff, 0xc4d6cc, 1.75));
  const sun = new THREE.DirectionalLight(0xfff6e2, 1.55);
  sun.castShadow = true;
  sun.shadow.mapSize.set(2048, 2048);
  sun.shadow.bias = -0.0006;
  sun.shadow.normalBias = 0.03;
  sun.shadow.radius = 3;
  const fill = new THREE.DirectionalLight(0xffffff, 0.75);          // keeps the faces turned to the reader bright
  fill.position.set(0.3, 0.4, 1);
  scene.add(sun, sun.target, fill);

  const blockGeo = blockGeometry(), blockMat = new THREE.MeshLambertMaterial();
  const blocks = new THREE.InstancedMesh(blockGeo, blockMat, n);
  blocks.castShadow = blocks.receiveShadow = true;
  blocks.frustumCulled = false;
  blocks.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
  const stopped = path.map((p, i) => isStopped(p) ? i : -1).filter(i => i >= 0);
  const frameGeo = frameGeometry(0.47, 0.345), frameMat = new THREE.MeshBasicMaterial({ color: "#dbe8dd" });
  const frames = new THREE.InstancedMesh(frameGeo, frameMat, Math.max(1, stopped.length));
  frames.frustumCulled = false;
  const ringGeo = frameGeometry(0.62, 0.47), ringMat = new THREE.MeshBasicMaterial({ color: "#f7e463" });
  const ring = new THREE.Mesh(ringGeo, ringMat);
  ring.visible = false;
  // The desk top hides the part of each block that is below it, and catches the shadows.
  const planeGeo = new THREE.PlaneGeometry(400, 400).rotateX(-Math.PI / 2);
  const lidMat = new THREE.MeshBasicMaterial({ colorWrite: false }), lid = new THREE.Mesh(planeGeo, lidMat);
  lid.renderOrder = -2;
  const shadeMat = new THREE.ShadowMaterial({ opacity: 0.34 }), shade = new THREE.Mesh(planeGeo, shadeMat);
  shade.position.y = 0.012;
  shade.receiveShadow = true;
  const trayMat = new THREE.MeshBasicMaterial({ color: "#1b5142" }), lineMat = new THREE.LineBasicMaterial({ color: "#3d7765" });
  let trays = new THREE.Group();
  scene.add(lid, trays, shade, blocks, frames, ring);

  /** A block with softened edges, standing below y = 0 with its top at 0. */
  function blockGeometry() {
    const r = SIZE / 2 - 0.035, c = 0.06, s = new THREE.Shape();
    s.moveTo(-r + c, -r); s.lineTo(r - c, -r); s.quadraticCurveTo(r, -r, r, -r + c); s.lineTo(r, r - c); s.quadraticCurveTo(r, r, r - c, r);
    s.lineTo(-r + c, r); s.quadraticCurveTo(-r, r, -r, r - c); s.lineTo(-r, -r + c); s.quadraticCurveTo(-r, -r, -r + c, -r);
    return new THREE.ExtrudeGeometry(s, { depth: TALL, bevelThickness: 0.035, bevelSize: 0.035, bevelSegments: 2, curveSegments: 2 })
      .rotateX(-Math.PI / 2).translate(0, -TALL - 0.035, 0);
  }
  function frameGeometry(a, b) {
    const s = new THREE.Shape([[-a, -a], [a, -a], [a, a], [-a, a]].map(p => new THREE.Vector2(p[0], p[1])));
    s.holes.push(new THREE.Path([[-b, -b], [-b, b], [b, b], [b, -b]].map(p => new THREE.Vector2(p[0], p[1]))));
    return new THREE.ShapeGeometry(s).rotateX(-Math.PI / 2);
  }

  // ---------------------------------------------------------------- state of every block: x, z, height, size, colour, frame
  const K = 8, cur = new Float32Array(n * K), from = new Float32Array(n * K);
  const plan = new Array(n).fill(null);          // {start, segs: [{ms, to}], at}
  const homeX = new Float32Array(n), homeZ = new Float32Array(n), rank = new Float32Array(n);
  const m4 = new THREE.Matrix4(), col = new THREE.Color();

  function pose(i, look) { return [homeX[i], homeZ[i], look.h, look.s, look.c.r, look.c.g, look.c.b, look.f]; }
  function look(i) { return mode === "with" ? WITH[path[i]] : without(path[i]); }
  function put(i, to) { for (let k = 0; k < K; k++) cur[i * K + k] = to[k]; }
  function write(i) {
    const j = i * K, s = cur[j + 3];
    m4.makeScale(s, 1, s).setPosition(cur[j], cur[j + 2], cur[j + 1]);
    blocks.setMatrixAt(i, m4);
    blocks.setColorAt(i, col.setRGB(cur[j + 4], cur[j + 5], cur[j + 6]));
  }
  function writeFrames() {
    stopped.forEach((i, k) => {
      const j = i * K, f = cur[j + 7], s = f < 0.02 ? 0 : 0.8 + 0.2 * f;
      frames.setMatrixAt(k, m4.makeScale(s, 1, s).setPosition(cur[j], 0.03, cur[j + 1]));
    });
    frames.instanceMatrix.needsUpdate = true;
  }
  function animate(i, delay, segs) {
    if (still) { put(i, segs[segs.length - 1].to); plan[i] = null; return; }
    plan[i] = { start: performance.now() + delay, segs, at: 0 };
    from.set(cur.subarray(i * K, i * K + K), i * K);
  }

  // ---------------------------------------------------------------- where the groups go
  function arrange() {
    const narrow = host.clientWidth < 560, rowKeys = [...new Set(groups.map(g => g.row))], byRow = rowKeys[0] !== "" || groups.length === 0;
    const gapX = narrow ? 2 : 2.6, strip = narrow ? (byRow ? 9.4 : 9) : (byRow ? 6.6 : 4), rows = byRow
      ? rowKeys.map(k => groups.filter(g => g.row === k)) : narrow ? groups.map(g => [g]) : [groups];
    // Groups in rows are all ten wide, so the columns line up; a longer group is only deeper.
    const wide = g => byRow ? 10 : narrow ? 32 : Math.ceil(g.items.length / 28);
    const boxes = [];
    let z = 0, full = 0, columns = [];
    if (byRow) for (let c = 0; c < Math.max(...rows.map(r => r.length)); c++) columns.push(Math.max(...rows.map(r => r[c] ? wide(r[c]) : 0)));
    rows.forEach(r => {
      let x = 0, deep = 0;
      r.forEach((g, c) => {
        const w = wide(g), d = Math.ceil(g.items.length / w);
        boxes.push({ g, x, z, w, d });
        x += (byRow ? columns[c] : w) + gapX;
        deep = Math.max(deep, d);
      });
      full = Math.max(full, x - gapX);
      z += deep + strip;
    });
    const dx = full / 2, dz = z / 2;
    boxes.forEach(b => {
      b.x -= dx; b.z -= dz;
      b.sorted = b.g.items.slice().sort((p, q) => ORDER.indexOf(path[p]) - ORDER.indexOf(path[q]) || p - q);
      b.sorted.forEach((i, k) => {
        homeX[i] = b.x + (k % b.w) + 0.5;
        homeZ[i] = b.z + Math.floor(k / b.w) + 0.5;
      });
    });
    for (let i = 0; i < n; i++) rank[i] = Math.hypot((homeX[i] + dx) / full, (homeZ[i] + dz) / z * 0.7);
    layout = { boxes, w: full, d: z, narrow };

    scene.remove(trays);
    trays.children.forEach(t => t.geometry.dispose());
    trays = new THREE.Group();
    boxes.forEach(b => {
      const pad = 0.35, last = b.sorted.length % b.w, w = b.w + pad * 2, d = b.d + pad * 2;
      const g = new THREE.PlaneGeometry(w, d).rotateX(-Math.PI / 2), t = new THREE.Mesh(g, trayMat);
      t.position.set(b.x + b.w / 2, 0.006, b.z + b.d / 2);
      const e = new THREE.LineSegments(new THREE.EdgesGeometry(g), lineMat);
      e.position.copy(t.position).setY(0.02);
      trays.add(t, e);
    });
    scene.add(trays);
    const far = Math.max(full, z) * 0.75;
    sun.position.set(-far * 0.85, far * 1.3, -far * 0.5);
    Object.assign(sun.shadow.camera, { left: -far, right: far, top: far, bottom: -far, near: 1, far: far * 4 });
    sun.shadow.camera.updateProjectionMatrix();

    labels.replaceChildren(...boxes.map(b => {
      const e = document.createElement("p"), name = document.createElement("b"), sub = document.createElement("span");
      name.textContent = b.g.name;
      e.append(name, sub);
      b.label = e; b.sub = sub;
      return e;
    }));
    writeLabels();
  }
  function writeLabels() {
    layout.boxes.forEach(b => {
      const has = f => b.g.items.reduce((c, i) => c + (f(path[i]) ? 1 : 0), 0), all = b.g.items.length;
      const wrong = has(isWrong), still = has(p => WITH[p] === STAND), held = has(p => WITH[p].f === 1);
      const lead = b.g.sub ? b.g.sub + (layout.narrow || !b.g.row ? "\n" : ": ") : "";
      b.sub.textContent = lead + (mode === "without" ? wrong + (layout.narrow && b.g.row ? "/" : " of ") + all + " wrong" : still + " wrong" + (held ? ", " + held + " held" : ""));
      b.wide = b.label.offsetWidth;
    });
  }

  // ---------------------------------------------------------------- the camera: always fits the whole field
  const view = { az: 0, pol: 0.68, toAz: 0, toPol: 0.68 }, v = new THREE.Vector3();
  function home() { return host.clientWidth < 560 ? { az: 0, pol: 0.6 } : { az: 0, pol: 0.68 }; }
  function aim() {
    const w = host.clientWidth, h = host.clientHeight, L = layout, side = L.narrow ? 12 : 26, top = 18, foot = L.narrow ? 62 : 58;
    const pts = L.boxes.flatMap(b => [b.x - 0.4, b.x + b.w + 0.4].flatMap(x => [[x, 0, b.z - 0.4], [x, TALL, b.z], [x, 0, b.z + b.d + 0.4]]));
    let lo = 10, hi = 900, box;
    camera.aspect = w / h;
    camera.clearViewOffset();
    const at = dist => {
      camera.position.set(Math.sin(view.az) * Math.sin(view.pol) * dist, Math.cos(view.pol) * dist, Math.cos(view.az) * Math.sin(view.pol) * dist);
      camera.lookAt(0, 0, 0);
      camera.near = Math.max(1, dist * 0.6);            // far away with a long lens: keep the depth steps fine
      camera.updateMatrixWorld();
      camera.updateProjectionMatrix();
      box = [1e9, -1e9, 1e9, -1e9];
      pts.forEach(p => {
        v.set(...p).project(camera);
        const x = (v.x + 1) / 2 * w, y = (1 - v.y) / 2 * h;
        box = [Math.min(box[0], x), Math.max(box[1], x), Math.min(box[2], y), Math.max(box[3], y)];
      });
      return box[1] - box[0] <= w - side * 2 && box[3] - box[2] <= h - top - foot;
    };
    for (let k = 0; k < 22; k++) { const mid = (lo + hi) / 2; if (at(mid)) hi = mid; else lo = mid; }
    at(hi);
    camera.setViewOffset(w, h, (box[0] + box[1]) / 2 - w / 2, (box[2] + box[3]) / 2 - (top + (h - foot)) / 2, w, h);
    camera.updateMatrixWorld();
  }
  function onScreen(x, y, z) {
    v.set(x, y, z).project(camera);
    return [(v.x + 1) / 2 * host.clientWidth, (1 - v.y) / 2 * host.clientHeight];
  }
  function placeLabels() {
    layout.boxes.forEach(b => {
      const p = onScreen(b.x - 0.35, 0, b.z + b.d + 0.6), q = onScreen(b.x + b.w + 0.35, 0, b.z + b.d + 0.6);
      const down = Math.max(0, (q[1] - p[1]) * Math.min(1, b.wide / (q[0] - p[0])));   // stay below the edge when the desk is turned
      b.label.style.transform = "translate(" + Math.max(4, Math.min(p[0], host.clientWidth - b.wide - 8)).toFixed(1) + "px," + (p[1] + down).toFixed(1) + "px)";
    });
  }

  // ---------------------------------------------------------------- drawing, only while something moves
  let frame = 0, seen = true, gone = false, moved = true;
  function wake() { if (!frame && seen && !gone) frame = requestAnimationFrame(tick); }
  function tick(now) {
    frame = 0;
    if (gone) return;
    let busy = false;
    for (let i = 0; i < n; i++) {
      const p = plan[i];
      if (!p) continue;
      busy = moved = true;
      let t = now - p.start;
      if (t < 0) continue;
      while (p.at < p.segs.length && t >= p.segs[p.at].ms) {
        put(i, p.segs[p.at].to);
        from.set(p.segs[p.at].to, i * K);
        t -= p.segs[p.at].ms; p.start += p.segs[p.at].ms; p.at++;
      }
      if (p.at >= p.segs.length) plan[i] = null;
      else {
        const e = out(t / p.segs[p.at].ms), to = p.segs[p.at].to;
        for (let k = 0; k < K; k++) cur[i * K + k] = from[i * K + k] + (to[k] - from[i * K + k]) * e;
      }
      write(i);
    }
    const da = view.toAz - view.az, dp = view.toPol - view.pol;
    if (Math.abs(da) + Math.abs(dp) > 0.0005) { view.az += da * (still ? 1 : 0.22); view.pol += dp * (still ? 1 : 0.22); busy = true; }
    draw();
    if (busy) wake();
  }
  function draw() {
    if (moved) {
      blocks.instanceMatrix.needsUpdate = blocks.instanceColor.needsUpdate = renderer.shadowMap.needsUpdate = true;
      writeFrames();
      moved = false;
    }
    aim();
    placeLabels();
    placeTip();
    renderer.render(scene, camera);
  }
  /** Jumps every move to its end and draws once. Works even when the tab is hidden. */
  function finish() {
    plan.forEach((p, i) => { if (p) put(i, p.segs[p.segs.length - 1].to); plan[i] = null; });
    for (let i = 0; i < n; i++) write(i);
    view.az = view.toAz; view.pol = view.toPol;
    moved = true;
    draw();
  }

  // ---------------------------------------------------------------- the moment: stop, ask again, show what happened
  function setMode(next) {
    if (next === mode) return;
    mode = next;
    writeLabels();
    hide();
    for (let i = 0; i < n; i++) {
      if (path[i] === "right" || path[i] === "missed") continue;
      const wait = rank[i] * 260, end = pose(i, look(i));
      if (mode === "without") { animate(i, wait * 0.6, [{ ms: 420, to: end }]); continue; }
      const caught = pose(i, isWrong(path[i]) ? HELD_WRONG : HELD_RIGHT);
      if (look(i).f) animate(i, wait, [{ ms: 420, to: caught }]);
      else animate(i, wait, [{ ms: 420, to: caught }, { ms: 520 - wait, to: caught }, { ms: 460, to: end }]);
    }
    settle();
  }
  function setGroups(next) {
    groups = next;
    hide();
    arrange();
    for (let i = 0; i < n; i++) animate(i, rank[i] * 160, [{ ms: 620, to: pose(i, look(i)) }]);
    settle();
  }
  function settle() { if (still) finish(); else wake(); }

  // ---------------------------------------------------------------- pointing at a block
  let shownAt = -1, pinned = false;
  const ray = new THREE.Raycaster(), ndc = new THREE.Vector2(), cell = new THREE.Box3(), hit = new THREE.Vector3();
  function pick(e, slack) {
    const r = canvas.getBoundingClientRect();
    ray.setFromCamera(ndc.set((e.clientX - r.left) / r.width * 2 - 1, 1 - (e.clientY - r.top) / r.height * 2), camera);
    let best = -1, near = 1e9;
    for (let i = 0; i < n; i++) {
      const j = i * K, s = 0.5 + slack;
      cell.min.set(cur[j] - s, 0, cur[j + 1] - s);
      cell.max.set(cur[j] + s, Math.max(cur[j + 2], 0.1), cur[j + 1] + s);
      if (!ray.ray.intersectBox(cell, hit)) continue;
      const d = hit.distanceTo(ray.ray.origin) - (slack && path[i] !== "right" ? 1.5 : 0);   // a finger prefers the interesting blocks
      if (d < near) { near = d; best = i; }
    }
    return best;
  }
  function show(i, pin) {
    if (i === shownAt && pin === pinned) return;
    shownAt = i; pinned = pin;
    tip.replaceChildren(o.card(i));
    if (pin) {
      const x = document.createElement("button");
      x.type = "button";
      x.className = "tip-close";
      x.setAttribute("aria-label", "Close");
      x.innerHTML = '<svg class="ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18"/></svg>';   // fixed markup, no data
      x.addEventListener("click", () => { hide(); o.onClose(); });
      tip.append(x);
    }
    tip.hidden = false;
    tip.classList.toggle("pinned", pin);
    ring.visible = true;
    wake();
  }
  function hide() {
    if (shownAt < 0) return;
    shownAt = -1; pinned = false;
    tip.hidden = true;
    ring.visible = false;
    canvas.style.cursor = "";
    wake();
  }
  function placeTip() {
    if (shownAt < 0) return;
    const j = shownAt * K, w = host.clientWidth, h = host.clientHeight;
    ring.position.set(cur[j], 0.04, cur[j + 1]);
    const p = onScreen(cur[j], cur[j + 2], cur[j + 1]);
    if (w < 560) { tip.style.transform = ""; tip.classList.toggle("high", p[1] > h * 0.45); return; }   // the stylesheet docks it, clear of the block
    const tw = tip.offsetWidth, th = tip.offsetHeight;
    const x = p[0] + 22 + tw > w - 12 ? p[0] - 22 - tw : p[0] + 22, y = Math.min(Math.max(p[1] - th * 0.4, 12), h - th - 12);
    tip.style.transform = "translate(" + Math.max(12, x).toFixed(1) + "px," + y.toFixed(1) + "px)";
  }

  let down = null, dragging = false, queued = null;
  const clamp = (x, a, b) => Math.min(b, Math.max(a, x));
  const on = (t, e, f) => { t.addEventListener(e, f); undo.push(() => t.removeEventListener(e, f)); }, undo = [];
  on(canvas, "pointerdown", e => {
    if (down || e.button) return;
    down = { id: e.pointerId, x: e.clientX, y: e.clientY, az: view.toAz, pol: view.toPol };
    dragging = false;
  });
  on(canvas, "pointermove", e => {
    if (down && e.pointerId === down.id) {
      const x = e.clientX - down.x, y = e.clientY - down.y;
      if (!dragging && Math.hypot(x, y) > 6) { dragging = true; canvas.setPointerCapture(e.pointerId); canvas.style.cursor = "grabbing"; hide(); }
      if (dragging) {
        const b = home();
        view.toAz = clamp(down.az - x * 0.004, b.az - 0.45, b.az + 0.45);
        if (e.pointerType === "mouse") view.toPol = clamp(down.pol - y * 0.003, 0.35, 1.08);
        wake();
      }
      return;
    }
    if (e.pointerType !== "mouse") return;
    if (!queued) requestAnimationFrame(() => {
      const i = queued && !dragging && !gone ? pick(queued, 0) : -1;
      queued = null;
      if (dragging) return;
      canvas.style.cursor = i >= 0 ? "pointer" : "grab";
      if (i >= 0) show(i, false); else if (!pinned) hide();
    });
    queued = e;
  });
  on(canvas, "pointerup", e => {
    if (!down || e.pointerId !== down.id) return;
    const was = dragging;
    down = null; dragging = false;
    canvas.style.cursor = "";
    if (was) return;
    const i = pick(e, e.pointerType === "mouse" ? 0 : 0.6);
    if (i < 0) return hide();
    if (e.pointerType !== "mouse") return show(i, true);
    if (e.ctrlKey || e.metaKey) window.open(o.link(i), "_blank", "noopener"); else window.location.href = o.link(i);
  });
  on(canvas, "pointercancel", () => { down = null; dragging = false; });
  on(canvas, "pointerleave", () => { queued = null; if (!pinned && !down) hide(); });
  on(document, "keydown", e => { if (e.key === "Escape") hide(); });

  /** Moves to the next or previous wrong or stopped answer, in the order they lie on the desk. */
  let stepAt = -1;
  function step(by) {
    const list = layout.boxes.flatMap(b => b.sorted.filter(i => path[i] !== "right"));
    const now = list.indexOf(stepAt);
    const k = now < 0 ? (by > 0 ? 0 : list.length - 1) : (now + by + list.length) % list.length;
    stepAt = list[k];
    show(stepAt, true);
    o.onStep(k + 1, list.length, stepAt);
  }

  // ---------------------------------------------------------------- size, sleep, clean up
  let narrowWas = null;
  function resize() {
    const w = host.clientWidth, h = host.clientHeight;
    if (!w || !h || gone) return;
    renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
    renderer.setSize(w, h);
    if (narrowWas !== w < 560) {
      const first = narrowWas === null;
      narrowWas = w < 560;
      Object.assign(view, home(), { toAz: home().az, toPol: home().pol });
      arrange();
      for (let i = 0; i < n; i++) { put(i, pose(i, first && !still ? TILE : look(i))); plan[i] = null; write(i); }
      moved = true;
      // On arrival every block starts flat, then the wrong ones stand up.
      if (first) for (let i = 0; i < n; i++) if (look(i) !== TILE) animate(i, 250 + rank[i] * 350, [{ ms: 620, to: pose(i, look(i)) }]);
    }
    draw();
    wake();
  }
  const sizes = new ResizeObserver(resize);
  sizes.observe(host);
  const eyes = new IntersectionObserver(e => { seen = e[e.length - 1].isIntersecting; if (seen) wake(); });
  eyes.observe(host);
  on(canvas, "webglcontextlost", e => { e.preventDefault(); canvas.hidden = labels.hidden = true; hide(); o.onLost(); });
  on(canvas, "webglcontextrestored", () => { dispose(); });
  function dispose() {
    if (gone) return;
    gone = true;
    cancelAnimationFrame(frame);
    sizes.disconnect(); eyes.disconnect();
    undo.forEach(f => f());
    trays.children.forEach(t => t.geometry.dispose());
    [blockGeo, frameGeo, ringGeo, planeGeo, blockMat, frameMat, ringMat, lidMat, shadeMat, trayMat, lineMat, blocks, frames, renderer].forEach(x => x.dispose());
    canvas.remove(); labels.remove(); tip.remove();
  }
  const tally = test => { let c = 0; for (let i = 0; i < n; i++) if (test(i * K)) c++; return c; };
  resize();
  return {
    setMode, setGroups, step, resize, finish, dispose,
    setReducedMotion(x) { still = x; if (x) finish(); },
    /** What the blocks really look like now, counted from the drawn state, and the labels. For tests. */
    stats: () => ({ tall: tally(j => cur[j + 2] > 1), held: tally(j => cur[j + 7] > 0.5), yellow: tally(j => cur[j + 6] < 0.3 && cur[j + 5] > 0.5),
      low: tally(j => cur[j + 2] <= 1 && cur[j + 7] <= 0.5), calls: renderer.info.render.calls, triangles: renderer.info.render.triangles, labels: layout.boxes.map(b => b.g.name + " | " + b.sub.textContent) })
  };
}
