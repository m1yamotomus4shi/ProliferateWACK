#!/usr/bin/env python3
"""Proliferate fork: the rules engine's own messages, English<tab>translated -> assets/lang/<xx>/engine.bin (see cards.py)."""
import gzip, pathlib, re, sys
LANG = sys.argv[1] if len(sys.argv) > 1 else 'es'
ROOT = pathlib.Path(__file__).resolve().parents[2]
RES = ROOT / 'engine/forge/forge-gui/res/languages'


def read(f):
    d = {}
    for line in (RES / f).read_text(encoding='utf-8').splitlines():
        if '=' in line and not line.startswith('#'):
            k, v = line.split('=', 1)
            d[k.strip()] = v.strip()
    return d


def text(s):
    s = s.replace("''", "'")
    return re.sub(r'\{(\d)\}', lambda m: f'%{int(m[1]) + 1}', s)


en, es = read('en-US.properties'), read({'es': 'es-ES'}[LANG] + '.properties')
out = {}
for k, v in en.items():
    t = es.get(k)
    if not t or t == v or '%s' in v or '%d' in v or '%n' in v or '<' in v or '\\n' in v or '\t' in v or len(v) > 300 or re.search(r'%\w*[a-z]', v):
        continue
    a, b = text(v), text(t)
    words = re.findall(r'[A-Za-z]{2,}', re.sub(r'%\d', ' ', a))
    if sorted(set(re.findall(r'%\d', a))) != sorted(set(re.findall(r'%\d', b))) or not words:
        continue
    if '%' in a and len(words) < 2:      # "{0} and {1}" would fit everything
        continue
    if '%' not in a and len(words) < 2 and not k.startswith('lbl'):
        continue
    out.setdefault(a, b)
f = ROOT / 'bridge/web/app/assets/lang' / LANG / 'engine.bin'
f.write_bytes(gzip.compress('\n'.join(f'{a}\t{b}' for a, b in out.items()).encode(), 9, mtime=0))
print(len(out), 'messages', f.stat().st_size // 1024, 'KB')
