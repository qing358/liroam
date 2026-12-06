<template>
  <div class="listing-wizard">
    <el-alert v-if="loaded && !options.selfStore" type="warning" :closable="false" class="mb_10" title="先指定以哪家自营店上架">
      <div class="self-store">
        <el-select v-model="storeChoice" placeholder="选择自营店" style="width: 240px">
          <el-option v-for="s in options.selfOperatedStores" :key="s.id" :label="s.name" :value="s.id" />
        </el-select>
        <el-button type="primary" :disabled="!storeChoice" :loading="saving" @click="saveSelfStore">保存</el-button>
        <span v-if="!options.selfOperatedStores.length" class="hint">还没有营业中的自营店，请先在店铺管理里开通。</span>
      </div>
    </el-alert>
    <div v-else-if="options.selfStore" class="hint mb_10">当前上架店铺：{{ options.selfStore.name }}，可一步完成商品、套餐规格、绑定与售价设置。</div>

    <el-steps :active="step" finish-status="success" simple class="mb_10">
      <el-step title="卡产品与形态" />
      <el-step title="使用区域" />
      <el-step title="套餐与售价" />
      <el-step title="商品信息" />
    </el-steps>

    <el-form label-width="110px" class="wizard-form">
      <template v-if="step === 0">
        <el-form-item label="供应商">
          <el-select v-model="form.supplierId" placeholder="选择供应商" style="width: 320px" @change="onSupplierChange">
            <el-option v-for="s in options.suppliers" :key="s.id" :label="supplierLabel(s)" :value="s.id" :disabled="!s.enabled" />
          </el-select>
        </el-form-item>
        <el-form-item label="卡产品">
          <el-select v-model="form.cardProductId" placeholder="选择卡产品" style="width: 320px" :disabled="!form.supplierId" @change="onProductChange">
            <el-option v-for="p in supplierProducts" :key="p.id" :label="p.name" :value="p.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="形态">
          <el-radio-group v-model="form.form" :disabled="!product" @change="resetPlans">
            <el-radio v-for="f in productForms" :key="f.value" :value="f.value">{{ f.label }}</el-radio>
          </el-radio-group>
        </el-form-item>
      </template>

      <template v-if="step === 1">
        <el-form-item label="适用范围">
          <el-radio-group v-model="form.scopeMode" @change="onScopeModeChange">
            <el-radio-button value="REGION">单国家/地区</el-radio-button>
            <el-radio-button value="GROUP">多国区域组/全球</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="form.scopeMode === 'REGION'" label="使用区域">
          <el-select v-model="form.regionId" filterable placeholder="取自当前生效资费表" style="width: 320px" @change="resetPlans">
            <el-option v-for="r in regions" :key="r.regionId" :label="r.nameZh" :value="r.regionId" />
          </el-select>
        </el-form-item>
        <el-form-item v-else label="多国区域组">
          <el-select v-model="form.regionGroupId" filterable placeholder="选择多国区域组或全球" style="width: 320px" @change="resetPlans">
            <el-option v-for="g in regionGroups" :key="g.id" :label="`${g.nameZh}（${g.code}）`" :value="g.id" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="region && form.scopeMode === 'REGION'" label="说明">
          <div class="hint">
            <div v-if="region.kycRequired">该区域需实名，绑定默认提示实名，可在 SKU 绑定里改。</div>
            <div v-if="region.restrictionNote" class="note">{{ region.restrictionNote }}</div>
            <div v-if="!region.kycRequired && !region.restrictionNote">资费表未注明限制。</div>
          </div>
        </el-form-item>
      </template>

      <template v-if="step === 2">
        <div class="hint mb_10">每个勾选的套餐生成一个规格；如需更多套餐请先在套餐映射中添加。</div>
        <el-table v-loading="loading" border :data="plans" style="width: 100%">
          <el-table-column width="55" align="center">
            <template #default="{ row }">
              <el-checkbox v-model="row.selected" :disabled="row.bound" />
            </template>
          </el-table-column>
          <el-table-column prop="planName" label="套餐" min-width="160" show-overflow-tooltip />
          <el-table-column label="额度" min-width="180">
            <template #default="{ row }">{{ planQuotaText(row) }}</template>
          </el-table-column>
          <el-table-column label="类型" width="90">
            <template #default="{ row }">{{ row.kind === "TOP_UP" ? "加油包" : "首购" }}</template>
          </el-table-column>
          <el-table-column label="售价（元）" width="170">
            <template #default="{ row }">
              <span v-if="row.bound" class="hint">已有商品</span>
              <el-input-number v-else v-model="row.priceYuan" :min="0.01" :precision="2" :step="1" :disabled="!row.selected" controls-position="right" />
            </template>
          </el-table-column>
        </el-table>
      </template>

      <template v-if="step === 3">
        <el-form-item label="商品标题">
          <el-input v-model="form.goodsName" maxlength="60" show-word-limit style="width: 480px" />
        </el-form-item>
        <el-form-item label="分类">
          <el-cascader v-model="form.category" :options="categories" :props="{ value: 'id', label: 'name', children: 'children' }"
            placeholder="选择三级分类" style="width: 480px" />
        </el-form-item>
        <el-form-item label="卖点">
          <el-input v-model="form.sellingPoint" maxlength="60" style="width: 480px" />
        </el-form-item>
        <el-form-item label="商品图">
          <upload-pic-thumb v-model="form.images" :limit="5" />
        </el-form-item>
        <el-form-item label="详情">
          <el-input v-model="form.intro" type="textarea" :rows="4" style="width: 480px" placeholder="请填写购买与安装须知，使用区域说明将自动展示" />
        </el-form-item>
        <el-form-item v-if="form.form === 'PHYSICAL'" label="运费模板">
          <el-select v-model="form.freightTemplateId" placeholder="选择运费模板" style="width: 320px">
            <el-option v-for="t in options.freightTemplates" :key="t.id" :label="t.name" :value="t.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="保存后">
          <el-switch v-model="form.listNow" active-text="立即上架" inactive-text="先存草稿" />
        </el-form-item>
      </template>
    </el-form>

    <div class="actions">
      <el-button v-if="step > 0" @click="step -= 1">上一步</el-button>
      <el-button v-if="step < 3" type="primary" :disabled="!stepReady" @click="next">下一步</el-button>
      <el-button v-else type="primary" :disabled="!submitReady" :loading="saving" @click="submit">{{ form.listNow ? "保存并上架" : "保存草稿" }}</el-button>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import { getCategoryTree } from "@/api/goods";
import {
  getListingOptions, listCatalogCardProducts, listDestinationGroups, listListingPlans, listListingRegions, publishListing, setListingSelfStore,
} from "@/api/liroam";
import { CARD_FORMS, listOf, offeringScopePayload, planQuotaText, yuanToFen } from "@/utils/liroam";
import uploadPicThumb from "@/components/lili/upload-pic-thumb.vue";

const emit = defineEmits(["published"]);

const loaded = ref(false);
const loading = ref(false);
const saving = ref(false);
const step = ref(0);
const options = reactive({ selfStore: null, selfOperatedStores: [], freightTemplates: [], suppliers: [] });
const storeChoice = ref("");
const products = ref([]);
const regions = ref([]);
const regionGroups = ref([]);
const plans = ref([]);
const categories = ref([]);
const form = reactive(blankForm());

function blankForm() {
  return {
    requestKey: crypto.randomUUID(), supplierId: null, cardProductId: null, form: "",
    scopeMode: "REGION", regionId: null, regionGroupId: null, goodsName: "", category: [],
    sellingPoint: "", images: [], intro: "", freightTemplateId: "", listNow: true,
  };
}

const supplierProducts = computed(() => products.value.filter((p) => p.supplierId === form.supplierId));
const product = computed(() => products.value.find((p) => p.id === form.cardProductId) || null);
const productForms = computed(() => {
  const allowed = (product.value?.allowedForms || "").split(",").map((f) => f.trim());
  return CARD_FORMS.filter((f) => allowed.includes(f.value));
});
const region = computed(() => regions.value.find((r) => r.regionId === form.regionId) || null);
const regionGroup = computed(() => regionGroups.value.find((g) => g.id === form.regionGroupId) || null);
const chosen = computed(() => plans.value.filter((p) => p.selected && !p.bound));

const stepReady = computed(() => {
  if (step.value === 0) return Boolean(form.supplierId && form.cardProductId && form.form);
  if (step.value === 1) return form.scopeMode === "GROUP" ? Boolean(form.regionGroupId) : Boolean(form.regionId);
  return chosen.value.length > 0 && chosen.value.every((p) => p.priceYuan > 0);
});
const submitReady = computed(() => Boolean(options.selfStore && form.goodsName.trim() && form.category.length
  && (form.form !== "PHYSICAL" || form.freightTemplateId)));

function supplierLabel(s) {
  if (!s.enabled) return `${s.name}（已停用）`;
  return s.listingEnabled ? s.name : `${s.name}（未开放上架，只能存草稿）`;
}

async function call(api, apply) {
  try {
    const res = await api();
    if (res && res.success) apply(res.result);
    return res && res.success;
  } catch {
    // 请求层已提示错误
    return false;
  }
}

function loadOptions() {
  return call(getListingOptions, (r) => Object.assign(options, r));
}

function onSupplierChange() {
  form.cardProductId = null;
  onProductChange();
}

function onProductChange() {
  form.form = productForms.value.length === 1 ? productForms.value[0].value : "";
  form.regionId = null;
  form.regionGroupId = null;
  regions.value = [];
  resetPlans();
}

function onScopeModeChange() {
  form.regionId = null;
  form.regionGroupId = null;
  resetPlans();
}

function resetPlans() {
  plans.value = [];
}

async function next() {
  loading.value = true;
  try {
    if (step.value === 0) {
      await Promise.all([
        call(() => listListingRegions(form.cardProductId), (r) => { regions.value = listOf(r); }),
        call(() => listDestinationGroups(), (r) => { regionGroups.value = listOf(r); }),
      ]);
    }
    if (step.value === 1) {
      const scope = offeringScopePayload(form);
      await call(() => listListingPlans(form.cardProductId, scope, form.form), (r) => {
        plans.value = listOf(r).map((p) => ({ ...p, selected: false, priceYuan: null }));
      });
    }
    if (step.value === 2 && !form.goodsName) {
      const formLabel = productForms.value.find((f) => f.value === form.form)?.label || "";
      const scopeName = form.scopeMode === "GROUP" ? (regionGroup.value?.nameZh || "") : (region.value?.nameZh || "");
      form.goodsName = `${scopeName} ${formLabel}`.trim();
    }
  } finally {
    loading.value = false;
  }
  step.value += 1;
}

async function saveSelfStore() {
  saving.value = true;
  try {
    if (await call(() => setListingSelfStore(storeChoice.value), () => {})) {
      ElMessage.success("已指定自营店");
      await loadOptions();
    }
  } finally {
    saving.value = false;
  }
}

async function submit() {
  saving.value = true;
  try {
    const scope = offeringScopePayload(form);
    const body = {
      requestKey: form.requestKey, supplierId: form.supplierId, cardProductId: form.cardProductId, ...scope, form: form.form,
      plans: chosen.value.map((p) => ({ offeringId: p.offeringId, priceFen: yuanToFen(p.priceYuan) })),
      goodsName: form.goodsName.trim(), categoryPath: form.category.join(","), sellingPoint: form.sellingPoint, intro: form.intro,
      images: listOf(form.images), freightTemplateId: form.form === "PHYSICAL" ? form.freightTemplateId : null, listNow: form.listNow,
    };
    await call(() => publishListing(body), (result) => {
      ElMessage.success(form.listNow ? `已上架 ${result.skus.length} 个套餐` : `已存草稿 ${result.skus.length} 个套餐`);
      Object.assign(form, blankForm());
      plans.value = [];
      regions.value = [];
      step.value = 0;
      emit("published", result);
    });
  } finally {
    saving.value = false;
  }
}

onMounted(async () => {
  await Promise.all([
    loadOptions(),
    call(listCatalogCardProducts, (r) => { products.value = listOf(r); }),
    call(getCategoryTree, (r) => { categories.value = listOf(r); }),
  ]);
  loaded.value = true;
});
</script>

<style scoped>
.hint { font-size: 12px; line-height: 1.6; color: var(--el-text-color-secondary); }
.note { white-space: pre-line; }
.self-store { display: flex; gap: 10px; align-items: center; margin-top: 6px; }
.wizard-form { min-height: 220px; }
.actions { display: flex; gap: 10px; justify-content: flex-end; margin-top: 16px; }
</style>
