package com.liroam.shell.payment;

import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.liroam.common.web.UserFacingException;
import com.liroam.payment.BuiltInChannels;
import com.liroam.payment.PaymentActionType;
import com.liroam.payment.PaymentChannelAdapter;
import com.liroam.payment.PaymentMethod;
import com.liroam.payment.PaymentRefundStatus;
import com.liroam.payment.PaymentTerminal;

import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.payment.entity.RefundLog;
import cn.lili.modules.payment.kit.dto.PayParam;
import cn.lili.modules.payment.kit.dto.PaymentQueryResult;
import cn.lili.modules.payment.kit.plugin.alipay.AliPayPlugin;
import cn.lili.modules.system.entity.dos.Setting;
import cn.lili.modules.system.entity.enums.SettingEnum;
import cn.lili.modules.system.service.SettingService;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

public class AlipayDirectChannelAdapter implements PaymentChannelAdapter {

    private final AliPayPlugin aliPayPlugin;
    private final SettingService settingService;

    public AlipayDirectChannelAdapter(AliPayPlugin aliPayPlugin, SettingService settingService) {
        this.aliPayPlugin = aliPayPlugin;
        this.settingService = settingService;
    }

    @Override
    public String channelCode() {
        return BuiltInChannels.ALIPAY_DIRECT;
    }

    @Override
    public String displayName() {
        return "支付宝官方直连";
    }

    @Override
    public Set<PaymentMethod> supportedMethods() {
        return EnumSet.of(PaymentMethod.ALIPAY);
    }

    @Override
    public Set<PaymentTerminal> supportedTerminals() {
        return EnumSet.of(PaymentTerminal.PC, PaymentTerminal.H5, PaymentTerminal.WECHAT_H5);
    }

    @Override
    public ChannelReadiness checkReadiness(ChannelRuntimeConfig config) {
        JSONObject raw = loadSettingJson();
        String appId = pick(config, raw, "appId");
        String privateKey = pickSecret(config, raw, "privateKey", "privateKeyPem");
        if (isBlank(appId) || isBlank(privateKey)) {
            return ChannelReadiness.notReady("支付宝直连参数未配置完整（appId / privateKey）");
        }
        return ChannelReadiness.ok("支付宝官方直连配置齐全");
    }

    @Override
    public ProbeResult probe(ChannelRuntimeConfig config) {
        ChannelReadiness r = checkReadiness(config);
        return new ProbeResult(r.ready(), r.ready() ? "OK" : "NOT_CONFIGURED", r.message(), Instant.now());
    }

    @Override
    public ChannelLaunchResult launch(ChannelRuntimeConfig config, ChannelLaunchCommand command) {
        JSONObject rawSetting = loadSettingJson();
        String appId = pick(config, rawSetting, "appId");
        HttpServletRequest req = currentRequest();
        HttpServletResponse resp = currentResponse();

        PayParam payParam = new PayParam();
        payParam.setOrderType(command.orderType());
        payParam.setSn(command.sn());
        payParam.setClientType(command.terminal().name());

        Map<String, Object> payload = new LinkedHashMap<>();
        PaymentActionType action;

        if (command.terminal() == PaymentTerminal.PC) {
            ResultMessage<Object> res = aliPayPlugin.pcPay(req, resp, payParam);
            Object raw = res != null ? res.getResult() : null;
            String url = raw != null ? String.valueOf(raw) : "";
            action = PaymentActionType.REDIRECT;
            payload.put("url", url);
        } else if (command.terminal() == PaymentTerminal.H5 || command.terminal() == PaymentTerminal.WECHAT_H5) {
            CapturingResponseWrapper cap = resp != null ? new CapturingResponseWrapper(resp) : null;
            ResultMessage<Object> res = aliPayPlugin.h5pay(req, cap, payParam);
            String captured = cap != null ? cap.capturedContent() : "";
            String body = !captured.isBlank() ? captured
                    : (res != null && res.getResult() != null ? String.valueOf(res.getResult()) : "");
            if (body.contains("<form")) {
                action = PaymentActionType.FORM;
                payload.put("formHtml", body);
            } else {
                action = PaymentActionType.REDIRECT;
                payload.put("url", body);
            }
        } else {
            throw new UserFacingException("支付宝不支持终端：" + command.terminal());
        }

        return new ChannelLaunchResult("DIRECT", action, payload, appId, null, null, null, command.expireAt());
    }

    @Override
    public ChannelQueryResult query(ChannelRuntimeConfig config, ChannelQueryCommand command) {
        PaymentQueryResult r = aliPayPlugin.query(command.attemptNo());
        if (r == null || !Boolean.TRUE.equals(r.getExists())) {
            return new ChannelQueryResult(RemoteTradeState.NOT_FOUND, 0L, null, null, null, null, null, "NOT_FOUND", null);
        }
        if (Boolean.TRUE.equals(r.getIsPaid())) {
            long fen = r.getTotalAmount() == null ? 0L : BigDecimal.valueOf(r.getTotalAmount()).movePointRight(2).longValue();
            return new ChannelQueryResult(RemoteTradeState.PAID, fen, r.getReceivableNo(), null, null,
                    null, Instant.now(), "SUCCESS", null);
        }
        if (Boolean.TRUE.equals(r.getIsClosed())) {
            return new ChannelQueryResult(RemoteTradeState.CLOSED, 0L, null, null, null, null, null, "CLOSED", null);
        }
        return new ChannelQueryResult(RemoteTradeState.USER_PAYING, 0L, null, null, null, null, null, r.getRawStatus(), null);
    }

    @Override
    public ChannelCloseResult close(ChannelRuntimeConfig config, ChannelCloseCommand command) {
        aliPayPlugin.close(command.attemptNo());
        return new ChannelCloseResult(true, "OK");
    }

    @Override
    public ChannelNotifyResult parseAndVerifyNotify(ChannelRuntimeConfig config, RawNotifyRequest request) {
        throw new UserFacingException("支付宝直连回调沿用 /buyer/payment/cashier/notify/ALIPAY");
    }

    @Override
    public ChannelRefundResult refund(ChannelRuntimeConfig config, ChannelRefundCommand command) {
        double yuan = BigDecimal.valueOf(command.refundFen()).movePointLeft(2).doubleValue();
        double totalYuan = BigDecimal.valueOf(command.originPaidFen()).movePointLeft(2).doubleValue();
        RefundLog log = RefundLog.builder()
                .isRefund(false)
                .totalAmount(yuan)
                .payPrice(totalYuan)
                .paymentName(PaymentMethod.ALIPAY.name())
                .paymentReceivableNo(command.originTradeNo())
                .outOrderNo(command.refundAttemptNo())
                .orderSn(command.liOrderSn())
                .refundReason(command.reason())
                .build();
        aliPayPlugin.refund(log);
        return new ChannelRefundResult(PaymentRefundStatus.SUCCEEDED, log.getReceivableNo(), null, null);
    }

    private JSONObject loadSettingJson() {
        Setting s = settingService != null ? settingService.get(SettingEnum.ALIPAY_PAYMENT.name()) : null;
        if (s == null || isBlank(s.getSettingValue())) {
            return new JSONObject();
        }
        try {
            JSONObject obj = JSON.parseObject(s.getSettingValue());
            return obj != null ? obj : new JSONObject();
        } catch (RuntimeException e) {
            return new JSONObject();
        }
    }

    private static String pick(ChannelRuntimeConfig cfg, JSONObject settingJson, String... keys) {
        for (String key : keys) {
            if (cfg != null && !isBlank(cfg.configValue(key))) {
                return cfg.configValue(key);
            }
            if (settingJson != null && !isBlank(settingJson.getString(key))) {
                return settingJson.getString(key).trim();
            }
        }
        return null;
    }

    private static String pickSecret(ChannelRuntimeConfig cfg, JSONObject settingJson, String... keys) {
        for (String key : keys) {
            if (cfg != null && !isBlank(cfg.secretValue(key))) {
                return cfg.secretValue(key);
            }
            if (cfg != null && !isBlank(cfg.configValue(key))) {
                return cfg.configValue(key);
            }
            if (settingJson != null && !isBlank(settingJson.getString(key))) {
                return settingJson.getString(key).trim();
            }
        }
        return null;
    }

    private static HttpServletRequest currentRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        return attrs instanceof ServletRequestAttributes sra ? sra.getRequest() : null;
    }

    private static HttpServletResponse currentResponse() {
        var attrs = RequestContextHolder.getRequestAttributes();
        return attrs instanceof ServletRequestAttributes sra ? sra.getResponse() : null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static final class CapturingResponseWrapper extends HttpServletResponseWrapper {
        private final StringWriter charWriter = new StringWriter();
        private final ByteArrayOutputStream byteOut = new ByteArrayOutputStream();
        private final PrintWriter printWriter = new PrintWriter(charWriter);

        CapturingResponseWrapper(HttpServletResponse response) {
            super(response);
        }

        @Override
        public PrintWriter getWriter() {
            return printWriter;
        }

        @Override
        public ServletOutputStream getOutputStream() {
            return new ServletOutputStream() {
                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setWriteListener(WriteListener writeListener) {
                }

                @Override
                public void write(int b) {
                    byteOut.write(b);
                }
            };
        }

        String capturedContent() {
            printWriter.flush();
            String s = charWriter.toString();
            return !s.isEmpty() ? s : byteOut.toString(StandardCharsets.UTF_8);
        }
    }
}
