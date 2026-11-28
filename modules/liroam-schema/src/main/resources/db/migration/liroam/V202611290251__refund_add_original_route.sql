-- K6 原路退回：批准后进入 REFUNDING（退款中），钱由壳支付插件按原支付方式退回，渠道确认后 DONE。
-- refund_requested_at：最近一次向壳提交原路退款的时间（UTC）；refund_error：原路退款失败原因，非空 = 已转人工待办 REFUND_FAILED。
ALTER TABLE lr_refund_case
    ADD COLUMN refund_requested_at DATETIME(3) NULL AFTER status_request,
    ADD COLUMN refund_error VARCHAR(255) NULL AFTER refund_requested_at,
    ADD KEY idx_refund_case_status (status, id);
