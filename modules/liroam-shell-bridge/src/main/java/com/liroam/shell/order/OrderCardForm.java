package com.liroam.shell.order;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.liroam.catalog.CardForm;
import com.liroam.catalog.SkuBinding;
import com.liroam.pricing.catalog.ShellSkuDirectory;

/**
 * 订单卡形态投影：按 SKU 绑定的 {@link CardForm} 判定；无绑定再回落壳 {@code goodsType}。
 * 不看壳 {@code orderType}（旅行卡履约强制 NORMAL）。
 */
public final class OrderCardForm {

    private OrderCardForm() {
    }

    /**
     * @param skuIds    订单行壳 SKU id（可空元素已忽略）
     * @param bindings  {@link com.liroam.catalog.SkuBindings#findByShellSkuIds} 结果
     * @param goodsType 行上壳商品类型；无绑定且需回落时使用
     * @return CardForm 名；无法判定时 {@code null}
     */
    public static String resolve(Collection<String> skuIds, Map<String, SkuBinding> bindings, Collection<String> goodsType) {
        Set<String> ids = new LinkedHashSet<>();
        if (skuIds != null) {
            for (String id : skuIds) {
                if (id != null && !id.isBlank()) {
                    ids.add(id.trim());
                }
            }
        }
        String fromBinding = fromBindings(ids, bindings);
        if (fromBinding != null) {
            return fromBinding;
        }
        return fromGoodsTypes(goodsType);
    }

    private static String fromBindings(Set<String> skuIds, Map<String, SkuBinding> bindings) {
        if (bindings == null || bindings.isEmpty() || skuIds.isEmpty()) {
            return null;
        }
        String first = null;
        for (String skuId : skuIds) {
            SkuBinding binding = bindings.get(skuId);
            if (binding == null || binding.form() == null || binding.form().isBlank()) {
                continue;
            }
            String form = CardForm.of(binding.form()).name();
            if (CardForm.shipsPhysically(form)) {
                return CardForm.PHYSICAL.name();
            }
            if (first == null) {
                first = form;
            }
        }
        return first;
    }

    private static String fromGoodsTypes(Collection<String> goodsTypes) {
        if (goodsTypes == null || goodsTypes.isEmpty()) {
            return null;
        }
        List<String> types = goodsTypes.stream().filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).toList();
        if (types.isEmpty()) {
            return null;
        }
        if (types.stream().anyMatch(ShellSkuDirectory.PHYSICAL_GOODS::equals)) {
            return CardForm.PHYSICAL.name();
        }
        // 旅行卡虚拟货：eSIM / 软卡在绑定缺失时都按 eSIM 展示按钮（查看卡）
        if (types.stream().anyMatch(ShellSkuDirectory.VIRTUAL_GOODS::equals)) {
            return CardForm.ESIM.name();
        }
        return null;
    }
}
