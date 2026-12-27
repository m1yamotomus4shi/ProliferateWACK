#!/usr/bin/env python3
"""Proliferate fork: makes bridge/web/app/assets/lang/<xx>/ from Forge's own card translations (engine/forge, GPL-3.0).

  python3 tools/lang/cards.py es          run again after the engine was refreshed

  names.bin   three parts, split by a line "\\f": English name|translated name; English type line|translated;
             a rules line many cards share|translated
  00.bin...   the cards, by a hash of their English name: name|type|whole text|hash of an English line=translated line|...
             (a line is only paired when both languages have the same number of lines)
common/lang.js reads them. Forge's own file (7.6 MB a language) stays out of the packages.
"""
import collections, gzip, pathlib, re, sys

LANG = sys.argv[1] if len(sys.argv) > 1 else 'es'
FULL = {'es': 'es-ES'}[LANG]
ROOT = pathlib.Path(__file__).resolve().parents[2]
RES = ROOT / 'engine/forge/forge-gui/res'
OUT = ROOT / 'bridge/web/app/assets/lang' / LANG
SHARDS = 48
SUPER = {'Basic', 'Legendary', 'Snow', 'World', 'Ongoing', 'Elite', 'Host'}
KINDS = {'Artifact', 'Battle', 'Conspiracy', 'Creature', 'Dungeon', 'Enchantment', 'Instant', 'Kindred', 'Land', 'Phenomenon', 'Plane',
         'Planeswalker', 'Scheme', 'Sorcery', 'Tribal', 'Vanguard'}


def fnv(s):
    h = 0x811c9dc5
    for b in s.encode('utf-8'):
        h = ((h ^ b) * 0x01000193) & 0xffffffff
    return h


def norm(s):   # the same as normLine in common/lang.js
    s = re.sub(r'\([^()]*\)', ' ', s).replace('\u2019', "'").replace('\u2212', '-').lower()
    return re.sub(r'\s+', ' ', s).strip().rstrip('.')


def type_line(t):
    w = t.split()
    i = next((k for k, x in enumerate(w) if x not in SUPER and x not in KINDS), len(w))
    return ' '.join(w[:i]) + (' — ' + ' '.join(w[i:]) if i < len(w) else '')


def cards():
    for f in sorted((RES / 'cardsfolder').rglob('*.txt')):
        name = types = oracle = None
        for line in f.read_text(encoding='utf-8').splitlines():
            if line.startswith('Name:'):
                name = line[5:].strip()
            elif line.startswith('Types:'):
                types = line[6:].strip()
            elif line.startswith('Oracle:'):
                oracle = line[7:].strip()
            elif line.strip() in ('ALTERNATE', 'SPECIALIZE') or line.startswith('ALTERNATE'):
                if name:
                    yield name, types or '', oracle or ''
                name = types = oracle = None
        if name:
            yield name, types or '', oracle or ''


def gz(path, text):
    path.write_bytes(gzip.compress(text.encode('utf-8'), 9, mtime=0))
    return path.stat().st_size


tr = {}
for line in (RES / 'languages' / f'cardnames-{FULL}.txt').read_text(encoding='utf-8').splitlines():
    p = line.split('|')
    if len(p) == 4:
        tr[p[0]] = p[1:]
names, types, common = {}, collections.defaultdict(collections.Counter), collections.defaultdict(collections.Counter)
shards = [[] for _ in range(SHARDS)]
paired = seen = 0
for name, typ, oracle in cards():
    t = tr.get(name)
    if not t:
        continue
    seen += 1
    es_name, es_type, es_text = (x.strip() for x in t)
    if es_name:
        names[name] = es_name
    if es_type and typ:
        types[type_line(typ)][es_type] += 1
    en, es = [[x.strip() for x in re.split(r'\\n|\n', s) if x.strip()] for s in (oracle, es_text)]
    lines = []
    if en and len(en) == len(es):
        paired += 1
        for a, b in zip(en, es):
            k = norm(a)
            if k:
                common[k][b] += 1
                lines.append((k, b))
    shards[fnv(name) % SHARDS].append((name, typ, es_type, es_text, lines))
flat = {k: c.most_common(1)[0][0] for k, c in types.items()}
for k, v in list(flat.items()):      # "Creature — Elf" says what an Elf is
    a, b = k.split(' — '), v.split(' — ')
    if len(a) == len(b) == 2 and ' ' not in a[1] and k.split()[0] in KINDS and len(a[0].split()) == 1:
        flat.setdefault(a[1], b[1])
for line in (pathlib.Path(__file__).parent / 'subtypes.txt').read_text(encoding='utf-8').splitlines():   # the ones no card has alone
    flat[line.split('|')[0]] = line.split('|')[1]


def spanish_type(typ, es):
    """The card's type line; an old one ("Criatura - Elfo", or without its subtype) is put together anew from today's words."""
    k = typ if ' — ' in typ else type_line(typ)
    if ' — ' not in k or ' — ' in es:
        return es
    a, b = k.split(' — ', 1)
    left = flat.get(a) or es.split(' - ')[0].strip().capitalize()
    words = [flat.get(w, w) for w in reversed(b.split())]
    return f"{left} — {' '.join(w if i == 0 or w == b.split()[len(words) - 1 - i] else w.lower() for i, w in enumerate(words))}"


for k in list(flat):
    if ' — ' in k:
        flat[k] = spanish_type(k, flat[k])
shared = {k: c.most_common(1)[0][0] for k, c in common.items() if sum(c.values()) >= 4 and '|' not in k}
size = gz(OUT / 'names.bin', '\n\f\n'.join('\n'.join(f'{a}|{b}' for a, b in sorted(d.items()))
                                           for d in (names, flat, shared)))
for i, s in enumerate(shards):
    size += gz(OUT / f'{i:02d}.bin', '\n'.join('|'.join([n, spanish_type(en, ty) if ty else '', tx if not ls else ''] + [f'{fnv(k):x}={b}' for k, b in ls])
                                              for n, en, ty, tx, ls in sorted(s)))
print(f'{seen} cards, {len(names)} names, {len(types)} type lines, {len(shared)} shared lines, {paired} cards line by line; {size // 1024} KB')
