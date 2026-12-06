package com.liroam.shell.member;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.liroam.ops.notify.MemberEmail;

import cn.lili.modules.email.EmailUtil;
import cn.lili.modules.member.entity.dos.Member;
import cn.lili.modules.member.service.MemberService;

/**
 * 会员邮件发送壳适配实现：读取壳 {@code li_member.email} 并通过 {@link EmailUtil} 发送 HTML 邮件。
 */
public class ShellMemberEmail implements MemberEmail {

    private static final Logger log = LoggerFactory.getLogger(ShellMemberEmail.class);

    private final MemberService members;
    private final EmailUtil emailUtil;

    public ShellMemberEmail(MemberService members, EmailUtil emailUtil) {
        this.members = members;
        this.emailUtil = emailUtil;
    }

    @Override
    public Optional<String> boundEmail(String memberId) {
        if (memberId == null || memberId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(members.getById(memberId))
                .map(Member::getEmail)
                .map(String::trim)
                .filter(e -> !e.isEmpty())
                .map(e -> e.toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean sendHtml(String memberId, String subject, String htmlBody, Map<String, byte[]> inlinePngAttachments) {
        if (emailUtil == null) {
            return false;
        }
        Optional<String> target = boundEmail(memberId);
        if (target.isEmpty()) {
            return false;
        }
        try {
            emailUtil.sendHtmlMail(target.get(), subject, htmlBody, inlinePngAttachments == null ? Map.of() : inlinePngAttachments);
            return true;
        } catch (RuntimeException e) {
            log.warn("向会员 {} 发送邮件失败：{}", memberId, e.getMessage());
            return false;
        }
    }
}
