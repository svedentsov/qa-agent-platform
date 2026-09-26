package com.svedentsov.qa.pushquality.configuration;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;

/**
 * Composition entry for the Push Quality bounded context.
 *
 * <p>The host application imports this entry explicitly. Platform adapters
 * are supplied by {@code PushQualityPlatformAdaptersConfiguration} so this
 * scan stays inside the module.</p>
 */
@Configuration(proxyBeanMethods = false)
@ComponentScan(
    basePackages = "com.svedentsov.qa.pushquality",
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.REGEX,
        pattern = "com\\.svedentsov\\.qa\\.pushquality\\.integration\\.platform\\..*"
    )
)
public class PushQualityModuleConfiguration {
}
