// Nenuco: invites, friend requests and who asks to join your table, said on every page (the shell's look at /api/status brings them: Friends.news).
// A short message with one button and a number on the menu; nothing during a game. After an idea and code of Proliferate, Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { post } from './api.js';
import { toast } from './ui.js';
import { gameMounted } from './game.js';

const said = new Set();
let telling = false;

/** p = status.people (undefined while the friends list isn't used). */
export function friendNews(p) {
  const nav = document.querySelector('.nav-item[data-route="online"]'), n = p ? p.invites.length + p.asks.length + p.knocks.length : 0;
  let b = nav?.querySelector('.fr-badge');
  if (!n) b?.remove();
  else if (nav) { if (!b) { b = document.createElement('span'); b.className = 'fr-badge'; nav.append(b); } b.textContent = n; }
  if (!p) return;
  const now = gameMounted();   // friends see "In a game" and don't expect an answer
  if (now !== !!p.playing && !telling) { telling = true; post('/api/online/friends/state', { playing: now }).catch(() => {}).then(() => { telling = false; }); }
  const news = [...p.invites.map(i => ['i' + i.id + ' ' + i.at, `${i.name} invites you to a game`, 'Join', '#/online?invite=' + encodeURIComponent(i.id)]),
    ...p.asks.map(a => ['a' + a.id, `${a.name} wants to be your friend`, 'Look', '#/online?tab=friends']),
    ...p.knocks.map(k => ['k' + k.id, `${k.name} asks to join your table`, 'Look', '#/online']),
    ...(p.letIn ? [['l' + p.letIn, `${p.letIn} lets you in`, 'Go there', '#/online?tab=friends']] : [])];
  const keys = new Set(news.map(x => x[0]));
  for (const k of said) if (!keys.has(k)) said.delete(k);   // (asked again later: said again)
  if (now) return;
  const shown = !!document.querySelector('#frMain, #olFriends [data-list]');   // the page with the list says it itself
  for (const [key, text, label, to] of news) {
    if (said.has(key) || shown && key[0] !== 'a') continue;   // (still open when they leave that page: said then)
    said.add(key);
    if (!shown) toast(text, '', 15000, { label, run: () => { location.hash = to; } });
  }
}
