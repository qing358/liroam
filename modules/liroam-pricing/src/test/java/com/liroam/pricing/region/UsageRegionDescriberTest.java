package com.liroam.pricing.region;

import static com.liroam.pricing.testing.TestRateSheet.row;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.liroam.pricing.testing.PricingFixture;
import com.liroam.pricing.testing.TestRateSheet;

/** 详情页使用区域说明（§7.6、§15 V2）：全部来自资费数据，单区域与区域组同一生成器。 */
class UsageRegionDescriberTest {

    private static PricingFixture f;
    private static long cn;
    private static long jp;
    private static long hk;
    private static long group;

    @BeforeAll
    static void seed() {
        f = PricingFixture.create("pricing_describer");
        long supplier = f.supplier("SUP_A");
        f.jdbc.update("UPDATE lr_supplier SET name = 'Quadcell' WHERE id = ?", supplier);
        long sheet = f.tariffs.importXlsx(supplier, "sample.xlsx", new ByteArrayInputStream(PricingFixture.sampleSheet()), "manager:ops");
        f.tariffs.activate(sheet, "manager:ops");
        long product = f.cardProduct(supplier, "45412_C");
        long plan = f.planGb("3GB", 3);
        cn = f.sku("CN-1", supplier, product, "CN", "ESIM", plan);
        jp = f.sku("JP-1", supplier, product, "JP", "ESIM", plan);
        hk = f.sku("HK-1", supplier, product, "HK", "ESIM", plan);
        group = f.groupSku("JPHK-1", supplier, product, f.regionGroup("JP_HK", "JP", "HK"), "ESIM", plan);
    }

    @Test
    void v2_sameProductDifferentRegionsGetDifferentTextsFromTariffData() {
        UsageRegionView china = f.describer.describe(cn);
        UsageRegionView japan = f.describer.describe(jp);

        assertThat(china.fullText()).isNotEqualTo(japan.fullText());
        assertThat(china.regions()).singleElement().satisfies(r -> {
            assertThat(r.code()).isEqualTo("CN");
            assertThat(r.name()).isEqualTo("中国");
            assertThat(r.continent()).isEqualTo("亚洲");
            assertThat(r.kycRequired()).isFalse();
            assertThat(r.note()).contains("72小时");
        });
        assertThat(china.fullText()).contains("中国").contains("72小时");
        assertThat(japan.fullText()).contains("日本").doesNotContain("72小时");
        assertThat(china.headline()).contains("中国");
        // 产品级注意事项（禁用于物联网）两边都有
        assertThat(china.fullText()).contains("物联网");
        assertThat(japan.fullText()).contains("物联网");
    }

    @Test
    void buyerVisibleTextsCarryNeitherSupplierResourceCodesNorSupplierName() {
        for (long sku : new long[] {cn, jp, hk, group}) {
            UsageRegionView view = f.describer.describe(sku);
            List<String> shown = new ArrayList<>(List.of(view.headline(), view.fullText()));
            view.regions().forEach(r -> shown.add(String.valueOf(r.note())));
            assertThat(shown).allSatisfy(text -> assertThat(text).doesNotContain("45412").doesNotContain("45400").doesNotContain("Quadcell"));
        }
        UsageRegionView china = f.describer.describe(cn);
        assertThat(china.fullText()).contains("72小时").contains("本卡").contains("物联网");
        assertThat(f.describer.describe(hk).fullText()).contains("身份ID注册");
    }

    @Test
    void scrubCollapsesCodeListsAndRewritesSupplierName() {
        List<String> codes = List.of("45412_C", "45412_H", "45407");
        List<String> suppliers = List.of("Quadcell");

        assertThat(UsageRegionDescriber.scrub("(iv) 45412_C / 45412_H 禁止用于物联网场景", codes, suppliers)).isEqualTo("(iv) 本卡 禁止用于物联网场景");
        assertThat(UsageRegionDescriber.scrub("45412_C或45412_H资源不得用于物联网", codes, suppliers)).isEqualTo("本卡资源不得用于物联网");
        assertThat(UsageRegionDescriber.scrub("从Quadcell订购的45412_C实体SIM卡", codes, suppliers)).isEqualTo("从本站订购的本卡实体SIM卡");
        assertThat(UsageRegionDescriber.scrub("须满72小时；号码 1454077 不动", codes, suppliers)).as("只换完整的码").isEqualTo("须满72小时；号码 1454077 不动");
        assertThat(UsageRegionDescriber.scrub(null, codes, suppliers)).isNull();
        assertThat(UsageRegionDescriber.scrub("无码文本", List.of(), List.of())).isEqualTo("无码文本");
    }

    @Test
    void chineseNamedSupplierStillScrubsKnownUpstreamVendorTerms() {
        PricingFixture g = PricingFixture.create("pricing_describer_cn_supplier");
        long supplier = g.supplier("SUP_CN");
        g.jdbc.update("UPDATE lr_supplier SET name = '演示池卡供应商' WHERE id = ?", supplier);
        long sheet = g.tariffs.importXlsx(supplier, "sample.xlsx", new ByteArrayInputStream(PricingFixture.sampleSheet()), "manager:ops");
        g.tariffs.activate(sheet, "manager:ops");
        long product = g.cardProduct(supplier, "45412_C");
        long plan = g.planGb("3GB", 3);
        long cnSku = g.sku("CN-S1", supplier, product, "CN", "ESIM", plan);
        long twSku = g.sku("TW-S1", supplier, product, "TW", "ESIM", plan);

        for (long sku : new long[] {cnSku, twSku}) {
            UsageRegionView view = g.describer.describe(sku);
            assertThat(view.fullText()).doesNotContainIgnoringCase("quadcell").contains("本站");
            assertThat(view.regions()).allSatisfy(r -> {
                if (r.note() != null) {
                    assertThat(r.note()).doesNotContainIgnoringCase("quadcell");
                }
            });
        }
    }

    @Test
    void kycRegionsAreFlaggedInHeadlineAndText() {
        UsageRegionView view = f.describer.describe(hk);

        assertThat(view.regions().get(0).kycRequired()).isTrue();
        assertThat(view.headline()).contains("实名");
        assertThat(view.fullText()).contains("需实名认证").contains("香港");
        assertThat(f.describer.describe(jp).fullText()).contains("无需实名认证");
    }

    @Test
    void regionGroupExpandsMembers() {
        UsageRegionView view = f.describer.describe(group);

        assertThat(view.regions()).extracting(UsageRegionView.Region::code).containsExactlyInAnyOrder("JP", "HK");
        assertThat(view.headline()).contains("2 个国家/地区");
        assertThat(view.fullText()).contains("日本").contains("香港").contains("需实名认证：香港");
    }

    @Test
    void shellSkuLookup() {
        assertThat(f.describer.describeShellSku("JP-1")).get().extracting(UsageRegionView::fullText).isEqualTo(f.describer.describe(jp).fullText());
        assertThat(f.describer.describeShellSku("NOPE")).isEmpty();
    }

    @Test
    void regionWithoutTariffStillDescribedByName() {
        PricingFixture g = PricingFixture.create("pricing_describer_bare");
        long supplier = g.supplier("SUP_A");
        long sheet = g.tariffs.importXlsx(supplier, "t.xlsx", new ByteArrayInputStream(new TestRateSheet()
                .data("R1", false, row("亚洲", "日本", "KDDI", "5")).build()), "manager:ops");
        g.tariffs.activate(sheet, "manager:ops");
        g.jdbc.update("INSERT INTO lr_usage_region (code, name_zh) VALUES ('KR', '韩国')");
        long sku = g.sku("KR-1", supplier, g.cardProduct(supplier, "R1"), "KR", "ESIM", g.planGb("1GB", 1));

        UsageRegionView view = g.describer.describe(sku);

        assertThat(view.regions()).singleElement().satisfies(r -> {
            assertThat(r.name()).isEqualTo("韩国");
            assertThat(r.kycRequired()).isFalse();
        });
    }

    @Test
    void cleansWholesaleCarrierMarkersInPerRegionNetworksAndNotes() {
        PricingFixture g = PricingFixture.create("pricing_describer_carriers");
        long supplier = g.supplier("SUP_CARRIER");
        long sheet = g.tariffs.importXlsx(supplier, "c.xlsx", new ByteArrayInputStream(new TestRateSheet()
                .data("R1", false,
                        row("亚洲", "日本", "KDDI (& ALL)", "5"),
                        row("亚洲", "日本", "SoftBank (&ALL)", "5"),
                        row("亚洲", "泰国", "TRUE(DTAC) (& all)", "5"),
                        row("亚洲", "泰国", "TRUE (DTAC)", "5"))
                .build()), "manager:ops");
        g.tariffs.activate(sheet, "manager:ops");
        long product = g.cardProduct(supplier, "R1");
        g.jdbc.update("UPDATE lr_card_product_region SET restriction_note = '仅支持 TRUE (DTAC) (& ALL) 本地漫游' WHERE card_product_id = ?", product);
        long groupId = g.regionGroup("JP_TH", "JP", "TH");
        long sku = g.groupSku("JPTH-1", supplier, product, groupId, "ESIM", g.planGb("5GB", 5));

        UsageRegionView view = g.describer.describe(sku);

        assertThat(view.fullText()).doesNotContainIgnoringCase("& ALL").doesNotContainIgnoringCase("&ALL").contains("TRUE (DTAC)");
        assertThat(view.regions()).hasSize(2);
        UsageRegionView.Region jpRegion = view.regions().stream().filter(r -> r.code().equals("JP")).findFirst().orElseThrow();
        UsageRegionView.Region thRegion = view.regions().stream().filter(r -> r.code().equals("TH")).findFirst().orElseThrow();
        assertThat(jpRegion.networks()).containsExactly("KDDI", "SoftBank");
        assertThat(thRegion.networks()).containsExactly("TRUE (DTAC)");
        assertThat(thRegion.note()).doesNotContainIgnoringCase("& ALL").contains("TRUE (DTAC)");
    }
}
