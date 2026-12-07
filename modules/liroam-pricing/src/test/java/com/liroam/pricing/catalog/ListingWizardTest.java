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
                .hasMessage("2GB 已有 eSIM 商品，请到旅行卡商品里管理");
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
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.message").value("2GB 已有 eSIM 商品，请到旅行卡商品里管理"));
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

    @Test
    void endToEndTariffToOnlineProfileAndPackageToMultiCountryMultiFormListingAndBuyerVisibility() throws Exception {
        // 准备 45407 基础卡产品与 45407_D 纯数据子卡产品（仅 45407 在资费表中有行）
        f.jdbc.update("UPDATE lr_card_product SET card_type_code = '45407', name = '45407' WHERE id = ?", c.product);
        f.jdbc.update("UPDATE lr_tariff_line SET resource_code = '45407' WHERE sheet_id = ? AND resource_code = 'R1'", c.sheet);
        f.jdbc.update("""
                INSERT INTO lr_card_product (supplier_id, home_location, card_type_code, name, cap_data, cap_voice, cap_sms, allowed_forms)
                VALUES (?, 'HK', '45407_D', '45407_D', 1, 0, 0, 'ESIM,PHYSICAL')
                """, c.supplier);
        long product45407D = f.cardProduct(c.supplier, "45407_D");

        // 准备带在线建 Profile 与建流量包能力的供应商适配器
        var stubPort = new com.liroam.supplier.spi.SupplierCatalogPort() {
            private final java.util.List<RemoteProfileOption> profiles = new java.util.ArrayList<>(java.util.List.of(
                    new RemoteProfileOption("svcCode", "501", "DataOnly(5G)", java.util.List.of("data"), java.util.List.of("45407_D"))));
            private final java.util.List<RemotePackage> packages = new java.util.ArrayList<>();

            @Override
            public CatalogCapabilities catalogCapabilities() {
                return new CatalogCapabilities(true, true, true, true, true, java.util.List.of("svcCode"));
            }

            @Override
            public com.liroam.supplier.spi.Outcome<java.util.List<RemotePackage>> listPackages() {
                return com.liroam.supplier.spi.Outcome.ok(java.util.List.copyOf(packages));
            }

            @Override
            public com.liroam.supplier.spi.Outcome<java.util.List<RemoteProfileOption>> listProfileOptions() {
                return com.liroam.supplier.spi.Outcome.ok(java.util.List.copyOf(profiles));
            }

            @Override
            public com.liroam.supplier.spi.Outcome<RemoteProfileOption> createProfileOption(CreateRemoteProfileCommand cmd) {
                var opt = new RemoteProfileOption("svcCode", "502", cmd.name(), cmd.resolvedServices(), java.util.List.of(cmd.resolvedPvrLbl()));
                profiles.add(opt);
                return com.liroam.supplier.spi.Outcome.ok(opt);
            }

            @Override
            public com.liroam.supplier.spi.Outcome<RemotePackage> createPackage(CreatePackageSpec spec) {
                var pkg = new RemotePackage("imgint-" + spec.codeSuffix(), spec.name(), spec.dataMb(), spec.validityDays(), spec.areaCodes());
                packages.add(pkg);
                return com.liroam.supplier.spi.Outcome.ok(pkg);
            }

            @Override
            public com.liroam.supplier.spi.Outcome<java.util.List<RemoteIdleCard>> listIdleCards() {
                return com.liroam.supplier.spi.Outcome.ok(java.util.List.of());
            }
        };
        var adapterWithCatalog = org.mockito.Mockito.mock(com.liroam.supplier.spi.SupplierAdapter.class);
        org.mockito.Mockito.when(adapterWithCatalog.catalog()).thenReturn(Optional.of(stubPort));
        String keyA = f.jdbc.queryForObject("SELECT adapter_key FROM lr_supplier WHERE id = ?", String.class, c.supplier);
        var registry = new com.liroam.catalog.SupplierAdapterRegistry(
                Map.of(keyA, adapterWithCatalog), java.util.Set.of(), true);
        var e2eAdmin = new CatalogAdmin(f.client, f.tx, f.bindings, f.prices, shell, f.audit,
                new com.liroam.catalog.SupplierDirectory(f.client), registry);
        var e2eWizard = new ListingWizard(f.client, f.tx, e2eAdmin, f.prices, shell, f.settings, f.audit);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new CatalogManagerController(OPERATOR, e2eAdmin, e2eWizard, f.settings))
                .setControllerAdvice(new LiroamApiExceptionHandler()).build();

        // 1. 45407_D 在上架向导中可查到继承自 45407 的全部激活国家
        assertThat(e2eWizard.regions(product45407D)).extracting(RegionOption::code).contains("JP", "HK", "CN");

        // 2. 在线新建 Service Profile (svcCode=502) 与带高级参数的多国流量包 (imgint-JPHK-7D-5G)
        mvc.perform(post("/manager/liroam/catalog/suppliers/SUP_A/upstream-profile-options")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name":"日港5G高速纯流量","pvrLbl":"45407_D","network4g":true,"network5g":true,"data":true,"voice":false,"sms":false,"areaCodes":["JP","HK"]}
                        """))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.code").value("502"));

        mvc.perform(post("/manager/liroam/catalog/suppliers/SUP_A/remote-packages")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"codeSuffix":"JPHK-7D-5G","name":"日港7天5GB","dataMb":5120,"validityDays":7,"regionCodes":["HK","JP"],
                         "dTrim":1,"quotaType":1,"fupEnabled":true,"fupSpeedKbps":256,"apnSetting":false,"cycleNum":1}
                        """))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.packageCode").value("imgint-JPHK-7D-5G"));

        // 3. 在套餐映射中自由多选 ["JP", "HK"] 创建套餐映射（顺序与建包时 ["HK", "JP"] 相反）
        long plan5gb = f.planGb("7 天 5GB", 5);
        long multiOfferingId = e2eAdmin.createOffering(new NewOffering(
                c.supplier, product45407D, null, null, plan5gb, "BASE", "imgint-JPHK-7D-5G", "502", null,
                java.util.List.of("JP", "HK")), "op1");

        // 4. 上架向导第 2 步可查到该卡产品已配好映射的区域组合（mappedScopes），且用乱序 ["HK", "JP"] + 多形态 ["ESIM", "PHYSICAL"] 查套餐也能命中！
        var mappedScopes = e2eWizard.mappedScopes(product45407D);
        assertThat(mappedScopes).isNotEmpty();
        assertThat(mappedScopes.getFirst().regionCodes()).containsExactlyInAnyOrder("HK", "JP");

        var matchedPlans = e2eWizard.plans(product45407D, null, null, java.util.List.of("HK", "JP"), null, java.util.List.of("ESIM", "PHYSICAL"));
        assertThat(matchedPlans).extracting(PlanOption::offeringId, PlanOption::bound)
                .containsExactly(tuple(multiOfferingId, false));

        // 5. 上架向导同时勾选 ["ESIM", "PHYSICAL"] 并立即上架（listNow=true）
        String publishJson = """
                {"requestKey":"e2e-multi-1","supplierId":%d,"cardProductId":%d,"regionCodes":["HK","JP"],
                 "forms":["ESIM","PHYSICAL"],"plans":[{"offeringId":%d,"priceFen":4990}],
                 "goodsName":"日港通用旅行卡","categoryPath":"C1","sellingPoint":"即买即用","intro":"支持eSIM与实体卡",
                 "images":[],"freightTemplateId":"FT-1","listNow":true}
                """.formatted(c.supplier, product45407D, multiOfferingId);
        mvc.perform(post("/manager/liroam/catalog/listing").contentType(MediaType.APPLICATION_JSON).content(publishJson))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.result.skus", hasSize(2)))
                .andExpect(jsonPath("$.result.skus[0].listingState").value("LISTED"))
                .andExpect(jsonPath("$.result.skus[1].listingState").value("LISTED"));

        // 校验生成的 2 条 SKU：各自独立 skuId、规格文案清晰区分 eSIM 与实体卡、ESIM 为 VIRTUAL_GOODS 而 PHYSICAL 为 PHYSICAL_GOODS
        var allSkus = e2eAdmin.skus().stream().filter(s -> s.cardProductName().equals("45407_D")).toList();
        assertThat(allSkus).hasSize(2);
        assertThat(allSkus).extracting(CatalogAdmin.SkuRow::form).containsExactlyInAnyOrder("ESIM", "PHYSICAL");
        for (var skuRow : allSkus) {
            String spec = f.jdbc.queryForObject("SELECT spec FROM it_shell_sku WHERE sku_id = ?", String.class, skuRow.shellSkuId());
            String gType = f.jdbc.queryForObject("SELECT goods_type FROM it_shell_sku WHERE sku_id = ?", String.class, skuRow.shellSkuId());
            if ("ESIM".equals(skuRow.form())) {
                assertThat(spec).contains("eSIM");
                assertThat(gType).isEqualTo(ShellSkuDirectory.VIRTUAL_GOODS);
            } else {
                assertThat(spec).contains("实体卡");
                assertThat(gType).isEqualTo(ShellSkuDirectory.PHYSICAL_GOODS);
            }
        }

        // 6. 买家端 Destinations 接口立刻能查到该多国多形态商品！且单独下架 PHYSICAL 不影响 ESIM，重新上架立刻恢复！
        ShellSkuShelf testShelf = skuIds -> {
            if (skuIds.isEmpty()) return Map.of();
            Map<String, ShellSkuShelf.ShelfSku> out = new LinkedHashMap<>();
            for (String id : skuIds) {
                var rows = f.jdbc.queryForList("SELECT sku_id, spec, price_fen, released FROM it_shell_sku WHERE sku_id = ?", id);
                if (!rows.isEmpty() && ((Number) rows.getFirst().get("released")).intValue() == 1) {
                    out.put(id, new ShellSkuShelf.ShelfSku(id, (String) rows.getFirst().get("spec"), ((Number) rows.getFirst().get("price_fen")).longValue()));
                }
            }
            return out;
        };
        var destinations = new com.liroam.pricing.destination.Destinations(
                f.client, f.settings, com.liroam.pricing.region.RegionDictionary.load(), f.describer, testShelf);
        Long groupId = f.jdbc.queryForObject("SELECT region_group_id FROM lr_supplier_offering WHERE id = ?", Long.class, multiOfferingId);
        String groupCode = f.jdbc.queryForObject("SELECT code FROM lr_region_group WHERE id = ?", String.class, groupId);
        var noFilter = new com.liroam.pricing.destination.Destinations.PlanFilter(null, null, null);

        assertThat(destinations.list(null)).extracting(com.liroam.pricing.destination.DestinationView::code)
                .contains(groupCode);
        var buyerPlans = destinations.plans(groupCode, noFilter);
        assertThat(buyerPlans.plans()).hasSize(2);
        assertThat(buyerPlans.plans()).extracting(com.liroam.pricing.destination.DestinationPlans.Plan::form)
                .containsExactlyInAnyOrder("ESIM", "PHYSICAL");

        // 单独下架 PHYSICAL SKU -> 买家端仍能看到 ESIM，看不到 PHYSICAL
        long physicalBindingId = allSkus.stream().filter(s -> "PHYSICAL".equals(s.form())).findFirst().orElseThrow().id();
        long esimBindingId = allSkus.stream().filter(s -> "ESIM".equals(s.form())).findFirst().orElseThrow().id();
        e2eAdmin.delist(physicalBindingId, "op1");
        assertThat(destinations.plans(groupCode, noFilter).plans())
                .extracting(com.liroam.pricing.destination.DestinationPlans.Plan::form)
                .containsExactly("ESIM");

        // 再下架 ESIM SKU -> 买家端目的地列表不再显示该无在售商品的目的地
        e2eAdmin.delist(esimBindingId, "op1");
        assertThat(destinations.list(null)).extracting(com.liroam.pricing.destination.DestinationView::code)
                .doesNotContain(groupCode);

        // 重新在后台点上架 ESIM SKU -> 壳 SKU 状态同步恢复为上架，买家端立刻能查到！
        e2eAdmin.list(esimBindingId, "op1");
        assertThat(destinations.list(null)).extracting(com.liroam.pricing.destination.DestinationView::code)
                .contains(groupCode);
        assertThat(destinations.plans(groupCode, noFilter).plans())
                .extracting(com.liroam.pricing.destination.DestinationPlans.Plan::form)
                .containsExactly("ESIM");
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
