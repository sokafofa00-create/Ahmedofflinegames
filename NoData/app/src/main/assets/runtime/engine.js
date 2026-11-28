// NoData native engine prelude. Runs inside the embedded V8 (no DOM, no window.document).
// Same NoData bridge API as the WebView runtime, plus NoData.gfx for the OpenGL ES renderer.
var window = this, self = this;
var NoData = {
  session: JSON.parse(__nd.getSession()),
  stage: null,
  fps: 0,
  t: function (k) { return __nd.translate(String(k)); },
  loadFileAsString: function (p) { return __nd.loadFileAsString(String(p)); },
  // In the GL engine fetchTexture returns a texture handle (number), not a Promise.
  fetchTexture: function (p) { return __nd.loadTexture(String(p)); },
  sendMove: function (o) { __nd.sendMove(JSON.stringify(o)); },
  socketSend: function (o) { __nd.socketSend(JSON.stringify(o)); },
  requestRender: function () {},
  finish: function (r) { __nd.finish(JSON.stringify(r || {})); },
  log: function (m) { __nd.log(String(m)); },
  exit: function () { __nd.exit(); },
  gfx: {
    width: 0, height: 0, _q: [],
    clear: function (r, g, b) { __nd.clear(r, g, b); },
    rect: function (x, y, w, h, r, g, b, a) { this._q.push(-1, x, y, w, h, 0, r, g, b, a === undefined ? 1 : a); },
    sprite: function (tex, x, y, w, h, rot, r, g, b, a) {
      this._q.push(tex, x, y, w, h, rot || 0, r === undefined ? 1 : r, g === undefined ? 1 : g, b === undefined ? 1 : b, a === undefined ? 1 : a);
    },
    loadTexture: function (p) { return __nd.loadTexture(String(p)); },
    textTexture: function (s, size, argb) { return __nd.textTexture(String(s), size, argb | 0); },
    textureSize: function (id) { var s = __nd.textureSize(id).split(','); return { w: +s[0], h: +s[1] }; },
    freeTexture: function (id) { __nd.freeTexture(id); }
  },
  _emit: function (ev, a, b, c) {
    var G = window.Game;
    if (!G) return;
    if (ev === 'message' && G.onMessage) G.onMessage(a, b, c);
    else if (ev === 'players' && G.onPlayers) G.onPlayers(JSON.parse(a));
    else if (ev === 'closed' && G.onClosed) G.onClosed(a);
  },
  _touch: function (type, x, y) { var G = window.Game; if (G && G.onTouch) G.onTouch(type, x, y); },
  _frame: function (dt, w, h, fps) {
    var G = window.Game, gx = this.gfx;
    this.fps = fps;
    if (G) {
      if (w !== gx.width || h !== gx.height) { gx.width = w; gx.height = h; if (G.resize) G.resize(w, h); }
      if (G.update) G.update(dt);
      if (G.render) G.render();
    }
    __nd.draw(gx._q);
    gx._q.length = 0;
  }
};
