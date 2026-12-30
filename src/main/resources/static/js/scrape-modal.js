/**
 * 共享刮削弹窗（多源刮削 P3 前端，设计文档 §6.2）。
 *
 * 用法（game-list / platform-management / game-edit 三处复用）：
 *   ScrapeModal.open({
 *     title: '刮削游戏',
 *     baseRequest: { type: 'single', platformId: 1, gameIds: [10] }, // 可选 filters 等
 *     onSubmit: function (request, ctx) {},   // 可选；缺省 POST /api/media-jobs
 *     notify: function (message, type) {}     // 可选；缺省 window.showNotification / alert
 *   });
 *   ScrapeModal.close();
 *
 * 渲染逻辑：
 *  - 数据源下拉：GET /api/scrape-sources，仅显示有启用账号的源，默认上次选择（localStorage）或第一个；
 *  - 账号下拉：该源已启用账号（标签=备注名 + 默认标记），默认上次选择 / 默认账号 / 第一个；
 *  - 源专属选项区：按 options schema 动态渲染（group 折叠分组），选择按 source 分桶存 localStorage；
 *  - 媒体类型字段（mediaTypes）：上方提供「从模板预选」工具行（模板下拉 / 应用模板 / 清空），
 *    模板取自 GET /api/export/rules 每项的 mediaTypes（nomcourt）；
 *  - 公共区：覆盖已有媒体 / 保留本地数据 / 只更新文字（关媒体下载）。
 *  - 提交组装 MediaJobParams{source, accountId, ...common, options}，并同步顶层兼容字段。
 */
(function () {
  'use strict';

  var _domReady = false;
  var _ctx = null;

  // ==================== i18n 辅助 ====================

  /** descriptor 的点分 key（如 scrape.field.translatedName）转平铺 locale key（scrape_field_translated_name） */
  function snakeKey(key) {
    return String(key)
      .replace(/\./g, '_')
      .replace(/([a-z0-9])([A-Z])/g, '$1_$2')
      .toLowerCase();
  }

  /** 智能翻译：先直查 key，再尝试 snake_case（兼容平铺 locales），找不到返回 fallback */
  function t(key, fallback) {
    if (!key) return fallback != null ? fallback : '';
    if (typeof I18n !== 'undefined' && I18n && typeof I18n.t === 'function') {
      var v = I18n.t(key, key);
      if (v && v !== key) return v;
      var sk = snakeKey(key);
      if (sk !== key) {
        var v2 = I18n.t(sk, sk);
        if (v2 && v2 !== sk) return v2;
      }
    }
    return fallback != null ? fallback : key;
  }

  /** 媒体类型 nomcourt → 本地化标签（ml_box_2d / mt_box2d 等，找不到回退 nomcourt） */
  function mediaLabel(nomcourt) {
    if (!nomcourt) return '';
    var snake = String(nomcourt).toLowerCase().replace(/-/g, '_');
    var tries = ['ml_' + snake, 'mt_' + snake];
    if (typeof I18n !== 'undefined' && I18n && typeof I18n.t === 'function') {
      for (var i = 0; i < tries.length; i++) {
        var v = I18n.t(tries[i], tries[i]);
        if (v && v !== tries[i]) return v;
      }
    }
    return nomcourt;
  }

  function esc(s) {
    return String(s == null ? '' : s)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function $(id) {
    return document.getElementById(id);
  }

  function show(id) {
    var el = $(id);
    if (el) el.style.display = '';
  }

  function hide(id) {
    var el = $(id);
    if (el) el.style.display = 'none';
  }

  function setText(id, text) {
    var el = $(id);
    if (el) el.textContent = text;
  }

  // ==================== 通知 ====================

  function notifyTo(ctx, message, type) {
    if (ctx && typeof ctx.notify === 'function') {
      try {
        ctx.notify(message, type);
        return;
      } catch (e) {
        console.error('scrape-modal notify error:', e);
      }
    }
    if (typeof window.showNotification === 'function') {
      try {
        window.showNotification(message, type);
        return;
      } catch (e) { /* fallthrough */ }
    }
    if (typeof window.showToast === 'function') {
      try {
        window.showToast(message, type);
        return;
      } catch (e) { /* fallthrough */ }
    }
    alert(message);
  }

  // ==================== DOM 构建 ====================

  function ensureDom() {
    if (_domReady) return;
    var overlay = document.createElement('div');
    overlay.id = 'smOverlay';
    overlay.className = 'sm-overlay';
    overlay.innerHTML = [
      '<div class="sm-modal" role="dialog" aria-modal="true">',
      '  <div class="sm-header">',
      '    <h2 class="sm-title" id="smTitle"></h2>',
      '    <button type="button" class="sm-close" id="smCloseBtn" aria-label="close">&times;</button>',
      '  </div>',
      '  <div class="sm-body">',
      '    <div id="smLoading" class="sm-loading"></div>',
      '    <div id="smNoSources" class="sm-nosources" style="display:none;">',
      '      <p id="smNoSourcesText"></p>',
      '      <a class="sm-link" id="smGoSettings" href="/system-settings"></a>',
      '    </div>',
      '    <div id="smContent" style="display:none;">',
      '      <div class="sm-generic">',
      '        <div class="sm-field">',
      '          <label class="sm-label" id="smSourceLabel" for="smSourceSelect"></label>',
      '          <select class="sm-select" id="smSourceSelect"></select>',
      '        </div>',
      '        <div class="sm-field">',
      '          <label class="sm-label" id="smAccountLabel" for="smAccountSelect"></label>',
      '          <select class="sm-select" id="smAccountSelect"></select>',
      '        </div>',
      '      </div>',
      '      <p class="sm-source-desc" id="smSourceDesc" style="display:none;"></p>',
      '      <div class="sm-options" id="smOptionsArea"></div>',
      '      <div class="sm-common">',
      '        <div class="sm-common-title" id="smCommonTitle"></div>',
      '        <label class="sm-common-item"><input type="checkbox" id="smOverwrite"><span id="smOverwriteLabel"></span></label>',
      '        <label class="sm-common-item"><input type="checkbox" id="smPreserve"><span id="smPreserveLabel"></span></label>',
      '        <label class="sm-common-item"><input type="checkbox" id="smOnlyText"><span id="smOnlyTextLabel"></span></label>',
      '      </div>',
      '    </div>',
      '  </div>',
      '  <div class="sm-footer">',
      '    <button type="button" class="sm-btn sm-btn-secondary" id="smCancelBtn"></button>',
      '    <button type="button" class="sm-btn sm-btn-primary" id="smSubmitBtn"></button>',
      '  </div>',
      '</div>'
    ].join('');
    document.body.appendChild(overlay);

    $('smCloseBtn').addEventListener('click', close);
    $('smCancelBtn').addEventListener('click', close);
    overlay.addEventListener('mousedown', function (e) {
      if (e.target === overlay) close();
    });
    document.addEventListener('keydown', function (e) {
      if (e.key === 'Escape' && overlay.classList.contains('active')) close();
    });

    $('smSourceSelect').addEventListener('change', function () {
      if (!_ctx) return;
      saveOptions(); // 先保存旧源的选择
      selectSource(this.value);
    });
    $('smAccountSelect').addEventListener('change', function () {
      if (!_ctx || !_ctx.desc) return;
      localStorage.setItem('scrape_modal_account_' + _ctx.desc.sourceId, this.value);
    });
    $('smOverwrite').addEventListener('change', function () {
      localStorage.setItem('scrape_modal_overwrite', this.checked ? '1' : '0');
    });
    $('smPreserve').addEventListener('change', function () {
      localStorage.setItem('scrape_modal_preserve', this.checked ? '1' : '0');
    });
    $('smOnlyText').addEventListener('change', function () {
      localStorage.setItem('scrape_modal_only_text', this.checked ? '1' : '0');
      applyMediaOptionState();
    });
    $('smOptionsArea').addEventListener('change', function () {
      if (!_ctx) return;
      saveOptions();
      applyMediaOptionState();
    });
    $('smOptionsArea').addEventListener('click', function (e) {
      if (!_ctx) return;
      var target = e.target && e.target.closest ? e.target.closest('[data-sm-preset]') : null;
      if (!target) return;
      var action = target.getAttribute('data-sm-preset');
      if (action === 'apply') applyTemplatePreset(target);
      else if (action === 'clear') clearMediaPreset();
    });
    $('smSubmitBtn').addEventListener('click', doSubmit);

    _domReady = true;
  }

  function applyStaticI18n() {
    setText('smSourceLabel', t('scrape_modal_source', '数据源'));
    setText('smAccountLabel', t('scrape_modal_account', '账号'));
    setText('smCommonTitle', t('scrape_modal_common', '通用选项'));
    setText('smOverwriteLabel', t('scrape_overwrite', '覆盖已有媒体'));
    setText('smPreserveLabel', t('scrape_protect_existing', '保护已有数据（不覆盖已填写的字段）'));
    setText('smOnlyTextLabel', t('scrape_modal_only_text', '只更新文字（关闭媒体下载）'));
    setText('smCancelBtn', t('cancel', '取消'));
    setText('smSubmitBtn', t('start_scrape', '开始刮削'));
    setText('smGoSettings', t('scrape_modal_go_settings', '前往系统设置'));
    setText('smLoading', t('scrape_modal_loading', '加载中...'));
  }

  // ==================== 打开 / 关闭 ====================

  function open(opts) {
    opts = opts || {};
    ensureDom();
    _ctx = {
      title: opts.title || t('scrape_options', '刮削选项'),
      baseRequest: opts.baseRequest || {},
      onSubmit: typeof opts.onSubmit === 'function' ? opts.onSubmit : null,
      notify: typeof opts.notify === 'function' ? opts.notify : null,
      descriptors: [],
      accounts: [],
      available: [],
      templates: [],
      desc: null,
      submitting: false
    };
    applyStaticI18n();
    setText('smTitle', _ctx.title);
    $('smTitle').setAttribute('title', _ctx.title);
    show('smLoading');
    hide('smNoSources');
    hide('smContent');
    $('smOptionsArea').innerHTML = '';
    $('smOverlay').classList.add('active');
    $('smSubmitBtn').disabled = false;

    Promise.all([
      fetch('/api/scrape-sources').then(function (r) { return r.json(); }),
      fetch('/api/source-accounts').then(function (r) { return r.json(); }),
      // 导出模板列表（供媒体类型「从模板预选」，失败不阻塞弹窗）
      fetch('/api/export/rules').then(function (r) { return r.ok ? r.json() : []; }).catch(function () { return []; })
    ]).then(function (arr) {
      // 弹窗已关闭或重开时丢弃过期响应
      if (!_ctx || !$('smOverlay').classList.contains('active')) return;
      var srcResp = arr[0] || {};
      var accResp = arr[1] || {};
      var descriptors = (srcResp.success && Array.isArray(srcResp.data)) ? srcResp.data : [];
      var accounts = (accResp.success && Array.isArray(accResp.data)) ? accResp.data : [];
      _ctx.descriptors = descriptors;
      _ctx.accounts = accounts;
      _ctx.templates = Array.isArray(arr[2]) ? arr[2] : [];
      _ctx.available = descriptors.filter(function (d) {
        return accounts.some(function (a) { return a.source === d.sourceId && a.enabled; });
      });
      if (!_ctx.available.length) {
        showNoSources(null);
        return;
      }
      hide('smLoading');
      show('smContent');

      var sel = $('smSourceSelect');
      sel.innerHTML = _ctx.available.map(function (d) {
        return '<option value="' + esc(d.sourceId) + '">' + esc(d.displayName || d.sourceId) + '</option>';
      }).join('');
      var last = localStorage.getItem('scrape_modal_last_source');
      var initial = _ctx.available.find(function (d) { return d.sourceId === last; }) || _ctx.available[0];
      sel.value = initial.sourceId;

      $('smOverwrite').checked = localStorage.getItem('scrape_modal_overwrite') === '1';
      $('smPreserve').checked = localStorage.getItem('scrape_modal_preserve') === '1';
      $('smOnlyText').checked = localStorage.getItem('scrape_modal_only_text') === '1';

      selectSource(initial.sourceId);
    }).catch(function (err) {
      console.error('加载刮削源失败:', err);
      if (_ctx && $('smOverlay').classList.contains('active')) {
        showNoSources(t('scrape_modal_load_error', '加载刮削源失败') + (err && err.message ? '：' + err.message : ''));
      }
    });
  }

  function showNoSources(message) {
    hide('smLoading');
    hide('smContent');
    $('smNoSourcesText').textContent = message || t('scrape_modal_no_sources', '还没有可用的刮削源账号，请先到系统设置添加并启用账号。');
    show('smNoSources');
  }

  function close() {
    ensureDom();
    $('smOverlay').classList.remove('active');
    _ctx = null;
  }

  function isOpen() {
    return _domReady && $('smOverlay').classList.contains('active');
  }

  // ==================== 数据源 / 账号切换 ====================

  function selectSource(sourceId) {
    if (!_ctx) return;
    var desc = (_ctx.available || []).find(function (d) { return d.sourceId === sourceId; });
    if (!desc) return;
    _ctx.desc = desc;
    localStorage.setItem('scrape_modal_last_source', sourceId);

    // 源描述
    var descEl = $('smSourceDesc');
    var descText = desc.descriptionKey ? t(desc.descriptionKey, '') : '';
    if (descText && descText !== desc.descriptionKey) {
      descEl.textContent = descText;
      descEl.style.display = '';
    } else {
      descEl.style.display = 'none';
    }

    // 账号下拉（该源已启用账号）
    var accSel = $('smAccountSelect');
    var list = (_ctx.accounts || []).filter(function (a) {
      return a.source === sourceId && a.enabled;
    });
    accSel.innerHTML = list.map(function (a) {
      var label = a.label || ('#' + a.id);
      var badge = a.isDefault ? ' [' + t('scrape_modal_default_badge', '默认') + ']' : '';
      return '<option value="' + esc(String(a.id)) + '">' + esc(label + badge) + '</option>';
    }).join('');
    var savedAccId = localStorage.getItem('scrape_modal_account_' + sourceId);
    var chosen = list.find(function (a) { return String(a.id) === String(savedAccId); })
      || list.find(function (a) { return a.isDefault; })
      || list[0];
    if (chosen) {
      accSel.value = String(chosen.id);
    }

    renderOptions(desc);
    applyMediaOptionState();
  }

  // ==================== 选项渲染 ====================

  function savedOptionsKey(sourceId) {
    return 'scrape_modal_options_' + sourceId;
  }

  function loadSavedOptions(sourceId) {
    try {
      var raw = localStorage.getItem(savedOptionsKey(sourceId));
      if (!raw) return null;
      var parsed = JSON.parse(raw);
      return (parsed && typeof parsed === 'object') ? parsed : null;
    } catch (e) {
      return null;
    }
  }

  function fieldLabel(f) {
    return t(f.labelKey || '', f.key);
  }

  function choiceLabel(f, c) {
    if (c.labelKey) return t(c.labelKey, c.value);
    if (f.key === 'mediaTypes') return mediaLabel(c.value);
    return c.value;
  }

  /** 媒体类型字段上方的「从模板预选」工具行（模板下拉 / 应用模板 / 清空） */
  function buildPresetRow() {
    var templates = (_ctx && Array.isArray(_ctx.templates)) ? _ctx.templates : [];
    if (!templates.length) return '';
    var opts = '<option value="">' + esc(t('scrape_template_default_option', '选择导出模板...')) + '</option>';
    templates.forEach(function (tpl) {
      if (!tpl || !tpl.frontend) return;
      opts += '<option value="' + esc(tpl.frontend) + '">' + esc(tpl.name || tpl.frontend) + '</option>';
    });
    var presetLabel = t('scrape_template_preset', '从模板预选');
    return '<div class="sm-preset">'
      + '<span class="sm-preset-label">' + esc(presetLabel) + '</span>'
      + '<select class="sm-select sm-preset-select" data-sm-preset="select" aria-label="' + esc(presetLabel) + '">' + opts + '</select>'
      + '<button type="button" class="sm-btn sm-btn-secondary sm-preset-btn" data-sm-preset="apply">' + esc(t('btn_apply_template', '应用模板')) + '</button>'
      + '<button type="button" class="sm-btn sm-btn-secondary sm-preset-btn" data-sm-preset="clear">' + esc(t('btn_clear_selection', '清空')) + '</button>'
      + '</div>';
  }

  function renderField(f, saved) {
    var key = f.key;
    var label = fieldLabel(f);
    var hasSaved = saved && Object.prototype.hasOwnProperty.call(saved, key);
    var val = hasSaved ? saved[key] : undefined;
    var html = '';

    if (f.type === 'checkbox') {
      var checked = val === undefined || val === null ? !!f.defaultValue : !!val;
      return '<div class="sm-opt">'
        + '<label class="sm-opt-checkbox">'
        + '<input type="checkbox" data-sm-key="' + esc(key) + '" data-sm-type="checkbox"' + (checked ? ' checked' : '') + '>'
        + '<span>' + esc(label) + '</span>'
        + '</label></div>';
    }

    if (f.type === 'select') {
      var cur = val != null ? String(val) : (f.defaultValue != null ? String(f.defaultValue) : '');
      // 旧版保存值兼容：区域 es → sp；不在当前选项内的旧值回落默认项
      if (key === 'region' && cur === 'es') cur = 'sp';
      var hasChoice = (f.choices || []).some(function (c) { return String(c.value) === cur; });
      if (!hasChoice) {
        cur = f.defaultValue != null ? String(f.defaultValue)
          : ((f.choices && f.choices[0]) ? String(f.choices[0].value) : '');
      }
      html += '<div class="sm-opt"><div class="sm-opt-title">' + esc(label) + '</div>';
      html += '<select class="sm-select" data-sm-key="' + esc(key) + '" data-sm-type="select">';
      (f.choices || []).forEach(function (c) {
        html += '<option value="' + esc(c.value) + '"' + (String(c.value) === cur ? ' selected' : '') + '>'
          + esc(choiceLabel(f, c)) + '</option>';
      });
      html += '</select></div>';
      return html;
    }

    if (f.type === 'multiSelect') {
      var selected;
      if (Array.isArray(val)) {
        selected = val;
      } else if (Array.isArray(f.defaultValue)) {
        selected = f.defaultValue;
      } else if (key === 'fieldsToUpdate') {
        // 默认全选文字字段（与旧弹窗一致）
        selected = (f.choices || []).map(function (c) { return c.value; });
      } else {
        selected = [];
      }
      var selectedSet = {};
      selected.forEach(function (s) { selectedSet[String(s)] = true; });
      var isMedia = key === 'mediaTypes' || f.group === 'scrape.group.media';
      html += '<div class="sm-opt"><div class="sm-opt-title">' + esc(label) + '</div>';
      if (key === 'mediaTypes') html += buildPresetRow();
      html += '<div class="sm-chips' + (isMedia ? ' sm-media-grid' : '') + '" data-sm-key="' + esc(key) + '" data-sm-type="multiSelect">';
      (f.choices || []).forEach(function (c) {
        var ck = selectedSet[String(c.value)] ? ' checked' : '';
        html += '<label class="sm-chip"><input type="checkbox" value="' + esc(c.value) + '"' + ck + '>'
          + '<span>' + esc(choiceLabel(f, c)) + '</span></label>';
      });
      html += '</div></div>';
      return html;
    }

    if (f.type === 'number') {
      var nv = val != null ? val : (f.defaultValue != null ? f.defaultValue : '');
      return '<div class="sm-opt"><div class="sm-opt-title">' + esc(label) + '</div>'
        + '<input class="sm-input" type="number" data-sm-key="' + esc(key) + '" data-sm-type="number" value="' + esc(String(nv)) + '"></div>';
    }

    // text / password / 其它回退为 text
    var tv = val != null ? val : (f.defaultValue != null ? f.defaultValue : '');
    var inputType = f.type === 'password' ? 'password' : 'text';
    return '<div class="sm-opt"><div class="sm-opt-title">' + esc(label) + '</div>'
      + '<input class="sm-input" type="' + inputType + '" data-sm-key="' + esc(key) + '" data-sm-type="' + esc(f.type || 'text') + '" value="' + esc(String(tv)) + '"></div>';
  }

  function renderOptions(desc) {
    var area = $('smOptionsArea');
    var options = Array.isArray(desc.options) ? desc.options : [];
    if (!options.length) {
      area.innerHTML = '';
      return;
    }
    var saved = loadSavedOptions(desc.sourceId);

    // 按 group 分组（保持 schema 顺序）
    var groups = [];
    var byKey = {};
    options.forEach(function (f) {
      var gk = f.group || '';
      if (!byKey[gk]) {
        byKey[gk] = { key: gk, fields: [] };
        groups.push(byKey[gk]);
      }
      byKey[gk].fields.push(f);
    });

    var html = '';
    groups.forEach(function (g) {
      var title = g.key ? t(g.key, g.key) : t('scrape_modal_common', '通用选项');
      html += '<details class="sm-group" open' + (g.key ? ' data-sm-group="' + esc(g.key) + '"' : '') + '>';
      html += '<summary>' + esc(title) + '</summary><div class="sm-group-body">';
      g.fields.forEach(function (f) {
        html += renderField(f, saved);
      });
      html += '</div></details>';
    });
    area.innerHTML = html;
  }

  /** 从选项区 DOM 收集当前选择 */
  function collectOptions() {
    var area = $('smOptionsArea');
    var result = {};
    if (!area) return result;
    area.querySelectorAll('[data-sm-key]').forEach(function (el) {
      var key = el.getAttribute('data-sm-key');
      var type = el.getAttribute('data-sm-type');
      if (type === 'checkbox') {
        result[key] = !!el.checked;
      } else if (type === 'select') {
        result[key] = el.value;
      } else if (type === 'multiSelect') {
        result[key] = Array.prototype.slice.call(el.querySelectorAll('input[type="checkbox"]:checked'))
          .map(function (cb) { return cb.value; });
      } else if (type === 'number') {
        var n = parseInt(el.value, 10);
        result[key] = isNaN(n) ? null : n;
      } else {
        result[key] = el.value;
      }
    });
    return result;
  }

  function saveOptions() {
    if (!_ctx || !_ctx.desc) return;
    try {
      localStorage.setItem(savedOptionsKey(_ctx.desc.sourceId), JSON.stringify(collectOptions()));
    } catch (e) {
      /* ignore quota errors */
    }
  }

  /** 从模板预选：按模板声明的媒体类型勾选 mediaTypes 复选框 */
  function applyTemplatePreset(btn) {
    if (!_ctx) return;
    var area = $('smOptionsArea');
    var row = btn && btn.closest ? btn.closest('.sm-preset') : null;
    var sel = row ? row.querySelector('[data-sm-preset="select"]') : null;
    if (!sel || !sel.value) {
      notifyTo(_ctx, t('scrape_template_no_selection', '请先选择一个导出模板'), 'warning');
      return;
    }
    var tpl = null;
    (_ctx.templates || []).forEach(function (x) {
      if (!tpl && x && x.frontend === sel.value) tpl = x;
    });
    if (!tpl || !Array.isArray(tpl.mediaTypes)) return;

    // 取消「刮削全部媒体」，恢复手动勾选可用
    var allCb = area.querySelector('[data-sm-key="scrapeAllMedia"][data-sm-type="checkbox"]');
    if (allCb && allCb.checked) allCb.checked = false;

    var wrap = area.querySelector('[data-sm-key="mediaTypes"][data-sm-type="multiSelect"]');
    if (!wrap) return;

    // 清空现有勾选，再按模板勾选（模板类型与勾选框 value 均为 nomcourt）
    var boxes = Array.prototype.slice.call(wrap.querySelectorAll('input[type="checkbox"]'));
    boxes.forEach(function (cb) { cb.checked = false; });
    var wanted = {};
    tpl.mediaTypes.forEach(function (mt) {
      if (mt != null && !Object.prototype.hasOwnProperty.call(wanted, String(mt))) {
        wanted[String(mt)] = true;
      }
    });
    var applied = 0;
    boxes.forEach(function (cb) {
      if (Object.prototype.hasOwnProperty.call(wanted, cb.value)) {
        cb.checked = true;
        applied++;
      }
    });
    var total = Object.keys(wanted).length;
    var unmatched = Math.max(0, total - applied);

    saveOptions();
    applyMediaOptionState();

    if (applied > 0) {
      var msg = t('scrape_template_applied', '已按模板勾选 {0} 种媒体类型').replace('{0}', applied);
      if (unmatched > 0) {
        msg += ' · ' + t('scrape_template_unmatched', '{0} 种类型在刮削选项中不可用').replace('{0}', unmatched);
      }
      notifyTo(_ctx, msg, unmatched > 0 ? 'warning' : 'success');
    } else {
      notifyTo(_ctx, t('scrape_template_none_matched', '模板中的媒体类型与刮削选项无匹配项'), 'warning');
    }
  }

  /** 清空媒体类型勾选 */
  function clearMediaPreset() {
    if (!_ctx) return;
    var area = $('smOptionsArea');
    if (!area) return;
    var wrap = area.querySelector('[data-sm-key="mediaTypes"][data-sm-type="multiSelect"]');
    if (!wrap) return;
    wrap.querySelectorAll('input[type="checkbox"]').forEach(function (cb) { cb.checked = false; });
    saveOptions();
    applyMediaOptionState();
  }

  /** 只更新文字 / 全部媒体 勾选状态 → 联动禁用媒体相关控件 */
  function applyMediaOptionState() {
    var area = $('smOptionsArea');
    if (!area) return;
    var onlyText = $('smOnlyText').checked;
    var mediaGroups = area.querySelectorAll('.sm-group[data-sm-group="scrape.group.media"]');
    var mediaWrap = area.querySelector('[data-sm-key="mediaTypes"][data-sm-type="multiSelect"]');
    var allCb = area.querySelector('[data-sm-key="scrapeAllMedia"][data-sm-type="checkbox"]');

    // 先全部恢复可用
    mediaGroups.forEach(function (g) {
      g.querySelectorAll('input').forEach(function (inp) { inp.disabled = false; });
      // 模板预选工具行（下拉 / 按钮）同样受「只更新文字」联动
      g.querySelectorAll('.sm-preset select, .sm-preset button').forEach(function (el) { el.disabled = false; });
    });
    if (mediaWrap) mediaWrap.classList.remove('is-disabled');

    if (onlyText) {
      mediaGroups.forEach(function (g) {
        g.querySelectorAll('input').forEach(function (inp) { inp.disabled = true; });
        g.querySelectorAll('.sm-preset select, .sm-preset button').forEach(function (el) { el.disabled = true; });
      });
      if (mediaWrap) mediaWrap.classList.add('is-disabled');
      return;
    }
    if (allCb && allCb.checked && mediaWrap) {
      mediaWrap.classList.add('is-disabled');
      mediaWrap.querySelectorAll('input').forEach(function (inp) { inp.disabled = true; });
    }
  }

  // ==================== 提交 ====================

  function doSubmit() {
    if (!_ctx || _ctx.submitting) return;
    var ctx = _ctx;
    var desc = ctx.desc;
    if (!desc) return;

    var accountId = parseInt($('smAccountSelect').value, 10);
    if (!accountId) {
      notifyTo(ctx, t('scrape_modal_no_account', '请先选择账号'), 'error');
      return;
    }

    var onlyText = $('smOnlyText').checked;
    var overwrite = $('smOverwrite').checked;
    var preserve = $('smPreserve').checked;
    var options = collectOptions();

    // 只更新文字：强制关闭媒体
    if (onlyText) {
      if (Object.prototype.hasOwnProperty.call(options, 'scrapeAllMedia')) options.scrapeAllMedia = false;
      if (Object.prototype.hasOwnProperty.call(options, 'mediaTypes')) options.mediaTypes = [];
    }

    // 文字字段校验与 scrapeInfo 推导
    var textEnabled = true;
    if (Array.isArray(options.fieldsToUpdate)) {
      textEnabled = options.fieldsToUpdate.length > 0;
    }
    if (onlyText && !textEnabled) {
      notifyTo(ctx, t('scrape_modal_fields_required', '请至少选择一个要更新的文字字段'), 'error');
      return;
    }

    // 媒体校验（未勾选只更新文字时）
    var hasMediaOption = desc.supportsMedia !== false && (desc.options || []).some(function (f) {
      return f.key === 'scrapeAllMedia' || f.key === 'mediaTypes';
    });
    if (!onlyText && hasMediaOption) {
      var all = !!options.scrapeAllMedia;
      var mts = Array.isArray(options.mediaTypes) ? options.mediaTypes : [];
      if (!all && mts.length === 0) {
        notifyTo(ctx, t('scrape_modal_media_required',
          '请至少选择一种媒体类型，或勾选「刮削全部媒体」；只想更新文字请勾选「只更新文字」'), 'error');
        return;
      }
    }

    var scrapeInfo = textEnabled;

    // 顶层兼容字段（旧字段读取/任务清理兼容）
    var compat = {
      scrapeAllMedia: onlyText ? false : !!options.scrapeAllMedia,
      mediaTypes: (onlyText || options.scrapeAllMedia)
        ? [] : (Array.isArray(options.mediaTypes) ? options.mediaTypes : [])
    };
    if (options.language != null) compat.language = options.language;
    if (options.region != null) compat.region = options.region;
    if (Array.isArray(options.fieldsToUpdate)) compat.fieldsToUpdate = options.fieldsToUpdate;

    var request = Object.assign({}, ctx.baseRequest || {}, compat, {
      source: desc.sourceId,
      accountId: accountId,
      overwrite: overwrite,
      preserveLocalData: preserve,
      scrapeInfo: scrapeInfo,
      options: options
    });

    ctx.submitting = true;
    $('smSubmitBtn').disabled = true;

    var done = function () {
      ctx.submitting = false;
      if (_domReady && $('smSubmitBtn')) $('smSubmitBtn').disabled = false;
    };

    close();

    try {
      if (ctx.onSubmit) {
        var ret = ctx.onSubmit(request, ctx);
        if (ret && typeof ret.then === 'function') {
          ret.then(done, done);
        } else {
          done();
        }
      } else {
        defaultSubmit(request, ctx).then(done, done);
      }
    } catch (e) {
      done();
      console.error('提交刮削任务失败:', e);
      notifyTo(ctx, t('scrape_task_failed', '创建刮削任务失败: ') + (e && e.message ? e.message : e), 'error');
    }
  }

  function defaultSubmit(request, ctx) {
    return fetch('/api/media-jobs', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(request)
    }).then(function (response) {
      return response.json().then(function (result) {
        return { ok: response.ok, result: result || {} };
      }, function () {
        return { ok: response.ok, result: {} };
      });
    }).then(function (res) {
      var result = res.result || {};
      if (res.ok && result.success) {
        var msg = t('scrape_task_created', '刮削任务已创建，正在后台运行...');
        if (result.jobId) msg += ' #' + result.jobId;
        if (result.skipped > 0) {
          msg += ' · ' + t('md_job_skipped_dup', '跳过重复游戏') + ' ' + result.skipped;
        }
        notifyTo(ctx, msg, 'success');
      } else {
        notifyTo(ctx, t('scrape_task_failed', '创建刮削任务失败: ') + (result.message || ''), 'error');
      }
    }).catch(function (error) {
      console.error('刮削请求失败:', error);
      notifyTo(ctx, t('scrape_task_failed', '创建刮削任务失败: ') + (error && error.message ? error.message : error), 'error');
    });
  }

  // ==================== 导出 ====================

  window.ScrapeModal = {
    open: open,
    close: close,
    isOpen: isOpen
  };
  window.ScrapeI18n = {
    t: t,
    mediaLabel: mediaLabel,
    snakeKey: snakeKey
  };
})();
