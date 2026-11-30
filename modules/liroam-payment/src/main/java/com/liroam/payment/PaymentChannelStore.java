package com.liroam.payment;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

import com.liroam.common.crypto.SensitiveCipher;
import com.liroam.common.crypto.SensitiveCipher.Sealed;
import com.liroam.common.crypto.SensitiveField;
import com.liroam.common.time.UtcColumns;
import com.liroam.payment.PaymentChannelAdapter.ChannelReadiness;
import com.liroam.payment.PaymentChannelAdapter.ChannelRuntimeConfig;
import com.liroam.payment.PaymentChannelAdapter.ConfigFieldSpec;
import com.liroam.payment.PaymentChannelAdapter.ProbeResult;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

public class PaymentChannelStore {

    private static final TypeReference<Map<String, String>> STRING_MAP_TYPE = new TypeReference<>() {
    };

    public record ChannelConfigView(
            String channelCode,
            String displayName,
            boolean enabled,
            boolean simulated,
            List<String> supportedMethods,
            List<String> supportedTerminals,
            Map<String, String> config,
            Map<String, Boolean> secretConfigured,
            Map<String, String> secretMasks,
            List<ConfigFieldSpec> fields,
            boolean ready,
            String readinessMessage,
            Boolean lastProbeOk,
            String lastProbeMessage,
            Instant lastProbeAt) {
    }

    public record ChannelUpdateCommand(
            Boolean enabled,
            Map<String, String> config,
            Map<String, String> secrets) {
    }

    private record ChannelRow(
            long id,
            String channelCode,
            String displayName,
            boolean enabled,
            String configJson,
            byte[] secretCipher,
            Integer keyVersion,
            Boolean lastProbeOk,
            String lastProbeMsg,
            LocalDateTime lastProbeAt) {
    }

    private final JdbcClient jdbc;
    private final TransactionOperations tx;
    private final SensitiveCipher cipher;
    private final PaymentChannelRegistry registry;
    private final Map<String, ChannelConfigDefaultProvider> defaultProviders;
    private final JsonMapper json;
    private final Clock clock;

    public PaymentChannelStore(
            JdbcClient jdbc,
            TransactionOperations tx,
            SensitiveCipher cipher,
            PaymentChannelRegistry registry,
            List<ChannelConfigDefaultProvider> providers,
            JsonMapper json,
            Clock clock) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.cipher = cipher;
        this.registry = registry;
        this.json = json;
        this.clock = clock;
        Map<String, ChannelConfigDefaultProvider> map = new LinkedHashMap<>();
        if (providers != null) {
            for (ChannelConfigDefaultProvider p : providers) {
                map.put(PaymentChannelRegistry.normalize(p.channelCode()), p);
            }
        }
        this.defaultProviders = Map.copyOf(map);
    }

    /** 幂等确保当前已装配的所有适配器都在 lr_payment_channel_config 有记录。 */
    public void ensureRegisteredChannels() {
        LocalDateTime now = UtcColumns.toColumn(clock.instant());
        for (PaymentChannelAdapter adapter : registry.all()) {
            String code = PaymentChannelRegistry.normalize(adapter.channelCode());
            ChannelConfigDefaultProvider def = defaultProviders.get(code);
            boolean defaultEnabled = def != null ? def.defaultEnabled() : !adapter.isSimulated()
                    && (BuiltInChannels.WECHAT_DIRECT.equals(code)
                            || BuiltInChannels.ALIPAY_DIRECT.equals(code)
                            || BuiltInChannels.WALLET.equals(code));
            jdbc.sql("""
                    INSERT INTO lr_payment_channel_config (channel_code, display_name, enabled, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?)
                    ON DUPLICATE KEY UPDATE display_name = VALUES(display_name)
                    """)
                    .params(code, adapter.displayName(), defaultEnabled ? 1 : 0, now, now)
                    .update();
        }
    }

    public ChannelRuntimeConfig runtimeConfig(String channelCode) {
        String code = PaymentChannelRegistry.normalize(channelCode);
        registry.require(code);
        Optional<ChannelRow> rowOpt = findRow(code);
        ChannelConfigDefaultProvider def = defaultProviders.get(code);

        Map<String, String> mergedConfig = new LinkedHashMap<>();
        if (def != null && def.defaultConfig() != null) {
            def.defaultConfig().forEach((k, v) -> {
                if (v != null && !v.isBlank()) {
                    mergedConfig.put(k, v);
                }
            });
        }
        Map<String, String> mergedSecrets = new LinkedHashMap<>();
        if (def != null && def.defaultSecrets() != null) {
            def.defaultSecrets().forEach((k, v) -> {
                if (v != null && !v.isBlank()) {
                    mergedSecrets.put(k, v);
                }
            });
        }

        boolean enabled = def != null && def.defaultEnabled();
        if (rowOpt.isPresent()) {
            ChannelRow row = rowOpt.get();
            enabled = row.enabled();
            Map<String, String> dbCfg = parseStringMap(row.configJson());
            dbCfg.forEach((k, v) -> {
                if (v != null && !v.isBlank()) {
                    mergedConfig.put(k, v);
                }
            });
            Map<String, String> dbSecrets = decryptSecrets(row);
            dbSecrets.forEach((k, v) -> {
                if (v != null && !v.isBlank()) {
                    mergedSecrets.put(k, v);
                }
            });
        }
        return new ChannelRuntimeConfig(code, enabled, Map.copyOf(mergedConfig), Map.copyOf(mergedSecrets));
    }

    public List<ChannelConfigView> listViews() {
        ensureRegisteredChannels();
        List<ChannelConfigView> result = new ArrayList<>();
        for (PaymentChannelAdapter adapter : registry.all()) {
            result.add(toView(adapter));
        }
        return result;
    }

    public ChannelConfigView view(String channelCode) {
        PaymentChannelAdapter adapter = registry.require(channelCode);
        return toView(adapter);
    }

    public ChannelConfigView saveConfig(String channelCode, ChannelUpdateCommand update, String actor) {
        String code = PaymentChannelRegistry.normalize(channelCode);
        PaymentChannelAdapter adapter = registry.require(code);
        ensureRegisteredChannels();

        tx.executeWithoutResult(status -> {
            ChannelRow current = findRow(code).orElseThrow();
            boolean nextEnabled = update.enabled() != null ? update.enabled() : current.enabled();

            Map<String, String> nextConfig = new LinkedHashMap<>(parseStringMap(current.configJson()));
            if (update.config() != null) {
                update.config().forEach((k, v) -> {
                    if (v == null || v.isBlank()) {
                        nextConfig.remove(k);
                    } else {
                        nextConfig.put(k, v.trim());
                    }
                });
            }

            Map<String, String> nextSecrets = new LinkedHashMap<>(decryptSecrets(current));
            if (update.secrets() != null) {
                update.secrets().forEach((k, v) -> {
                    // 未传或空白视为不改动已有敏感字段；传 "__CLEAR__" 清空
                    if ("__CLEAR__".equals(v)) {
                        nextSecrets.remove(k);
                    } else if (v != null && !v.isBlank()) {
                        nextSecrets.put(k, v.trim());
                    }
                });
            }

            String configJsonStr = nextConfig.isEmpty() ? null : writeStringMap(nextConfig);
            byte[] cipherBytes = null;
            Integer keyVer = null;
            if (!nextSecrets.isEmpty()) {
                Sealed sealed = cipher.seal(SensitiveField.PAYMENT_SECRET, writeStringMap(nextSecrets));
                cipherBytes = sealed.bytes();
                keyVer = sealed.keyVersion();
            }

            LocalDateTime now = UtcColumns.toColumn(clock.instant());
            jdbc.sql("""
                    UPDATE lr_payment_channel_config
                       SET enabled = ?,
                           config_json = CAST(? AS JSON),
                           secret_cipher = ?,
                           key_version = ?,
                           updated_by = ?,
                           updated_at = ?
                     WHERE channel_code = ?
                    """)
                    .params(nextEnabled ? 1 : 0, configJsonStr, cipherBytes, keyVer, actor, now, code)
                    .update();
        });

        return toView(adapter);
    }

    public void recordProbeResult(String channelCode, ProbeResult result, String actor) {
        String code = PaymentChannelRegistry.normalize(channelCode);
        ensureRegisteredChannels();
        String msg = result.message();
        if (msg != null && msg.length() > 255) {
            msg = msg.substring(0, 255);
        }
        LocalDateTime checkedAt = UtcColumns.toColumn(result.checkedAt() != null ? result.checkedAt() : clock.instant());
        LocalDateTime now = UtcColumns.toColumn(clock.instant());
        jdbc.sql("""
                UPDATE lr_payment_channel_config
                   SET last_probe_ok = ?,
                       last_probe_msg = ?,
                       last_probe_at = ?,
                       updated_by = COALESCE(?, updated_by),
                       updated_at = ?
                 WHERE channel_code = ?
                """)
                .params(result.ready() ? 1 : 0, msg, checkedAt, actor, now, code)
                .update();
    }

    public ChannelReadiness readiness(String channelCode) {
        PaymentChannelAdapter adapter = registry.require(channelCode);
        return adapter.checkReadiness(runtimeConfig(channelCode));
    }

    private ChannelConfigView toView(PaymentChannelAdapter adapter) {
        String code = PaymentChannelRegistry.normalize(adapter.channelCode());
        Optional<ChannelRow> rowOpt = findRow(code);
        ChannelRuntimeConfig runtime = runtimeConfig(code);
        ChannelReadiness readiness = adapter.checkReadiness(runtime);

        Map<String, Boolean> secretConfigured = new LinkedHashMap<>();
        Map<String, String> secretMasks = new LinkedHashMap<>();
        for (ConfigFieldSpec spec : adapter.configFields()) {
            if (spec.secret()) {
                String val = runtime.secretValue(spec.key());
                boolean present = val != null && !val.isBlank();
                secretConfigured.put(spec.key(), present);
                secretMasks.put(spec.key(), present ? maskSecret(val) : "");
            }
        }
        runtime.secrets().forEach((k, v) -> {
            if (!secretConfigured.containsKey(k)) {
                boolean present = v != null && !v.isBlank();
                secretConfigured.put(k, present);
                secretMasks.put(k, present ? maskSecret(v) : "");
            }
        });

        Boolean lastProbeOk = rowOpt.map(ChannelRow::lastProbeOk).orElse(null);
        String lastProbeMsg = rowOpt.map(ChannelRow::lastProbeMsg).orElse(null);
        Instant lastProbeAt = rowOpt.map(ChannelRow::lastProbeAt).map(UtcColumns::fromColumn).orElse(null);

        return new ChannelConfigView(
                code,
                adapter.displayName(),
                runtime.enabled(),
                adapter.isSimulated(),
                adapter.supportedMethods().stream().map(Enum::name).sorted().toList(),
                adapter.supportedTerminals().stream().map(Enum::name).sorted().toList(),
                runtime.config(),
                Map.copyOf(secretConfigured),
                Map.copyOf(secretMasks),
                adapter.configFields(),
                readiness.ready(),
                readiness.message(),
                lastProbeOk,
                lastProbeMsg,
                lastProbeAt);
    }

    private static String maskSecret(String secret) {
        String trimmed = secret.trim();
        if (trimmed.contains("BEGIN ")) {
            return "PEM 已加密配置（长度 " + trimmed.length() + "）";
        }
        if (trimmed.length() <= 8) {
            return "******";
        }
        return trimmed.substring(0, 3) + "******" + trimmed.substring(trimmed.length() - 3);
    }

    private Optional<ChannelRow> findRow(String code) {
        return jdbc.sql("""
                SELECT id, channel_code, display_name, enabled, CAST(config_json AS CHAR) AS config_json,
                       secret_cipher, key_version, last_probe_ok, last_probe_msg, last_probe_at
                  FROM lr_payment_channel_config
                 WHERE channel_code = ?
                """)
                .param(code)
                .query((rs, rowNum) -> {
                    Object probeOkObj = rs.getObject("last_probe_ok");
                    Boolean probeOk = probeOkObj == null ? null
                            : (probeOkObj instanceof Boolean b ? b : ((Number) probeOkObj).intValue() != 0);
                    return new ChannelRow(
                            rs.getLong("id"),
                            rs.getString("channel_code"),
                            rs.getString("display_name"),
                            rs.getInt("enabled") != 0,
                            rs.getString("config_json"),
                            rs.getBytes("secret_cipher"),
                            (Integer) rs.getObject("key_version"),
                            probeOk,
                            rs.getString("last_probe_msg"),
                            rs.getObject("last_probe_at", LocalDateTime.class));
                })
                .optional();
    }

    private Map<String, String> parseStringMap(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, String> parsed = json.readValue(rawJson, STRING_MAP_TYPE);
            return parsed == null ? Map.of() : parsed;
        } catch (RuntimeException e) {
            throw new IllegalStateException("解析通道配置 JSON 失败", e);
        }
    }

    private Map<String, String> decryptSecrets(ChannelRow row) {
        if (row.secretCipher() == null || row.secretCipher().length == 0 || row.keyVersion() == null) {
            return Map.of();
        }
        String decryptedJson = cipher.open(SensitiveField.PAYMENT_SECRET, new Sealed(row.keyVersion(), row.secretCipher()));
        return parseStringMap(decryptedJson);
    }

    private String writeStringMap(Map<String, String> map) {
        try {
            return json.writeValueAsString(map);
        } catch (RuntimeException e) {
            throw new IllegalStateException("序列化通道配置 JSON 失败", e);
        }
    }
}
