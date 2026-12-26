// 0.7.1: the look (common/look.css) is one stylesheet that has to come last, and "Classic" is the app without it
import fs from 'node:fs'; import path from 'node:path';
export default async ({ eq, root }) => {
  const app = path.join(root, 'bridge/web/app'), read = f => fs.readFileSync(path.join(app, f), 'utf8'), css = read('common/look.css').replace(/\/\*[\s\S]*?\*\//g, '');
  eq('every picture and font it uses is there', [...css.matchAll(/url\("([^"]+)"\)/g)].map(m => path.join('common', m[1])).filter(f => !fs.existsSync(path.join(app, f))), []);
  eq('braces close', css.split('{').length, css.split('}').length);
  for (const f of ['index.html', 'join.html']) eq(`${f}: the last stylesheet`, /look\.css/.test([...read(f).matchAll(/<link rel="stylesheet"[^>]*>/g)].at(-1)[0]), true);
  const js = d => fs.readdirSync(path.join(app, d)).filter(f => f.endsWith('.js')).map(f => path.join(d, f)), all = ['shell.js', ...js('common'), ...js('table'), ...js('views')];
  eq('no script puts a style behind it', all.filter(f => /document\.head\.append(Child)?\(|document\.head\.last(Element)?Child/.test(read(f))), []);
  eq('the font licences come with the fonts', ['alegreya-OFL.txt', 'alegreyasans-OFL.txt'].filter(f => !fs.existsSync(path.join(app, 'assets/look', f))), []);
};
