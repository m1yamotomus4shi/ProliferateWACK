// Proliferate fork: less text at once. autoShorten() keeps the first sentence of a long help text and puts the rest behind
// "more"; sectionTabs() shows one group of a page's sections at a time. GPL-3.0-or-later; see NOTICE.md.
const HELP = '.set-row .lbl > span, .ol-check > span, p.small.dim, p.dim.small, .page-head p';
const LONG = 105, KEEP = 24;

/** Where the text may be cut: after "Title · " (a check box) or after its first sentence. -1 = leave it whole. */
export function cutAt(text, titled) {
  if (titled) { const i = text.indexOf(' · '); if (i > 0 && text.length - i > 50) return i; }
  if (text.length < LONG) return -1;
  const m = /[.!?](?=\s+\S)/g;
  for (let r = m.exec(text); r; r = m.exec(text)) if (r.index + 1 >= KEEP && !/\b(e\.g|i\.e|vs|etc)$/i.test(text.slice(0, r.index))) return text.length - r.index > 34 ? r.index + 1 : -1;
  return -1;
}

function shorten(e) {
  if (e.dataset.cp || e.closest('.cp-all, dialog, .notice')) return;
  const text = e.textContent, cut = cutAt(text, e.parentElement?.classList.contains('ol-check'));
  if (cut < 0) return;
  // the text node the cut falls into
  const w = document.createTreeWalker(e, NodeFilter.SHOW_TEXT);
  let left = cut, n = w.nextNode();
  while (n && left > n.nodeValue.length) { left -= n.nodeValue.length; n = w.nextNode(); }
  if (!n) return;
  const r = document.createRange();
  r.setStart(n, left); r.setEnd(e, e.childNodes.length);
  const rest = document.createElement('span');
  rest.className = 'cp-rest'; rest.hidden = true;
  rest.append(r.extractContents());
  const b = document.createElement('button');
  b.type = 'button'; b.className = 'cp-more'; b.textContent = 'more'; b.setAttribute('aria-expanded', 'false');
  b.onclick = ev => { ev.preventDefault(); ev.stopPropagation(); rest.hidden = !rest.hidden; b.textContent = rest.hidden ? 'more' : 'less'; b.setAttribute('aria-expanded', String(!rest.hidden)); };
  e.append(rest, ' ', b);
  e.dataset.cp = '1';
}

/** Shortens the help in this view now and after it is drawn again. Returns a function that stops it. */
export function autoShorten(view) {
  let asked = 0;
  const run = () => { asked = 0; view.querySelectorAll(HELP).forEach(e => {
    if (e.dataset.cp && !e.querySelector(':scope .cp-more')) delete e.dataset.cp;   // its text was written anew
    shorten(e);
  }); };
  const seen = new MutationObserver(() => { if (!asked) asked = requestAnimationFrame(run); });
  run();
  seen.observe(view, { childList: true, subtree: true });
  return () => { seen.disconnect(); cancelAnimationFrame(asked); };
}

/** tabs: [[label, [section, ...]], ...]. nav gets one button each; only the chosen group's sections show. */
export function sectionTabs(nav, tabs, key) {
  const pick = i => {
    tabs.forEach(([, secs], k) => secs.forEach(s => { s.hidden = k !== i; }));
    nav.querySelectorAll('button').forEach((b, k) => b.setAttribute('aria-selected', String(k === i)));
    try { sessionStorage.setItem(key, String(i)); } catch { /* blocked */ }
  };
  nav.innerHTML = '';
  nav.setAttribute('role', 'tablist');
  tabs.forEach(([label], i) => { const b = document.createElement('button'); b.type = 'button'; b.setAttribute('role', 'tab'); b.textContent = label; b.onclick = () => pick(i); nav.append(b); });
  let first = 0;
  try { first = Number(sessionStorage.getItem(key)) || 0; } catch { /* blocked */ }
  pick(first < tabs.length ? first : 0);
}
