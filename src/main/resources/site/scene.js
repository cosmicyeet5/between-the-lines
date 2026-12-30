// The 3D desk: the real document as sheets of ledger paper on green baize. The page is complete without it.
// createDeskScene(host, {reducedMotion, onPage, onReady}) -> {setDocument, showResult, goToPage, pageCount, reset, resize, dispose}
// Everything on screen follows a target through a critically damped spring, so a new call can interrupt at any instant.
import * as THREE from "./vendor/three.module.min.js";

const { Vector3, Quaternion } = THREE;
const clamp = (v, a, b) => Math.min(b, Math.max(a, v)), lerp = (a, b, t) => a + (b - a) * t;
const smooth = t => { t = clamp(t, 0, 1); return t * t * (3 - 2 * t); };
const rad = d => d * Math.PI / 180;
/** Small repeatable "random" number in -1..1, so a sheet always lies the same way. */
const jitter = (i, k) => { const s = Math.sin(i * 127.1 + k * 311.7 + 11.3) * 43758.5453; return (s - Math.floor(s)) * 2 - 1; };

// Sheet: 1 wide, 1.6 tall (Indian legal paper). Page layout uses 1000 x 1600 units on the same shape.
const SH = 1.6, THICK = 0.004, PW = 1000, PH = 1600;
const LEFT = 104, RIGHT = 62, TOP = 132, BOTTOM = 96;
const INK = "#16241f", FAINT = "#5a6b63", PAPER = "#f7faf1", RULE = "#d3dfcd", MARGIN = "#a9c3b3";
const COLORS = {
  pass: { mark: 0xf7e463, edge: 0x12693a, ink: 0x12693a },
  stop: { mark: 0xf9c3b8, edge: 0xb8291f, ink: 0xb8291f },
  none: { mark: 0xf7e463, edge: 0xcdb93a, ink: 0x4b5d55 }
};
const FLAT = new Quaternion().setFromAxisAngle(new Vector3(1, 0, 0), -Math.PI / 2);
const UP = new Vector3(0, 1, 0), OUT = new Vector3(0, 0, 1);

// ------------------------------------------------------------------ page layout: real text, real line breaks
const DEVANAGARI = /[\u0900-\u097F]/;

/** 4,000 characters is 2 pages, 16,000 is 6 and 64,000 is 20, like the page counts on the site. */
function pagesFor(text) {
  const size = text.length * (DEVANAGARI.test(text) ? 1.12 : 1);
  return clamp(Math.round(2 * Math.pow(size / 4000, 0.83)), 1, 60);
}

function layoutText(text, family, ctx) {
  const deva = DEVANAGARI.test(text), cache = new Map(), width = PW - LEFT - RIGHT;
  const fontOf = (bold, size) => (bold ? 720 : 430) + " " + size + "px " + family;
  let font = "";
  const measure = (s, bold) => { // width at 100px; text scales in a straight line from there
    const key = (bold ? "b" : "r") + s;
    let w = cache.get(key);
    if (w === undefined) {
      const f = fontOf(bold, 100);
      if (f !== font) ctx.font = font = f;
      cache.set(key, w = ctx.measureText(s).width);
    }
    return w;
  };
  // paragraphs -> words with their place in the text
  const paras = [], block = /[^\n]+/g;
  let m, lastEnd = 0;
  while ((m = block.exec(text))) {
    if (!m[0].trim()) continue;
    const gap = /\n[^\S\n]*\n/.test(text.slice(lastEnd, m.index)) || !paras.length;
    lastEnd = m.index + m[0].length;
    const line = m[0].trim(), bold = line.length < 90 && !/[.?!:;,\u0964]$/.test(line);
    const words = [], re = /\S+/g;
    let w;
    while ((w = re.exec(m[0]))) words.push({ s: m.index + w.index, e: m.index + w.index + w[0].length, w: measure(w[0], bold) });
    paras.push({ words, bold, gap, title: bold && !paras.length });
  }
  const space = [measure(" ", false), measure(" ", true)];

  function flow(size) {
    const pitch = size * (deva ? 1.56 : 1.44), rows = Math.floor((PH - TOP - BOTTOM) / pitch), pages = [[]];
    let row = 0;
    const newPage = () => { pages.push([]); row = 0; };
    for (let p = 0; p < paras.length; p++) {
      const para = paras[p], k = size / 100 * (para.title ? 1.22 : 1), room = width / k, sp = space[para.bold ? 1 : 0], lines = [];
      let start = -1, end = 0, used = 0;
      for (const w of para.words) {
        if (w.w > room) { // one very long word: cut it where it fits
          if (start >= 0) lines.push([start, end]);
          let from = w.s, x = 0;
          for (let i = w.s; i < w.e;) {
            const step = text.codePointAt(i) > 0xffff ? 2 : 1, cw = measure(text.slice(i, i + step), para.bold);
            if (x + cw > room && i > from) { lines.push([from, i]); from = i; x = 0; }
            x += cw; i += step;
          }
          start = from; end = w.e; used = x;
        } else if (start < 0) { start = w.s; end = w.e; used = w.w; }
        else if (used + sp + w.w <= room) { used += sp + w.w; end = w.e; }
        else { lines.push([start, end]); start = w.s; end = w.e; used = w.w; }
      }
      if (start >= 0) lines.push([start, end]);
      if (row && para.gap) row += 0.5;
      const need = lines.length + (para.bold && p + 1 < paras.length ? 2.5 : 0);
      if (row && row + need > rows && lines.length <= Math.max(10, rows * 0.4)) newPage(); // break between paragraphs
      for (const [s, e] of lines) {
        if (row + 1 > rows) newPage();
        pages[pages.length - 1].push({ s, e, y: TOP + (row + 1) * pitch - pitch * 0.3, bold: para.bold, size: size * (para.title ? 1.22 : 1) });
        row++;
      }
      if (para.title) row += 0.25;
    }
    return { pages, size, pitch };
  }
  const want = pagesFor(text);
  let lo = 6, hi = 34;
  let best = flow(hi);
  if (best.pages.length > want) {
    for (let i = 0; i < 11; i++) {
      const mid = (lo + hi) / 2, f = flow(mid);
      if (f.pages.length <= want) { best = f; lo = mid; } else hi = mid;
    }
  }
  best.fontOf = fontOf;
  best.deva = deva;
  return best;
}

/** The lines (page, x, width, y) that a stretch of the text covers, also across a page break. */
function findRects(text, sentence, layout, ctx) {
  if (!sentence) return [];
  let s = text.indexOf(sentence), e = s + sentence.length;
  if (s < 0) { // same words, other spacing
    const parts = sentence.trim().split(/\s+/).map(w => w.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"));
    const m = parts[0] ? new RegExp(parts.join("\\s+")).exec(text) : null;
    if (!m) return [];
    s = m.index; e = s + m[0].length;
  }
  const out = [];
  layout.pages.forEach((lines, page) => {
    for (const l of lines) {
      const a = Math.max(s, l.s), b = Math.min(e, l.e);
      if (a >= b) continue;
      ctx.font = layout.fontOf(l.bold, l.size);
      const x0 = ctx.measureText(text.slice(l.s, a)).width, x1 = ctx.measureText(text.slice(l.s, b)).width;
      out.push({ page, x: LEFT + x0 - 5, w: x1 - x0 + 10, y: l.y, size: l.size });
    }
  });
  return out;
}

function drawPage(cv, doc, page, w) {
  const h = Math.round(w * SH), k = w / PW;
  if (cv.width !== w || cv.height !== h) { cv.width = w; cv.height = h; }
  const c = cv.getContext("2d", { alpha: false }), L = doc.layout;
  c.setTransform(k, 0, 0, k, 0, 0);
  c.fillStyle = PAPER; c.fillRect(0, 0, PW, PH);
  const line = (x, y, x2, y2, col, t) => { c.strokeStyle = col; c.lineWidth = t; c.beginPath(); c.moveTo(x, y); c.lineTo(x2, y2); c.stroke(); };
  // ruled lines follow the text, then carry on down the empty part of the sheet
  const lines = page >= 0 ? L.pages[page] : [], pitch = L.pitch, thin = Math.max(1.3, 0.9 / k), low = L.pitch * 0.3;
  let y = TOP;
  for (const l of lines) line(0, y = l.y + low, PW, y, RULE, thin);
  for (y += pitch; y < PH - BOTTOM + pitch * 0.4; y += pitch) line(0, y, PW, y, RULE, thin);
  line(LEFT - 26, 0, LEFT - 26, PH, MARGIN, thin); line(LEFT - 19, 0, LEFT - 19, PH, MARGIN, thin);
  line(0, TOP - 34, PW, TOP - 34, MARGIN, thin * 1.2);
  if ("lang" in c && doc.lang) c.lang = doc.lang;
  if ("textRendering" in c) c.textRendering = "optimizeLegibility";
  c.textBaseline = "alphabetic";
  if (page >= 0) {
    c.fillStyle = FAINT; c.font = "560 21px " + doc.family;
    if (doc.title) c.fillText(doc.title, LEFT, TOP - 58, 640);
    c.textAlign = "right"; c.fillText((page + 1) + " / " + L.pages.length, PW - RIGHT, TOP - 58); c.textAlign = "left";
  }
  c.fillStyle = INK;
  let font = "";
  for (const l of lines) {
    const f = L.fontOf(l.bold, l.size);
    if (f !== font) c.font = font = f;
    c.fillText(doc.text.slice(l.s, l.e), LEFT, l.y);
  }
  // a cut edge: the paper is a hair darker where it ends
  c.strokeStyle = "rgba(60,84,70,.28)"; c.lineWidth = Math.max(2, 1.2 / k); c.strokeRect(0, 0, PW, PH);
}

// ------------------------------------------------------------------ shaders
/** Paper is never quite flat. uBend: x = both ends rise, y = lower right corner curls, z = flex across the middle. */
const BEND = `
uniform vec4 uBend;
float bendZ(vec2 p){vec2 q=p/vec2(.5,.8);float w=max(0.,q.x*.9-q.y-.75);return uBend.x*q.y*q.y+uBend.y*w*w+uBend.z*(1.-q.y*q.y)*(1.-q.x*q.x*.5);}
vec3 bendN(vec2 p){float e=.01;return normalize(vec3(bendZ(p-vec2(e,0.))-bendZ(p+vec2(e,0.)),bendZ(p-vec2(0.,e))-bendZ(p+vec2(0.,e)),2.*e));}
`;
/** Soft shadows that are sharp where paper touches and blur with distance (blocker search, then a wide filter). */
const SOFT = `
uniform vec4 uSoft; uniform int uTaps;
vec2 disk(int i,float n,float a){float r=sqrt((float(i)+.5)/n),t=float(i)*2.39996323+a;return r*vec2(cos(t),sin(t));}
float getShadow(sampler2D m,vec2 size,float inten,float b,float r,vec4 sc){
  vec3 c=sc.xyz/sc.w,dx=dFdx(c),dy=dFdy(c);
  float det=dx.x*dy.y-dx.y*dy.x;
  vec2 g=abs(det)>1e-12?vec2(dy.y*dx.z-dx.y*dy.z,dx.x*dy.z-dy.x*dx.z)/det:vec2(0.);
  g=clamp(g,-3.,3.);
  if(c.x<0.||c.x>1.||c.y<0.||c.y>1.||c.z>1.)return 1.;
  float a=6.2831853*fract(52.9829189*fract(dot(gl_FragCoord.xy,vec2(.06711056,.00583715))));
  float z=c.z-uSoft.z,sum=0.,n=0.;
  for(int i=0;i<12;i++){vec2 o=disk(i,12.,a)*uSoft.x;float d=unpackRGBAToDepth(textureLod(m,c.xy+o,0.)),q=z+dot(g,o);if(d<q){sum+=q-d;n+=1.;}}
  if(n<.5)return 1.;
  float pen=clamp(sum/n*uSoft.y,uSoft.w,uSoft.x*1.15),lit=0.;
  for(int i=0;i<uTaps;i++){vec2 o=disk(i,float(uTaps),a)*pen;lit+=step(z+dot(g,o),unpackRGBAToDepth(textureLod(m,c.xy+o,0.)));}
  return mix(lit/float(uTaps),1.,smoothstep(.02,.22,sum/n)*.5); // high above the desk, light also comes in from the sides
}
`;
/** The reading light: a strip that crosses the desk; everything else dims a little while it is on. */
const SCAN = `
uniform vec4 uScan; varying vec3 vWorld;
float scanAt(){return vWorld.x+vWorld.z*.16-uScan.x;}
`;
function softShadows(src) {
  const chunk = THREE.ShaderChunk.shadowmap_pars_fragment, from = chunk.indexOf("float getShadow("), to = chunk.indexOf("vec2 cubeToUV");
  return src.replace("#include <shadowmap_pars_fragment>", chunk.slice(0, from) + SOFT + chunk.slice(to));
}

function paperMaterials(shared) {
  const bend = { value: new THREE.Vector4() };
  const mat = new THREE.MeshLambertMaterial({ map: shared.blank });
  mat.onBeforeCompile = s => {
    Object.assign(s.uniforms, shared.uniforms, { uBend: bend });
    s.vertexShader = s.vertexShader.replace("#include <common>", "#include <common>\n" + BEND + "varying vec3 vWorld;")
      .replace("#include <beginnormal_vertex>", "#include <beginnormal_vertex>\nif(abs(normal.z)>.5)objectNormal=bendN(position.xy)*sign(normal.z);")
      .replace("#include <begin_vertex>", "vec3 transformed=vec3(position);transformed.z+=bendZ(position.xy);")
      .replace("#include <worldpos_vertex>", "#include <worldpos_vertex>\nvWorld=(modelMatrix*vec4(transformed,1.)).xyz;");
    s.fragmentShader = softShadows(s.fragmentShader).replace("#include <common>", "#include <common>\n" + SCAN)
      .replace("#include <map_fragment>", "diffuseColor*=texture2D(map,vMapUv,-.6);")
      .replace("#include <opaque_fragment>", `
        float d=scanAt(),band=exp(-d*d*60.)*uScan.y;
        outgoingLight*=mix(1.,.80,uScan.z*(1.-band));
        outgoingLight*=mix(vec3(1.),vec3(1.05,1.02,.62),band*.55);
        outgoingLight*=mix(vec3(1.),vec3(.93,.72,.1),uScan.y*smoothstep(.0075,.004,abs(d)));
        #include <opaque_fragment>`);
  };
  mat.customProgramCacheKey = () => "btl-paper";
  const depth = new THREE.MeshDepthMaterial({ depthPacking: THREE.RGBADepthPacking });
  depth.onBeforeCompile = s => {
    s.uniforms.uBend = bend;
    s.vertexShader = s.vertexShader.replace("#include <common>", "#include <common>\n" + BEND)
      .replace("#include <begin_vertex>", "vec3 transformed=vec3(position);transformed.z+=bendZ(position.xy);");
  };
  depth.customProgramCacheKey = () => "btl-paper-depth";
  return { mat, depth, bend: bend.value };
}

/** The desk draws only what differs from the page behind it: shadows, a pool of lamp light and the nap of the cloth. */
function deskMaterial(shared, felt) {
  const mat = new THREE.ShadowMaterial({ transparent: true, blending: THREE.NoBlending, depthWrite: true });
  mat.onBeforeCompile = s => {
    Object.assign(s.uniforms, shared.uniforms, { uFelt: { value: felt } });
    s.vertexShader = s.vertexShader.replace("#include <common>", "#include <common>\nvarying vec3 vWorld;")
      .replace("#include <worldpos_vertex>", "#include <worldpos_vertex>\nvWorld=worldPosition.xyz;");
    s.fragmentShader = softShadows(s.fragmentShader).replace("#include <common>", "#include <common>\nuniform sampler2D uFelt;\n" + SCAN)
      .replace("gl_FragColor = vec4( color, opacity * ( 1.0 - getShadowMask() ) );", `
        float r=length((vWorld.xz-vec2(-.1,.05))*vec2(.62,.8)),pool=smoothstep(1.35,.1,r);
        float nap=(texture2D(uFelt,vWorld.xz*1.7).r-.5)*pool;
        float d=scanAt(),band=exp(-d*d*60.)*uScan.y*pool;
        float up=clamp(pool*.20+nap*.55+band*.30,0.,1.);
        float dark=1.-(1.-.70*(1.-getShadowMask()))*(1.-uScan.z*.22*pool*(1.-band))*(1.-clamp(-nap*.5,0.,1.));
        up+=(fract(52.9829189*fract(dot(gl_FragCoord.xy,vec2(.06711056,.00583715))))-.5)*.014*step(.001,pool);up=max(up,0.);
        vec3 hi=vec3(.27,.53,.43),lo=vec3(.012,.065,.05);
        gl_FragColor=vec4(hi*up*(1.-dark)+lo*dark,1.-(1.-up)*(1.-dark));`)
      .replace("#include <tonemapping_fragment>", "").replace("#include <colorspace_fragment>", "").replace("#include <fog_fragment>", "");
  };
  mat.customProgramCacheKey = () => "btl-desk";
  return mat;
}

/** Highlighter: one quad per text line, all in one mesh, drawn left to right by uDraw. Multiplies, so the text stays black. */
const MARK_V = BEND + `
attribute vec4 aLine; varying vec4 vLine; varying vec2 vP;
void main(){vLine=aLine;vP=position.xy;vec3 p=position;p.z+=bendZ(p.xy);gl_Position=projectionMatrix*modelViewMatrix*vec4(p,1.);}`;
const NOISE = `
float hash(vec2 p){return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453);}
float noise(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),mix(hash(i+vec2(0,1)),hash(i+vec2(1,1)),f.x),f.y);}
`;
const MARK_F = NOISE + `
uniform vec3 uMark,uEdge; uniform float uDraw,uFade; varying vec4 vLine; varying vec2 vP;
void main(){
  // vLine: distance from the start of the whole stroke, from the start of this line, line length, height 0..1
  float px=fwidth(vP.x)+1e-5,py=fwidth(vLine.w)+1e-5;
  float wob=(noise(vec2(vP.x*22.,vP.y*7.))-.5)*.07;
  float tip=(uDraw-vLine.x)+(vLine.w-.5)*.012;
  float a=smoothstep(-px,px,tip)*smoothstep(-px,px,vLine.y-.002-.004*noise(vP*90.))*smoothstep(-px,px,vLine.z-vLine.y-.002-.004*noise(vP*80.));
  float body=smoothstep(.13+wob-py,.13+wob+py,vLine.w)*smoothstep(1.-py,1.-py*3.,vLine.w+wob*.5);
  float under=smoothstep(.0,py*1.5,vLine.w-.02-wob*.35)*smoothstep(.115+py,.115-py,vLine.w-wob*.35);
  float streak=.90+.10*noise(vec2(vP.x*5.,vP.y*420.));
  vec3 c=mix(vec3(1.),uMark,a*body*streak);
  c=mix(c,uEdge,a*under*.92);
  gl_FragColor=vec4(mix(vec3(1.),c,uFade),1.);
}`;
const INK_V = BEND + `
uniform vec4 uAt; uniform float uScale; varying vec2 vUv2;
void main(){vUv2=uv;vec2 q=position.xy*uScale;q=vec2(q.x*uAt.z-q.y*uAt.w,q.x*uAt.w+q.y*uAt.z)+uAt.xy;
  gl_Position=projectionMatrix*modelViewMatrix*vec4(q,position.z+bendZ(q),1.);}`;
const INK_F = NOISE + `
uniform sampler2D uTex; uniform vec3 uInk; uniform float uFade,uWet; varying vec2 vUv2;
void main(){
  float a=texture2D(uTex,vUv2,-.7).a;
  vec2 p=vUv2*vec2(2.8,1.);
  float press=noise(p*3.2+4.)*.6+noise(p*9.)*.4;                      // where the rubber pressed harder
  float grain=smoothstep(.10,.38,noise(p*74.)*.62+noise(p*31.)*.38+press*.22-.06); // ink that missed the paper
  a*=mix(.80,1.,smoothstep(.2,.6,press))*mix(.55,1.,grain);
  vec3 ink=mix(uInk,uInk*.72,uWet);
  gl_FragColor=vec4(mix(vec3(1.),ink,a*.93*uFade),1.);
}`;

// ------------------------------------------------------------------ small textures and the stamp itself
function feltTexture() {
  const n = 256, cv = document.createElement("canvas"); cv.width = cv.height = n;
  const c = cv.getContext("2d"); c.fillStyle = "#808080"; c.fillRect(0, 0, n, n); c.lineWidth = 1;
  for (let i = 0; i < 5200; i++) {
    const x = (jitter(i, 1) + 1) * n / 2, y = (jitter(i, 2) + 1) * n / 2, a = jitter(i, 3) * 3.1, l = 3 + 4 * Math.abs(jitter(i, 4));
    c.strokeStyle = i & 1 ? "rgba(255,255,255,.10)" : "rgba(0,0,0,.10)";
    for (const ox of [0, -n, n]) { c.beginPath(); c.moveTo(x + ox, y); c.lineTo(x + ox + Math.cos(a) * l, y + Math.sin(a) * l); c.stroke(); }
  }
  const t = new THREE.CanvasTexture(cv); t.wrapS = t.wrapT = THREE.RepeatWrapping; t.anisotropy = 4;
  return t;
}
const STAMP_W = 0.46, STAMP_H = 0.165;
function drawStamp(cv, word, family) {
  const w = cv.width = 768, h = cv.height = Math.round(w * STAMP_H / STAMP_W), c = cv.getContext("2d");
  const box = (i, r, t) => { c.lineWidth = t; c.beginPath(); if (c.roundRect) c.roundRect(i, i, w - 2 * i, h - 2 * i, r); else c.rect(i, i, w - 2 * i, h - 2 * i); c.stroke(); };
  c.clearRect(0, 0, w, h); c.strokeStyle = c.fillStyle = "#000";
  box(14, 26, 13); box(34, 14, 4);
  const s = String(word || "").toUpperCase();
  let size = 150;
  if ("letterSpacing" in c) c.letterSpacing = DEVANAGARI.test(s) ? "0px" : "5px";
  c.font = "800 " + size + "px " + family;
  size = Math.min(size, size * (w - 124) / Math.max(1, c.measureText(s).width));
  c.font = "800 " + size + "px " + family; c.textAlign = "center"; c.textBaseline = "alphabetic";
  const m = c.measureText(s);
  c.fillText(s, w / 2 + 2, h / 2 + (m.actualBoundingBoxAscent - m.actualBoundingBoxDescent) / 2);
}
function buildStamp() {
  const g = new THREE.Group(), own = [];
  const mesh = (geo, mat, z) => { const m = new THREE.Mesh(geo, mat); m.position.z = z; m.castShadow = true; g.add(m); own.push(geo, mat); return m; };
  const plate = (w, h, r, d, b) => {
    const s = new THREE.Shape(), x = w / 2 - b, y = h / 2 - b;
    s.moveTo(-x + r, -y); s.lineTo(x - r, -y); s.absarc(x - r, -y + r, r, -Math.PI / 2, 0); s.lineTo(x, y - r); s.absarc(x - r, y - r, r, 0, Math.PI / 2);
    s.lineTo(-x + r, y); s.absarc(-x + r, y - r, r, Math.PI / 2, Math.PI); s.lineTo(-x, -y + r); s.absarc(-x + r, -y + r, r, Math.PI, Math.PI * 1.5);
    return new THREE.ExtrudeGeometry(s, { depth: d, bevelThickness: b, bevelSize: b, bevelSegments: 3, curveSegments: 6 }).translate(0, 0, b);
  };
  const wood = o => new THREE.MeshPhongMaterial({ color: 0x5a3320, specular: 0x3a3029, shininess: 34, ...o });
  mesh(plate(STAMP_W - .01, STAMP_H - .01, .012, .012, .002), new THREE.MeshPhongMaterial({ color: 0x2b1714, specular: 0x222222, shininess: 12 }), 0);
  mesh(plate(STAMP_W + .02, STAMP_H + .02, .018, .034, .007), wood(), .015);
  const pts = [[0, .058], [.062, .058], [.064, .068], [.046, .082], [.030, .105], [.026, .14], [.031, .18], [.046, .225], [.060, .265], [.064, .30], [.058, .335], [.042, .362], [.02, .376], [0, .379]];
  const curve = new THREE.SplineCurve(pts.map(p => new THREE.Vector2(p[0], p[1])));
  mesh(new THREE.LatheGeometry(curve.getPoints(44).map(p => { p.x = Math.max(0, p.x); return p; }), 36).rotateX(Math.PI / 2), wood({ color: 0x64381f, specular: 0x6a5a4a, shininess: 60 }), 0);
  mesh(new THREE.CylinderGeometry(.0335, .0335, .014, 32).rotateX(Math.PI / 2), new THREE.MeshPhongMaterial({ color: 0xb08d3e, specular: 0xfff0c0, shininess: 90 }), .108);
  return { g, free: () => own.forEach(o => o.dispose()) };
}

// ------------------------------------------------------------------ a body that follows a target (critically damped, no bounce)
const tq = new Quaternion(), tv = new Vector3();
class Body {
  constructor() { this.p = new Vector3(); this.q = new Quaternion(); this.v = new Vector3(); this.r = new Vector3(); this.tp = new Vector3(); this.tq = new Quaternion(); this.w = 14; }
  aim(p, q, w) { this.tp.copy(p); this.tq.copy(q); if (w) this.w = w; }
  snap() { this.p.copy(this.tp); this.q.copy(this.tq); this.v.set(0, 0, 0); this.r.set(0, 0, 0); }
  step(dt) {
    const w = this.w, n = Math.ceil(dt / 0.005), h = dt / n;
    for (let i = 0; i < n; i++) {
      tv.subVectors(this.tp, this.p).multiplyScalar(w * w).addScaledVector(this.v, -2 * w);
      this.v.addScaledVector(tv, h); this.p.addScaledVector(this.v, h);
      tq.copy(this.q).invert().premultiply(this.tq); if (tq.w < 0) tq.set(-tq.x, -tq.y, -tq.z, -tq.w);
      const s = Math.hypot(tq.x, tq.y, tq.z), a = s > 1e-7 ? 2 * Math.atan2(s, tq.w) / s : 2;
      tv.set(tq.x, tq.y, tq.z).multiplyScalar(a * w * w).addScaledVector(this.r, -2 * w);
      this.r.addScaledVector(tv, h);
      const l = this.r.length() * h;
      if (l > 1e-9) this.q.premultiply(tq.setFromAxisAngle(tv.copy(this.r).normalize(), l)).normalize();
    }
    const still = this.p.distanceToSquared(this.tp) < 1e-8 && this.v.lengthSq() < 1e-6 && 1 - Math.abs(this.q.dot(this.tq)) < 1e-8 && this.r.lengthSq() < 1e-6;
    if (still) this.snap();
    return !still;
  }
}
class Spring {
  constructor(x = 0, w = 14) { this.x = this.t = x; this.v = 0; this.w = w; }
  snap() { this.x = this.t; this.v = 0; }
  step(dt) { // exact solution, any step size
    const w = this.w, d = this.x - this.t, c = this.v + w * d, e = Math.exp(-w * dt);
    this.x = this.t + (d + c * dt) * e; this.v = (this.v - w * c * dt) * e;
    if (Math.abs(this.x - this.t) < 1e-4 && Math.abs(this.v) < 1e-3) { this.snap(); return false; }
    return true;
  }
}

// ==================================================================
export function createDeskScene(host, options = {}) {
  const cv = document.createElement("canvas");
  const gl = cv.getContext("webgl2", { alpha: true, antialias: true, premultipliedAlpha: true, powerPreference: "high-performance" });
  if (!gl) throw new Error("WebGL is not available");
  const renderer = new THREE.WebGLRenderer({ canvas: cv, context: gl });
  renderer.setClearColor(0, 0);
  renderer.toneMapping = THREE.NoToneMapping; // film curves turn white paper grey; the lights are set so paper never clips
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = THREE.BasicShadowMap; // our own soft filter reads the plain depth map
  cv.setAttribute("aria-hidden", "true");
  cv.style.cssText = "display:block;position:absolute;inset:0;width:100%;height:100%;touch-action:pan-y;outline:none;-webkit-tap-highlight-color:transparent;user-select:none;-webkit-user-select:none";
  if (getComputedStyle(host).position === "static") host.style.position = "relative";
  host.appendChild(cv);

  const motion = matchMedia("(prefers-reduced-motion: reduce)"), coarse = matchMedia("(pointer: coarse)").matches;
  const calm = () => !!options.reducedMotion || motion.matches;
  const scene = new THREE.Scene(), camera = new THREE.PerspectiveCamera(27, 1, 0.2, 14);
  const uScan = new THREE.Vector4(-9, 0, 0, 0), HALF = 2.15, RANGE = 6.4;
  const shared = { blank: null, uniforms: { uScan: { value: uScan }, uTaps: { value: 16 }, uSoft: { value: new THREE.Vector4(.034, RANGE * .15 / (2 * HALF), .0022 / RANGE, .0007) } } };

  const key = new THREE.DirectionalLight(0xfffaf0, Math.PI * .80);
  key.position.set(-1.5, 3.25, 1.6); key.target.position.set(0, .35, -.05);
  key.castShadow = true;
  key.shadow.mapSize.setScalar(coarse ? 1024 : 2048);
  Object.assign(key.shadow.camera, { left: -HALF, right: HALF, top: HALF, bottom: -HALF, near: .4, far: .4 + RANGE });
  scene.add(key, key.target, new THREE.HemisphereLight(0xf6fbff, 0xd6e0d0, Math.PI * .345));

  const felt = feltTexture();
  const desk = new THREE.Mesh(new THREE.PlaneGeometry(14, 14).rotateX(-Math.PI / 2), deskMaterial(shared, felt));
  desk.receiveShadow = true; desk.renderOrder = -1; desk.position.y = -.004;
  scene.add(desk);

  const sheetGeo = new THREE.BoxGeometry(1, SH, THICK, 12, 20, 1);
  { // sides and back take the plain paper colour
    const uv = sheetGeo.attributes.uv, n = sheetGeo.attributes.normal;
    for (let i = 0; i < uv.count; i++) if (n.getZ(i) < .5) uv.setXY(i, .02, .985);
  }
  const stamp = buildStamp(), stampBody = new Body();
  scene.add(stamp.g);

  // ---- state
  let doc = null, sheets = [], front = -1, spread = 1, dead = false, lost = false, epoch = 0, ready = false;
  let maskNow = "", W = 0, H = 0, dpr = 1, reading = 600, hiW = 1024, ppu = 300;
  let raf = 0, last = 0, onScreen = true, steps = [], clock = 0, finish = null, end = 0, slow = 0, quality = 1, page = -1;
  let marks = [], stampScale = 1, stampOn = null, pending = Promise.resolve();
  const scan = { on: new Spring(0, 16), dim: new Spring(0, 12), from: 0, to: 0, t0: 0, dur: 0 };
  const home = { pos: new Vector3(), q: new Quaternion(), target: new Vector3(), right: new Vector3(), up: new Vector3(), dir: new Vector3() };
  const pivot = new Body();
  const orbit = { az: 0, el: 0, vaz: 0, vel: 0, drag: null }, par = { x: new Spring(0, 7), y: new Spring(0, 7) };
  const kept = [], scratch = document.createElement("canvas"), hi = [], stampTex = new THREE.CanvasTexture(document.createElement("canvas"));
  stampTex.anisotropy = 8; drawStamp(stampTex.image, "", "sans-serif"); // the size is fixed from the first upload on
  const inkGeo = new THREE.PlaneGeometry(STAMP_W, STAMP_H, 10, 4).translate(0, 0, THICK / 2 + .0012);

  // ---- textures: one scratch canvas, uploaded at once, so 20 pages never hold 20 canvases
  function newTexture() {
    const t = new THREE.Texture(scratch);
    t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = Math.min(8, renderer.capabilities.getMaxAnisotropy());
    return t;
  }
  function paint(tex, i, w) { drawPage(scratch, doc, i, w); tex.needsUpdate = true; renderer.initTexture(tex); }
  const lowWidth = () => Math.min(hiW, doc.layout.pages.length <= 3 ? 832 : doc.layout.pages.length <= 8 ? 576 : 416);
  function paintLow(s) { if (s.low && s.lowOk) return; if (!s.low) s.low = newTexture(); paint(s.low, s.i, lowWidth()); s.lowOk = true; if (!s.hi) s.mat.map = s.low; }
  /** The sharp copy for the sheet in front. Two are kept: the one coming and the one going. */
  function paintHigh(i) {
    let slot = hi.find(h => h.page === i && h.w === hiW);
    if (!slot) {
      slot = hi.find(h => h.page === i) || (hi.length < 2 ? null : hi.find(h => h.page !== front) || hi[0]);
      if (!slot) hi.push(slot = { tex: null, page: -1, w: 0 });
      const old = sheets[slot.page];
      if (old) { old.hi = false; if (old.lowOk) old.mat.map = old.low; else { old.mat.map = shared.blank; } }
      if (slot.w !== hiW && slot.tex) { slot.tex.dispose(); slot.tex = null; }
      if (!slot.tex) slot.tex = newTexture();
      paint(slot.tex, i, hiW); slot.page = i; slot.w = hiW;
    }
    sheets[i].hi = true; sheets[i].mat.map = slot.tex;
  }

  // ---- where things are
  const qy = new Quaternion(), qa = new Quaternion(), qb = new Quaternion(), va = new Vector3(), vb = new Vector3(), vc = new Vector3();
  /** Resting place of sheet i: dealt left to right, page 1 on top. open: 0 = tidy, 1 = fanned out. */
  function restPose(i, open, p, q) {
    const n = sheets.length, t = n > 1 ? i / (n - 1) : 0.5, span = n === 1 ? 0 : n === 2 ? lerp(.92, 1.04, open) : lerp(.62, .5 + Math.min(.62, n * .1), open) ;
    const gap = n > 8 ? .0075 : .011, turn = n === 1 ? -2 : lerp(3.2, -4.2, t) * (n === 2 ? .8 : lerp(.7, 1.15, open));
    p.set(lerp(-span / 2, span / 2, t) + jitter(i, 5) * .012, (n - 1 - i) * gap + THICK / 2 + .002, lerp(.03, -.05, t) + Math.abs(t - .5) * .10 * open + jitter(i, 6) * .016);
    q.copy(qy.setFromAxisAngle(UP, rad(turn + jitter(i, 7) * .9))).multiply(FLAT);
  }
  function stampRest(p, q) {
    const n = sheets.length, x = n === 1 ? .36 : n === 2 ? .62 : (.5 + Math.min(.62, n * .1)) / 2 + .12;
    p.set(x - .06, 0, -1.03); q.copy(qy.setFromAxisAngle(UP, rad(-9))) // behind the pile, clear of sheets being pulled out
     .multiply(FLAT);
  }
  /** In front of the camera, turned to face it. cy: which height of the sheet (local) sits at screen height sy (-1..1). */
  function facePose(widthPx, cy, sy, p, q, cx = 0) {
    const tan = Math.tan(rad(camera.fov / 2)), d = H / (2 * tan * widthPx), lean = rad(-13), yaw = rad(W > 520 ? 5 : 2);
    q.copy(home.q).multiply(qa.setFromEuler(new THREE.Euler(lean, yaw, rad(-1.1))));
    p.copy(home.pos).addScaledVector(home.dir, d).addScaledVector(home.up, sy * d * tan);
    p.sub(va.set(cx, cy, 0).applyQuaternion(q));
  }
  function frameCamera() {
    // look down at about 50 degrees and step back until every sheet and the stamp fit
    camera.aspect = W / H; camera.updateProjectionMatrix();
    const el = rad(57), dir = vb.set(0, -Math.sin(el), -Math.cos(el)).clone(), pts = [], p = new Vector3(), q = new Quaternion();
    const n = sheets.length;
    for (const i of n ? [0, n - 1] : []) for (const o of [0, 1]) {
      restPose(i, o, p, q);
      for (const x of [-.5, .5]) for (const y of [-.8, .8]) pts.push(new Vector3(x, y, 0).applyQuaternion(q).add(p));
    }
    if (!n) pts.push(new Vector3(-1, 0, -.8), new Vector3(1, 0, .8), new Vector3(-1, 0, .8), new Vector3(1, 0, -.8));
    stampRest(p, q); pts.push(p.clone().add(vc.set(.2, .1, .1)), p.clone().add(vc.set(0, .38, 0)));
    const target = new Vector3(), tan = Math.tan(rad(camera.fov / 2));
    camera.up.copy(UP); let D = 4;
    const right = new Vector3(1, 0, 0), up = new Vector3().crossVectors(right, dir);
    for (let k = 0; k < 24; k++) {
      let x0 = 9, x1 = -9, y0 = 9, y1 = -9;
      for (const c of pts) {
        va.copy(c).sub(target).addScaledVector(dir, D);
        const z = va.dot(dir), x = va.dot(right) / (z * tan * camera.aspect), y = va.dot(up) / (z * tan);
        x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
      }
      target.addScaledVector(right, (x0 + x1) / 2 * D * tan * camera.aspect).addScaledVector(up, (y0 + y1) / 2 * D * tan);
      const fill = Math.max((x1 - x0) / 2 / .92, (y1 - y0) / 2 / .88);
      D *= lerp(1, fill, .8);
    }
    home.pos.copy(target).addScaledVector(dir, -D); home.target.copy(target); home.dir.copy(dir); home.right.copy(right); home.up.copy(up);
    camera.position.copy(home.pos); camera.lookAt(target); home.q.copy(camera.quaternion);
    ppu = H / (2 * tan * D);
  }
  /** How close to come for lines that run from x0 to x1: on a phone the paper's own margins may leave the frame. */
  function closeUp(x0, x1) {
    if (W > 560) return { w: reading, cx: 0 };
    const w = clamp(W * .95 / Math.max(.3, x1 - x0), reading, Math.max(reading, Math.min(W * 1.28, 14.6 * PW / doc.layout.size))), room = Math.max(0, .5 - W * .47 / w);
    return { w, cx: clamp((x0 + x1) / 2, -room, room) };
  }
  function measureHost() {
    const r = host.getBoundingClientRect();
    W = Math.max(1, Math.round(r.width)); H = Math.max(1, Math.round(r.height));
    dpr = Math.min(2, window.devicePixelRatio || 1);
    // the desk runs on past the canvas: fade its edges, but not where they are the edges of the screen
    const fade = px => `transparent 0,#000 ${px}px,#000 calc(100% - ${px}px),transparent 100%`, full = r.left < 2 && r.right > document.documentElement.clientWidth - 2;
    const mask = `linear-gradient(to bottom,${fade(12)})` + (full ? "" : `,linear-gradient(to right,${fade(12)})`);
    if (mask !== maskNow) { maskNow = mask; cv.style.maskImage = mask; cv.style.maskComposite = "intersect"; }
    if (doc) { // wide enough for comfortable type, never wider than the host
      const rel = doc.layout.size / PW, wide = W > 560;
      reading = clamp(14.6 / rel, W * (wide ? .56 : .93), W * (wide ? .84 : .96));
    }
    hiW = clamp(Math.ceil(reading * dpr * (W > 560 ? 1.08 : 1.24) / 64) * 64, 704, 1536);
  }

  /** Give every sheet its target for the present state. */
  function arrange(w) {
    const p = vb, q = qb;
    sheets.forEach((s, i) => {
      if (i === front) return;
      restPose(i, spread, p, q); s.body.aim(p, q, w || 13); s.bendTo.set(.004, i < 4 ? .055 - i * .012 : .012, 0, 0);
    });
    if (front >= 0) { const s = sheets[front]; facePose(s.view.w, s.view.cy, s.view.sy, p, q, s.view.cx); s.body.aim(p, q, w || 13); s.bendTo.set(.026, .02, 0, 0); }
    if (!stampOn) { stampRest(p, q); stampBody.aim(p, q, 11); }
  }
  const wholePage = () => ({ w: Math.min(H * .97 / SH, W * .94), cy: 0, sy: 0, cx: 0, whole: true });
  function setPage(i) { if (i !== page) { page = i; try { options.onPage && options.onPage(i); } catch (e) { console.error(e); } } }

  function bringFront(i, view, w) {
    if (front !== i && front >= 0) { const s = sheets[front]; s.view = null; }
    front = i; sheets[i].view = view; paintHigh(i); arrange(w); setPage(i);
  }
  function toStack() { if (front >= 0) sheets[front].view = null; front = -1; arrange(); }

  // ---- marks: highlighter and ink live on the sheet, so they move with it
  function addMark(s, mesh, u, kind) { mesh.renderOrder = kind === "ink" ? 3 : 2; mesh.frustumCulled = false; s.mesh.add(mesh); marks.push({ s, mesh, u, kind, dying: 0 }); return marks[marks.length - 1]; }
  const multiply = (vs, fs, uniforms) => new THREE.ShaderMaterial({ vertexShader: vs, fragmentShader: fs, uniforms, transparent: true, blending: THREE.MultiplyBlending, depthWrite: false, toneMapped: false, polygonOffset: true, polygonOffsetFactor: -2, polygonOffsetUnits: -4 });
  function highlight(rects, state) {
    const col = COLORS[state], raw = h => new THREE.Color().setHex(h, THREE.LinearSRGBColorSpace), out = [];
    let run = 0; // the pen goes on from page to page
    for (const pg of [...new Set(rects.map(r => r.page))]) {
      const pos = [], line = [], idx = [], N = 10;
      for (const r of rects.filter(r => r.page === pg)) {
        const x = r.x / PW - .5, w = r.w / PW, y0 = (PH / 2 - r.y - r.size * .36) / PW, h = r.size * 1.34 / PW, b = pos.length / 3;
        for (let k = 0; k <= N; k++) for (const v of [0, 1]) { pos.push(x + w * k / N, y0 + h * v, THICK / 2 + .0006); line.push(run + w * k / N, w * k / N, w, v); }
        for (let k = 0; k < N; k++) { const a = b + k * 2; idx.push(a, a + 2, a + 1, a + 1, a + 2, a + 3); }
        run += w;
      }
      const g = new THREE.BufferGeometry();
      g.setAttribute("position", new THREE.Float32BufferAttribute(pos, 3)); g.setAttribute("aLine", new THREE.Float32BufferAttribute(line, 4)); g.setIndex(idx);
      const u = { uBend: { value: sheets[pg].bend }, uMark: { value: raw(col.mark) }, uEdge: { value: raw(col.edge) }, uDraw: { value: -1 }, uFade: { value: 1 } };
      out.push(addMark(sheets[pg], new THREE.Mesh(g, multiply(MARK_V, MARK_F, u)), u, "mark"));
    }
    return { list: out, length: run };
  }
  function ink(s, state, word, at) {
    drawStamp(stampTex.image, word, doc.family); stampTex.needsUpdate = true;
    const u = { uBend: { value: s.bend }, uTex: { value: stampTex }, uInk: { value: new THREE.Color().setHex(COLORS[state].ink, THREE.LinearSRGBColorSpace) }, uFade: { value: 0 }, uWet: { value: 1 },
      uScale: { value: at.scale }, uAt: { value: new THREE.Vector4(at.x, at.y, Math.cos(at.turn), Math.sin(at.turn)) } };
    return addMark(s, new THREE.Mesh(inkGeo, multiply(INK_V, INK_F, u)), u, "ink");
  }
  function dropMark(m) { m.s.mesh.remove(m.mesh); if (m.kind === "mark") m.mesh.geometry.dispose(); m.mesh.material.dispose(); }
  function clearMarks(now) {
    if (now || calm()) { marks.forEach(dropMark); marks = []; } else for (const m of marks) if (!m.dying) m.dying = 1;
  }

  // ---- the timeline of one result; cancelling it leaves every body where it is, free to move on
  function cancel(done) {
    steps = []; clock = 0; end = 0; stampOn = null; scan.on.t = scan.dim.t = 0; scan.dur = 0;
    if (finish) { const f = finish; finish = null; f(!!done); }
  }
  function play(list, total) {
    steps = list.sort((a, b) => a.t - b.t); clock = 0; end = total;
    return new Promise(r => { finish = r; if (calm() || !visible()) return settle(); wake();
      let seen = -1; // no frames for a second (a covered window, say): show the result anyway
      const watch = () => { if (finish !== r) return; if (clock === seen) return settle(); seen = clock; setTimeout(watch, 1000); };
      setTimeout(watch, 1000); });
  }
  /** Jump to the end state: reduced motion, a hidden tab, or a canvas that is scrolled away. */
  function settle() {
    for (const s of steps) if (!s.skip) s.f(true);
    for (const s of steps) if (s.last) s.last();
    cancel(true); arrange(); snapAll(); wake(); if (!raf) render();
  }
  function snapAll() {
    for (const s of sheets) { s.body.snap(); s.bend.copy(s.bendTo); s.hover.snap(); s.delay = 0; }
    stampBody.snap(); pivot.snap(); scan.on.snap(); scan.dim.snap(); par.x.snap(); par.y.snap();
    for (const m of marks) { if (m.u.uWet) m.u.uWet.value = 0; if (m.dying) dropMark(m); }
    marks = marks.filter(m => !m.dying);
  }

  function runResult({ sentence = null, state = "none", stamp: word = "" } = {}) {
    if (!COLORS[state]) state = "none";
    cancel(); clearMarks();
    const n = sheets.length, rects = findRects(doc.text, sentence, doc.layout, measureCtx), list = [];
    orbit.az = lerp(orbit.az, 0, calm() ? 1 : 0); orbit.home = true; orbit.vaz = orbit.vel = 0;
    if (state === "none" && !rects.length) { toStack(); spread = 0; arrange(); setPage(0); return play([], 1); }
    // the page with most of the sentence; for no sentence, the top one
    const count = new Map(); rects.forEach(r => count.set(r.page, (count.get(r.page) || 0) + r.w));
    const pg = rects.length ? [...count].sort((a, b) => b[1] - a[1])[0][0] : 0, s = sheets[pg], found = rects.length > 0;
    paintHigh(pg);
    if (front >= 0) sheets[front].view = null;
    front = -1; spread = 1; arrange(12);
    // the light crosses the sheets in page order and stops being needed once it has found the right one
    const sweep = found ? 400 : 700, x0 = -1.25, x1 = 1.35;
    scan.from = x0; scan.to = x1; scan.t0 = 40; scan.dur = sweep; scan.on.t = 1; scan.dim.t = 1;
    restPose(pg, 1, vb, qb);
    const reach = found ? clamp(40 + sweep * (vb.x + .1 - x0) / (x1 - x0), 170, 420) : 600;
    list.push({ t: 40 + sweep, f: () => { scan.on.t = 0; } }, { t: reach + 160, f: () => { scan.dim.t = 0; } });

    // where the sentence is on the sheet, where the stamp will land, and how close the sheet must come
    let view, at;
    if (found) {
      const mine = rects.filter(r => r.page === pg), top = (PH / 2 - mine[0].y + mine[0].size) / PW, low = (PH / 2 - mine[mine.length - 1].y - mine[0].size * .4) / PW;
      const scale = W > 560 ? 1.14 : 1.2, hh = STAMP_H * scale / 2 + .035, below = low - hh * 2 > -.78;
      const x0 = Math.min(...mine.map(r => r.x)) / PW - .5, x1 = Math.max(...mine.map(r => r.x + r.w)) / PW - .5, near = closeUp(x0 - .012, x1 + .012);
      at = { x: Math.min(.20, near.cx + W * .46 / near.w - STAMP_W * scale / 2 - .01), y: below ? low - hh : top + hh, turn: rad(-7), scale };
      const hiY = below ? top : at.y + hh, loY = below ? at.y - hh : low;
      view = { w: near.w, cy: (hiY + loY) / 2, sy: 0, cx: near.cx };
      // keep the sheet filling the frame when the sentence is close to its top or bottom edge
      const half = H / near.w / 2 * .85, limit = Math.max(0, SH / 2 - half), c = clamp(view.cy, -limit, limit);
      view.cy = clamp(c, hiY - half * .8, loY + half * .8);
    } else { view = wholePage(); at = { x: .02, y: .06, turn: rad(-9), scale: W > 560 ? 1.55 : 1.7 }; }

    const slide = () => { // first out of the pile along the desk, then up to the reader
      restPose(pg, 1, vb, qb);
      vb.addScaledVector(va.set(0, 0, 1), pg ? .75 : .25); vb.y += .05; front = pg; s.view = view; s.body.aim(vb, qb, 21); s.bendTo.set(.05, .06, 0, 0); setPage(pg);
    };
    list.push({ t: reach, f: slide }, { t: reach + (pg ? 150 : 70), f: () => arrange(13.5) });
    let T = reach + (pg ? 520 : 440);
    if (found) {
      const h = highlight(rects, state), dur = clamp(190 + 70 * rects.length, 240, 400), t0 = T;
      list.push({ t: t0, until: t0 + dur, f: () => {}, run: k => { const e = k < .5 ? 2 * k * k * .5 + k * .5 : 1 - ((1 - k) * (1 - k) * 2 * .5 + (1 - k) * .5); h.list.forEach(m => m.u.uDraw.value = lerp(-.01, h.length + .03, e)); }, last: () => h.list.forEach(m => m.u.uDraw.value = 9) });
      T += dur * .72;
    }
    if (word) {
      const mark = ink(s, state, word, at), hit = T + 190, stampAt = { s, at, z: .34, lean: 1, aside: .75 };
      // round the right edge of the sheet, over the spot, down, and back the same way
      list.push({ t: reach + 60, skip: 1, f: () => { stampOn = stampAt; stampBody.w = 13; } },
        { t: T - 70, skip: 1, f: () => { stampAt.aside = 0; stampScale = at.scale; stampBody.w = 21; } },
        { t: T + 90, skip: 1, f: () => { stampAt.z = 0; stampAt.lean = 0; stampBody.w = 42; } },
        { t: hit, f: now => { // contact: ink on, the sheet gives a little under the hand
          mark.u.uFade.value = 1; mark.wet = 1;
          if (!now) { stampAt.hold = 1; s.body.v.addScaledVector(OUT.clone().applyQuaternion(s.body.q), -.95); s.bend.z = -.016; }
        } },
        { t: hit + 75, skip: 1, f: () => { stampAt.hold = 0; stampAt.aside = .8; stampAt.lean = 1; stampAt.z = .42; stampBody.w = 13; stampBody.v.addScaledVector(OUT.clone().applyQuaternion(s.body.q), 1.5); } },
        { t: hit + 330, skip: 1, f: () => { stampOn = null; stampRest(vb, qb); stampBody.aim(vb, qb, 9); } });
      T = hit + 335;
    }
    return play(list, T);
  }

  // ---- frame
  const visible = () => onScreen && !document.hidden;
  function wake() { if (Math.min(2, window.devicePixelRatio || 1) !== dpr && doc) return void (dpr = 0, resize()); if (!raf && !dead && !lost && visible()) { last = 0; raf = requestAnimationFrame(tick); } }
  function tick(now) {
    raf = 0;
    if (dead || lost || !visible()) return;
    const gap = last ? now - last : 16; last = now;
    // a slow machine draws fewer pixels while things move and all of them again at rest
    if (gap > 26 && gap < 400) { if (++slow > 8 && quality > .55) { quality -= .2; slow = 0; } } else if (slow) slow -= .5;
    const busy = advance(Math.min(gap, 50) / 1000);
    draw(busy);
    if (busy) raf = requestAnimationFrame(tick); else if (scratch.width > 1) scratch.width = scratch.height = 1;
  }
  function advance(dt) {
    let busy = false;
    clock += dt * 1000;
    if (steps.length || finish) {
      busy = true;
      for (const s of steps) {
        if (!s.done && clock >= s.t) { s.f(); s.done = 1; }
        if (s.run && clock >= s.t && !s.over) { const k = clamp((clock - s.t) / (s.until - s.t), 0, 1); s.run(k); if (k === 1) { s.over = 1; s.last(); } }
      }
      if (finish && clock >= end && steps.every(s => s.done && (!s.run || s.over))) { const f = finish; finish = null; steps = []; f(true); }
    }
    if (scan.on.t || scan.on.x > 0) uScan.x = lerp(scan.from, scan.to, scan.dur ? clamp((clock - scan.t0) / scan.dur, 0, 1) : 1);
    busy = scan.on.step(dt) | scan.dim.step(dt) | busy; uScan.y = scan.on.x; uScan.z = scan.dim.x;

    // the sheets
    let queue = 1;
    for (const s of sheets) {
      if (!s.lowOk && queue && s.i !== front) { paintLow(s); queue = sheets.length > 8 && !finish ? queue - .5 : 0; busy = true; }
      if (s.delay > 0) { s.delay -= dt; busy = true; } else busy = s.body.step(dt) | busy;
      s.hover.t = s.i === hovered && s.i !== front ? 1 : 0; busy = s.hover.step(dt) | busy;
      const k = 1 - Math.exp(-dt * 13), b = s.bend, t = s.bendTo;
      if (Math.abs(b.x - t.x) + Math.abs(b.y - t.y) + Math.abs(b.z - t.z) > 1e-4) { b.lerp(t, k); busy = true; } else b.copy(t);
      s.mesh.position.copy(s.body.p); s.mesh.quaternion.copy(s.body.q);
      let lift = s.hover.x * .045;
      if (uScan.y > .01 && s.i !== front) { const d = (s.body.p.x - .3 - uScan.x) / .16; lift += .05 * Math.exp(-d * d) * uScan.y; } // each sheet stirs as the light goes by
      s.mesh.position.y += lift;
      if (s.hover.x > .001) { s.mesh.position.z += s.hover.x * .03; s.mesh.quaternion.premultiply(tq.setFromAxisAngle(home.right, s.hover.x * .03)); }
    }
    // the stamp: rides on the sheet while it presses
    if (stampOn) {
      const o = stampOn, b = o.s.body, lean = o.lean;
      qb.copy(b.q).multiply(qa.setFromAxisAngle(OUT, o.at.turn)).multiply(qy.setFromEuler(new THREE.Euler(-.42 * lean, .5 * lean, 0)));
      vb.set(o.at.x + .16 * lean + o.aside, o.at.y - .10 * lean, o.z + THICK).applyQuaternion(b.q).add(b.p);
      stampBody.aim(vb, qb); busy = true;
      if (o.hold) { stampBody.p.copy(vb); stampBody.q.copy(qb); stampBody.v.copy(b.v); stampBody.r.set(0, 0, 0); }
    }
    busy = stampBody.step(dt) | busy;
    stamp.g.position.copy(stampBody.p); stamp.g.quaternion.copy(stampBody.q);
    const sc = lerp(stamp.g.scale.x, stampOn ? stampScale : 1, 1 - Math.exp(-dt * 14)); stamp.g.scale.setScalar(sc);
    // marks fading or drying
    for (const m of marks) {
      if (m.dying) { m.dying -= dt / .14; m.u.uFade.value = Math.min(m.u.uFade.value, Math.max(0, m.dying)); busy = true; }
      if (m.wet) { m.wet = Math.max(0, m.wet - dt / .7); m.u.uWet.value = m.wet; busy = true; }
    }
    if (marks.some(m => m.dying < 0)) { marks.filter(m => m.dying < 0).forEach(dropMark); marks = marks.filter(m => !(m.dying < 0)); }

    // the camera: orbit with inertia, soft limits, and a little parallax
    const o = orbit, limA = front >= 0 ? .5 : .75, lowE = -.38, highE = .3;
    if (!o.drag) {
      if (o.home) { const k = Math.exp(-dt * 9); o.az *= k; o.el *= k; if (Math.abs(o.az) + Math.abs(o.el) < 1e-4) { o.az = o.el = 0; o.home = false; } busy = true; }
      else {
        const f = Math.exp(-dt / .3); o.az += o.vaz * dt; o.el += o.vel * dt; o.vaz *= f; o.vel *= f;
        const ca = clamp(o.az, -limA, limA), ce = clamp(o.el, lowE, highE), k = 1 - Math.exp(-dt * 13);
        if (ca !== o.az) { o.az = lerp(o.az, ca, k); o.vaz *= .7; } if (ce !== o.el) { o.el = lerp(o.el, ce, k); o.vel *= .7; }
        if (Math.abs(o.vaz) + Math.abs(o.vel) > .002 || Math.abs(ca - o.az) + Math.abs(ce - o.el) > 1e-4) busy = true; else o.vaz = o.vel = 0;
      }
    } else busy = true;
    busy = par.x.step(dt) | par.y.step(dt) | busy;
    if (front >= 0) { facePose(sheets[front].view.w, 0, 0, vb, qb); pivot.aim(vb.copy(home.pos).addScaledVector(home.dir, vb.sub(home.pos).dot(home.dir)), qa.identity(), 9); }
    else pivot.aim(home.target, qa.identity(), 9);
    busy = pivot.step(dt) | busy;
    placeCamera();
    return !!busy;
  }
  function placeCamera() {
    const quiet = front >= 0 ? .55 : 1;
    qa.setFromAxisAngle(UP, orbit.az + par.x.x * .055 * quiet); qb.setFromAxisAngle(home.right, orbit.el + par.y.x * .035 * quiet); qa.multiply(qb);
    camera.position.copy(home.pos).sub(pivot.p).applyQuaternion(qa).add(pivot.p); camera.quaternion.copy(home.q).premultiply(qa);
  }
  let ratio = 0;
  function draw(moving) {
    const r = dpr * (moving ? quality : 1);
    if (Math.abs(r - ratio) > .01) { ratio = r; renderer.setPixelRatio(r); renderer.setSize(W, H, false); }
    shared.uniforms.uTaps.value = moving ? (quality < .9 ? 9 : 16) : 32;
    renderer.render(scene, camera);
  }
  function render() { if (dead || lost || !W) return; advance(0); draw(false); }

  // ---- pointer: drag to turn, tap to pick, hover to lift. Vertical swipes are left to the page.
  let hovered = -1, press = null;
  const ray = new THREE.Raycaster(), ndc = new THREE.Vector2(), inv = new THREE.Matrix4(), local = new THREE.Ray();
  function pick(e) {
    const r = cv.getBoundingClientRect(); ndc.set((e.clientX - r.left) / r.width * 2 - 1, 1 - (e.clientY - r.top) / r.height * 2);
    camera.updateMatrixWorld(); ray.setFromCamera(ndc, camera);
    let best = null;
    for (const s of sheets) {
      s.mesh.updateMatrixWorld(); local.copy(ray.ray).applyMatrix4(inv.copy(s.mesh.matrixWorld).invert());
      const t = -local.origin.z / local.direction.z; if (!(t > 0)) continue;
      const x = local.origin.x + t * local.direction.x, y = local.origin.y + t * local.direction.y;
      if (Math.abs(x) < .5 && Math.abs(y) < SH / 2 && (!best || t < best.t)) best = { t, x, y, i: s.i };
    }
    return best;
  }
  function setHover(i) { if (i !== hovered) { hovered = i; wake(); } cv.style.cursor = orbit.drag ? "grabbing" : i >= 0 ? "pointer" : "grab"; }
  function onDown(e) {
    if (press || !e.isPrimary || e.button > 0) return;
    press = { id: e.pointerId, x: e.clientX, y: e.clientY, lx: e.clientX, ly: e.clientY, t: performance.now(), lt: performance.now(), touch: e.pointerType === "touch" };
    orbit.vaz = orbit.vel = 0; orbit.home = false; // a moving desk can be caught
  }
  const probe = new Vector3(), grip = new Vector3();
  const across = az => { const was = orbit.az; orbit.az = az; placeCamera(); camera.updateMatrixWorld(); orbit.az = was; return probe.copy(grip).project(camera).x * W / 2; };
  /** How many pixels the held point moves for one radian of turn, so that it stays under the finger. */
  function pixelsPerTurn() {
    if (front >= 0) return sheets[front].view.w * .62;
    const v = across(orbit.az - .02) - across(orbit.az + .02); placeCamera();
    return Math.max(ppu * .4, v / .04);
  }
  function hold(e) { // the point on the desk under the pointer; the far half of the pile is turned by its near edge
    const r = cv.getBoundingClientRect(); ndc.set((e.clientX - r.left) / r.width * 2 - 1, 1 - (e.clientY - r.top) / r.height * 2);
    camera.updateMatrixWorld(); ray.setFromCamera(ndc, camera);
    const o = ray.ray.origin, d = ray.ray.direction, t = d.y < -.05 ? -o.y / d.y : 0;
    grip.copy(o).addScaledVector(d, t); va.copy(home.target).setY(0); vb.copy(grip).sub(va);
    const f = vc.set(0, 0, 1).applyAxisAngle(UP, orbit.az), depth = vb.dot(f);
    if (depth < .35) grip.addScaledVector(f, .8 - depth);
  }
  function onMove(e) {
    if (press && e.pointerId === press.id) {
      const dx = e.clientX - press.lx, dy = e.clientY - press.ly, now = performance.now();
      if (!orbit.drag) {
        if (Math.hypot(e.clientX - press.x, e.clientY - press.y) < (press.touch ? 8 : 4)) return;
        hold(e); orbit.drag = press; try { cv.setPointerCapture(e.pointerId); } catch { /* pointer already gone */ }
        press.lx = e.clientX; press.ly = e.clientY; press.lt = now; setHover(-1); wake(); return;
      }
      const k = 1 / pixelsPerTurn(), lim = front >= 0 ? .5 : .75;
      const over = Math.abs(orbit.az) > lim && Math.sign(orbit.az) === Math.sign(-dx) ? .3 : 1, da = -dx * k * over;
      const overE = (orbit.el < -.38 && dy > 0) || (orbit.el > .3 && dy < 0) ? .25 : 1, de = press.touch ? 0 : -dy * k * .8 * overE;
      orbit.az += da; orbit.el += de;
      const dt = Math.max(1, now - press.lt) / 1000, m = Math.min(1, dt / .05);
      orbit.vaz = lerp(orbit.vaz, da / dt, m); orbit.vel = lerp(orbit.vel, de / dt, m);
      press.lx = e.clientX; press.ly = e.clientY; press.lt = now; wake(); return;
    }
    if (e.pointerType !== "mouse") return;
    const h = pick(e); setHover(h && h.i !== front ? h.i : -1); if (h && h.i === front) cv.style.cursor = sheets[front].view.whole ? "zoom-in" : "zoom-out";
    if (!calm()) { par.x.t = -ndc.x; par.y.t = ndc.y; wake(); }
  }
  function onUp(e) {
    if (!press || e.pointerId !== press.id) return;
    const p = press, dragged = orbit.drag; press = null; orbit.drag = null;
    if (dragged) {
      if (performance.now() - p.lt > 70 || calm()) orbit.vaz = orbit.vel = 0; // held still before letting go
      orbit.vaz = clamp(orbit.vaz, -5, 5); orbit.vel = clamp(orbit.vel, -4, 4); setHover(-1); wake(); return;
    }
    if (e.type !== "pointerup" || !sheets.length) return;
    const h = pick(e);
    if (!h) { if (front >= 0) { stopMoment(); toStack(); spread = 0; arrange(); afterJump(); } return; }
    if (h.i !== front) return goToPage(h.i);
    stopMoment(); // the sheet in front: closer where it was tapped, or back to the whole page
    const v = sheets[front].view, half = H / reading / 2 * .85;
    sheets[front].view = v.whole ? { w: reading, cy: clamp(h.y, -Math.max(0, SH / 2 - half), Math.max(0, SH / 2 - half)), sy: 0, cx: 0 } : wholePage();
    paintHigh(front); arrange(); afterJump();
  }
  function onLeave(e) { if (e.pointerType === "mouse" && !press) { setHover(-1); par.x.t = par.y.t = 0; wake(); } }
  /** A click in the middle of the moment: finish the marks at once, then do what was asked. */
  function stopMoment() { if (finish) { for (const s of steps) { if (s.last) s.last(); else if (!s.done && !s.skip && marks.length && s.f.length) s.f(true); } cancel(true); } }
  function afterJump() { if (calm()) snapAll(); wake(); if (!raf) render(); }

  // ---- public
  const measureCtx = document.createElement("canvas").getContext("2d");
  const familyOf = () => getComputedStyle(host).getPropertyValue("--font").trim() || getComputedStyle(host).fontFamily || "sans-serif";
  async function fonts(family, text) {
    if (!document.fonts || !document.fonts.load) return;
    const sample = text.slice(0, 400) + "0123456789/", wait = Promise.all(["430", "560", "720", "800"].map(w => document.fonts.load(w + " 24px " + family, sample))).catch(() => {});
    await Promise.race([wait, new Promise(r => setTimeout(r, 1500))]);
  }
  function clearSheets() {
    clearMarks(true);
    for (const s of sheets) { scene.remove(s.mesh); s.mat.dispose(); s.depth.dispose(); if (s.low) s.low.dispose(); }
    for (const h of hi) if (h.tex) h.tex.dispose();
    hi.length = 0; sheets = []; front = -1; hovered = -1;
  }
  function build(d) {
    cancel(); clearSheets();
    doc = d; spread = 0; page = -1; measureHost();
    if (shared.blank.painted !== d) { shared.blank.dispose(); shared.blank = newTexture(); shared.blank.painted = d; paint(shared.blank, -1, 256); }
    d.layout.pages.forEach((_, i) => {
      const m = paperMaterials(shared), mesh = new THREE.Mesh(sheetGeo, m.mat);
      mesh.customDepthMaterial = m.depth; mesh.castShadow = mesh.receiveShadow = true; mesh.frustumCulled = false;
      scene.add(mesh);
      sheets.push({ i, mesh, ...m, bendTo: new THREE.Vector4(), body: new Body(), hover: new Spring(0, 18), delay: 0, low: null, lowOk: false, hi: false, view: null });
    });
    frameCamera(); arrange(); snapAll(); orbit.az = orbit.el = orbit.vaz = orbit.vel = 0;
    const t1 = performance.now(); paintHigh(0); const t2 = performance.now();
    if (!calm() && visible()) sheets.forEach((s, i) => { // dealt onto the desk from the reader's side
      s.body.p.y += .10; s.body.p.z += .16; s.body.p.x -= .05; s.body.w = 12; s.delay = Math.min(.2, (sheets.length - 1 - i) * .03);
    });
    setPage(0); render(); d.cost = { paint: t2 - t1, render: performance.now() - t2 }; wake();
  }
  function setDocument({ text = "", lang = "", title = "" } = {}) {
    const id = ++epoch, family = familyOf(), t0 = performance.now();
    cancel();
    text = String(text);
    return pending = Promise.all([fonts(family, text), warmed]).then(() => {
      if (dead || id !== epoch) return;
      const t1 = performance.now(), d = { text, lang, title, family, layout: layoutText(text, family, measureCtx) }, t2 = performance.now();
      build(d);
      api.timing = { fonts: t1 - t0, layout: t2 - t1, build: performance.now() - t2, ...d.cost, total: performance.now() - t0 };
      if (!ready) { ready = true; if (options.onReady) options.onReady(); }
    });
  }
  let call = 0;
  function showResult(r) {
    const id = ++call; cancel();
    return pending.then(() => (dead || lost || id !== call || !sheets.length ? false : runResult(r || {})));
  }
  function goToPage(i) {
    i = clamp(Math.round(Number(i) || 0), 0, Math.max(0, sheets.length - 1));
    if (dead || !sheets.length || i === front) return;
    stopMoment(); orbit.home = true;
    const mine = marks.filter(m => m.s.i === i && !m.dying && m.kind === "mark");
    bringFront(i, mine.length ? markView(mine[0]) : wholePage());
    if (!calm() && visible()) { // out of the pile first
      const s = sheets[i]; restPose(i, spread, vb, qb); vb.z += i ? .8 : .2; vb.y += .06; s.body.aim(vb, qb, 22); steps = [{ t: 130, f: () => { if (front === i) arrange(14); } }]; clock = 0;
    }
    afterJump();
  }
  function markView(m) {
    m.mesh.geometry.computeBoundingBox(); const b = m.mesh.geometry.boundingBox, near = closeUp(b.min.x - .012, b.max.x + .012), half = H / near.w / 2 * .85, l = Math.max(0, SH / 2 - half);
    return { w: near.w, cy: clamp((b.min.y + b.max.y) / 2, -l, l), sy: 0, cx: near.cx };
  }
  function reset() { call++; if (dead) return; cancel(); clearMarks(); if (!sheets.length) return; orbit.home = true; spread = 0; toStack(); setPage(0); afterJump(); }
  function resize() {
    if (dead) return;
    const w0 = W, h0 = H, d0 = dpr, r0 = reading, whole = front >= 0 && sheets[front].view.whole;
    measureHost();
    if (W < 2 || H < 2 || (w0 === W && h0 === H && d0 === dpr)) return;
    ratio = 0; frameCamera();
    if (front >= 0) { const v = sheets[front].view; if (whole) Object.assign(v, wholePage()); else v.w = v.w * reading / r0; }
    if (sheets.length) { const f = front >= 0 ? front : 0; if (sheets[f].hi) paintHigh(f); arrange(); if (!finish) snapAll(); }
    render(); wake();
  }
  function dispose() {
    if (dead) return;
    cancel(); dead = true; epoch++; cancelAnimationFrame(raf); raf = 0;
    ro.disconnect(); io.disconnect(); document.removeEventListener("visibilitychange", onVisible);
    clearSheets(); kept.forEach(m => m.dispose()); stamp.free(); inkGeo.dispose(); sheetGeo.dispose(); desk.geometry.dispose(); desk.material.dispose(); felt.dispose(); stampTex.dispose();
    if (shared.blank) shared.blank.dispose(); key.dispose(); scratch.width = scratch.height = 0;
    renderer.dispose(); renderer.forceContextLoss(); cv.remove();
  }
  function onVisible() { if (visible()) { render(); wake(); } else { cancelAnimationFrame(raf); raf = 0; if (finish) settle(); } }

  for (const [n, f] of [["pointerdown", onDown], ["pointermove", onMove], ["pointerup", onUp], ["pointercancel", onUp], ["pointerleave", onLeave]]) cv.addEventListener(n, f);
  cv.addEventListener("webglcontextlost", e => { e.preventDefault(); lost = true; cancelAnimationFrame(raf); raf = 0; if (finish && !dead) settle(); });
  cv.addEventListener("webglcontextrestored", () => { // the pictures are gone: draw them again
    if (dead) return; lost = false; for (const h of hi) if (h.tex) h.tex.dispose(); hi.length = 0;
    for (const s of sheets) { s.lowOk = s.hi = false; if (s.low) s.low.dispose(); s.low = null; s.mat.map = shared.blank; }
    if (doc) { shared.blank.dispose(); paint(shared.blank, -1, 256); paintHigh(front >= 0 ? front : 0); }
    felt.needsUpdate = true; stampTex.needsUpdate = true; render(); wake();
  });
  const ro = new ResizeObserver(resize), io = new IntersectionObserver(e => { onScreen = e[e.length - 1].isIntersecting; onVisible(); });
  // compile while the document is still being fetched; the browser does it in the background where it can
  function warm() {
    shared.blank = newTexture(); scratch.width = scratch.height = 4; shared.blank.needsUpdate = true;
    const m = paperMaterials(shared), a = new THREE.Mesh(sheetGeo, m.mat), any = { value: new THREE.Vector4() };
    a.customDepthMaterial = m.depth; a.castShadow = a.receiveShadow = true; a.position.y = -9;
    const v = x => ({ value: x }), col = () => v(new THREE.Color(1, 1, 1));
    const b = new THREE.Mesh(sheetGeo, multiply(MARK_V, MARK_F, { uBend: any, uMark: col(), uEdge: col(), uDraw: v(9), uFade: v(0) }));
    const c = new THREE.Mesh(inkGeo, multiply(INK_V, INK_F, { uBend: any, uTex: v(stampTex), uInk: col(), uFade: v(0), uWet: v(0), uScale: v(1), uAt: v(new THREE.Vector4(0, 0, 1, 0)) }));
    b.position.z = c.position.z = .01;
    a.add(b, c); scene.add(a); kept.push(m.mat, m.depth, b.material, c.material);
    renderer.compile(scene, camera);
    const until = performance.now() + 2000, done = new Promise(ok => { // our own wait: the library's trips over a scene that is disposed of meanwhile
      const look = () => dead || lost || performance.now() > until || renderer.info.programs.every(p => p.isReady()) ? ok() : setTimeout(look, 10);
      look();
    });
    return done.then(() => { // one picture nobody sees: drivers finish their work on first use
      if (dead || lost) return;
      a.position.y = .3; draw(false); scene.remove(a); renderer.clear();
    });
  }
  measureHost(); frameCamera(); stampRest(stampBody.tp, stampBody.tq); stampBody.snap(); stamp.g.position.copy(stampBody.p); stamp.g.quaternion.copy(stampBody.q);
  const warmed = warm();
  ro.observe(host); io.observe(host); document.addEventListener("visibilitychange", onVisible);

  const api = {
    setDocument, showResult, goToPage, reset, resize, dispose,
    pageCount: () => sheets.length,
    currentPage: () => Math.max(0, page),
    /** For tests and hidden tabs: move time on by ms and draw one frame. */
    step(ms = 16) { if (dead || lost) return false; let busy = advance(0); for (let left = ms; left > 0; left -= 16) busy = advance(Math.min(16, left) / 1000); draw(busy); return busy; },
    info: () => ({ ...renderer.info.memory, calls: renderer.info.render.calls, quality, running: !!raf, size: doc && doc.layout.size, reading, hiW, W, H, dpr, px: doc && doc.layout.size / PW * reading }),
    timing: null
  };
  return api;
}
