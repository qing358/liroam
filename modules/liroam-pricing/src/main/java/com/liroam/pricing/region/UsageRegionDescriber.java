package com.liroam.pricing.region;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.simple.JdbcClient;

import com.liroam.catalog.SkuBinding;
import com.liroam.catalog.SkuBindings;
import com.liroam.common.web.UserFacingException;
import com.liroam.supplier.spi.SupplierBrandTerms;

/**
 * SKU 详情页「使用区域说明」的唯一生成器（§7.6）：区域与实名、限制说明全部来自资费表导出的可用区域
 * （{@code lr_card_product_region}）与卡产品级限制；单区域与区域组同一套文案。下单时 {@code fullText} 原文进快照。
 * 资费表原文里的供应商资源码、供应商名在这里统一清洗，买家各表面（详情、快照、老 PC）不再各自过滤。
 */
public class UsageRegionDescriber {

    private static final String THIS_CARD = "本卡";
    private static final String THIS_SITE = "本站";
    private static final String CODE_LIST_SEPARATOR = "\\s*(?:[/、,，]|或|和|及)\\s*";
    private static final List<String> DISCOVERED_UPSTREAM_BRANDS = ServiceLoader.load(SupplierBrandTerms.class).stream()
            .map(ServiceLoader.Provider::get)
            .flatMap(provider -> provider.terms().stream())
            .distinct()
            .toList();

    private final JdbcClient jdbc;
    private final SkuBindings bindings;

    public UsageRegionDescriber(JdbcClient jdbc, SkuBindings bindings) {
        this.jdbc = jdbc;
        this.bindings = bindings;
    }

    public UsageRegionView describe(long skuBindingId) {
        return describe(bindings.findById(skuBindingId).orElseThrow(() -> new UserFacingException("SKU 绑定 #" + skuBindingId + " 不存在")));
    }

    /** 壳 SKU 未绑定（普通商品）为空。 */
    public Optional<UsageRegionView> describeShellSku(String shellSkuId) {
        return bindings.findByShellSkuId(shellSkuId).map(this::describe);
    }

    private record RegionRow(long id, String code, String name, String continent, Boolean kycRequired, String note) {
    }

    private record RegionCarrierRow(long regionId, String carrierRaw) {
    }

    private UsageRegionView describe(SkuBinding sku) {
        com.liroam.pricing.tariff.TariffImports.syncBaseResourceTariffIfNeeded(jdbc, sku.cardProductId());
        List<String> resourceCodes = jdbc.sql("SELECT card_type_code FROM lr_card_product WHERE supplier_id = ?").param(sku.supplierId()).query(String.class).list();
        String cardTypeCode = jdbc.sql("SELECT card_type_code FROM lr_card_product WHERE id = ?").param(sku.cardProductId())
                .query(String.class).optional().orElse(null);
        List<String> supplierTerms = jdbc.sql("SELECT code, name FROM lr_supplier WHERE id = ?").param(sku.supplierId())
                .query((rs, i) -> List.of(rs.getString("code"), rs.getString("name"))).optional().orElse(List.of());
        String scope = sku.regionId() != null ? "r.id = ?" : "r.id IN (SELECT region_id FROM lr_region_group_member WHERE group_id = ?)";
        List<RegionRow> regionRows = jdbc.sql("""
                SELECT r.id, r.code, r.name_zh AS name, r.continent, cpr.kyc_required, cpr.restriction_note AS note
                  FROM lr_usage_region r
                  LEFT JOIN lr_card_product_region cpr ON cpr.region_id = r.id AND cpr.card_product_id = ? AND cpr.active = 1
                 WHERE """ + " " + scope + " ORDER BY r.code")
                .params(sku.cardProductId(), sku.regionId() != null ? sku.regionId() : sku.regionGroupId())
                .query(RegionRow.class).list();
        java.util.Map<Long, List<String>> carriersByRegion = carriersByRegion(
                sku.supplierId(), cardTypeCode, regionRows.stream().map(RegionRow::id).toList());
        List<UsageRegionView.Region> regions = regionRows.stream()
                .map(r -> new UsageRegionView.Region(
                        r.code(),
                        r.name(),
                        r.continent(),
                        Boolean.TRUE.equals(r.kycRequired()),
                        carriersByRegion.getOrDefault(r.id(), List.of()),
                        scrub(r.note(), resourceCodes, supplierTerms)))
                .toList();
        List<String> productNotes = jdbc.sql("""
                SELECT t.note FROM lr_card_product p,
                       JSON_TABLE(p.constraints_json, '$.notes[*]' COLUMNS (note TEXT PATH '$')) t
                 WHERE p.id = ?
                """).param(sku.cardProductId()).query(String.class).list();
        return compose(regions, productNotes.stream().map(n -> scrub(n, resourceCodes, supplierTerms)).toList());
    }

    private java.util.Map<Long, List<String>> carriersByRegion(long supplierId, String resourceCode, List<Long> regionIds) {
        if (resourceCode == null || regionIds.isEmpty()) {
            return java.util.Map.of();
        }
        java.util.Map<Long, List<String>> rawByRegion = new java.util.LinkedHashMap<>();
        jdbc.sql("""
                SELECT l.region_id, l.carrier_raw
                  FROM lr_tariff_line l
                  JOIN lr_tariff_sheet s ON s.id = l.sheet_id AND s.status = 'ACTIVE' AND s.supplier_id = :supplier
                 WHERE l.resource_code = :resource AND l.kind = 'DATA' AND l.region_id IN (:regions)
                """).param("supplier", supplierId).param("resource", resourceCode).param("regions", regionIds)
                .query(RegionCarrierRow.class).list()
                .forEach(row -> rawByRegion.computeIfAbsent(row.regionId(), k -> new ArrayList<>()).add(row.carrierRaw()));
        if (rawByRegion.isEmpty() && resourceCode.contains("_")) {
            String baseResource = resourceCode.substring(0, resourceCode.indexOf('_'));
            jdbc.sql("""
                    SELECT l.region_id, l.carrier_raw
                      FROM lr_tariff_line l
                      JOIN lr_tariff_sheet s ON s.id = l.sheet_id AND s.status = 'ACTIVE' AND s.supplier_id = :supplier
                     WHERE l.resource_code = :resource AND l.kind = 'DATA' AND l.region_id IN (:regions)
                    """).param("supplier", supplierId).param("resource", baseResource).param("regions", regionIds)
                    .query(RegionCarrierRow.class).list()
                    .forEach(row -> rawByRegion.computeIfAbsent(row.regionId(), k -> new ArrayList<>()).add(row.carrierRaw()));
        }
        java.util.Map<Long, List<String>> cleaned = new java.util.LinkedHashMap<>();
        rawByRegion.forEach((id, raws) -> cleaned.put(id, CarrierNames.cleanAll(raws)));
        return cleaned;
    }

    /** 连写的资源码（「A / B」「A或B」）合成一个「本卡」，供应商名与代码换成「本站」，并剥离批发侧 {@code (& ALL)} 标记；只换整串码，夹在更长数字字母里的不动。 */
    static String scrub(String text, Collection<String> resourceCodes, Collection<String> supplierTerms) {
        if (text == null) {
            return null;
        }
        String out = CarrierNames.stripWholesaleMarkers(text);
        String codes = alternation(resourceCodes);
        if (codes != null) {
            String code = "(?<![A-Za-z0-9_])(?:" + codes + ")(?![A-Za-z0-9_])";
            out = Pattern.compile(code + "(?:" + CODE_LIST_SEPARATOR + code + ")*").matcher(out).replaceAll(Matcher.quoteReplacement(THIS_CARD));
        }
        List<String> mergedSuppliers = new ArrayList<>(DISCOVERED_UPSTREAM_BRANDS);
        if (supplierTerms != null) {
            mergedSuppliers.addAll(supplierTerms);
        }
        String suppliers = alternation(mergedSuppliers.stream().filter(t -> t != null && t.strip().length() >= 2).toList());
        if (suppliers != null) {
            out = Pattern.compile("(?<![A-Za-z0-9_])(?:" + suppliers + ")(?![A-Za-z0-9_])", Pattern.CASE_INSENSITIVE).matcher(out)
                    .replaceAll(Matcher.quoteReplacement(THIS_SITE));
        }
        return out;
    }

    private static String alternation(Collection<String> terms) {
        List<String> quoted = terms.stream().filter(t -> t != null && !t.isBlank()).map(String::strip).distinct()
                .sorted(Comparator.comparingInt(String::length).reversed()).map(Pattern::quote).toList();
        return quoted.isEmpty() ? null : String.join("|", quoted);
    }

    static UsageRegionView compose(List<UsageRegionView.Region> regions, List<String> productNotes) {
        List<String> names = regions.stream().map(UsageRegionView.Region::name).toList();
        List<String> kycNames = regions.stream().filter(UsageRegionView.Region::kycRequired).map(UsageRegionView.Region::name).toList();
        String joined = String.join("、", names);

        StringBuilder headline = new StringBuilder("适用于").append(joined);
        if (names.size() > 1) {
            headline.append("（共 ").append(names.size()).append(" 个国家/地区）");
        }
        if (!kycNames.isEmpty()) {
            headline.append("；").append(String.join("、", kycNames)).append("需实名认证");
        }

        List<String> lines = new ArrayList<>();
        lines.add("适用国家/地区：" + joined);
        lines.add(kycNames.isEmpty() ? "实名要求：无需实名认证" : "需实名认证：" + String.join("、", kycNames));
        for (UsageRegionView.Region r : regions) {
            if (r.note() != null && !r.note().isBlank()) {
                lines.add("【" + r.name() + "】" + r.note());
            }
        }
        for (String note : productNotes) {
            lines.add("【使用限制】" + note);
        }
        return new UsageRegionView(headline.toString(), regions, String.join("\n", lines));
    }
}
