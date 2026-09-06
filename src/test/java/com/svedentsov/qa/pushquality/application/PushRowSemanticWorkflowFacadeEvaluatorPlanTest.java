package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionContext
        .EvaluationCommand;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushRowSemanticWorkflowFacadeEvaluatorPlanTest {

    @Test
    void rejectsARetiredFixedSemanticEvaluator() {
        var bindings = List.of(binding(
                "CLAIM_EXTRACT",
                SemanticTaskType.CLAIM_EXTRACT
        ));

        assertThatThrownBy(() -> PushEvaluatorExecutionPlan
                .compileBindings(bindings))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Only configurable evaluator");
    }

    @Test
    void facadePreservesExactPublishedEvaluatorOrder() {
        var bindings = List.of(
                binding(
                        "CHECK_SECOND",
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                ),
                binding(
                        "CHECK_FIRST",
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                )
        );
        var publication = publication(bindings);

        var plan = PushRowSemanticWorkflowFacade
                .configurableEvaluatorExecutionPlan(publication);

        assertThat(plan.evaluatorCodes()).containsExactly(
                "CHECK_SECOND",
                "CHECK_FIRST"
        );
        assertThat(plan.taskTypes()).containsOnly(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
    }

    @Test
    void bindsTaskVersionsToTheExactConfigurableEvaluatorPlan() {
        PushEvaluatorExecutionPlan plan = PushEvaluatorExecutionPlan
                .compileBindings(List.of(binding(
                        "TOV_TITLE_LENGTH",
                        SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                )));
        UUID rowEvaluationId = UUID.fromString(
                "30000000-0000-0000-0000-000000000003"
        );
        var command = new EvaluationCommand(
                        UUID.fromString(
                                "10000000-0000-0000-0000-000000000001"
                        ),
                        UUID.fromString(
                                "20000000-0000-0000-0000-000000000002"
                        ),
                        rowEvaluationId,
                        UUID.fromString(
                                "50000000-0000-0000-0000-000000000005"
                        ),
                        "c".repeat(64),
                        new SemanticContentItem(
                                "row-1",
                                "b".repeat(64),
                                "Заголовок",
                                "Описание",
                                List.of()
                        ),
                        Map.of(
                                SemanticTaskType
                                        .CONFIGURABLE_EVALUATOR_EXECUTE,
                                versions()
                        ),
                        Instant.parse("2026-08-08T00:00:00Z"),
                        SemanticCachePolicy.ALLOW_REUSE,
                        PushSemanticBatchAccess.EvaluationSubjectType
                                .ROW_REVISION,
                        rowEvaluationId,
                        plan,
                        null,
                        null,
                        Map.of()
                );

        assertThat(command.taskVersions().keySet()).containsExactly(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        assertThat(command.executionPlan()).isEqualTo(plan);
    }

    @Test
    void acceptsAnInternallyPinnedProfileWhenTheRunFingerprintIsDifferent() {
        UUID projectId = UUID.fromString(
                "10000000-0000-0000-0000-000000000001"
        );
        UUID profileId = UUID.fromString(
                "20000000-0000-0000-0000-000000000002"
        );
        UUID familyId = UUID.fromString(
                "30000000-0000-0000-0000-000000000003"
        );
        String profileFingerprint = "d".repeat(64);
        Publication publication = mock(Publication.class);
        RuntimeConfiguration runtime = mock(RuntimeConfiguration.class);
        ProfileRuntimeSnapshot profile = mock(ProfileRuntimeSnapshot.class);
        PushSemanticEvaluationRequest request = mock(
                PushSemanticEvaluationRequest.class
        );
        when(profile.evaluatorPublication()).thenReturn(publication);
        when(profile.profileId()).thenReturn(profileId);
        when(profile.profileFamilyId()).thenReturn(familyId);
        when(profile.profileVersion()).thenReturn(1);
        when(profile.profileSchemaVersion()).thenReturn(
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluationProfileSchemaCatalog.CURRENT
        );
        when(profile.profileConfigFingerprint()).thenReturn(
                profileFingerprint
        );
        when(profile.requestedAiMode()).thenReturn("ADVISORY");
        when(publication.projectId()).thenReturn(projectId);
        when(publication.profileId()).thenReturn(profileId);
        when(publication.profileVersion()).thenReturn(1L);
        when(publication.runtimeConfiguration()).thenReturn(runtime);
        when(publication.hasStandaloneRuntimeConfiguration()).thenReturn(true);
        when(publication.bindings()).thenReturn(List.of(binding(
                "CHECK_TITLE",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        )));
        when(runtime.profileFamilyId()).thenReturn(familyId);
        when(runtime.profileSchemaVersion()).thenReturn(
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluationProfileSchemaCatalog.CURRENT
        );
        when(runtime.profileConfigFingerprint()).thenReturn(
                profileFingerprint
        );
        when(runtime.requestedAiMode()).thenReturn("ADVISORY");
        when(request.projectId()).thenReturn(projectId);
        when(request.profileVersion()).thenReturn(1);
        when(request.configFingerprint()).thenReturn("e".repeat(64));
        when(request.modelCapabilityProfileVersion()).thenReturn(
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION
        );
        when(request.modelFingerprint()).thenReturn("f".repeat(64));

        assertThat(PushRowSemanticWorkflowFacade.supportedPublication(
                request,
                profile
        )).isTrue();

        when(profile.schemaVersion()).thenReturn(
                "push-profile-run-lineage-v2"
        );
        when(profile.evaluatorInferenceManifests()).thenReturn(Map.of());
        when(request.modelCapabilityProfileVersion()).thenReturn(
                PushProfileSemanticVersionPins.PROFILE_VERSION
        );
        assertThat(PushRowSemanticWorkflowFacade.supportedPublication(
                request,
                profile
        )).isTrue();

        when(runtime.profileConfigFingerprint()).thenReturn("a".repeat(64));
        assertThat(PushRowSemanticWorkflowFacade.supportedPublication(
                request,
                profile
        )).isFalse();
    }

    @Test
    void recognizesOnlyCompleteObservedVersionTwoInferenceAsAdmissionProof() {
        ProfileRuntimeSnapshot profile = mock(ProfileRuntimeSnapshot.class);
        Publication publication = mock(Publication.class);
        EvaluatorBinding binding = new EvaluatorBinding(
                "CHECK_TITLE",
                "CUSTOM",
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                UUID.fromString(
                        "40000000-0000-0000-0000-000000000004"
                ),
                3,
                "a".repeat(64),
                "global-evaluator-version:3",
                "b".repeat(64),
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorPromptContracts
                        .RuntimeConfiguration.DEFAULT_LLM
        );
        var manifest = mock(PushSemanticResolvedInferenceManifest
                .Manifest.class);
        String coordinate = "evaluator-version:"
                + binding.evaluatorVersionId() + ":"
                + binding.evaluatorVersion();
        when(profile.schemaVersion()).thenReturn(
                "push-profile-run-lineage-v2"
        );
        when(profile.evaluatorPublication()).thenReturn(publication);
        when(publication.bindings()).thenReturn(List.of(binding));
        when(profile.evaluatorInferenceManifests()).thenReturn(
                Map.of(coordinate, manifest)
        );
        when(manifest.manifestVersion()).thenReturn(
                PushSemanticResolvedInferenceManifest.OBSERVED_VERSION
        );
        when(manifest.runtimeObservation()).thenReturn(mock(
                PushSemanticResolvedInferenceManifest.RuntimeObservation.class
        ));

        assertThat(PushRowSemanticWorkflowFacade
                .usesObservedEvaluatorInference(profile)).isTrue();

        when(profile.evaluatorInferenceManifests()).thenReturn(Map.of());
        assertThat(PushRowSemanticWorkflowFacade
                .usesObservedEvaluatorInference(profile)).isFalse();
        when(profile.evaluatorInferenceManifests()).thenReturn(
                Map.of(coordinate, manifest)
        );
        when(profile.schemaVersion()).thenReturn(
                "push-profile-run-lineage-v1"
        );
        assertThat(PushRowSemanticWorkflowFacade
                .usesObservedEvaluatorInference(profile)).isFalse();
    }

    private static EvaluatorBinding binding(
            String evaluatorCode,
            SemanticTaskType taskType
    ) {
        return new EvaluatorBinding(
                evaluatorCode,
                "CUSTOM",
                taskType,
                UUID.nameUUIDFromBytes(evaluatorCode.getBytes(
                        java.nio.charset.StandardCharsets.UTF_8
                )),
                1,
                "a".repeat(64)
        );
    }

    private static com.svedentsov.qa.pushquality.domain
            .PushEvaluatorProfileContracts.Publication publication(
            List<EvaluatorBinding> bindings
    ) {
        PushEvaluatorExecutionPlan plan = PushEvaluatorExecutionPlan
                .compileBindings(bindings);
        return new com.svedentsov.qa.pushquality.domain
                .PushEvaluatorProfileContracts.Publication(
                com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorProfileContracts.PUBLICATION_VERSION,
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                UUID.fromString("20000000-0000-0000-0000-000000000002"),
                1,
                bindings,
                plan.digest(),
                Instant.parse("2026-08-08T00:00:00Z"),
                new com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorProfileContracts.RuntimeConfiguration(
                        com.svedentsov.qa.pushquality.domain
                                .PushEvaluatorProfileContracts
                                .RUNTIME_CONFIGURATION_VERSION,
                        UUID.fromString(
                                "30000000-0000-0000-0000-000000000003"
                        ),
                        com.svedentsov.qa.pushquality.domain
                                .PushEvaluationProfileSchemaCatalog.CURRENT,
                        "d".repeat(64),
                        "ADVISORY",
                        null,
                        null
                )
        );
    }

    private static PushSemanticBatchVersions versions() {
        return new PushSemanticBatchVersions(
                "profile-v1",
                "prompt-v1",
                "1".repeat(64),
                "rubric-v1",
                "2".repeat(64),
                "schema-v1",
                "3".repeat(64),
                "model-v1",
                "4".repeat(64),
                "sanitizer-v1",
                "reference-v1",
                null
        );
    }
}
