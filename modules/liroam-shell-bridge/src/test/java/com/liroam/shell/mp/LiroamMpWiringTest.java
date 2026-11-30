package com.liroam.shell.mp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

import com.liroam.catalog.config.LiroamCatalogAutoConfiguration;
import com.liroam.channel.config.LiroamChannelAutoConfiguration;
import com.liroam.commission.config.LiroamCommissionAutoConfiguration;
import com.liroam.common.config.LiroamCommonAutoConfiguration;
import com.liroam.common.testing.ItDatabase;
import com.liroam.common.testing.TestKeys;
import com.liroam.fulfillment.config.LiroamFulfillmentAutoConfiguration;
import com.liroam.ops.config.LiroamOpsAutoConfiguration;
import com.liroam.pricing.config.LiroamPricingAutoConfiguration;
import com.liroam.refund.config.LiroamRefundAutoConfiguration;
import com.liroam.schema.LiroamSchemaAutoConfiguration;
import com.liroam.shell.config.LiroamShellBridgeAutoConfiguration;

import cn.lili.cache.Cache;
import cn.lili.common.properties.RocketmqCustomProperties;
import cn.lili.modules.distribution.service.DistributionCustomerRelationService;
import cn.lili.modules.goods.service.GoodsService;
import cn.lili.modules.goods.service.GoodsSkuService;
import cn.lili.modules.member.service.MemberService;
import cn.lili.modules.member.token.MemberTokenGenerate;
import cn.lili.modules.order.aftersale.service.AfterSaleService;
import cn.lili.modules.order.aftersale.support.AfterSaleOrderItemSyncSupport;
import cn.lili.modules.order.order.service.OrderItemService;
import cn.lili.modules.order.order.service.OrderPackageService;
import cn.lili.modules.order.order.service.OrderService;
import cn.lili.modules.payment.kit.RefundSupport;
import cn.lili.modules.payment.service.RefundLogService;
import cn.lili.modules.sms.SmsUtil;
import cn.lili.modules.store.service.FreightTemplateService;
import cn.lili.modules.store.service.StoreService;
import cn.lili.modules.system.service.LogisticsService;
import cn.lili.modules.system.service.SettingService;

/**
 * 自动配置装配与 buyer-api 白名单契约测试：仅在 {@code liroam.web.surface=buyer} 激活小程序组件与控制器。
 */
class LiroamMpWiringTest {

    private static DataSource dataSource;

    @BeforeAll
    static void db() {
        dataSource = ItDatabase.fresh("mp_wiring");
    }

    private WebApplicationContextRunner baseRunner() {
        return new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        LiroamCommonAutoConfiguration.class,
                        LiroamSchemaAutoConfiguration.class,
                        LiroamCatalogAutoConfiguration.class,
                        LiroamFulfillmentAutoConfiguration.class,
                        LiroamPricingAutoConfiguration.class,
                        LiroamRefundAutoConfiguration.class,
                        LiroamCommissionAutoConfiguration.class,
                        LiroamOpsAutoConfiguration.class,
                        LiroamChannelAutoConfiguration.class,
                        LiroamShellBridgeAutoConfiguration.class,
                        LiroamMpAutoConfiguration.class))
                .withBean(DataSource.class, () -> dataSource)
                .withBean(PlatformTransactionManager.class, () -> new DataSourceTransactionManager(dataSource))
                .withBean(OrderItemService.class, () -> mock(OrderItemService.class))
                .withBean(OrderService.class, () -> mock(OrderService.class))
                .withBean(OrderPackageService.class, () -> mock(OrderPackageService.class))
                .withBean(LogisticsService.class, () -> mock(LogisticsService.class))
                .withBean(GoodsSkuService.class, () -> mock(GoodsSkuService.class))
                .withBean(GoodsService.class, () -> mock(GoodsService.class))
                .withBean(Cache.class, () -> mock(Cache.class))
                .withBean(MemberService.class, () -> mock(MemberService.class))
                .withBean(StoreService.class, () -> mock(StoreService.class))
                .withBean(FreightTemplateService.class, () -> mock(FreightTemplateService.class))
                .withBean(AfterSaleService.class, () -> mock(AfterSaleService.class))
                .withBean(AfterSaleOrderItemSyncSupport.class, () -> mock(AfterSaleOrderItemSyncSupport.class))
                .withBean(RefundSupport.class, () -> mock(RefundSupport.class))
                .withBean(RefundLogService.class, () -> mock(RefundLogService.class))
                .withBean(RocketmqCustomProperties.class, RocketmqCustomProperties::new)
                .withPropertyValues(TestKeys.properties());
    }

    @Test
    void controllerAndMpBeansMountOnlyOnBuyerSurface() {
        baseRunner()
                .withInitializer(ctx -> ctx.getBeanFactory().registerSingleton("memberTokenGenerate", mock(MemberTokenGenerate.class)))
                .withBean(SmsUtil.class, () -> mock(SmsUtil.class))
                .withBean(SettingService.class, () -> mock(SettingService.class))
                .withBean(DistributionCustomerRelationService.class, () -> mock(DistributionCustomerRelationService.class))
                .withPropertyValues("liroam.web.surface=buyer")
                .run(ctx -> assertThat(ctx)
                        .hasNotFailed()
                        .hasSingleBean(WechatMpGateway.class)
                        .hasSingleBean(MpAuthService.class)
                        .hasSingleBean(MpPublicConfigService.class)
                        .hasSingleBean(MpProfileService.class)
                        .hasSingleBean(MpBuyerController.class));

        // manager 进程即使没有注入 MemberTokenGenerate / SmsUtil 也不会报错，且不暴露任何小程序控制器
        baseRunner()
                .withPropertyValues("liroam.web.surface=manager")
                .run(ctx -> assertThat(ctx)
                        .hasNotFailed()
                        .doesNotHaveBean(MpAuthService.class)
                        .doesNotHaveBean(MpProfileService.class)
                        .doesNotHaveBean(MpBuyerController.class));
    }

    @Test
    void buyerApiIgnoredUrlsWhitelistsMpAuthAndPublicConfigOnly() throws Exception {
        Path root = repoRoot();
        String importsText = Files.readString(
                root.resolve("modules/liroam-shell-bridge/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports"),
                StandardCharsets.UTF_8);
        assertThat(importsText).contains("com.liroam.shell.mp.LiroamMpAutoConfiguration");

        String yml = Files.readString(root.resolve("shop/lilishop/buyer-api/src/main/resources/application.yml"),
                StandardCharsets.UTF_8);
        assertThat(yml)
                .contains("- /buyer/liroam/mp/auth/**")
                .contains("- /buyer/liroam/mp/public-config")
                .contains("- /buyer/liroam/mp/avatars/**")
                .doesNotContain("- /buyer/liroam/mp/profile")
                .doesNotContain("- /buyer/liroam/mp/**")
                .doesNotContain("- /buyer/liroam/**");
    }

    private static Path repoRoot() {
        for (Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath(); p != null; p = p.getParent()) {
            if (Files.exists(p.resolve("deploy/ports.env"))) {
                return p;
            }
        }
        throw new IllegalStateException("找不到仓根");
    }
}
