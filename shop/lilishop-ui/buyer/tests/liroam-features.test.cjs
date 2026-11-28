/**
 * 功能开关（计划 K1）在老买家端的判定：已关路由名来自 GET /buyer/liroam/features，导航、会员菜单、装修链接、路由守卫共用这一组函数。
 */
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

function load() {
  const source = fs.readFileSync(path.join(__dirname, '../src/utils/features.js'), 'utf8').replace(/^export /gm, '');
  return new Function(source + '; return { FEATURE_DISABLED_CODE, closedRoutesOf, routeIsClosed, targetIsClosed, openOnly, visibleMenus };')();
}

const { FEATURE_DISABLED_CODE, closedRoutesOf, routeIsClosed, targetIsClosed, openOnly, visibleMenus } = load();

const routes = {
  '/home/Coupons': { name: 'Coupons', matched: [{ name: undefined }, { name: 'Coupons' }] },
  '/home/MyOrder': { name: 'MyOrder', matched: [{ name: undefined }, { name: 'MyOrder' }] },
  '/coupon': { name: 'coupon', matched: [{ name: 'coupon' }] },
  '/goodsList?keyword=%E6%97%A5%E6%9C%AC': { name: 'GoodsList', matched: [{ name: 'GoodsList' }] },
};
function resolve(target) {
  const key = typeof target === 'string' ? target : target.path;
  if (!routes[key]) throw new Error('no match');
  return routes[key];
}

test('被拦错误码与契约 K1 一致', () => {
  assert.equal(FEATURE_DISABLED_CODE, 91001);
});

test('已关路由：取 result.buyerRoutes；失败、缺字段、非数组一律视为没有关闭项', () => {
  assert.deepEqual(closedRoutesOf({ success: true, result: { featureKeys: ['coupon'], buyerRoutes: ['coupon', 'Coupons'] } }), ['coupon', 'Coupons']);
  assert.deepEqual(closedRoutesOf({ success: false, code: 500 }), []);
  assert.deepEqual(closedRoutesOf({ success: true, result: null }), []);
  assert.deepEqual(closedRoutesOf({ success: true, result: { buyerRoutes: 'coupon' } }), []);
  assert.deepEqual(closedRoutesOf(undefined), []);
  assert.deepEqual(closedRoutesOf({ success: true, result: { buyerRoutes: ['coupon', '', null, 3] } }), ['coupon']);
});

test('路由关闭：本身或任一上级路由名在已关集合中；没有关闭项时都放行', () => {
  const closed = ['Coupons', 'coupon'];
  assert.equal(routeIsClosed({ name: 'Coupons', matched: [{ name: undefined }, { name: 'Coupons' }] }, closed), true);
  assert.equal(routeIsClosed({ name: 'MyOrder', matched: [{ name: undefined }, { name: 'MyOrder' }] }, closed), false);
  assert.equal(routeIsClosed({ name: 'Child', matched: [{ name: 'coupon' }, { name: 'Child' }] }, closed), true);
  assert.equal(routeIsClosed({ name: 'Coupons' }, new Set(closed)), true);
  assert.equal(routeIsClosed({ name: 'Coupons', matched: [] }, []), false);
  assert.equal(routeIsClosed(null, closed), false);
});

test('链接目标：站内地址解析到已关路由才算关闭；外链、空地址、解析失败放行', () => {
  const closed = ['Coupons', 'coupon'];
  assert.equal(targetIsClosed(resolve, '/home/Coupons', closed), true);
  assert.equal(targetIsClosed(resolve, { path: '/coupon' }, closed), true);
  assert.equal(targetIsClosed(resolve, '/home/MyOrder', closed), false);
  assert.equal(targetIsClosed(resolve, 'https://example.com/coupon', closed), false);
  assert.equal(targetIsClosed(resolve, '', closed), false);
  assert.equal(targetIsClosed(resolve, '/unknown', closed), false);
  assert.equal(targetIsClosed(resolve, '/home/Coupons', []), false);
});

test('装修条目：按 url（或指定字段）去掉指向已关路由的项，其余原样保序；非数组返回空数组', () => {
  const closed = ['coupon', 'Coupons'];
  const isOpen = target => !targetIsClosed(resolve, target, closed);
  const cards = [
    { title: '日韩出行', url: '/goodsList?keyword=%E6%97%A5%E6%9C%AC' },
    { title: '领券中心', url: '/coupon' },
    { title: '外链', url: 'https://example.com' },
    { title: '无链接' },
  ];
  assert.deepEqual(openOnly(cards, isOpen).map(c => c.title), ['日韩出行', '外链', '无链接']);
  assert.deepEqual(openOnly([{ path: '/home/Coupons' }, { path: '/home/MyOrder' }], isOpen, 'path'), [{ path: '/home/MyOrder' }]);
  assert.deepEqual(openOnly(null, isOpen), []);
});

test('会员中心菜单：去掉已关的菜单项，整组都关掉时去掉该组，不改原数组', () => {
  const groups = [
    { title: '订单中心', display: true, menus: [{ path: 'MyOrder' }, { path: 'AfterSale' }] },
    { title: '会员中心', display: true, menus: [{ path: 'Favorites' }, { path: 'MyTracks' }] },
  ];
  const visible = visibleMenus(groups, ['AfterSale', 'Favorites', 'MyTracks']);
  assert.deepEqual(visible.map(g => g.title), ['订单中心']);
  assert.deepEqual(visible[0].menus.map(m => m.path), ['MyOrder']);
  assert.equal(groups[0].menus.length, 2);
  assert.deepEqual(visibleMenus(groups, []).map(g => g.menus.length), [2, 2]);
});

test('读开关是匿名请求：读不到不弹登录、不提示、不久等', () => {
  const source = fs.readFileSync(path.join(__dirname, '../src/api/liroam.js'), 'utf8')
    .replace(/^import .*$/gm, '').replace(/^export /gm, '');
  const sent = [];
  const api = new Function('request', 'Method', source + '; return { getClosedFeatures };')(
    (config) => { sent.push(config); return Promise.resolve(); }, { GET: 'GET' });
  api.getClosedFeatures();
  assert.equal(sent[0].url, '/buyer/liroam/features');
  assert.equal(sent[0].skipAuthHandler, true);
  assert.equal(sent[0].skipMessage, true);
  assert.ok(sent[0].timeout > 0);
});
