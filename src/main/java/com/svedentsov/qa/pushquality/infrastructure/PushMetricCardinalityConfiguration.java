package com.svedentsov.qa.pushquality.infrastructure;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class PushMetricCardinalityConfiguration {

    @Bean
    PushMetricCardinalityGuard pushMetricCardinalityGuard() {
        return new PushMetricCardinalityGuard();
    }
}
