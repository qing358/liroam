package com.liroam.ops.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import com.liroam.common.web.ApiResult;
import com.liroam.ops.feature.ShellFeatures;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * buyer-api 上已关功能的接口（{@code BUYER_API} 绑定）在进控制器前拒绝：HTTP 200 + 壳返回包，{@code code=91001}（计划 K1），
 * 与壳业务错误同形，三端拦截器照常弹提示。排在壳安全过滤器之后，未登录调用仍先得到壳的登录提示。
 */
public class BuyerFeatureGate extends OncePerRequestFilter {

    private final ShellFeatures features;

    public BuyerFeatureGate(ShellFeatures features) {
        this.features = features;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!features.blocksBuyerApi(path)) {
            chain.doFilter(request, response);
            return;
        }
        ApiResult<Void> body = ApiResult.featureDisabled();
        response.setStatus(HttpServletResponse.SC_OK);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"success\":false,\"message\":\"" + body.message() + "\",\"code\":" + body.code() + ",\"timestamp\":"
                + body.timestamp() + ",\"result\":null}");
    }
}
