// Proliferate fork: new cards go in by themselves. Since 0.7.5 the running engine takes them as soon as no game is on
// (CardsLive.java), and this only says so (sayLive). What follows is for the rare update it can't take that way: once nobody has used Proliferate for a few minutes and nothing is going on
// (no game, room, test, tournament, open window or deck being edited), only the engine behind this window starts again: the
// window stays, shows a short message and comes back to the same screen. GPL-3.0-or-later; see NOTICE.md.
import { gameMounted } from './game.js';
import { guest } from './room.js';

export const QUIET_MS = 3 * 60_000, HIDDEN_MS = 60_000;   // not used for this long; sooner with the window out of sight
const USED = 'cardsin.lastUse', TRIED = 'cardsin.tried', DONE = 'cardsin.done';   // (no 'app.': only this PC's business, never copied to prefs.json)
let told = 0;
const used = () => {   // every window of the app says so (localStorage): none is restarted under somebody's hands
  if (Date.now() - told < 5000) return;
  told = Date.now();
  try { localStorage.setItem(USED, String(told)); } catch { /* private mode: this window still counts */ }
};
const quietFor = () => { let t = 0; try { t = Number(localStorage.getItem(USED)) || 0; } catch { /* private mode */ } return Date.now() - Math.max(told, t); };

/** May the engine start again now? Pure, for the checks: s = what is going on. */
export const mayRestart = s => !!(s.auto && s.pending && !s.live && !s.inUse && s.pending !== s.tried && s.local && !s.game && !s.room && !s.editing && !s.dialog
  && s.quiet >= (s.hidden ? HIDDEN_MS : QUIET_MS));

/** Called with every answer about updates; restart(count, sure) does it. */
export async function cardsIn(cards, restart) {
  let tried = '';
  try { tried = localStorage.getItem(TRIED) || ''; } catch { return; }   // nothing to remember a failed try with: at the next start then
  const c = cards || {}, pending = c.pendingRestart && c.pendingCommit ? c.pendingCommit : '';
  if (!mayRestart({ auto: c.autoInstall, pending, live: c.goesLive, inUse: c.inUseAsLooseFiles, tried, quiet: quietFor(), hidden: document.hidden,
    local: /^(localhost|127\.0\.0\.1|\[::1\])$/.test(location.hostname) && !document.documentElement.classList.contains('android'),
    game: gameMounted() || document.documentElement.classList.contains('in-game'), room: !!guest.lobby,
    editing: /^#\/?(lab|online|game|watch|practice|import)/.test(location.hash), dialog: !!document.querySelector('dialog[open], .modal, [aria-modal="true"], .mb') })) return false;
  // one try for each update, never a loop: remembered as it really starts (not when a test turns out to be running)
  return restart(c.pendingNewCards || c.pendingCards || 0, () => { try { localStorage.setItem(TRIED, pending); return true; } catch { return false; } });
}

/** After the page came back: says what happened, once. */
export function cardsCameIn(n) { try { sessionStorage.setItem(DONE, String(n)); } catch { /* not said then */ } }
export function sayCardsIn(toast) {
  let n = 0;
  try { n = Number(sessionStorage.getItem(DONE)) || 0; sessionStorage.removeItem(DONE); } catch { return; }
  if (n) toast(`${n} new ${n === 1 ? 'card is' : 'cards are'} in.`, 'good', 6000);
}

/** 0.7.5: cards that went in while the app is open: said once in each window's life, never for ones from before it opened. */
let live;
export function sayLive(cards, toast) {
  const c = (cards && cards.live) || {}, before = live;
  live = c.at || '';
  if (before === undefined || !live || live === before) return;
  const n = c.newCards || 0;
  if (n) toast(`${n} new ${n === 1 ? 'card is' : 'cards are'} in.`, 'good', 6000);
}

export function watchUse() {
  used();
  for (const e of ['pointerdown', 'pointermove', 'keydown', 'wheel', 'touchstart']) addEventListener(e, used, { capture: true, passive: true });
}
