// 0.7.1: the look (common/look.css) is one stylesheet that has to come last, and "Classic" is the app without it
import fs from 'node:fs'; import path from 'node:path';
export default async ({ eq, root }) => {
  const app = path.join(root, 'bridge/web/app'), read = f => fs.readFileSync(path.join(app, f), 'utf8'), { LOOKS, lookFile } = await import(path.join(app, 'common/themes.js')), { files } = await import(path.join(root, 'tools/look/themes.mjs'));
  const sheets = fs.readdirSync(path.join(app, 'common')).filter(f => /^look(-\w+)?\.css$/.test(f)).sort();
  eq('every theme has its style sheet, and none is left over', [...new Set(LOOKS.map(l => lookFile(l[0])))].sort(), sheets);
  eq('the themes are made from look.css as it is now (node tools/look/themes.mjs)', files().filter(([f, t]) => fs.readFileSync(f, 'utf8').replace(/\r\n/g, '\n') !== t).map(([f]) => path.basename(f)), []);
  for (const f of ['index.html', 'join.html']) eq(`${f}: the theme is there before the first paint`, LOOKS.map(l => l[0]).filter(v => v !== 'study' && !new RegExp(`\\b${v}\\b`).test(read(f).match(/<script>try[^\n]*/)[0])), []);
  const missing = [], open = []; for (const f of sheets) { const css = read('common/' + f).replace(/\/\*[\s\S]*?\*\//g, '');
    missing.push(...[...css.matchAll(/url\("([^"]+)"\)/g)].map(m => path.join('common', m[1])).filter(f => !fs.existsSync(path.join(app, f)))); if (css.split('{').length !== css.split('}').length) open.push(f); }
  eq('every picture and font they use is there', missing, []);
  eq('braces close', open, []);
  for (const f of ['index.html', 'join.html']) eq(`${f}: the last stylesheet`, /look\.css/.test([...read(f).matchAll(/<link rel="stylesheet"[^>]*>/g)].at(-1)[0]), true);
  const js = d => fs.readdirSync(path.join(app, d)).filter(f => f.endsWith('.js')).map(f => path.join(d, f)), all = ['shell.js', ...js('common'), ...js('table'), ...js('views')];
  eq('no script puts a style behind it', all.filter(f => /document\.head\.append(Child)?\(|document\.head\.last(Element)?Child/.test(read(f))), []);
  eq('the font licences come with the fonts', ['alegreya-OFL.txt', 'alegreyasans-OFL.txt', 'cinzel-OFL.txt'].filter(f => !fs.existsSync(path.join(app, 'assets/look', f))), []);
};
