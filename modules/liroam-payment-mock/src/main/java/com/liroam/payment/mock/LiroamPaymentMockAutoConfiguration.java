package com.liroam.payment.mock;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;

import com.liroam.common.safety.Simulated;
import com.liroam.payment.config.LiroamPaymentAutoConfiguration;

import tools.jackson.databind.json.JsonMapper;

@AutoConfiguration(before = LiroamPaymentAutoConfiguration.class)
@Profile({"dev", "test"})
@Simulated
public class LiroamPaymentMockAutoConfiguration {

    @Bean
    @Simulated
    public MockPaymentChannelAdapter mockPaymentChannelAdapter(JsonMapper jsonMapper) {
        return new MockPaymentChannelAdapter(jsonMapper);
    }
}
