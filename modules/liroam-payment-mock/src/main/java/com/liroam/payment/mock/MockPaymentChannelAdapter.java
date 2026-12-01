package com.liroam.payment.mock;

import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.liroam.common.safety.Simulated;
import com.liroam.payment.BuiltInChannels;
import com.liroam.payment.PaymentActionType;
import com.liroam.payment.PaymentChannelAdapter;
import com.liroam.payment.PaymentMethod;
import com.liroam.payment.PaymentRefundStatus;
import com.liroam.payment.PaymentTerminal;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Simulated
public class MockPaymentChannelAdapter implements PaymentChannelAdapter {

    private static final String MOCK_MERCHANT = "MOCK_MCH_001";
    private static final String MOCK_TERM = "MOCK_TERM_01";

    private final JsonMapper jsonMapper;
    private final Map<String, SimulatedOrder> simulatedOrders = new ConcurrentHashMap<>();

    public MockPaymentChannelAdapter(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public String channelCode() {
        return BuiltInChannels.MOCK;
    }

    @Override
    public String displayName() {
        return "模拟收单通道(仅开发测试)";
    }

    @Override
    public Set<PaymentMethod> supportedMethods() {
        return EnumSet.of(PaymentMethod.WECHAT, PaymentMethod.ALIPAY, PaymentMethod.UNIONPAY);
    }

    @Override
    public Set<PaymentTerminal> supportedTerminals() {
        return EnumSet.allOf(PaymentTerminal.class);
    }

    @Override
    public boolean isSimulated() {
        return true;
    }

    @Override
    public ChannelReadiness checkReadiness(ChannelRuntimeConfig config) {
        return ChannelReadiness.ok("本地模拟收单通道已就绪（仅 dev/test 可用）");
    }

    @Override
    public ProbeResult probe(ChannelRuntimeConfig config) {
        return new ProbeResult(true, "MOCK_OK", "模拟收单通道自检正常", Instant.now());
    }

    @Override
    public ChannelLaunchResult launch(ChannelRuntimeConfig config, ChannelLaunchCommand command) {
        Instant expireAt = command.expireAt() != null ? command.expireAt() : Instant.now().plusSeconds(900);
        String mpMode = config != null ? config.configValue("mpLaunchMode") : null;

        PaymentActionType action;
        Map<String, Object> payload = new LinkedHashMap<>();
        if (command.terminal() == PaymentTerminal.WECHAT_MP && !"MP_PAY".equalsIgnoreCase(mpMode)) {
            String suffix = tailDigits(command.attemptNo(), 10);
            String tradeNo = "MOCK_TR_" + command.attemptNo();
            String logNo = "6600" + suffix;
            String accTradeNo = "420000MOCK" + suffix;
            simulatedOrders.put(command.attemptNo(), new SimulatedOrder(command.amountFen(), RemoteTradeState.PAID));
            action = PaymentActionType.DIRECT;
            payload.put("paid", true);
            payload.put("tradeNo", tradeNo);
            payload.put("logNo", logNo);
            payload.put("accTradeNo", accTradeNo);
        } else if (command.terminal() == PaymentTerminal.WECHAT_MP) {
            simulatedOrders.put(command.attemptNo(), new SimulatedOrder(command.amountFen(), RemoteTradeState.USER_PAYING));
            action = PaymentActionType.MP_PAY;
            payload.put("appId", "wx_mock_appid");
            payload.put("timeStamp", String.valueOf(Instant.now().getEpochSecond()));
            payload.put("nonceStr", "mockNonce123456");
            payload.put("package", "prepay_id=mock_" + command.attemptNo());
            payload.put("signType", "RSA");
            payload.put("paySign", "MOCK_SIGN_" + command.attemptNo());
        } else if (command.terminal() == PaymentTerminal.PC) {
            simulatedOrders.put(command.attemptNo(), new SimulatedOrder(command.amountFen(), RemoteTradeState.USER_PAYING));
            action = PaymentActionType.QRCODE;
            payload.put("codeUrl", "https://mock-pay.liroam.local/qr/" + command.attemptNo());
        } else {
            simulatedOrders.put(command.attemptNo(), new SimulatedOrder(command.amountFen(), RemoteTradeState.USER_PAYING));
            action = PaymentActionType.REDIRECT;
            payload.put("url", "https://mock-pay.liroam.local/h5/" + command.attemptNo());
        }

        return new ChannelLaunchResult(
                "MOCK",
                action,
                payload,
                MOCK_MERCHANT,
                MOCK_TERM,
                null,
                "MOCK_CNT_" + command.attemptNo(),
                expireAt);
    }

    @Override
    public ChannelQueryResult query(ChannelRuntimeConfig config, ChannelQueryCommand command) {
        SimulatedOrder order = simulatedOrders.get(command.attemptNo());
        if (order == null) {
            return new ChannelQueryResult(RemoteTradeState.NOT_FOUND, 0L, null, null, null, null, null, "404", "未找到模拟单");
        }
        String suffix = tailDigits(command.attemptNo(), 10);
        String logNo = "6600" + suffix;
        String tradeNo = "MOCK_TR_" + command.attemptNo();
        String accNo = "420000MOCK" + suffix;
        return new ChannelQueryResult(
                order.state(),
                order.state() == RemoteTradeState.PAID ? order.amountFen() : 0L,
                tradeNo,
                logNo,
                accNo,
                null,
                order.state() == RemoteTradeState.PAID ? Instant.now() : null,
                "000000",
                "OK");
    }

    @Override
    public ChannelCloseResult close(ChannelRuntimeConfig config, ChannelCloseCommand command) {
        simulatedOrders.computeIfPresent(command.attemptNo(), (k, v) -> new SimulatedOrder(v.amountFen(), RemoteTradeState.CLOSED));
        return new ChannelCloseResult(true, "已关闭模拟预下单");
    }

    @Override
    public ChannelNotifyResult parseAndVerifyNotify(ChannelRuntimeConfig config, RawNotifyRequest request) {
        try {
            JsonNode node = jsonMapper.readTree(request.rawBody());
            String attemptNo = node.path("attemptNo").asText(node.path("out_trade_no").asText(null));
            if (attemptNo == null || attemptNo.isBlank()) {
                return new ChannelNotifyResult(
                        false, false, null, null, 0L, null, null, null, null, null,
                        NotifyHttpAck.jsonUnauthorized("{\"code\":\"FAIL\",\"message\":\"missing attemptNo\"}"),
                        "缺少 attemptNo");
            }
            boolean paid = !node.has("paid") || node.path("paid").asBoolean(true);
            long amountFen = node.path("amountFen").asLong(node.path("total_amount").asLong(0L));
            String suffix = tailDigits(attemptNo, 10);
            String logNo = node.path("logNo").asText("6600" + suffix);
            String tradeNo = node.path("tradeNo").asText("MOCK_TR_" + attemptNo);
            String accTradeNo = node.path("accTradeNo").asText("420000MOCK" + suffix);

            if (paid) {
                simulatedOrders.put(attemptNo, new SimulatedOrder(amountFen, RemoteTradeState.PAID));
            }
            return new ChannelNotifyResult(
                    true,
                    paid,
                    attemptNo,
                    MOCK_MERCHANT,
                    amountFen,
                    tradeNo,
                    logNo,
                    accTradeNo,
                    null,
                    paid ? Instant.now() : null,
                    NotifyHttpAck.jsonOk("{\"code\":\"SUCCESS\",\"message\":\"执行成功\"}"),
                    null);
        } catch (RuntimeException e) {
            return new ChannelNotifyResult(
                    false, false, null, null, 0L, null, null, null, null, null,
                    NotifyHttpAck.jsonUnauthorized("{\"code\":\"FAIL\",\"message\":\"invalid json\"}"),
                    e.getMessage());
        }
    }

    @Override
    public ChannelRefundResult refund(ChannelRuntimeConfig config, ChannelRefundCommand command) {
        String suffix = tailDigits(command.refundAttemptNo(), 10);
        return new ChannelRefundResult(
                PaymentRefundStatus.SUCCEEDED,
                "MOCK_RF_" + command.refundAttemptNo(),
                "6699" + suffix,
                null);
    }

    private static String tailDigits(String input, int length) {
        String digits = input == null ? "" : input.replaceAll("\\D+", "");
        if (digits.length() >= length) {
            return digits.substring(digits.length() - length);
        }
        return "0".repeat(length - digits.length()) + digits;
    }

    private record SimulatedOrder(long amountFen, RemoteTradeState state) {
    }
}
