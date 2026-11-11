import crypto from 'node:crypto';

const DEFAULT_KEY = '38c8cd65d781936f4b9fe1fd985234fd7335699855051abf76ea3493bcfc0120';
const USER_AGENT = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';

const TOP_FAST_SCRAPERS = [
  'k4khdhub',
  'moviesdrive',
  'hdhub4u-direct',
  'castle',
  'nitro',
  'watchout',
  'mahalala',
  'streamflix'
];

function getActiveKey() {
  return globalThis.__NXSHA_KEY || DEFAULT_KEY;
}

async function refreshNxShaKey() {
  try {
    const res = await fetch('https://nxsha.space/embed/movie/533535', {
      headers: { 'User-Agent': USER_AGENT },
      signal: AbortSignal.timeout(4000)
    });
    if (!res.ok) return getActiveKey();
    const html = await res.text();
    const scripts = [...html.matchAll(/src="(\/_next\/static\/chunks\/[^"]+\.js)"/g)].map(m => m[1]);
    const subChunkSet = new Set();

    await Promise.all(scripts.map(async s => {
      try {
        const cRes = await fetch('https://nxsha.space' + s, {
          headers: { 'User-Agent': USER_AGENT },
          signal: AbortSignal.timeout(3500)
        });
        if (!cRes.ok) return;
        const code = await cRes.text();
        if (code.includes('Salted__')) {
          const km = code.match(/["']([0-9a-f]{64})["']/i);
          if (km && km[1]) globalThis.__NXSHA_KEY = km[1];
        }
        for (const m of code.matchAll(/["']([0-9a-z_-]{8,}\.js)["']/gi)) {
          subChunkSet.add('/_next/static/chunks/' + m[1]);
        }
      } catch (_) {}
    }));

    if (globalThis.__NXSHA_KEY && globalThis.__NXSHA_KEY !== DEFAULT_KEY) {
      return globalThis.__NXSHA_KEY;
    }

    await Promise.all([...subChunkSet].map(async sc => {
      try {
        const scRes = await fetch('https://nxsha.space' + sc, {
          headers: { 'User-Agent': USER_AGENT },
          signal: AbortSignal.timeout(3500)
        });
        if (!scRes.ok) return;
        const scCode = await scRes.text();
        if (scCode.includes('Salted__')) {
          const km = scCode.match(/["']([0-9a-f]{64})["']/i);
          if (km && km[1]) globalThis.__NXSHA_KEY = km[1];
        }
      } catch (_) {}
    }));
  } catch (_) {}
  return getActiveKey();
}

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

function encrypt(plainText, keyStr = getActiveKey()) {
  const salt = crypto.randomBytes(8);
  const { key, iv } = evpBytesToKey(Buffer.from(keyStr, 'utf8'), salt, 32, 16);
  const cipher = crypto.createCipheriv('aes-256-cbc', key, iv);
  const encrypted = Buffer.concat([cipher.update(plainText, 'utf8'), cipher.final()]);
  const prefix = Buffer.from('Salted__', 'utf8');
  const full = Buffer.concat([prefix, salt, encrypted]);
  return full.toString('base64');
}

function decrypt(base64Str, keyStr = getActiveKey()) {
  let b64 = base64Str.replace(/-/g, '+').replace(/_/g, '/');
  while (b64.length % 4 !== 0) b64 += '=';
  const full = Buffer.from(b64, 'base64');
  const salt = full.subarray(8, 16);
  const ciphertext = full.subarray(16);
  const { key, iv } = evpBytesToKey(Buffer.from(keyStr, 'utf8'), salt, 32, 16);
  const decipher = crypto.createDecipheriv('aes-256-cbc', key, iv);
  return Buffer.concat([decipher.update(ciphertext), decipher.final()]).toString('utf8');
}

function parseSourceInfo(rawLabel, scraper, url = '') {
  const cleanRaw = (rawLabel || '')
    .replace(/4k[\-_]?hdhub(?:\.[a-z]+)?/gi, '')
    .replace(/k4khdhub(?:[\-_]?direct)?/gi, '')
    .replace(/moviesdrive/gi, '');
  const qLower = cleanRaw.toLowerCase();
  const urlLower = (url || '').toLowerCase();

  let quality = 'Auto';
  let height = 0;

  if (qLower.includes('2160') || /\b4k\b/.test(qLower)) {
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
  } else if (qLower.includes('uhd')) {
    quality = '4K (2160p)';
    height = 2160;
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

  // Extract size (e.g. 41.84 GB, 850MB, 2.4 GB); take the last bracketed size if multiple exist
  const allSizes = [...cleanRaw.matchAll(/(\d+(?:\.\d+)?\s*(?:GB|MB|gb|mb))/g)];
  const size = allSizes.length > 0
    ? allSizes[allSizes.length - 1][1].toUpperCase().replace(/\s+/g, ' ')
    : (height >= 1080 ? 'Full HD' : (height === 720 ? '720p HD' : 'Fast HLS'));

  // Extract format tags (HDR, 10bit, HEVC, BluRay, etc.)
  const tags = [];
  if (qLower.includes('hdr') || qLower.includes('dovi') || qLower.includes('dolbyvision')) tags.push('HDR');
  if (qLower.includes('10bit') || qLower.includes('10-bit')) tags.push('10-bit');
  if (qLower.includes('hevc') || qLower.includes('x265') || qLower.includes('h.265') || qLower.includes('h265')) tags.push('HEVC');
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

  const isDirectProvider =
    scraper === 'k4khdhub' ||
    scraper === 'moviesdrive' ||
    scraper === 'k4khdhub-direct' ||
    scraper === 'hdhub4u-direct';
  const scraperName = isDirectProvider ? 'SPYTube Direct' : 'SPYTube';

  return { quality, height, size, format, language, scraperName };
}

async function resolveHubCdn(inputUrl) {
  try {
    const res = await fetch(inputUrl, {
      headers: { 'User-Agent': USER_AGENT },
      signal: AbortSignal.timeout(4500)
    });
    if (!res.ok) return null;
    const html = await res.text();
    const rMatch = html.match(/[?&]r=([A-Za-z0-9+/=_-]+)/);
    if (rMatch && rMatch[1]) {
      const decoded = Buffer.from(rMatch[1], 'base64').toString('utf8');
      const linkMatch = decoded.match(/[?&]link=([^&"'\s]+)/);
      if (linkMatch && linkMatch[1]) {
        return decodeURIComponent(linkMatch[1]);
      }
    }
    return null;
  } catch {
    return null;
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

async function queryScraper(scraper, tmdbId, type, season, episode, embedUrl, isRetry = false) {
  try {
    const activeKey = getActiveKey();
    const payload = JSON.stringify({
      provider: scraper,
      tmdbId: String(tmdbId),
      type,
      ...(season ? { season: Number(season) } : {}),
      ...(episode ? { episode: Number(episode) } : {}),
      ex_lang: true,
      _req_ts: Date.now(),
      _req_salt: Math.random().toString(36).substring(2, 12)
    });

    const encryptedQ = encodeURIComponent(encrypt(payload, activeKey));
    const endpoint = `https://nxsha.space/api/sources?q=${encryptedQ}`;

    const res = await fetch(endpoint, {
      headers: {
        'User-Agent': USER_AGENT,
        'Referer': embedUrl,
        'Origin': 'https://nxsha.space'
      },
      signal: AbortSignal.timeout(7000)
    });

    if (!res.ok) {
      if ((res.status === 400 || res.status === 403) && !isRetry) {
        await refreshNxShaKey();
        return queryScraper(scraper, tmdbId, type, season, episode, embedUrl, true);
      }
      return { sources: [], subtitles: [] };
    }
    const text = await res.text();
    if (!text.startsWith('{')) return { sources: [], subtitles: [] };
    const json = JSON.parse(text);
    if (!json._hash) return { sources: [], subtitles: [] };

    const decryptedStr = decrypt(json._hash, activeKey);
    const data = JSON.parse(decryptedStr);
    const sources = [];
    const subtitles = [];

    if (Array.isArray(data.sources)) {
      const candidateList = data.sources.filter(src => {
        if (!src || !src.url || src.isEmbed) return false;
        const u = (src.org_uri && !src.org_uri.includes('workers.dev')) ? src.org_uri : src.url;
        if (
          u.includes('hubdrive') ||
          u.includes('pixel.hubcloud') ||
          u.includes('negn6f') ||
          u.includes('hubcloud.pw/drive/') ||
          u.includes('hubcloud.ist/drive/')
        ) {
          return false;
        }
        return true;
      });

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

          if (playableUrl.includes('hubcdn.')) {
            const resolvedCdn = await resolveHubCdn(playableUrl);
            if (!resolvedCdn) return null;
            playableUrl = resolvedCdn;
          }

          // Skip HTML landing/embed pages
          if (
            playableUrl.includes('#') ||
            playableUrl.includes('hubstream') ||
            playableUrl.includes('hdstream4u') ||
            playableUrl.includes('pixeldrain.dev/u/') ||
            ((playableUrl.includes('/drive/') || playableUrl.includes('/file/')) &&
              !playableUrl.includes('pixeldrain.dev/api/file/') &&
              !playableUrl.includes('/api/stream-proxy') &&
              !playableUrl.includes('.m3u8') &&
              !playableUrl.includes('.mp4'))
          ) {
            return null;
          }

          const raw = [src.quality, src.title, src.language, src.label].filter(Boolean).join(' ');
          const cleanRaw = raw
            .replace(/\b(?:4khdhub|k4khdhub|hdhub4u|hubcloud|hubdrive|hubcdn|moviesdrive|zipdisk|fsl|pixel|nxsha|castle|awsind|purstream|rive|streamflix|filmyfly|bdxs|stvv|watchout|showbox|mahalala)(?:\.[a-z]+)?\b/gi, '')
            .replace(/\[NX\]/gi, '')
            .replace(/\s+\|\s+/g, ' ')
            .replace(/\s+/g, ' ')
            .trim();
          const info = parseSourceInfo(raw, scraper, playableUrl);

          const isDirectFile =
            playableUrl.includes('cloudflarestorage.com') ||
            playableUrl.includes('video-downloads.googleusercontent.com') ||
            playableUrl.includes('storage.googleapis.com') ||
            (playableUrl.includes('.workers.dev/') && !playableUrl.includes('catflix.nxstreamhub.workers.dev'));

          const finalStreamUrl = isDirectFile
            ? `/api/stream-proxy?url=${encodeURIComponent(playableUrl)}&ref=https%3A%2F%2Fnxsha.space%2F`
            : playableUrl;
          const safeDownloadUrl = playableUrl;

          const isHlsStream =
            !isDirectFile &&
            (playableUrl.includes('.m3u8') ||
              playableUrl.toLowerCase().includes('hls') ||
              playableUrl.includes('catflix.nxstreamhub.workers.dev') ||
              playableUrl.includes('getm3u8'));

          return {
            id: `spytube-src-${scraper}-${i}`,
            url: finalStreamUrl,
            downloadUrl: safeDownloadUrl,
            quality: info.quality,
            height: info.height,
            size: info.size,
            format: info.format,
            language: info.language,
            scraperName: isDirectFile ? 'SPYTube Direct' : info.scraperName,
            rawLabel: cleanRaw,
            isHls: isHlsStream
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

  const scraperPromises = TOP_FAST_SCRAPERS.map(s => queryScraper(s, tmdbId, type, season, episode, embedUrl));
  const subPromise = fetchSubtitles(tmdbId, type === 'tv', season || 1, episode || 1);

  const [results, stremioSubs] = await Promise.all([
    Promise.allSettled(scraperPromises),
    subPromise
  ]);

  const allSources = [];
  const allSubtitles = [...stremioSubs];

  for (const r of results) {
    if (r.status === 'fulfilled' && r.value) {
      if (r.value.sources) allSources.push(...r.value.sources);
      if (r.value.subtitles) allSubtitles.push(...r.value.subtitles);
    }
  }

  // Prefer Cloudflare R2 and Google Video Downloads before Workers prior to deduplication
  allSources.sort((a, b) => {
    const aFast = /cloudflarestorage|googleusercontent/i.test(a.downloadUrl || a.url);
    const bFast = /cloudflarestorage|googleusercontent/i.test(b.downloadUrl || b.url);
    if (aFast && !bFast) return -1;
    if (!aFast && bFast) return 1;
    return 0;
  });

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

  // 2. Sort Direct Streams (4K > 1080p > 720p): Hindi first, then Cloudflare R2 / Google Direct preferred over Workers, then highest resolution, then size
  directFileStreams.sort((a, b) => {
    const aHindi = a.language === 'Hindi' || /hindi|hin/i.test(a.rawLabel);
    const bHindi = b.language === 'Hindi' || /hindi|hin/i.test(b.rawLabel);
    if (aHindi && !bHindi) return -1;
    if (!aHindi && bHindi) return 1;
    const hDiff = (b.height || 0) - (a.height || 0);
    if (hDiff !== 0) return hDiff;
    const aFastEdge = /cloudflarestorage|googleusercontent/i.test(a.downloadUrl || a.url);
    const bFastEdge = /cloudflarestorage|googleusercontent/i.test(b.downloadUrl || b.url);
    if (aFastEdge && !bFastEdge) return -1;
    if (!aFastEdge && bFastEdge) return 1;
    return parseSizeMB(b.size) - parseSizeMB(a.size);
  });

  // Keep current fast server as primarySource so initial stream starts instantly in <1s.
  // Directly append 4K & 1080p download streams right after it so they are listed in Quality Picker!
  const candidateSources = [];
  if (fastHlsStreams.length > 0) {
    candidateSources.push(fastHlsStreams[0]); // Primary instant stream
    candidateSources.push(...directFileStreams); // 4K & 1080p downloadable streams
    candidateSources.push(...fastHlsStreams.slice(1)); // Remaining HLS streams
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
