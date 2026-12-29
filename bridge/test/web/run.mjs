// Checks of the table page's own functions, in plain Node (18 or newer), no packages.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
//   node bridge/test/web/run.mjs        exit code 0 = all passed, 1 = something failed
// The page's files are ES modules without a package.json, so they are copied to a temporary folder that has one.
import fs from 'node:fs'; import os from 'node:os'; import path from 'node:path'; import { fileURLToPath, pathToFileURL } from 'node:url';
// Proliferate fork: checks that cut a function out of a page run it in English (common/lang.js)
Object.assign(globalThis, { tr: s => s, englishList: s => s, mixNames: (q, found, most) => (found || []).slice(0, most), englishName: () => null, people: () => {}, nameHas: (n, q) => String(n || '').toLowerCase().includes(String(q).toLowerCase()) });

const here = path.dirname(fileURLToPath(import.meta.url)), root = path.resolve(here, '../../..');
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'web-checks-'));
let passed = 0, failed = 0;
/** One check: got must equal want. */
const eq = (name, got, want) => {
  if (JSON.stringify(got) === JSON.stringify(want)) { passed++; return; }
  failed++; console.log(`FAIL ${name}\n     got:  ${JSON.stringify(got)}\n     want: ${JSON.stringify(want)}`);
};
// no check goes to the internet: an answer that comes late would land in the middle of another check
globalThis.fetch = async () => { throw new TypeError('no internet in the checks'); };
try {
  for (const d of ['table', 'common']) {
    fs.mkdirSync(path.join(tmp, d));
    for (const f of fs.readdirSync(path.join(root, 'bridge/web/app', d))) if (f.endsWith('.js')) fs.copyFileSync(path.join(root, 'bridge/web/app', d, f), path.join(tmp, d, f));
  }
  fs.writeFileSync(path.join(tmp, 'package.json'), '{"type":"module"}');
  const page = f => import(pathToFileURL(path.join(tmp, f)).href);
  for (const f of fs.readdirSync(here).filter(f => f.endsWith('.check.mjs')).sort()) {
    const p0 = passed, f0 = failed;
    try { await (await import(pathToFileURL(path.join(here, f)).href)).default({ eq, page, root, here }); }
    catch (e) { failed++; console.log(`FAIL ${f} stopped: ${e && e.stack || e}`); }
    console.log(`${f.replace('.check.mjs', '').padEnd(12)} ${passed - p0} passed, ${failed - f0} failed`);
  }
} finally { fs.rmSync(tmp, { recursive: true, force: true }); }
console.log(failed ? `${failed} CHECKS FAILED` : `ALL ${passed} WEB CHECKS PASSED`);
process.exitCode = failed || !passed ? 1 : 0;
setTimeout(() => process.exit(), 1500).unref();   // a check that left a timer running kept this program (and its memory) open for good
