// Proliferate fork: "Convert to proxy": your own picture on a card. Only the picture: the rules engine plays the real card, and its
// name and text are one hover away as always. The pictures are kept by this app's own server beside your decks (Proxies.java), one for
// each card name, so every deck shows it; friends at the table get the ones of the deck you play (common/looks.js, Looks.java), and
// "Show the other players' pictures" turns theirs off. GPL-3.0-or-later; see NOTICE.md.
import { get, post, url } from './api.js';
import { tell } from './looks.js';

let mine = new Map();   // card name -> {on, v}
const take = r => { if (r && r.ok) { mine = new Map(r.proxies.map(p => [p.name, { on: p.on, v: p.v }])); tell(); } return r; };
/** Once, when the app starts (shell.js). A friend's plain browser has no server of its own: no proxies. */
export const loadProxies = () => get('/api/deck/proxies').then(take, () => null);
const address = (name, p) => url(`/api/deck/proxy.jpg?name=${encodeURIComponent(name)}&v=${p.v}`);
/** The address of my picture for this card, or ''. */
export const myProxy = name => { const p = mine.get(name); return p && p.on ? address(name, p) : ''; };
/** Also one that is switched off: {on, src}, or null. */
export const keptProxy = name => { const p = mine.get(name); return p ? { on: p.on, src: address(name, p) } : null; };
export async function changeProxy(name, change) {
  const r = await post('/api/deck/proxies', { name, ...change });
  if (!r || !r.ok) throw new Error((r && r.error) || 'The picture could not be saved.');
  take(r);
  import('./looks.js').then(l => l.sendProxies());
}
/** My proxies whose card this deck list names (null = a ready-made deck, whose list is not here: all of them): [{name, v}]. */
export function proxiesIn(text) {
  const t = String(text || '').toLowerCase();
  return [...mine].filter(([n, p]) => p.on && (text === null || t.includes(n.toLowerCase().split(' // ')[0]))).map(([name, p]) => ({ name, v: p.v }));
}
/** The picture as base64. */
export async function proxyData(name) {
  const p = mine.get(name), b = new Uint8Array(await (await fetch(address(name, p))).arrayBuffer());
  let s = '';
  for (let i = 0; i < b.length; i += 8192) s += String.fromCharCode(...b.subarray(i, i + 8192));
  return btoa(s);
}

// ------------------------------------------------------------------ a frame of our own, for a picture that is only the art
const TINT = { W: ['#e9e2c6', '#fbf8ea'], U: ['#3f7fb5', '#e3eef7'], B: ['#4a4148', '#dcd6da'], R: ['#c4502f', '#f7e2d8'], G: ['#3f7d4c', '#e0eddd'], M: ['#c7a243', '#f6eccb'], C: ['#8d949b', '#e8eaec'] };
/** Card-shaped (a scan or a finished proxy), or only the art? */
export const cardShaped = (w, h) => h / w > 1.28 && h / w < 1.52;
/** Draws that card around the art. card: {name, manaCost, types, subtypes, supertypes, oracleText, power, toughness, loyalty, colors}; place: {zoom, x, y}. */
export function drawFrame(canvas, img, place, card) {
  const W = canvas.width, H = canvas.height, k = W / 560, g = canvas.getContext('2d');
  const colors = card.colors || [], [edge, paper] = TINT[colors.length > 1 ? 'M' : colors[0] || 'C'];
  const box = (x, y, w, h, r, fill, line) => { g.beginPath(); g.roundRect(x * k, y * k, w * k, h * k, r * k); g.fillStyle = fill; g.fill(); if (line) { g.strokeStyle = line; g.lineWidth = 2 * k; g.stroke(); } };
  g.fillStyle = '#0c0b0d'; g.fillRect(0, 0, W, H);
  box(22, 22, 516, 716, 14, edge);
  // the art
  const ax = 38, ay = 82, aw = 484, ah = 352;
  g.save(); g.beginPath(); g.rect(ax * k, ay * k, aw * k, ah * k); g.clip();
  const s = Math.max(aw * k / img.width, ah * k / img.height) * place.zoom, w = img.width * s, h = img.height * s;
  g.imageSmoothingQuality = 'high';
  g.drawImage(img, ax * k + (aw * k - w) * place.x, ay * k + (ah * k - h) * place.y, w, h);
  g.restore();
  g.strokeStyle = 'rgba(0,0,0,.65)'; g.lineWidth = 2 * k; g.strokeRect(ax * k, ay * k, aw * k, ah * k);
  box(32, 34, 496, 44, 12, paper, 'rgba(0,0,0,.6)'); box(32, 438, 496, 40, 12, paper, 'rgba(0,0,0,.6)'); box(38, 482, 484, 240, 4, paper, 'rgba(0,0,0,.4)');
  const font = (px, style = '') => `${style} ${px * k}px "Study Serif", Georgia, "Times New Roman", serif`;
  const fit = (text, x, y, width, px, style) => { let p = px; do g.font = font(p, style); while (g.measureText(text).width > width * k && (p -= 1) > 11); g.fillText(text, x * k, y * k); return g.measureText(text).width / k; };
  g.fillStyle = '#17120c'; g.textBaseline = 'middle';
  // the cost, right to left; then the name in what is left
  const cost = (String(card.manaCost || '').match(/\{[^}]+\}/g) || []).map(x => x.slice(1, -1));
  let right = 518;
  for (const c of [...cost].reverse()) { symbol(c, right - 13, 56, 13); right -= 29; }
  g.textAlign = 'left'; g.fillStyle = '#17120c';
  fit(String(card.name || ''), 44, 57, right - 54, 28, '700');
  const type = [...(card.supertypes || []), ...(card.types || [])].join(' ') + ((card.subtypes || []).length ? ` — ${card.subtypes.join(' ')}` : '');
  fit(type, 44, 459, 470, 23, '700');
  // the rules text: as large as it fits
  const stats = card.power != null ? `${card.power}/${card.toughness}` : card.loyalty != null ? String(card.loyalty) : '';
  const words = String(card.oracleText || '').split('\n').map(p => p.split(/(\s+)/).filter(x => x.trim()));
  for (let px = 25; px >= 10; px--) {
    g.font = font(px);
    const lines = [], room = 460 * k, space = g.measureText(' ').width, wide = t => t.split(/(\{[^}]+\})/).reduce((n, x) => n + (/^\{/.test(x) ? px * .95 * k : g.measureText(x).width), 0);
    for (const p of words) { let line = [], at = 0; for (const t of p) { const n = wide(t); if (line.length && at + n > room) { lines.push(line); line = []; at = 0; } line.push([t, at]); at += n + space; } lines.push(line, null); }
    lines.pop();
    const step = px * 1.16, high = lines.reduce((n, l) => n + (l ? step : step * .4), 0);
    if (high > (stats ? 204 : 224) && px > 10) continue;
    let y = 492 + step / 2 + Math.max(0, ((stats ? 204 : 224) - high) / 2);
    for (const l of lines) {
      if (!l) { y += step * .4; continue; }
      for (const [t, at] of l) { let x = 50 * k + at; for (const part of t.split(/(\{[^}]+\})/)) if (/^\{/.test(part)) { symbol(part.slice(1, -1), x / k + px * .45, y, px * .42); x += px * .95 * k; g.font = font(px); g.textAlign = 'left'; g.fillStyle = '#17120c'; } else { g.fillText(part, x, y * k); x += g.measureText(part).width; } }
      y += step;
    }
    break;
  }
  if (stats) { box(428, 700, 100, 42, 10, paper, 'rgba(0,0,0,.75)'); g.fillStyle = '#17120c'; g.textAlign = 'center'; g.font = font(28, '700'); g.fillText(stats, 478 * k, 723 * k); }
  g.textAlign = 'left'; g.fillStyle = '#b9b3a8'; g.font = font(15, '700'); g.fillText('PROXY', 40 * k, 757 * k);
  /** A mana or tap sign: a coloured disc with its letter (no printed symbol is copied). */
  function symbol(c, x, y, r) {
    const f = { W: '#f8f2cf', U: '#9fcdec', B: '#b9b0ad', R: '#f0a288', G: '#98cfa5' };
    const two = c.split('/').filter(x => f[x]);
    g.beginPath(); g.arc(x * k, y * k, r * k, 0, 7);
    if (two.length > 1) { const l = g.createLinearGradient((x - r) * k, (y - r) * k, (x + r) * k, (y + r) * k); l.addColorStop(.5, f[two[0]]); l.addColorStop(.5, f[two[1]]); g.fillStyle = l; } else g.fillStyle = f[two[0]] || '#d0cbc4';
    g.fill(); g.strokeStyle = 'rgba(0,0,0,.55)'; g.lineWidth = k; g.stroke();
    g.fillStyle = '#17120c'; g.textAlign = 'center';
    const t = c === 'T' ? '↷' : c === 'Q' ? '↶' : c;
    g.font = font(r * (t.length > 2 ? .85 : t.length > 1 ? 1.1 : 1.5), '700'); g.fillText(t, x * k, (y + r * .06) * k);
  }
}
