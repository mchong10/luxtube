/* LuxTube page script. Runs before YouTube's own scripts; safe to run twice. */
(function () {
  'use strict';
  if (window.__luxtube || !/(^|\.)youtube\.com$/.test(location.hostname)) return;

  var CSS = "__LUXTUBE_CSS__";
  var api = (window.__luxtube = {});

  /* ---------- Page Visibility spoof ---------- */
  function fixed(name, value) {
    try {
      Object.defineProperty(document, name, { configurable: true, get: function () { return value; } });
    } catch (e) { /* already locked */ }
  }
  fixed('hidden', false);
  fixed('webkitHidden', false);
  fixed('visibilityState', 'visible');
  fixed('webkitVisibilityState', 'visible');
  ['visibilitychange', 'webkitvisibilitychange', 'freeze'].forEach(function (type) {
    window.addEventListener(type, function (e) { e.stopImmediatePropagation(); }, true);
  });

  /* ---------- Remove ad data before the player sees it ---------- */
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

  /* ---------- Survive YouTube's soft navigations ---------- */
  var pending = false;
  function refresh() {
    pending = false;
    ensureStyle();
    skipAds();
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
