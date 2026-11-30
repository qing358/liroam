package com.liroam.payment.adapter.lakala;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import com.liroam.payment.PaymentActionType;
import com.liroam.payment.PaymentChannelAdapter.ChannelLaunchCommand;
import com.liroam.payment.PaymentChannelAdapter.ChannelLaunchResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelNotifyResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelQueryCommand;
import com.liroam.payment.PaymentChannelAdapter.ChannelQueryResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelRefundCommand;
import com.liroam.payment.PaymentChannelAdapter.ChannelRefundResult;
import com.liroam.payment.PaymentChannelAdapter.ChannelRuntimeConfig;
import com.liroam.payment.PaymentChannelAdapter.ProbeResult;
import com.liroam.payment.PaymentChannelAdapter.RawNotifyRequest;
import com.liroam.payment.PaymentChannelAdapter.RemoteTradeState;
import com.liroam.payment.PaymentMethod;
import com.liroam.payment.PaymentRefundStatus;
import com.liroam.payment.PaymentTerminal;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class LakalaPaymentChannelAdapterTest {

    private static KeyPair merchantKeyPair;
    private static String merchantPrivateKeyPem;

    private static KeyPair gatewayV1KeyPair;
    private static String gatewayV1CertPem;

    private static KeyPair gatewayV2KeyPair;
    private static String gatewayV2CertPem;

    private static KeyPair attackerKeyPair;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final Clock fixedClock = Clock.fixed(Instant.parse("2026-11-30T09:00:00Z"), ZoneOffset.UTC);

    private HttpServer gatewayStub;
    private String baseUrl;
    private final AtomicReference<CapturedRequest> lastRequest = new AtomicReference<>();
    private volatile StubResponder responder;

    private LakalaPaymentChannelAdapter adapter;

    record CapturedRequest(String path, String authorization, String rawBody) {}

    @FunctionalInterface
    interface StubResponder {
        StubReply handle(CapturedRequest request) throws Exception;
    }

    record StubReply(int status, String body, PrivateKey signKey, String serialHex, boolean tamperSignature) {}

    @BeforeAll
    static void generateSyntheticKeysAndCerts() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);

        merchantKeyPair = kpg.generateKeyPair();
        merchantPrivateKeyPem = toPkcs8PrivateKeyPem(merchantKeyPair.getPrivate());

        gatewayV1KeyPair = kpg.generateKeyPair();
        gatewayV1CertPem = generateSelfSignedCertPem(gatewayV1KeyPair, new BigInteger("100001", 16), "LKL-GW-V1-TEST");

        gatewayV2KeyPair = kpg.generateKeyPair();
        gatewayV2CertPem = generateSelfSignedCertPem(gatewayV2KeyPair, new BigInteger("200002", 16), "LKL-GW-V2-TEST");

        attackerKeyPair = kpg.generateKeyPair();

        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        X509Certificate c1 = (X509Certificate) cf.generateCertificate(
                new ByteArrayInputStream(gatewayV1CertPem.getBytes(StandardCharsets.UTF_8)));
        assertThat(c1.getPublicKey()).isEqualTo(gatewayV1KeyPair.getPublic());
    }

    @BeforeEach
    void startGatewayStub() throws IOException {
        gatewayStub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        gatewayStub.createContext("/", this::dispatchStub);
        gatewayStub.start();
        baseUrl = "http://127.0.0.1:" + gatewayStub.getAddress().getPort();
        adapter = new LakalaPaymentChannelAdapter(jsonMapper, HttpClient.newHttpClient(), fixedClock);
    }

    @AfterEach
    void stopGatewayStub() {
        if (gatewayStub != null) {
            gatewayStub.stop(0);
        }
    }

    @Test
    void envVarNamesBindCleanlyToLakalaPropertiesAndDefaultProvider(@TempDir Path tempDir) throws Exception {
        Path keyFile = tempDir.resolve("merchant-key.pem");
        Path cert1File = tempDir.resolve("gw-v1.cer");
        Path cert2File = tempDir.resolve("gw-v2.cer");
        Files.writeString(keyFile, merchantPrivateKeyPem);
        Files.writeString(cert1File, gatewayV1CertPem);
        Files.writeString(cert2File, gatewayV2CertPem);

        Map<String, String> envProps = Map.of(
                "liroam.lakala.base-url", baseUrl,
                "liroam.lakala.app-id", "TEST_APP_001",
                "liroam.lakala.serial-no", "SERIAL_TEST_001",
                "liroam.lakala.merchant-no", "822000000000001",
                "liroam.lakala.term-no", "T0000001",
                "liroam.lakala.private-key-path", keyFile.toString(),
                "liroam.lakala.cert-paths", cert1File + "," + cert2File
        );

        LakalaProperties bound = new Binder(new MapConfigurationPropertySource(envProps))
                .bind("liroam.lakala", LakalaProperties.class)
                .get();

        assertThat(bound.getBaseUrl()).isEqualTo(baseUrl);
        assertThat(bound.getAppId()).isEqualTo("TEST_APP_001");
        assertThat(bound.getSerialNo()).isEqualTo("SERIAL_TEST_001");
        assertThat(bound.getMerchantNo()).isEqualTo("822000000000001");
        assertThat(bound.getTermNo()).isEqualTo("T0000001");
        assertThat(bound.getCertPaths()).containsExactly(cert1File.toString(), cert2File.toString());

        LakalaDefaultConfigProvider provider = new LakalaDefaultConfigProvider(bound);
        ChannelRuntimeConfig runtimeConfig = new ChannelRuntimeConfig(
                "LAKALA", true, provider.defaultConfig(), provider.defaultSecrets());
        assertThat(adapter.checkReadiness(runtimeConfig).ready()).isTrue();
    }

    @Test
    void wechatMpWithoutSubAppIdUsesCounterSpecialCreateAndReturnsMpEmbedded() {
        responder = req -> {
            assertThat(req.path()).isEqualTo("/api/v3/ccss/counter/order/special_create");
            verifyMerchantRequestSignature(req);
            JsonNode root = jsonMapper.readTree(req.rawBody());
            JsonNode reqData = root.path("req_data");
            assertThat(reqData.path("out_order_no").asText()).isEqualTo("PA20261130001");
            assertThat(reqData.path("merchant_no").asText()).isEqualTo("822000000000001");
            assertThat(reqData.path("total_amount").asLong()).isEqualTo(9900L);
            assertThat(reqData.path("settle_type").asText()).isEqualTo("0");
            assertThat(reqData.path("counter_param").asText()).contains("WECHAT");

            String resp = """
                    {
                      "code": "000000",
                      "msg": "成功",
                      "resp_time": "20261130170001",
                      "resp_data": {
                        "merchant_no": "822000000000001",
                        "out_order_no": "PA20261130001",
                        "pay_order_no": "PAY202611300001",
                        "channel_id": "822000",
                        "counter_url": "https://counter.test.example/cashier?q=TOKEN_EMBED_123"
                      }
                    }
                    """;
            return new StubReply(200, resp, gatewayV2KeyPair.getPrivate(), "200002", false);
        };

        ChannelRuntimeConfig cfg = baseRuntimeConfig(null);
        ChannelLaunchResult out = adapter.launch(cfg, new ChannelLaunchCommand(
                "PA20261130001",
                "ORDER",
                "O20261130001",
                List.of("O20261130001"),
                "M001",
                PaymentTerminal.WECHAT_MP,
                PaymentMethod.WECHAT,
                9900L,
                "日本 7 天 eSIM",
                "127.0.0.1",
                "https://shop.example.com/buyer/payment/cashierCallback/notify/LAKALA",
                "https://shop.example.com/pay/done",
                null,
                null,
                fixedClock.instant().plusSeconds(900)));

        assertThat(out.action()).isEqualTo(PaymentActionType.MP_EMBEDDED);
        assertThat(out.merchantNo()).isEqualTo("822000000000001");
        assertThat(out.termNo()).isEqualTo("T0000001");
        assertThat(out.launchMode()).isEqualTo("CCSS_COUNTER");
        assertThat(out.counterOrderNo()).isEqualTo("PAY202611300001");
        assertThat(out.payload()).containsEntry("appId", "wx889424d565967811");
        assertThat(String.valueOf(out.payload().get("path"))).contains("TOKEN_EMBED_123");
    }

    @Test
    void wechatMpWithSubAppIdAndOpenIdUsesPreorder71AndReturnsMpPay() {
        responder = req -> {
            assertThat(req.path()).isEqualTo("/api/v3/labs/trans/preorder");
            verifyMerchantRequestSignature(req);
            JsonNode reqData = jsonMapper.readTree(req.rawBody()).path("req_data");
            assertThat(reqData.path("account_type").asText()).isEqualTo("WECHAT");
            assertThat(reqData.path("trans_type").asText()).isEqualTo("71");
            assertThat(reqData.path("acc_busi_fields").path("sub_appid").asText()).isEqualTo("wx1111222233334444");
            assertThat(reqData.path("acc_busi_fields").path("user_id").asText()).isEqualTo("oOpenId_test_99");

            String resp = """
                    {
                      "code": "BBS00000",
                      "msg": "成功",
                      "resp_time": "20261130170002",
                      "resp_data": {
                        "merchant_no": "822000000000001",
                        "out_trade_no": "PA20261130002",
                        "trade_no": "202611301100998877",
                        "log_no": "66202611300002",
                        "acc_resp_fields": {
                          "app_id": "wx1111222233334444",
                          "time_stamp": "1764493200",
                          "nonce_str": "nonce123456",
                          "package": "prepay_id=wx301700001",
                          "sign_type": "RSA",
                          "pay_sign": "wxPaySignBase64=="
                        }
                      }
                    }
                    """;
            return new StubReply(200, resp, gatewayV1KeyPair.getPrivate(), "100001", false);
        };

        ChannelRuntimeConfig cfg = baseRuntimeConfig("wx1111222233334444");
        ChannelLaunchResult out = adapter.launch(cfg, new ChannelLaunchCommand(
                "PA20261130002",
                "ORDER",
                "O20261130002",
                List.of("O20261130002"),
                "M002",
                PaymentTerminal.WECHAT_MP,
                PaymentMethod.WECHAT,
                5800L,
                "韩国 5 天漫游包",
                "127.0.0.1",
                "https://shop.example.com/buyer/payment/cashierCallback/notify/LAKALA",
                null,
                "oOpenId_test_99",
                null,
                fixedClock.instant().plusSeconds(900)));

        assertThat(out.action()).isEqualTo(PaymentActionType.MP_PAY);
        assertThat(out.subAppId()).isEqualTo("wx1111222233334444");
        assertThat(out.launchMode()).isEqualTo("PREORDER");
        assertThat(out.payload())
                .containsEntry("timeStamp", "1764493200")
                .containsEntry("nonceStr", "nonce123456")
                .containsEntry("package", "prepay_id=wx301700001")
                .containsEntry("signType", "RSA")
                .containsEntry("paySign", "wxPaySignBase64==");
    }

    @Test
    void alipayPcUsesPreorder41QrcodeAndUnionpayUsesCounterSpecialCreateAndTamperedGatewayRespIsRejected() {
        responder = req -> {
            assertThat(req.path()).isEqualTo("/api/v3/labs/trans/preorder");
            JsonNode reqData = jsonMapper.readTree(req.rawBody()).path("req_data");
            assertThat(reqData.path("account_type").asText()).isEqualTo("ALIPAY");
            assertThat(reqData.path("trans_type").asText()).isEqualTo("41");
            String resp = """
                    {
                      "code": "BBS00000",
                      "msg": "成功",
                      "resp_time": "20261130170003",
                      "resp_data": {
                        "out_trade_no": "PA20261130003",
                        "trade_no": "202611301100998888",
                        "log_no": "66202611300003",
                        "acc_resp_fields": {
                          "code": "https://qr.alipay.com/bax09999test"
                        }
                      }
                    }
                    """;
            return new StubReply(200, resp, gatewayV1KeyPair.getPrivate(), "100001", false);
        };

        ChannelRuntimeConfig cfg = baseRuntimeConfig(null);
        ChannelLaunchResult aliOut = adapter.launch(cfg, new ChannelLaunchCommand(
                "PA20261130003", "ORDER", "O3", List.of("O3"), "M3",
                PaymentTerminal.PC, PaymentMethod.ALIPAY, 12800L, "欧洲 15 天流量包",
                "127.0.0.1", null, null, null, null, fixedClock.instant().plusSeconds(900)));
        assertThat(aliOut.action()).isEqualTo(PaymentActionType.QRCODE);
        assertThat(aliOut.payload()).containsEntry("codeUrl", "https://qr.alipay.com/bax09999test");

        responder = req -> {
            assertThat(req.path()).isEqualTo("/api/v3/ccss/counter/order/special_create");
            JsonNode reqData = jsonMapper.readTree(req.rawBody()).path("req_data");
            assertThat(reqData.path("counter_param").asText()).contains("UQRCODEPAY");
            String resp = """
                    {
                      "code": "000000",
                      "msg": "成功",
                      "resp_time": "20261130170004",
                      "resp_data": {
                        "out_order_no": "PA20261130004",
                        "pay_order_no": "PAY202611300004",
                        "counter_url": "https://counter.test.example/union?q=UP123"
                      }
                    }
                    """;
            return new StubReply(200, resp, gatewayV2KeyPair.getPrivate(), "200002", false);
        };

        ChannelLaunchResult upOut = adapter.launch(cfg, new ChannelLaunchCommand(
                "PA20261130004", "ORDER", "O4", List.of("O4"), "M4",
                PaymentTerminal.H5, PaymentMethod.UNIONPAY, 12800L, "欧洲 15 天流量包",
                "127.0.0.1", null, "https://shop.example.com/return", null, null, fixedClock.instant().plusSeconds(900)));
        assertThat(upOut.action()).isEqualTo(PaymentActionType.REDIRECT);
        assertThat(upOut.payload()).containsEntry("url", "https://counter.test.example/union?q=UP123");

        responder = req -> new StubReply(200, """
                {"code":"000000","msg":"成功","resp_data":{"counter_url":"https://evil.example/pay"}}
                """, attackerKeyPair.getPrivate(), "999999", false);

        assertThatThrownBy(() -> adapter.launch(cfg, new ChannelLaunchCommand(
                "PA20261130005", "ORDER", "O5", List.of("O5"), "M5",
                PaymentTerminal.H5, PaymentMethod.UNIONPAY, 12800L, "欧洲 15 天流量包",
                "127.0.0.1", null, null, null, null, fixedClock.instant().plusSeconds(900))))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void notifyVerifiesRawBytesWithGatewayCertAndExtracts14DigitLogNoAndWechatAccTradeNo() throws Exception {
        ChannelRuntimeConfig cfg = baseRuntimeConfig(null);
        String rawNotifyJson = "{\n  \"out_trade_no\" : \"PA20261130009\",\n  \"merchant_no\": \"822000000000001\",\n"
                + "  \"term_no\": \"T0000001\",\n  \"trade_status\": \"SUCCESS\",\n"
                + "  \"total_amount\": \"8800\",\n  \"trade_no\": \"202611301100556677\",\n"
                + "  \"log_no\": \"66202611309999\",\n  \"acc_trade_no\": \"4200002026113099887766\"\n}";
        byte[] rawBytes = rawNotifyJson.getBytes(StandardCharsets.UTF_8);
        String ts = String.valueOf(fixedClock.instant().getEpochSecond());
        String nonce = "notifyNonce98765";

        String validSig = signNotify3Lines(gatewayV2KeyPair.getPrivate(), ts, nonce, rawBytes);
        Map<String, String> headers = Map.of(
                "Authorization",
                "LKLAPI-SHA256withRSA serial_no=\"200002\",timestamp=\"" + ts
                        + "\",nonce_str=\"" + nonce + "\",signature=\"" + validSig + "\"");

        ChannelNotifyResult verified = adapter.parseAndVerifyNotify(
                cfg, new RawNotifyRequest(rawBytes, headers, Map.of(), "127.0.0.1"));
        assertThat(verified.signatureVerified()).isTrue();
        assertThat(verified.paidSuccess()).isTrue();
        assertThat(verified.attemptNo()).isEqualTo("PA20261130009");
        assertThat(verified.paidFen()).isEqualTo(8800L);
        assertThat(verified.merchantNo()).isEqualTo("822000000000001");
        assertThat(verified.channelTradeNo()).isEqualTo("202611301100556677");
        assertThat(verified.channelLogNo()).isEqualTo("66202611309999");
        assertThat(verified.accTradeNo()).isEqualTo("4200002026113099887766");
        assertThat(verified.ack().httpStatus()).isEqualTo(200);
        assertThat(verified.ack().body()).contains("\"code\":\"SUCCESS\"");

        String forgedSig = signNotify3Lines(attackerKeyPair.getPrivate(), ts, nonce, rawBytes);
        Map<String, String> badHeaders = Map.of(
                "Authorization",
                "LKLAPI-SHA256withRSA timestamp=\"" + ts
                        + "\",nonce_str=\"" + nonce + "\",signature=\"" + forgedSig + "\"");
        ChannelNotifyResult rejected = adapter.parseAndVerifyNotify(
                cfg, new RawNotifyRequest(rawBytes, badHeaders, Map.of(), "127.0.0.1"));
        assertThat(rejected.signatureVerified()).isFalse();
        assertThat(rejected.ack().httpStatus()).isEqualTo(401);
        assertThat(rejected.ack().body()).contains("\"code\":\"FAIL\"");
    }

    @Test
    void queryRefundAndZeroChargeProbeFollowLakalaV3Contract() {
        ChannelRuntimeConfig cfg = baseRuntimeConfig(null);

        responder = req -> {
            assertThat(req.path()).isEqualTo("/api/v3/labs/query/tradequery");
            String resp = """
                    {
                      "code": "BBS00000",
                      "msg": "成功",
                      "resp_data": {
                        "out_trade_no": "PA20261130010",
                        "trade_state": "SUCCESS",
                        "total_amount": "4500",
                        "trade_no": "202611301100123456",
                        "log_no": "66202611301234",
                        "acc_trade_no": "4200002026113012345678"
                      }
                    }
                    """;
            return new StubReply(200, resp, gatewayV1KeyPair.getPrivate(), "100001", false);
        };

        ChannelQueryResult qOut = adapter.query(cfg, new ChannelQueryCommand(
                "PA20261130010", "PREORDER", "822000000000001", "T0000001", null));
        assertThat(qOut.state()).isEqualTo(RemoteTradeState.PAID);
        assertThat(qOut.channelLogNo()).isEqualTo("66202611301234");
        assertThat(qOut.accTradeNo()).isEqualTo("4200002026113012345678");

        responder = req -> {
            assertThat(req.path()).isEqualTo("/api/v3/labs/relation/refund");
            JsonNode reqData = jsonMapper.readTree(req.rawBody()).path("req_data");
            assertThat(reqData.path("merchant_no").asText()).isEqualTo("822000000000001");
            assertThat(reqData.path("term_no").asText()).isEqualTo("T0000001");
            assertThat(reqData.path("out_trade_no").asText()).isEqualTo("PR20261130010");
            assertThat(reqData.path("refund_amount").asText()).isEqualTo("4500");
            assertThat(reqData.path("origin_out_trade_no").asText()).isEqualTo("PA20261130010");
            assertThat(reqData.path("origin_trade_no").asText()).isEqualTo("202611301100123456");
            assertThat(reqData.path("origin_log_no").asText()).isEqualTo("66202611301234");

            String resp = """
                    {
                      "code": "BBS00000",
                      "msg": "退款成功",
                      "resp_data": {
                        "out_trade_no": "PR20261130010",
                        "trade_no": "202611309900123456",
                        "log_no": "66202611309876"
                      }
                    }
                    """;
            return new StubReply(200, resp, gatewayV2KeyPair.getPrivate(), "200002", false);
        };

        ChannelRefundResult rOut = adapter.refund(cfg, new ChannelRefundCommand(
                "PR20261130010",
                "PA20261130010",
                "O10",
                "822000000000001",
                "T0000001",
                "202611301100123456",
                "66202611301234",
                4500L,
                4500L,
                "订单取消退款",
                "127.0.0.1"));
        assertThat(rOut.status()).isEqualTo(PaymentRefundStatus.SUCCEEDED);
        assertThat(rOut.channelRefundNo()).isEqualTo("202611309900123456");
        assertThat(rOut.channelRefundLogNo()).isEqualTo("66202611309876");

        responder = req -> {
            assertThat(req.path()).isEqualTo("/api/v3/labs/query/tradequery");
            String resp = """
                    {
                      "code": "BBS11105",
                      "msg": "原交易不存在"
                    }
                    """;
            return new StubReply(200, resp, gatewayV1KeyPair.getPrivate(), "100001", false);
        };
        ProbeResult okProbe = adapter.probe(cfg);
        assertThat(okProbe.ready()).isTrue();
        assertThat(okProbe.code()).isEqualTo("BBS11105");

        responder = req -> new StubReply(200, """
                {
                  "code": "BBS10004",
                  "msg": "请求IP不在白名单内"
                }
                """, gatewayV1KeyPair.getPrivate(), "100001", false);
        ProbeResult blockedProbe = adapter.probe(cfg);
        assertThat(blockedProbe.ready()).isFalse();
        assertThat(blockedProbe.code()).isEqualTo("BBS10004");
        assertThat(blockedProbe.message()).contains("白名单");
    }

    private ChannelRuntimeConfig baseRuntimeConfig(String subAppId) {
        Map<String, String> pub = new LinkedHashMap<>();
        pub.put("baseUrl", baseUrl);
        pub.put("appId", "TEST_APP_001");
        pub.put("serialNo", "SERIAL_TEST_001");
        pub.put("merchantNo", "822000000000001");
        pub.put("termNo", "T0000001");
        pub.put("notifyUrl", "https://shop.example.com/buyer/payment/cashierCallback/notify/LAKALA");
        if (subAppId != null) {
            pub.put("subAppId", subAppId);
        }
        Map<String, String> sec = Map.of(
                "privateKeyPem", merchantPrivateKeyPem,
                "gatewayCertPems", gatewayV1CertPem + "\n" + gatewayV2CertPem
        );
        return new ChannelRuntimeConfig("LAKALA", true, pub, sec);
    }

    private void dispatchStub(HttpExchange exchange) throws IOException {
        try {
            String rawBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            CapturedRequest captured = new CapturedRequest(exchange.getRequestURI().getPath(), auth, rawBody);
            lastRequest.set(captured);

            StubReply reply = responder.handle(captured);
            byte[] respBytes = reply.body().getBytes(StandardCharsets.UTF_8);
            String ts = String.valueOf(fixedClock.instant().getEpochSecond());
            String nonce = "gwNonce123456";
            String appId = "TEST_APP_001";
            String sig = signGatewaySyncResponse(reply.signKey(), appId, reply.serialHex(), ts, nonce, respBytes);
            if (reply.tamperSignature()) {
                sig = sig.substring(0, sig.length() - 4) + "AAAA";
            }

            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
            exchange.getResponseHeaders().set("Lklapi-Appid", appId);
            exchange.getResponseHeaders().set("Lklapi-Serial", reply.serialHex());
            exchange.getResponseHeaders().set("Lklapi-Timestamp", ts);
            exchange.getResponseHeaders().set("Lklapi-Nonce", nonce);
            exchange.getResponseHeaders().set("Lklapi-Signature", sig);
            exchange.sendResponseHeaders(reply.status(), respBytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(respBytes);
            }
        } catch (Throwable t) {
            byte[] err = ("{\"code\":\"STUB_ERR\",\"msg\":\"" + t.getMessage() + "\"}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, err.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(err);
            }
        }
    }

    private void verifyMerchantRequestSignature(CapturedRequest req) throws Exception {
        assertThat(req.authorization()).startsWith("LKLAPI-SHA256withRSA ");
        Map<String, String> attrs = parseAuthAttrs(req.authorization());
        String payload = attrs.get("appid") + "\n"
                + attrs.get("serial_no") + "\n"
                + attrs.get("timestamp") + "\n"
                + attrs.get("nonce_str") + "\n"
                + req.rawBody() + "\n";
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(merchantKeyPair.getPublic());
        verifier.update(payload.getBytes(StandardCharsets.UTF_8));
        assertThat(verifier.verify(Base64.getDecoder().decode(attrs.get("signature")))).isTrue();
    }

    private static Map<String, String> parseAuthAttrs(String header) {
        String body = header.substring("LKLAPI-SHA256withRSA ".length()).trim();
        Map<String, String> map = new LinkedHashMap<>();
        for (String part : body.split(",")) {
            int eq = part.indexOf('=');
            if (eq > 0) {
                String k = part.substring(0, eq).trim();
                String v = part.substring(eq + 1).trim();
                if (v.startsWith("\"") && v.endsWith("\"")) {
                    v = v.substring(1, v.length() - 1);
                }
                map.put(k, v);
            }
        }
        return map;
    }

    private static String signGatewaySyncResponse(
            PrivateKey key, String appId, String serial, String ts, String nonce, byte[] body) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write((appId + "\n" + serial + "\n" + ts + "\n" + nonce + "\n").getBytes(StandardCharsets.UTF_8));
        bos.write(body);
        bos.write('\n');
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(key);
        sig.update(bos.toByteArray());
        return Base64.getEncoder().encodeToString(sig.sign());
    }

    private static String signNotify3Lines(PrivateKey key, String ts, String nonce, byte[] body) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write((ts + "\n" + nonce + "\n").getBytes(StandardCharsets.UTF_8));
        bos.write(body);
        bos.write('\n');
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(key);
        sig.update(bos.toByteArray());
        return Base64.getEncoder().encodeToString(sig.sign());
    }

    private static String toPkcs8PrivateKeyPem(PrivateKey privateKey) {
        String b64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(privateKey.getEncoded());
        return "-----BEGIN PRIVATE KEY-----\n" + b64 + "\n-----END PRIVATE KEY-----\n";
    }

    private static String generateSelfSignedCertPem(KeyPair keyPair, BigInteger serial, String commonName)
            throws Exception {
        byte[] sha256WithRsaAlgId = derSeq(
                derOid(new int[] {1, 2, 840, 113549, 1, 1, 11}),
                new byte[] {0x05, 0x00});
        byte[] cnAttr = derSet(derSeq(
                derOid(new int[] {2, 5, 4, 3}),
                derUtf8(commonName)));
        byte[] name = derSeq(cnAttr);
        byte[] validity = derSeq(derUtcTime("250101000000Z"), derUtcTime("351231235959Z"));
        byte[] spki = keyPair.getPublic().getEncoded();

        byte[] tbs = derSeq(
                derInt(serial),
                sha256WithRsaAlgId,
                name,
                validity,
                name,
                spki);

        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(tbs);
        byte[] signature = signer.sign();

        byte[] certDer = derSeq(tbs, sha256WithRsaAlgId, derBitString(signature));
        String b64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(certDer);
        return "-----BEGIN CERTIFICATE-----\n" + b64 + "\n-----END CERTIFICATE-----\n";
    }

    private static byte[] derSeq(byte[]... items) throws IOException {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        for (byte[] item : items) {
            content.write(item);
        }
        return derTag(0x30, content.toByteArray());
    }

    private static byte[] derSet(byte[]... items) throws IOException {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        for (byte[] item : items) {
            content.write(item);
        }
        return derTag(0x31, content.toByteArray());
    }

    private static byte[] derInt(BigInteger v) throws IOException {
        return derTag(0x02, v.toByteArray());
    }

    private static byte[] derBitString(byte[] bytes) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(bytes.length + 1);
        bos.write(0x00);
        bos.write(bytes);
        return derTag(0x03, bos.toByteArray());
    }

    private static byte[] derUtf8(String s) throws IOException {
        return derTag(0x0C, s.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] derUtcTime(String s) throws IOException {
        return derTag(0x17, s.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] derOid(int[] arc) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write(arc[0] * 40 + arc[1]);
        for (int i = 2; i < arc.length; i++) {
            writeBase128(bos, arc[i]);
        }
        return derTag(0x06, bos.toByteArray());
    }

    private static void writeBase128(ByteArrayOutputStream bos, int val) {
        if (val >= 128) {
            int shift = 28;
            while (shift > 0 && ((val >> shift) & 0x7F) == 0) {
                shift -= 7;
            }
            while (shift > 0) {
                bos.write(((val >> shift) & 0x7F) | 0x80);
                shift -= 7;
            }
        }
        bos.write(val & 0x7F);
    }

    private static byte[] derTag(int tag, byte[] body) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bos.write(tag);
        int len = body.length;
        if (len < 128) {
            bos.write(len);
        } else {
            byte[] lenBytes = BigInteger.valueOf(len).toByteArray();
            int offset = lenBytes[0] == 0 ? 1 : 0;
            int count = lenBytes.length - offset;
            bos.write(0x80 | count);
            bos.write(lenBytes, offset, count);
        }
        bos.write(body);
        return bos.toByteArray();
    }
}
