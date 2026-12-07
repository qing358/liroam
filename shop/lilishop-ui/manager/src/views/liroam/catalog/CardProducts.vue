<template>
  <div class="search">
    <el-tabs v-model="tab" @tab-change="loadProducts">
      <el-tab-pane label="卡产品" name="products">
        <el-card>
          <div class="products-toolbar mb_10">
            <span class="liroam-hint">卡产品随资费表导入自动生成；开启含号码或软卡前请确认资费表已支持对应能力。</span>
            <div class="numbered-gate-switch">
              <span class="switch-label">号码卡全局可售</span>
              <el-switch
                :model-value="numberedSkuEnabled"
                :loading="settingsSaving"
                @change="toggleNumberedSkuEnabled"
              />
            </div>
          </div>
          <el-table v-loading="loading" border :data="products" style="width: 100%">
            <el-table-column prop="id" label="ID" width="80" />
            <el-table-column prop="supplierCode" label="供应商" width="100" />
            <el-table-column prop="name" label="名称" min-width="160" />
            <el-table-column label="能力" min-width="140">
              <template #default="{ row }">{{ capabilityOf(row) }}</template>
            </el-table-column>
            <el-table-column label="可选形态" min-width="160">
              <template #default="{ row }">{{ formsText(row.allowedForms) }}</template>
            </el-table-column>
            <el-table-column label="开卖软卡" width="110" align="center">
              <template #default="{ row }">
                <el-tooltip :disabled="row.softFeeAvailable || isSoft(row)" content="当前资费表未配置软卡费用" placement="top">
                  <el-switch :model-value="isSoft(row)" :disabled="!row.softFeeAvailable && !isSoft(row)" @change="(v) => toggleSoft(row, v)" />
                </el-tooltip>
              </template>
            </el-table-column>
            <el-table-column label="含号码" width="100" align="center">
              <template #default="{ row }">
                <el-switch :model-value="row.hasNumber" @change="(v) => toggleHasNumber(row, v)" />
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-tab-pane>
      <el-tab-pane label="资费表与区域" name="tariffs" lazy>
        <tariff-sheets />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { onActivated, onMounted, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { ElMessage } from "element-plus";
import TariffSheets from "../pricing/TariffSheets.vue";
import {
  getCatalogSettings,
  listCatalogCardProducts,
  saveCatalogSettings,
  setCardProductHasNumber,
  setCardProductSoft,
} from "@/api/liroam";
import { CARD_FORMS, labelOf, listOf } from "@/utils/liroam";

defineOptions({ name: "liroam-card-products" });

const route = useRoute();
function resolveTab(qTab) {
  return qTab === "tariffs" ? "tariffs" : "products";
}
const tab = ref(resolveTab(route.query.tab));
const loading = ref(false);
const products = ref([]);
const numberedSkuEnabled = ref(false);
const settingsSaving = ref(false);

function syncTabFromQuery(qTab) {
  if (!qTab) return;
  const next = resolveTab(qTab);
  if (tab.value !== next) {
    tab.value = next;
  }
}

function capabilityOf(p) {
  return [p.capData && "流量", p.capVoice && "语音", p.capSms && "短信"].filter(Boolean).join(" / ");
}

const formList = (forms) => (forms || "").split(",").map((f) => f.trim()).filter(Boolean);
const isSoft = (row) => formList(row.allowedForms).includes("SOFT");
const formsText = (forms) => formList(forms).map((f) => labelOf(CARD_FORMS, f)).join("、") || "-";

async function loadProducts() {
  if (tab.value !== "products") return;
  loading.value = true;
  try {
    const [prodRes, setRes] = await Promise.all([listCatalogCardProducts(), getCatalogSettings()]);
    if (prodRes && prodRes.success) products.value = listOf(prodRes.result);
    if (setRes && setRes.success && setRes.result) {
      numberedSkuEnabled.value = Boolean(setRes.result.numberedSkuEnabled);
    }
  } catch {
    // 请求层已提示错误
  } finally {
    loading.value = false;
  }
}

async function toggleNumberedSkuEnabled(enabled) {
  settingsSaving.value = true;
  try {
    const res = await saveCatalogSettings({ numberedSkuEnabled: Boolean(enabled) });
    if (res && res.success && res.result) {
      numberedSkuEnabled.value = Boolean(res.result.numberedSkuEnabled);
      ElMessage.success(numberedSkuEnabled.value ? "已开启号码卡全局可售" : "已关闭号码卡全局可售");
    }
  } catch {
    // 请求层已提示错误
  } finally {
    settingsSaving.value = false;
  }
}

async function run(call, message) {
  try {
    const res = await call();
    if (res && res.success) {
      ElMessage.success(message);
      await loadProducts();
    }
  } catch {
    // 请求层已提示错误
  }
}

function toggleSoft(row, value) {
  run(() => setCardProductSoft(row.id, value), value ? "已开卖软卡" : "已关闭软卡");
}

function toggleHasNumber(row, value) {
  run(() => setCardProductHasNumber(row.id, value), value ? "已标记含号码" : "已取消含号码");
}

watch(() => route.query.tab, (val) => {
  syncTabFromQuery(val);
  loadProducts();
});

onMounted(() => {
  syncTabFromQuery(route.query.tab);
  loadProducts();
});

onActivated(() => {
  syncTabFromQuery(route.query.tab);
  loadProducts();
});
</script>

<style scoped>
.liroam-hint { font-size: 12px; line-height: 1.6; color: var(--el-text-color-secondary); }
.products-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.numbered-gate-switch { display: flex; align-items: center; gap: 8px; }
.switch-label { font-size: 13px; color: var(--el-text-color-regular); }
</style>
