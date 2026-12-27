// Proliferate fork: the app in another language. Everything inside stays English (the rules engine's questions, the code that
// reads them, what goes to the other players); the words change at the very last moment, as they land on THIS screen. So each
// player at a table has their own language, and no button depends on a translation. GPL-3.0-or-later; see NOTICE.md.
//
//   assets/lang/es/app.txt    our own words: "English<tab>Spanish" (tools/lang/README.md says how to add some)
//   assets/lang/es/engine.bin  the rules engine's messages (tools/lang/engine.py)
//   assets/lang/es/names.bin, 00.bin...  the cards (tools/lang/cards.py)
//
// In a key %1, %2 stand for anything (a name, a number); <1>…</1> is the first piece of markup inside the sentence, <2/> one
// without words (a picture, a button). A sentence that is not known stays English as a whole. translate="no" on an element
// leaves it alone (chat, names people typed). "Draw@@.tstand" is the word inside that part of the page only.

const KEY = 'app.settings';
const BASE = new URL('../assets/lang/', import.meta.url);
export const LANGS = [['auto', 'Automatic'], ['en', 'English'], ['es', 'Español']];

const saved = () => { try { return (JSON.parse(localStorage.getItem(KEY)) || {}).lang || 'auto'; } catch { return 'auto'; } };
/** 'en' or 'es': the setting, else what the device speaks. */
export function pick(set = saved(), device = navigator.languages?.length ? navigator.languages : [navigator.language || 'en']) {
  if (set !== 'auto') return LANGS.some(l => l[0] === set) ? set : 'en';
  return /^es\b/i.test(device[0] || '') ? 'es' : 'en';
}
export let lang = typeof document === 'undefined' ? 'en' : pick();

/** English | Español, as two buttons (home screen, first question): the names stay in their own language. */
export const langButtons = () => LANGS.slice(1).map(([v, t]) => `<button type="button" translate="no" lang="${v}" data-lang="${v}" aria-pressed="${v === lang}">${t}</button>`).join('');

// ------------------------------------------------------------------ the words
const exact = new Map(), names = new Map(), types = new Map(), lines = new Map(), local = new Map(), english = new Map();
const buckets = new Map();   // a word of the pattern -> [pattern]
const spots = new Map();     // a word that means something else in some places -> [[selector, word]]
let seen = new Map();        // what was asked before -> answer or null
export const missing = new Set();   // for the checks: what stayed English

const WORD = /[A-Za-z][A-Za-z'’]+/g;
const reEsc = s => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

/** "%1 more <1>cards</1>" as something that can be compared. */
export function compile(key, out, weight = 0) {
  const marks = [], slots = [];
  let g = 0, re = '^', lit = '';
  for (const p of key.split(/(%\d|<\/?\d+\/?>)/)) {
    let m;
    if ((m = /^%(\d)$/.exec(p))) { const at = slots.findIndex(s => s[0] === m[1]); if (at >= 0) re += `\\${slots[at][1]}`; else { slots.push([m[1], ++g]); re += '([^\\n]+?)'; } }
    else if ((m = /^<(\d+)>$/.exec(p))) { marks.push([m[1], ++g]); re += '<(\\d+)>'; }
    else if ((m = /^<\/(\d+)>$/.exec(p))) re += `</\\${marks.find(x => x[0] === m[1])[1]}>`;
    else if ((m = /^<(\d+)\/>$/.exec(p))) { marks.push([m[1], ++g]); re += '<(\\d+)/>'; }
    else { re += reEsc(p); lit += ' ' + p; }
  }
  return { re: new RegExp(re + '$'), out, marks, slots, words: lit.match(WORD) || [], size: lit.length + weight, weak: lit.replace(/[^A-Za-z]/g, '').length <= 6 || /^(?:[A-Za-z]+ (?:target )?%1|%1 [A-Za-z]+)$/.test(key), counts: COUNTS.test(key) };
}
function addPattern(key, out, weight) {
  const p = compile(key, out, weight);
  if (!p.words.length) return;
  const w = p.words.reduce((a, b) => (buckets.get(b)?.length || 0) < (buckets.get(a)?.length || 0) || b.length > a.length + 3 ? b : a);
  if (!buckets.has(w)) buckets.set(w, []);
  buckets.get(w).push(p);
}
export function add(key, out, weight = 0) {
  const at = key.indexOf('@@');
  if (at > 0) { const k = key.slice(0, at); if (!spots.has(k)) spots.set(k, []); spots.get(k).push([key.slice(at + 2), out]); return; }
  if (/%\d|<\d/.test(key)) addPattern(key, out, weight); else if (!exact.has(key) || weight) exact.set(key, out);
}

export const normLine = s => s.replace(/\([^()]*\)/g, ' ').replace(/’/g, "'").replace(/−/g, '-').toLowerCase().replace(/\s+/g, ' ').trim().replace(/\.+$/, '');
export const fnv = s => { let h = 0x811c9dc5; for (const b of new TextEncoder().encode(s)) h = Math.imul(h ^ b, 0x01000193) >>> 0; return h; };
const dot = (en, es) => /[.!?"”)]$/.test(en) ? es : es.replace(/\.$/, '');

/** One text in the player's language, or null when nobody translated it. */
export function find(s) {
  if (seen.has(s)) return seen.get(s);
  let r = look(s); if (r != null) r = r.replace(YOU, '$1$2ti');
  if (seen.size > 30000) seen = new Map();
  seen.set(s, r);
  return r;
}
/** The same for a text at this place of the page. */
const here = (s, e) => { const l = spots.get(s); if (l && e) for (const [sel, out] of l) if (e.closest(sel)) return out; return find(s); };
/** Names people chose: they stay, also when a card or a word is called the same. */
export const people = list => { if (lang === 'en') return; let n = 0; for (const p of list) if (p && !exact.has(p) && !/^(?:Opponent|Player) \d+$/.test(p)) { exact.set(p, p); n++; } if (n) seen = new Map(); };
const onScreen = new Set();   // cards whose name was just shown: their rules text is fetched too
const KINDS = /^(?:(?:Basic|Legendary|Snow|Token|Artifact|Enchantment|Creature|Land|Kindred|Planeswalker) ?)+$/;
const cap = s => s[0].toUpperCase() + s.slice(1);
function basic(s) {
  const e = exact.get(s); if (e != null) return e;
  const n = names.get(s) ?? types.get(s); if (n != null) { if (names.has(s)) onScreen.add(s); return n; }
  if (s.length > 3) { const n = normLine(s), l = lines.get(n) ?? (local.size ? local.get(fnv(n).toString(16)) : null); if (l != null) return dot(s, l); }
  let o;
  if ((o = /^([A-Z][a-z]+(?: [A-Z][a-z]+)*), ([A-Z][^,]*)\.?$/.exec(s)) && KINDS.test(o[1]) && (o = basic(`${o[1]} — ${o[2].replace(/\.$/, '')}`)) != null) return o + (s.endsWith('.') ? '.' : '');   // as it is read out: "Enchantment, Aura Curse."
  if ((o = /^(.+?) (?:—|-) (.+)$/.exec(s)) && KINDS.test(o[1])) {   // a type line no card has: "Artifact Creature — Elf Robot"
    const a = types.get(o[1]) ?? exact.get(o[1]), b = o[2].split(' ').map(x => types.get(x) || x).reverse(); if (a) return `${a} — ${b.map((x, i) => i ? x.toLowerCase() : x).join(' ')}`;
  }
  if ((o = /^(Opponent|Player) (\d+)$/.exec(s))) return `${o[1] === 'Player' ? tr('player').replace(/^./, c => c.toUpperCase()) : tr('Opponent')} ${o[2]}`;
  const c = s[0];
  if (c >= 'A' && c <= 'Z' && (o = exact.get(c.toLowerCase() + s.slice(1))) != null) return cap(o);
  if (c >= 'a' && c <= 'z' && (o = exact.get(cap(s))) != null) return o[0].toLowerCase() + o.slice(1);
  return null;
}
/** What a very short pattern ("%1 card", "to %1") may stand around: a number, a name, or something that is known. */
const fits = v => { v = v.trim(); return /^[^a-z]*$/.test(v.replace(/<[^>]*>/g, '')) || basic(v.replace(/^<(\d+)>(.*)<\/\1>$/, '$2')) != null || list(v) != null || v.length < 60 && byPattern(v) != null || /^(?:<\d+>)?[“"]?[A-Z]/.test(v) && !/[.!?:;]/.test(v) && v.split(/\s+/).every(w => !/^[a-z]/.test(w) || SMALL.has(w)); };
const SMALL = new Set(['of', 'the', 'and', 'to', 'in', 'for', 'a', 'an', 'from', 'on', 'with', 'at', 'by', 'de', 'la', 'del', 'el']);
const COUNTS = /^[·+:, ]*%1 (?:cards?|lands?|life|damage|dmg|poison|energy|decks?|AI|friends?|more|swaps?|swap%2|fix|fixes|games?|copies|names|times|minutes?|hours?|draws?|yours|permanents?|creatures?|players?|turns?|cards%2|mana)\W*(?:%2)?$/;
function byPattern(s, weak = false) {
  const words = new Set(s.match(WORD) || []), all = [];
  for (const w of words) for (const p of buckets.get(w) || []) if (p.words.every(x => words.has(x))) all.push(p);
  all.sort((a, b) => b.size - a.size);
  for (const p of all) {
    if (p.weak !== weak) continue;
    const m = p.re.exec(s); if (!m) continue;
    if (p.slots.some(([, g]) => !balanced(m[g]) || weak && !fits(m[g])) || p.counts && /[a-z]/.test(m[p.slots[0][1]].replace(/<[^>]*>/g, ''))) continue;
    return p.out.replace(/%(\d)|<(\/?)(\d+)(\/?)>/g, (x, slot, a, mark, b) => {
      if (slot) { const v = m[(p.slots.find(q => q[0] === slot) || [])[1]]; return v == null ? '' : say(v); }
      const n = m[(p.marks.find(q => q[0] === mark) || [])[1]]; return n == null ? '' : `<${a}${n}${b}>`;
    });
  }
  return null;
}
const balanced = t => { const open = []; for (const m of t.matchAll(/<(\/?)(\d+)(\/?)>/g)) if (m[3]) continue; else if (!m[1]) open.push(m[2]); else if (open.pop() !== m[2]) return false; return !open.length; };
/** "Elf ×2, Bear and Sol Ring": only when every one of them is known. */
function list(s) {
  if (!/, | and | or /.test(s) || s.includes('\n')) return null;
  const parts = s.split(/(, and | and |, or | or |, )/), out = [];
  for (let i = 0; i < parts.length; i++) {
    if (i % 2) { out.push(/and/.test(parts[i]) ? ' y ' : /or/.test(parts[i]) ? ' o ' : ', '); continue; }
    const w = /^(<(\d+)>)(.+)(<\/\2>)$/.exec(parts[i]), m = /^(.*?)( [×x]\d+)?$/.exec(w ? w[3] : parts[i]), t = basic(m[1]) ?? (/^\d/.test(m[1]) ? byPattern(m[1]) ?? byPattern(m[1], true) : null) ?? (/^\d+( more)?$/.test(m[1]) ? m[1].replace('more', 'más') : null);
    if (t == null) return null;
    out.push((w ? w[1] : '') + t + (m[2] || '') + (w ? w[4] : ''));
  }
  return out.join('').replace(/ y (?=h?i(?!e))/gi, ' e ').replace(/ o (?=h?o)/gi, ' u ');
}
/** "a Tú" -> "a ti", also with <2>…</2> around the word. */
const YOU = /(?<![\wáéíóúñ])((?:a|contra|de|para|por|sobre|sin) )((?:<\d+>)?)[Tt]ú(?![\wáéíóúñ]| [a-z])/g;
function look(s) {
  if (!/[A-Za-z]{2}/.test(s)) return null;
  let m = /^((?:<\d+\/>\s*)*)(.*?)((?:\s*<\d+\/>)*)$/s.exec(s), r = basic(s);
  if (r == null && m && (m[1] || m[3]) && m[2] && (r = basic(m[2])) != null) r = m[1] + r + m[3];
  for (const by of ['; ', ' - ']) if (r == null && s.includes(by)) { const p = s.split(by).map(x => find(x.trim())); if (p.every(x => x != null)) r = p.join(by); }   // "Sol Ring - Select target creature"
  r ??= byPattern(s) ?? list(s);
  if (r != null) return r;
  if ((m = /^((?:<\d+\/>\s*)*)(.*?)((?:\s*<\d+\/>)*)$/s.exec(s)) && (m[1] || m[3]) && m[2]) return (r = find(m[2])) == null ? null : m[1] + r + m[3];   // pictures around it
  if ((m = /^(.+?)(\s*(?:[:…,;.!]|\.\.\.| ×\d+| \(\d+\)))$/s.exec(s)) && (r = find(m[1])) != null) return r + m[2];
  if ((m = /^(<(\d+)>)(.+)(<\/\2>)$/s.exec(s)) && !m[3].includes(`<${m[2]}>`)) return (r = find(m[3])) == null ? null : m[1] + r + m[4];
  if ((m = /^([^A-Za-z<]+)(.+)$/s.exec(s)) && /[A-Z]/.test(m[2][0]) && (r = find(m[2])) != null) return m[1] + r;
  if ((m = /^([^<]+?)<(\d+)>( [^<]+)<\/\2>((?:\s*<\d+\/>)*)$/.exec(s)) && (r = find(m[1] + m[3])) != null) {   // common/compact.js: the first sentence, the rest behind "more"
    const n = (m[1].match(/[.!?](?=\s|$)/g) || []).length, ends = [...r.matchAll(/[.!?](?=\s|$)/g)], cut = n && ends[n - 1] ? ends[n - 1].index + 1 : -1;
    if (cut > 0 && cut < r.length) return `${r.slice(0, cut)}<${m[2]}>${r.slice(cut)}</${m[2]}>${m[4]}`;
  }
  if ((r = byPattern(s, true)) != null) return r;
  const bits = s.split(/(<(\d+)>.*?<\/\2>)/s);   // several marked pieces side by side: "<1>You</1> <2>Plains</2>"
  if (bits.length > 4 && bits.every((b, i) => i % 3 !== 0 || !/[A-Za-z]{2}/.test(b))) {
    let hit = 0; const t = bits.filter((b, i) => i % 3 !== 2).map((b, i) => { const x = i % 2 ? find(b) : null; if (x != null) hit++; return x ?? b; });
    if (hit) return t.join('');
  }
  for (const by of [/( · | — |\n)/, /( - )/, /((?<=[a-z\d)”"][.!?]) (?=[A-Z“"<\d]))/, /(: )/]) {   // several things in one: each on its own
    const parts = s.split(by); if (parts.length < 3 || !parts.every((p, i) => i % 2 || balanced(p))) continue;
    let hit = 0; const t = parts.map((p, i) => { if (i % 2 || !p) return p; const x = find(p); if (x != null) hit++; return x ?? p; });
    if (hit) return t.join('');
  }
  if (/\b[Tt]ap\b/.test(s) && (r = find(s.replace(/\bTap\b/g, 'Click').replace(/\btap\b/g, 'click'))) != null)   // the wording for a finger (touchText)
    return r.replace(/([Hh])az clic (?:en )?/g, (x, h) => h === 'H' ? 'Toca ' : 'toca ').replace(/\bclic\b/g, 'toque').replace(/\bClic\b/g, 'Toque');
  return null;
}
/** The text in the player's language, or as it is. */
export const say = s => { const m = /^(\s*)(.*?)(\s*)$/s.exec(String(s ?? '')); return m[2] ? m[1] + (find(m[2]) ?? m[2]) + m[3] : String(s ?? ''); };
/** For code that needs a word itself. English: the word as it is. */
export const tr = s => lang === 'en' ? s : say(s);
/** A name somebody typed in their language -> the card's English name (search, deck lists). */
export const englishName = s => english.get(String(s).trim().toLowerCase()) || null;
export const spanishName = n => names.get(n) || null;
/** English names whose translated name has these words in it. */
export function namesLike(q, most = 40) {
  const w = bare(q).split(/\s+/).filter(Boolean), out = []; if (!w.length || lang === 'en') return out;
  for (const [en, es] of names) { const b = bare(es); if (w.every(x => b.includes(x))) { out.push([b.startsWith(w[0]) ? 0 : 1, es.length, en]); } }
  return out.sort((a, b) => a[0] - b[0] || a[1] - b[1]).slice(0, most).map(x => x[2]);
}
/** A deck list with card names in the player's language -> the English names the rules engine knows (the other lines stay). */
export function englishList(text) {
  if (lang === 'en' || !english.size) return text;
  return String(text).split('\n').map(l => {
    const m = /^(\s*(?:\d+\s*[xX]?\s+)?)(.+?)(\s*(?:(?:\([A-Za-z0-9]{2,6}\)|\[[^\]]*\]|\*[^*]*\*|<[^>]*>|#).*)?)(\r?)$/.exec(l); if (!m) return l;
    if (!/\d/.test(m[1]) && HEADS[bare(m[2]).replace(/:$/, '')]) return HEADS[bare(m[2]).replace(/:$/, '')] + m[4];
    const both = m[2].split(/\s*\/\/?\s*/), en = names.has(m[2]) ? null : english.get(m[2].toLowerCase()) || (both.length > 1 ? english.get(both[0].toLowerCase()) : null);
    return en ? m[1] + en + m[3] + m[4] : l;
  }).join('\n');
}
const HEADS = { comandante: 'Commander', comandantes: 'Commander', mazo: 'Deck', banquillo: 'Sideboard', companero: 'Companion' };
/** Card names for a search box: the ones that match in the player's language first, then what the server found. */
export const mixNames = (q, found, most) => [...new Set([...namesLike(q, Math.ceil(most * .75)), ...(found || [])])].slice(0, most);
/** The card has this text in its name, in English or in the player's language. */
export const nameHas = (name, q) => { const s = String(name || ''), b = bare(q); return bare(s).includes(b) || lang !== 'en' && bare(names.get(s) || '').includes(b); };

// pictures of cards printed in the player's language (Settings), else the English one
let pics = null;
export const picsLang = () => { if (pics == null) try { pics = lang !== 'en' && (JSON.parse(localStorage.getItem(KEY)) || {}).langPics ? lang : ''; } catch { pics = ''; } return pics; };
/** The best printing in that language Scryfall has a real picture of, or null. scry: the caller's own (slowed down) question. */
export async function langPrint(card, scry, t) {
  const l = picsLang(); if (!l || !card.name || /["\\]/.test(card.name)) return null;
  const r = await scry(`/cards/search?unique=prints&order=released&q=${encodeURIComponent(`!"${card.name}" lang:${l}`)}`, t);
  const good = ((r && r.data) || []).filter(j => j.lang === l && /scan|lowres/.test(j.image_status || ''));
  const rank = j => (j.image_status === 'highres_scan' ? 2 : 0) + (j.set === String(card.set || '').toLowerCase() ? 1 : 0);
  return good.sort((a, b) => rank(b) - rank(a))[0] || null;
}
const bare = s => String(s).toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '');

// ------------------------------------------------------------------ the page
const TEXT = new Set(['B', 'I', 'EM', 'STRONG', 'SPAN', 'A', 'U', 'S', 'SMALL', 'KBD', 'CODE', 'MARK', 'SUP', 'SUB', 'TIME', 'Q']);
const NOT = new Set(['SCRIPT', 'STYLE', 'TEXTAREA', 'NOSCRIPT', 'TEMPLATE', 'IFRAME']);
const ATTRS = ['title', 'aria-label', 'placeholder', 'data-tip', 'alt', 'label', 'aria-description', 'aria-valuetext', 'data-mlabel', 'data-short', 'data-full', 'data-tiny', 'data-why', 'data-word'];
const done = new WeakMap();        // text node -> what we wrote there
const source = new WeakMap();      // text node or element -> what it said before: asked again when more words are there
let redo = false;
const doneAttr = new WeakMap();    // element -> {attribute: what we wrote}
const off = e => NOT.has(e.nodeName) || e.getAttribute?.('translate') === 'no' || e.isContentEditable;
const symbol = e => e.classList?.contains('tw-pip') ? e.title : '';
const hasText = e => { for (const n of e.childNodes) if (n.nodeType === 3 && /[A-Za-z]/.test(n.data)) return true; return false; };

/** An element's inside as one sentence with markers; reg gets the elements. '' when part of it is already translated. */
export function sentence(e, reg = [], root = true) {
  let s = '';
  for (const n of e.childNodes) {
    if (n.nodeType === 3) { if (done.get(n) === n.data && /[A-Za-z]/.test(n.data)) throw sentence; s += n.data.replace(/[<>]/g, c => c === '<' ? '‹' : '›').replace(/\s+/g, ' '); }
    else if (n.nodeType === 1) {
      if (n.classList?.contains('tw-pips')) { for (const p of n.children) s += symbol(p); reg.pips = n; continue; }
      const i = reg.push(n), x = TEXT.has(n.nodeName) && !off(n) && n.textContent.trim();
      s += x ? `<${i}>${sentence(n, reg, false)}</${i}>` : `<${i}/>`;
    }
  }
  return s;
}
const mark = t => { const n = document.createTextNode(t); done.set(n, t); return n; };
function fill(e, s, reg) {   // the translated sentence back into the element, with the same pieces of markup
  const at = [], all = [...e.childNodes]; let i = 0;
  const pips = new Map(); for (const n of all) if (n.nodeType === 1 && n.classList?.contains('tw-pips')) for (const p of n.children) pips.set(p.title, p);
  const text = t => {
    for (const p of t.split(/((?:\{[^{}]+\})+)/)) {
      if (!p) continue;
      if (p[0] === '{' && reg.pips) { const w = reg.pips.cloneNode(false); for (const x of p.match(/\{[^{}]+\}/g)) { const c = (pips.get(x) || reg.pips.firstElementChild).cloneNode(true); if (!pips.has(x)) { c.title = x; c.textContent = x.slice(1, -1); } w.append(c); } at.push(w); } else at.push(mark(p));
    }
  };
  for (let m; (m = /<(\d+)(\/?)>/.exec(s.slice(i)));) {
    text(s.slice(i, i + m.index)); i += m.index + m[0].length;
    const x = reg[m[1] - 1];
    if (!m[2]) { const end = s.indexOf(`</${m[1]}>`, i); if (x) fill(x, s.slice(i, end), reg); i = end + m[1].length + 3; }
    if (x) at.push(x);
  }
  text(s.slice(i));
  const keep = new Set(at);
  for (const n of all) if (n.nodeType === 1 && !keep.has(n) && !n.classList.contains('tw-pips') && !n.textContent.trim()) at.push(n);   // a picture is never lost
  e.replaceChildren(...at);
}
const note = s => { if (missing.size < 5000 && /[a-z]{2}/i.test(s)) missing.add(s); };
function attrs(e) {
  for (const a of ATTRS) {
    const v = e.getAttribute(a); if (!v) continue;
    const d = doneAttr.get(e), same = d?.[a] === v; if (same && !redo) continue;
    const t = (same ? d['=' + a] : v).trim(), r = here(t.replace(/\s+/g, ' '), e) ?? find(t);
    if (r == null) { note(t); continue; }
    if (r === v) continue;
    if (d) { d[a] = r; d['=' + a] = t; } else doneAttr.set(e, { [a]: r, ['=' + a]: t });
    e.setAttribute(a, r);
  }
}
function textNode(n) {
  let v = n.data; const mine = done.get(n) === v; if (mine && (!redo || !source.has(n)) || !/[A-Za-z]{2}/.test(v)) return;
  if (mine) v = source.get(n);
  const m = /^(\s*)(.*?)(\s*)$/s.exec(v), r = here(m[2].replace(/\s+/g, ' '), n.parentElement);
  if (r == null) { note(m[2]); return; }
  const o = n.parentElement;
  if (/^[a-z]/.test(m[2]) && /^(?:B|I|EM|STRONG)$/.test(o?.nodeName) && o.parentElement && /[a-z]{3} *$/.test(o.previousSibling?.data || '') && done.get(o.previousSibling) !== o.previousSibling.data) return;   // a word inside a sentence that stays English if (o?.nodeName === 'OPTION' && !o.hasAttribute('value')) o.value = o.textContent;   // what the choice is called inside
  const t = m[1] + r + m[3]; done.set(n, t); source.set(n, v); if (t !== n.data) n.data = t;
}
function whole(e) {   // a sentence with bold words or symbols in it, as one
  if (!e.firstElementChild || !hasText(e)) return;
  const was = source.get(e);
  if (redo && was && was.text === e.textContent) { const r = find(was.m[2]); if (r != null && r !== was.r) { fill(e, was.m[1] + r + was.m[3], was.reg); was.r = r; was.text = e.textContent; } return; }
  let s; const reg = [];
  try { s = sentence(e, reg); } catch (x) { if (x === sentence) return; throw x; }
  if (s.length > 1500) return;
  const m = /^(\s*)(.*?)(\s*)$/s.exec(s), r = find(m[2]);
  if (r != null) { fill(e, m[1] + r + m[3], reg); source.set(e, { m, r, reg, text: e.textContent }); }
}
// a card's name where it is the title: the English one stays under it, small
const TITLES = '.tw-ins-head > b, .tw-show-name > b, [data-cardname]';
function both(e) {
  if (!e.matches?.(TITLES) || e.nextElementSibling?.classList.contains('en-name')) return;
  const en = e.textContent.trim(), es = names.get(en); if (!es || es === en) return;
  const s = document.createElement('small'); s.className = 'en-name'; s.setAttribute('translate', 'no'); s.lang = 'en'; s.textContent = en; e.after(s);
}
export function walk(e) {
  if (e.nodeType === 3) { if (e.parentElement && !e.parentElement.closest('[translate="no"]')) textNode(e); return; }
  if (e.nodeType !== 1 || off(e)) return;
  attrs(e); both(e); whole(e);
  for (let n = e.firstChild, next; n; n = next) { next = n.nextSibling; if (n.nodeType === 3) textNode(n); else if (n.nodeType === 1) walk(n); }
}
let watcher = null;
const watchOpts = { childList: true, characterData: true, subtree: true, attributes: true, attributeFilter: ATTRS };
function changed(list) {
  const seenNow = new Set(), asked = new Set();
  for (const r of list) {
    const t = r.target;
    if (r.type === 'attributes') { if (t.isConnected && !t.closest('[translate="no"]')) attrs(t); continue; }
    if (r.type === 'characterData') { if (t.isConnected && done.get(t) !== t.data) walk(t); continue; }
    if (!r.addedNodes.length || !t.isConnected) continue;
    if (t.nodeType === 1 && t.closest('[translate="no"]')) continue;
    if (t.nodeType === 1 && !off(t) && !asked.has(t)) { let up = t; while (TEXT.has(up.nodeName) && up.parentElement && hasText(up.parentElement)) up = up.parentElement; asked.add(t); both(t); whole(up); }
    for (const n of r.addedNodes) if (n.isConnected && !seenNow.has(n)) { seenNow.add(n); walk(n); }
  }
  watcher?.takeRecords();   // our own changes
  fetchShown();
}
const fetchShown = () => { if (onScreen.size) { const l = [...onScreen]; onScreen.clear(); wantCards(l); } };
/** Everything that is waiting, now (before something on the page is measured). */
export const flush = () => { if (watcher) { const l = watcher.takeRecords(); if (l.length) changed(l); } };

// ------------------------------------------------------------------ the cards
const shards = new Map(), have = new Set();
let again = 0;
async function unpack(url) {
  const r = await fetch(url); if (!r.ok) throw new Error(`${url} ${r.status}`);
  return new Response(r.body.pipeThrough(new DecompressionStream('gzip'))).text();
}
const later = () => { again ||= setTimeout(() => { again = 0; seen = new Map(); redo = true; try { walk(document.documentElement); } finally { redo = false; } watcher?.takeRecords(); fetchShown(); }, 60); };
/** These cards are on the screen: get their rules text too. */
export function wantCards(list) {
  if (lang === 'en') return;
  const by = new Map();
  for (const n of list) if (n && !have.has(n)) { have.add(n); const i = fnv(n) % 48; if (!by.has(i)) by.set(i, new Set()); by.get(i).add(n); }
  for (const [i, set] of by) {
    if (!shards.has(i)) shards.set(i, unpack(new URL(`${lang}/${String(i).padStart(2, '0')}.bin`, BASE)).catch(() => ''));
    shards.get(i).then(text => {
      let hit = 0;
      for (const n of set) {
        const at = text.startsWith(n + '|') ? 0 : text.indexOf(`\n${n}|`) + 1; if (!at && !text.startsWith(n + '|')) continue;
        const p = text.slice(at, (text.indexOf('\n', at) + 1 || text.length + 1) - 1).split('|');
        for (const l of p.slice(3)) { const q = l.indexOf('='); local.set(l.slice(0, q), l.slice(q + 1)); hit++; }
      }
      if (hit) later();
    });
  }
}

const pairs = (text, weight) => { for (const l of text.split('\n')) { const i = l.indexOf('\t'); if (i > 0 && l[0] !== '#') add(l.slice(0, i), l.slice(i + 1), weight); } };
function cardWords(text) {
  const [n = '', t = '', l = ''] = text.split('\n\f\n');
  for (const [map, part] of [[names, n], [types, t], [lines, l]]) for (const x of part.split('\n')) { const i = x.indexOf('|'); if (i > 0) map.set(x.slice(0, i), x.slice(i + 1)); }
  for (const [en, es] of names) { const k = es.toLowerCase(); if (!english.has(k)) english.set(k, en); }
}
/** For the checks: another language with these texts, without a page. */
export function use(l, { app = '', names: n = '' }) { lang = l; for (const m of [exact, names, types, lines, local, english, buckets, spots]) m.clear(); seen = new Map(); pairs(app, 1000); cardWords(n); }

async function start() {
  const root = document.documentElement;
  root.lang = lang; root.classList.add('lang-wait');
  const go = setTimeout(() => root.classList.remove('lang-wait'), 1500);   // never a blank page
  const get = u => fetch(new URL(`${lang}/${u}`, BASE)).then(r => r.ok ? r.text() : '').catch(() => '');
  const css = document.createElement('link'); css.rel = 'stylesheet'; css.href = new URL(`${lang}/style.css`, BASE); (document.head || root).append(css);   // the words that are in the style sheets
  const cards = unpack(new URL(`${lang}/names.bin`, BASE)).catch(() => ''), engine = unpack(new URL(`${lang}/engine.bin`, BASE)).catch(() => '');
  pairs(await get('app.txt'), 1000);
  walk(root); watcher = new MutationObserver(changed); watcher.observe(root, watchOpts);
  clearTimeout(go); root.classList.remove('lang-wait');
  pairs(await engine, 0);
  cardWords(await cards);
  seen = new Map(); later();
}
export const ready = lang === 'en' || typeof MutationObserver === 'undefined' ? Promise.resolve() : start();
if (typeof window !== 'undefined') window.__lang = { lang, missing, find, wantCards, ready };
