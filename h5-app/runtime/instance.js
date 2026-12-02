/* 知茶智坊 · 网页版外壳 —— Page / Component / App、setData、生命周期、节点查询 */
(function () {
  'use strict';
  var MP = window.MP;
  var seq = 0, compSeq = 0, compInfo = {};

  window.Page = function (def) {
    var d = MP.defining;
    if (!d) { MP.warn('Page() 不在页面文件里调用'); return; }
    MP.defs.pages[d.path] = { kind: 'page', def: def || {}, path: d.path };
  };
  window.Component = function (def) {
    var d = MP.defining;
    if (!d) { MP.warn('Component() 不在组件文件里调用'); return; }
    (d.kind === 'page' ? MP.defs.pages : MP.defs.components)[d.path] = { kind: 'component', def: def || {}, path: d.path };
  };
  window.Behavior = function (def) { return def; };
  window.App = function (def) { MP.appDef = def || {}; };
  window.getApp = function () { return MP.app; };
  window.getCurrentPages = function () { return MP.router ? MP.router.stack.slice() : []; };

  MP.usingComponents = function (path) {
    var map = {}, app = MP.json.app || {}, own = MP.json[path] || {};
    Object.keys(app.usingComponents || {}).forEach(function (tag) { map[tag] = MP.resolve('app.json', app.usingComponents[tag]); });
    Object.keys(own.usingComponents || {}).forEach(function (tag) { map[tag] = MP.resolve(path, own.usingComponents[tag]); });
    delete map[Object.keys(map).find(function (t) { return map[t] === path; })];
    return map;
  };

  /* ---------- 渲染调度：setData 同步改数据，微任务里统一刷新界面 ---------- */
  var dirty = new Set(), callbacks = [], scheduled = false;
  function schedule(owner, cb) {
    dirty.add(owner);
    if (typeof cb === 'function') callbacks.push(cb);
    if (!scheduled) { scheduled = true; Promise.resolve().then(flush); }
  }
  function flush() {
    scheduled = false;
    var list = Array.from(dirty).sort(function (a, b) { return a.__seq - b.__seq; });
    dirty.clear();
    var stamp = ++MP.flushStamp;
    list.forEach(function (o) { if (o.__mounted && !o.__destroyed && o.__renderedAt !== stamp) MP.safe(function () { o.__render(stamp); }, '渲染 ' + o.__path); });
    callbacks.splice(0).forEach(function (cb) { MP.safe(cb, 'setData 回调'); });
  }
  MP.flushStamp = 0;

  function Owner() {}
  Owner.prototype.setData = function (obj, cb) {
    if (!obj || typeof obj !== 'object') return;
    var changedProps = [];
    for (var path in obj) {
      var value = obj[path], key = path;
      if (path.indexOf('.') < 0 && path.indexOf('[') < 0) {
        if (this.__propDefs && this.__propDefs[path] && this.data[path] !== value) changedProps.push([path, this.data[path]]);
        this.data[path] = value;
      } else key = MP.setPath(this.data, path, value);
      if (this.__propDefs && this.__propDefs[key] && key !== path) changedProps.push([key, undefined]);
    }
    var self = this;
    changedProps.forEach(function (c) { self.__observe(c[0], c[1]); });
    schedule(this, cb);
  };
  Owner.prototype.__render = function (stamp) {
    var vnodes = MP.render(this.__ast, this.data, this.__ctx);
    MP.patchChildren(this.__root, this.__vnodes || [], vnodes);
    this.__vnodes = vnodes;
    this.__renderedAt = stamp || ++MP.flushStamp;
  };
  Owner.prototype.createSelectorQuery = function () { return MP.selectorQuery(this); };
  Owner.prototype.createIntersectionObserver = function (options) { return MP.intersectionObserver(this, options); };
  Owner.prototype.selectComponent = function () { return null; };
  Owner.prototype.selectAllComponents = function () { return []; };
  Owner.prototype.__pageOf = function () { return this.__isPage ? this : this.__page; };

  /* ---------- 页面 ---------- */
  function PageInstance(rec, route, query, host) {
    this.__seq = ++seq;
    this.__isPage = true;
    this.__path = route;
    this.route = route;
    this.options = query || {};
    this.__components = new Set();
    var def = rec.def, self = this;
    if (rec.kind === 'component') {
      Object.assign(this, def.methods || {});
      this.__propDefs = null;
    } else {
      Object.keys(def).forEach(function (k) { if (k !== 'data') self[k] = def[k]; });
    }
    this.data = MP.clone(def.data || {});
    this.__ast = MP.getTemplate(route);
    this.__ctx = { owner: this, prefix: '', components: MP.usingComponents(route) };
    this.__host = host;
    this.__root = document.createElement('wx-page');
    this.__root.setAttribute('data-mp-page', MP.pageStyleId(route));
    host.appendChild(this.__root);
  }
  PageInstance.prototype = Object.create(Owner.prototype);
  PageInstance.prototype.getTabBar = function () { return this.__tabBar || null; };
  PageInstance.prototype.getPageId = function () { return 'page-' + this.__seq; };
  MP.createPage = function (route, query, host) {
    return new PageInstance(MP.loadDefinition('page', route), route, query, host);
  };
  MP.callPage = function (page, name, arg) {
    var fn = page[name];
    if (typeof fn === 'function') return MP.safe(function () { return fn.call(page, arg); }, route(page) + ' ' + name);
  };
  function route(page) { return page.route; }
  MP.pageLifetime = function (page, name) {
    page.__components.forEach(function (c) {
      var fn = c.__pageLifetimes[name];
      if (typeof fn === 'function' && !c.__destroyed) MP.safe(function () { fn.call(c); }, c.__path + ' pageLifetimes.' + name);
    });
  };
  MP.unloadPage = function (page) {
    MP.callPage(page, 'onUnload');
    page.__destroyed = true;
    (page.__vnodes || []).forEach(function (v) { MP.destroyNode(v, false); });
    if (page.__tabVnode) MP.destroyNode(page.__tabVnode, false);
    if (page.__host.parentNode) page.__host.parentNode.removeChild(page.__host);
  };

  /* ---------- 组件 ---------- */
  MP.componentInfo = function (path) {
    if (compInfo[path]) return compInfo[path];
    var rec = MP.loadDefinition('component', path), n = ++compSeq;
    var info = compInfo[path] = { path: path, def: rec.def, prefix: 'c' + n + '__', hostClass: 'c' + n + '--host' };
    MP.injectStyle('mp-c-' + n, MP.transformCSS(MP.loadWXSS(path + '.wxss'), { prefix: info.prefix, hostClass: info.hostClass }));
    return info;
  };
  var DEFAULTS = { String: '', Number: 0, Boolean: false, Object: null, Array: [] };
  function normalizeProps(props) {
    var out = {};
    Object.keys(props || {}).forEach(function (name) {
      var p = props[name], d = {};
      if (typeof p === 'function' || p === null) d.type = p;
      else d = p;
      var typeName = d.type && d.type.name;
      d.value = d.value !== undefined ? d.value : MP.clone(DEFAULTS[typeName] !== undefined ? DEFAULTS[typeName] : null);
      out[name] = d;
    });
    return out;
  }
  function ComponentInstance(info, v, host) {
    var def = info.def, self = this;
    this.__seq = ++seq;
    this.__info = info;
    this.__path = info.path;
    this.is = info.path;
    this.__vnode = v;
    this.__root = host;
    this.__propDefs = normalizeProps(def.properties);
    this.data = MP.clone(def.data || {});
    Object.keys(this.__propDefs).forEach(function (k) { if (!(k in self.data)) self.data[k] = MP.clone(self.__propDefs[k].value); });
    this.properties = this.data;
    Object.assign(this, def.methods || {});
    var lt = {};
    ['created', 'attached', 'ready', 'moved', 'detached'].forEach(function (k) { if (typeof def[k] === 'function') lt[k] = def[k]; });
    this.__lifetimes = Object.assign(lt, def.lifetimes || {});
    this.__pageLifetimes = def.pageLifetimes || {};
    this.__ast = MP.getTemplate(info.path);
    this.__ctx = { owner: this, prefix: info.prefix, components: MP.usingComponents(info.path) };
    this.__page = v.owner && (v.owner.__isPage ? v.owner : v.owner.__page);
    this.__propJSON = {};
  }
  ComponentInstance.prototype = Object.create(Owner.prototype);
  ComponentInstance.prototype.__life = function (name) {
    var fn = this.__lifetimes[name], self = this;
    if (typeof fn === 'function') MP.safe(function () { fn.call(self); }, this.__path + ' ' + name);
  };
  ComponentInstance.prototype.__observe = function (name, old) {
    var d = this.__propDefs[name], self = this;
    if (!d || !d.observer) return;
    var fn = typeof d.observer === 'string' ? this[d.observer] : d.observer;
    if (typeof fn === 'function') MP.safe(function () { fn.call(self, self.data[name], old); }, this.__path + ' observer ' + name);
  };
  // 父级传来的属性有变化才更新；返回是否有变化
  ComponentInstance.prototype.__applyProps = function (props, initial) {
    var changed = [], self = this;
    Object.keys(this.__propDefs).forEach(function (name) {
      var raw = props[name];
      if (raw === undefined) raw = props[name.replace(/[A-Z]/g, function (c) { return '-' + c.toLowerCase(); })];
      if (raw === undefined) return;
      var d = self.__propDefs[name], value = raw, typeName = d.type && d.type.name;
      if (typeName === 'Boolean') value = !!raw && raw !== 'false';
      else if (typeName === 'Number') value = Number(raw);
      else if (typeName === 'String') value = raw == null ? '' : String(raw);
      var json;
      try { json = JSON.stringify(value); } catch (e) { json = String(Math.random()); }
      if (self.__propJSON[name] === json && !initial) return;
      self.__propJSON[name] = json;
      var old = self.data[name];
      if (initial && json === JSON.stringify(d.value)) return;
      self.data[name] = value;
      changed.push([name, old]);
    });
    changed.forEach(function (c) { self.__observe(c[0], c[1]); });
    return changed.length > 0;
  };
  ComponentInstance.prototype.triggerEvent = function (name, detail) {
    var hv = this.__vnode, type = String(name).toLowerCase();
    if (!hv.events) return;
    hv.events.forEach(function (ev) {
      if (ev.type !== type) return;
      var owner = hv.owner, fn = owner && owner[ev.handler];
      if (typeof fn !== 'function') { MP.warn('没有这个事件处理函数：' + ev.handler); return; }
      var info = { id: hv.el.id || '', dataset: hv.el.__dataset || {} };
      MP.safe(function () { fn.call(owner, { type: name, timeStamp: Date.now(), detail: detail === undefined ? {} : detail, target: info, currentTarget: info, mark: {} }); }, ev.handler);
    });
  };
  ComponentInstance.prototype.__destroy = function () {
    if (this.__destroyed) return;
    this.__destroyed = true;
    (this.__vnodes || []).forEach(function (v) { MP.destroyNode(v, false); });
    if (this.__page) this.__page.__components.delete(this);
    this.__life('detached');
  };

  function hostTag(tag) { return tag.indexOf('-') > 0 ? tag : 'wx-c-' + tag; }
  function applyHost(el, v, info) {
    v.extraClass = info.hostClass;
    MP.applyCommon(el, v, el.__lastHost || null);
    el.__lastHost = v;
  }
  MP.createComponentNode = function (v) {
    var info = MP.componentInfo(v.comp), el = document.createElement(hostTag(v.tag));
    v.el = el;
    el.__v = v;
    var inst = new ComponentInstance(info, v, el);
    v.inst = inst;
    applyHost(el, v, info);
    inst.__applyProps(v.props, true);
    inst.__life('created');
    if (inst.__page) inst.__page.__components.add(inst);
    inst.__mounted = true;
    MP.safe(function () { inst.__render(); }, '渲染 ' + info.path);
    inst.__life('attached');
    setTimeout(function () { if (!inst.__destroyed) inst.__life('ready'); }, 0);
    return el;
  };
  MP.updateComponentNode = function (ov, nv) {
    var inst = ov.inst, el = ov.el;
    nv.inst = inst;
    nv.el = el;
    el.__v = nv;
    inst.__vnode = nv;
    applyHost(el, nv, inst.__info);
    if (inst.__applyProps(nv.props, false)) MP.safe(function () { inst.__render(); }, '渲染 ' + inst.__path);
  };
  MP.destroyComponentNode = function (v) { if (v.inst) v.inst.__destroy(); };

  /* ---------- 节点查询 ---------- */
  function translate(selector, owner) {
    var prefix = owner && !owner.__isPage ? owner.__info.prefix : '';
    if (!prefix) return selector;
    return selector.replace(/\.(-?[_a-zA-Z][_a-zA-Z0-9-]*)/g, function (m, n) { return '.' + prefix + n; });
  }
  MP.queryAll = function (owner, selector, all) {
    if (!owner || !owner.__root) return [];
    var root = owner.__root, sel = translate(String(selector), owner), found;
    try { found = all ? Array.from(root.querySelectorAll(sel)) : [root.querySelector(sel)].filter(Boolean); }
    catch (e) { MP.warn('选择器不支持：' + selector); found = []; }
    return found;
  };
  function viewportBox(owner) {
    var page = owner && owner.__pageOf ? owner.__pageOf() : null;
    var host = page ? page.__host : document.body;
    return host.getBoundingClientRect();
  }
  function rectOf(el, owner) {
    var r = el.getBoundingClientRect(), vp = viewportBox(owner), s = MP.scale || 1;
    return { id: el.id || '', dataset: el.__dataset || {}, left: (r.left - vp.left) / s, top: (r.top - vp.top) / s, right: (r.right - vp.left) / s, bottom: (r.bottom - vp.top) / s, width: r.width / s, height: r.height / s };
  }
  MP.selectorQuery = function (scopeOwner) {
    var tasks = [], scope = scopeOwner;
    var q = {
      in: function (c) { scope = c; return q; },
      select: function (sel) { return ref(sel, false, false); },
      selectAll: function (sel) { return ref(sel, true, false); },
      selectViewport: function () { return ref(null, false, true); },
      exec: function (cb) {
        setTimeout(function () {
          var res = tasks.map(function (t) { return t(); });
          if (typeof cb === 'function') MP.safe(function () { cb(res); }, 'SelectorQuery.exec');
        }, 0);
        return q;
      }
    };
    function ref(sel, all, viewport) {
      function push(map, cb) {
        tasks.push(function () {
          var nodes;
          if (viewport) {
            var page = scope && scope.__pageOf ? scope.__pageOf() : null;
            nodes = page ? [page.__host] : [];
          } else nodes = MP.queryAll(scope, sel, all);
          var out = nodes.map(map), r = all ? out : (out[0] || null);
          if (typeof cb === 'function') MP.safe(function () { cb(r); }, 'NodesRef');
          return r;
        });
        return q;
      }
      return {
        boundingClientRect: function (cb) { return push(function (n) { return rectOf(n, scope); }, cb); },
        scrollOffset: function (cb) { return push(function (n) { return { id: n.id || '', dataset: n.__dataset || {}, scrollLeft: n.scrollLeft, scrollTop: n.scrollTop, scrollWidth: n.scrollWidth, scrollHeight: n.scrollHeight }; }, cb); },
        node: function (cb) { return push(function (n) { return { node: n.__node || n }; }, cb); },
        context: function (cb) { return push(function () { return { context: null }; }, cb); },
        fields: function (f, cb) {
          return push(function (n) {
            var o = {};
            if (f.id) o.id = n.id || '';
            if (f.dataset) o.dataset = n.__dataset || {};
            if (f.rect) { var r = rectOf(n, scope); o.left = r.left; o.top = r.top; o.right = r.right; o.bottom = r.bottom; }
            if (f.size) { o.width = n.offsetWidth; o.height = n.offsetHeight; }
            if (f.scrollOffset) { o.scrollLeft = n.scrollLeft; o.scrollTop = n.scrollTop; }
            if (f.node) o.node = n.__node || n;
            if (f.computedStyle) { var cs = getComputedStyle(n); f.computedStyle.forEach(function (k) { o[k] = cs.getPropertyValue(k.replace(/[A-Z]/g, function (c) { return '-' + c.toLowerCase(); })); }); }
            return o;
          }, cb);
        }
      };
    }
    return q;
  };

  /* ---------- 相交观察 ---------- */
  function plainRect(r) { return r ? { left: r.left, top: r.top, right: r.right, bottom: r.bottom, width: r.width, height: r.height } : { left: 0, top: 0, right: 0, bottom: 0, width: 0, height: 0 }; }
  MP.intersectionObserver = function (owner, options) {
    options = options || {};
    var rootSel = 'viewport', margin = '0px', list = [];
    function toMargin(m) {
      m = m || {};
      return [m.top || 0, m.right || 0, m.bottom || 0, m.left || 0].map(function (x) { return x + 'px'; }).join(' ');
    }
    var api = {
      relativeToViewport: function (m) { rootSel = 'viewport'; margin = toMargin(m); return api; },
      relativeTo: function (sel, m) { rootSel = sel; margin = toMargin(m); return api; },
      observe: function (sel, cb) {
        var tries = 0;
        function start() {
          if (owner.__destroyed) return;
          var targets = MP.queryAll(owner, sel, !!options.observeAll);
          if (!targets.length) { if (++tries < 20) setTimeout(start, 100); return; }
          var page = owner.__pageOf ? owner.__pageOf() : null;
          var root = rootSel === 'viewport' ? (page ? page.__host : null) : (MP.queryAll(owner, rootSel, false)[0] || null);
          var io = new IntersectionObserver(function (entries) {
            entries.forEach(function (en) {
              MP.safe(function () {
                cb({ id: en.target.id || '', dataset: en.target.__dataset || {}, intersectionRatio: en.intersectionRatio, intersectionRect: plainRect(en.intersectionRect), boundingClientRect: plainRect(en.boundingClientRect), relativeRect: plainRect(en.rootBounds), time: Date.now() });
              }, 'IntersectionObserver');
            });
          }, { root: root, rootMargin: margin, threshold: options.thresholds || [0] });
          targets.forEach(function (t) { io.observe(t); });
          list.push(io);
        }
        start();
        return api;
      },
      disconnect: function () { list.forEach(function (io) { io.disconnect(); }); list = []; }
    };
    return api;
  };
})();
