package com.svedentsov.qa.shared.security;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Low-cardinality counters for security boundaries. Usernames, addresses, URLs, payloads and
 * delivery identifiers are deliberately excluded from tags.
 */
@Component
public final class SecurityBoundaryMetrics {

    private final MeterRegistry registry;

    public SecurityBoundaryMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void outboundRejected(String reason) {
        registry.counter(
                "security.outbound.rejections",
                "reason", bounded(reason)
        ).increment();
    }

    public void webhookRejected(String provider, String reason) {
        registry.counter(
                "security.webhook.rejections",
                "provider", bounded(provider),
                "reason", bounded(reason)
        ).increment();
    }

    private String bounded(String value) {
        if (value == null || value.isBlank()) {
            return "unknown";
        }
        String normalized = value.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_-]+", "_");
        return normalized.length() <= 48 ? normalized : normalized.substring(0, 48);
    }
}
