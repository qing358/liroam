package com.liroam.catalog;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.liroam.supplier.spi.SupplierAdapter;

/** 按 {@code lr_supplier.adapter_key}（= Bean 名）找适配器；上层不按供应商写分支。 */
public class SupplierAdapterRegistry {

    private final Map<String, SupplierAdapter> adaptersByKey;
    private final Set<String> simulatedKeys;
    private final boolean offerSimulated;

    /**
     * @param simulatedKeys  带 {@code @Simulated} 的适配器 Bean 名
     * @param offerSimulated 后台可否把供应商切到模拟实现（只 dev / test）；已在用的照常 {@link #find}
     */
    public SupplierAdapterRegistry(Map<String, SupplierAdapter> adaptersByKey, Set<String> simulatedKeys, boolean offerSimulated) {
        this.adaptersByKey = Map.copyOf(adaptersByKey);
        this.simulatedKeys = Set.copyOf(simulatedKeys);
        this.offerSimulated = offerSimulated;
    }

    public Optional<SupplierAdapter> find(String adapterKey) {
        return Optional.ofNullable(adaptersByKey.get(adapterKey));
    }

    public SupplierAdapter require(Supplier supplier) {
        return find(supplier.adapterKey()).orElseThrow(() -> new IllegalStateException(
                "供应商 " + supplier.code() + " 的适配器 " + supplier.adapterKey() + " 未装配"));
    }

    public boolean simulated(String adapterKey) {
        return simulatedKeys.contains(adapterKey);
    }

    /** 后台适配器下拉可选的 Bean 名，按名排序。 */
    public List<String> selectable() {
        return adaptersByKey.keySet().stream().filter(this::isSelectable).sorted().toList();
    }

    public boolean isSelectable(String adapterKey) {
        return adaptersByKey.containsKey(adapterKey) && (offerSimulated || !simulated(adapterKey));
    }
}
