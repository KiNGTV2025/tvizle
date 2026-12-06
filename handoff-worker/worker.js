// ÜmitTV — "Cihazlar arası devam" (handoff) Worker
// KV bağlaması: HO   |   Yol: PUT/GET /h/<6 haneli kod>
// Her kod için tek kayıt tutulur (en son izlenen), 12 saat sonra kendiliğinden silinir.
const CORS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET, PUT, OPTIONS',
  'Access-Control-Allow-Headers': 'Content-Type',
  'Access-Control-Max-Age': '86400',
};
const J = (o, s = 200) => new Response(JSON.stringify(o), {
  status: s,
  headers: { ...CORS, 'Content-Type': 'application/json', 'Cache-Control': 'no-store' },
});
const str = (x, n) => String(x == null ? '' : x).slice(0, n);
const num = (x) => (Number.isFinite(+x) ? Math.max(0, Math.floor(+x)) : 0);

export default {
  async fetch(req, env) {
    if (req.method === 'OPTIONS') return new Response(null, { status: 204, headers: CORS });
    const m = new URL(req.url).pathname.match(/^\/h\/(\d{6})$/);
    if (!m) return J({ error: 'not_found' }, 404);
    const key = 'h:' + m[1];

    if (req.method === 'GET') {
      const v = await env.HO.get(key, 'json');
      if (!v) return J({ error: 'empty' }, 404);
      return J({ ...v, age: Date.now() - v.at });
    }

    if (req.method === 'PUT') {
      const raw = await req.text();
      if (raw.length > 4096) return J({ error: 'too_big' }, 413);
      let b;
      try { b = JSON.parse(raw); } catch { return J({ error: 'bad_json' }, 400); }
      const u = str(b.u, 1500);
      if (!/^https?:\/\//i.test(u)) return J({ error: 'bad_url' }, 400);
      const rec = {
        dev: str(b.dev, 24), lbl: str(b.lbl, 16), k: str(b.k, 8), id: str(b.id, 80),
        n: str(b.n, 200), u, p: /^https?:\/\//i.test(b.p || '') ? str(b.p, 600) : '',
        t: num(b.t), d: num(b.d), s: num(b.s), push: b.push ? 1 : 0, from: str(b.from, 24),
        at: Date.now(),
      };
      if (!rec.dev) return J({ error: 'bad_dev' }, 400);
      await env.HO.put(key, JSON.stringify(rec), { expirationTtl: 43200 });
      return J({ ok: 1, at: rec.at });
    }
    return J({ error: 'method' }, 405);
  },
};
