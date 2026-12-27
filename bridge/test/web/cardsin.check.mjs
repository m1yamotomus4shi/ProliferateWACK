// new cards go in by themselves, only while nobody uses the app (common/cardsin.js), and Settings stays calm about cards that wait
import fs from 'node:fs'; import path from 'node:path';
export default async ({ eq, root }) => {
  const js = fs.readFileSync(path.join(root, 'bridge/web/app/common/cardsin.js'), 'utf8').replace(/\r/g, '');
  const may = new Function(`const QUIET_MS = 180000, HIDDEN_MS = 60000; ${js.slice(js.indexOf('export const mayRestart'), js.indexOf('/** Called with every')).replace('export ', '')} return mayRestart;`)();
  const ok = { auto: true, pending: 'abc', tried: '', local: true, quiet: 200000 };
  eq('nobody there for three minutes', may(ok), true);
  eq('somebody was there a minute ago', may({ ...ok, quiet: 70000 }), false);
  eq('sooner with the window out of sight', may({ ...ok, quiet: 70000, hidden: true }), true);
  for (const k of ['game', 'room', 'editing', 'dialog', 'inUse', 'live']) eq(`never with: ${k}`, may({ ...ok, [k]: true }), false);
  eq('switched off, nothing waits, tried once already, a friend\'s browser', [may({ ...ok, auto: false }), may({ ...ok, pending: '' }), may({ ...ok, tried: 'abc' }), may({ ...ok, local: false })], [false, false, false, false]);
  // 0.7.5: they go in while the app runs: said once, only for ones that came while this window was open
  const say = new Function(`${js.slice(js.indexOf('let live;'), js.indexOf('export function watchUse')).replace('export ', '')} return sayLive;`)(), heard = [];
  for (const live of [{ at: '1', newCards: 2 }, { at: '1', newCards: 2 }, { at: '2', newCards: 1 }, { at: '2', newCards: 1 }, { at: '3', newCards: 0 }, { at: '4', newCards: 9 }]) say({ live }, t => heard.push(t));
  eq('new cards are said once', heard, ['1 new card is in.', '9 new cards are in.']);
  const up = fs.readFileSync(path.join(root, 'bridge/web/app/common/updates.js'), 'utf8');
  eq('a game, a test or a tournament is asked about first', /async function restartQuietly\(n, sure\) \{\s+if \(await endsNow\(\) \|\| !sure\(\)\) return false;/.test(up), true);
  eq('nothing to press while they wait for a game to end', /cards\.pendingRestart && cards\.pendingCommit && !cards\.goesLive/.test(up), true);
  const set = fs.readFileSync(path.join(root, 'bridge/web/app/views/settings.js'), 'utf8');
  eq('cards that wait for a newer engine are no error', [/will come with a future version of Proliferate/.test(set), /cards need'} a newer engine/.test(set)], [true, false]);
};
