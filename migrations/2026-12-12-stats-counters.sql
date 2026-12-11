-- Counters for /api/stats, so the landing page never scans whole tables again.
--
-- Run once against the spytube-db D1 database:
--   npx wrangler d1 execute spytube-db --remote --file migrations/2026-12-12-stats-counters.sql
--
-- What it does:
--   1. Adds a small stats key/value table and a per-day visitor counter.
--   2. Collapses the visitors table to one row per IP (it held one row per page
--      view) and adds a unique index so repeat visits stop growing it.
--   3. Backfills the counters from the existing data.
--   4. Marks the schema as version 2, which switches /api/visit and
--      /api/download to the counter path and /api/stats to the cheap read.
--
-- Until this runs, the new code keeps the old behaviour, so deploying the code
-- first and running this afterwards is safe.

CREATE TABLE IF NOT EXISTS stats (
  key TEXT PRIMARY KEY,
  value INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS daily_visits (
  day TEXT PRIMARY KEY,
  count INTEGER NOT NULL DEFAULT 0
);

-- One row per visitor instead of one row per page view.
DELETE FROM visitors
WHERE rowid NOT IN (SELECT MIN(rowid) FROM visitors GROUP BY ip);

CREATE UNIQUE INDEX IF NOT EXISTS idx_visitors_ip ON visitors(ip);

-- Backfill the all-time counters from what is already stored.
INSERT INTO stats (key, value)
SELECT 'downloads_total', COALESCE((SELECT SUM(count) FROM downloads), 0)
WHERE NOT EXISTS (SELECT 1 FROM stats WHERE key = 'downloads_total');

INSERT INTO stats (key, value)
SELECT 'visitors_total', (SELECT COUNT(*) FROM visitors)
WHERE NOT EXISTS (SELECT 1 FROM stats WHERE key = 'visitors_total');

INSERT INTO daily_visits (day, count)
SELECT date('now'), (SELECT COUNT(*) FROM visitors WHERE date(timestamp) = date('now'))
WHERE NOT EXISTS (SELECT 1 FROM daily_visits WHERE day = date('now'));

INSERT INTO stats (key, value) VALUES ('schema_version', 2)
ON CONFLICT(key) DO UPDATE SET value = 2;
