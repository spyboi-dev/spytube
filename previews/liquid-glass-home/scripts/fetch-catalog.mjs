// Build-time catalog fetch: pulls real titles and poster paths from TMDB through
// SPYTube's own key-less proxy, and bakes them into src/data/catalog.json so the
// preview ships with no API key and no runtime API calls.
import { writeFileSync } from 'node:fs'

const PROXY = 'https://spytube.in/api/tmdb'
const IMG = 'https://image.tmdb.org/t/p'

async function get(path) {
  const res = await fetch(`${PROXY}${path}`, { headers: { Accept: 'application/json' } })
  if (!res.ok) throw new Error(`${path} -> ${res.status}`)
  return res.json()
}

function item(raw, media) {
  const title = raw.title || raw.name
  const date = raw.release_date || raw.first_air_date || ''
  if (!title || !raw.poster_path) return null
  return {
    id: raw.id,
    media,
    title,
    year: date ? date.slice(0, 4) : '',
    rating: raw.vote_average ? Math.round(raw.vote_average * 10) / 10 : null,
    overview: raw.overview || '',
    poster: `${IMG}/w500${raw.poster_path}`,
    backdrop: raw.backdrop_path ? `${IMG}/w1280${raw.backdrop_path}` : null,
  }
}

const clean = (list) => list.filter(Boolean)

const [trendingMovies, trendingTv, popularMovies, popularTv, topRatedMovies, topRatedTv, anime] =
  await Promise.all([
    get('/trending/movie/week'),
    get('/trending/tv/week'),
    get('/movie/popular'),
    get('/tv/popular'),
    get('/movie/top_rated'),
    get('/tv/top_rated'),
    get('/discover/tv?with_genres=16&with_original_language=ja&sort_by=popularity.desc&vote_count.gte=50'),
  ])

// Continue watching: the titles the live site keeps in that row for this account's device.
const CONTINUE = ['Iron Man', 'The Matrix', 'Game of Thrones', 'Breaking Bad', 'Dune: Part Two', 'Severance']
const PROGRESS = [0.72, 0.35, 0.58, 0.21, 0.46, 0.83]
const continueItems = []
for (const query of CONTINUE) {
  const res = await get(`/search/multi?query=${encodeURIComponent(query)}&include_adult=false`)
  const hit = (res.results || []).find((r) => r.media_type === 'movie' || r.media_type === 'tv')
  const entry = hit ? item(hit, hit.media_type) : null
  if (entry) continueItems.push({ ...entry, progress: PROGRESS[continueItems.length] ?? 0.4 })
}

const heroPool = clean(trendingMovies.results.slice(0, 6).map((r) => item(r, 'movie'))).filter(
  (r) => r.backdrop && r.overview,
)

const catalog = {
  generatedAt: new Date().toISOString(),
  hero: heroPool.slice(0, 5),
  continue: continueItems,
  trending: clean(trendingMovies.results.map((r) => item(r, 'movie'))).slice(0, 14),
  trendingTv: clean(trendingTv.results.map((r) => item(r, 'tv'))).slice(0, 14),
  topMovies: clean(popularMovies.results.map((r) => item(r, 'movie'))).slice(0, 10),
  topShows: clean(popularTv.results.map((r) => item(r, 'tv'))).slice(0, 10),
  topRated: clean(topRatedMovies.results.map((r) => item(r, 'movie'))).slice(0, 14),
  anime: clean(anime.results.map((r) => item(r, 'tv'))).slice(0, 14),
}

writeFileSync(new URL('../src/data/catalog.json', import.meta.url), JSON.stringify(catalog, null, 2))
console.log(
  `catalog: hero ${catalog.hero.length}, continue ${catalog.continue.length}, trending ${catalog.trending.length}, ` +
    `tv ${catalog.trendingTv.length}, topMovies ${catalog.topMovies.length}, topShows ${catalog.topShows.length}, ` +
    `topRated ${catalog.topRated.length}, anime ${catalog.anime.length}`,
)
