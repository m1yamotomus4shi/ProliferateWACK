// Deck Lab, Test vs AI: a server that does not answer (Thor: the clock stood at 5:21, "Cancel test" stayed grey for good)
// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import fs from 'node:fs'; import path from 'node:path';
export default async ({ eq, root }) => {
  const read = f => fs.readFileSync(path.join(root, 'bridge/web/app', f), 'utf8').replace(/\r/g, '');
  const src = read('views/labtest.js'), from = src.indexOf('  let missed = 0;'), to = src.indexOf('    etaState.shown = null;', from);
  const from2 = src.indexOf('  function drawProgress('), to2 = src.indexOf('  poll(true);\n', from2);
  eq('the progress code is found', from > 0 && to > from && from2 > to && to2 > from2, true);
  const el = () => ({ textContent: '', style: {}, dataset: {}, disabled: false, setAttribute() {} });
  const parts = {}, part = s => (parts[s] ||= el());
  let built = false;
  const panel = { querySelector: part }, prog = { hidden: true, set innerHTML(v) { built = !!v; }, querySelector: s => (built ? (s === '[data-prog]' ? panel : part(s)) : null) };
  const form = {}, $ = s => (s === '#progress' ? prog : s === '#form' ? form : s.startsWith('#progress ') ? part(s.slice(10)) : null);
  const toasts = [], given = [], timers = [];
  let up = true;
  const answer = ms => new Promise((ok, no) => { given.push(ms); if (up) ok({ status: 'running', done: 2, total: 100, ms: 321000 }); else if (ms) no(new Error('no answer')); });   // without a limit: never
  const api = { status: answer, cancelRun: answer };
  const make = new Function('api', '$', 'toast', 'icon', 'fmtClock', 'nGames', 'eta', 'setTimeout', 'clearTimeout',
    `let alive = true, timer = 0; ${src.slice(from, to)} } ${src.slice(from2, to2)} return poll;`);
  const poll = make(api, $, t => toasts.push(t), () => '', s => s, n => n + ' games', () => null, f => { timers.push(f); return 1; }, () => {});
  const settle = async () => { for (let i = 0; i < 5; i++) await new Promise(r => setImmediate(r)); };
  poll(true); await settle();
  eq('a running test is shown', [part('[data-title]').textContent, part('[data-cancel]').disabled], ['Running games…', false]);
  up = false;
  timers.pop()(); await settle();
  eq('no answer: the screen says so and asks again', [/not answering/.test(part('[data-hint]').textContent), timers.length], [true, 1]);
  part('[data-cancel]').onclick(); await settle();
  eq('Cancel without an answer can be pressed again', [part('[data-cancel]').disabled, toasts.length], [false, 2]);
  up = true;
  timers.pop()(); await settle();
  eq('it answers again: the usual words', /You can leave this screen/.test(part('[data-hint]').textContent), true);
  eq('every call has a time limit', given.every(ms => ms > 0), true);
  // common/api.js hands the limit to fetch
  const a = read('common/api.js'), cut = a.slice(a.indexOf('const within ='), a.indexOf('\n', a.indexOf('const within =')));
  const within = new Function('AbortSignal', `${cut} return within;`)({ timeout: ms => 'after ' + ms });
  eq('fetch gets the limit', [within(5), within(), within({})], [{ signal: 'after 5' }, {}, {}]);
};
