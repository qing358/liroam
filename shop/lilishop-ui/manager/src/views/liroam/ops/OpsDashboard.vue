<template>
  <div class="search ops-dashboard">
    <el-card>
      <div class="dash-head">
        <span class="dash-title">运营看板</span>
        <span v-if="loadedAt" class="dash-hint">更新于 {{ loadedAt }}</span>
        <el-button type="primary" size="small" class="dash-refresh" :loading="loading" @click="load">刷新</el-button>
      </div>

      <el-empty v-if="!access.ops && !access.money" description="运营看板需在角色管理中授权后查看" />

      <template v-else>
        <div v-if="access.ops" class="dash-row">
          <div v-for="b in board.backlogs" :key="b.key" class="dash-tile" :class="{ link: !!backlogTarget(b) }" @click="go(backlogTarget(b))">
            <div class="dash-label">{{ BACKLOG_TITLES[b.key] || b.label }}</div>
            <div class="dash-value" :class="{ warn: b.count > 0 }">{{ b.count }}</div>
            <div class="dash-sub">{{ b.label }}</div>
          </div>
          <div class="dash-tile" :class="{ link: canGo(ALERTS_ROUTE) }" @click="go({ name: ALERTS_ROUTE })">
            <div class="dash-label">告警</div>
            <div class="dash-value" :class="{ danger: alertCount.critical > 0, warn: !alertCount.critical && alertCount.warn > 0 }">
              {{ board.alerts.length }}
            </div>
            <div class="dash-sub">严重 {{ alertCount.critical }} · 注意 {{ alertCount.warn }}</div>
          </div>
        </div>

        <div v-if="access.money" class="dash-row">
          <div v-for="f in MONEY_FIGURES" :key="f.key" class="dash-tile" :class="{ link: canGo(REPORTS_ROUTE) }" @click="go({ name: REPORTS_ROUTE })">
            <div class="dash-label">{{ f.label }}</div>
            <div class="dash-value">{{ today ? f.value(today) : "-" }}</div>
            <div class="dash-sub">{{ today ? f.sub(today) : "" }}</div>
          </div>
        </div>

        <template v-if="access.ops">
          <div class="dash-section">当前告警</div>
          <el-empty v-if="!loading && !board.alerts.length" description="当前没有告警" :image-size="60" />
          <el-table v-else v-loading="loading" border :data="board.alerts.slice(0, ALERT_ROWS)" style="width: 100%">
            <el-table-column label="级别" width="90" align="center">
              <template #default="{ row }">
                <el-tag :type="alertLevelTag(row.level)" size="small">{{ row.level === "CRITICAL" ? "严重" : "注意" }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="title" label="告警" min-width="180" />
            <el-table-column prop="count" label="数量" width="80" align="center" />
            <el-table-column prop="detail" label="说明" min-width="320" show-overflow-tooltip />
          </el-table>
          <div v-if="board.alerts.length > ALERT_ROWS" class="dash-hint mt_10">
            另有 {{ board.alerts.length - ALERT_ROWS }} 条，到运营告警查看全部
          </div>
        </template>
      </template>
    </el-card>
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
  { key: "gross", label: "今日毛利", value: (t) => `¥${fenToYuan(t.grossFen)}`, sub: (t) => `退款 ¥${fenToYuan(t.refundFen)} · 成本 ¥${fenToYuan(t.costFen)}` },
];

const router = useRouter();
const appStore = useAppStore();
const loading = ref(false);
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
  if (!access.ops && !access.money) return;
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
  }
}

watch(() => appStore.menuList, load);
onMounted(load);
</script>

<style scoped>
.dash-head { display: flex; align-items: center; margin-bottom: 12px; }
.dash-title { font-size: 16px; font-weight: 600; color: var(--el-text-color-primary); }
.dash-hint { margin-left: 10px; font-size: 12px; color: var(--el-text-color-secondary); }
.dash-refresh { margin-left: auto; }
.dash-row { display: flex; flex-wrap: wrap; gap: 12px; margin-bottom: 12px; }
.dash-tile {
  flex: 1 1 180px;
  max-width: 280px;
  padding: 12px 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  background: var(--el-bg-color);
}
.dash-tile.link { cursor: pointer; }
.dash-tile.link:hover { border-color: var(--el-color-primary); }
.dash-label { font-size: 13px; color: var(--el-text-color-secondary); }
.dash-value { margin-top: 6px; font-size: 24px; font-weight: 600; color: var(--el-text-color-primary); }
.dash-value.warn { color: var(--el-color-warning); }
.dash-value.danger { color: var(--el-color-danger); }
.dash-sub { margin-top: 4px; font-size: 12px; color: var(--el-text-color-secondary); }
.dash-section { font-weight: 600; margin: 6px 0; }
.mt_10 { margin-top: 10px; }
</style>
