// Draws the pictures of the looks: node tools/look/art.mjs <folder with the photographs> [frost realm …]   (needs Playwright)
//   -> bridge/web/app/assets/look/<name>/: wood, moss, hide, vellum, plank (grounds), frame (metal corners), map (Home), vine-*, sprig
// The grounds are CC0 photographs from Poly Haven (names below, 1K diffuse .jpg), used for their grain only: each gets that look's colours.
// Frames, corners and scenes are drawn here. GPL-3.0-or-later; see NOTICE.md.
import fs from 'node:fs'; import path from 'node:path'; import { fileURLToPath, pathToFileURL } from 'node:url'; import { createRequire } from 'node:module';
const here = path.dirname(fileURLToPath(import.meta.url)), out = path.join(here, '../../bridge/web/app/assets/look'), [, , photos, ...only] = process.argv;
const { chromium } = createRequire(process.env.PLAYWRIGHT || import.meta.url)('playwright');

// ------------------------------------------------------------------ what each look is made of
// ground: [photograph, colours from dark to light, contrast, tile width, tile height]
export const ART = {
  frost: { wood: ['japanese_stone_wall', ['#04080e', '#142233', '#2c4258', '#5a7d99'], 1, 768, 880], moss: ['dark_rock', ['#071523', '#12324b', '#1a435e', '#4a8cad'], 1, 768, 768], hide: ['blue_metal_plate', ['#0b131d', '#1b2a3a', '#2a3d50', '#4a647c'], .8, 768, 768],
    vellum: ['leather_red_03', ['#9db6c8', '#c3d5e1', '#d5e3ec', '#eef6fb'], .7, 768, 768], plank: ['rock_face_03', ['#16293b', '#2d4a63', '#416580', '#82aac6'], .55, 800, 800],
    metal: ['#f4fcff', '#9fc3da', '#4d728c', '#1b2f40'], glow: '#7fdcff', corner: 'shard' },
  realm: { wood: ['rock_tile_floor', ['#0c0a08', '#29241e', '#443d33', '#7b705f'], 1, 768, 880], moss: ['leather_red_02', ['#0a1330', '#172a5c', '#203877', '#4867ae'], .7, 768, 768], hide: ['dark_rock', ['#12100d', '#29241f', '#3a332b', '#6a5d4b'], .8, 768, 768],
    vellum: ['leather_red_03', ['#a8884f', '#cdb07a', '#dcc391', '#f0dfb8'], .7, 768, 768], plank: ['rock_face_03', ['#3d0805', '#6d130c', '#8a1d12', '#b8412c'], .45, 800, 800],
    metal: ['#fff0ae', '#e2ad3a', '#94651a', '#3f2707'], glow: '#ffcf4a', corner: 'shield' },
  keep: { wood: ['castle_brick_07', ['#060b18', '#172541', '#2b4067', '#5b7aa8'], .9, 768, 880], moss: ['velour_velvet', ['#0a1a4a', '#143078', '#1b3f96', '#3f69c4'], .8, 768, 768], hide: ['leather_red_02', ['#0a1226', '#16233f', '#1f3053', '#38507c'], .7, 768, 768],
    vellum: ['leather_red_03', ['#b4ab95', '#d6cfbc', '#e4deCe', '#f7f3e8'], .6, 768, 768], plank: ['velour_velvet', ['#0c2160', '#1a3c94', '#234db4', '#5480de'], .5, 800, 800],
    metal: ['#fff6c8', '#ebbf4e', '#9a6f1c', '#3c2a08'], glow: '#6fb4ff', corner: 'crown' },
  warcamp: { wood: ['dark_wooden_planks', ['#0a0504', '#23120e', '#3a1f18', '#6b4032'], 1, 768, 880], moss: ['leather_red_02', ['#260604', '#4a0f0a', '#5f150e', '#93301f'], .9, 768, 768], hide: ['bark_willow', ['#140a08', '#2a1712', '#382019', '#5a382b'], .7, 768, 768],
    vellum: ['leather_red_03', ['#a08058', '#c6a578', '#d6b98e', '#ecd8b4'], 1, 768, 768], plank: ['rusty_metal_02', ['#2a0a07', '#571610', '#7a2015', '#b0452c'], .5, 800, 800],
    metal: ['#f0ddc8', '#a8765c', '#5a2f24', '#1c0d0a'], glow: '#ff4a26', corner: 'spike' },
  grove: { wood: ['bark_willow', ['#0a0713', '#211732', '#37284e', '#6a5488'], .9, 768, 880], moss: ['forest_leaves_02', ['#04130f', '#0e2e29', '#18463c', '#3a7a66'], .8, 768, 768], hide: ['leather_red_03', ['#130c1e', '#281c3a', '#33254a', '#4b3a66'], .8, 768, 768],
    vellum: ['leather_red_03', ['#9fb6a8', '#c0d2c5', '#d0dfd4', '#e9f3eb'], .7, 768, 768], plank: ['bark_willow', ['#1c1230', '#3a2857', '#503a73', '#8468ab'], .6, 800, 800],
    metal: ['#ecfff8', '#a5d8c8', '#548f81', '#1c3a35'], glow: '#8ff5d2', corner: 'leaf' },
  forge: { wood: ['dark_rock', ['#080505', '#1d1512', '#33241d', '#6d4a38'], 1, 768, 880], moss: ['rock_boulder_cracked', ['#120a08', '#241814', '#36241d', '#553a2c'], .8, 768, 768, '#ff6a1c'], hide: ['rusty_metal_02', ['#1a100c', '#30201a', '#412c22', '#6a4632'], .7, 768, 768],
    vellum: ['leather_red_03', ['#b08d68', '#d0b18a', '#dec4a0', '#f1dfc4'], .8, 768, 768], plank: ['rusty_metal_02', ['#2c1710', '#50291b', '#6f3a22', '#ad6236'], .6, 800, 800],
    metal: ['#ffe2b0', '#f09642', '#94461a', '#3a1608'], glow: '#ff8a2c', corner: 'flame' },
  arcane: { wood: ['dark_wooden_planks', ['#070512', '#191233', '#2c2152', '#574690'], .9, 768, 880], moss: ['velour_velvet', ['#170c36', '#2a1659', '#371f70', '#5f43a6'], .8, 768, 768], hide: ['leather_red_02', ['#110c24', '#221a42', '#2e2454', '#483c78'], .7, 768, 768],
    vellum: ['leather_red_03', ['#b3a5c4', '#cfc3dc', '#ded4e8', '#f3edf8'], .7, 768, 768], plank: ['dark_wooden_planks', ['#24143f', '#452a70', '#5d3b8d', '#9069c4'], .6, 800, 800],
    metal: ['#fff0fd', '#e6b4e4', '#94609e', '#371d44'], glow: '#f0a6ff', corner: 'star' },
};
const SIZE = { wood: [1536, 880, .62], moss: [768, 768, .6], hide: [768, 768, .55], vellum: [768, 768, .55], plank: [800, 240, .6] };

/** In the page: the grain of a photograph in other colours. Large light and dark patches go, so the tile does not show. */
async function ground(src, stops, contrast, tw, th, w, h, q, ember) {
  const img = new Image(); img.src = src; await img.decode();
  const cv = (a, b) => Object.assign(document.createElement('canvas'), { width: a, height: b }).getContext('2d', { willReadFrequently: true });
  const a = cv(tw, th); a.imageSmoothingQuality = 'high'; a.drawImage(img, 0, 0, tw, th);
  const big = cv(tw * 3, th * 3); for (let i = 0; i < 9; i++) big.drawImage(a.canvas, i % 3 * tw, (i / 3 | 0) * th);
  const soft = cv(tw, th); soft.filter = 'blur(70px)'; soft.drawImage(big.canvas, -tw, -th);
  const p = a.getImageData(0, 0, tw, th), s = soft.getImageData(0, 0, tw, th).data, d = p.data, n = tw * th, v = new Float32Array(n);
  let sum = 0, sq = 0;
  for (let i = 0; i < n; i++) { const l = k => .3 * k[i * 4] + .59 * k[i * 4 + 1] + .11 * k[i * 4 + 2]; const x = v[i] = l(d) - .85 * l(s); sum += x; sq += x * x; }
  const mean = sum / n, sd = Math.sqrt(sq / n - mean * mean) || 1, rgb = x => [1, 3, 5].map(i => parseInt(x.slice(i, i + 2), 16)), c = stops.map(rgb), hot = ember && rgb(ember);
  for (let i = 0; i < n; i++) {
    const z = (v[i] - mean) / sd, t = Math.min(.999, Math.max(0, .42 + z * .15 * contrast)) * (c.length - 1), k = t | 0, f = t - k, e = hot ? Math.min(1, Math.max(0, (-z - 1.7) * .75)) : 0;
    for (let j = 0; j < 3; j++) { const x = c[k][j] + (c[k + 1][j] - c[k][j]) * f; d[i * 4 + j] = hot ? x + (hot[j] - x) * e : x; }
  }
  a.putImageData(p, 0, 0);
  const o = cv(w, h); for (let y = 0; y < h; y += th) for (let x = 0; x < w; x += tw) o.drawImage(a.canvas, x, y);
  return o.canvas.toDataURL('image/webp', q);
}
/** In the page: a drawing as a picture. */
async function raster(svg, w, h, q) {
  const i = new Image(); i.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg); await i.decode();
  const c = Object.assign(document.createElement('canvas'), { width: w, height: h }); c.getContext('2d').drawImage(i, 0, 0, w, h); return c.toDataURL('image/webp', q);
}

// ------------------------------------------------------------------ drawings
const rnd = seed => () => { seed = seed + 0x6D2B79F5 | 0; let t = Math.imul(seed ^ seed >>> 15, 1 | seed); t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t; return ((t ^ t >>> 14) >>> 0) / 4294967296; };
const f1 = n => Math.round(n * 10) / 10;
const grad = (id, m, dir = "x1='0' y1='0' x2='1' y2='1'") => `<linearGradient id='${id}' ${dir}><stop offset='0' stop-color='${m[0]}'/><stop offset='.45' stop-color='${m[1]}'/><stop offset='1' stop-color='${m[2]}'/></linearGradient>`;
/** The corner of a panel, 64 x 64, upper left. */
const CORNER = {
  shard: (m, g) => `<path d='M3 61V14L14 3H61' fill='none' stroke='url(#g)' stroke-width='1.6'/><path d='M8 48V17L17 8H48' fill='none' stroke='${m[1]}' stroke-opacity='.45' stroke-width='.7'/>
    <g stroke='${m[3]}' stroke-width='.5'><path d='M2 2L22 9L13 13L9 22z' fill='url(#g)'/><path d='M2 2L13 13L9 22z' fill='${m[2]}' fill-opacity='.55' stroke='none'/><path d='M24 3L38 6L27 8.4z' fill='url(#g)'/><path d='M3 24L6 38L8.4 27z' fill='url(#g)'/><path d='M42 3L51 5L44 6.4z' fill='${m[1]}'/><path d='M3 42L5 51L6.4 44z' fill='${m[1]}'/></g>
    <path d='M16 16L23 23M19.5 16.5L19.8 19.8L16.5 19.5' stroke='${g}' stroke-width='1' fill='none'/>`,
  shield: (m, g) => `<path d='M3.5 61V20M20 3.5H61' stroke='url(#g)' stroke-width='2.4' fill='none'/><path d='M7.5 50V24M24 7.5H50' stroke='${m[1]}' stroke-opacity='.5' stroke-width='.8' fill='none'/>
    <path d='M2 2H25L21 9.5L12.5 12.5L9.5 21L2 25z' fill='url(#g)' stroke='${m[3]}' stroke-width='.9'/><path d='M4.6 4.6H18.5L15.6 8.2L9.6 9.6L8.2 15.6L4.6 18.5z' fill='none' stroke='${m[0]}' stroke-opacity='.75' stroke-width='.7'/><circle cx='7.6' cy='7.6' r='2.3' fill='${g}' stroke='${m[3]}' stroke-width='.7'/>
    <g fill='url(#g)' stroke='${m[3]}' stroke-width='.6'><circle cx='32' cy='3.8' r='2'/><circle cx='3.8' cy='32' r='2'/></g>`,
  leaf: (m, g) => `<path d='M3 61V28C3 12 12 3 28 3H61' fill='none' stroke='url(#g)' stroke-width='1.5'/><path d='M7 30C8 17 17 8 30 7' fill='none' stroke='${m[1]}' stroke-opacity='.5' stroke-width='.8'/>
    <path d='M18.5 5.5A9 9 0 1 0 18.5 19.5A7.6 7.6 0 0 1 18.5 5.5z' fill='url(#g)' stroke='${m[3]}' stroke-width='.5'/><circle cx='21' cy='12.5' r='1.3' fill='${g}'/>
    <g fill='url(#g)' stroke='${m[3]}' stroke-width='.4'><path d='M27 3C32 -.5 38 1 42 4C37 8 31 8 27 3z'/><path d='M3 27C-.5 32 1 38 4 42C8 37 8 31 3 27z'/><path d='M45 3C48 1 52 2 54 4C51 6 48 6 45 3z'/><path d='M3 45C1 48 2 52 4 54C6 51 6 48 3 45z'/></g>`,
  flame: (m, g) => `<path d='M3 61V20L20 3H61' fill='none' stroke='url(#g)' stroke-width='2'/><path d='M8 50V23L23 8H50' fill='none' stroke='${m[1]}' stroke-opacity='.45' stroke-width='.8'/>
    <path d='M2 2H18L10.5 10.5L2 18z' fill='${m[2]}' stroke='${m[3]}' stroke-width='.8'/><path d='M5 22C4 15 9 13 8.4 7.6C13 10 12 14 14.6 13.4C16.6 13 16.4 10.6 15.6 8.6C21 12 21 19 15.6 21.8C17 18.6 14.6 17.6 13 19.6C11.4 17.6 8.6 18.6 9.4 23C7 23.4 5.6 23 5 22z' fill='url(#g)' stroke='${m[3]}' stroke-width='.5'/>
    <circle cx='12' cy='18' r='1.4' fill='${g}'/><g fill='url(#g)'><path d='M28 1.6H36L33.4 5.4H30.6z'/><path d='M1.6 28V36L5.4 33.4V30.6z'/></g>`,
  star: (m, g) => `<path d='M3 61V26C3 12 12 3 26 3H61' fill='none' stroke='url(#g)' stroke-width='1.3'/><path d='M7 52V28C7 15 15 7 28 7H52' fill='none' stroke='${m[1]}' stroke-opacity='.45' stroke-width='.7' stroke-dasharray='1.5 3'/>
    <path d='M12 1.5L14 10L22.5 12L14 14L12 22.5L10 14L1.5 12L10 10z' fill='url(#g)' stroke='${m[3]}' stroke-width='.5'/><circle cx='12' cy='12' r='1.7' fill='${g}'/>
    <g fill='url(#g)'><path d='M36 .8L36.9 3.1L39.2 4L36.9 4.9L36 7.2L35.1 4.9L32.8 4L35.1 3.1z'/><path d='M4 32.8L4.9 35.1L7.2 36L4.9 36.9L4 39.2L3.1 36.9L.8 36L3.1 35.1z'/><circle cx='50' cy='3' r='1.5'/><circle cx='3' cy='50' r='1.5'/></g>`,
};
CORNER.crown = (m, g) => `<path d='M3 61V22Q3 3 22 3H61' fill='none' stroke='url(#g)' stroke-width='2'/><path d='M7.5 54V25Q7.5 7.5 25 7.5H54' fill='none' stroke='${m[1]}' stroke-opacity='.5' stroke-width='.8'/>
    <g transform='rotate(-45 13 13)'><path d='M4 19V9L8.6 13L13 4L17.4 13L22 9V19z' fill='url(#g)' stroke='${m[3]}' stroke-width='.7' stroke-linejoin='round'/><path d='M4 21H22' stroke='url(#g)' stroke-width='2.4'/><g fill='${g}' stroke='${m[3]}' stroke-width='.4'><circle cx='13' cy='15.4' r='1.7'/><circle cx='7.6' cy='16.6' r='1'/><circle cx='18.4' cy='16.6' r='1'/></g></g>
    <g fill='url(#g)' stroke='${m[3]}' stroke-width='.4'><path d='M36 .8L39 4L36 7.2L33 4z'/><path d='M4 33L7.2 36L4 39L.8 36z'/></g>`;
CORNER.spike = (m, g) => `<path d='M4 61V18L18 4H61' fill='none' stroke='url(#g)' stroke-width='3'/><path d='M9.5 52V21L21 9.5H52' fill='none' stroke='${m[1]}' stroke-opacity='.4' stroke-width='.8' stroke-dasharray='5 2.4'/>
    <g fill='url(#g)' stroke='${m[3]}' stroke-width='.7' stroke-linejoin='round'><path d='M1 1L24 6Q15 9 13 13Q9 15 6 24z'/><path d='M28 6.4L33 -.4L37 6z'/><path d='M42 6L46 .8L49.6 5.6z'/><path d='M6.4 28L-.4 33L6 37z'/><path d='M6 42L.8 46L5.6 49.6z'/></g><path d='M10 21C12 14 14 12 21 10C16 15 15 16 10 21z' fill='${m[0]}' stroke='${m[3]}' stroke-width='.4'/><circle cx='9.4' cy='9.4' r='2.2' fill='${g}' stroke='${m[3]}' stroke-width='.6'/>`;
const SPRIG = {
  shard: m => `<path d='M2 8H40M56 8H94' stroke='url(#g)' stroke-width='1'/><path d='M48 1L53 8L48 15L43 8z' fill='url(#g)' stroke='${m[3]}' stroke-width='.5'/><path d='M36 4L39.5 8L36 12L32.5 8zM60 4L63.5 8L60 12L56.5 8z' fill='${m[1]}'/>`,
  shield: m => `<path d='M2 8H36M60 8H94' stroke='url(#g)' stroke-width='2'/><path d='M40 2H56V8C56 12 52 14.6 48 15.4C44 14.6 40 12 40 8z' fill='url(#g)' stroke='${m[3]}' stroke-width='.8'/><path d='M48 4V13M43.4 7H52.6' stroke='${m[3]}' stroke-width='1'/>`,
  leaf: m => `<path d='M2 9C18 4 30 12 42 8M54 8C66 12 78 4 94 9' stroke='url(#g)' stroke-width='1.1' fill='none'/><path d='M52 2.6A6 6 0 1 0 52 13.4A5 5 0 0 1 52 2.6z' fill='url(#g)'/><path d='M22 7C25 3 30 3 33 5C30 9 26 9 22 7zM74 7C71 3 66 3 63 5C66 9 70 9 74 7z' fill='${m[1]}'/>`,
  flame: m => `<path d='M2 9H38M58 9H94' stroke='url(#g)' stroke-width='1.6'/><path d='M44 15C41 10 46 8 45.4 1C50 4 49 7 51 6.6C52.4 6 52.2 4.8 52 4C56 8 55 13 51.6 15C52.6 12 50 11.6 49 13C47.6 11.6 46 12.4 46.6 15z' fill='url(#g)' stroke='${m[3]}' stroke-width='.4'/>`,
  star: m => `<path d='M2 8H38M58 8H94' stroke='url(#g)' stroke-width='.9' stroke-dasharray='6 2 1 2'/><path d='M48 0L49.6 6.4L56 8L49.6 9.6L48 16L46.4 9.6L40 8L46.4 6.4z' fill='url(#g)'/><circle cx='34' cy='8' r='1.6' fill='${m[1]}'/><circle cx='62' cy='8' r='1.6' fill='${m[1]}'/>`,
};
SPRIG.crown = m => `<path d='M2 8H36M60 8H94' stroke='url(#g)' stroke-width='1.4'/><path d='M40 13V4.6L44 8L48 1.4L52 8L56 4.6V13z' fill='url(#g)' stroke='${m[3]}' stroke-width='.6' stroke-linejoin='round'/><circle cx='32' cy='8' r='1.5' fill='${m[1]}'/><circle cx='64' cy='8' r='1.5' fill='${m[1]}'/>`;
SPRIG.spike = m => `<path d='M2 8H38M58 8H94' stroke='url(#g)' stroke-width='2.2'/><path d='M48 0L51 6L58 8L51 10L48 16L45 10L38 8L45 6z' fill='url(#g)' stroke='${m[3]}' stroke-width='.6'/><path d='M22 7L25 1.6L28 7zM68 7L71 1.6L74 7z' fill='${m[1]}'/>`;
const turn = { tl: 0, tr: 90, br: 180, bl: 270 };
const cornerSvg = (L, at) => `<svg xmlns='http://www.w3.org/2000/svg' width='64' height='64' viewBox='0 0 64 64'><defs>${grad('g', L.metal)}</defs><g transform='rotate(${turn[at]} 32 32)'>${CORNER[L.corner](L.metal, L.glow)}</g></svg>`.replace(/\n\s*/g, '');
const sprigSvg = L => `<svg xmlns='http://www.w3.org/2000/svg' width='96' height='16' viewBox='0 0 96 16'><defs>${grad('g', L.metal)}</defs><g fill='none'>${SPRIG[L.corner](L.metal)}</g></svg>`;

/** The frame round the big picture on Home: 720 x 720, its corners are 56 x 56 of it. */
function frameSvg(L) {
  const m = L.metal, r = 20, bar = (x, y, w, h, id) => `<rect x='${x}' y='${y}' width='${w}' height='${h}' fill='url(#${id})'/>`;
  const plate = { shard: 'M0 0H56L44 14L24 18L18 24L14 44L0 56z', shield: 'M0 0H54V9L46 20H24L20 24V46L9 54H0z', leaf: 'M0 0H56C52 12 40 16 28 17C20 18 18 20 17 28C16 40 12 52 0 56z', flame: 'M0 0H56L46 8L48 17H28L17 28V48L8 46L0 56z', star: 'M0 0H50L56 8L50 16H30L20 20L16 30V50L8 56L0 50z', crown: 'M0 0H50Q56 6 50 12L42 18H26Q18 18 18 26V42L12 50Q6 56 0 50z', spike: 'M0 0H56L44 7L52 15L34 14L24 24L14 34L15 52L7 44L0 56z' }[L.corner];
  const inner = { shard: 'M5 5H40L20 12L12 20L5 40z', shield: 'M5 5H46V8L41 15H22L15 22V41L8 46H5z', leaf: 'M5 5H44C36 11 28 12 22 13C15 14 14 15 13 22C12 28 11 36 5 44z', flame: 'M5 5H42L36 9L38 12H24L12 24V38L9 36L5 42z', star: 'M5 5H46L49 8L46 11H28L16 16L11 28V46L8 49L5 46z', crown: 'M5 5H47L39 13H24Q13 13 13 24V39L5 47z', spike: 'M5 5H42L36 8L40 11L31 10L20 20L10 31L11 40L8 36L5 42z' }[L.corner];
  const corner = a => `<g transform='rotate(${a} 360 360)'><path d='${plate}' fill='url(#g)' stroke='${m[3]}' stroke-width='2'/><path d='${inner}' fill='none' stroke='${m[0]}' stroke-opacity='.7' stroke-width='1.6'/><circle cx='13' cy='13' r='5.4' fill='${m[3]}'/><circle cx='13' cy='13' r='4' fill='${L.glow}'/><circle cx='11.8' cy='11.8' r='1.3' fill='#fff'/></g>`;
  return `<svg xmlns='http://www.w3.org/2000/svg' width='720' height='720' viewBox='0 0 720 720'><defs>${grad('g', m)}<linearGradient id='h' x1='0' y1='0' x2='0' y2='1'><stop offset='0' stop-color='${m[3]}'/><stop offset='.2' stop-color='${m[1]}'/><stop offset='.45' stop-color='${m[2]}'/><stop offset='.8' stop-color='${m[3]}'/><stop offset='1' stop-color='#000'/></linearGradient>
    <linearGradient id='v' x1='0' y1='0' x2='1' y2='0'><stop offset='0' stop-color='${m[3]}'/><stop offset='.2' stop-color='${m[1]}'/><stop offset='.45' stop-color='${m[2]}'/><stop offset='.8' stop-color='${m[3]}'/><stop offset='1' stop-color='#000'/></linearGradient></defs>
    ${bar(0, 0, 720, r, 'h')}${bar(0, 720 - r, 720, r, 'h')}${bar(0, 0, r, 720, 'v')}${bar(720 - r, 0, r, 720, 'v')}${[0, 90, 180, 270].map(corner).join('')}</svg>`;
}

/** The picture on Home, 636 x 540; the app's emblem stands on the dark seal at 432, 270. */
function scene(name, L) {
  const more = ({ r, W, H, ridge, hills, tower, pine, dots, sky }) => ({
    keep: () => [sky('#123a86', '#3f7fcc', '#a6d2f2', '#ffeec6'), `<circle cx='300' cy='250' r='150' fill='#fff6d8' fill-opacity='.6' filter='url(#soft)'/>`
      + [[60, 60, 1.2], [260, 44, 1], [540, 70, 1.3], [420, 120, .7]].map(([x, y, k]) => `<g transform='translate(${x} ${y}) scale(${k})' fill='#fff' fill-opacity='.8' filter='url(#blur)'><ellipse rx='50' ry='9'/><ellipse cx='-16' cy='-9' rx='24' ry='11'/><ellipse cx='16' cy='-11' rx='20' ry='12'/></g>`).join('')
      + ridge(320, 150, 7, '#6d93c4', '#ffffff', .75) + ridge(372, 90, 10, '#4b75ac', '#dcebfa', .35) + hills(400, 10, 4, '#3f6f58')
      + [[128, 150, 40, 250, 'roof'], [84, 206, 30, 200, 'roof'], [172, 200, 32, 200, 'roof'], [46, 262, 28, 140, 'roof'], [212, 258, 30, 140, 'roof'], [24, 316, 30, 90, 'keep'], [238, 312, 32, 90, 'keep'], [130, 296, 170, 110, 'keep']].map(t => tower(t[0], t[1], t[2], t[3], '#f1ecdf', '#b9bdc9', '#ffd66a', t[4])).join('')
      + [[128, 100], [84, 168], [172, 160], [46, 227], [212, 220]].map(([x, y]) => `<path d='M${x} ${y + 2}v-26' stroke='#8a6a1c' stroke-width='1.8'/><path d='M${x} ${y - 24}q9 -5 14 0t14 0v13q-8 5 -14 0t-14 0z' fill='#1c4fc0' stroke='#f2c94c' stroke-width='1.4'/>`).join('')
      + [[96, 330], [164, 330]].map(([x, y]) => `<path d='M${x - 9} ${y}h18v44l-9 8-9-8z' fill='#1c4fc0' stroke='#f2c94c' stroke-width='1.6'/><path d='M${x} ${y + 9}l3 7 7 .6-5.4 4.8 1.8 7.2-6.4-4-6.4 4 1.8-7.2-5.4-4.8 7-.6z' fill='#f2c94c'/>`).join('')
      + `<path d='M116 406V368A14 17 0 0 1 144 368V406z' fill='#4a341a'/><path d='M121 406V370A9 12 0 0 1 139 370V406z' fill='#8a6434'/>`
      + `<path d='M0 414Q160 398 320 416T${W} 408V486H0z' fill='#2d63ad'/><path d='M0 424Q160 410 320 426T${W} 418' stroke='#a9d3f5' stroke-opacity='.6' stroke-width='2' fill='none'/><path d='M20 446h70M150 458h90M300 440h60M420 462h80M560 446h50' stroke='#cfe8fb' stroke-opacity='.45' stroke-width='2'/>`
      + `<path d='M112 406H148L170 486H90z' fill='#d8d2c2'/><path d='M112 406L90 486M148 406L170 486' stroke='#8f8b80' stroke-width='3'/>`
      + hills(478, 10, 5, '#3c7046') + `<path d='M90 480H170L200 ${H}H50z' fill='#d3c39a'/>`
      + Array.from({ length: 18 }, () => { const y = r(488, 532); return [y, pine(r(0, 1) < .3 ? r(0, 46) : r(220, W), y, r(34, 60), ['#24503a', '#1b3f30', '#2f6146'][r(0, 3) | 0])]; }).sort((a, b) => a[0] - b[0]).map(x => x[1]).join('')],
    warcamp: () => { const post = (x, y, h, w = 9, f = '#2b1510') => `<path d='M${f1(x - w / 2)} ${f1(y)}V${f1(y - h)}L${f1(x)} ${f1(y - h - w * 1.7)}L${f1(x + w / 2)} ${f1(y - h)}V${f1(y)}z' fill='${f}'/><path d='M${f1(x - w / 2)} ${f1(y)}V${f1(y - h)}L${f1(x)} ${f1(y - h - w * 1.7)}V${f1(y)}z' fill='#000' fill-opacity='.3'/>`;
      const tent = (x, y, w, h) => `<path d='M${x - w} ${y}Q${x - w * .3} ${y - h * .55} ${x - 5} ${y - h}H${x + 5}Q${x + w * .3} ${y - h * .55} ${x + w} ${y}z' fill='#6e2a1b'/><path d='M${x - w} ${y}Q${x - w * .3} ${y - h * .55} ${x - 5} ${y - h}L${x - w * .36} ${y}z' fill='#3b130c'/><path d='M${x - w * .18} ${y}L${x} ${y - h * .58}L${x + w * .22} ${y}z' fill='#ffb04a' filter='url(#glow)'/><path d='M${x - 12} ${y - h - 20}L${x + 6} ${y - h + 6}M${x + 12} ${y - h - 20}L${x - 6} ${y - h + 6}' stroke='#1c0d09' stroke-width='5' stroke-linecap='round'/>`;
      const banner = (x, y, h) => `<path d='M${x} ${y}V${y - h}' stroke='#1a0b08' stroke-width='5'/><path d='M${x - 24} ${y - h + 10}H${x + 24}' stroke='#1a0b08' stroke-width='5' stroke-linecap='round'/><path d='M${x - 19} ${y - h + 12}h38v52l-8 -7-6 15-6 -9-6 11-6 -13-6 5z' fill='#a81a10'/><path d='M${x} ${y - h + 20}l5 11 12 -4-7 11 8 9-12 -1-6 11-6 -11-12 1 8 -9-7 -11 12 4z' fill='#1a0705'/><path d='M${x - 4} ${y - h - 2}L${x} ${y - h - 20}L${x + 4} ${y - h - 2}z' fill='#d8c4a8'/>`;
      const fire = (x, y, k) => `<ellipse cx='${x}' cy='${y - 12 * k}' rx='${44 * k}' ry='${30 * k}' fill='#ff6a22' fill-opacity='.5' filter='url(#soft)'/><g transform='translate(${x} ${y}) scale(${k})'><path d='M-12 0C-18 -16 -6 -22 -7 -38C4 -30 4 -22 8 -26C10 -30 9 -34 8 -38C20 -24 18 -8 12 0z' fill='#ff7a22' filter='url(#glow)'/><path d='M-6 0C-9 -9 -1 -13 -1 -22C6 -15 9 -8 6 0z' fill='#ffe08a'/><path d='M-20 2L18 -5M-18 -5L20 2' stroke='#1a0b08' stroke-width='5' stroke-linecap='round'/></g>`;
      return [sky('#1d0508', '#5a0f0e', '#b5321a', '#ffae55'), `<circle cx='190' cy='230' r='130' fill='#ff8a3a' fill-opacity='.6' filter='url(#soft)'/><circle cx='190' cy='236' r='46' fill='#ffdf9a' filter='url(#glow)'/>`
      + [[80, 90, 1.5], [330, 60, 1.7], [560, 100, 1.4], [230, 150, .9]].map(([x, y, k]) => `<g transform='translate(${x} ${y}) scale(${k})' fill='#2a0a0a' fill-opacity='.6' filter='url(#blur)'><ellipse rx='64' ry='8'/><ellipse cx='-20' cy='-6' rx='30' ry='8'/></g>`).join('')
      + [[-10, 300, 130], [150, 330, 70], [470, 290, 150], [610, 320, 90]].map(([x, y, w]) => `<path d='M${x} 430L${x + w * .12} ${y + 8}L${x + w * .3} ${y}H${x + w * .82}L${x + w * .94} ${y + 12}L${x + w * 1.1} 430z' fill='#6b1f16'/><path d='M${x} 430L${x + w * .12} ${y + 8}L${x + w * .3} ${y}L${x + w * .36} 430z' fill='#3d100c'/><path d='M${x + w * .06} ${y + 46}H${x + w}' stroke='#8d3220' stroke-width='4' stroke-opacity='.6'/>`).join('')
      + hills(398, 8, 5, '#43140e')
      + `<g><path d='M34 420L46 268M106 420L94 268M40 350H100M36 400L98 330M104 400L42 330' stroke='#1e0d09' stroke-width='7' fill='none'/><path d='M30 272H110V240H30z' fill='#2f1610'/>${[34, 48, 62, 78, 92, 106].map(x => post(x, 272, 40, 9)).join('')}<path d='M22 214L70 168L118 214z' fill='#5a1c13'/><path d='M22 214L70 168V214z' fill='#33100b'/><path d='M70 170V146' stroke='#1a0b08' stroke-width='4'/><path d='M70 146h28l-8 8 8 8h-28z' fill='#a81a10'/><rect x='60' y='222' width='20' height='14' fill='#ffb04a' filter='url(#glow)'/></g>`
      + Array.from({ length: 34 }, (_, i) => post(6 + i * 19, 440, r(38, 62), 15, ['#31180f', '#26110b', '#3a1d13'][i % 3])).join('') + `<path d='M0 414H${W}' stroke='#170906' stroke-width='6'/>`
      + hills(438, 7, 5, '#331009') + tent(206, 478, 62, 88) + tent(590, 470, 56, 74) + banner(142, 484, 150) + banner(280, 478, 116) + fire(66, 500, 1.35)
      + hills(498, 7, 5, '#1e0a06') + [[16, 30], [120, 24], [240, 34], [330, 28], [610, 36]].map(([x, h]) => `<g transform='rotate(${f1(r(-24, 24))} ${x} 530)'>${post(x, 540, h, 11, '#170906')}</g>`).join('') + dots(56, 0, W, 120, 510, .8, 2.3, '#ffa35a', true)]; },
  });
  const R = rnd({ frost: 11, realm: 5, grove: 23, forge: 31, arcane: 47, keep: 7, warcamp: 19 }[name]), W = 636, H = 540, r = (a, b) => a + (b - a) * R();
  /** Mountains: a jagged line, filled down to the bottom, with a light side. */
  const ridge = (y, amp, n, fill, light, op = .5) => { let p = []; for (let i = 0; i <= n; i++) p.push([i * W / n, y - (i % 2 ? r(.45, 1) : r(0, .35)) * amp]); const d = p.map(q => q.map(f1).join(' ')).join('L');
    return `<path d='M0 ${H}L${d}L${W} ${H}z' fill='${fill}'/>` + (light ? p.map((q, i) => i % 2 && i < n ? `<path d='M${f1(q[0])} ${f1(q[1])}L${f1(q[0] + W / n * .5)} ${f1(q[1] + amp * .42)}L${f1(q[0] + W / n * .16)} ${f1(q[1] + amp * .3)}L${f1(q[0] + W / n * .1)} ${f1(q[1] + amp * .52)}L${f1(q[0] - W / n * .06)} ${f1(q[1] + amp * .28)}z' fill='${light}' fill-opacity='${op}'/>` : '').join('') : ''); };
  const hills = (y, amp, n, fill) => { let d = `M0 ${H}V${y}`, x = 0; for (let i = 0; i < n; i++) { const nx = (i + 1) * W / n, ny = y + r(-amp, amp); d += `Q${f1((x + nx) / 2)} ${f1(ny - r(0, amp * 1.6))} ${f1(nx)} ${f1(ny)}`; x = nx; } return `<path d='${d}V${H}z' fill='${fill}'/>`; };
  /** A tower with a pointed or a battlemented top and lit windows. */
  const tower = (x, y, w, h, fill, side, win, top = 'spire') => `<g>${top === 'spire' ? `<path d='M${x - w * .62} ${y}L${x} ${y - w * 2.6}L${x + w * .62} ${y}z' fill='${side}'/><path d='M${x} ${y - w * 2.6}L${x + w * .62} ${y}H${x + w * .1}z' fill='${fill}'/>` : top === 'roof' ? `<path d='M${x - w * .7} ${y}L${x} ${y - w * 1.25}L${x + w * .7} ${y}z' fill='${L.roof}'/><path d='M${x} ${y - w * 1.25}L${x + w * .7} ${y}H${x + w * .12}z' fill='#000' fill-opacity='.22'/>` : [-.5, -.16, .18].map(k => `<rect x='${f1(x + k * w)}' y='${y - w * .28}' width='${f1(w * .32 * .75)}' height='${f1(w * .3)}' fill='${side}'/>`).join('')}
    <rect x='${x - w / 2}' y='${y}' width='${w}' height='${h}' fill='${fill}'/><rect x='${x - w / 2}' y='${y}' width='${w * .32}' height='${h}' fill='${side}'/>${win ? Array.from({ length: Math.min(5, h / 34 | 0) }, (_, i) => `<rect x='${f1(x - w * .02 + (i % 2) * w * .16)}' y='${f1(y + 12 + i * 32)}' width='${f1(Math.max(2, w * .14))}' height='${f1(w * .3)}' rx='${f1(w * .06)}' fill='${win}' filter='url(#glow)'/>`).join('') : ''}</g>`;
  const pine = (x, y, h, fill) => `<path d='M${f1(x)} ${f1(y - h)}L${f1(x + h * .2)} ${f1(y - h * .55)}H${f1(x + h * .1)}L${f1(x + h * .28)} ${f1(y - h * .22)}H${f1(x + h * .14)}L${f1(x + h * .34)} ${f1(y)}H${f1(x - h * .34)}L${f1(x - h * .14)} ${f1(y - h * .22)}H${f1(x - h * .28)}L${f1(x - h * .1)} ${f1(y - h * .55)}H${f1(x - h * .2)}z' fill='${fill}'/>`;
  const dots = (n, x0, x1, y0, y1, a, b, fill, glow) => Array.from({ length: n }, () => `<circle cx='${f1(r(x0, x1))}' cy='${f1(r(y0, y1))}' r='${f1(r(a, b))}' fill='${fill}' fill-opacity='${f1(r(.4, 1))}'${glow ? " filter='url(#glow)'" : ''}/>`).join('');
  const sky = (...s) => `<linearGradient id='sky' x1='0' y1='0' x2='0' y2='1'>${s.map((c, i) => `<stop offset='${f1(i / (s.length - 1))}' stop-color='${c}'/>`).join('')}</linearGradient>`;
  const S = {
    frost: () => [sky('#040b18', '#0d2a46', '#2a617f', '#8cc3d8'), dots(70, 0, W, 0, 230, .4, 1.3, '#dff4ff')
      + `<g filter='url(#soft)' opacity='.75'><path d='M-20 150C90 60 170 190 300 90S520 40 660 120V60C520 0 400 60 300 50S90 10 -20 90z' fill='#3df0c0' fill-opacity='.5'/><path d='M-20 190C120 130 200 220 330 140S560 100 660 170V130C540 70 420 120 320 105S100 90 -20 150z' fill='#5fb4ff' fill-opacity='.45'/></g>`
      + ridge(330, 150, 9, '#1b3f5b', '#a7d8ec', .5) + ridge(400, 130, 7, '#112c42', '#8cc4de', .4)
      + [[118, 190, 34, 260, 'spire'], [82, 250, 22, 200, 'spire'], [156, 240, 24, 210, 'spire'], [60, 312, 26, 150, 'keep'], [182, 304, 28, 160, 'keep'], [118, 300, 92, 170, 'keep']].map(t => tower(t[0], t[1], t[2], t[3], '#1d3147', '#0a1521', '#8be6ff', t[4])).join('')
      + `<path d='M104 470V430A14 16 0 0 1 132 430V470z' fill='#8be6ff' filter='url(#glow)'/><path d='M104 470V430A14 16 0 0 1 132 430V470zM110 470V434A8 10 0 0 1 126 434V470' fill='#061018' fill-opacity='.65'/>`
      + hills(462, 9, 5, '#6f9fb9') + hills(490, 8, 4, '#a9cfe0') + hills(516, 6, 3, '#dcf0f8') + [20, 215, 240, 262, 590, 612, 300].map(x => pine(x, r(476, 505), r(34, 58), '#0c2231')).join('') + dots(80, 0, W, 60, H, .7, 2.2, '#ffffff')],
    realm: () => [sky('#2b5a9a', '#7fb0d8', '#f3d9a0', '#f7b768'), `<circle cx='250' cy='220' r='120' fill='#fff2c4' fill-opacity='.55' filter='url(#soft)'/><circle cx='250' cy='226' r='26' fill='#fff8e0' filter='url(#glow)'/>`
      + [[70, 70, 1], [330, 50, 1.2], [560, 90, .9], [180, 120, .6]].map(([x, y, k]) => `<g transform='translate(${x} ${y}) scale(${k})' fill='#fff' fill-opacity='.7' filter='url(#blur)'><ellipse rx='46' ry='9'/><ellipse cx='-14' cy='-8' rx='22' ry='10'/><ellipse cx='14' cy='-10' rx='18' ry='11'/></g>`).join('')
      + ridge(310, 120, 8, '#6f86a8', '#ffffff', .55) + ridge(352, 80, 11, '#53708a', '#e9f0f5', .25) + hills(352, 16, 5, '#5c7f42')
      + [[104, 214, 44, 180, 'roof'], [58, 262, 30, 130, 'roof'], [152, 256, 32, 140, 'roof'], [36, 316, 34, 80, 'keep'], [182, 312, 36, 84, 'keep'], [105, 318, 130, 80, 'keep']].map(t => tower(t[0], t[1], t[2], t[3], '#cbbd9f', '#97876a', '#ffd977', t[4])).join('')
      + [[104, 158], [58, 224], [152, 216]].map(([x, y]) => `<path d='M${x} ${y}v-24' stroke='#4a3512' stroke-width='1.6'/><path d='M${x} ${y - 24}h22l-6 6 6 6h-22z' fill='#1f4fae'/>`).join('')
      + `<path d='M92 398V364A13 15 0 0 1 118 364V398z' fill='#3b2410'/><path d='M97 398V366A8 10 0 0 1 113 366V398z' fill='#6d4520'/>` + hills(392, 12, 4, '#4c7236') + `<path d='M106 396C130 420 60 440 120 466S230 500 190 545H270C280 500 170 470 170 455S150 410 114 396z' fill='#d9bf85'/>` + hills(452, 12, 4, '#3d6130').replace('/>', " opacity='.0'/>")
      + Array.from({ length: 26 }, () => { const y = r(420, 530); return [y, pine(R() < .5 ? r(0, 80) : r(280, W), y, r(26, 30 + (y - 400) * .3), ['#2a4a26', '#1f3b20', '#365a2c'][R() * 3 | 0])]; }).sort((a, b) => a[0] - b[0]).map(x => x[1]).join('')
      + `<path d='M0 ${H}V512Q160 494 318 516T${W} 506V${H}z' fill='#24401f'/>`],
    grove: () => [sky('#120a2e', '#2a1a58', '#3f4a86', '#4e9a94'), dots(80, 0, W, 0, 300, .4, 1.4, '#fff') + `<circle cx='170' cy='130' r='90' fill='#c9fff0' fill-opacity='.35' filter='url(#soft)'/><circle cx='170' cy='130' r='46' fill='#eafff8'/><circle cx='154' cy='118' r='9' fill='#c8e6e0' fill-opacity='.7'/><circle cx='184' cy='146' r='12' fill='#c8e6e0' fill-opacity='.6'/>`
      + hills(360, 26, 5, '#2b2a5c') + Array.from({ length: 22 }, () => { const x = r(0, W), y = r(330, 400); return `<ellipse cx='${f1(x)}' cy='${f1(y)}' rx='${f1(r(22, 46))}' ry='${f1(r(18, 34))}' fill='${['#1d2150', '#232a5e', '#1a3350'][R() * 3 | 0]}'/>`; }).join('')
      + hills(430, 14, 4, '#15283f')
      + [[40, 34], [232, 24], [598, 36]].map(([x, w]) => `<path d='M${x - w} ${H}C${x - w * .5} 420 ${x - w * .5} 260 ${x - w * .35} 0H${x + w * .4}C${x + w * .45} 260 ${x + w * .55} 420 ${x + w * 1.1} ${H}z' fill='#120d26'/><path d='M${x} 120C${x + 30} 90 ${x + 70} 96 ${x + 100} 60M${x} 200C${x - 30} 170 ${x - 60} 170 ${x - 90} 130' stroke='#120d26' stroke-width='${w * .3}' fill='none' stroke-linecap='round'/>`).join('')
      + Array.from({ length: 34 }, () => `<ellipse cx='${f1(r(-10, W))}' cy='${f1(r(-14, 46))}' rx='${f1(r(26, 60))}' ry='${f1(r(14, 34))}' fill='${['#1c1440', '#241a52', '#17334a'][R() * 3 | 0]}'/>`).join('')
      + [[96, 150], [262, 120], [140, 250]].map(([x, y]) => `<path d='M${x} ${y - 60}V${y}' stroke='#0c0918' stroke-width='1.4'/><path d='M${x - 7} ${y}h14l3 9-10 12-10-12z' fill='#9dffe0' filter='url(#glow)'/>`).join('')
      + hills(486, 10, 4, '#0f2a30') + `<path d='M60 ${H}C120 500 240 510 300 ${H}z' fill='#6fe8d4' fill-opacity='.55' filter='url(#blur)'/>` + hills(520, 8, 5, '#0a1b20') + dots(34, 20, 610, 260, 520, 1.2, 3, '#a8ffe2', true)],
    forge: () => [sky('#120607', '#43110c', '#a5300e', '#ff9a3a'), `<ellipse cx='150' cy='210' rx='170' ry='120' fill='#ff7a22' fill-opacity='.5' filter='url(#soft)'/>` + [[90, 80, 1.4], [220, 50, 1.7], [470, 80, 1.6], [150, 130, 1]].map(([x, y, k]) => `<g transform='translate(${x} ${y}) scale(${k})' fill='#1a0b0a' fill-opacity='.72' filter='url(#blur)'><ellipse rx='62' ry='14'/><ellipse cx='-20' cy='-11' rx='30' ry='14'/><ellipse cx='22' cy='-12' rx='26' ry='15'/></g>`).join('')
      + `<path d='M0 430L96 236L118 228L138 236L150 230L172 238L290 430z' fill='#2a1310'/><path d='M96 236L118 228L138 236L150 230L172 238L150 246L132 242L116 247z' fill='#ffcf5a' filter='url(#glow)'/><path d='M128 242C132 280 112 300 124 340S96 400 110 436H140C132 400 146 380 140 340S150 290 142 242z' fill='#ff8a24' filter='url(#glow)'/><path d='M150 240C170 280 190 300 186 340S220 400 214 430H204C206 400 178 380 174 344S156 290 146 242z' fill='#ff6a14' filter='url(#glow)'/>`
      + ridge(420, 90, 9, '#1c0d0b', '#ff7a2a', .28)
      + [[52, 330, 34, 130, 'keep'], [92, 372, 60, 90, 'keep'], [252, 350, 28, 120, 'spire'], [560, 300, 34, 170, 'spire'], [604, 350, 40, 120, 'keep']].map(t => tower(t[0], t[1], t[2], t[3], '#2c1a15', '#140a08', '#ffb040', t[4])).join('')
      + hills(456, 10, 5, '#170a08') + `<path d='M0 500C100 470 180 505 300 492S520 480 ${W} 498V526C520 512 420 520 300 522S100 505 0 530z' fill='#ff7a1c' filter='url(#glow)'/><path d='M0 508C100 482 180 512 300 502S520 492 ${W} 506V514C520 502 420 510 300 512S100 494 0 520z' fill='#ffd76a'/>` + hills(528, 6, 6, '#0d0504') + dots(60, 0, W, 90, 500, .8, 2.4, '#ffb45a', true)],
    arcane: () => [sky('#070418', '#1d0f4a', '#4a2182', '#b45fb4'), dots(150, 0, W, 0, 420, .3, 1.5, '#fff') + `<g filter='url(#soft)' opacity='.7'><ellipse cx='140' cy='180' rx='190' ry='54' transform='rotate(-24 140 180)' fill='#ff7ce0' fill-opacity='.5'/><ellipse cx='330' cy='90' rx='200' ry='44' transform='rotate(-24 330 90)' fill='#6f8bff' fill-opacity='.55'/></g>`
      + `<g transform='rotate(-18 130 128)'><ellipse cx='130' cy='128' rx='72' ry='15' fill='none' stroke='#ffd6fb' stroke-width='4' stroke-opacity='.6'/><circle cx='130' cy='128' r='36' fill='#c784e6'/><path d='M94 128A36 36 0 0 0 166 128A72 15 0 0 1 94 128z' fill='#8d4fc4'/><path d='M58 128A72 15 0 0 0 202 128' fill='none' stroke='#ffe6fd' stroke-width='4'/></g>`
      + [[128, 360, 1.25], [272, 440, .55], [40, 470, .5], [600, 420, .7], [568, 130, .42]].map(([x, y, k], n) => `<g transform='translate(${x} ${y}) scale(${k})'><path d='M-96 0C-60 -14 60 -14 96 0C80 26 60 34 48 62C36 92 14 96 0 132C-12 96 -34 88 -46 60C-58 34 -80 28 -96 0z' fill='#241448'/><path d='M-96 0C-60 -14 60 -14 96 0C60 12 -60 12 -96 0z' fill='#5a3fa0'/>${n < 1 ? tower(0, -120, 34, 120, '#3b2670', '#1a0f38', '#ffc6fb') + tower(-36, -64, 22, 64, '#33205f', '#170d30', '#ffc6fb') + tower(38, -78, 22, 78, '#33205f', '#170d30', '#ffc6fb') : tower(0, -52, 26, 52, '#33205f', '#170d30', '#ffc6fb')}</g>`).join('')
      + `<g fill='none' stroke='#ffd0f8' stroke-opacity='.55' filter='url(#glow)'><ellipse cx='128' cy='236' rx='70' ry='14' stroke-width='1.6'/><ellipse cx='128' cy='262' rx='92' ry='18' stroke-width='1.1'/></g><g fill='#8f6cd0' fill-opacity='.5' filter='url(#soft)'><ellipse cx='120' cy='520' rx='240' ry='42'/><ellipse cx='500' cy='530' rx='220' ry='46'/></g>` + dots(26, 0, W, 60, 500, 1, 2.4, '#ffe0fc', true)],
  };
  L.roof = '#1f4fae';
  Object.assign(S, more({ r, W, H, ridge, hills, tower, pine, dots, sky, R }));
  const [defs, art] = S[name](), jag = name === 'realm' || name === 'keep' ? 3.2 : name === 'warcamp' ? 7.5 : name === 'frost' ? 9 : 5, edge = [];   // the edge: torn, splintered or chipped
  const step = name === 'frost' ? 46 : 11, side = (x0, y0, x1, y1) => { const n = Math.round(Math.hypot(x1 - x0, y1 - y0) / step); for (let i = 0; i < n; i++) { const t = i / n, j = r(0, jag); edge.push([x0 + (x1 - x0) * t + (y0 === y1 ? 0 : x0 < 300 ? j : -j), y0 + (y1 - y0) * t + (x0 === x1 ? 0 : y0 < 300 ? j : -j)]); } };
  side(10, 10, W - 12, 10); side(W - 12, 10, W - 12, H - 14); side(W - 12, H - 14, 10, H - 14); side(10, H - 14, 10, 10);
  const E = 'M' + edge.map(p => p.map(f1).join(' ')).join('L') + 'z', m = L.metal;
  const rune = Array.from({ length: 24 }, (_, i) => `<path d='M0 -124v${i % 6 ? -5 : -10}' transform='rotate(${i * 15})' stroke='${m[1]}' stroke-width='${i % 6 ? 1.2 : 2.4}' stroke-opacity='.8'/>`).join('');
  return `<svg xmlns='http://www.w3.org/2000/svg' width='${W}' height='${H}' viewBox='0 0 ${W} ${H}'><defs>${defs}${grad('g', m)}<clipPath id='e'><path d='${E}'/></clipPath>
    <filter id='glow' x='-100%' y='-100%' width='300%' height='300%'><feGaussianBlur stdDeviation='3' result='b'/><feMerge><feMergeNode in='b'/><feMergeNode in='SourceGraphic'/></feMerge></filter><filter id='soft' x='-50%' y='-50%' width='200%' height='200%'><feGaussianBlur stdDeviation='22'/></filter><filter id='blur' x='-30%' y='-60%' width='160%' height='220%'><feGaussianBlur stdDeviation='4'/></filter><filter id='drop' x='-10%' y='-10%' width='120%' height='120%'><feDropShadow dx='0' dy='4' stdDeviation='4' flood-opacity='.7'/></filter>
    <radialGradient id='vig' cx='.5' cy='.45' r='.75'><stop offset='.55' stop-opacity='0'/><stop offset='1' stop-opacity='.55'/></radialGradient><radialGradient id='seal' cx='.42' cy='.35' r='.75'><stop offset='0' stop-color='${L.seal[0]}'/><stop offset='1' stop-color='${L.seal[1]}'/></radialGradient></defs>
    <g filter='url(#drop)'><path d='${E}' fill='${m[3]}'/><g clip-path='url(#e)'><rect width='${W}' height='${H}' fill='url(#sky)'/>${art}<rect width='${W}' height='${H}' fill='url(#vig)'/></g><path d='${E}' fill='none' stroke='url(#g)' stroke-width='3.4'/><path d='${E}' fill='none' stroke='${m[3]}' stroke-width='1' stroke-opacity='.7'/></g>
    <g transform='translate(432 270)'><circle r='137' fill='#000' fill-opacity='.35' filter='url(#blur)'/><circle r='134' fill='url(#seal)' stroke='${m[3]}' stroke-width='3'/><circle r='131' fill='none' stroke='url(#g)' stroke-width='5'/><circle r='117' fill='none' stroke='${m[1]}' stroke-opacity='.6' stroke-width='1.2'/>${rune}</g></svg>`;
}
/** What drifts through that look: one tile, moved by the style sheet. */
function fxSvg(name) {
  const [n, w, fill, a, b, lo, hi] = { frost: [46, 480, '#eefaff', .7, 2.6, .35, .95], realm: [22, 620, '#ffe6a6', .5, 1.3, .2, .6], grove: [20, 560, '#a4ffe0', .8, 2.1, .35, .95], forge: [30, 520, '#ffa04a', .6, 2, .35, .95], arcane: [60, 600, '#ffe9ff', .4, 1.5, .25, .95], keep: [24, 600, '#fff0b8', .5, 1.4, .25, .7], warcamp: [34, 540, '#ff8a4a', .6, 2.1, .35, .95] }[name], R = rnd(name.length * 97 + n), r = (x, y) => x + (y - x) * R();
  const glow = !['realm', 'frost', 'keep'].includes(name);
  return `<svg xmlns='http://www.w3.org/2000/svg' width='${w}' height='${w}' viewBox='0 0 ${w} ${w}'><g fill='${fill}'>${Array.from({ length: n }, () => { const x = f1(r(6, w - 6)), y = f1(r(6, w - 6)), s = r(a, b), o = f1(r(lo, hi)); return (glow && s > 1.2 ? `<circle cx='${x}' cy='${y}' r='${f1(s * 3.2)}' fill-opacity='.16'/>` : '') + `<circle cx='${x}' cy='${y}' r='${f1(s)}' fill-opacity='${o}'/>`; }).join('')}</g></svg>`;
}
const SEAL = { frost: ['#1d3a52', '#071320'], realm: ['#5a1a12', '#240705'], grove: ['#2c1f4c', '#0e0a1e'], forge: ['#3a1c14', '#120706'], arcane: ['#38206c', '#100826'], keep: ['#1c4296', '#081a44'], warcamp: ['#5c140c', '#1c0604'] };

if (photos) {
  const b = await chromium.launch({ headless: true, args: ['--no-sandbox'] }), p = await b.newPage(), put = (n, f, d) => fs.writeFileSync(path.join(out, n, f), typeof d === 'string' && d.startsWith('data:') ? Buffer.from(d.split(',')[1], 'base64') : d);
  for (const [n, L] of Object.entries(ART)) {
    if (only.length && !only.includes(n)) continue;
    fs.mkdirSync(path.join(out, n), { recursive: true }); L.seal = SEAL[n];
    for (const [k, [w, h, q]] of Object.entries(SIZE)) { const [f, stops, c, tw, th, ember] = L[k]; put(n, k + '.webp', await p.evaluate(`(${ground})(${JSON.stringify('data:image/jpeg;base64,' + fs.readFileSync(path.join(photos, f + '.jpg')).toString('base64'))}, ${JSON.stringify(stops)}, ${c}, ${tw}, ${th}, ${w}, ${h}, ${q}, ${JSON.stringify(ember || '')})`)); }
    for (const at of Object.keys(turn)) put(n, `vine-${at}.svg`, cornerSvg(L, at));
    put(n, 'sprig.svg', sprigSvg(L)); put(n, 'fx.svg', fxSvg(n));
    put(n, 'frame.webp', await p.evaluate(`(${raster})(${JSON.stringify(frameSvg(L))}, 720, 720, .8)`));
    put(n, 'map.webp', await p.evaluate(`(${raster})(${JSON.stringify(scene(n, L))}, 1060, 900, .82)`));
    console.log(n, fs.readdirSync(path.join(out, n)).map(f => `${f} ${fs.statSync(path.join(out, n, f)).size >> 10}K`).join(', '));
  }
  await b.close(); process.exit(0);
}
