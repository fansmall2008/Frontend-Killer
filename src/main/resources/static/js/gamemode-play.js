/**
 * 游戏模式 · 播放页（/gamemode/play/{gameId}）前端控制器
 *
 * 流程：
 *   1. 调用 GET /api/gamemode/games/{gameId}/launch 获取启动信息
 *      （平台已启用 / 核心已安装 / ROM 存在 / 必需 BIOS 已满足）
 *   2. 按 EmulatorJS 规范注入 EJS_* 全局变量并加载内置运行时 /emulatorjs/loader.js
 *   3. EmulatorJS 自行下载 ROM（/api/gamemode/rom/{gameId}/{filename}）与核心（/emulatorjs/cores/...）
 *
 * 启动失败按后端错误码展示本地化提示，并引导前往「选择平台」/「系统设置」。
 * 当本地未安装核心时，面板额外提供「强制运行」（launch?force=true）：跳过本地核心校验，
 * 由 EmulatorJS 运行时自行尝试从官方 CDN（cdn.emulatorjs.org）在线获取核心。
 */
(function () {
    'use strict';

    var API = '/api/gamemode';

    var ERROR_CODES = {
        GAME_NOT_FOUND: {
            icon: '🔍',
            titleKey: 'gm_play_err_game_not_found', titleFb: '游戏不存在',
            hintKey: 'gm_play_err_game_not_found_hint', hintFb: '该游戏可能已被删除或 ID 无效。'
        },
        PLATFORM_NOT_FOUND: {
            icon: '🧩',
            titleKey: 'gm_play_err_platform_not_found', titleFb: '未关联有效平台',
            hintKey: 'gm_play_err_platform_not_found_hint', hintFb: '请先在整理模式的平台管理中为游戏关联平台。'
        },
        UNSUPPORTED_SYSTEM: {
            icon: '🚫', action: 'settings',
            titleKey: 'gm_play_err_unsupported', titleFb: '机种暂不支持',
            hintKey: 'gm_play_err_unsupported_hint', hintFb: '该平台对应的机种尚未被 EmulatorJS 支持，无法在游戏模式中运行。'
        },
        PLATFORM_DISABLED: {
            icon: '🧩', action: 'platforms',
            titleKey: 'gm_play_err_platform_disabled', titleFb: '平台尚未启用',
            hintKey: 'gm_play_err_platform_disabled_hint', hintFb: '请在「选择平台」中将该平台设为可游玩。'
        },
        CORE_MISSING: {
            icon: '📦', action: 'settings', forceRun: true,
            titleKey: 'gm_play_err_core_missing', titleFb: '运行核心未安装',
            hintKey: 'gm_play_err_core_missing_hint', hintFb: '请在系统设置的「导入核心（Core）」中导入玩家自备的核心文件；也可点「强制运行」让 EmulatorJS 尝试从官方 CDN 在线下载核心（需联网）。'
        },
        CORE_DOWNLOAD_FAILED: {
            icon: '📦', action: 'settings',
            titleKey: 'gm_play_err_core_download_failed', titleFb: '核心下载失败',
            hintKey: 'gm_play_err_core_download_failed_hint', hintFb: '无法从 EmulatorJS 官方 CDN 获取核心（可能无法访问外网或版本资源不存在）。请到系统设置「导入核心（Core）」导入本地核心文件后重试。'
        },
        BIOS_REQUIRED_MISSING: {
            icon: '💾', action: 'settings',
            titleKey: 'gm_play_err_bios_missing', titleFb: '缺少必需 BIOS',
            hintKey: 'gm_play_err_bios_missing_hint', hintFb: '请在系统设置（或平台设置）中导入该机种必需的 BIOS 文件后重试。'
        },
        CORE_LOAD_FAILED: {
            icon: '🎮', action: 'settings',
            titleKey: 'gm_play_err_core_load_failed', titleFb: '当前核心无法运行该游戏',
            hintKey: 'gm_play_err_core_load_failed_hint', hintFb: '当前所选核心未能识别或加载此 ROM，常见原因是 ROM 与该核心的 romset 不匹配（例如 FBNeo / HBMAME 改版 ROM 无法被 MAME 核心识别，或 MAME romset 版本不符）。请在「系统设置」或平台/游戏设置中切换合适的核心（FBA / FBNeo romset 用 fbneo 系核心，MAME 0.78 / 2003 romset 用 mame2003_plus / mame2003），或更换与核心匹配的标准 romset。'
        },
        GAME_FILE_MISSING: {
            icon: '📁',
            titleKey: 'gm_play_err_file_missing', titleFb: 'ROM 文件缺失',
            hintKey: 'gm_play_err_file_missing_hint', hintFb: '游戏文件不存在或已被移动，请检查平台目录与游戏路径。'
        },
        RUNTIME_MISSING: {
            icon: '🧱',
            titleKey: 'gm_play_runtime_missing', titleFb: 'EmulatorJS 运行时缺失',
            hintKey: 'gm_play_runtime_missing_hint', hintFb: '未找到内置的 EmulatorJS 运行时文件（/emulatorjs/loader.js），请确认程序文件完整。'
        },
        NETWORK_ERROR: {
            icon: '📡',
            titleKey: 'gm_play_err_network', titleFb: '网络或服务器错误',
            hintKey: 'gm_play_err_network_hint', hintFb: '无法获取启动信息，请检查服务是否运行后重试。'
        },
        THREADS_UNSUPPORTED: {
            icon: '🧵',
            titleKey: 'gm_play_err_threads_unsupported', titleFb: '当前访问方式不支持多线程核心',
            hintKey: 'gm_play_err_threads_unsupported_hint', hintFb: '该机种核心需要浏览器启用 SharedArrayBuffer（跨源隔离），请通过 localhost 或 HTTPS 访问本程序；纯 HTTP 的局域网 IP 地址无法启用。'
        }
    };

    var DEFAULT_ERROR = {
        icon: '⚠️',
        titleKey: 'gm_play_error_title', titleFb: '无法启动游戏',
        hintKey: 'gm_play_err_generic', hintFb: '启动失败，请稍后重试。'
    };

    var state = {
        gameId: null,
        launch: null,
        loadWatchTimer: null,
        coreLoadFailed: false,
        coreLogs: [],
        forceAttempt: false,
        forcedCore: false
    };

    // MAME 系核心（mame2003 / mame2003_plus）内置 RetroArch 前端：ROM 无法被核心识别时
    // 不会报错退出，而是显示 RetroArch 主菜单界面。通过捕获核心 stdout/stderr 中的失败信号
    // 主动展示本地化错误提示，并引导用户切换核心或更换匹配的 romset。
    var CORE_FAIL_PATTERNS = [
        /Failed to load content/i,
        /Game driver not found for\b/i
    ];

    var coreLogHookInstalled = false;
    var rawEjsRuntime = null;
    var compressionHookInstalled = false;
    var rawEjsCompression = null;

    // 需要多线程（SharedArrayBuffer）的 EmulatorJS 核心：核心包仅提供 -thread 版本，
    // 且 EmulatorJS 在 EJS_threads 未开启时会直接报「给站长的错误提醒」。
    var THREADS_CORES = {
        ppsspp: true,
        dosbox_pure: true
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

    function resolveGameId() {
        if (window.GM_GAME_ID != null && String(window.GM_GAME_ID).trim() !== '') {
            return String(window.GM_GAME_ID).trim();
        }
        var parts = (location.pathname || '').split('/').filter(Boolean);
        var last = parts.length ? parts[parts.length - 1] : '';
        try {
            return decodeURIComponent(last);
        } catch (e) {
            return last;
        }
    }

    /** 应用语言（zh-CN / en-US / ja-JP）映射到 EmulatorJS 语言包文件名 */
    function mapEjsLanguage() {
        var lang = '';
        try {
            lang = localStorage.getItem('language') || '';
        } catch (e) {
            lang = '';
        }
        if (!lang && typeof I18n !== 'undefined' && I18n && I18n.currentLanguage) {
            lang = I18n.currentLanguage;
        }
        if (lang === 'zh-CN') return 'zh-CN';
        if (lang === 'ja-JP') return 'ja-JA';
        return 'en-US';
    }

    // ==================== 界面状态 ====================

    function setLoading(visible) {
        var el = byId('gmpLoading');
        if (el) el.classList.toggle('hidden', !visible);
    }

    function stopLoadWatch() {
        if (state.loadWatchTimer) {
            clearInterval(state.loadWatchTimer);
            state.loadWatchTimer = null;
        }
    }

    function clearWarnings() {
        renderWarnings([]);
    }

    function renderWarnings(warnings) {
        var box = byId('gmpWarnings');
        if (!box) return;
        var list = Array.isArray(warnings) ? warnings.filter(function (w) {
            return w && w.message;
        }) : [];
        if (!list.length) {
            box.style.display = 'none';
            box.innerHTML = '';
            return;
        }
        box.style.display = '';
        box.innerHTML = list.map(function (w) {
            return '<div class="gmp-warning-line"><span class="gmp-warning-icon">⚠️</span><span>' +
                esc(w.message) + '</span></div>';
        }).join('');
    }

    function hideError() {
        var box = byId('gmpError');
        if (box) box.style.display = 'none';
    }

    function showError(code, backendMessage, data) {
        stopLoadWatch();
        setLoading(false);
        var info = ERROR_CODES[code] || DEFAULT_ERROR;
        var iconEl = byId('gmpErrorIcon');
        var titleEl = byId('gmpErrorTitle');
        var hintEl = byId('gmpErrorHint');
        var detailEl = byId('gmpErrorDetail');
        var platformsLink = byId('gmpErrPlatforms');
        var settingsLink = byId('gmpErrSettings');
        var forceBtn = byId('gmpErrForce');
        var errBox = byId('gmpError');

        if (iconEl) iconEl.textContent = info.icon || '⚠️';
        if (titleEl) titleEl.textContent = t(info.titleKey, info.titleFb);
        if (hintEl) hintEl.textContent = t(info.hintKey, info.hintFb);

        var detailText = backendMessage || '';
        if (code === 'BIOS_REQUIRED_MISSING' && data && Array.isArray(data.missingBiosFiles) && data.missingBiosFiles.length) {
            var filesLine = fmt(t('gm_play_missing_bios_files', '缺失文件：{0}'), [data.missingBiosFiles.join(', ')]);
            detailText = detailText ? (detailText + ' · ' + filesLine) : filesLine;
        }
        if (detailEl) detailEl.textContent = detailText;

        if (platformsLink) platformsLink.style.display = (info.action === 'platforms') ? '' : 'none';
        if (settingsLink) settingsLink.style.display = (info.action === 'settings') ? '' : 'none';
        if (forceBtn) forceBtn.style.display = (info.forceRun && !(data && data.forceUnavailable)) ? '' : 'none';
        if (errBox) errBox.style.display = '';
    }

    // ==================== 核心加载结果检测 ====================

    function handleCoreLog(msg) {
        if (msg == null) return;
        var line = String(msg);
        if (!line) return;
        if (state.coreLogs.length < 200) state.coreLogs.push(line);
        if (state.coreLoadFailed) return;
        for (var i = 0; i < CORE_FAIL_PATTERNS.length; i++) {
            if (CORE_FAIL_PATTERNS[i].test(line)) {
                state.coreLoadFailed = true;
                onCoreLoadFailed();
                return;
            }
        }
    }

    function onCoreLoadFailed() {
        var data = state.launch || {};
        var core = data.core || data.systemKey || '-';
        var romName = data.romFileName || data.gameName || '-';
        var detail = fmt(t('gm_play_err_core_load_failed_detail', '核心 {0} 无法加载 ROM：{1}'), [core, romName]);
        showError('CORE_LOAD_FAILED', detail, data);
        // startGame() 会在 callMain 返回后把 paused 重置为 false，延迟一拍再暂停核心主循环
        setTimeout(function () {
            try {
                var emu = window.EJS_emulator;
                if (!emu) return;
                if (typeof emu.pause === 'function') emu.pause(true);
                else emu.paused = true;
            } catch (e) { /* ignore */ }
        }, 0);
    }

    /**
     * 拦截核心运行时 EJS_Runtime：核心包脚本通过全局变量 `var EJS_Runtime = ...` 赋值，
     * 这里借助全局访问器属性包装它而不改动 EmulatorJS 运行时文件：
     * - 包装 print / printErr 捕获核心日志；
     * - 包装 Module.callMain：仅对 MAME 系核心追加 -v —— 非调试模式下 EmulatorJS 不传 -v，
     *   核心会抑制「Game driver not found / Failed to load content」等错误日志，导致无法感知加载失败。
     */
    function installCoreLogHook() {
        if (coreLogHookInstalled) return;
        function wrapRuntime(fn) {
            if (typeof fn !== 'function') return fn;
            return function (moduleArg) {
                if (moduleArg && typeof moduleArg === 'object') {
                    ['print', 'printErr'].forEach(function (key) {
                        var orig = moduleArg[key];
                        moduleArg[key] = function (msg) {
                            try { handleCoreLog(msg); } catch (e) { /* ignore */ }
                            if (typeof orig === 'function') return orig(msg);
                        };
                    });
                }
                function patchModule(mod) {
                    if (mod && typeof mod.callMain === 'function' && !mod.__gmCallMainPatched) {
                        var data = state.launch || {};
                        var coreName = String(data.core || '');
                        // 仅对 MAME 系核心追加 -v，避免影响其它核心的启动参数
                        var useVerbose = /^mame/i.test(coreName) || String(data.systemKey || '') === 'mame';
                        var origCallMain = mod.callMain;
                        mod.callMain = function (args) {
                            var next = Array.isArray(args) ? args.slice() : [];
                            if (useVerbose && next.indexOf('-v') === -1) next.unshift('-v');
                            return origCallMain.call(this, next);
                        };
                        mod.__gmCallMainPatched = true;
                    }
                    return mod;
                }
                var ret = fn(moduleArg);
                return (ret && typeof ret.then === 'function') ? ret.then(patchModule) : patchModule(ret);
            };
        }
        try {
            Object.defineProperty(window, 'EJS_Runtime', {
                configurable: true,
                get: function () { return rawEjsRuntime; },
                set: function (fn) { rawEjsRuntime = wrapRuntime(fn); }
            });
            coreLogHookInstalled = true;
        } catch (e) {
            console.warn('gamemode-play: 无法拦截核心日志', e);
        }
    }

    // ==================== ZIP 内部文件名修复 ====================

    // 中文 Windows 制作的 ZIP 常把内部文件名按 GBK 写入且不置 UTF-8 标志位（0x0800）。
    // EmulatorJS 的解压 worker（compression/extractzip.js，旧版 Emscripten）会按宽松 UTF-8
    // 解码条目名，把 GBK 字节解成乱码（可能丢失扩展名并产生孤立代理项）。该乱码名写入
    // Emscripten 虚拟文件系统后，核心按 C 字符串取路径时孤立代理项被替换为 U+FFFD，
    // 路径不再匹配 -> 「Could not read content file」-> 核心 abort（表现为“无法开始游戏”）。
    // 这里在解压回调处把这类不安全文件名净化为 ASCII 名（保留/推导扩展名）。

    function isFileNameRoundTripSafe(name) {
        try {
            encodeURIComponent(name);
            return true;
        } catch (e) {
            return false;
        }
    }

    // 扩展名兜底时跳过播放列表/光盘描述符：它们需要引用同目录其它文件，
    // 单独作为 ROM 传入只会让核心按列表解析失败（Genesis Plus GX 会停在核心内置菜单）。
    var FALLBACK_EXT_BLOCKLIST = { m3u: true, m3u8: true, cue: true, ccd: true, toc: true, sub: true };

    function pickFallbackExtension(extensions) {
        if (!Array.isArray(extensions)) return '';
        for (var i = 0; i < extensions.length; i++) {
            var cand = String(extensions[i] == null ? '' : extensions[i]).replace(/^\./, '').toLowerCase();
            if (cand && !FALLBACK_EXT_BLOCKLIST[cand]) return cand;
        }
        return '';
    }

    function sanitizeArchiveName(name, used, extensions) {
        var origin = String(name == null ? '' : name);
        if (!origin || /\/$/.test(origin)) return origin; // 目录条目保持原样
        var extMatch = /\.([A-Za-z0-9]{1,6})$/.exec(origin);
        var ext = extMatch ? extMatch[1].toLowerCase() : '';
        var safe = isFileNameRoundTripSafe(origin);
        // 正常的文件名（含解码正确的 UTF-8 中文名）直接放行；纯 ASCII 且无扩展名也保持原样
        if (ext && safe) return origin;
        if (!ext && safe && /^[\x20-\x7E]+$/.test(origin)) return origin;
        if (!ext) {
            // 乱码可能吞掉「.」，从末尾 ASCII 字母数字串推导扩展名（如 "…gba"）
            var tail = /([A-Za-z0-9]{2,5})$/.exec(origin);
            if (tail) ext = tail[1].toLowerCase();
        }
        if (!ext) {
            ext = pickFallbackExtension(extensions);
        }
        var candidate;
        var n = 0;
        do {
            candidate = 'rom' + (n === 0 ? '' : n) + (ext ? '.' + ext : '');
            n++;
        } while (used[candidate]);
        return candidate;
    }

    // 注入到 ZIP 解压 worker 末尾：按严格 UTF-8 解码条目名，失败则按 GB18030（兼容 GBK）解码，
    // 都失败才退回原有 Pointer_stringify。旧版 Emscripten 的宽松 UTF-8 解码会把 GBK 字节
    // 解成代理项乱码并吞掉扩展名，导致后续选择错误扩展名（如 GPGX 下变成 rom.m3u）。
    var ZIP_WORKER_FILENAME_FIX = [
        '\nfunction __gmDecodeZipName(ptr) {',
        '  try {',
        '    var heap = HEAPU8;',
        '    var end = ptr;',
        '    var len = heap.length;',
        '    while (end < len && heap[end] !== 0) end++;',
        '    var bytes = heap.subarray(ptr, end);',
        '    try { return new TextDecoder(\'utf-8\', { fatal: true }).decode(bytes); } catch (e1) {}',
        '    try { return new TextDecoder(\'gb18030\').decode(bytes); } catch (e2) {}',
        '  } catch (e3) {}',
        '  return Pointer_stringify(ptr);',
        '}\n'
    ].join('\n');

    var ZIP_WORKER_NAME_CALL = 'file:Pointer_stringify(e)';

    function patchCompressionClass(Original) {
        if (typeof Original !== 'function' || !Original.prototype || Original.prototype.__gmNamePatched) {
            return Original;
        }
        var proto = Original.prototype;
        var origDecompressFile = proto.decompressFile;
        if (typeof origDecompressFile !== 'function') return Original;
        proto.decompressFile = function (method, data, updateMsg, fileCbFunc) {
            var ejs = (this && this.EJS) ? this.EJS : null;
            var extensions = (ejs && Array.isArray(ejs.extensions)) ? ejs.extensions : null;
            var used = {};
            function fix(name) {
                var fixed = sanitizeArchiveName(name, used, extensions);
                used[fixed] = true;
                return fixed;
            }
            if (typeof fileCbFunc === 'function') {
                return origDecompressFile.call(this, method, data, updateMsg, function (file, fileData) {
                    return fileCbFunc(fix(file), fileData);
                });
            }
            // 无回调场景（核心包 / BIOS 等）：原实现返回 { 文件名: true }，这里重建为 { 文件名: 数据 }
            var collected = {};
            return origDecompressFile.call(this, method, data, updateMsg, function (file, fileData) {
                collected[fix(file)] = fileData;
            }).then(function () { return collected; });
        };
        // 包装 ZIP worker 源码：在解码条目名时增加 GB18030 回退，从根源恢复真实文件名与扩展名
        var origGetWorkerFile = proto.getWorkerFile;
        if (typeof origGetWorkerFile === 'function') {
            proto.getWorkerFile = function (method) {
                var result = origGetWorkerFile.call(this, method);
                if (method !== 'zip') return result;
                return Promise.resolve(result).then(function (blob) {
                    if (!blob || typeof blob.text !== 'function') return blob;
                    return blob.text().then(function (source) {
                        if (source.indexOf(ZIP_WORKER_NAME_CALL) === -1) return blob;
                        var patched = source.replace(ZIP_WORKER_NAME_CALL, 'file:__gmDecodeZipName(e)') + ZIP_WORKER_FILENAME_FIX;
                        return new Blob([patched], { type: 'application/javascript' });
                    });
                });
            };
        }
        proto.__gmNamePatched = true;
        return Original;
    }

    /**
     * 拦截 EJS_COMPRESSION：loader.js 加载完 emulator.min.js（或调试模式 src/compression.js）后
     * 通过 `window.EJS_COMPRESSION = EJS_COMPRESSION` 暴露类，这里在赋值时包装其原型方法。
     */
    function installCompressionHook() {
        if (compressionHookInstalled) return;
        try {
            Object.defineProperty(window, 'EJS_COMPRESSION', {
                configurable: true,
                get: function () { return rawEjsCompression; },
                set: function (cls) { rawEjsCompression = patchCompressionClass(cls); }
            });
            compressionHookInstalled = true;
        } catch (e) {
            console.warn('gamemode-play: 无法拦截解压压缩包', e);
        }
    }

    // ==================== 启动流程 ====================

    function loadRuntime(runtimePath) {
        var old = byId('gmEjsLoaderScript');
        if (old && old.parentNode) old.parentNode.removeChild(old);
        var script = document.createElement('script');
        script.id = 'gmEjsLoaderScript';
        script.src = runtimePath + 'loader.js';
        script.async = true;
        script.onerror = function () {
            showError('RUNTIME_MISSING',
                t('gm_play_runtime_missing_hint', '未找到内置的 EmulatorJS 运行时文件（/emulatorjs/loader.js），请确认程序文件完整。'), {});
        };
        script.onload = function () {
            // EmulatorJS 启动失败时会在容器内显示 .ejs_error_text；此时隐藏自定义加载提示，避免遮挡其错误信息
            stopLoadWatch();
            state.loadWatchTimer = setInterval(function () {
                var errText = document.querySelector('#gmEjsPlayer .ejs_error_text');
                if (errText) {
                    stopLoadWatch();
                    setLoading(false);
                    // 强制运行时核心由 EmulatorJS 从官方 CDN 获取；若仍失败，改为展示本地化错误面板
                    if (state.forcedCore) {
                        state.forcedCore = false;
                        showError('CORE_DOWNLOAD_FAILED', String(errText.textContent || '').trim(), state.launch || {});
                    }
                }
            }, 600);
        };
        document.body.appendChild(script);
    }

    function applyLaunch(data) {
        state.launch = data;
        state.forcedCore = data.coreForced === true;
        var displayMode = data.displayMode === 'window' ? 'window' : 'fullscreen';
        document.body.setAttribute('data-display', displayMode);

        var name = data.gameName || data.romFileName || '';
        var nameEl = byId('gmpGameName');
        if (nameEl) nameEl.textContent = name;
        if (name) document.title = name + ' · Frontend-Killer';

        var platformChip = byId('gmpPlatformChip');
        if (platformChip) {
            var ptext = [data.platformName || '', data.systemName || data.systemKey || ''].filter(Boolean).join(' · ');
            if (ptext) {
                platformChip.textContent = ptext;
                platformChip.style.display = '';
            }
        }
        var coreChip = byId('gmpCoreChip');
        if (coreChip && data.core) {
            coreChip.textContent = fmt(t('gm_play_core_chip', '核心：{0}'), [data.core]);
            coreChip.style.display = '';
        }
        renderWarnings(data.warnings);

        // ---- 注入 EmulatorJS 全局配置（须在加载 loader.js 之前设置） ----
        var runtimePath = data.runtimePath || '/emulatorjs/';
        if (runtimePath.charAt(runtimePath.length - 1) !== '/') {
            runtimePath += '/';
        }

        // 附带 romVersion 查询参数：EmulatorJS 的 ROM 缓存（IndexedDB）仅比较 content-length，
        // 同名同大小 ROM 被替换时会回放旧缓存；带版本后缓存键随文件变更自动失效。
        var romUrl = data.romUrl || '';
        if (romUrl && data.romVersion) {
            romUrl += (romUrl.indexOf('?') >= 0 ? '&' : '?') + 'v=' + encodeURIComponent(data.romVersion);
        }

        window.EJS_player = '#gmEjsPlayer';
        window.EJS_core = data.systemKey;
        window.EJS_gameUrl = romUrl;
        // BIOS：后端按平台设置（自动/手动）解析为单个文件 URL 或多文件 ZIP 流 URL；
        // EmulatorJS 的 EJS_biosUrl 只接受单个 URL，ZIP 会解压写入虚拟文件系统供核心读取。
        window.EJS_biosUrl = (typeof data.biosUrl === 'string' && data.biosUrl) ? data.biosUrl : undefined;
        window.EJS_pathtodata = runtimePath;
        window.EJS_gameName = name || 'game';
        window.EJS_gameID = String(data.gameId != null ? data.gameId : '');

        var opts = {};
        if (data.options && typeof data.options === 'object') {
            Object.keys(data.options).forEach(function (k) {
                opts[k] = data.options[k];
            });
        }
        // 平台设置的生效核心优先于附加选项中的 retroarch_core
        opts.retroarch_core = data.core;
        window.EJS_defaultOptions = opts;

        // PSP（ppsspp）等核心必须启用多线程：仅提供 -thread 核心包，
        // 且 EmulatorJS 在 EJS_threads 未设置时会直接报「Error for site owner」。
        var coreName = String(data.core || '');
        var needsThreads = !!(THREADS_CORES[coreName] || data.systemKey === 'psp');
        if (needsThreads && typeof window.SharedArrayBuffer !== 'function') {
            showError('THREADS_UNSUPPORTED', '', data);
            return;
        }
        window.EJS_threads = needsThreads ? true : undefined;

        window.EJS_startOnLoaded = true;
        window.EJS_language = mapEjsLanguage();
        window.EJS_backgroundColor = '#000000';
        window.EJS_ready = function () {
            // EmulatorJS 实例已创建，继续等待 start 事件隐藏加载提示
        };
        window.EJS_onGameStart = function () {
            stopLoadWatch();
            setLoading(false);
        };

        setLoading(true);
        loadRuntime(runtimePath);
    }

    async function startLaunch(force) {
        var forced = force === true;
        state.forceAttempt = forced;
        hideError();
        setLoading(true);
        clearWarnings();
        stopLoadWatch();
        state.coreLoadFailed = false;
        state.coreLogs = [];
        state.forcedCore = false;

        // 清理上一次尝试的 EmulatorJS 容器与脚本（重试场景）
        var oldScript = byId('gmEjsLoaderScript');
        if (oldScript && oldScript.parentNode) oldScript.parentNode.removeChild(oldScript);
        var player = byId('gmEjsPlayer');
        if (player) {
            player.innerHTML = '';
            player.className = 'gmp-player';
            player.removeAttribute('style');
        }

        try {
            var launchUrl = API + '/games/' + encodeURIComponent(state.gameId) + '/launch' + (forced ? '?force=true' : '');
            var res = await fetch(launchUrl, {
                headers: { 'Accept': 'application/json' }
            });
            var data = null;
            try {
                data = await res.json();
            } catch (e) {
                data = null;
            }
            if (!res.ok || !data || data.success === false) {
                showError((data && data.code) || 'NETWORK_ERROR', (data && data.message) || '', data || {});
                return;
            }
            applyLaunch(data);
        } catch (e) {
            showError('NETWORK_ERROR', (e && e.message) ? e.message : String(e), {});
        }
    }

    // ==================== 交互事件 ====================

    function toggleFullscreen() {
        var target = byId('gmpShell') || document.documentElement;
        if (!document.fullscreenElement) {
            if (target.requestFullscreen) {
                target.requestFullscreen().catch(function () { /* 浏览器拒绝时忽略 */ });
            }
        } else if (document.exitFullscreen) {
            document.exitFullscreen().catch(function () { /* ignore */ });
        }
    }

    function bindEvents() {
        var retry = byId('gmpErrRetry');
        if (retry) retry.addEventListener('click', function () { startLaunch(state.forceAttempt); });

        var forceBtn = byId('gmpErrForce');
        if (forceBtn) forceBtn.addEventListener('click', function () { startLaunch(true); });

        var fullscreen = byId('gmpFullscreenBtn');
        if (fullscreen) fullscreen.addEventListener('click', toggleFullscreen);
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

    async function init() {
        if (typeof SoundEngine !== 'undefined' && SoundEngine.init) {
            try { SoundEngine.init({ sounds: {} }); } catch (e) { /* ignore */ }
        }
        if (typeof ThemeManager !== 'undefined' && ThemeManager.init) {
            try { ThemeManager.init(); } catch (e) { /* ignore */ }
        }
        var savedTheme = null;
        try { savedTheme = localStorage.getItem('theme'); } catch (e) { /* ignore */ }
        var icon = byId('themeIcon');
        if (savedTheme && icon) icon.textContent = savedTheme === 'dark' ? '☀️' : '🌙';

        if (typeof I18n !== 'undefined' && I18n && typeof I18n.init === 'function') {
            try {
                await I18n.init();
            } catch (e) {
                console.warn('gamemode-play: i18n 初始化失败', e);
            }
        }

        bindEvents();
        installCoreLogHook();
        installCompressionHook();

        state.gameId = resolveGameId();
        if (!state.gameId) {
            showError('GAME_NOT_FOUND', '', {});
            return;
        }
        await startLaunch();
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
