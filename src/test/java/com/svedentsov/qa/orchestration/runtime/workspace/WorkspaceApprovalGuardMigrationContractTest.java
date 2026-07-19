package com.svedentsov.qa.orchestration.runtime.workspace;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceApprovalGuardMigrationContractTest {

    @Test
    void finalGuardPreservesEveryKnownExactApprovalFlowAndDeniesAllOthers() throws Exception {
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
        assertTrue(sql.contains("AND NOT trusted"));
        assertTrue(sql.contains("USING ERRCODE = '42501'"));
        assertTrue(sql.contains("trg_agent_runtime_task_workspace_waiting_approval"));
        assertFalse(sql.contains("trusted := TRUE"));
        assertFalse(sql.contains("OR TRUE"));
    }
}
