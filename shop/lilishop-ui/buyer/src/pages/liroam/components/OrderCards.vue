<template>
  <div v-if="cards.length" class="liroam-order-cards">
    <h3>卡与交码</h3>
    <div v-for="card in cards" :key="card.id" class="order-card">
      <div class="order-card__main">
        <div class="order-card__title">
          <span class="order-card__name">{{ card.displayName || "旅行卡" }}</span>
          <span class="order-card__status">{{ card.statusText || card.status }}</span>
          <span v-if="card.refundHold" class="order-card__hold">售后处理中</span>
        </div>
        <div class="order-card__meta">
          <span>卡号 {{ card.cardNo }}</span>
          <span v-if="card.usageRegionName">{{ card.usageRegionName }}</span>
          <span v-if="cardFormText(card)">{{ cardFormText(card) }}</span>
          <span v-if="card.iccidLast4">尾号 {{ card.iccidLast4 }}</span>
          <span>流量剩余 {{ card.remainingText || "—" }}</span>
          <span>到期 {{ card.expiresText || "—" }}</span>
        </div>
      </div>
      <div class="order-card__actions">
        <el-button v-if="!card.kycBlocking" size="small" type="primary" plain @click="openCredential(card)">{{ credentialLabel(card) }}</el-button>
        <el-button size="small" @click="openDetail(card)">卡详情</el-button>
      </div>
    </div>
    <CredentialDialog
      v-if="activeCard"
      v-model="credentialVisible"
      :card-id="activeCard.id"
      :physical="activeCard.form === 'PHYSICAL'"
      :guide="activeCard.formGuide || ''"
    />
  </div>
</template>

<script setup>
import { ref, watch } from "vue";
import { useRouter } from "vue-router";
import { listMyCards } from "@/api/liroam";
import { cardFormText, credentialLabel, listOf } from "@/utils/liroam";
import CredentialDialog from "./CredentialDialog.vue";

const props = defineProps({ orderSn: { type: String, default: "" } });
const router = useRouter();
const cards = ref([]);
const activeCard = ref(null);
const credentialVisible = ref(false);

async function load(orderSn) {
  cards.value = [];
  if (!orderSn) return;
  try {
    const res = await listMyCards(orderSn);
    if (orderSn === props.orderSn && res && res.success) cards.value = listOf(res.result);
  } catch {
    // 拉不到卡不影响订单详情其它部分
  }
}

function openCredential(card) {
  activeCard.value = card;
  credentialVisible.value = true;
}

function openDetail(card) {
  router.push({ name: "LiroamCardDetail", query: { id: card.id } });
}

watch(() => props.orderSn, load, { immediate: true });
</script>

<style scoped lang="scss">
.liroam-order-cards {
  h3 { margin: 0 0 12px; font-size: 16px; font-weight: 600; color: var(--el-text-color-primary); }
}

.order-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 12px 0;
  border-top: 1px solid var(--el-border-color-lighter);
  &:first-of-type { border-top: none; }
  &__title { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
  &__name { font-size: 14px; font-weight: 600; color: var(--el-text-color-primary); }
  &__status { padding: 1px 7px; border-radius: 4px; background: var(--el-color-primary-light-9); color: var(--el-color-primary); font-size: 12px; }
  &__hold { padding: 1px 7px; border-radius: 4px; background: var(--el-color-warning-light-9); color: var(--el-color-warning); font-size: 12px; }
  &__meta { display: flex; flex-wrap: wrap; gap: 4px 14px; margin-top: 6px; font-size: 12px; color: var(--el-text-color-secondary); }
  &__actions { display: flex; flex: none; gap: 8px; }
}
</style>
