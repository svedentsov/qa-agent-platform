package com.svedentsov.qa.orchestration.runtime.grounding;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class OwnerSourceInheritanceTrustMigrationContractTest {

    private static final String MIGRATION =
            "/db/migration/V429__Trust_proven_owner_source_inheritance.sql";

    @Test
    void ownerInheritanceRequiresExactEarlierUserProvenanceForTheSameActor() {
        String sql = resource();

        assertThat(sql).contains(
                "CREATE OR REPLACE FUNCTION is_agent_runtime_owner_inheritance_user_proven",
                "inherited_binding.binding_type = 'INHERITED'",
                "inherited_binding.bound_by = 'SYSTEM'",
                "inherited_binding.access_scope = 'OWNER'",
                "inherited_binding.active = TRUE",
                "inherited_binding.deactivated_at IS NULL",
                "explicit_binding.session_id = inherited_binding.session_id",
                "explicit_binding.branch_id = inherited_binding.branch_id",
                "explicit_binding.source_id = inherited_binding.source_id",
                "explicit_binding.version_id = inherited_binding.version_id",
                "explicit_binding.owner_id = inherited_binding.owner_id",
                "explicit_binding.binding_type = 'EXPLICIT'",
                "explicit_binding.bound_by = 'USER'",
                "explicit_binding.bound_by_actor_id = inherited_binding.bound_by_actor_id",
                "explicit_binding.active = TRUE",
                "explicit_binding.deactivated_at IS NULL",
                "explicit_binding.turn_id <> inherited_binding.turn_id",
                "explicit_binding.created_at < inherited_binding.created_at"
        );
    }

    @Test
    void appendTimeAndReadTimeTrustUseTheSameNarrowProof() {
        String sql = resource();

        assertThat(sql).contains(
                "CREATE OR REPLACE FUNCTION derive_agent_runtime_evidence_assessment()",
                "OR is_agent_runtime_owner_inheritance_user_proven(binding_id)",
                "CREATE OR REPLACE VIEW agent_runtime_grounding_evidence AS",
                "OR is_agent_runtime_owner_inheritance_user_proven(current_binding.binding_id)",
                "binding_scope IN ('TENANT', 'PROJECT', 'SPACE')",
                "current_binding.access_scope IN ('TENANT', 'PROJECT', 'SPACE')",
                "derived_trust_basis := 'AUTHORIZATION_ONLY'",
                "derived_trust_status := 'UNVERIFIED'",
                "ELSE 'AUTHORIZATION_ONLY'",
                "ELSE 'UNVERIFIED'"
        );
        assertThat(sql).doesNotContain(
                "binding_scope IN ('OWNER',",
                "current_binding.access_scope IN ('OWNER',"
        );
    }

    private String resource() {
        try (InputStream stream = getClass().getResourceAsStream(MIGRATION)) {
            assertThat(stream).as("migration resource %s", MIGRATION).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Could not read " + MIGRATION, error);
        }
    }
}
