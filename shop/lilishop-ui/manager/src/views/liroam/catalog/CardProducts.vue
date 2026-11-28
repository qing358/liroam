<template>
  <div class="search">
    <el-tabs v-model="tab" @tab-change="loadProducts">
      <el-tab-pane label="卡产品" name="products">
        <el-card>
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
                <el-tooltip :disabled="row.softFeeAvailable || isSoft(row)" content="当前资费表没有「纯软件卡 Profile」卡费" placement="top">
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
          <div class="liroam-hint mt_10">卡产品由资费表导入生成。含号码的卡产品默认挂「号码卡」闸：全局开关「号码卡可售」关闭时不可下单。</div>
          <div class="liroam-hint">纯软卡需买家自备软卡设备，按资费表「纯软件卡 Profile」卡费计成本；资费表注明不支持软卡的区域不能绑软卡 SKU。</div>
        </el-card>
      </el-tab-pane>
      <el-tab-pane label="资费表与区域" name="tariffs" lazy>
        <tariff-sheets />
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { onMounted, ref } from "vue";
import { useRoute } from "vue-router";
import { ElMessage } from "element-plus";
import TariffSheets from "../pricing/TariffSheets.vue";
import { listCatalogCardProducts, setCardProductHasNumber, setCardProductSoft } from "@/api/liroam";
import { CARD_FORMS, labelOf, listOf } from "@/utils/liroam";

defineOptions({ name: "liroam-card-products" });

const tab = ref(useRoute().query.tab === "tariffs" ? "tariffs" : "products");
const loading = ref(false);
const products = ref([]);

function capabilityOf(p) {
  return [p.capData && "流量", p.capVoice && "语音", p.capSms && "短信"].filter(Boolean).join(" · ");
}

const formList = (forms) => (forms || "").split(",").map((f) => f.trim()).filter(Boolean);
const isSoft = (row) => formList(row.allowedForms).includes("SOFT");
const formsText = (forms) => formList(forms).map((f) => labelOf(CARD_FORMS, f)).join("、") || "—";

async function loadProducts() {
  if (tab.value !== "products") return;
  loading.value = true;
  try {
    const res = await listCatalogCardProducts();
    if (res && res.success) products.value = listOf(res.result);
  } catch {
    // 请求层已提示错误
  } finally {
    loading.value = false;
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

onMounted(loadProducts);
</script>

<style scoped>
.liroam-hint { font-size: 12px; line-height: 1.6; color: var(--el-text-color-secondary); }
</style>
