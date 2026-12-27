#!/usr/bin/env python3
"""Proliferate fork: the texts the server sends to people, as keys for common/lang.js -> JSON {key: [files]} on stdout."""
import json, pathlib, re
SRC = pathlib.Path(__file__).resolve().parents[2] / 'bridge/src/mtgar/bridge'
TOK = re.compile(r'"((?:[^"\\\n]|\\.)*)"|\'(?:[^\'\\]|\\.)+\'|//[^\n]*|/\*.*?\*/|\s+|.', re.S)
out = {}
for f in sorted(SRC.rglob('*.java')):
    if re.search(r'Test|Bench|Smoke|Compile|Cli\b|Main\b|Launcher', f.name):
        continue
    toks = [(m.group(0), m.group(1)) for m in TOK.finditer(f.read_text(encoding='utf-8')) if not re.match(r'//|/\*|\s', m.group(0))]
    i = 0
    while i < len(toks):
        if toks[i][1] is None:
            i += 1
            continue
        before = ''.join(t[0] for t in toks[max(0, i - 14):i])
        text, j = '', i
        if i and toks[i - 1][0] == '+':
            text = '\ue000'
        while j < len(toks) and toks[j][1] is not None:
            text += json.loads('"' + re.sub(r"\\'", "'", toks[j][1]) + '"') if not re.search(r'\\[0-7sS]', toks[j][1]) else '\ue000'
            j += 1
            if j < len(toks) and toks[j][0] == '+':
                k, d = j + 1, 0
                if k < len(toks) and toks[k][1] is not None:
                    j = k
                    continue
                while k < len(toks):
                    t = toks[k][0]
                    if t in '([{': d += 1
                    elif t in ')]}':
                        if not d: break
                        d -= 1
                    elif not d and t in ',;:?+': break
                    k += 1
                text += '\ue000'
                if k + 1 < len(toks) and toks[k][0] == '+' and toks[k + 1][1] is not None:
                    j = k + 1
                    continue
                if k < len(toks) and toks[k][0] == '+':
                    text += '\ue000'
            break
        i = max(j, i + 1)
        if re.search(r'(compile|println|printf|matches|replaceAll|replaceFirst|startsWith|contains|endsWith|equals|equalsIgnoreCase|indexOf|has|getProperty|getenv|log|warn|debug|header|forName|IllegalStateException|AssertionError)\($', before):
            continue
        n = [0]
        text = re.sub('\ue000+', lambda m: (n.__setitem__(0, n[0] + 1), f'%{n[0]}')[1], text)
        for s in re.split(r'\n', text):
            s = re.sub(r'\s+', ' ', s).strip()
            w = re.findall(r"[A-Za-z][A-Za-z']+", re.sub(r'%\d', ' ', s))
            if n[0] > 9 or len(w) < 2 or ' ' not in s or re.search(r'[$\\{}<>]|\(\?|https?:|/api|&&|=|\bSVar|::|\.java|^--|_|^[a-z]+ [a-z]+$|\| ', s) or not re.search(r"[a-z]{3}", s):
                continue
            out.setdefault(s, set()).add(f.name)
print(json.dumps({k: sorted(v) for k, v in out.items()}))
