package com.liroam.shell.order;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.liroam.catalog.SkuBinding;
import com.liroam.catalog.SkuBinding.ListingState;
import com.liroam.catalog.SkuBinding.SkuKind;
import com.liroam.pricing.catalog.ShellSkuDirectory;

class OrderCardFormTest {

    private static SkuBinding binding(String sku, String form) {
        return new SkuBinding(1, sku, "G", SkuKind.NEW_CARD, 1, 10, 100L, null, form, 1, 1, ListingState.LISTED, false, SkuBinding.KycGateMode.NONE);
    }

    @Test
    void bindingPhysicalWinsEvenWhenOtherLinesAreEsim() {
        assertThat(OrderCardForm.resolve(List.of("S-E", "S-P"), Map.of("S-E", binding("S-E", "ESIM"), "S-P", binding("S-P", "PHYSICAL")),
                List.of(ShellSkuDirectory.VIRTUAL_GOODS, ShellSkuDirectory.PHYSICAL_GOODS))).isEqualTo("PHYSICAL");
    }

    @Test
    void bindingEsimIgnoresShellOrderTypeProxy() {
        assertThat(OrderCardForm.resolve(List.of("S-E"), Map.of("S-E", binding("S-E", "ESIM")), List.of(ShellSkuDirectory.VIRTUAL_GOODS)))
                .isEqualTo("ESIM");
        assertThat(OrderCardForm.resolve(List.of("S-S"), Map.of("S-S", binding("S-S", "SOFT")), List.of(ShellSkuDirectory.VIRTUAL_GOODS)))
                .isEqualTo("SOFT");
    }

    @Test
    void goodsTypeFallbackWhenNoBinding() {
        assertThat(OrderCardForm.resolve(List.of("S-1"), Map.of(), List.of(ShellSkuDirectory.PHYSICAL_GOODS))).isEqualTo("PHYSICAL");
        assertThat(OrderCardForm.resolve(List.of("S-1"), Map.of(), List.of(ShellSkuDirectory.VIRTUAL_GOODS))).isEqualTo("ESIM");
        assertThat(OrderCardForm.resolve(List.of("S-1"), Map.of(), List.of())).isNull();
    }
}
