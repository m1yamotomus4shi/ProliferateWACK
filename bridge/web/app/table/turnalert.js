// Proliferate fork: the table waits for you while you are in another window: the title says so and a soft bell rings once
// (and once more after a minute). GPL-3.0-or-later; see NOTICE.md.
import { alertSound } from '../common/audio.js';

export const ALERTS = [['on', 'A sound and the title'], ['title', 'Only the title'], ['off', 'Nothing']];
const AGAIN = 60000;

/** o: {signal, mode() -> 'on' | 'title' | 'off'} */
export function createTurnAlert(o) {
  let title = null, timer = 0, bell = 0, rung = 0, n = 0;
  const away = () => document.hidden || !document.hasFocus();
  function stop() {
    clearInterval(timer); clearTimeout(bell); timer = 0;
    if (title != null) document.title = title;
    title = null;
  }
  const ring = () => { if (o.mode() === 'on') { rung = Date.now(); alertSound('turn_start'); } };
  /** The table asks you something that is not answered by itself. mine = it is your own turn. */
  function asked(mine) {
    if (o.mode() === 'off' || !away()) { stop(); return; }
    const text = mine ? 'Your turn!' : 'The table waits for you';
    if (title == null) title = document.title;
    clearInterval(timer);
    const paint = () => { if (!away()) stop(); else document.title = n++ % 2 ? title : `● ${text}`; };
    n = 0; paint();
    timer = setInterval(paint, 1000);
    if (Date.now() - rung > 20000) ring();
    clearTimeout(bell);
    bell = setTimeout(() => { if (timer && away()) ring(); }, AGAIN);
  }
  addEventListener('focus', stop, { signal: o.signal });
  o.signal.addEventListener('abort', stop);
  return { asked, stop };
}
