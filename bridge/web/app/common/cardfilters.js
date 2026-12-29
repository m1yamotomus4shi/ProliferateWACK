// Proliferate: My Collection, the filters beside the card list ("More filters") and the window to pick from a long list (sets, creature types). Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
// Every value says how many cards it would leave; one that would leave none is not offered, unless it is picked.
import { esc, h, icon, dialog } from './ui.js';
import { num } from './collection.js';
import { TYPES, ROLES, RARITY, COLORS, toggle, toggleColor } from './cardfind.js';

const MV = [['0', '0'], ['1', '1'], ['2', '2'], ['3', '3'], ['4', '4'], ['5', '5'], ['6', '6'], ['7', '7+']];

/**
 * Draws the filters into host. view = the view (cardfind.js), changed by the clicks; facets = {name: [[value, cards, label?]]} of the server;
 * prices = false: none are on this PC. onChange() after every click, onClose() for the button of a phone's sheet.
 */
export function drawFilters(host, { view, facets, prices, total, onChange, onClose }) {
  const f = view.f, count = k => new Map((facets && facets[k] || []).map(x => [x[0], x[1]]));
  const part = (title, body, cls = '') => `<section class="cf-part ${cls}"><h3>${title}</h3>${body}</section>`;
  const ticks = (k, list) => {
    const n = count(k), on = f[k] || [];
    const l = list.filter(([v]) => n.get(v) || on.includes(v));
    return l.length ? `<div class="cf-ticks">${l.map(([v, t]) => `<label><input type="checkbox" data-k="${k}" value="${esc(v)}" ${on.includes(v) ? 'checked' : ''}><span>${esc(t)}</span><small>${num(n.get(v))}</small></label>`).join('')}</div>` : '<p class="small dim">None in this list.</p>';
  };
  const pick = (k, one, many) => `<button type="button" class="btn sm cf-pick" data-pick="${k}">${f[k] ? `${f[k].length} ${f[k].length === 1 ? one : many}` : 'Choose…'}</button>`;
  const mv = count('mv'), cp = count('copies'), foil = count('foil').get('yes');
  const keep = host.scrollTop, was = document.activeElement && host.contains(document.activeElement) ? document.activeElement.dataset.at : '';
  host.innerHTML = `<div class="cf-head"><h2>Filters</h2><span class="spacer"></span>${Object.keys(f).length ? '<button type="button" class="btn sm ghost" data-clear data-at="clear">Clear</button>' : ''}<button type="button" class="btn icon sm ghost" data-close data-at="close" aria-label="Close the filters">✕</button></div>
    <div class="cf-own"></div>
    ${part('Colors', `<div class="cf-colors" role="group" aria-label="Colors">${COLORS.map(([c, t]) => `<button type="button" class="cf-c" data-c="${c}" aria-pressed="${(f.colors || '').includes(c)}" aria-label="${t}" title="${t}"><span class="pip ${c}">${c}</span></button>`).join('')}<button type="button" class="cf-c" data-c="" aria-pressed="${f.colors === ''}" aria-label="Colorless" title="Colorless"><span class="pip C">C</span></button></div>
      ${f.colors ? `<div class="seg cf-how" role="group" aria-label="How the colors count"><button type="button" data-exact="" aria-pressed="${!f.exact}" title="Every card a deck of these colors may play">Fits in these</button><button type="button" data-exact="1" aria-pressed="${!!f.exact}" title="Cards of just these colors">Exactly these</button></div>` : ''}`)}
    ${part('Card type', ticks('types', TYPES.map(t => [t, t])))}
    ${part('What it does', ticks('roles', ROLES))}
    ${part('Mana value', `<div class="cf-mv" role="group" aria-label="Mana value">${MV.map(([v, t]) => { const on = (f.mv || []).includes(v), n = mv.get(v) || 0; return `<button type="button" data-mv="${v}" aria-pressed="${on}" ${n || on ? '' : 'disabled'} title="${num(n)} card${n === 1 ? '' : 's'}">${t}</button>`; }).join('')}</div>`)}
    ${part('Creature type', pick('subs', 'type', 'types'), 'line')}
    ${part('Set', pick('sets', 'set', 'sets'), 'line')}
    ${part('Rarity', ticks('rarity', RARITY))}
    ${part('Price of one copy', prices === false ? '<p class="small dim">No prices yet. They come with the card data in Settings.</p>' : `<div class="cf-price"><span>$</span><input type="number" min="0" step="any" inputmode="decimal" data-price="from" aria-label="From, in dollars" placeholder="from" value="${f.from ?? ''}"><span>to $</span><input type="number" min="0" step="any" inputmode="decimal" data-price="to" aria-label="Up to, in dollars" placeholder="any" value="${f.to ?? ''}"></div>`)}
    ${part('Copies', `<div class="cf-ticks">${[[2, 'More than one'], [5, 'More than four']].map(([n, t]) => `<label><input type="checkbox" data-copies="${n}" ${f.copies === n ? 'checked' : ''}><span>${t}</span><small>${num(cp.get('' + n))}</small></label>`).join('')}<label><input type="checkbox" data-foil ${f.foil ? 'checked' : ''}><span>Foil</span><small>${num(foil)}</small></label></div>`)}
    <div class="cf-foot"><button type="button" class="btn" data-clear ${Object.keys(f).length ? '' : 'disabled'}>Clear filters</button><button type="button" class="btn primary" data-close>Show ${num(total)} card${total === 1 ? '' : 's'}</button></div>`;
  host.querySelectorAll('button, input').forEach((b, i) => { b.dataset.at = b.dataset.at || i; });
  host.scrollTop = keep;
  if (was) { const b = host.querySelector(`[data-at="${was}"]`); if (b) b.focus({ preventScroll: true }); }
  const each = (s, run) => host.querySelectorAll(s).forEach(b => { b[b.tagName === 'INPUT' ? 'onchange' : 'onclick'] = () => { run(b); }; });
  const go = run => b => { run(b); onChange(); };
  each('[data-c]', go(b => toggleColor(f, b.dataset.c)));
  each('[data-exact]', go(b => { if (b.dataset.exact) f.exact = true; else delete f.exact; }));
  each('[data-k]', go(b => toggle(f, b.dataset.k, b.value)));
  each('[data-mv]', go(b => toggle(f, 'mv', b.dataset.mv)));
  each('[data-copies]', go(b => { if (b.checked) f.copies = +b.dataset.copies; else delete f.copies; }));
  each('[data-foil]', go(b => { if (b.checked) f.foil = true; else delete f.foil; }));
  each('[data-price]', go(b => { const v = parseFloat(b.value); if (v >= 0) f[b.dataset.price] = v; else delete f[b.dataset.price]; }));
  each('[data-clear]', go(() => { for (const k of Object.keys(f)) delete f[k]; }));
  each('[data-close]', onClose);
  each('[data-pick]', async b => {
    const k = b.dataset.pick, sets = k === 'sets';
    const l = await pickMany(sets ? 'Which sets?' : 'Which creature types?', (facets && facets[k] || []).map(([v, n, t]) => ({ value: v, label: t || v || 'Set not known', count: n })), f[k] || [], sets ? 'Search sets' : 'Search creature types');
    if (!l) return;
    if (l.length) f[k] = l; else delete f[k];
    onChange();
  });
}

/** Tick values of a long list: search on top, tidy columns under their first letter, the picked ones first. Resolves with the list, null = cancelled. */
export async function pickMany(title, items, picked, label) {
  const on = new Set(picked);
  items = [...items, ...picked.filter(v => !items.some(i => i.value === v)).map(v => ({ value: v, label: v, count: 0 }))].sort((a, b) => a.label.localeCompare(b.label, 'en', { sensitivity: 'base' }));
  const r = await dialog({
    title, wide: true,
    body: `<div class="search">${icon('search', 'sm')}<input type="search" aria-label="${esc(label)}" placeholder="${esc(label)}" autocomplete="off"></div><div class="cf-many" tabindex="-1"></div>`,
    buttons: [{ label: 'Cancel', value: false }, { label: 'Show these', value: true, kind: 'primary' }],
    onOpen: d => {
      d.classList.add('cf-dlg');
      const box = d.querySelector('.cf-many'), t = d.querySelector('input');
      const line = i => `<label><input type="checkbox" value="${esc(i.value)}" ${on.has(i.value) ? 'checked' : ''}><span>${esc(i.label)}</span><small>${num(i.count)}</small></label>`;
      const first = new Set(on);   // the ones picked before stay on top while the window is open
      const draw = () => {
        const q = t.value.trim().toLowerCase(), fit = items.filter(i => i.label.toLowerCase().includes(q) || i.value.toLowerCase() === q), by = new Map();
        for (const i of fit) { const c = i.label[0].normalize('NFD')[0].toUpperCase(), k = /[A-Z]/.test(c) ? c : '0–9'; if (!by.has(k)) by.set(k, []); by.get(k).push(i); }
        const top = q ? [] : items.filter(i => first.has(i.value));
        box.innerHTML = !fit.length ? '<p class="dim">Nothing is called that.</p>' : (top.length ? `<h3>Chosen</h3><div class="cf-cols">${top.map(line).join('')}</div>` : '')
          + (fit.length > 40 ? [...by].map(([k, l]) => `<h3>${k}</h3><div class="cf-cols">${l.map(line).join('')}</div>`).join('') : `<div class="cf-cols" ${top.length ? 'style="margin-top:14px"' : ''}>${fit.map(line).join('')}</div>`);
      };
      box.onchange = e => { const v = e.target.value; if (e.target.checked) on.add(v); else on.delete(v); box.querySelectorAll('input').forEach(x => { if (x.value === v) x.checked = e.target.checked; }); };
      t.oninput = draw;
      draw();
    },
  });
  return r && r.value ? items.filter(i => on.has(i.value)).map(i => i.value) : null;
}

/** Which group? One that is there or a new name; all free copies or one of each. Resolves with {to, each} or null. */
export async function pickGroup(n, groups, words) {
  const r = await dialog({
    title: `Put ${n === 1 ? 'this card' : `${num(n)} cards`} in a group`,
    body: `${groups.length ? `<div class="cg-list" role="radiogroup" aria-label="Your groups">${groups.map((g, i) => `<label><input type="radio" name="g" value="${esc(g.name)}" ${i ? '' : 'checked'}><span>${esc(g.name)}</span><small>${num(g.cards)}</small></label>`).join('')}<label><input type="radio" name="g" value=""><span>A new group</span></label></div>` : ''}
      <label class="field cg-new" ${groups.length ? 'hidden' : ''}>Its name<input type="text" name="to" maxlength="60" autocomplete="off" placeholder="Trade, Lend to Sam, Red box…"></label>
      <div class="cg-each"><label><input type="radio" name="each" value="" checked><span>${words || 'All free copies'}</span></label><label><input type="radio" name="each" value="one"><span>One copy of each</span></label></div>
      <p class="small dim">Copies in your decks stay there.</p>`,
    buttons: [{ label: 'Cancel', value: false }, { label: 'Put them in', value: true, kind: 'primary' }],
    onOpen: d => {
      d.classList.add('cf-dlg');
      const t = d.querySelector('[name=to]'), ok = d.querySelector('[data-primary]'), g = () => d.querySelector('[name=g]:checked');
      const look = () => { const fresh = !groups.length || !g().value; d.querySelector('.cg-new').hidden = !fresh; ok.disabled = fresh && !t.value.trim(); return fresh; };
      d.querySelectorAll('[name=g]').forEach(x => { x.onchange = () => { if (look()) t.focus(); }; });
      t.oninput = look;
      look();
    },
  });
  if (!r || !r.value) return null;
  const d = r.dialog, g = d.querySelector('[name=g]:checked');
  return { to: g && g.value || d.querySelector('[name=to]').value.trim(), each: d.querySelector('[name=each]:checked').value };
}
