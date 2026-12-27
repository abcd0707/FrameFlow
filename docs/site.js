/* 帧流官网交互：主题、移动菜单、滚动出现、液态玻璃、灯箱、复制提取码、宣传片 */
(function () {
  'use strict';
  var doc = document.documentElement;
  doc.classList.add('js');
  var THEME_KEY = 'frameflow-theme';
  var reduceMotion = window.matchMedia ? window.matchMedia('(prefers-reduced-motion: reduce)') : { matches: false, addEventListener: function () {} };

  /* ── 深浅色主题 ── */
  var themeToggle = document.getElementById('theme-toggle');
  var metaTheme = document.getElementById('meta-theme-color');
  function readStoredTheme() {
    try { var t = localStorage.getItem(THEME_KEY); return t === 'light' || t === 'dark' ? t : null; } catch (e) { return null; }
  }
  function syncThemeUI(theme) {
    if (themeToggle) {
      var dark = theme === 'dark';
      themeToggle.setAttribute('aria-checked', dark ? 'true' : 'false');
      themeToggle.setAttribute('title', dark ? '切换到浅色模式' : '切换到深色模式');
    }
    if (metaTheme) metaTheme.setAttribute('content', theme === 'dark' ? '#17100d' : '#fff7f1');
  }
  function applyTheme(theme, persist) {
    theme = theme === 'dark' ? 'dark' : 'light';
    doc.dataset.theme = theme;
    syncThemeUI(theme);
    if (persist) { try { localStorage.setItem(THEME_KEY, theme); } catch (e) {} }
  }
  if (doc.dataset.theme !== 'light' && doc.dataset.theme !== 'dark') doc.dataset.theme = 'light';
  syncThemeUI(doc.dataset.theme);
  if (themeToggle) {
    themeToggle.addEventListener('click', function () {
      applyTheme(doc.dataset.theme === 'dark' ? 'light' : 'dark', true);
    });
  }
  if (window.matchMedia) {
    var mqDark = window.matchMedia('(prefers-color-scheme: dark)');
    var onSchemeChange = function (e) { if (!readStoredTheme()) applyTheme(e.matches ? 'dark' : 'light', false); };
    if (mqDark.addEventListener) mqDark.addEventListener('change', onSchemeChange);
  }

  /* ── 移动导航 ── */
  var menuToggle = document.getElementById('menu-toggle');
  var navLinks = document.getElementById('nav-links');
  function setMenu(open) {
    if (!menuToggle || !navLinks) return;
    navLinks.classList.toggle('is-open', open);
    menuToggle.setAttribute('aria-expanded', open ? 'true' : 'false');
    menuToggle.setAttribute('aria-label', open ? '关闭导航菜单' : '打开导航菜单');
  }
  if (menuToggle && navLinks) {
    menuToggle.addEventListener('click', function (e) {
      e.stopPropagation();
      setMenu(!navLinks.classList.contains('is-open'));
    });
    navLinks.querySelectorAll('a').forEach(function (a) { a.addEventListener('click', function () { setMenu(false); }); });
    document.addEventListener('click', function (e) {
      if (navLinks.classList.contains('is-open') && !navLinks.contains(e.target) && !menuToggle.contains(e.target) && !e.target.closest('.nav-actions')) setMenu(false);
    });
    document.addEventListener('keydown', function (e) { if (e.key === 'Escape') setMenu(false); });
    window.addEventListener('resize', function () { if (window.innerWidth > 980) setMenu(false); });
  }

  /* ── 滚动出现 ── */
  var revealEls = Array.prototype.slice.call(document.querySelectorAll('[data-reveal]'));
  if (revealEls.length && 'IntersectionObserver' in window && !reduceMotion.matches) {
    doc.classList.add('reveal-ready');
    var revealIO = new IntersectionObserver(function (entries, observer) {
      entries.forEach(function (entry) {
        if (entry.isIntersecting) {
          entry.target.classList.add('is-in');
          observer.unobserve(entry.target);
        }
      });
    }, { rootMargin: '0px 0px -7% 0px', threshold: 0.08 });
    revealEls.forEach(function (el) { revealIO.observe(el); });
    // 首屏元素在下一帧就出现，避免等待
    requestAnimationFrame(function () { revealEls.forEach(function (el) { if (el.getBoundingClientRect().top < window.innerHeight * 0.95) el.classList.add('is-in'); }); });
  }

  /* ── 液态玻璃：Hyalite（MIT） ── */
  var liquidOpts = {
    nav: { bevel: 18, thickness: 25, blur: 2.6, dispersion: 1.0, shade: 0.28, rim: 1.2, edge: 0.24, edgeW: 6, sat: 0.9, materialize: 360 },
    card: { bevel: 26, thickness: 34, blur: 2.4, dispersion: 1.15, shade: 0.32, rim: 1.3, edge: 0.26, edgeW: 7, sat: 0.9, materialize: 460 },
    tile: { bevel: 22, thickness: 30, blur: 2.3, dispersion: 1.0, shade: 0.30, rim: 1.25, edge: 0.24, edgeW: 6, sat: 0.9, materialize: 420 },
    panel: { bevel: 30, thickness: 40, blur: 2.6, dispersion: 1.1, shade: 0.32, rim: 1.3, edge: 0.27, edgeW: 8, sat: 0.9, materialize: 500 },
    chip: { bevel: 13, thickness: 18, blur: 2.1, dispersion: 0.85, shade: 0.24, rim: 1.1, edge: 0.22, edgeW: 5, sat: 0.92, materialize: 300 },
    button: { bevel: 14, thickness: 22, blur: 2.4, dispersion: 0.95, shade: 0.26, rim: 1.15, edge: 0.22, edgeW: 5, sat: 0.92, materialize: 300 },
    code: { bevel: 22, thickness: 28, blur: 2.0, dispersion: 0.9, shade: 0.26, rim: 1.15, edge: 0.22, edgeW: 6, sat: 0.94, materialize: 380 }
  };
  var liquidReady = false;
  function setupLiquid() {
    if (liquidReady || !window.Hyalite) return;
    liquidReady = true;
    var Hyalite = window.Hyalite;
    var supported = false;
    try { supported = typeof Hyalite.supported === 'function' ? Hyalite.supported() : true; } catch (e) { supported = false; }
    if (!supported) return;
    var attached = typeof WeakSet === 'function' ? new WeakSet() : null;
    var planted = [];
    function attach(el) {
      if (!el || !el.classList.contains('js-liquid')) return;
      if (attached ? attached.has(el) : el.dataset.liquidOn === '1') return;
      if (attached) attached.add(el); else el.dataset.liquidOn = '1';
      var opt = Object.assign({}, liquidOpts[el.dataset.liquid] || liquidOpts.card);
      if (reduceMotion.matches) opt.materialize = 0;
      try { Hyalite.attach(el, opt); planted.push(el); } catch (e) { /* CSS 回退仍然可用 */ }
    }
    var immediate = Array.prototype.slice.call(document.querySelectorAll('.site-header .js-liquid, .hero .js-liquid'));
    immediate.forEach(attach);
    var later = Array.prototype.slice.call(document.querySelectorAll('.js-liquid')).filter(function (el) { return immediate.indexOf(el) === -1; });
    var wide = window.matchMedia ? window.matchMedia('(min-width: 860px)') : { matches: true };
    var observed = false;
    function watchLater() {
      if (observed || !wide.matches) return;
      observed = true;
      if ('IntersectionObserver' in window) {
        var io = new IntersectionObserver(function (entries) {
          entries.forEach(function (entry) {
            if (entry.isIntersecting) { attach(entry.target); io.unobserve(entry.target); }
          });
        }, { rootMargin: '520px 0px 520px 0px' });
        later.forEach(function (el) { io.observe(el); });
      } else {
        later.forEach(attach);
      }
    }
    watchLater();
    if (wide.addEventListener) wide.addEventListener('change', function (e) { if (e.matches) watchLater(); });
    // 如果用户从桌面拖窄窗口，已挂载的玻璃保持不动，仅停止继续挂载更多元素。
  }
  function scheduleLiquid() {
    if (document.readyState === 'complete') {
      if (document.fonts && document.fonts.ready) document.fonts.ready.then(setupLiquid, setupLiquid); else setupLiquid();
    }
  }
  if (document.readyState === 'complete') scheduleLiquid(); else window.addEventListener('load', scheduleLiquid, { once: true });

  /* ── 截图灯箱 ── */
  var lightbox = document.getElementById('lightbox');
  var lightboxImg = document.getElementById('lightbox-img');
  var lightboxTitle = document.getElementById('lightbox-title');
  var lightboxDesc = document.getElementById('lightbox-desc');
  var lightboxCount = document.getElementById('lightbox-count');
  var lbClose = document.getElementById('lightbox-close');
  var lbPrev = document.getElementById('lightbox-prev');
  var lbNext = document.getElementById('lightbox-next');
  var lbTriggers = Array.prototype.slice.call(document.querySelectorAll('[data-lightbox]'));
  var lbIndex = 0;
  function showLightbox(index) {
    if (!lightbox || !lbTriggers.length) return;
    lbIndex = (index + lbTriggers.length) % lbTriggers.length;
    var t = lbTriggers[lbIndex];
    lightboxImg.src = t.dataset.lightbox;
    lightboxImg.alt = t.dataset.title ? (t.dataset.title + '：' + (t.dataset.desc || '')) : (t.getAttribute('aria-label') || '界面截图');
    lightboxTitle.textContent = t.dataset.title || '界面预览';
    lightboxDesc.textContent = t.dataset.desc || '';
    lightboxCount.textContent = (lbIndex + 1) + ' / ' + lbTriggers.length;
    if (typeof lightbox.showModal === 'function') { if (!lightbox.open) lightbox.showModal(); } else { lightbox.setAttribute('open', ''); }
    document.body.classList.add('modal-open');
    var body = lightbox.querySelector('.lightbox-body'); if (body) body.scrollTop = 0;
  }
  function closeLightbox() {
    if (!lightbox) return;
    if (typeof lightbox.close === 'function' && lightbox.open) lightbox.close();
    else { lightbox.removeAttribute('open'); document.body.classList.remove('modal-open'); }
  }
  if (lightbox && lbTriggers.length) {
    lbTriggers.forEach(function (t, i) { t.addEventListener('click', function () { showLightbox(i); }); });
    lbClose.addEventListener('click', closeLightbox);
    lbPrev.addEventListener('click', function () { showLightbox(lbIndex - 1); });
    lbNext.addEventListener('click', function () { showLightbox(lbIndex + 1); });
    lightbox.addEventListener('click', function (e) { if (e.target === lightbox) closeLightbox(); });
    lightbox.addEventListener('close', function () { document.body.classList.remove('modal-open'); lightboxImg.removeAttribute('src'); });
    document.addEventListener('keydown', function (e) {
      if (!lightbox.open) return;
      if (e.key === 'ArrowLeft') { e.preventDefault(); showLightbox(lbIndex - 1); }
      if (e.key === 'ArrowRight') { e.preventDefault(); showLightbox(lbIndex + 1); }
    });
  }

  /* ── 复制提取码 ── */
  var toast = document.getElementById('toast');
  var toastTimer = null;
  function showToast(message) {
    if (!toast) return;
    toast.textContent = message;
    toast.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { toast.classList.remove('show'); }, 2200);
  }
  function copyText(text) {
    if (navigator.clipboard && navigator.clipboard.writeText) {
      return navigator.clipboard.writeText(text).then(function () { return true; }).catch(function () { return fallbackCopy(text); });
    }
    return Promise.resolve(fallbackCopy(text));
  }
  function fallbackCopy(text) {
    try {
      var ta = document.createElement('textarea');
      ta.value = text; ta.setAttribute('readonly', ''); ta.style.position = 'fixed'; ta.style.opacity = '0'; ta.style.left = '-9999px';
      document.body.appendChild(ta); ta.focus(); ta.select();
      var ok = document.execCommand('copy'); ta.remove(); return ok;
    } catch (e) { return false; }
  }
  var copyBtn = document.getElementById('copy-code');
  if (copyBtn) {
    var copyLabel = copyBtn.querySelector('span');
    copyBtn.addEventListener('click', function () {
      var code = copyBtn.dataset.copy || '368r';
      copyText(code).then(function (ok) {
        copyBtn.classList.add('copied');
        if (copyLabel) copyLabel.textContent = '已复制';
        copyBtn.setAttribute('aria-label', '已复制蓝奏提取码 ' + code);
        showToast(ok ? '提取码 368r 已复制' : '提取码：368r');
        setTimeout(function () {
          copyBtn.classList.remove('copied');
          if (copyLabel) copyLabel.textContent = '复制提取码';
          copyBtn.setAttribute('aria-label', '复制蓝奏提取码 368r');
        }, 2000);
      });
    });
  }

  /* ── 宣传片 ── */
  var video = document.getElementById('promo-video');
  var videoWrap = document.getElementById('video-wrap');
  var playPromo = document.getElementById('play-promo');
  if (video && videoWrap && playPromo) {
    function startPromo() {
      videoWrap.classList.add('is-playing');
      var attempt = video.play();
      if (attempt && typeof attempt.catch === 'function') attempt.catch(function () { videoWrap.classList.remove('is-playing'); });
    }
    playPromo.addEventListener('click', startPromo);
    video.addEventListener('play', function () { videoWrap.classList.add('is-playing'); });
    video.addEventListener('ended', function () { videoWrap.classList.remove('is-playing'); });
    video.addEventListener('error', function () { videoWrap.classList.remove('is-playing'); });
  }

})();
