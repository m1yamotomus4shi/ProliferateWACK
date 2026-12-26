# Proliferate: WACK Version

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

## What we changed

**Playing with friends**

- **Game codes.** Players connect directly to each other, with no UPnP and no port forwarding. PCs and phones play together.
- **Nobody ruins the game by leaving.** A friend who drops out keeps their seat; the AI can play for them until they're back.
- **Continue a game** after the host's app closed, and open your last room again.
- **Change your deck in the lobby**, set a bracket for the table, and chat, also during the game.
- **Music together.** Add YouTube songs or playlists and everyone who listens hears the same moment.
- **Ping a card** with the middle mouse button (or G), so everyone sees which one you mean.

**At the table**

- **Your own sleeves, playmats and foils.** Everyone at the table sees them.
- **You feel the hits:** the screen shakes and cracks when you take damage.
- **A 3D coin** when a card flips one, like Okaun, Eye of Chaos.
- **Hold Alt** for a close-up of a card. The box beside it explains words like "populate".
- **Clearer attacks:** see who attacks whom, and choose it with fewer clicks.

**The app**

- **An Android app**, with your PC's decks copied over by a code.
- **Updates by itself.** The app and its cards look for new versions once a day; the app asks before it installs one.
- **The newest Forge engine** and its cards.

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
start of that turn. Some networks block direct connections; a TURN server (host only, **Connection settings**) or
[Tailscale](https://tailscale.com) gets around that. More: [docs/MULTIPLAYER.md](docs/MULTIPLAYER.md).

**Your decks on your phone:** on the PC, open **Deck Library > Copy to phone**. On the phone, open **Copy from PC** and
type the code.

## Also in the app

- Play against up to three AI opponents: Commander, Brawl, Oathbreaker, Planechase, Archenemy, Team and constructed.
- **Deck Lab:** import a list (Moxfield, Archidekt, MTGO, Arena or plain names), check it, estimate its bracket and run
  hundreds of AI games.
- Player guide, written for the original app: [docs/PROLIFERATE-GUIDE.md](docs/PROLIFERATE-GUIDE.md).

## Privacy

No account, analytics or tracking. The app connects to Scryfall (card images and prices), GitHub (app and card updates)
and Commander Spellbook (only with online deck insights on). When you play with friends:

- **ntfy.sh** passes the connection details between the players, encrypted with the game code.
- **Google and Cloudflare STUN servers** tell each device its own public address.
- **YouTube** is contacted only by players who press **Listen along** or add a song. Then
  [YouTube's Terms of Service](https://www.youtube.com/t/terms) and [Google's Privacy Policy](https://policies.google.com/privacy) apply.
- **A TURN server** carries the (encrypted) connection only if the host entered one under **Connection settings**.
- **The other players** connect to you directly, so host and friends can learn each other's IP address.
  Only share game codes with people you trust.

Everything it sends, and the Android app's permissions: [PRIVACY.md](PRIVACY.md). Security: [SECURITY.md](SECURITY.md).

## Credits

- **Original Proliferate by Smiles.** Copyright (C) 2026 Smiles; credits and the attribution term in [NOTICE.md](NOTICE.md).
- [Forge](https://github.com/Card-Forge/forge) and its contributors: the rules engine and AI (GPL-3.0).
- **RageOfAbyss:** ideas and findings for smarter AI opponents.
- **Tyler Domingue:** the original bridge between Forge and a web table, Copyright (C) 2026, GPL-3.0-or-later.
- [webrtc-java](https://github.com/devopvoid/webrtc-java) (Apache-2.0), [WebRTC for Android](https://github.com/webrtc-sdk/android)
  and WebRTC (BSD-3): direct connections. [ntfy](https://ntfy.sh) introduces the players.
- [Scryfall](https://scryfall.com) (card images and data) and [Commander Spellbook](https://commanderspellbook.com).
- Sound effects: CC0 recordings ([tools/audio/SOURCES.md](tools/audio/SOURCES.md)).
- Other libraries: [tools/release/THIRD-PARTY-NOTICES.txt](tools/release/THIRD-PARTY-NOTICES.txt).

## License

GPL-3.0-or-later (see [LICENSE](LICENSE)). The source for each release is at its tag; the Forge engine is fetched at
the commit in `engine/FORGE_COMMIT`. One additional term (GPL section 7(b), in [NOTICE.md](NOTICE.md)): copies and
modified versions keep the attribution "Original Proliferate by Smiles".

## For developers

Architecture: **Forge** (open-source rules engine) → thin **bridge server** (`bridge/`) → the app's web pages
(`bridge/web/app/`). Android: `docs/ANDROID-PLAN.md`. Releases: `docs/GITHUB-SETUP.md`. Version: `version.txt`. Update
location: `release.properties`. Everything below here is the original project's developer guide.

## Quick start (any OS)
Needs only Temurin JDK 17 and Git. Step-by-step for Windows: **`docs/PC-SETUP.md`**.
```
java bridge/Launcher.java setup     # one time: Maven + Forge (pinned commit d5385c38) + engine/patches + build
java bridge/Launcher.java test      # all Java tests -> "ALL LIVE TESTS PASSED"
java bridge/Launcher.java live --seat1 ws --port 7777          # game server: you (WebSocket) vs Forge AI
java bridge/Launcher.java client --url ws://localhost:7777/ --interactive true   # play it in a terminal
```
Windows double-click versions: `setup.bat`, `test.bat`, `play.bat`, `client.bat`.
The live protocol is in **`docs/PROTOCOL.md`**.

## Deck tester (run your decks through many AI games)
Double-click **`tester.bat`** (or `java bridge/Launcher.java tester --open-window true`): your browser opens
http://localhost:7778/tester (only this PC can reach it). Forge's own AI plays every seat; Forge decides every rule.
The page walks four steps:
1. **Your deck**: paste your list (Moxfield / Archidekt / MTGGoldfish / MTGO / Arena export, or just card names one
   per line), or load one from **`my-decks/`** (text or Forge `.dck`) or a Forge precon to start from. **Check deck**
   marks every line: ✓ known, ✗ not recognized with clickable "did you mean …?" buttons that fix the line. It shows
   the card count, Forge's legality warnings (the deck still plays) and, for Commander, a commander (and partner)
   picker. **Confirm deck** locks it in (**Change deck** unlocks).
2. **Players**: one column per opponent (**+ Add player**, ✕ to remove, up to 3 opponents). Each column: a deck type
   (any random precon, or a random precon with the colors you click, e.g. R or U+G; picked again every game), a
   precon by name (type to search), or a pasted list (same check and did-you-mean). Forge's precon files have no
   archetype info, so deck types are colors only.
3. **Games**: how many. *Advanced*: threads (default 2), round cap (25: a game where each player had 25 turns ends
   as a draw), minutes per game (default 20, then a draw), seed. **Run**: a progress bar with time left.
   *Advanced* also has the four speed-ups, all on by default (untick to get the old, slower behavior):
   **End clear games early**, **Hopeless players concede**, **AI seconds per decision** (2; 0 = Forge's 5) and
   **Batch mode** - see "Deck tester speed" below.
4. **Results**: how your games ended, you vs each opponent deck, the card counter (lands and mana, below), your
   cards, all decks. **Play again** reruns the same setup; **Edit deck** goes back to step 1 with everything kept.

Results go to `results/<date_time>_<deck>/`: `report.html` / `report.md` (readable), `games.csv` (one row per
game: decks per seat, winner, round, how each seat lost), `decks.csv` (per deck: win %, average/median round of wins
and losses, how it lost: combat damage / noncombat damage or life loss / commander damage / poison / decked /
alternate win / timeout-draw), `head-to-head.csv` (your deck vs each opponent deck), `cards.csv` (your spells: games
cast, games seen (opening hand or drawn), win % when cast vs not cast), `mana.csv` and the report's **"Your lands and mana"** section (the card
counter, read from Forge's game state at the end of each of your own turns): average lands and % with N+ lands on
turns 1-8, mana sources (lands + rocks/dorks), % of turns you played a land, missed land drops in turns 1-5, % stuck
on 3 or fewer lands at turn 5, % flooded at turn 8 (7+ lands, at most 1 nonland card in hand), % with all your
colors by turn 3/5, kept opening hand land counts, mulligan rate and count, the turn you first cast your commander,
and cards drawn per game after the opening hand. `summary.json` has everything.

The newest 200 test reports are kept: after each test, older automatic report folders are deleted, oldest first.
A folder you renamed, or added anything to (notes, a screenshot), is never deleted or counted. <!-- R15 lab-verify -->

Without the page: `java bridge/Launcher.java test-deck --deck my-deck.txt --games 20 [--opponents 3]
[--opp1 "The Fantastic Four"] [--opp2 random:R] [--format constructed] [--max-rounds 25] [--threads 4] [--seed 1]
[--early-end true] [--concede true] [--ai-think-seconds 2] [--batch true]`.
Check your lists only: `java bridge/Launcher.java check-my-decks`.
Speed (box, 8 CPUs, 4-player Commander): 2 threads ran 8 games in 118 s (4.1 games/minute); 4 threads ran the same
8 pods in 836 s with two games over 10 minutes, so the default is 2 threads. Some pods are slow even alone (one took
14.5 minutes), hence the 20-minute limit. Same seed = same random deck picks; the games themselves vary run to run.

### Deck tester additions (2026-12-09)
- **Strong AI** (`--strong-ai true`, or the *Strong AI (slower)* box under Advanced): turns on this Forge build's
  lookahead AI ("Flat Monte Carlo", max strength) for every seat, as a normal Forge desktop match does. The tester used
  to create games without it. About 8x slower (1.1 vs 8.8 games/minute, 3-player Commander, 2 threads).
- **Win-rate ranges**: every win rate now comes with a 95% range (Wilson), so you can see how much a result could move
  by chance. 100 games is about +-10 points; compare two decks on the same `--seed` (same random opponents per game)
  with `python tools/compare-runs.py <run A> <run B>`.
- **Commander and draw engine** section (report, page, `summary.json` "yourMana.engine"): per own turn, % of games with
  your commander out / out and untapped / protected (hexproof, shroud, ward, indestructible) and the number of draw
  punishers out; per game, commander activations, casts, times it left the battlefield, life opponents lost to your
  spells and abilities (and which cards did it), and ability uses per card.
- The per-card "win % when cast" columns now say they show correlation, not card strength.
- Forge AI fixes (in `engine/patches/`, see its README, and `docs/TESTER-REVIEW-2026-12-09.md`): draw engines may draw past
  7 cards; "you and target opponent draw" aims at the opponent it hurts; Mind Over Matter untaps your own permanents;
  "tap enchanted creature" no longer taps your own. `AI:RemoveDeck:All` was removed from Freed from the Real,
  Magewright's Stone, Mind Over Matter, Jace's Archivist, Psychosis Crawler, Windfall, Whispering Madness, Dark Deal,
  Vizier of Tumbling Sands, Dualcaster Mage, Riot Control and Timely Ward (Forge's AI ignored those cards completely).
- Tools: `tools/add-card.py` (add or change card scripts), `tools/price-deck.py` (cheapest Scryfall price per card).

### Deck tester speed-ups (`bridge/src/mtgar/bridge/Shortcuts.java`)
Forge still plays every game and decides every rule; these only stop hopeless games sooner or cap thinking time.
- **Early end** (`--early-end true|false`): from round 4, a player P is *clearly winning* when, against every other
  player still in, P has at least twice their life, P's creature power on the battlefield is at least their life, and
  at least twice their creature power. If that holds at the start of every turn for one full round, the game stops and
  P gets a **"likely win (early end)"**: counted in wins but also shown separately everywhere (`ended_early` column and
  `likely win (early end)` result in `games.csv`, `likely_wins_early_end` in `decks.csv`, "of which likely" in the
  report, `gamesEndedEarly` / `yourLikelyWins` in `summary.json`). The others get "behind at early end".
- **Concede** (`--concede true|false`): from round 3, at the start of their own turn a player concedes (Forge's own
  concede) if they control no creatures, hold at most 1 card, have no commander waiting in the command zone, and an
  opponent's creature power on the battlefield is at least their life. Shown as "conceded (no outs)"; `concessions`
  counts them.
- **AI seconds per decision** (`--ai-think-seconds 2`, 0 = Forge default 5): Forge's own AI time limit
  (`Game.AI_TIMEOUT`, the "AI timeout" preference in Forge); Forge's AI logic is unchanged.
- **Batch mode** (`--batch true|false`, alias `--quiet`; `--forge-log file` keeps the messages): Forge's console
  chatter is dropped. Batch games already run without the bridge's view/snapshot tracking (no bridge seats, so no
  `update` messages or final views); the only listeners are the results counters.
Measured on the box (6 games, 4-player Commander, Mutant Menace vs 3 random precons, 2 threads, round cap 15): see
progress.md "Deck tester speed-ups".

## Layout
- `engine/forge/` – shallow clone of https://github.com/Card-Forge/forge (gitignored)
- `engine/decks/` – our test decks (`.dck`): `mono-green.dck`, `mono-red.dck`. Commander precons come straight from
  Forge's `res/quest/commanderprecons/` (e.g. Mutant Menace, The Fantastic Four); see docs/PC-SETUP.md.
- `engine/run-sim.sh` – headless AI-vs-AI game runner
- `engine/sim-game1.log` – full log from the first headless game
- `bridge/` – our GPL-3.0 bridge (Java, plain `javac`): `SnapshotGame` (AI vs AI, JSON per turn),
  `ScriptedGame` + `ScriptedController` (we play seat 1 from JSON moves), `GameJson` (shared JSON shapes),
  `scenarios/` (fixed starting tables + move scripts), scripts `run.sh`, `test.sh`, `demo.sh`, `test-moves.sh`
- `bridge/` live play (step 3): `LiveGame` (starts a game; seats are stdio / WebSocket / AI),
  `BridgeController` (Forge's human controller with priority/attack/block sent as JSON decisions),
  `HeadlessGui` (answers every other Forge question/click prompt as a JSON decision), `Decider` (sends decisions,
  validates replies), `ViewJson` (what one player may see), `WebSocketServer` / `WebSocketClientChannel`,
  `StdioChannel`, `QueueChannel`, `Client` (command-line client), `ScriptPolicy` (scripted client brain);
  tests in `bridge/test/` (`LiveTests`, `RandomPolicy`); `Launcher.java` (cross-platform build/test/run)
- deck tester: `DeckImport` (deck lists), `DeckTester` (batch of AI games), `Report` (stats + files),
  `TesterServer` + `bridge/web/tester.html` (the /tester page), `tester.bat`, `my-decks/`, `results/` (gitignored)
- `docs/PROTOCOL.md` (live JSON protocol), `docs/PC-SETUP.md` (Windows setup)
- `tools/env.sh` – puts JDK 17 + Maven on PATH (`source tools/env.sh`)

## Setup (Linux box)
```sh
# Toolchain (apt mirror was down, so tarballs under tools/)
cd tools
curl -fsSL -o jdk17.tgz "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse"
curl -fsSL -o maven.tgz https://archive.apache.org/dist/maven/maven-3/3.9.9/binaries/apache-maven-3.9.9-bin.tar.gz
tar xzf jdk17.tgz && tar xzf maven.tgz && rm *.tgz
source env.sh            # Temurin 17.0.21, Maven 3.9.9

# Forge, at the pinned commit, with Proliferate's changes (engine/patches) - or simply: java bridge/Launcher.java setup
mkdir -p engine/forge && cd engine/forge
git init -q && git remote add origin https://github.com/Card-Forge/forge.git
git fetch --depth 1 origin "$(cat ../FORGE_COMMIT)" && git checkout -q FETCH_HEAD
cd ../.. && cp -r engine/patches/forge-* engine/forge/ && cd engine/forge
mvn -B -pl forge-gui-desktop -am -DskipTests package     # ~1.5 min on 8 cores
```
Output: `forge-gui-desktop/target/forge-gui-desktop-2.0.17-SNAPSHOT-jar-with-dependencies.jar`

## Run a headless AI-vs-AI game
```sh
engine/run-sim.sh                 # one game, full log
engine/run-sim.sh -n 3 -q         # 3 games, results only
engine/run-sim.sh -s 42           # fixed RNG seed
```
Gotcha: Forge looks for `res/` relative to the working directory (for non-"git" version strings),
so the java process must run with cwd = `engine/forge/forge-gui`. The script does this.
Other `sim` flags: `-m 3` best-of-3, `-c 120` timeout secs, `-a <AIprofile> <AIprofile>`, `-f Commander`.
Forge user data goes to `~/.forge` and `~/.cache/forge`.

## Bridge: live play (every decision through the bridge)
```sh
bridge/test-live.sh                       # Linux box: all Java live tests (same as Launcher test)
bridge/live.sh                            # you on stdin/stdout (JSON lines) vs Forge AI
bridge/live.sh --seat1 ws --port 7777     # WebSocket server, LAN-reachable (0.0.0.0)
bridge/live.sh --seat1 ws --seat2 ws      # two remote players
bridge/live.sh --format commander --players 4 --deck1 "Mutant Menace" --deck2 "The Fantastic Four"  # 4-player pod
bridge/pod-demo.sh                        # scripted 4-player demo -> bridge/out/pod-demo-summary.md
bridge/live.sh --seat1 ws --port 7777 --open-window true   # desktop test window at http://localhost:7777/window (Windows: window.bat)
bridge/test-window.sh                     # clicks through the window in headless Chrome -> bridge/out/desktop-client.png
bridge/client.sh --url ws://localhost:7777/ --script bridge/scenarios/live-demo-client.jsonl
bridge/client.sh --url ws://localhost:7777/ --interactive true
```
The game pauses at each decision of a bridge seat and sends `{"type":"decision", kind, prompt, min, max,
options[{id,label,...}], state, log}`; the client replies `{"choose":[ids]}`. Kinds: priority (any step, either
player's turn: lands, spells, instants, flash, activated abilities), payMana (Auto or click sources), target,
attack, block, select (discard/sacrifice), choose (modes, effects), order (triggers), confirm, mulligan,
number. Each player only sees their own hand. Details: `docs/PROTOCOL.md`.

## Bridge: JSON snapshots of a game
```sh
bridge/run.sh                     # seed 42 -> bridge/out/game.jsonl
bridge/run.sh 7 bridge/out/s7.jsonl
bridge/test.sh                    # plays a game and checks the JSON; prints PASS/FAIL
```
`run.sh` compiles with plain `javac` against the Forge jar (no Maven needed for the bridge) and runs
`mtgar.bridge.SnapshotGame`. Output is JSON Lines (one object per line):
- `{"type":"turnStart","turn":N,"phase":"UNTAP","activePlayer":...,"players":[...]}` at the start of each turn
- `{"type":"gameOver","winner":...,"draw":false,"turns":N,"players":[...]}` at the end

Each player: `name, life, handSize, hand[], battlefield[{name, power, toughness, tapped}], graveyard[]`
(`power`/`toughness` are left out for non-creatures). Snapshots are taken just *before* the untap step,
so the active player's permanents can still show `tapped: true`. Example: `bridge/sample-game-seed42.jsonl`.
Same seed → identical output.

## Bridge: play moves from outside Forge (milestone 1 demo)
```sh
bridge/demo.sh                    # play Forest, cast Llanowar Elves, next turn attack -> JSON lines
bridge/test-moves.sh              # 3 scripted games (demo, blocked attack, illegal moves) -> PASS/FAIL
bridge/demo.sh my-moves.jsonl                       # your own moves file
cat my-moves.jsonl | bridge/demo.sh -               # or from stdin
bridge/demo.sh moves.jsonl bridge/scenarios/block.state out.jsonl   # other starting table
```
Seat 1 ("Bridge") is `ScriptedController`, a subclass of Forge's `PlayerControllerAi`: it overrides only
the priority decision and declaring attackers; everything else (paying mana, blocking, mulligans, targets)
is Forge's AI. Moves, one JSON object per line (`#` lines are comments):
```
{"action":"playLand","card":"Forest"}
{"action":"cast","card":"Llanowar Elves"}
{"action":"pass"}                                   # done for this turn
{"action":"attack","attackers":["Llanowar Elves"]}  # used at our next declare-attackers step
```
- playLand/cast/pass are used only in our own main phase with an empty stack; legality is Forge's
  (same check as Forge's `AvailableActions`: playable + affordable + targetable). Attackers must pass `CombatUtil.canAttack`.
- An illegal move prints `{"type":"error", "error":..., "legalMoves":[...]}` and the script moves on.
- When the script runs out we pass, never attack, and the demo stops the game (`demoEnd` line, no winner).
- The starting table comes from a Forge GameState file (`scenarios/*.state`, Forge's puzzle format),
  applied after mulligans, so runs are repeatable.

Output lines: `start`, `move` (with the table after the move resolved), `error`, `attackResult`
(`attackers, blockers, defenderLifeBefore/After, lifeChange, creaturesDied`), `demoEnd`. Example: `bridge/sample-demo.jsonl`.
