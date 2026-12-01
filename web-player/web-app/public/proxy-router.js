/*
 * SPYTube proxy router.
 * Sends every /api/stream-proxy request to one of several standalone proxy workers
 * (listed in /proxies.json), and moves to another one when a proxy is down or over its
 * daily limit. If /proxies.json is missing, empty or every proxy is down, requests stay on this
 * site's own /api/stream-proxy exactly as before.
 *
 * proxies.json: { "proxies": ["https://a.workers.dev", "https://b.workers.dev"], "sameOriginFallback": true }
 */
(function () {
  'use strict';
  if (window.__spyProxyRouter) return;
  var PATH = '/api/stream-proxy';
  var KEY = 'spytube.proxies.v1';
  var TTL_MS = 10 * 60 * 1000;
  var BAD_MS = 90 * 1000;
  var bases = [];
  var sameOriginFallback = true;
  var bad = {};
  var start = Math.floor(Math.random() * 1000);
  var origFetch = window.fetch ? window.fetch.bind(window) : null;

  function applyConfig(cfg) {
    var list = (cfg && Array.isArray(cfg.proxies) ? cfg.proxies : [])
      .map(function (s) { try { return new URL(String(s)).origin; } catch (e) { return null; } })
      .filter(function (s, i, a) { return s && a.indexOf(s) === i; });
    bases = list;
    sameOriginFallback = !(cfg && cfg.sameOriginFallback === false);
    if (cfg && typeof cfg.start === 'number') start = cfg.start; // testing: fixed first proxy
  }

  function loadCached() {
    try {
      var raw = localStorage.getItem(KEY);
      if (!raw) return false;
      var o = JSON.parse(raw);
      applyConfig(o.cfg);
      return Date.now() - o.at < TTL_MS;
    } catch (e) { return false; }
  }
  function store(cfg) {
    try { localStorage.setItem(KEY, JSON.stringify({ at: Date.now(), cfg: cfg })); } catch (e) {}
  }
  function refresh() {
    if (!origFetch) return;
    origFetch('/proxies.json', { cache: 'no-store' })
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (cfg) { if (cfg) { applyConfig(cfg); store(cfg); } })
      .catch(function () {});
  }
  if (!loadCached()) {
    // first visit: a tiny synchronous read so the very first request already goes to a proxy
    try {
      var x = new XMLHttpRequest();
      x.open('GET', '/proxies.json', false);
      x.timeout = 0;
      x.send();
      if (x.status === 200) { var c = JSON.parse(x.responseText); applyConfig(c); store(c); }
    } catch (e) {}
  }
  setTimeout(refresh, 3000);
  setInterval(refresh, TTL_MS);

  function isBad(b) { return bad[b] && bad[b] > Date.now(); }
  function markBad(b) { bad[b] = Date.now() + BAD_MS; }
  function pick() {
    var n = bases.length;
    for (var k = 0; k < n; k++) {
      var b = bases[(start + k) % n];
      if (!isBad(b)) return b;
    }
    if (sameOriginFallback && !isBad(location.origin)) return location.origin;
    // everything marked bad: try again from the top rather than failing
    return n ? bases[start % n] : location.origin;
  }

  // Returns the rewritten URL string, or null when this is not a proxy request.
  function rewrite(urlStr) {
    var u;
    try { u = new URL(String(urlStr), location.href); } catch (e) { return null; }
    if (u.pathname !== PATH) return null;
    if (u.origin !== location.origin && bases.indexOf(u.origin) < 0) return null;
    if (!bases.length) return null;
    return pick() + u.pathname + u.search;
  }
  function baseOf(urlStr) { try { return new URL(String(urlStr), location.href).origin; } catch (e) { return ''; } }
  function badStatus(s) { return s === 429 || s === 500 || s === 503; }

  // ---- fetch ----
  if (origFetch) {
    window.fetch = function (input, init) {
      var raw = (typeof input === 'string') ? input : (input && input.url) || String(input);
      if (rewrite(raw) === null) return origFetch(input, init);
      var tries = Math.min(3, bases.length + 1);
      var attempt = function (n) {
        var nu = rewrite(raw);
        var b = baseOf(nu);
        var arg = (typeof input === 'string' || !(input instanceof Request)) ? nu : new Request(nu, input);
        return origFetch(arg, init).then(function (resp) {
          if (badStatus(resp.status) && n + 1 < tries) { markBad(b); return attempt(n + 1); }
          if (badStatus(resp.status)) markBad(b);
          return resp;
        }, function (err) {
          if (err && err.name === 'AbortError') throw err;
          markBad(b);
          if (n + 1 < tries) return attempt(n + 1);
          throw err;
        });
      };
      return attempt(0);
    };
  }

  // ---- XMLHttpRequest (hls.js): rewrite on open, so hls.js's own retry lands on a healthy proxy ----
  var xo = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function (method, url) {
    var args = Array.prototype.slice.call(arguments);
    var nu = rewrite(url);
    if (nu !== null) {
      args[1] = nu;
      var b = baseOf(nu);
      var self = this;
      var aborted = false;
      this.addEventListener('abort', function () { aborted = true; });
      this.addEventListener('error', function () { if (!aborted) markBad(b); });
      this.addEventListener('timeout', function () { markBad(b); });
      this.addEventListener('load', function () { if (badStatus(self.status)) markBad(b); });
    }
    return xo.apply(this, args);
  };

  // ---- <video>/<audio> src ----
  var desc = Object.getOwnPropertyDescriptor(HTMLMediaElement.prototype, 'src');
  function watch(el) {
    if (el.__spyWatch) return;
    el.__spyWatch = 1;
    el.__spyRetries = 0;
    el.addEventListener('error', function () {
      var cur = el.currentSrc || el.getAttribute('src') || '';
      var b = baseOf(cur);
      var isProxy = (bases.indexOf(b) >= 0 || b === location.origin) && cur.indexOf(PATH) >= 0;
      if (!isProxy || el.__spyRetries >= 2) return;
      markBad(b);
      el.__spyRetries++;
      var nu = rewrite(cur);
      if (!nu || baseOf(nu) === b) return;
      var t = el.currentTime || 0;
      var wasPlaying = !el.paused;
      el.addEventListener('loadedmetadata', function once() {
        el.removeEventListener('loadedmetadata', once);
        try { if (t > 1) el.currentTime = t; } catch (e) {}
        if (wasPlaying) { var p = el.play(); if (p && p.catch) p.catch(function () {}); }
      });
      desc.set.call(el, nu);
    });
  }
  if (desc && desc.set) {
    Object.defineProperty(HTMLMediaElement.prototype, 'src', {
      configurable: true,
      enumerable: desc.enumerable,
      get: function () { return desc.get.call(this); },
      set: function (v) {
        var nu = rewrite(v);
        if (nu !== null) watch(this);
        desc.set.call(this, nu !== null ? nu : v);
      }
    });
  }
  var sa = Element.prototype.setAttribute;
  Element.prototype.setAttribute = function (name, v) {
    if (String(name).toLowerCase() === 'src' && (this instanceof HTMLMediaElement)) {
      var nu = rewrite(v);
      if (nu !== null) { watch(this); return sa.call(this, name, nu); }
    }
    return sa.apply(this, arguments);
  };


  // ---- hls.js loader wrapper: hls.js does not retry on network errors or 429, so retry here on another proxy ----
  function wrapLoader(Base) {
    return function SpyProxyLoader(config) {
      var inner = new Base(config);
      var aborted = false;
      var self = this;
      Object.defineProperty(this, 'stats', { get: function () { return inner.stats; } });
      Object.defineProperty(this, 'context', { get: function () { return inner.context; } });
      this.load = function (context, cfg, callbacks) {
        if (rewrite(context.url) === null) { return inner.load(context, cfg, callbacks); }
        var tries = Math.min(3, bases.length + 1);
        var n = 0;
        var run = function () {
          var url = rewrite(context.url) || context.url;
          var b = baseOf(url);
          var ctx = {}; for (var k in context) ctx[k] = context[k];
          ctx.url = url;
          var cb = {};
          for (var k2 in callbacks) cb[k2] = callbacks[k2];
          var retry = function () {
            if (aborted) return false;
            markBad(b);
            if (n + 1 >= tries) return false;
            n++;
            inner = new Base(config);
            run();
            return true;
          };
          cb.onError = function (err, c, net, stats) {
            var code = err && err.code;
            if ((code === 0 || badStatus(code)) && retry()) return;
            callbacks.onError(err, c, net, stats);
          };
          cb.onTimeout = function (stats, c, net) {
            if (retry()) return;
            callbacks.onTimeout(stats, c, net);
          };
          inner.load(ctx, cfg, cb);
        };
        run();
      };
      this.abort = function () { aborted = true; inner.abort(); };
      this.destroy = function () { aborted = true; inner.destroy(); };
      this.getCacheAge = function () { return inner.getCacheAge ? inner.getCacheAge() : null; };
      this.getResponseHeader = function (name) { return inner.getResponseHeader ? inner.getResponseHeader(name) : null; };
    };
  }

  window.__spyProxyRouter = {
    wrapLoader: wrapLoader, rewrite: rewrite, markBad: markBad, pick: pick,
    state: function () { return { bases: bases.slice(), bad: JSON.parse(JSON.stringify(bad)), sameOriginFallback: sameOriginFallback }; }
  };
})();
