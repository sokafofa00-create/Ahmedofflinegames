// NoData game host. Runs inside the WebView of GameActivity.
// It exposes the `NoData` global to a game package and forwards calls to the
// native `nodata` bridge object (injected by the app).
(function () {
  var native = window.nodata;
  var session = JSON.parse(native.getSession());
  var pending = false;

  var NoData = window.NoData = {
    session: session,
    stage: document.getElementById('stage'),
    t: function (key) { return native.translate(String(key)); },
    loadFileAsString: function (path) { return native.loadFileAsString(String(path)); },
    fetchTexture: function (path) {
      return new Promise(function (ok, fail) {
        var img = new Image();
        img.onload = function () { ok(img); };
        img.onerror = fail;
        img.src = native.loadFileAsDataUrl(String(path));
      });
    },
    fetchAudio: function (path) {
      return new Promise(function (ok, fail) {
        var a = new Audio();
        a.oncanplaythrough = function () { ok(a); };
        a.onerror = fail;
        a.src = native.loadFileAsDataUrl(String(path));
      });
    },
    sendMove: function (obj) { native.sendMove(JSON.stringify(obj)); },
    socketSend: function (obj) { native.socketSend(JSON.stringify(obj)); },
    requestRender: function () {
      if (pending) return;
      pending = true;
      requestAnimationFrame(function () {
        pending = false;
        if (window.Game && window.Game.render) window.Game.render();
      });
    },
    finish: function (result) { native.finish(JSON.stringify(result || {})); },
    log: function (m) { native.log(String(m)); },
    exit: function () { native.exit(); }
  };

  // native -> game
  NoData._emit = function (ev, a, b, c) {
    var G = window.Game;
    if (!G) return;
    if (ev === 'message' && G.onMessage) G.onMessage(a, b, c);
    else if (ev === 'players' && G.onPlayers) G.onPlayers(JSON.parse(a));
    else if (ev === 'closed' && G.onClosed) G.onClosed(a);
  };

  try {
    var src = native.loadFileAsString(session.entry);
    if (!src) throw new Error('empty entry file');
    (0, eval)(src);
    window.Game.start(session);
  } catch (e) {
    native.log('game failed: ' + e);
  }
  native.ready();
})();
