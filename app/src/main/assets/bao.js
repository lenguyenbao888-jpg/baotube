/*
 * BiEmTube – script chạy trong trang m.youtube.com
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

  // Khung quảng cáo thật của YouTube (nhãn ad-showing một mình có thể còn sót lại sau khi quảng cáo hết)
  /* Chế độ "tải sẵn": trang ẩn chuẩn bị bài kế tiếp cho phần nối bài. Im lặng cho tới khi được gọi __baoFadeIn. */
  var PRE = /[?&]bao_pre=1/.test(location.search);
  if (PRE) {
    var _origPlay = HTMLMediaElement.prototype.play;
    HTMLMediaElement.prototype.play = function () {
      try { if (PRE) { this.volume = 0; this.muted = true; } } catch (e) {}
      return _origPlay.apply(this, arguments);
    };
  }
  var AD_UI = '.ytp-ad-player-overlay, .ytp-ad-player-overlay-layout, .ytp-ad-simple-ad-badge, .ytp-ad-text, ' +
    '.ytp-ad-preview-container, .ytp-ad-skip-button-container, .ytp-ad-badge-container, .ad-interrupting';
  var MAX_AD_SEC = 120; // video dài hơn mức này là bài hát, không bao giờ tua

  function adTick() {
    var v = mainVideo();
    if (!v) return;
    var player = document.querySelector('#movie_player, .html5-video-player');
    var adShowing = !!(player && player.classList.contains('ad-showing')) ||
      !!document.querySelector('.ad-showing');
    var dur = v.duration;
    var isAd = cfg.blockAds && adShowing && !!document.querySelector(AD_UI) &&
      (!isFinite(dur) || dur <= MAX_AD_SEC);

    if (isAd) {
      try {
        if (!v.__baoAd) { v.__baoAd = true; v.__baoMuted = v.muted; }
        v.muted = true;
        v.playbackRate = 16;
        // Chỉ tua một lần cho mỗi video quảng cáo
        var key = (v.currentSrc || '') + '|' + dur;
        if (isFinite(dur) && dur > 0 && v.__baoSeekKey !== key) { v.__baoSeekKey = key; v.currentTime = dur; }
        var btns = document.querySelectorAll(SKIP_SELECTORS);
        for (var i = 0; i < btns.length; i++) { try { btns[i].click(); } catch (e) {} }
        if (v.paused && !v.ended) { var p = v.play(); if (p && p.catch) p.catch(function () {}); }
      } catch (e) {}
    } else if (v.__baoAd) {
      v.__baoAd = false;
      // Hết quảng cáo: luôn bật tiếng lại (không khôi phục trạng thái "tắt tiếng" đã lưu, vì có thể là do chính quảng cáo)
      try { v.muted = false; v.playbackRate = 1; } catch (e) {}
    } else if (!adShowing && !PRE && v.muted && /^\/watch/.test(location.pathname)) {
      // Trình duyệt di động của YouTube không có nút tắt tiếng: nếu video bài hát đang bị tắt tiếng thì bật lại
      try {
        var mpl = document.getElementById('movie_player');
        if (mpl && mpl.unMute) mpl.unMute();
        v.muted = false;
        if (v.volume === 0) v.volume = 1;
      } catch (e) {}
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
  // Video chính của trình phát (không lấy nhầm video xem trước nằm trong danh sách)
  function mainVideo() {
    var inPlayer = document.querySelector('#movie_player video, .html5-video-player video');
    if (inPlayer) return inPlayer;
    var all = document.getElementsByTagName('video'), best = null, area = -1;
    for (var i = 0; i < all.length; i++) {
      var r = all[i].getBoundingClientRect(), a = r.width * r.height;
      if (a > area) { area = a; best = all[i]; }
    }
    return best;
  }
  // Phát bằng lệnh của chính trình phát YouTube (giống bấm nút Phát), chắc hơn gọi video.play() trực tiếp
  function ytPlay() {
    var mp = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    try { if (mp && typeof mp.playVideo === 'function') { mp.playVideo(); return true; } } catch (e) {}
    return false;
  }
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
    var v = mainVideo();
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
  var ITEM_SEL = '[data-bao-bm]';
  var ACTION_SEL = 'button, [role="button"], yt-icon-button, c3-material-button, button-view-model, ytm-menu, ' +
    'ytm-menu-renderer, .media-item-menu, .icon-button';
  var BM_FILLED = 'M17,3H7c-1.1,0 -1.99,0.9 -1.99,2L5,21l7,-3 7,3V5c0,-1.1 -0.9,-2 -2,-2z';
  var BM_OUTLINE = 'M17,3L7,3c-1.1,0 -1.99,0.9 -1.99,2L5,21l7,-3 7,3L19,5c0,-1.1 -0.9,-2 -2,-2z' +
    'M17,18l-5,-2.18L7,18L7,5h10v13z';
  var WATCH_A = 'a[href*="/watch?v="]';

  var SVGNS = 'http://www.w3.org/2000/svg';
  function svgIcon(d, size, color) {
    var s = document.createElementNS(SVGNS, 'svg');
    s.setAttribute('viewBox', '0 0 24 24');
    s.setAttribute('width', String(size));
    s.setAttribute('height', String(size));
    var p = document.createElementNS(SVGNS, 'path');
    p.setAttribute('fill', color);
    p.setAttribute('d', d);
    s.appendChild(p);
    return s;
  }
  function bmSvg(on) {
    return svgIcon(on ? BM_FILLED : BM_OUTLINE, 24, on ? '#12B35A' : 'currentColor');
  }
  function brandText(el) {
    el.textContent = '';
    var w = document.createElement('span');
    w.style.cssText = 'color:#fff;white-space:nowrap;display:inline';
    w.appendChild(document.createTextNode('BiEm'));
    var t = document.createElement('b');
    t.style.cssText = 'color:#12B35A;font-weight:700';
    t.textContent = 'Tube';
    w.appendChild(t);
    el.appendChild(w);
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

  function vidOf(a) {
    var m = /[?&]v=([\w-]{6,})/.exec(a.getAttribute('href') || '');
    return m ? m[1] : null;
  }

  function txt(el) { return ((el && el.textContent) || '').replace(/\s+/g, ' ').trim(); }

  function itemInfo(el) {
    var a = el.querySelector(WATCH_A);
    if (!a) return null;
    var id = vidOf(a);
    if (!id) return null;
    var t = el.querySelector('.media-item-headline, .compact-media-item-headline, h3, [role="heading"], ' +
      '[class*="headline"], [class*="title"]');
    var c = el.querySelector('.YtmBadgeAndBylineRendererItemByline, .media-item-byline, ' +
      '.compact-media-item-byline, ytm-badge-and-byline-renderer, [class*="byline"], [class*="channel"]');
    // Tiêu đề: bỏ qua các ô chỉ có thời lượng (ví dụ "40:26") hoặc chữ ngắn
    function okTitle(s) { s = (s || '').replace(/\s+/g, ' ').trim(); return s.length > 4 && !/^[\d:.\s]+$/.test(s) && !/^(đang phát|now playing|trực tiếp|live|mới)$/i.test(s) ? s : ''; }
    var title = okTitle(txt(t));
    if (!title) {
      var cands = el.querySelectorAll('.media-item-headline, .compact-media-item-headline, h3, h4, [role="heading"], [class*="headline"], [class*="title"], a[aria-label], a[title], img[alt]');
      for (var ci = 0; ci < cands.length && !title; ci++) {
        var cn = cands[ci];
        title = okTitle(txt(cn)) || okTitle(cn.getAttribute('aria-label')) || okTitle(cn.getAttribute('title')) || okTitle(cn.getAttribute('alt'));
      }
    }
    if (!title) title = okTitle(a.getAttribute('aria-label')) || okTitle(txt(a));
    return { id: id, title: title, channel: txt(c) };
  }

  function paintButton(b) {
    var info = b.__baoItem && itemInfo(b.__baoItem);
    var on = !!(info && saved[info.id]);
    if (b.__baoOn === on) return;
    b.__baoOn = on;
    b.textContent = '';
    b.appendChild(bmSvg(on));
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

  /* Nút hành động gốc của YouTube (⋮ / Lưu) đòi đăng nhập: ẩn đi, thay bằng nút của BiEmTube */
  function isActionEl(n) {
    if (n.classList.contains('bao-bm') || n.closest('.bao-bm')) return false;
    if (n.closest('a[href]')) return false;                       // nằm trong link thumbnail/tiêu đề
    if (n.querySelector('a[href], h3, .bao-bm, img, video')) return false; // vỏ bọc, không phải nút
    return true;
  }

  // Các nút hành động ngoài cùng (không nằm trong nút khác) của một video
  function actionsOf(el) {
    var c = el.querySelectorAll(ACTION_SEL), out = [];
    for (var i = 0; i < c.length; i++) {
      if (!isActionEl(c[i])) continue;
      var up = c[i].parentElement && c[i].parentElement.closest(ACTION_SEL);
      if (up && el.contains(up) && isActionEl(up)) continue;
      out.push(c[i]);
    }
    return out;
  }

  var MENU_LBL = /menu|thao tác|tùy chọn|more actions|khác|action/i;
  function hideNatives(el) {
    var a = actionsOf(el);
    for (var i = 0; i < a.length; i++) a[i].setAttribute('data-bao-hide', '1');
    // Nút ⋮ còn sót (không khớp danh sách chuẩn): nút nhỏ, không chữ, nằm sát mép phải dòng, nhãn kiểu "menu / thao tác"
    try {
      var vw = window.innerWidth || 360, c = el.querySelectorAll('button, [role="button"], [aria-label]');
      for (var j = 0; j < c.length; j++) {
        var n = c[j];
        if (n.hasAttribute('data-bao-hide') || !isActionEl(n)) continue;
        var lb = (n.getAttribute('aria-label') || '') + ' ' + (n.getAttribute('title') || '');
        if (!MENU_LBL.test(lb)) continue;
        var r = n.getBoundingClientRect();
        if (r.width > 0 && r.width <= 64 && r.height <= 64 && r.right > vw * 0.75) { n.setAttribute('data-bao-hide', '1'); a.push(n); }
      }
    } catch (e) {}
    return a;
  }

  var STOP_UP = /^(ytm-(rich-grid|item-section|section-list|browse|watch|single-column|app|page|shelf)|body|html)/i;

  // Từ link video, đi lên tìm khối "video" lớn nhất mà chỉ chứa đúng 1 video
  function findItem(a) {
    var id = vidOf(a), best = null, p = a.parentElement;
    for (var k = 0; k < 8 && p; k++, p = p.parentElement) {
      if (STOP_UP.test(p.tagName)) break;
      if (p.querySelector('video, h1')) break;
      var links = p.querySelectorAll(WATCH_A), other = false;
      for (var i = 0; i < links.length; i++) { if (vidOf(links[i]) !== id) { other = true; break; } }
      if (other) break;
      best = p;
    }
    return best;
  }

  function addButton(item) {
    if (!itemInfo(item)) return;
    var natives = hideNatives(item);
    if (item.getAttribute('data-bao-bm')) return;
    // Chỉ thêm nút khi có chỗ của nút ⋮ gốc (bên phải tiêu đề). Không có thì thôi, tránh chồng lên nút khác.
    var menu = natives.length ? natives[natives.length - 1] : null;
    var inQueue = false, bottomPos = false;
    if (!menu || !menu.parentNode) {
      // Dòng trong bảng danh sách phát (link có list= và index=) không có nút ⋮: gắn nút lưu ở mép phải dòng
      inQueue = /^\/watch/.test(location.pathname) && !!item.querySelector('a[href*="list="][href*="index="]');
      if (!inQueue) {
        // Dòng không có ⋮ gốc (hoặc đã bị ẩn trước đó): vẫn gắn nút lưu ở mép phải nếu dòng đủ lớn (không phải khối trình phát)
        var ir = item.getBoundingClientRect();
        if (!(ir.height >= 50 && ir.height <= 260 && ir.width > (window.innerWidth || 360) * 0.6)) return;
        inQueue = true; bottomPos = true;
      }
    }
    item.setAttribute('data-bao-bm', '1');

    var b = document.createElement('button');
    b.className = 'bao-bm';
    b.type = 'button';
    b.setAttribute('aria-label', 'Đánh dấu video');
    b.__baoItem = item;
    b.addEventListener('click', function (e) {
      e.preventDefault();
      e.stopPropagation();
      toggleInfo(itemInfo(item));
    }, true);
    if (inQueue) {
      b.classList.add('bao-bm-abs');
      if (bottomPos) b.classList.add('bao-bm-bot');
      try {
        if (window.getComputedStyle(item).position === 'static') item.style.position = 'relative';
        item.style.paddingRight = '40px';
      } catch (e) {}
      item.appendChild(b);
    } else {
      menu.parentNode.insertBefore(b, menu);
    }
    var rr = b.getBoundingClientRect();
    if (/^\/watch/.test(location.pathname) && rr.top < 90 && rr.bottom > 0 && (window.scrollY || 0) < 30) {
      // nút nằm ở vùng trình phát / thanh trên: không dùng
      if (b.parentNode) b.parentNode.removeChild(b);
      item.setAttribute('data-bao-nobm', '1');
      item.removeAttribute('data-bao-bm');
      return;
    }
    paintButton(b);
  }

  function scanItems() {
    var as = document.querySelectorAll(WATCH_A);
    for (var i = 0; i < as.length; i++) {
      var a = as[i];
      if (a.closest('.bao-bm') || a.closest('[data-bao-nobm]')) continue;
      var item = a.closest('[data-bao-bm]');
      if (item) { hideNatives(item); continue; }
      item = findItem(a);
      if (item) addButton(item);
    }
    hideSaveMenuItems();
    hidePanelMenu();
    hideShareCourse();
    refreshBookmarks();
  }
  setInterval(scanItems, 800);

  // Đầu bảng danh sách phát (có "2 / 31", nút ✕ và nút ⋮): ẩn nút ⋮ nằm dưới hàng ✕, vì nó chỉ mở menu "Chia sẻ khóa học"
  function hidePanelMenu() {
    if (!/^\/watch/.test(location.pathname) || !document.body) return;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null), n, ctr = null;
    while ((n = w.nextNode())) {
      if (n.nodeValue.length < 14 && /^\s*\d+\s*\/\s*\d+\s*$/.test(n.nodeValue)) { ctr = n.parentElement; break; }
    }
    if (!ctr) return;
    var cr = ctr.getBoundingClientRect(), vw = window.innerWidth || 360;
    var hdr = ctr;
    for (var k = 0; k < 6 && hdr.parentElement; k++) {
      var up = hdr.parentElement, links = up.querySelectorAll(WATCH_A), ids = {}, cnt = 0;
      for (var i = 0; i < links.length; i++) { var id = vidOf(links[i]); if (id && !ids[id]) { ids[id] = 1; cnt++; } }
      if (cnt > 1 || up.querySelector('video')) break;
      hdr = up;
    }
    var c = hdr.querySelectorAll(ACTION_SEL);
    for (var j = 0; j < c.length; j++) {
      if (c[j].hasAttribute('data-bao-hide') || c[j].closest('.bao-bm')) continue;
      var r = c[j].getBoundingClientRect();
      if (r.width > 0 && r.top > cr.bottom + 6 && r.left > vw * 0.6) c[j].setAttribute('data-bao-hide', '1');
    }
  }

  // Bảng chọn "Chia sẻ khóa học" (tính năng khóa học của YouTube): ẩn cả bảng và lớp mờ phía sau
  function hideShareCourse() {
    if (!document.body) return;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null), n, hit = null;
    while ((n = w.nextNode())) {
      if (n.nodeValue.length < 40 && /^\s*(Chia sẻ (khoá|khóa) học|Share course)\s*$/i.test(n.nodeValue)) { hit = n.parentElement; break; }
    }
    if (!hit) return;
    var box = null, p = hit;
    for (var k = 0; k < 14 && p && p !== document.body && p !== document.documentElement; k++, p = p.parentElement) {
      if (window.getComputedStyle(p).position === 'fixed' || /BOTTOM-SHEET|DIALOG|POPUP/.test(p.tagName)) box = p;
    }
    if (!box) box = hit.closest('button, [role="button"], [role="menuitem"], a, li') || hit;
    box.setAttribute('data-bao-hide', '1');
  }

  /* Menu ⋮ mở ra các mục "Lưu vào danh sách…": ẩn đi vì chúng đòi đăng nhập */
  var SAVE_TXT = /^(lưu|save)\b/i;
  var SAVE_TARGET = /(danh sách|playlist|xem sau|watch later|thư viện|library)/i;
  function saveMenuItemOf(node) {
    var n = node;
    for (var k = 0; n && k < 6; k++, n = n.parentElement) {
      var t = txt(n);
      if (t.length > 80) return null;
      if (SAVE_TXT.test(t) && SAVE_TARGET.test(t)) return n;
    }
    return null;
  }
  function hideSaveMenuItems() {
    var c = document.querySelectorAll('ytm-menu-service-item-renderer, ytm-menu-item, yt-list-item-view-model, ' +
      '[role="menuitem"], ytm-bottom-sheet-renderer a, ytm-bottom-sheet-renderer button, ' +
      'ytm-menu-popup-renderer a, ytm-menu-popup-renderer button');
    for (var i = 0; i < c.length; i++) {
      if (c[i].hasAttribute('data-bao-hide')) continue;
      var t = txt(c[i]);
      if (t.length < 80 && SAVE_TXT.test(t) && SAVE_TARGET.test(t)) c[i].setAttribute('data-bao-hide', '1');
    }
  }

  /* Dự phòng: nút hành động còn sót trong video, hoặc nút "Lưu" gốc ở trang xem video */
  function isSaveLabel(b) {
    var s = ((b.getAttribute('aria-label') || '') + ' ' + (b.getAttribute('title') || '')).toLowerCase().trim();
    if (/^(lưu|save|xem sau|watch later)/.test(s)) return true;
    var t = txt(b).toLowerCase();
    if (t === 'lưu' || t === 'save') return true;
    var h = (b.outerHTML || '').slice(0, 600).toLowerCase();
    return /bookmark|watch[-_ ]?later|playlist[-_ ]?add/.test(h);
  }

  function saveBtnFrom(node) {
    var b = node && node.closest ? node.closest(ACTION_SEL) : null;
    if (!b || !isActionEl(b)) return null;
    if (b.closest(ITEM_SEL)) return b;
    return isSaveLabel(b) ? b : null;
  }

  function watchInfo() {
    if (!/^\/watch/.test(location.pathname)) return null;
    var m = meta(), id = videoId();
    return id ? { id: id, title: m.title, channel: m.artist } : null;
  }

  function infoForButton(b) {
    var item = b.closest(ITEM_SEL);
    var info = item && itemInfo(item);
    return info || watchInfo();
  }

  // Nhớ video vừa chạm gần nhất (để biết mục "Lưu" trong menu thuộc video nào)
  var lastInfo = null;
  function remember(e) {
    var it = e.target && e.target.closest ? e.target.closest(ITEM_SEL) : null;
    if (it) lastInfo = itemInfo(it);
  }

  window.addEventListener('click', function (e) {
    var mi = saveMenuItemOf(e.target);
    if (mi) {
      var inf = lastInfo || watchInfo();
      e.preventDefault();
      e.stopImmediatePropagation();
      toggleInfo(inf);
      return;
    }
    var b = saveBtnFrom(e.target);
    if (!b) return;
    var info = infoForButton(b);
    if (!info) return; // không phải nút lưu video: để YouTube xử lý
    e.preventDefault();
    e.stopImmediatePropagation();
    toggleInfo(info);
  }, true);

  ['pointerdown', 'pointerup', 'touchstart', 'touchend', 'mousedown', 'mouseup'].forEach(function (ev) {
    window.addEventListener(ev, function (e) {
      if (ev === 'pointerdown' || ev === 'touchstart') remember(e);
      if (saveMenuItemOf(e.target)) { e.stopImmediatePropagation(); return; }
      var b = saveBtnFrom(e.target);
      if (b && infoForButton(b)) e.stopImmediatePropagation();
    }, true);
  });

  /* Tự đóng hộp thoại đòi đăng nhập / mở app YouTube (bấm "Hủy") */
  function dismissSignIn() {
    if (!document.body) return;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null), n, hits = [];
    while ((n = w.nextNode())) {
      var v = n.nodeValue;
      if (v.length < 12 && /^\s*(Hủy|Huỷ|Cancel|Không, cảm ơn)\s*$/.test(v)) hits.push(n.parentElement);
    }
    for (var i = 0; i < hits.length; i++) {
      var p = hits[i];
      for (var k = 0; k < 8 && p; k++) {
        p = p.parentElement;
        var t = p && p.textContent;
        if (t && t.length < 600 && /đăng nhập|sign in/i.test(t)) {
          var btn = hits[i].closest('button, [role="button"], a, ytm-button-renderer, yt-button-shape') || hits[i];
          try { btn.click(); } catch (e) {}
          break;
        }
      }
    }
  }
  /* Khung quảng cáo "Trải nghiệm trọn vẹn nhất / dùng ứng dụng YouTube" (hay hiện khi mới cài): tự đóng */
  var PROMO_RE = /Trải nghiệm trọn vẹn nhất|best experience|full experience/i;
  var PROMO_NO = /^\s*(Để sau|Không|Không, cảm ơn|Không phải bây giờ|Bỏ qua|Đóng|Hủy|Huỷ|Not now|No thanks|Skip|Close|Dismiss|Cancel)\s*$/i;
  function dismissAppPromo() {
    if (!document.body) return;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null), n, hit = null;
    while ((n = w.nextNode())) {
      var v = n.nodeValue;
      if (v.length < 80 && PROMO_RE.test(v) && n.parentElement && !n.parentElement.closest('#bao-brand, #bao-hero, #bao-sbar')) { hit = n.parentElement; break; }
    }
    if (!hit) return;
    // Tìm khung ngoài cùng đang phủ cố định trên màn hình (cửa sổ + lớp mờ phía sau)
    var box = null, p = hit;
    for (var k = 0; k < 14 && p && p !== document.body && p !== document.documentElement; k++, p = p.parentElement) {
      var pos = window.getComputedStyle(p).position;
      if (pos === 'fixed' || p.getAttribute('role') === 'dialog' || /DIALOG|MODAL/.test(p.tagName)) box = p;
    }
    if (!box || box.hasAttribute('data-bao-hide')) return;
    // Chỉ bấm nút "để sau / không / đóng", tuyệt đối không bấm "Tiếp tục trong ứng dụng"
    var btns = box.querySelectorAll('button, [role="button"], a, yt-button-shape, ytm-button-renderer');
    for (var i = 0; i < btns.length; i++) {
      if (PROMO_NO.test(btns[i].textContent || '')) { try { btns[i].click(); } catch (e) {} break; }
    }
    box.setAttribute('data-bao-hide', '1');
    try { document.body.style.overflow = ''; document.documentElement.style.overflow = ''; } catch (e) {}
  }
  /* Hộp thoại "Bạn muốn lưu video này? … Mở ứng dụng YouTube / Đăng nhập": ẩn hẳn, không bấm vào nút nào của nó */
  var SAVEPROMPT_RE = /Bạn muốn lưu video này|Want to save this video|Đăng nhập để (lưu|thích|đăng ký)|Sign in to (save|like|subscribe)/i;
  function dismissSavePrompt() {
    if (!document.body) return;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null), n, hit = null;
    while ((n = w.nextNode())) {
      var v = n.nodeValue;
      if (v.length < 90 && SAVEPROMPT_RE.test(v) && n.parentElement && !n.parentElement.closest('#bao-brand, #bao-hero, #bao-sbar')) { hit = n.parentElement; break; }
    }
    if (!hit) return;
    var box = null, p = hit;
    for (var k = 0; k < 14 && p && p !== document.body && p !== document.documentElement; k++, p = p.parentElement) {
      var pos = window.getComputedStyle(p).position;
      if (pos === 'fixed' || p.getAttribute('role') === 'dialog' || /DIALOG|MODAL|POPUP/.test(p.tagName)) box = p;
    }
    if (!box) {
      // không thấy khung cố định: ẩn khối chứa nút "Đăng nhập" gần nhất
      p = hit;
      for (var m = 0; m < 6 && p.parentElement && p.parentElement !== document.body; m++) {
        p = p.parentElement;
        if (/Mở ứng dụng|Open app|Đăng nhập|Sign in/i.test(p.textContent || '') && (p.textContent || '').length < 400) box = p;
      }
    }
    if (!box || box.hasAttribute('data-bao-hide')) return;
    box.setAttribute('data-bao-hide', '1');
    var bk = document.querySelectorAll('tp-yt-iron-overlay-backdrop, .iron-overlay-backdrop, ytm-scrim, .scrim, [class*="backdrop"]');
    for (var i = 0; i < bk.length; i++) bk[i].setAttribute('data-bao-hide', '1');
    try { document.body.style.overflow = ''; document.documentElement.style.overflow = ''; } catch (e) {}
  }
  setInterval(dismissSavePrompt, 400);
  setInterval(dismissAppPromo, 700);
  setInterval(dismissSignIn, 700);
  ['pointerup', 'touchend', 'click'].forEach(function (ev) {
    window.addEventListener(ev, function () {
      setTimeout(dismissSignIn, 120);
      setTimeout(dismissSignIn, 450);
      setTimeout(dismissSavePrompt, 60);
      setTimeout(dismissSavePrompt, 250);
    }, true);
  });

  /* Ẩn phần bình luận dưới tiêu đề clip (trang xem video) */
  function markComments() {
    if (!/^\/watch/.test(location.pathname) || !document.body) return;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null), n, hits = [];
    while ((n = w.nextNode())) {
      var v = n.nodeValue;
      if (v.length < 40 && /^\s*(Bình luận|Comments)\b/i.test(v)) hits.push(n.parentElement);
    }
    for (var i = 0; i < hits.length; i++) {
      var el = hits[i];
      if (!el || el.closest('[data-bao-nocm]')) continue;
      var p = el, best = null;
      for (var k = 0; k < 8 && p && p !== document.body; k++, p = p.parentElement) {
        if (p.querySelector('video, h1, ' + WATCH_A + ', [data-bao-bm]')) break;
        var t = p.textContent || '';
        if (t.length > 600) break;
        if (/chia sẻ|share|tải xuống|download|đăng ký|subscribe/i.test(t)) break;
        best = p;
      }
      if (best) best.setAttribute('data-bao-nocm', '1');
    }
  }
  setInterval(markComments, 1200);


  /* Thay logo YouTube ở thanh trên cùng bằng logo BiEmTube.
     Trang chủ: chỉ biểu tượng ở giữa. Trang trong: biểu tượng + chữ BiEm(Tube xanh). */
  var emptyHome = false;

  function findEmptyText() {
    if (!document.body) return false;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null), n;
    while ((n = w.nextNode())) {
      var v = n.nodeValue;
      if (v.length < 60 && /(Thử tìm kiếm để bắt đầu|Try searching to get started)/i.test(v)) return true;
    }
    return false;
  }

  function logoOk(el, r) {
    if (!r.width || !r.height || r.top > 120 || r.top < -5 || r.height > 90 || r.width > 220) return false;
    return true;
  }

  /* Lớp phủ của BiEmTube: logo góc trên trái (trang trong) và nút tìm kiếm khi trang không có sẵn */
  // Phụ đề: luôn ẩn (không còn nút bật/tắt)
  function applyCC() {
    document.documentElement.classList.add('bao-nocc');
    var old = document.getElementById('bao-cc');
    if (old) old.remove();
  }
  // Vùng nội dung (danh sách bài, nút lưu…): không phải nút của thanh trên cùng
  var LIST_AREA = '.bao-bm, ytm-browse, ytm-search, ytm-watch, ytm-item-section-renderer, ytm-rich-grid-renderer, ytm-rich-item-renderer, ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-single-column-watch-next-results-renderer';
  var wantRight = -1, wantSame = 0;
  function ensureOverlay() {
    var root = document.body;
    if (!root) return;
    if (!document.getElementById('bao-brand')) {
      var br = document.createElement('div');
      br.id = 'bao-brand';
      brandText(br);
      br.addEventListener('click', function () { location.href = '/'; });
      root.appendChild(br);
    }
    applyCC();
    if (!document.getElementById('bao-search')) {
      var sb = document.createElement('button');
      sb.id = 'bao-search';
      sb.type = 'button';
      sb.setAttribute('aria-label', 'Tìm kiếm');
      sb.appendChild(svgIcon('M15.5 14h-.79l-.28-.27A6.47 6.47 0 0016 9.5 6.5 6.5 0 109.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z', 22, 'currentColor'));
      sb.addEventListener('click', function () {
        try {
          if (window.BaoBridge && window.BaoBridge.openSearch) { window.BaoBridge.openSearch(); return; }
        } catch (e) {}
        var bar = document.getElementById('bao-sbar');
        bar.classList.add('on');
        bar.querySelector('input').focus();
      });
      root.appendChild(sb);
      var bar = document.createElement('form');
      bar.id = 'bao-sbar';
      var inp = document.createElement('input');
      inp.type = 'text';
      inp.setAttribute('placeholder', 'Tìm trên BiEmTube');
      inp.setAttribute('enterkeyhint', 'search');
      var go = document.createElement('button');
      go.type = 'submit';
      go.textContent = 'Tìm';
      var x = document.createElement('button');
      x.type = 'button';
      x.className = 'x';
      x.textContent = '✕';
      bar.appendChild(inp);
      bar.appendChild(go);
      bar.appendChild(x);
      bar.addEventListener('submit', function (e) {
        e.preventDefault();
        var q = bar.querySelector('input').value.trim();
        if (q) location.href = '/results?search_query=' + encodeURIComponent(q) + '&hl=vi';
      });
      bar.querySelector('.x').addEventListener('click', function () { bar.classList.remove('on'); });
      root.appendChild(bar);
    }
    // Chỉ hiện nút của BiEmTube khi trang không có sẵn nút tìm kiếm ở góc trên bên phải
    var vw = window.innerWidth || 360;
    var has = false, leftMost = vw;
    var ctrl = document.querySelectorAll('button, a, [role="button"], yt-icon-button, c3-material-button, ytm-search-box, input');
    for (var i = 0; i < ctrl.length; i++) {
      var cn = ctrl[i];
      if (cn.id === 'bao-search' || cn.id === 'bao-mic' || cn.closest('[data-bao-logo], [data-bao-hide], #bao-sbar, #bao-brand, #bao-hero, #bao-search')) continue;
      var r = cn.getBoundingClientRect();
      if (r.width < 16 || r.height < 16) continue;
      if (!(r.top > -5 && r.top < 70 && r.right > vw * 0.55)) continue;
      var lbl = ((cn.getAttribute('aria-label') || '') + ' ' + (cn.getAttribute('title') || '') + ' ' +
        (cn.getAttribute('placeholder') || '')).toLowerCase();
      // Trang kết quả: ẩn nút bộ lọc cho đỡ chật (kiểm tra trước, vì tên nút có thể chứa chữ "tìm kiếm")
      if (/^\/(results|search)/.test(location.pathname) && /lọc|filter/.test(lbl) && !cn.closest(LIST_AREA)) {
        cn.setAttribute('data-bao-hide', '1');
        continue;
      }
      if (/tìm|search/.test(lbl) || cn.tagName === 'YTM-SEARCH-BOX' || cn.tagName === 'INPUT') {
        // Trang xem video: dùng kính lúp của BiEmTube để kết quả mở ở lớp riêng, bài đang nghe không bị ngắt
        if (/^\/watch/.test(location.pathname) && cn.tagName !== 'INPUT' && cn.tagName !== 'YTM-SEARCH-BOX') cn.setAttribute('data-bao-hide', '1');
        else has = true;
      }
      else if (/^\/watch/.test(location.pathname) && r.right > vw * 0.8 && r.width <= 64) cn.setAttribute('data-bao-hide', '1');
      // Trang kết quả tìm kiếm: ẩn các nút còn lại bên phải (⋮, bộ lọc không có nhãn); mic và ô tìm kiếm có nhãn nên được giữ
      else if (location.pathname !== '/' && !/^\/watch/.test(location.pathname) &&
               r.right > vw * (/^\/(results|search)/.test(location.pathname) ? 0.7 : 0.9) &&
               r.width <= 64 && !cn.closest(LIST_AREA)) cn.setAttribute('data-bao-hide', '1');
      else if (r.right > vw * 0.7 && r.width <= 64 && !cn.closest(LIST_AREA)) leftMost = Math.min(leftMost, r.left); // chỉ tính nút biểu tượng nhỏ, không tính thanh/tiêu đề rộng
    }
    var sbtn = document.getElementById('bao-search');
    if (sbtn) {
      // Chỉ đổi vị trí khi kết quả giống nhau 2 lần liên tiếp, tránh nút nhảy qua lại khi lướt danh sách
      var want = leftMost < vw ? Math.round(vw - leftMost + 6) : 8;
      if (/^\/watch/.test(location.pathname)) want = 8;          // trang xem: các nút gốc đã ẩn, luôn sát lề phải
      want = Math.min(want, Math.round(vw * 0.3));                 // không bao giờ lệch quá xa sang trái
      if (want === wantRight) { if (++wantSame >= 2) sbtn.style.right = want + 'px'; }
      else { wantRight = want; wantSame = 1; }
    }
    document.documentElement.classList.toggle('bao-needsearch', !has || /^\/watch/.test(location.pathname));
    centerOverlays();
    shortenSearchBox();
    clearUnderBrand();
  }

  // Trang kết quả: thanh tìm kiếm của YouTube bắt đầu sau chữ BiEmTube, không nằm đè lên nhau
  /* Thanh tìm kiếm nằm dưới chữ BiEmTube: chỉ CẮT PHẦN HIỂN THỊ bên trái (clip-path), không đổi bố cục
     nên các thao tác chạm/gõ của thanh vẫn hoạt động như bình thường. */
  var clippedBar = null;
  function unclipBar() {
    if (clippedBar) { try { clippedBar.style.removeProperty('clip-path'); } catch (e) {} clippedBar = null; }
  }
  // Tấm che đen nằm dưới chữ BiEmTube: phần đầu thanh tìm kiếm của YouTube không còn lòi ra dưới logo
  var BAR_H = 46; // chiều cao dải đen trên cùng
  // Thanh trên cùng của BiEmTube: một dải đen phủ kín thanh gốc của YouTube; logo, micro, kính lúp nằm trên dải này
  function updateMask() {
    var root = document.documentElement, m = document.getElementById('bao-mask');
    var on = !root.classList.contains('bao-typing') && !root.classList.contains('bao-empty') && !!document.body;
    if (on && /^\/watch/.test(location.pathname)) {
      // Trang xem video: chỉ che khi thanh gốc đang nằm ở trên cùng (không che lên phần video)
      var tbw = document.querySelector('ytm-mobile-topbar-renderer, header.mobile-topbar-header, header');
      var rw = tbw ? tbw.getBoundingClientRect() : null;
      if (!rw || rw.bottom < 40 || rw.top > 4) on = false;
    }
    if (!on) { if (m) m.style.display = 'none'; return; }
    if (!m) {
      m = document.createElement('div');
      m.id = 'bao-mask';
      m.style.cssText = 'position:fixed;top:0;left:0;right:0;background:#000;z-index:2147482990';
      document.body.appendChild(m);
    }
    m.style.height = BAR_H + 'px';
    m.style.display = 'block';
  }

  // Nút micro riêng nằm cạnh kính lúp (khi trang không có sẵn thanh tìm kiếm)
  var MIC_PATH = 'M12 14c1.66 0 3-1.34 3-3V5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.3-3c0 3-2.54 5.1-5.3 5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-.48 6-3.3 6-6.72h-1.7z';
  function updateMic() {
    var s = document.getElementById('bao-search'), m = document.getElementById('bao-mic');
    var on = s && window.getComputedStyle(s).display !== 'none';
    if (!on) { if (m) m.style.display = 'none'; return; }
    if (!m) {
      m = document.createElement('button');
      m.id = 'bao-mic'; m.type = 'button';
      m.setAttribute('aria-label', 'Micro BiEmTube');
      m.style.cssText = 'position:fixed;width:38px;height:38px;padding:0;border:0;background:transparent;color:#fff;z-index:2147483000;align-items:center;justify-content:center';
      m.appendChild(svgIcon(MIC_PATH, 22, 'currentColor'));
      m.firstChild.style.filter = 'drop-shadow(0 1px 2px rgba(0,0,0,.9))';
      m.addEventListener('click', function (e) {
        e.preventDefault(); e.stopPropagation();
        var nat = document.querySelector('[aria-label*="giọng nói" i], [aria-label*="voice search" i]');
        if (nat && !nat.closest('#bao-mic')) { try { nat.click(); return; } catch (x) {} }
        try { if (window.BaoBridge && window.BaoBridge.voiceSearch) window.BaoBridge.voiceSearch(); } catch (x) {}
      });
      document.body.appendChild(m);
    }
    var sr = s.getBoundingClientRect(), vw = window.innerWidth || 360;
    if (sr.width < 10) { m.style.display = 'none'; return; }
    m.style.top = Math.round((BAR_H - 38) / 2) + 'px';
    m.style.right = Math.round(vw - sr.left + 14) + 'px';
    m.style.display = 'flex';
  }

  function shortenSearchBox() {
    try { updateMask(); } catch (e) {}
    try { updateMic(); } catch (e) {}
    return; // dải đen đã phủ thanh gốc, không cần cắt thanh tìm kiếm nữa
    try {
      var br = document.getElementById('bao-brand');
      var root = document.documentElement;
      var brandOn = br && window.getComputedStyle(br).display !== 'none' && !root.classList.contains('bao-typing') && !document.querySelector('[data-bao-logo]');
      if (!brandOn || !document.elementsFromPoint) { unclipBar(); return; }
      var brr = br.getBoundingClientRect();
      if (brr.width < 10 || brr.top > 80) { unclipBar(); return; }
      var vw = window.innerWidth || 360, y = brr.top + brr.height / 2;
      var best = (clippedBar && document.body.contains(clippedBar)) ? clippedBar : null;
      if (!best) {
      var xs = [brr.right - 6, brr.left + brr.width * 0.6, brr.left + brr.width * 0.35, brr.left + 24], st = [], i, xi;
      for (xi = 0; xi < xs.length; xi++) { var s1 = document.elementsFromPoint(xs[xi], y); for (i = 0; i < s1.length; i++) if (st.indexOf(s1[i]) < 0) st.push(s1[i]); }
      var tb0 = document.querySelector('ytm-mobile-topbar-renderer, header.mobile-topbar-header, header');
      var ba = 1e9;
      for (i = 0; i < st.length; i++) {
        var c = st[i];
        if (c === document.body || c === document.documentElement || c === tb0 || (c.id && c.id.indexOf('bao-') === 0) || (c.closest && c.closest('#bao-brand, #bao-search, #bao-mic, #bao-sbar'))) continue;
        var r = c.getBoundingClientRect();
        if (r.top > 80 || r.height < 24 || r.height > 70 || r.width < vw * 0.4 || r.width >= vw - 1) continue;
        var cs = window.getComputedStyle(c);
        var vis = (parseFloat(cs.borderTopWidth) > 0 && cs.borderTopStyle !== 'none') || (cs.backgroundColor && !/^(transparent|rgba\(0, 0, 0, 0\))$/.test(cs.backgroundColor));
        if (!vis) continue;
        var a = r.width * r.height;
        if (a < ba) { ba = a; best = c; }
      }
      }
      if (!best) { unclipBar(); return; }
      if (clippedBar && clippedBar !== best) unclipBar();
      var rb = best.getBoundingClientRect();
      var cut = Math.round(brr.right + 22 - rb.left);
      if (cut <= 0 || cut > rb.width * 0.7) { unclipBar(); return; }
      best.style.setProperty('clip-path', 'inset(0 0 0 ' + cut + 'px)', 'important');
      clippedBar = best;
    } catch (e) {}
  }

  /* Trang chủ trống ("Thử tìm kiếm để bắt đầu"): chuyển thẳng sang danh sách nhạc có sẵn, khỏi phải tìm */
  var bootAt = Date.now();
  function skipEmptyHome() {
    if (location.pathname !== '/' && location.pathname !== '') return;
    var ae = document.activeElement;
    if (ae && /^(INPUT|TEXTAREA)$/.test(ae.tagName) && !ae.closest('#bao-sbar')) return; // đang gõ tìm kiếm
    var noList = !document.querySelector(WATCH_A);
    if (!(emptyHome || (noList && Date.now() - bootAt > 4000))) return;
    try {
      if (sessionStorage.getItem('bao_home_skip') === String(Math.floor(Date.now() / 4000))) return;
      sessionStorage.setItem('bao_home_skip', String(Math.floor(Date.now() / 4000)));
    } catch (e) {}
    var KW = ['nhạc bolero', 'nhạc liên khúc', 'nhạc remix', 'nhạc tiktok', 'nhạc AI', 'nhạc trữ tình'];
    location.replace('/results?search_query=' + encodeURIComponent(KW[Math.floor(Math.random() * KW.length)]) + '&hl=vi');
  }
  setInterval(skipEmptyHome, 1000);

  /* Nút micro: ưu tiên micro của YouTube. Nếu sau ~3,5 giây nó không chuyển sang "Đang nghe" thì mở micro của điện thoại thay thế */
  var micTimer = 0;
  document.addEventListener('click', function (e) {
    var t = e.target, el = t && t.closest ? t.closest('[aria-label], [title]') : null;
    if (!el) return;
    var lb = (el.getAttribute('aria-label') || '') + ' ' + (el.getAttribute('title') || '');
    if (!/giọng nói|voice search|search with your voice/i.test(lb)) return;
    clearInterval(micTimer);
    var started = Date.now();
    // Theo dõi 3,5 giây: nếu micro của YouTube từng chuyển sang "Đang nghe" thì thôi, không mở micro điện thoại
    micTimer = setInterval(function () {
      var txt = (document.body && document.body.innerText) || '';
      if (/Đang nghe|Listening|Nói bây giờ|Speak now/i.test(txt)) { clearInterval(micTimer); return; }
      if (Date.now() - started > 3500) {
        clearInterval(micTimer);
        try { if (window.BaoBridge && window.BaoBridge.voiceSearch) window.BaoBridge.voiceSearch(); } catch (x) {}
      }
    }, 250);
  }, true);

  /* Chạm vào thanh tìm kiếm ở trên cùng (phần nằm giữa logo và nút micro): mở thanh tìm kiếm của BiEmTube.
     Không phụ thuộc vào cấu trúc trang YouTube nên luôn bấm được. */
  var tapStart = null, swallowUntil = 0;
  function inSearchZone(x, y) {
    if (/^\/watch/.test(location.pathname)) return false;
    var vw = window.innerWidth || 360;
    if (y < 0 || y > 62 || x > vw - 52) return false;
    var br = document.getElementById('bao-brand'), lg = document.querySelector('[data-bao-logo]');
    var left = 0, o = [br];
    for (var i = 0; i < o.length; i++) {
      if (!o[i]) continue;
      var cs = window.getComputedStyle(o[i]);
      if (cs.display === 'none' || cs.visibility === 'hidden') continue;
      var r = o[i].getBoundingClientRect();
      if (r.width > 10 && r.top < 70 && r.right > left) left = r.right;
    }
    return x > left + 6;
  }
  function tapOk(t) {
    return !(t && t.closest && t.closest('#bao-brand, #bao-search, #bao-mic, #bao-sbar, #bao-shrink, #bao-toast, .bao-bm, [data-bao-voice]'));
  }
  window.addEventListener('touchstart', function (e) {
    var t = e.touches && e.touches[0];
    tapStart = t ? { x: t.clientX, y: t.clientY, at: Date.now() } : null;
  }, true);
  window.addEventListener('touchend', function (e) {
    var s = tapStart; tapStart = null;
    var t = e.changedTouches && e.changedTouches[0];
    if (!s || !t || Date.now() - s.at > 600) return;
    if (Math.abs(t.clientX - s.x) > 10 || Math.abs(t.clientY - s.y) > 10) return;
    if (!tapOk(e.target) || !inSearchZone(t.clientX, t.clientY)) return;
    var ae = document.activeElement;
    if (ae && /^(INPUT|TEXTAREA)$/.test(ae.tagName)) return; // đang gõ trong ô tìm kiếm của trang
    if (!(window.BaoBridge && window.BaoBridge.openSearch)) return;
    e.preventDefault(); e.stopImmediatePropagation();
    swallowUntil = Date.now() + 700;
    try { window.BaoBridge.openSearch(); } catch (x) {}
  }, true);
  window.addEventListener('click', function (e) {
    if (Date.now() < swallowUntil && tapOk(e.target) && inSearchZone(e.clientX, e.clientY)) { e.preventDefault(); e.stopImmediatePropagation(); }
  }, true);

  /* Chỉ cho vào toàn màn hình khi chính bạn bấm nút toàn màn hình (không tự phóng to khi mở bài hát) */
  var lastFsTap = 0;
  function noteFsTap(e) {
    var t = e.target;
    if (t && t.closest && t.closest('[aria-label*="oàn màn hình"], [aria-label*="ull screen"], [aria-label*="ullscreen"], .fullscreen-icon, .ytp-fullscreen-button')) lastFsTap = Date.now();
  }
  window.addEventListener('touchstart', noteFsTap, true);
  window.addEventListener('click', noteFsTap, true);
  ['requestFullscreen', 'webkitRequestFullscreen', 'webkitRequestFullScreen'].forEach(function (n) {
    var orig = Element.prototype[n];
    if (!orig) return;
    Element.prototype[n] = function () {
      if (Date.now() - lastFsTap > 1500) {
        return n === 'requestFullscreen' ? Promise.reject(new TypeError('blocked')) : undefined;
      }
      return orig.apply(this, arguments);
    };
  });
  var wfs = window.HTMLVideoElement && HTMLVideoElement.prototype.webkitEnterFullscreen;
  if (wfs) HTMLVideoElement.prototype.webkitEnterFullscreen = function () { if (Date.now() - lastFsTap > 1500) return; return wfs.apply(this, arguments); };

  /* Nút "Thu nhỏ": hiện khi xem video mà màn hình đang nằm ngang; bấm để về chiều dọc */
  function landscapeBtn() {
    var on = /^\/watch/.test(location.pathname) && (window.innerWidth || 0) > (window.innerHeight || 0) && !!document.body;
    var b = document.getElementById('bao-shrink');
    if (!on) { if (b) b.style.display = 'none'; return; }
    if (!b) {
      b = document.createElement('button');
      b.id = 'bao-shrink'; b.type = 'button'; b.textContent = '⤡ Thu nhỏ';
      b.style.cssText = 'position:fixed;top:8px;right:60px;z-index:2147483600;background:rgba(12,148,72,.92);color:#fff;border:0;border-radius:18px;padding:8px 14px;font:700 14px sans-serif';
      b.addEventListener('click', function (e) {
        e.preventDefault(); e.stopPropagation();
        try { if (document.fullscreenElement && document.exitFullscreen) document.exitFullscreen(); } catch (x) {}
        try { if (window.BaoBridge && window.BaoBridge.backToPortrait) window.BaoBridge.backToPortrait(); } catch (x) {}
      }, true);
      document.body.appendChild(b);
    }
    b.style.display = 'block';
  }
  setInterval(landscapeBtn, 700);
  window.addEventListener('resize', landscapeBtn);

  /* Màn hình tìm bằng giọng nói của YouTube: ẩn dòng giải thích dài, đưa dòng "Đang nghe…" ra giữa, ẩn logo BiEmTube cho khỏi đè */
  var VOICE_SHORT = /^\s*(Đang nghe|Nói bây giờ|Hãy nói|Listening|Speak now|Tìm kiếm bằng giọng nói|Search with your voice)[\s.…!]*$/i;
  function voiceTick() {
    if (!document.body) return;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null), n, found = false;
    while ((n = w.nextNode())) {
      var v = n.nodeValue, el = n.parentElement;
      if (!el || el.closest('#bao-brand, #bao-sbar, #bao-hero, #bao-search, #bao-mic')) continue;
      if (v.length < 40 && VOICE_SHORT.test(v)) {
        var r = el.getBoundingClientRect();
        if (r.width && r.top < 220) { el.setAttribute('data-bao-voice', '1'); found = true; }
      } else if (v.length >= 30 && v.length < 400 && /giọng nói|voice search/i.test(v) && /quyền|micro|cài đặt|permission|settings/i.test(v)) {
        var r2 = el.getBoundingClientRect();
        if (r2.width && r2.top < 260) { el.setAttribute('data-bao-hide', '1'); found = true; }
      }
    }
    var hasMark = !!document.querySelector('[data-bao-voice]');
    var voiceOn = found || (hasMark && Array.prototype.slice.call(document.querySelectorAll('[data-bao-voice]')).some(function (e) { return e.getBoundingClientRect().width > 0; }));
    document.documentElement.classList.toggle('bao-voice', voiceOn);
  }
  setInterval(voiceTick, 500);

  // Căn logo và kính lúp giữa theo chiều dọc của thanh đen trên cùng
  function centerOverlays() {
    var tb = document.querySelector('ytm-mobile-topbar-renderer, header.mobile-topbar-header, header');
    var h = tb ? Math.round(tb.getBoundingClientRect().height) : 0;
    if (!(h >= 40 && h <= 72)) h = 56;
    var hOv = BAR_H;
    var b1 = document.getElementById('bao-brand');
    if (b1) b1.style.top = Math.max(0, Math.round((hOv - (b1.offsetHeight || 34)) / 2)) + 'px';
    var b2 = document.getElementById('bao-search');
    if (b2) b2.style.top = Math.max(0, Math.round((hOv - 38) / 2)) + 'px';
    // Phần tử gốc của trang (logo ở trang chủ, nút tìm kiếm gốc): đo rồi dịch lên/xuống cho đúng giữa thanh đen
    var tr = tb ? tb.getBoundingClientRect() : null;
    var cy = (tr && tr.height >= 40 && tr.height <= 72) ? tr.top + tr.height / 2 : 28;
    var ns = [], q, i;
    q = document.querySelectorAll('[data-bao-logo]');
    for (i = 0; i < q.length; i++) ns.push(q[i]);
    q = document.querySelectorAll('button, [role="button"], yt-icon-button, c3-material-button');
    for (i = 0; i < q.length; i++) {
      var lb = ((q[i].getAttribute('aria-label') || '') + ' ' + (q[i].getAttribute('title') || '')).toLowerCase();
      if (/tìm|search/.test(lb) && q[i].id !== 'bao-search' && q[i].id !== 'bao-mic' && !q[i].closest('#bao-sbar, #bao-brand, #bao-search, #bao-mic, [data-bao-hide], ' + LIST_AREA)) ns.push(q[i]);
    }
    for (i = 0; i < ns.length; i++) {
      var e = ns[i], rr = e.getBoundingClientRect();
      if (rr.width < 8 || rr.height < 8 || rr.top > 90 || rr.top < -20) continue;
      var cur = e.__baoDy || 0, diff = cy - (rr.top + rr.height / 2);
      if (Math.abs(diff) < 1.5) continue;
      var nd = Math.max(-30, Math.min(30, Math.round(cur + diff)));
      if (nd !== cur) { e.__baoDy = nd; e.style.transform = 'translateY(' + nd + 'px)'; }
    }
  }

  // Chữ nằm dưới logo / kính lúp BiEmTube (ví dụ tên danh sách phát ở thanh trên) thì ẩn tạm cho khỏi đè nhau;
  // hết bị đè (cuộn đi chỗ khác) thì hiện lại
  var underHidden = [];
  function clearUnderBrand() {
    if (!document.elementsFromPoint) return;
    var i, j, k;
    for (i = 0; i < underHidden.length; i++) underHidden[i].removeAttribute('data-bao-ub');
    underHidden = [];
    var ids = ['bao-brand', 'bao-search'];
    for (var q = 0; q < ids.length; q++) {
      var br = document.getElementById(ids[q]);
      if (!br) continue;
      var r = br.getBoundingClientRect();
      if (r.width < 10 || r.height < 10 || window.getComputedStyle(br).display === 'none') continue;
      var xs = [r.left + 4, r.left + r.width * 0.3, r.left + r.width * 0.6, r.right - 4];
      var ys = [r.top + 4, r.top + r.height / 2, r.bottom - 4];
      for (i = 0; i < xs.length; i++) {
        for (j = 0; j < ys.length; j++) {
          var stack = document.elementsFromPoint(xs[i], ys[j]);
          for (k = 0; k < stack.length && k < 8; k++) {
            var el = stack[k];
            if (el === document.documentElement || el === document.body) break;
            if (el.closest('#bao-brand, #bao-hero, #bao-search, #bao-mic, #bao-sbar, [data-bao-logo], [data-bao-hide]')) continue;
            var er = el.getBoundingClientRect();
            if (hasOwnText(el) && er.top < 70 && er.height <= 60 && er.width < (window.innerWidth || 360) * 0.97) {
              el.setAttribute('data-bao-ub', '1');
              underHidden.push(el);
            }
          }
        }
      }
    }
  }
  function hasOwnText(el) {
    for (var c = el.firstChild; c; c = c.nextSibling) {
      if (c.nodeType === 3 && c.nodeValue.trim()) return true;
    }
    return false;
  }

  function markLogoInner() {
    var c = document.querySelectorAll('ytm-home-logo, ytm-topbar-logo-renderer, .mobile-topbar-logo, ' +
      'a[aria-label="YouTube"], a[href="/"], [aria-label="Trang chủ YouTube"]');
    var el, r, i;
    for (i = 0; i < c.length; i++) {
      el = c[i];
      if (el.hasAttribute('data-bao-logo') || el.closest('[data-bao-logo]')) continue;
      r = el.getBoundingClientRect();
      if (!logoOk(el, r)) continue;
      if (el.querySelector('button, input, [aria-label="Tìm kiếm"], [aria-label="Search"]')) continue;
      if (!el.querySelector('svg, img, c3-icon, yt-icon, .yt-icon') && !/youtube/i.test(txt(el))) continue;
      el.setAttribute('data-bao-logo', '1');
    }
    // Bố cục logo ở giữa: tìm biểu tượng (svg/ảnh) nằm gần giữa ngang, sát mép trên
    if (!document.querySelector('[data-bao-logo]')) {
      var vw = window.innerWidth || 360;
      var g = document.querySelectorAll('svg, img, yt-icon, c3-icon');
      for (i = 0; i < g.length; i++) {
        r = g[i].getBoundingClientRect();
        if (!logoOk(g[i], r) || r.width < 24) continue;
        var mid = r.left + r.width / 2;
        if (mid < vw * 0.35 || mid > vw * 0.65) continue;
        if (g[i].closest('button, [role="button"], input, [data-bao-hide]')) continue;
        el = g[i].closest('a, ytm-home-logo, ytm-topbar-logo-renderer') || g[i].parentElement;
        if (el && el !== document.body) { el.setAttribute('data-bao-logo', '1'); break; }
      }
    }
    var L = document.querySelectorAll('[data-bao-logo]');
    for (var j = 0; j < L.length; j++) {
      if (!L[j].querySelector('.bao-lt')) {
        var sp = document.createElement('span');
        sp.className = 'bao-lt';
        brandText(sp);
        L[j].appendChild(sp);
      }
    }
  }

  /* Màn hình trống ("Thử tìm kiếm…"): logo YouTube lớn ở giữa -> logo BiEmTube (lớp phủ đặt đúng vị trí) */
  function placeHero() {
    var hero = document.getElementById('bao-hero');
    if (!hero && document.body) {
      hero = document.createElement('div');
      hero.id = 'bao-hero';
      hero.appendChild(document.createElement('span'));
      var t = document.createElement('div');
      brandText(t);
      hero.appendChild(t);
      document.body.appendChild(hero);
    }
    if (!hero) return;
    var target = document.querySelector('[data-bao-hero]');
    if (!target) {
      var vw = window.innerWidth || 360;
      for (var y = 20; y <= 120 && !target; y += 10) {
        var e = document.elementFromPoint(vw / 2, y);
        if (!e || e === document.body || e === document.documentElement || e.id === 'bao-hero') continue;
        var t = e, ok = false;
        while (t && t !== document.body) {
          var rr = t.getBoundingClientRect();
          if (rr.width > 240 || rr.height > 130) break;
          ok = true;
          if (!t.parentElement) break;
          var pr = t.parentElement.getBoundingClientRect();
          if (pr.width > 240 || pr.height > 130 || t.parentElement.querySelector('input')) break;
          t = t.parentElement;
        }
        if (ok && !t.querySelector('input, button') && t.closest && !t.closest('#bao-hero, #bao-brand, #bao-search, #bao-mic')) target = t;
      }
      if (target) target.setAttribute('data-bao-hero', '1');
    }
    if (target && !target.isConnected) {
      target.removeAttribute('data-bao-hero');
      target = null;
    }
    var show = false;
    if (target) {
      var r = target.getBoundingClientRect();
      if (r.width && r.top < 140 && r.top > -10) {
        hero.style.top = Math.round(r.top + r.height / 2) + 'px';
        show = true;
      }
    }
    hero.style.visibility = show ? 'visible' : 'hidden';
  }

  function updateHome() {
    emptyHome = findEmptyText();
    var onHome = emptyHome || location.pathname === '/' || location.pathname === '';
    var root = document.documentElement;
    root.classList.toggle('bao-onhome', onHome);
    root.classList.toggle('bao-empty', emptyHome);
    var ae = document.activeElement;
    var typing = !!(ae && /^(INPUT|TEXTAREA)$/.test(ae.tagName) && ae.closest && !ae.closest('#bao-sbar'));
    root.classList.toggle('bao-typing', typing);
    root.classList.toggle('bao-results', /^\/(results|search)/.test(location.pathname));
    if (emptyHome) {
      placeHero();
      hideTopRight();
    }
  }

  function hideTopRight() {
    var vw = window.innerWidth || 360;
    var c = document.querySelectorAll('button, a, [role="button"], yt-icon-button, c3-material-button');
    for (var i = 0; i < c.length; i++) {
      var el = c[i];
      if (el.hasAttribute('data-bao-hide') || el.closest('#bao-brand, #bao-hero, #bao-search, #bao-mic, #bao-sbar, [data-bao-logo], [data-bao-hero]')) continue;
      var r = el.getBoundingClientRect();
      if (r.width < 16 || r.height < 16 || r.top < -5 || r.top > 70 || r.right < vw * 0.7) continue;
      if (el.querySelector('input')) continue;
      if (/giọng nói|voice|micro/i.test((el.getAttribute('aria-label') || '') + ' ' + (el.getAttribute('title') || ''))) continue; // giữ nút micro
      el.setAttribute('data-bao-hide', '1');
    }
  }

  function markLogo() {
    try { markLogoInner(); } catch (e) {}
    try { ensureOverlay(); } catch (e) {}
    try { updateHome(); } catch (e) {}
  }
  setInterval(markLogo, 800);
  document.addEventListener('focusin', function () { setTimeout(markLogo, 60); }, true);
  document.addEventListener('focusout', function () { setTimeout(markLogo, 60); }, true);

  /* Ẩn nút "Mở ứng dụng" ở thanh trên cùng */
  function hideOpenApp() {
    if (!document.body) return;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null), n;
    while ((n = w.nextNode())) {
      var v = n.nodeValue;
      if (v.length > 30 || !/^\s*(mở\s+(dùng\s+)?ứng dụng|open app)\b/i.test(v)) continue;
      var el = n.parentElement;
      if (!el || el.closest('[data-bao-hide]')) continue;
      var r = el.getBoundingClientRect();
      if (r.top > 90) continue; // chỉ nút ở đầu trang
      var b = el.closest('a, button, [role="button"]') || el;
      if (b.querySelectorAll('button, a, [role="button"]').length > 1) b = el;
      b.setAttribute('data-bao-hide', '1');
    }
  }
  setInterval(hideOpenApp, 700);


  /* Ẩn nút tròn bên trái ô tìm kiếm (không đụng tới nút quay lại) */
  function searchAnchor() {
    var ins = document.querySelectorAll('input');
    for (var i = 0; i < ins.length; i++) {
      var ph = (ins[i].getAttribute('placeholder') || '') + ' ' + (ins[i].getAttribute('aria-label') || '');
      if (/tìm trên youtube|search youtube/i.test(ph) && ins[i].getBoundingClientRect().width) return ins[i];
    }
    if (!document.body) return null;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null), n;
    while ((n = w.nextNode())) {
      if (/^\s*(Tìm trên YouTube|Search YouTube)\s*$/i.test(n.nodeValue) && n.parentElement) return n.parentElement;
    }
    return null;
  }

  function hideSearchLeft() {
    var anchor = searchAnchor();
    if (!anchor) return;
    var ir = anchor.getBoundingClientRect();
    if (!ir.width) return;
    var cy = ir.top + ir.height / 2;
    for (var x = ir.left - 6; x >= Math.max(2, ir.left - 90); x -= 6) {
      var e = document.elementFromPoint(x, cy);
      if (!e || e === document.body || e === document.documentElement) continue;
      var t = e;
      while (t.parentElement && t.parentElement !== document.body) {
        var pr = t.parentElement.getBoundingClientRect();
        if (pr.width > 72 || pr.height > 72 || t.parentElement.contains(anchor)) break;
        t = t.parentElement;
      }
      if (t === anchor || t.contains(anchor) || t.closest('[data-bao-logo], #bao-brand, #bao-hero, #bao-search, #bao-mic, #bao-sbar')) continue;
      var tr = t.getBoundingClientRect();
      if (tr.width > 80 || tr.height > 80) continue;
      var label = (t.getAttribute('aria-label') || t.getAttribute('title') || '') + ' ' +
        ((t.querySelector && t.querySelector('[aria-label]') || {getAttribute: function () { return ''; }}).getAttribute('aria-label') || '');
      if (/quay lại|trở lại|back/i.test(label)) return;
      t.setAttribute('data-bao-hide', '1');
      return;
    }
  }
  setInterval(hideSearchLeft, 900);


  /* Ẩn thanh chip lọc (Tất cả / Âm nhạc / Trực tiếp…) cùng nút tròn bên trái nó */
  function hideChipBar() {
    if (!document.body) return;
    var w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null), n;
    while ((n = w.nextNode())) {
      if (!/^\s*Tất cả\s*$/.test(n.nodeValue)) continue;
      var el = n.parentElement, best = null;
      for (var k = 0; k < 8 && el && el !== document.body; k++, el = el.parentElement) {
        var r = el.getBoundingClientRect();
        if (r.height > 90 || r.top > 260) break;
        if (el.querySelector(WATCH_A + ', video, h1, h3')) break;
        if (/Âm nhạc|Music/i.test(el.textContent || '')) best = el;
      }
      if (best && !best.hasAttribute('data-bao-hide')) best.setAttribute('data-bao-hide', '1');
    }
  }
  setInterval(hideChipBar, 900);

  /* Tự phát nhạc khi video tải xong mà bị dừng (trừ khi chính bạn bấm dừng) */
  var lastTouch = 0, lastTouchId = null, curAutoId = null, userPaused = {}, playTries = {}, ourTapUntil = 0;
  ['pointerdown', 'touchstart', 'keydown'].forEach(function (ev) {
    window.addEventListener(ev, function () {
      if (Date.now() < ourTapUntil) return;   // cú chạm do app tự thực hiện thì không tính là bạn chạm
      lastTouch = Date.now(); lastTouchId = videoId();
    }, true);
  });
  // Chỉ coi là "bạn tự bấm dừng" khi video đang xem không đổi từ lúc chạm tới lúc dừng
  // (chạm sang bài khác thì video cũ tự dừng, không được tính là bạn dừng bài mới)
  document.addEventListener('pause', function (e) {
    // Chỉ tính là bạn tự dừng khi bài đã thật sự chạy được một lúc (không phải lần dừng khi đang tải)
    var tv = e.target;
    if (tv && tv.tagName === 'VIDEO' && Date.now() - lastTouch < 1500 &&
        tv.currentTime > 2 && !tv.ended && tv.readyState >= 3) {
      var id = videoId();
      if (id && id === lastTouchId) userPaused[id] = true;
    }
  }, true);
  document.addEventListener('play', function (e) {
    var id = videoId();
    if (id && e.target && e.target.tagName === 'VIDEO') delete userPaused[id];
  }, true);
  function clickBigPlay() {
    var v = mainVideo();
    if (!v || !v.paused) return;
    var cand = document.querySelectorAll('.ytp-large-play-button, .player-control-play-pause-icon, .ytp-play-button, button[aria-label="Phát"], button[aria-label="Play"]');
    for (var i = 0; i < cand.length; i++) {
      var lbl = (cand[i].getAttribute('aria-label') || cand[i].getAttribute('title') || '');
      if (/Tạm dừng|Pause/i.test(lbl)) continue; // nút đang ở trạng thái "dừng" thì không bấm
      try { cand[i].click(); } catch (e) {}
      return;
    }
  }
  // Bài bị kẹt ở 0:00, không chịu chạy: thử các cách mạnh dần, rồi tải lại trang một lần
  var stuckStage = {};
  function diagToast(msg) {
    return; // không hiện thông báo chẩn đoán nữa
    try {
      var t = document.getElementById('bao-toast');
      if (!t) {
        t = document.createElement('div'); t.id = 'bao-toast';
        t.style.cssText = 'position:fixed;left:50%;bottom:90px;transform:translateX(-50%);z-index:2147483002;' +
          'background:rgba(0,0,0,.8);color:#fff;font:12px/1.3 sans-serif;padding:6px 12px;border-radius:14px;max-width:90%;text-align:center';
        (document.body || document.documentElement).appendChild(t);
      }
      t.textContent = msg; t.style.display = 'block';
      clearTimeout(t.__h); t.__h = setTimeout(function () { t.style.display = 'none'; }, 5000);
    } catch (e) {}
  }
  // Chạm thật (do app Android thực hiện) vào điểm giữa của một phần tử, giống ngón tay người dùng
  function nativeTapOn(el) {
    try {
      if (!el || !window.BaoBridge || !window.BaoBridge.tapAt) return false;
      var r = el.getBoundingClientRect();
      if (r.width < 4 || r.height < 4) return false;
      ourTapUntil = Date.now() + 700;
      window.BaoBridge.tapAt(r.left + r.width / 2, r.top + r.height / 2);
      return true;
    } catch (e) { return false; }
  }
  function playButtonEl() {
    var cand = document.querySelectorAll('.player-control-play-pause-icon, .ytp-large-play-button, .ytp-play-button, button[aria-label*="Phát"], button[aria-label*="Play"]');
    for (var i = 0; i < cand.length; i++) {
      var lbl = (cand[i].getAttribute('aria-label') || cand[i].getAttribute('title') || '');
      var r = cand[i].getBoundingClientRect();
      if (/Tạm dừng|Pause/i.test(lbl) || r.width < 4) continue;
      return cand[i];
    }
    return null;
  }
  // Bắt chước đúng thao tác của bạn: chạm vào video cho hiện nút, rồi chạm vào nút ▶
  function humanPlay(v) {
    if (!v || !v.paused) {
      // trình duyệt báo "đang phát" nhưng hình đứng: vẫn chạm vào video một lần để đánh thức trình phát
      if (v && v.currentTime < 1) nativeTapOn(v);
      return;
    }
    nativeTapOn(v);
    setTimeout(function () {
      var vv = mainVideo();
      if (!vv || vv.currentTime >= 1 || !vv.paused) return;
      var pb = playButtonEl();
      if (pb) nativeTapOn(pb); else nativeTapOn(vv);
    }, 800);
  }
  // Bài bị kẹt ở 0:00, không chịu chạy: thử các cách mạnh dần, rồi tải lại trang một lần
  var repeatTap = {}, stuckInfoAt = {};
  function showStuckInfo(msg) {
    return; // đã chẩn đoán xong: không hiện nữa
    try {
      var t = document.getElementById('bao-stuck');
      if (!t) {
        t = document.createElement('div'); t.id = 'bao-stuck';
        t.style.cssText = 'position:fixed;left:50%;bottom:90px;transform:translateX(-50%);z-index:2147483002;' +
          'background:rgba(0,0,0,.8);color:#fff;font:11px/1.3 monospace;padding:5px 10px;border-radius:12px;max-width:94%;text-align:center;pointer-events:none';
        (document.body || document.documentElement).appendChild(t);
      }
      t.textContent = msg; t.style.display = 'block';
      clearTimeout(t.__h); t.__h = setTimeout(function () { t.style.display = 'none'; }, 3500);
    } catch (e) {}
  }
  // Phát tạm ở chế độ tắt tiếng (trình duyệt luôn cho phép), rồi bật tiếng lại ngay khi đã chạy
  function mutedKick(v) {
    try {
      if (!v || !v.paused) return;
      v.muted = true;
      var q = v.play(); if (q && q.catch) q.catch(function () {});
      var un = function () { try { v.muted = false; } catch (e) {} v.removeEventListener('playing', un); };
      v.addEventListener('playing', un);
      setTimeout(un, 3000);
    } catch (e) {}
  }
  function stuckWatch(v, id) {
    if (v.currentTime >= 1) return;
    noteId();
    var started = idStart[id] || Date.now();
    // bạn vừa tự chạm màn hình (trong 2,5 giây gần đây): để bạn điều khiển
    if (lastTouch > started + 300 && Date.now() - lastTouch < 2500) return;
    if (document.querySelector('.ad-showing') && document.querySelector(AD_UI)) return; // đang quảng cáo thật: không chạm vào
    var t = Date.now() - started;
    var st = stuckStage[id] || 0;
    var mp = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
    // Trường hợp "đứng im ở 0:00 và đang tạm dừng" (đã có dữ liệu, chỉ chưa chịu phát): xử lý sớm hơn
    var pausedReady = v.paused && v.readyState >= 2;
    // Đang tải dữ liệu (không tạm dừng, chưa có hình): chỉ là chờ mạng, đừng chạm vào video kẻo bị dừng/giật
    var loadingWait = !v.paused && v.readyState < 2;
    var T1 = pausedReady ? 900 : 2500, T2 = pausedReady ? 1700 : 5000, T3 = pausedReady ? 4500 : 8000;
    if (loadingWait) { T1 = 99000; T2 = 99000; T3 = 99000; }
    if (t > 4000 && Date.now() - (stuckInfoAt[id] || 0) > 3000) {
      stuckInfoAt[id] = Date.now();
      var ps0 = '?'; try { if (mp && mp.getPlayerState) ps0 = mp.getPlayerState(); } catch (e) {}
      var rp = repeatTap[id] || { n: 0 };
      showStuckInfo('ps=' + ps0 + ' rs=' + v.readyState + ' ns=' + v.networkState + ' er=' + (v.error ? v.error.code : 0) +
        ' pa=' + (v.paused ? 1 : 0) + ' up=' + (userPaused[id] ? 1 : 0) + ' st=' + st + ' tap=' + rp.n +
        ' ad=' + (document.querySelector('.ad-showing') ? 1 : 0) + ' src=' + (v.currentSrc ? 1 : 0));
    }
    // Bài đang tạm dừng ở 0:00 và đã có dữ liệu: cứ vài giây lại bấm nút ▶ thật (không bỏ cuộc sau vài lần)
    if (st >= 1 && v.paused && t > 1000) {
      var rep = (repeatTap[id] = repeatTap[id] || { n: 0, last: 0 });
      if (rep.n < 60 && Date.now() - rep.last > 1000) {
        rep.n++; rep.last = Date.now();
        ytPlay();
        var pb2 = playButtonEl();
        if (pb2) nativeTapOn(pb2); else nativeTapOn(v);
      }
    }
    if (t > T1 && st < 1) {
      stuckStage[id] = 1;
      ytPlay();
      mutedKick(v);
      clickBigPlay();
    } else if (t > T2 && st < 2) {
      stuckStage[id] = 2; humanPlay(v);
    } else if (t > T3 && st < 3) {
      stuckStage[id] = 3;
      try { if (mp && mp.seekTo) mp.seekTo(0, true); } catch (e) {}
      ytPlay(); humanPlay(mainVideo() || v);
    } else if (t > (loadingWait ? 12000 : 7000) && st < 4) {
      // Vẫn đứng im: nạp lại video trong trình phát (giống bạn chọn lại bài)
      stuckStage[id] = 4;
      try { if (mp && mp.loadVideoById) mp.loadVideoById(id, 0); } catch (e) {}
      setTimeout(function () { ytPlay(); humanPlay(mainVideo() || v); }, 1500);
    } else if (t > (loadingWait ? 22000 : 14000) && st < 5) {
      // Vẫn không được: tải lại trang, tối đa 2 lần cho mỗi bài
      stuckStage[id] = 5;
      try {
        var rk = 'bao_rl_' + id, rn = parseInt(sessionStorage.getItem(rk) || '0', 10);
        if (rn < 2) {
          sessionStorage.setItem(rk, String(rn + 1));
          setTimeout(function () { location.reload(); }, 400);
        }
      } catch (e) {}
    }
  }
  function autoPlay() {
    if (PRE) return;
    if (!/^\/watch/.test(location.pathname)) return;
    var v = mainVideo(), id = videoId();
    if (id !== curAutoId) { curAutoId = id; playTries[id] = 0; if (id) { delete userPaused[id]; delete stuckStage[id]; delete repeatTap[id]; } }
    if (!v || !id) return;
    if (!userPaused[id] && !v.ended) stuckWatch(v, id);   // chạy kể cả khi trình duyệt báo "đang phát" mà hình đứng
    if (userPaused[id] || v.ended || !v.paused) return;
    var n = playTries[id] = (playTries[id] || 0) + 1;
    if (n > 150) return;
    var p;
    ytPlay();
    try { p = v.play(); } catch (e) {}
    if (p && p.catch) p.catch(function () { if (v.paused) clickBigPlay(); });
    // Video chưa có nguồn hoặc lệnh play() bị treo: bấm nút phát lớn như người dùng
    if (n >= 3 && n % 3 === 0) {
      setTimeout(function () { if (v.paused && !userPaused[id] && /^\/watch/.test(location.pathname)) clickBigPlay(); }, 400);
    }
  }
  // Video vừa tải xong dữ liệu: thử phát ngay, không đợi nhịp 1 giây
  ['loadeddata', 'canplay'].forEach(function (ev) {
    document.addEventListener(ev, function (e) {
      if (!e.target || e.target.tagName !== 'VIDEO') return;
      var id = videoId();
      if (!id || !/^\/watch/.test(location.pathname) || userPaused[id]) return;
      playTries[id] = 0;
      if (e.target.paused && !e.target.ended) { ytPlay(); try { var q = e.target.play(); if (q && q.catch) q.catch(function () {}); } catch (x) {} }
    }, true);
  });
  // Tự cứu: bài hát vừa mở mà "kết thúc" ngay trong vài giây đầu (khi bạn không chạm màn hình) -> về đầu bài, phát lại
  var seenId = null, idStart = {}, rescued = {};
  function noteId() {
    var id = videoId();
    if (id && id !== seenId) { seenId = id; idStart[id] = Date.now(); }
    return id;
  }
  ['loadstart', 'loadeddata', 'playing', 'timeupdate'].forEach(function (ev) {
    document.addEventListener(ev, function (e) {
      if (e.target && e.target.tagName === 'VIDEO' && /^\/watch/.test(location.pathname)) noteId();
    }, true);
  });
  var endedSent = {};
  document.addEventListener('ended', function (e) {
    var v = e.target;
    if (!v || v.tagName !== 'VIDEO' || !/^\/watch/.test(location.pathname)) return;
    var id = noteId();
    // Bài thật sự phát hết (không phải quảng cáo): báo cho app để chuyển bài trong danh sách Đã lưu
    try {
      if (id && !endedSent[id] && isFinite(v.duration) && v.duration > 20 && v.currentTime > v.duration - 3 &&
          !(document.querySelector('.ad-showing') && document.querySelector(AD_UI))) {
        endedSent[id] = true;
        if (window.BaoBridge && BaoBridge.onEnded) BaoBridge.onEnded(id);
        return;
      }
    } catch (x) {}
    if (!id || rescued[id] || !isFinite(v.duration) || v.duration <= MAX_AD_SEC) return;
    var started = idStart[id] || Date.now();
    if (Date.now() - started > 8000) return;       // đã nghe được một lúc: kết thúc thật
    if (lastTouch > started + 300) return;          // bạn có chạm màn hình sau khi mở bài
    rescued[id] = true;
    setTimeout(function () {
      try { v.currentTime = 0; var q = v.play(); if (q && q.catch) q.catch(function () { clickBigPlay(); }); } catch (x) {}
    }, 150);
  }, true);

  setInterval(autoPlay, 1000);

  /* ----------------------------------- Nối bài kiểu liên khúc */
  var FADE_SEC = 3, sentPre = {}, sentX = {}, preDone = false, fadeTimer = 0;
  function realAd() { return !!(document.querySelector('.ad-showing') && document.querySelector(AD_UI)); }

  // Trang tải sẵn: phát im lặng cho đủ dữ liệu, rồi dừng ở 0:00 và báo "sẵn sàng"
  setInterval(function () {
    if (!PRE) return;
    var v = mainVideo();
    if (!v || !/^\/watch/.test(location.pathname)) return;
    try { v.volume = 0; v.muted = true; } catch (e) {}
    var id = videoId();
    if (!preDone) {
      if (v.paused) { var p = v.play(); if (p && p.catch) p.catch(function () {}); }
      if (!realAd() && v.readyState >= 3 && v.currentTime > 0.3 && isFinite(v.duration) && v.duration > 20) {
        try { v.pause(); v.currentTime = 0; } catch (e) {}
        preDone = true;
        if (window.BaoBridge && BaoBridge.preReady) BaoBridge.preReady(id);
      }
    } else if (!v.paused) {
      try { v.pause(); } catch (e) {}
    }
  }, 250);

  // Trang đang phát: sắp hết bài thì báo app (tải sẵn bài kế, rồi nối chồng)
  setInterval(function () {
    if (PRE || !/^\/watch/.test(location.pathname)) return;
    var v = mainVideo(), id = videoId();
    if (!v || !id || v.paused || realAd() || !isFinite(v.duration) || v.duration < 30) return;
    var rem = v.duration - v.currentTime;
    if (!window.BaoBridge || !BaoBridge.nearEnd) return;
    if (rem <= 14 && !sentPre[id]) { sentPre[id] = true; BaoBridge.nearEnd(id, 'pre'); }
    if (rem <= FADE_SEC + 0.15 && !sentX[id]) { sentX[id] = true; BaoBridge.nearEnd(id, 'cross'); }
  }, 250);

  function ramp(v, from, to, sec, done) {
    clearInterval(fadeTimer);
    var t0 = Date.now();
    fadeTimer = setInterval(function () {
      var f = Math.min(1, (Date.now() - t0) / (sec * 1000));
      try { v.volume = Math.max(0, Math.min(1, from + (to - from) * f)); } catch (e) {}
      if (f >= 1) { clearInterval(fadeTimer); if (done) done(); }
    }, 100);
  }

  // Bài mới: từ im lặng to dần
  window.__baoFadeIn = function (sec) {
    var v = mainVideo();
    if (!v) return;
    PRE = false;
    var id = videoId();
    if (id) { idStart[id] = Date.now(); delete stuckStage[id]; delete userPaused[id]; }
    try { v.muted = false; v.volume = 0; } catch (e) {}
    ytPlay();
    var p = v.play(); if (p && p.catch) p.catch(function () { clickBigPlay(); });
    ramp(v, 0, 1, sec, function () { try { v.volume = 1; } catch (e) {} });
  };

  // Bài cũ: nhỏ dần rồi dừng
  window.__baoFadeOut = function (sec) {
    var v = mainVideo();
    if (!v) return;
    ramp(v, v.volume, 0, sec, function () { try { v.pause(); } catch (e) {} });
  };

  /* ----------------------------------- Lệnh từ nút thông báo (phát/tạm dừng) */
  window.__baoCmd = function (c) {
    var v = mainVideo();
    if (!v) return;
    if (c === 'play') {
      var pid = videoId();
      if (pid) delete userPaused[pid];
      var p = v.play();
      if (p && p.catch) p.catch(function () {});
    } else if (c === 'pause') {
      var vid = videoId();
      if (vid && v.currentTime > 2) userPaused[vid] = true;
      v.pause();
    } else if (typeof c === 'string' && c.indexOf('seek:') === 0) {
      var t = parseFloat(c.slice(5));
      if (isFinite(t)) v.currentTime = t;
    }
  };

  // YouTube là SPA: nhắc lại class định kỳ phòng khi bị ghi đè
  setInterval(function () { injectStyle(); applyClasses(); }, 2000);
})();
