package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSamokatClarityHardeningMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V678__Harden_samokat_clarity_evaluators.sql"
    );

    @Test
    void separatesCoherenceIndependenceAndMetaphorSignals()
        throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
            .contains("TOV_PART_COHERENCE")
            .contains("TOV_PART_INDEPENDENCE")
            .contains("TOV_METAPHOR_NATURALNESS")
            .contains("субъект/исполнитель действия")
            .contains("присоединительные конструкции")
            .contains("Не штрафуйте образ только за необычность")
            .contains("version.compiled_prompt LIKE '%Диванный вечер%'")
            .contains("version.compiled_prompt LIKE '%Батарейка садится%'")
            .contains("version.compiled_prompt LIKE '%верните ДОСЛОВНО%'")
            .contains("'{sourceTrace,overlapExclusions}'")
            .doesNotContain("DELETE FROM")
            .doesNotContain("CASCADE");
    }
}

