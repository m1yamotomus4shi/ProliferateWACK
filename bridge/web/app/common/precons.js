// Proliferate: the ready-made decks in every list: "Abzan Armor", Tarkir: Dragonstorm Commander, 2025 instead of
// "Abzan Armor [TDC] [2025]", newest year first. The full name stays the value everywhere. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { tileShort } from './decktile.js';

const TAIL = /\s*\[([^\]]*)\]\s*\[(\d{4})\]\s*$/;
/** "Abzan Armor [TDC] [2025]" -> "Abzan Armor" (any other name as it is). */
export const preconTitle = name => String(name || '').replace(TAIL, '') || String(name || '');
export const preconYear = name => (TAIL.exec(name || '') || [])[2] || '';

/** The list for common/picker.js. precons: /api/decks precons [{name, colors, commanders?, set?}]; prefix: "precon:" where the choice wants it. */
export function preconItems(precons, prefix = '') {
  const twice = new Map();
  for (const p of precons) { const t = preconTitle(p.name).toLowerCase(); twice.set(t, (twice.get(t) || 0) + 1); }
  return precons.map(p => {
    const title = preconTitle(p.name), year = preconYear(p.name), code = (TAIL.exec(p.name) || [])[1] || '', set = p.set || code;
    return { value: prefix + p.name, precon: p.name, label: twice.get(title.toLowerCase()) > 1 && code ? `${title} (${code})` : title, colors: p.colors || '', commanders: p.commanders || [],
      group: year || 'Other', note: set.replace(/(.) Commander$/, '$1'), find: [p.name, set, ...(p.commanders || [])].join(' '), get sub() { return tileShort('precon:' + p.name); } };
  }).sort((a, b) => (b.group === 'Other' ? -1 : +b.group) - (a.group === 'Other' ? -1 : +a.group) || a.label.localeCompare(b.label));
}
/** The same as <optgroup>s, for a plain drop-down. more(item) = what stands behind the name; selected = the chosen value. */
export function preconOptions(precons, esc, more = i => i.colors ? ' · ' + i.colors : '', selected = '') {
  const by = new Map();
  for (const i of preconItems(precons, 'precon:')) by.set(i.group, (by.get(i.group) || '') + `<option value="${esc(i.value)}"${i.value === selected ? ' selected' : ''}>${esc(i.label + more(i))}</option>`);
  return [...by].map(([year, options]) => `<optgroup label="Precons, ${esc(year)}">${options}</optgroup>`).join('');
}
