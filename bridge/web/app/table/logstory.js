// Proliferate fork: the log in short. A turn as you would tell it: what was played, who attacked whom, what died, and the
// life totals at the end. Everything else (passes, "resolves", triggers, rules text, one line per point of damage) is
// counted, and one tap on the turn shows it (table.js renderLog). Nothing is thrown away: this only chooses what to draw.
// GPL-3.0-or-later; see NOTICE.md.

const NAME = '(.+?)';
const EVENT = [   // a line about one card, joined with the line before it when both say the same: "A, B and C die"
  [new RegExp(`^${NAME} dies$`), 'dies', 'die'],
  [new RegExp(`^${NAME} is put into the graveyard$`), 'leaves play', 'leave play'],
  [new RegExp(`^${NAME} is exiled$`), 'is exiled', 'are exiled'],
  [new RegExp(`^${NAME} returns to its owner's hand$`), "returns to its owner's hand", "return to their owners' hands"],
  [new RegExp(`^${NAME} enters the battlefield from the graveyard$`), 'comes back from the graveyard', 'come back from the graveyard'],
  [new RegExp(`^${NAME} is put into the library$`), 'goes into the library', 'go into the library'],
];
// engine lines without a kind of their own that change the game, or are all somebody did
const KEEP = /\b(?:conced|has lost|loses the game|has won|wins the game|extra turn|gains? control|foretold|mulliganed|monarch|initiative|countered|took back|outcome)/i;

/** ["Elf", "Elf", "Bear"] -> "Elf ×2 and Bear"; more than `most` names: "A, B, C and 4 more". */
export function names(list, most = 6) {
  const n = new Map();
  for (const x of list) n.set(x, (n.get(x) || 0) + 1);
  let L = [...n].map(([x, k]) => k > 1 ? `${x} ×${k}` : x);
  if (L.length > most) { const rest = [...n].slice(most - 1).reduce((s, [, k]) => s + k, 0); L = [...L.slice(0, most - 1), `${rest} more`]; }
  return L.length < 2 ? L.join('') : `${L.slice(0, -1).join(', ')} and ${L.at(-1)}`;
}

/**
 * lines: a turn's lines in order, {k, t, tag, who, card, def} as table.js plainLog makes them, note: 1 for the app's own words
 * (chat, a ping). me: your name. -> {lands: [card], rows: [{k, t, tag, me, d, v}]}; me: 1 = it is about you; d: what caused it;
 * v: the same as parts, for the pictures (logdraw.js). life: {player: {from, to}} over the turn.
 */
export function storyOf(lines, me) {
  const rows = [], lands = [], life = new Map(), hurt = new Map();   // hurt: damage whose loss of life has not come yet
  const onStack = [];   // what was cast or triggered this turn: "When Jungle Hollow enters, you gain 1 life" names it
  const you = p => p === 'You' || p === me, v = (p, a, b) => you(p) ? a : b;
  const add = (type, who, item, make, extra = {}) => {   // joined with the row before it when it is the same thing again
    const last = rows.at(-1);
    if (last && last.type === type && last.who === who) { last.items.push(item); return; }
    rows.push({ type, who, items: [item], make, ...extra });
  };
  for (const l of lines) {
    const t = String(l.t || ''); let m;
    if (l.k === 'quiet' || l.k === 'step' || l.skip) continue;
    if (l.k === 'trigger') { onStack.push(t.replace(/ triggers\b.*$/, '')); continue; }
    if (l.k === 'resolve') {   // (written after what it did)
      const all = `${t} ${l.d || ''}`, own = / resolves$/.test(t) ? t.slice(0, -9) : '', c = own || onStack.filter(n => all.includes(n)).sort((a, b) => b.length - a.length)[0] || onStack.at(-1);   // ("Radiation" doesn't name itself: the newest resolves first)
      { const i = onStack.lastIndexOf(c); if (i >= 0) onStack.splice(i, 1); }
      if (c && /\blife\b/i.test(all)) for (let i = rows.length - 1; i >= 0 && rows[i].type === 'life'; i--) if (rows[i].open) { rows[i].by.set(c, (rows[i].by.get(c) || 0) + rows[i].open); rows[i].open = 0; }
      continue;
    }
    if ((m = /^(.+?) rolled (\d+)$/.exec(t))) { add('roll', '', `${m[1]} ${m[2]}`, L => `Dice: ${L.items.join(', ')}`, { k: 'other' }); continue; }
    if (l.k === 'alert' || l.note) { rows.push({ type: 'as', k: l.k, t, tag: l.tag }); continue; }
    if (l.k === 'land') { if ((m = / plays? (.+)$/.exec(t))) lands.push(m[1]); continue; }
    if (l.k === 'cast') {
      if ((m = /^(.+?) (?:casts?|activates?) (.+?)(?: targeting .*)?$/.exec(t))) onStack.push(m[2]);
      if ((m = /^(.+?) casts? (.+)$/.exec(t))) add('cast', m[1], m[2], L => `${m1(L)} ${v(L.who, 'cast', 'casts')} ${names(L.items)}`, { k: 'cast', me: / targeting .*\bYou\b/.test(t) });
      else if ((m = /^(.+?) activates? (.+)$/.exec(t))) add('use', m[1], m[2], L => `${m1(L)} ${v(L.who, 'use', 'uses')} ${names(L.items)}`, { k: 'use', me: / targeting .*\bYou\b/.test(t) });
      else rows.push({ type: 'as', k: 'cast', t });
      continue;
    }
    const at = [...(l.k === 'attack' ? [`${l.who} assigned ${l.card} to attack ${l.def}`] : / assigned .+ to attack /.test(t) ? t.split(/\.\s+(?=\S+(?: \S+){0,4} assigned )/) : [])].map(s => /^(.+?) assigned (.+?) to attack (.+?)\.?$/.exec(s)).filter(Boolean);
    if (at.length) {
      for (const [, who, c, def] of at) {   // (c may be several cards; not taken apart: names have commas and "and" in them)
        const same = rows.find(r => r.type === 'attack' && r.who === who && r.def === def);
        if (same) same.items.push(c); else rows.push({ type: 'attack', who, def, items: [c], k: 'attack', me: you(def), make: L => `${m1(L)} ${v(who, 'attack', 'attacks')} ${def} with ${names(L.items, 5)}` });
      }
      continue;
    }
    if (l.k === 'block') { rows.push({ type: 'as', k: 'block', t }); continue; }
    if ((m = /^(.+?) discards? (.+)$/.exec(t)) && l.k === 'gone') { add('discard', m[1], m[2], L => `${m1(L)} ${v(L.who, 'discard', 'discards')} ${names(L.items)}`, { k: 'gone' }); continue; }
    if ((m = /\((-?\d+) → (-?\d+)\)$/.exec(t)) && /^life/.test(l.k)) {
      const p = t.replace(/ (?:gains?|loses?) \d+ life .*$/, ''), was = life.get(p);
      const a = Number(m[1]), b = Number(m[2]); life.set(p, { from: was ? was.from : a, to: b });
      let r; for (let i = rows.length - 1; i >= 0 && rows[i].type === 'life'; i--) if (rows[i].p === p) { r = rows[i]; break; }   // hits that come together are one line
      if (!r) rows.push(r = { type: 'life', p, from: a, by: new Map(), me: you(p) });
      r.to = b;
      const add = (c, n) => r.by.set(c, (r.by.get(c) || 0) + n);
      if (b < a && hurt.has(p)) { for (const [c, n] of hurt.get(p)) add(c, -n); hurt.delete(p); } else r.open = (r.open || 0) + b - a;   // its cause resolves in a moment
      continue;
    }
    if (l.k === 'damage') {
      if ((m = /^(.+?) deals (\d+) (?:non-combat |combat )?damage(?: \([^)]*\))? to (.+)$/.exec(t))) { if (!hurt.has(m[3])) hurt.set(m[3], new Map()); const h = hurt.get(m[3]); h.set(m[1], (h.get(m[1]) || 0) + Number(m[2])); }
      continue;
    }
    const ev = EVENT.map(([re, one, many]) => [re.exec(t), one, many]).find(e => e[0]);
    if (ev) { add(ev[1], '', ev[0][1], L => `${names(L.items, 8)} ${L.items.length > 1 ? ev[2] : ev[1]}`, { k: 'gone' }); continue; }
    if (l.k === 'gone' || l.k === 'other' && KEEP.test(t)) rows.push({ type: 'as', k: l.k, t, tag: l.k === 'gone' ? l.tag : '' });
  }
  function m1(L) { return L.who; }
  const out = [];
  for (const r of rows) {
    if (r.type === 'life') {
      if (r.from === r.to && !r.by.size) continue;
      const by = [...r.by].sort((x, y) => Math.abs(y[1]) - Math.abs(x[1])), d = by.slice(0, 3).map(([c, n]) => by.length > 1 ? `${c} ${n < 0 ? Math.abs(n) : '+' + n}` : c).join(', ') + (by.length > 3 ? ` and ${by.length - 3} more` : '');
      out.push({ k: r.to < r.from ? 'lifedown' : 'lifeup', t: `${r.p}: ${r.from} → ${r.to} life`, ...(d ? { d } : {}), ...(r.me ? { me: 1 } : {}), v: { type: 'life', p: r.p, from: r.from, to: r.to, by } });
      continue;
    }
    out.push({ k: r.k, t: r.make ? r.make(r) : r.t, ...(r.tag ? { tag: r.tag } : {}), ...(r.me ? { me: 1 } : {}), ...(r.make && r.type !== 'roll' ? { v: { type: r.type, who: r.who, items: r.items, def: r.def } } : {}) });
  }
  return { lands, rows: out, hurt, life };
}

/** Damage to a player that cost no life (poison): said on its own. players: their names, as the lines write them. */
export function poisonRows(story, players, me) {
  const out = [];
  for (const [p, h] of story.hurt) if (players.includes(p)) out.push({ k: 'damage', t: `${names([...h.keys()], 4)} ${h.size > 1 ? 'deal' : 'deals'} ${[...h.values()].reduce((a, b) => a + b, 0)} damage to ${p}`, ...(p === 'You' || p === me ? { me: 1 } : {}) });
  return out;
}
