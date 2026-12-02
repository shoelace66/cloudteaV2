/* 知茶智坊 · 网页版外壳 —— 核心：模块加载、数据路径、WXML 表达式、WXML 解析与渲染
   让微信小程序用户端的原始页面代码直接在浏览器里运行。 */
(function () {
  'use strict';
  var MP = window.MP = window.MP || {};
  MP.modules = MP.modules || {};
  MP.wxml = MP.wxml || {};
  MP.wxss = MP.wxss || {};
  MP.json = MP.json || {};
  MP.assets = MP.assets || {};
  MP.cache = {};
  MP.defs = { pages: {}, components: {} };
  MP.defining = null;
  MP.debug = /^(127\.0\.0\.1|localhost)$/.test(location.hostname) || /[?&]debug=1/.test(location.search);

  /* ---------- 错误提示（本地调试时显示在页面上） ---------- */
  var errors = [];
  MP.report = function (error, where) {
    var text = (where ? '[' + where + '] ' : '') + (error && (error.stack || error.message) || String(error));
    console.error(text);
    if (!MP.debug) return;
    errors.push(text);
    var box = document.getElementById('mp-debug');
    if (!box) {
      box = document.createElement('div');
      box.id = 'mp-debug';
      box.innerHTML = '<button type="button">清空</button><pre></pre>';
      box.firstChild.onclick = function () { errors = []; box.remove(); };
      document.body.appendChild(box);
    }
    box.lastChild.textContent = '调试信息：\n' + errors.slice(-8).join('\n\n');
  };
  MP.warn = function (text) { console.warn('[H5] ' + text); if (MP.debug) MP.report(text, 'warn'); };
  MP.safe = function (fn, where) {
    try {
      var r = fn();
      if (r && typeof r.then === 'function') r.then(null, function (e) { MP.report(e, where); });
      return r;
    } catch (e) { MP.report(e, where); }
  };

  /* ---------- 模块 ---------- */
  // 小程序里 setTimeout 可以被当作普通函数传来传去；浏览器要求 this 是 window，这里包一层
  MP.timers = {
    setTimeout: function () { return window.setTimeout.apply(window, arguments); },
    clearTimeout: function (id) { return window.clearTimeout(id); },
    setInterval: function () { return window.setInterval.apply(window, arguments); },
    clearInterval: function (id) { return window.clearInterval(id); }
  };
  MP.define = function (path, factory) { MP.modules[path] = factory; };
  MP.resolve = function (from, req) {
    var parts = req.charAt(0) === '/' ? [] : from.split('/').slice(0, -1);
    req.replace(/^\/+/, '').split('/').forEach(function (seg) {
      if (seg === '..') parts.pop();
      else if (seg && seg !== '.') parts.push(seg);
    });
    return parts.join('/');
  };
  function moduleKey(path) {
    var p = path.replace(/^\/+/, '');
    if (MP.modules[p]) return p;
    if (MP.modules[p + '.js']) return p + '.js';
    if (MP.modules[p + '/index.js']) return p + '/index.js';
    return p;
  }
  MP.require = function (path) {
    var key = moduleKey(path);
    if (MP.cache[key]) return MP.cache[key].exports;
    var factory = MP.modules[key];
    if (!factory) throw new Error('找不到模块：' + path);
    var module = { exports: {} };
    MP.cache[key] = module;
    var T = MP.timers;
    factory.call(module.exports, module, module.exports, function (req) { return MP.require(MP.resolve(key, req)); }, T.setTimeout, T.clearTimeout, T.setInterval, T.clearInterval);
    return module.exports;
  };
  // 加载页面或组件的 js，并记下它注册的 Page()/Component()
  MP.loadDefinition = function (kind, path) {
    var store = kind === 'page' ? MP.defs.pages : MP.defs.components;
    if (store[path]) return store[path];
    var prev = MP.defining;
    MP.defining = { kind: kind, path: path };
    try { MP.require(path + '.js'); } finally { MP.defining = prev; }
    if (!store[path]) throw new Error((kind === 'page' ? '页面' : '组件') + '没有注册：' + path);
    return store[path];
  };

  /* ---------- 数据 ---------- */
  MP.clone = function clone(v) {
    if (Array.isArray(v)) return v.map(clone);
    if (v && typeof v === 'object' && Object.getPrototypeOf(v) === Object.prototype) {
      var o = {};
      for (var k in v) o[k] = clone(v[k]);
      return o;
    }
    return v;
  };
  MP.parsePath = function (path) {
    var keys = [];
    String(path).replace(/\[(\d+)\]|([^.[\]]+)/g, function (m, idx, key) {
      keys.push(idx !== undefined ? Number(idx) : key);
      return '';
    });
    return keys;
  };
  MP.setPath = function (obj, path, value) {
    var keys = MP.parsePath(path), cur = obj;
    for (var i = 0; i < keys.length - 1; i++) {
      var k = keys[i];
      if (cur[k] == null || typeof cur[k] !== 'object') cur[k] = typeof keys[i + 1] === 'number' ? [] : {};
      cur = cur[k];
    }
    cur[keys[keys.length - 1]] = value;
    return keys[0];
  };
  MP.bool = function (v) { return !!v; };

  /* ---------- {{ }} 表达式 ---------- */
  var exprCache = new Map();
  MP.compileExpr = function (src) {
    var fn = exprCache.get(src);
    if (!fn) {
      try { fn = new Function('s', 'with(s){return (' + src + '\n)}'); }
      catch (e) { MP.warn('表达式无法解析：' + src); fn = function () { return undefined; }; }
      exprCache.set(src, fn);
    }
    return fn;
  };
  var scopeHandler = {
    has: function () { return true; },
    get: function (t, k) { return k === Symbol.unscopables ? undefined : t[k]; }
  };
  function evalExpr(fn, scope) {
    try { return fn(new Proxy(scope, scopeHandler)); } catch (e) { return undefined; }
  }
  function findClose(text, from) {
    var q = null;
    for (var j = from; j < text.length - 1; j++) {
      var c = text[j];
      if (q) { if (c === '\\') j++; else if (c === q) q = null; continue; }
      if (c === '"' || c === "'" || c === '`') { q = c; continue; }
      if (c === '}' && text[j + 1] === '}') {
        var k = j;
        while (text[k + 2] === '}') k++;
        return k;
      }
    }
    return -1;
  }
  MP.parseMustache = function (text) {
    var parts = [], i = 0;
    while (i < text.length) {
      var open = text.indexOf('{{', i);
      if (open < 0) { parts.push({ s: text.slice(i) }); break; }
      if (open > i) parts.push({ s: text.slice(i, open) });
      var close = findClose(text, open + 2);
      if (close < 0) { parts.push({ s: text.slice(open) }); break; }
      var src = text.slice(open + 2, close).trim();
      parts.push({ e: MP.compileExpr(src || 'undefined'), src: src });
      i = close + 2;
    }
    return parts;
  };
  function evalParts(parts, scope) {
    if (parts.length === 1 && parts[0].e) return evalExpr(parts[0].e, scope);
    var out = '';
    for (var i = 0; i < parts.length; i++) {
      var p = parts[i];
      if (p.e) { var v = evalExpr(p.e, scope); if (v != null) out += String(v); }
      else out += p.s;
    }
    return out;
  }
  MP.evalParts = evalParts;

  /* ---------- WXML 解析 ---------- */
  var VOID = { image: 1, input: 1, icon: 1, switch: 1, slider: 1, progress: 1, textarea: 1, 'cover-image': 1 };
  var uidSeq = 0;
  function findQuoteEnd(src, from, q) {
    var depth = 0;
    for (var j = from; j < src.length; j++) {
      if (src[j] === '{' && src[j + 1] === '{') { depth++; j++; continue; }
      if (src[j] === '}' && src[j + 1] === '}' && depth) { depth--; j++; continue; }
      if (src[j] === q && !depth) return j;
    }
    return src.length;
  }
  function makeElement(tag, attrs) {
    var node = { type: 'el', tag: tag, uid: ++uidSeq, attrs: [], events: [], children: [] };
    attrs.forEach(function (a) {
      var name = a.name, v = a.value;
      if (name === 'wx:if') { node.ifKind = 'if'; node.ifExpr = MP.parseMustache(v || ''); }
      else if (name === 'wx:elif') { node.ifKind = 'elif'; node.ifExpr = MP.parseMustache(v || ''); }
      else if (name === 'wx:else') node.ifKind = 'else';
      else if (name === 'wx:for' || name === 'wx:for-items') node.forExpr = MP.parseMustache(v || '');
      else if (name === 'wx:for-item') node.forItem = v;
      else if (name === 'wx:for-index') node.forIndex = v;
      else if (name === 'wx:key') node.forKey = v;
      else {
        var m = /^(capture-bind|capture-catch|mut-bind|bind|catch):?(.+)$/.exec(name);
        if (m) node.events.push({ type: m[2].toLowerCase(), handler: MP.parseMustache(v || ''), catch: m[1].indexOf('catch') >= 0, capture: m[1].indexOf('capture') === 0 });
        else node.attrs.push({ name: name, value: v == null ? null : MP.parseMustache(v) });
      }
    });
    return node;
  }
  MP.parseWXML = function (src) {
    var root = { type: 'root', children: [] }, stack = [root], i = 0, len = src.length;
    var top = function () { return stack[stack.length - 1]; };
    while (i < len) {
      if (src.startsWith('<!--', i)) { var ce = src.indexOf('-->', i + 4); i = ce < 0 ? len : ce + 3; continue; }
      if (src[i] === '<' && src[i + 1] === '/') {
        var e = src.indexOf('>', i), name = src.slice(i + 2, e).trim();
        for (var d = stack.length - 1; d > 0; d--) if (stack[d].tag === name) { stack.length = d; break; }
        i = e < 0 ? len : e + 1;
        continue;
      }
      if (src[i] === '<' && /[A-Za-z]/.test(src[i + 1] || '')) {
        var j = i + 1;
        while (j < len && /[A-Za-z0-9_\-:]/.test(src[j])) j++;
        var tag = src.slice(i + 1, j), attrs = [], selfClose = false;
        while (j < len) {
          while (j < len && /\s/.test(src[j])) j++;
          if (src[j] === '/' && src[j + 1] === '>') { selfClose = true; j += 2; break; }
          if (src[j] === '>') { j++; break; }
          var k = j;
          while (k < len && !/[\s=>]/.test(src[k]) && !(src[k] === '/' && src[k + 1] === '>')) k++;
          var an = src.slice(j, k);
          j = k;
          while (j < len && /\s/.test(src[j])) j++;
          var value = null;
          if (src[j] === '=') {
            j++;
            while (j < len && /\s/.test(src[j])) j++;
            var q = src[j];
            if (q === '"' || q === "'") { var qe = findQuoteEnd(src, j + 1, q); value = src.slice(j + 1, qe); j = qe + 1; }
            else { var ue = j; while (ue < len && !/[\s>]/.test(src[ue])) ue++; value = src.slice(j, ue); j = ue; }
          }
          if (an) attrs.push({ name: an, value: value }); else j++;
        }
        var node = makeElement(tag, attrs);
        top().children.push(node);
        if (!selfClose && !VOID[tag]) stack.push(node);
        i = j;
        continue;
      }
      var t = i;
      while (t < len) {
        if (src[t] === '{' && src[t + 1] === '{') { var c2 = findClose(src, t + 2); t = c2 < 0 ? len : c2 + 2; continue; }
        if (src[t] === '<' && (src[t + 1] === '/' || src[t + 1] === '!' || /[A-Za-z]/.test(src[t + 1] || ''))) break;
        t++;
      }
      var text = src.slice(i, t);
      if (text.length && (text.trim() || !/\n/.test(text))) top().children.push({ type: 'text', uid: ++uidSeq, parts: MP.parseMustache(text) });
      i = t;
    }
    return root;
  };
  var astCache = {};
  MP.getTemplate = function (path) {
    if (!astCache[path]) {
      var src = MP.wxml[path];
      if (src == null) { MP.warn('缺少模板：' + path); src = ''; }
      astCache[path] = MP.parseWXML(src);
    }
    return astCache[path];
  };

  /* ---------- 渲染：AST + 数据 → 虚拟节点 ---------- */
  // ctx: { owner, prefix, components: {标签: 组件路径} }
  MP.render = function (ast, data, ctx) {
    var out = [];
    renderChildren(ast.children, Object.create(data), ctx, out, '');
    return out;
  };
  function renderChildren(children, scope, ctx, out, idp) {
    var chain = 'none';
    for (var i = 0; i < children.length; i++) {
      var node = children[i];
      if (node.type === 'text') {
        chain = 'none';
        var s = evalParts(node.parts, scope);
        out.push({ id: idp + 't' + node.uid, text: s == null ? '' : String(s) });
        continue;
      }
      if (node.ifKind === 'elif' || node.ifKind === 'else') { if (chain !== 'pending') continue; }
      else chain = 'none';
      if (node.forExpr) { if (node.ifKind !== 'if') chain = 'done'; renderFor(node, scope, ctx, out, idp); continue; }
      if (node.ifKind) {
        var ok = node.ifKind === 'else' ? true : !!evalParts(node.ifExpr, scope);
        if (!ok) { chain = 'pending'; continue; }
        chain = 'done';
      }
      renderNode(node, scope, ctx, out, idp + node.uid);
    }
  }
  function renderFor(node, scope, ctx, out, idp) {
    var list = evalParts(node.forExpr, scope), entries;
    if (Array.isArray(list)) entries = list.map(function (v, i) { return [i, v]; });
    else if (typeof list === 'number') { entries = []; for (var n = 0; n < list; n++) entries.push([n, n]); }
    else if (typeof list === 'string') entries = Array.from(list).map(function (v, i) { return [i, v]; });
    else if (list && typeof list === 'object') entries = Object.keys(list).map(function (k) { return [k, list[k]]; });
    else entries = [];
    var itemName = node.forItem || 'item', indexName = node.forIndex || 'index', seen = {};
    entries.forEach(function (en) {
      var child = Object.create(scope);
      child[itemName] = en[1];
      child[indexName] = en[0];
      if (node.ifKind === 'if' && !evalParts(node.ifExpr, child)) return;
      var key;
      if (node.forKey === '*this') key = String(en[1]);
      else if (node.forKey && en[1] && typeof en[1] === 'object') key = String(en[1][node.forKey]);
      else key = String(en[0]);
      var id = idp + node.uid + '#' + key;
      if (seen[id]) id += '~' + (seen[id]++); else seen[id] = 1;
      renderNode(node, child, ctx, out, id);
    });
  }
  function renderNode(node, scope, ctx, out, id) {
    var tag = node.tag;
    if (tag === 'block') { renderChildren(node.children, scope, ctx, out, id + '/'); return; }
    if (tag === 'template' || tag === 'import' || tag === 'include' || tag === 'wxs' || tag === 'slot') return;
    var props = {};
    for (var i = 0; i < node.attrs.length; i++) {
      var a = node.attrs[i];
      props[a.name] = a.value === null ? true : evalParts(a.value, scope);
    }
    var v = { id: id, tag: tag, props: props, events: null, children: [], owner: ctx.owner, prefix: ctx.prefix };
    if (node.events.length) {
      v.events = node.events.map(function (e) {
        return { type: e.type, handler: String(evalParts(e.handler, scope) || ''), catch: e.catch, capture: e.capture };
      });
    }
    if (ctx.components[tag]) v.comp = ctx.components[tag];
    else renderChildren(node.children, scope, ctx, v.children, '');
    out.push(v);
  }
})();
