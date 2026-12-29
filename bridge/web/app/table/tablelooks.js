// Proliferate fork: sleeves, playmats and foils on the table (common/looks.js has everyone's choices). The styles are at the
// end of table.css and in foil.css. GPL-3.0-or-later; see NOTICE.md.
import { createHands } from './hands.js';
import { lookOf, lookSettings, onLooks, isHosting, noteMatShape } from '../common/looks.js';
import { myProxy } from '../common/proxies.js';
import { setProxies } from './images.js';

const url = u => (u ? `url("${u}")` : '');

export function createTableLooks(ctx, { root, signal, still }) {
  if (!document.querySelector('link[data-foil]')) {
    const l = Object.assign(document.createElement('link'), { rel: 'stylesheet', href: new URL('./foil.css', import.meta.url).href });
    l.dataset.foil = '';
    document.head.insertBefore(l, document.getElementById('look'));
  }
  const look = name => lookOf(name, name === ctx.me && !ctx.watching);

  /** Which foil this card shows, or '' (called for every card that is drawn). */
  ctx.foilFor = c => {
    if (c.faceDown || !c.name || c.name === '(hidden)') return '';
    const who = ctx.controllerOf(c.id);
    if (!who) return c.foil ? 'rainbow' : '';
    const l = look(who);
    if (l.foil === 'off') return '';
    return c.foil || l.foil === 'all' && !c.token || l.foil === 'cmd' && c.commander ? l.finish : '';
  };

  /** The owner's own picture for this card, or ''. A card's zone says whose it is; one that somebody else took says so itself. */
  let ownState = null, owners = null;
  const ownerOf = c => {
    if (c.ownedBy) return c.ownedBy;
    const st = ctx.state;
    if (st !== ownState || !owners) {
      ownState = st; owners = new Map();
      const add = (x, name) => { if (!owners.has(x.id)) owners.set(x.id, x.ownedBy || name); (x.attachments || []).forEach(a => add(a, name)); };
      for (const p of st?.players || []) for (const z of ['battlefield', 'hand', 'command', 'graveyard', 'exile']) for (const x of p[z] || []) if (x && x.id != null) add(x, p.name);
    }
    return owners.get(c.id) || (st?.stack || []).find(x => x.source?.id === c.id)?.controller || (ctx.watching || ctx.spectating ? '' : ctx.me);   // (a library being searched: nobody's zone here)
  };
  ctx.proxyFor = c => {
    if (!c || c.faceDown || c.token || !c.name || c.name === '(hidden)') return '';
    const who = ownerOf(c);
    if (!who) return '';
    return (who === ctx.me && !ctx.watching && !ctx.spectating ? myProxy(c.name) : lookOf(who, false).proxies?.get(c.name)) || '';
  };
  setProxies(ctx.proxyFor);
  signal.addEventListener('abort', () => setProxies(() => ''), { once: true });

  const hands = createHands(ctx, { root, still });
  ctx.heldAt = hands.from;

  const set = (e, name, value) => { if (e && e.style.getPropertyValue(name) !== value) { if (value) e.style.setProperty(name, value); else e.style.removeProperty(name); } };
  /** The pile in that player's sleeve: only when they have one (hands: hands.js). */
  function piles(host, p, l) {
    let box = host?.querySelector(':scope > .tw-sleeves');
    if (!l.sleeve || p.eliminated || !host) { box?.remove(); return; }
    if (!box) { box = document.createElement('div'); box.className = 'tw-sleeves'; box.setAttribute('aria-hidden', 'true'); host.append(box); }
    const pile = Math.min(3, Math.ceil((p.librarySize ?? 0) / 20)), sig = `${pile}`;
    if (box.dataset.sig === sig) return;
    box.dataset.sig = sig;
    box.innerHTML = `<div class="tw-sl-pile">${'<i></i>'.repeat(pile)}</div>`;
  }

  /** After each new board (cheap: it touches the page only when something changed). */
  function draw() {
    const s = ctx.state;
    if (!s) return;
    root.dataset.mat = lookSettings().mat;
    if (isHosting()) { root.querySelector('.tw-b-ping').hidden = false; ctx.friendsHere?.(); }
    root.classList.toggle('tw-cansay', !root.querySelector('.tw-b-ping').hidden);
    for (const p of s.players || []) {
      const l = look(p.name), mine = p.name === ctx.me;
      const panel = mine ? root.querySelector('.tw-myfield') : root.querySelector(`.tw-opp[data-name="${CSS.escape(p.name)}"]`);
      set(panel, '--sleeve', url(l.sleeve));
      if (mine) {
        const stage = root.querySelector('.tw-stage');
        set(stage, '--mat', url(l.mat)); set(stage, '--mat-y', l.mat ? l.matY + '%' : '');
        if (!root.classList.contains('tw-m')) noteMatShape(panel.offsetWidth, panel.offsetHeight);
        stage.classList.toggle('tw-hasmat', !!l.mat);
        if (l.mat) { const mid = root.querySelector('.tw-mid'); set(stage, '--mat-top', Math.round(mid.offsetTop) + 'px'); }
      } else if (panel) {
        set(panel, '--mat', url(l.mat)); set(panel, '--mat-y', l.mat && l.matY != null ? l.matY + '%' : '');
        panel.classList.toggle('tw-hasmat', !!l.mat);
      }
      piles(panel, p, l);
    }
    hands.draw();
  }
  function redraw() {
    for (const e of ctx.cards.cardEls.values()) if (e._card) ctx.cards.update(e, e._card);
    draw();
  }
  onLooks(redraw, signal);
  const size = new ResizeObserver(draw);
  size.observe(root);
  signal.addEventListener('abort', () => size.disconnect(), { once: true });

  /** The light on a foil card, and on its large preview, follows the pointer. */
  root.addEventListener('pointermove', ev => {
    if (ev.pointerType !== 'mouse' || still()) return;
    const e = ev.target.closest?.('.tw-card');
    if (!e || !e._foil) return;
    const r = e.getBoundingClientRect();
    shine(e, (ev.clientX - r.left) / r.width, (ev.clientY - r.top) / r.height);
    const big = root.querySelector('.tw-preview:not([hidden]) .tw-prev-img');
    if (big?.querySelector('.tw-foil')) {
      const x = (ev.clientX - r.left) / r.width, y = (ev.clientY - r.top) / r.height;
      shine(big, x, y);
      big.style.transform = `perspective(900px) rotateY(${((x - .5) * 14).toFixed(1)}deg) rotateX(${((.5 - y) * 10).toFixed(1)}deg)`;
    }
  }, { passive: true, signal });
  function shine(e, x, y) { e.classList.add('tw-shine'); e.style.setProperty('--fx', x.toFixed(3)); e.style.setProperty('--fy', y.toFixed(3)); }
  root.addEventListener('pointerout', ev => { const e = ev.target.closest?.('.tw-card.tw-shine'); if (e && !e.contains(ev.relatedTarget)) e.classList.remove('tw-shine'); }, { passive: true, signal });

  return { draw };
}
