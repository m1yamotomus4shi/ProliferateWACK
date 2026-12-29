// Nenuco's meeting point: friends and open tables. Made from Proliferate's relay for Cloudflare Workers, Copyright (C) 2026 Smiles; see NOTICE.md.
// Changed in this fork: no rooms and no game go through here. An invite, or the host's yes, only brings the game code; the two PCs connect directly (Meet.java, P2p.java).
// GPL-3.0-or-later (see bridge/LICENSE).
//
// One sleeping line for each open app (GET /friends). It passes on who is there, friend requests, invites, and the list of tables anybody may
// ask to join. Nothing free: every message is made anew here from checked parts, and the only words of a person in it are a cleaned name.
//
//   Who somebody is    The app has a secret key; the public half's fingerprint is the person ("id", 128 bits) and, shorter, the friend code
//                      (12 letters, 60 bits). Each new line gets a fresh question and signs it: a code or an id alone opens nothing.
//   Who hears what     Only two people who both have each other in their list. The lists are the apps' own: an app says its list when it connects.
//                      One-sided: "wants" = a friend request (told once per line), a friend who is removed while both are there = "gone", else only "off"; a blocked one never hears more than "off".
//   Open tables        A table is on the list only while its host's line is here and it has a free
//                      seat. The list says name, format, strength, seats; never the game code. Who wants in knocks; the host's yes brings the code.
//                      A knock may say the deck's bracket and commander (never its list); while it waits both can say a ready sentence: only its number passes.
//                      A host whose line is away for a moment keeps his table's number and who waits at his door (HOLD).
//                      One table for each person: who asks at a second one, or opens an own one, has left the first ("unknock" to its host).
//   What is kept       Nothing on disk. In memory, and on each line (so that it survives sleep), what its app said. Gone with the line.
//
//
// Messages (JSON, "t" = kind), app -> relay:  hi list state refuse invite uninvite answer table find knock deck say unknock let
//                              relay -> app:  prove ready on off ask unask gone no sent invite uninvite answer table tables knock said unknock let
import { cleanName } from './names.js';

const MIN = 60_000;
export const FRAME = 16 * 1024, MAX_FRIENDS = 200, MAX_WANTS = 20, MAX_BLOCKED = 200;
const LINES = 1000, LINES_PER_IP = 16, NEW_PER_MIN = 30;   // (a school or a flat is one address; LINES: we share 128 MB with every game, see FRIEND_LINES in the README)
const BURST = 60, RATE = 1 / 3000;                         // messages: 60 at once, then one in three seconds; over that the line is cut
const INVITES = 10, KNOCKS = 10, PER_IP = 3;               // a minute for each person; an address may do three times that
const SAYS = 10, SAY = 3, ANSWER = 1, SAID = 3;               // ready sentences: a minute for each person; a host has this many, who asks has this many (bridge/web/app/common/findgame.js); a host's to one who asks
const DECKS = 10;                                          // another deck while the host decides: a minute
const ASKS = 30, ASKS_MS = 10 * MIN;                       // friend requests handed over, for each address
const TABLES_PER_IP = 3, SHOWN = 60;
const HOLD = 15_000;                                       // so long a table whose room or host is away keeps its number and its visitors
const PROVE_MS = 20_000;
export const SILENT = 150_000;                             // apps say "P" every minute; it is answered without waking us
const HOST_SILENT = 95_000;                                // a table whose host missed one "P" (his PC sleeps?) is not offered
const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const ID = /^[A-Za-z0-9_-]{22}$/, CODE = /^[A-HJ-NP-Z2-9]{12}$/, GAME = /^[A-HJKMNP-TV-Z2-9]{12}$/;   // GAME = a game code (Meet.java)

const text = new TextEncoder();
const b64 = b => btoa(String.fromCharCode(...b)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const unb64 = (s, n) => { try { const b = Uint8Array.from(atob(String(s).replace(/-/g, '+').replace(/_/g, '/')), c => c.charCodeAt(0)); return b.length === n ? b : null; } catch { return null; } };
const pick = (list, re, max) => new Set((Array.isArray(list) ? list : []).filter(x => typeof x === 'string' && re.test(x)).slice(0, max));
/** Whose table it is, for a fair list: an IPv6 connection often has many /64 (address.js), so its /48 counts. */
const home = ip => ip.endsWith('::/64') ? ip.split(':').slice(0, 3).join(':') : ip;
/** Is it the list this line has? (A number, so that it survives sleep and nobody is told twice.) */
export const sum = t => { let h = 1; for (let i = 0; i < t.length; i++) h = Math.imul(h, 31) + t.charCodeAt(i) | 0; return h || 1; };
/** What a knock may tell about a deck: its bracket, up to two commanders. (Signs of card names only; the app shows a name only if a card has it.) */
const CARD = /^[\p{L}\p{M}\d ',.\-:!?&"/()+*_\u2019]{1,80}$/u;
const deckOf = d => {
  if (!d || typeof d !== 'object') return null;
  const bracket = whole(d.bracket, 1, 5), commander = (Array.isArray(d.commander) ? d.commander : []).slice(0, 2).filter(x => typeof x === 'string' && CARD.test(x));
  return bracket || commander.length ? { ...(bracket ? { bracket } : {}), ...(commander.length ? { commander } : {}) } : null;
};
const whole = (n, from, to) => Number.isInteger(n) && n >= from && n <= to ? n : 0;

/** What is signed: made for this relay and this one line, so it is worth nothing anywhere else. */
export const question = (host, nonce) => `proliferate-friends/1\n${host}\n${nonce}`;

/** A public key -> the person: {id, code}. */
export async function person(key) {
  const h = new Uint8Array(await crypto.subtle.digest('SHA-256', key));
  let code = '';
  for (let i = 0, bits = 0, have = 0; code.length < 12; i++) { bits = (bits << 8 | h[i]) & 0xffff; have += 8; while (have >= 5 && code.length < 12) { have -= 5; code += ALPHABET[bits >> have & 31]; } }
  return { id: b64(h.subarray(0, 16)), code };
}

/**
 * A list of ids or codes, all of one length, as one string: 200 friends take 4 KB. (As a Set they took 14, and we have 128 MB for all games.)
 */
export class Names {
  constructor(size, all = '') { this.size = size; this.all = typeof all === 'string' ? all : [...all].join(''); }
  has(x) { if (typeof x !== 'string' || x.length !== this.size) return false; for (let i = this.all.indexOf(x); i >= 0; i = this.all.indexOf(x, i + 1)) if (i % this.size === 0) return true; return false; }
  *[Symbol.iterator]() { for (let i = 0; i < this.all.length; i += this.size) yield this.all.slice(i, i + this.size); }
}

export class People {
  /** relay: {ctx, conns, send(c, text), end(c, code, why), keep(c, now, must)}; tools: {rate(map, who, max, ms, now), same(a, b)} */
  constructor(relay, { rate, same, lines }) {
    Object.assign(this, { relay, rate, same, max: lines || LINES });
    this.by = new Map();                                   // id -> line
    this.codes = new Map();                                // friend code -> line
    this.wanted = new Map();                               // friend code -> the lines that asked for it
    this.held = new Map();                                 // id of a host who is away for a moment -> {table, until}
    this.news = new Map(); this.invites = new Map(); this.knocks = new Map(); this.asks = new Map(); this.says = new Map(); this.decks = new Map();
    this.timer = 0;
  }

  get lines() { let n = 0; for (const c of this.relay.conns.values()) if (c.kind === 'friend') n++; return n; }

  /** May this address have one more line? null = yes. */
  refuses(ip, now) {
    if (!this.rate(this.news, ip, NEW_PER_MIN, MIN, now)) return 'slow down';
    let all = 0, mine = 0;
    for (const c of this.relay.conns.values()) if (c.kind === 'friend') { all++; if (c.ip === ip) mine++; }
    return mine >= LINES_PER_IP || all >= this.max ? 'too many connections' : null;
  }

  opened(c, host) {
    Object.assign(c, this.fresh());
    c.nonce = b64(crypto.getRandomValues(new Uint8Array(24)));
    c.host = host;
    this.say(c, { t: 'prove', n: c.nonce });
  }

  fresh() { return { p: null, links: new Set(), asked: new Set(), tokens: BURST }; }

  say(c, m) { this.relay.send(c, JSON.stringify(m)); }
  save(c) { this.relay.keep(c, Date.now(), true); }

  // ------------------------------------------------------------------ sleep

  /** Onto the line's attachment (16 KB at most): lists as one string each. */
  pack(c) {
    if (!c.p) return { nonce: c.nonce, host: c.host };
    const p = c.p;
    return { p: { ...p, friends: p.friends.all, wants: p.wants.all, blocked: p.blocked.all } };
  }

  unpack(c, a) {
    Object.assign(c, this.fresh(), { nonce: a.nonce, host: a.host });
    if (!a.p) return;
    c.p = { ...a.p, friends: new Names(22, a.p.friends), wants: new Names(12, a.p.wants), blocked: new Names(12, a.p.blocked) };
    this.enter(c);
  }

  /** All lines are here again after sleep: who sees whom, without telling anybody anything. */
  relink() {
    for (const c of this.by.values()) for (const id of c.p.friends) { const q = this.by.get(id); if (q && q !== c && this.mutual(c, q)) { c.links.add(q); q.links.add(c); } }
  }

  // ------------------------------------------------------------------ messages

  async message(c, t) {
    const now = Date.now();
    if (t === 'P') return this.relay.send(c, 'P');         // (only if it was not answered on the way)
    c.tokens = Math.min(BURST, c.tokens + (now - c.last) * RATE);
    c.last = now;
    if (c.tokens-- < 1) return this.relay.end(c, 1008, 'too many messages');
    let m;
    try { m = JSON.parse(t); } catch { m = null; }
    if (!m || typeof m !== 'object' || typeof m.t !== 'string') return this.relay.end(c, 1002, 'bad message');
    if (!c.p) return this.prove(c, m);
    const f = DO.get(m.t);
    if (f) f.call(this, c, m, now);                        // (unknown: a newer app; ignored)
  }

  /** The answer to our question: the public key, and our question signed with the secret one. */
  async prove(c, m) {
    if (m.t !== 'hi' || c.proving) return this.relay.end(c, 1002, 'expected hi');
    c.proving = true;
    const key = unb64(m.key, 65), sig = unb64(m.sig, 64);
    let ok = false, who = null;
    if (key && sig) try {
      const k = await crypto.subtle.importKey('raw', key, { name: 'ECDSA', namedCurve: 'P-256' }, false, ['verify']);
      ok = await crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, k, sig, text.encode(question(c.host, c.nonce)));
      who = await person(key);
    } catch { ok = false; }
    if (!this.relay.conns.has(c.ws)) return;               // (gone meanwhile)
    if (!ok) return this.relay.end(c, 4003, 'not proven');
    const before = this.by.get(who.id), were = before ? [...before.links] : [];
    if (before) { this.leave(before, true); this.relay.end(before, 4000, 'replaced'); }
    c.p = { ...who, name: cleanName(m.name), s: m.s === 'game' ? 'game' : 'online', table: null, look: false, told: 0, knock: '', at: '', host: c.host, ...(m.web === true ? { web: true } : {}) };
    this.lists(c, m);
    this.enter(c);
    this.save(c);
    this.say(c, { t: 'ready', v: 1, id: who.id, code: who.code, name: c.p.name });
    this.relate(c);
    for (const q of were) if (!c.links.has(q)) this.say(q, { t: 'off', id: who.id });
  }

  lists(c, m) {
    const friends = pick(m.friends, ID, MAX_FRIENDS), wants = pick(m.wants, CODE, MAX_WANTS);
    friends.delete(c.p.id); wants.delete(c.p.code);
    Object.assign(c.p, { friends: new Names(22, friends), wants: new Names(12, wants), blocked: new Names(12, pick(m.blocked, CODE, MAX_BLOCKED)) });
  }

  enter(c) {
    this.by.set(c.p.id, c); this.codes.set(c.p.code, c);
    for (const x of c.p.wants) { let s = this.wanted.get(x); if (!s) this.wanted.set(x, s = new Set()); s.add(c); }
  }

  unlist(c) { for (const x of c.p.wants) { const s = this.wanted.get(x); if (s && s.delete(c) && !s.size) this.wanted.delete(x); } }

  /** The line is over (quiet: the same person has a new one, whose own list decides who hears what). */
  leave(c, quiet) {
    const p = c.p;
    if (!p || this.by.get(p.id) !== c) return;
    this.by.delete(p.id); this.codes.delete(p.code);
    for (const q of this.wanted.get(p.code) || []) q.asked.delete(p.id);   // (their requests are told again to the next line)
    this.unlist(c);
    for (const q of c.links) { q.links.delete(c); if (!quiet) this.say(q, { t: 'off', id: p.id }); }
    c.links.clear();
    p.at = '';                                             // (his seat has a line of its own)
    this.leaves(c);
    if (p.table) { this.held.set(p.id, { table: p.table, until: Date.now() + HOLD }); this.changed(); }
  }

  // ------------------------------------------------------------------ who has whom

  /** Out of the door, or of the seat he was promised, wherever that is: the host there hears it. */
  leaves(c) {
    delete c.p.said;
    for (const id of new Set([c.p.knock, c.p.at])) { const h = id && this.by.get(id); if (h) this.say(h, { t: 'unknock', from: c.p.id }); }
    c.p.knock = c.p.at = '';
  }

  has(a, b) { return a.p.friends.has(b.p.id) || a.p.wants.has(b.p.code); }
  apart(a, b) { return a.p.blocked.has(b.p.code) || b.p.blocked.has(a.p.code); }
  mutual(a, b) { return this.has(a, b) && this.has(b, a) && !this.apart(a, b); }
  on(to, c) { this.say(to, { t: 'on', id: c.p.id, code: c.p.code, name: c.p.name, s: c.p.s }); }

  /** After a new line or a new list: everybody it concerns. */
  relate(c) {
    const all = new Set(c.links), p = c.p;
    for (const id of p.friends) all.add(this.by.get(id));
    for (const w of p.wants) all.add(this.codes.get(w));
    for (const q of this.wanted.get(p.code) || []) all.add(q);
    all.delete(undefined); all.delete(c);
    for (const q of all) this.pair(c, q);
  }

  pair(a, b) {
    if (this.mutual(a, b)) {
      a.asked.delete(b.p.id); b.asked.delete(a.p.id);
      if (!a.links.has(b)) { a.links.add(b); b.links.add(a); this.on(a, b); this.on(b, a); }
      return;
    }
    const were = a.links.delete(b);
    if (were) { b.links.delete(a); this.say(a, { t: 'off', id: b.p.id }); this.say(b, { t: 'off', id: a.p.id }); }
    if (this.apart(a, b)) { a.asked.delete(b.p.id); b.asked.delete(a.p.id); return; }   // blocked: the other one only sees "not online"
    for (const [x, y] of [[a, b], [b, a]]) {
      // ("gone" only while both are there and had each other until now: else it would tell anybody with an old id who is online)
      if (x.p.friends.has(y.p.id) && were) this.say(x, { t: 'gone', id: y.p.id });
      if (!x.p.wants.has(y.p.code)) { if (x.asked.delete(y.p.id)) this.say(y, { t: 'unask', id: x.p.id }); }   // (taken back)
      else if (!x.asked.has(y.p.id) && this.rate(this.asks, x.ip, ASKS, ASKS_MS, Date.now())) { x.asked.add(y.p.id); this.say(y, { t: 'ask', id: x.p.id, code: x.p.code, name: x.p.name }); }
    }
  }

  /** The other end, if it is really there: a PC that fell asleep is noticed here at the latest. */
  there(c, id) {
    const q = this.by.get(id);
    if (!q || !c.links.has(q)) return null;
    if (this.silent(q, Date.now())) { this.relay.end(q, 1001, 'no answer'); return null; }
    return q;
  }

  silent(c, now, max = SILENT) {
    const p = this.relay.ctx.getWebSocketAutoResponseTimestamp(c.ws);
    return now - Math.max(c.seen, p ? p.getTime() : 0) > max;
  }

  /** Every sweep: lines that never said who they are, and those that went silent. */
  sweep(now) {
    for (const c of [...this.relay.conns.values()]) if (c.kind === 'friend' && (c.p ? this.silent(c, now) : now - c.at > PROVE_MS)) this.relay.end(c, 1001, 'no answer');
    if (this.held.size || [...this.by.values()].some(c => c.p.look || c.p.knock)) this.changed();   // (a table whose host fell asleep goes)
    for (const m of [this.news, this.invites, this.knocks, this.asks, this.says, this.decks]) for (const [who, times] of m) if (now - times[times.length - 1] > ASKS_MS) m.delete(who);
  }

  /** Somebody at the door, for the host. web = in a browser, with a key for this visit only: nobody to add or to block. */
  atDoor(q) { return { t: 'knock', from: q.p.id, code: q.p.code, name: q.p.name, ...(q.p.web ? { web: true } : {}), ...(q.p.deck ? { deck: q.p.deck } : {}), ...(q.p.words ? { words: true } : {}) }; }   // (words = their app shows a ready sentence)

  often(map, c, max, now) { return this.rate(map, c.p.id, max, MIN, now) && this.rate(map, 'ip ' + c.ip, max * PER_IP, MIN, now); }

  // ------------------------------------------------------------------ open tables

  /** A table others may see: its host is there, a seat is free. */
  open(c) {
    const t = c.p.table;
    return !!t && t.free > 0 && !this.silent(c, Date.now(), HOST_SILENT);
  }

  /** At this table nobody is let in any more ('full', 'gone'), or not at this moment ('wait': its host or its room is away since a moment). '' = open. */
  shut(id, now) {
    const h = this.by.get(id), t = h && h.p.table;
    if (!h) { const x = this.held.get(id); return x && x.until > now ? 'wait' : 'gone'; }
    if (!t) return this.held.has(id) && this.held.get(id).until > now ? 'wait' : 'gone';
    if (!t.free) return 'full';
    if (this.open(h)) { h.away = 0; return ''; }
    h.away ||= now + HOLD;
    return h.away > now ? 'wait' : 'gone';
  }

  rows(c) {
    const list = [];
    for (const q of this.by.values()) if (q !== c && q.p.table && this.open(q) && !this.apart(c, q)) list.push(q);
    // the newest first, and every home's first table before anybody's second: many tables from one place don't hide the others
    const nth = new Map(), turn = new Map();
    list.sort((a, b) => b.p.table.at - a.p.table.at);
    for (const q of list) { const at = home(q.ip), n = nth.get(at) || 0; nth.set(at, n + 1); turn.set(q, c.links.has(q) ? -1 : n); }
    return list.sort((a, b) => turn.get(a) - turn.get(b)).slice(0, SHOWN).map(q => {
      const { id, format, power, bracket, people, free, v } = q.p.table;
      return { id, name: q.p.name, format, power, ...(bracket ? { bracket } : {}), people, free, ...(v ? { v } : {}), ...(c.links.has(q) ? { friend: true } : {}) };
    });
  }

  tables(c) {
    const now = JSON.stringify({ t: 'tables', list: this.rows(c) });
    const h = sum(now);
    if (h !== c.p.told) { c.p.told = h; this.save(c); this.relay.send(c, now); }
  }

  /** Something about the tables changed: whoever looks at the list gets the new one, whoever waits at a door that is gone hears it. */
  changed() {
    if (this.timer) return;
    this.timer = setTimeout(() => {
      this.timer = 0;
      const now = Date.now();
      let again = false;
      for (const [id, x] of this.held) if (x.until <= now) this.held.delete(id);
      for (const c of [...this.by.values()]) {
        if (c.p.look) this.tables(c);
        if (c.away && this.open(c)) c.away = 0;
        if (!c.p.knock) continue;
        const why = this.shut(c.p.knock, now), h = this.by.get(c.p.knock);
        if (why === 'wait') again = true;
        if (!why || why === 'wait') continue;
        c.p.knock = '';
        this.save(c);
        this.say(c, { t: 'let', ok: false, why });
        if (h) this.say(h, { t: 'unknock', from: c.p.id });
      }
      if (again && !this.later) this.later = setTimeout(() => { this.later = 0; this.changed(); }, HOLD / 3);
    }, 250);
  }
}

const DO = new Map(Object.entries({
  list(c, m) {
    this.unlist(c);
    this.lists(c, m);
    this.enter(c);
    this.save(c);
    this.relate(c);
    for (const id of [...c.asked]) {
      const q = this.by.get(id);
      if (q && c.p.wants.has(q.p.code)) continue;
      c.asked.delete(id);
      if (q && !c.p.friends.has(id)) this.say(q, { t: 'unask', id: c.p.id });   // (taken back)
    }
    if (c.p.look || c.p.table) this.changed();             // (blocked: gone from each other's list)
  },
  state(c, m) {
    const s = m.s === 'game' ? 'game' : 'online', name = m.name === undefined ? c.p.name : cleanName(m.name);
    if (s === c.p.s && name === c.p.name) return;
    const named = name !== c.p.name;
    Object.assign(c.p, { s, name });
    this.save(c);
    for (const q of c.links) this.on(q, c);
    if (named && c.p.table) this.changed();
  },
  refuse(c, m) {
    const q = this.by.get(m.to);
    if (q && q.p.wants.has(c.p.code)) this.say(q, { t: 'no', code: c.p.code });
  },
  invite(c, m, now) {
    const no = why => this.say(c, { t: 'sent', to: String(m.to).slice(0, 22), ok: false, why });
    const free = whole(m.free, 1, 5);
    if (!GAME.test(m.code) || !free) return no('room');
    if (!this.often(this.invites, c, INVITES, now)) return no('slow');
    const q = this.there(c, m.to);
    if (!q) return no('away');
    this.say(q, { t: 'invite', from: c.p.id, name: c.p.name, code: m.code, free, format: m.format === 'constructed' ? 'constructed' : 'commander',
      ...(m.format !== 'constructed' && whole(m.bracket, 1, 5) ? { bracket: m.bracket } : {}), ...(whole(m.people, 2, 6) ? { people: m.people } : {}) });
    this.say(c, { t: 'sent', to: q.p.id, ok: true });
  },
  uninvite(c, m) { const q = this.there(c, m.to); if (q) this.say(q, { t: 'uninvite', from: c.p.id }); },
  answer(c, m) { const q = this.there(c, m.to); if (q) this.say(q, { t: 'answer', from: c.p.id, ok: m.ok === true }); },
  table(c, m) {
    const held = this.held.get(c.p.id), was = c.p.table || held && held.until > Date.now() && held.table, no = why => { c.p.table = null; this.save(c); if (was) this.changed(); this.say(c, { t: 'table', ok: false, why }); };
    if (m.open !== true) { this.held.delete(c.p.id); if (was) { c.p.table = null; this.save(c); this.changed(); } return; }
    const people = whole(m.people, 2, 6);
    if (!GAME.test(m.code)) return no('room');
    if (!people) return no('bad');
    if (!c.p.table) { let mine = 0; for (const q of this.by.values()) if (q.p.table && q.ip === c.ip) mine++; if (mine >= TABLES_PER_IP) return no('many'); }
    c.p.table = { id: was ? was.id : b64(crypto.getRandomValues(new Uint8Array(9))), at: was ? was.at : Date.now(), code: m.code, format: m.format === 'constructed' ? 'constructed' : 'commander',
      power: whole(m.power, 1, 3), ...(m.format !== 'constructed' && whole(m.bracket, 1, 5) ? { bracket: m.bracket } : {}), people, free: whole(m.free, 1, people - 1), hold: whole(m.hold, 1, 5),
      ...(whole(m.v, 1, 999) ? { v: m.v } : {}), ...(was && was.pinged ? { pinged: true } : {}) };   // (v = the app's room protocol; power = for apps before 0.3.8, which know no brackets; hold = seats promised to somebody who is on the way)
    this.held.delete(c.p.id);
    if (c.p.knock || c.p.at) this.leaves(c);               // (one table for each person)
    this.save(c);
    this.changed();
    this.say(c, { t: 'table', ok: true });
    if (held) for (const q of this.by.values()) if (q.p.knock === c.p.id) this.say(c, this.atDoor(q));   // (his new line knows nobody at his door)
  },
  find(c, m) {
    c.p.look = m.on === true;
    c.p.told = 0;
    if (c.p.look) this.tables(c); else this.save(c);
  },
  knock(c, m, now) {
    const no = why => this.say(c, { t: 'let', ok: false, why });
    if (c.p.table) return no('own');
    if (!this.often(this.knocks, c, KNOCKS, now)) return no('slow');
    const h = [...this.by.values()].find(q => q !== c && q.p.table && q.p.table.id === m.table);
    if (!h || !this.open(h) || this.apart(c, h)) return no('gone');
    if (c.p.knock !== h.p.id || c.p.at) this.leaves(c);
    c.p.knock = h.p.id;
    c.p.deck = deckOf(m.deck) || undefined; c.p.words = m.w === 1 || undefined;
    this.save(c);
    this.say(h, this.atDoor(c));
  },
  /** Who waits at a door brings another deck: the host sees it at once. */
  deck(c, m, now) {
    const h = c.p.knock && this.by.get(c.p.knock);
    if (!h || !this.often(this.decks, c, DECKS, now)) return;
    c.p.deck = deckOf(m.deck) || undefined;
    this.save(c);
    this.say(h, this.atDoor(c));
  },
  /** A ready sentence, by its number: the host's to somebody at his door (three at most), or their one answer to it. Nothing else gets through. */
  say(c, m, now) {
    if (m.to === undefined) {
      const h = c.p.knock && this.by.get(c.p.knock);
      if (!h || !c.p.said || c.p.said.answered || !whole(m.n, 1, ANSWER)) return;
      c.p.said.answered = true;
      this.save(c);
      return this.say(h, { t: 'said', from: c.p.id, n: m.n });
    }
    const q = this.by.get(m.to), n = whole(m.n, 1, SAY), had = q && q.p.said ? q.p.said.count : 0;
    if (!q || q.p.knock !== c.p.id || !q.p.words || !c.p.table || !n || had >= SAID || n === 1 && !c.p.table.bracket || !this.often(this.says, c, SAYS, now)) return;
    q.p.said = { count: had + 1 };
    this.save(q);
    this.say(q, { t: 'said', n, ...(c.p.table.bracket ? { b: c.p.table.bracket } : {}) });
  },
  unknock(c) {
    this.leaves(c);
    this.save(c);
  },
  /** The host lets somebody in who asked (only then does the room's code go out), or not. */
  let(c, m) {
    const q = this.by.get(m.to);
    if (!q || q.p.knock !== c.p.id) { if (typeof m.to === 'string' && ID.test(m.to)) this.say(c, { t: 'unknock', from: m.to }); return; }   // (gone meanwhile: the host keeps no seat for him)
    const ok = m.ok === true && !!c.p.table && this.open(c);
    q.p.knock = '';
    if (ok) q.p.at = c.p.id;
    this.save(q);
    if (m.ok === true && !ok) this.say(c, { t: 'unknock', from: q.p.id });
    this.say(q, ok ? { t: 'let', ok: true, code: c.p.table.code, host: c.p.code, ...(/^[A-Za-z0-9_-]{16,64}$/.test(m.pass) ? { pass: m.pass } : {}) } : { t: 'let', ok: false, why: m.ok === true ? 'gone' : m.why === 'busy' ? 'busy' : 'no' });
  },
}));
