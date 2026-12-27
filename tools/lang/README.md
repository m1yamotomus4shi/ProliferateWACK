# The app in another language

Everything inside the app stays English: the rules engine's questions, the code that reads them, and what one player's app sends to
another. `bridge/web/app/common/lang.js` changes the words as they land on a player's own screen, so everybody at a table has their
own language and no button depends on a translation. What has no translation stays English.

| File in `bridge/web/app/assets/lang/es/` | What | Made by |
|---|---|---|
| `app.txt` | the app's own words, `English<tab>Spanish` | by hand: **edit this one** |
| `style.css` | words that are in the style sheets (`content:`) | by hand |
| `names.bin`, `00.bin` to `47.bin` | card names, type lines and rules text (gzip) | `python3 tools/lang/cards.py es`, from Forge's own translations |
| `engine.bin` | the rules engine's messages (gzip) | `python3 tools/lang/engine.py` |

(`.bin`, not `.gz`: Android's build unpacks files called `.gz`.) Run `cards.py` and `engine.py` again after the engine was refreshed.
`subtypes.txt` has the creature types no card shows alone. `phrases.py` prints the last part of `app.txt` ("another target creature you control").

## Fixing or adding a text

Find the English text in `app.txt` and change what is after the tab.

- `%1`, `%2` stand for a name, a number or another known text. The Spanish side may use them in another order.
- `<1>…</1>` is the first piece of markup in the sentence (bold, a link), `<2/>` one without words (a button, a picture). Keep the same ones.
- `Draw@@.tw-rail` is the word in that part of the page only (a CSS selector).
- The first line with a text wins. Lines that start with `#` are notes.

Names people type and chat messages have `translate="no"` in the page. A page's code that compares what is on the screen with an English
text needs `tr('…')` around it.

`node bridge/test/web/run.mjs` checks the file (`lang.check.mjs`). In the browser's console `__lang.missing` lists what stayed English.
`collect.mjs` and `collect_java.py` list every text of the pages and of the Java side.

Neutral Latin American Spanish: "tú", and the official words of the game (hechizo, conjuro, instantáneo, girar, enderezar, mazo, ficha).
The format is "Commander", the card is "el comandante".

A new language: a folder beside `es`, a line in `LANGS` and `pick` in `lang.js`, and its name in `cards.py`.
