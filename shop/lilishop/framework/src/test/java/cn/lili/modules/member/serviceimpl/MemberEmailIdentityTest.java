package cn.lili.modules.member.serviceimpl;

import cn.lili.cache.Cache;
import cn.lili.common.enums.ResultCode;
import cn.lili.common.exception.ServiceException;
import cn.lili.common.properties.RocketmqCustomProperties;
import cn.lili.common.security.AuthUser;
import cn.lili.common.security.context.UserContext;
import cn.lili.common.security.enums.UserEnums;
import cn.lili.common.security.support.LoginFailLimitSupport;
import cn.lili.common.security.token.Token;
import cn.lili.modules.connect.support.ConnectBindingSupport;
import cn.lili.modules.member.entity.dos.Member;
import cn.lili.modules.member.mapper.MemberMapper;
import cn.lili.modules.member.service.MemberGradeService;
import cn.lili.modules.member.support.MemberAccountSupport;
import cn.lili.modules.member.support.MemberConnectSupport;
import cn.lili.modules.member.support.MemberSecuritySupport;
import cn.lili.modules.member.token.MemberTokenGenerate;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 会员邮箱通行标识、自动建号、密码登录、绑定与找回密码单元测试
 */
class MemberEmailIdentityTest {

    private MemberServiceImpl memberService;
    private MemberMapper memberMapper;
    private MemberTokenGenerate memberTokenGenerate;
    private LoginFailLimitSupport loginFailLimitSupport;
    private MemberConnectSupport memberConnectSupport;
    private MemberAccountSupport memberAccountSupport;
    private MemberSecuritySupport memberSecuritySupport;
    private ApplicationEventPublisher eventPublisher;
    private Cache<Object> cache;
    private MockedStatic<UserContext> userContextMock;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new Configuration(), ""), Member.class);
    }

    @BeforeEach
    void setUp() {
        memberService = spy(new MemberServiceImpl());
        memberMapper = mock(MemberMapper.class);
        memberTokenGenerate = mock(MemberTokenGenerate.class);
        loginFailLimitSupport = mock(LoginFailLimitSupport.class);
        memberConnectSupport = mock(MemberConnectSupport.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        cache = mock(Cache.class);
        memberAccountSupport = new MemberAccountSupport(memberMapper, cache, loginFailLimitSupport);
        memberSecuritySupport = new MemberSecuritySupport(cache, loginFailLimitSupport, mock(ConnectBindingSupport.class));

        RocketmqCustomProperties mqProps = new RocketmqCustomProperties();
        mqProps.setMemberTopic("lili_member_topic");

        ReflectionTestUtils.setField(memberService, "baseMapper", memberMapper);
        ReflectionTestUtils.setField(memberService, "memberTokenGenerate", memberTokenGenerate);
        ReflectionTestUtils.setField(memberService, "loginFailLimitSupport", loginFailLimitSupport);
        ReflectionTestUtils.setField(memberService, "memberConnectSupport", memberConnectSupport);
        ReflectionTestUtils.setField(memberService, "memberAccounts", memberAccountSupport);
        ReflectionTestUtils.setField(memberService, "memberSecuritySupport", memberSecuritySupport);
        ReflectionTestUtils.setField(memberService, "applicationEventPublisher", eventPublisher);
        ReflectionTestUtils.setField(memberService, "rocketmqCustomProperties", mqProps);
        ReflectionTestUtils.setField(memberService, "cache", cache);
        ReflectionTestUtils.setField(memberService, "memberGradeService", mock(MemberGradeService.class));

        userContextMock = Mockito.mockStatic(UserContext.class);
    }

    @AfterEach
    void tearDown() {
        if (userContextMock != null) {
            userContextMock.close();
        }
    }

    @Test
    void emailLoginAutoRegistersNewMemberWithNullMobileAndLowercasedEmail() {
        when(memberMapper.selectOne(any(QueryWrapper.class), eq(false))).thenReturn(null);
        when(memberMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        AtomicReference<Member> savedMember = new AtomicReference<>();
        doReturn(true).when(memberService).save(any(Member.class));
        Token expectedToken = new Token();
        expectedToken.setAccessToken("jwt-email-new");
        when(memberTokenGenerate.createToken(any(Member.class), eq(false))).thenAnswer(inv -> {
            savedMember.set(inv.getArgument(0));
            return expectedToken;
        });

        Token token = memberService.emailLogin("  Alice.Roam@QQ.com ");

        assertThat(token.getAccessToken()).isEqualTo("jwt-email-new");
        Member created = savedMember.get();
        assertThat(created).isNotNull();
        assertThat(created.getEmail()).isEqualTo("alice.roam@qq.com");
        assertThat(created.getUsername()).isEqualTo("alice.roam@qq.com");
        assertThat(created.getMobile()).isNull();
        verify(memberService).save(created);
        verify(memberConnectSupport).loginBindUser(created);
    }

    @Test
    void emailLoginLogsInExistingMemberWithoutCreatingDuplicate() {
        Member existing = new Member("user_01", "hash", "13800138000");
        existing.setId("m-101");
        existing.setEmail("bob@qq.com");
        existing.setDisabled(true);
        existing.setDeleteFlag(false);
        when(memberMapper.selectOne(any(QueryWrapper.class), eq(false))).thenReturn(existing);
        when(memberMapper.selectOne(any(QueryWrapper.class))).thenReturn(existing);
        Token expectedToken = new Token();
        expectedToken.setAccessToken("jwt-existing");
        when(memberTokenGenerate.createToken(existing, false)).thenReturn(expectedToken);

        Token token = memberService.emailLogin("BOB@QQ.COM");

        assertThat(token.getAccessToken()).isEqualTo("jwt-existing");
        verify(memberService, never()).save(any());
    }

    @Test
    void usernameLoginSupportsEmailWithPassword() {
        String md5Pass = "e10adc3949ba59abbe56e057f20f883e";
        Member existing = new Member("custom_username", new BCryptPasswordEncoder().encode(md5Pass), null);
        existing.setId("m-102");
        existing.setEmail("login.by.mail@qq.com");
        existing.setDisabled(true);
        doReturn(existing).when(memberService).getOne(any(QueryWrapper.class), eq(false));
        Token expectedToken = new Token();
        expectedToken.setAccessToken("jwt-pwd");
        when(memberTokenGenerate.createToken(existing, false)).thenReturn(expectedToken);

        Token token = memberService.usernameLogin(" Login.By.Mail&#64;QQ.com ", md5Pass);

        assertThat(token.getAccessToken()).isEqualTo("jwt-pwd");
        ArgumentCaptor<QueryWrapper<Member>> wrapperCaptor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(memberService).getOne(wrapperCaptor.capture(), eq(false));
        assertThat(wrapperCaptor.getValue().getCustomSqlSegment()).contains("username", "mobile", "email");
        assertThat(wrapperCaptor.getValue().getParamNameValuePairs().values()).contains("login.by.mail@qq.com");
    }

    @Test
    void bindEmailRejectsEmailAlreadyBoundToAnotherMember() {
        AuthUser authUser = new AuthUser("u1", "m-1", "nick", "face", UserEnums.MEMBER);
        userContextMock.when(UserContext::getCurrentUser).thenReturn(authUser);

        Member me = new Member();
        me.setId("m-1");
        me.setUsername("u1");
        doReturn(me).when(memberService).getById("m-1");

        Member other = new Member();
        other.setId("m-2");
        other.setEmail("taken@qq.com");
        when(memberMapper.selectOne(any(QueryWrapper.class))).thenReturn(other);

        assertThatThrownBy(() -> memberService.bindEmail("Taken@QQ.com"))
                .isInstanceOf(ServiceException.class)
                .extracting(e -> ((ServiceException) e).getResultCode())
                .isEqualTo(ResultCode.USER_EMAIL_REPEATABLE_ERROR);
    }

    @Test
    void bindEmailUpdatesCurrentMemberEmailWhenAvailable() {
        AuthUser authUser = new AuthUser("u1", "m-1", "nick", "face", UserEnums.MEMBER);
        userContextMock.when(UserContext::getCurrentUser).thenReturn(authUser);

        Member me = new Member();
        me.setId("m-1");
        me.setUsername("u1");
        doReturn(me).when(memberService).getById("m-1");
        when(memberMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        doReturn(true).when(memberService).update(any(LambdaUpdateWrapper.class));

        boolean result = memberService.bindEmail("New.Mail@QQ.com");

        assertThat(result).isTrue();
        verify(memberService).update(any(LambdaUpdateWrapper.class));
    }

    @Test
    void bindMobileUpdatesPhoneAndRejectsDuplicateForEmailRegisteredMember() {
        AuthUser authUser = new AuthUser("mail@qq.com", "m-email", "nick", "face", UserEnums.MEMBER);
        userContextMock.when(UserContext::getCurrentUser).thenReturn(authUser);

        Member me = new Member("mail@qq.com", "pwd", null);
        me.setId("m-email");
        me.setEmail("mail@qq.com");
        doReturn(me).when(memberService).getById("m-email");

        Member otherWithPhone = new Member("u2", "pwd", "13900139000");
        otherWithPhone.setId("m-other");
        when(memberMapper.selectOne(any(QueryWrapper.class))).thenReturn(otherWithPhone);

        assertThatThrownBy(() -> memberService.bindMobile("13900139000"))
                .isInstanceOf(ServiceException.class)
                .extracting(e -> ((ServiceException) e).getResultCode())
                .isEqualTo(ResultCode.USER_MOBILE_REPEATABLE_ERROR);

        when(memberMapper.selectOne(any(QueryWrapper.class))).thenReturn(null);
        doReturn(true).when(memberService).update(any(LambdaUpdateWrapper.class));
        assertThat(memberService.bindMobile("13900139001")).isTrue();
    }

    @Test
    void resetByEmailUpdatesPasswordRevokesTokensAndClearsLoginLock() {
        Member member = new Member("u1", "old-hash", null);
        member.setId("m-1");
        member.setEmail("reset@qq.com");
        when(memberMapper.selectOne(any(QueryWrapper.class))).thenReturn(member);
        doReturn(true).when(memberService).update(any(LambdaUpdateWrapper.class));

        boolean ok = memberService.resetByEmail("Reset@QQ.com", "new-md5-password");

        assertThat(ok).isTrue();
        verify(loginFailLimitSupport).clearLoginFail(UserEnums.MEMBER, "u1");
    }

    @Test
    void confusionMemberClearsEmailOnCancellation() {
        Member member = new Member("alice@qq.com", "pwd", "13800000001");
        member.setId("m-1");
        member.setEmail("alice@qq.com");
        doReturn(true).when(memberService).updateById(any(Member.class));

        memberSecuritySupport.confusionMember(memberService, member);

        assertThat(member.getEmail()).isNull();
        assertThat(member.getDisabled()).isFalse();
    }
}
