// Skinny Launcher in a browser: draws a skin.json the way the app does (Stage.kt, Scene.kt, Tape.kt), with made-up apps.
// Not here: moving and hiding apps, films and series offered by apps, and adding skins.
'use strict';
const clamp = (v, a, b) => Math.min(b, Math.max(a, v)), mod = (a, b) => ((a % b) + b) % b;
const solid = c => !!c && (c.length < 9 || c.slice(7) !== '00');
const fade = (c, by) => c.slice(0, 7) + Math.round((c.length > 7 ? parseInt(c.slice(7), 16) : 255) * clamp(by, 0, 1)).toString(16).padStart(2, '0');
const sheet = (w, h) => Object.assign(document.createElement('canvas'), { width: w, height: h });

// ---- made-up apps. The ids are only there so that skins with their own app pictures can show them ----
/** The place of the picture at the top, far behind the buttons. */
const FACE = 1000;
const APPS = [
  ['Movies', '#b3202c', 'M3 5h18v14H3zM7 5v14M17 5v14M3 9.5h4M3 14.5h4M17 9.5h4M17 14.5h4', 'org.videolan.vlc'],
  ['Shows', '#14213d', 'M3 7h18v12H3zM8 3l4 4 4-4', 'app.iptv'],
  ['Music', '#1b7f4b', 'M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM20 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z', 'com.spotify.tv.android'],
  ['Videos', '#d8432b', 'M3 5h18v14H3zM10 9l5 3-5 3z', 'com.google.android.youtube.tv'],
  ['Games', '#5b2bb5', 'M6 8h12a4 4 0 0 1 4 4v2a3 3 0 0 1-5.5 1.5h-9A3 3 0 0 1 2 14v-2a4 4 0 0 1 4-4zM7 10.5v3M5.5 12h3M16 11v.1M18 13v.1'],
  ['Weather', '#1c7ed6', 'M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM12 2v3M12 19v3M2 12h3M19 12h3M5 5l2 2M17 17l2 2M5 19l2-2M17 7l2-2'],
  ['Photos', '#e8a013', 'M3 5h18v14H3zM3 16l5-5 4 4 3-3 6 5M16 9v.1'],
  ['News', '#343a46', 'M4 4h13v16H6a2 2 0 0 1-2-2zM17 9h3v9a2 2 0 0 1-3 2M7 8h7M7 12h7M7 16h5'],
  ['Radio', '#0b7285', 'M3 9h18v11H3zM6 9l12-5M8 12a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5zM14 13h4M14 16h4'],
  ['Kids', '#e64980', 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM8.5 10v.1M15.5 10v.1M8 14c2 3 6 3 8 0'],
  ['Sport', '#2f9e44', 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM3 12h18M12 3c4 5 4 13 0 18M12 3c-4 5-4 13 0 18'],
  ['Files', '#495057', 'M3 6h7l2 3h9v10H3z'],
].map(([name, color, icon, id]) => {
  const b = sheet(480, 270), c = b.getContext('2d'); c.fillStyle = color; c.fillRect(0, 0, 480, 270);
  c.save(); c.translate(180, 38); c.scale(5, 5); c.strokeStyle = '#fff'; c.lineWidth = 2; c.lineCap = c.lineJoin = 'round'; c.stroke(new Path2D(icon)); c.restore();
  c.fillStyle = '#fff'; c.font = '700 52px Roboto,system-ui,sans-serif'; c.textAlign = 'center'; c.fillText(name, 240, 226);
  return { name, id: id || 'try.' + name.toLowerCase(), picture: b };
});

// ---- reading a skin ----
const PICKED = { grow: 1, borderWidth: 0, color: '#ffffff', shadow: 0, borderGap: 0 };
const withDefaults = (o, d) => o ? { ...d, ...o } : null;
const loaded = new Map();
/** A skin with its pictures, fonts and sounds. base ends in a slash. */
function loadSkin(base, dark = false) { const key = base + (dark ? ' dark' : ''); if (!loaded.has(key)) loaded.set(key, readSkin(base, dark).catch(e => { loaded.delete(key); throw e; })); return loaded.get(key); }
const isBlock = v => v && typeof v === 'object' && !Array.isArray(v), over = (base, change) => { const r = { ...base }; for (const k of Object.keys(change)) if (k !== '__proto__') r[k] = isBlock(change[k]) && isBlock(base[k]) ? over(base[k], change[k]) : change[k]; return r; };
async function readSkin(base, night) {
  const url = f => base + encodeURIComponent(f);
  const answer = await fetch(url('skin.json')); if (!answer.ok) throw Error('There is no skin.json there');
  const { dark, ...light } = await answer.json(), s = night && dark ? over(light, dark) : light; s.hasDark = !!dark; s.isDark = !!(night && dark);
  const images = {}, wanted = new Set(), fonts = new Set();
  const walk = (o, inIcons) => { for (const [k, v] of Object.entries(o)) {
    if (k === 'credits' || k === 'sounds' || k === 'videos') continue;
    if (inIcons || k === 'image' || k === 'settings' && typeof v === 'string') wanted.add(v);
    else if (k === 'choices') v.forEach(f => wanted.add(f)); else if (k === 'font' && v !== 'sans') fonts.add(v);
    else if (v && typeof v === 'object') walk(v, k === 'icons');
  } };
  walk(s, false);
  await Promise.all([...wanted].map(f => new Promise((ok, no) => { const i = new Image(); i.crossOrigin = 'anonymous'; i.onload = () => { images[f] = i; ok(); }; i.onerror = () => no(Error('"' + f + '" is not in the skin')); i.src = url(f); })));
  const faces = {}; let n = 0;
  await Promise.all([...fonts].map(async f => { const name = 'skin' + loaded.size + '-' + n++ + '-' + f.replace(/\W/g, ''), face = new FontFace(name, 'url("' + url(f) + '")'); await face.load(); document.fonts.add(face); faces[f] = name; }));
  s.wide = s.screen !== '4:3'; s.settingsName ||= 'Settings'; s.effects ||= {}; s.decorations ||= []; s.icons ||= {}; s.credits ||= {}; s.sounds ||= {}; s.background.videos ||= [];
  s.animations = { moveSpeed: 1, selected: 'none', selectedSpeed: 1, open: 'none', openSpeed: 1, background: 'fade', backgroundSpeed: 1, ...s.animations };
  const a = s.apps = { gap: 0, columns: 4, corner: 0, pages: 0, pixels: 0, shape: 16 / 9, color: '#ffffff', size: 40, ...s.apps };
  a.rowGap ??= a.gap; a.selected = withDefaults(a.selected, PICKED); if (a.name) a.name = { size: 34, color: '#ffffff', ...a.name };
  if (a.dock) a.dock = { corner: 0, open: 140, ...a.dock };
  s.menu = { corner: 0, ...s.menu, selected: withDefaults(s.menu.selected, PICKED) };
  if (s.settingsButton) { const b = s.settingsButton; s.settingsButton = { corner: b.size / 2, textSize: 0, gap: b.size * .3, ...b, buttons: (b.buttons || []).filter(x => x.does !== 'light' || s.hasDark), selected: withDefaults(b.selected, PICKED) }; }
  if (s.picture) s.picture = { corner: 0, borderWidth: 0, height: s.picture.width * 9 / 16, ...s.picture };
  return Object.assign(s, { base, images, faces, url });
}

// ---- pictures made from pictures ----
const pixels = b => { const w = b.naturalWidth || b.width, h = b.naturalHeight || b.height, t = sheet(w, h), c = t.getContext('2d', { willReadFrequently: true }); c.drawImage(b, 0, 0); return { w, h, d: c.getImageData(0, 0, w, h).data }; };
const painted = (w, h, each) => { const t = sheet(w, h), c = t.getContext('2d'), i = c.createImageData(w, h); for (let n = 0; n < w * h; n++) { const q = each(n % w, n / w | 0); if (q) { i.data.set(q, n * 4); i.data[n * 4 + 3] = 255; } } c.putImageData(i, 0, 0); return t; };
const DITHER = [0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5];
/** Big blocks in 216 colours, with the in-between ones dotted. */
function chunky(b, w, h) {
  const p = pixels(b);
  return painted(w, h, (x, y) => {
    const x0 = x * p.w / w | 0, x1 = Math.max(x0 + 1, (x + 1) * p.w / w | 0), y0 = y * p.h / h | 0, y1 = Math.max(y0 + 1, (y + 1) * p.h / h | 0), sum = [0, 0, 0]; let a = 0;
    for (let v = y0; v < y1; v++) for (let u = x0; u < x1; u++) { const i = (v * p.w + u) * 4, o = p.d[i + 3]; a += o; for (let k = 0; k < 3; k++) sum[k] += p.d[i + k] * o; }
    const n = (y1 - y0) * (x1 - x0), dot = (DITHER[y % 4 * 4 + x % 4] + .5) / 16 - .5;
    return [0x2B, 0x2F, 0x38].map((behind, k) => Math.round(clamp((sum[k] / 255 / n + behind * (1 - a / 255 / n) - 128) * 1.12 + 134 + dot * 28, 0, 255) / 51) * 51);
  });
}
const TELETEXT = [[0, 0, 0], [255, 0, 0], [255, 255, 0], [0, 255, 0], [0, 255, 255], [0, 0, 255], [255, 0, 255], [255, 255, 255]];
/** The white sign of an app in teletext blocks, on its own colour. Simpler than in the app, which has real logos to deal with. */
function teletext(b, columns, rows) {
  const p = pixels(b), w = columns, h = Math.round(columns * 18 / 14.4 * p.h / p.w), back = [...p.d.slice(0, 3)], most = Math.max(...back), least = Math.min(...back);
  let own = 5; if (most - least > most * .3) { const [r, g, bl] = back, d = most - least, hue = 60 * ((most === r ? (g - bl) / d + 6 : most === g ? (bl - r) / d + 2 : (r - g) / d + 4) % 6); own = hue < 20 || hue >= 335 ? 1 : hue < 75 ? 2 : hue < 160 ? 3 : hue < 215 ? 4 : hue < 250 ? 5 : 6; }
  return painted(w, Math.min(h, rows), (x, y) => { let ink = 0, n = 0; for (let v = y * p.h / h | 0; v < ((y + 1) * p.h / h | 0); v++) for (let u = x * p.w / w | 0; u < ((x + 1) * p.w / w | 0); u++) { n++; if (Math.min(p.d[(v * p.w + u) * 4], p.d[(v * p.w + u) * 4 + 1], p.d[(v * p.w + u) * 4 + 2]) > 200) ink++; } return ink > n * .4 ? TELETEXT[7] : TELETEXT[own]; });
}
/** A soft light in the colours of a picture. */
function glow(b) {
  const strength = Array(12).fill(0), sums = Array.from({ length: 12 }, () => [0, 0, 0]);
  if (b) { const p = pixels(b); for (let y = 2; y < p.h; y += 5) for (let x = 2; x < p.w; x += 5) {
    const i = (y * p.w + x) * 4, [r, g, l] = [p.d[i], p.d[i + 1], p.d[i + 2]], most = Math.max(r, g, l), d = most - Math.min(r, g, l), sat = most ? d / most : 0; if (sat < .35 || most / 255 < .3) continue;
    const k = sat * sat * most / 255, hue = 60 * mod(most === r ? (g - l) / d : most === g ? (l - r) / d + 2 : (r - g) / d + 4, 6), at = (hue / 30 | 0) % 12; strength[at] += k; [r, g, l].forEach((v, n) => sums[at][n] += v * k);
  } }
  const best = strength.indexOf(Math.max(...strength)), colour = i => { if (strength[i] < 4) return [96, 108, 132]; const c = sums[i].map(v => v / strength[i]), light = c[0] * .3 + c[1] * .59 + c[2] * .11, k = Math.min(1, 105 / light); return c.map(v => (v * .82 + light * .18) * k); };
  const one = colour(best), near = (x, y, cx, cy, size) => Math.exp(-((x - cx) ** 2 * 3.2 + (y - cy) ** 2) / size ** 2);
  return painted(96, 54, (x, y) => { x /= 95; y /= 53; const a = .16 + .8 * near(x, y, .8, .2, .75) + .55 * near(x, y, .3, .05, .7); return one.map(v => clamp(v * a, 0, 255)); });
}
const NOISE = painted(256, 256, () => { const v = 20 + Math.random() * 200; return [v, v, v]; });
const SHADOW = (() => { const t = sheet(160, 116), c = t.getContext('2d'); c.shadowBlur = 32; c.shadowColor = '#000'; c.shadowOffsetX = 1000; c.fillRect(-970, 30, 100, 56); return t; })();

// ---- the small, blown-up scene ----
class Scene {
  constructor(s, images) {
    this.s = s = { width: 480, height: 270, step: 0, snow: 0, things: [], ...s }; this.out = sheet(s.width, s.height); this.c = this.out.getContext('2d'); this.camera = -1; this.clock = 0;
    this.things = s.things.map(t => ({ frames: 1, fps: 4, at: [[0, 0]], depth: 0, speed: 0, every: 0, shown: 0, start: 0, wave: 0, waveSeconds: 4, ...t, b: images[t.image] }));
    this.travel = Math.min(1e9, ...this.things.filter(t => t.depth > 0 && t.b.width > s.width).map(t => (t.b.width - s.width) / t.depth));
    this.flakes = Array.from({ length: s.snow * 38 * s.width * s.height / 129600 | 0 }, (_, i) => [Math.random() * s.width, Math.random() * s.height, i % 3]);
  }
  draw(dt, at) {
    const { s, c } = this, goal = Math.min(at * s.step, this.travel), T = this.clock += dt; if (this.camera < 0) this.camera = goal;
    this.camera += (goal - this.camera) * (1 - Math.exp(-dt * 5)); if (Math.abs(goal - this.camera) < .3) this.camera = goal;
    c.clearRect(0, 0, s.width, s.height);
    for (const t of this.things) { const h = t.b.height / t.frames, shift = Math.trunc(this.camera * t.depth); t.at.forEach(([px, py], i) => {
      const own = T + t.start + i * t.every * .37, round = t.every > 0 ? own % t.every : own; if (t.shown > 0 && round > t.shown) return;
      const x = Math.trunc(px + t.speed * round) - shift, y = Math.trunc(py + (t.wave > 0 ? Math.sin(round * 2 * Math.PI / t.waveSeconds) * t.wave : 0));
      if (x < s.width && x + t.b.width > 0) c.drawImage(t.b, 0, mod(Math.floor((T + i * .37) * t.fps), t.frames) * h, t.b.width, h, x, y, t.b.width, h);
    }); }
    for (const [x, y, l] of this.flakes) { const z = l === 2 ? 2 : 1; c.fillStyle = l ? '#fff' : '#d5dcffb0'; c.fillRect(Math.floor(mod(x + Math.sin(T * (.6 + l * .2) + x) * 4 - this.camera * [.4, .8, 1.3][l], s.width)), Math.floor((y + T * [14, 24, 40][l]) % s.height), z, z); }
  }
}

// ---- the tape behind the menu ----
class Tape {
  constructor(skin) {
    this.skin = skin; this.out = sheet(480, 360); this.c = this.out.getContext('2d'); this.speed = 0; this.position = 14; this.until = 0; this.way = 1; this.ready = false;
    const v = this.v = document.createElement('video'); v.muted = v.playsInline = true; v.preload = 'auto'; v.crossOrigin = 'anonymous'; v.onseeked = () => this.ready = true;
    // whole file first: jumping about in a file that is still arriving stutters
    fetch(skin.url(skin.background.videos[0])).then(r => { if (!r.ok) throw 0; return r.blob(); }).then(b => { this.address = URL.createObjectURL(b); v.src = this.address; v.onloadeddata = () => { this.position = Math.min(14, v.duration / 2); v.currentTime = this.position; }; }).catch(() => {});   // without it the still picture stays
  }
  close() { this.v.removeAttribute('src'); this.v.load(); if (this.address) URL.revokeObjectURL(this.address); }
  push(way, now) { this.way = way; this.until = now + 420; }
  draw(dt, now, still) {
    const v = this.v, c = this.c, goal = now < this.until ? this.way : 0, length = v.duration || 0; this.speed += (goal - this.speed) * (1 - Math.exp(-dt * (goal ? 7 : 4.5))); if (!goal && Math.abs(this.speed) < .017) this.speed = 0;
    if (length) { this.position = mod(this.position + this.speed * clamp(length / 3, 1, 7) * dt, length); if (!v.seeking && Math.abs(v.currentTime - this.position) > .02) v.currentTime = this.position; }
    const from = this.ready ? v : still, w = from && (from.videoWidth || from.width), h = from && (from.videoHeight || from.height), stat = this.skin.effects.static || 0, a = Math.abs(this.speed), t = now / 1000;
    c.fillStyle = '#000'; c.fillRect(0, 0, 480, 360); if (from && w) { const roll = (t * 35.7) % 460 - 50;
      for (let row = 0; row < 360; row += 4) {
        const k = (row - roll) / 16, tear = mod(row - t * 500 * Math.sign(this.speed), 190);
        let o = Math.sin(row / 40 + t * 3.33) * .6 + (Math.random() - .5) * stat * .24 + Math.sin(row / 70 + t * 16.7) * 5 * a * a;
        if (Math.abs(k) < 2.4) o += Math.sin(k * 3) * stat * 1.4 * Math.exp(-k * k); if (a > .15 && tear < 14) o += Math.sin(tear / 14 * Math.PI) * 34 * this.speed;
        c.drawImage(from, 0, row * h / 360, w, 4 * h / 360, o - 2, row, 484, 4);
      } }
    c.fillStyle = 'rgba(0,0,0,.13)'; c.fillRect(0, 0, 480, 360);
    const left = this.skin.background.shadeLeft || 0; if (left) { const g = c.createLinearGradient(168, 0, 298, 0); g.addColorStop(0, `rgba(0,0,0,${left})`); g.addColorStop(1, 'rgba(0,0,0,0)'); c.fillStyle = g; c.fillRect(0, 0, 480, 360); }
    for (let n = stat * (1 + 5 * a); n > 0; n--) { c.fillStyle = `rgba(255,255,255,${.15 + Math.random() * .6})`; c.fillRect(Math.random() * 480, Math.random() < .4 ? 350 + Math.random() * 10 : Math.random() * 360, 8 + Math.random() * 40, 1); }
    return this.out;
  }
}

const firstShown = (at, seen, count) => Math.max(0, Math.min(at - seen + 2, at, count - seen));
const glows = new Map(), glowOf = app => { const k = app ? app.id : ''; if (!glows.has(k)) glows.set(k, glow(app && app.picture)); return glows.get(k); };

/** One skin on one screen of 1920 x 1080. */
class Stage {
  constructor(skin, still = false) {
    Object.assign(this, { skin, still, selected: 0, lastApp: 0, mode: 'home', lines: [], line: 0, title: '', grow: APPS.map((_, i) => i ? 0 : 1), speed: APPS.map(() => 0), scroll: -1, opened: 0, hopAt: -1e4, openAt: 0, winding: 0, squiggleAt: -1e4, way: 1, small: new Map(), last: 0, bar: [0], barSpeed: [0], glide: 0, chosenAt: -1e4, before: null, preview: null, dots: null, tile: [0, 0, 0, 0], tickedAt: 0 });
    this.scene = skin.background.scene ? new Scene(skin.background.scene, skin.images) : null; this.tape = skin.background.videos.length && !still ? new Tape(skin) : null;
  }
  close() { if (this.tape) this.tape.close(); }
  /** The chosen place; the one after the last app is the Settings button. */
  choose(i, now, way) { this.before = APPS[Math.min(this.selected, APPS.length - 1)]; this.selected = i; this.hopAt = now; if (this.before !== APPS[i] && i < APPS.length) this.chosenAt = now; this.wind(way, now); }
  wind(way, now) { this.way = way; this.squiggleAt = now; if (this.tape) this.tape.push(way, now); }

  // text with y = top of the line; long text ends in … instead of running out of its box
  wear(face, weight, size) { const f = face === undefined ? this.skin.font : face, own = f && f !== 'sans' && this.skin.faces[f]; this.c.font = own ? `${size}px "${own}"` : `${weight || 400} ${size}px Roboto,system-ui,"Segoe UI",sans-serif`; }
  text(t, x, y, size, color, { weight, align = 'left', max = 0, plain, face } = {}) {
    if (!t) return; const c = this.c; this.wear(face, weight, size); if (this.skin.uppercase) t = t.toUpperCase();
    if (max > 0 && c.measureText(t).width > max) { while (t.length > 1 && c.measureText(t + '…').width > max) t = t.slice(0, -1); t = t.trimEnd() + '…'; }
    const m = c.measureText(t), left = align === 'right' ? x - m.width : align === 'center' ? x - m.width / 2 : x, base = y + (m.fontBoundingBoxAscent || size * .93), f = this.skin.effects.fringe || 0;
    if (f && !plain) { c.fillStyle = '#000000cc'; c.fillText(t, left + f * 2, base + f * 2); c.fillStyle = '#ff00ff66'; c.fillText(t, left - f, base); c.fillStyle = '#00ffff66'; c.fillText(t, left + f, base); }
    c.fillStyle = color; c.fillText(t, left, base);
  }
  words(w, t) { if (!w) return; const o = { weight: w.weight, align: w.align, face: w.font }; if (solid(w.shadow)) { const d = Math.max(4, w.size / 24); this.text(t, w.x + d, w.y + d, w.size, w.shadow, { ...o, plain: true }); } this.text(t, w.x, w.y, w.size, w.color, o); }
  round(x, y, w, h, k) { const c = this.c; c.beginPath(); if (k > 0) { k = Math.min(k, w / 2, h / 2); c.moveTo(x + k, y); c.arcTo(x + w, y, x + w, y + h, k); c.arcTo(x + w, y + h, x, y + h, k); c.arcTo(x, y + h, x, y, k); c.arcTo(x, y, x + w, y, k); c.closePath(); } else c.rect(x, y, w, h); }
  box(x, y, w, h, corner, color, border, borderWidth) { const c = this.c; if (solid(color)) { this.round(x, y, w, h, corner); c.fillStyle = color; c.fill(); } if (borderWidth > 0 && border) { const d = borderWidth / 2; this.round(x - d, y - d, w + 2 * d, h + 2 * d, corner && corner + d); c.lineWidth = borderWidth; c.strokeStyle = border; c.stroke(); } }
  image(b, x, y, w, h, hard, by = 1) { const c = this.c, was = c.globalAlpha; c.imageSmoothingEnabled = !hard; c.globalAlpha = was * by; c.drawImage(b, x, y, w, h); c.globalAlpha = was; c.imageSmoothingEnabled = true; }
  pane(x, y, w, h, corner, by = 1) { if (!this.skin.effects.glass || by <= 0) return; const c = this.c; c.save(); this.round(x, y, w, h, corner); c.clip(); this.image(this.frost, 0, 0, this.sw, 1080, false, by); c.restore(); }
  icon(i) { const f = this.skin.icons[APPS[i] ? APPS[i].id : 'settings']; return f ? this.skin.images[f] : APPS[i] && APPS[i].picture; }
  get buttons() { return this.skin.settingsButton ? this.skin.settingsButton.buttons : []; }
  name(i) { return APPS[i] ? APPS[i].name : i === FACE ? 'Icon' : { inputs: 'Inputs', store: 'App store', skins: 'Skins', light: this.skin.isDark ? 'Light mode' : 'Dark mode' }[(this.buttons[i - APPS.length] || {}).does] || this.skin.settingsName; }

  towards(v, speed, i, goal, unit, style, dt, damping) {
    const d = goal - v[i];
    if (style === 'instant') v[i] = goal;
    else if (style === 'steps') { if (this.tick) { const by = Math.max(.34 * unit, Math.abs(d) * .34); v[i] = Math.abs(d) <= by ? goal : v[i] + Math.sign(d) * by; } }
    else if (style === 'bouncy') { if (Math.abs(d) < .002 * unit && Math.abs(speed[i]) < .02 * unit) { v[i] = goal; speed[i] = 0; } else for (let n = 0; n < 4; n++) { speed[i] += ((goal - v[i]) * 300 - speed[i] * damping) * dt / 4; v[i] += speed[i] * dt / 4; } }
    else v[i] = Math.abs(d) < .003 * unit ? goal : v[i] + d * (1 - Math.exp(-dt * 16));
  }

  draw(c, now, clock, date) {
    const s = this.skin, a = s.apps, an = s.animations, dt = Math.min(.05, (now - this.last) / 1000), sw = this.sw = s.wide ? 1920 : 1440, count = APPS.length + (s.settingsButton ? 0 : 1), menu = this.mode === 'menu'; this.last = now; this.c = c;
    this.at = this.selected < count ? this.selected : this.lastApp; this.clock = clock; this.date = date;
    c.save(); c.fillStyle = '#000'; c.fillRect(0, 0, 1920, 1080); c.translate((1920 - sw) / 2, 0); c.beginPath(); c.rect(0, 0, sw, 1080); c.clip();
    const own = s.background.image && s.images[s.background.image], app = APPS[Math.min(this.at, APPS.length - 1)]; this.frost = s.shelf ? glowOf(app) : own || glowOf(null);
    this.behind(own, dt, now);
    this.tick = now - this.tickedAt >= 65 / an.moveSpeed; if (this.tick) this.tickedAt = now;
    const style = an.move || (s.effects.smooth ? 'bouncy' : a.pixels ? 'instant' : 'smooth'); for (let i = this.grow.length; i < count; i++) { this.grow[i] = 0; this.speed[i] = 0; }
    for (let i = 0; i < count; i++) this.towards(this.grow, this.speed, i, i === this.selected ? 1 : 0, 1, style, dt * an.moveSpeed, an.move ? 17 : 30);
    if (!menu) {
      this.shelf(app, now); this.decorations(false, false, now);
      if (a.dock && this.opened > 0) { if (s.effects.glass) { this.pane(0, 0, sw, 1080, 0, this.opened); c.fillStyle = `rgba(0,0,0,${this.opened * .35})`; } else c.fillStyle = `rgba(0,0,0,${this.opened * .65})`; c.fillRect(0, 0, sw, 1080); }
    }
    c.save(); c.globalAlpha = 1 - this.opened;
    if (!menu || !solid(s.menu.background)) this.words(s.clock, s.clock && s.clock.blink && Math.floor(now / 500) % 2 ? clock.replace(':', ' ') : clock);
    if (!menu) { this.words(s.date, date); if (s.shelf && this.at < APPS.length) { const t = s.shelf.title; this.text(app.name, t.x, t.y, t.size, t.color, { weight: t.weight, face: t.font, max: s.shelf.width || 1100 }); } }
    c.restore();
    if (menu) this.menu(now, dt); else {
      this.words(s.page, this.selected < APPS.length ? 'P' + (a.pages + this.selected) : 'P100');
      const w = this.tape && Math.abs(this.tape.speed) > .07 ? Math.sign(this.tape.speed) : 0; this.words(s.status, s.status && (w > 0 ? s.status.forward : w < 0 ? s.status.back : s.status.idle) || '');
      this.home(count, dt, now, style); this.big(now); c.save(); c.globalAlpha = 1 - this.opened; this.decorations(true, false, now); c.restore(); this.opening(now);
    }
    if (s.effects.scanlines) { c.fillStyle = `rgba(0,0,0,${s.effects.scanlines * .053})`; for (let y = 3; y < 1080; y += 6) c.fillRect(0, y, sw, 3); }
    if (s.effects.roundScreen) { this.round(0, 0, sw, 1080, s.effects.roundScreen); c.rect(0, 0, sw, 1080); c.fillStyle = '#000'; c.fill('evenodd'); }
    c.restore();
  }

  behind(own, dt, now) {
    const s = this.skin, c = this.c, sw = this.sw; if (this.tape) { this.image(this.tape.draw(dt, now, own), 0, 0, sw, 1080); return; }
    c.fillStyle = s.background.color || '#000'; c.fillRect(0, 0, sw, 1080);
    if (own) { const k = Math.max(sw / own.width, 1080 / own.height); this.image(own, (sw - own.width * k) / 2, (1080 - own.height * k) / 2, own.width * k, own.height * k); } else if (s.shelf) this.image(this.frost, 0, 0, sw, 1080);
    if (this.scene) { this.scene.draw(dt, s.apps.layout === 'grid' ? this.at % s.apps.columns : this.at); this.image(this.scene.out, 0, 0, sw, 1080, true); }
    if (s.background.shade) { const g = c.createLinearGradient(0, 486, 0, 1080); g.addColorStop(0, 'rgba(0,0,0,0)'); g.addColorStop(1, `rgba(0,0,0,${s.background.shade})`); c.fillStyle = g; c.fillRect(0, 486, sw, 594); }
  }
  shelf(app, now) {
    const s = this.skin, c = this.c, sw = this.sw, an = s.animations; if (!s.shelf) return;
    const f = an.background === 'cut' ? 1 : clamp((now - this.chosenAt) / 600 * an.backgroundSpeed, 0, 1), e = f * f * (3 - 2 * f); if (e < 1 && this.before) this.image(glowOf(this.before), 0, 0, sw, 1080); this.image(glowOf(app), 0, 0, sw, 1080, false, e);
    let g = c.createLinearGradient(0, 380, 0, 1080); g.addColorStop(0, 'rgba(0,0,0,0)'); g.addColorStop(1, 'rgba(0,0,0,.82)'); c.fillStyle = g; c.fillRect(0, 380, sw, 700);
    g = c.createLinearGradient(0, 0, sw * .62, 0); g.addColorStop(0, 'rgba(0,0,0,.56)'); g.addColorStop(1, 'rgba(0,0,0,0)'); c.fillStyle = g; c.fillRect(0, 0, sw * .62, 1080);
  }
  decorations(front, settings, now) {
    for (const d of this.skin.decorations) {
      const on = d.on || 'home'; if (!!d.front !== front || !(on === 'both' || (on === 'settings') === settings)) continue; const t = now / 1000; if (d.blink > 0 && t % d.blink > d.blink / 2) continue;
      const y = d.y + (d.wave > 0 ? Math.sin(t * 2 * Math.PI / (d.waveSeconds || 4)) * d.wave : 0);
      if (d.text) { this.text(d.text.replace('{time}', this.clock).replace('{date}', this.date).replace('{app}', this.selected >= APPS.length && this.selected !== FACE && this.skin.settingsButton?.names ? '' : this.name(this.selected)), d.x, y, d.size || 40, fade(d.color || '#ffffff', d.solid ?? 1), { weight: d.weight, align: d.align, max: d.room, face: d.font }); continue; }
      if (d.glass) { const k = this.skin.clock, c = this.c; let gx = d.x; if (d.hug && k) { this.wear(k.font, k.weight, k.size); gx = (k.align === 'right' ? k.x - c.measureText(this.clock).width : k.x) - d.hug; } const gw = d.x + d.width - gx, r = d.corner ?? d.height / 2; this.box(gx, y, gw, d.height, r, d.background); if (d.shine) this.box(gx + 1, y + 1, gw - 2, d.height - 2, r - 1, null, d.shine, 1.5); continue; }
      const b = this.skin.images[(d.choices || []).includes(this.picked) ? this.picked : d.image], n = d.frames || 1, h = b.height / n, w2 = d.width || (d.height ? d.height * b.width / h : b.width), h2 = d.height || w2 * h / b.width, x = d.x - (d.align === 'right' ? w2 : d.align === 'center' ? w2 / 2 : 0), c = this.c;
      c.save(); c.imageSmoothingEnabled = !d.sharp; c.globalAlpha *= d.solid ?? 1; c.drawImage(b, 0, mod(Math.floor(t * (d.fps || 4)), n) * h, b.width, h, x, y, w2, h2); c.restore();
      if (d.choices && this.selected === FACE && !settings) { const v = this.skin.settingsButton.selected, g = v.borderGap + v.borderWidth / 2; this.box(x - g, y - g, w2 + 2 * g, h2 + 2 * g, w2 / 2 + g, null, v.border, v.borderWidth); }
    }
  }

  home(count, dt, now, style) {
    const s = this.skin, a = s.apps, c = this.c, sw = this.sw, an = s.animations, keep = (at, seen, n, step) => firstShown(at, Math.max(1, Math.floor(seen)), n) * step; let target;
    if (a.layout === 'row') target = keep(this.at, (sw - 2 * a.x + a.gap) / (a.width + a.gap), count, a.width + a.gap);
    else if (a.layout === 'grid') { const step = a.width / a.shape + a.rowGap, row = Math.floor(this.at / a.columns), rows = Math.ceil(count / a.columns); target = a.dock ? row ? a.y - a.dock.open + keep(row, (1080 - a.dock.open) / step, rows, step) : 0 : keep(row, (1080 - a.y) / step, rows, step); }
    else target = keep(this.at, (1080 - a.y - 30) / a.rowHeight, count, a.rowHeight);
    if (this.scroll < 0 || a.layout === 'list') this.scroll = target; else { const v = [this.scroll], how = an.move || 'smooth'; this.towards(v, [0], 0, target, a.width, how === 'bouncy' ? 'smooth' : how, dt * an.moveSpeed * 1.4, 30); this.scroll = v[0]; }
    this.opened = a.dock ? clamp(this.scroll / (a.y - a.dock.open), 0, 1) : 0;
    if (a.layout === 'list') this.list(count, dt, now); else this.tiles(count, now);
    const b = s.settingsButton; if (!b || this.opened > .99) return;
    if (b.buttons.length) {
      c.save(); c.globalAlpha = 1 - this.opened;
      b.buttons.forEach((one, i) => {
        const on = this.selected === count + i, z = b.size * (on ? b.selected.grow : 1), mx = b.x + i * (b.size + b.gap) + b.size / 2, my = b.y + b.size / 2, d = b.selected.borderGap, k = b.corner * z / b.size, color = one.color || b.color;
        this.box(mx - z / 2, my - z / 2, z, z, k, on && solid(b.selected.background) ? b.selected.background : b.background); if (on) this.box(mx - z / 2 - d, my - z / 2 - d, z + 2 * d, z + 2 * d, k + d, null, b.selected.border, b.selected.borderWidth);
        if (one.image) this.badge(s.images[one.image], mx, my, z, k, color, one.ownColors); else this.gear(mx, my, z * .22, color);
        if (on && b.names) this.text(this.name(count + i), mx, my + z / 2 + d + b.selected.borderWidth + 10, b.names.size, b.names.color || '#ffffff', { weight: 500, align: 'center', face: b.font });
      }); c.restore(); return;
    }
    c.save(); c.globalAlpha = 1 - this.opened; const on = this.selected === count, z = b.size * (on ? b.selected.grow : 1), mx = b.x + b.size / 2, my = b.y + b.size / 2, color = on ? b.selected.color : b.color; let label = 0;
    if (b.textSize) { this.wear(b.font, 400, b.textSize); label = c.measureText(s.uppercase ? s.settingsName.toUpperCase() : s.settingsName).width + b.size * .25; }
    this.box(mx - z / 2, my - z / 2, z + label, z, b.corner, on ? b.selected.background : b.background, b.selected.border, on ? b.selected.borderWidth : 0);
    const own = (b.choices || []).includes(this.picked) ? this.picked : b.image; if (own) this.badge(s.images[own], mx, my, z, b.corner * z / b.size, color, b.ownColors, a.pixels > 0); else this.gear(mx, my, z * .29 * (label ? 1.2 : 1), color);
    if (label) this.text(s.settingsName, b.x + b.size, b.y + (b.size - b.textSize) / 2 - b.textSize * .02, b.textSize, color, { plain: on, face: b.font }); c.restore();
  }
  /** A picture on a button: painted in one colour, or as it is and cut to the button's shape. */
  badge(b, mx, my, z, corner, color, own, hard) {
    if (!own) return this.image(this.tinted(b, color), mx - z / 2, my - z / 2, z, z, hard); const c = this.c, k = z / Math.min(b.width, b.height);
    c.save(); this.round(mx - z / 2, my - z / 2, z, z, corner); c.clip(); this.image(b, mx - b.width * k / 2, my - b.height * k / 2, b.width * k, b.height * k); c.restore();
  }
  tinted(b, color) { const k = b.src + color; if (!this.small.has(k)) { const t = sheet(b.width, b.height), c = t.getContext('2d'); c.drawImage(b, 0, 0); c.globalCompositeOperation = 'source-in'; c.fillStyle = color; c.fillRect(0, 0, t.width, t.height); this.small.set(k, t); } return this.small.get(k); }
  gear(x, y, s, color) { const k = 'gear' + color; if (!this.small.has(k)) { const t = sheet(128, 128), g = t.getContext('2d'); g.translate(64, 64); g.fillStyle = color; g.beginPath(); g.arc(0, 0, 43.5, 0, 7); g.fill(); for (let n = 0; n < 4; n++) { g.fillRect(-12.8, -64, 25.6, 128); g.rotate(Math.PI / 4); } g.globalCompositeOperation = 'destination-out'; g.beginPath(); g.arc(0, 0, 20.5, 0, 7); g.fill(); this.small.set(k, t); } this.image(this.small.get(k), x - s, y - s, 2 * s, 2 * s); }
  blocks(i, w, h, px) { const b = this.icon(i), k = i + ' ' + Math.round(w); if (!this.small.has(k)) this.small.set(k, chunky(b, Math.round(w / px), Math.round(h / px))); return this.small.get(k); }
  picture(i, x, y, w, h, corner, pulled = 0, now = 0) {
    const b = this.icon(i), c = this.c; c.save(); this.round(x, y, w, h, corner); c.clip();
    if (!b) { c.fillStyle = '#2b2f38'; c.fillRect(x, y, w, h); this.gear(x + w / 2, y + h / 2, h * .3, '#c9ced8'); }
    else if (pulled <= 0 && !this.skin.icons[APPS[i] ? APPS[i].id : 'settings'] && w / h < 1.3 && b.width / b.height > w / h * 1.3) { const w2 = w * 1.12, h2 = w2 * b.height / b.width; c.drawImage(b, 2, 2, 1, 1, x, y, w, h); c.drawImage(b, x + (w - w2) / 2, y + (h - h2) / 2, w2, h2); }
    else if (pulled <= 0) { const k = Math.max(w / b.width, h / b.height); c.drawImage(b, x + (w - b.width * k) / 2, y + (h - b.height * k) / 2, b.width * k, b.height * k); }
    else for (let k = 0; k < 60; k++) c.drawImage(b, 0, k * b.height / 60, b.width, b.height / 60, x + Math.sin(k / 4 + now / 25) * w * .2 * pulled * this.way, y + k * h / 60, w, h / 60 + 1);
    c.restore();
  }

  tiles(count, now) {
    const s = this.skin, a = s.apps, c = this.c, sw = this.sw, row = a.layout === 'row', px = a.pixels, snap = v => px ? Math.round(v / px) * px : v, h = snap(a.width / a.shape), extra = snap(a.width * a.selected.grow) - a.width, spread = row && a.spread, since = now - this.hopAt, hop = px ? since < 60 ? 3 * px : since < 120 ? px : 0 : 0;
    c.save(); if (!row && !a.dock) { c.beginPath(); const top = a.y - h * (a.selected.grow - 1) / 2 - a.selected.borderWidth - a.selected.borderGap - 4; c.rect(0, top, sw, 1080 - top); c.clip(); }
    if (a.dock) { const d = a.dock, y = d.y - this.scroll; if (y + d.height > 0) { if (d.glass !== 'clear') this.pane(d.x, y, d.width, d.height, d.corner); this.box(d.x, y, d.width, d.height, d.corner, d.background); if (d.shine) this.box(d.x + 1, y + 1, d.width - 2, d.height - 2, d.corner - 1, null, d.shine, 1.5); } }
    const order = [...Array(count).keys()].sort((p, q) => this.grow[p] - this.grow[q]);
    for (const i of order) {
      const made = spread ? extra * this.grow.slice(0, i).reduce((p, q) => p + q, 0) : 0, x = snap(a.x + (row ? i : i % a.columns) * (a.width + a.gap) + made - (row ? this.scroll : 0)), y = a.y + (row ? 0 : Math.floor(i / a.columns)) * (h + a.rowGap) - (row ? 0 : this.scroll); if (x > sw || x + a.width + extra < 0 || y > 1080 || y + h < 0) continue;
      const g = 1 + (a.selected.grow - 1) * this.grow[i], w2 = snap(a.width * g), h2 = snap(h * g), x2 = spread ? x : snap(x - (w2 - a.width) / 2), on = i === this.selected, y2 = spread ? y - (h2 - h) - (on ? hop : 0) : snap(y - (h2 - h) / 2), t = since / 1000 * s.animations.selectedSpeed, alive = on ? s.animations.selected : 'none', mx = x2 + w2 / 2, my = y2 + h2 / 2; if (on) this.tile = [x2, y2, w2, h2];
      c.save(); if (alive === 'pulse') { const k = 1 + .03 * (1 - Math.cos(t * 4.5)) / 2; c.translate(mx, my); c.scale(k, k); c.translate(-mx, -my); } else if (alive === 'float') c.translate(0, -9 * Math.sin(t * 2.6)); else if (alive === 'shake' && t < .5) { c.translate(mx, my); c.rotate(Math.sin(t * 50) * 3.5 * (1 - t * 2) * Math.PI / 180); c.translate(-mx, -my); }
      else if (alive === 'glow') { const q = this.tinted(Object.assign(SHADOW, { src: 'glow' }), (solid(a.selected.border) ? a.selected.border : a.selected.color).slice(0, 7)); for (let n = 0; n < 2; n++) this.image(q, x2 - w2 * .45, y2 - h2 * .75, w2 * 1.9, h2 * 2.5, false, (150 + 105 * Math.sin(t * 3)) / 255); }
      if (a.selected.shadow > 0 && this.grow[i] > .02) this.image(SHADOW, x2 - w2 * .3, y2 - h2 * 30 / 56 + 18, w2 * 1.6, h2 * 116 / 56, false, a.selected.shadow * Math.min(1, this.grow[i]));
      if (px && this.icon(i)) this.image(this.blocks(i, w2, h2, px), x2, y2, w2, h2, true); else this.picture(i, x2, y2, w2, h2, a.corner * g);
      const rest = a.dock && i >= a.columns && a.dock.restOverlay, o = rest ? on && a.dock.restSelectedOverlay || rest : on && a.selectedOverlay || a.overlay; if (o) { const b = s.images[o.image], k = Math.max(1, px); this.image(b, x2 - (o.x || 0), y2 - (o.y || 0), b.width * k, b.height * k, px > 0); }
      if (on) { const d = a.selected.borderGap; this.box(x2 - d, y2 - d, w2 + 2 * d, h2 + 2 * d, a.corner && a.corner * g + d, null, a.selected.border, a.selected.borderWidth); if (a.name && a.name.show !== 'never' && (!a.dock || a.dock.names || i >= a.columns)) this.text(this.name(i), mx, y2 + h2 + 16 + px * 2 + d, a.name.size, a.name.color, { weight: 600, align: 'center', face: a.name.font ?? a.font }); }
      c.restore();
    }
    c.restore();
  }

  list(count, dt, now) {
    const s = this.skin, a = s.apps, an = s.animations, seen = Math.floor((1080 - a.y - 30) / a.rowHeight), first = Math.round(this.scroll / a.rowHeight), last = Math.min(count, first + seen), slides = !!an.move && this.selected < count;
    if (slides) this.towards(this.bar, this.barSpeed, 0, this.selected, 1, an.move, dt * an.moveSpeed, 17); else this.bar[0] = this.selected;
    const t = (now - this.hopAt) / 1000 * an.selectedSpeed, aside = an.selected === 'float' ? 8 * Math.sin(t * 2.6) : an.selected === 'shake' && t < .5 ? Math.sin(t * 50) * 14 * (1 - t * 2) : 0, lit = an.selected === 'pulse' || an.selected === 'glow' ? .8 + .2 * Math.cos(t * 4.5) : 1;
    const bar = (y, x) => this.box(x, y, a.width, a.rowHeight, a.corner, a.selected.background && fade(a.selected.background, lit), a.selected.border && fade(a.selected.border, lit), a.selected.borderWidth);
    if (slides) bar(a.y + clamp(this.bar[0] - first, 0, Math.max(0, last - first - 1)) * a.rowHeight, a.x + aside);
    for (let i = first; i < last; i++) {
      const y = a.y + (i - first) * a.rowHeight, on = i === this.selected, x = a.x + (on ? aside : 0); if (on && !slides) bar(y, x);
      const color = on ? a.selected.color : a.color, number = a.pages ? APPS[i] ? '' + (a.pages + i) : '' : !a.numbers || !APPS[i] || i > 9 ? '' : '' + (i + 1) % 10, nameX = x + 18 + (a.pages ? a.size * 2.4 : a.numbers ? a.size * 1.2 : 0), top = y + (a.rowHeight - a.size) / 2 - a.size * .02;
      this.text(number, x + 18, top, a.size, on || !solid(a.numberColor) ? color : a.numberColor, { plain: on, face: a.font }); this.text(this.name(i), nameX, top, a.size, color, { max: x + a.width - nameX - 10, plain: on, face: a.font });
    }
  }
  big(now) {
    const s = this.skin, f = s.picture; if (!f) return; const i = this.selected >= APPS.length ? s.settingsButton ? this.lastApp : -1 : this.selected;
    if (f.teletext) {
      const columns = Math.floor(f.width / 18), rows = Math.floor(f.height / 14.4), k = 'tt' + this.selected; let b = this.selected >= APPS.length ? f.settings && s.images[f.settings] : this.small.get(k); if (!b && this.selected < APPS.length) this.small.set(k, b = teletext(this.icon(this.selected), columns, rows));
      if (b) this.image(b, f.x + Math.trunc((columns - b.width) / 2) * 18, f.y + Math.trunc((rows - b.height) / 2) * 14.4, b.width * 18, b.height * 14.4, true); return;
    }
    if (i < 0) return; const z = this.openAt && s.animations.open === 'zoom' ? this.opens(now) : 0, e = z * z * (3 - 2 * z), h0 = f.width * 9 / 16, x = f.x * (1 - e), y = f.y * (1 - e), w = f.width + (this.sw - f.width) * e, h = h0 + (1080 - h0) * e;
    if (!z) this.box(x + 10, y + 10, w, h, f.corner, '#00000088'); this.picture(i, x, y, w, h, f.corner, s.effects.squiggle ? Math.max(0, 1 - (now - this.squiggleAt) / 320) : 0, now); if (z < 1) this.box(x, y, w, h, f.corner, null, f.border, f.borderWidth);
  }
  opens(now) { return clamp((now - this.openAt) / this.openMs, 0, 1); }
  get openMs() { const an = this.skin.animations; return an.open === 'none' ? 1 : 420 / an.openSpeed; }
  opening(now) {
    if (!this.openAt) return; const s = this.skin, c = this.c, sw = this.sw, z = this.opens(now), how = s.animations.open;
    if (how === 'fade') { c.fillStyle = `rgba(0,0,0,${z})`; c.fillRect(0, 0, sw, 1080); }
    else if (how === 'static') { c.imageSmoothingEnabled = false; c.globalAlpha = Math.min(1, z * 4); c.drawImage(NOISE, Math.random() * 96 | 0, Math.random() * 166 | 0, 160, 90, 0, 0, sw, 1080); c.globalAlpha = 1; c.imageSmoothingEnabled = true; }
    else if (how === 'off') { const a = Math.min(1, z / .6) ** 2, b = clamp((z - .6) / .4, 0, 1), half = 540 * (1 - a) + 3, side = sw / 2 * b * b; c.fillStyle = '#000'; c.fillRect(0, 0, sw, 540 - half); c.fillRect(0, 540 + half, sw, 1080); c.fillRect(0, 0, side, 1080); c.fillRect(sw - side, 0, side, 1080); if (b < 1) { c.fillStyle = `rgba(255,255,255,${a})`; c.fillRect(side, 540 - half, sw - 2 * side, 2 * half); } }
    else if (how === 'zoom' && !s.picture && s.apps.layout !== 'list' && this.selected < APPS.length) { const e = 1 - (1 - z) ** 3, [x, y, w, h] = this.tile; this.picture(this.selected, x * (1 - e), y * (1 - e), w + (sw - w) * e, h + (1080 - h) * e, s.apps.corner * (1 - e)); }
  }

  menu(now, dt) {
    const s = this.skin, m = s.menu, c = this.c, sw = this.sw; this.pane(0, 0, sw, 1080, 0); if (solid(m.background)) { c.fillStyle = m.background; c.fillRect(0, 0, sw, 1080); } this.decorations(false, true, now);
    this.glide = s.effects.smooth ? Math.abs(this.glide - this.line) > .004 ? this.glide + (this.line - this.glide) * (1 - Math.exp(-dt * 20)) : this.line : this.line;
    this.words(m.title, this.title); this.faces ? this.faceGrid() : this.rows();
    if (this.preview && this.line === 0) { const f = m.preview || {}, w = f.width || 640, h = w * 9 / 16, x = f.x ?? sw - w - 72, y = f.y ?? 1080 - h - 60; c.save(); this.round(x, y, w, h, f.corner || 0); c.clip(); this.image(this.preview, x, y, w, h); c.restore(); this.box(x, y, w, h, f.corner || 0, null, f.border || m.selected.background, f.borderWidth ?? 6);
      if (m.preview && this.dots) for (let i = 0; i < this.dots[1]; i++) { c.fillStyle = i === this.dots[0] ? m.color : fade(m.color, .35); c.beginPath(); c.arc(x + w / 2 + (i - (this.dots[1] - 1) / 2) * 28, y + h + 36, 7, 0, 7); c.fill(); } }
    this.decorations(true, true, now);
  }
  faceGrid() {
    const m = this.skin.menu, n = this.faces.length > 9 ? 4 : 3, z = 220, step = 270, left = (this.sw - step * n + step - z) / 2;
    this.faces.forEach((f, i) => { const x = left + i % n * step, y = 210 + Math.floor(i / n) * step; const b = this.skin.settingsButton; this.c.save(); if (b && b.choices && b.choices.length) { this.round(x, y, z, z, z * Math.min((b.corner ?? b.size / 2) / b.size, .5)); this.c.clip(); } this.c.drawImage(this.skin.images[f], x, y, z, z); this.c.restore(); if (i === this.line) this.box(x - 14, y - 14, z + 28, z + 28, z / 2 + 14, null, m.selected.border || m.color, 8); });
  }
  rows() {
    const m = this.skin.menu, x = m.x, w = m.width, soft = m.corner > 0, pad = soft ? 32 : 18, high = m.rowHeight - (soft ? 8 : 0), top = i => m.y + i * m.rowHeight, chosen = y => this.box(x, y, w, high, m.corner, m.selected.background, m.selected.border, m.selected.borderWidth);
    this.lines.forEach((_, i) => { if (i !== this.line || this.skin.effects.smooth) this.box(x, top(i), w, high, m.corner, m.rowBackground); }); chosen(top(this.glide));
    this.lines.forEach((l, i) => { const on = i === this.line, color = on ? m.selected.color : m.color, y = top(i) + (m.rowHeight - m.size * 1.17) / 2 + (soft ? -4 : m.size * .06), value = !l.value && !l.page ? '' : l.step ? soft ? `‹   ${l.value}   ›` : `◄ ${l.value} ►` : l.page && soft ? '›' : l.value || '';
      this.text(l.name, x + pad, y, m.size, color, { weight: on ? 600 : 400, max: value ? w * .46 : w - 2 * pad, plain: on, face: m.font }); this.text(value, x + w - pad, y, m.size, color, { align: 'right', max: w * .52, plain: on, face: m.font }); });
  }
}

/** A picture of a skin, for the skin library. */
async function snapshot(base) { const skin = await loadSkin(base), b = sheet(960, 540), c = b.getContext('2d'); c.scale(.5, .5); new Stage(skin, true).draw(c, 1e5, '20:15', 'Saturday December 26'); return b.toDataURL('image/jpeg', .86); }

// ---- the remote ----
/** Puts a launcher on [canvas]. skins: [{ name, base }]. told(text) hears what is chosen, worn(index) which skin is on. */
function tryOn(canvas, skins, { told = () => {}, worn = () => {}, failed = () => {} } = {}) {
  const c = canvas.getContext('2d'); let stage = null, at = 0, looking = 0, turn = 0, running = null, lastKey = 0, lastButton = 0, sound = false; canvas.width = 1920; canvas.height = 1080; const audio = new Map();
  const time = () => { const d = new Date(); return [d.toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' }), d.toLocaleDateString('en-US', { weekday: 'long' }) + ' ' + d.toLocaleDateString('en-US', { month: 'long', day: 'numeric' })]; };
  const play = (what, loud) => { const f = sound && stage.skin.sounds[what]; if (!f) return; const u = stage.skin.url(f); if (!audio.has(u)) audio.set(u, new Audio(u)); const a = audio.get(u).cloneNode(); a.volume = loud; a.play().catch(() => {}); };
  const say = () => told(stage.mode === 'menu' ? stage.lines[stage.line].name + ' ' + (stage.lines[stage.line].value || '') : stage.name(stage.selected));
  const dark = new Set(), faces = new Map(), look = n => loadSkin(skins[n].base, dark.has(n));
  async function wear(n, quiet) { const mine = ++turn; try { const skin = await look(n); if (mine !== turn) return; if (stage) stage.close(); running = null; at = looking = n; stage = new Stage(skin); stage.picked = faces.get(n); worn(n, skin); if (!quiet) say(); } catch (e) { if (mine === turn) failed(skins[n], e); } }
  function settings(line = 0) {
    stage.mode = 'menu'; stage.faces = null; stage.title = stage.skin.settingsName; stage.page = 'settings'; stage.line = line; stage.dots = skins.length > 1 && skins.length <= 10 ? [looking, skins.length] : null; stage.preview = null;
    stage.lines = [{ name: looking === at ? `Skin ${at + 1} of ${skins.length}` : 'Press OK to use', value: skins[looking].name, step: d => { looking = mod(looking + d, skins.length); settings(); }, ok: () => looking === at ? undefined : wear(looking).then(() => settings()) },
      ...(faceOf() ? [{ name: 'Icon', value: nameOf(stage.picked || faceOf().image), page: true, ok: facePage }] : []),
      { name: 'Skin credits', page: true, ok: credits }, { name: 'Back', ok: home }];
    const here = stage, want = looking; look(want).then(k => { const shot = sheet(960, 540), g = shot.getContext('2d'), s = new Stage(k, true); s.picked = faces.get(want); g.scale(.5, .5); s.draw(g, 1e5, ...time()); if (stage === here && looking === want) stage.preview = shot; }).catch(e => failed(skins[want], e)); say();
  }
  let fromHome = false; const toFace = () => { fromHome = false; stage.mode = 'home'; say(); };
  const faceOf = () => [...stage.skin.decorations, stage.skin.settingsButton || {}].find(d => d.choices && d.choices.length), nameOf = f => { const n = f.replace(/\.[^.]*$/, '').replace(/-/g, ' '); return n[0].toUpperCase() + n.slice(1); };
  function facePage(home) { fromHome = home === true; if (fromHome) stage.mode = 'menu'; const all = faceOf().choices; stage.title = 'Icon'; stage.page = 'icon'; stage.preview = null; stage.faces = all; stage.line = Math.max(0, all.indexOf(stage.picked || faceOf().image)); stage.lines = all.map(f => ({ name: nameOf(f), ok: () => { faces.set(at, f); stage.picked = f; fromHome ? toFace() : settings(1); } })); say(); }
  function credits() { stage.title = stage.skin.name + ' credits'; stage.page = 'credits'; stage.line = 0; stage.preview = null; const all = Object.entries(stage.skin.credits); if (stage.skin.version) { if (!all.length) all.push(['Creator', 'Not named']); all.push(['Version', stage.skin.version]); } stage.lines = [...(all.length ? all : [['Creator', 'Not named']]).map(([name, value]) => ({ name, value, ok() {} })), { name: 'Back', ok: () => settings(1) }]; say(); }
  function home() { looking = at; stage.mode = 'home'; say(); }
  function open() { stage.openAt = performance.now(); play('open', .4); const s = stage, app = APPS[s.selected]; running = { app, at: s.openAt + s.openMs }; told(app.name + ' opens here'); }
  const back = () => { if (running || stage.mode === 'menu') play('close', .4); if (running) { running = null; stage.openAt = 0; say(); } else if (stage.mode === 'menu' && stage.page === 'icon' && fromHome) toFace(); else if (stage.mode === 'menu') stage.page === 'settings' ? home() : settings(1); };
  function ok() { if (running) return back(); if (stage.mode === 'menu') return stage.lines[stage.line].ok(); if (stage.selected === FACE) return facePage(true); if (stage.selected >= APPS.length) press2((stage.buttons[stage.selected - APPS.length] || {}).does); else open(); }
  /** The buttons of a row. What only a TV has is a page that says so. */
  function press2(what) {
    if (what === 'light') { const was = stage; dark.has(at) ? dark.delete(at) : dark.add(at); return wear(at, true).then(() => { if (stage !== was) Object.assign(stage, { selected: was.selected, lastApp: was.lastApp, grow: was.grow, scroll: was.scroll }); say(); }); }
    if (what === 'inputs' || what === 'store') { const name = stage.name(stage.selected), t = sheet(480, 270), g = t.getContext('2d'); g.fillStyle = '#23262e'; g.fillRect(0, 0, 480, 270); g.fillStyle = '#fff'; g.font = '700 44px Roboto,system-ui,sans-serif'; g.textAlign = 'center'; g.fillText(name, 240, 140); running = { app: { name, picture: t }, at: 0 }; return told(name + ' opens here'); }
    stage.glide = 0; settings();
  }
  function choose(i, way) { stage.choose(i, performance.now(), way); play(way > 0 ? 'forward' : 'back', .28); say(); }
  function arrow(key, held) {
    const down = key === 'ArrowDown' ? 1 : key === 'ArrowUp' ? -1 : 0, side = key === 'ArrowRight' ? 1 : key === 'ArrowLeft' ? -1 : 0, s = stage.skin, a = s.apps, n = APPS.length, from = stage.selected, list = a.layout === 'list'; if (running) return;
    if (stage.mode === 'menu') { if (stage.faces) { const to = stage.line + side + down * (stage.faces.length > 9 ? 4 : 3); if (stage.lines[to]) { stage.line = to; play('forward', .28); say(); } return; } if (down) { stage.line = mod(stage.line + down, stage.lines.length); say(); } else if (stage.lines[stage.line].step) stage.lines[stage.line].step(side); return; }
    if (s.settingsButton && !held) {
      const below = !a.dock && s.settingsButton.y > a.y, way = below ? 1 : -1, there = list ? side > 0 : down === way, leave = list ? side < 0 : down === -way, edge = a.layout !== 'grid' || (below ? Math.floor(from / a.columns) === Math.floor((n - 1) / a.columns) : from < a.columns);
      if (from === FACE) { if (down > 0) choose(stage.lastApp, 1); return; }
      if (down < 0 && below && !list && from < (a.layout === 'grid' ? Math.min(a.columns, n) : n) && s.decorations.some(d => d.choices && d.choices.length && (d.on || 'home') !== 'settings' && d.y < a.y)) { stage.lastApp = from; return choose(FACE, -1); }
      if (from >= n) { if (leave) choose(stage.lastApp, -1); else if (side && !list) { const to = clamp(from + side, n, n + Math.max(stage.buttons.length - 1, 0)); if (to !== from) { lastButton = to - n; choose(to, side); } } return; } if (there && edge) { stage.lastApp = from; return choose(n + Math.min(lastButton, Math.max(stage.buttons.length - 1, 0)), 1); }
    }
    const count = n + (s.settingsButton ? 0 : 1); if (from >= count) return; let to = from; if (list ? down : side) { const d = list ? down : side; to = list && !held ? mod(from + d, count) : clamp(from + d, 0, count - 1); if (a.layout === 'grid' && Math.floor(to / a.columns) !== Math.floor(from / a.columns)) to = from; }
    else if (a.layout === 'grid' && down) { const row = Math.floor(from / a.columns) + down; if (row >= 0 && row <= Math.floor((count - 1) / a.columns)) to = Math.min(from + down * a.columns, count - 1); } if (to !== from) choose(to, to > from ? 1 : -1);
  }
  /** True when the key means something here. */
  function press(key, held = false) {
    if (!stage) return false; const now = performance.now();
    if (/^Arrow/.test(key)) { if (held && now - lastKey < 90) return true; lastKey = now; arrow(key, held); return true; }
    if (held) return key === 'Enter'; if (key === 'Enter' || key === ' ') { ok(); return true; } if (key === 'Escape' || key === 'Backspace') { const does = !!running || stage.mode === 'menu'; back(); return does; } return false;
  }
  canvas.addEventListener('keydown', e => { if (!e.ctrlKey && !e.metaKey && !e.altKey && press(e.key, e.repeat)) e.preventDefault(); });
  let seen = true; new IntersectionObserver(([e]) => { seen = e.isIntersecting; }).observe(canvas);
  const calm = matchMedia('(prefers-reduced-motion: reduce)'); let drawnAt = 0;
  (function frame(now) {
    requestAnimationFrame(frame); if (!stage || !seen || calm.matches && now - drawnAt < 250 && now - lastKey > 1200) return; drawnAt = now;
    if (running && now > running.at) { c.drawImage(running.app.picture, 0, 0, 1920, 1080); c.fillStyle = '#000000b0'; c.fillRect(0, 950, 1920, 130); c.fillStyle = '#fff'; c.font = '600 40px Roboto,system-ui,sans-serif'; c.textAlign = 'center'; c.fillText('On your TV the real one opens here. Press Back.', 960, 1030); c.textAlign = 'left'; return; }
    stage.draw(c, now, ...time());
  })(performance.now());
  wear(0, true);
  return { press, wear, get sound() { return sound; }, set sound(v) { sound = v; }, get state() { return { mode: stage && stage.mode, selected: stage && stage.selected, line: stage && stage.line, running: !!running, skin: at }; } };
}
