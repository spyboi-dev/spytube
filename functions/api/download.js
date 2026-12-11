// ──────────────────────────────────────────────────────────
// /api/download — SPYTube Same-Origin APK Download Endpoint
// ──────────────────────────────────────────────────────────
// Serves the signed release APK directly from spytube.in
// (Cloudflare Pages static asset first, streaming GitLab
// package fallback) so Chrome sees a direct same-origin
// HTTPS download without cross-origin redirect chains.
//
// ⚠️  Keep APK_VERSION in sync with version.js & build.gradle
//     See BUILD.md for the full checklist.
// ──────────────────────────────────────────────────────────

const APK_VERSION = "1.7";
const APK_FILENAME = "SPYTube.apk";
const STATIC_ASSET_PATH = `/downloads/${APK_FILENAME}`;
const APK_DOWNLOAD_URL = `https://gitlab.com/api/v4/projects/88340155/packages/generic/spytube/${APK_VERSION}/${APK_FILENAME}`;

function shouldCountDownload(request) {
    if (request.method !== "GET") return false;
    const range = request.headers.get("range");
    return !range || /^bytes=0-/i.test(range);
}

function buildApkHeaders(sourceHeaders) {
    const headers = new Headers();
    const copyIfPresent = [
        "content-length",
        "content-range",
        "accept-ranges",
        "etag",
        "last-modified",
        "x-checksum-sha256"
    ];
    for (const name of copyIfPresent) {
        const val = sourceHeaders.get(name);
        if (val) headers.set(name, val);
    }
    headers.set("Content-Type", "application/vnd.android.package-archive");
    headers.set("Content-Disposition", `attachment; filename="${APK_FILENAME}"; filename*=UTF-8''${APK_FILENAME}`);
    headers.set("X-Content-Type-Options", "nosniff");
    headers.set("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
    headers.set("Cache-Control", "public, max-age=3600");
    if (!headers.has("Accept-Ranges")) {
        headers.set("Accept-Ranges", "bytes");
    }
    return headers;
}

export async function onRequest(context) {
    const { request, env } = context;
    const db = env?.DB;
    const tagName = `v${APK_VERSION}`;

    // Async stats logging once per initial GET download
    if (db && shouldCountDownload(request)) {
        context.waitUntil(
            (async () => {
                try {
                    await db.prepare(`
                        INSERT INTO downloads (release_tag, count)
                        VALUES (?, 1)
                        ON CONFLICT(release_tag) DO UPDATE SET count = count + 1
                    `).bind(tagName).run();
                    // Keep the landing page counter row in step once the counters
                    // migration has run, so /api/stats never has to sum the table.
                    const flag = await db.prepare("SELECT value FROM stats WHERE key = 'schema_version'").first();
                    if (flag && Number(flag.value) >= 2) {
                        await db.prepare("UPDATE stats SET value = value + 1 WHERE key = 'downloads_total'").run();
                    }
                } catch (e) {
                    console.error("Stats logging failed", e);
                }
            })()
        );
    }

    const forwardHeaders = new Headers();
    const rangeHeader = request.headers.get("range");
    if (rangeHeader) forwardHeaders.set("Range", rangeHeader);
    const ifNoneMatch = request.headers.get("if-none-match");
    if (ifNoneMatch) forwardHeaders.set("If-None-Match", ifNoneMatch);

    // 1. Prefer bundled same-origin static asset on Cloudflare Pages edge
    if (env?.ASSETS && (request.method === "GET" || request.method === "HEAD")) {
        try {
            const assetUrl = new URL(STATIC_ASSET_PATH, request.url);
            const assetReq = new Request(assetUrl.toString(), {
                method: request.method,
                headers: forwardHeaders
            });
            const assetRes = await env.ASSETS.fetch(assetReq);
            if (assetRes.ok || assetRes.status === 206) {
                // Pages answers a missing file with the app shell (index.html), so a
                // 200 here does not prove the APK exists. Only serve it when it looks
                // like the APK, otherwise fall through to the GitLab package below.
                const assetType = (assetRes.headers.get("content-type") || "").toLowerCase();
                const assetLength = Number(assetRes.headers.get("content-length") || 0);
                const looksLikeApk = assetType.includes("android.package-archive") || assetLength > 1024 * 1024;
                if (looksLikeApk) {
                    return new Response(request.method === "HEAD" ? null : assetRes.body, {
                        status: assetRes.status,
                        headers: buildApkHeaders(assetRes.headers)
                    });
                }
                console.warn("Static APK asset missing or not an APK, streaming upstream instead", assetType, assetLength);
                if (assetRes.body) await assetRes.body.cancel().catch(() => {});
            }
        } catch (e) {
            console.warn("Static APK asset fetch failed, streaming upstream", e);
        }
    }

    // 2. Fallback: stream directly from GitLab package under same origin (no 302 redirect)
    try {
        const upstreamRes = await fetch(APK_DOWNLOAD_URL, {
            method: request.method === "HEAD" ? "HEAD" : "GET",
            headers: forwardHeaders,
            redirect: "follow"
        });
        if (upstreamRes.ok || upstreamRes.status === 206) {
            return new Response(request.method === "HEAD" ? null : upstreamRes.body, {
                status: upstreamRes.status,
                headers: buildApkHeaders(upstreamRes.headers)
            });
        }
    } catch (e) {
        console.error("Upstream APK stream failed", e);
    }

    return Response.redirect(APK_DOWNLOAD_URL, 302);
}
