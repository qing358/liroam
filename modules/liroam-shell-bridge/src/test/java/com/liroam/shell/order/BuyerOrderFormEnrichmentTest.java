package com.liroam.shell.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.liroam.catalog.SkuBinding;
import com.liroam.catalog.SkuBinding.ListingState;
import com.liroam.catalog.SkuBinding.SkuKind;
import com.liroam.catalog.SkuBindings;
import com.liroam.pricing.catalog.ShellSkuDirectory;
import com.liroam.pricing.catalog.ShellSkuDirectory.ShellSku;

import cn.lili.modules.order.order.entity.dos.Order;
import cn.lili.modules.order.order.entity.dos.OrderItem;
import cn.lili.modules.order.order.entity.vo.OrderDetailVO;
import cn.lili.modules.order.order.entity.vo.OrderSimpleVO;

class BuyerOrderFormEnrichmentTest {

    private final SkuBindings bindings = mock(SkuBindings.class);
    private final ShellSkuDirectory skus = mock(ShellSkuDirectory.class);
    private final BuyerOrderFormEnrichment enrichment = new BuyerOrderFormEnrichment(bindings, skus);

    private static SkuBinding binding(String sku, String form) {
        return new SkuBinding(1, sku, "G", SkuKind.NEW_CARD, 1, 10, 100L, null, form, 1, 1, ListingState.LISTED, false, SkuBinding.KycGateMode.NONE);
    }

    @Test
    void listRowGetsFormFromSkuBindingNotOrderType() {
        OrderSimpleVO row = new OrderSimpleVO();
        row.setOrderType("NORMAL");
        row.setGroupGoodsId("G1");
        row.setGroupSkuId("S-E");
        row.setGroupNum("1");
        row.setGroupName("日本 eSIM");
        row.setGroupOrderItemsSn("OI-1");
        row.setGroupGoodsPrice("19.9");
        when(bindings.findByShellSkuIds(anyCollection())).thenReturn(Map.of("S-E", binding("S-E", "ESIM")));
        when(skus.find("S-E")).thenReturn(Optional.of(new ShellSku("S-E", "G1", "日本 eSIM", ShellSkuDirectory.VIRTUAL_GOODS)));

        enrichment.enrich(row);

        assertThat(row.getForm()).isEqualTo("ESIM");
        assertThat(row.getGoodsType()).isEqualTo(ShellSkuDirectory.VIRTUAL_GOODS);
        assertThat(row.getOrderType()).isEqualTo("NORMAL");
    }

    @Test
    void detailGetsPhysicalFormFromBinding() {
        OrderItem item = new OrderItem();
        item.setSkuId("S-P");
        item.setGoodsId("G1");
        OrderDetailVO detail = new OrderDetailVO(new Order(), List.of(item), List.of(), null);
        when(bindings.findByShellSkuIds(anyCollection())).thenReturn(Map.of("S-P", binding("S-P", "PHYSICAL")));
        when(skus.find("S-P")).thenReturn(Optional.of(new ShellSku("S-P", "G1", "实体卡", ShellSkuDirectory.PHYSICAL_GOODS)));

        enrichment.enrich(detail);

        assertThat(detail.getForm()).isEqualTo("PHYSICAL");
        assertThat(detail.getGoodsType()).isEqualTo(ShellSkuDirectory.PHYSICAL_GOODS);
    }
}
