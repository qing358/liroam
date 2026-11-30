package com.liroam.smoke;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.context.support.TestPropertySourceUtils;
import org.springframework.transaction.PlatformTransactionManager;

import com.liroam.common.audit.AuditLog;
import com.liroam.common.config.LiroamCommonAutoConfiguration;
import com.liroam.common.testing.TestKeys;
import com.liroam.common.web.UserFacingException;
import com.liroam.fulfillment.testing.MutableClock;
import com.liroam.payment.OrderSettlementPort;
import com.liroam.payment.PaymentActionType;
import com.liroam.payment.PaymentAttemptStatus;
import com.liroam.payment.PaymentChannelAdapter.RawNotifyRequest;
import com.liroam.payment.PaymentChannelStore;
import com.liroam.payment.PaymentCoordinator;
import com.liroam.payment.PaymentCoordinator.LaunchPaymentCommand;
import com.liroam.payment.PaymentCoordinator.OriginalRefundCommand;
import com.liroam.payment.PaymentMethod;
import com.liroam.payment.PaymentRefundStatus;
import com.liroam.payment.PaymentRoutingService;
import com.liroam.payment.PaymentRoutingService.AvailableMethodView;
import com.liroam.payment.PaymentRoutingService.RouteUpdateItem;
import com.liroam.payment.PaymentTerminal;
import com.liroam.payment.adapter.lakala.LiroamPaymentLakalaAutoConfiguration;
import com.liroam.payment.config.LiroamPaymentAutoConfiguration;
import com.liroam.payment.mock.LiroamPaymentMockAutoConfiguration;
import com.liroam.schema.testing.ItSchema;

import tools.jackson.databind.json.JsonMapper;

class PaymentRoutingSmokeTest {

    @Test
    void fullStackPaymentRoutingMockFlowAndOriginalRouteRefundInTestProfile() {
        DataSource ds = ItSchema.migrated("smoke_payment_routing");
        MutableClock clock = new MutableClock();
        Set<String> settledOrders = new LinkedHashSet<>();

        try (var ctx = new AnnotationConfigApplicationContext()) {
            ctx.getEnvironment().setActiveProfiles("test");
            TestPropertySourceUtils.addInlinedPropertiesToEnvironment(ctx, TestKeys.properties());
            JdbcClient jdbcClient = JdbcClient.create(ds);
            ctx.registerBean(DataSource.class, () -> ds);
            ctx.registerBean(JdbcClient.class, () -> jdbcClient);
            ctx.registerBean(AuditLog.class, () -> new AuditLog(jdbcClient));
            ctx.registerBean(PlatformTransactionManager.class, () -> new DataSourceTransactionManager(ds));
            ctx.registerBean(Clock.class, () -> clock);
            ctx.registerBean(JsonMapper.class, () -> JsonMapper.builder().build());
            ctx.registerBean(OrderSettlementPort.class, () -> attempt -> {
                if (settledOrders.add(attempt.sn())) {
                    return OrderSettlementPort.SettlementOutcome.SETTLED_WINNER;
                }
                return OrderSettlementPort.SettlementOutcome.ALREADY_PAID_BY_OTHER;
            });
            ctx.register(
                    LiroamCommonAutoConfiguration.class,
                    LiroamPaymentAutoConfiguration.class,
                    LiroamPaymentLakalaAutoConfiguration.class,
                    LiroamPaymentMockAutoConfiguration.class);
            ctx.refresh();

            PaymentChannelStore channelStore = ctx.getBean(PaymentChannelStore.class);
            PaymentRoutingService routing = ctx.getBean(PaymentRoutingService.class);
            PaymentCoordinator coordinator = ctx.getBean(PaymentCoordinator.class);

            // MOCK defaults to disabled in migration; routing to it before enabling must be rejected
            assertThatThrownBy(() -> routing.saveRoutes(List.of(
                    new RouteUpdateItem("PC", "WECHAT", "MOCK", true, 10)), "manager:smoke"))
                    .isInstanceOf(UserFacingException.class)
                    .hasMessageContaining("停用");

            channelStore.saveConfig("MOCK",
                    new PaymentChannelStore.ChannelUpdateCommand(true, Map.of(), Map.of()),
                    "manager:smoke");

            // Route PC WECHAT/UNIONPAY and WECHAT_MP WECHAT to MOCK in test profile
            routing.saveRoutes(List.of(
                    new RouteUpdateItem("PC", "WECHAT", "MOCK", true, 10),
                    new RouteUpdateItem("PC", "UNIONPAY", "MOCK", true, 30),
                    new RouteUpdateItem("WECHAT_MP", "WECHAT", "MOCK", true, 10)),
                    "manager:smoke");

            assertThat(routing.availableMethods(PaymentTerminal.PC, false))
                    .extracting(AvailableMethodView::method)
                    .containsExactly("WECHAT", "UNIONPAY");
            assertThat(routing.availableMethods(PaymentTerminal.WECHAT_MP, false))
                    .extracting(AvailableMethodView::method)
                    .containsExactly("WECHAT");

            var launched = coordinator.launch(new LaunchPaymentCommand(
                    "ORDER", "SMOKE_ORD_001", List.of("SMOKE_ORD_001"), "MEM_SMOKE_1",
                    PaymentTerminal.PC, PaymentMethod.UNIONPAY, false,
                    5900L, "欧洲 15 天 eSIM", "127.0.0.1", "https://api.liroam.test", null, null));
            assertThat(launched.action()).isEqualTo(PaymentActionType.QRCODE);

            String mockNotify = "{\"attemptNo\":\"" + launched.attemptNo()
                    + "\",\"amountFen\":5900,\"tradeNo\":\"MOCK_TR_001\",\"logNo\":\"66202611300001\"}";
            var ack = coordinator.handleNotify("MOCK",
                    new RawNotifyRequest(mockNotify.getBytes(StandardCharsets.UTF_8), Map.of(), Map.of(), "127.0.0.1"));
            assertThat(ack.httpStatus()).isEqualTo(200);
            assertThat(settledOrders).contains("SMOKE_ORD_001");

            clock.advance(Duration.ofSeconds(5));
            var status = coordinator.pollStatus(launched.attemptNo(), "MEM_SMOKE_1");
            assertThat(status.status()).isEqualTo(PaymentAttemptStatus.SUCCEEDED.name());
            assertThat(status.paid()).isTrue();

            var refundOutcome = coordinator.refundOriginal(new OriginalRefundCommand(
                    "SMOKE_ORD_001", 101L, "LRF101", "OUT_SMOKE_101", 5900L, "行程取消", "127.0.0.1"));
            assertThat(refundOutcome.handledByAttempt()).isTrue();
            assertThat(refundOutcome.channelCode()).isEqualTo("MOCK");
            assertThat(refundOutcome.status()).isEqualTo(PaymentRefundStatus.SUCCEEDED);
        }
    }
}
