package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushAudienceAssumptionScopeMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V641__Scope_audience_assumption_to_campaign_groups.sql"
    );

    @Test
    void publishesImmutableSuccessorWithoutDoublePenalisingPersonalClaims()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains(
                "TOV_AUDIENCE_ASSUMPTION_GROUNDING",
                "only group/segment claims",
                "только коллективное утверждение",
                "Пополняем её привычными продуктами",
                "TOV_PERSONALIZATION_GROUNDING",
                "TOV_PERSONALIZATION_CONFIDENCE",
                "Не штрафуйте их здесь повторно",
                "version.base_version_id = payload.base_version_id",
                "definition.current_version_id = payload.successor_version_id",
                "Audience assumption scope publication failed"
            )
            .doesNotContain(
                "UPDATE push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_versions",
                "DELETE FROM push_evaluator_template_definitions",
                "TRUNCATE TABLE"
            );
    }
}
