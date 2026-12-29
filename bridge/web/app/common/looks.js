// Proliferate fork: your card sleeve, your playmat and your foils, and those of everyone at the table. Your own are kept
// with the app's settings on this computer; in a room they go to the other players through the lobby (common/lobby.js) or,
// for the host, through this app's own server (OnlineHost /api/online/looks). Only this browser's own drawing of a picture
// is ever sent: a small JPEG without the photo's hidden data (place, camera). GPL-3.0-or-later; see NOTICE.md.
export const FOILS = [['cmd', 'My commander'], ['all', 'All my cards'], ['marked', 'Only cards marked *F*'], ['off', 'None']];
export const FINISHES = [['rainbow', 'Rainbow'], ['galaxy', 'Galaxy'], ['etched', 'Etched gold']];
export const MATS = [['soft', 'Soft'], ['normal', 'Normal'], ['bright', 'Bright']];
/** The picture sizes: a sleeve has a card's shape. `max` = base64 characters the host takes (Looks.java). */
export const PICTURES = { proxy: { w: 560, h: 782, max: 150 * 1024 }, sleeve: { w: 366, h: 512, max: 150 * 1024 }, mat: { w: 1600, h: 900, max: 460 * 1024 }, face: { w: 192, h: 192, max: 44 * 1024 } };
const DEFAULTS = { foil: 'cmd', finish: 'rainbow', others: true, mat: 'normal' };
const PART = 40000, KEY = 'play.look', JPEG = 'data:image/jpeg;base64,';

const pick = (v, list, d) => (list.some(x => x[0] === v) ? v : d);
function read(k) { try { return localStorage.getItem(k); } catch { return null; } }

/** Which part of the playmat shows in a frame that is lower than the picture: 0 = its top, 100 = its bottom. */
const height = v => (Number.isFinite(v) && v >= 0 && v <= 100 ? Math.round(v) : 50);

/** {foil, finish, others, mat, matY, tag} */
export function lookSettings() {
  let s = {};
  try { s = JSON.parse(read(KEY)) || {}; } catch { /* the defaults */ }
  return { foil: pick(s.foil, FOILS, DEFAULTS.foil), finish: pick(s.finish, FINISHES, DEFAULTS.finish), mat: pick(s.mat, MATS, DEFAULTS.mat), matY: height(s.matY), others: s.others !== false, tag: String(s.tag || '') };
}
export function saveLook(change) {
  const s = { ...lookSettings(), ...change };
  if ('foil' in change || 'finish' in change) s.tag = newTag();
  localStorage.setItem(KEY, JSON.stringify(s));
  changed();
}
const newTag = () => Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 8);
/** The picture as a data URL, or ''. */
export const myPicture = kind => { const p = read(`${KEY}.${kind}`) || ''; return p.startsWith(JPEG) ? p : ''; };
/** Throws when the browser has no room for it. */
export function saveMyPicture(kind, dataUrl, matY = 50) {
  if (dataUrl) localStorage.setItem(`${KEY}.${kind}`, dataUrl); else localStorage.removeItem(`${KEY}.${kind}`);
  localStorage.setItem(KEY, JSON.stringify({ ...lookSettings(), ...(kind === 'mat' ? { matY } : {}), tag: newTag() }));
  changed();
}

// ------------------------------------------------------------------ everyone's looks
const theirs = new Map();        // name -> {foil, finish, sleeve, mat} (pictures as blob: addresses)
const mine = { sleeve: ['', ''], mat: ['', ''], face: ['', ''] };   // [data URL, its blob: address]

function blobUrl(base64) {
  try {
    const raw = atob(base64), b = new Uint8Array(raw.length);
    for (let i = 0; i < raw.length; i++) b[i] = raw.charCodeAt(i);
    return URL.createObjectURL(new Blob([b], { type: 'image/jpeg' }));
  } catch { return ''; }
}
function myUrl(kind) {
  const p = myPicture(kind), m = mine[kind];
  if (m[0] !== p) { if (m[1]) URL.revokeObjectURL(m[1]); m[0] = p; m[1] = p ? blobUrl(p.slice(JPEG.length)) : ''; }
  return m[1];
}
/** One player's look: {foil, finish, sleeve, mat}. isMe = the player of this computer. */
export function lookOf(name, isMe) {
  const s = lookSettings();
  if (isMe) return { foil: s.foil, finish: s.finish, sleeve: myUrl('sleeve'), mat: myUrl('mat'), matY: s.matY, face: myUrl('face') };
  const t = theirs.get(name);
  if (!t) return { foil: 'marked', finish: 'rainbow', sleeve: '', mat: '', face: '' };
  return s.others ? t : { ...t, sleeve: '', mat: '', face: '', proxies: null };
}
/** {"type":"look","who","kind","data"|"foil","finish"} from the host. */
export function takeLook(m) {
  if (!m || typeof m.who !== 'string' || !m.who) return;
  const t = theirs.get(m.who) || { foil: 'marked', finish: 'rainbow', sleeve: '', mat: '', face: '' };
  if (m.kind === 'style') { t.foil = pick(m.foil, FOILS, 'marked'); t.finish = pick(m.finish, FINISHES, 'rainbow'); t.matY = height(m.matY); }
  else if (m.kind === 'sleeve' || m.kind === 'mat' || m.kind === 'face') {
    if (t[m.kind]) URL.revokeObjectURL(t[m.kind]);
    t[m.kind] = typeof m.data === 'string' && m.data && /^[A-Za-z0-9+/]+={0,2}$/.test(m.data) ? blobUrl(m.data) : '';
  } else if (m.kind === 'proxy' && typeof m.card === 'string') {   // their own picture for a card; card '' = none any more
    const p = t.proxies || (t.proxies = new Map());
    for (const k of m.card ? [m.card] : [...p.keys()]) if (p.has(k)) { URL.revokeObjectURL(p.get(k)); p.delete(k); }
    if (m.card && p.size < 60 && typeof m.data === 'string' && m.data && /^[A-Za-z0-9+/]+={0,2}$/.test(m.data)) { const u = blobUrl(m.data); if (u) p.set(m.card, u); }
  } else return;
  theirs.set(m.who, t);
  tell();
}

export const tell = () => { try { dispatchEvent(new Event('proliferate-looks')); } catch { /* no window */ } };
/** f() after any look changed. */
export function onLooks(f, signal) { addEventListener('proliferate-looks', f, { signal }); }

// ------------------------------------------------------------------ sending mine
let friendSend = null, roomFaces = true;   // the lobby of the room this player is in, as a friend; does its host know profile pictures (0.7.5 does not)
/** The messages that carry my look (Looks.java); the style comes last, with the tag that says "all of it arrived". */
function* messages() {
  for (const kind of friendSend && !roomFaces ? ['sleeve', 'mat'] : ['face', 'sleeve', 'mat']) {
    const p = myPicture(kind).slice(JPEG.length), of = Math.ceil(p.length / PART);
    if (!of) { yield { type: 'look', kind, part: 0, of: 0 }; continue; }
    for (let i = 0; i < of; i++) yield { type: 'look', kind, part: i, of, data: p.slice(i * PART, (i + 1) * PART) };
  }
  const s = lookSettings();
  yield { type: 'look', kind: 'style', foil: s.foil, finish: s.finish, matY: s.matY, tag: s.tag };
}
/** A room answered with the look it has of me ("" = none). A host without this feature sends nothing at all. */
export function lobbyLook(tag, send, faces) {
  roomFaces = !!faces;
  friendSend = typeof tag === 'string' ? send : null;
  const now = Date.now(), my = lookSettings().tag || 'default';
  if (!friendSend || tag === my || sent.send === send && sent.tag === my && now - sent.at < 15000) return;   // it has mine, or mine is on its way
  proxySent = '';
  sendMine();
}
/** My proxies among the cards of the deck I play (common/proxies.js), one part at a time: the host takes six messages a second. */
let proxyDeck = '', proxySent = '', proxyRun = 0, roomProxies = false;
export function proxyRoom(on) { roomProxies = !!on; sendProxies(); }
export function proxiesFor(deckText) { proxyDeck = deckText; sendProxies(); }
export async function sendProxies() {
  if (!friendSend || !roomProxies) return;
  const { proxiesIn, proxyData } = await import('./proxies.js');
  const list = proxiesIn(proxyDeck).slice(0, 60), sig = JSON.stringify(list), send = friendSend;
  if (sig === proxySent || !send) return;
  proxySent = sig;
  const run = ++proxyRun, wait = ms => new Promise(r => setTimeout(r, ms));
  if (!send({ type: 'look', kind: 'proxy', card: '', part: 0, of: 0 })) { proxySent = ''; return; }
  let n = 0;
  for (const p of list) {
    const d = await proxyData(p.name).catch(() => ''), of = Math.ceil(d.length / PART);
    for (let i = 0; i < of; i++) {
      if (n++ > 30) await wait(220);
      if (run !== proxyRun) return;
      if (friendSend !== send || !send({ type: 'look', kind: 'proxy', card: p.name, part: i, of, data: d.slice(i * PART, (i + 1) * PART) })) { proxySent = ''; return; }
    }
  }
}
let sent = { send: null, tag: '', at: 0 };
export function leaveLobby(send) { if (friendSend === send) { friendSend = null; proxySent = ''; proxyDeck = ''; } }
function sendMine() {
  if (!lookSettings().tag) localStorage.setItem(KEY, JSON.stringify({ ...lookSettings(), tag: newTag() }));
  sent = { send: friendSend, tag: lookSettings().tag, at: Date.now() };
  for (const m of messages()) if (!friendSend || !friendSend(m)) return;   // gone: the next lobby message asks again
}

let hostRev = -1, hostBusy = false, hosting = false;
/** This app hosts a room now. */
export const isHosting = () => hosting;
/** The host's page heard from its own server (common/musicbox.js asks every 2 seconds while a room is open). */
export async function hostLooks(r, get, post) {
  hosting = !!r?.hosting;
  if (!hosting) { hostRev = -1; return; }
  if (hostBusy) return;
  hostBusy = true;
  try {
    if (!lookSettings().tag) localStorage.setItem(KEY, JSON.stringify({ ...lookSettings(), tag: newTag() }));
    if (r.look !== lookSettings().tag) for (const m of messages()) { const a = await post('/api/online/looks', m); if (a && a.ok === false) break; }
    if (r.looks !== hostRev) {
      const all = await get(`/api/online/looks?since=${Math.max(0, hostRev)}`);
      if (all && all.ok) { hostRev = all.rev; for (const m of all.looks || []) takeLook(m); }
    }
  } catch { /* the next time */ } finally { hostBusy = false; }
}
function changed() { tell(); if (friendSend) sendMine(); }

// ------------------------------------------------------------------ a picture from the player's own files
/** The file as an image, or an error the player can read. */
export async function openPicture(file) {
  if (!file || !/^image\//.test(file.type || '')) throw new Error('Choose a picture (JPG, PNG, WebP or GIF).');
  if (file.size > 40e6) throw new Error('That picture is larger than 40 MB.');
  const url = URL.createObjectURL(file);
  try {
    const img = new Image();
    img.src = url;
    await img.decode();
    return await createImageBitmap(img);
  } catch { throw new Error("This picture can't be opened. Try a JPG or PNG."); } finally { URL.revokeObjectURL(url); }
}
/** Draw it into the picture's shape: view = {zoom (1 = just fills it), x, y (0..1, which part shows)}. */
export function drawPicture(canvas, img, view) {
  const { width: W, height: H } = canvas, g = canvas.getContext('2d');
  const s = Math.max(W / img.width, H / img.height) * view.zoom, w = img.width * s, h = img.height * s;
  g.fillStyle = '#0b0f18'; g.fillRect(0, 0, W, H);
  g.imageSmoothingQuality = 'high';
  g.drawImage(img, (W - w) * view.x, (H - h) * view.y, w, h);
}
// ---- the playmat: a table's frame is about five times as wide as it is high on a computer and nearly square on a phone, so
// the player places the picture in their own table's frame and what lies above and below comes along
const SHAPE = 'play.matShape';
/** The width of your half of the table for a height of 1, as it was at the last game on this computer (table/tablelooks.js). */
export const matShape = () => { const v = Number(read(SHAPE)); return v >= 2 && v <= 9 ? v : 5.4; };
export function noteMatShape(w, h) { const v = (w / h).toFixed(2); if (w > 300 && h > 60 && v >= 2 && v <= 9 && read(SHAPE) !== v) try { localStorage.setItem(SHAPE, v); } catch { /* full */ } }
/** Where the picture lies: {W, F: the frame, H: what is kept of the picture's height, x, y, w, h: the picture seen from there, matY}. */
export function placeMat(img, view, shape) {
  const W = PICTURES.mat.w, F = W / shape, s = Math.max(W / img.width, F / img.height) * view.zoom, w = img.width * s, h = img.height * s;
  const x = (W - w) * view.x, top = (F - h) * view.y;                        // the picture, seen from the frame
  const H = Math.min(PICTURES.mat.h, h), y = Math.min(0, Math.max(H - h, top + (H - F) / 2));   // the frame in the middle, where there is enough picture
  return { W, F, H, x, y, w, h, matY: H - F < 1 ? 50 : Math.round((y - top) / (H - F) * 100) };
}
/** {data, matY}: up to 1600 x 900 of the picture around the part in the frame, and the height that shows it. */
export function finishMat(img, view, shape) {
  const p = placeMat(img, view, shape);
  return { data: jpeg(p.W, p.H, PICTURES.mat.max, (g, k) => g.drawImage(img, p.x * k, p.y * k, p.w * k, p.h * k)), matY: p.matY };
}
function jpeg(w, h, max, draw) {
  const c = document.createElement('canvas');
  for (let scale = 1; scale > 0.4; scale *= 0.8) {
    c.width = Math.round(w * scale); c.height = Math.round(h * scale);
    const g = c.getContext('2d');
    g.fillStyle = '#0b0f18'; g.fillRect(0, 0, c.width, c.height);
    g.imageSmoothingQuality = 'high';
    draw(g, scale, c);
    for (const q of [0.88, 0.78, 0.66]) { const d = c.toDataURL('image/jpeg', q); if (d.length - JPEG.length <= max) return d; }
  }
  throw new Error('This picture is too detailed to share. Try another one.');
}
/** A picture that draw(canvas) draws (a proxy), as a JPEG that fits. */
export const finishDrawing = (kind, draw) => { const { w, h, max } = PICTURES[kind]; return jpeg(w, h, max, (g, k, c) => draw(c)); };
/** The finished picture as a JPEG that fits. */
export function finishPicture(kind, img, view) {
  const { w, h, max } = PICTURES[kind];
  return jpeg(w, h, max, (g, k, c) => drawPicture(c, img, view));
}
