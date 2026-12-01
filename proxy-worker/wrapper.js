
// ---- Standalone Worker entry (generated build appends this to stream-proxy.js) ----
export default {
  async fetch(request, env, ctx) {
    const u = new URL(request.url);
    if (u.pathname === '/health') {
      return new Response('ok', { headers: { 'Access-Control-Allow-Origin': '*', 'Cache-Control': 'no-store' } });
    }
    if (u.pathname !== '/api/stream-proxy' && u.pathname !== '/') {
      return new Response('Not found', { status: 404, headers: { 'Access-Control-Allow-Origin': '*' } });
    }
    return onRequest({ request, env, waitUntil: (p) => ctx.waitUntil(p) });
  }
};
