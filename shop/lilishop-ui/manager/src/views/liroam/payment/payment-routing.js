import { fenToYuan, labelOf } from "@/utils/liroam";

/**
 * 支付通道与路由管控纯函数（无 Vue 运行时依赖，供单测直接加载验证全部业务分叉）。
 */

export const PAYMENT_TERMINALS = [
  { value: "PC", label: "PC 网页端" },
  { value: "H5", label: "手机浏览器" },
  { value: "WECHAT_H5", label: "微信内网页" },
  { value: "WECHAT_MP", label: "微信小程序" },
];

export const PAYMENT_METHODS = [
  { value: "WECHAT", label: "微信支付" },
  { value: "ALIPAY", label: "支付宝" },
  { value: "UNIONPAY", label: "云闪付" },
  { value: "WALLET", label: "余额支付" },
];

export const ATTEMPT_STATUSES = [
  { value: "CREATED", label: "待支付", tagType: "info" },
  { value: "SUCCEEDED", label: "已入账", tagType: "success" },
  { value: "PAID", label: "已支付", tagType: "success" },
  { value: "CLOSED", label: "已关闭", tagType: "info" },
  { value: "EXPIRED", label: "已超时", tagType: "warning" },
  { value: "DUPLICATE_REFUNDED", label: "重复付已退", tagType: "warning" },
  { value: "FAILED", label: "失败", tagType: "danger" },
];

export const LAKALA_GATEWAY_PRESETS = [
  { label: "生产网关 (https://s2.lakala.com)", value: "https://s2.lakala.com" },
  { label: "SIT 沙箱 (https://test.wsmsd.cn/sit)", value: "https://test.wsmsd.cn/sit" },
];

const FALLBACK_CHANNEL_FIELDS = {
  WECHAT_DIRECT: [
    { key: "mchId", label: "微信支付商户号 (mchId)", secret: false, required: true, placeholder: "160000..." },
    { key: "serialNumber", label: "商户 API 证书序列号", secret: false, required: true, placeholder: "证书序列号" },
    { key: "mpAppId", label: "关联微信小程序 AppID", secret: false, required: false, placeholder: "wx..." },
    { key: "jsapiAppId", label: "关联微信公众号 AppID", secret: false, required: false, placeholder: "wx..." },
    { key: "apiKey3", label: "APIv3 密钥 (apiKey3)", secret: true, required: true, placeholder: "32 位 APIv3 密钥" },
    { key: "apiclientKey", label: "商户 API 私钥 (PEM)", secret: true, required: true, placeholder: "-----BEGIN PRIVATE KEY-----" },
  ],
  ALIPAY_DIRECT: [
    { key: "appId", label: "支付宝开放平台 AppID", secret: false, required: true, placeholder: "202100..." },
    { key: "alipayPublicKey", label: "支付宝公钥", secret: false, required: false, placeholder: "MIIBIjANBg..." },
    { key: "privateKey", label: "应用私钥", secret: true, required: true, placeholder: "MIIEvgIBADANBg..." },
  ],
};

/** 转为北京时间（Asia/Shanghai UTC+8）字符串。 */
export function formatUtc8Time(value) {
  if (!value) return "-";
  const raw = String(value).trim();
  if (!raw) return "-";
  const parsed = new Date(raw);
  if (Number.isNaN(parsed.getTime())) return raw;
  const utc8Ms = parsed.getTime() + 8 * 3600 * 1000;
  const d = new Date(utc8Ms);
  const yyyy = d.getUTCFullYear();
  const mm = String(d.getUTCMonth() + 1).padStart(2, "0");
  const dd = String(d.getUTCDate()).padStart(2, "0");
  const hh = String(d.getUTCHours()).padStart(2, "0");
  const mi = String(d.getUTCMinutes()).padStart(2, "0");
  const ss = String(d.getUTCSeconds()).padStart(2, "0");
  return `${yyyy}-${mm}-${dd} ${hh}:${mi}:${ss} (UTC+8)`;
}

/** 通道资质徽标与清算口径说明。 */
export function channelBadgeMeta(channel) {
  const code = String((channel && channel.channelCode) || "").toUpperCase();
  if (channel && (channel.simulated || code === "MOCK")) {
    return {
      qualification: "开发测试模拟桩",
      tagType: "warning",
      note: "仅供本地开发与自动化回归验证闭环，生产环境强制禁止装配与切流",
    };
  }
  if (code === "LAKALA") {
    return {
      qualification: "央行持牌合规一清聚合收单",
      tagType: "success",
      note: "覆盖微信支付、支付宝与云闪付，资金经央行与银联或网联备付金监管直清公司对公结算户；配置关联小程序 subAppId 时走原生主扫 PREORDER，留空自动切换聚合收银台 CCSS_COUNTER",
    };
  }
  if (code === "WECHAT_DIRECT") {
    return {
      qualification: "微信支付官方直连",
      tagType: "primary",
      note: "微信支付 V3 官方商户直连通道，资金直接结算至微信支付商户号",
    };
  }
  if (code === "ALIPAY_DIRECT") {
    return {
      qualification: "支付宝官方直连",
      tagType: "primary",
      note: "蚂蚁开放平台官方直连通道，资金直接结算至企业支付宝账户",
    };
  }
  if (code === "WALLET") {
    return {
      qualification: "站内预存款余额",
      tagType: "info",
      note: "站内账户余额扣款，前台可见性同时受系统功能开关预存款控制",
    };
  }
  return {
    qualification: "收单通道",
    tagType: "info",
    note: "",
  };
}

/** 优先使用后端返回的 fields，若直连通道未声明则回退内置字段定义。 */
export function resolveChannelFields(channel) {
  if (!channel) return [];
  if (Array.isArray(channel.fields) && channel.fields.length > 0) {
    return channel.fields;
  }
  const code = String(channel.channelCode || "").toUpperCase();
  return FALLBACK_CHANNEL_FIELDS[code] || [];
}

/** 创建编辑草稿：非敏感配置带出当前值，敏感密钥输入框强制置空绝不回显。 */
export function createChannelDraft(channel) {
  const fields = resolveChannelFields(channel);
  const srcConfig = (channel && channel.config) || {};
  const config = {};
  const secrets = {};
  const clearSecrets = {};

  fields.forEach((f) => {
    if (f.secret) {
      secrets[f.key] = "";
      clearSecrets[f.key] = false;
    } else {
      config[f.key] = srcConfig[f.key] != null ? String(srcConfig[f.key]) : "";
    }
  });

  return {
    channelCode: (channel && channel.channelCode) || "",
    displayName: (channel && channel.displayName) || "",
    enabled: Boolean(channel && channel.enabled),
    config,
    secrets,
    clearSecrets,
  };
}

/**
 * 构造 PUT /channels/{code} 请求体：
 * 密钥字段留空且未勾选清空时不放入 secrets，确保后端保留既有加密密文；勾选清空则传 __CLEAR__。
 */
export function buildChannelUpdatePayload(draft, fields) {
  const list = Array.isArray(fields) ? fields : [];
  const config = {};
  const secrets = {};

  list.forEach((f) => {
    if (f.secret) {
      const rawVal = draft && draft.secrets && draft.secrets[f.key] != null ? String(draft.secrets[f.key]).trim() : "";
      const shouldClear = Boolean(draft && draft.clearSecrets && draft.clearSecrets[f.key]);
      if (rawVal) {
        secrets[f.key] = rawVal;
      } else if (shouldClear) {
        secrets[f.key] = "__CLEAR__";
      }
    } else {
      const val = draft && draft.config && draft.config[f.key] != null ? String(draft.config[f.key]).trim() : "";
      config[f.key] = val;
    }
  });

  return {
    enabled: Boolean(draft && draft.enabled),
    config,
    secrets,
  };
}

/** 格式化网关连通性探测结果与耗时。 */
export function formatProbeOutcome(probeResult, elapsedMs) {
  const ok = Boolean(probeResult && probeResult.ready);
  const code = (probeResult && probeResult.code) || (ok ? "OK" : "FAILED");
  const msg = (probeResult && probeResult.message) || (ok ? "连通性与验签探测通过" : "探测未通过");
  const ms = Number.isFinite(Number(elapsedMs)) && Number(elapsedMs) >= 0 ? `${Math.round(Number(elapsedMs))} ms` : "-";
  return {
    ok,
    tagType: ok ? "success" : "danger",
    codeText: String(code),
    summary: String(msg),
    elapsedText: ms,
    checkedAtText: probeResult && probeResult.checkedAt ? formatUtc8Time(probeResult.checkedAt) : "-",
  };
}

/** 微信小程序平台规范硬性禁止接入支付宝与云闪付。 */
export function isForbiddenRouteCell(terminal, paymentMethod) {
  return String(terminal || "").toUpperCase() === "WECHAT_MP" &&
    (String(paymentMethod || "").toUpperCase() === "ALIPAY" || String(paymentMethod || "").toUpperCase() === "UNIONPAY");
}

/** 计算某通道在指定（终端 × 支付方式）单元格下的兼容性与可选状态。 */
export function channelOptionState(channel, terminal, paymentMethod) {
  if (!channel) {
    return { compatible: false, selectable: false, reason: "通道不存在" };
  }
  const t = String(terminal || "").toUpperCase();
  const m = String(paymentMethod || "").toUpperCase();
  const methods = Array.isArray(channel.supportedMethods) ? channel.supportedMethods : [];
  const terminals = Array.isArray(channel.supportedTerminals) ? channel.supportedTerminals : [];

  if (!methods.includes(m) || !terminals.includes(t)) {
    return { compatible: false, selectable: false, reason: "该通道不支持当前终端或支付方式" };
  }
  if (!channel.enabled) {
    return { compatible: true, selectable: false, reason: "通道已停用，请先在通道配置页签启用" };
  }
  if (!channel.ready) {
    return {
      compatible: true,
      selectable: false,
      reason: channel.readinessMessage || "请先补全通道凭证并通过连通性探测",
    };
  }
  return { compatible: true, selectable: true, reason: "" };
}

function defaultChannelCodeForMethod(method) {
  if (method === "ALIPAY") return "ALIPAY_DIRECT";
  if (method === "WALLET") return "WALLET";
  return "WECHAT_DIRECT";
}

function defaultSortForMethod(method) {
  if (method === "WECHAT") return 10;
  if (method === "ALIPAY") return 20;
  if (method === "UNIONPAY") return 30;
  return 40;
}

/** 将后端扁平 RouteCellView 列表整理为按支付方式为行、终端为列的矩阵模型。 */
export function buildRouteMatrixRows(routes, channels) {
  const routeList = Array.isArray(routes) ? routes : [];
  const channelList = Array.isArray(channels) ? channels : [];
  const map = {};
  routeList.forEach((item) => {
    if (item && item.terminal && item.paymentMethod) {
      map[`${item.terminal}:${item.paymentMethod}`] = item;
    }
  });

  return PAYMENT_METHODS.map((methodMeta) => {
    const cells = {};
    PAYMENT_TERMINALS.forEach((termMeta) => {
      const key = `${termMeta.value}:${methodMeta.value}`;
      const existing = map[key];
      const forbidden = Boolean((existing && existing.forbiddenOnTerminal) || isForbiddenRouteCell(termMeta.value, methodMeta.value));
      const options = channelList
        .map((ch) => {
          const state = channelOptionState(ch, termMeta.value, methodMeta.value);
          return {
            channelCode: ch.channelCode,
            displayName: ch.displayName || ch.channelCode,
            simulated: Boolean(ch.simulated),
            ...state,
          };
        })
        .filter((opt) => opt.compatible);

      let channelCode = (existing && existing.channelCode) || defaultChannelCodeForMethod(methodMeta.value);
      if (options.length > 0 && !options.some((o) => o.channelCode === channelCode)) {
        const preferred = options.find((o) => o.selectable) || options[0];
        channelCode = preferred.channelCode;
      }

      cells[termMeta.value] = {
        terminal: termMeta.value,
        terminalLabel: termMeta.label,
        paymentMethod: methodMeta.value,
        paymentMethodLabel: methodMeta.label,
        channelCode,
        enabled: forbidden ? false : Boolean(existing && existing.enabled),
        sortOrder: existing && existing.sortOrder != null ? Number(existing.sortOrder) : defaultSortForMethod(methodMeta.value),
        forbidden,
        options,
      };
    });

    return {
      paymentMethod: methodMeta.value,
      paymentMethodLabel: methodMeta.label,
      cells,
    };
  });
}

/** 将矩阵行还原为后端 PUT /routes 所需的扁平数组。 */
export function toSaveRoutesPayload(matrixRows) {
  const items = [];
  (Array.isArray(matrixRows) ? matrixRows : []).forEach((row) => {
    PAYMENT_TERMINALS.forEach((termMeta) => {
      const cell = row && row.cells && row.cells[termMeta.value];
      if (!cell) return;
      const forbidden = Boolean(cell.forbidden || isForbiddenRouteCell(cell.terminal, cell.paymentMethod));
      items.push({
        terminal: cell.terminal,
        paymentMethod: cell.paymentMethod,
        channelCode: cell.channelCode,
        enabled: forbidden ? false : Boolean(cell.enabled),
        sortOrder: cell.sortOrder,
      });
    });
  });
  return items;
}

/**
 * 防断流保护：检查关键终端（PC 与 WECHAT_MP）是否在修改前有开启的在线收单方式，而修改后全部停用。
 * 在线外部收单方式指 WECHAT / ALIPAY / UNIONPAY（WALLET 默认受预存款开关拦截，不单独计作外部收单保底）。
 */
export function detectZeroActiveRisk(beforeRoutes, afterRoutes) {
  const onlineMethods = new Set(["WECHAT", "ALIPAY", "UNIONPAY"]);
  const criticalTerminals = ["PC", "WECHAT_MP"];
  const before = Array.isArray(beforeRoutes) ? beforeRoutes : [];
  const after = Array.isArray(afterRoutes) ? afterRoutes : [];

  const hasEnabledOnline = (list, terminal) =>
    list.some(
      (r) =>
        r &&
        r.terminal === terminal &&
        onlineMethods.has(r.paymentMethod) &&
        !isForbiddenRouteCell(r.terminal, r.paymentMethod) &&
        Boolean(r.enabled)
    );

  const affected = [];
  criticalTerminals.forEach((term) => {
    const hadBefore = before.length === 0 ? true : hasEnabledOnline(before, term);
    const hasAfter = hasEnabledOnline(after, term);
    if (hadBefore && !hasAfter) {
      affected.push(labelOf(PAYMENT_TERMINALS, term));
    }
  });
  return affected;
}

/** 构造 GET /attempts 查询参数，剔除空白筛选项。 */
export function buildAttemptQueryParams(filters = {}) {
  const out = {};
  ["orderSn", "tradeSn", "afterSaleSn", "channelCode", "status"].forEach((key) => {
    const val = filters[key] != null ? String(filters[key]).trim() : "";
    if (val) out[key] = val;
  });
  const currentNum = Number(filters.current);
  if (Number.isFinite(currentNum) && currentNum > 0) {
    out.current = Math.round(currentNum);
  }
  const limitNum = Number(filters.limit);
  out.limit = Number.isFinite(limitNum) && limitNum > 0 ? Math.min(Math.round(limitNum), 200) : 50;
  return out;
}

/** 兼容 { records, total }、{ list, total } 与直接数组形式的支付尝试审计记录。 */
export function normalizeAttemptPage(rawResult) {
  let rawList = [];
  let total = 0;
  if (Array.isArray(rawResult)) {
    rawList = rawResult;
    total = rawResult.length;
  } else if (rawResult && typeof rawResult === "object") {
    if (Array.isArray(rawResult.records)) {
      rawList = rawResult.records;
    } else if (Array.isArray(rawResult.list)) {
      rawList = rawResult.list;
    }
    const rawTotal = Number(rawResult.total);
    total = Number.isFinite(rawTotal) ? rawTotal : rawList.length;
  }

  const records = rawList.map((row) => {
    const statusMeta = ATTEMPT_STATUSES.find((s) => s.value === row.status) || {
      value: row.status || "",
      label: row.status || "-",
      tagType: "info",
    };
    return {
      ...row,
      attemptNo: row.attemptNo || "-",
      orderSnText: row.orderSn || row.liOrderSn || row.sn || "-",
      tradeSnText: row.tradeSn || row.sn || "-",
      terminalText: labelOf(PAYMENT_TERMINALS, row.terminal) || "-",
      paymentMethodText: labelOf(PAYMENT_METHODS, row.paymentMethod) || "-",
      channelCode: row.channelCode || "-",
      merchantNo: row.merchantNo || "-",
      termNo: row.termNo || "-",
      channelTradeNo: row.channelTradeNo || "-",
      channelLogNo: row.channelLogNo || "-",
      accTradeNo: row.accTradeNo || "-",
      amountYuan: row.amountFen != null ? fenToYuan(row.amountFen) : (row.amountYuan || "-"),
      settledWinner: Boolean(row.settledWinner),
      statusLabel: statusMeta.label,
      statusTagType: statusMeta.tagType,
      paidAtText: formatUtc8Time(row.paidAt),
      createdAtText: formatUtc8Time(row.createdAt),
    };
  });

  return { records, total };
}

export const REFUND_ATTEMPT_STATUSES = [
  { value: "PENDING", label: "退款处理中", tagType: "warning" },
  { value: "SUCCEEDED", label: "退款成功", tagType: "success" },
  { value: "FAILED", label: "退款失败", tagType: "danger" },
];

/** 规范化原路退款审计分页数据。 */
export function normalizeRefundAttemptPage(rawResult) {
  let rawList = [];
  let total = 0;
  if (Array.isArray(rawResult)) {
    rawList = rawResult;
    total = rawResult.length;
  } else if (rawResult && typeof rawResult === "object") {
    if (Array.isArray(rawResult.records)) {
      rawList = rawResult.records;
    } else if (Array.isArray(rawResult.list)) {
      rawList = rawResult.list;
    }
    const rawTotal = Number(rawResult.total);
    total = Number.isFinite(rawTotal) ? rawTotal : rawList.length;
  }

  const records = rawList.map((row) => {
    const statusMeta = REFUND_ATTEMPT_STATUSES.find((s) => s.value === row.status) || {
      value: row.status || "",
      label: row.status || "-",
      tagType: "info",
    };
    return {
      ...row,
      refundAttemptNo: row.refundAttemptNo || "-",
      orderSnText: row.orderSn || "-",
      afterSaleSnText: row.afterSaleSn || "-",
      originAttemptNo: row.originAttemptNo || "-",
      channelCode: row.channelCode || "-",
      merchantNo: row.merchantNo || "-",
      termNo: row.termNo || "-",
      originLogNo: row.originLogNo || row.originTradeNo || "-",
      channelRefundLogNo: row.channelRefundLogNo || row.channelRefundNo || "-",
      refundYuan: row.refundFen != null ? fenToYuan(row.refundFen) : "-",
      statusLabel: statusMeta.label,
      statusTagType: statusMeta.tagType,
      refundedAtText: formatUtc8Time(row.refundedAt),
      createdAtText: formatUtc8Time(row.createdAt),
    };
  });

  return { records, total };
}
