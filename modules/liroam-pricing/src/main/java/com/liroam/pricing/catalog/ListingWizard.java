package com.liroam.pricing.catalog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

import com.liroam.catalog.CardForm;
import com.liroam.catalog.CatalogSettings;
import com.liroam.common.audit.AuditLog;
import com.liroam.common.setting.SettingScope;
import com.liroam.common.setting.Settings;
import com.liroam.common.web.UserFacingException;
import com.liroam.pricing.Json;
import com.liroam.pricing.catalog.CatalogAdmin.NewSku;
import com.liroam.pricing.catalog.ShellGoodsPublisher.FreightTemplateRef;
import com.liroam.pricing.catalog.ShellGoodsPublisher.GoodsListing;
import com.liroam.pricing.catalog.ShellGoodsPublisher.ListingSku;
import com.liroam.pricing.catalog.ShellGoodsPublisher.Published;
import com.liroam.pricing.catalog.ShellGoodsPublisher.StoreRef;
import com.liroam.pricing.price.PriceVersions;

/**
 * 旅行卡上架向导（B2 / K5）：一个壳商品 = 卡产品 × 使用区域 × 形态，每个所选套餐映射生成一个 SKU。
 * 同一事务里以自营店身份建壳商品与 SKU、写绑定（复用 {@link CatalogAdmin#createSku} 的校验与闸默认值）、定售价（售价版本 + H7）、可选上架；
 * 任何一步失败整笔回滚。请求键幂等：同一键重复提交返回同一个壳商品。
 */
public class ListingWizard {

    public record PlanChoice(long offeringId, long priceFen) {
    }

    public record NewListing(String requestKey, long supplierId, long cardProductId, Long regionId, Long regionGroupId, List<String> regionCodes,
            String form, List<String> forms, List<PlanChoice> plans, String goodsName, String categoryPath, String sellingPoint, String intro,
            List<String> images, String freightTemplateId, boolean listNow) {

        public NewListing(String requestKey, long supplierId, long cardProductId, Long regionId, Long regionGroupId, String form,
                List<PlanChoice> plans, String goodsName, String categoryPath, String sellingPoint, String intro, List<String> images,
                String freightTemplateId, boolean listNow) {
            this(requestKey, supplierId, cardProductId, regionId, regionGroupId, null, form, null, plans, goodsName, categoryPath, sellingPoint, intro,
                    images, freightTemplateId, listNow);
        }

        public NewListing(String requestKey, long supplierId, long cardProductId, long regionId, String form, List<PlanChoice> plans,
                String goodsName, String categoryPath, String sellingPoint, String intro, List<String> images, String freightTemplateId,
                boolean listNow) {
            this(requestKey, supplierId, cardProductId, regionId, null, null, form, null, plans, goodsName, categoryPath, sellingPoint, intro,
                    images, freightTemplateId, listNow);
        }
    }

    public record MappedScopeOption(String scopeMode, Long regionId, Long regionGroupId, String code, String nameZh,
            List<String> regionCodes, int offeringCount, List<String> planNames) {
    }

    public record ListedSku(long offeringId, String shellSkuId, long skuBindingId, String listingState) {
    }

    public record ListingResult(String goodsId, List<ListedSku> skus) {
    }

    public record SupplierOption(long id, String code, String name, boolean enabled, boolean listingEnabled) {
    }

    public record RegionOption(long regionId, String code, String nameZh, boolean kycRequired, String restrictionNote) {
    }

    public record PlanOption(long offeringId, long planTemplateId, String planName, String kind, Long dataQuotaBytes, Long voiceSeconds, Integer smsCount,
            int validityDays, boolean bound) {
    }

    public record Options(StoreRef selfStore, List<StoreRef> selfOperatedStores, List<FreightTemplateRef> freightTemplates,
            List<SupplierOption> suppliers) {
    }

    private record Offering(long id, String kind, String planName) {
    }

    private record Product(long supplierId, boolean supplierEnabled) {
    }

    private static final Map<CardForm, String> FORM_LABELS = Map.of(CardForm.ESIM, "eSIM", CardForm.PHYSICAL, "实体卡", CardForm.SOFT, "纯软卡");

    private final JdbcClient jdbc;
    private final TransactionOperations tx;
    private final CatalogAdmin admin;
    private final PriceVersions prices;
    private final ShellGoodsPublisher shell;
    private final Settings settings;
    private final AuditLog audit;

    public ListingWizard(JdbcClient jdbc, TransactionOperations tx, CatalogAdmin admin, PriceVersions prices, ShellGoodsPublisher shell, Settings settings,
            AuditLog audit) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.admin = admin;
        this.prices = prices;
        this.shell = shell;
        this.settings = settings;
        this.audit = audit;
    }

    public Options options() {
        List<SupplierOption> suppliers = jdbc.sql("SELECT id, code, name, enabled, listing_enabled FROM lr_supplier ORDER BY id")
                .query(SupplierOption.class).list();
        return new Options(shell.selfStore().orElse(null), shell.selfOperatedStores(), shell.freightTemplates(), suppliers);
    }

    public void setSelfStore(String storeId, String actor) {
        String id = storeId == null ? "" : storeId.trim();
        if (shell.selfOperatedStores().stream().noneMatch(s -> s.id().equals(id))) {
            throw new UserFacingException("只能指定营业中的自营店");
        }
        settings.set(CatalogSettings.SELF_STORE_ID, SettingScope.GLOBAL, id, actor);
    }

    public List<RegionOption> regions(long cardProductId) {
        com.liroam.pricing.tariff.TariffImports.syncBaseResourceTariffIfNeeded(jdbc, cardProductId);
        return jdbc.sql("""
                SELECT r.id AS region_id, r.code, r.name_zh, cpr.kyc_required, cpr.restriction_note
                  FROM lr_card_product_region cpr JOIN lr_usage_region r ON r.id = cpr.region_id
                 WHERE cpr.card_product_id = ? AND cpr.active = 1
                 ORDER BY r.continent, r.name_zh
                """).param(cardProductId).query(RegionOption.class).list();
    }

    /** 该卡产品在该区域已启用的套餐映射；已有该形态绑定的标 bound（向导不再选）。 */
    public List<PlanOption> plans(long cardProductId, long regionId, String form) {
        return plans(cardProductId, regionId, null, form);
    }

    public List<PlanOption> plans(long cardProductId, Long regionId, Long regionGroupId, String form) {
        return plans(cardProductId, regionId, regionGroupId, null, form, null);
    }

    public List<PlanOption> plans(long cardProductId, Long regionId, Long regionGroupId, List<String> regionCodes, String form, List<String> forms) {
        CatalogAdmin.ScopeResolution scope = admin.resolveScope(cardProductId, regionId, regionGroupId, regionCodes, false, null);
        List<CardForm> targetForms = resolveForms(form, forms);
        List<String> formNames = targetForms.stream().map(CardForm::name).toList();
        String targetColumn = scope.regionId() != null ? "o.region_id" : "o.region_group_id";
        long targetId = scope.regionId() != null ? scope.regionId() : scope.regionGroupId();
        int formCount = formNames.size();
        return jdbc.sql("""
                SELECT o.id AS offering_id, t.id AS plan_template_id, t.name AS plan_name, o.kind, t.data_quota_bytes, t.voice_seconds, t.sms_count,
                       t.validity_days,
                       (SELECT COUNT(DISTINCT b.form) FROM lr_sku_binding b WHERE b.offering_id = o.id AND b.form IN (:forms)) >= :formCount AS bound
                  FROM lr_supplier_offering o JOIN lr_plan_template t ON t.id = o.plan_template_id
                 WHERE o.card_product_id = :product AND %s = :target AND o.enabled = 1
                 ORDER BY o.kind, t.validity_days, t.data_quota_bytes, o.id
                """.formatted(targetColumn))
                .param("forms", formNames)
                .param("formCount", formCount)
                .param("product", cardProductId)
                .param("target", targetId)
                .query(PlanOption.class).list();
    }

    public List<MappedScopeOption> mappedScopes(long cardProductId) {
        com.liroam.pricing.tariff.TariffImports.syncBaseResourceTariffIfNeeded(jdbc, cardProductId);
        record RawScopeRow(Long regionId, Long regionGroupId, String code, String nameZh, String planName) {
        }
        List<RawScopeRow> rows = jdbc.sql("""
                SELECT o.region_id, o.region_group_id,
                       COALESCE(r.code, g.code) AS code,
                       COALESCE(r.name_zh, g.name_zh) AS name_zh,
                       t.name AS plan_name
                  FROM lr_supplier_offering o
                  JOIN lr_plan_template t ON t.id = o.plan_template_id
                  LEFT JOIN lr_usage_region r ON r.id = o.region_id
                  LEFT JOIN lr_region_group g ON g.id = o.region_group_id
                 WHERE o.card_product_id = ? AND o.enabled = 1
                 ORDER BY o.id DESC
                """).param(cardProductId).query(RawScopeRow.class).list();
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<String, List<RawScopeRow>> grouped = new LinkedHashMap<>();
        for (RawScopeRow r : rows) {
            String key = r.regionId() != null ? "R:" + r.regionId() : "G:" + r.regionGroupId();
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
        }
        List<MappedScopeOption> out = new ArrayList<>();
        for (List<RawScopeRow> group : grouped.values()) {
            RawScopeRow first = group.getFirst();
            List<String> planNames = group.stream().map(r -> CatalogAdmin.unescapeSafeEntities(r.planName())).distinct().toList();
            if (first.regionId() != null) {
                out.add(new MappedScopeOption("SINGLE", first.regionId(), null, first.code(),
                        CatalogAdmin.unescapeSafeEntities(first.nameZh()), List.of(first.code()), planNames.size(), planNames));
            } else if (first.regionGroupId() != null) {
                List<String> memberCodes = jdbc.sql("""
                        SELECT r.code FROM lr_region_group_member m
                          JOIN lr_usage_region r ON r.id = m.region_id
                         WHERE m.group_id = ?
                         ORDER BY r.code
                        """).param(first.regionGroupId()).query(String.class).list();
                out.add(new MappedScopeOption("MULTI", null, first.regionGroupId(), first.code(),
                        CatalogAdmin.unescapeSafeEntities(first.nameZh()), memberCodes, planNames.size(), planNames));
            }
        }
        return List.copyOf(out);
    }

    public ListingResult publish(NewListing n, String actor) {
        validate(n);
        List<CardForm> targetForms = resolveForms(n.form(), n.forms());
        return tx.execute(status -> {
            if (jdbc.sql("INSERT IGNORE INTO lr_listing_request (request_key, created_by) VALUES (?, ?)").params(n.requestKey().trim(), actor).update() == 0) {
                return previous(n.requestKey().trim());
            }
            Product product = jdbc.sql("""
                    SELECT p.supplier_id, s.enabled AS supplier_enabled FROM lr_card_product p JOIN lr_supplier s ON s.id = p.supplier_id WHERE p.id = ?
                    """).param(n.cardProductId()).query(Product.class).optional().orElseThrow(() -> new UserFacingException("卡产品不存在"));
            if (product.supplierId() != n.supplierId()) {
                throw new UserFacingException("卡产品不属于该供应商");
            }
            if (!product.supplierEnabled()) {
                throw new UserFacingException("该供应商已停用");
            }
            CatalogAdmin.ScopeResolution scope = admin.resolveScope(
                    n.cardProductId(), n.regionId(), n.regionGroupId(), n.regionCodes(), false, actor);
            List<Offering> offerings = offerings(n, scope);
            if (offerings.stream().map(Offering::kind).distinct().count() > 1) {
                throw new UserFacingException("首购套餐和加包请分开上架");
            }
            for (Offering o : offerings) {
                for (CardForm f : targetForms) {
                    if (jdbc.sql("SELECT COUNT(*) FROM lr_sku_binding WHERE offering_id = ? AND form = ?").params(o.id(), f.name()).query(Integer.class)
                            .single() > 0) {
                        throw new UserFacingException(o.planName() + " 已有 " + FORM_LABELS.get(f) + " 商品，请到旅行卡商品里管理");
                    }
                }
            }

            boolean multiForm = targetForms.size() > 1;
            boolean anyPhysical = targetForms.stream().anyMatch(CardForm::shipsPhysically);
            record SkuPlanItem(Offering offering, CardForm form, long priceFen, ListingSku listingSku) {
            }
            List<SkuPlanItem> items = new ArrayList<>();
            for (int i = 0; i < offerings.size(); i++) {
                Offering o = offerings.get(i);
                long priceFen = n.plans().get(i).priceFen();
                String baseSpec = CatalogAdmin.unescapeSafeEntities(o.planName());
                for (CardForm f : targetForms) {
                    String specValue = multiForm ? baseSpec + " / " + FORM_LABELS.get(f) : baseSpec;
                    ListingSku lsku = new ListingSku(code(o.id(), f), specValue, priceFen);
                    items.add(new SkuPlanItem(o, f, priceFen, lsku));
                }
            }
            List<ListingSku> skus = items.stream().map(SkuPlanItem::listingSku).toList();
            Published published = shell.publish(new GoodsListing(
                    CatalogAdmin.unescapeSafeEntities(n.goodsName().trim()),
                    n.categoryPath().trim(),
                    CatalogAdmin.unescapeSafeEntities(n.sellingPoint()),
                    CatalogAdmin.unescapeSafeEntities(n.intro()),
                    n.images() == null ? List.of() : n.images(), anyPhysical, n.freightTemplateId(), n.listNow(), skus));

            List<ListedSku> listed = new ArrayList<>();
            for (SkuPlanItem item : items) {
                long offeringId = item.offering().id();
                CardForm f = item.form();
                String skuId = published.skuIdsByCode().get(item.listingSku().code());
                syncSkuGoodsTypeIfMultiForm(skuId, f);
                long bindingId = admin.createSku(new NewSku(skuId, offeringId, f.name(), null, null), actor);
                prices.activateManual(bindingId, item.priceFen(), actor);
                if (n.listNow()) {
                    admin.list(bindingId, actor);
                }
                listed.add(new ListedSku(offeringId, skuId, bindingId, n.listNow() ? "LISTED" : "DRAFT"));
            }
            jdbc.sql("UPDATE lr_listing_request SET li_goods_id = ? WHERE request_key = ?").params(published.goodsId(), n.requestKey().trim()).update();
            Map<String, Object> auditPayload = new LinkedHashMap<>();
            auditPayload.put("cardProductId", n.cardProductId());
            if (scope.regionId() != null) {
                auditPayload.put("regionId", scope.regionId());
            } else {
                auditPayload.put("regionGroupId", scope.regionGroupId());
            }
            auditPayload.put("form", targetForms.getFirst().name());
            if (multiForm) {
                auditPayload.put("forms", targetForms.stream().map(CardForm::name).toList());
            }
            auditPayload.put("offerings", listed.stream().map(ListedSku::offeringId).distinct().toList());
            auditPayload.put("listNow", n.listNow());
            audit.record(actor, "LISTING_PUBLISH", "SHELL_GOODS", published.goodsId(), null, Json.write(auditPayload));
            return new ListingResult(published.goodsId(), listed);
        });
    }

    private void syncSkuGoodsTypeIfMultiForm(String skuId, CardForm form) {
        String expectedType = form.shipsPhysically() ? ShellSkuDirectory.PHYSICAL_GOODS : ShellSkuDirectory.VIRTUAL_GOODS;
        if (admin.tableExists("li_goods_sku")) {
            jdbc.sql("UPDATE li_goods_sku SET goods_type = ? WHERE id = ?").params(expectedType, skuId).update();
        }
        if (admin.tableExists("it_shell_sku")) {
            jdbc.sql("UPDATE it_shell_sku SET goods_type = ? WHERE sku_id = ?").params(expectedType, skuId).update();
        }
    }

    private static List<CardForm> resolveForms(String form, List<String> forms) {
        List<CardForm> result = new ArrayList<>();
        if (forms != null) {
            for (String f : forms) {
                if (f != null && !f.isBlank()) {
                    CardForm parsed = form(f.trim());
                    if (!result.contains(parsed)) {
                        result.add(parsed);
                    }
                }
            }
        }
        if (result.isEmpty()) {
            result.add(form(form));
        }
        return List.copyOf(result);
    }

    private static void validate(NewListing n) {
        if (n == null || n.requestKey() == null || n.requestKey().isBlank() || n.requestKey().trim().length() > 64) {
            throw new UserFacingException("请刷新页面后重新提交");
        }
        boolean hasRegionCodes = n.regionCodes() != null && n.regionCodes().stream().anyMatch(c -> c != null && !c.isBlank());
        if (!hasRegionCodes && (n.regionId() == null) == (n.regionGroupId() == null)) {
            throw new UserFacingException("使用区域与区域组须二选一");
        }
        if (n.plans() == null || n.plans().isEmpty()) {
            throw new UserFacingException("请至少选择一个套餐");
        }
        Set<Long> seen = new HashSet<>();
        for (PlanChoice p : n.plans()) {
            if (p.priceFen() <= 0) {
                throw new UserFacingException("售价必须大于 0");
            }
            if (!seen.add(p.offeringId())) {
                throw new UserFacingException("同一个套餐只能选一次");
            }
        }
        if (n.goodsName() == null || n.goodsName().isBlank()) {
            throw new UserFacingException("请填写商品标题");
        }
        if (n.categoryPath() == null || n.categoryPath().isBlank()) {
            throw new UserFacingException("请选择商品分类");
        }
    }

    /** 按提交顺序取回所选套餐映射；任一不属于该卡产品与区域或已停用即拒绝。 */
    private List<Offering> offerings(NewListing n, CatalogAdmin.ScopeResolution scope) {
        List<Long> ids = n.plans().stream().map(PlanChoice::offeringId).toList();
        String targetColumn = scope.regionId() != null ? "o.region_id" : "o.region_group_id";
        long targetId = scope.regionId() != null ? scope.regionId() : scope.regionGroupId();
        Map<Long, Offering> found = jdbc.sql("""
                SELECT o.id, o.kind, t.name AS plan_name FROM lr_supplier_offering o JOIN lr_plan_template t ON t.id = o.plan_template_id
                 WHERE o.id IN (:ids) AND o.supplier_id = :supplier AND o.card_product_id = :product AND %s = :target AND o.enabled = 1
                """.formatted(targetColumn)).param("ids", ids).param("supplier", n.supplierId()).param("product", n.cardProductId())
                .param("target", targetId).query(Offering.class).list().stream().collect(Collectors.toMap(Offering::id, o -> o));
        if (found.size() != ids.size()) {
            throw new UserFacingException("所选套餐不属于这个卡产品与使用区域，或已停用");
        }
        return ids.stream().map(found::get).toList();
    }

    private ListingResult previous(String requestKey) {
        String goodsId = jdbc.sql("SELECT li_goods_id FROM lr_listing_request WHERE request_key = ?").param(requestKey).query(String.class).optional()
                .orElseThrow(() -> new IllegalStateException("上架请求 " + requestKey + " 已存在但读不到"));
        List<ListedSku> skus = jdbc.sql("""
                SELECT offering_id, li_goods_sku_id AS shell_sku_id, id AS sku_binding_id, listing_state FROM lr_sku_binding WHERE li_goods_id = ? ORDER BY id
                """).param(goodsId).query(ListedSku.class).list();
        return new ListingResult(goodsId, skus);
    }

    private static String code(long offeringId, CardForm form) {
        return "LR" + offeringId + "-" + form.name();
    }

    private static CardForm form(String form) {
        try {
            return CardForm.of(form);
        } catch (IllegalArgumentException e) {
            throw new UserFacingException("请选择卡形态");
        }
    }
}
