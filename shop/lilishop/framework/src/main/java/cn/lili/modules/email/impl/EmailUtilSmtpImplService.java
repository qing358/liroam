package cn.lili.modules.email.impl;

import cn.hutool.core.util.DesensitizedUtil;
import cn.hutool.core.util.StrUtil;
import cn.lili.cache.Cache;
import cn.lili.cache.CachePrefix;
import cn.lili.common.enums.ResultCode;
import cn.lili.common.exception.ServiceException;
import cn.lili.common.utils.CommonUtil;
import cn.lili.common.utils.RegularUtil;
import cn.lili.modules.email.EmailUtil;
import cn.lili.modules.system.entity.dos.Setting;
import cn.lili.modules.system.entity.dto.EmailSetting;
import cn.lili.modules.system.entity.enums.SettingEnum;
import cn.lili.modules.system.service.SettingService;
import cn.lili.modules.verification.entity.enums.VerificationEnums;
import com.google.gson.Gson;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.function.Function;

/**
 * 邮件发送与邮箱验证码 SMTP 实现（对称于 SmsUtilAliImplService）
 */
@Component
@Slf4j
public class EmailUtilSmtpImplService implements EmailUtil {

    @Autowired
    private Cache cache;
    @Autowired
    private SettingService settingService;

    private JavaMailSender mailSenderOverride;
    private Function<String, String> envReader = System::getenv;

    @Override
    public void sendEmailCode(String email, VerificationEnums verificationEnums, String uuid) {
        String normalizedEmail = normalizeEmail(email);
        if (!RegularUtil.email(normalizedEmail)) {
            throw new ServiceException(ResultCode.EMAIL_FORMAT_ERROR);
        }
        if (!isSupportedScene(verificationEnums)) {
            return;
        }
        EmailSetting emailSetting = loadEmailSetting();
        String code = CommonUtil.getRandomNum();

        if (Boolean.TRUE.equals(emailSetting.getIsTestModel())) {
            code = "111111";
            log.info("测试模式，不发邮件，接收邮箱：{}，场景：{}", DesensitizedUtil.email(normalizedEmail), verificationEnums);
        } else {
            log.info("发送邮箱验证码，接收邮箱：{}，场景：{}", DesensitizedUtil.email(normalizedEmail), verificationEnums);
            String subject = "【轻游 Liroam】您的邮箱验证码";
            String html = buildVerificationHtml(code, sceneLabel(verificationEnums));
            deliverHtml(emailSetting, normalizedEmail, subject, html, Map.of());
        }
        cache.put(cacheKey(verificationEnums, normalizedEmail, uuid), code, 300L);
    }

    @Override
    public boolean verifyCode(String email, VerificationEnums verificationEnums, String uuid, String code) {
        String normalizedEmail = normalizeEmail(email);
        if (StrUtil.isBlank(normalizedEmail) || StrUtil.isBlank(code)) {
            return false;
        }
        String key = cacheKey(verificationEnums, normalizedEmail, uuid);
        Object result = cache.get(key);
        if (code.trim().equals(result)) {
            cache.remove(key);
            return true;
        }
        return false;
    }

    @Override
    public void sendHtmlMail(String toEmail, String subject, String htmlContent, Map<String, byte[]> inlinePngAttachments) {
        String normalizedEmail = normalizeEmail(toEmail);
        if (!RegularUtil.email(normalizedEmail)) {
            throw new ServiceException(ResultCode.EMAIL_FORMAT_ERROR);
        }
        EmailSetting emailSetting = loadEmailSetting();
        if (Boolean.TRUE.equals(emailSetting.getIsTestModel()) && mailSenderOverride == null) {
            log.info("测试模式，跳过外发 HTML 邮件，接收邮箱：{}，主题：{}", DesensitizedUtil.email(normalizedEmail), subject);
            return;
        }
        log.info("发送通知邮件，接收邮箱：{}，主题：{}", DesensitizedUtil.email(normalizedEmail), subject);
        deliverHtml(emailSetting, normalizedEmail, subject, htmlContent, inlinePngAttachments);
    }

    private void deliverHtml(EmailSetting setting, String toEmail, String subject, String htmlContent, Map<String, byte[]> inlinePngAttachments) {
        JavaMailSender sender = resolveMailSender(setting);
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            String fromAddress = StrUtil.isNotBlank(setting.getUsername()) ? setting.getUsername().trim() : "noreply@mymanyou.com";
            String fromName = StrUtil.isNotBlank(setting.getFromName()) ? setting.getFromName().trim() : EmailSetting.DEFAULT_FROM_NAME;
            helper.setFrom(new InternetAddress(fromAddress, fromName, StandardCharsets.UTF_8.name()));
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(htmlContent, true);
            if (inlinePngAttachments != null) {
                for (Map.Entry<String, byte[]> entry : inlinePngAttachments.entrySet()) {
                    if (StrUtil.isNotBlank(entry.getKey()) && entry.getValue() != null && entry.getValue().length > 0) {
                        helper.addInline(entry.getKey(), new ByteArrayResource(entry.getValue()), "image/png");
                    }
                }
            }
            sender.send(message);
        } catch (ServiceException e) {
            throw e;
        } catch (Exception e) {
            log.error("邮件发送异常，接收邮箱：{}，异常类型：{}", DesensitizedUtil.email(toEmail), e.getClass().getSimpleName());
            throw new ServiceException(ResultCode.EMAIL_SEND_ERROR);
        }
    }

    private JavaMailSender resolveMailSender(EmailSetting setting) {
        if (mailSenderOverride != null) {
            return mailSenderOverride;
        }
        if (StrUtil.isBlank(setting.getHost()) || StrUtil.isBlank(setting.getUsername()) || StrUtil.isBlank(setting.getPassword())) {
            throw new ServiceException(ResultCode.EMAIL_SETTING_ERROR);
        }
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(setting.getHost().trim());
        int port = setting.getPort() != null && setting.getPort() > 0 ? setting.getPort() : EmailSetting.DEFAULT_PORT;
        sender.setPort(port);
        sender.setUsername(setting.getUsername().trim());
        sender.setPassword(setting.getPassword().trim());
        sender.setDefaultEncoding(StandardCharsets.UTF_8.name());

        Properties props = sender.getJavaMailProperties();
        props.put("mail.transport.protocol", "smtp");
        props.put("mail.smtp.auth", "true");
        boolean ssl = setting.getSslEnable() == null || setting.getSslEnable();
        props.put("mail.smtp.ssl.enable", String.valueOf(ssl));
        if (ssl) {
            props.put("mail.smtp.socketFactory.port", String.valueOf(port));
            props.put("mail.smtp.socketFactory.class", "javax.net.ssl.SSLSocketFactory");
            props.put("mail.smtp.socketFactory.fallback", "false");
        }
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");
        return sender;
    }

    private EmailSetting loadEmailSetting() {
        EmailSetting fromDb = null;
        if (settingService != null) {
            Setting setting = settingService.get(SettingEnum.EMAIL_SETTING.name());
            if (setting != null && StrUtil.isNotBlank(setting.getSettingValue())) {
                fromDb = new Gson().fromJson(setting.getSettingValue(), EmailSetting.class);
            }
        }
        return EmailSetting.resolve(fromDb, envReader);
    }

    private static boolean isSupportedScene(VerificationEnums scene) {
        if (scene == null) {
            return false;
        }
        return switch (scene) {
            case LOGIN, REGISTER, FIND_USER, UPDATE_PASSWORD, WALLET_PASSWORD, BIND_MOBILE, BIND_EMAIL -> true;
        };
    }

    private static String sceneLabel(VerificationEnums scene) {
        return switch (scene) {
            case LOGIN -> "登录验证";
            case REGISTER -> "账号注册";
            case FIND_USER, UPDATE_PASSWORD -> "密码重置";
            case BIND_EMAIL -> "绑定邮箱";
            case BIND_MOBILE -> "绑定手机";
            case WALLET_PASSWORD -> "安全验证";
        };
    }

    private static String buildVerificationHtml(String code, String sceneText) {
        return "<div style=\"max-width:520px;margin:0 auto;padding:24px;border:1px solid #E2E8F0;font-family:'PingFang SC','Noto Sans SC',sans-serif;color:#102A43;\">"
                + "<div style=\"font-size:18px;font-weight:600;margin-bottom:16px;color:#0F766E;\">轻游 Liroam</div>"
                + "<p style=\"font-size:14px;line-height:1.6;margin:0 0 12px;\">您正在进行<strong>" + sceneText + "</strong>，本次验证码为：</p>"
                + "<div style=\"font-size:28px;font-weight:700;letter-spacing:4px;padding:12px 16px;background:#F0FDFA;color:#0F766E;display:inline-block;margin:8px 0 16px;\">"
                + code + "</div>"
                + "<p style=\"font-size:12px;color:#64748B;line-height:1.6;margin:0;\">验证码 5 分钟内有效，请勿向他人泄露。如非本人操作，请忽略本邮件。</p>"
                + "<hr style=\"border:none;border-top:1px solid #E2E8F0;margin:20px 0 12px;\"/>"
                + "<div style=\"font-size:12px;color:#94A3B8;\">轻游 Liroam | 想象智能（济南）有限公司</div>"
                + "</div>";
    }

    public static String normalizeEmail(String email) {
        if (email == null) {
            return "";
        }
        return email.trim()
                .replace("&#64;", "@")
                .replace("&#x40;", "@")
                .replace("&#X40;", "@")
                .replace("&#43;", "+")
                .toLowerCase(Locale.ROOT);
    }

    static String cacheKey(VerificationEnums verificationEnums, String normalizedEmail, String uuid) {
        return CachePrefix.EMAIL_CODE.getPrefix() + verificationEnums.name() + uuid + normalizedEmail;
    }
}
