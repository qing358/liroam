<template>
  <div class="search">
    <el-card>
      <el-tabs v-model="tab" @tab-change="loadTab">
        <el-tab-pane label="套餐映射" name="offerings">
          <div class="mb_10">
            <el-button type="primary" @click="openOfferingCreate">新增映射</el-button>
            <span class="liroam-hint">供应商 × 卡产品 × 使用区域 × 套餐模板 → 上游套餐码；使用区域取自该卡产品当前生效资费表。上架向导按映射生成 SKU 规格。</span>
          </div>
          <el-table v-loading="loading" border :data="offerings" style="width: 100%">
            <el-table-column prop="id" label="ID" width="80" />
            <el-table-column prop="supplierCode" label="供应商" width="100" />
            <el-table-column prop="cardProductName" label="卡产品" min-width="140" show-overflow-tooltip />
            <el-table-column prop="regionName" label="使用区域" min-width="100" />
            <el-table-column prop="planName" label="套餐模板" min-width="160" show-overflow-tooltip />
            <el-table-column label="类型" width="90">
              <template #default="{ row }">{{ row.kind === "TOP_UP" ? "加油包" : "基础套餐" }}</template>
            </el-table-column>
            <el-table-column prop="upstreamPackageCode" label="上游套餐码" min-width="180" show-overflow-tooltip />
            <el-table-column label="上游服务配置码" width="150" show-overflow-tooltip>
              <template #default="{ row }">{{ (row.upstreamPayload && row.upstreamPayload.svcCode) || "默认" }}</template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <el-tab-pane label="套餐模板" name="templates">
          <div class="mb_10"><el-button type="primary" @click="openTemplateCreate">新增模板</el-button></div>
          <el-table v-loading="loading" border :data="templates" style="width: 100%">
            <el-table-column prop="id" label="ID" width="80" />
            <el-table-column prop="name" label="名称" min-width="180" />
            <el-table-column label="额度" min-width="240">
              <template #default="{ row }">{{ planQuotaText(row) }}</template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <el-dialog v-model="offeringDialog" title="新增套餐映射" width="560px">
      <el-form label-width="100px">
        <el-form-item label="卡产品" required>
          <el-select v-model="offeringForm.cardProductId" filterable style="width: 100%" @change="loadRegions">
            <el-option v-for="p in products" :key="p.id" :label="`${p.supplierCode} · ${p.name}`" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="使用区域" required>
          <el-select v-model="offeringForm.regionId" filterable style="width: 100%" :disabled="!regions.length">
            <el-option v-for="r in regions" :key="r.regionId" :label="`${r.name}${r.kycRequired ? '（需实名）' : ''}`" :value="r.regionId" />
          </el-select>
        </el-form-item>
        <el-form-item label="套餐模板" required>
          <el-select v-model="offeringForm.planTemplateId" filterable style="width: 100%">
            <el-option v-for="t in templates" :key="t.id" :label="`${t.name}（${planQuotaText(t)}）`" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="类型">
          <el-radio-group v-model="offeringForm.kind">
            <el-radio value="BASE">基础套餐</el-radio>
            <el-radio value="TOP_UP">加油包</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="上游套餐码" required><el-input v-model="offeringForm.upstreamPackageCode" placeholder="对应上游数据流量包编码（packCode）" /></el-form-item>
        <el-form-item v-if="offeringForm.kind === 'BASE'" label="上游服务配置码">
          <el-input v-model="offeringForm.svcCode" clearable placeholder="可选，对应上游 svcCode（如 500、501 或含语音短信配置码），留空用默认" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="offeringDialog = false">取消</el-button>
        <el-button type="primary" :disabled="!offeringReady" :loading="saving" @click="saveOffering">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="templateDialog" title="新增套餐模板" width="480px">
      <el-form label-width="100px">
        <el-form-item label="名称" required><el-input v-model="templateForm.name" placeholder="如 日本 7 天 3GB + 100 分钟" /></el-form-item>
        <el-form-item label="流量（GB）"><el-input-number v-model="templateForm.dataGb" :min="0" /></el-form-item>
        <el-form-item label="语音（分钟）"><el-input-number v-model="templateForm.voiceMinutes" :min="0" /></el-form-item>
        <el-form-item label="短信（条）"><el-input-number v-model="templateForm.smsCount" :min="0" /></el-form-item>
        <el-form-item label="有效天数" required><el-input-number v-model="templateForm.validityDays" :min="1" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="templateDialog = false">取消</el-button>
        <el-button type="primary" :disabled="!templateForm.name.trim() || !templateForm.validityDays" :loading="saving" @click="saveTemplate">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import { createOffering, createPlanTemplate, listCardProductRegions, listCatalogCardProducts, listOfferings, listPlanTemplates } from "@/api/liroam";
import { listOf, planQuotaText } from "@/utils/liroam";

defineOptions({ name: "liroam-plan-offerings" });

const tab = ref("offerings");
const loading = ref(false);
const saving = ref(false);
const offerings = ref([]);
const templates = ref([]);
const products = ref([]);
const regions = ref([]);

const offeringDialog = ref(false);
const offeringForm = reactive({ cardProductId: null, regionId: null, planTemplateId: null, kind: "BASE", upstreamPackageCode: "", svcCode: "" });
const templateDialog = ref(false);
const templateForm = reactive({ name: "", dataGb: 0, voiceMinutes: 0, smsCount: 0, validityDays: 7 });

const offeringReady = computed(() => offeringForm.cardProductId && offeringForm.regionId && offeringForm.planTemplateId
  && offeringForm.upstreamPackageCode.trim());

async function fetchList(api, target) {
  const res = await api();
  if (res && res.success) target.value = listOf(res.result);
}

async function loadTab() {
  loading.value = true;
  try {
    if (tab.value === "offerings") await Promise.all([fetchList(listOfferings, offerings), fetchList(listPlanTemplates, templates), fetchList(listCatalogCardProducts, products)]);
    if (tab.value === "templates") await fetchList(listPlanTemplates, templates);
  } catch {
    // 请求层已提示错误
  } finally {
    loading.value = false;
  }
}

async function run(call, message, after) {
  saving.value = true;
  try {
    const res = await call();
    if (res && res.success) {
      ElMessage.success(message);
      if (after) after();
      await loadTab();
    }
  } catch {
    // 请求层已提示错误
  } finally {
    saving.value = false;
  }
}

function openOfferingCreate() {
  Object.assign(offeringForm, { cardProductId: null, regionId: null, planTemplateId: null, kind: "BASE", upstreamPackageCode: "", svcCode: "" });
  regions.value = [];
  offeringDialog.value = true;
}

async function loadRegions(cardProductId) {
  offeringForm.regionId = null;
  regions.value = [];
  try {
    const res = await listCardProductRegions(cardProductId);
    if (res && res.success) regions.value = listOf(res.result);
  } catch {
    // 请求层已提示错误
  }
}

function saveOffering() {
  const product = products.value.find((p) => p.id === offeringForm.cardProductId);
  const svcCode = offeringForm.kind === "BASE" && offeringForm.svcCode ? offeringForm.svcCode.trim() : "";
  const upstreamPayload = svcCode ? { svcCode } : null;
  run(() => createOffering({
    cardProductId: offeringForm.cardProductId,
    regionId: offeringForm.regionId,
    planTemplateId: offeringForm.planTemplateId,
    kind: offeringForm.kind,
    supplierId: product.supplierId,
    upstreamPackageCode: offeringForm.upstreamPackageCode.trim(),
    upstreamPayload,
  }),
    "映射已新增", () => { offeringDialog.value = false; });
}

function openTemplateCreate() {
  Object.assign(templateForm, { name: "", dataGb: 0, voiceMinutes: 0, smsCount: 0, validityDays: 7 });
  templateDialog.value = true;
}

function saveTemplate() {
  const nz = (v) => (v ? v : null);
  run(() => createPlanTemplate({
    name: templateForm.name.trim(), dataGb: nz(templateForm.dataGb), voiceMinutes: nz(templateForm.voiceMinutes), smsCount: nz(templateForm.smsCount),
    validityDays: templateForm.validityDays,
  }), "模板已新增", () => { templateDialog.value = false; });
}

onMounted(loadTab);
</script>

<style scoped>
.liroam-hint { margin-left: 10px; font-size: 12px; line-height: 1.6; color: var(--el-text-color-secondary); }
</style>
