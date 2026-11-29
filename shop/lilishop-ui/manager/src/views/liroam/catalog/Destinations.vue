<template>
  <div class="search">
    <el-card class="liroam-dest-block">
      <div class="liroam-dest-head">
        <span>热门目的地按先后排在买家站列表前面；没有在售套餐的代码仍会保存，但买家端不标热门。改完约 60 秒内缓存生效。</span>
        <div>
          <el-button @click="loadHot">刷新</el-button>
          <el-button type="primary" :loading="savingHot" @click="saveHot">保存热门排序</el-button>
        </div>
      </div>
      <el-table v-loading="hotLoading" border :data="hotRows" row-key="code" style="width: 100%; margin-bottom: 12px">
        <el-table-column label="顺序" width="72" align="center">
          <template #default="{ $index }">{{ $index + 1 }}</template>
        </el-table-column>
        <el-table-column prop="code" label="代码" width="100" />
        <el-table-column prop="nameZh" label="名称" min-width="140" />
        <el-table-column prop="kind" label="类型" width="120" />
        <el-table-column label="在售" width="72" align="center">
          <template #default="{ row }">
            <el-tag :type="row.onSale ? 'success' : 'info'" size="small">{{ row.onSale ? "是" : "否" }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="160" align="center">
          <template #default="{ row, $index }">
            <el-button link type="primary" :disabled="$index === 0" @click="moveHot($index, -1)">上移</el-button>
            <el-button link type="primary" :disabled="$index === hotRows.length - 1" @click="moveHot($index, 1)">下移</el-button>
            <el-button link type="danger" @click="removeHot(row.code)">移除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="liroam-dest-add-hot">
        <el-select v-model="hotPick" filterable clearable placeholder="添加国家或区域组代码" style="width: 280px">
          <el-option-group label="国家 / 地区">
            <el-option v-for="r in regionOptions" :key="'r-' + r.code" :label="`${r.code} · ${r.nameZh}`" :value="r.code" />
          </el-option-group>
          <el-option-group label="区域组">
            <el-option v-for="g in groups" :key="'g-' + g.code" :label="`${g.code} · ${g.nameZh}`" :value="g.code" />
          </el-option-group>
        </el-select>
        <el-button class="liroam-dest-add-btn" @click="addHot">添加</el-button>
        <el-button link type="danger" @click="clearHot">清空</el-button>
      </div>
    </el-card>

    <el-card>
      <div class="liroam-dest-head">
        <span>区域组用于多国 / 全球套餐的目的地展示与搜索；至少两个成员，代码保存后不可改。</span>
        <div>
          <el-button @click="loadGroups">刷新</el-button>
          <el-button type="primary" @click="openCreate">新建区域组</el-button>
        </div>
      </div>
      <el-table v-loading="groupLoading" border :data="groups" style="width: 100%">
        <el-table-column prop="code" label="代码" width="110" />
        <el-table-column prop="nameZh" label="中文名" min-width="120" />
        <el-table-column prop="kind" label="类型" width="120" />
        <el-table-column prop="nameEn" label="英文名" min-width="120" show-overflow-tooltip />
        <el-table-column label="成员" min-width="160">
          <template #default="{ row }">{{ (row.regionCodes || []).join("、") }}</template>
        </el-table-column>
        <el-table-column prop="listedSkuCount" label="在售 SKU" width="96" align="center" />
        <el-table-column label="操作" width="88" fixed="right" align="center">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="formVisible" :title="form.id ? `编辑区域组 ${form.code}` : '新建区域组'" width="560px">
      <el-form label-width="110px">
        <el-form-item v-if="!form.id" label="代码" required>
          <el-input v-model="form.code" placeholder="如 SEA；大写字母与数字，最长 32 位" maxlength="32" />
        </el-form-item>
        <el-form-item label="中文名" required>
          <el-input v-model="form.nameZh" maxlength="128" />
        </el-form-item>
        <el-form-item label="类型" required>
          <el-select v-model="form.kind" style="width: 100%">
            <el-option label="多国区域组" value="REGION_GROUP" />
            <el-option label="全球" value="GLOBAL" />
          </el-select>
        </el-form-item>
        <el-form-item label="英文名">
          <el-input v-model="form.nameEn" maxlength="128" />
        </el-form-item>
        <el-form-item label="大洲">
          <el-input v-model="form.continent" maxlength="32" placeholder="与使用区域大洲标签一致，如 亚洲" />
        </el-form-item>
        <el-form-item label="搜索别名">
          <el-select v-model="form.aliases" multiple filterable allow-create default-first-option placeholder="拼音或俗称，回车添加" style="width: 100%" />
        </el-form-item>
        <el-form-item label="成员" required>
          <el-select v-model="form.regionCodes" multiple filterable placeholder="至少选两个国家 / 地区" style="width: 100%">
            <el-option v-for="r in regionOptions" :key="r.code" :label="`${r.code} · ${r.nameZh}`" :value="r.code" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingGroup" @click="saveGroup">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import {
  createDestinationGroup,
  listDestinationGroups,
  listDestinationRegions,
  listHotDestinations,
  saveHotDestinations,
  updateDestinationGroup,
} from "@/api/liroam";
import { listOf } from "@/utils/liroam";

defineOptions({ name: "liroam-destinations" });

const groupLoading = ref(false);
const hotLoading = ref(false);
const savingGroup = ref(false);
const savingHot = ref(false);
const regions = ref([]);
const groups = ref([]);
const hotRows = ref([]);
const hotPick = ref("");
const formVisible = ref(false);
const form = reactive(emptyForm());

const regionOptions = computed(() => regions.value);

function emptyForm() {
  return {
    id: null,
    code: "",
    nameZh: "",
    kind: "REGION_GROUP",
    nameEn: "",
    continent: "",
    aliases: [],
    regionCodes: [],
  };
}

async function loadRegions() {
  try {
    const res = await listDestinationRegions();
    regions.value = listOf(res && res.success ? res.result : null);
  } catch {
    // 请求层已提示
  }
}

async function loadGroups() {
  groupLoading.value = true;
  try {
    const res = await listDestinationGroups();
    groups.value = listOf(res && res.success ? res.result : null);
  } catch {
    // 请求层已提示
  } finally {
    groupLoading.value = false;
  }
}

async function loadHot() {
  hotLoading.value = true;
  try {
    const res = await listHotDestinations();
    hotRows.value = listOf(res && res.success ? res.result : null);
  } catch {
    // 请求层已提示
  } finally {
    hotLoading.value = false;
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
    nameZh: row.nameZh,
    kind: row.kind || "REGION_GROUP",
    nameEn: row.nameEn || "",
    continent: row.continent || "",
    aliases: [...(row.aliases || [])],
    regionCodes: [...(row.regionCodes || [])],
  });
  formVisible.value = true;
}

function groupBody() {
  return {
    code: form.code.trim(),
    nameZh: form.nameZh,
    kind: form.kind,
    nameEn: form.nameEn || null,
    continent: form.continent || null,
    aliases: form.aliases,
    regionCodes: form.regionCodes,
  };
}

async function saveGroup() {
  savingGroup.value = true;
  try {
    const body = groupBody();
    const res = form.id ? await updateDestinationGroup(form.id, body) : await createDestinationGroup(body);
    if (res && res.success) {
      ElMessage.success("已保存");
      formVisible.value = false;
      await loadGroups();
      await loadHot();
    }
  } catch {
    // 请求层已提示
  } finally {
    savingGroup.value = false;
  }
}

function moveHot(index, delta) {
  const next = [...hotRows.value];
  const j = index + delta;
  [next[index], next[j]] = [next[j], next[index]];
  hotRows.value = next;
}

function removeHot(code) {
  hotRows.value = hotRows.value.filter((r) => r.code !== code);
}

function addHot() {
  const code = (hotPick.value || "").trim().toUpperCase();
  if (!code) return;
  if (hotRows.value.some((r) => r.code === code)) {
    ElMessage.warning("已在列表里");
    return;
  }
  const region = regions.value.find((r) => r.code === code);
  const group = groups.value.find((g) => g.code === code);
  if (!region && !group) {
    ElMessage.error("代码不存在");
    return;
  }
  hotRows.value = [
    ...hotRows.value,
    {
      code,
      nameZh: region ? region.nameZh : group.nameZh,
      kind: region ? "COUNTRY" : group.kind,
      onSale: false,
    },
  ];
  hotPick.value = "";
}

function clearHot() {
  hotRows.value = [];
}

async function saveHot() {
  savingHot.value = true;
  try {
    const res = await saveHotDestinations(hotRows.value.map((r) => r.code));
    if (res && res.success) {
      ElMessage.success("已保存热门目的地");
      hotRows.value = listOf(res.result);
    }
  } catch {
    // 请求层已提示
  } finally {
    savingHot.value = false;
  }
}

onMounted(async () => {
  await loadRegions();
  await Promise.all([loadGroups(), loadHot()]);
});
</script>

<style scoped>
.liroam-dest-block {
  margin-bottom: 16px;
}

.liroam-dest-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
  color: var(--el-text-color-regular);
  font-size: 13px;
  gap: 12px;
}

.liroam-dest-add-hot {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.liroam-dest-add-btn {
  margin-left: 4px;
}
</style>