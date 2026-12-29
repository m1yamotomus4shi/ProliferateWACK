// Proliferate: the Deck Builder. Three steps: pick a commander, make it yours, your deck. The server builds (docs/APP-API.md "Deck Builder"). Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { get, post, api } from '../common/api.js';
import { esc, icon, glyph, errorNotice, deckTitle } from '../common/ui.js';
import { imageUrls, printingFacts, forget, LOAD_AGAIN } from '../common/images.js';
import { faceArt } from '../common/faceart.js';
import { gameMounted, gameState } from '../common/game.js';
import { openPrintings } from '../common/printings.js';
import { saveDeckFlow } from '../common/decksave.js';
import { loadLobby, saveLobby } from '../common/store.js';
import { insightsOn, insightsAsked, setInsights } from '../common/insights.js';
import { bracketFull, bracketName } from '../common/bracket.js';
import { COLOUR, COLOUR_IS, SLOTS, SIX, ONE_OF, STRENGTH, strengthName, LEVEL, LEVEL_ANY, typesOf, tellCount, JOB, JOB_NAME, STOPS, stopOf, money, front, short, total, countsOf, numbers, stepped, balanced, slotsFor, place, diff, pairsOf,
  deckText, soldAs, tcgCard, tcgList, shopText, CARD_KINGDOM, ckFields, fileName, wordHits, pressed, lowSay } from '../common/builder.js';

/* ---------------------------------------------------------------- words */
const GROUPS = ['Attack', 'Many creatures', 'Life and death', 'Graveyard', 'Spells', 'Control', 'Mana and things', 'Party and tricks'];
const GLINE = { 'Attack': 'Win by fighting', 'Many creatures': 'Fill the table', 'Life and death': 'Gain, drain, sacrifice', 'Graveyard': 'Use what died', 'Spells': 'Magic over monsters', 'Control': 'Decide what others may do', 'Mana and things': 'Lands, objects, engines', 'Party and tricks': 'Something different' };
const BEST12 = ['tokens', 'big', 'lifegain', 'lifedrain', 'reanimator', 'spellslinger', 'control', 'steal', 'counters', 'aristocrats', 'landfall', 'artifacts'];
const BESTT = ['Dragon', 'Vampire', 'Zombie', 'Elf', 'Goblin', 'Angel', 'Demon', 'Dinosaur', 'Merfolk', 'Wizard', 'Knight', 'Pirate', 'Sliver', 'Eldrazi', 'Cat'];
/** Whose picture stands for a kind of deck: a well-known commander that plays it. */
const FACE = { big: 'Ghalta, Primal Hunger', flyers: "Sephara, Sky's Blade", attack: 'Isshin, Two Heavens as One', alone: "Raiyuu, Storm's Edge", voltron: 'Sram, Senior Edificer', auras: 'Pearl-Ear, Imperial Advisor', vehicles: 'Kotori, Pilot Prodigy', counters: 'Bristly Bill, Spine Sower', tempo: "Jill, Shiva's Dominant",
  tokens: 'Mondrak, Glory Dominus', creatures: 'God-Eternal Oketra', walls: 'Betor, Kin to All', legends: 'The Seriema', facedown: 'Vannifar, Evolved Enigma', tribal: 'Omnath, Locus of Rage', lifegain: 'Vito, Thorn of the Dusk Rose', lifedrain: 'Braids, Arisen Nightmare', aristocrats: 'Elas il-Kor, Sadistic Pilgrim', poison: 'Skrelv, Defector Mite',
  reanimator: 'Tergrid, God of Fright', graveyard: 'Six', recursion: 'Sheoldred, Whispering One', discard: 'Inti, Seneschal of the Sun', cycling: 'Gavi, Nest Warden', mill: 'Bruvac the Grandiloquent', gravehate: 'Valgavoth, Terror Eater', spellslinger: 'Birgi, God of Storytelling', burn: 'Solphim, Mayhem Dominus', draw: 'Sheoldred, the Apocalypse',
  tricks: 'Feather, the Redeemed', targets: 'Hinata, Dawn-Crowned', copy: 'Moritte of the Frost', exile: 'Laelia, the Blade Reforged', wheels: 'Nekusar, the Mindrazer', control: 'Talion, the Kindly Lord', stax: 'Grand Arbiter Augustin IV', flash: 'Alela, Cunning Conqueror', handattack: 'Tinybones, Bauble Burglar', steal: 'Don Andres, the Renegade',
  goad: 'Karazikar, the Eye Tyrant', monarch: 'Tamiyo, Upriser Crowned', landfall: 'Tatyova, Benthic Druid', bigmana: 'Kinnan, Bonder Prodigy', treasure: 'Ragavan, Nimble Pilferer', artifacts: 'Emry, Lurker of the Loch', enchantress: "Sythis, Harvest's Hand", energy: 'Satya, Aetherflux Genius', blink: 'Elesh Norn, Mother of Machines', walkers: 'Tekuthal, Inquiry Dominus',
  grouphug: 'Kynaios and Tiro of Meletis', gifts: 'Zedruu the Greathearted', combo: 'Doctor Doom, Unrivaled', cheat: 'Ghalta, Stampede Tyrant', goodstuff: 'Syr Konrad, the Grim' };

/* ---------------------------------------------------------------- what is chosen, kept while the app is open and after a restart */
const S0 = { step: 1, door: 'help', kinds: [], cols: [], level: 0, q: '', kq: '', own: false, page: 0, open: '', kg: 0, tg: '', tq: '', cmd: null, second: null, dir: null, src: 'any', amt: 50, br: 2, fine: false, slots: {}, adj: {}, must: [], never: [], cap: null, gc: true,
  decks: {}, note: '', back: null, shop: {}, vers: [], cur: 0, srcBy: '', group: 'job', show: 'list', pin: null, hover: null, hi: null, cmp: null, add: null, cuts: null, swap: false, keep: [], out: [], prints: {}, undo: [], say: '', saved: false, file: null, base: null, name: '', tick: {}, busy: '' };
const S = structuredClone(S0);
const KEPT = ['step', 'door', 'kinds', 'cols', 'level', 'q', 'own', 'page', 'cmd', 'second', 'dir', 'src', 'srcBy', 'amt', 'br', 'fine', 'slots', 'adj', 'must', 'never', 'cap', 'gc', 'decks', 'vers', 'cur', 'group', 'show', 'keep', 'out', 'prints', 'saved', 'file', 'base', 'name', 'tick'];
const STORE = 'stackwise.builder';   // mirrored to the server's prefs.json like every setting (common/prefsync.js): it outlives the browser's own storage
/** Every card the page has heard of: name -> what the server said about it last. */
const K = new Map();
const FACTS = ['n', 'm', 'v', 'y', 'ci', 'c', 'p', 'pid', 'pile', 'why', 'gc', 'mk', 'at', 'away', 'have', 'free', 'set', 'number', 'finish', 'pair', 'from', 'ps', 'pn', 'bare', 'lv', 'lw'];
let keepTimer = 0;
// 0.3.7: a change is stored within 0.25 s. Every drawing (an answer of the server) began the wait again, and Quit came first
const persist = () => { if (!keepTimer) keepTimer = setTimeout(persistNow, 250); };
function persistNow() {
  clearTimeout(keepTimer); keepTimer = 0;
  const names = new Set([S.cmd, S.second, ...S.must, ...S.never, ...S.keep].filter(Boolean));
  for (const v of S.cmp ? [...S.vers, S.cmp.b] : S.vers) { v.cmd.forEach(n => names.add(n)); for (const n in v.m) names.add(n); }
  const slim = v => ({ ...v, info: Object.fromEntries(Object.entries(v.info).map(([n, x]) => [n, { pile: x.pile, why: x.why }])), stale: true });
  const vers = S.vers.map(slim);
  try { localStorage.setItem(STORE, JSON.stringify({ ...(S.cmp ? { cmp: { ...S.cmp, a: null, b: slim(S.cmp.b) } } : {}), s: Object.fromEntries(KEPT.map(k => [k, k === 'vers' ? vers : S[k]])), k: [...names].map(n => K.get(n)).filter(Boolean).map(c => FACTS.map(f => c[f] ?? 0)) })); } catch { /* full or private: it still lives as long as the app is open */ }
}
try {
  const o = JSON.parse(localStorage.getItem(STORE) || 'null');
  if (o) { for (const c of o.k) K.set(c[0], Object.fromEntries(FACTS.map((f, i) => [f, c[i] === 0 && !['v', 'have', 'free'].includes(f) ? f === 'p' ? null : '' : c[i]]))); for (const k of KEPT) if (o.s[k] !== undefined) S[k] = o.s[k]; if (S.cmd && !K.has(S.cmd) || S.step === 3 && !S.vers.length) Object.assign(S, structuredClone(S0));
    // the page loads itself again once a lost server answers (shell.js): two decks side by side stay on the screen
    else if (o.cmp && S.step === 3 && history.state && history.state.cmp) S.cmp = { ...o.cmp, a: S.vers[S.cur] }; }
} catch { Object.assign(S, structuredClone(S0)); }

/* ---------------------------------------------------------------- the server */
const sleep = ms => new Promise(r => setTimeout(r, ms));
/** One question; waits while the card list is still loading. A "no" in plain words comes back as {ok:false, error}. */
async function ask(route, body) {
  for (;;) {
    const r = await post('/api/builder/' + route, body);
    if (!r.loading) return r;
    await sleep(1000);
  }
}
let coming = false, noPrices = false;   // the price list is on its way / couldn't be fetched
let ready = false, styles = [], types = [], tgroups = [], KIND = {}, prices = 0, priced = true, sum = null, ownDecks = [], hasCards = false, starting = null, startedAt = 0;
function learnStyles(o) {
  styles = o.styles; types = o.types || types; tgroups = o.typeGroups || tgroups; priced = o.prices !== false; prices = o.pricesFrom || 0; coming = !!o.pricesComing; noPrices = !!o.pricesFailed;
  KIND = Object.fromEntries(styles.map(k => [k.id, { id: k.id, n: k.name, j: k.known || '', b: k.says, g: k.group, s: `${k.name} ${k.known || ''} ${k.words || ''}`.toLowerCase() }]));
}
const options = asked => insightsOn() ? post('/api/builder/options', { online: true, ...(asked ? { asked: true } : {}) }) : get('/api/builder/options');
let pricing = false;
/** Prices and popularity (a list from Scryfall, once a day, only with "Online deck insights" on). When a newer list is there, all that is shown is asked again. */
async function getPrices(asked) {
  if (pricing || !insightsOn()) return;
  pricing = true;
  const had = prices;
  try {
    for (let n = 0; n < 90; n++) {
      const o = await options(asked && !n);
      if (!o.styles) { await sleep(1000); continue; }
      learnStyles(o);
      if (!priced) draw();
      if (!coming) break;
      await sleep(1500);
    }
    if (!priced && !coming) noPrices = true;   // nothing came and nothing said why: never leave a yes without an answer
  } catch { noPrices = true; coming = false; } finally { pricing = false; }
  if (prices !== had) { BUILT.clear(); CNT.clear(); seen.clear(); G.key = ''; W.key = ''; if (now()) { now().stale = true; if (ready) refresh(now()); } if (S.step === 2 && ready && view && view.isConnected) { ways(); prepare(); } }
  draw();
}
/** Without a price list: one short reason instead of a sum that isn't there, and the way to the question above the deck. That question alone switches prices on. */
let askPrices = false;
const noPriceWord = () => priced ? '' : coming || pricing ? 'prices are coming' : insightsOn() ? 'no prices right now' : 'prices are off';
const showPrices = () => !priced && !insightsOn() && insightsAsked() && !askPrices ? `<button type="button" class="lnk" data-k="askp" ${act('askprices')}>Switch on</button>` : '';
const priceline = () => priced ? '' : coming || pricing ? `<div class="dbpr" data-k="prices" role="status"><span class="spinner"></span><p>Getting today's card prices. You can go on; they appear by themselves.</p></div>`
  : noPrices && insightsOn() ? `<div class="dbpr" data-k="prices" role="status"><p><b>No card prices right now.</b> The price list couldn't be fetched. Everything else works.</p><button type="button" class="btn sm" ${act('prices', 1)}>Try again</button></div>`
  : insightsAsked() && !askPrices ? '' : `<div class="dbpr" data-k="prices" role="region" aria-label="Card prices"><p><b>Show card prices?</b> <span>They come from Scryfall, once a day, and help the builder pick good cards. The Deck Lab then looks up combos too. Only card names are sent. You can change this in Settings.</span></p><button type="button" class="btn sm primary" ${act('prices', 1)}>Yes, get prices</button><button type="button" class="btn sm ghost" ${act('prices', 0)}>No thanks</button></div>`;
/** The kinds of deck at once; everything else when the builder has read its cards (10 to 15 seconds the first time after a start). */
function start(each) {
  if (ready) return Promise.resolve();
  startedAt ||= Date.now();
  return starting ||= (async () => {
    try {
      for (;;) {
        const o = await options();
        if (o.styles) { const first = !styles.length; learnStyles(o); if (first) each(); }
        if (o.ready) { ready = true; return; }
        await sleep(o.loading ? 300 : 250);
      }
    } finally { starting = null; }
  })();
}
/** One card as the page keeps it. */
function learn(x) {
  const o = K.get(x.name) || { n: x.name };
  if (x.mana != null) { o.m = x.mana.replace(/^\{|\}$/g, '').split(/\}\s*\{/).filter(Boolean); o.y = x.type; o.c = x.colors; o.ci = x.ci; o.pid = x.tcg || 0; o.pair = !!x.pair; o.ps = x.priceSet || ''; o.pn = x.priceNumber || ''; o.bare = !!x.borderless; }
  if (x.level) { o.lv = x.level; o.lw = x.levelWhy || ''; }
  o.v = x.cost;
  if (x.pile && x.pile !== 'commander') o.pile = x.pile;
  if (x.why) o.why = x.why;
  o.gc = !!x.gameChanger;
  if ('price' in x || 'worth' in x) o.p = x.price ?? x.worth ?? null;
  o.away = (x.elsewhere || []).map(n => `"${n}"`).join(' and ');
  const from = x.from || [], mine = from.filter(p => p.place !== 'buy' && p.place !== 'any');
  o.mk = x.mark || (x.owned ? 'yours' : ''); o.from = from.length ? from : ''; o.have = mine.reduce((n, p) => n + p.count, 0); o.free = mine.reduce((n, p) => n + (p.place === 'deck' ? 0 : p.count), 0);
  o.at = mine.map(p => p.place === 'deck' ? p.deckName : p.place === 'binder' ? p.binder : 'loose cards').filter((p, i, a) => a.indexOf(p) === i).join(' and ');
  const p = mine.find(q => q.set);
  o.set = p ? p.set : ''; o.number = p ? p.number || '' : ''; o.finish = p ? p.finish || '' : '';
  K.set(x.name, o);
  return o;
}
const card = n => K.get(n) || { n, m: [], v: 0, y: '', c: '', ci: '', p: null };
const isBasic = c => /^Basic/.test(c.y || ''), isLand = c => c.pile === 'lands' || /\bLand\b/.test((c.y || '').split('//')[0]);

/** The wishes as the server wants them. */
const readDir = d => { const [style, tribe, style2] = (d || '||').split('|'); return { ...(style ? { style } : {}), ...(tribe ? { tribe } : {}), ...(style2 ? { style2 } : {}) }; };
const kindsReq = l => { const t = l.find(k => k.startsWith('t:')), s = l.filter(k => !k.startsWith('t:')); return { ...(t ? { tribe: t.slice(2) } : {}), ...(s[0] ? { style: s[0] } : {}), ...(s[1] ? { style2: s[1] } : {}) }; };
const mineReq = () => hasCards ? { collection: true, decks: ownDecks.filter(d => S.decks[d.id]).map(d => d.id) } : {};
const wish = (slots = true) => ({
  commanders: [S.cmd, S.second].filter(Boolean), bracket: S.br, ...(S.dir ? readDir(S.dir) : kindsReq(S.kinds)),
  ...(S.src === '0' ? { budget: 0 } : S.src === 'few' ? { budget: S.amt } : {}), ...(S.cap != null ? { cap: S.cap } : {}), ...(S.gc ? {} : { gameChangers: false }),
  ...(S.must.length ? { keep: [...S.must] } : {}), ...(S.never.length ? { never: [...S.never] } : {}), ...mineReq(),
  ...(slots && Object.keys(S.slots).length && numsReady() ? { slots: slotsFor(nums().n) } : {}),
});
const keyOf = w => JSON.stringify(w);

/* decks built ahead: so "Build my deck" mostly answers at once, and Advanced shows the real numbers */
const BUILT = new Map();
const PAGEJOB = 'deck-builder-' + Math.random().toString(36).slice(2, 9);   // a newer build stops the older one of THIS page only, never one in another window or on the phone
function built(w) {
  const k = keyOf(w);
  let e = BUILT.get(k);
  if (!e) {
    e = { r: null };
    e.p = ask('build', { ...w, job: PAGEJOB }).then(r => { if (r.stopped) { BUILT.delete(k); return null; } e.r = r; if (r.cards) hear(r); return r; }, x => { BUILT.delete(k); throw x; });
    BUILT.set(k, e);
    if (BUILT.size > 24) BUILT.delete(BUILT.keys().next().value);
  }
  return e;
}
const hear = r => { for (const c of r.cards || []) { learn(c); for (const i of c.instead || []) learn(i); } for (const c of r.commanders || []) learn(c); };

/* ---------------------------------------------------------------- one version of the deck */
let vid = 0;
const infoOf = r => Object.fromEntries(r.cards.map(c => [c.name, { pile: c.pile, why: c.why, inst: (c.instead || []).map(i => i.name) }]));
function version(r, w, old = {}) {
  const st = r.style;
  return { id: ++vid + '-' + Date.now(), v: r.version || 0, ...old, m: Object.fromEntries(r.cards.map(c => [c.name, c.count])), cmd: r.commanders.map(c => c.name), info: infoOf(r),
    dir: { key: [st.id, st.tribe || '', st.also || ''].join('|'), name: st.name, id: st.id, tribe: st.tribe || '', thin: st.thin || '', thinMain: !!st.thinMain }, wins: r.plan.wins, fin: r.plan.finishers, hand: r.plan.openingHand,
    bracket: r.bracket.bracket, reasons: r.bracket.reasons || [], br: S.br, src: S.src, amt: S.amt, changed: r.changed || [], notes: r.notes || [], wish: w, name: old.name || `${r.commanders.map(c => short(c.name)).join(' and ')} ${st.thin ? 'deck' : st.name.replace(/\+1\/\+1 counters/i, 'Counters')}`, stale: false };
}
/** The same cards, asked again: bracket, prices, reasons, what could stand in for each. Quietly, the page stays as it is. */
async function refresh(v) {
  const w = { ...v.wish, ...mineReq(), deck: v.m, name: v.name };
  for (const k of ['cap', 'gameChangers', 'never', 'keep', 'slots', 'version']) delete w[k];
  if (!hasCards) { delete w.collection; delete w.decks; }
  let r;
  try { r = await ask('adjust', w); } catch { return; }
  if (!r.cards || !S.vers.includes(v)) return;
  hear(r);
  const info = infoOf(r);
  if (Object.keys(v.m).some(n => !info[n])) return;   // a card it doesn't know: what is shown stays
  Object.assign(v, { info, bracket: r.bracket.bracket, reasons: r.bracket.reasons || [], fin: r.plan.finishers, stale: false });
  if (now() === v && at === 3) { draw(); }
}
const now = () => S.vers[S.cur];
const pileOf = (n, v = now()) => (v && v.info[n] && v.info[n].pile) || card(n).pile || (isLand(card(n)) ? 'lands' : 'plan');
const whyOf = (n, v = now()) => (v && v.info[n] && v.info[n].why) || card(n).why || '';
const leads = (v = now()) => v ? v.cmd : [S.cmd, S.second].filter(Boolean);

/* ---------------------------------------------------------------- whose card is it: always the same three words */
const ownOf = c => {
  if (isBasic(c)) return { k: 'basic', n: hasCards ? c.have || 0 : 0, free: hasCards ? c.free || 0 : 0, w: 'Basic land', at: hasCards && c.have ? `${c.have} from your cards` : 'any store has them for a few cents' };
  if (hasCards && c.mk === 'yours') return { k: 'yours', w: 'Yours', at: c.at || 'loose cards' };
  if (hasCards && c.mk === 'deck') return { k: 'deck', w: 'In a deck you ticked', at: c.at };
  return { k: 'get', w: 'To buy', at: priceOf(c.n) == null ? noPriceWord() || 'price not known' : 'about ' + money(priceOf(c.n)), away: hasCards && c.away ? `Yours is in ${c.away}, which stays whole.` : '' };
};
const kindOf = id => KIND[id];
const kname = k => k.startsWith('t:') ? (types.find(t => t.id === k.slice(2)) || { name: { Elf: 'Elves', Merfolk: 'Merfolk', Eldrazi: 'Eldrazi' }[k.slice(2)] || k.slice(2) + 's' }).name : KIND[k] ? KIND[k].n : k;
const nums = () => {
  const three = at === 3 && now(), a = three ? countsOf(now().m, pileOf) : (autos() || {}), low = {}, key = p => p === 'plan' || p === 'win' ? 'fun' : p, lead = leads(three ? now() : null).length || 1;
  for (const n of new Set([...S.must, ...(three ? S.keep : [])])) if (!leads(three ? now() : null).includes(n)) { const p = key(pileOf(n, three)); low[p] = (low[p] || 0) + 1; }
  return { ...numbers(a, three ? S.adj : S.slots, low, lead), low, must: Object.values(low).reduce((x, y) => x + y, 0), auto: a };
};
const setSlots = o => { if (at === 3) S.adj = o; else S.slots = o; }, slotsNow = () => at === 3 ? S.adj : S.slots;
/** The builder's own numbers for these wishes: those of the deck it would build. null = not known yet. */
let lastAutos = null;
const autosNow = () => at === 3 || !!BUILT.get(keyOf(wish(false)))?.r?.cards;   // the numbers on the screen are those of the choices as they are now
const autos = () => { if (!S.cmd) return null; const e = BUILT.get(keyOf(wish(false))); if (e && e.r && e.r.cards) { const m = {}, p = {}; for (const c of e.r.cards) { m[c.name] = c.count; p[c.name] = c.pile; } lastAutos = { cmd: S.cmd + S.second, a: countsOf(m, n => p[n]) }; } return lastAutos && lastAutos.cmd === S.cmd + S.second ? lastAutos.a : null; };
const numsReady = () => at === 3 ? !!now() : !!autos();
const fits = () => !S.cmd || !numsReady() || nums().ok;

/* ---------------------------------------------------------------- small pictures of things */
const ic = (n, c = '') => n === 'sliders' ? `<svg class="ico ${c}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M4 7h9M19 7h1M4 17h1M11 17h9"/><circle cx="16" cy="7" r="2.6"/><circle cx="8" cy="17" r="2.6"/></svg>`
  : n === 'cart' ? `<svg class="ico ${c}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 4h2.5l2.2 11h10l2-8H6.4"/><circle cx="9" cy="19.5" r="1.3"/><circle cx="16.5" cy="19.5" r="1.3"/></svg>` : icon(n, c);
const act = (a, v = '') => `data-a="${a}" data-v="${esc(v)}"`;
const phone = () => innerWidth <= 760;
const symb = x => /^[WUBRG2C]\/[WUBRG]/.test(x) ? `<span class="pip hy"><span class="pip ${x[0] === '2' ? 'C' : x[0]}"></span><span class="pip ${x[2]}"></span></span>` : `<span class="pip ${/^[WUBRG]$/.test(x) ? x : /^[WUBRG]\/[WUBRGP]/.test(x) ? x[0] : 'C'}">${esc(x.replace('/P', ''))}</span>`;
const cost = c => c.m && c.m.length ? `<span class="pips ${c.m.length > 4 ? 't' : ''}" title="Costs ${esc(c.m.join(' '))}">${c.m.map(symb).join('')}</span>` : '<span class="pips"></span>';
const dots = ci => `<span class="pips ${(ci || '').length > 4 ? 't' : ''}">${(ci || 'C').split('').map(x => `<span class="pip ${x}" title="${COLOUR[x]}">${x}</span>`).join('')}</span>`;

/* card pictures: a drawn stand-in underneath, the real picture over it as soon as it is there. The version the player owns or chose. */
const PIC = new Map(), asked = new Map();
/* The picture, the price and the link of a card are always the same printing: the one the player chose, else the one they own, else the one the price is for. */
const printOf = n => { const p = S.prints[n] || card(n); return p.set ? { set: p.set, number: p.number || '', finish: p.finish || '' } : null; };
const shown = n => { const p = printOf(n), c = card(n); return p || (c.ps ? { set: c.ps, number: c.pn } : null); };
const THIS = new Map();   // "set|number" -> what the store knows about that printing
const own1 = n => { const p = printOf(n), c = card(n); return p && p.number && !(c.ps && p.set.toLowerCase() === c.ps && String(p.number) === String(c.pn)) ? THIS.get(p.set + '|' + p.number) || {} : null; };
const link = n => { const x = own1(n), p = printOf(n); return !x ? tcgCard(card(n)) : x.pid ? tcgCard({ pid: x.pid }) : tcgCard({ n: front(n) + ' ' + p.set }); };
/** Dollars for the printing on the screen; the server's price when it isn't another one. */
const priceOf = n => { const x = S.prints[n] && own1(n); return x ? (S.prints[n].finish ? x.foil ?? x.usd : x.usd ?? x.foil) ?? card(n).p : card(n).p; };
function wantFacts(names) {
  if (!insightsOn()) return;   // it asks Scryfall for prices: only after a yes to "Show card prices?"
  const l = names.filter(n => { const x = own1(n); return x && x.pid == null && !isBasic(card(n)) && (asked.get('f|' + n) || 0) < Date.now(); });
  if (!l.length) return;
  l.forEach(n => asked.set('f|' + n, Date.now() + 60000));
  printingFacts(l.map(printOf)).then(m => { for (const [k, v] of m) THIS.set(k, v); if (m.size && at === 3) draw(); });
}
const picKey = (n, art) => { const p = shown(n); return (art ? 'art|' : '') + n + '|' + (p && !art ? p.set + '|' + p.number : ''); };
const pic = (n, eager = false) => { const c = card(n), k = picKey(n), u = PIC.get(k); return `<span class="cd ${(own1(n) ? own1(n).borderless : c.bare) ? 'bare ' : ''}${(c.c || '').length > 1 ? 'M' : c.c || (isLand(c) ? 'L' : 'C')}" data-p="${esc(k)}"><span class="cdt"><b>${esc(front(n))}</b><i>${esc(c.y)}</i>${c.why ? `<em>${esc(c.why)}</em>` : ''}</span>${u ? `<img alt="${esc(front(n))}" src="${esc(u)}" ${eager ? '' : 'loading="lazy"'} decoding="async" draggable="false">` : ''}</span>`; };
const art = n => { const u = PIC.get(picKey(n, true)); return u ? `<img alt="" src="${esc(u)}" decoding="async" draggable="false">` : ''; };
const LATER = 9e15, dead = new Map();   // pictures whose address didn't load: key -> how often
function wantPics(names, version = 'normal', prio = 2) {   // prio: 2 = on the screen, 0 = for later
  const isArt = version !== 'normal', l = [];
  for (const n of new Set(names)) {
    const k = picKey(n, isArt);
    if (PIC.has(k)) continue;
    const u = isArt && !dead.has(k) && faceArt(n);   // the faces of the kinds, types and groups: the app knows their addresses
    if (u) { put(k, n, u, true); continue; }
    if (asked.get(k) > Date.now() && !(prio && asked.get(k) === LATER)) continue;   // (one that waits becomes more urgent when it is on the screen)
    asked.set(k, prio ? Infinity : LATER);
    const p = shown(n); l.push({ k, name: n, ...(p && !isArt ? { set: p.set, collectorNumber: p.number } : {}) });
  }
  if (!l.length) return;
  imageUrls(l, (c, u) => { if (u) put(c.k, c.name, u, isArt); else asked.set(c.k, Date.now() + 20000); }, version, prio).catch(() => { /* the drawn cards stay */ });
}
/** The picture of a card is known: into every place that shows it. */
function put(k, name, u, isArt) {
  if (PIC.get(k) === u) return;
  PIC.set(k, u);
  if (isArt) document.querySelectorAll(`.dbk [data-art="${CSS.escape(name)}"]`).forEach(e => { if (!e.firstChild) e.innerHTML = art(name); });
  else document.querySelectorAll(`.dbk .cd[data-p="${CSS.escape(k)}"]`).forEach(e => { if (!e.querySelector('img')) e.insertAdjacentHTML('beforeend', `<img class="in" alt="${esc(front(name))}" src="${esc(u)}" decoding="async" draggable="false">`); });
}
/** An address that doesn't load (moved, or no connection): the quiet stand-in comes back, and the card is looked up again a little later. */
function lost(img) {
  const e = img.closest('.dbk [data-art], .dbk .cd'); if (!e) return;
  const isArt = e.dataset.art != null, k = isArt ? 'art|' + e.dataset.art + '|' : e.dataset.p, name = isArt ? e.dataset.art : k.split('|')[0], bad = img.getAttribute('src');
  img.remove();
  if (PIC.get(k) !== bad) { const u = PIC.get(k); if (u) { PIC.delete(k); put(k, name, u, isArt); } return; }
  PIC.delete(k);
  const n = dead.get(k) || 0; dead.set(k, n + 1);
  if (n > LOAD_AGAIN.length) { asked.set(k, Date.now() + 60000); return; }
  asked.set(k, Date.now() + 120000);
  setTimeout(() => {
    asked.delete(k);
    if (picKey(name, isArt) !== k) return;   // another printing by now
    const p = shown(name); forget({ name, ...(p && !isArt ? { set: p.set, collectorNumber: p.number } : {}) }, isArt ? 'art_crop' : 'normal');
    wantPics([name], isArt ? 'art_crop' : 'normal');
  }, isArt && !n && faceArt(name) ? 0 : LOAD_AGAIN[Math.min(n, LOAD_AGAIN.length - 1)]);
}

/** Done when the pictures of these cards are loaded and can be shown in the same moment (or can't be had). */
async function picsReady(names, prio = 0) {
  wantPics(names, 'normal', prio);
  await Promise.all(names.map(async n => {
    const k = picKey(n);
    for (let i = 0; i < 40 && !PIC.has(k); i++) await sleep(25);
    const u = PIC.get(k); if (!u) return;
    const i = new Image(); i.src = u; try { await i.decode(); } catch { /* the drawn card stays */ }
  }));
}
/** The next page's pictures while the player looks at this one. */
const seen = new Set();
async function ahead(q) {
  const k = JSON.stringify(q); if (seen.has(k)) return; seen.add(k); if (seen.size > 300) seen.clear();
  await sleep(500);
  if (S.step !== 1 || k !== JSON.stringify({ ...listReq(), page: S.page + 1, size: G.per })) { seen.delete(k); return; }
  try { const r = await ask('commanders', q); if (r.commanders) { r.commanders.forEach(learn); picsReady(r.commanders.map(c => c.name)); } } catch { /* later */ }
}
/** While the Deck Builder is open and nothing happens: the pictures of the groups of types and kinds, the first ones first, two at a time. Not on a phone, not beside a game. */
let facesAhead = false;
async function loadFaces(alive) {
  const may = () => !phone() && !document.documentElement.classList.contains('android') && !navigator.connection?.saveData && !(navigator.webdriver && !window.warmBuilderNow);
  if (facesAhead || !may()) return;
  facesAhead = true;
  const kindsOf = g => Object.values(KIND).filter(k => k.g === g).map(k => FACE[k.id]), typeFaces = g => typesOf(g.id, types, t => t.n + (BESTT.includes(t.id) ? 1e4 : 0), 8).big.map(t => t.face);
  const l = [...new Set([...tgroups.map(g => g.face), ...tgroups.slice(0, 2).flatMap(typeFaces), ...kindsOf(GROUPS[0]), ...tgroups.slice(2).flatMap(typeFaces), ...GROUPS.slice(1).flatMap(kindsOf)])].map(n => n && !dead.has('art|' + n + '|') && faceArt(n)).filter(Boolean);
  const one = async () => {
    while (l.length) {
      if (!alive() || !may()) { facesAhead = false; return; }
      if (document.hidden || gameMounted() || [...document.images].some(i => !i.complete && i.loading !== 'lazy')) { await sleep(500); continue; }
      const i = new Image(); i.fetchPriority = 'low';
      await new Promise(r => { i.onload = i.onerror = r; i.src = l.shift(); setTimeout(r, 8000); });
      await sleep(60);
    }
  };
  await sleep(1500);
  if ((await gameState().catch(() => ({ kind: 'running' }))).kind === 'running') { facesAhead = false; return; }
  one(); one();
}
/** While the app stands idle on another page (shell.js): the first page's commanders and their pictures, so that the Deck Builder opens finished. */
export async function warm() {
  if (ready || view) return;
  await start(() => {});
  const r = await ask('commanders', { page: 0, size: 40 });
  if (r.commanders) { r.commanders.forEach(learn); await picsReady(r.commanders.map(c => c.name)); }
}

/* ---------------------------------------------------------------- only what changed is touched: nothing flickers, focus and scroll places stay */
function morph(el, html) { const t = document.createElement('template'); t.innerHTML = html; kids(el, t.content); }
const keyed = e => e.nodeType === 1 && (e.id || e.dataset.k) || '';
function kids(a, b) {
  const by = new Map();
  for (const e of a.children) if (keyed(e)) by.set(keyed(e), e);
  let x = a.firstChild;
  for (const y of [...b.childNodes]) {
    const k = keyed(y);
    let m = null;
    if (k) { m = by.get(k) || null; if (m && m.nodeName !== y.nodeName) m = null; }
    else if (x && !keyed(x) && x.nodeType === y.nodeType && x.nodeName === y.nodeName) m = x;
    if (m) { if (m === x) x = x.nextSibling; else a.insertBefore(m, x); by.delete(k); sync(m, y); } else a.insertBefore(y, x);
  }
  while (x) { const n = x.nextSibling; x.remove(); x = n; }
}
function sync(a, y) {
  if (a.nodeType !== 1) { if (a.data !== y.data) a.data = y.data; return; }
  const own = a.dataset.keep != null && y.dataset.keep != null;   // filled by its own function
  for (const { name, value } of y.attributes) if (a.getAttribute(name) !== value) a.setAttribute(name, value);
  for (const { name } of [...a.attributes]) if (!y.hasAttribute(name) && !(own && name === 'style')) a.removeAttribute(name);
  if (a.nodeName === 'INPUT') { if (a.type === 'checkbox') a.checked = y.hasAttribute('checked'); else if (a !== document.activeElement && a.value !== (y.getAttribute('value') || '')) a.value = y.getAttribute('value') || ''; return; }
  if (a.nodeName === 'IMG' || own) return;
  kids(a, y);
}

/* ================================================================ the screen */
let view = null, at = 1, stop = null, draw = () => {};
const main = () => document.getElementById('main');
const $ = (q, r = view) => r.querySelector(q), $$ = (q, r = view) => [...r.querySelectorAll(q)];
const over = x => x.all > 100 ? `${x.all - 100} too many` : `${100 - x.all} too few`;

export async function render(el, params) {
  view = el;
  stop = new AbortController();
  const sig = stop.signal, on = (t, e, f, o = {}) => t.addEventListener(e, f, { signal: sig, ...o }), alive = () => view === el && !sig.aborted;
  view.classList.add('db', 'dbk');
  draw = () => { if (alive()) drawAll(); };
  const st = history.state;
  S.step = st && st.db ? st.db : S.step;
  if (params.door && ['help', 'know', 'mine'].includes(params.door) && !(st && st.db)) { S.door = params.door; S.step = 1; }
  if (S.step === 2 && !S.cmd || S.step === 3 && !now()) S.step = 1;
  Object.assign(S, { open: '', hover: null, cmp: S.step === 3 && st && st.cmp ? S.cmp : null, say: '', busy: '', add: null });
  mark(S.step);
  wire(on);
  on(view, 'error', e => { if (e.target.nodeName === 'IMG') lost(e.target); }, { capture: true });
  on(window, 'insights-changed', () => { if (insightsOn()) getPrices(true); else draw(); });
  if (!Object.keys(KIND).length) view.innerHTML = '<div class="dbwait dim"><span class="spinner"></span> Opening the Deck Builder…</div>'; else draw();
  soldNames();
  boot(alive);
  return () => { persistNow(); stop.abort(); clearTimeout(ht); clearTimeout(waitTimer); hidePrev(); document.getElementById('dbdlg')?.close(); document.getElementById('dbdock')?.remove(); document.getElementById('dbprev')?.remove(); document.documentElement.classList.remove('docked'); draw = () => {}; };
}
let waitTimer = 0;
async function boot(alive) {
  try {
    const mine = collection();
    const tick = () => { if (!alive() || ready) return; const b = $('.dbbar i'); if (b) b.style.width = Math.round(98 * (1 - Math.exp((startedAt - Date.now()) / 9000))) + '%'; waitTimer = setTimeout(tick, 400); };
    waitTimer = setTimeout(tick, 100);
    await start(() => draw());
    await mine;
    if (!alive()) return;
    G.key = '';
    draw();
    loadFaces(alive);
    if (coming || !prices) getPrices();
    if (S.step === 2) { ways(); prepare(); }
    if (now() && (now().stale || now().had !== hadKey())) { now().had = hadKey(); refresh(now()); }
  } catch (e) {
    if (!alive()) return;
    view.innerHTML = errorNotice(e, '<div style="margin-top:8px"><button type="button" class="btn sm">Try again</button></div>');
    $('button').onclick = () => { view.innerHTML = '<div class="dbwait dim"><span class="spinner"></span> Opening the Deck Builder…</div>'; boot(alive); };
  }
}
const hadKey = () => JSON.stringify([hasCards && sum.owned, mineReq()]);
let cardsComing = false;   // My Collection can't be read yet (the first seconds after a start): that never counts as "no cards"
/** What My Collection holds now. Without it the builder works as for somebody who has no cards. */
async function collection() {
  const before = hasCards && sum ? sum.owned : 0, gone = stop.signal;
  try {
    let c = await get('/api/collection');
    while (c && c.ok === false && /still loading/i.test(c.error || '')) {
      if (gone.aborted) return;
      if (!cardsComing) { cardsComing = true; draw(); }
      await sleep(1000);
      if (gone.aborted) return;
      c = await get('/api/collection').catch(() => c);   // one missed answer doesn't end the wait
    }
    if (c && c.ok !== false) { sum = c; hasCards = c.owned > 0; }
    const d = hasCards ? await get('/api/collection/decks') : null;
    ownDecks = d && d.ok !== false ? (d.decks || []).filter(x => !x.locked) : [];
  } catch { /* an older server */ }
  if (gone.aborted) return;
  cardsComing = false;
  if (sum && !hasCards && S.src === '0') S.src = 'any';
  if ((hasCards ? sum.owned : 0) !== before) { BUILT.clear(); CNT.clear(); G.key = ''; }
}
let gotNames = false;
async function soldNames() { if (gotNames) return; gotNames = true; try { soldAs(await (await fetch('data/tcgplayer-names.json')).json()); } catch { gotNames = false; } }

/* ---------------------------------------------------------------- moving between the steps; Back goes one step back, not out of the screen */
const mark = n => { at = n; history.replaceState({ ...(history.state || {}), db: n }, ''); };
const push = o => { const s = history.state || {}; history.pushState({ ...s, appIdx: (s.appIdx || 0) + 1, dbUp: true, cmp: false, ...o }, ''); };
function go(n, add = true) {
  if (S.step === n && !S.cmp) { draw(); return; }
  Object.assign(S, { step: n, open: '', hover: null, cmp: null, say: '', add: null, busy: '' });
  if (add) push({ db: n });
  at = n;
  hold();
  draw();
  main().scrollTop = 0;
  view.tabIndex = -1;
  view.focus({ preventScroll: true });
}

/* ---------------------------------------------------------------- drawing */
const wishText = () => { const w = W.ways && W.ways.find(x => dirKey(x) === S.dir), n = w ? w.name : S.dir ? dirText(S.dir) : S.kinds.length ? S.kinds.map(kname).join(' and ') : 'the best fit'; return `${n}, ${strengthName(S.br).toLowerCase()}`; };
const dirText = d => { const x = readDir(d); return x.tribe && x.style === 'tribal' ? kname('t:' + x.tribe) + (x.style2 ? ' and ' + kname(x.style2).toLowerCase() : '') : x.style ? kname(x.style) + (x.style2 ? ' and ' + kname(x.style2).toLowerCase() : '') : ''; };
const dirKey = w => [w.id, w.tribe || '', w.also || ''].join('|');
function stepline() {
  const v = now(), li = (n, t, sub, on) => `<li class="${S.step === n ? 'on' : ''} ${on && S.step !== n ? 'done' : ''}"><button type="button" ${act('step', n)} ${on ? '' : 'disabled'} ${S.step === n ? 'aria-current="step"' : ''}><span class="no">${on && S.step > n ? ic('check') : n}</span><span class="tx"><b>${t}</b><span>${esc(sub)}</span></span></button></li>`;
  return `<ol class="steps" aria-label="Three steps">${li(1, 'Pick a commander', S.cmd ? leads(null).map(front).join(' and ') : 'Who leads your deck?', true)}${li(2, 'Make it yours', S.cmd ? wishText() : 'How it plays, which cards', !!S.cmd)}${li(3, 'Your deck', v ? S.name || v.name : '100 cards, ready to play', !!v)}</ol>`;
}
const strip = () => `<div class="sk">${S.cmd || S.kinds.length || S.cols.length || S.level || S.vers.length ? `<button type="button" class="btn sm" ${act('restart')} title="Clear everything and begin again">${ic('undo')} Start over</button>` : ''}</div>`;
const back = () => S.step > 1 || S.cmp ? `<button type="button" hidden data-back-here ${act('stepback')}></button>` : '';
function drawAll() {
  if (!Object.keys(KIND).length) return;
  const a = document.activeElement, f = a && a.dataset && a.dataset.a && view.contains(a) ? [a.dataset.a, a.dataset.v] : null;
  view.className = `view db dbk s${S.step} ${S.fine ? 'fine' : ''} ${view.classList.contains('long') && S.step === 3 ? 'long' : ''}`;
  morph(view, `<header class="top"><div class="ttl"><h1 class="eyebrow">Deck Builder</h1></div>${stepline()}${strip()}</header>${priceline()}${back()}<div class="body" id="body" data-k="body">${S.step === 1 ? step1() : S.step === 2 ? step2() : step3()}</div>`);
  if (S.step === 1) fillGrid();
  if (S.step === 3) { layDeck(); side(); }
  dock();
  if (f && !view.contains(document.activeElement)) focusOn(f);
  persist();
}
const focusOn = f => { const e = $$(`[data-a="${f[0]}"]`).find(x => x.dataset.v === String(f[1]) && !x.disabled); if (e) e.focus({ preventScroll: true }); };
const chip = (k, extra = '') => { const n = k.startsWith('t:') ? null : KIND[k]; if (!n && !k.startsWith('t:')) return ''; return `<button type="button" class="ch" data-k="ch-${esc(k)}" ${act('kind', k)} aria-pressed="${S.kinds.includes(k)}" title="${esc(n ? n.b + (n.j ? ' Players say "' + n.j + '".' : '') : 'Commanders for ' + kname(k))}">${esc(kname(k))}${extra}</button>`; };

/* ---------------------------------------------------------------- step 1: the commanders that fit, page by page from the server */
const G = { key: '', items: [], total: 0, exact: true, next: null, mine: 0, busy: false, err: '', n: 8, wl: 2, per: 16 };
let gseq = 0, enterFor = '';   // enterFor: Enter was pressed before the answer to these words was there: its first commander is chosen when it comes
const listReq = () => ({ ...kindsReq(S.kinds), ...(S.cols.length ? { colours: S.cols.join('') } : {}), ...(S.level ? { level: S.level } : {}), ...(S.door === 'know' && S.q.trim() ? { text: S.q.trim() } : {}), ...(S.door === 'mine' && hasCards ? { mine: true, ...(S.own ? { have: true } : {}), ...mineWish() } : {}), ...mineReq() });
/** From my cards: the deck behind each number is the one that would be built now, with the player's strength, budget and lists. */
const mineWish = () => { const src = S.srcBy === 'me' ? S.src : '0'; return { bracket: S.br, ...(src === '0' ? { budget: 0 } : src === 'few' ? { budget: S.amt } : {}), ...(S.must.length ? { keep: [...S.must] } : {}), ...(S.never.length ? { never: [...S.never] } : {}) }; };
async function loadGrid() {
  if (!ready) return;
  const q = { ...listReq(), page: S.page, size: G.per }, key = JSON.stringify(q);
  if (key === G.key) return;
  G.key = key;
  const me = ++gseq;
  let r;
  try { r = await ask('commanders', q); } catch (e) { if (me === gseq) { G.err = e.message; G.key = ''; if (S.step === 1) draw(); } return; }
  if (me !== gseq) return;
  G.err = r.commanders ? '' : r.error || 'Something went wrong.';
  if (r.commanders) {
    if (!r.commanders.length && r.total && S.page) { S.page = Math.max(0, r.pages - 1); G.key = ''; loadGrid(); return; }
    r.commanders.forEach(learn);
    if (!enterFor) { await Promise.race([picsReady(r.commanders.map(c => c.name), 2), sleep(G.items.length ? 300 : 900)]); if (me !== gseq) return; }
    Object.assign(G, { items: r.commanders, total: r.total, near: !!r.near, exact: r.exact, next: r.next, mine: r.mine || 0, fit: r.mineFit ?? r.mine ?? 0, levels: r.levels || null, atLevel: r.atLevel, at: S.page, pages: r.pages, got: true, shown: key });
    if (enterFor && enterFor === S.q && S.step === 1 && S.door === 'know') { enterFor = ''; if (G.items[0]) { chooseCmd(G.items[0].name); return; } }
    if (S.door === 'mine' && hasCards) exactNumbers(me);
    if (r.page + 1 < r.pages) ahead({ ...q, page: S.page + 1 });
  }
  if (S.step === 1) draw();
}
/** The quick numbers come at once; the exact ones a few decks at a time, those on the screen only. */
async function exactNumbers(me) {
  const l = G.items.filter(c => c.yours && !c.yours.exact).map(c => c.name);
  for (let i = 0; i < l.length; i += 4) {
    let r;
    try { r = await ask('yours', { ...kindsReq(S.kinds), ...mineReq(), ...mineWish(), commanders: l.slice(i, i + 4), job: PAGEJOB + '-yours' }); } catch { return; }
    if (me !== gseq || S.step !== 1 || !r.yours) return;
    for (const y of r.yours) { const c = G.items.find(x => x.name === y.name); if (c) c.yours = { ...y, exact: true }; }
    fillGrid();
  }
}
function step1() {
  const doors = [['help', 'Help me choose', 'Start with what sounds fun', 'star'], ['know', 'I know my commander', 'Type the name', 'search'], ['mine', 'From my cards', 'See what you can build', 'collection']];
  const cols = 'WUBRGC'.split('').map(x => { const on = S.cols.includes(x), next = pressed(S.cols, x), n = G.next ? G.next[x] : null, no = !on && n === 0 && next.length, kinds = S.kinds.map(kname).join(' and '), t = next.map(y => COLOUR[y].toLowerCase()).join(' and ').replace('no color', 'colorless');
    return `<button type="button" class="mana ${x} ${no ? 'half' : ''}" ${act('col', x)} aria-pressed="${on}" title="${esc(no ? `No ${kinds ? kinds + ' ' : ''}commander here is only ${t}` : `${COLOUR[x]}: ${COLOUR_IS[x]}`)}"><span class="pip ${x}">${x}</span><span>${x === 'C' ? 'None' : COLOUR[x]}</span></button>`; }).join('');
  const hits = S.kq ? wordHits(S.kq, Object.values(KIND), types).slice(0, 14) : null, own = S.kinds.filter(k => !BEST12.includes(k) && !(k.startsWith('t:') && BESTT.includes(k.slice(2)))), nk = styles.length;
  const tq = hits ? hits.length ? hits.map(k => chip(k)).join('') : `<span class="none">Nothing called "${esc(S.kq)}". Try another word, or clear the box and look at all kinds.</span><button type="button" class="btn sm" ${act('byname')}>${ic('search')} Look for a commander called "${esc(S.kq)}"</button>` : '';
  const kinds = `<section class="q" data-k="kinds"><h3><span class="qn">1</span>What sounds fun? <span class="opt">pick one or two</span></h3>
    <div class="srch">${ic('search')}<input id="kq" type="search" placeholder="Try: vampires, life drain, steal" value="${esc(S.kq)}" aria-label="What sounds fun? Type anything" autocomplete="off" spellcheck="false"></div>
    ${hits ? `<div class="chs" data-k="khits">${tq}</div>` : `<div class="chs" data-k="k12">${own.map(k => chip(k)).join('')}${BEST12.map(k => chip(k)).join('')}<button type="button" class="ch more" ${act('open', 'kinds')} aria-expanded="${S.open === 'kinds'}">All ${nk} kinds ${ic('chev')}</button></div>
    <h4 data-k="kh4">Or a creature you love</h4><div class="chs" data-k="kt">${BESTT.map(t => chip('t:' + t)).join('')}<button type="button" class="ch more" ${act('open', 'types')} aria-expanded="${S.open === 'types'}" ${types.length ? '' : 'disabled'}>All ${types.length || ''} types ${ic('chev')}</button></div>`}</section>`;
  const col = n => `<section class="q" data-k="cols"><h3><span class="qn">${n}</span>Which colors? <span class="opt">or none, for any</span></h3><div class="manas">${cols}</div></section>`;
  const easy = n => `<section class="q" data-k="easy"><h3><span class="qn">${n}</span>How easy should it be?</h3><div class="lvls" role="group" aria-label="How easy should it be?"><button type="button" ${act('level', 0)} aria-pressed="${!S.level}"><b>Any</b></button>${[1, 2, 3, 4, 5].map(l => `<button type="button" ${act('level', l)} aria-pressed="${S.level === l}" title="${esc(LEVEL[l][1])}${G.levels ? ` ${G.levels[l - 1].toLocaleString('en-US')} commander${G.levels[l - 1] === 1 ? '' : 's'}.` : ''}"><b>${l}</b><span>${LEVEL[l][0]}</span></button>`).join('')}</div><p class="hint lvh ${S.level ? '' : 'any'}">${S.level ? `<b>${LEVEL[S.level][0]}.</b> ${LEVEL[S.level][1]}` : LEVEL_ANY}</p></section>`;
  const picked = `<section class="q" data-k="picked"><h3><span class="qn">1</span>What sounds fun?</h3><div class="chs">${S.kinds.length ? S.kinds.map(k => chip(k)).join('') : BEST12.slice(0, 8).map(k => chip(k)).join('')}<button type="button" class="ch more" ${act('open', 'kinds')}>All ${nk} kinds ${ic('chev')}</button><button type="button" class="ch more" ${act('open', 'types')} ${types.length ? '' : 'disabled'}>All creature types ${ic('chev')}</button></div></section>`;
  const know = `<section class="q" data-k="know"><h3>Who is it?</h3><div class="srch big">${ic('search')}<input id="q" type="search" placeholder="Atarka, Gonti ... or vampires" value="${esc(S.q)}" aria-label="Name of your commander" autocomplete="off" spellcheck="false"></div><p class="hint">A name, a part of it, or a word like "vampires".</p></section>`;
  const mine = `<section class="q" data-k="mine"><h3>From my cards</h3>${hasCards ? `<p class="hint">The closest deck in every color comes first. The green number says how many cards of the finished deck are yours.</p><label class="tick"><input type="checkbox" id="own" ${S.own ? 'checked' : ''} ${G.fit || S.own ? '' : 'disabled'}><span>${!G.got ? 'Only commanders I own' : !G.mine ? 'You own no commander yet' : !G.fit ? 'You own none of these' : G.fit < G.mine ? `Only the ${G.fit === 1 ? 'one' : G.fit} of these I own` : G.mine === 1 ? 'Only the one commander I own' : `Only the ${G.mine} commanders I own`}</span></label>${decksBox()}`
    : cardsComing ? '<p class="hint">Reading My Collection. It takes a few seconds after a start.</p>' : `<p class="hint">You have no cards in My Collection yet. Add them there and this list shows what you can build with them. Until then you can pick any commander.</p><a class="btn sm" href="#/collection">${ic('collection')} Add my cards</a>`}</section>`;
  const n = G.total, wait = !ready, said = !G.got ? S.door === 'mine' && hasCards ? 'Looking through your cards' : 'Commanders' : S.door === 'mine' && hasCards && !S.own && n > 1 ? 'Your closest decks' : n && G.near ? `Nobody called "${esc(S.q.trim())}". Did you mean one of these?` : n ? `<b>${n.toLocaleString('en-US')}</b> commander${n === 1 ? ' fits' : 's fit'}` : 'Nobody found';
  const few = S.level && G.got && n && G.atLevel != null && G.atLevel < n ? `${G.atLevel ? `Only ${G.atLevel} ${G.atLevel === 1 ? 'is' : 'are'}` : 'Nobody is'} exactly "${LEVEL[S.level][0].toLowerCase()}". One step easier or harder ${G.atLevel ? 'come after' : 'are here'}.` : '';
  const note = few ? few : !G.exact && n ? `None is only ${S.cols.map(x => COLOUR[x].toLowerCase()).join(' and ')}; these have it with other colors.` : '';
  const right = S.open === 'kinds' ? allKinds('kind') : S.open === 'types' ? allTypes() : wait ? `<div class="dbready" data-k="ready"><h2>Getting the cards ready</h2><p>The first time after a start, the builder reads every Magic card there is. That takes 15 to 30 seconds, only once. You can already choose ${phone() ? 'here' : 'at the left'}.</p><div class="dbbar"><i style="width:4%"></i></div></div>`
    : `<div class="rh" data-k="rh"><h2 aria-live="polite">${said}</h2><span class="dim note">${note}</span><span class="grow"></span>${S.kinds.length || S.cols.length || S.level || S.q || S.own ? `<button type="button" class="btn ghost sm" data-k="clr" ${act('clear')}>Clear choices</button>` : ''}<button type="button" class="btn sm" data-k="sur" ${act('surprise')} ${n ? '' : 'disabled'} title="Picks one of the best that fit">${ic('shuffle')} Surprise me</button></div>
    <div class="grid" id="grid" data-keep></div><div class="pager" id="pager" data-keep></div>`;
  return `<div class="doors" data-k="doors" role="tablist">${doors.map(([d, t, s, i]) => `<button type="button" role="tab" class="door" ${act('door', d)} aria-selected="${S.door === d}">${ic(i)}<span><b>${t}</b><i>${s}</i></span></button>`).join('')}${S.back ? `<p class="tell" data-k="tellb">Everything is cleared. <button type="button" class="lnk" ${act('bringback')}>Bring it back</button></p>` : `<p class="tell" data-k="tell">Your commander leads the deck and decides its colors. ${S.door === 'help' ? 'Click what sounds fun, then pick one on the right.' : 'Pick one on the right.'}</p>`}</div>
  <div class="s1g" data-k="s1g"><aside class="panel ask">${S.door === 'help' ? kinds + col(2) + easy(3) : (S.door === 'know' ? know : mine) + picked + col(2) + easy(3)}</aside><section class="panel res" id="res">${right}</section></div>`;
}
const decksBox = brief => ownDecks.length && hasCards ? `<h4>Decks whose cards may be used</h4><p class="hint">Unticked decks stay whole${brief ? '.' : '. A card that is only in there counts as one to buy.'}</p><div class="tks">${ownDecks.map(d => `<label class="tick"><input type="checkbox" data-deck="${d.id}" ${S.decks[d.id] ? 'checked' : ''}><span>${esc(d.name)}</span><i>${d.size} cards</i></label>`).join('')}</div>` : '';
/* every kind of deck; for a commander the ones it is good at stand first, all in the same clear print */
function allKinds(a) {
  const l = GROUPS.map(g => [g, GLINE[g], Object.values(KIND).filter(k => k.g === g)]), me = short(S.cmd || '');
  if (a !== 'kind' && W.good && W.good.length) l.unshift(['Good with ' + me, 'What it does best', W.good.map(kindOf).filter(Boolean)]);
  const i0 = Math.min(S.kg, l.length - 1);
  wantPics(l[i0][2].map(x => FACE[x.id]).filter(Boolean), 'art_crop');
  const one = x => `<button type="button" class="kk" data-k="kk-${x.id}" ${act(a, x.id)} aria-pressed="${a === 'kind' && S.kinds.includes(x.id)}"><span class="ka" data-art="${esc(FACE[x.id] || '')}">${FACE[x.id] ? art(FACE[x.id]) : ''}</span><span class="kt"><b>${esc(x.n)}</b><span>${esc(x.b)}</span>${x.j ? `<i><u>Players call it </u>"${esc(x.j)}"</i>` : ''}</span></button>`;
  return `<div class="rh" data-k="rhk"><h2>${a === 'kind' ? 'All kinds of decks' : 'Another way to play ' + esc(me)}</h2><span class="dim">${a === 'kind' ? 'Pick a group, then a deck you like.' : W.good && W.good.length ? 'The first group suits it best. The rest work too.' : 'Pick a group, then a deck you like.'}</span><span class="grow"></span><button type="button" class="btn sm" ${act('open', '')}>${ic('close')} Close</button></div>
  <div class="allk" data-k="allk"><div class="kgs" role="tablist" aria-label="Groups">${l.map(([g, w], i) => `<button type="button" role="tab" class="kg" ${act('kg', i)} aria-selected="${i === i0}"><b>${esc(g)}</b><span>${w}</span></button>`).join('')}</div><div class="kks">${l[i0][2].map(one).join('')}</div></div>`;
}
/* every creature type, in groups: the group at the left, its types at the right, the best-known with a picture */
const TC = { key: '', wait: '', n: null };
const typesReq = () => { const s = S.kinds.filter(k => !k.startsWith('t:')).slice(-1); const { style, tribe, style2, mine, ...q } = listReq(); return { ...q, ...(s[0] ? { style: s[0] } : {}) }; };
/** How many commanders a click on a type leaves, with the other choices as they are. */
async function countTypes() {
  const q = typesReq(), key = JSON.stringify(q);
  if (TC.key === key || TC.wait === key || !ready) return;
  TC.wait = key;
  let r = null;
  try { r = await ask('types', q); } catch { /* the plain numbers stay away; the types work */ }
  if (TC.wait !== key) return;
  Object.assign(TC, { key, wait: '', n: r && r.counts || null });
  if (S.step === 1 && S.open === 'types') draw();
}
const typeN = t => TC.n && TC.key === JSON.stringify(typesReq()) ? TC.n[t.id] ?? 0 : null;
function allTypes() {
  countTypes();
  const q = S.tq.toLowerCase().trim(), hits = q ? types.filter(t => t.name.toLowerCase().includes(q) || t.id.toLowerCase().includes(q)).sort((a, b) => (b.name.toLowerCase().startsWith(q) - a.name.toLowerCase().startsWith(q)) || a.name.localeCompare(b.name)) : null;
  const mine = S.kinds.find(k => k.startsWith('t:')), at = tgroups.find(g => g.id === S.tg) || (phone() ? null : tgroups.find(g => mine && types.some(t => t.id === mine.slice(2) && t.in[0] === g.id)) || tgroups[0]);
  const l = hits ? { big: [], rest: hits } : at ? typesOf(at.id, types, t => t.n + (BESTT.includes(t.id) ? 1e4 : 0), 8) : { big: [], rest: [] };
  wantPics([...(!phone() || !at ? tgroups.map(g => g.face) : []), ...l.big.map(t => t.face)], 'art_crop');
  const num = t => { const n = typeN(t); return `<i>${n == null ? '&middot;' : n}</i>`; }, on = t => S.kinds.includes('t:' + t.id), tip = t => { const n = typeN(t); return n == null ? '' : n ? `${n} commander${n === 1 ? '' : 's'} for ${t.name}` : `No commander for ${t.name} with your other choices`; };
  const big = t => `<button type="button" class="tb" data-k="tb-${esc(t.id)}" ${act('kind', 't:' + t.id)} aria-pressed="${on(t)}" ${typeN(t) === 0 ? 'disabled' : ''} title="${esc(tip(t))}"><span class="ka" data-art="${esc(t.face)}">${art(t.face)}</span><span class="tn"><b>${esc(t.name)}</b>${num(t)}</span></button>`;
  const row = t => `<button type="button" class="tl" data-k="tl-${esc(t.id)}" ${act('kind', 't:' + t.id)} aria-pressed="${on(t)}" ${typeN(t) === 0 ? 'disabled' : ''} title="${esc(tip(t))}"><b>${esc(t.name)}</b>${num(t)}</button>`;
  const other = S.cols.length || S.level || S.kinds.some(k => !k.startsWith('t:')) || S.door === 'know' && S.q.trim() || S.own;
  return `<div class="rh" data-k="rht"><h2>All creature types</h2><span class="dim">The number says how many commanders ${other ? 'fit your other choices too' : 'there are'}.</span><span class="grow"></span><div class="srch">${ic('search')}<input id="tq" type="search" placeholder="Find a type" value="${esc(S.tq)}" aria-label="Find a creature type" autocomplete="off" spellcheck="false"></div><button type="button" class="btn sm" ${act('open', '')}>${ic('close')} Close</button></div>
  <div class="allk allt ${hits || at ? 'one' : ''}" id="allt" data-k="allt"><div class="kgs" role="tablist" aria-label="Groups">${tgroups.map(g => `<button type="button" role="tab" class="kg tg" data-k="tg-${g.id}" ${act('tg', g.id)} aria-selected="${!hits && at === g}"><span class="ka" data-art="${esc(g.face)}">${art(g.face)}</span><span class="tx"><b>${esc(g.name)}</b><span>${esc(g.line)}</span></span></button>`).join('')}</div>
  <div class="tys" data-k="tys">${hits ? `<h3 data-k="th">${hits.length ? `${hits.length} type${hits.length === 1 ? '' : 's'} with "${esc(S.tq.trim())}"` : `No type called "${esc(S.tq.trim())}"`}</h3>` : at ? `<h3 data-k="thg"><button type="button" class="btn sm bk" ${act('tg', '')}>${ic('undo')} All groups</button>${esc(at.name)}</h3>` : ''}${l.big.length ? `<div class="tbs" data-k="tbs">${l.big.map(big).join('')}</div>` : ''}${l.rest.length ? `<div class="tls" data-k="tls">${l.rest.map(row).join('')}</div>` : ''}</div></div>`;
}
const bars = l => `<span class="meter5" aria-hidden="true">${[1, 2, 3, 4, 5].map(i => `<i class="${i <= l ? 'on' : ''}"></i>`).join('')}</span>`;
const tile = c => { const o = ownOf(card(c.name)); return `<button type="button" class="ct" data-k="ct-${esc(c.name)}" ${act('cmd', c.name)} data-c="${esc(c.name)}" aria-label="${esc(c.name)}">${pic(c.name)}<b>${esc(front(c.name))}</b><span class="l2">${dots(c.colours || c.ci)}${hasCards ? S.door === 'mine' && c.yours ? `<span class="n" title="${c.yours.exact ? 'So many cards of the finished deck are yours, the commander counted in' : 'About; the exact number comes in a moment'}">${c.yours.exact ? '' : '<i>about </i>'}${c.yours.have} of 100</span>` : o.k !== 'get' ? `<span class="mk o-${o.k}" title="${o.w}: ${esc(o.at)}">${ic(o.k === 'deck' ? 'decks' : 'check')} ${o.k === 'deck' ? 'In a deck' : 'Yours'}</span>` : '' : ''}</span>${c.level ? `<span class="ease" title="${esc(`${LEVEL[c.level][0]} to play. ` + (c.levelWhy ? `It ${c.levelWhy}.` : LEVEL[c.level][1]))}">${bars(c.level)}${LEVEL[c.level][0]}</span>` : ''}<span class="wy" title="${esc(c.why)}">${esc(c.why)}</span></button>`; };
const nameOnly = () => S.door === 'know' && S.q.trim() && !S.kinds.length && !S.cols.length && !S.level;
const nobody = () => S.door === 'know' && S.q.trim() ? `<h3>Nobody called "${esc(S.q.trim())}"${nameOnly() ? '' : ' fits all of that'}</h3><p class="dim">${nameOnly() ? 'Check the spelling, or type only the first part of the name.' : 'Look for the name alone, or clear everything.'}</p>${nameOnly() ? '' : `<button type="button" class="btn" ${act('nameonly')}>Only the name</button> `}<button type="button" class="btn" ${act('clear')}>Show all commanders</button>`
  : '<h3>No commander fits all of that</h3><p class="dim">Take one choice away, for instance a color.</p><button type="button" class="btn" data-a="clear" data-v="">Clear choices</button>';
/** How many fit on this screen, then exactly those. */
function gridSize() {
  const g = $('#grid'); if (!g) return false;
  const w = g.clientWidth, h = Math.max(270, $('#res').clientHeight - g.offsetTop - 54), cw = phone() ? 104 : w > 1500 ? 150 : 132;
  const base = Math.max(3, Math.floor((w + 14) / (cw + 14))), tall = n => Math.floor(((w + 14) / n - 14) * 1.4) + 123;
  const plan = n => { const lo = !phone() && w < 1000 && innerHeight > 800 ? 3 : 2, th = tall(n) + (lo - 2) * 17, rows = phone() ? 6 : Math.max(2, Math.floor((h + 14) / (th + 14))), extra = h + 14 - rows * (th + 14), wl = phone() ? 2 : Math.max(lo, Math.min(4, lo + Math.floor((extra + 4) / rows / 16.9))); return { n, rows, wl, left: extra - rows * (wl - lo) * 16.9 }; };
  let best = plan(base);
  // a few more or fewer in a row, whichever leaves no empty strip under the last row
  if (!phone()) for (let n = base - 3; n <= base + 3; n++) { const x = plan(n), c = (w + 14) / n - 14, bad = p => (p.left < -4 ? 500 - p.left * 4 : p.left) + Math.abs(p.n - base) * 9; if (n >= 3 && c >= 122 && c <= 236 && bad(x) < bad(best)) best = x; }
  const nc = best.n, rows = best.rows, per = nc * rows;
  g.style.setProperty('--wl', best.wl);
  g.style.setProperty('--rg', phone() ? '14px' : 14 + Math.max(0, Math.min(26, Math.floor(best.left / Math.max(1, rows - 1)))) + 'px');
  g.style.setProperty('--n', nc);
  if (per !== G.per) { S.page = Math.floor(S.page * G.per / per); G.per = per; }
  return true;
}
function fillGrid() {
  if (!gridSize()) return;
  loadGrid();
  const g = $('#grid'), l = G.items.slice(0, G.per);
  morph(g, G.err && !l.length ? `<div class="empty"><h3>That didn't work</h3><p class="dim">${esc(G.err)}</p><button type="button" class="btn" ${act('again')}>Try again</button></div>` : l.map(tile).join('') || (G.got ? `<div class="empty">${nobody()}</div>` : Array.from({ length: G.per }, () => '<span class="ct ghostt"><span class="cd C"></span><b></b><span class="l2"></span><span class="ease"></span><span class="wy"></span></span>').join('')));
  const n = G.total, from = (G.at || 0) * G.per, pages = Math.ceil(n / G.per);
  morph($('#pager'), n > G.per ? `<button type="button" class="btn sm" ${act('page', -1)} ${S.page ? '' : 'disabled'}>Back</button><span>${from + 1} to ${Math.min(n, from + G.per)} of ${n.toLocaleString('en-US')}</span><button type="button" class="btn sm" ${act('page', 1)} ${S.page < pages - 1 ? '' : 'disabled'}>More</button>` : '');
  wantPics(l.map(c => c.name));
}

/* ---------------------------------------------------------------- step 2 */
const W = { key: '', ways: null, good: null, err: '' }, P = { lead: '', all: 0, kind: '', list: [], q: '' };
let wseq = 0;
/* what each way to play is made of, with every choice as it is now: the same numbers the finished deck shows */
const CNT = new Map();
let cseq = 0, cntTimer = 0, cntOff = '', cntWait = '';
const wayKeys = () => [...new Set([...(W.ways || []).map(dirKey), S.dir].filter(Boolean))];
const countReq = () => { const { style, tribe, style2, ...w } = wish(); return { ...w, ways: wayKeys() }; };
function recount() {
  if (S.step !== 2 || !S.cmd || !W.ways || !ready) return;
  const q = countReq(), key = keyOf(q);
  if (cntWait === key) return;   // it is being counted already
  clearTimeout(cntTimer);
  const me = ++cseq;
  cntWait = '';
  if (CNT.has(key)) return;
  cntWait = key;
  cntTimer = setTimeout(async () => {
    let r = null;
    try { r = await ask('counts', { ...q, job: PAGEJOB + '-counts' }); } catch { /* the numbers stay away */ }
    if (me !== cseq) return;
    cntWait = '';
    if (r && r.stopped) { recount(); return; }
    cntOff = r && r.counts ? '' : key;
    if (r && r.counts) { for (const k in r.counts) (r.counts[k]?.cards || []).forEach(learn); CNT.set(key, r.counts); if (CNT.size > 40) CNT.delete(CNT.keys().next().value); }
    if (S.step === 2) draw();
  }, 120);
}
/** {c: the numbers of this way, or null, wait: still counting} */
const countOf = d => { const k = keyOf(countReq()), m = CNT.get(k); return { c: m ? m[d] || null : null, wait: !m && cntOff !== k }; };
/** The ways to play this commander; the first one is chosen unless the player already chose. */
async function ways() {
  const q = { commanders: leads(null), ...kindsReq(S.kinds), ...mineReq() }, key = JSON.stringify(q);
  if (W.key === key && (W.ways || W.wait)) return;
  Object.assign(W, { key, ways: null, good: null, err: '', wait: true });
  const me = ++wseq;
  let r;
  try { r = await ask('ways', { ...q, job: PAGEJOB + '-ways' }); } catch (e) { r = { error: e.message }; }
  if (me !== wseq) return;
  W.wait = false;
  if (!r.ways) { W.err = r.error || 'Something went wrong.'; W.key = ''; draw(); return; }
  r.ways.forEach(w => (w.cards || []).forEach(learn));
  W.ways = r.ways; W.good = r.good || [];
  if (!S.dir) S.dir = dirKey(r.ways[0]);
  if (S.step === 2) { draw(); prepare(); recount(); }
}
async function partners() {
  if (P.lead === S.cmd) return;
  Object.assign(P, { lead: S.cmd, all: 0, kind: '', list: [], q: '' });
  if (!card(S.cmd).pair) return;
  const lead = S.cmd;
  let r;
  try { r = await ask('partners', { commander: S.cmd, size: 200, ...mineReq() }); } catch { P.lead = ''; return; }
  if (P.lead !== lead || !r.partners) return;
  r.partners.forEach(learn);
  Object.assign(P, { all: r.all, kind: r.kind, list: r.partners });
  if (S.step === 2) draw();
}
let prepTimer = 0;
/** Builds ahead while the player is still looking. */
function prepare() {
  recount();
  clearTimeout(prepTimer);
  prepTimer = setTimeout(async () => {
    if (S.step !== 2 || !S.cmd || !S.dir || !ready || S.busy) return;   // never in the way of the build the player asked for
    const w = wish(false);
    try {
      const had = BUILT.get(keyOf(w))?.r, r = await built(w).p;
      if (r && r.cards && !had && S.step === 2 && keyOf(wish(false)) === keyOf(w)) { draw(); recount(); }
      if (S.step === 2 && Object.keys(S.slots).length && fits()) await built(wish()).p;
    } catch { /* the button asks again and says what is wrong */ }
  }, 220);
}
const partnerWord = () => P.kind === 'background' ? 'Background' : 'second commander';
function pairPick() {
  const q = P.q.toLowerCase().trim(), l = P.list.filter(c => !q || c.name.toLowerCase().includes(q) || (c.why || '').toLowerCase().includes(q));
  wantPics(l.slice(0, 80).map(c => c.name));
  return `<div class="rh" data-k="rhp"><h2>${P.kind === 'background' ? 'Pick a Background' : 'Pick a second commander'}</h2><span class="dim">${P.kind === 'background' ? `A Background is a past for ${esc(short(S.cmd))}: it gives extra powers and more colors.` : `${esc(short(S.cmd))} can lead together with one of these. The deck then has the colors of both.`}</span><span class="grow"></span>${P.list.length > 12 ? `<div class="srch">${ic('search')}<input id="pq" type="search" placeholder="Name or what it does" aria-label="Find a ${partnerWord()}" value="${esc(P.q)}" autocomplete="off" spellcheck="false"></div>` : ''}<button type="button" class="btn sm" ${act('open', '')}>${ic('close')} Close</button></div>
  <div class="grid pairg" data-k="pairg">${l.slice(0, 80).map(c => `<button type="button" class="ct" data-k="pt-${esc(c.name)}" ${act('second', c.name)} data-c="${esc(c.name)}" aria-pressed="${S.second === c.name}" aria-label="${esc(c.name)}">${pic(c.name)}<b>${esc(front(c.name))}</b><span class="l2">${dots(c.colours)}${hasCards && ownOf(card(c.name)).k !== 'get' ? `<span class="mk o-yours">${ic('check')} Yours</span>` : ''}</span><span class="wy" title="${esc(c.why)}">${esc(c.why)}</span></button>`).join('') || '<p class="none">Nobody by that name can lead together with it.</p>'}</div>`;
}
/** "Everyone of one kind: Elves, Zombies ..." says nothing once the kind is known. */
const waySays = (d, c) => (c || d).thin ? `${S.src === '0' && hasCards ? 'Your cards bring' : 'With these wishes it has'} ${(c || d).thin}. ${S.src === '0' ? 'Allow some cards to buy, or play it another way.' : 'Another way to play may work better.'}` : d.id === 'tribal' && d.tribe ? `Lots of ${kname('t:' + d.tribe.split(' and ')[0])}, and cards that make them stronger.` : d.says;
function step2() {
  const c = card(S.cmd), o = ownOf(c), l = W.ways || [], other = S.dir && l.length && !l.some(d => dirKey(d) === S.dir), few = S.src === 'few', si = stopOf(S.amt);
  wantPics([S.cmd, S.second, ...l.flatMap(d => { const c = countOf(dirKey(d)).c; return (c && c.cards || d.cards).map(x => x.name); })].filter(Boolean));
  const wished = S.kinds.length > 0;
  const count = d => { const { c, wait } = countOf(dirKey(d)); return `<span class="dn" aria-live="polite">${c ? `${Object.keys(S.slots).length && S.dir !== dirKey(d) ? '<span class="ab">about</span> ' : ''}${tellCount(c, hasCards, priced).map(([k, n, t], i) => `<span class="mk o-${k}"><b>${n}</b> ${!i && hasCards ? 'of 100 yours' : t}</span>`).join(' ')}` : wait ? '<span class="wt1"><span class="spinner"></span> Counting the cards</span>' : ''}</span>`; };
  const dir = (d, i) => { const c = countOf(dirKey(d)).c, three = c && c.cards && c.cards.length === 3 ? c.cards : d.cards; return `<button type="button" class="dir" data-k="dir-${esc(dirKey(d))}" ${act('dir', dirKey(d))} aria-pressed="${S.dir === dirKey(d)}"><span class="dh"><b>${esc(d.name)}</b>${i || !wished && (c || d).thinMain ? '' : `<i class="tag gold">${wished ? 'You asked for it' : 'Best fit'}</i>`}</span><span class="ds">${esc(waySays(d, c))}</span><span class="d3">${three.map(x => `<span data-c="${esc(x.name)}">${pic(x.name)}</span>`).join('')}</span>${count(d)}</button>`; };
  const ghost = i => `<div class="dir ghostd" data-k="gd${i}" aria-hidden="true"><span class="dh"><b>${i ? '&nbsp;' : 'Finding good ways ...'}</b></span><span class="ds">&nbsp;<br>&nbsp;</span><span class="d3"><span><span class="cd C"></span></span><span><span class="cd C"></span></span><span><span class="cd C"></span></span></span><span class="dn"></span></div>`;
  const seg = (a, v, on, t, s, x = '') => `<button type="button" class="opt3" ${act(a, v)} aria-pressed="${on}"><b>${t}</b><span>${s}</span>${x}</button>`;
  const right = S.open === 'dirs' ? allKinds('otherdir') : S.open === 'pair' ? pairPick() : `
   <section class="blk" data-k="ways"><div class="bh"><div class="bq"><h2>How do you want to play it?</h2><span>Good choices are already made. Change what you like, or just press Build my deck.</span></div><button type="button" class="btn sm ${other ? 'on' : ''}" ${act('open', 'dirs')}>${other ? esc(dirText(S.dir)) + ' ' : 'More ways to play '}${ic('chev')}</button></div>${W.err ? `<p class="hint" role="alert">${esc(W.err)} <button type="button" class="lnk" ${act('again')}>Try again</button></p>` : `<div class="dirs" style="--n:${Math.max(l.length || 3, 2)}">${l.length ? l.map(dir).join('') : [0, 1, 2].map(ghost).join('')}</div>`}</section>
   <div class="two" data-k="two"><section class="blk box"><div class="bq"><h2>Which cards?</h2><span>Where the other ${100 - leads(null).length} come from</span></div><div class="opts">${seg('src', '0', S.src === '0', 'Only my cards', hasCards ? 'Shows what is missing' : 'Add your cards first')}<div class="opt3 few ${few ? 'on' : ''}"><button type="button" ${act('src', 'few')} aria-pressed="${few}"><b>${hasCards ? 'Mine, plus a few' : 'Up to a price'}</b></button><label class="amt"><span>up to $</span><input id="amtn" inputmode="numeric" maxlength="4" value="${S.amt}" aria-label="Dollars for new cards"></label><input id="amt" type="range" min="0" max="${STOPS.length - 1}" step="1" value="${si}" style="--p:${si / (STOPS.length - 1) * 100}%" aria-label="Dollars for new cards" aria-valuetext="$${S.amt}"></div>${seg('src', 'any', S.src === 'any', 'Any card', 'The best ones for this deck')}</div></section>
   <section class="blk box"><div class="bq"><h2>How strong?</h2><span>Match the people you play with</span></div><div class="opts">${[2, 3, 4].map(b => seg('br', b, S.br === b, STRENGTH[b][0], STRENGTH[b][1], `<i class="br" title="Players rate decks from 1 (just for fun) to 5 (no limits). This is ${bracketFull(b)}.">Bracket ${b}</i>`)).join('')}</div></section></div>
   ${advBox()}`;
  const line = (n, x) => `<p class="own"><span class="mk o-${x.k}">${x.k === 'get' ? ic('cart') : ic(x.k === 'deck' ? 'decks' : 'check')}</span> ${n ? esc(n) + '. ' : ''}${x.w}: ${esc(x.at)}${x.away ? '. ' + esc(x.away) : ''}</p>`;
  const pair = S.second ? `<div class="pairb" data-k="pairb"><span class="p2" data-c="${esc(S.second)}">${pic(S.second, true)}</span><div><b>${esc(front(S.second))}</b><p>leads with it</p><button type="button" class="lnk" ${act('open', 'pair')}>Change</button> &nbsp; <button type="button" class="lnk" ${act('second', '')}>Take out</button></div></div>`
    : P.all && P.lead === S.cmd ? `<button type="button" class="btn sm ${S.open === 'pair' ? 'on' : ''}" data-k="pairb" ${act('open', 'pair')} title="${P.kind === 'background' ? 'This commander may have a Background beside it' : 'This commander may share the lead'}">${ic('plus')} Add a ${partnerWord()}</button>` : '';
  return `<div class="s2g"><aside class="panel who"><div class="wp" data-c="${esc(S.cmd)}">${pic(S.cmd, true)}</div><div class="wt"><h2>${esc(S.cmd)}</h2><p>${esc(c.why)}</p>${c.lv ? `<p class="easy1">${bars(c.lv)}<b>${LEVEL[c.lv][0]} to play.</b> <span>${esc(c.lw ? `It ${c.lw}.` : LEVEL[c.lv][1])}</span></p>` : ''}${line('', o)}${S.second ? line(short(S.second), ownOf(card(S.second))) : ''}${pair}<button type="button" class="btn sm" data-k="another" ${act('step', 1)}>Another commander</button></div></aside>
   <section class="panel how" id="res">${right}<div class="go" data-k="go"><span class="gs">${S.say ? `<b class="sayb" role="alert">${esc(S.say)}</b>` : `<span>${esc(goText())}</span><b class="gn">${esc(goCount())}</b>`}</span>${goBtn('btn primary lg')}</div></section></div>`;
}
/** A dear commander eats a small budget: said before the build, not after it. */
const dearLead = () => {
  const l = S.src === 'few' ? leads(null).filter(n => ownOf(card(n)).k === 'get') : [], p = l.reduce((x, n) => x + (priceOf(n) || 0), 0);
  return p > S.amt / 2 ? `${l.map(short).join(' and ')} alone cost${l.length > 1 ? '' : 's'} about $${Math.round(p)}, ${p > S.amt ? 'more than you chose' : 'so little is left for the other cards'}.${p + 25 > S.amt ? ` $${Math.ceil((p + 30) / 5) * 5} makes a much better deck.` : ''} ` : '';
};
const goCount = () => { if (!S.dir) return ''; const { c, wait } = countOf(S.dir); return c ? ' ' + tellCount(c, hasCards, priced).map(([, n, t]) => `${n} ${t}`).join(' · ') : wait ? ' Counting the cards …' : ''; };
const goText = () => `${dearLead()}${leads(null).map(short).join(' and ')}: ${wishText()}, ${S.src === '0' ? 'only your cards' : S.src === 'few' ? 'up to $' + S.amt + ' for new cards' : 'any card'}${fineSum()}.`;
const goBtn = cls => { const ok = fits(), busy = S.busy === 'build'; return `${ok || S.fine || phone() ? '' : `<span class="gbad">${over(nums())}</span><button type="button" class="btn" ${act('balance')}>Balance it for me</button>`}<button type="button" class="${cls}" data-k="build" ${act('build')} ${ok && !busy ? '' : `disabled ${ok ? '' : 'title="The deck must have exactly 100 cards"'}`}>${busy ? '<span class="spinner"></span> Building your deck' : `${ic('bolt')} ${ok ? now() ? 'Build my deck again' : 'Build my deck' : over(nums()) + ': not 100 yet'}`}</button>`; };
const fineN = () => Object.keys(slotsNow()).length + S.must.length + S.never.length + (S.cap != null) + !S.gc;
const fineSum = () => { const n = fineN(); return n ? `, ${n} advanced choice${n > 1 ? 's' : ''}` : ''; };
/* Advanced: an experienced player sees the real numbers at once, a beginner reads "you can skip this" */
const num = x => numsReady() && autosNow() ? x : '<span class="dotty">&middot;&middot;</span>';
const advBox = () => { const a = nums(), n = fineN(); return `<section class="blk ft ${S.fine ? 'open' : ''}" data-k="ft"><button type="button" class="ftb" ${act('fine')} aria-expanded="${S.fine}">${ic('sliders')}<span class="fh"><b>Advanced: customize every part</b><span>${n ? `${n} choice${n > 1 ? 's' : ''} of your own` : 'Optional. Skip it and the builder decides.'}</span></span>${S.fine ? '' : `<span class="fnums">${SLOTS.map(([id, t]) => `<span class="${S.slots[id] != null ? 'set' : ''}"><b>${num(a.n[id])}</b> ${t}</span>`).join('')}<span><b>${num(a.fun)}</b> The fun part</span></span>`}<span class="fo">${S.fine ? 'Close' : 'Open'} ${ic('chev')}</span></button>${S.fine ? fine() : ''}</section>`; };
const numSay = x => `That makes ${x.all} cards, ${x.all - 100} too many. ${x.fun ? `The fun part can't go lower: its last ${x.fun} ${x.fun === 1 ? 'card is' : 'cards are'} on your must-have list.` : 'The fun part has nothing left to give.'} Lower a number above, or let me do it.`;
const sumLine = () => {
  if (!numsReady() || !autosNow()) return `<div class="sum" id="sum"><div class="sums"><span class="spinner"></span> Working out the builder's own numbers…</div></div>`;
  const x = nums(), one = (n, t, c = '') => `<span class="${c}"><b>${n}</b> ${t}</span>`, set = slotsNow();
  return `<div class="sum ${x.ok ? '' : 'bad'}" id="sum"><div class="sums">${SLOTS.map(([id, t]) => one(x.n[id], t, set[id] != null ? 'set' : '')).join('<i>+</i>')}<i>+</i>${one(x.fun, 'The fun part', x.fun !== x.a.fun ? 'set' : '')}<i>+</i>${one(x.lead, x.lead > 1 ? 'Commanders' : 'Commander')}<i>=</i><strong>${x.all}<small> of 100 cards</small></strong></div>
   <div class="sumsay"><span role="status">${x.ok ? `${ic('check')} ${esc(S.note && S.noteFun === x.fun && S.note || 'Exactly 100. When you raise a number, the fun part gives a card; when you lower one, it gets a card.')}${x.must ? ` Your ${x.must} must-have card${x.must > 1 ? 's are' : ' is'} counted in.` : ''}` : esc(numSay(x))}</span>${x.ok ? '' : `<button type="button" class="btn primary sm" ${act('balance')}>Balance it for me</button>`}</div></div>`;
};
function fine() {
  const a = nums(), set = slotsNow(), go3 = numsReady();
  const pick = (id, l, t, h) => `<div class="fp"><h4>${t}</h4><div class="ta"><input id="${id}" type="search" placeholder="${h}" aria-label="${t}" autocomplete="off" spellcheck="false"><div class="tal" id="tal-${id}" data-keep hidden></div></div><div class="chs">${l.map(i => `<button type="button" class="ch" data-k="${id}-${esc(i)}" ${act(id === 'must' ? 'unmust' : 'unnever', i)} data-c="${esc(i)}" title="Take it off this list">${esc(front(i))} ${ic('close')}</button>`).join('')}</div></div>`;
  return `<div class="ftin" data-k="ftin"><div class="slots">${SLOTS.map(([id, n, w, mn, mx]) => { const v = a.n[id], lowest = Math.max(a.low[id] || 0, Math.min(mn, v)); return `<div class="slot ${set[id] != null ? 'set' : ''}"><b>${n}</b><span>${w}</span><div class="stp"><button type="button" class="btn icon sm" ${act('minus', id)} aria-label="Fewer: ${n}" ${!go3 || v <= lowest ? `disabled title="${(a.low[id] || 0) >= v && v > mn ? 'These are must-have cards' : 'This is the lowest number'}"` : ''}>&minus;</button>${go3 ? `<input class="nin" id="n-${id}" data-n="${id}" inputmode="numeric" maxlength="2" value="${v}" aria-label="${n}" title="Type a number from ${lowest} to ${Math.max(mx, v)}" autocomplete="off">` : `<output>${num(v)}</output>`}<button type="button" class="btn icon sm" ${act('plus', id)} aria-label="More: ${n}" ${!go3 || v >= mx ? 'disabled title="This is the highest number"' : ''}>+</button></div>${set[id] != null ? `<button type="button" class="lnk" ${act('auto', id)}>${at === 3 ? 'As it was' : 'Back to automatic'}</button>` : `<i>${at === 3 ? 'As it is now' : 'Automatic'}</i>`}</div>`; }).join('')}<div class="slot fun"><b>The fun part</b><span>What this deck is about</span><div class="stp"><output>${num(a.fun)}</output></div><i>Gets what is left</i></div></div>
  ${sumLine()}
  <div class="f3">${pick('must', S.must, 'Must be in the deck', 'Add a card you love')}${pick('never', S.never, 'Leave these out', 'Add a card you don\'t want')}<div class="lims"><div class="lim"><b>Most for one card</b><div class="seg" role="group" aria-label="Most for one card">${[[null, 'No limit'], [2, '$2'], [5, '$5'], [10, '$10'], [25, '$25'], [50, '$50']].map(([x, t]) => `<button type="button" ${act('cap', x ?? '')} aria-pressed="${S.cap === x}">${t}</button>`).join('')}</div></div><div class="lim" title="Game Changers: the official list of the strongest cards"><b>Game Changers</b><div class="seg" role="group" aria-label="Game Changers"><button type="button" ${act('gc', 1)} aria-pressed="${S.gc}">Allowed</button><button type="button" ${act('gc', 0)} aria-pressed="${!S.gc}">None</button></div><span>${S.gc || S.br < 3 ? 'The official list of the strongest cards' : 'The deck then mostly counts as Bracket 2'}</span></div></div>${hasCards && ownDecks.length ? `<div class="fp">${decksBox(true)}</div>` : ''}</div></div>`;
}

/* ---------------------------------------------------------------- step 3 */
function stats(v) {
  const s = { jobs: { fun: 0, mana: 0, draw: 0, ans: 0, lands: 0 }, curve: [0, 0, 0, 0, 0, 0, 0, 0], own: { yours: 0, deck: 0, basic: 0, get: 0 }, cash: 0, noPrice: 0 };
  let sum1 = 0, n = 0;
  const add = (i, q, lead) => {
    const c = card(i), o = ownOf(c);
    if (o.k === 'basic') { const y = Math.min(q, o.free), z = Math.min(q - y, o.n - o.free); s.own.yours += y; s.own.deck += z; s.own.basic += q - y - z; } else s.own[o.k] += q;
    if (o.k === 'get') { const p = priceOf(i); if (p == null) s.noPrice++; else s.cash += p; }
    if (lead) return;
    s.jobs[JOB[pileOf(i, v)]] += q;
    if (!isLand(c)) { sum1 += c.v * q; n += q; s.curve[Math.min(7, Math.floor(c.v))] += q; }
  };
  for (const i of v.cmd) add(i, 1, true);
  for (const i in v.m) add(i, v.m[i], false);
  s.avg = n ? sum1 / n : 0;
  return s;
}
const funName = v => v.dir.thinMain ? 'The fun part' : v.dir.tribe && v.dir.id === 'tribal' ? kname('t:' + v.dir.tribe.split(' and ')[0]) + ' and helpers' : KIND[v.dir.id] && v.dir.id !== 'goodstuff' ? KIND[v.dir.id].n : 'The fun part';
/* one honest line on top: how far the player's own cards go, and what is different from the wish */
function deckSay(v) {
  if (lowSay(v)) return lowSay(v);   // before anything else, also when only own cards are used
  const said = v.changed.find(t => !/^(Your own cards fill|You don't own|Your collection is still empty)/.test(t)) || '';
  const thin = v.dir.thin, helps = 'or another way to play it (step 2), would help most.';
  if (v.src !== '0' || !hasCards) return said || (thin ? `With these wishes the deck has ${thin}. ${v.src === 'few' ? 'More money for new cards' : 'Other wishes'}, ${helps}` : '');
  const s = stats(v), o = s.own, mine = o.yours + o.deck, fill = /^(\d+) of these cards are only fillers/.exec(v.notes.find(t => /only fillers/.test(t)) || '');
  if (thin) return `Your cards fill ${mine} of the 100 places, but bring ${thin}. Some cards to buy, ${helps}`;
  if (!o.get && !o.basic) return 'Every card in this deck is yours.';
  return `Your cards fill ${mine} of the 100 places. Still missing: ${[o.get ? `${o.get} card${o.get > 1 ? 's' : ''} to buy${s.cash >= .5 ? ` (about $${Math.round(s.cash)})` : ''}` : '', o.basic ? `${o.basic} basic land${o.basic > 1 ? 's' : ''}` : ''].filter(Boolean).join(' and ')}.${fill && +fill[1] > 9 ? ' Many of yours are only fillers here.' : ''}`;
}
function groups(v) {
  const g = new Map(), put = (k, i) => { if (!g.has(k)) g.set(k, []); g.get(k).push(i); };
  for (const i of Object.keys(v.m)) {
    const c = card(i), y = (c.y || '').split('//')[0];
    if (S.group === 'job') put(JOB[pileOf(i, v)], i);
    else if (isLand(c)) put('Lands', i);
    else if (S.group === 'cost') put(c.v >= 7 ? '7 mana and more' : c.v <= 1 ? '0 and 1 mana' : Math.floor(c.v) + ' mana', i);
    else if (S.group === 'type') put(/Creature/.test(y) ? 'Creatures' : /Planeswalker/.test(y) ? 'Planeswalkers' : /Instant/.test(y) ? 'Instants' : /Sorcery/.test(y) ? 'Sorceries' : /Artifact/.test(y) ? 'Artifacts' : /Enchantment/.test(y) ? 'Enchantments' : 'Battles', i);
    else put((c.c || '').length > 1 ? 'Several colors' : c.c ? COLOUR[c.c] : 'No color', i);
  }
  const ORD = { job: ['fun', 'mana', 'draw', 'ans', 'lands'], cost: ['0 and 1 mana', '2 mana', '3 mana', '4 mana', '5 mana', '6 mana', '7 mana and more', 'Lands'], type: ['Creatures', 'Planeswalkers', 'Instants', 'Sorceries', 'Artifacts', 'Enchantments', 'Battles', 'Lands'], colour: ['White', 'Blue', 'Black', 'Red', 'Green', 'Several colors', 'No color', 'Lands'] }[S.group];
  const SAY = { Creatures: 'Stay on the table and fight', Planeswalkers: 'Allies with a new trick each turn', Instants: 'Any time, also on their turns', Sorceries: 'Once, on your turn', Artifacts: 'Objects that stay on the table', Enchantments: 'Magic that stays on the table', Battles: 'Places to attack', Lands: 'Where your mana comes from' };
  return ORD.filter(k => g.has(k)).map(k => {
    const l = g.get(k).sort((a, b) => (isBasic(card(a)) - isBasic(card(b))) || card(a).v - card(b).v || a.localeCompare(b));
    let n = k, w = SAY[k] || '';
    if (S.group === 'job') { n = JOB_NAME[k][0]; w = JOB_NAME[k][1]; if (k === 'fun') { n = funName(v); if (v.dir.thinMain) w = v.src === '0' ? 'What fits best from your cards' : 'What fits best'; } }
    return { k, n, w, l, c: l.reduce((s, i) => s + v.m[i], 0) };
  });
}
/** What the cards to buy cost: ", about $40 (3 have no price)"; without any price only why. */
const costSay = s => s.cash ? `, about $${Math.round(s.cash)}${s.noPrice ? `<i class="np" title="The sum is without ${s.noPrice === 1 ? 'it' : 'them'}"> (${s.noPrice} ${s.noPrice === 1 ? 'has' : 'have'} no price)</i>` : ''}` : `<i class="np">&middot; ${noPriceWord() || (s.noPrice === 1 ? 'price not known' : 'prices not known')}</i>`;
function step3() {
  const v = now(), s = stats(v), max = Math.max(...s.curve, 1), lab = ['0', '1', '2', '3', '4', '5', '6', '7+'];
  const hi = (t, x) => S.hi && S.hi[0] === t && String(S.hi[1]) === String(x), busy = S.busy;
  const last = S.undo.length ? `<button type="button" class="btn ghost sm" data-k="undo" ${act('undo')} title="Take back the last change">${ic('undo')} Undo</button>` : '';
  const vt = S.vers.length > 1 ? `<div class="vt seg" data-k="vt" role="group" aria-label="Versions">${S.vers.map((x, i) => `<button type="button" ${act('ver', i)} aria-pressed="${!S.cmp && i === S.cur}" title="${esc(x.name)}">Version ${i + 1}</button>`).join('')}</div>` : '';
  const own = [['yours', 'Yours', s.own.yours, 'check'], ['deck', 'In decks you ticked', s.own.deck, 'decks'], ['basic', hasCards ? 'Basic lands to add' : 'Basic lands', s.own.basic, 'collection'], ['get', 'to buy', s.own.get, 'cart']].filter(x => x[2] || x[0] === 'get');
  const dirty = Object.keys(S.adj).length || advKey() !== v.adv;
  const say = S.say || (S.cmp ? '' : deckSay(v));
  return `<div class="hd" data-k="hd"><div class="hn"><input class="dname" id="dname" value="${esc(S.name || v.name)}" maxlength="90" aria-label="Name of the deck" spellcheck="false">${vt}</div><span class="say ${say ? /^Saved in your Deck Library/.test(say) ? 'done' : '' : 'soft'}" role="status" title="${esc(say)}">${esc(say || (phone() ? 'Ready to play.' : 'Ready to play. Point at a card to see what it does here.'))}</span><div class="acts"><button type="button" class="btn adv ${S.open === 'adv' ? 'on' : ''}" ${act('open', 'adv')} aria-expanded="${S.open === 'adv'}" title="Change lands, ramp, card draw, removal, must-have cards and more">${ic('sliders')} Advanced</button><button type="button" class="btn" ${act('another')} ${busy ? 'disabled' : ''} title="The same wishes, other cards">${busy === 'another' ? '<span class="spinner"></span>' : ic('shuffle')} Another version</button><button type="button" class="btn artb" ${act('art')} ${busy || S.cmp ? 'disabled' : ''} title="Go through the deck and choose the picture of each card">${glyph('art')} Choose art</button><span class="mw"><button type="button" class="btn" ${act('more')} aria-haspopup="menu" aria-expanded="${S.open === 'more'}">More ${ic('chev')}</button>${S.open === 'more' ? `<div class="menu" role="menu"><button type="button" role="menuitem" ${act('test')}>${ic('flask')} Test it <i>many quick games by the computer</i></button>${hasCards ? `<button type="button" role="menuitem" ${act('dlg', 'pull')}>${ic('collection')} Pull list <i>where each of your cards is</i></button>` : ''}<button type="button" role="menuitem" ${act('copy')}>${ic('import')} Copy list</button></div>` : ''}</span><button type="button" class="btn" ${act('save')} ${S.saved ? 'title="Saved in your Deck Library"' : ''}>${ic(S.saved ? 'check' : 'save')} ${S.saved ? 'Saved' : 'Save'}</button><button type="button" class="btn ${S.cmp || S.open === 'adv' ? '' : 'primary'}" ${act('play')} title="Saves it and opens Play with this deck">${ic('play')} Play it</button></div></div>
  <div class="panel strp" data-k="strp"><div class="cv" role="group" aria-label="What the cards cost"><span class="lb">What cards cost</span>${s.curve.map((n, i) => `<button type="button" ${act('hi', 'cost:' + i)} aria-pressed="${hi('cost', i)}" title="${n} card${n === 1 ? ' costs' : 's cost'} ${lab[i]} mana. Click to see only those."><i style="height:${Math.round(26 * n / max) + 2}px"></i><b>${lab[i]}</b></button>`).join('')}</div>
   <div class="fx"><span class="lb">Average cost</span><b>${s.avg.toFixed(1)}</b></div>
   <div class="fx"><span class="lb">Strength</span><b title="Players rate decks from 1 (just for fun) to 5 (no limits). This is number ${v.bracket}. ${esc(v.reasons.join(' '))}">${strengthName(v.br)} <i>${v.bracket === v.br ? '' : v.bracket < v.br ? 'but only reaches ' : 'counts as '}Bracket ${v.bracket}<span class="bnm"> · ${bracketName(v.bracket)}</span></i></b></div>
   <div class="ow" role="group" aria-label="Your cards">${own.map(([k, t, n, i]) => `<button type="button" data-k="ow-${k}" ${act('hi', 'own:' + k)} aria-pressed="${hi('own', k)}" class="mk o-${k}" ${k === 'get' && !n ? 'disabled' : 'title="Click to see only these"'}>${ic(i)}${k === 'get' && !n ? 'Nothing to buy' : `<b>${n}</b> ${t}${k === 'get' ? costSay(s) : ''}`}</button>`).join('')}${s.own.get ? showPrices() : ''}${s.own.get ? `<button type="button" class="btn sm shopb" data-k="shopb" ${act('dlg', 'shop')}>${ic('cart')} Shopping list</button>` : ''}</div></div>
  <div class="s3g" data-k="s3g"><aside class="panel side" id="side" data-keep aria-live="off"></aside><section class="panel dlist" id="deck">${S.cmp ? cmpView() : S.open === 'adv' ? `<div class="rh" data-k="rha"><h2>Advanced: customize every part</h2><span class="dim">The numbers of this deck. Change some, then look at what it would swap.</span><span class="grow"></span><button type="button" class="btn" ${act('open', '')}>Back to the deck</button><button type="button" class="btn primary" ${act('rebuild')} ${dirty && fits() && !busy ? '' : 'disabled'} ${fits() ? dirty ? '' : 'title="Change something first"' : 'title="The deck must have exactly 100 cards"'}>${busy === 'rebuild' ? '<span class="spinner"></span>' : ic('bolt')} ${fits() ? 'Show me the changes' : over(nums()) + ': not 100 yet'}</button></div>${fine()}`
    : `<div class="db1" data-k="db1"><span class="lb">Group by</span><div class="seg" data-k="gb" role="group" aria-label="Group by">${[['job', 'What it does'], ['cost', 'Mana cost'], ['type', 'Card type'], ['colour', 'Color']].map(([k, t]) => `<button type="button" ${act('group', k)} aria-pressed="${S.group === k}">${t}</button>`).join('')}</div><div class="seg" data-k="sa" role="group" aria-label="Show as">${[['list', 'List'], ['pics', 'Pictures']].map(([k, t]) => `<button type="button" ${act('show', k)} aria-pressed="${S.show === k}">${t}</button>`).join('')}</div>${S.hi ? `<button type="button" class="btn ghost sm" data-k="hiall" ${act('hi', '')}>${ic('close')} Show all</button>` : ''}${last}<span class="grow"></span><span class="howto" data-k="howto">${phone() ? 'Tap' : 'Click'} a card to change its art, <span>${ic('shuffle')} to keep or swap it.</span></span><div class="ta find" data-k="find"><div class="srch">${ic('search')}<input id="find" type="search" placeholder="Find or add a card" aria-label="Find or add a card" autocomplete="off" spellcheck="false"></div><div class="tal" id="tal-find" data-keep hidden></div></div></div><div class="lcols as-${S.show}" id="cols" data-keep></div>`}</section></div>`;
}
const hiHit = i => { if (!S.hi) return true; const [t, x] = S.hi, c = card(i); if (t === 'own' && isBasic(c)) { const { n, free } = ownOf(c), q = now().m[i] || 1; return x === 'yours' ? free > 0 : x === 'deck' ? free < q && n > free : x === 'basic' && n < q; } return t === 'cost' ? !isLand(c) && Math.min(7, Math.floor(c.v)) === +x : ownOf(c).k === x; };
/* how many of a card belong to what was clicked: of 11 Swamps perhaps 3 are loose and 8 in a ticked deck */
const part = (v, i) => { const q = v.m[i], c = card(i); if (!S.hi || S.hi[0] !== 'own' || !isBasic(c)) return q; const { n, free } = ownOf(c), y = Math.min(q, free), z = Math.min(q - y, n - free); return S.hi[1] === 'yours' ? y : S.hi[1] === 'deck' ? z : q - y - z; };
/* a click on Yours, In a deck, To get or a cost: only those cards stay, closed up, and each heading says how many of how many */
const picked = (v, gs) => !S.hi ? gs : gs.map(g => { const l = g.l.filter(hiHit), n = l.reduce((s, i) => s + part(v, i), 0); return { ...g, l, c: n === g.c ? g.c : `${n} of ${g.c}` }; }).filter(g => g.l.length);
const markOf = (c, q = 1) => { const o = ownOf(c), all = o.k === 'basic' && o.n >= q, boxed = all && o.free < q; return `<span class="mk o-${boxed ? 'deck' : all ? 'yours' : o.k}" title="${esc(o.w + (o.k === 'get' ? ', ' : ': ') + o.at + (o.away ? '. ' + o.away : ''))}">${boxed || o.k === 'deck' ? ic('decks') : o.k === 'yours' || all ? ic('check') : o.k === 'basic' && o.n ? `${o.n} of ${q}` : o.k === 'basic' ? '' : priceOf(c.n) == null ? priced ? '$ ?' : ic('cart') : money(priceOf(c.n))}</span>`; };
const tcgA = c => `href="${esc(link(c.n))}" target="_blank" rel="noopener"`;
/* a card line: a click opens Change art for it (Ctrl or the middle button: that exact card on TCGplayer; the panel has that link too); the small button beside it keeps or swaps the card */
const line = (i, q, more = '', btn = true) => { const c = card(i), o = ownOf(c); return `<div class="r ${btn ? '' : 'nb'} ${btn && S.pin === i ? 'pin' : ''}" data-k="r-${esc(i)}" data-c="${esc(i)}"><a class="ln" ${tcgA(c)} data-row="${esc(i)}" ${btn ? 'tabindex="-1"' : ''} aria-label="${esc(front(i))}, ${esc(o.w)}. ${btn ? 'Change its art' : 'Opens on TCGplayer'}">${cost(c)}<span class="nm ${front(i).length > 23 ? 'xl' : front(i).length > 18 ? 'l' : ''}">${q > 1 || isBasic(c) && !btn ? `<b class="qt">${q}</b> ` : ''}<span class="nt">${esc(front(i))}</span>${more}</span>${markOf(c, q)}</a>${btn ? isBasic(c) ? artBtn(i) : swBtn(i) : ''}</div>`; };
const swBtn = i => `<button type="button" class="sw" data-a="card" data-v="${esc(i)}" tabindex="-1" title="Keep or swap this card, or change its art" aria-label="Keep, swap or change the art of ${esc(front(i))}">${ic('shuffle')}</button>`;
const artBtn = i => `<button type="button" class="sw" data-a="print" data-v="${esc(i)}" tabindex="-1" title="Change art" aria-label="Change art of ${esc(front(i))}">${glyph('art')}</button>`;   // a basic land is never swapped here
function layDeck() {
  view.classList.remove('long');
  lay();
  const bx = $('#cols') || $('.pairs')?.closest('.panel') || (S.open === 'adv' ? $('#deck') : null), pn = $('#deck');
  if (!phone() && bx && (bx.scrollHeight > bx.clientHeight + 3 || pn && bx.getBoundingClientRect().bottom > pn.getBoundingClientRect().bottom + 1)) view.classList.add('long');
}
/** A long name gets smaller letters only where its column has no room for it: with room, every name in the list is one size. */
function fitNames(box) {
  const l = $$('.nm.l, .nm.xl', box).map(e => [e, e.classList.contains('xl') ? 'xl' : 'l', e.querySelector('.nt')]);
  for (const [e, k] of l) e.classList.toggle(k, false);
  const tight = l.filter(([, , t]) => t.scrollWidth > t.clientWidth);
  for (const [e, k] of tight) e.classList.toggle(k, true);
}
function lay() {
  const box = $('#cols'); if (!box) return;
  box.style.height = '0px';
  const v = now(), gs = picked(v, groups(v)), fresh = new Set(v.fresh || []), w = box.clientWidth, ph = phone(), avail = $('#deck').clientHeight - box.offsetTop - 12, tall = !ph && matchMedia('(min-height: 640px) and (min-width: 1300px)').matches;
  if (!gs.length) { box.style.height = ''; morph(box, '<p class="none">No cards like that in this deck.</p>'); return; }
  if (S.show === 'list') {
    const nc = ph ? 1 : Math.max(2, Math.min(6, Math.floor((w + 22) / (w > 1500 ? 330 : 286)))), l = place(gs, nc, ph ? 0 : S.hi ? avail / 25 : avail / 27), rh = ph ? 40 : tall ? Math.max(22.75, Math.min(30, Math.floor(avail / l.top * 4) / 4)) : 27, used = Math.max(...l.map(b => b.x + b.k));
    box.style.setProperty('--rh', rh + 'px'); box.style.setProperty('--pw', Math.max(...gs.flatMap(g => g.l).map(i => { const n = (card(i).m || []).length; return n > 4 ? 62 : n * 16; }), 16) + 'px'); box.style.setProperty('--nc', ph ? 1 : Math.max(used, Math.min(nc, 3))); box.style.height = `calc(var(--rh) * ${l.top})`;
    morph(box, l.map(b => `<section class="grp" data-k="g-${esc(b.g.k)}" style="--x:${b.x};--y:${b.y};--k:${b.k};--per:${b.per}"><div class="gh"><b>${esc(b.g.n)}</b><span class="ct2">${b.g.c}</span><i>${esc(b.g.w)}</i></div><div class="gl">${b.g.l.map(i => line(i, part(v, i), `${fresh.has(i) ? '<i class="new">new</i>' : ''}${S.keep.includes(i) || S.must.includes(i) ? `<i class="kp" title="Stays in every version">${ic('lock')}</i>` : ''}`)).join('')}</div></section>`).join(''));
    fitNames(box);
    wantPics([...v.cmd, ...Object.keys(v.m)]);
  } else {
    let cw = ph ? (w - 14) / 2 : 250, cap = 7;
    const caps = x => Math.max(ph ? 7 : 6, Math.floor((avail - 30 - x * 1.4) / (x * .15)) + 1);
    const all = x => gs.reduce((s, g) => s + Math.ceil(g.l.length / caps(x)), 0) <= Math.floor((w + 14) / (x + 14));
    if (!ph) { while (cw > 136 && !all(cw)) cw -= 3; if (!all(cw)) cw = 160; }   // as big as possible with the whole deck on one screen
    cap = caps(cw);
    box.style.setProperty('--cw', Math.floor(cw) + 'px'); box.style.height = '';
    const nc = ph ? 2 : Math.max(1, Math.floor((w + 14) / (Math.floor(cw) + 14)));
    morph(box, gs.map(g => { const k = Math.ceil(g.l.length / cap), per = Math.ceil(g.l.length / k), st = []; for (let a = 0; a < g.l.length; a += per) st.push(g.l.slice(a, a + per)); return `<section class="pg" data-k="p-${esc(g.k)}" style="--k:${Math.min(nc, st.length)}"><div class="gh"><b>${esc(g.n)}</b><span class="ct2">${g.c}</span>${st.length > 1 ? `<i>${esc(g.w)}</i>` : ''}</div><div class="pgs">${st.map(l => `<div class="stk">${l.map(i => `<div class="p ${S.pin === i ? 'pin' : ''} ${fresh.has(i) ? 'isnew' : ''}" data-k="c-${esc(i)}" data-c="${esc(i)}"><a class="pl" ${tcgA(card(i))} data-row="${esc(i)}" tabindex="-1" aria-label="${esc(i)}. Change its art">${pic(i)}</a>${part(v, i) > 1 ? `<b class="x">${part(v, i)}x</b>` : ''}${isBasic(card(i)) ? artBtn(i) : swBtn(i)}</div>`).join('')}</div>`).join('')}</div></section>`; }).join(''));
    wantPics([...v.cmd, ...gs.flatMap(g => g.l)]);
  }
  wantFacts([...v.cmd, ...Object.keys(v.m)]);
  const f = $('.pin [data-row]', box) || $('[data-row]', box);
  if (f && !box.contains(document.activeElement)) rove(f);
}
const rove = e => { $$('#cols [tabindex="0"]').forEach(x => { x.tabIndex = -1; }); e.tabIndex = 0; const b = e.parentNode.querySelector('.sw'); if (b) b.tabIndex = 0; };
/* left panel: always the same rows in the same places */
const atLine = c => { const o = ownOf(c), p = printOf(c.n); return `<span class="mk o-${o.k}">${o.k === 'get' ? ic('cart') : ic(o.k === 'deck' ? 'decks' : 'check')}</span><b>${o.w}:</b> ${esc(o.at)} <a class="lnk" ${tcgA(c)}>TCGplayer</a>${o.away ? `<small>${esc(o.away)}</small>` : ''}${S.prints[c.n] ? `<small>Your art: ${esc(String(p.set).toUpperCase())} ${esc(p.number)}${p.finish ? ', foil' : ''}</small>` : ''}`; };
const allowed = n => !S.never.includes(n) && !S.out.includes(n) && !now().m[n] && !now().cmd.includes(n) && (S.gc || !card(n).gc) && (S.cap == null || ownOf(card(n)).k !== 'get' || card(n).p != null && card(n).p <= S.cap);
function side() {
  const e = $('#side'); if (!e || !now()) return;
  const v = now(), i = S.hover ?? S.add ?? S.pin;
  if (i == null) {
    const c = v.cmd[0], fin = v.fin.filter(x => v.m[x]);
    e.className = 'panel side cmdr' + (v.cmd[1] ? ' duo' : '');
    morph(e, `<div class="big" data-k="cmdr" data-c="${esc(c)}">${pic(c, true)}</div>${v.cmd[1] ? `<div class="big b2" data-k="cmdr2" data-c="${esc(v.cmd[1])}">${pic(v.cmd[1], true)}</div>` : ''}<div class="inf" data-k="cinf"><p class="at">${v.cmd[1] ? `${esc(short(c))}. ` : ""}${atLine(card(c))}</p>${v.cmd[1] ? `<p class="at">${esc(short(v.cmd[1]))}. ${atLine(card(v.cmd[1]))}</p>` : ''}<h3>How it wins</h3><p>${esc(v.wins)}</p>${fin.length ? `<p class="fin">Finishers: ${fin.map((x, k) => `<span><button type="button" class="lnk" ${act('card', x)} data-c="${esc(x)}">${esc(x.split(',')[0])}</button>${k < fin.length - 1 ? ',' : ''}</span>`).join(' ')}</p>` : ''}<h3>Keep this opening hand</h3><p>${esc(v.hand)}</p><button type="button" class="btn sm" ${act('hand')}>${ic('hand')} Show me a hand</button><p class="tip">Point at a card to see it here. Click it to change its art. ${ic('shuffle')} keeps or swaps it.</p></div>`);
    wantPics(v.cmd);
    return;
  }
  const c = card(i), inn = v.m[i] || v.cmd.includes(i), held = S.pin === i || S.add === i, kept = S.keep.includes(i) || S.must.includes(i), lead = v.cmd.includes(i);
  e.className = 'panel side one' + (S.swap || S.add === i ? ' sw' : '');
  const row = (x, a, w) => `<button type="button" class="r3" data-k="r3-${esc(x)}" ${act(a, x)} data-c="${esc(x)}">${cost(card(x))}<span class="nm">${esc(front(x))}<small>${esc(w)}</small></span>${markOf(card(x))}</button>`;
  let low = '';
  if (S.add === i) low = S.cuts ? S.cuts.error ? `<p class="tip">${esc(S.cuts.error)}</p><button type="button" class="btn ghost sm" ${act('unadd')}>OK</button>` : `<h4>Take one out for it</h4>${S.cuts.list.map(x => row(x.name, 'addfor', x.because)).join('')}<button type="button" class="btn ghost sm" ${act('unadd')}>Don't add it</button>` : `<p class="tip"><span class="spinner"></span> Looking for what could go…</p>`;
  else if (held && S.swap && !isBasic(c)) { const l = instead(i); low = `<h4>Swap it for</h4>${l ? l.map(x => row(x, 'swapto', whyCard(x))).join('') || '<p class="tip">The builder has no other card for this job here.</p>' : '<p class="tip"><span class="spinner"></span> Looking for three others…</p>'}`; }
  else low = `<p class="tip">${held ? isBasic(c) ? 'Change how many lands there are under Advanced.' : 'Keep: it stays in every version. Swap: three other cards for the same job. Change art: another picture.' : `Click the card to change its art.${isBasic(c) ? '' : ` ${ic('shuffle')} beside it holds it here, to keep or swap it, or to see it on TCGplayer.`}`}</p>`;
  const why = S.cmp ? cmpWhy(i) : '';
  morph(e, `<div class="big" data-k="big-${esc(i)}">${pic(i, true)}</div><div class="inf" data-k="inf"><p class="why">${esc(lead ? card(i).why : inn ? whyOf(i) || 'You added it.' : S.cmp ? whyOf(i, S.cmp.b) || c.why : c.why || 'Not in this deck yet.')}</p>${why ? `<p class="cwhy">${esc(why)}</p>` : ''}<p class="at">${atLine(c)}</p>${S.add === i || S.cmp ? '' : `<div class="ks"><button type="button" class="btn sm" ${act('keep', i)} aria-pressed="${kept}" ${lead || isBasic(c) ? 'disabled' : ''} title="It stays in every version">${ic('lock')} ${kept ? 'Kept' : 'Keep'}</button><button type="button" class="btn sm" ${act('swap', i)} aria-pressed="${held && S.swap}" ${lead || isBasic(c) ? 'disabled' : ''} title="Three other cards for the same job">${ic('shuffle')} Swap</button><button type="button" class="btn sm" ${act('print', i)} title="Choose the picture you like for this card">${glyph('art')} Change art</button>${held ? `<button type="button" class="btn ghost sm" ${act('unpin')} aria-label="Let the card go" title="Let the card go">${ic('close')}</button>` : ''}</div>`}<div class="low">${S.cmp ? '' : low}</div></div>`);
  wantPics([i]);
}
const whyCard = n => card(n).why || '';
/** What could stand in for a card; null = asking the server right now. */
let askedFor = '';
function instead(i) {
  const v = now(), l = v.info[i] && v.info[i].inst;
  if (l) { const ok = l.filter(allowed); if (ok.length || v.info[i].more) return ok.slice(0, 3); }
  const key = v.id + i + S.never.length + S.out.length;
  if (askedFor !== key) {
    askedFor = key;
    const w = { ...v.wish, ...mineReq(), deck: v.m, out: i, never: [...S.never, ...S.out], keep: [] };
    delete w.slots;
    ask('swap', w).then(r => { (r.instead || []).forEach(learn); if (v.info[i]) { v.info[i].inst = (r.instead || []).map(c => c.name); v.info[i].more = true; } }, () => { if (v.info[i]) { v.info[i].inst = []; v.info[i].more = true; } }).then(() => { askedFor = ''; if (now() === v) { side(); if (phone() && document.getElementById('dbdlg')?.classList.contains('pcard')) phoneCard(); } });
  }
  return null;
}
/* before and after */
const cmpWhy = n => { const p = S.cmp.pairs.find(x => x[0] && x[0][0] === n || x[1] && x[1][0] === n); return !p ? '' : p[2] ? `${p[0] && p[1] ? p[0][0] === n ? `${front(p[1][0])} instead: ` : `Instead of ${front(p[0][0])}: ` : ''}${p[2]}` : ''; };
function effects(a, b) {
  const x = stats(a), y = stats(b), l = [], f = (t, p, q) => l.push([t, p, q]);
  if (x.avg.toFixed(1) !== y.avg.toFixed(1)) f('Average cost', x.avg.toFixed(1), y.avg.toFixed(1));
  for (const j of ['fun', 'mana', 'draw', 'ans', 'lands']) if (x.jobs[j] !== y.jobs[j]) f(j === 'fun' ? funName(b) : JOB_NAME[j][0], x.jobs[j], y.jobs[j]);
  if (x.own.get !== y.own.get) f('Cards to buy', x.own.get, y.own.get);
  if (Math.round(x.cash) !== Math.round(y.cash)) f('Price to buy', '$' + Math.round(x.cash), '$' + Math.round(y.cash));
  if (a.bracket !== b.bracket) f('Strength', bracketFull(a.bracket), bracketFull(b.bracket));
  return l;
}
const cut = (l, n) => { const per = Math.ceil(l.length / n), o = []; for (let i = 0; i < l.length; i += per) o.push(l.slice(i, i + per)); return o; };
function cmpView() {
  const { a, b, na, nb, pairs: p } = S.cmp, n = p.reduce((q, [o, i]) => q + (o || i)[1], 0), low = t => t.replace(/^V/, 'v'), ef = effects(a, b), one = x => x ? line(x[0], x[1], '', false) : '<span class="r nil"></span>', np = n > 14 ? innerWidth < 1500 ? 1 : n > 42 && innerWidth > 2200 ? 3 : 2 : 1;
  return `<div class="ch0" data-k="ch0"><h2>${esc(nb)}: ${n} card${n === 1 ? '' : 's'} changed</h2><span class="grow"></span><button type="button" class="btn" ${act('cmpno')}>Keep ${esc(low(na))}</button><button type="button" class="btn primary" ${act('cmpyes')}>Use ${esc(low(nb))}</button></div>
   <div class="efs" data-k="efs">${ef.length ? ef.map(([t, x, y]) => `<span class="ef">${esc(t)} <s>${x}</s> <b>${y}</b></span>`).join('') : '<span class="ef">Cost, jobs and price stay the same</span>'}</div>${b.off ? `<p class="hint cmpoff" data-k="off">${esc(b.off)}</p>` : ''}
   <div class="pairs" data-k="pairs" style="--np:${np}">${cut(p, np).map(l => `<div class="pc1"><div class="ph0"><b>Out</b><b>In</b></div>${l.map(([o, i, w]) => `<div class="pr" ${w ? `title="${esc(w)}"` : ''}>${one(o)}<span class="ar" aria-label="becomes">${ic('chev')}</span>${one(i)}</div>`).join('')}</div>`).join('')}</div>`;
}

/* phone: one button on the real bottom edge; the page ends above it */
function dock() {
  let e = document.getElementById('dbdock');
  const on = phone() && S.step < 3 && !['kinds', 'types', 'dirs', 'pair'].includes(S.open) && ready;
  document.documentElement.classList.toggle('docked', on);
  if (!on) { e?.remove(); return; }
  if (!e) { e = document.createElement('div'); e.id = 'dbdock'; e.className = 'dbk'; document.body.append(e); stop && e.addEventListener('click', clicked); }
  morph(e, S.step === 2 ? fits() ? goBtn('btn primary lg') : `<button type="button" class="btn primary lg" ${act('balance')}>${over(nums())}: balance it for me</button>` : `<button type="button" class="btn primary lg" ${act('toresults')} ${G.total ? '' : 'disabled'}>${G.total ? `See ${G.total.toLocaleString('en-US')} commander${G.total === 1 ? '' : 's'}` : 'No commander fits'}</button>`);
  dockSee();
}
/** "See 157 commanders" has done its work once they are on the screen. */
function dockSee() { const e = document.getElementById('dbdock'), g = S.step === 1 && $('#res'); if (e) e.hidden = !!g && g.getBoundingClientRect().top < innerHeight * .55; }

/* ---------------------------------------------------------------- windows */
function dialog(html, cls = '') {
  hidePrev();
  document.getElementById('dbdlg')?.remove();
  const d = document.createElement('dialog');
  d.id = 'dbdlg'; d.className = 'modal dbk ' + cls; d.innerHTML = html;
  document.body.append(d);
  d.addEventListener('click', e => { if (e.target === d) d.close(); else clicked(e); });
  d.addEventListener('change', changedIn);
  d.addEventListener('mouseover', pointed);
  d.addEventListener('close', () => { hidePrev(); d.remove(); });
  d.showModal();
  return d;
}
const lacks = (v, i) => isBasic(card(i)) ? Math.max(0, (v.m[i] || 0) - ownOf(card(i)).n) : ownOf(card(i)).k === 'get' ? 1 : 0;
const shopCards = () => { const v = now(); return [...v.cmd, ...Object.keys(v.m)].filter(i => lacks(v, i)).sort((a, b) => isBasic(card(a)) - isBasic(card(b)) || (priceOf(b) ?? 0) - (priceOf(a) ?? 0) || a.localeCompare(b)); };
const shopPicked = () => shopCards().filter(i => S.shop[i]).map(i => [i, lacks(now(), i)]);
const said = t => { const e = document.getElementById('shsay'); if (e) e.textContent = t; };
function shopSum() {
  const d = document.getElementById('dbdlg'), l = shopPicked(), n = l.reduce((s, x) => s + x[1], 0), no = l.filter(x => priceOf(x[0]) == null && !isBasic(card(x[0]))).length, sum = l.reduce((s, [i, q]) => s + (isBasic(card(i)) ? 0 : priceOf(i) ?? 0) * q, 0);
  d.querySelector('#shn').innerHTML = `<b>${n}</b> card${n === 1 ? '' : 's'} to buy${sum >= .5 ? `, about <b>$${Math.round(sum)}</b>${no ? ` <span class="dim">(${no} of them ${no === 1 ? 'has' : 'have'} no price)</span>` : ''}` : no ? `<span class="dim">, ${noPriceWord() || 'prices not known'}.</span> ${showPrices()}` : ''}`;
  d.querySelectorAll('[data-a=copyshop], [data-a=saveshop], [data-a=store]').forEach(b => { b.disabled = !n; });
}
const day = t => new Date(t).toLocaleDateString('en-US', { month: 'long', day: 'numeric' });
function dlg(k) {
  const v = now();
  if (k === 'shop') {
    const l = shopCards(), had = Object.keys(S.shop).length;
    S.shop = Object.fromEntries(l.map(i => [i, had && i in S.shop ? S.shop[i] : !isBasic(card(i))]));
    const item = i => `<div class="tick"><input type="checkbox" data-shop="${esc(i)}" ${S.shop[i] ? 'checked' : ''} aria-label="${esc(front(i))}">${phone() ? `<button type="button" class="lnk nmb" ${act('shopsee', i)} aria-expanded="false">` : `<a ${tcgA(card(i))} data-c="${esc(i)}">`}${lacks(v, i) > 1 ? lacks(v, i) + ' ' : ''}${esc(front(i))}${phone() ? '</button>' : '</a>'}<i class="pr">${isBasic(card(i)) ? 'a few cents' : priceOf(i) == null ? priced ? 'price not known' : '' : money(priceOf(i))}</i>${ownOf(card(i)).away ? `<small>Yours is in ${esc(card(i).away)}</small>` : ''}</div>`, bas = l.filter(i => isBasic(card(i)));
    dialog(`<div class="m-body"><h2>Shopping list</h2><p>${l.length ? 'Untick the cards you already have. The rest opens in a store in one go.' + (l.some(i => ownOf(card(i)).away) ? ' Cards in decks you did not tick count as to buy, so those decks stay whole.' : '') + (phone() ? ' Tap a name to see the card.' : ' Click a name to see that one card on TCGplayer.') : 'Nothing to buy: every card is yours.'}</p><div class="shh"><span id="shn"></span><span class="grow"></span><button type="button" class="lnk" ${act('shopall', 1)}>Tick all</button><button type="button" class="lnk" ${act('shopall', 0)}>Untick all</button></div><div class="cols2 shop">${l.filter(i => !isBasic(card(i))).map(item).join('')}</div>${bas.length ? `<h3>Basic lands you still need</h3><p class="hint">Many shops give these away. Tick them if you want to order them too.</p><div class="cols2 shop">${bas.map(item).join('')}</div>` : ''}</div><div class="m-foot"><span class="shsay" id="shsay" role="status">${prices ? `Prices are TCGplayer's, from ${day(prices)}.` : priced || coming ? 'Prices are not loaded yet.' : ''}</span><button type="button" class="btn" ${act('copyshop')}>${ic('import')} Copy list</button><button type="button" class="btn" ${act('saveshop')}>${ic('save')} Download list</button><button type="button" class="btn" ${act('store', 'ck')} title="Opens Card Kingdom with this list filled in">Card Kingdom</button><button type="button" class="btn primary" ${act('store', 'tcg')}>${ic('cart')} Open in TCGplayer</button><button type="button" class="btn ghost" ${act('close')}>Close</button></div>`, 'w sh');
    shopSum();
  }
  if (k === 'pull') {
    const g = {}, last = n => +n.startsWith('Deck: ');
    for (const i of [...v.cmd, ...Object.keys(v.m)]) for (const p of card(i).from || []) if (p.place !== 'buy' && p.place !== 'any') (g[p.place === 'deck' ? 'Deck: ' + p.deckName : p.place === 'binder' ? p.binder : 'Loose cards'] ||= []).push([i, p.count, [p.set && String(p.set).toUpperCase(), p.number, p.finish].filter(Boolean).join(' ')]);
    const tick = ([i, q, x]) => `<label class="tick"><input type="checkbox" data-t="${esc(i)}" ${S.tick[i] ? 'checked' : ''}><span data-c="${esc(i)}">${q > 1 ? q + ' ' : ''}${esc(front(i))}</span><i class="pr">${esc(x)}</i></label>`;
    dialog(`<div class="m-body"><h2>Pull list</h2><p>These are the cards of this deck that you own. Take them out and tick them off. Nothing is moved in My Collection.</p>${Object.entries(g).sort((a, b) => last(a[0]) - last(b[0])).map(([n, l]) => `<h3>${esc(n)} <span class="dim">${l.reduce((s, x) => s + x[1], 0)}</span></h3><div class="cols2">${l.sort((a, b) => a[0].localeCompare(b[0])).map(tick).join('')}</div>`).join('') || `<p>${hasCards ? 'None of these cards are yours yet.' : 'You have no cards in My Collection yet. Add them there, and this list says where each card lies.'}</p>`}</div><div class="m-foot"><button type="button" class="btn primary" ${act('close')}>Done</button></div>`, 'w');
  }
  if (k === 'hand') {
    const lib = Object.keys(v.m).flatMap(i => Array(v.m[i]).fill(i));
    for (let i = lib.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [lib[i], lib[j]] = [lib[j], lib[i]]; }
    const h = lib.slice(0, 7), n = h.filter(i => isLand(card(i))).length, body = `<h2>An opening hand</h2><p>${n} land${n === 1 ? '' : 's'}. ${n < 2 ? 'Too few: ask for a new hand.' : n < 3 ? 'Risky: keep it only with cheap cards.' : n < 5 ? 'Good: keep it.' : 'Many lands: a slow start.'}</p><div class="h7">${h.sort((a, b) => isLand(card(b)) - isLand(card(a)) || card(a).v - card(b).v).map(i => `<span data-c="${esc(i)}">${pic(i, true)}</span>`).join('')}</div>`, open = document.querySelector('#dbdlg.seven .m-body');
    if (open) open.innerHTML = body; else dialog(`<div class="m-body">${body}</div><div class="m-foot"><button type="button" class="btn" ${act('hand')}>Another hand</button><button type="button" class="btn primary" ${act('close')}>Done</button></div>`, 'w seven');   // (not "hand": the Deck Lab's sample hand has that name and its grid, the cards were tiny and the buttons as tall as the window)
    wantPics(h);
  }
}
const phoneCard = () => { side(); const h = `<div class="m-body ph1">${$('#side').innerHTML}</div><div class="m-foot"><button type="button" class="btn" autofocus ${act('close')}>Close</button></div>`, d = document.querySelector('#dbdlg.pcard'); if (d) morph(d, h); else dialog(h, 'pcard').addEventListener('close', () => { if (S.add != null) { S.add = null; S.cuts = null; } }); };
const noCards = () => dialog(`<div class="m-body"><h2>Add your cards first</h2><p>My Collection is empty, so there is nothing to build from yet. Bring a file from another app, paste a list, or add cards by name. Then come back: your choices here stay.</p></div><div class="m-foot"><button type="button" class="btn" ${act('close')}>Not now</button><button type="button" class="btn primary" ${act('tocollection')}>${ic('collection')} Open My Collection</button></div>`);

/* ---------------------------------------------------------------- doing */
const snap = () => { S.undo.push({ vers: [...S.vers], cur: S.cur, keep: [...S.keep], must: [...S.must], never: [...S.never], out: [...S.out], prints: { ...S.prints }, slots: { ...S.slots } }); if (S.undo.length > 60) S.undo.shift(); };
const advKey = () => JSON.stringify([S.must, S.never, S.cap, S.gc, mineReq()]);
const newDeck = () => Object.assign(S, { vers: [], cur: 0, undo: [], pin: null, add: null, keep: [], out: [], slots: {}, adj: {}, cap: null, gc: true, name: '', saved: false, file: null, base: null, hi: null, shop: {}, tick: {}, prints: {}, dir: null });
function chooseCmd(n) {
  hidePrev();
  S.back = null;
  const had = S.cmd === n;
  if (!had) {
    if (S.vers.length) S.last = Object.fromEntries(KEPT.map(k => [k, S[k]]));   // the deck of the commander before: one click brings it back
    const ci = card(n).ci || '';
    newDeck();
    if (S.srcBy !== 'me') S.src = S.door === 'mine' && (hasCards || cardsComing) ? '0' : 'any';   // came from "From my cards": then those cards
    S.cmd = n; S.second = null;
    S.must = S.must.filter(x => [...(card(x).ci || '')].every(y => ci.includes(y)) && x !== n);
    lastAutos = null;
  } else if (S.kinds.length && W.asked !== S.kinds.join()) S.dir = null;
  W.asked = S.kinds.join();
  go(2);
  ways(); partners(); prepare();
}
/** Something is going on; what it says when it fails. */
async function busy(what, f) {
  if (S.busy) return;
  S.busy = what; S.say = '';
  const t = setTimeout(draw, 120);   // quick answers don't flash
  if (what === 'build') draw();
  try { await f(); } catch (e) { S.say = e.message || 'That didn\'t work. Please try again.'; } finally { clearTimeout(t); S.busy = ''; draw(); }
}
const answer = r => { if (!r) throw new Error('That was stopped. Please try again.'); if (!r.cards) throw new Error(r.error || 'That didn\'t work. Please try again.'); return r; };
const addVersion = v => { S.vers = [...S.vers, v]; if (S.vers.length > 8) S.vers = S.vers.filter((x, i) => i !== (S.cur === 0 ? 1 : 0)); S.cur = S.vers.length - 1; };
async function compareWith(b, w) {
  const a = now(), r = await ask('compare', { ...w, before: a.m, after: b.m });
  if (!r.pairs) throw new Error(r.error || 'That didn\'t work. Please try again.');
  for (const p of r.pairs) { learn(p.out); learn(p.in); }
  [...r.in, ...r.out].forEach(learn);
  Object.assign(S, { pin: null, add: null, hover: null, open: '', cmp: { a, b, pairs: pairsOf(r), na: 'version ' + (S.cur + 1), nb: 'Version ' + (S.vers.length + 1) } });
  if (S.step !== 3) { S.step = 3; at = 3; push({ db: 3 }); }
  push({ db: 3, cmp: true });
  S.busy = '';
  hold();
  draw();
  if (phone()) $('#deck').scrollIntoView(); else main().scrollTop = 0;
  $('[data-a=cmpyes]')?.focus({ preventScroll: true });
}
const build = () => {
  if (!fits()) { S.fine = true; draw(); return; }
  if (!ready) return;
  S.note = '';
  busy('build', async () => {
    while (W.wait && S.step === 2) await sleep(30);   // pressed before the ways to play were there: the first of them, as the page would have shown it
    if (S.step !== 2) return;
    const w = wish(), key = keyOf(w), old = now();
    if (old && old.key === key) { go(3); return; }   // nothing changed: the same deck, with everything done to it
    const same = S.vers.findIndex(x => x.key === key);
    if (same >= 0) { S.cur = same; go(3); return; }
    const r = answer(await built(w).p || await built(w).p), v = version(r, w, { key, adv: advKey(), had: hadKey() });
    if (S.step !== 2) return;   // went back meanwhile
    Object.assign(S, { pin: null, hover: null, add: null, swap: false, hi: null, adj: {} });
    if (!old) { S.vers = [v]; S.cur = 0; S.saved = false; S.busy = ''; go(3); return; }
    if (!diff(old.m, v.m).n && old.cmd.join() === v.cmd.join()) { Object.assign(old, { key, wish: w, br: v.br, src: v.src, amt: v.amt, changed: v.changed, notes: v.notes, bracket: v.bracket, reasons: v.reasons }); S.busy = ''; go(3); S.say = 'These choices give the same 100 cards.'; draw(); return; }
    if (old.cmd.join() !== v.cmd.join()) { snap(); addVersion(v); S.saved = false; S.busy = ''; go(3); S.say = `Version ${S.vers.length}, with the new commanders. Version ${S.vers.length - 1} stays here too.`; draw(); return; }
    await compareWith(v, w);
  });
};
const another = () => busy('another', async () => {
  const a = now(), w = { ...a.wish, ...mineReq(), keep: [...new Set([...S.must, ...S.keep])], never: [...S.never, ...S.out] };
  let v = Math.max(...S.vers.filter(x => keyOf({ ...x.wish, version: 0 }) === keyOf({ ...a.wish, version: 0 })).map(x => x.v || 0)), r = null;
  for (let i = 0; i < 4; i++) { r = answer(await ask('build', { ...w, version: ++v, job: PAGEJOB })); if (diff(a.m, Object.fromEntries(r.cards.map(c => [c.name, c.count]))).n) break; }
  hear(r);
  await compareWith(version(r, a.wish, { v, key: a.key + '#' + v, adv: a.adv, had: hadKey(), br: a.br, src: a.src, amt: a.amt }), { ...w, version: v });
});
const rebuild = () => { if (!fits()) { draw(); return; } S.note = ''; busy('rebuild', async () => {
  const a = now(), w = { ...a.wish, ...mineReq(), keep: [...new Set([...S.must, ...S.keep])], never: [...S.never, ...S.out] };
  delete w.version;
  if (S.cap != null) w.cap = S.cap; else delete w.cap;
  if (S.gc) delete w.gameChangers; else w.gameChangers = false;
  const x = nums(), touched = Object.keys(S.adj).length > 0;
  const r = answer(await ask('adjust', { ...w, deck: a.m, ...(touched ? { slots: slotsFor(x.n) } : {}) }));
  hear(r);
  const b = version(r, { ...w, keep: [...S.must], never: [...S.never] }, { v: a.v, adv: advKey(), had: hadKey(), key: '', br: a.br, src: a.src, amt: a.amt, name: a.name, changed: a.changed, notes: a.notes, off: (r.changed || []).find(t => /every number/.test(t)) || '', set: touched ? { ...S.slots, ...S.adj } : null });
  if (!diff(a.m, b.m).n) { a.adv = b.adv; S.adj = {}; S.open = ''; S.say = b.off || 'The deck already fits these choices.'; return; }
  await compareWith(b, w);
}); };
/** One card out, one card in: at once on the screen, then the server works out the rest quietly. */
function edit(out, inn) {
  const v = now(), a = stats(v);
  snap();
  const m = { ...v.m };
  if (out != null) { if (m[out] > 1) m[out]--; else delete m[out]; }
  m[inn] = (m[inn] || 0) + 1;
  const b = { ...v, changed: [], notes: [], id: ++vid + '-' + Date.now(), m, info: { ...v.info, [inn]: { pile: card(inn).pile, why: card(inn).why } }, fresh: [...new Set([...(v.fresh || []).filter(x => x !== out), inn])] };
  S.vers = S.vers.map((x, i) => i === S.cur ? b : x);
  S.out = S.out.filter(x => x !== inn);
  if (out != null && !isBasic(card(out)) && !S.out.includes(out)) S.out.push(out);   // it was sent away: other versions don't bring it back
  S.keep = S.keep.filter(x => x !== out); S.must = S.must.filter(x => x !== out);
  const z = stats(b), dc = z.cash - a.cash, bits = [`Out: ${front(out)}. In: ${front(inn)}.`];
  if (a.avg.toFixed(1) !== z.avg.toFixed(1)) bits.push(`Average cost ${a.avg.toFixed(1)} to ${z.avg.toFixed(1)}.`);
  if (Math.abs(dc) >= .5) bits.push(`$${Math.round(Math.abs(dc))} ${dc < 0 ? 'cheaper' : 'more to buy'}.`);
  Object.assign(S, { say: bits.join(' '), pin: inn, add: null, cuts: null, swap: false, hover: null, saved: false });
  draw();
  refresh(b);
}
async function addCard(n) {
  Object.assign(S, { hover: null, swap: false, hi: null });
  if (now().m[n] || now().cmd.includes(n)) { S.pin = n; S.add = null; pinRow(); side(); if (phone()) phoneCard(); $(`#cols [data-k="${CSS.escape('r-' + n)}"], #cols [data-k="${CSS.escape('c-' + n)}"]`)?.scrollIntoView({ block: 'nearest' }); return; }
  S.add = n; S.pin = null; S.cuts = null;
  draw();
  if (phone()) phoneCard();
  const v = now(), w = { ...v.wish, ...mineReq(), deck: v.m, add: n, keep: [...S.must, ...S.keep] };
  delete w.slots;
  let r;
  try { r = await ask('cuts', w); } catch (e) { r = { error: e.message }; }
  if (S.add !== n || now() !== v) return;
  if (r.cuts) { r.cuts.forEach(learn); learn(r.add); S.cuts = { list: r.cuts }; } else S.cuts = { error: r.error || 'That didn\'t work.' };
  if (phone()) phoneCard(); else { side(); if (document.activeElement?.id === 'find' || !view.contains(document.activeElement)) $('#side .r3, #side .btn')?.focus({ preventScroll: true }); }
}
const theText = () => deckText(now().cmd, now().m, n => isBasic(card(n)) && !S.prints[n] ? null : printOf(n));
async function save(quiet = false) {
  const v = now(), name = (S.name || v.name).trim(), text = theText();
  if (S.saved && S.file && S.base === text) return S.file;
  const file = await saveDeckFlow(text, name, S.file, { askName: false, base: S.base });
  if (!file) return null;
  Object.assign(S, { saved: true, file, base: text, name: deckTitle(file) });
  if (!quiet) S.say = 'Saved in your Deck Library.';
  draw();
  persistNow();
  return file;
}
async function play() {
  const file = await save(true);
  if (!file) return;
  saveLobby(Object.assign(loadLobby() || {}, { youMode: 'mine', file, practice: false }));
  location.hash = '#/play';
}
const copy = async t => { let ok = false; try { await navigator.clipboard.writeText(t); ok = true; } catch { const a = document.createElement('textarea'); a.value = t; (document.getElementById('dbdlg') || document.body).append(a); a.select(); try { ok = document.execCommand('copy'); } catch { /* no clipboard */ } a.remove(); } return ok; };
const postTo = (url, fields) => { const f = document.createElement('form'); f.method = 'post'; f.action = url; f.target = '_blank'; f.rel = 'noopener'; f.hidden = true; for (const k in fields) { const e = document.createElement('input'); e.type = 'hidden'; e.name = k; e.value = fields[k]; f.append(e); } document.body.append(f); f.submit(); f.remove(); };
/** The art of the deck's cards, one after the other in the order of the page: the commander first, or this card first. Every picture picked is one step for Undo. */
async function artWalk(from = null) {
  const v = now(), l = [...new Set([...v.cmd, ...groups(v).flatMap(g => g.l)])];
  let last = null;
  closeDlg(); hidePrev();
  const cards = l.map(n => { const p = shown(n) || {}; return { name: n, set: p.set || '', number: p.number || '', finish: p.finish || '', guess: !printOf(n) }; });
  const n = await openPrintings(cards, Math.max(0, l.indexOf(from)), { one: from != null, pick: async (c, { print: p, foil: f }) => {
    const x = { set: p.set, number: p.number, finish: f ? f.finish || 'foil' : '' }, old = S.prints[c.name];
    last = c.name;
    if (old && old.set === x.set && String(old.number) === String(x.number) && (old.finish || '') === x.finish) return;
    snap();
    S.prints = { ...S.prints, [c.name]: x }; S.saved = false;
    if (!x.set) delete S.prints[c.name];   // fork: "Back to the usual art"
    draw();
  } });
  if (!n || !view || now() !== v) return;
  if (from != null || n === 1) { S.pin = last; S.hover = null; }
  S.say = n > 1 ? `${n} cards have the art you chose.` : `${front(last)} has the art you chose.`;
  draw();
}
const closeDlg = () => document.getElementById('dbdlg')?.close();
const afterWish = () => { S.say = ''; draw(); prepare(); };
const A = {
  step: v => go(+v), stepback: () => { if (history.state && history.state.dbUp) history.back(); else if (S.cmp) A.cmpno(); else go(S.step - 1, false); },
  again: () => { G.key = ''; G.err = ''; W.key = ''; if (S.step === 2) ways(); draw(); },
  kg: v => { S.kg = +v; draw(); }, cap: v => { S.cap = v === '' ? null : +v; afterWish(); }, gc: v => { S.gc = v === '1'; afterWish(); },
  restart: () => { S.back = null; const b = {}; for (const k in S0) b[k] = S[k]; for (const k in S0) if (!['group', 'show', 'decks'].includes(k)) S[k] = structuredClone(S0[k]); S.back = b; hidePrev(); push({ db: 1 }); at = 1; draw(); main().scrollTop = 0; },
  bringback: () => { const b = S.back; Object.assign(S, b, { back: null, open: '', cmp: null, busy: '' }); push({ db: S.step }); at = S.step; draw(); if (S.step === 2) { ways(); prepare(); } },
  shopsee: v => {   // on a phone: first the card, under its name, with the way to the shop below it
    const b = document.querySelector(`#dbdlg [data-a=shopsee][data-v="${CSS.escape(v)}"]`), row = b.closest('.tick'), open = !row.querySelector('.shc');
    document.querySelectorAll('#dbdlg .shc').forEach(x => { x.parentNode.querySelector('.nmb').setAttribute('aria-expanded', 'false'); x.remove(); });
    if (!open) return;
    row.insertAdjacentHTML('beforeend', `<div class="shc">${pic(v, true)}<a class="btn sm" ${tcgA(card(v))}>${ic('cart')} See it on TCGplayer</a></div>`);
    b.setAttribute('aria-expanded', 'true'); wantPics([v]); row.scrollIntoView({ block: 'nearest' });
  },
  shopall: v => { for (const i of shopCards()) S.shop[i] = v === '1'; document.querySelectorAll('#dbdlg [data-shop]').forEach(e => { e.checked = v === '1'; }); shopSum(); },
  saveshop: () => { const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([shopText(shopPicked()) + '\n'], { type: 'text/plain' })); a.download = fileName(S.name || now().name); a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 5000); said('Saved in your Downloads folder.'); },
  copyshop: async () => said(await copy(shopText(shopPicked())) ? 'Copied. Paste it in any store or app.' : 'Copying was not possible here. Use "Download list".'),
  store: async v => { const l = shopPicked(); const tcg = v === 'tcg', ok = await copy(shopText(l)), url = tcg ? tcgList(l) : CARD_KINGDOM;
    let done = false;
    // through the server the page opens in the player's own browser, where they are signed in at the store; a link this long can't be handed over directly
    try { done = !!(await post('/api/app/open-store', tcg ? { store: 'tcgplayer', url } : { store: 'cardkingdom', c: ckFields(l).c })).ok; } catch { /* the phone app, an older server */ }
    if (!done) { if (tcg) window.open(url, '_blank', 'noopener'); else postTo(CARD_KINGDOM, ckFields(l)); }
    said(`${tcg ? 'TCGplayer' : 'Card Kingdom'} opens with your list filled in.${ok ? ' It is copied too, in case the box there is empty.' : ''}`); },
  door: v => { if (v !== S.door && (v === 'mine' || S.door === 'mine')) Object.assign(G, { key: '', items: [], got: false, total: 0 });   // another question: not the old answer under the new heading
    S.door = v; S.open = ''; S.page = 0; draw(); if (v === 'know' && !phone()) $('#q')?.focus(); },
  byname: () => { Object.assign(S, { door: 'know', q: S.kq.trim(), kq: '', kinds: [], open: '', page: 0 }); draw(); if (!phone()) $('#q')?.focus(); },
  kind: v => { const type = v.startsWith('t:'); S.back = null; S.kinds = S.kinds.includes(v) ? S.kinds.filter(x => x !== v) : [...S.kinds.filter(x => !type || !x.startsWith('t:')), v].slice(-2); S.open = ''; S.kq = ''; S.page = 0; draw(); },
  open: v => { S.open = S.open === v ? '' : v; S.kg = 0; S.tg = ''; S.tq = ''; if (v === 'adv') { S.cmp = null; S.hover = null; } draw(); if (v && !phone()) ($('#tq, #pq') || $('.kg[aria-selected=true]') || $('.res button, #deck .stp button:not(:disabled)'))?.focus({ preventScroll: true }); if (phone() && v && v !== 'more') $('#res, #deck')?.scrollIntoView(); },
  col: v => { S.cols = pressed(S.cols, v); S.page = 0; draw(); }, level: v => { S.level = S.level === +v ? 0 : +v; S.page = 0; draw(); },
  tg: v => { S.tg = v; S.tq = ''; draw(); if (phone()) $('#res').scrollIntoView(); else focusOn(['tg', v]); },
  nameonly: () => { Object.assign(S, { kinds: [], cols: [], level: 0, page: 0 }); draw(); },
  askprices: () => { askPrices = true; document.getElementById('dbdlg')?.close(); draw(); $('.dbpr')?.scrollIntoView({ block: 'nearest' }); $('.dbpr [data-a=prices]')?.focus({ preventScroll: true }); },
  prices: v => { askPrices = false; if (+v) { noPrices = false; if (!insightsOn()) setInsights(true); else getPrices(true); } else setInsights(false); draw(); },
  clear: () => { Object.assign(S, { kinds: [], cols: [], level: 0, q: '', kq: '', own: false, page: 0 }); draw(); },
  page: v => { S.page = Math.max(0, S.page + +v); fillGrid(); if (phone()) $('#res').scrollIntoView(); },
  surprise: async () => { let r; try { r = await ask('commanders', { ...listReq(), page: 0, size: 60 }); } catch { return; } const l = r.commanders || []; if (!l.length) return; l.forEach(learn); chooseCmd(l[Math.floor(Math.random() * l.length)].name); },
  cmd: chooseCmd, toresults: () => $('#res').scrollIntoView({ block: 'start', behavior: 'smooth' }),
  second: v => { S.second = v || null; S.open = ''; S.dir = null; lastAutos = null; S.must = S.must.filter(x => x !== v); W.key = ''; draw(); ways(); },
  dir: v => { S.dir = v; S.open = ''; afterWish(); }, otherdir: v => { const w = (W.ways || []).find(d => d.id === v); S.dir = w ? dirKey(w) : v + '||'; S.open = ''; afterWish(); },
  src: v => { if (v === '0' && !hasCards && !cardsComing) { noCards(); return; } S.src = v; S.srcBy = 'me'; afterWish(); }, tocollection: () => { closeDlg(); location.hash = '#/collection'; },
  br: v => { S.br = +v; afterWish(); }, fine: () => { S.fine = !S.fine; draw(); if (S.fine) $('.ft').scrollIntoView({ block: 'nearest', behavior: 'smooth' }); },
  minus: v => count(v, -1), plus: v => count(v, 1), auto: v => { const o = { ...slotsNow() }; delete o[v]; setSlots(o); S.note = ''; draw(); prepare(); },
  balance: () => { const x = nums(); setSlots(balanced(x.auto, slotsNow(), x.low, x.lead)); const y = nums(); S.note = y.ok ? `Balanced: ${SLOTS.map(([id, t]) => `${y.n[id]} ${t.toLowerCase()}`).join(', ')}, and ${y.fun} for the fun part.` : ''; S.noteFun = y.fun; draw(); prepare(); },
  unmust: v => { S.note = ''; S.must = S.must.filter(x => x !== v); afterWish(); }, unnever: v => { S.never = S.never.filter(x => x !== v); afterWish(); }, build, rebuild, another,
  cmpyes: () => { const { b, a } = S.cmp; snap(); b.fresh = diff(a.m, b.m).in.filter(x => !isBasic(card(x[0]))).map(x => x[0]); if (b.set) S.slots = b.set; addVersion(b); S.adj = {}; Object.assign(S, { dir: b.dir.key, br: b.br, src: b.src, amt: b.amt, cmp: null, saved: false }); if (!b.key) b.key = keyOf(wish()); S.say = `Version ${S.cur + 1} it is. New cards are marked. Version ${S.cur} stays here too.`; leaveCmp(); draw(); },
  cmpno: () => { const adv = !S.cmp.b.key; Object.assign(S, { cmp: null, say: '', hover: null, pin: null }); if (adv) S.open = 'adv'; leaveCmp(); draw(); },
  ver: v => { const x = S.vers[+v]; if (!x) return; Object.assign(S, { cmp: null, cur: +v, pin: null, hover: null, add: null, say: '', dir: x.dir.key, br: x.br, src: x.src, amt: x.amt, adj: {}, saved: !!S.base && S.base === deckText(x.cmd, x.m, n => isBasic(card(n)) && !S.prints[n] ? null : printOf(n)) }); if (x.stale || x.had !== hadKey()) { x.had = hadKey(); refresh(x); } draw(); },
  group: v => { S.group = v; draw(); }, show: v => { S.show = v; draw(); }, hi: v => { S.hi = !v || S.hi && S.hi.join(':') === v ? null : v.split(':'); S.open = ''; if (S.cmp) { S.cmp = null; leaveCmp(); } draw(); },
  card: v => { Object.assign(S, { pin: v, add: null, swap: false, hover: null }); pinRow(); if (phone()) phoneCard(); else side(); }, unpin: () => { S.pin = S.hover = null; S.swap = false; pinRow(); side(); },
  keep: v => { S.pin = v; if (S.keep.includes(v) || S.must.includes(v)) { S.keep = S.keep.filter(x => x !== v); S.must = S.must.filter(x => x !== v); } else S.keep.push(v); persist(); layDeck(); if (phone()) phoneCard(); else side(); },
  swap: v => { S.swap = S.pin === v ? !S.swap : true; S.pin = v; S.hover = null; pinRow(); if (phone()) phoneCard(); else { side(); $('[data-a=swapto]')?.focus({ preventScroll: true }); } },
  swapto: v => { const o = S.pin; closeDlg(); edit(o, v); }, addfor: v => { const n = S.add; S.add = null; closeDlg(); edit(v, n); }, unadd: () => { S.add = null; S.cuts = null; closeDlg(); draw(); $('#find')?.focus({ preventScroll: true }); },
  print: v => artWalk(v), art: () => artWalk(),
  undo: () => { const u = S.undo.pop(); if (!u) return; Object.assign(S, u, { say: 'Undone.', pin: null, hover: null, add: null, cmp: null, saved: false }); draw(); if (now()?.stale) refresh(now()); },
  more: () => { S.open = S.open === 'more' ? '' : 'more'; draw(); $('.menu button')?.focus(); }, dlg: v => { S.open = ''; draw(); dlg(v); }, hand: () => dlg('hand'), close: closeDlg,
  copy: async () => { S.open = ''; S.say = await copy(theText()) ? 'The list is copied. Paste it anywhere.' : 'Copying was not possible here.'; draw(); },
  save: () => save(), play, test: async () => { S.open = ''; const f = await save(true); if (f) location.hash = '#/lab?tab=test&pick=1&deck=' + encodeURIComponent(f); },
};
const leaveCmp = () => { hold(); const s = history.state || {}; if (s.cmp) history.replaceState({ ...s, cmp: false }, ''); };
function count(id, d) {
  const x = nums(), next = stepped(x.auto, slotsNow(), x.low, x.lead, id, d);
  if (!next) return;
  setSlots(next);
  const y = nums(), g = y.fun - x.fun;
  S.note = g ? `${Math.abs(d) > 1 ? (d > 0 ? 'More: ' : 'Fewer: ') + y.n[id] : d > 0 ? 'One more' : 'One less'} ${Math.abs(d) > 1 ? SLOTS.find(s => s[0] === id)[1].toLowerCase() : ONE_OF[id]}, so the fun part ${g > 0 ? 'gets' : 'gives'} ${Math.abs(g) > 1 ? Math.abs(g) + ' cards' : 'one card'}: it has ${y.fun} now.` : ''; S.noteFun = y.fun;
  draw(); prepare();
}
const pinRow = () => { $$('#cols .pin').forEach(e => e.classList.remove('pin')); if (S.pin != null) $$('#cols [data-c]').forEach(e => { if (e.dataset.c === S.pin) e.classList.add('pin'); }); };

/* ---------------------------------------------------------------- clicks, keys, the pointer */
let lastBuy = 0;
function clicked(e) {
  const b = e.target.closest('[data-a]');
  if (b) { if (b.disabled) return; e.preventDefault(); A[b.dataset.a]?.(b.dataset.v); return; }
  if (e.target.closest('.few') && S.src !== 'few') { pickFew(); prepare(); return; }
  const own = !(e.ctrlKey || e.metaKey || e.shiftKey) && e.target.closest('#cols .r:not(.nb) > a.ln, #cols .p > a.pl');
  if (own) { e.preventDefault(); if (!document.querySelector('.pr-dlg')) artWalk(own.dataset.row); return; }   // (a double click opens it once)
  const buy = e.target.closest('a[target=_blank]');
  if (buy) { if (Date.now() - lastBuy < 700) e.preventDefault(); lastBuy = Date.now(); return; }   // a double click opens the shop once
  if (S.open === 'more' && !e.target.closest('.mw')) { S.open = ''; draw(); }
}
function changedIn(e) {
  const t = e.target;
  if (t.id === 'own') { S.own = t.checked; S.page = 0; draw(); }
  if (t.dataset.deck) { S.decks[t.dataset.deck] = t.checked; G.key = ''; S.page = 0; if (S.step === 2) { W.key = ''; ways(); } afterWish(); }
  if (t.dataset.t) { S.tick[t.dataset.t] = t.checked; persist(); }
  if (t.dataset.n) { const n = parseInt(t.value, 10), v = nums().n[t.dataset.n]; if (n >= 0 && n !== v) count(t.dataset.n, n - v); t.value = nums().n[t.dataset.n]; }
  if (t.id === 'dname') { const n = t.value.trim().slice(0, 90); if (n !== (S.name || now().name)) { S.name = n; S.saved = false; } draw(); }
  if (t.dataset.shop) { S.shop[t.dataset.shop] = t.checked; shopSum(); }
}
/* type and pick */
const TA = { seq: 0, list: [] };
let taTimer = 0;
function typeahead(inp) {
  const box = document.getElementById('tal-' + inp.id), q = inp.value.trim();
  clearTimeout(taTimer);
  if (q.length < 2) { box.hidden = true; TA.seq++; return; }
  taTimer = setTimeout(async () => {
    const me = ++TA.seq;
    let r;
    try { r = await ask('cards', { commanders: at === 3 ? now().cmd : leads(null), text: q, size: 8, ...mineReq() }); } catch { return; }
    if (me !== TA.seq || !document.contains(inp)) return;
    const v = at === 3 ? now() : null;
    r.cards.forEach(c => { const old = v && v.m[c.name] ? { ...card(c.name) } : null; learn(c); if (old) K.set(c.name, { ...K.get(c.name), why: old.why, have: old.have, from: old.from }); });
    TA.list = r.cards.map(c => c.name); TA.q = q;
    morph(box, r.cards.map((c, i) => `<button type="button" data-k="ta-${esc(c.name)}" data-pick="${esc(c.name)}" data-c="${esc(c.name)}" class="${i ? '' : 'hi'}" tabindex="-1">${cost(card(c.name))}<span class="nm">${esc(front(c.name))}</span><i>${v ? v.m[c.name] ? 'in this deck' : 'add' : hasCards && ['yours', 'deck'].includes(card(c.name).mk) ? 'yours' : ''}</i></button>`).join('') + (r.none ? `<span class="none">${esc(r.none)}</span>` : ''));
    box.hidden = document.activeElement !== inp;
  }, 90);
}
/** Enter pressed before the list was there: the box is free for the next name at once, the best hit goes in when the answer comes. */
async function quickPick(inp) {
  const q = inp.value.trim();
  if (q.length < 2) return;
  clearTimeout(taTimer); TA.seq++;
  inp.value = ''; document.getElementById('tal-' + inp.id).hidden = true;
  const step = S.step;
  let r;
  try { r = await ask('cards', { commanders: at === 3 ? now().cmd : leads(null), text: q, size: 8, ...mineReq() }); } catch { return; }
  if (S.step !== step || !view || !$('#' + inp.id)) return;
  const c = (r.cards || [])[0];
  if (!c) { if (!inp.value) inp.value = q; typeahead(inp); return; }
  const v = at === 3 ? now() : null; if (!v || !v.m[c.name]) learn(c);
  pick(inp, c.name, true);
}
function pick(inp, n, late = false) {
  if (!late) { inp.value = ''; document.getElementById('tal-' + inp.id).hidden = true; }
  S.note = '';
  if (inp.id === 'find') { addCard(n); return; }
  const l = inp.id === 'must' ? ['must', 'never'] : ['never', 'must'];
  if (!S[l[0]].includes(n)) S[l[0]] = [...S[l[0]], n];
  S[l[1]] = S[l[1]].filter(x => x !== n);
  if (l[0] === 'never') S.keep = S.keep.filter(x => x !== n); else S.out = S.out.filter(x => x !== n);
  afterWish();
  if (!late) $('#' + inp.id)?.focus({ preventScroll: true });
}
/* the money slider: moving it picks "up to a price" at once, nothing is drawn again while it moves */
let drawSoon = 0;
const pickFew = () => { S.src = 'few'; S.srcBy = 'me'; S.say = ''; cancelAnimationFrame(drawSoon); drawSoon = requestAnimationFrame(() => draw()); };   // the slider moves many times a second: drawn once for each picture on the screen
const setAmt = (n, from) => { S.amt = Math.max(1, Math.min(5000, n)); const r = $('#amt'), i = stopOf(S.amt); if (from !== 'r') r.value = i; r.style.setProperty('--p', i / (STOPS.length - 1) * 100 + '%'); r.setAttribute('aria-valuetext', '$' + S.amt); if (from !== 't') $('#amtn').value = S.amt; pickFew(); prepare(); };
let typeTimer = 0;
const typed = () => { clearTimeout(typeTimer); typeTimer = setTimeout(() => { S.page = 0; draw(); }, 110); };

let ht = 0;
/* After the page has changed under a pointer that stands still, the card that happens to lie there is not "pointed at": first the hand moves. */
let px = -1, py = -1, still = false;
const hold = () => { still = true; clearTimeout(ht); };
function moved(e) {
  const far = Math.abs(e.clientX - px) + Math.abs(e.clientY - py);
  if (still) { if (far < 6) return; still = false; px = e.clientX; py = e.clientY; if (view && view.contains(e.target)) pointed(e); return; }
  px = e.clientX; py = e.clientY;
}
const hidePrev = () => { const p = document.getElementById('dbprev'); if (p) p.hidden = true; };
/* pointing: in the finished deck the big picture is at the left; elsewhere it appears beside the pointer */
function pointed(e) {
  if (still || phone() || !matchMedia('(hover: hover)').matches) return;
  const c = e.target.closest?.('[data-c]'), n = c && c.dataset.c, inDeck = c && S.step === 3 && c.closest('#cols, .pairs') && !c.closest('dialog'), inSide = e.target.closest?.('#side');
  clearTimeout(ht);
  if (inDeck) { ht = setTimeout(() => { if (S.hover !== n) { S.hover = n; side(); } }, 70); hidePrev(); return; }
  if (S.step === 3 && S.hover != null && !inSide) ht = setTimeout(() => { S.hover = null; if (view) side(); }, 120);
  else if (S.step === 3 && S.hover != null && S.pin != null && inSide && S.hover !== S.pin) { S.hover = null; side(); return; }
  if (!c || c.closest('.wp, .big')) { hidePrev(); return; }
  const b = c.getBoundingClientRect(), room = c.closest('#res .grid') ? $('#res').getBoundingClientRect().left - 18 : 0;   // the commanders: beside the list, so none of them (nor a "78 of 100") is covered while the mouse goes along
  const h = Math.min(586, innerHeight - 16, room > 260 ? Math.floor(room * 680 / 488) : 9999), w = Math.round(h * 488 / 680), x = room > 260 ? room - w + 6 : b.right + 12 + w < innerWidth ? b.right + 12 : b.left - w - 12;
  ht = setTimeout(() => {
    if (!document.contains(c)) return;
    const box = c.closest('dialog') || document.body;
    let p = document.getElementById('dbprev');
    if (!p) { p = document.createElement('div'); p.id = 'dbprev'; p.className = 'dbk prev'; p.setAttribute('aria-hidden', 'true'); }
    if (p.parentNode !== box) box.append(p);
    p.innerHTML = pic(n, true);
    p.style.width = w + 'px'; p.style.left = Math.max(6, x) + 'px'; p.style.top = Math.max(8, Math.min(innerHeight - h - 8, b.top - 30)) + 'px';
    p.hidden = false;
    wantPics([n]);
  }, 180);
}
function wire(on) {
  on(document, 'mousemove', moved, { capture: true, passive: true });
  on(document, 'mousedown', e => { if (!still) { px = e.clientX; py = e.clientY; } }, { capture: true });
  on(view, 'click', clicked);
  on(view, 'change', changedIn);
  on(document, 'mouseover', e => { if (view.contains(e.target)) pointed(e); else if (!e.target.closest?.('dialog')) hidePrev(); });
  on(document, 'mousedown', e => {
    const b = e.target.closest('[data-pick]');
    if (b) { e.preventDefault(); if (e.button === 0) pick(b.closest('.ta').querySelector('input'), b.dataset.pick); }
    else $$('.tal').forEach(x => { if (!x.parentNode.contains(e.target)) x.hidden = true; });
    hidePrev();
  });
  on(document, 'click', e => { if (S.open === 'more' && !view.contains(e.target)) { S.open = ''; draw(); } });
  on(document.querySelector('.nav') || document, 'click', e => { const a = e.target.closest('a[data-route="builder"]'); if (a && S.step !== 1 && /^#\/builder/.test(location.hash)) go(1); });
  on(main(), 'scroll', () => { hidePrev(); if (phone()) dockSee(); }, { passive: true });
  on(view, 'focusout', e => { if (e.target.id === 'amtn') e.target.value = S.amt; if (e.target.closest?.('.ta')) setTimeout(() => { const t = e.target.closest('.ta')?.querySelector('.tal'); if (t && !t.parentNode.contains(document.activeElement)) t.hidden = true; }, 150); });
  on(view, 'focusin', e => {
    const r = e.target.closest?.('#cols [data-c], .pairs [data-c]');
    if (r && !phone() && e.target.matches(':focus-visible')) { S.hover = r.dataset.c; side(); }
    if (e.target.closest?.('.ta') && e.target.value) typeahead(e.target);
  });
  on(view, 'input', e => {
    const t = e.target;
    if (t.id === 'amt') setAmt(STOPS[+t.value], 'r');
    else if (t.id === 'amtn') { const n = parseInt(t.value.replace(/\D/g, ''), 10); if (n) setAmt(n, 't'); }
    else if (t.id === 'q') { S.q = t.value; S.open = ''; typed(); }
    else if (t.id === 'kq') { S.kq = t.value; draw(); }
    else if (t.id === 'pq') { P.q = t.value; draw(); }
    else if (t.id === 'tq') { S.tq = t.value; draw(); }
    else if (['must', 'never', 'find'].includes(t.id)) typeahead(t);
  });
  on(document, 'keydown', e => {
    const t = e.target;
    if (document.querySelector('dialog[open]') || !(t === document.body || view.contains(t))) return;
    if (t.closest?.('.ta') && t.tagName === 'INPUT') {
      const box = document.getElementById('tal-' + t.id), b = box.hidden ? [] : $$('[data-pick]', box), i = b.findIndex(x => x.classList.contains('hi'));
      if ((e.key === 'ArrowDown' || e.key === 'ArrowUp') && b.length) { e.preventDefault(); b[i]?.classList.remove('hi'); b[(i + (e.key === 'ArrowDown' ? 1 : -1) + b.length) % b.length].classList.add('hi'); return; }
      if (e.key === 'Enter') { e.preventDefault(); if (b[i] && TA.q === t.value.trim()) pick(t, b[i].dataset.pick); else quickPick(t); return; }
    }
    if (e.key === 'Enter' && t.id === 'kq') { const h = wordHits(S.kq, Object.values(KIND), types)[0]; if (h) { A.kind(h); $('#kq')?.focus(); } else if (S.kq.trim().length > 1) A.byname(); return; }
    if (e.key === 'Enter' && t.id === 'tq') { e.preventDefault(); const b = S.tq.trim() && $('#allt [data-a=kind]:not(:disabled)'); if (b) A.kind(b.dataset.v); return; }
    if (e.key === 'Enter' && t.id === 'pq') { e.preventDefault(); const b = P.q.trim() && $('.pairg [data-a=second]'); if (b) A.second(b.dataset.v); return; }
    if (e.key === 'Enter' && t.id === 'q') { e.preventDefault(); if (typeTimerBusy()) enterFor = S.q; else if (G.items[0] && S.q.trim()) chooseCmd(G.items[0].name); return; }
    if (e.key === 'Enter' && (t.id === 'amtn' || t.id === 'dname' || t.dataset.n)) { t.blur(); return; }
    if (e.key === 'Escape') {
      const l = $$('.tal').find(x => !x.hidden);
      if (l) { l.hidden = true; e.preventDefault(); } else if (S.open === 'types' && S.tq) { S.tq = ''; draw(); e.preventDefault(); } else if (S.open) { const o = S.open; S.open = ''; draw(); focusOn(o === 'more' ? ['more', ''] : ['open', o]); e.preventDefault(); }
      else if (S.cmp) { A.cmpno(); e.preventDefault(); } else if (S.pin != null || S.add != null) { S.add = null; A.unpin(); e.preventDefault(); } else if (S.hi) { A.hi(''); e.preventDefault(); }
      hidePrev();
      return;
    }
    if (S.open === 'more' && /^Arrow(Up|Down)$/.test(e.key) && t.closest('.menu')) { e.preventDefault(); const l = $$('.menu button'); l[(l.indexOf(t) + (e.key === 'ArrowDown' ? 1 : -1) + l.length) % l.length].focus(); return; }
    const r = t.closest?.('#cols [data-c]')?.querySelector('[data-row]');
    if (r && /^Arrow/.test(e.key) && !e.altKey) {
      e.preventDefault();
      const all = $$('#cols [data-row]'), b = r.getBoundingClientRect();
      let n = null;
      if (e.key === 'ArrowDown') n = all[all.indexOf(r) + 1]; else if (e.key === 'ArrowUp') n = all[all.indexOf(r) - 1];
      else { const s = e.key === 'ArrowRight' ? 1 : -1; let bd = 1e9; for (const x of all) { const q = x.getBoundingClientRect(), dx = (q.left - b.left) * s; if (dx < 20) continue; const d = dx * 3 + Math.abs(q.top - b.top); if (d < bd) { bd = d; n = x; } } }
      if (n) { rove(n); n.focus(); }
    }
  });
  on(window, 'popstate', e => {
    const s = e.state;
    if (!s || !s.db || !/^#\/builder/.test(location.hash)) return;
    if (s.db === 2 && !S.cmd || s.db === 3 && !now()) return;
    closeDlg();
    const was = S.step;
    Object.assign(S, { cmp: null, open: '', hover: null, say: '', step: s.db, busy: '', add: null });
    at = s.db;
    draw();
    if (was !== s.db) main().scrollTop = 0;
    if (s.db === 2) { ways(); partners(); prepare(); }
  });
  let rt = 0;
  on(window, 'resize', () => { clearTimeout(rt); rt = setTimeout(draw, 80); });
  on(window, 'collection-changed', async () => { BUILT.clear(); CNT.clear(); await collection(); G.key = ''; W.key = ''; draw(); if (S.step === 2) { ways(); prepare(); } if (now()) refresh(now()); });
  on(window, 'pagehide', persistNow);
}
const typeTimerBusy = () => { if (JSON.stringify({ ...listReq(), page: S.page, size: G.per }) === G.shown && G.got) return false; return true; };
/** For the browser checks. */
export const peek = { S, K, G, W, P, BUILT, nums, now, wish, stats, ownOf, card, shopPicked, theText, A, isReady: () => ready };
