/* 记忆星图 · 官网演示版
 * 数据全部是脚本里生成的假数据，数量与线上后台一致（220 条 / 20 人），不含任何真实记忆。
 * 纯 Canvas 2D，无依赖；不可见时自动暂停。
 */
(function () {
  'use strict';

  var CFG = {
    total: 220,
    users: 20,
    pinned: 2,
    byType: { relation: 58, profile: 101, event: 60, world: 1 },
    fading: 35,
    archived: 0,
    statsUrl: 'https://bot.mziran.cn/api/public/memory-stats',
    colors: { relation: '#ff8fb8', profile: '#7ee8fa', event: '#9dffc9', world: '#c9a7ff' },
    arms: 3,
    innerR: 22,
    galaxyR: 330,
    camera: 900
  };

  var KEYS = ['加班', '面试', '搬家', '猫', '咖啡', '失眠', '生日', '看海', '吉他', '跑步',
    '火锅', '出差', '考研', '房租', '感冒', '周末', '通勤', '看电影', '期末', '牙疼',
    '下雨', '早起', '夜班', '旅行', '存钱', '换工作', '做饭', '健身', '遛狗', '报销'];

  function mulberry32(a) {
    return function () {
      a |= 0; a = (a + 0x6D2B79F5) | 0;
      var t = Math.imul(a ^ (a >>> 15), 1 | a);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }

  function hash(s) {
    var h = 2166136261;
    for (var i = 0; i < s.length; i++) { h ^= s.charCodeAt(i); h = Math.imul(h, 16777619); }
    return ((h >>> 0) % 10000) / 10000;
  }

  function build() {
    var rnd = mulberry32(20261105);
    var nodes = [];
    var types = ['relation', 'profile', 'event', 'world'];
    var idx = 0;
    var archived = Math.max(0, Math.min(CFG.archived, CFG.total));
    var fading = Math.max(0, Math.min(CFG.fading, CFG.total - archived));
    var pinned = Math.max(0, Math.min(CFG.pinned, CFG.total - archived - fading));
    // 旋臂数随总条数增长，不设上限（3 → 7）
    var armCount = Math.min(7, Math.max(3, Math.ceil(CFG.total / 90)));
    types.forEach(function (type) {
      var n = CFG.byType[type] || 0;
      for (var i = 0; i < n; i++) {
        var id = 'n' + (idx++);
        // 已忘记的排在最前（最暗、最靠外），其余按 快忘了 / 钉住 / 正常
        var strength;
        var isArchived = idx <= archived;
        if (isArchived) strength = 0.04 + rnd() * 0.06;
        else if (idx <= archived + fading) strength = 0.18 + rnd() * 0.15;
        else if (idx <= archived + fading + pinned) strength = 1.0;
        else strength = 0.34 + rnd() * 0.20;
        nodes.push({
          id: id,
          type: type,
          name: '用户 ' + (1 + (idx % CFG.users)),
          key: KEYS[idx % KEYS.length] + (idx > KEYS.length ? '·' + idx : ''),
          strength: Math.min(1, strength),
          archived: isArchived,
          importance: 0.3 + rnd() * 0.7,
          pinned: idx < CFG.pinned,
          dust: []
        });
      }
    });

    // 强到弱排序：中心是最牢的，外圈是忘掉的；半径按排名，面积均匀铺满
    nodes.sort(function (a, b) { return b.strength - a.strength; });
    var golden = Math.PI * (3 - Math.sqrt(5));
    nodes.forEach(function (n, i) {
      var t = 1 - n.strength;
      var rank = (i + 0.5) / nodes.length;
      var rr = CFG.innerR + Math.sqrt(rank)
        * (CFG.galaxyR - CFG.innerR) * (0.92 + hash(n.id) * 0.16);
      var arm = i % armCount;
      var theta = arm * ((Math.PI * 2) / armCount)
        + Math.log(1 + rr / 60) * 2.6
        + (hash(n.id + 't') - 0.5) * 0.95;
      var spread = 7 + 46 * t;
      n.x = Math.cos(theta) * rr;
      n.y = (hash(n.id + 'y') - 0.5) * spread;
      n.z = Math.sin(theta) * rr;
      var count = 5 + Math.round(n.importance * 9);
      for (var d = 0; d < count; d++) {
        var a = hash(n.id + 'a' + d) * Math.PI * 2;
        var rad = (0.3 + hash(n.id + 'r' + d)) * (12 + 26 * t);
        n.dust.push({
          x: Math.cos(a) * rad,
          y: (hash(n.id + 'y' + d) - 0.5) * spread * 0.9,
          z: Math.sin(a) * rad,
          ph: hash(n.id + 'p' + d) * 6.28,
          sz: 0.35 + hash(n.id + 's' + d) * 0.85
        });
      }
      void golden;
    });

    // 假边：同类型内按索引连环，供悬停高亮用
    var edges = [];
    types.forEach(function (type) {
      var list = nodes.filter(function (n) { return n.type === type; });
      for (var i = 1; i < list.length; i++) {
        if (i % 2 === 0 || i % 5 === 0) edges.push([list[i - 1].id, list[i].id]);
      }
    });
    var adj = {};
    edges.forEach(function (e) {
      (adj[e[0]] = adj[e[0]] || []).push(e[1]);
      (adj[e[1]] = adj[e[1]] || []).push(e[0]);
    });

    var ambient = [];
    var rnd2 = mulberry32(777);
    for (var k = 0; k < 2200; k++) {
      var tt = Math.pow(rnd2(), 0.62);
      var rr2 = CFG.innerR + tt * (CFG.galaxyR - CFG.innerR) * 1.02;
      var onArm = rnd2() < 0.66;
      ambient.push({
        r: rr2,
        a: onArm
          ? (k % CFG.arms) * ((Math.PI * 2) / CFG.arms) + Math.log(1 + rr2 / 60) * 2.6 + (rnd2() - 0.5) * 0.85
          : rnd2() * Math.PI * 2,
        y: (rnd2() - 0.5) * (10 + 52 * tt),
        ph: rnd2() * 6.28,
        sz: 0.45 + rnd2() * 1.1
      });
    }
    for (var c = 0; c < 420; c++) {
      var rr3 = 8 + Math.pow(rnd2(), 0.6) * 95;
      ambient.push({ r: rr3, a: rnd2() * Math.PI * 2, y: (rnd2() - 0.5) * 26, ph: rnd2() * 6.28, sz: 0.4 + rnd2() * 0.9 });
    }

    return { nodes: nodes, adj: adj, ambient: ambient };
  }

  function mount(canvas) {
    var ctx = canvas.getContext('2d');
    var data = build();
    var W = 0, H = 0, dpr = 1;
    var rotY = 0.6, rotX = -0.46, zoom = 1;
    var dragging = false, moved = 0, lx = 0, ly = 0;
    var hovered = null, chain = {}, raf = 0, visible = true;
    var stars = [];

    function resize() {
      var rect = canvas.getBoundingClientRect();
      W = rect.width; H = rect.height;
      dpr = Math.min(2, window.devicePixelRatio || 1);
      canvas.width = Math.round(W * dpr);
      canvas.height = Math.round(H * dpr);
      stars = [];
      var r = mulberry32(99);
      for (var i = 0; i < 140; i++) stars.push({ x: r(), y: r(), s: r() * 0.9 + 0.2, a: r() * 0.4 + 0.05 });
    }

    function fit() { return Math.min(1, (Math.min(W, H) / 2 - 14) / (CFG.galaxyR * 1.0)); }

    function rot(x, y, z) {
      var cy = Math.cos(rotY), sy = Math.sin(rotY);
      var x1 = x * cy + z * sy, z1 = -x * sy + z * cy;
      var cx = Math.cos(rotX), sx = Math.sin(rotX);
      return { x: x1, y: y * cx - z1 * sx, z: y * sx + z1 * cx };
    }

    function project(p) {
      var s = (CFG.camera / (CFG.camera + p.z)) * zoom * fit();
      return { x: W / 2 + p.x * s, y: H / 2 + p.y * s, z: p.z, s: s };
    }

    function soften(hex) {
      var v = parseInt(hex.slice(1), 16);
      var mix = function (c, w) { return Math.round(c + (w - c) * 0.6); };
      return '#' + [mix((v >> 16) & 255, 226), mix((v >> 8) & 255, 238), mix(v & 255, 255)]
        .map(function (x) { return x.toString(16).padStart(2, '0'); }).join('');
    }

    function rgba(hex, a) {
      var v = parseInt(hex.slice(1), 16);
      return 'rgba(' + ((v >> 16) & 255) + ',' + ((v >> 8) & 255) + ',' + (v & 255) + ',' + a + ')';
    }

    function draw(time) {
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      var t = time / 1000;
      if (!dragging) rotY += 0.0016;

      var bg = ctx.createRadialGradient(W / 2, H / 2, 30, W / 2, H / 2, Math.max(W, H) * 0.72);
      bg.addColorStop(0, '#0b1430');
      bg.addColorStop(0.55, '#060a18');
      bg.addColorStop(1, '#020308');
      ctx.fillStyle = bg;
      ctx.fillRect(0, 0, W, H);

      for (var i = 0; i < stars.length; i++) {
        var st = stars[i];
        ctx.globalAlpha = st.a * (0.5 + 0.5 * Math.sin(t * 1.1 + i));
        ctx.fillStyle = '#cdd8ff';
        ctx.beginPath(); ctx.arc(st.x * W, st.y * H, st.s, 0, 6.283); ctx.fill();
      }
      ctx.globalAlpha = 1;

      var coreR = 150 * zoom * fit();
      var core = ctx.createRadialGradient(W / 2, H / 2, 0, W / 2, H / 2, coreR);
      core.addColorStop(0, 'rgba(255,248,228,0.20)');
      core.addColorStop(0.35, 'rgba(190,210,255,0.08)');
      core.addColorStop(1, 'rgba(120,160,255,0)');
      ctx.fillStyle = core;
      ctx.beginPath(); ctx.arc(W / 2, H / 2, coreR, 0, 6.283); ctx.fill();

      var dimming = !!hovered;

      // 底噪
      var amb = [];
      for (var k = 0; k < data.ambient.length; k++) {
        var p = data.ambient[k];
        var q = rot(Math.cos(p.a) * p.r, p.y, Math.sin(p.a) * p.r);
        var pp = project(q);
        var depth = 1 - Math.min(1, Math.abs(q.z) / (CFG.galaxyR * 1.2));
        amb.push({ x: pp.x, y: pp.y, z: q.z, r: p.sz * pp.s,
          a: depth * (dimming ? 0.03 : 0.14) * (0.6 + 0.4 * Math.sin(t * 1.3 + p.ph)) });
      }
      amb.sort(function (a, b) { return b.z - a.z; });
      for (var m = 0; m < amb.length; m++) {
        ctx.fillStyle = 'rgba(205,224,255,' + amb[m].a + ')';
        ctx.beginPath(); ctx.arc(amb[m].x, amb[m].y, Math.max(0.3, amb[m].r), 0, 6.283); ctx.fill();
      }

      // 悬停链路
      if (hovered) {
        var hn = data.nodes.find(function (n) { return n.id === hovered; });
        if (hn) {
          var hq = rot(hn.x, hn.y, hn.z);
          var hp = project(hq);
          (data.adj[hovered] || []).forEach(function (nid) {
            var tn = data.nodes.find(function (n) { return n.id === nid; });
            if (!tn) return;
            var tq = rot(tn.x, tn.y, tn.z);
            var tp = project(tq);
            var g = ctx.createLinearGradient(hp.x, hp.y, tp.x, tp.y);
            g.addColorStop(0, rgba(CFG.colors[tn.type], 0.8));
            g.addColorStop(1, rgba(CFG.colors[tn.type], 0.2));
            ctx.strokeStyle = g;
            ctx.lineWidth = 0.9;
            ctx.beginPath(); ctx.moveTo(hp.x, hp.y); ctx.lineTo(tp.x, tp.y); ctx.stroke();
          });
        }
      }

      var pts = [];
      var cores = [];
      for (var n = 0; n < data.nodes.length; n++) {
        var node = data.nodes[n];
        var color = node.archived ? '#5b6472' : CFG.colors[node.type];
        var dimArchived = node.archived ? 0.45 : 1;
        var inChain = !dimming || node.id === hovered || (data.adj[hovered] || []).indexOf(node.id) >= 0;
        var dim = inChain ? 1 : 0.16;
        for (var d = 0; d < node.dust.length; d++) {
          var du = node.dust[d];
          var dq = rot(node.x + du.x, node.y + du.y, node.z + du.z);
          var dp = project(dq);
          var dd = 1 - Math.min(1, Math.abs(dq.z) / (CFG.galaxyR * 1.2));
          pts.push({ x: dp.x, y: dp.y, z: dq.z, r: du.sz * dp.s * 0.9,
            a: (0.14 + 0.34 * node.strength) * dd * dim * dimArchived * (0.65 + 0.35 * Math.sin(t * 1.7 + du.ph)),
            c: color });
        }
        var nq = rot(node.x, node.y, node.z);
        var np = project(nq);
        cores.push({ node: node, x: np.x, y: np.y, z: nq.z, inChain: inChain,
          r: (1.6 + node.importance * 2.2) * np.s * (0.55 + 0.7 * node.strength) * (inChain && dimming ? 1.25 : 1) });
      }

      pts.sort(function (a, b) { return b.z - a.z; });
      for (var x = 0; x < pts.length; x++) {
        ctx.fillStyle = rgba(pts[x].c, pts[x].a * 0.7);
        ctx.beginPath(); ctx.arc(pts[x].x, pts[x].y, Math.max(0.3, pts[x].r), 0, 6.283); ctx.fill();
      }

      cores.sort(function (a, b) { return b.z - a.z; });
      for (var y = 0; y < cores.length; y++) {
        var c = cores[y];
        var dim2 = c.inChain ? 1 : 0.18;
        var col = c.node.archived ? '#5b6472' : CFG.colors[c.node.type];
        var dimArch = c.node.archived ? 0.55 : 1;
        var hal = ctx.createRadialGradient(c.x, c.y, 0, c.x, c.y, c.r * 6);
        hal.addColorStop(0, rgba(col, 0.48 * c.node.strength * dim2 * dimArch));
        hal.addColorStop(0.3, rgba(col, 0.13 * c.node.strength * dim2 * dimArch));
        hal.addColorStop(1, rgba(col, 0));
        ctx.fillStyle = hal;
        ctx.beginPath(); ctx.arc(c.x, c.y, c.r * 6, 0, 6.283); ctx.fill();
        ctx.fillStyle = rgba(soften(col), (0.7 + 0.3 * c.node.strength) * dim2 * dimArch);
        ctx.beginPath(); ctx.arc(c.x, c.y, c.r, 0, 6.283); ctx.fill();
        if (c.node.pinned) {
          ctx.strokeStyle = 'rgba(255,214,102,' + (0.8 * dim2) + ')';
          ctx.lineWidth = 1;
          ctx.beginPath(); ctx.arc(c.x, c.y, c.r + 3, 0, 6.283); ctx.stroke();
        }
        if (hovered === c.node.id) {
          ctx.strokeStyle = 'rgba(255,255,255,0.95)';
          ctx.lineWidth = 1.4;
          ctx.beginPath(); ctx.arc(c.x, c.y, c.r + 4, 0, 6.283); ctx.stroke();
        }
      }

      // 文字：强记忆旁边的淡标签
      ctx.font = '10px ui-monospace, SFMono-Regular, Menlo, monospace';
      ctx.textBaseline = 'middle';
      var shown = 0;
      var labelBoxes = [];
      for (var z = 0; z < cores.length && shown < 24; z++) {
        var cc = cores[z];
        if (cc.z > 0 || cc.node.strength < 0.5 || cc.node.archived) continue;
        if (dimming && !cc.inChain) continue;
        var crowded = false;
        for (var lb = 0; lb < labelBoxes.length; lb++) {
          if (Math.abs(labelBoxes[lb][0] - cc.x) < 46 && Math.abs(labelBoxes[lb][1] - cc.y) < 18) { crowded = true; break; }
        }
        if (crowded) continue;
        labelBoxes.push([cc.x, cc.y]);
        ctx.fillStyle = 'rgba(210,230,255,' + (dimming ? 0.7 : 0.06 + 0.15 * cc.node.strength) + ')';
        ctx.fillText(dimming ? cc.node.name + ' · ' + cc.node.key : cc.node.key, cc.x + cc.r + 5, cc.y);
        shown++;
      }

      // HUD
      ctx.font = '11px ui-monospace, SFMono-Regular, Menlo, monospace';
      ctx.textBaseline = 'top';
      ctx.fillStyle = 'rgba(126,232,250,0.5)';
      ctx.fillText('MEMORY SEA', 14, 12);
      ctx.fillStyle = 'rgba(160,190,220,0.42)';
      ctx.fillText('NODES ' + CFG.total, 14, 30);
      ctx.fillText('FORGOT ' + CFG.archived, 14, 46);
      ctx.fillText('USERS ' + CFG.users, 14, 62);
      var avg = data.nodes.reduce(function (s, n) { return s + n.strength; }, 0) / data.nodes.length;
      ctx.fillText('SYNC ' + (avg * 100).toFixed(1) + '%', 14, 78);
      ctx.fillText('SPIN ' + ((((rotY * 180) / Math.PI) % 360).toFixed(1)) + '\u00B0', 14, 94);
    }

    function loop(ts) {
      if (visible) draw(ts);
      raf = requestAnimationFrame(loop);
    }

    function hit(e) {
      var rect = canvas.getBoundingClientRect();
      var mx = e.clientX - rect.left, my = e.clientY - rect.top;
      var best = null, bd = 14;
      for (var i = 0; i < data.nodes.length; i++) {
        var n = data.nodes[i];
        var q = rot(n.x, n.y, n.z);
        var p = project(q);
        var d = Math.hypot(p.x - mx, p.y - my);
        if (d < Math.max(bd, 10)) { bd = d; best = n.id; }
      }
      return best;
    }

    canvas.addEventListener('pointerdown', function (e) {
      dragging = true; moved = 0; lx = e.clientX; ly = e.clientY;
      canvas.setPointerCapture && canvas.setPointerCapture(e.pointerId);
    });
    canvas.addEventListener('pointermove', function (e) {
      if (dragging) {
        var dx = e.clientX - lx, dy = e.clientY - ly;
        lx = e.clientX; ly = e.clientY;
        moved += Math.abs(dx) + Math.abs(dy);
        rotY += dx * 0.006;
        rotX = Math.max(-1.3, Math.min(1.3, rotX + dy * 0.005));
        return;
      }
      hovered = hit(e);
      canvas.style.cursor = hovered ? 'pointer' : 'grab';
    });
    function up() { dragging = false; }
    canvas.addEventListener('pointerup', up);
    canvas.addEventListener('pointercancel', up);
    canvas.addEventListener('pointerleave', function () { dragging = false; hovered = null; });
    canvas.addEventListener('wheel', function (e) {
      e.preventDefault();
      zoom = Math.max(0.6, Math.min(2.2, zoom * (e.deltaY < 0 ? 1.08 : 1 / 1.08)));
    }, { passive: false });

    if ('IntersectionObserver' in window) {
      new IntersectionObserver(function (entries) {
        visible = entries[0].isIntersecting;
      }, { rootMargin: '120px' }).observe(canvas);
    }
    window.addEventListener('resize', function () { resize(); });

    // 后台的实时数量：拿不到就沿用脚本里的默认值，页面不受影响
    (function loadStats() {
      if (!window.fetch) return;
      var url = canvas.getAttribute('data-stats-url') || CFG.statsUrl;
      fetch(url, { mode: 'cors', cache: 'no-store' })
        .then(function (r) { return r.ok ? r.json() : null; })
        .then(function (st) {
          if (!st || !st.total) return;
          var source = st.byTypeAll || st.byType;
          var sum = 0;
          var byType = {};
          if (source) {
            Object.keys(source).forEach(function (k) {
              var v = Number(source[k]) || 0;
              if (v > 0) { byType[k] = v; sum += v; }
            });
          }
          if (!sum) return;
          CFG.byType = byType;
          CFG.total = sum;
          CFG.archived = Number(st.archived) || Math.max(0, (Number(st.allTotal) || sum) - sum);
          CFG.users = Number(st.users) || CFG.users;
          CFG.fading = Number(st.fading) || 0;
          CFG.pinned = Number(st.pinned) || 0;
          data = build();
        })
        .catch(function () { /* 官网离线或被墙时保持默认 */ });
    })();

    resize();
    if (window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      draw(0);
      return;
    }
    raf = requestAnimationFrame(loop);
    void raf;
  }

  function init() {
    document.querySelectorAll('canvas[data-star-map]').forEach(mount);
  }
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }
})();
