package com.liroam.pricing.catalog;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.boot.json.JsonParserFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.support.TransactionOperations;

import com.liroam.catalog.CardForm;
import com.liroam.catalog.SkuBinding;
import com.liroam.catalog.SkuBinding.KycGateMode;
import com.liroam.catalog.SkuBinding.ListingState;
import com.liroam.catalog.SkuBindings;
import com.liroam.catalog.SupplierAdapterRegistry;
import com.liroam.catalog.SupplierDirectory;
import com.liroam.common.audit.AuditLog;
import com.liroam.common.web.UserFacingException;
import com.liroam.pricing.catalog.ShellSkuDirectory.ShellSku;
import com.liroam.pricing.price.PriceVersions;
import com.liroam.pricing.tariff.CardForms;
import com.liroam.supplier.spi.SupplierCatalogPort.CatalogCapabilities;
import com.liroam.supplier.spi.SupplierCatalogPort.RemotePackage;
import com.liroam.supplier.spi.SupplierCatalogPort.RemoteProfileOption;

/**
 * 后台「旅行卡商品」：套餐模板、套餐映射（领域套餐 → 上游套餐码）、SKU 绑定与上下架。
 * 绑定的供应商/卡产品/区域/套餐一律从套餐映射带出，避免两处口径；首次上架后由库触发器锁定。
 */
public class CatalogAdmin {

    private static final long GB = 1024L * 1024 * 1024;

    /** @param dataGb null = 不限量 */
    public record NewPlanTemplate(String name, Integer dataGb, Integer voiceMinutes, Integer smsCount, int validityDays) {
    }

    /** @param kind BASE / TOP_UP */
    public record NewOffering(long supplierId, long cardProductId, Long regionId, Long regionGroupId, long planTemplateId, String kind,
            String upstreamPackageCode, String svcCode, Map<String, String> upstreamPayload, List<String> regionCodes) {

        public NewOffering {
            Map<String, String> merged = new LinkedHashMap<>();
            if (upstreamPayload != null) {
                upstreamPayload.forEach((k, v) -> {
                    if (k != null && !k.isBlank() && v != null && !v.isBlank()) {
                        merged.put(k.trim(), v.trim());
                    }
                });
            }
            if (svcCode != null && !svcCode.isBlank()) {
                merged.put("svcCode", svcCode.trim());
            }
            String resolvedSvcCode = merged.get("svcCode");
            svcCode = (resolvedSvcCode == null || resolvedSvcCode.isBlank()) ? null : resolvedSvcCode;
            upstreamPayload = merged.isEmpty() ? null : Map.copyOf(merged);
        }

        public NewOffering(long supplierId, long cardProductId, Long regionId, Long regionGroupId, long planTemplateId, String kind,
                String upstreamPackageCode, Map<String, String> upstreamPayload) {
            this(supplierId, cardProductId, regionId, regionGroupId, planTemplateId, kind, upstreamPackageCode, null, upstreamPayload, null);
        }

        public NewOffering(long supplierId, long cardProductId, Long regionId, Long regionGroupId, long planTemplateId, String kind,
                String upstreamPackageCode) {
            this(supplierId, cardProductId, regionId, regionGroupId, planTemplateId, kind, upstreamPackageCode, null, null, null);
        }

        public NewOffering(long supplierId, long cardProductId, long regionId, long planTemplateId, String kind, String upstreamPackageCode) {
            this(supplierId, cardProductId, regionId, null, planTemplateId, kind, upstreamPackageCode, null, null, null);
        }
    }

    /** @param kycGateMode null = 区域需实名则 PROMPT，否则 NONE；@param numberedGate null = 跟卡产品「含号码」 */
    public record NewSku(String shellSkuId, long offeringId, String form, KycGateMode kycGateMode, Boolean numberedGate) {
    }

    /** @param softFeeAvailable 供应商当前资费表报了「纯软件卡 Profile」卡费，运营才能开卖软卡 */
    public record CardProductRow(long id, long supplierId, String supplierCode, String name, boolean capData, boolean capVoice, boolean capSms,
            boolean hasNumber, String allowedForms, boolean softFeeAvailable) {
    }

    public record PlanTemplateRow(long id, String name, Long dataQuotaBytes, Long voiceSeconds, Integer smsCount, int validityDays) {
    }

    public record OfferingRow(long id, long supplierId, String supplierCode, long cardProductId, String cardProductName, Long regionId,
            Long regionGroupId, String regionName, long planTemplateId, String planName, String kind, String upstreamPackageCode,
            Map<String, String> upstreamPayload, boolean enabled) {
    }

    public record SkuRow(long id, String shellSkuId, String shellGoodsId, String skuKind, String supplierCode, String cardProductName,
            String regionName, String planName, String form, String kycGateMode, boolean numberedGate, String listingState, boolean locked,
            Long priceFen) {
    }

    private record Offering(long id, long supplierId, long cardProductId, Long regionId, Long regionGroupId, long planTemplateId, String kind,
            String allowedForms, boolean hasNumber, Boolean kycRequired, String regionName, String restrictionNote) {
    }

    private record GroupMemberRule(String regionName, boolean kycRequired, String restrictionNote) {
    }

    private final JdbcClient jdbc;
    private final TransactionOperations tx;
    private final SkuBindings bindings;
    private final PriceVersions prices;
    private final ShellSkuDirectory shell;
    private final AuditLog audit;
    private final SupplierDirectory suppliers;
    private final SupplierAdapterRegistry adapters;

    public record CreateRemoteProfileRequest(String code, String name, String pvrLbl, Boolean network4g, Boolean network5g,
            List<String> networks, Boolean data, Boolean voice, Boolean sms, List<String> services, List<String> areaCodes) {

        public CreateRemoteProfileRequest(String name, String pvrLbl, Boolean network4g, Boolean network5g,
                Boolean data, Boolean voice, Boolean sms, List<String> areaCodes) {
            this(null, name, pvrLbl, network4g, network5g, null, data, voice, sms, null, areaCodes);
        }
    }

    public record CreateRemotePackageRequest(String codeSuffix, String name, int dataMb, int validityDays,
            Long regionId, Long regionGroupId, List<String> areaCodes, List<String> regionCodes,
            Integer dTrim, Integer quotaType, Boolean fupEnabled, Integer fupSpeedKbps, Boolean apnSetting, Integer cycleNum) {

        public CreateRemotePackageRequest(String codeSuffix, String name, int dataMb, int validityDays,
                Long regionId, Long regionGroupId, List<String> areaCodes) {
            this(codeSuffix, name, dataMb, validityDays, regionId, regionGroupId, areaCodes, null, 1, 1, false, null, false, 1);
        }
    }

    public record ScopeResolution(Long regionId, Long regionGroupId, List<String> regionCodes) {
    }

    public long resolveSupplierId(String supplierIdOrCode) {
        if (supplierIdOrCode == null || supplierIdOrCode.isBlank()) {
            throw new UserFacingException("请指定供应商");
        }
        String trimmed = supplierIdOrCode.trim();
        if (trimmed.matches("\\d+")) {
            return Long.parseLong(trimmed);
        }
        return jdbc.sql("""
                SELECT id FROM lr_supplier
                 WHERE LOWER(code) = LOWER(?) OR LOWER(adapter_key) = LOWER(?)
                 ORDER BY id LIMIT 1
                """).params(trimmed, trimmed).query(Long.class).optional()
                .orElseThrow(() -> new UserFacingException("找不到供应商：" + trimmed));
    }

    public RemoteProfileOption createRemoteProfileOption(long supplierId, CreateRemoteProfileRequest req, String actor) {
        if (req == null) {
            throw new UserFacingException("请填写新建上游服务配置参数");
        }
        var port = catalogPort(supplierId)
                .filter(p -> p.catalogCapabilities().canCreateProfileOption() || p.canCreateProfileOption())
                .orElseThrow(() -> new UserFacingException("该供应商不支持在后台直建上游服务配置码"));
        var cmd = new com.liroam.supplier.spi.SupplierCatalogPort.CreateRemoteProfileCommand(
                req.code(), req.name(), req.pvrLbl(), req.network4g(), req.network5g(), req.networks(),
                req.data(), req.voice(), req.sms(), req.services(), req.areaCodes());
        RemoteProfileOption created = unwrap(port.createProfileOption(cmd), "创建上游服务配置码失败");
        audit.record(actor, "UPSTREAM_PROFILE_CREATE", "SUPPLIER", Long.toString(supplierId), null,
                "{\"svcCode\":\"" + escapeJson(created.code()) + "\",\"name\":\"" + escapeJson(created.name()) + "\"}");
        return created;
    }

    public CatalogAdmin(JdbcClient jdbc, TransactionOperations tx, SkuBindings bindings, PriceVersions prices, ShellSkuDirectory shell, AuditLog audit) {
        this(jdbc, tx, bindings, prices, shell, audit, null, null);
    }

    public CatalogAdmin(JdbcClient jdbc, TransactionOperations tx, SkuBindings bindings, PriceVersions prices, ShellSkuDirectory shell, AuditLog audit,
            SupplierDirectory suppliers, SupplierAdapterRegistry adapters) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.bindings = bindings;
        this.prices = prices;
        this.shell = shell;
        this.audit = audit;
        this.suppliers = suppliers;
        this.adapters = adapters;
    }

    public CatalogCapabilities upstreamCapabilities(long supplierId) {
        return catalogPort(supplierId).map(com.liroam.supplier.spi.SupplierCatalogPort::catalogCapabilities)
                .orElse(CatalogCapabilities.NONE);
    }

    public List<RemotePackage> remotePackages(long supplierId) {
        return catalogPort(supplierId)
                .filter(p -> p.catalogCapabilities().canListPackages())
                .map(p -> unwrap(p.listPackages(), "拉取上游流量包失败"))
                .orElse(List.of());
    }

    public List<RemoteProfileOption> remoteProfileOptions(long supplierId) {
        return catalogPort(supplierId)
                .filter(p -> p.catalogCapabilities().canListProfileOptions())
                .map(p -> unwrap(p.listProfileOptions(), "拉取上游服务配置失败"))
                .orElse(List.of());
    }

    public RemotePackage createRemotePackage(long supplierId, CreateRemotePackageRequest req, String actor) {
        if (req == null) {
            throw new UserFacingException("请填写新建上游流量包参数");
        }
        var port = catalogPort(supplierId)
                .filter(p -> p.catalogCapabilities().canCreatePackage())
                .orElseThrow(() -> new UserFacingException("该供应商不支持在后台直建上游流量包"));
        List<String> areaCodes = resolveAreaCodes(req);
        if (areaCodes.isEmpty()) {
            throw new UserFacingException("请选择适用区域或填写国家/地区码");
        }
        var spec = new com.liroam.supplier.spi.SupplierCatalogPort.CreatePackageSpec(
                req.codeSuffix(), req.name(), req.dataMb(), req.validityDays(), areaCodes,
                req.dTrim(), req.quotaType(), req.fupEnabled(), req.fupSpeedKbps(), req.apnSetting(), req.cycleNum());
        RemotePackage created = unwrap(port.createPackage(spec), "创建上游流量包失败");
        audit.record(actor, "UPSTREAM_PACKAGE_CREATE", "SUPPLIER", Long.toString(supplierId), null,
                "{\"packageCode\":\"" + escapeJson(created.packageCode()) + "\",\"dataMb\":" + created.dataMb()
                        + ",\"validityDays\":" + created.validityDays() + "}");
        return created;
    }

    private java.util.Optional<com.liroam.supplier.spi.SupplierCatalogPort> catalogPort(long supplierId) {
        if (suppliers == null || adapters == null) {
            return java.util.Optional.empty();
        }
        return suppliers.find(supplierId)
                .flatMap(s -> adapters.find(s.adapterKey()))
                .flatMap(com.liroam.supplier.spi.SupplierAdapter::catalog);
    }

    private List<String> resolveAreaCodes(CreateRemotePackageRequest req) {
        List<String> rawCodes = (req.regionCodes() != null && !req.regionCodes().isEmpty()) ? req.regionCodes() : req.areaCodes();
        if (rawCodes != null && !rawCodes.isEmpty()) {
            List<String> normalized = normalizeRegionCodes(rawCodes);
            if (!normalized.isEmpty()) {
                return normalized;
            }
        }
        if (req.regionId() != null) {
            return jdbc.sql("SELECT code FROM lr_usage_region WHERE id = ?").param(req.regionId()).query(String.class).list();
        }
        if (req.regionGroupId() != null) {
            return jdbc.sql("""
                    SELECT r.code FROM lr_region_group_member m
                      JOIN lr_usage_region r ON r.id = m.region_id
                     WHERE m.group_id = ?
                     ORDER BY r.code
                    """).param(req.regionGroupId()).query(String.class).list();
        }
        return List.of();
    }

    public static List<String> normalizeRegionCodes(List<String> regionCodes) {
        if (regionCodes == null || regionCodes.isEmpty()) {
            return List.of();
        }
        return regionCodes.stream()
                .filter(java.util.Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toUpperCase(java.util.Locale.ROOT))
                .distinct()
                .sorted()
                .toList();
    }

    private static <T> T unwrap(com.liroam.supplier.spi.Outcome<T> outcome, String prefix) {
        if (outcome instanceof com.liroam.supplier.spi.Outcome.Ok<T>(T value)) {
            return value;
        }
        if (outcome instanceof com.liroam.supplier.spi.Outcome.Rejected<T> r) {
            throw new UserFacingException(prefix + "：" + r.message());
        }
        if (outcome instanceof com.liroam.supplier.spi.Outcome.Retryable<T> r) {
            throw new UserFacingException(prefix + "（可重试）：" + r.reason());
        }
        if (outcome instanceof com.liroam.supplier.spi.Outcome.Unknown<T> u) {
            throw new UserFacingException(prefix + "：" + u.reason());
        }
        throw new UserFacingException(prefix);
    }

    private record ProductForms(long id, long supplierId, String allowedForms) {
    }

    public List<CardProductRow> cardProducts() {
        Map<Long, Boolean> soft = new HashMap<>();
        return jdbc.sql("""
                SELECT p.id, p.supplier_id, s.code AS supplier_code, p.name, p.cap_data, p.cap_voice, p.cap_sms, p.has_number, p.allowed_forms,
                       FALSE AS soft_fee_available
                  FROM lr_card_product p JOIN lr_supplier s ON s.id = p.supplier_id ORDER BY p.supplier_id, p.id
                """).query(CardProductRow.class).list().stream()
                .map(p -> new CardProductRow(p.id(), p.supplierId(), p.supplierCode(), p.name(), p.capData(), p.capVoice(), p.capSms(), p.hasNumber(),
                        p.allowedForms(), soft.computeIfAbsent(p.supplierId(), this::activeSheetPricesSoft)))
                .toList();
    }

    /** 软卡由运营按卡产品打开：须当前资费表报了软卡卡费；关闭前须先下架在售的软卡商品。 */
    public void setSoftEnabled(long cardProductId, boolean enabled, String actor) {
        tx.executeWithoutResult(s -> {
            ProductForms p = jdbc.sql("SELECT id, supplier_id, allowed_forms FROM lr_card_product WHERE id = ? FOR UPDATE").param(cardProductId)
                    .query(ProductForms.class).optional().orElseThrow(() -> new UserFacingException("卡产品不存在"));
            if (CardForms.allows(p.allowedForms(), CardForms.SOFT) == enabled) {
                return;
            }
            if (enabled && !activeSheetPricesSoft(p.supplierId())) {
                throw new UserFacingException("当前资费表没有纯软件卡 Profile 卡费，不能开卖软卡");
            }
            if (!enabled && jdbc.sql("SELECT COUNT(*) FROM lr_sku_binding WHERE card_product_id = ? AND form = 'SOFT' AND listing_state = 'LISTED'")
                    .param(cardProductId).query(Integer.class).single() > 0) {
                throw new UserFacingException("该卡产品还有在售的软卡商品，请先下架");
            }
            String forms = enabled ? p.allowedForms() + "," + CardForms.SOFT
                    : Arrays.stream(p.allowedForms().split(",")).map(String::trim).filter(f -> !CardForms.SOFT.equalsIgnoreCase(f))
                            .collect(Collectors.joining(","));
            jdbc.sql("UPDATE lr_card_product SET allowed_forms = ?, updated_at = UTC_TIMESTAMP(3) WHERE id = ?").params(forms, cardProductId).update();
            audit.record(actor, "CARD_PRODUCT_UPDATE", "CARD_PRODUCT", Long.toString(cardProductId), "{\"allowedForms\":\"" + p.allowedForms() + "\"}",
                    "{\"allowedForms\":\"" + forms + "\",\"soft\":" + enabled + "}");
        });
    }

    private boolean activeSheetPricesSoft(long supplierId) {
        return CardForms.pricesSoft(jdbc.sql("""
                SELECT l.item_raw FROM lr_tariff_line l JOIN lr_tariff_sheet t ON t.id = l.sheet_id
                 WHERE t.supplier_id = ? AND t.status = 'ACTIVE' AND l.kind = 'CARD_FEE'
                """).param(supplierId).query(String.class).list());
    }

    /** 含号码由运营按卡产品资料设定（资费表不给）。 */
    public void setHasNumber(long cardProductId, boolean hasNumber, String actor) {
        if (jdbc.sql("UPDATE lr_card_product SET has_number = ? WHERE id = ?").params(hasNumber, cardProductId).update() == 0) {
            throw new UserFacingException("卡产品不存在");
        }
        audit.record(actor, "CARD_PRODUCT_UPDATE", "CARD_PRODUCT", Long.toString(cardProductId), null, "{\"hasNumber\":" + hasNumber + "}");
    }

    public List<PlanTemplateRow> planTemplates() {
        return jdbc.sql("SELECT id, name, data_quota_bytes, voice_seconds, sms_count, validity_days FROM lr_plan_template ORDER BY id DESC")
                .query(PlanTemplateRow.class).list().stream()
                .map(t -> new PlanTemplateRow(t.id(), unescapeSafeEntities(t.name()), t.dataQuotaBytes(), t.voiceSeconds(), t.smsCount(), t.validityDays()))
                .toList();
    }

    public long createPlanTemplate(NewPlanTemplate t, String actor) {
        if (t == null || t.name() == null || t.name().isBlank()) {
            throw new UserFacingException("请填写套餐名称");
        }
        if (t.validityDays() <= 0) {
            throw new UserFacingException("有效天数须大于 0");
        }
        if (negative(t.dataGb()) || negative(t.voiceMinutes()) || negative(t.smsCount())) {
            throw new UserFacingException("额度不能为负数");
        }
        String cleanName = unescapeSafeEntities(t.name().trim());
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO lr_plan_template (name, data_quota_bytes, voice_seconds, sms_count, validity_days) VALUES (?, ?, ?, ?, ?)")
                .params(cleanName, t.dataGb() == null ? null : t.dataGb() * GB, t.voiceMinutes() == null ? null : t.voiceMinutes() * 60L,
                        t.smsCount(), t.validityDays())
                .update(keys);
        long id = keys.getKey().longValue();
        audit.record(actor, "PLAN_TEMPLATE_CREATE", "PLAN_TEMPLATE", Long.toString(id), null, null);
        return id;
    }

    static String unescapeSafeEntities(String text) {
        if (text == null) {
            return null;
        }
        return text
                .replace("&#43;", "+")
                .replace("&#61;", "=")
                .replace("&#64;", "@")
                .replace("&#39;", "'")
                .replace("&#xff08;", "（")
                .replace("&#xff09;", "）")
                .replace("&#xff0c;", "，")
                .replace("&#xff1b;", "；")
                .replace("&#xff1a;", "：")
                .replace("&#xff01;", "！")
                .replace("&#xff1f;", "？")
                .replace("&#x3001;", "、")
                .replace("&#x3002;", "。")
                .replace("&amp;", "&");
    }

    private record OfferingDbRow(long id, long supplierId, String supplierCode, long cardProductId, String cardProductName, Long regionId,
            Long regionGroupId, String regionName, long planTemplateId, String planName, String kind, String upstreamPackageCode,
            String upstreamPayloadJson, boolean enabled) {
    }

    public List<OfferingRow> offerings() {
        return jdbc.sql("""
                SELECT o.id, o.supplier_id, s.code AS supplier_code, o.card_product_id, p.name AS card_product_name, o.region_id,
                       o.region_group_id, COALESCE(r.name_zh, g.name_zh) AS region_name, o.plan_template_id, t.name AS plan_name, o.kind,
                       o.upstream_package_code, o.upstream_payload_json, o.enabled
                  FROM lr_supplier_offering o
                  JOIN lr_supplier s ON s.id = o.supplier_id
                  JOIN lr_card_product p ON p.id = o.card_product_id
                  JOIN lr_plan_template t ON t.id = o.plan_template_id
                  LEFT JOIN lr_usage_region r ON r.id = o.region_id
                  LEFT JOIN lr_region_group g ON g.id = o.region_group_id
                 ORDER BY o.id DESC
                """).query(OfferingDbRow.class).list().stream()
                .map(r -> new OfferingRow(r.id(), r.supplierId(), r.supplierCode(), r.cardProductId(), unescapeSafeEntities(r.cardProductName()), r.regionId(),
                        r.regionGroupId(), unescapeSafeEntities(r.regionName()), r.planTemplateId(), unescapeSafeEntities(r.planName()), r.kind(), r.upstreamPackageCode(),
                        parsePayload(r.upstreamPayloadJson()), r.enabled()))
                .toList();
    }

    public ScopeResolution resolveScope(long cardProductId, Long regionId, Long regionGroupId, List<String> regionCodes,
            boolean createIfAbsent, String actor) {
        com.liroam.pricing.tariff.TariffImports.syncBaseResourceTariffIfNeeded(jdbc, cardProductId);
        List<String> normalized = normalizeRegionCodes(regionCodes);
        if (!normalized.isEmpty()) {
            record RegionMeta(long id, String code, String nameZh, String continent, boolean covered) {
            }
            List<RegionMeta> metas = jdbc.sql("""
                    SELECT r.id, r.code, r.name_zh, r.continent,
                           EXISTS (SELECT 1 FROM lr_card_product_region cpr
                                    WHERE cpr.card_product_id = :product AND cpr.region_id = r.id AND cpr.active = 1) AS covered
                      FROM lr_usage_region r
                     WHERE r.code IN (:codes)
                     ORDER BY r.code
                    """).param("product", cardProductId).param("codes", normalized).query(RegionMeta.class).list();
            Map<String, RegionMeta> byCode = metas.stream().collect(Collectors.toMap(RegionMeta::code, m -> m, (a, b) -> a, LinkedHashMap::new));
            List<String> uncovered = new java.util.ArrayList<>();
            for (String code : normalized) {
                RegionMeta meta = byCode.get(code);
                if (meta == null) {
                    uncovered.add(code);
                } else if (!meta.covered()) {
                    uncovered.add(code + "（" + meta.nameZh() + "）");
                }
            }
            if (!uncovered.isEmpty()) {
                throw new UserFacingException("所选国家/地区不在当前卡产品启用资费表覆盖范围内：" + String.join("、", uncovered));
            }
            if (normalized.size() == 1 && regionGroupId == null) {
                return new ScopeResolution(byCode.get(normalized.getFirst()).id(), null, normalized);
            }
            Long existingGroupId = findMatchingRegionGroup(normalized);
            if (existingGroupId != null) {
                return new ScopeResolution(null, existingGroupId, normalized);
            }
            if (!createIfAbsent) {
                return new ScopeResolution(null, -1L, normalized);
            }
            long createdGroupId = createRegionGroupForCodes(normalized);
            return new ScopeResolution(null, createdGroupId, normalized);
        }
        if ((regionId == null) == (regionGroupId == null)) {
            throw new UserFacingException("使用区域与区域组须二选一");
        }
        return new ScopeResolution(regionId, regionGroupId, List.of());
    }

    private Long findMatchingRegionGroup(List<String> sortedCodes) {
        record GroupMemberCode(long groupId, String code) {
        }
        List<GroupMemberCode> rows = jdbc.sql("""
                SELECT m.group_id, r.code
                  FROM lr_region_group_member m
                  JOIN lr_usage_region r ON r.id = m.region_id
                 ORDER BY m.group_id, r.code
                """).query(GroupMemberCode.class).list();
        Map<Long, List<String>> byGroup = new LinkedHashMap<>();
        for (GroupMemberCode row : rows) {
            byGroup.computeIfAbsent(row.groupId(), k -> new java.util.ArrayList<>()).add(row.code().toUpperCase(java.util.Locale.ROOT));
        }
        for (Map.Entry<Long, List<String>> entry : byGroup.entrySet()) {
            List<String> members = entry.getValue().stream().distinct().sorted().toList();
            if (members.equals(sortedCodes)) {
                return entry.getKey();
            }
        }
        return null;
    }

    private long createRegionGroupForCodes(List<String> sortedCodes) {
        record RegionInfo(long id, String code, String nameZh, String continent) {
        }
        List<RegionInfo> infos = jdbc.sql("""
                SELECT id, code, name_zh, continent FROM lr_usage_region WHERE code IN (:codes) ORDER BY code
                """).param("codes", sortedCodes).query(RegionInfo.class).list();
        String prefixCodes = sortedCodes.subList(0, Math.min(3, sortedCodes.size())).stream().collect(Collectors.joining("_"));
        String hash = String.format("%04X", Math.abs(sortedCodes.toString().hashCode()) & 0xFFFF);
        String baseGroupCode = "GRP_" + prefixCodes + "_" + hash;
        String groupCode = baseGroupCode.length() > 32 ? baseGroupCode.substring(0, 32) : baseGroupCode;
        int suffix = 1;
        while (jdbc.sql("SELECT COUNT(*) FROM lr_region_group WHERE code = ?").param(groupCode).query(Integer.class).single() > 0) {
            groupCode = (baseGroupCode.length() > 28 ? baseGroupCode.substring(0, 28) : baseGroupCode) + "_" + (suffix++);
        }
        List<String> namesZh = infos.stream().map(RegionInfo::nameZh).toList();
        String nameZh = namesZh.size() <= 5
                ? String.join("/", namesZh)
                : String.join("/", namesZh.subList(0, 4)) + "等" + namesZh.size() + "地";
        String nameEn = String.join("/", sortedCodes);
        String continent = infos.stream().map(RegionInfo::continent).filter(c -> c != null && !c.isBlank()).findFirst().orElse("亚洲");
        GeneratedKeyHolder groupKeys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO lr_region_group (code, name_zh, name_en, kind, continent)
                VALUES (?, ?, ?, 'REGION_GROUP', ?)
                """).params(groupCode, nameZh, nameEn, continent).update(groupKeys);
        long groupId = groupKeys.getKey().longValue();
        for (RegionInfo info : infos) {
            jdbc.sql("INSERT INTO lr_region_group_member (group_id, region_id) VALUES (?, ?)").params(groupId, info.id()).update();
        }
        return groupId;
    }

    public long createOffering(NewOffering o, String actor) {
        if (o.upstreamPackageCode() == null || o.upstreamPackageCode().isBlank()) {
            throw new UserFacingException("请填写上游套餐码");
        }
        if (!"BASE".equals(o.kind()) && !"TOP_UP".equals(o.kind())) {
            throw new UserFacingException("套餐类别只能是首购或加包");
        }
        ScopeResolution scope = resolveScope(o.cardProductId(), o.regionId(), o.regionGroupId(), o.regionCodes(), true, actor);
        Long targetRegionId = scope.regionId();
        Long targetRegionGroupId = scope.regionGroupId();
        Long productSupplier = jdbc.sql("SELECT supplier_id FROM lr_card_product WHERE id = ?").param(o.cardProductId()).query(Long.class).optional()
                .orElseThrow(() -> new UserFacingException("卡产品不存在"));
        if (productSupplier != o.supplierId()) {
            throw new UserFacingException("卡产品不属于该供应商");
        }
        if (targetRegionId != null) {
            if (jdbc.sql("SELECT COUNT(*) FROM lr_card_product_region WHERE card_product_id = ? AND region_id = ? AND active = 1")
                    .params(o.cardProductId(), targetRegionId).query(Integer.class).single() == 0) {
                throw new UserFacingException("该卡产品当前资费不覆盖这个使用区域");
            }
        } else {
            List<Long> members = jdbc.sql("""
                    SELECT m.region_id FROM lr_region_group g JOIN lr_region_group_member m ON m.group_id = g.id WHERE g.id = ?
                    """).param(targetRegionGroupId).query(Long.class).list();
            if (members.isEmpty()) {
                throw new UserFacingException("区域组不存在或未配置成员国家/地区");
            }
            int covered = jdbc.sql("""
                    SELECT COUNT(*) FROM lr_card_product_region WHERE card_product_id = :product AND region_id IN (:members) AND active = 1
                    """).param("product", o.cardProductId()).param("members", members).query(Integer.class).single();
            if (covered < members.size()) {
                throw new UserFacingException("该卡产品当前资费不覆盖区域组内的全部国家/地区");
            }
        }
        if (jdbc.sql("SELECT COUNT(*) FROM lr_plan_template WHERE id = ?").param(o.planTemplateId()).query(Integer.class).single() == 0) {
            throw new UserFacingException("套餐模板不存在");
        }
        String payloadJson = toPayloadJson(o.upstreamPayload());
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO lr_supplier_offering (supplier_id, card_product_id, region_id, region_group_id, plan_template_id, kind,
                                                  upstream_package_code, upstream_payload_json)
                VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS JSON))
                """).params(o.supplierId(), o.cardProductId(), targetRegionId, targetRegionGroupId, o.planTemplateId(), o.kind(),
                o.upstreamPackageCode().trim(), payloadJson).update(keys);
        long id = keys.getKey().longValue();
        audit.record(actor, "OFFERING_CREATE", "OFFERING", Long.toString(id), null, payloadJson);
        return id;
    }

    private static Map<String, String> parsePayload(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        return JsonParserFactory.getJsonParser().parseMap(json).entrySet().stream()
                .filter(e -> e.getValue() != null && !String.valueOf(e.getValue()).isBlank())
                .collect(Collectors.toMap(Map.Entry::getKey, e -> String.valueOf(e.getValue()), (a, b) -> b, LinkedHashMap::new));
    }

    private static String toPayloadJson(Map<String, String> payload) {
        if (payload == null || payload.isEmpty()) {
            return null;
        }
        Map<String, String> clean = new LinkedHashMap<>();
        payload.forEach((k, v) -> {
            if (k != null && !k.isBlank() && v != null && !v.isBlank()) {
                clean.put(k.trim(), v.trim());
            }
        });
        if (clean.isEmpty()) {
            return null;
        }
        return clean.entrySet().stream()
                .map(e -> "\"" + escapeJson(e.getKey()) + "\":\"" + escapeJson(e.getValue()) + "\"")
                .collect(Collectors.joining(",", "{", "}"));
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public List<SkuRow> skus() {
        return jdbc.sql("""
                SELECT b.id, b.li_goods_sku_id AS shell_sku_id, b.li_goods_id AS shell_goods_id, b.sku_kind, s.code AS supplier_code,
                       p.name AS card_product_name, COALESCE(r.name_zh, g.name_zh) AS region_name, t.name AS plan_name, b.form, b.kyc_gate_mode,
                       b.numbered_gate, b.listing_state, b.locked_at IS NOT NULL AS locked, v.price_cny_fen AS price_fen
                  FROM lr_sku_binding b
                  JOIN lr_supplier s ON s.id = b.supplier_id
                  JOIN lr_card_product p ON p.id = b.card_product_id
                  JOIN lr_plan_template t ON t.id = b.plan_template_id
                  LEFT JOIN lr_usage_region r ON r.id = b.region_id
                  LEFT JOIN lr_region_group g ON g.id = b.region_group_id
                  LEFT JOIN lr_sku_price_version v ON v.sku_binding_id = b.id AND v.status = 'ACTIVE'
                 ORDER BY b.id DESC
                """).query(SkuRow.class).list().stream()
                .map(s -> new SkuRow(s.id(), s.shellSkuId(), s.shellGoodsId(), s.skuKind(), s.supplierCode(), unescapeSafeEntities(s.cardProductName()),
                        unescapeSafeEntities(s.regionName()), unescapeSafeEntities(s.planName()), s.form(), s.kycGateMode(), s.numberedGate(), s.listingState(), s.locked(),
                        s.priceFen()))
                .toList();
    }

    /** 列出尚未绑定旅行卡的壳商品 SKU，供后台下拉选择。 */
    public List<ShellSkuDirectory.ShellSkuOption> unboundShellSkus() {
        List<ShellSkuDirectory.ShellSkuOption> recent = shell.listRecent(200);
        if (recent.isEmpty()) {
            return List.of();
        }
        java.util.Set<String> bound = new java.util.HashSet<>(
                jdbc.sql("SELECT li_goods_sku_id FROM lr_sku_binding").query(String.class).list());
        return recent.stream().filter(s -> s.skuId() != null && !bound.contains(s.skuId())).toList();
    }

    public long createSku(NewSku n, String actor) {
        if (n == null || n.shellSkuId() == null || n.shellSkuId().isBlank()) {
            throw new UserFacingException("请填写壳商品 SKU");
        }
        String skuId = n.shellSkuId().trim();
        Offering o = jdbc.sql("""
                SELECT o.id, o.supplier_id, o.card_product_id, o.region_id, o.region_group_id, o.plan_template_id, o.kind, p.allowed_forms, p.has_number,
                       cpr.kyc_required, COALESCE(r.name_zh, g.name_zh) AS region_name, cpr.restriction_note
                  FROM lr_supplier_offering o
                  JOIN lr_card_product p ON p.id = o.card_product_id
                  LEFT JOIN lr_usage_region r ON r.id = o.region_id
                  LEFT JOIN lr_region_group g ON g.id = o.region_group_id
                  LEFT JOIN lr_card_product_region cpr ON cpr.card_product_id = o.card_product_id AND cpr.region_id = o.region_id AND cpr.active = 1
                 WHERE o.id = ? AND o.enabled = 1
                """).param(n.offeringId()).query(Offering.class).optional().orElseThrow(() -> new UserFacingException("套餐映射不存在或已停用"));
        com.liroam.pricing.tariff.TariffImports.syncBaseResourceTariffIfNeeded(jdbc, o.cardProductId());
        CardForm form = form(n.form(), o.allowedForms());
        boolean kycRequired = Boolean.TRUE.equals(o.kycRequired());
        if (o.regionGroupId() != null) {
            List<GroupMemberRule> groupRules = jdbc.sql("""
                    SELECT r.name_zh AS region_name, COALESCE(cpr.kyc_required, FALSE) AS kyc_required, cpr.restriction_note
                      FROM lr_region_group_member m
                      JOIN lr_usage_region r ON r.id = m.region_id
                      LEFT JOIN lr_card_product_region cpr ON cpr.card_product_id = ? AND cpr.region_id = m.region_id AND cpr.active = 1
                     WHERE m.group_id = ?
                    """).params(o.cardProductId(), o.regionGroupId()).query(GroupMemberRule.class).list();
            if (form == CardForm.SOFT) {
                for (GroupMemberRule mr : groupRules) {
                    if (CardForms.softUnsupported(mr.restrictionNote())) {
                        throw new UserFacingException(mr.regionName() + " 不支持纯软卡（资费表注明），请改用 eSIM 或实体卡");
                    }
                }
            }
            kycRequired = groupRules.stream().anyMatch(GroupMemberRule::kycRequired);
        } else if (form == CardForm.SOFT && CardForms.softUnsupported(o.restrictionNote())) {
            throw new UserFacingException(o.regionName() + " 不支持纯软卡（资费表注明），请改用 eSIM 或实体卡");
        }
        boolean topUp = "TOP_UP".equals(o.kind());
        if (topUp && form.shipsPhysically()) {
            throw new UserFacingException("加包不能绑实体卡形态");
        }
        ShellSku goods = shell.find(skuId).orElseThrow(() -> new UserFacingException("壳商品 SKU 不存在"));
        String expectedType = form.shipsPhysically() ? ShellSkuDirectory.PHYSICAL_GOODS : ShellSkuDirectory.VIRTUAL_GOODS;
        if (!expectedType.equals(goods.goodsType())) {
            throw new UserFacingException("eSIM / 软卡须绑虚拟商品；实体卡须绑实物商品");
        }
        if (bindings.findByShellSkuId(skuId).isPresent()) {
            throw new UserFacingException("这个壳 SKU 已绑定旅行卡");
        }
        KycGateMode kyc = n.kycGateMode() != null ? n.kycGateMode() : kycRequired ? KycGateMode.PROMPT : KycGateMode.NONE;
        boolean numbered = n.numberedGate() != null ? n.numberedGate() : o.hasNumber();
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO lr_sku_binding (li_goods_sku_id, li_goods_id, sku_kind, supplier_id, card_product_id, region_id, region_group_id, form,
                                            plan_template_id, offering_id, kyc_gate_mode, numbered_gate, listing_state)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT')
                """).params(skuId, goods.goodsId(), topUp ? "TOP_UP" : "NEW_CARD", o.supplierId(), o.cardProductId(), o.regionId(),
                o.regionGroupId(), form.name(), o.planTemplateId(), o.id(), kyc.name(), numbered).update(keys);
        long id = keys.getKey().longValue();
        audit.record(actor, "SKU_BINDING_CREATE", "SKU_BINDING", Long.toString(id), null,
                "{\"sku\":\"" + skuId.replace("\"", "") + "\",\"offering\":" + o.id() + ",\"form\":\"" + form + "\"}");
        return id;
    }

    public void updateGates(long skuBindingId, KycGateMode kycGateMode, boolean numberedGate, String actor) {
        if (kycGateMode == null) {
            throw new UserFacingException("请选择实名闸");
        }
        SkuBinding b = require(skuBindingId);
        jdbc.sql("UPDATE lr_sku_binding SET kyc_gate_mode = ?, numbered_gate = ?, version = version + 1 WHERE id = ?")
                .params(kycGateMode.name(), numberedGate, b.id()).update();
        audit.record(actor, "SKU_BINDING_GATES", "SKU_BINDING", Long.toString(b.id()),
                "{\"kyc\":\"" + b.kycGateMode() + "\",\"numbered\":" + b.numberedGate() + "}",
                "{\"kyc\":\"" + kycGateMode + "\",\"numbered\":" + numberedGate + "}");
    }

    public void list(long skuBindingId, String actor) {
        tx.executeWithoutResult(s -> {
            SkuBinding b = require(skuBindingId);
            if (b.listingState() == ListingState.LISTED) {
                return;
            }
            boolean listable = jdbc.sql("SELECT COUNT(*) FROM lr_supplier WHERE id = ? AND enabled = 1 AND listing_enabled = 1")
                    .param(b.supplierId()).query(Integer.class).single() > 0;
            String allowedForms = jdbc.sql("SELECT allowed_forms FROM lr_card_product WHERE id = ?").param(b.cardProductId()).query(String.class).single();
            if (!CardForms.allows(allowedForms, b.form())) {
                throw new UserFacingException("该卡产品已不支持这种卡形态，不能上架");
            }
            if (prices.active(b.id()).isEmpty()) {
                throw new UserFacingException("请先设置售价");
            }
            if (!listable) {
                throw new UserFacingException("该供应商未开放上架");
            }
            move(b, ListingState.LISTED, actor);
        });
    }

    public void delist(long skuBindingId, String actor) {
        SkuBinding b = require(skuBindingId);
        if (b.listingState() == ListingState.LISTED) {
            move(b, ListingState.DELISTED, actor);
        }
    }

    /** 只删从未上架的草稿（连同它的成本/售价/调价建议）；上过架的只能下架。 */
    public void delete(long skuBindingId, String actor) {
        tx.executeWithoutResult(s -> {
            boolean draft = jdbc.sql("SELECT COUNT(*) FROM lr_sku_binding WHERE id = ? AND listing_state = 'DRAFT' AND locked_at IS NULL")
                    .param(require(skuBindingId).id()).query(Integer.class).single() > 0;
            if (!draft) {
                throw new UserFacingException("只能删除从未上架的草稿");
            }
            for (String table : List.of("lr_reprice_suggestion", "lr_sku_price_version", "lr_sku_cost_version")) {
                jdbc.sql("DELETE FROM " + table + " WHERE sku_binding_id = ?").param(skuBindingId).update();
            }
            jdbc.sql("DELETE FROM lr_sku_binding WHERE id = ?").param(skuBindingId).update();
            audit.record(actor, "SKU_BINDING_DELETE", "SKU_BINDING", Long.toString(skuBindingId), null, null);
        });
    }

    private void move(SkuBinding b, ListingState to, String actor) {
        jdbc.sql("UPDATE lr_sku_binding SET listing_state = ?, version = version + 1 WHERE id = ?").params(to.name(), b.id()).update();
        syncShellShelfState(b, to == ListingState.LISTED);
        audit.record(actor, "SKU_BINDING_" + to, "SKU_BINDING", Long.toString(b.id()), "{\"state\":\"" + b.listingState() + "\"}",
                "{\"state\":\"" + to + "\"}");
    }

    private void syncShellShelfState(SkuBinding b, boolean listed) {
        if (tableExists("li_goods_sku")) {
            jdbc.sql("UPDATE li_goods_sku SET market_enable = ?, auth_flag = 'PASS' WHERE id = ?")
                    .params(listed ? "UPPER" : "DOWN", b.shellSkuId()).update();
        }
        if (tableExists("li_goods")) {
            if (listed) {
                jdbc.sql("UPDATE li_goods SET market_enable = 'UPPER', auth_flag = 'PASS' WHERE id = ?")
                        .param(b.shellGoodsId()).update();
            } else {
                int remainingListed = jdbc.sql("SELECT COUNT(*) FROM lr_sku_binding WHERE li_goods_id = ? AND listing_state = 'LISTED'")
                        .param(b.shellGoodsId()).query(Integer.class).single();
                if (remainingListed == 0) {
                    jdbc.sql("UPDATE li_goods SET market_enable = 'DOWN' WHERE id = ?")
                            .param(b.shellGoodsId()).update();
                }
            }
        }
        if (tableExists("it_shell_sku")) {
            jdbc.sql("UPDATE it_shell_sku SET released = ? WHERE sku_id = ?")
                    .params(listed ? 1 : 0, b.shellSkuId()).update();
        }
    }

    boolean tableExists(String tableName) {
        return jdbc.sql("""
                SELECT COUNT(*) FROM information_schema.tables
                 WHERE table_schema = DATABASE() AND table_name = ?
                """).param(tableName).query(Integer.class).single() > 0;
    }

    private SkuBinding require(long id) {
        return bindings.findById(id).orElseThrow(() -> new UserFacingException("找不到这个旅行卡商品"));
    }

    private static CardForm form(String requested, String allowedForms) {
        CardForm form;
        try {
            form = CardForm.of(requested);
        } catch (IllegalArgumentException e) {
            throw new UserFacingException("请选择卡形态");
        }
        if (!CardForms.allows(allowedForms, form.name())) {
            throw new UserFacingException("该卡产品不支持这种卡形态");
        }
        return form;
    }

    private static boolean negative(Integer n) {
        return n != null && n < 0;
    }
}
