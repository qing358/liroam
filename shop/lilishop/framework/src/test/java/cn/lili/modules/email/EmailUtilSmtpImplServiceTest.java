package cn.lili.modules.email;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import cn.lili.cache.Cache;
import cn.lili.cache.CachePrefix;
import cn.lili.common.enums.ResultCode;
import cn.lili.common.exception.ServiceException;
import cn.lili.modules.email.impl.EmailUtilSmtpImplService;
import cn.lili.modules.system.entity.dos.Setting;
import cn.lili.modules.system.entity.dto.EmailSetting;
import cn.lili.modules.system.entity.enums.SettingEnum;
import cn.lili.modules.system.service.SettingService;
import cn.lili.modules.verification.entity.enums.VerificationEnums;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 邮箱验证码与 HTML 邮件发送单元测试
 */
class EmailUtilSmtpImplServiceTest {

    private static final String EMAIL = "Traveler.Test@QQ.com";
    private static final String NORMALIZED_EMAIL = "traveler.test@qq.com";

    private EmailUtilSmtpImplService service;
    private SettingService settingService;
    private Cache<Object> cache;
    private JavaMailSender mailSender;

    @BeforeEach
    void setUp() {
        service = new EmailUtilSmtpImplService();
        settingService = mock(SettingService.class);
        cache = mock(Cache.class);
        mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        ReflectionTestUtils.setField(service, "settingService", settingService);
        ReflectionTestUtils.setField(service, "cache", cache);
        ReflectionTestUtils.setField(service, "mailSenderOverride", mailSender);
    }

    @Test
    void emailSettingPrioritizesDatabaseValuesAndFallsBackToEnvForBlankFields() {
        EmailSetting seedWithBlankCredentials = new EmailSetting();
        seedWithBlankCredentials.setHost("smtp.qq.com");
        seedWithBlankCredentials.setPort(465);
        seedWithBlankCredentials.setUsername("");
        seedWithBlankCredentials.setPassword("");

        Map<String, String> env = Map.of(
                "LIROAM_MAIL_HOST", "smtp.qq.com",
                "LIROAM_MAIL_PORT", "465",
                "LIROAM_MAIL_USERNAME", "notify@qq.com",
                "LIROAM_MAIL_PASSWORD", "env-auth-token",
                "LIROAM_MAIL_FROM_NAME", "轻游 Liroam",
                "LIROAM_MAIL_SSL_ENABLE", "true",
                "LIROAM_MAIL_TEST_MODE", "false"
        );
        EmailSetting fallbackResolved = EmailSetting.resolve(seedWithBlankCredentials, env::get);
        assertThat(fallbackResolved.getHost()).isEqualTo("smtp.qq.com");
        assertThat(fallbackResolved.getPort()).isEqualTo(465);
        assertThat(fallbackResolved.getUsername()).isEqualTo("notify@qq.com");
        assertThat(fallbackResolved.getPassword()).isEqualTo("env-auth-token");

        EmailSetting adminConfigured = new EmailSetting();
        adminConfigured.setHost("smtp.exmail.qq.com");
        adminConfigured.setPort(587);
        adminConfigured.setUsername("service&#64;mymanyou.com");
        adminConfigured.setPassword("admin-saved-secret");
        adminConfigured.setFromName("轻游出行通知");
        adminConfigured.setSslEnable(false);
        adminConfigured.setIsTestModel(true);

        EmailSetting dbPriorityResolved = EmailSetting.resolve(adminConfigured, env::get);
        assertThat(dbPriorityResolved.getHost()).isEqualTo("smtp.exmail.qq.com");
        assertThat(dbPriorityResolved.getPort()).isEqualTo(587);
        assertThat(dbPriorityResolved.getUsername()).isEqualTo("service@mymanyou.com");
        assertThat(dbPriorityResolved.getPassword()).isEqualTo("admin-saved-secret");
        assertThat(dbPriorityResolved.getFromName()).isEqualTo("轻游出行通知");
        assertThat(dbPriorityResolved.getSslEnable()).isFalse();
        assertThat(dbPriorityResolved.getIsTestModel()).isTrue();
    }

    @Test
    void invalidEmailFormatThrowsBeforeSendingOrCaching() {
        useSetting(true);

        assertThatThrownBy(() -> service.sendEmailCode("not-an-email", VerificationEnums.LOGIN, "uuid-1"))
                .isInstanceOf(ServiceException.class)
                .extracting(e -> ((ServiceException) e).getResultCode())
                .isEqualTo(ResultCode.EMAIL_FORMAT_ERROR);

        verify(mailSender, never()).send(any(MimeMessage.class));
        verify(cache, never()).put(any(), any(), anyLong());
    }

    @Test
    void testModelUsesFixedCode111111AndSkipsSmtp() {
        useSetting(true);
        List<ILoggingEvent> logs = captureLogs(() -> service.sendEmailCode(" " + EMAIL + " ", VerificationEnums.LOGIN, "uuid-1"));

        verify(mailSender, never()).send(any(MimeMessage.class));
        String expectedKey = CachePrefix.EMAIL_CODE.getPrefix() + "LOGINuuid-1" + NORMALIZED_EMAIL;
        verify(cache).put(eq(expectedKey), eq("111111"), eq(300L));

        when(cache.get(expectedKey)).thenReturn("111111");
        assertThat(service.verifyCode(EMAIL, VerificationEnums.LOGIN, "uuid-1", "111111")).isTrue();
        verify(cache).remove(expectedKey);

        assertThat(logs).isNotEmpty().allSatisfy(event -> assertThat(event.getFormattedMessage())
                .doesNotContain(NORMALIZED_EMAIL)
                .doesNotContain("111111"));
    }

    @Test
    void liveModeSendsBrandVerificationEmailAndVerifiesOnce() throws Exception {
        useSetting(false);

        service.sendEmailCode(EMAIL, VerificationEnums.BIND_EMAIL, "uuid-bind");

        ArgumentCaptor<MimeMessage> messageCaptor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(messageCaptor.capture());

        String expectedKey = CachePrefix.EMAIL_CODE.getPrefix() + "BIND_EMAILuuid-bind" + NORMALIZED_EMAIL;
        ArgumentCaptor<String> codeCaptor = ArgumentCaptor.forClass(String.class);
        verify(cache).put(eq(expectedKey), codeCaptor.capture(), eq(300L));

        String code = codeCaptor.getValue();
        assertThat(code).matches("\\d{6}");
        MimeMessage sent = messageCaptor.getValue();
        assertThat(sent.getSubject()).contains("轻游");

        when(cache.get(expectedKey)).thenReturn(code);
        assertThat(service.verifyCode("  " + EMAIL.toUpperCase() + " ", VerificationEnums.BIND_EMAIL, "uuid-bind", code)).isTrue();
        verify(cache).remove(expectedKey);
    }

    @Test
    void verifyCodeUnescapesOwaspHtmlEntityAtSignFromXssFilter() {
        String expectedKey = CachePrefix.EMAIL_CODE.getPrefix() + "LOGINuuid-xss" + NORMALIZED_EMAIL;
        when(cache.get(expectedKey)).thenReturn("111111");

        assertThat(service.verifyCode("Traveler.Test&#64;QQ.com", VerificationEnums.LOGIN, "uuid-xss", "111111")).isTrue();
        verify(cache).remove(expectedKey);
    }

    @Test
    void smtpFailureThrowsEmailSendErrorAndDoesNotCacheCode() {
        useSetting(false);
        doThrow(new MailSendException("SMTP error")).when(mailSender).send(any(MimeMessage.class));

        assertThatThrownBy(() -> service.sendEmailCode(EMAIL, VerificationEnums.LOGIN, "uuid-err"))
                .isInstanceOf(ServiceException.class)
                .extracting(e -> ((ServiceException) e).getResultCode())
                .isEqualTo(ResultCode.EMAIL_SEND_ERROR);

        verify(cache, never()).put(any(), any(), anyLong());
    }

    @Test
    void sendHtmlMailEmbedsInlinePngAttachment() throws Exception {
        useSetting(false);
        byte[] fakePng = "PNG_BYTES".getBytes(StandardCharsets.UTF_8);

        service.sendHtmlMail(EMAIL, "【轻游 Liroam】您的 eSIM 安装二维码", "<img src=\"cid:esim-qr\"/>", Map.of("esim-qr", fakePng));

        ArgumentCaptor<MimeMessage> messageCaptor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(messageCaptor.capture());
        assertThat(messageCaptor.getValue().getSubject()).contains("eSIM");
    }

    private void useSetting(boolean testModel) {
        Setting setting = new Setting();
        setting.setSettingValue("{\"host\":\"smtp.qq.com\",\"port\":465,\"username\":\"sender@qq.com\",\"password\":\"authcode\",\"fromName\":\"轻游 Liroam\",\"sslEnable\":true,\"isTestModel\":" + testModel + "}");
        when(settingService.get(SettingEnum.EMAIL_SETTING.name())).thenReturn(setting);
        ReflectionTestUtils.setField(service, "envReader", (java.util.function.Function<String, String>) k -> null);
    }

    private static List<ILoggingEvent> captureLogs(Runnable action) {
        Logger logger = (Logger) LoggerFactory.getLogger(EmailUtilSmtpImplService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            action.run();
        } finally {
            logger.detachAppender(appender);
        }
        return appender.list;
    }
}
