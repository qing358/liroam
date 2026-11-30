package com.liroam.supplier.spi;

import java.util.List;

/**
 * 供应商适配器通过 {@link java.util.ServiceLoader} 暴露其上游商号词表，
 * 供定价与区域说明清洗层统一替换为白牌「本站」，确保核心业务模块零厂商字面量。
 */
public interface SupplierBrandTerms {

    List<String> terms();
}
