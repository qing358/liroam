package com.liroam.pricing.catalog;

import java.util.Collection;
import java.util.Map;

/**
 * 端口：买家此刻能买的壳 SKU（审核通过且上架，与壳购物车校验同口径）及其售价；前台价唯一来源 {@code li_goods_sku.price}。
 * 由 {@code liroam-shell-bridge} 实现。
 */
@FunctionalInterface
public interface ShellSkuShelf {

    /** @param title 壳 SKU 的商品名（运营在壳里维护的标题） */
    record ShelfSku(String skuId, String title, long priceFen) {
    }

    /** 不在架上（下架、未审核、已删除、不存在）的 id 不出现在结果里。 */
    Map<String, ShelfSku> onShelf(Collection<String> skuIds);
}
