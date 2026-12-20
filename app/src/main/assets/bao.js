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

  /* ------------------------------ Đã lưu: nút dấu trang cạnh tiêu đề video */
  var saved = {};
  var ITEM_SEL = 'ytm-media-item, ytm-video-with-context-renderer, ytm-compact-video-renderer';
  var ACTION_SEL = 'button, [role="button"], yt-icon-button, c3-material-button, ytm-menu, ' +
    'ytm-menu-renderer, .media-item-menu, .icon-button';
  var BM_FILLED = 'M17,3H7c-1.1,0 -1.99,0.9 -1.99,2L5,21l7,-3 7,3V5c0,-1.1 -0.9,-2 -2,-2z';
  var BM_OUTLINE = 'M17,3L7,3c-1.1,0 -1.99,0.9 -1.99,2L5,21l7,-3 7,3L19,5c0,-1.1 -0.9,-2 -2,-2z' +
    'M17,18l-5,-2.18L7,18L7,5h10v13z';

  function bmSvg(on) {
    return '<svg viewBox="0 0 24 24" width="24" height="24"><path fill="' + (on ? '#FF8A00' : 'currentColor') +
      '" d="' + (on ? BM_FILLED : BM_OUTLINE) + '"/></svg>';
  }

  function setSavedIds(ids) {
    saved = {};
    for (var i = 0; ids && i < ids.length; i++) saved[ids[i]] = true;
    refreshBookmarks();
  }
  window.__baoSetSaved = setSavedIds;

  try {
    if (window.BaoBridge) setSavedIds(JSON.parse(window.BaoBridge.getSavedIds()));
  } catch (e) {}

  function itemInfo(el) {
    var a = el.querySelector('a[href*="/watch?v="]');
    if (!a) return null;
    var m = /[?&]v=([\w-]{6,})/.exec(a.getAttribute('href') || '');
    if (!m) return null;
    var t = el.querySelector('.media-item-headline, .compact-media-item-headline, h3, [role="heading"]');
    var c = el.querySelector('.YtmBadgeAndBylineRendererItemByline, .media-item-byline, ' +
      '.compact-media-item-byline, ytm-badge-and-byline-renderer');
    var title = ((t && t.textContent) || a.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim();
    var channel = ((c && c.textContent) || '').replace(/\s+/g, ' ').trim();
    return { id: m[1], title: title, channel: channel };
  }

  function paintButton(b) {
    var info = b.__baoItem && itemInfo(b.__baoItem);
    var on = !!(info && saved[info.id]);
    if (b.__baoOn === on) return;
    b.__baoOn = on;
    b.innerHTML = bmSvg(on);
  }

  function refreshBookmarks() {
    var bs = document.querySelectorAll('.bao-bm');
    for (var i = 0; i < bs.length; i++) paintButton(bs[i]);
  }

  var toastEl = null, toastTimer = 0;
  function toast(msg) {
    try {
      if (!toastEl || !toastEl.isConnected) {
        toastEl = document.createElement('div');
        toastEl.setAttribute('style', 'position:fixed;left:50%;bottom:90px;transform:translateX(-50%);' +
          'z-index:2147483647;background:rgba(30,30,30,.95);color:#fff;padding:10px 18px;border-radius:20px;' +
          'font:14px sans-serif;pointer-events:none;transition:opacity .2s;opacity:0');
        (document.body || document.documentElement).appendChild(toastEl);
      }
      toastEl.textContent = msg;
      toastEl.style.opacity = '1';
      clearTimeout(toastTimer);
      toastTimer = setTimeout(function () { toastEl.style.opacity = '0'; }, 1600);
    } catch (e) {}
  }

  function toggleInfo(info) {
    if (!info || !info.id || !window.BaoBridge) return;
    var now = false;
    try { now = window.BaoBridge.toggleSaved(JSON.stringify(info)); } catch (err) { return; }
    if (now) saved[info.id] = true; else delete saved[info.id];
    refreshBookmarks();
    toast(now ? 'Đã lưu video' : 'Đã bỏ lưu video');
  }

  /* Nút hành động gốc của YouTube (Lưu / ⋮) đòi đăng nhập: ẩn đi, thay bằng nút của BaoTube */
  function isActionEl(n) {
    if (n.classList.contains('bao-bm') || n.closest('.bao-bm')) return false;
    if (n.closest('a[href]')) return false;                 // nằm trong link thumbnail/tiêu đề
    if (n.querySelector('a[href], h3, .bao-bm')) return false; // vỏ bọc cả video, không phải nút
    return true;
  }

  function hideNatives(el) {
    var c = el.querySelectorAll(ACTION_SEL);
    for (var i = 0; i < c.length; i++) {
      if (isActionEl(c[i])) c[i].setAttribute('data-bao-hide', '1');
    }
  }

  function addButton(el) {
    if (el.getAttribute('data-bao-bm')) { hideNatives(el); return; } // nút gốc có thể hiện ra muộn
    if (el.querySelector('[data-bao-bm]') || (el.parentNode && el.parentNode.closest &&
        el.parentNode.closest('[data-bao-bm]'))) return;
    if (!itemInfo(el)) return;
    el.setAttribute('data-bao-bm', '1');
    hideNatives(el);

    var b = document.createElement('button');
    b.className = 'bao-bm';
    b.type = 'button';
    b.setAttribute('aria-label', 'Đánh dấu video');
    b.__baoItem = el;
    b.addEventListener('click', function (e) {
      e.preventDefault();
      e.stopPropagation();
      toggleInfo(itemInfo(el));
    }, true);

    // Đặt ở cuối hàng thông tin (bên phải tiêu đề); nếu không tìm thấy thì đặt góc dưới phải của video
    var row = el.querySelector('.details');
    if (row && row.querySelector('a[href*="/watch?v="]')) {
      row.appendChild(b);
    } else {
      b.className += ' bao-bm-abs';
      el.appendChild(b);
    }
    paintButton(b);
  }

  function scanItems() {
    var els = document.querySelectorAll(ITEM_SEL);
    for (var i = 0; i < els.length; i++) addButton(els[i]);
    refreshBookmarks();
  }
  setInterval(scanItems, 1000);

  /* Dự phòng: nút hành động còn sót trong video, hoặc nút "Lưu" gốc ở trang xem video */
  function isSaveLabel(b) {
    var s = ((b.getAttribute('aria-label') || '') + ' ' + (b.getAttribute('title') || '')).toLowerCase().trim();
    if (/^(lưu|save|xem sau|watch later)/.test(s)) return true;
    var h = (b.outerHTML || '').slice(0, 600).toLowerCase();
    return /bookmark|watch[-_ ]?later|playlist[-_ ]?add/.test(h);
  }

  function saveBtnFrom(node) {
    var b = node && node.closest ? node.closest(ACTION_SEL) : null;
    if (!b || !isActionEl(b)) return null;
    if (b.closest(ITEM_SEL)) return b;
    return isSaveLabel(b) ? b : null;
  }

  function infoForButton(b) {
    var item = b.closest(ITEM_SEL);
    var info = item && itemInfo(item);
    if (info) return info;
    if (/^\/watch/.test(location.pathname)) {
      var m = meta();
      var id = videoId();
      if (id) return { id: id, title: m.title, channel: m.artist };
    }
    return null;
  }

  window.addEventListener('click', function (e) {
    var b = saveBtnFrom(e.target);
    if (!b) return;
    var info = infoForButton(b);
    if (!info) return; // không phải nút lưu video: để YouTube xử lý
    e.preventDefault();
    e.stopImmediatePropagation();
    toggleInfo(info);
  }, true);

  // Một số trang xử lý chạm ở touchend/pointerup: chặn luôn để YouTube không mở hộp thoại đăng nhập
  ['pointerdown', 'pointerup', 'touchstart', 'touchend', 'mousedown', 'mouseup'].forEach(function (ev) {
    window.addEventListener(ev, function (e) {
      var b = saveBtnFrom(e.target);
      if (b && infoForButton(b)) e.stopImmediatePropagation();
    }, true);
  });

  /* Tự đóng hộp thoại đòi đăng nhập / mở app YouTube */
  function dismissSignIn() {
    var cands = document.querySelectorAll('button, a, [role="button"]');
    for (var i = 0; i < cands.length; i++) {
      var t = (cands[i].textContent || '').trim();
      if (t !== 'Hủy' && t !== 'Huỷ' && t !== 'Cancel' && t !== 'Không, cảm ơn') continue;
      var p = cands[i];
      for (var k = 0; k < 6 && p; k++) {
        p = p.parentElement;
        if (p && p.textContent && p.textContent.length < 500 && /đăng nhập|sign in/i.test(p.textContent)) {
          try { cands[i].click(); } catch (e) {}
          break;
        }
      }
    }
  }
  setInterval(dismissSignIn, 400);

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
