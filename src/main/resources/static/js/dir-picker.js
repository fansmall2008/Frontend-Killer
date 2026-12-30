/**
 * 通用目录选择弹窗
 * 用法：DirPicker.open({ initialPath, title, confirmText, onSelect })
 * 特点：上一级由服务端计算（兼容 Windows 盘符 / UNC / Unix 路径）；最后一层无子目录时仍可返回；
 *      支持手动输入路径跳转，并在路径无效时提供磁盘/根目录列表作为起点。
 */
(function () {
    'use strict';

    var overlay = null;
    var titleEl, closeBtn, pathInput, goBtn, upBtn, rootsBtn, messageEl, listEl, cancelBtn, confirmBtn;
    var state = {
        currentPath: null,
        parentPath: null,
        roots: [],
        onSelect: null,
        requestToken: 0,
        lastFocused: null,
        loading: false,
        isOpen: false
    };

    function t(key, fallback) {
        if (typeof I18n !== 'undefined' && I18n && typeof I18n.t === 'function') {
            var value = I18n.t(key, fallback || key);
            if (value) return value;
        }
        return fallback || key;
    }

    function baseName(path) {
        var cleaned = String(path || '').replace(/[\\/]+$/, '');
        if (!cleaned) return path;
        var parts = cleaned.split(/[\\/]/);
        return parts[parts.length - 1] || path;
    }

    function ensureModal() {
        if (overlay) return;

        overlay = document.createElement('div');
        overlay.className = 'modal-overlay dir-picker-overlay';
        overlay.id = 'dirPickerOverlay';
        overlay.setAttribute('role', 'dialog');
        overlay.setAttribute('aria-modal', 'true');
        overlay.setAttribute('aria-labelledby', 'dirPickerTitle');
        overlay.innerHTML =
            '<div class="modal dir-picker-modal">' +
                '<div class="modal-header">' +
                    '<h2 class="modal-title" id="dirPickerTitle"></h2>' +
                    '<button type="button" class="modal-close" id="dirPickerCloseBtn" aria-label="Close">&times;</button>' +
                '</div>' +
                '<div class="modal-body dir-picker-body">' +
                    '<div class="dir-picker-pathbar">' +
                        '<input type="text" id="dirPickerPathInput" class="dir-picker-input" autocomplete="off" spellcheck="false">' +
                        '<button type="button" class="btn btn-sm" id="dirPickerGoBtn"></button>' +
                    '</div>' +
                    '<div class="dir-picker-toolbar">' +
                        '<button type="button" class="btn btn-sm btn-secondary" id="dirPickerUpBtn"></button>' +
                        '<button type="button" class="btn btn-sm btn-secondary" id="dirPickerRootsBtn"></button>' +
                    '</div>' +
                    '<div class="dir-picker-message" id="dirPickerMessage" style="display:none;"></div>' +
                    '<div class="dir-picker-list" id="dirPickerList"></div>' +
                '</div>' +
                '<div class="modal-footer">' +
                    '<button type="button" class="btn btn-secondary" id="dirPickerCancelBtn"></button>' +
                    '<button type="button" class="btn btn-primary" id="dirPickerConfirmBtn"></button>' +
                '</div>' +
            '</div>';
        document.body.appendChild(overlay);

        titleEl = overlay.querySelector('#dirPickerTitle');
        closeBtn = overlay.querySelector('#dirPickerCloseBtn');
        pathInput = overlay.querySelector('#dirPickerPathInput');
        goBtn = overlay.querySelector('#dirPickerGoBtn');
        upBtn = overlay.querySelector('#dirPickerUpBtn');
        rootsBtn = overlay.querySelector('#dirPickerRootsBtn');
        messageEl = overlay.querySelector('#dirPickerMessage');
        listEl = overlay.querySelector('#dirPickerList');
        cancelBtn = overlay.querySelector('#dirPickerCancelBtn');
        confirmBtn = overlay.querySelector('#dirPickerConfirmBtn');

        closeBtn.addEventListener('click', close);
        cancelBtn.addEventListener('click', close);
        confirmBtn.addEventListener('click', confirmSelection);

        goBtn.addEventListener('click', function () {
            browse(pathInput.value.trim(), { fromInput: true });
        });
        upBtn.addEventListener('click', function () {
            if (state.parentPath) browse(state.parentPath);
        });
        rootsBtn.addEventListener('click', function () {
            browse('');
        });
        pathInput.addEventListener('keydown', function (e) {
            if (e.key === 'Enter') {
                e.preventDefault();
                browse(pathInput.value.trim(), { fromInput: true });
            }
        });
        pathInput.addEventListener('input', updateButtons);
        overlay.addEventListener('click', function (e) {
            if (e.target === overlay) close();
        });
        document.addEventListener('keydown', function (e) {
            if (e.key === 'Escape' && state.isOpen) {
                e.preventDefault();
                close();
            }
        });
    }

    function applyLabels(options) {
        titleEl.textContent = options.title || t('dir_picker_title', '选择目录');
        pathInput.placeholder = t('dir_picker_path_placeholder', '输入路径后按回车跳转');
        goBtn.textContent = t('dir_picker_go', '转到');
        upBtn.textContent = '⬆ ' + t('dir_picker_up', '上一级');
        rootsBtn.textContent = '🖥 ' + t('dir_picker_roots', '磁盘/根目录');
        cancelBtn.textContent = t('cancel', '取消');
        confirmBtn.textContent = options.confirmText || t('dir_picker_confirm', '选择当前目录');
    }

    function updateButtons() {
        var inputMatches = !!state.currentPath && pathInput.value.trim() === state.currentPath;
        confirmBtn.disabled = state.loading || !inputMatches;
        upBtn.disabled = state.loading || !state.parentPath;
        goBtn.disabled = state.loading;
        rootsBtn.disabled = state.loading;
    }

    function hideMessage() {
        if (!messageEl) return;
        messageEl.style.display = 'none';
        messageEl.className = 'dir-picker-message';
        messageEl.textContent = '';
    }

    function showMessage(text, kind) {
        messageEl.className = 'dir-picker-message ' + (kind === 'error' ? 'dir-picker-error' : 'dir-picker-notice');
        messageEl.textContent = text;
        messageEl.style.display = '';
    }

    function createRow(iconText, label, title, isParent) {
        var row = document.createElement('div');
        row.className = 'dir-item dir-picker-item' + (isParent ? ' parent-dir' : '');
        if (title) row.title = title;

        var icon = document.createElement('span');
        icon.className = 'dir-icon';
        icon.textContent = iconText;

        var text = document.createElement('span');
        text.className = 'dir-picker-item-name';
        text.textContent = label;

        row.appendChild(icon);
        row.appendChild(text);
        return row;
    }

    function renderRootList(roots, fallbackDirs) {
        var items = (roots && roots.length) ? roots : (fallbackDirs || []);
        listEl.innerHTML = '';

        var hint = document.createElement('div');
        hint.className = 'dir-picker-root-hint';
        hint.textContent = t('dir_picker_roots_hint', '选择一个磁盘或根目录开始浏览');
        listEl.appendChild(hint);

        if (!items.length) {
            var empty = document.createElement('div');
            empty.className = 'dir-empty';
            empty.textContent = t('dir_picker_no_roots', '未找到可用的磁盘或根目录');
            listEl.appendChild(empty);
            return;
        }

        items.forEach(function (root) {
            var row = createRow('💽', root, root, false);
            row.addEventListener('click', function () {
                browse(root);
            });
            listEl.appendChild(row);
        });
    }

    function renderDirectoryList(dirs) {
        listEl.innerHTML = '';

        // 返回上级始终单独渲染，不会被“无子目录”提示覆盖（修复最后一层无法返回的问题）
        if (state.parentPath) {
            var parentRow = createRow('↩', '.. (' + t('back_to_parent_directory', '返回上层目录') + ')', state.parentPath, true);
            parentRow.addEventListener('click', function () {
                browse(state.parentPath);
            });
            listEl.appendChild(parentRow);
        }

        if (dirs && dirs.length) {
            dirs.forEach(function (dir) {
                var row = createRow('📁', baseName(dir), dir, false);
                row.addEventListener('click', function () {
                    browse(dir);
                });
                listEl.appendChild(row);
            });
        } else {
            var empty = document.createElement('div');
            empty.className = 'dir-empty';
            empty.textContent = t('no_subdirectories', '该目录下没有子目录');
            listEl.appendChild(empty);
        }
    }

    function browse(path, opts) {
        opts = opts || {};
        var token = ++state.requestToken;
        state.loading = true;
        pathInput.value = path || '';
        hideMessage();
        updateButtons();
        listEl.innerHTML = '<div class="dir-empty">' + t('dash_loading', '加载中...') + '</div>';

        fetch('/api/scan/browse', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ path: path || '' })
        })
        .then(function (r) { return r.json(); })
        .then(function (result) {
            if (token !== state.requestToken) return;
            state.loading = false;
            state.roots = Array.isArray(result.roots) ? result.roots : [];
            if (result.success) {
                state.currentPath = result.currentPath || null;
                state.parentPath = result.parentPath || null;
                pathInput.value = state.currentPath || '';
                if (!state.currentPath) {
                    renderRootList(state.roots, result.directories || []);
                } else {
                    renderDirectoryList(result.directories || []);
                }
            } else {
                state.currentPath = null;
                state.parentPath = null;
                if (opts.silentInvalid) {
                    showMessage(t('dir_picker_initial_invalid', '当前路径不存在或不是目录，请从磁盘或根目录重新选择'), 'notice');
                } else {
                    showMessage(result.message || t('browse_failed', '无法浏览目录'), 'error');
                }
                renderRootList(state.roots, state.roots);
            }
            updateButtons();
        })
        .catch(function (err) {
            if (token !== state.requestToken) return;
            state.loading = false;
            state.currentPath = null;
            state.parentPath = null;
            showMessage(t('browse_error_prefix', '浏览目录失败: ') + (err && err.message ? err.message : ''), 'error');
            listEl.innerHTML = '';
            updateButtons();
        });
    }

    function open(options) {
        options = options || {};
        ensureModal();
        state.onSelect = typeof options.onSelect === 'function' ? options.onSelect : null;
        state.currentPath = null;
        state.parentPath = null;
        state.roots = [];
        state.loading = false;
        state.isOpen = true;
        state.lastFocused = document.activeElement;

        applyLabels(options);
        hideMessage();
        pathInput.value = '';
        listEl.innerHTML = '';
        updateButtons();

        overlay.classList.add('active');
        document.body.classList.add('dir-picker-open');
        pathInput.focus();
        browse((options.initialPath || '').trim(), { silentInvalid: true });
    }

    function close() {
        if (!overlay) return;
        state.isOpen = false;
        state.loading = false;
        state.requestToken++;
        overlay.classList.remove('active');
        document.body.classList.remove('dir-picker-open');
        if (state.lastFocused && typeof state.lastFocused.focus === 'function') {
            try { state.lastFocused.focus(); } catch (e) {}
        }
    }

    function confirmSelection() {
        if (!state.currentPath) return;
        var selected = state.currentPath;
        var callback = state.onSelect;
        close();
        if (callback) {
            try { callback(selected); } catch (e) { console.error(e); }
        }
    }

    window.DirPicker = {
        open: open,
        close: close
    };
})();
