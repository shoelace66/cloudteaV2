/* 知茶智坊 · 网页版外壳 —— 虚拟节点打补丁、事件分发
   内置组件（image、button、input……）的具体实现在 builtins.js。 */
(function () {
  'use strict';
  var MP = window.MP;
  var B = MP.builtins = MP.builtins || {};
  var GENERIC = { create: function (v) { return document.createElement('wx-' + v.tag); } };
  var DOM_EVENT = { tap: 'click', touchstart: 'touchstart', touchmove: 'touchmove', touchend: 'touchend', touchcancel: 'touchcancel', longpress: 'contextmenu', longtap: 'contextmenu' };
  var WX_EVENT = { click: 'tap', touchstart: 'touchstart', touchmove: 'touchmove', touchend: 'touchend', touchcancel: 'touchcancel', contextmenu: 'longpress' };

  function builtin(tag) { return B[tag] || GENERIC; }

  /* ---------- 事件 ---------- */
  function nodeInfo(n) { return { id: n.id || '', dataset: n.__dataset || {}, offsetLeft: n.offsetLeft || 0, offsetTop: n.offsetTop || 0 }; }
  function findTarget(node) { while (node && !node.__v) node = node.parentNode; return node; }
  function touchList(list) {
    return list ? Array.prototype.map.call(list, function (t) {
      return { identifier: t.identifier, pageX: t.pageX, pageY: t.pageY, clientX: t.clientX, clientY: t.clientY };
    }) : [];
  }
  MP.makeEvent = function (type, el, domEvent, detail) {
    var target = findTarget(domEvent && domEvent.target) || el;
    var touches = domEvent && domEvent.touches ? touchList(domEvent.touches) : [];
    var changed = domEvent && domEvent.changedTouches ? touchList(domEvent.changedTouches) : touches;
    return { type: type, timeStamp: Date.now(), target: nodeInfo(target), currentTarget: nodeInfo(el), detail: detail || {}, touches: touches, changedTouches: changed, mark: {} };
  };
  // 触发某个元素上绑定的 WXML 事件；返回最后一个处理函数的返回值（bindinput 可用返回值改输入框内容）
  MP.fire = function (el, type, detail, domEvent) {
    var v = el && el.__v, result;
    if (!v || !v.events) return result;
    for (var i = 0; i < v.events.length; i++) {
      var ev = v.events[i];
      if (ev.type !== type) continue;
      if (ev.catch && domEvent) {
        domEvent.stopPropagation();
        if (type === 'touchmove' && domEvent.cancelable) domEvent.preventDefault();
      }
      var owner = v.owner, fn = owner && owner[ev.handler];
      if (typeof fn !== 'function') { if (ev.handler) MP.warn('没有这个事件处理函数：' + ev.handler); continue; }
      var event = MP.makeEvent(type, el, domEvent, detail);
      result = MP.safe(function () { return fn.call(owner, event); }, ev.handler);
    }
    return result;
  };
  function onDom(e) {
    var el = e.currentTarget, type = WX_EVENT[e.type];
    if (type === 'longpress') e.preventDefault();
    MP.fire(el, type, type === 'tap' ? { x: e.clientX, y: e.clientY } : {}, e);
  }
  function onWheel(e) {
    // 带 catchtouchmove 的遮罩：电脑上滚轮也不让底下的页面滚动
    var v = e.currentTarget.__v;
    if (v && v.events && v.events.some(function (ev) { return ev.type === 'touchmove' && ev.catch; })) { e.preventDefault(); e.stopPropagation(); }
  }
  function bindEvents(el, v) {
    if (!v.events) return;
    el.__bound = el.__bound || {};
    v.events.forEach(function (ev) {
      var domType = DOM_EVENT[ev.type];
      if (!domType || el.__bound[domType + (ev.capture ? '!' : '')]) return;
      el.__bound[domType + (ev.capture ? '!' : '')] = 1;
      if (domType === 'click') el.setAttribute('data-mp-tap', '');
      el.addEventListener(domType, onDom, { capture: ev.capture, passive: domType !== 'touchmove' && domType !== 'contextmenu' });
      if (ev.type === 'touchmove' && ev.catch && !el.__bound.wheel) { el.__bound.wheel = 1; el.addEventListener('wheel', onWheel, { passive: false }); }
    });
  }

  /* ---------- 公共属性：class / style / id / hidden / data-* / hover-class ---------- */
  function dataName(attr) {
    return attr.slice(5).toLowerCase().replace(/-([a-z0-9])/g, function (m, c) { return c.toUpperCase(); });
  }
  function hoverStart(e) {
    var el = e.currentTarget, cls = el.__hover;
    if (!cls || el.hasAttribute('disabled')) return;
    clearTimeout(el.__hoverTimer);
    el.__hoverOn = MP.prefixClassList(cls, el.__v && el.__v.prefix).split(' ');
    el.__hoverOn.forEach(function (c) { if (c) el.classList.add(c); });
  }
  function hoverEnd(e) {
    var el = e.currentTarget;
    if (!el.__hoverOn) return;
    var on = el.__hoverOn;
    el.__hoverOn = null;
    el.__hoverTimer = setTimeout(function () { on.forEach(function (c) { if (c) el.classList.remove(c); }); }, 70);
  }
  MP.applyCommon = function (el, v, ov) {
    var p = v.props, op = ov ? ov.props : {};
    var cls = MP.prefixClassList(p.class, v.prefix) + (v.extraClass ? ' ' + v.extraClass : '');
    if (!ov || el.__cls !== cls) { el.__cls = cls; el.className = cls.trim(); }
    var style = p.style == null || p.style === false ? '' : MP.convertUnits(String(p.style));
    if (!ov || el.__style !== style) { el.__style = style; el.style.cssText = style; }
    var id = p.id == null || p.id === false ? '' : String(p.id);
    if (el.id !== id) { if (id) el.id = id; else el.removeAttribute('id'); }
    var hidden = !!p.hidden && p.hidden !== 'false';
    if (hidden) el.setAttribute('hidden', ''); else el.removeAttribute('hidden');
    var ds = {}, k;
    for (k in p) {
      if (k.slice(0, 5) === 'data-') ds[dataName(k)] = p[k];
      else if (k.slice(0, 5) === 'aria-' || k === 'role') {
        if (p[k] !== op[k] || !ov) { if (p[k] == null || p[k] === false) el.removeAttribute(k); else el.setAttribute(k, String(p[k])); }
      }
    }
    el.__dataset = ds;
    var hover = p['hover-class'];
    if (hover == null && v.tag === 'navigator') hover = 'navigator-hover';
    el.__hover = hover && hover !== 'none' ? String(hover) : '';
    if (el.__hover && !el.__hoverBound) {
      el.__hoverBound = 1;
      el.addEventListener('pointerdown', hoverStart);
      ['pointerup', 'pointercancel', 'pointerleave'].forEach(function (t) { el.addEventListener(t, hoverEnd); });
    }
    bindEvents(el, v);
  };

  /* ---------- 打补丁 ---------- */
  function sameType(a, b) {
    return (a.text !== undefined) === (b.text !== undefined) && a.tag === b.tag && a.comp === b.comp;
  }
  MP.createNode = function createNode(v) {
    if (v.text !== undefined) { v.el = document.createTextNode(v.text); return v.el; }
    if (v.comp) return MP.createComponentNode(v);
    var b = builtin(v.tag), el = b.create(v);
    v.el = el;
    el.__v = v;
    MP.applyCommon(el, v, null);
    if (b.update) b.update(el, v, null);
    if (!b.noChildren) {
      var box = b.content ? b.content(el) : el;
      for (var i = 0; i < v.children.length; i++) box.appendChild(createNode(v.children[i]));
    }
    if (b.after) b.after(el, v, null);
    return el;
  };
  function patchNode(ov, nv) {
    var el = ov.el;
    nv.el = el;
    if (nv.text !== undefined) { if (ov.text !== nv.text) el.nodeValue = nv.text; return el; }
    if (nv.comp) { MP.updateComponentNode(ov, nv); return el; }
    el.__v = nv;
    var b = builtin(nv.tag);
    MP.applyCommon(el, nv, ov);
    if (b.update) b.update(el, nv, ov);
    if (!b.noChildren) MP.patchChildren(b.content ? b.content(el) : el, ov.children, nv.children);
    if (b.after) b.after(el, nv, ov);
    return el;
  }
  MP.destroyNode = function destroyNode(v, removeDom) {
    if (v.comp) MP.destroyComponentNode(v);
    else if (v.children) {
      for (var i = 0; i < v.children.length; i++) destroyNode(v.children[i], false);
      var b = B[v.tag];
      if (b && b.destroy) b.destroy(v.el, v);
    }
    if (removeDom && v.el && v.el.parentNode) v.el.parentNode.removeChild(v.el);
  };
  MP.patchChildren = function (parent, oldList, newList) {
    var map = new Map(), i;
    for (i = 0; i < oldList.length; i++) map.set(oldList[i].id, oldList[i]);
    var prev = null;
    for (i = 0; i < newList.length; i++) {
      var nv = newList[i], ov = map.get(nv.id), dom;
      if (ov && sameType(ov, nv)) { map.delete(nv.id); dom = patchNode(ov, nv); }
      else dom = MP.createNode(nv);
      var expected = prev ? prev.nextSibling : parent.firstChild;
      if (dom !== expected) parent.insertBefore(dom, expected);
      prev = dom;
    }
    map.forEach(function (ov) { MP.destroyNode(ov, true); });
  };
})();
