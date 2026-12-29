// Proliferate: My Collection, the part without a page: what an import asks, what it sends, plain words, the window of a long list. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
// (bridge/test/web/collection.check.mjs; the server's side: docs/APP-API.md "My Collection")

export const num = n => Number(n || 0).toLocaleString('en-US');
export const cards = n => `${num(n)} card${n === 1 ? '' : 's'}`;

/** Everything the player has said about the import on the screen. chosen: question id -> value; asked: id -> question. */
export const newImport = (files = [], text = '') => ({ files, text, mode: 'add', chosen: {}, asked: new Map() });

const Q = (id, title, sub, options, extra = {}) => ({ id, title, sub, options, ...extra });   // options[0] is the likely answer
const opt = (value, label) => ({ value, label });

/** The questions in one answer of the server, the likely reply first. */
export function questionsOf(r) {
  const out = [];
  if (r.why === 'sameFile') out.push(Q('file', 'You added this list already', r.error, [opt('skip', 'Leave it as it is'), opt('again', 'Add all of it a second time')]));
  if (r.why === 'newer') out.push(Q('file', 'Is this a newer copy of your list?', `${num(r.have)} of its ${num(r.of)} cards are in your collection already.`, [opt('replace', 'Yes, replace the old list'), opt('again', 'No, add every card on top')]));
  if (!r.ok) return out;
  const a = r.added;
  if (a && a.first) out.push(Q('added', a.inList === 1 ? 'A card you added by hand is in this list too' : `${num(a.inList)} cards you added by hand are in this list too`, 'Are they the same cards?', [opt('', 'Yes, count them once'), opt('more', 'No, I have both')]));
  else if (a && a.others > 0) out.push(Q('added', `You added ${cards(a.cards)} by hand`, a.inList ? `${num(a.inList)} of them ${a.inList === 1 ? 'is' : 'are'} in the new list and count${a.inList === 1 ? 's' : ''} once. What about the other ${num(a.others)}?` : `The new list doesn't have ${a.others === 1 ? 'it' : 'them'}.`, [opt('', a.others === 1 ? 'Keep it' : `Keep the ${num(a.others)}`), opt('drop', a.others === 1 ? "I don't have it any more" : "I don't have them any more")]));
  for (const d of r.decks || []) if (d.how === 'ask') out.push(deckQuestion(d));
  for (const d of r.sameDecks || []) out.push(Q('same:' + d.name, `Do you own “${d.name}” twice?`, `It has the same cards as your deck “${d.like}”.`, [opt('', 'No, it is the same deck'), opt('out', 'Yes, I own both')], { name: d.name }));
  for (const l of r.lists || []) out.push(Q('list:' + l.name, `Is “${l.name}” a wish list?`, `${cards(l.cards)} in a ManaBox list.`, [opt('', "Yes, don't count it"), opt('own', 'No, I own these cards')], { name: l.name }));
  for (const f of r.folderDecks || []) out.push(Q('folder:' + f.name, `Is the folder “${f.name}” a deck?`, `It has ${cards(f.cards)}.`, [opt('', 'No, just a folder'), opt('deck', 'Yes, a deck I own')], { name: f.name }));
  return out;
}

/** One deck that waits for its answer (also outside an import). */
export function deckQuestion(d) {
  const some = d.inListCards === 0 ? 'None' : num(d.inListCards);
  const both = [opt('in', 'Yes, count them once'), opt('out', 'No, add this deck on top')];
  return Q('deck:' + d.name, `Are the cards of “${d.name}” already in your list?`,
    `${some} of its ${num(d.ofCards)} cards are there${d.sameVersion ? `, ${num(d.sameVersion)} in the same version` : ''}. Basic lands not counted.`,
    d.question && d.question.likely === 'out' ? both.reverse() : both, { name: d.name, deck: d.id });
}

export const chosen = (imp, q) => imp.chosen[q.id] ?? q.options[0].value;

/** Keeps the questions of this answer; true = one is new and its likely reply changes the result, so the preview must run once more. */
export function takeQuestions(imp, r) {
  let again = false;
  for (const q of questionsOf(r)) {
    if (!imp.asked.has(q.id) && (q.id.startsWith('deck:') || q.id === 'file')) again = again || chosen(imp, q) !== 'skip';
    if (!imp.asked.has(q.id) || !q.id.startsWith('deck:')) imp.asked.set(q.id, q);   // a deck's numbers: as they were when it was unclear
  }
  // the question about hand-added cards belongs to the answer above it (replace or not)
  if (r.ok && !(r.added && (r.added.first || r.added.others > 0))) imp.asked.delete('added');
  return again;
}

/** The body for /api/collection/preview and /import. */
export function importBody(imp) {
  const b = { mode: imp.mode, answers: {}, countLists: [], foldersAsDecks: [] };
  if (imp.files.length) b.files = imp.files.map(f => ({ name: f.name, ...(f.base64 !== undefined ? { base64: f.base64 } : { text: f.text }) }));
  if (imp.text.trim()) b.text = imp.text;
  for (const q of imp.asked.values()) {
    const v = chosen(imp, q);
    if (q.id === 'file') { if (v === 'replace') b.mode = 'replace'; else if (v === 'again') b.again = true; }
    else if (q.id === 'added') { if (v) b.added = v; }
    else if (q.id.startsWith('list:')) { if (v) b.countLists.push(q.name); }
    else if (q.id.startsWith('folder:')) { if (v) b.foldersAsDecks.push(q.name); }
    else if (v) b.answers[q.name] = v;
  }
  return b;
}

/** Which rows of a long list are drawn: only what is on the screen and a little around it. */
export function windowOf(scrollTop, height, row, total, extra = 8) {
  const from = Math.max(0, Math.floor(scrollTop / row) - extra);
  return { from, to: Math.max(from, Math.min(total, Math.ceil((scrollTop + height) / row) + extra)) };
}
/** The pages (of size rows) that hold the rows from..to. */
export function pagesOf(from, to, size) {
  const out = [];
  for (let p = Math.floor(from / size); p * size < to; p++) out.push(p);
  return out;
}

/** Where a card is, in one short line: "3 free · Atraxa · Krenko 2", "32 free · in 5 decks". */
export function whereText(c) {
  const in_ = (c.decks || []).map(d => d.count > 1 ? `${d.name} ${d.count}` : d.name);
  if (in_.length > 2) in_.splice(0, 9999, `in ${in_.length} decks`);
  return [c.free ? `${num(c.free)} free` : c.owned ? 'none free' : '', ...in_].filter(Boolean).join(' · ');
}

const COND = { NM: 'Near mint', LP: 'Lightly played', MP: 'Moderately played', HP: 'Heavily played', PL: 'Played', DMG: 'Damaged', M: 'Mint' };
/** One version of a card in words: "Commander Legends 472 · foil · German". */
export function versionText(p) {
  let lang = p.language;
  try { if (lang && lang !== 'en') lang = new Intl.DisplayNames(['en'], { type: 'language' }).of({ zhs: 'zh-Hans', zht: 'zh-Hant' }[lang] || lang); } catch { /* as it is */ }
  return [[p.setName || p.set, p.number].filter(Boolean).join(' ') || 'Version not known', p.finish, COND[p.condition] || p.condition, lang === 'en' ? '' : lang, p.notes, p.notSure && p.set ? 'version not sure' : ''].filter(Boolean).join(' · ');
}
