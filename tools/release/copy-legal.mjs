// Copies the licence texts into the app's pages (bridge/web/app/legal), so every copy of the app, also the .apk, has them.
//   node tools/release/copy-legal.mjs      after a change to LICENSE, NOTICE.md or THIRD-PARTY-NOTICES.txt (a web check compares them)
import fs from 'node:fs'; import path from 'node:path'; import { fileURLToPath } from 'node:url';
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..'), to = path.join(root, 'bridge/web/app/legal');
for (const [a, b] of [['LICENSE', 'gpl-3.0.txt'], ['NOTICE.md', 'notice.txt'], ['tools/release/THIRD-PARTY-NOTICES.txt', 'third-party.txt']]) fs.copyFileSync(path.join(root, a), path.join(to, b));
