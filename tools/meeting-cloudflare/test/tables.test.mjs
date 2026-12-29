// Games through the meeting point (src/tables.js): what is passed on, and people who try what they may not. Run: npm test. GPL-3.0-or-later.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { open, sleep } from './client.mjs';
import { ready, start } from './serve.mjs';

const PORT = 27903, BUSY = 27904, HTTP = 'http://127.0.0.1:' + PORT, WS = 'ws://127.0.0.1:' + PORT;
let mf, small, n = 0;
before(async () => {
  mf = start({ port: PORT, header: 'X-Forwarded-For', probe: true });
  small = start({ port: BUSY, header: 'X-Forwarded-For', probe: true, vars: { DAY_MESSAGES: '60', IP_MESSAGES: '1000' } });
  await Promise.all([ready(mf, PORT), ready(small, BUSY)]);
});
after(() => Promise.all([mf.dispose(), small.dispose()]));

const room = () => (++n).toString(16).padStart(32, '0'), key = c => c.repeat(32), state = async () => (await fetch(HTTP + '/test/state')).json();
const line = (ip, base = WS) => open(base, '/table', ip);
async function host(r, k = key('a'), ip = '10.0.0.1') { const h = await line(ip); h.send(`H1 ${r} ${k}`); assert.equal(await h.next(), 'K'); return h; }
async function guest(r, ip = '10.0.0.2') { const g = await line(ip); g.send('G1 ' + r); assert.equal(await g.next(), 'K'); return g; }
async function refused(first, code, ip = '10.0.0.9') { const l = await line(ip); l.send(first); assert.equal(await l.closed(), code, first.slice(0, 20)); }

test('what the host says to each friend, and what friends say to the host, and nothing else', async () => {
  const r = room(), h = await host(r), a = await guest(r), b = await guest(r, '10.0.0.3');
  assert.equal(await h.next(), 'O1'); assert.equal(await h.next(), 'O2');
  h.send('M1:for-a\n2:for-b\n1:again');
  assert.equal(await a.next(), 'for-a'); assert.equal(await a.next(), 'again'); assert.equal(await b.next(), 'for-b');
  a.send('hello_1'); assert.equal(await h.next(), 'M1:hello_1');
  await sleep(200); assert.deepEqual([a.in, b.in, h.in], [[], [], []]);
  h.send('C1'); assert.equal(await a.closed(), 4000); assert.equal(await h.next(), 'C1');
  h.send('M1:too-late'); b.send('still'); assert.equal(await h.next(), 'M2:still');
  b.ws.close(); assert.equal(await h.next(), 'C2');
  const c = await guest(r); assert.equal(await h.next(), 'O3');   // (a number is never used again)
  h.ws.close(); assert.equal(await c.closed(), 4410);
  await refused('G1 ' + r, 4404);
});

test('a room belongs to who has its key: nobody else can take it, the same app takes it back', async () => {
  const r = room(), h = await host(r), g = await guest(r);
  await refused(`H1 ${r} ${key('b')}`, 4409);
  h.send('M1:here'); assert.equal(await g.next(), 'here');
  const again = await host(r);
  assert.equal(await h.closed(), 4000); assert.equal(await g.closed(), 4410);
  const back = await guest(r); assert.equal(await again.next(), 'O1'); again.send('M1:hi'); assert.equal(await back.next(), 'hi');
  again.ws.close();
});

test('nonsense is not passed on: the line is closed', async () => {
  const r = room(), h = await host(r);
  for (const bad of ['', 'G1', 'G1 xyz', 'G1 ' + r + ' more', 'H1 ' + room() + ' short', 'H1 ' + room() + ' ' + key('a') + ' x', '{"t":"hi"}']) await refused(bad, 1002);
  for (const bad of ['M1:x', '\nx', 'a b', 'x'.repeat(10) + '!']) { const g = await guest(r, '10.0.1.' + bad.length); g.send(bad); assert.equal(await g.closed(), 1002); }
  const g = await guest(r); g.send('x'.repeat(129 * 1024)); assert.equal(await g.closed(), 1009);
  const bin = await guest(r); bin.ws.send(Buffer.from('abc')); assert.equal(await bin.closed(), 1009);
  for (const bad of ['Mx', 'M1:a b', 'Z']) { const x = room(), k = await host(x, key('a'), '10.0.2.1'); k.send(bad); assert.equal(await k.closed(), 1002); }
  h.ws.close();
});

test('limits: rooms and lines of one address, friends in a room, guessed rooms, floods', async () => {
  const mine = []; for (let i = 0; i < 3; i++) mine.push(await host(room(), key('a'), '10.0.3.1'));
  await refused(`H1 ${room()} ${key('a')}`, 4429, '10.0.3.1');
  const r = room(), h = await host(r, key('a'), '10.0.3.2');
  for (let i = 0; i < 12; i++) await guest(r, '10.0.4.' + i);
  await refused('G1 ' + r, 4429, '10.0.4.99');
  for (let i = 0; i < 20; i++) await refused('G1 ' + room(), 4404, '10.0.5.1');
  assert.equal(await line('10.0.5.1'), null); assert.ok(await line('10.0.5.2'));
  const x = room(), k = await host(x, key('a'), '10.0.3.3'), f = await guest(x, '10.0.6.1');
  for (let i = 0; i < 700; i++) f.send('x');
  assert.equal(await f.closed(), 1008); assert.equal(k.code, 0);
  for (const l of [...mine, h, k]) l.ws.close();
});

test('it sleeps and wakes with every room as it was', async () => {
  const r = room(), h = await host(r), g = await guest(r); await h.next();
  const born = (await state()).born;
  await sleep(13_000);
  h.send('M1:good-morning'); assert.equal(await g.next(), 'good-morning');
  assert.notEqual((await state()).born, born, 'it slept');
  g.send('yes'); assert.equal(await h.next(), 'M1:yes');
  const b = await guest(r, '10.0.0.3'); assert.equal(await h.next(), 'O2'); b.ws.close(); await h.next();
  await refused(`H1 ${r} ${key('b')}`, 4409);
  h.ws.close();
});

test("when the day's share is used up no new game starts, and running ones go on; an address has its share too", async () => {
  const W = 'ws://127.0.0.1:' + BUSY, r = room(), h = await line('10.0.0.1', W); h.send(`H1 ${r} ${key('a')}`); assert.equal(await h.next(), 'K');
  const g = await line('10.0.0.2', W); g.send('G1 ' + r); assert.equal(await g.next(), 'K'); await h.next();
  for (let i = 0; i < 30; i++) h.send('M1:x');
  for (let i = 0; i < 30; i++) assert.equal(await g.next(), 'x');
  const no = new (await import('./client.mjs')).Link(W + '/table', '10.0.0.7'); assert.equal(await no.ready, null); assert.equal(no.status, 503);
  h.send('M1:on'); assert.equal(await g.next(), 'on');
  assert.ok(await open(W, '/friends', '10.0.0.8'), 'the friends list goes on');
  for (let i = 0; i < 980; i++) h.send('M1:x');
  assert.equal(await h.closed(), 1008);
});
