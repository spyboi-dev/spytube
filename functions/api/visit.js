// /api/visit — counts a landing page view.
//
// Before the counters migration this wrote one row per page view, so the
// visitors table grew with traffic and every /api/stats call had to scan it.
// Once the migration has run (schema_version >= 2) a visitor is stored once per
// IP: the insert is ignored for a returning visitor, and the counters are only
// bumped for a new one. Before the migration it keeps the old behaviour.

function ok() {
  return new Response("OK", { status: 200 });
}

async function countersReady(db) {
  try {
    const row = await db.prepare("SELECT value FROM stats WHERE key = 'schema_version'").first();
    return !!(row && Number(row.value) >= 2);
  } catch (_) {
    return false;
  }
}

export async function onRequest(context) {
  const { request, env } = context;
  const db = env && env.DB;
  if (!db) return ok();

  const ip = request.headers.get("CF-Connecting-IP") || "unknown";
  const ua = request.headers.get("User-Agent") || "unknown";

  try {
    if (await countersReady(db)) {
      const res = await db.prepare("INSERT OR IGNORE INTO visitors (ip, user_agent) VALUES (?, ?)")
        .bind(ip, ua)
        .run();
      const isNewVisitor = !!(res && res.meta && res.meta.changes);
      if (isNewVisitor) {
        await db.batch([
          db.prepare("UPDATE stats SET value = value + 1 WHERE key = 'visitors_total'"),
          db.prepare("INSERT INTO daily_visits (day, count) VALUES (date('now'), 1) ON CONFLICT(day) DO UPDATE SET count = count + 1")
        ]);
      }
    } else {
      await db.prepare("INSERT INTO visitors (ip, user_agent) VALUES (?, ?)").bind(ip, ua).run();
    }
  } catch (_) {
    // Never break the page over a counter.
  }

  return ok();
}
