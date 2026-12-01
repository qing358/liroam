package com.liroam.payment.mock;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.liroam.payment.PaymentActionType;
import com.liroam.payment.PaymentChannelAdapter.ChannelLaunchCommand;
import com.liroam.payment.PaymentChannelAdapter.ChannelLaunchResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelNotifyResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelQueryCommand;
import com.liroam.payment.PaymentChannelAdapter.ChannelQueryResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelRefundCommand;
import com.liroam.payment.PaymentChannelAdapter.ChannelRefundResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelRuntimeConfig;
import com.liroam.payment.PaymentChannelAdapter.ProbeResult;
import com.liroam.payment.PaymentChannelAdapter.RawNotifyRequest;
import com.liroam.payment.PaymentChannelAdapter.RemoteTradeState;
import com.liroam.payment.PaymentMethod;
import com.liroam.payment.PaymentRefundStatus;
import com.liroam.payment.PaymentTerminal;

import tools.jackson.databind.json.JsonMapper;

class MockPaymentChannelAdapterTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void mockAdapterSupportsEndToEndSimulatedLaunchNotifyAndRefundInDevTest() {
        MockPaymentChannelAdapter adapter = new MockPaymentChannelAdapter(jsonMapper);
        ChannelRuntimeConfig cfg = new ChannelRuntimeConfig("MOCK", true, Map.of(), Map.of());

        ProbeResult probe = adapter.probe(cfg);
        assertThat(probe.ready()).isTrue();

        ChannelLaunchResult pcOut = adapter.launch(cfg, new ChannelLaunchCommand(
                "PA_MOCK_001", "ORDER", "O_MOCK_1", List.of("O_MOCK_1"), "M1",
                PaymentTerminal.PC, PaymentMethod.WECHAT, 1990L, "测试套餐",
                "127.0.0.1", null, null, null, null, Instant.now().plusSeconds(600)));
        assertThat(pcOut.action()).isEqualTo(PaymentActionType.QRCODE);
        assertThat(pcOut.payload()).containsKey("codeUrl");

        byte[] notifyBody = """
                {"attemptNo":"PA_MOCK_001","paid":true,"amountFen":1990}
                """.getBytes(StandardCharsets.UTF_8);
        ChannelNotifyResult notify = adapter.parseAndVerifyNotify(
                cfg, new RawNotifyRequest(notifyBody, Map.of(), Map.of(), "127.0.0.1"));
        assertThat(notify.signatureVerified()).isTrue();
        assertThat(notify.paidSuccess()).isTrue();
        assertThat(notify.attemptNo()).isEqualTo("PA_MOCK_001");
        assertThat(notify.paidFen()).isEqualTo(1990L);

        ChannelRefundResult refund = adapter.refund(cfg, new ChannelRefundCommand(
                "PR_MOCK_001", "PA_MOCK_001", "O_MOCK_1", "MOCK_MCH", "MOCK_TERM",
                "MOCK_TR_001", "66000000000001", 1990L, 1990L, "测试退款", "127.0.0.1"));
        assertThat(refund.status()).isEqualTo(PaymentRefundStatus.SUCCEEDED);
    }

    @Test
    void wechatMpLaunchDefaultsToDirectImmediatePaidWithoutFakeWxRequestPayment() {
        MockPaymentChannelAdapter adapter = new MockPaymentChannelAdapter(jsonMapper);
        ChannelRuntimeConfig cfg = new ChannelRuntimeConfig("MOCK", true, Map.of(), Map.of());

        ChannelLaunchResult mpOut = adapter.launch(cfg, new ChannelLaunchCommand(
                "LPA261201073000ABCDE", "TRADE", "T_MOCK_MP_1", List.of("O_MOCK_MP_1"), "M_DEMO",
                PaymentTerminal.WECHAT_MP, PaymentMethod.WECHAT, 2990L, "日本 5天 eSIM",
                "127.0.0.1", null, null, null, null, Instant.now().plusSeconds(600)));

        assertThat(mpOut.action()).isEqualTo(PaymentActionType.DIRECT);
        assertThat(mpOut.payload())
                .containsEntry("paid", true)
                .containsEntry("tradeNo", "MOCK_TR_LPA261201073000ABCDE")
                .containsKey("logNo")
                .containsKey("accTradeNo");

        ChannelQueryResult queried = adapter.query(cfg, new ChannelQueryCommand(
                "LPA261201073000ABCDE", mpOut.launchMode(), mpOut.merchantNo(), mpOut.termNo(), mpOut.counterOrderNo()));
        assertThat(queried.state()).isEqualTo(RemoteTradeState.PAID);
        assertThat(queried.paidFen()).isEqualTo(2990L);
    }

    @Test
    void mockAutoConfigurationNeverRegistersBeanUnderProdProfile() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(LiroamPaymentMockAutoConfiguration.class))
                .withBean(JsonMapper.class, () -> jsonMapper);

        runner.withPropertyValues("spring.profiles.active=dev")
                .run(ctx -> assertThat(ctx).hasSingleBean(MockPaymentChannelAdapter.class));

        runner.withPropertyValues("spring.profiles.active=prod")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(MockPaymentChannelAdapter.class));
    }
}
