package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityJourneyMigrationContractTest {

    @Test
    void migrationKeepsScopeApprovalExecutionAndAssessmentImmutable() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V368__Create_openapi_rbac_security_journey.sql"
        ));

        assertTrue(sql.contains("agent_workspace_security_journey_states"));
        assertTrue(sql.contains("tenant_id"));
        assertTrue(sql.contains("project_id"));
        assertTrue(sql.contains("workspace_id"));
        assertTrue(sql.contains("DANGEROUS_ACTIONS_APPROVED"));
        assertTrue(sql.contains("DANGEROUS_ACTIONS_REJECTED"));
        assertTrue(sql.contains("dangerous_scenario_count = 0 OR environment_class = 'SANDBOX'"));
        assertTrue(sql.contains("append_workspace_security_journey_state"));
        assertTrue(sql.contains("reject_workspace_security_journey_mutation"));
        assertTrue(sql.contains("pg_advisory_xact_lock"));
        assertTrue(sql.contains("document_hash = encode(digest"));
        assertFalse(sql.toLowerCase().contains("synthetic success"));
    }

    @Test
    void operationalMigrationReservesExternalAttemptBeforeEffectAndGuardsReplay() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V392__Operationalize_j5_security_execution.sql"
        ));

        assertTrue(sql.contains("agent_workspace_security_execution_attempts"));
        assertTrue(sql.contains("reserve_workspace_security_execution_attempt"));
        assertTrue(sql.contains("record_workspace_security_execution_handle"));
        assertTrue(sql.contains("record_workspace_security_execution_official"));
        assertTrue(sql.contains("J5 security execution idempotency conflict"));
        assertTrue(sql.contains("J5 official result replay mismatch"));
        assertTrue(sql.contains("guard_workspace_security_execution_attempt_transition"));
        assertTrue(sql.contains("J5 security execution attempts cannot be deleted"));
        assertTrue(sql.contains("REVOKE ALL ON FUNCTION"));
        assertFalse(sql.toLowerCase().contains("on conflict")
            && sql.toLowerCase().contains("do update"));
    }
}
