/**
 * SPYTube PWA — History-based SPA Router (SEO-friendly)
 * Real URLs: /movies, /detail/movie/123 — no more #/ hashes
 */

const routes = {};
let currentRoute = null;
let appRoot = null;

// Per-route SEO meta
const ROUTE_META = {
  '/':        { title: 'SPYTube — Stream Movies, Series & Anime Free Online', desc: 'Watch free movies, TV series, anime and live TV on SPYTube. No ads, no sign-up, HD streaming on any device.' },
  '/movies':  { title: 'Movies — Watch Free Movies Online | SPYTube', desc: 'Browse and watch the latest movies free online in HD. New releases, action, comedy, Bollywood, Hollywood & more on SPYTube.' },
  '/series':  { title: 'TV Series — Watch Free Series Online | SPYTube', desc: 'Stream free TV series online — new episodes, trending shows, popular web series. Watch now on SPYTube.' },
  '/anime':   { title: 'Anime — Watch Free Anime Online | SPYTube', desc: 'Watch free anime online in HD — trending, popular and latest anime episodes. No ads on SPYTube.' },
  '/live-tv': { title: 'Live TV — Watch Free Live TV Channels | SPYTube', desc: 'Stream live TV channels free online — news, sports, entertainment. Watch live TV on SPYTube.' },
  '/upcoming':{ title: 'Upcoming Movies — Release Calendar | SPYTube', desc: 'Upcoming movies and release dates. Stay updated on new movie releases with SPYTube.' },
  '/downloads': { title: 'Downloads — Offline Movies & Shows | SPYTube', desc: 'Download movies and shows to watch offline, free on SPYTube.' },
  '/search':  { title: 'Search Movies, Series & Anime | SPYTube', desc: 'Search free movies, TV series, anime and live TV on SPYTube.' },
};

export function setPageMeta(title, desc, path) {
  const t = title || 'SPYTube — Stream Movies, Series & Anime Free Online';
  const d = desc || 'Watch free movies, TV series, anime and live TV on SPYTube. No ads, no sign-up, HD streaming on any device.';
  document.title = t;
  let meta = document.querySelector('meta[name="description"]');
  if (!meta) { meta = document.createElement('meta'); meta.name = 'description'; document.head.appendChild(meta); }
  meta.content = d;
  let og = document.querySelector('meta[property="og:title"]');
  if (!og) { og = document.createElement('meta'); og.setAttribute('property', 'og:title'); document.head.appendChild(og); }
  og.content = t;
  let ogd = document.querySelector('meta[property="og:description"]');
  if (!ogd) { ogd = document.createElement('meta'); ogd.setAttribute('property', 'og:description'); document.head.appendChild(ogd); }
  ogd.content = d;
  if (path) {
    let ogu = document.querySelector('meta[property="og:url"]');
    if (!ogu) { ogu = document.createElement('meta'); ogu.setAttribute('property', 'og:url'); document.head.appendChild(ogu); }
    ogu.content = window.location.origin + path;
  }
}

export function registerRoute(path, handler) {
  routes[path] = handler;
}

let notFoundHandler = null;
export function setNotFoundHandler(handler) {
  notFoundHandler = handler;
}

function setRobots(content) {
  let m = document.querySelector('meta[name="robots"]');
  if (!content) { if (m) m.remove(); return; }
  if (!m) { m = document.createElement('meta'); m.name = 'robots'; document.head.appendChild(m); }
  m.content = content;
}

export function navigate(path) {
  if (path === getCurrentPath()) return;
  history.pushState({ route: path }, '', path);
  handleRoute();
}

export function getCurrentRoute() {
  return currentRoute;
}

export function getCurrentPath() {
  return window.location.pathname || '/';
}

function parsePath() {
  let path = window.location.pathname || '/';
  if (path.length > 1 && path.endsWith('/')) path = path.slice(0, -1);
  const queryString = window.location.search.replace(/^\?/, '');
  const params = {};
  if (queryString) {
    new URLSearchParams(queryString).forEach((v, k) => { params[k] = v; });
  }

  // Match route patterns like /detail/:type/:id
  for (const [pattern, handler] of Object.entries(routes)) {
    const patternParts = pattern.split('/');
    const pathParts = path.split('/');

    if (patternParts.length !== pathParts.length) continue;

    const routeParams = {};
    let match = true;
    for (let i = 0; i < patternParts.length; i++) {
      if (patternParts[i].startsWith(':')) {
        routeParams[patternParts[i].slice(1)] = decodeURIComponent(pathParts[i]);
      } else if (patternParts[i] !== pathParts[i]) {
        match = false;
        break;
      }
    }

    if (match) {
      return { handler, params: { ...routeParams, ...params }, path };
    }
  }
  return null;
}

async function handleRoute() {
  // /app is an alias for the home screen
  if (window.location.pathname === '/app' || window.location.pathname === '/app/') {
    history.replaceState({ route: '/' }, '', '/' + window.location.search);
  }
  let matched = parsePath();
  const isNotFound = !matched;
  if (isNotFound) {
    // Unknown path → real "page not found" screen (no silent redirect, no blank page)
    matched = {
      handler: notFoundHandler || ((c) => { c.innerHTML = '<div class="empty-state"><div class="empty-state-text">Page not found</div></div>'; }),
      params: {},
      path: '/404'
    };
  }
  setRobots(isNotFound ? 'noindex' : null);

  currentRoute = matched.path;

  // Set SEO meta from route table (detail pages override after fetching)
  const meta = ROUTE_META[currentRoute];
  if (meta) setPageMeta(meta.title, meta.desc, currentRoute);
  if (isNotFound) setPageMeta('Page not found | SPYTube', 'This page does not exist on SPYTube.', null);

  if (currentRoute === '/') {
    document.body.classList.add('is-home');
  } else {
    document.body.classList.remove('is-home');
  }

  // Update nav active states
  document.querySelectorAll('.nav-link').forEach(link => {
    const href = link.dataset.route || '';
    link.classList.toggle('active', href === currentRoute ||
      (currentRoute === '/' && href === '/'));
  });

  // Close mobile menu
  document.querySelector('.mobile-menu')?.classList.remove('open');

  // Render page with smooth transition
  const pageContainer = document.getElementById('page-content');
  if (pageContainer) {
    if (pageContainer._onBeforeUnload) {
      window.removeEventListener('beforeunload', pageContainer._onBeforeUnload);
      pageContainer._onBeforeUnload = null;
    }

    // Scroll to top FIRST while old content is still visible
    window.scrollTo({ top: 0, behavior: 'instant' });

    // Fade out old content smoothly
    pageContainer.style.transition = 'opacity 0.12s ease-out';
    pageContainer.style.opacity = '0';

    // Wait for fade-out to complete
    await new Promise(r => setTimeout(r, 120));

    // Swap content while invisible
    pageContainer.innerHTML = '';
    pageContainer.className = 'page';

    // Start rendering the new page (don't await — let shimmer appear immediately)
    const renderPromise = Promise.resolve().then(() => matched.handler(pageContainer, matched.params)).catch(err => {
      console.error('Route render error:', err);
      pageContainer.innerHTML = `<div class="empty-state"><div class="empty-state-icon">⚠️</div><div class="empty-state-text">Something went wrong</div></div>`;
    });

    // Give the handler one microtask to lay out its skeleton/shimmer
    await new Promise(r => requestAnimationFrame(r));

    // Fade in immediately with whatever content is ready (shimmer/skeleton)
    pageContainer.style.opacity = '1';
  }
}

export function initRouter(root) {
  appRoot = root;
  // Intercept all internal link clicks → history navigation
  document.addEventListener('click', (e) => {
    const a = e.target.closest('a');
    if (!a || !a.href) return;
    const url = new URL(a.href, window.location.origin);
    if (url.origin !== window.location.origin) return; // external link
    if (a.target === '_blank') return;
    if (a.getAttribute('download')) return;
    if (url.pathname.startsWith('/assets') || url.pathname.includes('.')) return;
    e.preventDefault();
    navigate(url.pathname + url.search);
  });

  window.addEventListener('popstate', handleRoute);
  handleRoute();
}
