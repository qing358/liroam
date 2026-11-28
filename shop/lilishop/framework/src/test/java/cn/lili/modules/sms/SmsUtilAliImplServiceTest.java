package cn.lili.modules.sms;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import cn.lili.common.enums.ResultCode;
import cn.lili.common.exception.ServiceException;
import cn.lili.modules.sms.impl.SmsUtilAliImplService;
import cn.lili.modules.sms.plugin.SmsPlugin;
import cn.lili.modules.sms.plugin.SmsPluginFactory;
import cn.lili.cache.Cache;
import cn.lili.modules.system.entity.dos.Setting;
import cn.lili.modules.system.entity.enums.SettingEnum;
import cn.lili.modules.system.service.SettingService;
import cn.lili.modules.verification.entity.enums.VerificationEnums;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 短信验证码与通知短信发送
 */
class SmsUtilAliImplServiceTest {

    private static final String MOBILE = "13812345678";

    private SmsUtilAliImplService service;
    private SmsPluginFactory smsPluginFactory;
    private SmsPlugin smsPlugin;

    /**
     * 初始化当前用例的模拟依赖及测试数据。
     */
    @BeforeEach
    void setUp() {
        service = new SmsUtilAliImplService();
        smsPluginFactory = mock(SmsPluginFactory.class);
        smsPlugin = mock(SmsPlugin.class);
        ReflectionTestUtils.setField(service, "smsPluginFactory", smsPluginFactory);
        when(smsPluginFactory.smsPlugin()).thenReturn(smsPlugin);
    }

    /**
     * 验证通知短信发送委托短信插件处理。
     */
    @Test
    void sendNoticeSmsDelegatesToPlugin() {
        Map<String, String> params = Map.of("order_sn", "SN123");
        service.sendNoticeSms("商城平台", "13800000000", "SMS_001", params);
        verify(smsPlugin).sendSmsCode("商城平台", "13800000000", params, "SMS_001");
    }

    /** 验证登录验证码仅依赖短信配置、发送插件及缓存。 */
    @Test
    void loginCodeUsesSettingsAndCanBeVerifiedWithoutSmsManagementTables() {
        SettingService settings = mock(SettingService.class);
        Cache<Object> cache = mock(Cache.class);
        Setting setting = new Setting();
        setting.setSettingValue("{\"signName\":\"商城平台\",\"loginTemplateCode\":\"SMS_LOGIN\",\"isTestModel\":false}");
        when(settings.get(SettingEnum.SMS_SETTING.name())).thenReturn(setting);
        ReflectionTestUtils.setField(service, "settingService", settings);
        ReflectionTestUtils.setField(service, "cache", cache);

        service.sendSmsCode("13800000000", VerificationEnums.LOGIN, "request-id");

        ArgumentCaptor<Map<String, String>> parameters = ArgumentCaptor.forClass(Map.class);
        verify(smsPlugin).sendSmsCode(eq("商城平台"), eq("13800000000"), parameters.capture(), eq("SMS_LOGIN"));
        String code = parameters.getValue().get("code");
        assertThat(code).isNotBlank();
        ArgumentCaptor<Object> cacheKey = ArgumentCaptor.forClass(Object.class);
        verify(cache).put(cacheKey.capture(), eq(code), eq(300L));
        when(cache.get(cacheKey.getValue())).thenReturn(code);
        assertThat(service.verifyCode("13800000000", VerificationEnums.LOGIN, "request-id", code)).isTrue();
        verify(cache).remove(cacheKey.getValue());
    }

    /** 验证插件发送失败时向调用方抛出，且不写入可校验的验证码。 */
    @Test
    void pluginFailurePropagatesAndCachesNothing() {
        Cache<Object> cache = useSetting(false);
        doThrow(new ServiceException(ResultCode.SMS_SEND_ERROR)).when(smsPlugin)
                .sendSmsCode(anyString(), anyString(), anyMap(), anyString());

        assertThatThrownBy(() -> service.sendSmsCode(MOBILE, VerificationEnums.LOGIN, "request-id"))
                .isInstanceOf(ServiceException.class)
                .extracting(e -> ((ServiceException) e).getResultCode())
                .isEqualTo(ResultCode.SMS_SEND_ERROR);
        verify(cache, never()).put(any(), any(), anyLong());
    }

    /** 验证正式发送的日志只含脱敏手机号，不含验证码。 */
    @Test
    void sendLogMasksMobileAndOmitsCode() {
        useSetting(false);
        List<ILoggingEvent> events = captureLogs(() -> service.sendSmsCode(MOBILE, VerificationEnums.LOGIN, "request-id"));

        ArgumentCaptor<Map<String, String>> parameters = ArgumentCaptor.forClass(Map.class);
        verify(smsPlugin).sendSmsCode(anyString(), eq(MOBILE), parameters.capture(), anyString());
        assertMasked(events, parameters.getValue().get("code"));
    }

    /** 验证测试模式的日志同样只含脱敏手机号，不含固定验证码。 */
    @Test
    void testModelLogMasksMobileAndOmitsCode() {
        useSetting(true);
        List<ILoggingEvent> events = captureLogs(() -> service.sendSmsCode(MOBILE, VerificationEnums.LOGIN, "request-id"));

        verify(smsPlugin, never()).sendSmsCode(anyString(), anyString(), anyMap(), anyString());
        assertMasked(events, "111111");
    }

    private Cache<Object> useSetting(boolean testModel) {
        SettingService settings = mock(SettingService.class);
        Cache<Object> cache = mock(Cache.class);
        Setting setting = new Setting();
        setting.setSettingValue("{\"signName\":\"轻游\",\"loginTemplateCode\":\"SMS_LOGIN\",\"isTestModel\":" + testModel + "}");
        when(settings.get(SettingEnum.SMS_SETTING.name())).thenReturn(setting);
        ReflectionTestUtils.setField(service, "settingService", settings);
        ReflectionTestUtils.setField(service, "cache", cache);
        return cache;
    }

    private static List<ILoggingEvent> captureLogs(Runnable action) {
        Logger logger = (Logger) LoggerFactory.getLogger(SmsUtilAliImplService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            action.run();
        } finally {
            logger.detachAppender(appender);
        }
        return appender.list;
    }

    private static void assertMasked(List<ILoggingEvent> events, String code) {
        assertThat(code).isNotBlank();
        assertThat(events).isNotEmpty().allSatisfy(event -> assertThat(event.getFormattedMessage())
                .doesNotContain(MOBILE)
                .doesNotContain(code));
        assertThat(events).anySatisfy(event -> assertThat(event.getFormattedMessage()).contains("138****5678"));
    }
}
