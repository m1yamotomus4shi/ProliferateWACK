// "Change art" (common/printings.js): the picked printing goes into the deck list, whatever way the list is written; and "Convert to proxy"
export default async ({ eq, page }) => {
  const { printLine, changePrinting, tagsOf, finishesOf, isSpecial, isFoil } = await page('common/printings.js');
  const { cardShaped } = await page('common/proxies.js');
  const pick = { set: 'C21', number: '263', finish: '' }, foil = { ...pick, finish: 'foil' };
  const l = (typed, count = 1, more = {}) => ({ line: 1, count, typed, name: typed, ...more });
  for (const [what, line, info, p, want] of [
    ['a plain line', '1 Sol Ring', l('Sol Ring'), pick, '1 Sol Ring (C21) 263'],
    ['a foil', '1x Sol Ring', l('Sol Ring'), foil, '1x Sol Ring (C21) 263 *F*'],
    ['another printing before', '1 Sol Ring (LTC) 284 *F*', l('Sol Ring'), pick, '1 Sol Ring (C21) 263'],
    ['etched', '1 Sol Ring (LTC) 284', l('Sol Ring'), { ...pick, finish: 'etched' }, '1 Sol Ring (C21) 263 *E*'],
    ['no particular one again', '1 Sol Ring (LTC) 284 *F*', l('Sol Ring'), { set: '', number: '', finish: '' }, '1 Sol Ring'],
    ['the commander mark stays', '1 Arabella, Abandoned Doll *CMDR*', l('Arabella, Abandoned Doll'), { set: 'DSK', number: '208', finish: '' }, '1 Arabella, Abandoned Doll (DSK) 208 *CMDR*'],
    ['a category stays', '1 Sol Ring (LTC) 284 [Ramp]', l('Sol Ring'), pick, '1 Sol Ring (C21) 263 [Ramp]'],
    ['the set before the name', '1 [M21] Cultivate', l('Cultivate'), pick, '1 Cultivate (C21) 263'],
    ['a pipe', '1 Sol Ring|C20', l('Sol Ring|C20'), pick, '1 Sol Ring (C21) 263'],
    ['a line end from Windows', '1 Sol Ring\r', l('Sol Ring'), pick, '1 Sol Ring (C21) 263\r'],
    ['a set without numbers', '1 Sol Ring', l('Sol Ring'), { set: 'LEA', number: '', finish: '' }, '1 Sol Ring (LEA)'],
  ]) eq(what, printLine(line, info, p), want);
  const text = 'Deck\n3 Plains\n1 Sol Ring\n2 Plains (LTC) 3 *F*', lines = [{ line: 2, count: 3, typed: 'Plains' }, { line: 4, count: 2, typed: 'Plains', set: 'LTC', collectorNumber: '3', foil: true }];
  eq('all copies', changePrinting(text, lines, pick, 5), 'Deck\n3 Plains (C21) 263\n1 Sol Ring\n2 Plains (C21) 263');
  eq('only some of them', changePrinting(text, lines, pick, 1), 'Deck\n2 Plains\n1 Plains (C21) 263\n1 Sol Ring\n2 Plains (LTC) 3 *F*');
  eq('some of the second line keep what they had', changePrinting(text, lines, pick, 4), 'Deck\n3 Plains (C21) 263\n1 Sol Ring\n1 Plains (LTC) 3 *F*\n1 Plains (C21) 263');
  const j = { finishes: ['foil'], border_color: 'borderless', frame_effects: ['showcase'], promo_types: ['surgefoil'], frame: '2015' };
  eq('what is special about it', tagsOf(j), ['Borderless', 'Showcase', 'Surge foil', 'Only foil']);
  eq('foil only', [finishesOf(j), isFoil(j), isSpecial(j)], [['foil'], true, true]);
  eq('nothing known (no internet)', [finishesOf(undefined), isFoil(undefined), isSpecial(undefined)], [['nonfoil', 'foil'], false, false]);
  eq('an ordinary one', isSpecial({ finishes: ['nonfoil', 'foil'], border_color: 'white', frame: '2003' }), false);
  eq('a whole card, or only its art', [cardShaped(1060, 1481), cardShaped(745, 1040), cardShaped(1920, 1080), cardShaped(800, 800), cardShaped(1080, 1920)], [true, true, false, false, false]);
};
