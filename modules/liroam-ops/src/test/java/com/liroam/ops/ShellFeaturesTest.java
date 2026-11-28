package com.liroam.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import com.liroam.common.audit.AuditLog;
import com.liroam.common.web.UserFacingException;
import com.liroam.ops.feature.MenuParking;
import com.liroam.ops.feature.ShellFeatures;
import com.liroam.ops.feature.ShellFeatures.BuyerRequest;
import com.liroam.ops.feature.ShellFeatures.BuyerView;
import com.liroam.ops.feature.SkuPromotions;
import com.liroam.ops.feature.ShellFeatures.Feature;

/**
 * 功能开关（K1）：种子开关与绑定、买家可读的已关清单、切换写审计并按关闭的开关同步两端菜单停放、buyer API 前缀拦截（按路径段匹配、带短缓存）。
 */
class ShellFeaturesTest {

    private static final String OP = "manager:admin";

    static final class FakeParking implements MenuParking {

        final Map<Menu, Set<String>> lastHidden = new LinkedHashMap<>();
        final List<Menu> calls = new ArrayList<>();

        @Override
        public int sync(Menu menu, Set<String> hiddenIds) {
            calls.add(menu);
            lastHidden.put(menu, Set.copyOf(hiddenIds));
            return hiddenIds.size();
        }
    }

    static final class MutableClock extends Clock {

        Instant now = Instant.parse("2026-11-28T12:00:00Z");

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static final String CART_ADD = "/buyer/trade/carts";
    private static final String SECKILL_SKU = "sku-seckill";
    private static final SkuPromotions PROMOTIONS = skuId -> SECKILL_SKU.equals(skuId) ? Set.of("SECKILL") : Set.of("FULL_DISCOUNT");

    private static DataSource ds;
    private static JdbcClient jdbc;
    private FakeParking parking;
    private MutableClock clock;
    private ShellFeatures features;

    @BeforeAll
    static void migrate() {
        ds = com.liroam.schema.testing.ItSchema.migrated("ops_features");
        jdbc = JdbcClient.create(ds);
    }

    @BeforeEach
    void reset() throws Exception {
        jdbc.sql("DELETE FROM lr_shell_feature").update();
        jdbc.sql("DELETE FROM lr_audit_log").update();
        reseed();
        parking = new FakeParking();
        clock = new MutableClock();
        features = new ShellFeatures(jdbc, new TransactionTemplate(new DataSourceTransactionManager(ds)), new AuditLog(jdbc),
                Optional.of(parking), Optional.of(PROMOTIONS), clock, Duration.ofSeconds(10));
    }

    private static void reseed() throws Exception {
        try (var connection = ds.getConnection()) {
            ScriptUtils.executeSqlScript(connection,
                    new EncodedResource(new ClassPathResource("db/migration/liroam/R__liroam_shell_features.sql"), StandardCharsets.UTF_8));
        }
    }

    private Feature feature(String key) {
        return features.list().stream().filter(f -> f.featureKey().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void seedDefinesFeaturesWithBindingsAndBuyerSeesClosedOnes() {
        assertThat(features.list()).extracting(Feature::featureKey).contains("shell-aftersale", "deposit", "multi-store", "pc-decoration", "im");
        assertThat(feature("pc-decoration").enabled()).as("过渡期老买家端首页靠装修").isTrue();
        assertThat(feature("deposit").enabled()).isFalse();
        assertThat(feature("deposit").bindings()).satisfies(b -> {
            assertThat(b.managerMenus()).isEqualTo(2);
            assertThat(b.buyerRoutes()).isEqualTo(1);
            assertThat(b.buyerApis()).isEqualTo(2);
        });

        BuyerView view = features.closed();
        assertThat(view.featureKeys()).contains("deposit", "shell-aftersale").doesNotContain("pc-decoration", "store-publish");
        assertThat(view.buyerRoutes()).contains("MoneyManagement", "AfterSale", "StoreList", "PointMall").doesNotContain("LiroamMyCards");
    }

    @Test
    void reseedKeepsOperatorChoiceButOverwritesBindings() throws Exception {
        features.setEnabled("deposit", true, OP);
        jdbc.sql("UPDATE lr_shell_feature SET title = '被改' WHERE feature_key = 'deposit'").update();
        jdbc.sql("INSERT INTO lr_shell_feature_binding (feature_key, kind, ref) VALUES ('deposit', 'BUYER_ROUTE', 'Extra')").update();

        reseed();

        assertThat(feature("deposit").enabled()).as("enabled 以后台为准").isTrue();
        assertThat(feature("deposit").title()).isEqualTo("预存款");
        assertThat(feature("deposit").bindings().buyerRoutes()).as("绑定按文件覆盖").isEqualTo(1);
    }

    @Test
    void togglingSyncsMenuParkingAndWritesAudit() {
        features.sync();
        assertThat(parking.lastHidden.get(MenuParking.Menu.MANAGER_MENU)).contains("1367042490443497472", "1367043980407078912")
                .doesNotContain("1367050530030878720");
        assertThat(parking.lastHidden.get(MenuParking.Menu.STORE_MENU)).contains("1349254815809298432").doesNotContain("1349237129847005184");

        Feature opened = features.setEnabled("deposit", true, OP);

        assertThat(opened.enabled()).isTrue();
        assertThat(parking.lastHidden.get(MenuParking.Menu.MANAGER_MENU)).doesNotContain("1367042490443497472", "200417160001000003")
                .contains("1367043980407078912");
        assertThat(features.closed().buyerRoutes()).doesNotContain("MoneyManagement");
        assertThat(jdbc.sql("SELECT CONCAT(actor, '|', action, '|', target_type, '|', target_id, '|', JSON_EXTRACT(before_json, '$.enabled'), '|', "
                + "JSON_EXTRACT(after_json, '$.enabled')) FROM lr_audit_log").query(String.class).list())
                .containsExactly(OP + "|SHELL_FEATURE_SWITCH|SHELL_FEATURE|deposit|false|true");

        parking.calls.clear();
        features.setEnabled("deposit", true, OP);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM lr_audit_log").query(Integer.class).single()).as("没变化不重复留痕").isEqualTo(1);
        assertThat(parking.calls).as("仍同步一次，修复漂移").containsExactly(MenuParking.Menu.MANAGER_MENU, MenuParking.Menu.STORE_MENU);
    }

    @Test
    void unknownFeatureAndNonManagerAreRefused() {
        assertThatThrownBy(() -> features.setEnabled("nope", true, OP)).isInstanceOf(UserFacingException.class).hasMessage("没有这个功能开关");
        assertThatThrownBy(() -> features.setEnabled("deposit", true, "member:u1")).isInstanceOf(UserFacingException.class)
                .hasMessage("只有平台管理员可以切换功能开关");
        assertThat(feature("deposit").enabled()).isFalse();
    }

    @Test
    void buyerApiBlockedByPathSegmentPrefixWithShortCache() {
        assertThat(features.blocksBuyer(BuyerRequest.of("/buyer/trade/recharge"))).isTrue();
        assertThat(features.blocksBuyer(BuyerRequest.of("/buyer/promotion/coupon/receive/123"))).isTrue();
        assertThat(features.blocksBuyer(BuyerRequest.of("/buyer/order/complain"))).isTrue();
        assertThat(features.blocksBuyer(BuyerRequest.of("/buyer/order/complainable"))).as("按路径段匹配").isFalse();
        assertThat(features.blocksBuyer(BuyerRequest.of("/buyer/promotion/coupon"))).as("只拦领取").isFalse();
        assertThat(features.blocksBuyer(BuyerRequest.of("/buyer/liroam/cards"))).isFalse();

        jdbc.sql("UPDATE lr_shell_feature SET enabled = 1 WHERE feature_key = 'deposit'").update();
        assertThat(features.blocksBuyer(BuyerRequest.of("/buyer/trade/recharge"))).as("缓存期内沿用").isTrue();
        clock.now = clock.now.plusSeconds(11);
        assertThat(features.blocksBuyer(BuyerRequest.of("/buyer/trade/recharge"))).as("过期后重读").isFalse();
    }

    @Test
    void withoutShellMenusTogglingStillWorks() {
        ShellFeatures bare = new ShellFeatures(jdbc, new TransactionTemplate(new DataSourceTransactionManager(ds)), new AuditLog(jdbc),
                Optional.empty(), Optional.empty(), clock, Duration.ZERO);
        assertThat(bare.blocksBuyer(new BuyerRequest(CART_ADD, "BUY_NOW", SECKILL_SKU))).as("没有壳促销端口时不按促销拦").isFalse();
        assertThat(bare.setEnabled("deposit", true, OP).enabled()).isTrue();
        assertThat(bare.blocksBuyer(BuyerRequest.of("/buyer/trade/recharge"))).isFalse();
    }

    @Test
    void cartTypesAndSeckillSkusFollowTheirSwitches() {
        assertThat(features.blocksBuyer(new BuyerRequest(CART_ADD, "PINTUAN", "sku-1"))).as("拼团归营销活动").isTrue();
        assertThat(features.blocksBuyer(new BuyerRequest(CART_ADD, "KANJIA", "sku-1"))).as("砍价归营销活动").isTrue();
        assertThat(features.blocksBuyer(new BuyerRequest(CART_ADD, "POINTS", "sku-1"))).as("积分兑换归积分商城").isTrue();
        assertThat(features.blocksBuyer(new BuyerRequest("/buyer/trade/carts/checked", "POINTS", null))).isTrue();
        assertThat(features.blocksBuyer(new BuyerRequest("/buyer/trade/carts/create/trade", "pintuan", null))).as("类型不分大小写").isTrue();
        assertThat(features.blocksBuyer(new BuyerRequest(CART_ADD, "CART", "sku-1"))).isFalse();
        assertThat(features.blocksBuyer(new BuyerRequest(CART_ADD, "BUY_NOW", "sku-1"))).as("只有满减等不改下单类型的促销").isFalse();
        assertThat(features.blocksBuyer(new BuyerRequest(CART_ADD, null, "sku-1"))).as("默认加购物车").isFalse();
        assertThat(features.blocksBuyer(new BuyerRequest("/buyer/trade/carts/checked", "VIRTUAL", null))).isFalse();
        assertThat(features.blocksBuyer(new BuyerRequest("/buyer/goods/goods/sku/1", "PINTUAN", null))).as("只认交易购物车接口").isFalse();

        assertThat(features.blocksBuyer(new BuyerRequest(CART_ADD, "BUY_NOW", SECKILL_SKU))).as("秒杀按 SKU 当前促销判").isTrue();
        assertThat(features.blocksBuyer(new BuyerRequest(CART_ADD, "CART", SECKILL_SKU))).isTrue();
        assertThat(features.blocksBuyer(new BuyerRequest("/buyer/trade/carts/sku/num/" + SECKILL_SKU, "CART", SECKILL_SKU)))
                .as("只在加购 / 立即购买时查促销").isFalse();

        features.setEnabled("promotion", true, OP);
        assertThat(features.blocksBuyer(new BuyerRequest(CART_ADD, "PINTUAN", "sku-1"))).isFalse();
        assertThat(features.blocksBuyer(new BuyerRequest(CART_ADD, "BUY_NOW", SECKILL_SKU))).isFalse();
        assertThat(features.blocksBuyer(new BuyerRequest(CART_ADD, "POINTS", "sku-1"))).as("积分商城仍关").isTrue();
        assertThat(feature("promotion").bindings().buyerOrderTypes()).isEqualTo(3);
    }
}
