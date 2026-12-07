package com.liroam.pricing.fx;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.liroam.pricing.PricingSettings;
import com.sun.net.httpserver.HttpServer;

/**
 * 生产公网实时汇率源（er-api 主源 + frankfurter 备用源）单测。
 */
class PublicHttpFxRateSourceTest {

    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void defaultSettingUsesErApiInsteadOfMock() {
        assertThat(PricingSettings.FX_SOURCE.defaultValue()).isEqualTo("er-api");
    }

    @Test
    void fetchesFromPrimaryOpenErApiEndpoint() {
        server.createContext("/primary/HKD", exchange -> {
            byte[] body = """
                    {"result":"success","time_last_update_unix":1765065600,"base_code":"HKD","rates":{"CNY":0.851829,"USD":0.1285}}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        PublicHttpFxRateSource source = new PublicHttpFxRateSource(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
                baseUrl + "/primary",
                baseUrl + "/fallback");

        assertThat(source.key()).isEqualTo("er-api");
        FxQuote quote = source.fetch("HKD", "CNY");
        assertThat(quote.rate()).isEqualByComparingTo(new BigDecimal("0.851829"));
        assertThat(quote.publishedAt()).isEqualTo(Instant.ofEpochSecond(1765065600L));
        assertThat(quote.publishedRaw()).contains("0.851829");
        assertThat(quote.publishedRaw().length()).isLessThanOrEqualTo(64);
    }

    @Test
    void fallsBackToSecondaryEndpointWhenPrimaryFails() {
        AtomicInteger primaryCalls = new AtomicInteger();
        server.createContext("/primary/HKD", exchange -> {
            primaryCalls.incrementAndGet();
            exchange.sendResponseHeaders(502, -1);
            exchange.close();
        });
        server.createContext("/fallback", exchange -> {
            byte[] body = """
                    {"amount":1.0,"base":"HKD","date":"2026-12-07","rates":{"CNY":0.85151}}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        PublicHttpFxRateSource source = new PublicHttpFxRateSource(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
                baseUrl + "/primary",
                baseUrl + "/fallback");

        FxQuote quote = source.fetch("HKD", "CNY");
        assertThat(primaryCalls.get()).isEqualTo(1);
        assertThat(quote.rate()).isEqualByComparingTo(new BigDecimal("0.85151"));
        assertThat(quote.publishedAt()).isEqualTo(Instant.parse("2026-12-07T00:00:00Z"));
    }

    @Test
    void throwsDescriptiveExceptionWhenBothPrimaryAndFallbackFail() {
        server.createContext("/primary/HKD", exchange -> {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.createContext("/fallback", exchange -> {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });

        PublicHttpFxRateSource source = new PublicHttpFxRateSource(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(),
                baseUrl + "/primary",
                baseUrl + "/fallback");

        assertThatThrownBy(() -> source.fetch("HKD", "CNY"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HKD/CNY");
    }
}
