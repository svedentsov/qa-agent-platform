package com.svedentsov.qa.audit.application;

import java.time.Duration;

public record AuditRetentionDryRunRequest(
        String retentionClass,
        int hardMax,
        String operatorId,
        Duration manifestTtl
) {
}
