// Proliferate: one deck, everything the app knows of it in one place: commander, colors, bracket, how it plays, how many of its cards you own, value, your games. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
// The same for a deck in the library (menu "About this deck") and in My Collection. Nothing is worked out here: bracket, plan and value come from the
// server's own analysis (GET /api/collection/about: BracketAnalyzer, Optimizer, OptimizerOnline.value), the games from the records the tiles show.
import { esc, icon, pips, dialog, errorNotice } from './ui.js';
import { get } from './api.js';
import { num } from './collection.js';
import { money } from './insights.js';
import { cardImage } from './images.js';
import { ensureExtras, tileRecord, bracketWords, deckInfo, openDeck } from './decktile.js';

const names = l => l.length > 1 ? `${l.slice(0, -1).join(', ')} and ${l[l.length - 1]}` : l[0] || '';
const games = r => !r || !r.games ? 'None finished yet' : [`${r.wins} won`, `${r.losses} lost`, ...(r.draws ? [`${r.draws} drawn`] : [])].join(', ');

/** Where the cards of a deck lie that is no paper deck: [{text, count, cards}]. */
export const placeLines = places => (places || []).map(p => ({ count: p.count, cards: p.cards, text: p.missing ? "You don't have" : p.deck ? `In ${p.name}` : p.binder ? `Free, in ${p.binder}` : 'Free' }));

/** Asks the server about a deck: {deck: id} | {file} | {precon}. Waits while the card list is still loading. */
export async function askDeckInfo(what) {
  const q = '/api/collection/about?' + new URLSearchParams(what);
  for (let i = 0; ; i++) {
    const r = await get(q);
    if (r.ok) return r;
    if (i > 60 || !/still loading/i.test(r.error || '')) throw new Error(r.error);
    await new Promise(res => setTimeout(res, 1000));
  }
}

/** The details as HTML; r = the server's answer, d = deckInfo() of its file (or nothing). fill() puts the picture in. */
export function deckInfoHtml(r, d = {}, title = '') {
  const colors = r.colors ?? d.colors, cmd = r.commanders && r.commanders.length ? r.commanders : d.commanders || (d.commander ? [d.commander] : []);
  const key = r.file ? 'file:' + r.file : r.precon ? 'precon:' + r.precon : null, p = r.plays;
  const lack = r.of - r.have, row = (k, v) => `<div><dt>${k}</dt><dd>${v}</dd></div>`;
  return `<div class="dinfo"><div class="dinfo-top">${cmd.length ? '<div class="dinfo-pic"></div>' : ''}<div><h2>${esc(title || (r.file ? d.name : '') || r.name)}</h2>
        <p class="dim">${esc(cmd.join(' + ') || (d.sixty ? '60-card deck' : 'No commander set'))}</p>${colors != null ? `<p class="dinfo-pips">${pips(colors)}</p>` : ''}</div></div>
      <dl class="dinfo-facts">${d.sixty && !cmd.length ? '' : row('Bracket', r.bracket ? esc(bracketWords(r.bracket)) : 'Not known yet')}
        ${r.any === false ? '' : row('Your cards', lack > 0 ? `${num(r.have)} of ${num(r.of)}, ${num(lack)} missing` : `All ${num(r.of)}`)}
        ${r.value ? row('Value', money(r.value)) : ''}${row('Your games', games(tileRecord(key)))}</dl>
      ${p ? `<div class="dinfo-plays"><h3>How it plays</h3><p><b>${esc(p.plan)}.</b> ${esc(p.about)}</p>${p.strong.length ? `<p><span class="dinfo-tag good">Strong on</span> ${esc(names(p.strong))}</p>` : ''}${p.low.length ? `<p><span class="dinfo-tag">Low on</span> ${esc(names(p.low))}</p>` : ''}</div>` : ''}</div>`;
}
export function fillDeckInfo(root, r, d = {}) {
  const box = root.querySelector('.dinfo-pic'), cmd = r.commanders && r.commanders.length ? r.commanders : d.commanders || (d.commander ? [d.commander] : []);
  if (!box) return;
  const img = cardImage({ name: cmd[0], ...((d.pics || {})[cmd[0]] || {}) }, { noPreview: true });
  img.style.setProperty('--w', '100%');
  box.append(img);
}
/** Its cards by place, for a deck that isn't one of the paper decks. */
export const placesHtml = r => { const l = placeLines(r.places); return l.length && r.any !== false ? `<h3>Where its cards are</h3><div class="dinfo-where">${l.map(p => `<details><summary><b>${num(p.count)}</b><span>${esc(p.text)}</span></summary><p class="small dim">${p.cards.map(esc).join(', ')}</p></details>`).join('')}</div>` : ''; };

/** Menu "About this deck". d = a tile's deck. */
export async function aboutDeck(d) {
  const what = d.own ? { deck: d.own } : d.file ? { file: d.file } : { precon: d.precon };
  let paper = null;
  const open = await dialog({
    title: 'About this deck', body: '<div class="dinfo-wait dim"><span class="spinner"></span> Looking at its cards…</div>',
    buttons: [{ label: 'Close', value: false }, { label: 'Open in Deck Lab', value: true, kind: 'primary' }],
    onOpen: async el => {
      el.classList.add('dinfo-dlg');
      const box = el.querySelector('.m-content');
      try {
        const [r] = await Promise.all([askDeckInfo(what), ensureExtras()]), i = d.file ? deckInfo(d.file) : d;
        box.innerHTML = deckInfoHtml(r, i, d.name) + placesHtml(r) + (r.deck ? `<p class="small dim dinfo-own">${icon('collection', 'sm')} You own this deck on paper. <a href="#/collection?deck=${r.deck}">See it in My Collection</a></p>` : '');
        paper = box.querySelector('.dinfo-own a');
        if (paper) paper.onclick = () => el.close();
        fillDeckInfo(box, r, i);
      } catch (e) { box.innerHTML = errorNotice(e); }
    },
  });
  if (open && open.value) openDeck(d);
}
