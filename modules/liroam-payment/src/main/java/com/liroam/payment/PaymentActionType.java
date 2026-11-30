package com.liroam.payment;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum PaymentActionType {
    QRCODE("qrcode"),
    REDIRECT("redirect"),
    FORM("form"),
    JSAPI("jsapi"),
    MP_PAY("mp_pay"),
    MP_EMBEDDED("mp_embedded"),
    DIRECT("direct");

    private final String wire;

    PaymentActionType(String wire) {
        this.wire = wire;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static PaymentActionType fromWire(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("payment action is blank");
        }
        String normalized = raw.trim();
        for (PaymentActionType t : values()) {
            if (t.wire.equalsIgnoreCase(normalized) || t.name().equalsIgnoreCase(normalized)) {
                return t;
            }
        }
        throw new IllegalArgumentException("Unknown payment action: " + raw);
    }
}
