# SPYTube web player changes (deployed to spytube.in)

Changed files from the local (gitignored) SPYTube_Web/src folder, plus a unified diff against the previous source:

- Brightness bar removed (custom-player.js, components.css)
- HDR10/HLG on non-HDR screens: software decode + tone mapping to SDR (mkv-mse-player.js, mkv-sw-video.js). Override: localStorage `spytube.hdr` = `native` or `tonemap`.
- Player UI polish (components.css)

Deploy note: build the Pages bundle and deploy with wrangler 4 (`npx wrangler@4 pages deploy dist ...`). Wrangler 3.x bundled functions/api/downloads.js in a way that made it return empty lists.
