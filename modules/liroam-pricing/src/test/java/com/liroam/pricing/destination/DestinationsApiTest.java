package com.liroam.pricing.destination;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.liroam.catalog.CatalogSettings;
import com.liroam.common.setting.SettingScope;
import com.liroam.common.web.LiroamApiExceptionHandler;
import com.liroam.pricing.PricingSettings;
import com.liroam.pricing.catalog.ShellSkuShelf;
import com.liroam.pricing.region.RegionDictionary;
import com.liroam.pricing.testing.PricedCatalog;
import com.liroam.pricing.testing.PricingFixture;
import com.liroam.pricing.web.DestinationBuyerController;

/**
 * 目的地聚合（K3）：只列可买的新卡 SKU（LISTED、供应商可上架、壳上架且审核通过），价格只读壳 SKU，响应不带任何供应商信息。
 * 目录：日本 4 个在售 + 下架 / 壳下架 / 加包各 1；中国 1；香港 1（需实名）+ 含号码 1；区域组「亚洲两地」（日本 + 中国）1；全球组无在售。
 */
class DestinationsApiTest {

    static final String SUPPLIER_NAME = "某卡商甲";

    private PricingFixture f;
    private PricedCatalog c;
    private final FakeShelf shelf = new FakeShelf();
    private MockMvc mvc;
    private long jp1;

    @BeforeEach
    void setUp() {
        f = PricingFixture.create("pricing_destinations");
        c = PricedCatalog.seed(f);
        f.jdbc.update("UPDATE lr_supplier SET name = ? WHERE id = ?", SUPPLIER_NAME, c.supplier);
        long voicePlan = plan("2GB + 100 分钟 + 50 条", 2L << 30, 6000L, 50, 7);
        long unlimited = plan("不限量", null, null, null, 5);

        jp1 = onShelf("JP-1", 3990, f.sku("JP-1", c.supplier, c.product, "JP", "ESIM", c.plan2gb));
        onShelf("JP-2", 4590, f.sku("JP-2", c.supplier, c.product, "JP", "PHYSICAL", c.plan2gb));
        onShelf("JP-V", 5990, f.sku("JP-V", c.supplier, c.product, "JP", "ESIM", voicePlan));
        onShelf("JP-U", 8990, f.sku("JP-U", c.supplier, c.product, "JP", "ESIM", unlimited));
        f.sku("JP-DOWN", c.supplier, c.product, "JP", "ESIM", c.plan2gb);
        onShelf("JP-DEL", 1000, f.insertSku("JP-DEL", "NEW_CARD", c.supplier, c.product, f.regionId("JP"), null, "ESIM", c.plan2gb, "DELISTED"));
        onShelf("JP-TOP", 500, f.insertSku("JP-TOP", "TOP_UP", c.supplier, c.product, f.regionId("JP"), null, "ESIM", c.plan2gb, "LISTED"));
        onShelf("CN-1", 2990, f.sku("CN-1", c.supplier, c.product, "CN", "ESIM", c.plan2gb));
        onShelf("HK-1", 2990, f.sku("HK-1", c.supplier, c.product, "HK", "ESIM", c.plan2gb));
        long numbered = onShelf("HK-NUM", 100, f.sku("HK-NUM", c.supplier, c.product, "HK", "ESIM", c.plan2gb));
        f.jdbc.update("UPDATE lr_sku_binding SET numbered_gate = 1 WHERE id = ?", numbered);

        long asia = f.regionGroup("ASIA2", "JP", "CN");
        f.jdbc.update("UPDATE lr_region_group SET name_zh = '亚洲两地', name_en = 'Asia 2', aliases = 'yazhou,东亚', continent = '亚洲' WHERE id = ?", asia);
        onShelf("ASIA-1", 6990, f.groupSku("ASIA-1", c.supplier, c.product, asia, "ESIM", c.plan2gb));
        long world = f.regionGroup("WORLD", "JP", "CN", "HK");
        f.jdbc.update("UPDATE lr_region_group SET kind = 'GLOBAL', name_zh = '全球' WHERE id = ?", world);

        f.settings.set(PricingSettings.DESTINATION_HOT_CODES, SettingScope.GLOBAL, "JP", "manager:ops");

        Destinations destinations = new Destinations(f.client, f.settings, RegionDictionary.load(), f.describer, shelf);
        mvc = MockMvcBuilders.standaloneSetup(new DestinationBuyerController(destinations))
                .setControllerAdvice(new LiroamApiExceptionHandler())
                .build();
    }

    @Test
    void listsOnlySellableDestinationsWithShellPricesAndNoSupplierFields() throws Exception {
        ResultActions list = mvc.perform(get("/buyer/liroam/destinations"))
                .andExpect(header().string("Cache-Control", containsString("max-age=")))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result[*].code", contains("JP", "CN", "HK", "ASIA2")))
                .andExpect(jsonPath("$.result[0].nameZh").value("日本"))
                .andExpect(jsonPath("$.result[0].nameEn").value("Japan"))
                .andExpect(jsonPath("$.result[0].kind").value("COUNTRY"))
                .andExpect(jsonPath("$.result[0].continent").value("亚洲"))
                .andExpect(jsonPath("$.result[0].fromPriceFen").value(3990))
                .andExpect(jsonPath("$.result[0].planCount").value(4))
                .andExpect(jsonPath("$.result[0].regionCount").value(1))
                .andExpect(jsonPath("$.result[0].hot").value(true))
                .andExpect(jsonPath("$.result[1].hot").value(false))
                .andExpect(jsonPath("$.result[2].aliases", contains("中国香港")))
                .andExpect(jsonPath("$.result[2].planCount").value(1))
                .andExpect(jsonPath("$.result[3].kind").value("REGION_GROUP"))
                .andExpect(jsonPath("$.result[3].nameZh").value("亚洲两地"))
                .andExpect(jsonPath("$.result[3].nameEn").value("Asia 2"))
                .andExpect(jsonPath("$.result[3].aliases", contains("yazhou", "东亚")))
                .andExpect(jsonPath("$.result[3].fromPriceFen").value(6990))
                .andExpect(jsonPath("$.result[3].regionCount").value(2));
        assertNoSupplierTrace(list.andReturn().getResponse().getContentAsString());
    }

    @Test
    void searchMatchesChineseAliasEnglishPinyinInitialsAndGroupMembers() throws Exception {
        assertSearch("日本", "JP", "ASIA2");
        assertSearch("riben", "JP", "ASIA2");
        assertSearch("RB", "JP", "ASIA2");
        assertSearch("japan", "JP", "ASIA2");
        assertSearch("jp", "JP", "ASIA2");
        assertSearch("中国香港", "HK");
        assertSearch("xiang gang", "HK");
        assertSearch("yazhou", "ASIA2");
        assertSearch("东亚", "ASIA2");
        mvc.perform(get("/buyer/liroam/destinations").param("q", "火星")).andExpect(jsonPath("$.result", hasSize(0)));
    }

    @Test
    void plansCarryK3FieldsSortedByShellPrice() throws Exception {
        f.setFx("0.9");
        f.fxSync.run("system:fx");
        f.prices.activateManual(jp1, 1990, "manager:ops");

        ResultActions plans = mvc.perform(get("/buyer/liroam/destinations/{code}/plans", "JP"))
                .andExpect(header().string("Cache-Control", containsString("max-age=")))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.destination.code").value("JP"))
                .andExpect(jsonPath("$.result.destination.planCount").value(4))
                .andExpect(jsonPath("$.result.destination.regionCount").value(1))
                .andExpect(jsonPath("$.result.plans[*].skuId", contains("JP-1", "JP-2", "JP-V", "JP-U")))
                .andExpect(jsonPath("$.result.plans[0].priceFen").value(3990))
                .andExpect(jsonPath("$.result.plans[0].goodsId").value("G1"))
                .andExpect(jsonPath("$.result.plans[0].title").value("壳商品 JP-1"))
                .andExpect(jsonPath("$.result.plans[0].days").value(7))
                .andExpect(jsonPath("$.result.plans[0].dataBytes").value(2L << 30))
                .andExpect(jsonPath("$.result.plans[0].unlimited").value(false))
                .andExpect(jsonPath("$.result.plans[0].form").value("ESIM"))
                .andExpect(jsonPath("$.result.plans[0].voice").value(false))
                .andExpect(jsonPath("$.result.plans[0].sms").value(false))
                .andExpect(jsonPath("$.result.plans[0].kycRequired").value(false))
                .andExpect(jsonPath("$.result.plans[0].hasNumber").value(false))
                .andExpect(jsonPath("$.result.plans[0].networks", contains("KDDI", "SoftBank")))
                .andExpect(jsonPath("$.result.plans[0].usageRegionNote", containsString("日本")))
                .andExpect(jsonPath("$.result.plans[1].form").value("PHYSICAL"))
                .andExpect(jsonPath("$.result.plans[2].voice").value(true))
                .andExpect(jsonPath("$.result.plans[2].sms").value(true))
                .andExpect(jsonPath("$.result.plans[3].unlimited").value(true))
                .andExpect(jsonPath("$.result.plans[3].dataBytes").value(nullValue()))
                .andExpect(jsonPath("$.result.plans[3].days").value(5));
        assertNoSupplierTrace(plans.andReturn().getResponse().getContentAsString());

        mvc.perform(get("/buyer/liroam/destinations/{code}/plans", "ASIA2"))
                .andExpect(jsonPath("$.result.destination.kind").value("REGION_GROUP"))
                .andExpect(jsonPath("$.result.plans[0].networks", contains("CMCC", "KDDI", "SoftBank")))
                .andExpect(jsonPath("$.result.plans[0].usageRegionNote", containsString("共 2 个")));
    }

    @Test
    void countryPlansListCoveringRegionGroupPlansSeparately() throws Exception {
        long world = f.jdbc.queryForObject("SELECT id FROM lr_region_group WHERE code = 'WORLD'", Long.class);
        onShelf("WORLD-1", 9990, f.groupSku("WORLD-1", c.supplier, c.product, world, "ESIM", c.plan2gb));

        ResultActions jp = mvc.perform(get("/buyer/liroam/destinations/{code}/plans", "JP"))
                .andExpect(jsonPath("$.result.destination.planCount").value(4))
                .andExpect(jsonPath("$.result.plans[*].skuId", contains("JP-1", "JP-2", "JP-V", "JP-U")))
                .andExpect(jsonPath("$.result.regionPlans[*].code", contains("ASIA2", "WORLD")))
                .andExpect(jsonPath("$.result.regionPlans[0].nameZh").value("亚洲两地"))
                .andExpect(jsonPath("$.result.regionPlans[0].nameEn").value("Asia 2"))
                .andExpect(jsonPath("$.result.regionPlans[0].kind").value("REGION_GROUP"))
                .andExpect(jsonPath("$.result.regionPlans[0].regionCount").value(2))
                .andExpect(jsonPath("$.result.regionPlans[0].plans[*].skuId", contains("ASIA-1")))
                .andExpect(jsonPath("$.result.regionPlans[0].plans[0].priceFen").value(6990))
                .andExpect(jsonPath("$.result.regionPlans[0].plans[0].networks", contains("CMCC", "KDDI", "SoftBank")))
                .andExpect(jsonPath("$.result.regionPlans[0].plans[0].usageRegionNote", containsString("共 2 个")))
                .andExpect(jsonPath("$.result.regionPlans[1].kind").value("GLOBAL"))
                .andExpect(jsonPath("$.result.regionPlans[1].nameZh").value("全球"))
                .andExpect(jsonPath("$.result.regionPlans[1].regionCount").value(3))
                .andExpect(jsonPath("$.result.regionPlans[1].plans[*].skuId", contains("WORLD-1")));
        assertNoSupplierTrace(jp.andReturn().getResponse().getContentAsString());

        plansOf("HK", "form", "ESIM").andExpect(jsonPath("$.result.regionPlans[*].code", contains("WORLD")));
        plansOf("JP", "form", "PHYSICAL").andExpect(jsonPath("$.result.plans[*].skuId", contains("JP-2")))
                .andExpect(jsonPath("$.result.regionPlans", hasSize(0)));
        mvc.perform(get("/buyer/liroam/destinations/{code}/plans", "ASIA2"))
                .andExpect(jsonPath("$.result.plans[*].skuId", contains("ASIA-1")))
                .andExpect(jsonPath("$.result.regionPlans", hasSize(0)));

        f.jdbc.update("UPDATE lr_sku_binding SET listing_state = 'DELISTED' WHERE li_goods_sku_id = 'ASIA-1'");
        shelf.remove("WORLD-1");
        mvc.perform(get("/buyer/liroam/destinations/{code}/plans", "JP"))
                .andExpect(jsonPath("$.result.plans", hasSize(4)))
                .andExpect(jsonPath("$.result.regionPlans", hasSize(0)));
    }

    @Test
    void plansFilterByFormVoiceAndKyc() throws Exception {
        plansOf("JP", "form", "PHYSICAL").andExpect(jsonPath("$.result.plans[*].skuId", contains("JP-2")));
        plansOf("JP", "voice", "true").andExpect(jsonPath("$.result.plans[*].skuId", contains("JP-V")));
        plansOf("JP", "voice", "false").andExpect(jsonPath("$.result.plans", hasSize(3)));
        plansOf("JP", "kyc", "true").andExpect(jsonPath("$.result.plans", hasSize(0)))
                .andExpect(jsonPath("$.result.destination.planCount").value(4));
        plansOf("HK", "kyc", "true").andExpect(jsonPath("$.result.plans[*].skuId", contains("HK-1")))
                .andExpect(jsonPath("$.result.plans[0].kycRequired").value(true));
        plansOf("JP", "form", "BOGUS").andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void shellPriceChangeShowsImmediately() throws Exception {
        shelf.put("JP-1", 3690);
        mvc.perform(get("/buyer/liroam/destinations").param("q", "日本"))
                .andExpect(jsonPath("$.result[0].fromPriceFen").value(3690));
        mvc.perform(get("/buyer/liroam/destinations/{code}/plans", "JP"))
                .andExpect(jsonPath("$.result.plans[0].priceFen").value(3690));
    }

    @Test
    void delistedOrShellDownOrUnlistableDestinationsDisappear() throws Exception {
        f.jdbc.update("UPDATE lr_sku_binding SET listing_state = 'DELISTED' WHERE li_goods_sku_id = 'CN-1'");
        shelf.remove("HK-1");
        mvc.perform(get("/buyer/liroam/destinations"))
                .andExpect(jsonPath("$.result[*].code", contains("JP", "ASIA2")));
        mvc.perform(get("/buyer/liroam/destinations/{code}/plans", "CN"))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").isString());
        mvc.perform(get("/buyer/liroam/destinations/{code}/plans", "WORLD")).andExpect(jsonPath("$.success").value(false));
        mvc.perform(get("/buyer/liroam/destinations/{code}/plans", "ZZ")).andExpect(jsonPath("$.success").value(false));

        f.jdbc.update("UPDATE lr_supplier SET listing_enabled = 0 WHERE id = ?", c.supplier);
        mvc.perform(get("/buyer/liroam/destinations")).andExpect(jsonPath("$.result", hasSize(0)));
    }

    @Test
    void numberedSkusFollowTheGlobalSwitch() throws Exception {
        plansOf("HK", "form", "ESIM").andExpect(jsonPath("$.result.plans[*].skuId", contains("HK-1")));
        f.settings.set(CatalogSettings.NUMBERED_SKU_ENABLED, SettingScope.GLOBAL, true, "manager:ops");
        plansOf("HK", "form", "ESIM").andExpect(jsonPath("$.result.plans[*].skuId", contains("HK-NUM", "HK-1")))
                .andExpect(jsonPath("$.result.plans[0].hasNumber").value(true));
    }

    @Test
    void cleansWholesaleCarrierMarkersAndExposesOrderedChineseCoveredRegions() throws Exception {
        long sheetId = f.jdbc.queryForObject("SELECT id FROM lr_tariff_sheet WHERE supplier_id = ? AND status = 'ACTIVE'", Long.class, c.supplier);
        String resourceCode = f.jdbc.queryForObject("SELECT card_type_code FROM lr_card_product WHERE id = ?", String.class, c.product);
        long jpRegion = f.regionId("JP");
        long cnRegion = f.regionId("CN");
        for (String raw : new String[] {
                "CTM (& ALL)", "CelcomDigi (&ALL)", "TRUE(DTAC) (& all)", "TRUE (DTAC)",
                "XL  ( Excelcom ) /", "Mobicom", "MobiCom (& ALL)", " / - / "}) {
            f.jdbc.update("""
                    INSERT INTO lr_tariff_line (sheet_id, resource_code, kind, continent_raw, country_raw, region_id, carrier_raw, item_raw, unit, unit_price)
                    VALUES (?, ?, 'DATA', '亚洲', '中国', ?, ?, 'Data', 'MB', 0.01)
                    """, sheetId, resourceCode, cnRegion, raw);
        }
        f.jdbc.update("""
                INSERT INTO lr_tariff_line (sheet_id, resource_code, kind, continent_raw, country_raw, region_id, carrier_raw, item_raw, unit, unit_price)
                VALUES (?, ?, 'DATA', '亚洲', '日本', ?, 'SoftBank (& ALL)', 'Data', 'MB', 0.01)
                """, sheetId, resourceCode, jpRegion);

        long world = f.jdbc.queryForObject("SELECT id FROM lr_region_group WHERE code = 'WORLD'", Long.class);
        onShelf("WORLD-1", 9990, f.groupSku("WORLD-1", c.supplier, c.product, world, "ESIM", c.plan2gb));

        // 目的地列表：单国 coveredRegions 为空数组，多国与全球按热门优先输出中文覆盖地区名
        ResultActions list = mvc.perform(get("/buyer/liroam/destinations"))
                .andExpect(jsonPath("$.result[?(@.code == 'JP')].coveredRegions[*]", hasSize(0)))
                .andExpect(jsonPath("$.result[?(@.code == 'ASIA2')].coveredRegions[*]", contains("日本", "中国")))
                .andExpect(jsonPath("$.result[?(@.code == 'WORLD')].coveredRegions[*]", contains("日本", "中国", "香港")));
        assertThat(list.andReturn().getResponse().getContentAsString()).doesNotContainIgnoringCase("& ALL").doesNotContainIgnoringCase("&ALL");

        // 多国目的地页：中文覆盖地区列表 + 清洗去重后的运营商列表（零 (& ALL)）
        ResultActions asiaPlans = mvc.perform(get("/buyer/liroam/destinations/{code}/plans", "ASIA2"))
                .andExpect(jsonPath("$.result.destination.coveredRegions", contains("日本", "中国")))
                .andExpect(jsonPath("$.result.plans[0].networks", contains(
                        "CelcomDigi", "CMCC", "CTM", "KDDI", "MobiCom", "SoftBank", "TRUE (DTAC)", "XL (Excelcom)")));
        assertThat(asiaPlans.andReturn().getResponse().getContentAsString()).doesNotContainIgnoringCase("& ALL").doesNotContainIgnoringCase("&ALL");

        // 单国目的地页：regionPlans 同样携带中文覆盖地区列表，且全响应零 (& ALL)
        ResultActions jpPlans = mvc.perform(get("/buyer/liroam/destinations/{code}/plans", "JP"))
                .andExpect(jsonPath("$.result.destination.coveredRegions", hasSize(0)))
                .andExpect(jsonPath("$.result.plans[0].networks", contains("KDDI", "SoftBank")))
                .andExpect(jsonPath("$.result.regionPlans[0].coveredRegions", contains("日本", "中国")))
                .andExpect(jsonPath("$.result.regionPlans[1].coveredRegions", contains("日本", "中国", "香港")));
        assertThat(jpPlans.andReturn().getResponse().getContentAsString()).doesNotContainIgnoringCase("& ALL").doesNotContainIgnoringCase("&ALL");
    }

    private void assertSearch(String q, String... codes) throws Exception {
        mvc.perform(get("/buyer/liroam/destinations").param("q", q))
                .andExpect(jsonPath("$.result[*].code", contains(codes)));
    }

    private ResultActions plansOf(String code, String param, String value) throws Exception {
        return mvc.perform(get("/buyer/liroam/destinations/{code}/plans", code).param(param, value));
    }

    private void assertNoSupplierTrace(String body) {
        String supplierCode = f.jdbc.queryForObject("SELECT code FROM lr_supplier WHERE id = ?", String.class, c.supplier);
        String adapterKey = f.jdbc.queryForObject("SELECT adapter_key FROM lr_supplier WHERE id = ?", String.class, c.supplier);
        String resourceCode = f.jdbc.queryForObject("SELECT card_type_code FROM lr_card_product WHERE id = ?", String.class, c.product);
        assertThat(body).doesNotContain(SUPPLIER_NAME, supplierCode, adapterKey, "\"" + resourceCode + "\"", "PKG-")
                .doesNotContainIgnoringCase("supplier").doesNotContainIgnoringCase("offering").doesNotContainIgnoringCase("cardProduct");
    }

    private long plan(String name, Long dataBytes, Long voiceSeconds, Integer sms, int days) {
        f.jdbc.update("INSERT INTO lr_plan_template (name, data_quota_bytes, voice_seconds, sms_count, validity_days) VALUES (?, ?, ?, ?, ?)",
                name, dataBytes, voiceSeconds, sms, days);
        return f.jdbc.queryForObject("SELECT MAX(id) FROM lr_plan_template", Long.class);
    }

    private long onShelf(String skuId, long priceFen, long bindingId) {
        shelf.put(skuId, priceFen);
        return bindingId;
    }

    /** 壳里审核通过且上架的 SKU；不在表里 = 下架或不存在。 */
    static final class FakeShelf implements ShellSkuShelf {

        private final Map<String, Long> prices = new LinkedHashMap<>();

        void put(String skuId, long priceFen) {
            prices.put(skuId, priceFen);
        }

        void remove(String skuId) {
            prices.remove(skuId);
        }

        @Override
        public Map<String, ShelfSku> onShelf(Collection<String> skuIds) {
            return skuIds.stream().filter(prices::containsKey).distinct()
                    .collect(Collectors.toMap(id -> id, id -> new ShelfSku(id, "壳商品 " + id, prices.get(id))));
        }
    }
}
