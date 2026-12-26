// Proliferate fork: you are hit, and the table feels it. One knock of the boards away from the attacker (your hand, the
// question and every button stand still), the number lands on your life total, a coloured edge, and for a heavy hit cracks
// and splinters. How hard depends on the damage and on how much of your life it takes. Hits close together are one blow.
// Reduced motion / Soft: the edge and the number only. Off, or "Instant animations": nothing. GPL-3.0-or-later; see NOTICE.md.
export const HURT = [['full', 'Full'], ['soft', 'Soft (no shaking)'], ['off', 'Off']];

/** 0 (nothing) ... .95, and 1 for the blow that ends you: 1 damage at 40 life .08, 5 .37, 12 .69; a hit that leaves you at 5 or less is never small. */
export function hurtPower(damage, lifeBefore) {
  const n = Math.max(0, Number(damage) || 0), life = Math.max(1, Number(lifeBefore) || 1);
  if (!n) return 0;
  if (n >= life) return 1;
  const size = 1 - Math.exp(-n / 12);
  let p = size + (1 - size) * (n / life) ** 1.5;
  if (life > 5 && life - n <= 5) p = Math.max(p, .55);
  return Math.min(.95, p);
}

const QUIET = .2;   // weaker than this: nothing moves (a 1 damage ping each turn)
/**
 * The knock: out in 40 ms, a short stop for a heavy one, then a damped spring back; from .6 on it also rumbles a little across.
 * [{x, y}] every 16 ms, in pixels, along (ux, uy). small: a phone's screen (3-9 px instead of 5-18).
 */
export function knock(power, ux, uy, side, small) {
  if (power < QUIET) return [];
  const A = Math.min(small ? 9 : 18, Math.max(small ? 3 : 5, side * (.006 + .018 * power))), stop = power < .35 ? 0 : 15 + 40 * power, back = 14 - 5 * power;
  const T = 40 + stop + 3400 / back, out = [];
  for (let t = 0; t < T; t += 16) {
    let a, b = 0;
    if (t < 40) a = 1 - (1 - t / 40) ** 3;
    else if (t < 40 + stop) a = 1;
    else { const s = (t - 40 - stop) / 1000, e = Math.exp(-back * s); a = e * Math.cos(2 * Math.PI * 5.5 * s); if (power >= .6) b = .22 * e * Math.sin(2 * Math.PI * 13 * s); }
    out.push({ x: A * (a * ux - b * uy), y: A * (a * uy + b * ux) });
  }
  out.push({ x: 0, y: 0 });
  return out;
}

const KIND = { combat: '#ff4b3e', spell: '#ff8a2b', poison: '#7ddc5a', commander: '#ffb63d' };
const JOIN_MS = 420;    // hits this close together are one blow with one number
const FLASH_MS = 1000;  // the edge never lights up more often than this
export const VIBRATE = p => p >= 1 ? [90, 50, 180] : p >= .5 ? 60 : 25;

/** o: {instant(), mode() -> 'full' | 'soft' | 'off', still(), boards() -> elements that move, life() -> your life total or null, small(), vibrate()} */
export function createHurt(host, o) {
  const layer = document.createElement('div');
  layer.className = 'tw-hurt';
  layer.setAttribute('aria-hidden', 'true');
  host.append(layer);
  let blow = null, flashAt = -1e9, buzzAt = -1e9, moving = [];
  const rnd = (a, b) => a + Math.random() * (b - a);
  const run = (node, frames, opt) => { const a = node?.animate(frames, { easing: 'ease-out', fill: 'forwards', ...opt }); if (a) a.id = 'tw-hurt'; return a; };

  /** A few straight cracks from (x, y), thick at the middle. */
  function cracks(x, y, power, far) {
    const rays = Math.round(4 + 4 * power), turn = rnd(0, 6);
    let thick = '', thin = '';
    for (let i = 0; i < rays; i++) {
      let a = turn + (i + rnd(-.25, .25)) / rays * Math.PI * 2, px = x, py = y;
      const len = far * rnd(.6, 1), n = 5;
      for (let k = 0; k < n; k++) {
        const step = len / n * rnd(.8, 1.2), was = `M${px.toFixed(0)} ${py.toFixed(0)}`;
        a += rnd(-.28, .28); px += Math.cos(a) * step; py += Math.sin(a) * step;
        const seg = `${was}L${px.toFixed(0)} ${py.toFixed(0)}`;
        if (k < 2) thick += seg; else thin += seg;
        if (k === 1 || k === 3) { const b = a + (Math.random() < .5 ? -1 : 1) * rnd(.5, .9), l = step * .6; thin += `M${px.toFixed(0)} ${py.toFixed(0)}l${(Math.cos(b) * l).toFixed(0)} ${(Math.sin(b) * l).toFixed(0)}`; }
      }
    }
    return `<svg><path class="tw-crack-dark" d="${thick}${thin}"/><path class="tw-crack-thick" d="${thick}"/><path class="tw-crack-light" d="${thin}"/></svg>`;
  }

  function shake(power, ux, uy) {
    const small = !!o.small?.(), f = knock(power, ux, uy, Math.min(host.clientWidth, host.clientHeight), small);
    if (!f.length) return;
    for (const a of moving) a.cancel();
    const frames = f.map(q => ({ translate: `${q.x.toFixed(2)}px ${q.y.toFixed(2)}px` }));
    moving = (o.boards?.() || []).map(b => b.animate(frames, { duration: f.length * 16, composite: 'add' }));
  }

  /**
   * n = this damage; lifeBefore = your life (or what is left until the poison / commander limit) before it; from = the cards
   * that deal it; kind: a KIND. Returns its power, 0 when nothing shows.
   */
  function hit(n, lifeBefore, from = [], kind = 'combat') {
    const mode = o.mode();
    if (!(n > 0) || mode === 'off' || o.instant()) return 0;
    const now = performance.now(), calm = mode === 'soft' || o.still();
    const H0 = host.getBoundingClientRect(), W = H0.width, H = H0.height;
    const lr = o.life?.()?.getBoundingClientRect();
    const at = lr?.width ? { x: lr.left + lr.width / 2 - H0.left, y: lr.top + lr.height / 2 - H0.top } : { x: W / 2, y: H * .66 };
    const join = blow && blow.kind === kind && now - blow.t < JOIN_MS ? blow : null;
    const total = join ? join.n + n : n, power = hurtPower(total, join ? join.life : lifeBefore), before = join ? join.power : 0;
    const src = from.map(e => e.getBoundingClientRect()).filter(r => r.width);
    let ux = 0, uy = 1;
    if (src.length) {
      const dx = at.x - (src.reduce((s, r) => s + r.left + r.width / 2, 0) / src.length - H0.left), dy = at.y - (src.reduce((s, r) => s + r.top + r.height / 2, 0) / src.length - H0.top), l = Math.hypot(dx, dy);
      if (l > 1) { ux = dx / l; uy = dy / l; }
    }
    let e = join?.e;
    if (!e) {
      while (layer.children.length > 1) layer.firstChild.remove();
      e = document.createElement('div');
      e.className = 'tw-blow';
      e.innerHTML = '<i class="tw-blow-edge"></i><b></b>';
      layer.append(e);
    }
    layer.classList.toggle('tw-hurt-last', power >= 1);   // the blow that ends you is seen over the result
    const small = !!o.small?.(), size = small ? 32 + 26 * power : 42 + 40 * power, b = e.querySelector('b');
    e.style.setProperty('--c', KIND[kind] || KIND.combat);
    b.textContent = kind === 'poison' ? `+${total} poison` : `−${Math.round(total)}`;
    b.style.fontSize = `${Math.round(kind === 'poison' ? size * .6 : size)}px`;
    // the number: above your life total, whole on the screen, then it drops into it
    const half = b.offsetWidth / 2 + 8, bx = Math.min(W - half, Math.max(half, at.x)), by = Math.min(H - 30, Math.max(60, at.y - (lr?.width ? size * .62 + lr.height / 2 : 0)));
    b.style.left = `${bx}px`; b.style.top = `${by}px`;
    b.getAnimations().forEach(a => a.cancel());
    const hold = 520 + 260 * power, all = hold + 330;
    const land = lr?.width && !calm;
    run(b, calm ? [{ opacity: 0 }, { opacity: 1, offset: .2 }, { opacity: 1, offset: .75 }, { opacity: 0 }]
      : [{ opacity: join ? 1 : 0, scale: join ? '1.25' : '1.9' }, { opacity: 1, scale: '1', offset: 90 / all }, { opacity: 1, scale: '1', translate: '-50% -50%', offset: hold / all, easing: 'cubic-bezier(.6,0,.9,.4)' },
        land ? { opacity: 0, scale: '.4', translate: `calc(-50% + ${(at.x - bx).toFixed(0)}px) calc(-50% + ${(at.y - by).toFixed(0)}px)` } : { opacity: 0, scale: '.9', translate: '-50% -50%' }], { duration: all });
    clearTimeout(join?.timer);
    const timer = setTimeout(() => { e.remove(); if (blow?.e === e) blow = null; }, all + 60);
    blow = { e, timer, kind, n: total, life: join ? join.life : lifeBefore, power, t: join ? join.t : now };

    if (now - flashAt >= FLASH_MS) {
      flashAt = now;
      const top = (calm ? .22 : .28) + .32 * power;
      run(e.querySelector('.tw-blow-edge'), [{ opacity: 0 }, { opacity: top, offset: calm ? .35 : .12 }, { opacity: 0 }], { duration: calm ? 750 : 480 + 260 * power });
    }
    if (o.vibrate?.() && now - buzzAt > 300 && power > before) { buzzAt = now; try { navigator.vibrate?.(VIBRATE(power)); } catch { /* not allowed */ } }
    if (calm || join && power < before + .12) return power;   // a small one on top of a big one: only the number grows
    shake(power, ux, uy);
    if (lr?.width) {
      const life = o.life();
      run(life, [{ translate: '0 0' }, { translate: `${(ux * (3 + 7 * power)).toFixed(1)}px ${(uy * (3 + 7 * power)).toFixed(1)}px`, offset: .14 }, { translate: '0 -2px', offset: .5 }, { translate: '0 0' }], { duration: 320, fill: 'none' });
      run(life, [{ scale: '1' }, { scale: String(1.14 + .16 * power), offset: .3 }, { scale: '1' }], { duration: 280, delay: hold + 250, fill: 'none' });
    }
    const far = Math.min(W, H) * (small ? .3 : .26) * (.6 + .5 * power), extra = [];
    const ring = document.createElement('i');
    ring.className = 'tw-blow-burst'; ring.style.cssText = `left:${at.x}px;top:${at.y}px;width:${(far * 1.7).toFixed(0)}px;height:${(far * 1.7).toFixed(0)}px`;
    extra.push(ring); e.prepend(ring);
    run(ring, [{ opacity: .35 + .5 * power, scale: '.2' }, { opacity: 0, scale: '1' }], { duration: 260 });
    if (power >= .6 && kind !== 'poison') {
      const s = document.createElement('div'); s.className = 'tw-blow-cracks'; s.innerHTML = cracks(at.x, at.y, power, far * 1.25);
      e.prepend(s);
      run(s, [{ opacity: 0 }, { opacity: 1, offset: .06 }, { opacity: .9, offset: .5 }, { opacity: 0 }], { duration: 650 });
    }
    if (power >= .35) for (let i = 0, k = Math.round((small ? 4 : 6) + (small ? 5 : 10) * power); i < k; i++) {
      const c = document.createElement('i'), a = Math.atan2(uy, ux) + Math.PI + rnd(-1.35, 1.35), d = far * rnd(.35, 1);
      c.className = 'tw-blow-chip'; c.style.cssText = `left:${at.x}px;top:${at.y}px;width:${rnd(4, 9).toFixed(0)}px;height:${rnd(5, 11).toFixed(0)}px`;
      e.append(c);
      run(c, [{ opacity: 1, translate: '0 0', rotate: '0deg' }, { opacity: 1, translate: `${(Math.cos(a) * d * .8).toFixed(0)}px ${(Math.sin(a) * d * .8).toFixed(0)}px`, rotate: '140deg', offset: .55 }, { opacity: 0, translate: `${(Math.cos(a) * d).toFixed(0)}px ${(Math.sin(a) * d + 40).toFixed(0)}px`, rotate: '220deg' }], { duration: rnd(430, 620), easing: 'cubic-bezier(.1,.7,.3,1)' });
    }
    return power;
  }

  /** Life lost without damage (a drain, a cost): the edge only, and only for a lot of it. */
  function drain(n, lifeBefore) {
    const mode = o.mode(), now = performance.now(), power = .6 * hurtPower(n, lifeBefore);
    if (n < 5 || mode === 'off' || o.instant() || now - flashAt < FLASH_MS) return;
    flashAt = now;
    const e = document.createElement('div');
    e.className = 'tw-blow'; e.style.setProperty('--c', KIND.combat); e.innerHTML = '<i class="tw-blow-edge"></i>';
    layer.append(e);
    run(e.firstChild, [{ opacity: 0 }, { opacity: .2 + .3 * power, offset: .3 }, { opacity: 0 }], { duration: 700 });
    setTimeout(() => e.remove(), 760);
  }
  /** Will a hit show at all? (else the plain "−3" over your name does) */
  const shows = () => o.mode() !== 'off' && !o.instant();
  return { hit, drain, shows, destroy() { layer.remove(); } };
}
