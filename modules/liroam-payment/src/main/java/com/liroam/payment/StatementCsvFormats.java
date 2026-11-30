package com.liroam.payment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.liroam.common.web.UserFacingException;
import com.liroam.payment.PaymentChannelAdapter.StatementRow;

/**
 * 通用 CSV 账单解析工具：支持标准 {@code order_sn,trade_no,amount} 及含 {@code out_trade_no} / {@code log_no} 列的聚合账单。
 */
public final class StatementCsvFormats {

    private StatementCsvFormats() {
    }

    public static List<StatementRow> parseStandard(String csv) {
        if (csv == null || csv.isBlank()) {
            throw new UserFacingException("对账单内容为空");
        }
        String[] lines = csv.replace("\uFEFF", "").split("\\R");
        int headerLineIdx = -1;
        Map<String, Integer> header = new HashMap<>();
        for (int i = 0; i < lines.length; i++) {
            String rawLine = lines[i].trim();
            if (rawLine.isEmpty() || rawLine.startsWith("#")) {
                continue;
            }
            List<String> cols = splitCsvLine(rawLine);
            Map<String, Integer> candidate = new HashMap<>();
            for (int c = 0; c < cols.size(); c++) {
                candidate.put(cleanCell(cols.get(c)).toLowerCase(Locale.ROOT), c);
            }
            if ((candidate.containsKey("order_sn") || candidate.containsKey("out_trade_no") || candidate.containsKey("商户订单号")
                    || candidate.containsKey("商户请求流水号") || candidate.containsKey("log_no") || candidate.containsKey("流水号")
                    || candidate.containsKey("对账单流水号"))
                    && (candidate.containsKey("amount") || candidate.containsKey("交易金额") || candidate.containsKey("订单金额"))) {
                headerLineIdx = i;
                header = candidate;
                break;
            }
        }
        if (headerLineIdx < 0) {
            throw new UserFacingException("对账单缺少订单号列（order_sn / out_trade_no / 流水号）或金额列（amount / 交易金额）");
        }

        List<StatementRow> rows = new ArrayList<>();
        for (int i = headerLineIdx + 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("总笔数") || line.startsWith("合计")) {
                continue;
            }
            List<String> cols = splitCsvLine(line);
            String txType = cell(cols, header, "trade_type", "交易类型", "业务类型");
            if (txType != null && (txType.contains("退款") || txType.equalsIgnoreCase("REFUND"))) {
                continue;
            }
            String txStatus = cell(cols, header, "status", "trade_status", "交易状态");
            if (txStatus != null && !txStatus.isBlank()
                    && !txStatus.contains("成功") && !txStatus.equalsIgnoreCase("SUCCESS") && !txStatus.equalsIgnoreCase("S")) {
                continue;
            }

            String orderSn = cell(cols, header, "order_sn", "商城订单号");
            String attemptNo = cell(cols, header, "out_trade_no", "attempt_no", "商户订单号", "商户请求流水号", "外部订单号");
            String logNo = cell(cols, header, "log_no", "对账单流水号", "对账流水号", "流水号");
            String tradeNo = cell(cols, header, "trade_no", "交易流水号", "渠道流水号");
            if ((tradeNo == null || tradeNo.isBlank()) && logNo != null && !logNo.isBlank()) {
                tradeNo = logNo;
            }
            String amountRaw = cell(cols, header, "amount", "交易金额", "订单金额", "实收金额");
            if ((orderSn == null || orderSn.isBlank())
                    && (attemptNo == null || attemptNo.isBlank())
                    && (logNo == null || logNo.isBlank())) {
                continue;
            }
            if (amountRaw == null || amountRaw.isBlank()) {
                throw new UserFacingException("对账单第 " + (i + 1) + " 行金额为空");
            }
            long amountFen = parseYuanToFen(amountRaw, i + 1);
            if (amountFen < 0) {
                continue;
            }
            rows.add(new StatementRow(blankToNull(orderSn), blankToNull(attemptNo), blankToNull(logNo),
                    tradeNo == null || tradeNo.isBlank() ? "-" : tradeNo, amountFen));
        }
        return rows;
    }

    public static long parseYuanToFen(String raw, int lineNo) {
        try {
            BigDecimal yuan = new BigDecimal(cleanCell(raw).replace(",", ""));
            return yuan.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
        } catch (RuntimeException e) {
            throw new UserFacingException("对账单第 " + lineNo + " 行金额格式不对：" + raw);
        }
    }

    private static String cell(List<String> cols, Map<String, Integer> header, String... names) {
        for (String name : names) {
            Integer idx = header.get(name.toLowerCase(Locale.ROOT));
            if (idx != null && idx < cols.size()) {
                String v = cleanCell(cols.get(idx));
                if (!v.isEmpty()) {
                    return v;
                }
            }
        }
        return null;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public static String cleanCell(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.startsWith("`")) {
            s = s.substring(1).trim();
        }
        if (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2) {
            s = s.substring(1, s.length() - 1).replace("\"\"", "\"").trim();
        }
        if (s.startsWith("`")) {
            s = s.substring(1).trim();
        }
        return s;
    }

    public static List<String> splitCsvLine(String line) {
        List<String> result = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (ch == ',' && !inQuotes) {
                result.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        result.add(cur.toString());
        return result;
    }
}
