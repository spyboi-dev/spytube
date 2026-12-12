// Playback glue for the preview. The live site's own API is the source of streams:
// GET https://spytube.in/api/streams?tmdbId=..&title=..&type=movie|tv&lang=hi
// It answers with { success, primarySource, sources[], subtitles[] } and allows any origin.
// Everything that plays goes back out through the site's /api/stream-proxy, which adds the
// CORS headers the source hosts do not send and rewrites HLS playlists so their segments
// come through it too. That is the same route the live player uses.

export const SITE = 'https://spytube.in'

export type StreamSource = {
  /** Absolute URL the video element or hls.js loads. */
  url: string
  /** What the API gave us, before proxying. */
  raw: string
  isHls: boolean
  height: number
  language: string
  size: string
  label: string
}

export type StreamResult = {
  sources: StreamSource[]
  subtitles: number
}

type RawSource = {
  url?: string
  streamUrl?: string
  downloadUrl?: string
  isHls?: boolean
  height?: number
  quality?: string
  language?: string
  size?: string
  scraperName?: string
}

export function proxied(raw: string, extra = 'cors=1'): string {
  if (!raw) return ''
  if (raw.startsWith('/api/stream-proxy')) {
    const base = SITE + raw
    return base.includes('cors=1') ? base : `${base}${base.includes('?') ? '&' : '?'}${extra}`
  }
  if (/^https?:\/\//i.test(raw)) {
    return `${SITE}/api/stream-proxy?url=${encodeURIComponent(raw)}&${extra}`
  }
  return raw
}

function normalize(s: RawSource, i: number): StreamSource | null {
  const raw = s.url || s.streamUrl || s.downloadUrl || ''
  if (!raw) return null
  const height = Number(s.height) || (s.quality === '4K' ? 2160 : 0)
  const isHls = typeof s.isHls === 'boolean' ? s.isHls : /\.m3u8(\?|$)/i.test(raw)
  const language = (s.language || '').split(',')[0].trim()
  const size = (s.size || '').trim()
  const parts = [height ? `${height}p` : isHls ? 'Auto' : 'File']
  if (language) parts.push(language)
  if (size) parts.push(size)
  return {
    url: proxied(raw),
    raw,
    isHls,
    height,
    language,
    size,
    label: parts.join(' · '),
  }
}

/**
 * HLS first, because it starts in about a second. Then the files a browser can stream
 * without downloading half a movie: 1080p and under, smallest first. The 4K masters
 * (20-55 GB) are last, since they are for the download button, not for pressing play.
 */
function sizeMB(size: string): number {
  const match = /(\d+(?:\.\d+)?)\s*(GB|MB)/i.exec(size || '')
  if (!match) return 0
  return parseFloat(match[1]) * (match[2].toUpperCase() === 'GB' ? 1024 : 1)
}

function rank(s: StreamSource): number {
  if (s.isHls) return 0 - s.height / 10000
  const small = s.height > 0 && s.height <= 1080 ? 1000 : 2000
  return small + s.height / 10000 - sizeMB(s.size) / 1000000
}

export type PlayTarget = {
  tmdbId: number
  title: string
  media: 'movie' | 'tv'
  season?: number
  episode?: number
}

export async function fetchStreams(target: PlayTarget, signal?: AbortSignal): Promise<StreamResult> {
  const params = new URLSearchParams({
    tmdbId: String(target.tmdbId),
    title: target.title,
    type: target.media,
    lang: 'hi',
  })
  if (target.media === 'tv') {
    params.set('season', String(target.season ?? 1))
    params.set('episode', String(target.episode ?? 1))
  }

  const res = await fetch(`${SITE}/api/streams?${params.toString()}`, { signal })
  if (!res.ok) throw new Error(`Streams API answered ${res.status}`)
  const data = (await res.json()) as { success?: boolean; sources?: RawSource[]; subtitles?: unknown[] }

  const list = Array.isArray(data.sources) ? data.sources : []
  const sources = list
    .map(normalize)
    .filter((s): s is StreamSource => Boolean(s))
    .sort((a, b) => rank(a) - rank(b))

  return { sources, subtitles: Array.isArray(data.subtitles) ? data.subtitles.length : 0 }
}

/** A live channel: try it straight from the source, then through the site's proxy. */
export function liveSources(url: string): StreamSource[] {
  const direct: StreamSource = {
    url,
    raw: url,
    isHls: /\.m3u8(\?|$)/i.test(url) || !/\.(mp4|webm)(\?|$)/i.test(url),
    height: 0,
    language: '',
    size: '',
    label: 'Live · direct',
  }
  const viaProxy: StreamSource = { ...direct, url: proxied(url), label: 'Live · proxy' }
  return [direct, viaProxy]
}

export type Channel = { name: string; logo: string; group: string; url: string }

/** iptv-org's Indian playlist, the same list the live site's Live TV tab reads. */
export const LIVE_PLAYLIST = 'https://iptv-org.github.io/iptv/countries/in.m3u'

export async function fetchChannels(signal?: AbortSignal): Promise<Channel[]> {
  const res = await fetch(LIVE_PLAYLIST, { signal })
  if (!res.ok) throw new Error(`Playlist answered ${res.status}`)
  const text = await res.text()
  const lines = text.split('\n')
  const out: Channel[] = []
  for (let i = 0; i < lines.length; i += 1) {
    const line = lines[i].trim()
    if (!line.startsWith('#EXTINF')) continue
    const url = (lines[i + 1] || '').trim()
    if (!/^https?:\/\//i.test(url)) continue
    const name = (line.split(',').pop() || '').trim()
    const logo = /tvg-logo="([^"]*)"/.exec(line)?.[1] || ''
    const raw = /group-title="([^"]*)"/.exec(line)?.[1] || ''
    const group = raw && raw.toLowerCase() !== 'undefined' ? raw : 'Other'
    if (!name) continue
    out.push({ name, logo, group, url })
  }
  return out
}
