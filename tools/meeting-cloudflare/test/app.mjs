// One installed app as the meeting point sees it, for friends.test.mjs. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import assert from 'node:assert/strict';
import { person, question } from '../src/friends.js';
import { open, sleep } from './client.mjs';

let ip = 0;
export const b64 = b => Buffer.from(b).toString('base64url');
export const EC = { name: 'ECDSA', namedCurve: 'P-256' };
/** One installed Proliferate: its key, its lists, and a line to the relay. */
export const apps = (HOST, net = '10.1.') => class App {
  constructor(name) { Object.assign(this, { name, friends: [], wants: [], blocked: [], ip: net + (ip >> 8) + '.' + (ip++ & 255) }); }
  async keys() {
    if (!this.pair) { this.pair = await crypto.subtle.generateKey(EC, true, ['sign', 'verify']); this.pub = new Uint8Array(await crypto.subtle.exportKey('raw', this.pair.publicKey)); Object.assign(this, await person(this.pub)); }
    return this;
  }
  get lists() { return { friends: this.friends, wants: this.wants, blocked: this.blocked }; }
  async line() { await this.keys(); this.link = await open('ws://' + HOST, '/friends', this.ip); return this.link && JSON.parse(await this.link.next()).n; }
  async sign(nonce, at = HOST) { return b64(await crypto.subtle.sign({ name: 'ECDSA', hash: 'SHA-256' }, this.pair.privateKey, new TextEncoder().encode(question(at, nonce)))); }
  async on(more = {}) {
    const n = await this.line();
    this.say({ t: 'hi', v: 1, key: b64(this.pub), sig: await this.sign(n), name: this.name, ...this.lists, ...more });
    const r = await this.get('ready');
    assert.equal(r.id, this.id); assert.equal(r.code, this.code);
    return this;
  }
  say(m) { this.link.send(JSON.stringify(m)); }
  list(more) { Object.assign(this, more); this.say({ t: 'list', ...this.lists }); }
  /** The next message; it must be of this kind. */
  async get(t, ms) { const m = await this.link.next(ms); assert.ok(m, `${this.name} waits for "${t}"`); const j = JSON.parse(m); assert.equal(j.t, t, m); return j; }
  async nothing(ms = 400) { await sleep(ms); assert.deepEqual(this.link.in, [], this.name + ' hears nothing'); }
  off() { this.link.ws.close(1000, 'closed'); }
};
