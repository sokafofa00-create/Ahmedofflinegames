// Tic-Tac-Toe for NoData. Seat 0 plays X and moves first, seat 1 plays O.
// The game owns its logic and drawing; the app owns session, network and chrome.
(function () {
  var NoData = window.NoData;
  var S = null;
  var st = {};
  var cv = document.createElement('canvas');
  var g = cv.getContext('2d');
  NoData.stage.appendChild(cv);
  var W = 0, H = 0, dpr = 1, board = { x: 0, y: 0, s: 0 };
  var LINES = [[0,1,2],[3,4,5],[6,7,8],[0,3,6],[1,4,7],[2,5,8],[0,4,8],[2,4,6]];

  function reset() {
    st.board = [0,0,0,0,0,0,0,0,0];
    st.turn = 0; st.winner = -1; st.line = null; st.moves = 0; st.over = false;
    st.reported = false; st.closed = false;
  }
  function check() {
    for (var i = 0; i < LINES.length; i++) {
      var l = LINES[i], a = st.board[l[0]];
      if (a && a === st.board[l[1]] && a === st.board[l[2]]) { st.winner = a - 1; st.line = l; st.over = true; return; }
    }
    if (st.moves === 9) { st.over = true; st.winner = -1; }
  }
  function apply(seat, cell) {
    if (st.over || seat !== st.turn || cell < 0 || cell > 8 || st.board[cell] !== 0) return false;
    st.board[cell] = seat + 1; st.moves++; st.turn = 1 - seat; check();
    if (st.over && !st.reported) {
      st.reported = true;
      NoData.finish({ winner: st.winner, moves: st.moves });
    }
    return true;
  }
  function minimax(b, turn, me) {
    var w = 0, i;
    for (i = 0; i < 8; i++) { var l = LINES[i]; if (b[l[0]] && b[l[0]] === b[l[1]] && b[l[0]] === b[l[2]]) w = b[l[0]]; }
    if (w) return w - 1 === me ? 10 : -10;
    var free = 0, best = turn === me ? -99 : 99;
    for (i = 0; i < 9; i++) {
      if (b[i]) continue;
      free++;
      b[i] = turn + 1;
      var v = minimax(b, 1 - turn, me);
      b[i] = 0;
      if (turn === me ? v > best : v < best) best = v;
    }
    return free ? best : 0;
  }
  function botMove() {
    if (st.over || st.turn !== 1) return;
    var best = -99, cells = [];
    for (var i = 0; i < 9; i++) {
      if (st.board[i]) continue;
      st.board[i] = 2;
      var v = minimax(st.board, 0, 1);
      st.board[i] = 0;
      // Mix in some mistakes so the bot can be beaten.
      v += Math.random() * 7;
      if (v > best) { best = v; cells = [i]; }
    }
    if (cells.length) apply(1, cells[0]);
    NoData.requestRender();
  }
  function resize() {
    dpr = window.devicePixelRatio || 1;
    W = window.innerWidth; H = window.innerHeight;
    cv.width = W * dpr; cv.height = H * dpr;
    cv.style.width = W + 'px'; cv.style.height = H + 'px';
    var s = Math.min(W, H * 0.7) - 40;
    board.s = Math.max(120, s);
    board.x = (W - board.s) / 2;
    board.y = Math.max(90, (H - board.s) / 2 + 20);
    draw();
  }
  function status() {
    if (st.closed && !st.over) return NoData.t('disconnected');
    if (st.over) return st.winner < 0 ? NoData.t('draw') : (st.winner === S.seat ? NoData.t('you_win') : NoData.t('you_lose'));
    return st.turn === S.seat ? NoData.t('your_turn') : NoData.t('their_turn');
  }
  function draw() {
    if (!S) return;
    g.setTransform(dpr, 0, 0, dpr, 0, 0);
    g.clearRect(0, 0, W, H);
    var s = board.s, c = s / 3;
    g.textAlign = 'center'; g.textBaseline = 'middle';
    g.fillStyle = '#E8EEF8'; g.font = 'bold 26px sans-serif';
    g.fillText(status(), W / 2, board.y - 46);
    g.font = '15px sans-serif'; g.fillStyle = '#8FA3C0';
    g.fillText(S.seat === 0 ? NoData.t('you_are_x') : NoData.t('you_are_o'), W / 2, board.y - 18);
    g.strokeStyle = '#F5B83D'; g.lineWidth = 5; g.lineCap = 'round';
    for (var i = 1; i < 3; i++) {
      g.beginPath(); g.moveTo(board.x + i * c, board.y + 8); g.lineTo(board.x + i * c, board.y + s - 8); g.stroke();
      g.beginPath(); g.moveTo(board.x + 8, board.y + i * c); g.lineTo(board.x + s - 8, board.y + i * c); g.stroke();
    }
    for (var k = 0; k < 9; k++) {
      var v = st.board[k]; if (!v) continue;
      var cx = board.x + (k % 3) * c + c / 2, cy = board.y + Math.floor(k / 3) * c + c / 2, r = c * 0.28;
      g.lineWidth = 8;
      if (v === 1) {
        g.strokeStyle = '#2DD4BF';
        g.beginPath(); g.moveTo(cx - r, cy - r); g.lineTo(cx + r, cy + r); g.moveTo(cx + r, cy - r); g.lineTo(cx - r, cy + r); g.stroke();
      } else {
        g.strokeStyle = '#FB7185';
        g.beginPath(); g.arc(cx, cy, r, 0, Math.PI * 2); g.stroke();
      }
    }
    if (st.line) {
      var a = st.line[0], b = st.line[2];
      g.strokeStyle = '#FFFFFF'; g.lineWidth = 6;
      g.beginPath();
      g.moveTo(board.x + (a % 3) * c + c / 2, board.y + Math.floor(a / 3) * c + c / 2);
      g.lineTo(board.x + (b % 3) * c + c / 2, board.y + Math.floor(b / 3) * c + c / 2);
      g.stroke();
    }
    if (st.over && !st.closed) {
      g.fillStyle = '#F5B83D'; g.font = 'bold 18px sans-serif';
      g.fillText(NoData.t('rematch'), W / 2, board.y + s + 36);
    }
  }
  function tap(x, y) {
    if (st.over) {
      if (st.closed) return;
      reset(); if (S.mode === 'lan') NoData.sendMove({ reset: true });
      NoData.requestRender(); return;
    }
    if (st.turn !== S.seat) return;
    var c = board.s / 3;
    var col = Math.floor((x - board.x) / c), row = Math.floor((y - board.y) / c);
    if (col < 0 || col > 2 || row < 0 || row > 2) return;
    var cell = row * 3 + col;
    if (apply(S.seat, cell)) {
      if (S.mode === 'lan') NoData.sendMove({ cell: cell });
      else setTimeout(botMove, 450);
      NoData.requestRender();
    }
  }
  cv.addEventListener('click', function (e) {
    var r = cv.getBoundingClientRect(); tap(e.clientX - r.left, e.clientY - r.top);
  });
  window.addEventListener('resize', resize);

  window.Game = {
    start: function (session) { S = session; reset(); resize(); },
    onMessage: function (kind, seat, data) {
      var m = {}; try { m = JSON.parse(data); } catch (e) { return; }
      if (m.reset) reset(); else if (typeof m.cell === 'number') apply(seat, m.cell);
      NoData.requestRender();
    },
    onPlayers: function (list) {
      S.players = list;
      if (S.mode === 'lan' && list.length < 2) st.closed = true;
      NoData.requestRender();
    },
    onClosed: function () { st.closed = true; NoData.requestRender(); },
    render: draw
  };
})();
