# SPYTube web player changes (deployed to spytube.in)

Changed files from the local (gitignored) SPYTube_Web/src folder, plus unified diffs against the previous source:

- Brightness bar removed (custom-player.js, components.css) — spytube-player-v2.patch
- HDR10/HLG on non-HDR screens: software decode + tone mapping to SDR (mkv-mse-player.js, mkv-sw-video.js). Override: localStorage `spytube.hdr` = `native` or `tonemap`.
- Player UI polish (components.css)
- Cast to TV (custom-player.js, components.css) — spytube-player-cast.patch:
  - Chromecast / Android TV via the Remote Playback API (Chrome, Edge, Android Chrome). The cast button appears when a device is on the network; MSE pipelines (hls.js, MKV remux) hand the TV the underlying proxied stream URL through a hidden probe element.
  - AirPlay via the Safari/iOS target picker (webkitShowPlaybackTargetPicker + availability events).
  - Castable because every playback URL goes through /api/stream-proxy?cors=1, which applies required upstream headers server-side and returns 206 + CORS.
  - Override: localStorage `spytube.cast` = `force` shows the button without a device nearby.

Deploy note: build the Pages bundle and deploy with wrangler 4 (`npx wrangler@4 pages deploy dist ...`). Wrangler 3.x bundled functions/api/downloads.js in a way that made it return empty lists.
