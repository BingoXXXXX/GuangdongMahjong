const fs = require('fs');
const vm = require('vm');
const path = require('path');

const html = fs.readFileSync(path.join(__dirname, '..', 'preview.html'), 'utf8');
const code = html.match(/<script>([\s\S]*)<\/script>/)[1];

let fakeNow = 0;
let timerId = 1;
let rnd = 12345;
const timers = new Map();
function setTimeout(fn, ms) {
  const id = timerId++;
  timers.set(id, { at: fakeNow + Math.max(0, ms || 0), fn });
  return id;
}
function clearTimeout(id) { timers.delete(id); }
function raf(fn) { return setTimeout(fn, 16); }

function mkCtxProxy() {
  return new Proxy({}, {
    get(t, k) { if (k === 'canvas') return undefined; return (...a) => undefined; },
    set() { return true; }
  });
}
const handlers = {};
const cvStub = {
  getContext: () => mkCtxProxy(),
  addEventListener: (type, fn) => { handlers[type] = fn; },
  getBoundingClientRect: () => ({ left: 0, top: 0, width: 1200, height: 675 }),
  width: 1200, height: 675
};
class ImageStub { constructor() { this.width = 0; this.height = 0; } }
class AudioStub { constructor() {} play() { return { catch: () => {} }; } }
const storage = new Map();
function mkEl() { return { style: { display: '' }, onclick: null, value: '', textContent: '', focus() {} }; }

const sandbox = {
  console, JSON, Object, Array, Set, Map,
  Math: Object.assign(Object.create(Math), { random: () => { rnd = (rnd * 1103515245 + 12345) & 0x7fffffff; return rnd / 0x7fffffff; } }),
  performance: { now: () => fakeNow },
  setTimeout, clearTimeout,
  requestAnimationFrame: raf,
  document: { addEventListener: () => {}, getElementById: id => id === 'c' ? cvStub : mkEl() },
  Image: ImageStub,
  Audio: AudioStub,
  localStorage: {
    getItem: k => storage.has(k) ? storage.get(k) : null,
    setItem: (k, v) => storage.set(k, String(v)),
    removeItem: k => storage.delete(k)
  }
};
vm.createContext(sandbox);
vm.runInContext(code + `
;globalThis.__get=k=>eval(k);globalThis.__set=(k,v)=>eval(k+"="+v);
`, sandbox, { filename: 'smoke.js' });

const S = new Proxy({}, { get: (t, k) => sandbox.__get(k), set: (t, k, v) => { sandbox.__set(k, typeof v === 'string' ? v : JSON.stringify(v)); return true; } });
function click(x, y) {
  handlers.pointerdown({ clientX: x, clientY: y });
  handlers.pointerup({ clientX: x, clientY: y });
}
const W = 1200, H = 675;
const WAIT = [W * .87, H * .42];
const CLAIM = [W * .72, H * .20];
const BW = W * .085, BH = H * .11, GAP = H * .125;

let pass = 0, fail = 0;
function ok(cond, msg) {
  if (cond) { pass++; console.log('  ok -', msg); }
  else { fail++; console.log('  FAIL -', msg); }
}
function advance(ms) {
  const end = fakeNow + ms;
  while (true) {
    let next = null;
    for (const [id, t] of timers) if (!next || t.at < next.at) { if (t.at <= end) next = { at: t.at, id, fn: t.fn }; else if (!next || t.at < next.at) next = { at: t.at, id, fn: t.fn }; }
    if (!next || next.at > end) break;
    timers.delete(next.id);
    fakeNow = Math.max(fakeNow, next.at);
    next.fn();
  }
  fakeNow = end;
}

function setup(opts) {
  opts = opts || {};
  timers.clear();
  S.diceAnim = null;
  S.dealRound();
  const no4 = [0,1,2,3,5,6,7,8,9,10,11,12,13];
  for (let i = 0; i < 3; i++) S.aiHands[i] = opts.aiCanPong4 ? [4,4,4,...no4.slice(0,10)] : no4.slice();
  S.hand = opts.myPair ? [4,4,5,6,7,8,9,10,11,12,13,14,15] : [5,6,7,8,9,10,11,12,13,14,15,16,17];
  S.rivers = [[],[],[],[4]];
  S.myTurn = false; S.claim = null; S.waitOpen = false; S.anim = null; S.aiTimer = null;
}

console.log('场景1: 上家打出可碰牌 -> 点等等无限暂停 -> 碰成功');
setup({aiCanPong4:false, myPair:true});
S.resolveClaims(3, 4);
ok(S.claim && S.claim.canPong, '红色等等出现');
click(WAIT[0] + BW / 2, WAIT[1] + BH / 2);
ok(S.waitOpen === true, '点等等 -> 暂停');
advance(10000);
ok(S.waitOpen && S.claim, '10秒后仍在暂停(无限等不自动关)');
click(CLAIM[0] + BW / 2, CLAIM[1] + BH / 2);
ok(S.claim === null && S.myMelds.length === 1 && S.myMelds[0].t === 4, '点碰 -> 副露成功');
ok(S.rivers[3].length === 0, '河顶牌被碰走');
ok(S.myTurn === true, '碰后轮到我出牌');

console.log('场景2: 不点等等 -> 3秒后自动摸牌');
setup({aiCanPong4:false, myPair:true});
S.resolveClaims(3, 4);
advance(1000);
ok(S.claim && !S.waitOpen && !S.myTurn, '1秒时等等窗仍开着');
advance(2200);
ok(!S.claim && S.myTurn && S.hand.length === 14, '3秒窗口过后自动摸牌(14张)');

console.log('场景3: 灰色等等打断AI并恢复');
setup({aiCanPong4:false, myPair:false});
S.resolveClaims(3, 4);
ok(S.claim && !S.claim.canPong && !S.claim.canKong, '灰色等等出现(无对子)');
S.aiSchedule(1, 2000, () => {});
ok(S.aiTimer && S.aiTimer.pid === 1, 'AI1思考中');
click(WAIT[0] + BW / 2, WAIT[1] + BH / 2);
ok(S.waitOpen === true && !S.aiTimer, '点灰等等 -> AI思考被打断');
advance(1000);
ok(!S.aiTimer && S.waitOpen && !S.myTurn, '暂停期间AI不出牌');
click(CLAIM[0] + BW / 2, CLAIM[1] + 2 * GAP + BH / 2);
ok(!S.waitOpen && !S.claim, '点跳过关闭');
ok(S.aiTimer && S.aiTimer.pid === 1, 'AI思考恢复');
const remain = S.aiTimer.until - fakeNow;
ok(remain > 1950 && remain <= 2100, '剩余时间冻结(暂停期不消耗)');
advance(2100);
ok(!S.aiTimer, '恢复后AI按剩余时间行动');

console.log('场景4: 等等窗开着时AI独立行动不受阻');
setup({aiCanPong4:false, myPair:false});
S.resolveClaims(2, 4);
ok(S.claim, '对家出牌等等窗开');
ok(S.aiTimer && S.aiTimer.pid === 3, 'AI3独立思考(2-8秒)');
advance(9500);
if (S.claim && !S.waitOpen) advance(Math.max(0, S.claim.deadline - fakeNow) + 100);
ok(!S.claim, '等等窗3秒过期自动清');
ok(S.demoSettle || S.rivers[3].length === 2, 'AI3行动(自摸或出牌)');

console.log('场景5: 他人回合出牌被拒(少牌防护)');
setup({aiCanPong4:false, myPair:true});
S.resolveClaims(3, 4);
advance(3100);
ok(S.myTurn && S.hand.length === 14, '轮到我摸牌');
S.myTurn = false; S.claim = null;
S.aiSchedule(1, 2000, () => {});
S.doDiscard(0);
ok(S.hand.length === 14, 'myTurn=false时出牌被拒(不丢牌)');

console.log('场景6: 小跳过按钮立即关窗续走');
setup({aiCanPong4:false, myPair:true});
S.resolveClaims(3, 4);
click(WAIT[0] + BW / 2, WAIT[1] + GAP * .92 + BH * .85 / 2);
ok(!S.claim && !S.waitOpen && S.myTurn, '小跳过立即关窗并摸牌');

console.log('场景7: 灰窗口点碰/杠给提示不误触');
setup({aiCanPong4:false, myPair:false});
S.resolveClaims(3, 4);
click(WAIT[0] + BW / 2, WAIT[1] + BH / 2);
click(CLAIM[0] + BW / 2, CLAIM[1] + BH / 2);
ok(S.waitOpen && S.tip === '这张牌碰不了', '灰碰提示');
ok(S.claim !== null && S.myMelds.length === 0, '未误碰');

console.log('场景8: AI抢碰不开等等窗');
setup({aiCanPong4:true, myPair:false});
S.resolveClaims(3, 4);
ok(!S.claim, 'AI想碰直接碰走不开等等窗');
ok(S.aiMelds.some(m => m.length), 'AI副露了碰牌');

console.log('场景9: 自摸胡正常(吃牌胡已删)');
setup({aiCanPong4:false, myPair:true});
S.hand = [0,0,0,1,2,3,4,5,6,7,8,9,12,12];
S.myTurn = true; S.claim = null; S.waitOpen = false;
ok(S.winCheck(S.hand, 0), '标准胡牌手牌可胡');
ok(!S.claim, '无吃牌胡窗口(claim不因胡牌挂起)');

console.log(`\nSMOKE ${fail === 0 ? 'PASS' : 'FAIL'}: ${pass} ok, ${fail} fail`);
process.exit(fail ? 1 : 0);
