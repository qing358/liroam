<template>
  <div class="search ops-dashboard">
    <el-empty v-if="!booting && !plan.head" description="运营看板需在角色管理中授权后查看" />

    <template v-else>
      <header class="dash-head">
        <div class="head-top">
          <span class="head-title">运营看板</span>
          <span class="head-date">{{ heading }}</span>
          <span v-if="loadedAt" class="head-updated">
            更新于 {{ loadedAt }}
            <el-icon v-if="refreshing" class="is-loading" :size="13"><Loading /></el-icon>
          </span>
          <div class="head-actions">
            <el-switch v-model="autoRefresh" size="small" inline-prompt active-text="自动" inactive-text="手动" />
            <el-button size="small" :loading="refreshing" @click="reload">刷新</el-button>
          </div>
        </div>

        <div class="head-figures">
          <template v-if="booting">
            <div v-for="n in 3" :key="n" class="fig fig-skeleton"><i /><i /></div>
          </template>
          <template v-else-if="plan.head === 'money'">
            <div v-if="trendError" class="head-error">
              加载失败，<el-link type="primary" underline="never" @click="loadTrend">重试</el-link>
            </div>
            <template v-else>
              <router-link v-for="f in moneyFigures" :key="f.key" class="fig fig-link" :to="{ name: REPORTS_ROUTE }">
                <span class="fig-label">{{ f.label }}</span>
                <span class="fig-value">{{ f.value }}</span>
                <span class="fig-sub">{{ f.sub }}</span>
                <OpsSparkline class="fig-spark" :values="f.spark" />
              </router-link>
            </template>
          </template>
          <template v-else>
            <div v-if="boardError" class="head-error">
              加载失败，<el-link type="primary" underline="never" @click="loadBoard">重试</el-link>
            </div>
            <template v-else>
              <div v-for="f in backlogFigures" :key="f.key" class="fig">
                <span class="fig-label">{{ f.label }}</span>
                <span class="fig-value">{{ f.value }}</span>
                <span class="fig-sub">{{ f.sub }}</span>
              </div>
            </template>
          </template>
        </div>
      </header>

      <section v-if="access.ops" class="panel upstream-panel">
        <div class="panel-head">
          <div class="upstream-head-left">
            <h4>上游全盘运行监控</h4>
            <span v-if="upstream.syncedAt" class="panel-hint">同步时间 {{ formatSyncTime(upstream.syncedAt) }}</span>
          </div>
          <el-button size="small" plain :loading="upstreamLoading" @click="loadUpstream">刷新上游数据</el-button>
        </div>
        <el-skeleton :loading="booting && upstreamLoading" animated :rows="2">
          <template #default>
            <div v-if="upstreamError" class="block-error">
              加载失败，<el-link type="primary" underline="never" @click="loadUpstream">重试</el-link>
            </div>
            <div v-else class="upstream-grid">
              <div class="upstream-card">
                <span class="upstream-label">上游总卡数</span>
                <span class="upstream-val">{{ upstream.totalCards }}</span>
                <span class="upstream-sub">空闲卡 {{ upstream.idleCount }} / 已预配 {{ upstream.provisionedCount }}</span>
              </div>
              <div class="upstream-card">
                <span class="upstream-label">在网与停机分布</span>
                <span class="upstream-val">{{ upstream.activatedCount }} <small>使用中</small></span>
                <span class="upstream-sub">已停机 {{ upstream.suspendedCount }} / 空闲卡 {{ upstream.idleCount }}</span>
              </div>
              <div class="upstream-card">
                <span class="upstream-label">全盘流量消耗</span>
                <span class="upstream-val">{{ formatFlowMb(upstream.totalDataMb) }}</span>
                <span class="upstream-sub">当月流量 {{ formatFlowMb(upstream.monthlyDataMb) }}</span>
              </div>
              <div class="upstream-card">
                <span class="upstream-label">语音与短信消耗</span>
                <span class="upstream-val">{{ upstream.totalVoiceMinutes }} <small>分钟</small></span>
                <span class="upstream-sub">短信 {{ upstream.totalSmsCount }} 条 / 活跃套餐 {{ upstream.activePackageCount }} 个</span>
              </div>
            </div>
          </template>
        </el-skeleton>
      </section>

      <div class="dash-grid">
        <div class="dash-col">
          <section v-if="plan.trend" class="panel">
            <div class="panel-head">
              <h4>经营趋势</h4>
              <el-radio-group v-model="range" size="small" @change="loadTrend">
                <el-radio-button v-for="n in TREND_RANGES" :key="n" :label="`${n} 日`" :value="n" />
              </el-radio-group>
            </div>
            <el-skeleton :loading="booting" animated :rows="6">
              <template #default>
                <div v-if="trendError" class="block-error">
                  加载失败，<el-link type="primary" underline="never" @click="loadTrend">重试</el-link>
                </div>
                <OpsTrendChart v-else-if="trendHasData" :series="series" />
                <el-empty v-else :description="`近 ${range} 日暂无订单`" :image-size="60" />
              </template>
            </el-skeleton>
          </section>

          <section v-if="plan.alerts" class="panel">
            <div class="panel-head">
              <h4>当前告警</h4>
              <span v-if="board.alerts.length > ALERT_ROWS" class="panel-hint">
                另有 {{ board.alerts.length - ALERT_ROWS }} 条
              </span>
            </div>
            <el-skeleton :loading="booting" animated :rows="3">
              <template #default>
                <div v-if="boardError" class="block-error">
                  加载失败，<el-link type="primary" underline="never" @click="loadBoard">重试</el-link>
                </div>
                <el-empty v-else-if="!board.alerts.length" description="当前没有告警" :image-size="60" />
                <el-table
                  v-else
                  class="alert-table"
                  :data="board.alerts.slice(0, ALERT_ROWS)"
                  :row-style="{ height: '44px' }"
                  style="width: 100%"
                >
                  <el-table-column label="级别" width="80">
                    <template #default="{ row }">
                      <el-tag :type="alertLevelTag(row.level)" size="small">{{ row.level === "CRITICAL" ? "严重" : "注意" }}</el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column prop="title" label="告警" min-width="160" show-overflow-tooltip />
                  <el-table-column prop="count" label="数量" width="70" />
                  <el-table-column prop="detail" label="说明" min-width="220" show-overflow-tooltip />
                  <el-table-column label="操作" width="90" align="right">
                    <template #default>
                      <router-link v-if="canGo(ALERTS_ROUTE)" class="row-link" :to="{ name: ALERTS_ROUTE }">去处理</router-link>
                    </template>
                  </el-table-column>
                </el-table>
              </template>
            </el-skeleton>
          </section>
        </div>

        <div class="dash-col">
          <section v-if="plan.backlog" class="panel">
            <div class="panel-head"><h4>待处理</h4></div>
            <el-skeleton :loading="booting" animated :rows="3">
              <template #default>
                <div v-if="boardError" class="block-error">
                  加载失败，<el-link type="primary" underline="never" @click="loadBoard">重试</el-link>
                </div>
                <div v-else class="todo-list">
                  <component
                    :is="row.to ? 'router-link' : 'div'"
                    v-for="row in todoRows"
                    :key="row.key"
                    class="todo-row"
                    :class="{ link: !!row.to, zero: row.count === 0, critical: row.critical }"
                    :to="row.to || undefined"
                  >
                    <el-icon class="todo-icon" :size="18"><component :is="row.count === 0 ? Check : row.icon" /></el-icon>
                    <span class="todo-name">
                      {{ row.label }}
                      <small v-if="row.sub">{{ row.sub }}</small>
                    </span>
                    <span class="todo-count">{{ row.count }}</span>
                    <el-icon class="todo-arrow" :size="14"><ArrowRight /></el-icon>
                  </component>
                </div>
              </template>
            </el-skeleton>
          </section>

          <section v-if="plan.quick && quick.length" class="panel">
            <div class="panel-head"><h4>快捷入口</h4></div>
            <div class="quick-grid">
              <router-link v-for="q in quick" :key="q.name" class="quick-item" :to="{ name: q.name }">
                <el-icon :size="22"><component :is="QUICK_ICONS[q.name]" /></el-icon>
                <span>{{ q.label }}</span>
              </router-link>
            </div>
          </section>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from "vue";
import { useRouter } from "vue-router";
import { ArrowRight, Check, CreditCard, DataLine, List, Loading, PriceTag, RefreshLeft, Tickets, Ticket, Warning } from "@element-plus/icons-vue";
import { useAppStore } from "@/stores/app";
import { getOpsDashboard, getOpsOverview, getOpsUpstreamOverview } from "@/api/liroam";
import { alertLevelTag, fenToYuan, listOf } from "@/utils/liroam";
import OpsSparkline from "./OpsSparkline.vue";
import OpsTrendChart from "./OpsTrendChart.vue";
import {
  TREND_RANGES, dashboardPlan, dayHeading, fillTrend, hasTrendData, lastDays, quickEntries, startAutoRefresh, todayOf,
} from "./ops-dashboard";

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
const BACKLOG_ICONS = { PENDING_CREDENTIAL: Ticket, MANUAL_TASKS: List };
const QUICK_ICONS = {
  liroamCards: CreditCard,
  liroamManualTasks: List,
  liroamRefunds: RefreshLeft,
  liroamRepriceSuggestions: PriceTag,
  liroamReconciliation: Tickets,
  liroamOpsReports: DataLine,
};
const ALERT_ROWS = 5;
const SPARK_DAYS = 7;

const router = useRouter();
const appStore = useAppStore();
const booting = ref(true);
const refreshing = ref(false);
const loadedAt = ref("");
const heading = ref(dayHeading(new Date()));
const board = reactive({ backlogs: [], alerts: [] });
const upstream = reactive({
  totalCards: 0,
  idleCount: 0,
  provisionedCount: 0,
  activatedCount: 0,
  suspendedCount: 0,
  totalDataMb: 0,
  monthlyDataMb: 0,
  totalVoiceMinutes: 0,
  totalSmsCount: 0,
  activePackageCount: 0,
  syncedAt: "",
});
const upstreamLoading = ref(false);
const upstreamError = ref(false);
const series = ref([]);
const range = ref(TREND_RANGES[0]);
const autoRefresh = ref(true);
const access = reactive({ ops: false, money: false });
const boardError = ref(false);
const trendError = ref(false);

const plan = computed(() => dashboardPlan(access));
const quick = computed(() => quickEntries(canGo));
const trendHasData = computed(() => hasTrendData(series.value));
const today = computed(() => todayOf(series.value));
const alertCount = computed(() => ({
  critical: board.alerts.filter((a) => a.level === "CRITICAL").length,
  warn: board.alerts.filter((a) => a.level !== "CRITICAL").length,
}));

const yuan = (fen) => `¥${fenToYuan(fen)}`;

function formatFlowMb(mb) {
  const num = Number(mb) || 0;
  if (num >= 1024) {
    return `${(num / 1024).toFixed(2)} GB`;
  }
  return `${num.toFixed(1)} MB`;
}

function formatSyncTime(iso) {
  if (!iso) return "";
  try {
    return new Date(iso).toLocaleTimeString("zh-CN", { hour12: false });
  } catch {
    return String(iso);
  }
}

const moneyFigures = computed(() => {
  const t = today.value;
  if (!t) return [];
  const recent = series.value.slice(-SPARK_DAYS);
  return [
    { key: "paid", label: "今日实付", value: yuan(t.paidFen), sub: `商城 ${yuan(t.shopPaidFen)} 渠道 ${yuan(t.channelPaidFen)}`, spark: recent.map((d) => d.paidFen) },
    { key: "gross", label: "今日毛利", value: yuan(t.grossFen), sub: `退款 ${yuan(t.refundFen)} 成本 ${yuan(t.costFen)}`, spark: recent.map((d) => d.grossFen) },
    { key: "lines", label: "今日订单行", value: String(t.lines), sub: `交付卡数 ${t.cardsDelivered}`, spark: recent.map((d) => d.lines) },
  ];
});

function backlogTarget(b) {
  const target = BACKLOG_TARGETS[b.key];
  return target && canGo(target.name) ? target : null;
}

const todoRows = computed(() => [
  ...board.backlogs.map((b) => ({
    key: b.key,
    label: BACKLOG_TITLES[b.key] || b.label,
    count: b.count,
    icon: BACKLOG_ICONS[b.key] || Ticket,
    to: backlogTarget(b),
  })),
  {
    key: "ALERTS",
    label: "告警",
    sub: `严重 ${alertCount.value.critical} 注意 ${alertCount.value.warn}`,
    count: board.alerts.length,
    icon: Warning,
    critical: alertCount.value.critical > 0,
    to: canGo(ALERTS_ROUTE) ? { name: ALERTS_ROUTE } : null,
  },
]);

const backlogFigures = computed(() => todoRows.value.map((r) => ({ key: r.key, label: r.label, value: String(r.count), sub: r.sub || "" })));

function canGo(name) {
  return router.hasRoute(name);
}

async function loadBoard() {
  boardError.value = false;
  try {
    const d = await getOpsDashboard();
    if (d && d.success) Object.assign(board, { backlogs: listOf(d.result.backlogs), alerts: listOf(d.result.alerts) });
    else boardError.value = true;
  } catch {
    boardError.value = true;
  }
}

async function loadUpstream() {
  upstreamError.value = false;
  upstreamLoading.value = true;
  try {
    const res = await getOpsUpstreamOverview();
    if (res && res.success && res.result) {
      Object.assign(upstream, res.result);
    } else {
      upstreamError.value = true;
    }
  } catch {
    upstreamError.value = true;
  } finally {
    upstreamLoading.value = false;
  }
}

async function loadTrend() {
  trendError.value = false;
  const days = lastDays(Math.max(range.value, SPARK_DAYS), new Date());
  try {
    const r = await getOpsOverview({ from: days[0], to: days[days.length - 1] });
    if (r && r.success) series.value = fillTrend(days, r.result.days);
    else trendError.value = true;
  } catch {
    trendError.value = true;
  }
}

async function loadAll({ retryErrors }) {
  refreshing.value = true;
  heading.value = dayHeading(new Date());
  const jobs = [];
  if (access.ops && (retryErrors || !boardError.value)) jobs.push(loadBoard());
  if (access.ops && (retryErrors || !upstreamError.value)) jobs.push(loadUpstream());
  if (access.money && (retryErrors || !trendError.value)) jobs.push(loadTrend());
  await Promise.all(jobs);
  loadedAt.value = new Date().toLocaleTimeString("zh-CN", { hour12: false });
  refreshing.value = false;
  booting.value = false;
}

let pending = null;
let pendingKey = "";

// 挂载与菜单就绪都会触发 load；权限没变且请求在途时合并成一次
function load() {
  access.ops = DASHBOARD_ROUTES.some(canGo);
  access.money = canGo(REPORTS_ROUTE);
  if (!access.ops && !access.money) {
    booting.value = false;
    return null;
  }
  const key = `${access.ops}/${access.money}`;
  if (pending && key === pendingKey) return pending;
  pendingKey = key;
  pending = loadAll({ retryErrors: true }).finally(() => {
    pending = null;
  });
  return pending;
}

function reload() {
  return loadAll({ retryErrors: true });
}

let stopAutoRefresh = null;

function syncAutoRefresh() {
  if (stopAutoRefresh) stopAutoRefresh();
  stopAutoRefresh = autoRefresh.value ? startAutoRefresh(() => loadAll({ retryErrors: false })) : null;
}

watch(() => appStore.menuList, load);
watch(autoRefresh, syncAutoRefresh);
onMounted(() => {
  load();
  syncAutoRefresh();
});
onBeforeUnmount(() => {
  if (stopAutoRefresh) stopAutoRefresh();
});
</script>

<style scoped>
.ops-dashboard {
  padding-bottom: 16px;
}

.dash-head {
  margin: 10px 10px 16px;
  padding: 16px 24px 20px;
  background: var(--lr-ink);
  border-bottom: 2px solid var(--lr-primary);
  border-radius: 4px 4px 0 0;
  color: var(--el-color-white);
}

.head-top {
  display: flex;
  align-items: center;
  gap: 14px;
}

.head-title {
  font-size: 18px;
  font-weight: 600;
}

.head-date,
.head-updated {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--lr-primary-light-7);
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-left: auto;
}

.head-figures {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 24px;
  margin-top: 18px;
}

.fig {
  display: flex;
  flex-direction: column;
  min-width: 0;
  color: inherit;
  text-decoration: none;
}

.fig-link {
  cursor: pointer;
  border-radius: 4px;
}

.fig-link:focus-visible {
  outline: 2px solid var(--lr-sun);
  outline-offset: 4px;
}

.fig-link:hover .fig-value {
  color: var(--lr-primary-light-5);
}

.fig-label {
  font-size: 12px;
  color: var(--lr-primary-light-7);
}

.fig-value {
  margin-top: 6px;
  font-size: 38px;
  font-weight: 600;
  line-height: 1.1;
  font-variant-numeric: tabular-nums;
}

.fig-sub {
  min-height: 18px;
  margin-top: 6px;
  font-size: 12px;
  color: var(--lr-primary-light-7);
}

.fig-spark {
  margin-top: 8px;
}

.fig-skeleton i {
  display: block;
  height: 14px;
  margin-bottom: 14px;
  border-radius: 2px;
  background: color-mix(in srgb, var(--el-color-white) 14%, transparent);
  animation: fig-pulse 1.4s ease-in-out infinite;
}

.fig-skeleton i:first-child {
  width: 40%;
}

.fig-skeleton i:last-child {
  width: 70%;
  height: 34px;
}

@keyframes fig-pulse {
  50% {
    opacity: 0.45;
  }
}

.head-error {
  grid-column: 1 / -1;
  font-size: 13px;
}

.upstream-panel {
  margin: 0 10px 16px;
}

.upstream-head-left {
  display: flex;
  align-items: baseline;
  gap: 12px;
}

.upstream-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

.upstream-card {
  display: flex;
  flex-direction: column;
  padding: 12px 14px;
  background: var(--lr-mist);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
}

.upstream-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.upstream-val {
  margin-top: 6px;
  font-size: 24px;
  font-weight: 600;
  line-height: 1.2;
  color: var(--el-text-color-primary);
  font-variant-numeric: tabular-nums;
}

.upstream-val small {
  font-size: 12px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
}

.upstream-sub {
  margin-top: 6px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.dash-grid {
  display: grid;
  grid-template-columns: minmax(0, 2fr) minmax(0, 1fr);
  gap: 16px;
  margin: 0 10px;
  align-items: start;
}

.dash-col {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.panel {
  padding: 16px 20px 20px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 32px;
  margin-bottom: 12px;
}

.panel-head h4 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.panel-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.block-error {
  padding: 24px 0;
  text-align: center;
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.alert-table {
  --el-table-border-color: var(--el-border-color-lighter);
}

.alert-table :deep(.el-table__header th.el-table__cell) {
  background: transparent;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.alert-table :deep(.el-table__header th.el-table__cell .cell) {
  color: var(--el-text-color-secondary);
}

.row-link {
  font-size: 13px;
  color: var(--lr-primary);
  text-decoration: none;
}

.row-link:hover {
  color: var(--lr-primary-hover);
}

.row-link:focus-visible,
.todo-row:focus-visible,
.quick-item:focus-visible {
  outline: 2px solid var(--lr-primary-light-5);
  outline-offset: 2px;
}

.todo-list {
  display: flex;
  flex-direction: column;
}

.todo-row {
  position: relative;
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 52px;
  padding: 0 12px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  color: var(--el-text-color-primary);
  text-decoration: none;
}

.todo-row:last-child {
  border-bottom: 0;
}

.todo-row.critical::before {
  content: "";
  position: absolute;
  top: 8px;
  bottom: 8px;
  left: 0;
  width: 3px;
  background: var(--el-color-danger);
  border-radius: 2px;
}

.todo-row.link {
  cursor: pointer;
}

.todo-row.link:hover {
  background: var(--lr-mist);
}

.todo-row.link:active {
  background: var(--lr-primary-light-8);
}

.todo-icon {
  color: var(--lr-primary);
}

.todo-name {
  flex: 1;
  min-width: 0;
  font-size: 14px;
}

.todo-name small {
  margin-left: 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.todo-count {
  font-size: 22px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.todo-arrow {
  color: var(--el-text-color-placeholder);
}

.todo-row.zero .todo-count,
.todo-row.zero .todo-icon {
  color: var(--el-text-color-placeholder);
}

.quick-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.quick-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  aspect-ratio: 1 / 0.9;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 0;
  font-size: 13px;
  color: var(--el-text-color-regular);
  text-decoration: none;
}

.quick-item:hover {
  border-color: var(--lr-primary);
  color: var(--lr-primary);
}

.quick-item:active {
  background: var(--lr-mist);
}

@media (max-width: 1279px) {
  .upstream-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .dash-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
