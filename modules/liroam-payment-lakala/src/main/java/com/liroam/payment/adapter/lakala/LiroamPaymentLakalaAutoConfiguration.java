package com.liroam.payment.adapter.lakala;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import com.liroam.payment.config.LiroamPaymentAutoConfiguration;

import tools.jackson.databind.json.JsonMapper;

@AutoConfiguration(before = LiroamPaymentAutoConfiguration.class)
@EnableConfigurationProperties(LakalaProperties.class)
public class LiroamPaymentLakalaAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public LakalaDefaultConfigProvider lakalaDefaultConfigProvider(LakalaProperties properties) {
        return new LakalaDefaultConfigProvider(properties);
    }

    @Bean
    @ConditionalOnMissingBean
    public LakalaPaymentChannelAdapter lakalaPaymentChannelAdapter(JsonMapper jsonMapper) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
        return new LakalaPaymentChannelAdapter(jsonMapper, httpClient, Clock.systemUTC());
    }
}
