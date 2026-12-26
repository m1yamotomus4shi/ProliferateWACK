// Proliferate fork: "Your games": who you played with, the score between you, and every finished game with its decks, winner
// and length. A friend's app files the games it plays in somebody else's room too (views/online.js onResult; ValuePack.friendsGame).
// GPL-3.0-or-later; see NOTICE.md.
import { get } from '../common/api.js';
import { esc, icon, timeAgo } from '../common/ui.js';
import { onlineEnabled } from '../common/features.js';

const RES = { win: 'Won', loss: 'Lost', draw: 'Draw' }, STEP = 50;
const long = ms => { const m = Math.round(ms / 60000); return !ms ? '' : m < 1 ? 'under a minute' : m < 60 ? `${m} min` : `${Math.floor(m / 60)} h ${String(m % 60).padStart(2, '0')} min`; };
const deck = d => String(d || '').replace(/ \[[A-Z0-9]{2,6}\](?: \[\d{4}\])?$/, '');   // a precon's set and year
const n = (c, one, many) => `${c} ${c === 1 ? one : many}`;

export async function render(view) {
  let alive = true, mode = await onlineEnabled() ? 'friends' : 'all', limit = STEP, asked = 0;
  view.classList.add('wide');
  view.innerHTML = `
    <div class="page-head"><div><div class="eyebrow">History</div><h1>Your games</h1><p>Every game you finished on this device, newest first.</p></div>
      ${mode === 'friends' ? `<div class="actions"><div class="seg" role="group" aria-label="Which games"><button type="button" data-mode="friends">With friends</button><button type="button" data-mode="all">All games</button></div></div>` : ''}</div>
    <div id="hsPeople"></div><section class="panel" id="hsGames"></section>`;
  const people = view.querySelector('#hsPeople'), games = view.querySelector('#hsGames');

  const card = f => {
    const rest = f.games - f.you - f.they, name = esc(f.name);
    return `<article class="hs-friend"><h3>${name}</h3>
      <p class="hs-score" aria-label="You won ${f.you}, ${name} won ${f.they}"><span><b>${f.you}</b><small>you</small></span><i>–</i><span><b>${f.they}</b><small>${name}</small></span></p>
      <p class="small dim">${n(f.games, 'game', 'games')} together${rest > 0 ? ` · ${rest} won by somebody else or drawn` : ''}<br>last ${esc(timeAgo(f.lastAt))}</p></article>`;
  };
  const seat = (o, g) => `<span class="hs-seat${o.name === g.winner ? ' won' : ''}">${o.friend ? icon('users', 'sm') : ''}<b>${esc(o.name)}</b> <span class="dim">${esc(deck(o.deck))}</span></span>`;
  const row = g => {
    const when = new Date(g.at), facts = [g.turns ? n(g.turns, 'turn', 'turns') : '', long(g.durationMs), g.formatLabel || (String(g.format).startsWith('constructed') ? 'Constructed' : ''), g.houseRules ? 'House rules' : ''].filter(Boolean);
    return `<li><span class="rg-res ${esc(g.result)}">${RES[g.result] || ''}</span><div class="rg-main">
      <span><b>${esc(deck(g.deck?.name) || 'Your deck')}</b> against ${(g.opponents || []).map(o => seat(o, g)).join(', ')}${(g.allies || []).length ? ` with ${g.allies.map(o => seat(o, g)).join(', ')}` : ''}</span>
      <span class="small dim">${esc(g.how || '')}${facts.length ? ` · ${facts.map(esc).join(' · ')}` : ''}</span></div>
      <time class="small dim" datetime="${when.toISOString()}" title="${esc(when.toLocaleString())}">${esc(timeAgo(g.at))}</time></li>`;
  };

  async function load() {
    const my = ++asked;
    view.querySelectorAll('[data-mode]').forEach(b => b.setAttribute('aria-pressed', String(b.dataset.mode === mode)));
    let r;
    try { r = await get(mode === 'friends' ? `/api/records/friends?limit=${limit}` : `/api/records?limit=${limit}`); } catch (e) { r = { ok: false, error: e.message }; }
    if (!alive || my !== asked) return;
    if (!r || r.ok === false) { people.innerHTML = ''; games.innerHTML = `<p class="dim">${esc(r?.off ? 'Games are not kept on this server.' : r?.error || 'Your games could not be read.')}</p>`; return; }
    const list = r.records || [];
    people.innerHTML = mode === 'friends' && r.friends.length ? `<div class="hs-friends">${r.friends.map(card).join('')}</div>` : '';
    games.innerHTML = list.length ? `<ol class="rg-list hs-list">${list.map(row).join('')}</ol>${r.total > list.length ? '<button type="button" class="btn" data-more>Show more</button>' : ''}`
      : mode === 'friends' ? `<p><b>No games with friends yet.</b></p><p class="dim">When a game with a friend ends, it shows up here with the score between you. Games from before version 0.7.1 don't say who was a friend: you find them under All games.</p><a class="btn primary" href="#/online">${icon('users', 'sm')} Play with friends</a>`
      : '<p class="dim">No finished games yet.</p>';
  }
  view.addEventListener('click', e => {
    const b = e.target.closest('button');
    if (b?.dataset.mode) { mode = b.dataset.mode; limit = STEP; load(); }
    else if (b?.dataset.more != null) { limit += STEP; load(); }
  });
  await load();
  return () => { alive = false; };
}
