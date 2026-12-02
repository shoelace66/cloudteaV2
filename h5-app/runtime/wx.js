/* 知茶智坊 · 网页版外壳 —— wx.* 接口的网页实现
   网页做不到的微信能力（微信登录、分享、地图导航等）统一提示「H5 版本测试，该功能未开放」。 */
(function () {
  'use strict';
  var MP = window.MP;
  var wx = window.wx = {};
  var STUB = 'H5 版本测试，该功能未开放';
  var R = function () { return MP.router; };

  // 回调和 Promise 两种写法都支持
  function api(name, impl) {
    wx[name] = function (opts) {
      opts = opts || {};
      var hasCb = typeof opts.success === 'function' || typeof opts.fail === 'function' || typeof opts.complete === 'function';
      var p = new Promise(function (resolve) { resolve(impl(opts)); }).then(function (res) {
        res = Object.assign({ errMsg: name + ':ok' }, res || {});
        if (opts.success) MP.safe(function () { opts.success(res); }, name + ' success');
        if (opts.complete) MP.safe(function () { opts.complete(res); }, name + ' complete');
        return res;
      }, function (err) {
        var e = typeof err === 'string' ? { errMsg: name + ':fail ' + err } : Object.assign({ errMsg: name + ':fail' }, err || {});
        if (opts.fail) MP.safe(function () { opts.fail(e); }, name + ' fail');
        if (opts.complete) MP.safe(function () { opts.complete(e); }, name + ' complete');
        throw e;
      });
      if (hasCb) { p.catch(function () {}); return undefined; }
      return p;
    };
  }
  function stub(name, silent) {
    api(name, function () {
      if (!silent) MP.ui.toast({ title: STUB, icon: 'none' });
      return Promise.reject({ errMsg: name + ':fail ' + STUB, message: STUB });
    });
  }
  function noop(name) { api(name, function () { return {}; }); }

  /* ---------- 跳转 ---------- */
  ['navigateTo', 'redirectTo', 'switchTab', 'reLaunch'].forEach(function (name) {
    api(name, function (o) { var r = R()[name](o.url); if (!r.ok) throw { errMsg: r.errMsg }; return { errMsg: r.errMsg }; });
  });
  api('navigateBack', function (o) { var r = R().navigateBack(o.delta || 1); if (!r.ok) throw { errMsg: r.errMsg }; return {}; });

  /* ---------- 界面 ---------- */
  api('showToast', function (o) { MP.ui.toast(o); return {}; });
  api('hideToast', function () { MP.ui.hideToast(); return {}; });
  api('showLoading', function (o) { MP.ui.loading(o); return {}; });
  api('hideLoading', function () { MP.ui.hideToast(); return {}; });
  api('showModal', function (o) { return MP.ui.modal(o); });
  api('showActionSheet', function (o) {
    return MP.ui.actionSheet(o).then(function (index) {
      if (index < 0) throw { errMsg: 'showActionSheet:fail cancel' };
      return { tapIndex: index };
    });
  });
  api('previewImage', function (o) { MP.ui.previewImage(o.urls || [], o.current); return {}; });
  api('setNavigationBarTitle', function (o) { var p = R().top(); if (p) { p.__title = o.title || ''; R().updateNav(p); } return {}; });
  api('setNavigationBarColor', function (o) {
    var p = R().top();
    if (p) { p.__navColor = { navigationBarBackgroundColor: o.backgroundColor, navigationBarTextStyle: o.frontColor === '#ffffff' ? 'white' : 'black' }; R().updateNav(p); }
    return {};
  });
  ['showNavigationBarLoading', 'hideNavigationBarLoading', 'stopPullDownRefresh', 'hideHomeButton', 'showShareMenu', 'hideShareMenu',
    'updateShareMenu', 'setTabBarBadge', 'removeTabBarBadge', 'showTabBarRedDot', 'hideTabBarRedDot', 'reportAnalytics', 'setKeepScreenOn',
    'setEnableDebug', 'hideKeyboard'].forEach(noop);
  api('startPullDownRefresh', function () {
    var p = R().top();
    if (p) MP.callPage(p, 'onPullDownRefresh');
    return {};
  });
  api('pageScrollTo', function (o) {
    var p = R().top();
    if (!p) return {};
    var top = Number(o.scrollTop) || 0;
    if (o.selector) {
      var t = MP.queryAll(p, o.selector, false)[0];
      if (t) top = p.__host.scrollTop + (t.getBoundingClientRect().top - p.__host.getBoundingClientRect().top) / (MP.scale || 1) + (Number(o.offsetTop) || 0);
    }
    p.__host.scrollTo({ top: top, behavior: o.duration === 0 ? 'auto' : 'smooth' });
    return {};
  });
  wx.nextTick = function (cb) { setTimeout(function () { MP.safe(cb, 'nextTick'); }, 0); };
  api('vibrateShort', function () { if (navigator.vibrate) navigator.vibrate(15); return {}; });
  api('vibrateLong', function () { if (navigator.vibrate) navigator.vibrate(400); return {}; });
  api('setClipboardData', function (o) {
    var text = String(o.data == null ? '' : o.data);
    var done = function () { MP.ui.toast({ title: '内容已复制', icon: 'none' }); return {}; };
    if (navigator.clipboard && window.isSecureContext) return navigator.clipboard.writeText(text).then(done);
    var ta = document.createElement('textarea');
    ta.value = text;
    document.body.appendChild(ta);
    ta.select();
    try { document.execCommand('copy'); } finally { ta.remove(); }
    return done();
  });
  api('getClipboardData', function () { return navigator.clipboard ? navigator.clipboard.readText().then(function (data) { return { data: data }; }) : { data: '' }; });

  /* ---------- 本地存储（存在浏览器里，键名前加 mp:） ---------- */
  var KEY = function (k) { return 'mp:' + k; };
  wx.setStorageSync = function (k, v) { try { localStorage.setItem(KEY(k), JSON.stringify(v === undefined ? null : v)); } catch (e) { MP.report(e, 'setStorageSync'); } };
  wx.getStorageSync = function (k) {
    var raw = localStorage.getItem(KEY(k));
    if (raw == null) return '';
    try { var v = JSON.parse(raw); return v === null ? '' : v; } catch (e) { return ''; }
  };
  wx.removeStorageSync = function (k) { localStorage.removeItem(KEY(k)); };
  wx.clearStorageSync = function () { Object.keys(localStorage).forEach(function (k) { if (k.indexOf('mp:') === 0) localStorage.removeItem(k); }); };
  wx.getStorageInfoSync = function () { return { keys: Object.keys(localStorage).filter(function (k) { return k.indexOf('mp:') === 0; }).map(function (k) { return k.slice(3); }), currentSize: 0, limitSize: 10240 }; };
  api('setStorage', function (o) { wx.setStorageSync(o.key, o.data); return {}; });
  api('getStorage', function (o) { if (localStorage.getItem(KEY(o.key)) == null) throw { errMsg: 'getStorage:fail data not found' }; return { data: wx.getStorageSync(o.key) }; });
  api('removeStorage', function (o) { wx.removeStorageSync(o.key); return {}; });
  api('clearStorage', function () { wx.clearStorageSync(); return {}; });

  /* ---------- 设备信息 ---------- */
  function windowInfo() {
    var pages = document.getElementById('mp-pages'), w = pages ? pages.clientWidth : window.innerWidth, h = pages ? pages.clientHeight : window.innerHeight;
    return { pixelRatio: window.devicePixelRatio || 2, screenWidth: w, screenHeight: h + 88, windowWidth: w, windowHeight: h, statusBarHeight: 0, screenTop: 88, safeArea: { left: 0, right: w, top: 0, bottom: h, width: w, height: h } };
  }
  wx.getWindowInfo = windowInfo;
  wx.getDeviceInfo = function () { return { platform: /Android/i.test(navigator.userAgent) ? 'android' : /iPhone|iPad/i.test(navigator.userAgent) ? 'ios' : 'windows', brand: 'h5', model: 'H5', system: navigator.platform || 'web', benchmarkLevel: 1 }; };
  wx.getAppBaseInfo = function () { return { SDKVersion: '3.0.0', version: '8.0.0', language: 'zh_CN', theme: 'light', enableDebug: false }; };
  wx.getSystemSetting = function () { return { bluetoothEnabled: false, locationEnabled: false, wifiEnabled: true, deviceOrientation: 'portrait' }; };
  wx.getSystemInfoSync = function () { return Object.assign({ SDKVersion: '3.0.0', version: '8.0.0', language: 'zh_CN', theme: 'light' }, windowInfo(), wx.getDeviceInfo()); };
  api('getSystemInfo', function () { return wx.getSystemInfoSync(); });
  wx.getAccountInfoSync = function () { return { miniProgram: { appId: 'h5-demo', envVersion: 'develop', version: '' } }; };
  wx.getLaunchOptionsSync = function () { return { path: (MP.router.stack[0] || {}).route || '', query: {}, scene: 1001, referrerInfo: {} }; };
  wx.getEnterOptionsSync = wx.getLaunchOptionsSync;
  wx.getMenuButtonBoundingClientRect = function () { var w = windowInfo().windowWidth; return { width: 87, height: 32, top: 6, right: w - 7, bottom: 38, left: w - 94 }; };
  wx.canIUse = function () { return true; };
  api('getNetworkType', function () { return { networkType: 'wifi' }; });
  ['onKeyboardHeightChange', 'offKeyboardHeightChange', 'onNetworkStatusChange', 'offNetworkStatusChange', 'onMemoryWarning', 'onThemeChange',
    'offThemeChange', 'onWindowResize', 'offWindowResize', 'onAppShow', 'offAppShow', 'onAppHide', 'offAppHide', 'onError', 'offError',
    'onUnhandledRejection', 'onPageNotFound'].forEach(function (n) { wx[n] = function () {}; });
  wx.getUpdateManager = function () { return { onCheckForUpdate: function () {}, onUpdateReady: function () {}, onUpdateFailed: function () {}, applyUpdate: function () {} }; };
  wx.createSelectorQuery = function () { return MP.selectorQuery(MP.router.top()); };
  wx.createIntersectionObserver = function (component, options) { return MP.intersectionObserver(component || MP.router.top(), options); };

  /* ---------- 网络：请求都走同源的 /api，和小程序用同一套后端接口 ---------- */
  MP.apiURL = function (url) {
    url = String(url || '');
    var m = /^https?:\/\/[^/]+(\/api\/.*)$/i.exec(url);
    return m ? m[1] : url;
  };
  function toQuery(data) {
    if (!data || typeof data !== 'object') return '';
    return Object.keys(data).map(function (k) { return encodeURIComponent(k) + '=' + encodeURIComponent(data[k] == null ? '' : data[k]); }).join('&');
  }
  function send(url, method, data, header, timeout) {
    method = String(method || 'GET').toUpperCase();
    var headers = Object.assign({}, header || {});
    delete headers['X-WX-SERVICE'];
    var body;
    if (method === 'GET' || method === 'HEAD') {
      var qs = toQuery(data);
      if (qs) url += (url.indexOf('?') >= 0 ? '&' : '?') + qs;
    } else if (data !== undefined && data !== null) {
      if (data instanceof ArrayBuffer || ArrayBuffer.isView(data) || typeof data === 'string') body = data;
      else body = JSON.stringify(data);
    }
    var controller = new AbortController(), timer = setTimeout(function () { controller.abort(); }, timeout || 60000);
    return fetch(MP.apiURL(url), { method: method, headers: headers, body: body, signal: controller.signal, credentials: 'omit' }).then(function (r) {
      return r.text().then(function (text) {
        var parsed = text;
        try { parsed = text ? JSON.parse(text) : ''; } catch (e) { parsed = text; }
        var h = {};
        r.headers.forEach(function (v, k) { h[k] = v; });
        return { statusCode: r.status, data: parsed, header: h };
      });
    }, function (e) {
      throw { errMsg: e && e.name === 'AbortError' ? 'request:fail timeout' : 'request:fail ' + ((e && e.message) || 'network error') };
    }).finally(function () { clearTimeout(timer); });
  }
  wx.cloud = {
    init: function () {},
    callContainer: function (o) {
      o = o || {};
      var p = send(o.path, o.method, o.data, o.header, o.timeout);
      if (o.success || o.fail || o.complete) {
        p.then(function (r) { if (o.success) o.success(r); if (o.complete) o.complete(r); }, function (e) { if (o.fail) o.fail(e); if (o.complete) o.complete(e); });
        return undefined;
      }
      return p;
    }
  };
  wx.request = function (o) {
    o = o || {};
    var aborted = false;
    send(o.url, o.method, o.data, o.header, o.timeout).then(function (r) {
      if (aborted) return;
      if (o.dataType !== 'json' && o.responseType === 'text' && typeof r.data !== 'string') r.data = JSON.stringify(r.data);
      r.errMsg = 'request:ok';
      if (o.success) MP.safe(function () { o.success(r); }, 'request success');
      if (o.complete) MP.safe(function () { o.complete(r); }, 'request complete');
    }, function (e) {
      if (aborted) return;
      if (o.fail) MP.safe(function () { o.fail(e); }, 'request fail');
      if (o.complete) MP.safe(function () { o.complete(e); }, 'request complete');
    });
    return { abort: function () { aborted = true; }, onHeadersReceived: function () {}, offHeadersReceived: function () {} };
  };
  wx.uploadFile = function (o) {
    o = o || {};
    var form = new FormData();
    Object.keys(o.formData || {}).forEach(function (k) { form.append(k, o.formData[k]); });
    MP.readBlob(o.filePath).then(function (blob) {
      form.append(o.name || 'file', blob, 'upload.' + MP.extOf(o.filePath));
      return fetch(MP.apiURL(o.url), { method: 'POST', headers: Object.assign({}, o.header || {}), body: form });
    }).then(function (r) { return r.text().then(function (t) { return { statusCode: r.status, data: t, errMsg: 'uploadFile:ok' }; }); })
      .then(function (r) { if (o.success) o.success(r); if (o.complete) o.complete(r); }, function (e) {
        var err = { errMsg: 'uploadFile:fail ' + ((e && e.message) || '') };
        if (o.fail) o.fail(err);
        if (o.complete) o.complete(err);
      });
    return { abort: function () {}, onProgressUpdate: function () {} };
  };

  /* ---------- 文件：选图、读文件 ---------- */
  MP.files = new Map();
  MP.extOf = function (path) { var m = /\.([a-z0-9]+)$/i.exec(String(path || '')); return m ? m[1].toLowerCase() : 'bin'; };
  MP.tempPath = function (blob, ext) {
    var path = URL.createObjectURL(blob) + '#tmp.' + ext;
    MP.files.set(path, blob);
    return path;
  };
  MP.readBlob = function (path) {
    if (MP.files.has(path)) return Promise.resolve(MP.files.get(path));
    return fetch(MP.assetURL(path)).then(function (r) { if (!r.ok) throw new Error('读取失败'); return r.blob(); });
  };
  function compress(file) {
    var isJpgOrPng = /^image\/(jpeg|png)$/i.test(file.type);
    if (isJpgOrPng && file.size < 1200 * 1024) {
      var rawExt = MP.extOf(file.name);
      return Promise.resolve({ blob: file, ext: rawExt === 'jpeg' ? 'jpg' : (rawExt === 'png' || rawExt === 'jpg' ? rawExt : (file.type === 'image/png' ? 'png' : 'jpg')) });
    }
    return new Promise(function (resolve) {
      var img = new Image(), url = URL.createObjectURL(file);
      img.onload = function () {
        var max = 1600, s = Math.min(1, max / Math.max(img.naturalWidth, img.naturalHeight));
        var c = document.createElement('canvas');
        c.width = Math.round(img.naturalWidth * s);
        c.height = Math.round(img.naturalHeight * s);
        c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
        URL.revokeObjectURL(url);
        c.toBlob(function (b) { resolve(b ? { blob: b, ext: 'jpg' } : { blob: file, ext: 'jpg' }); }, 'image/jpeg', 0.86);
      };
      img.onerror = function () { URL.revokeObjectURL(url); resolve({ blob: file, ext: MP.extOf(file.name) }); };
      img.src = url;
    });
  }
  // 弹出系统选文件框；必须在点击事件里同步调用
  MP.pickFiles = function (o) {
    o = o || {};
    return new Promise(function (resolve) {
      var input = document.createElement('input');
      input.type = 'file';
      input.accept = o.accept || 'image/*';
      if (o.multiple) input.multiple = true;
      if (o.capture) input.capture = 'environment';
      input.style.display = 'none';
      document.body.appendChild(input);
      var settled = false;
      function finish(list) { if (settled) return; settled = true; input.remove(); resolve(list); }
      input.addEventListener('change', function () {
        var files = Array.from(input.files || []);
        Promise.all(files.map(function (f) {
          return compress(f).then(function (r) {
            return { tempFilePath: MP.tempPath(r.blob, r.ext), size: r.blob.size, fileType: /^video/.test(f.type) ? 'video' : 'image', type: f.type, name: f.name };
          });
        })).then(finish);
      });
      input.addEventListener('cancel', function () { finish([]); });
      window.addEventListener('focus', function onFocus() {
        window.removeEventListener('focus', onFocus);
        setTimeout(function () { if (!input.files || !input.files.length) finish([]); }, 1500);
      });
      input.click();
    });
  };
  function choose(name, o) {
    var sources = o.sourceType || ['album', 'camera'];
    var p = MP.pickFiles({ accept: (o.mediaType || ['image']).indexOf('video') >= 0 ? 'image/*,video/*' : 'image/*', multiple: (o.count || 9) > 1, capture: sources.length === 1 && sources[0] === 'camera' })
      .then(function (files) {
        if (!files.length) throw { errMsg: name + ':fail cancel' };
        files = files.slice(0, o.count || 9);
        var res = { errMsg: name + ':ok', type: 'image', tempFiles: files.map(function (f) { return { tempFilePath: f.tempFilePath, path: f.tempFilePath, size: f.size, fileType: f.fileType }; }), tempFilePaths: files.map(function (f) { return f.tempFilePath; }) };
        if (o.success) MP.safe(function () { o.success(res); }, name);
        if (o.complete) MP.safe(function () { o.complete(res); }, name);
        return res;
      }, null);
    p.catch(function (e) { if (o.fail) MP.safe(function () { o.fail(e); }, name); if (o.complete) MP.safe(function () { o.complete(e); }, name); });
    return o.success || o.fail || o.complete ? undefined : p;
  }
  wx.chooseMedia = function (o) { return choose('chooseMedia', o || {}); };
  wx.chooseImage = function (o) { return choose('chooseImage', o || {}); };
  api('getImageInfo', function (o) {
    return new Promise(function (resolve, reject) {
      var img = new Image();
      img.onload = function () { resolve({ width: img.naturalWidth, height: img.naturalHeight, path: o.src, type: MP.extOf(o.src) }); };
      img.onerror = function () { reject({ errMsg: 'getImageInfo:fail' }); };
      img.src = MP.assetURL(o.src);
    });
  });
  api('compressImage', function (o) { return { tempFilePath: o.src }; });
  function toBase64(blob) {
    return new Promise(function (resolve, reject) {
      var r = new FileReader();
      r.onload = function () { resolve(String(r.result).split(',')[1] || ''); };
      r.onerror = reject;
      r.readAsDataURL(blob);
    });
  }
  var fsm = {
    readFile: function (o) {
      MP.readBlob(o.filePath).then(function (blob) {
        if (o.encoding === 'base64') return toBase64(blob);
        if (o.encoding === 'utf8' || o.encoding === 'utf-8') return blob.text();
        return blob.arrayBuffer();
      }).then(function (data) {
        var r = { data: data, errMsg: 'readFile:ok' };
        if (o.success) MP.safe(function () { o.success(r); }, 'readFile');
        if (o.complete) o.complete(r);
      }, function () {
        var e = { errMsg: 'readFile:fail no such file' };
        if (o.fail) MP.safe(function () { o.fail(e); }, 'readFile');
        if (o.complete) o.complete(e);
      });
    },
    readFileSync: function () { throw new Error('网页版不支持同步读取文件'); },
    getFileInfo: function (o) { MP.readBlob(o.filePath).then(function (b) { if (o.success) o.success({ size: b.size }); }, function () { if (o.fail) o.fail({ errMsg: 'getFileInfo:fail' }); }); },
    access: function (o) { if (o.success) o.success({}); },
    writeFile: function (o) { if (o.fail) o.fail({ errMsg: 'writeFile:fail ' + STUB }); },
    unlink: function (o) { if (o && o.success) o.success({}); }
  };
  wx.getFileSystemManager = function () { return fsm; };

  /* ---------- 录音：浏览器麦克风录成 16k 单声道 WAV；没有麦克风时可用示例录音 ---------- */
  function encodeWav(chunks, inRate) {
    var outRate = 16000, len = 0;
    chunks.forEach(function (c) { len += c.length; });
    var data = new Float32Array(len), off = 0;
    chunks.forEach(function (c) { data.set(c, off); off += c.length; });
    var ratio = inRate / outRate, outLen = Math.floor(len / ratio), pcm = new Int16Array(outLen);
    for (var i = 0; i < outLen; i++) {
      var s0 = Math.floor(i * ratio), s1 = Math.min(len, Math.floor((i + 1) * ratio)), sum = 0, n = 0;
      for (var j = s0; j < s1; j++) { sum += data[j]; n++; }
      var s = Math.max(-1, Math.min(1, n ? sum / n : 0));
      pcm[i] = s < 0 ? s * 0x8000 : s * 0x7fff;
    }
    var buf = new ArrayBuffer(44 + pcm.length * 2), v = new DataView(buf);
    function w(o, str) { for (var k = 0; k < str.length; k++) v.setUint8(o + k, str.charCodeAt(k)); }
    w(0, 'RIFF'); v.setUint32(4, 36 + pcm.length * 2, true); w(8, 'WAVE'); w(12, 'fmt ');
    v.setUint32(16, 16, true); v.setUint16(20, 1, true); v.setUint16(22, 1, true); v.setUint32(24, outRate, true);
    v.setUint32(28, outRate * 2, true); v.setUint16(32, 2, true); v.setUint16(34, 16, true); w(36, 'data'); v.setUint32(40, pcm.length * 2, true);
    new Int16Array(buf, 44).set(pcm);
    return new Blob([buf], { type: 'audio/wav' });
  }
  var recorder = null;
  wx.getRecorderManager = function () {
    if (recorder) return recorder;
    var handlers = { start: [], stop: [], error: [] }, state = null;
    function emit(type, arg) { handlers[type].forEach(function (cb) { MP.safe(function () { cb(arg); }, 'RecorderManager.' + type); }); }
    function useSample() {
      return MP.ui.modal({ title: '没有拿到麦克风权限', content: '可以用一段示例录音体验语音转写：“请推荐一款适合日常喝的红茶。”', confirmText: '用示例录音', cancelText: '取消' }).then(function (r) {
        if (!r.confirm) { emit('error', { errMsg: 'operateRecorder:fail auth deny' }); return; }
        return fetch(MP.assetURL('assets/voice-sample.mp3')).then(function (res) { return res.blob(); }).then(function (blob) {
          emit('start', {});
          var path = MP.tempPath(blob, 'mp3');
          setTimeout(function () { emit('stop', { tempFilePath: path, duration: 3000, fileSize: blob.size }); }, 300);
        });
      }).catch(function () { emit('error', { errMsg: 'operateRecorder:fail' }); });
    }
    recorder = {
      onStart: function (cb) { handlers.start.push(cb); },
      onStop: function (cb) { handlers.stop.push(cb); },
      onError: function (cb) { handlers.error.push(cb); },
      onPause: function () {}, onResume: function () {}, onFrameRecorded: function () {},
      onInterruptionBegin: function () {}, onInterruptionEnd: function () {},
      pause: function () {}, resume: function () {},
      start: function (opts) {
        opts = opts || {};
        if (state) return;
        if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) { useSample(); return; }
        state = { chunks: [], pending: true };
        navigator.mediaDevices.getUserMedia({ audio: { channelCount: 1, echoCancellation: true, noiseSuppression: true } }).then(function (stream) {
          if (!state) { stream.getTracks().forEach(function (t) { t.stop(); }); return; }
          var AC = window.AudioContext || window.webkitAudioContext, ctx = new AC();
          var src = ctx.createMediaStreamSource(stream), proc = ctx.createScriptProcessor(4096, 1, 1);
          proc.onaudioprocess = function (e) { if (state) state.chunks.push(new Float32Array(e.inputBuffer.getChannelData(0))); };
          src.connect(proc);
          proc.connect(ctx.destination);
          Object.assign(state, { stream: stream, ctx: ctx, src: src, proc: proc, started: Date.now(), pending: false });
          state.timer = setTimeout(function () { recorder.stop(); }, Math.min(Number(opts.duration) || 60000, 600000));
          emit('start', {});
        }, function () { state = null; useSample(); });
      },
      stop: function () {
        var s = state;
        if (!s) return;
        state = null;
        clearTimeout(s.timer);
        if (s.pending) { emit('stop', { tempFilePath: '', duration: 0, fileSize: 0 }); return; }
        try { s.src.disconnect(); s.proc.disconnect(); } catch (e) { /* 已断开 */ }
        s.stream.getTracks().forEach(function (t) { t.stop(); });
        var rate = s.ctx.sampleRate;
        s.ctx.close();
        var blob = encodeWav(s.chunks, rate);
        emit('stop', { tempFilePath: MP.tempPath(blob, 'wav'), duration: Date.now() - s.started, fileSize: blob.size });
      }
    };
    return recorder;
  };

  /* ---------- 只有微信里才能用的能力 ---------- */
  api('login', function () { return Promise.reject({ errMsg: 'login:fail ' + STUB, message: '请在「我的」中使用顾客账号登录' }); });
  api('checkSession', function () { return Promise.reject({ errMsg: 'checkSession:fail' }); });
  api('getSetting', function () { return { authSetting: {} }; });
  ['getUserProfile', 'getUserInfo', 'requestPayment', 'openLocation', 'chooseLocation', 'getLocation', 'chooseAddress', 'scanCode',
    'makePhoneCall', 'openSetting', 'authorize', 'navigateToMiniProgram', 'saveImageToPhotosAlbum', 'shareAppMessage', 'openCustomerServiceChat',
    'chooseMessageFile', 'downloadFile', 'openDocument', 'requestSubscribeMessage'].forEach(function (n) { stub(n); });
})();
