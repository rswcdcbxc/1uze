/* 1uze web panel. Plain ES2017, no build step, no external assets. */
(function () {
  'use strict';

  var TOKEN_KEY = 'astaps-gm-token';
  var state = {
    token: localStorage.getItem(TOKEN_KEY) || '',
    me: null,
    view: '',
    builder: { templates: [], groups: [], current: null, values: {} }
  };

  // ---------------------------------------------------------------- icons

  var ICONS = {
    overview: '<path d="M4 4h7v7H4zM13 4h7v4h-7zM13 10h7v10h-7zM4 13h7v7H4z"/>',
    quick: '<path d="M13 3 5 14h5l-1 7 8-11h-5l1-7z"/>',
    players: '<path d="M16 20v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 20v-2a4 4 0 0 0-3-3.87"/>',
    mail: '<rect x="3" y="5" width="18" height="14" rx="3"/><path d="m4 7 8 6 8-6"/>',
    command: '<rect x="3" y="4" width="18" height="16" rx="3"/><path d="m7 10 3 2-3 2M13 14h4"/>',
    terminal: '<rect x="3" y="4" width="18" height="16" rx="3"/><path d="m7 10 3 2-3 2M13 14h4"/>',
    builder: '<path d="M4 7h10M18 7h2M4 17h4M12 17h8"/><circle cx="16" cy="7" r="2"/><circle cx="10" cy="17" r="2"/>',
    manage: '<path d="M4 6h16M4 12h16M4 18h10"/>',
    users: '<path d="M12 3 4 6v6c0 5 3.5 7.5 8 9 4.5-1.5 8-4 8-9V6l-8-3z"/>',
    logout: '<path d="M15 3h4a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-4"/><path d="M10 17l-5-5 5-5M4 12h11"/>',
    refresh: '<path d="M20 11a8 8 0 0 0-14-4L4 9"/><path d="M4 4v5h5"/><path d="M4 13a8 8 0 0 0 14 4l2-2"/><path d="M20 20v-5h-5"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    search: '<circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/>',
    trash: '<path d="M4 7h16M9 7V5h6v2M6 7l1 13h10l1-13"/>',
    coin: '<circle cx="12" cy="12" r="8"/><path d="M9 9h6v6H9z"/>',
    clock: '<circle cx="12" cy="12" r="8"/><path d="M12 8v4l3 2"/>',
    shield: '<path d="M12 3 5 6v5c0 4.5 3 7 7 8 4-1 7-3.5 7-8V6l-7-3z"/><path d="m9 12 2 2 4-4"/>',
    spark: '<path d="m12 3 2.2 5.6L20 11l-5.8 2.4L12 19l-2.2-5.6L4 11l5.8-2.4L12 3z"/>'
  };

  function icon(name, cls) {
    return '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" ' +
      'stroke-linecap="round" stroke-linejoin="round"' + (cls ? ' class="' + cls + '"' : '') + '>' +
      (ICONS[name] || ICONS.spark) + '</svg>';
  }

  // -------------------------------------------------------------- helpers

  function $(id) { return document.getElementById(id); }

  function esc(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, function (ch) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch];
    });
  }

  function initials(name) {
    var text = String(name || '?').trim();
    return text ? text.slice(0, 1).toUpperCase() : '?';
  }

  function toast(message, bad) {
    var node = $('toast');
    node.textContent = message;
    node.classList.toggle('bad', !!bad);
    node.classList.add('show');
    clearTimeout(node._timer);
    node._timer = setTimeout(function () { node.classList.remove('show'); }, 3200);
  }

  function debounce(fn, wait) {
    var timer = null;
    return function () {
      var args = arguments;
      clearTimeout(timer);
      timer = setTimeout(function () { fn.apply(null, args); }, wait);
    };
  }

  function api(path, options) {
    options = options || {};
    var headers = { 'Content-Type': 'application/json' };
    if (state.token) headers['X-GM-Token'] = state.token;

    return fetch(path, {
      method: options.method || 'GET',
      headers: headers,
      body: options.body == null ? undefined : JSON.stringify(options.body),
      cache: 'no-store'
    }).then(function (response) {
      return response.json().catch(function () { return {}; }).then(function (data) {
        if (response.status === 401) {
          logout(true);
          throw new Error(data.error || '登录已过期');
        }
        if (!response.ok) throw new Error(data.error || ('HTTP ' + response.status));
        return data;
      });
    });
  }

  // ------------------------------------------------------------------ auth

  function showAuth(which) {
    $('app').hidden = true;
    $('view-login').hidden = which !== 'login';
    $('view-register').hidden = which !== 'register';
    if (which === 'login') setTimeout(function () { $('login-password').focus(); }, 40);
  }

  function logout(silent) {
    if (state.token) {
      fetch('/gm/api/logout', { method: 'POST', headers: { 'X-GM-Token': state.token } }).catch(function () {});
    }
    state.token = '';
    state.me = null;
    localStorage.removeItem(TOKEN_KEY);
    showAuth('login');
    if (!silent) toast('已退出登录');
  }

  function enterApp(me) {
    state.me = me;
    $('view-login').hidden = true;
    $('view-register').hidden = true;
    $('app').hidden = false;

    $('side-user').innerHTML =
      '<div class="avatar">' + esc(initials(me.username)) + '</div>' +
      '<div class="meta"><div class="n">' + esc(me.username) + '</div>' +
      '<div class="r">' + esc(roleLabel(me.role)) + (me.uid ? ' · UID ' + me.uid : '') + '</div></div>' +
      '<button class="out" id="logout" title="退出登录">' + icon('logout') + '</button>';
    $('logout').addEventListener('click', function () { logout(false); });

    $('side-status-text').textContent = '服务运行中';
    $('topbar-actions').innerHTML =
      '<span class="chip ok"><span class="dot on"></span>已连接</span>' +
      '<span class="chip">核心 <b id="top-version">—</b></span>' +
      '<span class="chip">在线 <b id="top-online">—</b></span>';
    buildNav();
    showView(firstView());
  }

  function roleLabel(role) {
    return { OWNER: '服主', ADMIN: '运营', PLAYER: '玩家' }[role] || role;
  }

  function has(permission) {
    if (!state.me) return false;
    return (state.me.permissions || []).indexOf(permission) >= 0;
  }

  $('login-form').addEventListener('submit', function (event) {
    event.preventDefault();
    var button = $('login-btn');
    $('login-error').textContent = '';
    button.disabled = true;

    fetch('/gm/api/login', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        username: $('login-username').value.trim(),
        password: $('login-password').value
      })
    }).then(function (response) {
      return response.json().catch(function () { return {}; }).then(function (data) {
        if (!response.ok) throw new Error(data.error || '登录失败');
        state.token = data.token;
        localStorage.setItem(TOKEN_KEY, data.token);
        $('login-password').value = '';
        enterApp(data.user);
      });
    }).catch(function (error) {
      $('login-error').textContent = error.message;
    }).finally(function () { button.disabled = false; });
  });

  document.querySelectorAll('[data-auth]').forEach(function (button) {
    button.addEventListener('click', function () { showAuth(button.dataset.auth); });
  });

  $('to-register').addEventListener('click', function () { showAuth('register'); });
  $('to-login').addEventListener('click', function () { showAuth('login'); });

  // -------------------------------------------------------------- register

  var registration = { challengeId: null, uid: 0 };

  $('register-form').addEventListener('submit', function (event) {
    event.preventDefault();
    $('reg-error').textContent = '';

    if (!registration.challengeId) {
      api('/gm/api/register/start', {
        method: 'POST',
        body: {
          username: $('reg-username').value.trim(),
          password: $('reg-password').value,
          uid: parseInt($('reg-uid').value, 10) || 0
        }
      }).then(function (data) {
        registration.challengeId = data.challengeId;
        registration.uid = data.uid;
        $('reg-sent').innerHTML =
          '验证码已寄到 <b style="color:#d9d0ff">UID ' + data.uid + '</b> 的游戏内邮箱，' +
          Math.round(data.expiresInSeconds / 60) + ' 分钟内有效。';
        $('reg-step1').hidden = true;
        $('reg-step2').hidden = false;
        $('reg-code').focus();
      }).catch(function (error) {
        $('reg-error').textContent = error.message;
      });
      return;
    }

    var button = $('reg-confirm');
    button.disabled = true;
    api('/gm/api/register/confirm', {
      method: 'POST',
      body: { challengeId: registration.challengeId, code: $('reg-code').value.trim() }
    }).then(function (data) {
      state.token = data.token;
      localStorage.setItem(TOKEN_KEY, data.token);
      toast('注册成功，已绑定 UID ' + data.user.uid);
      enterApp(data.user);
    }).catch(function (error) {
      $('reg-error').textContent = error.message;
    }).finally(function () { button.disabled = false; });
  });

  $('reg-back').addEventListener('click', function () {
    registration.challengeId = null;
    $('reg-step1').hidden = false;
    $('reg-step2').hidden = true;
    $('reg-error').textContent = '';
  });

  // ------------------------------------------------------------------- nav

  var VIEWS = [
    { id: 'overview', group: '主导航', label: '概览', icon: 'overview', permission: null, staffOnly: true,
      sub: '服务端运行状态与账号信息' },
    { id: 'quick', group: '主导航', label: '快捷指令', icon: 'quick', permission: 'quick',
      sub: '一键执行预设命令，作用于你自己的 UID' },
    { id: 'players', group: '运营', label: '玩家', icon: 'players', permission: 'players',
      sub: '搜索玩家、查看详情、执行快捷操作' },
    { id: 'mail', group: '运营', label: '邮件', icon: 'mail', permission: 'mail',
      sub: '向单个玩家或全服发送游戏内邮件' },
    { id: 'command', group: '运营', label: '命令台', icon: 'command', permission: 'command',
      sub: '以完整权限执行任意命令' },
    { id: 'builder', group: '构建', label: '命令生成器', icon: 'builder', permission: 'quick.manage',
      sub: '选模板、填参数，实时生成命令' },
    { id: 'manage', group: '构建', label: '快捷指令管理', icon: 'manage', permission: 'quick.manage',
      sub: '增删改玩家可见的快捷指令' },
    { id: 'users', group: '系统', label: '用户管理', icon: 'users', permission: 'users',
      sub: '调整角色与权限，禁用违规账号' }
  ];

  function canSee(view) {
    if (view.staffOnly && (!state.me || state.me.role === 'PLAYER')) return false;
    if (!view.permission) return true;
    return has(view.permission);
  }

  function firstView() {
    for (var i = 0; i < VIEWS.length; i++) if (canSee(VIEWS[i])) return VIEWS[i].id;
    return 'quick';
  }

  function buildNav() {
    var nav = $('nav');
    var groups = [];
    VIEWS.filter(canSee).forEach(function (view) {
      var group = groups.filter(function (g) { return g.name === view.group; })[0];
      if (!group) { group = { name: view.group, items: [] }; groups.push(group); }
      group.items.push(view);
    });

    nav.innerHTML = groups.map(function (group) {
      return '<div class="nav-group"><div class="label">' + esc(group.name) + '</div>' +
        '<div class="items">' + group.items.map(function (view) {
          return '<button data-view="' + view.id + '">' + icon(view.icon) + '<span>' + esc(view.label) + '</span></button>';
        }).join('') + '</div></div>';
    }).join('');

    nav.querySelectorAll('button[data-view]').forEach(function (button) {
      button.addEventListener('click', function () { showView(button.dataset.view); });
    });
  }

  function showView(id) {
    var view = VIEWS.filter(function (v) { return v.id === id; })[0];
    if (!view) return;

    state.view = id;
    VIEWS.forEach(function (v) { $('view-' + v.id).hidden = v.id !== id; });
    document.querySelectorAll('#nav button').forEach(function (button) {
      button.classList.toggle('active', button.dataset.view === id);
    });

    $('page-title').textContent = view.label;
    $('page-sub').textContent = view.sub || '';
    RENDERERS[id]();
  }

  // ---------------------------------------------------------------- render

  var RENDERERS = {};

  RENDERERS.overview = function () {
    var view = $('view-overview');
    view.innerHTML =
      '<div class="hero" id="ov-hero"></div>' +
      '<div class="grid four" id="ov-stats" style="margin-top:16px"></div>' +
      '<div class="grid two" style="margin-top:16px">' +
        '<div class="card"><div class="card-head"><h3>' + icon('spark') + '快捷入口</h3></div>' +
          '<div class="row">' +
            entryButton('players', '查找玩家') +
            entryButton('mail', '发送邮件') +
            entryButton('command', '命令台') +
            entryButton('builder', '命令生成器') +
          '</div>' +
          '<p class="small muted" style="margin:16px 0 0">所有操作都会写入服务端日志；封禁、邮件等敏感操作请先核对 UID。</p>' +
        '</div>' +
        '<div class="card"><div class="card-head"><h3>' + icon('users') + '当前账号</h3></div>' +
          '<dl class="kv" id="ov-me"></dl></div>' +
      '</div>';

    view.querySelectorAll('[data-goto]').forEach(function (button) {
      button.addEventListener('click', function () { showView(button.dataset.goto); });
    });

    var me = state.me;
    $('ov-me').innerHTML =
      '<dt>用户名</dt><dd>' + esc(me.username) + '</dd>' +
      '<dt>身份</dt><dd>' + esc(roleLabel(me.role)) + '</dd>' +
      '<dt>绑定 UID</dt><dd>' + (me.uid || '—') + '</dd>' +
      '<dt>权限</dt><dd>' + (me.role === 'OWNER' ? '<span class="tag violet">全部权限</span>'
        : esc((me.permissions || []).join(' · '))) + '</dd>';

    api('/gm/api/overview').then(function (data) {
      var max = data.maxPlayers > 0 ? data.maxPlayers : '∞';
      $('ov-hero').innerHTML =
        '<div><div class="eyebrow">AstaPS · ' + esc(data.version) + '</div>' +
        '<h2>' + greeting() + '，' + esc(state.me.username) + '</h2>' +
        '<p>服务端运行正常，当前有 ' + data.online + ' 名旅行者在线。所有改动实时生效。</p></div>' +
        '<div class="hero-stats">' +
          '<div class="hero-stat"><div class="k">在线</div><div class="v">' + data.online + '<small>/ ' + max + '</small></div></div>' +
          '<div class="hero-stat"><div class="k">网页账号</div><div class="v">' + data.accounts + '</div></div>' +
        '</div>';

      $('ov-stats').innerHTML =
        statCard('spark', '游戏版本', esc(data.version), '当前核心版本') +
        statCard('clock', '在线旅行者', data.online, '实时在线人数') +
        statCard('users', '人数上限', max, max === '∞' ? '不限制人数' : '配置的最大人数') +
        statCard('shield', '网页账号', data.accounts, '已注册账号');

      $('side-status-text').textContent = '在线 ' + data.online + ' 人';
      if ($('top-version')) $('top-version').textContent = data.version;
      if ($('top-online')) $('top-online').textContent = data.online;
    }).catch(function (error) { toast(error.message, true); });
  };

  function greeting() {
    var hour = new Date().getHours();
    if (hour < 6) return '夜深了';
    if (hour < 11) return '早上好';
    if (hour < 14) return '中午好';
    if (hour < 18) return '下午好';
    return '晚上好';
  }

  function entryButton(target, label) {
    return '<button class="btn ghost" data-goto="' + target + '">' + esc(label) + '</button>';
  }

  function statCard(iconName, label, value, detail) {
    return '<div class="stat"><div class="k">' + icon(iconName) + esc(label) + '</div>' +
      '<div class="v">' + value + '</div><div class="d">' + esc(detail) + '</div></div>';
  }

  // ------------------------------------------------------------ quick page

  RENDERERS.quick = function () {
    var view = $('view-quick');
    var staff = state.me && state.me.role !== 'PLAYER';

    view.innerHTML =
      (staff ? '<div class="card" style="margin-bottom:16px"><div class="row">' +
        '<div class="grow"><label class="field" style="margin:0"><span>目标 UID</span>' +
        '<input type="number" id="quick-uid" placeholder="填入要操作的玩家 UID" value="' + (state.me.uid || '') + '"></label></div>' +
        '<button class="btn fixed" id="quick-refresh">' + icon('refresh') + '刷新</button></div></div>' : '') +
      '<div id="quick-list"></div>' +
      '<div class="out" id="quick-out" hidden></div>';

    if (staff) $('quick-refresh').addEventListener('click', RENDERERS.quick);

    api('/gm/api/quick').then(function (data) {
      var list = $('quick-list');
      if (!data.commands.length) {
        list.innerHTML = '<div class="card empty">还没有可用的快捷指令' +
          (data.canManage ? '，去「快捷指令管理」添加一条。' : '，请联系服主。') + '</div>';
        return;
      }

      list.innerHTML = '<div class="quick-grid">' + data.commands.map(function (command) {
        return '<button class="quick-card" data-id="' + esc(command.id) + '"' + (command.enabled ? '' : ' disabled') + '>' +
          '<div class="ico">' + icon('spark') + '</div>' +
          '<div class="t">' + esc(command.name) + '</div>' +
          '<div class="d">' + esc(command.description || '点击立即执行') + '</div>' +
          '<div class="c mono">' + esc(command.command) + '</div></button>';
      }).join('') + '</div>';

      list.querySelectorAll('.quick-card').forEach(function (card) {
        card.addEventListener('click', function () { runQuick(card.dataset.id, card); });
      });
    }).catch(function (error) { toast(error.message, true); });
  };

  function runQuick(id, card) {
    var body = {};
    if (state.me.role !== 'PLAYER') {
      var uid = parseInt(($('quick-uid') || {}).value, 10);
      if (!uid) { toast('先填目标 UID', true); return; }
      body.uid = uid;
    }

    card.disabled = true;
    api('/gm/api/quick/' + id + '/run', { method: 'POST', body: body }).then(function (data) {
      var out = $('quick-out');
      out.hidden = false;
      out.textContent = '已对 UID ' + data.uid + ' 执行\n' + ((data.output || []).join('\n') || '（命令已执行，无输出）');
      toast('执行完成');
    }).catch(function (error) {
      var out = $('quick-out');
      out.hidden = false;
      out.textContent = '[错误] ' + error.message;
      toast(error.message, true);
    }).finally(function () { card.disabled = false; });
  }

  // --------------------------------------------------------------- players

  RENDERERS.players = function () {
    $('view-players').innerHTML =
      '<div class="grid two">' +
        '<div class="stack">' +
          '<div class="card"><div class="row">' +
            '<div class="grow"><input type="text" id="player-query" placeholder="输入 UID 或昵称，留空列出在线玩家"></div>' +
            '<button class="btn primary fixed" id="player-search">' + icon('search') + '搜索</button>' +
          '</div></div>' +
          '<div class="card" style="padding:0;overflow:hidden">' +
            '<div class="table-wrap" style="border:0;border-radius:0"><table>' +
            '<thead><tr><th>玩家</th><th>等级</th><th>世界</th><th>状态</th></tr></thead>' +
            '<tbody id="player-rows"><tr><td colspan="4" class="empty">加载中…</td></tr></tbody></table></div>' +
          '</div>' +
        '</div>' +
        '<div class="card detail" id="player-detail"><div class="empty">选择左侧玩家查看详情</div></div>' +
      '</div>';

    $('player-search').addEventListener('click', searchPlayers);
    $('player-query').addEventListener('keydown', function (event) {
      if (event.key === 'Enter') searchPlayers();
    });
    searchPlayers();
  };

  function searchPlayers() {
    var query = (($('player-query') || {}).value || '').trim();
    api('/gm/api/players?q=' + encodeURIComponent(query)).then(function (data) {
      var body = $('player-rows');
      if (!data.players.length) {
        body.innerHTML = '<tr><td colspan="4" class="empty">没有匹配的玩家</td></tr>';
        return;
      }
      body.innerHTML = data.players.map(function (row) {
        return '<tr data-uid="' + row.uid + '">' +
          '<td><div class="cell-user"><div class="avatar">' + esc(initials(row.nickname)) + '</div>' +
          '<div><div>' + esc(row.nickname || '—') + '</div>' +
          '<div class="small muted">' + row.uid + '</div></div></div></td>' +
          '<td>' + row.level + '</td><td>' + row.worldLevel + '</td>' +
          '<td><span class="dot' + (row.online ? ' on' : '') + '"></span>' +
          (row.online ? '<span class="tag ok">在线</span>' : '<span class="tag">离线</span>') + '</td></tr>';
      }).join('');
      body.querySelectorAll('tr[data-uid]').forEach(function (tr) {
        tr.addEventListener('click', function () {
          body.querySelectorAll('tr').forEach(function (row) { row.classList.remove('selected'); });
          tr.classList.add('selected');
          openPlayer(tr.dataset.uid);
        });
      });
    }).catch(function (error) { toast(error.message, true); });
  }

  function openPlayer(uid) {
    api('/gm/api/players/' + uid).then(function (data) {
      var account = data.account || {};
      var actions = [];
      if (has('command')) {
        actions.push(['give 201 -n 1000', '+1000 原石'], ['give 202 -n 100000', '+10w 摩拉'],
          ['kick', '踢下线'], ['unban', '解除封禁']);
      }
      if (has('mail')) actions.push(['__mail__', '发送邮件']);

      $('player-detail').innerHTML =
        '<div class="detail-head"><div class="avatar">' + esc(initials(data.nickname)) + '</div>' +
        '<div><p class="name">' + esc(data.nickname || '—') + '</p>' +
        '<p class="uid">UID ' + data.uid + ' · ' + (data.online ? '在线' : '离线') + '</p></div></div>' +
        '<dl class="kv">' +
          '<dt>冒险等级</dt><dd>' + data.level + '</dd>' +
          '<dt>世界等级</dt><dd>' + data.worldLevel + '</dd>' +
          '<dt>账号</dt><dd>' + esc(account.username || '—') + '</dd>' +
          '<dt>状态</dt><dd>' + (account.banned
            ? '<span class="tag bad">已封禁</span>'
            : '<span class="tag ok">正常</span>') + '</dd>' +
          '<dt>签名</dt><dd>' + esc(data.signature || '—') + '</dd>' +
        '</dl>' +
        (actions.length
          ? '<div class="card-head" style="margin:6px 0 12px"><h3>' + icon('spark') + '快捷操作</h3></div>' +
            '<div class="actions">' + actions.map(function (action) {
              return '<button class="btn sm" data-cmd="' + esc(action[0]) + '">' + esc(action[1]) + '</button>';
            }).join('') + '</div>'
          : '') +
        '<div class="out" id="player-out" hidden></div>';

      $('player-detail').querySelectorAll('[data-cmd]').forEach(function (button) {
        button.addEventListener('click', function () {
          var command = button.dataset.cmd;
          if (command === '__mail__') {
            showView('mail');
            var target = $('mail-uid');
            if (target) target.value = data.uid;
            return;
          }
          api('/gm/api/command', { method: 'POST', body: { uid: data.uid, command: command } })
            .then(function (result) {
              var out = $('player-out');
              out.hidden = false;
              out.textContent = '$ ' + command + '\n' + ((result.output || []).join('\n') || '（无输出）');
            })
            .catch(function (error) { toast(error.message, true); });
        });
      });
    }).catch(function (error) { toast(error.message, true); });
  }

  // ------------------------------------------------------------------ mail

  RENDERERS.mail = function () {
    $('view-mail').innerHTML =
      '<div class="grid two">' +
        '<div class="card">' +
          '<div class="card-head"><h3>' + icon('mail') + '邮件内容</h3>' +
            '<span class="sub">收件人填 0 表示全服</span></div>' +
          '<div class="grid two" style="grid-template-columns:1fr 1fr;gap:0 14px">' +
            '<label class="field"><span>收件人 UID</span><input type="number" id="mail-uid" value="0" min="0"></label>' +
            '<label class="field"><span>发件人</span><input type="text" id="mail-sender" placeholder="可选，默认系统"></label>' +
          '</div>' +
          '<label class="field"><span>标题</span><input type="text" id="mail-title" maxlength="80" placeholder="例如：版本更新补偿"></label>' +
          '<label class="field"><span>正文</span><textarea id="mail-body" placeholder="支持换行，游戏内原样显示"></textarea></label>' +
          '<div class="row" style="margin-top:6px">' +
            '<button class="btn primary" id="mail-send">发送邮件</button>' +
            '<span class="small muted">物品 ID：201 原石 / 202 摩拉 / 223 纠缠之缘</span>' +
          '</div>' +
          '<div class="out" id="mail-out" hidden></div>' +
        '</div>' +
        '<div class="card">' +
          '<div class="card-head"><h3>' + icon('plus') + '附件</h3>' +
            '<button class="btn sm ghost" id="mail-add">添加</button></div>' +
          '<div id="mail-items" class="stack"></div>' +
          '<p class="small muted" style="margin:14px 0 0">附件可留空。等级默认 1，武器/圣遗物可填更高等级。</p>' +
        '</div>' +
      '</div>';

    $('mail-add').addEventListener('click', function () { addAttachmentRow(); });
    $('mail-send').addEventListener('click', sendMail);
    addAttachmentRow();
  };

  function addAttachmentRow(id, count, level) {
    var row = document.createElement('div');
    row.className = 'row';
    row.innerHTML =
      '<input type="number" class="item-id" placeholder="物品 ID" style="flex:1 1 90px" value="' + (id || '') + '">' +
      '<input type="number" class="item-count" placeholder="数量" style="flex:1 1 80px" value="' + (count || 1) + '">' +
      '<input type="number" class="item-level" placeholder="等级" style="flex:1 1 80px" value="' + (level || 1) + '">' +
      '<button class="btn sm ghost" type="button" title="移除">' + icon('trash') + '</button>';
    row.querySelector('button').addEventListener('click', function () { row.remove(); });
    $('mail-items').appendChild(row);
  }

  function sendMail() {
    var title = $('mail-title').value.trim();
    var body = $('mail-body').value;
    if (!title || !body.trim()) { toast('标题和正文都要填', true); return; }

    var items = [];
    $('mail-items').querySelectorAll('.row').forEach(function (row) {
      var id = parseInt(row.querySelector('.item-id').value, 10);
      var count = parseInt(row.querySelector('.item-count').value, 10);
      var level = parseInt(row.querySelector('.item-level').value, 10);
      if (id > 0 && count > 0) items.push({ id: id, count: count, level: level > 0 ? level : 1 });
    });

    var button = $('mail-send');
    button.disabled = true;
    api('/gm/api/mail', {
      method: 'POST',
      body: {
        uid: parseInt($('mail-uid').value, 10) || 0,
        title: title,
        body: body,
        sender: $('mail-sender').value.trim(),
        items: items
      }
    }).then(function (data) {
      var out = $('mail-out');
      out.hidden = false;
      out.textContent = '✓ 已发送给 ' + data.sent + ' 个玩家';
      toast('邮件已发送');
    }).catch(function (error) {
      toast(error.message, true);
    }).finally(function () { button.disabled = false; });
  }

  // --------------------------------------------------------------- command

  RENDERERS.command = function () {
    $('view-command').innerHTML =
      '<div class="grid two">' +
        '<div class="card">' +
          '<div class="card-head"><h3>' + icon('command') + '命令</h3>' +
            '<span class="sub">完整权限执行</span></div>' +
          '<label class="field"><span>目标 UID（可选）</span>' +
            '<input type="number" id="cmd-uid" placeholder="留空则不加 @UID 前缀"></label>' +
          '<label class="field"><span>命令内容</span>' +
            '<textarea id="cmd-input" placeholder="give 201 -n 1000&#10;player list&#10;announce send 服务器即将重启"></textarea></label>' +
          '<div class="row">' +
            '<button class="btn primary" id="cmd-run">执行</button>' +
            '<button class="btn ghost sm" data-cmd="player list">玩家列表</button>' +
            '<button class="btn ghost sm" data-cmd="announce send 服务器即将重启">全服公告</button>' +
          '</div>' +
        '</div>' +
        '<div class="card">' +
          '<div class="card-head"><h3>' + icon('terminal') + '输出</h3></div>' +
          '<div class="out" id="cmd-out" style="margin-top:0;min-height:220px">等待执行…</div>' +
        '</div>' +
      '</div>';

    $('cmd-run').addEventListener('click', function () {
      var command = $('cmd-input').value.trim();
      if (!command) { toast('先输入命令', true); return; }
      var uid = parseInt($('cmd-uid').value, 10);
      api('/gm/api/command', { method: 'POST', body: { command: command, uid: isNaN(uid) ? null : uid } })
        .then(function (data) {
          $('cmd-out').textContent = '$ ' + command + '\n' + ((data.output || []).join('\n') || '（无输出）');
        })
        .catch(function (error) {
          $('cmd-out').textContent = '$ ' + command + '\n[错误] ' + error.message;
          toast(error.message, true);
        });
    });

    $('view-command').querySelectorAll('[data-cmd]').forEach(function (button) {
      button.addEventListener('click', function () { $('cmd-input').value = button.dataset.cmd; });
    });
  };

  // --------------------------------------------------------------- builder

  RENDERERS.builder = function () {
    $('view-builder').innerHTML =
      '<div class="grid split">' +
        '<div class="card" style="padding:14px"><div class="tpl-list" id="tpl-list">' +
          '<div class="empty">加载中…</div></div></div>' +
        '<div class="card" id="tpl-form"><div class="empty">从左侧选择一条命令开始</div></div>' +
      '</div>';

    api('/gm/api/templates').then(function (data) {
      state.builder.templates = data.templates;
      state.builder.groups = data.groups;

      var list = $('tpl-list');
      list.innerHTML = data.groups.map(function (group) {
        var items = data.templates.filter(function (t) { return t.group === group; });
        if (!items.length) return '';
        return '<div class="tpl-group">' + esc(group) + '</div>' + items.map(function (t) {
          return '<button class="tpl-item" data-id="' + esc(t.id) + '">' + icon('spark') +
            '<span>' + esc(t.name) + '</span></button>';
        }).join('');
      }).join('');

      list.querySelectorAll('.tpl-item').forEach(function (button) {
        button.addEventListener('click', function () {
          list.querySelectorAll('.tpl-item').forEach(function (other) { other.classList.remove('active'); });
          button.classList.add('active');
          selectTemplate(button.dataset.id);
        });
      });

      // Open on the first template so the form is never an empty panel.
      var first = list.querySelector('.tpl-item');
      if (first) {
        first.classList.add('active');
        selectTemplate(first.dataset.id);
      }
    }).catch(function (error) { toast(error.message, true); });
  };

  function selectTemplate(id) {
    var template = state.builder.templates.filter(function (t) { return t.id === id; })[0];
    if (!template) return;

    state.builder.current = template;
    state.builder.values = {};
    template.fields.forEach(function (field) {
      if (field.default != null) state.builder.values[field.key] = field.default;
    });

    var form = $('tpl-form');
    form.innerHTML =
      '<div class="card-head"><h3>' + icon('builder') + esc(template.name) + '</h3>' +
        '<span class="sub mono">' + esc(template.id) + '</span></div>' +
      (template.description ? '<p class="small muted" style="margin:-6px 0 16px">' + esc(template.description) + '</p>' : '') +
      '<div class="grid two" style="grid-template-columns:1fr 1fr;gap:0 16px">' +
        template.fields.map(renderField).join('') + '</div>' +
      '<div class="preview mono" id="preview">—</div>' +
      '<div class="row" style="margin-top:16px">' +
        '<button class="btn primary" id="tpl-run">运行</button>' +
        '<button class="btn ghost" id="tpl-save">' + icon('plus') + '存为快捷指令</button>' +
        '<button class="btn ghost" id="tpl-copy">复制命令</button>' +
      '</div>';

    form.querySelectorAll('[data-field]').forEach(function (input) {
      var key = input.dataset.field;
      var sync = function () { state.builder.values[key] = input.value; schedulePreview(); };
      input.addEventListener('input', sync);
      input.addEventListener('change', sync);
    });

    form.querySelectorAll('[data-catalog]').forEach(bindCatalog);

    $('tpl-run').addEventListener('click', runFromBuilder);
    $('tpl-save').addEventListener('click', saveFromBuilder);
    $('tpl-copy').addEventListener('click', function () {
      var text = $('preview').textContent;
      if (navigator.clipboard) navigator.clipboard.writeText(text).then(function () { toast('已复制到剪贴板'); });
      else toast(text);
    });

    schedulePreview();
  }

  function renderField(field) {
    var value = state.builder.values[field.key] == null ? '' : state.builder.values[field.key];
    var label = '<span>' + esc(field.label) + (field.required ? ' *' : '') + '</span>';

    if (field.type === 'select') {
      return '<label class="field">' + label + '<select data-field="' + esc(field.key) + '">' +
        (field.options || []).map(function (option) {
          return '<option value="' + esc(option.value) + '"' + (option.value === value ? ' selected' : '') + '>' +
            esc(option.label) + '</option>';
        }).join('') + '</select></label>';
    }

    if (field.type === 'catalog') {
      return '<label class="field">' + label +
        '<input type="text" data-catalog="' + esc(field.catalog) + '" data-field="' + esc(field.key) +
        '" placeholder="搜索名称或 ID" value="' + esc(value) + '" autocomplete="off">' +
        '<div class="catalog-list" hidden></div></label>';
    }

    var type = field.type === 'number' ? 'number' : 'text';
    return '<label class="field">' + label + '<input type="' + type + '" data-field="' + esc(field.key) +
      '" value="' + esc(value) + '" placeholder="' + esc(field.placeholder || '') + '"' +
      (field.min != null ? ' min="' + field.min + '"' : '') +
      (field.max != null ? ' max="' + field.max + '"' : '') + '></label>';
  }

  function bindCatalog(input) {
    var list = input.parentElement.querySelector('.catalog-list');
    var kind = input.dataset.catalog;
    var key = input.dataset.field;

    var search = debounce(function () {
      var query = input.value.trim();
      list.hidden = false;
      list.innerHTML = '<div class="catalog-row">搜索中…</div>';
      api('/gm/api/catalog/' + kind + '?q=' + encodeURIComponent(query)).then(function (data) {
        if (!data.entries.length) {
          list.innerHTML = '<div class="catalog-row">没有匹配项</div>';
          return;
        }
        list.innerHTML = data.entries.map(function (entry) {
          return '<div class="catalog-row" data-id="' + entry.id + '"><span class="i">' + entry.id + '</span>' +
            esc(entry.name) + (entry.type ? '<span class="r">' + esc(entry.type) + '</span>' : '') + '</div>';
        }).join('');
        list.querySelectorAll('.catalog-row[data-id]').forEach(function (row) {
          row.addEventListener('click', function () {
            input.value = row.dataset.id;
            state.builder.values[key] = row.dataset.id;
            list.hidden = true;
            schedulePreview();
          });
        });
      }).catch(function (error) {
        list.innerHTML = '<div class="catalog-row">' + esc(error.message) + '</div>';
      });
    }, 250);

    input.addEventListener('focus', function () { if (!list.innerHTML) search(); });
    input.addEventListener('input', search);
    input.addEventListener('blur', function () { setTimeout(function () { list.hidden = true; }, 180); });
  }

  var schedulePreview = debounce(function () { buildPreview(); }, 280);

  function buildPreview() {
    var template = state.builder.current;
    if (!template) return;

    api('/gm/api/builder/build', {
      method: 'POST',
      body: { templateId: template.id, values: state.builder.values }
    }).then(function (data) {
      var preview = $('preview');
      if (preview) {
        preview.classList.remove('hint');
        preview.textContent = data.command;
      }
      state.builder.values.__command = data.command;
    }).catch(function () {
      var preview = $('preview');
      if (preview) {
        preview.classList.add('hint');
        preview.textContent = '填写必填项后自动生成命令';
      }
      state.builder.values.__command = null;
    });
  }

  function runFromBuilder() {
    var command = state.builder.values.__command;
    if (!command) { toast('命令还不完整', true); return; }
    if (!has('command')) { toast('没有命令台权限', true); return; }

    var uid = prompt('对哪个 UID 执行？（取消则放弃）', state.me.uid || '');
    if (!uid) return;
    api('/gm/api/command', { method: 'POST', body: { command: command, uid: parseInt(uid, 10) } })
      .then(function (data) {
        alert('执行结果：\n' + ((data.output || []).join('\n') || '（无输出）'));
      })
      .catch(function (error) { toast(error.message, true); });
  }

  function saveFromBuilder() {
    var command = state.builder.values.__command;
    if (!command) { toast('命令还不完整', true); return; }
    var name = prompt('快捷指令名称', state.builder.current.name);
    if (!name) return;
    api('/gm/api/quick', {
      method: 'POST',
      body: { name: name, command: command, description: state.builder.current.description || '' }
    }).then(function () {
      toast('已保存到快捷指令');
    }).catch(function (error) { toast(error.message, true); });
  }

  // ---------------------------------------------------------------- manage

  RENDERERS.manage = function () {
    $('view-manage').innerHTML =
      '<div class="card">' +
        '<div class="card-head"><h3>' + icon('plus') + '新增快捷指令</h3>' +
          '<span class="sub">玩家点击后作用于自己的 UID</span></div>' +
        '<div class="grid" style="grid-template-columns:1fr 1.4fr 1.4fr auto;gap:10px;align-items:end">' +
          '<label class="field" style="margin:0"><span>名称</span>' +
            '<input type="text" id="qc-name" placeholder="+1000 原石"></label>' +
          '<label class="field" style="margin:0"><span>命令</span>' +
            '<input type="text" id="qc-command" placeholder="give 201 -n 1000"></label>' +
          '<label class="field" style="margin:0"><span>说明（可选）</span>' +
            '<input type="text" id="qc-desc" placeholder="每个账号限领一次"></label>' +
          '<button class="btn primary" id="qc-add" style="margin-bottom:16px">添加</button>' +
        '</div>' +
      '</div>' +
      '<div class="card" style="margin-top:16px;padding:0;overflow:hidden">' +
        '<div class="table-wrap" style="border:0;border-radius:0"><table>' +
        '<thead><tr><th>名称</th><th>命令</th><th>说明</th><th style="width:90px">启用</th><th style="width:80px"></th></tr></thead>' +
        '<tbody id="qc-rows"><tr><td colspan="5" class="empty">加载中…</td></tr></tbody></table></div>' +
      '</div>';

    $('qc-add').addEventListener('click', function () {
      var name = $('qc-name').value.trim();
      var command = $('qc-command').value.trim();
      if (!name || !command) { toast('名称和命令都要填', true); return; }
      api('/gm/api/quick', {
        method: 'POST',
        body: { name: name, command: command, description: $('qc-desc').value.trim() }
      }).then(function () {
        $('qc-name').value = '';
        $('qc-command').value = '';
        $('qc-desc').value = '';
        loadQuickRows();
      }).catch(function (error) { toast(error.message, true); });
    });

    loadQuickRows();
  };

  function loadQuickRows() {
    api('/gm/api/quick').then(function (data) {
      var body = $('qc-rows');
      if (!data.commands.length) {
        body.innerHTML = '<tr><td colspan="5" class="empty">还没有快捷指令</td></tr>';
        return;
      }
      body.innerHTML = data.commands.map(function (command) {
        return '<tr data-id="' + esc(command.id) + '">' +
          '<td>' + esc(command.name) + '</td>' +
          '<td><code class="small">' + esc(command.command) + '</code></td>' +
          '<td class="muted small">' + esc(command.description) + '</td>' +
          '<td><input type="checkbox" class="qc-enabled" style="accent-color:#7c5cff"' +
            (command.enabled ? ' checked' : '') + '></td>' +
          '<td><button class="btn sm ghost qc-del" title="删除">' + icon('trash') + '</button></td></tr>';
      }).join('');

      body.querySelectorAll('tr[data-id]').forEach(function (tr) {
        var id = tr.dataset.id;
        tr.querySelector('.qc-enabled').addEventListener('change', function (event) {
          api('/gm/api/quick/' + id, { method: 'PUT', body: { enabled: event.target.checked } })
            .then(function () { toast('已更新'); })
            .catch(function (error) { toast(error.message, true); });
        });
        tr.querySelector('.qc-del').addEventListener('click', function () {
          if (!confirm('删除这条快捷指令？')) return;
          api('/gm/api/quick/' + id, { method: 'DELETE' })
            .then(loadQuickRows)
            .catch(function (error) { toast(error.message, true); });
        });
      });
    }).catch(function (error) { toast(error.message, true); });
  }

  // ----------------------------------------------------------------- users

  var PERMISSIONS = [
    ['quick', '快捷指令'], ['players', '玩家'], ['mail', '邮件'],
    ['command', '命令台'], ['quick.manage', '快捷指令管理'], ['users', '用户管理']
  ];

  RENDERERS.users = function () {
    $('view-users').innerHTML =
      '<div class="card" style="padding:0;overflow:hidden">' +
        '<div style="padding:18px 20px 0"><div class="card-head" style="margin-bottom:12px">' +
          '<h3>' + icon('users') + '账号与权限</h3>' +
          '<span class="sub">勾选的权限会叠加在角色默认权限之上</span></div></div>' +
        '<div class="table-wrap" style="border:0;border-radius:0"><table>' +
        '<thead><tr><th>账号</th><th style="width:100px">UID</th><th style="width:130px">角色</th>' +
        '<th>额外权限</th><th style="width:80px">启用</th><th style="width:90px"></th></tr></thead>' +
        '<tbody id="user-rows"><tr><td colspan="6" class="empty">加载中…</td></tr></tbody></table></div>' +
      '</div>';

    api('/gm/api/users').then(function (data) {
      var body = $('user-rows');
      if (!data.users.length) {
        body.innerHTML = '<tr><td colspan="6" class="empty">还没有注册用户</td></tr>';
        return;
      }
      body.innerHTML = data.users.map(function (user) {
        return '<tr data-user="' + esc(user.username) + '">' +
          '<td><div class="cell-user"><div class="avatar">' + esc(initials(user.username)) + '</div>' +
            '<div>' + esc(user.username) + '<div class="small muted">' + esc(roleLabel(user.role)) + '</div></div></div></td>' +
          '<td class="mono small">' + (user.uid || '—') + '</td>' +
          '<td>' + (user.role === 'OWNER'
            ? '<span class="tag violet">服主</span>'
            : '<select class="u-role">' + data.roles.map(function (role) {
                return '<option value="' + role + '"' + (role === user.role ? ' selected' : '') + '>' +
                  esc(roleLabel(role)) + '</option>';
              }).join('') + '</select>') + '</td>' +
          '<td><div class="perm-grid">' + PERMISSIONS.map(function (permission) {
            var extras = user.extraPermissions || [];
            var checked = extras.indexOf(permission[0]) >= 0;
            return '<label class="perm-chip' + (checked ? ' checked' : '') + '">' +
              '<input type="checkbox" class="u-perm" value="' + permission[0] + '"' + (checked ? ' checked' : '') + '>' +
              permission[1] + '</label>';
          }).join('') + '</div></td>' +
          '<td><input type="checkbox" class="u-enabled" style="accent-color:#b9f18d"' +
            (user.enabled ? ' checked' : '') + '></td>' +
          '<td><button class="btn sm u-save">保存</button></td></tr>';
      }).join('');

      body.querySelectorAll('tr[data-user]').forEach(function (tr) {
        tr.querySelectorAll('.perm-chip input').forEach(function (input) {
          input.addEventListener('change', function () {
            input.parentElement.classList.toggle('checked', input.checked);
          });
        });

        tr.querySelector('.u-save').addEventListener('click', function () {
          var permissions = [];
          tr.querySelectorAll('.u-perm:checked').forEach(function (input) { permissions.push(input.value); });

          var roleSelect = tr.querySelector('.u-role');
          var payload = { permissions: permissions, enabled: tr.querySelector('.u-enabled').checked };
          if (roleSelect) payload.role = roleSelect.value;

          api('/gm/api/users/' + encodeURIComponent(tr.dataset.user), {
            method: 'PATCH',
            body: payload
          }).then(function () { toast('已保存'); })
            .catch(function (error) { toast(error.message, true); });
        });
      });
    }).catch(function (error) { toast(error.message, true); });
  };

  // ------------------------------------------------------------------ boot

  if (state.token) {
    api('/gm/api/me').then(function (me) {
      enterApp({ username: me.username, role: me.role, uid: me.uid, permissions: me.permissions });
    }).catch(function () { showAuth('login'); });
  } else {
    showAuth('login');
  }
})();
