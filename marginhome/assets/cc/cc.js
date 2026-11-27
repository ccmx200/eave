(function () {
  'use strict';

  var bridge = window.Eave || null;

  function call(name) {
    if (!bridge || typeof bridge[name] !== 'function') return;
    try {
      bridge[name].apply(bridge, Array.prototype.slice.call(arguments, 1));
    } catch (e) { /* ignore */ }
  }

  function $(id) { return document.getElementById(id); }

  function pad(n) { return n < 10 ? '0' + n : '' + n; }

  function fmt(ms) {
    if (!ms || ms < 0) return '0:00';
    var s = Math.floor(ms / 1000);
    var m = Math.floor(s / 60);
    var r = s % 60;
    return m + ':' + (r < 10 ? '0' + r : r);
  }

  var S = {
    volume: 0,
    volumeMax: 100,
    brightness: 50,
    music: { title: '', artist: '', playing: false, pos: 0, dur: 0 },
    tiles: {}
  };

  var baseAt = 0;
  var dragging = { volume: 0, brightness: 0 };

  // ── 时钟 ───────────────────────────────────────────────
  function setClock() {
    var d = new Date();
    var wd = ['日', '一', '二', '三', '四', '五', '六'][d.getDay()];
    $('time').textContent = pad(d.getHours()) + ':' + pad(d.getMinutes());
    $('date').textContent = (d.getMonth() + 1) + '月' + d.getDate() + '日 星期' + wd;
  }
  setClock();
  setInterval(setClock, 1000);

  // ── 滑条 ───────────────────────────────────────────────
  function parts(root) {
    var track = root.querySelector('.strack');
    return {
      root: root,
      track: track,
      fill: track.querySelector('.sfill'),
      thumb: track.querySelector('.sthumb'),
      val: root.querySelector('.sval span')
    };
  }

  var SP = {
    brightness: parts($('slBrightness')),
    volume: parts($('slVolume'))
  };

  function paint(sp, f) {
    f = Math.max(0, Math.min(1, f));
    var pct = f * 100;
    sp.fill.style.height = pct + '%';
    var h = sp.track.clientHeight;
    var cy = Math.max(12, Math.min(h - 12, h * f));
    sp.thumb.style.bottom = (cy - 12) + 'px';
    sp.val.textContent = Math.round(pct) + '%';
  }

  function apply(name, value, max) {
    if (Date.now() < dragging[name]) return;
    paint(SP[name], (value || 0) / Math.max(1, max || 100));
  }

  function bindSlider(name, max) {
    var sp = SP[name];
    var lastSend = 0;

    function point(e) {
      if (e.touches && e.touches.length) return e.touches[0];
      if (e.changedTouches && e.changedTouches.length) return e.changedTouches[0];
      return e;
    }

    function frac(e) {
      var r = sp.track.getBoundingClientRect();
      var p = point(e);
      var y = (p && typeof p.clientY === 'number') ? p.clientY : r.bottom;
      return Math.max(0, Math.min(1, (r.bottom - y) / Math.max(1, r.height)));
    }

    function send(f, force) {
      var now = Date.now();
      if (!force && now - lastSend < 60) return;
      lastSend = now;
      var maxv = name === 'volume' ? (S.volumeMax || 100) : 100;
      var v = Math.round(f * maxv);
      if (name === 'volume') S.volume = v; else S.brightness = v;
      call(name === 'volume' ? 'setVolume' : 'setBrightness', v);
    }

    function down(e) {
      e.preventDefault();
      sp.root.classList.add('active');
      dragging[name] = Date.now() + 1500;
      var f = frac(e);
      paint(sp, f);
      send(f, true);
    }

    function move(e) {
      if (!sp.root.classList.contains('active')) return;
      e.preventDefault();
      dragging[name] = Date.now() + 1500;
      var f = frac(e);
      paint(sp, f);
      send(f, false);
    }

    function up(e) {
      if (!sp.root.classList.contains('active')) return;
      sp.root.classList.remove('active');
      var f = frac(e);
      paint(sp, f);
      send(f, true);
      dragging[name] = Date.now() + 400;
    }

    sp.track.addEventListener('touchstart', down, { passive: false });
    sp.track.addEventListener('touchmove', move, { passive: false });
    sp.track.addEventListener('touchend', up);
    sp.track.addEventListener('touchcancel', up);

    // 桌面 / 调试用鼠标
    sp.track.addEventListener('mousedown', function (e) {
      down(e);
      function mm(ev) { move(ev); }
      function mu(ev) {
        up(ev);
        document.removeEventListener('mousemove', mm);
        document.removeEventListener('mouseup', mu);
      }
      document.addEventListener('mousemove', mm);
      document.addEventListener('mouseup', mu);
    });
  }

  bindSlider('brightness', 100);
  bindSlider('volume', 100);

  // ── 媒体 ───────────────────────────────────────────────
  function currentPos() {
    var m = S.music || {};
    var pos = m.pos || 0;
    if (m.playing && baseAt) pos += Date.now() - baseAt;
    if (m.dur > 0) pos = Math.min(pos, m.dur);
    return pos;
  }

  function renderProgress(updateElapsed) {
    var m = S.music || {};
    var dur = m.dur || 0;
    var pos = currentPos();
    $('pfill').style.width = (dur > 0 ? (pos / dur) * 100 : 0) + '%';
    if (updateElapsed) $('elapsed').textContent = fmt(pos);
  }

  setInterval(function () {
    if (S.music && S.music.playing) renderProgress(true);
  }, 500);

  function renderMusic() {
    var m = S.music || {};
    var has = !!(m.title && m.title.length);
    $('title').textContent = has ? m.title : '未播放';
    $('artist').textContent = has ? (m.artist || '檐下音乐') : '点按卡片打开播放器';

    var eb = $('eyebrow');
    if (m.playing) {
      eb.textContent = 'NOW PLAYING';
      eb.classList.remove('paused');
    } else if (has) {
      eb.textContent = '已暂停';
      eb.classList.add('paused');
    } else {
      eb.textContent = '檐下音乐';
      eb.classList.add('paused');
    }

    $('play').classList.toggle('playing', !!m.playing);
    $('total').textContent = fmt(m.dur || 0);
    renderProgress(true);

    if (m.art !== undefined) {
      var cover = $('cover');
      var art = $('art');
      if (m.art) {
        art.src = m.art;
        cover.classList.add('hasArt');
      } else {
        art.removeAttribute('src');
        cover.classList.remove('hasArt');
      }
    }
  }

  $('prev').addEventListener('click', function () { call('music', 'prev'); });
  $('next').addEventListener('click', function () { call('music', 'next'); });
  $('play').addEventListener('click', function () {
    var m = S.music || {};
    call('music', m.playing ? 'pause' : 'resume');
  });

  $('media').addEventListener('click', function (e) {
    if (e.target.closest('button')) return;
    call('open', 'music');
  });

  // ── 磁贴 ───────────────────────────────────────────────
  function renderTiles() {
    var list = document.querySelectorAll('.tile');
    for (var i = 0; i < list.length; i++) {
      var t = list[i];
      var k = t.getAttribute('data-key');
      if (k === 'assistant') t.classList.toggle('on', !!S.tiles.assistant);
      else if (k === 'nightVol' || k === 'autoQueue' || k === 'dim') {
        t.classList.toggle('on', !!S.tiles[k]);
      }
    }
  }

  var tiles = document.querySelectorAll('.tile');
  for (var i = 0; i < tiles.length; i++) {
    (function (t) {
      t.addEventListener('click', function () {
        var k = t.getAttribute('data-key');
        if (k === 'assistant') { call('open', 'assistant'); return; }
        if (k === 'music' || k === 'settings' || k === 'apps' || k === 'about') {
          call('open', k);
          return;
        }
        var on = !t.classList.contains('on');
        t.classList.toggle('on', on);
        call('toggle', k, on);
      });
    })(tiles[i]);
  }

  // ── 顶部按钮 / 空白处关闭 ─────────────────────────────
  $('btnClose').addEventListener('click', function () { call('close'); });
  $('btnSettings').addEventListener('click', function () {
    if (longPressed) { longPressed = false; return; }
    call('open', 'settings');
  });

  var longPressed = false;
  var lpTimer = null;
  $('btnSettings').addEventListener('touchstart', function () {
    longPressed = false;
    clearTimeout(lpTimer);
    lpTimer = setTimeout(function () {
      lpTimer = null;
      longPressed = true;
      call('open', 'engine-native');
    }, 900);
  }, { passive: true });
  ['touchend', 'touchmove', 'touchcancel'].forEach(function (ev) {
    $('btnSettings').addEventListener(ev, function () {
      if (lpTimer) { clearTimeout(lpTimer); lpTimer = null; }
    }, { passive: true });
  });

  document.addEventListener('click', function (e) {
    if (e.target === document.body) call('close');
  });

  document.addEventListener('contextmenu', function (e) { e.preventDefault(); });
  document.addEventListener('dragstart', function (e) { e.preventDefault(); });

  window.addEventListener('error', function (e) {
    call('log', 'err ' + (e.message || '') + ' @' + (e.lineno || 0));
  });

  // ── 暴露给 Java ────────────────────────────────────────
  window.CC = {
    update: function (s) {
      if (!s) return;
      if (typeof s.volume === 'number') S.volume = s.volume;
      if (typeof s.volumeMax === 'number') S.volumeMax = s.volumeMax;
      if (typeof s.brightness === 'number') S.brightness = s.brightness;
      if (s.music) {
        S.music = s.music;
        baseAt = Date.now();
      }
      if (s.tiles) {
        S.tiles = s.tiles;
        renderTiles();
      }
      renderMusic();
      apply('brightness', S.brightness, 100);
      apply('volume', S.volume, S.volumeMax || 100);
    },
    show: function () {
      document.body.classList.remove('closing');
      // 强制 reflow，保证每次打开都能重播入场动画
      void document.body.offsetHeight;
      document.body.classList.add('open');
      baseAt = Date.now();
    },
    hide: function () {
      if (!document.body.classList.contains('open')) return;
      document.body.classList.remove('open');
      document.body.classList.add('closing');
      setTimeout(function () { call('closed'); }, 260);
    }
  };

  setTimeout(function () { call('ready'); }, 0);
})();
