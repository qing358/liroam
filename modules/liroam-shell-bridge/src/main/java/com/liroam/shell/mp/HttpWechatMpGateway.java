package com.liroam.shell.mp;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.liroam.common.web.UserFacingException;

import cn.lili.cache.Cache;
import cn.lili.cache.CachePrefix;
import cn.lili.common.enums.ClientTypeEnum;
import cn.lili.modules.system.entity.dos.Setting;
import cn.lili.modules.system.entity.dto.connect.WechatConnectSetting;
import cn.lili.modules.system.entity.dto.connect.dto.WechatConnectSettingItem;
import cn.lili.modules.system.entity.enums.SettingEnum;
import cn.lili.modules.system.service.SettingService;

/**
 * 基于 JDK {@link HttpClient} 的微信小程序服务端网关实现。
 *
 * <p>凭据优先级：环境变量 {@code LIROAM_WECHAT_MP_APP_ID}/{@code LIROAM_WECHAT_MP_APP_SECRET}
 * （兼容 {@code LIROAM_DEV_WECHAT_MP_APPID}/{@code LIROAM_DEV_WECHAT_MP_SECRET}）高于
 * {@code li_setting.WECHAT_CONNECT} 中的 {@code WECHAT_MP} 项。任何异常或日志均脱敏，不拼接 {@code appSecret} 或 {@code session_key}。
 */
public class HttpWechatMpGateway implements WechatMpGateway {

    private static final Logger log = LoggerFactory.getLogger(HttpWechatMpGateway.class);

    public static final String DEFAULT_BASE_URL = "https://api.weixin.qq.com";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(8);
    private static final Pattern CN_MOBILE = Pattern.compile("^1\\d{10}$");

    private final SettingService settingService;
    private final Environment env;
    private final Cache<Object> cache;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String baseUrl;

    private record Credentials(String appId, String appSecret) {
    }

    public HttpWechatMpGateway(SettingService settingService, Environment env, Cache<Object> cache,
            HttpClient httpClient, ObjectMapper objectMapper, String baseUrl) {
        this.settingService = Objects.requireNonNull(settingService, "settingService");
        this.env = Objects.requireNonNull(env, "env");
        this.cache = Objects.requireNonNull(cache, "cache");
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper")
                .copy()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        String normalized = (baseUrl == null || baseUrl.isBlank()) ? DEFAULT_BASE_URL : baseUrl.trim();
        this.baseUrl = normalized.endsWith("/") ? normalized.substring(0, normalized.length() - 1) : normalized;
    }

    @Override
    public CodeSession code2Session(String loginCode) {
        String code = trimToNull(loginCode);
        if (code == null) {
            throw new UserFacingException("微信登录凭证不能为空");
        }
        Credentials creds = resolveCredentials();
        URI uri = URI.create(baseUrl + "/sns/jscode2session?appid=" + urlEncode(creds.appId())
                + "&secret=" + urlEncode(creds.appSecret())
                + "&js_code=" + urlEncode(code)
                + "&grant_type=authorization_code");

        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .GET()
                .build();
        JsonNode root = sendJson(req, "微信登录服务连接失败，请稍后重试");
        int errcode = root.path("errcode").asInt(0);
        if (errcode != 0) {
            log.warn("WeChat jscode2session rejected: errcode={}, errmsg={}", errcode, root.path("errmsg").asText(""));
            if (errcode == 40029 || errcode == 40163 || errcode == 40226) {
                throw new UserFacingException("微信登录凭证已失效，请重新打开小程序重试");
            }
            throw new UserFacingException("微信登录失败，请稍后重试");
        }
        // session_key 仅在微信返回体瞬时解析时丢弃，不缓存、不记录日志、不出后端
        String openId = trimToNull(root.path("openid").asText(null));
        if (openId == null) {
            throw new UserFacingException("微信登录未返回有效身份标识");
        }
        String unionId = trimToNull(root.path("unionid").asText(null));
        return new CodeSession(openId, unionId);
    }

    @Override
    public String resolvePhoneNumber(String phoneCode) {
        String code = trimToNull(phoneCode);
        if (code == null) {
            throw new UserFacingException("手机号授权凭证不能为空");
        }
        Credentials creds = resolveCredentials();
        String accessToken = obtainAccessToken(creds, false);
        JsonNode root = postGetPhoneNumber(accessToken, code);
        int errcode = root.path("errcode").asInt(0);
        if (isAccessTokenStale(errcode)) {
            cache.remove(accessTokenCacheKey());
            accessToken = obtainAccessToken(creds, true);
            root = postGetPhoneNumber(accessToken, code);
            errcode = root.path("errcode").asInt(0);
        }
        if (errcode != 0) {
            log.warn("WeChat getuserphonenumber rejected: errcode={}, errmsg={}", errcode,
                    root.path("errmsg").asText(""));
            if (errcode == 40029 || errcode == 40163) {
                throw new UserFacingException("手机号授权已过期，请重新点击授权");
            }
            throw new UserFacingException("获取微信手机号失败，请改用短信验证码登录");
        }

        JsonNode phoneInfo = root.path("phone_info");
        String countryCode = trimToNull(phoneInfo.path("countryCode").asText(null));
        String purePhone = trimToNull(phoneInfo.path("purePhoneNumber").asText(null));
        if (purePhone == null) {
            purePhone = trimToNull(phoneInfo.path("phoneNumber").asText(null));
        }
        if (purePhone != null && purePhone.startsWith("+86")) {
            purePhone = purePhone.substring(3).trim();
        }
        if (purePhone == null || !CN_MOBILE.matcher(purePhone).matches()
                || (countryCode != null && !"86".equals(countryCode))) {
            throw new UserFacingException("暂仅支持 11 位中国大陆手机号登录");
        }
        return purePhone;
    }

    private JsonNode postGetPhoneNumber(String accessToken, String phoneCode) {
        String bodyJson;
        try {
            bodyJson = objectMapper.writeValueAsString(Map.of("code", phoneCode));
        } catch (IOException e) {
            throw new IllegalStateException("序列化手机号授权请求失败", e);
        }
        URI uri = URI.create(baseUrl + "/wxa/business/getuserphonenumber?access_token=" + urlEncode(accessToken));
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json;charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(bodyJson, StandardCharsets.UTF_8))
                .build();
        return sendJson(req, "微信手机号服务连接失败，请稍后重试");
    }

    private String obtainAccessToken(Credentials creds, boolean forceRefresh) {
        String cacheKey = accessTokenCacheKey();
        if (!forceRefresh) {
            String cached = readCachedToken(cacheKey);
            if (cached != null) {
                return cached;
            }
        }
        URI uri = URI.create(baseUrl + "/cgi-bin/token?grant_type=client_credential&appid=" + urlEncode(creds.appId())
                + "&secret=" + urlEncode(creds.appSecret()));
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .GET()
                .build();
        JsonNode root = sendJson(req, "微信凭证服务连接失败，请稍后重试");
        int errcode = root.path("errcode").asInt(0);
        String token = trimToNull(root.path("access_token").asText(null));
        if (errcode != 0 || token == null) {
            log.warn("WeChat cgi-bin/token rejected: errcode={}, errmsg={}", errcode, root.path("errmsg").asText(""));
            throw new UserFacingException("微信服务凭证获取失败，请稍后重试");
        }
        long expiresIn = Math.max(60L, root.path("expires_in").asLong(7200L) - 300L);
        cache.put(cacheKey, token, expiresIn);
        return token;
    }

    private String readCachedToken(String cacheKey) {
        Object val = cache.get(cacheKey);
        if (val instanceof String s && !s.isBlank()) {
            return s.trim();
        }
        String str = cache.getString(cacheKey);
        return trimToNull(str);
    }

    static String accessTokenCacheKey() {
        return CachePrefix.WECHAT_CGI_ACCESS_TOKEN.getPrefix() + ClientTypeEnum.WECHAT_MP.name();
    }

    private static boolean isAccessTokenStale(int errcode) {
        return errcode == 40001 || errcode == 40014 || errcode == 42001;
    }

    private Credentials resolveCredentials() {
        String appId = firstNonBlank(
                env.getProperty("LIROAM_WECHAT_MP_APP_ID"),
                env.getProperty("LIROAM_DEV_WECHAT_MP_APPID"),
                env.getProperty("liroam.wechat.mp.app-id"));
        String appSecret = firstNonBlank(
                env.getProperty("LIROAM_WECHAT_MP_APP_SECRET"),
                env.getProperty("LIROAM_DEV_WECHAT_MP_SECRET"),
                env.getProperty("liroam.wechat.mp.app-secret"));

        if (appId == null || appSecret == null) {
            Setting setting = settingService.get(SettingEnum.WECHAT_CONNECT.name());
            if (setting != null && trimToNull(setting.getSettingValue()) != null) {
                try {
                    WechatConnectSetting cfg = objectMapper.readValue(setting.getSettingValue(),
                            WechatConnectSetting.class);
                    List<WechatConnectSettingItem> items = cfg == null ? null : cfg.getWechatConnectSettingItems();
                    if (items != null) {
                        for (WechatConnectSettingItem item : items) {
                            if (item != null && ClientTypeEnum.WECHAT_MP.name().equals(item.getClientType())) {
                                if (appId == null) {
                                    appId = trimToNull(item.getAppId());
                                }
                                if (appSecret == null) {
                                    appSecret = trimToNull(item.getAppSecret());
                                }
                                break;
                            }
                        }
                    }
                } catch (IOException e) {
                    log.warn("Failed to parse WECHAT_CONNECT setting JSON");
                }
            }
        }
        if (appId == null || appSecret == null) {
            throw new UserFacingException("微信小程序登录暂未配置");
        }
        return new Credentials(appId, appSecret);
    }

    private JsonNode sendJson(HttpRequest request, String fallbackErrorMessage) {
        try {
            HttpResponse<String> resp = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                log.warn("WeChat HTTP non-2xx status={}", resp.statusCode());
                throw new UserFacingException(fallbackErrorMessage);
            }
            return objectMapper.readTree(resp.body());
        } catch (UserFacingException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UserFacingException(fallbackErrorMessage);
        } catch (IOException e) {
            // 严禁把包含 query 参数（含 secret）的底层 URI 拼入日志或客户端消息
            log.warn("WeChat HTTP call failed: {}", e.getClass().getSimpleName());
            throw new UserFacingException(fallbackErrorMessage);
        }
    }

    private static String urlEncode(String val) {
        return URLEncoder.encode(val, StandardCharsets.UTF_8);
    }

    private static String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            String trimmed = trimToNull(c);
            if (trimmed != null) {
                return trimmed;
            }
        }
        return null;
    }

    private static String trimToNull(String val) {
        if (val == null) {
            return null;
        }
        String t = val.trim();
        return t.isEmpty() ? null : t;
    }
}
