// Benchmark scene for the NoData GL engine: bouncing sprites, tap to add more.
(function () {
  var G = NoData.gfx;
  var list = [], tex = -1, hud = -1, hint = -1, hudAcc = 1, fpsShown = 0, hudDirty = true;
  var W = 0, H = 0;
  function rnd() { return Math.random(); }
  function add(k) {
    for (var i = 0; i < k; i++) {
      var s = 14 + rnd() * 22;
      list.push({ x: rnd() * W, y: rnd() * H, vx: (rnd() - 0.5) * 500, vy: (rnd() - 0.5) * 500,
                  s: s, rot: 0, vr: (rnd() - 0.5) * 8, r: 0.3 + rnd() * 0.7, g: 0.3 + rnd() * 0.7, b: 0.3 + rnd() * 0.7 });
    }
    hudDirty = true;
  }
  function makeText(old, str, size, color) {
    if (old >= 0) G.freeTexture(old);
    return G.textTexture(str, size, color);
  }
  window.Game = {
    start: function () { tex = G.loadTexture('assets/ball.png'); },
    resize: function (w, h) { W = w; H = h; if (!list.length) add(2000); },
    update: function (dt) {
      if (dt > 0.05) dt = 0.05;
      for (var i = 0; i < list.length; i++) {
        var p = list[i];
        p.x += p.vx * dt; p.y += p.vy * dt; p.rot += p.vr * dt;
        if (p.x < 0) { p.x = 0; p.vx = -p.vx; } else if (p.x > W - p.s) { p.x = W - p.s; p.vx = -p.vx; }
        if (p.y < 0) { p.y = 0; p.vy = -p.vy; } else if (p.y > H - p.s) { p.y = H - p.s; p.vy = -p.vy; }
      }
      hudAcc += dt;
      if (hudAcc > 0.5 || hudDirty) {
        hudAcc = 0; hudDirty = false;
        hud = makeText(hud, list.length + ' ' + NoData.t('sprites') + '   ' + Math.round(NoData.fps) + ' ' + NoData.t('fps'), 30, 0xFFFFFFFF);
        if (hint < 0) hint = G.textTexture(NoData.t('hint'), 22, 0xFF8FA3C0);
      }
    },
    render: function () {
      G.clear(0.055, 0.09, 0.15);
      for (var i = 0; i < list.length; i++) {
        var p = list[i];
        G.sprite(tex, p.x, p.y, p.s, p.s, p.rot, p.r, p.g, p.b, 1);
      }
      G.rect(0, 0, W, 90, 0, 0, 0, 0.55);
      if (hud >= 0) { var a = G.textureSize(hud); G.sprite(hud, 16, 12, a.w, a.h); }
      if (hint >= 0) { var b = G.textureSize(hint); G.sprite(hint, 16, 56, b.w, b.h); }
    },
    onTouch: function (type, x, y) {
      if (type !== 'down') return;
      if (y < 90) { list.length = 0; add(2000); } else add(1000);
    }
  };
})();
