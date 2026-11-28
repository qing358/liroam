/**
 * 功能开关（计划 K1）在老买家端的判定。已关路由名只来自 GET /buyer/liroam/features 的 buyerRoutes（后端种子 R__liroam_shell_features），
 * 头部导航、会员中心菜单、装修链接与路由守卫都经这里判断，前端不另维护清单。
 */

/** buyer-api 拒绝已关功能时的错误码（K1） */
export const FEATURE_DISABLED_CODE = 91001;

/** 从接口响应取已关路由名；失败或格式不对一律当作没有关闭项（页面照常显示，资金与数据入口由后端拦截）。 */
export function closedRoutesOf(response) {
  const routes = response && response.success ? response.result?.buyerRoutes : null;
  return Array.isArray(routes) ? routes.filter(name => typeof name === 'string' && name) : [];
}

function asSet(closed) {
  return closed instanceof Set ? closed : new Set(closed || []);
}

/** 路由本身或任一上级路由名已关闭。route 为 vue-router 解析结果（name、matched）。 */
export function routeIsClosed(route, closed) {
  const set = asSet(closed);
  if (!route || set.size === 0) return false;
  if (route.name && set.has(route.name)) return true;
  return (route.matched || []).some(record => record && record.name && set.has(record.name));
}

/** 站内链接解析到已关路由才算关闭；外链、空地址、解析失败放行。resolve 一般为 router.resolve。 */
export function targetIsClosed(resolve, target, closed) {
  if (!target || asSet(closed).size === 0) return false;
  if (typeof target === 'string' && /^[a-z][a-z0-9+.-]*:/i.test(target)) return false;
  try {
    return routeIsClosed(resolve(target), closed);
  } catch {
    return false;
  }
}

/** 去掉 key 字段指向已关功能的条目（装修卡片、轮播、快捷入口等），其余保序。 */
export function openOnly(items, isOpen, key = 'url') {
  return Array.isArray(items) ? items.filter(item => !item || !item[key] || isOpen(item[key])) : [];
}

/** 会员中心菜单：menus[].path 为路由名；去掉已关项，整组为空时去掉该组。 */
export function visibleMenus(groups, closed) {
  const set = asSet(closed);
  return (groups || [])
    .map(group => ({ ...group, menus: (group.menus || []).filter(menu => !set.has(menu.path)) }))
    .filter(group => group.menus.length > 0);
}
