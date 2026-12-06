package com.liroam.shell.config;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.liroam.catalog.SkuBindings;
import com.liroam.channel.MemberPhones;
import com.liroam.commission.AgentDirectory;
import com.liroam.commission.config.LiroamCommissionAutoConfiguration;
import com.liroam.common.setting.Settings;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.WebSurface;
import com.liroam.fulfillment.FulfillmentEntry;
import com.liroam.fulfillment.FulfillmentRules;
import com.liroam.fulfillment.ShellOrderDelivery;
import com.liroam.fulfillment.TopUpIntents;
import com.liroam.fulfillment.config.LiroamFulfillmentAutoConfiguration;
import com.liroam.fulfillment.courier.CourierTracking;
import com.liroam.fulfillment.delivery.CardShipments;
import com.liroam.fulfillment.task.ManualTasks;
import com.liroam.ops.config.LiroamOpsAutoConfiguration;
import com.liroam.ops.feature.MenuParking;
import com.liroam.ops.feature.ShellFeatures;
import com.liroam.ops.feature.SkuPromotions;
import com.liroam.ops.notify.MemberEmail;
import com.liroam.ops.recon.ShellPayments;
import com.liroam.payment.OrderSettlementPort;
import com.liroam.payment.PaymentChannelStore;
import com.liroam.payment.PaymentCoordinator;
import com.liroam.payment.PaymentRoutingService;
import com.liroam.payment.config.LiroamPaymentAutoConfiguration;
import com.liroam.pricing.config.LiroamPricingAutoConfiguration;
import com.liroam.pricing.catalog.ShellGoodsPublisher;
import com.liroam.pricing.catalog.ShellSkuDirectory;
import com.liroam.pricing.catalog.ShellSkuShelf;
import com.liroam.pricing.price.ShellPriceWriter;
import com.liroam.pricing.snapshot.OrderLineSnapshots;
import com.liroam.shell.distribution.ShellAgentDirectory;
import com.liroam.shell.feature.ShellMenuParking;
import com.liroam.shell.feature.ShellSkuPromotions;
import com.liroam.shell.goods.SelfStoreGoodsPublisher;
import com.liroam.shell.goods.ShellGoodsShelf;
import com.liroam.shell.goods.ShellGoodsSkus;
import com.liroam.shell.goods.ShellSkuPriceWriter;
import com.liroam.shell.logistics.ShellCourierTracking;
import com.liroam.shell.member.ShellMemberEmail;
import com.liroam.shell.member.ShellMemberPhones;
import com.liroam.shell.order.BuyerOrderFormEnrichment;
import com.liroam.shell.order.ShellShipping;
import com.liroam.shell.order.OrderPaidFulfillmentListener;
import com.liroam.shell.order.PaidOrderCompensationScanner;
import com.liroam.shell.order.PaidOrderFulfillment;
import com.liroam.shell.order.ShellPaidOrders;
import com.liroam.shell.order.TradeIntoDbListener;
import com.liroam.shell.order.TradeOrderPreparation;
import com.liroam.refund.ShellRefundGateway;
import com.liroam.shell.payment.AlipayDirectChannelAdapter;
import com.liroam.shell.payment.BuyerCashierRoutingController;
import com.liroam.shell.payment.ManagerPaymentRoutingController;
import com.liroam.shell.payment.ShellOrderSettlementAdapter;
import com.liroam.shell.payment.ShellPaymentRoutingDelegate;
import com.liroam.shell.payment.WalletChannelAdapter;
import com.liroam.shell.payment.WechatDirectChannelAdapter;
import com.liroam.shell.refund.ShellOriginalRefunds;
import com.liroam.shell.security.ShellCurrentActor;

import cn.lili.cache.Cache;
import cn.lili.common.properties.RocketmqCustomProperties;
import cn.lili.modules.connect.service.ConnectService;
import cn.lili.modules.order.aftersale.service.AfterSaleService;
import cn.lili.modules.order.aftersale.support.AfterSaleOrderItemSyncSupport;
import cn.lili.modules.payment.kit.PaymentRoutingDelegate;
import cn.lili.modules.payment.kit.RefundSupport;
import cn.lili.modules.payment.kit.params.CashierExecute;
import cn.lili.modules.payment.kit.plugin.alipay.AliPayPlugin;
import cn.lili.modules.payment.kit.plugin.wallet.WalletPlugin;
import cn.lili.modules.payment.kit.plugin.wechat.WechatPlugin;
import cn.lili.modules.payment.service.PaymentService;
import cn.lili.modules.payment.service.RefundLogService;
import cn.lili.modules.system.service.SettingService;
import cn.lili.modules.email.EmailUtil;
import cn.lili.modules.goods.service.GoodsService;
import cn.lili.modules.goods.service.GoodsSkuService;
import cn.lili.modules.member.service.MemberService;
import cn.lili.modules.order.order.service.OrderItemService;
import cn.lili.modules.order.order.service.OrderPackageService;
import cn.lili.modules.order.order.service.OrderService;
import cn.lili.modules.store.service.FreightTemplateService;
import cn.lili.modules.store.service.StoreService;
import cn.lili.modules.system.service.LogisticsService;

/**
 * 壳挂接点（domain-design §5）：H1/H1′ 支付收单与补偿扫描、H2 交易落库校验与快照、H5 发货回写与物流轨迹、H7 售价写回、K5 自营店身份发布商品、H9 代理（分销员）只读、支付日对账读已支付订单、功能开关的菜单停放、退款单原路退回（K6），以及操作人、会员手机号端口。
 * worker 类任务只在 {@code liroam.worker.enabled=true} 的进程（manager-api）开。
 */
@AutoConfiguration(after = { LiroamFulfillmentAutoConfiguration.class, LiroamPricingAutoConfiguration.class, LiroamPaymentAutoConfiguration.class },
        before = { LiroamCommissionAutoConfiguration.class, LiroamOpsAutoConfiguration.class })
public class LiroamShellBridgeAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(CurrentActor.class)
    CurrentActor liroamShellCurrentActor() {
        return new ShellCurrentActor();
    }

    @Bean
    AgentDirectory liroamShellAgentDirectory(JdbcClient liroamJdbcClient) {
        return new ShellAgentDirectory(liroamJdbcClient);
    }

    @Bean
    ShellPayments liroamShellPaidOrders(JdbcClient liroamJdbcClient) {
        return new ShellPaidOrders(liroamJdbcClient);
    }

    @Bean
    ShellRefundGateway liroamShellOriginalRefunds(PlatformTransactionManager transactionManager, OrderService orderService,
            OrderItemService orderItemService, AfterSaleService afterSaleService, AfterSaleOrderItemSyncSupport afterSaleOrderItemSyncSupport,
            RefundSupport refundSupport, RefundLogService refundLogService, ApplicationEventPublisher events, RocketmqCustomProperties mq) {
        return new ShellOriginalRefunds(new TransactionTemplate(transactionManager), orderService, orderItemService, afterSaleService,
                afterSaleOrderItemSyncSupport, refundSupport, refundLogService, events, mq, Clock.systemUTC());
    }

    @Bean
    ShellPriceWriter liroamShellSkuPriceWriter(GoodsSkuService goodsSkuService, GoodsService goodsService, Cache<?> cache) {
        return new ShellSkuPriceWriter(goodsSkuService, goodsService, cache);
    }

    @Bean
    MenuParking liroamShellMenuParking(JdbcClient liroamJdbcClient, Cache<?> cache) {
        return new ShellMenuParking(liroamJdbcClient, cache);
    }

    @Bean
    SkuPromotions liroamShellSkuPromotions(JdbcClient liroamJdbcClient, Environment env) {
        return new ShellSkuPromotions(liroamJdbcClient, Clock.systemUTC(), ZoneId.of(env.getProperty("liroam.shell.zone", "Asia/Shanghai")));
    }

    @Bean
    MemberPhones liroamShellMemberPhones(MemberService memberService) {
        return new ShellMemberPhones(memberService);
    }

    @Bean
    MemberEmail liroamShellMemberEmail(MemberService memberService, ObjectProvider<EmailUtil> emailUtil) {
        return new ShellMemberEmail(memberService, emailUtil.getIfAvailable());
    }

    @Bean
    ShellSkuDirectory liroamShellGoodsSkus(GoodsSkuService goodsSkuService) {
        return new ShellGoodsSkus(goodsSkuService);
    }

    @Bean
    ShellGoodsPublisher liroamSelfStoreGoodsPublisher(GoodsService goodsService, GoodsSkuService goodsSkuService, StoreService storeService,
            FreightTemplateService freightTemplateService, Settings liroamSettings) {
        return new SelfStoreGoodsPublisher(goodsService, goodsSkuService, storeService, freightTemplateService, liroamSettings);
    }

    @Bean
    ShellSkuShelf liroamShellGoodsShelf(GoodsSkuService goodsSkuService) {
        return new ShellGoodsShelf(goodsSkuService);
    }

    @Bean
    CourierTracking liroamShellCourierTracking(LogisticsService logisticsService, OrderService orderService) {
        return new ShellCourierTracking(logisticsService, orderService);
    }

    @Bean
    ShellOrderDelivery liroamShellShipping(OrderService orderService, OrderItemService orderItemService, OrderPackageService orderPackageService,
            SkuBindings liroamSkuBindings, CardShipments liroamCardShipments, ManualTasks liroamManualTasks, Settings liroamSettings) {
        return new ShellShipping(orderService, orderItemService, orderPackageService, liroamSkuBindings, liroamCardShipments, liroamManualTasks,
                liroamSettings);
    }

    @Bean
    TradeIntoDbListener liroamTradeIntoDbListener(OrderItemService orderItemService, SkuBindings liroamSkuBindings,
            FulfillmentRules liroamFulfillmentRules, TopUpIntents liroamTopUpIntents, OrderLineSnapshots liroamOrderLineSnapshots) {
        return new TradeIntoDbListener(new TradeOrderPreparation(orderItemService, liroamSkuBindings, liroamFulfillmentRules, liroamTopUpIntents,
                liroamOrderLineSnapshots));
    }

    /** 买家订单列表/详情只增 form、goodsType，供买家站按卡形态分叉查看卡/物流 */
    @Bean
    BuyerOrderFormEnrichment liroamBuyerOrderFormEnrichment(SkuBindings liroamSkuBindings, ShellSkuDirectory liroamShellGoodsSkus) {
        return new BuyerOrderFormEnrichment(liroamSkuBindings, liroamShellGoodsSkus);
    }

    @Bean
    PaidOrderFulfillment liroamPaidOrderFulfillment(OrderItemService orderItemService, SkuBindings liroamSkuBindings,
            TopUpIntents liroamTopUpIntents, FulfillmentEntry liroamFulfillmentEntry) {
        return new PaidOrderFulfillment(orderItemService, liroamSkuBindings, liroamTopUpIntents, liroamFulfillmentEntry);
    }

    @Bean
    OrderPaidFulfillmentListener liroamOrderPaidFulfillmentListener(PaidOrderFulfillment liroamPaidOrderFulfillment) {
        return new OrderPaidFulfillmentListener(liroamPaidOrderFulfillment);
    }

    @Bean
    @ConditionalOnProperty(name = "liroam.worker.enabled", havingValue = "true")
    PaidOrderCompensationScanner liroamPaidOrderCompensationScanner(JdbcClient liroamJdbcClient, PaidOrderFulfillment liroamPaidOrderFulfillment,
            PlatformTransactionManager transactionManager, Environment env) {
        var settings = new PaidOrderCompensationScanner.Settings(
                env.getProperty("liroam.worker.paid-order-scan.lookback", Duration.class, Duration.ofHours(24)),
                ZoneId.of(env.getProperty("liroam.shell.zone", "Asia/Shanghai")),
                env.getProperty("liroam.worker.paid-order-scan.batch-size", Integer.class, 200));
                return new PaidOrderCompensationScanner(liroamJdbcClient, liroamPaidOrderFulfillment, new TransactionTemplate(transactionManager),
                        settings, Clock.systemUTC());
    }

    @Configuration(proxyBeanMethods = false)
    static class PaymentAdaptersConfiguration {

        @Bean
        @ConditionalOnBean({WechatPlugin.class, SettingService.class})
        WechatDirectChannelAdapter liroamWechatDirectChannelAdapter(WechatPlugin wechatPlugin, SettingService settingService) {
            return new WechatDirectChannelAdapter(wechatPlugin, settingService);
        }

        @Bean
        @ConditionalOnBean({AliPayPlugin.class, SettingService.class})
        AlipayDirectChannelAdapter liroamAlipayDirectChannelAdapter(AliPayPlugin aliPayPlugin, SettingService settingService) {
            return new AlipayDirectChannelAdapter(aliPayPlugin, settingService);
        }

        @Bean
        @ConditionalOnBean(WalletPlugin.class)
        WalletChannelAdapter liroamWalletChannelAdapter(WalletPlugin walletPlugin) {
            return new WalletChannelAdapter(walletPlugin);
        }

        @Bean
        @ConditionalOnBean({OrderService.class, PaymentService.class})
        @ConditionalOnMissingBean(OrderSettlementPort.class)
        OrderSettlementPort liroamShellOrderSettlementAdapter(OrderService orderService, PaymentService paymentService) {
            return new ShellOrderSettlementAdapter(orderService, paymentService);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnBean(PaymentCoordinator.class)
    static class PaymentRoutingBridgeConfiguration {

        @Bean
        ShellPaymentRoutingDelegate liroamShellPaymentRoutingDelegate(
                PaymentRoutingService routingService,
                PaymentCoordinator coordinator,
                ObjectProvider<CashierExecute> cashierExecutes,
                OrderService orderService,
                RefundLogService refundLogService,
                ObjectProvider<ConnectService> connectService,
                ObjectProvider<ShellFeatures> shellFeatures,
                Environment environment) {
            return new ShellPaymentRoutingDelegate(
                    routingService,
                    coordinator,
                    cashierExecutes.orderedStream().toList(),
                    orderService,
                    refundLogService,
                    connectService.getIfAvailable(),
                    shellFeatures.getIfAvailable(),
                    environment);
        }

        @Bean
        @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
        @ConditionalOnProperty(name = WebSurface.PROPERTY, havingValue = WebSurface.BUYER)
        BuyerCashierRoutingController liroamBuyerCashierRoutingController(
                ShellPaymentRoutingDelegate delegate,
                PaymentCoordinator coordinator) {
            return new BuyerCashierRoutingController(delegate, coordinator);
        }

        @Bean
        @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
        @ConditionalOnProperty(name = WebSurface.PROPERTY, havingValue = WebSurface.MANAGER)
        ManagerPaymentRoutingController liroamManagerPaymentRoutingController(
                CurrentActor actor,
                PaymentChannelStore channelStore,
                PaymentRoutingService routingService,
                PaymentCoordinator coordinator,
                ObjectProvider<SettingService> settingService) {
            return new ManagerPaymentRoutingController(actor, channelStore, routingService, coordinator, settingService.getIfAvailable());
        }
    }
}
