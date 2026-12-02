/* 知茶智坊 · 网页版外壳 —— WXSS 转 CSS
   rpx/vh/vw 换成按手机屏宽高计算的变量；内置组件标签换成 wx-*；
   页面样式只作用于本页（:where 不增加优先级）；组件样式按类名加前缀实现隔离。 */
(function () {
  'use strict';
  var MP = window.MP;
  var TAGS = ['view', 'text', 'image', 'button', 'input', 'textarea', 'scroll-view', 'swiper', 'swiper-item', 'picker', 'picker-view',
    'switch', 'slider', 'navigator', 'form', 'label', 'canvas', 'icon', 'progress', 'rich-text', 'checkbox', 'checkbox-group',
    'radio', 'radio-group', 'movable-area', 'movable-view', 'cover-view', 'cover-image', 'video', 'map', 'page'];
  var TAG_RE = new RegExp('(^|[\\s,>+~(])(' + TAGS.map(function (t) { return t.replace(/-/g, '\\-'); }).join('|') + ')(?![\\w-])', 'g');
  var CLASS_RE = /\.(-?[_a-zA-Z -￿][_a-zA-Z0-9 -￿-]*)/g;
  var UNIT_RE = /(-?(?:\d+\.?\d*|\.\d+))(rpx|vh|vw)\b/g;
  var UNIT_VAR = { rpx: '--rpx', vh: '--mp-vh', vw: '--mp-vw' };

  MP.convertUnits = function (text) {
    if (!text || typeof text !== 'string') return text;
    return text.replace(UNIT_RE, function (m, num, unit) { return 'calc(var(' + UNIT_VAR[unit] + ') * ' + num + ')'; });
  };
  MP.prefixClassList = function (value, prefix) {
    if (value == null || value === false) return '';
    var s = String(value).trim();
    if (!s || !prefix) return s;
    return s.split(/\s+/).map(function (t) { return prefix + t; }).join(' ');
  };

  function matchBrace(css, open) {
    var depth = 0, q = null;
    for (var i = open; i < css.length; i++) {
      var c = css[i];
      if (q) { if (c === '\\') i++; else if (c === q) q = null; continue; }
      if (c === '"' || c === "'") { q = c; continue; }
      if (c === '{') depth++;
      else if (c === '}') { depth--; if (!depth) return i; }
    }
    return css.length - 1;
  }
  function splitSelectors(sel) {
    var out = [], depth = 0, start = 0;
    for (var i = 0; i < sel.length; i++) {
      var c = sel[i];
      if (c === '(' || c === '[') depth++;
      else if (c === ')' || c === ']') depth--;
      else if (c === ',' && !depth) { out.push(sel.slice(start, i)); start = i + 1; }
    }
    out.push(sel.slice(start));
    return out.map(function (s) { return s.trim(); }).filter(Boolean);
  }
  function transformSelector(sel, opts) {
    if (opts.prefix) {
      sel = sel.replace(/:host\(([^)]*)\)/g, '__MPHOST__$1').replace(/:host\b/g, '__MPHOST__');
      sel = sel.replace(CLASS_RE, function (m, name) { return '.' + opts.prefix + name; });
      sel = sel.split('__MPHOST__').join('.' + opts.hostClass);
    }
    sel = sel.replace(TAG_RE, function (m, pre, tag) { return pre + 'wx-' + tag; });
    if (opts.page) {
      var scope = ':where([data-mp-page="' + opts.page + '"])';
      if (/^wx-page(?![\w-])/.test(sel)) sel = 'wx-page' + scope + sel.slice(7);
      else sel = scope + ' ' + sel;
    }
    return sel;
  }
  MP.transformCSS = function transformCSS(css, opts) {
    opts = opts || {};
    css = css.replace(/\/\*[\s\S]*?\*\//g, '');
    var out = '', i = 0, n = css.length;
    while (i < n) {
      while (i < n && /[\s;]/.test(css[i])) i++;
      if (i >= n) break;
      var brace = css.indexOf('{', i);
      if (css[i] === '@') {
        var semi = css.indexOf(';', i);
        if (semi >= 0 && (brace < 0 || semi < brace)) { i = semi + 1; continue; }
        if (brace < 0) break;
        var head = css.slice(i, brace).trim(), end = matchBrace(css, brace), body = css.slice(brace + 1, end);
        if (/^@(media|supports)/i.test(head)) out += head + '{' + transformCSS(body, opts) + '}\n';
        else out += head + '{' + MP.convertUnits(body) + '}\n';
        i = end + 1;
        continue;
      }
      if (brace < 0) break;
      var selector = css.slice(i, brace).trim(), close = matchBrace(css, brace), decl = css.slice(brace + 1, close);
      var sels = splitSelectors(selector).map(function (s) { return transformSelector(s, opts); });
      if (sels.length) out += sels.join(',') + '{' + MP.convertUnits(decl) + '}\n';
      i = close + 1;
    }
    return out;
  };

  // 读 wxss，并把 @import 原地展开
  MP.loadWXSS = function loadWXSS(path, seen) {
    seen = seen || {};
    if (seen[path]) return '';
    seen[path] = 1;
    var src = MP.wxss[path];
    if (src == null) return '';
    return src.replace(/\/\*[\s\S]*?\*\//g, '').replace(/@import\s+(?:url\()?\s*["']([^"']+)["']\s*\)?\s*;?/g, function (m, ref) {
      var p = MP.resolve(path, ref);
      if (!/\.wxss$/.test(p)) p += '.wxss';
      return '\n' + loadWXSS(p, seen) + '\n';
    });
  };

  MP.injectStyle = function (id, cssText) {
    if (document.getElementById(id)) return;
    var el = document.createElement('style');
    el.id = id;
    el.textContent = cssText;
    document.head.appendChild(el);
  };

  var pageIds = {}, pageSeq = 0;
  MP.pageStyleId = function (route) {
    if (!pageIds[route]) {
      pageIds[route] = String(++pageSeq);
      MP.injectStyle('mp-p-' + pageIds[route], MP.transformCSS(MP.loadWXSS(route + '.wxss'), { page: pageIds[route] }));
    }
    return pageIds[route];
  };
})();
