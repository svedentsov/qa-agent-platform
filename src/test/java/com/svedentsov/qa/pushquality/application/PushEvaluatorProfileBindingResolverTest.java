package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorPromptVersionPort
        .StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScaleMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PushEvaluatorProfileBindingResolverTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID OTHER_PROJECT_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000002"
    );
    private static final String CODE = "TOV_FRIENDLY_TONE";

    @Test
    void resolvesOnlyTheExactStoredVersionPinnedByTheProfile() {
        Fixture fixture = fixture(LifecycleState.ACTIVE);
        StoredEvaluatorPromptVersion exact = version(PROJECT_ID, CODE);
        when(fixture.prompts.findVersion(PROJECT_ID, CODE, VERSION_ID))
                .thenReturn(Mono.just(exact));

        StepVerifier.create(fixture.resolver.resolveRequested(
                        PROJECT_ID,
                        List.of(request(CODE))
                ))
                .assertNext(bindings -> {
                    assertThat(bindings).hasSize(1);
                    var binding = bindings.getFirst();
                    assertThat(binding.evaluatorCode()).isEqualTo(CODE);
                    assertThat(binding.taskType()).isEqualTo(
                            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                    );
                    assertThat(binding.evaluatorVersionId())
                            .isEqualTo(VERSION_ID);
                    assertThat(binding.evaluatorVersion()).isEqualTo(2);
                    assertThat(binding.promptVersion()).isEqualTo(
                            "evaluator-version:" + VERSION_ID + ":2"
                    );
                    assertThat(binding.promptDigest())
                            .isEqualTo("a".repeat(64));
                    assertThat(binding.executionConfiguration())
                            .isEqualTo(numericRuntime());
                    assertThat(binding.definitionDigest())
                            .matches("[0-9a-f]{64}");
                })
                .verifyComplete();

        verify(fixture.prompts).findVersion(PROJECT_ID, CODE, VERSION_ID);
        verify(fixture.prompts, never()).findCurrent(PROJECT_ID, CODE);
    }

    @Test
    void rejectsAnArchivedDefinitionBeforeReadingPromptStorage() {
        Fixture fixture = fixture(LifecycleState.ARCHIVED);

        StepVerifier.create(fixture.resolver.resolveRequested(
                        PROJECT_ID,
                        List.of(request(CODE))
                ))
                .expectErrorSatisfies(error -> assertFailure(
                        error,
                        PushQualityFailure.FailureKind.NOT_FOUND,
                        "PROFILE_EVALUATOR_EVALUATOR_DEFINITION_NOT_FOUND"
                ))
                .verify();

        verifyNoInteractions(fixture.prompts);
    }

    @Test
    void requiresTheExactStoredVersionAndDoesNotFallBackToCurrent() {
        Fixture fixture = fixture(LifecycleState.ACTIVE);
        when(fixture.prompts.findVersion(PROJECT_ID, CODE, VERSION_ID))
                .thenReturn(Mono.empty());

        StepVerifier.create(fixture.resolver.resolveRequested(
                        PROJECT_ID,
                        List.of(request(CODE))
                ))
                .expectErrorSatisfies(error -> assertFailure(
                        error,
                        PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                        "PROFILE_EVALUATOR_EVALUATOR_VERSION_REQUIRED"
                ))
                .verify();

        verify(fixture.prompts, never()).findCurrent(PROJECT_ID, CODE);
    }

    @Test
    void rejectsAStoredVersionFromAnotherProject() {
        Fixture fixture = fixture(LifecycleState.ACTIVE);
        StoredEvaluatorPromptVersion foreign = version(
                OTHER_PROJECT_ID,
                CODE
        );
        when(fixture.prompts.findVersion(PROJECT_ID, CODE, VERSION_ID))
                .thenReturn(Mono.just(foreign));

        StepVerifier.create(fixture.resolver.resolveRequested(
                        PROJECT_ID,
                        List.of(request(CODE))
                ))
                .expectErrorSatisfies(error -> assertFailure(
                        error,
                        PushQualityFailure.FailureKind.CONFLICT,
                        "PROFILE_EVALUATOR_VERSION_PROJECT_MISMATCH"
                ))
                .verify();
    }

    @Test
    void rejectsDuplicateEvaluatorCodes() {
        Fixture fixture = fixture(LifecycleState.ACTIVE);

        StepVerifier.create(fixture.resolver.resolveRequested(
                        PROJECT_ID,
                        List.of(request(CODE), request(CODE))
                ))
                .expectErrorSatisfies(error -> assertFailure(
                        error,
                        PushQualityFailure.FailureKind.BAD_REQUEST,
                        "PROFILE_EVALUATOR_EVALUATORS_REQUIRED"
                ))
                .verify();

        verifyNoInteractions(fixture.prompts);
    }

    @Test
    void rejectsProfileOwnedVariableOverrides() {
        assertThatThrownBy(() -> new PushEvaluatorProfileBindingResolver
                .RequestedBinding(CODE, VERSION_ID, Map.of("locale", "ru")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Evaluator variables belong to the evaluator version");
    }

    @Test
    void rejectsCategoricalLlmVersionForANewProfile() {
        Fixture fixture = fixture(LifecycleState.ACTIVE);
        StoredEvaluatorPromptVersion categorical = version(
                PROJECT_ID,
                CODE,
                RuntimeConfiguration.DEFAULT_LLM
        );
        when(fixture.prompts.findVersion(PROJECT_ID, CODE, VERSION_ID))
                .thenReturn(Mono.just(categorical));

        StepVerifier.create(fixture.resolver.resolveRequested(
                        PROJECT_ID,
                        List.of(request(CODE))
                ))
                .expectErrorSatisfies(error -> assertFailure(
                        error,
                        PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY,
                        "PROFILE_EVALUATOR_NUMERIC_V2_REQUIRED"
                ))
                .verify();
    }

    private static Fixture fixture(LifecycleState lifecycleState) {
        PushEvaluatorPromptVersionPort prompts = mock(
                PushEvaluatorPromptVersionPort.class
        );
        PushEvaluatorDefinitionPort definitions = mock(
                PushEvaluatorDefinitionPort.class
        );
        var stored = mock(
                PushEvaluatorDefinitionPort.StoredEvaluatorDefinition.class
        );
        when(stored.projectId()).thenReturn(PROJECT_ID);
        when(stored.evaluatorCode()).thenReturn(CODE);
        when(stored.familyCode()).thenReturn("TONE_OF_VOICE");
        when(stored.definitionRevision()).thenReturn(3L);
        when(stored.lifecycleState()).thenReturn(lifecycleState);
        when(definitions.find(PROJECT_ID, CODE)).thenReturn(Mono.just(stored));
        when(prompts.findDefinition(PROJECT_ID, CODE)).thenReturn(Mono.just(
                new StoredEvaluatorPromptDefinition(
                        PROJECT_ID,
                        CODE,
                        "TONE_OF_VOICE",
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                        3,
                        VERSION_ID,
                        "tester",
                        Instant.EPOCH,
                        "tester",
                        Instant.EPOCH
                )
        ));
        return new Fixture(
                prompts,
                new PushEvaluatorProfileBindingResolver(prompts, definitions)
        );
    }

    private static StoredEvaluatorPromptVersion version(
            UUID projectId,
            String code
    ) {
        return version(projectId, code, numericRuntime());
    }

    private static StoredEvaluatorPromptVersion version(
            UUID projectId,
            String code,
            RuntimeConfiguration runtime
    ) {
        StoredEvaluatorPromptVersion version = mock(
                StoredEvaluatorPromptVersion.class
        );
        when(version.projectId()).thenReturn(projectId);
        when(version.evaluatorCode()).thenReturn(code);
        when(version.evaluatorVersionId()).thenReturn(VERSION_ID);
        when(version.version()).thenReturn(2);
        when(version.promptDigest()).thenReturn("a".repeat(64));
        when(version.runtimeConfiguration()).thenReturn(runtime);
        return version;
    }

    private static RuntimeConfiguration numericRuntime() {
        var scale = new ScoreScale(
                ScoreScale.CURRENT_VERSION,
                ScoreDirection.HIGHER_IS_BETTER,
                ScoreScaleMode.CONTINUOUS,
                List.of(),
                List.of(
                        new ScoreAnchor(BigDecimal.ZERO, "Низко", "Критерий не выполнен"),
                        new ScoreAnchor(new BigDecimal("0.5"), "Частично", "Критерий выполнен частично"),
                        new ScoreAnchor(BigDecimal.ONE, "Высоко", "Критерий выполнен")
                )
        );
        return new RuntimeConfiguration(
                RuntimeConfiguration.NUMERIC_VERSION,
                ExecutionMechanism.LLM,
                RuntimeConfiguration.DEFAULT_LLM.inputs(),
                new OutputConfiguration(
                        OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                        Set.of(),
                        false,
                        scale
                ),
                FailureAction.MARK_FAILED
        );
    }

    private static PushEvaluatorProfileBindingResolver.RequestedBinding request(
            String code
    ) {
        return new PushEvaluatorProfileBindingResolver.RequestedBinding(
                code,
                VERSION_ID
        );
    }

    private static void assertFailure(
            Throwable error,
            PushQualityFailure.FailureKind kind,
            String message
    ) {
        assertThat(error).isInstanceOf(PushQualityFailure.class);
        PushQualityFailure failure = (PushQualityFailure) error;
        assertThat(failure.kind()).isEqualTo(kind);
        assertThat(failure).hasMessage(message);
    }

    private record Fixture(
            PushEvaluatorPromptVersionPort prompts,
            PushEvaluatorProfileBindingResolver resolver
    ) {
    }
}
