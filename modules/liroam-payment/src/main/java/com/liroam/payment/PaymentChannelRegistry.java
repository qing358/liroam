package com.liroam.payment;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.liroam.common.web.UserFacingException;

public class PaymentChannelRegistry {

    private final Map<String, PaymentChannelAdapter> adapters = new LinkedHashMap<>();

    public PaymentChannelRegistry(List<PaymentChannelAdapter> adapterList) {
        if (adapterList != null) {
            for (PaymentChannelAdapter adapter : adapterList) {
                String code = normalize(adapter.channelCode());
                adapters.put(code, adapter);
            }
        }
    }

    public Optional<PaymentChannelAdapter> find(String channelCode) {
        if (channelCode == null || channelCode.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(adapters.get(normalize(channelCode)));
    }

    public PaymentChannelAdapter require(String channelCode) {
        return find(channelCode)
                .orElseThrow(() -> new UserFacingException("未装配的支付收单通道：" + channelCode));
    }

    public Collection<PaymentChannelAdapter> all() {
        return List.copyOf(adapters.values());
    }

    public static String normalize(String channelCode) {
        return channelCode == null ? "" : channelCode.trim().toUpperCase(Locale.ROOT);
    }
}
