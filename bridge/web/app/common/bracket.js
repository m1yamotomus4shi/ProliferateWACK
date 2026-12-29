// Proliferate: the words for Commander brackets, one place for every screen. The number and Wizards' own name stay, the plain
// word says what it means. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
const NAME = { 1: 'Exhibition', 2: 'Battlecruiser', 3: 'Clash', 4: 'High-Power', 5: 'Unlimited' };   // as BracketAnalyzer.bracketName
const PLAIN = { 1: 'just for fun', 2: 'like a precon', 3: 'stronger than a precon', 4: 'high power', 5: 'no limits' };
const says = s => s.toLowerCase().replace(/[^a-z]/g, '');

/** 2 -> "Battlecruiser". */
export const bracketName = n => NAME[n] || '';
/** 2 -> "like a precon". */
export const bracketPlain = n => PLAIN[n] || '';
/** 2 -> "B2", for tiles and lists; bracketFull() is its tooltip. */
export const bracketShort = n => n ? 'B' + n : '';
/** 2 -> "2 · Battlecruiser, like a precon". name: the server's own (its rules may be newer); a word that only says it again is left out. */
export function bracketWord(n, name = NAME[n]) {
  if (!n) return '';
  const plain = PLAIN[n] && n < 5 && says(PLAIN[n]) !== says(name || '') ? PLAIN[n] : '';
  return n + (name ? ' · ' + name + (plain ? ', ' + plain : '') : plain ? ', ' + plain : '');
}
/** 2 -> "Bracket 2 · Battlecruiser, like a precon". */
export const bracketFull = (n, name) => n ? 'Bracket ' + bracketWord(n, name) : '';
