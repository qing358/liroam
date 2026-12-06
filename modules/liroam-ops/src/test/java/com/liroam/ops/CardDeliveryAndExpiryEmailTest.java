package com.liroam.ops;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.time.Duration;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.Result;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.liroam.fulfillment.card.CardKyc;
import com.liroam.fulfillment.state.KycStatus;
import com.liroam.ops.notify.ExpiryReminders;

/**
 * 交码二维码邮件与到期提醒邮件测试：
 * 1. 绑定邮箱的会员在交码成功（非实名拦截态）时自动收到含套餐名、订单号、ICCID 尾号、cid:esim-qr 二维码图片、LPA 文本与 iOS 一键安装链接的 HTML 邮件，且 lr_notification.email_status = 'SENT'；
 * 2. 实名拦截（BLOCK_DELIVERY）未通过时不发邮件，实名过闸后自动补发二维码邮件；
 * 3. 到期提醒同步向绑定邮箱发送邮件并记录 email_status（SENT / FAILED / NONE）。
 */
class CardDeliveryAndExpiryEmailTest {

    private static OpsFixture f;
    private static ExpiryReminders reminders;
    private static CardKyc cardKyc;

    @BeforeAll
    static void start() {
        f = OpsFixture.start("ops_email_delivery");
        reminders = f.bean(ExpiryReminders.class);
        cardKyc = f.bean(CardKyc.class);
    }

    @AfterAll
    static void stop() {
        f.close();
    }

    @BeforeEach
    void reset() {
        f.reset();
    }

    @Test
    void deliversQrEmailWithPlanNameOrderSnIccidLpaAndIosLinkWhenMemberHasBoundEmail() throws Exception {
        f.email.bind("m-mail-1", "roamer@qq.com");
        long card = f.deliveredCard("ORD-QR-001", "m-mail-1");

        assertThat(f.email.sent).hasSize(1);
        OpsFixture.FakeEmail.SentMail mail = f.email.sent.getFirst();
        assertThat(mail.memberId()).isEqualTo("m-mail-1");
        assertThat(mail.email()).isEqualTo("roamer@qq.com");
        assertThat(mail.subject()).contains("轻游").contains("eSIM");
        assertThat(mail.htmlBody())
                .contains("ORD-QR-001")
                .contains("0001")
                .contains("cid:esim-qr")
                .contains("LPA:1$")
                .contains("https://esimsetup.apple.com/esim_qrcode_provisioning?carddata=");

        byte[] qrPng = mail.inlineAttachments().get("esim-qr");
        assertThat(qrPng).isNotNull().isNotEmpty();
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(qrPng));
        assertThat(img).isNotNull();
        Result decoded = new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(img))));
        assertThat(decoded.getText()).startsWith("LPA:1$");

        String emailStatus = f.h.jdbc.queryForObject(
                "SELECT email_status FROM lr_notification WHERE card_asset_id = ? AND dedupe_key = ?",
                String.class, card, "DELIVERY:" + card);
        assertThat(emailStatus).isEqualTo("SENT");
    }

    @Test
    void kycBlockedCardDoesNotSendQrEmailUntilKycVerified() {
        f.email.bind("m-kyc", "kyc.user@qq.com");
        f.h.jdbc.update("UPDATE lr_sku_binding SET kyc_gate_mode = 'BLOCK_DELIVERY' WHERE li_goods_sku_id = 'SKU-A'");

        f.h.importPoolA(1, true);
        long card = f.h.acceptCard("ORD-KYC-001", f.h.catalog.skuANew, "m-kyc");
        f.h.drain();

        // 实名未通过时，交码虽已落库但卡停在 PROVISIONED，不得提前向买家发二维码邮件
        assertThat(f.email.sent).isEmpty();
        assertThat(f.h.count("lr_notification WHERE card_asset_id = ?", card)).isZero();

        // 实名过闸后，自动推进为 DELIVERED 并触发发送二维码邮件
        cardKyc.review(card, KycStatus.VERIFIED, "核验通过", OpsFixture.OP);

        assertThat(f.email.sent).hasSize(1);
        assertThat(f.email.sent.getFirst().htmlBody()).contains("ORD-KYC-001").contains("cid:esim-qr");
        String emailStatus = f.h.jdbc.queryForObject(
                "SELECT email_status FROM lr_notification WHERE card_asset_id = ? AND dedupe_key = ?",
                String.class, card, "DELIVERY:" + card);
        assertThat(emailStatus).isEqualTo("SENT");
    }

    @Test
    void expiryRemindersSendEmailAndRecordStatusWhenMemberHasBoundEmail() {
        long cardWithEmail = f.deliveredCard("ORD-EXP-1", "m-exp-1");
        long cardWithoutEmail = f.deliveredCard("ORD-EXP-2", "m-exp-2");
        f.email.bind("m-exp-1", "exp1@qq.com");

        f.inUseUntil(cardWithEmail, f.now().plus(Duration.ofHours(20)));
        f.inUseUntil(cardWithoutEmail, f.now().plus(Duration.ofHours(20)));

        assertThat(reminders.runOnce()).isEqualTo(2);
        assertThat(f.email.sent).hasSize(1);
        assertThat(f.email.sent.getFirst().email()).isEqualTo("exp1@qq.com");

        String statusWithEmail = f.h.jdbc.queryForObject(
                "SELECT email_status FROM lr_notification WHERE card_asset_id = ? AND kind = 'EXPIRY_REMIND'",
                String.class, cardWithEmail);
        String statusWithoutEmail = f.h.jdbc.queryForObject(
                "SELECT email_status FROM lr_notification WHERE card_asset_id = ? AND kind = 'EXPIRY_REMIND'",
                String.class, cardWithoutEmail);
        assertThat(statusWithEmail).isEqualTo("SENT");
        assertThat(statusWithoutEmail).isEqualTo("NONE");

        // 邮件发送失败时记 FAILED
        long cardFail = f.deliveredCard("ORD-EXP-3", "m-exp-3");
        f.email.bind("m-exp-3", "fail@qq.com");
        f.email.succeed = false;
        f.inUseUntil(cardFail, f.now().plus(Duration.ofHours(10)));
        assertThat(reminders.runOnce()).isEqualTo(1);
        String statusFail = f.h.jdbc.queryForObject(
                "SELECT email_status FROM lr_notification WHERE card_asset_id = ? AND kind = 'EXPIRY_REMIND'",
                String.class, cardFail);
        assertThat(statusFail).isEqualTo("FAILED");
    }
}
