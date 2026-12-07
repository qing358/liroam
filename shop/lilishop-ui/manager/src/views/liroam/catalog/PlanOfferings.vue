<template>
  <div class="search">
    <el-card>
      <el-tabs v-model="tab" @tab-change="loadTab">
        <el-tab-pane label="套餐映射" name="offerings">
          <div class="mb_10">
            <el-button type="primary" @click="openOfferingCreate">新增映射</el-button>
            <span class="liroam-hint">配置供应商、卡产品、使用区域（单国或多国自由组合）与套餐模板的对应关系；上架向导按映射生成商品规格。</span>
          </div>
          <el-table v-loading="loading" border :data="offerings" style="width: 100%">
            <el-table-column prop="id" label="ID" width="80" />
            <el-table-column prop="supplierCode" label="供应商" width="100" />
            <el-table-column prop="cardProductName" label="卡产品" min-width="140" show-overflow-tooltip />
            <el-table-column prop="regionName" label="使用区域" min-width="120" show-overflow-tooltip />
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

    <el-dialog v-model="offeringDialog" title="新增套餐映射" width="680px">
      <el-form label-width="115px">
        <el-form-item label="卡产品" required>
          <el-select v-model="offeringForm.cardProductId" filterable style="width: 100%" @change="loadRegions">
            <el-option v-for="p in products" :key="p.id" :label="`${p.supplierCode} / ${p.name}`" :value="p.id" />
          </el-select>
          <el-alert
            v-if="offeringForm.cardProductId && !upstreamLoading && !regions.length"
            type="warning"
            :closable="false"
            show-icon
            style="margin-top: 8px; width: 100%"
          >
            <template #title>
              <span>当前卡产品尚未启用资费表，请先前往资费表页面上传并启用</span>
              <el-button type="primary" link style="margin-left: 8px" @click="goTariffSheets">前往资费表</el-button>
            </template>
          </el-alert>
        </el-form-item>
        <el-form-item label="适用范围" required>
          <el-radio-group v-model="offeringForm.scopeMode" @change="onScopeModeChange">
            <el-radio-button value="REGION">单国家/地区</el-radio-button>
            <el-radio-button value="MULTI">多国家自由多选</el-radio-button>
            <el-radio-button value="GROUP">已有区域组</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="offeringForm.scopeMode === 'REGION'" label="使用区域" required>
          <el-select v-model="offeringForm.regionId" filterable style="width: 100%" :disabled="!regions.length" @change="prefillRemotePackageForm">
            <el-option v-for="r in regions" :key="r.regionId" :label="`${r.name}（${r.code}）${r.kycRequired ? '（需实名）' : ''}`" :value="r.regionId" />
          </el-select>
        </el-form-item>
        <el-form-item v-else-if="offeringForm.scopeMode === 'MULTI'" label="多选国家/地区" required>
          <el-select
            v-model="offeringForm.regionCodes"
            multiple
            filterable
            clearable
            collapse-tags
            collapse-tags-tooltip
            :max-collapse-tags="4"
            style="width: 100%"
            :disabled="!regions.length"
            placeholder="可搜索并自由勾选多个国家或地区（系统自动归一化并建立区域组）"
            @change="prefillRemotePackageForm"
          >
            <el-option v-for="r in regions" :key="r.code" :label="`${r.name}（${r.code}）${r.kycRequired ? '（需实名）' : ''}`" :value="r.code" />
          </el-select>
        </el-form-item>
        <el-form-item v-else label="多国区域组" required>
          <el-select v-model="offeringForm.regionGroupId" filterable style="width: 100%" :disabled="!regionGroups.length" @change="prefillRemotePackageForm">
            <el-option v-for="g in regionGroups" :key="g.id" :label="`${g.nameZh}（${g.code}）`" :value="g.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="套餐模板" required>
          <el-select v-model="offeringForm.planTemplateId" filterable style="width: 100%" @change="prefillRemotePackageForm">
            <el-option v-for="t in templates" :key="t.id" :label="`${t.name}（${planQuotaText(t)}）`" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="类型">
          <el-radio-group v-model="offeringForm.kind">
            <el-radio value="BASE">基础套餐</el-radio>
            <el-radio value="TOP_UP">加油包</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="上游套餐码" required>
          <div style="display: flex; gap: 8px; width: 100%">
            <el-select
              v-if="upstreamCaps.canListPackages"
              v-model="offeringForm.upstreamPackageCode"
              filterable
              allow-create
              default-first-option
              clearable
              :loading="upstreamLoading"
              placeholder="下拉选择上游已有流量包，或直接输入编码"
              style="flex: 1"
            >
              <el-option
                v-for="pkg in remotePackages"
                :key="pkg.packageCode"
                :label="`${pkg.packageCode}（${pkg.name} / ${pkg.dataMb}MB / ${pkg.validityDays}天 / ${(pkg.areaCodes || []).join(',')}）`"
                :value="pkg.packageCode"
              />
            </el-select>
            <el-input
              v-else
              v-model="offeringForm.upstreamPackageCode"
              placeholder="对应上游数据流量包编码（packCode）"
              style="flex: 1"
            />
            <el-button
              v-if="upstreamCaps.canCreatePackage"
              type="primary"
              plain
              @click="toggleRemoteCreate"
            >
              {{ showRemoteCreate ? "收起新建" : "在线新建上游流量包" }}
            </el-button>
          </div>
          <div class="liroam-sub-hint">可按国家或名称搜索上游全部流量包，底层卡型由服务配置码区分</div>
          <div v-if="showRemoteCreate && upstreamCaps.canCreatePackage" class="liroam-remote-create-box">
            <div class="liroam-hint mb_10">
              直接在本系统向当前供应商远端创建数据流量包（自动补齐客户前缀并关联所选国家/地区或区域组），创建成功后自动填入上方套餐码并加入候选列表。
            </div>
            <el-form-item label="编码后缀" label-width="95px" style="margin-bottom: 8px">
              <el-input v-model="remoteCreateForm.codeSuffix" placeholder="3~20 位后缀，如 JP-7D-3G（系统自动补前缀）" />
            </el-form-item>
            <el-form-item label="远端包名" label-width="95px" style="margin-bottom: 8px">
              <el-input v-model="remoteCreateForm.name" placeholder="如 轻游日本7天3GB" />
            </el-form-item>
            <el-form-item label="流量与天数" label-width="95px" style="margin-bottom: 8px">
              <el-input-number v-model="remoteCreateForm.dataMb" :min="1" :step="512" style="width: 150px" />
              <span style="margin: 0 8px">MB，有效</span>
              <el-input-number v-model="remoteCreateForm.validityDays" :min="1" style="width: 120px" />
              <span style="margin-left: 6px">天</span>
              <el-button type="primary" link style="margin-left: 12px" @click="showAdvancedPkg = !showAdvancedPkg">
                {{ showAdvancedPkg ? "收起高级参数" : "高级参数" }}
              </el-button>
            </el-form-item>
            <div v-if="showAdvancedPkg" class="liroam-advanced-box">
              <el-form-item label="计费周期" label-width="95px" style="margin-bottom: 8px">
                <el-radio-group v-model="remoteCreateForm.dTrim">
                  <el-radio :value="1">自然日（按激活地或香港零点切日）</el-radio>
                  <el-radio :value="0">24小时制（满24小时算1天）</el-radio>
                </el-radio-group>
              </el-form-item>
              <el-form-item label="流量类型" label-width="95px" style="margin-bottom: 8px">
                <el-radio-group v-model="remoteCreateForm.quotaType">
                  <el-radio :value="1">总量包</el-radio>
                  <el-radio :value="2">按日包（每日重置配额）</el-radio>
                </el-radio-group>
                <template v-if="remoteCreateForm.quotaType === 2">
                  <span style="margin: 0 6px 0 12px">周期数</span>
                  <el-input-number v-model="remoteCreateForm.cycleNum" :min="1" :max="365" style="width: 100px" />
                </template>
              </el-form-item>
              <el-form-item label="达量限速" label-width="95px" style="margin-bottom: 8px">
                <el-switch v-model="remoteCreateForm.fupEnabled" active-text="开启达量降速不断网（FUP）" />
                <el-select
                  v-if="remoteCreateForm.fupEnabled"
                  v-model="remoteCreateForm.fupSpeedKbps"
                  style="width: 150px; margin-left: 12px"
                >
                  <el-option :value="128" label="128 kbps" />
                  <el-option :value="256" label="256 kbps（推荐）" />
                  <el-option :value="512" label="512 kbps" />
                </el-select>
              </el-form-item>
              <el-form-item label="APN 配置" label-width="95px" style="margin-bottom: 4px">
                <el-switch v-model="remoteCreateForm.apnSetting" active-text="启用独立 APN 参数下发" />
              </el-form-item>
            </div>
            <div style="text-align: right; margin-top: 8px">
              <el-button
                size="small"
                type="primary"
                :loading="remoteCreating"
                :disabled="!remoteCreateForm.codeSuffix.trim() || !remoteCreateForm.name.trim() || !hasSelectedScope"
                @click="handleCreateRemotePackage"
              >
                立即在远端创建并回填
              </el-button>
            </div>
          </div>
        </el-form-item>
        <el-form-item v-if="offeringForm.kind === 'BASE'" label="上游服务配置码">
          <div style="display: flex; gap: 8px; width: 100%">
            <el-select
              v-if="upstreamCaps.canListProfileOptions"
              v-model="offeringForm.svcCode"
              filterable
              allow-create
              default-first-option
              clearable
              :loading="upstreamLoading"
              placeholder="可选，下拉选择上游 svcCode（如 500 4G、501 5G 或含语音短信配置），留空用默认"
              style="flex: 1"
            >
              <el-option
                v-for="opt in remoteProfileOptions"
                :key="opt.code"
                :label="`${opt.code}（${opt.name} / ${(opt.services || []).join('+')} / ${(opt.resTypes || []).join(',')}）`"
                :value="opt.code"
              />
            </el-select>
            <el-input
              v-else
              v-model="offeringForm.svcCode"
              clearable
              placeholder="可选，对应上游 svcCode（如 500、501 或含语音短信配置码），留空用默认"
              style="flex: 1"
            />
            <el-button
              v-if="upstreamCaps.canCreateProfileOption || upstreamCaps.canCreatePackage"
              type="primary"
              plain
              @click="toggleProfileCreate"
            >
              {{ showProfileCreate ? "收起新建" : "在线新建服务配置码" }}
            </el-button>
          </div>
          <div v-if="showProfileCreate && (upstreamCaps.canCreateProfileOption || upstreamCaps.canCreatePackage)" class="liroam-remote-create-box">
            <div class="liroam-hint mb_10">
              在线创建上游服务配置码（Service Profile），指定网络制式（4G/5G）、通信能力（流量/语音/短信）与底层卡资源号段，创建后立即回填并写入候选列表。
            </div>
            <el-form-item label="配置名称" label-width="95px" style="margin-bottom: 8px">
              <el-input v-model="profileCreateForm.name" placeholder="如 5G纯流量高速 或 5G含语音短信" />
            </el-form-item>
            <el-form-item label="底层资源码" label-width="95px" style="margin-bottom: 8px">
              <el-select v-model="profileCreateForm.pvrLbl" filterable allow-create default-first-option style="width: 220px">
                <el-option value="45407_D" label="45407_D（纯流量卡池）" />
                <el-option value="45407" label="45407（全功能/通用）" />
                <el-option value="45400" label="45400（香港本地/漫游）" />
                <el-option value="45412_C" label="45412_C（标准漫游）" />
                <el-option value="45412_H" label="45412_H（高速漫游）" />
              </el-select>
            </el-form-item>
            <el-form-item label="网络制式" label-width="95px" style="margin-bottom: 8px">
              <el-checkbox v-model="profileCreateForm.network4g">4G</el-checkbox>
              <el-checkbox v-model="profileCreateForm.network5g">5G</el-checkbox>
            </el-form-item>
            <el-form-item label="开通服务" label-width="95px" style="margin-bottom: 8px">
              <el-checkbox v-model="profileCreateForm.data">数据流量</el-checkbox>
              <el-checkbox v-model="profileCreateForm.voice">语音通话</el-checkbox>
              <el-checkbox v-model="profileCreateForm.sms">短信收发</el-checkbox>
            </el-form-item>
            <div style="text-align: right">
              <el-button
                size="small"
                type="primary"
                :loading="profileCreating"
                :disabled="!profileCreateForm.name.trim() || (!profileCreateForm.data && !profileCreateForm.voice && !profileCreateForm.sms)"
                @click="handleCreateRemoteProfileOption"
              >
                立即创建服务配置码并回填
              </el-button>
            </div>
          </div>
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
import { computed, onActivated, onMounted, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import {
  createOffering, createPlanTemplate, createSupplierRemotePackage, createSupplierRemoteProfileOption,
  getSupplierUpstreamCapabilities, listCardProductRegions, listCatalogCardProducts, listDestinationGroups,
  listOfferings, listPlanTemplates, listSupplierRemotePackages, listSupplierRemoteProfileOptions,
} from "@/api/liroam";
import { listOf, offeringScopePayload, planQuotaText } from "@/utils/liroam";

defineOptions({ name: "liroam-plan-offerings" });

const route = useRoute();
const router = useRouter();
function resolveTab(qTab) {
  return qTab === "templates" ? "templates" : "offerings";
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
const offerings = ref([]);
const templates = ref([]);
const products = ref([]);
const regions = ref([]);
const regionGroups = ref([]);

const offeringDialog = ref(false);
const offeringForm = reactive({
  cardProductId: null,
  scopeMode: "REGION",
  regionId: null,
  regionGroupId: null,
  regionCodes: [],
  planTemplateId: null,
  kind: "BASE",
  upstreamPackageCode: "",
  svcCode: "",
});
const upstreamLoading = ref(false);
const upstreamCaps = reactive({
  canListPackages: false,
  canCreatePackage: false,
  canListProfileOptions: false,
  canCreateProfileOption: false,
  canSyncIdleCards: false,
});
const remotePackages = ref([]);
const remoteProfileOptions = ref([]);
const showRemoteCreate = ref(false);
const showAdvancedPkg = ref(false);
const remoteCreating = ref(false);
const remoteCreateForm = reactive({
  codeSuffix: "",
  name: "",
  dataMb: 1024,
  validityDays: 7,
  dTrim: 1,
  quotaType: 1,
  fupEnabled: false,
  fupSpeedKbps: 256,
  apnSetting: false,
  cycleNum: 1,
});
const showProfileCreate = ref(false);
const profileCreating = ref(false);
const profileCreateForm = reactive({
  name: "",
  pvrLbl: "45407_D",
  network4g: true,
  network5g: true,
  data: true,
  voice: false,
  sms: false,
});
const templateDialog = ref(false);
const templateForm = reactive({ name: "", dataGb: 0, voiceMinutes: 0, smsCount: 0, validityDays: 7 });

const hasSelectedScope = computed(() => {
  if (offeringForm.scopeMode === "GROUP") return Boolean(offeringForm.regionGroupId);
  if (offeringForm.scopeMode === "MULTI") return Array.isArray(offeringForm.regionCodes) && offeringForm.regionCodes.length > 0;
  return Boolean(offeringForm.regionId);
});
const offeringReady = computed(() => offeringForm.cardProductId && hasSelectedScope.value && offeringForm.planTemplateId
  && offeringForm.upstreamPackageCode.trim());

function goTariffSheets() {
  offeringDialog.value = false;
  router.push({ name: "liroamCardProducts", query: { tab: "tariffs" } });
}

function buildScopePayload() {
  if (offeringForm.scopeMode === "MULTI") {
    const cleaned = (offeringForm.regionCodes || []).map((c) => String(c || "").trim().toUpperCase()).filter(Boolean);
    return { regionId: null, regionGroupId: null, regionCodes: Array.from(new Set(cleaned)).sort() };
  }
  return offeringScopePayload(offeringForm);
}

async function fetchList(api, target) {
  const res = await api();
  if (res && res.success) target.value = listOf(res.result);
}

async function loadTab() {
  loading.value = true;
  try {
    if (tab.value === "offerings") {
      await Promise.all([
        fetchList(listOfferings, offerings),
        fetchList(listPlanTemplates, templates),
        fetchList(listCatalogCardProducts, products),
        fetchList(listDestinationGroups, regionGroups),
      ]);
    }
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

function onScopeModeChange() {
  offeringForm.regionId = null;
  offeringForm.regionGroupId = null;
  offeringForm.regionCodes = [];
  prefillRemotePackageForm();
}

function openOfferingCreate() {
  Object.assign(offeringForm, {
    cardProductId: null,
    scopeMode: "REGION",
    regionId: null,
    regionGroupId: null,
    regionCodes: [],
    planTemplateId: null,
    kind: "BASE",
    upstreamPackageCode: "",
    svcCode: "",
  });
  Object.assign(upstreamCaps, {
    canListPackages: false,
    canCreatePackage: false,
    canListProfileOptions: false,
    canCreateProfileOption: false,
    canSyncIdleCards: false,
  });
  remotePackages.value = [];
  remoteProfileOptions.value = [];
  showRemoteCreate.value = false;
  showAdvancedPkg.value = false;
  showProfileCreate.value = false;
  regions.value = [];
  offeringDialog.value = true;
}

async function loadRegions(cardProductId) {
  offeringForm.regionId = null;
  offeringForm.regionGroupId = null;
  offeringForm.regionCodes = [];
  regions.value = [];
  Object.assign(upstreamCaps, {
    canListPackages: false,
    canCreatePackage: false,
    canListProfileOptions: false,
    canCreateProfileOption: false,
    canSyncIdleCards: false,
  });
  remotePackages.value = [];
  remoteProfileOptions.value = [];
  showRemoteCreate.value = false;
  showProfileCreate.value = false;
  const product = products.value.find((p) => p.id === cardProductId);
  if (product && product.name) {
    profileCreateForm.pvrLbl = product.name;
    profileCreateForm.voice = Boolean(product.capVoice);
    profileCreateForm.sms = Boolean(product.capSms);
  }
  try {
    const res = await listCardProductRegions(cardProductId);
    if (res && res.success) regions.value = listOf(res.result);
    if (product && product.supplierId) {
      upstreamLoading.value = true;
      const capRes = await getSupplierUpstreamCapabilities(product.supplierId);
      if (capRes && capRes.success && capRes.result) {
        Object.assign(upstreamCaps, capRes.result);
        const tasks = [];
        if (upstreamCaps.canListPackages) {
          tasks.push(listSupplierRemotePackages(product.supplierId).then((r) => {
            if (r && r.success) remotePackages.value = listOf(r.result);
          }));
        }
        if (upstreamCaps.canListProfileOptions) {
          tasks.push(listSupplierRemoteProfileOptions(product.supplierId).then((r) => {
            if (r && r.success) remoteProfileOptions.value = listOf(r.result);
          }));
        }
        await Promise.all(tasks);
      }
    }
  } catch {
    // 请求层已提示错误
  } finally {
    upstreamLoading.value = false;
  }
}

function prefillRemotePackageForm() {
  const tpl = templates.value.find((t) => t.id === offeringForm.planTemplateId);
  let regName = "";
  let codePart = "PACK";
  if (offeringForm.scopeMode === "GROUP") {
    const grp = regionGroups.value.find((g) => g.id === offeringForm.regionGroupId);
    regName = grp ? (grp.nameZh || "") : "";
    codePart = grp && grp.code ? grp.code.toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, 8) : "GRP";
  } else if (offeringForm.scopeMode === "MULTI") {
    const codes = (offeringForm.regionCodes || []).map((c) => String(c).toUpperCase());
    const matched = codes.map((c) => regions.value.find((r) => r.code === c)).filter(Boolean);
    regName = matched.slice(0, 3).map((r) => r.name).join("");
    codePart = codes.slice(0, 3).join("") || "MULTI";
  } else {
    const reg = regions.value.find((r) => r.regionId === offeringForm.regionId);
    regName = reg ? (reg.name || reg.nameZh || "") : "";
    codePart = reg && reg.code ? reg.code.toUpperCase() : "PACK";
  }
  if (tpl) {
    const mb = tpl.dataQuotaBytes ? Math.max(1, Math.round(tpl.dataQuotaBytes / (1024 * 1024))) : 1024;
    remoteCreateForm.dataMb = mb;
    remoteCreateForm.validityDays = tpl.validityDays || 7;
    remoteCreateForm.name = regName ? `轻游${regName}${tpl.name}` : `轻游${tpl.name}`;
    const gbOrMb = mb >= 1024 && mb % 1024 === 0 ? `${mb / 1024}G` : `${mb}M`;
    remoteCreateForm.codeSuffix = `${codePart}-${tpl.validityDays || 7}D-${gbOrMb}`.slice(0, 20);
  }
}

function toggleRemoteCreate() {
  showRemoteCreate.value = !showRemoteCreate.value;
  if (showRemoteCreate.value) prefillRemotePackageForm();
}

function toggleProfileCreate() {
  showProfileCreate.value = !showProfileCreate.value;
  if (showProfileCreate.value && !profileCreateForm.name.trim()) {
    const product = products.value.find((p) => p.id === offeringForm.cardProductId);
    profileCreateForm.pvrLbl = product && product.name ? product.name : "45407_D";
    profileCreateForm.name = profileCreateForm.voice || profileCreateForm.sms ? "5G全功能漫游" : "DataOnly(5G)";
  }
}

async function handleCreateRemoteProfileOption() {
  const product = products.value.find((p) => p.id === offeringForm.cardProductId);
  if (!product) return;
  profileCreating.value = true;
  try {
    const scope = buildScopePayload();
    const res = await createSupplierRemoteProfileOption(product.supplierId, {
      name: profileCreateForm.name.trim(),
      pvrLbl: profileCreateForm.pvrLbl,
      network4g: profileCreateForm.network4g,
      network5g: profileCreateForm.network5g,
      data: profileCreateForm.data,
      voice: profileCreateForm.voice,
      sms: profileCreateForm.sms,
      areaCodes: scope.regionCodes && scope.regionCodes.length ? scope.regionCodes : ["ALL"],
    });
    if (res && res.success && res.result) {
      const created = res.result;
      remoteProfileOptions.value = [created, ...remoteProfileOptions.value.filter((o) => o.code !== created.code)];
      offeringForm.svcCode = created.code;
      showProfileCreate.value = false;
      ElMessage.success(`服务配置码已创建并填入：${created.code}`);
    }
  } catch {
    // 请求层已提示错误
  } finally {
    profileCreating.value = false;
  }
}

async function handleCreateRemotePackage() {
  const product = products.value.find((p) => p.id === offeringForm.cardProductId);
  if (!product) return;
  remoteCreating.value = true;
  try {
    const scope = buildScopePayload();
    const res = await createSupplierRemotePackage(product.supplierId, {
      codeSuffix: remoteCreateForm.codeSuffix.trim(),
      name: remoteCreateForm.name.trim(),
      dataMb: remoteCreateForm.dataMb,
      validityDays: remoteCreateForm.validityDays,
      dTrim: remoteCreateForm.dTrim,
      quotaType: remoteCreateForm.quotaType,
      fupEnabled: remoteCreateForm.fupEnabled,
      fupSpeedKbps: remoteCreateForm.fupEnabled ? remoteCreateForm.fupSpeedKbps : null,
      apnSetting: remoteCreateForm.apnSetting,
      cycleNum: remoteCreateForm.quotaType === 2 ? remoteCreateForm.cycleNum : 1,
      ...scope,
    });
    if (res && res.success && res.result) {
      const created = res.result;
      remotePackages.value = [created, ...remotePackages.value.filter((p) => p.packageCode !== created.packageCode)];
      offeringForm.upstreamPackageCode = created.packageCode;
      showRemoteCreate.value = false;
      ElMessage.success(`远端流量包已创建：${created.packageCode}`);
    }
  } catch {
    // 请求层已提示错误
  } finally {
    remoteCreating.value = false;
  }
}

function saveOffering() {
  const product = products.value.find((p) => p.id === offeringForm.cardProductId);
  const svcCode = offeringForm.kind === "BASE" && offeringForm.svcCode ? offeringForm.svcCode.trim() : "";
  const upstreamPayload = svcCode ? { svcCode } : null;
  const scope = buildScopePayload();
  run(() => createOffering({
    cardProductId: offeringForm.cardProductId,
    ...scope,
    planTemplateId: offeringForm.planTemplateId,
    kind: offeringForm.kind,
    supplierId: product.supplierId,
    upstreamPackageCode: offeringForm.upstreamPackageCode.trim(),
    svcCode: svcCode || null,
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

watch(() => route.query.tab, (val) => {
  syncTabFromQuery(val);
  loadTab();
});

onMounted(() => {
  syncTabFromQuery(route.query.tab);
  loadTab();
});

onActivated(() => {
  syncTabFromQuery(route.query.tab);
  loadTab();
});
</script>

<style scoped>
.liroam-hint { margin-left: 10px; font-size: 12px; line-height: 1.6; color: var(--el-text-color-secondary); }
.liroam-sub-hint { margin-top: 4px; font-size: 12px; line-height: 1.5; color: var(--el-text-color-secondary); }
.liroam-remote-create-box {
  width: 100%;
  margin-top: 10px;
  padding: 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: var(--el-fill-color-light);
}
.liroam-advanced-box {
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed var(--el-border-color);
}
</style>
