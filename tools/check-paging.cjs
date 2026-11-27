const fs = require('fs');
const vm = require('vm');
const assert = require('assert/strict');
const path = require('path').join(__dirname, '../app/src/main/assets/reader.js');
const source = fs.readFileSync(path, 'utf8');
function reader() {
  let now = 0, next = 0;
  const frames = new Map(), listeners = {};
  const book = { scrollLeft: 0, querySelectorAll: () => [], scrollTo(x) { this.scrollLeft = x; } };
  const context = vm.createContext({
    document: { getElementById: () => book, documentElement: { clientWidth: 400 },
      addEventListener: (type, callback) => { listeners[type] = callback; } },
    performance: { now: () => now }, window: {},
    getSelection: () => ({ isCollapsed: true }),
    requestAnimationFrame: callback => { frames.set(++next, callback); return next; },
    cancelAnimationFrame: id => frames.delete(id),
  });
  vm.runInContext(source.slice(0, source.indexOf('// The playback marker')) +
    '\nfunction scheduleSpeechMarker(){} function report(){}\n' +
    source.slice(source.indexOf('/* Horizontal drag:'), source.indexOf('let resizeTimer')), context);
  const run = code => vm.runInContext(code, context);
  run('pages=20;layoutPending=false');
  const step = ms => { now += ms; const pending = [...frames.values()]; frames.clear(); pending.forEach(callback => callback(now)); };
  const event = (type, x, count = 1) => listeners[type]({ type, touches: Array.from({ length: count }, () => ({ clientX: x, clientY: 100 })),
    changedTouches: [{ clientX: x, clientY: 100 }], timeStamp: now, target: { closest: () => null }, preventDefault() {} });
  return { run, step, event };
}
let failures = 0;
function check(name, test) { try { test(reader()); console.log('PASS ' + name); } catch (error) { failures++; console.log('FAIL ' + name + ' ' + error.message); } }
check('rapid button turns preserve every requested page', r => {
  for (let i = 0; i < 5; i++) { r.run('move(1)'); r.step(10); }
  r.step(250);
  assert.equal(r.run('page'), 5);
  assert.equal(r.run('offset()'), 2000);
});
check('direct progress jump cancels the older animation', r => {
  r.run('move(1)'); r.step(40); r.run('go(8,false)'); r.step(250);
  assert.equal(r.run('offset()'), 3200);
});
check('second finger during drag returns to a whole page', r => {
  r.event('touchstart', 250); r.step(20); r.event('touchmove', 180);
  r.event('touchstart', 180, 2); r.event('touchend', 180); r.step(250);
  assert.equal(r.run('offset()%width()'), 0);
});
check('touch during animation starts from the committed page', r => {
  r.run('move(1)'); r.step(10); r.event('touchstart', 250); r.step(20);
  r.event('touchmove', 180); r.event('touchend', 180); r.step(250);
  assert.equal(r.run('page'), 2);
  assert.equal(r.run('offset()'), 800);
});
check('cancelled drag restores its starting page', r => {
  r.event('touchstart', 250); r.step(20); r.event('touchmove', 180);
  r.event('touchcancel', 180); r.step(250);
  assert.equal(r.run('page'), 0);
  assert.equal(r.run('offset()'), 0);
});
process.exitCode = failures ? 1 : 0;
