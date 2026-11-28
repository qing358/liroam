package cn.lili.modules.payment.kit.plugin.alipay;

import cn.lili.common.exception.ServiceException;
import cn.lili.modules.payment.entity.RefundLog;
import cn.lili.modules.payment.service.RefundLogService;
import com.alipay.api.CertAlipayRequest;
import com.alipay.api.DefaultAlipayClient;
import com.alipay.api.internal.util.AntCertificationUtil;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 支付宝退款（证书模式）：真 SDK 对本地桩网关发请求并按支付宝公钥证书验响应签名。
 * 验签通过且业务成功 → 退款流水记已退；签名被篡改 → 抛错且不记已退；业务失败 → 记失败原因并抛错。
 */
class AliPayPluginRefundTest {

    @TempDir
    static Path certs;
    private static PrivateKey alipayPrivateKey;
    private static String alipayCertPem;
    private static String appCertPem;
    private static String appPrivateKey;

    private HttpServer gateway;
    private final AtomicReference<String> reply = new AtomicReference<>();
    private final List<RefundLog> saved = new ArrayList<>();
    private AliPayPlugin plugin;

    /** 用 JDK keytool 生成自签证书：一张当支付宝公钥证书（兼根证书），一张当应用证书。 */
    @BeforeAll
    static void generateCerts() throws Exception {
        alipayPrivateKey = generate("alipay");
        alipayCertPem = export("alipay");
        PrivateKey app = generate("app");
        appCertPem = export("app");
        appPrivateKey = Base64.getEncoder().encodeToString(app.getEncoded());
    }

    private static PrivateKey generate(String alias) throws Exception {
        Path store = certs.resolve(alias + ".p12");
        keytool("-genkeypair", "-alias", alias, "-keyalg", "RSA", "-keysize", "2048", "-sigalg", "SHA256withRSA", "-validity", "3650",
                "-dname", "CN=" + alias + ",O=Liroam Test", "-storetype", "PKCS12", "-keystore", store.toString(), "-storepass", "changeit",
                "-keypass", "changeit");
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(store)) {
            ks.load(in, "changeit".toCharArray());
        }
        return (PrivateKey) ks.getKey(alias, "changeit".toCharArray());
    }

    private static String export(String alias) throws Exception {
        Path pem = certs.resolve(alias + ".crt");
        keytool("-exportcert", "-rfc", "-alias", alias, "-storetype", "PKCS12", "-keystore", certs.resolve(alias + ".p12").toString(),
                "-storepass", "changeit", "-file", pem.toString());
        return Files.readString(pem);
    }

    private static void keytool(String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "keytool").toString()));
        command.addAll(List.of(args));
        Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            throw new IllegalStateException("keytool 失败：" + out);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        gateway = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        gateway.createContext("/gateway.do", exchange -> {
            byte[] body = reply.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json;charset=utf-8");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        gateway.start();

        CertAlipayRequest request = new CertAlipayRequest();
        request.setServerUrl("http://127.0.0.1:" + gateway.getAddress().getPort() + "/gateway.do");
        request.setAppId("2021000000000001");
        request.setPrivateKey(appPrivateKey);
        request.setFormat("json");
        request.setCharset("utf-8");
        request.setSignType("RSA2");
        request.setCertContent(appCertPem);
        request.setAlipayPublicCertContent(alipayCertPem);
        request.setRootCertContent(alipayCertPem);
        AliPayApiConfigKit.defaultAlipayClient = new DefaultAlipayClient(request);
        AliPayApiConfigKit.nextRebuildDate = new Date(System.currentTimeMillis() + 3_600_000);

        RefundLogService refundLogService = mock(RefundLogService.class);
        when(refundLogService.save(any(RefundLog.class))).thenAnswer(inv -> saved.add(inv.getArgument(0)));
        plugin = new AliPayPlugin();
        ReflectionTestUtils.setField(plugin, "refundLogService", refundLogService);
    }

    @AfterEach
    void tearDown() {
        gateway.stop(0);
        AliPayApiConfigKit.defaultAlipayClient = null;
        AliPayApiConfigKit.nextRebuildDate = null;
    }

    private void replyWith(String responseNode, boolean tamper) throws Exception {
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(alipayPrivateKey);
        signer.update(responseNode.getBytes(StandardCharsets.UTF_8));
        byte[] sign = signer.sign();
        if (tamper) {
            sign[0] ^= 1;
        }
        String certSn = AntCertificationUtil.getCertSN(AntCertificationUtil.getCertFromContent(alipayCertPem));
        reply.set("{\"alipay_trade_refund_response\":" + responseNode + ",\"alipay_cert_sn\":\"" + certSn + "\",\"sign\":\""
                + Base64.getEncoder().encodeToString(sign) + "\"}");
    }

    private static RefundLog refundLog() {
        return RefundLog.builder().orderSn("O-1").afterSaleNo("LRF1").memberId("m1").paymentName("ALIPAY").paymentReceivableNo("2026112822001")
                .outOrderNo("AF100").totalAmount(15.0).payPrice(15.0).refundReason("行程取消").isRefund(false).build();
    }

    @Test
    @DisplayName("验签通过且退款成功：流水记已退，第三方退款流水号为退款请求号")
    void signedSuccessMarksRefunded() throws Exception {
        replyWith("{\"code\":\"10000\",\"msg\":\"Success\",\"trade_no\":\"2026112822001\",\"out_trade_no\":\"O-1\",\"refund_fee\":\"15.00\","
                + "\"fund_change\":\"Y\"}", false);

        plugin.refund(refundLog());

        assertThat(saved).singleElement().extracting(RefundLog::getIsRefund, RefundLog::getReceivableNo).containsExactly(true, "AF100");
    }

    @Test
    @DisplayName("响应签名被篡改：抛错，不记已退")
    void tamperedSignatureIsRejected() throws Exception {
        replyWith("{\"code\":\"10000\",\"msg\":\"Success\",\"trade_no\":\"2026112822001\",\"refund_fee\":\"15.00\",\"fund_change\":\"Y\"}", true);

        assertThatThrownBy(() -> plugin.refund(refundLog())).isInstanceOf(ServiceException.class);
        assertThat(saved).noneMatch(l -> Boolean.TRUE.equals(l.getIsRefund()));
    }

    @Test
    @DisplayName("业务失败：记失败原因并抛错")
    void businessFailureRecordsReason() throws Exception {
        replyWith("{\"code\":\"40004\",\"msg\":\"Business Failed\",\"sub_code\":\"ACQ.TRADE_NOT_EXIST\",\"sub_msg\":\"交易不存在\"}", false);

        assertThatThrownBy(() -> plugin.refund(refundLog())).isInstanceOf(ServiceException.class).hasMessageContaining("交易不存在");
        assertThat(saved).singleElement().satisfies(l -> {
            assertThat(l.getIsRefund()).isFalse();
            assertThat(l.getErrorMessage()).contains("ACQ.TRADE_NOT_EXIST");
        });
    }
}
