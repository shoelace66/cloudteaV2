/* 知茶智坊 · 网页版外壳 —— 小程序内置组件的网页实现 */
(function () {
  'use strict';
  var MP = window.MP;
  var B = MP.builtins = MP.builtins || {};
  var STUB = 'H5 版本测试，该功能未开放';

  function reflect(el, name, value) {
    if (value == null || value === false || value === '') el.removeAttribute(name);
    else el.setAttribute(name, value === true ? '' : String(value));
  }
  function on(v) { return !!v && v !== 'false'; }
  function num(v, d) { var n = Number(v); return isFinite(n) ? n : d; }
  function prop(p, a, b) { return p[a] !== undefined ? p[a] : p[b]; }

  MP.assetURL = function (src, owner) {
    if (src == null || src === '' || src === false) return '';
    src = String(src);
    if (/^(https?:|data:|blob:|\/\/)/i.test(src)) return src;
    var p = src.charAt(0) === '/' ? src.slice(1) : MP.resolve((owner && owner.__path) || '', src);
    return MP.assets[p] || (MP.assetBase || '') + p;
  };

  /* image */
  B.image = {
    noChildren: true,
    create: function () {
      var el = document.createElement('wx-image'), img = document.createElement('img');
      img.draggable = false;
      img.alt = '';
      img.addEventListener('error', function () { if (img.getAttribute('src')) MP.fire(el, 'error', { errMsg: 'GET ' + img.src + ' failed' }); });
      img.addEventListener('load', function () { MP.fire(el, 'load', { width: img.naturalWidth, height: img.naturalHeight }); });
      el.appendChild(img);
      return el;
    },
    update: function (el, v) {
      var img = el.firstChild, src = MP.assetURL(v.props.src, v.owner);
      if ((img.getAttribute('src') || '') !== src) { if (src) img.setAttribute('src', src); else img.removeAttribute('src'); }
      el.setAttribute('mode', v.props.mode || 'scaleToFill');
    }
  };

  /* text */
  B.text = {
    create: function () { return document.createElement('wx-text'); },
    update: function (el, v) { reflect(el, 'selectable', on(prop(v.props, 'selectable', 'user-select'))); }
  };

  /* button */
  MP.openType = function (el, type) {
    if (type === 'chooseAvatar') {
      MP.pickFiles({ accept: 'image/*' }).then(function (files) {
        if (files[0]) MP.fire(el, 'chooseavatar', { avatarUrl: files[0].tempFilePath });
      });
      return;
    }
    if (type === 'share') {
      wx.setClipboardData({
        data: location.href,
        success: function () { MP.ui.toast({ title: '体验链接已复制，微信正式版支持直接转发卡片', icon: 'none', duration: 2200 }); },
        fail: function () { MP.ui.toast({ title: STUB + '（分享）', icon: 'none' }); }
      });
      return;
    }
    MP.ui.toast({ title: STUB, icon: 'none' });
  };
  B.button = {
    create: function () {
      var el = document.createElement('wx-button');
      el.setAttribute('role', 'button');
      el.addEventListener('click', function (e) {
        var cur = el.__v, p = cur.props;
        if (on(p.disabled)) { e.stopImmediatePropagation(); e.preventDefault(); return; }
        var ft = prop(p, 'form-type', 'formType');
        if (ft === 'submit' || ft === 'reset') { var form = el.closest('wx-form'); if (form) MP.formAction(form, ft); }
        var ot = prop(p, 'open-type', 'openType');
        if (ot) MP.openType(el, ot);
      });
      return el;
    },
    update: function (el, v) {
      var p = v.props;
      reflect(el, 'type', p.type);
      reflect(el, 'size', p.size);
      reflect(el, 'disabled', on(p.disabled));
      reflect(el, 'loading', on(p.loading));
      reflect(el, 'plain', on(p.plain));
    }
  };

  /* input / textarea */
  function fieldEvents(el, field, isArea) {
    field.addEventListener('input', function () {
      if (isArea) autoSize(el);
      var r = MP.fire(el, 'input', { value: field.value, cursor: field.selectionStart, keyCode: 0 });
      if (typeof r === 'string' || typeof r === 'number') field.value = String(r);
    });
    field.addEventListener('focus', function () { MP.fire(el, 'focus', { value: field.value, height: 0 }); });
    field.addEventListener('blur', function () { MP.fire(el, 'blur', { value: field.value, cursor: field.selectionStart }); });
    field.addEventListener('keydown', function (e) {
      if (e.key !== 'Enter' || e.isComposing || (isArea && !e.ctrlKey && !e.metaKey)) return;
      if (!isArea) e.preventDefault();
      MP.fire(el, 'confirm', { value: field.value });
    });
  }
  function fieldUpdate(el, field, v, ov) {
    var p = v.props, op = ov ? ov.props : {};
    var ml = p.maxlength == null ? 140 : num(p.maxlength, 140);
    if (ml >= 0) field.maxLength = ml; else field.removeAttribute('maxlength');
    var ph = p.placeholder == null ? '' : String(p.placeholder);
    if (field.placeholder !== ph) field.placeholder = ph;
    field.disabled = on(p.disabled);
    reflect(el, 'disabled', on(p.disabled));
    if (!ov || op.value !== p.value) {
      var value = p.value == null ? '' : String(p.value);
      if (field.value !== value) field.value = value;
    }
    var focus = on(p.focus) || on(p['auto-focus']);
    if (focus && (!ov || !(on(op.focus) || on(op['auto-focus'])))) setTimeout(function () { field.focus(); }, 30);
  }
  function autoSize(el) {
    var ta = el.firstChild;
    if (!el.hasAttribute('auto-height')) return;
    ta.style.height = 'auto';
    ta.style.height = ta.scrollHeight + 'px';
  }
  B.input = {
    noChildren: true,
    create: function () {
      var el = document.createElement('wx-input'), field = document.createElement('input');
      field.autocomplete = 'off';
      el.appendChild(field);
      fieldEvents(el, field, false);
      return el;
    },
    update: function (el, v, ov) {
      var field = el.firstChild, p = v.props;
      var type = on(p.password) || p.type === 'safe-password' ? 'password' : 'text';
      if (field.type !== type) field.type = type;
      field.inputMode = p.type === 'number' ? 'numeric' : p.type === 'digit' ? 'decimal' : 'text';
      fieldUpdate(el, field, v, ov);
    }
  };
  B.textarea = {
    noChildren: true,
    create: function () {
      var el = document.createElement('wx-textarea'), field = document.createElement('textarea');
      field.rows = 1;
      el.appendChild(field);
      fieldEvents(el, field, true);
      return el;
    },
    update: function (el, v, ov) {
      reflect(el, 'auto-height', on(v.props['auto-height']));
      fieldUpdate(el, el.firstChild, v, ov);
    },
    after: function (el) { autoSize(el); }
  };

  /* switch */
  B.switch = {
    noChildren: true,
    create: function () {
      var el = document.createElement('wx-switch');
      el.innerHTML = '<span class="wx-switch-input"></span>';
      el.setAttribute('role', 'switch');
      el.addEventListener('click', function () {
        if (on(el.__v.props.disabled)) return;
        el.__checked = !el.__checked;
        reflect(el, 'checked', el.__checked);
        el.setAttribute('aria-checked', String(el.__checked));
        MP.fire(el, 'change', { value: el.__checked });
      });
      return el;
    },
    update: function (el, v, ov) {
      var p = v.props;
      if (!ov || ov.props.checked !== p.checked) el.__checked = on(p.checked);
      reflect(el, 'checked', el.__checked);
      reflect(el, 'disabled', on(p.disabled));
      el.setAttribute('aria-checked', String(!!el.__checked));
      el.style.setProperty('--switch-color', p.color || '#04BE02');
    }
  };

  /* slider */
  B.slider = {
    noChildren: true,
    create: function () {
      var el = document.createElement('wx-slider');
      el.innerHTML = '<input type="range"><span class="wx-slider-value"></span>';
      var range = el.firstChild;
      range.addEventListener('input', function () { el.lastChild.textContent = range.value; MP.fire(el, 'changing', { value: Number(range.value) }); });
      range.addEventListener('change', function () { MP.fire(el, 'change', { value: Number(range.value) }); });
      return el;
    },
    update: function (el, v, ov) {
      var p = v.props, range = el.firstChild;
      range.min = num(p.min, 0);
      range.max = num(p.max, 100);
      range.step = num(p.step, 1);
      if (!ov || ov.props.value !== p.value) range.value = num(p.value, 0);
      range.disabled = on(p.disabled);
      el.style.setProperty('--slider-active', prop(p, 'activeColor', 'active-color') || p['selected-color'] || '#1aad19');
      el.lastChild.textContent = range.value;
      reflect(el, 'show-value', on(prop(p, 'show-value', 'showValue')));
    }
  };

  /* picker（这版只有普通选择器；日期、时间用浏览器自带的控件） */
  B.picker = {
    create: function () {
      var el = document.createElement('wx-picker');
      el.addEventListener('click', function () {
        var cur = el.__v;
        if (on(cur.props.disabled)) return;
        MP.ui.picker(cur.props).then(function (value) {
          if (value === null) { MP.fire(el, 'cancel', {}); return; }
          MP.fire(el, 'change', { value: value });
        });
      });
      return el;
    }
  };

  /* swiper */
  function swiperGo(el, index, source, animate) {
    var count = el.__track.children.length;
    if (!count) return;
    index = ((index % count) + count) % count;
    var changed = index !== el.__cur;
    el.__cur = index;
    var dur = animate === false ? 0 : num(el.__v.props.duration, 500);
    el.__track.style.transition = dur ? 'transform ' + dur + 'ms ease' : 'none';
    el.__track.style.transform = 'translateX(' + (-100 * index) + '%)';
    swiperDots(el);
    if (changed && source !== null) MP.fire(el, 'change', { current: index, currentItemId: '', source: source });
  }
  function swiperDots(el) {
    var p = el.__v.props, dots = el.__dots, count = el.__track.children.length;
    if (!on(p['indicator-dots']) || count < 2) { dots.innerHTML = ''; return; }
    if (dots.children.length !== count) { dots.innerHTML = ''; for (var i = 0; i < count; i++) dots.appendChild(document.createElement('i')); }
    for (var j = 0; j < count; j++) {
      dots.children[j].style.background = j === el.__cur ? (p['indicator-active-color'] || '#000') : (p['indicator-color'] || 'rgba(0,0,0,.3)');
    }
  }
  function swiperTimer(el) {
    clearInterval(el.__timer);
    var p = el.__v.props;
    if (!on(p.autoplay) || el.__track.children.length < 2) return;
    el.__timer = setInterval(function () {
      if (!document.body.contains(el) || el.__dragging) return;
      var count = el.__track.children.length;
      if (el.__cur + 1 >= count && !on(el.__v.props.circular)) return;
      swiperGo(el, el.__cur + 1, 'autoplay');
    }, Math.max(1000, num(p.interval, 5000)));
  }
  B.swiper = {
    create: function () {
      var el = document.createElement('wx-swiper');
      el.innerHTML = '<div class="wx-swiper-track"></div><div class="wx-swiper-dots"></div>';
      el.__track = el.firstChild;
      el.__dots = el.lastChild;
      el.__cur = 0;
      var startX = 0, dx = 0, moved = false, width = 1;
      el.addEventListener('pointerdown', function (e) {
        if (e.pointerType === 'mouse' && e.button !== 0) return;
        el.__dragging = true; moved = false; startX = e.clientX; dx = 0; width = el.clientWidth || 1;
        el.__track.style.transition = 'none';
      });
      el.addEventListener('pointermove', function (e) {
        if (!el.__dragging) return;
        dx = e.clientX - startX;
        if (Math.abs(dx) > 6) moved = true;
        if (moved) el.__track.style.transform = 'translateX(calc(' + (-100 * el.__cur) + '% + ' + dx + 'px))';
      });
      var end = function () {
        if (!el.__dragging) return;
        el.__dragging = false;
        var count = el.__track.children.length, next = el.__cur;
        if (moved && Math.abs(dx) > width * 0.18) next = el.__cur + (dx < 0 ? 1 : -1);
        if (!on(el.__v.props.circular)) next = Math.max(0, Math.min(count - 1, next));
        swiperGo(el, next, 'touch');
        swiperTimer(el);
      };
      el.addEventListener('pointerup', end);
      el.addEventListener('pointercancel', end);
      el.addEventListener('pointerleave', end);
      el.addEventListener('click', function (e) { if (moved) { e.stopPropagation(); e.preventDefault(); moved = false; } }, true);
      return el;
    },
    content: function (el) { return el.__track; },
    after: function (el, v, ov) {
      var p = v.props;
      if (!ov || ov.props.current !== p.current) {
        if (p.current != null) swiperGo(el, num(p.current, 0), '', !!ov);
        else swiperGo(el, el.__cur, null, false);
      } else swiperGo(el, el.__cur, null, false);
      if (!ov || ov.props.autoplay !== p.autoplay || ov.props.interval !== p.interval || ov.children.length !== v.children.length) swiperTimer(el);
    },
    destroy: function (el) { clearInterval(el.__timer); }
  };

  /* scroll-view */
  function scrollIntoView(el, id, smooth) {
    var target = null;
    try { target = el.querySelector('#' + CSS.escape(id)); } catch (e) { target = null; }
    if (!target) return;
    var box = el.getBoundingClientRect(), r = target.getBoundingClientRect(), scale = MP.scale || 1;
    var top = el.scrollTop + (r.top - box.top) / scale, left = el.scrollLeft + (r.left - box.left) / scale;
    el.scrollTo({ top: el.hasAttribute('scroll-y') ? top : el.scrollTop, left: el.hasAttribute('scroll-x') ? left : el.scrollLeft, behavior: smooth ? 'smooth' : 'auto' });
  }
  B['scroll-view'] = {
    create: function () {
      var el = document.createElement('wx-scroll-view'), lower = false, upper = false;
      el.addEventListener('scroll', function () {
        var p = el.__v.props, threshold = num(p['lower-threshold'], 50);
        MP.fire(el, 'scroll', { scrollLeft: el.scrollLeft, scrollTop: el.scrollTop, scrollHeight: el.scrollHeight, scrollWidth: el.scrollWidth, deltaX: 0, deltaY: 0 });
        var nearLow = el.hasAttribute('scroll-y') ? el.scrollTop + el.clientHeight >= el.scrollHeight - threshold : el.scrollLeft + el.clientWidth >= el.scrollWidth - threshold;
        if (nearLow && !lower) MP.fire(el, 'scrolltolower', {});
        lower = nearLow;
        var nearUp = (el.hasAttribute('scroll-y') ? el.scrollTop : el.scrollLeft) <= num(p['upper-threshold'], 50);
        if (nearUp && !upper) MP.fire(el, 'scrolltoupper', {});
        upper = nearUp;
      }, { passive: true });
      return el;
    },
    update: function (el, v) {
      reflect(el, 'scroll-x', on(prop(v.props, 'scroll-x', 'scrollX')));
      reflect(el, 'scroll-y', on(prop(v.props, 'scroll-y', 'scrollY')));
    },
    after: function (el, v, ov) {
      var p = v.props, op = ov ? ov.props : {};
      var into = p['scroll-into-view'], smooth = on(p['scroll-with-animation']);
      if (into && into !== op['scroll-into-view']) requestAnimationFrame(function () { scrollIntoView(el, String(into), smooth); });
      if (p['scroll-top'] != null && p['scroll-top'] !== op['scroll-top']) el.scrollTop = num(p['scroll-top'], 0);
      if (p['scroll-left'] != null && p['scroll-left'] !== op['scroll-left']) el.scrollLeft = num(p['scroll-left'], 0);
    }
  };

  /* canvas（type="2d"） */
  B.canvas = {
    noChildren: true,
    create: function () {
      var el = document.createElement('wx-canvas'), canvas = document.createElement('canvas');
      canvas.requestAnimationFrame = function (cb) { return window.requestAnimationFrame(cb); };
      canvas.cancelAnimationFrame = function (id) { window.cancelAnimationFrame(id); };
      canvas.createImage = function () { var img = new Image(); img.crossOrigin = 'anonymous'; return img; };
      el.appendChild(canvas);
      el.__node = canvas;
      return el;
    }
  };

  /* navigator */
  B.navigator = {
    create: function () {
      var el = document.createElement('wx-navigator');
      el.addEventListener('click', function () {
        var p = el.__v.props, type = p['open-type'] || 'navigate', url = p.url ? String(p.url) : '';
        if (type === 'navigateBack') wx.navigateBack({ delta: num(p.delta, 1) });
        else if (type === 'switchTab') wx.switchTab({ url: url });
        else if (type === 'redirect') wx.redirectTo({ url: url });
        else if (type === 'reLaunch') wx.reLaunch({ url: url });
        else if (type === 'exit') MP.ui.toast({ title: STUB, icon: 'none' });
        else if (url) wx.navigateTo({ url: url });
      });
      return el;
    }
  };

  /* form / label */
  function formFields(form, fn) {
    form.querySelectorAll('wx-input,wx-textarea,wx-switch,wx-slider,wx-picker').forEach(function (el) {
      var v = el.__v, name = v && v.props && v.props.name;
      if (name) fn(el, String(name), v);
    });
  }
  MP.formAction = function (form, type) {
    if (type === 'reset') {
      formFields(form, function (el) {
        if (el.tagName === 'WX-INPUT' || el.tagName === 'WX-TEXTAREA') el.firstChild.value = '';
        else if (el.tagName === 'WX-SWITCH') { el.__checked = false; el.removeAttribute('checked'); }
      });
      MP.fire(form, 'reset', {});
      return;
    }
    var value = {};
    formFields(form, function (el, name, v) {
      if (el.tagName === 'WX-INPUT' || el.tagName === 'WX-TEXTAREA') value[name] = el.firstChild.value;
      else if (el.tagName === 'WX-SWITCH') value[name] = !!el.__checked;
      else if (el.tagName === 'WX-SLIDER') value[name] = Number(el.firstChild.value);
      else value[name] = v.props.value;
    });
    MP.fire(form, 'submit', { value: value, formId: '' });
  };
  B.form = { create: function () { return document.createElement('wx-form'); } };
  B.label = {
    create: function () {
      var el = document.createElement('wx-label');
      el.addEventListener('click', function (e) {
        var p = el.__v.props, target = null;
        if (p.for) target = document.getElementById(String(p.for));
        if (!target) target = el.querySelector('wx-input,wx-textarea,wx-switch');
        if (!target || target.contains(e.target)) return;
        if (target.tagName === 'WX-SWITCH') target.click();
        else if (target.firstChild && target.firstChild.focus) target.firstChild.focus();
      });
      return el;
    }
  };
})();
