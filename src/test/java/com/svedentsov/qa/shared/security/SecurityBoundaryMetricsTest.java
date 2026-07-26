package com.svedentsov.qa.shared.security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityBoundaryMetricsTest {

    @Test
    void exposesOnlyBoundedLowCardinalitySecurityTags() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        SecurityBoundaryMetrics metrics = new SecurityBoundaryMetrics(registry);

        metrics.outboundRejected("destination host is not allowlisted");
        metrics.webhookRejected("Jira", "replay");

        assertThat(registry.counter(
                "security.outbound.rejections",
                "reason", "destination_host_is_not_allowlisted"
        ).count()).isEqualTo(1);
        assertThat(registry.counter(
                "security.webhook.rejections",
                "provider", "jira",
                "reason", "replay"
        ).count()).isEqualTo(1);
    }
}
