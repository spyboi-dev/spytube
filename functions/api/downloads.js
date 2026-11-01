import crypto from 'node:crypto';

const KEY = 'f4488ab4da401203d23baa129fc546153898162524635d6776826d0c867ccaa3';
const USER_AGENT = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';

const DOWNLOAD_SCRAPERS = [
  'k4khdhub-direct',
  'hdhub4u-direct',
  'castle',
  'purstream',
  'awsind',
  'filmyfly-direct'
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

function parseDownloadInfo(rawQuality, scraper) {
  const qLower = (rawQuality || '').toLowerCase();

  let quality = 'HD';
  let height = 720;
  if (qLower.includes('2160') || qLower.includes('4k')) {
    quality = '4K (2160p)';
    height = 2160;
  } else if (qLower.includes('1440') || qLower.includes('2k')) {
    quality = '1440p';
    height = 1440;
  } else if (qLower.includes('1080') || qLower.includes('fhd')) {
    quality = '1080p FHD';
    height = 1080;
  } else if (qLower.includes('720') || (qLower.includes('hd') && !qLower.includes('hdhub'))) {
    quality = '720p HD';
    height = 720;
  } else if (qLower.includes('480') || qLower.includes('sd')) {
    quality = '480p SD';
    height = 480;
  }

  const sizeMatch = rawQuality.match(/(\d+(?:\.\d+)?\s*(?:GB|MB|gb|mb))/);
  const size = sizeMatch ? sizeMatch[1].toUpperCase() : 'Direct Video';

  const tags = [];
  if (qLower.includes('hdr')) tags.push('HDR');
  if (qLower.includes('10bit') || qLower.includes('10-bit')) tags.push('10-bit');
  if (qLower.includes('hevc') || qLower.includes('x265') || qLower.includes('h.265')) tags.push('HEVC');
  if (qLower.includes('bluray') || qLower.includes('blu-ray')) tags.push('BluRay');
  if (qLower.includes('web-dl') || qLower.includes('webrip')) tags.push('WEB-DL');

  let language = 'Hindi';
  if (qLower.includes('hindi') || qLower.includes('hin') || qLower.includes('हिन्दी')) language = 'Hindi';
  else if (qLower.includes('english') || qLower.includes('eng')) language = 'English';
  else if (qLower.includes('tamil') || qLower.includes('tam')) language = 'Tamil';
  else if (qLower.includes('telugu') || qLower.includes('tel')) language = 'Telugu';

  const providerNames = {
    'k4khdhub-direct': '4KHDHub',
    'hdhub4u-direct': 'HDHub4u',
    'castle': 'Castle',
    'purstream': 'Purstream',
    'awsind': 'AWSInd',
    'filmyfly-direct': 'FilmyFly'
  };

  const format = tags.length ? tags.join(' • ') : 'Standard Quality';
  const sourceName = providerNames[scraper] || scraper;

  return { quality, height, size, format, language, sourceName };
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

async function queryDownloadScraper(scraper, tmdbId, type, season, episode, embedUrl) {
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

    if (!res.ok) return [];
    const json = await res.json();
    if (!json._hash) return [];

    const decryptedStr = decrypt(json._hash);
    const data = JSON.parse(decryptedStr);
    const downloads = [];

    if (Array.isArray(data.sources)) {
      for (let i = 0; i < data.sources.length; i++) {
        const src = data.sources[i];
        if (!src.url || src.isEmbed) continue;
        if (src.url.includes('workers.dev')) continue;
        if (src.url.includes('cdn.itsnitrox.tech')) continue;

        let downloadUrl = src.url;
        if (downloadUrl.includes('hubcloud') || downloadUrl.includes('hubdrive')) {
          const resolved = await resolveHubCloud(downloadUrl);
          if (resolved) downloadUrl = resolved;
        }

        const raw = [src.quality, src.title, src.language, src.label, scraper].filter(Boolean).join(' ');
        const info = parseDownloadInfo(raw, scraper);

        downloads.push({
          id: `${scraper}-${i}`,
          url: downloadUrl,
          quality: info.quality,
          height: info.height,
          size: info.size,
          format: info.format,
          language: info.language,
          source: info.sourceName,
          rawLabel: raw
        });
      }
    }

    return downloads;
  } catch {
    return [];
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

  const promises = DOWNLOAD_SCRAPERS.map(s => queryDownloadScraper(s, tmdbId, type, season, episode, embedUrl));
  const results = await Promise.allSettled(promises);

  const allDownloads = [];
  for (const r of results) {
    if (r.status === 'fulfilled' && Array.isArray(r.value)) {
      allDownloads.push(...r.value);
    }
  }

  // Deduplicate by URL
  const uniqueDownloads = [];
  const seenUrls = new Set();
  for (const dl of allDownloads) {
    if (!seenUrls.has(dl.url)) {
      seenUrls.add(dl.url);
      uniqueDownloads.push(dl);
    }
  }

  // Filter to Hindi sources if available
  const hindiOnly = uniqueDownloads.filter(d => d.language === 'Hindi' || /hindi|hin/i.test(d.rawLabel));
  const finalDownloads = hindiOnly.length > 0 ? hindiOnly : uniqueDownloads;

  // Sort highest quality and size first
  const parseSizeMB = (sz) => {
    if (!sz) return 0;
    const m = sz.match(/(\d+(?:\.\d+)?)\s*(GB|MB)/i);
    if (!m) return 0;
    const val = parseFloat(m[1]);
    return m[2].toUpperCase() === 'GB' ? val * 1024 : val;
  };

  finalDownloads.sort((a, b) => {
    const hDiff = (b.height || 0) - (a.height || 0);
    if (hDiff !== 0) return hDiff;
    return parseSizeMB(b.size) - parseSizeMB(a.size);
  });

  return new Response(JSON.stringify({
    success: finalDownloads.length > 0,
    downloads: finalDownloads
  }), {
    status: 200,
    headers: {
      'Content-Type': 'application/json',
      'Access-Control-Allow-Origin': '*',
      'Cache-Control': 'public, max-age=600'
    }
  });
}
