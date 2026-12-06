package cn.lili.modules.email;

import cn.lili.modules.verification.entity.enums.VerificationEnums;

import java.util.Map;

/**
 * 邮件验证码与 HTML 邮件发送接口
 */
public interface EmailUtil {

    /**
     * 发送邮箱验证码
     *
     * @param email             目标邮箱
     * @param verificationEnums 验证场景
     * @param uuid              客户端标识
     */
    void sendEmailCode(String email, VerificationEnums verificationEnums, String uuid);

    /**
     * 校验邮箱验证码（验证通过后立即删除缓存键）
     *
     * @param email             目标邮箱
     * @param verificationEnums 验证场景
     * @param uuid              客户端标识
     * @param code              待核验验证码
     * @return 是否通过
     */
    boolean verifyCode(String email, VerificationEnums verificationEnums, String uuid, String code);

    /**
     * 发送支持内联 PNG 附件（cid:）的 HTML 邮件
     *
     * @param toEmail              收件人邮箱
     * @param subject              邮件主题
     * @param htmlContent          HTML 正文
     * @param inlinePngAttachments cid -> PNG 字节数组
     */
    void sendHtmlMail(String toEmail, String subject, String htmlContent, Map<String, byte[]> inlinePngAttachments);
}
