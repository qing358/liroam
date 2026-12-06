package com.liroam.shell.goods;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.liroam.pricing.catalog.ShellSkuDirectory;

import cn.lili.modules.goods.entity.dos.GoodsSku;
import cn.lili.modules.goods.service.GoodsSkuService;

/** 绑旅行卡时查壳 SKU（{@code li_goods_sku}，含冗余的商品类型）。 */
public class ShellGoodsSkus implements ShellSkuDirectory {

    private final GoodsSkuService skus;

    public ShellGoodsSkus(GoodsSkuService skus) {
        this.skus = skus;
    }

    @Override
    public Optional<ShellSku> find(String skuId) {
        GoodsSku sku = skus.getById(skuId);
        return Optional.ofNullable(sku).map(s -> new ShellSku(s.getId(), s.getGoodsId(), s.getGoodsName(), s.getGoodsType()));
    }

    @Override
    public List<ShellSkuOption> listRecent(int limit) {
        int cap = Math.max(1, Math.min(limit, 200));
        LambdaQueryWrapper<GoodsSku> query = new LambdaQueryWrapper<GoodsSku>()
                .eq(GoodsSku::getDeleteFlag, false)
                .orderByDesc(GoodsSku::getId)
                .last("LIMIT " + cap);
        List<GoodsSku> rows = skus.list(query);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        return rows.stream().map(s -> new ShellSkuOption(
                s.getId(),
                s.getGoodsId(),
                s.getGoodsName(),
                s.getSimpleSpecs(),
                s.getGoodsType(),
                s.getPrice() == null ? null : BigDecimal.valueOf(s.getPrice()).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValue()))
                .toList();
    }
}
