import { ymd } from "@/utils/liroam";

/** 运营看板的纯逻辑（tests/ops-dashboard.test.cjs 直接加载源码）：趋势补零、迷你折线、权限分区、自动刷新。 */

export const TREND_RANGES = [7, 14, 30];

export const REFRESH_INTERVAL_MS = 60000;

const WEEKDAYS = ["日", "一", "二", "三", "四", "五", "六"];

/** 快捷入口只是既有菜单的归位，路由名即 R__liroam_menu 的菜单 name。 */
const QUICK_ENTRIES = [
  { name: "liroamCards", label: "卡台账" },
  { name: "liroamManualTasks", label: "人工待办" },
  { name: "liroamRefunds", label: "退款单" },
  { name: "liroamRepriceSuggestions", label: "调价建议" },
  { name: "liroamReconciliation", label: "日对账" },
  { name: "liroamOpsReports", label: "报表" },
];

/** 截止 end（含）的 n 天，升序。 */
export function lastDays(n, end) {
  const days = [];
  for (let i = n - 1; i >= 0; i -= 1) {
    days.push(ymd(new Date(end.getFullYear(), end.getMonth(), end.getDate() - i)));
  }
  return days;
}

const EMPTY_DAY = {
  lines: 0, paidFen: 0, shopPaidFen: 0, channelPaidFen: 0, cardsDelivered: 0, refundFen: 0, costFen: 0, grossFen: 0,
};

/** reports/overview 只返回有数据的日子；按 days 补零成连续序列，区间外的行丢弃。 */
export function fillTrend(days, rows) {
  const byDay = new Map((Array.isArray(rows) ? rows : []).map((r) => [r.day, r]));
  return days.map((day) => {
    const r = byDay.get(day);
    if (!r) return { day, ...EMPTY_DAY };
    return {
      day,
      lines: r.lines,
      paidFen: r.shopPaidFen + r.channelPaidFen,
      shopPaidFen: r.shopPaidFen,
      channelPaidFen: r.channelPaidFen,
      cardsDelivered: r.cardsDelivered,
      refundFen: r.refundFen,
      costFen: r.costFen,
      grossFen: r.grossFen,
    };
  });
}

export function todayOf(series) {
  return series.length ? series[series.length - 1] : null;
}

export function hasTrendData(series) {
  return series.some((d) => d.lines || d.paidFen || d.grossFen || d.refundFen);
}

/** 迷你折线的 polyline points；常数序列居中，单点拉成一条横线。 */
export function sparkPoints(values, width, height, pad = 2) {
  if (!values.length) return "";
  const series = values.length === 1 ? [values[0], values[0]] : values;
  const min = Math.min(...series);
  const max = Math.max(...series);
  const span = height - pad * 2;
  const round = (n) => Math.round(n * 10) / 10;
  return series
    .map((v, i) => {
      const x = (width * i) / (series.length - 1);
      const y = max === min ? height / 2 : pad + (1 - (v - min) / (max - min)) * span;
      return `${round(x)},${round(y)}`;
    })
    .join(" ");
}

/** 无 money：看板头改为待办数、趋势隐藏；无 ops：没有待处理与告警。 */
export function dashboardPlan({ ops, money }) {
  const any = ops || money;
  return {
    head: money ? "money" : ops ? "backlog" : null,
    trend: money,
    backlog: ops,
    alerts: ops,
    quick: any,
  };
}

export function quickEntries(canGo) {
  return QUICK_ENTRIES.filter((e) => canGo(e.name));
}

export function dayHeading(d) {
  return `${ymd(d)} 周${WEEKDAYS[d.getDay()]}`;
}

/** 每个周期执行一次 task；页面不可见时跳过，回到可见且已过一个周期则立即补一次。返回停止函数。 */
export function startAutoRefresh(task, { doc = document, interval = REFRESH_INTERVAL_MS } = {}) {
  let last = Date.now();
  const run = () => {
    last = Date.now();
    task();
  };
  const timer = setInterval(() => {
    if (!doc.hidden) run();
  }, interval);
  const onVisible = () => {
    if (!doc.hidden && Date.now() - last >= interval) run();
  };
  doc.addEventListener("visibilitychange", onVisible);
  return () => {
    clearInterval(timer);
    doc.removeEventListener("visibilitychange", onVisible);
  };
}
