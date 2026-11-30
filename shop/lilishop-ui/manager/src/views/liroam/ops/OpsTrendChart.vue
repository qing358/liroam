<template>
  <div class="trend">
    <div class="trend-legend">
      <span class="legend-item"><i class="legend-bar" />实付</span>
      <span class="legend-item"><i class="legend-line" />毛利</span>
    </div>
    <div ref="el" class="trend-canvas" />
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from "vue";
import { Chart } from "@antv/g2";
import { fenToYuan } from "@/utils/liroam";

defineOptions({ name: "liroam-ops-trend-chart" });

/** series 为 fillTrend 的补零序列；柱为实付，线为毛利，双轴。 */
const props = defineProps({ series: { type: Array, required: true } });

const el = ref(null);
let chart = null;

const yuan = (fen) => Number(fenToYuan(fen)) || 0;

function rows() {
  return props.series.map((d) => ({
    day: d.day,
    paid: yuan(d.paidFen),
    gross: yuan(d.grossFen),
    lines: d.lines,
  }));
}

function token(name) {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim() || undefined;
}

function draw() {
  const primary = token("--lr-primary");
  const accent = token("--lr-accent");
  const border = token("--el-border-color-lighter");
  const text = token("--el-text-color-secondary");
  const surface = token("--el-bg-color");
  const axisLabel = { style: { fill: text, fontSize: 12 } };

  chart = new Chart({ container: el.value, autoFit: true, height: 260, padding: [16, 56, 32, 56] });
  chart.data(rows());
  chart.scale({
    day: { type: "cat" },
    paid: { min: 0, nice: true },
    gross: { nice: true },
  });
  chart.legend(false);
  chart.axis("day", {
    line: { style: { stroke: border } },
    tickLine: null,
    label: { ...axisLabel, formatter: (v) => v.slice(5) },
  });
  chart.axis("paid", { label: axisLabel, grid: { line: { style: { stroke: border, lineDash: [3, 3] } } } });
  chart.axis("gross", { label: axisLabel, grid: null });
  chart.tooltip({
    shared: true,
    showCrosshairs: true,
    showMarkers: false,
    customItems: (items) => {
      const d = items[0] && items[0].data;
      if (!d) return items;
      return [
        { name: "实付", value: `¥${d.paid.toFixed(2)}`, color: primary, marker: true },
        { name: "毛利", value: `¥${d.gross.toFixed(2)}`, color: accent, marker: true },
        { name: "订单行", value: String(d.lines), color: text, marker: true },
      ];
    },
  });
  chart.interval().position("day*paid").color(primary).size(16);
  chart.line().position("day*gross").color(accent);
  chart.point().position("day*gross").color(accent).shape("circle").size(3).style({ stroke: surface, lineWidth: 1 });
  chart.render();
}

onMounted(draw);

watch(
  () => props.series,
  () => {
    if (chart) chart.changeData(rows());
  },
);

onBeforeUnmount(() => {
  if (chart) chart.destroy();
  chart = null;
});
</script>

<style scoped>
.trend-legend {
  display: flex;
  justify-content: flex-end;
  gap: 16px;
  margin-bottom: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.legend-bar {
  width: 10px;
  height: 10px;
  border-radius: 2px;
  background: var(--lr-primary);
}

.legend-line {
  width: 14px;
  height: 2px;
  background: var(--lr-accent);
}

.trend-canvas {
  height: 260px;
}
</style>
