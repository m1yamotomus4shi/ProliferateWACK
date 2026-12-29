// A deck chosen before the room answers goes out once it does, and once only (common/lobby.js). GPL-3.0-or-later; see NOTICE.md.
import fs from 'node:fs'; import path from 'node:path';
export default async ({ eq, root }) => {
  const src = fs.readFileSync(path.join(root, 'bridge/web/app/common/lobby.js'), 'utf8').replace(/\r/g, '');
  const from = src.indexOf('export function connectLobby'), to = src.indexOf('\n}\n', from);
  eq('the lobby link is found', from > 0 && to > from, true);
  const links = [];
  class Socket { constructor() { this.readyState = 0; this.sent = []; links.push(this); } send(t) { this.sent.push(JSON.parse(t)); } close() { this.readyState = 3; } }
  const timers = [], none = () => {};
  const make = new Function('WebSocket', 'setTimeout', 'clearTimeout', 'setInterval', 'clearInterval', 'versionProblem', 'lobbyLook', 'leaveLobby', 'takeLook', 'proxiesFor', 'proxyRoom', 'PROTOCOL', 'window', 'document',
    `${src.slice(from, to + 3).replace('export ', '')}\nreturn connectLobby;`)(Socket, f => timers.push(f), none, () => 0, none, () => '', none, none, none, none, none, 1, { addEventListener: none, removeEventListener: none }, { addEventListener: none, removeEventListener: none, visibilityState: 'visible' });
  const room = make('ws://x', { room: 'R', name: 'Ida' });
  const decks = l => l.sent.filter(m => m.type === 'deck').map(m => m.name), say = (l, m) => l.onmessage({ data: JSON.stringify(m) }), lobby = { type: 'lobby', seats: [] };
  const open = l => { l.readyState = 1; l.onopen(); };
  room.deck({ name: 'A' });
  open(links[0]);
  eq('nothing before the room answers', decks(links[0]), []);
  say(links[0], lobby); say(links[0], lobby);
  eq('then once', decks(links[0]), ['A']);
  // the link drops before the host has checked it: again on the next link
  links[0].readyState = 3; links[0].onclose({ code: 1006 }); timers.pop()();
  open(links[1]); say(links[1], lobby);
  eq('again after a dropped link', decks(links[1]), ['A']);
  say(links[1], { type: 'deckOk', name: 'A' }); say(links[1], lobby);
  room.deck({ name: 'B' });
  eq('another deck goes out at once', decks(links[1]), ['A', 'B']);
  say(links[1], { type: 'deckError', text: 'no' });
  links[1].readyState = 3; links[1].onclose({ code: 1006 }); timers.pop()();
  open(links[2]); say(links[2], lobby);
  eq('an answered deck is not sent again', decks(links[2]), []);
};
