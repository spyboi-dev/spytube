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
  const qLower = (rawLabel || '').toLowerCase();
  const urlLower = (url || '').toLowerCase();

  let quality = 'Auto';
  let height = 0;

  if (qLower.includes('2160') || qLower.includes('4k')) {
    quality = '4K (2160p)';
    height = 2160;
  } else if (qLower.includes('1440') || qLower.includes('2k')) {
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

  const providerNames = {
    'k4khdhub-direct': '4KHDHub',
    'hdhub4u-direct': 'HDHub4u',
    'castle': 'Castle Zen',
    'awsind': 'AWSInd',
    'purstream': 'Purstream',
    'rive-citadel': 'Rive',
    'rive-hindicast': 'Rive Hindi',
    'streamflix': 'StreamFlix',
    'filmyfly-direct': 'FilmyFly',
    'bdxs': 'BDXS',
    'stvv': 'STVV'
  };

  const scraperName = providerNames[scraper] || scraper;

  return { quality, height, size, format, language, scraperName };
}

async function resolveHubCloud(hubUrl) {
  try {
    const res1 = await fetch(hubUrl, {
      headers: { 'User-Agent': USER_AGENT }
    });
    if (!res1.ok) return null;
    const html1 = await res1.text();
    const gamerMatch = html1.match(/href=["'](https:\/\/gamerxyt\.com\/hubcloud\.php\?[^"']+)["']/);
    if (!gamerMatch) return null;
    const gamerUrl = gamerMatch[1].replace(/&amp;/g, '&');

    const res2 = await fetch(gamerUrl, {
      headers: { 'User-Agent': USER_AGENT, 'Referer': hubUrl }
    });
    if (!res2.ok) return null;
    const html2 = await res2.text();

    const r2Match = html2.match(/href=["'](https:\/\/[^"']*\.cloudflarestorage\.com[^"']+)["']/);
    if (r2Match) {
      const raw = r2Match[1].replace(/&amp;/g, '&');
      return `/api/stream-proxy?url=${encodeURIComponent(raw)}&ref=https://gamerxyt.com/`;
    }

    const gpdlMatch = html2.match(/href=["'](https:\/\/gpdl\.hubcloud\.[^/]+\/[^"']+)["']/);
    if (gpdlMatch) {
      const raw = gpdlMatch[1].replace(/&amp;/g, '&');
      return `/api/stream-proxy?url=${encodeURIComponent(raw)}&ref=https://gamerxyt.com/`;
    }

    const ffMatch = html2.match(/href=["'](https:\/\/fuckingfast\.[^/]+\/[^"']+)["']/);
    if (ffMatch) return ffMatch[1].replace(/&amp;/g, '&');
  } catch {
    return null;
  }
  return null;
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
      }
    });

    if (!res.ok) return { sources: [], subtitles: [] };
    const json = await res.json();
    if (!json._hash) return { sources: [], subtitles: [] };

    const decryptedStr = decrypt(json._hash);
    const data = JSON.parse(decryptedStr);
    const sources = [];
    const subtitles = [];

    if (Array.isArray(data.sources)) {
      for (let i = 0; i < data.sources.length; i++) {
        const src = data.sources[i];
        if (!src.url || src.isEmbed) continue;

        let playableUrl = (src.org_uri && !src.org_uri.includes('workers.dev')) ? src.org_uri : src.url;
        if (playableUrl.includes('spytube-proxy.spyboy.workers.dev')) continue;
        if (playableUrl.includes('cdn.itsnitrox.tech')) continue;

        if (playableUrl.includes('workers.dev/?url=')) {
          const m = playableUrl.match(/workers\.dev\/\?url=([^&]+)/);
          if (m && m[1]) {
            playableUrl = decodeURIComponent(m[1]);
          }
        }

        if (playableUrl.includes('hubcloud') || playableUrl.includes('hubdrive')) {
          const resolved = await resolveHubCloud(playableUrl);
          if (resolved) {
            playableUrl = resolved;
          } else {
            // Unresolved HTML drive landing page - cannot be played in <video>! Skip for player sources
            continue;
          }
        }

        // Also check if raw URL is an HTML landing page
        if ((playableUrl.includes('/drive/') || playableUrl.includes('/file/')) && !playableUrl.includes('/api/stream-proxy') && !playableUrl.includes('.m3u8') && !playableUrl.includes('.mp4')) {
          continue;
        }

        const raw = [src.quality, src.title, src.language, src.label, scraper].filter(Boolean).join(' ');
        const info = parseSourceInfo(raw, scraper, playableUrl);

        sources.push({
          id: `${scraper}-${i}`,
          url: playableUrl,
          downloadUrl: playableUrl,
          quality: info.quality,
          height: info.height,
          size: info.size,
          format: info.format,
          language: info.language,
          scraperName: info.scraperName,
          rawLabel: raw,
          isHls: playableUrl.includes('.m3u8') || playableUrl.toLowerCase().includes('hls')
        });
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

  // Start scraper queries in parallel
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

  // Deduplicate sources by URL
  const uniqueSources = [];
  const seenUrls = new Set();
  for (const s of allSources) {
    if (!seenUrls.has(s.url)) {
      seenUrls.add(s.url);
      uniqueSources.push(s);
    }
  }

  // 1. Language Prioritization: Hindi sources first by default
  // 2. Play highest possible quality first: 4K (2160p) > 1440p > 1080p > 720p > 480p > Auto
  // 3. For same resolution: prefer larger size / bitrate, then HLS
  // Note: All high-quality sources (1080p, 4K) are retained so user can choose them in quality picker!
  const parseSizeMB = (sz) => {
    if (!sz) return 0;
    const m = sz.match(/(\d+(?:\.\d+)?)\s*(GB|MB)/i);
    if (!m) return 0;
    const val = parseFloat(m[1]);
    return m[2].toUpperCase() === 'GB' ? val * 1024 : val;
  };

  uniqueSources.sort((a, b) => {
    const aHindi = a.language === 'Hindi' || /hindi|hin/i.test(a.rawLabel);
    const bHindi = b.language === 'Hindi' || /hindi|hin/i.test(b.rawLabel);

    // Hindi ranked first
    if (aHindi && !bHindi) return -1;
    if (!aHindi && bHindi) return 1;

    // Highest resolution first
    const hDiff = (b.height || 0) - (a.height || 0);
    if (hDiff !== 0) return hDiff;

    // Highest size / bitrate first
    const sizeDiff = parseSizeMB(b.size) - parseSizeMB(a.size);
    if (sizeDiff !== 0) return sizeDiff;

    // Prefer HLS for adaptive streaming
    return (b.isHls ? 1 : 0) - (a.isHls ? 1 : 0);
  });

  const candidateSources = uniqueSources;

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
    embedUrl,
    primarySource: candidateSources[0] || null,
    sources: candidateSources,
    subtitles: uniqueSubs
  }), {
    status: 200,
    headers: {
      'Content-Type': 'application/json',
      'Access-Control-Allow-Origin': '*',
      'Cache-Control': 'public, max-age=600'
    }
  });
}
