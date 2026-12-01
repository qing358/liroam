package com.liroam.payment;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.support.TransactionOperations;

import com.liroam.common.audit.AuditLog;
import com.liroam.common.time.UtcColumns;
import com.liroam.common.web.PageResult;
import com.liroam.common.web.UserFacingException;
import com.liroam.payment.OrderSettlementPort.PaymentAttemptRecord;
import com.liroam.payment.OrderSettlementPort.SettlementOutcome;
import com.liroam.payment.PaymentChannelAdapter.ChannelCloseCommand;
import com.liroam.payment.PaymentChannelAdapter.ChannelLaunchCommand;
import com.liroam.payment.PaymentChannelAdapter.ChannelLaunchResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelNotifyResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelQueryCommand;
import com.liroam.payment.PaymentChannelAdapter.ChannelQueryResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelRefundCommand;
import com.liroam.payment.PaymentChannelAdapter.ChannelRefundResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelRuntimeConfig;
import com.liroam.payment.PaymentChannelAdapter.NotifyHttpAck;
import com.liroam.payment.PaymentChannelAdapter.RawNotifyRequest;
import com.liroam.payment.PaymentChannelAdapter.RemoteTradeState;
import com.liroam.payment.PaymentRoutingService.ResolvedRoute;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

public class PaymentCoordinator {

    private static final Logger log = LoggerFactory.getLogger(PaymentCoordinator.class);
    private static final Duration POLL_QUERY_THROTTLE = Duration.ofSeconds(3);
    private static final Duration DEFAULT_ATTEMPT_TTL = Duration.ofMinutes(15);
    private static final DateTimeFormatter ATTEMPT_TS = DateTimeFormatter.ofPattern("yyMMddHHmmss").withZone(ZoneOffset.UTC);
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<Map<String, Object>> OBJECT_MAP_TYPE = new TypeReference<>() {
    };

    public record LaunchPaymentCommand(
            String orderType,
            String sn,
            List<String> orderSns,
            String memberId,
            PaymentTerminal terminal,
            PaymentMethod paymentMethod,
            boolean walletFeatureEnabled,
            long amountFen,
            String subject,
            String clientIp,
            String notifyBaseUrl,
            String returnUrl,
            String openId) {
    }

    public record LaunchPaymentResult(
            String attemptNo,
            String paymentMethod,
            String terminal,
            PaymentActionType action,
            Map<String, Object> payload,
            Instant expireAt) {
    }

    public record AttemptStatusView(
            String attemptNo,
            String orderType,
            String sn,
            List<String> orderSns,
            String paymentMethod,
            String terminal,
            String status,
            boolean paid,
            Instant expireAt) {
    }

    public enum CancelCheckOutcome {
        NO_ATTEMPTS,
        COMPENSATED_PAID,
        CLOSED_AND_SAFE_TO_CANCEL
    }

    public record OriginalRefundCommand(
            String liOrderSn,
            Long refundCaseId,
            String afterSaleNo,
            String outRefundNo,
            long refundFen,
            String reason,
            String requestIp) {
    }

    public record OriginalRefundOutcome(
            boolean handledByAttempt,
            PaymentRefundStatus status,
            String refundAttemptNo,
            String channelCode,
            String channelRefundNo,
            String errorMessage) {
    }

    public record AttemptAuditQuery(
            String orderSn,
            String tradeSn,
            String channelCode,
            String status,
            Integer current,
            Integer limit) {
    }

    public record PaymentAttemptAuditView(
            String attemptNo,
            String orderType,
            String orderSn,
            String tradeSn,
            String terminal,
            String paymentMethod,
            String channelCode,
            String merchantNo,
            String termNo,
            String channelTradeNo,
            String channelLogNo,
            String accTradeNo,
            long amountFen,
            String status,
            boolean settledWinner,
            String failReason,
            Instant paidAt,
            Instant createdAt) {
    }

    public record RefundAttemptAuditQuery(
            String orderSn,
            String afterSaleSn,
            String channelCode,
            String status,
            Integer current,
            Integer limit) {
    }

    public record PaymentRefundAttemptAuditView(
            String refundAttemptNo,
            String orderSn,
            String afterSaleSn,
            String originAttemptNo,
            String channelCode,
            String merchantNo,
            String termNo,
            String originTradeNo,
            String originLogNo,
            long refundFen,
            String status,
            String channelRefundNo,
            String channelRefundLogNo,
            String reason,
            String errorMsg,
            Instant refundedAt,
            Instant createdAt) {
    }

    private final JdbcClient jdbc;
    private final TransactionOperations tx;
    private final PaymentChannelRegistry registry;
    private final PaymentChannelStore channelStore;
    private final PaymentRoutingService routingService;
    private final OrderSettlementPort settlementPort;
    private final AuditLog audit;
    private final JsonMapper json;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public PaymentCoordinator(
            JdbcClient jdbc,
            TransactionOperations tx,
            PaymentChannelRegistry registry,
            PaymentChannelStore channelStore,
            PaymentRoutingService routingService,
            OrderSettlementPort settlementPort,
            AuditLog audit,
            JsonMapper json,
            Clock clock) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.registry = registry;
        this.channelStore = channelStore;
        this.routingService = routingService;
        this.settlementPort = settlementPort;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
    }

    public LaunchPaymentResult launch(LaunchPaymentCommand command) {
        if (command.amountFen() <= 0) {
            throw new UserFacingException("应付金额必须大于 0");
        }
        List<String> orderSns = command.orderSns() == null || command.orderSns().isEmpty()
                ? List.of(command.sn()) : List.copyOf(command.orderSns());
        String primaryOrderSn = orderSns.size() == 1 ? orderSns.getFirst() : truncate64(command.sn());

        ResolvedRoute route = routingService.resolveRoute(command.terminal(), command.paymentMethod(), command.walletFeatureEnabled());
        PaymentChannelAdapter adapter = route.adapter();
        ChannelRuntimeConfig runtimeConfig = route.runtimeConfig();

        Instant nowInstant = clock.instant();
        Instant expireAt = nowInstant.plus(DEFAULT_ATTEMPT_TTL);
        String attemptNo = generateNo("LPA", nowInstant);
        String channelCode = PaymentChannelRegistry.normalize(adapter.channelCode());
        String notifyUrl = resolveNotifyUrl(runtimeConfig, command.notifyBaseUrl(), channelCode);

        LocalDateTime nowCol = UtcColumns.toColumn(nowInstant);
        LocalDateTime expireCol = UtcColumns.toColumn(expireAt);
        String orderSnsJson = writeJson(orderSns);

        tx.executeWithoutResult(status -> jdbc.sql("""
                INSERT INTO lr_payment_attempt (
                    attempt_no, order_type, sn, li_order_sn, order_sns_json, member_id,
                    terminal, payment_method, channel_code, merchant_no, term_no, sub_appid,
                    amount_fen, status, expire_at, created_at, updated_at
                ) VALUES (?, ?, ?, ?, CAST(? AS JSON), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(
                        attemptNo,
                        command.orderType(),
                        command.sn(),
                        primaryOrderSn,
                        orderSnsJson,
                        command.memberId(),
                        command.terminal().name(),
                        command.paymentMethod().name(),
                        channelCode,
                        runtimeConfig.configValue("merchantNo"),
                        runtimeConfig.configValue("termNo"),
                        runtimeConfig.configValue("subAppId"),
                        command.amountFen(),
                        PaymentAttemptStatus.CREATED.name(),
                        expireCol,
                        nowCol,
                        nowCol)
                .update());

        ChannelLaunchResult launched;
        try {
            launched = adapter.launch(runtimeConfig, new ChannelLaunchCommand(
                    attemptNo,
                    command.orderType(),
                    command.sn(),
                    orderSns,
                    command.memberId(),
                    command.terminal(),
                    command.paymentMethod(),
                    command.amountFen(),
                    command.subject(),
                    command.clientIp(),
                    notifyUrl,
                    command.returnUrl(),
                    command.openId(),
                    null,
                    expireAt));
        } catch (RuntimeException e) {
            String reason = extractDiagnosticReason(e);
            log.warn("收银预支付发起失败：attemptNo={}, orderType={}, sn={}, terminal={}, method={}, channel={}, reason={}",
                    attemptNo, command.orderType(), command.sn(), command.terminal(), command.paymentMethod(), channelCode, reason);
            markLaunchFailed(attemptNo, reason);
            throw e;
        }

        Instant finalExpire = launched.expireAt() != null ? launched.expireAt() : expireAt;
        String payloadJson = writeJson(launched.payload() == null ? Map.of() : launched.payload());
        tx.executeWithoutResult(status -> jdbc.sql("""
                UPDATE lr_payment_attempt
                   SET launch_mode = ?,
                       action_type = ?,
                       launch_payload_json = CAST(? AS JSON),
                       merchant_no = COALESCE(?, merchant_no),
                       term_no = COALESCE(?, term_no),
                       sub_appid = COALESCE(?, sub_appid),
                       counter_order_no = ?,
                       expire_at = ?,
                       updated_at = ?
                 WHERE attempt_no = ?
                """)
                .params(
                        launched.launchMode(),
                        launched.action().wire(),
                        payloadJson,
                        launched.merchantNo(),
                        launched.termNo(),
                        launched.subAppId(),
                        launched.counterOrderNo(),
                        UtcColumns.toColumn(finalExpire),
                        UtcColumns.toColumn(clock.instant()),
                        attemptNo)
                .update());

        // 若是即时扣款完成通道（如 WALLET / dev MOCK direct），当场推进状态并落库通道流水号
        if (launched.action() == PaymentActionType.DIRECT
                && Boolean.TRUE.equals(launched.payload() != null ? launched.payload().get("paid") : null)) {
            Map<String, Object> payload = launched.payload();
            String directTradeNo = nonBlankStringOrDefault(payload.get("tradeNo"), attemptNo);
            String directLogNo = nullableNonBlankString(payload.get("logNo"));
            String directAccTradeNo = nullableNonBlankString(payload.get("accTradeNo"));
            completePaidAttempt(
                    attemptNo,
                    command.amountFen(),
                    directTradeNo,
                    directLogNo,
                    directAccTradeNo,
                    launched.counterOrderNo(),
                    clock.instant());
        }

        return new LaunchPaymentResult(
                attemptNo,
                command.paymentMethod().name(),
                command.terminal().name(),
                launched.action(),
                launched.payload() == null ? Map.of() : launched.payload(),
                finalExpire);
    }

    public NotifyHttpAck handleNotify(String channelCode, RawNotifyRequest rawRequest) {
        String code = PaymentChannelRegistry.normalize(channelCode);
        PaymentChannelAdapter adapter = registry.require(code);
        ChannelRuntimeConfig runtimeConfig = channelStore.runtimeConfig(code);

        ChannelNotifyResult parsed = adapter.parseAndVerifyNotify(runtimeConfig, rawRequest);
        if (!parsed.signatureVerified()) {
            log.warn("支付回调验签失败：channel={}, reason={}", code, parsed.rejectReason());
            return parsed.ack() != null ? parsed.ack()
                    : NotifyHttpAck.jsonUnauthorized("{\"code\":\"FAIL\",\"message\":\"签名验证失败\"}");
        }
        if (!parsed.paidSuccess()) {
            return parsed.ack() != null ? parsed.ack()
                    : NotifyHttpAck.jsonOk("{\"code\":\"SUCCESS\",\"message\":\"执行成功\"}");
        }

        Optional<PaymentAttemptRecord> attemptOpt = findByAttemptNo(parsed.attemptNo());
        if (attemptOpt.isEmpty()) {
            log.error("支付回调找不到对应尝试单：channel={}, attemptNo={}", code, parsed.attemptNo());
            return NotifyHttpAck.jsonUnauthorized("{\"code\":\"FAIL\",\"message\":\"订单不存在\"}");
        }
        PaymentAttemptRecord attempt = attemptOpt.get();
        if (attempt.merchantNo() != null && !attempt.merchantNo().isBlank()
                && parsed.merchantNo() != null && !parsed.merchantNo().isBlank()
                && !attempt.merchantNo().equals(parsed.merchantNo())) {
            log.error("支付回调商户号不匹配：attemptNo={}, expected={}, actual={}",
                    attempt.attemptNo(), attempt.merchantNo(), parsed.merchantNo());
            return NotifyHttpAck.jsonUnauthorized("{\"code\":\"FAIL\",\"message\":\"商户号不匹配\"}");
        }
        if (parsed.paidFen() != attempt.amountFen()) {
            log.error("支付回调金额不一致，拒绝入账：attemptNo={}, expectedFen={}, paidFen={}",
                    attempt.attemptNo(), attempt.amountFen(), parsed.paidFen());
            return NotifyHttpAck.jsonUnauthorized("{\"code\":\"FAIL\",\"message\":\"金额不一致\"}");
        }

        completePaidAttempt(
                attempt.attemptNo(),
                parsed.paidFen(),
                parsed.channelTradeNo(),
                parsed.channelLogNo(),
                parsed.accTradeNo(),
                parsed.counterOrderNo(),
                parsed.paidAt() != null ? parsed.paidAt() : clock.instant());

        return parsed.ack() != null ? parsed.ack()
                : NotifyHttpAck.jsonOk("{\"code\":\"SUCCESS\",\"message\":\"执行成功\"}");
    }

    public AttemptStatusView pollStatus(String attemptNo, String requesterMemberId) {
        PaymentAttemptRecord attempt = findByAttemptNo(attemptNo)
                .orElseThrow(() -> new UserFacingException("找不到支付单：" + attemptNo));
        if (requesterMemberId != null && !requesterMemberId.isBlank()
                && attempt.memberId() != null && !attempt.memberId().isBlank()
                && !attempt.memberId().equals(requesterMemberId)) {
            throw new UserFacingException("无权查看该支付单状态");
        }

        if (attempt.status() == PaymentAttemptStatus.CREATED) {
            Instant now = clock.instant();
            boolean shouldQuery = attempt.lastQueriedAt() == null
                    || !Duration.between(attempt.lastQueriedAt(), now).minus(POLL_QUERY_THROTTLE).isNegative();
            if (shouldQuery && claimQueryWindow(attempt.attemptNo(), attempt.lastQueriedAt(), now)) {
                queryAndAdvanceAttempt(attempt);
                attempt = findByAttemptNo(attemptNo).orElseThrow();
            }
        }

        return new AttemptStatusView(
                attempt.attemptNo(),
                attempt.orderType(),
                attempt.sn(),
                attempt.orderSns(),
                attempt.paymentMethod().name(),
                attempt.terminal().name(),
                attempt.status().name(),
                attempt.status() == PaymentAttemptStatus.SUCCEEDED,
                attempt.expireAt());
    }

    public CancelCheckOutcome checkAndCloseBeforeOrderCancel(String orderSn) {
        List<PaymentAttemptRecord> attempts = findAttemptsByOrderSn(orderSn);
        if (attempts.isEmpty()) {
            return CancelCheckOutcome.NO_ATTEMPTS;
        }
        for (PaymentAttemptRecord attempt : attempts) {
            if (attempt.status() == PaymentAttemptStatus.SUCCEEDED && attempt.settledOrderWinner()) {
                return CancelCheckOutcome.COMPENSATED_PAID;
            }
            if (attempt.status() == PaymentAttemptStatus.CREATED) {
                queryAndAdvanceAttempt(attempt);
                PaymentAttemptRecord refreshed = findByAttemptNo(attempt.attemptNo()).orElseThrow();
                if (refreshed.status() == PaymentAttemptStatus.SUCCEEDED) {
                    return CancelCheckOutcome.COMPENSATED_PAID;
                }
                if (refreshed.status() == PaymentAttemptStatus.CREATED) {
                    closeRemoteSilently(refreshed, "超时未支付自动关单");
                }
            }
        }
        return CancelCheckOutcome.CLOSED_AND_SAFE_TO_CANCEL;
    }

    public OriginalRefundOutcome refundOriginal(OriginalRefundCommand command) {
        Optional<PaymentAttemptRecord> winnerOpt = findSettledWinnerByOrderSn(command.liOrderSn());
        if (winnerOpt.isEmpty()) {
            return new OriginalRefundOutcome(false, PaymentRefundStatus.FAILED, null, null, null, null);
        }
        PaymentAttemptRecord winner = winnerOpt.get();
        if (command.refundFen() <= 0) {
            throw new UserFacingException("退款金额必须大于 0");
        }
        if (command.refundFen() > winner.amountFen()) {
            throw new UserFacingException("退款金额超过原支付实付金额");
        }

        String refundAttemptNo = command.outRefundNo() != null && !command.outRefundNo().isBlank() && command.outRefundNo().length() <= 32
                ? command.outRefundNo() : generateNo("LRF", clock.instant());

        return executeLockedChannelRefund(
                winner,
                command.liOrderSn(),
                command.refundCaseId(),
                command.afterSaleNo(),
                refundAttemptNo,
                command.refundFen(),
                command.reason(),
                command.requestIp() == null ? "127.0.0.1" : command.requestIp());
    }

    public Optional<PaymentAttemptRecord> findSettledWinnerByOrderSn(String orderSn) {
        if (orderSn == null || orderSn.isBlank()) {
            return Optional.empty();
        }
        return jdbc.sql(ATTEMPT_SELECT + """
                 WHERE is_settled_order_winner = 1
                   AND status = 'SUCCEEDED'
                   AND (li_order_sn = ? OR sn = ? OR JSON_CONTAINS(order_sns_json, JSON_QUOTE(?)))
                 ORDER BY id DESC
                 LIMIT 1
                """)
                .params(orderSn, orderSn, orderSn)
                .query(this::mapAttempt)
                .optional();
    }

    public Optional<String> resolveOrderSnForStatement(String channelCode, String attemptNo, String channelLogNo, String channelTradeNo) {
        String code = PaymentChannelRegistry.normalize(channelCode);
        if (attemptNo != null && !attemptNo.isBlank()) {
            Optional<PaymentAttemptRecord> byAttempt = findByAttemptNo(attemptNo.trim());
            if (byAttempt.isPresent() && !byAttempt.get().orderSns().isEmpty()) {
                return Optional.of(byAttempt.get().orderSns().getFirst());
            }
        }
        if (channelLogNo != null && !channelLogNo.isBlank()) {
            Optional<PaymentAttemptRecord> byLog = jdbc.sql(ATTEMPT_SELECT + """
                     WHERE channel_code = ? AND channel_log_no = ?
                     ORDER BY is_settled_order_winner DESC, id DESC LIMIT 1
                    """)
                    .params(code, channelLogNo.trim())
                    .query(this::mapAttempt)
                    .optional();
            if (byLog.isPresent() && !byLog.get().orderSns().isEmpty()) {
                return Optional.of(byLog.get().orderSns().getFirst());
            }
        }
        if (channelTradeNo != null && !channelTradeNo.isBlank()) {
            Optional<PaymentAttemptRecord> byTrade = jdbc.sql(ATTEMPT_SELECT + """
                     WHERE channel_code = ? AND channel_trade_no = ?
                     ORDER BY is_settled_order_winner DESC, id DESC LIMIT 1
                    """)
                    .params(code, channelTradeNo.trim())
                    .query(this::mapAttempt)
                    .optional();
            if (byTrade.isPresent() && !byTrade.get().orderSns().isEmpty()) {
                return Optional.of(byTrade.get().orderSns().getFirst());
            }
        }
        return Optional.empty();
    }

    private void queryAndAdvanceAttempt(PaymentAttemptRecord attempt) {
        try {
            PaymentChannelAdapter adapter = registry.require(attempt.channelCode());
            ChannelRuntimeConfig cfg = withAttemptSnapshot(channelStore.runtimeConfig(attempt.channelCode()), attempt);
            ChannelQueryResult qr = adapter.query(cfg, new ChannelQueryCommand(
                    attempt.attemptNo(),
                    attempt.launchMode(),
                    attempt.merchantNo(),
                    attempt.termNo(),
                    attempt.counterOrderNo()));
            if (qr.state() == RemoteTradeState.PAID) {
                long paidFen = qr.paidFen() > 0 ? qr.paidFen() : attempt.amountFen();
                if (paidFen == attempt.amountFen()) {
                    completePaidAttempt(
                            attempt.attemptNo(),
                            paidFen,
                            qr.channelTradeNo(),
                            qr.channelLogNo(),
                            qr.accTradeNo(),
                            qr.counterOrderNo(),
                            qr.paidAt() != null ? qr.paidAt() : clock.instant());
                } else {
                    log.error("主动查单发现实付金额与尝试单不一致：attemptNo={}, expectedFen={}, paidFen={}",
                            attempt.attemptNo(), attempt.amountFen(), paidFen);
                }
            } else if (qr.state() == RemoteTradeState.CLOSED) {
                tx.executeWithoutResult(status -> jdbc.sql("""
                        UPDATE lr_payment_attempt
                           SET status = 'CLOSED', closed_at = COALESCE(closed_at, ?), updated_at = ?
                         WHERE attempt_no = ? AND status = 'CREATED'
                        """)
                        .params(UtcColumns.toColumn(clock.instant()), UtcColumns.toColumn(clock.instant()), attempt.attemptNo())
                        .update());
            }
        } catch (RuntimeException e) {
            log.warn("主动查单异常：attemptNo={}, channel={}", attempt.attemptNo(), attempt.channelCode(), e);
        }
    }

    private void closeRemoteSilently(PaymentAttemptRecord attempt, String reason) {
        try {
            PaymentChannelAdapter adapter = registry.require(attempt.channelCode());
            ChannelRuntimeConfig cfg = withAttemptSnapshot(channelStore.runtimeConfig(attempt.channelCode()), attempt);
            adapter.close(cfg, new ChannelCloseCommand(
                    attempt.attemptNo(),
                    attempt.launchMode(),
                    attempt.merchantNo(),
                    attempt.termNo(),
                    attempt.counterOrderNo()));
        } catch (RuntimeException e) {
            log.warn("关闭外部支付预下单异常：attemptNo={}, channel={}", attempt.attemptNo(), attempt.channelCode(), e);
        }
        LocalDateTime now = UtcColumns.toColumn(clock.instant());
        tx.executeWithoutResult(status -> jdbc.sql("""
                UPDATE lr_payment_attempt
                   SET status = 'CLOSED', closed_at = ?, fail_reason = ?, updated_at = ?
                 WHERE attempt_no = ? AND status = 'CREATED'
                """)
                .params(now, truncate255(reason), now, attempt.attemptNo())
                .update());
    }

    private void completePaidAttempt(
            String attemptNo,
            long paidFen,
            String channelTradeNo,
            String channelLogNo,
            String accTradeNo,
            String counterOrderNo,
            Instant paidAt) {
        PaymentAttemptRecord[] duplicateRefundCandidate = new PaymentAttemptRecord[1];

        tx.executeWithoutResult(status -> {
            PaymentAttemptRecord locked = jdbc.sql(ATTEMPT_SELECT + " WHERE attempt_no = ? FOR UPDATE")
                    .param(attemptNo)
                    .query(this::mapAttempt)
                    .optional()
                    .orElseThrow();

            if (locked.status() == PaymentAttemptStatus.SUCCEEDED || locked.status() == PaymentAttemptStatus.DUPLICATE_REFUNDED) {
                return;
            }

            LocalDateTime paidCol = UtcColumns.toColumn(paidAt);
            LocalDateTime nowCol = UtcColumns.toColumn(clock.instant());
            jdbc.sql("""
                    UPDATE lr_payment_attempt
                       SET channel_trade_no = COALESCE(?, channel_trade_no),
                           channel_log_no = COALESCE(?, channel_log_no),
                           acc_trade_no = COALESCE(?, acc_trade_no),
                           counter_order_no = COALESCE(?, counter_order_no),
                           paid_at = COALESCE(paid_at, ?),
                           updated_at = ?
                     WHERE id = ?
                    """)
                    .params(channelTradeNo, channelLogNo, accTradeNo, counterOrderNo, paidCol, nowCol, locked.id())
                    .update();

            PaymentAttemptRecord updatedAttempt = jdbc.sql(ATTEMPT_SELECT + " WHERE id = ?")
                    .param(locked.id())
                    .query(this::mapAttempt)
                    .single();

            SettlementOutcome outcome = settlementPort.settlePaid(updatedAttempt);
            if (outcome == SettlementOutcome.SETTLED_WINNER || outcome == SettlementOutcome.ALREADY_SETTLED_SAME_ATTEMPT) {
                jdbc.sql("""
                        UPDATE lr_payment_attempt
                           SET status = 'SUCCEEDED',
                               is_settled_order_winner = 1,
                               updated_at = ?
                         WHERE id = ?
                        """)
                        .params(nowCol, locked.id())
                        .update();
            } else {
                duplicateRefundCandidate[0] = updatedAttempt;
            }
        });

        if (duplicateRefundCandidate[0] != null) {
            PaymentAttemptRecord dup = duplicateRefundCandidate[0];
            String primaryOrder = dup.orderSns().isEmpty() ? dup.sn() : dup.orderSns().getFirst();
            String refundNo = generateNo("LDP", clock.instant());
            OriginalRefundOutcome refundOutcome = executeLockedChannelRefund(
                    dup,
                    primaryOrder,
                    null,
                    "DUP_PAY",
                    refundNo,
                    paidFen,
                    "并发重复支付或迟到支付自动原路退回",
                    "127.0.0.1");
            LocalDateTime nowCol = UtcColumns.toColumn(clock.instant());
            String nextStatus = refundOutcome.status() == PaymentRefundStatus.FAILED
                    ? PaymentAttemptStatus.FAILED.name()
                    : PaymentAttemptStatus.DUPLICATE_REFUNDED.name();
            tx.executeWithoutResult(status -> jdbc.sql("""
                    UPDATE lr_payment_attempt
                       SET status = ?, fail_reason = ?, updated_at = ?
                     WHERE id = ?
                    """)
                    .params(nextStatus, truncate255(refundOutcome.errorMessage()), nowCol, dup.id())
                    .update());
            audit.record("system:duplicate_guard", "PAYMENT_DUPLICATE_REFUND", "PAYMENT_ATTEMPT", dup.attemptNo(),
                    null, "{\"refundAttemptNo\":\"" + refundNo + "\",\"status\":\"" + refundOutcome.status() + "\"}");
        }
    }

    private OriginalRefundOutcome executeLockedChannelRefund(
            PaymentAttemptRecord originAttempt,
            String liOrderSn,
            Long refundCaseId,
            String afterSaleNo,
            String refundAttemptNo,
            long refundFen,
            String reason,
            String requestIp) {
        String code = PaymentChannelRegistry.normalize(originAttempt.channelCode());
        PaymentChannelAdapter adapter = registry.require(code);
        ChannelRuntimeConfig cfg = withAttemptSnapshot(channelStore.runtimeConfig(code), originAttempt);

        LocalDateTime nowCol = UtcColumns.toColumn(clock.instant());
        long refundRowId = tx.execute(status -> {
            GeneratedKeyHolder keys = new GeneratedKeyHolder();
            jdbc.sql("""
                    INSERT INTO lr_payment_refund_attempt (
                        refund_attempt_no, payment_attempt_id, li_order_sn, refund_case_id, after_sale_no,
                        channel_code, merchant_no, term_no, origin_attempt_no, origin_trade_no, origin_log_no,
                        refund_fen, status, reason, created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?, ?)
                    """)
                    .params(
                            refundAttemptNo,
                            originAttempt.id(),
                            liOrderSn,
                            refundCaseId,
                            afterSaleNo,
                            code,
                            originAttempt.merchantNo(),
                            originAttempt.termNo(),
                            originAttempt.attemptNo(),
                            originAttempt.channelTradeNo(),
                            originAttempt.channelLogNo(),
                            refundFen,
                            truncate255(reason),
                            nowCol,
                            nowCol)
                    .update(keys);
            return keys.getKey().longValue();
        });

        ChannelRefundResult result;
        try {
            result = adapter.refund(cfg, new ChannelRefundCommand(
                    refundAttemptNo,
                    originAttempt.attemptNo(),
                    liOrderSn,
                    originAttempt.merchantNo(),
                    originAttempt.termNo(),
                    originAttempt.channelTradeNo(),
                    originAttempt.channelLogNo(),
                    originAttempt.amountFen(),
                    refundFen,
                    reason,
                    requestIp));
        } catch (RuntimeException e) {
            log.error("调用原支付通道退款异常：channel={}, attemptNo={}", code, originAttempt.attemptNo(), e);
            result = new ChannelRefundResult(PaymentRefundStatus.FAILED, null, null, e.getMessage());
        }

        ChannelRefundResult finalResult = result;
        LocalDateTime doneCol = UtcColumns.toColumn(clock.instant());
        tx.executeWithoutResult(status -> jdbc.sql("""
                UPDATE lr_payment_refund_attempt
                   SET status = ?,
                       channel_refund_no = ?,
                       channel_refund_log_no = ?,
                       error_msg = ?,
                       refunded_at = ?,
                       updated_at = ?
                 WHERE id = ?
                """)
                .params(
                        finalResult.status().name(),
                        finalResult.channelRefundNo(),
                        finalResult.channelRefundLogNo(),
                        truncate255(finalResult.errorMessage()),
                        finalResult.status() == PaymentRefundStatus.SUCCEEDED ? doneCol : null,
                        doneCol,
                        refundRowId)
                .update());

        return new OriginalRefundOutcome(
                true,
                finalResult.status(),
                refundAttemptNo,
                code,
                finalResult.channelRefundNo(),
                finalResult.errorMessage());
    }

    private static ChannelRuntimeConfig withAttemptSnapshot(ChannelRuntimeConfig base, PaymentAttemptRecord attempt) {
        java.util.LinkedHashMap<String, String> merged = new java.util.LinkedHashMap<>(base.config());
        if (attempt.merchantNo() != null && !attempt.merchantNo().isBlank()) {
            merged.put("merchantNo", attempt.merchantNo());
        }
        if (attempt.termNo() != null && !attempt.termNo().isBlank()) {
            merged.put("termNo", attempt.termNo());
        }
        if (attempt.subAppId() != null && !attempt.subAppId().isBlank()) {
            merged.put("subAppId", attempt.subAppId());
        }
        return new ChannelRuntimeConfig(base.channelCode(), base.enabled(), Map.copyOf(merged), base.secrets());
    }

    private boolean claimQueryWindow(String attemptNo, Instant previousQueriedAt, Instant now) {
        LocalDateTime nowCol = UtcColumns.toColumn(now);
        if (previousQueriedAt == null) {
            return jdbc.sql("""
                    UPDATE lr_payment_attempt
                       SET last_queried_at = ?, updated_at = ?
                     WHERE attempt_no = ? AND status = 'CREATED' AND last_queried_at IS NULL
                    """)
                    .params(nowCol, nowCol, attemptNo)
                    .update() == 1;
        }
        LocalDateTime cutoff = UtcColumns.toColumn(now.minus(POLL_QUERY_THROTTLE));
        return jdbc.sql("""
                UPDATE lr_payment_attempt
                   SET last_queried_at = ?, updated_at = ?
                 WHERE attempt_no = ? AND status = 'CREATED' AND last_queried_at <= ?
                """)
                .params(nowCol, nowCol, attemptNo, cutoff)
                .update() == 1;
    }

    private void markLaunchFailed(String attemptNo, String reason) {
        LocalDateTime nowCol = UtcColumns.toColumn(clock.instant());
        tx.executeWithoutResult(status -> jdbc.sql("""
                UPDATE lr_payment_attempt
                   SET status = 'FAILED', fail_reason = ?, updated_at = ?
                 WHERE attempt_no = ? AND status = 'CREATED'
                """)
                .params(truncate255(reason), nowCol, attemptNo)
                .update());
    }

    private static String resolveNotifyUrl(ChannelRuntimeConfig runtimeConfig, String notifyBaseUrl, String channelCode) {
        String configured = runtimeConfig.configValue("notifyUrl");
        if (configured != null && !configured.isBlank()) {
            return configured.trim();
        }
        if (notifyBaseUrl == null || notifyBaseUrl.isBlank()) {
            return null;
        }
        String base = notifyBaseUrl.endsWith("/") ? notifyBaseUrl.substring(0, notifyBaseUrl.length() - 1) : notifyBaseUrl;
        return base + "/buyer/payment/cashierCallback/notify/" + channelCode;
    }

    private String generateNo(String prefix, Instant now) {
        byte[] rnd = new byte[5];
        random.nextBytes(rnd);
        return prefix + ATTEMPT_TS.format(now) + HexFormat.of().withUpperCase().formatHex(rnd);
    }

    private Optional<PaymentAttemptRecord> findByAttemptNo(String attemptNo) {
        if (attemptNo == null || attemptNo.isBlank()) {
            return Optional.empty();
        }
        return jdbc.sql(ATTEMPT_SELECT + " WHERE attempt_no = ?")
                .param(attemptNo.trim())
                .query(this::mapAttempt)
                .optional();
    }

    private List<PaymentAttemptRecord> findAttemptsByOrderSn(String orderSn) {
        return jdbc.sql(ATTEMPT_SELECT + """
                 WHERE li_order_sn = ? OR sn = ? OR JSON_CONTAINS(order_sns_json, JSON_QUOTE(?))
                 ORDER BY id ASC
                """)
                .params(orderSn, orderSn, orderSn)
                .query(this::mapAttempt)
                .list();
    }

    public PageResult<PaymentAttemptAuditView> listAttemptAudits(AttemptAuditQuery query) {
        AttemptAuditQuery q = query != null ? query : new AttemptAuditQuery(null, null, null, null, 1, 50);
        int current = q.current() != null && q.current() > 0 ? q.current() : 1;
        int size = PageResult.clampSize(q.limit() != null ? q.limit() : 50);
        int offset = PageResult.offset(current, size);

        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (q.orderSn() != null && !q.orderSn().isBlank()) {
            String osn = q.orderSn().trim();
            where.append(" AND (li_order_sn = ? OR sn = ? OR JSON_CONTAINS(order_sns_json, JSON_QUOTE(?)))");
            params.add(osn);
            params.add(osn);
            params.add(osn);
        }
        if (q.tradeSn() != null && !q.tradeSn().isBlank()) {
            where.append(" AND sn = ?");
            params.add(q.tradeSn().trim());
        }
        if (q.channelCode() != null && !q.channelCode().isBlank()) {
            where.append(" AND channel_code = ?");
            params.add(q.channelCode().trim().toUpperCase(Locale.ROOT));
        }
        if (q.status() != null && !q.status().isBlank()) {
            where.append(" AND status = ?");
            params.add(q.status().trim().toUpperCase(Locale.ROOT));
        }

        long total = jdbc.sql("SELECT COUNT(*) FROM lr_payment_attempt" + where)
                .params(params)
                .query(Long.class)
                .single();
        if (total == 0L) {
            return new PageResult<>(List.of(), 0L, current, size);
        }

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add(offset);

        List<PaymentAttemptAuditView> records = jdbc.sql("""
                SELECT attempt_no, order_type, sn, li_order_sn, CAST(order_sns_json AS CHAR) AS order_sns_json,
                       terminal, payment_method, channel_code, merchant_no, term_no,
                       channel_trade_no, channel_log_no, acc_trade_no, amount_fen,
                       status, is_settled_order_winner, fail_reason, paid_at, created_at
                  FROM lr_payment_attempt
                """ + where + " ORDER BY id DESC LIMIT ? OFFSET ?")
                .params(pageParams)
                .query((rs, rowNum) -> {
                    String liOrderSn = rs.getString("li_order_sn");
                    String sn = rs.getString("sn");
                    List<String> orderSns = readOrderSns(rs.getString("order_sns_json"));
                    String resolvedOrderSn = (liOrderSn != null && !liOrderSn.isBlank())
                            ? liOrderSn
                            : (!orderSns.isEmpty() ? String.join(",", orderSns) : sn);
                    return new PaymentAttemptAuditView(
                            rs.getString("attempt_no"),
                            rs.getString("order_type"),
                            resolvedOrderSn,
                            sn,
                            rs.getString("terminal"),
                            rs.getString("payment_method"),
                            rs.getString("channel_code"),
                            rs.getString("merchant_no"),
                            rs.getString("term_no"),
                            rs.getString("channel_trade_no"),
                            rs.getString("channel_log_no"),
                            rs.getString("acc_trade_no"),
                            rs.getLong("amount_fen"),
                            rs.getString("status"),
                            rs.getInt("is_settled_order_winner") != 0,
                            rs.getString("fail_reason"),
                            toInstant(rs.getObject("paid_at", LocalDateTime.class)),
                            toInstant(rs.getObject("created_at", LocalDateTime.class)));
                })
                .list();

        return new PageResult<>(records, total, current, size);
    }

    public PageResult<PaymentRefundAttemptAuditView> listRefundAttemptAudits(RefundAttemptAuditQuery query) {
        RefundAttemptAuditQuery q = query != null ? query : new RefundAttemptAuditQuery(null, null, null, null, 1, 50);
        int current = q.current() != null && q.current() > 0 ? q.current() : 1;
        int size = PageResult.clampSize(q.limit() != null ? q.limit() : 50);
        int offset = PageResult.offset(current, size);

        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (q.orderSn() != null && !q.orderSn().isBlank()) {
            where.append(" AND li_order_sn = ?");
            params.add(q.orderSn().trim());
        }
        if (q.afterSaleSn() != null && !q.afterSaleSn().isBlank()) {
            where.append(" AND after_sale_no = ?");
            params.add(q.afterSaleSn().trim());
        }
        if (q.channelCode() != null && !q.channelCode().isBlank()) {
            where.append(" AND channel_code = ?");
            params.add(q.channelCode().trim().toUpperCase(Locale.ROOT));
        }
        if (q.status() != null && !q.status().isBlank()) {
            where.append(" AND status = ?");
            params.add(q.status().trim().toUpperCase(Locale.ROOT));
        }

        long total = jdbc.sql("SELECT COUNT(*) FROM lr_payment_refund_attempt" + where)
                .params(params)
                .query(Long.class)
                .single();
        if (total == 0L) {
            return new PageResult<>(List.of(), 0L, current, size);
        }

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add(offset);

        List<PaymentRefundAttemptAuditView> records = jdbc.sql("""
                SELECT refund_attempt_no, li_order_sn, after_sale_no, origin_attempt_no,
                       channel_code, merchant_no, term_no, origin_trade_no, origin_log_no,
                       refund_fen, status, channel_refund_no, channel_refund_log_no,
                       reason, error_msg, refunded_at, created_at
                  FROM lr_payment_refund_attempt
                """ + where + " ORDER BY id DESC LIMIT ? OFFSET ?")
                .params(pageParams)
                .query((rs, rowNum) -> new PaymentRefundAttemptAuditView(
                        rs.getString("refund_attempt_no"),
                        rs.getString("li_order_sn"),
                        rs.getString("after_sale_no"),
                        rs.getString("origin_attempt_no"),
                        rs.getString("channel_code"),
                        rs.getString("merchant_no"),
                        rs.getString("term_no"),
                        rs.getString("origin_trade_no"),
                        rs.getString("origin_log_no"),
                        rs.getLong("refund_fen"),
                        rs.getString("status"),
                        rs.getString("channel_refund_no"),
                        rs.getString("channel_refund_log_no"),
                        rs.getString("reason"),
                        rs.getString("error_msg"),
                        toInstant(rs.getObject("refunded_at", LocalDateTime.class)),
                        toInstant(rs.getObject("created_at", LocalDateTime.class))))
                .list();

        return new PageResult<>(records, total, current, size);
    }

    private static final String ATTEMPT_SELECT = """
            SELECT id, attempt_no, order_type, sn, li_order_sn, CAST(order_sns_json AS CHAR) AS order_sns_json,
                   member_id, terminal, payment_method, channel_code, merchant_no, term_no, sub_appid,
                   launch_mode, action_type, CAST(launch_payload_json AS CHAR) AS launch_payload_json,
                   amount_fen, status, channel_trade_no, channel_log_no, acc_trade_no, counter_order_no,
                   is_settled_order_winner, last_queried_at, paid_at, expire_at
              FROM lr_payment_attempt
            """;

    private PaymentAttemptRecord mapAttempt(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        String actionRaw = rs.getString("action_type");
        String payloadJson = rs.getString("launch_payload_json");
        return new PaymentAttemptRecord(
                rs.getLong("id"),
                rs.getString("attempt_no"),
                rs.getString("order_type"),
                rs.getString("sn"),
                rs.getString("li_order_sn"),
                readOrderSns(rs.getString("order_sns_json")),
                rs.getString("member_id"),
                PaymentTerminal.valueOf(rs.getString("terminal")),
                PaymentMethod.valueOf(rs.getString("payment_method")),
                rs.getString("channel_code"),
                rs.getString("merchant_no"),
                rs.getString("term_no"),
                rs.getString("sub_appid"),
                rs.getString("launch_mode"),
                actionRaw == null ? null : PaymentActionType.fromWire(actionRaw),
                payloadJson == null ? Map.of() : readObjectMap(payloadJson),
                rs.getLong("amount_fen"),
                PaymentAttemptStatus.valueOf(rs.getString("status")),
                rs.getString("channel_trade_no"),
                rs.getString("channel_log_no"),
                rs.getString("acc_trade_no"),
                rs.getString("counter_order_no"),
                rs.getInt("is_settled_order_winner") != 0,
                toInstant(rs.getObject("last_queried_at", LocalDateTime.class)),
                toInstant(rs.getObject("paid_at", LocalDateTime.class)),
                toInstant(rs.getObject("expire_at", LocalDateTime.class)));
    }

    private static Instant toInstant(LocalDateTime col) {
        return col == null ? null : UtcColumns.fromColumn(col);
    }

    private List<String> readOrderSns(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            return json.readValue(raw, STRING_LIST_TYPE);
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private Map<String, Object> readObjectMap(String raw) {
        try {
            return json.readValue(raw, OBJECT_MAP_TYPE);
        } catch (RuntimeException e) {
            return Map.of();
        }
    }

    private String writeJson(Object obj) {
        try {
            return json.writeValueAsString(obj);
        } catch (RuntimeException e) {
            throw new IllegalStateException("序列化支付尝试单 JSON 失败", e);
        }
    }

    private static String truncate64(String s) {
        return s == null || s.length() <= 64 ? s : s.substring(0, 64);
    }

    private static String truncate255(String s) {
        return s == null || s.length() <= 255 ? s : s.substring(0, 255);
    }

    private static String nonBlankStringOrDefault(Object raw, String fallback) {
        String s = nullableNonBlankString(raw);
        return s != null ? s : fallback;
    }

    private static String nullableNonBlankString(Object raw) {
        if (raw == null) {
            return null;
        }
        String s = String.valueOf(raw).trim();
        return s.isEmpty() ? null : s;
    }

    private static String extractDiagnosticReason(Throwable e) {
        if (e == null) {
            return "未知异常";
        }
        String outer = e.getMessage() != null && !e.getMessage().isBlank()
                ? e.getMessage().trim()
                : e.getClass().getSimpleName();
        Throwable cause = e.getCause();
        if (cause != null && cause != e && cause.getMessage() != null && !cause.getMessage().isBlank()) {
            String inner = cause.getMessage().trim();
            if (!outer.contains(inner)) {
                return outer + " (" + inner + ")";
            }
        }
        return outer;
    }
}
