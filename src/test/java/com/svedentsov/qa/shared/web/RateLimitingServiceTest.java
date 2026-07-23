package com.svedentsov.qa.shared.web;

import com.svedentsov.qa.shared.config.properties.RateLimitingProperties;
import io.github.bucket4j.Bucket;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitingServiceTest {

    @Test
    void isolatesBucketsByAuthenticatedSubjectForTheSameEndpoint() {
        RateLimitingService service = service(1, 100);

        Bucket alice = service.resolveBucket("/api/v1/agent/ask-stream", "user:alice-id");
        Bucket bob = service.resolveBucket("/api/v1/agent/ask-stream", "user:bob-id");

        assertThat(alice.tryConsume(1)).isTrue();
        assertThat(alice.tryConsume(1)).isFalse();
        assertThat(bob.tryConsume(1)).isTrue();
        assertThat(service.cachedBucketCount()).isEqualTo(2);
    }

    @Test
    void boundsPrincipalBucketCache() {
        RateLimitingService service = service(10, 100);

        for (int index = 0; index < 150; index++) {
            service.resolveBucket("/api/v1/agent/ask-stream", "user:" + index);
        }

        assertThat(service.cachedBucketCount()).isLessThanOrEqualTo(100);
    }

    private RateLimitingService service(long capacity, int maxBuckets) {
        RateLimitingProperties.Limit limit = new RateLimitingProperties.Limit();
        limit.setEndpoint("/api/v1/agent/ask-stream");
        limit.setCapacity(capacity);
        limit.setRefillPeriodMinutes(1);

        RateLimitingProperties properties = new RateLimitingProperties();
        properties.setEnabled(true);
        properties.setMaxBuckets(maxBuckets);
        properties.setLimits(List.of(limit));
        return new RateLimitingService(properties);
    }
}
