// Proliferate fork: the window that makes a proxy out of the player's own picture (common/proxies.js keeps and draws it).
// GPL-3.0-or-later; see NOTICE.md.
import { esc, dialog, icon } from './ui.js';
import { lookupCard } from './cards.js';
import { openPicture, drawPicture, finishDrawing, PICTURES } from './looks.js';
import { cardShaped, drawFrame, changeProxy } from './proxies.js';

/** Asks for a picture and saves it as this card's proxy. True = saved. file: one that was dropped already. */
export async function makeProxy(name, file) {
  const { w, h } = PICTURES.proxy;
  let img = null, whole = true, card = { name }, view = { zoom: 1, x: .5, y: .5 }, done = false, closed = false;
  await dialog({
    title: 'Convert to proxy', wide: true,
    body: `<div class="px"><div class="px-left"><canvas width="${w}" height="${h}" tabindex="0" role="img" aria-label="Your proxy. Drag or use the arrow keys to move the picture" hidden></canvas>
        <label class="px-drop"><input type="file" accept="image/*">${icon('plus', 'lg')}<b>Choose a picture</b><small>or drop or paste one here</small></label></div>
      <div class="px-side"><h3 translate="no">${esc(name)}</h3><p class="small">Only the picture changes. The game still plays the real card, with its real rules.</p>
        <div class="px-set" hidden><div class="seg" role="group" aria-label="What the picture is"><button type="button" data-whole="1">Whole card</button><button type="button" data-whole="">Art in a card frame</button></div>
          <label class="px-zoom">Zoom <input type="range" min="1" max="4" step="0.02" value="1"></label>
          <p class="small dim">Drag the picture to choose what shows.</p>
          <label class="btn px-other"><input type="file" accept="image/*">Another picture</label></div>
        <p class="small dim">Everyone at your table sees it. Upload only pictures you may use.</p><p class="px-msg small" role="status"></p></div></div>`,
    buttons: [{ label: 'Cancel', value: null }, { label: 'Save proxy', value: 'save', kind: 'primary' }],
    onOpen: d => {
      d.classList.add('px-dlg');
      d.addEventListener('close', () => { closed = true; });
      const $ = s => d.querySelector(s), c = $('canvas'), zoom = $('.px-zoom input'), save = $('[data-primary]');
      const say = (t, bad) => { $('.px-msg').textContent = t; $('.px-msg').classList.toggle('bad', !!bad); };
      const paint = to => (whole ? drawPicture(to, img, view) : drawFrame(to, img, view, card));
      const draw = () => { if (img) paint(c); d.querySelectorAll('[data-whole]').forEach(b => b.setAttribute('aria-pressed', String(!!b.dataset.whole === whole))); };
      save.disabled = true;
      lookupCard(name).then(r => { if (r && r.found && !closed) { card = r; if (!whole) draw(); } }, () => {});
      document.fonts?.load('700 20px "Study Serif"').then(draw, () => {});
      async function take(f) {
        say('Opening…');
        try { img = await openPicture(f); } catch (e) { say(e.message, true); return; }
        if (closed) return;
        say('');
        whole = cardShaped(img.width, img.height); view = { zoom: 1, x: .5, y: .5 }; zoom.value = 1;
        c.hidden = $('.px-set').hidden = false; $('.px-drop').hidden = true; save.disabled = false;
        draw();
      }
      d.querySelectorAll('input[type=file]').forEach(i => { i.onchange = () => { if (i.files[0]) take(i.files[0]); i.value = ''; }; });
      d.addEventListener('dragover', e => e.preventDefault());
      d.addEventListener('drop', e => { e.preventDefault(); if (e.dataTransfer.files[0]) take(e.dataTransfer.files[0]); });
      d.addEventListener('paste', e => { const f = [...(e.clipboardData?.files || [])][0]; if (f) { e.preventDefault(); take(f); } });
      d.querySelectorAll('[data-whole]').forEach(b => { b.onclick = () => { whole = !!b.dataset.whole; draw(); }; });
      // drag, arrow keys, wheel and the slider move the picture; the frame's window is 484 x 352 of the card's 560 x 782
      const move = (dx, dy) => {
        if (!img) return;
        const W = whole ? w : 484, H = whole ? h : 352, s = Math.max(W / img.width, H / img.height) * view.zoom, rx = W - img.width * s, ry = H - img.height * s;
        if (rx < -1) view.x = Math.min(1, Math.max(0, view.x + dx / rx));
        if (ry < -1) view.y = Math.min(1, Math.max(0, view.y + dy / ry));
        draw();
      };
      zoom.oninput = () => { view.zoom = Number(zoom.value); draw(); };
      c.onpointerdown = e => { c.setPointerCapture(e.pointerId); e.preventDefault(); c.focus(); };
      c.onpointermove = e => { if (c.hasPointerCapture(e.pointerId)) { const k = w / c.clientWidth; move(e.movementX * k, e.movementY * k); } };
      c.onkeydown = e => { const m = { ArrowLeft: [12, 0], ArrowRight: [-12, 0], ArrowUp: [0, 12], ArrowDown: [0, -12] }[e.key]; if (m) { e.preventDefault(); move(...m); } };
      c.onwheel = e => { e.preventDefault(); view.zoom = Math.min(4, Math.max(1, view.zoom * (e.deltaY < 0 ? 1.08 : 1 / 1.08))); zoom.value = view.zoom; draw(); };
      save.addEventListener('click', async e => {   // stays open until it is saved
        if (done) return;
        e.preventDefault();
        save.disabled = true;
        say('Saving…');
        try {
          await changeProxy(name, { data: finishDrawing('proxy', paint).split(',')[1] });
          done = true;
          save.disabled = false;
          save.click();
        } catch (x) { save.disabled = false; say(x.message, true); }
      });
      if (file) take(file);
    },
  });
  return done;
}
