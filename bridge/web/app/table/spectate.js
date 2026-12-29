// Proliferate fork: watching a friends' game (a spectator). GPL-3.0-or-later; see NOTICE.md.
// The server sends a spectator every board, never a hand or a question, and takes only pings from them (Onlookers,
// WebSocketServer.watch). The table is drawn from the host's side, with everybody's name instead of "You"; in place of the
// decision area there is who the game waits for, how to ping, and Leave. ctx.watching (watch.js: nothing here is yours) is
// on too; ctx.you is the name the texts call "You": nobody's here.
import { el, esc, icon, outHow, drawText, appDialogOpen } from './util.js';
import { device } from '../common/device.js';

const LETS = new Set(['join', 'resend', 'ping', 'lookup']);

export function createSpectate(ctx, { root, signal, exit }) {
  const $ = s => root.querySelector(s);
  let on = false, cap = null;
  Object.defineProperty(ctx, 'you', { get: () => (on ? null : ctx.me) });

  function begin() {
    if (on) return;
    on = ctx.spectating = ctx.watching = true;
    root.classList.add('tw-watching', 'tw-spectating');
    cap = el('div', 'tw-wcap');
    cap.setAttribute('role', 'status'); cap.setAttribute('aria-live', 'polite');
    const bar = el('div', 'tw-watchbar', `<div class="tw-wrow"><button class="tw-btn tw-wleave" title="Back to the room. You can come back to the game from there">${icon('exit')}<span>Leave</span></button></div>`);
    $('.tw-actions').append(cap, bar);
    bar.querySelector('.tw-wleave').onclick = () => exit('#/online');
    draw();
  }
  function draw() {
    if (!on) return;
    const s = ctx.state, p = s?.priorityPlayer, touch = device.touch || root.classList.contains('tw-touch');
    const line = ctx.gameIsOver ? 'Game over' : !s ? 'Connecting…' : ctx.paused ? ctx.pausedText?.() || 'Paused' : p ? `${p} is thinking…` : 'Waiting…';
    const html = `<div class="tw-wcap-h">${icon('eye')}<span>You're watching</span></div><div class="tw-wcap-line">${esc(line)}</div>
      <div class="tw-wcap-line tw-spec-how">${touch ? 'Ping, then a card: everyone looks at it.' : 'Point at a card and press G: everyone looks at it.'}</div>`;
    if (cap._html !== html) { cap._html = html; cap.innerHTML = html; }
  }
  /** The hand at the bottom: as many backs as that player holds (their cards only when the game shows them to everyone). */
  function hand(p) {
    const n = Math.min(p.handSize ?? 0, 30), box = el('div', 'tw-spec-hand');
    box.title = `${p.name}: ${p.handSize ?? 0} cards in hand`;
    box._n = n;
    box.style.setProperty('--n', Math.max(1, n));
    box.innerHTML = '<i></i>'.repeat(n);
    const was = $('.tw-hand > .tw-spec-hand');
    return was && was._n === n && was.title === box.title ? was : box;
  }

  function gameOver(m, over) {
    if (!on || !over) return;
    const names = (m.state?.players || ctx.state?.players || []).map(p => p.name), n = Math.max(1, names.length), turns = m.turns ?? ctx.state?.turn ?? 0;
    const team = Array.isArray(m.winners) && m.winners.length > 1, winner = team ? m.winners.join(' & ') : m.winner || m.winners?.[0];
    over.innerHTML = `<div class="tw-over-box tw-wover">
      <div class="tw-over-icon">${icon(m.draw || !winner ? 'shield' : 'crown')}</div>
      <h2>${esc(m.stuck ? 'The game was stopped' : m.draw || !winner ? (m.turnCapReached ? 'Turn limit reached' : 'Draw') : `${winner} ${team ? 'win' : 'wins'}`)}</h2>
      <p class="tw-dim">${m.draw ? esc(drawText(m)) : m.wonBy ? `${esc(winner)} won the game with ${esc(m.wonBy)}.` : ''}</p>
      <div class="tw-over-stats">
        <div title="Rounds: every player took a turn"><b>${turns ? Math.ceil(turns / n) : '?'}</b><span>Rounds</span></div>
        <div title="Turns of the game, all players"><b>${turns || '?'}</b><span>Turns</span></div>
        <div><b>${n}</b><span>Players</span></div>
      </div>
      ${(m.eliminated || []).length ? `<h4 class="tw-over-elim-h">Out of the game, in order</h4><ul class="tw-over-elim">${m.eliminated.map(e => `<li><b>${esc(e.player)}</b> — ${esc(outHow(e, null))}${e.turn ? `, turn ${e.turn}` : ''}</li>`).join('')}</ul>` : ''}
      <div class="tw-over-btns"><button class="tw-btn tw-over-board">${icon('eye')} View board</button><button class="tw-primary-btn tw-ready tw-over-again">Back to the room</button></div>
    </div>`;
    over.hidden = false;
    const view = over.querySelector('.tw-over-board');
    view.onclick = () => { view.innerHTML = `${icon('eye')} ${over.classList.toggle('tw-peek') ? 'Show result' : 'View board'}`; };
    over.querySelector('.tw-over-again').onclick = () => exit('#/online');
    draw();
  }

  // the keys that answer the game's questions do nothing here (the rest, like L, S, C and G, work)
  addEventListener('keydown', e => {
    if (!on || !root.isConnected || appDialogOpen() || ctx.windowOpen?.() || e.target.closest?.('input, textarea, select, button, a')) return;
    if (/^[ehrzmpw0-9]$/i.test(e.key) && !e.ctrlKey && !e.metaKey || e.key === ' ' || e.key === 'Enter') { e.preventDefault(); e.stopPropagation(); }
  }, { capture: true, signal });
  root.addEventListener('click', e => {
    if (!on || !e.target.closest?.('.tw-b-exit')) return;
    e.stopPropagation(); e.preventDefault();
    exit('#/online');
  }, { capture: true, signal });

  return { begin, draw, hand, gameOver, active: () => on,
    /** May this message leave this window? (The host drops the rest anyway.) */
    lets: m => !on || LETS.has(m?.type) || m?.type === 'chat' && !!m.log };
}
