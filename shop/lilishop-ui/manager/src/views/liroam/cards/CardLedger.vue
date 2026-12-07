<template>
  <div class="search">
    <el-card>
      <el-form :model="searchForm" inline label-width="70px" class="search-form" @keyup.enter="handleSearch">
        <el-form-item label="关键词">
          <el-input v-model="searchForm.keyword" placeholder="卡号 / 订单号 / ICCID 尾号" clearable style="width: 220px" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="searchForm.status" placeholder="全部" clearable style="width: 160px">
            <el-option v-for="item in CARD_STATUSES" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="供应商">
          <el-select v-model="searchForm.supplierCode" placeholder="全部供应商" clearable filterable style="width: 180px">
            <el-option v-for="s in suppliers" :key="s.id" :label="supplierText(s)" :value="s.code" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" class="search-btn" @click="handleSearch">搜索</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card>
      <div class="mb_10">
        <el-button type="primary" @click="credentialImportVisible = true">导入激活码 CSV</el-button>
        <el-button @click="openPoolImport">导入卡池 CSV</el-button>
        <el-button type="primary" plain @click="openPoolSync">从上游同步空卡</el-button>
        <el-button @click="openShippingSettings">发货设置</el-button>
      </div>
      <el-table v-loading="loading" border :data="data" style="width: 100%">
        <el-table-column prop="cardNo" label="卡号" min-width="160" fixed="left" show-overflow-tooltip />
        <el-table-column prop="productName" label="产品" min-width="150" show-overflow-tooltip />
        <el-table-column prop="usageRegionName" label="使用区域" min-width="110" show-overflow-tooltip />
        <el-table-column label="形态" width="80">
          <template #default="{ row }">{{ cardFormText(row) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            {{ pick(row, "statusText", "status") }}
            <el-tag v-if="row.refundHold" type="warning" size="small">售后中</el-tag>
            <el-tag v-if="row.kycBlocking" type="danger" size="small">待实名</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="remainingText" label="剩余" min-width="110" show-overflow-tooltip />
        <el-table-column prop="expiresText" label="到期" min-width="140" show-overflow-tooltip />
        <el-table-column prop="ownerMemberId" label="买家" min-width="150" show-overflow-tooltip />
        <el-table-column prop="orderSn" label="订单" min-width="170" show-overflow-tooltip />
        <el-table-column prop="supplierCode" label="供应商" width="120" show-overflow-tooltip />
        <el-table-column prop="updatedText" label="更新时间" min-width="140" show-overflow-tooltip />
        <el-table-column label="操作" width="200" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            <el-button v-if="cardActions(row).credential" link type="primary" @click="openCredential(row)">录入激活码</el-button>
            <el-button v-if="cardActions(row).shipment" link type="primary" @click="openShipment(row)">录入物流</el-button>
            <el-button v-if="cardActions(row).kycReview" link type="warning" @click="openKyc(row)">实名核验</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="mt_10" style="display: flex; justify-content: flex-end">
        <el-pagination
          v-model:current-page="searchForm.pageNumber"
          v-model:page-size="searchForm.pageSize"
          :page-sizes="[20, 50, 100]"
          :total="total"
          layout="total, sizes, prev, pager, next, jumper"
          size="small"
          @current-change="load"
          @size-change="handleSearch"
        />
      </div>
    </el-card>

    <el-drawer v-model="detailVisible" title="卡详情" size="760px">
      <div v-loading="detailLoading">
        <template v-if="detail">
          <el-descriptions :column="2" border>
            <el-descriptions-item v-for="field in DETAIL_FIELDS" :key="field.key" :label="field.label">
              {{ field.format ? field.format(detail) : pick(detail, ...field.keys) || "-" }}
            </el-descriptions-item>
          </el-descriptions>
          <h4 class="liroam-section-title">套餐</h4>
          <el-table :data="listOf(detail.plans)" border size="small" empty-text="暂无套餐">
            <el-table-column prop="name" label="套餐" min-width="160" show-overflow-tooltip />
            <el-table-column label="状态" width="110">
              <template #default="{ row }">{{ pick(row, "statusText", "status") }}</template>
            </el-table-column>
            <el-table-column prop="remainingText" label="流量剩余" min-width="100" />
            <el-table-column label="语音" min-width="130">
              <template #default="{ row }">{{ row.voiceUsageText || row.voiceRemainingText || "-" }}</template>
            </el-table-column>
            <el-table-column label="短信" min-width="120">
              <template #default="{ row }">{{ row.smsUsageText || row.smsRemainingText || "-" }}</template>
            </el-table-column>
            <el-table-column prop="expiresText" label="到期" min-width="140" />
          </el-table>
          <template v-if="track">
            <h4 class="liroam-section-title">物流：{{ track.logisticsCompany }} {{ track.logisticsNo }}（{{ track.shippedText }} 寄出）</h4>
            <el-timeline v-if="listOf(track.events).length">
              <el-timeline-item v-for="(e, i) in track.events" :key="i" :timestamp="e.timeText" :type="i === 0 ? 'primary' : ''">{{ e.description }}</el-timeline-item>
            </el-timeline>
            <div v-else class="liroam-hint">{{ track.message }}</div>
          </template>
          <h4 class="liroam-section-title">指令</h4>
          <el-table :data="listOf(detail.commands)" border size="small" empty-text="暂无指令">
            <el-table-column label="指令" width="140">
              <template #default="{ row }">{{ pick(row, "kindText", "kind", "type", "commandType") }}</template>
            </el-table-column>
            <el-table-column label="状态" width="110">
              <template #default="{ row }">{{ pick(row, "statusText", "status") }}</template>
            </el-table-column>
            <el-table-column label="尝试" width="70" align="center">
              <template #default="{ row }">{{ pick(row, "attempts", "attemptCount") }}</template>
            </el-table-column>
            <el-table-column label="最近错误" min-width="160" show-overflow-tooltip>
              <template #default="{ row }">{{ pick(row, "lastError", "errorMessage", "error") }}</template>
            </el-table-column>
            <el-table-column label="时间" min-width="140">
              <template #default="{ row }">{{ pick(row, "updatedText", "createdText") }}</template>
            </el-table-column>
          </el-table>
        </template>
      </div>
    </el-drawer>

    <el-dialog v-model="credentialVisible" title="录入激活码" width="520px">
      <div v-if="credentialCard" class="mb_10">卡号：{{ credentialCard.cardNo }}</div>
      <el-input v-model="credentialLpa" type="textarea" :rows="3" placeholder="LPA:1$SM-DP+地址$激活码" />
      <template #footer>
        <el-button @click="credentialVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!credentialLpa.trim()" :loading="credentialSaving" @click="saveCredential">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="shipmentVisible" title="录入物流（实体卡寄出）" width="520px">
      <el-form label-width="90px">
        <el-form-item label="卡号">{{ shipmentCard && shipmentCard.cardNo }}</el-form-item>
        <el-form-item label="物流公司" required>
          <el-select v-model="shipmentForm.logisticsId" placeholder="选择物流公司" filterable style="width: 100%">
            <el-option v-for="item in logistics" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="运单号" required>
          <el-input v-model="shipmentForm.logisticsNo" placeholder="运单号" />
        </el-form-item>
        <div class="liroam-hint">保存后该卡标记为已交付；整单交付后自动同步订单发货状态。</div>
      </el-form>
      <template #footer>
        <el-button @click="shipmentVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!shipmentForm.logisticsId || !shipmentForm.logisticsNo.trim()" :loading="shipmentSaving" @click="saveShipment">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="kycVisible" title="实名核验" width="520px">
      <el-form label-width="90px">
        <el-form-item label="卡号">{{ kycCard && kycCard.cardNo }}</el-form-item>
        <el-form-item label="当前">{{ kycCard && pick(kycCard, "kycText", "kycStatus") }}</el-form-item>
        <el-form-item label="结果" required>
          <el-radio-group v-model="kycForm.result">
            <el-radio value="VERIFIED">通过</el-radio>
            <el-radio value="REJECTED">驳回</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="kycForm.note" type="textarea" :rows="2" placeholder="核验依据或驳回原因（买家不可见）" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="kycVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!kycForm.result" :loading="kycSaving" @click="saveKyc">提交</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="shippingVisible" title="发货设置" width="560px">
      <el-form label-width="120px">
        <el-form-item label="一单多个运单">
          <el-radio-group v-model="shippingForm.multiWaybillMode">
            <el-radio value="MANUAL">转人工分包</el-radio>
            <el-radio value="SPLIT">按运单自动分包</el-radio>
          </el-radio-group>
          <div class="liroam-hint">一笔订单分多个包裹寄出时的处理方式：转人工由运营分包发货，或按运单自动拆包。</div>
        </el-form-item>
        <el-form-item label="物流轨迹来源">
          <el-select v-model="shippingForm.trackingSource" style="width: 220px">
            <el-option v-for="key in shippingSources" :key="key" :label="TRACKING_SOURCE_TEXT[key] || key" :value="key" />
          </el-select>
          <div class="liroam-hint">需在系统设置的物流设置中配置快递鸟或快递100账号，未配置时仅展示运单号。</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="shippingVisible = false">取消</el-button>
        <el-button type="primary" :loading="shippingSaving" @click="saveShippingSettings">保存</el-button>
      </template>
    </el-dialog>

    <FileImportDialog
      v-model="credentialImportVisible"
      title="导入激活码 CSV"
      hint="CSV 两列：iccid,lpa（首行可为表头）；按 ICCID 匹配已有卡并交码。"
      :upload="importCredentials"
      @done="load"
    />
    <FileImportDialog
      v-model="poolImportVisible"
      title="导入卡池 CSV"
      hint="CSV：iccid[,lpa]，首行可为表头；导入后用于先分配卡号再订购的供应商。实体卡与 eSIM 库存分开导入。"
      :ready="!!(poolForm.supplierId && poolForm.cardProductId)"
      :upload="(file) => importPool(file, poolForm.supplierId, poolForm.cardProductId, poolForm.form)"
      @done="load"
    >
      <el-form-item label="卡产品" required>
        <el-select v-model="poolForm.cardProductId" filterable placeholder="选择目标供应商与卡产品" style="width: 100%" @change="onPoolProductChange">
          <el-option
            v-for="p in catalogProducts"
            :key="p.id"
            :label="`${p.supplierCode} - ${p.name}（ID: ${p.id}）`"
            :value="p.id"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="卡形态">
        <el-select v-model="poolForm.form" placeholder="默认 eSIM" clearable style="width: 100%">
          <el-option v-for="item in CARD_FORMS" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
      </el-form-item>
    </FileImportDialog>

    <el-dialog v-model="poolSyncVisible" title="从上游同步空卡入池" width="600px">
      <el-form label-width="90px">
        <el-form-item label="供应商" required>
          <el-select v-model="poolSyncForm.supplierId" filterable placeholder="选择供应商" style="width: 100%">
            <el-option
              v-for="s in suppliers"
              :key="s.id"
              :label="supplierText(s)"
              :value="s.id"
            />
          </el-select>
        </el-form-item>
        <div class="liroam-hint">
          系统将自动按上游卡资源类型与物理形态分流写入对应空卡池，缺失的卡产品会自动补齐，已入池的卡号自动跳过。
        </div>
      </el-form>
      <div v-if="poolSyncResult" class="mt_10">
        <div class="liroam-section-title">
          同步结果：共拉取 {{ poolSyncResult.totalFetched ?? (poolSyncResult.imported + poolSyncResult.duplicates) }} 张，新增入池
          {{ poolSyncResult.importedCount ?? poolSyncResult.imported }} 张，跳过重复
          {{ poolSyncResult.skippedCount ?? poolSyncResult.duplicates }} 张
        </div>
        <el-table
          v-if="listOf(poolSyncResult.groups).length"
          :data="listOf(poolSyncResult.groups)"
          border
          size="small"
          style="width: 100%"
        >
          <el-table-column prop="cardProductName" label="卡产品" min-width="130" />
          <el-table-column prop="resourceType" label="上游资源类型" width="120" />
          <el-table-column label="卡形态" width="100">
            <template #default="{ row }">{{ cardFormText(row) }}</template>
          </el-table-column>
          <el-table-column prop="importedCount" label="新增入池" width="90" align="right" />
          <el-table-column prop="skippedCount" label="跳过重复" width="90" align="right" />
        </el-table>
      </div>
      <template #footer>
        <el-button @click="poolSyncVisible = false">关闭</el-button>
        <el-button
          type="primary"
          :disabled="!poolSyncForm.supplierId"
          :loading="poolSyncSaving"
          @click="handlePoolSync"
        >
          开始同步
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref, watch } from "vue";
import { useRoute } from "vue-router";
import { ElMessage } from "element-plus";
import {
  getCard, getCardTracking, getShippingSettings, importCredentials, importPool, listCards, listCatalogCardProducts,
  listLogistics, listSuppliers, reviewCardKyc, saveCardCredential, saveCardShipment,
  saveShippingSettings as saveShippingSettingsApi, syncPoolFromUpstream,
} from "@/api/liroam";
import { CARD_FORMS, CARD_STATUSES, cardActions, cardFormText, listOf, pageOf, pick, supplierText } from "@/utils/liroam";
import FileImportDialog from "../components/FileImportDialog.vue";

defineOptions({ name: "liroam-card-ledger" });

const DETAIL_FIELDS = [
  { key: "cardNo", label: "卡号", keys: ["cardNo"] },
  { key: "status", label: "状态", keys: ["statusText", "status"] },
  { key: "productName", label: "产品", keys: ["productName"] },
  { key: "usageRegionName", label: "使用区域", keys: ["usageRegionName"] },
  { key: "form", label: "形态", format: cardFormText },
  { key: "iccidLast4", label: "ICCID 尾号", keys: ["iccidLast4"] },
  { key: "capabilityText", label: "能力", keys: ["capabilityText"] },
  { key: "remainingText", label: "流量剩余", keys: ["remainingText"] },
  { key: "voiceRemainingText", label: "语音剩余", keys: ["voiceRemainingText"] },
  { key: "smsRemainingText", label: "短信剩余", keys: ["smsRemainingText"] },
  { key: "expiresText", label: "到期", keys: ["expiresText"] },
  { key: "refundHold", label: "售后冻结", format: (d) => (d.refundHold ? "是" : "否") },
  { key: "kyc", label: "实名", keys: ["kycText", "kycStatus"] },
  { key: "ownerMemberId", label: "买家", keys: ["ownerMemberId"] },
  { key: "orderSn", label: "订单", keys: ["orderSn"] },
  { key: "supplierCode", label: "供应商", keys: ["supplierCode"] },
  { key: "createdText", label: "创建时间", keys: ["createdText"] },
  { key: "updatedText", label: "更新时间", keys: ["updatedText"] },
];

const route = useRoute();
const searchForm = reactive({ keyword: route.query.keyword || "", status: "", supplierCode: "", pageNumber: 1, pageSize: 20 });
const loading = ref(false);
const data = ref([]);
const total = ref(0);

const detailVisible = ref(false);
const detailLoading = ref(false);
const detail = ref(null);
const track = ref(null);

const credentialVisible = ref(false);
const credentialCard = ref(null);
const credentialLpa = ref("");
const credentialSaving = ref(false);

const credentialImportVisible = ref(false);
const poolImportVisible = ref(false);
const poolForm = reactive({ supplierId: "", cardProductId: "", form: "" });

const poolSyncVisible = ref(false);
const poolSyncSaving = ref(false);
const poolSyncResult = ref(null);
const catalogProducts = ref([]);
const suppliers = ref([]);
const poolSyncForm = reactive({ supplierId: null });

async function ensureCatalogProducts(force = false) {
  if (catalogProducts.value.length && !force) return;
  try {
    const res = await listCatalogCardProducts();
    if (res && res.success) {
      catalogProducts.value = listOf(res.result);
    }
  } catch {
    // 请求层已提示错误
  }
}

async function ensureSuppliers() {
  if (suppliers.value.length) return;
  try {
    const res = await listSuppliers();
    if (res && res.success) {
      suppliers.value = listOf(res.result);
    }
  } catch {
    // 请求层已提示错误
  }
}

function onPoolProductChange(cardProductId) {
  const product = catalogProducts.value.find((p) => p.id === cardProductId);
  poolForm.supplierId = product ? product.supplierId : "";
}

async function openPoolImport() {
  Object.assign(poolForm, { supplierId: "", cardProductId: "", form: "" });
  poolImportVisible.value = true;
  await ensureCatalogProducts();
  if (catalogProducts.value.length && !poolForm.cardProductId) {
    poolForm.cardProductId = catalogProducts.value[0].id;
    onPoolProductChange(poolForm.cardProductId);
  }
}

async function openPoolSync() {
  poolSyncResult.value = null;
  poolSyncVisible.value = true;
  await ensureSuppliers();
  if (suppliers.value.length && !poolSyncForm.supplierId) {
    const firstEnabled = suppliers.value.find((s) => s.enabled !== false && s.enabled !== 0) || suppliers.value[0];
    poolSyncForm.supplierId = firstEnabled ? firstEnabled.id : null;
  }
}

async function handlePoolSync() {
  if (!poolSyncForm.supplierId) return;
  poolSyncSaving.value = true;
  try {
    const res = await syncPoolFromUpstream({
      supplierId: poolSyncForm.supplierId,
    });
    if (res && res.success && res.result) {
      const r = res.result;
      poolSyncResult.value = r;
      const importedCount = r.importedCount ?? r.imported ?? 0;
      const skippedCount = r.skippedCount ?? r.duplicates ?? 0;
      const groups = listOf(r.groups);
      const groupSummary = groups.length
        ? `（${groups.map((g) => `${g.cardProductName} ${cardFormText(g)} 新增 ${g.importedCount} / 跳过 ${g.skippedCount}`).join("；")}）`
        : "";
      ElMessage.success(`同步完成：新增入池 ${importedCount} 张，跳过重复 ${skippedCount} 张${groupSummary}`);
      await ensureCatalogProducts(true);
      load();
    }
  } catch {
    // 请求层已提示错误
  } finally {
    poolSyncSaving.value = false;
  }
}

const shipmentVisible = ref(false);
const shipmentCard = ref(null);
const shipmentForm = reactive({ logisticsId: "", logisticsNo: "" });
const shipmentSaving = ref(false);
const logistics = ref([]);

const TRACKING_SOURCE_TEXT = { shell: "物流服务商（快递鸟/快递100）", mock: "模拟轨迹（仅本机/测试）" };
const shippingVisible = ref(false);
const shippingSaving = ref(false);
const shippingSources = ref([]);
const shippingForm = reactive({ multiWaybillMode: "MANUAL", trackingSource: "" });

async function openShippingSettings() {
  try {
    const res = await getShippingSettings();
    if (!res || !res.success) return;
    shippingForm.multiWaybillMode = res.result.multiWaybillMode;
    shippingForm.trackingSource = res.result.trackingSource;
    shippingSources.value = listOf(res.result.trackingSources);
    shippingVisible.value = true;
  } catch {
    // 请求层已提示错误
  }
}

async function saveShippingSettings() {
  shippingSaving.value = true;
  try {
    const res = await saveShippingSettingsApi({ ...shippingForm });
    if (res && res.success) {
      ElMessage.success("发货设置已保存");
      shippingVisible.value = false;
    }
  } catch {
    // 请求层已提示错误
  } finally {
    shippingSaving.value = false;
  }
}

const kycVisible = ref(false);
const kycCard = ref(null);
const kycForm = reactive({ result: "", note: "" });
const kycSaving = ref(false);

function handleSearch() {
  searchForm.pageNumber = 1;
  load();
}

async function load() {
  loading.value = true;
  try {
    const res = await listCards(searchForm);
    const page = pageOf(res && res.success ? res.result : null);
    data.value = page.records;
    total.value = page.total;
  } catch {
    // 请求层已提示错误
  } finally {
    loading.value = false;
  }
}

async function openDetail(row) {
  detailVisible.value = true;
  detail.value = row;
  track.value = null;
  detailLoading.value = true;
  try {
    const [res, tracking] = await Promise.all([getCard(row.id), getCardTracking(row.id)]);
    if (res && res.success && res.result) detail.value = res.result;
    if (tracking && tracking.success) track.value = tracking.result || null;
  } catch {
    // 请求层已提示错误
  } finally {
    detailLoading.value = false;
  }
}

function openCredential(row) {
  credentialCard.value = row;
  credentialLpa.value = "";
  credentialVisible.value = true;
}

async function saveCredential() {
  credentialSaving.value = true;
  try {
    const res = await saveCardCredential(credentialCard.value.id, credentialLpa.value.trim());
    if (res && res.success) {
      ElMessage.success("激活码已录入");
      credentialVisible.value = false;
      load();
    }
  } catch {
    // 请求层已提示错误
  } finally {
    credentialSaving.value = false;
  }
}

async function openShipment(row) {
  shipmentCard.value = row;
  shipmentForm.logisticsId = "";
  shipmentForm.logisticsNo = "";
  shipmentVisible.value = true;
  if (logistics.value.length) return;
  try {
    const res = await listLogistics();
    logistics.value = listOf(res && res.success ? res.result : null).filter((l) => l.disabled !== "CLOSE");
  } catch {
    // 请求层已提示错误
  }
}

async function saveShipment() {
  const company = logistics.value.find((l) => l.id === shipmentForm.logisticsId);
  shipmentSaving.value = true;
  try {
    const res = await saveCardShipment(shipmentCard.value.id, {
      logisticsId: shipmentForm.logisticsId, logisticsName: company ? company.name : "", logisticsNo: shipmentForm.logisticsNo.trim(),
    });
    if (res && res.success) {
      ElMessage.success("物流已录入");
      shipmentVisible.value = false;
      load();
    }
  } catch {
    // 请求层已提示错误
  } finally {
    shipmentSaving.value = false;
  }
}

function openKyc(row) {
  kycCard.value = row;
  kycForm.result = "";
  kycForm.note = "";
  kycVisible.value = true;
}

async function saveKyc() {
  kycSaving.value = true;
  try {
    const res = await reviewCardKyc(kycCard.value.id, kycForm.result, kycForm.note.trim());
    if (res && res.success) {
      ElMessage.success("实名核验已提交");
      kycVisible.value = false;
      load();
    }
  } catch {
    // 请求层已提示错误
  } finally {
    kycSaving.value = false;
  }
}

onMounted(async () => {
  if (typeof route.query.status === "string") searchForm.status = route.query.status;
  load();
  try {
    const res = await listSuppliers();
    if (res && res.success) suppliers.value = listOf(res.result);
  } catch {
    // 请求层已提示错误
  }
});
watch(() => route.query.keyword, (keyword) => {
  if (keyword === undefined) return;
  searchForm.keyword = keyword;
  handleSearch();
});
watch(() => route.query.status, (status) => {
  if (route.name !== "liroamCards" || typeof status !== "string") return;
  searchForm.status = status;
  handleSearch();
});
</script>

<style scoped>
.liroam-hint { font-size: 12px; line-height: 1.6; color: #909399; }
.liroam-section-title { margin: 20px 0 10px; font-size: 14px; font-weight: 600; color: #303133; }
</style>
