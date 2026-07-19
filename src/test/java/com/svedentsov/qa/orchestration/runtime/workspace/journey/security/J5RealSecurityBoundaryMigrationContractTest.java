package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class J5RealSecurityBoundaryMigrationContractTest {

    @Test
    void v401AddsImmutableLaunchApprovalAndExactReplayBoundaries() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V401__Operationalize_j5_real_security_boundary.sql"));

        assertTrue(sql.contains("agent_workspace_j5_security_launch_manifests"));
        assertTrue(sql.contains("register_workspace_j5_security_launch_manifest"));
        assertTrue(sql.contains("snapshot_record.snapshot_json::JSONB <> p_manifest_json::JSONB -> 'snapshot'"));
        assertTrue(sql.contains("agent_workspace_j5_dangerous_approval_pauses"));
        assertTrue(sql.contains("agent_workspace_j5_dangerous_approval_decisions"));
        assertTrue(sql.contains("agent_workspace_j5_dangerous_approval_resume_events"));
        assertTrue(sql.contains("pause_record.requested_by = BTRIM(p_decided_by)"));
        assertTrue(sql.contains("status = 'QUEUED'"));
        assertTrue(sql.contains("status = 'WAITING_APPROVAL'"));
        assertTrue(sql.contains("reject_workspace_j5_security_boundary_mutation"));
        assertTrue(sql.contains("REVOKE ALL ON FUNCTION"));
        assertTrue(sql.contains("SET search_path = public, pg_temp"));
        assertFalse(sql.toLowerCase().contains("synthetic success"));
        assertFalse(sql.contains("trusted := TRUE"));
    }

    @Test
    void finalGuardPreservesJ1J2J3J4J5AndJ7() throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/V401__Operationalize_j5_real_security_boundary.sql"));
        assertTrue(sql.contains("app.j1_approval_transition_task"));
        assertTrue(sql.contains("app.j2_approval_transition_task"));
        assertTrue(sql.contains("app.j3_approval_transition_task"));
        assertTrue(sql.contains("app.j4_approval_transition_task"));
        assertTrue(sql.contains("app.j5_approval_transition_task"));
        assertTrue(sql.contains("app.j7_approval_transition_task"));
        assertTrue(sql.contains("NEW.status = 'WAITING_APPROVAL' AND NOT trusted"));
        assertTrue(sql.contains("OLD.status = 'WAITING_APPROVAL'"));
    }
}
