import lazyLoading from "./lazyLoading.js";
import { getRouter } from "./router-holder";
import { useAppStore } from "@/stores/app";
import Cookies from "js-cookie";

let util = {};

/** 已弃用、前端未实现或已移除的菜单 frontRoute，注册路由时跳过 */
const DEPRECATED_FRONT_ROUTES = new Set([
  "sys/message/sms",
  "sys/message/smsSign",
  "goods/goods-manage/spec",
  "member/list/memberRecycle",
  "order/order/fictitiousOrderList",
  "promotions/flash-discount",
  "promotions/nth-item-discount",
]);

function isDeprecatedMenu(menu) {
  return menu.frontRoute && DEPRECATED_FRONT_ROUTES.has(menu.frontRoute);
}

/** 动态菜单路由 name，用于登出或重新注册时清理 */
util.dynamicRouteNames = [];

util.normalizeRoutePath = function (path) {
  return String(path || "")
    .replace(/^\/+/, "")
    .replace(/\/+$/, "");
};

util.isSameRoutePage = function (a, b) {
  if (!a || !b) return false;
  if (a.name && b.name && a.name === b.name) return true;
  const pathA = util.normalizeRoutePath(a.path);
  const pathB = util.normalizeRoutePath(b.path);
  return !!(pathA && pathB && pathA === pathB);
};

util.findOpenedPageIndex = function (pageOpenedList, name, path) {
  const normalizedPath = util.normalizeRoutePath(path);
  return pageOpenedList.findIndex(
    (item) =>
      item.name === name ||
      (normalizedPath &&
        util.normalizeRoutePath(item.path) === normalizedPath)
  );
};

util.clearDynamicRoutes = function () {
  const router = getRouter();
  if (!router) return;
  util.dynamicRouteNames.forEach((name) => {
    if (router.hasRoute(name)) {
      router.removeRoute(name);
    }
  });
  util.dynamicRouteNames = [];
};

util.collectLeafRoutes = function (routes, result = [], parentPath = "") {
  routes.forEach((route) => {
    let segment = route.path != null ? String(route.path) : "";
    segment = segment.replace(/^\//, "");
    const fullPath = [parentPath, segment].filter(Boolean).join("/");
    const hasChildren = route.children && route.children.length > 0;

    if (hasChildren) {
      util.collectLeafRoutes(route.children, result, fullPath);
    } else if (
      route.name &&
      route.component &&
      !String(route.name).endsWith("__layout")
    ) {
      result.push({
        path: fullPath || segment || route.name,
        name: route.name,
        component: route.component,
        meta: route.meta || {},
      });
    }
  });
  return result;
};

util.attachFirstRouterName = function(menuData) {
  if (!Array.isArray(menuData)) return [];
  for (let i = 0; i < menuData.length; i++) {
    let t = menuData[i].children || [];
    for (let k = 0; k < t.length; k++) {
      let tt = t[k].children || [];
      for (let z = 0; z < tt.length; z++) {
        tt[z].children = null;
        // 给所有三级路由添加字段，显示一级菜单name，方便点击页签时的选中筛选
        tt[z].firstRouterName = menuData[i].name;
      }
    }
  }
  return menuData;
};

/** Vue Router 4：动态路由必须挂到 otherRouter 下，且刷新/热更新后需重新注册 */
util.registerDynamicRoutes = function (menuData, options = {}) {
  const router = getRouter();
  if (!router) return;
  util.attachFirstRouterName(menuData);
  const { rematch = true } = options;
  const pendingPath = router.currentRoute.value.fullPath;
  const pendingUnmatched = router.currentRoute.value.matched.length === 0;

  util.clearDynamicRoutes();
  const constRoutes = [];
  util.initAllMenuData(constRoutes, menuData);

  const leaves = [];
  constRoutes.forEach((top) => {
    const base = (top.path || "").replace(/^\//, "");
    if (top.children && top.children.length) {
      util.collectLeafRoutes(top.children, leaves, base);
    } else if (
      top.name &&
      top.component &&
      !String(top.name).endsWith("__layout")
    ) {
      leaves.push({
        path: base || top.name,
        name: top.name,
        component: top.component,
        meta: top.meta || {},
      });
    }
  });

  leaves.forEach((leaf) => {
    const path = util.normalizeRoutePath(leaf.path || leaf.name);
    if (router.hasRoute(leaf.name)) {
      return;
    }
    router.addRoute("otherRouter", {
      path,
      name: leaf.name,
      component: leaf.component,
      meta: leaf.meta,
    });
    util.dynamicRouteNames.push(leaf.name);
  });

  if (!router.hasRoute("error-404")) {
    router.addRoute({
      path: "/:pathMatch(.*)*",
      name: "error-404",
      component: lazyLoading("error-page/404"),
      meta: { title: "404-页面不存在" },
    });
    util.dynamicRouteNames.push("error-404");
  }

  if (
    rematch &&
    pendingUnmatched &&
    pendingPath &&
    pendingPath !== "/login"
  ) {
    const resolved = router.resolve(pendingPath);
    if (resolved.matched.length > 0) {
      router.replace(pendingPath).catch(() => {});
    }
  }
};

/** 从 localStorage 恢复动态路由（刷新深链前必须先注册，避免 /member/xxx 无匹配） */
util.bootstrapDynamicRoutesFromCache = function () {
  if (!Cookies.get("userInfoManager")) {
    return false;
  }
  try {
    const raw = window.localStorage.getItem("menuData");
    if (!raw) {
      return false;
    }
    util.registerDynamicRoutes(JSON.parse(raw), { rematch: false });
    return true;
  } catch (e) {
    console.warn("[router] menuData parse failed", e);
    return false;
  }
};

util.title = function(title) {
  title = title || "运营后台";
  window.document.title = title;
};
// 判断元素是否存在于数组中
util.oneOf = function(ele, targetArr) {
  if (targetArr.indexOf(ele) >= 0) {
    return true;
  } else {
    return false;
  }
};

// 打开新的页面
util.openNewPage = function(name, argu, query) {
  const appStore = useAppStore();
  let pageOpenedList = appStore.pageOpenedList;
  const router = getRouter();
  const currentRoute = router ? router.currentRoute.value : null;
  const currentPath = currentRoute && (!name || currentRoute.name === name) ? currentRoute.path : "";
  const openedIndex = util.findOpenedPageIndex(pageOpenedList, name, currentPath);
  if (openedIndex >= 0) {
    appStore.updateOpenedList({
      index: openedIndex,
      argu: argu,
      query: query
    });
    return;
  }
  const findTagInStore = () => {
    let matched = appStore.tagsList.filter(item => {
      if (item.children) {
        return name == item.children[0].name;
      } else {
        return name == item.name;
      }
    })[0];
    if (!matched) {
      matched = appStore.tagsList.find((item) => {
        const candidate = item.children ? item.children[0] : item;
        return util.isSameRoutePage(candidate, { name, path: currentPath });
      });
      if (matched && matched.children) {
        matched = matched.children[0];
      }
    }
    return matched;
  };

  let tag = findTagInStore();
  if (!tag && typeof window !== "undefined" && window.localStorage) {
    try {
      const raw = window.localStorage.getItem("menuData");
      if (raw) {
        util.initMenuData(JSON.parse(raw));
        tag = findTagInStore();
      }
    } catch (e) {
      // ignore parse error
    }
  }
  if (!tag && router && name && router.hasRoute(name)) {
    const routeRecord = router.getRoutes().find((r) => r.name === name);
    if (routeRecord) {
      const rawTitle = routeRecord.meta && routeRecord.meta.title ? String(routeRecord.meta.title) : name;
      tag = {
        title: rawTitle.replace(/\s*-\s*运营后台$/, ""),
        path: routeRecord.path,
        name: routeRecord.name,
      };
    }
  }
  if (tag) {
    tag = tag.children ? tag.children[0] : tag;
    const tagObj = { ...tag, name: name || tag.name };
    if (argu) {
      tagObj.argu = argu;
    }
    if (query) {
      tagObj.query = query;
    }
    appStore.increateTag(tagObj);
  }
};

util.toDefaultPage = function(routers, name, route, next) {
  let len = routers.length;
  let i = 0;
  let notHandle = true;
  while (i < len) {
    if (
      routers[i].name == name &&
      routers[i].children &&
      routers[i].redirect == undefined
    ) {
      route.replace({
        name: routers[i].children[0].name
      });
      notHandle = false;
      next();
      break;
    }
    i++;
  }
  if (notHandle) {
    next();
  }
};

util.initRouter = function() {
  // 初始化路由
  const appStore = useAppStore();
  const constRoutes = [];
  const otherRoutes = [];

  // 404路由需要和动态路由一起加载
  const otherRouter = [
    {
      path: "/:pathMatch(.*)*",
      name: "error-404",
      meta: {
        title: "404-页面不存在"
      },
      frontRoute: "error-page/404"
    }
  ];
  // 判断用户是否登录
  let userInfo = Cookies.get("userInfoManager");
  if (!userInfo) {
    // 未登录
    return;
  }
  if (!appStore.added) {
    const cachedRaw = window.localStorage.getItem("menuData");
    if (cachedRaw) {
      try {
        const cachedMenu = util.attachFirstRouterName(JSON.parse(cachedRaw));
        util.registerDynamicRoutes(cachedMenu, { rematch: false });
        util.initMenuData(cachedMenu);
      } catch (e) {
        // ignore cache error
      }
    }
    // 第一次加载 读取数据
    // 加载菜单
    import("@/api/index").then(({ getCurrentPermissionList }) => {
      getCurrentPermissionList().then(res => {
      if (!res.success) return false;
      let menuData = res.result;

      if (!menuData) {
        return;
      }
      util.attachFirstRouterName(menuData);
      util.initAllMenuData(constRoutes, menuData);
      util.registerDynamicRoutes(menuData);
      appStore.updateAppRouter(
        constRoutes.filter((item) => item.children && item.children.length > 0)
      );
      util.initMenuData(menuData);
      // 缓存数据 修改加载标识
      window.localStorage.setItem("menuData", JSON.stringify(menuData));
      appStore.setAdded(true);
      });
    });
  } else {
    // 读取缓存数据
    let data = window.localStorage.getItem("menuData");
    if (!data) {
      appStore.setAdded(false);
      return;
    }
    let menuData = util.attachFirstRouterName(JSON.parse(data));
    util.registerDynamicRoutes(menuData);
    util.initMenuData(menuData);
  }
};

// 添加所有顶部导航栏下的菜单路由
util.initAllMenuData = function(constRoutes, data) {
  let allMenuData = [];
  data.forEach(e => {
    if (e.level == 0) {
      e.children.forEach(item => {
        allMenuData.push(item);
      });
    }
  });
  util.initRouterNode(constRoutes, allMenuData);
};

// 生成菜单格式数据
util.initMenuData = function(data) {
  const appStore = useAppStore();
  const menuRoutes = [];
  let menuData = util.attachFirstRouterName(data);
  // 顶部菜单 —— 首页固定置顶
  let navList = [{ name: 'home_index', title: '首页' }];
  menuData.forEach(e => {
    let nav = {
      name: e.name,
      title: e.title
    };
    navList.push(nav);
  });
  if (navList.length < 1) {
    return;
  }
  // 存入pinia
  appStore.setNavList(navList);

  // 无论当前 currNav 是否为 home_index，始终先把全量菜单路由同步进 routers 与 tagsList，
  // 确保强刷页面后未点左侧菜单时，从运营手册或任意位置跨模块跳转都能立即在页签栏显示中文菜单名。
  const allConstRoutes = [];
  util.initAllMenuData(allConstRoutes, menuData);
  appStore.updateAppRouter(
    allConstRoutes.filter((item) => item.children && item.children.length > 0)
  );
  let tagsList = [];
  appStore.routers.map(item => {
    if (!item || !item.children) return;
    if (item.children.length <= 1) {
      if (item.children[0]) tagsList.push(item.children[0]);
    } else {
      tagsList.push(...item.children);
    }
  });
  appStore.setTagsList(tagsList);

  let currNav = window.localStorage.getItem("currNav");
  if (currNav) {
    // 读取缓存title
    for (var item of navList) {
      if (item.name == currNav) {
        appStore.setCurrNavTitle(item.title);
        break;
      }
    }
  } else {
    // 默认首页
    currNav = 'home_index';
    appStore.setCurrNavTitle('首页');
  }
  appStore.setCurrNav(currNav);
  // 首页不需要二级菜单
  if (currNav === 'home_index') {
    appStore.updateMenulist([]);
    return;
  }
  for (let item of menuData) {
    if (item.name == currNav) {
      // 过滤
      menuData = item.children;
      break;
    }
  }
  util.initRouterNode(menuRoutes, menuData);
  // 刷新界面菜单
  appStore.updateMenulist(
    menuRoutes.filter(item => item.children.length > 0)
  );
};

// 生成路由节点
util.initRouterNode = function(routers, data) {
  // data为所有子菜单数据

  for (let item of data) {
    if (isDeprecatedMenu(item)) {
      continue;
    }
    const menu = Object.assign({}, item);
    const hasChildren = item.children && item.children.length > 0;
    if (
      !hasChildren &&
      (menu.frontRoute === "promotions/full-discount/full-discount" ||
        menu.name === "full-discount" ||
        menu.name === "full-cut-activity") &&
      menu.title === "满额活动"
    ) {
      menu.title = "满减活动";
    }

    if (hasChildren) {
      menu.children = [];
      // Vue Router 4：父子路由 name 必须不同，后端菜单常出现同名父子节点
      if (menu.name) {
        menu.name = `${menu.name}__layout`;
      }
      util.initRouterNode(menu.children, item.children);
      // 分组节点通常无页面，仅在有 frontRoute 时挂载组件
      if (menu.frontRoute) {
        menu.component = lazyLoading(menu.frontRoute);
      } else {
        delete menu.component;
      }
    } else if (menu.frontRoute) {
      menu.component = lazyLoading(menu.frontRoute);
    }

    const meta = {};
    meta.title = menu.title ? menu.title + " - 运营后台" : null;
    meta.firstRouterName = item.firstRouterName;
    menu.meta = meta;

    routers.push(menu);
  }
};

export default util;
