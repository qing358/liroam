package com.liroam.refund;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.liroam.common.ops.OpsAlert;
import com.liroam.common.web.UserFacingException;
import com.liroam.refund.RefundFixture.RefundCall;
import com.liroam.refund.RefundFixture.Reversal;
import com.liroam.refund.ShellRefundGateway.Outcome;
import com.liroam.refund.ShellRefundGateway.Result;

/**
 * K6 原路退回：批准且卡动作落定 → 退款中（REFUNDING）→ 渠道确认 → DONE（佣金冲正只在此刻）；
 * 渠道失败 / 无快照 / 提交后无下文 → 人工待办 REFUND_FAILED，人工重试或确认已退作兜底。
 */
class OriginalRefundTest {

    private static RefundFixture f;
    private static final String OP = "manager:admin";

    @BeforeAll
    static void start() {
        f = RefundFixture.start("refund_original");
    }

    @AfterAll
    static void stop() {
        f.close();
    }

    @BeforeEach
    void reset() {
        f.reset();
    }

    /** 已交码未激活的卡，行实付 1200 分，申请退款（需人工审核）。 */
    private long appliedCase(String order) {
        long card = f.deliveredA(order, "m1");
        f.snapshotOfLine(f.lineOfCard(card), 1200);
        return f.cases.apply(card, null, "m1", null).id();
    }

    private long openFailedTasks(long caseId) {
        return f.h.count("lr_manual_task WHERE kind = 'REFUND_FAILED' AND ref_type = 'REFUND_CASE' AND ref_id = ? AND status = 'OPEN'",
                Long.toString(caseId));
    }

    @Test
    void approvedRefundStaysRefundingUntilChannelConfirms_thenDoneOnceWithCommissionReversal() {
        f.gateway.next = new Result(Outcome.PENDING, null);
        long id = appliedCase("O-P1");
        f.cases.approve(id, OP);
        f.h.drain();

        RefundCaseView refunding = f.cases.settle(id);

        assertThat(refunding).extracting(RefundCaseView::status, RefundCaseView::statusText).containsExactly("REFUNDING", "退款中");
        assertThat(f.gateway.calls).containsExactly(new RefundCall(id, "O-P1", "O-P1-1", 1200));
        assertThat(f.reversal.calls).as("钱没到账不冲佣金").isEmpty();
        assertThat(f.cases.settle(id).status()).as("重复推进不重复退").isEqualTo("REFUNDING");

        f.gateway.callback(id, Outcome.SUCCEEDED, "R-1");
        assertThat(f.cases.settleDue(10)).isEqualTo(1);

        assertThat(f.cases.view(id)).extracting(RefundCaseView::status, RefundCaseView::statusText).containsExactly("DONE", "已退款");
        assertThat(f.reversal.calls).containsExactly(new Reversal(id, "O-P1-1", 1200, 1200));
        assertThat(f.cases.settleDue(10)).as("重复回调不重复收尾").isZero();
        assertThat(f.gateway.calls).hasSize(1);
        assertThat(f.reversal.calls).hasSize(1);
    }

    @Test
    void channelFailureOpensManualTask_retrySucceeds() {
        f.gateway.next = new Result(Outcome.FAILED, "余额退款失败: 数据库死锁");
        long id = appliedCase("O-F1");
        f.cases.approve(id, OP);
        f.h.drain();

        RefundCaseView failed = f.cases.settle(id);

        assertThat(failed.status()).isEqualTo("REFUNDING");
        assertThat(openFailedTasks(id)).isEqualTo(1);
        assertThat(f.cases.page("REFUNDING", 1, 10).records().getFirst().refundError()).isEqualTo("余额退款失败: 数据库死锁");
        assertThat(f.cases.settleDue(10)).as("失败的不自动重试").isZero();
        assertThat(f.gateway.calls).hasSize(1);

        f.gateway.next = new Result(Outcome.SUCCEEDED, null);
        RefundCaseView retried = f.cases.retryRefund(id, OP);

        assertThat(retried.status()).isEqualTo("DONE");
        assertThat(f.gateway.calls).hasSize(2);
        assertThat(openFailedTasks(id)).as("重试成功关待办").isZero();
        assertThat(f.cases.page("DONE", 1, 10).records().getFirst().refundError()).isNull();
    }

    @Test
    void manualCompleteIsOnlyAFallbackForFailedRefunds() {
        f.gateway.next = new Result(Outcome.PENDING, null);
        long pending = appliedCase("O-M1");
        f.cases.approve(pending, OP);
        f.h.drain();
        f.cases.settle(pending);

        assertThatThrownBy(() -> f.cases.complete(pending, OP)).isInstanceOf(UserFacingException.class)
                .hasMessage("这笔退款正在原路退回，不能手工完成");
        assertThatThrownBy(() -> f.cases.retryRefund(pending, OP)).isInstanceOf(UserFacingException.class)
                .hasMessage("这笔退款正在原路退回，不用重试");

        long executing = appliedCase("O-M2");
        f.cases.approve(executing, OP);
        assertThatThrownBy(() -> f.cases.complete(executing, OP)).isInstanceOf(UserFacingException.class)
                .hasMessage("这笔退款退款处理中，不能完成");

        f.gateway.next = new Result(Outcome.FAILED, "支付宝退款失败：交易不存在");
        long failed = appliedCase("O-M3");
        f.cases.approve(failed, OP);
        f.h.drain();
        f.cases.settle(failed);

        RefundCaseView done = f.cases.complete(failed, OP);

        assertThat(done.status()).isEqualTo("DONE");
        assertThat(openFailedTasks(failed)).isZero();
        assertThat(f.reversal.calls).extracting(Reversal::refundCaseId).containsExactly(failed);
        assertThat(f.h.count("lr_audit_log WHERE action = 'REFUND_COMPLETE_MANUAL' AND target_id = ?", Long.toString(failed))).isEqualTo(1);
    }

    @Test
    void noSnapshotNeverCallsChannelAndGoesToManual() {
        long card = f.deliveredA("O-N1", "m1");
        long id = f.cases.apply(card, null, "m1", null).id();
        f.cases.approve(id, OP);
        f.h.drain();

        f.cases.settle(id);

        assertThat(f.gateway.calls).isEmpty();
        assertThat(openFailedTasks(id)).isEqualTo(1);
        assertThat(f.cases.page("REFUNDING", 1, 10).records().getFirst().refundError()).isEqualTo("没有订单实付快照，请核对金额后在支付平台手工退款");
    }

    @Test
    void settleDuePicksUpApprovedCasesOnceCardActionSettles() {
        long id = appliedCase("O-S1");
        assertThat(f.cases.approve(id, OP).status()).isEqualTo("EXECUTING");
        assertThat(f.cases.settleDue(10)).as("停卡还没执行").isZero();

        f.h.drain();

        assertThat(f.cases.settleDue(10)).isEqualTo(1);
        assertThat(f.cases.view(id).status()).isEqualTo("DONE");
    }

    @Test
    void submittedButNoTraceAfterGraceGoesToManual() {
        long id = appliedCase("O-G1");
        f.cases.approve(id, OP);
        f.h.drain();
        f.h.jdbc.update("UPDATE lr_refund_case SET status = 'REFUNDING', refund_requested_at = ? WHERE id = ?",
                com.liroam.common.time.UtcColumns.toColumn(f.h.clock.instant().minus(Duration.ofMinutes(30))), id);

        assertThat(f.cases.settleDue(10)).isZero();

        assertThat(openFailedTasks(id)).isEqualTo(1);
        assertThat(f.cases.page("REFUNDING", 1, 10).records().getFirst().refundError()).isEqualTo("退款提交后没有结果，请在支付平台核对");
    }

    @Test
    void alertsForFailedAndLongPendingRefunds() {
        RefundAlerts alerts = new RefundAlerts(f.h.bean(org.springframework.jdbc.core.simple.JdbcClient.class), f.h.bean(com.liroam.common.setting.Settings.class));
        f.gateway.next = new Result(Outcome.FAILED, "x");
        long failed = appliedCase("O-A1");
        f.cases.approve(failed, OP);
        f.h.drain();
        f.cases.settle(failed);
        f.gateway.next = new Result(Outcome.PENDING, null);
        long pending = appliedCase("O-A2");
        f.cases.approve(pending, OP);
        f.h.drain();
        f.cases.settle(pending);

        assertThat(alerts.check(f.h.clock.instant())).extracting(OpsAlert::code, OpsAlert::count).containsExactly(org.assertj.core.groups.Tuple
                .tuple("REFUND_FAILED", 1L));
        assertThat(alerts.check(f.h.clock.instant().plus(Duration.ofHours(25)))).extracting(OpsAlert::code)
                .containsExactly("REFUND_FAILED", "REFUND_PENDING_STALE");
    }
}
