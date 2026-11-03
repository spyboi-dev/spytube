/**
 * SPYTube — Stream & Media Range Proxy
 * Forwards high-bitrate video streams & downloads with proper Referer, Range headers, and CORS
 */

export async function onRequest(context) {
  const { request } = context;
  const url = new URL(request.url);
  const targetUrl = url.searchParams.get('url');
  const referer = url.searchParams.get('ref') || 'https://gamerxyt.com/';

  if (!targetUrl) {
    return new Response(JSON.stringify({ error: 'Missing target url' }), {
      status: 400,
      headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' }
    });
  }

  // Preflight
  if (request.method === 'OPTIONS') {
    return new Response(null, {
      headers: {
        'Access-Control-Allow-Origin': '*',
        'Access-Control-Allow-Methods': 'GET, HEAD, OPTIONS',
        'Access-Control-Allow-Headers': '*',
        'Access-Control-Max-Age': '86400'
      }
    });
  }

  const range = request.headers.get('range');
  const headers = {
    'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36',
    'Referer': referer,
    'Origin': new URL(referer).origin
  };
  if (range) headers['Range'] = range;

  try {
    const upstreamRes = await fetch(targetUrl, {
      method: request.method === 'HEAD' ? 'GET' : request.method,
      headers
    });

    const responseHeaders = new Headers(upstreamRes.headers);
    responseHeaders.set('Access-Control-Allow-Origin', '*');
    responseHeaders.set('Access-Control-Expose-Headers', 'Content-Range, Content-Length, Accept-Ranges');
    responseHeaders.set('Accept-Ranges', 'bytes');

    // Remove any restrictive security headers from upstream
    responseHeaders.delete('x-frame-options');
    responseHeaders.delete('content-security-policy');

    // When streaming into <video>, remove attachment disposition and ensure playable video MIME type
    if (!url.searchParams.get('dl')) {
      responseHeaders.delete('content-disposition');
      const ct = (responseHeaders.get('content-type') || '').toLowerCase();
      if (!ct || ct.includes('octet-stream')) {
        responseHeaders.set('content-type', 'video/mp4');
      }
    }

    return new Response(upstreamRes.body, {
      status: upstreamRes.status,
      statusText: upstreamRes.statusText,
      headers: responseHeaders
    });
  } catch (err) {
    return new Response(JSON.stringify({ error: err.message }), {
      status: 502,
      headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' }
    });
  }
}
