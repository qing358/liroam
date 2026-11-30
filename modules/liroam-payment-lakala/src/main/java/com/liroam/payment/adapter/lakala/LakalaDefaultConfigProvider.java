package com.liroam.payment.adapter.lakala;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.liroam.payment.ChannelConfigDefaultProvider;

public class LakalaDefaultConfigProvider implements ChannelConfigDefaultProvider {

    public static final String KEY_BASE_URL = "baseUrl";
    public static final String KEY_APP_ID = "appId";
    public static final String KEY_SERIAL_NO = "serialNo";
    public static final String KEY_MERCHANT_NO = "merchantNo";
    public static final String KEY_TERM_NO = "termNo";
    public static final String KEY_SUB_APP_ID = "subAppId";
    public static final String KEY_NOTIFY_URL = "notifyUrl";
    public static final String KEY_CALLBACK_URL = "callbackUrl";
    public static final String KEY_EMBEDDED_MP_APP_ID = "embeddedMpAppId";
    public static final String KEY_REFUND_PATH = "refundPath";

    public static final String SECRET_PRIVATE_KEY_PEM = "privateKeyPem";
    public static final String SECRET_GATEWAY_CERT_PEMS = "gatewayCertPems";

    private final LakalaProperties properties;

    public LakalaDefaultConfigProvider(LakalaProperties properties) {
        this.properties = properties;
    }

    @Override
    public String channelCode() {
        return LakalaPaymentChannelAdapter.CHANNEL_CODE;
    }

    @Override
    public Map<String, String> defaultConfig() {
        Map<String, String> cfg = new LinkedHashMap<>();
        putIfHasText(cfg, KEY_BASE_URL, properties.getBaseUrl());
        putIfHasText(cfg, KEY_APP_ID, properties.getAppId());
        putIfHasText(cfg, KEY_SERIAL_NO, properties.getSerialNo());
        putIfHasText(cfg, KEY_MERCHANT_NO, properties.getMerchantNo());
        putIfHasText(cfg, KEY_TERM_NO, properties.getTermNo());
        putIfHasText(cfg, KEY_SUB_APP_ID, properties.getSubAppId());
        putIfHasText(cfg, KEY_NOTIFY_URL, properties.getNotifyUrl());
        putIfHasText(cfg, KEY_CALLBACK_URL, properties.getCallbackUrl());
        putIfHasText(cfg, KEY_EMBEDDED_MP_APP_ID, properties.getEmbeddedMpAppId());
        putIfHasText(cfg, KEY_REFUND_PATH, properties.getRefundPath());
        return cfg;
    }

    @Override
    public Map<String, String> defaultSecrets() {
        Map<String, String> secrets = new LinkedHashMap<>();
        String privateKeyPem = readTextIfPresent(properties.getPrivateKeyPath());
        if (privateKeyPem != null && !privateKeyPem.isBlank()) {
            secrets.put(SECRET_PRIVATE_KEY_PEM, privateKeyPem);
        }
        if (properties.getCertPaths() != null && !properties.getCertPaths().isEmpty()) {
            List<String> pems = new ArrayList<>();
            for (String rawPath : properties.getCertPaths()) {
                if (rawPath == null || rawPath.isBlank()) {
                    continue;
                }
                for (String item : rawPath.split(",")) {
                    String content = readTextIfPresent(item.trim());
                    if (content != null && !content.isBlank()) {
                        pems.add(content.trim());
                    }
                }
            }
            if (!pems.isEmpty()) {
                secrets.put(SECRET_GATEWAY_CERT_PEMS, String.join("\n", pems));
            }
        }
        return secrets;
    }

    private static void putIfHasText(Map<String, String> target, String key, String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value.trim());
        }
    }

    private static String readTextIfPresent(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return null;
        }
        String normalized = rawPath.trim();
        if (normalized.startsWith("~/")) {
            normalized = System.getProperty("user.home") + normalized.substring(1);
        }
        Path path = Path.of(normalized);
        if (!Files.isRegularFile(path)) {
            return null;
        }
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }
}
