package com.liroam.ops.notify;

import java.util.Map;
import java.util.Optional;

/**
 * 给会员发邮件的端口（可换家的外部能力）：实现方按会员 id 取绑定邮箱并调用邮件通道发送。
 * 会员未绑定邮箱时不发送。
 */
public interface MemberEmail {

    /**
     * 查询会员当前绑定的邮箱（小写归一化）；未绑定时返回 empty。
     */
    Optional<String> boundEmail(String memberId);

    /**
     * 向会员绑定邮箱发送支持内联 PNG 图片（cid:）的 HTML 邮件。
     *
     * @param memberId             会员 ID
     * @param subject              邮件主题
     * @param htmlBody             HTML 正文
     * @param inlinePngAttachments cid -> PNG 字节数组
     * @return 发送成功返回 true，失败返回 false
     */
    boolean sendHtml(String memberId, String subject, String htmlBody, Map<String, byte[]> inlinePngAttachments);
}
