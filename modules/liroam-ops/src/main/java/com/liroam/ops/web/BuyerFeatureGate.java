package com.liroam.ops.web;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import com.liroam.common.web.ApiResult;
import com.liroam.ops.feature.ShellFeatures;
import com.liroam.ops.feature.ShellFeatures.BuyerRequest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * buyer-api 上已关功能的接口在进控制器前拒绝：HTTP 200 + 壳返回包，{@code code=91001}（计划 K1），与壳业务错误同形，三端拦截器照常弹提示。
 * 是否拦只由 {@link ShellFeatures#blocksBuyer} 判；这里只从请求里取出路径、壳购物车类型（参数 {@code cartType} / {@code way}，
 * 下单接口取 JSON 体的 {@code way}，体缓存后原样交给控制器）与加购的 {@code skuId}。排在壳安全过滤器之后，未登录调用仍先得到壳的登录提示。
 */
public class BuyerFeatureGate extends OncePerRequestFilter {

    private static final String CREATE_TRADE = ShellFeatures.CART_PATH + "/create/trade";
    private static final Pattern BODY_WAY = Pattern.compile("\"way\"\\s*:\\s*\"([A-Za-z_]+)\"");

    private final ShellFeatures features;

    public BuyerFeatureGate(ShellFeatures features) {
        this.features = features;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        HttpServletRequest forward = request;
        String cartType = request.getParameter("cartType") != null ? request.getParameter("cartType") : request.getParameter("way");
        if (cartType == null && path.equals(CREATE_TRADE)) {
            CachedBody cached = new CachedBody(request);
            forward = cached;
            Matcher way = BODY_WAY.matcher(new String(cached.body, StandardCharsets.UTF_8));
            cartType = way.find() ? way.group(1) : null;
        }
        if (!features.blocksBuyer(new BuyerRequest(path, cartType, request.getParameter("skuId")))) {
            chain.doFilter(forward, response);
            return;
        }
        ApiResult<Void> body = ApiResult.featureDisabled();
        response.setStatus(HttpServletResponse.SC_OK);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"success\":false,\"message\":\"" + body.message() + "\",\"code\":" + body.code() + ",\"timestamp\":"
                + body.timestamp() + ",\"result\":null}");
    }

    private static final class CachedBody extends HttpServletRequestWrapper {

        private final byte[] body;

        CachedBody(HttpServletRequest request) throws IOException {
            super(request);
            this.body = request.getInputStream().readAllBytes();
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {

                @Override
                public int read() {
                    return in.read();
                }

                @Override
                public int read(byte[] b, int off, int len) {
                    return in.read(b, off, len);
                }

                @Override
                public boolean isFinished() {
                    return in.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException();
                }
            };
        }

        @Override
        public java.io.BufferedReader getReader() {
            return new java.io.BufferedReader(new java.io.InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
