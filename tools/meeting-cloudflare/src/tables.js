// Nenuco's meeting point: games. A host's app and its friends' apps both connect OUT to here, and what one says is passed to the other, so nobody
// needs an open port. Written for this fork; the frames follow the idea of Proliferate's relay.js, Copyright (C) 2026 Smiles; see NOTICE.md.
// GPL-3.0-or-later (see bridge/LICENSE).
//
// Everything passed on is encrypted between the players' apps (bridge/src/mtgar/bridge/Tunnel.java) with keys that never come here. This program
// sees: a room's number (made from the game code, which can't be reckoned back), who is in it by address, and how much is said. It keeps none of it.
//
//   host  -> here   "H1 <room> <key>"               my room; the key lets the same app take it back after its line broke
//                   "M<n>:<text>" lines, "\n" between  to friend n (several friends in one message: only messages count for the free plan)
//                   "C<n>"                           close friend n
//   here  -> host   "K" yes · "O<n>" a friend came · "M<n>:<text>" from friend n · "C<n>" friend n left
//   friend -> here  "G1 <room>", then text to the host;   here -> friend  "K" yes, then text from the host
//   both            "P" are you there? (Cloudflare answers it without waking us; free)
//
// Closed with: 4000 replaced · 4404 no such room · 4409 somebody else has that room · 4410 the host is gone · 4429 too many · 4503 today's share is used up
const MIN = 60_000, HOUR = 60 * MIN, MB = 1024 * 1024;
const ROOM = /^[0-9a-f]{32}$/, KEY = /^[\w-]{32,64}$/, TEXT = /^[\w-]+$/;
const HOST_FRAME = MB, GUEST_FRAME = 128 * 1024;
const MAX_GUESTS = 12, MAX_ROOMS = 200;                    // (5 seats and 6 spectators)
const ROOMS_PER_IP = 3, GUESTS_PER_IP = 16, NEW_PER_MIN = 40, WRONG = 20, WRONG_MS = 10 * MIN;
const HOST_RATE = 50 / 1000, HOST_BURST = 1500;            // messages: an app bundles what it says and stays far under this; over it the line is cut
const GUEST_RATE = 20 / 1000, GUEST_BURST = 600;
const ROOM_LIFE = 12 * HOUR, ROOM_BYTES = 1024 * MB, SAY_FIRST = 20_000, SILENT = 3 * MIN;
const IP_DAY = 200_000;                                    // messages a day for one address: about fifty games
const BEHIND = 2 * MB, BEHIND_ALL = 40 * MB;               // who has not taken this much is cut; so is the worst one when all together have too much (we have 128 MB)
const SAVE = 500;

export class Tables {
  constructor(hub, { rate, same, kv, day, ipDay }) {
    Object.assign(this, { hub, rate, same, kv, max: day || 1_500_000, ipMax: ipDay || IP_DAY });   // (the plan's day: 100,000 requests = 2,000,000 messages; the rest is for the friends list and games that run)
    this.rooms = new Map();                                // room -> {host, guests: Map(n -> conn)}
    this.news = new Map(); this.wrong = new Map(); this.ips = new Map();
    const d = kv.get('day');                               // the only thing kept: how many messages there were today
    this.today = d && d.day === this.date() ? d : { day: this.date(), n: 0 };
  }
  date(now = Date.now()) { return Math.floor(now / (24 * HOUR)); }

  count(ip, n) {
    const day = this.date();
    if (this.today.day !== day) { this.today = { day, n: 0 }; this.ips.clear(); }
    const before = this.today.n;
    this.today.n += n;
    if (Math.floor(before / SAVE) !== Math.floor(this.today.n / SAVE)) this.kv.put('day', this.today);
    const mine = (this.ips.get(ip) || 0) + n;
    this.ips.set(ip, mine);
    return mine <= this.ipMax;
  }

  /** May this address open one more line? Null = yes. */
  refuses(ip, now) {
    if (this.today.day === this.date(now) && this.today.n >= this.max) return [503, 'day is full'];
    if (!this.rate(this.news, ip, NEW_PER_MIN, MIN, now) || (this.ips.get(ip) || 0) > this.ipMax) return [429, 'slow down'];
    let mine = 0;
    for (const c of this.hub.conns.values()) if (c.kind === 'table' && c.ip === ip) mine++;
    return mine >= ROOMS_PER_IP + GUESTS_PER_IP ? [429, 'too many connections'] : null;
  }

  most(c) { return c.key ? HOST_FRAME : GUEST_FRAME; }
  opened(c) { c.tokens = GUEST_BURST; c.filled = c.at; this.count(c.ip, 20); }   // (a new line costs as much as twenty messages)

  // what must be known again after sleep
  pack(c) { return { room: c.room, key: c.key, n: c.n, next: c.next, bytes: c.bytes }; }
  unpack(c, a) { Object.assign(c, { room: a.room, key: a.key, n: a.n, next: a.next, bytes: a.bytes, filled: Date.now(), tokens: a.key ? HOST_BURST : GUEST_BURST }); }
  relink() {
    const all = [...this.hub.conns.values()].filter(c => c.kind === 'table' && c.room);
    for (const c of all) if (c.key) this.rooms.set(c.room, { host: c, guests: new Map() });
    for (const c of all) if (!c.key) { const r = this.rooms.get(c.room); if (r) r.guests.set(c.n, c); else this.hub.end(c, 4410, 'host gone'); }
  }

  message(c, t) {
    const now = Date.now();
    if (t === 'P') return this.hub.send(c, 'P');
    const host = !!c.key;
    c.tokens = Math.min(host ? HOST_BURST : GUEST_BURST, c.tokens + (now - c.filled) * (host ? HOST_RATE : GUEST_RATE)); c.filled = now;
    if (c.tokens-- < 1 || !this.count(c.ip, 1)) return this.hub.end(c, 1008, 'too many messages');
    if (!c.room) return this.first(c, t, now);
    const r = this.rooms.get(c.room);
    if (!r) return this.hub.end(c, 4410, 'host gone');
    r.host.bytes += t.length;
    if (r.host.bytes > ROOM_BYTES || now - r.host.at > ROOM_LIFE) return this.hub.end(r.host, 4429, 'room is over');
    if (!host) return TEXT.test(t) ? this.pass(r.host, 'M' + c.n + ':' + t) : this.hub.end(c, 1002, 'bad message');
    if (t[0] === 'C') { const g = r.guests.get(Number(t.slice(1))); if (g) this.hub.end(g, 4000, 'closed by the host'); return; }
    if (t[0] !== 'M') return this.hub.end(c, 1002, 'bad message');
    for (const line of t.slice(1).split('\n')) {
      const at = line.indexOf(':'), text = line.slice(at + 1);
      if (at < 1 || at > 9 || !TEXT.test(text)) return this.hub.end(c, 1002, 'bad message');
      const g = r.guests.get(Number(line.slice(0, at)));   // (gone meanwhile: nothing to do)
      if (g) this.pass(g, text);
    }
  }

  first(c, t, now) {
    const [kind, room, key, more] = t.split(' ');
    if (more !== undefined || !ROOM.test(room || '')) return this.hub.end(c, 1002, 'bad message');
    const r = this.rooms.get(room);
    if (kind === 'H1' && KEY.test(key || '')) {
      if (r && !this.same(r.host.key, key)) return this.hub.end(c, 4409, 'taken');
      if (r) this.hub.end(r.host, 4000, 'replaced');       // (its friends' lines end with it: they come back to the new one)
      let mine = 0;
      for (const x of this.rooms.values()) if (x.host.ip === c.ip) mine++;
      if (mine >= ROOMS_PER_IP || this.rooms.size >= MAX_ROOMS) return this.hub.end(c, 4429, 'too many rooms');
      Object.assign(c, { room, key, next: 1, bytes: 0, tokens: HOST_BURST });
      this.rooms.set(room, { host: c, guests: new Map() });
    } else if (kind === 'G1' && key === undefined) {
      if (!r) {
        this.rate(this.wrong, c.ip, WRONG, WRONG_MS, now);
        return this.hub.end(c, 4404, 'no such room');
      }
      if (r.guests.size >= MAX_GUESTS) return this.hub.end(c, 4429, 'room is full');
      Object.assign(c, { room, n: r.host.next++ });
      r.guests.set(c.n, c);
      this.hub.keep(r.host);
      this.hub.send(r.host, 'O' + c.n);
    } else return this.hub.end(c, 1002, 'bad message');
    this.hub.keep(c);
    this.hub.send(c, 'K');
  }

  /** Twenty wrong rooms in ten minutes: that address waits. */
  guessing(ip, now) { const l = this.wrong.get(ip); return !!l && l.filter(at => now - at < WRONG_MS).length >= WRONG; }

  pass(c, text) {
    if (c.ws.bufferedAmount > BEHIND) return this.hub.end(c, 1013, 'too slow');
    if (c.ws.bufferedAmount > BEHIND / 8) {
      let all = 0, worst = c;
      for (const x of this.hub.conns.values()) { all += x.ws.bufferedAmount || 0; if (x.ws.bufferedAmount > worst.ws.bufferedAmount) worst = x; }
      if (all > BEHIND_ALL) this.hub.end(worst, 1013, 'too slow');
    }
    this.hub.send(c, text);
  }

  /** The line c is gone (hub.conns has it no more). */
  leave(c) {
    const r = c.room && this.rooms.get(c.room);
    if (!r) return;
    if (r.host === c) { this.rooms.delete(c.room); for (const g of [...r.guests.values()]) this.hub.end(g, 4410, 'host gone'); }
    else if (r.guests.get(c.n) === c) { r.guests.delete(c.n); this.hub.send(r.host, 'C' + c.n); }
  }

  sweep(now) {
    for (const c of [...this.hub.conns.values()]) {
      if (c.kind !== 'table') continue;
      const p = this.hub.ctx.getWebSocketAutoResponseTimestamp(c.ws), heard = Math.max(c.seen, p ? p.getTime() : 0);
      if (c.room ? now - heard > SILENT : now - c.at > SAY_FIRST) this.hub.end(c, 1001, 'no answer');
      else if (c.key && now - c.at > ROOM_LIFE) this.hub.end(c, 4429, 'room is over');
    }
    for (const [m, ms] of [[this.news, MIN], [this.wrong, WRONG_MS]]) for (const [ip, l] of m) if (now - l[l.length - 1] > ms) m.delete(ip);
    this.kv.put('day', this.today);
  }
}
