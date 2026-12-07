package com.liroam.fulfillment.pool;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.transaction.support.TransactionOperations;

import com.liroam.catalog.SupplierAdapterRegistry;
import com.liroam.catalog.SupplierDirectory;
import com.liroam.common.audit.AuditLog;
import com.liroam.common.crypto.SensitiveCipher;
import com.liroam.common.crypto.SensitiveCipher.Sealed;
import com.liroam.common.crypto.SensitiveField;
import com.liroam.common.web.UserFacingException;
import com.liroam.fulfillment.store.CardAssets.Card;
import com.liroam.fulfillment.store.PoolItems;
import com.liroam.fulfillment.store.PoolItems.Item;
import com.liroam.supplier.spi.SupplierCatalogPort.RemoteIdleCard;

/**
 * 卡池（池模式供应商，domain-design §6.2）：运营导入预置卡号（可带交码内容）或从上游同步空卡自动分流，
 * ALLOCATE 指令按卡的供应商 + 卡产品 + 形态取一张（支持同基础号段纯数据卡池如 45407 与 45407_D 兼容兜底）。
 * 卡号与交码内容一律加密入库，按 {@code iccid_hash} 去重（池内与已出卡都算重复）。
 */
public class CardPool {

    private static final Map<String, String> HOME_BY_MCC = Map.of(
            "454", "HK",
            "455", "MO",
            "460", "CN",
            "466", "TW");

    /** @param lpa 可空：随卡号批次提供的交码内容 */
    public record PoolItemRow(String iccid, String lpa) {

        @Override
        public String toString() {
            return "PoolItemRow[***]";
        }
    }

    public record Problem(int lineNo, String reason) {
    }

    public record SyncGroup(
            long cardProductId,
            String cardProductCode,
            String cardProductName,
            String resourceType,
            String form,
            int importedCount,
            int skippedCount) {
    }

    public record ImportReport(
            int imported,
            int duplicates,
            List<Problem> invalid,
            int importedCount,
            int skippedCount,
            int totalFetched,
            List<SyncGroup> groups) {

        public ImportReport(int imported, int duplicates, List<Problem> invalid) {
            this(
                    imported,
                    duplicates,
                    invalid,
                    imported,
                    duplicates,
                    imported + duplicates + (invalid == null ? 0 : invalid.size()),
                    List.of());
        }
    }

    private record ProductMeta(long id, String cardTypeCode, String name, String allowedForms) {
    }

    private record GroupKey(long cardProductId, String cardProductCode, String cardProductName, String resourceType, String form) {
    }

    private static final class GroupCounter {
        int imported;
        int skipped;
    }

    private final TransactionOperations tx;
    private final JdbcClient jdbc;
    private final PoolItems items;
    private final SensitiveCipher cipher;
    private final AuditLog audit;
    private final SupplierDirectory suppliers;
    private final SupplierAdapterRegistry adapters;

    public CardPool(TransactionOperations tx, JdbcClient jdbc, PoolItems items, SensitiveCipher cipher, AuditLog audit) {
        this(tx, jdbc, items, cipher, audit, null, null);
    }

    public CardPool(TransactionOperations tx, JdbcClient jdbc, PoolItems items, SensitiveCipher cipher, AuditLog audit,
            SupplierDirectory suppliers, SupplierAdapterRegistry adapters) {
        this.tx = tx;
        this.jdbc = jdbc;
        this.items = items;
        this.cipher = cipher;
        this.audit = audit;
        this.suppliers = suppliers;
        this.adapters = adapters;
    }

    public ImportReport syncFromUpstream(long supplierId, String actor) {
        return syncFromUpstream(supplierId, null, null, null, actor);
    }

    public ImportReport syncFromUpstream(long supplierId, long cardProductId, String form, String actor) {
        return syncFromUpstream(supplierId, cardProductId > 0 ? cardProductId : null, null, form, actor);
    }

    public ImportReport syncFromUpstream(Long supplierId, String supplierCode, Long cardProductId, String cardProductCode, String form, String actor) {
        long resolvedSupplierId = resolveSupplierId(supplierId, supplierCode);
        return syncFromUpstream(resolvedSupplierId, cardProductId, cardProductCode, form, actor);
    }

    public ImportReport syncFromUpstream(long supplierId, Long cardProductId, String cardProductCode, String form, String actor) {
        if (suppliers == null || adapters == null) {
            throw new UserFacingException("未装配供应商目录或适配器");
        }
        var supplier = suppliers.find(supplierId).orElseThrow(() -> new UserFacingException("供应商不存在"));
        var adapter = adapters.find(supplier.adapterKey())
                .orElseThrow(() -> new UserFacingException("供应商适配器未装配：" + supplier.adapterKey()));
        if (adapter.capabilities().inventoryMode() != com.liroam.supplier.spi.SupplierCapabilities.InventoryMode.POOL_REQUIRED) {
            throw new UserFacingException("该供应商不是卡池模式");
        }
        var port = adapter.catalog()
                .filter(p -> p.catalogCapabilities().canSyncIdleCards())
                .orElseThrow(() -> new UserFacingException("该供应商不支持从上游同步空卡，请使用 CSV 导入"));

        ProductMeta explicitProduct = null;
        if (cardProductId != null && cardProductId > 0) {
            explicitProduct = findProductById(supplierId, cardProductId)
                    .orElseThrow(() -> new UserFacingException("卡产品不存在或不属于该供应商"));
        }
        String requestedForm = normalizeOptionalForm(form);
        String requestedCode = cardProductCode == null || cardProductCode.isBlank() ? null : cardProductCode.strip();

        var outcome = port.listIdleCards();
        if (!(outcome instanceof com.liroam.supplier.spi.Outcome.Ok<List<RemoteIdleCard>>(var remoteCards))) {
            String reason = outcome instanceof com.liroam.supplier.spi.Outcome.Rejected<?> r ? r.message()
                    : outcome instanceof com.liroam.supplier.spi.Outcome.Retryable<?> rt ? rt.reason()
                    : outcome instanceof com.liroam.supplier.spi.Outcome.Unknown<?> u ? u.reason()
                    : "未知错误";
            throw new UserFacingException("拉取上游空闲卡失败：" + reason);
        }

        final ProductMeta targetProductFilter = explicitProduct;
        return tx.execute(status -> {
            int imported = 0;
            int duplicates = 0;
            int totalFetched = remoteCards.size();
            List<Problem> invalid = new ArrayList<>();
            Map<GroupKey, GroupCounter> groupMap = new LinkedHashMap<>();
            Map<String, ProductMeta> productCache = new LinkedHashMap<>();

            for (int i = 0; i < remoteCards.size(); i++) {
                RemoteIdleCard remote = remoteCards.get(i);
                String cardForm = resolveIdleCardForm(remote.form());
                if (requestedForm != null && !cardForm.equals(requestedForm)) {
                    continue;
                }
                String rawResource = remote.resourceType() == null ? "" : remote.resourceType().strip();
                if (requestedCode != null && !matchesResourceCode(rawResource, requestedCode)) {
                    continue;
                }
                if (targetProductFilter != null && !rawResource.isEmpty()
                        && !matchesResourceCode(rawResource, targetProductFilter.cardTypeCode())) {
                    // 若调用方显式指定了 cardProductId 且库中存在该 rawResource 的另一个独立卡产品，则按过滤跳过
                    Optional<ProductMeta> exactOther = findProductByCode(supplierId, rawResource);
                    if (exactOther.isPresent() && exactOther.get().id() != targetProductFilter.id()) {
                        continue;
                    }
                }

                String iccid;
                try {
                    iccid = SensitiveCipher.normalizeIccid(remote.iccid() == null ? "" : remote.iccid());
                } catch (IllegalArgumentException e) {
                    invalid.add(new Problem(i + 1, "卡号格式不对"));
                    continue;
                }

                ProductMeta product;
                String resourceLabel;
                if (targetProductFilter != null && (rawResource.isEmpty() || matchesResourceCode(rawResource, targetProductFilter.cardTypeCode()))) {
                    ensureFormAllowed(targetProductFilter.id(), targetProductFilter.allowedForms(), cardForm);
                    syncBaseProductRegionsAndTariffs(supplierId, targetProductFilter.id(), targetProductFilter.cardTypeCode());
                    product = targetProductFilter;
                    resourceLabel = rawResource.isEmpty() ? targetProductFilter.cardTypeCode() : rawResource;
                } else {
                    String effectiveResource = rawResource.isEmpty()
                            ? (targetProductFilter != null ? targetProductFilter.cardTypeCode() : "DEFAULT")
                            : rawResource;
                    String cacheKey = effectiveResource + "|" + cardForm;
                    product = productCache.computeIfAbsent(cacheKey, k -> ensureProductForResource(supplierId, effectiveResource, cardForm));
                    resourceLabel = effectiveResource;
                }

                GroupKey groupKey = new GroupKey(product.id(), product.cardTypeCode(), product.name(), resourceLabel, cardForm);
                GroupCounter counter = groupMap.computeIfAbsent(groupKey, k -> new GroupCounter());

                byte[] hash = cipher.hash(SensitiveField.ICCID, iccid);
                if (items.exists(hash) || cardHasIccid(hash)) {
                    duplicates++;
                    counter.skipped++;
                    continue;
                }
                Sealed sealedIccid = cipher.seal(SensitiveField.ICCID, iccid);
                items.insert(supplierId, product.id(), cardForm, sealedIccid, hash, SensitiveCipher.last4(iccid), null, null);
                imported++;
                counter.imported++;
            }

            List<SyncGroup> groups = groupMap.entrySet().stream()
                    .map(e -> new SyncGroup(
                            e.getKey().cardProductId(),
                            e.getKey().cardProductCode(),
                            e.getKey().cardProductName(),
                            e.getKey().resourceType(),
                            e.getKey().form(),
                            e.getValue().imported,
                            e.getValue().skipped))
                    .toList();

            audit.record(actor, "POOL_SYNC_UPSTREAM", "SUPPLIER", Long.toString(supplierId), null,
                    "{\"imported\":" + imported + ",\"duplicates\":" + duplicates + ",\"invalid\":" + invalid.size()
                            + ",\"groups\":" + groups.size() + "}");
            return new ImportReport(imported, duplicates, invalid, imported, duplicates, totalFetched, groups);
        });
    }

    /** @param form 池卡形态（实体卡库存为 PHYSICAL）；null = 卡产品允许形态里 eSIM 优先 */
    public ImportReport importItems(long supplierId, long cardProductId, String form, List<PoolItemRow> rows, String actor) {
        String poolForm = poolForm(supplierId, cardProductId, form);
        return importItemsWithAction(supplierId, cardProductId, poolForm, rows, actor, "POOL_IMPORT");
    }

    private ImportReport importItemsWithAction(long supplierId, long cardProductId, String poolForm, List<PoolItemRow> rows, String actor, String auditAction) {
        return tx.execute(status -> {
            int imported = 0;
            int duplicates = 0;
            List<Problem> invalid = new ArrayList<>();
            for (int i = 0; i < rows.size(); i++) {
                PoolItemRow row = rows.get(i);
                String iccid;
                try {
                    iccid = SensitiveCipher.normalizeIccid(row.iccid() == null ? "" : row.iccid());
                } catch (IllegalArgumentException e) {
                    invalid.add(new Problem(i + 1, "卡号格式不对"));
                    continue;
                }
                byte[] hash = cipher.hash(SensitiveField.ICCID, iccid);
                if (items.exists(hash) || cardHasIccid(hash)) {
                    duplicates++;
                    continue;
                }
                Sealed sealedIccid = cipher.seal(SensitiveField.ICCID, iccid);
                byte[] credential = row.lpa() == null || row.lpa().isBlank() ? null : cipher.seal(SensitiveField.CREDENTIAL, row.lpa().trim()).bytes();
                items.insert(supplierId, cardProductId, poolForm, sealedIccid, hash, SensitiveCipher.last4(iccid), credential, null);
                imported++;
            }
            audit.record(actor, auditAction, "CARD_PRODUCT", Long.toString(cardProductId), null,
                    "{\"imported\":" + imported + ",\"duplicates\":" + duplicates + ",\"invalid\":" + invalid.size() + "}");
            return new ImportReport(imported, duplicates, invalid);
        });
    }

    /**
     * 事务内为卡分配一张池卡；若当前卡产品池为空，且同供应商下存在同基础号段兼容卡池（如 45407 纯流量单兼容领用 45407_D 空卡，或反之），
     * 自动平滑兜底分配；池空返回 empty。
     */
    public Optional<Item> allocate(Card card) {
        Optional<Item> direct = items.lockAvailable(card.supplierId(), card.cardProductId(), card.form());
        if (direct.isPresent()) {
            items.allocate(direct.get().id(), card.id());
            return direct;
        }
        for (long fallbackProductId : compatibleFallbackProductIds(card)) {
            Optional<Item> fallback = items.lockAvailable(card.supplierId(), fallbackProductId, card.form());
            if (fallback.isPresent()) {
                items.allocate(fallback.get().id(), card.id());
                return fallback;
            }
        }
        return Optional.empty();
    }

    private List<Long> compatibleFallbackProductIds(Card card) {
        Optional<String> codeOpt = jdbc.sql("SELECT card_type_code FROM lr_card_product WHERE id = ? AND supplier_id = ?")
                .params(card.cardProductId(), card.supplierId())
                .query(String.class)
                .optional();
        if (codeOpt.isEmpty()) {
            return List.of();
        }
        String currentCode = codeOpt.get().strip();
        String baseCode = baseResourceCode(currentCode);
        if (baseCode.isEmpty()) {
            return List.of();
        }
        boolean requiresVoiceOrSms = cardRequiresVoiceOrSms(card.id());
        Set<String> candidateCodes = new LinkedHashSet<>();
        candidateCodes.add(baseCode);
        if (!requiresVoiceOrSms) {
            candidateCodes.add(baseCode + "_D");
        }
        candidateCodes.remove(currentCode);
        if (candidateCodes.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                SELECT id FROM lr_card_product
                 WHERE supplier_id = :supplierId
                   AND card_type_code IN (:codes)
                   AND id <> :currentId
                 ORDER BY id
                """)
                .param("supplierId", card.supplierId())
                .param("codes", candidateCodes)
                .param("currentId", card.cardProductId())
                .query(Long.class)
                .list();
    }

    private boolean cardRequiresVoiceOrSms(long cardAssetId) {
        Integer count = jdbc.sql("""
                SELECT COUNT(*)
                  FROM lr_card_plan cp
                  JOIN lr_plan_template pt ON pt.id = cp.plan_template_id
                 WHERE cp.card_asset_id = ?
                   AND (COALESCE(pt.voice_seconds, 0) > 0 OR COALESCE(pt.sms_count, 0) > 0)
                """)
                .param(cardAssetId)
                .query(Integer.class)
                .single();
        return count != null && count > 0;
    }

    /** 退款归还：池卡回到可分配，卡上的卡号唯一键释放。 */
    public void returnFor(long cardAssetId) {
        items.byCard(cardAssetId).ifPresent(i -> items.returnToStock(i.id()));
    }

    public void voidFor(long cardAssetId) {
        items.byCard(cardAssetId).ifPresent(i -> items.voidItem(i.id()));
    }

    public Optional<Item> allocatedTo(long cardAssetId) {
        return items.byCard(cardAssetId);
    }

    /** 每行 {@code iccid[,lpa]}；表头行（首列不是卡号）与空行跳过。 */
    public static List<PoolItemRow> parseCsv(Reader csv) {
        List<PoolItemRow> rows = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(csv)) {
            String line;
            boolean first = true;
            while ((line = reader.readLine()) != null) {
                String[] cols = line.replace("\uFEFF", "").split(",", 2);
                String iccid = cols[0].trim();
                if (iccid.isEmpty() || first && !iccid.matches("[0-9A-Za-z\\s-]+") || first && iccid.equalsIgnoreCase("iccid")) {
                    first = false;
                    continue;
                }
                first = false;
                rows.add(new PoolItemRow(iccid, cols.length > 1 ? cols[1].trim() : null));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return rows;
    }

    public static String resolveIdleCardForm(String rawForm) {
        if (rawForm == null || rawForm.isBlank()) {
            return "PHYSICAL";
        }
        String normalized = rawForm.strip().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "1", "PHYSICAL", "SIM" -> "PHYSICAL";
            case "2", "ESIM" -> "ESIM";
            case "0", "SOFT", "SOFTSIM" -> "SOFT";
            default -> normalized.contains("LPA:") ? "ESIM" : "PHYSICAL";
        };
    }

    static String baseResourceCode(String resourceCode) {
        if (resourceCode == null) {
            return "";
        }
        String trimmed = resourceCode.strip();
        if (trimmed.toUpperCase(Locale.ROOT).endsWith("_D")) {
            return trimmed.substring(0, trimmed.length() - 2);
        }
        return trimmed;
    }

    private long resolveSupplierId(Long supplierId, String supplierCode) {
        if (supplierId != null && supplierId > 0) {
            return supplierId;
        }
        if (supplierCode != null && !supplierCode.isBlank()) {
            return jdbc.sql("SELECT id FROM lr_supplier WHERE code = ?")
                    .param(supplierCode.strip())
                    .query(Long.class)
                    .optional()
                    .orElseThrow(() -> new UserFacingException("供应商不存在：" + supplierCode.strip()));
        }
        throw new UserFacingException("请选择供应商");
    }

    private static String normalizeOptionalForm(String form) {
        if (form == null || form.isBlank()) {
            return null;
        }
        String resolved = resolveIdleCardForm(form);
        String upper = form.strip().toUpperCase(Locale.ROOT);
        if (!Set.of("1", "2", "0", "PHYSICAL", "ESIM", "SOFT", "SIM", "SOFTSIM").contains(upper)) {
            throw new UserFacingException("该卡产品不支持这种卡形态");
        }
        return resolved;
    }

    private static boolean matchesResourceCode(String actual, String filterCode) {
        if (filterCode == null || filterCode.isBlank()) {
            return true;
        }
        String normFilter = filterCode.strip();
        if (normFilter.toUpperCase(Locale.ROOT).startsWith("CP_")) {
            normFilter = normFilter.substring(3);
        }
        return actual.equalsIgnoreCase(normFilter) || actual.equalsIgnoreCase(filterCode.strip());
    }

    private Optional<ProductMeta> findProductById(long supplierId, long cardProductId) {
        return jdbc.sql("SELECT id, card_type_code, name, allowed_forms FROM lr_card_product WHERE id = ? AND supplier_id = ?")
                .params(cardProductId, supplierId)
                .query(ProductMeta.class)
                .optional();
    }

    private Optional<ProductMeta> findProductByCode(long supplierId, String resourceCode) {
        String norm = resourceCode.strip();
        return jdbc.sql("""
                SELECT id, card_type_code, name, allowed_forms
                  FROM lr_card_product
                 WHERE supplier_id = ? AND (card_type_code = ? OR card_type_code = ?)
                 ORDER BY id LIMIT 1
                """)
                .params(supplierId, norm, norm.toUpperCase(Locale.ROOT).startsWith("CP_") ? norm.substring(3) : "CP_" + norm)
                .query(ProductMeta.class)
                .optional();
    }

    private ProductMeta ensureProductForResource(long supplierId, String resourceType, String cardForm) {
        String code = resourceType == null || resourceType.isBlank() ? "DEFAULT" : resourceType.strip();
        Optional<ProductMeta> existing = findProductByCode(supplierId, code);
        if (existing.isPresent()) {
            ProductMeta meta = existing.get();
            String updatedForms = ensureFormAllowed(meta.id(), meta.allowedForms(), cardForm);
            syncBaseProductRegionsAndTariffs(supplierId, meta.id(), meta.cardTypeCode());
            return new ProductMeta(meta.id(), meta.cardTypeCode(), meta.name(), updatedForms);
        }
        String allowedForms = "SOFT".equals(cardForm) ? "ESIM,PHYSICAL,SOFT" : "ESIM,PHYSICAL";
        String homeLocation = homeLocationOf(code);
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO lr_card_product (supplier_id, home_location, card_type_code, name, cap_data, cap_voice, cap_sms, allowed_forms)
                VALUES (?, ?, ?, ?, 1, 0, 0, ?)
                """)
                .params(supplierId, homeLocation, code, code, allowedForms)
                .update(key);
        long newId = key.getKey().longValue();
        syncBaseProductRegionsAndTariffs(supplierId, newId, code);
        return new ProductMeta(newId, code, code, allowedForms);
    }

    private String ensureFormAllowed(long cardProductId, String currentForms, String cardForm) {
        List<String> list = new ArrayList<>(Arrays.stream((currentForms == null ? "" : currentForms).split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList());
        if (!list.contains(cardForm)) {
            list.add(cardForm);
            String joined = String.join(",", list);
            jdbc.sql("UPDATE lr_card_product SET allowed_forms = ?, updated_at = UTC_TIMESTAMP(3) WHERE id = ?")
                    .params(joined, cardProductId)
                    .update();
            return joined;
        }
        return currentForms;
    }

    /**
     * 当 45407_D 等派生卡产品尚无激活的可用区域时，若同供应商下存在基础号段卡产品（如 45407），
     * 自动同步其可用区域（{@code lr_card_product_region}）与数据流量区域资费（{@code lr_region_tariff}），
     * 确保运营无论是选 45407 还是 45407_D 建套餐映射或上架商品，资费覆盖与出卡全链路零断层。
     */
    private void syncBaseProductRegionsAndTariffs(long supplierId, long targetProductId, String resourceCode) {
        String baseCode = baseResourceCode(resourceCode);
        if (baseCode.isEmpty() || baseCode.equalsIgnoreCase(resourceCode)) {
            return;
        }
        Optional<Long> baseProductOpt = jdbc.sql("SELECT id FROM lr_card_product WHERE supplier_id = ? AND card_type_code = ?")
                .params(supplierId, baseCode)
                .query(Long.class)
                .optional();
        if (baseProductOpt.isEmpty()) {
            return;
        }
        long baseProductId = baseProductOpt.get();
        jdbc.sql("""
                UPDATE lr_card_product t
                  JOIN lr_card_product b ON b.id = ?
                   SET t.kyc_policy = b.kyc_policy,
                       t.constraints_json = COALESCE(t.constraints_json, b.constraints_json),
                       t.updated_at = UTC_TIMESTAMP(3)
                 WHERE t.id = ?
                """)
                .params(baseProductId, targetProductId)
                .update();

        jdbc.sql("""
                INSERT INTO lr_card_product_region (card_product_id, region_id, active, kyc_required, restriction_note)
                SELECT ?, region_id, active, kyc_required, restriction_note
                  FROM lr_card_product_region
                 WHERE card_product_id = ?
                ON DUPLICATE KEY UPDATE
                    active = VALUES(active),
                    kyc_required = VALUES(kyc_required),
                    restriction_note = VALUES(restriction_note),
                    updated_at = UTC_TIMESTAMP(3)
                """)
                .params(targetProductId, baseProductId)
                .update();

        jdbc.sql("""
                INSERT INTO lr_region_tariff (sheet_id, card_product_region_id, kind, direction, unit, unit_cost, carrier_rule, source_line_ids_json)
                SELECT rt.sheet_id, target_cpr.id, rt.kind, rt.direction, rt.unit, rt.unit_cost, rt.carrier_rule, rt.source_line_ids_json
                  FROM lr_region_tariff rt
                  JOIN lr_card_product_region base_cpr ON base_cpr.id = rt.card_product_region_id AND base_cpr.card_product_id = ?
                  JOIN lr_card_product_region target_cpr ON target_cpr.card_product_id = ? AND target_cpr.region_id = base_cpr.region_id
                 WHERE rt.kind = 'DATA'
                ON DUPLICATE KEY UPDATE
                    unit_cost = VALUES(unit_cost),
                    carrier_rule = VALUES(carrier_rule),
                    updated_at = UTC_TIMESTAMP(3)
                """)
                .params(baseProductId, targetProductId)
                .update();
    }

    private static String homeLocationOf(String resourceCode) {
        if (resourceCode != null && resourceCode.length() >= 3) {
            return HOME_BY_MCC.getOrDefault(resourceCode.substring(0, 3), "HK");
        }
        return "HK";
    }

    private boolean cardHasIccid(byte[] hash) {
        return jdbc.sql("SELECT COUNT(*) FROM lr_card_asset WHERE iccid_hash = ?").param(hash).query(Integer.class).single() > 0;
    }

    private String poolForm(long supplierId, long cardProductId, String requested) {
        String forms = jdbc.sql("SELECT allowed_forms FROM lr_card_product WHERE id = ? AND supplier_id = ?").params(cardProductId, supplierId)
                .query(String.class).optional().orElseThrow(() -> new UserFacingException("卡产品不存在或不属于该供应商"));
        List<String> allowed = Arrays.stream(forms.split(",")).map(String::trim).toList();
        if (requested == null || requested.isBlank()) {
            return allowed.contains("ESIM") ? "ESIM" : allowed.getFirst();
        }
        String form = requested.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(form)) {
            throw new UserFacingException("该卡产品不支持这种卡形态");
        }
        return form;
    }
}
