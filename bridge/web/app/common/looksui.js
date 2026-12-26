// Proliferate fork: the window where you choose your sleeve, playmat and foils (common/looks.js). One small tab for each.
// Used by Settings, Play with friends, the game table and join.html. GPL-3.0-or-later; see NOTICE.md.
import { FOILS, FINISHES, MATS, PICTURES, lookSettings, saveLook, myPicture, saveMyPicture, openPicture, drawPicture, finishPicture } from './looks.js';

const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const seg = (key, label, list, value) => `<div class="lk-row"><span>${label}</span><div class="lk-seg" role="group" aria-label="${esc(label)}">${list.map(([v, l]) =>
  `<button type="button" data-set="${key}" data-v="${v}" aria-pressed="${v === value}">${esc(l)}</button>`).join('')}</div></div>`;
const TABS = [['foil', 'Foils'], ['sleeve', 'Sleeve'], ['mat', 'Playmat']];
const WORDS = {
  sleeve: { what: 'the back of your cards', none: 'The normal card back' },
  mat: { what: 'your half of the table', none: 'No playmat' },
};

/** An example card for the foil preview: drawn here, so it needs no picture from anywhere. */
const SAMPLE = `<div class="lk-card"><div class="lk-card-in"><b>Your commander</b><div class="lk-art"></div><i>Legendary Creature</i><p>Shines when you move the pointer over it.</p></div><i class="tw-foil"></i></div>`;

export function openLooks(tab = 'foil') {
  document.querySelector('dialog.lk')?.remove();
  if (!document.querySelector('link[data-foil]')) document.head.append(Object.assign(document.createElement('link'), { rel: 'stylesheet', href: new URL('../table/foil.css', import.meta.url).href }));
  document.head.lastElementChild.dataset.foil ??= '';
  const d = document.createElement('dialog');
  d.className = 'lk';
  d.setAttribute('aria-label', 'Your cards and table');
  d.innerHTML = `<header><h2>Your cards and table</h2><button type="button" class="lk-x" aria-label="Close">×</button></header>
    <div class="lk-tabs" role="tablist">${TABS.map(([k, l]) => `<button type="button" role="tab" data-tab="${k}">${l}</button>`).join('')}</div>
    <div class="lk-body" role="tabpanel"></div><p class="lk-msg" role="status"></p>`;
  document.body.append(d);
  const body = d.querySelector('.lk-body'), msg = d.querySelector('.lk-msg');
  let img = null, view = null, dead = false;
  const say = (t, bad) => { msg.textContent = t || ''; msg.classList.toggle('bad', !!bad); };

  function paint() {
    img = null; say('');
    d.querySelectorAll('[data-tab]').forEach(b => b.setAttribute('aria-selected', String(b.dataset.tab === tab)));
    const s = lookSettings();
    if (tab === 'foil') {
      body.innerHTML = `<div class="lk-two"><div class="lk-show">${SAMPLE}</div><div>${seg('foil', 'Which cards', FOILS, s.foil)}${seg('finish', 'Finish', FINISHES, s.finish)}
        <p class="lk-note">Everyone at the table sees your foils. In a deck list, <code>*F*</code> after a card makes that one foil.</p></div></div>`;
      foil();
    } else {
      const has = myPicture(tab);
      body.innerHTML = `<div class="lk-two"><div class="lk-show lk-${tab}">${has ? `<img src="${has}" alt="Your picture">` : `<span>${WORDS[tab].none}</span>`}</div><div>
        <label class="lk-drop"><input type="file" accept="image/*"><b>${has ? 'Choose another picture' : 'Choose a picture'}</b><small>or drop or paste one here: it becomes ${WORDS[tab].what}</small></label>
        ${has ? '<button type="button" class="lk-btn" data-act="none">Remove it</button>' : ''}
        ${tab === 'mat' ? seg('mat', 'Brightness', MATS, s.mat) : ''}
        <label class="lk-check"><input type="checkbox" data-others ${s.others ? 'checked' : ''}> Show the other players' sleeves and playmats</label>
        <p class="lk-note">Everyone in your room sees it while you play together.</p></div></div>`;
    }
  }
  function foil() {
    const s = lookSettings(), f = body.querySelector('.lk-card > .tw-foil');
    f.className = `tw-foil tw-foil-${s.finish}`;
    f.hidden = s.foil === 'off';
  }
  async function take(file) {
    if (tab === 'foil') return;
    say('Opening…');
    let got;
    try { got = await openPicture(file); } catch (e) { say(e.message, true); return; }
    if (dead) return;
    say('');
    img = got; view = { zoom: 1, x: .5, y: .5 };
    const p = PICTURES[tab];
    body.innerHTML = `<div class="lk-crop"><canvas width="${p.w}" height="${p.h}" class="lk-${tab}" tabindex="0" aria-label="Drag to move the picture"></canvas>
      <label class="lk-row"><span>Zoom</span><input type="range" min="1" max="4" step="0.02" value="1"></label>
      <p class="lk-note">Drag the picture to choose what shows.</p>
      <div class="lk-row"><button type="button" class="lk-btn" data-act="back">Cancel</button><button type="button" class="lk-btn lk-main" data-act="use">Use this picture</button></div></div>`;
    const c = body.querySelector('canvas'), draw = () => drawPicture(c, img, view);
    draw();
    body.querySelector('input[type=range]').oninput = e => { view.zoom = Number(e.target.value); draw(); };
    const move = (dx, dy) => {   // in the canvas's own pixels
      const s = Math.max(c.width / img.width, c.height / img.height) * view.zoom, rx = c.width - img.width * s, ry = c.height - img.height * s;
      if (rx < -1) view.x = Math.min(1, Math.max(0, view.x + dx / rx));
      if (ry < -1) view.y = Math.min(1, Math.max(0, view.y + dy / ry));
      draw();
    };
    c.onpointerdown = e => { c.setPointerCapture(e.pointerId); e.preventDefault(); };
    c.onpointermove = e => { if (c.hasPointerCapture(e.pointerId)) { const k = c.width / c.clientWidth; move(e.movementX * k, e.movementY * k); } };
    c.onkeydown = e => { const m = { ArrowLeft: [12, 0], ArrowRight: [-12, 0], ArrowUp: [0, 12], ArrowDown: [0, -12] }[e.key]; if (m) { e.preventDefault(); move(...m); } };
  }

  d.addEventListener('click', e => {
    const b = e.target.closest('button');
    if (!b) return;
    if (b.classList.contains('lk-x')) d.close();
    else if (b.dataset.tab) { tab = b.dataset.tab; paint(); }
    else if (b.dataset.set) {
      saveLook({ [b.dataset.set]: b.dataset.v });
      b.parentElement.querySelectorAll('button').forEach(x => x.setAttribute('aria-pressed', String(x === b)));
      if (tab === 'foil') foil();
    } else if (b.dataset.act === 'none') { saveMyPicture(tab, ''); paint(); }
    else if (b.dataset.act === 'back') paint();
    else if (b.dataset.act === 'use') {
      try { saveMyPicture(tab, finishPicture(tab, img, view)); paint(); say('Saved.'); }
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
