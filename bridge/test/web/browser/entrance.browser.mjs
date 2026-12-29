// A finished commander entrance keeps nothing: no listener on the game's signal, no canvas memory (found by Julian Neill): no Java.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
//   node bridge/test/web/browser/entrance.browser.mjs      WEB=<another copy's bridge/web> runs it on that copy
import path from 'node:path';
import { browser, fakeServer, sleep, root, ORIGIN } from './fake.mjs';
const WEB = process.env.WEB || path.join(root, 'bridge/web');
let passed = 0, failed = 0;
const eq = (name, got, want) => { if (JSON.stringify(got) === JSON.stringify(want)) { passed++; return; } failed++; console.log(`FAIL ${name}\n     got:  ${JSON.stringify(got)}\n     want: ${JSON.stringify(want)}`); };
const b = await browser(), { page: p, close } = await b.open(fakeServer(), { web: WEB });
await p.goto(`${ORIGIN}/app/table/standalone.html?fixture=priority`); await p.waitForSelector('.tw-table'); await sleep(800);
const run = how => p.evaluate(async how => {
  const { playEntrance } = await import('/app/table/commander-fx.js');
  const c = new AbortController(), s = c.signal, host = document.querySelector('.tw-table'), held = new Set(), cvs = [];
  const add = s.addEventListener.bind(s), del = s.removeEventListener.bind(s);
  s.addEventListener = (t, f, o) => { held.add(f); add(t, f, o); }; s.removeEventListener = (t, f) => { held.delete(f); del(t, f); };
  if (how === 'over already') c.abort();
  for (let i = 0; i < 3; i++) {
    const e = playEntrance(host, { id: 5 + i, name: 'Test Commander', colorIdentity: ['U', 'R'], types: ['Creature'] }, { mode: 'short', speed: 2, signal: s });
    cvs.push(...e.layer.querySelectorAll('canvas'));
    if (how === 'skipped') setTimeout(e.skip, 900);
    if (how === 'left') setTimeout(() => c.abort(), 300);
    await Promise.race([e.done, new Promise(r => setTimeout(r, 6000))]);
  }
  await new Promise(r => setTimeout(r, 900));   // (the 650 ms wait for a picture is over: nothing starts late)
  return { listeners: how === 'left' || how === 'over already' ? 0 : held.size, pixels: cvs.reduce((n, x) => n + x.width * x.height, 0), layers: document.querySelectorAll('.tw-cfx').length };
}, how);
for (const how of ['to the end', 'skipped', 'left', 'over already']) eq(`entrance ${how}: nothing kept`, await run(how), { listeners: 0, pixels: 0, layers: 0 });
await close();
console.log(`${failed ? 'FAILED' : 'ALL PASSED'}: ${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
