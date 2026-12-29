// Proliferate fork: the room you are in, kept while you look at your decks (or anything else). A friend's connection to the
// room lives here and not on the Play with friends screen, so leaving that screen no longer gives the seat away; and on every
// other screen a bar says which room is open and leads back to it. GPL-3.0-or-later; see NOTICE.md.
import { get } from './api.js';
import { esc, icon } from './ui.js';
import { gameMounted } from './game.js';
import { onlineEnabled } from './features.js';

/** A friend's room: lobby = connectLobby()'s link, state = what views/online.js draws, view = that screen while it is open,
 *  again = "Play another" was pressed: say ready with the same deck. */
export const guest = { lobby: null, state: null, view: null, again: false };
/** The deck this player has in the room: {file, text}, to notice that it was changed meanwhile. */
export const inRoom = { file: '', text: '' };

let bar = null, host = null, timer = 0, asked = 0;
const away = () => !gameMounted() && !/^#\/?(online|game)(?![a-z])/.test(location.hash);

function line() {
  if (guest.lobby && guest.state) {
    const L = guest.state.lobby, s = guest.state.status;
    if (!L) return s === 'reconnecting' ? 'Connecting to your room again…' : 'Connecting to your room…';
    const me = L.seats.find(x => x.you) || {};
    return `<b>You're in ${esc(L.host)}'s room</b> <span>${s === 'reconnecting' ? 'connecting again…' : L.watching ? "you're watching" : me.ready ? 'you said you are ready' : 'you are not ready yet'}</span>`;
  }
  if (host) {
    const friends = host.seats.filter(x => x.kind === 'friend'), ready = friends.filter(x => x.ready).length;
    return `<b>Your room is open</b> <span>${host.started ? 'the game is on' : friends.length ? `${friends.length} joined · ${ready} ready` : 'nobody has joined yet'}</span>`;
  }
  return '';
}

export function paintRoomBar() {
  const text = away() ? line() : '';
  if (!text) { bar?.remove(); bar = null; return; }
  if (!bar) {
    bar = document.createElement('aside');
    bar.className = 'room-bar';
    bar.setAttribute('aria-label', 'Your room');
    bar.innerHTML = `${icon('users', 'sm')}<p></p><a class="btn sm primary" href="#/online">Back to the lobby</a>`;
    document.body.append(bar);
  }
  const p = bar.querySelector('p');
  if (p.dataset.html !== text) { p.dataset.html = text; p.innerHTML = text; }
}

/** Does this app host a room? Asked when the screen changes, and every 3 seconds while one is open. */
async function look() {
  clearTimeout(timer);
  const n = ++asked;
  if (away() && !guest.lobby && !document.hidden && await onlineEnabled().catch(() => false)) {
    let v; try { v = await get('/api/online/lobby'); } catch { v = undefined; }   // no answer: as it was
    if (n !== asked) return;
    if (v !== undefined) host = v && v.hosting ? v : null;
  }
  paintRoomBar();
  if (host) timer = setTimeout(look, 3000);
}

export function startRoomBar() {
  window.addEventListener('hashchange', () => { paintRoomBar(); look(); });
  look();
}
