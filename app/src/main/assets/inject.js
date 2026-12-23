/* LuxTube page script. Runs before YouTube's own scripts; safe to run twice. */
(function () {
  'use strict';
  if (window.__luxtube || !/(^|\.)youtube\.com$/.test(location.hostname)) return;

  var CSS = "__LUXTUBE_CSS__";
  var CONFIG = "__LUXTUBE_CONFIG__";
  var api = (window.__luxtube = {});

  /* ---------- Page Visibility spoof ---------- */
  if (CONFIG.background) {
    var fixed = function (name, value) {
      try {
        Object.defineProperty(document, name, { configurable: true, get: function () { return value; } });
      } catch (e) { /* already locked */ }
    };
    fixed('hidden', false);
    fixed('webkitHidden', false);
    fixed('visibilityState', 'visible');
    fixed('webkitVisibilityState', 'visible');
    ['visibilitychange', 'webkitvisibilitychange', 'freeze'].forEach(function (type) {
      window.addEventListener(type, function (e) { e.stopImmediatePropagation(); }, true);
    });
  }

  /* ---------- Remove ad data before the player sees it ---------- */
  if (CONFIG.adBlock) {
    var AD_KEYS = ['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams'];
    function prune(data) {
      if (data && typeof data === 'object') {
        [data, data.playerResponse].forEach(function (o) {
          if (o) AD_KEYS.forEach(function (k) { if (k in o) delete o[k]; });
        });
      }
      return data;
    }
    var parse = JSON.parse;
    JSON.parse = function () { return prune(parse.apply(this, arguments)); };
    if (window.Response) {
      var json = Response.prototype.json;
      Response.prototype.json = function () { return json.apply(this, arguments).then(prune); };
    }
    var initial;
    try {
      Object.defineProperty(window, 'ytInitialPlayerResponse', {
        configurable: true,
        get: function () { return initial; },
        set: function (v) { initial = prune(v); }
      });
    } catch (e) { /* declared by the page already */ }
  }

  /* ---------- Theme ---------- */
  function ensureStyle() {
    var root = document.head || document.documentElement;
    if (!root || document.getElementById('luxtube-theme')) return;
    var style = document.createElement('style');
    style.id = 'luxtube-theme';
    style.textContent = CSS;
    root.appendChild(style);
  }

  /* ---------- Player helpers ---------- */
  function video() {
    return document.querySelector('.html5-video-player video') || document.querySelector('video');
  }
  function player() { return document.querySelector('.html5-video-player'); }
  function adShowing() {
    var p = player();
    return !!p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'));
  }

  /* ---------- Ad skipper (backup for anything pruning misses) ---------- */
  var SKIP = '.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern, ' +
             '.ytp-ad-overlay-close-button';
  var saved = null;
  function skipAds() {
    if (!CONFIG.adBlock) return;
    var v = video();
    if (adShowing()) {
      if (v) {
        if (!saved) saved = { muted: v.muted, rate: v.playbackRate };
        v.muted = true;
        if (isFinite(v.duration) && v.duration > 0) {
          if (v.currentTime < v.duration - 0.2) v.currentTime = v.duration;
        } else {
          v.playbackRate = 16;
        }
      }
      var button = document.querySelector(SKIP);
      if (button) button.click();
    } else if (saved && v) {
      v.muted = saved.muted;
      v.playbackRate = saved.rate === 16 ? 1 : saved.rate;
      saved = null;
    }
  }

  /* ---------- Metadata bridge ---------- */
  function text(selector) {
    var el = document.querySelector(selector);
    return el ? el.textContent.trim() : '';
  }
  function info() {
    var data = {};
    var p = document.getElementById('movie_player') || player();
    try { if (p && p.getVideoData) data = p.getVideoData() || {}; } catch (e) { data = {}; }
    var match = location.search.match(/[?&]v=([\w-]{11})/);
    var title = data.title ||
      text('ytm-slim-video-metadata-section-renderer h2, .slim-video-information-title') ||
      document.title.replace(/ - YouTube$/, '');
    return {
      id: data.video_id || (match ? match[1] : ''),
      title: title,
      channel: data.author ||
        text('ytm-slim-owner-renderer h3, .slim-owner-channel-name, ytm-channel-name')
    };
  }
  var lastSent = 0;
  function report(force) {
    var v = video();
    if (!window.AndroidBridge || !v || adShowing()) return;
    // Muted feed previews are not something to put on the lock screen.
    if (location.pathname !== '/watch' && v.muted) return;
    var now = Date.now();
    if (!force && now - lastSent < 1000) return;
    lastSent = now;
    var i = info();
    window.AndroidBridge.onPlayback(
      i.id, i.title, i.channel,
      isFinite(v.duration) ? v.duration : 0,
      v.currentTime || 0,
      !v.paused && !v.ended,
      v.playbackRate || 1
    );
  }
  api.reportSize = function () {
    var v = video();
    if (v && v.videoWidth && window.AndroidBridge) {
      window.AndroidBridge.onVideoSize(v.videoWidth, v.videoHeight);
    }
  };

  // Media events do not bubble, but a capturing listener on document sees every <video>.
  ['play', 'playing', 'pause', 'ended', 'seeked', 'ratechange', 'loadedmetadata', 'durationchange', 'timeupdate']
    .forEach(function (type) {
      document.addEventListener(type, function (e) {
        if (!e.target || e.target.tagName !== 'VIDEO') return;
        skipAds();
        if (type === 'loadedmetadata') api.reportSize();
        report(type !== 'timeupdate');
      }, true);
    });

  /* ---------- Controls used by the lock screen ---------- */
  api.play = function () { var v = video(); if (v) v.play(); };
  api.pause = function () { var v = video(); if (v) v.pause(); };
  api.seek = function (seconds) { var v = video(); if (v) v.currentTime = seconds; };
  function click(selector) {
    var el = document.querySelector(selector);
    if (el && !el.disabled && el.getAttribute('aria-disabled') !== 'true') { el.click(); return true; }
    return false;
  }
  api.next = function () {
    if (click('.ytp-next-button, button[aria-label="Next video"]')) return;
    var current = info().id;
    var links = document.querySelectorAll('a[href^="/watch?v="]');
    for (var i = 0; i < links.length; i++) {
      if (links[i].getAttribute('href').indexOf(current) === -1) { links[i].click(); return; }
    }
  };
  api.previous = function () {
    var v = video();
    if (v && v.currentTime > 5) { v.currentTime = 0; return; }
    if (click('.ytp-prev-button, button[aria-label="Previous video"]')) return;
    if (history.length > 1) history.back();
  };

  /* ---------- Suggestions and the unfolded two-column layout ---------- */
  var WIDE_FROM = 700; // CSS pixels; a folded phone is well under this
  var headerBottom = 0;
  function findRelated() {
    var section = document.querySelector(
      'ytm-item-section-renderer[section-identifier="related-items"], ytm-watch-next-secondary-results-renderer');
    if (section) return section;
    var item = document.querySelector(
      'ytm-watch ytm-video-with-context-renderer, ytm-watch ytm-compact-video-renderer, ytm-watch yt-lockup-view-model');
    return item ? item.closest('ytm-item-section-renderer') : null;
  }
  // YouTube sizes these from the full window width. Inline !important outranks its own rules.
  var sized = [];
  function fitPlayer(height) {
    sized.forEach(function (el) {
      ['height', 'min-height', 'max-height', 'padding'].forEach(function (p) { el.style.removeProperty(p); });
    });
    sized = [];
    if (!height) return;
    document.querySelectorAll('#player-container-id #player, #player-container-id #movie_player, ytm-watch .player-size, ytm-watch .player-placeholder')
      .forEach(function (el) {
        el.style.setProperty('height', height + 'px', 'important');
        el.style.setProperty('min-height', '0', 'important');
        el.style.setProperty('max-height', height + 'px', 'important');
        el.style.setProperty('padding', '0', 'important');
        sized.push(el);
      });
  }
  var lastHeight = 0;
  function layout() {
    var root = document.documentElement;
    var watching = location.pathname === '/watch';
    var related = watching ? findRelated() : null;
    if (related && related.getAttribute('data-lux') !== 'related') related.setAttribute('data-lux', 'related');
    var box = document.getElementById('player-container-id');
    var roomy = !!CONFIG.wide && window.innerWidth >= WIDE_FROM;
    if (watching !== root.classList.contains('lux-watch')) root.classList.toggle('lux-watch', watching);
    if ((roomy && !watching) !== root.classList.contains('lux-grid')) root.classList.toggle('lux-grid', roomy && !watching);
    var on = !!(roomy && !CONFIG.hideRelated && related && box && !document.fullscreenElement);
    var height = 0;
    if (on) {
      var side = Math.max(280, Math.round(window.innerWidth * 0.36));
      if (window.scrollY < 5 || !headerBottom) headerBottom = Math.max(0, Math.round(box.getBoundingClientRect().top));
      root.style.setProperty('--lux-side', side + 'px');
      height = Math.round((window.innerWidth - side) * 9 / 16);
      root.style.setProperty('--lux-video-h', height + 'px');
      root.style.setProperty('--lux-top', headerBottom + 'px');
    }
    // Touch the class only on a real change: the observer below watches it.
    if (on !== root.classList.contains('lux-wide')) {
      root.classList.toggle('lux-wide', on);
    }
    fitPlayer(height);
    if (height !== lastHeight) {
      lastHeight = height;
      window.dispatchEvent(new Event('resize')); // lets the player re-measure itself
    }
  }

  /* ---------- Cards: title over the thumbnail ---------- */
  var CARDS = ['ytm-video-with-context-renderer', 'ytm-compact-video-renderer', 'yt-lockup-view-model']
    .map(function (c) { return 'ytm-browse ' + c + ':not([data-lux-card]), ytm-search ' + c + ':not([data-lux-card])'; })
    .join(', ');
  // Finds the thumbnail and text blocks by what they contain, so class renames do not matter.
  function decorateCards() {
    if (!CONFIG.theme) return;
    document.querySelectorAll(CARDS).forEach(function (card) {
      var title = card.querySelector('h3, h4');
      var image = card.querySelector('img');
      if (!title || !image || title.contains(image)) return;
      var thumb = image;
      while (thumb.parentElement !== card && !thumb.parentElement.contains(title)) thumb = thumb.parentElement;
      var details = title;
      while (details.parentElement !== card && !details.parentElement.contains(image)) details = details.parentElement;
      if (details.parentElement !== thumb.parentElement) return;
      thumb.parentElement.setAttribute('data-lux-frame', '');
      thumb.setAttribute('data-lux-thumb', '');
      details.setAttribute('data-lux-details', '');
      card.setAttribute('data-lux-card', '');
    });
  }

  /* ---------- Red icons that ignore the CSS variables ---------- */
  function isRed(colour) {
    var m = /rgb\((\d+), (\d+), (\d+)/.exec(colour || '');
    return !!m && +m[1] > 170 && +m[2] < 70 && +m[3] < 90;
  }
  function recolour() {
    if (!CONFIG.theme) return;
    document.querySelectorAll('svg path:not([data-lux-c]), svg rect:not([data-lux-c])').forEach(function (shape) {
      var fill = getComputedStyle(shape).fill;
      if (!fill) return;
      shape.setAttribute('data-lux-c', '');
      if (isRed(fill)) shape.style.setProperty('fill', '#f38ba8', 'important');
    });
  }

  /* ---------- Feed filters, shown in a native panel ---------- */
  var BAR = 'ytm-feed-filter-chip-bar-renderer, ytm-browse ytm-chip-cloud-renderer, ytm-search ytm-chip-cloud-renderer';
  var CHIP = 'ytm-chip-cloud-chip-renderer, yt-chip-cloud-chip-view-model, chip-view-model';
  function chips() {
    var bars = document.querySelectorAll(BAR);
    for (var i = 0; i < bars.length; i++) {
      var found = bars[i].querySelectorAll(CHIP);
      // Only hide a bar once its chips are known to be reachable from the native button.
      if (found.length) {
        if (!bars[i].hasAttribute('data-lux-filters')) bars[i].setAttribute('data-lux-filters', '');
        return Array.prototype.slice.call(found);
      }
    }
    return [];
  }
  var hadFilters = false;
  function announceFilters() {
    var has = location.pathname !== '/watch' && chips().length > 0;
    if (has !== hadFilters && window.AndroidBridge) {
      hadFilters = has;
      window.AndroidBridge.onFilters(has);
    }
  }
  api.filters = function () {
    return chips().map(function (c) {
      var selected = c.classList.contains('selected') || !!c.querySelector('[aria-selected="true"]');
      return { label: c.textContent.trim(), selected: selected };
    });
  };
  api.pickFilter = function (index) {
    var chip = chips()[index];
    if (chip) (chip.querySelector('button, [role="tab"], .chip-container') || chip).click();
  };
  api.home = function () {
    if (location.pathname === '/') { window.scrollTo({ top: 0, behavior: 'smooth' }); return true; }
    return click('button.mobile-topbar-header-endpoint'); // stays inside the app, no full reload
  };
  window.addEventListener('resize', layout);
  document.addEventListener('fullscreenchange', layout);

  /* ---------- Settings menu helpers ---------- */
  api.position = function () { var v = video(); return v && !adShowing() ? Math.floor(v.currentTime) : 0; };
  api.clearSiteData = function () {
    try { localStorage.clear(); sessionStorage.clear(); } catch (e) { /* blocked */ }
    try {
      indexedDB.databases().then(function (all) { all.forEach(function (d) { indexedDB.deleteDatabase(d.name); }); });
    } catch (e) { /* unsupported */ }
  };
  // Page structure only: tag names, ids, classes and sizes. No text, links or attributes' contents.
  api.layoutReport = function () {
    var lines = ['window ' + innerWidth + 'x' + innerHeight + ' path ' + location.pathname +
                 ' wide ' + document.documentElement.classList.contains('lux-wide')];
    (function walk(el, depth) {
      if (depth > 16 || lines.length > 900 || /^(SCRIPT|STYLE|LINK|svg)$/i.test(el.tagName)) return;
      var r = el.getBoundingClientRect();
      var cls = typeof el.className === 'string' ? el.className.trim().split(/\s+/).slice(0, 3).join('.') : '';
      var section = el.getAttribute('section-identifier');
      lines.push(new Array(depth + 1).join(' ') + el.tagName.toLowerCase() + (el.id ? '#' + el.id : '') +
                 (cls ? '.' + cls : '') + (section ? '[' + section + ']' : '') + ' ' +
                 Math.round(r.x) + ',' + Math.round(r.y) + ' ' + Math.round(r.width) + 'x' + Math.round(r.height));
      for (var i = 0; i < el.children.length && i < 5; i++) walk(el.children[i], depth + 1);
    })(document.body, 0);
    return lines.join('\n');
  };

  /* ---------- Survive YouTube's soft navigations ---------- */
  var pending = false;
  function refresh() {
    pending = false;
    ensureStyle();
    skipAds();
    layout();
    decorateCards();
    recolour();
    announceFilters();
  }
  function observe() {
    if (!document.documentElement) return setTimeout(observe, 10);
    new MutationObserver(function () {
      // setTimeout, not requestAnimationFrame, so this still runs with the screen off.
      if (!pending) { pending = true; setTimeout(refresh, 150); }
    }).observe(document.documentElement, {
      childList: true, subtree: true, attributes: true, attributeFilter: ['class']
    });
    refresh();
  }
  observe();
  document.addEventListener('DOMContentLoaded', refresh);

  // Keeps "Video paused. Continue watching?" from stopping long background sessions.
  setInterval(function () { window._lact = Date.now(); }, 60000);

  // Leaving the watch page with nothing playing clears the media notification.
  var wasWatching = false;
  setInterval(function () {
    var v = video();
    var watching = location.pathname === '/watch' || !!(v && !v.paused && !v.muted);
    if (wasWatching && !watching && window.AndroidBridge) {
      window.AndroidBridge.onPlayback('', '', '', 0, 0, false, 1);
    }
    wasWatching = watching;
  }, 2000);
})();
