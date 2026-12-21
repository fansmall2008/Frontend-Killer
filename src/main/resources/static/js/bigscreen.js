/**
 * bigscreen.js — 大屏幕模式页面控制器
 *
 * 职责：状态管理、数据获取（复用游戏模式后端 API）、渲染、hash 路由、kiosk 全屏、
 *       把语义动作接入 BSNav（焦点导航）与 BSGamepad（手柄）。
 *
 * 路由（hash）：
 *   #/platforms        平台轮播（库选择）
 *   #/games            当前平台的游戏网格（依赖已选平台）
 *   #/settings         极简设置视图
 *
 * 数据来源（全部复用，不新增后端）：
 *   平台：GET /api/gamemode/settings/platforms → { platforms:[], folders:[] }
 *   游戏：GET /api/gamelist/platforms/{id}/games?page=&pageSize=&search= → { games:[], totalPages, totalElements }
 *   启动：整页跳转 /gamemode/play/{id}?from=bigscreen（复用现成播放页）
 */
(function (global) {
    'use strict';

    var API = '/api/gamemode';
    var GAMES_PAGE_SIZE = 48;
    var LS_PLATFORM = 'bs.currentPlatformId';

    var state = {
        view: 'platforms',
        platforms: [],
        currentPlatformId: null,
        games: { items: [], page: 1, totalPages: 1, totalElements: 0, loading: false, error: null, platformId: null },
        detailGame: null,
        gamepad: { connected: false, id: null, mapping: null },
        exiting: false
    };

    /* ==================== 基础工具 ==================== */

    function t(key, fallback) {
        if (typeof I18n !== 'undefined' && I18n && typeof I18n.t === 'function') {
            return I18n.t(key, fallback || key);
        }
        return fallback || key;
    }

    function esc(v) {
        return String(v == null ? '' : v)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
    }

    function byId(id) { return document.getElementById(id); }

    function toId(v) { return v == null ? null : String(v); }

    async function fetchJson(url, options) {
        var opts = Object.assign({ headers: { 'Accept': 'application/json' } }, options || {});
        var res = await fetch(url, opts);
        if (!res.ok) throw new Error('HTTP ' + res.status + ' ' + url);
        return res.json();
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

    function videoUrl(g) {
        var raw = g.video || g.videoNormalized || '';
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

    function platformIconUrl(p) {
        if (p && p.scraperSystemId != null && Number(p.scraperSystemId) > 0) {
            return '/scraper/system/' + encodeURIComponent(String(p.scraperSystemId)) + '/wor/icon/icon.png';
        }
        return '';
    }

    function platformName(p) {
        return p.platformName || p.systemName || p.systemKey || ('#' + p.platformId);
    }

    function findPlatform(id) {
        var sid = toId(id);
        for (var i = 0; i < state.platforms.length; i++) {
            if (toId(state.platforms[i].platformId) === sid) return state.platforms[i];
        }
        return null;
    }

    function enabledPlatforms() {
        return state.platforms.filter(function (p) { return p && p.supported && p.enabled; });
    }

    /* ==================== 视图切换与路由 ==================== */

    function showView(view, opts) {
        opts = opts || {};
        state.view = view;
        var platformsView = byId('bsPlatformsView');
        var gamesView = byId('bsGamesView');
        var settingsView = byId('bsSettingsView');
        if (platformsView) platformsView.hidden = (view !== 'platforms');
        if (gamesView) gamesView.hidden = (view !== 'games');
        if (settingsView) settingsView.hidden = (view !== 'settings');

        // 顶栏导航高亮
        var navBtns = document.querySelectorAll('[data-nav]');
        Array.prototype.forEach.call(navBtns, function (b) {
            b.classList.toggle('bs-nav-active', b.getAttribute('data-nav') === view);
        });

        if (view === 'platforms') renderPlatforms();
        else if (view === 'games') renderGames();
        else if (view === 'settings') renderSettings();

        // hash 同步（不触发再次路由）
        if (!opts.silent) {
            var target = '#/' + view;
            if (global.location.hash !== target) {
                state._skipHash = true;
                global.location.hash = target;
            }
        }
        // 焦点校正：默认让初始焦点落在内容区（而非顶栏），更符合大屏体验
        // 开场引导页期间不抢占焦点（保持“点击进入”为初始焦点，兼容手柄 A）
        if (global.BSNav && !_splashShown) {
            var prefer = opts.prefer || null;
            if (!prefer) {
                if (view === 'platforms') prefer = '#bsPlatformRail .bs-platform-card';
                else if (view === 'games') prefer = '#bsGameGrid .bs-game-card';
                else if (view === 'settings') prefer = '#bsSettingsBody .bs-btn';
            }
            global.BSNav.refresh({ prefer: prefer });
        }
    }

    function routeFromHash() {
        var h = (global.location.hash || '').replace(/^#\/?/, '');
        var view = h.split('?')[0] || 'platforms';
        if (['platforms', 'games', 'settings'].indexOf(view) < 0) view = 'platforms';
        if (view === 'games' && !state.currentPlatformId) {
            // 无平台时回到平台选择
            var enabled = enabledPlatforms();
            if (enabled.length) state.currentPlatformId = enabled[0].platformId;
            else view = 'platforms';
        }
        showView(view, { silent: true });
        // 游戏视图经 hash 直达时需补拉数据：正常流程由 select-platform 触发 loadGames，
        // 但直落 #/games（如退出游戏回大屏）只渲染不加载，列表会一直为空。
        if (view === 'games' && state.currentPlatformId && !state.games.loading) {
            var loadedFor = state.games.platformId;
            if (!state.games.items.length || String(loadedFor) !== String(state.currentPlatformId)) loadGames(1);
        }
    }

    /* ==================== 数据加载 ==================== */

    async function loadPlatforms() {
        try {
            var data = await fetchJson(API + '/settings/platforms');
            state.platforms = (Array.isArray(data.platforms) ? data.platforms : []).filter(function (p) {
                return p && p.supported;
            });
            // 恢复上次选择
            var saved = localStorage.getItem(LS_PLATFORM);
            var enabled = enabledPlatforms();
            if (saved && findPlatform(saved) && findPlatform(saved).enabled) {
                state.currentPlatformId = saved;
            } else if (enabled.length) {
                state.currentPlatformId = enabled[0].platformId;
            }
            return true;
        } catch (e) {
            console.error('bigscreen: 平台加载失败', e);
            return false;
        }
    }

    async function loadGames(page) {
        var pid = state.currentPlatformId;
        if (pid == null) { state.games.items = []; return; }
        var g = state.games;
        g.loading = true; g.error = null;
        g.platformId = pid;
        g.page = Math.max(1, Number(page) || 1);
        renderGames();
        try {
            var params = new URLSearchParams();
            params.set('page', String(g.page));
            params.set('pageSize', String(GAMES_PAGE_SIZE));
            var data = await fetchJson('/api/gamelist/platforms/' + encodeURIComponent(toId(pid)) + '/games?' + params.toString());
            g.items = Array.isArray(data.games) ? data.games : [];
            g.totalPages = Number(data.totalPages) || 1;
            g.totalElements = Number(data.totalElements) || 0;
        } catch (e) {
            g.error = e.message || String(e);
            g.items = [];
            g.totalPages = 1;
            g.totalElements = 0;
        } finally {
            g.loading = false;
            if (state.view === 'games') {
                renderGames();
                if (global.BSNav) global.BSNav.refresh({ prefer: '[data-action="play"]' });
            }
        }
    }

    /* ==================== 渲染：平台轮播 ==================== */

    function renderPlatforms() {
        var rail = byId('bsPlatformRail');
        var empty = byId('bsPlatformsEmpty');
        var titleEl = byId('bsPlatformsTitle');
        if (titleEl) titleEl.textContent = t('bs_library', '游戏库');
        var enabled = enabledPlatforms();
        if (!rail) return;
        if (!enabled.length) {
            rail.innerHTML = '';
            if (empty) empty.hidden = false;
            return;
        }
        if (empty) empty.hidden = true;
        rail.innerHTML = enabled.map(function (p) {
            var pid = esc(toId(p.platformId));
            var icon = platformIconUrl(p);
            var selected = toId(state.currentPlatformId) === toId(p.platformId);
            var iconHtml = icon
                ? '<img class="bs-platform-icon" src="' + esc(icon) + '" alt="" loading="lazy" onerror="BS.onPlatformIconError(this)">'
                : '<span class="bs-platform-emoji">🎮</span>';
            return '<button type="button" class="bs-platform-card' + (selected ? ' bs-platform-selected' : '') + '" ' +
                'data-focusable data-action="select-platform" data-platform-id="' + pid + '">' +
                iconHtml +
                '<span class="bs-platform-name">' + esc(platformName(p)) + '</span>' +
                '</button>';
        }).join('');
    }

    function onPlatformIconError(img) {
        if (!img) return;
        var card = img.closest('.bs-platform-card');
        img.style.display = 'none';
        if (card && !card.querySelector('.bs-platform-emoji')) {
            var span = document.createElement('span');
            span.className = 'bs-platform-emoji';
            span.textContent = '🎮';
            card.insertBefore(span, card.firstChild);
        }
    }

    /* ==================== 渲染：游戏网格 ==================== */

    function renderGames() {
        var grid = byId('bsGameGrid');
        var title = byId('bsGamesTitle');
        var subtitle = byId('bsGamesSubtitle');
        var pager = byId('bsGamesPager');
        var p = findPlatform(state.currentPlatformId);
        if (title) title.textContent = p ? platformName(p) : t('bs_library', '游戏库');
        var g = state.games;
        if (subtitle) {
            subtitle.textContent = g.loading
                ? t('bs_loading', '加载中…')
                : (g.error ? t('bs_load_failed', '加载失败') : (g.totalElements + ' ' + t('bs_games_unit', '款游戏')));
        }
        if (!grid) return;

        if (g.loading) { grid.innerHTML = '<div class="bs-loading">' + esc(t('bs_loading', '加载中…')) + '</div>'; if (pager) pager.innerHTML = ''; return; }
        if (g.error) { grid.innerHTML = '<div class="bs-error">' + esc(g.error) + '</div>'; if (pager) pager.innerHTML = ''; return; }
        if (!g.items.length) { grid.innerHTML = '<div class="bs-empty">' + esc(t('bs_no_games', '该平台暂无游戏')) + '</div>'; if (pager) pager.innerHTML = ''; return; }

        grid.innerHTML = g.items.map(gameCardHtml).join('');
        if (pager) pager.innerHTML = pagerHtml();
    }

    function gameCardHtml(game) {
        var gid = toId(game.id);
        var name = game.translatedName || game.name || ('#' + gid);
        var missing = game.exists === false;
        var src = coverUrl(game);
        if (!src && game.id != null && !missing) src = iconFallbackUrl(game.id);
        var imgHtml = (src && !missing)
            ? '<img class="bs-cover-img" src="' + esc(src) + '" alt="" loading="lazy" onerror="BS.onCoverError(this,' + Number(game.id || 0) + ')">'
            : '';
        var year = game.releasedate ? String(game.releasedate).slice(0, 4) : '';
        return '<article class="bs-game-card' + (missing ? ' bs-game-missing' : '') + '" data-focusable ' +
            'data-action="play" data-game-id="' + esc(gid || '') + '">' +
            '<div class="bs-cover"><span class="bs-cover-fallback">🎮</span>' + imgHtml +
            (missing ? '<span class="bs-badge-missing">' + esc(t('bs_missing_file', '文件缺失')) + '</span>' : '') +
            '</div>' +
            '<div class="bs-game-title">' + esc(name) + '</div>' +
            (year ? '<div class="bs-game-year">' + esc(year) + '</div>' : '') +
            '</article>';
    }

    function onCoverError(img, gameId) {
        if (!img) return;
        img.style.display = 'none';
        if (gameId && img.src.indexOf('/api/media/icon') < 0) {
            img.src = iconFallbackUrl(gameId);
            img.style.display = '';
        }
    }

    function pagerHtml() {
        var g = state.games;
        if (g.totalPages <= 1) return '';
        var parts = [];
        if (g.page > 1) {
            parts.push('<button type="button" class="bs-pager-btn" data-focusable data-action="page" data-page="' + (g.page - 1) + '">‹ ' + esc(t('bs_prev_page', '上一页')) + '</button>');
        }
        parts.push('<span class="bs-pager-info">' + g.page + ' / ' + g.totalPages + '</span>');
        if (g.page < g.totalPages) {
            parts.push('<button type="button" class="bs-pager-btn" data-focusable data-action="page" data-page="' + (g.page + 1) + '">' + esc(t('bs_next_page', '下一页')) + ' ›</button>');
        }
        return parts.join('');
    }

    /* ==================== 渲染：详情面板 ==================== */

    function updateDetail(game) {
        var panel = byId('bsDetail');
        if (!panel) return;
        if (!game) { panel.innerHTML = ''; panel.hidden = true; return; }
        state.detailGame = game;
        panel.hidden = false;

        var name = game.translatedName || game.name || ('#' + game.id);
        var origName = (game.translatedName && game.name && game.translatedName !== game.name) ? game.name : '';
        var desc = String(game.translatedDesc || game.desc || '').replace(/\\n/g, '\n').trim();
        var cover = coverUrl(game);
        var vid = videoUrl(game);

        var mediaHtml = vid
            ? '<video class="bs-detail-media" src="' + esc(vid) + '" autoplay muted loop playsinline></video>'
            : (cover ? '<img class="bs-detail-media" src="' + esc(cover) + '" alt="" onerror="this.style.display=\'none\'">' : '<div class="bs-detail-media bs-detail-noimg">🎮</div>');

        var rows = [];
        if (game.genre) rows.push([t('bs_genre', '类型'), game.genre]);
        if (game.releasedate) rows.push([t('bs_release', '发行'), game.releasedate]);
        if (game.players) rows.push([t('bs_players', '人数'), game.players]);
        if (game.developer) rows.push([t('bs_developer', '开发商'), game.developer]);
        if (game.publisher) rows.push([t('bs_publisher', '发行商'), game.publisher]);
        if (game.rating) rows.push([t('bs_rating', '评分'), game.rating]);
        var metaHtml = rows.map(function (r) {
            return '<div class="bs-detail-row"><span class="bs-detail-key">' + esc(r[0]) + '</span><span class="bs-detail-val">' + esc(r[1]) + '</span></div>';
        }).join('');

        panel.innerHTML =
            '<div class="bs-detail-media-wrap">' + mediaHtml + '</div>' +
            '<div class="bs-detail-body">' +
            '<h2 class="bs-detail-name">' + esc(name) + '</h2>' +
            (origName ? '<div class="bs-detail-orig">' + esc(origName) + '</div>' : '') +
            (desc ? '<p class="bs-detail-desc">' + esc(desc) + '</p>' : '') +
            (metaHtml ? '<div class="bs-detail-meta">' + metaHtml + '</div>' : '') +
            '</div>';
    }

    /* ==================== 渲染：设置视图 ==================== */

    function renderSettings() {
        var box = byId('bsSettingsBody');
        if (!box) return;
        var gp = state.gamepad;
        var gpStatus = gp.connected
            ? (t('bs_gamepad_connected', '已连接') + (gp.id ? '：' + gp.id : '') + ' [' + (gp.mapping === 'standard' ? 'XInput' : 'DInput') + ']')
            : t('bs_gamepad_press_any', '按任意键连接手柄');

        box.innerHTML =
            '<div class="bs-setting-item">' +
            '<span class="bs-setting-label">' + esc(t('bs_gamepad_status', '手柄状态')) + '</span>' +
            '<span class="bs-setting-value">' + esc(gpStatus) + '</span>' +
            '</div>' +
            '<div class="bs-setting-actions">' +
            '<button type="button" class="bs-btn" data-focusable data-action="lang">' + esc(t('bs_switch_language', '切换语言')) + '</button>' +
            '<button type="button" class="bs-btn" data-focusable data-action="to-curator">' + esc(t('bs_to_curator', '前往整理模式')) + '</button>' +
            '<button type="button" class="bs-btn" data-focusable data-action="toggle-fullscreen">' + esc(t('bs_toggle_fullscreen', '切换全屏')) + '</button>' +
            '<button type="button" class="bs-btn bs-btn-danger" data-focusable data-action="exit-bigscreen">' + esc(t('bs_exit_bigscreen', '退出大屏模式')) + '</button>' +
            '</div>';
    }

    /* ==================== 顶栏 ==================== */

    function renderTopbar() {
        var gp = byId('bsGamepadStatus');
        if (gp) {
            gp.textContent = state.gamepad.connected
                ? '🎮 ' + (state.gamepad.mapping === 'standard' ? 'XInput' : 'DInput')
                : '🎮 ' + t('bs_gamepad_press_any', '按任意键连接手柄');
            gp.classList.toggle('bs-gp-on', state.gamepad.connected);
        }
    }

    /* ==================== 动作处理（接入 BSNav） ==================== */

    function onActivate(el, action) {
        if (!action) return false;
        // 开场引导页期间：仅放行 splash-enter，屏蔽底层内容被误触发
        if (_splashShown && action !== 'splash-enter') return true;
        switch (action) {
            case 'splash-enter':
                enterFromSplash();
                return true;
            case 'nav-library':
                showView('platforms');
                return true;
            case 'nav-settings':
                showView('settings');
                return true;
            case 'select-platform': {
                var pid = el.getAttribute('data-platform-id');
                state.currentPlatformId = pid;
                localStorage.setItem(LS_PLATFORM, toId(pid));
                loadGames(1);
                showView('games', { prefer: '[data-action="play"]' });
                return true;
            }
            case 'play': {
                var gid = el.getAttribute('data-game-id');
                if (!gid) return true;
                var game = findGame(gid);
                if (game && game.exists === false) {
                    showToast(t('bs_missing_file', '文件缺失'), 'error');
                    return true;
                }
                launchGame(gid);
                return true;
            }
            case 'page':
                loadGames(Number(el.getAttribute('data-page')) || 1);
                return true;
            case 'lang':
                cycleLanguage();
                return true;
            case 'to-curator':
                global.location.href = '/curator';
                return true;
            case 'toggle-fullscreen':
                toggleFullscreen();
                return true;
            case 'exit-bigscreen':
                openExitConfirm();
                return true;
            case 'exit-confirm-yes':
                doExit();
                return true;
            case 'exit-confirm-no':
                closeExitConfirm();
                return true;
            default:
                return false;
        }
    }

    function findGame(id) {
        var sid = toId(id);
        for (var i = 0; i < state.games.items.length; i++) {
            if (toId(state.games.items[i].id) === sid) return state.games.items[i];
        }
        return null;
    }

    function launchGame(gameId) {
        global.location.href = '/gamemode/play/' + encodeURIComponent(toId(gameId)) + '?from=bigscreen';
    }

    function onBack() {
        // 退出确认面板打开时：返回即关闭
        if (state.exiting) { closeExitConfirm(); return; }
        if (state.view === 'games') {
            showView('platforms');
        } else if (state.view === 'settings') {
            showView('platforms');
        } else {
            openExitConfirm();
        }
    }

    /* ==================== 语言循环切换 ==================== */

    function cycleLanguage() {
        var langs = (typeof I18n !== 'undefined' && I18n.supportedLanguages) ? I18n.supportedLanguages : ['zh-CN', 'en-US', 'ja-JP'];
        var cur = (typeof I18n !== 'undefined' && I18n.getCurrentLanguage) ? I18n.getCurrentLanguage() : 'zh-CN';
        var idx = langs.indexOf(cur);
        var next = langs[(idx + 1) % langs.length];
        if (typeof I18n !== 'undefined' && I18n.setLanguage) {
            I18n.setLanguage(next).then(function () { rerenderAll(); });
        }
    }

    function rerenderAll() {
        renderTopbar();
        if (state.view === 'platforms') renderPlatforms();
        else if (state.view === 'games') renderGames();
        else if (state.view === 'settings') renderSettings();
        if (global.BSNav) global.BSNav.refresh({});
    }

    /* ==================== 退出确认 ==================== */

    function openExitConfirm() {
        var overlay = byId('bsExitConfirm');
        if (!overlay) { doExit(); return; }
        state.exiting = true;
        overlay.hidden = false;
        if (global.BSNav) global.BSNav.refresh({ prefer: '[data-action="exit-confirm-no"]' });
    }

    function closeExitConfirm() {
        var overlay = byId('bsExitConfirm');
        state.exiting = false;
        if (overlay) overlay.hidden = true;
        if (global.BSNav) global.BSNav.refresh({});
    }

    function doExit() {
        if (document.fullscreenElement) {
            try { document.exitFullscreen(); } catch (e) { /* ignore */ }
        }
        global.location.href = '/';
    }

    /* ==================== 开场引导 / 全屏 / kiosk ==================== */

    var _splashShown = false;
    var _kiosk = false;

    function requestFullscreen() {
        var el = document.documentElement;
        var req = el.requestFullscreen || el.webkitRequestFullscreen || el.msRequestFullscreen;
        if (!req) return Promise.reject(new Error('unsupported'));
        try { return Promise.resolve(req.call(el)); } catch (e) { return Promise.reject(e); }
    }

    function toggleFullscreen() {
        if (document.fullscreenElement) {
            try { document.exitFullscreen(); } catch (e) { /* ignore */ }
        } else {
            requestFullscreen().catch(function () {
                showToast(t('bs_fullscreen_manual', '当前环境无法自动全屏，请按 F11'), 'warning');
            });
        }
    }

    // 开场引导页：展示向导精灵 + 品牌 + “点击进入”。点击任意处 / 按任意键 / 手柄 A 触发进入，
    // 借这次合法用户手势请求全屏并解锁音频（与页游 Click to Start 同理：全屏无法在导航前自动取得）。
    function showSplash() {
        var s = byId('bsSplash');
        if (!s) { _splashShown = false; return; }
        _splashShown = true;
        s.hidden = false;

        // 向导精灵：先走位入场，随后切回待机呼吸
        var sp = byId('bsSplashSprite');
        if (sp) {
            sp.src = '/guide-sprites/walk.png';
            setTimeout(function () { if (_splashShown && sp) sp.src = '/guide-sprites/idle.png'; }, 900);
        }

        // 捕获阶段监听：先于 BSNav 冒泡处理，且不 preventDefault，首次交互即进入又不影响导航
        document.addEventListener('pointerdown', onSplashInteract, true);
        document.addEventListener('keydown', onSplashInteract, true);
        // “点击进入”设为初始焦点，兼容手柄 A（BSNav.activate → onActivate splash-enter）
        if (global.BSNav) global.BSNav.refresh({ prefer: '#bsSplash [data-action="splash-enter"]' });
    }

    function onSplashInteract() { enterFromSplash(); }

    function enterFromSplash() {
        if (!_splashShown) return;
        _splashShown = false;
        document.removeEventListener('pointerdown', onSplashInteract, true);
        document.removeEventListener('keydown', onSplashInteract, true);
        var s = byId('bsSplash');
        if (s) s.hidden = true;

        // 解锁/初始化音效（处于用户手势调用栈内），此后 BSNav 移动音才可发声
        try { if (global.SoundEngine && global.SoundEngine.init) global.SoundEngine.init({ sounds: {} }); } catch (e) { /* ignore */ }
        try { if (global.SoundEngine && global.SoundEngine.play) global.SoundEngine.play('startup'); } catch (e) { /* ignore */ }

        // 借本次手势进入全屏（kiosk 已 OS 级全屏则跳过，避免叠加）
        if (!_kiosk && !document.fullscreenElement) {
            requestFullscreen().catch(function () {
                showTipBar(t('bs_fullscreen_manual', '当前环境无法自动全屏，请按 F11'));
            });
        }

        // 揭示底层库并把焦点落到内容区
        routeFromHash();
        if (global.BSNav) global.BSNav.refresh({});
    }

    function hideTipBar() {
        var bar = byId('bsTipBar');
        if (bar) bar.hidden = true;
    }

    function showTipBar(msg) {
        var bar = byId('bsTipBar');
        if (!bar) return;
        bar.textContent = msg;
        bar.hidden = false;
        setTimeout(function () { bar.hidden = true; }, 6000);
    }

    /* ==================== Toast ==================== */

    function showToast(msg, kind) {
        var box = byId('bsToast');
        if (!box) return;
        box.textContent = msg;
        box.className = 'bs-toast bs-toast-' + (kind || 'info');
        box.hidden = false;
        clearTimeout(showToast._t);
        showToast._t = setTimeout(function () { box.hidden = true; }, 2600);
    }

    /* ==================== 焦点详情联动 ==================== */

    function bindFocusDetail() {
        document.addEventListener('bs:focus', function (e) {
            var el = e.detail && e.detail.element;
            if (!el) return;
            var gid = el.getAttribute && el.getAttribute('data-game-id');
            if (gid && el.getAttribute('data-action') === 'play') {
                updateDetail(findGame(gid));
            }
        }, false);
    }

    /* ==================== 手柄状态回调 ==================== */

    function onGamepadStatus(st) {
        state.gamepad = st || { connected: false, id: null, mapping: null };
        renderTopbar();
        if (state.view === 'settings') renderSettings();
    }

    /* ==================== 初始化 ==================== */

    async function init() {
        // 主题（统一主题：消费 theme.css 变量，调用 ThemeManager.init 继承当前主题）
        try { if (global.ThemeManager && global.ThemeManager.init) global.ThemeManager.init(); } catch (e) { /* ignore */ }

        // 焦点导航 + 手柄
        if (global.BSNav) {
            global.BSNav.init({ onActivate: onActivate, onBack: onBack });
        }
        if (global.BSGamepad) {
            global.BSGamepad.init({ onStatus: onGamepadStatus });
        }
        bindFocusDetail();

        // 开场引导页：立即接管首次手势（点击/任意键/手柄 A → 进入全屏 + 解锁音频）
        var params = new URLSearchParams(global.location.search);
        _kiosk = params.get('auto') === '1';
        // 游戏播放页退出回大屏：跳过 splash 直落上次视图（退出是“回主界面”而非冷启动）
        var skipSplash = false;
        try { skipSplash = sessionStorage.getItem('bs_skip_splash') === '1'; sessionStorage.removeItem('bs_skip_splash'); } catch (e) { /* ignore */ }
        if (skipSplash) {
            // 无手势无法进全屏，尽力而为；失败由提示条兜底（F11 / ⛶）
            requestFullscreen().catch(function () {
                showTipBar(t('bs_fullscreen_manual', '当前环境无法自动全屏，请按 F11'));
            });
            try { if (global.SoundEngine && global.SoundEngine.init) global.SoundEngine.init({ sounds: {} }); } catch (e) { /* ignore */ }
        } else {
            showSplash();
        }

        // 手柄 Start/菜单键在浏览页打开极简设置（游戏内覆盖层菜单属 M3，不在本次范围）
        document.addEventListener('bs:menu', function () { if (!_splashShown) showView('settings'); }, false);

        // hash 路由
        global.addEventListener('hashchange', function () {
            if (state._skipHash) { state._skipHash = false; return; }
            routeFromHash();
        }, false);

        // 进入全屏后隐藏“点击/按键进入全屏”提示条
        document.addEventListener('fullscreenchange', function () {
            if (document.fullscreenElement) hideTipBar();
        }, false);

        // 加载数据
        var ok = await loadPlatforms();
        if (!ok) {
            showToast(t('bs_load_failed', '加载失败'), 'error');
        }

        renderTopbar();
        routeFromHash();

        // 无已启用平台时提示前往游戏模式启用
        if (!enabledPlatforms().length) {
            var empty = byId('bsPlatformsEmpty');
            if (empty) empty.hidden = false;
        }
    }

    // 暴露给内联 handler（onerror 等）与调试
    global.BS = {
        state: state,
        onPlatformIconError: onPlatformIconError,
        onCoverError: onCoverError,
        showView: showView,
        showToast: showToast,
        rerenderAll: rerenderAll
    };

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})(window);
