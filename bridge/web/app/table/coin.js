// Proliferate fork: the 3D coin. It appears only when a card flips one ({"type":"coinToss"} from the rules engine), never
// on a player's wish; the side and who won are the engine's.
// GPL-3.0-or-later; see NOTICE.md.
const SPIN_MS = 1800, HOLD_MS = 1500, EDGE = 14;

const face = (cls, word, art) => `<div class="tw-coin-face ${cls}"><svg viewBox="0 0 100 100" aria-hidden="true">
  <circle cx="50" cy="50" r="44" fill="none" stroke="#7a5310" stroke-width="2" stroke-dasharray="2 3"/>
  ${art}<text x="50" y="79" text-anchor="middle" font-size="12" font-weight="800" letter-spacing="1.5" fill="#5a3b08">${word}</text></svg></div>`;
const CROWN = '<path d="M28 58 24 30l15 12 11-20 11 20 15-12-4 28z" fill="#8a5d12" stroke="#5a3b08" stroke-width="2" stroke-linejoin="round"/>';
const STAR = '<path d="m50 18 7 17 19 2-14 13 4 19-16-10-16 10 4-19-14-13 19-2z" fill="#8a5d12" stroke="#5a3b08" stroke-width="2" stroke-linejoin="round"/>';

/** root: the table. coin.toss(message) queues one toss; coin.destroy() removes everything. */
export function createCoin(root, { still = () => false, sound = () => {} } = {}) {
  const box = document.createElement('div');
  box.className = 'tw-coin-layer';
  box.hidden = true;
  const edge = Array.from({ length: EDGE }, (_, i) => `<i class="tw-coin-edge" style="transform:translateZ(${i - EDGE / 2}px)"></i>`).join('');
  box.innerHTML = `<div class="tw-coin-stage"><div class="tw-coin-lift"><div class="tw-coin">${edge}${face('heads', 'HEADS', CROWN)}${face('tails', 'TAILS', STAR)}</div></div></div>
    <p class="tw-coin-say" role="status" aria-live="assertive"></p>`;
  root.appendChild(box);
  const coin = box.querySelector('.tw-coin'), lift = box.querySelector('.tw-coin-lift'), say = box.querySelector('.tw-coin-say');
  const waiting = [];
  let last = {}, busy = false, timer = 0, gone = false;

  function words(m) {
    const who = m.mine || m.by === 'you' ? 'You' : m.by || 'Someone';
    const got = m.call ? `${who} ${m.won ? 'won' : 'lost'} the flip (${m.result})${m.streak > 1 ? ` · ${m.streak} in a row` : ''}` : `${who} flipped ${m.result}`;
    return m.card ? `${m.card}: ${got}` : got;
  }
  function next() {
    const m = waiting.shift();
    if (!m || gone) { busy = false; box.hidden = true; return; }
    busy = true;
    box.hidden = false;
    const end = m.result === 'tails' ? 180 : 0, quiet = still() || !coin.animate;
    const spin = m.streak > 1 || waiting.length ? SPIN_MS * .6 : SPIN_MS;   // "flip until you lose": the later ones are quicker
    say.textContent = '';
    coin.style.transform = `rotateX(${end}deg)`;
    if (!quiet) {   // six turns and the last half one, up and back down
      coin.animate([{ transform: 'rotateX(0deg) rotateZ(0deg)' }, { transform: `rotateX(${2160 + end}deg) rotateZ(360deg)` }],
        { duration: spin, easing: 'cubic-bezier(.2,.55,.3,1)' });
      lift.animate([{ transform: 'translateY(0) scale(.8)' }, { transform: 'translateY(-150px) scale(1.25)', offset: .45 }, { transform: 'translateY(0) scale(1)', offset: .9 },
        { transform: 'translateY(-14px) scale(1)', offset: .95 }, { transform: 'translateY(0) scale(1)' }], { duration: spin, easing: 'ease-in-out' });
    }
    sound();
    timer = setTimeout(() => {
      say.textContent = words(m);
      timer = setTimeout(next, waiting.length ? 700 : HOLD_MS);
    }, quiet ? 100 : spin);
  }
  return {
    toss(m) {
      if (gone || !m || (m.result !== 'heads' && m.result !== 'tails')) return;
      const same = m.card === last.card && m.by === last.by;
      m.streak = m.call && m.won ? (same ? last.streak : 0) + 1 : 0;   // Okaun, Zndrsplt: how many wins so far
      last = m;
      if (waiting.length >= 4) waiting.shift();   // a card that flips twenty coins shows the last few
      waiting.push(m);
      if (!busy) next();
    },
    destroy() { gone = true; clearTimeout(timer); box.remove(); },
  };
}
