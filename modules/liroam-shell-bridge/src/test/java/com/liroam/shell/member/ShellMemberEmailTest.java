package com.liroam.shell.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;

import org.junit.jupiter.api.Test;

import cn.lili.common.enums.ResultCode;
import cn.lili.common.exception.ServiceException;
import cn.lili.modules.email.EmailUtil;
import cn.lili.modules.member.entity.dos.Member;
import cn.lili.modules.member.service.MemberService;

/**
 * 壳会员邮箱端口测试
 */
class ShellMemberEmailTest {

    private final MemberService members = mock(MemberService.class);
    private final EmailUtil emailUtil = mock(EmailUtil.class);
    private final ShellMemberEmail memberEmail = new ShellMemberEmail(members, emailUtil);

    @Test
    void boundEmailReturnsNormalizedEmailOrEmpty() {
        Member m = new Member();
        m.setEmail("  Alice@QQ.com ");
        when(members.getById("m1")).thenReturn(m);

        Member empty = new Member();
        empty.setEmail("   ");
        when(members.getById("m2")).thenReturn(empty);

        assertThat(memberEmail.boundEmail("m1")).contains("alice@qq.com");
        assertThat(memberEmail.boundEmail("m2")).isEmpty();
        assertThat(memberEmail.boundEmail("unknown")).isEmpty();
        assertThat(memberEmail.boundEmail(null)).isEmpty();
    }

    @Test
    void sendHtmlDelegatesToEmailUtilAndCatchesFailures() {
        Member m = new Member();
        m.setEmail("bob@qq.com");
        when(members.getById("m1")).thenReturn(m);

        byte[] png = new byte[] {1, 2, 3};
        assertThat(memberEmail.sendHtml("m1", "Subject", "<p>Body</p>", Map.of("esim-qr", png))).isTrue();
        verify(emailUtil).sendHtmlMail(eq("bob@qq.com"), eq("Subject"), eq("<p>Body</p>"), eq(Map.of("esim-qr", png)));

        doThrow(new ServiceException(ResultCode.EMAIL_SEND_ERROR))
                .when(emailUtil).sendHtmlMail(any(), any(), any(), any());
        assertThat(memberEmail.sendHtml("m1", "Subject", "<p>Body</p>", Map.of())).isFalse();
    }
}
