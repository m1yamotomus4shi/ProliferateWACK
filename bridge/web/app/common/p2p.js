// Proliferate fork: "connect with codes" screens (the server side is bridge/src/mtgar/bridge/P2p.java).
// GPL-3.0-or-later; see NOTICE.md.
import { get, post } from './api.js';
import { toast } from './ui.js';

const call = async (what, body) => {
  const r = await post('/api/online/p2p/' + what, body);
  if (!r || r.ok === false) throw new Error((r && r.error) || 'That did not work.');
  return r;
};

const box = (label, id, readonly, placeholder = '') => `<label class="field" style="margin-top:10px">${label}
  <textarea id="${id}" rows="3" spellcheck="false" autocomplete="off" ${readonly ? 'readonly' : ''} placeholder="${placeholder}" style="width:100%;font-family:monospace;font-size:12px;word-break:break-all"></textarea></label>`;

async function copy(area) {
  area.select();
  try { await navigator.clipboard.writeText(area.value); toast('Copied. Send it in a private message.'); }
  catch { toast('Press Ctrl+C to copy it', 'bad'); }
}

/** The friend's box. onConnected(invite) gets "127.0.0.1:<port>/<CODE>", this computer's end of the connection. */
export function guestCodes(el, onConnected) {
  el.innerHTML = `<h3>In another house? Connect with codes</h3>
    <p class="small dim">Make a code, send it to your host, then paste the reply they send back.</p>
    <div class="row"><button type="button" class="btn sm" data-make>1. Make my code</button></div>
    <div data-mine hidden>${box('Your code (send this to your host)', 'p2pMine', true)}
      <div class="row" style="margin-top:6px"><button type="button" class="btn sm" data-copy>Copy</button></div>
      ${box("2. Your host's reply", 'p2pReply', false, 'Paste the reply here')}
      <div class="row" style="margin-top:6px"><button type="button" class="btn sm primary" data-go>Connect</button></div></div>
    <p class="small" data-say aria-live="polite"></p>`;
  const $ = s => el.querySelector(s);
  const say = (text, bad) => { $('[data-say]').textContent = text; $('[data-say]').className = 'small ' + (bad ? 'ol-bad' : 'dim'); };
  $('[data-make]').onclick = async () => {
    $('[data-make]').disabled = true;
    say('Making your code…');
    try {
      $('#p2pMine').value = (await call('invite')).code;
      $('#p2pReply').value = '';
      $('[data-mine]').hidden = false;
      say('Keep this screen open until you have pasted the reply.');
    } catch (e) { say(e.message, true); }
    $('[data-make]').disabled = false;
  };
  $('[data-copy]').onclick = () => copy($('#p2pMine'));
  $('[data-go]').onclick = async () => {
    $('[data-go]').disabled = true;
    say('Connecting…');
    try {
      const { invite } = await call('accept', { code: $('#p2pReply').value });
      for (let i = 0; i < 40 && el.isConnected; i++) {
        const s = await get('/api/online/p2p/status');
        if (s.state === 'connected') { say('Connected.'); onConnected(invite); return; }
        if (s.state === 'failed') break;
        await new Promise(done => setTimeout(done, 1000));
      }
      say("Couldn't connect directly. Make a new code and try once more. If it still fails, one of your networks blocks direct connections: use Tailscale.", true);
    } catch (e) { say(e.message, true); }
    $('[data-go]').disabled = false;
  };
}

/** The host's box, inside an open room. */
export function hostCodes(el) {
  el.innerHTML = `<div class="ol-where-h">Friends in another house: connect with codes</div>
    <p class="small dim">Paste the code your friend sends you, then send them the reply. One friend at a time.</p>
    ${box("Friend's code", 'p2pTheirs', false, 'Paste their code here')}
    <div class="row" style="margin-top:6px"><button type="button" class="btn sm primary" data-go>Make reply</button></div>
    <div data-out hidden>${box('Your reply (send this back to them)', 'p2pBack', true)}
      <div class="row" style="margin-top:6px"><button type="button" class="btn sm" data-copy>Copy</button></div></div>
    <p class="small ol-bad" data-say aria-live="polite"></p>`;
  const $ = s => el.querySelector(s);
  $('[data-go]').onclick = async () => {
    $('[data-go]').disabled = true;
    $('[data-say]').textContent = '';
    $('[data-out]').hidden = true;
    try {
      $('#p2pBack').value = (await call('reply', { code: $('#p2pTheirs').value })).code;
      $('[data-out]').hidden = false;
      $('#p2pTheirs').value = '';
    } catch (e) { $('[data-say]').textContent = e.message; }
    $('[data-go]').disabled = false;
  };
  $('[data-copy]').onclick = () => copy($('#p2pBack'));
}
