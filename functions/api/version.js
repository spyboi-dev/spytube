// ──────────────────────────────────────────────────────────
// /api/version — SPYTube App Version Check Endpoint
// ──────────────────────────────────────────────────────────
// The Android app uses this as a FALLBACK when Firebase
// Remote Config fails. Update these values every release.
//
// ⚠️  Keep these in sync with:
//     1. build.gradle  → versionCode / versionName
//     2. Firebase Remote Config → latest_version_code / latest_version_name
//     See BUILD.md for the full checklist.
// ──────────────────────────────────────────────────────────

const VERSION_CONFIG = {
  latest_version_code: 8,
  latest_version_name: "1.7",
  update_url: "https://spytube.in/api/download",
  update_message: "A new version of SPYTube is available with improvements and bug fixes.",
  is_force_update: false
};

export function onRequest(context) {
  return new Response(JSON.stringify(VERSION_CONFIG), {
    headers: {
      "Content-Type": "application/json",
      "Access-Control-Allow-Origin": "*",
      "Cache-Control": "public, max-age=300" // 5 min cache
    }
  });
}
