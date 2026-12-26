// Proliferate fork: "Copy decks" between a PC and a phone (the server side is bridge/src/mtgar/bridge/DeckCopy.java).
// GPL-3.0-or-later; see NOTICE.md.
import { post, decks } from './api.js';
import { esc, dialog, toast, deckTitle } from './ui.js';
import { androidApp } from './platform.js';

const many = n => `${n} deck${n === 1 ? '' : 's'}`;
const call = async (what, body) => {
  const r = await post('/api/online/decks/' + what, body);
  if (!r || r.ok === false) throw new Error((r && r.error) || 'That did not work.');
  return r;
};

/** What happened, in one line. */
export function doneText({ added = 0, replaced = 0, skipped = 0 }, same = 0) {
  const parts = [added && `${many(added)} added`, replaced && `${replaced} replaced`, same && `${same} already here`, skipped && `${skipped} left as they were`].filter(Boolean);
  return parts.length ? parts.join(', ') + '.' : 'Nothing to copy.';
}

export async function copyDecks(mode = androidApp ? 'get' : 'send') {
  await dialog({
    title: 'Copy decks',
    body: `<div class="seg dc-mode" role="group" aria-label="Which way">
        <button type="button" data-mode="send">Send from this ${androidApp ? 'phone' : 'PC'}</button><button type="button" data-mode="get">Get decks here</button></div>
      <div data-body></div><p class="small" data-say aria-live="polite"></p>`,
    buttons: [{ label: 'Close', value: null }],
    onOpen: d => run(d, mode),
  });
}

function run(d, first) {
  const $ = s => d.querySelector(s), body = $('[data-body]');
  let turn = 0;   // a newer screen of this window stops the older one
  const say = (text, kind = 'dim') => { const p = $('[data-say]'); p.textContent = text; p.className = 'small ' + kind; };
  /** Asks how it goes until see() says it is over. */
  async function follow(mine, see) {
    while (mine === turn && d.open) {
      let s;
      try { s = await call('status'); } catch (e) { s = { state: 'failed', error: e.message }; }
      if (mine !== turn || !d.open || see(s)) return;
      await new Promise(done => setTimeout(done, 700));
    }
  }

  async function send() {
    const mine = ++turn;
    body.innerHTML = `<p>On the other device, open <b>Deck Library › ${androidApp ? 'Copy to phone › Get decks here' : 'Copy from PC'}</b> and type this code:</p>
      <div class="dc-code" data-code>····-····-····</div>`;
    say('Making a code…');
    try {
      const { code } = await call('send');
      if (mine !== turn) return;
      $('[data-code]').textContent = code;
    } catch (e) { if (mine === turn) say(e.message, 'dc-bad'); return; }
    follow(mine, s => {
      if (s.state === 'expired') { say('This code is no longer valid. Close this window and open it again for a new one.', 'dc-bad'); return true; }
      if (s.state === 'failed' || s.state === 'none') { say(s.error || 'The code is closed. Open this window again for a new one.', 'dc-bad'); return true; }
      if (s.state === 'sent') say(`Copied ${many(s.decks)}${s.copied > 1 ? ` to ${s.copied} devices` : ''}. Finish on the other device; you can close this.`, 'dc-good');
      else say(s.state === 'ready' ? `${many(s.decks)} ready. Keep this window open.` : 'Connecting to the code service…');
      return false;
    });
  }

  function get() {
    const mine = ++turn;
    body.innerHTML = `<p>${androidApp ? 'On your PC, open <b>Deck Library › Copy to phone</b>' : 'On your phone, open <b>Deck Library › Copy from PC › Send from this phone</b>'}. Type the code it shows:</p>
      <div class="row"><input type="text" class="dc-in" data-in maxlength="20" placeholder="K7QM-4TXP-9RBD" aria-label="Code" autocomplete="off" autocapitalize="characters" spellcheck="false">
        <button type="button" class="btn primary" data-go>Get decks</button></div>`;
    say('');
    const input = $('[data-in]'), go = $('[data-go]');
    if (!document.documentElement.classList.contains('touch')) input.focus();
    input.addEventListener('keydown', e => { if (e.key === 'Enter') { e.preventDefault(); go.click(); } });
    go.onclick = async () => {
      go.disabled = true;
      say('Looking for the other device…');
      try { await call('receive', { code: input.value }); } catch (e) { if (mine === turn) { say(e.message, 'dc-bad'); go.disabled = false; } return; }
      follow(mine, s => {
        if (s.state === 'found') { found(s.found); return true; }
        if (s.state === 'failed' || s.state === 'none') { say(s.error || 'That did not work. Try again.', 'dc-bad'); go.disabled = false; return true; }
        say(s.state === 'copying' ? 'Copying…' : 'Looking for the other device…');
        return false;
      });
    };
  }

  /** The decks are here, not saved yet: a deck with the same name but other cards is the player's choice. */
  function found(f) {
    const mine = ++turn, n = f.different.length;
    const save = async different => {
      try {
        const r = await call('save', { different });
        await decks(true).catch(() => {});
        window.dispatchEvent(new CustomEvent('decks-changed', { detail: {} }));
        if (mine !== turn) return;
        body.innerHTML = '';
        const text = doneText(r, f.same);
        say(text, 'dc-good');
        toast(text, 'good');
      } catch (e) { say(e.message, 'dc-bad'); }
    };
    if (!n) { body.innerHTML = ''; say('Saving…'); save('skip'); return; }
    body.innerHTML = `<p><b>${n === 1 ? 'One deck is' : n + ' decks are'} different here:</b> ${f.different.slice(0, 6).map(x => esc(deckTitle(x))).join(', ')}${n > 6 ? ` and ${n - 6} more` : ''}.</p>
      <div class="dc-pick">
        <button type="button" class="btn primary" data-do="replace">Use the new version${n > 1 ? 's' : ''}</button>
        <button type="button" class="btn" data-do="both">Keep both</button>
        <button type="button" class="btn" data-do="skip">Leave mine</button></div>`;
    say(f.new ? `${f.new === 1 ? '1 new deck is' : f.new + ' new decks are'} added either way.` : '');
    body.querySelectorAll('[data-do]').forEach(b => { b.onclick = () => { body.querySelectorAll('button').forEach(x => { x.disabled = true; }); save(b.dataset.do); }; });
  }

  const show = async mode => {
    d.querySelectorAll('[data-mode]').forEach(b => { b.classList.toggle('on', b.dataset.mode === mode); b.setAttribute('aria-pressed', b.dataset.mode === mode); });
    turn++;
    await call('stop').catch(() => {});
    if (d.open) mode === 'send' ? send() : get();
  };
  d.querySelectorAll('[data-mode]').forEach(b => { b.onclick = () => show(b.dataset.mode); });
  d.addEventListener('close', () => { turn++; call('stop').catch(() => {}); });
  show(first);
}
