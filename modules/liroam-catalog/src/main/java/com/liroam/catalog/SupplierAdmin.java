package com.liroam.catalog;

import java.util.List;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.liroam.common.audit.AuditLog;
import com.liroam.common.web.UserFacingException;

/**
 * 后台供应商维护（{@code lr_supplier}）：新增、资料与限流、启停与可否上架、切换适配器。每次改动写审计。
 * 适配器只能选本进程已装配的（{@link SupplierAdapterRegistry#isSelectable}）；新增的供应商停用且不开放上架，核对后再启用。
 */
public class SupplierAdmin {

    public static final int MAX_RATE_LIMIT_PER_MIN = 60000;

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{1,31}");
    private static final String RATE_LIMIT_HINT = "限流须为 1–" + MAX_RATE_LIMIT_PER_MIN + " 次/分钟，留空用适配器默认值";
    private static final String NOT_SELECTABLE = "请选择本进程已装配的适配器";

    /**
     * @param rateLimitPerMin        覆盖值；null 用适配器声明的 {@code defaultRateLimitPerMin}
     * @param defaultRateLimitPerMin 适配器未装配时为 null
     * @param listedSkuCount         在售（LISTED）SKU 数：停用或关上架后它们都不能下单
     */
    public record SupplierView(long id, String code, String name, String adapterKey, boolean adapterWired, boolean adapterSimulated, boolean enabled,
            boolean listingEnabled, Integer rateLimitPerMin, Integer defaultRateLimitPerMin, String contactName, String contactInfo,
            String settlementNote, int listedSkuCount) {
    }

    public record AdapterOption(String key, boolean simulated, int defaultRateLimitPerMin) {
    }

    public record NewSupplier(String code, String name, String adapterKey, Integer rateLimitPerMin, String contactName, String contactInfo,
            String settlementNote) {
    }

    /** 整体替换这几项；留空即清空。 */
    public record SupplierProfile(String name, Integer rateLimitPerMin, String contactName, String contactInfo, String settlementNote) {
    }

    /** 为空的字段不改；停用时一并关闭上架。 */
    public record SupplierStatus(Boolean enabled, Boolean listingEnabled) {
    }

    /** @param confirmCode 须与供应商代号一致（二次确认） */
    public record AdapterSwitch(String adapterKey, String confirmCode) {
    }

    private record Row(long id, String code, String name, String adapterKey, boolean enabled, boolean listingEnabled, Integer rateLimitPerMin,
            String contactName, String contactInfo, String settlementNote, int listedSkuCount) {
    }

    private static final String SELECT = """
            SELECT s.id, s.code, s.name, s.adapter_key, s.enabled, s.listing_enabled, s.rate_limit_per_min, s.contact_name, s.contact_info,
                   s.settlement_note,
                   (SELECT COUNT(*) FROM lr_sku_binding b WHERE b.supplier_id = s.id AND b.listing_state = 'LISTED') AS listed_sku_count
              FROM lr_supplier s
            """;

    /** 审计快照由库直接拼 JSON，前后两次用同一表达式。 */
    private static final String PROFILE_JSON = "JSON_OBJECT('name', name, 'rateLimitPerMin', rate_limit_per_min, 'contactName', contact_name, "
            + "'contactInfo', contact_info, 'settlementNote', settlement_note)";
    private static final String STATUS_JSON = "JSON_OBJECT('enabled', CAST(IF(enabled, 'true', 'false') AS JSON), "
            + "'listingEnabled', CAST(IF(listing_enabled, 'true', 'false') AS JSON))";
    private static final String ADAPTER_JSON = "JSON_OBJECT('adapterKey', adapter_key)";

    private final JdbcClient jdbc;
    private final SupplierAdapterRegistry adapters;
    private final AuditLog audit;

    public SupplierAdmin(JdbcClient jdbc, SupplierAdapterRegistry adapters, AuditLog audit) {
        this.jdbc = jdbc;
        this.adapters = adapters;
        this.audit = audit;
    }

    public List<SupplierView> list() {
        return jdbc.sql(SELECT + " ORDER BY s.id").query(Row.class).list().stream().map(this::view).toList();
    }

    public List<AdapterOption> adapterOptions() {
        return adapters.selectable().stream()
                .map(key -> new AdapterOption(key, adapters.simulated(key), adapters.find(key).orElseThrow().capabilities().rateLimitPerMinute()))
                .toList();
    }

    public SupplierView create(NewSupplier body, String actor) {
        if (body == null) {
            throw new UserFacingException("请填写供应商信息");
        }
        String code = trimToNull(body.code());
        if (code == null || !CODE.matcher(code).matches()) {
            throw new UserFacingException("供应商代号用大写字母开头，只含大写字母、数字、下划线，2–32 位");
        }
        String name = requireName(body.name());
        requireSelectable(body.adapterKey());
        Integer rate = checkRate(body.rateLimitPerMin());
        String contactName = text(body.contactName(), 64, "对接人");
        String contactInfo = text(body.contactInfo(), 255, "联系方式");
        String note = text(body.settlementNote(), 1000, "结算备注");
        if (jdbc.sql("SELECT COUNT(*) FROM lr_supplier WHERE code = ?").param(code).query(Integer.class).single() > 0) {
            throw duplicate(code);
        }
        try {
            jdbc.sql("""
                    INSERT INTO lr_supplier (code, name, adapter_key, enabled, listing_enabled, rate_limit_per_min, contact_name, contact_info, settlement_note)
                    VALUES (?, ?, ?, 0, 0, ?, ?, ?, ?)
                    """).params(code, name, body.adapterKey(), rate, contactName, contactInfo, note).update();
        } catch (DuplicateKeyException e) {
            throw duplicate(code);
        }
        long id = jdbc.sql("SELECT id FROM lr_supplier WHERE code = ?").param(code).query(Long.class).single();
        audit.record(actor, "SUPPLIER_CREATE", "SUPPLIER", Long.toString(id), null,
                snapshot(id, "JSON_OBJECT('code', code, 'adapterKey', adapter_key, 'profile', " + PROFILE_JSON + ")"));
        return view(id);
    }

    public SupplierView updateProfile(long id, SupplierProfile body, String actor) {
        require(id);
        if (body == null) {
            throw new UserFacingException("请填写供应商名称");
        }
        String name = requireName(body.name());
        Integer rate = checkRate(body.rateLimitPerMin());
        String contactName = text(body.contactName(), 64, "对接人");
        String contactInfo = text(body.contactInfo(), 255, "联系方式");
        String note = text(body.settlementNote(), 1000, "结算备注");
        String before = snapshot(id, PROFILE_JSON);
        jdbc.sql("""
                UPDATE lr_supplier SET name = ?, rate_limit_per_min = ?, contact_name = ?, contact_info = ?, settlement_note = ?,
                       version = version + 1, updated_at = UTC_TIMESTAMP(3)
                 WHERE id = ?
                """).params(name, rate, contactName, contactInfo, note, id).update();
        audit.record(actor, "SUPPLIER_PROFILE", "SUPPLIER", Long.toString(id), before, snapshot(id, PROFILE_JSON));
        return view(id);
    }

    public SupplierView updateStatus(long id, SupplierStatus body, String actor) {
        Row before = require(id);
        boolean enabled = body != null && body.enabled() != null ? body.enabled() : before.enabled();
        boolean listing = body != null && body.listingEnabled() != null ? body.listingEnabled() : before.listingEnabled();
        if (enabled && !before.enabled() && adapters.find(before.adapterKey()).isEmpty()) {
            throw new UserFacingException("适配器 " + before.adapterKey() + " 未装配，不能启用");
        }
        if (!enabled && body != null && Boolean.TRUE.equals(body.listingEnabled())) {
            throw new UserFacingException("先启用供应商，再开放上架");
        }
        listing = enabled && listing;
        String beforeJson = snapshot(id, STATUS_JSON);
        jdbc.sql("""
                UPDATE lr_supplier SET enabled = ?, listing_enabled = ?, version = version + 1, updated_at = UTC_TIMESTAMP(3) WHERE id = ?
                """).params(enabled, listing, id).update();
        audit.record(actor, "SUPPLIER_STATUS", "SUPPLIER", Long.toString(id), beforeJson, snapshot(id, STATUS_JSON));
        return view(id);
    }

    public SupplierView switchAdapter(long id, AdapterSwitch body, String actor) {
        Row before = require(id);
        if (body == null || !before.code().equals(trimToNull(body.confirmCode()))) {
            throw new UserFacingException("请输入供应商代号 " + before.code() + " 确认切换");
        }
        if (before.adapterKey().equals(body.adapterKey())) {
            throw new UserFacingException("已经是这个适配器");
        }
        requireSelectable(body.adapterKey());
        String beforeJson = snapshot(id, ADAPTER_JSON);
        jdbc.sql("UPDATE lr_supplier SET adapter_key = ?, version = version + 1, updated_at = UTC_TIMESTAMP(3) WHERE id = ?")
                .params(body.adapterKey(), id).update();
        audit.record(actor, "SUPPLIER_ADAPTER_SWITCH", "SUPPLIER", Long.toString(id), beforeJson, snapshot(id, ADAPTER_JSON));
        return view(id);
    }

    private Row require(long id) {
        return jdbc.sql(SELECT + " WHERE s.id = ?").param(id).query(Row.class).optional()
                .orElseThrow(() -> new UserFacingException("找不到这个供应商"));
    }

    private SupplierView view(long id) {
        return view(require(id));
    }

    private SupplierView view(Row r) {
        var adapter = adapters.find(r.adapterKey());
        return new SupplierView(r.id(), r.code(), r.name(), r.adapterKey(), adapter.isPresent(), adapters.simulated(r.adapterKey()), r.enabled(),
                r.listingEnabled(), r.rateLimitPerMin(), adapter.map(a -> a.capabilities().rateLimitPerMinute()).orElse(null), r.contactName(),
                r.contactInfo(), r.settlementNote(), r.listedSkuCount());
    }

    private String snapshot(long id, String jsonObject) {
        return jdbc.sql("SELECT " + jsonObject + " FROM lr_supplier WHERE id = ?").param(id).query(String.class).single();
    }

    private void requireSelectable(String adapterKey) {
        if (adapterKey == null || !adapters.isSelectable(adapterKey)) {
            throw new UserFacingException(NOT_SELECTABLE);
        }
    }

    private static String requireName(String raw) {
        String name = trimToNull(raw);
        if (name == null) {
            throw new UserFacingException("请填写供应商名称");
        }
        return text(name, 128, "供应商名称");
    }

    private static Integer checkRate(Integer rate) {
        if (rate != null && (rate < 1 || rate > MAX_RATE_LIMIT_PER_MIN)) {
            throw new UserFacingException(RATE_LIMIT_HINT);
        }
        return rate;
    }

    private static String text(String raw, int maxLength, String label) {
        String s = trimToNull(raw);
        if (s != null && s.length() > maxLength) {
            throw new UserFacingException(label + "不超过 " + maxLength + " 字");
        }
        return s;
    }

    private static UserFacingException duplicate(String code) {
        return new UserFacingException("供应商代号 " + code + " 已存在");
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
