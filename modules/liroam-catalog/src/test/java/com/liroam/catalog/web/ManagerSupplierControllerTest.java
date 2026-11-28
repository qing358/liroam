package com.liroam.catalog.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.Set;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.liroam.catalog.SupplierAdapterRegistry;
import com.liroam.catalog.SupplierAdmin;
import com.liroam.common.audit.AuditLog;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.LiroamApiExceptionHandler;
import com.liroam.common.web.UserFacingException;
import com.liroam.schema.testing.ItSchema;
import com.liroam.supplier.spi.SupplierAdapter;
import com.liroam.supplier.spi.SupplierCapabilities;
import com.liroam.supplier.spi.SupplierCapabilities.CredentialChannel;
import com.liroam.supplier.spi.SupplierCapabilities.InventoryMode;
import com.liroam.supplier.spi.SupplierCapabilities.TopUpMode;

/**
 * 后台「商品 › 旅行卡配置 › 供应商」接口：列表、新增、改资料、启停与可否上架、切换适配器（输入代号二次确认）；每次改动留审计。
 * 适配器下拉只列本进程已装配的；模拟实现只在 dev / test 列出。
 */
class ManagerSupplierControllerTest {

    static final class FakeActor implements CurrentActor {

        volatile String operator;

        @Override
        public String requireMemberId() {
            throw new UserFacingException("请先登录");
        }

        @Override
        public String requireOperator() {
            if (operator == null) {
                throw new UserFacingException("请先登录");
            }
            return operator;
        }
    }

    private static final FakeActor actor = new FakeActor();
    private static JdbcTemplate jdbc;
    /** 本机 / 测试环境：模拟适配器可选。 */
    private static MockMvc dev;
    /** 非 dev / test：模拟适配器不进下拉，也不能被选中。 */
    private static MockMvc nonDev;

    @BeforeAll
    static void start() {
        DataSource ds = ItSchema.migrated("catalog_supplier_web");
        jdbc = new JdbcTemplate(ds);
        JdbcClient client = JdbcClient.create(ds);
        AuditLog audit = new AuditLog(client);
        Map<String, SupplierAdapter> adapters = Map.of("sup-real", adapter(120), "sup-sim", adapter(60));
        dev = mvc(new SupplierAdmin(client, new SupplierAdapterRegistry(adapters, Set.of("sup-sim"), true), audit));
        nonDev = mvc(new SupplierAdmin(client, new SupplierAdapterRegistry(adapters, Set.of("sup-sim"), false), audit));
    }

    private static MockMvc mvc(SupplierAdmin admin) {
        return MockMvcBuilders.standaloneSetup(new ManagerSupplierController(actor, admin)).setControllerAdvice(new LiroamApiExceptionHandler()).build();
    }

    private static SupplierAdapter adapter(int ratePerMinute) {
        SupplierAdapter a = mock(SupplierAdapter.class);
        when(a.capabilities()).thenReturn(new SupplierCapabilities(InventoryMode.POOL_REQUIRED, Set.of(CredentialChannel.IMPORT), Set.of(), Set.of(),
                TopUpMode.ADD_PACKAGE, false, false, false, ratePerMinute));
        return a;
    }

    @BeforeEach
    void reset() {
        jdbc.update("DELETE FROM lr_sku_binding");
        jdbc.update("DELETE FROM lr_supplier");
        jdbc.update("DELETE FROM lr_audit_log");
        actor.operator = "manager:admin";
    }

    private static long supplier(String code, String adapterKey, boolean enabled, boolean listing) {
        jdbc.update("INSERT INTO lr_supplier (code, name, adapter_key, enabled, listing_enabled) VALUES (?, ?, ?, ?, ?)", code, code + " 名称",
                adapterKey, enabled, listing);
        return jdbc.queryForObject("SELECT id FROM lr_supplier WHERE code = ?", Long.class, code);
    }

    private static void binding(long supplierId, String sku, String state) {
        jdbc.update("INSERT INTO lr_sku_binding (li_goods_sku_id, li_goods_id, sku_kind, supplier_id, card_product_id, region_id, form, "
                + "plan_template_id, offering_id, listing_state) VALUES (?, 'G1', 'NEW_CARD', ?, 1, 1, 'ESIM', 1, 1, ?)", sku, supplierId, state);
    }

    private static ResultActions send(MockMvc mvc, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, String body)
            throws Exception {
        return mvc.perform(req.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static ResultActions ok(ResultActions r) throws Exception {
        return r.andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.code").value(200));
    }

    private static void refused(ResultActions r, String message) throws Exception {
        r.andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(message)).andExpect(jsonPath("$.result").doesNotExist());
    }

    private static int audits(String action) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM lr_audit_log WHERE action = ?", Integer.class, action);
    }

    private static String auditJson(String action, String column) {
        return jdbc.queryForObject("SELECT CAST(" + column + " AS CHAR) FROM lr_audit_log WHERE action = ? ORDER BY id DESC LIMIT 1", String.class, action);
    }

    @Test
    void listShowsWiringDefaultRateAndListedSkuCount() throws Exception {
        long a = supplier("SUP_A", "sup-real", true, true);
        supplier("SUP_X", "gone", false, false);
        binding(a, "1001", "LISTED");
        binding(a, "1002", "DRAFT");
        jdbc.update("UPDATE lr_supplier SET contact_name = '王经理', contact_info = '0531-0000', settlement_note = '月结' WHERE id = ?", a);

        ok(dev.perform(get("/manager/liroam/suppliers")))
                .andExpect(jsonPath("$.result.length()").value(2))
                .andExpect(jsonPath("$.result[0].code").value("SUP_A"))
                .andExpect(jsonPath("$.result[0].adapterKey").value("sup-real"))
                .andExpect(jsonPath("$.result[0].adapterWired").value(true))
                .andExpect(jsonPath("$.result[0].adapterSimulated").value(false))
                .andExpect(jsonPath("$.result[0].enabled").value(true))
                .andExpect(jsonPath("$.result[0].listingEnabled").value(true))
                .andExpect(jsonPath("$.result[0].rateLimitPerMin").doesNotExist())
                .andExpect(jsonPath("$.result[0].defaultRateLimitPerMin").value(120))
                .andExpect(jsonPath("$.result[0].contactName").value("王经理"))
                .andExpect(jsonPath("$.result[0].contactInfo").value("0531-0000"))
                .andExpect(jsonPath("$.result[0].settlementNote").value("月结"))
                .andExpect(jsonPath("$.result[0].listedSkuCount").value(1))
                .andExpect(jsonPath("$.result[1].code").value("SUP_X"))
                .andExpect(jsonPath("$.result[1].adapterWired").value(false))
                .andExpect(jsonPath("$.result[1].defaultRateLimitPerMin").doesNotExist())
                .andExpect(jsonPath("$.result[1].listedSkuCount").value(0));

        actor.operator = null;
        refused(dev.perform(get("/manager/liroam/suppliers")), "请先登录");
    }

    @Test
    void adapterOptionsListWiredAdaptersAndHideSimulatedOutsideDevAndTest() throws Exception {
        ok(dev.perform(get("/manager/liroam/suppliers/adapters")))
                .andExpect(jsonPath("$.result.length()").value(2))
                .andExpect(jsonPath("$.result[0].key").value("sup-real"))
                .andExpect(jsonPath("$.result[0].simulated").value(false))
                .andExpect(jsonPath("$.result[0].defaultRateLimitPerMin").value(120))
                .andExpect(jsonPath("$.result[1].key").value("sup-sim"))
                .andExpect(jsonPath("$.result[1].simulated").value(true));

        ok(nonDev.perform(get("/manager/liroam/suppliers/adapters")))
                .andExpect(jsonPath("$.result.length()").value(1))
                .andExpect(jsonPath("$.result[0].key").value("sup-real"));
    }

    @Test
    void createStartsDisabledAndNotListableAndValidatesInput() throws Exception {
        ok(send(dev, post("/manager/liroam/suppliers"), """
                {"code":"SUP_C","name":" 新供应商 ","adapterKey":"sup-real","rateLimitPerMin":30,"contactName":"李","contactInfo":"li@example.com",
                 "settlementNote":"预付"}"""))
                .andExpect(jsonPath("$.result.id").isNumber())
                .andExpect(jsonPath("$.result.code").value("SUP_C"))
                .andExpect(jsonPath("$.result.name").value("新供应商"))
                .andExpect(jsonPath("$.result.enabled").value(false))
                .andExpect(jsonPath("$.result.listingEnabled").value(false))
                .andExpect(jsonPath("$.result.rateLimitPerMin").value(30))
                .andExpect(jsonPath("$.result.settlementNote").value("预付"));
        assertThat(audits("SUPPLIER_CREATE")).isEqualTo(1);

        refused(send(dev, post("/manager/liroam/suppliers"), "{\"code\":\"SUP_C\",\"name\":\"重复\",\"adapterKey\":\"sup-real\"}"), "供应商代号 SUP_C 已存在");
        refused(send(dev, post("/manager/liroam/suppliers"), "{\"code\":\"sup c\",\"name\":\"x\",\"adapterKey\":\"sup-real\"}"),
                "供应商代号用大写字母开头，只含大写字母、数字、下划线，2–32 位");
        refused(send(dev, post("/manager/liroam/suppliers"), "{\"code\":\"SUP_D\",\"name\":\" \",\"adapterKey\":\"sup-real\"}"), "请填写供应商名称");
        refused(send(dev, post("/manager/liroam/suppliers"), "{\"code\":\"SUP_D\",\"name\":\"x\",\"adapterKey\":\"gone\"}"), "请选择本进程已装配的适配器");
        refused(send(nonDev, post("/manager/liroam/suppliers"), "{\"code\":\"SUP_D\",\"name\":\"x\",\"adapterKey\":\"sup-sim\"}"), "请选择本进程已装配的适配器");
        refused(send(dev, post("/manager/liroam/suppliers"), "{\"code\":\"SUP_D\",\"name\":\"x\",\"adapterKey\":\"sup-real\",\"rateLimitPerMin\":0}"),
                "限流须为 1–60000 次/分钟，留空用适配器默认值");
        refused(send(dev, post("/manager/liroam/suppliers"), ""), "请填写供应商信息");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM lr_supplier", Integer.class)).isEqualTo(1);
    }

    @Test
    void profileUpdateSavesNameRateAndNotesWithAudit() throws Exception {
        long a = supplier("SUP_A", "sup-real", true, true);

        ok(send(dev, put("/manager/liroam/suppliers/{id}", a), """
                {"name":"供应商甲","rateLimitPerMin":90,"contactName":"王","contactInfo":"138","settlementNote":"月结 30 天"}"""))
                .andExpect(jsonPath("$.result.name").value("供应商甲"))
                .andExpect(jsonPath("$.result.rateLimitPerMin").value(90))
                .andExpect(jsonPath("$.result.contactName").value("王"))
                .andExpect(jsonPath("$.result.settlementNote").value("月结 30 天"))
                .andExpect(jsonPath("$.result.enabled").value(true));
        assertThat(auditJson("SUPPLIER_PROFILE", "before_json")).contains("\"rateLimitPerMin\": null");
        assertThat(auditJson("SUPPLIER_PROFILE", "after_json")).contains("\"rateLimitPerMin\": 90").contains("\"name\": \"供应商甲\"");

        ok(send(dev, put("/manager/liroam/suppliers/{id}", a), "{\"name\":\"供应商甲\",\"rateLimitPerMin\":null,\"contactName\":\" \"}"))
                .andExpect(jsonPath("$.result.rateLimitPerMin").doesNotExist())
                .andExpect(jsonPath("$.result.contactName").doesNotExist());

        refused(send(dev, put("/manager/liroam/suppliers/{id}", a), "{\"name\":\"\"}"), "请填写供应商名称");
        refused(send(dev, put("/manager/liroam/suppliers/{id}", a), "{\"name\":\"x\",\"rateLimitPerMin\":60001}"), "限流须为 1–60000 次/分钟，留空用适配器默认值");
        refused(send(dev, put("/manager/liroam/suppliers/{id}", 999999), "{\"name\":\"x\"}"), "找不到这个供应商");
        assertThat(audits("SUPPLIER_PROFILE")).isEqualTo(2);
    }

    @Test
    void enableNeedsWiredAdapterListingNeedsEnabledAndDisablingClosesListing() throws Exception {
        long a = supplier("SUP_A", "sup-real", false, false);
        long x = supplier("SUP_X", "gone", false, false);

        refused(send(dev, put("/manager/liroam/suppliers/{id}/status", x), "{\"enabled\":true}"), "适配器 gone 未装配，不能启用");
        refused(send(dev, put("/manager/liroam/suppliers/{id}/status", a), "{\"listingEnabled\":true}"), "先启用供应商，再开放上架");

        ok(send(dev, put("/manager/liroam/suppliers/{id}/status", a), "{\"enabled\":true,\"listingEnabled\":true}"))
                .andExpect(jsonPath("$.result.enabled").value(true))
                .andExpect(jsonPath("$.result.listingEnabled").value(true));
        ok(send(dev, put("/manager/liroam/suppliers/{id}/status", a), "{\"listingEnabled\":false}"))
                .andExpect(jsonPath("$.result.enabled").value(true))
                .andExpect(jsonPath("$.result.listingEnabled").value(false));
        send(dev, put("/manager/liroam/suppliers/{id}/status", a), "{\"listingEnabled\":true}");
        ok(send(dev, put("/manager/liroam/suppliers/{id}/status", a), "{\"enabled\":false}"))
                .andExpect(jsonPath("$.result.enabled").value(false))
                .andExpect(jsonPath("$.result.listingEnabled").value(false));

        assertThat(audits("SUPPLIER_STATUS")).isEqualTo(4);
        assertThat(auditJson("SUPPLIER_STATUS", "before_json")).contains("\"enabled\": true").contains("\"listingEnabled\": true");
        assertThat(auditJson("SUPPLIER_STATUS", "after_json")).contains("\"enabled\": false").contains("\"listingEnabled\": false");
        assertThat(jdbc.queryForObject("SELECT actor FROM lr_audit_log WHERE action = 'SUPPLIER_STATUS' LIMIT 1", String.class)).isEqualTo("manager:admin");
    }

    @Test
    void switchingAdapterNeedsTypedCodeAndSelectableAdapterAndIsAudited() throws Exception {
        long a = supplier("SUP_A", "sup-real", true, true);
        String path = "/manager/liroam/suppliers/{id}/adapter";

        refused(send(dev, put(path, a), "{\"adapterKey\":\"sup-sim\"}"), "请输入供应商代号 SUP_A 确认切换");
        refused(send(dev, put(path, a), "{\"adapterKey\":\"sup-sim\",\"confirmCode\":\"SUP_B\"}"), "请输入供应商代号 SUP_A 确认切换");
        refused(send(dev, put(path, a), "{\"adapterKey\":\"sup-real\",\"confirmCode\":\"SUP_A\"}"), "已经是这个适配器");
        refused(send(dev, put(path, a), "{\"adapterKey\":\"gone\",\"confirmCode\":\"SUP_A\"}"), "请选择本进程已装配的适配器");
        refused(send(nonDev, put(path, a), "{\"adapterKey\":\"sup-sim\",\"confirmCode\":\"SUP_A\"}"), "请选择本进程已装配的适配器");
        assertThat(audits("SUPPLIER_ADAPTER_SWITCH")).isZero();

        ok(send(dev, put(path, a), "{\"adapterKey\":\"sup-sim\",\"confirmCode\":\"SUP_A\"}"))
                .andExpect(jsonPath("$.result.adapterKey").value("sup-sim"))
                .andExpect(jsonPath("$.result.adapterSimulated").value(true))
                .andExpect(jsonPath("$.result.defaultRateLimitPerMin").value(60))
                .andExpect(jsonPath("$.result.enabled").value(true));
        assertThat(auditJson("SUPPLIER_ADAPTER_SWITCH", "before_json")).isEqualTo("{\"adapterKey\": \"sup-real\"}");
        assertThat(auditJson("SUPPLIER_ADAPTER_SWITCH", "after_json")).isEqualTo("{\"adapterKey\": \"sup-sim\"}");
    }
}
