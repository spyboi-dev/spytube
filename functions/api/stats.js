// /api/stats — landing page counters (downloads, visitors, today).
//
// Why this was rewritten: the old version ran COUNT(DISTINCT ip) over the whole
// visitors table on every landing page view. Every view read two full table
// scans, which burned D1's free daily row-read limit, the query threw, and the
// counters disappeared from the page. This version:
//   1. answers from counter rows when the counters migration has run (a handful
//      of rows read instead of a scan),
//   2. falls back to the old scans only if the counters are not there yet,
//   3. caches the answer at the edge for an hour per colo,
//   4. keeps a week-long stale copy so a database error still shows the last
//      known numbers instead of dashes.

const FRESH_TTL = 3600;
const STALE_TTL = 7 * 24 * 3600;

function json(body, ttl) {
  return new Response(JSON.stringify(body), {
    headers: {
      "Content-Type": "application/json",
      "Access-Control-Allow-Origin": "*",
      "Cache-Control": `public, max-age=${ttl}`
    }
  });
}

function cacheKeyFor(request, suffix) {
  const u = new URL(request.url);
  u.pathname = `/__stats-cache/${suffix}`;
  u.search = "";
  return new Request(u.toString(), { method: "GET" });
}

// Cheap path: counters kept up to date by /api/visit and /api/download.
async function readCounters(db) {
  const rows = await db.prepare(
    "SELECT key, value FROM stats WHERE key IN ('schema_version','downloads_total','visitors_total')"
  ).all();
  const map = {};
  for (const row of (rows && rows.results) || []) map[row.key] = row.value;
  if (!(Number(map.schema_version) >= 2)) return null;
  const today = await db.prepare("SELECT count FROM daily_visits WHERE day = date('now')").first();
  return {
    downloads: Number(map.downloads_total) || 0,
    visitors: Number(map.visitors_total) || 0,
    today: (today && Number(today.count)) || 0
  };
}

// Old path, kept only for the window before the counters migration runs.
async function readScanned(db) {
  const downloads = await db.prepare("SELECT SUM(count) as total FROM downloads").first();
  const visitors = await db.prepare("SELECT COUNT(DISTINCT ip) as total FROM visitors").first();
  const today = await db.prepare("SELECT COUNT(DISTINCT ip) as count FROM visitors WHERE date(timestamp) = date('now')").first();
  return {
    downloads: (downloads && downloads.total) || 0,
    visitors: (visitors && visitors.total) || 0,
    today: (today && today.count) || 0
  };
}

export async function onRequest(context) {
  const { request, env } = context;
  const cache = (typeof caches !== "undefined" && caches.default) ? caches.default : null;
  const freshKey = cache ? cacheKeyFor(request, "fresh") : null;
  const staleKey = cache ? cacheKeyFor(request, "stale") : null;

  if (cache) {
    const hit = await cache.match(freshKey).catch(() => null);
    if (hit) return hit;
  }

  let stats = null;
  if (env && env.DB) {
    try {
      stats = await readCounters(env.DB);
    } catch (_) {
      stats = null;
    }
    if (!stats) {
      try {
        stats = await readScanned(env.DB);
      } catch (_) {
        stats = null;
      }
    }
  }

  if (stats) {
    if (cache) {
      context.waitUntil(Promise.all([
        cache.put(freshKey, json(stats, FRESH_TTL)),
        cache.put(staleKey, json(stats, STALE_TTL))
      ]).catch(() => {}));
    }
    return json(stats, FRESH_TTL);
  }

  // Database unavailable (for example D1's daily row-read limit): keep showing
  // the last good numbers rather than dashes.
  if (cache) {
    const stale = await cache.match(staleKey).catch(() => null);
    if (stale) {
      const body = await stale.text();
      return new Response(body, {
        headers: {
          "Content-Type": "application/json",
          "Access-Control-Allow-Origin": "*",
          "Cache-Control": "public, max-age=300",
          "X-SPYTube-Stats": "stale"
        }
      });
    }
  }

  return new Response(JSON.stringify({ downloads: 0, visitors: 0, today: 0 }), {
    headers: {
      "Content-Type": "application/json",
      "Access-Control-Allow-Origin": "*",
      "Cache-Control": "no-store",
      "X-SPYTube-Stats": "unavailable"
    }
  });
}
