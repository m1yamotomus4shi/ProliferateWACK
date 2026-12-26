// Proliferate table (fork): what the words on a card do, for the box beside the hovered card. GPL-3.0-or-later; see NOTICE.md.
// keywords.js has the keywords whose reminder needs no number. This file adds the actions ("populate"), the tokens and counters
// a card only names, and the keywords with a number or a cost, worded so that no number is needed. The wording follows the
// reminder text printed on the cards. Ability words (landfall, delirium...) are left out: the card spells those out itself.
import { KW } from './keywords.js';

const N = '(?:\\d+|X|one|two|three|four|five|six|seven|eight|nine|ten)';
const art = 'It\'s an artifact with ';
/** [name, how the rules text says it, what it does]. Patterns ignore upper / lower case unless a token's name needs it. */
const WORDS = [
  ['Populate', /\bpopulates?\b/i, 'Create a token that\'s a copy of a creature token you control.'],
  ['Proliferate', /\bproliferates?\b/i, 'Choose any number of permanents and/or players, then give each another counter of each kind already there.'],
  ['Scry', /\bscry\b|\bscries\b/i, 'Look at that many cards from the top of your library, then put any number of them on the bottom and the rest on top in any order.'],
  ['Surveil', /\bsurveils?\b/i, 'Look at that many cards from the top of your library, then put any number of them into your graveyard and the rest on top in any order.'],
  ['Fateseal', /\bfateseals?\b/i, 'Look at that many cards from the top of an opponent\'s library, then put any number of them on the bottom and the rest on top in any order.'],
  ['Mill', /\bmill(?:s|ed)?\b/i, 'Put that many cards from the top of the library into the graveyard.'],
  ['Investigate', /\binvestigates?\b/i, 'Create a Clue token. ' + art + '"{2}, Sacrifice this token: Draw a card."'],
  ['Amass', /\bamass(?:es)?\b/i, 'Put that many +1/+1 counters on an Army you control. If you don\'t control one, create a 0/0 black Army creature token first.'],
  ['Adapt', new RegExp(`\\badapts? ${N}\\b`, 'i'), 'If this creature has no +1/+1 counters on it, put that many +1/+1 counters on it.'],
  ['Monstrosity', /\bmonstrosity\b/i, 'If this creature isn\'t monstrous, put that many +1/+1 counters on it and it becomes monstrous.'],
  ['Explore', /\bexplor(?:es?|ed)\b/i, 'Reveal the top card of your library. If it\'s a land, put it into your hand. Otherwise, put a +1/+1 counter on the creature, then put the card back or into your graveyard.'],
  ['Connive', /\bconniv(?:es?|ed)\b/i, 'Draw a card, then discard a card. If you discarded a nonland card, put a +1/+1 counter on that creature.'],
  ['Discover', new RegExp(`\\bdiscovers? ${N}\\b`, 'i'), 'Exile cards from the top of your library until you exile a nonland card with that mana value or less. Cast it for free or put it into your hand. The rest go to the bottom.'],
  ['Fight', /\bfights?\b/i, 'Each of the two creatures deals damage equal to its power to the other.'],
  ['Goad', /\bgoad(?:s|ed)?\b/i, 'Until your next turn, that creature attacks each combat if able and attacks a player other than you if able.'],
  ['Manifest dread', /\bmanifests? dread\b/i, 'Look at the top two cards of your library. Put one onto the battlefield face down as a 2/2 creature and the other into your graveyard. If it\'s a creature card, turn it face up any time for its mana cost.'],
  ['Manifest', /\bmanifest(?:s|ed)?\b(?! dread)/i, 'Put the card onto the battlefield face down as a 2/2 creature. If it\'s a creature card, turn it face up any time for its mana cost.'],
  ['Cloak', /\bcloaks? (?:the|a|that|it|those|them|up|two|three|X)\b/i, 'Put the card onto the battlefield face down as a 2/2 creature with ward {2}. If it\'s a creature card, turn it face up any time for its mana cost.'],
  ['Learn', /(?:^|[,.:—] ?|\bthen |\band |\bmay )learn(?=[.,]| ?$)/im, 'You may put a Lesson card you own from outside the game into your hand, or discard a card to draw a card.'],
  ['Venture into the dungeon', /\bventures? into the dungeon\b/i, 'Enter the first room of a dungeon, or go on to the next room. Each room has an effect.'],
  ['The initiative', /\bthe initiative\b/i, 'Whoever takes it, and again at each of their upkeeps, ventures into the Undercity dungeon. Deal combat damage to that player with a creature to take it.'],
  ['The monarch', /\bthe monarch\b/i, 'The monarch draws a card at the beginning of their end step. Deal combat damage to them with a creature to become the monarch.'],
  ['The Ring tempts you', /\bthe ring tempts\b/i, 'Choose a creature you control as your Ring-bearer. It becomes legendary and harder to block, and your Ring gains one more ability each time, up to four.'],
  ['Exert', /\bexert(?:s|ed)?\b/i, 'An exerted creature won\'t untap during your next untap step.'],
  ['Incubate', /\bincubates?\b/i, 'Create an Incubator token with that many +1/+1 counters and "{2}: Transform this token." It transforms into a 0/0 Phyrexian artifact creature.'],
  ['Clash', /\bclash(?:es)?\b/i, 'Each clashing player reveals the top card of their library, then puts it on the top or bottom. The higher mana value wins.'],
  ['Detain', /\bdetain(?:s|ed)?\b/i, 'Until your next turn, that permanent can\'t attack or block and its activated abilities can\'t be activated.'],
  ['Support', new RegExp(`\\bsupport ${N}\\b`, 'i'), 'Put a +1/+1 counter on each of up to that many target creatures.'],
  ['Bolster', /\bbolsters?\b/i, 'Choose a creature with the least toughness among creatures you control and put that many +1/+1 counters on it.'],
  ['Meld', /\bmelds? (?:them|with|into)\b/i, 'Both cards become one big creature: turn them over and put them together.'],
  ['Regenerate', /\bregenerat(?:es?|ed)\b/i, 'The next time it would be destroyed this turn, it isn\'t. Instead tap it, remove all damage from it, and remove it from combat.'],
  ['Suspect', /\bsuspect(?:s|ed)?\b/i, 'A suspected creature has menace and can\'t block.'],
  ['Forage', /\bforages?\b/i, 'Exile three cards from your graveyard or sacrifice a Food.'],
  ['Collect evidence', /\bcollect(?:s|ed)? evidence\b/i, 'Exile cards with at least that total mana value from your graveyard.'],
  ['Behold', /\bbehold\b|\bbeheld\b/i, 'Choose a permanent of that kind you control, or reveal a card of that kind from your hand.'],
  ['Blight', new RegExp(`\\bblights? ${N}\\b`, 'i'), 'Put that many -1/-1 counters on a creature you control.'],
  ['Endure', new RegExp(`\\bendures? ${N}\\b`, 'i'), 'Put that many +1/+1 counters on this creature, or create a white Spirit creature token with that power and toughness.'],
  ['Earthbend', /\bearthbends?\b/i, 'Target land you control becomes a 0/0 creature with haste that\'s still a land. Put that many +1/+1 counters on it. When it dies or is exiled, it comes back tapped.'],
  ['Airbend', /\bairbends?\b/i, 'Exile it. While it\'s exiled, its owner may cast it for {2} rather than its mana cost.'],
  ['Waterbend', /\bwaterbends?\b/i, 'While paying this cost, you can tap your artifacts and creatures to help. Each one pays for {1}.'],
  ['Time travel', /\btime travel\b/i, 'For each suspended card you own and each permanent you control with a time counter on it, you may add or remove a time counter.'],
  ['Phase out', /\bphase(?:s|d)? out\b/i, 'It\'s treated as though it doesn\'t exist until its controller\'s next turn. What is attached to it goes along.'],
  ['Seek', /\bseeks? (?:a|an|two|three|X|that|cards?)\b/i, 'Put a random card that fits from your library into your hand. Nothing is revealed and you don\'t shuffle.'],
  ['Conjure', /\bconjures?\b/i, 'Create a real card out of nothing. It stays a card for the rest of the game.'],
  ['Heist', /\bheists?\b/i, 'Look at three random nonland cards in that library and exile one face down. You may cast it, with mana of any type.'],
  ['Perpetually', /\bperpetual(?:ly)?\b/i, 'The change stays on the card for the rest of the game, wherever it goes.'],
  ['Commit a crime', /\bcommit(?:s|ted|ting)? a crime\b/i, 'Target an opponent, anything they control, or a card in their graveyard.'],
  ['Expend', /\bexpends?\b/i, 'You expend a number when you spend that much total mana in a turn.'],
  ['Historic', /\bhistoric\b/i, 'Artifacts, legendaries, and Sagas are historic.'],
  ['Outlaw', /\boutlaws?\b/i, 'Assassins, Mercenaries, Pirates, Rogues, and Warlocks are outlaws.'],
  ['Modified', /\bmodified\b/i, 'A creature with a counter on it, with Equipment attached, or with an Aura of its controller attached is modified.'],
  ['Party', /\b(?:your|full|their) party\b/i, 'Your party is up to one each of Cleric, Rogue, Warrior, and Wizard.'],
  ['Exhaust', /\bexhaust\b/i, 'Activate each exhaust ability only once.'],
  ['Power-up', /\bpower-up\b/i, 'Activate each power-up ability only once. It costs less by this card\'s mana cost if it entered this turn.'],
  ['Emblem', /\bemblems?\b/i, 'An emblem stays for the rest of the game. Nothing can remove it.'],
  // tokens and counters a card only names
  ['Treasure', /\bTreasures?\b/, art + '"{T}, Sacrifice this token: Add one mana of any color."'],
  ['Clue', /\bClues?\b/, art + '"{2}, Sacrifice this token: Draw a card."'],
  ['Food', /\bFoods?\b/, art + '"{2}, {T}, Sacrifice this token: You gain 3 life."'],
  ['Blood', /\bBlood tokens?\b/, art + '"{1}, {T}, Discard a card, Sacrifice this token: Draw a card."'],
  ['Map', /\bMap tokens?\b/, art + '"{1}, {T}, Sacrifice this token: Target creature you control explores. Activate only as a sorcery."'],
  ['Powerstone', /\bPowerstones?\b/, art + '"{T}: Add {C}. This mana can\'t be spent to cast a nonartifact spell."'],
  ['Junk', /\bJunk tokens?\b/, art + '"{T}, Sacrifice this token: Exile the top card of your library. You may play that card this turn. Activate only as a sorcery."'],
  ['Lander', /\bLander tokens?\b/, art + '"{2}, {T}, Sacrifice this token: Search your library for a basic land card, put it onto the battlefield tapped, then shuffle."'],
  ['Mutagen', /\bMutagen tokens?\b/, art + '"{1}, {T}, Sacrifice this token: Put a +1/+1 counter on target creature. Activate only as a sorcery."'],
  ['Energy', /\{E\}|\benergy counters?\b/i, 'You keep energy counters until you pay them for an effect that asks for {E}.'],
  ['Rad counter', /\brad counters?\b/i, 'At the start of your main phase, mill that many cards. For each nonland card milled, lose 1 life and one rad counter.'],
  ['Stun counter', /\bstun counters?\b/i, 'If it would become untapped, remove a stun counter from it instead.'],
  ['Shield counter', /\bshield counters?\b/i, 'If it would be dealt damage or destroyed, remove a shield counter from it instead.'],
  ['Finality counter', /\bfinality counters?\b/i, 'If a creature with a finality counter on it would die, exile it instead.'],
  ['Poison counter', /\bpoison(?:ed)?\b/i, 'A player with ten or more poison counters loses the game.'],
];

const COST = 'Pay the cost shown';
/** Keywords with a number, a cost or a kind: "Ward {2}", "Equip {1}". Found as a keyword line or in Forge's own list. */
const NUM = {
  'Absorb': 'If a source would deal damage to this creature, prevent that much of it.',
  'Affinity': 'This spell costs {1} less to cast for each permanent of that kind you control.',
  'Afflict': 'Whenever this creature becomes blocked, defending player loses that much life.',
  'Afterlife': 'When this creature dies, create that many 1/1 white and black Spirit creature tokens with flying.',
  'Annihilator': 'Whenever this creature attacks, defending player sacrifices that many permanents.',
  'Backup': 'When this creature enters, put that many +1/+1 counters on target creature. If that\'s another creature, it gains the abilities below until end of turn.',
  'Bloodthirst': 'If an opponent was dealt damage this turn, this creature enters with that many +1/+1 counters.',
  'Bushido': 'Whenever this creature blocks or becomes blocked, it gets +1/+1 for each point of bushido until end of turn.',
  'Buyback': 'You may pay this extra cost as you cast the spell. If you do, it goes back to your hand instead of your graveyard.',
  'Casualty': 'As you cast this spell, you may sacrifice a creature with at least that power. When you do, copy this spell.',
  'Champion': 'When this enters, sacrifice it unless you exile another permanent of that kind you control. That one returns when this leaves.',
  'Craft': `${COST} and exile this with the materials it names: it returns transformed. Only as a sorcery.`,
  'Crew': 'Tap creatures you control with at least that total power: this Vehicle becomes an artifact creature until end of turn.',
  'Cycling': `${COST} and discard this card: draw a card.`,
  'Devour': 'As this enters, you may sacrifice creatures. It enters with that many +1/+1 counters for each one.',
  'Dredge': 'If you would draw a card, you may mill that many cards instead and return this card from your graveyard to your hand.',
  'Embalm': `${COST} and exile this card from your graveyard: create a token copy of it that's a white Zombie. Only as a sorcery.`,
  'Emerge': 'You may cast this by sacrificing a creature and paying the emerge cost reduced by that creature\'s mana value.',
  'Encore': `${COST} and exile this card from your graveyard: for each opponent, create a token copy that attacks them this turn. Sacrifice them at the end step.`,
  'Equip': `${COST}: attach this to target creature you control. Only as a sorcery.`,
  'Eternalize': `${COST} and exile this card from your graveyard: create a 4/4 black Zombie token copy of it. Only as a sorcery.`,
  'Fabricate': 'When this enters, put that many +1/+1 counters on it, or create that many 1/1 Servo artifact creature tokens.',
  'Fading': 'This enters with that many fade counters. Remove one at each of your upkeeps. If you can\'t, sacrifice it.',
  'Firebending': 'Whenever this creature attacks, add that much {R}. This mana lasts until end of combat.',
  'Frenzy': 'Whenever this creature attacks and isn\'t blocked, it gets that much power until end of turn.',
  'Graft': 'This enters with that many +1/+1 counters. Whenever another creature enters, you may move one of them onto it.',
  'Hideaway': 'When this enters, look at that many cards from the top of your library, exile one face down, and put the rest on the bottom.',
  'Impending': 'Cast for its impending cost, it enters with that many time counters and isn\'t a creature until the last is removed. Remove one at each of your end steps.',
  'Kicker': 'You may pay this extra cost as you cast the spell for a stronger effect.',
  'Level up': `${COST}: put a level counter on this. Only as a sorcery.`,
  'Mayhem': 'You may cast this card from your graveyard for its mayhem cost if you discarded it this turn.',
  'Mobilize': 'Whenever this creature attacks, create that many tapped and attacking 1/1 red Warrior tokens. Sacrifice them at the next end step.',
  'Modular': 'This enters with that many +1/+1 counters. When it dies, you may put its +1/+1 counters on target artifact creature.',
  'Multikicker': 'You may pay this extra cost any number of times as you cast the spell.',
  'Ninjutsu': `${COST} and return an unblocked attacker you control to hand: put this card onto the battlefield from your hand tapped and attacking.`,
  'Commander ninjutsu': `${COST} and return an unblocked attacker you control to hand: put this card onto the battlefield from your hand or the command zone tapped and attacking.`,
  'Outlast': `${COST} and tap this creature: put a +1/+1 counter on it. Only as a sorcery.`,
  'Offspring': 'You may pay this extra cost. If you do, when this creature enters, create a 1/1 token copy of it.',
  'Partner with': 'You can have both as commanders. When this enters, target player may put its partner into their hand from their library.',
  'Plot': `${COST} and exile this card from your hand. Cast it as a sorcery on a later turn without paying its mana cost.`,
  'Poisonous': 'Whenever this creature deals combat damage to a player, that player gets that many poison counters.',
  'Protection': 'It can\'t be blocked, targeted, dealt damage, enchanted, or equipped by anything of that kind.',
  'Prowl': 'You may cast this for its prowl cost if a creature you control of its type dealt combat damage to a player this turn.',
  'Rampage': 'Whenever this creature becomes blocked, it gets that bonus for each blocker beyond the first.',
  'Recover': 'When a creature goes to your graveyard, you may pay this cost to return this card from your graveyard to your hand. Otherwise, exile it.',
  'Reconfigure': `${COST}: attach this to target creature you control, or unattach it. While attached, it isn't a creature. Only as a sorcery.`,
  'Reinforce': `${COST} and discard this card: put that many +1/+1 counters on target creature.`,
  'Renown': 'The first time this creature deals combat damage to a player, put that many +1/+1 counters on it and it becomes renowned.',
  'Replicate': 'You may pay this cost any number of times as you cast the spell. Copy it that many times.',
  'Ripple': 'When you cast this, you may reveal that many cards from the top of your library and cast any with the same name for free.',
  'Saddle': 'Tap other creatures you control with at least that total power: this Mount becomes saddled until end of turn. Only as a sorcery.',
  'Scavenge': `${COST} and exile this card from your graveyard: put +1/+1 counters equal to its power on target creature. Only as a sorcery.`,
  'Sneak': 'You may cast this for its sneak cost during the declare blockers step if you also return an unblocked attacker you control to hand.',
  'Soulshift': 'When this creature dies, you may return a Spirit card with that mana value or less from your graveyard to your hand.',
  'Splice': 'As you cast a spell of that kind, you may reveal this card and pay its splice cost to add its effect to that spell.',
  'Squad': 'You may pay this extra cost any number of times. When this creature enters, create that many token copies of it.',
  'Station': 'Tap another creature you control: put charge counters equal to its power on this. Only as a sorcery. It gets stronger at the numbers shown.',
  'Suspend': `${COST} and exile this card from your hand with that many time counters. Remove one at each of your upkeeps. When the last is removed, play it for free.`,
  'Teamwork': 'As you cast this spell, you may tap creatures you control with at least that total power for a stronger effect.',
  'Toxic': 'Players dealt combat damage by this creature also get that many poison counters.',
  'Transmute': `${COST} and discard this card: search your library for a card with the same mana value and put it into your hand. Only as a sorcery.`,
  'Tribute': 'As this creature enters, an opponent of your choice may put that many +1/+1 counters on it.',
  'Unearth': `${COST}: return this card from your graveyard to the battlefield with haste. Exile it at the next end step or if it would leave. Only as a sorcery.`,
  'Vanishing': 'This enters with that many time counters. Remove one at each of your upkeeps. When the last is removed, sacrifice it.',
  'Ward': 'Whenever this becomes the target of a spell or ability an opponent controls, counter it unless that player pays the ward cost.',
  'Web-slinging': 'You may cast this for its web-slinging cost if you also return a tapped creature you control to its owner\'s hand.',
};
const TYPECYCLING = 'and discard this card: search your library for a card of that type, reveal it, put it into your hand, then shuffle.';
/** What most players know first: these come last, so a full box drops them before the rare ones. */
const BASIC = new Set(['Flying', 'Trample', 'Haste', 'Vigilance', 'Reach', 'Defender', 'Lifelink', 'Deathtouch', 'Menace', 'First Strike', 'Double Strike', 'Flash', 'Indestructible', 'Hexproof', 'Equip', 'Enchant']);
/** Keywords that a card gives away in a sentence ("gains flying", "with menace"). Only words that mean nothing else there. */
const GIVEN = ['flying', 'first strike', 'double strike', 'deathtouch', 'haste', 'hexproof', 'indestructible', 'lifelink', 'menace', 'reach', 'trample', 'vigilance', 'shroud', 'defender', 'flash', 'infect', 'wither', 'prowess',
  'persist', 'undying', 'cascade', 'convoke', 'flashback', 'myriad', 'annihilator', 'ward', 'toxic', 'protection', 'skulk', 'fear', 'intimidate', 'shadow', 'horsemanship', 'exalted', 'evolve', 'mentor', 'training', 'riot',
  'decayed', 'changeling', 'delve', 'improvise', 'storm', 'affinity', 'suspend', 'foretell', 'unearth', 'escape', 'retrace', 'jump-start', 'rebound', 'split second', 'encore', 'mobilize', 'firebending', 'dethrone', 'melee', 'battle cry', 'phasing', 'extort', 'cycling'];
const numKey = new Map(Object.keys(NUM).map(k => [k.toLowerCase(), k]));
const rx = s => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
const NAMES = [...numKey.keys(), ...Object.keys(KW)].sort((a, b) => b.length - a.length);
const LINE = new RegExp(`^(?:basic )?(${NAMES.map(rx).join('|')}|[a-z]+cycling)(?=$|[ ,;{—–-])`, 'i');
const GIFT = new RegExp(`(?:\\b(?:gains?|has|have|had|with|and|or|without)\\b|[,"]) "?(${GIVEN.map(rx).join('|')})(?=$|[\\s,.;:"{—])`, 'gi');

const bag = s => new Set(String(s).toLowerCase().replace(/[^a-z0-9+/ ]+/g, ' ').split(/\s+/).filter(w => w.length > 3));
/** The card's own reminder text (in parentheses) says the same: most of the longer words of one are in the other. */
function said(reminders, why) {
  const a = bag(why);
  return reminders.some(b => { let n = 0; for (const w of a) if (b.has(w)) n++; const least = Math.min(a.size, b.size); return least > 1 && n / least >= .6; });
}

/**
 * [[Name, what it does], ...] for a card's rules text: actions and named things in reading order, then keywords, then the
 * basic keywords. Nothing the card explains itself, nothing twice.
 */
export function explain(c, text = '') {
  let t = String(text || '');
  const reminders = [...t.matchAll(/\(([^()]*)\)/g)].map(m => bag(m[1]));
  const own = String(c?.name || '').split(' // ').flatMap(n => [n, n.split(',')[0]]).filter(n => n.length > 3);
  t = t.replace(/\([^()]*\)/g, ' ');
  for (const n of own) t = t.split(n).join('this');   // "Goblin Fight Promoter" names no action
  const found = [], seen = new Set();
  const add = (name, why, at) => { if (why && !seen.has(name.toLowerCase())) { seen.add(name.toLowerCase()); found.push({ name, why, at }); } };
  for (const [name, re, why] of WORDS) { const m = re.exec(t); if (m) add(name, why, m.index); }
  const word = (w, at) => {
    const k = String(w || '').trim().toLowerCase().replace(/^basic /, '');
    if (KW[k]) add(KW[k][0], KW[k][1], at);
    else if (numKey.has(k)) add(numKey.get(k), NUM[numKey.get(k)], at);
    else if (/^[a-z]+cycling$/.test(k)) add(k[0].toUpperCase() + k.slice(1), `${COST} ${TYPECYCLING}`, at);
  };
  for (const k of Array.isArray(c?.keywords) ? c.keywords : []) { const m = LINE.exec(String(k)); if (m) word(m[1], 1e6); }
  for (const line of t.split('\n')) {
    // a keyword line: "Flying, vigilance", "Ward {2}", "Equip {1}" (every part is a keyword; a sentence never is)
    const parts = line.split(/[,;] /).map(s => s.trim()).filter(Boolean);
    if (/^partner with /i.test(line)) word('partner with', 1e6);   // ("Trynn, Champion of Freedom" is a name)
    else if (parts.length && parts.every(p => LINE.test(p)) && !/^[^{—:]*\.\s*\S/.test(line)) for (const p of parts) word(LINE.exec(p)[1], 1e6);
    for (let m, re = new RegExp(GIFT); (m = re.exec(line));) { word(m[1], 2e6); re.lastIndex = m.index + m[0].length; }
  }
  const rank = f => BASIC.has(f.name) ? 1e9 : f.at;
  return found.filter(f => !said(reminders, f.why)).sort((a, b) => rank(a) - rank(b)).map(f => [f.name, f.why]);
}

/** One line per word, or '' when there is nothing to explain. fmt turns "{2}" into pictures. */
export function explainHtml(c, text, fmt, most = 99) {
  const list = explain(c, text).slice(0, most);
  return list.length ? `<div class="tw-ins-kw">${list.map(([n, r]) => `<div><b>${fmt(n)}</b> ${fmt(r)}</div>`).join('')}</div>` : '';
}
