package com.liroam.refund;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.support.TransactionOperations;

import com.liroam.common.audit.AuditLog;
import com.liroam.common.setting.Settings;
import com.liroam.common.state.StateMachine;
import com.liroam.common.time.UtcColumns;
import com.liroam.common.web.PageResult;
import com.liroam.common.web.UserFacingException;
import com.liroam.fulfillment.DisplayTime;
import com.liroam.fulfillment.card.CardActions;
import com.liroam.fulfillment.card.CardActions.PoolDisposition;
import com.liroam.fulfillment.card.CardActions.RefundEnd;
import com.liroam.fulfillment.card.CardActions.StatusRequest;
import com.liroam.fulfillment.card.CardViewProjector;
import com.liroam.fulfillment.poll.CardRefresh;
import com.liroam.fulfillment.state.CardAssetStatus;
import com.liroam.fulfillment.state.CardPlanStatus;
import com.liroam.fulfillment.task.ManualTasks;
import com.liroam.refund.RefundRules.CardAction;
import com.liroam.refund.RefundRules.Decision;
import com.liroam.refund.RefundRules.Rule;
import com.liroam.refund.RefundRules.TargetType;
import com.liroam.supplier.spi.SupplierCapabilities.StatusOp;

/**
 * 退款单（domain-design §9.1，P2 从「我的卡」直接发起，不经壳售后）：
 * 申请 = 按需刷新 → 按规则给建议 → 卡冻结 → HELD；批准 = 按规则做卡动作 → EXECUTING；驳回 = 解冻 → RELEASED；
 * 卡动作落定 → 经 {@link ShellRefundGateway} 原路退款 → REFUNDING（退款中）；渠道确认 = 卡/套餐收尾 → 履约行推进 → 佣金冲正 → DONE。
 * 原路退款失败 / 无订单实付快照 / 提交后无结果 → 记失败原因 + 人工待办 {@code REFUND_FAILED}，不自动重试；
 * 运营核对支付平台后重试，或在支付平台手工退款后「确认已退」。卡写入一律经 {@link CardActions}。
 */
public class RefundCases {

    public enum Status {
        HELD, APPROVED, EXECUTING, REFUNDING, DONE, RELEASED;

        public static final StateMachine<Status> MACHINE = StateMachine.of(Status.class)
                .allow(HELD, APPROVED, RELEASED)
                .allow(APPROVED, EXECUTING)
                .allow(EXECUTING, REFUNDING)
                .allow(REFUNDING, DONE)
                .build();
    }

    public static final String AUTO_REVIEWER = "system:auto_review";
    public static final String ORIGINAL_REFUND = "system:original_refund";

    private static final Logger log = LoggerFactory.getLogger(RefundCases.class);
    private static final String SOURCE = "DIRECT";
    private static final String REF_TYPE = "REFUND_CASE";
    private static final Set<Status> ACTIVE = EnumSet.of(Status.HELD, Status.APPROVED, Status.EXECUTING, Status.REFUNDING);
    /** 提交原路退款后这么久仍查不到壳退款记录，视为提交没落地（进程中断等），转人工。 */
    private static final Duration SUBMIT_GRACE = Duration.ofMinutes(10);
    static final String NO_SNAPSHOT_ERROR = "没有订单实付快照，请核对金额后在支付平台手工退款";
    static final String NO_TRACE_ERROR = "退款提交后没有结果，请在支付平台核对";
    private static final Set<CardAssetStatus> BEFORE_UPSTREAM = EnumSet.of(CardAssetStatus.CREATED, CardAssetStatus.ALLOCATED,
            CardAssetStatus.EXCEPTION);

    private record CardTarget(long id, String cardNo, String ownerMemberId, CardAssetStatus status, boolean refundHold, int unitSeq,
            String sourceType, String sourceLineRef, int qty) {
    }

    private record PlanTarget(long id, long cardAssetId, String kind, CardPlanStatus status, String sourceType, String sourceLineRef) {
    }

    private record CaseRow(long id, TargetType targetType, long cardAssetId, Long cardPlanId, String cardStateAtApply, Decision decision,
            Status status, long refundFen, long paidFen, String refundBasis, String reason, String appliedBy, String decidedBy, CardAction cardAction,
            PoolDisposition poolAction, boolean reverseCommission, StatusRequest statusRequest, LocalDateTime refundRequestedAt, String refundError,
            int version, LocalDateTime createdAt, String ownerMemberId, String cardNo, String sourceLineRef, String orderSn) {
    }

    private static final String CARD_TARGET = """
            SELECT c.id, c.card_no, c.owner_member_id, c.status, c.refund_hold, c.unit_seq, l.source_type, l.source_line_ref, l.qty
              FROM lr_card_asset c JOIN lr_fulfillment_line l ON l.id = c.fulfillment_line_id
             WHERE c.id = ?
            """;
    private static final String PLAN_TARGET = """
            SELECT p.id, p.card_asset_id, p.kind, p.status, l.source_type, l.source_line_ref
              FROM lr_card_plan p JOIN lr_fulfillment_line l ON l.id = p.fulfillment_line_id
             WHERE p.id = ?
            """;
    private static final String CASE_SELECT = """
            SELECT rc.id, rc.target_type, rc.card_asset_id, rc.card_plan_id, rc.card_state_at_apply, rc.decision, rc.status, rc.refund_fen,
                   rc.paid_fen, rc.refund_basis, rc.reason, rc.applied_by, rc.decided_by, rc.card_action, rc.pool_action, rc.reverse_commission,
                   rc.status_request, rc.refund_requested_at, rc.refund_error, rc.version, rc.created_at, c.owner_member_id, c.card_no,
                   COALESCE(pl.source_line_ref, cl.source_line_ref) AS source_line_ref, COALESCE(pl.source_ref, cl.source_ref) AS order_sn
              FROM lr_refund_case rc
              JOIN lr_card_asset c ON c.id = rc.card_asset_id
              JOIN lr_fulfillment_line cl ON cl.id = c.fulfillment_line_id
              LEFT JOIN lr_card_plan p ON p.id = rc.card_plan_id
              LEFT JOIN lr_fulfillment_line pl ON pl.id = p.fulfillment_line_id
            """;

    private final TransactionOperations tx;
    private final JdbcClient jdbc;
    private final RefundRules rules;
    private final CardActions cards;
    private final CardRefresh refresh;
    private final CommissionReversal reversal;
    private final ShellRefundGateway gateway;
    private final ManualTasks tasks;
    private final Settings settings;
    private final AuditLog audit;
    private final Clock clock;

    public RefundCases(TransactionOperations tx, JdbcClient jdbc, RefundRules rules, CardActions cards, CardRefresh refresh,
            CommissionReversal reversal, ShellRefundGateway gateway, ManualTasks tasks, Settings settings, AuditLog audit, Clock clock) {
        this.tx = tx;
        this.jdbc = jdbc;
        this.rules = rules;
        this.cards = cards;
        this.refresh = refresh;
        this.reversal = reversal;
        this.gateway = gateway;
        this.tasks = tasks;
        this.settings = settings;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * 买家对自己的一张卡（或卡上的一个加包）申请退款。建议 DEFAULT_REJECT 也建单，后台可人工例外批准。
     * {@code refund.auto_review} 开且建议自动通过时直接批准。
     *
     * @param cardPlanId 空 = 整卡退款
     */
    public RefundCaseView apply(long cardAssetId, Long cardPlanId, String memberId, String reason) {
        CardTarget card = cardTarget(cardAssetId).filter(c -> c.ownerMemberId() != null && c.ownerMemberId().equals(memberId))
                .orElseThrow(() -> new UserFacingException("找不到这张卡"));
        if (cardPlanId == null && !CardViewProjector.refundOnSite(card.sourceType())) {
            throw new UserFacingException("渠道订单的卡请到下单平台申请售后");
        }
        if (card.refundHold() || hasActiveCase(card.id())) {
            throw new UserFacingException("这张卡已有退款在处理中");
        }
        if (!CardViewProjector.canApplyRefund(card.status(), false)) {
            throw new UserFacingException("这张卡" + CardViewProjector.statusText(card.status()) + "，不能再申请退款");
        }
        PlanTarget plan = cardPlanId == null ? null : planTarget(cardPlanId, card.id());
        refresh.requestOnDemand(card.id());

        TargetType type = plan == null ? TargetType.CARD : TargetType.PLAN;
        String state = plan == null ? card.status().name() : plan.status().name();
        Rule rule = rules.decide(state, type);
        String sourceType = plan == null ? card.sourceType() : plan.sourceType();
        String sourceLineRef = plan == null ? card.sourceLineRef() : plan.sourceLineRef();
        Optional<Long> paid = jdbc.sql("SELECT paid_fen FROM lr_order_line_snapshot WHERE source_type = ? AND source_line_ref = ?")
                .params(sourceType, sourceLineRef).query(Long.class).optional();
        long paidFen = paid.orElse(0L);
        long refundFen = plan == null ? unitShare(paidFen, card.qty(), card.unitSeq()) : paidFen;
        String applicant = "member:" + memberId;
        String note = reason == null || reason.isBlank() ? null : reason.trim().substring(0, Math.min(reason.trim().length(), 255));

        long id = tx.execute(status -> {
            if (!cards.hold(card.id(), applicant)) {
                throw new UserFacingException("这张卡已有退款在处理中");
            }
            String targetKey = type + ":" + (plan == null ? card.id() : plan.id());
            int seq = jdbc.sql("SELECT COUNT(*) FROM lr_refund_case WHERE source = ? AND source_ref LIKE ?").params(SOURCE, targetKey + ":%")
                    .query(Integer.class).single() + 1;
            LocalDateTime now = UtcColumns.toColumn(clock.instant());
            GeneratedKeyHolder keys = new GeneratedKeyHolder();
            jdbc.sql("""
                    INSERT INTO lr_refund_case (source, source_ref, target_type, card_asset_id, card_plan_id, card_state_at_apply, decision,
                                                rule_version, status, refund_fen, paid_fen, refund_basis, reason, applied_by, card_action,
                                                pool_action, reverse_commission, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """).params(SOURCE, targetKey + ":" + seq, type.name(), card.id(), plan == null ? null : plan.id(), state,
                    rule.decision().name(), rule.version(), Status.HELD.name(), refundFen, paidFen, paid.isPresent() ? "SNAPSHOT" : "NO_SNAPSHOT",
                    note, applicant, rule.cardAction().name(), rule.poolAction() == null ? null : rule.poolAction().name(), rule.reverseCommission(),
                    now, now).update(keys);
            long caseId = keys.getKey().longValue();
            audit.record(applicant, "REFUND_APPLY", "REFUND_CASE", Long.toString(caseId), null,
                    "{\"target\":\"" + targetKey + "\",\"state\":\"" + state + "\",\"decision\":\"" + rule.decision() + "\",\"ruleVersion\":"
                            + rule.version() + ",\"refundFen\":" + refundFen + "}");
            return caseId;
        });
        if (rule.decision() == Decision.AUTO_APPROVE && settings.get(RefundSettings.AUTO_REVIEW)) {
            try {
                return approve(id, AUTO_REVIEWER);
            } catch (UserFacingException e) {
                audit.record(AUTO_REVIEWER, "REFUND_AUTO_APPROVE_FAILED", "REFUND_CASE", Long.toString(id), null,
                        "{\"message\":\"" + e.getMessage().replace("\"", "'") + "\"}");
            }
        }
        return view(id);
    }

    /** 批准：按申请时定下的卡动作取消指令或请求停卡/终止（终止按能力降级），进入 EXECUTING；卡动作已落定的当场发起原路退款。 */
    public RefundCaseView approve(long id, String actor) {
        approveOnly(id, actor);
        try {
            advance(id);
        } catch (RuntimeException e) {
            log.error("退款单 {} 批准后发起原路退款失败，由退款节拍重试", id, e);
        }
        return view(id);
    }

    private void approveOnly(long id, String actor) {
        tx.executeWithoutResult(status -> {
            CaseRow c = lockCase(id, Status.HELD, "审批");
            move(c, Status.APPROVED, actor, null);
            StatusRequest requested = switch (c.cardAction()) {
                case NONE -> null;
                case CANCEL -> {
                    cards.cancelPending(c.cardAssetId(), c.cardPlanId(), actor);
                    yield null;
                }
                case SUSPEND, TERMINATE -> cards.requestStatus(c.cardAssetId(), StatusOp.valueOf(c.cardAction().name()), actor);
            };
            move(lockCase(id, Status.APPROVED, "审批"), Status.EXECUTING, null, requested);
            audit.record(actor, "REFUND_APPROVE", "REFUND_CASE", Long.toString(id), null,
                    "{\"cardAction\":\"" + c.cardAction() + "\",\"statusRequest\":" + (requested == null ? "null" : "\"" + requested + "\"") + "}");
        });
    }

    /** 驳回：解除冻结，RELEASED。 */
    public RefundCaseView reject(long id, String actor) {
        tx.executeWithoutResult(status -> {
            CaseRow c = lockCase(id, Status.HELD, "驳回");
            move(c, Status.RELEASED, actor, null);
            cards.release(c.cardAssetId(), actor);
            audit.record(actor, "REFUND_REJECT", "REFUND_CASE", Long.toString(id), null, null);
        });
        return view(id);
    }

    /** 推进一笔退款：卡动作落定的 EXECUTING 发起原路退款；退款中的查渠道进度，确认到账即收尾。 */
    public RefundCaseView settle(long id) {
        advance(id);
        return view(id);
    }

    /** 退款节拍：推进待发起与退款中（未转人工）的退款单。@return 本轮收尾为 DONE 的笔数 */
    public int settleDue(int batch) {
        List<Long> ids = jdbc.sql("""
                SELECT id FROM lr_refund_case
                 WHERE status = 'EXECUTING' OR (status = 'REFUNDING' AND refund_error IS NULL)
                 ORDER BY id LIMIT ?
                """).param(batch).query(Long.class).list();
        int done = 0;
        for (long id : ids) {
            try {
                if (advance(id)) {
                    done++;
                }
            } catch (RuntimeException e) {
                log.error("退款单 {} 推进失败，下轮重试", id, e);
            }
        }
        return done;
    }

    /** 人工重试原路退款：只对已转人工的退款中单据；运营应先在支付平台确认这笔钱确实没退。 */
    public RefundCaseView retryRefund(long id, String actor) {
        CaseRow c = tx.execute(status -> {
            CaseRow locked = lockCase(id, Status.REFUNDING, "重试");
            if (locked.refundError() == null) {
                throw new UserFacingException("这笔退款正在原路退回，不用重试");
            }
            if (!"SNAPSHOT".equals(locked.refundBasis())) {
                throw new UserFacingException("这笔退款没有订单实付快照，不能原路退回，请在支付平台手工退款后确认已退");
            }
            jdbc.sql("UPDATE lr_refund_case SET refund_error = NULL, refund_requested_at = ?, updated_at = ? WHERE id = ?")
                    .params(now(), now(), id).update();
            tasks.resolveOpen(ManualTasks.Kind.REFUND_FAILED, REF_TYPE, id, "已重试原路退款", actor);
            audit.record(actor, "REFUND_RETRY", REF_TYPE, Long.toString(id), null, "{\"lastError\":\"" + json(locked.refundError()) + "\"}");
            return locked;
        });
        record(id, submit(c));
        return view(id);
    }

    /**
     * 确认已退（兜底）：只对原路退款已转人工的单据，运营在支付平台手工退款后确认；收尾同渠道确认，审计记 {@code REFUND_COMPLETE_MANUAL}。
     */
    public RefundCaseView complete(long id, String actor) {
        tx.executeWithoutResult(status -> {
            CaseRow c = lockCase(id, Status.REFUNDING, "完成");
            if (c.refundError() == null) {
                throw new UserFacingException("这笔退款正在原路退回，不能手工完成");
            }
            finish(c, actor, "REFUND_COMPLETE_MANUAL");
        });
        return view(id);
    }

    /** 买家查自己一张卡上的退款单（含加包退款），新的在前。 */
    public List<RefundCaseView> listForCard(long cardAssetId, String memberId) {
        cardTarget(cardAssetId).filter(c -> c.ownerMemberId() != null && c.ownerMemberId().equals(memberId))
                .orElseThrow(() -> new UserFacingException("找不到这张卡"));
        return jdbc.sql(CASE_SELECT + " WHERE rc.card_asset_id = ? ORDER BY rc.id DESC").param(cardAssetId).query(CaseRow.class).list().stream()
                .map(RefundCases::view).toList();
    }

    /** 买家查自己名下所有卡上的退款单，新的在前。 */
    public List<RefundCaseView> listForMember(String memberId) {
        return jdbc.sql(CASE_SELECT + " WHERE c.owner_member_id = ? ORDER BY rc.id DESC").param(memberId).query(CaseRow.class).list().stream()
                .map(RefundCases::view).toList();
    }

    /** @return 本次是否收尾为 DONE */
    private boolean advance(long id) {
        CaseRow c = row(id).orElseThrow(() -> new UserFacingException("找不到这笔退款"));
        return switch (c.status()) {
            case EXECUTING -> start(id);
            case REFUNDING -> c.refundError() == null && followUp(c);
            default -> false;
        };
    }

    private enum Start { WAIT, SUBMIT, DONE }

    /** 卡动作落定 → REFUNDING 并记提交时间（同一事务内抢到才提交，防并发重复提交），随后在事务外调壳。 */
    private boolean start(long id) {
        CaseRow[] claimed = new CaseRow[1];
        Start start = tx.execute(status -> {
            CaseRow c = lockedRow(id);
            if (c.status() != Status.EXECUTING) {
                return Start.WAIT;
            }
            if (c.targetType() == TargetType.CARD
                    && !statusRequestSettled(c.statusRequest(), c.cardAction(), cardTarget(c.cardAssetId()).orElseThrow().status())) {
                return Start.WAIT;
            }
            move(c, Status.REFUNDING, null, c.statusRequest());
            jdbc.sql("UPDATE lr_refund_case SET refund_requested_at = ? WHERE id = ?").params(now(), id).update();
            CaseRow refunding = lockedRow(id);
            if (!"SNAPSHOT".equals(c.refundBasis())) {
                fail(refunding, NO_SNAPSHOT_ERROR);
                return Start.WAIT;
            }
            if (c.refundFen() == 0) {
                finish(refunding, ORIGINAL_REFUND, "REFUND_COMPLETE");
                return Start.DONE;
            }
            claimed[0] = refunding;
            return Start.SUBMIT;
        });
        return switch (start) {
            case WAIT -> false;
            case DONE -> true;
            case SUBMIT -> record(id, submit(claimed[0]));
        };
    }

    private ShellRefundGateway.Result submit(CaseRow c) {
        try {
            return gateway.refund(c.id(), c.orderSn(), c.sourceLineRef(), c.refundFen(), c.reason());
        } catch (RuntimeException e) {
            log.error("退款单 {} 原路退款提交异常", c.id(), e);
            return new ShellRefundGateway.Result(ShellRefundGateway.Outcome.FAILED, "原路退款提交异常：" + e.getMessage());
        }
    }

    /** 退款中且未转人工：按渠道进度收尾或转人工；查不到记录且超过宽限视为提交没落地。 */
    private boolean followUp(CaseRow c) {
        Optional<ShellRefundGateway.Result> progress = gateway.progress(c.id());
        if (progress.isPresent()) {
            return record(c.id(), progress.get());
        }
        LocalDateTime requested = c.refundRequestedAt();
        if (requested == null || UtcColumns.fromColumn(requested).plus(SUBMIT_GRACE).isBefore(clock.instant())) {
            tx.executeWithoutResult(status -> {
                CaseRow locked = lockedRow(c.id());
                if (locked.status() == Status.REFUNDING && locked.refundError() == null) {
                    fail(locked, NO_TRACE_ERROR);
                }
            });
        }
        return false;
    }

    /** 落渠道结果：成功收尾、失败转人工、处理中不动。@return 是否收尾为 DONE */
    private boolean record(long id, ShellRefundGateway.Result result) {
        return switch (result.outcome()) {
            case PENDING -> false;
            case SUCCEEDED -> Boolean.TRUE.equals(tx.execute(status -> {
                CaseRow c = lockedRow(id);
                if (c.status() != Status.REFUNDING || c.refundError() != null) {
                    return false;
                }
                finish(c, ORIGINAL_REFUND, "REFUND_COMPLETE");
                return true;
            }));
            case FAILED -> {
                tx.executeWithoutResult(status -> {
                    CaseRow c = lockedRow(id);
                    if (c.status() == Status.REFUNDING && c.refundError() == null) {
                        fail(c, result.detail() == null || result.detail().isBlank() ? "原路退款失败" : result.detail());
                    }
                });
                yield false;
            }
        };
    }

    private void fail(CaseRow c, String error) {
        String reason = error.length() > 255 ? error.substring(0, 255) : error;
        jdbc.sql("UPDATE lr_refund_case SET refund_error = ?, updated_at = ? WHERE id = ?").params(reason, now(), c.id()).update();
        tasks.open(ManualTasks.Kind.REFUND_FAILED, REF_TYPE, c.id(), "退款单 " + c.id() + "：" + reason, clock.instant());
        audit.record(ORIGINAL_REFUND, "REFUND_ORIGINAL_FAILED", REF_TYPE, Long.toString(c.id()), null, "{\"error\":\"" + json(reason) + "\"}");
    }

    /**
     * 钱已退后的收尾：整卡 → 交码前作废、否则终止，池卡按规则归还/作废（未定按作废）；加包 → 撤销该套餐（撤不了转人工）并解冻。
     * 随后推进履约行、按规则调佣金冲正、关掉退款失败待办，DONE。
     */
    private void finish(CaseRow c, String actor, String action) {
        if (c.targetType() == TargetType.CARD) {
            CardAssetStatus now = cardTarget(c.cardAssetId()).orElseThrow().status();
            RefundEnd end = BEFORE_UPSTREAM.contains(now) ? RefundEnd.CANCELLED : RefundEnd.TERMINATED;
            cards.finalizeRefund(c.cardAssetId(), end, c.poolAction() == null ? PoolDisposition.VOID : c.poolAction(), actor);
        } else {
            cards.finalizePlanRefund(c.cardPlanId(), actor);
            cards.release(c.cardAssetId(), actor);
        }
        cards.settleRefundedLine(c.cardAssetId(), c.cardPlanId(), actor);
        if (c.reverseCommission()) {
            reversal.reverse(c.id(), c.sourceLineRef(), c.refundFen(), c.paidFen());
        }
        move(c, Status.DONE, null, c.statusRequest());
        tasks.resolveOpen(ManualTasks.Kind.REFUND_FAILED, REF_TYPE, c.id(), "退款已完成", actor);
        audit.record(actor, action, REF_TYPE, Long.toString(c.id()), null, "{\"refundFen\":" + c.refundFen() + "}");
    }

    private LocalDateTime now() {
        return UtcColumns.toColumn(clock.instant());
    }

    private static String json(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "'");
    }

    public RefundCaseView view(long id) {
        return row(id).map(RefundCases::view).orElseThrow(() -> new UserFacingException("找不到这笔退款"));
    }

    /** 后台列表；{@code status} 可空。页码从 1 开始。 */
    public PageResult<RefundCaseView.Admin> page(String status, int pageNumber, int pageSize) {
        String where = "";
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            String s = status.trim();
            if (Arrays.stream(Status.values()).noneMatch(v -> v.name().equals(s))) {
                throw new UserFacingException("不认识的退款状态：" + s);
            }
            where = " WHERE rc.status = ?";
            args.add(s);
        }
        int size = PageResult.clampSize(pageSize);
        int current = Math.max(pageNumber, 1);
        long total = jdbc.sql("SELECT COUNT(*) FROM lr_refund_case rc" + where).params(args).query(Long.class).single();
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add(PageResult.offset(current, size));
        List<RefundCaseView.Admin> records = jdbc.sql(CASE_SELECT + where + " ORDER BY rc.id DESC LIMIT ? OFFSET ?").params(pageArgs)
                .query(CaseRow.class).list().stream().map(RefundCases::admin).toList();
        return new PageResult<>(records, total, current, size);
    }

    public static String statusText(Status status) {
        return switch (status) {
            case HELD -> "待审核";
            case APPROVED, EXECUTING -> "退款处理中";
            case REFUNDING -> "退款中";
            case DONE -> "已退款";
            case RELEASED -> "未通过";
        };
    }

    public static String decisionText(Decision decision) {
        return switch (decision) {
            case AUTO_APPROVE -> "建议通过";
            case NEED_APPROVAL -> "需人工审核";
            case DEFAULT_REJECT -> "建议驳回";
        };
    }

    private static String targetTypeText(TargetType type) {
        return switch (type) {
            case CARD -> "整卡";
            case PLAN -> "加包";
        };
    }

    /** 申请时状态：整卡存卡状态，加包存套餐状态。 */
    private static String stateAtApplyText(TargetType type, String state) {
        return switch (type) {
            case CARD -> CardViewProjector.statusText(CardAssetStatus.valueOf(state));
            case PLAN -> CardViewProjector.planStatusText(CardPlanStatus.valueOf(state));
        };
    }

    /** 首张卡吸收除不尽的分，行内各卡退款合计 = 行实付。 */
    private static long unitShare(long paidFen, int qty, int unitSeq) {
        if (qty <= 1) {
            return paidFen;
        }
        long share = paidFen / qty;
        return unitSeq == 1 ? paidFen - share * (qty - 1) : share;
    }

    private static boolean statusRequestSettled(StatusRequest request, CardAction action, CardAssetStatus now) {
        if (request == null || request == StatusRequest.LOCAL_ONLY) {
            return true;
        }
        if (request == StatusRequest.QUEUED && action == CardAction.TERMINATE) {
            return now == CardAssetStatus.TERMINATED;
        }
        return now == CardAssetStatus.SUSPENDED || now == CardAssetStatus.TERMINATED;
    }

    private Optional<CardTarget> cardTarget(long cardAssetId) {
        return jdbc.sql(CARD_TARGET).param(cardAssetId).query(CardTarget.class).optional();
    }

    private PlanTarget planTarget(long cardPlanId, long cardAssetId) {
        PlanTarget plan = jdbc.sql(PLAN_TARGET).param(cardPlanId).query(PlanTarget.class).optional().filter(p -> p.cardAssetId() == cardAssetId)
                .orElseThrow(() -> new UserFacingException("找不到这个加包"));
        if (!"TOP_UP".equals(plan.kind())) {
            throw new UserFacingException("首购套餐请整卡退款");
        }
        if (plan.status() == CardPlanStatus.CANCELLED) {
            throw new UserFacingException("这个加包已取消");
        }
        if (jdbc.sql("SELECT COUNT(*) FROM lr_refund_case WHERE card_plan_id = ? AND status = 'DONE'").param(plan.id()).query(Integer.class).single() > 0) {
            throw new UserFacingException("这个加包已退款");
        }
        return plan;
    }

    private boolean hasActiveCase(long cardAssetId) {
        return jdbc.sql("SELECT COUNT(*) FROM lr_refund_case WHERE card_asset_id = :card AND status IN (:active)")
                .param("card", cardAssetId).param("active", ACTIVE.stream().map(Enum::name).toList()).query(Integer.class).single() > 0;
    }

    private Optional<CaseRow> row(long id) {
        return jdbc.sql(CASE_SELECT + " WHERE rc.id = ?").param(id).query(CaseRow.class).optional();
    }

    private CaseRow lockedRow(long id) {
        return jdbc.sql(CASE_SELECT + " WHERE rc.id = ? FOR UPDATE OF rc").param(id).query(CaseRow.class).optional()
                .orElseThrow(() -> new UserFacingException("找不到这笔退款"));
    }

    private CaseRow lockCase(long id, Status expected, String action) {
        CaseRow c = lockedRow(id);
        if (c.status() != expected) {
            throw new UserFacingException("这笔退款" + statusText(c.status()) + "，不能" + action);
        }
        return c;
    }

    private void move(CaseRow c, Status to, String decidedBy, StatusRequest statusRequest) {
        Status.MACHINE.requireMove(c.status(), to);
        int updated = jdbc.sql("""
                UPDATE lr_refund_case
                   SET status = ?, decided_by = COALESCE(?, decided_by), status_request = ?, version = version + 1, updated_at = ?
                 WHERE id = ? AND status = ? AND version = ?
                """).params(to.name(), decidedBy, statusRequest == null ? null : statusRequest.name(), UtcColumns.toColumn(clock.instant()), c.id(),
                c.status().name(), c.version()).update();
        if (updated != 1) {
            throw new UserFacingException("这笔退款已被他人处理，请刷新");
        }
    }

    private static RefundCaseView view(CaseRow c) {
        return new RefundCaseView(c.id(), c.cardAssetId(), c.cardPlanId(), c.status().name(), statusText(c.status()), c.decision().name(),
                decisionText(c.decision()), c.refundFen(), c.reason(), DisplayTime.format(UtcColumns.fromColumn(c.createdAt())));
    }

    private static RefundCaseView.Admin admin(CaseRow c) {
        return new RefundCaseView.Admin(view(c), c.ownerMemberId(), c.cardNo(), c.targetType().name(), targetTypeText(c.targetType()),
                c.cardStateAtApply(), stateAtApplyText(c.targetType(), c.cardStateAtApply()), c.orderSn(), c.cardAction().name(),
                c.poolAction() == null ? null : c.poolAction().name(), c.reverseCommission(), c.refundBasis(), c.appliedBy(), c.decidedBy(), c.refundError());
    }
}
