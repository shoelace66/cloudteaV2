/* 知茶智坊 · 网页版外壳 —— 微信样式的提示框：toast、loading、modal、actionSheet、picker、图片预览 */
(function () {
  'use strict';
  var MP = window.MP;
  var ui = MP.ui = {};
  var toastBox = null, toastTimer = null;

  function layer() { return document.getElementById('mp-layer'); }
  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }
  var ICONS = {
    success: '<svg viewBox="0 0 24 24" width="40" height="40"><path d="M5 12.5l4.5 4.5L19 7.5" fill="none" stroke="#fff" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/></svg>',
    error: '<svg viewBox="0 0 24 24" width="40" height="40"><path d="M7 7l10 10M17 7L7 17" fill="none" stroke="#fff" stroke-width="2.2" stroke-linecap="round"/></svg>',
    loading: '<span class="mp-spinner"></span>'
  };

  function clearToast() {
    clearTimeout(toastTimer);
    if (toastBox) { toastBox.remove(); toastBox = null; }
  }
  ui.toast = function (o) {
    o = o || {};
    clearToast();
    var icon = o.image ? 'image' : (o.icon || 'success');
    var wrap = el('div', 'mp-toast-wrap' + (o.mask ? ' mp-mask-clear' : ''));
    var box = el('div', 'mp-toast' + (icon === 'none' ? ' mp-toast--text' : ''));
    if (icon === 'image') { var img = el('img', 'mp-toast-image'); img.src = MP.assetURL(o.image); box.appendChild(img); }
    else if (icon !== 'none') { var i = el('div', 'mp-toast-icon'); i.innerHTML = ICONS[icon] || ICONS.success; box.appendChild(i); }
    box.appendChild(el('div', 'mp-toast-title', o.title || ''));
    wrap.appendChild(box);
    layer().appendChild(wrap);
    toastBox = wrap;
    if (!o.__keep) toastTimer = setTimeout(clearToast, Number(o.duration) > 0 ? Number(o.duration) : 1500);
  };
  ui.hideToast = clearToast;
  ui.loading = function (o) {
    o = o || {};
    ui.toast({ title: o.title || '加载中', icon: 'loading', mask: o.mask, __keep: true });
  };

  function sheetMask(onClose) {
    var mask = el('div', 'mp-mask');
    mask.addEventListener('click', function (e) { if (e.target === mask && onClose) onClose(); });
    layer().appendChild(mask);
    requestAnimationFrame(function () { mask.classList.add('mp-open'); });
    return mask;
  }
  function closeMask(mask) {
    mask.classList.remove('mp-open');
    setTimeout(function () { mask.remove(); }, 200);
  }

  ui.modal = function (o) {
    o = o || {};
    return new Promise(function (resolve) {
      var mask = sheetMask(null);
      var box = el('div', 'mp-modal');
      if (o.title) box.appendChild(el('div', 'mp-modal-title', o.title));
      var input = null;
      if (o.editable) {
        input = el('textarea', 'mp-modal-input');
        input.placeholder = o.placeholderText || '';
        input.value = o.content || '';
        box.appendChild(input);
      } else if (o.content) box.appendChild(el('div', 'mp-modal-content' + (o.title ? '' : ' mp-modal-content--only'), o.content));
      var foot = el('div', 'mp-modal-foot');
      function done(confirm) {
        closeMask(mask);
        resolve({ confirm: confirm, cancel: !confirm, content: input ? input.value : undefined });
      }
      if (o.showCancel !== false) {
        var c = el('button', 'mp-modal-btn', o.cancelText || '取消');
        c.style.color = o.cancelColor || '#000000';
        c.addEventListener('click', function () { done(false); });
        foot.appendChild(c);
      }
      var ok = el('button', 'mp-modal-btn mp-modal-btn--ok', o.confirmText || '确定');
      ok.style.color = o.confirmColor || '#576B95';
      ok.addEventListener('click', function () { done(true); });
      foot.appendChild(ok);
      box.appendChild(foot);
      mask.appendChild(box);
    });
  };

  ui.actionSheet = function (o) {
    o = o || {};
    return new Promise(function (resolve) {
      var mask = sheetMask(function () { finish(-1); });
      var sheet = el('div', 'mp-sheet');
      if (o.alertText) sheet.appendChild(el('div', 'mp-sheet-alert', o.alertText));
      (o.itemList || []).forEach(function (text, index) {
        var b = el('button', 'mp-sheet-item', text);
        if (o.itemColor) b.style.color = o.itemColor;
        b.addEventListener('click', function () { finish(index); });
        sheet.appendChild(b);
      });
      var cancel = el('button', 'mp-sheet-item mp-sheet-cancel', '取消');
      cancel.addEventListener('click', function () { finish(-1); });
      sheet.appendChild(cancel);
      mask.appendChild(sheet);
      var finished = false;
      function finish(index) { if (finished) return; finished = true; closeMask(mask); resolve(index); }
    });
  };

  // 普通选择器：从列表里选一项；日期、时间用浏览器自带控件
  ui.picker = function (p) {
    var mode = p.mode || 'selector';
    return new Promise(function (resolve) {
      var mask = sheetMask(function () { finish(null); });
      var sheet = el('div', 'mp-picker');
      var head = el('div', 'mp-picker-head');
      var cancel = el('button', 'mp-picker-cancel', '取消'), ok = el('button', 'mp-picker-ok', '确定');
      head.appendChild(cancel);
      head.appendChild(ok);
      sheet.appendChild(head);
      var getValue;
      if (mode === 'date' || mode === 'time') {
        var input = el('input', 'mp-picker-native');
        input.type = mode === 'time' ? 'time' : (p.fields === 'month' ? 'month' : 'date');
        if (p.start) input.min = p.start;
        if (p.end) input.max = p.end;
        input.value = p.value || '';
        sheet.appendChild(input);
        getValue = function () { return input.value || null; };
      } else if (mode === 'selector') {
        var range = Array.isArray(p.range) ? p.range : [], key = p['range-key'] || p.rangeKey;
        var current = Math.min(Math.max(0, Number(p.value) || 0), Math.max(0, range.length - 1));
        var list = el('div', 'mp-picker-list');
        range.forEach(function (item, index) {
          var label = key && item && typeof item === 'object' ? item[key] : item;
          var row = el('div', 'mp-picker-row' + (index === current ? ' mp-picker-row--on' : ''), label == null ? '' : String(label));
          row.addEventListener('click', function () {
            current = index;
            Array.prototype.forEach.call(list.children, function (r, i) { r.classList.toggle('mp-picker-row--on', i === index); });
          });
          list.appendChild(row);
        });
        if (!range.length) list.appendChild(el('div', 'mp-picker-empty', '没有可选项'));
        sheet.appendChild(list);
        setTimeout(function () { var on = list.children[current]; if (on && on.scrollIntoView) on.scrollIntoView({ block: 'center' }); }, 30);
        getValue = function () { return range.length ? current : null; };
      } else {
        MP.ui.toast({ title: 'H5 版本测试，该功能未开放', icon: 'none' });
        closeMask(mask);
        resolve(null);
        return;
      }
      mask.appendChild(sheet);
      var finished = false;
      function finish(value) { if (finished) return; finished = true; closeMask(mask); resolve(value); }
      cancel.addEventListener('click', function () { finish(null); });
      ok.addEventListener('click', function () { finish(getValue()); });
    });
  };

  ui.previewImage = function (urls, current) {
    var mask = sheetMask(function () { closeMask(mask); });
    mask.classList.add('mp-preview');
    var img = el('img', 'mp-preview-img');
    img.src = MP.assetURL(current || urls[0]);
    img.addEventListener('click', function () { closeMask(mask); });
    mask.appendChild(img);
  };
})();
