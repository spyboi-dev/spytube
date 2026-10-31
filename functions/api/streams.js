import crypto from 'node:crypto';

const KEY = 'f4488ab4da401203d23baa129fc546153898162524635d6776826d0c867ccaa3';
const USER_AGENT = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36';

const TOP_FAST_SCRAPERS = [
  'castle',
  'rive-citadel',
  'awsind',
  'purstream',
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

function parseSourceQualityAndLang(rawQuality) {
  const qLower = (rawQuality || '').toLowerCase();
  let quality = 'Auto';
  if (qLower.includes('2160') || qLower.includes('4k')) quality = '2160p (4K)';
  else if (qLower.includes('1440') || qLower.includes('2k')) quality = '1440p';
  else if (qLower.includes('1080') || qLower.includes('fhd')) quality = '1080p';
  else if (qLower.includes('720') || (qLower.includes('hd') && !qLower.includes('hdhub'))) quality = '720p';
  else if (qLower.includes('480') || qLower.includes('sd')) quality = '480p';
  else if (qLower.includes('360')) quality = '360p';

  let language = 'Default';
  if (qLower.includes('hindi') || qLower.includes('hin') || qLower.includes('हिन्दी')) language = 'Hindi';
  else if (qLower.includes('english') || qLower.includes('eng')) language = 'English';
  else if (qLower.includes('tamil') || qLower.includes('tam')) language = 'Tamil';
  else if (qLower.includes('telugu') || qLower.includes('tel')) language = 'Telugu';
  else if (qLower.includes('bengali') || qLower.includes('ben')) language = 'Bengali';
  else if (qLower.includes('malayalam') || qLower.includes('mal')) language = 'Malayalam';
  else if (qLower.includes('kannada') || qLower.includes('kan')) language = 'Kannada';

  return { quality, language };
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
        if (src.url.includes('workers.dev')) continue;
        if (src.url.includes('cdn.itsnitrox.tech')) continue;

        const raw = [src.quality, src.title, src.language, src.label, scraper].filter(Boolean).join(' ');
        const { quality, language } = parseSourceQualityAndLang(raw);

        sources.push({
          id: `${scraper}-${i}`,
          url: src.url,
          quality,
          language,
          rawLabel: raw,
          isHls: src.url.includes('.m3u8') || src.url.toLowerCase().includes('hls')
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

  // Start scraper queries in parallel with 6s timeout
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

  // Sort sources: Hindi first, then by resolution (4K -> 1080p -> 720p -> 480p)
  uniqueSources.sort((a, b) => {
    const aHin = a.language === 'Hindi' ? 1 : 0;
    const bHin = b.language === 'Hindi' ? 1 : 0;
    if (aHin !== bHin) return bHin - aHin;

    const qOrder = { '2160p (4K)': 5, '1440p': 4, '1080p': 3, '720p': 2, '480p': 1, 'Auto': 0 };
    return (qOrder[b.quality] || 0) - (qOrder[a.quality] || 0);
  });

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
    success: uniqueSources.length > 0,
    embedUrl,
    primarySource: uniqueSources[0] || null,
    sources: uniqueSources,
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
