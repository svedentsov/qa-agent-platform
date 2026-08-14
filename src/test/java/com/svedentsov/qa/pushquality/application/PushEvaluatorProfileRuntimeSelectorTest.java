package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort
        .StoredPublication;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScaleMode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushEvaluatorProfileRuntimeSelectorTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000021"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000022"
    );
    private static final Instant NOW = Instant.parse("2026-08-07T00:00:00Z");

    @Test
    void resolvesTheSelectedImmutablePublicationWithItsOwnRuntime() {
        PushEvaluatorProfilePublicationPort publications = mock(
                PushEvaluatorProfilePublicationPort.class
        );
        PushEvaluatorProfileDefaultPort defaults = mock(
                PushEvaluatorProfileDefaultPort.class
        );
        PushEvaluatorTemplatePort globalEvaluators = mock(
                PushEvaluatorTemplatePort.class
        );
        PublishedProfile source = sourceProfile();
        UUID evaluatorVersionId = UUID.fromString(
                "10000000-0000-0000-0000-000000000001"
        );
        List<EvaluatorBinding> bindings = List.of(new EvaluatorBinding(
                "TOV_TITLE_LENGTH",
                "TONE_OF_VOICE",
                com.svedentsov.qa.pushquality.domain
                        .PushSemanticRubricContracts.SemanticTaskType
                        .CONFIGURABLE_EVALUATOR_EXECUTE,
                evaluatorVersionId,
                1,
                "a".repeat(64),
                "evaluator-version:" + evaluatorVersionId + ":1",
                "a".repeat(64),
                numericRuntime()
        ));
        var publication = new PushEvaluatorProfilePublicationCompiler()
                .compileBindings(
                        PROJECT_ID,
                        PROFILE_ID,
                        1,
                        bindings,
                        PushEvaluatorProfileContracts
                                .RuntimeConfiguration.from(source)
                                .withEvaluatorPromptLineage(
                                        EvaluatorPromptLineage.materialized(
                                                bindings,
                                                "b".repeat(64)
                                        )
                                ),
                        NOW
                );
        UUID publicationId = UUID.randomUUID();
        when(defaults.findLatest(PROJECT_ID)).thenReturn(Mono.just(
                new PushEvaluatorProfileDefaultPort.DefaultEvent(
                        UUID.randomUUID(),
                        PROJECT_ID,
                        publicationId,
                        "test",
                        NOW
                )
        ));
        when(publications.findById(PROJECT_ID, publicationId)).thenReturn(
                Mono.just(new StoredPublication(
                        publicationId,
                        publication,
                        "test",
                        NOW
                ))
        );
        mockGlobalVersion(
                globalEvaluators, evaluatorVersionId,
                LifecycleState.ACTIVE
        );

        StepVerifier.create(new PushEvaluatorProfileRuntimeSelector(
                        publications,
                        defaults,
                        globalEvaluators
                ).selected(PROJECT_ID, PROFILE_ID))
                .assertNext(selected -> {
                    assertThat(selected.id()).isEqualTo(publicationId);
                    assertThat(selected.publication().profileId())
                            .isEqualTo(PROFILE_ID);
                    assertThat(selected.publication().projectId())
                            .isEqualTo(PROJECT_ID);
                    assertThat(selected.publication().profileVersion())
                            .isEqualTo(1);
                    assertThat(selected.publication().runtimeConfiguration()
                            .profileConfigFingerprint()).isEqualTo(
                            source.configFingerprint()
                    );
                    assertThat(selected.publication().runtimeConfiguration()
                            .evaluatorPromptLineage())
                            .matches(lineage -> lineage.matchesBindings(
                                    bindings
                            ));
                })
                .verifyComplete();
    }

    @Test
    void rejectsNewRunWhenAnyBoundDefinitionIsNotActive() {
        PushEvaluatorProfilePublicationPort publications = mock(
                PushEvaluatorProfilePublicationPort.class
        );
        PushEvaluatorProfileDefaultPort defaults = mock(
                PushEvaluatorProfileDefaultPort.class
        );
        PushEvaluatorTemplatePort globalEvaluators = mock(
                PushEvaluatorTemplatePort.class
        );
        PublishedProfile source = sourceProfile();
        UUID evaluatorVersionId = UUID.fromString(
                "10000000-0000-0000-0000-000000000001"
        );
        List<EvaluatorBinding> bindings = List.of(new EvaluatorBinding(
                "TOV_TITLE_LENGTH",
                "TONE_OF_VOICE",
                com.svedentsov.qa.pushquality.domain
                        .PushSemanticRubricContracts.SemanticTaskType
                        .CONFIGURABLE_EVALUATOR_EXECUTE,
                evaluatorVersionId,
                1,
                "a".repeat(64),
                "evaluator-version:" + evaluatorVersionId + ":1",
                "a".repeat(64),
                numericRuntime()
        ));
        var publication = new PushEvaluatorProfilePublicationCompiler()
                .compileBindings(
                        PROJECT_ID,
                        PROFILE_ID,
                        1,
                        bindings,
                        PushEvaluatorProfileContracts
                                .RuntimeConfiguration.from(source)
                                .withEvaluatorPromptLineage(
                                        EvaluatorPromptLineage.materialized(
                                                bindings,
                                                "b".repeat(64)
                                        )
                                ),
                        NOW
                );
        UUID publicationId = UUID.randomUUID();
        when(defaults.findLatest(PROJECT_ID)).thenReturn(Mono.just(
                new PushEvaluatorProfileDefaultPort.DefaultEvent(
                        UUID.randomUUID(),
                        PROJECT_ID,
                        publicationId,
                        "test",
                        NOW
                )
        ));
        when(publications.findById(PROJECT_ID, publicationId)).thenReturn(
                Mono.just(new StoredPublication(
                        publicationId,
                        publication,
                        "test",
                        NOW
                ))
        );
        mockGlobalVersion(
                globalEvaluators, evaluatorVersionId,
                LifecycleState.DRAFT
        );

        var selector = new PushEvaluatorProfileRuntimeSelector(
                publications,
                defaults,
                globalEvaluators
        );
        StepVerifier.create(selector.selected(PROJECT_ID, PROFILE_ID))
                .verifyComplete();
        StepVerifier.create(selector.selectedDefault(PROJECT_ID))
                .verifyComplete();
    }

    @Test
    void rejectsCategoricalLlmPublicationForEveryNewRunPath() {
        PushEvaluatorProfilePublicationPort publications = mock(
                PushEvaluatorProfilePublicationPort.class
        );
        PushEvaluatorProfileDefaultPort defaults = mock(
                PushEvaluatorProfileDefaultPort.class
        );
        PushEvaluatorTemplatePort globalEvaluators = mock(
                PushEvaluatorTemplatePort.class
        );
        UUID evaluatorVersionId = UUID.fromString(
                "10000000-0000-0000-0000-000000000001"
        );
        List<EvaluatorBinding> bindings = List.of(new EvaluatorBinding(
                "TOV_TITLE_LENGTH",
                "TONE_OF_VOICE",
                com.svedentsov.qa.pushquality.domain
                        .PushSemanticRubricContracts.SemanticTaskType
                        .CONFIGURABLE_EVALUATOR_EXECUTE,
                evaluatorVersionId,
                1,
                "a".repeat(64),
                "evaluator-version:" + evaluatorVersionId + ":1",
                "a".repeat(64),
                RuntimeConfiguration.DEFAULT_LLM
        ));
        var publication = new PushEvaluatorProfilePublicationCompiler()
                .compileBindings(
                        PROJECT_ID,
                        PROFILE_ID,
                        1,
                        bindings,
                        PushEvaluatorProfileContracts
                                .RuntimeConfiguration.from(sourceProfile())
                                .withEvaluatorPromptLineage(
                                        EvaluatorPromptLineage.materialized(
                                                bindings,
                                                "b".repeat(64)
                                        )
                                ),
                        NOW
                );
        UUID publicationId = UUID.randomUUID();
        when(defaults.findLatest(PROJECT_ID)).thenReturn(Mono.just(
                new PushEvaluatorProfileDefaultPort.DefaultEvent(
                        UUID.randomUUID(), PROJECT_ID, publicationId,
                        "test", NOW
                )
        ));
        when(publications.findById(PROJECT_ID, publicationId)).thenReturn(
                Mono.just(new StoredPublication(
                        publicationId, publication, "test", NOW
                ))
        );
        mockGlobalVersion(
                globalEvaluators, evaluatorVersionId,
                LifecycleState.ACTIVE
        );

        var selector = new PushEvaluatorProfileRuntimeSelector(
                publications, defaults, globalEvaluators
        );
        StepVerifier.create(selector.selected(PROJECT_ID, PROFILE_ID))
                .verifyComplete();
        StepVerifier.create(selector.selectedDefault(PROJECT_ID))
                .verifyComplete();
    }

    private static RuntimeConfiguration numericRuntime() {
        var scale = new ScoreScale(
                ScoreScale.CURRENT_VERSION,
                ScoreDirection.HIGHER_IS_BETTER,
                ScoreScaleMode.CONTINUOUS,
                List.of(),
                List.of(
                        new ScoreAnchor(
                                BigDecimal.ZERO,
                                "Низко",
                                "Критерий не выполнен"
                        ),
                        new ScoreAnchor(
                                new BigDecimal("0.5"),
                                "Частично",
                                "Критерий выполнен частично"
                        ),
                        new ScoreAnchor(
                                BigDecimal.ONE,
                                "Высоко",
                                "Критерий выполнен"
                        )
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

    private static void mockGlobalVersion(
        PushEvaluatorTemplatePort globalEvaluators,
        UUID evaluatorVersionId,
        LifecycleState state
    ) {
        var definition = mock(
            PushEvaluatorTemplatePort.StoredTemplateDefinition.class
        );
        var version = mock(
            PushEvaluatorTemplatePort.StoredTemplateVersion.class
        );
        when(definition.evaluatorCode()).thenReturn("TOV_TITLE_LENGTH");
        when(definition.lifecycleState()).thenReturn(state);
        when(version.definition()).thenReturn(definition);
        when(globalEvaluators.findVersion(
            "TOV_TITLE_LENGTH",
            evaluatorVersionId
        )).thenReturn(Mono.just(version));
    }

    private static PublishedProfile sourceProfile() {
        return new PublishedProfile(
                PROFILE_ID,
                PROJECT_ID,
                UUID.fromString("10000000-0000-0000-0000-000000000023"),
                1,
                "PUBLISHED",
                "push-evaluation-profile-v1",
                "c".repeat(64),
                "ADVISORY",
                true,
                null
        );
    }
}
