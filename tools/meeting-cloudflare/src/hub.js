// Nenuco's meeting point for Cloudflare Workers: holds the open apps' lines (friends.js and tables.js say what they mean). GPL-3.0-or-later (see bridge/LICENSE).
// Made from Proliferate's relay.js, Copyright (C) 2026 Smiles; see NOTICE.md. Changed in this fork: friends' lines here, games in tables.js.
//
// Nothing of anybody is written to disk, only how many messages there were today. One object for everything: the free plan pays for one that is
// awake all day, not for two. The object sleeps while nobody says anything (that costs nothing); what it must know again afterwards stands on
// each line's attachment. An app's "P" once a minute is answered by Cloudflare without waking us.
import { DurableObject } from 'cloudflare:workers';
import { FRAME, People } from './friends.js';
import { Tables } from './tables.js';

const LOOK = 5 * 60_000;                                   // every so often: lines that went silent are closed
const SLOW = 256 * 1024;                                   // a line that has not taken this much is cut; the app comes back by itself

const same = (a, b) => typeof a === 'string' && a === b;
/** One more of these within ms? */
export function rate(map, who, max, ms, now) {
  let l = map.get(who);
  if (!l) map.set(who, l = []);
  while (l.length && now - l[0] >= ms) l.shift();
  if (l.length >= max) return false;
  l.push(now);
  return true;
}

export class Hub extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.conns = new Map();                                // WebSocket -> {ws, ip, at, seen, p, ...}
    this.people = new People(this, { rate, same, lines: Number(env.LINES) });
    this.tables = new Tables(this, { rate, same, kv: ctx.storage.kv, day: Number(env.DAY_MESSAGES), ipDay: Number(env.IP_MESSAGES) });
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair('P', 'P'));
    for (const ws of ctx.getWebSockets()) this.adopt(ws);
    this.people.relink();
    this.tables.relink();
  }

  /** A line from before we slept. */
  adopt(ws) {
    const a = ws.deserializeAttachment();
    if (!a || a.gone) return null;
    const c = { ws, kind: a.kind || 'friend', ip: a.ip, at: a.at, seen: a.seen, last: a.seen };
    this.conns.set(ws, c);
    this.of(c).unpack(c, a);
    return c;
  }

  of(c) { return c.kind === 'table' ? this.tables : this.people; }

  keep(c) {
    if (!this.conns.has(c.ws)) return;
    try { c.ws.serializeAttachment({ kind: c.kind, ip: c.ip, at: c.at, seen: c.seen, ...this.of(c).pack(c) }); } catch { /* closed */ }
  }

  async fetch(request) {
    const now = Date.now(), ip = request.headers.get('x-meeting-ip') || 'unknown', url = new URL(request.url);
    if (url.pathname === '/health') return new Response('ok\n');
    const table = url.pathname === '/table', no = table ? this.tables.refuses(ip, now) || (this.tables.guessing(ip, now) ? [429, 'too many wrong codes'] : null) : this.people.refuses(ip, now);
    if (no) return new Response((table ? no[1] : no) + '\n', { status: table ? no[0] : 429 });
    const [client, ws] = Object.values(new WebSocketPair());
    this.ctx.acceptWebSocket(ws);
    const c = { ws, kind: table ? 'table' : 'friend', ip, at: now, seen: now, last: now };
    this.conns.set(ws, c);
    this.of(c).opened(c, url.host);
    this.keep(c);
    if (await this.ctx.storage.getAlarm() === null) await this.ctx.storage.setAlarm(now + LOOK);
    return new Response(null, { status: 101, webSocket: client });
  }

  webSocketMessage(ws, t) {
    const c = this.conns.get(ws) || this.adopt(ws);
    if (!c) return;
    if (typeof t !== 'string' || t.length > this.most(c)) return this.end(c, 1009, 'message too big');
    c.seen = Date.now();
    return this.of(c).message(c, t);
  }
  most(c) { return c.kind === 'table' ? this.tables.most(c) : FRAME; }

  send(c, t) {
    if (!c || !this.conns.has(c.ws)) return;
    if (c.kind === 'friend' && c.ws.bufferedAmount > SLOW) return this.end(c, 1013, 'too slow');
    try { c.ws.send(t); } catch { /* closed: its close event comes */ }
  }

  /** We close it. */
  end(c, code, why) {
    if (!this.conns.delete(c.ws)) return;
    this.of(c).leave(c);
    try { c.ws.serializeAttachment({ gone: true }); } catch { /* closed */ }
    try { c.ws.close(code, why); } catch { /* closed */ }
  }

  webSocketClose(ws) {
    const c = this.conns.get(ws) || this.adopt(ws);
    if (c && this.conns.delete(ws)) this.of(c).leave(c);
    try { ws.close(); } catch { /* closed already */ }
  }
  webSocketError(ws) { this.webSocketClose(ws); }

  async alarm() {
    this.people.sweep(Date.now());
    this.tables.sweep(Date.now());
    if (this.conns.size) await this.ctx.storage.setAlarm(Date.now() + LOOK);
  }
}
