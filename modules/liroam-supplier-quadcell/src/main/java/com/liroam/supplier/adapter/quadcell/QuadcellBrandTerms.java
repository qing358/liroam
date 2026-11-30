package com.liroam.supplier.adapter.quadcell;

import java.util.List;

import com.liroam.supplier.spi.SupplierBrandTerms;

/** 供白牌说明清洗层经 {@link java.util.ServiceLoader} 发现的上游商号词表。 */
public final class QuadcellBrandTerms implements SupplierBrandTerms {

    @Override
    public List<String> terms() {
        return List.of("Quadcell");
    }
}
