package com.liroam.fulfillment.card;

import java.util.List;

/**
 * 买家与后台共用的卡投影（中文文案已就绪，前端不再翻译状态码）。
 *
 * @param productName 卡产品名（后台用）；上游资源码原样，买家侧不要展示，买家看 {@code displayName}
 * @param displayName 买家可见的卡名「日本 eSIM 7 天 5GB」：使用区域 + 形态 + 首购套餐规格，不含供应商资源码；买家端各表面唯一卡名出口
 * @param formText 卡形态文案：eSIM / 实体卡 / 纯软卡
 * @param formGuide 买家拿到激活信息后怎么用；只有纯软卡给（eSIM、实体卡沿用各自弹窗里的说明）
 * @param refundHold 退款处理中：不能加包、不出激活码
 * @param capabilityText 卡产品能力，如「流量 · 语音 · 短信」
 * @param voiceRemainingText 卡产品无语音能力时为 null
 * @param smsRemainingText 卡产品无短信能力时为 null
 * @param kycBlocking 实名闸拦着交付（BLOCK_DELIVERY 且尚未自报/核验）
 * @param canDeclareKyc 买家可提交「已按要求实名」
 * @param orderSn 来源订单号（本站壳订单号或渠道订单号）
 * @param fromChannel 渠道订单的卡：整卡售后走渠道
 * @param totalText 可用套餐的额度合计；有不限量或没有可用套餐时为 null
 * @param remainingPercent 剩余占额度的百分比（四舍五入，与两位小数的余量文案一致）；同上为 null
 * @param daysLeftText 「还剩 N 天」「不足 1 天」；未激活、已到期为 null
 * @param lowData 使用中且剩余不足 {@link CardViewProjector#LOW_DATA_PERCENT}%
 */
public record CardView(
        long id,
        String cardNo,
        String productName,
        String displayName,
        String usageRegionName,
        String form,
        String formText,
        String formGuide,
        String status,
        String statusText,
        String orderSn,
        boolean fromChannel,
        String remainingText,
        String totalText,
        Integer remainingPercent,
        boolean lowData,
        String expiresText,
        String daysLeftText,
        String updatedText,
        boolean canTopUp,
        boolean canRefund,
        boolean refundHold,
        String iccidLast4,
        String supplierCode,
        String capabilityText,
        String voiceRemainingText,
        String smsRemainingText,
        String kycStatus,
        String kycText,
        boolean kycBlocking,
        boolean canDeclareKyc,
        List<PlanView> plans) {

    public CardView {
        plans = List.copyOf(plans);
    }

    /**
     * @param topUp 加包（可单独退款）；否则为首购套餐，随整卡退
     * @param voiceUsageText 如「已用 15 / 共 100 分钟」；卡产品无语音能力时为 null（短信同）
     */
    public record PlanView(long id, String name, boolean topUp, String status, String statusText, String remainingText, String voiceRemainingText,
            String smsRemainingText, String voiceUsageText, String smsUsageText, String expiresText) {
    }
}
