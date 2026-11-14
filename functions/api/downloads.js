import crypto from 'node:crypto';

const DEFAULT_KEY = '38c8cd65d781936f4b9fe1fd985234fd7335699855051abf76ea3493bcfc0120';
const USER_AGENT = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';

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

function parseDownloadInfo(rawText) {
  const clean = (rawText || '')
    .replace(/4k[\-_]?hdhub/gi, '')
    .replace(/k4khdhub(?:[\-_]?direct)?/gi, '')
    .replace(/moviesdrive/gi, '');

  // Extract size (take the last bracketed size if multiple exist, e.g. [25.4GB] ... [22.48 GB])
  const allSizes = [...clean.matchAll(/(\d+(?:\.\d+)?\s*(?:GB|MB))/gi)];
  const size = allSizes.length > 0
    ? allSizes[allSizes.length - 1][1].toUpperCase().replace(/\s+/g, ' ')
    : '';

  const fullText = clean.toLowerCase();
  let quality = '1080p';
  let height = 1080;
  if (fullText.includes('2160') || /\b4k\b/.test(fullText)) {
    quality = '4K';
    height = 2160;
  } else if (fullText.includes('1440') || /\b2k\b/.test(fullText)) {
    quality = '1440p';
    height = 1440;
  } else if (fullText.includes('1080') || fullText.includes('fhd')) {
    quality = '1080p';
    height = 1080;
  } else if (fullText.includes('uhd')) {
    quality = '4K';
    height = 2160;
  } else if (fullText.includes('720') || (fullText.includes('hd') && !fullText.includes('hdhub'))) {
    quality = '720p';
    height = 720;
  } else if (fullText.includes('480') || fullText.includes('sd')) {
    quality = '480p';
    height = 480;
  }

  const tags = [];
  if (fullText.includes('hdr') || fullText.includes('dovi') || fullText.includes('dolbyvision')) tags.push('HDR');
  if (fullText.includes('10bit') || fullText.includes('10-bit')) tags.push('10-bit');
  if (fullText.includes('hevc') || fullText.includes('x265') || fullText.includes('h.265') || fullText.includes('h265')) tags.push('HEVC');
  if (fullText.includes('remux')) tags.push('REMUX');
  if (fullText.includes('bluray') || fullText.includes('blu-ray')) tags.push('BluRay');
  if (fullText.includes('web-dl') || fullText.includes('webrip')) tags.push('WEB-DL');

  const detectedLangs = [];
  if (fullText.includes('hindi') || fullText.includes('hin') || fullText.includes('हिन्दी')) detectedLangs.push('Hindi');
  if (fullText.includes('english') || fullText.includes('eng')) detectedLangs.push('English');
  if (fullText.includes('tamil') || fullText.includes('tam')) detectedLangs.push('Tamil');
  if (fullText.includes('telugu') || fullText.includes('tel')) detectedLangs.push('Telugu');
  if (fullText.includes('malayalam') || fullText.includes('mal')) detectedLangs.push('Malayalam');
  if (fullText.includes('kannada') || fullText.includes('kan')) detectedLangs.push('Kannada');
  if (fullText.includes('bengali') || fullText.includes('ben')) detectedLangs.push('Bengali');
  if (fullText.includes('marathi') || fullText.includes('mar')) detectedLangs.push('Marathi');
  if (fullText.includes('punjabi') || fullText.includes('pan')) detectedLangs.push('Punjabi');
  if (fullText.includes('gujarati') || fullText.includes('guj')) detectedLangs.push('Gujarati');
  if (fullText.includes('korean') || fullText.includes('kor')) detectedLangs.push('Korean');
  if (fullText.includes('japanese') || fullText.includes('jpn') || fullText.includes('jap')) detectedLangs.push('Japanese');
  if (fullText.includes('spanish') || fullText.includes('spa')) detectedLangs.push('Spanish');
  if (fullText.includes('french') || fullText.includes('fre') || fullText.includes('fra')) detectedLangs.push('French');
  if (fullText.includes('german') || fullText.includes('ger') || fullText.includes('deu')) detectedLangs.push('German');

  if (!detectedLangs.length) {
    if (fullText.includes('dual audio') || fullText.includes('dualaudio')) detectedLangs.push('Dual Audio (Hindi + English)');
    else if (fullText.includes('multi audio') || fullText.includes('multiaudio')) detectedLangs.push('Multi Audio');
    else detectedLangs.push('Hindi, English');
  }

  const language = detectedLangs.join(', ');
  if (language && !tags.includes(language)) {
    tags.push(language);
  }

  const format = tags.length ? tags.join(' • ') : 'BluRay • Hindi, English';
  return { quality, height, size: size || 'Fast Download', format, language, description: format, sourceName: 'SPYTube' };
}

async function queryDirectProvider(provider, tmdbId, type, season, episode, embedUrl, isRetry = false) {
  try {
    const activeKey = getActiveKey();
    const payload = JSON.stringify({
      provider,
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
      signal: AbortSignal.timeout(7500)
    });

    if (!res.ok) {
      if ((res.status === 400 || res.status === 403) && !isRetry) {
        await refreshNxShaKey();
        return queryDirectProvider(provider, tmdbId, type, season, episode, embedUrl, true);
      }
      return [];
    }
    const text = await res.text();
    if (!text.startsWith('{')) return [];
    const json = JSON.parse(text);
    if (!json._hash) return [];

    const decryptedStr = decrypt(json._hash, activeKey);
    const data = JSON.parse(decryptedStr);
    const downloads = [];

    if (Array.isArray(data.sources)) {
      const processed = await Promise.all(
        data.sources.map(async (src, i) => {
          if (!src || !src.url || src.isEmbed) return null;
          let rawUrl = src.url;
          if (
            rawUrl.includes('hubdrive') ||
            rawUrl.includes('pixel.hubcloud') ||
            rawUrl.includes('negn6f') ||
            rawUrl.includes('hubcloud.pw/drive/') ||
            rawUrl.includes('hubcloud.ist/drive/') ||
            rawUrl.includes('pixeldrain.dev/u/')
          ) {
            return null;
          }

          if (rawUrl.includes('hubcdn.')) {
            const resolvedCdn = await resolveHubCdn(rawUrl);
            if (!resolvedCdn) return null;
            rawUrl = resolvedCdn;
          }

          const raw = [src.quality, src.title, src.language, src.label].filter(Boolean).join(' ');
          const cleanRaw = raw
            .replace(/\b(?:4khdhub|k4khdhub|hdhub4u|hubcloud|hubdrive|hubcdn|moviesdrive|zipdisk|fsl|pixel|nxsha)(?:\.[a-z]+)?\b/gi, '')
            .replace(/\[(?:Server|10Gbps|FSL|HubCloud|ZipDisk)[^\]]*\]/gi, '')
            .replace(/\s+\|\s+/g, ' ')
            .replace(/\s+/g, ' ')
            .trim();
          const info = parseDownloadInfo(raw);

          return {
            id: `spytube-dl-${provider}-${i}`,
            directUrl: rawUrl,
            quality: info.quality,
            height: info.height,
            size: info.size,
            format: info.format,
            description: info.description,
            language: info.language,
            source: 'SPYTube',
            rawLabel: cleanRaw
          };
        })
      );

      for (const item of processed) {
        if (item) downloads.push(item);
      }
    }

    return downloads;
  } catch {
    return [];
  }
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

async function resolveHubCloud(buttonUrl, pageReferer = '') {
  try {
    let hubUrl = buttonUrl;

    if (hubUrl.includes('greenmotors')) {
      const res = await fetch(hubUrl, {
        headers: { 'User-Agent': USER_AGENT, 'Referer': pageReferer || 'https://4khdhub.one/' },
        signal: AbortSignal.timeout(5500)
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

    if (
      hubUrl.includes('.mkv') ||
      hubUrl.includes('.mp4') ||
      hubUrl.includes('.cloudflarestorage.com') ||
      hubUrl.includes('storage.googleapis.com') ||
      hubUrl.includes('video-downloads.googleusercontent.com')
    ) {
      return hubUrl;
    }

    if (!hubUrl.includes('hubcloud') && !hubUrl.includes('hubdrive') && !hubUrl.includes('gamerxyt')) {
      return null;
    }

    let res1 = null;
    try {
      res1 = await fetch(hubUrl, {
        headers: { 'User-Agent': USER_AGENT, 'Referer': 'https://greenmotors.cc/' },
        signal: AbortSignal.timeout(5000)
      });
    } catch (_) {}

    if ((!res1 || !res1.ok) && hubUrl.includes('hubcloud.pw')) {
      for (const mirror of ['hubcloud.ist', 'hubcloud.club', 'hubcloud.co']) {
        try {
          const mirrorUrl = hubUrl.replace('hubcloud.pw', mirror);
          const mRes = await fetch(mirrorUrl, {
            headers: { 'User-Agent': USER_AGENT, 'Referer': 'https://greenmotors.cc/' },
            signal: AbortSignal.timeout(4000)
          });
          if (mRes && mRes.ok) {
            res1 = mRes;
            hubUrl = mirrorUrl;
            break;
          }
        } catch (_) {}
      }
    }

    if (!res1 || !res1.ok) return null;
    const html1 = await res1.text();

    const gamerMatch = html1.match(/href=["'](https:\/\/gamerxyt\.com\/hubcloud\.php\?[^"']+)["']/);
    const gamerUrl = gamerMatch ? gamerMatch[1].replace(/&amp;/g, '&') : null;

    let finalHtml = html1;
    if (gamerUrl) {
      try {
        const res2 = await fetch(gamerUrl, {
          headers: { 'User-Agent': USER_AGENT, 'Referer': hubUrl },
          signal: AbortSignal.timeout(5000)
        });
        if (res2.ok) {
          finalHtml = await res2.text();
        }
      } catch (_) {}
    }

    const r2Match = finalHtml.match(/href=["'](https:\/\/[^"']*\.cloudflarestorage\.com[^"']+)["']/i);
    if (r2Match) return r2Match[1].replace(/&amp;/g, '&');

    const gcsMatch = finalHtml.match(/href=["'](https:\/\/storage\.googleapis\.com\/[^"']+)["']/i);
    if (gcsMatch) return gcsMatch[1].replace(/&amp;/g, '&');

    const guserMatch = finalHtml.match(/href=["'](https:\/\/video-downloads\.googleusercontent\.com\/[^"']+)["']/i);
    if (guserMatch) return guserMatch[1].replace(/&amp;/g, '&');

    const workersMatch = finalHtml.match(/href=["'](https:\/\/[^"']*\.workers\.dev\/[^"']+)["']/i);
    if (workersMatch) return workersMatch[1].replace(/&amp;/g, '&');

    const gpdlMatch = finalHtml.match(/href=["'](https:\/\/gpdl\.hubcloud\.[^/]+\/[^"']+)["']/i);
    if (gpdlMatch) return gpdlMatch[1].replace(/&amp;/g, '&');

    const ffMatch = finalHtml.match(/href=["'](https:\/\/fuckingfast\.[^/]+\/[^"']+)["']/i);
    if (ffMatch) return ffMatch[1].replace(/&amp;/g, '&');

    const pixelMatch = finalHtml.match(/href=["'](https:\/\/pixeldrain\.[^/]+\/u\/([a-zA-Z0-9_-]+))["']/i);
    if (pixelMatch && pixelMatch[2] !== 'negn6f') return `https://pixeldrain.dev/api/file/${pixelMatch[2]}`;

    return null;
  } catch {
    return null;
  }
}

// Direct 4KHDHub scraper (mirrors Android FourKHDHubClient.kt)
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

    let searchRes = await fetch(searchUrl, {
      headers: { 'User-Agent': USER_AGENT },
      signal: AbortSignal.timeout(6500)
    });
    if (!searchRes.ok) return [];
    let searchHtml = await searchRes.text();

    const cardRegex = /<a\s+href="([^"]+)"\s+class="movie-card"[^>]*>([\s\S]*?)<\/a>/g;
    let cards = [];
    let cardMatch;
    while ((cardMatch = cardRegex.exec(searchHtml)) !== null) {
      const href = cardMatch[1];
      const cardInner = cardMatch[2];
      const titleMatch = cardInner.match(/<h3\s+class="movie-card-title">([^<]+)<\/h3>/);
      const cardTitle = titleMatch ? titleMatch[1].trim() : '';
      const isCardTv = cardInner.includes('Series') || cardInner.includes('Season') || href.includes('-series-') || href.includes('-season-');
      const formats = [...cardInner.matchAll(/<span\s+class="movie-card-format"[^>]*>([^<]+)<\/span>/g)].map(m => m[1]);
      cards.push({ href, title: cardTitle, isCardTv, formats });
    }

    // Fallback if 0 results and title has : or -
    if (cards.length === 0 && (title.includes(':') || title.includes('-'))) {
      const sub = title.split(/[:\-]/).pop().replace(/\(\d{4}\)/g, '').trim();
      if (sub.length > 2) {
        const subRes = await fetch(`https://4khdhub.one/?s=${encodeURIComponent(sub)}`, {
          headers: { 'User-Agent': USER_AGENT },
          signal: AbortSignal.timeout(5000)
        });
        if (subRes.ok) {
          const subHtml = await subRes.text();
          while ((cardMatch = cardRegex.exec(subHtml)) !== null) {
            const href = cardMatch[1];
            const cardInner = cardMatch[2];
            const titleMatch = cardInner.match(/<h3\s+class="movie-card-title">([^<]+)<\/h3>/);
            const cardTitle = titleMatch ? titleMatch[1].trim() : '';
            const isCardTv = cardInner.includes('Series') || cardInner.includes('Season') || href.includes('-series-') || href.includes('-season-');
            const formats = [...cardInner.matchAll(/<span\s+class="movie-card-format"[^>]*>([^<]+)<\/span>/g)].map(m => m[1]);
            cards.push({ href, title: cardTitle, isCardTv, formats });
          }
        }
      }
    }

    if (cards.length === 0) return [];

    const normSearch = cleanTitle.toLowerCase().replace(/[^a-z0-9]/g, '');
    let matchUrl = null;

    // 1. Exact title match
    for (const c of cards) {
      const normCard = c.title.toLowerCase().replace(/[^a-z0-9]/g, '');
      if (isTv === c.isCardTv && normCard === normSearch) {
        matchUrl = c.href;
        break;
      }
    }

    // 2. Containment match
    if (!matchUrl) {
      for (const c of cards) {
        const normCard = c.title.toLowerCase().replace(/[^a-z0-9]/g, '');
        if (isTv === c.isCardTv && (normCard.includes(normSearch) || normSearch.includes(normCard))) {
          matchUrl = c.href;
          break;
        }
      }
    }

    // 3. Word overlap scoring
    if (!matchUrl) {
      const searchWords = cleanTitle.toLowerCase().split(/[^a-z0-9]+/).filter(w => w.length > 1);
      let bestCard = null;
      let maxScore = 0;
      for (const c of cards) {
        const cardWords = c.title.toLowerCase().split(/[^a-z0-9]+/).filter(w => w.length > 1);
        let score = searchWords.filter(sw => cardWords.some(cw => cw.includes(sw) || sw.includes(cw))).length;
        if (isTv === c.isCardTv) score += 2;
        if (c.formats.some(f => /2160|4k/i.test(f))) score += 1;
        if (score > maxScore) {
          maxScore = score;
          bestCard = c;
        }
      }
      if (bestCard && maxScore > 0) {
        matchUrl = bestCard.href;
      }
    }

    if (!matchUrl && cards.length === 1) {
      matchUrl = cards[0].href;
    }

    if (!matchUrl) return [];
    if (!matchUrl.startsWith('http')) matchUrl = `https://4khdhub.one${matchUrl}`;

    const movieRes = await fetch(matchUrl, {
      headers: { 'User-Agent': USER_AGENT },
      signal: AbortSignal.timeout(7500)
    });
    if (!movieRes.ok) return [];
    const movieHtml = await movieRes.text();

    const headerRegex = /<div\s+class="download-header[^>]*data-file-id="([^"]+)"[^>]*>([\s\S]*?)<\/div>\s*<svg/g;
    let headerMatch;
    const candidates = [];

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

      const hubCloudMatch = contentBlock.match(/<a[^>]+href="([^"]+)"[^>]*>[\s\S]*?HubCloud[\s\S]*?<\/a>/i);
      const fallbackMatch = contentBlock.match(/href="([^"]*(?:greenmotors|hubcloud|hubdrive)[^"]*)"/i);
      const linkUrl = hubCloudMatch ? hubCloudMatch[1] : (fallbackMatch ? fallbackMatch[1] : null);
      if (!linkUrl) continue;

      const cleanContent = contentBlock.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim();
      const fullTextWithContent = (fullHeaderText + ' ' + cleanContent);
      const info = parseDownloadInfo(fullTextWithContent);
      candidates.push({ fileId, linkUrl, fullHeaderText: fullTextWithContent, info });
    }

    const resolved = await Promise.all(
      candidates.map(async (cand) => {
        let directUrl = null;
        try {
          directUrl = await resolveHubCloud(cand.linkUrl, matchUrl);
        } catch (_) {}

        const finalDlUrl = directUrl || `/api/stream-proxy?url=${encodeURIComponent(cand.linkUrl)}&dl=1`;
        return {
          directUrl: finalDlUrl,
          quality: cand.info.quality,
          height: cand.info.height,
          size: cand.info.size,
          format: cand.info.format,
          language: cand.info.language,
          description: cand.info.format,
          rawLabel: cand.fullHeaderText
        };
      })
    );

    return resolved.filter(Boolean);
  } catch (e) {
    console.error('query4KHDHubDirect error:', e);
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

  if (!tmdbId) {
    return new Response(JSON.stringify({ error: 'Missing tmdbId' }), {
      status: 400,
      headers: { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' }
    });
  }

  const embedUrl = type === 'tv'
    ? `https://nxsha.space/embed/tv/${tmdbId}/${season || 1}/${episode || 1}?lang=${lang}`
    : `https://nxsha.space/embed/movie/${tmdbId}?lang=${lang}`;

  const providers = ['k4khdhub', 'k4khdhub-direct', 'hdhub4u-direct'];
  const providerPromises = providers.map(p => queryDirectProvider(p, tmdbId, type, season, episode, embedUrl));
  const directScrapePromise = title ? query4KHDHubDirect(title, type === 'tv', season, episode) : Promise.resolve([]);

  const results = await Promise.allSettled([
    ...providerPromises,
    directScrapePromise
  ]);

  const allDownloads = [];
  for (const r of results) {
    if (r.status === 'fulfilled' && Array.isArray(r.value)) {
      allDownloads.push(...r.value);
    }
  }

  // Prefer Cloudflare R2 and Google Video Downloads before Workers when deduplicating by quality+size
  allDownloads.sort((a, b) => {
    const aFast = /cloudflarestorage|googleusercontent/i.test(a.directUrl);
    const bFast = /cloudflarestorage|googleusercontent/i.test(b.directUrl);
    if (aFast && !bFast) return -1;
    if (!aFast && bFast) return 1;
    return 0;
  });

  // Deduplicate by quality + size (or URL)
  const uniqueDownloads = [];
  const seenKeys = new Set();

  for (const dl of allDownloads) {
    const key = (dl.size && /\b\d+(?:\.\d+)?\s*(?:GB|MB)\b/i.test(dl.size))
      ? `${dl.quality}-${dl.size}`
      : dl.directUrl;
    if (!seenKeys.has(key)) {
      seenKeys.add(key);
      uniqueDownloads.push(dl);
    }
  }

  // DO NOT filter out or limit 4K titles! Keep ALL available 4K, 1080p, 720p releases.
  const candidateDownloads = uniqueDownloads;

  const parseSizeMB = (sz) => {
    if (!sz) return 0;
    const m = sz.match(/(\d+(?:\.\d+)?)\s*(GB|MB)/i);
    if (!m) return 0;
    const val = parseFloat(m[1]);
    return m[2].toUpperCase() === 'GB' ? val * 1024 : val;
  };

  candidateDownloads.sort((a, b) => {
    // 1. Highest resolution first: 4K (2160) > 1440 > 1080 > 720 > 480
    const hDiff = (b.height || 0) - (a.height || 0);
    if (hDiff !== 0) return hDiff;
    // 2. Hindi audio preferred within the same resolution tier
    const aHindi = a.language === 'Hindi' || /hindi|hin/i.test(a.rawLabel || '') || /hindi|hin/i.test(a.language || '');
    const bHindi = b.language === 'Hindi' || /hindi|hin/i.test(b.rawLabel || '') || /hindi|hin/i.test(b.language || '');
    if (aHindi && !bHindi) return -1;
    if (!aHindi && bHindi) return 1;
    // 3. Higher file size (higher bitrate) first
    return parseSizeMB(b.size) - parseSizeMB(a.size);
  });

  const finalDownloads = candidateDownloads.map((dl, idx) => {
    const streamUrl = `/api/stream-proxy?url=${encodeURIComponent(dl.directUrl)}&ref=https%3A%2F%2Fnxsha.space%2F`;
    return {
      id: `spytube-dl-${idx}`,
      url: streamUrl,
      streamUrl,
      downloadUrl: dl.directUrl,
      quality: dl.quality,
      height: dl.height,
      size: dl.size,
      format: dl.format,
      description: dl.description,
      language: dl.language,
      source: 'SPYTube',
      rawLabel: dl.rawLabel
    };
  });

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
