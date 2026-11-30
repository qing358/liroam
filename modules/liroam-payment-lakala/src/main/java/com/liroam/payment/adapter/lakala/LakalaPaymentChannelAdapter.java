package com.liroam.payment.adapter.lakala;

import static com.liroam.payment.adapter.lakala.LakalaDefaultConfigProvider.KEY_APP_ID;
import static com.liroam.payment.adapter.lakala.LakalaDefaultConfigProvider.KEY_BASE_URL;
import static com.liroam.payment.adapter.lakala.LakalaDefaultConfigProvider.KEY_CALLBACK_URL;
import static com.liroam.payment.adapter.lakala.LakalaDefaultConfigProvider.KEY_EMBEDDED_MP_APP_ID;
import static com.liroam.payment.adapter.lakala.LakalaDefaultConfigProvider.KEY_MERCHANT_NO;
import static com.liroam.payment.adapter.lakala.LakalaDefaultConfigProvider.KEY_NOTIFY_URL;
import static com.liroam.payment.adapter.lakala.LakalaDefaultConfigProvider.KEY_REFUND_PATH;
import static com.liroam.payment.adapter.lakala.LakalaDefaultConfigProvider.KEY_SERIAL_NO;
import static com.liroam.payment.adapter.lakala.LakalaDefaultConfigProvider.KEY_SUB_APP_ID;
import static com.liroam.payment.adapter.lakala.LakalaDefaultConfigProvider.KEY_TERM_NO;
import static com.liroam.payment.adapter.lakala.LakalaDefaultConfigProvider.SECRET_GATEWAY_CERT_PEMS;
import static com.liroam.payment.adapter.lakala.LakalaDefaultConfigProvider.SECRET_PRIVATE_KEY_PEM;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.liroam.common.web.UserFacingException;
import com.liroam.payment.PaymentActionType;
import com.liroam.payment.PaymentChannelAdapter;
import com.liroam.payment.PaymentMethod;
import com.liroam.payment.PaymentRefundStatus;
import com.liroam.payment.PaymentTerminal;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public class LakalaPaymentChannelAdapter implements PaymentChannelAdapter {

    public static final String CHANNEL_CODE = "LAKALA";
    public static final String DISPLAY_NAME = "拉卡拉聚合收单";

    public static final String LAUNCH_MODE_PREORDER = "PREORDER";
    public static final String LAUNCH_MODE_CCSS_COUNTER = "CCSS_COUNTER";
    public static final String DEFAULT_EMBEDDED_MP_APP_ID = "wx889424d565967811";

    private static final String PATH_PREORDER = "/api/v3/labs/trans/preorder";
    private static final String PATH_TRADE_QUERY = "/api/v3/labs/query/tradequery";
    private static final String PATH_RELATION_CLOSE = "/api/v3/labs/relation/close";
    private static final String PATH_RELATION_REFUND = "/api/v3/labs/relation/refund";
    private static final String PATH_COUNTER_SPECIAL_CREATE = "/api/v3/ccss/counter/order/special_create";
    private static final String PATH_COUNTER_QUERY = "/api/v3/ccss/counter/order/query";
    private static final String PATH_COUNTER_CLOSE = "/api/v3/ccss/counter/order/close";

    private static final DateTimeFormatter LAKALA_TIME_FMT =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneId.of("Asia/Shanghai"));

    private static final String NOTIFY_ACK_OK = "{\"code\":\"SUCCESS\",\"message\":\"执行成功\"}";
    private static final String NOTIFY_ACK_FAIL = "{\"code\":\"FAIL\",\"message\":\"签名验证失败\"}";

    private final JsonMapper jsonMapper;
    private final HttpClient httpClient;
    private final Clock clock;

    public LakalaPaymentChannelAdapter(JsonMapper jsonMapper, HttpClient httpClient, Clock clock) {
        this.jsonMapper = jsonMapper;
        this.httpClient = httpClient;
        this.clock = clock;
    }

    @Override
    public String channelCode() {
        return CHANNEL_CODE;
    }

    @Override
    public String displayName() {
        return DISPLAY_NAME;
    }

    @Override
    public Set<PaymentMethod> supportedMethods() {
        return EnumSet.of(PaymentMethod.WECHAT, PaymentMethod.ALIPAY, PaymentMethod.UNIONPAY);
    }

    @Override
    public Set<PaymentTerminal> supportedTerminals() {
        return EnumSet.allOf(PaymentTerminal.class);
    }

    @Override
    public List<ConfigFieldSpec> configFields() {
        return List.of(
                new ConfigFieldSpec(KEY_BASE_URL, "开放平台网关地址", false, true, "https://s2.lakala.com"),
                new ConfigFieldSpec(KEY_APP_ID, "开放平台 AppID", false, true, "OP0000..."),
                new ConfigFieldSpec(KEY_SERIAL_NO, "商户证书序列号", false, true, "01..."),
                new ConfigFieldSpec(KEY_MERCHANT_NO, "银联商户号(822...)", false, true, "822..."),
                new ConfigFieldSpec(KEY_TERM_NO, "终端号", false, true, "D9..."),
                new ConfigFieldSpec(KEY_SUB_APP_ID, "微信子商户关联小程序/公众号 AppID(可选)", false, false, "wx...(留空自动走半屏收银台)"),
                new ConfigFieldSpec(KEY_NOTIFY_URL, "异步回调地址(可选覆盖)", false, false, "https://.../buyer/payment/cashierCallback/notify/LAKALA"),
                new ConfigFieldSpec(KEY_CALLBACK_URL, "支付完成前端回跳地址(可选)", false, false, "https://.../pay/result"),
                new ConfigFieldSpec(KEY_EMBEDDED_MP_APP_ID, "半屏收银台小程序 AppID", false, false, DEFAULT_EMBEDDED_MP_APP_ID),
                new ConfigFieldSpec(SECRET_PRIVATE_KEY_PEM, "商户 API 私钥(PEM)", true, true, "-----BEGIN PRIVATE KEY-----"),
                new ConfigFieldSpec(SECRET_GATEWAY_CERT_PEMS, "网关验签公钥证书(.cer PEM，可拼多张)", true, true, "-----BEGIN CERTIFICATE-----")
        );
    }

    @Override
    public ChannelReadiness checkReadiness(ChannelRuntimeConfig config) {
        if (config == null) {
            return ChannelReadiness.notReady("未配置通道参数");
        }
        if (isBlank(config.configValue(KEY_APP_ID))) {
            return ChannelReadiness.notReady("缺少 AppID");
        }
        if (isBlank(config.configValue(KEY_SERIAL_NO))) {
            return ChannelReadiness.notReady("缺少证书序列号(serialNo)");
        }
        if (isBlank(config.configValue(KEY_MERCHANT_NO))) {
            return ChannelReadiness.notReady("缺少商户号(merchantNo)");
        }
        if (isBlank(config.configValue(KEY_TERM_NO))) {
            return ChannelReadiness.notReady("缺少终端号(termNo)");
        }
        try {
            LakalaCrypto.parsePrivateKey(config.secretValue(SECRET_PRIVATE_KEY_PEM));
        } catch (RuntimeException e) {
            return ChannelReadiness.notReady("商户私钥未就绪: " + e.getMessage());
        }
        try {
            LakalaCrypto.parseCertificates(config.secretValue(SECRET_GATEWAY_CERT_PEMS));
        } catch (RuntimeException e) {
            return ChannelReadiness.notReady("网关公钥证书(.cer)未就绪: " + e.getMessage());
        }
        return ChannelReadiness.ok("密钥、网关证书与商户终端参数齐全");
    }

    @Override
    public ProbeResult probe(ChannelRuntimeConfig config) {
        Instant checkedAt = clock.instant();
        ChannelReadiness readiness = checkReadiness(config);
        if (!readiness.ready()) {
            return new ProbeResult(false, "CONFIG_INCOMPLETE", readiness.message(), checkedAt);
        }
        ResolvedCredentials creds = resolveCredentials(config);
        Map<String, Object> reqData = new LinkedHashMap<>();
        reqData.put("merchant_no", creds.merchantNo());
        reqData.put("term_no", creds.termNo());
        reqData.put("out_trade_no", "PROBE" + checkedAt.toEpochMilli());

        try {
            JsonNode resp = postSigned(creds, PATH_TRADE_QUERY, reqData);
            String code = textOrEmpty(resp, "code");
            String msg = textOrEmpty(resp, "msg");
            // BBS11105 = 原交易不存在: proves network, IP allowlist, RSA request signature & .cer response verification all succeeded
            if ("BBS11105".equals(code) || "BBS00000".equals(code) || "000000".equals(code)) {
                return new ProbeResult(true, code, "网关双向加签验签与连通性自检通过（" + code + "）", checkedAt);
            }
            return new ProbeResult(false, code.isEmpty() ? "GATEWAY_REJECTED" : code,
                    msg.isEmpty() ? "网关拒绝请求" : msg, checkedAt);
        } catch (UserFacingException e) {
            return new ProbeResult(false, "VERIFY_OR_HTTP_ERROR", e.getMessage(), checkedAt);
        } catch (RuntimeException e) {
            return new ProbeResult(false, "NETWORK_ERROR", "网关连接异常: " + e.getMessage(), checkedAt);
        }
    }

    @Override
    public ChannelLaunchResult launch(ChannelRuntimeConfig config, ChannelLaunchCommand command) {
        ResolvedCredentials creds = resolveCredentials(config);
        Instant expireAt = command.expireAt() != null ? command.expireAt() : clock.instant().plusSeconds(900);
        String effectiveSubAppId = firstNonBlank(command.subAppIdOverride(), config.configValue(KEY_SUB_APP_ID));
        String notifyUrl = firstNonBlank(command.notifyUrl(), config.configValue(KEY_NOTIFY_URL));
        String returnUrl = firstNonBlank(command.returnUrl(), config.configValue(KEY_CALLBACK_URL));
        String clientIp = firstNonBlank(command.clientIp(), "127.0.0.1");

        PaymentTerminal terminal = command.terminal();
        PaymentMethod method = command.paymentMethod();

        if (method == PaymentMethod.WECHAT) {
            if (terminal == PaymentTerminal.WECHAT_MP) {
                if (!isBlank(effectiveSubAppId) && !isBlank(command.openId())) {
                    return launchWechatPreorder(creds, command, effectiveSubAppId, notifyUrl, clientIp, "71",
                            PaymentActionType.MP_PAY, expireAt);
                }
                return launchCounterOrder(creds, config, command, "WECHAT", PaymentActionType.MP_EMBEDDED,
                        notifyUrl, returnUrl, expireAt);
            }
            if (terminal == PaymentTerminal.WECHAT_H5 && !isBlank(effectiveSubAppId) && !isBlank(command.openId())) {
                return launchWechatPreorder(creds, command, effectiveSubAppId, notifyUrl, clientIp, "51",
                        PaymentActionType.JSAPI, expireAt);
            }
            PaymentActionType action = terminal == PaymentTerminal.PC
                    ? PaymentActionType.QRCODE
                    : PaymentActionType.REDIRECT;
            return launchCounterOrder(creds, config, command, "WECHAT", action, notifyUrl, returnUrl, expireAt);
        }

        if (method == PaymentMethod.ALIPAY) {
            if (terminal == PaymentTerminal.WECHAT_MP) {
                throw new UserFacingException("微信小程序内不支持该支付方式");
            }
            if (terminal == PaymentTerminal.PC) {
                return launchQrPreorder(creds, command, "ALIPAY", notifyUrl, clientIp, expireAt);
            }
            return launchCounterOrder(creds, config, command, "ALIPAY", PaymentActionType.REDIRECT,
                    notifyUrl, returnUrl, expireAt);
        }

        if (method == PaymentMethod.UNIONPAY) {
            if (terminal == PaymentTerminal.WECHAT_MP) {
                throw new UserFacingException("微信小程序内不支持该支付方式");
            }
            PaymentActionType action = terminal == PaymentTerminal.PC
                    ? PaymentActionType.QRCODE
                    : PaymentActionType.REDIRECT;
            return launchCounterOrder(creds, config, command, "UQRCODEPAY", action,
                    notifyUrl, returnUrl, expireAt);
        }

        throw new UserFacingException("当前收单通道不支持支付方式: " + method);
    }

    @Override
    public ChannelQueryResult query(ChannelRuntimeConfig config, ChannelQueryCommand command) {
        ResolvedCredentials creds = resolveCredentials(config);
        String merchantNo = firstNonBlank(command.merchantNo(), creds.merchantNo());
        String termNo = firstNonBlank(command.termNo(), creds.termNo());

        if (LAUNCH_MODE_CCSS_COUNTER.equalsIgnoreCase(command.launchMode())) {
            Map<String, Object> reqData = new LinkedHashMap<>();
            reqData.put("merchant_no", merchantNo);
            reqData.put("out_order_no", command.attemptNo());
            if (!isBlank(command.counterOrderNo())) {
                reqData.put("pay_order_no", command.counterOrderNo());
            }
            JsonNode resp = postSigned(creds, PATH_COUNTER_QUERY, reqData);
            String code = textOrEmpty(resp, "code");
            String msg = textOrEmpty(resp, "msg");
            if (!"000000".equals(code)) {
                return new ChannelQueryResult(RemoteTradeState.NOT_FOUND, 0L, null, null, null,
                        command.counterOrderNo(), null, code, msg);
            }
            JsonNode data = resp.path("resp_data");
            String orderStatus = textOrEmpty(data, "order_status");
            String payOrderNo = firstNonBlank(textOrNull(data, "pay_order_no"), command.counterOrderNo());
            JsonNode tradeInfo = extractTradeInfoNode(data.path("order_trade_info"));
            String tradeNo = firstNonBlank(textOrNull(tradeInfo, "trade_no"), textOrNull(data, "trade_no"));
            String logNo = firstNonBlank(textOrNull(tradeInfo, "log_no"), textOrNull(data, "log_no"));
            String accTradeNo = firstNonBlank(textOrNull(tradeInfo, "acc_trade_no"), textOrNull(data, "acc_trade_no"));
            long paidFen = parseFenNode(data, "total_amount", "payer_amount");
            if ("2".equals(orderStatus) || "SUCCESS".equalsIgnoreCase(orderStatus)) {
                return new ChannelQueryResult(RemoteTradeState.PAID, paidFen, tradeNo, logNo, accTradeNo,
                        payOrderNo, clock.instant(), code, msg);
            }
            if ("3".equals(orderStatus) || "4".equals(orderStatus) || "7".equals(orderStatus)
                    || "CLOSED".equalsIgnoreCase(orderStatus)) {
                return new ChannelQueryResult(RemoteTradeState.CLOSED, 0L, tradeNo, logNo, accTradeNo,
                        payOrderNo, null, code, msg);
            }
            return new ChannelQueryResult(RemoteTradeState.USER_PAYING, 0L, tradeNo, logNo, accTradeNo,
                    payOrderNo, null, code, msg);
        }

        Map<String, Object> reqData = new LinkedHashMap<>();
        reqData.put("merchant_no", merchantNo);
        reqData.put("term_no", termNo);
        reqData.put("out_trade_no", command.attemptNo());

        JsonNode resp = postSigned(creds, PATH_TRADE_QUERY, reqData);
        String code = textOrEmpty(resp, "code");
        String msg = textOrEmpty(resp, "msg");
        if ("BBS11105".equals(code)) {
            return new ChannelQueryResult(RemoteTradeState.NOT_FOUND, 0L, null, null, null, null, null, code, msg);
        }
        if (!"BBS00000".equals(code) && !"000000".equals(code)) {
            return new ChannelQueryResult(RemoteTradeState.USER_PAYING, 0L, null, null, null, null, null, code, msg);
        }
        JsonNode data = resp.path("resp_data");
        String state = firstNonBlank(textOrNull(data, "trade_state"), textOrNull(data, "trade_status"));
        String tradeNo = textOrNull(data, "trade_no");
        String logNo = textOrNull(data, "log_no");
        String accTradeNo = textOrNull(data, "acc_trade_no");
        long paidFen = parseFenNode(data, "total_amount", "payer_amount");

        if ("SUCCESS".equalsIgnoreCase(state)) {
            return new ChannelQueryResult(RemoteTradeState.PAID, paidFen, tradeNo, logNo, accTradeNo,
                    null, clock.instant(), code, msg);
        }
        if ("CLOSED".equalsIgnoreCase(state) || "REVOKED".equalsIgnoreCase(state)) {
            return new ChannelQueryResult(RemoteTradeState.CLOSED, 0L, tradeNo, logNo, accTradeNo,
                    null, null, code, msg);
        }
        if ("FAIL".equalsIgnoreCase(state)) {
            return new ChannelQueryResult(RemoteTradeState.FAILED, 0L, tradeNo, logNo, accTradeNo,
                    null, null, code, msg);
        }
        return new ChannelQueryResult(RemoteTradeState.USER_PAYING, 0L, tradeNo, logNo, accTradeNo,
                null, null, code, msg);
    }

    @Override
    public ChannelCloseResult close(ChannelRuntimeConfig config, ChannelCloseCommand command) {
        ResolvedCredentials creds = resolveCredentials(config);
        String merchantNo = firstNonBlank(command.merchantNo(), creds.merchantNo());
        String termNo = firstNonBlank(command.termNo(), creds.termNo());

        if (LAUNCH_MODE_CCSS_COUNTER.equalsIgnoreCase(command.launchMode())) {
            Map<String, Object> reqData = new LinkedHashMap<>();
            reqData.put("merchant_no", merchantNo);
            reqData.put("out_order_no", command.attemptNo());
            if (!isBlank(command.counterOrderNo())) {
                reqData.put("pay_order_no", command.counterOrderNo());
            }
            JsonNode resp = postSigned(creds, PATH_COUNTER_CLOSE, reqData);
            String code = textOrEmpty(resp, "code");
            boolean ok = "000000".equals(code);
            return new ChannelCloseResult(ok, textOrEmpty(resp, "msg"));
        }

        Map<String, Object> reqData = new LinkedHashMap<>();
        reqData.put("merchant_no", merchantNo);
        reqData.put("term_no", termNo);
        reqData.put("origin_out_trade_no", command.attemptNo());
        reqData.put("location_info", Map.of("request_ip", "127.0.0.1"));
        JsonNode resp = postSigned(creds, PATH_RELATION_CLOSE, reqData);
        String code = textOrEmpty(resp, "code");
        boolean ok = "BBS00000".equals(code) || "000000".equals(code) || "BBS11105".equals(code);
        return new ChannelCloseResult(ok, textOrEmpty(resp, "msg"));
    }

    @Override
    public ChannelNotifyResult parseAndVerifyNotify(ChannelRuntimeConfig config, RawNotifyRequest request) {
        List<X509Certificate> trustedCerts;
        try {
            trustedCerts = LakalaCrypto.parseCertificates(config.secretValue(SECRET_GATEWAY_CERT_PEMS));
        } catch (RuntimeException e) {
            return new ChannelNotifyResult(
                    false, false, null, null, 0L, null, null, null, null, null,
                    NotifyHttpAck.jsonUnauthorized(NOTIFY_ACK_FAIL), e.getMessage());
        }

        LakalaCrypto.NotifyVerifyOutcome outcome = LakalaCrypto.verifyAsyncNotify(
                request.headers(), request.rawBody(), trustedCerts, clock);
        if (!outcome.verified()) {
            return new ChannelNotifyResult(
                    false, false, null, null, 0L, null, null, null, null, null,
                    NotifyHttpAck.jsonUnauthorized(NOTIFY_ACK_FAIL), outcome.failReason());
        }

        JsonNode root;
        try {
            root = jsonMapper.readTree(request.rawBody());
        } catch (RuntimeException e) {
            return new ChannelNotifyResult(
                    false, false, null, null, 0L, null, null, null, null, null,
                    NotifyHttpAck.jsonUnauthorized(NOTIFY_ACK_FAIL), "回调 JSON 解析失败");
        }

        JsonNode body = root.has("req_data") && root.path("req_data").isObject() ? root.path("req_data") : root;

        // Supports both preorder/labs notify (out_trade_no + trade_status=SUCCESS) and ccss counter notify (out_order_no + order_status=2)
        String attemptNo = firstNonBlank(textOrNull(body, "out_trade_no"), textOrNull(body, "out_order_no"));
        String merchantNo = textOrNull(body, "merchant_no");
        String counterOrderNo = textOrNull(body, "pay_order_no");

        JsonNode tradeInfo = extractTradeInfoNode(body.path("order_trade_info"));
        String tradeStatus = firstNonBlank(
                textOrNull(body, "trade_status"),
                textOrNull(body, "trade_state"),
                textOrNull(tradeInfo, "trade_status"));
        String orderStatus = textOrNull(body, "order_status");

        boolean paid = "SUCCESS".equalsIgnoreCase(tradeStatus) || "2".equals(orderStatus);
        long paidFen = parseFenNode(body, "total_amount", "payer_amount", "settle_amount");
        if (paidFen <= 0L && tradeInfo != null) {
            paidFen = parseFenNode(tradeInfo, "total_amount", "payer_amount");
        }

        String tradeNo = firstNonBlank(textOrNull(body, "trade_no"), textOrNull(tradeInfo, "trade_no"));
        String logNo = firstNonBlank(textOrNull(body, "log_no"), textOrNull(tradeInfo, "log_no"));
        String accTradeNo = firstNonBlank(textOrNull(body, "acc_trade_no"), textOrNull(tradeInfo, "acc_trade_no"));

        return new ChannelNotifyResult(
                true,
                paid,
                attemptNo,
                merchantNo,
                paidFen,
                tradeNo,
                logNo,
                accTradeNo,
                counterOrderNo,
                paid ? clock.instant() : null,
                NotifyHttpAck.jsonOk(NOTIFY_ACK_OK),
                null);
    }

    @Override
    public ChannelRefundResult refund(ChannelRuntimeConfig config, ChannelRefundCommand command) {
        ResolvedCredentials creds = resolveCredentials(config);
        String merchantNo = firstNonBlank(command.merchantNo(), creds.merchantNo());
        String termNo = firstNonBlank(command.termNo(), creds.termNo());
        String refundPath = firstNonBlank(config.configValue(KEY_REFUND_PATH), PATH_RELATION_REFUND);

        Map<String, Object> reqData = new LinkedHashMap<>();
        reqData.put("merchant_no", merchantNo);
        reqData.put("term_no", termNo);
        reqData.put("out_trade_no", command.refundAttemptNo());
        reqData.put("refund_amount", String.valueOf(command.refundFen()));
        reqData.put("origin_out_trade_no", command.originAttemptNo());
        if (!isBlank(command.originTradeNo())) {
            reqData.put("origin_trade_no", command.originTradeNo());
        }
        if (!isBlank(command.originLogNo())) {
            reqData.put("origin_log_no", command.originLogNo());
        }
        if (!isBlank(command.reason())) {
            reqData.put("refund_reason", command.reason());
        }
        reqData.put("location_info", Map.of("request_ip", firstNonBlank(command.requestIp(), "127.0.0.1")));

        JsonNode resp = postSigned(creds, refundPath, reqData);
        String code = textOrEmpty(resp, "code");
        String msg = textOrEmpty(resp, "msg");
        JsonNode data = resp.path("resp_data");
        String refundTradeNo = textOrNull(data, "trade_no");
        String refundLogNo = textOrNull(data, "log_no");

        if ("BBS00000".equals(code) || "000000".equals(code)) {
            return new ChannelRefundResult(PaymentRefundStatus.SUCCEEDED, refundTradeNo, refundLogNo, null);
        }
        if ("BBS10000".equals(code)) {
            return new ChannelRefundResult(PaymentRefundStatus.PENDING, refundTradeNo, refundLogNo, msg);
        }
        return new ChannelRefundResult(PaymentRefundStatus.FAILED, refundTradeNo, refundLogNo,
                code + (msg.isEmpty() ? "" : ": " + msg));
    }

    private ChannelLaunchResult launchWechatPreorder(
            ResolvedCredentials creds,
            ChannelLaunchCommand cmd,
            String subAppId,
            String notifyUrl,
            String clientIp,
            String transType,
            PaymentActionType actionType,
            Instant expireAt) {
        Map<String, Object> reqData = new LinkedHashMap<>();
        reqData.put("merchant_no", creds.merchantNo());
        reqData.put("term_no", creds.termNo());
        reqData.put("out_trade_no", cmd.attemptNo());
        reqData.put("account_type", "WECHAT");
        reqData.put("trans_type", transType);
        reqData.put("total_amount", String.valueOf(cmd.amountFen()));
        reqData.put("subject", sanitizeSubject(cmd.subject(), cmd.sn()));
        if (!isBlank(notifyUrl)) {
            reqData.put("notify_url", notifyUrl);
        }
        reqData.put("location_info", Map.of("request_ip", clientIp));
        Map<String, String> accBusi = new LinkedHashMap<>();
        accBusi.put("sub_appid", subAppId);
        accBusi.put("user_id", cmd.openId());
        reqData.put("acc_busi_fields", accBusi);

        JsonNode resp = postSigned(creds, PATH_PREORDER, reqData);
        ensureSuccess(resp, "预下单失败");
        JsonNode data = resp.path("resp_data");
        JsonNode accResp = data.path("acc_resp_fields");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("appId", firstNonBlank(textOrNull(accResp, "app_id"), textOrNull(accResp, "appId"), subAppId));
        payload.put("timeStamp", firstNonBlank(textOrNull(accResp, "time_stamp"), textOrNull(accResp, "timeStamp")));
        payload.put("nonceStr", firstNonBlank(textOrNull(accResp, "nonce_str"), textOrNull(accResp, "nonceStr")));
        payload.put("package", textOrNull(accResp, "package"));
        payload.put("signType", firstNonBlank(textOrNull(accResp, "sign_type"), textOrNull(accResp, "signType"), "RSA"));
        payload.put("paySign", firstNonBlank(textOrNull(accResp, "pay_sign"), textOrNull(accResp, "paySign")));

        return new ChannelLaunchResult(
                LAUNCH_MODE_PREORDER,
                actionType,
                payload,
                creds.merchantNo(),
                creds.termNo(),
                subAppId,
                null,
                expireAt);
    }

    private ChannelLaunchResult launchQrPreorder(
            ResolvedCredentials creds,
            ChannelLaunchCommand cmd,
            String accountType,
            String notifyUrl,
            String clientIp,
            Instant expireAt) {
        Map<String, Object> reqData = new LinkedHashMap<>();
        reqData.put("merchant_no", creds.merchantNo());
        reqData.put("term_no", creds.termNo());
        reqData.put("out_trade_no", cmd.attemptNo());
        reqData.put("account_type", accountType);
        reqData.put("trans_type", "41");
        reqData.put("total_amount", String.valueOf(cmd.amountFen()));
        reqData.put("subject", sanitizeSubject(cmd.subject(), cmd.sn()));
        if (!isBlank(notifyUrl)) {
            reqData.put("notify_url", notifyUrl);
        }
        reqData.put("location_info", Map.of("request_ip", clientIp));

        JsonNode resp = postSigned(creds, PATH_PREORDER, reqData);
        ensureSuccess(resp, "扫码预下单失败");
        JsonNode data = resp.path("resp_data");
        JsonNode accResp = data.path("acc_resp_fields");
        String codeUrl = firstNonBlank(textOrNull(accResp, "code"), textOrNull(data, "code"));
        if (isBlank(codeUrl)) {
            throw new UserFacingException("收单网关未返回支付二维码链接");
        }
        Map<String, Object> payload = Map.of("codeUrl", codeUrl);
        return new ChannelLaunchResult(
                LAUNCH_MODE_PREORDER,
                PaymentActionType.QRCODE,
                payload,
                creds.merchantNo(),
                creds.termNo(),
                null,
                null,
                expireAt);
    }

    private ChannelLaunchResult launchCounterOrder(
            ResolvedCredentials creds,
            ChannelRuntimeConfig config,
            ChannelLaunchCommand cmd,
            String payMode,
            PaymentActionType actionType,
            String notifyUrl,
            String returnUrl,
            Instant expireAt) {
        Map<String, Object> reqData = new LinkedHashMap<>();
        reqData.put("out_order_no", cmd.attemptNo());
        reqData.put("merchant_no", creds.merchantNo());
        reqData.put("term_no", creds.termNo());
        reqData.put("total_amount", cmd.amountFen());
        reqData.put("order_efficient_time", LAKALA_TIME_FMT.format(expireAt));
        reqData.put("order_info", sanitizeSubject(cmd.subject(), cmd.sn()));
        reqData.put("support_refund", 1);
        reqData.put("settle_type", "0");
        reqData.put("counter_param", jsonMapper.writeValueAsString(Map.of("pay_mode", payMode)));
        if (!isBlank(notifyUrl)) {
            reqData.put("notify_url", notifyUrl);
        }
        if (!isBlank(returnUrl)) {
            reqData.put("callback_url", returnUrl);
        }

        JsonNode resp = postSigned(creds, PATH_COUNTER_SPECIAL_CREATE, reqData);
        ensureSuccess(resp, "聚合收银台创单失败");
        JsonNode data = resp.path("resp_data");
        String counterUrl = textOrNull(data, "counter_url");
        String payOrderNo = textOrNull(data, "pay_order_no");
        if (isBlank(counterUrl)) {
            throw new UserFacingException("收单网关未返回收银台地址");
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        if (actionType == PaymentActionType.MP_EMBEDDED) {
            String embeddedAppId = firstNonBlank(config.configValue(KEY_EMBEDDED_MP_APP_ID), DEFAULT_EMBEDDED_MP_APP_ID);
            String mpPath = firstNonBlank(
                    textOrNull(data, "mini_program_path"),
                    buildEmbeddedCounterPath(counterUrl));
            payload.put("appId", embeddedAppId);
            payload.put("path", mpPath);
            payload.put("counterUrl", counterUrl);
        } else if (actionType == PaymentActionType.QRCODE) {
            payload.put("codeUrl", counterUrl);
        } else {
            payload.put("url", counterUrl);
        }

        return new ChannelLaunchResult(
                LAUNCH_MODE_CCSS_COUNTER,
                actionType,
                payload,
                creds.merchantNo(),
                creds.termNo(),
                null,
                payOrderNo,
                expireAt);
    }

    private static String buildEmbeddedCounterPath(String counterUrl) {
        int queryIdx = counterUrl.indexOf('?');
        String queryPart = queryIdx >= 0 && queryIdx + 1 < counterUrl.length()
                ? counterUrl.substring(queryIdx + 1)
                : "counterUrl=" + URLEncoder.encode(counterUrl, StandardCharsets.UTF_8);
        return "payment-cashier/pages/checkout/index?source=WECHATMINI&" + queryPart;
    }

    private JsonNode postSigned(ResolvedCredentials creds, String apiPath, Map<String, Object> reqData) {
        Instant now = clock.instant();
        String reqTime = LAKALA_TIME_FMT.format(now);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("req_time", reqTime);
        envelope.put("version", "3.0");
        envelope.put("ver", "3.0");
        envelope.put("timestamp", reqTime);
        envelope.put("req_data", reqData);

        String rawJson = jsonMapper.writeValueAsString(envelope);
        long epochSec = now.getEpochSecond();
        String nonce = LakalaCrypto.randomNonce(16);
        String authorization = LakalaCrypto.buildAuthorizationHeader(
                creds.appId(), creds.serialNo(), epochSec, nonce, rawJson, creds.privateKey());

        String url = trimTrailingSlash(creds.baseUrl()) + apiPath;
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", authorization)
                .header("Accept", "application/json")
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(rawJson, StandardCharsets.UTF_8))
                .build();

        HttpResponse<byte[]> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UserFacingException("请求收单网关被中断");
        } catch (IOException e) {
            throw new UserFacingException("请求收单网关网络失败: " + e.getMessage());
        }

        byte[] respBytes = response.body() == null ? new byte[0] : response.body();
        if (response.statusCode() >= 500) {
            throw new UserFacingException("收单网关服务异常(HTTP " + response.statusCode() + ")");
        }

        boolean sigOk = LakalaCrypto.verifySyncResponse(response.headers().map(), respBytes, creds.gatewayCerts());
        if (!sigOk) {
            throw new UserFacingException("收单网关响应证书验签失败(HTTP " + response.statusCode() + ")");
        }

        try {
            return jsonMapper.readTree(respBytes);
        } catch (RuntimeException e) {
            throw new UserFacingException("收单网关响应 JSON 解析失败");
        }
    }

    private ResolvedCredentials resolveCredentials(ChannelRuntimeConfig config) {
        ChannelReadiness readiness = checkReadiness(config);
        if (!readiness.ready()) {
            throw new UserFacingException("支付通道配置未就绪: " + readiness.message());
        }
        String baseUrl = firstNonBlank(config.configValue(KEY_BASE_URL), "https://s2.lakala.com");
        PrivateKey privateKey = LakalaCrypto.parsePrivateKey(config.secretValue(SECRET_PRIVATE_KEY_PEM));
        List<X509Certificate> certs = LakalaCrypto.parseCertificates(config.secretValue(SECRET_GATEWAY_CERT_PEMS));
        return new ResolvedCredentials(
                baseUrl,
                config.configValue(KEY_APP_ID).trim(),
                config.configValue(KEY_SERIAL_NO).trim(),
                config.configValue(KEY_MERCHANT_NO).trim(),
                config.configValue(KEY_TERM_NO).trim(),
                privateKey,
                certs);
    }

    private static void ensureSuccess(JsonNode resp, String prefix) {
        String code = textOrEmpty(resp, "code");
        if ("BBS00000".equals(code) || "000000".equals(code)) {
            return;
        }
        String msg = textOrEmpty(resp, "msg");
        throw new UserFacingException(prefix + " [" + code + "] " + msg);
    }

    private static JsonNode extractTradeInfoNode(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        if (node.isArray() && !node.isEmpty()) {
            return node.get(0);
        }
        if (node.isObject()) {
            return node;
        }
        return null;
    }

    private static long parseFenNode(JsonNode node, String... fieldNames) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return 0L;
        }
        for (String name : fieldNames) {
            JsonNode v = node.get(name);
            if (v == null || v.isNull()) {
                continue;
            }
            if (v.isNumber()) {
                return v.asLong();
            }
            String s = v.asText("").trim();
            if (!s.isEmpty()) {
                try {
                    return Long.parseLong(s);
                } catch (NumberFormatException ignored) {
                    // try next field
                }
            }
        }
        return 0L;
    }

    private static String sanitizeSubject(String subject, String fallbackSn) {
        String s = isBlank(subject) ? ("订单 " + fallbackSn) : subject.trim();
        return s.length() > 42 ? s.substring(0, 42) : s;
    }

    private static String trimTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String textOrEmpty(JsonNode node, String field) {
        String v = textOrNull(node, field);
        return v == null ? "" : v;
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) {
            return null;
        }
        String v = child.asText("");
        return v.isBlank() ? null : v.trim();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (!isBlank(v)) {
                return v.trim();
            }
        }
        return null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private record ResolvedCredentials(
            String baseUrl,
            String appId,
            String serialNo,
            String merchantNo,
            String termNo,
            PrivateKey privateKey,
            List<X509Certificate> gatewayCerts) {
    }
}
