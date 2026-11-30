/**
 * SPYTube PWA — Search Page
 */

import * as tmdb from '../api/tmdb.js';
import { el } from '../utils/dom.js';
import { formatRating, formatYear, debounce } from '../utils/format.js';
import { navigate } from '../utils/router.js';

function esc(s) {
  return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}

export async function renderSearch(container, params) {
  container.classList.add('search-page');
  const query = params.q || '';

  container.innerHTML = `
    <div class="search-container container">
      <svg class="search-icon" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="8"/><path d="M21 21l-4.35-4.35"/></svg>
      <input class="search-input" id="search-input" type="text" placeholder="Search movies, TV shows, anime..." value="${esc(query)}" autofocus>
    </div>
    <div id="search-results" class="search-results container"></div>
  `;

  const input = container.querySelector('#search-input');
  const results = container.querySelector('#search-results');

  if (query) {
    history.replaceState(null, '', '/search?q=' + encodeURIComponent(query));
    doSearch(query, results);
  }

  const debouncedSearch = debounce((q) => {
    if (q.length >= 2) {
      history.replaceState(null, '', '/search?q=' + encodeURIComponent(q));
      doSearch(q, results);
    } else {
      searchSeq++;
      results.innerHTML = '';
      history.replaceState(null, '', '/search');
    }
  }, 400);

  input.addEventListener('input', (e) => debouncedSearch(e.target.value.trim()));
}

let searchSeq = 0;
async function doSearch(query, container) {
  const mySeq = ++searchSeq;
  container.innerHTML = '<div class="shimmer" style="width:100%;height:200px;border-radius:10px"></div>';
  try {
    const data = await tmdb.searchMulti(query);
    if (mySeq !== searchSeq) return; // a newer search started
    const items = (data.results || []).filter(r => r.media_type !== 'person');
    if (!items.length) {
      container.innerHTML = `<div class="empty-state"><div class="empty-state-icon"><svg width="40" height="40" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><circle cx="11" cy="11" r="8"/><path d="M21 21l-4.35-4.35"/></svg></div><div class="empty-state-text">No results for "${esc(query)}"</div></div>`;
      return;
    }

    container.innerHTML = `<div class="search-results-info">${items.length}${data.total_pages > 1 ? '+' : ''} results for "${esc(query)}"</div>`;
    const grid = el('div', 'media-grid');
    items.forEach(item => {
      const card = el('div', 'media-card');
      const poster = tmdb.img.poster(item.poster_path);
      card.innerHTML = `
        <div class="media-card-poster">
          ${poster ? `<img src="${poster}" alt="${esc(item.title || item.name)}" loading="lazy">` : ''}
          ${item.vote_average ? `<div class="media-card-rating">★ ${formatRating(item.vote_average)}</div>` : ''}
          <div class="media-card-quality">${item.media_type === 'tv' ? 'TV' : 'MOV'}</div>
        </div>
        <div class="media-card-title">${esc(item.title || item.name)}</div>
        <div class="media-card-year">${formatYear(item.release_date || item.first_air_date)}</div>
      `;
      card.addEventListener('click', () => {
        navigate(`/detail/${item.media_type || 'movie'}/${item.id}`);
      });
      grid.appendChild(card);
    });
    container.appendChild(grid);
  } catch (err) {
    if (mySeq !== searchSeq) return;
    container.innerHTML = `<div class="empty-state"><div class="empty-state-icon"><svg width="40" height="40" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/></svg></div><div class="empty-state-text">Search failed</div></div>`;
  }
}
