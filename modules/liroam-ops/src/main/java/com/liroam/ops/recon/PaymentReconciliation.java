package com.liroam.ops.recon;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

import com.liroam.common.setting.Settings;
import com.liroam.ops.recon.ReconRuns.DiffKind;
import com.liroam.ops.recon.ReconRuns.NewDiff;
import com.liroam.ops.recon.ReconRuns.Run;
import com.liroam.ops.recon.StatementCsv.Row;
import com.liroam.payment.BuiltInChannels;
import com.liroam.payment.PaymentChannelAdapter.StatementRow;
import com.liroam.payment.StatementCsvFormats;

/**
 * 下游支付日对账：支持全量标准账单（order_sn, trade_no, amount）及按收单通道编码（channelCode）隔离导入对账单。
 * 按通道对账时支持通过 {@code lr_payment_attempt} 的商户请求单号（attempt_no）或 14 位对账流水号（channel_log_no）反查商城订单号。
 */
public class PaymentReconciliation {

    public static final String KIND = "PAYMENT_DAILY";

    private final TransactionOperations tx;
    private final JdbcClient jdbc;
    private final ShellPayments shell;
    private final ReconRuns runs;
    private final Settings settings;

    public PaymentReconciliation(TransactionOperations tx, JdbcClient jdbc, ShellPayments shell, ReconRuns runs, Settings settings) {
        this.tx = tx;
        this.jdbc = jdbc;
        this.shell = shell;
        this.runs = runs;
        this.settings = settings;
    }

    public Run run(LocalDate day, String csv, String actor) {
        return run(day, null, csv, actor);
    }

    public Run run(LocalDate day, String channelCode, String csv, String actor) {
        if (channelCode == null || channelCode.isBlank()) {
            return runLegacyAllChannels(day, csv, actor);
        }
        String normalizedChannel = channelCode.trim().toUpperCase(Locale.ROOT);
        List<StatementRow> parsedRows = StatementCsvFormats.parseStandard(csv);

        Map<String, Long> theirs = new LinkedHashMap<>();
        Map<String, String> tradeNos = new LinkedHashMap<>();
        List<ResolvedStatementLine> statementLines = new ArrayList<>(parsedRows.size());

        for (StatementRow r : parsedRows) {
            String resolvedOrderSn = resolveOrderSn(r);
            String keyRef = resolvedOrderSn != null ? resolvedOrderSn
                    : (r.attemptNo() != null ? r.attemptNo() : r.channelLogNo());
            if (keyRef == null || keyRef.isBlank() || keyRef.length() > 64) {
                continue;
            }
            String effectiveTradeNo = r.channelLogNo() != null ? r.channelLogNo() : r.channelTradeNo();
            theirs.merge(keyRef, r.amountFen(), Long::sum);
            tradeNos.put(keyRef, effectiveTradeNo);
            statementLines.add(new ResolvedStatementLine(keyRef, effectiveTradeNo, r.amountFen()));
        }

        Set<String> methods = Arrays.stream(settings.get(ReconSettings.PAYMENT_METHODS).split(","))
                .map(String::trim)
                .filter(m -> !m.isEmpty())
                .collect(Collectors.toSet());

        List<ShellPayments.PaidOrder> allDayOrders = shell.paidOrders(day);
        Map<String, String> paidOrderChannels = loadPaidAttemptChannels(
                allDayOrders.stream().map(ShellPayments.PaidOrder::orderSn).toList());

        Map<String, Long> ours = new LinkedHashMap<>();
        for (ShellPayments.PaidOrder o : allDayOrders) {
            if (!methods.contains(o.paymentMethod())) {
                continue;
            }
            if (belongsToChannel(o, normalizedChannel, paidOrderChannels.get(o.orderSn()))) {
                ours.merge(o.orderSn(), o.amountFen(), Long::sum);
            }
        }

        List<NewDiff> diffs = new ArrayList<>();
        int matched = 0;
        for (Map.Entry<String, Long> o : ours.entrySet()) {
            Long their = theirs.get(o.getKey());
            if (their == null) {
                diffs.add(new NewDiff(DiffKind.MISSING_THEIRS, o.getKey(), null, o.getValue(), null));
            } else if (their.longValue() != o.getValue()) {
                diffs.add(new NewDiff(DiffKind.AMOUNT, o.getKey(), tradeNos.get(o.getKey()), o.getValue(), their));
            } else {
                matched++;
            }
        }
        theirs.forEach((sn, amount) -> {
            if (!ours.containsKey(sn)) {
                diffs.add(new NewDiff(DiffKind.MISSING_OURS, null, sn, null, amount));
            }
        });

        int matchedCount = matched;
        long runId = tx.execute(s -> {
            long id = runs.record(KIND, day.toString(), normalizedChannel, matchedCount, diffs, "CNY", actor);
            for (ResolvedStatementLine line : statementLines) {
                String tradeNo = (line.tradeNo() == null || line.tradeNo().isBlank() || "-".equals(line.tradeNo()))
                        ? null : line.tradeNo();
                jdbc.sql("INSERT INTO lr_payment_statement_line (run_id, order_sn, trade_no, amount_fen) VALUES (?, ?, ?, ?)")
                        .params(id, line.orderSn(), tradeNo, line.amountFen())
                        .update();
            }
            return id;
        });
        return runs.run(runId);
    }

    private Run runLegacyAllChannels(LocalDate day, String csv, String actor) {
        List<Row> rows = StatementCsv.parse(csv, "order_sn", "trade_no", "amount");
        Map<String, Long> theirs = new LinkedHashMap<>();
        Map<String, String> tradeNos = new LinkedHashMap<>();
        for (Row r : rows) {
            String sn = r.get("order_sn");
            if (sn.isEmpty() || sn.length() > 64) {
                throw StatementCsv.bad(r, "订单号为空或过长");
            }
            theirs.merge(sn, StatementCsv.minor(r, "amount"), Long::sum);
            tradeNos.put(sn, r.get("trade_no"));
        }
        Set<String> methods = Arrays.stream(settings.get(ReconSettings.PAYMENT_METHODS).split(",")).map(String::trim).filter(m -> !m.isEmpty())
                .collect(Collectors.toSet());
        Map<String, Long> ours = new LinkedHashMap<>();
        for (ShellPayments.PaidOrder o : shell.paidOrders(day)) {
            if (methods.contains(o.paymentMethod())) {
                ours.merge(o.orderSn(), o.amountFen(), Long::sum);
            }
        }
        List<NewDiff> diffs = new ArrayList<>();
        int matched = 0;
        for (Map.Entry<String, Long> o : ours.entrySet()) {
            Long their = theirs.get(o.getKey());
            if (their == null) {
                diffs.add(new NewDiff(DiffKind.MISSING_THEIRS, o.getKey(), null, o.getValue(), null));
            } else if (their.longValue() != o.getValue()) {
                diffs.add(new NewDiff(DiffKind.AMOUNT, o.getKey(), tradeNos.get(o.getKey()), o.getValue(), their));
            } else {
                matched++;
            }
        }
        theirs.forEach((sn, amount) -> {
            if (!ours.containsKey(sn)) {
                diffs.add(new NewDiff(DiffKind.MISSING_OURS, null, sn, null, amount));
            }
        });
        int matchedCount = matched;
        long runId = tx.execute(s -> {
            long id = runs.record(KIND, day.toString(), null, matchedCount, diffs, "CNY", actor);
            for (Row r : rows) {
                jdbc.sql("INSERT INTO lr_payment_statement_line (run_id, order_sn, trade_no, amount_fen) VALUES (?, ?, ?, ?)")
                        .params(id, r.get("order_sn"), r.get("trade_no").isEmpty() ? null : r.get("trade_no"), StatementCsv.minor(r, "amount")).update();
            }
            return id;
        });
        return runs.run(runId);
    }

    private String resolveOrderSn(StatementRow row) {
        if (row.orderSn() != null && !row.orderSn().isBlank()) {
            return row.orderSn().trim();
        }
        if (row.attemptNo() != null && !row.attemptNo().isBlank()) {
            List<String> byAttempt = jdbc.sql("""
                    SELECT COALESCE(li_order_sn, sn) FROM lr_payment_attempt WHERE attempt_no = ? LIMIT 1
                    """)
                    .param(row.attemptNo().trim())
                    .query(String.class)
                    .list();
            if (!byAttempt.isEmpty() && byAttempt.getFirst() != null && !byAttempt.getFirst().isBlank()) {
                return byAttempt.getFirst();
            }
        }
        if (row.channelLogNo() != null && !row.channelLogNo().isBlank()) {
            List<String> byLogNo = jdbc.sql("""
                    SELECT COALESCE(li_order_sn, sn) FROM lr_payment_attempt WHERE channel_log_no = ? ORDER BY id DESC LIMIT 1
                    """)
                    .param(row.channelLogNo().trim())
                    .query(String.class)
                    .list();
            if (!byLogNo.isEmpty() && byLogNo.getFirst() != null && !byLogNo.getFirst().isBlank()) {
                return byLogNo.getFirst();
            }
        }
        return null;
    }

    private Map<String, String> loadPaidAttemptChannels(List<String> orderSns) {
        Map<String, String> result = new HashMap<>();
        if (orderSns == null || orderSns.isEmpty()) {
            return result;
        }
        jdbc.sql("""
                SELECT COALESCE(li_order_sn, sn) AS order_ref, channel_code
                  FROM lr_payment_attempt
                 WHERE status IN ('SUCCEEDED', 'PAID') AND COALESCE(li_order_sn, sn) IN (:sns)
                """)
                .param("sns", orderSns)
                .query((rs, rowNum) -> Map.entry(rs.getString("order_ref"), rs.getString("channel_code")))
                .list()
                .forEach(e -> result.put(e.getKey(), e.getValue()));
        return result;
    }

    private static boolean belongsToChannel(
            ShellPayments.PaidOrder order,
            String targetChannelCode,
            String recordedAttemptChannel) {
        if (recordedAttemptChannel != null && !recordedAttemptChannel.isBlank()) {
            return targetChannelCode.equalsIgnoreCase(recordedAttemptChannel);
        }
        if (BuiltInChannels.WECHAT_DIRECT.equalsIgnoreCase(targetChannelCode)) {
            return "WECHAT".equalsIgnoreCase(order.paymentMethod());
        }
        if (BuiltInChannels.ALIPAY_DIRECT.equalsIgnoreCase(targetChannelCode)) {
            return "ALIPAY".equalsIgnoreCase(order.paymentMethod());
        }
        return false;
    }

    private record ResolvedStatementLine(String orderSn, String tradeNo, long amountFen) {
    }
}
