// Proliferate fork: every text of the app that a person can read, as keys for common/lang.js. Reads the sources (acorn), not the
// running app. node collect.mjs <node_modules with acorn, acorn-walk, playwright> -> JSON [{key, files}] on stdout.
import { createRequire } from 'node:module';
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join, relative, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
const APP = join(dirname(fileURLToPath(import.meta.url)), '../../bridge/web/app');
const need = d => createRequire(join(d, 'x.js'));
const acorn = need(process.argv[2])('acorn'), walk = need(process.argv[2])('acorn-walk'), { chromium } = need(process.argv[3])('playwright');
const files = d => readdirSync(d).flatMap(f => { const p = join(d, f); return statSync(p).isDirectory() ? /fixtures|assets|legal|data/.test(f) ? [] : files(p) : /\.(js|html)$/.test(f) && !/standalone|preview|lang\.js/.test(f) ? [p] : []; });
const found = [];   // {file, html}
const put = (file, html) => found.push({ file, html });
const HOLE = '\uE000';
/** The texts a node can be: literals, templates, a ? b : c, a + b. Holes are \uE000. */
function forms(n, depth = 0) {
  if (!n) return [HOLE];
  if (n.type === 'CallExpression' && /^(icon|ico|svg|mark)$/.test(n.callee.name || '')) return ['<svg></svg>'];
  if (n.type === 'Literal') return [typeof n.value === 'string' ? n.value : HOLE];
  if (n.type === 'ConditionalExpression' && depth < 3) { const a = [...forms(n.consequent, depth + 1), ...forms(n.alternate, depth + 1)]; return a.length <= 4 ? [...new Set(a)] : [HOLE]; }
  if (n.type === 'LogicalExpression' && depth < 3) { const r = forms(n.right, depth + 1); return n.operator === '&&' ? [...new Set([...r])] : [...new Set([HOLE, ...r])]; }
  if (n.type === 'TemplateLiteral') { let out = ['']; n.quasis.forEach((q, i) => { out = out.map(s => s + (q.value.cooked ?? '')); if (i < n.expressions.length) out = mix(out, forms(n.expressions[i], depth + 1)); }); return out; }
  if (n.type === 'BinaryExpression' && n.operator === '+') return mix(forms(n.left, depth), forms(n.right, depth));
  return [HOLE];
}
function mix(a, b) { if (a.length * b.length > 12) b = [HOLE]; return a.flatMap(x => b.map(y => x + y)); }
for (const f of files(APP)) {
  const src = readFileSync(f, 'utf8'), rel = relative(APP, f), codes = [];
  if (f.endsWith('.html')) { put(rel, src.replace(/<script[\s\S]*?<\/script>|<style[\s\S]*?<\/style>|<!--[\s\S]*?-->|<\/?(?:html|head|body|!doctype)[^>]*>/gi, '')); for (const m of src.matchAll(/<script type="module">([\s\S]*?)<\/script>/g)) codes.push(m[1]); }
  else codes.push(src);
  for (const c of codes) {
    let ast; try { ast = acorn.parse(c, { ecmaVersion: 'latest', sourceType: 'module' }); } catch (e) { console.error(rel, e.message); continue; }
    const inner = new Set();
    walk.fullAncestor(ast, (n, anc) => {
      if (!['Literal', 'TemplateLiteral', 'BinaryExpression'].includes(n.type)) return;
      const up = anc.at(-2) || {};
      if (up.type === 'ImportDeclaration' || up.type === 'BinaryExpression' && up.operator === '+' && n.type !== 'BinaryExpression' && false) return;
      if (up.type === 'BinaryExpression' && ['===', '!==', '==', '!='].includes(up.operator)) return;
      if (up.type === 'MemberExpression' || up.type === 'Property' && up.key === n || up.type === 'TaggedTemplateExpression') return;
      if (up.type === 'CallExpression' && /^(querySelector|querySelectorAll|closest|matches|getElementById|addEventListener|removeEventListener|setProperty|includes|startsWith|endsWith|getAttribute|createElement|indexOf|getItem|import)$/.test(up.callee.property?.name || up.callee.name || '')) return;
      if (n.type === 'BinaryExpression' && n.operator !== '+') return;
      if (n.type === 'Literal' && typeof n.value !== 'string') return;
      for (const s of forms(n)) if (/[A-Za-z]{2}/.test(s)) put(rel, s);
    });
  }
}
const b = await chromium.launch(), p = await b.newPage();
await p.route('**/*', r => r.fulfill({ status: 200, contentType: r.request().url().endsWith('.js') ? 'text/javascript' : 'text/html', body: r.request().url().endsWith('lang.js') ? readFileSync(join(APP, 'common/lang.js'), 'utf8') : '<!doctype html><body>' }));
await p.goto('http://x.test/common/');
const keys = await p.evaluate(async ({ found, HOLE }) => {
  const L = await import('http://x.test/common/lang.js'), out = new Map();
  const put = (k, f) => { let n = 0; k = k.replace(/\s+/g, ' ').trim().replace(/\uE000/g, () => `%${++n}`); if (n > 9 || !/[A-Za-z]{2}/.test(k.replace(/%\d|<\/?\d+\/?>/g, ''))) return; if (!out.has(k)) out.set(k, new Set()); out.get(k).add(f); };
  const TEXT = e => [...e.childNodes].some(n => n.nodeType === 3 && /[A-Za-z]/.test(n.data));
  for (const { file, html } of found) {
    if (!/[<>]/.test(html)) { put('\u0001' + html, file); continue; }
    const t = document.createElement('template'); t.innerHTML = html;
    const go = e => { if (e.nodeType === 1) { for (const a of ['title', 'aria-label', 'placeholder', 'data-tip', 'alt', 'label']) if (e.getAttribute(a)) put(e.getAttribute(a), file); if (/^(SCRIPT|STYLE)$/.test(e.nodeName)) return; }
      const has = TEXT(e);
      if (has && e.firstElementChild) { const s = L.sentence(e); if (s.length < 900) put(s, file); for (const c of e.children) go(c); return; }
      for (const c of e.childNodes) if (c.nodeType === 3) put(c.data, file); else if (c.nodeType === 1) go(c); };
    go(t.content);
  }
  return [...out].map(([key, f]) => ({ key, files: [...f] }));
}, { found, HOLE });
await b.close();
console.log(JSON.stringify(keys));
