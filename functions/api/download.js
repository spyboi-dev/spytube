// ──────────────────────────────────────────────────────────
// /api/download — SPYTube APK Download Endpoint
// ──────────────────────────────────────────────────────────
// Order of preference:
//   1. The .apk asset on the latest GitHub release of spyboi-dev/spytube, so a
//      new release becomes the download on its own. The release lookup is cached
//      for a few minutes, so the GitHub API is not hit on every download.
//   2. A bundled static copy at /downloads/SPYTube.apk, if one was deployed.
//   3. The GitLab generic package for the pinned version.
//
// The GitHub repo is private, so its API needs a token: set GITHUB_TOKEN as a
// secret on the Pages project. Without it the lookup just fails over to the
// static copy or GitLab. The token never leaves the Worker.
//
// ⚠️  Keep APK_VERSION in sync with version.js & build.gradle
//     See BUILD.md for the full checklist.
// ──────────────────────────────────────────────────────────

const APK_VERSION = "1.7";
const APK_FILENAME = "SPYTube.apk";
const STATIC_ASSET_PATH = `/downloads/${APK_FILENAME}`;
const APK_DOWNLOAD_URL = `https://gitlab.com/api/v4/projects/88340155/packages/generic/spytube/${APK_VERSION}/${APK_FILENAME}`;

const GITHUB_REPO = "spyboi-dev/spytube";
const RELEASE_CACHE_MS = 5 * 60 * 1000;

let releaseCache = { at: 0, value: null };

function githubHeaders(env, accept) {
    const headers = new Headers({
        "Accept": accept,
        "User-Agent": "spytube-download"
    });
    const token = env && env.GITHUB_TOKEN;
    if (token) headers.set("Authorization", `Bearer ${token}`);
    return headers;
}

// Latest release -> the biggest .apk asset, cached briefly so a new release
// shows up within minutes without hammering the GitHub API.
async function resolveGithubApk(env) {
    const now = Date.now();
    if (releaseCache.value && now - releaseCache.at < RELEASE_CACHE_MS) {
        return releaseCache.value;
    }
    let value = null;
    try {
        const res = await fetch(
            `https://api.github.com/repos/${GITHUB_REPO}/releases/latest`,
            { headers: githubHeaders(env, "application/vnd.github+json") }
        );
        if (res.ok) {
            const release = await res.json();
            const assets = Array.isArray(release.assets) ? release.assets : [];
            const apk = assets
                .filter(a => /\.apk$/i.test(a.name || ""))
                .sort((a, b) => (b.size || 0) - (a.size || 0))[0];
            if (apk) {
                value = { url: apk.url, name: apk.name, size: apk.size, tag: release.tag_name };
            }
        }
    } catch (_) {
        value = null;
    }
    releaseCache = { at: now, value };
    return value;
}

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

function forwardRangeHeaders(request) {
    const forwardHeaders = new Headers();
    const rangeHeader = request.headers.get("range");
    if (rangeHeader) forwardHeaders.set("Range", rangeHeader);
    const ifNoneMatch = request.headers.get("if-none-match");
    if (ifNoneMatch) forwardHeaders.set("If-None-Match", ifNoneMatch);
    return forwardHeaders;
}

async function countDownload(context, db, tagName) {
    if (!db || !tagName) return;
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
}

export async function onRequest(context) {
    const { request, env } = context;
    const db = env?.DB;
    const forwardHeaders = forwardRangeHeaders(request);

    // 1. Latest GitHub release
    const release = await resolveGithubApk(env);
    if (release) {
        try {
            const res = await fetch(release.url, {
                method: request.method === "HEAD" ? "HEAD" : "GET",
                headers: githubHeaders(env, "application/octet-stream"),
                redirect: "follow"
            });
            const type = (res.headers.get("content-type") || "").toLowerCase();
            const notApk = type.includes("text/html") || type.includes("application/json");
            if ((res.ok || res.status === 206) && !notApk) {
                if (shouldCountDownload(request)) {
                    context.waitUntil(countDownload(context, db, release.tag || `v${APK_VERSION}`));
                }
                return new Response(request.method === "HEAD" ? null : res.body, {
                    status: res.status,
                    headers: buildApkHeaders(res.headers)
                });
            }
            if (res.body) await res.body.cancel().catch(() => {});
        } catch (e) {
            console.warn("GitHub release APK fetch failed, trying next source", e);
        }
    }

    // 2. Bundled same-origin static asset on Cloudflare Pages edge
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
                    if (shouldCountDownload(request)) {
                        context.waitUntil(countDownload(context, db, `v${APK_VERSION}`));
                    }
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

    // 3. GitLab package, streamed same-origin
    try {
        const upstreamRes = await fetch(APK_DOWNLOAD_URL, {
            method: request.method === "HEAD" ? "HEAD" : "GET",
            headers: forwardHeaders,
            redirect: "follow"
        });
        if (upstreamRes.ok || upstreamRes.status === 206) {
            if (shouldCountDownload(request)) {
                context.waitUntil(countDownload(context, db, `v${APK_VERSION}`));
            }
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
