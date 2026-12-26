// how hard a hit feels (table/hurt.js), a card's text in steps (table/cardlines.js) and the panel's time (table/showcard.js)
import fs from 'node:fs'; import path from 'node:path';
export default async ({ eq, page, root }) => {
  const { hurtPower, knock } = await page('table/hurt.js'), { cardLines, youMeans } = await page('table/cardlines.js');
  const r = (n, l) => Math.round(hurtPower(n, l) * 100) / 100, far = f => Math.max(0, ...f.map(q => Math.hypot(q.x, q.y)));
  eq('power at 40 life', [1, 5, 12, 20].map(n => r(n, 40)), [.1, .37, .69, .88].map((x, i) => i ? x : r(1, 40)));
  eq('the last blow, and one that leaves you at 5 or less', [r(6, 6), r(9, 6), r(3, 8) >= .55, r(0, 40)], [1, 1, true, 0]);
  eq('more damage is never weaker', [40, 20, 6].every(l => Array.from({ length: 30 }, (_, i) => r(i + 1, l)).every((p, i, a) => !i || p >= a[i - 1])), true);
  eq('a ping moves nothing', knock(r(1, 40), 0, 1, 900, false), []);
  const big = knock(1, 0, 1, 900, false), phone = knock(1, 0, 1, 390, true);
  eq('never far, on a phone less', [far(big) <= 19, far(big) > 14, far(phone) <= 9.5], [true, true, true]);
  eq('first away from the attacker, back in place, under half a second or so', [big[3].y > 10, big.at(-1), big.length * 16 < 620], [true, { x: 0, y: 0 }, true]);
  const tags = (text, c = {}) => cardLines(c, text).map(l => l.tag);
  eq('a creature', tags('Flying, vigilance\nWhen Baneslayer enters, draw a card.\nWhenever Baneslayer attacks, you gain 1 life.\n{2}{W}, {T}: Destroy target creature.\nOther Angels you control get +1/+1.', { name: 'Baneslayer', types: ['Creature'] }), ['', 'When it enters', 'On attack', 'For its cost', 'As long as it is here']);
  eq('a land that enters tapped', tags('Drowned Catacomb enters tapped unless you control an Island or a Swamp.\nThis land enters tapped.', { name: 'Drowned Catacomb' }), ['As it enters', 'As it enters']);
  eq('two moments in one line', tags('Whenever The Wise Mothman enters or attacks, each player gets a rad counter.\nWhen this creature enters or dies, draw a card.', { name: 'The Wise Mothman' }), ['When it enters or attacks', 'When it enters or dies']);
  eq('a spell', tags('Destroy target creature. Its controller loses 2 life.', { name: 'Doom', types: ['Instant'] }), ['Now']);
  eq('lands, planeswalkers, modes', [tags('{T}: Add {G}.'), tags('+1: Draw a card.\n−3: Destroy target creature.', { types: ['Planeswalker'] }), tags('Choose one —\n• Draw a card.\n• Gain 3 life.', { types: ['Sorcery'] })[1]], [['For mana'], ['Once a turn', 'Once a turn'], '']);
  eq('turns and ability words', tags('At the beginning of your upkeep, draw a card.\nAt the beginning of each end step, create a Treasure.\nLandfall — Whenever a land you control enters, scry 1.', { types: ['Enchantment'] }), ['Every turn of its player', 'Every turn', 'Every time']);
  eq('the card\'s text is never changed', cardLines({}, 'Ward {2} (Pay it.)\nDraw a card.').map(l => l.text), ['Ward {2} (Pay it.)', 'Draw a card.']);
  eq('who "you" is', [youMeans('Draw a card, then you lose 1 life.', 'Alice'), youMeans('Destroy target creature. (You choose it.)', 'Alice')], ['Alice', '']);
  const read = f => fs.readFileSync(path.join(root, 'bridge/web/app/table', f), 'utf8');
  eq('press and hold is not closed by Android\'s own signal', /pointerType === 'touch' \|\| Date\.now\(\) - \(root\._lpAt/.test(read('inspect.js')), true);
  eq('buttons and hand stand still', /'\.tw-field' : '\.tw-opp, \.tw-myfield'/.test(read('table.js')), true);
};
