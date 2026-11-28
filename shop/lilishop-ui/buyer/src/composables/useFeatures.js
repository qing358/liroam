import { ref } from "vue";
import { useRouter } from "vue-router";
import { getClosedFeatures } from "@/api/liroam.js";
import { closedRoutesOf, openOnly, targetIsClosed } from "@/utils/features";

// 全局共享已关路由名；路由守卫每次切页按需刷新（一分钟内复用），读不到时保留上次结果。
const REFRESH_MS = 60 * 1000;
const closedRoutes = ref([]);
let loadedAt = 0;
let pendingRequest = null;

export function loadClosedRoutes() {
  if (loadedAt && Date.now() - loadedAt < REFRESH_MS) {
    return Promise.resolve(closedRoutes.value);
  }
  if (!pendingRequest) {
    pendingRequest = getClosedFeatures()
      .then((res) => {
        if (res && res.success) closedRoutes.value = closedRoutesOf(res);
      })
      .catch(() => {})
      .finally(() => {
        loadedAt = Date.now();
        pendingRequest = null;
      })
      .then(() => closedRoutes.value);
  }
  return pendingRequest;
}

/** 后端回了「该功能暂未开放」，说明页面上的开关已过期，下次切页重新读取。 */
export function forgetClosedRoutes() {
  loadedAt = 0;
}

/** 组件内判断链接是否可达：isOpen(地址或路由对象)、openItems(装修条目, 字段名)。 */
export function useFeatures() {
  const router = useRouter();
  const isOpen = (target) => !targetIsClosed(router.resolve, target, closedRoutes.value);
  const openItems = (items, key = "url") => openOnly(items, isOpen, key);
  return { closedRoutes, isOpen, openItems };
}
