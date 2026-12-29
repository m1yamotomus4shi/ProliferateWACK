// Proliferate fork: the looks of the app ("themes"). Each is one stylesheet that comes last: common/look.css is the first of them, the others
// are made from it by tools/look/themes.mjs. "Classic" is the app without one. GPL-3.0-or-later; see NOTICE.md.
export const LOOKS = [
  ['study', "Traveller's Study", 'Wood, felt and parchment'],
  ['frost', 'Frozen Citadel', 'Ice, dark steel and falling snow'],
  ['keep', 'Royal Keep', 'White stone, royal blue and gold'],
  ['warcamp', 'War Camp', 'Dark hide, iron spikes and blood red'],
  ['realm', 'Old Kingdom', 'Stone, gold and red banners'],
  ['grove', 'Moonlit Grove', 'An old forest at night'],
  ['forge', 'Ember Forge', 'Black rock and glowing coals'],
  ['arcane', 'Star Tower', 'Violet velvet and starlight'],
  ['classic', 'Classic', 'The plain dark blue one'],
];
export const lookName = v => (LOOKS.some(l => l[0] === v) ? v : 'study');
export const lookFile = v => v === 'study' || v === 'classic' ? 'look.css' : `look-${v}.css`;
const esc = s => String(s).replace(/[&<>"']/g, c => `&#${c.charCodeAt(0)};`);

/** Puts a look on. The old stylesheet stays until the new one has loaded, so nothing is ever drawn without one. */
export function wearLook(v, plain) {
  const el = document.getElementById('look'), root = document.documentElement;
  v = plain ? 'classic' : lookName(v);
  root.dataset.look = v;
  if (!el) return;
  if (v === 'classic') { document.querySelectorAll('link[data-old-look]').forEach(e => e.remove()); el.disabled = true; return; }
  const href = el.getAttribute('href').replace(/look(-\w+)?\.css/, lookFile(v));
  if (el.getAttribute('href') === href) { el.disabled = false; return; }
  const next = el.cloneNode(); next.disabled = false; next.setAttribute('href', href);
  el.removeAttribute('id'); el.dataset.oldLook = '';
  const done = () => document.querySelectorAll('link[data-old-look]').forEach(e => { if (e !== next) e.remove(); });
  next.addEventListener('load', done, { once: true }); next.addEventListener('error', done, { once: true });
  el.after(next);
}
/** The choice as pictures (Settings, "Your look"). */
export const lookTiles = now => `<div class="theme-tiles" role="group" aria-label="Theme">${LOOKS.map(([v, name, what]) => `<button type="button" class="theme-tile" data-theme="${v}" aria-pressed="${v === lookName(now)}"><i class="theme-pic theme-${v}"></i><b>${esc(name)}</b><small>${esc(what)}</small></button>`).join('')}</div>`;
