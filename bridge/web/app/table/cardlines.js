// Proliferate fork: a card's rules text, line by line, each with WHEN it happens in one or two plain words, for people who
// don't know the card (table/showcard.js, and a card's details). Nothing is reworded: the card's own text stays the truth.
// GPL-3.0-or-later; see NOTICE.md.

const COST = /^(?:[^"“.():]{0,60}?(?:\{[^}]+\}|\b(?:sacrifice|discard|pay|tap|untap|exile|remove|return|reveal|put|mill|collect|crew|forage|waterbend|blight)\b)[^"“():]*|[+−–-]?(?:\d+|X)|\[[+−–-]?(?:\d+|X)\]):\s/i;
const EVENTS = [
  [/^as .{0,80}\benters\b/i, 'As it enters'],
  [/^(?:this\b[^,.]{0,20}|~) enters\b/i, 'As it enters'],
  [/^(?:when|whenever) (?:this\b[^,]{0,20}|~) enters\b[^,]{0,30}\battacks\b/i, 'When it enters or attacks'],
  [/^(?:when|whenever) (?:this\b[^,]{0,20}|~) enters\b[^,]{0,30}\bdies\b/i, 'When it enters or dies'],
  [/^(?:when|whenever) (?:this\b[^,]{0,20}|~) enters\b/i, 'When it enters'],
  [/^(?:when|whenever) (?:this\b[^,]{0,20}|~) dies\b/i, 'When it dies'],
  [/^(?:when|whenever) you cast this/i, 'When it is cast'],
  [/^(?:when|whenever) (?:this\b[^,]{0,20}|~|equipped creature|enchanted creature) attacks\b/i, 'On attack'],
  [/^(?:when|whenever) (?:this\b[^,]{0,20}|~|equipped creature|enchanted creature) deals? (?:combat )?damage/i, 'On damage'],
  [/^at the beginning of (?:your|each of your)\b/i, 'Every turn of its player'],
  [/^at the beginning of (?:each|the)\b/i, 'Every turn'],
  [/^at the beginning of combat on your turn\b/i, 'Every combat of its player'],
  [/^at the beginning of combat\b/i, 'Every combat'],
  [/^whenever\b/i, 'Every time'],
  [/^when\b/i, 'Once, when'],
];

/**
 * [{tag, text}]: one for each line of rules text. c: {name, types, type}. tag is '' for a line of keywords and for a line that
 * only goes on with the one before it (a mode "• ...", a level).
 */
export function cardLines(c, text) {
  const own = String(c?.name || '').split(' // ').flatMap(n => [n, n.split(',')[0]]).filter(n => n.length > 2).sort((a, b) => b.length - a.length);
  const kinds = [].concat(c?.types || [], c?.type || []).join(' ');
  const once = /\b(?:instant|sorcery)\b/i.test(kinds);
  return String(text || '').split('\n').map(s => s.trim()).filter(Boolean).map(line => {
    let bare = line.replace(/\([^()]*\)/g, ' ').replace(/\s+/g, ' ').trim();
    for (const n of own) bare = bare.split(n).join('~');
    bare = bare.replace(/^[A-Z][\w' -]{2,30} — (?=[A-Z{])/, '');   // an ability word: "Landfall — Whenever ..."
    if (!bare) return { tag: '', text: line };                       // only a reminder in parentheses
    if (/^[•·*]|^\+ |^(?:LEVEL|\d+[-+])/.test(bare)) return { tag: '', text: line };
    const m = COST.exec(bare);
    if (m) return { tag: /\badd\b/i.test(bare.slice(m[0].length, m[0].length + 5)) ? 'For mana' : /^[+−–[-]|^0:/.test(bare) ? 'Once a turn' : 'For its cost', text: line };
    for (const [re, tag] of EVENTS) if (re.test(bare)) return { tag, text: line };
    if (!/[.”"]$/.test(bare) || bare.length < 28 && !/ /.test(bare.replace(/[,.].*/, ''))) return { tag: '', text: line };   // "Flying, vigilance", "Ward {2}"
    return { tag: once ? 'Now' : 'As long as it is here', text: line };
  });
}

/** "You" on somebody else's card is that player: said once, when the text has the word. */
export const youMeans = (text, who) => who && /\byou(?:r|rs)?\b/i.test(String(text || '').replace(/\([^()]*\)/g, ' ')) ? who : '';

/** The lines as HTML. fmt turns "{2}" into pictures (util.js richText). */
export const linesHtml = (c, text, fmt) => cardLines(c, text).map(l => `<p class="tw-cl${l.tag ? '' : ' tw-cl-plain'}">${l.tag ? `<b>${l.tag}</b> ` : ''}${fmt(l.text)}</p>`).join('');
