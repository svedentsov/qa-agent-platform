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
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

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
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorPromptContracts.RuntimeConfiguration
                        .DEFAULT_LLM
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

        StepVerifier.create(new PushEvaluatorProfileRuntimeSelector(
                        publications,
                        defaults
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
