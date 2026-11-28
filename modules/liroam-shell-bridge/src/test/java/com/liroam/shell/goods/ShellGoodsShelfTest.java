package com.liroam.shell.goods;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.liroam.pricing.catalog.ShellSkuShelf.ShelfSku;

import cn.lili.modules.goods.entity.dos.GoodsSku;
import cn.lili.modules.goods.service.GoodsSkuService;

/** 只有审核通过、上架、未删除的壳 SKU 在架；价格按元转分（四舍五入）。 */
class ShellGoodsShelfTest {

    @Test
    void onlyApprovedUpperSkusWithShellPriceInFen() {
        GoodsSkuService skus = mock(GoodsSkuService.class);
        when(skus.listByIds(anyCollection())).thenReturn(List.of(
                sku("S1", "UPPER", "PASS", false, 39.9),
                sku("S2", "DOWN", "PASS", false, 9.9),
                sku("S3", "UPPER", "TOBEAUDITED", false, 9.9),
                sku("S4", "UPPER", "PASS", true, 9.9),
                sku("S5", "UPPER", "PASS", false, 0.015)));
        ShellGoodsShelf shelf = new ShellGoodsShelf(skus);

        assertThat(shelf.onShelf(List.of("S1", "S2", "S3", "S4", "S5", "S6")))
                .containsOnlyKeys("S1", "S5")
                .containsEntry("S1", new ShelfSku("S1", "日本卡 S1", 3990))
                .containsEntry("S5", new ShelfSku("S5", "日本卡 S5", 2));
        assertThat(shelf.onShelf(List.of())).isEmpty();
    }

    private static GoodsSku sku(String id, String market, String auth, boolean deleted, double price) {
        GoodsSku sku = new GoodsSku();
        sku.setId(id);
        sku.setGoodsName("日本卡 " + id);
        sku.setMarketEnable(market);
        sku.setAuthFlag(auth);
        sku.setDeleteFlag(deleted);
        sku.setPrice(price);
        return sku;
    }
}
