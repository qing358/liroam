package com.liroam.refund;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/** 退款节拍：推进待发起与退款中的原路退款。只在 {@code liroam.worker.enabled=true} 的进程注册；多实例同开也安全（发起在行锁内抢占）。 */
public class RefundSchedules {

    private static final Logger log = LoggerFactory.getLogger(RefundSchedules.class);

    private final RefundCases cases;
    private final int batch;

    public RefundSchedules(RefundCases cases, int batch) {
        this.cases = cases;
        this.batch = batch;
    }

    @Scheduled(initialDelayString = "${liroam.worker.refund.initial-delay:PT30S}", fixedDelayString = "${liroam.worker.refund.interval:PT1M}")
    public void settle() {
        try {
            cases.settleDue(batch);
        } catch (RuntimeException e) {
            log.error("退款节拍本轮失败，下轮重试", e);
        }
    }
}
