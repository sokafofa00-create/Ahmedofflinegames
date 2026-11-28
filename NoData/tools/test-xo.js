// Headless check of games/xo/main.js: two peers over a simulated host relay, plus bot mode.
const fs = require('fs');
const src = fs.readFileSync(__dirname + '/../games/xo/main.js', 'utf8');
function makePeer(mode, seat, relay) {
  const ctxStub = new Proxy({}, { get: () => () => {}, set: () => true });
  const cv = { getContext: () => ctxStub, addEventListener(e, f) { this.click = f; }, getBoundingClientRect: () => ({ left: 0, top: 0 }), style: {} };
  const win = { innerWidth: 400, innerHeight: 800, devicePixelRatio: 1, addEventListener() {} };
  const finished = [];
  win.NoData = {
    stage: { appendChild() {} }, t: k => k,
    sendMove: o => relay && relay(JSON.stringify(o)), requestRender() {}, finish: r => finished.push(r)
  };
  new Function('window', 'document', 'setTimeout', src)(win, { createElement: () => cv }, (f) => f());
  win.Game.start({ mode, seat, players: [{}, {}] });
  const tapCell = c => { const s = Math.min(400, 800 * 0.7) - 40, x0 = (400 - s) / 2, y0 = Math.max(90, (800 - s) / 2 + 20), cs = s / 3;
    cv.click({ clientX: x0 + (c % 3) * cs + cs / 2, clientY: y0 + Math.floor(c / 3) * cs + cs / 2 }); };
  return { win, tapCell, finished };
}
// LAN: A (seat 0) and B (seat 1)
let A, B;
A = makePeer('lan', 0, d => B.win.Game.onMessage('move', 0, d));
B = makePeer('lan', 1, d => A.win.Game.onMessage('move', 1, d));
// X: 0,1,2  O: 3,4
A.tapCell(0); B.tapCell(3); A.tapCell(1); B.tapCell(4); A.tapCell(2);
console.log('LAN finished A:', JSON.stringify(A.finished), 'B:', JSON.stringify(B.finished));
if (A.finished[0].winner !== 0 || B.finished[0].winner !== 0) throw new Error('LAN sync failed');
// out-of-turn tap is ignored
const C = makePeer('lan', 1, () => { throw new Error('should not send'); }); C.tapCell(4);
// bot: play 20 games always tapping first free cell; bot must never crash and games end
for (let g = 0; g < 20; g++) {
  const P = makePeer('bot', 0, null); let n = 0;
  while (!P.finished.length && n++ < 20) for (let c = 0; c < 9 && !P.finished.length; c++) P.tapCell(c);
  if (!P.finished.length) throw new Error('bot game did not finish');
}
console.log('bot games finish OK');
