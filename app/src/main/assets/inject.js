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

  /* ---------- Page data: drop ads, note the subscriber count ---------- */
  var AD_KEYS = ['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams'];
  function prune(data) {
    if (CONFIG.adBlock && data && typeof data === 'object') {
      [data, data.playerResponse].forEach(function (o) {
        if (o) AD_KEYS.forEach(function (k) { if (k in o) delete o[k]; });
      });
    }
    return data;
  }
  // Depth and size are bounded so a large response cannot stall the page.
  function walk(value, visit) {
    var budget = 60000;
    (function step(v, path, depth) {
      if (depth > 24 || --budget < 0) return;
      if (v && typeof v === 'object') {
        for (var k in v) step(v[k], path + '.' + k, depth + 1);
      } else if (typeof v === 'string') {
        visit(v, path);
      }
    })(value, '', 0);
  }
  var owner = { id: '', subs: '' };
  var mediaKeys = [];
  function harvest(data) {
    try {
      var c = data && data.contents;
      if (c && (c.singleColumnWatchNextResults || c.twoColumnWatchNextResults)) {
        var endpoint = data.currentVideoEndpoint && data.currentVideoEndpoint.watchEndpoint;
        var found = '';
        walk([data.contents, data.engagementPanels], function (v) {
          if (!found && /^[\d.,]+\s?([KMB]|thousand|million|billion)?\s?subscribers?$/i.test(v)) found = v;
        });
        owner = { id: (endpoint && endpoint.videoId) || '', subs: found };
      }
      // Which fields carry comment pictures, for the layout report. Field names only.
      if (data && (data.frameworkUpdates || data.onResponseReceivedEndpoints)) {
        walk(data, function (v, path) {
          if (mediaKeys.length >= 12 || !/gif|giphy|tenor|sticker|attachment/i.test(path + ' ' + v)) return;
          var key = path.replace(/\.\d+(?=\.|$)/g, '[]');
          if (/comment/i.test(key) && mediaKeys.indexOf(key) < 0) mediaKeys.push(key);
        });
      }
    } catch (e) { /* diagnostics must never break the page */ }
    return data;
  }
  var parse = JSON.parse;
  JSON.parse = function () { return harvest(prune(parse.apply(this, arguments))); };
  if (window.Response) {
    var json = Response.prototype.json;
    Response.prototype.json = function () {
      return json.apply(this, arguments).then(function (d) { return harvest(prune(d)); });
    };
  }
  if (CONFIG.adBlock) {
    var initial;
    try {
      Object.defineProperty(window, 'ytInitialPlayerResponse', {
        configurable: true,
        get: function () { return initial; },
        set: function (v) { initial = prune(v); }
      });
    } catch (e) { /* declared by the page already */ }
  }

  /* ---------- Keep playing while nobody can see the page ---------- */
  // In the mini player, picture-in-picture or with the screen off there is nothing to tap, so a
  // pause from YouTube's own code is ignored. The app, media buttons and the system still pause.
  var held = false, compact = false, allowPause = false;
  var pauses = [], scriptPauseAt = 0;
  function note(what) {
    pauses.push(new Date().toISOString().slice(11, 19) + ' ' + what + (compact ? ' mini' : '') + (held ? ' hidden' : ''));
    if (pauses.length > 12) pauses.shift();
  }
  function allowed(fn) {
    return function () {
      var before = allowPause;
      allowPause = true;
      try { return fn.apply(this, arguments); } finally { allowPause = before; }
    };
  }
  if (window.HTMLMediaElement) {
    var nativePause = HTMLMediaElement.prototype.pause;
    HTMLMediaElement.prototype.pause = function () {
      if (!allowPause && (held || compact)) { note('ignored a page pause'); return; }
      scriptPauseAt = Date.now();
      return nativePause.apply(this, arguments);
    };
    document.addEventListener('pause', function (e) {
      if (e.target && !e.target.ended) note(Date.now() - scriptPauseAt < 500 ? 'paused by script' : 'paused by system');
    }, true);
  }
  if (navigator.mediaSession && navigator.mediaSession.setActionHandler) {
    var setHandler = navigator.mediaSession.setActionHandler.bind(navigator.mediaSession);
    try {
      navigator.mediaSession.setActionHandler = function (action, handler) {
        setHandler(action, handler ? allowed(handler) : handler);
      };
    } catch (e) { /* locked */ }
  }
  api.setHeld = function (on) { held = !!on; };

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

  // Videos that start by themselves in a feed. Resumed if that same player becomes the watch page.
  var heldBack = null;
  function stopPreview(v) {
    if (location.pathname === '/watch') return false;
    if (!v.muted && !v.closest('ytm-video-preview, ytm-video-preview-portal, #video-preview-portal, .inline-on-thumbnail')) return false;
    if (!v.paused) { heldBack = v; allowed(function () { v.pause(); })(); }
    return true;
  }

  // Media events do not bubble, but a capturing listener on document sees every <video>.
  ['play', 'playing', 'pause', 'ended', 'seeked', 'ratechange', 'loadedmetadata', 'durationchange', 'timeupdate']
    .forEach(function (type) {
      document.addEventListener(type, function (e) {
        if (!e.target || e.target.tagName !== 'VIDEO') return;
        if (stopPreview(e.target)) return;
        skipAds();
        if (type === 'loadedmetadata') api.reportSize();
        report(type !== 'timeupdate');
      }, true);
    });

  /* ---------- Controls used by the lock screen ---------- */
  api.play = function () { var v = video(); if (v) v.play(); };
  api.pause = allowed(function () { var v = video(); if (v) v.pause(); });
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
  /* Inline !important outranks YouTube's own rules. What the page had set is put back afterwards. */
  function override(list, el, styles) {
    var before = Object.keys(styles).map(function (p) {
      var old = [p, el.style.getPropertyValue(p), el.style.getPropertyPriority(p)];
      el.style.setProperty(p, styles[p], 'important');
      return old;
    });
    list.push({ el: el, before: before });
  }
  function restore(list) {
    list.splice(0).forEach(function (entry) {
      entry.before.forEach(function (old) {
        if (old[1]) entry.el.style.setProperty(old[0], old[1], old[2]);
        else entry.el.style.removeProperty(old[0]);
      });
    });
  }

  // YouTube sizes these from the full window width.
  var sized = [];
  function fitPlayer(height) {
    restore(sized);
    if (!height) return;
    document.querySelectorAll('#player-container-id #player, #player-container-id #movie_player, ytm-watch .player-size, ytm-watch .player-placeholder')
      .forEach(function (el) {
        override(sized, el, { height: height + 'px', 'min-height': '0', 'max-height': height + 'px', padding: '0' });
      });
  }

  /* Comments and descriptions open under the video instead of over it. */
  var docked = [];
  function dockPanels(top, width) {
    restore(docked);
    if (!width) return;
    var height = window.innerHeight - top + 'px';
    document.querySelectorAll('panel-container > *, bottom-sheet-container > *, ytm-engagement-panel, .engagement-panel-container')
      .forEach(function (el) {
        if (el.getBoundingClientRect().height < 80) return;
        if (docked.some(function (d) { return d.el.contains(el); })) return;
        override(docked, el, { position: 'fixed', top: top + 'px', left: '0', right: 'auto', bottom: 'auto',
          width: width + 'px', height: height, 'max-height': height, transform: 'none', 'z-index': '5' });
      });
  }
  // Panels open on a tap without always adding elements, so look again shortly after one.
  document.addEventListener('click', function () { setTimeout(layout, 60); setTimeout(layout, 450); }, true);

  api.setCompact = function (on) {
    compact = !!on;
    document.documentElement.classList.toggle('lux-mini', compact);
    layout();
    window.dispatchEvent(new Event('resize'));
  };

  var lastHeight = 0;
  function layout() {
    var root = document.documentElement;
    var watching = location.pathname === '/watch';
    var related = watching ? findRelated() : null;
    if (related && related.getAttribute('data-lux') !== 'related') related.setAttribute('data-lux', 'related');
    var box = document.getElementById('player-container-id');
    if (compact !== root.classList.contains('lux-mini')) root.classList.toggle('lux-mini', compact);
    if (compact) {
      if (root.classList.contains('lux-wide')) root.classList.remove('lux-wide');
      dockPanels(0, 0);
      fitPlayer(window.innerHeight);
      lastHeight = -1;
      return;
    }
    if (watching && heldBack) { var resume = heldBack; heldBack = null; resume.play(); }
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
    // An open panel can mark everything behind it as untouchable.
    for (var el = on ? related : null; el; el = el.parentElement) {
      if (el.inert) el.inert = false;
    }
    fitPlayer(height);
    if (on) dockPanels(headerBottom + height, window.innerWidth - side); else dockPanels(0, 0);
    if (height !== lastHeight) {
      lastHeight = height;
      window.dispatchEvent(new Event('resize')); // lets the player re-measure itself
    }
  }

  /* ---------- Cards: title over the thumbnail ---------- */
  var CARDS = ['ytm-video-with-context-renderer', 'ytm-compact-video-renderer', 'yt-lockup-view-model',
    'ytm-channel-featured-video-renderer'];
  var UNDECORATED = CARDS.map(function (c) { return c + ':not([data-lux-card])'; }).join(', ');
  // Finds the thumbnail and text blocks by what they contain, so class renames do not matter.
  function decorateCards() {
    if (!CONFIG.theme) return;
    document.querySelectorAll(UNDECORATED).forEach(function (card) {
      var title = card.querySelector('h3, h4');
      var image = card.querySelector('img');
      if (!title || !image || title.contains(image)) return;
      var thumb = image;
      while (thumb.parentElement !== card && !thumb.parentElement.contains(title)) thumb = thumb.parentElement;
      var details = title;
      while (details.parentElement !== card && !details.parentElement.contains(image)) details = details.parentElement;
      if (details.parentElement !== thumb.parentElement) return;
      if (thumb.parentElement !== card) thumb.parentElement.setAttribute('data-lux-frame', '');
      thumb.setAttribute('data-lux-thumb', '');
      details.setAttribute('data-lux-details', '');
      card.setAttribute('data-lux-card', '');
    });
    // The glow behind a card is its own thumbnail, which may arrive late.
    document.querySelectorAll('[data-lux-card]:not([data-lux-art])').forEach(function (card) {
      var image = card.querySelector('[data-lux-thumb] img, img[data-lux-thumb]');
      if (!image || !/^https:|^data:image/.test(image.src)) return;
      card.style.setProperty('--lux-art', 'url("' + image.src.replace(/"/g, '%22') + '")');
      card.setAttribute('data-lux-art', '');
    });
  }

  /* ---------- Under the video: channel name, subscribers, like count ---------- */
  function setText(el, value) { if (el.textContent !== value) el.textContent = value; }
  function decorateOwner() {
    if (location.pathname !== '/watch') return;
    var box = document.querySelector('.ytCompactifyVideoActionBarViewModelChannelBarContainer');
    if (box) {
      var i = info();
      var label = box.querySelector('.lux-owner');
      if (!label) {
        label = document.createElement('div');
        label.className = 'lux-owner';
        label.appendChild(document.createElement('b'));
        label.appendChild(document.createElement('span'));
        label.addEventListener('click', function () {
          var avatar = box.querySelector('.ytSpecAvatarShapeButton, avatar-view-model');
          if (avatar) avatar.click();
        });
        box.appendChild(label);
      }
      setText(label.firstChild, i.channel);
      setText(label.lastChild, !owner.id || owner.id === i.id ? owner.subs : '');
    }
    var like = document.querySelector('ytm-slim-video-metadata-section-renderer like-button-view-model');
    if (!like || !CONFIG.likes) return;
    var parts = document.querySelectorAll('.ytVideoSubtitleViewModelSubstring');
    var count = '';
    for (var n = 0; n < parts.length && !count; n++) {
      var m = /^\s*([\d.,]+\s?[KMB]?)\s+likes?\b/i.exec(parts[n].textContent);
      if (m) count = m[1];
    }
    if (count && like.getAttribute('data-lux-likes') !== count) like.setAttribute('data-lux-likes', count);
    if (!count && like.hasAttribute('data-lux-likes')) like.removeAttribute('data-lux-likes');
  }

  /* Room under the last item, so the mini player does not cover it. */
  api.setBottom = function (px) {
    var app = document.querySelector('ytm-app');
    if (app) app.style.setProperty('padding-bottom', px + 'px', 'important');
  };

  // YouTube's drag-to-dismiss and scroll locking would otherwise swallow scrolling in a docked
  // panel, and in the suggestions beside it.
  window.addEventListener('touchmove', function (e) {
    if (document.documentElement.classList.contains('lux-wide') && e.target.closest &&
        e.target.closest('.engagement-panel-content-wrapper, [data-lux="related"]')) e.stopImmediatePropagation();
  }, { capture: true, passive: true });

  /* ---------- Pull down to reload a feed ---------- */
  var PULL = 130; // how far the finger travels before letting go reloads
  var pullFrom = null, pulled = 0, spinner = null;
  function canPull(target) {
    var path = location.pathname;
    return (path === '/' || path === '/feed/subscriptions') && window.scrollY <= 0 &&
      !document.documentElement.classList.contains('lux-searching') &&
      !(target.closest && target.closest('yt-searchbox, header, .lux-forget'));
  }
  function drawPull() {
    if (!spinner) {
      spinner = document.createElement('div');
      spinner.className = 'lux-pull';
      spinner.appendChild(document.createElement('i'));
    }
    if (!spinner.parentNode) document.body.appendChild(spinner);
    var far = Math.min(pulled, PULL * 1.3);
    spinner.style.transform = 'translate(-50%, ' + Math.round(far * 0.6) + 'px)';
    spinner.style.opacity = Math.min(1, far / PULL);
    spinner.firstChild.style.transform = 'rotate(' + Math.round(far * 2.4) + 'deg)';
    spinner.classList.toggle('lux-ready', pulled >= PULL);
  }
  function endPull(reload) {
    var go = reload && pullFrom && pulled >= PULL;
    pullFrom = null;
    pulled = 0;
    if (!spinner) return;
    if (go) {
      spinner.classList.add('lux-loading');
      location.reload();
    } else {
      spinner.remove();
    }
  }
  document.addEventListener('touchstart', function (e) {
    var t = e.touches[0];
    pullFrom = e.touches.length === 1 && canPull(e.target) ? { x: t.clientX, y: t.clientY } : null;
    pulled = 0;
  }, { capture: true, passive: true });
  document.addEventListener('touchmove', function (e) {
    if (!pullFrom) return;
    var t = e.touches[0];
    var dy = t.clientY - pullFrom.y;
    if (e.touches.length > 1 || window.scrollY > 0 || (!pulled && Math.abs(t.clientX - pullFrom.x) > Math.abs(dy))) {
      return endPull(false);
    }
    pulled = Math.max(0, dy);
    if (pulled > 12) drawPull();
  }, { capture: true, passive: true });
  document.addEventListener('touchend', function () { endPull(true); }, { capture: true, passive: true });
  document.addEventListener('touchcancel', function () { endPull(false); }, { capture: true, passive: true });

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
      if (isRed(fill)) shape.style.setProperty('fill', CONFIG.accent, 'important');
      if (isRed(fill)) shape.setAttribute('data-lux-c', 'red');
    });
  }

  // Watched and played bars, whatever their classes are called.
  function recolourBars() {
    if (!CONFIG.theme) return;
    document.querySelectorAll('[class*="rogress"]:not([data-lux-bar]), [class*="esume"]:not([data-lux-bar])').forEach(function (bar) {
      var style = getComputedStyle(bar);
      var image = style.backgroundImage.indexOf('gradient') >= 0 && isRed(style.backgroundImage);
      if (!image && !isRed(style.backgroundColor)) return;
      bar.setAttribute('data-lux-bar', '');
      bar.style.setProperty('background', 'var(--lux-red)', 'important');
    });
  }
  api.setAccent = function (hex) {
    var sheet = document.getElementById('luxtube-theme');
    CSS = CSS.split(CONFIG.accent).join(hex);
    CONFIG.accent = hex;
    if (sheet) sheet.textContent = CSS;
    document.querySelectorAll('[data-lux-c="red"]').forEach(function (s) { s.style.setProperty('fill', hex, 'important'); });
  };

  /* ---------- Search: room to type, and past searches that can be removed ---------- */
  var HIDDEN = 'lux-hidden-searches';
  function hiddenSearches() {
    try { return JSON.parse(localStorage.getItem(HIDDEN)) || []; } catch (e) { return []; }
  }
  function keepHidden(list) {
    try { localStorage.setItem(HIDDEN, JSON.stringify(list.slice(-200))); } catch (e) { /* blocked */ }
  }
  function forget(queries) {
    var list = hiddenSearches();
    queries.forEach(function (q) {
      if (list.indexOf(q) < 0) list.push(q);
      // Delete it too, where YouTube keeps its own copy in the page's storage.
      try {
        Object.keys(localStorage).forEach(function (k) {
          if (k !== HIDDEN && /search|sugg|history/i.test(k) && String(localStorage.getItem(k)).indexOf(q) >= 0) {
            localStorage.removeItem(k);
          }
        });
      } catch (e) { /* blocked */ }
    });
    keepHidden(list);
    decorateSearch();
  }
  function queryOf(row) {
    var el = row.querySelector('.ytSuggestionComponentLeftContainer') || row;
    return el.textContent.replace(/\u00d7/g, '').trim().toLowerCase();
  }
  function forgetButton(kind, label, name, action) {
    var b = document.createElement('button');
    b.type = 'button';
    b.className = 'lux-forget lux-forget-' + kind;
    b.textContent = label;
    b.setAttribute('aria-label', name);
    b.luxAction = action;
    return b;
  }
  // Registered first, so YouTube never sees a tap on these as choosing the suggestion.
  ['pointerdown', 'pointerup', 'mousedown', 'mouseup', 'touchstart', 'touchend', 'click'].forEach(function (type) {
    window.addEventListener(type, function (e) {
      var b = e.target && e.target.closest && e.target.closest('.lux-forget');
      if (!b) return;
      e.stopImmediatePropagation();
      if (type === 'mousedown') e.preventDefault(); // the keyboard stays up
      if (type === 'click') { e.preventDefault(); b.luxAction(); }
    }, true);
  });
  function decorateSearch() {
    var input = document.querySelector('input.ytSearchboxComponentInput');
    // Focus, open suggestions or a results page: none of these depend on our own styling.
    var list = document.querySelector('.ytSearchboxComponentSuggestionsContainer');
    var searching = !!input && input.getBoundingClientRect().width > 0 &&
      (document.activeElement === input || location.pathname === '/results' ||
       (!!list && list.getBoundingClientRect().height > 0));
    var root = document.documentElement;
    if (searching !== root.classList.contains('lux-searching')) root.classList.toggle('lux-searching', searching);
    var box = document.querySelector('.ytSearchboxComponentSuggestionsContainer');
    if (!box) return;
    // With nothing typed, the suggestions are the past searches.
    var past = searching && !input.value;
    var hidden = hiddenSearches();
    var shown = [];
    box.querySelectorAll('.ytSuggestionComponentSuggestion').forEach(function (row) {
      var q = queryOf(row);
      var gone = past && hidden.indexOf(q) >= 0;
      if (gone) {
        row.style.setProperty('display', 'none', 'important');
        row.setAttribute('data-lux-gone', '');
      } else if (row.hasAttribute('data-lux-gone')) {
        row.style.removeProperty('display');
        row.removeAttribute('data-lux-gone');
      }
      var one = row.querySelector('.lux-forget-one');
      if (!past || gone) { if (one) one.remove(); return; }
      shown.push(q);
      if (!one) row.appendChild(forgetButton('one', '\u00d7', 'Remove search', function () { forget([queryOf(row)]); }));
    });
    var all = box.querySelector('.lux-forget-all');
    if (!shown.length) { if (all) all.remove(); return; }
    if (!all) {
      box.appendChild(forgetButton('all', 'Clear search history', 'Clear search history', function () {
        forget(Array.prototype.map.call(box.querySelectorAll('.ytSuggestionComponentSuggestion'), queryOf));
      }));
    }
  }
  document.addEventListener('click', function () { setTimeout(decorateSearch, 350); }, true);
  // Searching for something again brings it back.
  var lastQuery = '';
  function rememberSearch() {
    var m = location.pathname === '/results' && /[?&]search_query=([^&]*)/.exec(location.search);
    var q = m ? decodeURIComponent(m[1].replace(/\+/g, ' ')).trim().toLowerCase() : '';
    if (q === lastQuery) return;
    lastQuery = q;
    var list = hiddenSearches();
    if (q && list.indexOf(q) >= 0) keepHidden(list.filter(function (x) { return x !== q; }));
  }
  ['focusin', 'focusout', 'input'].forEach(function (type) {
    document.addEventListener(type, function () { setTimeout(decorateSearch, 200); }, true);
  });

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
    lines.push('pauses: ' + (pauses.join('; ') || 'none'));
    lines.push('comment media fields: ' + (mediaKeys.join(' ') || 'none seen'));
    try { lines.push('storage keys: ' + Object.keys(localStorage).slice(0, 30).join(' ')); } catch (e) { /* blocked */ }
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
    decorateOwner();
    recolour();
    recolourBars();
    rememberSearch();
    decorateSearch();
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
