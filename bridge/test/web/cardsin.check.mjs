// new cards go in by themselves, only while nobody uses the app (common/cardsin.js), and Settings stays calm about cards that wait
import fs from 'node:fs'; import path from 'node:path';
export default async ({ eq, root }) => {
  const js = fs.readFileSync(path.join(root, 'bridge/web/app/common/cardsin.js'), 'utf8').replace(/\r/g, '');
  const may = new Function(`const QUIET_MS = 180000, HIDDEN_MS = 60000; ${js.slice(js.indexOf('export const mayRestart'), js.indexOf('/** Called with every')).replace('export ', '')} return mayRestart;`)();
  const ok = { auto: true, pending: 'abc', tried: '', local: true, quiet: 200000 };
  eq('nobody there for three minutes', may(ok), true);
  eq('somebody was there a minute ago', may({ ...ok, quiet: 70000 }), false);
  eq('sooner with the window out of sight', may({ ...ok, quiet: 70000, hidden: true }), true);
  for (const k of ['game', 'room', 'editing', 'dialog', 'inUse']) eq(`never with: ${k}`, may({ ...ok, [k]: true }), false);
  eq('switched off, nothing waits, tried once already, a friend\'s browser', [may({ ...ok, auto: false }), may({ ...ok, pending: '' }), may({ ...ok, tried: 'abc' }), may({ ...ok, local: false })], [false, false, false, false]);
  const up = fs.readFileSync(path.join(root, 'bridge/web/app/common/updates.js'), 'utf8');
  eq('a game, a test or a tournament is asked about first', /async function restartQuietly\(n, sure\) \{\s+if \(await endsNow\(\) \|\| !sure\(\)\) return false;/.test(up), true);
  const set = fs.readFileSync(path.join(root, 'bridge/web/app/views/settings.js'), 'utf8');
  eq('cards that wait for a newer engine are no error', [/will come with a future version of Proliferate/.test(set), /cards need'} a newer engine/.test(set)], [true, false]);
};
