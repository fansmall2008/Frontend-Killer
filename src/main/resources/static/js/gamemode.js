/**
 * 游戏模式（/gamemode）前端控制器
 *
 * 三个视图（hash 路由）：
 *   #/games      游戏库：当前可游玩平台的游戏列表（搜索 / 分页 / 封面回退 / 单游戏设置入口）
 *   #/settings   系统设置：按机种（系统）配置默认核心、显示模式、BIOS 模式与文件、附加选项、全局 BIOS 与导入
 *   #/platforms  选择平台：启用 / 停用平台（BIOS 未就绪时弹窗提醒）
 *
 * 三层设置链路（优先级：游戏设置 > 平台设置 > 系统设置 > 内置默认）：
 *   - 系统设置页：直接渲染统一表单（scope=system）
 *   - 平台设置 / 游戏设置弹窗（#gmScopeModal）：复用同一套统一表单（scope=platform / game）
 *
 * 复用后端接口：
 *   GET    /api/gamemode/settings/platforms
 *   GET    /api/gamemode/settings/systems ，GET/PUT/DELETE /api/gamemode/settings/systems/{systemKey}
 *   PUT    /api/gamemode/settings/platforms/{platformId} ，DELETE 同上
 *   GET    /api/gamemode/settings/games/overrides?platformId=
 *   GET/PUT/DELETE /api/gamemode/settings/games/{gameId}
 *   POST   /api/gamemode/bios/upload ，/bios/assign ，/bios/system-upload ，/cores/upload
 *   GET    /api/gamelist/platforms/{platformId}/games?page=&pageSize=&search=
 */
(function () {
    'use strict';

    var API = '/api/gamemode';
    var PAGE_SIZE = 24;
    var LIMIT_ROWS = [2, 3, 4, 5, 6];
    var DEFAULT_LIMIT_ROWS = 3;
    var ALL_GAMES_PAGE_SIZE = 100000;
    var LS_CURRENT = 'gm_current_platform';
    var LS_SYSTEM = 'gm_settings_system';
    var LS_GAME_ROWS = 'gm_games_rows';
    var LS_FOLDERS_COLLAPSED = 'gm_folders_collapsed';
    var VIEWS = ['games', 'settings', 'platforms'];

    var BIOS_REQ = {
        required: { cls: 'danger', key: 'gm_bios_req_required', fb: '必需' },
        optional: { cls: 'muted', key: 'gm_bios_req_optional', fb: '可选' },
        conditional: { cls: 'warn', key: 'gm_bios_req_conditional', fb: '条件必需' },
        unspecified: { cls: 'muted', key: 'gm_bios_req_unspecified', fb: '未标注' }
    };

    var BIOS_VERIF = {
        verified: { cls: 'ok', key: 'gm_bios_verif_verified', fb: '已验证' },
        unverified: { cls: 'warn', key: 'gm_bios_verif_unverified', fb: '未验证' },
        unchecked: { cls: 'muted', key: 'gm_bios_verif_unchecked', fb: '未校验' },
        manual: { cls: 'info', key: 'gm_bios_verif_manual', fb: '手动指定' },
        missing: { cls: 'muted', key: 'gm_bios_verif_missing', fb: '缺失' }
    };

    var state = {
        platforms: [],
        currentPlatformId: null,
        systems: [],
        systemsLoaded: false,
        systemsLoading: false,
        settingsSystemKey: null,
        scopeModal: null,
        view: 'games',
        games: {
            platformId: null,
            page: 1,
            search: '',
            columns: 0,
            rows: DEFAULT_LIMIT_ROWS,
            pageSize: PAGE_SIZE,
            totalPages: 0,
            totalElements: 0,
            items: [],
            overrideIds: {},
            loading: false,
            error: null,
            requestSeq: 0
        },
        pendingEnableId: null,
        assign: null,
        pendingBiosSelect: null,
        pendingBiosProfile: null,
        settingsGlobal: false,
        globalBios: null,
        globalBiosLoading: false,
        globalImportReport: null,
        folders: [],
        folderCollapsed: {},
        folderModal: null,
        searchTimer: null,
        hover: { el: null, timer: null, token: 0, card: null, game: null },
        devicePlay: null
    };

    // ==================== 基础工具 ====================

    function t(key, fallback) {
        if (typeof I18n !== 'undefined' && I18n && typeof I18n.t === 'function') {
            return I18n.t(key, fallback || key);
        }
        return fallback || key;
    }

    function esc(value) {
        return String(value == null ? '' : value)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function fmt(tpl, args) {
        return String(tpl == null ? '' : tpl).replace(/\{(\d+)\}/g, function (m, i) {
            var v = args[Number(i)];
            return v == null ? '' : String(v);
        });
    }

    function byId(id) {
        return document.getElementById(id);
    }

    function toId(v) {
        return v == null ? null : String(v);
    }

    function intVal(v) {
        var n = Number(v);
        return isNaN(n) ? 0 : n;
    }

    function findPlatform(id) {
        var sid = toId(id);
        if (sid == null) return null;
        for (var i = 0; i < state.platforms.length; i++) {
            if (toId(state.platforms[i].platformId) === sid) return state.platforms[i];
        }
        return null;
    }

    function findSystem(key) {
        if (!key) return null;
        for (var i = 0; i < state.systems.length; i++) {
            if (state.systems[i] && state.systems[i].systemKey === key) return state.systems[i];
        }
        return null;
    }

    function sortedSystems() {
        return state.systems.slice().sort(function (a, b) {
            var pa = intVal(a && a.platformCount) > 0 ? 0 : 1;
            var pb = intVal(b && b.platformCount) > 0 ? 0 : 1;
            if (pa !== pb) return pa - pb;
            return String((a && (a.systemName || a.systemKey)) || '').localeCompare(String((b && (b.systemName || b.systemKey)) || ''));
        });
    }

    function replaceSystem(updated) {
        if (!updated || !updated.systemKey) return;
        for (var i = 0; i < state.systems.length; i++) {
            if (state.systems[i] && state.systems[i].systemKey === updated.systemKey) {
                state.systems[i] = updated;
                return;
            }
        }
        state.systems.push(updated);
    }

    function enabledPlatforms() {
        return state.platforms.filter(function (p) {
            return p && p.enabled && p.supported !== false;
        });
    }

    function currentPlatform() {
        var p = findPlatform(state.currentPlatformId);
        return p && p.enabled ? p : null;
    }

    function replacePlatform(updated) {
        if (!updated || updated.platformId == null) return;
        var sid = toId(updated.platformId);
        for (var i = 0; i < state.platforms.length; i++) {
            if (toId(state.platforms[i].platformId) === sid) {
                state.platforms[i] = updated;
                return;
            }
        }
        state.platforms.push(updated);
    }

    // ==================== 平台目录层次 ====================

    function folderIdOf(folder) {
        return (folder && folder.id != null) ? String(folder.id) : null;
    }

    function parentKey(value) {
        return (value == null || value === '') ? '' : String(value);
    }

    function findFolder(id) {
        var fid = toId(id);
        if (fid == null) return null;
        for (var i = 0; i < state.folders.length; i++) {
            if (folderIdOf(state.folders[i]) === fid) return state.folders[i];
        }
        return null;
    }

    function folderChildren(parentId) {
        var key = parentKey(parentId);
        var list = state.folders.filter(function (f) {
            return f && parentKey(f.parentId) === key;
        });
        list.sort(function (a, b) {
            var sa = intVal(a.sortOrder);
            var sb = intVal(b.sortOrder);
            if (sa !== sb) return sa - sb;
            var ia = intVal(a.id);
            var ib = intVal(b.id);
            if (ia !== ib) return ia - ib;
            return String(a.name || '').localeCompare(String(b.name || ''));
        });
        return list;
    }

    /** 某目录的全部后代目录（不含自身） */
    function folderDescendants(folderId) {
        var result = [];
        var fid = toId(folderId);
        function walk(parentId) {
            folderChildren(parentId).forEach(function (child) {
                result.push(child);
                walk(folderIdOf(child));
            });
        }
        walk(fid);
        return result;
    }

    /** 从根到该目录的路径文本，如 FBA / Capcom */
    function folderPathText(folder) {
        var parts = [];
        var cursor = folder;
        var guard = 0;
        while (cursor && guard < 32) {
            parts.unshift(String(cursor.name || ''));
            cursor = cursor.parentId != null ? findFolder(cursor.parentId) : null;
            guard++;
        }
        return parts.join(' / ');
    }

    function platformFolderId(p) {
        return toId(p && p.folderId);
    }

    /** 平台按所属目录分组：key 为目录 ID，空字符串表示未归类（含指向不存在目录的容错） */
    function groupPlatformsByFolder() {
        var map = {};
        var known = {};
        state.folders.forEach(function (f) {
            var fid = folderIdOf(f);
            if (fid) known[fid] = true;
        });
        state.platforms.forEach(function (p) {
            var fid = platformFolderId(p);
            var key = (fid && known[fid]) ? fid : '';
            if (!map[key]) map[key] = [];
            map[key].push(p);
        });
        return map;
    }

    function sortedPlatforms(list) {
        return (list || []).slice().sort(function (a, b) {
            var ea = a.enabled ? 0 : 1;
            var eb = b.enabled ? 0 : 1;
            if (ea !== eb) return ea - eb;
            return String(a.platformName || '').localeCompare(String(b.platformName || ''));
        });
    }

    /** 目录下拉框选项：topLabelKey 非空时包含「顶层/未归类」空值选项；excludeId 排除自身及后代 */
    function folderOptionsHtml(selectedId, excludeId, topLabelKey, topLabelFallback) {
        var exclude = {};
        if (excludeId != null) {
            exclude[toId(excludeId)] = true;
            folderDescendants(excludeId).forEach(function (f) {
                exclude[folderIdOf(f)] = true;
            });
        }
        var sel = (selectedId == null || selectedId === '') ? '' : toId(selectedId);
        var html = '';
        if (topLabelKey) {
            html += '<option value=""' + (sel === '' ? ' selected' : '') + '>' +
                esc(t(topLabelKey, topLabelFallback || '')) + '</option>';
        }
        function walk(parentId, depth) {
            folderChildren(parentId).forEach(function (f) {
                var fid = folderIdOf(f);
                if (!fid || exclude[fid]) return;
                var indent = depth > 0 ? new Array(depth + 1).join('\u3000') : '';
                html += '<option value="' + esc(fid) + '"' + (fid === sel ? ' selected' : '') + '>' +
                    esc(indent + '📁 ' + (f.name || '')) + '</option>';
                walk(fid, depth + 1);
            });
        }
        walk(null, 0);
        return html;
    }

    function loadFolderCollapsed() {
        try {
            var raw = localStorage.getItem(LS_FOLDERS_COLLAPSED);
            var parsed = raw ? JSON.parse(raw) : null;
            if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) return parsed;
        } catch (e) { /* ignore */ }
        return {};
    }

    function saveFolderCollapsed() {
        try {
            localStorage.setItem(LS_FOLDERS_COLLAPSED, JSON.stringify(state.folderCollapsed || {}));
        } catch (e) { /* ignore */ }
    }

    function isFolderCollapsed(folderId) {
        var fid = toId(folderId);
        return !!(fid && state.folderCollapsed && state.folderCollapsed[fid]);
    }

    async function fetchJson(url, options) {
        var opts = Object.assign({ headers: { 'Accept': 'application/json' } }, options || {});
        var res = await fetch(url, opts);
        var data = null;
        try {
            data = await res.json();
        } catch (e) {
            data = null;
        }
        if (!res.ok) {
            var msg = (data && (data.message || data.error)) || ('HTTP ' + res.status);
            var err = new Error(msg);
            err.status = res.status;
            err.data = data;
            throw err;
        }
        return data || {};
    }

    function showToast(message, type) {
        if (!message) return;
        var wrap = byId('gmToastWrap');
        if (!wrap) {
            wrap = document.createElement('div');
            wrap.id = 'gmToastWrap';
            wrap.className = 'gm-toast-wrap';
            document.body.appendChild(wrap);
        }
        var el = document.createElement('div');
        el.className = 'gm-toast' + (type ? ' gm-toast-' + type : '');
        el.textContent = message;
        wrap.appendChild(el);
        setTimeout(function () {
            el.style.opacity = '0';
            setTimeout(function () {
                if (el.parentNode) el.parentNode.removeChild(el);
            }, 320);
        }, 3200);
    }

    function openModal(id) {
        var el = byId(id);
        if (el) el.classList.add('open');
    }

    function closeModal(id) {
        var el = byId(id);
        if (el) el.classList.remove('open');
        if (id === 'gmDeviceModal') {
            stopDevicePlay();
        }
        if (id === 'gmScopeModal' && state.scopeModal) {
            state.scopeModal = null;
            refreshViewsAfterChange();
        }
    }

    function closeAllModals() {
        var hadScope = false;
        document.querySelectorAll('.gm-modal-overlay.open').forEach(function (el) {
            el.classList.remove('open');
            if (el.id === 'gmScopeModal') hadScope = true;
            if (el.id === 'gmDeviceModal') stopDevicePlay();
        });
        if (hadScope && state.scopeModal) {
            state.scopeModal = null;
            refreshViewsAfterChange();
        }
    }

    // ==================== BIOS 状态与平台数据 ====================

    function biosStatusOf(p) {
        return (p && p.biosStatus) || null;
    }

    function platformWarnings(p) {
        return (p && Array.isArray(p.warnings)) ? p.warnings : [];
    }

    function warningCodes(p) {
        return platformWarnings(p).map(function (w) {
            return w && w.code;
        }).filter(Boolean);
    }

    /** 平台 BIOS 状态徽标：{ cls: 圆点/徽标样式, text: 文案 } */
    function biosBadge(p) {
        if (!p || p.supported === false) {
            return { cls: 'muted', text: t('gm_platforms_unsupported_short', '未支持') };
        }
        if (!p.hasBiosTable) {
            return { cls: 'ok', text: t('gm_bios_not_needed', '无需 BIOS') };
        }
        var st = biosStatusOf(p);
        var codes = warningCodes(p);
        if ((st && st.biosRequiredSatisfied === false) || codes.indexOf('MISSING_REQUIRED_BIOS') >= 0) {
            return { cls: 'danger', text: t('gm_bios_missing_required', '缺少必需 BIOS') };
        }
        if (st && intVal(st.satisfiedEntryCount) > 0) {
            if (intVal(st.unverifiedEntryCount) > 0) {
                return { cls: 'warn', text: t('gm_bios_ready_unverified', 'BIOS 已安装（部分未验证）') };
            }
            return { cls: 'ok', text: t('gm_bios_ready', 'BIOS 已就绪') };
        }
        if (codes.indexOf('NO_BIOS_INSTALLED') >= 0) {
            return { cls: 'warn', text: t('gm_bios_not_installed', '尚未安装 BIOS') };
        }
        return { cls: 'muted', text: t('gm_bios_optional', 'BIOS 可选 / 未安装') };
    }

    /** 需要 BIOS 但尚未就绪：启用时需弹窗提醒 */
    function needsBiosReminder(p) {
        if (!p || p.supported === false || !p.hasBiosTable) return false;
        var st = biosStatusOf(p);
        if (st && st.biosRequiredSatisfied === false) return true;
        var codes = warningCodes(p);
        return codes.indexOf('MISSING_REQUIRED_BIOS') >= 0 || codes.indexOf('NO_BIOS_INSTALLED') >= 0;
    }

    function biosWarningText(p) {
        var relevant = ['MISSING_REQUIRED_BIOS', 'NO_BIOS_INSTALLED', 'BIOS_HASH_MISMATCH'];
        var warnings = platformWarnings(p);
        for (var i = 0; i < warnings.length; i++) {
            var w = warnings[i];
            if (w && relevant.indexOf(w.code) >= 0 && w.message) return w.message;
        }
        var st = biosStatusOf(p);
        if (st && Array.isArray(st.warnings)) {
            for (var j = 0; j < st.warnings.length; j++) {
                if (st.warnings[j] && st.warnings[j].message) return st.warnings[j].message;
            }
        }
        return t('gm_bios_not_installed', '尚未安装 BIOS');
    }

    /** 该平台的 BIOS 是否全部为可选项（没有必需/条件必需 BIOS，不安装也能正常游玩） */
    function platformBiosOptional(p) {
        if (!p || p.supported === false || !p.hasBiosTable) return false;
        var st = biosStatusOf(p);
        if (st && st.biosRequiredSatisfied === false) return false;
        var groups = (p.settings && Array.isArray(p.settings.biosGroups)) ? p.settings.biosGroups : [];
        if (groups.length) {
            for (var i = 0; i < groups.length; i++) {
                if (groups[i] && groups[i].required) return false;
            }
            return true;
        }
        var entries = (st && Array.isArray(st.entries)) ? st.entries : [];
        if (!entries.length) return false;
        for (var j = 0; j < entries.length; j++) {
            var req = entries[j] && entries[j].requirement;
            if (req === 'required' || req === 'conditional') return false;
        }
        return true;
    }

    /** BIOS 条目红黄绿灯：绿=已安装且 MD5 一致或无官方 MD5；黄=MD5 不一致/手动指定；红=缺失/未安装 */
    function biosLightCls(item) {
        if (!item) return 'red';
        if (item.installed === false || item.satisfied === false) return 'red';
        var ver = item.verification;
        if (ver === 'verified' || ver === 'unchecked') return 'green';
        if (ver === 'unverified' || ver === 'manual') return 'yellow';
        if (ver === 'missing') return 'red';
        if (item.hashMatch === true) return 'green';
        if (item.hashMatch === false) return 'yellow';
        return 'green';
    }

    function globalBiosBadgeCls() {
        var enabled = enabledPlatforms();
        if (!enabled.length) return 'muted';
        var hasDanger = false;
        var hasWarn = false;
        var hasOk = false;
        enabled.forEach(function (p) {
            var b = biosBadge(p);
            if (b.cls === 'danger') hasDanger = true;
            else if (b.cls === 'warn') hasWarn = true;
            else if (b.cls === 'ok') hasOk = true;
        });
        if (hasDanger) return 'danger';
        if (hasWarn) return 'warn';
        return hasOk ? 'ok' : 'muted';
    }

    async function refreshPlatforms() {
        try {
            var data = await fetchJson(API + '/settings/platforms');
            // 仅保留 EmulatorJS 支持的机种平台（后端已过滤，此处防御性兜底）
            state.platforms = (Array.isArray(data.platforms) ? data.platforms : []).filter(function (p) {
                return p && p.supported;
            });
            state.folders = Array.isArray(data.folders) ? data.folders : [];
            reconcileSelection();
            return true;
        } catch (e) {
            console.error('gamemode: 加载平台列表失败', e);
            showToast(t('gm_platforms_load_failed', '平台列表加载失败'), 'error');
            return false;
        }
    }

    /** 校正当前平台选择（必须已启用或存在于列表） */
    function reconcileSelection() {
        var enabled = enabledPlatforms();
        var cur = findPlatform(state.currentPlatformId);
        if (!cur || !cur.enabled) {
            var saved = localStorage.getItem(LS_CURRENT);
            var match = null;
            if (saved) {
                for (var i = 0; i < enabled.length; i++) {
                    if (toId(enabled[i].platformId) === toId(saved)) { match = enabled[i]; break; }
                }
            }
            if (!match && enabled.length) match = enabled[0];
            state.currentPlatformId = match ? match.platformId : null;
            if (match) localStorage.setItem(LS_CURRENT, toId(match.platformId));
        }
    }

    // ==================== 侧边栏 ====================

    function renderSidebar() {
        document.querySelectorAll('.gm-nav-item[data-nav]').forEach(function (a) {
            a.classList.toggle('active', a.getAttribute('data-nav') === state.view);
        });
        var box = byId('gmSidebarPlatforms');
        if (!box) return;
        var enabled = enabledPlatforms();
        if (!enabled.length) {
            box.innerHTML = '<a class="gm-side-empty" href="#/platforms">' +
                esc(t('gm_side_no_platform', '尚未选择平台，点击前往选择')) + '</a>';
            return;
        }
        var curId = toId(state.currentPlatformId);
        box.innerHTML = enabled.map(function (p) {
            var b = biosBadge(p);
            var active = toId(p.platformId) === curId ? ' active' : '';
            var warn = needsBiosReminder(p)
                ? '<span class="gm-side-warn" title="' + esc(b.text) + '">⚠</span>'
                : '';
            return '<button type="button" class="gm-side-item' + active + '" data-action="side-platform" data-platform-id="' +
                esc(toId(p.platformId)) + '">' +
                '<span class="gm-side-dot ' + b.cls + '" title="' + esc(b.text) + '"></span>' +
                '<span class="gm-side-name">' + esc(p.platformName || '') + '</span>' + warn +
                '</button>';
        }).join('');
    }

    // ==================== 视图 1：选择平台 ====================

    function platformCardHtml(p) {
        var b = biosBadge(p);
        var enabled = !!p.enabled;
        var systemText = p.supported
            ? [p.systemName || '', p.systemKey || ''].filter(Boolean).join(' · ')
            : t('gm_platforms_unsupported', 'EmulatorJS 不支持该平台对应机种');
        var reminder = needsBiosReminder(p)
            ? '<span class="gm-platform-warn-text">⚠ ' + esc(t('gm_platforms_bios_reminder', '需要 BIOS 但尚未就绪，启用后请在游戏设置中导入')) + '</span>'
            : '';
        var actions = '';
        if (p.supported) {
            actions += enabled
                ? '<button type="button" class="gm-btn gm-btn-sm" data-action="disable" data-platform-id="' + esc(toId(p.platformId)) + '">' +
                    esc(t('gm_platforms_disable', '移出我的平台')) + '</button>'
                : '<button type="button" class="gm-btn gm-btn-primary gm-btn-sm" data-action="enable" data-platform-id="' + esc(toId(p.platformId)) + '">' +
                    esc(t('gm_platforms_enable', '设为可游玩')) + '</button>';
            actions += '<button type="button" class="gm-btn gm-btn-sm" data-action="configure" data-platform-id="' + esc(toId(p.platformId)) + '">' +
                esc(t('gm_platform_settings', '平台设置')) + '</button>';
        }
        var iconInner;
        if (!p.supported) {
            iconInner = '🚫';
        } else if (p.scraperSystemId != null) {
            var iconBase = '/scraper/system/' + encodeURIComponent(String(p.scraperSystemId)) + '/wor/icon/icon';
            iconInner = '<img class="gm-platform-icon-img" src="' + iconBase + '.png" data-base="' + esc(iconBase) + '" data-ext="png" alt="" loading="lazy" onerror="GM.onPlatformIconError(this)">' +
                '<span class="gm-platform-icon-fallback" style="display:none">🎮</span>';
        } else {
            iconInner = '🎮';
        }
        return '<article class="gm-platform-card ' + (enabled ? 'enabled' : 'disabled') + '">' +
            '<div class="gm-platform-top">' +
                '<div class="gm-platform-icon">' + iconInner + '</div>' +
                '<div class="gm-platform-names">' +
                    '<div class="gm-platform-name" title="' + esc(p.platformName || '') + '">' + esc(p.platformName || '') + '</div>' +
                    '<div class="gm-platform-sys">' + esc(systemText) + '</div>' +
                '</div>' +
                (enabled ? '<span class="gm-badge gm-badge-info">' + esc(t('gm_platforms_enabled', '已启用')) + '</span>' : '') +
            '</div>' +
            '<div class="gm-platform-meta">' +
                '<span class="gm-badge gm-badge-' + b.cls + '">' + esc(b.text) + '</span>' + reminder +
            '</div>' +
            (actions ? '<div class="gm-platform-actions">' + actions + '</div>' : '') +
            '</article>';
    }

    function renderPlatformsView() {
        var box = byId('gmPlatformGrid');
        if (!box) return;
        if (!state.platforms.length) {
            box.innerHTML = '<div class="gm-empty">' +
                '<div class="gm-empty-icon">🧩</div>' +
                '<div class="gm-empty-text">' + esc(t('gm_platforms_empty_supported', '还没有 EmulatorJS 支持的平台。请先在整理模式的平台管理中为平台绑定受支持的机种。')) + '</div>' +
                '<a class="gm-btn gm-btn-primary" href="/curator/platform-management">' + esc(t('gm_platforms_to_curator', '前往平台管理')) + '</a>' +
                '</div>';
            return;
        }
        if (!state.folders.length) {
            box.innerHTML = '<div class="gm-platform-grid">' +
                sortedPlatforms(state.platforms).map(platformCardHtml).join('') + '</div>';
            return;
        }
        var byFolder = groupPlatformsByFolder();
        var html = '';
        function folderTotal(folder) {
            var fid = folderIdOf(folder);
            var total = (byFolder[fid] || []).length;
            folderChildren(fid).forEach(function (child) { total += folderTotal(child); });
            return total;
        }
        function renderSection(folder) {
            var fid = folderIdOf(folder);
            var children = folderChildren(fid);
            var direct = sortedPlatforms(byFolder[fid] || []);
            var total = folderTotal(folder);
            if (!total) return '';
            var collapsed = isFolderCollapsed(fid);
            var out = '<section class="gm-platform-folder-section">' +
                '<div class="gm-platform-folder-head">' +
                    '<button type="button" class="gm-folder-toggle" data-action="folder-toggle" data-folder-id="' + esc(fid) + '">' +
                        (collapsed ? '▸' : '▾') + '</button>' +
                    '<span class="gm-folder-icon">' + (collapsed ? '📁' : '📂') + '</span>' +
                    '<span class="gm-platform-folder-name" title="' + esc(folderPathText(folder)) + '">' + esc(folder.name || '') + '</span>' +
                    '<span class="gm-folder-count">' + total + '</span>' +
                '</div>';
            if (!collapsed) {
                if (direct.length) {
                    out += '<div class="gm-platform-grid gm-platform-folder-cards">' + direct.map(platformCardHtml).join('') + '</div>';
                }
                var sub = children.map(renderSection).filter(Boolean).join('');
                if (sub) {
                    out += '<div class="gm-platform-folder-children">' + sub + '</div>';
                }
            }
            out += '</section>';
            return out;
        }
        folderChildren(null).forEach(function (root) {
            html += renderSection(root);
        });
        var ungrouped = sortedPlatforms(byFolder[''] || []);
        if (ungrouped.length) {
            html += '<section class="gm-platform-folder-section gm-platform-ungrouped">' +
                '<div class="gm-platform-folder-head">' +
                    '<span class="gm-platform-folder-name">' + esc(t('gm_folder_ungrouped', '未归类')) + '</span>' +
                    '<span class="gm-folder-count">' + ungrouped.length + '</span>' +
                '</div>' +
                '<div class="gm-platform-grid">' + ungrouped.map(platformCardHtml).join('') + '</div>' +
                '</section>';
        }
        if (!html) {
            html = '<div class="gm-platform-grid">' +
                sortedPlatforms(state.platforms).map(platformCardHtml).join('') + '</div>';
        }
        box.innerHTML = html;
    }

    function handleEnableClick(id) {
        var p = findPlatform(id);
        if (!p || !p.supported) return;
        if (needsBiosReminder(p)) {
            state.pendingEnableId = p.platformId;
            var msg = byId('gmBiosWarnMsg');
            if (msg) {
                msg.textContent = fmt(
                    t('gm_bios_warn_msg', '所选平台「{0}」的 BIOS 尚未就绪（{1}）。启用后仍可浏览游戏列表，但运行游戏前需要先导入 BIOS；您可以继续启用，稍后在平台设置中导入。'),
                    [p.platformName || '', biosWarningText(p)]
                );
            }
            openModal('gmBiosWarnModal');
            return;
        }
        savePlatformEnabled(p.platformId, true);
    }

    async function savePlatformEnabled(platformId, enable) {
        try {
            var data = await fetchJson(API + '/settings/platforms/' + encodeURIComponent(toId(platformId)), {
                method: 'PUT',
                headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
                body: JSON.stringify({ enabled: !!enable })
            });
            if (data.platform) replacePlatform(data.platform);
            if (enable) {
                state.currentPlatformId = platformId;
                localStorage.setItem(LS_CURRENT, toId(platformId));
                state.games.search = '';
            }
            reconcileSelection();
            refreshViewsAfterChange();
            showToast(t(enable ? 'gm_platforms_enabled_toast' : 'gm_platforms_disabled_toast',
                enable ? '已启用该平台' : '已移出该平台'), 'success');
            return true;
        } catch (e) {
            showToast(t('gm_settings_save_failed', '保存失败：') + (e.message || ''), 'error');
            return false;
        }
    }

    function refreshViewsAfterChange() {
        renderSidebar();
        renderPlatformsView();
        if (state.scopeModal) {
            renderScopeModal();
            if (state.view === 'games') ensureGamesForCurrent();
            return;
        }
        if (state.view === 'settings') renderSettingsView();
        else if (state.view === 'games') ensureGamesForCurrent();
    }

    // ==================== 路由 ====================

    function parseView() {
        var hash = (location.hash || '').replace(/^#\/?/, '').split('?')[0];
        return VIEWS.indexOf(hash) >= 0 ? hash : null;
    }

    function defaultView() {
        return enabledPlatforms().length ? 'games' : 'platforms';
    }

    function navigate(view) {
        if (VIEWS.indexOf(view) < 0) view = defaultView();
        if (parseView() === view) {
            applyView(view);
        } else {
            location.hash = '#/' + view;
        }
    }

    function viewSectionId(view) {
        return 'gmView' + view.charAt(0).toUpperCase() + view.slice(1);
    }

    function updateTopbarTitle() {
        var el = byId('gmTopbarTitle');
        if (!el) return;
        var titles = {
            games: t('gm_nav_library', '游戏库'),
            settings: t('gm_nav_settings', '系统设置'),
            platforms: t('gm_nav_platforms', '选择平台')
        };
        el.textContent = 'GAME MODE · ' + (titles[state.view] || '');
    }

    function applyView(view) {
        if (VIEWS.indexOf(view) < 0) view = defaultView();
        state.view = view;
        hideGameHoverPreview();
        if (view === 'settings') state.settingsGlobal = false;
        VIEWS.forEach(function (v) {
            var sec = byId(viewSectionId(v));
            if (sec) sec.classList.toggle('active', v === view);
        });
        renderSidebar();
        updateTopbarTitle();
        if (view === 'platforms') renderPlatformsView();
        else if (view === 'settings') {
            renderSettingsView();
            if (!state.systemsLoaded) {
                refreshSystems(false).then(function () {
                    if (state.view === 'settings') renderSettingsView();
                });
            }
        } else ensureGamesForCurrent();
    }

    // ==================== 视图 2：游戏库 ====================

    function loadRowsPref() {
        var raw = null;
        try { raw = localStorage.getItem(LS_GAME_ROWS); } catch (e) { raw = null; }
        if (raw === 'all') return 'all';
        var n = Number(raw);
        if (LIMIT_ROWS.indexOf(n) >= 0) return n;
        return DEFAULT_LIMIT_ROWS;
    }

    function gameGridCardMin() {
        return (window.matchMedia && window.matchMedia('(max-width: 640px)').matches) ? 140 : 168;
    }

    /** 实测网格当前列数：优先读已渲染网格的 grid-template-columns，否则按容器宽度估算 */
    function measureGameColumns() {
        var grid = document.querySelector('#gmGamesBody .gm-game-grid');
        if (grid) {
            var tpl = '';
            try { tpl = window.getComputedStyle(grid).gridTemplateColumns || ''; } catch (e) { tpl = ''; }
            var count = tpl.split(/\s+/).filter(function (s) { return s && s !== 'none'; }).length;
            if (count > 0) return count;
        }
        var body = byId('gmGamesBody');
        var width = body ? body.clientWidth : 0;
        if (!width) return 0;
        var gap = 16;
        var min = gameGridCardMin();
        return Math.max(1, Math.floor((width + gap) / (min + gap)));
    }

    function gamesPageSizeFor(columns, rows) {
        if (rows === 'all') return ALL_GAMES_PAGE_SIZE;
        var cols = columns || state.games.columns || measureGameColumns() || 1;
        return Math.max(1, cols * (rows || DEFAULT_LIMIT_ROWS));
    }

    function renderGamesLimit() {
        var sel = byId('gmGameLimit');
        if (!sel) return;
        var g = state.games;
        var cols = g.columns || measureGameColumns() || 1;
        if (cols !== g.columns) g.columns = cols;
        var html = LIMIT_ROWS.map(function (r) {
            var label = fmt(t('gm_games_limit_option', '{0} 个（{1} 行）'), [cols * r, r]);
            return '<option value="' + r + '"' + (g.rows === r ? ' selected' : '') + '>' + esc(label) + '</option>';
        }).join('');
        html += '<option value="all"' + (g.rows === 'all' ? ' selected' : '') + '>' +
            esc(t('gm_games_limit_all', '全部显示')) + '</option>';
        sel.innerHTML = html;
    }

    function ensureGamesForCurrent() {
        var p = currentPlatform();
        if (!p) {
            renderGamesView();
            return;
        }
        var pid = toId(p.platformId);
        if (toId(state.games.platformId) !== pid) {
            state.games.search = '';
            state.games.page = 1;
            loadGames(1);
        } else {
            renderGamesView();
        }
    }

    async function loadGames(page) {
        var p = currentPlatform();
        if (!p) {
            renderGamesView();
            return;
        }
        var g = state.games;
        g.platformId = p.platformId;
        g.page = Math.max(1, Number(page) || 1);
        var measuredCols = measureGameColumns();
        if (measuredCols) g.columns = measuredCols;
        g.pageSize = gamesPageSizeFor(g.columns, g.rows);
        g.loading = true;
        g.error = null;
        g.overrideIds = {};
        var seq = ++g.requestSeq;
        renderGamesView();
        try {
            var params = new URLSearchParams();
            params.set('page', String(g.page));
            params.set('pageSize', String(g.pageSize));
            if (g.search) params.set('search', g.search);
            var results = await Promise.all([
                fetchJson('/api/gamelist/platforms/' + encodeURIComponent(toId(p.platformId)) + '/games?' + params.toString()),
                fetchJson(API + '/settings/games/overrides?platformId=' + encodeURIComponent(toId(p.platformId))).catch(function () { return null; })
            ]);
            if (seq !== g.requestSeq) return;
            var data = results[0] || {};
            var ov = results[1];
            g.items = Array.isArray(data.games) ? data.games : [];
            g.totalPages = intVal(data.totalPages);
            g.totalElements = intVal(data.totalElements);
            var overrides = {};
            if (ov && Array.isArray(ov.gameIds)) {
                ov.gameIds.forEach(function (id) { overrides[toId(id)] = true; });
            }
            g.overrideIds = overrides;
        } catch (e) {
            if (seq !== g.requestSeq) return;
            g.error = e.message || String(e);
            g.items = [];
            g.totalPages = 0;
            g.totalElements = 0;
        } finally {
            if (seq === g.requestSeq) {
                g.loading = false;
                if (state.view === 'games') renderGamesView();
            }
        }
    }

    function gamesBannerHtml(p) {
        var warnings = platformWarnings(p);
        if (!warnings.length) return '';
        var st = biosStatusOf(p);
        var danger = (st && st.biosRequiredSatisfied === false) || warnings.some(function (w) {
            return w && w.code === 'MISSING_REQUIRED_BIOS';
        });
        var lines = warnings.map(function (w) {
            return '<div class="gm-banner-line">' + esc((w && w.message) || '') + '</div>';
        }).join('');
        return '<div class="gm-banner' + (danger ? ' gm-banner-danger' : '') + '">' +
            '<div class="gm-banner-icon">' + (danger ? '⛔' : '⚠️') + '</div>' +
            '<div class="gm-banner-content">' + lines + '</div>' +
            '<button type="button" class="gm-btn gm-btn-sm" data-action="open-platform-settings">' +
                esc(t('gm_bios_warn_go_settings', '前往设置')) + '</button>' +
            '</div>';
    }

    function renderGamesView() {
        hideGameHoverPreview();
        var p = currentPlatform();
        var tools = byId('gmGamesTools');
        var title = byId('gmGamesTitle');
        var subtitle = byId('gmGamesSubtitle');
        var banner = byId('gmGamesBanner');
        var body = byId('gmGamesBody');
        var pager = byId('gmGamesPager');
        var search = byId('gmGameSearch');

        if (!p) {
            if (tools) tools.style.display = 'none';
            if (title) title.textContent = t('gm_nav_library', '游戏库');
            if (subtitle) subtitle.textContent = t('gm_games_select_platform_first', '请先选择一个可游玩的平台');
            if (banner) banner.innerHTML = '';
            if (pager) pager.innerHTML = '';
            if (body) {
                body.innerHTML = '<div class="gm-empty">' +
                    '<div class="gm-empty-icon">🎮</div>' +
                    '<div class="gm-empty-text">' + esc(t('gm_games_select_platform_first', '请先选择一个可游玩的平台')) + '</div>' +
                    '<a class="gm-btn gm-btn-primary" href="#/platforms">' + esc(t('gm_games_go_select', '前往选择平台')) + '</a>' +
                    '</div>';
            }
            return;
        }

        if (tools) tools.style.display = '';
        renderGamesLimit();
        var g = state.games;
        if (title) title.textContent = (p.platformName || '') + ' · ' + t('gm_nav_library', '游戏库');
        if (subtitle) {
            var count = g.loading ? '…' : g.totalElements;
            var sys = p.systemName || p.systemKey || '';
            subtitle.textContent = (sys ? sys + ' · ' : '') + fmt(t('gm_games_count', '共 {0} 个游戏'), [count]);
        }
        if (search && document.activeElement !== search && search.value !== g.search) {
            search.value = g.search;
        }
        if (banner) banner.innerHTML = gamesBannerHtml(p);
        if (!body) return;

        if (g.loading) {
            body.innerHTML = '<div class="gm-empty">' +
                '<div class="gm-loading-spinner"></div>' +
                '<div class="gm-empty-text">' + esc(t('loading', '加载中...')) + '</div>' +
                '</div>';
            if (pager) pager.innerHTML = '';
            return;
        }
        if (g.error) {
            body.innerHTML = '<div class="gm-empty">' +
                '<div class="gm-empty-icon">⚠️</div>' +
                '<div class="gm-empty-text">' + esc(fmt(t('gm_games_load_failed', '游戏列表加载失败：{0}'), [g.error])) + '</div>' +
                '<button type="button" class="gm-btn" data-action="retry-games">' + esc(t('gm_retry', '重试')) + '</button>' +
                '</div>';
            if (pager) pager.innerHTML = '';
            return;
        }
        if (!g.items.length) {
            body.innerHTML = '<div class="gm-empty">' +
                '<div class="gm-empty-icon">🎮</div>' +
                '<div class="gm-empty-text">' + esc(g.search
                    ? t('gm_games_no_search', '没有匹配的游戏')
                    : t('gm_games_empty', '该平台下暂无游戏')) + '</div>' +
                '</div>';
            if (pager) pager.innerHTML = '';
            return;
        }
        body.innerHTML = '<div class="gm-game-grid">' + g.items.map(gameCardHtml).join('') + '</div>';
        renderGamesLimit();
        renderPager();
    }

    function coverUrl(g) {
        var raw = g.box2d || g.steamgrid || g.boxFront || g.image || g.thumbnail || g.ss || '';
        if (!raw) return '';
        if (raw.indexOf('/') === 0 || raw.indexOf('http') === 0) return raw;
        var params = new URLSearchParams();
        params.set('localPath', raw);
        if (g.platformId != null) params.set('platformId', String(g.platformId));
        if (g.id != null) params.set('gameId', String(g.id));
        return '/api/media/view?' + params.toString();
    }

    function iconFallbackUrl(gameId) {
        return '/api/media/icon?gameId=' + encodeURIComponent(String(gameId)) + '&field=auto';
    }

    // ==================== 游戏卡片悬停预览 ====================

    function findGameItem(id) {
        var sid = toId(id);
        if (sid == null) return null;
        var items = state.games.items || [];
        for (var i = 0; i < items.length; i++) {
            if (toId(items[i].id) === sid) return items[i];
        }
        return null;
    }

    function videoUrl(g) {
        var raw = g.video || g.videoNormalized || '';
        if (!raw) return '';
        if (raw.indexOf('/') === 0 || raw.indexOf('http') === 0) return raw;
        var params = new URLSearchParams();
        params.set('localPath', raw);
        var pid = g.platformId != null ? g.platformId : state.games.platformId;
        if (pid != null) params.set('platformId', String(pid));
        if (g.id != null) params.set('gameId', String(g.id));
        return '/api/media/view?' + params.toString();
    }

    function systemIconBase(g) {
        var pid = g.platformId != null ? g.platformId : state.games.platformId;
        var p = findPlatform(pid) || currentPlatform();
        if (p && p.scraperSystemId != null && Number(p.scraperSystemId) > 0) {
            return '/scraper/system/' + encodeURIComponent(String(p.scraperSystemId)) + '/wor/icon/icon';
        }
        return '';
    }

    function ensureHoverPreviewEl() {
        var h = state.hover;
        if (h.el && document.body.contains(h.el)) return h.el;
        var el = byId('gmHoverPreview');
        if (!el) {
            el = document.createElement('div');
            el.id = 'gmHoverPreview';
            el.className = 'gm-hover-preview';
            el.setAttribute('aria-hidden', 'true');
            document.body.appendChild(el);
        }
        h.el = el;
        return el;
    }

    function hoverPreviewHtml(g) {
        var name = g.translatedName || g.name || ('#' + (g.id != null ? g.id : ''));
        var origName = (g.translatedName && g.name && g.translatedName !== g.name) ? g.name : '';
        var desc = String(g.translatedDesc || g.desc || '').replace(/\\n/g, '\n').trim();
        var rows = [];
        if (g.genre) rows.push([t('gm_hover_genre', '游戏类型'), g.genre]);
        if (g.releasedate) rows.push([t('gm_hover_release', '发行日期'), g.releasedate]);
        if (g.players) rows.push([t('gm_hover_players', '游玩人数'), g.players]);
        if (g.developer) rows.push([t('gm_hover_developer', '开发商'), g.developer]);
        if (g.publisher) rows.push([t('gm_hover_publisher', '发行商'), g.publisher]);
        if (g.rating) rows.push([t('gm_hover_rating', '评分'), g.rating]);
        var metaHtml = rows.map(function (row) {
            var val = String(row[1]);
            return '<div class="gm-hover-meta-row">' +
                '<span class="gm-hover-meta-label">' + esc(row[0]) + '</span>' +
                '<span class="gm-hover-meta-value" title="' + esc(val) + '">' + esc(val) + '</span>' +
                '</div>';
        }).join('');
        return '<div class="gm-hover-media gm-hover-media--cover" data-role="media">' +
                '<video class="gm-hover-video" muted loop playsinline preload="metadata" style="display:none"></video>' +
                '<img class="gm-hover-img" alt="" style="display:none">' +
                '<span class="gm-hover-icon-fallback" style="display:none">🎮</span>' +
            '</div>' +
            '<div class="gm-hover-body">' +
                '<div class="gm-hover-name">' + esc(name) + '</div>' +
                (origName ? '<div class="gm-hover-subname">' + esc(origName) + '</div>' : '') +
                (metaHtml ? '<div class="gm-hover-meta">' + metaHtml + '</div>' : '') +
                '<div class="gm-hover-desc-label">' + esc(t('gm_hover_desc', '游戏描述')) + '</div>' +
                '<div class="gm-hover-desc' + (desc ? '' : ' is-empty') + '">' +
                    esc(desc || t('gm_hover_no_desc', '暂无游戏描述')) +
                '</div>' +
            '</div>';
    }

    function hideGameHoverPreview() {
        var h = state.hover;
        if (h.timer) {
            clearTimeout(h.timer);
            h.timer = null;
        }
        h.token++;
        h.card = null;
        h.game = null;
        if (h.el) {
            var videoEl = h.el.querySelector('.gm-hover-video');
            if (videoEl) {
                try {
                    videoEl.onerror = null;
                    videoEl.pause();
                    videoEl.removeAttribute('src');
                    videoEl.load();
                } catch (e) { /* ignore */ }
            }
            h.el.classList.remove('visible');
            h.el.innerHTML = '';
        }
    }

    function scheduleGameHoverPreview(game, card) {
        var h = state.hover;
        if (h.el && h.card === card && h.el.classList.contains('visible')) return;
        hideGameHoverPreview();
        h.timer = setTimeout(function () {
            h.timer = null;
            showGameHoverPreview(game, card);
        }, 300);
    }

    function showGameHoverPreview(game, card) {
        if (!game || !card || !document.body.contains(card)) return;
        var el = ensureHoverPreviewEl();
        if (!el) return;
        var h = state.hover;
        h.token++;
        var token = h.token;
        h.card = card;
        h.game = game;
        el.innerHTML = hoverPreviewHtml(game);

        var media = el.querySelector('.gm-hover-media');
        var videoEl = el.querySelector('.gm-hover-video');
        var imgEl = el.querySelector('.gm-hover-img');
        var iconFallbackEl = el.querySelector('.gm-hover-icon-fallback');
        var vSrc = videoUrl(game);
        var covers = [];
        var cover = coverUrl(game);
        if (cover) covers.push(cover);
        if (game.id != null) {
            var iconUrl = iconFallbackUrl(game.id);
            if (covers.indexOf(iconUrl) < 0) covers.push(iconUrl);
        }

        function stopVideo() {
            if (!videoEl) return;
            videoEl.onerror = null;
            try {
                videoEl.pause();
                videoEl.removeAttribute('src');
                videoEl.load();
            } catch (e) { /* ignore */ }
            videoEl.style.display = 'none';
        }

        function showSystemIcon() {
            if (h.token !== token) return;
            stopVideo();
            if (imgEl) {
                imgEl.onerror = null;
                imgEl.style.display = 'none';
            }
            media.className = 'gm-hover-media gm-hover-media--icon';
            var base = systemIconBase(game);
            if (!base) {
                if (iconFallbackEl) iconFallbackEl.style.display = '';
                return;
            }
            if (iconFallbackEl) iconFallbackEl.style.display = 'none';
            if (!imgEl) return;
            imgEl.setAttribute('data-ext', 'png');
            imgEl.onerror = function () {
                if (h.token !== token) return;
                if (imgEl.getAttribute('data-ext') === 'png') {
                    imgEl.setAttribute('data-ext', 'svg');
                    imgEl.src = base + '.svg';
                    return;
                }
                imgEl.onerror = null;
                imgEl.style.display = 'none';
                if (iconFallbackEl) iconFallbackEl.style.display = '';
            };
            imgEl.src = base + '.png';
            imgEl.style.display = '';
        }

        function showCoverAt(idx) {
            if (h.token !== token) return;
            if (idx >= covers.length || !imgEl) {
                showSystemIcon();
                return;
            }
            stopVideo();
            media.className = 'gm-hover-media gm-hover-media--cover';
            if (iconFallbackEl) iconFallbackEl.style.display = 'none';
            imgEl.onload = function () {
                if (h.token !== token) return;
                imgEl.onerror = null;
            };
            imgEl.onerror = function () {
                if (h.token !== token) return;
                showCoverAt(idx + 1);
            };
            imgEl.src = covers[idx];
            imgEl.style.display = '';
        }

        function startVideo() {
            if (!videoEl) {
                showCoverAt(0);
                return;
            }
            media.className = 'gm-hover-media gm-hover-media--video';
            if (imgEl) imgEl.style.display = 'none';
            if (iconFallbackEl) iconFallbackEl.style.display = 'none';
            var failed = false;
            videoEl.onerror = function () {
                if (failed || h.token !== token) return;
                failed = true;
                showCoverAt(0);
            };
            videoEl.muted = true;
            videoEl.defaultMuted = true;
            videoEl.loop = true;
            videoEl.autoplay = true;
            videoEl.playsInline = true;
            videoEl.style.display = '';
            videoEl.src = vSrc;
            var playPromise = null;
            try {
                playPromise = videoEl.play();
            } catch (e) {
                playPromise = null;
            }
            if (playPromise && typeof playPromise.catch === 'function') {
                playPromise.catch(function () {
                    if (h.token === token && !failed && videoEl.error) {
                        failed = true;
                        showCoverAt(0);
                    }
                });
            }
        }

        if (vSrc) startVideo();
        else showCoverAt(0);

        // 固定在卡片旁（空间不足时翻转到左侧/夹取到视口内），避免跟随鼠标抖动
        el.style.visibility = 'hidden';
        el.classList.add('visible');
        var rect = card.getBoundingClientRect();
        var pw = el.offsetWidth || 340;
        var ph = el.offsetHeight || 320;
        var margin = 12;
        var left = rect.right + margin;
        if (left + pw > window.innerWidth - 8) left = rect.left - pw - margin;
        if (left < 8) left = Math.max(8, Math.min(window.innerWidth - pw - 8, rect.left + rect.width / 2 - pw / 2));
        var top = rect.top;
        if (top + ph > window.innerHeight - 8) top = window.innerHeight - ph - 8;
        if (top < 8) top = 8;
        el.style.left = Math.round(left) + 'px';
        el.style.top = Math.round(top) + 'px';
        el.style.visibility = 'visible';
    }

    function gameCardHtml(g) {
        var name = g.translatedName || g.name || '';
        var gid = toId(g.id);
        var missing = g.exists === false;
        var overridden = !!(gid && state.games.overrideIds && state.games.overrideIds[gid]);
        var src = coverUrl(g);
        if (!src && g.id != null && !missing) src = iconFallbackUrl(g.id);
        var metaParts = [];
        if (g.releasedate) metaParts.push(String(g.releasedate).slice(0, 4));
        if (g.genre) metaParts.push(String(g.genre).split(/[,/]/)[0].trim());
        var imgHtml = (src && !missing)
            ? '<img src="' + esc(src) + '" alt="" loading="lazy" onerror="GM.onCoverError(this,' + Number(g.id || 0) + ')">'
            : '';
        var overrideBadge = overridden
            ? '<span class="gm-game-override-badge" title="' + esc(t('gm_scope_game_overridden', '该游戏存在独立设置')) + '">' +
                esc(t('gm_scope_override_badge', '已自定义')) + '</span>'
            : '';
        var metaHtml = (metaParts.length || overrideBadge)
            ? '<div class="gm-game-meta">' + esc(metaParts.join(' · ')) + overrideBadge + '</div>'
            : '';
        var action = missing
            ? '<span class="gm-badge gm-badge-danger">' + esc(t('gm_game_missing_file', 'ROM 文件缺失')) + '</span>'
            : '<button type="button" class="gm-btn gm-btn-primary gm-btn-sm gm-game-play-btn" data-action="play" data-game-id="' +
                esc(gid) + '">▶ ' + esc(t('gm_game_start', '开始游戏')) + '</button>';
        var gearTitle = overridden
            ? t('gm_scope_game_overridden', '该游戏存在独立设置')
            : t('gm_game_settings_btn', '游戏设置');
        var gear = gid
            ? '<button type="button" class="gm-btn gm-btn-sm gm-game-gear-btn' + (overridden ? ' active' : '') +
                '" data-action="open-game-settings" data-game-id="' + esc(gid) +
                '" title="' + esc(gearTitle) + '" aria-label="' + esc(gearTitle) + '">⚙</button>'
            : '';
        var deviceTitle = t('gm_game_run_on_device', '在设备上运行');
        var deviceBtn = (!missing && gid)
            ? '<button type="button" class="gm-btn gm-btn-sm gm-game-device-btn" data-action="play-device" data-game-id="' + esc(gid) +
                '" title="' + esc(deviceTitle) + '" aria-label="' + esc(deviceTitle) + '">📺</button>'
            : '';
        return '<article class="gm-game-card" data-game-id="' + esc(gid || '') + '">' +
            '<div class="gm-game-cover"><span class="gm-game-cover-fallback">🎮</span>' + imgHtml + '</div>' +
            '<div class="gm-game-info">' +
                '<div class="gm-game-name" title="' + esc(name) + '">' + esc(name) + '</div>' +
                metaHtml +
            '</div>' +
            '<div class="gm-game-actions">' + action + deviceBtn + gear + '</div>' +
            '</article>';
    }

    function renderPager() {
        var pager = byId('gmGamesPager');
        if (!pager) return;
        var g = state.games;
        if (!g.totalPages || g.totalPages <= 1) {
            pager.innerHTML = '';
            return;
        }
        pager.innerHTML =
            '<button type="button" class="gm-btn gm-btn-sm" data-action="page-prev"' + (g.page <= 1 ? ' disabled' : '') + '>' +
                esc(t('gm_prev_page', '上一页')) + '</button>' +
            '<span class="gm-pager-info">' + esc(fmt(t('gm_page_info', '第 {0} / {1} 页'), [g.page, g.totalPages])) + '</span>' +
            '<button type="button" class="gm-btn gm-btn-sm" data-action="page-next"' + (g.page >= g.totalPages ? ' disabled' : '') + '>' +
                esc(t('gm_next_page', '下一页')) + '</button>';
    }

    // ==================== 视图 3：系统设置 ====================

    function scopePrefix(scope) {
        if (scope === 'system') return 'gmSysSet';
        if (scope === 'platform') return 'gmPlatSet';
        return 'gmGameSet';
    }

    function sourceLabel(source) {
        if (source === 'game') return t('gm_source_game', '游戏设置');
        if (source === 'platform') return t('gm_source_platform', '平台设置');
        if (source === 'system') return t('gm_source_system', '系统设置');
        return t('gm_source_default', '内置默认');
    }

    function displayModeLabel(mode) {
        return mode === 'window'
            ? t('gm_settings_display_window', '窗口')
            : t('gm_settings_display_fullscreen', '全屏');
    }

    function biosModeShortLabel(mode) {
        return mode === 'manual'
            ? t('gm_scope_bios_mode_manual', '手动')
            : t('gm_scope_bios_mode_auto', '自动');
    }

    function renderSettingsView() {
        renderSettingsSystemList();
        renderSettingsDetail();
    }

    /** 拉取系统列表（缓存于 state.systems；force 为 true 时强制刷新） */
    async function refreshSystems(force) {
        if (state.systemsLoading) return false;
        if (state.systemsLoaded && !force) return true;
        state.systemsLoading = true;
        try {
            var data = await fetchJson(API + '/settings/systems');
            state.systems = Array.isArray(data.systems) ? data.systems : [];
            state.systemsLoaded = true;
            reconcileSystemSelection();
            return true;
        } catch (e) {
            console.error('gamemode: 加载系统列表失败', e);
            showToast(fmt(t('gm_scope_load_failed', '加载设置失败：{0}'), [e.message || '']), 'error');
            return false;
        } finally {
            state.systemsLoading = false;
        }
    }

    /** 校正当前选中的系统（优先现有选择 / localStorage，否则取排序后第一个） */
    function reconcileSystemSelection() {
        if (state.settingsSystemKey && findSystem(state.settingsSystemKey)) return;
        var saved = null;
        try { saved = localStorage.getItem(LS_SYSTEM); } catch (e) { saved = null; }
        var list = sortedSystems();
        var key = (saved && findSystem(saved)) ? saved : (list.length ? list[0].systemKey : null);
        state.settingsSystemKey = key;
        if (key) {
            try { localStorage.setItem(LS_SYSTEM, key); } catch (e) { /* ignore */ }
        }
    }

    function renderSettingsSystemList() {
        var box = byId('gmSettingsSystemList');
        if (!box) return;
        var globalActive = state.settingsGlobal ? ' active' : '';
        var globalHtml = '<button type="button" class="gm-settings-platform-item gm-settings-global-item' + globalActive +
            '" data-action="select-settings-global">' +
            '<span class="gm-side-dot ' + globalBiosBadgeCls() + '"></span>' +
            '<span class="gm-sp-main">' +
                '<span class="gm-sp-name">' + esc(t('gm_settings_global_bios', '全局 BIOS')) + '</span>' +
                '<span class="gm-sp-sub">' + esc(t('gm_settings_global_bios_sub', '批量导入与总览')) + '</span>' +
            '</span>' +
            '</button>';
        var systems = sortedSystems();
        if (!systems.length) {
            box.innerHTML = globalHtml + (state.systemsLoading
                ? '<div class="gm-settings-list-empty">' + esc(t('loading', '加载中...')) + '</div>'
                : '');
            return;
        }
        var activeKey = state.settingsGlobal ? null : state.settingsSystemKey;
        box.innerHTML = globalHtml + systems.map(function (sys) {
            var key = sys.systemKey || '';
            var b = biosBadge(sys);
            var active = (activeKey && key === activeKey) ? ' active' : '';
            var count = intVal(sys.platformCount);
            var sub = key + (count ? ' · ' + fmt(t('gm_settings_platform_count', '{0} 个平台'), [count]) : '');
            return '<button type="button" class="gm-settings-platform-item gm-settings-system-item' + active +
                '" data-action="select-settings-system" data-system-key="' + esc(key) + '">' +
                '<span class="gm-side-dot ' + b.cls + '" title="' + esc(b.text) + '"></span>' +
                '<span class="gm-sp-main">' +
                    '<span class="gm-sp-name">' + esc(sys.systemName || key) + '</span>' +
                    '<span class="gm-sp-sub">' + esc(sub) + '</span>' +
                '</span>' +
                '</button>';
        }).join('');
    }

    /** 非 schema 机种的 BIOS 检测明细表（系统页与平台/游戏弹窗共用） */
    function renderBiosDetailHtml(item, entries, systemKey) {
        if (!item || !item.hasBiosTable || !entries || !entries.length) return '';
        return '<div class="gm-bios-detail"><fieldset class="gm-fieldset"><legend>' +
            esc(t('gm_settings_bios_detail', 'BIOS 检测明细')) + '</legend>' +
            (platformBiosOptional(item)
                ? '<div class="gm-hint gm-bios-detail-optional-hint">' + esc(t('gm_settings_bios_detail_optional', '该机种 BIOS 为可选项：标记为「可选」的 BIOS 不安装也不影响正常启动。')) + '</div>'
                : '') +
            '<div class="gm-bios-table-wrap"><table class="gm-bios-table"><thead><tr>' +
                '<th>' + esc(t('gm_bios_col_file', '文件')) + '</th>' +
                '<th>' + esc(t('gm_bios_col_req', '需求')) + '</th>' +
                '<th>' + esc(t('gm_bios_col_status', '状态')) + '</th>' +
                '<th></th>' +
            '</tr></thead><tbody>' +
            entries.map(function (e) { return biosEntryRow(e, systemKey); }).join('') +
            '</tbody></table></div></fieldset></div>';
    }

    function renderSettingsDetail() {
        var box = byId('gmSettingsDetail');
        if (!box) return;
        if (state.settingsGlobal) {
            renderGlobalBiosPanel(box);
            return;
        }
        if (!state.systems.length) {
            if (!state.systemsLoaded) {
                box.innerHTML = '<div class="gm-empty">' +
                    '<div class="gm-loading-spinner"></div>' +
                    '<div class="gm-empty-text">' + esc(t('loading', '加载中...')) + '</div>' +
                    '</div>';
            } else {
                box.innerHTML = '<div class="gm-empty">' +
                    '<div class="gm-empty-icon">⚙️</div>' +
                    '<div class="gm-empty-text">' + esc(t('gm_settings_select_system_hint', '请在左侧选择一个系统进行配置')) + '</div>' +
                    '</div>';
            }
            return;
        }
        var sys = findSystem(state.settingsSystemKey);
        if (!sys) {
            reconcileSystemSelection();
            sys = findSystem(state.settingsSystemKey);
        }
        if (!sys) {
            box.innerHTML = '<div class="gm-empty">' +
                '<div class="gm-empty-icon">⚙️</div>' +
                '<div class="gm-empty-text">' + esc(t('gm_settings_select_system_hint', '请在左侧选择一个系统进行配置')) + '</div>' +
                '</div>';
            return;
        }
        var key = sys.systemKey || '';
        var names = Array.isArray(sys.platformNames) ? sys.platformNames : [];
        var sub = esc(fmt(t('gm_settings_system_platforms_count', '使用该机种的平台：{0}'), [names.length ? names.join(', ') : '-'])) +
            (sys.docUrl
                ? ' · <a class="gm-doc-link" href="' + esc(sys.docUrl) + '" target="_blank" rel="noopener">' +
                    esc(t('gm_doc_link', 'EmulatorJS 文档')) + ' ↗</a>'
                : '');
        var html = '<div class="gm-detail-head"><div>' +
            '<div class="gm-detail-title">' + esc(sys.systemName || key) +
                '<span class="gm-sys-tag"><code>' + esc(key) + '</code></span>' +
            '</div>' +
            '<div class="gm-detail-sub">' + sub + '</div>' +
        '</div></div>';
        html += scopeFormHtml(sys, 'system', 'gmSysSet');
        var schemaGroups = (sys.settings && Array.isArray(sys.settings.biosGroups) && sys.settings.biosGroups.length) ? sys.settings.biosGroups : null;
        var st = sys.biosStatus || {};
        var entries = (st && Array.isArray(st.entries)) ? st.entries : [];
        if (sys.hasBiosTable && !schemaGroups && entries.length) {
            html += renderBiosDetailHtml(sys, entries, key);
        }
        box.innerHTML = html;
    }

    // ==================== 平台目录操作（新建 / 编辑 / 删除 / 归类） ====================

    function refreshFolderModalParentSelect(selectedParentId, excludeId) {
        var sel = byId('gmFolderParentSelect');
        if (!sel) return;
        sel.innerHTML = folderOptionsHtml(selectedParentId, excludeId, 'gm_folder_parent_top', '顶层（无上级目录）');
    }

    function openFolderModal(mode, folderId, presetParentId) {
        var isEdit = mode === 'edit';
        var folder = isEdit ? findFolder(folderId) : null;
        if (isEdit && !folder) return;
        state.folderModal = {
            mode: isEdit ? 'edit' : 'create',
            folderId: isEdit ? folderIdOf(folder) : null
        };
        var title = byId('gmFolderModalTitle');
        if (title) {
            title.textContent = isEdit
                ? t('gm_folder_edit_title', '编辑目录')
                : t('gm_folder_new', '新建目录');
        }
        var nameInput = byId('gmFolderNameInput');
        if (nameInput) nameInput.value = isEdit ? (folder.name || '') : '';
        var defaultParent = isEdit ? folder.parentId : presetParentId;
        if (!isEdit && defaultParent != null && !findFolder(defaultParent)) defaultParent = null;
        refreshFolderModalParentSelect(defaultParent, isEdit ? folderIdOf(folder) : null);
        openModal('gmFolderModal');
        if (nameInput) {
            setTimeout(function () {
                try { nameInput.focus(); nameInput.select(); } catch (e) { /* ignore */ }
            }, 30);
        }
    }

    async function submitFolderModal() {
        var modal = state.folderModal;
        if (!modal) {
            closeModal('gmFolderModal');
            return;
        }
        var nameInput = byId('gmFolderNameInput');
        var parentSel = byId('gmFolderParentSelect');
        var name = nameInput ? nameInput.value.trim() : '';
        if (!name) {
            showToast(t('gm_folder_name_required', '请输入目录名称'), 'warning');
            if (nameInput) nameInput.focus();
            return;
        }
        var parentVal = (parentSel && parentSel.value) ? parentSel.value : null;
        var body = { name: name, parentId: parentVal == null ? null : Number(parentVal) };
        var btn = byId('gmFolderSaveBtn');
        if (btn) btn.disabled = true;
        try {
            var url = API + '/settings/folders' +
                (modal.mode === 'edit' ? '/' + encodeURIComponent(modal.folderId) : '');
            var data = await fetchJson(url, {
                method: modal.mode === 'edit' ? 'PUT' : 'POST',
                headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
                body: JSON.stringify(body)
            });
            if (Array.isArray(data.folders)) state.folders = data.folders;
            closeModal('gmFolderModal');
            state.folderModal = null;
            showToast(modal.mode === 'edit'
                ? t('gm_folder_updated', '目录已更新')
                : t('gm_folder_created', '目录已创建'), 'success');
            await reloadPlatformsQuietly();
        } catch (e) {
            showToast(t('gm_settings_save_failed', '保存失败：') + (e.message || ''), 'error');
        } finally {
            if (btn) btn.disabled = false;
        }
    }

    async function deleteFolderAction(folderId) {
        var folder = findFolder(folderId);
        if (!folder) return;
        var msg = fmt(
            t('gm_folder_delete_confirm', '确定删除目录「{0}」吗？其中的子目录和已归类平台将移动到上一级目录（顶层目录则将平台变为未归类）。'),
            [folder.name || '']
        );
        if (!window.confirm(msg)) return;
        try {
            var data = await fetchJson(API + '/settings/folders/' + encodeURIComponent(toId(folderId)), {
                method: 'DELETE'
            });
            if (Array.isArray(data.folders)) state.folders = data.folders;
            showToast(t('gm_folder_deleted', '目录已删除'), 'success');
            await reloadPlatformsQuietly();
        } catch (e) {
            showToast(t('gm_folder_delete_failed', '删除目录失败：') + (e.message || ''), 'error');
        }
    }

    function toggleFolderAction(folderId) {
        var fid = toId(folderId);
        if (!fid) return;
        if (state.folderCollapsed[fid]) delete state.folderCollapsed[fid];
        else state.folderCollapsed[fid] = true;
        saveFolderCollapsed();
        if (state.view === 'platforms') renderPlatformsView();
    }

    /** 目录变更后刷新平台列表与平台设置弹窗中的「所属目录」下拉，不重渲染弹窗表单（保留未保存的输入） */
    async function reloadPlatformsQuietly() {
        try {
            var data = await fetchJson(API + '/settings/platforms');
            state.platforms = (Array.isArray(data.platforms) ? data.platforms : []).filter(function (p) {
                return p && p.supported;
            });
            state.folders = Array.isArray(data.folders) ? data.folders : [];
            reconcileSelection();
            if (state.scopeModal && state.scopeModal.scope === 'platform') {
                state.scopeModal.item = findPlatform(state.scopeModal.id) || state.scopeModal.item;
                syncModalFolderSelect();
            }
            renderSidebar();
            renderPlatformsView();
            if (state.view === 'games') ensureGamesForCurrent();
        } catch (e) {
            showToast(t('gm_platforms_load_failed', '平台列表加载失败'), 'error');
        }
    }

    /** 仅在平台设置弹窗的「所属目录」下拉存在时重建其选项（保留弹窗中其他未保存的输入） */
    function syncModalFolderSelect() {
        if (!state.scopeModal || state.scopeModal.scope !== 'platform') return;
        var body = byId('gmScopeModalBody');
        if (!body) return;
        var sel = body.querySelector('[data-field="folder"]');
        if (!sel) return;
        var p = state.scopeModal.item || findPlatform(state.scopeModal.id);
        if (!p) return;
        sel.innerHTML = folderOptionsHtml(platformFolderId(p), null, 'gm_settings_folder_ungrouped', '未归类（顶层）');
    }

    async function assignPlatformFolder(platformId, folderId) {
        var p = findPlatform(platformId);
        if (!p) return;
        var fid = (folderId == null || folderId === '') ? null : toId(folderId);
        try {
            var data = await fetchJson(API + '/settings/platforms/' + encodeURIComponent(toId(platformId)) + '/folder', {
                method: 'PUT',
                headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
                body: JSON.stringify({ folderId: fid == null ? null : Number(fid) })
            });
            p.folderId = (data.folderId != null) ? data.folderId : null;
            if (state.scopeModal && state.scopeModal.scope === 'platform' && state.scopeModal.item
                    && toId(state.scopeModal.item.platformId) === toId(platformId)) {
                state.scopeModal.item.folderId = p.folderId;
            }
            if (Array.isArray(data.folders)) state.folders = data.folders;
            renderSidebar();
            renderPlatformsView();
            if (state.view === 'games') ensureGamesForCurrent();
            showToast(t('gm_folder_assign_saved', '所属目录已更新'), 'success');
        } catch (e) {
            syncModalFolderSelect();
            showToast(t('gm_settings_save_failed', '保存失败：') + (e.message || ''), 'error');
        }
    }

    function radio(name, value, label, checked) {
        return '<label class="gm-radio"><input type="radio" name="' + esc(name) + '" value="' + esc(value) + '"' +
            (checked ? ' checked' : '') + '><span>' + esc(label) + '</span></label>';
    }

    /** 下拉框选中项下方的详情提示（灯 / 校验徽章 / 描述 / 备注 / MD5） */
    function schemaSelectedHintHtml(entry) {
        if (!entry) return '';
        var light = biosLightCls(entry);
        var ver = BIOS_VERIF[entry.verification] || BIOS_VERIF.missing;
        var html = '<span class="gm-light gm-light-' + light + '"></span>' +
            '<span class="gm-badge gm-badge-' + ver.cls + '">' + esc(t(ver.key, ver.fb)) + '</span>';
        if (entry.custom) {
            html += '<span class="gm-badge gm-badge-info">' + esc(t('gm_settings_schema_custom_tag', '自定义')) + '</span>';
        }
        var parts = [];
        if (entry.desc) parts.push('<span class="gm-schema-selected-desc">' + esc(entry.desc) + '</span>');
        if (entry.note) parts.push('<span class="gm-schema-selected-note">' + esc(entry.note) + '</span>');
        if (entry.md5) parts.push('<span class="gm-bios-file-md5">MD5: ' + esc(entry.md5) + '</span>');
        html += parts.join(' ');
        return html;
    }

    /** 切换下拉框选项时更新下方详情提示（从 option 的 data-* 读取） */
    function updateSchemaSelectedHint(select) {
        if (!select) return;
        var gid = select.getAttribute('data-group-id') || '';
        var scopeEl = select.closest('[data-scope-form]') || document;
        var hint = scopeEl.querySelector('.gm-schema-selected-hint[data-hint-for="' + gid + '"]');
        if (!hint) return;
        var opt = select.options[select.selectedIndex];
        if (!opt || !opt.value) {
            hint.innerHTML = '';
            return;
        }
        var light = opt.getAttribute('data-light') || 'red';
        var verif = opt.getAttribute('data-verif') || '';
        var verifCls = opt.getAttribute('data-verif-cls') || 'muted';
        var custom = opt.getAttribute('data-custom') === '1';
        var html = '<span class="gm-light gm-light-' + esc(light) + '"></span>';
        if (verif) {
            html += '<span class="gm-badge gm-badge-' + esc(verifCls) + '">' + esc(verif) + '</span>';
        }
        if (custom) {
            html += '<span class="gm-badge gm-badge-info">' + esc(t('gm_settings_schema_custom_tag', '自定义')) + '</span>';
        }
        var desc = opt.getAttribute('data-desc') || '';
        var note = opt.getAttribute('data-note') || '';
        var md5 = opt.getAttribute('data-md5') || '';
        var parts = [];
        if (desc) parts.push('<span class="gm-schema-selected-desc">' + esc(desc) + '</span>');
        if (note) parts.push('<span class="gm-schema-selected-note">' + esc(note) + '</span>');
        if (md5) parts.push('<span class="gm-bios-file-md5">MD5: ' + esc(md5) + '</span>');
        hint.innerHTML = html + parts.join(' ');
    }

    /** 规范化 schema 列表项为对象数组（[{ file, installed, satisfied, ... }]） */
    function normalizeSchemaItems(list) {
        if (!Array.isArray(list)) return [];
        return list.map(function (it) {
            return (it && typeof it === 'object') ? it : { file: String(it || '') };
        }).filter(function (it) { return it && it.file; });
    }

    /** profile.options 是否全部命中 options 中的同名值 */
    function profileMatchesOptions(profile, options) {
        if (!profile || !profile.options || typeof profile.options !== 'object') return false;
        var keys = Object.keys(profile.options);
        if (!keys.length || !options || typeof options !== 'object') return false;
        for (var i = 0; i < keys.length; i++) {
            var k = keys[i];
            if (options[k] == null || String(options[k]) !== String(profile.options[k])) return false;
        }
        return true;
    }

    /** 解析机型档案组当前生效的 profile id：preferredId → options 匹配 → defaultProfile → 第一个 */
    function resolveProfileId(group, options, preferredId) {
        var profiles = (group && Array.isArray(group.profiles)) ? group.profiles : [];
        if (!profiles.length) return '';
        if (preferredId) {
            for (var i = 0; i < profiles.length; i++) {
                if (profiles[i] && String(profiles[i].id) === String(preferredId)) return String(profiles[i].id);
            }
        }
        for (var j = 0; j < profiles.length; j++) {
            if (profiles[j] && profileMatchesOptions(profiles[j], options)) return String(profiles[j].id);
        }
        if (group.defaultProfile) {
            for (var k = 0; k < profiles.length; k++) {
                if (profiles[k] && String(profiles[k].id) === String(group.defaultProfile)) return String(profiles[k].id);
            }
        }
        return String((profiles[0] && profiles[0].id) || '');
    }

    function findProfile(group, profileId) {
        var profiles = (group && Array.isArray(group.profiles)) ? group.profiles : [];
        for (var i = 0; i < profiles.length; i++) {
            if (profiles[i] && String(profiles[i].id) === String(profileId)) return profiles[i];
        }
        return null;
    }

    /** 机型档案包含的全部文件（必选 + 可选） */
    function profileAllItemFiles(profile) {
        if (!profile) return [];
        var files = [];
        normalizeSchemaItems(profile.items).concat(normalizeSchemaItems(profile.optionalItems || [])).forEach(function (it) {
            if (it.file && files.indexOf(it.file) < 0) files.push(it.file);
        });
        return files;
    }

    /** 合并机型档案的核心选项：先清除本组所有机型声明过的键，再写入选中机型的 options */
    function mergeProfileOptions(group, profile, baseOptions) {
        var result = {};
        if (baseOptions && typeof baseOptions === 'object') {
            Object.keys(baseOptions).forEach(function (k) { result[k] = baseOptions[k]; });
        }
        var profiles = (group && Array.isArray(group.profiles)) ? group.profiles : [];
        profiles.forEach(function (pr) {
            if (pr && pr.options && typeof pr.options === 'object') {
                Object.keys(pr.options).forEach(function (k) { delete result[k]; });
            }
        });
        if (profile && profile.options && typeof profile.options === 'object') {
            Object.keys(profile.options).forEach(function (k) { result[k] = profile.options[k]; });
        }
        return result;
    }

    /** 切换机型下拉：显示对应机型面板并把机型 options 合并进本表单的高级选项 JSON 文本域 */
    function onSchemaProfileChange(select) {
        if (!select) return;
        var groupEl = select.closest('.gm-schema-profile-group');
        if (!groupEl) return;
        var gid = select.getAttribute('data-group-id') || '';
        var pid = select.value || '';
        groupEl.querySelectorAll('.gm-schema-profile-panel').forEach(function (panel) {
            if (panel.getAttribute('data-profile-id') === pid) panel.removeAttribute('hidden');
            else panel.setAttribute('hidden', '');
        });
        var form = select.closest('[data-scope-form]');
        if (!form) return;
        var item = resolveScopeItem(form);
        var schemaGroups = (item && item.settings && Array.isArray(item.settings.biosGroups)) ? item.settings.biosGroups : [];
        var group = null;
        schemaGroups.forEach(function (g) { if (g && String(g.id || '') === gid) group = g; });
        var profile = findProfile(group, pid);
        var optionsEl = form.querySelector('textarea[data-field="options"]');
        if (!group || !profile || !optionsEl) return;
        var parsedOpt = parseOptionsTextarea(optionsEl);
        if (!parsedOpt.ok) {
            showToast(t('gm_settings_options_invalid', '附加选项必须是一个合法的 JSON 对象，请检查格式'), 'error');
            return;
        }
        var merged = mergeProfileOptions(group, profile, parsedOpt.value);
        optionsEl.value = Object.keys(merged).length ? JSON.stringify(merged, null, 2) : '';
        syncCoreOptionSelectsForForm(form);
        updateEffectivePreviewForForm(form);
    }

    /**
     * 机型档案组（type=profile）：下拉选择机型，每个机型一个面板展示该机型的必选/可选 BIOS；
     * 切换机型时把 profile.options 合并进高级选项 JSON 文本域（如 melonds_console_mode=DS / DSi）。
     * prefix 用于区分页面表单与弹窗表单的控件 name；locked 为 true 时禁用编辑（继承上级 BIOS）。
     */
    function renderSchemaProfileGroup(item, g, selection, pendingFile, options, pendingProfile, prefix, locked) {
        var systemKey = item.systemKey || '';
        var gid = String(g.id || '');
        var profiles = Array.isArray(g.profiles) ? g.profiles.filter(function (pr) { return pr && pr.id != null; }) : [];
        var preferredId = '';
        if (pendingProfile && pendingProfile.systemKey === systemKey
                && String(pendingProfile.groupId || '') === gid) {
            preferredId = String(pendingProfile.profileId || '');
        }
        if (pendingFile) {
            profiles.forEach(function (pr) {
                if (!preferredId && profileAllItemFiles(pr).indexOf(pendingFile) >= 0) {
                    preferredId = String(pr.id || '');
                }
            });
        }
        var activeId = resolveProfileId(g, options, preferredId);
        var reqBadge = g.required
            ? '<span class="gm-badge gm-badge-danger">' + esc(t('gm_settings_schema_bios_required', '必选')) + '</span>'
            : '<span class="gm-badge gm-badge-muted">' + esc(t('gm_settings_schema_bios_optional', '可选')) + '</span>';
        var html = '<div class="gm-schema-group gm-schema-profile-group" data-group-id="' + esc(gid) + '" data-profile-group="1">' +
            '<div class="gm-schema-group-head"><span class="gm-field-label">' + esc(g.title || gid) + '</span>' + reqBadge + '</div>' +
            (g.note ? '<div class="gm-hint gm-schema-group-note">' + esc(g.note) + '</div>' : '') +
            '<div class="gm-schema-select-row">' +
                '<select class="gm-select gm-schema-select gm-schema-profile-select" name="' + esc(prefix) + 'SchemaProfile_' + esc(gid) +
                    '" data-group-id="' + esc(gid) + '"' + (locked ? ' disabled' : '') + '>' +
                    profiles.map(function (pr) {
                        var pid = String(pr.id || '');
                        return '<option value="' + esc(pid) + '"' + (pid === activeId ? ' selected' : '') + '>' +
                            esc(pr.title || pid) + '</option>';
                    }).join('') +
                '</select>' +
            '</div>';
        profiles.forEach(function (pr) {
            var pid = String(pr.id || '');
            var active = pid === activeId;
            var allFiles = profileAllItemFiles(pr);
            var groupSelected = (selection || []).filter(function (f) { return allFiles.indexOf(f) >= 0; });
            if (pendingFile && allFiles.indexOf(pendingFile) >= 0 && groupSelected.indexOf(pendingFile) < 0) {
                groupSelected.push(pendingFile);
            }
            var itemField = prefix + 'SchemaBios_' + gid + '_' + pid;
            var renderItem = function (entry, optional) {
                var file = entry.file || '';
                var installed = !!entry.installed && entry.satisfied !== false;
                var checked = groupSelected.indexOf(file) >= 0;
                var light = biosLightCls(entry);
                var dis = locked || !installed;
                return '<label class="gm-check gm-check-sm gm-schema-all-item' + (dis ? ' disabled' : '') + '">' +
                    '<input type="checkbox" name="' + esc(itemField) + '" value="' + esc(file) +
                        '" data-profile-group="' + esc(gid) + '" data-profile-id="' + esc(pid) +
                        '" data-installed="' + (installed ? '1' : '0') + '"' +
                        (checked ? ' checked' : '') + (dis ? ' disabled' : '') + '>' +
                    '<span class="gm-light gm-light-' + light + '"></span>' +
                    '<span class="gm-schema-all-file">' + esc(file) + '</span>' +
                    (optional ? '<span class="gm-badge gm-badge-muted">' + esc(t('gm_settings_schema_bios_optional', '可选')) + '</span>' : '') +
                    (entry.desc ? '<span class="gm-schema-all-desc">' + esc(entry.desc) + '</span>' : '') +
                '</label>';
            };
            var itemsHtml = '';
            normalizeSchemaItems(pr.items).forEach(function (entry) { itemsHtml += renderItem(entry, false); });
            normalizeSchemaItems(pr.optionalItems || []).forEach(function (entry) { itemsHtml += renderItem(entry, true); });
            var uploadBtn = '<button type="button" class="gm-btn gm-btn-sm gm-schema-upload-btn" data-action="schema-upload-open" data-system-key="' +
                esc(systemKey) + '" data-group-id="' + esc(gid) + '" data-profile-id="' + esc(pid) + '"' +
                (locked ? ' disabled' : '') + '>' +
                esc(t('gm_settings_schema_upload_btn', '上传 BIOS')) + '</button>';
            html += '<div class="gm-schema-profile-panel" data-profile-group="' + esc(gid) +
                '" data-profile-id="' + esc(pid) + '"' + (active ? '' : ' hidden') + '>' +
                (pr.note ? '<div class="gm-hint gm-schema-group-note gm-schema-profile-note">' + esc(pr.note) + '</div>' : '') +
                '<div class="gm-schema-all-list">' + itemsHtml + '</div>' +
                '<div class="gm-schema-all-actions">' + uploadBtn + '</div>' +
                '<input type="file" class="gm-hidden-input gm-schema-upload-input" data-system-key="' + esc(systemKey) +
                    '" data-group-id="' + esc(gid) + '" data-profile-id="' + esc(pid) + '">' +
                '</div>';
        });
        html += '</div>';
        return html;
    }

    /**
     * 按机种 settings.biosGroups 渲染 BIOS 选择：
     * one 组为下拉框（选项带 🟢/🟡/🔴 状态，缺失项不可选）；
     * all / multi 组为紧凑多选列表（all 组全部必选，multi 组可多选、required 时至少选一个）；
     * profile 组为机型下拉 + 各机型独立的 BIOS 面板（见 renderSchemaProfileGroup）；
     * 每组提供「上传 BIOS」按钮，上传成功后自动选中并出现在下拉框中。
     * prefix 区分页面/弹窗表单的控件 name；locked 为 true 时禁用 BIOS 编辑（继承上级）；modeHtml 嵌入 BIOS 选择方式区块。
     */
    function renderSchemaBiosFieldset(item, selection, pendingFile, options, pendingProfile, prefix, locked, modeHtml) {
        var settings = item.settings || {};
        var groups = Array.isArray(settings.biosGroups) ? settings.biosGroups : [];
        var systemKey = item.systemKey || '';
        var allGroupsOptional = groups.length > 0 && groups.every(function (g) {
            return !g || !g.required;
        });
        var html = '<fieldset class="gm-fieldset" id="' + esc(prefix) + 'SchemaBiosFieldset"><legend>' +
            esc(t('gm_settings_bios', 'BIOS 设置')) + '</legend>';
        if (allGroupsOptional) {
            html += '<div class="gm-bios-optional-note">' +
                '<span class="gm-bios-optional-icon">ℹ</span>' +
                '<span>' + esc(t('gm_settings_bios_optional_notice', '该机种的 BIOS 为可选项：不安装也可正常启动游戏；安装后启动时会按所选文件注入。')) + '</span>' +
                '</div>';
        }
        if (modeHtml) html += modeHtml;
        groups.forEach(function (g) {
            if (!g) return;
            if (g.type === 'profile') {
                html += renderSchemaProfileGroup(item, g, selection, pendingFile, options || {}, pendingProfile, prefix, locked);
                return;
            }
            if (!Array.isArray(g.items)) return;
            var gid = String(g.id || '');
            var isAll = g.type === 'all';
            var isMulti = g.type === 'multi';
            var isCheckList = isAll || isMulti;
            var fieldName = prefix + 'SchemaBios_' + gid;
            var items = g.items.map(function (it) {
                return (it && typeof it === 'object') ? it : { file: String(it || '') };
            }).filter(function (it) { return it && it.file; });
            var files = items.map(function (it) { return it.file; });
            var groupSelected = (selection || []).filter(function (f) { return files.indexOf(f) >= 0; });
            var pendingInGroup = pendingFile && files.indexOf(pendingFile) >= 0;
            if (pendingInGroup) {
                if (isCheckList) {
                    if (groupSelected.indexOf(pendingFile) < 0) groupSelected.push(pendingFile);
                } else {
                    groupSelected = [pendingFile];
                }
            }
            var reqBadge = g.required
                ? '<span class="gm-badge gm-badge-danger">' + esc(t('gm_settings_schema_bios_required', '必选')) + '</span>'
                : '<span class="gm-badge gm-badge-muted">' + esc(t('gm_settings_schema_bios_optional', '可选')) + '</span>';
            var acceptExts = Array.isArray(g.customExtensions) ? g.customExtensions : [];
            var acceptAttr = acceptExts.length ? ' accept="' + esc(acceptExts.join(',')) + '"' : '';
            var uploadBtn = '<button type="button" class="gm-btn gm-btn-sm gm-schema-upload-btn" data-action="schema-upload-open" data-system-key="' +
                esc(systemKey) + '" data-group-id="' + esc(gid) + '"' + acceptAttr +
                (locked ? ' disabled' : '') + '>' +
                esc(t('gm_settings_schema_upload_btn', '上传 BIOS')) + '</button>';
            html += '<div class="gm-schema-group" data-group-id="' + esc(gid) + '">' +
                '<div class="gm-schema-group-head"><span class="gm-field-label">' + esc(g.title || gid) + '</span>' + reqBadge +
                    (g.allowCustom ? '<span class="gm-badge gm-badge-info">' + esc(t('gm_settings_schema_custom_allowed', '支持自定义上传')) + '</span>' : '') +
                '</div>' +
                (g.note ? '<div class="gm-hint gm-schema-group-note">' + esc(g.note) + '</div>' : '') +
                (!g.required ? '<div class="gm-hint gm-schema-group-optional-hint">' + esc(t('gm_settings_schema_group_optional_hint', '此 BIOS 为可选项：可以不选择直接保存，未选择时不会注入模拟器。')) + '</div>' : '');
            if (isCheckList) {
                html += '<div class="gm-schema-all-list">';
                items.forEach(function (entry) {
                    var file = entry.file || '';
                    var installed = !!entry.installed && entry.satisfied !== false;
                    var checked = groupSelected.indexOf(file) >= 0;
                    var light = biosLightCls(entry);
                    var dis = locked || !installed;
                    html += '<label class="gm-check gm-check-sm gm-schema-all-item' + (dis ? ' disabled' : '') + '">' +
                        '<input type="checkbox" name="' + esc(fieldName) + '" value="' + esc(file) + '" data-installed="' + (installed ? '1' : '0') + '"' +
                            (checked ? ' checked' : '') + (dis ? ' disabled' : '') + '>' +
                        '<span class="gm-light gm-light-' + light + '"></span>' +
                        '<span class="gm-schema-all-file">' + esc(file) + '</span>' +
                        (entry.desc ? '<span class="gm-schema-all-desc">' + esc(entry.desc) + '</span>' : '') +
                    '</label>';
                });
                html += '</div><div class="gm-schema-all-actions">' + uploadBtn + '</div>';
            } else {
                var selectedFile = groupSelected.length ? groupSelected[0] : '';
                if (!selectedFile && g.required) {
                    var defaultUsable = g.defaultFile && items.some(function (it) {
                        return it.file === g.defaultFile && it.installed && it.satisfied !== false;
                    });
                    if (defaultUsable) {
                        selectedFile = g.defaultFile;
                    } else {
                        var firstInstalled = null;
                        items.forEach(function (it) {
                            if (!firstInstalled && it.installed && it.satisfied !== false) firstInstalled = it.file;
                        });
                        if (firstInstalled) selectedFile = firstInstalled;
                    }
                }
                var selectedEntry = null;
                items.forEach(function (it) { if (it.file === selectedFile) selectedEntry = it; });
                html += '<div class="gm-schema-select-row">' +
                    '<select class="gm-select gm-schema-select" name="' + esc(fieldName) + '" data-group-id="' + esc(gid) + '"' +
                        (locked ? ' disabled' : '') + '>';
                if (!g.required) {
                    html += '<option value="" data-installed="0"' + (!selectedFile ? ' selected' : '') + '>' +
                        esc(t('gm_settings_schema_bios_none', '不使用')) + '</option>';
                } else if (!selectedFile) {
                    html += '<option value="" data-installed="0" selected disabled>' +
                        esc(t('gm_settings_schema_bios_placeholder', '请先上传或选择 BIOS 文件')) + '</option>';
                }
                items.forEach(function (entry) {
                    var installed = !!entry.installed && entry.satisfied !== false;
                    var light = biosLightCls(entry);
                    var ver = BIOS_VERIF[entry.verification] || BIOS_VERIF.missing;
                    var verLabel = t(ver.key, ver.fb);
                    var prefix = light === 'green' ? '🟢' : (light === 'yellow' ? '🟡' : '🔴');
                    var descText = entry.desc || (entry.custom ? t('gm_settings_schema_custom_tag', '自定义') : '');
                    var label = prefix + ' ' + (descText ? descText + ' — ' : '') + entry.file;
                    if (!installed) label += ' (' + t('gm_settings_schema_bios_missing_short', '缺失') + ')';
                    var selected = entry.file === selectedFile;
                    html += '<option value="' + esc(entry.file) + '"' +
                        ' data-installed="' + (installed ? '1' : '0') + '"' +
                        ' data-desc="' + esc(entry.desc || '') + '"' +
                        ' data-note="' + esc(entry.note || '') + '"' +
                        ' data-md5="' + esc(entry.md5 || '') + '"' +
                        ' data-light="' + esc(light) + '"' +
                        ' data-verif="' + esc(verLabel) + '"' +
                        ' data-verif-cls="' + esc(ver.cls) + '"' +
                        ' data-custom="' + (entry.custom ? '1' : '0') + '"' +
                        (selected ? ' selected' : '') + (installed ? '' : ' disabled') + '>' +
                        esc(label) + '</option>';
                });
                html += '</select>' + uploadBtn + '</div>' +
                    '<div class="gm-schema-selected-hint" data-hint-for="' + esc(gid) + '">' +
                        schemaSelectedHintHtml(selectedEntry) + '</div>';
            }
            html += '<input type="file" class="gm-hidden-input gm-schema-upload-input" data-system-key="' + esc(systemKey) +
                '" data-group-id="' + esc(gid) + '"' + acceptAttr + '>';
            html += '</div>';
        });
        html += '<div class="gm-hint">' + esc(t('gm_settings_schema_bios_hint',
            '仅选中的 BIOS 会在启动时注入模拟器；上传文件会按文件名/MD5 匹配官方条目，未命中且允许自定义时保留原文件名并出现在下拉框中；状态灯：🟢 MD5 一致或无官方 MD5，🟡 MD5 不一致，🔴 缺失。')) + '</div>';
        html += '</fieldset>';
        return html;
    }

    // ==================== 核心选项（settings.coreOptions） ====================

    function coreOptionChoices(def) {
        var raw = (def && Array.isArray(def.choices)) ? def.choices : [];
        var result = [];
        raw.forEach(function (c) {
            if (c == null) return;
            var value = (typeof c === 'object') ? c.value : c;
            if (value == null) return;
            var label = (typeof c === 'object' && c.label != null) ? c.label : String(value);
            result.push({ value: String(value), label: String(label) });
        });
        return result;
    }

    function coreOptionCurrentValue(def, options) {
        if (!def || !def.key) return '';
        var key = String(def.key);
        if (options && typeof options === 'object' && options[key] != null) {
            return String(options[key]);
        }
        if (def.defaultValue != null) return String(def.defaultValue);
        var choices = coreOptionChoices(def);
        return choices.length ? choices[0].value : '';
    }

    /** 核心选项是否适用于指定核心：def.cores 为空或未指定核心时视为全部核心 */
    function coreOptionAppliesToCore(def, currentCore) {
        if (!def) return false;
        var cores = Array.isArray(def.cores) ? def.cores : null;
        if (!cores || !cores.length) return true;
        if (!currentCore) return true;
        return cores.indexOf(String(currentCore)) >= 0;
    }

    function renderCoreOptionField(def, ownOptions, inheritedOptions, scope, prefix) {
        var key = String(def.key);
        var choices = coreOptionChoices(def);
        if (!choices.length) return '';
        var own = (ownOptions && typeof ownOptions === 'object') ? ownOptions : {};
        var hasOwnVal = Object.prototype.hasOwnProperty.call(own, key) && own[key] != null;
        var ownVal = hasOwnVal ? String(own[key]) : '';
        var ownInChoices = hasOwnVal && choices.some(function (c) { return c.value === ownVal; });
        var inheritedValue = coreOptionCurrentValue(def, inheritedOptions);
        var inheritLabel = (scope === 'system')
            ? fmt(t('gm_scope_inherit_default', '默认（{0}）'), [inheritedValue])
            : fmt(t('gm_scope_inherit_current', '跟随上级（当前：{0}）'), [inheritedValue]);
        return '<div class="gm-field"><label for="' + esc(prefix) + 'CoreOpt_' + esc(key) + '">' +
            esc(def.title || key) + '</label>' +
            '<select id="' + esc(prefix) + 'CoreOpt_' + esc(key) + '" class="gm-select gm-core-option-select" name="' + esc(prefix) + 'CoreOption_' +
                esc(key) + '" data-core-option-key="' + esc(key) + '">' +
            '<option value="__inherit__"' + (!ownInChoices ? ' selected' : '') + '>' + esc(inheritLabel) + '</option>' +
            choices.map(function (c) {
                return '<option value="' + esc(c.value) + '"' + (ownInChoices && c.value === ownVal ? ' selected' : '') + '>' +
                    esc(c.label) + '</option>';
            }).join('') +
            (hasOwnVal && !ownInChoices ? '<option value="' + esc(ownVal) + '" selected>' + esc(ownVal) + '</option>' : '') +
            '</select>' +
            (def.note ? '<div class="gm-hint">' + esc(def.note) + '</div>' : '') +
        '</div>';
    }

    /**
     * 按机种 settings.coreOptions 渲染核心选项下拉框：
     * 选中值会写入本层 options（EmulatorJS 附加选项 JSON），选回「继承」则删除该键。
     * 多核心机种按当前核心（currentCore）过滤 def.cores，并按 def.group 分组折叠展示。
     */
    function renderCoreOptionsFieldset(defs, ownOptions, inheritedOptions, currentCore, scope, prefix) {
        var all = Array.isArray(defs) ? defs.filter(function (d) { return d && d.key; }) : [];
        if (!all.length) return '';
        var list = all.filter(function (d) { return coreOptionAppliesToCore(d, currentCore); });
        var html = '<fieldset class="gm-fieldset" id="' + esc(prefix) + 'CoreOptionsFieldset"><legend>' +
            esc(t('gm_settings_core_options', '模拟器设置（核心选项）')) + '</legend>';
        if (!list.length) {
            html += '<div class="gm-hint">' +
                esc(fmt(t('gm_settings_core_options_none_for_core', '当前核心（{0}）没有可用的核心选项。'), [currentCore || '-'])) +
                '</div></fieldset>';
            return html;
        }
        var openGroup = null;
        list.forEach(function (def, idx) {
            var fieldHtml = renderCoreOptionField(def, ownOptions, inheritedOptions, scope, prefix);
            if (!fieldHtml) return;
            var group = def.group ? String(def.group) : '';
            if (group !== openGroup) {
                if (openGroup) html += '</details>';
                if (group) {
                    html += '<details class="gm-core-option-group" id="' + esc(prefix) + 'CoreOptGroup_' + idx + '" open><summary>' +
                        esc(group) + '</summary>';
                }
                openGroup = group;
            }
            html += fieldHtml;
        });
        if (openGroup) html += '</details>';
        html += '</fieldset>';
        return html;
    }

    /** 把 options 文本域解析为对象：空视为 {}；非法 JSON 或非对象返回 ok=false */
    function parseOptionsTextarea(textarea) {
        var raw = textarea ? textarea.value.trim() : '';
        if (!raw) return { ok: true, value: {} };
        var parsed;
        try {
            parsed = JSON.parse(raw);
        } catch (e) {
            return { ok: false, value: null };
        }
        if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
            return { ok: false, value: null };
        }
        return { ok: true, value: parsed };
    }

    /** 核心选项下拉框改动时，把取值合并进本表单的高级选项 JSON 文本域（选回「继承」则删除该键） */
    function onCoreOptionChange(select) {
        if (!select) return;
        var key = select.getAttribute('data-core-option-key') || '';
        var form = select.closest('[data-scope-form]');
        if (!key || !form) return;
        var optionsEl = form.querySelector('textarea[data-field="options"]');
        if (!optionsEl) return;
        var parsedOpt = parseOptionsTextarea(optionsEl);
        if (!parsedOpt.ok) {
            showToast(t('gm_settings_options_invalid', '附加选项必须是一个合法的 JSON 对象，请检查格式'), 'error');
            return;
        }
        var opts = parsedOpt.value;
        if (select.value === '__inherit__') {
            delete opts[key];
        } else {
            opts[key] = select.value;
        }
        optionsEl.value = Object.keys(opts).length ? JSON.stringify(opts, null, 2) : '';
        updateEffectivePreviewForForm(form);
    }

    /** 手动编辑高级选项 JSON 后反向同步本表单的核心选项下拉框（JSON 合法时） */
    function syncCoreOptionSelectsForForm(form) {
        if (!form) return;
        var optionsEl = form.querySelector('textarea[data-field="options"]');
        if (!optionsEl) return;
        var parsedOpt = parseOptionsTextarea(optionsEl);
        if (!parsedOpt.ok) return;
        var own = parsedOpt.value;
        var item = resolveScopeItem(form);
        var defs = (item && item.settings && Array.isArray(item.settings.coreOptions)) ? item.settings.coreOptions : null;
        if (!defs || !defs.length) return;
        form.querySelectorAll('select.gm-core-option-select').forEach(function (sel) {
            var key = sel.getAttribute('data-core-option-key') || '';
            var def = null;
            defs.forEach(function (d) { if (d && String(d.key || '') === key) def = d; });
            if (!def) return;
            var hasOwnVal = Object.prototype.hasOwnProperty.call(own, key) && own[key] != null;
            if (!hasOwnVal) {
                sel.value = '__inherit__';
                return;
            }
            var value = String(own[key]);
            var choices = coreOptionChoices(def);
            if (choices.some(function (c) { return c.value === value; })) {
                sel.value = value;
            } else {
                sel.value = '__inherit__';
            }
        });
    }

    /** 刷新本表单的「合并后的生效选项预览」 */
    function updateEffectivePreviewForForm(form) {
        if (!form) return;
        var pre = form.querySelector('.gm-scope-effective-options');
        if (!pre) return;
        var parsedOpt = parseOptionsTextarea(form.querySelector('textarea[data-field="options"]'));
        if (!parsedOpt.ok) return;
        var item = resolveScopeItem(form);
        var inh = (item && item.inherited && item.inherited.options && typeof item.inherited.options === 'object') ? item.inherited.options : {};
        var merged = {};
        Object.keys(inh).forEach(function (k) { merged[k] = inh[k]; });
        Object.keys(parsedOpt.value).forEach(function (k) { merged[k] = parsedOpt.value[k]; });
        pre.textContent = Object.keys(merged).length ? JSON.stringify(merged, null, 2) : '{}';
    }

    /** 切换本表单的运行核心下拉后，按新核心重新过滤/分组渲染核心选项；已保存/编辑的值从高级选项文本域恢复 */
    function rerenderCoreOptionsForCore(select) {
        if (!select) return;
        var form = select.closest('[data-scope-form]');
        if (!form) return;
        var host = form.querySelector('[data-field="core-options-host"]');
        if (!host) return;
        var item = resolveScopeItem(form);
        var rawDefs = (item && item.settings && Array.isArray(item.settings.coreOptions)) ? item.settings.coreOptions : null;
        var defs = rawDefs ? rawDefs.filter(function (d) { return d && d.key; }) : [];
        if (!defs.length) return;
        var scope = form.getAttribute('data-scope-form') || 'system';
        var prefix = form.getAttribute('data-prefix') || scopePrefix(scope);
        var parsedOpt = parseOptionsTextarea(form.querySelector('textarea[data-field="options"]'));
        var own = parsedOpt.ok ? parsedOpt.value : {};
        var inheritedOptions = (item.inherited && item.inherited.options && typeof item.inherited.options === 'object') ? item.inherited.options : {};
        var fallback = host.getAttribute('data-default-core') || (item.effective && item.effective.core) || item.defaultCore || '';
        var currentCore = (select.value && select.value !== '__inherit__')
            ? select.value
            : ((item.inherited && item.inherited.core) || fallback);
        host.innerHTML = renderCoreOptionsFieldset(defs, own, inheritedOptions, currentCore, scope, prefix);
    }

    // ==================== 按平台上传 BIOS ====================

    async function submitSchemaUpload(input) {
        if (!input || !input.files || !input.files.length) return;
        var systemKey = input.getAttribute('data-system-key') || '';
        var groupId = input.getAttribute('data-group-id') || '';
        var profileId = input.getAttribute('data-profile-id') || '';
        var file = input.files[0];
        input.value = '';
        if (!systemKey) return;
        var fd = new FormData();
        fd.append('systemKey', systemKey);
        if (groupId) fd.append('groupId', groupId);
        fd.append('file', file);
        try {
            var data = await fetchJson(API + '/bios/system-upload', { method: 'POST', body: fd });
            state.pendingBiosSelect = { systemKey: data.systemKey || systemKey, file: data.targetFile || '' };
            state.pendingBiosProfile = profileId
                ? { systemKey: data.systemKey || systemKey, groupId: groupId, profileId: profileId }
                : null;
            state.globalBios = null;
            var warn = data.verification === 'unverified';
            var msg = fmt(t(warn ? 'gm_settings_schema_upload_ok_yellow' : 'gm_settings_schema_upload_ok_green',
                warn ? '已上传「{0}」，但 MD5 与 EmulatorJS 要求不一致（黄灯，仍可使用）'
                    : '已上传「{0}」并自动选中（绿灯）'),
                [data.targetFile || file.name || '']);
            showToast(msg, warn ? 'warning' : 'success');
            await syncAfterAssetsChange();
        } catch (e) {
            showToast(fmt(t('gm_settings_schema_upload_failed', '上传失败：{0}'), [e.message || '']), 'error');
        }
    }

    // ==================== 全局 BIOS 面板（批量导入 + 红黄绿灯总览） ====================

    async function loadGlobalBiosStatus(force) {
        if (state.globalBiosLoading) return;
        if (!force && state.globalBios) return;
        state.globalBiosLoading = true;
        if (state.view === 'settings' && state.settingsGlobal) renderSettingsDetail();
        try {
            var data = await fetchJson(API + '/bios/status');
            state.globalBios = data;
        } catch (e) {
            console.error('gamemode: 加载全局 BIOS 状态失败', e);
            state.globalBios = { systems: [], loadError: (e && e.message) || '' };
            showToast(t('gm_settings_global_load_failed', '全局 BIOS 状态加载失败'), 'error');
        } finally {
            state.globalBiosLoading = false;
            if (state.view === 'settings' && state.settingsGlobal) renderSettingsDetail();
        }
    }

    function collectGlobalPickedFiles() {
        var files = [];
        ['gmGlobalBiosFiles', 'gmGlobalBiosFolder'].forEach(function (id) {
            var input = byId(id);
            if (!input || !input.files) return;
            Array.prototype.slice.call(input.files).forEach(function (f) {
                if (!f) return;
                var name = String(f.name || '');
                if (!name || name === '.DS_Store' || name === 'Thumbs.db' || name.indexOf('._') === 0) return;
                files.push(f);
            });
        });
        return files;
    }

    function updateGlobalPickedLabel() {
        var el = byId('gmGlobalBiosPicked');
        if (!el) return;
        var files = collectGlobalPickedFiles();
        if (!files.length) {
            el.textContent = t('gm_settings_global_no_pick', '尚未选择文件（支持多文件 / 文件夹 / ZIP）');
            return;
        }
        var names = files.slice(0, 3).map(function (f) { return f.name; }).join(', ');
        el.textContent = fmt(t('gm_settings_global_picked', '已选择 {0} 个文件：{1}'),
            [files.length, names + (files.length > 3 ? ' …' : '')]);
    }

    function globalImportReportHtml(report) {
        var r = report || {};
        var summary = fmt(
            t('gm_settings_global_import_done', '全局导入完成：扫描 {0}，识别 {1}（MD5 一致 {2}，不一致 {3}），未识别 {4}，跳过 {5}，错误 {6}'),
            [intVal(r.scannedFiles), intVal(r.recognizedFiles),
                Math.max(0, intVal(r.recognizedFiles) - intVal(r.hashMismatchCount)),
                intVal(r.hashMismatchCount), intVal(r.unrecognizedCount), intVal(r.skippedCount), intVal(r.errorCount)]
        );
        var html = '<div class="gm-import-summary' + (r.success === false ? ' error' : '') + '">' + esc(summary) + '</div>';
        var items = Array.isArray(r.items) ? r.items : [];
        items.forEach(function (it) {
            if (!it) return;
            var targets = Array.isArray(it.canonicalFiles) ? it.canonicalFiles : [];
            var arrow = targets.length ? ' → ' + targets.join(', ') : '';
            var light = it.hashMatch === false ? 'yellow' : 'green';
            var hashTag = it.hashMatch === false
                ? t('gm_settings_global_hash_mismatch', 'MD5 不一致')
                : (it.hashMatch === true ? t('gm_settings_global_hash_match', 'MD5 一致') : t('gm_settings_global_hash_none', '无官方 MD5'));
            var added = [];
            if (Array.isArray(it.written) && it.written.length) added.push(t('gm_settings_global_written', '新写入'));
            if (Array.isArray(it.replaced) && it.replaced.length) added.push(t('gm_settings_global_replaced', '覆盖'));
            if (Array.isArray(it.unchanged) && it.unchanged.length) added.push(t('gm_settings_global_unchanged', '已存在未变'));
            html += '<div class="gm-import-line gm-global-result-line">' +
                '<span class="gm-light gm-light-' + light + '"></span>' +
                '<span class="gm-global-result-text">' + esc((it.source || '') + arrow) + '</span>' +
                '<span class="gm-import-meta">[' + esc(hashTag + (added.length ? ' · ' + added.join('/') : '')) + ']</span>' +
            '</div>';
        });
        var unrecognized = Array.isArray(r.unrecognized) ? r.unrecognized : [];
        unrecognized.forEach(function (u) {
            html += '<div class="gm-import-line gm-global-result-line warn">' +
                '<span class="gm-light gm-light-red"></span>' +
                '<span class="gm-global-result-text">' + esc((u && u.source) || '') + '</span>' +
                '<span class="gm-import-meta">[' + esc(t('gm_settings_global_unrecognized', '未识别')) + ']</span>' +
            '</div>';
        });
        var skipped = Array.isArray(r.skipped) ? r.skipped : [];
        skipped.forEach(function (s) {
            html += '<div class="gm-import-line gm-global-result-line warn">' +
                '<span class="gm-light gm-light-red"></span>' +
                '<span class="gm-global-result-text">' + esc((s && s.source) || '') + '</span>' +
                '<span class="gm-import-meta">[' + esc(t('gm_settings_global_skipped', '跳过') + (s && s.reason ? ': ' + s.reason : '')) + ']</span>' +
            '</div>';
        });
        var errors = Array.isArray(r.errors) ? r.errors : [];
        errors.forEach(function (er) {
            html += '<div class="gm-import-line gm-global-result-line warn">' +
                '<span class="gm-light gm-light-red"></span>' +
                '<span class="gm-global-result-text">' + esc(((er && er.source) || '') + ': ' + ((er && er.message) || '')) + '</span>' +
            '</div>';
        });
        return html;
    }

    async function submitGlobalBiosImport() {
        var files = collectGlobalPickedFiles();
        if (!files.length) {
            showToast(t('gm_settings_global_import_pick', '请先选择要导入的 BIOS 文件、ZIP 或文件夹'), 'warning');
            return;
        }
        var btn = byId('gmGlobalBiosImportBtn');
        if (btn) {
            btn.disabled = true;
            btn.textContent = t('gm_settings_global_importing', '正在全局导入...');
        }
        var fd = new FormData();
        files.forEach(function (f) { fd.append('files', f); });
        try {
            var report = await fetchJson(API + '/bios/upload', { method: 'POST', body: fd });
            state.globalImportReport = report;
            ['gmGlobalBiosFiles', 'gmGlobalBiosFolder'].forEach(function (id) {
                var input = byId(id);
                if (input) input.value = '';
            });
            state.globalBios = null;
            await refreshPlatforms();
            reconcileSelection();
            if (state.systemsLoaded) await refreshSystems(true);
            await loadGlobalBiosStatus(true);
            refreshViewsAfterChange();
            showToast(t('gm_settings_bios_import_done_short', 'BIOS 导入完成'),
                report && report.success === false ? 'warning' : 'success');
        } catch (e) {
            state.globalImportReport = { success: false, items: [], errors: [{ source: '', message: e.message || '' }] };
            if (state.view === 'settings' && state.settingsGlobal) renderSettingsDetail();
            showToast(fmt(t('gm_settings_bios_import_failed', '导入失败：{0}'), [e.message || '']), 'error');
        } finally {
            var btnNow = byId('gmGlobalBiosImportBtn');
            if (btnNow) {
                btnNow.disabled = false;
                btnNow.textContent = t('gm_settings_global_import_btn', '开始全局导入');
            }
        }
    }

    function renderGlobalBiosSystems(systems) {
        return '<div class="gm-global-systems">' + systems.map(function (sys) {
            var key = sys.key || '';
            var name = sys.name || key;
            var entries = Array.isArray(sys.entries) ? sys.entries : [];
            if (!entries.length) return '';
            var installed = entries.filter(function (e) { return e && e.installed; }).length;
            var green = 0, yellow = 0, red = 0;
            entries.forEach(function (e) {
                var c = biosLightCls(e);
                if (c === 'green') green++;
                else if (c === 'yellow') yellow++;
                else red++;
            });
            var ok = sys.biosRequiredSatisfied !== false;
            var hasRequired = entries.some(function (e) {
                return e && (e.requirement === 'required' || e.requirement === 'conditional');
            });
            var sysLight = (installed === 0 || !ok) ? 'red' : (intVal(sys.unverifiedEntryCount) > 0 ? 'yellow' : 'green');
            var rowsHtml = entries.map(function (e) {
                var light = biosLightCls(e);
                var req = BIOS_REQ[e.requirement] || BIOS_REQ.unspecified;
                var ver = BIOS_VERIF[e.verification] || BIOS_VERIF.missing;
                var md5 = e.fileMd5 || e.md5 || '';
                return '<div class="gm-global-entry' + (e.installed ? '' : ' missing') + '">' +
                    '<span class="gm-light gm-light-' + light + '"></span>' +
                    '<div class="gm-global-entry-body">' +
                        '<div class="gm-global-entry-head">' +
                            '<span class="gm-global-entry-file">' + esc(e.file || '') + '</span>' +
                            (e.custom ? '<span class="gm-badge gm-badge-info">' + esc(t('gm_settings_schema_custom_tag', '自定义')) + '</span>' : '') +
                            '<span class="gm-badge gm-badge-' + req.cls + '">' + esc(t(req.key, req.fb)) + '</span>' +
                            '<span class="gm-badge gm-badge-' + ver.cls + '">' + esc(t(ver.key, ver.fb)) + '</span>' +
                        '</div>' +
                        (e.desc ? '<div class="gm-global-entry-desc">' + esc(e.desc) + '</div>' : '') +
                        (md5 ? '<div class="gm-global-entry-md5">MD5: ' + esc(md5) + '</div>' : '') +
                    '</div>' +
                '</div>';
            }).join('');
            return '<details class="gm-global-system"' + (installed > 0 ? ' open' : '') + '>' +
                '<summary class="gm-global-system-summary">' +
                    '<span class="gm-light gm-light-' + sysLight + '"></span>' +
                    '<span class="gm-global-sys-name">' + esc(name) + '</span>' +
                    '<code class="gm-global-sys-key">' + esc(key) + '</code>' +
                    (hasRequired ? '' : '<span class="gm-badge gm-badge-muted">' + esc(t('gm_settings_global_no_required', '无必需 BIOS')) + '</span>') +
                    '<span class="gm-global-sys-counts">' +
                        '<span class="gm-global-count gm-global-count-green">🟢 ' + green + '</span>' +
                        '<span class="gm-global-count gm-global-count-yellow">🟡 ' + yellow + '</span>' +
                        '<span class="gm-global-count gm-global-count-red">🔴 ' + red + '</span>' +
                    '</span>' +
                '</summary>' +
                '<div class="gm-global-entries">' + rowsHtml + '</div>' +
            '</details>';
        }).join('') + '</div>';
    }

    function renderGlobalBiosPanel(box) {
        var g = state.globalBios;
        var systems = (g && Array.isArray(g.systems)) ? g.systems.slice() : [];
        systems.sort(function (a, b) {
            var ia = intVal(a && a.installedCount);
            var ib = intVal(b && b.installedCount);
            if ((ia > 0) !== (ib > 0)) return ia > 0 ? -1 : 1;
            return String((a && (a.name || a.key)) || '').localeCompare(String((b && (b.name || b.key)) || ''));
        });
        var html = '<div class="gm-detail-head"><div>' +
            '<div class="gm-detail-title">' + esc(t('gm_settings_global_bios', '全局 BIOS')) +
                '<span class="gm-sys-tag">' + esc(t('gm_settings_global_title', '全局批量导入与状态总览')) + '</span>' +
            '</div>' +
            '<div class="gm-detail-sub">' + esc(t('gm_settings_global_desc', '不限定特定系统：自动遍历所选文件，按文件名/MD5 识别并归档；MD5 与 EmulatorJS 要求一致显示绿灯，不一致显示黄灯，缺失显示红灯。')) + '</div>' +
        '</div></div>';

        html += '<div class="gm-global-import-box">' +
            '<div class="gm-field-label">' + esc(t('gm_settings_global_import_title', '批量导入 BIOS（全局）')) + '</div>' +
            '<div class="gm-hint">' + esc(t('gm_settings_global_import_desc', '选择任意数量的 BIOS 文件、文件夹或 ZIP 压缩包，系统会遍历每个文件：文件名（或别名）匹配即按规范条目导入，并标注 MD5 校验结果。')) + '</div>' +
            '<div class="gm-global-import-row">' +
                '<label class="gm-btn gm-btn-sm gm-global-pick-btn" for="gmGlobalBiosFiles">' + esc(t('gm_settings_global_pick_files', '选择文件')) + '</label>' +
                '<label class="gm-btn gm-btn-sm gm-global-pick-btn" for="gmGlobalBiosFolder">' + esc(t('gm_settings_global_pick_folder', '选择文件夹')) + '</label>' +
                '<span id="gmGlobalBiosPicked" class="gm-global-picked">' + esc(t('gm_settings_global_no_pick', '尚未选择文件（支持多文件 / 文件夹 / ZIP）')) + '</span>' +
                '<button type="button" class="gm-btn gm-btn-primary gm-btn-sm" data-action="global-bios-import" id="gmGlobalBiosImportBtn">' + esc(t('gm_settings_global_import_btn', '开始全局导入')) + '</button>' +
            '</div>' +
            '<input type="file" id="gmGlobalBiosFiles" class="gm-hidden-input" multiple>' +
            '<input type="file" id="gmGlobalBiosFolder" class="gm-hidden-input" webkitdirectory multiple>' +
        '</div>';

        html += '<div id="gmGlobalBiosResult" class="gm-import-result gm-global-result"' + (state.globalImportReport ? '' : ' style="display:none"') + '>' +
            (state.globalImportReport ? globalImportReportHtml(state.globalImportReport) : '') + '</div>';

        html += '<div class="gm-global-legend">' +
            '<span><span class="gm-light gm-light-green"></span>' + esc(t('gm_settings_global_light_green', '绿灯：MD5 与 EmulatorJS 要求一致（或无官方 MD5）')) + '</span>' +
            '<span><span class="gm-light gm-light-yellow"></span>' + esc(t('gm_settings_global_light_yellow', '黄灯：MD5 与官方不一致（仍可使用）')) + '</span>' +
            '<span><span class="gm-light gm-light-red"></span>' + esc(t('gm_settings_global_light_red', '红灯：缺失 / 未识别')) + '</span>' +
        '</div>';

        html += '<div class="gm-global-status-head">' +
            '<span class="gm-field-label">' + esc(t('gm_settings_global_status_title', '各机种 BIOS 状态总览')) + '</span>' +
            '<button type="button" class="gm-btn gm-btn-sm" data-action="global-bios-refresh"' + (state.globalBiosLoading ? ' disabled' : '') + '>' +
                esc(state.globalBiosLoading ? t('gm_settings_global_loading', '加载中...') : t('gm_settings_global_refresh', '刷新状态')) +
            '</button>' +
        '</div>';

        if (!g) {
            html += '<div class="gm-empty gm-global-loading"><div class="gm-empty-text">' +
                esc(t('gm_settings_global_loading', '加载中...')) + '</div></div>';
        } else if (!systems.length) {
            html += '<div class="gm-empty"><div class="gm-empty-text">' +
                esc(g.loadError
                    ? (t('gm_settings_global_load_failed', '全局 BIOS 状态加载失败') + ': ' + g.loadError)
                    : t('gm_settings_global_no_data', '暂无 BIOS 状态数据')) + '</div></div>';
        } else {
            html += renderGlobalBiosSystems(systems);
        }
        box.innerHTML = html;
    }

    // ==================== 统一 scope 表单（系统 / 平台 / 游戏） ====================

    /** 根据表单节点解析当前 scope 对应的 item（系统 / 弹窗平台 / 弹窗游戏） */
    function resolveScopeItem(form) {
        if (!form) return null;
        var scope = form.getAttribute('data-scope-form') || '';
        var id = form.getAttribute('data-scope-id') || '';
        if (scope === 'system') return findSystem(form.getAttribute('data-system-key') || id);
        if (state.scopeModal && state.scopeModal.scope === scope && toId(state.scopeModal.id) === toId(id)) {
            return state.scopeModal.item;
        }
        if (scope === 'platform') return findPlatform(id);
        return null;
    }

    /** 从本表单的 schema BIOS 控件中收集选中的文件，并返回未满足的必选项标题 */
    function collectSchemaBiosSelection(form, prefix, schemaGroups) {
        var files = [];
        var needTitle = '';
        var needProfileTitle = '';
        if (!form) return { files: files, needTitle: needTitle, needProfileTitle: needProfileTitle };
        (schemaGroups || []).forEach(function (g) {
            if (!g) return;
            if (g.type === 'profile') {
                var pidGroup = String(g.id || '');
                var selEl = form.querySelector('select[name="' + prefix + 'SchemaProfile_' + pidGroup + '"]');
                var pid = selEl ? selEl.value : '';
                var profile = findProfile(g, pid) || findProfile(g, resolveProfileId(g, null, ''));
                if (!profile) return;
                var panel = form.querySelector('.gm-schema-profile-panel[data-profile-group="' + pidGroup +
                    '"][data-profile-id="' + String(profile.id || '') + '"]');
                var pickedProfile = [];
                if (panel) {
                    panel.querySelectorAll('input[type="checkbox"]:checked').forEach(function (el) {
                        if (!el.disabled) pickedProfile.push(el.value);
                    });
                }
                var reqFiles = normalizeSchemaItems(profile.items).map(function (it) { return it.file; });
                if (g.required && reqFiles.some(function (f) { return pickedProfile.indexOf(f) < 0; })) {
                    needProfileTitle = needProfileTitle || ((g.title || g.id) + ' / ' + (profile.title || profile.id));
                }
                pickedProfile.forEach(function (f) { if (files.indexOf(f) < 0) files.push(f); });
                return;
            }
            if (!Array.isArray(g.items)) return;
            var name = prefix + 'SchemaBios_' + String(g.id || '');
            var groupFiles = g.items.map(function (it) {
                return (it && typeof it === 'object') ? (it.file || '') : String(it || '');
            });
            if (g.type === 'all' || g.type === 'multi') {
                var picked = [];
                form.querySelectorAll('input[name="' + name + '"]:checked').forEach(function (el) {
                    if (!el.disabled) picked.push(el.value);
                });
                if (g.type === 'all') {
                    if (g.required && !groupFiles.every(function (f) { return picked.indexOf(f) >= 0; })) {
                        needTitle = needTitle || (g.title || g.id);
                    }
                } else if (g.required && !picked.length) {
                    needTitle = needTitle || (g.title || g.id);
                }
                picked.forEach(function (f) { if (files.indexOf(f) < 0) files.push(f); });
            } else {
                var sel = form.querySelector('select[name="' + name + '"]');
                var opt = sel && sel.options[sel.selectedIndex];
                var val = (opt && opt.getAttribute('data-installed') === '1') ? opt.value : '';
                if (g.required && !val) needTitle = needTitle || (g.title || g.id);
                if (val && files.indexOf(val) < 0) files.push(val);
            }
        });
        return { files: files, needTitle: needTitle, needProfileTitle: needProfileTitle };
    }

    /** 收集 legacy BIOS 勾选的已安装文件 */
    function collectLegacySelection(form, prefix) {
        var files = [];
        if (!form) return files;
        form.querySelectorAll('input[name="' + prefix + 'BiosFile"]:checked').forEach(function (cb) {
            if (!cb.disabled) files.push(cb.value);
        });
        return files;
    }
    /**
     * 三层设置（系统 / 平台 / 游戏）共用的统一设置表单 HTML。
     * 未显式设置的字段表示继承上级（系统层为内置默认）；保存时只提交本层 own 值。
     */
    function scopeFormHtml(item, scope, prefix) {
        var own = item.own || {};
        var inherited = item.inherited || {};
        var eff = item.effective || {};
        var sources = item.sources || {};
        var cores = Array.isArray(item.cores) ? item.cores : [];
        var defaultCore = item.defaultCore || '';
        var installedCores = Array.isArray(item.installedCores) ? item.installedCores : [];
        var coreNotes = (item.coreNotes && typeof item.coreNotes === 'object') ? item.coreNotes : null;
        var isSys = scope === 'system';
        var systemKey = item.systemKey || '';
        var scopeId = isSys ? systemKey : toId(scope === 'platform' ? item.platformId : item.gameId);
        if (scopeId == null) scopeId = '';
        var effectiveCore = eff.core || inherited.core || defaultCore;
        var effectiveCoreInstalled = (eff.coreInstalled !== undefined)
            ? !!eff.coreInstalled
            : (!!effectiveCore && installedCores.indexOf(effectiveCore) >= 0);
        var ownCore = own.core || '';
        var inhCore = inherited.core || '';
        var ownDisplay = (own.displayMode === 'fullscreen' || own.displayMode === 'window') ? own.displayMode : '';
        var inhDisplay = inherited.displayMode === 'window' ? 'window' : 'fullscreen';
        var ownBiosMode = own.biosMode || null;
        var ownBiosFiles = Array.isArray(own.biosFiles) ? own.biosFiles : [];
        var inhBiosMode = inherited.biosMode === 'manual' ? 'manual' : 'auto';
        var inhBiosFiles = Array.isArray(inherited.biosFiles) ? inherited.biosFiles : [];
        var availBios = Array.isArray(eff.availableBiosFiles) ? eff.availableBiosFiles : [];
        var resolvedBios = Array.isArray(eff.resolvedBiosFiles) ? eff.resolvedBiosFiles : [];
        var ownOptions = (own.options && typeof own.options === 'object' && !Array.isArray(own.options)) ? own.options : {};
        var inhOptions = (inherited.options && typeof inherited.options === 'object' && !Array.isArray(inherited.options)) ? inherited.options : {};
        var schemaGroups = (item.settings && Array.isArray(item.settings.biosGroups) && item.settings.biosGroups.length) ? item.settings.biosGroups : null;
        var rawCoreOptions = (item.settings && Array.isArray(item.settings.coreOptions)) ? item.settings.coreOptions : [];
        var coreOptionDefs = rawCoreOptions.filter(function (d) { return d && d.key; });
        var biosOptional = platformBiosOptional(item);
        var warnings = Array.isArray(item.warnings) ? item.warnings : [];
        var coreMissingText = t('gm_core_not_installed_short', '未安装');

        var pending = state.pendingBiosSelect;
        var pendingFile = null;
        if (pending) {
            state.pendingBiosSelect = null;
            if (pending.systemKey === systemKey) pendingFile = pending.file;
        }
        var pendingProfile = state.pendingBiosProfile;
        state.pendingBiosProfile = null;
        if (pendingProfile && pendingProfile.systemKey !== systemKey) pendingProfile = null;

        var html = '<div class="gm-settings-form gm-scope-form" id="' + esc(prefix) + 'ScopeForm" data-scope-form="' + esc(scope) +
            '" data-prefix="' + esc(prefix) + '" data-scope-id="' + esc(scopeId) + '" data-system-key="' + esc(systemKey) + '">';

        var layerHint = '';
        if (isSys) layerHint = t('gm_scope_layer_hint_system', '此处配置所有使用该机种的平台的默认值；平台设置与游戏设置可覆盖这些默认值。');
        else if (scope === 'platform') layerHint = fmt(t('gm_scope_layer_hint_platform', '未显式设置的项将继承系统设置（{0}）。'), [item.systemName || systemKey]);
        else layerHint = fmt(t('gm_scope_layer_hint_game', '未显式设置的项将继承平台设置（{0}）。'), [item.platformName || '']);
        html += '<div class="gm-scope-layer-hint">' + esc(layerHint) + '</div>';
        if (warnings.length) {
            html += '<div class="gm-detail-warnings">' + warnings.map(function (w) {
                var code = (w && w.code) || '';
                var danger = code === 'MISSING_REQUIRED_BIOS' || code === 'UNSUPPORTED_SYSTEM' || code === 'CORE_MISSING';
                return '<div class="gm-warning-item' + (danger ? ' danger' : '') + '">' + esc((w && w.message) || '') + '</div>';
            }).join('') + '</div>';
        }

        // ---- 基础设置 ----
        html += '<fieldset class="gm-fieldset"><legend>' + esc(t('gm_settings_basic', '基础设置')) + '</legend>';
        if (scope === 'platform') {
            html += '<div class="gm-field"><label class="gm-check"><input type="checkbox" id="' + esc(prefix) + 'Enabled" data-field="enabled"' +
                (item.enabled ? ' checked' : '') + '><span>' + esc(t('gm_settings_enabled', '在游戏模式中启用此平台')) + '</span></label></div>';
            html += '<div class="gm-field"><label for="' + esc(prefix) + 'Folder">' + esc(t('gm_settings_folder', '所属目录')) + '</label>' +
                '<div class="gm-folder-select-row">' +
                    '<select id="' + esc(prefix) + 'Folder" class="gm-select" data-field="folder">' +
                        folderOptionsHtml(platformFolderId(item), null, 'gm_settings_folder_ungrouped', '未归类（顶层）') +
                    '</select>' +
                    '<button type="button" class="gm-btn gm-btn-sm" data-action="folder-create">' + esc(t('gm_folder_new', '新建目录')) + '</button>' +
                '</div>' +
                '<div class="gm-hint">' + esc(t('gm_settings_folder_hint', '更改后立即生效：平台会归入所选目录，在左侧平台列表和「选择平台」页按目录层次显示；选择「未归类（顶层）」则不放入任何目录。')) + '</div>' +
                '</div>';
        }
        var inheritVal = isSys ? '' : '__inherit__';
        var defaultCoreLabel;
        if (isSys) {
            defaultCoreLabel = fmt(t('gm_settings_core_default', '默认核心（{0}）'), [defaultCore || '—']);
            if (defaultCore && installedCores.indexOf(defaultCore) < 0) defaultCoreLabel += ' · ' + coreMissingText;
        } else {
            defaultCoreLabel = fmt(t('gm_scope_inherit_current', '跟随上级（当前：{0}）'), [inhCore || defaultCore || '—']);
        }
        var coreGroups = Array.isArray(item.coreGroups) ? item.coreGroups : null;
        var renderCoreOption = function (c) {
            var selected = ownCore === c ? ' selected' : '';
            var star = c === defaultCore ? ' ★' : '';
            var missing = installedCores.indexOf(c) < 0 ? ' · ' + coreMissingText : '';
            return '<option value="' + esc(c) + '"' + selected + '>' + esc(c + star + missing) + '</option>';
        };
        var coreOptionsHtml = '';
        if (coreGroups && coreGroups.length) {
            var groupedCores = [];
            coreGroups.forEach(function (grp) {
                if (!grp || !Array.isArray(grp.cores) || !grp.cores.length) return;
                var label = grp.key === 'mame' ? t('gm_core_group_mame', 'MAME') : t('gm_core_group_fba', 'FBA / FBNeo');
                grp.cores.forEach(function (c) { if (groupedCores.indexOf(c) < 0) groupedCores.push(c); });
                coreOptionsHtml += '<optgroup label="' + esc(label) + '">' + grp.cores.map(renderCoreOption).join('') + '</optgroup>';
            });
            var restCores = cores.filter(function (c) { return groupedCores.indexOf(c) < 0; });
            if (restCores.length) coreOptionsHtml += restCores.map(renderCoreOption).join('');
        } else {
            coreOptionsHtml = cores.map(renderCoreOption).join('');
        }
        html += '<div class="gm-field"><label for="' + esc(prefix) + 'Core">' + esc(t('gm_settings_core', '运行核心（Core）')) + '</label>' +
            '<select id="' + esc(prefix) + 'Core" class="gm-select gm-scope-core-select" data-field="core">' +
                '<option value="' + esc(inheritVal) + '">' + esc(defaultCoreLabel) + '</option>' +
                coreOptionsHtml +
            '</select>';
        if (coreGroups && coreGroups.length) {
            html += '<div class="gm-hint">' + esc(t('gm_settings_core_groups_hint', '街机核心按 romset 选择：FBA / FBNeo 使用 fbneo / fbalpha 系核心，MAME 0.78 / 2003 使用 mame2003_plus / mame2003。MAME 系可运行大部分标准 FBA 游戏，但 FBA / FBNeo / HBMAME 改版（Hack）ROM 通常只能由 fbneo 系核心识别。')) + '</div>';
        }
        if (effectiveCore) {
            html += '<div class="gm-hint"><span class="gm-badge ' + (effectiveCoreInstalled ? 'gm-badge-ok' : 'gm-badge-danger') + '">' +
                esc(fmt(t('gm_settings_core_effective', '当前生效核心：{0}'), [effectiveCore]) + ' · ' +
                    (effectiveCoreInstalled ? t('gm_settings_core_installed_short', '已安装') : t('gm_core_not_installed_short', '未安装'))) +
                '</span> <span class="gm-scope-source-tag">' + esc(sourceLabel(sources.core)) + '</span></div>';
        }
        if (installedCores.length) {
            html += '<div class="gm-hint">' + esc(fmt(t('gm_settings_core_installed_list', '已安装核心（{0}）：{1}'), [installedCores.length, installedCores.join(', ')])) + '</div>';
        } else {
            html += '<div class="gm-hint">' + esc(t('gm_settings_core_none_installed', '尚未安装任何核心文件，请点击下方「导入核心（Core）」添加。')) + '</div>';
        }
        html += '<div class="gm-hint">' + esc(t('gm_settings_core_dir_hint', '核心文件按 EmulatorJS 规范命名平铺存放在 data/webplayer/cores/，本软件不提供任何核心文件。')) + '</div>';
        if (item.defaultCoreNote) html += '<div class="gm-hint">' + esc(item.defaultCoreNote) + '</div>';
        if (coreNotes) {
            Object.keys(coreNotes).forEach(function (k) {
                if (coreNotes[k]) html += '<div class="gm-hint"><code>' + esc(k) + '</code>: ' + esc(coreNotes[k]) + '</div>';
            });
        }
        html += '</div>';

        var displayRadioName = prefix + 'DisplayMode';
        var displayInheritLabel = isSys
            ? fmt(t('gm_scope_inherit_default', '默认（{0}）'), [displayModeLabel(inhDisplay)])
            : fmt(t('gm_scope_inherit_current', '跟随上级（当前：{0}）'), [displayModeLabel(inhDisplay)]);
        html += '<div class="gm-field"><span class="gm-field-label">' + esc(t('gm_settings_display_mode', '显示模式')) + '</span>' +
            '<div class="gm-radio-group">' +
                radio(displayRadioName, '__inherit__', displayInheritLabel, !ownDisplay) +
                radio(displayRadioName, 'fullscreen', t('gm_settings_display_fullscreen', '全屏'), ownDisplay === 'fullscreen') +
                radio(displayRadioName, 'window', t('gm_settings_display_window', '窗口'), ownDisplay === 'window') +
            '</div></div>';
        html += '</fieldset>';

        // ---- BIOS 设置 ----
        if (item.hasBiosTable) {
            var modeName = prefix + 'BiosMode';
            var ownModeKnown = (ownBiosMode === 'auto' || ownBiosMode === 'manual');
            var modeRadios = '';
            var lockedHintHtml = '';
            if (isSys) {
                modeRadios += radio(modeName, 'auto', t('gm_settings_bios_auto', '自动（使用全部已安装的 BIOS）'), ownBiosMode !== 'manual');
                modeRadios += radio(modeName, 'manual', t('gm_settings_bios_manual', '手动选择已安装的 BIOS 文件'), ownBiosMode === 'manual');
            } else {
                modeRadios += radio(modeName, '__inherit__', fmt(t('gm_scope_inherit_current', '跟随上级（当前：{0}）'), [biosModeShortLabel(inhBiosMode)]), !ownModeKnown);
                modeRadios += radio(modeName, 'auto', t('gm_settings_bios_auto', '自动（使用全部已安装的 BIOS）'), ownBiosMode === 'auto');
                modeRadios += radio(modeName, 'manual', t('gm_settings_bios_manual', '手动选择已安装的 BIOS 文件'), ownBiosMode === 'manual');
                if (!ownModeKnown) {
                    lockedHintHtml = '<div class="gm-hint gm-scope-bios-locked-hint">' +
                        esc(fmt(t('gm_scope_bios_locked_hint', '当前继承上级的 BIOS 设置（{0}），切换为「手动选择」后可编辑。'), [biosModeShortLabel(inhBiosMode)])) + '</div>';
                }
            }
            var modeBlock = '<div class="gm-field"><span class="gm-field-label">' + esc(t('gm_settings_bios_mode', 'BIOS 选择方式')) + '</span>' +
                '<div class="gm-radio-group">' + modeRadios + '</div>' + lockedHintHtml + '</div>';
            if (schemaGroups) {
                var locked = ownBiosMode !== 'manual';
                var schemaSelection = ownBiosMode === 'manual' ? ownBiosFiles : resolvedBios;
                html += renderSchemaBiosFieldset(item, schemaSelection, pendingFile, ownOptions, pendingProfile, prefix, locked, modeBlock);
            } else {
                var coreOnly = item.biosCoreOnly || '';
                html += '<fieldset class="gm-fieldset" id="' + esc(prefix) + 'BiosFieldset" data-field="bios-legacy"><legend>' + esc(t('gm_settings_bios', 'BIOS 设置')) + '</legend>';
                if (biosOptional) {
                    html += '<div class="gm-bios-optional-note"><span class="gm-bios-optional-icon">ℹ</span><span>' +
                        esc(t('gm_settings_bios_optional_notice', '该机种的 BIOS 为可选项：不安装也可正常启动游戏；安装后启动时会按所选文件注入。')) + '</span></div>';
                }
                html += modeBlock;
                if (coreOnly) {
                    html += '<div class="gm-hint">' + esc(fmt(t('gm_settings_bios_core_only', '该机种 BIOS 仅适用于核心 {0}；当前生效核心：{1}'), [coreOnly, effectiveCore || '-'])) + '</div>';
                }
                var modeVal;
                if (isSys) modeVal = ownBiosMode === 'manual' ? 'manual' : 'auto';
                else modeVal = ownModeKnown ? ownBiosMode : '__inherit__';
                var editDisabled = modeVal !== 'manual';
                var legacySelection;
                if (modeVal === 'manual') legacySelection = ownBiosFiles;
                else if (modeVal === '__inherit__') legacySelection = inhBiosMode === 'manual' ? inhBiosFiles : availBios;
                else legacySelection = availBios;
                if (pendingFile && availBios.indexOf(pendingFile) >= 0 && legacySelection.indexOf(pendingFile) < 0) {
                    legacySelection = legacySelection.concat([pendingFile]);
                }
                html += '<div class="gm-field"><span class="gm-field-label">' + esc(t('gm_settings_bios_files', '已安装且可用的 BIOS 文件')) + '</span>';
                if (availBios.length) {
                    html += '<div id="' + esc(prefix) + 'BiosFiles" class="gm-bios-files" data-field="bios-files">' + availBios.map(function (file) {
                        var checked = legacySelection.indexOf(file) >= 0;
                        return '<label class="gm-check gm-check-sm' + (editDisabled ? ' disabled' : '') + '">' +
                            '<input type="checkbox" name="' + esc(prefix) + 'BiosFile" value="' + esc(file) + '"' +
                            (checked ? ' checked' : '') + (editDisabled ? ' disabled' : '') + '>' +
                            '<span>' + esc(file) + '</span></label>';
                    }).join('') + '</div>';
                } else {
                    html += '<div id="' + esc(prefix) + 'BiosFiles" class="gm-bios-files" data-field="bios-files"><div class="gm-hint">' +
                        esc(biosOptional
                            ? t('gm_settings_bios_files_empty_optional', '该机种 BIOS 为可选项，尚未安装也可正常游玩；需要时可通过下方「导入 BIOS 文件」添加。')
                            : t('gm_settings_bios_files_empty', '尚未安装任何可用于该机种的 BIOS 文件，可通过下方「导入 BIOS 文件」添加。')) +
                        '</div></div>';
                }
                html += '</div></fieldset>';
            }
        }

        // ---- 核心选项 ----
        if (coreOptionDefs.length) {
            html += '<div id="' + esc(prefix) + 'CoreOptionsHost" data-field="core-options-host" data-default-core="' + esc(defaultCore) + '">' +
                renderCoreOptionsFieldset(coreOptionDefs, ownOptions, inhOptions, effectiveCore, scope, prefix) + '</div>';
        }

        // ---- 高级选项 ----
        var optionsLabel = isSys ? t('gm_settings_options', 'EmulatorJS 附加选项（JSON）') : t('gm_scope_options_own_label', '本层覆盖的附加选项（JSON）');
        var optionsHint = isSys
            ? t('gm_settings_options_hint', '留空表示不设置附加选项；填写时必须是一个 JSON 对象，可参考 EmulatorJS 文档。')
            : t('gm_scope_options_own_hint', '只填写本层需要覆盖的键；留空并保存表示完全继承上级。');
        var mergedPreview = {};
        Object.keys(inhOptions).forEach(function (k) { mergedPreview[k] = inhOptions[k]; });
        Object.keys(ownOptions).forEach(function (k) { mergedPreview[k] = ownOptions[k]; });
        html += '<fieldset class="gm-fieldset"><legend>' + esc(t('gm_settings_advanced', '高级选项')) + '</legend>' +
            '<div class="gm-field"><label for="' + esc(prefix) + 'Options">' + esc(optionsLabel) + '</label>' +
                '<textarea id="' + esc(prefix) + 'Options" class="gm-textarea" data-field="options" spellcheck="false" placeholder="' +
                    esc(t('gm_settings_options_placeholder', '{ "shader": "crt-easymode.glslp" }')) + '">' +
                    esc(Object.keys(ownOptions).length ? JSON.stringify(ownOptions, null, 2) : '') +
                '</textarea>' +
                '<div class="gm-hint">' + esc(optionsHint) + '</div>' +
                '<details class="gm-scope-effective-details">' +
                    '<summary>' + esc(t('gm_scope_options_effective', '合并后的生效选项预览')) +
                        ' <span class="gm-scope-source-tag">' + esc(sourceLabel(sources.options)) + '</span></summary>' +
                    '<pre class="gm-scope-effective-options">' +
                        esc(Object.keys(mergedPreview).length ? JSON.stringify(mergedPreview, null, 2) : '{}') +
                    '</pre>' +
                '</details>' +
            '</div></fieldset>';

        // ---- 操作按钮 ----
        html += '<div class="gm-detail-actions">' +
            '<button type="button" class="gm-btn" data-action="core-import-open">' + esc(t('gm_settings_core_import', '导入核心（Core）')) + '</button>' +
            '<button type="button" class="gm-btn" data-action="bios-import-open">' + esc(t('gm_settings_bios_import', '导入 BIOS 文件')) + '</button>' +
            '<button type="button" class="gm-btn gm-btn-danger" data-action="reset-scope-settings">' + esc(t('gm_reset', '重置为默认')) + '</button>' +
            '<button type="button" class="gm-btn gm-btn-primary" data-action="save-scope-settings">' + esc(t('gm_save', '保存设置')) + '</button>' +
            '</div>';
        html += '</div>';
        return html;
    }

    function biosEntryRow(e, systemKey) {
        var req = BIOS_REQ[e.requirement] || BIOS_REQ.unspecified;
        var ver = BIOS_VERIF[e.verification] || { cls: 'muted', key: 'gm_bios_verif_unchecked', fb: '未校验' };
        var missing = e.satisfied === false || !e.installed;
        var status = '<span class="gm-badge gm-badge-' + ver.cls + '">' + esc(t(ver.key, ver.fb)) + '</span>';
        if (e.coreOnly) {
            status += ' <span class="gm-import-meta">(' + esc(e.coreOnly) + ')</span>';
        }
        var fileCell = '<div class="gm-bios-file-name">' + esc(e.file || '') + '</div>' +
            (e.desc ? '<div class="gm-bios-file-desc">' + esc(e.desc) + '</div>' : '') +
            (e.md5 ? '<div class="gm-bios-file-md5">MD5: ' + esc(e.md5) + '</div>' : '');
        var btn = '<button type="button" class="gm-btn gm-btn-sm" data-action="assign-open" data-system-key="' +
            esc(systemKey || '') + '" data-file="' + esc(e.file || '') + '">' +
            esc(t('gm_settings_bios_assign', '指定导入')) + '</button>';
        return '<tr' + (missing ? ' class="gm-bios-row-missing"' : '') + '>' +
            '<td>' + fileCell + '</td>' +
            '<td><span class="gm-badge gm-badge-' + req.cls + '">' + esc(t(req.key, req.fb)) + '</span></td>' +
            '<td>' + status + '</td>' +
            '<td class="gm-bios-actions">' + btn + '</td>' +
            '</tr>';
    }

    // ==================== 平台设置 / 游戏设置弹窗与统一刷新 ====================

    /** 打开平台设置弹窗（列表中的平台直接复用 state.platforms 里的 scope item；否则发请求拉取） */
    function openPlatformSettings(platformId) {
        state.pendingBiosSelect = null;
        state.pendingBiosProfile = null;
        var pid = toId(platformId);
        if (pid == null) return;
        var p = findPlatform(pid);
        var usable = !!(p && p.supported !== false);
        state.scopeModal = { scope: 'platform', id: pid, item: usable ? p : null, loading: !usable, error: null };
        renderScopeModal();
        openModal('gmScopeModal');
        if (!usable) reloadScopeModalItem();
    }

    /** 打开游戏设置弹窗（总是发请求拉取带三级解析结果的 game scope item） */
    function openGameSettings(gameId) {
        state.pendingBiosSelect = null;
        state.pendingBiosProfile = null;
        var gid = toId(gameId);
        if (gid == null) return;
        state.scopeModal = { scope: 'game', id: gid, item: null, loading: true, error: null };
        renderScopeModal();
        openModal('gmScopeModal');
        reloadScopeModalItem();
    }

    /** 重新拉取当前弹窗对应的平台 / 游戏设置并重绘弹窗 */
    function reloadScopeModalItem() {
        var modal = state.scopeModal;
        if (!modal) return;
        var token = modal;
        var req;
        if (modal.scope === 'platform') {
            req = fetchJson(API + '/settings/platforms/' + encodeURIComponent(toId(modal.id))).then(function (data) {
                var plat = data.platform || data;
                if (plat && plat.platformId != null) {
                    replacePlatform(plat);
                    token.item = plat;
                    renderSidebar();
                    renderPlatformsView();
                }
            });
        } else {
            req = fetchJson(API + '/settings/games/' + encodeURIComponent(toId(modal.id))).then(function (data) {
                var game = data.game || data;
                if (game && game.gameId != null) {
                    token.item = game;
                    if (state.games.overrideIds) {
                        if (game.hasOverrides) state.games.overrideIds[toId(modal.id)] = true;
                        else delete state.games.overrideIds[toId(modal.id)];
                    }
                }
            });
        }
        req.then(function () {
            token.loading = false;
        }).catch(function (e) {
            token.loading = false;
            if (!token.item) token.error = (e && e.message) || String(e);
        }).then(function () {
            if (state.scopeModal === token) renderScopeModal();
        });
    }

    function renderScopeModal() {
        var modal = state.scopeModal;
        if (!modal) return;
        var titleEl = byId('gmScopeModalTitle');
        var body = byId('gmScopeModalBody');
        if (!body) return;
        var scope = modal.scope;
        var prefix = scopePrefix(scope);
        var item = modal.item;
        var title = scope === 'platform' ? t('gm_platform_settings', '平台设置') : t('gm_game_settings', '游戏设置');
        if (titleEl) {
            var namePart = '';
            if (item) namePart = scope === 'platform' ? (item.platformName || '') : (item.gameName || '');
            else if (scope === 'platform') {
                var p0 = findPlatform(modal.id);
                if (p0) namePart = p0.platformName || '';
            }
            titleEl.textContent = namePart ? title + ' · ' + namePart : title;
        }
        if (!item) {
            if (modal.loading) {
                body.innerHTML = '<div class="gm-empty"><div class="gm-loading-spinner"></div><div class="gm-empty-text">' +
                    esc(t('loading', '加载中...')) + '</div></div>';
            } else {
                body.innerHTML = '<div class="gm-empty"><div class="gm-empty-icon">⚠️</div><div class="gm-empty-text">' +
                    esc(fmt(t('gm_scope_load_failed', '加载设置失败：{0}'), [modal.error || t('gm_platforms_load_failed', '平台列表加载失败')])) +
                    '</div><button type="button" class="gm-btn" data-action="retry-scope-modal">' + esc(t('gm_retry', '重试')) + '</button></div>';
            }
            return;
        }
        if (item.supported === false) {
            body.innerHTML = '<div class="gm-warning-item danger">' +
                esc(t('gm_settings_unsupported', '该平台未绑定刮削系统，或对应机种暂未被 EmulatorJS 支持，无法配置网页运行设置。')) + '</div>';
            return;
        }
        var html = '';
        if (scope === 'game' && item.hasOverrides) {
            html += '<div class="gm-hint gm-scope-overridden-note">' + esc(t('gm_scope_game_overridden', '该游戏存在独立设置')) + '</div>';
        }
        html += scopeFormHtml(item, scope, prefix);
        var schemaGroups = (item.settings && Array.isArray(item.settings.biosGroups) && item.settings.biosGroups.length) ? item.settings.biosGroups : null;
        var st = item.biosStatus || {};
        var entries = (st && Array.isArray(st.entries)) ? st.entries : [];
        if (item.hasBiosTable && !schemaGroups && entries.length) {
            html += renderBiosDetailHtml(item, entries, item.systemKey || '');
        }
        body.innerHTML = html;
    }

    /** 系统/平台/游戏设置变更后的视图刷新：同步侧边栏、平台页、弹窗或设置页与游戏库 */
    function refreshScopeAfterChange(scope) {
        renderSidebar();
        renderPlatformsView();
        if (state.scopeModal) {
            if (scope === 'system') reloadScopeModalItem();
            else renderScopeModal();
            if (state.view === 'games') ensureGamesForCurrent();
            return;
        }
        if (state.view === 'settings') renderSettingsView();
        else if (state.view === 'games') ensureGamesForCurrent();
    }

    /** 资产（BIOS / 核心）上传或导入后的统一刷新：平台列表、系统列表与当前弹窗引用 */
    async function syncAfterAssetsChange() {
        await refreshPlatforms();
        reconcileSelection();
        if (state.systemsLoaded) await refreshSystems(true);
        if (state.scopeModal) {
            var modal = state.scopeModal;
            if (modal.scope === 'platform') {
                modal.item = findPlatform(modal.id) || modal.item;
            } else if (modal.scope === 'game' && modal.item) {
                try {
                    var data = await fetchJson(API + '/settings/games/' + encodeURIComponent(toId(modal.id)));
                    if (data.game) modal.item = data.game;
                    if (state.games.overrideIds && modal.item) {
                        if (modal.item.hasOverrides) state.games.overrideIds[toId(modal.id)] = true;
                        else delete state.games.overrideIds[toId(modal.id)];
                    }
                } catch (e) { /* 保留旧对象 */ }
            }
        }
        refreshViewsAfterChange();
    }

    // ==================== BIOS 导入 / 指定导入 ====================

    function openImportModal() {
        var input = byId('gmBiosImportInput');
        var result = byId('gmBiosImportResult');
        if (input) input.value = '';
        if (result) {
            result.style.display = 'none';
            result.innerHTML = '';
        }
        openModal('gmBiosImportModal');
    }

    function importReportHtml(report, summaryKey, summaryFallback) {
        var r = report || {};
        var summary = fmt(
            t(summaryKey || 'gm_settings_bios_import_done',
                summaryFallback || '导入完成：扫描 {0}，识别 {1}，新写入 {2}，覆盖 {3}，未识别 {4}'),
            [intVal(r.scannedFiles), intVal(r.recognizedFiles), intVal(r.writtenFiles), intVal(r.replacedFiles), intVal(r.unrecognizedCount)]
        );
        var html = '<div class="gm-import-summary' + (r.success === false ? ' error' : '') + '">' + esc(summary) + '</div>';
        var items = Array.isArray(r.items) ? r.items : [];
        items.forEach(function (it) {
            if (!it) return;
            var targets = Array.isArray(it.canonicalFiles) ? it.canonicalFiles : [];
            var arrow = targets.length ? ' → ' + targets.join(', ') : '';
            var method = it.matchMethod ? ' [' + it.matchMethod + ']' : '';
            html += '<div class="gm-import-line">✓ ' + esc((it.source || '') + arrow + method) + '</div>';
        });
        var unrecognized = Array.isArray(r.unrecognized) ? r.unrecognized : [];
        unrecognized.forEach(function (u) {
            html += '<div class="gm-import-line warn">✗ ' + esc((u && u.source) || '') + '</div>';
        });
        var errors = Array.isArray(r.errors) ? r.errors : [];
        errors.forEach(function (er) {
            html += '<div class="gm-import-line warn">! ' + esc(((er && er.source) || '') + ': ' + ((er && er.message) || '')) + '</div>';
        });
        return html;
    }

    async function submitBiosImport() {
        var input = byId('gmBiosImportInput');
        var result = byId('gmBiosImportResult');
        var btn = byId('gmBiosImportSubmit');
        if (!input || !input.files || !input.files.length) {
            showToast(t('gm_settings_bios_import_pick_first', '请先选择要导入的 BIOS 文件、ZIP 或文件夹'), 'warning');
            return;
        }
        var fd = new FormData();
        Array.prototype.slice.call(input.files).forEach(function (f) {
            fd.append('files', f);
        });
        if (btn) {
            btn.disabled = true;
            btn.textContent = t('gm_settings_bios_importing', '正在导入...');
        }
        try {
            var report = await fetchJson(API + '/bios/upload', { method: 'POST', body: fd });
            if (result) {
                result.style.display = '';
                result.innerHTML = importReportHtml(report);
            }
            input.value = '';
            state.globalBios = null;
            await syncAfterAssetsChange();
            showToast(t('gm_settings_bios_import_done_short', 'BIOS 导入完成'), report && report.success === false ? 'warning' : 'success');
        } catch (e) {
            if (result) {
                result.style.display = '';
                result.innerHTML = '<div class="gm-import-summary error">' +
                    esc(fmt(t('gm_settings_bios_import_failed', '导入失败：{0}'), [e.message || ''])) + '</div>';
            }
            showToast(fmt(t('gm_settings_bios_import_failed', '导入失败：{0}'), [e.message || '']), 'error');
        } finally {
            if (btn) {
                btn.disabled = false;
                btn.textContent = t('gm_settings_bios_import_btn', '开始导入');
            }
        }
    }

    // ==================== 核心（Core）导入 ====================

    function openCoreImportModal() {
        var input = byId('gmCoreImportInput');
        var result = byId('gmCoreImportResult');
        if (input) input.value = '';
        if (result) {
            result.style.display = 'none';
            result.innerHTML = '';
        }
        openModal('gmCoreImportModal');
    }

    async function submitCoreImport() {
        var input = byId('gmCoreImportInput');
        var result = byId('gmCoreImportResult');
        var btn = byId('gmCoreImportSubmit');
        if (!input || !input.files || !input.files.length) {
            showToast(t('gm_settings_core_import_pick_first', '请先选择要导入的核心文件或 ZIP 压缩包'), 'warning');
            return;
        }
        var fd = new FormData();
        Array.prototype.slice.call(input.files).forEach(function (f) {
            fd.append('files', f);
        });
        if (btn) {
            btn.disabled = true;
            btn.textContent = t('gm_settings_core_importing', '正在导入...');
        }
        try {
            var report = await fetchJson(API + '/cores/upload', { method: 'POST', body: fd });
            if (result) {
                result.style.display = '';
                result.innerHTML = importReportHtml(report,
                    'gm_settings_core_import_done',
                    '核心导入完成：扫描 {0}，识别 {1}，新写入 {2}，覆盖 {3}，未识别 {4}');
            }
            input.value = '';
            await syncAfterAssetsChange();
            showToast(t('gm_settings_core_import_done_short', '核心导入完成'),
                report && report.success === false ? 'warning' : 'success');
        } catch (e) {
            if (result) {
                result.style.display = '';
                result.innerHTML = '<div class="gm-import-summary error">' +
                    esc(fmt(t('gm_settings_core_import_failed', '核心导入失败：{0}'), [e.message || ''])) + '</div>';
            }
            showToast(fmt(t('gm_settings_core_import_failed', '核心导入失败：{0}'), [e.message || '']), 'error');
        } finally {
            if (btn) {
                btn.disabled = false;
                btn.textContent = t('gm_settings_core_import_btn', '开始导入');
            }
        }
    }

    function openAssignModal(systemKey, file, pendingSelect) {
        state.assign = { systemKey: systemKey || '', file: file || '', pendingSelect: !!pendingSelect };
        var desc = byId('gmBiosAssignDesc');
        if (desc) {
            desc.textContent = fmt(
                t('gm_settings_bios_assign_msg', '将把所选文件按条目「{0}」写入 data/bios/{1}/。仅检查扩展名，不验证 MD5。'),
                [file || '', systemKey || '']
            );
        }
        var input = byId('gmBiosAssignInput');
        if (input) input.value = '';
        openModal('gmBiosAssignModal');
    }

    async function submitAssign() {
        if (!state.assign || !state.assign.systemKey || !state.assign.file) {
            closeModal('gmBiosAssignModal');
            return;
        }
        var input = byId('gmBiosAssignInput');
        if (!input || !input.files || !input.files.length) {
            showToast(t('gm_settings_bios_assign_pick', '请选择要指定的 BIOS 文件'), 'warning');
            return;
        }
        var btn = byId('gmBiosAssignSubmit');
        var fd = new FormData();
        fd.append('systemKey', state.assign.systemKey);
        fd.append('targetFile', state.assign.file);
        fd.append('file', input.files[0]);
        if (btn) btn.disabled = true;
        try {
            var data = await fetchJson(API + '/bios/assign', { method: 'POST', body: fd });
            closeModal('gmBiosAssignModal');
            if (state.assign && state.assign.pendingSelect) {
                state.pendingBiosSelect = { systemKey: state.assign.systemKey, file: state.assign.file };
            }
            state.assign = null;
            showToast(data.message || t('gm_settings_bios_assign_ok', '已按指定条目导入 BIOS'), 'success');
            await syncAfterAssetsChange();
        } catch (e) {
            showToast(fmt(t('gm_settings_bios_assign_failed', '指定导入失败：{0}'), [e.message || '']), 'error');
        } finally {
            if (btn) btn.disabled = false;
        }
    }

    /** 切换本表单 BIOS 选择方式时的启用/禁用联动（__inherit__ 显示锁定提示；仅 manual 可编辑文件/上传） */
    function toggleScopeBiosMode(form, mode) {
        if (!form) return;
        var prefix = form.getAttribute('data-prefix') || 'gmSysSet';
        var isManual = mode === 'manual';
        form.querySelectorAll('input[type="checkbox"][name^="' + prefix + 'SchemaBios_"]').forEach(function (cb) {
            var installed = cb.getAttribute('data-installed') !== '0';
            var dis = !isManual || !installed;
            cb.disabled = dis;
            var label = cb.closest('label');
            if (label) label.classList.toggle('disabled', dis);
        });
        form.querySelectorAll('select[name^="' + prefix + 'SchemaBios_"]').forEach(function (s) { s.disabled = !isManual; });
        form.querySelectorAll('select.gm-schema-profile-select').forEach(function (s) { s.disabled = !isManual; });
        form.querySelectorAll('.gm-schema-upload-btn').forEach(function (b) { b.disabled = !isManual; });
        form.querySelectorAll('input[name="' + prefix + 'BiosFile"]').forEach(function (cb) {
            cb.disabled = !isManual;
            var label = cb.closest('label');
            if (label) label.classList.toggle('disabled', !isManual);
        });
        form.querySelectorAll('.gm-scope-bios-locked-hint').forEach(function (el) {
            el.style.display = (mode === '__inherit__') ? '' : 'none';
        });
    }

    /** 保存系统 / 平台 / 游戏设置（只提交本层 own 值；null / 空数组表示清除继承） */
    async function saveScopeSettings(form) {
        if (!form) return;
        var scope = form.getAttribute('data-scope-form') || 'system';
        var prefix = form.getAttribute('data-prefix') || scopePrefix(scope);
        var id = form.getAttribute('data-scope-id') || '';
        var systemKey = form.getAttribute('data-system-key') || '';
        var item = resolveScopeItem(form);
        if (!item) return;
        var body = {};
        if (scope === 'platform') {
            var enabledEl = form.querySelector('input[data-field="enabled"]');
            body.enabled = !!(enabledEl && enabledEl.checked);
        }
        var coreEl = form.querySelector('select[data-field="core"]');
        var coreVal = coreEl ? coreEl.value : '';
        body.core = (coreVal && coreVal !== '__inherit__') ? coreVal : null;
        var displayEl = form.querySelector('input[name="' + prefix + 'DisplayMode"]:checked');
        var displayVal = displayEl ? displayEl.value : '__inherit__';
        body.displayMode = (displayVal && displayVal !== '__inherit__') ? displayVal : null;
        var schemaGroups = (item.settings && Array.isArray(item.settings.biosGroups) && item.settings.biosGroups.length) ? item.settings.biosGroups : null;
        if (!item.hasBiosTable) {
            body.biosMode = null;
            body.biosFiles = [];
        } else {
            var modeEl = form.querySelector('input[name="' + prefix + 'BiosMode"]:checked');
            var modeVal = modeEl ? modeEl.value : (scope === 'system' ? 'auto' : '__inherit__');
            if (schemaGroups) {
                if (modeVal === 'manual') {
                    var picked = collectSchemaBiosSelection(form, prefix, schemaGroups);
                    if (picked.needProfileTitle) {
                        showToast(fmt(t('gm_settings_schema_need_profile_bios',
                            '请先在「{0}」中安装并勾选所选机型所需的全部 BIOS 文件'), [picked.needProfileTitle]), 'warning');
                        return;
                    }
                    if (picked.needTitle) {
                        showToast(fmt(t('gm_settings_schema_need_bios', '请先在「{0}」中选择一个已安装的 BIOS 文件'), [picked.needTitle]), 'warning');
                        return;
                    }
                    body.biosMode = 'manual';
                    body.biosFiles = picked.files;
                } else if (modeVal === 'auto') {
                    body.biosMode = 'auto';
                    body.biosFiles = [];
                } else {
                    body.biosMode = null;
                    body.biosFiles = [];
                }
            } else {
                if (modeVal === 'manual') {
                    var legacyFiles = collectLegacySelection(form, prefix);
                    if (!legacyFiles.length) {
                        showToast(t('gm_settings_manual_need_bios', '手动模式至少需要勾选一个已安装的 BIOS 文件'), 'warning');
                        return;
                    }
                    body.biosMode = 'manual';
                    body.biosFiles = legacyFiles;
                } else if (modeVal === 'auto') {
                    body.biosMode = 'auto';
                    body.biosFiles = [];
                } else {
                    body.biosMode = null;
                    body.biosFiles = [];
                }
            }
        }
        var parsedOpt = parseOptionsTextarea(form.querySelector('textarea[data-field="options"]'));
        if (!parsedOpt.ok) {
            showToast(t('gm_settings_options_invalid', '附加选项必须是一个合法的 JSON 对象，请检查格式'), 'error');
            return;
        }
        body.options = (parsedOpt.value && Object.keys(parsedOpt.value).length) ? parsedOpt.value : null;
        var url, payloadKey;
        if (scope === 'system') { url = API + '/settings/systems/' + encodeURIComponent(systemKey); payloadKey = 'system'; }
        else if (scope === 'platform') { url = API + '/settings/platforms/' + encodeURIComponent(id); payloadKey = 'platform'; }
        else { url = API + '/settings/games/' + encodeURIComponent(id); payloadKey = 'game'; }
        try {
            var data = await fetchJson(url, {
                method: 'PUT',
                headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
                body: JSON.stringify(body)
            });
            var updated = data[payloadKey] || data;
            if (scope === 'system') {
                replaceSystem(updated);
                await refreshPlatforms();
                reconcileSelection();
            } else if (scope === 'platform') {
                replacePlatform(updated);
                reconcileSelection();
                if (state.scopeModal && state.scopeModal.scope === 'platform' && toId(state.scopeModal.id) === toId(updated.platformId)) {
                    state.scopeModal.item = updated;
                }
            } else {
                if (state.games.overrideIds) {
                    if (updated && updated.hasOverrides) state.games.overrideIds[toId(id)] = true;
                    else delete state.games.overrideIds[toId(id)];
                }
                if (state.scopeModal && state.scopeModal.scope === 'game' && toId(state.scopeModal.id) === toId(id)) {
                    state.scopeModal.item = updated;
                }
            }
            refreshScopeAfterChange(scope);
            showToast(t('gm_settings_saved', '设置已保存'), 'success');
        } catch (e) {
            showToast(t('gm_settings_save_failed', '保存失败：') + (e.message || ''), 'error');
        }
    }

    /** 重置系统 / 平台 / 游戏设置（DELETE 清除本层覆盖；平台重置保留 enabled 与 folderId） */
    async function resetScopeSettings(form) {
        if (!form) return;
        var scope = form.getAttribute('data-scope-form') || 'system';
        var id = form.getAttribute('data-scope-id') || '';
        var systemKey = form.getAttribute('data-system-key') || '';
        var confirmKey = scope === 'system' ? 'gm_scope_reset_system_confirm'
            : (scope === 'platform' ? 'gm_scope_reset_platform_confirm' : 'gm_scope_reset_game_confirm');
        var confirmFb = scope === 'system' ? '确定要将该系统设置重置为内置默认吗？'
            : (scope === 'platform'
                ? '确定要重置该平台的设置吗？将恢复为继承系统设置（保留启用状态与所属目录）。'
                : '确定要重置该游戏的设置吗？将恢复为继承平台设置。');
        if (!window.confirm(t(confirmKey, confirmFb))) return;
        var url, payloadKey;
        if (scope === 'system') { url = API + '/settings/systems/' + encodeURIComponent(systemKey); payloadKey = 'system'; }
        else if (scope === 'platform') { url = API + '/settings/platforms/' + encodeURIComponent(id); payloadKey = 'platform'; }
        else { url = API + '/settings/games/' + encodeURIComponent(id); payloadKey = 'game'; }
        try {
            var data = await fetchJson(url, { method: 'DELETE' });
            var updated = data[payloadKey] || data;
            if (scope === 'system') {
                replaceSystem(updated);
                await refreshPlatforms();
                reconcileSelection();
            } else if (scope === 'platform') {
                replacePlatform(updated);
                reconcileSelection();
                if (state.scopeModal && state.scopeModal.scope === 'platform' && toId(state.scopeModal.id) === toId(updated.platformId)) {
                    state.scopeModal.item = updated;
                }
            } else {
                if (state.games.overrideIds) delete state.games.overrideIds[toId(id)];
                if (state.scopeModal && state.scopeModal.scope === 'game' && toId(state.scopeModal.id) === toId(id)) {
                    state.scopeModal.item = updated;
                }
            }
            refreshScopeAfterChange(scope);
            showToast(t('gm_settings_reset_done', '已重置为默认值'), 'success');
        } catch (e) {
            showToast(t('gm_settings_save_failed', '保存失败：') + (e.message || ''), 'error');
        }
    }

    function selectSettingsSystem(key) {
        if (!key) return;
        state.pendingBiosSelect = null;
        state.pendingBiosProfile = null;
        state.settingsGlobal = false;
        state.settingsSystemKey = key;
        try { localStorage.setItem(LS_SYSTEM, key); } catch (e) { /* ignore */ }
        renderSettingsView();
    }

    // ==================== 在设备上运行（Agent 控制指令） ====================

    var DEVICE_TERMINAL = { COMPLETED: true, FAILED: true, REJECTED: true, EXPIRED: true };
    var DEVICE_POLL_INTERVAL = 1500;
    var DEVICE_POLL_MAX_MS = 90000;

    function deviceStatusLabel(status) {
        var fb = {
            PENDING: '排队中',
            SENT: '已发送',
            ACCEPTED: '已接受',
            RUNNING: '运行中',
            COMPLETED: '已完成',
            FAILED: '失败',
            REJECTED: '已拒绝',
            EXPIRED: '已过期'
        };
        return t('gm_device_status_' + status, fb[status] || status || '-');
    }

    function formatDeviceClock(ms) {
        var d = new Date(Number(ms));
        if (isNaN(d.getTime())) return '-';
        var pad = function (n) { return n < 10 ? '0' + n : String(n); };
        return pad(d.getHours()) + ':' + pad(d.getMinutes()) + ':' + pad(d.getSeconds());
    }

    function stopDevicePoll(dp) {
        if (dp && dp.pollTimer) {
            clearTimeout(dp.pollTimer);
            dp.pollTimer = null;
        }
    }

    function stopDevicePlay() {
        if (state.devicePlay) {
            state.devicePlay.pollToken = (state.devicePlay.pollToken || 0) + 1;
            stopDevicePoll(state.devicePlay);
        }
        state.devicePlay = null;
    }

    function openDevicePlay(gameId) {
        var gid = toId(gameId);
        if (!gid) return;
        var game = findGameItem(gid);
        var p = currentPlatform();
        var gameName = game ? (game.translatedName || game.name || '') : '';
        state.devicePlay = {
            gameId: gid,
            gameName: gameName,
            systemKey: p && p.systemKey ? String(p.systemKey) : '',
            devices: null,
            loading: true,
            error: '',
            submitting: false,
            selectedDeviceId: null,
            commandId: null,
            command: null,
            commandError: '',
            pollTimer: null,
            pollStartedAt: 0,
            loadSeq: 0,
            pollToken: 0
        };
        openModal('gmDeviceModal');
        renderDeviceModal();
        loadDevicePlayDevices();
    }

    async function loadDevicePlayDevices() {
        var dp = state.devicePlay;
        if (!dp) return;
        var seq = ++dp.loadSeq;
        dp.loading = true;
        dp.error = '';
        renderDeviceModal();
        try {
            var data = await fetchJson('/api/agent-admin/overview');
            if (state.devicePlay !== dp || seq !== dp.loadSeq) return;
            var all = Array.isArray(data.devices) ? data.devices : [];
            dp.devices = all.filter(function (d) { return d && d.status === 'ACTIVE'; });
        } catch (e) {
            if (state.devicePlay !== dp || seq !== dp.loadSeq) return;
            dp.devices = [];
            dp.error = e && e.message ? e.message : String(e);
        } finally {
            if (state.devicePlay === dp && seq === dp.loadSeq) {
                dp.loading = false;
                renderDeviceModal();
            }
        }
    }

    function deviceSupportState(d, systemKey) {
        var sys = systemKey ? String(systemKey).trim().toLowerCase() : '';
        if (!sys || !d || !Array.isArray(d.playableSystems)) return 'unknown';
        for (var i = 0; i < d.playableSystems.length; i++) {
            if (String(d.playableSystems[i] || '').trim().toLowerCase() === sys) return 'yes';
        }
        return 'no';
    }

    function devicePlayItemHtml(d, dp) {
        var name = d.name || ('#' + d.id);
        var controlOnline = !!d.controlOnline;
        var running = d.runningGameId != null;
        var support = deviceSupportState(d, dp.systemKey);
        var commandBusy = !!(dp.command && !DEVICE_TERMINAL[dp.command.status]);
        var submittingThis = dp.submitting && toId(dp.selectedDeviceId) === toId(d.id);
        var disabled = dp.submitting || commandBusy || !controlOnline || running || support === 'no';
        var stateChip = running
            ? '<span class="gm-device-tag gm-device-tag-running">' + esc(fmt(t('gm_device_running', '正在运行 #{0}'), [d.runningGameId])) + '</span>'
            : '<span class="gm-device-tag">' + esc(t('gm_device_idle', '空闲')) + '</span>';
        var meta = [d.hostname, [d.os, d.arch].filter(function (v) { return !!v; }).join('/'), d.agentVersion, '#' + d.id]
            .filter(function (v) { return !!v; }).join(' · ');
        var systems;
        if (!Array.isArray(d.playableSystems)) {
            systems = '<span class="gm-device-none">' + esc(t('gm_device_systems_unknown', '尚未上报可运行系统')) + '</span>';
        } else if (!d.playableSystems.length) {
            systems = '<span class="gm-device-none">' + esc(t('gm_device_systems_none', '无')) + '</span>';
        } else {
            systems = d.playableSystems.map(function (s) {
                return '<span class="gm-device-sys">' + esc(s) + '</span>';
            }).join('');
        }
        var note = '';
        if (!controlOnline) {
            note = '<div class="gm-device-note">' + esc(t('gm_device_note_control_offline', '该设备当前未连接控制通道，无法接收指令。')) + '</div>';
        } else if (running) {
            note = '<div class="gm-device-note">' + esc(t('gm_device_note_running', '该设备正在运行其他游戏，退出后才能接受新的启动指令。')) + '</div>';
        } else if (support === 'no') {
            note = '<div class="gm-device-note">' + esc(fmt(t('gm_device_note_unsupported', '该设备未安装支持 {0} 的 RetroArch 核心。'), [dp.systemKey])) + '</div>';
        }
        var btnLabel = submittingThis
            ? t('gm_device_sending', '正在发送…')
            : t('gm_device_run_btn', '在此设备运行');
        return '<div class="gm-device-item" data-device-id="' + esc(d.id) + '">' +
            '<div class="gm-device-item-main">' +
                '<div class="gm-device-item-head">' +
                    '<span class="gm-device-item-name">' + esc(name) + '</span>' +
                    '<span class="gm-device-item-state">' + stateChip + '</span>' +
                '</div>' +
                (meta ? '<div class="gm-device-item-meta">' + esc(meta) + '</div>' : '') +
                '<div class="gm-device-item-systems">' +
                    '<span class="gm-device-k">' + esc(t('gm_device_systems_label', '可运行系统')) + '</span>' +
                    systems +
                '</div>' +
                note +
            '</div>' +
            '<div class="gm-device-item-actions">' +
                '<button type="button" class="gm-btn gm-btn-primary gm-btn-sm" data-action="device-run" data-device-id="' + esc(d.id) + '"' +
                    (disabled ? ' disabled' : '') + '>' + esc(btnLabel) + '</button>' +
            '</div>' +
        '</div>';
    }

    function deviceCommandHtml(cmd) {
        if (!cmd) return '';
        var status = cmd.status || '';
        var metaParts = [];
        if (cmd.issuedAt) metaParts.push(fmt(t('gm_device_command_issued', '下发于 {0}'), [formatDeviceClock(cmd.issuedAt)]));
        if (cmd.deviceName) metaParts.push(fmt(t('gm_device_command_device', '设备：{0}'), [cmd.deviceName]));
        return '<div class="gm-device-command">' +
            '<div class="gm-device-command-head">' +
                '<span class="gm-device-command-title">' + esc(t('gm_device_command_title', '控制指令')) + '</span>' +
                '<span class="gm-device-status gm-device-status-' + esc(status) + '">' + esc(deviceStatusLabel(status)) + '</span>' +
            '</div>' +
            (metaParts.length ? '<div class="gm-device-command-meta">' + esc(metaParts.join(' · ')) + '</div>' : '') +
            (cmd.message ? '<div class="gm-device-command-msg">' + esc(cmd.message) + '</div>' : '') +
            (cmd.id ? '<div class="gm-device-command-id">' + esc(cmd.id) + '</div>' : '') +
        '</div>';
    }

    function renderDeviceModal() {
        var dp = state.devicePlay;
        var titleEl = byId('gmDeviceModalTitle');
        var body = byId('gmDeviceBody');
        if (!titleEl || !body || !dp) return;
        titleEl.textContent = dp.gameName
            ? fmt(t('gm_device_modal_title_named', '在设备上运行：{0}'), [dp.gameName])
            : t('gm_device_modal_title', '在设备上运行');
        var html = '<p class="gm-modal-desc">' + esc(dp.systemKey
            ? fmt(t('gm_device_modal_desc', '选择一个在线的 fkl-hub 设备，让它在本地用 RetroArch 运行该游戏（系统：{0}）。'), [dp.systemKey])
            : t('gm_device_modal_desc_generic', '选择一个在线的 fkl-hub 设备，让它在本地用 RetroArch 运行该游戏。')) + '</p>';
        if (dp.command) {
            html += deviceCommandHtml(dp.command);
        }
        if (dp.commandError) {
            html += '<div class="gm-device-error">' + esc(dp.commandError) + '</div>';
        }
        if (dp.loading && !dp.devices) {
            html += '<div class="gm-empty"><div class="gm-loading-spinner"></div><div class="gm-empty-text">' +
                esc(t('loading', '加载中...')) + '</div></div>';
        } else if (dp.error) {
            html += '<div class="gm-empty"><div class="gm-empty-icon">⚠️</div><div class="gm-empty-text">' +
                esc(fmt(t('gm_device_load_failed', '读取设备列表失败：{0}'), [dp.error])) + '</div></div>';
        } else if (!dp.devices || !dp.devices.length) {
            html += '<div class="gm-empty"><div class="gm-empty-icon">📺</div><div class="gm-empty-text">' +
                esc(t('gm_device_none_registered', '还没有登记任何 Agent 设备。请在「系统设置 › 游戏服务」中开启服务并完成设备配对。')) + '</div></div>';
        } else {
            var online = dp.devices.filter(function (d) { return !!d.controlOnline; });
            if (!online.length) {
                html += '<div class="gm-device-notice">' + esc(t('gm_device_none_online', '当前没有连接控制通道的在线设备。请确认设备端 fkl-hub 已启动并完成配对，且 FK 游戏服务已开启。')) + '</div>';
            }
            html += '<div class="gm-device-list">' +
                dp.devices.map(function (d) { return devicePlayItemHtml(d, dp); }).join('') + '</div>';
        }
        body.innerHTML = html;
    }

    function deviceCommandErrorText(e) {
        var code = e && e.data ? e.data.code : '';
        if (code === 'DEVICE_OFFLINE') return t('gm_device_err_offline', '设备未连接控制通道，请确认设备端 fkl-hub 正在运行并已连接到 FK。');
        if (code === 'GAME_NOT_FOUND') return t('gm_device_err_game_not_found', '游戏不存在或已被删除。');
        if (e && e.status === 401) return t('ags_err_unauthorized', '登录已失效，请刷新页面重新登录');
        return (e && e.message) ? e.message : t('gm_device_err_send', '发送指令失败');
    }

    async function submitDeviceCommand(deviceId) {
        var dp = state.devicePlay;
        if (!dp || dp.submitting) return;
        if (dp.command && !DEVICE_TERMINAL[dp.command.status]) return;
        var did = toId(deviceId);
        if (!did) return;
        dp.submitting = true;
        dp.selectedDeviceId = did;
        dp.commandError = '';
        renderDeviceModal();
        try {
            var data = await fetchJson('/api/agent-admin/devices/' + encodeURIComponent(did) + '/commands', {
                method: 'POST',
                headers: { 'Accept': 'application/json', 'Content-Type': 'application/json' },
                body: JSON.stringify({ type: 'launch', gameId: Number(dp.gameId), version: '' })
            });
            if (state.devicePlay !== dp) return;
            var cmd = data && data.command ? data.command : null;
            dp.submitting = false;
            if (cmd) {
                dp.commandId = cmd.id;
                dp.command = cmd;
                renderDeviceModal();
                startDevicePoll(dp, did);
            } else {
                dp.commandError = t('gm_device_err_send', '发送指令失败');
                renderDeviceModal();
            }
        } catch (e) {
            if (state.devicePlay !== dp) return;
            dp.submitting = false;
            dp.commandError = deviceCommandErrorText(e);
            renderDeviceModal();
        }
    }

    function startDevicePoll(dp, deviceId) {
        stopDevicePoll(dp);
        var token = ++dp.pollToken;
        dp.pollStartedAt = Date.now();
        function schedule() {
            if (state.devicePlay !== dp || dp.pollToken !== token) return;
            dp.pollTimer = setTimeout(poll, DEVICE_POLL_INTERVAL);
        }
        async function poll() {
            dp.pollTimer = null;
            if (state.devicePlay !== dp || dp.pollToken !== token) return;
            if (dp.command && DEVICE_TERMINAL[dp.command.status]) return;
            if (Date.now() - dp.pollStartedAt > DEVICE_POLL_MAX_MS) return;
            try {
                var data = await fetchJson('/api/agent-admin/commands?deviceId=' + encodeURIComponent(deviceId) + '&limit=20');
                if (state.devicePlay !== dp || dp.pollToken !== token) return;
                var list = Array.isArray(data.commands) ? data.commands : [];
                for (var i = 0; i < list.length; i++) {
                    if (list[i] && list[i].id === dp.commandId) {
                        dp.command = list[i];
                        break;
                    }
                }
                renderDeviceModal();
                if (dp.command && DEVICE_TERMINAL[dp.command.status]) return;
            } catch (e) {
                /* 轮询失败不打断，下一轮继续 */
            }
            schedule();
        }
        schedule();
    }

    // ==================== 交互事件 ====================

    function selectSidePlatform(id) {
        var p = findPlatform(id);
        if (!p || !p.enabled) return;
        if (toId(state.currentPlatformId) !== toId(p.platformId)) {
            state.currentPlatformId = p.platformId;
            localStorage.setItem(LS_CURRENT, toId(p.platformId));
            state.games.search = '';
        }
        navigate('games');
    }

    function selectSettingsGlobal() {
        state.settingsGlobal = true;
        state.pendingBiosSelect = null;
        state.pendingBiosProfile = null;
        renderSettingsView();
        loadGlobalBiosStatus(true);
    }

    function bindEvents() {
        document.addEventListener('click', function (e) {
            hideGameHoverPreview();
            var closeBtn = e.target.closest('[data-gm-close]');
            if (closeBtn) {
                closeModal(closeBtn.getAttribute('data-gm-close'));
                return;
            }
            if (e.target.classList && e.target.classList.contains('gm-modal-overlay')) {
                closeModal(e.target.id);
                return;
            }
            var actionEl = e.target.closest('[data-action]');
            if (!actionEl) return;
            var action = actionEl.getAttribute('data-action');
            var platformId = actionEl.getAttribute('data-platform-id');
            switch (action) {
                case 'side-platform':
                    selectSidePlatform(platformId);
                    break;
                case 'enable':
                    handleEnableClick(platformId);
                    break;
                case 'disable':
                    savePlatformEnabled(platformId, false);
                    break;
                case 'configure':
                    openPlatformSettings(platformId);
                    break;
                case 'open-platform-settings': {
                    var pid = platformId;
                    if (pid == null) {
                        var cur = currentPlatform();
                        pid = cur ? cur.platformId : null;
                    }
                    if (pid != null) openPlatformSettings(pid);
                    break;
                }
                case 'open-game-settings':
                    openGameSettings(actionEl.getAttribute('data-game-id'));
                    break;
                case 'select-settings-system':
                    selectSettingsSystem(actionEl.getAttribute('data-system-key'));
                    break;
                case 'select-settings-global':
                    selectSettingsGlobal();
                    break;
                case 'retry-scope-modal':
                    reloadScopeModalItem();
                    break;
                case 'save-scope-settings':
                    saveScopeSettings(actionEl.closest('[data-scope-form]'));
                    break;
                case 'reset-scope-settings':
                    resetScopeSettings(actionEl.closest('[data-scope-form]'));
                    break;
                case 'global-bios-refresh':
                    loadGlobalBiosStatus(true);
                    break;
                case 'global-bios-import':
                    submitGlobalBiosImport();
                    break;
                case 'schema-upload-open': {
                    var panelEl = actionEl.closest('.gm-schema-profile-panel');
                    var groupEl = panelEl || actionEl.closest('.gm-schema-group');
                    var fileInput = groupEl ? groupEl.querySelector('.gm-schema-upload-input') : null;
                    if (fileInput) {
                        fileInput.value = '';
                        fileInput.click();
                    }
                    break;
                }
                case 'core-import-open':
                    openCoreImportModal();
                    break;
                case 'bios-import-open':
                    openImportModal();
                    break;
                case 'assign-open':
                    openAssignModal(actionEl.getAttribute('data-system-key'), actionEl.getAttribute('data-file'),
                        actionEl.getAttribute('data-pending-select') === '1');
                    break;
                case 'retry-games':
                    loadGames(state.games.page || 1);
                    break;
                case 'page-prev':
                    if (state.games.page > 1) loadGames(state.games.page - 1);
                    break;
                case 'page-next':
                    if (state.games.page < state.games.totalPages) loadGames(state.games.page + 1);
                    break;
                case 'play': {
                    var playGameId = actionEl.getAttribute('data-game-id');
                    if (playGameId) {
                        location.href = '/gamemode/play/' + encodeURIComponent(playGameId);
                    }
                    break;
                }
                case 'play-device':
                    openDevicePlay(actionEl.getAttribute('data-game-id'));
                    break;
                case 'device-run':
                    submitDeviceCommand(actionEl.getAttribute('data-device-id'));
                    break;
                case 'device-refresh':
                    loadDevicePlayDevices();
                    break;
                case 'folder-create':
                    openFolderModal('create', null, null);
                    break;
                case 'folder-create-child':
                    openFolderModal('create', null, actionEl.getAttribute('data-folder-id'));
                    break;
                case 'folder-edit':
                    openFolderModal('edit', actionEl.getAttribute('data-folder-id'), null);
                    break;
                case 'folder-delete':
                    deleteFolderAction(actionEl.getAttribute('data-folder-id'));
                    break;
                case 'folder-toggle':
                    toggleFolderAction(actionEl.getAttribute('data-folder-id'));
                    break;
            }
        });

        document.addEventListener('change', function (e) {
            var el = e.target;
            if (!el) return;
            if (el.id === 'gmGlobalBiosFiles' || el.id === 'gmGlobalBiosFolder') {
                updateGlobalPickedLabel();
                return;
            }
            if (el.classList && el.classList.contains('gm-schema-upload-input')) {
                submitSchemaUpload(el);
                return;
            }
            if (el.id === 'gmGameLimit') {
                var val = el.value;
                state.games.rows = val === 'all' ? 'all'
                    : (LIMIT_ROWS.indexOf(Number(val)) >= 0 ? Number(val) : DEFAULT_LIMIT_ROWS);
                try { localStorage.setItem(LS_GAME_ROWS, String(state.games.rows)); } catch (err) { /* ignore */ }
                if (state.view === 'games') loadGames(1);
                return;
            }
            var form = el.closest ? el.closest('[data-scope-form]') : null;
            if (!form) return;
            var prefix = form.getAttribute('data-prefix') || 'gmSysSet';
            var scope = form.getAttribute('data-scope-form') || 'system';
            if (el.type === 'radio' && el.name === prefix + 'BiosMode') {
                toggleScopeBiosMode(form, el.value);
                return;
            }
            if (el.tagName === 'SELECT' && el.name && el.name.indexOf(prefix + 'SchemaBios_') === 0) {
                updateSchemaSelectedHint(el);
                return;
            }
            if (el.classList && el.classList.contains('gm-schema-profile-select')) {
                onSchemaProfileChange(el);
                return;
            }
            if (el.getAttribute('data-field') === 'core') {
                rerenderCoreOptionsForCore(el);
                return;
            }
            if (el.classList && el.classList.contains('gm-core-option-select')) {
                onCoreOptionChange(el);
                return;
            }
            if (el.getAttribute('data-field') === 'options') {
                syncCoreOptionSelectsForForm(form);
                updateEffectivePreviewForForm(form);
                return;
            }
            if (el.getAttribute('data-field') === 'folder' && scope === 'platform'
                    && state.scopeModal && state.scopeModal.scope === 'platform') {
                assignPlatformFolder(state.scopeModal.id, el.value);
            }
        });

        var resizeTimer = null;
        window.addEventListener('resize', function () {
            clearTimeout(resizeTimer);
            resizeTimer = setTimeout(function () {
                if (state.view !== 'games') return;
                var g = state.games;
                var cols = measureGameColumns();
                if (!cols || cols === g.columns) return;
                g.columns = cols;
                renderGamesLimit();
                if (g.rows !== 'all' && !g.loading && currentPlatform()) loadGames(1);
            }, 180);
        });

        document.addEventListener('mouseover', function (e) {
            if (state.view !== 'games') return;
            var card = e.target && e.target.closest ? e.target.closest('.gm-game-card') : null;
            if (!card) return;
            if (e.relatedTarget && card.contains(e.relatedTarget)) return;
            var game = findGameItem(card.getAttribute('data-game-id'));
            if (!game) return;
            scheduleGameHoverPreview(game, card);
        });

        document.addEventListener('mouseout', function (e) {
            var card = e.target && e.target.closest ? e.target.closest('.gm-game-card') : null;
            if (!card) return;
            if (e.relatedTarget && card.contains(e.relatedTarget)) return;
            hideGameHoverPreview();
        });

        document.addEventListener('scroll', function () { hideGameHoverPreview(); }, true);
        document.addEventListener('touchstart', function () { hideGameHoverPreview(); }, { passive: true });
        window.addEventListener('blur', function () { hideGameHoverPreview(); });

        document.addEventListener('keydown', function (e) {
            if (e.key === 'Escape') {
                hideGameHoverPreview();
                closeAllModals();
            }
        });

        window.addEventListener('hashchange', function () {
            applyView(parseView() || defaultView());
        });

        var search = byId('gmGameSearch');
        if (search) {
            search.addEventListener('input', function () {
                clearTimeout(state.searchTimer);
                state.searchTimer = setTimeout(function () {
                    var val = search.value.trim();
                    if (val === state.games.search) return;
                    state.games.search = val;
                    loadGames(1);
                }, 350);
            });
            search.addEventListener('keydown', function (e) {
                if (e.key === 'Enter') {
                    e.preventDefault();
                    clearTimeout(state.searchTimer);
                    state.games.search = search.value.trim();
                    loadGames(1);
                }
            });
        }

        var warnGo = byId('gmBiosWarnSettings');
        if (warnGo) {
            warnGo.addEventListener('click', function () {
                var id = state.pendingEnableId;
                state.pendingEnableId = null;
                closeModal('gmBiosWarnModal');
                if (id != null) openPlatformSettings(id);
            });
        }

        var warnContinue = byId('gmBiosWarnContinue');
        if (warnContinue) {
            warnContinue.addEventListener('click', function () {
                var id = state.pendingEnableId;
                state.pendingEnableId = null;
                closeModal('gmBiosWarnModal');
                if (id != null) savePlatformEnabled(id, true);
            });
        }

        var importSubmit = byId('gmBiosImportSubmit');
        if (importSubmit) importSubmit.addEventListener('click', submitBiosImport);

        var coreImportSubmit = byId('gmCoreImportSubmit');
        if (coreImportSubmit) coreImportSubmit.addEventListener('click', submitCoreImport);

        var assignSubmit = byId('gmBiosAssignSubmit');
        if (assignSubmit) assignSubmit.addEventListener('click', submitAssign);

        var folderSave = byId('gmFolderSaveBtn');
        if (folderSave) folderSave.addEventListener('click', submitFolderModal);

        var folderNameInput = byId('gmFolderNameInput');
        if (folderNameInput) {
            folderNameInput.addEventListener('keydown', function (e) {
                if (e.key === 'Enter') {
                    e.preventDefault();
                    submitFolderModal();
                }
            });
        }
    }

    // ==================== 主题 / 初始化 ====================

    window.toggleTheme = function () {
        var html = document.documentElement;
        var next = html.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
        html.setAttribute('data-theme', next);
        localStorage.setItem('theme', next);
        var icon = byId('themeIcon');
        if (icon) icon.textContent = next === 'dark' ? '☀️' : '🌙';
        if (typeof ThemeManager !== 'undefined' && ThemeManager.currentTheme) {
            ThemeManager.applyTheme(ThemeManager.currentTheme);
        }
    };

    window.GM = {
        /** 平台卡片系统图标加载失败：png → svg → 隐藏图片显示手柄占位 */
        onPlatformIconError: function (img) {
            if (!img) return;
            var base = img.getAttribute('data-base');
            if (base && img.getAttribute('data-ext') === 'png') {
                img.setAttribute('data-ext', 'svg');
                img.src = base + '.svg';
                return;
            }
            img.style.display = 'none';
            var fallback = img.parentNode ? img.parentNode.querySelector('.gm-platform-icon-fallback') : null;
            if (fallback) fallback.style.display = '';
        },
        /** 游戏卡片封面加载失败：先回退到 /api/media/icon，再失败则隐藏图片显示占位图标 */
        onCoverError: function (img, gameId) {
            if (!img) return;
            var tried = img.getAttribute('data-fallback');
            if (!tried && gameId) {
                img.setAttribute('data-fallback', '1');
                img.src = iconFallbackUrl(gameId);
                return;
            }
            img.style.display = 'none';
        }
    };

    async function init() {
        if (typeof SoundEngine !== 'undefined' && SoundEngine.init) {
            try { SoundEngine.init({ sounds: {} }); } catch (e) { /* ignore */ }
        }
        if (typeof ThemeManager !== 'undefined' && ThemeManager.init) {
            try { ThemeManager.init(); } catch (e) { /* ignore */ }
        }
        var savedTheme = localStorage.getItem('theme');
        var icon = byId('themeIcon');
        if (savedTheme && icon) icon.textContent = savedTheme === 'dark' ? '☀️' : '🌙';

        state.games.rows = loadRowsPref();
        state.folderCollapsed = loadFolderCollapsed();
        bindEvents();

        if (typeof I18n !== 'undefined' && I18n && typeof I18n.init === 'function') {
            try {
                await I18n.init();
            } catch (e) {
                console.warn('gamemode: i18n 初始化失败', e);
            }
        }

        await refreshPlatforms();
        reconcileSelection();

        var hashView = parseView();
        var view = hashView || defaultView();
        if (!hashView) {
            try {
                history.replaceState(null, '', '#/' + view);
            } catch (e) {
                location.hash = '#/' + view;
            }
        }
        applyView(view);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
