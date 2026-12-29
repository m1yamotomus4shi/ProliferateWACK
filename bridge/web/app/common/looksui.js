// Proliferate fork: the window for how your side of the table looks: foils, sleeve, playmat (common/looks.js), the hit effect
// and the animations. A small tab for each; the little table beside them always shows all of it together.
// Used by Settings, Play with friends, the game table and join.html. GPL-3.0-or-later; see NOTICE.md.
import { FOILS, FINISHES, MATS, PICTURES, lookSettings, saveLook, myPicture, saveMyPicture, openPicture, drawPicture, finishPicture, finishMat, placeMat, matShape } from './looks.js';
import { loadPlaySettings, savePlaySettings, loadAppSettings, saveAppSettings } from './store.js';
import { createHurt, HURT } from '../table/hurt.js';
import { lookTiles } from './themes.js';
import { faceTiles, presetFace } from './faces.js';

const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const seg = (key, label, list, value) => `<div class="lk-row"><span>${label}</span><div class="lk-seg" role="group" aria-label="${esc(label)}">${list.map(([v, l]) =>
  `<button type="button" data-set="${key}" data-v="${v}" aria-pressed="${v === value}">${esc(l)}</button>`).join('')}</div></div>`;
const TABS = [['theme', 'Theme'], ['face', 'Profile picture'], ['foil', 'Foils'], ['sleeve', 'Sleeve'], ['mat', 'Playmat'], ['fx', 'Animations']];
const WORDS = {
  sleeve: { what: 'the back of your cards', none: 'The normal card back' },
  mat: { what: 'your half of the table', none: 'No playmat' },
  face: { what: 'your profile picture', none: 'The first letter of your name' },
};

/** An example card for the foil preview: drawn here, so it needs no picture from anywhere. */
const SAMPLE = `<div class="lk-card"><div class="lk-card-in"><b>Your commander</b><div class="lk-art"></div><i>Legendary Creature</i><p>Shines when you move the pointer over it.</p></div><i class="tw-foil"></i></div>`;

export function openLooks(tab = 'foil') {
  document.querySelector('dialog.lk')?.remove();
  if (!document.querySelector('link[data-foil]')) { const l = Object.assign(document.createElement('link'), { rel: 'stylesheet', href: new URL('../table/foil.css', import.meta.url).href }); l.dataset.foil = ''; document.head.insertBefore(l, document.getElementById('look')); }
  const d = document.createElement('dialog');
  d.className = 'lk';
  d.setAttribute('aria-label', 'Your look');
  d.innerHTML = `<header><h2>Your look</h2><button type="button" class="lk-x" aria-label="Close">×</button></header>
    <div class="lk-tabs" role="tablist">${TABS.map(([k, l]) => `<button type="button" role="tab" data-tab="${k}">${l}</button>`).join('')}</div>
    <div class="lk-body lk-all"><div><div class="lk-mini" aria-hidden="true"><div class="lk-mini-mat"></div><span class="lk-badge"></span><span class="lk-foe">Your opponent</span>${SAMPLE}<div class="lk-back"></div></div><p class="lk-under">This is how your side looks</p></div><div class="lk-side" role="tabpanel"></div></div><p class="lk-msg" role="status"></p>`;
  document.body.append(d);
  const body = d.querySelector('.lk-side'), msg = d.querySelector('.lk-msg');
  let img = null, view = null, dead = false;
  const say = (t, bad) => { msg.textContent = t || ''; msg.classList.toggle('bad', !!bad); };

  // ---- the little table
  const mini = d.querySelector('.lk-mini');
  let swing = null;
  const calm = () => { const m = loadAppSettings().reducedMotion; return m === 'on' || m !== 'off' && matchMedia('(prefers-reduced-motion: reduce)').matches; };
  const speed = () => { const v = localStorage.getItem('play.speed'), n = Number(v); return v !== null && [0, .5, 1, 2].includes(n) ? n : Number(loadAppSettings().animSpeed ?? 1); };
  const hurt = createHurt(mini, {
    mode: () => loadPlaySettings().hurt || 'full', still: calm, instant: () => speed() === 0,
    small: () => true, life: () => null, boards: () => [...mini.querySelectorAll('.lk-card, .lk-back, .lk-foe')],
  });
  function show() {
    const s = lookSettings(), f = mini.querySelector('.lk-card > .tw-foil'), sleeve = myPicture('sleeve'), mat = myPicture('mat');
    f.className = `tw-foil tw-foil-${s.finish}`;
    f.hidden = s.foil === 'off';
    mini.dataset.mat = s.mat;
    mini.querySelector('.lk-back').style.backgroundImage = sleeve ? `url("${sleeve}")` : '';
    mini.querySelector('.lk-mini-mat').style.backgroundImage = mat ? `url("${mat}")` : '';
    const face = myPicture('face'), f1 = mini.querySelector('.lk-badge'); f1.hidden = !face; f1.style.backgroundImage = face ? `url("${face}")` : '';
  }
  /** Moves the card at the chosen speed, or lands a hit. */
  function play(what) {
    if (what === 'hit') { hurt.hit(8, 20, [mini.querySelector('.lk-foe')]); return; }
    const v = speed();
    swing?.cancel();
    if (v && !calm()) swing = mini.querySelector('.lk-card').animate([{ translate: '0 0' }, { translate: '0 -34px', offset: .4 }, { translate: '0 0' }], { duration: 700 / v, easing: 'ease-in-out' });
  }
  /** Options that are not in looks.js; an open table or the Settings page hears of it. */
  function keep(key, v) {
    if (key === 'hurt') savePlaySettings({ ...loadPlaySettings(), hurt: v });
    else {
      saveAppSettings({ ...loadAppSettings(), [key]: v });
      if (key === 'animSpeed') localStorage.setItem('play.speed', String(v));
    }
    window.dispatchEvent(new CustomEvent('look-setting', { detail: { key, value: v } }));
    if (key !== 'look') play(key === 'hurt' ? 'hit' : 'move');
  }

  /** The playmat: your picture in your own table's frame, with cards on it; drag it to choose what shows. picture = a new one, else the saved one. */
  async function matEditor(picture) {
    const s = lookSettings(), saved = myPicture('mat'), shape = matShape();
    let changed = !!picture;
    body.innerHTML = `<div class="lk-table" data-mat="${s.mat}"><canvas width="1600" height="${Math.round(1600 / shape)}" tabindex="0" aria-label="Your playmat on the table. Drag or use the arrow keys to move the picture"></canvas><i class="lk-dim"></i>
        <div class="lk-ghosts" aria-hidden="true"><span></span><span></span><span></span><span></span></div></div>
      <p class="lk-under">${document.documentElement.classList.contains('phone') ? 'Your side of the table on a computer.' : 'Your side of the table on this computer.'} Drag the picture to choose what shows.</p>
      <div class="lk-matrow"><div class="lk-matset"><label class="lk-row"><span>Zoom</span><input type="range" min="1" max="4" step="0.02" value="1"></label>
          ${seg('mat', 'Brightness', MATS, s.mat)}
          <div class="lk-btns"><button type="button" class="lk-btn lk-main" data-act="use" hidden>Use it like this</button>${picture ? '<button type="button" class="lk-btn" data-act="back">Cancel</button>' : ''}
            <label class="lk-btn lk-file"><input type="file" accept="image/*">Another picture</label>${saved && !picture ? '<button type="button" class="lk-btn" data-act="none">Remove it</button>' : ''}</div></div>
        <div class="lk-tel"><canvas width="374" height="283" aria-hidden="true"></canvas><small>On a phone</small></div></div>
      ${othersBox(s)}`;
    const [c, tel] = body.querySelectorAll('canvas'), use = body.querySelector('[data-act="use"]'), zoom = body.querySelector('input[type=range]');
    use.hidden = !changed;
    let pic = picture;
    if (!pic) { try { pic = await createImageBitmap(await (await fetch(saved)).blob()); } catch { say('Your playmat could not be opened.', true); return; } }
    if (dead || !c.isConnected) return;
    img = pic; view = { zoom: 1, x: .5, y: picture ? .5 : s.matY / 100 };
    const draw = () => {
      drawPicture(c, img, view);
      const p = placeMat(img, view, shape), g = tel.getContext('2d'), k = Math.max(tel.width / p.W, tel.height / p.H);
      const dx = (tel.width - p.W * k) / 2, dy = (tel.height - p.H * k) * p.matY / 100;
      g.imageSmoothingQuality = 'high';
      g.drawImage(img, dx + p.x * k, dy + p.y * k, p.w * k, p.h * k);
    };
    draw();
    mover(c, zoom, () => { changed = true; use.hidden = false; draw(); });
  }
  const othersBox = s => `<label class="lk-check"><input type="checkbox" data-others ${s.others ? 'checked' : ''}> Show the other players' pictures, sleeves, playmats and proxies</label>
        <p class="lk-note">Everyone in your room sees it while you play together.</p>`;
  /** Drag, arrow keys, wheel and the zoom slider move the picture in canvas c. */
  function mover(c, zoom, draw) {
    zoom.oninput = () => { view.zoom = Number(zoom.value); draw(); };
    const move = (dx, dy) => {   // in the canvas's own pixels
      const s = Math.max(c.width / img.width, c.height / img.height) * view.zoom, rx = c.width - img.width * s, ry = c.height - img.height * s;
      if (rx < -1) view.x = Math.min(1, Math.max(0, view.x + dx / rx));
      if (ry < -1) view.y = Math.min(1, Math.max(0, view.y + dy / ry));
      draw();
    };
    c.onpointerdown = e => { c.setPointerCapture(e.pointerId); e.preventDefault(); c.focus(); };
    c.onpointermove = e => { if (c.hasPointerCapture(e.pointerId)) { const k = c.width / c.clientWidth; move(e.movementX * k, e.movementY * k); } };
    c.onkeydown = e => { const m = { ArrowLeft: [12, 0], ArrowRight: [-12, 0], ArrowUp: [0, 12], ArrowDown: [0, -12] }[e.key]; if (m) { e.preventDefault(); move(...m); } };
    c.onwheel = e => { e.preventDefault(); view.zoom = Math.min(4, Math.max(1, view.zoom * (e.deltaY < 0 ? 1.08 : 1 / 1.08))); zoom.value = view.zoom; draw(); };
  }

  function paint() {
    img = null; say(''); show();
    d.dataset.tab = tab;
    d.querySelectorAll('[data-tab]').forEach(b => b.setAttribute('aria-selected', String(b.dataset.tab === tab)));
    const s = lookSettings();
    if (tab === 'theme') {
      body.innerHTML = `${lookTiles(loadAppSettings().look)}<p class="lk-note">Only you see your theme. Your friends have their own.</p>`;
    } else if (tab === 'foil') {
      body.innerHTML = `${seg('foil', 'Which cards', FOILS, s.foil)}${seg('finish', 'Finish', FINISHES, s.finish)}
        <p class="lk-note">Everyone at the table sees your foils. In a deck list, <code>*F*</code> after a card makes that one foil.</p>`;
    } else if (tab === 'fx') {
      const p = loadPlaySettings(), a = loadAppSettings();
      body.innerHTML = `${seg('hurt', "When you're hit", HURT, p.hurt || 'full')}
        <button type="button" class="lk-btn" data-act="hit">Show me a hit</button>
        ${seg('animSpeed', 'Speed', [['0.5', 'Slow'], ['1', 'Normal'], ['2', 'Fast'], ['0', 'No animations']], String(speed()))}
        ${seg('cmdEntrance', "When a commander is cast", [['full', 'Big entrance'], ['short', 'Short'], ['off', 'Nothing']], a.cmdEntrance || 'full')}
        <p class="lk-note">Only you see these. Less movement for the whole app: Settings › Accessibility.</p>`;
    } else if (tab === 'mat' && myPicture('mat')) matEditor();
    else {
      const has = myPicture(tab);
      body.innerHTML = `<label class="lk-drop"><input type="file" accept="image/*"><b>${has ? 'Choose another picture' : 'Choose a picture'}</b><small>or drop or paste one here: it becomes ${WORDS[tab].what}</small></label>
        ${tab === 'face' ? faceTiles(has) : ''}
        ${has ? '<button type="button" class="lk-btn" data-act="none">Remove it</button>' : `<p class="lk-note">Now: ${WORDS[tab].none.toLowerCase()}.</p>`}
        ${othersBox(s)}`;
    }
  }
  async function take(file) {
    if (tab === 'foil' || tab === 'fx' || tab === 'theme') return;
    say('Opening…');
    let got;
    try { got = await openPicture(file); } catch (e) { say(e.message, true); return; }
    if (dead) return;
    say('');
    if (tab === 'mat') { matEditor(got); return; }
    img = got; view = { zoom: 1, x: .5, y: .5 };
    const p = PICTURES[tab];
    body.innerHTML = `<div class="lk-crop"><canvas width="${p.w}" height="${p.h}" class="lk-${tab}" tabindex="0" aria-label="Drag to move the picture"></canvas>
      <label class="lk-row"><span>Zoom</span><input type="range" min="1" max="4" step="0.02" value="1"></label>
      <p class="lk-note">Drag the picture to choose what shows.</p>
      <div class="lk-row"><button type="button" class="lk-btn" data-act="back">Cancel</button><button type="button" class="lk-btn lk-main" data-act="use">Use this picture</button></div></div>`;
    const c = body.querySelector('canvas'), draw = () => drawPicture(c, img, view);
    draw();
    mover(c, body.querySelector('input[type=range]'), draw);
  }

  d.addEventListener('click', e => {
    const b = e.target.closest('button');
    if (!b) return;
    if (b.classList.contains('lk-x')) d.close();
    else if (b.dataset.tab) { tab = b.dataset.tab; paint(); }
    else if (b.dataset.theme) { keep('look', b.dataset.theme); body.querySelectorAll('[data-theme]').forEach(x => x.setAttribute('aria-pressed', String(x === b))); }
    else if (b.dataset.face) presetFace(b.dataset.face).then(p => { saveMyPicture('face', p); if (!dead && tab === 'face') { paint(); say('Saved.'); } }).catch(err => say(err.message, true));
    else if (b.dataset.set) {
      const k = b.dataset.set, v = b.dataset.v;
      if (k === 'hurt' || k === 'cmdEntrance') keep(k, v); else if (k === 'animSpeed') keep(k, Number(v)); else saveLook({ [k]: v });
      b.parentElement.querySelectorAll('button').forEach(x => x.setAttribute('aria-pressed', String(x === b)));
      if (k === 'mat') body.querySelector('.lk-table')?.setAttribute('data-mat', v);
      show();
    } else if (b.dataset.act === 'hit') play('hit');
    else if (b.dataset.act === 'none') { saveMyPicture(tab, ''); paint(); }
    else if (b.dataset.act === 'back') paint();
    else if (b.dataset.act === 'use') {
      try {
        if (tab === 'mat') { const m = finishMat(img, view, matShape()); saveMyPicture('mat', m.data, m.matY); } else saveMyPicture(tab, finishPicture(tab, img, view));
        paint(); say('Saved.');
      }
      catch (err) { say(err.name === 'QuotaExceededError' ? "There is no room left to keep this picture." : err.message, true); }
    }
  });
  d.addEventListener('change', e => {
    if (e.target.type === 'file' && e.target.files[0]) take(e.target.files[0]);
    if (e.target.dataset.others != null) saveLook({ others: e.target.checked });
  });
  d.addEventListener('dragover', e => e.preventDefault());
  d.addEventListener('drop', e => { e.preventDefault(); if (e.dataTransfer.files[0]) take(e.dataTransfer.files[0]); });
  d.addEventListener('paste', e => { const f = [...(e.clipboardData?.files || [])][0]; if (f) { e.preventDefault(); take(f); } });
  d.addEventListener('pointermove', e => {   // the example card shines under the pointer
    const card = e.target.closest?.('.lk-card');
    if (!card) return;
    const r = card.getBoundingClientRect(), x = (e.clientX - r.left) / r.width, y = (e.clientY - r.top) / r.height;
    card.style.setProperty('--fx', x.toFixed(3)); card.style.setProperty('--fy', y.toFixed(3));
    card.style.transform = `perspective(700px) rotateY(${((x - .5) * 22).toFixed(1)}deg) rotateX(${((.5 - y) * 18).toFixed(1)}deg)`;
  });
  d.addEventListener('pointerout', e => { const c = e.target.closest?.('.lk-card'); if (c && !c.contains(e.relatedTarget)) c.style.transform = ''; });
  // the table's keys and clicks stay out of it
  for (const t of ['keydown', 'keyup', 'click', 'pointerdown', 'mouseup']) d.addEventListener(t, e => { if (!(t === 'keydown' && e.key === 'Escape')) e.stopPropagation(); });
  d.addEventListener('click', e => { if (e.target === d) d.close(); });
  d.addEventListener('close', () => { dead = true; d.remove(); });
  paint();
  d.showModal();
  return d;
}
