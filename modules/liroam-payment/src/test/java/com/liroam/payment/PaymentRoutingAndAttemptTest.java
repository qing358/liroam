package com.liroam.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionTemplate;

import com.liroam.common.audit.AuditLog;
import com.liroam.common.crypto.SensitiveCipher;
import com.liroam.common.web.UserFacingException;
import com.liroam.payment.OrderSettlementPort.PaymentAttemptRecord;
import com.liroam.payment.OrderSettlementPort.SettlementOutcome;
import com.liroam.payment.PaymentChannelAdapter.ChannelCloseResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelLaunchResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelNotifyResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelQueryResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelReadiness;
import com.liroam.payment.PaymentChannelAdapter.ChannelRefundCommand;
import com.liroam.payment.PaymentChannelAdapter.ChannelRefundResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelRuntimeConfig;
import com.liroam.payment.PaymentChannelAdapter.NotifyHttpAck;
import com.liroam.payment.PaymentChannelAdapter.ProbeResult;
import com.liroam.payment.PaymentChannelAdapter.RawNotifyRequest;
import com.liroam.payment.PaymentChannelAdapter.RemoteTradeState;
import com.liroam.payment.PaymentChannelStore.ChannelUpdateCommand;
import com.liroam.payment.PaymentCoordinator.AttemptStatusView;
import com.liroam.payment.PaymentCoordinator.LaunchPaymentCommand;
import com.liroam.payment.PaymentCoordinator.LaunchPaymentResult;
import com.liroam.payment.PaymentCoordinator.OriginalRefundCommand;
import com.liroam.payment.PaymentCoordinator.OriginalRefundOutcome;
import com.liroam.payment.PaymentRoutingService.AvailableMethodView;
import com.liroam.payment.PaymentRoutingService.RouteUpdateItem;
import com.liroam.schema.testing.ItSchema;

import tools.jackson.databind.json.JsonMapper;

class PaymentRoutingAndAttemptTest {

    private static final byte[] TEST_KEY = "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8);

    private static DataSource sharedDs;

    private JdbcClient jdbc;
    private TransactionTemplate tx;
    private AuditLog audit;
    private SensitiveCipher cipher;
    private MutableClock clock;

    private StubGateway wechatDirect;
    private StubGateway alipayDirect;
    private StubGateway aggChannel;
    private StubGateway walletChannel;
    private StubGateway mockChannel;

    private PaymentChannelRegistry registry;
    private PaymentChannelStore store;
    private PaymentRoutingService routing;
    private PaymentCoordinator coordinator;
    private Map<String, String> settledOrderWinners;

    @org.junit.jupiter.api.BeforeAll
    static void migrateOnce() {
        sharedDs = ItSchema.migrated("payment_core");
    }

    @BeforeEach
    void setUp() {
        DataSource ds = sharedDs;
        jdbc = JdbcClient.create(ds);
        jdbc.sql("DELETE FROM lr_payment_refund_attempt").update();
        jdbc.sql("DELETE FROM lr_payment_attempt").update();
        jdbc.sql("DELETE FROM lr_payment_channel_config").update();
        jdbc.sql("DELETE FROM lr_payment_route").update();
        jdbc.sql("DELETE FROM lr_audit_log").update();
        jdbc.sql("""
                INSERT INTO lr_payment_channel_config (channel_code, display_name, enabled) VALUES
                    ('WECHAT_DIRECT', '微信官方直连', 1),
                    ('ALIPAY_DIRECT', '支付宝官方直连', 1),
                    ('WALLET', '平台预存款余额', 1),
                    ('MOCK', '本地模拟收单桩', 0)
                """).update();
        jdbc.sql("""
                INSERT INTO lr_payment_route (terminal, payment_method, channel_code, enabled, sort_order) VALUES
                    ('PC', 'WECHAT', 'WECHAT_DIRECT', 1, 10),
                    ('PC', 'ALIPAY', 'ALIPAY_DIRECT', 1, 20),
                    ('PC', 'UNIONPAY', 'WECHAT_DIRECT', 0, 30),
                    ('PC', 'WALLET', 'WALLET', 1, 40),
                    ('WECHAT_MP', 'WECHAT', 'WECHAT_DIRECT', 1, 10),
                    ('WECHAT_MP', 'WALLET', 'WALLET', 1, 40)
                """).update();
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        clock = new MutableClock(Instant.parse("2026-11-30T08:00:00Z"));
        audit = new AuditLog(jdbc);
        String b64Key = java.util.Base64.getEncoder().encodeToString(TEST_KEY);
        cipher = SensitiveCipher.fromEnvironment(Map.of(
                "LIROAM_DATA_KEY_V1", b64Key,
                "LIROAM_DATA_HASH_KEY", b64Key)::get);

        wechatDirect = new StubGateway("WECHAT_DIRECT", "微信官方直连", EnumSet.of(PaymentMethod.WECHAT), false, true);
        alipayDirect = new StubGateway("ALIPAY_DIRECT", "支付宝官方直连", EnumSet.of(PaymentMethod.ALIPAY), false, true);
        aggChannel = new StubGateway("LAKALA", "聚合收单", EnumSet.of(PaymentMethod.WECHAT, PaymentMethod.ALIPAY, PaymentMethod.UNIONPAY), false, false);
        walletChannel = new StubGateway("WALLET", "平台预存款余额", EnumSet.of(PaymentMethod.WALLET), false, true);
        mockChannel = new StubGateway("MOCK", "模拟收单", EnumSet.allOf(PaymentMethod.class), true, true);

        registry = new PaymentChannelRegistry(List.of(wechatDirect, alipayDirect, aggChannel, walletChannel, mockChannel));
        store = new PaymentChannelStore(jdbc, tx, cipher, registry, List.of(), JsonMapper.shared(), clock);
        store.ensureRegisteredChannels();

        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("test");
        routing = new PaymentRoutingService(jdbc, tx, registry, store, audit, env, clock);

        settledOrderWinners = new HashMap<>();
        OrderSettlementPort settlementPort = attempt -> {
            String orderSn = attempt.orderSns().getFirst();
            String existing = settledOrderWinners.get(orderSn);
            if (existing == null) {
                settledOrderWinners.put(orderSn, attempt.attemptNo());
                return SettlementOutcome.SETTLED_WINNER;
            }
            if (existing.equals(attempt.attemptNo())) {
                return SettlementOutcome.ALREADY_SETTLED_SAME_ATTEMPT;
            }
            return SettlementOutcome.ALREADY_PAID_BY_OTHER;
        };

        coordinator = new PaymentCoordinator(jdbc, tx, registry, store, routing, settlementPort, audit, JsonMapper.shared(), clock);
    }

    @Test
    void wechatMpNeverExposesAlipayOrUnionpayAndRejectsEnablingThem() {
        List<AvailableMethodView> mpMethods = routing.availableMethods(PaymentTerminal.WECHAT_MP, false);
        assertThat(mpMethods).extracting(AvailableMethodView::method).containsExactly("WECHAT");

        List<AvailableMethodView> pcMethods = routing.availableMethods(PaymentTerminal.PC, true);
        assertThat(pcMethods).extracting(AvailableMethodView::method).containsExactly("WECHAT", "ALIPAY", "WALLET");

        assertThatThrownBy(() -> routing.saveRoutes(List.of(
                new RouteUpdateItem("WECHAT_MP", "ALIPAY", "ALIPAY_DIRECT", true, 20)), "admin"))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("微信小程序");

        assertThatThrownBy(() -> routing.saveRoutes(List.of(
                new RouteUpdateItem("WECHAT_MP", "UNIONPAY", "LAKALA", true, 30)), "admin"))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("微信小程序");
    }

    @Test
    void routeValidationBlocksUnreadyChannelAndMockInProdAndAuditsValidSwitch() {
        // aggChannel 默认未配满密钥 (ready=false)，尝试切流应拒绝
        store.saveConfig("LAKALA", new ChannelUpdateCommand(true, Map.of("merchantNo", "M001"), Map.of()), "admin");
        assertThatThrownBy(() -> routing.saveRoutes(List.of(
                new RouteUpdateItem("PC", "WECHAT", "LAKALA", true, 10)), "admin"))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("未就绪");

        // 配满凭证后切流成功并记录审计日志 PAYMENT_ROUTE_SWITCH
        aggChannel.ready = true;
        store.saveConfig("LAKALA", new ChannelUpdateCommand(true,
                Map.of("merchantNo", "M001", "termNo", "T001"),
                Map.of("privateKeyPem", "TEST-PEM-SECRET")), "admin");

        routing.saveRoutes(List.of(
                new RouteUpdateItem("PC", "WECHAT", "LAKALA", true, 10),
                new RouteUpdateItem("PC", "UNIONPAY", "LAKALA", true, 30)), "admin");

        assertThat(routing.availableMethods(PaymentTerminal.PC, false))
                .extracting(AvailableMethodView::method)
                .containsExactly("WECHAT", "ALIPAY", "UNIONPAY");

        Integer auditCount = jdbc.sql("SELECT COUNT(*) FROM lr_audit_log WHERE action = 'PAYMENT_ROUTE_SWITCH'")
                .query(Integer.class).single();
        assertThat(auditCount).isEqualTo(1);

        // prod profile 禁止路由到 MOCK
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");
        PaymentRoutingService prodRouting = new PaymentRoutingService(jdbc, tx, registry, store, audit, prodEnv, clock);
        store.saveConfig("MOCK", new ChannelUpdateCommand(true, Map.of(), Map.of()), "admin");
        assertThatThrownBy(() -> prodRouting.saveRoutes(List.of(
                new RouteUpdateItem("PC", "WECHAT", "MOCK", true, 10)), "admin"))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("生产环境");
    }

    @Test
    void pollStatusThrottlesActiveChannelQueryWithinThreeSecondsAndCompensatesWhenPaid() {
        LaunchPaymentResult launched = coordinator.launch(new LaunchPaymentCommand(
                "ORDER", "O20261130001", List.of("O20261130001"), "M1",
                PaymentTerminal.PC, PaymentMethod.WECHAT, false, 9900L,
                "日本 5天 eSIM", "127.0.0.1", "https://pay.example.com", null, null));

        assertThat(launched.action()).isEqualTo(PaymentActionType.QRCODE);

        // 第 1 次轮询：触发底层 query（未付）
        AttemptStatusView s1 = coordinator.pollStatus(launched.attemptNo(), "M1");
        assertThat(s1.paid()).isFalse();
        assertThat(wechatDirect.queryCalls.get()).isEqualTo(1);

        // 1 秒后第 2 次轮询：受 3 秒节流保护，不触发底层 query
        clock.advance(Duration.ofSeconds(1));
        AttemptStatusView s2 = coordinator.pollStatus(launched.attemptNo(), "M1");
        assertThat(s2.paid()).isFalse();
        assertThat(wechatDirect.queryCalls.get()).isEqualTo(1);

        // 渠道侧已支付，推进时钟满 3 秒再次轮询：主动查单补单入账！
        wechatDirect.nextQueryState = RemoteTradeState.PAID;
        clock.advance(Duration.ofSeconds(3));
        AttemptStatusView s3 = coordinator.pollStatus(launched.attemptNo(), "M1");
        assertThat(s3.paid()).isTrue();
        assertThat(s3.status()).isEqualTo("SUCCEEDED");
        assertThat(wechatDirect.queryCalls.get()).isEqualTo(2);
        assertThat(settledOrderWinners.get("O20261130001")).isEqualTo(launched.attemptNo());
    }

    @Test
    void duplicatePaymentSecondCallbackAutomaticallyRefundsViaSecondAttemptChannel() {
        aggChannel.ready = true;
        store.saveConfig("LAKALA", new ChannelUpdateCommand(true, Map.of("merchantNo", "M822", "termNo", "T09"), Map.of("privateKeyPem", "K")), "admin");

        // 第一笔尝试单走 WECHAT_DIRECT
        LaunchPaymentResult first = coordinator.launch(new LaunchPaymentCommand(
                "ORDER", "O20261130002", List.of("O20261130002"), "M1",
                PaymentTerminal.PC, PaymentMethod.WECHAT, false, 5800L,
                "韩国 3天 eSIM", "127.0.0.1", "https://pay.example.com", null, null));

        // 运营切路由到 LAKALA，买家又拉起第二笔尝试单
        routing.saveRoutes(List.of(new RouteUpdateItem("PC", "WECHAT", "LAKALA", true, 10)), "admin");
        LaunchPaymentResult second = coordinator.launch(new LaunchPaymentCommand(
                "ORDER", "O20261130002", List.of("O20261130002"), "M1",
                PaymentTerminal.PC, PaymentMethod.WECHAT, false, 5800L,
                "韩国 3天 eSIM", "127.0.0.1", "https://pay.example.com", null, null));

        // 第一笔回调先到 -> 成为 winner 入账
        NotifyHttpAck ack1 = coordinator.handleNotify("WECHAT_DIRECT",
                new RawNotifyRequest((first.attemptNo() + "|5800|WX_TX_001|LOG00000000001|WX_ACC_001").getBytes(StandardCharsets.UTF_8), Map.of(), Map.of(), "127.0.0.1"));
        assertThat(ack1.httpStatus()).isEqualTo(200);

        // 第二笔（LAKALA）回调后到 -> 检测到订单已被 first 入账，自动按 LAKALA 原路退回第二笔！
        NotifyHttpAck ack2 = coordinator.handleNotify("LAKALA",
                new RawNotifyRequest((second.attemptNo() + "|5800|LKL_TX_002|66202611300002|4200009999").getBytes(StandardCharsets.UTF_8), Map.of(), Map.of(), "127.0.0.1"));
        assertThat(ack2.httpStatus()).isEqualTo(200);

        assertThat(aggChannel.refundCommands).hasSize(1);
        assertThat(aggChannel.refundCommands.getFirst().originAttemptNo()).isEqualTo(second.attemptNo());
        assertThat(aggChannel.refundCommands.getFirst().originLogNo()).isEqualTo("66202611300002");
        assertThat(aggChannel.refundCommands.getFirst().refundFen()).isEqualTo(5800L);
        assertThat(wechatDirect.refundCommands).isEmpty();

        String secondStatus = jdbc.sql("SELECT status FROM lr_payment_attempt WHERE attempt_no = ?")
                .param(second.attemptNo()).query(String.class).single();
        assertThat(secondStatus).isEqualTo("DUPLICATE_REFUNDED");
    }

    @Test
    void historicalOrderRefundStrictlyUsesOriginalWinningChannelEvenAfterRouteSwitched() {
        aggChannel.ready = true;
        store.saveConfig("LAKALA", new ChannelUpdateCommand(true, Map.of("merchantNo", "M822", "termNo", "T09"), Map.of("privateKeyPem", "K")), "admin");
        routing.saveRoutes(List.of(new RouteUpdateItem("WECHAT_MP", "WECHAT", "LAKALA", true, 10)), "admin");

        // 订单经 LAKALA 支付成功
        LaunchPaymentResult attempt = coordinator.launch(new LaunchPaymentCommand(
                "ORDER", "O20261130003", List.of("O20261130003"), "M2",
                PaymentTerminal.WECHAT_MP, PaymentMethod.WECHAT, false, 12800L,
                "欧洲多国 eSIM", "127.0.0.1", "https://pay.example.com", null, "oOpenId_123"));
        coordinator.handleNotify("LAKALA",
                new RawNotifyRequest((attempt.attemptNo() + "|12800|202611301101|66202611309999|42000088887777").getBytes(StandardCharsets.UTF_8), Map.of(), Map.of(), "127.0.0.1"));

        // 事后运营把 WECHAT_MP 路由切回 WECHAT_DIRECT
        routing.saveRoutes(List.of(new RouteUpdateItem("WECHAT_MP", "WECHAT", "WECHAT_DIRECT", true, 10)), "admin");

        // 发起售后原路退款：必须严格锁死原成功通道 LAKALA 及其 merchantNo/termNo/originLogNo！
        OriginalRefundOutcome refundOutcome = coordinator.refundOriginal(new OriginalRefundCommand(
                "O20261130003", 501L, null, "RF20261130001", 6400L, "半价退一卡", "127.0.0.1"));

        assertThat(refundOutcome.handledByAttempt()).isTrue();
        assertThat(refundOutcome.status()).isEqualTo(PaymentRefundStatus.SUCCEEDED);
        assertThat(refundOutcome.channelCode()).isEqualTo("LAKALA");
        assertThat(aggChannel.refundCommands).hasSize(1);
        ChannelRefundCommand captured = aggChannel.refundCommands.getFirst();
        assertThat(captured.merchantNo()).isEqualTo("M822");
        assertThat(captured.termNo()).isEqualTo("T09");
        assertThat(captured.originLogNo()).isEqualTo("66202611309999");
        assertThat(captured.refundFen()).isEqualTo(6400L);
        assertThat(wechatDirect.refundCommands).isEmpty();

        // 验证微信发货可取到 acc_trade_no
        PaymentAttemptRecord winner = coordinator.findSettledWinnerByOrderSn("O20261130003").orElseThrow();
        assertThat(winner.accTradeNo()).isEqualTo("42000088887777");
        assertThat(coordinator.resolveOrderSnForStatement("LAKALA", null, "66202611309999", null))
                .contains("O20261130003");
    }

    @Test
    void directPaidLaunchSettlesImmediatelyPersistsAuditFieldsAndRecordsClearFailureReasonWhenAdapterThrows() {
        store.saveConfig("MOCK", new ChannelUpdateCommand(true, Map.of(), Map.of()), "admin");
        routing.saveRoutes(List.of(new RouteUpdateItem("WECHAT_MP", "WECHAT", "MOCK", true, 10)), "admin");

        mockChannel.directPaidOnWechatMp = true;
        LaunchPaymentResult directRes = coordinator.launch(new LaunchPaymentCommand(
                "TRADE", "T20261201001", List.of("O20261201001"), "M_DEMO",
                PaymentTerminal.WECHAT_MP, PaymentMethod.WECHAT, false, 3990L,
                "亚洲 7天 eSIM", "127.0.0.1", "https://pay.example.com", null, null));

        assertThat(directRes.action()).isEqualTo(PaymentActionType.DIRECT);
        assertThat(settledOrderWinners.get("O20261201001")).isEqualTo(directRes.attemptNo());

        AttemptStatusView polled = coordinator.pollStatus(directRes.attemptNo(), "M_DEMO");
        assertThat(polled.paid()).isTrue();
        assertThat(polled.status()).isEqualTo("SUCCEEDED");
        assertThat(polled.orderSns()).containsExactly("O20261201001");

        PaymentAttemptRecord winner = coordinator.findSettledWinnerByOrderSn("O20261201001").orElseThrow();
        assertThat(winner.channelTradeNo()).isEqualTo("MOCK_TR_" + directRes.attemptNo());
        assertThat(winner.channelLogNo()).isEqualTo("66000000088888");
        assertThat(winner.accTradeNo()).isEqualTo("420000MOCK88888");

        OriginalRefundOutcome refund = coordinator.refundOriginal(new OriginalRefundCommand(
                "O20261201001", 601L, "LRF601", "RF20261201001", 3990L, "模拟退款", "127.0.0.1"));
        assertThat(refund.status()).isEqualTo(PaymentRefundStatus.SUCCEEDED);
        assertThat(mockChannel.refundCommands).hasSize(1);
        assertThat(mockChannel.refundCommands.getFirst().originLogNo()).isEqualTo("66000000088888");

        // 模拟适配器抛外层包装异常（外层 message 泛化而 cause 含真实根因）：fail_reason 须包含根因摘要
        mockChannel.launchError = new RuntimeException("支付业务异常，请稍后重试",
                new IllegalStateException("微信直连未配置 mpAppId"));
        assertThatThrownBy(() -> coordinator.launch(new LaunchPaymentCommand(
                "TRADE", "T20261201002", List.of("O20261201002"), "M_DEMO",
                PaymentTerminal.WECHAT_MP, PaymentMethod.WECHAT, false, 3990L,
                "亚洲 7天 eSIM", "127.0.0.1", "https://pay.example.com", null, null)))
                .isInstanceOf(RuntimeException.class);

        String failReason = jdbc.sql("SELECT fail_reason FROM lr_payment_attempt WHERE sn = 'T20261201002'")
                .query(String.class).single();
        assertThat(failReason).contains("mpAppId");
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now;

        MutableClock(Instant initial) {
            this.now = new AtomicReference<>(initial);
        }

        void advance(Duration d) {
            now.updateAndGet(t -> t.plus(d));
        }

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
            return now.get();
        }
    }

    private static final class StubGateway implements PaymentChannelAdapter {
        private final String code;
        private final String name;
        private final Set<PaymentMethod> methods;
        private final boolean simulated;
        boolean ready;
        boolean directPaidOnWechatMp;
        RuntimeException launchError;
        RemoteTradeState nextQueryState = RemoteTradeState.USER_PAYING;
        final AtomicInteger queryCalls = new AtomicInteger();
        final List<ChannelRefundCommand> refundCommands = new ArrayList<>();

        StubGateway(String code, String name, Set<PaymentMethod> methods, boolean simulated, boolean ready) {
            this.code = code;
            this.name = name;
            this.methods = methods;
            this.simulated = simulated;
            this.ready = ready;
        }

        @Override
        public String channelCode() {
            return code;
        }

        @Override
        public String displayName() {
            return name;
        }

        @Override
        public Set<PaymentMethod> supportedMethods() {
            return methods;
        }

        @Override
        public Set<PaymentTerminal> supportedTerminals() {
            return EnumSet.allOf(PaymentTerminal.class);
        }

        @Override
        public boolean isSimulated() {
            return simulated;
        }

        @Override
        public ChannelReadiness checkReadiness(ChannelRuntimeConfig config) {
            return ready ? ChannelReadiness.ok("就绪") : ChannelReadiness.notReady("通道密钥未就绪");
        }

        @Override
        public ProbeResult probe(ChannelRuntimeConfig config) {
            return new ProbeResult(ready, ready ? "OK" : "ERR", ready ? "连通" : "未就绪", Instant.now());
        }

        @Override
        public ChannelLaunchResult launch(ChannelRuntimeConfig config, ChannelLaunchCommand command) {
            if (launchError != null) {
                throw launchError;
            }
            if (directPaidOnWechatMp && command.terminal() == PaymentTerminal.WECHAT_MP) {
                return new ChannelLaunchResult(
                        "MOCK",
                        PaymentActionType.DIRECT,
                        Map.of(
                                "paid", true,
                                "tradeNo", "MOCK_TR_" + command.attemptNo(),
                                "logNo", "66000000088888",
                                "accTradeNo", "420000MOCK88888"),
                        "MOCK_MCH",
                        "MOCK_TERM",
                        null,
                        "MOCK_CNT_" + command.attemptNo(),
                        command.expireAt());
            }
            PaymentActionType action = command.terminal() == PaymentTerminal.WECHAT_MP
                    ? PaymentActionType.MP_PAY : PaymentActionType.QRCODE;
            return new ChannelLaunchResult(
                    "PREORDER",
                    action,
                    Map.of("codeUrl", "https://qr.example/" + command.attemptNo()),
                    config.configValue("merchantNo"),
                    config.configValue("termNo"),
                    config.configValue("subAppId"),
                    null,
                    command.expireAt());
        }

        @Override
        public ChannelQueryResult query(ChannelRuntimeConfig config, ChannelQueryCommand command) {
            queryCalls.incrementAndGet();
            return new ChannelQueryResult(
                    nextQueryState,
                    nextQueryState == RemoteTradeState.PAID ? 9900L : 0L,
                    "Q_TRADE_" + command.attemptNo(),
                    "66000000000001",
                    "42000011112222",
                    null,
                    Instant.parse("2026-11-30T08:00:05Z"),
                    "0",
                    "ok");
        }

        @Override
        public ChannelCloseResult close(ChannelRuntimeConfig config, ChannelCloseCommand command) {
            return new ChannelCloseResult(true, "closed");
        }

        @Override
        public ChannelNotifyResult parseAndVerifyNotify(ChannelRuntimeConfig config, RawNotifyRequest request) {
            String[] parts = new String(request.rawBody(), StandardCharsets.UTF_8).split("\\|");
            return new ChannelNotifyResult(
                    true,
                    true,
                    parts[0],
                    config.configValue("merchantNo"),
                    Long.parseLong(parts[1]),
                    parts[2],
                    parts[3],
                    parts[4],
                    null,
                    Instant.parse("2026-11-30T08:00:10Z"),
                    NotifyHttpAck.jsonOk("{\"code\":\"SUCCESS\",\"message\":\"执行成功\"}"),
                    null);
        }

        @Override
        public ChannelRefundResult refund(ChannelRuntimeConfig config, ChannelRefundCommand command) {
            refundCommands.add(command);
            return new ChannelRefundResult(PaymentRefundStatus.SUCCEEDED, "RF_CH_" + command.refundAttemptNo(), "66999999999999", null);
        }
    }
}
