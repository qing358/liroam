package com.liroam.ops.notify;

import java.io.ByteArrayOutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.client.j2se.MatrixToImageConfig;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.liroam.common.crypto.SensitiveCipher;
import com.liroam.common.crypto.SensitiveCipher.Sealed;
import com.liroam.common.crypto.SensitiveField;
import com.liroam.common.time.UtcColumns;
import com.liroam.fulfillment.CredentialDelivered;
import com.liroam.fulfillment.card.CardQueries;
import com.liroam.fulfillment.card.CardView;
import com.liroam.fulfillment.poll.PollTiers;
import com.liroam.fulfillment.state.CardAssetStatus;

/**
 * 交码成功邮件通知：当卡已推进为已交付（非实名拦截态）、凭证为 LPA 且属主已绑定邮箱时，
 * 自动发送含套餐名、订单号、ICCID 尾号、内联二维码图片（cid:esim-qr）、LPA 激活码文本与 iOS 一键安装链接的 HTML 邮件，
 * 并更新 lr_notification.email_status。
 */
public class CardDeliveryEmails {

    private static final Logger log = LoggerFactory.getLogger(CardDeliveryEmails.class);

    private record CardMeta(long id, String ownerMemberId, String status, boolean refundHold) {
    }

    private record CredentialRow(String kind, byte[] payloadCipher, Integer keyVersion) {
    }

    private final JdbcClient jdbc;
    private final CardQueries cardQueries;
    private final SensitiveCipher cipher;
    private final Optional<MemberEmail> email;
    private final Clock clock;

    public CardDeliveryEmails(JdbcClient jdbc, CardQueries cardQueries, SensitiveCipher cipher, Optional<MemberEmail> email, Clock clock) {
        this.jdbc = jdbc;
        this.cardQueries = cardQueries;
        this.cipher = cipher;
        this.email = email;
        this.clock = clock;
    }

    @EventListener
    @Order(100)
    public void on(CredentialDelivered event) {
        if (email.isEmpty()) {
            return;
        }
        Optional<CardMeta> metaOpt = jdbc.sql("""
                SELECT id, owner_member_id, status, refund_hold
                  FROM lr_card_asset
                 WHERE id = ?
                """).param(event.cardAssetId()).query(CardMeta.class).optional();
        if (metaOpt.isEmpty()) {
            return;
        }
        CardMeta meta = metaOpt.get();
        if (meta.ownerMemberId() == null || meta.ownerMemberId().isBlank() || meta.refundHold()) {
            return;
        }
        CardAssetStatus status = CardAssetStatus.valueOf(meta.status());
        // 仅当卡已推进为可交付/使用中状态（非实名拦截停留 PROVISIONED）时才允许发送二维码邮件
        if (!PollTiers.pollable(status)) {
            return;
        }
        if (email.get().boundEmail(meta.ownerMemberId()).isEmpty()) {
            return;
        }
        Optional<CredentialRow> credOpt = jdbc.sql("""
                SELECT kind, payload_cipher, key_version
                  FROM lr_card_credential
                 WHERE card_asset_id = ? AND superseded_by IS NULL
                 ORDER BY id DESC LIMIT 1
                """).param(meta.id()).query(CredentialRow.class).optional();
        if (credOpt.isEmpty()) {
            return;
        }
        CredentialRow cred = credOpt.get();
        if (!"LPA".equals(cred.kind()) || cred.payloadCipher() == null || cred.keyVersion() == null) {
            return;
        }
        String dedupeKey = "DELIVERY:" + meta.id();
        Optional<String> existingStatus = jdbc.sql("""
                SELECT email_status FROM lr_notification WHERE dedupe_key = ?
                """).param(dedupeKey).query(String.class).optional();
        if (existingStatus.isPresent() && "SENT".equals(existingStatus.get())) {
            return;
        }

        String lpa = cipher.open(SensitiveField.CREDENTIAL, new Sealed(cred.keyVersion(), cred.payloadCipher()));
        if (lpa == null || lpa.isBlank()) {
            return;
        }

        Optional<CardView> viewOpt = cardQueries.getForMember(meta.id(), meta.ownerMemberId());
        if (viewOpt.isEmpty()) {
            return;
        }
        CardView view = viewOpt.get();
        String planName = view.displayName() != null ? view.displayName() : "旅行 eSIM 套餐";
        String orderSn = view.orderSn() != null && !view.orderSn().isBlank() ? view.orderSn() : "-";
        String iccidLast4 = view.iccidLast4() != null && !view.iccidLast4().isBlank() ? view.iccidLast4() : "-";

        Instant now = clock.instant();
        if (existingStatus.isEmpty()) {
            String bodyText = "您的 " + planName + "（尾号 " + iccidLast4 + "）安装二维码已发送至绑定邮箱，也可在「我的卡」直接查看。";
            try {
                jdbc.sql("""
                        INSERT INTO lr_notification (member_id, kind, card_asset_id, dedupe_key, title, body, read_at, created_at)
                        VALUES (?, 'CARD_DELIVERY', ?, ?, 'eSIM 安装二维码已发送', ?, ?, ?)
                        """).params(meta.ownerMemberId(), meta.id(), dedupeKey, bodyText, UtcColumns.toColumn(now), UtcColumns.toColumn(now))
                        .update();
            } catch (DuplicateKeyException concurrent) {
                return;
            }
        }

        String deliveryStatus = "FAILED";
        try {
            byte[] qrPng = generateQrCodePng(lpa.trim(), 320);
            String iosQuickInstallUrl = "https://esimsetup.apple.com/esim_qrcode_provisioning?carddata="
                    + URLEncoder.encode(lpa.trim(), StandardCharsets.UTF_8);
            String subject = "【轻游 Liroam】您的 " + planName + " eSIM 安装二维码已就绪";
            String html = buildDeliveryHtml(planName, orderSn, iccidLast4, lpa.trim(), iosQuickInstallUrl);
            boolean sent = email.get().sendHtml(meta.ownerMemberId(), subject, html, Map.of("esim-qr", qrPng));
            deliveryStatus = sent ? "SENT" : "FAILED";
        } catch (Exception e) {
            log.warn("交码二维码邮件发送失败：卡 {}，会员 {}", meta.id(), meta.ownerMemberId(), e);
        }
        jdbc.sql("UPDATE lr_notification SET email_status = ? WHERE dedupe_key = ?")
                .params(deliveryStatus, dedupeKey)
                .update();
    }

    static byte[] generateQrCodePng(String content, int size) throws Exception {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        hints.put(EncodeHintType.MARGIN, 1);
        hints.put(EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8.name());
        BitMatrix matrix = new MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints);
        ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
        MatrixToImageWriter.writeToStream(matrix, "PNG", out, new MatrixToImageConfig(0xFF000000, 0xFFFFFFFF));
        return out.toByteArray();
    }

    private static String buildDeliveryHtml(String planName, String orderSn, String iccidLast4, String lpa, String iosInstallUrl) {
        return "<div style=\"max-width:600px;margin:0 auto;padding:24px;border:1px solid #E2E8F0;font-family:'PingFang SC','Noto Sans SC',sans-serif;color:#102A43;\">"
                + "<div style=\"font-size:18px;font-weight:600;color:#0F766E;margin-bottom:16px;\">轻游 Liroam 出境通信</div>"
                + "<p style=\"font-size:15px;margin:0 0 16px;\">您的 eSIM 已开通完成，请凭以下二维码或激活码安装使用：</p>"
                + "<table style=\"width:100%;border-collapse:collapse;margin-bottom:20px;font-size:14px;\">"
                + "<tr><td style=\"padding:8px 0;color:#64748B;width:100px;\">套餐名称</td><td style=\"padding:8px 0;font-weight:600;\">" + escapeHtml(planName) + "</td></tr>"
                + "<tr><td style=\"padding:8px 0;color:#64748B;\">订单编号</td><td style=\"padding:8px 0;\">" + escapeHtml(orderSn) + "</td></tr>"
                + "<tr><td style=\"padding:8px 0;color:#64748B;\">ICCID 尾号</td><td style=\"padding:8px 0;\">****" + escapeHtml(iccidLast4) + "</td></tr>"
                + "</table>"
                + "<div style=\"text-align:center;padding:20px;background:#F8FAFC;border:1px solid #E2E8F0;margin-bottom:20px;\">"
                + "<img src=\"cid:esim-qr\" alt=\"eSIM 安装二维码\" width=\"220\" height=\"220\" style=\"display:inline-block;border:1px solid #CBD5E1;background:#FFFFFF;padding:8px;\"/>"
                + "<div style=\"font-size:12px;color:#64748B;margin-top:8px;\">请使用手机「设置 › 蜂窝网络 › 添加 eSIM」扫描上方二维码</div>"
                + "</div>"
                + "<div style=\"margin-bottom:16px;\">"
                + "<div style=\"font-size:13px;font-weight:600;margin-bottom:6px;\">LPA 激活码（支持手动复制安装）</div>"
                + "<div style=\"padding:10px 12px;background:#F1F5F9;font-family:monospace;font-size:12px;word-break:break-all;border:1px solid #CBD5E1;\">"
                + escapeHtml(lpa) + "</div>"
                + "</div>"
                + "<div style=\"margin-bottom:20px;\">"
                + "<div style=\"font-size:13px;font-weight:600;margin-bottom:6px;\">iPhone 一键安装（iOS 17.4 及以上系统）</div>"
                + "<a href=\"" + escapeHtml(iosInstallUrl) + "\" style=\"display:inline-block;padding:10px 18px;background:#0F766E;color:#FFFFFF;text-decoration:none;font-size:13px;font-weight:600;\">在 iPhone 上一键安装 eSIM</a>"
                + "</div>"
                + "<hr style=\"border:none;border-top:1px solid #E2E8F0;margin:20px 0 12px;\"/>"
                + "<div style=\"font-size:12px;color:#94A3B8;\">轻游 Liroam | 想象智能（济南）有限公司</div>"
                + "</div>";
    }

    private static String escapeHtml(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
