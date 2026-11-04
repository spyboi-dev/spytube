import crypto from 'node:crypto';

const KEY = 'f4488ab4da401203d23baa129fc546153898162524635d6776826d0c867ccaa3';
const USER_AGENT = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';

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

function parseDownloadInfo(rawText, headerContent = '') {
  // Strip out site name '4khdhub' so it doesn't trigger false 4K matches
  const clean = (rawText || '').replace(/4k[\-_]?hdhub/gi, '');
  const block = (headerContent || clean);

  // 1. Extract badges if HTML is present
  const badges = [];
  const badgeRegex = /<span\s+class="badge"[^>]*>([\s\S]*?)<\/span>/gi;
  let bMatch;
  while ((bMatch = badgeRegex.exec(block)) !== null) {
    const bText = bMatch[1].replace(/<[^>]+>/g, ' ').trim();
    if (bText && !bText.toLowerCase().includes('4khdhub')) {
      badges.push(bText);
    }
  }

  // 2. Extract size
  let size = '';
  for (const b of badges) {
    if (/\b\d+(?:\.\d+)?\s*(?:GB|MB)\b/i.test(b)) {
      size = b.toUpperCase();
      break;
    }
  }
  if (!size) {
    const sm = clean.match(/(\d+(?:\.\d+)?\s*(?:GB|MB))/i);
    if (sm) size = sm[1].toUpperCase();
  }

  // 3. Extract quality (strictly check for 4K / 2160p without false positives)
  const fullText = (clean + ' ' + badges.join(' ')).toLowerCase();
  let quality = '1080p';
  let height = 1080;
  if (fullText.includes('2160') || /\b4k\b/.test(fullText) || fullText.includes('uhd')) {
    quality = '4K';
    height = 2160;
  } else if (fullText.includes('1440') || /\b2k\b/.test(fullText)) {
    quality = '1440p';
    height = 1440;
  } else if (fullText.includes('1080') || fullText.includes('fhd')) {
    quality = '1080p';
    height = 1080;
  } else if (fullText.includes('720') || (fullText.includes('hd') && !fullText.includes('hdhub'))) {
    quality = '720p';
    height = 720;
  } else if (fullText.includes('480') || fullText.includes('sd')) {
    quality = '480p';
    height = 480;
  }

  // 4. Extract format & audio tags
  const tags = [];
  if (fullText.includes('hdr')) tags.push('HDR');
  if (fullText.includes('10bit') || fullText.includes('10-bit')) tags.push('10-bit');
  if (fullText.includes('hevc') || fullText.includes('x265') || fullText.includes('h.265') || fullText.includes('h265')) tags.push('HEVC');
  if (fullText.includes('remux')) tags.push('REMUX');
  if (fullText.includes('bluray') || fullText.includes('blu-ray')) tags.push('BluRay');
  if (fullText.includes('web-dl') || fullText.includes('webrip')) tags.push('WEB-DL');

  let language = 'Hindi + English';
  for (const b of badges) {
    if (b.toLowerCase().includes('hindi') || b.toLowerCase().includes('english') || b.toLowerCase().includes('tamil')) {
      language = b;
      break;
    }
  }
  if (!language || language === 'Hindi + English') {
    if (fullText.includes('hindi') && fullText.includes('english')) language = 'Hindi, English';
    else if (fullText.includes('hindi') || fullText.includes('hin') || fullText.includes('हिन्दी')) language = 'Hindi';
    else if (fullText.includes('english') || fullText.includes('eng')) language = 'English';
    else if (fullText.includes('tamil') || fullText.includes('tam')) language = 'Tamil';
  }

  if (language && !tags.includes(language)) {
    tags.push(language);
  }

  const format = tags.length ? tags.join(' • ') : 'BluRay • Hindi, English';
  return { quality, height, size: size || 'Fast Download', format, language, description: format, sourceName: 'SPYTube' };
}

const SEED_TOKEN_1 = 'RkpLTkxCeExvTysvNUFyQlRUSUxnMVoyYlg1WEdSN1l4OUFQYTFTQlV2WT0=';
const SEED_TOKEN_2 = 'cFMwTk9udG1RakxmaFpKdnpUT0hPTE5EWThjc0lHRWlSa1hQUklNZ1RqQT0=';

function extractRawDirectUrlFromHtml(finalHtml) {
  if (!finalHtml) return null;
  const r2Match = finalHtml.match(/href=["'](https:\/\/[^"']*\.cloudflarestorage\.com[^"']+)["']/i);
  if (r2Match) return r2Match[1].replace(/&amp;/g, '&');
  const gcsMatch = finalHtml.match(/href=["'](https:\/\/storage\.googleapis\.com\/[^"']+)["']/i);
  if (gcsMatch) return gcsMatch[1].replace(/&amp;/g, '&');
  const workersMatch = finalHtml.match(/href=["'](https:\/\/[^"']*\.workers\.dev\/[^"']+)["']/i);
  if (workersMatch) return workersMatch[1].replace(/&amp;/g, '&');
  const gpdlMatch = finalHtml.match(/href=["'](https:\/\/gpdl\.hubcloud\.[^/]+\/[^"']+)["']/i);
  if (gpdlMatch) return gpdlMatch[1].replace(/&amp;/g, '&');
  const ffMatch = finalHtml.match(/href=["'](https:\/\/fuckingfast\.[^/]+\/[^"']+)["']/i);
  if (ffMatch) return ffMatch[1].replace(/&amp;/g, '&');
  const pixelMatch = finalHtml.match(/href=["'](https:\/\/pixeldrain\.[^/]+\/u\/([a-zA-Z0-9_-]+))["']/i);
  if (pixelMatch) return `https://pixeldrain.dev/api/file/${pixelMatch[2]}`;
  return null;
}

async function resolveHubCloudRaw(inputUrl, pageReferer = 'https://4khdhub.one/') {
  try {
    if (!inputUrl) return null;
    let hubUrl = inputUrl;

    if (hubUrl.includes('greenmotors')) {
      try {
        const gmRes = await fetch(hubUrl, {
          headers: { 'User-Agent': USER_AGENT, 'Referer': pageReferer }
        });
        if (gmRes.ok) {
          const gmHtml = await gmRes.text();
          const tokenMatch = gmHtml.match(/s\(\s*['"]o['"]\s*,\s*['"]([^'"]+)['"]/);
          if (tokenMatch) {
            const decoded = decodeGreenMotorsToken(tokenMatch[1]);
            if (decoded) hubUrl = decoded;
          }
        }
      } catch (_) {}
    }

    const driveIdMatch = hubUrl.match(/\/drive\/([a-zA-Z0-9_-]+)/);
    if (!driveIdMatch) return null;

    const driveId = driveIdMatch[1];
    const candidateTokens = [];
    if (globalThis.__HUBCLOUD_TOKEN) candidateTokens.push(globalThis.__HUBCLOUD_TOKEN);
    if (driveId === '333vvi1lsikjorv') {
      candidateTokens.push(SEED_TOKEN_2, SEED_TOKEN_1);
    } else {
      candidateTokens.push(SEED_TOKEN_1, SEED_TOKEN_2);
    }

    let html1 = '';
    for (const tok of candidateTokens) {
      const seedUrl = `https://gamerxyt.com/hubcloud.php?host=hubcloud&id=${encodeURIComponent(driveId)}&token=${encodeURIComponent(tok)}`;
      const seedRes = await fetch(seedUrl, {
        headers: { 'User-Agent': USER_AGENT, 'Referer': 'https://hubcloud.ist/' }
      });
      if (seedRes.ok) {
        const text = await seedRes.text();
        if (text && text.length > 50) {
          html1 = text;
          break;
        }
      }
    }

    // Fallback if seed tokens expired after long idle period: fetch fresh token via allorigins relay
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
            }
          }
        }
      } catch (_) {}
    }

    if (!html1) return null;

    const immediate = extractRawDirectUrlFromHtml(html1);
    if (immediate) return immediate;

    const gamerMatch = html1.match(/href=["'](https:\/\/gamerxyt\.com\/hubcloud\.php\?[^"']+)["']/i)
      || html1.match(/url\s*=\s*['"](https:\/\/gamerxyt\.com\/hubcloud\.php\?[^"']+)['"]/i);
    const gamerUrl = gamerMatch ? gamerMatch[1].replace(/&amp;/g, '&') : null;
    if (!gamerUrl) return null;

    const newTokMatch = gamerUrl.match(/[?&]token=([^&"']+)/);
    if (newTokMatch && newTokMatch[1]) {
      globalThis.__HUBCLOUD_TOKEN = decodeURIComponent(newTokMatch[1]);
    }

    const res2 = await fetch(gamerUrl, {
      headers: { 'User-Agent': USER_AGENT, 'Referer': 'https://hubcloud.ist/' }
    });
    if (!res2.ok) return null;
    const html2 = await res2.text();
    return extractRawDirectUrlFromHtml(html2);
  } catch {
    return null;
  }
}

// 1. Query 4KHDHub via NxSha Encrypted Extractor API
async function query4KHDHubNxSha(tmdbId, type, season, episode, embedUrl) {
  try {
    const payload = JSON.stringify({
      provider: 'k4khdhub-direct',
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
      data.sources.forEach((src, i) => {
        if (!src.url || src.isEmbed) return;
        // Prefer HubCloud over HubDrive when both exist
        if (src.url.includes('hubdrive')) return;

        const raw = [src.quality, src.title, src.language, src.label].filter(Boolean).join(' ');
        const cleanRaw = raw.replace(/\b(?:4khdhub|hdhub4u|hubcloud|hubdrive|nxsha)(?:\.[a-z]+)?\b/gi, '').replace(/\s+\|\s+/g, ' ').replace(/\s+/g, ' ').trim();
        const info = parseDownloadInfo(raw);

        downloads.push({
          id: `spytube-dl-${i}`,
          rawHubUrl: src.url,
          pageReferer: 'https://4khdhub.one/',
          quality: info.quality,
          height: info.height,
          size: info.size,
          format: info.format,
          description: info.description,
          language: info.language,
          source: 'SPYTube',
          rawLabel: cleanRaw
        });
      });
    }

    return downloads;
  } catch {
    return [];
  }
}

// 2. Direct release scraper
async function query4KHDHubDirect(title, isTv, season, episode) {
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

    const downloads = [];
    const headerRegex = /<div\s+class="download-header[^>]*data-file-id="([^"]+)"[^>]*>([\s\S]*?)<\/div>\s*<svg/g;
    let headerMatch;
    let idx = 0;

    while ((headerMatch = headerRegex.exec(movieHtml)) !== null) {
      const fileId = headerMatch[1];
      const headerContent = headerMatch[2];

      const titleMatch = headerContent.match(/<div\s+class="flex-1[^>]*>([\s\S]*?)<\/div>/);
      const rawTitle = titleMatch ? titleMatch[1].replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim() : '';

      if (isTv && season != null) {
        const fullHeader = (rawTitle + ' ' + headerContent).replace(/<[^>]+>/g, ' ');
        const sMatch = fullHeader.match(/S0?(\d+)/i) || fullHeader.match(/Season\s*(\d+)/i);
        if (sMatch && parseInt(sMatch[1], 10) !== season) {
          continue;
        }
      }

      // Find content div for fileId
      const contentIdx = movieHtml.indexOf(`id="content-${fileId}"`);
      if (contentIdx === -1) continue;
      const contentBlock = movieHtml.slice(contentIdx, contentIdx + 2500);

      const hubCloudMatch = contentBlock.match(/<a[^>]+href="([^"]+)"[^>]*>[\s\S]*?HubCloud[\s\S]*?<\/a>/i);
      const fallbackMatch = contentBlock.match(/href="([^"]*(?:greenmotors|hubcloud|hubdrive)[^"]*)"/i);
      const linkUrl = hubCloudMatch ? hubCloudMatch[1] : (fallbackMatch ? fallbackMatch[1] : null);
      if (!linkUrl) continue;

      const info = parseDownloadInfo(rawTitle, headerContent);
      const cleanRaw = rawTitle.replace(/\b(?:4khdhub|hdhub4u|hubcloud|hubdrive|nxsha)(?:\.[a-z]+)?\b/gi, '').replace(/\s+/g, ' ').trim();
      downloads.push({
        id: `spytube-direct-${idx++}`,
        rawHubUrl: linkUrl,
        pageReferer: matchUrl,
        quality: info.quality,
        height: info.height,
        size: info.size,
        format: info.format,
        description: info.description,
        language: info.language,
        source: 'SPYTube',
        rawLabel: cleanRaw
      });
      if (downloads.length >= 12) break;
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
  const title = url.searchParams.get('title') || '';
  const type = url.searchParams.get('type') === 'tv' ? 'tv' : 'movie';
  const season = url.searchParams.get('season') ? parseInt(url.searchParams.get('season'), 10) : null;
  const episode = url.searchParams.get('episode') ? parseInt(url.searchParams.get('episode'), 10) : null;
  const lang = url.searchParams.get('lang') || 'hi';

  if (!tmdbId && !title) {
    return new Response(JSON.stringify({ error: 'Missing tmdbId or title' }), {
      status: 400,
      headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' }
    });
  }

  const embedUrl = type === 'tv'
    ? `https://nxsha.space/embed/tv/${tmdbId}/${season || 1}/${episode || 1}?lang=${lang}`
    : `https://nxsha.space/embed/movie/${tmdbId}?lang=${lang}`;

  const [nxshaResults, directResults] = await Promise.allSettled([
    query4KHDHubNxSha(tmdbId, type, season, episode, embedUrl),
    query4KHDHubDirect(title, type === 'tv', season, episode)
  ]);

  const allDownloads = [];
  if (nxshaResults.status === 'fulfilled' && Array.isArray(nxshaResults.value)) {
    allDownloads.push(...nxshaResults.value);
  }
  if (directResults.status === 'fulfilled' && Array.isArray(directResults.value)) {
    allDownloads.push(...directResults.value);
  }

  // Deduplicate by quality + size (or URL) BEFORE resolving links to save subrequests
  const uniqueDownloads = [];
  const seenKeys = new Set();

  for (const dl of allDownloads) {
    const key = (dl.size && /\b\d+(?:\.\d+)?\s*(?:GB|MB)\b/i.test(dl.size))
      ? `${dl.quality}-${dl.size}`
      : dl.rawHubUrl;
    if (!seenKeys.has(key)) {
      seenKeys.add(key);
      uniqueDownloads.push(dl);
    }
  }

  // Filter to Hindi sources if available
  const hindiOnly = uniqueDownloads.filter(d => d.language === 'Hindi' || /hindi|hin/i.test(d.rawLabel) || /hindi|hin/i.test(d.language));
  const candidateDownloads = hindiOnly.length > 0 ? hindiOnly : uniqueDownloads;

  // Sort highest quality and size first (4K > 1080p > 720p > 480p)
  const parseSizeMB = (sz) => {
    if (!sz) return 0;
    const m = sz.match(/(\d+(?:\.\d+)?)\s*(GB|MB)/i);
    if (!m) return 0;
    const val = parseFloat(m[1]);
    return m[2].toUpperCase() === 'GB' ? val * 1024 : val;
  };

  candidateDownloads.sort((a, b) => {
    const hDiff = (b.height || 0) - (a.height || 0);
    if (hDiff !== 0) return hDiff;
    return parseSizeMB(b.size) - parseSizeMB(a.size);
  });

  // Resolve direct file links in parallel for unique candidates
  const finalDownloads = await Promise.all(
    candidateDownloads.map(async (dl, idx) => {
      // Eagerly resolve up to 12 links; any remaining are resolved on-demand by /api/stream-proxy
      const rawDirect = idx < 12 ? await resolveHubCloudRaw(dl.rawHubUrl, dl.pageReferer) : null;
      const streamUrl = rawDirect
        ? `/api/stream-proxy?url=${encodeURIComponent(rawDirect)}&ref=https%3A%2F%2Fgamerxyt.com%2F`
        : `/api/stream-proxy?url=${encodeURIComponent(dl.rawHubUrl)}&ref=${encodeURIComponent(dl.pageReferer || 'https://4khdhub.one/')}`;
      const downloadUrl = rawDirect
        ? rawDirect
        : `/api/stream-proxy?url=${encodeURIComponent(dl.rawHubUrl)}&dl=1`;

      return {
        id: dl.id,
        url: streamUrl,
        streamUrl,
        downloadUrl,
        quality: dl.quality,
        height: dl.height,
        size: dl.size,
        format: dl.format,
        description: dl.description,
        language: dl.language,
        source: 'SPYTube',
        rawLabel: dl.rawLabel
      };
    })
  );

  return new Response(JSON.stringify({
    success: finalDownloads.length > 0,
    server: 'SPYTube',
    downloads: finalDownloads
  }), {
    status: 200,
    headers: {
      'Content-Type': 'application/json',
      'Access-Control-Allow-Origin': '*',
      'Cache-Control': 'no-store'
    }
  });
}
