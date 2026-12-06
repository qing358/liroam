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

    public record NewListing(String requestKey, long supplierId, long cardProductId, Long regionId, Long regionGroupId, String form,
            List<PlanChoice> plans, String goodsName, String categoryPath, String sellingPoint, String intro, List<String> images,
            String freightTemplateId, boolean listNow) {

        public NewListing(String requestKey, long supplierId, long cardProductId, long regionId, String form, List<PlanChoice> plans,
                String goodsName, String categoryPath, String sellingPoint, String intro, List<String> images, String freightTemplateId,
                boolean listNow) {
            this(requestKey, supplierId, cardProductId, regionId, null, form, plans, goodsName, categoryPath, sellingPoint, intro, images,
                    freightTemplateId, listNow);
        }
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
        if ((regionId == null) == (regionGroupId == null)) {
            throw new UserFacingException("使用区域与区域组须二选一");
        }
        String f = form(form).name();
        String targetColumn = regionId != null ? "o.region_id" : "o.region_group_id";
        long targetId = regionId != null ? regionId : regionGroupId;
        return jdbc.sql("""
                SELECT o.id AS offering_id, t.id AS plan_template_id, t.name AS plan_name, o.kind, t.data_quota_bytes, t.voice_seconds, t.sms_count,
                       t.validity_days, EXISTS (SELECT 1 FROM lr_sku_binding b WHERE b.offering_id = o.id AND b.form = ?) AS bound
                  FROM lr_supplier_offering o JOIN lr_plan_template t ON t.id = o.plan_template_id
                 WHERE o.card_product_id = ? AND %s = ? AND o.enabled = 1
                 ORDER BY o.kind, t.validity_days, t.data_quota_bytes, o.id
                """.formatted(targetColumn)).params(f, cardProductId, targetId).query(PlanOption.class).list();
    }

    public ListingResult publish(NewListing n, String actor) {
        validate(n);
        CardForm form = form(n.form());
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
            List<Offering> offerings = offerings(n);
            if (offerings.stream().map(Offering::kind).distinct().count() > 1) {
                throw new UserFacingException("首购套餐和加包请分开上架");
            }
            for (Offering o : offerings) {
                if (jdbc.sql("SELECT COUNT(*) FROM lr_sku_binding WHERE offering_id = ? AND form = ?").params(o.id(), form.name()).query(Integer.class)
                        .single() > 0) {
                    throw new UserFacingException("「" + o.planName() + "」已有 " + FORM_LABELS.get(form) + " 商品，请到旅行卡商品里管理");
                }
            }

            List<ListingSku> skus = new ArrayList<>();
            for (int i = 0; i < offerings.size(); i++) {
                skus.add(new ListingSku(code(offerings.get(i).id(), form), CatalogAdmin.unescapeSafeEntities(offerings.get(i).planName()), n.plans().get(i).priceFen()));
            }
            Published published = shell.publish(new GoodsListing(
                    CatalogAdmin.unescapeSafeEntities(n.goodsName().trim()),
                    n.categoryPath().trim(),
                    CatalogAdmin.unescapeSafeEntities(n.sellingPoint()),
                    CatalogAdmin.unescapeSafeEntities(n.intro()),
                    n.images() == null ? List.of() : n.images(), form.shipsPhysically(), n.freightTemplateId(), n.listNow(), skus));

            List<ListedSku> listed = new ArrayList<>();
            for (int i = 0; i < offerings.size(); i++) {
                long offeringId = offerings.get(i).id();
                String skuId = published.skuIdsByCode().get(skus.get(i).code());
                long bindingId = admin.createSku(new NewSku(skuId, offeringId, form.name(), null, null), actor);
                prices.activateManual(bindingId, n.plans().get(i).priceFen(), actor);
                if (n.listNow()) {
                    admin.list(bindingId, actor);
                }
                listed.add(new ListedSku(offeringId, skuId, bindingId, n.listNow() ? "LISTED" : "DRAFT"));
            }
            jdbc.sql("UPDATE lr_listing_request SET li_goods_id = ? WHERE request_key = ?").params(published.goodsId(), n.requestKey().trim()).update();
            Map<String, Object> auditPayload = new LinkedHashMap<>();
            auditPayload.put("cardProductId", n.cardProductId());
            if (n.regionId() != null) {
                auditPayload.put("regionId", n.regionId());
            } else {
                auditPayload.put("regionGroupId", n.regionGroupId());
            }
            auditPayload.put("form", form.name());
            auditPayload.put("offerings", listed.stream().map(ListedSku::offeringId).toList());
            auditPayload.put("listNow", n.listNow());
            audit.record(actor, "LISTING_PUBLISH", "SHELL_GOODS", published.goodsId(), null, Json.write(auditPayload));
            return new ListingResult(published.goodsId(), listed);
        });
    }

    private static void validate(NewListing n) {
        if (n == null || n.requestKey() == null || n.requestKey().isBlank() || n.requestKey().trim().length() > 64) {
            throw new UserFacingException("请刷新页面后重新提交");
        }
        if ((n.regionId() == null) == (n.regionGroupId() == null)) {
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
    private List<Offering> offerings(NewListing n) {
        List<Long> ids = n.plans().stream().map(PlanChoice::offeringId).toList();
        String targetColumn = n.regionId() != null ? "o.region_id" : "o.region_group_id";
        long targetId = n.regionId() != null ? n.regionId() : n.regionGroupId();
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
