<template>
  <div class="search ops-dashboard" v-loading="booting">
    <div class="dash-toolbar">
      <span class="dash-title">运营看板</span>
      <span v-if="loadedAt" class="dash-hint">更新于 {{ loadedAt }}</span>
      <el-button type="primary" size="small" class="dash-refresh" :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-empty v-if="!access.ops && !access.money" description="运营看板需在角色管理中授权后查看" />

    <template v-else>
      <!-- 待处理：对标上游 home 基本信息 — 图标 + 分区色带（色只用 --lr-*） -->
      <div v-if="access.ops" class="dash-card">
        <h4>待处理</h4>
        <div class="band-list">
          <div
            v-for="(b, i) in board.backlogs"
            :key="b.key"
            class="band-item"
            :class="[BAND_TONES[i % BAND_TONES.length], { link: !!backlogTarget(b) }]"
            @click="go(backlogTarget(b))"
          >
            <el-icon class="band-icon" :size="28"><component :is="BACKLOG_ICONS[b.key] || Ticket" /></el-icon>
            <div class="band-body">
              <div class="band-count">{{ booting ? "—" : b.count }}</div>
              <div class="band-label">{{ BACKLOG_TITLES[b.key] || b.label }}</div>
            </div>
          </div>
          <div
            class="band-item"
            :class="[BAND_TONES[board.backlogs.length % BAND_TONES.length], { link: canGo(ALERTS_ROUTE) }]"
            @click="go({ name: ALERTS_ROUTE })"
          >
            <el-icon class="band-icon" :size="28"><Warning /></el-icon>
            <div class="band-body">
              <div class="band-count">{{ booting ? "—" : board.alerts.length }}</div>
              <div class="band-label">告警</div>
              <div class="band-sub">严重 {{ alertCount.critical }} · 注意 {{ alertCount.warn }}</div>
            </div>
          </div>
        </div>
      </div>

      <!-- 今日经营：对标上游今日概括 — 白卡内浅灰块 + 主色数字；不套节级雾青 -->
      <div v-if="access.money" class="dash-card">
        <h4>今日经营</h4>
        <div class="metric-list">
          <div
            v-for="f in MONEY_FIGURES"
            :key="f.key"
            class="metric-item"
            :class="{ link: canGo(REPORTS_ROUTE) }"
            @click="go({ name: REPORTS_ROUTE })"
          >
            <el-icon class="metric-icon" :size="22"><component :is="f.icon" /></el-icon>
            <div class="metric-body">
              <div class="metric-label">{{ f.label }}</div>
              <div class="metric-value">{{ today && !booting ? f.value(today) : "—" }}</div>
              <div class="metric-sub">{{ today && !booting ? f.sub(today) : "" }}</div>
            </div>
          </div>
        </div>
      </div>

      <div v-if="access.ops" class="dash-card">
        <h4>当前告警</h4>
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
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from "vue";
import { useRouter } from "vue-router";
import { DataLine, List, Ticket, Wallet, Warning } from "@element-plus/icons-vue";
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
const BACKLOG_ICONS = { PENDING_CREDENTIAL: Ticket, MANUAL_TASKS: List };
/** 色带色相：漫游青 / 日出橙 / 夜航墨 — 禁止上游粉彩四色 */
const BAND_TONES = ["tone-primary", "tone-accent", "tone-ink"];
const ALERT_ROWS = 5;
const MONEY_FIGURES = [
  { key: "lines", label: "今日订单行", icon: List, value: (t) => t.lines, sub: (t) => `交付卡数 ${t.cardsDelivered}` },
  {
    key: "paid",
    label: "今日实付",
    icon: Wallet,
    value: (t) => `¥${fenToYuan(t.shopPaidFen + t.channelPaidFen)}`,
    sub: (t) => `商城 ¥${fenToYuan(t.shopPaidFen)} · 渠道 ¥${fenToYuan(t.channelPaidFen)}`,
  },
  {
    key: "gross",
    label: "今日毛利",
    icon: DataLine,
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
/* 对标上游 home.scss .card：每节一块白面板，不叠节级雾青 */
.dash-toolbar {
  display: flex;
  align-items: center;
  margin: 0 10px 8px;
}

.dash-title {
  font-size: 18px;
  font-weight: 600;
  color: var(--lr-ink, var(--el-text-color-primary));
}

.dash-hint {
  margin-left: 10px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.dash-refresh {
  margin-left: auto;
}

.dash-card {
  margin: 10px 10px 20px;
  padding: 0 20px 20px;
  max-width: calc(100% - 20px);
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  box-shadow: 1px 3px 12px color-mix(in srgb, var(--el-border-color) 30%, transparent);
  box-sizing: border-box;
}

.dash-card h4 {
  margin: 20px 0;
  font-size: 18px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.band-list {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
}

/* 对标 count-item 色带块：白字 + 图标；渐变只用 --lr-* */
.band-item {
  flex: 1 1 200px;
  min-width: 180px;
  min-height: 84px;
  padding: 16px 20px;
  border-radius: 4px;
  display: flex;
  align-items: center;
  gap: 16px;
  color: #fff;
  box-sizing: border-box;
}

.band-item.link {
  cursor: pointer;
}

/* 可点反馈：亮度变化，禁止 translateY 抬起 */
.band-item.link:hover {
  filter: brightness(1.06);
}

.band-item.link:active {
  filter: brightness(0.94);
}

.band-item.link:focus-visible {
  outline: 2px solid var(--lr-sun, var(--el-color-warning));
  outline-offset: 2px;
}

.tone-primary {
  background-image: linear-gradient(
    109.6deg,
    var(--lr-primary-light-3) 11.2%,
    var(--lr-primary) 100.2%
  );
  box-shadow: 1px 3px 12px color-mix(in srgb, var(--lr-primary) 28%, transparent);
}

.tone-accent {
  background-image: linear-gradient(
    109.6deg,
    color-mix(in srgb, var(--lr-accent) 55%, #fff) 11.2%,
    var(--lr-accent) 100.2%
  );
  box-shadow: 1px 3px 12px color-mix(in srgb, var(--lr-accent) 28%, transparent);
}

.tone-ink {
  background-image: linear-gradient(
    109.6deg,
    color-mix(in srgb, var(--lr-ink) 55%, #fff) 11.2%,
    var(--lr-ink) 100.2%
  );
  box-shadow: 1px 3px 12px color-mix(in srgb, var(--lr-ink) 28%, transparent);
}

.band-icon {
  flex-shrink: 0;
}

.band-count {
  font-size: 22px;
  font-weight: 700;
  line-height: 1.15;
}

.band-label {
  margin-top: 4px;
  font-size: 13px;
  font-weight: 600;
}

.band-sub {
  margin-top: 2px;
  font-size: 12px;
  opacity: 0.9;
  font-weight: 500;
}

.metric-list {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
}

/* 对标 today-item：白卡上单层浅灰，主色数字 */
.metric-item {
  flex: 1 1 calc(33.33% - 12px);
  min-width: 160px;
  min-height: 84px;
  padding: 14px 16px;
  border-radius: 4px;
  background: var(--el-fill-color-light);
  display: flex;
  align-items: flex-start;
  gap: 12px;
  box-sizing: border-box;
}

.metric-item.link {
  cursor: pointer;
}

.metric-item.link:hover {
  background: var(--lr-mist, var(--el-color-primary-light-9));
  outline: 1px solid var(--lr-primary);
  outline-offset: -1px;
}

.metric-item.link:active {
  background: var(--lr-primary-light-8, var(--el-color-primary-light-8));
}

.metric-item.link:focus-visible {
  outline: 2px solid var(--lr-primary-light-5);
  outline-offset: 2px;
}

.metric-icon {
  color: var(--lr-primary);
  margin-top: 2px;
  flex-shrink: 0;
}

.metric-label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.metric-value {
  margin-top: 6px;
  font-size: 22px;
  font-weight: 700;
  line-height: 1.2;
  color: var(--lr-primary);
}

.metric-sub {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.dash-more {
  margin-top: 10px;
}

@media (max-width: 900px) {
  .metric-item {
    flex: 1 1 calc(50% - 12px);
  }
}

@media (max-width: 560px) {
  .band-item,
  .metric-item {
    flex: 1 1 100%;
    min-width: 0;
  }
}
</style>
