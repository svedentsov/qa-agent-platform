package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .RUNTIME_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorProfilePublicationCompilerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000002"
    );
    private static final UUID PROFILE_FAMILY_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000003"
    );
    private static final UUID FIRST_VERSION_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID SECOND_VERSION_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW = Instant.parse(
            "2026-08-07T00:00:00Z"
    );

    private final PushEvaluatorProfilePublicationCompiler compiler =
            new PushEvaluatorProfilePublicationCompiler();

    @Test
    void preservesExactEvaluatorVersionsOrderAndExecutionPlanDigest() {
        List<EvaluatorBinding> bindings = List.of(
                binding("TOV_POLITE_YOU", FIRST_VERSION_ID, 3, "a"),
                binding("TOV_TITLE_LENGTH", SECOND_VERSION_ID, 7, "b")
        );

        var publication = compiler.compileBindings(
                PROJECT_ID,
                PROFILE_ID,
                11,
                bindings,
                runtime(bindings),
                NOW
        );

        assertThat(publication.publicationVersion()).isEqualTo(
                PushEvaluatorProfileContracts.PUBLICATION_VERSION
        );
        assertThat(publication.bindings()).containsExactlyElementsOf(bindings);
        assertThat(publication.bindings().get(0).evaluatorVersionId())
                .isEqualTo(FIRST_VERSION_ID);
        assertThat(publication.bindings().get(0).evaluatorVersion())
                .isEqualTo(3);
        assertThat(publication.bindings().get(1).evaluatorVersionId())
                .isEqualTo(SECOND_VERSION_ID);
        assertThat(publication.bindings().get(1).evaluatorVersion())
                .isEqualTo(7);
        assertThat(publication.executionPlanDigest()).isEqualTo(
                PushEvaluatorExecutionPlan.compileBindings(bindings).digest()
        );
        assertThat(publication.executionPlanDigest()).isNotEqualTo(
                PushEvaluatorExecutionPlan.compileBindings(
                        List.of(bindings.get(1), bindings.get(0))
                ).digest()
        );
        assertThat(publication.hasStandaloneRuntimeConfiguration()).isTrue();
    }

    private static EvaluatorBinding binding(
            String code,
            UUID versionId,
            int version,
            String digestCharacter
    ) {
        String digest = digestCharacter.repeat(64);
        return new EvaluatorBinding(
                code,
                "TONE_OF_VOICE",
                CONFIGURABLE_EVALUATOR_EXECUTE,
                versionId,
                version,
                digest,
                "evaluator-version:" + versionId + ":" + version,
                digest,
                PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
        );
    }

    private static RuntimeConfiguration runtime(
            List<EvaluatorBinding> bindings
    ) {
        return new RuntimeConfiguration(
                RUNTIME_CONFIGURATION_VERSION,
                PROFILE_FAMILY_ID,
                PushEvaluationProfileSchemaCatalog.CURRENT,
                "f".repeat(64),
                "DECISION",
                null,
                EvaluatorPromptLineage.materialized(
                        bindings,
                        "c".repeat(64)
                )
        );
    }
}
