// My Collection: the questions of an import, the likely answer first, what is sent to the server; the drawn part of a long list; the page's hooks
import fs from 'node:fs';
import path from 'node:path';
export default async ({ eq, page, root }) => {
  const c = await page('common/collection.js');
  const deck = (name, likely) => ({ id: 3, name, how: 'ask', size: 100, inListCards: 60, ofCards: 80, sameVersion: 0, question: { likely } });
  const ok = { ok: true, decks: [], lists: [], sameDecks: [], folderDecks: [] };

  let i = c.newImport([{ name: 'a.csv', base64: 'QQ==' }]);
  eq('nothing to ask', [c.takeQuestions(i, ok), c.importBody(i)], [false, { mode: 'add', answers: {}, countLists: [], foldersAsDecks: [], files: [{ name: 'a.csv', base64: 'QQ==' }] }]);

  const r = { ...ok, decks: [deck('Krenko', 'in'), deck('Atraxa', 'out')], lists: [{ name: 'Wants', cards: 9 }], folderDecks: [{ name: 'Blue', cards: 100 }], sameDecks: [{ name: 'Krenko 2', like: 'Krenko' }] };
  eq('deck questions: look again with the likely answers', c.takeQuestions(i, r), true);
  eq('the likely answer is the first one', [...i.asked.values()].slice(0, 2).map(q => q.options[0].value), ['in', 'out']);
  eq('what goes out: likely answers; no list, folder or second deck counted', (b => [b.answers, b.countLists, b.foldersAsDecks])(c.importBody(i)), [{ Krenko: 'in', Atraxa: 'out' }, [], []]);
  eq('the answered decks are gone from the next preview, not from the page', [c.takeQuestions(i, { ...r, decks: [] }), i.asked.has('deck:Krenko')], [false, true]);
  Object.assign(i.chosen, { 'deck:Krenko': 'out', 'list:Wants': 'own', 'folder:Blue': 'deck', 'same:Krenko 2': 'out' });
  eq('the player\'s answers', (b => [b.answers, b.countLists, b.foldersAsDecks])(c.importBody(i)), [{ Krenko: 'out', Atraxa: 'out', 'Krenko 2': 'out' }, ['Wants'], ['Blue']]);

  i = c.newImport([], '1 Sol Ring');
  eq('a newer copy: replacing is likely', [c.takeQuestions(i, { ok: false, why: 'newer', have: 90, of: 100 }), c.importBody(i).mode, c.importBody(i).again], [true, 'replace', undefined]);
  c.takeQuestions(i, { ...ok, added: { cards: 14, inList: 2, others: 12, first: false } });
  eq('cards added by hand: kept unless the player says no', [i.asked.get('added').title, i.asked.get('added').options[0].label, c.importBody(i).added], ['You added 14 cards by hand', 'Keep the 12', undefined]);
  i.chosen.added = 'drop';
  eq('dropped only when chosen', c.importBody(i).added, 'drop');
  c.takeQuestions(i, ok);
  eq('no such cards any more: no question, nothing sent', [i.asked.has('added'), c.importBody(i).added], [false, undefined]);
  i.chosen.file = 'again';
  eq('on top instead', (b => [b.mode, b.again])(c.importBody(i)), ['add', true]);

  i = c.newImport([], 'x');
  eq('the same file: nothing again, and leaving it is likely', [c.takeQuestions(i, { ok: false, why: 'sameFile', error: 'e' }), c.importBody(i).again, c.chosen(i, i.asked.get('file'))], [false, undefined, 'skip']);

  eq('40,000 rows: only those on the screen', c.windowOf(46 * 20000, 700, 46, 40000), { from: 19992, to: 20024 });
  eq('the end and an empty list', [c.windowOf(1e9, 700, 46, 10).to >= c.windowOf(1e9, 700, 46, 10).from, c.windowOf(0, 700, 46, 0)], [true, { from: 0, to: 0 }]);
  eq('pages of 200', [c.pagesOf(190, 410, 200), c.pagesOf(0, 0, 200)], [[0, 1, 2], []]);
  eq('where a card is', [{ owned: 4, free: 1, decks: [{ name: 'A', count: 2 }, { name: 'B', count: 1 }] }, { owned: 1, free: 0, decks: [{ name: 'A', count: 1 }] }, { owned: 9, free: 5, decks: 'abcd'.split('').map(name => ({ name, count: 1 })) }].map(c.whereText), ['1 free · A 2 · B', 'none free · A', '5 free · in 4 decks']);
  eq('a version in words', [c.versionText({ setName: 'Commander Legends', set: 'cmr', number: '472', finish: 'foil', condition: 'NM', language: 'de' }), c.versionText({ language: 'en' })], ['Commander Legends 472 · foil · Near mint · German', 'Version not known']);

  const app = f => fs.readFileSync(path.join(root, 'bridge/web/app', f), 'utf8');
  eq('reachable: menu, route, the phone\'s More sheet, its style sheet', [/href="#\/collection"/.test(app('index.html')), /collection: \(\) => import/.test(app('shell.js')), /\['collection', 'builder', 'settings'/.test(app('common/mobile.js')), /collection\.css/.test(app('index.html'))], [true, true, true, true]);
};
