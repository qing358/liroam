package com.liroam.ops.mock;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;

import com.liroam.common.safety.Simulated;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.WebSurface;
import com.liroam.ops.config.LiroamOpsAutoConfiguration;
import com.liroam.ops.notify.ExpiryReminders;

/** 只在 dev/test profile 装配；生产 profile 若误开，{@link Simulated} 闸让启动失败。 */
@AutoConfiguration(after = LiroamOpsAutoConfiguration.class)
@Profile({"dev", "test"})
@ConditionalOnBean(ExpiryReminders.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = WebSurface.PROPERTY, havingValue = WebSurface.MANAGER)
public class MockOpsAutoConfiguration {

    @Bean
    @Simulated
    MockOpsController liroamMockOpsController(CurrentActor actor, ExpiryReminders liroamExpiryReminders) {
        return new MockOpsController(actor, liroamExpiryReminders);
    }
}
