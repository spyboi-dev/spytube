/**
 * SPYTube — Stream & Media Range Proxy
 * Forwards high-bitrate video streams & downloads with proper Referer, Range headers, and CORS.
 * Also supports on-the-fly HubCloud / GreenMotors / HubCdn resolution to direct R2 / GCS streams.
 */

const USER_AGENT = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';
const SEED_TOKEN_1 = 'RkpLTkxCeExvTysvNUFyQlRUSUxnMVoyYlg1WEdSN1l4OUFQYTFTQlV2WT0=';
const SEED_TOKEN_2 = 'cFMwTk9udG1RakxmaFpKdnpUT0hPTE5EWThjc0lHRWlSa1hQUklNZ1RqQT0=';

function rot13(s) {
  return s.replace(/[a-zA-Z]/g, c => {
    const base = c <= 'Z' ? 65 : 97;
    return String.fromCharCode((c.charCodeAt(0) - base + 13) % 26 + base);
  });
}

function decodeGreenMotorsToken(token) {
  try {
    const s1 = Buffer.from(token, 'base64').toString('utf8');
    const s2 = Buffer.from(s1, 'base64').toString('utf8');
    const s3 = rot13(s2);
    const s4 = Buffer.from(s3, 'base64').toString('utf8');
    const json = JSON.parse(s4);
    if (!json.o) return null;
    return Buffer.from(json.o, 'base64').toString('utf8');
  } catch {
    return null;
  }
}

async function resolveHubCdn(inputUrl) {
  try {
    const res = await fetch(inputUrl, {
      headers: { 'User-Agent': USER_AGENT },
      signal: AbortSignal.timeout(5000)
    });
    if (!res.ok) return null;
    const html = await res.text();
    const rMatch = html.match(/[?&]r=([A-Za-z0-9+/=_-]+)/);
    if (rMatch && rMatch[1]) {
      const decoded = Buffer.from(rMatch[1], 'base64').toString('utf8');
      const linkMatch = decoded.match(/[?&]link=([^&"'\s]+)/);
      if (linkMatch && linkMatch[1]) {
        return decodeURIComponent(linkMatch[1]);
      }
    }
    return null;
  } catch {
    return null;
  }
}

function extractRawDirectUrlFromHtml(finalHtml) {
  if (!finalHtml) return null;
  const r2Match = finalHtml.match(/href=["'](https:\/\/[^"']*\.cloudflarestorage\.com[^"']+)["']/i);
  if (r2Match) return r2Match[1].replace(/&amp;/g, '&');
  const gcsMatch = finalHtml.match(/href=["'](https:\/\/storage\.googleapis\.com\/[^"']+)["']/i);
  if (gcsMatch) return gcsMatch[1].replace(/&amp;/g, '&');
  const guserMatch = finalHtml.match(/href=["'](https:\/\/video-downloads\.googleusercontent\.com\/[^"']+)["']/i);
  if (guserMatch) return guserMatch[1].replace(/&amp;/g, '&');
  const workersMatch = finalHtml.match(/href=["'](https:\/\/[^"']*\.workers\.dev\/[^"']+)["']/i);
  if (workersMatch) return workersMatch[1].replace(/&amp;/g, '&');
  const gpdlMatch = finalHtml.match(/href=["'](https:\/\/gpdl\.hubcloud\.[^/]+\/[^"']+)["']/i);
  if (gpdlMatch) return gpdlMatch[1].replace(/&amp;/g, '&');
  const ffMatch = finalHtml.match(/href=["'](https:\/\/fuckingfast\.[^/]+\/[^"']+)["']/i);
  if (ffMatch) return ffMatch[1].replace(/&amp;/g, '&');
  const pixelMatch = finalHtml.match(/href=["'](https:\/\/pixeldrain\.[^/]+\/u\/([a-zA-Z0-9_-]+))["']/i);
  if (pixelMatch && pixelMatch[2] !== 'negn6f') return `https://pixeldrain.dev/api/file/${pixelMatch[2]}`;
  return null;
}

async function resolveHubCloudRaw(inputUrl) {
  try {
    let hubUrl = inputUrl;
    if (hubUrl.includes('hubcdn.')) {
      return await resolveHubCdn(hubUrl);
    }
    if (hubUrl.includes('greenmotors')) {
      const gmRes = await fetch(hubUrl, {
        headers: { 'User-Agent': USER_AGENT, 'Referer': 'https://4khdhub.one/' },
        signal: AbortSignal.timeout(5000)
      });
      if (gmRes.ok) {
        const gmHtml = await gmRes.text();
        const tokenMatch = gmHtml.match(/s\(\s*['"]o['"]\s*,\s*['"]([^'"]+)['"]/);
        if (tokenMatch) {
          const decoded = decodeGreenMotorsToken(tokenMatch[1]);
          if (decoded) hubUrl = decoded;
        }
      }
    }

    const driveIdMatch = hubUrl.match(/\/drive\/([a-zA-Z0-9_-]+)/);
    if (!driveIdMatch) return null;
    const driveId = driveIdMatch[1];

    let html1 = '';
    // Try direct fetch first (works on non-blocked edges)
    try {
      const directRes = await fetch(hubUrl, {
        headers: { 'User-Agent': USER_AGENT, 'Referer': 'https://4khdhub.one/' },
        signal: AbortSignal.timeout(3500)
      });
      if (directRes.ok) {
        const text = await directRes.text();
        if (text && text.includes('gamerxyt.com')) {
          html1 = text;
        }
      }
    } catch (_) {}

    if (!html1) {
      const candidateTokens = [];
      if (globalThis.__HUBCLOUD_TOKEN) candidateTokens.push(globalThis.__HUBCLOUD_TOKEN);
      if (driveId === '333vvi1lsikjorv') {
        candidateTokens.push(SEED_TOKEN_2, SEED_TOKEN_1);
      } else {
        candidateTokens.push(SEED_TOKEN_1, SEED_TOKEN_2);
      }

      for (const tok of candidateTokens) {
        const seedUrl = `https://gamerxyt.com/hubcloud.php?host=hubcloud&id=${encodeURIComponent(driveId)}&token=${encodeURIComponent(tok)}`;
        const seedRes = await fetch(seedUrl, {
          headers: { 'User-Agent': USER_AGENT, 'Referer': 'https://hubcloud.ist/' },
          signal: AbortSignal.timeout(4000)
        });
        if (seedRes.ok) {
          const text = await seedRes.text();
          if (text && text.length > 50) {
            html1 = text;
            break;
          }
        }
      }
    }

    if (!html1) return null;

    const immediate = extractRawDirectUrlFromHtml(html1);
    if (immediate) return immediate;

    const gamerMatch = html1.match(/href=["'](https:\/\/gamerxyt\.com\/hubcloud\.php\?[^"']+)["']/i)
      || html1.match(/url\s*=\s*['"](https:\/\/gamerxyt\.com\/hubcloud\.php\?[^"']+)['"]/i);
    const gamerUrl = gamerMatch ? gamerMatch[1].replace(/&amp;/g, '&') : null;
    if (!gamerUrl) return null;

    const newTokMatch = gamerUrl.match(/[?&]token=([^&"']+)/);
    if (newTokMatch && newTokMatch[1]) {
      globalThis.__HUBCLOUD_TOKEN = decodeURIComponent(newTokMatch[1]);
    }

    const res2 = await fetch(gamerUrl, {
      headers: { 'User-Agent': USER_AGENT, 'Referer': 'https://hubcloud.ist/' },
      signal: AbortSignal.timeout(5000)
    });
    if (!res2.ok) return null;
    const html2 = await res2.text();
    return extractRawDirectUrlFromHtml(html2);
  } catch {
    return null;
  }
}

// ---- REQUEST-COUNT FIX (HLS segment merging) ------------------------------------------------
// Cloudflare's free plan counts every /api/stream-proxy call as one Pages Function request.
// An HLS movie is hundreds of small .ts segments, so one viewer used to cost ~1 request per 4-6 s
// of video (about 95% of all Function requests on 2026-12-01). For finished (VOD) playlists we now
// glue several consecutive segments into one proxied URL: the player asks for one "big segment",
// and the function streams the real segments back to back (MPEG-TS can simply be concatenated).
const MERGE_ENABLED = true;
const MERGE_TARGET_SECONDS = 24; // stop growing a group once it is this long
const MERGE_MAX_SEGMENTS = 6;    // hard cap per group (also keeps URLs short)

function isCloudOrigin(u) {
  return /cloudflarestorage\.com|\.r2\.dev|storage\.googleapis\.com|video-downloads\.googleusercontent\.com/i.test(u);
}

function upstreamHeaders(targetUrl, referer) {
  const h = { 'User-Agent': USER_AGENT };
  if (!isCloudOrigin(targetUrl)) {
    h['Referer'] = referer;
    try { h['Origin'] = new URL(referer).origin; } catch {}
  }
  return h;
}

// Returns the rewritten playlist text, or null when the playlist is not safe to merge
// (live, encrypted, byte-range, unknown tags). The caller then uses the normal one-to-one rewrite.
function mergeVodPlaylist(text, targetUrl, wrapProxy, wrapMulti) {
  const lines = text.split(/\r?\n/);
  if (!/^#EXT-X-ENDLIST/m.test(text)) return null;
  if (!lines.some((l) => l.startsWith('#EXTINF'))) return null;
  const head = [];
  const segs = [];
  let seenSeg = false;
  let pendingDur = null;
  let pendingDisc = false;
  let maxDur = 0;
  for (const raw of lines) {
    const line = raw.trim();
    if (!line) continue;
    if (line.startsWith('#EXTINF:')) {
      pendingDur = parseFloat(line.slice(8)) || 0;
      seenSeg = true;
      continue;
    }
    if (line.startsWith('#')) {
      if (line.startsWith('#EXT-X-DISCONTINUITY-SEQUENCE')) { head.push(line); continue; }
      if (line.startsWith('#EXT-X-DISCONTINUITY')) { pendingDisc = true; continue; }
      if (line.startsWith('#EXT-X-PROGRAM-DATE-TIME') || line.startsWith('#EXT-X-BITRATE')) continue;
      if (line.startsWith('#EXT-X-ENDLIST')) continue;
      if (!seenSeg) {
        if (line.startsWith('#EXT-X-TARGETDURATION')) continue; // recomputed below
        if (/^#EXT-X-(KEY|SESSION-KEY)/.test(line) && !/METHOD=NONE/.test(line)) return null;
        head.push(line);
        continue;
      }
      return null; // any other tag between segments: do not risk it
    }
    if (pendingDur === null) return null;
    segs.push({ dur: pendingDur, uri: line, disc: pendingDisc });
    maxDur = Math.max(maxDur, pendingDur);
    pendingDur = null;
    pendingDisc = false;
  }
  if (!segs.length) return null;

  const groups = [];
  let cur = null;
  for (const sg of segs) {
    if (!cur || sg.disc || cur.items.length >= MERGE_MAX_SEGMENTS || cur.dur >= MERGE_TARGET_SECONDS) {
      cur = { disc: sg.disc, dur: 0, items: [] };
      groups.push(cur);
    }
    cur.items.push(sg.uri);
    cur.dur += sg.dur;
  }
  const longest = Math.max(maxDur, ...groups.map((g) => g.dur));
  const out = [];
  for (const h of head) {
    if (h.startsWith('#EXT-X-MAP')) out.push(h.replace(/URI="([^"]+)"/g, (_, uri) => `URI="${wrapProxy(uri)}"`));
    else out.push(h);
  }
  // keep the header order sane: #EXTM3U first, TARGETDURATION right after the version tag
  const ti = out.findIndex((l) => l.startsWith('#EXT-X-MEDIA-SEQUENCE'));
  const td = `#EXT-X-TARGETDURATION:${Math.ceil(longest)}`;
  if (ti >= 0) out.splice(ti, 0, td); else out.push(td);
  for (const g of groups) {
    if (g.disc) out.push('#EXT-X-DISCONTINUITY');
    out.push(`#EXTINF:${g.dur.toFixed(3)},`);
    out.push(g.items.length === 1 ? wrapProxy(g.items[0]) : wrapMulti(g.items));
  }
  out.push('#EXT-X-ENDLIST');
  return out.join('\n');
}

// Stream several upstream segments back to back as one response.
async function concatSegments(context, targetUrls, referer, extraHeaders) {
  const urls = targetUrls.slice(0, 12);
  const first = await fetch(urls[0], { headers: upstreamHeaders(urls[0], referer) });
  if (!first.ok || !first.body) {
    return new Response(JSON.stringify({ error: 'upstream ' + first.status }), {
      status: first.status === 404 ? 404 : 502,
      headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' }
    });
  }
  const rest = urls.slice(1).map((u) => fetch(u, { headers: upstreamHeaders(u, referer) }).catch(() => null));
  // IdentityTransformStream is Cloudflare's native pass-through: bytes never enter JavaScript, so (unlike a
  // plain TransformStream) it does not burn CPU per chunk. Free plan allows ~10 ms CPU per request.
  const { readable, writable } = (typeof IdentityTransformStream !== 'undefined') ? new IdentityTransformStream() : new TransformStream();
  const job = (async () => {
    try {
      await first.body.pipeTo(writable, { preventClose: true });
      for (const p of rest) {
        const r = await p;
        if (!r || !r.ok || !r.body) throw new Error('segment fetch failed');
        await r.body.pipeTo(writable, { preventClose: true });
      }
      await writable.getWriter().close();
    } catch (e) {
      try { await writable.abort(e); } catch (_) {}
    }
  })();
  if (context && typeof context.waitUntil === 'function') context.waitUntil(job);
  const headers = new Headers(extraHeaders || {});
  headers.set('Content-Type', 'video/mp2t');
  headers.set('Access-Control-Allow-Origin', '*');
  headers.set('Access-Control-Expose-Headers', 'Content-Range, Content-Length, Accept-Ranges');
  headers.set('Cache-Control', 'public, max-age=3600');
  return new Response(readable, { status: 200, headers });
}
// ----------------------------------------------------------------------------------------------

export async function onRequest(context) {
  const { request } = context;
  const url = new URL(request.url);
  let targetUrl = url.searchParams.get('url');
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

  // Merged HLS segments: several url= params, one response (see mergeVodPlaylist above)
  const multiUrls = url.searchParams.getAll('url');
  if (multiUrls.length > 1) {
    if (request.method !== 'GET') {
      return new Response(null, { status: 405, headers: { 'Access-Control-Allow-Origin': '*' } });
    }
    return concatSegments(context, multiUrls, referer);
  }

  // On-the-fly HubCloud / GreenMotors / HubCdn resolution if targetUrl is a landing page
  if (
    targetUrl.includes('/drive/') ||
    targetUrl.includes('greenmotors') ||
    targetUrl.includes('hubcdn.') ||
    (targetUrl.includes('hubcloud') && !targetUrl.includes('gpdl.hubcloud') && !targetUrl.includes('cloudflarestorage'))
  ) {
    const resolvedDirect = await resolveHubCloudRaw(targetUrl);
    if (resolvedDirect) {
      if (url.searchParams.get('resolve')) {
        return new Response(JSON.stringify({ directUrl: resolvedDirect }), {
          status: 200,
          headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' }
        });
      }
      if (url.searchParams.get('dl')) {
        return Response.redirect(resolvedDirect, 302);
      }
      targetUrl = resolvedDirect;
    } else if (url.searchParams.get('resolve')) {
      return new Response(JSON.stringify({ directUrl: null }), {
        status: 404,
        headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' }
      });
    }
  } else if (url.searchParams.get('resolve')) {
    return new Response(JSON.stringify({ directUrl: targetUrl }), {
      status: 200,
      headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' }
    });
  }

  // CAP FIX (skipped when cors=1: the web player reads these via fetch(), and storage hosts send no CORS headers): for plain video files on direct cloud storage (signed R2 / GCS URLs, no Referer needed),
  // hand the browser / download manager the file URL itself. Every range chunk then goes straight to
  // storage and no longer counts as a Pages Function request. HLS playlists still go through the proxy
  // below because their segment URLs must be rewritten.
  if (
    (request.method === 'GET' || request.method === 'HEAD') &&
    /cloudflarestorage\.com|\.r2\.dev|storage\.googleapis\.com|video-downloads\.googleusercontent\.com/i.test(targetUrl) &&
    !/\.m3u8(\?|$)/i.test(targetUrl) &&
    !url.searchParams.get('cors')
  ) {
    return new Response(null, {
      status: 302,
      headers: {
        'Location': targetUrl,
        'Access-Control-Allow-Origin': '*',
        'Cache-Control': 'no-store'
      }
    });
  }

  const range = request.headers.get('range');
  const isDirectCloudOrigin = /cloudflarestorage\.com|\.r2\.dev|storage\.googleapis\.com|video-downloads\.googleusercontent\.com/i.test(targetUrl);
  const headers = {
    'User-Agent': USER_AGENT,
  };
  if (!isDirectCloudOrigin) {
    headers['Referer'] = referer;
    try { headers['Origin'] = new URL(referer).origin; } catch {}
  }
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
    if (range) {
      responseHeaders.set('Cache-Control', 'public, max-age=604800, s-maxage=604800');
    }

    // Remove any restrictive security headers from upstream
    responseHeaders.delete('x-frame-options');
    responseHeaders.delete('content-security-policy');

    // If this is an HLS playlist (.m3u8), rewrite all segment and sub-playlist URLs through /api/stream-proxy
    const rawCt = (upstreamRes.headers.get('content-type') || '').toLowerCase();
    const looksLikeM3u8 = rawCt.includes('mpegurl') || /\.m3u8(\?|$)/i.test(targetUrl);
    if (looksLikeM3u8 && upstreamRes.ok) {
      const text = await upstreamRes.text();
      if (text.trimStart().startsWith('#EXTM3U')) {
        const proxyOrigin = url.origin;
        const wrapProxy = (rawUri) => {
          try {
            const abs = new URL(rawUri, targetUrl).toString();
            return `${proxyOrigin}/api/stream-proxy?url=${encodeURIComponent(abs)}&ref=${encodeURIComponent(referer)}${url.searchParams.get('nomerge') ? '&nomerge=1' : ''}`;
          } catch {
            return rawUri;
          }
        };
        const nomerge = url.searchParams.get('nomerge');
        const wrapMulti = (uris) => {
          const parts = uris.map((u) => {
            try { return `url=${encodeURIComponent(new URL(u, targetUrl).toString())}`; } catch { return null; }
          });
          if (parts.some((x) => !x)) return wrapProxy(uris[0]);
          return `${proxyOrigin}/api/stream-proxy?${parts.join('&')}&ref=${encodeURIComponent(referer)}`;
        };
        const merged = (MERGE_ENABLED && !nomerge) ? mergeVodPlaylist(text, targetUrl, wrapProxy, wrapMulti) : null;
        if (merged) {
          responseHeaders.set('content-type', 'application/vnd.apple.mpegurl; charset=utf-8');
          responseHeaders.delete('content-length');
          responseHeaders.delete('content-encoding');
          return new Response(merged, {
            status: upstreamRes.status,
            statusText: upstreamRes.statusText,
            headers: responseHeaders
          });
        }
        const rewritten = text
          .split(/\r?\n/)
          .map((line) => {
            const trimmed = line.trim();
            if (!trimmed) return line;
            if (trimmed.startsWith('#')) {
              return line.replace(/URI="([^"]+)"/g, (_, uri) => `URI="${wrapProxy(uri)}"`);
            }
            return wrapProxy(trimmed);
          })
          .join('\n');

        responseHeaders.set('content-type', 'application/vnd.apple.mpegurl; charset=utf-8');
        responseHeaders.delete('content-length');
        responseHeaders.delete('content-encoding');
        return new Response(rewritten, {
          status: upstreamRes.status,
          statusText: upstreamRes.statusText,
          headers: responseHeaders
        });
      }
      return new Response(text, {
        status: upstreamRes.status,
        statusText: upstreamRes.statusText,
        headers: responseHeaders
      });
    }

    // When streaming into <video>, remove attachment disposition and ensure playable video MIME type
    if (!url.searchParams.get('dl')) {
      responseHeaders.delete('content-disposition');
      const ct = (responseHeaders.get('content-type') || '').toLowerCase();
      if (!ct || ct.includes('octet-stream')) {
        if (/\.ts(\?|$)/i.test(targetUrl) || targetUrl.includes('segment.ts')) {
          responseHeaders.set('content-type', 'video/mp2t');
        } else {
          responseHeaders.set('content-type', 'video/mp4');
        }
      }
    }

    if (request.method === 'HEAD') {
      return new Response(null, {
        status: upstreamRes.status,
        statusText: upstreamRes.statusText,
        headers: responseHeaders
      });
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
