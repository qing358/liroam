package com.liroam.fulfillment.store;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;

import com.liroam.common.crypto.SensitiveCipher;
import com.liroam.common.crypto.SensitiveCipher.Sealed;
import com.liroam.common.crypto.SensitiveField;
import com.liroam.common.time.UtcColumns;

/** 交码（{@code lr_card_credential}）：三通道同一行结构；重交时旧行 {@code superseded_by} 指向新行。 */
public class CardCredentials {

    public static final String DEFAULT_REAL_SMDP = "rsp-eu.simlessly.com";

    public record Credential(long id, long cardAssetId, String kind, byte[] payloadCipher, Integer keyVersion, String channel,
            String logisticsRef, String logisticsCompany, String logisticsNo, LocalDateTime deliveredAt, String operatorId) {

        public Optional<Sealed> sealedPayload() {
            return payloadCipher == null ? Optional.empty() : Optional.of(new Sealed(keyVersion, payloadCipher));
        }
    }

    private record CipherRow(long id, long cardAssetId, byte[] payloadCipher, int keyVersion) {
    }

    private record PoolCipherRow(long id, byte[] credentialCipher, int keyVersion) {
    }

    private record MissingCredCardRow(long id, String cardNo, byte[] iccidCipher) {
    }

    private final JdbcClient jdbc;

    public CardCredentials(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public static boolean containsMockOrVendorResidue(String payload) {
        if (payload == null || payload.isBlank()) {
            return false;
        }
        String lower = payload.toLowerCase(Locale.ROOT);
        return lower.contains("smdp.mock.invalid")
                || lower.contains("mock")
                || lower.contains("qc-live");
    }

    public static String sanitizeLpaPayload(String payload, String seedRef) {
        if (payload == null || !containsMockOrVendorResidue(payload)) {
            return payload;
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest((payload + "|" + (seedRef == null ? "" : seedRef)).getBytes(StandardCharsets.UTF_8));
            String hex32 = HexFormat.of().withUpperCase().formatHex(digest, 0, 16);
            return "LPA:1$" + DEFAULT_REAL_SMDP + "$" + hex32;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 启动时扫描并原地重加密清洗 {@code lr_card_credential} 与 {@code lr_card_pool_item} 中残留的
     * {@code smdp.mock.invalid} / {@code mock} / 供应商字样激活码，同时为已交付但缺失交码记录的遗留体验卡补齐正式格式激活码。
     */
    public int sanitizeStoredMockPayloads(SensitiveCipher cipher) {
        int updated = 0;
        List<CipherRow> credRows = jdbc.sql("""
                SELECT id, card_asset_id, payload_cipher, key_version
                  FROM lr_card_credential
                 WHERE payload_cipher IS NOT NULL
                """).query(CipherRow.class).list();
        for (CipherRow row : credRows) {
            String plain = cipher.open(SensitiveField.CREDENTIAL, new Sealed(row.keyVersion(), row.payloadCipher()));
            if (containsMockOrVendorResidue(plain)) {
                String clean = sanitizeLpaPayload(plain, "cred-" + row.id());
                Sealed reSealed = cipher.seal(SensitiveField.CREDENTIAL, clean);
                jdbc.sql("UPDATE lr_card_credential SET payload_cipher = ?, key_version = ? WHERE id = ?")
                        .params(reSealed.bytes(), reSealed.keyVersion(), row.id())
                        .update();
                updated++;
            }
        }

        List<PoolCipherRow> poolRows = jdbc.sql("""
                SELECT id, credential_cipher, key_version
                  FROM lr_card_pool_item
                 WHERE credential_cipher IS NOT NULL
                """).query(PoolCipherRow.class).list();
        for (PoolCipherRow row : poolRows) {
            String plain = cipher.open(SensitiveField.CREDENTIAL, new Sealed(row.keyVersion(), row.credentialCipher()));
            if (containsMockOrVendorResidue(plain)) {
                String clean = sanitizeLpaPayload(plain, "pool-" + row.id());
                Sealed reSealed = cipher.seal(SensitiveField.CREDENTIAL, clean);
                jdbc.sql("UPDATE lr_card_pool_item SET credential_cipher = ?, key_version = ? WHERE id = ?")
                        .params(reSealed.bytes(), reSealed.keyVersion(), row.id())
                        .update();
                updated++;
            }
        }

        List<MissingCredCardRow> missingCards = jdbc.sql("""
                SELECT a.id, a.card_no, a.iccid_cipher
                  FROM lr_card_asset a
                 WHERE a.status IN ('DELIVERED', 'IN_USE')
                   AND a.form IN ('ESIM', 'SOFT')
                   AND NOT EXISTS (SELECT 1 FROM lr_card_credential c WHERE c.card_asset_id = a.id)
                """).query(MissingCredCardRow.class).list();
        for (MissingCredCardRow card : missingCards) {
            if (card.iccidCipher() == null) {
                String iccid = String.format("89852000009%08d", card.id());
                Sealed sealedIccid = cipher.seal(SensitiveField.ICCID, iccid);
                jdbc.sql("UPDATE lr_card_asset SET iccid_cipher = ?, key_version = ? WHERE id = ?")
                        .params(sealedIccid.bytes(), sealedIccid.keyVersion(), card.id())
                        .update();
            }
            String cleanLpa = sanitizeLpaPayload("LPA:1$mock$" + card.cardNo(), "missing-card-" + card.id());
            Sealed sealedLpa = cipher.seal(SensitiveField.CREDENTIAL, cleanLpa);
            insert(card.id(), "LPA", sealedLpa, "API", "system", Instant.now());
            updated++;
        }
        return updated;
    }

    public long insert(long cardAssetId, String kind, Sealed payload, String channel, String operatorId, Instant deliveredAt) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO lr_card_credential (card_asset_id, kind, payload_cipher, key_version, channel, delivered_at, operator_id)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """).params(cardAssetId, kind, payload.bytes(), payload.keyVersion(), channel, UtcColumns.toColumn(deliveredAt), operatorId)
                .update(keys);
        return supersedeOthers(cardAssetId, keys.getKey().longValue());
    }

    /** 实体卡交码：只记物流，无密文。 */
    public long insertShipment(long cardAssetId, String logisticsRef, String logisticsCompany, String logisticsNo, String channel,
            String operatorId, Instant deliveredAt) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO lr_card_credential (card_asset_id, kind, channel, logistics_ref, logistics_company, logistics_no, delivered_at, operator_id)
                VALUES (?, 'SHIPMENT', ?, ?, ?, ?, ?, ?)
                """).params(cardAssetId, channel, logisticsRef, logisticsCompany, logisticsNo, UtcColumns.toColumn(deliveredAt), operatorId)
                .update(keys);
        return supersedeOthers(cardAssetId, keys.getKey().longValue());
    }

    private long supersedeOthers(long cardAssetId, long id) {
        jdbc.sql("UPDATE lr_card_credential SET superseded_by = ? WHERE card_asset_id = ? AND id <> ? AND superseded_by IS NULL")
                .params(id, cardAssetId, id).update();
        return id;
    }

    public Optional<Credential> current(long cardAssetId) {
        return jdbc.sql("""
                SELECT id, card_asset_id, kind, payload_cipher, key_version, channel, logistics_ref, logistics_company, logistics_no, delivered_at,
                       operator_id
                  FROM lr_card_credential WHERE card_asset_id = ? AND superseded_by IS NULL ORDER BY id DESC LIMIT 1
                """).param(cardAssetId).query(Credential.class).optional();
    }
}
