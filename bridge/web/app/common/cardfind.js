// Proliferate: My Collection, finding cards, the part without a page: the view (search, filters, order, groups), its words, the rows of a grouped list. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
// (bridge/test/web/cardfind.check.mjs; the server's side: docs/APP-API.md "My Collection", CollectionFind.java)
import { num, windowOf } from './collection.js';

export const SORTS = [['name', 'Name'], ['price', 'Price'], ['value', 'Value of all copies'], ['count', 'How many you own'], ['new', 'Newest added'], ['mv', 'Mana value'], ['color', 'Color'], ['set', 'Set'], ['rarity', 'Rarity']];
export const GROUPS = [['', 'No'], ['color', 'By color'], ['type', 'By card type'], ['set', 'By set'], ['rarity', 'By rarity'], ['deck', 'By deck'], ['place', 'By my groups'], ['lead', 'Commanders first']];
export const ROLES = [['ramp', 'Ramp'], ['draw', 'Card draw'], ['removal', 'Removal'], ['wipes', 'Board wipes'], ['protection', 'Protection'], ['win', 'Ways to win']];
export const TYPES = ['Creature', 'Instant', 'Sorcery', 'Artifact', 'Enchantment', 'Planeswalker', 'Land', 'Battle'];
export const RARITY = [['C', 'Common'], ['U', 'Uncommon'], ['R', 'Rare'], ['M', 'Mythic rare'], ['S', 'Special'], ['L', 'Basic land']];
export const COLORS = [['W', 'White'], ['U', 'Blue'], ['B', 'Black'], ['R', 'Red'], ['G', 'Green']];
const LISTS = ['types', 'subs', 'sets', 'rarity', 'roles', 'mv'];
const word = (list, k) => (list.find(x => x[0] === k) || [k, k])[1];

/** A view: q search, place where, sort, dir ('' | 'back'), group, f filters (only the ones that are set). */
export const newView = () => ({ q: '', place: '', sort: 'name', dir: '', group: '', f: {} });

/** A saved view, or whatever stands there: only what this version knows is taken. The search text is never kept. */
export function readView(text) {
  const v = newView();
  let o = null;
  try { o = JSON.parse(text); } catch { /* none */ }
  if (!o || typeof o !== 'object') return v;
  if (typeof o.place === 'string') v.place = o.place;
  if (SORTS.some(s => s[0] === o.sort)) v.sort = o.sort;
  if (o.dir === 'back') v.dir = 'back';
  if (GROUPS.some(g => g[0] === o.group)) v.group = o.group;
  const f = o.f && typeof o.f === 'object' ? o.f : {};
  for (const k of LISTS) if (Array.isArray(f[k])) { const l = f[k].filter(x => typeof x === 'string'); if (l.length) v.f[k] = l; }
  if (typeof f.colors === 'string' && /^[WUBRG]*$/.test(f.colors)) { v.f.colors = f.colors; if (f.exact === true) v.f.exact = true; }
  for (const k of ['lead', 'foil']) if (f[k] === true) v.f[k] = true;
  for (const k of ['from', 'to']) if (Number.isFinite(f[k]) && f[k] >= 0) v.f[k] = f[k];
  if (f.copies === 2 || f.copies === 5) v.f.copies = f.copies;
  return v;
}
export const saveView = v => JSON.stringify({ place: v.place, sort: v.sort, dir: v.dir, group: v.group, f: v.f });

/** The address of one part of the list. */
export function askFor(v, offset, limit, extra = {}) {
  const p = new URLSearchParams({ q: v.q, place: v.place, sort: v.sort, offset, limit, ...extra });
  if (v.dir) p.set('dir', v.dir);
  if (v.group) p.set('group', v.group);
  if (Object.keys(v.f).length) p.set('f', JSON.stringify(v.f));
  return '/cards?' + p;
}

/** A value on or off in one of the filters with many; an empty filter is gone. */
export function toggle(f, k, value) {
  const l = f[k] || [], n = l.includes(value) ? l.filter(x => x !== value) : [...l, value];
  if (n.length) f[k] = n; else delete f[k];
  return f;
}
/** A color on or off. '' = colorless; no color and not colorless = the filter is gone. */
export function toggleColor(f, c) {
  if (c === '') { if (f.colors === '') delete f.colors; else f.colors = ''; } else {
    const has = f.colors || '', n = [...'WUBRG'].filter(x => (x === c) !== has.includes(x)).join('');
    if (n) f.colors = n; else delete f.colors;
  }
  if (!f.colors) delete f.exact;
  return f;
}

const some = (l, many) => l.length > 2 ? `${l.length} ${many}` : l.join(' or ');
const money = n => '$' + (Number.isInteger(n) ? n : n.toFixed(2));
/** The chips over the list, one per filter: [{key, text}]. setName(code) names a set; placeName the place. */
export function chips(v, setName = c => c, placeName = () => '') {
  const f = v.f, out = [], add = (key, text) => out.push({ key, text });
  if (v.place) add('place', placeName(v.place) || 'One place');
  if (f.lead) add('lead', 'Commanders');
  if (f.colors !== undefined) add('colors', f.colors === '' ? 'Colorless' : (f.exact ? 'Exactly ' : 'Fits in ') + [...f.colors].map(c => word(COLORS, c)).join(', '));
  if (f.types) add('types', some(f.types, 'card types'));
  if (f.subs) add('subs', some(f.subs, 'creature types'));
  if (f.roles) add('roles', some(f.roles.map(r => word(ROLES, r)), 'jobs'));
  if (f.mv) add('mv', 'Mana value ' + [...f.mv].sort().map(x => x === '7' ? '7+' : x).join(', '));
  if (f.rarity) add('rarity', some(f.rarity.map(r => word(RARITY, r)), 'rarities'));
  if (f.sets) add('sets', some(f.sets.map(setName), 'sets'));
  if (f.from !== undefined || f.to !== undefined) add('price', f.from === undefined ? `Up to ${money(f.to)}` : f.to === undefined ? `${money(f.from)} or more` : `${money(f.from)} to ${money(f.to)}`);
  if (f.copies) add('copies', f.copies === 2 ? 'More than one copy' : 'More than four copies');
  if (f.foil) add('foil', 'Foil');
  return out;
}
/** Takes one chip off. */
export function drop(v, key) {
  if (key === 'place') v.place = ''; else if (key === 'price') { delete v.f.from; delete v.f.to; } else { delete v.f[key]; if (key === 'colors') delete v.f.exact; }
  return v;
}
/** How many filters stand behind "More filters" (Commanders and Where have their own buttons). */
export const hiddenFilters = v => chips(v).filter(c => c.key !== 'lead' && c.key !== 'place').length;

/**
 * The lines on the screen: every group has a header, a closed one nothing else. groups as the server sends them, closed: a Set of keys.
 * at(i) = {group} | {row, group}: row = which card of the whole list. lineOf(row) = where that card stands, -1 = in a closed group.
 */
export function rowsOf(groups, closed, total) {
  if (!groups || !groups.length) return { count: total, at: i => ({ row: i }), lineOf: r => r };
  const start = [];   // {line, row, names, group}
  let line = 0, row = 0;
  for (const g of groups) { const shut = closed.has(g.key); start.push({ line, row, group: g, shut }); line += 1 + (shut ? 0 : g.names); row += g.names; }
  const find = (key, v) => { let a = 0, b = start.length - 1; while (a < b) { const m = (a + b + 1) >> 1; if (start[m][key] <= v) a = m; else b = m - 1; } return start[a]; };
  return {
    count: line,
    at: i => { const s = find('line', i); return i === s.line ? { group: s.group, closed: s.shut } : { row: s.row + i - s.line - 1, group: s.group }; },
    lineOf: r => { const s = find('row', r); return s.shut ? -1 : s.line + 1 + r - s.row; },
  };
}
/** Many groups start closed: the headers alone are the overview. */
export const startsClosed = groups => groups && groups.length > 12 ? new Set(groups.map(g => g.key)) : new Set();

export { windowOf };
export const dollars = n => n === undefined || n === null ? '' : n >= 1000 ? '$' + num(Math.round(n)) : '$' + Number(n).toFixed(2);

/** What stays of a filter for the copies that get moved: the parts of it that belong to a copy, not to the card. */
export function scope(v) {
  const f = {};
  for (const k of ['sets', 'rarity', 'foil']) if (v.f[k]) f[k] = v.f[k];
  return JSON.stringify({ place: v.place, f });
}
/** The chosen cards for the server: Map name -> scope, as parts. */
export function parts(chosen) {
  const by = new Map();
  for (const [n, s] of chosen) { if (!by.has(s)) by.set(s, []); by.get(s).push(n); }
  return [...by].map(([s, names]) => ({ names, ...JSON.parse(s) }));
}
