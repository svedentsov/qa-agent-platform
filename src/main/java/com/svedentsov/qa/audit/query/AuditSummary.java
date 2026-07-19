package com.svedentsov.qa.audit.query;

public record AuditSummary(
        long total,
        long denied,
        long failures,
        long critical,
        long agentTerminalFailures,
        long sourceLagSeconds
) {
}
