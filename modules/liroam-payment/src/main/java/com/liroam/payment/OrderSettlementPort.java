package com.liroam.payment;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 支付尝试单只读快照与订单入账端口（由 shell-bridge 实现）。
 */
public interface OrderSettlementPort {

    enum SettlementOutcome {
        SETTLED_WINNER,
        ALREADY_SETTLED_SAME_ATTEMPT,
        ALREADY_PAID_BY_OTHER,
        ORDER_CANCELLED
    }

    record PaymentAttemptRecord(
            long id,
            String attemptNo,
            String orderType,
            String sn,
            String liOrderSn,
            List<String> orderSns,
            String memberId,
            PaymentTerminal terminal,
            PaymentMethod paymentMethod,
            String channelCode,
            String merchantNo,
            String termNo,
            String subAppId,
            String launchMode,
            PaymentActionType action,
            Map<String, Object> launchPayload,
            long amountFen,
            PaymentAttemptStatus status,
            String channelTradeNo,
            String channelLogNo,
            String accTradeNo,
            String counterOrderNo,
            boolean settledOrderWinner,
            Instant lastQueriedAt,
            Instant paidAt,
            Instant expireAt) {
    }

    SettlementOutcome settlePaid(PaymentAttemptRecord attempt);
}
