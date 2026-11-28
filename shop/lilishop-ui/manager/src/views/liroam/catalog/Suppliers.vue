<template>
  <div class="search">
    <el-card>
      <div class="liroam-supplier-head">
        <span>供应商：启停、可否上架、对接的适配器与限流；新增的供应商默认停用，核对资费与套餐映射后再启用。</span>
        <div>
          <el-button @click="load">刷新</el-button>
          <el-button type="primary" @click="openCreate">新增供应商</el-button>
        </div>
      </div>
      <el-table v-loading="loading" border :data="suppliers" style="width: 100%">
        <el-table-column prop="code" label="代号" width="110" />
        <el-table-column prop="name" label="名称" min-width="160" />
        <el-table-column label="适配器" min-width="170">
          <template #default="{ row }">
            <span>{{ row.adapterKey }}</span>
            <el-tag v-if="!row.adapterWired" type="danger" size="small" class="liroam-supplier-tag">未装配</el-tag>
            <el-tag v-else-if="row.adapterSimulated" type="warning" size="small" class="liroam-supplier-tag">模拟</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="启用" width="80" align="center">
          <template #default="{ row }">
            <el-switch :model-value="row.enabled" @change="(v) => changeStatus(row, { enabled: v })" />
          </template>
        </el-table-column>
        <el-table-column label="可上架" width="80" align="center">
          <template #default="{ row }">
            <el-switch :model-value="row.listingEnabled" :disabled="!row.enabled" @change="(v) => changeStatus(row, { listingEnabled: v })" />
          </template>
        </el-table-column>
        <el-table-column label="限流（次/分钟）" width="130">
          <template #default="{ row }">{{ rateText(row) }}</template>
        </el-table-column>
        <el-table-column prop="listedSkuCount" label="在售 SKU" width="90" align="center" />
        <el-table-column label="对接人" min-width="160">
          <template #default="{ row }">
            <div>{{ row.contactName || "—" }}</div>
            <div v-if="row.contactInfo" class="liroam-supplier-sub">{{ row.contactInfo }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="settlementNote" label="结算备注" min-width="180" show-overflow-tooltip />
        <el-table-column label="操作" width="150" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="primary" @click="openSwitch(row)">切换适配器</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="formVisible" :title="form.id ? `编辑供应商 ${form.code}` : '新增供应商'" width="520px">
      <el-form label-width="110px">
        <el-form-item label="代号" required>
          <el-input v-model="form.code" :disabled="!!form.id" placeholder="如 SUP_C；大写字母开头，保存后不能改" />
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="form.name" maxlength="128" />
        </el-form-item>
        <el-form-item v-if="!form.id" label="适配器" required>
          <el-select v-model="form.adapterKey" placeholder="选择本进程已装配的适配器" style="width: 100%">
            <el-option v-for="a in adapters" :key="a.key" :label="adapterLabel(a)" :value="a.key" />
          </el-select>
        </el-form-item>
        <el-form-item label="限流">
          <el-input-number v-model="form.rateLimitPerMin" :min="1" :max="60000" :controls="false" placeholder="留空用适配器默认值" style="width: 100%" />
        </el-form-item>
        <el-form-item label="对接人">
          <el-input v-model="form.contactName" maxlength="64" />
        </el-form-item>
        <el-form-item label="联系方式">
          <el-input v-model="form.contactInfo" maxlength="255" placeholder="电话、邮箱或群号" />
        </el-form-item>
        <el-form-item label="结算备注">
          <el-input v-model="form.settlementNote" type="textarea" :rows="3" maxlength="1000" show-word-limit placeholder="结算方式、账期、对账口径" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveForm">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="switchVisible" :title="`切换适配器 ${switching.code}`" width="520px">
      <el-alert type="warning" :closable="false" show-icon class="liroam-supplier-alert">
        切换后，该供应商的开卡、交码、用量查询与加包都改由新适配器处理，已有的卡也一样。请确认新适配器对接的是同一家供应商的同一套账号。
      </el-alert>
      <el-form label-width="110px">
        <el-form-item label="当前适配器">{{ switching.adapterKey }}</el-form-item>
        <el-form-item label="切换到" required>
          <el-select v-model="switching.target" placeholder="选择本进程已装配的适配器" style="width: 100%">
            <el-option
              v-for="a in adapters"
              :key="a.key"
              :label="adapterLabel(a)"
              :value="a.key"
              :disabled="a.key === switching.adapterKey"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="输入代号确认" required>
          <el-input v-model="switching.confirmCode" :placeholder="`请输入 ${switching.code}`" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="switchVisible = false">取消</el-button>
        <el-button
          type="danger"
          :loading="saving"
          :disabled="!switching.target || switching.confirmCode.trim() !== switching.code"
          @click="saveSwitch"
        >
          确认切换
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import {
  createSupplier,
  listSupplierAdapters,
  listSuppliers,
  switchSupplierAdapter,
  updateSupplier,
  updateSupplierStatus,
} from "@/api/liroam";
import { listOf } from "@/utils/liroam";

defineOptions({ name: "liroam-suppliers" });

const loading = ref(false);
const saving = ref(false);
const suppliers = ref([]);
const adapters = ref([]);
const formVisible = ref(false);
const form = reactive(emptyForm());
const switchVisible = ref(false);
const switching = reactive({ id: null, code: "", adapterKey: "", target: "", confirmCode: "" });

function emptyForm() {
  return { id: null, code: "", name: "", adapterKey: "", rateLimitPerMin: null, contactName: "", contactInfo: "", settlementNote: "" };
}

function rateText(row) {
  if (row.rateLimitPerMin) return String(row.rateLimitPerMin);
  return row.defaultRateLimitPerMin ? `${row.defaultRateLimitPerMin}（默认）` : "—";
}

function adapterLabel(a) {
  return `${a.key}${a.simulated ? "（模拟）" : ""} · 默认 ${a.defaultRateLimitPerMin} 次/分钟`;
}

async function load() {
  loading.value = true;
  try {
    const [res, opts] = await Promise.all([listSuppliers(), listSupplierAdapters()]);
    suppliers.value = listOf(res && res.success ? res.result : null);
    adapters.value = listOf(opts && opts.success ? opts.result : null);
  } catch {
    // 请求层已提示错误
  } finally {
    loading.value = false;
  }
}

function openCreate() {
  Object.assign(form, emptyForm());
  formVisible.value = true;
}

function openEdit(row) {
  Object.assign(form, emptyForm(), {
    id: row.id,
    code: row.code,
    name: row.name,
    rateLimitPerMin: row.rateLimitPerMin ?? null,
    contactName: row.contactName || "",
    contactInfo: row.contactInfo || "",
    settlementNote: row.settlementNote || "",
  });
  formVisible.value = true;
}

async function saveForm() {
  const profile = {
    name: form.name,
    rateLimitPerMin: form.rateLimitPerMin ?? null,
    contactName: form.contactName,
    contactInfo: form.contactInfo,
    settlementNote: form.settlementNote,
  };
  saving.value = true;
  try {
    const res = form.id
      ? await updateSupplier(form.id, profile)
      : await createSupplier({ ...profile, code: form.code.trim(), adapterKey: form.adapterKey });
    if (res && res.success) {
      ElMessage.success(form.id ? "已保存" : "已新增，核对后再启用");
      formVisible.value = false;
      load();
    }
  } catch {
    // 请求层已提示错误
  } finally {
    saving.value = false;
  }
}

async function changeStatus(row, change) {
  const closing = change.enabled === false || change.listingEnabled === false;
  if (closing && row.listedSkuCount > 0) {
    const what = change.enabled === false ? "停用" : "关闭上架";
    try {
      await ElMessageBox.confirm(`${what}后，${row.code} 的 ${row.listedSkuCount} 个在售 SKU 不能再下单。`, `${what}供应商`, { type: "warning" });
    } catch {
      return;
    }
  }
  try {
    const res = await updateSupplierStatus(row.id, change);
    if (res && res.success) load();
  } catch {
    // 请求层已提示错误
  }
}

function openSwitch(row) {
  Object.assign(switching, { id: row.id, code: row.code, adapterKey: row.adapterKey, target: "", confirmCode: "" });
  switchVisible.value = true;
}

async function saveSwitch() {
  saving.value = true;
  try {
    const res = await switchSupplierAdapter(switching.id, switching.target, switching.confirmCode.trim());
    if (res && res.success) {
      ElMessage.success(`已切换到 ${switching.target}`);
      switchVisible.value = false;
      load();
    }
  } catch {
    // 请求层已提示错误
  } finally {
    saving.value = false;
  }
}

onMounted(load);
</script>

<style scoped>
.liroam-supplier-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
  color: var(--el-text-color-regular);
  font-size: 13px;
}

.liroam-supplier-tag {
  margin-left: 6px;
}

.liroam-supplier-sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.liroam-supplier-alert {
  margin-bottom: 16px;
}
</style>
