# Privacy

Proliferate has **no account, no analytics, no ads and no tracking**. Your decks, results and settings stay on your
computer (`Documents\Proliferate`, and `%LOCALAPPDATA%\Proliferate` for the window profile and update files) or, with the
Android app, inside the app on your phone. This is the policy of **Nenuco The Gathering**, an unofficial modified version.

## When it uses the network

| What | Where it connects | When | What is sent |
|---|---|---|---|
| Card images | `api.scryfall.com`, `cards.scryfall.io` | whenever a card is shown | the card's name or set/number (an ordinary image request) |
| Card prices (Deck Lab) | `api.scryfall.com` | when you ask for prices / upgrade suggestions | the card names of that deck |
| Game Changer list refresh | `api.scryfall.com` | when you press refresh in the bracket view | a fixed search |
| Online deck insights (combos, synergy) | `backend.commanderspellbook.com`, `api.scryfall.com`, `data.scryfall.io` | only when you switch on online insights in the Deck Lab | the deck's card names |
| App updates | `github.com`, `api.github.com`, GitHub's download servers | a check about once a day, a download only when you choose | nothing but the request (version check) |
| App updates (Android) | the same | the same; the phone asks for the Android app only, and Android asks you before it installs it | the same |
| Card updates (PC) | `api.github.com`, `raw.githubusercontent.com` (Forge's public repository) | a check every few hours; new cards install by themselves unless you turn that off in Settings > Card updates | nothing but the requests |
| Play with friends | your friends' computers on your home network, the relay set in Online rooms, or (with "Let friends join over the internet") your friends' computers over the internet | only while you host or join a room | the game, room code, player names you typed, the decks used, and your Proliferate version (so both sides can tell when one needs an update) |
| Games with a game code | a small program of this project on Cloudflare (`workers.dev`) | while you have a room open for friends anywhere, or are in one | everything the players' apps say to each other, encrypted between them: the program can't read it. It sees a room number made from the game code, how much is said, and your internet address (to stop flooding). It keeps none of it, only a count of the day's messages |
| Direct connections with game codes (the backup way) | `ntfy.sh`; STUN servers of Google and Cloudflare; the other players | `ntfy.sh`: when you open a room for friends anywhere; the rest only when a friend can't get through the program above | the connection details, encrypted with the game code; your public internet address (that is what STUN answers) |
| Friends list, invites, open tables (only in versions with a Friends page) | a small program of this project on Cloudflare (`workers.dev`) | from the first time you open the Friends page, while the app is open | your name, your friend code, whether you are in a game, your friends' and blocked friend codes, invites, your open table, and with a request to join your deck's bracket and commander. It is kept in memory while you are connected, never stored; Cloudflare carries the connection and sees your internet address |
| TURN server (optional) | the server the host typed in Connection settings | only when a direct connection fails | the encrypted game traffic between host and friend |
| Copy decks between a PC and a phone | your other device directly; `ntfy.sh` and the STUN servers above to find it | only when you press Copy to phone / Copy from PC | your deck lists, encrypted, only to the device that types the code; `ntfy.sh` sees only unreadable connection details |
| Music together | `www.youtube.com` (a song's title, when you add it), `www.youtube-nocookie.com` (YouTube's player) | only when you add a song or press Listen along | what YouTube receives from any embedded video, including your internet address |
| Links you click (Scryfall, EDHREC, Commander Spellbook, Ko-fi) | your browser opens the site | only when you click | what the site receives from any visit |

**YouTube.** Music together uses YouTube's own player. By using it you agree to the
[YouTube Terms of Service](https://www.youtube.com/t/terms), and the [Google Privacy Policy](https://policies.google.com/privacy)
applies to what YouTube receives. Proliferate itself gets only a video's title and whether it can be played; the queue is kept
in memory until the room closes. YouTube may set cookies in its player and show ads.

**The Android app.** Its permissions: internet and network state (cards, playing with friends), Wi-Fi state and multicast
(finding a game on your Wi-Fi), notifications and a foreground service (keeping an open room connected while another app is
in front), staying awake (the same), vibration (when you're hit), and installing packages (its own updates, each one confirmed by you). It can't read your
files, contacts, location, camera or microphone. If Android's backup is on, your decks, settings and results are part of
your phone's backup in your Google account, like those of other apps; you can turn that off in Android's settings.
Uninstalling the app deletes its data from the phone.

**Friends and open tables.** Your friend code comes from a key made on your computer (`friends` in `%LOCALAPPDATA%\Proliferate`), which never
leaves it. Games with people from the open list always go through the program on Cloudflare, so you and they never learn each other's
internet address. With friends the apps connect directly only when that program can't be reached; then each learns the
other's. A table is only on the list while you switch on **Anyone may ask to join**.

**What the encryption means.** Both sides prove that they know the game code, and every connection gets keys of its own that
are thrown away afterwards. Whoever runs the program could see that two internet addresses play together and how much they
say, but not what. Somebody you gave the game code to can join your room: share it only with people you trust.

**Online rooms and the relay.** Game messages through a relay are not end-to-end encrypted: whoever runs the relay
could read what passes through it, including the deck lists sent in the lobby, the player names and each player's
view of the game (never your files). `wss://` keeps them private on the way, but not from the relay itself. The relay
is the one that comes with Proliferate or the one typed in Play with friends > Online rooms: only type in a relay you
trust. Home-network games stay between your computers.

**Sleeves and playmats.** A picture you choose is drawn anew in a small size on your computer (which drops what a photo
says about where and when it was taken) and kept there. While you are in a room, it goes to the players of that room,
through the host's computer, which keeps it in memory only until the room closes.

**Continue a game.** A game you host is saved on your computer every turn (`friends-game.json`), with your friends' names and decks,
until it is finished, you press **Forget it**, or the next one replaces it. It is not sent anywhere.

**Let friends join over the internet (UPnP).** When you switch it on, Proliferate asks your own router (on your home
network) for your public internet address and to forward one port to your PC while the room is open; nothing else
leaves your home network except your friends' game traffic, which goes straight between their computers and yours
(no relay, no outside service, no "what's my IP" site). Your friends see your public internet address in the invite,
as they would for any direct connection. The address is shown on your screen but not written to the log. The forward
is removed when the room closes or the app quits (otherwise your router drops it within an hour).

The requests carry a plain user agent such as `Proliferate/<version>` and never include personal data. The sites
above have their own privacy policies. Logs (`home\logs\server.log`) stay on your computer unless you attach them to
a bug report.
