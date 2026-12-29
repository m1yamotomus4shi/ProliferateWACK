// Names that strangers read (open tables, friend requests): no rude words, no links or addresses. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
// A net with holes on purpose: who means it gets through. The host can say no, remove and block.
const ANYWHERE = 'nigger nigga niqqer niqqa faggot kike wetback fuck fvck cunt whore rapist hitler nazi pussy penis vagina porn shithead bitch asshole dickhead kkk killyourself killurself'.split(' ');
const ALONE = 'fag fags gook chink spic coon tranny retard shit slut rape cock cum tits anal nazis heil jizz twat wank kys discord'.split(' ');
const FINE = 'therapist grapist scunthorpe'.split(' ');    // honest words with one of those inside
const LETTER = { 0: 'o', 1: 'i', 3: 'e', 4: 'a', 5: 's', 7: 't', '@': 'a', $: 's', '!': 'i' };
/** A web or e-mail address (the usual endings; "A.J.Smith" is none), "somebody dot com", "@somebody", a phone number in any digits. */
const ADDRESS = /:\/\/|www\.|[a-z0-9-]\.(com|net|org|gg|io|me|tv|co|us|uk|ca|de|fr|es|it|nl|eu|ru|pl|br|xyz|info|app|dev|link|site|online|shop|store|live|club|ly|to|cc|top|biz|edu|gov)(?![a-z])|\bdot (com|net|org|gg)\b|\bgg\/|@[a-z0-9_]|(?:\p{Nd}[ .-]?){7,}/iu;

export function rude(name) {
  const words = String(name).normalize('NFKD').toLowerCase().replace(/[013457@$!]/g, c => LETTER[c]).replace(/[^a-z ]/g, '').split(' ').filter(w => w && !FINE.includes(w));
  const all = words.join('');
  const glued = words.every(w => w.length < 3) ? [all] : [];   // ("n i g g e r"; but not "Open Island")
  if (all.includes('killyourself') || all.includes('killurself')) return true;
  return [...words, ...glued].some(w => ALONE.includes(w) || ANYWHERE.some(x => w.includes(x)));
}

/** Letters of two alphabets in one word: made to look like another name. */
const mixed = n => n.split(' ').some(w => /\p{Script=Latin}/u.test(w) && /[\p{Script=Cyrillic}\p{Script=Greek}]/u.test(w));

/** At most 24 characters, plain ones. A name that is rude, or a link, an e-mail address or a phone number, becomes "Player". */
export function cleanName(raw) {
  let n = String(raw ?? '').normalize('NFKC').replace(/[\p{C}\p{Z}\s]+/gu, ' ').replace(/[<>"`\\]/g, '').replace(/\u2024/g, '.').trim();
  n = [...n].slice(0, 24).join('').trim();
  if (!n || /^you$/i.test(n) || rude(n) || mixed(n) || ADDRESS.test(n)) return 'Player';
  return n;
}
