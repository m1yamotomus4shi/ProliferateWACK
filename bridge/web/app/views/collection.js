// Proliferate: My Collection. The cards you own on paper: import, search, where each one is, the decks you own. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { get, post, decks as myDecks } from '../common/api.js';
import { esc, h, icon, pips, toast, dialog, confirmDialog, promptDialog, debounce, deckTitle, isDeckFile, errorNotice } from '../common/ui.js';
import { cardImage } from '../common/images.js';
import { num, cards, newImport, takeQuestions, importBody, chosen, deckQuestion, windowOf, whereText, versionText } from '../common/collection.js';
import { SORTS, GROUPS, newView, readView, saveView, askFor, chips, drop, hiddenFilters, rowsOf, startsClosed, dollars, scope, parts } from '../common/cardfind.js';
import { drawFilters, pickGroup } from '../common/cardfilters.js';
import { deckTile, ensureExtras, openDeck } from '../common/decktile.js';
import { askDeckInfo, deckInfoHtml, fillDeckInfo, placesHtml } from '../common/deckinfo.js';
import { deckMeta, fillDeckMeta } from '../common/decksave.js';
import { change, changed, did, undoLast, ownDeck, lockDeck, releaseDeck } from '../common/owned.js';

const VIEW_KEY = 'stackwise.collectionView';
const ROW = 46, PAGE = 200, MAX = 11.5e6;   // a request holds 16 MB, a file grows by a third on its way
const touch = () => document.documentElement.classList.contains('touch');
const phone = () => document.documentElement.classList.contains('phone');

/** GET that waits while the card list is still loading (the first seconds after a start). */
async function read(path, wait) {
  for (let i = 0; ; i++) {
    const r = await get('/api/collection' + path);
    if (r.ok || !/still loading/i.test(r.error || '')) { if (!r.ok) throw new Error(r.error); return r; }
    if (i > 120) throw new Error(r.error);
    if (wait) wait(i);
    await new Promise(res => setTimeout(res, 1000));
  }
}

export async function render(view, params = {}) {
  let alive = true, sum = null, screen = '';
  view.classList.add('col');
  const here = () => alive && view.isConnected;
  view.innerHTML = '<div class="col-wait dim"><span class="spinner"></span> <span>Opening your collection…</span></div>';

  async function load() {
    try { sum = await read('', i => { const t = view.querySelector('.col-wait span:last-child'); if (t && here()) t.textContent = `Loading the card list… ${i + 1}s`; }); } catch (e) {
      if (!here()) return;
      view.innerHTML = errorNotice(e, '<div style="margin-top:8px"><button type="button" class="btn sm">Try again</button></div>');
      view.querySelector('button').onclick = load;
      return;
    }
    if (here()) show();
  }
  const isEmpty = () => !sum.owned && !sum.ownedDecks && !sum.notRecognised;
  function show() { if (isEmpty()) empty(); else main(); }

  // ---------------------------------------------------------------- files, dropped or chosen
  async function take(list) {
    const files = [...list || []];
    if (!files.length) return;
    if (files.reduce((n, f) => n + f.size, 0) > MAX) { toast('That is more than Nenuco reads at once. Add the files one after the other.', 'bad', 8000); return; }
    try {
      const read1 = f => new Promise((ok, no) => { const r = new FileReader(); r.onload = () => ok({ name: f.name, base64: String(r.result).replace(/^[^,]*,/, '') }); r.onerror = () => no(new Error(`${f.name} could not be read.`)); r.readAsDataURL(f); });
      const all = await Promise.all(files.map(read1));
      if (here()) startImport(newImport(all));
    } catch (e) { toast(e.message, 'bad'); }
  }
  const picker = `<input type="file" multiple hidden ${touch() ? '' : 'accept=".csv,.tsv,.txt,.dck,.dec,.dek,text/csv,text/plain"'}>`;
  function wirePicker(root) {
    const f = root.querySelector('input[type=file]');
    root.querySelectorAll('[data-file]').forEach(b => { b.onclick = () => f.click(); });
    f.onchange = () => { take(f.files); f.value = ''; };
  }
  let depth = 0;
  const hasFiles = e => [...(e.dataTransfer && e.dataTransfer.types) || []].includes('Files');
  const drag = {
    dragenter: e => { if (hasFiles(e)) { e.preventDefault(); depth++; view.classList.add('drop'); } },
    dragover: e => { if (hasFiles(e)) e.preventDefault(); },
    dragleave: e => { if (hasFiles(e) && --depth <= 0) { depth = 0; view.classList.remove('drop'); } },
    drop: e => { if (!hasFiles(e)) return; e.preventDefault(); depth = 0; view.classList.remove('drop'); take(e.dataTransfer.files); },
  };
  for (const [k, f] of Object.entries(drag)) window.addEventListener(k, f);

  const HOW = `<details class="col-how"><summary>How do I get my list out of my app?</summary><ul>
      <li><b>ManaBox</b> Collection, ⋮, Export. Your decks come along.</li>
      <li><b>Archidekt</b> Collection, Export. Tick Edition Code, Foil and Scryfall ID.</li>
      <li><b>Moxfield</b> Collection, More, Export CSV.</li>
      <li><b>Any other app</b> Look for “Export” or “CSV”. A plain list, one card per line, works too.</li>
      <li><b>Exact versions</b> A line like <code>1 Sol Ring (LEA) 269</code> says which printing you own.</li></ul></details>`;

  function pasteBox(host, onText) {
    host.innerHTML = `<textarea rows="7" spellcheck="false" aria-label="Your list" placeholder="3 Sol Ring\n1 Command Tower (CMR) 350"></textarea>
      <div class="row"><span class="spacer"></span><button type="button" class="btn primary" disabled>Check the list</button></div>`;
    const t = host.querySelector('textarea'), b = host.querySelector('button');
    t.oninput = () => { b.disabled = !t.value.trim(); };
    b.onclick = () => onText(t.value);
    t.focus();
  }

  // ---------------------------------------------------------------- nothing there yet: one clear first step
  function empty() {
    screen = 'empty';
    view.innerHTML = `<div class="page-head"><div><div class="eyebrow">My Collection</div><h1>Every card you own, and where it is</h1></div>${sum.undoLast && sum.undoLast.ok ? `<div class="actions"><button type="button" class="btn ghost" data-undo title="${esc('Take back: ' + String(sum.undoLast.what || 'the last change').replace(/^(Took|Put) back: /, ''))}">${icon('undo', 'sm')} Undo</button></div>` : ''}</div>
      <section class="panel col-first">
        <div class="col-first-in">
          <span class="mode-ico">${icon('collection')}</span>
          <h2>Bring your cards in</h2>
          <p>${touch() ? 'Take the file from your collection app.' : 'Drop the file from your collection app here.'} Archidekt, Moxfield, ManaBox, Dragon Shield, Deckbox, TCGplayer, Delver Lens and plain lists all work.</p>
          <button type="button" class="btn primary lg" data-file>${icon('import', 'sm')} Choose a file</button>
          <div class="col-or"><button type="button" class="btn ghost sm" data-paste>Paste a list</button><button type="button" class="btn ghost sm" data-type>Type in cards</button><button type="button" class="btn ghost sm" data-own>I only have a deck</button></div>
          <div class="col-paste"></div>
          ${HOW}
          <p class="small dim col-free">Free. No account, no limit. Your cards stay on this ${phone() ? 'phone' : 'computer'}.</p>
        </div>${picker}
      </section>`;
    wirePicker(view);
    const undo = view.querySelector('[data-undo]');
    if (undo) undo.onclick = undoNow;
    view.querySelector('[data-paste]').onclick = e => { e.target.parentNode.hidden = true; pasteBox(view.querySelector('.col-paste'), t => startImport(newImport([], t))); };
    view.querySelector('[data-type]').onclick = () => { main(); open('add'); };
    view.querySelector('[data-own]').onclick = () => pickDecks();
  }

  // ---------------------------------------------------------------- import: one screen, nothing saved before the gold button
  let imp = null, turn = 0;
  function startImport(i) {
    imp = i;
    screen = 'import';
    view.innerHTML = `<div class="page-head"><div class="head-back"><button type="button" class="btn sm ghost back-btn" data-cancel data-back-here><span aria-hidden="true">←</span> Back</button><div><div class="eyebrow">My Collection</div><h1>Check your list</h1></div></div></div>
      <div class="col-imp"><div class="col-wait dim"><span class="spinner"></span> <span>Reading your list…</span></div></div>`;
    view.querySelector('[data-cancel]').onclick = () => { turn++; load(); };
    preview();
  }
  async function preview() {
    const my = ++turn, box = view.querySelector('.col-imp');
    box.classList.add('busy');
    let r;
    try {
      for (let i = 0; i < 6; i++) {
        r = await post('/api/collection/preview', importBody(imp));
        if (my !== turn || !here()) return;
        if (r.error && !r.why) throw new Error(r.error);
        if (!takeQuestions(imp, r)) break;
      }
    } catch (e) {
      if (my !== turn || !here()) return;
      box.classList.remove('busy');
      box.innerHTML = errorNotice(e);
      return;
    }
    box.classList.remove('busy');
    drawPreview(box, r);
  }
  const names = r => r.files && r.files.length === 1 && r.files[0].name ? r.files[0].name : r.files && r.files.length > 1 ? `${r.files.length} files` : 'your list';
  const lines = (list, total) => `<ul class="col-lines">${list.slice(0, 200).map(p => `<li><span>${esc(p.name || p.text)}</span><small>${p.line ? `Line ${p.line}. ` : ''}${esc(p.reason || '')}</small></li>`).join('')}</ul>${total > 200 ? `<p class="small dim">The first 200 are shown. All of them are kept in My Collection.</p>` : ''}`;
  function drawPreview(box, r) {
    if (r.why === 'empty') { box.innerHTML = `<section class="panel col-none"><h2>No cards found</h2><p>${esc(r.error)}</p>${HOW}<button type="button" class="btn" data-file>Choose another file</button>${picker}</section>`; wirePicker(box); return; }
    const qs = [...imp.asked.values()], skip = r.why === 'sameFile', bad = (r.problems || []).filter(p => p.kind !== 'token'), tok = (r.problems || []).filter(p => p.kind === 'token');
    const mine = (r.decks || []).filter(d => r.ok && d.size);
    const left = Object.entries(r.leftOutLists || {});
    const canReplace = r.ok && sum && sum.imports && sum.imports.length > 0 && r.bulk > 0 && !imp.asked.has('file');
    const fact = (n, label, kind = '') => `<div class="col-fact ${kind}"><b>${num(n)}</b><span>${label}</span></div>`;
    box.innerHTML = `${r.ok ? `<section class="panel col-sum"><div class="col-facts">
          ${fact(r.imported, 'found', 'good')}${r.inDeckLists ? fact(r.inDeckLists, 'of them in decks') : ''}${r.notRecognised ? fact(r.notRecognised, 'not recognized', 'warn') : fact(0, 'not recognized')}${r.leftOut ? fact(r.leftOut, 'left out') : ''}${r.tokens ? fact(r.tokens, r.tokens === 1 ? 'token (not kept)' : 'tokens (not kept)') : ''}<span class="spacer"></span>${fact(r.owned, r.before ? `yours after this (${num(r.before)} now)` : 'yours after this')}
        </div><p class="dim">From ${esc(names(r))}${r.app ? `, ${esc(r.app)}` : ''}.</p></section>` : ''}
      ${canReplace ? `<div class="seg col-mode" role="group" aria-label="What to do with this list"><button type="button" data-mode="add" aria-pressed="${imp.mode === 'add'}">Add to my cards</button><button type="button" data-mode="replace" aria-pressed="${imp.mode === 'replace'}">Replace my old list</button></div>` : ''}
      <div class="col-two ${qs.length ? '' : 'one'}">${qs.length ? '<div class="col-qs"></div>' : ''}<div class="panel col-side"></div></div>
      <div class="col-go"><span class="dim small">${skip || !r.ok ? 'Nothing has been changed.' : 'You can undo this at any time.'}</span><button type="button" class="btn" data-no>Cancel</button><button type="button" class="btn primary" data-go>${skip ? 'Done' : imp.mode === 'replace' || importBody(imp).mode === 'replace' ? 'Replace my list' : 'Add to my collection'}</button></div>`;
    const qbox = box.querySelector('.col-qs');
    for (const q of qs) qbox.append(questionCard(q, chosen(imp, q), v => { imp.chosen[q.id] = v; if (q.id === 'file') { imp.mode = 'add'; for (const k of [...imp.asked.keys()]) if (k !== 'file') imp.asked.delete(k); } preview(); }));
    box.querySelectorAll('[data-mode]').forEach(b => { b.onclick = () => { if (imp.mode === b.dataset.mode) return; imp.mode = b.dataset.mode; imp.asked.delete('added'); preview(); }; });
    const side = box.querySelector('.col-side'), part = (title, body, open) => side.append(h(`<details class="col-part" ${open ? 'open' : ''}><summary>${title}</summary>${body}</details>`));
    if (r.ok) {
      if (bad.length) part(`${num(r.notRecognised)} not recognized`, `<p class="dim small">Everything else comes in. You can put these right later, they are kept.</p>${lines(bad, bad.length)}`, true);
      const notes = (r.notes || []).filter(n => !(imp.asked.has('added') && /added by hand/.test(n)));   // the question says it
      if (notes.length) part('Good to know', `<ul class="col-notes">${notes.map(n => `<li>${esc(n)}</li>`).join('')}</ul>`, true);
      const inFile = mine.filter(d => !(sum.decks || []).some(x => x.id === d.id));
      if (inFile.length) part(inFile.length === 1 ? '1 owned deck' : `${inFile.length} owned decks`, `<ul class="col-lines">${inFile.map(d => `<li><span>${esc(d.name)}</span><small>${cards(d.size)}. ${esc(d.how === 'in' ? 'In your list already, counts once.' : d.how === 'ask' ? 'Still open.' : 'Brings its own cards.')}</small></li>`).join('')}</ul>`, !bad.length);
      if (left.length) part(`${num(r.leftOut)} left out`, `<ul class="col-lines">${left.map(([n, c]) => `<li><span>${esc(n)}</span><small>${cards(c)}, not counted</small></li>`).join('')}</ul>`);
      if (tok.length) part('Tokens (not kept)', lines(tok, tok.length));
    }
    if (!side.children.length) side.remove();
    box.querySelector('[data-no]').onclick = () => view.querySelector('[data-cancel]').click();
    const go = box.querySelector('[data-go]');
    go.onclick = async () => {
      if (skip) { load(); return; }
      go.disabled = true;
      go.innerHTML = '<span class="spinner"></span> Saving…';
      try {
        const x = await change('import', importBody(imp));
        if (!here()) return;
        did(`Your list is in. You own ${cards(x.owned)}.`);
        await load();
      } catch (e) { toast(e.message, 'bad', 9000); if (here()) preview(); }
    };
  }
  /** A question: the likely answer first and chosen, the other beside it. */
  function questionCard(q, value, on) {
    const el = h(`<section class="panel col-q" role="group"><h3></h3><p class="dim"></p><div class="col-opts">${q.options.map((o, i) => `<button type="button" class="col-opt" data-i="${i}" ${value === undefined ? '' : `aria-pressed="${o.value === value}"`}><span class="col-dot" aria-hidden="true"></span><span>${esc(o.label)}</span></button>`).join('')}</div></section>`);
    el.querySelector('h3').textContent = q.title;
    el.setAttribute('aria-label', q.title);
    el.querySelector('p').textContent = q.sub;
    el.querySelectorAll('.col-opt').forEach(b => { b.onclick = () => { const v = q.options[+b.dataset.i].value; if (v !== value) on(v); }; });
    return el;
  }

  // ---------------------------------------------------------------- the collection
  let list = null, sel = null, tab = 'cards', facets = null, prices = true, chosenCards = null;   // chosenCards: Map name -> which copies, while cards are being chosen
  const v = readView(localStorage.getItem(VIEW_KEY));   // search, filters, order, groups; the next visit starts with them, without the search
  let filtersOpen = !phone() && localStorage.getItem(VIEW_KEY + 'Filters') === '1';
  const keepView = () => localStorage.setItem(VIEW_KEY, saveView(v));
  function main() {
    screen = 'main';
    chosenCards = null;
    const o = l => l.map(([k, t]) => `<option value="${k}">${t}</option>`).join('');
    const tools = `<label class="col-sel"><span class="m-only">Show</span><select data-place aria-label="Which cards"></select></label>
            <div class="col-sel col-sorts"><label><span>Sort</span><select data-sort aria-label="Sort">${o(SORTS)}</select></label><button type="button" class="btn icon ghost" data-dir></button></div>
            <label class="col-sel"><span>Groups</span><select data-group aria-label="Group the list">${o(GROUPS)}</select></label>`;
    view.innerHTML = `<div class="page-head col-head"><div><div class="eyebrow">My Collection</div><div class="col-h"><h1></h1>
          <div class="seg col-tabs" role="group" aria-label="Show"><button type="button" data-tab="cards">Cards</button><button type="button" data-tab="decks">Decks <span class="col-n"></span></button></div></div><p></p></div>
        <div class="actions"><button type="button" class="btn ghost" data-undo hidden aria-label="Undo">${icon('undo', 'sm')}${phone() ? '' : ' Undo'}</button>${phone() ? '' : `<a class="btn" href="#/builder?door=mine" title="See which decks your cards can make">${icon('bolt', 'sm')} Build a deck</a>`}<button type="button" class="btn" data-add>${icon('plus', 'sm')} Add${phone() ? '' : ' a card'}</button><button type="button" class="btn primary" data-import>${icon('import', 'sm')} Import</button>
          <div class="col-more"><button type="button" class="btn icon" data-more aria-haspopup="menu" aria-expanded="false" aria-label="More">•••</button></div></div></div>
      <div class="col-top"></div>
      <div class="col-grid" data-tab="${tab}">
        <aside class="panel col-filters" aria-label="Filters" hidden></aside>
        <section class="panel col-list"><div class="col-bar"><div class="search">${icon('search', 'sm')}<input type="search" placeholder="Name, type or rules text${touch() ? '' : '  ( / )'}" aria-label="Search your cards"></div>
            <button type="button" class="btn col-lead" data-lead title="Only cards that can lead a Commander deck, partners and Backgrounds too">${icon('crown', 'sm')} Commanders</button>
            <button type="button" class="btn" data-filters aria-expanded="false">More filters</button>${phone() ? '' : tools}</div>
          <div class="col-line"><span class="col-count small dim" aria-live="polite"></span><div class="col-chips"></div><span class="spacer"></span><span class="col-grouptools"></span><button type="button" class="btn sm ghost" data-choose>Choose cards</button></div>
          <div class="col-scroll" tabindex="0" role="listbox" aria-label="Your cards"><div class="col-tall"></div></div>
          <div class="col-chosen" hidden></div></section>
        <section class="panel col-decks"></section>
        <section class="panel col-detail" hidden></section>
      </div>${picker}`;
    const phoneTools = phone() ? h(`<div class="col-tools">${tools}</div>`) : null;
    wirePicker(view);
    const $ = s => view.querySelector(s) || phoneTools && phoneTools.querySelector(s);
    view.querySelector('.col-detail').onkeydown = e => { if (e.key === 'Escape') { e.preventDefault(); close(); view.querySelector('.col-scroll').focus(); } };
    $('[data-add]').onclick = () => open('add');
    $('[data-import]').onclick = importDialog;
    $('[data-undo]').onclick = undoNow;
    $('[data-more]').onclick = e => moreMenu(e.currentTarget);
    view.querySelectorAll('.col-tabs button').forEach(b => { b.onclick = () => show2(b.dataset.tab); });
    sel = null;
    tools2 = { place: $('[data-place]'), sort: $('[data-sort]'), group: $('[data-group]'), dir: $('[data-dir]'), own: phoneTools };
    tools2.place.onchange = () => { v.place = tools2.place.value; look(); };
    tools2.sort.onchange = () => { v.sort = tools2.sort.value; v.dir = ''; look(); };
    tools2.group.onchange = () => { v.group = tools2.group.value; look(); };
    tools2.dir.onclick = () => { v.dir = v.dir ? '' : 'back'; look(); };
    $('[data-lead]').onclick = () => { if (v.f.lead) delete v.f.lead; else v.f.lead = true; look(); };
    $('[data-filters]').onclick = () => openFilters(!filtersOpen);
    $('[data-choose]').onclick = () => choosing(!chosenCards);
    if (!phone() && tab === 'cards') { $('.col-grid').classList.add('open'); $('.col-detail').hidden = false; }   // the first card opens in a moment: its place is there from the start, so the list never jumps narrower (no card: the list closes it)
    list = cardList();
    head();
    paintBar();
    show2(tab);
    openFilters(filtersOpen);
    refreshDecks();
  }
  let tools2 = null;
  /** Cards or decks. */
  function show2(t) {
    if (sel && (t === 'decks') !== /^(deck|list)$/.test(sel.kind) && !/^(add|fix)$/.test(sel.kind)) close();
    tab = t;
    view.querySelector('.col-grid').dataset.tab = tab;
    view.querySelectorAll('.col-tabs button').forEach(b => b.setAttribute('aria-pressed', b.dataset.tab === tab));
    if (tab === 'decks') firstDeck();
    else if (list) list.draw();
  }
  /** Another question: the list from its top. */
  function look() {
    keepView();
    if (sel && sel.auto) sel = null;   // the first card was open by itself: the first of the new list takes its place
    list.reload(true);
    paintBar();
  }
  const placeName = p => p.startsWith('binder:') ? p.slice(7) || 'In no group' : p.startsWith('deck:') ? ((sum.decks || []).find(d => 'deck:' + d.id === p) || {}).name : { free: 'Free cards', decks: 'In a deck', open: 'In decks I may take apart', notsure: 'Version not sure' }[p];
  const setNames = new Map();
  function paintBar() {
    const $ = s => view.querySelector(s), n = hiddenFilters(v);
    tools2.sort.value = v.sort;
    tools2.group.value = v.group;
    tools2.dir.innerHTML = `<span aria-hidden="true">${v.dir ? '↑' : '↓'}</span>`;
    tools2.dir.title = tools2.dir.ariaLabel = v.dir ? 'Turned round. Click for the usual order' : 'Turn the order round';
    $('[data-lead]').setAttribute('aria-pressed', !!v.f.lead);
    const b = $('[data-filters]');
    b.innerHTML = `${phone() ? 'Sort and filter' : 'More filters'}${n ? ` <b class="col-n">${n}</b>` : ''}`;
    b.setAttribute('aria-expanded', filtersOpen);
    const box = $('.col-chips'), l = chips(v, c => setNames.get(c) || c, placeName);
    box.replaceChildren(...l.map(c => { const x = h(`<button type="button" class="chip col-chip" aria-label="Take off: ${esc(c.text)}"><span>${esc(c.text)}</span>${icon('close', 'sm')}</button>`); x.onclick = () => { drop(v, c.key); tools2.place.value = v.place; look(); }; return x; }));
    if (l.length > 1) { const x = h('<button type="button" class="btn sm ghost">Clear all</button>'); x.onclick = () => { v.f = {}; v.place = ''; tools2.place.value = ''; look(); }; box.append(x); }
    const g = $('.col-grouptools');
    g.replaceChildren();
    if (v.place.startsWith('binder:') && v.place.length > 7) {
      const name = v.place.slice(7), ren = h('<button type="button" class="btn sm ghost">Rename the group</button>'), del = h('<button type="button" class="btn sm ghost">Dissolve it</button>');
      ren.onclick = async () => { const to = await promptDialog('Rename the group', 'Its name', name, 'Rename'); if (to && to.trim() && to.trim() !== name) try { const r = await change('group/rename', { from: name, to }); v.place = 'binder:' + to.trim().replace(/\s+/g, ' '); keepView(); did(r.text); } catch (e) { toast(e.message, 'bad'); } };
      del.onclick = async () => { if (await confirmDialog(`Dissolve “${name}”?`, 'The group goes away. Its cards stay yours and are in no group then.', 'Dissolve')) try { const r = await change('group/rename', { from: name, to: '' }); v.place = ''; keepView(); did(r.text); } catch (e) { toast(e.message, 'bad'); } };
      g.append(ren, del);
    }
    paintFilters();
  }
  function openFilters(on) {
    filtersOpen = on;
    if (!phone()) localStorage.setItem(VIEW_KEY + 'Filters', on ? '1' : '');
    view.querySelector('.col-grid').classList.toggle('filters', on);
    view.querySelector('.col-filters').hidden = !on;
    view.querySelector('[data-filters]').setAttribute('aria-expanded', on);
    if (on && !facets) list.reload(); else paintFilters();
  }
  function paintFilters() {
    const box = view.querySelector('.col-filters');
    if (!filtersOpen || !facets) return;
    drawFilters(box, { view: v, facets, prices, total: Math.max(0, list.names), onChange: look, onClose: () => { openFilters(false); view.querySelector('[data-filters]').focus(); } });
    if (tools2.own) box.querySelector('.cf-own').append(tools2.own);
    if (phone()) box.querySelector('.cf-head [data-close]').dataset.backHere = '';
  }

  // ---------------------------------------------------------------- choosing cards: put many in a group at once
  function choosing(on) {
    chosenCards = on ? new Map() : null;
    view.querySelector('.col-list').classList.toggle('choosing', on);
    const b = view.querySelector('[data-choose]');
    b.textContent = on ? 'Stop choosing' : 'Choose cards';
    b.setAttribute('aria-pressed', on);
    if (on && phone()) close();
    paintChosen();
    list.draw(true);
  }
  function paintChosen() {
    const box = view.querySelector('.col-chosen');
    box.hidden = !chosenCards;
    if (!chosenCards) return;
    const n = chosenCards.size, inGroup = v.place.startsWith('binder:') && v.place.length > 7;
    box.innerHTML = `<b>${n ? `${num(n)} chosen` : 'Click the cards you want'}</b><button type="button" class="btn sm ghost" data-all>Choose all ${num(Math.max(0, list.names))}</button>${n ? '<button type="button" class="btn sm ghost" data-none>Choose none</button>' : ''}<span class="spacer"></span>${inGroup ? `<button type="button" class="btn sm" data-out ${n ? '' : 'disabled'}>Take out of the group</button>` : ''}<button type="button" class="btn sm primary" data-put ${n ? '' : 'disabled'}>Put in a group…</button>`;
    const on = (s, f) => { const b = box.querySelector(s); if (b) b.onclick = f; };
    on('[data-all]', async () => {
      try { const r = await read(askFor(v, 0, 1, { only: 'names' })), s = scope(v); if (!chosenCards) return; for (const c of r.all) chosenCards.set(c, s); } catch (e) { toast(e.message, 'bad'); }
      paintChosen(); list.draw(true);
    });
    on('[data-none]', () => { chosenCards.clear(); paintChosen(); list.draw(true); });
    on('[data-put]', () => putInGroup(chosenCards));
    on('[data-out]', () => move(chosenCards, { to: '', each: '' }));
  }
  async function putInGroup(what) {
    const r = await pickGroup(what.size, sum.binders.filter(b => b.name), [...what.values()].some(s => s !== scope(newView())) ? 'All free copies shown here' : '');
    if (r) move(what, r);
  }
  async function move(what, r) {
    try {
      const x = await change('group', { ...r, parts: parts(what) });
      if (what === chosenCards) { chosenCards.clear(); paintChosen(); }
      did(x.text);
    } catch (e) { toast(e.message, 'bad', 8000); }
  }
  function head() {
    const $ = s => view.querySelector(s);
    $('.col-head h1').textContent = cards(sum.owned);
    $('.col-head p').textContent = `${num(sum.free)} free${sum.ownedDecks ? `, ${num(sum.inDecks)} in ${sum.ownedDecks === 1 ? 'one deck' : sum.ownedDecks + ' decks'}` : ''}. ${num(sum.names)} different cards.`;
    const u = $('[data-undo]');
    u.hidden = !(sum.undoLast && sum.undoLast.ok);
    const was = sum.undoLast && sum.undoLast.what;
    u.title = !was ? 'Take back the last change' : /^Took back: /.test(was) ? was.replace('Took', 'Put') : 'Take back: ' + was.replace(/^Put back: /, '');
    const place = tools2.place, o = (x, t) => `<option value="${esc(x)}">${esc(t)}</option>`, some = sum.binders.some(b => b.name);
    place.innerHTML = o('', 'All cards') + o('free', 'Free cards') + (sum.ownedDecks ? o('decks', 'In a deck') : '') + (sum.decks || []).filter(d => !d.locked).slice(0, 1).map(() => o('open', 'In decks I may take apart')).join('') + (sum.notSure ? o('notsure', 'Version not sure') : '')
      + (some ? `<optgroup label="My groups">${sum.binders.map(b => o('binder:' + b.name, `${b.name || 'In no group'} (${num(b.cards)})`)).join('')}</optgroup>` : '')
      + ((sum.decks || []).length ? `<optgroup label="Decks">${sum.decks.map(d => o('deck:' + d.id, d.name)).join('')}</optgroup>` : '');
    place.value = v.place;
    if (place.value !== v.place && (!v.place.startsWith('deck:') || sum.decks)) {   // that group or deck is gone (the decks come a moment later)
      v.place = place.value = '';
      keepView();
      if (list && list.names >= 0) { list.reload(true); paintBar(); }
    }
    $('.col-tabs .col-n').textContent = sum.ownedDecks ? num(sum.ownedDecks) : '';
    const top = $('.col-top');
    top.replaceChildren();
    if (sum.notice) top.append(h(`<div class="notice warn">${icon('warn')}<div>${esc(sum.notice)}</div></div>`));
    const ask = (sum.decks || []).filter(d => d.how === 'ask');
    if (ask.length) {
      const q = questionCard(deckQuestion(ask[0]), undefined, async x => { try { did((await change('deck/answer', { deck: ask[0].id, answer: x })).text); } catch (e) { toast(e.message, 'bad'); } });
      if (ask.length > 1) q.querySelector('p').append(` ${ask.length - 1} more after this one.`);
      top.append(q);
    }
    if (sum.notRecognised || sum.tokens) {
      const b = h(`<button type="button" class="chip ${sum.notRecognised ? 'warn' : ''} col-fix">${sum.notRecognised ? `${cards(sum.notRecognised)} not recognized` : 'Tokens (not kept)'}</button>`);
      b.onclick = () => open('fix');
      $('.col-head p').append(' ', b);
    }
  }

  /** The long list: only the rows on the screen exist, the rest is fetched 200 at a time while scrolling. Its groups are headers a row high. */
  function cardList() {
    const box = view.querySelector('.col-scroll'), tall = view.querySelector('.col-tall'), count = view.querySelector('.col-count');
    const q = view.querySelector('.col-bar input');
    // total: cards in the list (one in two groups counts twice), names: different ones; at: the row of the open card; lines: headers and rows
    const me = { total: -1, names: -1, at: -1, pages: new Map(), groups: null, closed: new Set(), lines: rowsOf(null, null, 0), run: 0, draw, reload, row };
    let grouped = '';   // the grouping the closed ones belong to
    q.value = v.q;
    function row(i) { const p = me.pages.get(Math.floor(i / PAGE)); return p && p.rows ? p.rows[i % PAGE] : null; }
    const relay = () => { me.lines = rowsOf(me.groups, me.closed, Math.max(0, me.total)); tall.style.height = me.lines.count * ROW + 'px'; };
    async function fetchPage(p) {
      if (me.pages.has(p)) return;
      const slot = { rows: null }, run = me.run;
      me.pages.set(p, slot);
      try {
        const r = await read(askFor(v, p * PAGE, PAGE, p ? {} : { facets: 1 }), i => { if (run === me.run) count.textContent = `Loading the card list… ${i + 1}s`; });
        if (run !== me.run || !here()) return;
        slot.rows = r.cards || [];
        const first = me.total < 0;
        me.total = r.rows ?? r.names;
        me.names = r.names;
        if (!p) {
          me.groups = r.groups || null;
          if (grouped !== v.group) { grouped = v.group; me.closed = startsClosed(me.groups) || new Set(); }
          facets = r.facets || null;
          prices = r.prices;
          for (const [c, , t] of facets && facets.sets || []) setNames.set(c, t);
          count.textContent = r.names ? `${num(r.names)} different card${r.names === 1 ? '' : 's'}, ${num(r.copies)} cop${r.copies === 1 ? 'y' : 'ies'}${r.value ? `, about ${dollars(r.value)}` : ''}` : '';
          paintBar();
          if (chosenCards) paintChosen();
        }
        relay();
        if (first && !sel && !phone() && tab === 'cards') { if (me.total && me.lines.lineOf(0) >= 0) pick(0, true); else close(); }
        draw();
      } catch (e) { me.pages.delete(p); if (run === me.run && here() && me.total < 0) count.textContent = e.message; }
    }
    function draw(fresh) {
      if (!here()) return;
      if (fresh) tall.replaceChildren();
      if (me.total === 0) {
        const some = chips(v).length;
        tall.innerHTML = `<div class="col-nothing dim">${v.q ? `You have no card with “${esc(v.q)}” in it${some ? ' here' : ''}.` : some ? 'No card fits all of these.' : 'Nothing here.'}<br>${some ? '<button type="button" class="btn sm" data-off>Clear the filters</button>' : v.q ? '<button type="button" class="btn sm" data-new>Add it</button>' : ''}</div>`;
        const b = tall.querySelector('[data-new]'), off = tall.querySelector('[data-off]');
        if (b) b.onclick = () => open('add', v.q);
        if (off) off.onclick = () => { v.f = {}; v.place = ''; tools2.place.value = ''; look(); };
        return;
      }
      const { from, to } = windowOf(box.scrollTop, box.clientHeight || 600, ROW, me.lines.count), lines = [];
      for (let i = from; i < to; i++) lines.push([i, me.lines.at(i)]);
      if (me.total < 0) fetchPage(0);
      for (const p of new Set(lines.filter(l => l[1].row !== undefined).map(l => Math.floor(l[1].row / PAGE)))) fetchPage(p);   // a closed group between two open ones is not fetched
      const had = new Map([...tall.children].filter(c => c.dataset.k).map(c => [c.dataset.k, c])), next = [];
      for (const [i, l] of lines) {
        const c = l.group && l.row === undefined ? null : row(l.row), on = c && chosenCards && chosenCards.has(c.name);
        const k = l.row === undefined ? `${i}|g|${l.group.key}|${l.closed}` : `${i}|${c ? c.name : ''}|${on ? 1 : ''}`;
        let el = had.get(k);
        if (!el) {
          el = document.createElement(l.row === undefined ? 'button' : 'div');
          el.dataset.k = k;
          el.style.transform = `translateY(${i * ROW}px)`;
          if (l.row === undefined) {
            el.type = 'button';
            el.className = 'col-row col-ghead';
            el.tabIndex = -1;
            el.dataset.g = l.group.key;
            el.setAttribute('aria-expanded', !l.closed);
            el.innerHTML = `${icon('chev', 'sm')}<b>${esc(l.group.label)}</b><span>${cards(l.group.copies)}${l.group.copies !== l.group.names ? `<i class="df">, ${num(l.group.names)} different</i>` : ''}</span><span class="val">${dollars(l.group.value)}</span>`;
          } else {
            el.className = 'col-row' + (c ? '' : ' wait');
            el.dataset.i = l.row;
            el.id = 'colrow' + l.row;
            el.setAttribute('role', 'option');
            if (c) {
              el.dataset.name = c.name;
              el.innerHTML = `${chosenCards ? `<span class="tick" aria-hidden="true">${on ? '✓' : ''}</span>` : ''}<b class="n">${num(c.count ?? c.owned)}</b><span class="nm">${esc(c.name)}</span><span class="pp">${c.colors !== undefined ? pips(c.colors) : ''}</span><span class="ty">${esc(c.type || '')}</span><span class="mv" title="Mana value">${c.mv ?? ''}</span><span class="usd">${dollars(c.usd)}</span><span class="wh${c.free ? '' : ' none'}">${esc(whereText(c))}</span>`;
            }
          }
        }
        if (l.row !== undefined) {
          const is = chosenCards ? !!on : l.row === me.at;
          el.classList.toggle('sel', is);
          el.setAttribute('aria-selected', is);
        }
        next.push(el);
      }
      const keep = new Set(next);
      for (const c of [...tall.children]) if (!keep.has(c)) c.remove();
      for (const el of next) if (!el.isConnected) tall.append(el);
    }
    function reload(top = false) {
      me.run++;
      me.pages.clear();
      if (top) { box.scrollTop = 0; me.at = -1; me.total = -1; me.groups = null; me.lines = rowsOf(null, null, 0); }
      tall.replaceChildren();
      fetchPage(0);
      draw();
    }
    function fold(key) {
      if (me.closed.has(key)) me.closed.delete(key); else me.closed.add(key);
      relay();
      draw(true);
    }
    let lastTick = -1;
    async function tick(i, shift) {
      const c = row(i);
      if (!c) return;
      const on = !chosenCards.has(c.name), s = scope(v);
      for (let k = shift && lastTick >= 0 ? Math.min(i, lastTick) : i; k <= (shift && lastTick >= 0 ? Math.max(i, lastTick) : i); k++) { const x = row(k); if (x) { if (on) chosenCards.set(x.name, s); else chosenCards.delete(x.name); } }
      lastTick = i;
      paintChosen();
      draw();
    }
    function pick(i, quiet) {
      const c = row(i);
      if (!c) return;
      me.at = i;
      box.setAttribute('aria-activedescendant', 'colrow' + i);
      draw();
      open('card', c.name, quiet);
    }
    let raf = 0;
    box.addEventListener('scroll', () => { if (!raf) raf = requestAnimationFrame(() => { raf = 0; draw(); }); }, { passive: true });
    box.addEventListener('click', e => { const g = e.target.closest('.col-ghead'), r = e.target.closest('.col-row'); if (g) { fold(g.dataset.g); box.focus({ preventScroll: true }); } else if (r && r.dataset.i) { if (chosenCards) tick(+r.dataset.i, e.shiftKey); else pick(+r.dataset.i); } });
    // the keyboard goes over headers and cards alike; on a header Enter, Right and Left open and close it
    let line = -1;
    box.addEventListener('keydown', e => {
      if (e.target !== box) return;
      const by = { ArrowDown: 1, ArrowUp: -1, PageDown: 10, PageUp: -10, Home: -1e9, End: 1e9 }[e.key];
      if (me.total < 1) return;
      if (me.at >= 0 && me.lines.lineOf(me.at) >= 0 && (line < 0 || me.lines.at(line).row !== undefined)) line = me.lines.lineOf(me.at);
      const now = line >= 0 && line < me.lines.count ? me.lines.at(line) : null;
      if (now && now.row === undefined && (e.key === 'Enter' || e.key === ' ' || e.key === (now.closed ? 'ArrowRight' : 'ArrowLeft'))) { e.preventDefault(); fold(now.group.key); mark(); return; }
      if (now && now.row !== undefined && chosenCards && (e.key === ' ' || e.key === 'Enter')) { e.preventDefault(); tick(now.row, e.shiftKey); return; }
      if (!by) return;
      e.preventDefault();
      line = Math.max(0, Math.min(me.lines.count - 1, line + by));
      const top = line * ROW, l = me.lines.at(line);
      if (top < box.scrollTop) box.scrollTop = top; else if (top + ROW > box.scrollTop + box.clientHeight) box.scrollTop = top + ROW - box.clientHeight;
      me.at = l.row ?? -1;
      draw();
      mark();
      if (l.row !== undefined && !chosenCards) later(l.row);
    });
    const mark = () => { for (const c of tall.querySelectorAll('.col-row')) c.classList.toggle('cur', c.style.transform === `translateY(${line * ROW}px)`); };
    const later = debounce(i => { if (me.at === i) pick(i); }, 140);
    q.oninput = debounce(() => { v.q = q.value.trim(); if (sel && sel.auto) sel = null; reload(true); }, 160);
    me.watch = new ResizeObserver(() => draw());
    me.watch.observe(box);
    draw();
    return me;
  }

  // ---------------------------------------------------------------- the panel beside the list: a card, a deck, adding, lines to put right
  function open(kind, what, quiet) {
    const p = view.querySelector('.col-detail');
    if (!p) return;
    sel = { kind, what, auto: kind === 'card' && !!quiet };
    view.querySelector('.col-grid').classList.add('open');
    p.hidden = false;
    p.dataset.kind = kind;
    if (!quiet && filtersOpen && !phone() && getComputedStyle(p).display === 'none') openFilters(false);
    ({ card: cardPanel, deck: deckPanel, list: listPanel, add: addPanel, fix: fixPanel })[kind](p, what, quiet);
  }
  function close() {
    const p = view.querySelector('.col-detail');
    sel = null;
    p.hidden = true;
    p.innerHTML = '';
    view.querySelector('.col-grid').classList.remove('open');
    if (list) { list.at = -1; list.draw(); }
    markDeck();
  }
  const closeBtn = '<button type="button" class="btn icon sm ghost col-x" aria-label="Close">✕</button>';
  const still = (kind, what) => here() && sel && sel.kind === kind && sel.what === what;

  async function cardPanel(p, name) {
    let c;
    try { c = await read('/card?name=' + encodeURIComponent(name)); } catch (e) { if (still('card', name)) p.innerHTML = closeBtn + errorNotice(e); wireClose(p); return; }
    if (!still('card', name)) return;
    const best = c.places.find(x => x.set && x.number && x.deck === undefined) || c.places.find(x => x.set && x.number) || {};
    const dup = c.places.length > 6;
    p.innerHTML = `${closeBtn}<div class="col-card"><div class="col-pic"></div><div class="col-facts2"><h2></h2><p class="col-say"></p>
        <div class="row"><button type="button" class="btn sm" data-plus>${icon('plus', 'sm')} One more</button><button type="button" class="btn sm" data-minus ${c.free ? '' : 'disabled title="Its copies are all in decks"'}>One less</button>${c.free ? '<button type="button" class="btn sm" data-into>Put in a group</button>' : ''}</div>
        <ul class="col-places ${dup ? 'many' : ''}">${c.places.map(x => `<li><b>${x.count}</b><span>${x.deck ? `<button type="button" class="linkish" data-deck="${x.deck}">${esc(x.deckName)}</button>${x.locked ? '' : ' (may be taken apart)'}` : esc(x.binder || 'Free')}<small>${esc(versionText(x))}</small></span></li>`).join('')}</ul>
        ${c.missingIn.length ? `<p class="small col-lack">${c.missingIn.map(m => `${esc(m.deckName)} needs ${m.count} more`).join('. ')}.</p>` : ''}</div></div>`;
    p.querySelector('h2').textContent = c.name;
    p.querySelector('.col-say').textContent = c.owned ? `You own ${num(c.owned)}. ${c.free === c.owned ? (c.owned === 1 ? 'It is free.' : 'All are free.') : c.free ? `${num(c.free)} ${c.free === 1 ? 'is' : 'are'} free.` : 'None is free.'}` : "You don't own this card.";
    const img = cardImage({ name: c.name, ...(best.set ? { set: best.scryfallSet || best.set, collectorNumber: best.number } : {}) }, { noPreview: true });
    img.style.setProperty('--w', '100%');
    p.querySelector('.col-pic').append(img);
    wireClose(p);
    p.querySelector('[data-plus]').onclick = () => run('add', { name: c.name, count: 1, ...(best.set && !best.notSure ? { set: best.set, number: best.number } : {}) }, `Added one ${c.name}.`);
    p.querySelector('[data-minus]').onclick = () => run('remove', { name: c.name, count: 1 }, `Took out one ${c.name}.`);
    const into = p.querySelector('[data-into]');
    if (into) into.onclick = () => putInGroup(new Map([[c.name, scope(newView())]]));
    p.querySelectorAll('[data-deck]').forEach(b => { b.onclick = () => { show2('decks'); open('deck', +b.dataset.deck); }; });
  }
  async function run(route, body, text) { try { await change(route, body); did(text); } catch (e) { toast(e.message, 'bad', 8000); } }
  function wireClose(p) { const x = p.querySelector('.col-x'); if (x) { x.onclick = close; if (phone()) x.dataset.backHere = ''; } }

  /** A deck owned on paper: what the library says about it, and what My Collection adds: what is missing, lock, the count. */
  async function deckPanel(p, id) {
    let d, r;
    try { [d, r] = await Promise.all([read('/deck?deck=' + id), askDeckInfo({ deck: id }), ensureExtras()]); } catch (e) { if (still('deck', id)) close(); return; }
    if (!still('deck', id)) return;
    markDeck();
    const miss = d.missingCards || [], file = d.match || '', info = file ? { ...deckMeta(file), name: deckTitle(file) } : {};
    p.innerHTML = `${closeBtn}${deckInfoHtml(r, info, file ? deckTitle(file) : d.name)}
      <p>${file && deckTitle(file) !== d.name ? `Called “${esc(d.name)}” in your list. ` : ''}${d.how === 'ask' ? '' : esc(d.text)}</p>
      <div class="row">${lockBtn(d)}<button type="button" class="btn sm" data-show>Show its cards</button><button type="button" class="btn sm" data-lab>Open in Deck Lab</button></div>
      ${d.listChanged ? `<div class="notice"><div>You changed this deck's list in Nenuco. Is the paper deck the same now?<div class="row" style="margin-top:8px"><button type="button" class="btn sm" data-update>Yes, use the new list</button></div></div></div>` : ''}
      ${miss.length ? `<h3>Missing</h3><ul class="col-lines">${miss.map(m => `<li><span>${m.count > 1 ? m.count + ' ' : ''}${esc(m.name)}</span><small>${m.free ? 'You have one free.' : m.alsoIn.length ? `In ${esc(m.alsoIn.join(', '))}.` : 'You have no copy.'}</small></li>`).join('')}</ul><div class="row"><button type="button" class="btn sm" data-fill>${miss.every(m => m.free >= m.count) ? 'Put them in the deck' : 'I do have these'}</button></div>` : ''}
      ${d.how !== 'ask' ? `<details class="col-how"><summary>Is the count wrong?</summary><p class="small">${d.how === 'in' ? 'This deck is counted as part of your list.' : 'This deck is counted on top of your list.'}</p><button type="button" class="btn sm" data-answer="${d.how === 'in' ? 'out' : 'in'}">${d.how === 'in' ? 'No, it is on top of my list' : 'No, its cards are in my list already'}</button></details>` : ''}
      <div class="row col-end"><button type="button" class="btn sm ghost" data-release>Not a paper deck any more…</button></div>`;
    fillDeckInfo(p, r, info);
    wireClose(p);
    wireLock(p, d);
    const on = (s, f) => { const b = p.querySelector(s); if (b) b.onclick = f; };
    on('[data-update]', async () => { try { did((await change('deck/update', { deck: id })).text); } catch (e) { toast(e.message, 'bad', 9000); } });
    on('[data-fill]', () => run('deck/fill', { deck: id }, `“${d.name}” is complete.`));
    on('[data-answer]', async e => { try { did((await change('deck/answer', { deck: id, answer: e.currentTarget.dataset.answer })).text); } catch (x) { toast(x.message, 'bad'); } });
    on('[data-lab]', () => openDeck(tileDeck(d)));
    on('[data-show]', () => { Object.assign(v, newView(), { place: 'deck:' + id, sort: v.sort }); tools2.place.value = v.place; view.querySelector('.col-bar input').value = ''; close(); show2('cards'); look(); });
    on('[data-release]', async () => { if (await releaseDeck(d)) close(); });
  }
  /** A deck saved in the app only: the same facts, where its cards lie, and one click to say it is built. */
  async function listPanel(p, file) {
    let r;
    try { [r] = await Promise.all([askDeckInfo({ file }), ensureExtras()]); } catch (e) { if (still('list', file)) { p.innerHTML = closeBtn + errorNotice(e); wireClose(p); } return; }
    if (!still('list', file)) return;
    markDeck();
    const info = { ...deckMeta(file), name: deckTitle(file) };
    p.innerHTML = `${closeBtn}${deckInfoHtml(r, info)}<div class="row"><button type="button" class="btn sm" data-own2>${icon('collection', 'sm')} I own this deck</button><button type="button" class="btn sm" data-lab>Open in Deck Lab</button></div>${placesHtml(r)}`;
    fillDeckInfo(p, r, info);
    wireClose(p);
    p.querySelector('[data-own2]').onclick = async () => { const d = await ownDeck({ file }); if (d && still('list', file)) open('deck', d.id); };
    p.querySelector('[data-lab]').onclick = () => openDeck({ file, name: deckTitle(file) });
  }
  const lockBtn = d => `<button type="button" class="btn sm col-lock" data-lock="${d.id}" aria-pressed="${d.locked}" title="${d.locked ? 'Its cards are never offered for another deck' : 'Its cards may go into new decks'}">${icon(d.locked ? 'lock' : 'unlock', 'sm')} ${d.locked ? 'Locked' : 'May be taken apart'}</button>`;
  const wireLock = (root, d) => { const b = root.querySelector(`[data-lock="${d.id}"]`); if (b) b.onclick = e => { e.stopPropagation(); lockDeck(d, !d.locked); }; };

  /** A name box with what the typed letters may mean; Enter takes the first. */
  function nameBox(host, { label, value = '', onPick }) {
    host.innerHTML = `<div class="search">${icon('search', 'sm')}<input type="text" autocomplete="off" spellcheck="false" aria-label="${esc(label)}" placeholder="${esc(label)}"></div><div class="col-sug" role="listbox" aria-label="Cards"></div>`;
    const t = host.querySelector('input'), s = host.querySelector('.col-sug');
    let found = [], at = 0, seq = 0;
    const paint = () => { s.innerHTML = found.map((n, i) => `<button type="button" role="option" aria-selected="${i === at}" data-i="${i}" tabindex="-1"><span>${esc(n.name)}</span>${n.owned ? `<small>you own ${num(n.owned)}</small>` : ''}</button>`).join(''); };
    const look = async () => {
      const my = ++seq, v = t.value.trim();
      let r = { names: [] };
      if (v.length > 1) try { r = await read('/names?q=' + encodeURIComponent(v)); } catch { /* the next letter asks again */ }
      if (my !== seq || !here()) return;
      found = r.names; at = 0; paint();
      if (v.length > 2 && !found.length) s.innerHTML = '<p class="small dim">No card is called that.</p>';
    };
    const later = debounce(look, 90);
    const take1 = i => { const n = found[i]; if (n) onPick(n.name, t); };
    t.oninput = later;
    t.onkeydown = async e => {
      if (e.key === 'ArrowDown' || e.key === 'ArrowUp') { e.preventDefault(); at = Math.max(0, Math.min(found.length - 1, at + (e.key === 'ArrowDown' ? 1 : -1))); paint(); }
      else if (e.key === 'Enter') { e.preventDefault(); await look(); take1(at); }
    };
    s.onclick = e => { const b = e.target.closest('[data-i]'); if (b) take1(+b.dataset.i); };
    t.value = value;
    if (value) look();
    t.focus();
    return { clear: () => { seq++; t.value = ''; found = []; paint(); t.focus(); } };
  }

  function addPanel(p, start = '') {
    p.innerHTML = `${closeBtn}<h2>Add cards</h2><p class="dim small">Type a few letters and press Enter.</p>
      <div class="col-addrow"><input type="number" min="1" max="999" value="1" aria-label="How many"><div class="col-namebox"></div></div>
      <div class="col-addopt"><input type="text" class="col-set" placeholder="Set code, if you know it" aria-label="Set code" autocomplete="off" spellcheck="false"><label class="row small"><input type="checkbox"> Foil</label></div>
      <ul class="col-lines col-added" aria-live="polite"></ul>`;
    wireClose(p);
    const n = p.querySelector('input[type=number]'), set = p.querySelector('.col-set'), foil = p.querySelector('input[type=checkbox]'), done = p.querySelector('.col-added');
    const box = nameBox(p.querySelector('.col-namebox'), {
      label: 'Card name', value: typeof start === 'string' ? start : '', onPick: async name => {
        const count = Math.max(1, Math.min(999, +n.value || 1));
        try {
          const r = await change('add', { name, count, ...(set.value.trim() ? { set: set.value.trim() } : {}), ...(foil.checked ? { finish: 'foil' } : {}) });
          done.prepend(h(`<li><span>${count} ${esc(name)}</span><small>${esc(r.text)}</small></li>`));
          n.value = 1;
          box.clear();
          changed();
        } catch (e) { toast(e.message, 'bad'); }
      },
    });
  }

  async function fixPanel(p) {
    let r;
    try { r = await read('/problems?limit=200'); } catch (e) { p.innerHTML = closeBtn + errorNotice(e); wireClose(p); return; }
    if (!still('fix', sel && sel.what)) return;
    const bad = r.problems.filter(x => x.kind !== 'token'), tok = r.problems.filter(x => x.kind === 'token');
    if (!r.problems.length) { close(); return; }
    p.innerHTML = `${closeBtn}${bad.length ? `<h2>Not recognized</h2><p class="dim small">Say which card it is, or leave it out.</p><ul class="col-lines col-fixes">${bad.map(x => `<li data-id="${x.id}"><span>${x.count > 1 ? x.count + ' ' : ''}${esc(x.name || x.text)}</span><small>${x.line ? `Line ${x.line}. ` : ''}${esc(x.reason)}</small><div class="row"><button type="button" class="btn sm" data-which>Which card?</button><button type="button" class="btn sm ghost" data-out>Leave out</button></div><div class="col-namebox"></div></li>`).join('')}</ul>` : ''}
      ${r.lines > r.problems.length ? `<p class="small dim">${num(r.lines - r.problems.length)} more lines come up when these are done.</p>` : ''}
      ${tok.length ? `<details class="col-how" ${bad.length ? '' : 'open'}><summary>Tokens (not kept)</summary><ul class="col-lines">${tok.map(x => `<li><span>${x.count > 1 ? x.count + ' ' : ''}${esc(x.name || x.text)}</span></li>`).join('')}</ul></details>` : ''}
      <div class="row col-end"><button type="button" class="btn sm ghost" data-all>Clear this list</button></div>`;
    wireClose(p);
    p.querySelectorAll('.col-fixes li').forEach(li => {
      const id = +li.dataset.id, item = bad.find(x => x.id === id);
      li.querySelector('[data-out]').onclick = () => run('problems/dismiss', { id }, 'Left out.');
      li.querySelector('[data-which]').onclick = e => { e.currentTarget.parentNode.hidden = true; nameBox(li.querySelector('.col-namebox'), { label: 'Card name', value: (item.name || '').slice(0, 60), onPick: name => run('problems/fix', { id, name }, `${cards(item.count)} added: ${name}.`) }); };
    });
    p.querySelector('[data-all]').onclick = async () => { if (await confirmDialog('Clear this list?', 'These lines are left out of your collection. Your cards stay as they are.', 'Clear')) run('problems/dismiss', { all: true }, 'The list is clear.'); };
  }

  // ---------------------------------------------------------------- decks: the ones owned on paper, then the ones that are only in the app; the library's tiles
  const tileDeck = d => d.match ? { file: d.match, name: deckTitle(d.match) } : { name: d.name, own: d.id, commanders: d.commanders, colors: d.colors, cards: d.size, ...(d.precon ? { precon: d.precon } : {}) };
  let library = [], fillRun = 0;
  async function refreshDecks() {
    let r;
    try { let all; [r, all] = await Promise.all([read('/decks'), myDecks().catch(() => ({}))]); library = (all.mine || []).filter(isDeckFile); } catch { return; }
    if (!here() || screen !== 'main') return;
    sum.decks = r.decks;
    head();
    paintBar();
    const p = view.querySelector('.col-decks'), mine = new Set(r.decks.map(d => d.match)), rest = library.filter(f => !mine.has(f)), top = p.scrollTop;
    p.innerHTML = `<div class="panel-title"><h2>Your paper decks</h2><button type="button" class="btn sm" data-mark>${icon('plus', 'sm')} Mark a deck</button></div>
      ${r.decks.length ? '<div class="dgrid" data-own-decks></div>' : '<p class="dim">Mark the decks you have on paper. Their cards count as taken, so you always see what is free.</p>'}
      ${rest.length ? '<h2 class="col-h2">Decks only in the app</h2><div class="dgrid" data-app-decks></div>' : ''}`;
    p.querySelector('[data-mark]').onclick = pickDecks;
    const own = p.querySelector('[data-own-decks]'), app = p.querySelector('[data-app-decks]');
    const put = (grid, key, d, label, run) => { const t = deckTile(d, { own: true, paper: !d.file, label, onOpen: run }); t.dataset.deck = key; grid.append(t); };
    for (const d of r.decks) put(own, 'deck' + d.id, tileDeck(d), x => `${x.name}, on paper`, () => open('deck', d.id));
    const one = f => put(app, 'list' + f, f, x => x.name, () => open('list', f));
    for (const f of rest) one(f);
    p.scrollTop = top;
    ensureExtras(true);
    markDeck();
    if (tab === 'decks') firstDeck();
    const my = ++fillRun;   // commander and colors of decks nobody has looked at yet
    fillDeckMeta(library, f => { const old = [...p.querySelectorAll('.dtile')].find(t => t.dataset.file === f); if (!old) return; const d = r.decks.find(x => x.match === f), t = deckTile(f, { own: true, onOpen: () => d ? open('deck', d.id) : open('list', f) }); t.dataset.deck = old.dataset.deck; old.replaceWith(t); markDeck(); }, () => here() && my === fillRun);
  }
  /** The tile of the open deck is marked. */
  function markDeck() { const k = sel ? sel.kind + sel.what : ''; view.querySelectorAll('.col-decks .dtile').forEach(t => t.classList.toggle('open', t.dataset.deck === k)); }
  /** On a big window the first deck is open, as the first card is. */
  function firstDeck() { if (sel || phone() || !sum.decks) return; if (sum.decks.length) open('deck', sum.decks[0].id); else { const f = library[0]; if (f) open('list', f); } }

  /** Tick the decks owned on paper: My Decks first, every precon below, by typing. */
  async function pickDecks() {
    let all, own;
    try { [all, own] = await Promise.all([myDecks(), read('/decks')]); } catch (e) { toast(e.message, 'bad'); return; }
    if (!here()) return;
    const files = new Set(own.decks.flatMap(d => [d.file, d.match])), precons = new Set(own.decks.map(d => d.precon));
    const mine = (all.mine || []).filter(isDeckFile).filter(f => !files.has(f)).map(f => ({ file: f, name: deckTitle(f) })), pre = (all.precons || []).map(p => p.name || p).filter(n => !precons.has(n)).map(n => ({ precon: n, name: n }));
    for (const x of mine) if (mine.some(y => y !== x && y.name.toLowerCase() === x.name.toLowerCase())) x.file2 = (/\.\w+$/.exec(x.file) || [''])[0];   // two files of one name: which is which
    const picked = new Map(), id = d => d.file || 'precon:' + d.precon;
    const r = await dialog({
      title: 'Which decks do you have on paper?', wide: true,
      body: `<div class="search">${icon('search', 'sm')}<input type="search" aria-label="Search decks" placeholder="Search your decks and every precon" autocomplete="off"></div><div class="col-pick"></div>`,
      buttons: [{ label: 'Cancel', value: false }, { label: 'I own these', value: true, kind: 'primary' }],
      onOpen: d => {
        d.classList.add('col-pickdlg');
        const box = d.querySelector('.col-pick'), t = d.querySelector('input'), ok = d.querySelector('[data-primary]');
        const draw = () => {
          const q = t.value.trim().toLowerCase(), fit = l => l.filter(x => x.name.toLowerCase().includes(q));
          const part = (title, l) => l.length ? `<h3>${title}</h3><div class="col-ticks">${l.map(x => `<label><input type="checkbox" value="${esc(id(x))}" ${picked.has(id(x)) ? 'checked' : ''}> <span>${esc(x.name)}${x.file2 ? ` <small class="dim">${esc(x.file2)} file</small>` : ''}</span></label>`).join('')}</div>` : '';
          const a = fit(mine), b = fit(pre);
          box.innerHTML = part('My decks', a) + part('Precons, as you bought them', b) || '<p class="dim">No deck is called that.</p>';
          ok.disabled = !picked.size;
        };
        box.onchange = e => { const v = e.target.value, x = [...mine, ...pre].find(y => id(y) === v); if (e.target.checked) picked.set(v, x); else picked.delete(v); ok.disabled = !picked.size; };
        t.oninput = draw;
        draw();
      },
    });
    if (!r || !r.value) return;
    const done = [];
    for (const x of picked.values()) { const d = await ownDeck(x.file ? { file: x.file } : { precon: x.precon }, { quiet: picked.size > 1 }); if (d) done.push(d); }
    if (picked.size > 1 && done.length) { changed(); const ask = done.filter(d => d.how === 'ask').length; toast(`${done.length} decks marked as yours.${ask ? ` ${ask === 1 ? 'One has' : ask + ' have'} a question for you.` : ''}`, 'good'); }
  }

  // ---------------------------------------------------------------- head buttons
  async function importDialog() {
    const r = await dialog({
      title: 'Import cards or decks', wide: true,
      body: `<div class="col-dz"><p>Drop a file here, or several. Decks in it are recognized.</p><button type="button" class="btn" data-pick>${icon('import', 'sm')} Choose a file</button></div>
        <textarea rows="7" spellcheck="false" aria-label="Your list" placeholder="Or paste a list here"></textarea>${HOW}`,
      buttons: [{ label: 'Cancel', value: false }, { label: 'Check the list', value: true, kind: 'primary' }],
      onOpen: d => {
        d.classList.add('col-impdlg');
        const t = d.querySelector('textarea'), ok = d.querySelector('[data-primary]');
        ok.disabled = true;
        t.oninput = () => { ok.disabled = !t.value.trim(); };
        d.querySelector('[data-pick]').onclick = () => { const f = view.querySelector('input[type=file]'); f.onchange = () => { if (f.files.length) d.close(); take(f.files); f.value = ''; }; f.click(); };
        d.addEventListener('drop', () => d.close());
        d.addEventListener('cancel', async e => { if (!t.value.trim()) return; e.preventDefault(); if (await confirmDialog('Discard the pasted list?', 'It has not been checked or saved yet.', 'Discard', 'danger')) d.close(); });
      },
    });
    if (r && r.value) startImport(newImport([], r.dialog.querySelector('textarea').value));
  }
  async function undoNow() {
    try { await undoLast(); } catch (e) { toast(e.message, 'bad'); }
  }
  async function save(format) {
    try {
      const r = await read('/export?format=' + format), a = document.createElement('a');
      a.href = URL.createObjectURL(new Blob([(format === 'csv' ? '\ufeff' : '') + r.text], { type: format === 'csv' ? 'text/csv' : 'text/plain' }));
      a.download = r.name;
      a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 20000);
      toast(`${cards(r.cards)} saved to your downloads.`, 'good');
    } catch (e) { toast(e.message, 'bad'); }
  }
  async function undoImport() {
    const u = sum.undoImport, also = u.alsoUndoes || [];
    if (!await confirmDialog('Take back the last import?', `${u.what}.${also.length ? ` ${also.length === 1 ? 'One later change goes' : `${also.length} later changes go`} with it.` : ''} Everything is as before it then.`, 'Take it back')) return;
    try { const r = await change('undo', { confirm: true }); did(r.text); } catch (e) { toast(e.message, 'bad'); }
  }
  async function emptyAll() {   // fb-0465
    const d = sum.ownedDecks;
    if (!await confirmDialog('Empty my collection?', `${cards(sum.owned)} ${sum.owned === 1 ? 'goes' : 'go'} from this list${d ? `, and ${d === 1 ? 'one deck is' : `${d} decks are`} no longer marked as owned` : ''}. Your deck lists in My Decks stay. You can undo this.`, 'Empty it', 'danger')) return;
    try { did((await change('empty', { confirm: true })).text); } catch (e) { toast(e.message, 'bad'); }
  }
  async function backups() {
    let r;
    try { r = await read('/backups'); } catch (e) { toast(e.message, 'bad'); return; }
    if (!r.backups.length) { toast('No backup yet. One is made every day you change something.'); return; }
    const x = await dialog({ title: 'Go back to an earlier day', body: `<p>Your whole collection, as it was then. You can undo this too.</p><label class="field">Backup<select name="b">${r.backups.map(b => `<option value="${esc(b.name)}">${esc(new Date(b.at).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }))}</option>`).join('')}</select></label>`, buttons: [{ label: 'Cancel', value: false }, { label: 'Go back', value: true, kind: 'primary' }] });
    if (x && x.value) try { did((await change('restore', { name: x.dialog.querySelector('select').value })).text); } catch (e) { toast(e.message, 'bad'); }
  }
  function moreMenu(btn) {
    const old = view.querySelector('.col-menu');
    if (old) { old.remove(); return; }
    const items = [...(phone() ? [['Build a deck from my cards', () => { location.hash = '#/builder?door=mine'; }]] : []), ['Save as CSV', () => save('csv')], ['Save as text', () => save('text')], ...(sum.undoImport && sum.undoImport.ok ? [['Take back the last import…', undoImport]] : []), ['Earlier backups…', backups], ['Empty my collection…', emptyAll]];
    const m = h(`<div class="col-menu" role="menu">${items.map(([t], i) => `<button type="button" role="menuitem" data-i="${i}">${esc(t)}</button>`).join('')}</div>`);
    btn.parentNode.append(m);
    btn.setAttribute('aria-expanded', 'true');
    const off = () => { m.remove(); btn.setAttribute('aria-expanded', 'false'); document.removeEventListener('pointerdown', out, true); };
    const out = e => { if (!m.contains(e.target) && !btn.contains(e.target)) off(); };
    document.addEventListener('pointerdown', out, true);
    m.onclick = e => { const b = e.target.closest('[data-i]'); if (b) { off(); items[+b.dataset.i][1](); } };
    m.onkeydown = e => {
      const all = [...m.children], i = all.indexOf(document.activeElement);
      if (e.key === 'Escape') { e.stopPropagation(); off(); btn.focus(); } else if (e.key === 'ArrowDown' || e.key === 'ArrowUp') { e.preventDefault(); all[(i + (e.key === 'ArrowDown' ? 1 : all.length - 1)) % all.length].focus(); }
    };
    m.children[0].focus();
  }

  // a change here or on another screen: the numbers, the list where it is, the panel that is open
  const onChange = async () => {
    if (screen === 'import') return;
    try { const d = sum && sum.decks; sum = await read(''); sum.decks = d; } catch { return; }
    if (!here()) return;
    if (isEmpty() !== (screen === 'empty')) { if (isEmpty() && sel && sel.kind === 'add') { head(); return; } show(); return; }
    if (screen !== 'main') return;
    head();
    list.reload();
    refreshDecks();
    if (sel && sel.kind !== 'add' && (sel.kind !== 'card' || !phone() || !view.querySelector('.col-detail').hidden)) open(sel.kind, sel.what, sel.auto);
  };
  window.addEventListener('collection-changed', onChange);
  const onDecks = () => { if (screen === 'main') refreshDecks(); };   // a deck saved, renamed or deleted from a tile's menu
  window.addEventListener('decks-changed', onDecks);
  await load();
  if (params.deck && screen === 'main') { show2('decks'); open('deck', +params.deck); }
  return () => { alive = false; window.removeEventListener('collection-changed', onChange); window.removeEventListener('decks-changed', onDecks); for (const [k, f] of Object.entries(drag)) window.removeEventListener(k, f); if (list && list.watch) list.watch.disconnect(); };
}
