export async function onRequest(context) {
    const { env } = context;
    const db = env?.DB;

    let tagName = "v1.7";
    let directDownloadUrl = "https://gitlab.com/api/v4/projects/88340155/packages/generic/spytube/1.7/SPYTube.apk";

    try {
        const response = await fetch("https://gitlab.com/api/v4/projects/88340155/releases", {
            headers: { "User-Agent": "SPYTube-Landing-Page" },
            signal: AbortSignal.timeout(3500)
        });
        if (response.ok) {
            const data = await response.json();
            if (Array.isArray(data) && data.length > 0) {
                tagName = data[0].tag_name || "v1.7";
                const cleanVer = tagName.replace(/^v/i, "");
                directDownloadUrl = `https://gitlab.com/api/v4/projects/88340155/packages/generic/spytube/${cleanVer}/SPYTube.apk`;
            }
        }
    } catch (_) {}

    // Async Stats Logging (Does not block the user download)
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

    // Immediate Redirect ensures Android compatibility
    return Response.redirect(directDownloadUrl, 302);
}
