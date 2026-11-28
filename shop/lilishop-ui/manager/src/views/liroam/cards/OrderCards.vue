<template>
  <el-card v-if="cards.length" shadow="never">
    <template #header>
      <div class="liroam-order-cards-title">
        <span>卡与交码</span>
        <el-tag size="small" type="info" effect="plain" round>共 {{ total }} 张</el-tag>
      </div>
    </template>
    <el-table :data="cards" border size="small" style="width: 100%">
      <el-table-column prop="cardNo" label="卡号" min-width="160" show-overflow-tooltip />
      <el-table-column prop="productName" label="产品" min-width="140" show-overflow-tooltip />
      <el-table-column prop="usageRegionName" label="使用区域" min-width="100" show-overflow-tooltip />
      <el-table-column label="形态" width="80">
        <template #default="{ row }">{{ cardFormText(row) }}</template>
      </el-table-column>
      <el-table-column label="状态" min-width="130">
        <template #default="{ row }">
          {{ pick(row, "statusText", "status") }}
          <el-tag v-if="row.refundHold" type="warning" size="small">售后中</el-tag>
          <el-tag v-if="row.kycBlocking" type="danger" size="small">待实名</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="iccidLast4" label="ICCID 尾号" width="100" />
      <el-table-column prop="remainingText" label="剩余" min-width="100" show-overflow-tooltip />
      <el-table-column prop="expiresText" label="到期" min-width="130" show-overflow-tooltip />
      <el-table-column prop="supplierCode" label="供应商" width="110" show-overflow-tooltip />
      <el-table-column label="操作" width="110" align="center">
        <template #default="{ row }">
          <el-button link type="primary" @click="openLedger(row)">去卡台账</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>
</template>

<script setup>
import { ref, watch } from "vue";
import { useRouter } from "vue-router";
import { listCards } from "@/api/liroam";
import { cardFormText, pageOf, pick } from "@/utils/liroam";

const props = defineProps({ orderSn: { type: String, default: "" } });
const router = useRouter();
const cards = ref([]);
const total = ref(0);

async function load(orderSn) {
  cards.value = [];
  total.value = 0;
  if (!orderSn) return;
  try {
    const res = await listCards({ orderSn, pageNumber: 1, pageSize: 100 });
    if (orderSn !== props.orderSn) return;
    const page = pageOf(res && res.success ? res.result : null);
    cards.value = page.records;
    total.value = page.total;
  } catch {
    // 非旅行卡订单或无权限时不显示本区块
  }
}

function openLedger(row) {
  router.push({ name: "liroamCards", query: { keyword: row.cardNo } });
}

watch(() => props.orderSn, load, { immediate: true });
</script>

<style lang="scss" scoped>
.liroam-order-cards-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 600;
}
</style>
