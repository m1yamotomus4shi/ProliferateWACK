// Deck Builder without a screen: the 100 places, the columns, two decks beside each other, the list, the stores' links
import fs from 'node:fs'; import path from 'node:path';
export default async ({ eq, page, root }) => {
  const b = await page('common/builder.js');
  const auto = { lands: 37, ramp: 10, draw: 9, removal: 8, wipes: 3, protection: 3 };
  eq('the fun part gets what is left', (x => [x.fun, x.all, x.ok])(b.numbers(auto, {}, {}, 1)), [29, 100, true]);
  const asked = 'You asked for Bracket 4, but this deck only reaches Bracket 2, because it has no Game Changer.';
  eq('weaker than asked is said first', b.lowSay({ br: 4, bracket: 2, changed: ['Your own cards fill 90 of the 100 places.', asked] }), asked);
  eq('as strong as asked says nothing, also after a swap', b.lowSay({ br: 4, bracket: 4, changed: [asked] }), '');
  eq('two commanders: one less', b.numbers(auto, {}, {}, 2).fun, 28);
  eq('one more ramp card: one less fun', b.numbers(auto, b.stepped(auto, {}, {}, 1, 'ramp', 1), {}, 1).fun, 28);
  eq('and back is automatic again', b.stepped(auto, { ramp: 11 }, {}, 1, 'ramp', -1), {});
  eq('not under the lowest', b.stepped(auto, { lands: 26 }, {}, 1, 'lands', -1), null);
  eq('nor under the cards that must be in', b.stepped(auto, { wipes: 2 }, { wipes: 2 }, 1, 'wipes', -1), null);
  const high = { lands: 42, ramp: 20, draw: 20, removal: 16, wipes: 8, protection: 10 }, x = b.numbers(auto, high, {}, 1);
  eq('too many is said, not hidden', [x.ok, x.fun, x.all], [false, 0, 117]);
  eq('balanced: exactly 100 and a dozen for fun', (y => [y.all, y.fun, y.ok])(b.numbers(auto, b.balanced(auto, high, {}, 1), {}, 1)), [100, 12, true]);
  eq('balanced with must-have cards', (y => [y.all, y.fun >= 15, y.n.draw >= 18])(b.numbers(auto, b.balanced(auto, high, { fun: 15, draw: 18 }, 1), { fun: 15, draw: 18 }, 1)), [100, true, true]);
  eq('removal holds the wipes for the server', b.slotsFor(auto).removal, 11);

  const names = n => Array.from({ length: n }, (_, i) => 'c' + i), gs = [[24, 'fun'], [11, 'mana'], [9, 'draw'], [14, 'ans'], [38, 'lands']].map(([n, k]) => ({ k, l: names(n) })), l = b.place(gs, 4, 28);
  eq('every group once', l.map(p => p.g.k).sort(), ['ans', 'draw', 'fun', 'lands', 'mana']);
  eq('nothing on top of each other', l.every((p, i) => l.every((q, j) => i === j || p.x + p.k <= q.x || q.x + q.k <= p.x || p.y + b.HU + p.per <= q.y + .01 || q.y + b.HU + q.per <= p.y + .01)), true);
  eq('low enough for one screen', l.top <= 33, true);

  const r = { pairs: [{ out: { name: 'A' }, in: { name: 'B' }, why: 'w' }], out: [], in: [{ name: 'Sting' }], basics: { Swamp: -2, Forest: -1, Island: 2 } }, p = b.pairsOf(r);
  eq('as many lines as cards', p.map(([o, i]) => [o && o.join(' '), i && i.join(' ')]), [['A 1', 'B 1'], ['Swamp 1', 'Sting 1'], ['Swamp 1', 'Island 1'], ['Forest 1', 'Island 1']]);
  eq('diff', b.diff({ A: 1, S: 5 }, { B: 1, S: 4, I: 1 }).n, 2);

  eq('the list', b.deckText(['Tymna the Weaver', 'Thrasios, Triton Hero'], { 'Sol Ring': 1, Island: 7 }, n => n === 'Sol Ring' ? { set: 'cmr', number: '472', finish: 'foil' } : null),
    '// Commander\n1 Tymna the Weaver\n1 Thrasios, Triton Hero\n\n// Mainboard\n7 Island\n1 Sol Ring (CMR) 472 *F*\n');
  b.soldAs(JSON.parse(fs.readFileSync(path.join(root, 'bridge/web/app/data/tcgplayer-names.json'), 'utf8')));
  eq("the stores' own names", ['Yuma, Proud Protector', 'Lórien Revealed', 'Fire // Ice', 'Goblin Glasswright // Craft with Pride', 'Sol Ring'].map(b.tcgName), ['Yuma, Proud Protector (Borderless)', 'Lorien Revealed', 'Fire // Ice', 'Goblin Glasswright', 'Sol Ring']);
  eq('the link holds the list', decodeURIComponent(b.tcgList([['Sol Ring', 1], ['Island', 3]]).split('&c=')[1]), '1 Sol Ring||3 Island');
  eq('a card', b.tcgCard({ n: 'Sol Ring', pid: 5 }), 'https://www.tcgplayer.com/product/5');
  eq('a file name', b.fileName('A/B: "x" Deck'), 'AB x Deck shopping list.txt');

  const kinds = [{ id: 'lifedrain', n: 'Life drain', s: 'life drain drain lifelink' }, { id: 'steal', n: 'Stealing', s: 'stealing theft steal' }], types = [{ id: 'Vampire', name: 'Vampires' }, { id: 'Elf', name: 'Elves' }, { id: 'Wolf', name: 'Wolves' }];
  eq('words people type', ['vampires', 'elves', 'elf', 'life drain', 'theft', 'wolv', 'qqq'].map(q => b.wordHits(q, kinds, types)[0] || ''), ['t:Vampire', 't:Elf', 't:Elf', 'lifedrain', 'steal', 't:Wolf', '']);
  const ty = [['Cat', 'animals', 40], ['Bat', 'animals', 5], ['Ape', 'animals', 9], ['Beast', 'dragons', 30, 'animals'], ['Mite', 'water', 3]].map(([id, g, n, also]) => ({ id, name: id + 's', n, face: id === 'Bat' ? undefined : id + ' face', in: also ? [g, also] : [g] })), of = (g, n) => { const x = b.typesOf(g, ty, t => t.n, n); return [x.big.map(t => t.id).join(), x.rest.map(t => t.id).join()]; };
  eq('a group: the best-known with a picture, the others from A to Z, guests too', [of('animals', 2), of('animals', 8), of('dragons', 8)], [['Cat,Ape', 'Bat,Beast'], ['Cat,Ape', 'Bat,Beast'], ['Beast', '']]);
  const c1 = { yours: 40, ticked: 0, basics: 29, buy: 31, cost: 88.6, noPrice: 0 };
  eq('what a deck is made of', [b.tellCount(c1, true, true), b.tellCount({ ...c1, ticked: 3, basics: 0, buy: 0 }, true, true), b.tellCount(c1, false, false)].map(l => l.map(x => x.slice(1).join(' ')).join(' | ')), ['40 yours | 31 to buy, about $89 | 29 basic lands', '40 yours | 3 in ticked decks | 0 to buy', '31 to buy | 29 basic lands']);
  eq('five levels, each with a word and what it means', Object.keys(b.LEVEL).map(l => b.LEVEL[l].length), [2, 2, 2, 2, 2]);
  eq('colours: none and the five shut each other out', [b.pressed(['W', 'B'], 'C'), b.pressed(['C'], 'G'), b.pressed(['G'], 'W'), b.pressed(['W', 'G'], 'W')], [['C'], ['G'], ['W', 'G'], ['G']]);
  eq('short names', ['Meren of Clan Nel Toth', 'Krenko, Mob Boss', 'The Gaffer', 'Vito, Thorn of the Dusk Rose'].map(b.short), ['Meren', 'Krenko', 'The Gaffer', 'Vito']);

  const css = fs.readFileSync(path.join(root, 'bridge/web/app/builder.css'), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
  const loose = [...css.matchAll(/(?:^|[{}])\s*([^{}@]+?)\s*\{/g)].map(m => m[1]).filter(s => !/^(from|to|\d+%)/.test(s)).flatMap(s => s.split(/,(?![^(]*\))/)).filter(s => !/\.dbk|\.view\.db|#dbdock|html\.phone\.portrait/.test(s) && !/^html[^ ]* \.main > \.view\.db/.test(s.trim()));
  eq('the styles touch no other screen', loose, []);
};
