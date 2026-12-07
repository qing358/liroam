<template>
  <div class="search">
    <el-card>
      <el-tabs v-model="tab" @tab-change="loadSkus">
        <el-tab-pane label="上架向导" name="listing">
          <listing-wizard @published="onPublished" />
        </el-tab-pane>
        <el-tab-pane label="SKU 绑定" name="skus">
          <div class="mb_10">
            <el-button @click="openSkuCreate">绑定已有商城 SKU</el-button>
            <span class="liroam-hint">管理旅行卡 SKU，或将已有商品 SKU 绑定到套餐映射。</span>
          </div>
          <el-table v-loading="loading" border :data="skus" style="width: 100%">
            <el-table-column prop="shellSkuId" label="商城 SKU" min-width="170" show-overflow-tooltip />
            <el-table-column label="类型" width="80">
              <template #default="{ row }">{{ labelOf(SKU_KINDS, row.skuKind) }}</template>
            </el-table-column>
            <el-table-column prop="supplierCode" label="供应商" width="100" show-overflow-tooltip />
            <el-table-column prop="cardProductName" label="卡产品" min-width="130" show-overflow-tooltip />
            <el-table-column prop="regionName" label="使用区域" min-width="100" show-overflow-tooltip />
            <el-table-column prop="planName" label="套餐" min-width="150" show-overflow-tooltip />
            <el-table-column label="形态" width="80">
              <template #default="{ row }">{{ labelOf(CARD_FORMS, row.form) }}</template>
            </el-table-column>
            <el-table-column label="实名" width="100">
              <template #default="{ row }">{{ labelOf(KYC_GATE_MODES, row.kycGateMode) }}</template>
            </el-table-column>
            <el-table-column label="含号码" width="80" align="center">
              <template #default="{ row }">{{ row.numberedGate ? "是" : "否" }}</template>
            </el-table-column>
            <el-table-column label="售价" width="100" align="right">
              <template #default="{ row }">{{ row.priceFen === null || row.priceFen === undefined ? "未定价" : `¥${fenToYuan(row.priceFen)}` }}</template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag :type="row.listingState === 'LISTED' ? 'success' : 'info'" size="small">{{ labelOf(LISTING_STATES, row.listingState) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="260" fixed="right" align="center">
              <template #default="{ row }">
                <el-button link type="primary" @click="openPrice(row)">定价</el-button>
                <el-button link type="primary" @click="openGates(row)">实名/号码</el-button>
                <el-button v-if="skuActions(row).list" link type="success" @click="act(listSku, row, '已上架')">上架</el-button>
                <el-button v-if="skuActions(row).delist" link type="warning" @click="act(delistSku, row, '已下架')">下架</el-button>
                <el-button v-if="skuActions(row).remove" link type="danger" @click="removeSku(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <el-dialog v-model="skuDialog" title="绑定已有商城 SKU" width="560px">
      <el-form label-width="100px">
        <el-form-item label="商城 SKU" required>
          <el-select
            v-model="skuForm.shellSkuId"
            filterable
            allow-create
            default-first-option
            placeholder="选择未绑定的商城商品 SKU 或输入编号"
            style="width: 100%"
          >
            <el-option
              v-for="item in unboundShellSkus"
              :key="item.skuId"
              :label="`${item.goodsName || ''} / ${item.specs || '默认规格'}（#${item.skuId}）`"
              :value="String(item.skuId)"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="套餐映射" required>
          <el-select v-model="skuForm.offeringId" filterable placeholder="选择映射" style="width: 100%">
            <el-option v-for="o in offerings" :key="o.id" :value="o.id"
              :label="`#${o.id} ${o.supplierCode} / ${o.cardProductName} / ${o.regionName || '-'} / ${o.planName}`" />
          </el-select>
        </el-form-item>
        <el-form-item label="卡形态" required>
          <el-select v-model="skuForm.form" style="width: 100%">
            <el-option v-for="f in CARD_FORMS" :key="f.value" :label="f.label" :value="f.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="实名">
          <el-select v-model="skuForm.kycGateMode" clearable placeholder="按区域默认（需实名区域为提示实名）" style="width: 100%">
            <el-option v-for="m in KYC_GATE_MODES" :key="m.value" :label="m.label" :value="m.value" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="skuDialog = false">取消</el-button>
        <el-button type="primary" :disabled="!skuForm.shellSkuId.trim() || !skuForm.offeringId" :loading="saving" @click="saveSku">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="gatesDialog" title="实名与号码" width="480px">
      <el-form label-width="100px">
        <el-form-item label="实名">
          <el-select v-model="gatesForm.kycGateMode" style="width: 100%">
            <el-option v-for="m in KYC_GATE_MODES" :key="m.value" :label="m.label" :value="m.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="号码卡闸"><el-switch v-model="gatesForm.numberedGate" /></el-form-item>
        <div class="liroam-hint">实名后交付：买家自报实名或后台核验通过前不出码、不发货。</div>
      </el-form>
      <template #footer>
        <el-button @click="gatesDialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveGates">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="priceDialog" title="设置售价" width="420px">
      <el-form label-width="80px">
        <el-form-item label="SKU">{{ current && current.shellSkuId }}</el-form-item>
        <el-form-item label="售价（元）" required><el-input-number v-model="priceYuan" :min="0.01" :precision="2" :step="1" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="priceDialog = false">取消</el-button>
        <el-button type="primary" :disabled="!priceYuan" :loading="saving" @click="savePrice">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onActivated, onMounted, reactive, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import ListingWizard from "./ListingWizard.vue";
import {
  createCatalogSku,
  deleteSku,
  delistSku,
  listCatalogSkus,
  listOfferings,
  listSku,
  listUnboundShellSkus,
  setSkuPrice,
  updateSkuGates,
} from "@/api/liroam";
import { CARD_FORMS, KYC_GATE_MODES, LISTING_STATES, SKU_KINDS, fenToYuan, labelOf, listOf, skuActions, yuanToFen } from "@/utils/liroam";

defineOptions({ name: "liroam-travel-card-listing" });

const route = useRoute();
function resolveTab(qTab) {
  return qTab === "skus" ? "skus" : "listing";
}
const tab = ref(resolveTab(route.query.tab));
function syncTabFromQuery(qTab) {
  if (!qTab) return;
  const next = resolveTab(qTab);
  if (tab.value !== next) {
    tab.value = next;
  }
}
const loading = ref(false);
const saving = ref(false);
const skus = ref([]);
const offerings = ref([]);
const unboundShellSkus = ref([]);
const current = ref(null);

const skuDialog = ref(false);
const skuForm = reactive({ shellSkuId: "", offeringId: null, form: "ESIM", kycGateMode: "" });
const gatesDialog = ref(false);
const gatesForm = reactive({ kycGateMode: "NONE", numberedGate: false });
const priceDialog = ref(false);
const priceYuan = ref(null);

async function fetchList(api, target) {
  const res = await api();
  if (res && res.success) target.value = listOf(res.result);
}

async function loadSkus() {
  if (tab.value !== "skus") return;
  loading.value = true;
  try {
    await Promise.all([fetchList(listCatalogSkus, skus), fetchList(listOfferings, offerings)]);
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
      await loadSkus();
    }
  } catch {
    // 请求层已提示错误
  } finally {
    saving.value = false;
  }
}

async function openSkuCreate() {
  Object.assign(skuForm, { shellSkuId: "", offeringId: null, form: "ESIM", kycGateMode: "" });
  skuDialog.value = true;
  try {
    await fetchList(listUnboundShellSkus, unboundShellSkus);
  } catch {
    // 请求层已提示错误
  }
}

function saveSku() {
  run(() => createCatalogSku({
    shellSkuId: skuForm.shellSkuId.trim(), offeringId: skuForm.offeringId, form: skuForm.form, kycGateMode: skuForm.kycGateMode || null,
  }), "已绑定，设置售价后可上架", () => { skuDialog.value = false; });
}

function openGates(row) {
  current.value = row;
  Object.assign(gatesForm, { kycGateMode: row.kycGateMode, numberedGate: row.numberedGate });
  gatesDialog.value = true;
}

function saveGates() {
  run(() => updateSkuGates(current.value.id, { ...gatesForm }), "已保存", () => { gatesDialog.value = false; });
}

function openPrice(row) {
  current.value = row;
  priceYuan.value = row.priceFen ? Number(fenToYuan(row.priceFen)) : null;
  priceDialog.value = true;
}

function savePrice() {
  run(() => setSkuPrice(current.value.id, yuanToFen(priceYuan.value)), "售价已生效并写回商品", () => { priceDialog.value = false; });
}

function act(api, row, message) {
  run(() => api(row.id), message);
}

async function removeSku(row) {
  try {
    await ElMessageBox.confirm(`删除草稿 SKU 绑定 ${row.shellSkuId}？商城商品本身不受影响。`, "删除", { type: "warning" });
  } catch {
    return;
  }
  run(() => deleteSku(row.id), "已删除");
}

function onPublished() {
  tab.value = "skus";
  loadSkus();
}

watch(() => route.query.tab, (val) => {
  syncTabFromQuery(val);
  loadSkus();
});

onMounted(() => {
  syncTabFromQuery(route.query.tab);
  loadSkus();
});

onActivated(() => {
  syncTabFromQuery(route.query.tab);
  loadSkus();
});
</script>

<style scoped>
.liroam-hint { margin-left: 10px; font-size: 12px; line-height: 1.6; color: var(--el-text-color-secondary); }
</style>
