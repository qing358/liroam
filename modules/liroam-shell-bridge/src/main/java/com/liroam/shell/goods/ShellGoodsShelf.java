package com.liroam.shell.goods;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.liroam.pricing.catalog.ShellSkuShelf;

import cn.lili.modules.goods.entity.dos.GoodsSku;
import cn.lili.modules.goods.entity.enums.GoodsAuthEnum;
import cn.lili.modules.goods.entity.enums.GoodsStatusEnum;
import cn.lili.modules.goods.service.GoodsSkuService;

/** 买家可见的壳 SKU：与壳购物车 {@code CheckDataRender} 同一判断（审核通过且上架），价格取 {@code li_goods_sku.price}。 */
public class ShellGoodsShelf implements ShellSkuShelf {

    private final GoodsSkuService skus;

    public ShellGoodsShelf(GoodsSkuService skus) {
        this.skus = skus;
    }

    @Override
    public Map<String, ShelfSku> onShelf(Collection<String> skuIds) {
        if (skuIds.isEmpty()) {
            return Map.of();
        }
        List<GoodsSku> found = skus.listByIds(skuIds.stream().distinct().toList());
        return found.stream()
                .filter(s -> GoodsAuthEnum.PASS.name().equals(s.getAuthFlag()) && GoodsStatusEnum.UPPER.name().equals(s.getMarketEnable())
                        && !Boolean.TRUE.equals(s.getDeleteFlag()) && s.getPrice() != null)
                .map(s -> new ShelfSku(s.getId(), s.getGoodsName(), BigDecimal.valueOf(s.getPrice()).setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact()))
                .collect(Collectors.toMap(ShelfSku::skuId, Function.identity()));
    }
}
