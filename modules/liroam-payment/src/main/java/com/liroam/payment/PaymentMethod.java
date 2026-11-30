package com.liroam.payment;

import java.util.Locale;
import java.util.Optional;

public enum PaymentMethod {
    WECHAT("微信支付"),
    ALIPAY("支付宝"),
    UNIONPAY("云闪付"),
    WALLET("余额支付");

    private final String label;

    PaymentMethod(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static Optional<PaymentMethod> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(PaymentMethod.valueOf(raw.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
