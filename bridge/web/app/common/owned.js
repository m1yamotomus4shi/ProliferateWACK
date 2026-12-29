// Proliferate: "I own this deck" (My Collection) for deck tiles and the collection page: mark, answer the one question, lock, take apart. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { get, post } from './api.js';
import { dialog, confirmDialog, toast, esc } from './ui.js';
import { deckQuestion, cards } from './collection.js';

/** A change of the collection. Throws the server's own words. */
export async function change(route, body) {
  const r = await post('/api/collection/' + route, body);
  if (!r.ok) throw Object.assign(new Error(r.error || 'Nothing was changed.'), { reply: r });
  return r;
}
let said = null;   // the notice with Undo: gone after the next change, which it would take back instead of its own
export const changed = () => { if (said) said.close(); said = null; window.dispatchEvent(new Event('collection-changed')); };
export async function undoLast() { did((await change('undo', { confirm: true, last: true })).text, { label: 'Bring it back', run: undoLast }); }
const undo = { label: 'Undo', run: undoLast };
/** Says what was done, with Undo beside it. */
export const did = (text, action = undo) => { changed(); said = toast(text, 'good', 9000, action); };

/** The owned decks by their file in My Decks: file -> deck. */
export async function ownedDecks() {
  const r = await get('/api/collection/decks');
  return r && r.ok ? r.decks : [];
}

/** The one question of a deck, as a window; the likely answer is the gold button. Returns the deck, answered or still open. */
export async function askDeck(d) {
  const q = deckQuestion(d);
  const r = await dialog({ title: q.title, body: `<p>${esc(q.sub)}</p>`, buttons: [...q.options.slice(1).map(o => ({ label: o.label, value: o.value })), { label: q.options[0].label, value: q.options[0].value, kind: 'primary' }] });
  return r && r.value ? change('deck/answer', { deck: d.id, answer: r.value }) : d;
}

/** Marks a deck of My Decks or a precon as owned on paper. quiet: several in a row, the page says it once. Returns the deck or null. */
export async function ownDeck(what, { quiet = false } = {}) {
  let d;
  try { d = await change('deck/own', what); } catch (e) {
    if (!/two of them/.test(e.message)) { toast(e.message, 'bad', 9000); return null; }
    if (!await confirmDialog('Do you own it twice?', e.message.replace(/ If you own two.*$/, ''), 'Yes, I own both', 'primary', 'No')) return null;
    try { d = await change('deck/own', { ...what, again: true }); } catch (x) { toast(x.message, 'bad', 9000); return null; }
  }
  if (quiet) return d;
  if (d.how === 'ask') d = await askDeck(d);
  did(d.how === 'ask' ? `“${d.name}” is marked as yours. Its question waits in My Collection.`
    : d.how === 'in' ? `“${d.name}” is marked as yours. Its cards were in your list already and count once.` : `“${d.name}” is marked as yours, with its ${cards(d.size)}.`);
  return d;
}

export async function lockDeck(d, locked) {
  try { await change('deck/lock', { deck: d.id, locked }); } catch (e) { toast(e.message, 'bad'); return; }
  did(locked ? `“${d.name}” is locked. Its cards are never offered for another deck.` : `“${d.name}” may be taken apart for new decks.`);
}

/** Taken apart, or not owned: two plain choices. */
export async function releaseDeck(d) {
  const r = await dialog({ title: `“${d.name}” is no paper deck any more?`, body: '<p>What about its cards?</p>', buttons: [{ label: 'Cancel', value: null }, { label: "I don't have them", value: 'gone' }, { label: 'I took it apart, they are free', value: 'free', kind: 'primary' }] });
  if (!r || !r.value) return false;
  try { did((await change('deck/release', { deck: d.id, cards: r.value })).text); return true; } catch (e) { toast(e.message, 'bad'); return false; }
}
