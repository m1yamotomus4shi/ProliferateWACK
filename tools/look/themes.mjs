// Makes the other looks out of the first one: node tools/look/themes.mjs   (a web check compares the files)
//   bridge/web/app/common/look.css  ->  common/look-<name>.css
// Every colour of look.css has a job by its lightness and hue: ground (dark browns), metal (golds), paper and light text (creams), felt
// (greens). Each look gives those jobs its own hue; how light a colour is stays, so what could be read before can be read now. Colours that
// mean something (good, bad, attack, block) are left alone. Pictures come from assets/look/<name>/ (tools/look/art.mjs), and what only
// that look has is in tools/look/<name>.css. GPL-3.0-or-later; see NOTICE.md.
import fs from 'node:fs'; import path from 'node:path'; import { fileURLToPath } from 'node:url';
const here = path.dirname(fileURLToPath(import.meta.url)), app = path.join(here, '../../bridge/web/app');

/** hue (degrees, OKLCH) and how colourful compared with the first look, for each job. mark = the red ink of headings on paper. */
export const THEMES = {
  frost: { title: 'Frozen Citadel', ground: [252, .85, .055], metal: [228, .78], paper: [235, .42], felt: [240, 1.3], mark: '#12466e' },
  realm: { title: 'Old Kingdom', ground: [62, .38, .03], metal: [88, 1.12], paper: [84, 1], felt: [262, 2.1], mark: '#7a1408' },
  keep: { title: 'Royal Keep', ground: [262, .95, .065], metal: [90, 1.1], paper: [92, .55], felt: [262, 2.5], mark: '#1c3f8c' },
  warcamp: { title: 'War Camp', ground: [27, .62, .04], metal: [58, .55], paper: [70, .82], felt: [26, 1.7], mark: '#8c1206' },
  grove: { title: 'Moonlit Grove', ground: [300, .8, .06], metal: [178, .72], paper: [165, .5], felt: [172, 1.15], mark: '#46246e' },
  forge: { title: 'Ember Forge', ground: [36, .55, .035], metal: [58, 1.22], paper: [66, .85], felt: [35, .8], mark: '#8a1e04' },
  arcane: { title: 'Star Tower', ground: [288, 1.05, .08], metal: [322, .8], paper: [300, .42], felt: [285, 2.2], mark: '#6a1a5e' },
};
const MARKS = new Set(['#7a2408', '#a32a18', '#6a1a05', '#5e1603']);

const lin = v => (v /= 255, v <= .04045 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4), gam = v => Math.round(255 * Math.min(1, Math.max(0, v <= .0031308 ? v * 12.92 : 1.055 * v ** (1 / 2.4) - .055)));
export function toLch([r, g, b]) {
  r = lin(r); g = lin(g); b = lin(b);
  const l = Math.cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b), m = Math.cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b), s = Math.cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b);
  const L = .2104542553 * l + .793617785 * m - .0040720468 * s, A = 1.9779984951 * l - 2.428592205 * m + .4505937099 * s, B = .0259040371 * l + .7827717662 * m - .808675766 * s;
  return [L, Math.hypot(A, B), (Math.atan2(B, A) * 180 / Math.PI + 360) % 360];
}
const raw = (L, C, H) => {
  const A = C * Math.cos(H * Math.PI / 180), B = C * Math.sin(H * Math.PI / 180), l = (L + .3963377774 * A + .2158037573 * B) ** 3, m = (L - .1055613458 * A - .0638541728 * B) ** 3, s = (L - .0894841775 * A - 1.291485548 * B) ** 3;
  return [4.0767416621 * l - 3.3077115913 * m + .2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - .3413193965 * s, -.0041960863 * l - .7034186147 * m + 1.707614701 * s];
};
/** Back to r, g, b: less colourful until the screen can show it. */
export function toRgb(L, C, H) { let v = raw(L, C, H); while (C > .002 && v.some(x => x < -.001 || x > 1.001)) v = raw(L, C *= .95, H); return v.map(gam); }

export function recolour(rgb, t) {
  const [L, C, H] = toLch(rgb);
  if (L < .02 || L > .995) return rgb;
  if (H > 112 && H < 140 && L < .5) return toRgb(L, Math.min(.12, C * t.felt[1]), t.felt[0]);
  if (C > .02 && !(H >= 41 && H <= 112)) return rgb;          // a colour that means something
  if (C > .1 && L > .5) return toRgb(L, C * t.metal[1], t.metal[0]);
  if (L < .45) return toRgb(L, Math.min(t.ground[2], C * t.ground[1]), t.ground[0]);
  return toRgb(L, C * (C > .075 ? (t.paper[1] + t.metal[1]) / 2 : t.paper[1]), t.paper[0]);
}
const hex = c => '#' + c.map(v => v.toString(16).padStart(2, '0')).join('');
export function theme(css, name, extra = '') {
  // what these stand for is the same in every look
  const kept = [], t = THEMES[name], body = css.replace(/^\/\*[\s\S]*?\*\/\s*/, '').replace(/--(?:t-)?(?:good|bad|warn|info|violet|sel|target|attack|block): #[0-9a-f]{3,6}/gi, m => `\u0001${kept.push(m) - 1}\u0001`)
    .replace(/url\("\.\.\/assets\/look\/([\w-]+\.(?:webp|svg))"\)/g, (m, f) => `url("../assets/look/${name}/${f}")`)
    .replace(/#([0-9a-f]{6}|[0-9a-f]{3})\b/gi, m => { if (MARKS.has(m.toLowerCase())) return t.mark; let h = m.slice(1); if (h.length === 3) h = [...h].map(x => x + x).join(''); return hex(recolour([0, 2, 4].map(i => parseInt(h.slice(i, i + 2), 16)), t)); })
    .replace(/rgba\((\d+), (\d+), (\d+), ([\d.]+)\)/g, (m, r, g, b, a) => `rgba(${recolour([+r, +g, +b], t).join(', ')}, ${a})`)
    .replace(/(--(?:n\d|g\d|glow(?:-2)?): )(\d+), (\d+), (\d+)/g, (m, k, r, g, b) => k + recolour([+r, +g, +b], t).join(', '))
    .replace(/\u0001(\d+)\u0001/g, (m, i) => kept[i]);
  return `/* "${t.title}": made by tools/look/themes.mjs from look.css and tools/look/${name}.css; edit those. GPL-3.0-or-later; see NOTICE.md. */\n${body.trimEnd()}\n\n/* ================================================================ only this look */\n${extra}`;
}
export const files = () => Object.keys(THEMES).map(n => [path.join(app, `common/look-${n}.css`), theme(fs.readFileSync(path.join(app, 'common/look.css'), 'utf8').replace(/\r\n/g, '\n'), n, fs.existsSync(path.join(here, n + '.css')) ? fs.readFileSync(path.join(here, n + '.css'), 'utf8').replace(/\r\n/g, '\n') : '')]);
if (process.argv[1] === fileURLToPath(import.meta.url)) for (const [f, text] of files()) { fs.writeFileSync(f, text); console.log(path.basename(f), text.length); }
