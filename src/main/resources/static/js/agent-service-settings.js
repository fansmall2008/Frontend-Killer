/**
 * agent-service-settings.js — 系统设置「游戏服务」tab 渲染与交互
 *
 * 数据来源：/api/agent-admin/*（网页登录 Cookie 鉴权，见 AgentAdminController 与 docs/agent-api-v1.md）
 * 内容：
 *   1. 服务状态：总开关、协议/服务端版本、接口地址（可复制）；
 *   2. 注册新设备：生成 8 位一次性注册码（10 分钟倒计时，明文只显示一次）；
 *   3. 已登记设备：手动添加设备并签发令牌（明文只显示一次）、改名、轮换令牌、吊销；
 *      展示控制通道在线状态、可运行系统与正在运行的游戏；
 *   4. 控制指令：最近下发给设备的控制指令（状态、消息、时间），存在进行中指令时自动轮询刷新。
 *
 * 提示消息复用系统设置页的 showMessage(msg, isSuccess)。
 */
(function (global) {
    'use strict';

    var state = {
        loading: null,
        root: null,
        bound: false,
        overview: null,
        loadError: '',
        busy: false,
        pair: null,        // { code, expiresAt } 本次生成后保留的注册码明文（仅内存）
        reveal: null,      // { token, prefix, label } 一次性令牌明文（仅内存）
        addName: '',       // 手动添加设备输入框内容（重绘时保留）
        editingId: null,   // 正在改名的设备 id
        editingName: '',
        commands: null,            // 最近控制指令列表（null 表示尚未加载）
        commandsError: '',
        polling: false,            // 自动轮询重入保护
        lastCommandsPollAt: 0,
        tickTimer: null
    };

    // ==================== 基础工具 ====================

    function t(key, fallback) {
        try {
            if (global.I18n && typeof global.I18n.t === 'function') {
                return global.I18n.t(key, fallback);
            }
        } catch (e) { /* ignore */ }
        return fallback || key;
    }

    function fmt(template, args) {
        var text = String(template == null ? '' : template);
        for (var i = 0; i < args.length; i++) {
            text = text.split('{' + i + '}').join(String(args[i] == null ? '' : args[i]));
        }
        return text;
    }

    function esc(value) {
        return String(value == null ? '' : value)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function pad2(n) {
        return n < 10 ? '0' + n : String(n);
    }

    function formatClock(ms) {
        var d = new Date(Number(ms));
        if (isNaN(d.getTime())) return '-';
        return pad2(d.getHours()) + ':' + pad2(d.getMinutes()) + ':' + pad2(d.getSeconds());
    }

    function formatDateTime(value) {
        if (!value) return '-';
        var d = value instanceof Date ? value : new Date(value);
        if (isNaN(d.getTime())) return String(value);
        return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate()) + ' ' +
            pad2(d.getHours()) + ':' + pad2(d.getMinutes()) + ':' + pad2(d.getSeconds());
    }

    function formatRemaining(ms) {
        var total = Math.max(0, Math.round(ms / 1000));
        return pad2(Math.floor(total / 60)) + ':' + pad2(total % 60);
    }

    function formatPairCode(code) {
        var raw = String(code || '');
        return raw.length === 8 ? raw.slice(0, 4) + '-' + raw.slice(4) : raw;
    }

    function toast(message, ok) {
        if (!message) return;
        if (typeof global.showMessage === 'function') {
            global.showMessage(message, ok !== false);
            return;
        }
        if (global.console && global.console.log) {
            global.console.log('[agent-service] ' + message);
        }
    }

    function errorText(res, fallback) {
        if (res && res.status === 401) {
            return t('ags_err_unauthorized', '登录已失效，请刷新页面重新登录');
        }
        if (res && !res.status) {
            return t('ags_err_network', '网络或服务器错误');
        }
        if (res && res.data && res.data.message) {
            return String(res.data.message);
        }
        return fallback;
    }

    async function api(method, path, body) {
        var opts = { method: method, headers: {} };
        if (body !== undefined) {
            opts.headers['Content-Type'] = 'application/json';
            opts.body = JSON.stringify(body);
        }
        try {
            var resp = await fetch('/api/agent-admin' + path, opts);
            var data = null;
            try { data = await resp.json(); } catch (e) { data = null; }
            if (resp.ok && data && data.success !== false) {
                return { ok: true, status: resp.status, data: data };
            }
            return { ok: false, status: resp.status, data: data };
        } catch (e) {
            return { ok: false, status: 0, data: null };
        }
    }

    async function ensureTranslations() {
        try {
            var I = global.I18n;
            if (!I || typeof I.t !== 'function') return;
            var tr = I.translations;
            if (tr && typeof tr === 'object' && Object.keys(tr).length > 0) return;
            var lang = typeof I.getCurrentLanguage === 'function' ? I.getCurrentLanguage() : 'zh-CN';
            if (typeof I.loadLanguage === 'function') await I.loadLanguage(lang);
        } catch (e) { /* ignore */ }
    }

    function copyText(text, successMsg) {
        if (!text) return;
        if (global.navigator && global.navigator.clipboard && global.navigator.clipboard.writeText) {
            global.navigator.clipboard.writeText(text).then(function () {
                toast(successMsg || t('ags_copied', '已复制'), true);
            }).catch(function () {
                fallbackCopy(text, successMsg);
            });
            return;
        }
        fallbackCopy(text, successMsg);
    }

    function fallbackCopy(text, successMsg) {
        try {
            var ta = document.createElement('textarea');
            ta.value = text;
            ta.setAttribute('readonly', '');
            ta.style.position = 'fixed';
            ta.style.left = '-9999px';
            document.body.appendChild(ta);
            ta.select();
            var copied = document.execCommand && document.execCommand('copy');
            document.body.removeChild(ta);
            if (copied) {
                toast(successMsg || t('ags_copied', '已复制'), true);
                return;
            }
        } catch (e) { /* ignore */ }
        toast(t('ags_copy_failed', '复制失败，请手动选择文本复制'), false);
    }

    // ==================== 渲染 ====================

    function ensureRoot() {
        if (!state.root || !document.body.contains(state.root)) {
            state.root = document.getElementById('agentServiceRoot');
        }
        return state.root;
    }

    function ensureBound(root) {
        if (state.bound || !root) return;
        state.bound = true;
        root.addEventListener('click', onClick);
        root.addEventListener('change', onChange);
        root.addEventListener('input', onInput);
        root.addEventListener('keydown', onKeydown);
    }

    function metaItem(label, value) {
        return '<div class="ags-meta-item">' +
            '<span class="ags-k">' + esc(label) + '</span>' +
            '<span class="ags-v">' + esc(value == null || value === '' ? '-' : value) + '</span>' +
        '</div>';
    }

    function deviceMeta(label, value) {
        if (value === null || value === undefined || value === '') return '';
        return '<span><span class="ags-mk">' + esc(label) + '</span>' + esc(value) + '</span>';
    }

    function serviceCardHtml() {
        var o = state.overview || {};
        var enabled = !!o.enabled;
        var origin = global.location && global.location.origin ? global.location.origin : '';
        return '<div class="ags-card">' +
            '<div class="ags-card-head">' +
                '<div class="ags-card-head-main">' +
                    '<div class="ags-card-title">' + esc(t('ags_service_title', '服务状态')) + '</div>' +
                    '<div class="ags-card-desc">' + esc(t('ags_service_desc', '关闭后，所有 Agent 接口（注册、游戏库、文件下载等）均不可用；已签发的令牌会保留，重新开启后恢复。')) + '</div>' +
                '</div>' +
                '<button type="button" class="ags-btn ags-btn-sm ags-btn-ghost" data-ags-action="refresh">' + esc(t('ags_refresh', '刷新')) + '</button>' +
            '</div>' +
            '<div class="ags-row">' +
                '<label class="ags-switch">' +
                    '<input type="checkbox" id="agsEnabledToggle"' + (enabled ? ' checked' : '') + '>' +
                    '<span>' + esc(t('ags_enabled_label', '启用游戏服务')) + '</span>' +
                '</label>' +
                '<span class="ags-chip ' + (enabled ? 'ags-chip-ok' : 'ags-chip-muted') + '">' +
                    esc(enabled ? t('ags_enabled_on', '已开启') : t('ags_enabled_off', '已关闭')) +
                '</span>' +
            '</div>' +
            '<div class="ags-meta-grid">' +
                metaItem(t('ags_protocol_label', '协议版本'), o.protocol || 'v1') +
                metaItem(t('ags_server_version_label', '服务端版本'), o.serverVersion || '-') +
                '<div class="ags-meta-item ags-meta-wide">' +
                    '<span class="ags-k">' + esc(t('ags_endpoint_label', '接口地址')) + '</span>' +
                    '<div class="ags-row">' +
                        '<code class="ags-code">' + esc(origin + '/api/agent/v1') + '</code>' +
                        '<button type="button" class="ags-btn ags-btn-sm" data-ags-action="copy-url">' + esc(t('ags_copy', '复制')) + '</button>' +
                    '</div>' +
                '</div>' +
            '</div>' +
        '</div>';
    }

    function pairCardHtml(now) {
        var pair = state.pair && state.pair.expiresAt > now ? state.pair : null;
        if (state.pair && !pair) state.pair = null;
        var active = state.overview && state.overview.pairCode ? state.overview.pairCode : null;
        if (active && !(Number(active.expiresAt) > now)) active = null;

        var body;
        if (pair) {
            body = '<div class="ags-pair-box">' +
                '<div class="ags-k">' + esc(t('ags_pair_code_label', '本次注册码')) + '</div>' +
                '<div class="ags-pair-code-row">' +
                    '<span class="ags-pair-code" id="agsPairCode">' + esc(formatPairCode(pair.code)) + '</span>' +
                    '<button type="button" class="ags-btn ags-btn-sm" data-ags-action="copy-pair">' + esc(t('ags_copy', '复制')) + '</button>' +
                '</div>' +
                '<div class="ags-pair-meta">' +
                    esc(fmt(t('ags_pair_valid_until', '有效期至 {0}'), [formatClock(pair.expiresAt)])) +
                    ' · ' + esc(t('ags_pair_remaining_label', '剩余')) +
                    ' <span class="ags-pair-remaining" data-ags-deadline="' + pair.expiresAt + '">' +
                    esc(formatRemaining(pair.expiresAt - now)) + '</span>' +
                '</div>' +
                '<div class="ags-hint">' + esc(t('ags_pair_code_once', '明文仅在此处显示一次，请立即填入 Agent 客户端')) + '</div>' +
            '</div>';
        } else if (active) {
            var deadline = Number(active.expiresAt);
            body = '<div class="ags-note">' +
                esc(t('ags_pair_active_hint', '已存在有效注册码（明文仅在生成时显示一次）。有效期至')) + ' ' +
                esc(formatClock(deadline)) +
                ' · ' + esc(t('ags_pair_remaining_label', '剩余')) +
                ' <span class="ags-pair-remaining" data-ags-deadline="' + deadline + '">' +
                esc(formatRemaining(deadline - now)) + '</span>' +
            '</div>';
        } else {
            body = '<div class="ags-note">' + esc(t('ags_pair_none', '当前没有生效中的注册码')) + '</div>';
        }

        var btnLabel = (pair || active)
            ? t('ags_pair_regenerate', '重新生成注册码')
            : t('ags_pair_generate', '生成注册码');

        return '<div class="ags-card">' +
            '<div class="ags-card-head"><div class="ags-card-head-main">' +
                '<div class="ags-card-title">' + esc(t('ags_pair_title', '注册新设备')) + '</div>' +
                '<div class="ags-card-desc">' + esc(t('ags_pair_desc', '生成 8 位一次性注册码，在 Agent 客户端中填入即可完成注册。有效期 10 分钟、仅可使用一次，重新生成会立即作废旧码。')) + '</div>' +
            '</div></div>' +
            body +
            '<div class="ags-row">' +
                '<button type="button" class="ags-btn ags-btn-primary" data-ags-action="pair">' + esc(btnLabel) + '</button>' +
            '</div>' +
        '</div>';
    }

    function revealBoxHtml() {
        var r = state.reveal || {};
        return '<div class="ags-reveal">' +
            '<div class="ags-reveal-head">' +
                '<span class="ags-reveal-title">' +
                    esc(t('ags_token_reveal_title', '新令牌（仅显示一次）')) +
                    (r.label ? ' · ' + esc(r.label) : '') +
                '</span>' +
                '<button type="button" class="ags-btn ags-btn-sm" data-ags-action="copy-token">' + esc(t('ags_copy', '复制')) + '</button>' +
                '<button type="button" class="ags-btn ags-btn-sm ags-btn-ghost" data-ags-action="dismiss-token">' + esc(t('ags_token_reveal_dismiss', '我已保存')) + '</button>' +
            '</div>' +
            '<code class="ags-token">' + esc(r.token || '') + '</code>' +
            '<div class="ags-hint">' + esc(t('ags_token_reveal_hint', '请立即复制并妥善保存；关闭页面后将无法再次查看。')) + '</div>' +
        '</div>';
    }

    function tokenStatusLabel(status) {
        if (status === 'ACTIVE') return t('ags_token_status_ACTIVE', '有效');
        if (status === 'ROTATED') return t('ags_token_status_ROTATED', '已轮换');
        if (status === 'REVOKED') return t('ags_token_status_REVOKED', '已吊销');
        return '';
    }

    function tokenStatusChipClass(status) {
        if (status === 'ACTIVE') return 'ags-chip-accent';
        if (status === 'ROTATED') return 'ags-chip-warn';
        if (status === 'REVOKED') return 'ags-chip-danger';
        return 'ags-chip-muted';
    }

    function deviceChips(d) {
        var active = d.status === 'ACTIVE';
        var html = '';
        if (active) {
            html += d.online
                ? '<span class="ags-chip ags-chip-ok">' + esc(t('ags_device_online', '在线')) + '</span>'
                : '<span class="ags-chip ags-chip-muted">' + esc(t('ags_device_offline', '离线')) + '</span>';
            html += d.controlOnline
                ? '<span class="ags-chip ags-chip-accent">' + esc(t('ags_device_control_online', '控制通道在线')) + '</span>'
                : '<span class="ags-chip ags-chip-muted">' + esc(t('ags_device_control_offline', '控制通道离线')) + '</span>';
        } else {
            html += '<span class="ags-chip ags-chip-danger">' + esc(t('ags_device_status_revoked', '已吊销')) + '</span>';
        }
        var tokenLabel = tokenStatusLabel(d.tokenStatus);
        if (tokenLabel) {
            html += '<span class="ags-chip ' + tokenStatusChipClass(d.tokenStatus) + '">' +
                esc(fmt(t('ags_token_status_fmt', '令牌：{0}'), [tokenLabel])) + '</span>';
        }
        return html;
    }

    function deviceRowHtml(d) {
        var revoked = d.status !== 'ACTIVE';
        var editing = state.editingId != null && String(state.editingId) === String(d.id);
        var nameHtml;
        if (editing) {
            nameHtml = '<input type="text" class="ags-input ags-input-inline" data-ags-edit-input maxlength="128" autocomplete="off" spellcheck="false" value="' + esc(state.editingName) + '">' +
                '<button type="button" class="ags-btn ags-btn-sm ags-btn-primary" data-ags-action="rename-save" data-device-id="' + esc(d.id) + '">' + esc(t('ags_device_rename_save', '保存')) + '</button>' +
                '<button type="button" class="ags-btn ags-btn-sm ags-btn-ghost" data-ags-action="rename-cancel">' + esc(t('ags_device_rename_cancel', '取消')) + '</button>';
        } else {
            nameHtml = '<span>' + esc(d.name || ('#' + d.id)) + '</span>' + deviceChips(d);
        }

        var actions = '';
        if (!revoked) {
            actions = '<div class="ags-device-actions">' +
                (editing ? '' : '<button type="button" class="ags-btn ags-btn-sm" data-ags-action="rename" data-device-id="' + esc(d.id) + '">' + esc(t('ags_device_rename', '改名')) + '</button>') +
                '<button type="button" class="ags-btn ags-btn-sm" data-ags-action="rotate" data-device-id="' + esc(d.id) + '">' + esc(t('ags_device_rotate', '轮换令牌')) + '</button>' +
                '<button type="button" class="ags-btn ags-btn-sm ags-btn-danger" data-ags-action="revoke" data-device-id="' + esc(d.id) + '">' + esc(t('ags_device_revoke', '吊销')) + '</button>' +
            '</div>';
        }

        var osText = [d.os, d.arch].filter(function (v) { return !!v; }).join(' / ');
        var meta = '';
        meta += deviceMeta(t('ags_device_uid', '设备标识'), d.deviceUid);
        meta += deviceMeta(t('ags_device_host', '主机名'), d.hostname);
        meta += deviceMeta(t('ags_device_os', '系统'), osText);
        meta += deviceMeta(t('ags_device_agent_version', 'Agent 版本'), d.agentVersion);
        if (Array.isArray(d.playableSystems)) {
            meta += deviceMeta(t('ags_device_playable_systems', '可运行系统'),
                d.playableSystems.length ? d.playableSystems.join(', ') : t('ags_device_playable_none', '无'));
        } else {
            meta += deviceMeta(t('ags_device_playable_systems', '可运行系统'), t('ags_device_playable_unknown', '尚未上报'));
        }
        if (d.runningGameId != null) {
            meta += deviceMeta(t('ags_device_running_game', '正在运行游戏'), '#' + d.runningGameId);
        }
        meta += deviceMeta(t('ags_device_last_ip', '最近 IP'), d.lastIp);
        meta += deviceMeta(t('ags_device_last_seen', '最近活动'), d.lastSeenAt ? formatDateTime(d.lastSeenAt) : t('ags_never', '从未'));
        meta += deviceMeta(t('ags_device_created', '登记时间'), d.createdAt ? formatDateTime(d.createdAt) : '');
        meta += deviceMeta(t('ags_token_prefix_label', '令牌前缀'), d.tokenPrefix);
        meta += deviceMeta(t('ags_token_created_label', '令牌签发时间'), d.tokenCreatedAt ? formatDateTime(d.tokenCreatedAt) : '');
        meta += deviceMeta(t('ags_token_last_used', '令牌最近使用'), d.tokenLastUsedAt ? formatDateTime(d.tokenLastUsedAt) : t('ags_never', '从未'));

        return '<div class="ags-device' + (revoked ? ' ags-device-revoked' : '') + '" data-device-id="' + esc(d.id) + '">' +
            '<div class="ags-device-head">' +
                '<div class="ags-device-name">' + nameHtml + '</div>' +
                actions +
            '</div>' +
            (meta ? '<div class="ags-device-meta">' + meta + '</div>' : '') +
        '</div>';
    }

    function devicesCardHtml() {
        var devices = state.overview && Array.isArray(state.overview.devices) ? state.overview.devices : [];
        var listHtml = devices.length
            ? devices.map(deviceRowHtml).join('')
            : '<div class="ags-empty">' + esc(t('ags_devices_empty', '还没有登记任何设备')) + '</div>';
        return '<div class="ags-card">' +
            '<div class="ags-card-head"><div class="ags-card-head-main">' +
                '<div class="ags-card-title">' + esc(t('ags_devices_title', '已登记设备')) + '</div>' +
                '<div class="ags-card-desc">' + esc(t('ags_devices_desc', '每台设备拥有独立令牌，可单独改名、轮换令牌或吊销；轮换与吊销后旧令牌立即失效。')) + '</div>' +
            '</div></div>' +
            (state.reveal ? revealBoxHtml() : '') +
            '<div class="ags-sub">' + esc(t('ags_device_add_title', '手动添加设备')) + '</div>' +
            '<div class="ags-hint">' + esc(t('ags_device_add_desc', '不经注册码直接登记设备并签发令牌（适合离线登记或测试），令牌明文只显示一次。')) + '</div>' +
            '<div class="ags-row">' +
                '<input type="text" class="ags-input" id="agsAddName" maxlength="128" autocomplete="off" spellcheck="false" placeholder="' +
                    esc(t('ags_device_name_placeholder', '设备名称（如：客厅主机）')) + '" value="' + esc(state.addName) + '">' +
                '<button type="button" class="ags-btn" data-ags-action="add-device">' + esc(t('ags_device_add_btn', '添加并签发令牌')) + '</button>' +
            '</div>' +
            '<div class="ags-device-list">' + listHtml + '</div>' +
        '</div>';
    }

    function commandStatusLabel(status) {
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
        return t('ags_cmd_status_' + status, fb[status] || status || '');
    }

    function commandStatusChipClass(status) {
        if (status === 'RUNNING' || status === 'COMPLETED') return 'ags-chip-ok';
        if (status === 'FAILED') return 'ags-chip-danger';
        if (status === 'REJECTED') return 'ags-chip-warn';
        if (status === 'SENT' || status === 'ACCEPTED') return 'ags-chip-accent';
        return 'ags-chip-muted';
    }

    function commandRowHtml(c) {
        var status = c.status || '';
        var title = c.gameName || (c.gameId != null ? '#' + c.gameId : '-');
        var meta = '';
        meta += deviceMeta(t('ags_cmd_device', '设备'), c.deviceName || (c.deviceId != null ? '#' + c.deviceId : ''));
        meta += deviceMeta(t('ags_cmd_type', '指令'), t('ags_cmd_type_' + (c.type || ''), c.type || '-'));
        meta += deviceMeta(t('ags_cmd_version', '版本'), c.version);
        meta += deviceMeta(t('ags_cmd_issued', '下发时间'), c.issuedAt ? formatDateTime(c.issuedAt) : '');
        meta += deviceMeta(t('ags_cmd_updated', '更新时间'), c.updatedAt ? formatDateTime(c.updatedAt) : '');
        return '<div class="ags-device ags-command" data-command-id="' + esc(c.id) + '">' +
            '<div class="ags-device-head">' +
                '<div class="ags-device-name">' +
                    '<span>' + esc(title) + '</span>' +
                    '<span class="ags-chip ' + commandStatusChipClass(status) + '">' + esc(commandStatusLabel(status)) + '</span>' +
                '</div>' +
                '<code class="ags-code">' + esc(c.id || '') + '</code>' +
            '</div>' +
            (c.message ? '<div class="ags-hint">' + esc(c.message) + '</div>' : '') +
            (meta ? '<div class="ags-device-meta">' + meta + '</div>' : '') +
        '</div>';
    }

    function commandsCardHtml() {
        var list = Array.isArray(state.commands) ? state.commands : [];
        var body;
        if (state.commandsError) {
            body = '<div class="ags-empty">' +
                esc(fmt(t('ags_cmd_load_failed', '读取控制指令失败：{0}'), [state.commandsError])) + '</div>';
        } else if (state.commands === null) {
            body = '<div class="ags-empty">' + esc(t('ags_loading', '正在加载…')) + '</div>';
        } else if (!list.length) {
            body = '<div class="ags-empty">' +
                esc(t('ags_cmd_empty', '还没有控制指令。可在游戏模式的游戏卡片上选择「在设备上运行」。')) + '</div>';
        } else {
            body = list.map(commandRowHtml).join('');
        }
        return '<div class="ags-card">' +
            '<div class="ags-card-head">' +
                '<div class="ags-card-head-main">' +
                    '<div class="ags-card-title">' + esc(t('ags_cmd_title', '控制指令')) + '</div>' +
                    '<div class="ags-card-desc">' + esc(t('ags_cmd_desc', '最近下发给设备的控制指令（默认最多 50 条，倒序显示）。设备通过控制通道接收指令并回传执行状态，指令 30 秒内未送达即过期。')) + '</div>' +
                '</div>' +
                '<button type="button" class="ags-btn ags-btn-sm ags-btn-ghost" data-ags-action="refresh">' + esc(t('ags_refresh', '刷新')) + '</button>' +
            '</div>' +
            '<div class="ags-device-list ags-command-list">' + body + '</div>' +
        '</div>';
    }

    function render() {
        var root = ensureRoot();
        if (!root) return;
        ensureBound(root);
        if (!state.overview) {
            var text = state.loadError || t('ags_loading', '正在加载…');
            root.innerHTML = '<div class="ags-empty">' + esc(text) + '</div>';
            return;
        }
        var now = Date.now();
        root.innerHTML = serviceCardHtml() + pairCardHtml(now) + devicesCardHtml() + commandsCardHtml();
        startTicker();
    }

    // ==================== 控制指令自动轮询 ====================

    function hasActiveCommands() {
        var list = Array.isArray(state.commands) ? state.commands : [];
        for (var i = 0; i < list.length; i++) {
            var s = list[i] && list[i].status;
            if (s === 'PENDING' || s === 'SENT' || s === 'ACCEPTED' || s === 'RUNNING') return true;
        }
        return false;
    }

    function isUserTyping(root) {
        var el = document.activeElement;
        if (!el || !root || !root.contains(el)) return false;
        var tag = el.tagName;
        return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT';
    }

    async function maybeAutoPollCommands(root) {
        if (state.polling || state.busy || state.loading) return;
        if (state.editingId != null) return;
        if (document.hidden) return;
        if (!state.overview || !hasActiveCommands()) return;
        if (isUserTyping(root)) return;
        var now = Date.now();
        if (now - state.lastCommandsPollAt < 3000) return;
        state.polling = true;
        state.lastCommandsPollAt = now;
        try {
            var results = await Promise.all([
                api('GET', '/overview'),
                api('GET', '/commands?limit=20')
            ]);
            var overviewRes = results[0];
            var cmdRes = results[1];
            if (overviewRes.ok) {
                state.overview = overviewRes.data || {};
                syncPairState();
            }
            if (cmdRes.ok) {
                state.commands = Array.isArray(cmdRes.data && cmdRes.data.commands) ? cmdRes.data.commands : [];
                state.commandsError = '';
            }
            render();
        } finally {
            state.polling = false;
        }
    }

    // ==================== 倒计时 ====================

    function startTicker() {
        if (state.tickTimer) return;
        state.tickTimer = global.setInterval(tick, 1000);
    }

    function tick() {
        var root = ensureRoot();
        if (!root) return;
        maybeAutoPollCommands(root);
        var nodes = root.querySelectorAll('[data-ags-deadline]');
        if (!nodes.length) return;
        var now = Date.now();
        var expired = false;
        for (var i = 0; i < nodes.length; i++) {
            var el = nodes[i];
            var deadline = Number(el.getAttribute('data-ags-deadline'));
            if (deadline <= now) {
                expired = true;
            } else {
                el.textContent = formatRemaining(deadline - now);
            }
        }
        if (!expired) return;
        var hadPair = !!state.pair;
        if (state.pair && state.pair.expiresAt <= now) state.pair = null;
        if (state.overview && state.overview.pairCode && !(Number(state.overview.pairCode.expiresAt) > now)) {
            state.overview.pairCode = null;
        }
        render();
        if (hadPair) toast(t('ags_pair_expired', '注册码已过期'), false);
    }

    // ==================== 数据加载 ====================

    function syncPairState() {
        if (!state.overview || !state.pair) return;
        var active = state.overview.pairCode;
        if (!active || Number(active.expiresAt) !== state.pair.expiresAt) {
            state.pair = null;
        }
    }

    async function reload() {
        var results = await Promise.all([
            api('GET', '/overview'),
            api('GET', '/commands?limit=20')
        ]);
        var res = results[0];
        var cmdRes = results[1];
        state.lastCommandsPollAt = Date.now();
        if (cmdRes.ok) {
            state.commands = Array.isArray(cmdRes.data && cmdRes.data.commands) ? cmdRes.data.commands : [];
            state.commandsError = '';
        } else {
            state.commandsError = errorText(cmdRes, t('ags_err_network', '网络或服务器错误'));
        }
        if (!res.ok) {
            var msg = errorText(res, t('ags_toast_load_failed', '读取游戏服务信息失败'));
            if (!state.overview) {
                state.loadError = msg;
                render();
            }
            toast(msg, false);
            return false;
        }
        state.loadError = '';
        state.overview = res.data || {};
        syncPairState();
        render();
        return true;
    }

    function ensureLoaded() {
        var root = ensureRoot();
        if (!root) return Promise.resolve();
        if (state.loading) return state.loading;
        if (!state.overview) {
            root.innerHTML = '<div class="ags-empty">' + esc(t('ags_loading', '正在加载…')) + '</div>';
        }
        state.loading = (async function () {
            try {
                await ensureTranslations();
                await reload();
            } finally {
                state.loading = null;
            }
        })();
        return state.loading;
    }

    function findDevice(id) {
        var list = state.overview && Array.isArray(state.overview.devices) ? state.overview.devices : [];
        for (var i = 0; i < list.length; i++) {
            if (String(list[i].id) === String(id)) return list[i];
        }
        return null;
    }

    // ==================== 操作 ====================

    async function toggleService(enabled) {
        if (state.busy) {
            render();
            return;
        }
        state.busy = true;
        var res = await api('PUT', '/settings', { enabled: enabled });
        state.busy = false;
        if (!res.ok) {
            toast(errorText(res, t('ags_toast_op_failed', '操作失败')), false);
            render();
            return;
        }
        toast(enabled
            ? t('ags_toast_enabled', '游戏服务已开启')
            : t('ags_toast_disabled', '游戏服务已关闭'), true);
        await reload();
    }

    async function createPairCode() {
        if (state.busy) return;
        state.busy = true;
        var res = await api('POST', '/pair-codes');
        state.busy = false;
        if (!res.ok) {
            toast(errorText(res, t('ags_pair_toast_failed', '生成注册码失败')), false);
            return;
        }
        var data = res.data || {};
        if (data.code) {
            state.pair = {
                code: String(data.code),
                expiresAt: Number(data.expiresAt) || (Date.now() + 600000)
            };
        }
        toast(t('ags_pair_toast_created', '已生成新的注册码'), true);
        await reload();
    }

    async function addDevice() {
        if (state.busy) return;
        var name = String(state.addName || '').trim();
        if (!name) {
            toast(t('ags_device_name_required', '请输入设备名称'), false);
            var input = document.getElementById('agsAddName');
            if (input) {
                try { input.focus(); } catch (e) { /* ignore */ }
            }
            return;
        }
        state.busy = true;
        var res = await api('POST', '/devices', { name: name });
        state.busy = false;
        if (!res.ok) {
            toast(errorText(res, t('ags_device_add_failed', '添加设备失败')), false);
            return;
        }
        var data = res.data || {};
        state.reveal = { token: data.token || '', prefix: data.prefix || '', label: name };
        state.addName = '';
        toast(t('ags_device_add_toast', '设备已添加，请立即保存令牌'), true);
        await reload();
        scrollRevealIntoView();
    }

    async function rotateDevice(deviceId) {
        if (state.busy) return;
        var device = findDevice(deviceId);
        if (!global.confirm(t('ags_device_rotate_confirm', '确定轮换该设备的令牌吗？旧令牌将立即失效，Agent 端需改用新令牌。'))) return;
        state.busy = true;
        var res = await api('POST', '/devices/' + encodeURIComponent(deviceId) + '/rotate-token');
        state.busy = false;
        if (!res.ok) {
            toast(errorText(res, t('ags_device_rotate_failed', '轮换令牌失败')), false);
            return;
        }
        var data = res.data || {};
        state.reveal = { token: data.token || '', prefix: data.prefix || '', label: device ? (device.name || '') : '' };
        toast(t('ags_device_rotated', '令牌已轮换，请立即保存新令牌'), true);
        await reload();
        scrollRevealIntoView();
    }

    async function revokeDevice(deviceId) {
        if (state.busy) return;
        if (!global.confirm(t('ags_device_revoke_confirm', '确定吊销该设备吗？其令牌将立即失效，且无法恢复。'))) return;
        state.busy = true;
        var res = await api('POST', '/devices/' + encodeURIComponent(deviceId) + '/revoke');
        state.busy = false;
        if (!res.ok) {
            toast(errorText(res, t('ags_device_revoke_failed', '吊销设备失败')), false);
            return;
        }
        if (state.editingId != null && String(state.editingId) === String(deviceId)) {
            state.editingId = null;
            state.editingName = '';
        }
        toast(t('ags_device_revoked', '设备已吊销'), true);
        await reload();
    }

    function scrollRevealIntoView() {
        try {
            var root = ensureRoot();
            var box = root ? root.querySelector('.ags-reveal') : null;
            if (box && box.scrollIntoView) box.scrollIntoView({ block: 'nearest' });
        } catch (e) { /* ignore */ }
    }

    function startRename(deviceId) {
        var device = findDevice(deviceId);
        if (!device) return;
        state.editingId = device.id;
        state.editingName = device.name || '';
        render();
        try {
            var root = ensureRoot();
            var input = root ? root.querySelector('[data-ags-edit-input]') : null;
            if (input) {
                input.focus();
                input.select();
            }
        } catch (e) { /* ignore */ }
    }

    async function saveRename(deviceIdArg) {
        var id = deviceIdArg != null ? deviceIdArg : state.editingId;
        if (id == null || state.busy) return;
        var name = String(state.editingName || '').trim();
        if (!name) {
            toast(t('ags_device_name_required', '请输入设备名称'), false);
            return;
        }
        state.busy = true;
        var res = await api('POST', '/devices/' + encodeURIComponent(id) + '/rename', { name: name });
        state.busy = false;
        if (!res.ok) {
            toast(errorText(res, t('ags_device_rename_failed', '改名失败')), false);
            return;
        }
        state.editingId = null;
        state.editingName = '';
        toast(t('ags_device_renamed', '设备已改名'), true);
        await reload();
    }

    function cancelRename() {
        state.editingId = null;
        state.editingName = '';
        render();
    }

    // ==================== 事件 ====================

    function onClick(e) {
        var target = e.target && e.target.closest ? e.target.closest('[data-ags-action]') : null;
        if (!target) return;
        var action = target.getAttribute('data-ags-action');
        var deviceId = target.getAttribute('data-device-id');
        if (action === 'refresh') {
            reload();
        } else if (action === 'pair') {
            createPairCode();
        } else if (action === 'copy-url') {
            var origin = global.location && global.location.origin ? global.location.origin : '';
            copyText(origin + '/api/agent/v1', t('ags_copied', '已复制'));
        } else if (action === 'copy-pair') {
            copyText(state.pair ? state.pair.code : '', t('ags_copied_pair', '注册码已复制'));
        } else if (action === 'copy-token') {
            copyText(state.reveal ? state.reveal.token : '', t('ags_copied', '已复制'));
        } else if (action === 'dismiss-token') {
            state.reveal = null;
            render();
        } else if (action === 'add-device') {
            addDevice();
        } else if (action === 'rename') {
            startRename(deviceId);
        } else if (action === 'rename-save') {
            saveRename(deviceId);
        } else if (action === 'rename-cancel') {
            cancelRename();
        } else if (action === 'rotate') {
            rotateDevice(deviceId);
        } else if (action === 'revoke') {
            revokeDevice(deviceId);
        }
    }

    function onChange(e) {
        var el = e.target;
        if (el && el.id === 'agsEnabledToggle') {
            toggleService(!!el.checked);
        }
    }

    function onInput(e) {
        var el = e.target;
        if (!el) return;
        if (el.id === 'agsAddName') {
            state.addName = el.value || '';
        } else if (el.hasAttribute && el.hasAttribute('data-ags-edit-input')) {
            state.editingName = el.value || '';
        }
    }

    function onKeydown(e) {
        var el = e.target;
        if (!el) return;
        if (el.id === 'agsAddName' && e.key === 'Enter') {
            e.preventDefault();
            addDevice();
            return;
        }
        if (el.hasAttribute && el.hasAttribute('data-ags-edit-input')) {
            if (e.key === 'Enter') {
                e.preventDefault();
                saveRename();
            } else if (e.key === 'Escape') {
                e.preventDefault();
                cancelRename();
            }
        }
    }

    function init() {
        ensureRoot();
    }

    global.AgentServiceSettings = {
        init: init,
        ensureLoaded: ensureLoaded,
        reload: reload
    };

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})(window);
