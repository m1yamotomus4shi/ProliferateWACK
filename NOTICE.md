# Nenuco The Gathering: notice

Nenuco The Gathering is a modified version of Proliferate, a free Commander simulator. Proliferate:
Copyright (C) 2026 Smiles.

Proliferate is free software: you can redistribute it and/or modify it under the terms of the GNU General Public
License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later
version (see `LICENSE`). It comes with no warranty.

## This is a modified version

This is a personal fork of [Proliferate](https://github.com/cmiles7888/Proliferate), changed from 2026-12-23 on to
play online with friends (GPL-3.0 section 5a). It is not the original project and not supported by its author.
It stays under the GPL-3.0-or-later (see `LICENSE`).

## Credits

- **WebRTC for Android** (direct connections in the Android app), BSD-3-Clause, by Google and the WebRTC project; built by
  github.com/webrtc-sdk.
- **webrtc-java** (direct connections between friends), Apache-2.0, by Alex Andres; it contains Google's WebRTC
  (BSD-3-Clause). Downloaded at build time.
- **Proliferate** (the app, its table, Deck Lab, website, logo, icons and music): Smiles. Sound design by Smiles,
  built from CC0 (public domain) recordings by Kenney, Freesound contributors and VSCO 2 CE: `tools/audio/SOURCES.md`.
- **The original bridge between Forge and a web table** (`bridge/`, files marked "mtg-ar bridge"): Copyright (C) 2026
  Tyler Domingue, GPL-3.0-or-later, used and extended with permission. His notices in those files stay as they are.
- **Rules engine and AI:** the Forge project and its contributors (GPL-3.0).
- **Ideas and findings for smarter AI opponents:** RageOfAbyss, from their own GPL-3.0 work on Proliferate's AI (blink cards,
  blocking, overload, land search, attack taxes and more).
- **Fixes for games that broke off or froze, and for changes lost on closing** (0.8.2): taken from Proliferate 0.3.6 to 0.3.8 by Smiles.
- **My Collection and the Deck Builder**: taken from Proliferate 0.3.8 by Smiles, fitted into this version.
- **Friends list, invites and open tables**: the server part and `Friends.java` made from Proliferate 0.3.8 by Smiles, changed to our game codes.
- **The look "The Traveller's Study"** (0.7.1): wood, felt, leather and planks made from CC0 (public domain) photographs by Poly Haven
  (american_walnut_veneer, leather_white, oak_wood_planks); map, parchment, vines and brass drawn for this app. Fonts: Alegreya and Alegreya Sans, by the Alegreya
  Project Authors, SIL Open Font License 1.1 (texts beside the fonts in `bridge/web/app/assets/look`).
- **The themes "Frozen Citadel", "Old Kingdom", "Moonlit Grove", "Ember Forge" and "Star Tower"**: textures made from CC0 (public
  domain) photographs by Poly Haven (bark_willow, blue_metal_plate, castle_brick_07, dark_rock, dark_wooden_planks, forest_leaves_02, japanese_stone_wall, leather_red_02,
  leather_red_03, rock_boulder_cracked, rock_face_03, rock_tile_floor, rusty_metal_02, velour_velvet);
  scenes, frames, ornaments and the profile picture emblems drawn for this app. No art, logo or font of any other game is used. Font of
  "Frozen Citadel": Cinzel, by the Cinzel Project Authors, SIL Open Font License 1.1 (`cinzel-OFL.txt`, beside the others).
- **The app in Spanish** (0.7.5): the app's own texts were translated for this version. **Spanish card database** (names, types and
  rules text of more than 30,000 cards) and the rules engine's messages: the Forge project's Spanish translation files and their
  translators (`cardnames-es-ES.txt`, `es-ES.properties` in `forge-gui/res/languages`, GPL-3.0). The official Spanish card texts are
  (c) Wizards of the Coast LLC.
- **Card pictures**, English and Spanish printings, prices and card data: Scryfall (scryfall.com). Card images are (c) Wizards of the
  Coast LLC. Proliferate is not produced by or endorsed by Scryfall.
- **New and changed cards**: downloaded from the Forge project's public repository (github.com/Card-Forge/forge, GPL-3.0).
- **Combos and bracket estimates** (only with online deck insights on): Commander Spellbook (commanderspellbook.com).
- Bundled libraries and their licences: `tools/release/THIRD-PARTY-NOTICES.txt`.

## Additional term (GNU GPL version 3, section 7(b))

This term applies only to the parts of Proliferate whose copyright is held by Smiles (the files whose notice reads
"Copyright (C) 2026 Smiles", the music in `bridge/web/app/assets/music`, and the logo and icons). It does
not change the licence of Forge or of Tyler Domingue's bridge code.

Anyone who conveys Proliferate, or a work based on it that contains those parts, must preserve this author
attribution:

> Original Proliferate by Smiles

in this NOTICE file and in the Appropriate Legal Notices the program shows to its users (in Proliferate: the Credits
on the About & Help screen). A modified version must also carry a prominent notice that it was changed, and the date
(GPL section 5(a)), and must not present itself as the original.
