package cn.lili.modules.payment.kit.plugin.wechat;

import cn.lili.modules.order.order.service.OrderService;
import cn.lili.modules.payment.entity.RefundLog;
import cn.lili.modules.payment.service.RefundLogService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.wechat.pay.java.core.notification.RSAPublicKeyNotificationConfig;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 微信退款异步通知：真验签（RSA 公钥模式）+ 真解密（AEAD_AES_256_GCM）。
 * 一笔支付多次部分退款时按商户退款单号推进对应流水；通知里的退款状态字段是 refund_status；验签不过不改任何流水。
 */
class WechatRefundNotifyTest {

    private static final String API_V3_KEY = "0123456789abcdef0123456789abcdef";
    private static final String PUBLIC_KEY_ID = "PUB_KEY_ID_TEST";

    private KeyPair platform;
    private final List<RefundLog> logs = new ArrayList<>();
    private WechatRefundSupport support;

    @BeforeEach
    void setUp() throws Exception {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), RefundLog.class);
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        platform = generator.generateKeyPair();

        logs.add(RefundLog.builder().orderSn("O-1").afterSaleNo("LRF1").paymentReceivableNo("T-1").outOrderNo("AF1").isRefund(false).build());
        logs.add(RefundLog.builder().orderSn("O-1").afterSaleNo("LRF2").paymentReceivableNo("T-1").outOrderNo("AF2").isRefund(false).build());
        RefundLogService refundLogService = mock(RefundLogService.class);
        when(refundLogService.getOne(any())).thenAnswer(inv -> matching(inv.getArgument(0)));
        when(refundLogService.getOne(any(), any(Boolean.class))).thenAnswer(inv -> matching(inv.getArgument(0)));

        WechatConfigSupport config = mock(WechatConfigSupport.class);
        when(config.getNotificationConfig()).thenReturn(new RSAPublicKeyNotificationConfig.Builder()
                .publicKey(platform.getPublic()).publicKeyId(PUBLIC_KEY_ID).apiV3Key(API_V3_KEY).build());
        support = new WechatRefundSupport(refundLogService, mock(OrderService.class), config);
    }

    /** 按查询条件里的列与值在内存流水里找；同条件多条视为上游 getOne 报错（返回空）。 */
    private RefundLog matching(Wrapper<RefundLog> wrapper) {
        String sql = wrapper.getSqlSegment();
        var values = ((AbstractWrapper<?, ?, ?>) wrapper).getParamNameValuePairs().values();
        List<RefundLog> found = logs.stream().filter(l -> sql.contains("out_order_no") ? values.contains(l.getOutOrderNo())
                : sql.contains("payment_receivable_no") && values.contains(l.getPaymentReceivableNo())).toList();
        if (found.size() > 1) {
            throw new IllegalStateException("One record is expected, but the query result is multiple records");
        }
        return found.isEmpty() ? null : found.getFirst();
    }

    private MockHttpServletRequest notification(String refundStatus, String outRefundNo, boolean tamper) throws Exception {
        String plain = "{\"mchid\":\"1900000100\",\"out_trade_no\":\"O-1\",\"transaction_id\":\"T-1\",\"out_refund_no\":\"" + outRefundNo
                + "\",\"refund_id\":\"R-" + outRefundNo + "\",\"refund_status\":\"" + refundStatus
                + "\",\"amount\":{\"total\":3001,\"refund\":1500,\"payer_total\":3001,\"payer_refund\":1500}}";
        String nonce = "abcdefghijkl";
        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(API_V3_KEY.getBytes(StandardCharsets.UTF_8), "AES"),
                new GCMParameterSpec(128, nonce.getBytes(StandardCharsets.UTF_8)));
        aes.updateAAD("refund".getBytes(StandardCharsets.UTF_8));
        String ciphertext = Base64.getEncoder().encodeToString(aes.doFinal(plain.getBytes(StandardCharsets.UTF_8)));
        String body = "{\"id\":\"EV-1\",\"create_time\":\"2026-11-28T20:00:00+08:00\",\"resource_type\":\"encrypt-resource\","
                + "\"event_type\":\"REFUND." + refundStatus + "\",\"summary\":\"退款\",\"resource\":{\"original_type\":\"refund\","
                + "\"algorithm\":\"AEAD_AES_256_GCM\",\"ciphertext\":\"" + ciphertext + "\",\"associated_data\":\"refund\",\"nonce\":\"" + nonce + "\"}}";

        String timestamp = Long.toString(System.currentTimeMillis() / 1000);
        String headerNonce = "N0nce" + outRefundNo;
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(platform.getPrivate());
        signer.update((timestamp + "\n" + headerNonce + "\n" + body + "\n").getBytes(StandardCharsets.UTF_8));
        byte[] signature = signer.sign();
        if (tamper) {
            signature[0] ^= 1;
        }
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/buyer/payment/cashierRefund/refundNotify/WECHAT");
        request.addHeader("Wechatpay-Serial", PUBLIC_KEY_ID);
        request.addHeader("Wechatpay-Nonce", headerNonce);
        request.addHeader("Wechatpay-Signature", Base64.getEncoder().encodeToString(signature));
        request.addHeader("Wechatpay-Timestamp", timestamp);
        request.setContentType("application/json");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    @Test
    @DisplayName("一笔支付两次部分退款：成功通知只推进对应退款单号的流水")
    void successNotifyMarksTheMatchingPartialRefund() throws Exception {
        support.refundNotify(notification("SUCCESS", "AF2", false));

        assertThat(logs.get(1)).extracting(RefundLog::getIsRefund, RefundLog::getReceivableNo).containsExactly(true, "R-AF2");
        assertThat(logs.get(0).getIsRefund()).isFalse();
        assertThat(logs.get(0).getErrorMessage()).isNull();
    }

    @Test
    @DisplayName("退款异常通知记失败原因")
    void abnormalNotifyRecordsFailure() throws Exception {
        support.refundNotify(notification("ABNORMAL", "AF1", false));

        assertThat(logs.get(0).getIsRefund()).isFalse();
        assertThat(logs.get(0).getErrorMessage()).contains("ABNORMAL");
    }

    @Test
    @DisplayName("验签不过不改流水")
    void tamperedSignatureChangesNothing() throws Exception {
        support.refundNotify(notification("SUCCESS", "AF2", true));

        assertThat(logs).allSatisfy(l -> {
            assertThat(l.getIsRefund()).isFalse();
            assertThat(l.getErrorMessage()).isNull();
        });
    }
}
