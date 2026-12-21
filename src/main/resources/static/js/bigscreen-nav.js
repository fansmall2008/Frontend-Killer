/**
 * bigscreen-nav.js — 大屏幕模式焦点环导航状态机
 *
 * 职责：维护全局唯一焦点，把「键盘方向键 / 鼠标 hover / 手柄十字键」三种输入
 *       统一驱动同一个焦点状态；对外只暴露语义化的 move / activate / back。
 *
 * 设计：采用几何空间导航（不手工划分区域），对当前所有可见的 [data-focusable]
 *       元素按屏幕坐标计算「沿方向的最佳候选」，天然兼容顶栏 / 平台轮播 / 游戏网格 /
 *       详情面板等不同布局，无需为每个区域单独接线。
 *
 * 与 bigscreen.js 的分工：本文件只管「焦点在哪、往哪移、激活谁」；具体 data-action
 *       的业务处理、内容渲染、hash 路由都在 bigscreen.js。
 * 与 bigscreen-gamepad.js 的分工：手柄层把物理输入翻译成本文件的 move/activate/back。
 */
(function (global) {
    'use strict';

    var FOCUS_CLASS = 'bs-focused';
    var SELECTOR = '[data-focusable]';

    // 空间导航打分：垂直/水平方向上，偏离主轴的惩罚权重
    var OFF_AXIS_PENALTY = 3;

    var BSNav = {
        current: null,
        _onActivate: null,   // 由 bigscreen.js 注册：处理 data-action
        _onBack: null,       // 由 bigscreen.js 注册：处理返回（hash 回退 / 退出）
        _mouseFocusEnabled: true,

        /* ---------- 初始化：绑定键盘与鼠标 hover ---------- */
        init: function (opts) {
            opts = opts || {};
            this._onActivate = opts.onActivate || null;
            this._onBack = opts.onBack || null;

            // 键盘：方向键移动，Enter/Space 激活，Esc/Backspace 返回
            document.addEventListener('keydown', this._onKeyDown.bind(this), false);

            // 鼠标 hover 同步焦点（与键盘/手柄共用同一状态）
            document.addEventListener('mouseover', this._onMouseOver.bind(this), false);
            // 鼠标点击任意可聚焦项时把焦点移过去（delegated，兼容动态渲染）
            document.addEventListener('mousedown', this._onMouseDown.bind(this), false);
        },

        /* ---------- 可聚焦元素集合（仅可见项） ---------- */
        focusables: function () {
            var all = Array.prototype.slice.call(document.querySelectorAll(SELECTOR));
            return all.filter(function (el) {
                if (el.getAttribute('aria-hidden') === 'true') return false;
                if (el.disabled) return false;
                var style = global.getComputedStyle(el);
                if (style.display === 'none' || style.visibility === 'hidden') return false;
                var r = el.getBoundingClientRect();
                return r.width > 0 && r.height > 0;
            });
        },

        /* ---------- 设置焦点 ---------- */
        focus: function (el, opts) {
            if (!el) return;
            opts = opts || {};
            if (this.current === el && !opts.force) return;
            if (this.current) this.current.classList.remove(FOCUS_CLASS);
            this.current = el;
            el.classList.add(FOCUS_CLASS);
            // 尽量不引起整页滚动，仅保证焦点项可见
            try {
                el.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: (opts.smooth === false ? 'auto' : 'smooth') });
            } catch (e) {
                el.scrollIntoView();
            }
            this._playMoveSound();
            document.dispatchEvent(new CustomEvent('bs:focus', { detail: { element: el } }));
        },

        /* ---------- 刷新：内容重渲染后校正焦点 ---------- */
        refresh: function (opts) {
            opts = opts || {};
            var items = this.focusables();
            if (!items.length) {
                if (this.current) this.current.classList.remove(FOCUS_CLASS);
                this.current = null;
                return;
            }
            // 优先保留原焦点（若仍存在），否则回退到 prefer 选择器 / 第一项
            if (this.current && items.indexOf(this.current) >= 0) {
                this.current.classList.add(FOCUS_CLASS);
                return;
            }
            var target = null;
            if (opts.prefer) {
                target = document.querySelector(opts.prefer);
                if (target && items.indexOf(target) < 0) target = null;
            }
            if (!opts.keepIndex && opts.index != null) target = items[opts.index] || target;
            this.focus(target || items[0], { force: true, smooth: false });
        },

        /* ---------- 方向移动 ---------- */
        move: function (dir) {
            var items = this.focusables();
            if (!items.length) return;
            if (!this.current || items.indexOf(this.current) < 0) {
                this.focus(items[0], { force: true, smooth: false });
                return;
            }
            var next = this._bestInDirection(this.current, items, dir);
            if (next) this.focus(next);
        },

        /* ---------- 激活当前焦点 ---------- */
        activate: function () {
            if (!this.current) {
                var items = this.focusables();
                if (items.length) this.focus(items[0], { force: true, smooth: false });
                return;
            }
            var el = this.current;
            var action = el.getAttribute('data-action');
            // 优先交给 bigscreen.js 的语义处理；否则回退到原生 click（<a>/<button>）
            if (this._onActivate && this._onActivate(el, action) === true) return;
            try { el.click(); } catch (e) { /* ignore */ }
        },

        /* ---------- 返回 ---------- */
        back: function () {
            if (this._onBack) this._onBack();
        },

        /* ---------- 几何空间导航：找方向上的最佳候选 ---------- */
        _bestInDirection: function (from, items, dir) {
            var a = from.getBoundingClientRect();
            var acx = a.left + a.width / 2, acy = a.top + a.height / 2;
            var best = null, bestScore = Infinity;

            for (var i = 0; i < items.length; i++) {
                var el = items[i];
                if (el === from) continue;
                var b = el.getBoundingClientRect();
                var bcx = b.left + b.width / 2, bcy = b.top + b.height / 2;
                var dx = bcx - acx, dy = bcy - acy;

                var along, off;
                if (dir === 'left') { along = -dx; off = Math.abs(dy); }
                else if (dir === 'right') { along = dx; off = Math.abs(dy); }
                else if (dir === 'up') { along = -dy; off = Math.abs(dx); }
                else if (dir === 'down') { along = dy; off = Math.abs(dx); }
                else continue;

                // 候选必须在该方向上（留 2px 容差），否则跳过
                if (along <= 2) continue;
                var score = along + off * OFF_AXIS_PENALTY;
                if (score < bestScore) { bestScore = score; best = el; }
            }
            return best;
        },

        /* ---------- 键盘事件 ---------- */
        _onKeyDown: function (e) {
            // 输入框内不拦截（大屏 v1 基本无输入框，防御性保留）
            var tag = (e.target && e.target.tagName) || '';
            if (tag === 'INPUT' || tag === 'TEXTAREA') return;

            var k = e.key;
            var handled = true;
            if (k === 'ArrowLeft') this.move('left');
            else if (k === 'ArrowRight') this.move('right');
            else if (k === 'ArrowUp') this.move('up');
            else if (k === 'ArrowDown') this.move('down');
            else if (k === 'Enter' || k === ' ' || k === 'Spacebar') this.activate();
            else if (k === 'Escape' || k === 'Backspace') this.back();
            else handled = false;

            if (handled) { e.preventDefault(); e.stopPropagation(); }
        },

        /* ---------- 鼠标 hover 同步焦点 ---------- */
        _onMouseOver: function (e) {
            if (!this._mouseFocusEnabled) return;
            var el = e.target && e.target.closest ? e.target.closest(SELECTOR) : null;
            if (el && el !== this.current) this.focus(el, { smooth: false });
        },

        _onMouseDown: function (e) {
            var el = e.target && e.target.closest ? e.target.closest(SELECTOR) : null;
            if (el) this.focus(el, { smooth: false });
        },

        /* ---------- 移动音效（可选，交给 SoundEngine） ---------- */
        _playMoveSound: function () {
            try {
                if (global.SoundEngine && typeof global.SoundEngine.play === 'function') {
                    global.SoundEngine.play('click');
                }
            } catch (e) { /* ignore */ }
        },

        /* ---------- 临时禁用鼠标 hover 抢焦点（手柄导航时避免抖动） ---------- */
        setMouseFocus: function (enabled) {
            this._mouseFocusEnabled = !!enabled;
        }
    };

    global.BSNav = BSNav;
})(window);
