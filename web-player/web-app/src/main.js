/**
 * SPYTube PWA — Main Entry Point
 * App shell, router registration, navigation
 */

// ═══════════════════════════════════════════════════════════════
// AD BLOCKER — Runs before anything else, like uBlock Origin
// Blocks popups, redirects, and injected ad elements from spam domains
// ═══════════════════════════════════════════════════════════════
(function() {
  const BLOCKED_DOMAINS = [
    'interlinecustomroofingllc.com',
    'pushnami.com',
    'doubleclick.net',
    'popads.net',
    'popcash.net',
    'propellerads.com',
    'trafficjunky.com',
    'exoclick.com',
    'juicyads.com',
    'adsterra.com',
    'hilltopads.net',
    'clickadu.com',
    'richpush.co',
    'evadav.com',
    'pushground.com',
  ];

  function isBlocked(url) {
    if (!url || typeof url !== 'string') return false;
    try {
      const hostname = new URL(url, window.location.href).hostname;
      return BLOCKED_DOMAINS.some(d => hostname === d || hostname.endsWith('.' + d));
    } catch { return false; }
  }

  // 1. Block window.open to spam domains
  const _open = window.open;
  window.open = function(url) {
    if (!url || isBlocked(url)) {
      console.log('[SPYTube AdBlock] Blocked popup:', url);
      return null;
    }
    return _open.apply(this, arguments);
  };

  // 2. Block clicks on links to spam domains (capture phase = runs first)
  document.addEventListener('click', function(e) {
    const a = e.target.closest('a');
    if (a && a.href && isBlocked(a.href)) {
      console.log('[SPYTube AdBlock] Blocked link click:', a.href);
      e.preventDefault();
      e.stopImmediatePropagation();
      return false;
    }
  }, true);

  // 3. Nuke any dynamically injected iframes/scripts pointing to blocked domains
  const observer = new MutationObserver(function(mutations) {
    for (const mut of mutations) {
      for (const node of mut.addedNodes) {
        if (node.nodeType !== 1) continue;
        const src = node.src || node.href || '';
        if (isBlocked(src)) {
          console.log('[SPYTube AdBlock] Removed injected element:', src);
          node.remove();
        }
        // Also check children
        if (node.querySelectorAll) {
          node.querySelectorAll('iframe, script, a').forEach(function(el) {
            const s = el.src || el.href || '';
            if (isBlocked(s)) {
              console.log('[SPYTube AdBlock] Removed nested element:', s);
              el.remove();
            }
          });
        }
      }
    }
  });
  observer.observe(document.documentElement, { childList: true, subtree: true });

  // 4. Periodically check if we got hijacked — navigate back if so
  setInterval(function() {
    if (isBlocked(window.location.href)) {
      console.log('[SPYTube AdBlock] Detected hijack! Navigating back.');
      window.location.replace(window.location.origin);
    }
  }, 500);
})();

const handleCrash = (errorDetails) => {
  console.error("App crashed automatically clearing cache:", errorDetails);
  if (sessionStorage.getItem('reloaded_from_crash')) {
    console.error("Crash loop detected. Stopping automatic reload.");
    return; // Stop infinite loop, leave app as is or blank
  }
  sessionStorage.setItem('reloaded_from_crash', 'true');
  
  // Automatically clear cache and reload
  localStorage.clear();
  if ('serviceWorker' in navigator) {
    navigator.serviceWorker.getRegistrations().then(r => r.forEach(x => x.unregister())).then(() => {
      window.location.reload(true);
    });
  } else {
    window.location.reload(true);
  }
};

window.addEventListener('error', (e) => {
  handleCrash(e.message);
});

window.addEventListener('unhandledrejection', (e) => {
  handleCrash(e.reason?.message || e.reason || 'Unknown error');
});

import './styles/base.css';
import './styles/components.css';
import './styles/pages.css';

import { registerSW } from 'virtual:pwa-register';

// Register service worker with seamless automatic background updates
if ('serviceWorker' in navigator) {
  let pendingUpdateReload = false;
  const hadController = Boolean(navigator.serviceWorker.controller);

  const tryReloadForUpdate = () => {
    const activeVideo = document.querySelector('video');
    if (activeVideo && !activeVideo.paused && !activeVideo.ended) {
      pendingUpdateReload = true;
      return;
    }
    window.location.reload();
  };

  navigator.serviceWorker.addEventListener('controllerchange', () => {
    if (!hadController) return;
    if (sessionStorage.getItem('sw_reloading')) return;
    sessionStorage.setItem('sw_reloading', '1');
    tryReloadForUpdate();
  });

  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible' && pendingUpdateReload) {
      pendingUpdateReload = false;
      window.location.reload();
    }
  });
}

sessionStorage.removeItem('sw_reloading');

registerSW({
  immediate: true,
  onRegisteredSW(_swUrl, registration) {
    if (!registration) return;
    registration.update().catch(() => {});
    setInterval(() => {
      registration.update().catch(() => {});
    }, 5 * 60 * 1000);
    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState === 'visible') {
        registration.update().catch(() => {});
      }
    });
  }
});

import { registerRoute, initRouter, navigate, setNotFoundHandler } from './utils/router.js';
import { renderNotFound } from './pages/not-found.js';
import { renderHome } from './pages/home.js';
import { renderDetail } from './pages/detail.js';
import { renderSearch } from './pages/search.js';
import { renderMovies } from './pages/movies.js';
import { renderSeries } from './pages/series.js';
import { renderLiveTV } from './pages/live-tv.js';
import { renderDownloads } from './pages/downloads.js';
import { renderUpcoming } from './pages/upcoming.js';
import { renderAnime } from './pages/anime.js';

// ── App Shell ──────────────────────────────────────────────────
function createAppShell() {
  const app = document.getElementById('app');
  app.innerHTML = `
    <nav class="nav" id="navbar">
      <div class="nav-inner">
          <a class="nav-logo" href="/">
          SPY<span class="accent">Tube</span>
        </a>
        <div class="nav-links" id="nav-links">
          <a class="nav-link active" data-route="/" href="/">Home</a>
          <a class="nav-link" data-route="/movies" href="/movies">Movies</a>
          <a class="nav-link" data-route="/series" href="/series">Series</a>
          <a class="nav-link" data-route="/anime" href="/anime">Anime</a>
          <a class="nav-link" data-route="/live-tv" href="/live-tv">Live TV</a>
        </div>
        <div class="nav-search" id="nav-search-btn">
          <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="11" cy="11" r="8"/><path d="M21 21l-4.35-4.35"/></svg>
        </div>
      </div>
    </nav>

    <main id="page-content" class="page"></main>

    <!-- Apple Liquid Glass Mobile Navigation Bar -->
    <div class="mobile-glass-nav" id="mobile-glass-nav">
      <div class="nav-glass-pill" style="justify-content: space-evenly;">
        <a class="pill-btn" href="/" aria-label="Home">
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M3 9l9-7 9 7v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/><polyline points="9 22 9 12 15 12 15 22"/></svg>
        </a>
        <a class="pill-btn" href="/movies" aria-label="Movies">
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="2" y="2" width="20" height="20" rx="2.18"/><line x1="7" y1="2" x2="7" y2="22"/><line x1="17" y1="2" x2="17" y2="22"/><line x1="2" y1="12" x2="22" y2="12"/><line x1="2" y1="7" x2="7" y2="7"/><line x1="2" y1="17" x2="7" y2="17"/><line x1="17" y1="17" x2="22" y2="17"/><line x1="17" y1="7" x2="22" y2="7"/></svg>
        </a>
        <a class="pill-btn" href="/series" aria-label="Series">
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="2" y="7" width="20" height="15" rx="2"/><polyline points="17 2 12 7 7 2"/></svg>
        </a>
        <a class="pill-btn" href="/anime" aria-label="Anime">
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="10"/><path d="M8 14s1.5 2 4 2 4-2 4-2"/><line x1="9" y1="9" x2="9.01" y2="9"/><line x1="15" y1="9" x2="15.01" y2="9"/></svg>
        </a>
        <a class="pill-btn" href="/live-tv" aria-label="Live TV">
          <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="2"/><path d="M16.24 7.76a6 6 0 0 1 0 8.49m-8.48-.01a6 6 0 0 1 0-8.49m11.31-2.82a10 10 0 0 1 0 14.14m-14.14 0a10 10 0 0 1 0-14.14"/></svg>
        </a>
      </div>
    </div>
  `;

  // Navbar scroll effect
  const navbar = document.getElementById('navbar');
  window.addEventListener('scroll', () => {
    navbar.classList.toggle('scrolled', window.scrollY > 20);
  }, { passive: true });

  // Search button
  const searchBtn = document.getElementById('nav-search-btn');
  if (searchBtn) {
    searchBtn.addEventListener('click', () => {
      if ((window.location.pathname || '/') === '/search') {
        const input = document.getElementById('search-input');
        if (input) { input.focus(); input.select(); }
        return;
      }
      navigate('/search');
    });
  }

  // Mobile nav active state updates handled by router — keep in sync on popstate
  window.addEventListener('popstate', () => {
    const currentRoute = window.location.pathname || '/';
    document.querySelectorAll('.mobile-glass-nav a').forEach(el => {
      el.classList.toggle('active', el.getAttribute('href') === currentRoute);
    });
  });
}

// ── Register Routes ────────────────────────────────────────────
registerRoute('/', renderHome);
registerRoute('/movies', renderMovies);
registerRoute('/series', renderSeries);
registerRoute('/anime', renderAnime);
registerRoute('/live-tv', renderLiveTV);
registerRoute('/upcoming', renderUpcoming);
registerRoute('/downloads', renderDownloads);
registerRoute('/search', renderSearch);
registerRoute('/detail/:type/:id', renderDetail);
setNotFoundHandler(renderNotFound);

// ── Initialize ─────────────────────────────────────────────────
function initApp() {
  const app = document.getElementById('app');
  if (!app || app.dataset.initialized) return;
  app.dataset.initialized = '1';
  app.style.display = 'block';
  // Remove landing frame if still present
  const frame = document.getElementById('landing-frame');
  if (frame) frame.remove();

  createAppShell();
  initRouter(app);
}

// Expose globally so the inline script / landing page can call it
window.initApp = initApp;

document.addEventListener('DOMContentLoaded', () => {
  // Auto-init if we're in PWA standalone mode, have a real route, or source=pwa
  const isPWA = window.matchMedia('(display-mode: standalone)').matches 
    || window.location.search.includes('source=pwa');
  const hasRoute = (window.location.pathname && window.location.pathname !== '/');

  if (isPWA || hasRoute) {
    initApp();
  }
});
