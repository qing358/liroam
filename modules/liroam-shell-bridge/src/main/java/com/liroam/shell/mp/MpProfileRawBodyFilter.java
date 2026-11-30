package com.liroam.shell.mp;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 在壳 {@code XssFilter} 之前按需读取 {@code PUT /buyer/liroam/mp/profile} 的原始请求体字节流（上限 512KB），
 * 存入非 {@code String} 请求属性，避免 {@code XssHttpServletRequestWrapper} 将 Base64 中的 {@code +} / {@code =}
 * 实体化为 {@code &#43;} / {@code &#61;} 破坏头像解码或超出原 {@code Content-Length}。
 *
 * <p>本过滤器排在 Spring Security 过滤链之后，未携带有效买家令牌的请求会先被鉴权层拦截。
 */
public final class MpProfileRawBodyFilter implements Filter {

    public static final String PROFILE_PATH = "/buyer/liroam/mp/profile";
    public static final String RAW_BODY_ATTR = MpProfileRawBodyFilter.class.getName() + ".RAW_BODY";
    public static final int MAX_RAW_BODY_BYTES = 512 * 1024;

    public record RawBody(byte[] bytes, boolean overflow) {
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (request instanceof HttpServletRequest httpRequest
                && "PUT".equalsIgnoreCase(httpRequest.getMethod())
                && isProfilePath(httpRequest)
                && httpRequest.getAttribute(RAW_BODY_ATTR) == null) {
            httpRequest.setAttribute(RAW_BODY_ATTR, readBounded(httpRequest.getInputStream()));
        }
        chain.doFilter(request, response);
    }

    public static RawBody extractOrRead(HttpServletRequest request) throws IOException {
        Object cached = request.getAttribute(RAW_BODY_ATTR);
        if (cached instanceof RawBody rawBody) {
            return rawBody;
        }
        return readBounded(request.getInputStream());
    }

    static RawBody readBounded(InputStream in) throws IOException {
        if (in == null) {
            return new RawBody(new byte[0], false);
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(4096);
        byte[] chunk = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(chunk)) != -1) {
            int remaining = MAX_RAW_BODY_BYTES - total;
            if (n > remaining) {
                if (remaining > 0) {
                    buffer.write(chunk, 0, remaining);
                }
                return new RawBody(buffer.toByteArray(), true);
            }
            buffer.write(chunk, 0, n);
            total += n;
        }
        return new RawBody(buffer.toByteArray(), false);
    }

    private static boolean isProfilePath(HttpServletRequest request) {
        String contextPath = request.getContextPath();
        String uri = request.getRequestURI();
        if (uri == null) {
            return false;
        }
        String path = (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath))
                ? uri.substring(contextPath.length())
                : uri;
        return PROFILE_PATH.equals(path);
    }
}
