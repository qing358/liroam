package com.liroam.ops.feature;

import java.util.Set;

/** 壳端口：SKU 此刻生效的促销类型（壳 {@code PromotionTypeEnum} 名，如 {@code SECKILL}）。由 shell-bridge 实现。 */
public interface SkuPromotions {

    Set<String> activeTypes(String skuId);
}
