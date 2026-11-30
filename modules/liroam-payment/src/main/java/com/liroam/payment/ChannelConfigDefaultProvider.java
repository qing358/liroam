package com.liroam.payment;

import java.util.Map;

/**
 * 适配器可选提供的环境变量/属性默认配置源（当库中尚未保存通道配置或敏感凭证时自动兜底合并）。
 */
public interface ChannelConfigDefaultProvider {

    String channelCode();

    default boolean defaultEnabled() {
        return false;
    }

    default Map<String, String> defaultConfig() {
        return Map.of();
    }

    default Map<String, String> defaultSecrets() {
        return Map.of();
    }
}
