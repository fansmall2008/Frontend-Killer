/**
 * 鉴权守卫：全局拦截 API 401，统一跳转登录页。
 *
 * 背景：AuthFilter 对未认证的 API 请求返回 401，页面内的 fetch/XHR 不会自动
 * 跟随整页 302（只有页面导航会）。此脚本包装全局 fetch，检测到 401 时
 * 整页跳转 /login?redirect=当前路径，实现「会话过期后无缝回登录页」。
 *
 * 所有页面模板（layout fragment / mode-select / gamemode / gamemode-play /
 * bigscreen / login）均引入本脚本；登录接口自身的 401 不触发跳转（由登录页
 * 就地显示错误）。sessionStorage 节流：5 秒内只跳转一次，避免并发请求反复重定向。
 */
(function (global) {
    'use strict';
    if (global.__fkAuthGuard) return;
    global.__fkAuthGuard = true;

    var THROTTLE_KEY = 'fk_auth_redirect_at';

    function shouldRedirect() {
        try {
            var last = Number(global.sessionStorage.getItem(THROTTLE_KEY) || 0);
            var now = Date.now();
            if (now - last < 5000) return false;
            global.sessionStorage.setItem(THROTTLE_KEY, String(now));
            return true;
        } catch (e) {
            return true;
        }
    }

    function goLogin() {
        if (!shouldRedirect()) return;
        var target = global.location.pathname + global.location.search;
        global.location.replace('/login?redirect=' + encodeURIComponent(target));
    }

    var origFetch = global.fetch;
    if (typeof origFetch === 'function') {
        global.fetch = function () {
            var first = arguments && arguments.length > 0 ? arguments[0] : null;
            var url = '';
            if (typeof first === 'string') url = first;
            else if (first && typeof first.url === 'string') url = first.url;
            return origFetch.apply(this, arguments).then(function (res) {
                if (res && res.status === 401 && url.indexOf('/api/auth/') < 0) {
                    goLogin();
                }
                return res;
            });
        };
    }
})(window);
