// what the words on a card do (table/glossary.js), and where it shows: beside the hovered card, with a setting, on by default
import fs from 'node:fs'; import path from 'node:path';
export default async ({ eq, root }) => {
  const dir = path.join(root, 'bridge/web/app/table'), read = f => fs.readFileSync(path.join(dir, f), 'utf8').replace(/\r/g, '');
  const url = s => 'data:text/javascript;base64,' + Buffer.from(s).toString('base64');
  const { explain } = await import(url(read('glossary.js').replace("'./keywords.js'", `'${url(read('keywords.js'))}'`)));
  const words = (text, c = {}) => explain(c, text).map(x => x[0]);
  eq('an action is explained', explain({}, 'Destroy target enchantment, then populate.')[0], ['Populate', 'Create a token that\'s a copy of a creature token you control.']);
  eq('not twice: the card explains it itself', words('Populate. (Create a token that\'s a copy of a creature token you control.)'), []);
  eq('one is explained by the card, the other one is not', words('Proliferate, then populate. (To proliferate, choose any number of permanents and/or players, then give each another counter of each kind already there.)'), ['Populate']);
  eq('tokens a card only names', words('If you would create a Clue, Food, or Treasure token, instead create one of each.'), ['Clue', 'Food', 'Treasure']);
  eq('keywords with a cost or a number', words('Flying\nWard {2}\nEquip {1}\nPlainscycling {2}'), ['Ward', 'Plainscycling', 'Flying', 'Equip']);
  eq('Forge\'s own keyword list', words('', { keywords: ['Toxic 1', 'Trample', 'Protection from red'] }), ['Toxic', 'Protection', 'Trample']);
  eq('a keyword the card gives away', words('Target creature gains double strike until end of turn.'), ['Double Strike']);
  eq('best known words last', words('Flying, vigilance\nWhen this creature enters, scry 2.'), ['Scry', 'Flying', 'Vigilance']);
  eq('a name is no action', words('When Fight Rigging enters, draw a card.', { name: 'Fight Rigging' }), []);
  eq('another card\'s name is no keyword', words('Partner with Trynn, Champion of Freedom'), ['Partner with']);
  eq('ordinary words', words('Search your library for a card, then shuffle. Learning is fun. This creature can\'t be blocked by planeswalkers.'), []);
  eq('no text', [words(''), explain(null, undefined)], [[], []]);
  eq('on by default, one switch', [/explain: true,/.test(read('util.js')), /chk\('explain',/.test(read('table.js')), /ctx\.settings\.explain !== false/.test(read('inspect.js'))], [true, true, true]);
};
