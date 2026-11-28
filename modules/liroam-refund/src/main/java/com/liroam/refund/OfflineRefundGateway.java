package com.liroam.refund;

import java.util.Optional;

/** 未装商城壳（只跑自研模块）时的原路退款：一律失败转人工，运营在支付平台手工退款后确认已退。 */
public class OfflineRefundGateway implements ShellRefundGateway {

    @Override
    public Result refund(long refundCaseId, String orderSn, String orderItemSn, long amountFen, String reason) {
        return new Result(Outcome.FAILED, "未接入商城支付，请在支付平台手工退款后确认已退");
    }

    @Override
    public Optional<Result> progress(long refundCaseId) {
        return Optional.empty();
    }
}
