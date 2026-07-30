package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticCachePort;
import com.svedentsov.qa.pushquality.application.PushSemanticCacheService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;

/**
 * Process-local semantic cache. A restart deliberately degrades to a miss.
 */
@Configuration(proxyBeanMethods = false)
public class PushSemanticCacheConfiguration {

    @Bean(destroyMethod = "close")
    BoundedInMemoryPushSemanticCache pushSemanticCache(
            @Value("${app.pushquality.semantic-cache."
                    + "maximum-entries-per-project}") int entriesPerProject,
            @Value("${app.pushquality.semantic-cache."
                    + "maximum-projects}") int projects,
            @Value("${app.pushquality.semantic-cache."
                    + "cleanup-interval}") Duration cleanupInterval
    ) {
        return new BoundedInMemoryPushSemanticCache(
                entriesPerProject,
                projects,
                cleanupInterval,
                Clock.systemUTC()
        );
    }

    @Bean
    PushSemanticCacheService pushSemanticCacheService(
            PushSemanticCachePort cache
    ) {
        return new PushSemanticCacheService(
                cache,
                Clock.systemUTC()
        );
    }
}
