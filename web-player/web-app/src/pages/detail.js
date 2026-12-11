/**
 * SPYTube PWA — Detail Page (Movie & TV)
 * Glissé Liquid Glass + Android DetailActivity Architecture:
 * - Top Backdrop + Auto-Playing Muted YouTube Trailer Hero (no player mounted inline)
 * - Glissé circular Back & Mute/Unmute controls
 * - Compact shorter Play pill + circular Download glass button
 * - Dedicated Fullscreen Player Overlay launched on Play / Episode / Release tap
 * - Clean Genre Chips, Synopsis, Episodes (TV), Cast, More Like This
 */

import * as tmdb from '../api/tmdb.js';
import { createCustomPlayer } from '../components/custom-player.js';
import { el } from '../utils/dom.js';
import { formatRating, formatYear, formatRuntime } from '../utils/format.js';
import { navigate, setPageMeta } from '../utils/router.js';
import { addToHistory } from '../store/history.js';
import { showToast } from '../components/toast.js';

export async function renderDetail(container, params) {
  container.classList.add('detail-page');
  const { type, id } = params;
  const isTv = type === 'tv';

  container.innerHTML = `<div class="empty-state" style="padding-top:180px"><div class="player-spinner"></div></div>`;

  try {
    const data = isTv ? await tmdb.getTVDetails(id) : await tmdb.getMovieDetails(id);
    const title = data.title || data.name;
    const year = formatYear(data.release_date || data.first_air_date);

    setPageMeta(
      `${title} (${year}) — Watch Free ${isTv ? 'Series' : 'Movie'} Online | SPYTube`,
      `Watch ${title} (${year}) in HD on SPYTube. ${data.overview ? data.overview.slice(0, 140) + '…' : ''}`,
      `/detail/${type}/${id}`
    );

    addToHistory({ ...data, media_type: type });
    container.innerHTML = '';

    let currentSeason = 1;
    let goToSeason = null;
    let currentEpisode = 1;
    let activePlayerInstance = null;
    let activePlayerOverlay = null;
    let currentEpisodesList = [];
    let isTrailerMuted = true;
    let trailerIframe = null;

    const backdropUrl = tmdb.img.backdrop(data.backdrop_path, 'original') || tmdb.img.poster(data.poster_path, 'w780') || '';

    // Find official YouTube trailer (matching Android DetailActivity)
    const videosList = data.videos?.results || [];
    const trailerVideo =
      videosList.find(v => v.site === 'YouTube' && v.type === 'Trailer' && v.official) ||
      videosList.find(v => v.site === 'YouTube' && v.type === 'Trailer') ||
      videosList.find(v => v.site === 'YouTube' && v.type === 'Teaser') ||
      videosList.find(v => v.site === 'YouTube');

    // Find English/neutral title logo if available
    const logos = data.images?.logos || [];
    const titleLogo =
      logos.find(l => l.iso_639_1 === 'en' && l.file_path) ||
      logos.find(l => !l.iso_639_1 && l.file_path);

    // ── Fullscreen Player Overlay Launcher ──────────────────────
    function setTrailerMuted(muted) {
      isTrailerMuted = muted;
      if (trailerIframe && trailerIframe.contentWindow) {
        trailerIframe.contentWindow.postMessage(
          JSON.stringify({ event: 'command', func: muted ? 'mute' : 'unMute', args: [] }),
          '*'
        );
      }
      const muteBtn = container.querySelector('.detail-hero-mute');
      if (muteBtn) {
        muteBtn.setAttribute('aria-label', muted ? 'Unmute trailer' : 'Mute trailer');
        muteBtn.innerHTML = muted
          ? `<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><line x1="23" y1="9" x2="17" y2="15"/><line x1="17" y1="9" x2="23" y2="15"/></svg>`
          : `<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><path d="M15.54 8.46a5 5 0 0 1 0 7.07"/><path d="M19.07 4.93a10 10 0 0 1 0 14.14"/></svg>`;
      }
    }

    function closePlayerOverlay() {
      if (activePlayerInstance) {
        activePlayerInstance.destroy();
        activePlayerInstance = null;
      }
      if (activePlayerOverlay) {
        activePlayerOverlay.remove();
        activePlayerOverlay = null;
      }
      document.body.style.overflow = '';
    }

    function openPlayerOverlay(s = currentSeason, ep = currentEpisode, customSource = null) {
      closePlayerOverlay();
      setTrailerMuted(true);

      currentSeason = s;
      currentEpisode = ep;

      activePlayerOverlay = el('div', 'player-modal-stage');
      document.body.appendChild(activePlayerOverlay);
      document.body.style.overflow = 'hidden';

      activePlayerInstance = createCustomPlayer({
        container: activePlayerOverlay,
        tmdbId: id,
        isTv,
        season: s,
        episode: ep,
        title,
        poster: backdropUrl,
        episodes: currentEpisodesList,
        onBack: closePlayerOverlay,
        onDownloadClick: () => openDownloadModal(currentSeason, currentEpisode),
        onEpisodeChange: async (newSeason, newEp) => {
          // Next Episode past the end of the season: roll to next season, or stop at the series end
          const eps = (currentEpisodesList || []).map(e => Number(e.episode_number)).filter(Number.isFinite);
          const maxEp = eps.length ? Math.max(...eps) : null;
          if (maxEp && newSeason === currentSeason && newEp > maxEp) {
            if (data.number_of_seasons && currentSeason < data.number_of_seasons && goToSeason) {
              const nextS = currentSeason + 1;
              currentEpisode = 1;
              await goToSeason(nextS);
              openPlayerOverlay(nextS, 1);
            } else {
              showToast('That was the last episode', 'info');
            }
            return;
          }
          currentSeason = newSeason;
          currentEpisode = newEp;
          const epListWrap = container.querySelector('.app-episodes-list');
          if (epListWrap) {
            epListWrap.querySelectorAll('.app-episode-row').forEach(r => {
              r.classList.toggle('active', parseInt(r.dataset.episode, 10) === newEp);
            });
          }
          openPlayerOverlay(newSeason, newEp);
        }
      });

      if (customSource && activePlayerInstance) {
        activePlayerInstance.playCustomSource(customSource);
      }
    }

    // ── SPYTube Direct Download Modal Launcher ──────────────────
    async function openDownloadModal(dlSeason = null, dlEpisode = null, triggerBtn = null) {
      const origHtml = triggerBtn ? triggerBtn.innerHTML : null;
      if (triggerBtn) {
        triggerBtn.classList.add('loading');
        triggerBtn.innerHTML = `<span class="dl-spin-dot"></span>`;
        triggerBtn.disabled = true;
      } else {
        showToast('Finding download links...', 'info');
      }

      try {
        const queryParams = new URLSearchParams({
          tmdbId: String(id),
          type: isTv ? 'tv' : 'movie',
          title: title,
          lang: 'hi'
        });
        if (isTv) {
          queryParams.set('season', String(dlSeason || currentSeason));
          queryParams.set('episode', String(dlEpisode || currentEpisode));
        }

        const cacheKey = queryParams.toString();
        window.__spytubeDownloadsCache = window.__spytubeDownloadsCache || {};

        let downloadLinks = [];
        if (Array.isArray(window.__spytubeDownloadsCache[cacheKey]) && window.__spytubeDownloadsCache[cacheKey].length > 0) {
          downloadLinks = window.__spytubeDownloadsCache[cacheKey];
        } else {
          try {
            const res = await fetch(`/api/downloads?${cacheKey}`);
            if (res.ok) {
              const json = await res.json();
              if (Array.isArray(json.downloads) && json.downloads.length > 0) {
                downloadLinks = json.downloads;
                window.__spytubeDownloadsCache[cacheKey] = downloadLinks;
              }
            }
          } catch (e) {
            console.warn('Direct download fetch error:', e);
          }
        }

        if (!downloadLinks.length) {
          showToast(`No direct links found for '${title}'`, 'info');
          return;
        }

        const modal = el('div', 'dl-modal-overlay');
        const modalContent = el('div', 'dl-modal');
        const dragHandle = el('div', 'dl-modal-handle');

        const modalTitleStr = isTv
          ? `Select Quality · S${dlSeason || currentSeason}:E${dlEpisode || currentEpisode}`
          : 'Select Quality';

        const modalHeader = el('div', 'dl-modal-header');
        modalHeader.innerHTML = `<h3 class="dl-modal-title-text">${modalTitleStr}</h3>`;
        const closeBtn = el('button', 'dl-modal-close', { html: '✕' });
        closeBtn.addEventListener('click', () => modal.remove());
        modalHeader.appendChild(closeBtn);

        const list = el('div', 'dl-modal-list');

        downloadLinks.forEach(dl => {
          const item = el('div', 'dl-link-card');
          const is4K = dl.quality === '4K' || (dl.height >= 2160);
          const qualityClass = is4K ? 'dl-link-quality dl-quality-4k' : 'dl-link-quality';

          let directDlUrl = dl.downloadUrl || dl.streamUrl || dl.url || '';
          try {
            if (directDlUrl.startsWith('http')) {
              const dlHost = new URL(directDlUrl).hostname.toLowerCase();
              if (/hubcloud|hubdrive|greenmotors|4khdhub|hdhub4u/i.test(dlHost)) {
                directDlUrl = `/api/stream-proxy?url=${encodeURIComponent(directDlUrl)}&dl=1`;
              }
            }
          } catch (_) {}

          item.innerHTML = `
            <div class="dl-link-main">
              <div class="dl-link-header-row">
                <span class="${qualityClass}">${dl.quality || '1080p'}</span>
                ${dl.size ? `<span class="dl-link-dot">•</span><span class="dl-link-size">${dl.size}</span>` : ''}
              </div>
              <div class="dl-link-desc">${dl.description || dl.format || 'BluRay • Hindi, English'}</div>
            </div>
            <div class="dl-link-actions" style="display:flex;align-items:center;gap:8px;flex-shrink:0">
              <button class="dl-btn-play-icon" type="button" title="Stream ${dl.quality || '4K'}" style="width:38px;height:38px;border-radius:50%;background:#E50914;color:#fff;border:none;display:flex;align-items:center;justify-content:center;cursor:pointer;flex-shrink:0">
                <svg viewBox="0 0 24 24" width="20" height="20">
                  <path fill="currentColor" d="M8 5v14l11-7z"/>
                </svg>
              </button>
              <button class="dl-btn-copy-icon" type="button" title="Copy link" aria-label="Copy link">
                <svg class="copy-svg-default" viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                  <rect x="9" y="9" width="13" height="13" rx="2" ry="2"></rect>
                  <path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"></path>
                </svg>
              </button>
              <a class="dl-btn-download-icon" href="${directDlUrl}" download rel="noopener noreferrer" title="Download (${dl.quality || '1080p'}${dl.size ? ' • ' + dl.size : ''})">
                <svg viewBox="0 0 24 24" width="22" height="22">
                  <path fill="currentColor" d="M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z"/>
                </svg>
              </a>
            </div>
          `;

          const playBtn = item.querySelector('.dl-btn-play-icon');
          playBtn.addEventListener('click', (e) => {
            e.stopPropagation();
            modal.remove();

            let directStreamUrl = /cloudflarestorage\.com|\.r2\.dev|storage\.googleapis\.com/i.test(directDlUrl)
              ? directDlUrl
              : (dl.streamUrl || dl.url || '');
            if (
              directStreamUrl &&
              !directStreamUrl.startsWith('/api/stream-proxy') &&
              !directStreamUrl.includes('.m3u8') &&
              !/cloudflarestorage\.com|\.r2\.dev|storage\.googleapis\.com/i.test(directStreamUrl)
            ) {
              directStreamUrl = `/api/stream-proxy?url=${encodeURIComponent(directStreamUrl)}&ref=https://gamerxyt.com/`;
            }

            openPlayerOverlay(dlSeason || currentSeason, dlEpisode || currentEpisode, {
              id: dl.id || `spytube-dl-${dl.height || 1080}-${dl.size || ''}`,
              url: directStreamUrl,
              downloadUrl: directDlUrl,
              quality: dl.quality === '4K' ? '4K (2160p)' : dl.quality,
              height: dl.height || (dl.quality === '4K' ? 2160 : 1080),
              size: dl.size,
              format: dl.format,
              language: dl.language || 'Hindi',
              scraperName: 'SPYTube Direct',
              isHls: directStreamUrl.includes('.m3u8'),
              isDirectDownload: true
            });
          });

          const dlAnchor = item.querySelector('.dl-btn-download-icon');
          if (dlAnchor) {
            dlAnchor.addEventListener('click', () => {
              try {
                const list = JSON.parse(localStorage.getItem('spytube_downloads') || '[]');
                const entry = { id: id, type: isTv ? 'tv' : 'movie', title: title, poster_path: data.poster_path || '', at: Date.now() };
                const next = [entry, ...list.filter(x => !(String(x.id) === String(id) && x.type === entry.type))].slice(0, 100);
                localStorage.setItem('spytube_downloads', JSON.stringify(next));
              } catch (e) { /* ignore */ }
            });
          }

          const copyBtn = item.querySelector('.dl-btn-copy-icon');
          copyBtn.addEventListener('click', async (e) => {
            e.stopPropagation();
            e.preventDefault();
            const origCopyHtml = copyBtn.innerHTML;
            try {
              let linkToCopy = directDlUrl;
              if (linkToCopy.startsWith('/api/stream-proxy')) {
                try {
                  const resolveEndpoint = linkToCopy.replace(/([?&])dl=1(&|$)/, '$1').replace(/[?&]$/, '') + '&resolve=1';
                  const r = await fetch(resolveEndpoint);
                  if (r.ok) {
                    const j = await r.json();
                    if (j && j.directUrl) {
                      linkToCopy = j.directUrl;
                      dl.downloadUrl = j.directUrl;
                      const dlAnchor = item.querySelector('.dl-btn-download-icon');
                      if (dlAnchor) dlAnchor.href = j.directUrl;
                    }
                  }
                } catch (_) {}
                if (linkToCopy.startsWith('/')) {
                  linkToCopy = new URL(linkToCopy, window.location.origin).href;
                }
              }

              if (navigator.clipboard && navigator.clipboard.writeText) {
                await navigator.clipboard.writeText(linkToCopy);
              } else {
                const ta = document.createElement('textarea');
                ta.value = linkToCopy;
                ta.style.position = 'fixed';
                ta.style.opacity = '0';
                document.body.appendChild(ta);
                ta.select();
                document.execCommand('copy');
                ta.remove();
              }

              copyBtn.classList.add('copied');
              copyBtn.innerHTML = `
                <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="#22c55e" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round">
                  <polyline points="20 6 9 17 4 12"></polyline>
                </svg>
              `;
              showToast('Download link copied', 'info');
              setTimeout(() => {
                copyBtn.classList.remove('copied');
                copyBtn.innerHTML = origCopyHtml;
              }, 2000);
            } catch (copyErr) {
              console.warn('Clipboard copy failed:', copyErr);
              showToast('Could not copy link', 'error');
            }
          });

          list.appendChild(item);
        });

        modalContent.append(dragHandle, modalHeader, list);
        modal.appendChild(modalContent);
        modal.addEventListener('click', (e) => {
          if (e.target === modal) modal.remove();
        });
        document.body.appendChild(modal);
      } catch (err) {
        showToast('Error loading download links', 'error');
        console.error(err);
      } finally {
        if (triggerBtn) {
          triggerBtn.classList.remove('loading');
          if (origHtml !== null) triggerBtn.innerHTML = origHtml;
          triggerBtn.disabled = false;
        }
      }
    }

    // ── Top Hero Stage (Backdrop + Auto-Playing Trailer) ────────
    const heroStage = el('div', 'detail-hero-stage');

    if (backdropUrl) {
      const backdropImg = el('img', 'detail-hero-backdrop', {
        src: backdropUrl,
        alt: title
      });
      heroStage.appendChild(backdropImg);
    }

    if (trailerVideo && trailerVideo.key) {
      const trailerWrap = el('div', 'detail-hero-trailer-wrap');
      trailerIframe = document.createElement('iframe');
      trailerIframe.className = 'detail-hero-trailer-frame';
      const ytOrigin = encodeURIComponent(window.location.origin);
      trailerIframe.src = `https://www.youtube.com/embed/${trailerVideo.key}?autoplay=1&mute=1&controls=0&showinfo=0&rel=0&loop=1&playlist=${trailerVideo.key}&playsinline=1&enablejsapi=1&modestbranding=1&origin=${ytOrigin}`;
      trailerIframe.allow = 'autoplay; encrypted-media';
      trailerIframe.setAttribute('aria-hidden', 'true');
      trailerIframe.tabIndex = -1;

      const onYtMessage = (event) => {
        if (!document.body.contains(trailerWrap)) {
          window.removeEventListener('message', onYtMessage);
          return;
        }
        if (!/youtube(-nocookie)?\.com$/i.test(new URL(event.origin || 'https://invalid').hostname)) return;
        try {
          const msg = typeof event.data === 'string' ? JSON.parse(event.data) : event.data;
          if (!msg) return;
          if ((msg.event === 'infoDelivery' && msg.info?.playerState === 1) || (msg.event === 'onStateChange' && msg.info === 1)) {
            trailerWrap.classList.add('ready');
          }
        } catch (_) {}
      };
      window.addEventListener('message', onYtMessage);

      trailerIframe.addEventListener('load', () => {
        try {
          trailerIframe.contentWindow?.postMessage(JSON.stringify({ event: 'listening', id: 1, channel: 'widget' }), '*');
        } catch (_) {}
      });
      trailerWrap.appendChild(trailerIframe);
      heroStage.appendChild(trailerWrap);
    }

    heroStage.appendChild(el('div', 'detail-hero-scrim-top'));
    heroStage.appendChild(el('div', 'detail-hero-scrim-bottom'));

    // Glissé Back Pill
    const backBtn = el('button', 'glisse-icon-btn detail-hero-back', {
      type: 'button',
      'aria-label': 'Go back',
      html: `<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><polyline points="15 18 9 12 15 6"/></svg>`
    });
    backBtn.addEventListener('click', () => {
      if (window.history.length > 1) window.history.back();
      else navigate('/');
    });
    heroStage.appendChild(backBtn);

    // Glissé Mute/Unmute Pill (when trailer is present)
    if (trailerVideo && trailerVideo.key) {
      const muteBtn = el('button', 'glisse-icon-btn detail-hero-mute', {
        type: 'button',
        'aria-label': 'Unmute trailer',
        html: `<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5"/><line x1="23" y1="9" x2="17" y2="15"/><line x1="17" y1="9" x2="23" y2="15"/></svg>`
      });
      muteBtn.addEventListener('click', () => setTrailerMuted(!isTrailerMuted));
      heroStage.appendChild(muteBtn);
    }

    // Bottom Overlay Title / Logo & Meta
    const ratingVal = parseFloat(data.vote_average || 0);
    const ratingStr = ratingVal > 0 ? formatRating(ratingVal) : '';
    const ratingColor = ratingVal >= 7.0 ? '#46D369' : ratingVal >= 5.0 ? '#FFB84D' : '#FF6B6B';
    const mediaTypeLabel = isTv ? 'SERIES' : 'MOVIE';
    const runtimeStr = !isTv && data.runtime
      ? formatRuntime(data.runtime)
      : (isTv && data.number_of_seasons ? `${data.number_of_seasons} Season${data.number_of_seasons > 1 ? 's' : ''}` : '');

    const metaItems = [];
    if (ratingStr) metaItems.push(`<span class="app-meta-rating" style="color:${ratingColor}">★ ${ratingStr}</span>`);
    if (year) metaItems.push(`<span class="app-meta-item">${year}</span>`);
    metaItems.push(`<span class="app-meta-tag">${mediaTypeLabel}</span>`);
    if (runtimeStr) metaItems.push(`<span class="app-meta-item">${runtimeStr}</span>`);

    const heroMeta = el('div', 'detail-hero-overlay-meta');
    if (titleLogo && titleLogo.file_path) {
      heroMeta.innerHTML = `
        <img class="detail-title-logo" src="https://image.tmdb.org/t/p/w500${titleLogo.file_path}" alt="${title}">
        <div class="app-detail-meta">${metaItems.join('<span class="app-meta-dot">·</span>')}</div>
      `;
    } else {
      heroMeta.innerHTML = `
        <h1 class="app-detail-title">${title}</h1>
        <div class="app-detail-meta">${metaItems.join('<span class="app-meta-dot">·</span>')}</div>
      `;
    }
    heroStage.appendChild(heroMeta);
    container.appendChild(heroStage);

    // 4K badge: only when a real 4K source exists for this title
    (async () => {
      try {
        // Same key order as the player's /api/streams request (URLSearchParams keeps
        // insertion order), so the prefetch promise and the edge cache entry hit.
        const qp = new URLSearchParams({ tmdbId: String(id), type: isTv ? 'tv' : 'movie', lang: 'hi' });
        if (title) qp.set('title', title);
        if (isTv) { qp.set('season', String(currentSeason)); qp.set('episode', String(currentEpisode)); }
        const key = qp.toString();
        // Warm the streams cache so pressing Play skips the cold scrape
        window.__spytubeStreamsPrefetch = window.__spytubeStreamsPrefetch || {};
        window.__spytubeStreamsPrefetch[key] = window.__spytubeStreamsPrefetch[key] ||
          fetch(`/api/streams?${key}`).then(r => (r.ok ? r.json() : null)).catch(() => null);
        window.__spytubeDownloadsCache = window.__spytubeDownloadsCache || {};
        let links = window.__spytubeDownloadsCache[key];
        if (!Array.isArray(links) || !links.length) {
          const res = await fetch(`/api/downloads?${key}`);
          if (!res.ok) return;
          const json = await res.json();
          links = Array.isArray(json.downloads) ? json.downloads : [];
          if (links.length) window.__spytubeDownloadsCache[key] = links;
        }
        const has4k = links.some(l => String(l.quality || '').toUpperCase() === '4K' || Number(l.height) >= 2160);
        const metaRow = heroMeta.querySelector('.app-detail-meta');
        if (has4k && metaRow && !metaRow.querySelector('.app-meta-4k')) {
          metaRow.insertAdjacentHTML('beforeend', '<span class="app-meta-dot">·</span><span class="app-meta-tag app-meta-4k">4K</span>');
        }
      } catch (e) { /* badge is optional */ }
    })();

    // ── Detail Content Body ─────────────────────────────────────
    const info = el('div', 'detail-info app-detail-body');

    // Compact Glissé Action Row: Shorter Play Pill + Circular Download
    const actionsRow = el('div', 'app-detail-actions');

    const playPillBtn = el('button', 'app-btn-play-pill', {
      id: 'btn_play',
      type: 'button',
      html: `
        <svg viewBox="0 0 24 24" width="18" height="18"><path fill="currentColor" d="M8 5v14l11-7z"/></svg>
        <span>Play</span>
      `
    });
    playPillBtn.addEventListener('click', () => openPlayerOverlay(currentSeason, currentEpisode));
    actionsRow.appendChild(playPillBtn);

    const downloadBtn = el('button', 'app-btn-dl-circle', {
      id: 'btn_download',
      type: 'button',
      title: 'Download',
      'aria-label': 'Download',
      html: `<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>`
    });
    downloadBtn.addEventListener('click', () => openDownloadModal(currentSeason, currentEpisode, downloadBtn));
    actionsRow.appendChild(downloadBtn);

    info.appendChild(actionsRow);

    // Genre Chips
    if (data.genres && data.genres.length > 0) {
      const genreScroll = el('div', 'app-genre-scroll');
      data.genres.forEach(g => {
        genreScroll.appendChild(el('span', 'app-genre-chip', { text: g.name }));
      });
      info.appendChild(genreScroll);
    }

    // Synopsis
    const overviewText = data.overview || '';
    if (overviewText) {
      const overviewWrap = el('div', 'app-detail-overview-wrap');
      const isLongText = overviewText.length > 180;
      const overviewP = el('p', `app-detail-overview ${isLongText ? 'clamped' : ''}`, { text: overviewText });
      overviewWrap.appendChild(overviewP);

      if (isLongText) {
        const toggleBtn = el('button', 'synopsis-toggle-btn', { type: 'button', text: 'More' });
        toggleBtn.addEventListener('click', () => {
          const isClamped = overviewP.classList.toggle('clamped');
          toggleBtn.textContent = isClamped ? 'More' : 'Less';
        });
        overviewWrap.appendChild(toggleBtn);
      }
      info.appendChild(overviewWrap);
    }

    info.appendChild(el('div', 'app-detail-divider'));

    // ── TV Episodes Section ─────────────────────────────────────
    if (isTv && data.number_of_seasons) {
      const seasonSection = el('div', 'app-season-section');
      const seasonHeader = el('div', 'app-season-header');
      seasonHeader.appendChild(el('h3', 'app-section-heading', { text: 'Episodes' }));

      const seasonSelectWrap = el('div', 'app-season-select-wrap');
      const seasonSelect = el('select', 'app-season-select');
      for (let s = 1; s <= data.number_of_seasons; s++) {
        seasonSelect.appendChild(el('option', '', { value: String(s), text: `Season ${s}` }));
      }
      seasonSelectWrap.appendChild(seasonSelect);
      seasonHeader.appendChild(seasonSelectWrap);
      seasonSection.appendChild(seasonHeader);

      const episodeContainer = el('div', 'app-episodes-list');
      seasonSection.appendChild(episodeContainer);
      info.appendChild(seasonSection);
      info.appendChild(el('div', 'app-detail-divider'));

      const triggerSeasonLoad = async (sNum) => {
        currentSeason = sNum;
        await loadEpisodes(
          episodeContainer,
          id,
          sNum,
          currentEpisode,
          (epNum, epsList) => {
            currentEpisodesList = epsList;
            openPlayerOverlay(sNum, epNum);
          },
          (epNum, btnEl) => {
            openDownloadModal(sNum, epNum, btnEl);
          },
          (epsList) => {
            currentEpisodesList = epsList;
            if (activePlayerInstance) {
              activePlayerInstance.setEpisodes(epsList, sNum, currentEpisode);
            }
          }
        );
      };

      seasonSelect.addEventListener('change', (e) => {
        const s = parseInt(e.target.value, 10) || 1;
        currentEpisode = 1;
        triggerSeasonLoad(s);
      });

      goToSeason = async (sNum) => {
        seasonSelect.value = String(sNum);
        await triggerSeasonLoad(sNum);
      };
      triggerSeasonLoad(1);
    }

    // ── Cast Section ────────────────────────────────────────────
    const cast = data.credits?.cast;
    if (cast?.length) {
      const castSection = el('div', 'app-section-block');
      castSection.appendChild(el('h3', 'app-section-heading', { text: 'Cast' }));
      const castRow = el('div', 'cast-row');
      cast.slice(0, 20).forEach(person => {
        const card = el('div', 'cast-card');
        card.innerHTML = `
          <img class="cast-avatar" src="${tmdb.img.profile(person.profile_path) || ''}" alt="${person.name}" loading="lazy">
          <div class="cast-name">${person.name}</div>
          <div class="cast-character">${person.character || ''}</div>
        `;
        castRow.appendChild(card);
      });
      castSection.appendChild(castRow);
      info.appendChild(castSection);
      info.appendChild(el('div', 'app-detail-divider'));
    }

    // ── More Like This ──────────────────────────────────────────
    const similar = data.similar?.results;
    if (similar?.length) {
      const simSection = el('div', 'app-section-block');
      simSection.appendChild(el('h3', 'app-section-heading', { text: 'More Like This' }));
      const simGrid = el('div', 'media-grid');
      similar.slice(0, 12).forEach(item => {
        const card = el('div', 'media-card');
        card.innerHTML = `
          <div class="media-card-poster">
            <img src="${tmdb.img.poster(item.poster_path) || ''}" alt="${item.title || item.name}" loading="lazy">
            ${item.vote_average ? `<div class="media-card-rating">★ ${formatRating(item.vote_average)}</div>` : ''}
          </div>
          <div class="media-card-title">${item.title || item.name}</div>
        `;
        card.addEventListener('click', () => navigate(`/detail/${type}/${item.id}`));
        simGrid.appendChild(card);
      });
      simSection.appendChild(simGrid);
      info.appendChild(simSection);
    }

    container.appendChild(info);
  } catch (err) {
    console.error('Detail page error:', err);
    container.innerHTML = `
      <div class="not-found-page"><div class="not-found-box">
        <div class="not-found-title">Couldn't load this title</div>
        <div class="not-found-text">It may not exist, or the connection dropped.</div>
        <div style="display:flex;gap:10px;justify-content:center;flex-wrap:wrap">
          <a class="not-found-btn" href="#" id="detail-retry">Try again</a>
          <a class="not-found-btn" style="background:rgba(255,255,255,0.16)" href="/">Go to Home</a>
        </div>
      </div></div>`;
    const retry = container.querySelector('#detail-retry');
    if (retry) retry.addEventListener('click', (e) => { e.preventDefault(); window.location.reload(); });
  }
}

async function loadEpisodes(container, tvId, seasonNum, activeEpNum, onEpisodeClick, onEpisodeDownload, onEpisodesLoaded) {
  container.innerHTML = '<div class="shimmer" style="width:100%;height:84px;border-radius:12px"></div>';
  try {
    const season = await tmdb.getSeasonDetails(tvId, seasonNum);
    container.innerHTML = '';
    const epsList = season.episodes || [];
    if (typeof onEpisodesLoaded === 'function') {
      onEpisodesLoaded(epsList);
    }

    epsList.forEach(ep => {
      const isCurrent = ep.episode_number === activeEpNum;
      const row = el('div', `app-episode-row ${isCurrent ? 'active' : ''}`);
      row.dataset.episode = ep.episode_number;

      const epTitle = ep.name ? `E${ep.episode_number} · ${ep.name}` : `Episode ${ep.episode_number}`;
      const runtimeStr = ep.runtime ? `${ep.runtime}m` : '';

      row.innerHTML = `
        <div class="app-ep-thumb">
          ${ep.still_path ? `<img src="${tmdb.img.still(ep.still_path)}" alt="Episode ${ep.episode_number}" loading="lazy">` : `<div class="app-ep-thumb-placeholder">E${ep.episode_number}</div>`}
          <div class="app-ep-play-overlay">
            <svg viewBox="0 0 24 24" width="22" height="22"><path fill="#fff" d="M8 5v14l11-7z"/></svg>
          </div>
          ${runtimeStr ? `<span class="app-ep-badge-time">${runtimeStr}</span>` : ''}
        </div>
        <div class="app-ep-text-col">
          <div class="app-ep-title">${epTitle}</div>
          ${ep.overview ? `<div class="app-ep-overview">${ep.overview}</div>` : ''}
        </div>
        <button class="app-ep-dl-btn" type="button" title="Download S${seasonNum}:E${ep.episode_number}" aria-label="Download episode ${ep.episode_number}">
          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>
        </button>
      `;

      const dlBtn = row.querySelector('.app-ep-dl-btn');
      dlBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        if (onEpisodeDownload) onEpisodeDownload(ep.episode_number, dlBtn);
      });

      row.addEventListener('click', () => {
        container.querySelectorAll('.app-episode-row').forEach(r => r.classList.remove('active'));
        row.classList.add('active');
        onEpisodeClick(ep.episode_number, epsList);
      });

      container.appendChild(row);
    });
  } catch {
    container.innerHTML = '<div class="text-caption" style="padding:16px">Failed to load episodes</div>';
  }
}
