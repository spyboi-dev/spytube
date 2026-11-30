import * as tmdb from '../api/tmdb.js';
import { navigate } from '../utils/router.js';

function esc(s) {
  return String(s == null ? '' : s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}

export function renderDownloads(container) {
  const tmdbImageBase = 'https://image.tmdb.org/t/p/w500';
  let downloads = [];
  try { downloads = JSON.parse(localStorage.getItem('spytube_downloads') || '[]'); } catch (e) { downloads = []; }

  container.innerHTML = `
    <div class="page-header">
      <h1 class="page-title">Downloads</h1>
    </div>
    
    <div class="media-grid" id="downloads-grid">
      <!-- Populated by JS -->
    </div>
    <div class="empty-state" id="downloads-empty" style="display: none;">
      <div class="empty-state-icon"><svg width="40" height="40" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg></div>
      <div class="empty-state-text">No downloads yet</div>
      <p style="color: var(--color-text-tertiary); font-size: 0.85rem; margin-top: 8px;">Videos you download will appear here.</p>
    </div>
  `;

  const grid = document.getElementById('downloads-grid');
  const empty = document.getElementById('downloads-empty');

  if (downloads.length === 0) {
    empty.style.display = 'block';
  } else {
    // downloads contains objects: { id: ..., type: 'movie'/'tv', title, poster_path, url }
    downloads.forEach(item => {
      const card = document.createElement('div');
      card.className = 'media-card';
      card.innerHTML = `
        <div class="media-card-poster">
          <img src="${item.poster_path ? tmdbImageBase + item.poster_path : '/icons/icon-512.png'}" alt="${esc(item.title)}" loading="lazy" />
          <div class="media-overlay">
            <svg viewBox="0 0 24 24" fill="white" width="48" height="48"><path d="M8 5v14l11-7z"/></svg>
          </div>
        </div>
        <div class="media-info" style="margin-top: 8px;">
          <div class="media-card-title">${esc(item.title)}</div>
          <div class="media-meta" style="font-size: 0.8rem; color: var(--color-text-secondary);">${item.type === 'movie' ? 'Movie' : 'TV Series'}</div>
        </div>
      `;
      card.addEventListener('click', () => {
        navigate('/detail/' + item.type + '/' + item.id);
      });
      grid.appendChild(card);
    });
  }
}
