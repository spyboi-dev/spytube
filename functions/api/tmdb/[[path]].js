// TMDB proxy: keeps the API key server-side (env.TMDB_API_KEY) instead of in the JS bundle.
// GET /api/tmdb/<tmdb v3 path>?<params>  ->  https://api.tmdb.org/3/<path>?<params>&api_key=...
export async function onRequestGet({ request, params, env }) {
  const key = env.TMDB_API_KEY;
  if (!key) {
    return new Response(JSON.stringify({ error: 'tmdb proxy not configured' }), {
      status: 503, headers: { 'Content-Type': 'application/json' }
    });
  }
  const segs = Array.isArray(params.path) ? params.path : [params.path].filter(Boolean);
  const path = segs.join('/');
  // Only plain TMDB v3 resource paths
  if (!path || !/^[A-Za-z0-9_\-\/]+$/.test(path) || path.includes('..')) {
    return new Response(JSON.stringify({ error: 'bad path' }), { status: 400, headers: { 'Content-Type': 'application/json' } });
  }
  const incoming = new URL(request.url);
  const target = new URL(`https://api.tmdb.org/3/${path}`);
  incoming.searchParams.forEach((v, k) => { if (k !== 'api_key') target.searchParams.set(k, v); });
  target.searchParams.set('api_key', key);

  const cache = caches.default;
  const cacheKey = new Request(incoming.toString(), { method: 'GET' });
  let res = await cache.match(cacheKey);
  if (res) return res;

  const upstream = await fetch(target.toString(), { headers: { Accept: 'application/json' } });
  res = new Response(upstream.body, {
    status: upstream.status,
    headers: {
      'Content-Type': upstream.headers.get('Content-Type') || 'application/json',
      'Cache-Control': upstream.ok ? 'public, max-age=600' : 'no-store'
    }
  });
  if (upstream.ok) { try { await cache.put(cacheKey, res.clone()); } catch (e) {} }
  return res;
}
