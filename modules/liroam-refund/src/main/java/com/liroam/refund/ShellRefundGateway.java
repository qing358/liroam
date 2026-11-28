package com.liroam.refund;

import java.util.Optional;

/**
 * 原路退款端口（计划 K6）：退款单的钱交给商城壳按订单原支付方式退回，实现在 shell-bridge。
 * 幂等键 = 退款单 id：同一退款单已提交过就只返回进度，不再向支付渠道发第二次退款。
 */
public interface ShellRefundGateway {

    enum Outcome {
        /** 钱已退回（余额即时到账、支付宝同步成功、微信回调成功）。 */
        SUCCEEDED,
        /** 已提交，等支付渠道回调。 */
        PENDING,
        /** 没退成或结果不明，转人工核对；不自动重试。 */
        FAILED
    }

    record Result(Outcome outcome, String detail) {
    }

    /** 提交原路退款；已提交过则等同 {@link #progress}。 */
    Result refund(long refundCaseId, String orderSn, String orderItemSn, long amountFen, String reason);

    /** 已提交退款的进度；从未提交（或提交时整体回滚）为空。 */
    Optional<Result> progress(long refundCaseId);
}
