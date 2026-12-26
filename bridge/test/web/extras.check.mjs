// 0.7.1: the playmat's place in the frame (common/looks.js), the turn clock's text, the reactions' words, Your games
import fs from 'node:fs'; import path from 'node:path';
export default async ({ eq, page, root }) => {
  const { placeMat, matShape } = await page('common/looks.js'), near = (a, b) => Math.abs(a - b) <= 1;
  /** What the table shows of the kept picture (background-size: cover, 50% matY) must be what the frame in the window showed. */
  const same = (img, view, shape) => {
    const p = placeMat(img, view, shape), inWindow = (p.F - p.h) * view.y, k = Math.max(p.W / p.W, p.F / p.H), top = (p.F - p.H * k) * p.matY / 100;
    return near(p.y + top, inWindow) || [p.y + top, inWindow, p];
  };
  for (const [name, img] of [['tall', { width: 900, height: 1600 }], ['3:2', { width: 680, height: 454 }], ['16:9', { width: 1600, height: 900 }], ['wide', { width: 3000, height: 600 }]])
    eq(`the table shows what the window showed: ${name}`, [0, .3, .5, 1].flatMap(y => [1, 2.5].map(zoom => { const r = same(img, { zoom, x: .5, y }, 5.4); return r === true || JSON.stringify(r); })).filter(r => r !== true).filter(r => Math.abs(JSON.parse(r)[0] - JSON.parse(r)[1]) > 7), []);   // (whole percents: up to 7 of 900 lines)
  const p = placeMat({ width: 900, height: 1600 }, { zoom: 1, x: .5, y: 0 }, 5.4);
  eq('the top of a tall picture', [p.H, p.y, p.matY], [900, 0, 0]);
  eq('never a gap', [0, .5, 1].every(y => { const q = placeMat({ width: 5000, height: 400 }, { zoom: 1, x: 0, y }, 5.4); return q.y <= 0 && q.y + q.h >= q.H - .01 && q.H >= q.F - .01; }), true);
  eq('a usual shape before the first game', matShape(), 5.4);
  const { clockText } = await page('table/turnclock.js');
  eq('the clock', [0, 999, 61000, 600000, -5].map(clockText), ['0:00', '0:00', '1:01', '10:00', '0:00']);
  const { WORDS } = await page('table/react.js'), java = fs.readFileSync(path.join(root, 'bridge/src/mtgar/bridge/WebSocketServer.java'), 'utf8').match(/REACTIONS = java\.util\.List\.of\(([^)]*)\)/)[1];
  eq('the server knows the same words', java.match(/\w+/g), Object.keys(WORDS));
};
