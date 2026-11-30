package com.liroam.shell.mp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.liroam.common.web.UserFacingException;
import com.liroam.shell.mp.WechatMpGateway.CodeSession;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import cn.lili.cache.Cache;
import cn.lili.modules.system.entity.dos.Setting;
import cn.lili.modules.system.entity.enums.SettingEnum;
import cn.lili.modules.system.service.SettingService;

/**
 * 微信服务端网关 HTTP 契约测试：jscode2session、access_token 缓存命中、token 失效（40001）清缓存自动重试、环境变量覆盖与错误脱敏。
 */
class HttpWechatMpGatewayTest {

    private HttpServer server;
    private String baseUrl;
    private SettingService settingService;
    private MockEnvironment env;
    private Map<String, Object> redisStore;
    @SuppressWarnings("unchecked")
    private Cache<Object> cache = mock(Cache.class);

    private final AtomicInteger tokenCalls = new AtomicInteger();
    private final AtomicInteger phoneCalls = new AtomicInteger();
    private volatile String lastQuery = "";

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        settingService = mock(SettingService.class);
        env = new MockEnvironment();
        redisStore = new ConcurrentHashMap<>();

        when(cache.getString(anyString())).thenAnswer(inv -> {
            Object v = redisStore.get(inv.getArgument(0));
            return v == null ? null : v.toString();
        });
        when(cache.get(anyString())).thenAnswer(inv -> redisStore.get(inv.getArgument(0)));
        doAnswer(inv -> {
            redisStore.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(cache).put(anyString(), org.mockito.ArgumentMatchers.any(), anyLong());
        doAnswer(inv -> {
            redisStore.remove(inv.getArgument(0));
            return null;
        }).when(cache).remove(anyString());

        Setting setting = new Setting();
        setting.setId(SettingEnum.WECHAT_CONNECT.name());
        setting.setSettingValue("""
                {"wechatConnectSettingItems":[
                  {"clientType":"H5","appId":"wx_fake_h5","appSecret":"sec_fake_h5"},
                  {"clientType":"WECHAT_MP","appId":"wx_fake_mp_setting","appSecret":"sec_fake_mp_setting"}
                ]}
                """);
        when(settingService.get(SettingEnum.WECHAT_CONNECT.name())).thenReturn(setting);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private HttpWechatMpGateway gateway() {
        return new HttpWechatMpGateway(settingService, env, cache, HttpClient.newHttpClient(), new ObjectMapper(), baseUrl);
    }

    private static void respondJson(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json;charset=UTF-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    @Test
    void code2SessionReadsWechatConnectSettingAndStripsSessionKey() {
        server.createContext("/sns/jscode2session", ex -> {
            lastQuery = ex.getRequestURI().getRawQuery();
            respondJson(ex, 200, """
                    {"openid":"oid_1001","session_key":"sk_must_not_leak","unionid":"uid_2001"}
                    """);
        });
        server.start();

        CodeSession session = gateway().code2Session("wx_code_abc");

        assertThat(session.openId()).isEqualTo("oid_1001");
        assertThat(session.unionId()).isEqualTo("uid_2001");
        assertThat(session.toString()).doesNotContain("sk_must_not_leak");
        assertThat(lastQuery).contains("appid=wx_fake_mp_setting")
                .contains("secret=sec_fake_mp_setting")
                .contains("js_code=wx_code_abc")
                .contains("grant_type=authorization_code");
    }

    @Test
    void envVariablesOverrideSettingServiceCredentials() {
        env.setProperty("LIROAM_WECHAT_MP_APP_ID", "wx_env_override");
        env.setProperty("LIROAM_WECHAT_MP_APP_SECRET", "sec_env_override");
        server.createContext("/sns/jscode2session", ex -> {
            lastQuery = ex.getRequestURI().getRawQuery();
            respondJson(ex, 200, """
                    {"openid":"oid_env","session_key":"sk_1"}
                    """);
        });
        server.start();

        CodeSession session = gateway().code2Session("code_env");

        assertThat(session.openId()).isEqualTo("oid_env");
        assertThat(session.unionId()).isNull();
        assertThat(lastQuery).contains("appid=wx_env_override").contains("secret=sec_env_override");
    }

    @Test
    void code2SessionRejectsWechatErrorWithoutLeakingSecret() {
        server.createContext("/sns/jscode2session", ex -> respondJson(ex, 200, """
                {"errcode":40029,"errmsg":"invalid code"}
                """));
        server.start();

        assertThatThrownBy(() -> gateway().code2Session("bad_code"))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("微信登录")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("sec_fake_mp_setting"));
    }

    @Test
    void resolvePhoneNumberCachesAccessTokenAndRetriesOnceWhenTokenExpired() {
        server.createContext("/cgi-bin/token", ex -> {
            int n = tokenCalls.incrementAndGet();
            respondJson(ex, 200, """
                    {"access_token":"atk_%d","expires_in":7200}
                    """.formatted(n));
        });
        server.createContext("/wxa/business/getuserphonenumber", ex -> {
            int call = phoneCalls.incrementAndGet();
            String q = ex.getRequestURI().getRawQuery();
            String reqBody = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(reqBody).contains("\"code\"");
            if (q.contains("access_token=atk_stale")) {
                respondJson(ex, 200, """
                        {"errcode":40001,"errmsg":"invalid credential, access_token is invalid or not latest"}
                        """);
                return;
            }
            respondJson(ex, 200, """
                    {"errcode":0,"errmsg":"ok","phone_info":{"phoneNumber":"+86 13800138000","purePhoneNumber":"13800138000","countryCode":"86"}}
                    """);
            assertThat(call).isGreaterThanOrEqualTo(1);
        });
        server.start();

        HttpWechatMpGateway gw = gateway();
        // 首次调用拉取 atk_1 并写入缓存，第二次调用直接命中缓存不再请求 /cgi-bin/token
        assertThat(gw.resolvePhoneNumber("pcode_1")).isEqualTo("13800138000");
        assertThat(gw.resolvePhoneNumber("pcode_2")).isEqualTo("13800138000");
        assertThat(tokenCalls.get()).isEqualTo(1);

        // 模拟缓存中的 token 在微信侧提前失效（40001），网关自动清除旧缓存、刷新新 token 并重试成功
        redisStore.replaceAll((k, v) -> "atk_stale");
        assertThat(gw.resolvePhoneNumber("pcode_3")).isEqualTo("13800138000");
        assertThat(tokenCalls.get()).isEqualTo(2);
    }

    @Test
    void missingWechatMpConfigFailsCleanly() {
        when(settingService.get(SettingEnum.WECHAT_CONNECT.name())).thenReturn(null);
        assertThatThrownBy(() -> gateway().code2Session("c1"))
                .isInstanceOf(UserFacingException.class)
                .hasMessageContaining("未配置");
    }
}
