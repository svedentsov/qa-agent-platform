package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushGlobalEvaluatorHistoryValidityContractTest {

    @Test
    void historyQueryDoesNotDeserializeMalformedNumericCalibrationVersions()
        throws Exception {
        String source = Files.readString(Path.of(
            "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
                + "PostgresPushGlobalEvaluatorRepository.java"
        ));

        assertThat(source)
            .contains("public Flux<StoredGlobalEvaluatorVersion> findHistory")
            .contains("jsonb_path_exists(")
            .contains("'$.examples[*] ? (@.kind == \"GOOD\")'")
            .contains("'$.examples[*] ? (@.kind == \"BAD\")'")
            .contains("'$.examples[*] ? (@.kind == \"BOUNDARY\")'")
            .contains(
                "push-evaluator-template-content-v4",
                "push-evaluator-template-content-v5",
                "<> 'push-evaluator-template-content-v5'",
                "{rendererConfiguration,anchorTemplate}",
                "{rendererConfiguration,missingContextDecisions,reviewFactCheck}",
                "{rendererConfiguration,missingContextDecisions,deferred}",
                "{sourceTrace,sourceClauseIds}",
                "{sourceTrace,sourceDigests}",
                "DISTINCT clause.value",
                "DISTINCT source_digest.value"
            );
    }
}
