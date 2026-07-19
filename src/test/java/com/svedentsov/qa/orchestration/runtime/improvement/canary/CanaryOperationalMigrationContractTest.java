package com.svedentsov.qa.orchestration.runtime.improvement.canary;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class CanaryOperationalMigrationContractTest {

    @Test
    void migrationKeepsAuthorityAndCallEvidenceAppendOnlyAndScopeBound() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/V377__Make_reviewed_canary_operational.sql"));
        assertTrue(sql.contains("agent_improvement_canary_authority_receipts"));
        assertTrue(sql.contains("agent_improvement_canary_route_outcomes"));
        assertTrue(sql.contains("append_agent_improvement_canary_authority_receipt"));
        assertTrue(sql.contains("append_agent_improvement_canary_route_outcome"));
        assertTrue(sql.contains("Operational canary evidence is append-only"));
        assertTrue(sql.contains("authority_role"));
        assertTrue(sql.contains("tenant_id"));
        assertTrue(sql.contains("project_id"));
        assertTrue(sql.contains("AND exposure.decision = 'ADMITTED'"));
    }
}
