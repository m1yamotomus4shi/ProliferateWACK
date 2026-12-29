// Nenuco's meeting point for Cloudflare Workers: the front door. GPL-3.0-or-later (see bridge/LICENSE).
// Made from Proliferate's worker.js, Copyright (C) 2026 Smiles; see NOTICE.md.
//
//   GET /friends   WebSocket of an app: friends list, invites, open tables (friends.js)
//   GET /table     WebSocket of a host or a friend: a game, encrypted between the players (tables.js)
//   GET /health    "ok"
import { address } from './address.js';
export { Hub } from './hub.js';

const text = (status, t) => new Response(t + '\n', { status, headers: { 'Content-Type': 'text/plain; charset=utf-8', 'Cache-Control': 'no-store' } });

export default {
  async fetch(request, env) {
    if (request.method !== 'GET') return text(405, 'method not allowed');
    const path = new URL(request.url).pathname;
    if (path === '/health') return text(200, 'ok');
    if (path === '/') return text(200, 'Nenuco The Gathering: the meeting point for friends and games. There is nothing to see here; open Play with friends in the app.');
    if (path !== '/friends' && path !== '/table') return text(404, 'not found');
    if ((request.headers.get('Upgrade') || '').toLowerCase() !== 'websocket') return text(400, 'WebSocket only');   // (refused here: costs nothing more)
    const to = new Request(request);
    to.headers.set('x-meeting-ip', address(request.headers, env.CLIENT_IP_HEADER));   // (always written here: an app can't choose it)
    try { return await env.HUB.getByName('hub', { locationHint: env.LOCATION || undefined }).fetch(to); }
    catch { return text(503, 'The meeting point is too busy right now. Game codes work as always.'); }   // (the free plan's requests of the day are used up)
  },
};
