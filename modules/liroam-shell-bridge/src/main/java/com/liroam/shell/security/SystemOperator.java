package com.liroam.shell.security;

import java.util.List;
import java.util.function.Supplier;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import cn.lili.common.security.AuthUser;
import cn.lili.common.security.enums.UserEnums;

/**
 * worker 线程调壳服务时的操作人：壳的写服务经 {@code UserContext}/{@code OperationalJudgment} 取当前用户，
 * 后台线程没有登录态，这里临时放一个系统管理员身份，结束即恢复原上下文。
 */
public final class SystemOperator {

    public static final String USERNAME = "liroam-system";

    static final String NICK_NAME = "轻游系统";

    private SystemOperator() {
    }

    public static <T> T call(Supplier<T> action) {
        return callAs(new AuthUser(USERNAME, "0", NICK_NAME, null, UserEnums.MANAGER), action);
    }

    /** 以给定壳身份执行，结束即恢复原上下文（请求线程里也会盖过请求头里的登录态）。 */
    static <T> T callAs(AuthUser user, Supplier<T> action) {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        var token = new UsernamePasswordAuthenticationToken(user.getUsername(), null, List.of());
        token.setDetails(user);
        context.setAuthentication(token);
        SecurityContextHolder.setContext(context);
        try {
            return action.get();
        } finally {
            if (previous.getAuthentication() == null) {
                SecurityContextHolder.clearContext();
            } else {
                SecurityContextHolder.setContext(previous);
            }
        }
    }
}
