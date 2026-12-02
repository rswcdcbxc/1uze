/* 1uze GM panel. Plain ES2017, no build step, no external assets. */
(function () {
  'use strict';

  var TOKEN_KEY = 'astaps-gm-token';
  var state = {
    token: localStorage.getItem(TOKEN_KEY) || '',
    me: null,
    view: '',
    players: [],
    selectedPlayer: null,
    builder: { templates: [], groups: [], current: null, values: {}, catalogs: {} }
  };

  // ---------------------------------------------------------------- helpers

  function $(id) { return document.getElementById(id); }

  function esc(value) {
    return String(value == null ? '' : value).replace(/[&<>"']/g, function (ch) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch];
    });
  }

  function fmtTime(ms) {
    if (!ms) return '—';
    var d = new Date(Number(ms));
    return d.toLocaleString('zh-CN', { hour12: false });
  }

  function toast(message, bad) {
    var node = $('toast');
    node.textContent = message;
    node.classList.toggle('bad', !!bad);
    node.classList.add('show');
    clearTimeout(node._timer);
    node._timer = setTimeout(function () { node.classList.remove('show'); }, 3000);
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

  // ------------------------------------------------------------------- auth

  function showAuth(which) {
    $('app').hidden = true;
    $('view-login').hidden = which !== 'login';
    $('view-register').hidden = which !== 'register';
    if (which === 'login') setTimeout(function () { $('login-password').focus(); }, 30);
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
    $('who').innerHTML =
      '<b>' + esc(me.username) + '</b> · ' + esc(roleLabel(me.role)) +
      (me.uid ? '<br>UID ' + me.uid : '') +
      (me.owner ? '<br><span class="tag gold">控制台管理员</span>' : '');
    buildNav();
    showView(firstView());
  }

  function roleLabel(role) {
    return { OWNER: '主管理', ADMIN: '管理员', PLAYER: '玩家' }[role] || role;
  }

  function has(permission) {
    if (!state.me) return false;
    if (state.me.owner) return true;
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

  $('logout').addEventListener('click', function () { logout(false); });
  $('to-register').addEventListener('click', function () { showAuth('register'); });
  $('to-login').addEventListener('click', function () { showAuth('login'); });

  // --------------------------------------------------------------- register

  var registration = { challengeId: null, uid: 0, username: '' };

  $('register-form').addEventListener('submit', function (event) {
    event.preventDefault();
    $('reg-error').textContent = '';

    if (!registration.challengeId) {
      registration.username = $('reg-username').value.trim();
      api('/gm/api/register/start', {
        method: 'POST',
        body: {
          username: registration.username,
          password: $('reg-password').value,
          uid: parseInt($('reg-uid').value, 10) || 0
        }
      }).then(function (data) {
        registration.challengeId = data.challengeId;
        registration.uid = data.uid;
        $('reg-sent').innerHTML =
          '验证码已发送到 <b>UID ' + data.uid + '</b> 的游戏内邮箱，' +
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
    { id: 'overview', label: '概 览', permission: null, staffOnly: true },
    { id: 'quick', label: '快捷指令', permission: 'quick' },
    { id: 'players', label: '玩 家', permission: 'players' },
    { id: 'mail', label: '邮 件', permission: 'mail' },
    { id: 'command', label: '命令台', permission: 'command' },
    { id: 'builder', label: '命令生成器', permission: 'quick.manage' },
    { id: 'manage', label: '快捷指令管理', permission: 'quick.manage' },
    { id: 'users', label: '用户管理', permission: 'users' }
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
    nav.innerHTML = '';
    VIEWS.filter(canSee).forEach(function (view) {
      var button = document.createElement('button');
      button.dataset.view = view.id;
      button.textContent = view.label;
      button.addEventListener('click', function () { showView(view.id); });
      nav.appendChild(button);
    });
  }

  function showView(id) {
    state.view = id;
    VIEWS.forEach(function (view) { $('view-' + view.id).hidden = view.id !== id; });
    Array.prototype.forEach.call($('nav').children, function (button) {
      button.classList.toggle('active', button.dataset.view === id);
    });
    RENDERERS[id]();
  }

  // ---------------------------------------------------------------- render

  var RENDERERS = {};

  RENDERERS.overview = function () {
    var view = $('view-overview');
    view.innerHTML = '<div class="view-head"><h2>服务概览</h2><span class="hint" id="ov-time"></span></div>' +
      '<div class="stats" id="ov-stats"></div><div class="card" id="ov-me" style="margin-top:14px"></div>';

    api('/gm/api/overview').then(function (data) {
      $('ov-time').textContent = '更新于 ' + new Date().toLocaleTimeString('zh-CN', { hour12: false });
      var max = data.maxPlayers > 0 ? data.maxPlayers : '∞';
      $('ov-stats').innerHTML =
        stat('游戏版本', esc(data.version)) +
        stat('在线旅行者', data.online) +
        stat('人数上限', max) +
        stat('网页账号', data.accounts);
      $('ov-me').innerHTML = '<h3>当前账号</h3>' +
        '<dl class="kv"><dt>用户名</dt><dd>' + esc(state.me.username) + '</dd>' +
        '<dt>身份</dt><dd>' + esc(roleLabel(state.me.role)) + '</dd>' +
        '<dt>绑定 UID</dt><dd>' + (state.me.uid || '—') + '</dd>' +
        '<dt>权限</dt><dd>' + (state.me.owner ? '全部' : esc((state.me.permissions || []).join(' / '))) + '</dd></dl>';
    }).catch(function (error) { toast(error.message, true); });
  };

  function stat(label, value) {
    return '<div class="stat"><div class="k">' + esc(label) + '</div><div class="v">' + value + '</div></div>';
  }

  // ------------------------------------------------------------ quick page

  RENDERERS.quick = function () {
    var view = $('view-quick');
    var staff = state.me && state.me.role !== 'PLAYER';

    view.innerHTML =
      '<div class="view-head"><h2>快捷指令</h2><span class="hint">' +
      (staff ? '管理员可选择目标 UID' : '点击即作用于你绑定的 UID') +
      '</span></div>' +
      (staff ? '<div class="card"><div class="row"><input type="number" id="quick-uid" placeholder="目标 UID" value="' + (state.me.uid || '') + '"><button class="btn primary shrink" id="quick-refresh">刷新列表</button></div></div>' : '') +
      '<div id="quick-list" style="margin-top:14px"></div>' +
      '<div class="out" id="quick-out" hidden></div>';

    if (staff) $('quick-refresh').addEventListener('click', RENDERERS.quick);

    api('/gm/api/quick').then(function (data) {
      var list = $('quick-list');
      if (!data.commands.length) {
        list.innerHTML = '<div class="card empty">还没有可用的快捷指令' +
          (data.canManage ? '，去「快捷指令管理」添加一条。' : '，请联系管理员。') + '</div>';
        return;
      }

      list.innerHTML = '<div class="quick-grid">' + data.commands.map(function (command) {
        return '<button class="quick-card" data-id="' + esc(command.id) + '"' + (command.enabled ? '' : ' disabled') + '>' +
          '<div class="t">' + esc(command.name) + '</div>' +
          (command.description ? '<div class="d">' + esc(command.description) + '</div>' : '') +
          '<div class="c">' + esc(command.command) + '</div>' +
          '</button>';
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
      out.textContent = '已对 UID ' + data.uid + ' 执行：\n' + ((data.output || []).join('\n') || '（无输出）');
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
    var view = $('view-players');
    view.innerHTML =
      '<div class="view-head"><h2>玩家管理</h2><span class="hint">UID 可查离线玩家，昵称只匹配在线</span></div>' +
      '<div class="card"><div class="row"><input type="text" id="player-query" placeholder="UID 或昵称，留空列出在线玩家">' +
      '<button class="btn primary shrink" id="player-search">搜索</button></div></div>' +
      '<div class="players" style="margin-top:14px">' +
      '<div class="card" style="padding:0;overflow:hidden"><table><thead><tr><th>UID</th><th>昵称</th><th>等级</th><th>世界</th><th>状态</th></tr></thead>' +
      '<tbody id="player-rows"><tr><td colspan="5" class="empty">还没有数据</td></tr></tbody></table></div>' +
      '<div class="card detail" id="player-detail"><p class="empty">选择左侧玩家</p></div></div>';

    $('player-search').addEventListener('click', searchPlayers);
    $('player-query').addEventListener('keydown', function (event) {
      if (event.key === 'Enter') searchPlayers();
    });
    searchPlayers();
  };

  function searchPlayers() {
    var query = ($('player-query') || {}).value || '';
    api('/gm/api/players?q=' + encodeURIComponent(query.trim())).then(function (data) {
      var body = $('player-rows');
      if (!data.players.length) {
        body.innerHTML = '<tr><td colspan="5" class="empty">没有匹配的玩家</td></tr>';
        return;
      }
      body.innerHTML = data.players.map(function (row) {
        return '<tr data-uid="' + row.uid + '"><td>' + row.uid + '</td><td>' + esc(row.nickname) +
          '</td><td>' + row.level + '</td><td>' + row.worldLevel + '</td><td><span class="dot' +
          (row.online ? ' on' : '') + '"></span>' + (row.online ? '在线' : '离线') + '</td></tr>';
      }).join('');
      body.querySelectorAll('tr[data-uid]').forEach(function (tr) {
        tr.addEventListener('click', function () { openPlayer(tr.dataset.uid); });
      });
    }).catch(function (error) { toast(error.message, true); });
  }

  function openPlayer(uid) {
    api('/gm/api/players/' + uid).then(function (data) {
      var account = data.account || {};
      var actions = [];
      if (has('command')) {
        actions.push(['give 201 -n 1000', '+1000 原石'], ['give 202 -n 100000', '+10w 摩拉'],
          ['give 201 -n 10000', '+1w 原石'], ['kick', '踢下线'], ['unban', '解除封禁']);
      }
      if (has('mail')) actions.push(['__mail__', '发送邮件']);

      $('player-detail').innerHTML =
        '<p class="name">' + esc(data.nickname || '—') + '</p>' +
        '<p class="uid">UID ' + data.uid + ' · ' + (data.online ? '在线' : '离线') + '</p>' +
        '<dl class="kv"><dt>冒险等级</dt><dd>' + data.level + '</dd><dt>世界等级</dt><dd>' + data.worldLevel +
        '</dd><dt>账号</dt><dd>' + esc(account.username || '—') + '</dd><dt>状态</dt><dd>' +
        (account.banned ? '<span class="tag bad">已封禁</span>' : '<span class="tag ok">正常</span>') +
        '</dd><dt>签名</dt><dd>' + esc(data.signature || '—') + '</dd></dl>' +
        (actions.length ? '<h3>快捷操作</h3><div class="actions">' + actions.map(function (action) {
          return '<button class="btn sm" data-cmd="' + esc(action[0]) + '">' + esc(action[1]) + '</button>';
        }).join('') + '</div>' : '') +
        '<div class="out" id="player-out" hidden></div>';

      $('player-detail').querySelectorAll('[data-cmd]').forEach(function (button) {
        button.addEventListener('click', function () {
          var command = button.dataset.cmd;
          if (command === '__mail__') {
            showView('mail');
            $('mail-uid').value = data.uid;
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
    var view = $('view-mail');
    view.innerHTML =
      '<div class="view-head"><h2>发送邮件</h2><span class="hint">收件人填 0 表示全服</span></div>' +
      '<div class="card"><div class="grid-2">' +
      '<label class="field"><span>收件人 UID</span><input type="number" id="mail-uid" value="0" min="0"></label>' +
      '<label class="field"><span>发件人</span><input type="text" id="mail-sender" placeholder="可选"></label></div>' +
      '<label class="field"><span>标题</span><input type="text" id="mail-title" maxlength="80"></label>' +
      '<label class="field"><span>正文</span><textarea id="mail-body"></textarea></label>' +
      '<h3 style="margin-top:18px">附件</h3><div id="mail-items"></div>' +
      '<button class="btn sm" id="mail-add" style="margin-top:10px">+ 添加附件</button>' +
      '<div class="row" style="margin-top:18px"><button class="btn primary shrink" id="mail-send">发送邮件</button>' +
      '<span class="hint" style="flex:1">201 原石 / 202 摩拉 / 223 纠缠之缘</span></div>' +
      '<div class="out" id="mail-out" hidden></div></div>';

    $('mail-add').addEventListener('click', function () { addAttachmentRow(); });
    $('mail-send').addEventListener('click', sendMail);
    addAttachmentRow();
  };

  function addAttachmentRow(id, count, level) {
    var row = document.createElement('div');
    row.className = 'row';
    row.style.cssText = 'gap:8px;margin-bottom:8px';
    row.innerHTML =
      '<input type="number" class="item-id" placeholder="物品 ID" style="flex:1 1 110px" value="' + (id || '') + '">' +
      '<input type="number" class="item-count" placeholder="数量" style="flex:1 1 90px" value="' + (count || 1) + '">' +
      '<input type="number" class="item-level" placeholder="等级" style="flex:1 1 90px" value="' + (level || 1) + '">' +
      '<button class="btn sm shrink" type="button">移除</button>';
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
      out.textContent = '已发送给 ' + data.sent + ' 个玩家';
      toast('邮件已发送');
    }).catch(function (error) {
      toast(error.message, true);
    }).finally(function () { button.disabled = false; });
  }

  // --------------------------------------------------------------- command

  RENDERERS.command = function () {
    var view = $('view-command');
    view.innerHTML =
      '<div class="view-head"><h2>命令台</h2><span class="hint">与游戏内 GM 指令一致，控制台权限执行</span></div>' +
      '<div class="card"><div class="row"><label class="field" style="flex:0 0 200px;margin:0">' +
      '<span>目标 UID（可选）</span><input type="number" id="cmd-uid" placeholder="留空则不加 @UID"></label></div>' +
      '<label class="field" style="margin-top:12px"><span>命令</span><textarea id="cmd-input" placeholder="give 201 -n 1000"></textarea></label>' +
      '<div class="row"><button class="btn primary shrink" id="cmd-run">执行</button>' +
      '<button class="btn shrink" data-cmd="player list">玩家列表</button>' +
      '<button class="btn shrink" data-cmd="announce send 服务器即将重启">全服公告</button></div>' +
      '<div class="out" id="cmd-out" hidden></div></div>';

    $('cmd-run').addEventListener('click', function () {
      var command = $('cmd-input').value.trim();
      if (!command) { toast('先输入命令', true); return; }
      var uid = parseInt($('cmd-uid').value, 10);
      api('/gm/api/command', { method: 'POST', body: { command: command, uid: isNaN(uid) ? null : uid } })
        .then(function (data) {
          var out = $('cmd-out');
          out.hidden = false;
          out.textContent = '$ ' + command + '\n' + ((data.output || []).join('\n') || '（无输出）');
        })
        .catch(function (error) {
          var out = $('cmd-out');
          out.hidden = false;
          out.textContent = '$ ' + command + '\n[错误] ' + error.message;
          toast(error.message, true);
        });
    });

    view.querySelectorAll('[data-cmd]').forEach(function (button) {
      button.addEventListener('click', function () { $('cmd-input').value = button.dataset.cmd; });
    });
  };

  // --------------------------------------------------------------- builder

  RENDERERS.builder = function () {
    var view = $('view-builder');
    view.innerHTML =
      '<div class="view-head"><h2>命令生成器</h2><span class="hint">选模板 → 填参数 → 运行或存为快捷指令</span></div>' +
      '<div class="builder"><div class="card" style="padding:12px"><div class="tpl-list" id="tpl-list"></div></div>' +
      '<div class="card" id="tpl-form"><p class="empty">从左侧选择一条命令</p></div></div>';

    api('/gm/api/templates').then(function (data) {
      state.builder.templates = data.templates;
      state.builder.groups = data.groups;

      var list = $('tpl-list');
      list.innerHTML = data.groups.map(function (group) {
        var items = data.templates.filter(function (t) { return t.group === group; });
        if (!items.length) return '';
        return '<div class="tpl-group">' + esc(group) + '</div>' + items.map(function (t) {
          return '<button class="tpl-item" data-id="' + esc(t.id) + '">' + esc(t.name) + '</button>';
        }).join('');
      }).join('');

      list.querySelectorAll('.tpl-item').forEach(function (button) {
        button.addEventListener('click', function () {
          list.querySelectorAll('.tpl-item').forEach(function (other) { other.classList.remove('active'); });
          button.classList.add('active');
          selectTemplate(button.dataset.id);
        });
      });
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
    form.innerHTML = '<h3>' + esc(template.name) + '</h3>' +
      (template.description ? '<p class="hint" style="margin:-6px 0 14px">' + esc(template.description) + '</p>' : '') +
      template.fields.map(renderField).join('') +
      '<div class="preview" id="preview">—</div>' +
      '<div class="row" style="margin-top:14px">' +
      '<button class="btn primary shrink" id="tpl-run">运行</button>' +
      '<button class="btn shrink" id="tpl-save">保存为快捷指令</button>' +
      '<button class="btn shrink" id="tpl-copy">复制命令</button></div>';

    form.querySelectorAll('[data-field]').forEach(function (input) {
      var key = input.dataset.field;
      input.addEventListener('input', function () {
        state.builder.values[key] = input.value;
        schedulePreview();
      });
      input.addEventListener('change', function () {
        state.builder.values[key] = input.value;
        schedulePreview();
      });
    });

    form.querySelectorAll('[data-catalog]').forEach(function (input) {
      bindCatalog(input);
    });

    $('tpl-run').addEventListener('click', runFromBuilder);
    $('tpl-save').addEventListener('click', saveFromBuilder);
    $('tpl-copy').addEventListener('click', function () {
      var text = $('preview').textContent;
      if (navigator.clipboard) navigator.clipboard.writeText(text).then(function () { toast('已复制'); });
      else toast(text);
    });

    schedulePreview(true);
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
            esc(entry.name) + (entry.type ? ' <span class="tag">' + esc(entry.type) + '</span>' : '') + '</div>';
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

  function buildPreview(immediate) {
    var template = state.builder.current;
    if (!template) return;

    api('/gm/api/builder/build', {
      method: 'POST',
      body: { templateId: template.id, values: state.builder.values }
    }).then(function (data) {
      var preview = $('preview');
      if (preview) preview.textContent = data.command;
      state.builder.values.__command = data.command;
    }).catch(function (error) {
      var preview = $('preview');
      if (preview) preview.textContent = '⚠ ' + error.message;
      state.builder.values.__command = null;
    });
  }

  function runFromBuilder() {
    var command = state.builder.values.__command;
    if (!command) { toast('命令还不完整', true); return; }
    if (!has('command')) { toast('没有命令台权限', true); return; }

    var uid = prompt('对哪个 UID 执行？（留空取消）', state.me.uid || '');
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
    var name = state.builder.current.name;
    var prompt1 = prompt('快捷指令名称', name);
    if (!prompt1) return;
    api('/gm/api/quick', {
      method: 'POST',
      body: { name: prompt1, command: command, description: state.builder.current.description || '' }
    }).then(function () {
      toast('已保存到快捷指令');
    }).catch(function (error) { toast(error.message, true); });
  }

  // ---------------------------------------------------------------- manage

  RENDERERS.manage = function () {
    var view = $('view-manage');
    view.innerHTML =
      '<div class="view-head"><h2>快捷指令管理</h2><span class="hint">玩家点击后作用于自己的 UID</span></div>' +
      '<div class="card"><div class="row"><input type="text" id="qc-name" placeholder="名称，例如 +1000 原石">' +
      '<input type="text" id="qc-command" placeholder="命令，例如 give 201 -n 1000">' +
      '<input type="text" id="qc-desc" placeholder="说明（可选）">' +
      '<button class="btn primary shrink" id="qc-add">添加</button></div></div>' +
      '<div class="card" style="padding:0;margin-top:14px;overflow:hidden">' +
      '<table><thead><tr><th>名称</th><th>命令</th><th>说明</th><th>启用</th><th></th></tr></thead>' +
      '<tbody id="qc-rows"><tr><td colspan="5" class="empty">加载中…</td></tr></tbody></table></div>';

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
        return '<tr data-id="' + esc(command.id) + '"><td>' + esc(command.name) + '</td>' +
          '<td><code>' + esc(command.command) + '</code></td>' +
          '<td>' + esc(command.description) + '</td>' +
          '<td><input type="checkbox" class="qc-enabled"' + (command.enabled ? ' checked' : '') + '></td>' +
          '<td><button class="btn sm qc-del">删除</button></td></tr>';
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
    var view = $('view-users');
    view.innerHTML =
      '<div class="view-head"><h2>用户管理</h2><span class="hint">提升角色或单独开权限</span></div>' +
      '<div class="card" style="padding:0;overflow:hidden"><table><thead><tr>' +
      '<th>用户名</th><th>UID</th><th>角色</th><th>附加权限</th><th>启用</th><th></th></tr></thead>' +
      '<tbody id="user-rows"><tr><td colspan="6" class="empty">加载中…</td></tr></tbody></table></div>';

    api('/gm/api/users').then(function (data) {
      var body = $('user-rows');
      if (!data.users.length) {
        body.innerHTML = '<tr><td colspan="6" class="empty">还没有注册用户</td></tr>';
        return;
      }
      body.innerHTML = data.users.map(function (user) {
        return '<tr data-user="' + esc(user.username) + '">' +
          '<td>' + esc(user.username) + '</td><td>' + (user.uid || '—') + '</td>' +
          '<td><select class="u-role">' + data.roles.map(function (role) {
            return '<option value="' + role + '"' + (role === user.role ? ' selected' : '') + '>' +
              roleLabel(role) + '</option>';
          }).join('') + '</select></td>' +
          '<td><div class="perm-grid">' + PERMISSIONS.map(function (permission) {
            var checked = (user.permissions || []).indexOf(permission[0]) >= 0;
            return '<label class="perm-chip' + (checked ? ' checked' : '') + '">' +
              '<input type="checkbox" class="u-perm" value="' + permission[0] + '"' + (checked ? ' checked' : '') + '>' +
              permission[1] + '</label>';
          }).join('') + '</div></td>' +
          '<td><input type="checkbox" class="u-enabled"' + (user.enabled ? ' checked' : '') + '></td>' +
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

          api('/gm/api/users/' + encodeURIComponent(tr.dataset.user), {
            method: 'PATCH',
            body: {
              role: tr.querySelector('.u-role').value,
              permissions: permissions,
              enabled: tr.querySelector('.u-enabled').checked
            }
          }).then(function () { toast('已保存'); })
            .catch(function (error) { toast(error.message, true); });
        });
      });
    }).catch(function (error) { toast(error.message, true); });
  };

  // ------------------------------------------------------------------ boot

  if (state.token) {
    api('/gm/api/me').then(function (me) {
      enterApp({ username: me.username, role: me.role, uid: me.uid, permissions: me.permissions, owner: me.owner });
    }).catch(function () {
      showAuth('login');
    });
  } else {
    showAuth('login');
  }
})();
