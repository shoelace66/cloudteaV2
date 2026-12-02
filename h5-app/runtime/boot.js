/* 知茶智坊 · 网页版外壳 —— 启动：自动登录演示顾客账号，运行小程序 App()，打开首页 */
(function () {
  'use strict';
  var MP = window.MP;
  var DEMO = /* __DEMO_CONFIG__ */ null;

  function ensureDemoSession() {
    var s = wx.getStorageSync('cloudtea-session');
    if (s && Date.parse(s.expiresAt) > Date.now() + 120000) return Promise.resolve();
    if (!DEMO) return Promise.resolve();
    return fetch(MP.apiURL('/api/v1/public/customer-login'), {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify(DEMO)
    }).then(function (r) { return r.ok ? r.json() : null; }).then(function (session) {
      if (session && session.accessToken) wx.setStorageSync('cloudtea-session', session);
    }).catch(function (e) { MP.report(e, '演示账号自动登录'); });
  }

  function start() {
    MP.router.buildChrome();
    MP.router.layout();
    window.addEventListener('resize', function () { MP.router.layout(); });
    MP.injectStyle('mp-app', MP.transformCSS(MP.loadWXSS('app.wxss'), {}));
    ensureDemoSession().then(function () {
      MP.require('app.js');
      MP.app = MP.appDef || {};
      MP.app.globalData = MP.app.globalData || {};
      var first = (MP.json.app.pages || [])[0];
      MP.safe(function () { if (MP.app.onLaunch) MP.app.onLaunch.call(MP.app, { path: first, query: {}, scene: 1001 }); }, 'App.onLaunch');
      MP.safe(function () { if (MP.app.onShow) MP.app.onShow.call(MP.app, { path: first, query: {}, scene: 1001 }); }, 'App.onShow');
      MP.router.start();
      document.documentElement.classList.add('mp-ready');
      if (MP.debug && /[?&]smoke=1/.test(location.search)) setTimeout(smoke, 2500);
      document.addEventListener('visibilitychange', function () {
        var fn = document.hidden ? MP.app.onHide : MP.app.onShow;
        if (fn) MP.safe(function () { fn.call(MP.app, {}); }, 'App 前后台切换');
      });
    });
  }
  // 本地自测：把每个页面都打开一遍，脚本报错会记在调试信息里
  function smoke() {
    var pages = MP.json.app.pages || [], i = 0;
    MP.warn('自测开始，共 ' + pages.length + ' 个页面');
    (function next() {
      if (i >= pages.length) { wx.switchTab({ url: '/' + pages[0] }); MP.warn('自测结束'); return; }
      var route = pages[i++];
      if (MP.router.isTab(route)) wx.switchTab({ url: '/' + route });
      else { if (MP.router.stack.length > 1) wx.navigateBack({ delta: 9 }); wx.navigateTo({ url: '/' + route }); }
      setTimeout(next, 2200);
    })();
  }
  window.addEventListener('error', function (e) { MP.report(e.error || e.message, '页面脚本'); });
  window.addEventListener('unhandledrejection', function (e) {
    var r = e.reason;
    if (r && r.errMsg && /:fail/.test(r.errMsg)) return;
    MP.report(r && (r.stack || r.message) || r, '未处理的异步错误');
  });
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start();
})();
