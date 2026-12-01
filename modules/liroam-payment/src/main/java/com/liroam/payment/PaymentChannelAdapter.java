package com.liroam.payment;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 底层收单通道适配器 SPI（纯领域契约，与具体收单厂商及壳代码解耦）。
 */
public interface PaymentChannelAdapter {

    record ConfigFieldSpec(String key, String label, boolean secret, boolean required, String placeholder) {
    }

    record ChannelRuntimeConfig(
            String channelCode,
            boolean enabled,
            Map<String, String> config,
            Map<String, String> secrets) {

        public String configValue(String key) {
            return config == null ? null : config.get(key);
        }

        public String secretValue(String key) {
            return secrets == null ? null : secrets.get(key);
        }
    }

    record ChannelReadiness(boolean ready, String message) {
        public static ChannelReadiness ok(String message) {
            return new ChannelReadiness(true, message);
        }

        public static ChannelReadiness notReady(String message) {
            return new ChannelReadiness(false, message);
        }
    }

    record ProbeResult(boolean ready, String code, String message, Instant checkedAt) {
    }

    record ChannelLaunchCommand(
            String attemptNo,
            String orderType,
            String sn,
            List<String> orderSns,
            String memberId,
            PaymentTerminal terminal,
            PaymentMethod paymentMethod,
            long amountFen,
            String subject,
            String clientIp,
            String notifyUrl,
            String returnUrl,
            String openId,
            String subAppIdOverride,
            Instant expireAt) {
    }

    record ChannelLaunchResult(
            String launchMode,
            PaymentActionType action,
            Map<String, Object> payload,
            String merchantNo,
            String termNo,
            String subAppId,
            String counterOrderNo,
            Instant expireAt) {
    }

    record ChannelQueryCommand(
            String attemptNo,
            String launchMode,
            String merchantNo,
            String termNo,
            String counterOrderNo) {
    }

    enum RemoteTradeState {
        NOT_FOUND,
        USER_PAYING,
        PAID,
        CLOSED,
        FAILED
    }

    record ChannelQueryResult(
            RemoteTradeState state,
            long paidFen,
            String channelTradeNo,
            String channelLogNo,
            String accTradeNo,
            String counterOrderNo,
            Instant paidAt,
            String rawCode,
            String rawMessage) {
    }

    record ChannelCloseCommand(
            String attemptNo,
            String launchMode,
            String merchantNo,
            String termNo,
            String counterOrderNo) {
    }

    record ChannelCloseResult(boolean closed, String message) {
    }

    record RawNotifyRequest(
            byte[] rawBody,
            Map<String, String> headers,
            Map<String, String> queryOrFormParams,
            String remoteIp) {
    }

    record NotifyHttpAck(int httpStatus, String contentType, String body) {
        public static NotifyHttpAck jsonOk(String body) {
            return new NotifyHttpAck(200, "application/json;charset=UTF-8", body);
        }

        public static NotifyHttpAck jsonUnauthorized(String body) {
            return new NotifyHttpAck(401, "application/json;charset=UTF-8", body);
        }

        public static NotifyHttpAck textOk(String body) {
            return new NotifyHttpAck(200, "text/plain;charset=UTF-8", body);
        }
    }

    record ChannelNotifyResult(
            boolean signatureVerified,
            boolean paidSuccess,
            String attemptNo,
            String merchantNo,
            long paidFen,
            String channelTradeNo,
            String channelLogNo,
            String accTradeNo,
            String counterOrderNo,
            Instant paidAt,
            NotifyHttpAck ack,
            String rejectReason) {
    }

    record ChannelRefundCommand(
            String refundAttemptNo,
            String originAttemptNo,
            String liOrderSn,
            String merchantNo,
            String termNo,
            String originTradeNo,
            String originLogNo,
            long originPaidFen,
            long refundFen,
            String reason,
            String requestIp) {
    }

    record ChannelRefundResult(
            PaymentRefundStatus status,
            String channelRefundNo,
            String channelRefundLogNo,
            String errorMessage) {
    }

    /**
     * 对账单行：orderSn 若账单直接给出则填；否则填 attemptNo（商户请求单号）或 channelLogNo（14位对账流水号）由对账服务反查。
     */
    record StatementRow(
            String orderSn,
            String attemptNo,
            String channelLogNo,
            String channelTradeNo,
            long amountFen) {
    }

    String channelCode();

    String displayName();

    Set<PaymentMethod> supportedMethods();

    Set<PaymentTerminal> supportedTerminals();

    default boolean isSimulated() {
        return false;
    }

    default List<ConfigFieldSpec> configFields() {
        return List.of();
    }

    ChannelReadiness checkReadiness(ChannelRuntimeConfig config);

    default ChannelReadiness checkTerminalReadiness(
            PaymentTerminal terminal,
            PaymentMethod method,
            ChannelRuntimeConfig config) {
        return checkReadiness(config);
    }

    ProbeResult probe(ChannelRuntimeConfig config);

    ChannelLaunchResult launch(ChannelRuntimeConfig config, ChannelLaunchCommand command);

    ChannelQueryResult query(ChannelRuntimeConfig config, ChannelQueryCommand command);

    ChannelCloseResult close(ChannelRuntimeConfig config, ChannelCloseCommand command);

    ChannelNotifyResult parseAndVerifyNotify(ChannelRuntimeConfig config, RawNotifyRequest request);

    ChannelRefundResult refund(ChannelRuntimeConfig config, ChannelRefundCommand command);

    default List<StatementRow> parseStatementCsv(String csvContent) {
        return StatementCsvFormats.parseStandard(csvContent);
    }
}
