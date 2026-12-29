# Nenuco The Gathering

**Commander with your friends, on PC and Android.** Send a game code, they type it in, and you play. No account, no server,
no router settings. Or play against AI opponents and test your decks.

![Home on the PC](docs/readme/home.png)

| | |
|---|---|
| ![A game against the AI](docs/readme/table.png) | ![The same app on a phone](docs/readme/phone.png) |

**[Download the latest version](https://github.com/m1yamotomus4shi/ProliferateWACK/releases/latest)** ·
[What's new](docs/release-notes) · [Report a problem](https://github.com/m1yamotomus4shi/ProliferateWACK/issues)

> **This is a modified version** of [Proliferate](https://github.com/cmiles7888/Proliferate) by Smiles, changed since
> December 23, 2026. It is **not the original project and not supported by its author**. The rules and the AI are
> [Forge](https://github.com/Card-Forge/forge).
>
> A free, unofficial fan project. It is not approved or endorsed by Wizards of the Coast.
> Portions of the materials used are property of Wizards of the Coast. ©Wizards of the Coast LLC.

Until version 0.8.2 this app was called Proliferate WACK. Your files keep their place, so some folders and `Proliferate.exe` keep the old name.

## What we changed

**Playing with friends**

- **Game codes.** Type the host's code and you're in: no UPnP, no port forwarding, no router settings, for PCs and phones alike.
  The game goes through this project's server on Cloudflare, encrypted between the players.
- **Friends list.** Swap friend codes, see who is online and invite with one press, or let anyone ask to join your table.
- **Nobody ruins the game by leaving.** A friend who drops out keeps their seat; the AI can play for them until they're back.
- **Continue a game** after the host's app closed, and open your last room again.
- **Change your deck in the lobby**, set a bracket for the table, and chat, also during the game.
- **Music together.** Add YouTube songs or playlists and everyone who listens hears the same moment.
- **Ping a card** with the middle mouse button (or G), so everyone sees which one you mean.
- **Rooms that adapt.** Add or remove AIs while the room is open; a friend can take an AI's seat.
- **Just watch.** Spectators see the game and ping cards, and never see a hand.

**At the table**

- **Your own sleeves, playmats and foils.** Everyone at the table sees them.
- **Change the art of any card** to another printing, foils and special versions included, or **convert it to a proxy** with your own picture.
- **Talk with the AIs.** Ask for a truce or plan an attack together, and `/whisper` so nobody else reads it.
- **You feel the hits:** the screen shakes and cracks when you take damage.
- **A 3D coin** when a card flips one, like Okaun, Eye of Chaos.
- **Hold Alt** for a close-up of a card. The box beside it explains words like "populate".
- **Clearer attacks:** see who attacks whom, and choose it with fewer clicks.

**Decks and cards**

- **Deck Builder.** Pick a commander and build a deck around it, step by step, by theme, bracket, budget and the cards you own.
- **My Collection.** Add or import the cards you own and see what your decks still need.

**The app**

- **English and Spanish.** The whole app and more than 30,000 cards in Latin American Spanish. Each player picks their own language
  (top right on the home screen), also at the same table.
- **An Android app**, with your PC's decks copied over by a code.
- **New cards by themselves**, every few hours, while the app is open and without a restart. The app also looks for its own new
  versions once a day. One press on **Install** updates it, in the same window, and removes the old version.
- **The newest Forge engine** and its cards.
- **Themes**, such as Royal Keep, War Camp and Frozen Citadel, and your own profile picture.

## Download

Everything is on the [Releases](https://github.com/m1yamotomus4shi/ProliferateWACK/releases/latest) page. Everyone at a table needs the same version.

| You have | Get | Then |
|---|---|---|
| **Windows 10/11**, 64-bit | the `.exe` | Run it. |
| **Windows**, without installing | the `-portable.zip` | Extract it into a folder of its own (not `C:\Program Files`) and run `Proliferate.exe`. |
| **Android 8 or newer** (from version 0.7.0) | the `.apk` | Open it on the phone and allow your browser or file app to install it. |

**Windows may warn you**, because the app is not code-signed: press **More info > Run anyway**. **Android may warn you**,
because the app is not from the Play Store. Only download it from the Releases page above.

The PC and the phone have the same version number but **update separately**: a PC is only offered the Windows app, a phone
only the Android app. Android always asks you before it installs one.

On a PC it needs no Java and uses Microsoft Edge or Google Chrome for its window; 8 GB of RAM is recommended. Your decks and
results are in `Documents\Proliferate`, the logs in `home\logs` in the app folder or `%LOCALAPPDATA%\Proliferate\logs`.
There is no Mac version, and this version is not in the Microsoft Store.

## Playing with friends

1. **Host:** open **Play with friends > Host a game**, pick your deck, open the room and copy the game code.
2. **Friends:** open **Play with friends > Join a game**, paste the code and press **Join**.
3. Everyone picks a deck and readies up, then the host starts.

The host's device runs the game. If the host's app closes, open it again and press **Continue**: the game goes on from the
start of that turn. If this project's server can't be reached, the players connect directly instead; some networks block
that, and a TURN server (host only, **Connection help**) or [Tailscale](https://tailscale.com) gets around it. More: [docs/MULTIPLAYER.md](docs/MULTIPLAYER.md).

**Your decks on your phone:** on the PC, open **Deck Library > Copy to phone**. On the phone, open **Copy from PC** and
type the code.

## Also in the app

- Play against up to three AI opponents: Commander, Brawl, Oathbreaker, Planechase, Archenemy, Team and constructed.
- **Deck Lab:** import a list (Moxfield, Archidekt, MTGO, Arena or plain names), check it, estimate its bracket and run
  hundreds of AI games.
- My Collection and the Deck Builder come from the original Proliferate 0.3.8.
- Player guide, written for the original app: [docs/PROLIFERATE-GUIDE.md](docs/PROLIFERATE-GUIDE.md).

## Privacy

No account, analytics or tracking. The app connects to Scryfall (card images and prices), GitHub (app and card updates)
and Commander Spellbook (only with online deck insights on). When you play with friends:

- **This project's server on Cloudflare** passes the game between the host and the friends. It is encrypted between the players'
  apps: the server can't read or change it, and stores nothing of it. Host and friends don't learn each other's IP address.
- **If that server can't be reached**, friends with a game code connect directly: **ntfy.sh** passes the connection details, encrypted
  with the game code, **Google and Cloudflare STUN servers** tell each device its own public address, and host and friends can learn
  each other's IP address. The host's app asks ntfy.sh for this whenever a room is open. Players from the open list never connect this way.
- **YouTube** is contacted only by players who press **Listen along** or add a song. Then
  [YouTube's Terms of Service](https://www.youtube.com/t/terms) and [Google's Privacy Policy](https://policies.google.com/privacy) apply.
- **A TURN server** carries the (encrypted) connection only if the host entered one under **Connection settings**.
- **The friends list** (only if you open the Friends page) uses the same server. While
  you are connected it knows your name, your friend code, your friends' and blocked codes and your open table; it stores nothing.
- Only share game codes with people you trust.

Everything it sends, and the Android app's permissions: [PRIVACY.md](PRIVACY.md). Security: [SECURITY.md](SECURITY.md).

## Credits

- **Original Proliferate by Smiles.** Copyright (C) 2026 Smiles; credits and the attribution term in [NOTICE.md](NOTICE.md).
- [Forge](https://github.com/Card-Forge/forge) and its contributors: the rules engine and AI (GPL-3.0).
- **RageOfAbyss:** ideas and findings for smarter AI opponents.
- **Tyler Domingue:** the original bridge between Forge and a web table, Copyright (C) 2026, GPL-3.0-or-later.
- [webrtc-java](https://github.com/devopvoid/webrtc-java) (Apache-2.0), [WebRTC for Android](https://github.com/webrtc-sdk/android)
  and WebRTC (BSD-3): direct connections. [ntfy](https://ntfy.sh) introduces the players.
- **Spanish card database:** the Forge project's Spanish translation files and their translators (GPL-3.0). The official card texts
  are ©Wizards of the Coast.
- [Scryfall](https://scryfall.com) (card images in English and Spanish, card data, prices) and
  [Commander Spellbook](https://commanderspellbook.com) (combos).
- Sound effects: CC0 recordings ([tools/audio/SOURCES.md](tools/audio/SOURCES.md)).
- Other libraries: [tools/release/THIRD-PARTY-NOTICES.txt](tools/release/THIRD-PARTY-NOTICES.txt).

## License

GPL-3.0-or-later (see [LICENSE](LICENSE)). The source for each release is at its tag; the Forge engine is fetched at
the commit in `engine/FORGE_COMMIT`. One additional term (GPL section 7(b), in [NOTICE.md](NOTICE.md)): copies and
modified versions keep the attribution "Original Proliferate by Smiles".

## For developers

Architecture: **Forge** (open-source rules engine) -> thin **bridge server** (`bridge/`) -> the app's web pages (`bridge/web/app/`).
Needs only Temurin JDK 17 and Git. Step by step for Windows: [docs/PC-SETUP.md](docs/PC-SETUP.md).

```
java bridge/Launcher.java setup     # one time: Maven + Forge (the commit in engine/FORGE_COMMIT) + engine/patches + build
java bridge/Launcher.java app       # the app, from the source
java bridge/Launcher.java test      # all Java tests
node bridge/test/web/run.mjs        # the checks of the web pages
```

| What | Where |
|---|---|
| Our changes to Forge | [engine/patches/README.md](engine/patches/README.md) |
| The app's HTTP routes, the live game protocol | [docs/APP-API.md](docs/APP-API.md), [docs/PROTOCOL.md](docs/PROTOCOL.md) |
| Playing with friends | [docs/MULTIPLAYER.md](docs/MULTIPLAYER.md) |
| Android | [docs/ANDROID-PLAN.md](docs/ANDROID-PLAN.md) |
| Fixing a Spanish text, adding a language | [tools/lang/README.md](tools/lang/README.md) |
| Making a release | [docs/GITHUB-SETUP.md](docs/GITHUB-SETUP.md) |

The original project's design notes, test reports and website were removed in 0.7.5; they are in the Git history and in the
[original repository](https://github.com/cmiles7888/Proliferate).
