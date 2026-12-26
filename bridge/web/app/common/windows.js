// Proliferate fork: windows you can move. Drag one by its title, double-click the title and it goes back. PC only (a mouse or a pen).
// GPL-3.0-or-later; see NOTICE.md.
// key: the place is kept for the next game too; without one it lasts until the window closes (a question must come up where it is looked for).
const KEY = 'app.windows', EDGE = 40;
const WINDOWS = [
  ['.tw-log', 'log'], ['.tw-settings', 'settings'], ['.tw-help', 'help'], ['.tw-sandbox', 'sandbox'], ['.tw-pin', 'card', 44], ['.tw-show', 'show'], ['.tw-chat', 'chat'], ['.tw-metrics', 'count', 44],
  ['.tw-stack', 'stack', 26], ['.tw-me', 'me', 0, '.tw-grip'], ['.tw-actions', 'act', 0, '.tw-grip'], ['.tw-away', '', 34], ['.tw-reveal-box', '', 44], ['.tw-dlg', '', 48], ['.tw-viewer-box', '', 48], ['.tw-over-box', '', 60],
  ['dialog.lk', '', 56], ['dialog.modal', '', 60], ['.mb-panel', 'music', 40],
];
const ACTIVE = 'button, a, input, select, textarea, label, summary, [contenteditable], [role=button], [role=tab], [role=slider], .tw-card, .tw-logcard, .tw-tile';
const load = () => { try { return JSON.parse(localStorage.getItem(KEY)) || {}; } catch { return {}; } };
const save = o => { try { localStorage.setItem(KEY, JSON.stringify(o)); } catch { /* private mode */ } };
const small = e => document.documentElement.classList.contains('phone') || !!e?.closest?.('.tw-m, .tw-p2');
const key = e => WINDOWS.find(([s]) => e.matches(s))?.[1] || '';

/** Moves it to x, y from its own place, as far as its title stays in sight. Returns what it became. */
function put(e, x, y) {
  const old = e._at || [0, 0], r = e.getBoundingClientRect(), z = r.width / e.offsetWidth || 1;   // (a larger text size zooms some windows)
  const L = r.left - old[0] * z, T = r.top - old[1] * z, box = e.closest('.tw-table')?.getBoundingClientRect(), W = box ? box.right : innerWidth, H = box ? box.bottom : innerHeight, X = box ? box.left : 0, Y = box ? box.top : 0;
  x = Math.max(X + EDGE * 2 - r.width - L, Math.min(W - EDGE * 2 - L, x * z)) / z;
  y = Math.max(Y - T, Math.min(H - EDGE - T, y * z)) / z;
  const home = Math.abs(x) < 1 && Math.abs(y) < 1;
  e._at = home ? null : [Math.round(x), Math.round(y)];
  e.style.transform = home ? '' : `translate(${e._at[0]}px, ${e._at[1]}px)`;
  e.classList.toggle('is-moved', !home);
  return e._at;
}
/** The window and its title under this event, or null. */
function grip(ev) {
  if (!(ev.target instanceof Element) || small(ev.target)) return null;
  for (const [sel, , zone, handle] of WINDOWS) {
    const e = ev.target.closest(sel); if (!e) continue;
    if (handle) { if (ev.target.closest(handle)) return e; continue; }
    if (ev.target.closest(ACTIVE) && ev.target.closest(ACTIVE) !== e && e.contains(ev.target.closest(ACTIVE))) return null;
    const head = ev.target.closest('header'), r = e.getBoundingClientRect();
    return head && e.contains(head) || zone && ev.clientY - r.top < zone * (r.height / e.offsetHeight || 1) ? e : null;
  }
  return null;
}
/** Where it would be without having been moved: what the table's layout goes by. */
export function homeRect(e) { const r = e.getBoundingClientRect(); if (!e._at) return r; const z = r.width / e.offsetWidth || 1; return new DOMRect(r.x - e._at[0] * z, r.y - e._at[1] * z, r.width, r.height); }
const keep = e => { const k = key(e); if (!k) return; const all = load(); if (e._at) all[k] = e._at; else delete all[k]; save(all); };

let on = false;
/** Once per page: every window of the app and of the table. */
export function movableWindows() {
  if (on) return; on = true;
  let drag = null;
  document.addEventListener('pointerdown', ev => {
    if (ev.button || ev.pointerType === 'touch') return;
    const e = grip(ev); if (!e) return;
    drag = { e, id: ev.pointerId, x: ev.clientX, y: ev.clientY, at: e._at || [0, 0], z: e.getBoundingClientRect().width / e.offsetWidth || 1 };
  }, true);
  document.addEventListener('pointermove', ev => {
    if (!drag || ev.pointerId !== drag.id) return;
    const dx = ev.clientX - drag.x, dy = ev.clientY - drag.y;
    if (!drag.on) { if (Math.hypot(dx, dy) < 5) return; drag.on = true; document.documentElement.classList.add('is-moving'); getSelection()?.removeAllRanges(); try { drag.e.setPointerCapture(drag.id); } catch { /* gone */ } }
    if (!drag.e.isConnected) { drag = null; return; }
    put(drag.e, drag.at[0] + dx / drag.z, drag.at[1] + dy / drag.z); ev.preventDefault();
  }, true);
  const end = ev => {
    if (!drag || ev.pointerId !== drag.id) return;
    const d = drag; drag = null; if (!d.on) return;
    document.documentElement.classList.remove('is-moving'); keep(d.e);
    const eat = e => { e.stopPropagation(); e.preventDefault(); }; document.addEventListener('click', eat, { capture: true, once: true }); setTimeout(() => document.removeEventListener('click', eat, true), 0);   // letting go is not a click
    window.dispatchEvent(new Event('resize'));   // arrows and fans find their place again
  };
  document.addEventListener('pointerup', end, true); document.addEventListener('pointercancel', end, true);
  document.addEventListener('dblclick', ev => { const e = grip(ev); if (e?._at) { put(e, 0, 0); keep(e); window.dispatchEvent(new Event('resize')); } }, true);
  document.addEventListener('pointerover', ev => { if (ev.pointerType !== 'touch') { const e = grip(ev), was = document.querySelector('.is-grip'); if (was !== e) { was?.classList.remove('is-grip'); e?.classList.add('is-grip'); } } }, { passive: true });
  let t = 0; window.addEventListener('resize', ev => { if (!ev.isTrusted) return; clearTimeout(t); t = setTimeout(() => { for (const e of document.querySelectorAll('.is-moved')) if (e.offsetWidth) put(e, ...e._at); }, 150); });
}

/** The table's own windows get back where they were left; one that was hidden is looked at again when it opens. */
export function placeWindows(root, signal) {
  movableWindows();
  const at = e => { const k = key(e), p = k && load()[k]; if (p && !small(e) && e.offsetWidth && !e._at) put(e, ...p); else if (e._at && e.offsetWidth) { if (small(e)) { e.style.transform = ''; e._at = null; e.classList.remove('is-moved'); } else put(e, ...e._at); } };
  const all = () => { for (const [s, k] of WINDOWS) if (k) for (const e of root.querySelectorAll(s)) at(e); };
  requestAnimationFrame(all);
  const seen = new MutationObserver(list => { for (const m of list) { const e = m.target; if (e.hidden) { if (e._at && !key(e)) put(e, 0, 0); } else if (e.matches(WINDOWS.map(w => w[0]).join())) at(e); } });
  seen.observe(root, { attributes: true, attributeFilter: ['hidden'], subtree: true });
  // a question that is drawn again while it is open stays where it was dragged
  const ask = root.querySelector('.tw-modal'); let moved = null;
  const again = new MutationObserver(() => { const d = ask.querySelector('.tw-dlg'); if (ask.hidden || !d) { moved = null; return; } if (d._at) moved = d._at; else if (moved) put(d, ...moved); });
  if (ask) { again.observe(ask, { childList: true, attributes: true, attributeFilter: ['hidden'] }); root.addEventListener('pointerup', () => { const d = ask.querySelector('.tw-dlg'); moved = d?._at || null; }, { signal }); }
  signal?.addEventListener('abort', () => { seen.disconnect(); again.disconnect(); }, { once: true });
}
export function resetWindows() { save({}); for (const e of document.querySelectorAll('.is-moved')) { e._at = null; e.style.transform = ''; e.classList.remove('is-moved'); } window.dispatchEvent(new Event('resize')); }
