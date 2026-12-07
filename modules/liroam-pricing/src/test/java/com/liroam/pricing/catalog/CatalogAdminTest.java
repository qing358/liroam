package com.liroam.pricing.catalog;

import static com.liroam.pricing.testing.TestRateSheet.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.liroam.catalog.SkuBinding;
import com.liroam.catalog.SkuBinding.KycGateMode;
import com.liroam.catalog.SkuBinding.ListingState;
import com.liroam.common.web.UserFacingException;
import com.liroam.pricing.catalog.CatalogAdmin.CardProductRow;
import com.liroam.pricing.catalog.CatalogAdmin.NewOffering;
import com.liroam.pricing.catalog.CatalogAdmin.NewPlanTemplate;
import com.liroam.pricing.catalog.CatalogAdmin.NewSku;
import com.liroam.pricing.catalog.CatalogAdmin.SkuRow;
import com.liroam.pricing.catalog.ShellSkuDirectory.ShellSku;
import com.liroam.pricing.testing.PricedCatalog;
import com.liroam.pricing.testing.PricingFixture;
import com.liroam.pricing.testing.TestRateSheet;

/**
 * 后台「旅行卡商品」：套餐模板 → 套餐映射（上游套餐码）→ SKU 绑定（草稿）→ 改闸 → 上架/下架。
 * 绑定从套餐映射带出供应商/卡产品/区域/套餐；形态须在卡产品允许形态内、与壳商品类型一致；闸默认取卡产品含号码与区域是否需实名。
 */
class CatalogAdminTest {

    private PricingFixture f;
    private PricedCatalog c;
    private CatalogAdmin admin;
    private final Map<String, ShellSku> shell = new HashMap<>();

    @BeforeEach
    void setUp() {
        f = PricingFixture.create("pricing_catalog_admin");
        c = PricedCatalog.seed(f);
        ShellSkuDirectory dir = new ShellSkuDirectory() {
            @Override
            public Optional<ShellSku> find(String skuId) {
                return Optional.ofNullable(shell.get(skuId));
            }

            @Override
            public java.util.List<ShellSkuOption> listRecent(int limit) {
                return shell.values().stream()
                        .map(s -> new ShellSkuOption(s.skuId(), s.goodsId(), s.goodsName(), "默认规格", s.goodsType(), 2990L))
                        .toList();
            }
        };
        admin = new CatalogAdmin(f.client, f.tx, f.bindings, f.prices, dir, f.audit);
        shell.put("G1-ESIM", new ShellSku("G1-ESIM", "G1", "日本卡", ShellSkuDirectory.VIRTUAL_GOODS));
        shell.put("G1-SIM", new ShellSku("G1-SIM", "G1", "日本卡", ShellSkuDirectory.PHYSICAL_GOODS));
        shell.put("G2-HK", new ShellSku("G2-HK", "G2", "香港卡", ShellSkuDirectory.VIRTUAL_GOODS));
    }

    private long voicePlan() {
        return admin.createPlanTemplate(new NewPlanTemplate("日本 30 天 3GB + 100 分钟 + 50 条", 3, 100, 50, 30), "op1");
    }

    private long offering(String region, long plan) {
        return admin.createOffering(new NewOffering(c.supplier, c.product, f.regionId(region), plan, "BASE", "3GB-30D-100MIN-50SMS"), "op1");
    }

    @Test
    void planTemplateStoresQuotaInDomainUnits() {
        long plan = voicePlan();

        Map<String, Object> row = f.jdbc.queryForMap("SELECT data_quota_bytes, voice_seconds, sms_count, validity_days FROM lr_plan_template WHERE id = ?", plan);
        assertThat(row).containsEntry("data_quota_bytes", 3L << 30).containsEntry("voice_seconds", 6000L).containsEntry("sms_count", 50)
                .containsEntry("validity_days", 30);
        assertThatThrownBy(() -> admin.createPlanTemplate(new NewPlanTemplate(" ", 1, null, null, 7), "op1")).hasMessage("请填写套餐名称");
        assertThatThrownBy(() -> admin.createPlanTemplate(new NewPlanTemplate("x", 1, null, null, 0), "op1")).hasMessage("有效天数须大于 0");
    }

    @Test
    void offeringMustUseAnActiveRegionOfTheSuppliersCardProduct() {
        long plan = voicePlan();
        long other = f.supplier("SUP_X");

        assertThat(offering("JP", plan)).isPositive();
        assertThatThrownBy(() -> admin.createOffering(new NewOffering(other, c.product, f.regionId("JP"), plan, "BASE", "P"), "op1"))
                .isInstanceOf(UserFacingException.class).hasMessage("卡产品不属于该供应商");
        f.jdbc.update("INSERT INTO lr_usage_region (code, name_zh, continent) VALUES ('ZZ', '测试', '亚洲')");
        assertThatThrownBy(() -> admin.createOffering(new NewOffering(c.supplier, c.product, f.regionId("ZZ"), plan, "BASE", "P"), "op1"))
                .hasMessage("该卡产品当前资费不覆盖这个使用区域");
        assertThatThrownBy(() -> admin.createOffering(new NewOffering(c.supplier, c.product, f.regionId("JP"), plan, "BASE", " "), "op1"))
                .hasMessage("请填写上游套餐码");
    }

    @Test
    void skuBindingTakesItsShapeFromTheOfferingAndDefaultsGates() {
        long jp = offering("JP", voicePlan());
        long hk = offering("HK", voicePlan());
        f.jdbc.update("UPDATE lr_card_product SET has_number = 1 WHERE id = ?", c.product);

        long esim = admin.createSku(new NewSku("G1-ESIM", jp, "ESIM", null, null), "op1");
        long hkSku = admin.createSku(new NewSku("G2-HK", hk, "ESIM", null, null), "op1");

        SkuBinding b = f.bindings.findById(esim).orElseThrow();
        assertThat(b).extracting(SkuBinding::shellGoodsId, SkuBinding::supplierId, SkuBinding::cardProductId, SkuBinding::regionId, SkuBinding::form,
                SkuBinding::listingState, SkuBinding::numberedGate, SkuBinding::kycGateMode)
                .containsExactly("G1", c.supplier, c.product, f.regionId("JP"), "ESIM", ListingState.DRAFT, true, KycGateMode.NONE);
        assertThat(f.bindings.findById(hkSku).orElseThrow().kycGateMode()).as("区域需实名 → 默认提示").isEqualTo(KycGateMode.PROMPT);
        assertThat(f.count("SELECT COUNT(*) FROM lr_audit_log WHERE action = 'SKU_BINDING_CREATE'")).isEqualTo(2);
    }

    @Test
    void skuBindingRejectsWrongShellGoodsFormsAndDuplicates() {
        long jp = offering("JP", voicePlan());

        assertThatThrownBy(() -> admin.createSku(new NewSku("NOPE", jp, "ESIM", null, null), "op1")).hasMessage("壳商品 SKU 不存在");
        assertThatThrownBy(() -> admin.createSku(new NewSku("G1-SIM", jp, "ESIM", null, null), "op1"))
                .hasMessage("eSIM / 软卡须绑虚拟商品；实体卡须绑实物商品");
        assertThatThrownBy(() -> admin.createSku(new NewSku("G1-ESIM", jp, "SOFT", null, null), "op1")).hasMessage("该卡产品不支持这种卡形态");
        assertThat(admin.createSku(new NewSku("G1-SIM", jp, "PHYSICAL", null, null), "op1")).isPositive();
        admin.createSku(new NewSku("G1-ESIM", jp, "ESIM", null, null), "op1");
        assertThatThrownBy(() -> admin.createSku(new NewSku("G1-ESIM", jp, "ESIM", null, null), "op1")).hasMessage("这个壳 SKU 已绑定旅行卡");
    }

    @Test
    void listingNeedsActivePriceAndListableSupplierThenLocks() {
        long sku = admin.createSku(new NewSku("G1-ESIM", offering("JP", voicePlan()), "ESIM", null, null), "op1");

        assertThatThrownBy(() -> admin.list(sku, "op1")).hasMessage("请先设置售价");
        f.setFx("0.9");
        f.fxSync.run("op1");
        f.prices.activateManual(sku, 3900, "op1");
        f.jdbc.update("UPDATE lr_supplier SET listing_enabled = 0 WHERE id = ?", c.supplier);
        assertThatThrownBy(() -> admin.list(sku, "op1")).hasMessage("该供应商未开放上架");
        f.jdbc.update("UPDATE lr_supplier SET listing_enabled = 1 WHERE id = ?", c.supplier);

        admin.updateGates(sku, KycGateMode.BLOCK_DELIVERY, false, "op1");
        admin.list(sku, "op1");

        SkuRow row = admin.skus().stream().filter(r -> r.id() == sku).findFirst().orElseThrow();
        assertThat(row).extracting(SkuRow::listingState, SkuRow::kycGateMode, SkuRow::priceFen, SkuRow::locked, SkuRow::planName)
                .containsExactly("LISTED", "BLOCK_DELIVERY", 3900L, true, "日本 30 天 3GB + 100 分钟 + 50 条");
        assertThatThrownBy(() -> admin.delete(sku, "op1")).hasMessage("只能删除从未上架的草稿");
        admin.delist(sku, "op1");
        assertThat(f.bindings.findById(sku).orElseThrow().listingState()).isEqualTo(ListingState.DELISTED);
        admin.list(sku, "op1");
        assertThat(f.bindings.findById(sku).orElseThrow().listingState()).isEqualTo(ListingState.LISTED);
    }

    private void activateSheetWithSoftFee() {
        byte[] xlsx = new TestRateSheet().data("R1", true,
                row("亚洲", "日本", "KDDI", "10", "-"),
                row("亚洲", "中国", "CMCC", "6", "不支持纯软卡文件 (ii)"),
                row("亚洲", "香港", "CSL", "5", "实名认证"))
                .cardFee("eSIM", "2").cardFee("实体卡", "1").cardFee("纯软件卡Profile", "0.5")
                .notes("(i) 实名认证:\nR1在香港使用前须实名。\n\n(ii) NO Soft-Profile:\n不支持软配置文件")
                .build();
        f.tariffs.activate(f.tariffs.importXlsx(c.supplier, "soft.xlsx", new ByteArrayInputStream(xlsx), "manager:ops"), "manager:ops");
    }

    private CardProductRow product() {
        return admin.cardProducts().stream().filter(p -> p.id() == c.product).findFirst().orElseThrow();
    }

    @Test
    void softFormIsOpenedByOpsOnlyWithSoftCardFeeAndNotInRegionsMarkedUnsupported() {
        assertThat(product()).extracting(CardProductRow::allowedForms, CardProductRow::softFeeAvailable).containsExactly("ESIM,PHYSICAL", false);
        assertThatThrownBy(() -> admin.setSoftEnabled(c.product, true, "op1")).hasMessage("当前资费表没有纯软件卡 Profile 卡费，不能开卖软卡");

        activateSheetWithSoftFee();
        assertThat(product()).extracting(CardProductRow::allowedForms, CardProductRow::softFeeAvailable).as("有软卡卡费也不自动开卖")
                .containsExactly("ESIM,PHYSICAL", true);
        long jp = offering("JP", voicePlan());
        assertThatThrownBy(() -> admin.createSku(new NewSku("G1-ESIM", jp, "SOFT", null, null), "op1")).hasMessage("该卡产品不支持这种卡形态");

        admin.setSoftEnabled(c.product, true, "op1");
        assertThat(product().allowedForms()).isEqualTo("ESIM,PHYSICAL,SOFT");
        assertThat(f.count("SELECT COUNT(*) FROM lr_audit_log WHERE action = 'CARD_PRODUCT_UPDATE' AND after_json LIKE '%soft%'")).isEqualTo(1);

        assertThatThrownBy(() -> admin.createSku(new NewSku("G1-ESIM", offering("CN", voicePlan()), "SOFT", null, null), "op1"))
                .hasMessage("中国 不支持纯软卡（资费表注明），请改用 eSIM 或实体卡");
        long soft = admin.createSku(new NewSku("G1-ESIM", jp, "SOFT", null, null), "op1");
        f.setFx("0.9");
        f.fxSync.run("op1");
        assertThat(f.costs.quote(soft).breakdownJson()).as("软卡按纯软件卡卡费计成本").contains("纯软件卡Profile");
        f.prices.activateManual(soft, 3900, "op1");
        admin.list(soft, "op1");

        assertThatThrownBy(() -> admin.setSoftEnabled(c.product, false, "op1")).hasMessage("该卡产品还有在售的软卡商品，请先下架");
        admin.delist(soft, "op1");
        admin.setSoftEnabled(c.product, false, "op1");
        assertThat(product().allowedForms()).isEqualTo("ESIM,PHYSICAL");
        assertThatThrownBy(() -> admin.list(soft, "op1")).hasMessage("该卡产品已不支持这种卡形态，不能上架");
    }

    @Test
    void draftCanBeDeleted() {
        long sku = admin.createSku(new NewSku("G1-ESIM", offering("JP", voicePlan()), "ESIM", KycGateMode.NONE, false), "op1");

        admin.delete(sku, "op1");

        assertThat(f.bindings.findById(sku)).isEmpty();
    }

    @Test
    void regionGroupOfferingAndSkuValidateAllMembersAndDeriveGates() {
        long plan = voicePlan();
        long validGroup = f.regionGroup("JP_HK", "JP", "HK");
        f.jdbc.update("INSERT INTO lr_usage_region (code, name_zh, continent) VALUES ('ZZ', '测试国', '亚洲')");
        long uncoveredGroup = f.regionGroup("JP_ZZ", "JP", "ZZ");

        assertThatThrownBy(() -> admin.createOffering(new NewOffering(c.supplier, c.product, null, null, plan, "BASE", "P1"), "op1"))
                .isInstanceOf(UserFacingException.class).hasMessage("使用区域与区域组须二选一");
        assertThatThrownBy(() -> admin.createOffering(new NewOffering(c.supplier, c.product, f.regionId("JP"), validGroup, plan, "BASE", "P1"), "op1"))
                .isInstanceOf(UserFacingException.class).hasMessage("使用区域与区域组须二选一");
        assertThatThrownBy(() -> admin.createOffering(new NewOffering(c.supplier, c.product, null, uncoveredGroup, plan, "BASE", "P1"), "op1"))
                .isInstanceOf(UserFacingException.class).hasMessage("该卡产品当前资费不覆盖区域组内的全部国家/地区");

        long groupOffering = admin.createOffering(new NewOffering(c.supplier, c.product, null, validGroup, plan, "BASE", "3GB-30D-GROUP"), "op1");
        assertThat(admin.offerings()).filteredOn(o -> o.id() == groupOffering).singleElement().satisfies(o -> {
            assertThat(o.regionId()).isNull();
            assertThat(o.regionGroupId()).isEqualTo(validGroup);
            assertThat(o.regionName()).isEqualTo("JP_HK");
        });

        shell.put("G3-GROUP", new ShellSku("G3-GROUP", "G3", "亚太双地卡", ShellSkuDirectory.VIRTUAL_GOODS));
        long groupSku = admin.createSku(new NewSku("G3-GROUP", groupOffering, "ESIM", null, null), "op1");
        SkuBinding bound = f.bindings.findById(groupSku).orElseThrow();
        assertThat(bound.regionId()).isNull();
        assertThat(bound.regionGroupId()).isEqualTo(validGroup);
        assertThat(bound.kycGateMode()).as("组内含香港需实名，默认提示").isEqualTo(KycGateMode.PROMPT);
    }

    @Test
    void offeringPersistsAndReturnsOptionalUpstreamPayloadForServiceProfile() {
        long plan = voicePlan();
        long withSvc = admin.createOffering(new NewOffering(c.supplier, c.product, f.regionId("JP"), null, plan, "BASE",
                "JP-VOICE-PACK", Map.of("svcCode", "501", "mode", "1", "blankIgnored", "  ")), "op1");
        long withoutSvc = admin.createOffering(new NewOffering(c.supplier, c.product, f.regionId("HK"), null, plan, "TOP_UP",
                "HK-TOPUP-PACK", Map.of("svcCode", " ")), "op1");

        assertThat(admin.offerings()).filteredOn(o -> o.id() == withSvc).singleElement().satisfies(o -> {
            assertThat(o.upstreamPackageCode()).isEqualTo("JP-VOICE-PACK");
            assertThat(o.upstreamPayload()).isEqualTo(Map.of("svcCode", "501", "mode", "1"));
        });
        assertThat(admin.offerings()).filteredOn(o -> o.id() == withoutSvc).singleElement().satisfies(o -> {
            assertThat(o.upstreamPayload()).isEmpty();
        });
        assertThat(f.jdbc.queryForObject("SELECT upstream_payload_json FROM lr_supplier_offering WHERE id = ?", String.class, withoutSvc))
                .isNull();
    }

    @Test
    void supplierCatalogPortIsolatesBySupplierAndCreatesRemotePackage() {
        long supB = f.supplier("SUP_B");
        var createdHolder = new java.util.concurrent.atomic.AtomicReference<com.liroam.supplier.spi.SupplierCatalogPort.CreatePackageSpec>();
        var stubPort = new com.liroam.supplier.spi.SupplierCatalogPort() {
            @Override
            public CatalogCapabilities catalogCapabilities() {
                return new CatalogCapabilities(true, true, true, true, java.util.List.of("svcCode"));
            }

            @Override
            public com.liroam.supplier.spi.Outcome<java.util.List<RemotePackage>> listPackages() {
                return com.liroam.supplier.spi.Outcome.ok(java.util.List.of(
                        new RemotePackage("imgint-HK-1D-100M", "香港1天100M", 100, 1, java.util.List.of("HK"))));
            }

            @Override
            public com.liroam.supplier.spi.Outcome<java.util.List<RemoteProfileOption>> listProfileOptions() {
                return com.liroam.supplier.spi.Outcome.ok(java.util.List.of(
                        new RemoteProfileOption("svcCode", "501", "DataOnly(5G)", java.util.List.of("data"), java.util.List.of("45407_D"))));
            }

            @Override
            public com.liroam.supplier.spi.Outcome<RemotePackage> createPackage(CreatePackageSpec spec) {
                createdHolder.set(spec);
                return com.liroam.supplier.spi.Outcome.ok(new RemotePackage(
                        "imgint-" + spec.codeSuffix(), spec.name(), spec.dataMb(), spec.validityDays(), spec.areaCodes()));
            }

            @Override
            public com.liroam.supplier.spi.Outcome<java.util.List<RemoteIdleCard>> listIdleCards() {
                return com.liroam.supplier.spi.Outcome.ok(java.util.List.of());
            }
        };
        var adapterWithCatalog = org.mockito.Mockito.mock(com.liroam.supplier.spi.SupplierAdapter.class);
        org.mockito.Mockito.when(adapterWithCatalog.catalog()).thenReturn(Optional.of(stubPort));
        var adapterWithoutCatalog = org.mockito.Mockito.mock(com.liroam.supplier.spi.SupplierAdapter.class);
        org.mockito.Mockito.when(adapterWithoutCatalog.catalog()).thenReturn(Optional.empty());

        String keyA = f.jdbc.queryForObject("SELECT adapter_key FROM lr_supplier WHERE id = ?", String.class, c.supplier);
        String keyB = f.jdbc.queryForObject("SELECT adapter_key FROM lr_supplier WHERE id = ?", String.class, supB);
        var registry = new com.liroam.catalog.SupplierAdapterRegistry(
                Map.of(keyA, adapterWithCatalog, keyB, adapterWithoutCatalog), java.util.Set.of(), true);
        var adminWithAdapters = new CatalogAdmin(f.client, f.tx, f.bindings, f.prices,
                id -> Optional.ofNullable(shell.get(id)), f.audit, new com.liroam.catalog.SupplierDirectory(f.client), registry);

        // SUP_A supports remote catalog & package creation
        assertThat(adminWithAdapters.upstreamCapabilities(c.supplier).canListPackages()).isTrue();
        assertThat(adminWithAdapters.upstreamCapabilities(c.supplier).canCreatePackage()).isTrue();
        assertThat(adminWithAdapters.remotePackages(c.supplier)).singleElement()
                .extracting(com.liroam.supplier.spi.SupplierCatalogPort.RemotePackage::packageCode).isEqualTo("imgint-HK-1D-100M");
        assertThat(adminWithAdapters.remoteProfileOptions(c.supplier)).singleElement()
                .extracting(com.liroam.supplier.spi.SupplierCatalogPort.RemoteProfileOption::code).isEqualTo("501");

        long group = f.regionGroup("JP_HK_G", "JP", "HK");
        var created = adminWithAdapters.createRemotePackage(c.supplier,
                new CatalogAdmin.CreateRemotePackageRequest("JPHK-7D-3G", "日港7天3GB", 3072, 7, null, group, null), "op1");
        assertThat(created.packageCode()).isEqualTo("imgint-JPHK-7D-3G");
        assertThat(createdHolder.get().areaCodes()).containsExactlyInAnyOrder("JP", "HK");
        assertThat(f.count("SELECT COUNT(*) FROM lr_audit_log WHERE action = 'UPSTREAM_PACKAGE_CREATE'")).isEqualTo(1);

        // SUP_B does not support remote catalog -> gracefully returns false / empty / friendly error
        assertThat(adminWithAdapters.upstreamCapabilities(supB).canListPackages()).isFalse();
        assertThat(adminWithAdapters.upstreamCapabilities(supB).canCreatePackage()).isFalse();
        assertThat(adminWithAdapters.remotePackages(supB)).isEmpty();
        assertThat(adminWithAdapters.remoteProfileOptions(supB)).isEmpty();
        assertThatThrownBy(() -> adminWithAdapters.createRemotePackage(supB,
                new CatalogAdmin.CreateRemotePackageRequest("X-1D-1G", "测试", 1024, 1, f.regionId("JP"), null, null), "op1"))
                .isInstanceOf(UserFacingException.class)
                .hasMessage("该供应商不支持在后台直建上游流量包");
    }

    @Test
    void unboundShellSkusExcludesAlreadyBoundOnes() {
        long jp = offering("JP", voicePlan());
        admin.createSku(new NewSku("G1-ESIM", jp, "ESIM", null, null), "op1");

        assertThat(admin.unboundShellSkus())
                .extracting(ShellSkuDirectory.ShellSkuOption::skuId)
                .containsExactlyInAnyOrder("G1-SIM", "G2-HK");
    }

    @Test
    void createPlanTemplateUnescapesHtmlEntityPlusSign() {
        long id = admin.createPlanTemplate(new NewPlanTemplate("7 天 5GB &#43; 100 分钟 &#43; 50 条", 5, 100, 50, 7), "op1");

        assertThat(admin.planTemplates())
                .filteredOn(t -> t.id() == id)
                .singleElement()
                .extracting(CatalogAdmin.PlanTemplateRow::name)
                .isEqualTo("7 天 5GB + 100 分钟 + 50 条");
    }

    @Test
    void createsRemoteProfileOptionOnlineAndPassesAdvancedPackageParams() {
        var createdProfileHolder = new java.util.concurrent.atomic.AtomicReference<com.liroam.supplier.spi.SupplierCatalogPort.CreateRemoteProfileCommand>();
        var createdPkgHolder = new java.util.concurrent.atomic.AtomicReference<com.liroam.supplier.spi.SupplierCatalogPort.CreatePackageSpec>();
        var stubPort = new com.liroam.supplier.spi.SupplierCatalogPort() {
            @Override
            public CatalogCapabilities catalogCapabilities() {
                return new CatalogCapabilities(true, true, true, true, true, java.util.List.of("svcCode"));
            }

            @Override
            public com.liroam.supplier.spi.Outcome<java.util.List<RemotePackage>> listPackages() {
                return com.liroam.supplier.spi.Outcome.ok(java.util.List.of());
            }

            @Override
            public com.liroam.supplier.spi.Outcome<java.util.List<RemoteProfileOption>> listProfileOptions() {
                return com.liroam.supplier.spi.Outcome.ok(java.util.List.of());
            }

            @Override
            public com.liroam.supplier.spi.Outcome<RemoteProfileOption> createProfileOption(CreateRemoteProfileCommand cmd) {
                createdProfileHolder.set(cmd);
                return com.liroam.supplier.spi.Outcome.ok(new RemoteProfileOption(
                        "svcCode", "502", cmd.name(), cmd.resolvedServices(), java.util.List.of(cmd.resolvedPvrLbl())));
            }

            @Override
            public com.liroam.supplier.spi.Outcome<RemotePackage> createPackage(CreatePackageSpec spec) {
                createdPkgHolder.set(spec);
                return com.liroam.supplier.spi.Outcome.ok(new RemotePackage(
                        "imgint-" + spec.codeSuffix(), spec.name(), spec.dataMb(), spec.validityDays(), spec.areaCodes()));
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
        var adminWithAdapters = new CatalogAdmin(f.client, f.tx, f.bindings, f.prices,
                id -> Optional.ofNullable(shell.get(id)), f.audit, new com.liroam.catalog.SupplierDirectory(f.client), registry);

        // 支持按供应商 code 解析
        assertThat(adminWithAdapters.resolveSupplierId("SUP_A")).isEqualTo(c.supplier);
        assertThat(adminWithAdapters.resolveSupplierId(String.valueOf(c.supplier))).isEqualTo(c.supplier);

        var profile = adminWithAdapters.createRemoteProfileOption(c.supplier,
                new CatalogAdmin.CreateRemoteProfileRequest("全功能5G", "45407", true, true, true, true, true, java.util.List.of("JP", "HK")), "op1");
        assertThat(profile.code()).isEqualTo("502");
        assertThat(profile.services()).containsExactlyInAnyOrder("data", "voice", "sms");
        assertThat(createdProfileHolder.get().resolvedNetworks()).containsExactly("4G", "5G");
        assertThat(f.count("SELECT COUNT(*) FROM lr_audit_log WHERE action = 'UPSTREAM_PROFILE_CREATE'")).isEqualTo(1);

        var pkg = adminWithAdapters.createRemotePackage(c.supplier,
                new CatalogAdmin.CreateRemotePackageRequest("JPHK-5D-1G", "日港5天按日包", 1024, 5, null, null, null,
                        java.util.List.of(" hk ", "jp", "JP"), 0, 2, true, 256, true, 5), "op1");
        assertThat(pkg.packageCode()).isEqualTo("imgint-JPHK-5D-1G");
        assertThat(createdPkgHolder.get().areaCodes()).containsExactlyInAnyOrder("HK", "JP");
        assertThat(createdPkgHolder.get().effectiveDTrim()).isEqualTo(0);
        assertThat(createdPkgHolder.get().effectiveQuotaType()).isEqualTo(2);
        assertThat(createdPkgHolder.get().effectiveFupEnabled()).isTrue();
        assertThat(createdPkgHolder.get().effectiveFupSpeedKbps()).isEqualTo(256);
        assertThat(createdPkgHolder.get().effectiveApnSetting()).isTrue();
        assertThat(createdPkgHolder.get().effectiveCycleNum()).isEqualTo(5);
    }

    @Test
    void freeMultiCountrySelectionNormalizesSetReusesRegionGroupAndRejectsUncoveredCountries() {
        long planA = admin.createPlanTemplate(new NewPlanTemplate("亚洲3天2GB", 2, null, null, 3), "op1");
        long planB = admin.createPlanTemplate(new NewPlanTemplate("亚洲5天5GB", 5, null, null, 5), "op1");

        // 第一次传 [" hk ", "jp", "CN", "jp"]（乱序、大小写混杂、含重复与空格）
        long off1 = admin.createOffering(new NewOffering(
                c.supplier, c.product, null, null, planA, "BASE", "PKG-ASIA-3D", "501", null,
                java.util.List.of(" hk ", "jp", "CN", "jp")), "op1");

        // 第二次传 ["CN", "HK", "JP"]（不同顺序的同一国家集合）-> 必须命中同一个 lr_region_group！
        long off2 = admin.createOffering(new NewOffering(
                c.supplier, c.product, null, null, planB, "BASE", "PKG-ASIA-5D", "501", null,
                java.util.List.of("CN", "HK", "JP")), "op1");

        Long groupId1 = f.jdbc.queryForObject("SELECT region_group_id FROM lr_supplier_offering WHERE id = ?", Long.class, off1);
        Long groupId2 = f.jdbc.queryForObject("SELECT region_group_id FROM lr_supplier_offering WHERE id = ?", Long.class, off2);
        assertThat(groupId1).isNotNull().isEqualTo(groupId2);

        String groupCode = f.jdbc.queryForObject("SELECT code FROM lr_region_group WHERE id = ?", String.class, groupId1);
        String groupName = f.jdbc.queryForObject("SELECT name_zh FROM lr_region_group WHERE id = ?", String.class, groupId1);
        assertThat(groupCode).startsWith("GRP_");
        assertThat(groupName).contains("中国", "香港", "日本");

        // 传入当前卡产品资费表未覆盖的国家（如 US / SG）时，报错明确指出具体哪些国家不在资费表内
        assertThatThrownBy(() -> admin.createOffering(new NewOffering(
                c.supplier, c.product, null, null, planA, "BASE", "PKG-INVALID", "501", null,
                java.util.List.of("JP", "US")), "op1"))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("US");
    }

    @Test
    void subCardProduct45407DAutomaticallyInheritsTariffCoverageAndCostFromBase45407() {
        // 将基础卡产品设为 45407，并模拟空卡同步入池自动创建的同号段纯流量子卡产品 45407_D（资费表 Excel 里只有 45407，没有 45407_D 行）
        f.jdbc.update("UPDATE lr_card_product SET card_type_code = '45407', name = '45407' WHERE id = ?", c.product);
        f.jdbc.update("UPDATE lr_tariff_line SET resource_code = '45407' WHERE sheet_id = ? AND resource_code = 'R1'", c.sheet);
        f.jdbc.update("""
                INSERT INTO lr_card_product (supplier_id, home_location, card_type_code, name, cap_data, cap_voice, cap_sms, allowed_forms)
                VALUES (?, 'HK', '45407_D', '45407_D', 1, 0, 0, 'ESIM,PHYSICAL')
                """, c.supplier);
        long product45407D = f.cardProduct(c.supplier, "45407_D");

        // 1. 查询 45407_D 可用国家：自动继承基础号段 45407 的激活国家与单价
        var regions = f.tariffs.cardProductRegions(product45407D);
        assertThat(regions).extracting(com.liroam.pricing.tariff.CardProductRegionRow::code)
                .contains("JP", "HK", "CN");

        // 2. 用 45407_D 创建单国与多国套餐映射：100% 通过资费覆盖校验
        long plan = admin.createPlanTemplate(new NewPlanTemplate("日港3天2GB", 2, null, null, 3), "op1");
        long offMulti = admin.createOffering(new NewOffering(
                c.supplier, product45407D, null, null, plan, "BASE", "imgint-JPHK-3D-2G", "501", null,
                java.util.List.of("JP", "HK")), "op1");

        // 3. 用 45407_D 绑定 SKU 并定售价：CostCalculator 自动复用 45407 资费算出非零成本，UsageRegionDescriber 自动生成区域与运营商说明
        f.setFx("0.9");
        f.fxSync.run("op1");
        shell.put("G-45407D-ESIM", new ShellSku("G-45407D-ESIM", "G-45407D", "日港3天2GB", ShellSkuDirectory.VIRTUAL_GOODS));
        long bindingId = admin.createSku(new NewSku("G-45407D-ESIM", offMulti, "ESIM", null, null), "op1");
        var priceVer = f.prices.activateManual(bindingId, 3990L, "op1");
        assertThat(priceVer.costVersionId()).isGreaterThan(0L);
        assertThat(f.costs.quote(bindingId).costCnyFen()).isGreaterThan(0L);

        var desc = f.describer.describe(bindingId);
        assertThat(desc.fullText()).contains("日本", "香港");
    }
}
