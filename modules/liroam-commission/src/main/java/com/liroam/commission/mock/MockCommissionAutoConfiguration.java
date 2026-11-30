package com.liroam.commission.mock;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;

import com.liroam.commission.CommissionAccruals;
import com.liroam.commission.CommissionLedger;
import com.liroam.commission.config.LiroamCommissionAutoConfiguration;
import com.liroam.common.safety.Simulated;
import com.liroam.common.web.CurrentActor;
import com.liroam.common.web.WebSurface;

/** 只在 dev/test profile 装配；生产 profile 若误开，{@link Simulated} 闸让启动失败。 */
@AutoConfiguration(after = LiroamCommissionAutoConfiguration.class)
@Profile({"dev", "test"})
@ConditionalOnBean({CommissionAccruals.class, CommissionLedger.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = WebSurface.PROPERTY, havingValue = WebSurface.MANAGER)
public class MockCommissionAutoConfiguration {

    @Bean
    @Simulated
    MockCommissionController liroamMockCommissionController(CurrentActor actor, CommissionAccruals liroamCommissionAccruals,
            CommissionLedger liroamCommissionLedger) {
        return new MockCommissionController(actor, liroamCommissionAccruals, liroamCommissionLedger);
    }
}
