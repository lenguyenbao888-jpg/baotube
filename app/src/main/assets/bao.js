/*
 * BaoTube – script chạy trong trang m.youtube.com
 *  1. Chặn quảng cáo (xoá dữ liệu quảng cáo khỏi JSON + tự bỏ qua nếu vẫn lọt)
 *  2. Phát nền (giả trạng thái "đang hiển thị" để YouTube không tự tạm dừng)
 *  3. Báo thông tin video đang phát về app để hiện thông báo điều khiển
 *  4. Bật/tắt ẩn Shorts, bình luận, tab "Bạn", dạng danh sách (qua class trên <html>)
 */
(function () {
  'use strict';
  if (window.__baoInit) return;
  window.__baoInit = true;

  var cfg = {
    blockAds: true,
    backgroundPlay: true,
    showShorts: false,
    showComments: false,
    showYou: false,
    listLayout: false
  };

  // Đọc cấu hình từ app (phải đọc TRƯỚC khi ghi đè JSON.parse bên dưới)
  try {
    if (window.BaoBridge) {
      var initial = JSON.parse(window.BaoBridge.getConfig());
      for (var k in initial) cfg[k] = initial[k];
    }
  } catch (e) {}

  window.__baoSetConfig = function (c) {
    try {
      if (typeof c === 'string') c = JSON.parse(c);
      for (var k in c) cfg[k] = c[k];
    } catch (e) {}
    applyClasses();
  };

  /* ------------------------------------------------------------------ CSS */
  var CSS = "%%CSS%%"; // Kotlin thay bằng nội dung bao.css

  function whenRoot(fn) {
    if (document.documentElement) { fn(); return; }
    var mo = new MutationObserver(function () {
      if (document.documentElement) { mo.disconnect(); fn(); }
    });
    mo.observe(document, { childList: true });
  }

  function injectStyle() {
    if (document.getElementById('bao-style')) return;
    var host = document.head || document.documentElement;
    if (!host) return;
    var s = document.createElement('style');
    s.id = 'bao-style';
    s.textContent = CSS;
    host.appendChild(s);
  }

  function applyClasses() {
    var el = document.documentElement;
    if (!el) return;
    var cl = el.classList;
    cl.toggle('bao-noads', !!cfg.blockAds);
    cl.toggle('bao-noshorts', !cfg.showShorts);
    cl.toggle('bao-nocomments', !cfg.showComments);
    cl.toggle('bao-noyou', !cfg.showYou);
    cl.toggle('bao-list', !!cfg.listLayout);
  }

  whenRoot(function () { injectStyle(); applyClasses(); });

  /* ------------------------------------------------- Chặn quảng cáo: JSON */
  function strip(o) {
    if (!o || typeof o !== 'object') return o;
    if (o.adPlacements) o.adPlacements = [];
    if (o.adSlots) o.adSlots = [];
    if (o.playerAds) delete o.playerAds;
    if (o.playerResponse && typeof o.playerResponse === 'object') strip(o.playerResponse);
    return o;
  }

  try {
    var nativeParse = JSON.parse;
    JSON.parse = function () {
      var r = nativeParse.apply(this, arguments);
      try { if (cfg.blockAds) strip(r); } catch (e) {}
      return r;
    };
  } catch (e) {}

  try {
    var nativeJson = Response.prototype.json;
    Response.prototype.json = function () {
      return nativeJson.apply(this, arguments).then(function (r) {
        try { if (cfg.blockAds) strip(r); } catch (e) {}
        return r;
      });
    };
  } catch (e) {}

  try {
    var ipr;
    Object.defineProperty(window, 'ytInitialPlayerResponse', {
      configurable: true,
      enumerable: true,
      get: function () { return ipr; },
      set: function (v) {
        try { if (cfg.blockAds) strip(v); } catch (e) {}
        ipr = v;
      }
    });
  } catch (e) {}

  /* ------------------------------------- Chặn quảng cáo: dự phòng lúc chạy */
  var SKIP_SELECTORS = [
    '.ytp-ad-skip-button',
    '.ytp-ad-skip-button-modern',
    '.ytp-skip-ad-button',
    '.ytp-ad-skip-button-container button',
    '.ytp-ad-overlay-close-button',
    '.ytp-ad-overlay-close-container'
  ].join(',');

  function adTick() {
    var v = document.querySelector('video');
    if (!v) return;
    var player = document.querySelector('#movie_player, .html5-video-player');
    var adShowing = !!(player && player.classList.contains('ad-showing')) ||
      !!document.querySelector('.ad-showing');

    if (cfg.blockAds && adShowing) {
      try {
        if (!v.__baoAd) { v.__baoAd = true; v.__baoMuted = v.muted; }
        v.muted = true;
        v.playbackRate = 16;
        if (isFinite(v.duration) && v.duration > 0) v.currentTime = v.duration;
        var btns = document.querySelectorAll(SKIP_SELECTORS);
        for (var i = 0; i < btns.length; i++) { try { btns[i].click(); } catch (e) {} }
        if (v.paused && !v.ended) { var p = v.play(); if (p && p.catch) p.catch(function () {}); }
      } catch (e) {}
    } else if (v.__baoAd) {
      v.__baoAd = false;
      try { v.muted = !!v.__baoMuted; v.playbackRate = 1; } catch (e) {}
    }
  }
  setInterval(adTick, 400);

  /* --------------------------------------------------------- Phát nền */
  try {
    var hiddenDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'hidden');
    var stateDesc = Object.getOwnPropertyDescriptor(Document.prototype, 'visibilityState');
    Object.defineProperty(document, 'hidden', {
      configurable: true,
      get: function () { return cfg.backgroundPlay ? false : hiddenDesc.get.call(document); }
    });
    Object.defineProperty(document, 'visibilityState', {
      configurable: true,
      get: function () { return cfg.backgroundPlay ? 'visible' : stateDesc.get.call(document); }
    });
    var nativeHasFocus = document.hasFocus;
    document.hasFocus = function () { return cfg.backgroundPlay ? true : nativeHasFocus.call(document); };
  } catch (e) {}

  ['visibilitychange', 'webkitvisibilitychange'].forEach(function (ev) {
    document.addEventListener(ev, function (e) {
      if (cfg.backgroundPlay) e.stopImmediatePropagation();
    }, true);
  });

  /* ------------------------------------- Báo video đang phát về cho app */
  function videoId() {
    try {
      var u = new URL(location.href);
      var v = u.searchParams.get('v');
      if (v) return v;
      var m = u.pathname.match(/^\/(?:shorts|embed|live)\/([\w-]{6,})/);
      return m ? m[1] : '';
    } catch (e) { return ''; }
  }

  function meta() {
    var title = '', artist = '', art = '';
    try {
      var md = navigator.mediaSession && navigator.mediaSession.metadata;
      if (md) {
        title = md.title || '';
        artist = md.artist || '';
        if (md.artwork && md.artwork.length) art = md.artwork[md.artwork.length - 1].src || '';
      }
    } catch (e) {}
    if (!title) title = (document.title || '').replace(/\s*-\s*YouTube\s*$/, '');
    return { title: title, artist: artist, art: art };
  }

  var lastSig = '';
  function report(force) {
    if (!window.BaoBridge) return;
    var v = document.querySelector('video');
    if (!v) return;
    var m = meta();
    var id = videoId();
    var playing = !v.paused && !v.ended;
    var sig = id + '|' + m.title + '|' + playing;
    if (!force && sig === lastSig) return;
    lastSig = sig;
    try {
      window.BaoBridge.onMedia(JSON.stringify({
        id: id,
        title: m.title,
        artist: m.artist,
        art: m.art,
        playing: playing,
        pos: v.currentTime || 0,
        dur: isFinite(v.duration) ? v.duration : 0
      }));
    } catch (e) {}
  }

  ['play', 'pause', 'ended', 'loadedmetadata', 'seeked'].forEach(function (ev) {
    document.addEventListener(ev, function (e) {
      if (e.target && e.target.tagName === 'VIDEO') {
        // loadedmetadata: chờ một chút để YouTube kịp cập nhật tiêu đề
        setTimeout(function () { report(true); }, ev === 'loadedmetadata' ? 1200 : 50);
      }
    }, true);
  });
  setInterval(function () { report(false); }, 2000);

  /* ----------------------------------- Lệnh từ nút thông báo (phát/tạm dừng) */
  window.__baoCmd = function (c) {
    var v = document.querySelector('video');
    if (!v) return;
    if (c === 'play') {
      var p = v.play();
      if (p && p.catch) p.catch(function () {});
    } else if (c === 'pause') {
      v.pause();
    } else if (typeof c === 'string' && c.indexOf('seek:') === 0) {
      var t = parseFloat(c.slice(5));
      if (isFinite(t)) v.currentTime = t;
    }
  };

  // YouTube là SPA: nhắc lại class định kỳ phòng khi bị ghi đè
  setInterval(function () { injectStyle(); applyClasses(); }, 2000);
})();
