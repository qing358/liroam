<template>
  <div class="search ops-dashboard">
    <header class="dash-head">
      <div class="dash-head-text">
        <h2 class="dash-title">运营看板</h2>
        <span v-if="loadedAt" class="dash-hint">更新于 {{ loadedAt }}</span>
      </div>
      <el-button type="primary" size="small" class="dash-refresh" :loading="loading" @click="load">刷新</el-button>
    </header>

    <el-empty v-if="!access.ops && !access.money" description="运营看板需在角色管理中授权后查看" />

    <template v-else>
      <!-- 待处理 -->
      <section v-if="access.ops" class="dash-section">
        <h3 class="dash-section-title">待处理</h3>
        <div v-if="booting" class="dash-row">
          <div v-for="n in 3" :key="'boot-todo-' + n" class="dash-tile dash-tile--skeleton" aria-hidden="true">
            <div class="skel skel-label" />
            <div class="skel skel-value" />
            <div class="skel skel-sub" />
          </div>
        </div>
        <div v-else class="dash-row" :class="{ 'is-refreshing': loading && !!loadedAt }">
          <div
            v-for="b in board.backlogs"
            :key="b.key"
            class="dash-tile"
            :class="{ link: !!backlogTarget(b) }"
            @click="go(backlogTarget(b))"
          >
            <div class="dash-label">{{ BACKLOG_TITLES[b.key] || b.label }}</div>
            <div class="dash-value" :class="{ warn: b.count > 0 }">{{ b.count }}</div>
            <div class="dash-sub">{{ b.label }}</div>
          </div>
          <div class="dash-tile" :class="{ link: canGo(ALERTS_ROUTE) }" @click="go({ name: ALERTS_ROUTE })">
            <div class="dash-label">告警</div>
            <div
              class="dash-value"
              :class="{ danger: alertCount.critical > 0, warn: !alertCount.critical && alertCount.warn > 0 }"
            >
              {{ board.alerts.length }}
            </div>
            <div class="dash-sub">严重 {{ alertCount.critical }} · 注意 {{ alertCount.warn }}</div>
          </div>
        </div>
      </section>

      <!-- 今日经营 -->
      <section v-if="access.money" class="dash-section dash-section--mist">
        <h3 class="dash-section-title">今日经营</h3>
        <div v-if="booting" class="metric-grid">
          <div v-for="n in 3" :key="'boot-money-' + n" class="dash-tile dash-tile--metric dash-tile--skeleton" aria-hidden="true">
            <div class="skel skel-label" />
            <div class="skel skel-value" />
            <div class="skel skel-sub" />
          </div>
        </div>
        <div v-else class="metric-grid" :class="{ 'is-refreshing': loading && !!loadedAt }">
          <div
            v-for="f in MONEY_FIGURES"
            :key="f.key"
            class="dash-tile dash-tile--metric"
            :class="{ link: canGo(REPORTS_ROUTE) }"
            @click="go({ name: REPORTS_ROUTE })"
          >
            <div class="dash-label">{{ f.label }}</div>
            <div class="dash-value dash-value--metric">{{ today ? f.value(today) : "-" }}</div>
            <div class="dash-sub">{{ today ? f.sub(today) : "" }}</div>
          </div>
        </div>
      </section>

      <!-- 当前告警 -->
      <section v-if="access.ops" class="dash-section">
        <h3 class="dash-section-title">当前告警</h3>
        <div v-if="booting" class="dash-alert-skel" aria-hidden="true">
          <div v-for="n in 3" :key="'boot-alert-' + n" class="skel skel-row" />
        </div>
        <el-empty v-else-if="!loading && !board.alerts.length" description="当前没有告警" :image-size="60" />
        <template v-else-if="board.alerts.length || loading">
          <el-table v-loading="loading" border :data="board.alerts.slice(0, ALERT_ROWS)" style="width: 100%">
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
      </section>
    </template>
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
.ops-dashboard {
  padding-bottom: 24px;
}

.dash-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 20px;
}

.dash-head-text {
  display: flex;
  align-items: baseline;
  gap: 10px;
  min-width: 0;
}

.dash-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  line-height: 1.3;
  color: var(--lr-ink, var(--el-text-color-primary));
}

.dash-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.dash-refresh {
  flex-shrink: 0;
}

.dash-section {
  margin-bottom: 28px;
}

.dash-section--mist {
  margin-left: -12px;
  margin-right: -12px;
  padding: 16px 12px 20px;
  background: var(--lr-mist, var(--el-fill-color-light));
  border-radius: 2px;
}

.dash-section-title {
  margin: 0 0 14px;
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

.dash-tile {
  flex: 1 1 160px;
  max-width: 260px;
  padding: 16px 18px;
  border: 1px solid transparent;
  border-radius: 2px;
  background: var(--lr-mist, var(--el-fill-color-light));
  transition: transform 0.2s ease, background-color 0.2s ease, border-color 0.2s ease, box-shadow 0.2s ease;
}

.dash-tile--metric {
  max-width: none;
  background: var(--el-bg-color);
  border-color: var(--el-border-color-extra-light);
}

.dash-section--mist .dash-tile--metric {
  background: var(--el-bg-color);
}

.dash-tile.link {
  cursor: pointer;
}

.dash-tile.link:hover {
  background: var(--el-color-primary-light-9, var(--lr-mist));
  border-color: var(--el-color-primary-light-7, var(--lr-primary-light-7));
  border-top-color: var(--el-color-primary);
  border-top-width: 2px;
  transform: translateY(-4px);
  box-shadow: 0 4px 12px color-mix(in srgb, var(--lr-ink, #102a43) 6%, transparent);
}

.dash-tile.link:active {
  transform: translateY(-1px);
  background: var(--el-color-primary-light-8, var(--lr-primary-light-8));
}

.dash-tile.link:focus-visible {
  outline: 2px solid var(--el-color-primary-light-5);
  outline-offset: 2px;
}

.dash-tile--skeleton {
  pointer-events: none;
  min-height: 96px;
}

.dash-label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.dash-value {
  margin-top: 8px;
  font-size: 28px;
  font-weight: 700;
  line-height: 1.15;
  letter-spacing: -0.02em;
  color: var(--el-text-color-primary);
}

.dash-value--metric {
  font-size: 24px;
  color: var(--lr-primary, var(--el-color-primary));
}

.dash-value.warn {
  color: var(--el-color-warning);
}

.dash-value.danger {
  color: var(--el-color-danger);
}

.dash-sub {
  margin-top: 6px;
  font-size: 12px;
  line-height: 1.4;
  color: var(--el-text-color-secondary);
}

.dash-more {
  margin-top: 10px;
}

.is-refreshing {
  opacity: 0.72;
  transition: opacity 0.2s ease;
  pointer-events: none;
}

.skel {
  border-radius: 2px;
  background: linear-gradient(
    90deg,
    var(--el-fill-color) 25%,
    var(--el-fill-color-lighter) 37%,
    var(--el-fill-color) 63%
  );
  background-size: 400% 100%;
  animation: dash-skel 1.2s ease infinite;
}

.skel-label {
  width: 42%;
  height: 12px;
}

.skel-value {
  width: 56%;
  height: 28px;
  margin-top: 12px;
}

.skel-sub {
  width: 70%;
  height: 10px;
  margin-top: 10px;
}

.dash-alert-skel {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.skel-row {
  height: 40px;
  width: 100%;
}

@keyframes dash-skel {
  0% {
    background-position: 100% 50%;
  }
  100% {
    background-position: 0 50%;
  }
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
