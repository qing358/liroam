<template>
  <div class="search">
    <el-card>
      <div class="mb_10 head">
        <el-button type="primary" :loading="loading" @click="load">刷新</el-button>
        <span class="hint">关闭后：底座后台与商家端对应菜单移出（数据不删，打开即移回），买家端入口隐藏，相关买家接口返回「该功能暂未开放」。切换后需重新登录或刷新页面才看到菜单变化。</span>
      </div>
      <el-table v-loading="loading" border :data="features" style="width: 100%">
        <el-table-column prop="title" label="功能" min-width="160" />
        <el-table-column label="状态" width="120" align="center">
          <template #default="{ row }">
            <el-switch :model-value="row.enabled" :loading="switching === row.featureKey" @change="(v) => toggle(row, v)" />
          </template>
        </el-table-column>
        <el-table-column label="影响范围" min-width="260">
          <template #default="{ row }">
            <span class="scope">{{ scopeText(row.bindings) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="note" label="说明" min-width="320" />
        <el-table-column prop="featureKey" label="编码" width="170" />
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { onMounted, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { listShellFeatures, switchShellFeature } from "@/api/liroam";
import { listOf } from "@/utils/liroam";

defineOptions({ name: "liroam-shell-features" });

const loading = ref(false);
const switching = ref("");
const features = ref([]);

function scopeText(b) {
  if (!b) return "-";
  const parts = [];
  if (b.managerMenus) parts.push(`后台菜单 ${b.managerMenus}`);
  if (b.storeMenus) parts.push(`商家菜单 ${b.storeMenus}`);
  if (b.buyerRoutes) parts.push(`买家页面 ${b.buyerRoutes}`);
  if (b.buyerApis) parts.push(`买家接口 ${b.buyerApis}`);
  if (b.buyerOrderTypes) parts.push(`下单类型 ${b.buyerOrderTypes}`);
  return parts.join(" · ") || "-";
}

async function load() {
  loading.value = true;
  try {
    const res = await listShellFeatures();
    if (res && res.success) features.value = listOf(res.result);
  } catch {
    // 请求层已提示错误
  } finally {
    loading.value = false;
  }
}

async function toggle(row, enabled) {
  try {
    await ElMessageBox.confirm(`${enabled ? "打开" : "关闭"}「${row.title}」？${enabled ? "" : "对应菜单与买家入口会立即下线。"}`, "功能开关", {
      type: "warning",
    });
  } catch {
    return;
  }
  switching.value = row.featureKey;
  try {
    const res = await switchShellFeature(row.featureKey, enabled);
    if (res && res.success) {
      Object.assign(row, res.result);
      ElMessage.success(`已${enabled ? "打开" : "关闭"}「${row.title}」`);
    }
  } catch {
    // 请求层已提示错误
  } finally {
    switching.value = "";
  }
}

onMounted(load);
</script>

<style scoped>
.head { display: flex; align-items: center; flex-wrap: wrap; }
.hint { margin-left: 10px; font-size: 12px; color: var(--el-text-color-secondary); }
.scope { color: var(--el-text-color-regular); }
</style>
