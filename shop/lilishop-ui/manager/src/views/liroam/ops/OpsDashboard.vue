<template>
  <div class="search ops-dashboard" v-loading="booting">
    <!-- 对标上游 home.scss .card：白底厚面板，不用整页透明叠雾青 -->
    <div class="dash-panel">
      <div class="dash-head">
        <span class="dash-title">运营看板</span>
        <span v-if="loadedAt" class="dash-hint">更新于 {{ loadedAt }}</span>
        <el-button type="primary" size="small" class="dash-refresh" :loading="loading" @click="load">刷新</el-button>
      </div>

      <el-empty v-if="!access.ops && !access.money" description="运营看板需在角色管理中授权后查看" />

      <template v-else>
        <template v-if="access.ops">
          <h4 class="dash-section-title">待处理</h4>
          <div class="dash-row">
            <div
              v-for="b in board.backlogs"
              :key="b.key"
              class="dash-tile"
              :class="{ link: !!backlogTarget(b) }"
              @click="go(backlogTarget(b))"
            >
              <div class="dash-value" :class="{ warn: b.count > 0 }">{{ booting ? "—" : b.count }}</div>
              <div class="dash-label">{{ BACKLOG_TITLES[b.key] || b.label }}</div>
              <div class="dash-sub">{{ b.label }}</div>
            </div>
            <div class="dash-tile" :class="{ link: canGo(ALERTS_ROUTE) }" @click="go({ name: ALERTS_ROUTE })">
              <div
                class="dash-value"
                :class="{ danger: alertCount.critical > 0, warn: !alertCount.critical && alertCount.warn > 0 }"
              >
                {{ booting ? "—" : board.alerts.length }}
              </div>
              <div class="dash-label">告警</div>
              <div class="dash-sub">严重 {{ alertCount.critical }} · 注意 {{ alertCount.warn }}</div>
            </div>
          </div>
        </template>

        <template v-if="access.money">
          <h4 class="dash-section-title">今日经营</h4>
          <div class="metric-grid">
            <div
              v-for="f in MONEY_FIGURES"
              :key="f.key"
              class="dash-tile"
              :class="{ link: canGo(REPORTS_ROUTE) }"
              @click="go({ name: REPORTS_ROUTE })"
            >
              <div class="dash-label">{{ f.label }}</div>
              <div class="dash-value dash-value--metric">{{ today && !booting ? f.value(today) : "—" }}</div>
              <div class="dash-sub">{{ today && !booting ? f.sub(today) : "" }}</div>
            </div>
          </div>
        </template>

        <template v-if="access.ops">
          <h4 class="dash-section-title">当前告警</h4>
          <el-empty v-if="!booting && !loading && !board.alerts.length" description="当前没有告警" :image-size="60" />
          <template v-else-if="booting || loading || board.alerts.length">
            <el-table v-loading="loading && !booting" border :data="board.alerts.slice(0, ALERT_ROWS)" style="width: 100%">
              <el-table-column label="级别" width="90" align="center">
                <template #default="{ row }">
                  <el-tag :type="alertLevelTag(row.level)" size="small">{{ row.level === "CRITICAL" ? "严重" : "注意" }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="title" label="告警" min-width="180" />
              <el-table-column prop="count" label="数量" width="80" align="center" />
              <el-table-column prop="detail" label="说明" min-width="320" show-overflow-tooltip />
            </el-table>
            <div v-if="board.alerts.length > ALERT_ROWS" class="dash-hint dash-more">
              另有 {{ board.alerts.length - ALERT_ROWS }} 条，到运营告警查看全部
            </div>
          </template>
        </template>
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from "vue";
import { useRouter } from "vue-router";
import { useAppStore } from "@/stores/app";
import { getOpsDashboard, getOpsOverview } from "@/api/liroam";
import { alertLevelTag, fenToYuan, listOf, ymd } from "@/utils/liroam";

defineOptions({ name: "liroam-ops-dashboard" });

// 路由名即 R__liroam_menu 的菜单 name；角色有该菜单才注册路由，与后端按菜单授权的接口一致。
const DASHBOARD_ROUTES = ["liroamOpsDashboard", "liroamOpsAlerts", "liroamOpsOverview"];
const ALERTS_ROUTE = "liroamOpsAlerts";
const REPORTS_ROUTE = "liroamOpsReports";
const BACKLOG_TARGETS = {
  PENDING_CREDENTIAL: { name: "liroamCards", query: { status: "PROVISIONED" } },
  MANUAL_TASKS: { name: "liroamManualTasks" },
};
const BACKLOG_TITLES = { PENDING_CREDENTIAL: "待交码", MANUAL_TASKS: "人工待办" };
const ALERT_ROWS = 5;
const MONEY_FIGURES = [
  { key: "lines", label: "今日订单行", value: (t) => t.lines, sub: (t) => `交付卡数 ${t.cardsDelivered}` },
  {
    key: "paid",
    label: "今日实付",
    value: (t) => `¥${fenToYuan(t.shopPaidFen + t.channelPaidFen)}`,
    sub: (t) => `商城 ¥${fenToYuan(t.shopPaidFen)} · 渠道 ¥${fenToYuan(t.channelPaidFen)}`,
  },
  {
    key: "gross",
    label: "今日毛利",
    value: (t) => `¥${fenToYuan(t.grossFen)}`,
    sub: (t) => `退款 ¥${fenToYuan(t.refundFen)} · 成本 ¥${fenToYuan(t.costFen)}`,
  },
];

const router = useRouter();
const appStore = useAppStore();
const loading = ref(false);
const booting = ref(true);
const loadedAt = ref("");
const board = reactive({ backlogs: [], alerts: [] });
const today = ref(null);
const access = reactive({ ops: false, money: false });

const alertCount = computed(() => ({
  critical: board.alerts.filter((a) => a.level === "CRITICAL").length,
  warn: board.alerts.filter((a) => a.level !== "CRITICAL").length,
}));

function canGo(name) {
  return router.hasRoute(name);
}

function backlogTarget(b) {
  const target = BACKLOG_TARGETS[b.key];
  return target && canGo(target.name) ? target : null;
}

function go(target) {
  if (target && canGo(target.name)) router.push(target);
}

async function load() {
  access.ops = DASHBOARD_ROUTES.some(canGo);
  access.money = canGo(REPORTS_ROUTE);
  if (!access.ops && !access.money) {
    booting.value = false;
    return;
  }
  loading.value = true;
  try {
    const day = ymd(new Date());
    const [d, r] = await Promise.all([
      access.ops ? getOpsDashboard() : null,
      access.money ? getOpsOverview({ from: day, to: day }) : null,
    ]);
    if (d && d.success) Object.assign(board, { backlogs: listOf(d.result.backlogs), alerts: listOf(d.result.alerts) });
    if (r && r.success) today.value = r.result.totals;
    loadedAt.value = new Date().toLocaleTimeString("zh-CN", { hour12: false });
  } catch {
    // 请求层已提示错误
  } finally {
    loading.value = false;
    booting.value = false;
  }
}

watch(() => appStore.menuList, load);
onMounted(load);
</script>

<style scoped>
/* 一层白面板（对标上游 home.scss .card），tile 只做一层浅底 — 禁止节再套雾青 */
.dash-panel {
  margin: 0 0 20px;
  padding: 4px 20px 20px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  box-shadow: 1px 3px 12px color-mix(in srgb, var(--el-border-color) 30%, transparent);
}

.dash-head {
  display: flex;
  align-items: center;
  margin: 16px 0 12px;
}

.dash-title {
  font-size: 18px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.dash-hint {
  margin-left: 10px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.dash-refresh {
  margin-left: auto;
}

.dash-section-title {
  margin: 20px 0 12px;
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.dash-row {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

/* 对标 home.scss .todo-item / .today-item：白面板上的单层浅底块 */
.dash-tile {
  flex: 1 1 160px;
  max-width: 280px;
  min-height: 84px;
  padding: 14px 16px;
  border: 1px solid transparent;
  border-radius: 4px;
  /* 对标上游 todo-item 浅灰块，比雾青更易在白面板上读出层次 */
  background: var(--el-fill-color-light);
  display: flex;
  flex-direction: column;
  justify-content: center;
}

.metric-grid .dash-tile {
  max-width: none;
}

.dash-tile.link {
  cursor: pointer;
}

/* 可点反馈：只改底/边，不抬起、不加阴影 */
.dash-tile.link:hover {
  background: var(--el-color-primary-light-9, var(--lr-mist));
  border-color: var(--el-color-primary);
}

.dash-tile.link:active {
  background: var(--el-color-primary-light-8, var(--lr-primary-light-8));
}

.dash-tile.link:focus-visible {
  outline: 2px solid var(--el-color-primary-light-5);
  outline-offset: 2px;
}

.dash-label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.dash-value {
  font-size: 24px;
  font-weight: 700;
  line-height: 1.2;
  color: var(--el-text-color-primary);
}

.dash-row .dash-value {
  margin-bottom: 4px;
}

.metric-grid .dash-value {
  margin-top: 6px;
}

.dash-value--metric {
  color: var(--lr-primary, var(--el-color-primary));
}

.dash-value.warn {
  color: var(--el-color-warning);
}

.dash-value.danger {
  color: var(--el-color-danger);
}

.dash-sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.dash-more {
  margin-top: 10px;
}

@media (max-width: 1100px) {
  .metric-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 720px) {
  .metric-grid {
    grid-template-columns: 1fr;
  }

  .dash-tile {
    max-width: none;
  }
}
</style>
