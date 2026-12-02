/* 知茶智坊 · 网页版外壳 —— 页面栈、导航栏、底部页签、浏览器返回键、屏幕尺寸 */
(function () {
  'use strict';
  var MP = window.MP;
  var R = MP.router = { stack: [], tabs: {}, depth: 0, ignorePop: 0, afterPop: null };
  var els = {};
  var STUB = 'H5 版本测试，该功能未开放';

  function app() { return MP.json.app || {}; }
  function tabRoutes() { var tb = app().tabBar; return tb && tb.list ? tb.list.map(function (t) { return t.pagePath; }) : []; }
  function isTab(route) { return tabRoutes().indexOf(route) >= 0; }
  function exists(route) { return (app().pages || []).indexOf(route) >= 0; }
  function top() { return R.stack[R.stack.length - 1]; }
  R.isTab = isTab;
  R.top = top;

  MP.parseURL = function (url, base) {
    url = String(url || '');
    var q = url.indexOf('?'), path = q >= 0 ? url.slice(0, q) : url, query = {};
    if (q >= 0) url.slice(q + 1).split('&').forEach(function (kv) {
      if (!kv) return;
      var i = kv.indexOf('=');
      query[i >= 0 ? kv.slice(0, i) : kv] = i >= 0 ? kv.slice(i + 1) : '';
    });
    var route = path.charAt(0) === '/' ? path.slice(1) : MP.resolve(base || '', path);
    return { route: route, query: query };
  };

  /* ---------- 导航栏 ---------- */
  R.buildChrome = function () {
    els.screen = document.getElementById('mp-screen');
    els.nav = document.getElementById('mp-nav');
    els.pages = document.getElementById('mp-pages');
    els.title = els.nav.querySelector('.mp-nav-title');
    els.back = els.nav.querySelector('.mp-nav-back');
    els.home = els.nav.querySelector('.mp-nav-home');
    els.back.addEventListener('click', function () { R.navigateBack(1); });
    els.home.addEventListener('click', function () { R.reLaunch('/' + (app().pages || [])[0]); });
    els.nav.querySelectorAll('.mp-capsule button').forEach(function (b) {
      b.addEventListener('click', function () { MP.ui.toast({ title: STUB, icon: 'none' }); });
    });
  };
  function navConfig(page) {
    var cfg = Object.assign({}, app().window || {}, MP.json[page.route] || {});
    if (page.__title != null) cfg.navigationBarTitleText = page.__title;
    if (page.__navColor) Object.assign(cfg, page.__navColor);
    return cfg;
  }
  R.updateNav = function (page) {
    page = page || top();
    if (!page) return;
    var cfg = navConfig(page);
    els.title.textContent = cfg.navigationBarTitleText || '';
    els.screen.style.setProperty('--mp-nav-bg', cfg.navigationBarBackgroundColor || '#ffffff');
    els.screen.setAttribute('data-nav-text', cfg.navigationBarTextStyle === 'white' ? 'white' : 'black');
    els.pages.style.background = cfg.backgroundColor || '#ffffff';
    var back = R.stack.length > 1;
    els.back.hidden = !back;
    els.home.hidden = back || isTab(page.route);
  };

  /* ---------- 页面生命周期 ---------- */
  function attachTabBar(page) {
    var tb = app().tabBar;
    if (!tb || !tb.custom || MP.wxml['custom-tab-bar/index'] == null) return;
    var v = { id: 'tabbar', tag: 'custom-tab-bar', props: {}, events: null, children: [], owner: page, prefix: '', comp: 'custom-tab-bar/index' };
    var el = MP.safe(function () { return MP.createComponentNode(v); }, '底部页签');
    if (el) { page.__host.appendChild(el); page.__tabBar = v.inst; page.__tabVnode = v; }
  }
  function show(page) {
    page.__host.hidden = false;
    page.__visible = true;
    R.updateNav(page);
    MP.callPage(page, 'onShow');
    MP.pageLifetime(page, 'show');
  }
  function hide(page) {
    if (!page.__visible) return;
    page.__visible = false;
    MP.callPage(page, 'onHide');
    MP.pageLifetime(page, 'hide');
    page.__host.hidden = true;
  }
  function launch(route, query) {
    var host = document.createElement('div');
    host.className = 'mp-page-host';
    els.pages.appendChild(host);
    var page;
    try { page = MP.createPage(route, query, host); }
    catch (e) { host.remove(); MP.report(e, '打开页面 ' + route); MP.ui.toast({ title: '页面暂时打不开', icon: 'none' }); return null; }
    R.stack.push(page);
    if (isTab(route)) { R.tabs[route] = page; attachTabBar(page); }
    page.__mounted = true;
    MP.safe(function () { page.__render(); }, '渲染 ' + route);
    MP.callPage(page, 'onLoad', query || {});
    show(page);
    setTimeout(function () { if (!page.__destroyed) MP.callPage(page, 'onReady'); }, 0);
    return page;
  }
  function close(page) { if (isTab(page.route)) hide(page); else MP.unloadPage(page); }

  /* ---------- 浏览器历史：让手机上的返回手势等同于左上角返回 ---------- */
  function hashOf(t) {
    var qs = Object.keys(t.query || {}).map(function (k) { return k + '=' + t.query[k]; }).join('&');
    return '#/' + t.route + (qs ? '?' + qs : '');
  }
  function pushHistory(t) { R.depth++; history.pushState({ mp: R.depth }, '', hashOf(t)); }
  function replaceHistory(t) { history.replaceState({ mp: R.depth }, '', hashOf(t)); }
  function popHistory(n) {
    n = Math.min(n, R.depth);
    if (n <= 0) return;
    R.depth -= n;
    R.ignorePop++;
    history.go(-n);
  }
  function resetHistory(t) {
    if (R.depth > 0) {
      var n = R.depth;
      R.depth = 0;
      R.ignorePop++;
      R.afterPop = function () { replaceHistory(t); };
      history.go(-n);
    } else replaceHistory(t);
  }
  window.addEventListener('popstate', function () {
    if (R.ignorePop > 0) {
      R.ignorePop--;
      var f = R.afterPop;
      R.afterPop = null;
      if (f) f();
      return;
    }
    if (R.stack.length > 1) { R.depth = Math.max(0, R.depth - 1); R.navigateBack(1, true); }
  });

  /* ---------- 跳转 ---------- */
  function ok(name) { return { ok: true, errMsg: name + ':ok' }; }
  function fail(msg) { return { ok: false, errMsg: msg }; }
  R.navigateTo = function (url) {
    var cur = top(), t = MP.parseURL(url, cur ? cur.route : '');
    if (!exists(t.route)) return fail('navigateTo:fail page "' + t.route + '" is not found');
    if (isTab(t.route)) return fail('navigateTo:fail can not navigateTo a tabbar page');
    if (R.stack.length >= 10) return fail('navigateTo:fail webview count limit exceed');
    if (cur) hide(cur);
    if (!launch(t.route, t.query)) { if (cur) show(cur); return fail('navigateTo:fail'); }
    pushHistory(t);
    return ok('navigateTo');
  };
  R.navigateBack = function (delta, fromBrowser) {
    if (R.stack.length <= 1) return fail('navigateBack:fail cannot navigate back at first page.');
    var n = Math.min(Math.max(1, Number(delta) || 1), R.stack.length - 1);
    for (var i = 0; i < n; i++) close(R.stack.pop());
    show(top());
    if (!fromBrowser) popHistory(n);
    return ok('navigateBack');
  };
  R.redirectTo = function (url) {
    var cur = top(), t = MP.parseURL(url, cur ? cur.route : '');
    if (!exists(t.route)) return fail('redirectTo:fail page "' + t.route + '" is not found');
    if (isTab(t.route)) return fail('redirectTo:fail can not redirectTo a tabbar page');
    if (cur) close(R.stack.pop());
    launch(t.route, t.query);
    replaceHistory(t);
    return ok('redirectTo');
  };
  R.switchTab = function (url) {
    var t = MP.parseURL(url, '');
    if (!isTab(t.route)) return fail('switchTab:fail can not switch to no-tabBar page');
    while (R.stack.length && !isTab(top().route)) MP.unloadPage(R.stack.pop());
    var base = R.stack.pop() || null;
    if (base && base.route !== t.route) hide(base);
    R.stack = [];
    var page = R.tabs[t.route];
    if (page && !page.__destroyed) {
      R.stack.push(page);
      if (!page.__visible) show(page); else R.updateNav(page);
    } else launch(t.route, {});
    resetHistory(t);
    return ok('switchTab');
  };
  R.reLaunch = function (url) {
    var cur = top(), t = MP.parseURL(url, cur ? cur.route : '');
    if (!exists(t.route)) return fail('reLaunch:fail page "' + t.route + '" is not found');
    R.stack.slice().reverse().forEach(function (p) { if (!isTab(p.route)) MP.unloadPage(p); });
    Object.keys(R.tabs).forEach(function (k) { MP.unloadPage(R.tabs[k]); });
    R.tabs = {};
    R.stack = [];
    launch(t.route, t.query);
    resetHistory(t);
    return ok('reLaunch');
  };
  R.start = function () {
    var first = (app().pages || [])[0], t = { route: first, query: {} };
    var m = /^#\/(.+)$/.exec(location.hash);
    if (m) { var h = MP.parseURL('/' + m[1], ''); if (exists(h.route)) t = h; }
    launch(t.route, t.query);
    replaceHistory(t);
    return t;
  };

  /* ---------- 屏幕尺寸：rpx、vh、vw 都按手机屏幕算 ---------- */
  R.layout = function () {
    var desktop = window.innerWidth >= 900;
    document.documentElement.classList.toggle('mp-desktop', desktop);
    var device = document.getElementById('mp-device');
    var scale = 1;
    if (desktop && device) {
      var h = device.offsetHeight || 868;
      scale = Math.min(1, (window.innerHeight - 32) / h);
      device.style.transform = scale < 1 ? 'scale(' + scale.toFixed(4) + ')' : '';
      device.parentNode.style.height = scale < 1 ? Math.ceil(h * scale) + 'px' : '';
    } else if (device) { device.style.transform = ''; device.parentNode.style.height = ''; }
    MP.scale = scale;
    var w = els.pages.clientWidth || 390, ph = els.pages.clientHeight || 750;
    els.screen.style.setProperty('--rpx', (w / 750) + 'px');
    els.screen.style.setProperty('--mp-vw', (w / 100) + 'px');
    els.screen.style.setProperty('--mp-vh', (ph / 100) + 'px');
  };
})();
