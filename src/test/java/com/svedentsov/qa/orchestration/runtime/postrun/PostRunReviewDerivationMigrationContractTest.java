package com.svedentsov.qa.orchestration.runtime.postrun;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class PostRunReviewDerivationMigrationContractTest {

    private static final String MIGRATION =
            "/db/migration/V356__Derive_post_run_review_generations_safely.sql";

    @Test
    void migrationAllocatesGenerationsWithDatabaseSequenceInitializedAfterExistingRows() {
        String sql = resource();

        assertThat(sql).contains(
                "CREATE SEQUENCE IF NOT EXISTS agent_post_run_review_generation_seq",
                "SELECT GREATEST(COALESCE(MAX(generation), 0) + 1, 1)",
                "PERFORM setval(",
                "first_unused_generation",
                "false"
        );
    }

    @Test
    void migrationDefinesBoundedAndUniqueDerivationIdentity() {
        String sql = resource();

        assertThat(sql).contains(
                "derived_from_review_id UUID",
                "derivation_kind VARCHAR(32)",
                "derivation_key VARCHAR(64)",
                "FOREIGN KEY (derived_from_review_id)",
                "REFERENCES agent_post_run_reviews(id)",
                "ON DELETE RESTRICT",
                "derived_from_review_id <> id",
                "derivation_kind IN ('MANUAL_RETRY', 'MANUAL_REPLAY')",
                "derivation_key ~ '^[0-9a-f]{64}$'",
                "CREATE UNIQUE INDEX IF NOT EXISTS ux_agent_post_run_review_derivation",
                "WHERE derived_from_review_id IS NOT NULL"
        );
    }

    @Test
    void migrationMakesDerivationIdentityImmutable() {
        String sql = resource();

        assertThat(sql).contains(
                "CREATE OR REPLACE FUNCTION guard_agent_post_run_review_derivation_identity()",
                "NEW.derived_from_review_id IS DISTINCT FROM OLD.derived_from_review_id",
                "NEW.derivation_kind IS DISTINCT FROM OLD.derivation_kind",
                "NEW.derivation_key IS DISTINCT FROM OLD.derivation_key",
                "post-run review derivation identity is immutable",
                "BEFORE UPDATE OF derived_from_review_id, derivation_kind, derivation_key",
                "EXECUTE FUNCTION guard_agent_post_run_review_derivation_identity()"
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
