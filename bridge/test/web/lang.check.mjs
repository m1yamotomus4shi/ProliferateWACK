// Proliferate fork: the translator (common/lang.js) with the real Spanish words, without a page
import fs from 'node:fs'; import path from 'node:path'; import zlib from 'node:zlib';
export default async ({ eq, page, root }) => {
  const at = path.join(root, 'bridge/web/app/assets/lang/es'), app = fs.readFileSync(path.join(at, 'app.txt'), 'utf8');
  const lines = app.split('\n').filter(l => l && !l.startsWith('#')), bad = [];
  const kept = (s, re) => [...new Set(s.match(re) || [])].sort().join();
  for (const l of lines) {
    const p = l.split('\t'); if (p.length !== 2 || !p[0] || !p[1]) { bad.push(l); continue; }
    const [k, v] = p, en = kept(k, /%\d/g).split(',');
    if (kept(v, /%\d/g).split(',').some(x => x && !en.includes(x)) || kept(k.split('@@')[0], /<\/?\d+\/?>/g) !== kept(v, /<\/?\d+\/?>/g)) bad.push(l);
  }
  eq('every line of app.txt: English, tab, Spanish, the same marks, no slot of its own', bad.slice(0, 5), []);
  const keys = lines.map(l => l.split('\t')[0]); eq('no text twice', keys.filter((k, i) => keys.indexOf(k) !== i).slice(0, 5), []);
  const L = await page('common/lang.js'); L.use('es', { app, names: zlib.gunzipSync(fs.readFileSync(path.join(at, 'names.bin'))).toString('utf8') });
  const all = { 'Sol Ring': 'Anillo solar', 'Your turn': 'Tu turno', 'Turn 5 — Ashling': 'Turno 5 — Ashling', '3 cards': '3 cartas', 'Pay 2 life?': '¿Pagar 2 vidas?',
    'Llanowar Elves, Sol Ring and Command Tower': 'Elfos de Llanowar, Anillo solar y Torre de mando', 'Artifact Creature — Elf Warrior': 'Criatura artefacto — Guerrero elfo',
    '<1>Brannoc</1> attacks <2>You</2> with <3>Sol Ring</3>': '<1>Brannoc</1> ataca a <2>ti</2> con <3>Anillo solar</3>', 'Proliferate: WACK Version': 'Proliferate: WACK Version',
    'Sol Ring - Select target opponent': 'Anillo solar - Elige como objetivo: oponente', 'Opponent 2': 'Oponente 2', 'Nobody ever wrote this sentence': null, 'taps taps': null, 'It taps, Tapped and taps\nanother': null };
  for (const [k, v] of Object.entries(all)) eq(`"${k.slice(0, 40)}"`, L.find(k), v);
  eq('a Spanish deck list', L.englishList('Comandante\n1 Elfos de Llanowar\n\nMazo\n1x Anillo solar (CMM) 217\n4 Sol Ring\n2 Una carta mía'), 'Commander\n1 Llanowar Elves\n\nDeck\n1x Sol Ring (CMM) 217\n4 Sol Ring\n2 Una carta mía');
  eq('search by the Spanish name, accents or not', [L.namesLike('anillo solar', 1), L.namesLike('relampago', 1), L.nameHas('Sol Ring', 'anillo')], [['Sol Ring'], ['Lightning Bolt'], true]);
  // 0.7.5: a list called "said" hid the function that writes a chat line, so every message in a match failed
  eq('the chat in a match can write its lines', [/import \{[^}]*\bchatLine\b/.test(fs.readFileSync(path.join(root, 'bridge/web/app/table/chat.js'), 'utf8')), /\b(const|let|var) chatLine\b/.test(fs.readFileSync(path.join(root, 'bridge/web/app/table/chat.js'), 'utf8'))], [true, false]);
  L.use('en', { app: '', names: '' }); eq('English: as it is', [L.tr('Your turn'), L.englishList('1 Anillo solar')], ['Your turn', '1 Anillo solar']);
};
