package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class J4DeploymentBindingMigrationContractTest {

    private static final Path V408 = Path.of(
            "src/main/resources/db/migration/V408__Bind_j4_context_to_deployment_proof.sql");
    private static final Path V409 = Path.of(
            "src/main/resources/db/migration/V409__Harden_j4_deployment_proof_versions.sql");

    @Test
    void v408BindsEveryNewCaptureToARequiredDeploymentProof() throws Exception {
        String sql = sql(V408);

        assertThat(sql)
                .contains("ADD COLUMN IF NOT EXISTS deployment_revision VARCHAR(64)")
                .contains("ADD COLUMN IF NOT EXISTS deployment_evidence_hash CHAR(64)")
                .contains("existing.deployment_revision IS DISTINCT FROM p_deployment_revision")
                .contains("existing.deployment_evidence_hash IS DISTINCT FROM p_deployment_evidence_hash")
                .contains("'deploymentRevision', p_deployment_revision")
                .contains("'deploymentEvidenceHash', p_deployment_evidence_hash");
    }

    @Test
    void v409UsesVersionTwoForInputArtifactRouteAndCapabilities() throws Exception {
        String sql = sql(V409);

        assertThat(sql)
                .contains("'schemaVersion', 'j4-context-input-v2'")
                .contains("'schemaVersion', 'qa-context-exploration-charter-v2'")
                .contains("'schemaVersion', 'j4-context-route-v2'")
                .contains("'routeDefinitionVersion', 2")
                .contains("'allowedCapabilityVersion', 2")
                .contains("'capabilityVersion', 2")
                .contains("'qa.context.exploration.capture@2'")
                .contains("'CONTEXT_CAPTURE', 2")
                .contains("'qa.context.exploration.capture', 2")
                .contains("'qa.context.exploration-charter.capture', '2'")
                .contains("'qa.context.allowed-environment.capture', '2'")
                .doesNotContain("'qa.context.exploration-charter.capture', '1'")
                .doesNotContain("'qa.context.allowed-environment.capture', '1'");
    }

    @Test
    void v408KeepsTheCreationFunctionPrivateAndRejectsIncompleteProofs() throws Exception {
        String sql = sql(V408);

        assertThat(sql)
                .contains("p_deployment_revision IS NULL")
                .contains("p_deployment_evidence_hash IS NULL")
                .contains("REVOKE ALL ON FUNCTION create_agent_j4_exploration_context_capture(")
                .contains(") FROM PUBLIC;");
    }

    @Test
    void v409ReplacesOnlyFutureCaptureBehavior() throws Exception {
        String sql = sql(V409);

        assertThat(sql)
                .contains("CREATE OR REPLACE FUNCTION create_agent_j4_exploration_context_capture(")
                .doesNotContain("UPDATE agent_j4_exploration_context_captures")
                .doesNotContain("DELETE FROM agent_j4_exploration_context_captures");
    }

    private String sql(Path migration) throws Exception {
        return Files.readString(migration).replace("\r\n", "\n");
    }
}
