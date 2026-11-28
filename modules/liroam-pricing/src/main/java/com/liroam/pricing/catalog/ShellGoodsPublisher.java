package com.liroam.pricing.catalog;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * K5：以自营店身份在壳里建商品与 SKU（{@code li_goods} / {@code li_goods_sku}）。在调用方事务内执行，调用方回滚则壳商品一并回滚。
 * 自营店只认 {@code CatalogSettings.SELF_STORE_ID} 一个配置键。
 */
public interface ShellGoodsPublisher {

    /** @param code 壳 SKU 编码，同一商品内唯一，发布后据此对回 SKU；@param specValue 「套餐」规格值 */
    record ListingSku(String code, String specValue, long priceFen) {
    }

    /** @param physical 实体卡 = 实物商品（须运费模板），否则虚拟商品；@param release 建好即上架 */
    record GoodsListing(String goodsName, String categoryPath, String sellingPoint, String intro, List<String> images, boolean physical,
            String freightTemplateId, boolean release, List<ListingSku> skus) {
    }

    record Published(String goodsId, Map<String, String> skuIdsByCode) {
    }

    record StoreRef(String id, String name) {
    }

    record FreightTemplateRef(String id, String name) {
    }

    Published publish(GoodsListing listing);

    /** 当前配置的自营店；未配置或已不是营业中的自营店时为空。 */
    Optional<StoreRef> selfStore();

    /** 可被指定为自营店的店铺（壳里营业中的自营店）。 */
    List<StoreRef> selfOperatedStores();

    /** 自营店的运费模板（实体卡上架用）。 */
    List<FreightTemplateRef> freightTemplates();
}
