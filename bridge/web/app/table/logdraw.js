// Proliferate fork: a line of the short log as a picture: small cards, who did it to whom, and what it cost. GPL-3.0-or-later; see NOTICE.md.
// The cards are shown whole (never cropped). logstory.js decides what is told, this only draws it.
import { esc, icon } from './util.js';
import { names } from './logstory.js';

const SIGN = { cast: 'spark', use: 'gear', attack: 'sword', block: 'shield', discard: 'hand', dies: 'grave', 'leaves play': 'grave', 'is exiled': 'exile', life: 'heart', poison: 'poison' };
const signed = n => (n < 0 ? '−' : '+') + Math.abs(n);

/** o: {mark(html), face(player) -> html, known(card name), find(words) -> the card names in them} */
export function rowHtml(r, o) {
  const v = r.v, sign = name => `<i class="tw-lg-sign">${icon(name)}</i>`;
  const mini = (name, badge = '') => o.known(name) ? `<span class="tw-logcard tw-lg-card" data-name="${esc(name)}">${badge ? `<b>${badge}</b>` : ''}</span>` : '';
  const text = `<span class="tw-lg-text">${r.tag ? `<i class="tw-logtag">${esc(r.tag)}</i>` : ''}${o.mark(esc(r.t))}${r.d ? ` <span class="tw-logdet">— ${o.mark(esc(r.d))}</span>` : ''}</span>`;
  if (!v) return `${r.k === 'block' ? sign('shield') : r.k === 'gone' ? sign('grave') : ''}${text}`;
  if (v.type === 'life') {
    const d = v.to - v.from;
    return `${o.face(v.p)}<span class="tw-lg-main"><span class="tw-lg-name">${o.mark(esc(v.p))}</span><b class="tw-lg-n">${signed(d)}</b><span class="tw-lg-to">${v.from} → <b>${v.to}</b></span></span>`
      + (v.by.length ? `<span class="tw-lg-by">${v.by.slice(0, 4).map(([c, n]) => `<span class="tw-lg-why">${mini(c)}<span>${o.mark(esc(c))}${v.by.length > 1 || n !== d ? ` <b>${signed(n)}</b>` : ''}</span></span>`).join('')}${v.by.length > 4 ? `<span class="tw-lg-more">and ${v.by.length - 4} more</span>` : ''}</span>` : '');
  }
  const n = new Map(); for (const x of v.items.flatMap(x => o.known(x) ? [x] : o.find(x))) n.set(x, (n.get(x) || 0) + 1);   // ("Hawk and Bear" attack: one line of the game)
  const all = [...n], shown = all.slice(0, 6), rest = all.slice(6).reduce((s, [, k]) => s + k, 0);
  const cards = `<span class="tw-lg-cards">${shown.map(([c, k]) => mini(c, k > 1 ? `×${k}` : '')).join('')}${rest ? `<span class="tw-lg-more">+${rest}</span>` : ''}</span>`;
  const by = v.who ? o.face(v.who) : sign(SIGN[v.type] || 'grave');
  if (v.type === 'attack') return `${by}${sign('sword')}${o.face(v.def)}${cards}${text}`;
  return `${by}${cards}${text}`;
}

/** What a turn cost, on its heading: "You −6", "Bob +2". */
export const sumHtml = (story, o) => [...story.life].filter(([, x]) => x.from !== x.to).map(([p, x]) => `<span class="tw-lg-sum ${x.to < x.from ? 'tw-lg-down' : 'tw-lg-up'}">${o.mark(esc(p))} <b>${signed(x.to - x.from)}</b></span>`).join('');
export { names };
