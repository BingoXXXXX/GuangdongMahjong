const fs = require('fs');
const vm = require('vm');
const path = require('path');

const html = fs.readFileSync(path.join(__dirname, '..', 'preview.html'), 'utf8');
const code = html.match(/<script>([\s\S]*)<\/script>/)[1];

let fakeNow = 0;
let timerId = 1;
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
  console, Math, JSON, Object, Array, Set, Map,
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

function setup(pongableByAI, myPair) {
  S.exitNet();
  timers.clear();
  S.diceAnim = null;
  S.aiTO = null; S.aiTok = (S.aiTok || 0) + 1;
  S.dealRound();
  const no4 = [0,1,2,3,5,6,7,8,9,10,11,12,13];
  for (let i = 0; i < 3; i++) S.aiHands[i] = pongableByAI ? no4.slice() : [4,4,4,...no4.slice(0,10)];
  S.hand = myPair ? [4,4,5,6,7,8,9,10,11,12,13,14,15] : [5,6,7,8,9,10,11,12,13,14,15,16,17];
  S.rivers = [[],[],[],[4]];
  S.myTurn = false; S.claim = null; S.waitOpen = false;
}

console.log('场景1: 上家打出可碰牌, 等等按钮出现并可点碰');
setup(true, true);
S.resolveClaims(3, 4);
ok(S.claim && S.claim.auto && S.claim.blocking === true && S.claim.tile === 4, '阻塞claim出现 tile=4');
ok(!S.myTurn, '游戏暂停等决定');
advance(500);
ok(S.claim && !S.waitOpen, '500ms 后等等按钮仍在');
click(WAIT[0] + BW / 2, WAIT[1] + BH / 2);
ok(S.waitOpen === true, '点等等 -> waitOpen=true');
click(CLAIM[0] + BW / 2, CLAIM[1] + BH / 2);
ok(S.claim === null && S.myMelds.length === 1 && S.myMelds[0].t === 4, '点碰 -> 副露成功');
ok(S.rivers[3].length === 0, '河顶牌被碰走');
ok(S.myTurn === true && S.hand.length === 11, '碰后11张待出牌');

console.log('场景2: 可碰但不点 -> 3秒后自动继续');
setup(true, true);
S.resolveClaims(3, 4);
ok(S.claim && S.claim.blocking, 'claim 出现');
advance(1000);
ok(S.claim && !S.myTurn, '1秒时仍在等等窗口');
advance(2200);
ok(!S.claim, '3秒后 claim 自动清除');
ok(S.myTurn === true && S.hand.length === 14, '自动继续: 轮到我摸牌(14张)');

console.log('场景3: 点等等后不选 -> 3秒兜底自动跳过并继续');
setup(true, true);
S.resolveClaims(3, 4);
click(WAIT[0] + BW / 2, WAIT[1] + BH / 2);
ok(S.waitOpen, '等等已点开');
advance(3100);
ok(!S.claim && !S.waitOpen, '3秒后自动跳过');
ok(S.myTurn === true && S.hand.length === 14, '跳过后轮到我摸牌');

console.log('场景4: 我不碰但AI可碰 -> 超时后AI碰走');
setup(false, true);
S.resolveClaims(3, 4);
advance(3200);
ok(!S.claim, 'claim 清除');
const aiPonged = S.aiMelds.some(m => m.length && m[0].t === 4) || S.rivers[3].length === 0 && S.aiMelds.some(m => m.length);
ok(aiPonged, 'AI 碰走了该牌(队列续走)');

console.log('场景5: 任何出牌都开等等(我无对子, 非阻塞不暂停)');
setup(true, false);
S.resolveClaims(3, 4);
ok(S.claim && S.claim.blocking === false && S.claim.canPong === false, '非阻塞claim出现(无对子也开窗)');
ok(S.myTurn && S.hand.length === 14, '游戏不暂停: 已轮到我摸牌');
click(WAIT[0] + BW / 2, WAIT[1] + BH / 2);
ok(S.waitOpen, '无对子照样可以点等等');
click(CLAIM[0] + BW / 2, CLAIM[1] + 3 * GAP + BH / 2);
ok(!S.claim && !S.waitOpen && S.myTurn, '跳过关闭, 游戏不受影响');
S.doDiscard(0);
advance(400);
ok(S.hand.length === 13 && !S.claim, '出牌正常且claim已清');

console.log('场景6: 非阻塞claim不挡出牌');
setup(true, false);
S.resolveClaims(3, 4);
ok(S.claim && S.myTurn, 'claim挂着+轮到我');
S.doDiscard(0);
advance(400);
ok(!S.claim && S.hand.length === 13, '出牌即清claim');

console.log('场景7: 对家出牌也可开等等(f=2)');
setup(true, true);
S.resolveClaims(2, 4);
ok(S.claim && S.claim.blocking && S.claim.from === 2, 'f=2阻塞claim');
advance(3200);
ok((!S.claim || S.claim.from !== 2) && (S.myTurn || S.aiTimer || S.claim), 'f=2窗口关闭且游戏续走');

console.log('场景8: 灰色等等也能打断AI并恢复');
setup(false, false);
S.claim = {tile:9,canPong:false,canKong:false,from:1,deadline:fakeNow+3000,auto:true,blocking:false,qs:null,after:0};
S.waitOpen = false;
S.aiSchedule(1, 2000, () => {});
ok(S.claim && !S.claim.blocking, '非阻塞claim出现');
ok(S.aiTimer && S.aiTimer.pid === 1, 'AI1思考中');
click(WAIT[0] + BW / 2, WAIT[1] + BH / 2);
ok(S.waitOpen === true, '点灰色等等 -> 暂停');
ok(!S.aiTimer, 'AI思考被打断(计时器清除)');
advance(1000);
ok(!S.aiTimer && S.waitOpen, '暂停期间AI仍不出牌');
click(CLAIM[0] + BW / 2, CLAIM[1] + 3 * GAP + BH / 2);
ok(!S.waitOpen && !S.claim, '点跳过关闭');
ok(S.aiTimer && S.aiTimer.pid === 1, 'AI思考恢复(计时器还原)');
const before = S.aiTimer.until - fakeNow;
ok(before > 1950 && before <= 2100, '恢复剩余时间(暂停期不消耗)');
advance(2100);
ok(!S.aiTimer, '剩余时间到后AI行动');

console.log(`\nSMOKE ${fail === 0 ? 'PASS' : 'FAIL'}: ${pass} ok, ${fail} fail`);
process.exit(fail ? 1 : 0);
