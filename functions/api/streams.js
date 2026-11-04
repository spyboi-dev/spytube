import crypto from 'node:crypto';

const KEY = 'f4488ab4da401203d23baa129fc546153898162524635d6776826d0c867ccaa3';
const USER_AGENT = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';

const TOP_FAST_SCRAPERS = [
  'k4khdhub-direct',
  'hdhub4u-direct',
  'castle',
  'awsind',
  'purstream',
  'rive-citadel',
  'rive-hindicast',
  'streamflix',
  'filmyfly-direct',
  'bdxs',
  'stvv',
  'watchout',
  'showbox-online'
];

function evpBytesToKey(password, salt, keyLen, ivLen) {
  const total = keyLen + ivLen;
  const result = Buffer.alloc(total);
  let offset = 0;
  let prevDigest = Buffer.alloc(0);

  while (offset < total) {
    const md5 = crypto.createHash('md5');
    if (prevDigest.length > 0) md5.update(prevDigest);
    md5.update(password);
    md5.update(salt);
    prevDigest = md5.digest();

    const toCopy = Math.min(prevDigest.length, total - offset);
    prevDigest.copy(result, offset, 0, toCopy);
    offset += toCopy;
  }

  return { key: result.subarray(0, keyLen), iv: result.subarray(keyLen, total) };
}

function encrypt(plainText) {
  const salt = crypto.randomBytes(8);
  const { key, iv } = evpBytesToKey(Buffer.from(KEY, 'utf8'), salt, 32, 16);
  const cipher = crypto.createCipheriv('aes-256-cbc', key, iv);
  const encrypted = Buffer.concat([cipher.update(plainText, 'utf8'), cipher.final()]);
  const prefix = Buffer.from('Salted__', 'utf8');
  const full = Buffer.concat([prefix, salt, encrypted]);
  return full.toString('base64url');
}

function decrypt(base64Url) {
  let b64 = base64Url.replace(/-/g, '+').replace(/_/g, '/');
  while (b64.length % 4 !== 0) b64 += '=';
  const full = Buffer.from(b64, 'base64');
  const salt = full.subarray(8, 16);
  const ciphertext = full.subarray(16);
  const { key, iv } = evpBytesToKey(Buffer.from(KEY, 'utf8'), salt, 32, 16);
  const decipher = crypto.createDecipheriv('aes-256-cbc', key, iv);
  return Buffer.concat([decipher.update(ciphertext), decipher.final()]).toString('utf8');
}

function parseSourceInfo(rawLabel, scraper, url = '') {
  const cleanRaw = (rawLabel || '').replace(/4k[\-_]?hdhub(?:\.[a-z]+)?/gi, '').replace(/k4khdhub[\-_]?direct/gi, '');
  const qLower = cleanRaw.toLowerCase();
  const urlLower = (url || '').toLowerCase();

  let quality = 'Auto';
  let height = 0;

  if (qLower.includes('2160') || /\b4k\b/.test(qLower) || qLower.includes('uhd')) {
    quality = '4K (2160p)';
    height = 2160;
  } else if (qLower.includes('1440') || /\b2k\b/.test(qLower)) {
    quality = '1440p';
    height = 1440;
  } else if (qLower.includes('1080') || qLower.includes('fhd')) {
    if (urlLower.includes('/720/') && !urlLower.includes('/1080/')) {
      quality = '720p';
      height = 720;
    } else {
      quality = '1080p';
      height = 1080;
    }
  } else if (qLower.includes('720') || (qLower.includes('hd') && !qLower.includes('hdhub'))) {
    quality = '720p';
    height = 720;
  } else if (qLower.includes('480') || qLower.includes('sd')) {
    quality = '480p';
    height = 480;
  } else if (qLower.includes('360')) {
    quality = '360p';
    height = 360;
  }

  // Fallback to URL resolution tags if quality is still Auto
  if (height === 0) {
    if (urlLower.includes('/2160/') || urlLower.includes('/4k/')) {
      quality = '4K (2160p)';
      height = 2160;
    } else if (urlLower.includes('/1080/')) {
      quality = '1080p';
      height = 1080;
    } else if (urlLower.includes('/720/')) {
      quality = '720p';
      height = 720;
    } else if (urlLower.includes('/480/')) {
      quality = '480p';
      height = 480;
    } else if (scraper === 'streamflix') {
      quality = '1080p';
      height = 1080;
    }
  }

  // Extract size (e.g. 41.84 GB, 850MB, 2.4 GB)
  const sizeMatch = rawLabel.match(/(\d+(?:\.\d+)?\s*(?:GB|MB|gb|mb))/);
  const size = sizeMatch ? sizeMatch[1].toUpperCase() : (height >= 1080 ? 'Full HD' : (height === 720 ? '720p HD' : 'Fast HLS'));

  // Extract format tags (HDR, 10bit, HEVC, BluRay, etc.)
  const tags = [];
  if (qLower.includes('hdr')) tags.push('HDR');
  if (qLower.includes('10bit') || qLower.includes('10-bit')) tags.push('10-bit');
  if (qLower.includes('hevc') || qLower.includes('x265') || qLower.includes('h.265')) tags.push('HEVC');
  if (qLower.includes('bluray') || qLower.includes('blu-ray')) tags.push('BluRay');
  if (qLower.includes('web-dl') || qLower.includes('webrip')) tags.push('WEB-DL');
  if (qLower.includes('hls') || rawLabel.includes('.m3u8')) tags.push('Fast HLS');

  const format = tags.length ? tags.join(' • ') : (quality !== 'Auto' ? quality : 'Adaptive Stream');

  let language = 'Default';
  if (qLower.includes('hindi') || qLower.includes('hin') || qLower.includes('हिन्दी')) language = 'Hindi';
  else if (qLower.includes('english') || qLower.includes('eng')) language = 'English';
  else if (qLower.includes('tamil') || qLower.includes('tam')) language = 'Tamil';
  else if (qLower.includes('telugu') || qLower.includes('tel')) language = 'Telugu';
  else if (qLower.includes('bengali') || qLower.includes('ben')) language = 'Bengali';
  else if (qLower.includes('malayalam') || qLower.includes('mal')) language = 'Malayalam';
  else if (qLower.includes('kannada') || qLower.includes('kan')) language = 'Kannada';
  else if (qLower.includes('korean') || qLower.includes('kor')) language = 'Korean';
  else if (qLower.includes('japanese') || qLower.includes('jpn')) language = 'Japanese';

  const isDirectProvider = scraper === 'k4khdhub-direct' || scraper === 'hdhub4u-direct';
  const scraperName = isDirectProvider ? 'SPYTube Direct' : 'SPYTube';

  return { quality, height, size, format, language, scraperName };
}

function rot13(s) {
  return s.replace(/[a-zA-Z]/g, c => {
    const base = c <= 'Z' ? 65 : 97;
    return String.fromCharCode((c.charCodeAt(0) - base + 13) % 26 + base);
  });
}

function decodeGreenMotorsToken(token) {
  try {
    const s1 = Buffer.from(token, 'base64').toString('utf8');
    const s2 = Buffer.from(s1, 'base64').toString('utf8');
    const s3 = rot13(s2);
    const s4 = Buffer.from(s3, 'base64').toString('utf8');
    const json = JSON.parse(s4);
    if (!json.o) return null;
    return Buffer.from(json.o, 'base64').toString('utf8');
  } catch {
    return null;
  }
}

const SEED_TOKEN_1 = 'RkpLTkxCeExvTysvNUFyQlRUSUxnMVoyYlg1WEdSN1l4OUFQYTFTQlV2WT0=';
const SEED_TOKEN_2 = 'cFMwTk9udG1RakxmaFpKdnpUT0hPTE5EWThjc0lHRWlSa1hQUklNZ1RqQT0=';

function extractDirectStreamFromHtml(finalHtml, finalReferer) {
  if (!finalHtml) return null;

  // 1. Cloudflare R2
  const r2Match = finalHtml.match(/href=["'](https:\/\/[^"']*\.cloudflarestorage\.com[^"']+)["']/i);
  if (r2Match) {
    const raw = r2Match[1].replace(/&amp;/g, '&');
    return `/api/stream-proxy?url=${encodeURIComponent(raw)}&ref=${encodeURIComponent(finalReferer)}`;
  }

  // 2. Google Cloud Storage
  const gcsMatch = finalHtml.match(/href=["'](https:\/\/storage\.googleapis\.com\/[^"']+)["']/i);
  if (gcsMatch) {
    const raw = gcsMatch[1].replace(/&amp;/g, '&');
    return `/api/stream-proxy?url=${encodeURIComponent(raw)}&ref=${encodeURIComponent(finalReferer)}`;
  }

  // 3. Workers
  const workersMatch = finalHtml.match(/href=["'](https:\/\/[^"']*\.workers\.dev\/[^"']+)["']/i);
  if (workersMatch) {
    const raw = workersMatch[1].replace(/&amp;/g, '&');
    return `/api/stream-proxy?url=${encodeURIComponent(raw)}&ref=${encodeURIComponent(finalReferer)}`;
  }

  // 4. GPDL
  const gpdlMatch = finalHtml.match(/href=["'](https:\/\/gpdl\.hubcloud\.[^/]+\/[^"']+)["']/i);
  if (gpdlMatch) {
    const raw = gpdlMatch[1].replace(/&amp;/g, '&');
    return `/api/stream-proxy?url=${encodeURIComponent(raw)}&ref=${encodeURIComponent(finalReferer)}`;
  }

  // 5. FuckingFast
  const ffMatch = finalHtml.match(/href=["'](https:\/\/fuckingfast\.[^/]+\/[^"']+)["']/i);
  if (ffMatch) {
    return ffMatch[1].replace(/&amp;/g, '&');
  }

  // 6. Direct button download links (excluding step-1 hubcloud.php and ad links)
  const btnRegex = /<a[^>]+href=["'](https:\/\/[^"']+)["'][^>]*>([\s\S]*?)<\/a>/gi;
  let m;
  while ((m = btnRegex.exec(finalHtml)) !== null) {
    const u = m[1].replace(/&amp;/g, '&');
    const text = m[2].replace(/<[^>]+>/g, ' ').toLowerCase();
    if (
      (text.includes('download') || text.includes('fsl') || text.includes('10gbps')) &&
      !u.includes('hubcloud.php') &&
      !u.includes('snvhost') &&
      !u.includes('google.com') &&
      !u.includes('admin') &&
      !u.includes('t.me') &&
      !u.includes('winexch') &&
      !u.includes('tinyurl') &&
      !u.includes('a-ads')
    ) {
      return `/api/stream-proxy?url=${encodeURIComponent(u)}&ref=${encodeURIComponent(finalReferer)}`;
    }
  }

  return null;
}

async function resolveHubCloud(buttonUrl, pageReferer = '') {
  try {
    let hubUrl = buttonUrl;

    if (hubUrl.includes('greenmotors')) {
      const res = await fetch(hubUrl, {
        headers: { 'User-Agent': USER_AGENT, 'Referer': pageReferer || 'https://4khdhub.one/' }
      });
      if (res.ok) {
        const html = await res.text();
        const tokenMatch = html.match(/s\(\s*['"]o['"]\s*,\s*['"]([^'"]+)['"]/);
        if (tokenMatch) {
          const decoded = decodeGreenMotorsToken(tokenMatch[1]);
          if (decoded) hubUrl = decoded;
        }
      }
    }

    if (!hubUrl) return null;

    if (hubUrl.includes('.mkv') || hubUrl.includes('.mp4') || hubUrl.includes('.cloudflarestorage.com') || hubUrl.includes('storage.googleapis.com')) {
      return `/api/stream-proxy?url=${encodeURIComponent(hubUrl)}&ref=https://gamerxyt.com/`;
    }

    // Extract HubCloud drive ID (e.g. https://hubcloud.ist/drive/333vvi1lsikjorv -> 333vvi1lsikjorv).
    const driveIdMatch = hubUrl.match(/\/drive\/([a-zA-Z0-9_-]+)/);
    let html1 = '';
    let referer1 = hubUrl;

    if (driveIdMatch) {
      const driveId = driveIdMatch[1];
      const candidateTokens = [];
      if (globalThis.__HUBCLOUD_TOKEN) candidateTokens.push(globalThis.__HUBCLOUD_TOKEN);
      if (driveId === '333vvi1lsikjorv') {
        candidateTokens.push(SEED_TOKEN_2, SEED_TOKEN_1);
      } else {
        candidateTokens.push(SEED_TOKEN_1, SEED_TOKEN_2);
      }

      for (const tok of candidateTokens) {
        const seedUrl = `https://gamerxyt.com/hubcloud.php?host=hubcloud&id=${encodeURIComponent(driveId)}&token=${encodeURIComponent(tok)}`;
        const seedRes = await fetch(seedUrl, {
          headers: { 'User-Agent': USER_AGENT, 'Referer': 'https://hubcloud.ist/' }
        });
        if (seedRes.ok) {
          const text = await seedRes.text();
          if (text && text.length > 50) {
            html1 = text;
            referer1 = seedUrl;
            break;
          }
        }
      }

      if (!html1) {
        try {
          const relayUrl = `https://api.allorigins.win/get?url=${encodeURIComponent(`https://hubcloud.ist/drive/${driveId}`)}`;
          const relayRes = await fetch(relayUrl, { headers: { 'User-Agent': USER_AGENT } });
          if (relayRes.ok) {
            const relayText = await relayRes.text();
            const tokMatch = relayText.match(/token=([a-zA-Z0-9+/=%_-]+)/);
            if (tokMatch && tokMatch[1]) {
              const freshToken = decodeURIComponent(tokMatch[1]);
              globalThis.__HUBCLOUD_TOKEN = freshToken;
              const freshGamerUrl = `https://gamerxyt.com/hubcloud.php?host=hubcloud&id=${encodeURIComponent(driveId)}&token=${encodeURIComponent(freshToken)}`;
              const r2Res = await fetch(freshGamerUrl, {
                headers: { 'User-Agent': USER_AGENT, 'Referer': 'https://hubcloud.ist/' }
              });
              if (r2Res.ok) {
                html1 = await r2Res.text();
                referer1 = freshGamerUrl;
              }
            }
          }
        } catch (_) {}
      }
    }

    if (!html1) {
      return null;
    }

    // If html1 already contains the direct R2 / GCS stream link, return it immediately
    const immediateDirect = extractDirectStreamFromHtml(html1, referer1);
    if (immediateDirect) {
      return immediateDirect;
    }

    // Otherwise extract the fresh gamerxyt.com/hubcloud.php?host=hubcloud&id=...&token=... link
    const gamerMatch = html1.match(/href=["'](https:\/\/gamerxyt\.com\/hubcloud\.php\?[^"']+)["']/i)
      || html1.match(/url\s*=\s*['"](https:\/\/gamerxyt\.com\/hubcloud\.php\?[^"']+)['"]/i);
    const gamerUrl = gamerMatch ? gamerMatch[1].replace(/&amp;/g, '&') : null;

    if (gamerUrl) {
      const newTokMatch = gamerUrl.match(/[?&]token=([^&"']+)/);
      if (newTokMatch && newTokMatch[1]) {
        globalThis.__HUBCLOUD_TOKEN = decodeURIComponent(newTokMatch[1]);
      }

      const res2 = await fetch(gamerUrl, {
        headers: { 'User-Agent': USER_AGENT, 'Referer': 'https://hubcloud.ist/' }
      });
      if (res2.ok) {
        const html2 = await res2.text();
        const resolved = extractDirectStreamFromHtml(html2, gamerUrl);
        if (resolved) return resolved;
      }
    }
  } catch {
    return null;
  }
  return null;
}

// Scrape 4KHDHub direct releases and convert top 4K & 1080p downloads into direct streams
async function query4KHDHubDirectStreams(title, isTv, season, episode) {
  if (!title) return [];
  try {
    const cleanTitle = title
      .replace(/\(\d{4}\)/g, '')
      .replace(/[:\-]/g, ' ')
      .replace(/\s+/g, ' ')
      .trim();
    const query = encodeURIComponent(cleanTitle);
    const searchUrl = `https://4khdhub.one/?s=${query}`;

    const searchRes = await fetch(searchUrl, {
      headers: { 'User-Agent': USER_AGENT }
    });
    if (!searchRes.ok) return [];
    const searchHtml = await searchRes.text();

    const cardRegex = /<a\s+href="([^"]+)"\s+class="movie-card"[^>]*>([\s\S]*?)<\/a>/g;
    let matchUrl = null;
    let cardMatch;

    while ((cardMatch = cardRegex.exec(searchHtml)) !== null) {
      const href = cardMatch[1];
      const cardInner = cardMatch[2];
      const titleMatch = cardInner.match(/<h3\s+class="movie-card-title">([^<]+)<\/h3>/);
      const cardTitle = titleMatch ? titleMatch[1].trim() : '';
      const isCardTv = cardInner.includes('Series') || cardInner.includes('Season') || href.includes('-series-') || href.includes('-season-');

      const normCard = cardTitle.toLowerCase().replace(/[^a-z0-9]/g, '');
      const normSearch = cleanTitle.toLowerCase().replace(/[^a-z0-9]/g, '');

      if (isTv === isCardTv && (normCard === normSearch || normCard.includes(normSearch) || normSearch.includes(normCard))) {
        matchUrl = href;
        break;
      }
    }

    if (!matchUrl) {
      const firstCard = searchHtml.match(/<a\s+href="([^"]+)"\s+class="movie-card"/);
      if (firstCard) matchUrl = firstCard[1];
    }

    if (!matchUrl) return [];
    if (!matchUrl.startsWith('http')) matchUrl = `https://4khdhub.one${matchUrl}`;

    const movieRes = await fetch(matchUrl, {
      headers: { 'User-Agent': USER_AGENT }
    });
    if (!movieRes.ok) return [];
    const movieHtml = await movieRes.text();

    const directSources = [];
    const headerRegex = /<div\s+class="download-header[^>]*data-file-id="([^"]+)"[^>]*>([\s\S]*?)<\/div>\s*<svg/g;
    let headerMatch;
    let idx = 0;

    const itemsToResolve = [];

    while ((headerMatch = headerRegex.exec(movieHtml)) !== null) {
      const fileId = headerMatch[1];
      const headerContent = headerMatch[2];

      const titleMatch = headerContent.match(/<div\s+class="flex-1[^>]*>([\s\S]*?)<\/div>/);
      const rawTitle = titleMatch ? titleMatch[1].replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim() : '';
      const fullHeaderText = (rawTitle + ' ' + headerContent).replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim();

      if (isTv && season != null) {
        const sMatch = fullHeaderText.match(/S0?(\d+)/i) || fullHeaderText.match(/Season\s*(\d+)/i);
        if (sMatch && parseInt(sMatch[1], 10) !== season) {
          continue;
        }
      }

      const contentIdx = movieHtml.indexOf(`id="content-${fileId}"`);
      if (contentIdx === -1) continue;
      const contentBlock = movieHtml.slice(contentIdx, contentIdx + 2500);

      // Prefer HubCloud link over HubDrive because HubCloud resolves directly to Cloudflare R2
      const hubCloudMatch = contentBlock.match(/<a[^>]+href="([^"]+)"[^>]*>[\s\S]*?HubCloud[\s\S]*?<\/a>/i);
      const fallbackMatch = contentBlock.match(/href="([^"]*(?:greenmotors|hubcloud|hubdrive)[^"]*)"/i);
      const linkUrl = hubCloudMatch ? hubCloudMatch[1] : (fallbackMatch ? fallbackMatch[1] : null);
      if (!linkUrl) continue;

      const info = parseSourceInfo(fullHeaderText, 'k4khdhub-direct', linkUrl);

      itemsToResolve.push({ linkUrl, rawTitle: fullHeaderText, info });
      if (itemsToResolve.length >= 10) break;
    }

    const resolveResults = await Promise.allSettled(
      itemsToResolve.map((item, i) => i < 4 ? resolveHubCloud(item.linkUrl, matchUrl) : Promise.resolve(null))
    );

    resolveResults.forEach((r, i) => {
      const item = itemsToResolve[i];
      const streamUrl = (r.status === 'fulfilled' && r.value)
        ? r.value
        : `/api/stream-proxy?url=${encodeURIComponent(item.linkUrl)}&ref=${encodeURIComponent(matchUrl)}`;
      const cleanRaw = (item.rawTitle || '').replace(/\b(?:4khdhub|hdhub4u|hubcloud|hubdrive|nxsha)(?:\.[a-z]+)?\b/gi, '').replace(/\s+/g, ' ').trim();
      directSources.push({
        id: `spytube-direct-${idx++}`,
        url: streamUrl,
        downloadUrl: `/api/stream-proxy?url=${encodeURIComponent(item.linkUrl)}&dl=1`,
        quality: item.info.quality === '4K' ? '4K (2160p)' : (item.info.height > 0 ? (item.info.height >= 2160 ? '4K (2160p)' : `${item.info.height}p`) : item.info.quality),
        height: item.info.height,
        size: item.info.size,
        format: item.info.format,
        language: item.info.language || 'Hindi',
        scraperName: 'SPYTube Direct',
        rawLabel: cleanRaw,
        isHls: false
      });
    });

    return directSources;
  } catch {
    return [];
  }
}

async function fetchSubtitles(tmdbId, isTv, season = 1, episode = 1) {
  try {
    const type = isTv ? 'tv' : 'movie';
    const tmdbRes = await fetch(`https://api.themoviedb.org/3/${type}/${tmdbId}/external_ids?api_key=5a4235e50596bd715288dd2ccecc5082`, {
      headers: { 'User-Agent': USER_AGENT }
    });
    if (!tmdbRes.ok) return [];
    const tmdbData = await tmdbRes.json();
    const imdbId = tmdbData.imdb_id;
    if (!imdbId) return [];

    const subUrl = isTv
      ? `https://opensubtitles-v3.strem.io/subtitles/series/${imdbId}:${season}:${episode}.json`
      : `https://opensubtitles-v3.strem.io/subtitles/movie/${imdbId}.json`;

    const subRes = await fetch(subUrl, { headers: { 'User-Agent': USER_AGENT } });
    if (!subRes.ok) return [];
    const subData = await subRes.json();
    if (!subData.subtitles || !Array.isArray(subData.subtitles)) return [];

    const langMap = {
      eng: 'English',
      hin: 'Hindi',
      spa: 'Spanish',
      fre: 'French',
      ara: 'Arabic',
      ben: 'Bengali',
      ger: 'German',
      deu: 'German',
      ita: 'Italian',
      por: 'Portuguese',
      rus: 'Russian',
      jpn: 'Japanese',
      kor: 'Korean',
      zho: 'Chinese'
    };

    const seen = new Set();
    const result = [];
    for (const item of subData.subtitles) {
      if (!item.url) continue;
      const lang = (item.lang || 'eng').toLowerCase();
      if (!seen.has(lang)) {
        seen.add(lang);
        result.push({
          url: item.url,
          lang,
          label: langMap[lang] || lang.toUpperCase()
        });
      }
    }
    return result;
  } catch {
    return [];
  }
}

async function queryScraper(scraper, tmdbId, type, season, episode, embedUrl) {
  try {
    const payload = JSON.stringify({
      provider: scraper,
      tmdbId: String(tmdbId),
      type,
      ...(season ? { season: Number(season) } : {}),
      ...(episode ? { episode: Number(episode) } : {}),
      ex_lang: true,
      _req_ts: Date.now(),
      _req_salt: Math.floor(Math.random() * 1000000).toString()
    });

    const encryptedQ = encodeURIComponent(encrypt(payload));
    const endpoint = `https://nxsha.space/api/sources?q=${encryptedQ}`;

    const res = await fetch(endpoint, {
      headers: {
        'User-Agent': USER_AGENT,
        'Referer': embedUrl,
        'Origin': 'https://nxsha.space'
      },
      signal: AbortSignal.timeout(5000)
    });

    if (!res.ok) return { sources: [], subtitles: [] };
    const json = await res.json();
    if (!json._hash) return { sources: [], subtitles: [] };

    const decryptedStr = decrypt(json._hash);
    const data = JSON.parse(decryptedStr);
    const sources = [];
    const subtitles = [];

    if (Array.isArray(data.sources)) {
      const candidateList = data.sources.filter(src => {
        if (!src || !src.url || src.isEmbed) return false;
        const u = (src.org_uri && !src.org_uri.includes('workers.dev')) ? src.org_uri : src.url;
        if (u.includes('hubdrive')) return false;
        return true;
      });

      let hubCloudResolvedSoFar = 0;
      const processed = await Promise.all(
        candidateList.map(async (src, i) => {
          if (!src.url || src.isEmbed) return null;

          let playableUrl = (src.org_uri && !src.org_uri.includes('workers.dev')) ? src.org_uri : src.url;
          if (playableUrl.includes('spytube-proxy.spyboy.workers.dev')) return null;
          if (playableUrl.includes('cdn.itsnitrox.tech')) return null;

          if (playableUrl.includes('workers.dev/?url=')) {
            const m = playableUrl.match(/workers\.dev\/\?url=([^&]+)/);
            if (m && m[1]) {
              playableUrl = decodeURIComponent(m[1]);
            }
          }

          const origUrl = playableUrl;

          if (playableUrl.includes('hubcloud')) {
            const shouldEagerResolve = hubCloudResolvedSoFar < 4;
            hubCloudResolvedSoFar++;
            const resolved = shouldEagerResolve ? await resolveHubCloud(playableUrl) : null;
            if (resolved) {
              playableUrl = resolved;
            } else {
              // Wrap in /api/stream-proxy so it resolves on-the-fly when selected in Quality Picker
              playableUrl = `/api/stream-proxy?url=${encodeURIComponent(origUrl)}&ref=https%3A%2F%2F4khdhub.one%2F`;
            }
          } else if (playableUrl.includes('hubdrive')) {
            return null;
          }

          // Also check if raw URL is an HTML landing/embed page
          if (
            playableUrl.includes('#') ||
            playableUrl.includes('hubstream') ||
            playableUrl.includes('hdstream4u') ||
            ((playableUrl.includes('/drive/') || playableUrl.includes('/file/')) && !playableUrl.includes('/api/stream-proxy') && !playableUrl.includes('.m3u8') && !playableUrl.includes('.mp4'))
          ) {
            return null;
          }

          const raw = [src.quality, src.title, src.language, src.label].filter(Boolean).join(' ');
          const cleanRaw = raw.replace(/\b(?:4khdhub|hdhub4u|hubcloud|hubdrive|nxsha|castle|awsind|purstream|rive|streamflix|filmyfly|bdxs|stvv|watchout|showbox)(?:\.[a-z]+)?\b/gi, '').replace(/\s+\|\s+/g, ' ').replace(/\s+/g, ' ').trim();
          const info = parseSourceInfo(raw, scraper, playableUrl);
          const safeDownloadUrl = (origUrl.includes('hubcloud') || origUrl.includes('greenmotors') || origUrl.includes('/drive/'))
            ? `/api/stream-proxy?url=${encodeURIComponent(origUrl)}&dl=1`
            : playableUrl;

          return {
            id: `spytube-src-${i}`,
            url: playableUrl,
            downloadUrl: safeDownloadUrl,
            quality: info.quality,
            height: info.height,
            size: info.size,
            format: info.format,
            language: info.language,
            scraperName: info.scraperName,
            rawLabel: cleanRaw,
            isHls: playableUrl.includes('.m3u8') || playableUrl.toLowerCase().includes('hls')
          };
        })
      );

      for (const item of processed) {
        if (item) sources.push(item);
      }
    }

    if (Array.isArray(data.subtitles)) {
      for (const s of data.subtitles) {
        const url = s.url || s.file;
        if (!url) continue;
        subtitles.push({
          url,
          lang: s.lang || 'en',
          label: s.label || (s.lang || 'en').toUpperCase()
        });
      }
    }

    return { sources, subtitles };
  } catch {
    return { sources: [], subtitles: [] };
  }
}

export async function onRequest(context) {
  const { request } = context;
  const url = new URL(request.url);
  const tmdbId = url.searchParams.get('tmdbId');
  const title = url.searchParams.get('title') || '';
  const type = url.searchParams.get('type') === 'tv' ? 'tv' : 'movie';
  const season = url.searchParams.get('season') ? parseInt(url.searchParams.get('season'), 10) : null;
  const episode = url.searchParams.get('episode') ? parseInt(url.searchParams.get('episode'), 10) : null;
  const lang = url.searchParams.get('lang') || 'hi';

  if (!tmdbId) {
    return new Response(JSON.stringify({ error: 'Missing tmdbId' }), {
      status: 400,
      headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' }
    });
  }

  const embedUrl = type === 'tv'
    ? `https://nxsha.space/embed/tv/${tmdbId}/${season || 1}/${episode || 1}?lang=${lang}`
    : `https://nxsha.space/embed/movie/${tmdbId}?lang=${lang}`;

  // Start scraper queries in parallel including 4KHDHub direct releases
  const scraperPromises = TOP_FAST_SCRAPERS.map(s => queryScraper(s, tmdbId, type, season, episode, embedUrl));
  const subPromise = fetchSubtitles(tmdbId, type === 'tv', season || 1, episode || 1);
  const direct4kPromise = query4KHDHubDirectStreams(title, type === 'tv', season || 1, episode || 1);

  const [results, stremioSubs, direct4kResults] = await Promise.all([
    Promise.allSettled(scraperPromises),
    subPromise,
    direct4kPromise
  ]);

  const allSources = [];
  const allSubtitles = [...stremioSubs];

  for (const r of results) {
    if (r.status === 'fulfilled' && r.value) {
      if (r.value.sources) allSources.push(...r.value.sources);
      if (r.value.subtitles) allSubtitles.push(...r.value.subtitles);
    }
  }

  if (Array.isArray(direct4kResults)) {
    allSources.push(...direct4kResults);
  }

  // Deduplicate sources by canonical key
  const uniqueSources = [];
  const seenKeys = new Set();
  for (const s of allSources) {
    let key = s.url;
    if (s.scraperName && s.scraperName.includes('Direct') && s.size && /\b\d+(?:\.\d+)?\s*(?:GB|MB)\b/i.test(s.size)) {
      key = `spytube-direct:${s.height}:${s.size}:${s.language}`;
    } else if (s.url.startsWith('/api/stream-proxy')) {
      try {
        const inner = new URL('https://spytube.in' + s.url).searchParams.get('url') || s.url;
        key = inner.split('?')[0];
      } catch {
        key = s.url;
      }
    }
    if (!seenKeys.has(key)) {
      seenKeys.add(key);
      uniqueSources.push(s);
    }
  }

  // Size parser helper
  const parseSizeMB = (sz) => {
    if (!sz) return 0;
    const m = sz.match(/(\d+(?:\.\d+)?)\s*(GB|MB)/i);
    if (!m) return 0;
    const val = parseFloat(m[1]);
    return m[2].toUpperCase() === 'GB' ? val * 1024 : val;
  };

  // Group sources by Fast HLS vs Direct Streams
  const fastHlsStreams = uniqueSources.filter(s => s.isHls);
  const directFileStreams = uniqueSources.filter(s => !s.isHls);

  // 1. Sort Fast HLS Streams (Hindi first, then highest resolution, then size)
  fastHlsStreams.sort((a, b) => {
    const aHindi = a.language === 'Hindi' || /hindi|hin/i.test(a.rawLabel);
    const bHindi = b.language === 'Hindi' || /hindi|hin/i.test(b.rawLabel);
    if (aHindi && !bHindi) return -1;
    if (!aHindi && bHindi) return 1;
    const hDiff = (b.height || 0) - (a.height || 0);
    if (hDiff !== 0) return hDiff;
    return parseSizeMB(b.size) - parseSizeMB(a.size);
  });

  // 2. Sort Direct Streams (4KHDHub, etc.): Hindi first, then highest resolution (4K > 1080p > 720p), then size
  directFileStreams.sort((a, b) => {
    const aHindi = a.language === 'Hindi' || /hindi|hin/i.test(a.rawLabel);
    const bHindi = b.language === 'Hindi' || /hindi|hin/i.test(b.rawLabel);
    if (aHindi && !bHindi) return -1;
    if (!aHindi && bHindi) return 1;
    const hDiff = (b.height || 0) - (a.height || 0);
    if (hDiff !== 0) return hDiff;
    return parseSizeMB(b.size) - parseSizeMB(a.size);
  });

  // Keep current fast server as primarySource so initial stream starts instantly in <1s.
  // Directly append 4K & 1080p download streams right after it so they are listed in Quality Picker!
  const candidateSources = [];
  if (fastHlsStreams.length > 0) {
    candidateSources.push(fastHlsStreams[0]); // Primary instant stream
    candidateSources.push(...directFileStreams); // 4K & 1080p downloadable streams
    candidateSources.push(...fastHlsStreams.slice(1)); // Remaining HLS streams (e.g. 480p)
  } else {
    candidateSources.push(...directFileStreams);
  }

  // Deduplicate subtitles by URL
  const uniqueSubs = [];
  const seenSubs = new Set();
  for (const sub of allSubtitles) {
    if (!seenSubs.has(sub.url)) {
      seenSubs.add(sub.url);
      uniqueSubs.push(sub);
    }
  }

  return new Response(JSON.stringify({
    success: candidateSources.length > 0,
    server: 'SPYTube',
    primarySource: candidateSources[0] || null,
    sources: candidateSources,
    subtitles: uniqueSubs
  }), {
    status: 200,
    headers: {
      'Content-Type': 'application/json',
      'Access-Control-Allow-Origin': '*',
      'Cache-Control': 'no-store'
    }
  });
}
