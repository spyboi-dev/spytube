export async function onRequest(context) {
    const { env } = context;
    const db = env?.DB;

    // Direct GitLab Package URL for SPYTube.apk
    const DIRECT_DOWNLOAD_URL = "https://gitlab.com/api/v4/projects/88340155/packages/generic/spytube/1.6/SPYTube.apk";

    // Async Stats Logging (Does not block the user download)
    context.waitUntil(
        (async () => {
            let tagName = "v1.6";
            try {
                // Fetch latest tag from GitLab Releases API for stats
                const response = await fetch("https://gitlab.com/api/v4/projects/88340155/releases", {
                    headers: { "User-Agent": "SPYTube-Landing-Page" }
                });
                if (response.ok) {
                    const data = await response.json();
                    if (data && data.length > 0) {
                        tagName = data[0].tag_name || "v1.6";
                    }
                }
            } catch (e) {
                // Keep default v1.6
            }

            // Log to D1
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

    // Immediate Redirect ensures Android compatibility
    return Response.redirect(DIRECT_DOWNLOAD_URL, 302);
}
