// ──────────────────────────────────────────────────────────
// /api/download — SPYTube APK Download Redirect
// ──────────────────────────────────────────────────────────
// Redirects to the latest signed APK. Update APK_VERSION
// on every release so the redirect always points to the
// newest package.
//
// ⚠️  Keep APK_VERSION in sync with version.js & build.gradle
//     See BUILD.md for the full checklist.
// ──────────────────────────────────────────────────────────

const APK_VERSION = "1.7";
const APK_DOWNLOAD_URL = `https://gitlab.com/api/v4/projects/88340155/packages/generic/spytube/${APK_VERSION}/SPYTube.apk`;

export async function onRequest(context) {
    const { env } = context;
    const db = env?.DB;
    const tagName = `v${APK_VERSION}`;

    // Async stats logging (does not block the download)
    context.waitUntil(
        (async () => {
            if (db) {
                try {
                    await db.prepare(`
                        INSERT INTO downloads (release_tag, count) 
                        VALUES (?, 1) 
                        ON CONFLICT(release_tag) DO UPDATE SET count = count + 1
                    `).bind(tagName).run();
                } catch (e) {
                    console.error("Stats logging failed", e);
                }
            }
        })()
    );

    // Immediate redirect to APK
    return Response.redirect(APK_DOWNLOAD_URL, 302);
}
