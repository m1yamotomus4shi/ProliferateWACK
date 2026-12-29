// A WebSocket for the tests: every message waits in a line until the test reads it. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { WebSocket } from 'ws';

export const sleep = ms => new Promise(r => setTimeout(r, ms));

export class Link {
  constructor(url, ip, options = {}) {
    this.in = []; this.code = 0; this.reason = '';
    this.ws = new WebSocket(url, { headers: ip ? { 'X-Forwarded-For': ip } : {}, perMessageDeflate: false, maxPayload: 1 << 26, ...options });
    this.ws.on('message', (d, binary) => { this.in.push(binary ? d : d.toString()); this.onmessage?.(d, binary); });
    this.ws.on('close', (c, r) => { this.code = c; this.reason = r.toString(); this.onclose?.(c); });
    this.ws.on('error', () => {});
    this.ready = new Promise(r => { this.ws.on('open', () => r(this)); this.ws.on('unexpected-response', (q, s) => { this.status = s.statusCode; q.destroy(); r(null); }); this.ws.on('error', () => r(null)); });
  }
  send(t) { this.ws.send(t); }
  async next(ms = 5000) { for (const end = Date.now() + ms; Date.now() < end; await sleep(5)) if (this.in.length) return this.in.shift(); return null; }
  async closed(ms = 5000) { for (const end = Date.now() + ms; !this.code && Date.now() < end; await sleep(5)); return this.code; }
  stall() { this.ws._socket.pause(); }
}
/** Null when the relay refuses. (No answer at all is this PC's network, not the relay: once more.) */
export async function open(base, path, ip, o) {
  for (let i = 0; ; i++) {
    const l = new Link(base + path, ip, o), r = await l.ready;
    if (r || l.status || i > 5) return r;
    await sleep(300);
  }
}
