# SPYTube standalone proxy worker

Same code as `functions/api/stream-proxy.js`, run as a Cloudflare Worker (workers.dev, free plan)
in extra Cloudflare accounts. `build.sh` makes `worker.js` (proxy + Worker entry). `/health` returns ok.

Deploy to one account (token needs "Workers Scripts: Edit"; the account needs a workers.dev subdomain):

    CLOUDFLARE_API_TOKEN=... CLOUDFLARE_ACCOUNT_ID=... ./deploy.sh spytube-proxy

Then add the printed https://<name>.<subdomain>.workers.dev URL to `web-player/web-app/public/proxies.json`
and redeploy the Pages site (static file, costs no Function requests). Empty list = old behaviour.

Client side: `proxy-router.js` (loaded first in index.html) sends /api/stream-proxy calls to a random
proxy in the list and moves to another one on network error / 429 / 500 / 503 (fetch, XHR, <video>, hls.js loader).
If all fail it uses the site's own /api/stream-proxy.

Each free account has its own 100k requests/day. With HLS segment merging (about 5x fewer requests),
N accounts give about N x 100k/day.
