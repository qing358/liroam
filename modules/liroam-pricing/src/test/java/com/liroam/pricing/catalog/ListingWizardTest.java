package com.liroam.pricing.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.liroam.catalog.CatalogSettings;
import com.liroam.catalog.SkuBinding;
import com.liroam.catalog.SkuBinding.ListingState;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.LiroamApiExceptionHandler;
import com.liroam.common.web.UserFacingException;
import com.liroam.pricing.catalog.CatalogAdmin.NewOffering;
import com.liroam.pricing.catalog.ListingWizard.ListedSku;
import com.liroam.pricing.catalog.ListingWizard.ListingResult;
import com.liroam.pricing.catalog.ListingWizard.NewListing;
import com.liroam.pricing.catalog.ListingWizard.PlanChoice;
import com.liroam.pricing.catalog.ListingWizard.PlanOption;
import com.liroam.pricing.catalog.ListingWizard.RegionOption;
import com.liroam.pricing.catalog.ShellSkuDirectory.ShellSku;
import com.liroam.pricing.testing.PricedCatalog;
import com.liroam.pricing.testing.PricingFixture;
import com.liroam.pricing.web.CatalogManagerController;

/**
 * 旅行卡上架向导（B2 / K5）：一个壳商品 = 卡产品 × 使用区域 × 形态，SKU = 套餐。同一事务建壳商品与 SKU、写绑定、定售价（H7）、可选上架；
 * 任何一步失败整笔回滚，不留半个商品；同一请求键重复提交返回同一个商品。
 */
class ListingWizardTest {

    private static final CurrentActor OPERATOR = new CurrentActor() {
        @Override
        public String requireMemberId() {
            throw new UserFacingException("请先登录买家账号");
        }

        @Override
        public String requireOperator() {
            return "manager:tester";
        }
    };

    private PricingFixture f;
    private PricedCatalog c;
    private FakeShell shell;
    private CatalogAdmin admin;
    private ListingWizard wizard;
    private long jp2gb;
    private long jp5gb;

    @BeforeEach
    void setUp() {
        f = PricingFixture.create("pricing_listing_wizard");
        c = PricedCatalog.seed(f);
        f.setFx("0.9");
        f.fxSync.run("op1");
        f.jdbc.execute("DROP TABLE IF EXISTS it_shell_sku");
        f.jdbc.execute("CREATE TABLE it_shell_sku (sku_id VARCHAR(32) PRIMARY KEY, goods_id VARCHAR(32), sn VARCHAR(64), spec VARCHAR(128), "
                + "price_fen BIGINT, goods_type VARCHAR(32), released TINYINT)");
        shell = new FakeShell();
        admin = new CatalogAdmin(f.client, f.tx, f.bindings, f.prices, shell, f.audit);
        wizard = new ListingWizard(f.client, f.tx, admin, f.prices, shell, f.settings, f.audit);
        long plan5gb = f.planGb("7 天 5GB", 5);
        jp2gb = admin.createOffering(new NewOffering(c.supplier, c.product, f.regionId("JP"), c.plan2gb, "BASE", "2GB-7D"), "op1");
        jp5gb = admin.createOffering(new NewOffering(c.supplier, c.product, f.regionId("JP"), plan5gb, "BASE", "5GB-7D"), "op1");
    }

    private NewListing esim(String key, boolean listNow, PlanChoice... plans) {
        return new NewListing(key, c.supplier, c.product, f.regionId("JP"), "ESIM", List.of(plans), "日本 eSIM", "C1,C2,C3", "扫码即装", "<p>说明</p>",
                List.of("https://img/1.png"), null, listNow);
    }

    @Test
    void oneSubmitBuildsShellGoodsSkusBindingsAndPricesAndLists() {
        ListingResult r = wizard.publish(esim("k1", true, new PlanChoice(jp2gb, 2990), new PlanChoice(jp5gb, 4990)), "op1");

        assertThat(r.skus()).hasSize(2).allSatisfy(s -> assertThat(s.listingState()).isEqualTo("LISTED"));
        assertThat(f.jdbc.queryForList("SELECT goods_id, spec, price_fen, goods_type, released FROM it_shell_sku ORDER BY price_fen"))
                .extracting(m -> List.of(m.get("goods_id"), m.get("spec"), m.get("goods_type"), ((Number) m.get("released")).intValue()))
                .containsExactly(List.of(r.goodsId(), "2GB", "VIRTUAL_GOODS", 1), List.of(r.goodsId(), "7 天 5GB", "VIRTUAL_GOODS", 1));
        ListedSku first = r.skus().stream().filter(s -> s.offeringId() == jp2gb).findFirst().orElseThrow();
        SkuBinding b = f.bindings.findById(first.skuBindingId()).orElseThrow();
        assertThat(b).extracting(SkuBinding::shellSkuId, SkuBinding::shellGoodsId, SkuBinding::supplierId, SkuBinding::cardProductId,
                SkuBinding::regionId, SkuBinding::form, SkuBinding::listingState)
                .containsExactly(first.shellSkuId(), r.goodsId(), c.supplier, c.product, f.regionId("JP"), "ESIM", ListingState.LISTED);
        assertThat(f.prices.active(b.id()).orElseThrow().priceFen()).as("售价走售价版本").isEqualTo(2990);
        assertThat(f.writer.lastPrice).as("H7 写回壳 SKU 价").containsEntry(first.shellSkuId(), 2990L);
        assertThat(f.count("SELECT COUNT(*) FROM lr_audit_log WHERE action = 'LISTING_PUBLISH' AND target_id = ?", r.goodsId())).isEqualTo(1);
    }

    @Test
    void withoutListingNowTheGoodsStaysDownAndBindingsStayDraft() {
        ListingResult r = wizard.publish(esim("k1", false, new PlanChoice(jp2gb, 2990)), "op1");

        assertThat(r.skus()).singleElement().extracting(ListedSku::listingState).isEqualTo("DRAFT");
        assertThat(f.count("SELECT COUNT(*) FROM it_shell_sku WHERE released = 0")).isEqualTo(1);
        assertThat(f.prices.active(r.skus().get(0).skuBindingId())).isPresent();
    }

    @Test
    void resubmittingTheSameRequestReturnsTheSameGoods() {
        NewListing n = esim("k1", true, new PlanChoice(jp2gb, 2990));

        ListingResult first = wizard.publish(n, "op1");
        ListingResult again = wizard.publish(n, "op1");

        assertThat(again).isEqualTo(first);
        assertThat(f.count("SELECT COUNT(DISTINCT goods_id) FROM it_shell_sku")).isEqualTo(1);
        assertThat(f.count("SELECT COUNT(*) FROM lr_sku_binding")).isEqualTo(1);
        assertThatThrownBy(() -> wizard.publish(esim("k2", true, new PlanChoice(jp2gb, 2990)), "op1")).isInstanceOf(UserFacingException.class)
                .hasMessage("「2GB」已有 eSIM 商品，请到旅行卡商品里管理");
    }

    @Test
    void aFailureAnywhereLeavesNoHalfBuiltGoods() {
        f.writer.failNext();
        assertThatThrownBy(() -> wizard.publish(esim("k1", true, new PlanChoice(jp2gb, 2990), new PlanChoice(jp5gb, 4990)), "op1"));
        assertNothingLeft();

        f.jdbc.update("UPDATE lr_supplier SET listing_enabled = 0 WHERE id = ?", c.supplier);
        assertThatThrownBy(() -> wizard.publish(esim("k1", true, new PlanChoice(jp2gb, 2990)), "op1")).hasMessage("该供应商未开放上架");
        assertNothingLeft();

        shell.landInReview = true;
        f.jdbc.update("UPDATE lr_supplier SET listing_enabled = 1 WHERE id = ?", c.supplier);
        assertThatThrownBy(() -> wizard.publish(esim("k1", true, new PlanChoice(jp2gb, 2990)), "op1"))
                .hasMessage("商品进入了审核：请先在商品设置里打开自营商品免审");
        assertNothingLeft();

        shell.landInReview = false;
        assertThat(wizard.publish(esim("k1", true, new PlanChoice(jp2gb, 2990)), "op1").skus()).as("回滚后同一请求键可重试").hasSize(1);
    }

    private void assertNothingLeft() {
        assertThat(f.count("SELECT COUNT(*) FROM it_shell_sku")).isZero();
        assertThat(f.count("SELECT COUNT(*) FROM lr_sku_binding")).isZero();
        assertThat(f.count("SELECT COUNT(*) FROM lr_sku_price_version")).isZero();
        assertThat(f.count("SELECT COUNT(*) FROM lr_listing_request")).isZero();
    }

    @Test
    void physicalCardsBecomeShippedGoodsAndTopUpsCannotShip() {
        ListingResult r = wizard.publish(new NewListing("k1", c.supplier, c.product, f.regionId("JP"), "PHYSICAL", List.of(new PlanChoice(jp2gb, 4590)),
                "日本实体卡", "C1", "插卡即用", "", List.of(), "FT-1", false), "op1");

        assertThat(f.jdbc.queryForObject("SELECT goods_type FROM it_shell_sku WHERE goods_id = ?", String.class, r.goodsId())).isEqualTo("PHYSICAL_GOODS");
        assertThat(f.bindings.findById(r.skus().get(0).skuBindingId()).orElseThrow().form()).isEqualTo("PHYSICAL");

        long topUp = f.client.sql("INSERT INTO lr_supplier_offering (supplier_id, card_product_id, region_id, plan_template_id, kind, upstream_package_code) "
                + "VALUES (?, ?, ?, ?, 'TOP_UP', 'TU-1')").params(c.supplier, c.product, f.regionId("JP"), c.plan2gb).update();
        long topUpId = f.jdbc.queryForObject("SELECT MAX(id) FROM lr_supplier_offering", Long.class);
        assertThat(topUp).isEqualTo(1);
        assertThatThrownBy(() -> wizard.publish(new NewListing("k2", c.supplier, c.product, f.regionId("JP"), "PHYSICAL",
                List.of(new PlanChoice(topUpId, 990)), "加包", "C1", "", "", List.of(), "FT-1", false), "op1")).hasMessage("加包不能绑实体卡形态");
        assertThatThrownBy(() -> wizard.publish(esim("k3", false, new PlanChoice(jp5gb, 4990), new PlanChoice(topUpId, 990)), "op1"))
                .hasMessage("首购套餐和加包请分开上架");
    }

    @Test
    void rejectsIncompleteOrMismatchedSubmissions() {
        assertThatThrownBy(() -> wizard.publish(esim(" ", true, new PlanChoice(jp2gb, 2990)), "op1")).hasMessage("请刷新页面后重新提交");
        assertThatThrownBy(() -> wizard.publish(esim("k1", true), "op1")).hasMessage("请至少选择一个套餐");
        assertThatThrownBy(() -> wizard.publish(esim("k1", true, new PlanChoice(jp2gb, 0)), "op1")).hasMessage("售价必须大于 0");
        assertThatThrownBy(() -> wizard.publish(esim("k1", true, new PlanChoice(jp2gb, 2990), new PlanChoice(jp2gb, 3990)), "op1"))
                .hasMessage("同一个套餐只能选一次");
        assertThatThrownBy(() -> wizard.publish(new NewListing("k1", c.supplier, c.product, f.regionId("JP"), "ESIM", List.of(new PlanChoice(jp2gb, 2990)),
                " ", "C1", "", "", List.of(), null, true), "op1")).hasMessage("请填写商品标题");
        assertThatThrownBy(() -> wizard.publish(new NewListing("k1", c.supplier, c.product, f.regionId("JP"), "ESIM", List.of(new PlanChoice(jp2gb, 2990)),
                "日本", " ", "", "", List.of(), null, true), "op1")).hasMessage("请选择商品分类");
        assertThatThrownBy(() -> wizard.publish(new NewListing("k1", c.supplier, c.product, f.regionId("CN"), "ESIM", List.of(new PlanChoice(jp2gb, 2990)),
                "中国", "C1", "", "", List.of(), null, true), "op1")).hasMessage("所选套餐不属于这个卡产品与使用区域，或已停用");
        long other = f.supplier("SUP_X");
        assertThatThrownBy(() -> wizard.publish(new NewListing("k1", other, c.product, f.regionId("JP"), "ESIM", List.of(new PlanChoice(jp2gb, 2990)),
                "日本", "C1", "", "", List.of(), null, true), "op1")).hasMessage("卡产品不属于该供应商");
        f.jdbc.update("UPDATE lr_supplier SET enabled = 0 WHERE id = ?", c.supplier);
        assertThatThrownBy(() -> wizard.publish(esim("k1", false, new PlanChoice(jp2gb, 2990)), "op1")).hasMessage("该供应商已停用");
        assertNothingLeft();
    }

    @Test
    void stepsOfferActiveRegionsAndThePlansMappedThere() {
        assertThat(wizard.regions(c.product)).extracting(RegionOption::code).contains("JP", "CN", "HK");
        assertThat(wizard.regions(c.product)).filteredOn(r -> r.code().equals("HK")).singleElement().extracting(RegionOption::kycRequired).isEqualTo(true);

        wizard.publish(esim("k1", false, new PlanChoice(jp2gb, 2990)), "op1");

        List<PlanOption> esimPlans = wizard.plans(c.product, f.regionId("JP"), "ESIM");
        assertThat(esimPlans).extracting(PlanOption::offeringId, PlanOption::planName, PlanOption::bound)
                .containsExactlyInAnyOrder(tuple(jp2gb, "2GB", true), tuple(jp5gb, "7 天 5GB", false));
        assertThat(wizard.plans(c.product, f.regionId("JP"), "PHYSICAL")).extracting(PlanOption::bound).containsOnly(false);
        assertThat(wizard.plans(c.product, f.regionId("CN"), "ESIM")).isEmpty();
    }

    @Test
    void httpShapeOfTheWizard() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new CatalogManagerController(OPERATOR, admin, wizard, f.settings))
                .setControllerAdvice(new LiroamApiExceptionHandler()).build();

        mvc.perform(get("/manager/liroam/catalog/settings"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.numberedSkuEnabled").value(false));
        mvc.perform(put("/manager/liroam/catalog/settings").contentType(MediaType.APPLICATION_JSON).content("{\"numberedSkuEnabled\":true}"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.numberedSkuEnabled").value(true));
        assertThat(f.settings.get(CatalogSettings.NUMBERED_SKU_ENABLED)).isTrue();
        mvc.perform(get("/manager/liroam/catalog/shell-skus"))
                .andExpect(jsonPath("$.success").value(true));

        mvc.perform(get("/manager/liroam/catalog/listing/options")).andExpect(jsonPath("$.result.selfStore.name").value("轻游自营"))
                .andExpect(jsonPath("$.result.suppliers[0].code").value("SUP_A"));
        mvc.perform(put("/manager/liroam/catalog/listing/self-store").contentType(MediaType.APPLICATION_JSON).content("{\"storeId\":\"S1\"}"))
                .andExpect(jsonPath("$.success").value(true));
        assertThat(f.settings.get(CatalogSettings.SELF_STORE_ID)).isEqualTo("S1");
        mvc.perform(put("/manager/liroam/catalog/listing/self-store").contentType(MediaType.APPLICATION_JSON).content("{\"storeId\":\"S9\"}"))
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.message").value("只能指定营业中的自营店"));
        mvc.perform(get("/manager/liroam/catalog/listing/regions").param("cardProductId", String.valueOf(c.product)))
                .andExpect(jsonPath("$.result[?(@.code == 'JP')].nameZh").value("日本"));
        mvc.perform(get("/manager/liroam/catalog/listing/plans").param("cardProductId", String.valueOf(c.product))
                .param("regionId", String.valueOf(f.regionId("JP"))).param("form", "ESIM")).andExpect(jsonPath("$.result", hasSize(2)));
        String body = """
                {"requestKey":"k1","supplierId":%d,"cardProductId":%d,"regionId":%d,"form":"ESIM","plans":[{"offeringId":%d,"priceFen":2990}],
                 "goodsName":"日本 eSIM","categoryPath":"C1","sellingPoint":"","intro":"","images":[],"freightTemplateId":null,"listNow":true}
                """.formatted(c.supplier, c.product, f.regionId("JP"), jp2gb);
        mvc.perform(post("/manager/liroam/catalog/listing").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.result.goodsId").isNotEmpty())
                .andExpect(jsonPath("$.result.skus[0].listingState").value("LISTED"));
        mvc.perform(post("/manager/liroam/catalog/listing").contentType(MediaType.APPLICATION_JSON).content(body.replace("\"k1\"", "\"k2\"")))
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.message").value("「2GB」已有 eSIM 商品，请到旅行卡商品里管理"));
    }

    @Test
    void publishesRegionGroupGoodsOverJavaAndHttp() throws Exception {
        long group = f.regionGroup("ASIA_DUO", "JP", "HK");
        long g2gb = admin.createOffering(new NewOffering(c.supplier, c.product, null, group, c.plan2gb, "BASE", "2GB-7D"), "op1");
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new CatalogManagerController(OPERATOR, admin, wizard))
                .setControllerAdvice(new LiroamApiExceptionHandler()).build();

        mvc.perform(get("/manager/liroam/catalog/listing/plans").param("cardProductId", String.valueOf(c.product))
                .param("regionGroupId", String.valueOf(group)).param("form", "ESIM")).andExpect(jsonPath("$.result", hasSize(1)));
        String body = """
                {"requestKey":"kg1","supplierId":%d,"cardProductId":%d,"regionGroupId":%d,"form":"ESIM","plans":[{"offeringId":%d,"priceFen":3990}],
                 "goodsName":"亚洲两地 eSIM","categoryPath":"C1","sellingPoint":"多国通用","intro":"","images":[],"freightTemplateId":null,"listNow":true}
                """.formatted(c.supplier, c.product, group, g2gb);
        mvc.perform(post("/manager/liroam/catalog/listing").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.result.skus[0].listingState").value("LISTED"));
        SkuBinding b = f.bindings.findById(wizard.publish(new NewListing("kg1", c.supplier, c.product, null, group, "ESIM",
                List.of(new PlanChoice(g2gb, 3990)), "亚洲两地 eSIM", "C1", "多国通用", "", List.of(), null, true), "op1")
                .skus().get(0).skuBindingId()).orElseThrow();
        assertThat(b.regionId()).isNull();
        assertThat(b.regionGroupId()).isEqualTo(group);
    }

    /** 壳的替身：发布与查 SKU 都落同库测试表，随向导事务一起提交或回滚。 */
    private final class FakeShell implements ShellGoodsPublisher, ShellSkuDirectory {

        private final AtomicInteger seq = new AtomicInteger();
        boolean landInReview;

        @Override
        public Published publish(GoodsListing listing) {
            String goodsId = "G" + seq.incrementAndGet();
            Map<String, String> ids = new LinkedHashMap<>();
            for (ListingSku s : listing.skus()) {
                String skuId = "K" + seq.incrementAndGet();
                f.jdbc.update("INSERT INTO it_shell_sku VALUES (?, ?, ?, ?, ?, ?, ?)", skuId, goodsId, s.code(), s.specValue(), s.priceFen(),
                        listing.physical() ? PHYSICAL_GOODS : VIRTUAL_GOODS, listing.release() ? 1 : 0);
                ids.put(s.code(), skuId);
            }
            if (landInReview) {
                throw new UserFacingException("商品进入了审核：请先在商品设置里打开自营商品免审");
            }
            return new Published(goodsId, ids);
        }

        @Override
        public Optional<ShellSku> find(String skuId) {
            return f.jdbc.queryForList("SELECT sku_id, goods_id, spec, goods_type FROM it_shell_sku WHERE sku_id = ?", skuId).stream().findFirst()
                    .map(m -> new ShellSku(skuId, (String) m.get("goods_id"), (String) m.get("spec"), (String) m.get("goods_type")));
        }

        @Override
        public Optional<StoreRef> selfStore() {
            return Optional.of(new StoreRef("S1", "轻游自营"));
        }

        @Override
        public List<StoreRef> selfOperatedStores() {
            return List.of(new StoreRef("S1", "轻游自营"));
        }

        @Override
        public List<FreightTemplateRef> freightTemplates() {
            return List.of();
        }
    }
}
