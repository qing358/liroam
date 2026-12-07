package com.liroam.pricing.fx;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 公网实时汇率源（key = {@code er-api}）：
 * <ul>
 *   <li>主源：{@code https://open.er-api.com/v6/latest/{BASE}}（ExchangeRate-API 公开免 Key 节点）</li>
 *   <li>备用源：{@code https://api.frankfurter.dev/v1/latest?base={BASE}&symbols={QUOTE}}（欧洲央行公开节点）</li>
 * </ul>
 */
public class PublicHttpFxRateSource implements FxRateSource {

    public static final String KEY = "er-api";
    private static final String DEFAULT_PRIMARY_BASE_URL = "https://open.er-api.com/v6/latest";
    private static final String DEFAULT_FALLBACK_BASE_URL = "https://api.frankfurter.dev/v1/latest";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final Pattern UNIX_TIME_PATTERN = Pattern.compile("\"time_last_update_unix\"\\s*:\\s*(\\d+)");
    private static final Pattern DATE_PATTERN = Pattern.compile("\"date\"\\s*:\\s*\"(\\d{4}-\\d{2}-\\d{2})\"");

    private final HttpClient http;
    private final String primaryBaseUrl;
    private final String fallbackBaseUrl;

    public PublicHttpFxRateSource() {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(8))
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build(),
                DEFAULT_PRIMARY_BASE_URL,
                DEFAULT_FALLBACK_BASE_URL);
    }

    public PublicHttpFxRateSource(HttpClient http, String primaryBaseUrl, String fallbackBaseUrl) {
        this.http = Objects.requireNonNull(http, "http");
        this.primaryBaseUrl = stripTrailingSlash(Objects.requireNonNull(primaryBaseUrl, "primaryBaseUrl"));
        this.fallbackBaseUrl = stripTrailingSlash(Objects.requireNonNull(fallbackBaseUrl, "fallbackBaseUrl"));
    }

    @Override
    public String key() {
        return KEY;
    }

    @Override
    public FxQuote fetch(String baseCurrency, String quoteCurrency) {
        String base = baseCurrency.trim().toUpperCase();
        String quote = quoteCurrency.trim().toUpperCase();
        Exception primaryError = null;
        try {
            return fetchFromPrimary(base, quote);
        } catch (Exception e) {
            primaryError = e;
        }
        try {
            return fetchFromFallback(base, quote);
        } catch (Exception fallbackError) {
            throw new IllegalStateException(
                    "实时汇率源不可达（" + base + "/" + quote + "）：" + primaryError.getMessage() + "；备用源：" + fallbackError.getMessage(),
                    fallbackError);
        }
    }

    private FxQuote fetchFromPrimary(String base, String quote) throws Exception {
        URI uri = URI.create(primaryBaseUrl + "/" + base);
        String body = getJson(uri);
        BigDecimal rate = extractRate(body, quote, "主汇率源");
        Matcher timeMatcher = UNIX_TIME_PATTERN.matcher(body);
        Instant publishedAt = timeMatcher.find()
                ? Instant.ofEpochSecond(Long.parseLong(timeMatcher.group(1)))
                : Instant.now();
        return new FxQuote(rate, publishedAt, compactPublishedRaw(base, quote, rate, publishedAt.toString()));
    }

    private FxQuote fetchFromFallback(String base, String quote) throws Exception {
        URI uri = URI.create(fallbackBaseUrl + "?base=" + base + "&symbols=" + quote);
        String body = getJson(uri);
        BigDecimal rate = extractRate(body, quote, "备用汇率源");
        Matcher dateMatcher = DATE_PATTERN.matcher(body);
        Instant publishedAt = Instant.now();
        String rawDate = null;
        if (dateMatcher.find()) {
            rawDate = dateMatcher.group(1);
            try {
                publishedAt = LocalDate.parse(rawDate).atStartOfDay(ZoneOffset.UTC).toInstant();
            } catch (Exception ignored) {
                publishedAt = Instant.now();
            }
        }
        return new FxQuote(rate, publishedAt, compactPublishedRaw(base, quote, rate, rawDate != null ? rawDate : publishedAt.toString()));
    }

    private static String compactPublishedRaw(String base, String quote, BigDecimal rate, String timeToken) {
        String raw = base + "/" + quote + "=" + rate.stripTrailingZeros().toPlainString() + "@" + timeToken;
        return raw.length() <= 64 ? raw : raw.substring(0, 64);
    }

    private static BigDecimal extractRate(String body, String quote, String sourceName) {
        int ratesIdx = body.indexOf("\"rates\"");
        String scope = ratesIdx >= 0 ? body.substring(ratesIdx) : body;
        Pattern quotePattern = Pattern.compile("\"" + Pattern.quote(quote) + "\"\\s*:\\s*([+-]?\\d+(?:\\.\\d+)?)");
        Matcher m = quotePattern.matcher(scope);
        if (!m.find()) {
            throw new IllegalStateException(sourceName + "响应缺少 " + quote + " 汇率");
        }
        BigDecimal rate = new BigDecimal(m.group(1));
        if (rate.signum() <= 0) {
            throw new IllegalStateException(sourceName + "返回非正汇率：" + rate);
        }
        return rate;
    }

    private String getJson(URI uri) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("User-Agent", "Liroam-Pricing/1.0")
                .GET()
                .build();
        HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + resp.statusCode());
        }
        return resp.body();
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
