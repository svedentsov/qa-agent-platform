package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushEvaluatorPromptArtifactPort.StoredEvaluatorPromptArtifact;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorPromptVersionPort.StoredEvaluatorPromptVersion;
import com.svedentsov.qa.pushquality.application.PushEvaluatorDefinitionPort
        .StoredEvaluatorDefinition;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts
        .OwnershipKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .ValidationState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .MAX_PROMPT_CHARACTERS;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PROMPT_TOKEN_BUDGET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorVersionBindingResolverTest {

    private static final UUID PROJECT_ID = id("project");
    private static final Instant NOW = Instant.parse(
            "2026-08-05T14:00:00Z"
    );
    private PushEvaluatorPromptVersionPort promptVersions;

    @BeforeEach
    void setUp() {
        promptVersions = mock(PushEvaluatorPromptVersionPort.class);
    }

    @Test
    void pinsTheExactStoredPromptVersionWithoutSelectingCurrent() {
        UUID versionId = id("language-version-2");
        StoredEvaluatorDefinition definition = definition(
                "LANGUAGE_RELATION_EVALUATE",
                "LANGUAGE_RELATION_EVALUATE",
                2,
                LifecycleState.ACTIVE
        );
        StoredEvaluatorPromptVersion version = stored(
                definition.evaluatorCode(),
                versionId
        );
        when(promptVersions.findVersion(
                PROJECT_ID,
                definition.evaluatorCode(),
                versionId
        )).thenReturn(Mono.just(version));
        var resolver = resolver(definition);

        var result = resolver.resolve(
                PROJECT_ID,
                draft(List.of(new EvaluatorSelection(
                        definition.evaluatorCode(),
                        versionId
                ))),
                "publisher"
        ).block();

        assertThat(result).containsOnlyKeys(definition.evaluatorCode());
        assertThat(result.get(definition.evaluatorCode()).promptBacked())
                .isTrue();
        assertThat(result.get(definition.evaluatorCode())
                .evaluatorVersionId()).isEqualTo(versionId);
        assertThat(result.get(definition.evaluatorCode()).familyCode())
                .isEqualTo("GENERAL");
        assertThat(result.get(definition.evaluatorCode())
                .definitionRevision()).isEqualTo(2);
        verify(promptVersions, never()).findCurrent(
                PROJECT_ID,
                definition.evaluatorCode()
        );
    }

    @Test
    void requiresAStoredVersionEvenWhenTheDefinitionExists() {
        StoredEvaluatorDefinition definition = definition(
                "CUSTOM_TITLE_LENGTH",
                "TITLE_LENGTH",
                3,
                LifecycleState.ACTIVE
        );
        UUID versionId = id("missing-title-version");
        when(promptVersions.findVersion(
                PROJECT_ID,
                definition.evaluatorCode(),
                versionId
        )).thenReturn(Mono.empty());

        assertThatThrownBy(() -> resolver(definition).resolve(
                PROJECT_ID,
                draft(List.of(new EvaluatorSelection(
                        definition.evaluatorCode(),
                        versionId
                ))),
                "publisher"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_VERSION_BINDING_UNAVAILABLE");
    }

    @Test
    void rejectsARequestedIdThatIsNotAStoredVersionOrDefinitionRevision() {
        StoredEvaluatorDefinition definition = definition(
                "CUSTOM_TITLE_LENGTH",
                "TITLE_LENGTH",
                1,
                LifecycleState.ACTIVE
        );
        UUID unknownVersion = id("unknown-version");
        when(promptVersions.findVersion(
                PROJECT_ID,
                definition.evaluatorCode(),
                unknownVersion
        )).thenReturn(Mono.empty());

        assertThatThrownBy(() -> resolver(definition).resolve(
                PROJECT_ID,
                draft(List.of(new EvaluatorSelection(
                        definition.evaluatorCode(),
                        unknownVersion
                ))),
                "publisher"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_VERSION_BINDING_UNAVAILABLE");
    }

    @Test
    void rejectsAStoredVersionOwnedByAnotherProject() {
        StoredEvaluatorDefinition definition = definition(
                "CUSTOM_TITLE_LENGTH",
                "TITLE_LENGTH",
                1,
                LifecycleState.ACTIVE
        );
        UUID versionId = id("other-project-version");
        StoredEvaluatorPromptVersion stored = mock(
                StoredEvaluatorPromptVersion.class
        );
        when(stored.projectId()).thenReturn(id("another-project"));
        when(promptVersions.findVersion(
                PROJECT_ID,
                definition.evaluatorCode(),
                versionId
        )).thenReturn(Mono.just(stored));

        assertThatThrownBy(() -> resolver(definition).resolve(
                PROJECT_ID,
                draft(List.of(new EvaluatorSelection(
                        definition.evaluatorCode(),
                        versionId
                ))),
                "publisher"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_VERSION_BINDING_UNAVAILABLE");
    }

    @Test
    void rejectsAStoredVersionOwnedByAnotherEvaluator() {
        StoredEvaluatorDefinition definition = definition(
                "CUSTOM_TITLE_LENGTH",
                "TITLE_LENGTH",
                1,
                LifecycleState.ACTIVE
        );
        UUID versionId = id("other-evaluator-version");
        StoredEvaluatorPromptVersion stored = mock(
                StoredEvaluatorPromptVersion.class
        );
        when(stored.projectId()).thenReturn(PROJECT_ID);
        when(stored.evaluatorCode()).thenReturn("ANOTHER_EVALUATOR");
        when(promptVersions.findVersion(
                PROJECT_ID,
                definition.evaluatorCode(),
                versionId
        )).thenReturn(Mono.just(stored));

        assertThatThrownBy(() -> resolver(definition).resolve(
                PROJECT_ID,
                draft(List.of(new EvaluatorSelection(
                        definition.evaluatorCode(),
                        versionId
                ))),
                "publisher"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_VERSION_BINDING_UNAVAILABLE");
    }

    @Test
    void rejectsArchivedEvaluatorBeforeResolvingItsVersion() {
        StoredEvaluatorDefinition definition = definition(
                "ARCHIVED_CHECK",
                "ARCHIVED_CHECK",
                2,
                LifecycleState.ARCHIVED
        );
        UUID versionId = id("archived-version");

        assertThatThrownBy(() -> resolver(definition).resolve(
                PROJECT_ID,
                draft(List.of(new EvaluatorSelection(
                        definition.evaluatorCode(),
                        versionId
                ))),
                "publisher"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_ARCHIVED");
        verify(promptVersions, never()).findVersion(
                PROJECT_ID,
                definition.evaluatorCode(),
                versionId
        );
    }

    @Test
    void rejectsDraftEvaluatorBeforeResolvingItsVersion() {
        StoredEvaluatorDefinition definition = definition(
                "DEFERRED_CHECK",
                "DEFERRED_CHECK",
                1,
                LifecycleState.DRAFT
        );
        UUID versionId = id("deferred-version");

        assertThatThrownBy(() -> resolver(definition).resolve(
                PROJECT_ID,
                draft(List.of(new EvaluatorSelection(
                        definition.evaluatorCode(),
                        versionId
                ))),
                "publisher"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_DEFINITION_NOT_ACTIVE");
        verify(promptVersions, never()).findVersion(
                PROJECT_ID,
                definition.evaluatorCode(),
                versionId
        );
    }

    @Test
    void requiresAtLeastOneExplicitEvaluatorBinding() {
        var resolver = resolver();

        assertThatThrownBy(() -> resolver.resolve(
                PROJECT_ID,
                draft(List.of()),
                "publisher"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PROFILE_EVALUATORS_REQUIRED");
    }

    @Test
    void rejectsVersionWhenItsDefinitionWasNotPersisted() {
        UUID versionId = id("orphan-version");

        assertThatThrownBy(() -> resolver().resolve(
                PROJECT_ID,
                draft(List.of(new EvaluatorSelection(
                        "ORPHAN_CHECK",
                        versionId
                ))),
                "publisher"
        ).block()).isInstanceOf(PushQualityFailure.class)
                .hasMessage("PUSH_EVALUATOR_DEFINITION_BINDING_UNAVAILABLE");
        verify(promptVersions, never()).findVersion(
                PROJECT_ID,
                "ORPHAN_CHECK",
                versionId
        );
    }

    private PushEvaluatorVersionBindingResolver resolver(
            StoredEvaluatorDefinition... definitions
    ) {
        return new PushEvaluatorVersionBindingResolver(
                promptVersions,
                projectId -> Flux.fromArray(definitions)
        );
    }

    private static ProfileDraft draft(List<EvaluatorSelection> selections) {
        ConfigurableProfileForm source = PushProfileCatalogContracts
                .recommendedPreset();
        ConfigurableProfileForm form = new ConfigurableProfileForm(
                source.schemaVersion(),
                source.name(),
                source.description(),
                source.preset(),
                source.scope(),
                source.allowances(),
                selections
        );
        return new ProfileDraft(
                id("draft"),
                PROJECT_ID,
                id("family"),
                DraftStatus.DRAFT,
                1,
                form,
                ValidationState.VALID,
                List.of(),
                "3".repeat(64),
                "publisher",
                NOW,
                "publisher",
                NOW
        );
    }

    private static StoredEvaluatorPromptVersion stored(
            String evaluatorCode,
            UUID versionId
    ) {
        UUID artifactId = id(evaluatorCode + "-artifact");
        PromptProtection protection = new PromptProtection(
                "safety-v1",
                "rubric-v1",
                "4".repeat(64),
                "output-v1",
                "5".repeat(64),
                "model-binding-v1",
                List.of("title", "description"),
                MAX_PROMPT_CHARACTERS,
                PROMPT_TOKEN_BUDGET,
                List.of("RETURN_STRUCTURED_OUTPUT")
        );
        return new StoredEvaluatorPromptVersion(
                PROJECT_ID,
                evaluatorCode,
                2,
                versionId,
                2,
                id(evaluatorCode + "-base"),
                artifactId,
                new StoredEvaluatorPromptArtifact(
                        "pushquality://projects/" + PROJECT_ID
                                + "/evaluator-prompts/" + evaluatorCode
                                + "/" + artifactId,
                        "6".repeat(64),
                        100
                ),
                protection,
                PromptQualityState.NEEDS_CHECK,
                List.of(),
                new ModelBinding(
                        ModelBindingMode.PROJECT_DEFAULT,
                        null,
                        protection.modelBindingVersion()
                ),
                "7".repeat(64),
                true,
                "editor",
                NOW
        );
    }

    private static StoredEvaluatorDefinition definition(
            String evaluatorCode,
            String ignoredImplementationKey,
            long revision,
            LifecycleState lifecycle
    ) {
        boolean archived = lifecycle == LifecycleState.ARCHIVED;
        return new StoredEvaluatorDefinition(
                PROJECT_ID,
                evaluatorCode,
                "GENERAL",
                OwnershipKind.PROJECT,
                lifecycle,
                archived ? LifecycleState.ACTIVE : null,
                "Проверка",
                "Общее определение проверки.",
                revision,
                false,
                false,
                "editor",
                NOW,
                "editor",
                NOW,
                archived ? "editor" : null,
                archived ? NOW : null,
                archived ? "Не используется" : null
        );
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }
}
