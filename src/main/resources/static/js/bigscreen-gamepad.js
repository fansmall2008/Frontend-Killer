/**
 * bigscreen-gamepad.js — 大屏幕模式菜单层手柄输入
 *
 * 职责：轮询 Gamepad API，把物理手柄输入翻译成 BSNav 的 move/activate/back 语义，
 *       与键盘、鼠标共用同一个焦点状态机（bigscreen-nav.js）。
 *
 * 范围（v1）：只支持两类固定映射，不做按键学习/自定义（留 v2）：
 *   - XInput：mapping === "standard"（Xbox 手柄 / 多数掌机内置）
 *   - DInput：mapping === ""（多数街机摇杆），按 DirectInput 事实标准约定解码
 *
 * 关键点：
 *   - 用 requestAnimationFrame 轮询（菜单层），非 EJS 的 10ms setTimeout。
 *   - 浏览器安全限制：手柄必须先按任意键才会出现在 getGamepads()，UI 需引导。
 *   - 边缘触发（按下→触发一次）+ 方向 repeat 防抖（按住连发有间隔），避免抖动/连发。
 *   - 摇杆死区 ~0.3。
 */
(function (global) {
    'use strict';

    // ---------- XInput（standard mapping）按钮索引 ----------
    var STD = {
        A: 0,          // 确认
        B: 1,          // 返回
        X: 2,
        Y: 3,
        LB: 4,
        RB: 5,
        LT: 6,
        RT: 7,
        SELECT: 8,     // Back / View
        START: 9,      // Menu
        DPAD_UP: 12,
        DPAD_DOWN: 13,
        DPAD_LEFT: 14,
        DPAD_RIGHT: 15
    };

    // ---------- DInput（无标准映射）事实标准约定 ----------
    // 动作键 0-3；DPad 走轴 9（POV hat）或按钮 12-15；Start 常为 9 或 11；Select 常为 8 或 10。
    var DIN = {
        BTN0: 0,       // 动作键1（多数摇杆为“攻击/确认”）→ 确认
        BTN1: 1,       // 动作键2 → 返回
        BTN2: 2,
        BTN3: 3,
        SELECT_A: 8,
        START_A: 9,
        SELECT_B: 10,
        START_B: 11,
        DPAD_UP: 12,
        DPAD_DOWN: 13,
        DPAD_LEFT: 14,
        DPAD_RIGHT: 15,
        POV_AXIS: 9,   // hat switch 轴
        AXIS_X: 0,
        AXIS_Y: 1
    };

    var DEADZONE = 0.3;         // 摇杆死区
    var REPEAT_DELAY = 420;     // 首次触发后，按住到开始连发的延迟（ms）
    var REPEAT_INTERVAL = 140;  // 连发间隔（ms）

    var BSGamepad = {
        _raf: null,
        _running: false,
        _prevButtons: {},   // 上一帧按钮按下状态（按 "padIdx:btn" 记录）
        _dirState: {},      // 方向 repeat 状态：{ dir: { since, lastFire } }
        _connected: false,  // 是否已识别到手柄
        _onStatus: null,    // 连接状态回调（供 UI 显示“按任意键连接手柄”）

        /* ---------- 启动轮询 ---------- */
        init: function (opts) {
            opts = opts || {};
            this._onStatus = opts.onStatus || null;
            if (!global.navigator || !global.navigator.getGamepads) {
                this._emitStatus(false, null);
                return;
            }
            global.addEventListener('gamepadconnected', this._onConnect.bind(this), false);
            global.addEventListener('gamepaddisconnected', this._onDisconnect.bind(this), false);
            this._running = true;
            this._tick();
        },

        stop: function () {
            this._running = false;
            if (this._raf) global.cancelAnimationFrame(this._raf);
            this._raf = null;
        },

        _onConnect: function () {
            this._emitStatus(true, this._activePad());
        },
        _onDisconnect: function () {
            this._emitStatus(!!this._activePad(), this._activePad());
        },
        _emitStatus: function (connected, pad) {
            this._connected = connected;
            if (this._onStatus) {
                try {
                    this._onStatus({
                        connected: !!connected,
                        id: pad ? pad.id : null,
                        mapping: pad ? pad.mapping : null
                    });
                } catch (e) { /* ignore */ }
            }
        },

        /* ---------- 选取第一个有输入的手柄 ---------- */
        _pads: function () {
            var list = global.navigator.getGamepads ? global.navigator.getGamepads() : [];
            var out = [];
            for (var i = 0; i < list.length; i++) { if (list[i]) out.push(list[i]); }
            return out;
        },
        _activePad: function () {
            var pads = this._pads();
            return pads.length ? pads[0] : null;
        },

        /* ---------- 主循环 ---------- */
        _tick: function () {
            if (!this._running) return;
            var pad = this._activePad();
            if (pad) {
                if (!this._connected) this._emitStatus(true, pad);
                this._process(pad);
            } else {
                if (this._connected) this._emitStatus(false, null);
            }
            this._raf = global.requestAnimationFrame(this._tick.bind(this));
        },

        /* ---------- 解析一只手柄的输入 ---------- */
        _process: function (pad) {
            var buttons = pad.buttons || [];
            var axes = pad.axes || [];
            var isStd = pad.mapping === 'standard';
            var pressed = this._readButtons(pad, buttons, axes, isStd);

            // 方向（含摇杆）→ 边缘触发 + repeat 防抖
            this._handleDirections(pressed, pad.index || 0);

            // 确认 / 返回 / 菜单 → 边缘触发（按下触发一次，需释放再触发）
            this._edge(pad.index || 0, 'confirm', pressed.confirm, function () { BSNav.activate(); });
            this._edge(pad.index || 0, 'back', pressed.back, function () { BSNav.back(); });
            this._edge(pad.index || 0, 'menu', pressed.menu, function () {
                global.document.dispatchEvent(new CustomEvent('bs:menu'));
            });
        },

        /* ---------- 读取按钮/摇杆 → 语义 pressed 集合 ---------- */
        _readButtons: function (pad, buttons, axes, isStd) {
            var p = { up: false, down: false, left: false, right: false, confirm: false, back: false, menu: false };

            var btn = function (i) {
                if (i == null || i < 0 || i >= buttons.length) return false;
                var b = buttons[i];
                return (typeof b === 'object') ? !!b.pressed : !!b;
            };

            if (isStd) {
                p.up = btn(STD.DPAD_UP);
                p.down = btn(STD.DPAD_DOWN);
                p.left = btn(STD.DPAD_LEFT);
                p.right = btn(STD.DPAD_RIGHT);
                p.confirm = btn(STD.A);
                p.back = btn(STD.B);
                p.menu = btn(STD.START);
            } else {
                // DInput：DPad 优先按钮 12-15，其次 POV hat 轴 9
                p.up = btn(DIN.DPAD_UP);
                p.down = btn(DIN.DPAD_DOWN);
                p.left = btn(DIN.DPAD_LEFT);
                p.right = btn(DIN.DPAD_RIGHT);
                if (!p.up && !p.down && !p.left && !p.right && axes.length > DIN.POV_AXIS) {
                    var hat = this._decodePov(axes[DIN.POV_AXIS]);
                    p.up = hat.up; p.down = hat.down; p.left = hat.left; p.right = hat.right;
                }
                p.confirm = btn(DIN.BTN0);
                p.back = btn(DIN.BTN1);
                // Start 在不同摇杆上可能是 9 或 11
                p.menu = btn(DIN.START_A) || btn(DIN.START_B);
            }

            // 左摇杆叠加（轴 0/1），带死区
            var ax = axes.length > DIN.AXIS_X ? axes[DIN.AXIS_X] : 0;
            var ay = axes.length > DIN.AXIS_Y ? axes[DIN.AXIS_Y] : 0;
            if (ax < -DEADZONE) p.left = true;
            else if (ax > DEADZONE) p.right = true;
            if (ay < -DEADZONE) p.up = true;
            else if (ay > DEADZONE) p.down = true;

            return p;
        },

        /* ---------- POV hat 解码：轴值 -1 为无方向，0~1 归一化八向 ---------- */
        _decodePov: function (v) {
            var out = { up: false, down: false, left: false, right: false };
            if (v == null || v < -0.9) return out; // -1 = 未按下
            // 部分驱动把 hat 映射到 -1..1；这里按常见约定近似解码
            var deg = ((v + 1) / 2) * 360; // -1→0, 0→180, 1→360
            if (deg > 22.5 && deg <= 67.5) { out.up = true; out.right = true; }
            else if (deg > 67.5 && deg <= 112.5) out.right = true;
            else if (deg > 112.5 && deg <= 157.5) { out.down = true; out.right = true; }
            else if (deg > 157.5 && deg <= 202.5) out.down = true;
            else if (deg > 202.5 && deg <= 247.5) { out.down = true; out.left = true; }
            else if (deg > 247.5 && deg <= 292.5) out.left = true;
            else if (deg > 292.5 && deg <= 337.5) { out.up = true; out.left = true; }
            else if (deg > 337.5 || deg <= 22.5) out.up = true;
            return out;
        },

        /* ---------- 方向处理：边缘触发 + 按住连发（repeat） ---------- */
        _handleDirections: function (pressed, padIdx) {
            var dirs = ['up', 'down', 'left', 'right'];
            var now = global.Date.now();
            for (var i = 0; i < dirs.length; i++) {
                var dir = dirs[i];
                var key = padIdx + ':' + dir;
                var st = this._dirState[key];
                if (pressed[dir]) {
                    if (!st) {
                        // 首次按下：立即触发一次
                        this._dirState[key] = { since: now, lastFire: now };
                        BSNav.move(dir);
                    } else if (now - st.since >= REPEAT_DELAY && now - st.lastFire >= REPEAT_INTERVAL) {
                        // 按住连发
                        st.lastFire = now;
                        BSNav.move(dir);
                    }
                } else {
                    delete this._dirState[key];
                }
            }
        },

        /* ---------- 边缘触发：按下触发一次，需释放才能再次触发 ---------- */
        _edge: function (padIdx, name, isDown, fn) {
            var key = padIdx + ':' + name;
            var prev = this._prevButtons[key];
            if (isDown && !prev) { fn(); }
            this._prevButtons[key] = isDown;
        }
    };

    global.BSGamepad = BSGamepad;
})(window);
