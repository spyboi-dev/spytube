/**
 * SPYTube PWA — TMDB API Client
 * All endpoints from TmdbService.java (v1.5)
 */

// API key lives server-side in the /api/tmdb Pages function
const BASE = '/api/tmdb';
const IMG_BASE = 'https://image.tmdb.org/t/p';

// Image URL helpers
export const img = {
  poster:   (path, size = 'w342')    => path ? `${IMG_BASE}/${size}${path}` : null,
  backdrop: (path, size = 'w1280')   => path ? `${IMG_BASE}/${size}${path}` : null,
  profile:  (path, size = 'w185')    => path ? `${IMG_BASE}/${size}${path}` : null,
  still:    (path, size = 'w300')    => path ? `${IMG_BASE}/${size}${path}` : null,
  logo:     (path, size = 'w154')    => path ? `${IMG_BASE}/${size}${path}` : null,
  original: (path)                   => path ? `${IMG_BASE}/original${path}` : null,
};

async function tmdbFetch(endpoint, params = {}) {
  const url = new URL(`${BASE}${endpoint}`, window.location.origin);
  Object.entries(params).forEach(([k, v]) => {
    if (v !== undefined && v !== null) url.searchParams.set(k, v);
  });
  const res = await fetch(url.toString());
  if (!res.ok) throw new Error(`TMDB ${res.status}: ${endpoint}`);
  return res.json();
}

// ── Trending ──────────────────────────────────────────────────
export const getTrending = (type = 'all', window = 'day') =>
  tmdbFetch(`/trending/${type}/${window}`);

// ── Movies ────────────────────────────────────────────────────
export const getPopularMovies = (page = 1) =>
  tmdbFetch('/movie/popular', { page });

export const getTopRatedMovies = (page = 1) =>
  tmdbFetch('/movie/top_rated', { page });

export const getNowPlayingMovies = (page = 1) =>
  tmdbFetch('/movie/now_playing', { page });

export const getUpcomingMovies = (page = 1) =>
  tmdbFetch('/movie/upcoming', { page });

export const getMoviesByGenre = (genreId, page = 1) =>
  tmdbFetch('/discover/movie', { with_genres: genreId, sort_by: 'popularity.desc', page });

// ── TV Shows ──────────────────────────────────────────────────
export const getPopularTV = (page = 1) =>
  tmdbFetch('/tv/popular', { page });

export const getTopRatedTV = (page = 1) =>
  tmdbFetch('/tv/top_rated', { page });

export const getAiringTodayTV = (page = 1) =>
  tmdbFetch('/tv/airing_today', { page });


export const getTVByGenre = (genreId, page = 1) =>
  tmdbFetch('/discover/tv', { with_genres: genreId, sort_by: 'popularity.desc', page });

// ── Details ───────────────────────────────────────────────────
export const getMovieDetails = (id) =>
  tmdbFetch(`/movie/${id}`, { append_to_response: 'credits,videos,similar,images' });

export const getTVDetails = (id) =>
  tmdbFetch(`/tv/${id}`, { append_to_response: 'credits,videos,similar,images' });

export const getSeasonDetails = (tvId, seasonNum) =>
  tmdbFetch(`/tv/${tvId}/season/${seasonNum}`);

// ── Search ────────────────────────────────────────────────────
export const searchMulti = (query, page = 1) =>
  tmdbFetch('/search/multi', { query, page, include_adult: false });

export const searchMovies = (query, page = 1) =>
  tmdbFetch('/search/movie', { query, page });

export const searchTV = (query, page = 1) =>
  tmdbFetch('/search/tv', { query, page });

// ── Genres ────────────────────────────────────────────────────
export const getMovieGenres = () => tmdbFetch('/genre/movie/list');
export const getTVGenres = () => tmdbFetch('/genre/tv/list');

// Common genre IDs for quick access
export const GENRES = {
  action: 28, adventure: 12, animation: 16, comedy: 35, crime: 80,
  documentary: 99, drama: 18, family: 10751, fantasy: 14, history: 36,
  horror: 27, music: 10402, mystery: 9648, romance: 10749, scifi: 878,
  thriller: 53, war: 10752, western: 37,
};

// Anime = Animation genre with Japanese origin
export const getAnime = (page = 1) =>
  tmdbFetch('/discover/tv', {
    with_genres: 16,
    with_original_language: 'ja',
    sort_by: 'popularity.desc',
    page,
  });

export const getAnimeByGenre = (genreId, page = 1) =>
  tmdbFetch('/discover/tv', {
    with_genres: `16,${genreId}`,
    with_original_language: 'ja',
    sort_by: 'popularity.desc',
    page,
  });

export const getAnimeMovies = (page = 1) =>
  tmdbFetch('/discover/movie', {
    with_genres: 16,
    with_original_language: 'ja',
    sort_by: 'popularity.desc',
    page,
  });
