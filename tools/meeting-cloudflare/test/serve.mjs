// The meeting point on this computer, as Cloudflare runs it (Miniflare: the same workerd program), for the tests.
//   node test/serve.mjs --port 7874
// Made from Proliferate's test/serve.mjs, Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { Miniflare, convertV4MiniflareOptions } from 'miniflare';

const src = join(dirname(dirname(fileURLToPath(import.meta.url))), 'src');

// for our own tests: which object answers (a new one after sleep), and a way to throw it out as Cloudflare does when it moves an object
const PROBE = `import front from './worker.js'; import { Hub as Real } from './hub.js';
export class Hub extends Real {
  born = crypto.randomUUID();
  fetch(q) {
    const p = new URL(q.url).pathname;
    if (p === '/test/state') return Response.json({ born: this.born, conns: this.conns.size, people: this.people.by.size, rooms: this.tables.rooms.size, today: this.tables.today.n });
    if (p === '/test/abort') this.ctx.abort('moved');
    return super.fetch(q);
  }
}
export default { fetch: (q, env) => new URL(q.url).pathname.startsWith('/test/') ? env.HUB.getByName('hub').fetch(q) : front.fetch(q, env) };`;

export function start({ port, header, probe, vars }) {
  return new Miniflare(convertV4MiniflareOptions({
    host: '127.0.0.1', port, telemetry: { enabled: false }, modulesRoot: src, compatibilityDate: '2026-12-01',
    modules: [...(probe ? [{ type: 'ESModule', path: join(src, 'probe.js'), contents: PROBE }] : []), ...['worker.js', 'hub.js', 'address.js', 'friends.js', 'tables.js', 'names.js'].map(f => ({ type: 'ESModule', path: join(src, f) }))],
    durableObjects: { HUB: { className: 'Hub', useSQLite: true } },
    bindings: { CLIENT_IP_HEADER: header || '', ...vars },
  }));
}

export async function ready(mf, port) {
  await mf.ready;
  for (let good = 0, i = 0; good < 5 && i < 60; i++) {
    const ok = await fetch('http://127.0.0.1:' + port + '/health', { signal: AbortSignal.timeout(1000) }).then(r => r.ok, () => false);
    good = ok ? good + 1 : 0;
    if (!ok) await new Promise(r => setTimeout(r, 250));
  }
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const at = process.argv.indexOf('--port'), port = Number(at > 0 ? process.argv[at + 1] : 7874);
  await ready(start({ port }), port);
  console.log("Nenuco's meeting point on 127.0.0.1:" + port);
}
