package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsPort.Values;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsResolver.ResolvedSettings;
import com.svedentsov.qa.pushquality.application.PushEvaluatorLlmSettingsResolver.Source;
import com.svedentsov.qa.pushquality.application.PushEvaluatorProfilePublicationPort.StoredPublication;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.PushSemanticRuntimeCapabilityPort.RuntimeFacts;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationProfileSchemaCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushLlmProvider;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class DefaultPushProfileRuntimeSnapshotResolverTest {

    private static final UUID PROJECT = UUID.fromString(
        "10000000-0000-4000-8000-000000000001"
    );
    private static final UUID PROFILE = UUID.fromString(
        "20000000-0000-4000-8000-000000000002"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-11T06:30:00Z"
    );

    @Test
    void freezesEveryEvaluatorSettingAndInspectsOneSharedModelOnlyOnce() {
        PushGlobalEvaluatorPort evaluators = mock(PushGlobalEvaluatorPort.class);
        PushEvaluatorLlmSettingsResolver settings = mock(
            PushEvaluatorLlmSettingsResolver.class
        );
        PushSemanticRuntimeCapabilityPort runtime = mock(
            PushSemanticRuntimeCapabilityPort.class
        );
        EvaluatorBinding first = bindingWithProjectReference(
            "CHECK_FIRST",
            1
        );
        EvaluatorBinding second = binding("CHECK_SECOND", 2);
        Publication publication = publication(List.of(first, second));
        StoredGlobalEvaluatorVersion firstVersion = version(
            first,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
                .RuntimeConfiguration.DEFAULT_LLM
        );
        StoredGlobalEvaluatorVersion secondVersion = version(second);
        when(evaluators.findVersion(
            first.evaluatorCode(),
            first.evaluatorVersionId()
        )).thenReturn(Mono.just(firstVersion));
        when(evaluators.findVersion(
            second.evaluatorCode(),
            second.evaluatorVersionId()
        )).thenReturn(Mono.just(secondVersion));
        Map<String, ResolvedSettings> resolved = new LinkedHashMap<>();
        resolved.put(first.evaluatorCode(), resolved(first, 4));
        resolved.put(second.evaluatorCode(), resolved(second, 7));
        when(settings.resolveAll(eq(PROJECT), argThat(values ->
            values.size() == 2
                && values.values().stream().allMatch(value ->
                value.equals(new ModelConfiguration(
                    new BigDecimal("0.10"),
                    4_096
                ))
            )
        ))).thenReturn(Mono.just(Map.copyOf(resolved)));
        when(runtime.inspect("custom:14b")).thenReturn(Mono.just(runtime()));
        var resolver = new DefaultPushProfileRuntimeSnapshotResolver(
            evaluators,
            settings,
            runtime
        );
        StoredPublication stored = new StoredPublication(
            UUID.fromString("30000000-0000-4000-8000-000000000003"),
            publication,
            "tester",
            NOW
        );

        ProfileRuntimeSnapshot snapshot = resolver.resolveConfigurable(
            PROJECT,
            stored,
            mock(com.svedentsov.qa.pushquality.domain
                .PushRowEvaluationContracts.SemanticVersionSnapshot.class),
            NOW
        ).block();

        assertThat(snapshot).isNotNull();
        assertThat(snapshot.schemaVersion()).isEqualTo(
            "push-profile-run-lineage-v2"
        );
        assertThat(snapshot.evaluatorInferenceManifests()).hasSize(2);
        assertThat(snapshot.evaluatorInferenceManifests().values())
            .allSatisfy(manifest -> {
                assertThat(manifest.modelName()).isEqualTo("custom:14b");
                assertThat(manifest.options().temperature())
                    .isEqualTo(0.35d);
                assertThat(manifest.modelSource()).isEqualTo(
                    "PROJECT_DEFAULT"
                );
                assertThat(manifest.runtimeObservation()).isNotNull();
            });
        assertThat(snapshot.evaluatorInferenceManifests().get(
            coordinate(first)
        ).projectDefaultModelRevision()).isEqualTo(
            "project:4;evaluator:4"
        );
        assertThat(snapshot.evaluatorInferenceManifests().get(
            coordinate(second)
        ).projectDefaultModelRevision()).isEqualTo(
            "project:4;evaluator:7"
        );
        verify(runtime, times(1)).inspect("custom:14b");
        verify(settings, times(1)).resolveAll(eq(PROJECT),
            org.mockito.ArgumentMatchers.anyMap());

    }

    private static EvaluatorBinding binding(String code, int version) {
        return new EvaluatorBinding(
            code,
            "CUSTOM",
            CONFIGURABLE_EVALUATOR_EXECUTE,
            UUID.nameUUIDFromBytes(code.getBytes(
                java.nio.charset.StandardCharsets.UTF_8
            )),
            version,
            "a".repeat(64),
            "global-evaluator-version:" + version,
            "b".repeat(64),
            com.svedentsov.qa.pushquality.domain
                .PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM
        );
    }

    private static EvaluatorBinding bindingWithProjectReference(
        String code,
        int version
    ) {
        var global = com.svedentsov.qa.pushquality.domain
            .PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM;
        var inputs = new java.util.ArrayList<>(global.inputs());
        inputs.add(com.svedentsov.qa.pushquality.domain
            .PushEvaluatorPromptContracts.InputVariable
            .selectedProjectReference(
                com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorPromptContracts.InputVariable
                    .projectReferenceBindingName(
                        com.svedentsov.qa.pushquality.domain
                            .PushProfileCatalogContracts.ReferenceType
                            .EDITORIAL_LEXICON
                    ),
                true,
                com.svedentsov.qa.pushquality.domain
                    .PushProfileCatalogContracts.ReferenceType
                    .EDITORIAL_LEXICON,
                UUID.fromString("50000000-0000-4000-8000-000000000005"),
                List.of(UUID.fromString(
                    "60000000-0000-4000-8000-000000000006"
                ))
            ));
        var published = new com.svedentsov.qa.pushquality.domain
            .PushEvaluatorPromptContracts.RuntimeConfiguration(
            global.configurationVersion(),
            global.mechanism(),
            inputs,
            global.output(),
            global.failureAction(),
            global.applicabilityPolicy(),
            global.deterministicConfiguration()
        );
        return new EvaluatorBinding(
            code,
            "CUSTOM",
            CONFIGURABLE_EVALUATOR_EXECUTE,
            UUID.nameUUIDFromBytes(code.getBytes(
                java.nio.charset.StandardCharsets.UTF_8
            )),
            version,
            "a".repeat(64),
            "global-evaluator-version:" + version,
            "b".repeat(64),
            published
        );
    }

    private static StoredGlobalEvaluatorVersion version(
        EvaluatorBinding binding
    ) {
        return version(binding, binding.executionConfiguration());
    }

    private static StoredGlobalEvaluatorVersion version(
        EvaluatorBinding binding,
        com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
            .RuntimeConfiguration runtime
    ) {
        StoredGlobalEvaluatorVersion version = mock(
            StoredGlobalEvaluatorVersion.class
        );
        StoredGlobalEvaluatorDefinition definition = mock(
            StoredGlobalEvaluatorDefinition.class
        );
        when(definition.evaluatorCode()).thenReturn(binding.evaluatorCode());
        when(definition.familyCode()).thenReturn(binding.familyCode());
        when(version.definition()).thenReturn(definition);
        when(version.versionId()).thenReturn(binding.evaluatorVersionId());
        when(version.version()).thenReturn(binding.evaluatorVersion());
        when(version.promptDigest()).thenReturn(binding.promptDigest());
        when(version.runtimeConfiguration()).thenReturn(runtime);
        when(version.modelConfiguration()).thenReturn(new ModelConfiguration(
            new BigDecimal("0.10"),
            4_096
        ));
        return version;
    }

    private static ResolvedSettings resolved(
        EvaluatorBinding binding,
        long evaluatorRevision
    ) {
        return new ResolvedSettings(
            PushEvaluatorLlmSettingsResolver.VERSION,
            PROJECT,
            binding.evaluatorCode(),
            Source.PROJECT_DEFAULT,
            4,
            evaluatorRevision,
            new Values(
                PushLlmProvider.OLLAMA,
                "custom:14b",
                new BigDecimal("0.35")
            ),
            Integer.toHexString(binding.evaluatorCode().hashCode())
                .replace("-", "0").repeat(64).substring(0, 64)
        );
    }

    private static RuntimeFacts runtime() {
        return new RuntimeFacts(
            "0.18.2",
            "custom:14b",
            "sha256:" + "c".repeat(64),
            "custom",
            "14B",
            "Q4_K_M",
            131_072,
            Set.of("completion")
        );
    }

    private static String coordinate(EvaluatorBinding binding) {
        return "evaluator-version:" + binding.evaluatorVersionId()
            + ":" + binding.evaluatorVersion();
    }

    private static Publication publication(List<EvaluatorBinding> bindings) {
        Publication publication = mock(Publication.class);
        RuntimeConfiguration configuration = mock(RuntimeConfiguration.class);
        when(publication.projectId()).thenReturn(PROJECT);
        when(publication.profileId()).thenReturn(PROFILE);
        when(publication.profileVersion()).thenReturn(3L);
        when(publication.bindings()).thenReturn(bindings);
        when(publication.hasStandaloneRuntimeConfiguration()).thenReturn(true);
        when(publication.runtimeConfiguration()).thenReturn(configuration);
        when(configuration.profileFamilyId()).thenReturn(UUID.fromString(
            "40000000-0000-4000-8000-000000000004"
        ));
        when(configuration.profileSchemaVersion()).thenReturn(
            PushEvaluationProfileSchemaCatalog.CURRENT
        );
        when(configuration.profileConfigFingerprint()).thenReturn(
            "d".repeat(64)
        );
        when(configuration.requestedAiMode()).thenReturn("ADVISORY");
        when(configuration.scorePolicy()).thenReturn(null);
        return publication;
    }
}
