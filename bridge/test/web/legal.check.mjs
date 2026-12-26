// The licence texts inside the app are the project's own (tools/release/copy-legal.mjs), and none is missing. GPL-3.0-or-later; see NOTICE.md.
import fs from 'node:fs'; import path from 'node:path';
export default async ({ eq, page, root }) => {
  const read = f => fs.readFileSync(path.join(root, f), 'utf8').replace(/\r/g, ''), app = f => read('bridge/web/app/legal/' + f);
  for (const [a, b] of [['LICENSE', 'gpl-3.0.txt'], ['NOTICE.md', 'notice.txt'], ['tools/release/THIRD-PARTY-NOTICES.txt', 'third-party.txt']]) eq(`${b} is ${a}`, app(b) === read(a), true);
  const { LICENCES } = await page('common/legal.js');
  eq('every text on the About page is there', LICENCES.map(([f]) => app(f).length > 1000), LICENCES.map(() => true));
  eq('the original author is named', /Original Proliferate by Smiles/.test(app('notice.txt')), true);
};
