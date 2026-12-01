package com.liroam.pricing.region;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 资费表运营商原始名称（{@code lr_tariff_line.carrier_raw}）的买家展示清洗唯一出口。
 * 剥离上游批发侧内部标记（如 {@code (& ALL)}、{@code (&ALL)}），规范化括号别名与首尾分隔符，并按大小写不敏感去重排序。
 */
public final class CarrierNames {

    private static final Pattern PAREN_AND_ALL = Pattern.compile("\\(\\s*&\\s*all\\s*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE_AND_ALL = Pattern.compile("(?:^|\\s+)&\\s*all(?=\\s|$)", Pattern.CASE_INSENSITIVE);
    private static final Pattern EMPTY_PARENS = Pattern.compile("\\(\\s*\\)");
    private static final Pattern PAREN_INNER_SPACE = Pattern.compile("\\(\\s*([^()]+?)\\s*\\)");
    private static final Pattern WORD_TIGHT_PAREN = Pattern.compile("(?<=[A-Za-z0-9\\u4e00-\\u9fff])\\(");
    private static final Pattern EDGE_PUNCT = Pattern.compile("^[\\s/,;]+|[\\s/,;]+$");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

    private CarrierNames() {
    }

    /** 清洗单条运营商原始文本；占位符 {@code "-"} 或空文本返回空串。 */
    public static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        String s = PAREN_AND_ALL.matcher(raw).replaceAll(" ");
        s = BARE_AND_ALL.matcher(s).replaceAll(" ");
        s = EMPTY_PARENS.matcher(s).replaceAll(" ");
        s = PAREN_INNER_SPACE.matcher(s).replaceAll("($1)");
        s = WORD_TIGHT_PAREN.matcher(s).replaceAll(" (");
        s = EDGE_PUNCT.matcher(s).replaceAll("");
        s = MULTI_SPACE.matcher(s).replaceAll(" ").strip();
        return "-".equals(s) ? "" : s;
    }

    /** 批量清洗、按大小写不敏感去重（优先保留大写字母更完整的写法，如 {@code MobiCom} 优于 {@code Mobicom}）并按字母序排列。 */
    public static List<String> cleanAll(Collection<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Map<String, String> byLower = new LinkedHashMap<>();
        for (String item : raw) {
            String cleaned = clean(item);
            if (cleaned.isEmpty()) {
                continue;
            }
            String key = cleaned.toLowerCase(Locale.ROOT);
            byLower.merge(key, cleaned, CarrierNames::preferCasing);
        }
        return byLower.values().stream()
                .sorted(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder()))
                .toList();
    }

    /** 在文本（如区域备注）中剥离批发侧 {@code (& ALL)} 标记，不改动其余标点与中文排版。 */
    public static String stripWholesaleMarkers(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        return Pattern.compile("(?:(?<=\\S)\\s*\\(\\s*&\\s*all\\s*\\)|\\(\\s*&\\s*all\\s*\\)\\s*)", Pattern.CASE_INSENSITIVE)
                .matcher(text)
                .replaceAll("");
    }

    private static String preferCasing(String existing, String candidate) {
        int existingUpper = countUpper(existing);
        int candidateUpper = countUpper(candidate);
        if (candidateUpper != existingUpper) {
            return candidateUpper > existingUpper ? candidate : existing;
        }
        return existing.compareTo(candidate) <= 0 ? existing : candidate;
    }

    private static int countUpper(String s) {
        int count = 0;
        for (int i = 0; i < s.length(); i++) {
            if (Character.isUpperCase(s.charAt(i))) {
                count++;
            }
        }
        return count;
    }
}
