package com.liroam.fulfillment.pool;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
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

/**
 * 卡池（池模式供应商，domain-design §6.2）：运营导入预置卡号（可带交码内容），ALLOCATE 指令按卡的供应商 + 卡产品 + 形态取一张。
 * 卡号与交码内容一律加密入库，按 {@code iccid_hash} 去重（池内与已出卡都算重复）。
 */
public class CardPool {

    /** @param lpa 可空：随卡号批次提供的交码内容 */
    public record PoolItemRow(String iccid, String lpa) {

        @Override
        public String toString() {
            return "PoolItemRow[***]";
        }
    }

    public record Problem(int lineNo, String reason) {
    }

    public record ImportReport(int imported, int duplicates, List<Problem> invalid) {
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

    public ImportReport syncFromUpstream(long supplierId, long cardProductId, String form, String actor) {
        String poolForm = poolForm(supplierId, cardProductId, form);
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
        var outcome = port.listIdleCards();
        if (!(outcome instanceof com.liroam.supplier.spi.Outcome.Ok<List<com.liroam.supplier.spi.SupplierCatalogPort.RemoteIdleCard>>(var remoteCards))) {
            String reason = outcome instanceof com.liroam.supplier.spi.Outcome.Rejected<?> r ? r.message()
                    : outcome instanceof com.liroam.supplier.spi.Outcome.Retryable<?> rt ? rt.reason()
                    : outcome instanceof com.liroam.supplier.spi.Outcome.Unknown<?> u ? u.reason()
                    : "未知错误";
            throw new UserFacingException("拉取上游空闲卡失败：" + reason);
        }
        List<PoolItemRow> rows = remoteCards.stream()
                .filter(c -> c.form() == null || c.form().isBlank() || c.form().equalsIgnoreCase(poolForm))
                .map(c -> new PoolItemRow(c.iccid(), null))
                .toList();
        return importItemsWithAction(supplierId, cardProductId, poolForm, rows, actor, "POOL_SYNC_UPSTREAM");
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

    /** 事务内为卡分配一张池卡；池空返回 empty。 */
    public Optional<Item> allocate(Card card) {
        Optional<Item> item = items.lockAvailable(card.supplierId(), card.cardProductId(), card.form());
        item.ifPresent(i -> items.allocate(i.id(), card.id()));
        return item;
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
