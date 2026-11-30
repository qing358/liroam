<template>
  <div class="search lr-payment-routing">
    <el-card class="lr-header-card">
      <div class="lr-header-bar">
        <div>
          <div class="lr-page-title">支付通道与路由管控</div>
          <div class="lr-page-subtitle">
            统一管理央行持牌一清聚合收单（拉卡拉）与微信支付、支付宝官方直连通道，按终端与支付方式实时切换收单路由，全链路记录支付尝试与原路退审计流水。
          </div>
        </div>
        <div class="lr-header-actions">
          <el-button :loading="loadingAll" @click="refreshAll">刷新数据</el-button>
        </div>
      </div>

      <el-tabs v-model="activeTab" class="mt_10" @tab-change="onTabChange">
        <!-- Tab 1: 支付通道配置与网关连通性探测 -->
        <el-tab-pane label="支付通道与网关探测" name="channels">
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="合规清算说明：拉卡拉为中国人民银行持牌支付机构（一清合规聚合收单），覆盖微信支付、支付宝与云闪付，资金经央行与银联或网联备付金监管直清公司对公账户；平台同时保留微信官方直连与支付宝官方直连能力，支持平滑切流与应急回退。"
            class="mb_12"
          />

          <div v-loading="channelsLoading" class="lr-channel-grid">
            <div v-for="ch in channels" :key="ch.channelCode" class="lr-channel-card">
              <div class="lr-channel-top">
                <div class="lr-channel-title-row">
                  <span class="lr-channel-name">{{ ch.displayName }}</span>
                  <span class="lr-channel-code">{{ ch.channelCode }}</span>
                  <el-tag size="small" :type="badgeOf(ch).tagType">{{ badgeOf(ch).qualification }}</el-tag>
                </div>
                <div class="lr-channel-status-row">
                  <el-tag size="small" :type="ch.enabled ? 'success' : 'info'">
                    {{ ch.enabled ? "已启用" : "已停用" }}
                  </el-tag>
                  <el-tag size="small" :type="ch.ready ? 'success' : 'warning'">
                    {{ ch.ready ? "就绪可切流" : "待完备" }}
                  </el-tag>
                </div>
              </div>

              <div class="lr-channel-note">{{ badgeOf(ch).note }}</div>

              <div class="lr-meta-list">
                <div class="lr-meta-item">
                  <span class="lr-meta-label">支持方式</span>
                  <span class="lr-meta-val">{{ formatMethods(ch.supportedMethods) }}</span>
                </div>
                <div class="lr-meta-item">
                  <span class="lr-meta-label">覆盖终端</span>
                  <span class="lr-meta-val">{{ formatTerminals(ch.supportedTerminals) }}</span>
                </div>
                <div v-if="ch.config && ch.config.merchantNo" class="lr-meta-item">
                  <span class="lr-meta-label">商户号 / 终端号</span>
                  <span class="lr-meta-val lr-mono">{{ ch.config.merchantNo }} / {{ ch.config.termNo || "-" }}</span>
                </div>
                <div v-if="ch.config && ch.config.baseUrl" class="lr-meta-item">
                  <span class="lr-meta-label">网关地址</span>
                  <span class="lr-meta-val lr-mono">{{ ch.config.baseUrl }}</span>
                </div>
                <div v-if="hasSecretKeys(ch)" class="lr-meta-item">
                  <span class="lr-meta-label">密钥状态</span>
                  <span class="lr-meta-val">
                    <span
                      v-for="sf in secretFieldsOf(ch)"
                      :key="sf.key"
                      class="lr-secret-pill"
                    >
                      {{ sf.label }}：{{ isSecretConfigured(ch, sf.key) ? (secretMaskOf(ch, sf.key) || "已加密落库") : "未配置" }}
                    </span>
                  </span>
                </div>
                <div class="lr-meta-item">
                  <span class="lr-meta-label">就绪诊断</span>
                  <span class="lr-meta-val">{{ ch.readinessMessage || "-" }}</span>
                </div>
                <div class="lr-meta-item">
                  <span class="lr-meta-label">最近探测</span>
                  <span class="lr-meta-val">
                    <template v-if="probeRecords[ch.channelCode]">
                      <el-tag size="small" :type="probeRecords[ch.channelCode].tagType" class="mr_6">
                        {{ probeRecords[ch.channelCode].codeText }}
                      </el-tag>
                      <span>耗时 {{ probeRecords[ch.channelCode].elapsedText }}，{{ probeRecords[ch.channelCode].summary }}（{{ probeRecords[ch.channelCode].checkedAtText }}）</span>
                    </template>
                    <template v-else-if="ch.lastProbeAt">
                      <el-tag size="small" :type="ch.lastProbeOk ? 'success' : 'danger'" class="mr_6">
                        {{ ch.lastProbeOk ? "探测通过" : "探测异常" }}
                      </el-tag>
                      <span>{{ ch.lastProbeMessage || "-" }}（{{ formatUtc8Time(ch.lastProbeAt) }}）</span>
                    </template>
                    <template v-else>尚未执行探测</template>
                  </span>
                </div>
              </div>

              <div class="lr-channel-footer">
                <el-switch
                  :model-value="ch.enabled"
                  :loading="Boolean(togglingMap[ch.channelCode])"
                  active-text="启用通道"
                  inactive-text="停用"
                  @change="(val) => handleQuickToggle(ch, val)"
                />
                <div class="lr-btn-group">
                  <el-button
                    size="small"
                    :loading="Boolean(probingMap[ch.channelCode])"
                    @click="handleProbe(ch)"
                  >
                    网关连通性探测
                  </el-button>
                  <el-button
                    size="small"
                    type="primary"
                    @click="openEditChannel(ch)"
                  >
                    配置参数与密钥
                  </el-button>
                </div>
              </div>
            </div>
          </div>
        </el-tab-pane>

        <!-- Tab 2: 终端 x 支付方式路由矩阵 -->
        <el-tab-pane label="终端与支付方式路由矩阵" name="routes">
          <el-alert
            type="warning"
            :closable="false"
            show-icon
            title="路由切换对新发起支付立即生效；已支付订单发生售后退款时，系统自动锁定原支付尝试通道（商户号、终端号与流水号）原路退回，不受后续切流影响。"
            class="mb_12"
          />

          <el-table v-loading="routesLoading" border :data="matrixRows" style="width: 100%">
            <el-table-column label="支付方式" width="140" fixed="left">
              <template #default="{ row }">
                <div class="lr-method-cell">
                  <span class="lr-method-title">{{ row.paymentMethodLabel }}</span>
                  <span class="lr-method-code">{{ row.paymentMethod }}</span>
                </div>
              </template>
            </el-table-column>

            <el-table-column
              v-for="term in PAYMENT_TERMINALS"
              :key="term.value"
              :label="`${term.label} (${term.value})`"
              min-width="230"
            >
              <template #default="{ row }">
                <div v-if="row.cells[term.value].forbidden" class="lr-forbidden-cell">
                  <el-tag size="small" type="info">平台规范禁用</el-tag>
                  <div class="lr-forbidden-tip">微信小程序内不支持调起支付宝或云闪付</div>
                </div>
                <div v-else class="lr-route-cell">
                  <div class="lr-route-switch-row">
                    <el-switch
                      v-model="row.cells[term.value].enabled"
                      size="small"
                      active-text="开放收单"
                      inactive-text="关闭"
                    />
                  </div>
                  <el-select
                    v-model="row.cells[term.value].channelCode"
                    size="small"
                    style="width: 100%"
                    placeholder="选择承载通道"
                  >
                    <el-option
                      v-for="opt in row.cells[term.value].options"
                      :key="opt.channelCode"
                      :label="opt.selectable ? opt.displayName : `${opt.displayName}（${opt.reason}）`"
                      :value="opt.channelCode"
                      :disabled="!opt.selectable"
                    />
                  </el-select>
                  <div v-if="selectedOptionWarning(row.cells[term.value])" class="lr-cell-warn">
                    {{ selectedOptionWarning(row.cells[term.value]) }}
                  </div>
                </div>
              </template>
            </el-table-column>
          </el-table>

          <div class="lr-matrix-footer mt_12">
            <div class="liroam-hint">
              未启用或未通过凭证完备校验的通道自动置灰禁止切流；余额支付（WALLET）前台可见性同时受系统功能开关预存款控制。
            </div>
            <div class="lr-btn-group">
              <el-button :disabled="savingRoutes" @click="loadRoutesAndChannels">重置未保存修改</el-button>
              <el-button type="primary" :loading="savingRoutes" @click="handleSaveRoutes">保存路由矩阵</el-button>
            </div>
          </div>
        </el-tab-pane>

        <!-- Tab 3: 支付尝试与原路退审计明细 -->
        <el-tab-pane label="支付尝试与原路退审计明细" name="attempts">
          <div class="lr-audit-toolbar mb_12">
            <el-radio-group v-model="auditMode" size="default" @change="reloadAudit">
              <el-radio-button value="PAY">支付尝试明细</el-radio-button>
              <el-radio-button value="REFUND">原路退款明细</el-radio-button>
            </el-radio-group>

            <el-form inline class="lr-audit-filters">
              <el-form-item label="订单号">
                <el-input
                  v-model="auditFilters.orderSn"
                  clearable
                  placeholder="商城订单号 O..."
                  style="width: 170px"
                  @keyup.enter="reloadAudit"
                />
              </el-form-item>
              <el-form-item v-if="auditMode === 'PAY'" label="交易单号">
                <el-input
                  v-model="auditFilters.tradeSn"
                  clearable
                  placeholder="交易号 T..."
                  style="width: 160px"
                  @keyup.enter="reloadAudit"
                />
              </el-form-item>
              <el-form-item v-else label="售后单号">
                <el-input
                  v-model="auditFilters.afterSaleSn"
                  clearable
                  placeholder="售后单号 A..."
                  style="width: 160px"
                  @keyup.enter="reloadAudit"
                />
              </el-form-item>
              <el-form-item label="通道">
                <el-select v-model="auditFilters.channelCode" clearable placeholder="全部通道" style="width: 150px" @change="reloadAudit">
                  <el-option v-for="ch in channels" :key="ch.channelCode" :label="ch.displayName" :value="ch.channelCode" />
                </el-select>
              </el-form-item>
              <el-form-item label="状态">
                <el-select v-model="auditFilters.status" clearable placeholder="全部状态" style="width: 140px" @change="reloadAudit">
                  <el-option
                    v-for="st in (auditMode === 'PAY' ? ATTEMPT_STATUSES : REFUND_ATTEMPT_STATUSES)"
                    :key="st.value"
                    :label="st.label"
                    :value="st.value"
                  />
                </el-select>
              </el-form-item>
              <el-form-item>
                <el-button type="primary" :loading="auditLoading" @click="reloadAudit">查询</el-button>
                <el-button @click="resetAuditFilters">清空筛选</el-button>
              </el-form-item>
            </el-form>
          </div>

          <template v-if="auditMode === 'PAY'">
            <el-table v-loading="auditLoading" border :data="attemptRecords" style="width: 100%">
              <template #empty>
                <el-empty description="暂无匹配的支付尝试审计记录" :image-size="72" />
              </template>
              <el-table-column prop="attemptNo" label="支付尝试单号" min-width="190" show-overflow-tooltip />
              <el-table-column prop="orderSnText" label="商城订单号" min-width="165" show-overflow-tooltip />
              <el-table-column prop="tradeSnText" label="交易号" min-width="150" show-overflow-tooltip />
              <el-table-column label="终端 / 方式" width="165">
                <template #default="{ row }">{{ row.terminalText }} / {{ row.paymentMethodText }}</template>
              </el-table-column>
              <el-table-column prop="channelCode" label="收单通道" width="130" />
              <el-table-column label="商户号 / 终端号" width="175" show-overflow-tooltip>
                <template #default="{ row }">{{ row.merchantNo }} / {{ row.termNo }}</template>
              </el-table-column>
              <el-table-column prop="channelLogNo" label="14 位对账流水号" min-width="155" show-overflow-tooltip />
              <el-table-column prop="channelTradeNo" label="通道交易单号" min-width="165" show-overflow-tooltip />
              <el-table-column prop="amountYuan" label="金额（元）" width="105" align="right" />
              <el-table-column label="状态" width="115" align="center">
                <template #default="{ row }">
                  <el-tag size="small" :type="row.statusTagType">{{ row.statusLabel }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="createdAtText" label="创建时间" width="195" />
            </el-table>
            <el-pagination
              v-model:current-page="auditPage"
              :page-size="auditLimit"
              :total="attemptTotal"
              layout="total, prev, pager, next"
              class="mt_10"
              @current-change="loadAudit"
            />
          </template>

          <template v-else>
            <el-table v-loading="auditLoading" border :data="refundRecords" style="width: 100%">
              <template #empty>
                <el-empty description="暂无匹配的原路退款审计记录" :image-size="72" />
              </template>
              <el-table-column prop="refundAttemptNo" label="退款尝试单号" min-width="190" show-overflow-tooltip />
              <el-table-column prop="orderSnText" label="商城订单号" min-width="165" show-overflow-tooltip />
              <el-table-column prop="afterSaleSnText" label="售后单号" min-width="160" show-overflow-tooltip />
              <el-table-column prop="originAttemptNo" label="原支付尝试单号" min-width="185" show-overflow-tooltip />
              <el-table-column prop="channelCode" label="原路退通道" width="130" />
              <el-table-column label="原商户号 / 终端号" width="175" show-overflow-tooltip>
                <template #default="{ row }">{{ row.merchantNo }} / {{ row.termNo }}</template>
              </el-table-column>
              <el-table-column prop="originLogNo" label="原支付流水号" min-width="155" show-overflow-tooltip />
              <el-table-column prop="channelRefundLogNo" label="通道退款流水号" min-width="160" show-overflow-tooltip />
              <el-table-column prop="refundYuan" label="退回金额（元）" width="120" align="right" />
              <el-table-column label="状态" width="115" align="center">
                <template #default="{ row }">
                  <el-tag size="small" :type="row.statusTagType">{{ row.statusLabel }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="createdAtText" label="发起时间" width="195" />
            </el-table>
            <el-pagination
              v-model:current-page="auditPage"
              :page-size="auditLimit"
              :total="refundTotal"
              layout="total, prev, pager, next"
              class="mt_10"
              @current-change="loadAudit"
            />
          </template>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 通道参数与加密密钥配置抽屉弹窗 -->
    <el-dialog
      v-model="editDialogVisible"
      :title="`配置通道参数：${editingChannel ? editingChannel.displayName : ''} (${editingDraft.channelCode})`"
      width="680px"
      destroy-on-close
    >
      <el-form label-width="175px">
        <el-form-item label="通道启用状态">
          <el-switch v-model="editingDraft.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>

        <template v-if="editingFields.length === 0">
          <el-alert
            type="info"
            :closable="false"
            title="当前通道无需额外商户密钥配置，可直接通过上方开关控制启停。"
          />
        </template>

        <template v-for="field in editingFields" :key="field.key">
          <!-- 非敏感配置项 -->
          <el-form-item v-if="!field.secret" :label="field.label" :required="field.required">
            <template v-if="editingDraft.channelCode === 'LAKALA' && field.key === 'baseUrl'">
              <div class="lr-preset-row">
                <el-input v-model="editingDraft.config[field.key]" :placeholder="field.placeholder" />
                <el-select
                  placeholder="快速填入环境网关"
                  style="width: 220px"
                  @change="(val) => (editingDraft.config[field.key] = val)"
                >
                  <el-option v-for="p in LAKALA_GATEWAY_PRESETS" :key="p.value" :label="p.label" :value="p.value" />
                </el-select>
              </div>
            </template>
            <template v-else>
              <el-input v-model="editingDraft.config[field.key]" :placeholder="field.placeholder" clearable />
            </template>
            <div v-if="editingDraft.channelCode === 'LAKALA' && field.key === 'subAppId'" class="liroam-hint mt_4">
              已在拉卡拉报备关联微信小程序 AppID 时填写，走原生主扫 PREORDER（wx.requestPayment）；留空则自动降级走拉卡拉聚合收银台半屏小程序（wx.openEmbeddedMiniProgram）。
            </div>
          </el-form-item>

          <!-- 敏感加密密钥项：严禁明文回显，默认留空不覆盖 -->
          <el-form-item v-else :label="field.label" :required="field.required && !isSecretConfigured(editingChannel, field.key)">
            <div class="lr-secret-box">
              <div class="lr-secret-meta">
                <el-tag size="small" :type="isSecretConfigured(editingChannel, field.key) ? 'success' : 'info'">
                  {{ isSecretConfigured(editingChannel, field.key) ? "已加密存储" : "尚未配置" }}
                </el-tag>
                <span v-if="secretMaskOf(editingChannel, field.key)" class="lr-mono lr-mask-text">
                  当前掩码：{{ secretMaskOf(editingChannel, field.key) }}
                </span>
                <el-checkbox
                  v-if="isSecretConfigured(editingChannel, field.key)"
                  v-model="editingDraft.clearSecrets[field.key]"
                  size="small"
                >
                  清空已存密钥
                </el-checkbox>
              </div>
              <el-input
                v-model="editingDraft.secrets[field.key]"
                :type="isPemField(field) ? 'textarea' : 'password'"
                :rows="isPemField(field) ? 4 : 1"
                :show-password="!isPemField(field)"
                autocomplete="new-password"
                :placeholder="
                  isSecretConfigured(editingChannel, field.key)
                    ? '留空表示保持现有加密密钥不变；如需轮换请粘贴新密钥全文'
                    : (field.placeholder || '请输入密钥或 PEM 原文')
                "
              />
            </div>
          </el-form-item>
        </template>
      </el-form>

      <template #footer>
        <el-button @click="editDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="savingChannel" @click="handleSaveChannel">保存配置</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import {
  listPaymentAttempts,
  listPaymentChannels,
  listPaymentRefundAttempts,
  listPaymentRoutes,
  probePaymentChannel,
  savePaymentRoutes,
  updatePaymentChannel,
} from "@/api/liroam";
import { labelOf } from "@/utils/liroam";
import {
  ATTEMPT_STATUSES,
  LAKALA_GATEWAY_PRESETS,
  PAYMENT_METHODS,
  PAYMENT_TERMINALS,
  REFUND_ATTEMPT_STATUSES,
  buildAttemptQueryParams,
  buildChannelUpdatePayload,
  buildRouteMatrixRows,
  channelBadgeMeta,
  createChannelDraft,
  detectZeroActiveRisk,
  formatProbeOutcome,
  formatUtc8Time,
  normalizeAttemptPage,
  normalizeRefundAttemptPage,
  resolveChannelFields,
  toSaveRoutesPayload,
} from "./payment-routing";

defineOptions({ name: "liroam-payment-routing" });

const activeTab = ref("channels");
const channelsLoading = ref(false);
const routesLoading = ref(false);
const savingRoutes = ref(false);
const channels = ref([]);
const rawRoutes = ref([]);
const matrixRows = ref([]);
const probingMap = reactive({});
const togglingMap = reactive({});
const probeRecords = reactive({});

const editDialogVisible = ref(false);
const savingChannel = ref(false);
const editingChannel = ref(null);
const editingFields = ref([]);
const editingDraft = reactive({
  channelCode: "",
  displayName: "",
  enabled: false,
  config: {},
  secrets: {},
  clearSecrets: {},
});

const auditMode = ref("PAY");
const auditLoading = ref(false);
const auditPage = ref(1);
const auditLimit = 50;
const auditFilters = reactive({
  orderSn: "",
  tradeSn: "",
  afterSaleSn: "",
  channelCode: "",
  status: "",
});
const attemptRecords = ref([]);
const attemptTotal = ref(0);
const refundRecords = ref([]);
const refundTotal = ref(0);

const loadingAll = computed(() => channelsLoading.value || routesLoading.value || auditLoading.value);

function badgeOf(ch) {
  return channelBadgeMeta(ch);
}

function formatMethods(list) {
  if (!Array.isArray(list) || list.length === 0) return "-";
  return list.map((m) => labelOf(PAYMENT_METHODS, m)).join(" / ");
}

function formatTerminals(list) {
  if (!Array.isArray(list) || list.length === 0) return "-";
  return list.map((t) => labelOf(PAYMENT_TERMINALS, t)).join(" / ");
}

function secretFieldsOf(ch) {
  return resolveChannelFields(ch).filter((f) => f.secret);
}

function hasSecretKeys(ch) {
  return secretFieldsOf(ch).length > 0;
}

function isSecretConfigured(ch, key) {
  return Boolean(ch && ch.secretConfigured && ch.secretConfigured[key]);
}

function secretMaskOf(ch, key) {
  return (ch && ch.secretMasks && ch.secretMasks[key]) || "";
}

function isPemField(field) {
  const k = String((field && field.key) || "").toLowerCase();
  const p = String((field && field.placeholder) || "").toUpperCase();
  return k.includes("pem") || k.includes("cert") || k.includes("key") && p.includes("BEGIN");
}

function selectedOptionWarning(cell) {
  if (!cell || !cell.enabled) return "";
  const hit = (cell.options || []).find((o) => o.channelCode === cell.channelCode);
  if (hit && !hit.selectable) {
    return hit.reason || "当前所选通道未就绪";
  }
  return "";
}

async function loadRoutesAndChannels() {
  channelsLoading.value = true;
  routesLoading.value = true;
  try {
    const [chRes, rtRes] = await Promise.all([listPaymentChannels(), listPaymentRoutes()]);
    if (chRes && chRes.success) {
      channels.value = Array.isArray(chRes.result) ? chRes.result : [];
    }
    if (rtRes && rtRes.success) {
      rawRoutes.value = Array.isArray(rtRes.result) ? rtRes.result : [];
    }
    matrixRows.value = buildRouteMatrixRows(rawRoutes.value, channels.value);
  } catch {
    // 请求拦截层已统一报错
  } finally {
    channelsLoading.value = false;
    routesLoading.value = false;
  }
}

async function handleQuickToggle(ch, nextEnabled) {
  const code = ch.channelCode;
  togglingMap[code] = true;
  try {
    const res = await updatePaymentChannel(code, { enabled: Boolean(nextEnabled), config: {}, secrets: {} });
    if (res && res.success) {
      ElMessage.success(`${ch.displayName}已${nextEnabled ? "启用" : "停用"}`);
      await loadRoutesAndChannels();
    }
  } catch {
    // 请求拦截层已统一报错
  } finally {
    togglingMap[code] = false;
  }
}

async function handleProbe(ch) {
  const code = ch.channelCode;
  probingMap[code] = true;
  const startMs = Date.now();
  try {
    const res = await probePaymentChannel(code);
    const elapsedMs = Date.now() - startMs;
    if (res && res.success && res.result) {
      const outcome = formatProbeOutcome(res.result, elapsedMs);
      probeRecords[code] = outcome;
      if (outcome.ok) {
        ElMessage.success(`${ch.displayName}连通性探测通过（${outcome.elapsedText}）`);
      } else {
        ElMessage.warning(`${ch.displayName}探测未通过：${outcome.summary}`);
      }
      await loadRoutesAndChannels();
    }
  } catch {
    // 请求拦截层已统一报错
  } finally {
    probingMap[code] = false;
  }
}

function openEditChannel(ch) {
  editingChannel.value = ch;
  editingFields.value = resolveChannelFields(ch);
  const draft = createChannelDraft(ch);
  editingDraft.channelCode = draft.channelCode;
  editingDraft.displayName = draft.displayName;
  editingDraft.enabled = draft.enabled;
  editingDraft.config = { ...draft.config };
  editingDraft.secrets = { ...draft.secrets };
  editingDraft.clearSecrets = { ...draft.clearSecrets };
  editDialogVisible.value = true;
}

async function handleSaveChannel() {
  const code = editingDraft.channelCode;
  if (!code) return;
  savingChannel.value = true;
  try {
    const payload = buildChannelUpdatePayload(editingDraft, editingFields.value);
    const res = await updatePaymentChannel(code, payload);
    if (res && res.success) {
      ElMessage.success(`${editingDraft.displayName || code} 配置已保存`);
      editDialogVisible.value = false;
      await loadRoutesAndChannels();
    }
  } catch {
    // 请求拦截层已统一报错
  } finally {
    savingChannel.value = false;
  }
}

async function handleSaveRoutes() {
  const payloadRoutes = toSaveRoutesPayload(matrixRows.value);
  const zeroRiskTerminals = detectZeroActiveRisk(rawRoutes.value, payloadRoutes);
  if (zeroRiskTerminals.length > 0) {
    try {
      await ElMessageBox.confirm(
        `检测到 ${zeroRiskTerminals.join("、")} 的外部在线收单方式（微信支付、支付宝、云闪付）将被全部停用，买家在该终端将无法发起在线支付。是否确认继续保存？`,
        "终端收单断流风险确认",
        {
          confirmButtonText: "确认停用并保存",
          cancelButtonText: "返回检查",
          type: "warning",
        }
      );
    } catch {
      return;
    }
  }

  savingRoutes.value = true;
  try {
    const res = await savePaymentRoutes(payloadRoutes);
    if (res && res.success) {
      rawRoutes.value = Array.isArray(res.result) ? res.result : payloadRoutes;
      matrixRows.value = buildRouteMatrixRows(rawRoutes.value, channels.value);
      ElMessage.success("支付路由矩阵已生效");
    }
  } catch {
    // 请求拦截层已统一报错
  } finally {
    savingRoutes.value = false;
  }
}

async function loadAudit() {
  auditLoading.value = true;
  try {
    const params = buildAttemptQueryParams({
      ...auditFilters,
      current: auditPage.value,
      limit: auditLimit,
    });
    if (auditMode.value === "PAY") {
      delete params.afterSaleSn;
      const res = await listPaymentAttempts(params);
      if (res && res.success) {
        const page = normalizeAttemptPage(res.result);
        attemptRecords.value = page.records;
        attemptTotal.value = page.total;
      } else {
        attemptRecords.value = [];
        attemptTotal.value = 0;
      }
    } else {
      delete params.tradeSn;
      const res = await listPaymentRefundAttempts(params);
      if (res && res.success) {
        const page = normalizeRefundAttemptPage(res.result);
        refundRecords.value = page.records;
        refundTotal.value = page.total;
      } else {
        refundRecords.value = [];
        refundTotal.value = 0;
      }
    }
  } catch {
    attemptRecords.value = [];
    refundRecords.value = [];
  } finally {
    auditLoading.value = false;
  }
}

function reloadAudit() {
  auditPage.value = 1;
  loadAudit();
}

function resetAuditFilters() {
  auditFilters.orderSn = "";
  auditFilters.tradeSn = "";
  auditFilters.afterSaleSn = "";
  auditFilters.channelCode = "";
  auditFilters.status = "";
  reloadAudit();
}

function onTabChange(name) {
  if (name === "attempts") {
    loadAudit();
  }
}

async function refreshAll() {
  await loadRoutesAndChannels();
  if (activeTab.value === "attempts") {
    await loadAudit();
  }
}

onMounted(() => {
  loadRoutesAndChannels();
});
</script>

<style scoped>
.lr-header-bar {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 16px;
  flex-wrap: wrap;
}
.lr-page-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--lr-text, var(--el-text-color-primary));
}
.lr-page-subtitle {
  margin-top: 4px;
  font-size: 13px;
  color: var(--lr-text-muted, var(--el-text-color-secondary));
  line-height: 1.5;
}
.mb_12 {
  margin-bottom: 12px;
}
.mt_12 {
  margin-top: 12px;
}
.mt_4 {
  margin-top: 4px;
}
.mr_6 {
  margin-right: 6px;
}
.lr-channel-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(460px, 1fr));
  gap: 14px;
}
.lr-channel-card {
  border: 1px solid var(--lr-border, var(--el-border-color));
  border-radius: var(--lr-radius-md, 8px);
  background: var(--lr-surface, var(--el-bg-color));
  padding: 16px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 12px;
}
.lr-channel-top {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 8px;
  flex-wrap: wrap;
}
.lr-channel-title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.lr-channel-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--lr-text, var(--el-text-color-primary));
}
.lr-channel-code {
  font-size: 12px;
  font-family: monospace;
  color: var(--lr-text-muted, var(--el-text-color-secondary));
}
.lr-channel-status-row {
  display: flex;
  align-items: center;
  gap: 6px;
}
.lr-channel-note {
  font-size: 12px;
  line-height: 1.55;
  color: var(--lr-text-muted, var(--el-text-color-secondary));
}
.lr-meta-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 10px 12px;
  border-radius: var(--lr-radius-sm, 6px);
  background: var(--lr-surface-muted, var(--el-fill-color-light));
  font-size: 12px;
}
.lr-meta-item {
  display: flex;
  align-items: baseline;
  gap: 8px;
  line-height: 1.5;
}
.lr-meta-label {
  flex: 0 0 92px;
  color: var(--lr-text-muted, var(--el-text-color-secondary));
}
.lr-meta-val {
  flex: 1;
  color: var(--lr-text, var(--el-text-color-primary));
  word-break: break-all;
}
.lr-mono {
  font-family: monospace;
}
.lr-secret-pill {
  display: inline-block;
  margin-right: 10px;
}
.lr-channel-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding-top: 8px;
  border-top: 1px solid var(--lr-border, var(--el-border-color-lighter));
}
.lr-btn-group {
  display: flex;
  align-items: center;
  gap: 8px;
}
.lr-method-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.lr-method-title {
  font-weight: 600;
  color: var(--lr-text, var(--el-text-color-primary));
}
.lr-method-code {
  font-size: 12px;
  font-family: monospace;
  color: var(--lr-text-muted, var(--el-text-color-secondary));
}
.lr-forbidden-cell {
  padding: 8px;
  border-radius: var(--lr-radius-sm, 6px);
  background: var(--lr-surface-muted, var(--el-fill-color-lighter));
}
.lr-forbidden-tip {
  margin-top: 4px;
  font-size: 12px;
  color: var(--lr-text-muted, var(--el-text-color-secondary));
}
.lr-route-cell {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.lr-route-switch-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.lr-cell-warn {
  font-size: 12px;
  color: var(--el-color-warning);
}
.lr-matrix-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.lr-audit-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  flex-wrap: wrap;
}
.lr-audit-filters {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
.lr-preset-row {
  display: flex;
  gap: 8px;
  width: 100%;
}
.lr-secret-box {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.lr-secret-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.lr-mask-text {
  font-size: 12px;
  color: var(--lr-text-muted, var(--el-text-color-secondary));
}
</style>
