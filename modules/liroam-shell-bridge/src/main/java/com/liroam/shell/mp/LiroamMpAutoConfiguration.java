package com.liroam.shell.mp;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.liroam.common.setting.Settings;
import com.liroam.common.web.WebSurface;
import com.liroam.payment.PaymentChannelStore;
import com.liroam.shell.config.LiroamShellBridgeAutoConfiguration;

import cn.lili.cache.Cache;
import cn.lili.modules.distribution.service.DistributionCustomerRelationService;
import cn.lili.modules.member.service.MemberService;
import cn.lili.modules.member.token.MemberTokenGenerate;
import cn.lili.modules.sms.SmsUtil;
import cn.lili.modules.system.service.SettingService;

/**
 * 微信小程序薄适配自动配置：独立于 {@link LiroamShellBridgeAutoConfiguration}，仅在 buyer Servlet Web 进程激活。
 */
@AutoConfiguration(after = LiroamShellBridgeAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = WebSurface.PROPERTY, havingValue = WebSurface.BUYER)
public class LiroamMpAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(WechatMpGateway.class)
    @SuppressWarnings("unchecked")
    WechatMpGateway liroamWechatMpGateway(SettingService settingService, Environment env, Cache<?> cache,
            ObjectProvider<ObjectMapper> objectMapper) {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        ObjectMapper mapper = objectMapper.getIfAvailable(ObjectMapper::new);
        String baseUrl = env.getProperty("liroam.wechat.mp.api-base-url", HttpWechatMpGateway.DEFAULT_BASE_URL);
        return new HttpWechatMpGateway(settingService, env, (Cache<Object>) cache, client, mapper, baseUrl);
    }

    @Bean
    @SuppressWarnings("unchecked")
    MpAuthService liroamMpAuthService(WechatMpGateway gateway, MemberService memberService,
            MemberTokenGenerate memberTokenGenerate, SmsUtil smsUtil,
            ObjectProvider<DistributionCustomerRelationService> distributionRelationService, Cache<?> cache,
            JdbcClient liroamJdbcClient, PlatformTransactionManager transactionManager,
            ObjectProvider<ObjectMapper> objectMapper, Environment env) {
        Duration ttl = env.getProperty("liroam.wechat.mp.ticket-ttl", Duration.class, MpAuthService.DEFAULT_TICKET_TTL);
        return new MpAuthService(gateway, memberService, memberTokenGenerate, smsUtil,
                distributionRelationService.getIfAvailable(), (Cache<Object>) cache, liroamJdbcClient,
                new TransactionTemplate(transactionManager), objectMapper.getIfAvailable(ObjectMapper::new), ttl);
    }

    @Bean
    MpPublicConfigService liroamMpPublicConfigService(Settings liroamSettings, Environment env,
            JdbcClient liroamJdbcClient, ObjectProvider<PaymentChannelStore> channelStore) {
        return new MpPublicConfigService(liroamSettings, env, liroamJdbcClient, channelStore.getIfAvailable());
    }

    @Bean
    MpProfileService liroamMpProfileService(MemberService memberService, ObjectProvider<ObjectMapper> objectMapper,
            Environment env) {
        return new MpProfileService(memberService, objectMapper.getIfAvailable(ObjectMapper::new), env);
    }

    @Bean
    FilterRegistrationBean<MpProfileRawBodyFilter> liroamMpProfileRawBodyFilterRegistration() {
        FilterRegistrationBean<MpProfileRawBodyFilter> registration = new FilterRegistrationBean<>(
                new MpProfileRawBodyFilter());
        registration.setUrlPatterns(List.of(MpProfileRawBodyFilter.PROFILE_PATH));
        // 排在 Spring Security (-100) 之后、XssFilter (LOWEST_PRECEDENCE) 之前
        registration.setOrder(0);
        return registration;
    }

    @Bean
    MpBuyerController liroamMpBuyerController(MpAuthService liroamMpAuthService,
            MpPublicConfigService liroamMpPublicConfigService,
            MpProfileService liroamMpProfileService) {
        return new MpBuyerController(liroamMpAuthService, liroamMpPublicConfigService, liroamMpProfileService);
    }
}
