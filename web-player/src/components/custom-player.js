/**
 * SPYTube Web — Custom Native-Feel Video Player (v2.0)
 * Exact replica of SPYTube Android App Player (NetflixPlayerScreen in PlayerActivity.kt)
 * Features:
 * - Direct HLS / HTML5 & SPYTube Direct 4K UHD BluRay/WEB-DL streaming
 * - Auto stream fallback across SPYTube servers
 * - Custom Netflix circular 10s seek arrows with 360° rotation & cumulative +10s/-10s feedback
 * - Content rating advisory badge ("RATED U/A 16+") at playback start
 * - Screen Lock mode with "Tap / Drag Up to Unlock" floating pill
 * - Video Resize modes: Fit (contain), Zoom (cover), Fill (stretch)
 * - Liquid Glass floating windows (Video Quality, 2-Column Audio & Subtitles, Playback Speed, Episodes)
 * - Cast to TV: Chromecast/Android TV (Remote Playback API) & AirPlay (Safari/iOS target picker)
 * - Mobile-first alignment: dead-center playback controls, fixed portal modals on small viewports
 */

import Hls from 'hls.js';
import { getPosition, savePosition } from '../store/resume.js';

function formatTime(seconds) {
  if (!Number.isFinite(seconds) || seconds <= 0) return '0:00';
  const total = Math.floor(seconds);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const pad = (n) => String(n).padStart(2, '0');
  if (h > 0) return `${h}:${pad(m)}:${pad(s)}`;
  return `${m}:${pad(s)}`;
}

// Custom Netflix Circular 10s Arrow SVG (matching NetflixCircularArrow in PlayerActivity.kt)
function getNetflixSeekSvg(isForward) {
  if (isForward) {
    return `
      <svg class="nf-seek-svg" viewBox="0 0 48 48" fill="none">
        <path d="M24 8A16 16 0 1 0 38.5 17.2" stroke="currentColor" stroke-width="3.2" stroke-linecap="round"/>
        <path d="M23 2.5L29.5 8L23 13.5" stroke="currentColor" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round"/>
        <text x="24" y="28.5" fill="currentColor" font-size="12.5" font-weight="800" font-family="system-ui, -apple-system, sans-serif" text-anchor="middle">10</text>
      </svg>
    `;
  }
  return `
    <svg class="nf-seek-svg" viewBox="0 0 48 48" fill="none">
      <path d="M24 8A16 16 0 1 1 9.5 17.2" stroke="currentColor" stroke-width="3.2" stroke-linecap="round"/>
      <path d="M25 2.5L18.5 8L25 13.5" stroke="currentColor" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round"/>
      <text x="24" y="28.5" fill="currentColor" font-size="12.5" font-weight="800" font-family="system-ui, -apple-system, sans-serif" text-anchor="middle">10</text>
    </svg>
  `;
}

function getCircularArrowOnlySvg(isForward) {
  if (isForward) {
    return `
      <svg class="nf-arrow-only-svg" viewBox="0 0 44 44" fill="none">
        <path d="M22 6.5A15.5 15.5 0 1 0 36.2 15.8" stroke="currentColor" stroke-width="3.2" stroke-linecap="round"/>
        <path d="M21 1.5L27.5 6.8L21 12" stroke="currentColor" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round"/>
      </svg>
    `;
  }
  return `
    <svg class="nf-arrow-only-svg" viewBox="0 0 44 44" fill="none">
      <path d="M22 6.5A15.5 15.5 0 1 1 7.8 15.8" stroke="currentColor" stroke-width="3.2" stroke-linecap="round"/>
      <path d="M23 1.5L16.5 6.8L23 12" stroke="currentColor" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round"/>
    </svg>
  `;
}

export function createCustomPlayer({
  container,
  tmdbId,
  isTv = false,
  season = 1,
  episode = 1,
  title = '',
  poster = '',
  episodes = [],
  onEpisodeChange = null,
  onDownloadClick = null,
  onBack = null
}) {
  let hls = null;
  let mkvMseInstance = null;
  let hlsLevels = [];
  let activeHlsLevel = -1;
  let allSources = [];
  let allSubtitles = [];
  let currentSourceIndex = 0;
  let activeSubtitle = 'Off';
  let activeQuality = 'Auto';
  let activeAudio = 'Hindi';
  let hideControlsTimer = null;
  let unlockPromptTimer = null;
  let seekFeedbackTimer = null;
  let ratingBadgeTimer = null;
  let isDraggingScrubber = false;
  let currentSeason = season;
  let currentEpisode = episode;
  let episodesList = Array.isArray(episodes) ? episodes : [];
  let isScreenLocked = false;
  let showRemainingTime = true;
  let resizeMode = 'fit'; // 'fit' | 'zoom' | 'fill'
  let seekFeedbackDirection = 0; // -1 | 0 | 1
  let seekFeedbackSeconds = 0;
  let isBufferingOrExtracting = true;

  const storageKey = `${tmdbId}-${currentSeason}-${currentEpisode}`;

  function getDisplayTitle() {
    if (isTv) {
      const epObj = episodesList.find(e => (e.episode_number || e.episodeNumber) === currentEpisode);
      const epName = epObj?.name ? `"${epObj.name}"` : `"Episode ${currentEpisode}"`;
      return `S${currentSeason}:E${currentEpisode} ${epName}`;
    }
    return title || 'SPYTube Player';
  }

  container.innerHTML = `
    <div class="custom-player" tabindex="0" data-resize="fit">
      ${poster ? `<div class="custom-player-poster-bg" style="background-image:url('${poster}')"></div>` : ''}
      <video class="custom-player-video" playsinline webkit-playsinline x-webkit-airplay="allow"></video>

      <!-- Netflix Style Subtitle Pill Overlay -->
      <div class="custom-player-subtitle-display"></div>

      <!-- Netflix Content Rating Advisory Badge (5s at start, matching PlayerActivity.kt) -->
      <div class="custom-player-rating-badge">
        <div class="custom-player-rating-bar"></div>
        <div class="custom-player-rating-text">
          <div class="custom-player-rating-title">RATED U/A 16+</div>
          <div class="custom-player-rating-sub">mature themes, HD streaming</div>
        </div>
      </div>

      <!-- Floating Netflix Seek Indicator when double-tapping -->
      <div class="custom-player-seek-floating seek-left" style="display:none">
        <span class="seek-floating-text">-10</span>
        <div class="seek-floating-icon">${getCircularArrowOnlySvg(false)}</div>
      </div>
      <div class="custom-player-seek-floating seek-right" style="display:none">
        <div class="seek-floating-icon">${getCircularArrowOnlySvg(true)}</div>
        <span class="seek-floating-text">+10</span>
      </div>

      <!-- Center Spinner when controls are hidden or locked -->
      <div class="custom-player-passive-spinner" style="display:none">
        <div class="custom-player-spinner"></div>
      </div>

      <!-- Screen Lock: Floating Unlock Pill (matching PlayerActivity.kt) -->
      <div class="custom-player-unlock-pill" style="display:none">
        <svg viewBox="0 0 24 24" class="unlock-pill-lock-icon">
          <path fill="#E50914" d="M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z"/>
        </svg>
        <span>Tap or Drag Up to Unlock</span>
        <svg viewBox="0 0 24 24" class="unlock-pill-arrow-icon">
          <path fill="currentColor" d="M7.41 15.41L12 10.83l4.59 4.58L18 14l-6-6-6 6z"/>
        </svg>
      </div>

      <!-- Error / Auto-Retry State (matching PlayerActivity.kt) -->
      <div class="custom-player-error-wrap" style="display:none">
        <div class="custom-player-error-title">Unable to load video</div>
        <div class="custom-player-error-text">Stream unavailable</div>
        <button class="custom-player-retry-btn">Retry Now</button>
      </div>

      <!-- No-source state: shown when stream extraction keeps finding nothing -->
      <div class="custom-player-nosource" style="display:none">
        <div class="custom-player-nosource-title">No video found</div>
        <div class="custom-player-nosource-text">We could not find a stream for this title right now.</div>
        <div class="custom-player-nosource-actions">
          <button class="custom-player-nosource-retry" type="button">Try again</button>
          <button class="custom-player-nosource-back" type="button">Go back</button>
        </div>
      </div>

      <!-- Main Controls Overlay (Hidden when locked or auto-hidden) -->
      <div class="custom-player-overlay">
        <!-- Top Bar -->
        <div class="custom-player-top">
          <div class="custom-player-top-left">
            <button class="custom-player-icon-btn btn-player-close" title="Back">
              <svg viewBox="0 0 24 24"><path fill="currentColor" d="M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z"/></svg>
            </button>
            <div class="custom-player-title-wrap">
              <span class="custom-player-title">${getDisplayTitle()}</span>
              <span class="custom-player-status-text">Extracting stream...</span>
            </div>
          </div>

          <div class="custom-player-top-actions">
            <button class="custom-player-icon-btn btn-cast" title="Cast to TV" style="display:none">
              <svg viewBox="0 0 24 24"><path fill="currentColor" d="M1 18v3h3c0-1.66-1.34-3-3-3zm0-4v2c2.76 0 5 2.24 5 5h2c0-3.87-3.13-7-7-7zm0-4v2c4.97 0 9 4.03 9 9h2c0-6.08-4.93-11-11-11zm20-7H3c-1.1 0-2 .9-2 2v3h2V5h18v14h-7v2h7c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2z"/></svg>
            </button>
            <button class="custom-player-icon-btn btn-player-download" title="Download">
              <svg viewBox="0 0 24 24"><path fill="currentColor" d="M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z"/></svg>
            </button>
            <button class="custom-player-icon-btn btn-pip" title="Picture in Picture">
              <svg viewBox="0 0 24 24"><path fill="currentColor" d="M19 11h-8v6h8v-6zm4 8V5c0-1.1-.9-2-2-2H3c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2zm-2 0H3V5h18v14z"/></svg>
            </button>
            <button class="custom-player-icon-btn btn-lock" title="Lock Screen">
              <svg viewBox="0 0 24 24"><path fill="currentColor" d="M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z"/></svg>
            </button>
            <button class="custom-player-icon-btn btn-fullscreen-top" title="Fullscreen">
              <svg class="icon-fs-enter" viewBox="0 0 24 24"><path fill="currentColor" d="M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z"/></svg>
              <svg class="icon-fs-exit" viewBox="0 0 24 24" style="display:none"><path fill="currentColor" d="M5 16h3v3h2v-5H5v2zm3-8H5v2h5V5H8v3zm6 11h2v-3h3v-2h-5v5zm2-11V5h-2v5h5V8h-3z"/></svg>
            </button>
          </div>
        </div>

        <!-- Center Controls: Pure White Replay10, Play/Pause/Spinner, Forward10 (Dead-Center) -->
        <div class="custom-player-center">
          <button class="custom-player-seek-btn btn-rewind" title="Rewind 10 seconds">
            <span class="seek-inline-feedback seek-inline-left" style="display:none">-10</span>
            <span class="seek-icon-wrap">${getNetflixSeekSvg(false)}</span>
          </button>

          <div class="custom-player-play-slot">
            <div class="custom-player-spinner center-spinner"></div>
            <button class="custom-player-play-btn" title="Play / Pause" style="display:none">
              <svg class="icon-play" viewBox="0 0 24 24"><path fill="currentColor" d="M8 5v14l11-7z"/></svg>
              <svg class="icon-pause" viewBox="0 0 24 24" style="display:none"><path fill="currentColor" d="M6 19h4V5H6v14zm8-14v14h4V5h-4z"/></svg>
            </button>
          </div>

          <button class="custom-player-seek-btn btn-forward" title="Forward 10 seconds">
            <span class="seek-icon-wrap">${getNetflixSeekSvg(true)}</span>
            <span class="seek-inline-feedback seek-inline-right" style="display:none">+10</span>
          </button>
        </div>

        <!-- Bottom Section: Sleek Scrubber Row + Remaining Time + Centered Action Bar -->
        <div class="custom-player-bottom">
          <!-- Row 1: [ Sleek Red Progress Bar ]  [ Remaining Time ] -->
          <div class="custom-player-scrubber-row">
            <div class="custom-player-scrubber-container">
              <div class="custom-player-scrubber-track">
                <div class="custom-player-scrubber-buffered"></div>
                <div class="custom-player-scrubber-played"></div>
                <div class="custom-player-scrubber-thumb"></div>
              </div>
            </div>
            <div class="custom-player-time" title="Click to toggle remaining / elapsed time">0:00</div>
          </div>

          <!-- Row 2: Netflix Reference Bottom Action Bar (Centered Horizontally) -->
          <div class="custom-player-actions-scroll">
            <div class="custom-player-actions-bar">
              <button class="custom-player-action-item btn-resize" title="Aspect Ratio (Fit / Zoom / Fill)">
                <svg viewBox="0 0 24 24"><path fill="currentColor" d="M19 12h-2v3h-3v2h5v-5zM7 9h3V7H5v5h2V9zm14-6H3c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm0 16.01H3V4.99h18v14.02z"/></svg>
                <span class="action-label">Fit</span>
              </button>

              <button class="custom-player-action-item btn-speed" title="Playback Speed">
                <svg viewBox="0 0 24 24"><path fill="currentColor" d="M20.38 8.57l-1.23 1.85a8 8 0 0 1-.22 7.58H5.07A8 8 0 0 1 15.58 6.85l1.85-1.23A10 10 0 0 0 3.35 19a2 2 0 0 0 1.72 1h13.85a2 2 0 0 0 1.74-1 10 10 0 0 0-.27-10.44zm-9.79 6.84a2 2 0 0 0 2.83 0l5.66-8.49-8.49 5.66a2 2 0 0 0 0 2.83z"/></svg>
                <span class="action-label">Speed (1x)</span>
              </button>

              <button class="custom-player-action-item btn-quality" title="Video Quality">
                <svg viewBox="0 0 24 24"><path fill="currentColor" d="M19 4H5c-1.11 0-2 .9-2 2v12c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zm-8 11H9.5v-2h-2v2H6V9h1.5v2.5h2V9H11v6zm7-1c0 .55-.45 1-1 1h-.75v1.5h-1.5V15H14c-.55 0-1-.45-1-1v-4c0-.55.45-1 1-1h3c.55 0 1 .45 1 1v4zm-3.5-.5h2v-3h-2v3z"/></svg>
                <span class="action-label">Quality</span>
              </button>

              ${isTv ? `
                <button class="custom-player-action-item btn-episodes" title="Episodes">
                  <svg viewBox="0 0 24 24"><path fill="currentColor" d="M11.99 18.54l-7.37-5.73L3 14.07l9 7 9-7-1.63-1.27-7.38 5.74zM12 16l7.36-5.73L21 9l-9-7-9 7 1.63 1.27L12 16z"/></svg>
                  <span class="action-label">Episodes</span>
                </button>
              ` : ''}

              <button class="custom-player-action-item btn-subs" title="Audio & Subtitles">
                <svg viewBox="0 0 24 24"><path fill="currentColor" d="M20 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zM4 12h4v2H4v-2zm10 6H4v-2h10v2zm6 0h-4v-2h4v2zm0-4H10v-2h10v2z"/></svg>
                <span class="action-label">Audio & Subtitles</span>
              </button>

              ${isTv ? `
                <button class="custom-player-action-item btn-next-ep" title="Next Episode">
                  <svg viewBox="0 0 24 24"><path fill="currentColor" d="M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z"/></svg>
                  <span class="action-label">Next Episode</span>
                </button>
              ` : ''}

              <button class="custom-player-action-item btn-fullscreen" title="Fullscreen">
                <svg viewBox="0 0 24 24"><path fill="currentColor" d="M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z"/></svg>
                <span class="action-label">Fullscreen</span>
              </button>
            </div>
          </div>
        </div>
      </div>

      <!-- Liquid Glass Floating Modal Windows Container -->
      <div class="custom-player-modals"></div>
    </div>
  `;

  const playerEl = container.querySelector('.custom-player');
  const posterBg = playerEl.querySelector('.custom-player-poster-bg');
  const video = playerEl.querySelector('.custom-player-video');
  const overlay = playerEl.querySelector('.custom-player-overlay');
  const centerSpinner = playerEl.querySelector('.center-spinner');
  const passiveSpinner = playerEl.querySelector('.custom-player-passive-spinner');
  const statusText = playerEl.querySelector('.custom-player-status-text');
  const titleEl = playerEl.querySelector('.custom-player-title');
  const errorWrap = playerEl.querySelector('.custom-player-error-wrap');
  const errorText = playerEl.querySelector('.custom-player-error-text');
  const retryBtn = playerEl.querySelector('.custom-player-retry-btn');
  const noSourceEl = playerEl.querySelector('.custom-player-nosource');
  const noSourceRetry = playerEl.querySelector('.custom-player-nosource-retry');
  const noSourceBack = playerEl.querySelector('.custom-player-nosource-back');
  let extractFailCount = 0;
  let extractGaveUp = false;
  const subtitleDisplay = playerEl.querySelector('.custom-player-subtitle-display');
  const ratingBadge = playerEl.querySelector('.custom-player-rating-badge');
  const unlockPill = playerEl.querySelector('.custom-player-unlock-pill');
  const seekFloatingLeft = playerEl.querySelector('.seek-left');
  const seekFloatingRight = playerEl.querySelector('.seek-right');

  // Buttons & Controls
  const closePlayerBtn = playerEl.querySelector('.btn-player-close');
  const playBtn = playerEl.querySelector('.custom-player-play-btn');
  const iconPlay = playerEl.querySelector('.icon-play');
  const iconPause = playerEl.querySelector('.icon-pause');
  const rewindBtn = playerEl.querySelector('.btn-rewind');
  const forwardBtn = playerEl.querySelector('.btn-forward');
  const seekInlineLeft = playerEl.querySelector('.seek-inline-left');
  const seekInlineRight = playerEl.querySelector('.seek-inline-right');
  const timeDisplay = playerEl.querySelector('.custom-player-time');

  // Scrubber elements
  const scrubberContainer = playerEl.querySelector('.custom-player-scrubber-container');
  const scrubberPlayed = playerEl.querySelector('.custom-player-scrubber-played');
  const scrubberBuffered = playerEl.querySelector('.custom-player-scrubber-buffered');
  const scrubberThumb = playerEl.querySelector('.custom-player-scrubber-thumb');


  // Action buttons
  const resizeBtn = playerEl.querySelector('.btn-resize');
  const speedBtn = playerEl.querySelector('.btn-speed');
  const qualityBtn = playerEl.querySelector('.btn-quality');
  const subsBtn = playerEl.querySelector('.btn-subs');
  const episodesBtn = playerEl.querySelector('.btn-episodes');
  const nextEpBtn = playerEl.querySelector('.btn-next-ep');
  const fullscreenBtn = playerEl.querySelector('.btn-fullscreen');
  const fullscreenTopBtn = playerEl.querySelector('.btn-fullscreen-top');
  const pipBtn = playerEl.querySelector('.btn-pip');
  const castBtn = playerEl.querySelector('.btn-cast');
  const lockBtn = playerEl.querySelector('.btn-lock');
  const playerDownloadBtn = playerEl.querySelector('.btn-player-download');
  const modalsContainer = playerEl.querySelector('.custom-player-modals');

  // Auto-hide Rating Badge after 5 seconds (matching PlayerActivity.kt lines 1360-1364)
  ratingBadgeTimer = setTimeout(() => {
    if (ratingBadge) ratingBadge.classList.add('fade-out');
  }, 5000);

  function setLoadingState(loading, msg = '') {
    isBufferingOrExtracting = loading;
    if (msg !== undefined && msg !== null) {
      statusText.textContent = msg;
      statusText.style.display = msg ? 'inline-block' : 'none';
    }
    if (loading) {
      centerSpinner.style.display = 'block';
      playBtn.style.display = 'none';
      if (overlay.classList.contains('hidden') || isScreenLocked) {
        passiveSpinner.style.display = 'flex';
      } else {
        passiveSpinner.style.display = 'none';
      }
    } else {
      centerSpinner.style.display = 'none';
      passiveSpinner.style.display = 'none';
      playBtn.style.display = 'flex';
      statusText.style.display = 'none';
      if (posterBg) posterBg.style.opacity = '0';
    }
  }

  video.addEventListener('waiting', () => setLoadingState(true, 'Buffering...'));
  video.addEventListener('playing', () => setLoadingState(false, ''));
  video.addEventListener('canplay', () => setLoadingState(false, ''));
  video.addEventListener('timeupdate', () => {
    if (isBufferingOrExtracting && !video.paused && video.readyState >= 2) {
      setLoadingState(false, '');
    }
  });
  video.addEventListener('seeked', () => {
    if (video.readyState >= 2) setLoadingState(false, '');
  });

  // Close / Back button
  if (closePlayerBtn) {
    closePlayerBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      const isFullscreen = document.fullscreenElement || document.webkitFullscreenElement;
      if (isFullscreen) {
        if (document.exitFullscreen) document.exitFullscreen();
        else if (document.webkitExitFullscreen) document.webkitExitFullscreen();
      } else if (typeof onBack === 'function') {
        onBack();
      } else {
        window.history.back();
      }
    });
  }

  // Download button in top bar
  if (playerDownloadBtn) {
    playerDownloadBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      if (typeof onDownloadClick === 'function') {
        onDownloadClick();
        return;
      }
      const pageDlBtn = document.querySelector('#btn_download, .detail-actions button:last-child');
      if (pageDlBtn) {
        pageDlBtn.click();
        return;
      }
      const cur = allSources[currentSourceIndex] || allSources[0];
      if (cur && (cur.downloadUrl || cur.url)) {
        const link = document.createElement('a');
        link.href = cur.downloadUrl || cur.url;
        link.target = '_blank';
        link.rel = 'noopener noreferrer';
        link.download = '';
        document.body.appendChild(link);
        link.click();
        link.remove();
      }
    });
  }

  // Screen Lock Mode (matching PlayerActivity.kt)
  function showUnlockPillPrompt() {
    if (!unlockPill) return;
    unlockPill.style.display = 'inline-flex';
    clearTimeout(unlockPromptTimer);
    unlockPromptTimer = setTimeout(() => {
      unlockPill.style.display = 'none';
    }, 3500);
  }

  if (lockBtn) {
    lockBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      isScreenLocked = true;
      closeModal();
      overlay.classList.add('hidden');
      playerEl.classList.add('controls-hidden');
      showUnlockPillPrompt();
    });
  }

  if (unlockPill) {
    let dragStartY = null;
    unlockPill.addEventListener('click', (e) => {
      e.stopPropagation();
      isScreenLocked = false;
      unlockPill.style.display = 'none';
      showControls();
    });
    unlockPill.addEventListener('touchstart', (e) => {
      e.stopPropagation();
      dragStartY = e.touches[0].clientY;
    }, { passive: true });
    unlockPill.addEventListener('touchmove', (e) => {
      if (dragStartY === null) return;
      const dy = e.touches[0].clientY - dragStartY;
      if (dy < 0) {
        unlockPill.style.transform = `translate(-50%, ${Math.max(-100, dy)}px)`;
      }
      if (dy < -45) {
        isScreenLocked = false;
        unlockPill.style.transform = 'translate(-50%, 0)';
        unlockPill.style.display = 'none';
        dragStartY = null;
        showControls();
      }
    }, { passive: true });
    unlockPill.addEventListener('touchend', () => {
      dragStartY = null;
      unlockPill.style.transform = 'translate(-50%, 0)';
    });
  }

  // Video Resize Mode: Fit -> Zoom -> Fill (matching PlayerActivity.kt lines 2005-2020)
  if (resizeBtn) {
    resizeBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      const labelEl = resizeBtn.querySelector('.action-label');
      if (resizeMode === 'fit') {
        resizeMode = 'zoom';
        playerEl.dataset.resize = 'zoom';
        if (labelEl) labelEl.textContent = 'Zoom';
      } else if (resizeMode === 'zoom') {
        resizeMode = 'fill';
        playerEl.dataset.resize = 'fill';
        if (labelEl) labelEl.textContent = 'Fill';
      } else {
        resizeMode = 'fit';
        playerEl.dataset.resize = 'fit';
        if (labelEl) labelEl.textContent = 'Fit';
      }
      showControls();
    });
  }

  let lastTapTime = 0;
  let lastTapX = 0;
  let singleTapTimer = null;

  function showControls() {
    if (isScreenLocked) {
      showUnlockPillPrompt();
      return;
    }
    overlay.classList.remove('hidden');
    playerEl.classList.remove('controls-hidden');
    passiveSpinner.style.display = 'none';
    clearTimeout(hideControlsTimer);
    if (!video.paused) {
      hideControlsTimer = setTimeout(() => {
        if (!isDraggingScrubber && !modalsContainer.classList.contains('active')) {
          overlay.classList.add('hidden');
          playerEl.classList.add('controls-hidden');
          if (isBufferingOrExtracting) passiveSpinner.style.display = 'flex';
        }
      }, 3500);
    }
  }

  function toggleControlsVisibility() {
    if (isScreenLocked) {
      showUnlockPillPrompt();
      return;
    }
    if (overlay.classList.contains('hidden')) {
      showControls();
    } else {
      overlay.classList.add('hidden');
      playerEl.classList.add('controls-hidden');
      if (isBufferingOrExtracting) passiveSpinner.style.display = 'flex';
      clearTimeout(hideControlsTimer);
    }
  }

  // Trigger Netflix 10s Seek with cumulative seconds & 360° icon rotation (matching PlayerActivity.kt lines 1051-1081)
  function triggerSeek(isForward, fromDoubleTap = false) {
    if (!Number.isFinite(video.duration) || video.duration <= 0) return;
    const delta = isForward ? 10 : -10;
    video.currentTime = Math.max(0, Math.min(video.duration, video.currentTime + delta));

    const dir = isForward ? 1 : -1;
    if (seekFeedbackDirection === dir) {
      seekFeedbackSeconds += 10;
    } else {
      seekFeedbackDirection = dir;
      seekFeedbackSeconds = 10;
    }

    // Rotate circular arrow SVG 360deg
    const targetBtn = isForward ? forwardBtn : rewindBtn;
    const svgEl = targetBtn?.querySelector('.nf-seek-svg');
    if (svgEl) {
      svgEl.classList.remove('rotate-cw', 'rotate-ccw');
      void svgEl.offsetWidth;
      svgEl.classList.add(isForward ? 'rotate-cw' : 'rotate-ccw');
    }

    // Show inline cumulative feedback next to button
    if (seekInlineLeft && seekInlineRight) {
      if (dir === -1) {
        seekInlineLeft.textContent = `-${seekFeedbackSeconds}`;
        seekInlineLeft.style.display = 'inline-block';
        seekInlineRight.style.display = 'none';
      } else {
        seekInlineRight.textContent = `+${seekFeedbackSeconds}`;
        seekInlineRight.style.display = 'inline-block';
        seekInlineLeft.style.display = 'none';
      }
    }

    // Show floating side feedback when double-tapping
    if (fromDoubleTap) {
      const floatEl = isForward ? seekFloatingRight : seekFloatingLeft;
      const otherEl = isForward ? seekFloatingLeft : seekFloatingRight;
      if (otherEl) otherEl.style.display = 'none';
      if (floatEl) {
        const txt = floatEl.querySelector('.seek-floating-text');
        if (txt) txt.textContent = isForward ? `+${seekFeedbackSeconds}` : `-${seekFeedbackSeconds}`;
        floatEl.style.display = 'flex';
      }
    } else {
      showControls();
    }

    clearTimeout(seekFeedbackTimer);
    seekFeedbackTimer = setTimeout(() => {
      seekFeedbackDirection = 0;
      seekFeedbackSeconds = 0;
      if (seekInlineLeft) seekInlineLeft.style.display = 'none';
      if (seekInlineRight) seekInlineRight.style.display = 'none';
      if (seekFloatingLeft) seekFloatingLeft.style.display = 'none';
      if (seekFloatingRight) seekFloatingRight.style.display = 'none';
    }, 1100);
  }

  playerEl.addEventListener('mousemove', () => {
    if (!isScreenLocked) showControls();
  });

  // Mobile & desktop tap handling: tap toggles controls, double-tap seeks 10s
  playerEl.addEventListener('click', (e) => {
    if (
      e.target.closest('.custom-player-sheet') ||
      e.target.closest('.custom-player-scrubber-container') ||
      e.target.closest('.custom-player-unlock-pill') ||
      e.target.closest('button')
    ) {
      return;
    }

    if (isScreenLocked) {
      showUnlockPillPrompt();
      return;
    }

    if (modalsContainer.classList.contains('active')) {
      closeModal();
      return;
    }

    const rect = playerEl.getBoundingClientRect();
    const clickX = e.clientX - rect.left;
    const width = rect.width;
    const now = Date.now();

    if (now - lastTapTime < 320 && Math.abs(clickX - lastTapX) < 140) {
      clearTimeout(singleTapTimer);
      singleTapTimer = null;
      lastTapTime = 0;

      if (clickX < width * 0.42) {
        triggerSeek(false, true);
      } else if (clickX > width * 0.58) {
        triggerSeek(true, true);
      } else {
        togglePlay();
      }
      return;
    }

    lastTapTime = now;
    lastTapX = clickX;

    clearTimeout(singleTapTimer);
    singleTapTimer = setTimeout(() => {
      singleTapTimer = null;
      toggleControlsVisibility();
    }, 230);
  });

  function updatePlayState() {
    const isPlaying = !video.paused;
    iconPlay.style.display = isPlaying ? 'none' : 'block';
    iconPause.style.display = isPlaying ? 'block' : 'none';
    if (isPlaying) showControls();
    else if (!isScreenLocked) {
      overlay.classList.remove('hidden');
      playerEl.classList.remove('controls-hidden');
    }
  }

  function togglePlay() {
    if (video.paused) {
      video.play().catch(() => {
        updatePlayState();
      });
    } else {
      video.pause();
    }
    updatePlayState();
  }

  playBtn.addEventListener('click', (e) => { e.stopPropagation(); togglePlay(); });
  rewindBtn.addEventListener('click', (e) => {
    e.stopPropagation();
    triggerSeek(false, false);
  });
  forwardBtn.addEventListener('click', (e) => {
    e.stopPropagation();
    triggerSeek(true, false);
  });

  // Next Episode button (TV)
  if (nextEpBtn) {
    nextEpBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      const nextEp = currentEpisode + 1;
      if (onEpisodeChange) {
        onEpisodeChange(currentSeason, nextEp);
      }
    });
  }

  // Auto-play next episode when one finishes
  video.addEventListener('ended', () => {
    if (isTv && nextEpBtn) nextEpBtn.click();
  });

  // Toggle Remaining vs Current/Total time on tap
  timeDisplay.addEventListener('click', (e) => {
    e.stopPropagation();
    showRemainingTime = !showRemainingTime;
    updateTimeLabel();
  });

  function updateTimeLabel() {
    if (!Number.isFinite(video.duration) || video.duration <= 0) {
      // Unknown length (live/MSE stream): show elapsed time instead of Infinity
      timeDisplay.textContent = formatTime(video.currentTime);
      return;
    }
    if (showRemainingTime) {
      const rem = Math.max(0, video.duration - video.currentTime);
      timeDisplay.textContent = formatTime(rem);
    } else {
      timeDisplay.textContent = `${formatTime(video.currentTime)} / ${formatTime(video.duration)}`;
    }
  }

  // ── Scrubber & Time Updates ─────────────────────────────────
  video.addEventListener('timeupdate', () => {
    if (!isDraggingScrubber && Number.isFinite(video.duration) && video.duration > 0) {
      const pct = (video.currentTime / video.duration) * 100;
      scrubberPlayed.style.width = `${pct}%`;
      scrubberThumb.style.left = `${pct}%`;
      updateTimeLabel();
    }
    // Save resume position even when duration is unknown (Infinity on the MKV MSE path)
    if (video.currentTime > 5) {
      savePosition(storageKey, video.currentTime);
    }
  });

  video.addEventListener('progress', () => {
    if (Number.isFinite(video.duration) && video.duration > 0 && video.buffered.length > 0) {
      const bufferedEnd = video.buffered.end(video.buffered.length - 1);
      const pct = (bufferedEnd / video.duration) * 100;
      scrubberBuffered.style.width = `${pct}%`;
    }
  });

  function seekFromEvent(e) {
    const rect = scrubberContainer.getBoundingClientRect();
    const clientX = e.touches ? e.touches[0].clientX : e.clientX;
    const pos = Math.max(0, Math.min(1, (clientX - rect.left) / rect.width));
    if (Number.isFinite(video.duration) && video.duration > 0) {
      video.currentTime = pos * video.duration;
      scrubberPlayed.style.width = `${pos * 100}%`;
      scrubberThumb.style.left = `${pos * 100}%`;
      updateTimeLabel();
    }
  }

  scrubberContainer.addEventListener('mousedown', (e) => {
    e.stopPropagation();
    isDraggingScrubber = true;
    seekFromEvent(e);
  });
  window.addEventListener('mousemove', (e) => {
    if (isDraggingScrubber) seekFromEvent(e);
  });
  window.addEventListener('mouseup', () => {
    if (isDraggingScrubber) {
      isDraggingScrubber = false;
      showControls();
    }
  });

  scrubberContainer.addEventListener('touchstart', (e) => {
    e.stopPropagation();
    isDraggingScrubber = true;
    seekFromEvent(e);
  }, { passive: true });
  window.addEventListener('touchmove', (e) => {
    if (isDraggingScrubber) seekFromEvent(e);
  }, { passive: false });
  window.addEventListener('touchend', () => {
    if (isDraggingScrubber) {
      isDraggingScrubber = false;
      showControls();
    }
  });

  // Fullscreen (Cross-browser + iOS Safari fallback + Landscape orientation lock on mobile)
  function toggleFullscreen(e) {
    if (e) e.stopPropagation();
    const isFullscreen = document.fullscreenElement || document.webkitFullscreenElement;
    if (!isFullscreen) {
      if (playerEl.requestFullscreen) {
        playerEl.requestFullscreen().then(() => {
          if (screen.orientation && screen.orientation.lock) {
            screen.orientation.lock('landscape').catch(() => {});
          }
        }).catch(() => {
          if (video.webkitEnterFullscreen) video.webkitEnterFullscreen();
        });
      } else if (playerEl.webkitRequestFullscreen) {
        playerEl.webkitRequestFullscreen();
      } else if (video.webkitEnterFullscreen) {
        video.webkitEnterFullscreen();
      }
    } else {
      if (screen.orientation && screen.orientation.unlock) {
        try { screen.orientation.unlock(); } catch (_) {}
      }
      if (document.exitFullscreen) document.exitFullscreen();
      else if (document.webkitExitFullscreen) document.webkitExitFullscreen();
    }
  }

  fullscreenBtn.addEventListener('click', toggleFullscreen);
  if (fullscreenTopBtn) fullscreenTopBtn.addEventListener('click', toggleFullscreen);

  function onFullscreenChange() {
    const isFs = Boolean(document.fullscreenElement || document.webkitFullscreenElement);
    const enterIcon = playerEl.querySelector('.icon-fs-enter');
    const exitIcon = playerEl.querySelector('.icon-fs-exit');
    if (enterIcon && exitIcon) {
      enterIcon.style.display = isFs ? 'none' : 'block';
      exitIcon.style.display = isFs ? 'block' : 'none';
    }
    const fsLabel = fullscreenBtn.querySelector('.action-label');
    if (fsLabel) fsLabel.textContent = isFs ? 'Exit' : 'Fullscreen';
  }
  document.addEventListener('fullscreenchange', onFullscreenChange);
  document.addEventListener('webkitfullscreenchange', onFullscreenChange);

  video.addEventListener('webkitbeginfullscreen', () => {
    overlay.classList.remove('hidden');
  });
  video.addEventListener('webkitendfullscreen', () => {
    updatePlayState();
  });

  // Picture in Picture
  if (document.pictureInPictureEnabled) {
    pipBtn.addEventListener('click', async (e) => {
      e.stopPropagation();
      try {
        if (document.pictureInPictureElement) {
          await document.exitPictureInPicture();
        } else {
          await video.requestPictureInPicture();
        }
      } catch (err) {
        console.warn('PiP error:', err);
      }
    });
  } else {
    pipBtn.style.display = 'none';
  }

  // ── Cast to TV: Chromecast / Android TV (Remote Playback API) & AirPlay (Safari) ──
  // A TV fetches the stream URL itself, so casting only works with a directly fetchable
  // URL. Every playback URL here goes through /api/stream-proxy (cors=1, 206 + CORS),
  // which also applies required upstream headers server-side - so proxied streams are
  // castable. MSE pipelines (hls.js, MKV remux) cannot be remoted themselves, so the TV
  // gets the underlying stream URL through a hidden probe element. Limits: the default
  // cast receiver cannot send custom headers and does not get our subtitle/audio picks.
  let castProbe = null;
  let castWatchId = null;
  let castAvailable = false;
  let airplayAvailable = false;
  let isCasting = false;
  let pendingCastStartAt = 0;
  const forceCastBtn = (() => { try { return localStorage.getItem('spytube.cast') === 'force'; } catch (_) { return false; } })();

  function updateCastBtnVisibility() {
    castBtn.style.display = (castAvailable || airplayAvailable || forceCastBtn) ? 'flex' : 'none';
  }

  function setCastingState(on) {
    isCasting = on;
    castBtn.classList.toggle('cast-active', on);
    castBtn.title = on ? 'Casting to TV (tap to manage)' : 'Cast to TV';
    if (on) {
      statusText.textContent = 'Playing on TV';
      statusText.style.display = 'inline-block';
    } else if (statusText.textContent === 'Playing on TV' || statusText.textContent === 'Connecting to TV...') {
      statusText.textContent = '';
      statusText.style.display = 'none';
    }
  }

  function resumeFromCast() {
    const resumeT = castProbe && castProbe.currentTime > 1 ? castProbe.currentTime : 0;
    setCastingState(false);
    if (resumeT > 1 && (mkvMseInstance || hls) && allSources[currentSourceIndex]) {
      // MSE pipelines do not track the TV's position - reload the same source at it
      loadSource(allSources[currentSourceIndex], resumeT, true);
    } else {
      if (resumeT > 1) { try { video.currentTime = resumeT; } catch (_) {} }
      video.play().catch(() => {});
    }
  }

  function ensureCastProbe() {
    if (castProbe) return castProbe;
    castProbe = document.createElement('video');
    castProbe.style.display = 'none';
    castProbe.setAttribute('aria-hidden', 'true');
    castProbe.preload = 'metadata';
    playerEl.appendChild(castProbe);
    castProbe.remote.addEventListener('connecting', () => {
      statusText.textContent = 'Connecting to TV...';
      statusText.style.display = 'inline-block';
    });
    castProbe.remote.addEventListener('connect', () => {
      setCastingState(true);
      try { video.pause(); } catch (_) {}
      showControls();
      // m3u8 probes never fire loadedmetadata in Chrome - seek the receiver on connect instead
      if (pendingCastStartAt > 1) {
        try { castProbe.currentTime = pendingCastStartAt; } catch (_) {}
        pendingCastStartAt = 0;
      }
    });
    castProbe.remote.addEventListener('disconnect', () => resumeFromCast());
    return castProbe;
  }

  function onCastClick(e) {
    e.stopPropagation();
    // AirPlay (Safari/iOS): system target picker on the main video element.
    // Safari can AirPlay MSE content itself, and playback is native on iOS anyway.
    if (typeof video.webkitShowPlaybackTargetPicker === 'function' &&
        (airplayAvailable || !(video.remote && typeof video.remote.prompt === 'function'))) {
      video.webkitShowPlaybackTargetPicker();
      return;
    }
    if (!(video.remote && typeof video.remote.prompt === 'function')) return;
    if (isCasting) {
      // Re-open the picker so the user can stop casting or switch device
      castProbe.remote.prompt().catch(() => {});
      return;
    }
    if (!currentCastUrl) {
      statusText.textContent = 'Stream still loading - try again in a moment';
      statusText.style.display = 'inline-block';
      return;
    }
    ensureCastProbe();
    if (castProbe.getAttribute('src') !== currentCastUrl) {
      castProbe.src = currentCastUrl;
    }
    pendingCastStartAt = video.currentTime > 1 ? video.currentTime : 0;
    const syncTime = () => {
      try {
        if (pendingCastStartAt > 1) {
          castProbe.currentTime = pendingCastStartAt;
          pendingCastStartAt = 0;
        }
      } catch (_) {}
    };
    if (castProbe.readyState >= 1) syncTime();
    else castProbe.addEventListener('loadedmetadata', syncTime, { once: true });
    castProbe.remote.prompt().catch((err) => {
      if (err && (err.name === 'NotAllowedError' || err.name === 'AbortError')) return; // picker cancelled
      console.warn('Cast prompt failed:', err);
      statusText.textContent = 'Could not start casting';
      statusText.style.display = 'inline-block';
    });
  }

  castBtn.addEventListener('click', onCastClick);

  // Chromecast / Android TV availability (Chrome, Edge, Android Chrome)
  if (video.remote && typeof video.remote.watchAvailability === 'function') {
    ensureCastProbe();
    castProbe.remote.watchAvailability((available) => {
      castAvailable = Boolean(available);
      updateCastBtnVisibility();
    }).then((id) => { castWatchId = id; }).catch(() => { /* remote playback unsupported */ });
  }

  // AirPlay availability (Safari / iOS)
  if (window.WebKitPlaybackTargetAvailabilityEvent && typeof video.webkitShowPlaybackTargetPicker === 'function') {
    video.addEventListener('webkitplaybacktargetavailabilitychanged', (ev) => {
      airplayAvailable = ev.availability === 'available';
      updateCastBtnVisibility();
    });
  }
  updateCastBtnVisibility();

  // ── Liquid Glass Floating Windows (matching GlassWindow & SheetRow in PlayerActivity.kt) ──
  function setActiveActionBtn(activeBtn) {
    [speedBtn, qualityBtn, subsBtn, episodesBtn].forEach(btn => {
      if (btn) btn.classList.toggle('active', btn === activeBtn);
    });
  }

  function closeModal() {
    modalsContainer.innerHTML = '';
    modalsContainer.classList.remove('active');
    setActiveActionBtn(null);
    showControls();
  }

  function getHeaderIconSvg(type) {
    switch (type) {
      case 'quality':
        return `<svg viewBox="0 0 24 24"><path fill="#E50914" d="M19 4H5c-1.11 0-2 .9-2 2v12c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zm-8 11H9.5v-2h-2v2H6V9h1.5v2.5h2V9H11v6zm7-1c0 .55-.45 1-1 1h-.75v1.5h-1.5V15H14c-.55 0-1-.45-1-1v-4c0-.55.45-1 1-1h3c.55 0 1 .45 1 1v4zm-3.5-.5h2v-3h-2v3z"/></svg>`;
      case 'subs':
        return `<svg viewBox="0 0 24 24"><path fill="#E50914" d="M20 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zM4 12h4v2H4v-2zm10 6H4v-2h10v2zm6 0h-4v-2h4v2zm0-4H10v-2h10v2z"/></svg>`;
      case 'speed':
        return `<svg viewBox="0 0 24 24"><path fill="#E50914" d="M20.38 8.57l-1.23 1.85a8 8 0 0 1-.22 7.58H5.07A8 8 0 0 1 15.58 6.85l1.85-1.23A10 10 0 0 0 3.35 19a2 2 0 0 0 1.72 1h13.85a2 2 0 0 0 1.74-1 10 10 0 0 0-.27-10.44zm-9.79 6.84a2 2 0 0 0 2.83 0l5.66-8.49-8.49 5.66a2 2 0 0 0 0 2.83z"/></svg>`;
      case 'episodes':
        return `<svg viewBox="0 0 24 24"><path fill="#E50914" d="M11.99 18.54l-7.37-5.73L3 14.07l9 7 9-7-1.63-1.27-7.38 5.74zM12 16l7.36-5.73L21 9l-9-7-9 7 1.63 1.27L12 16z"/></svg>`;
      default:
        return '';
    }
  }

  function renderCheckBadge() {
    return `
      <span class="sheet-row-check">
        <svg viewBox="0 0 24 24"><path fill="#fff" d="M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z"/></svg>
      </span>
    `;
  }

  function showModal(titleText, iconType, sizeClass, contentHtml, onRender, triggerBtn = null) {
    modalsContainer.innerHTML = '';
    modalsContainer.classList.add('active');
    setActiveActionBtn(triggerBtn);
    clearTimeout(hideControlsTimer);

    const modal = document.createElement('div');
    modal.className = `custom-player-sheet ${sizeClass || ''}`;
    modal.innerHTML = `
      <div class="custom-player-sheet-specular"></div>
      <div class="custom-player-sheet-header">
        <div class="custom-player-sheet-header-left">
          <div class="custom-player-sheet-icon-badge">${getHeaderIconSvg(iconType)}</div>
          <span class="custom-player-sheet-title">${titleText}</span>
        </div>
        <button class="custom-player-sheet-close" title="Close">✕</button>
      </div>
      <div class="custom-player-sheet-content">
        ${contentHtml}
      </div>
    `;

    modal.querySelector('.custom-player-sheet-close').addEventListener('click', (e) => {
      e.stopPropagation();
      closeModal();
    });
    modal.addEventListener('click', (e) => e.stopPropagation());
    modalsContainer.onclick = (e) => {
      if (e.target === modalsContainer) closeModal();
    };
    modalsContainer.appendChild(modal);

    if (onRender) onRender(modal);
  }

  // Speed Selector (matching SheetType.Speed in PlayerActivity.kt lines 2217-2241)
  const speeds = [0.5, 0.75, 1, 1.25, 1.5, 2];
  speedBtn.addEventListener('click', (e) => {
    e.stopPropagation();
    showModal('Playback Speed', 'speed', 'sheet-sm', `
      <div class="custom-player-list">
        ${speeds.map(s => {
          const isAct = video.playbackRate === s;
          return `
            <div class="custom-player-item ${isAct ? 'active' : ''}" data-speed="${s}">
              <div class="sheet-row-text-col">
                <div class="sheet-row-title">${s === 1 ? '1X (Normal)' : `${s}X`}</div>
              </div>
              ${isAct ? renderCheckBadge() : ''}
            </div>
          `;
        }).join('')}
      </div>
    `, (modal) => {
      modal.querySelectorAll('[data-speed]').forEach(item => {
        item.addEventListener('click', () => {
          const spd = parseFloat(item.dataset.speed);
          video.playbackRate = spd;
          const lbl = speedBtn.querySelector('.action-label');
          if (lbl) lbl.textContent = `Speed (${spd}x)`;
          closeModal();
        });
      });
    }, speedBtn);
  });

  // ── Real Available Quality & Audio Engines ─────────────────
  function normalizeLanguageName(rawName, langCode) {
    const combined = `${rawName || ''} ${langCode || ''}`.toLowerCase();
    if (combined.includes('hindi') || combined.includes('hin') || langCode === 'hi') return 'Hindi';
    if (combined.includes('english') || combined.includes('eng') || langCode === 'en') return 'English';
    if (combined.includes('tamil') || combined.includes('tam') || langCode === 'ta') return 'Tamil';
    if (combined.includes('telugu') || combined.includes('tel') || langCode === 'te') return 'Telugu';
    if (combined.includes('bengali') || combined.includes('ben') || langCode === 'bn') return 'Bengali';
    if (combined.includes('malayalam') || combined.includes('mal') || langCode === 'ml') return 'Malayalam';
    if (combined.includes('kannada') || combined.includes('kan') || langCode === 'kn') return 'Kannada';
    if (combined.includes('marathi') || combined.includes('mar') || langCode === 'mr') return 'Marathi';
    if (combined.includes('gujarati') || combined.includes('guj') || langCode === 'gu') return 'Gujarati';
    if (combined.includes('punjabi') || combined.includes('pan') || langCode === 'pa') return 'Punjabi';
    if (combined.includes('spanish') || combined.includes('spa') || langCode === 'es') return 'Spanish';
    if (combined.includes('french') || combined.includes('fra') || combined.includes('fre') || langCode === 'fr') return 'French';
    if (combined.includes('german') || combined.includes('ger') || combined.includes('deu') || langCode === 'de') return 'German';
    if (combined.includes('japanese') || combined.includes('jpn') || langCode === 'ja') return 'Japanese';
    if (combined.includes('korean') || combined.includes('kor') || langCode === 'ko') return 'Korean';
    if (combined.includes('chinese') || combined.includes('zho') || combined.includes('chi') || langCode === 'zh') return 'Chinese';
    if (rawName && rawName.trim() && rawName !== 'Default') {
      return rawName.trim().charAt(0).toUpperCase() + rawName.trim().slice(1);
    }
    if (langCode && langCode.trim()) return langCode.trim().toUpperCase();
    return null;
  }

  function normalizeQualityLabel(h, rawQuality = '') {
    const height = h || (rawQuality ? (parseInt(rawQuality, 10) || 0) : 0);
    const qLower = (rawQuality || '').toLowerCase();
    if (height >= 1900 || qLower.includes('2160') || qLower.includes('4k')) return '2160p (4K)';
    if (height >= 1350 || qLower.includes('1440') || qLower.includes('2k')) return '1440p';
    if (height >= 950 || qLower.includes('1080') || qLower.includes('fhd')) return '1080p';
    if (height >= 650 || qLower.includes('720') || (qLower.includes('hd') && !qLower.includes('hdhub'))) return '720p';
    if (height >= 420 || qLower.includes('480') || qLower.includes('sd')) return '480p';
    if (height >= 300 || qLower.includes('360')) return '360p';
    if (height > 0) return `${height}p`;
    if (rawQuality && rawQuality !== 'Auto') return rawQuality;
    return null;
  }

  function getQualityHeight(normQuality) {
    if (!normQuality || normQuality === 'Auto') return 0;
    if (normQuality.includes('2160') || normQuality.includes('4K')) return 2160;
    if (normQuality.includes('1440')) return 1440;
    if (normQuality.includes('1080')) return 1080;
    if (normQuality.includes('720')) return 720;
    if (normQuality.includes('480')) return 480;
    if (normQuality.includes('360')) return 360;
    return parseInt(normQuality, 10) || 0;
  }

  function parseSizeToMB(sz) {
    if (!sz) return 0;
    const m = String(sz).match(/(\d+(?:\.\d+)?)\s*(GB|MB)/i);
    if (!m) return 0;
    const val = parseFloat(m[1]);
    return m[2].toUpperCase() === 'GB' ? val * 1024 : val;
  }

  function isSourceAudioCompatible(src, targetAudio) {
    if (!src.language || src.language === 'Default' || !targetAudio || targetAudio === 'Default') return true;
    const sLang = src.language.toLowerCase();
    const aLang = targetAudio.toLowerCase();
    return sLang.includes(aLang) || aLang.includes(sLang);
  }

  function setQualityButtonLabel(text) {
    const lbl = qualityBtn.querySelector('.action-label');
    if (lbl) lbl.textContent = (!text || text === 'Auto') ? 'Quality' : text;
  }

  // Returns all genuine available video qualities (SPYTube Direct 4K/1080p download streams + fast HLS streams)
  function getAvailableQualities() {
    const qMap = new Map();

    // 1. Direct Download Streams (all 4K & 1080p releases with real file size in GB/MB)
    const downloadStreams = allSources.filter(s => {
      const hasRealSize = s.size && /\b\d+(?:\.\d+)?\s*(?:GB|MB)\b/i.test(s.size);
      const isDlScraper = s.isDirectDownload || (s.scraperName && s.scraperName.includes('Direct'));
      return !s.isHls && (hasRealSize || isDlScraper);
    });

    // Show ALL available download streams in the Quality Picker so it matches the Download Modal 1-to-1
    downloadStreams.forEach((src, idx) => {
      const norm = normalizeQualityLabel(src.height, src.quality);
      if (!norm) return;
      const height = src.height || getQualityHeight(norm);
      const shortRes = height >= 2160 ? '4K' : `${height}p`;
      const sizeStr = (src.size && /\b\d+(?:\.\d+)?\s*(?:GB|MB)\b/i.test(src.size)) ? src.size : '';
      const displayLabel = sizeStr ? `${norm} • ${sizeStr}` : `${norm} (Direct)`;
      const subParts = [];
      if (src.format && src.format !== norm && src.format !== src.quality) subParts.push(src.format);
      if (src.language && src.language !== 'Default' && !subParts.some(p => p.toLowerCase().includes(src.language.toLowerCase()))) {
        subParts.push(src.language);
      }
      subParts.push('SPYTube Direct');
      const key = `dl-${norm}-${sizeStr || idx}`;

      if (!qMap.has(key)) {
        qMap.set(key, {
          id: key,
          label: displayLabel,
          shortLabel: sizeStr ? `${shortRes} • ${sizeStr}` : shortRes,
          subLabel: subParts.join(' • '),
          height,
          sizeMB: parseSizeToMB(sizeStr),
          isDownloadStream: true,
          levelIndex: -1,
          source: src
        });
      }
    });

    // 2. Internal HLS levels if multi-bitrate HLS
    if (hls && hlsLevels && hlsLevels.length > 0) {
      hlsLevels.forEach((lvl, idx) => {
        const norm = normalizeQualityLabel(lvl.height);
        const key = `std-${norm}`;
        if (norm && (!qMap.has(key) || qMap.get(key).levelIndex === -1)) {
          const height = lvl.height || getQualityHeight(norm);
          qMap.set(key, {
            id: key,
            label: norm,
            shortLabel: norm.replace(' (2160p)', '').replace(' (4K)', ''),
            subLabel: 'SPYTube Fast Stream',
            height,
            sizeMB: 0,
            isDownloadStream: false,
            levelIndex: idx,
            source: null
          });
        }
      });
    }

    // 3. Standard streaming sources (prefer fast HLS over direct MKV files)
    const stdSources = allSources.filter(s => !downloadStreams.includes(s));
    const hlsStd = stdSources.filter(s => s.isHls);
    const nonHlsStd = stdSources.filter(s => !s.isHls);
    const prioritizedStd = [...hlsStd, ...nonHlsStd];
    const exactAudioStd = prioritizedStd.filter(s => s.language && activeAudio && s.language.toLowerCase() === activeAudio.toLowerCase());
    const compatibleAudioStd = prioritizedStd.filter(s => isSourceAudioCompatible(s, activeAudio));
    const orderedStdSources = [...exactAudioStd, ...compatibleAudioStd, ...prioritizedStd];

    for (const src of orderedStdSources) {
      const norm = normalizeQualityLabel(src.height, src.quality);
      const key = `std-${norm}`;
      if (norm && !qMap.has(key)) {
        const height = src.height || getQualityHeight(norm);
        const subParts = [];
        if (src.language && src.language !== 'Default') subParts.push(src.language);
        subParts.push('SPYTube Fast Stream');

        qMap.set(key, {
          id: key,
          label: norm,
          shortLabel: norm.replace(' (2160p)', '').replace(' (4K)', ''),
          subLabel: subParts.join(' • '),
          height,
          sizeMB: 0,
          isDownloadStream: false,
          levelIndex: -1,
          source: src
        });
      }
    }

    return Array.from(qMap.values()).sort((a, b) => {
      if (b.height !== a.height) return b.height - a.height;
      return (b.sizeMB || 0) - (a.sizeMB || 0);
    });
  }

  function getAvailableAudios() {
    const audioSet = new Set();

    if (hls && hls.audioTracks && hls.audioTracks.length > 0) {
      hls.audioTracks.forEach(t => {
        const norm = normalizeLanguageName(t.name, t.lang);
        if (norm) audioSet.add(norm);
      });
    }

    if (video.audioTracks && video.audioTracks.length > 0) {
      for (let i = 0; i < video.audioTracks.length; i++) {
        const t = video.audioTracks[i];
        const norm = normalizeLanguageName(t.label || t.name, t.language || t.lang);
        if (norm) audioSet.add(norm);
      }
    }

    for (const src of allSources) {
      if (src.language && src.language !== 'Default') {
        const parts = src.language.split(/[,/|•+]+/);
        for (const p of parts) {
          const norm = normalizeLanguageName(p.trim(), p.trim());
          if (norm) audioSet.add(norm);
        }
      }
    }

    const audios = Array.from(audioSet);
    return audios.length === 0 ? ['Default'] : audios;
  }

  let preferDirectStreams = false;
  const triedDirectUrls = new Set();

  function applyQuality(targetOption) {
    const isAuto = targetOption === 'Auto' || (typeof targetOption === 'object' && targetOption.id === 'Auto');
    const targetId = isAuto ? 'Auto' : (typeof targetOption === 'object' ? (targetOption.id || targetOption.label) : targetOption);
    const targetLabel = isAuto ? 'Auto' : (typeof targetOption === 'object' ? targetOption.label : targetOption);
    const targetShort = isAuto ? 'Quality' : (typeof targetOption === 'object' && targetOption.shortLabel ? targetOption.shortLabel : targetLabel.replace(' (2160p)', '').replace(' (4K)', ''));
    const targetH = isAuto ? 0 : (typeof targetOption === 'object' ? targetOption.height : getQualityHeight(targetLabel));

    activeQuality = targetId;
    setQualityButtonLabel(targetShort);

    const curTime = video.currentTime;
    const wasPlaying = !video.paused;

    if (isAuto) {
      preferDirectStreams = false;
      triedDirectUrls.clear();
      activeHlsLevel = -1;
      if (hls && hlsLevels && hlsLevels.length > 1) {
        hls.currentLevel = hlsLevels.length - 1;
        return;
      }
      const primary = allSources[0];
      if (primary && primary.url !== allSources[currentSourceIndex]?.url) {
        currentSourceIndex = 0;
        loadSource(primary, curTime, wasPlaying);
      }
      return;
    }

    if (typeof targetOption === 'object' && targetOption.isDownloadStream && targetOption.source) {
      const dlSrc = targetOption.source;
      preferDirectStreams = true;
      triedDirectUrls.clear();
      triedDirectUrls.add(dlSrc.url);
      const idx = allSources.indexOf(dlSrc);
      if (idx !== -1) currentSourceIndex = idx;
      loadSource(dlSrc, curTime, true);
      return;
    }

    preferDirectStreams = false;
    triedDirectUrls.clear();

    if (hls && hlsLevels && hlsLevels.length > 1 && targetH > 0) {
      let bestLevelIdx = -1;
      let minDiff = 99999;
      hlsLevels.forEach((lvl, idx) => {
        const diff = Math.abs((lvl.height || 0) - targetH);
        if (diff < minDiff && diff <= 50) {
          minDiff = diff;
          bestLevelIdx = idx;
        }
      });

      if (bestLevelIdx !== -1) {
        hls.currentLevel = bestLevelIdx;
        activeHlsLevel = bestLevelIdx;
        return;
      }
    }

    const matchedSrc = (typeof targetOption === 'object' && targetOption.source) || allSources.find(s => {
      const sH = s.height || getQualityHeight(s.quality);
      const qMatches = (targetH > 0 && Math.abs(sH - targetH) <= 50) || (s.quality && s.quality.includes(targetLabel));
      const langMatches = isSourceAudioCompatible(s, activeAudio);
      return qMatches && langMatches;
    }) || allSources.find(s => {
      const sH = s.height || getQualityHeight(s.quality);
      return (targetH > 0 && Math.abs(sH - targetH) <= 50) || (s.quality && s.quality.includes(targetLabel));
    });

    if (matchedSrc && matchedSrc.url !== allSources[currentSourceIndex]?.url) {
      const idx = allSources.indexOf(matchedSrc);
      if (idx !== -1) currentSourceIndex = idx;
      loadSource(matchedSrc, curTime, wasPlaying);
    }
  }

  function applyAudio(targetAudio) {
    activeAudio = targetAudio;
    const curTime = video.currentTime;
    const wasPlaying = !video.paused;

    if (hls && hls.audioTracks && hls.audioTracks.length > 1) {
      const trackIdx = hls.audioTracks.findIndex(t => {
        const norm = normalizeLanguageName(t.name, t.lang);
        return norm && norm.toLowerCase() === targetAudio.toLowerCase();
      });

      if (trackIdx !== -1) {
        hls.audioTrack = trackIdx;
        return;
      }
    }

    if (video.audioTracks && video.audioTracks.length > 1) {
      let matchedTrack = false;
      for (let i = 0; i < video.audioTracks.length; i++) {
        const t = video.audioTracks[i];
        const norm = normalizeLanguageName(t.label || t.name, t.language || t.lang);
        if (norm && (norm.toLowerCase() === targetAudio.toLowerCase() || norm.toLowerCase().includes(targetAudio.toLowerCase()))) {
          t.enabled = true;
          matchedTrack = true;
        } else {
          t.enabled = false;
        }
      }
      if (matchedTrack) return;
    }

    const currentSrc = allSources[currentSourceIndex];
    const isDirect4kOrDl = currentSrc && (currentSrc.isDirectDownload || (currentSrc.scraperName && currentSrc.scraperName.includes('Direct')) || (currentSrc.size && currentSrc.size.includes('GB')));

    if (mkvMseInstance && currentSrc && (!currentSrc.language || /dual|multi/i.test(currentSrc.language) || currentSrc.language.toLowerCase().includes(targetAudio.toLowerCase()))) {
      loadSource(currentSrc, curTime > 0 ? curTime : null, wasPlaying);
      return;
    }

    // If currently playing a direct 4K/download stream natively, and the stream contains this language, stay on 4K!
    if (isDirect4kOrDl && currentSrc.language && currentSrc.language.toLowerCase().includes(targetAudio.toLowerCase())) {
      return;
    }

    const currentTargetH = getQualityHeight(activeQuality);

    const matchedSrc = allSources.find(s => {
      const langMatches = isSourceAudioCompatible(s, targetAudio);
      const sH = s.height || getQualityHeight(s.quality);
      const qMatches = currentTargetH > 0 ? Math.abs(sH - currentTargetH) <= 50 : true;
      return langMatches && qMatches;
    }) || allSources.find(s => {
      return isSourceAudioCompatible(s, targetAudio);
    });

    if (matchedSrc && matchedSrc.url !== allSources[currentSourceIndex]?.url) {
      const idx = allSources.indexOf(matchedSrc);
      if (idx !== -1) currentSourceIndex = idx;
      loadSource(matchedSrc, curTime, wasPlaying);
    }
  }

  // Quality Selector Modal (matching SheetType.Quality in PlayerActivity.kt lines 2105-2132)
  qualityBtn.addEventListener('click', (e) => {
    e.stopPropagation();
    const realQualities = getAvailableQualities();

    showModal('Video Quality', 'quality', 'sheet-md', `
      <div class="custom-player-list">
        <div class="custom-player-item ${activeQuality === 'Auto' ? 'active' : ''}" data-quality-id="Auto">
          <div class="sheet-row-text-col">
            <div class="sheet-row-title">Auto</div>
            <div class="sheet-row-sub">Max Quality (Highest Available)</div>
          </div>
          ${activeQuality === 'Auto' ? renderCheckBadge() : ''}
        </div>
        ${realQualities.map(q => {
          const isAct = activeQuality === q.id || activeQuality === q.label || (q.source && allSources[currentSourceIndex]?.url === q.source.url && activeQuality !== 'Auto');
          return `
            <div class="custom-player-item ${isAct ? 'active' : ''}" data-quality-id="${q.id}">
              <div class="sheet-row-text-col">
                <div class="sheet-row-title">${q.label}</div>
                ${q.subLabel ? `<div class="sheet-row-sub">${q.subLabel}</div>` : ''}
              </div>
              ${isAct ? renderCheckBadge() : ''}
            </div>
          `;
        }).join('')}
      </div>
    `, (modal) => {
      modal.querySelectorAll('[data-quality-id]').forEach(item => {
        item.addEventListener('click', () => {
          try { video.play().catch(() => {}); } catch (_) {}
          const qId = item.dataset.qualityId;
          if (qId === 'Auto') {
            applyQuality('Auto');
          } else {
            const matched = realQualities.find(q => q.id === qId) || qId;
            applyQuality(matched);
          }
          closeModal();
        });
      });
    }, qualityBtn);
  });

  // Audio & Subtitles Selector Modal (matching SheetType.AudioSubtitles 2-column layout in PlayerActivity.kt lines 2134-2215)
  subsBtn.addEventListener('click', (e) => {
    e.stopPropagation();
    const audios = getAvailableAudios();

    showModal('Audio & Subtitles', 'subs', 'sheet-lg', `
      <div class="custom-player-audio-sub-grid">
        <div class="audio-sub-col">
          <div class="custom-player-sheet-section-title">AUDIO</div>
          <div class="custom-player-list">
            ${audios.map(a => {
              const isAct = activeAudio.toLowerCase() === a.toLowerCase();
              return `
                <div class="custom-player-item ${isAct ? 'active' : ''}" data-audio="${a}">
                  <div class="sheet-row-text-col">
                    <div class="sheet-row-title">${a}</div>
                  </div>
                  ${isAct ? renderCheckBadge() : ''}
                </div>
              `;
            }).join('')}
          </div>
        </div>
        <div class="audio-sub-divider"></div>
        <div class="audio-sub-col">
          <div class="custom-player-sheet-section-title">SUBTITLES</div>
          <div class="custom-player-list">
            <div class="custom-player-item ${activeSubtitle === 'Off' ? 'active' : ''}" data-sub="Off">
              <div class="sheet-row-text-col">
                <div class="sheet-row-title">Off</div>
              </div>
              ${activeSubtitle === 'Off' ? renderCheckBadge() : ''}
            </div>
            ${allSubtitles.map(sub => {
              const isAct = activeSubtitle === (sub.label || sub.lang);
              return `
                <div class="custom-player-item ${isAct ? 'active' : ''}" data-sub="${sub.label || sub.lang}" data-sub-url="${sub.url}">
                  <div class="sheet-row-text-col">
                    <div class="sheet-row-title">${sub.label || sub.lang}</div>
                  </div>
                  ${isAct ? renderCheckBadge() : ''}
                </div>
              `;
            }).join('')}
          </div>
        </div>
      </div>
    `, (modal) => {
      modal.querySelectorAll('[data-audio]').forEach(item => {
        item.addEventListener('click', () => {
          try { video.play().catch(() => {}); } catch (_) {}
          const aud = item.dataset.audio;
          applyAudio(aud);
          closeModal();
        });
      });

      modal.querySelectorAll('[data-sub]').forEach(item => {
        item.addEventListener('click', async () => {
          const subLang = item.dataset.sub;
          const subUrl = item.dataset.subUrl;
          activeSubtitle = subLang;
          applySubtitle(subLang, subUrl);
          closeModal();
        });
      });
    }, subsBtn);
  });

  // Episodes Selector Modal (matching SheetType.Episodes & EpisodeItemRow in PlayerActivity.kt lines 2243-2300, 2649-2802)
  if (episodesBtn) {
    episodesBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      showModal(`Episodes • Season ${currentSeason}`, 'episodes', 'sheet-xl', `
        <div class="custom-player-list episodes-sheet-list">
          ${episodesList.length === 0 ? `
            <div style="padding:32px;text-align:center;color:rgba(255,255,255,0.6)">Loading episodes...</div>
          ` : episodesList.map(ep => {
            const epNum = ep.episode_number || ep.episodeNumber;
            const isCurrent = epNum === currentEpisode;
            const epTitle = ep.name ? `${epNum}. ${ep.name}` : `Episode ${epNum}`;
            const stillPath = ep.still_path || ep.stillPath;
            const thumbUrl = stillPath
              ? (stillPath.startsWith('http') ? stillPath : `https://image.tmdb.org/t/p/w300${stillPath}`)
              : '';
            const runtime = ep.runtime ? `${ep.runtime}m` : '';
            return `
              <div class="player-episode-row ${isCurrent ? 'active' : ''}" data-ep="${epNum}">
                <div class="player-ep-thumb">
                  ${thumbUrl ? `<img src="${thumbUrl}" alt="${epTitle}" loading="lazy">` : `<div class="player-ep-thumb-fallback"><svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><polygon points="5 3 19 12 5 21 5 3"/></svg></div>`}
                  <div class="player-ep-thumb-grad"></div>
                  ${isCurrent ? `
                    <div class="player-ep-playing-badge">
                      <svg viewBox="0 0 24 24"><path fill="#fff" d="M8 5v14l11-7z"/></svg>
                    </div>
                  ` : (runtime ? `<span class="player-ep-runtime">${runtime}</span>` : '')}
                </div>
                <div class="player-ep-info">
                  <div class="player-ep-title-row">
                    ${isCurrent ? `<span class="player-ep-now-tag">NOW PLAYING</span>` : ''}
                    <span class="player-ep-title">${epTitle}</span>
                  </div>
                  ${ep.overview ? `<div class="player-ep-overview">${ep.overview}</div>` : ''}
                </div>
              </div>
            `;
          }).join('')}
        </div>
      `, (modal) => {
        modal.querySelectorAll('[data-ep]').forEach(item => {
          item.addEventListener('click', () => {
            const epNum = parseInt(item.dataset.ep, 10);
            closeModal();
            if (epNum !== currentEpisode && onEpisodeChange) {
              onEpisodeChange(currentSeason, epNum);
            }
          });
        });
      }, episodesBtn);
    });
  }

  // ── Subtitle Engine (Netflix Pill Overlay) ─────────────────
  async function applySubtitle(lang, url) {
    const existingTracks = video.querySelectorAll('track');
    existingTracks.forEach(t => t.remove());
    subtitleDisplay.innerHTML = '';

    if (lang === 'Off' || !url) {
      return;
    }

    try {
      const res = await fetch(url);
      const text = await res.text();
      let vtt = text;
      if (!text.startsWith('WEBVTT')) {
        vtt = 'WEBVTT\n\n' + text
          .replace(/\r\n|\r/g, '\n')
          .replace(/(\d{2}:\d{2}:\d{2}),(\d{3})/g, '$1.$2');
      }

      const blob = new Blob([vtt], { type: 'text/vtt' });
      const blobUrl = URL.createObjectURL(blob);
      const track = document.createElement('track');
      track.kind = 'subtitles';
      track.label = lang;
      track.srclang = lang;
      track.src = blobUrl;
      track.default = true;
      video.appendChild(track);
      track.track.mode = 'hidden'; // Render via our custom Netflix pill overlay

      track.track.addEventListener('cuechange', () => {
        const activeCues = track.track.activeCues;
        if (activeCues && activeCues.length > 0) {
          const lines = Array.from(activeCues).map(c => c.text).join('<br>');
          subtitleDisplay.innerHTML = `<span class="custom-player-subtitle-pill">${lines}</span>`;
        } else {
          subtitleDisplay.innerHTML = '';
        }
      });
    } catch (err) {
      console.warn('Subtitle fetch error:', err);
    }
  }

  // ── Source Loader & Hls.js ──────────────────────────────────
  let streamLoadTimeout = null;
  let currentCastUrl = null; // absolute, directly-fetchable URL of the current source (for casting)
  let nativeListenersCleanup = null;
  let loadGen = 0;

  function cleanupMedia() {
    loadGen++;
    currentCastUrl = null;
    clearTimeout(streamLoadTimeout);
    streamLoadTimeout = null;
    if (typeof nativeListenersCleanup === 'function') {
      nativeListenersCleanup();
      nativeListenersCleanup = null;
    }
    if (mkvMseInstance) {
      try { mkvMseInstance.destroy(); } catch (_) {}
      mkvMseInstance = null;
    }
    if (hls) {
      try { hls.stopLoad(); } catch (_) {}
      try { hls.detachMedia(); } catch (_) {}
      try { hls.destroy(); } catch (_) {}
      hls = null;
    }
    try {
      video.pause();
      video.removeAttribute('src');
      video.load();
    } catch (_) {}
  }

  function loadSource(source, restoreTime = null, autoPlay = true) {
    if (!source || !source.url) return;
    const streamUrl = source.url;
    try { currentCastUrl = new URL(streamUrl, window.location.origin).href; } catch (_) {}
    if (castProbe && !isCasting) { try { castProbe.src = currentCastUrl; } catch (_) {} }
    setLoadingState(true, `Connecting to ${source.quality || 'HD'} stream...`);
    errorWrap.style.display = 'none';

    cleanupMedia();
    const myGen = loadGen;
    hlsLevels = [];
    activeHlsLevel = -1;

    const savedPos = (restoreTime !== null && restoreTime !== undefined && restoreTime > 0)
      ? restoreTime
      : (getPosition(storageKey) || 0);
    let hasResolved = false;
    let usingMkvMse = false;

    const isIOS = /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);

    const onPlaybackReady = () => {
      if (myGen !== loadGen || hasResolved) return;
      hasResolved = true;
      clearTimeout(streamLoadTimeout);
      setLoadingState(false, '');

      if (source && source.size && /\b\d+(?:\.\d+)?\s*(?:GB|MB)\b/i.test(source.size)) {
        const h = source.height || getQualityHeight(source.quality) || 1080;
        const shortRes = h >= 2160 ? '4K' : `${h}p`;
        activeQuality = source.id || source.url;
        setQualityButtonLabel(`${shortRes} • ${source.size}`);
      }

      if (savedPos > 0 && !usingMkvMse) {
        try { video.currentTime = savedPos; } catch (_) {}
      }

      if (autoPlay) {
        const playPromise = video.play();
        if (playPromise !== undefined) {
          playPromise.catch(async (playErr) => {
            console.log('Autoplay prevented by mobile browser policy, attempting muted play:', playErr);
            try {
              video.muted = true;
              await video.play();
              video.muted = false;
            } catch (err2) {
              console.log('Muted play also blocked, revealing controls:', err2);
              setLoadingState(false, '');
              overlay.classList.remove('hidden');
              playerEl.classList.remove('controls-hidden');
              updatePlayState();
            }
          });
        }
      }
      updatePlayState();
    };

    const onPlaybackFail = (reason) => {
      if (myGen !== loadGen || hasResolved) return;
      hasResolved = true;
      clearTimeout(streamLoadTimeout);
      console.warn(`Source #${currentSourceIndex} failed (${reason}):`, source);
      tryNextSource();
    };

    const isHls = source.isHls || (streamUrl && (streamUrl.includes('.m3u8') || streamUrl.includes('playlist')));

    const timeoutMs = isHls ? 9000 : 25000;
    streamLoadTimeout = setTimeout(() => {
      if (isIOS && video.readyState === 0 && !video.error && !source.__iosRetried) {
        source.__iosRetried = true;
        setLoadingState(true, 'Still loading...');
        streamLoadTimeout = setTimeout(() => onPlaybackFail('Connection timeout (iOS extra wait)'), 15000);
        return;
      }
      onPlaybackFail(`Connection timeout (${timeoutMs / 1000}s)`);
    }, timeoutMs);

    if (isHls && Hls.isSupported()) {
      hls = new Hls({
        ...(window.__spyProxyRouter && Hls.DefaultConfig && Hls.DefaultConfig.loader ? { loader: window.__spyProxyRouter.wrapLoader(Hls.DefaultConfig.loader) } : {}),
        enableWorker: true,
        lowLatencyMode: true,
        backBufferLength: 90,
        manifestLoadingMaxRetry: 1,
        manifestLoadingRetryDelay: 500,
        manifestLoadingMaxRetryTimeout: 3000,
        levelLoadingMaxRetry: 1,
        fragLoadingMaxRetry: 1
      });

      hls.loadSource(streamUrl);
      hls.attachMedia(video);

      hls.on(Hls.Events.MANIFEST_PARSED, (event, data) => {
        hlsLevels = data.levels || [];

        // Force max quality / highest bitrate level available (no auto bitrate starting low)
        if (hlsLevels.length > 0) {
          const maxLevel = hlsLevels.length - 1;
          if (activeQuality === 'Auto' || !activeQuality) {
            hls.currentLevel = maxLevel;
            hls.startLevel = maxLevel;
            hls.autoLevelCapping = -1;
          } else {
            const targetH = getQualityHeight(activeQuality);
            if (targetH > 0) {
              let bestIdx = -1;
              let minDiff = 99999;
              hlsLevels.forEach((lvl, idx) => {
                const diff = Math.abs((lvl.height || 0) - targetH);
                if (diff < minDiff && diff <= 50) {
                  minDiff = diff;
                  bestIdx = idx;
                }
              });
              if (bestIdx !== -1) {
                hls.currentLevel = bestIdx;
                activeHlsLevel = bestIdx;
              }
            }
          }
        }

        if (hls.audioTracks && hls.audioTracks.length > 1 && activeAudio) {
          const trackIdx = hls.audioTracks.findIndex(t => {
            const norm = normalizeLanguageName(t.name, t.lang);
            return norm && norm.toLowerCase() === activeAudio.toLowerCase();
          });
          if (trackIdx !== -1) {
            hls.audioTrack = trackIdx;
          }
        }

        onPlaybackReady();
      });

      hls.on(Hls.Events.AUDIO_TRACKS_UPDATED, () => {
        if (hls && hls.audioTracks && hls.audioTracks.length > 1 && activeAudio) {
          const trackIdx = hls.audioTracks.findIndex(t => {
            const norm = normalizeLanguageName(t.name, t.lang);
            return norm && norm.toLowerCase() === activeAudio.toLowerCase();
          });
          if (trackIdx !== -1) {
            hls.audioTrack = trackIdx;
          }
        }
      });

      hls.on(Hls.Events.LEVEL_SWITCHED, (event, data) => {
        const lvl = hls && hls.levels ? hls.levels[data.level] : null;
        if (lvl && lvl.height) {
          if (activeQuality !== 'Auto') {
            setQualityButtonLabel(normalizeQualityLabel(lvl.height).replace(' (2160p)', '').replace(' (4K)', ''));
          }
        }
      });

      hls.on(Hls.Events.ERROR, (_, data) => {
        if (data.fatal) {
          switch (data.type) {
            case Hls.ErrorTypes.MEDIA_ERROR:
              try {
                hls.recoverMediaError();
              } catch (_) {
                onPlaybackFail('Media recovery failed');
              }
              break;
            default:
              onPlaybackFail(data.details || 'Fatal HLS error');
              break;
          }
        }
      });
    } else if (isHls && video.canPlayType('application/vnd.apple.mpegurl')) {
      const onLoaded = () => onPlaybackReady();
      const onError = () => onPlaybackFail('Native video error: ' + (video.error ? video.error.code : 'unknown'));

      video.addEventListener('loadedmetadata', onLoaded, { once: true });
      video.addEventListener('canplay', onLoaded, { once: true });
      video.addEventListener('error', onError, { once: true });

      nativeListenersCleanup = () => {
        video.removeEventListener('loadedmetadata', onLoaded);
        video.removeEventListener('canplay', onLoaded);
        video.removeEventListener('error', onError);
      };

      video.src = streamUrl;
      video.load();

      if (isIOS) {
        setTimeout(() => {
          if (!hasResolved) {
            setLoadingState(false, '');
            overlay.classList.remove('hidden');
            playerEl.classList.remove('controls-hidden');
          }
        }, 1200);
      }
    } else {
      let triedMkvMse = false;
      let finalVideoUrlRef = streamUrl;

      const looksLikeMkv = (u) => {
        const hay = `${u || ''} ${source.rawLabel || ''} ${source.format || ''} ${source.downloadUrl || ''}`;
        return Boolean(source.isDirectDownload) ||
          /\.mkv\b|%2Emkv|matroska|x265|hevc|remux|bluray|web-?dl/i.test(hay) ||
          /cloudflarestorage\.com|\.r2\.dev|hubcloud|gpdl\./i.test(u || '');
      };

      const startMkvMse = async () => {
        triedMkvMse = true;
        usingMkvMse = true;
        if (typeof nativeListenersCleanup === 'function') {
          nativeListenersCleanup();
          nativeListenersCleanup = null;
        }
        let extendedForSw = false;
        const armMkvTimeout = (ms) => {
          clearTimeout(streamLoadTimeout);
          streamLoadTimeout = setTimeout(() => {
            onPlaybackFail(`MKV stream connection timeout (${Math.round(ms / 1000)}s)`);
          }, ms);
        };
        armMkvTimeout(45000);
        setLoadingState(true, 'Opening full-quality MKV stream...');
        const { createMkvMsePlayer } = await import('../utils/mkv-mse-player.js');
        if (myGen !== loadGen || hasResolved) return;
        const inst = await createMkvMsePlayer({
          video,
          url: finalVideoUrlRef,
          preferredAudio: activeAudio || 'Hindi',
          startTime: savedPos,
          onReady: () => onPlaybackReady(),
          onError: (err) => {
            onPlaybackFail(err?.message || 'MKV playback error');
          },
          onStatus: (msg) => {
            if (myGen !== loadGen || hasResolved) return;
            armMkvTimeout(extendedForSw ? 50000 : 45000);
            if (!extendedForSw && /software|wasm|decoder/i.test(msg || '')) {
              extendedForSw = true;
              armMkvTimeout(50000);
            }
            setLoadingState(true, msg);
          },
        });
        if (myGen !== loadGen) {
          try { inst?.destroy?.(); } catch (_) {}
          return;
        }
        mkvMseInstance = inst;
      };

      const startNative = () => {
        usingMkvMse = false;
        const onDirectLoaded = () => {
          if (video.audioTracks && video.audioTracks.length > 1 && activeAudio) {
            for (let i = 0; i < video.audioTracks.length; i++) {
              const t = video.audioTracks[i];
              const norm = normalizeLanguageName(t.label || t.name, t.language || t.lang);
              t.enabled = Boolean(norm && (norm.toLowerCase() === activeAudio.toLowerCase() || norm.toLowerCase().includes(activeAudio.toLowerCase())));
            }
          }
          onPlaybackReady();
        };
        const onError = async () => {
          if (myGen !== loadGen || !video.getAttribute('src')) return;
          if (!triedMkvMse && typeof MediaSource !== 'undefined') {
            try {
              await startMkvMse();
              return;
            } catch (mseErr) {
              console.warn('MKV-MSE fallback failed:', mseErr);
            }
          }
          onPlaybackFail('Direct video playback error');
        };
        video.addEventListener('canplay', onDirectLoaded, { once: true });
        video.addEventListener('error', onError, { once: true });
        nativeListenersCleanup = () => {
          video.removeEventListener('canplay', onDirectLoaded);
          video.removeEventListener('error', onError);
        };
        video.src = finalVideoUrlRef;
        video.load();
      };

      (async () => {
        let finalVideoUrl = streamUrl;
        if (finalVideoUrl.startsWith('/api/stream-proxy')) {
          try {
            const u = new URL(finalVideoUrl, window.location.origin);
            const inner = u.searchParams.get('url') || '';
            if (/hubcloud|greenmotors|\/drive\//i.test(inner)) {
              const r = await fetch(`${finalVideoUrl}&resolve=1`);
              if (r.ok) {
                const j = await r.json();
                if (j && j.directUrl) {
                  finalVideoUrl = `/api/stream-proxy?url=${encodeURIComponent(j.directUrl)}&ref=https://gamerxyt.com/&cors=1`;
                }
              }
            } else if (!finalVideoUrl.includes('cors=1')) {
              finalVideoUrl += '&cors=1';
            }
          } catch (_) {}
        } else if (finalVideoUrl.startsWith('http://') || finalVideoUrl.startsWith('https://')) {
          finalVideoUrl = `/api/stream-proxy?url=${encodeURIComponent(finalVideoUrl)}&cors=1`;
        }

        // Wait a tick for any prior hls.js MediaSource detachment to settle
        await new Promise(r => setTimeout(r, 80));
        if (myGen !== loadGen || hasResolved) return;

        finalVideoUrlRef = finalVideoUrl;
        try { currentCastUrl = new URL(finalVideoUrl, window.location.origin).href; } catch (_) {}
        if (castProbe && !isCasting) { try { castProbe.src = currentCastUrl; } catch (_) {} }

        // MKV releases (HEVC/AVC + E-AC-3/AC-3/DTS/TrueHD) -> stream through MSE remuxer first so audio
        // is decoded/transcoded to AAC and video is passed through (or decoded in WASM HEVC if hardware MSE rejects it).
        const hasMse = typeof MediaSource !== 'undefined' || typeof ManagedMediaSource !== 'undefined';
        if (hasMse && looksLikeMkv(finalVideoUrl)) {
          try {
            await startMkvMse();
            return;
          } catch (mseErr) {
            console.warn('MKV-MSE start failed, trying native <video>:', mseErr);
            usingMkvMse = false;
            if (mkvMseInstance) {
              try { mkvMseInstance.destroy(); } catch (_) {}
              mkvMseInstance = null;
            }
            if (myGen !== loadGen || hasResolved) return;
            clearTimeout(streamLoadTimeout);
            streamLoadTimeout = setTimeout(() => onPlaybackFail('Connection timeout (25s)'), 25000);
          }
        }

        if (myGen !== loadGen || hasResolved) return;
        startNative();
      })();
    }
  }

  function mergeDownloadsIntoSources(downloadsList) {
    if (!Array.isArray(downloadsList) || !downloadsList.length) return;
    for (const dl of downloadsList) {
      const rawDlUrl = dl.downloadUrl || '';
      const streamUrl = dl.streamUrl || dl.url || (rawDlUrl ? `/api/stream-proxy?url=${encodeURIComponent(rawDlUrl)}&ref=https%3A%2F%2Fnxsha.space%2F&cors=1` : '');
      if (!streamUrl) continue;
      const height = dl.height || (dl.quality === '4K' ? 2160 : (parseInt(dl.quality, 10) || 1080));
      const size = (dl.size || '').trim();
      const mapped = {
        id: dl.id || `spytube-dl-${height}-${size}`,
        url: streamUrl,
        downloadUrl: dl.downloadUrl || streamUrl,
        quality: height >= 2160 ? '4K (2160p)' : `${height}p`,
        height,
        size,
        format: dl.format || 'WEB-DL',
        language: dl.language || 'Hindi',
        scraperName: 'SPYTube Direct',
        rawLabel: dl.rawLabel || dl.description || '',
        isHls: false,
        isDirectDownload: true
      };

      const existingIdx = allSources.findIndex(s =>
        (s.height || getQualityHeight(s.quality)) === height &&
        (s.size || '').trim().toUpperCase() === size.toUpperCase() &&
        size.length > 0
      );
      if (existingIdx !== -1) {
        allSources[existingIdx] = { ...allSources[existingIdx], ...mapped };
      } else {
        allSources.push(mapped);
      }
    }
  }

  let directRetryLoopCount = 0;
  let generalRetryLoopCount = 0;

  function tryNextSource() {
    cleanupMedia();

    const is4kSelected = activeQuality && activeQuality !== 'Auto' && (
      activeQuality.includes('4K') ||
      activeQuality.includes('2160') ||
      (allSources[currentSourceIndex] && (allSources[currentSourceIndex].height >= 2160 || (allSources[currentSourceIndex].quality && (allSources[currentSourceIndex].quality.includes('4K') || allSources[currentSourceIndex].quality.includes('2160')))))
    );

    if (preferDirectStreams || is4kSelected) {
      const directCandidates = allSources
        .map((s, idx) => ({ s, idx }))
        .filter(({ s }) => {
          const is4k = (s.height >= 2160) || (s.quality && (s.quality.includes('4K') || s.quality.includes('2160')));
          if (is4kSelected && !is4k) return false; // Strictly DO NOT fall back to lower quality!
          const hasFileSize = Boolean(s.size && /\b\d+(?:\.\d+)?\s*(?:GB|MB)\b/i.test(s.size));
          return (s.isDirectDownload || hasFileSize || is4k) && s.url && !triedDirectUrls.has(s.url);
        })
        .sort((a, b) => {
          const aRemux = /\bremux\b/i.test(`${a.s.format || ''} ${a.s.rawLabel || ''}`) ? 1 : 0;
          const bRemux = /\bremux\b/i.test(`${b.s.format || ''} ${b.s.rawLabel || ''}`) ? 1 : 0;
          if (aRemux !== bRemux) return aRemux - bRemux;
          const hDiff = (b.s.height || 0) - (a.s.height || 0);
          if (hDiff !== 0) return hDiff;
          return parseSizeToMB(b.s.size) - parseSizeToMB(a.s.size);
        });

      if (directCandidates.length > 0) {
        const nextDirect = directCandidates[0];
        triedDirectUrls.add(nextDirect.s.url);
        currentSourceIndex = nextDirect.idx;
        const h = nextDirect.s.height || getQualityHeight(nextDirect.s.quality) || 2160;
        const shortRes = h >= 2160 ? '4K' : `${h}p`;
        activeQuality = nextDirect.s.id || nextDirect.s.url;
        if (nextDirect.s.size) {
          setQualityButtonLabel(`${shortRes} • ${nextDirect.s.size}`);
        }
        console.log(`Switching to alternate direct stream (${nextDirect.s.quality} • ${nextDirect.s.size || ''})...`);
        loadSource(nextDirect.s, video.currentTime > 0 ? video.currentTime : null);
        return;
      }

      // If all direct/4K candidates have been attempted: DO NOT SHOW ERROR DIALOG. Loop & retry!
      directRetryLoopCount++;
      triedDirectUrls.clear();
      if (directRetryLoopCount > 4) {
        extractGaveUp = true;
        setLoadingState(false, '');
        playBtn.style.display = 'none';
        if (noSourceEl) noSourceEl.style.display = 'flex';
        showControls();
        return;
      }
      const retryLabel = is4kSelected
        ? `Reconnecting 4K stream (attempt #${directRetryLoopCount})...`
        : `Reconnecting full-quality stream (attempt #${directRetryLoopCount})...`;
      setLoadingState(true, retryLabel);
      setTimeout(() => {
        tryNextSource();
      }, 1500 * Math.min(directRetryLoopCount, 4));
      return;
    }

    currentSourceIndex++;
    if (currentSourceIndex < allSources.length) {
      console.log(`Auto-switching to fallback stream source #${currentSourceIndex}...`);
      loadSource(allSources[currentSourceIndex], video.currentTime > 0 ? video.currentTime : null);
    } else {
      // Loop over all sources continuously instead of showing error dialog
      generalRetryLoopCount++;
      currentSourceIndex = 0;
      if (generalRetryLoopCount > 3) {
        extractGaveUp = true;
        setLoadingState(false, '');
        playBtn.style.display = 'none';
        if (noSourceEl) noSourceEl.style.display = 'flex';
        showControls();
        return;
      }
      setLoadingState(true, `Reconnecting to stream (attempt #${generalRetryLoopCount})...`);
      setTimeout(() => {
        if (allSources.length > 0) {
          loadSource(allSources[0], video.currentTime > 0 ? video.currentTime : null);
        } else {
          extractAndPlay();
        }
      }, 1500 * Math.min(generalRetryLoopCount, 4));
    }
  }

  // ── Extract Streams via SPYTube Extractor ───────────────────
  async function extractAndPlay() {
    setLoadingState(true, 'Extracting streams & subtitles...');
    errorWrap.style.display = 'none';
    if (noSourceEl) noSourceEl.style.display = 'none';
    extractGaveUp = false;
    directRetryLoopCount = 0;
    generalRetryLoopCount = 0;

    try {
      const params = new URLSearchParams({
        tmdbId: String(tmdbId),
        type: isTv ? 'tv' : 'movie',
        lang: 'hi'
      });
      if (title) {
        params.set('title', title);
      }
      if (isTv) {
        params.set('season', String(currentSeason));
        params.set('episode', String(currentEpisode));
      }

      const cacheKey = params.toString();
      window.__spytubeDownloadsCache = window.__spytubeDownloadsCache || {};

      const downloadsPromise = (async () => {
        try {
          const dlRes = await fetch(`/api/downloads?${cacheKey}`);
          if (dlRes.ok) {
            const dlJson = await dlRes.json();
            if (Array.isArray(dlJson.downloads) && dlJson.downloads.length > 0) {
              window.__spytubeDownloadsCache[cacheKey] = dlJson.downloads;
              return dlJson.downloads;
            }
          }
        } catch (_) {}
        return [];
      })();
      window.__spytubeDownloadsCache[`promise:${cacheKey}`] = downloadsPromise;

      downloadsPromise.then(dlList => {
        if (Array.isArray(dlList) && dlList.length > 0) {
          mergeDownloadsIntoSources(dlList);
        }
      }).catch(() => {});

      const prefetched = (window.__spytubeStreamsPrefetch && window.__spytubeStreamsPrefetch[cacheKey])
        ? await window.__spytubeStreamsPrefetch[cacheKey].catch(() => null)
        : null;
      const data = prefetched || await fetch(`/api/streams?${cacheKey}`)
        .then(x => x.ok ? x.json() : { sources: [], subtitles: [] })
        .catch(() => ({ sources: [], subtitles: [] }));

      const priorCustomSources = preferDirectStreams ? allSources.slice() : [];
      allSources = data.sources || [];
      for (const ps of priorCustomSources) {
        if (!allSources.some(s => s.url === ps.url)) {
          allSources.unshift(ps);
        }
      }
      allSubtitles = data.subtitles || [];

      if (Array.isArray(window.__spytubeDownloadsCache[cacheKey])) {
        mergeDownloadsIntoSources(window.__spytubeDownloadsCache[cacheKey]);
      } else {
        await Promise.race([
          downloadsPromise,
          new Promise(r => setTimeout(r, 1800))
        ]);
      }

      if (!allSources.length) {
        await downloadsPromise;
      }

      if (!allSources.length) {
        throw new Error('No stream sources discovered');
      }

      if (preferDirectStreams) {
        return;
      }

      // Fast HLS streams first; then direct files, with 4K (huge) last, so a failed/stalled
      // primary falls back to other quality levels quickly instead of jumping to a 49 GB file.
      if (allSources.some(s => s.isHls)) {
        const isBig = s => (s.height || 0) >= 2160;
        allSources = [
          ...allSources.filter(s => s.isHls),
          ...allSources.filter(s => !s.isHls && !isBig(s)),
          ...allSources.filter(s => !s.isHls && isBig(s))
        ];
      }

      const topSource = allSources[0];
      if (topSource?.language && topSource.language !== 'Default') {
        activeAudio = normalizeLanguageName(topSource.language, topSource.language) || 'Hindi';
      } else {
        const firstWithLang = allSources.find(s => s.language && s.language !== 'Default');
        activeAudio = firstWithLang ? (normalizeLanguageName(firstWithLang.language, firstWithLang.language) || 'Hindi') : 'Default';
      }

      activeQuality = 'Auto';
      setQualityButtonLabel('Quality');

      extractFailCount = 0;
      currentSourceIndex = 0;
      loadSource(allSources[0]);
    } catch (err) {
      console.error('Stream extraction failed:', err);
      // Player was closed while extracting: stop the retry loop
      if (!playerEl.isConnected) return;
      extractFailCount++;
      if (extractFailCount >= 3) {
        // Give up and tell the user instead of spinning forever
        extractGaveUp = true;
        setLoadingState(false, '');
        playBtn.style.display = 'none';
        if (noSourceEl) noSourceEl.style.display = 'flex';
        showControls();
        return;
      }
      setLoadingState(true, 'Connecting to stream server...');
      setTimeout(() => {
        if (!playerEl.isConnected || extractGaveUp) return;
        extractAndPlay();
      }, 2000);
    }
  }

  retryBtn.addEventListener('click', (e) => {
    e.stopPropagation();
    extractAndPlay();
  });

  if (noSourceRetry) {
    noSourceRetry.addEventListener('click', (e) => {
      e.stopPropagation();
      extractFailCount = 0;
      extractAndPlay();
    });
  }
  if (noSourceBack) {
    noSourceBack.addEventListener('click', (e) => {
      e.stopPropagation();
      if (closePlayerBtn) closePlayerBtn.click();
    });
  }

  extractAndPlay();

  function handleKeyDown(e) {
    if (e.target && ['INPUT', 'TEXTAREA'].includes(e.target.tagName)) return;
    if (isScreenLocked) {
      showUnlockPillPrompt();
      return;
    }
    if (['Space', 'KeyK'].includes(e.code)) {
      e.preventDefault();
      togglePlay();
    } else if (['ArrowLeft', 'KeyJ'].includes(e.code)) {
      e.preventDefault();
      triggerSeek(false, false);
    } else if (['ArrowRight', 'KeyL'].includes(e.code)) {
      e.preventDefault();
      triggerSeek(true, false);
    } else if (e.code === 'KeyF') {
      e.preventDefault();
      toggleFullscreen();
    }
  }
  window.addEventListener('keydown', handleKeyDown);

  return {
    playCustomSource(source) {
      if (!source || !source.url) return;
      const customSrc = {
        ...source,
        id: source.id || `spytube-custom-${source.height || 1080}-${source.size || ''}`,
        scraperName: 'SPYTube Direct',
        isDirectDownload: true
      };
      preferDirectStreams = true;
      triedDirectUrls.clear();
      triedDirectUrls.add(customSrc.url);

      const existingIdx = allSources.findIndex(s =>
        s.url === customSrc.url ||
        ((s.height || getQualityHeight(s.quality)) === (customSrc.height || getQualityHeight(customSrc.quality)) &&
         (s.size || '').trim().toUpperCase() === (customSrc.size || '').trim().toUpperCase() &&
         Boolean(customSrc.size))
      );
      if (existingIdx !== -1) {
        allSources[existingIdx] = { ...allSources[existingIdx], ...customSrc };
        currentSourceIndex = existingIdx;
      } else {
        allSources.unshift(customSrc);
        currentSourceIndex = 0;
      }

      const h = customSrc.height || getQualityHeight(customSrc.quality) || 1080;
      const shortRes = h >= 2160 ? '4K' : `${h}p`;
      activeQuality = customSrc.id || customSrc.url;
      const shortLbl = customSrc.size
        ? `${shortRes} • ${customSrc.size}`
        : shortRes;
      setQualityButtonLabel(shortLbl);
      loadSource(allSources[currentSourceIndex], video.currentTime > 0 ? video.currentTime : null, true);
    },
    setEpisodes(newEpisodes, sNum, epNum) {
      if (Array.isArray(newEpisodes)) {
        episodesList = newEpisodes;
      }
      if (sNum) currentSeason = sNum;
      if (epNum) currentEpisode = epNum;
      if (titleEl) titleEl.textContent = getDisplayTitle();
    },
    enterFullscreen() {
      toggleFullscreen();
    },
    play() {
      if (video.paused) togglePlay();
    },
    destroy() {
      try { if (castProbe && castWatchId !== null && castProbe.remote) castProbe.remote.cancelWatchAvailability(castWatchId); } catch (_) {}
      try { if (castProbe) { castProbe.pause(); castProbe.removeAttribute('src'); castProbe.load(); castProbe.remove(); } } catch (_) {}
      castProbe = null;
      cleanupMedia();
      clearTimeout(hideControlsTimer);
      clearTimeout(singleTapTimer);
      clearTimeout(unlockPromptTimer);
      clearTimeout(seekFeedbackTimer);
      clearTimeout(ratingBadgeTimer);
      document.removeEventListener('fullscreenchange', onFullscreenChange);
      document.removeEventListener('webkitfullscreenchange', onFullscreenChange);
      window.removeEventListener('keydown', handleKeyDown);
      video.pause();
      video.removeAttribute('src');
      video.load();
    }
  };
}
