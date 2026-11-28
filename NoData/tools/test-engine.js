// Headless check of the engine prelude + bench game with a stub native object (no GPU, no V8 binary).
const fs = require('fs'), vm = require('vm'), root = __dirname + '/..';
let n = 0;
global.__nd = { getSession: () => '{}', translate: k => k, loadTexture: () => 1, textTexture: () => 2, textureSize: () => '100,30',
  freeTexture() {}, clear() {}, sendMove() {}, socketSend() {}, finish() {}, log() {}, exit() {}, draw: q => { n = q.length / 10; } };
vm.runInThisContext(fs.readFileSync(root + '/app/src/main/assets/runtime/engine.js', 'utf8') + '\n' + fs.readFileSync(root + '/games/bench/main.js', 'utf8'));
Game.start(NoData.session);
for (let i = 0; i < 10; i++) NoData._frame(0.016, 1080, 2000, 60);
console.log('draw commands per frame:', n);
if (n < 2000) throw new Error('too few');
Game.onTouch('down', 100, 500); NoData._frame(0.016, 1080, 2000, 60);
if (n < 3000) throw new Error('tap did not add sprites');
console.log('ok, after tap:', n);
