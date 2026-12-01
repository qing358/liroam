package com.liroam.shell.payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

import cn.lili.common.exception.ServiceException;
import cn.lili.common.vo.ResultMessage;
import cn.lili.modules.payment.entity.RefundLog;
import cn.lili.modules.payment.kit.dto.PayParam;
import cn.lili.modules.payment.kit.dto.PaymentQueryResult;
import cn.lili.modules.payment.kit.plugin.wechat.WechatPlugin;
import cn.lili.modules.system.entity.dos.Setting;
import cn.lili.modules.system.entity.enums.SettingEnum;
import cn.lili.modules.system.service.SettingService;
import jakarta.servlet.http.HttpServletRequest;

public class WechatDirectChannelAdapter implements PaymentChannelAdapter {

    private static final Logger log = LoggerFactory.getLogger(WechatDirectChannelAdapter.class);

    private final WechatPlugin wechatPlugin;
    private final SettingService settingService;

    public WechatDirectChannelAdapter(WechatPlugin wechatPlugin, SettingService settingService) {
        this.wechatPlugin = wechatPlugin;
        this.settingService = settingService;
    }

    @Override
    public String channelCode() {
        return BuiltInChannels.WECHAT_DIRECT;
    }

    @Override
    public String displayName() {
        return "微信官方直连";
    }

    @Override
    public Set<PaymentMethod> supportedMethods() {
        return EnumSet.of(PaymentMethod.WECHAT);
    }

    @Override
    public Set<PaymentTerminal> supportedTerminals() {
        return EnumSet.allOf(PaymentTerminal.class);
    }

    @Override
    public ChannelReadiness checkReadiness(ChannelRuntimeConfig config) {
        JSONObject raw = loadSettingJson();
        String mchId = pick(config, raw, "mchId");
        String serial = pick(config, raw, "serialNumber", "serialNo");
        String apiV3Key = pickSecret(config, raw, "apiKey3", "apiv3Key");
        String privateKey = pickSecret(config, raw, "apiclientKey", "privateKey", "privateKeyPem");
        if (isBlank(mchId) || isBlank(serial) || isBlank(apiV3Key) || isBlank(privateKey)) {
            return ChannelReadiness.notReady("微信直连商户参数未配置完整（mchId / serialNumber / apiKey3 / apiclientKey）");
        }
        return ChannelReadiness.ok("微信官方直连配置齐全");
    }

    @Override
    public ChannelReadiness checkTerminalReadiness(
            PaymentTerminal terminal,
            PaymentMethod method,
            ChannelRuntimeConfig config) {
        ChannelReadiness base = checkReadiness(config);
        if (!base.ready()) {
            return base;
        }
        if (terminal == null) {
            return base;
        }
        String requiredAppIdKey = requiredAppIdKeyFor(terminal);
        JSONObject raw = loadSettingJson();
        if (requiredAppIdKey != null && isBlank(pick(config, raw, requiredAppIdKey, "appId"))) {
            return ChannelReadiness.notReady("微信直连未配置终端 " + terminal.name() + " 所需的 " + requiredAppIdKey);
        }
        return base;
    }

    @Override
    public ProbeResult probe(ChannelRuntimeConfig config) {
        ChannelReadiness r = checkReadiness(config);
        return new ProbeResult(r.ready(), r.ready() ? "OK" : "NOT_CONFIGURED", r.message(), Instant.now());
    }

    @Override
    public ChannelLaunchResult launch(ChannelRuntimeConfig config, ChannelLaunchCommand command) {
        ChannelReadiness terminalReadiness = checkTerminalReadiness(command.terminal(), command.paymentMethod(), config);
        if (!terminalReadiness.ready()) {
            throw new UserFacingException(terminalReadiness.message());
        }
        if ((command.terminal() == PaymentTerminal.WECHAT_MP || command.terminal() == PaymentTerminal.WECHAT_H5)
                && isBlank(command.openId())) {
            log.warn("微信直连预下单拒绝：会员未绑定微信授权身份，attemptNo={}, sn={}, terminal={}, memberId={}",
                    command.attemptNo(), command.sn(), command.terminal(), command.memberId());
            throw new UserFacingException("当前账号未绑定微信授权身份，请使用微信登录后发起支付");
        }

        JSONObject rawSetting = loadSettingJson();
        String mchId = pick(config, rawSetting, "mchId");
        HttpServletRequest request = currentRequest();
        PayParam payParam = new PayParam();
        payParam.setOrderType(command.orderType());
        payParam.setSn(command.sn());
        payParam.setClientType(command.terminal().name());

        ResultMessage<Object> res;
        PaymentActionType action;
        String subAppId = null;

        try {
            switch (command.terminal()) {
                case PC -> {
                    res = wechatPlugin.nativePay(request, payParam);
                    action = PaymentActionType.QRCODE;
                }
                case H5 -> {
                    res = wechatPlugin.h5pay(request, null, payParam);
                    action = PaymentActionType.REDIRECT;
                }
                case WECHAT_H5 -> {
                    res = wechatPlugin.jsApiPay(request, payParam);
                    action = PaymentActionType.JSAPI;
                    subAppId = pick(config, rawSetting, "jsapiAppId", "appId");
                }
                case WECHAT_MP -> {
                    res = wechatPlugin.mpPay(request, payParam);
                    action = PaymentActionType.MP_PAY;
                    subAppId = pick(config, rawSetting, "mpAppId", "appId");
                }
                default -> throw new UserFacingException("微信直连不支持终端：" + command.terminal());
            }
        } catch (ServiceException se) {
            String detail = se.getMsg() != null && !se.getMsg().isBlank() ? se.getMsg() : se.getMessage();
            log.warn("微信直连预下单异常：attemptNo={}, sn={}, terminal={}, resultCode={}, detail={}",
                    command.attemptNo(), command.sn(), command.terminal(), se.getResultCode(), detail);
            throw se;
        }

        Object raw = res != null ? res.getResult() : null;
        if (raw == null) {
            log.warn("微信直连预下单返回空调起参数：attemptNo={}, sn={}, terminal={}",
                    command.attemptNo(), command.sn(), command.terminal());
            throw new UserFacingException("微信直连预下单未返回调起参数，请检查通道与微信身份配置");
        }
        Map<String, Object> payload = normalizePluginPayload(action, raw);
        return new ChannelLaunchResult("DIRECT", action, payload, mchId, null, subAppId, null, command.expireAt());
    }

    private static String requiredAppIdKeyFor(PaymentTerminal terminal) {
        return switch (terminal) {
            case WECHAT_MP -> "mpAppId";
            case WECHAT_H5 -> "jsapiAppId";
            case PC -> "nativeAppId";
            case H5 -> "h5AppId";
        };
    }

    @Override
    public ChannelQueryResult query(ChannelRuntimeConfig config, ChannelQueryCommand command) {
        PaymentQueryResult r = wechatPlugin.query(command.attemptNo());
        if (r == null || !Boolean.TRUE.equals(r.getExists())) {
            return new ChannelQueryResult(RemoteTradeState.NOT_FOUND, 0L, null, null, null, null, null, "NOT_FOUND", null);
        }
        if (Boolean.TRUE.equals(r.getIsPaid())) {
            long fen = r.getTotalAmount() == null ? 0L : BigDecimal.valueOf(r.getTotalAmount()).movePointRight(2).longValue();
            return new ChannelQueryResult(RemoteTradeState.PAID, fen, r.getReceivableNo(), null, r.getReceivableNo(),
                    null, Instant.now(), "SUCCESS", null);
        }
        if (Boolean.TRUE.equals(r.getIsClosed())) {
            return new ChannelQueryResult(RemoteTradeState.CLOSED, 0L, null, null, null, null, null, "CLOSED", null);
        }
        return new ChannelQueryResult(RemoteTradeState.USER_PAYING, 0L, null, null, null, null, null, r.getRawStatus(), null);
    }

    @Override
    public ChannelCloseResult close(ChannelRuntimeConfig config, ChannelCloseCommand command) {
        wechatPlugin.close(command.attemptNo());
        return new ChannelCloseResult(true, "OK");
    }

    @Override
    public ChannelNotifyResult parseAndVerifyNotify(ChannelRuntimeConfig config, RawNotifyRequest request) {
        throw new UserFacingException("微信直连回调沿用 /buyer/payment/cashier/notify/WECHAT");
    }

    @Override
    public ChannelRefundResult refund(ChannelRuntimeConfig config, ChannelRefundCommand command) {
        double yuan = BigDecimal.valueOf(command.refundFen()).movePointLeft(2).doubleValue();
        double totalYuan = BigDecimal.valueOf(command.originPaidFen()).movePointLeft(2).doubleValue();
        RefundLog log = RefundLog.builder()
                .isRefund(false)
                .totalAmount(yuan)
                .payPrice(totalYuan)
                .paymentName(PaymentMethod.WECHAT.name())
                .paymentReceivableNo(command.originTradeNo())
                .outOrderNo(command.refundAttemptNo())
                .orderSn(command.liOrderSn())
                .refundReason(command.reason())
                .build();
        wechatPlugin.refund(log);
        return new ChannelRefundResult(PaymentRefundStatus.SUCCEEDED, log.getReceivableNo(), null, null);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> normalizePluginPayload(PaymentActionType action, Object raw) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (raw instanceof Map<?, ?> m) {
            m.forEach((k, v) -> map.put(String.valueOf(k), v));
            return map;
        }
        if (raw instanceof String s) {
            if (action == PaymentActionType.QRCODE) {
                map.put("codeUrl", s);
            } else if (action == PaymentActionType.REDIRECT) {
                map.put("url", s);
            } else if (s.trim().startsWith("{")) {
                Map<String, Object> parsed = JSON.parseObject(s, Map.class);
                if (parsed != null) {
                    map.putAll(parsed);
                }
            } else {
                map.put("value", s);
            }
            return map;
        }
        if (raw != null) {
            Map<String, Object> converted = JSON.parseObject(JSON.toJSONString(raw), Map.class);
            if (converted != null) {
                map.putAll(converted);
            }
        }
        return map;
    }

    private JSONObject loadSettingJson() {
        Setting s = settingService != null ? settingService.get(SettingEnum.WECHAT_PAYMENT.name()) : null;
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
            if (cfg != null) {
                String v = cfg.configValue(key);
                if (!isBlank(v)) {
                    return v;
                }
            }
            if (settingJson != null) {
                String v = settingJson.getString(key);
                if (!isBlank(v)) {
                    return v.trim();
                }
            }
        }
        return null;
    }

    private static String pickSecret(ChannelRuntimeConfig cfg, JSONObject settingJson, String... keys) {
        for (String key : keys) {
            if (cfg != null) {
                String v = cfg.secretValue(key);
                if (!isBlank(v)) {
                    return v;
                }
                String c = cfg.configValue(key);
                if (!isBlank(c)) {
                    return c;
                }
            }
            if (settingJson != null) {
                String v = settingJson.getString(key);
                if (!isBlank(v)) {
                    return v.trim();
                }
            }
        }
        return null;
    }

    private static HttpServletRequest currentRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        return attrs instanceof ServletRequestAttributes sra ? sra.getRequest() : null;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
