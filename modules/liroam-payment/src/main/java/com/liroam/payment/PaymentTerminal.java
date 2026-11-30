package com.liroam.payment;

import java.util.Locale;

import com.liroam.common.web.UserFacingException;

public enum PaymentTerminal {
    PC("电脑网页"),
    H5("手机浏览器"),
    WECHAT_H5("微信内网页"),
    WECHAT_MP("微信小程序");

    private final String label;

    PaymentTerminal(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static PaymentTerminal resolve(String rawClientType) {
        if (rawClientType == null || rawClientType.isBlank()) {
            return PC;
        }
        return switch (rawClientType.trim().toUpperCase(Locale.ROOT)) {
            case "PC", "NATIVE" -> PC;
            case "H5", "APP", "WAP" -> H5;
            case "WECHAT_H5", "JSAPI" -> WECHAT_H5;
            case "WECHAT_MP", "MP", "MINIPROGRAM" -> WECHAT_MP;
            default -> throw new UserFacingException("不支持的支付终端类型：" + rawClientType);
        };
    }
}
