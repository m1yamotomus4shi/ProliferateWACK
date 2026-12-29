# The meeting point: friends list, invites, open tables, games

A very small program on Cloudflare. It tells friends who is online, passes on friend requests and invites, and keeps the
list of open tables. It also passes games on: the host's app and the friends' apps both connect out to it, so nobody needs
UPnP, an open port or a router setting. The host's app still runs the game.

**It can't read a game.** Everything is encrypted between the players' apps, with keys that never come here
(`bridge/src/mtgar/bridge/Tunnel.java`).

It fits Cloudflare's free plan, which has no bill: past the daily limit (100,000 requests; 20 messages count as one) it
pauses until the next day. A 4-player game with three friends takes about 25 to 40 messages a turn. From 1,500,000 messages a day on no
new game starts here, so that running games and the friends list have the rest (`DAY_MESSAGES` under `vars` changes that).
While it is away, friends with a game code connect directly.

## Put it online (once)

You need a free account at cloudflare.com (no card) and Node.js 22 or newer.

```
cd tools/meeting-cloudflare
npm install
npx wrangler login
npm run deploy
```

`wrangler login` opens your browser; you say yes there. `npm run deploy` ends with an address such as
`https://nenuco.YOUR-NAME.workers.dev`. Open it: it answers with one line of text.

Then write the address into `release.properties`, with `wss` instead of `https`:

```
meeting=wss://nenuco.YOUR-NAME.workers.dev
```

The next build of the app shows the **Friends** page. While the line is empty the page is hidden.

Everybody who installs the app sees the name in this address. Choose the account's workers.dev name with that in mind
(Cloudflare > Workers & Pages > Overview, "Your subdomain").

A change here goes online with `npm run deploy` again; the apps reconnect by themselves. `npx wrangler delete` takes it down.

## What it knows

Nothing about anybody is written to disk, only a count of the day's messages, and there are no request logs. While an app is connected it holds, in memory: the name, the
friend code (made from a key that never leaves the player's PC), the friend and block lists as codes, and the open table.
The internet address is used to stop flooding and is never passed to other players.

Of a game it sees a room number (made from the game code, which can't be worked out from it), who is in the room by address,
and how much is said.

## Limits against misuse

Three rooms and 40 new connections a minute for each address, 12 friends in a room, 12 hours and 1 GB for a room, a share
of the day's messages for each address, and an address that tries 20 wrong rooms waits ten minutes.

## Try it on your own computer

```
npm test                 (24 tests on Cloudflare's own program, Miniflare)
npm run serve            (then start the app with PROLIFERATE_MEETING=ws://127.0.0.1:7874)
```

Made from `tools/relay-cloudflare` of Proliferate 0.3.8, Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
