package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .EvaluatorVersionBinding;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProfilePublicationCompilerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final String CODE = "PROJECT_SENTIMENT_CHECK";
    private static final String DIGEST = "a".repeat(64);

    private final PushProfileDraftValidator validator =
            new PushProfileDraftValidator(
                    new ObjectMapper().findAndRegisterModules()
            );
    private final PushProfilePublicationCompiler compiler =
            new PushProfilePublicationCompiler(
                    new ObjectMapper().findAndRegisterModules(),
                    validator
            );

    @Test
    void publishesTheExactStoredDefinitionAndPromptVersion() {
        EvaluatorVersionBinding binding = exactBinding();

        var publication = compiler.compile(
                validDraft(),
                Map.of(CODE, binding)
        );

        assertThat(publication.policy().policyId())
                .isEqualTo("stored-evaluator-profile");
        assertThat(publication.resolvedEvaluators())
                .singleElement()
                .satisfies(resolved -> {
                    assertThat(resolved.evaluatorCode()).isEqualTo(CODE);
                    assertThat(resolved.versionBinding().evaluatorVersionId())
                            .isEqualTo(VERSION_ID);
                    assertThat(resolved.versionBinding().familyCode())
                            .isEqualTo("CUSTOM_FAMILY");
                    assertThat(resolved.familyCode())
                            .isEqualTo("CUSTOM_FAMILY");
                    assertThat(resolved.versionBinding().definitionRevision())
                            .isEqualTo(7);
                });
        assertThat(compiler.valid(publication)).isTrue();
    }

    @Test
    void publicationSnapshotRemainsValidAfterDatabaseJsonRoundTrip()
            throws Exception {
        var publication = compiler.compile(
                validDraft(),
                Map.of(CODE, exactBinding())
        );
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

        var restored = mapper.readValue(
                mapper.writeValueAsBytes(publication),
                com.svedentsov.qa.pushquality.domain
                        .PushProfilePublicationContracts
                        .PublicationSnapshot.class
        );

        assertThat(restored).isEqualTo(publication);
        assertThat(compiler.valid(restored)).isTrue();
    }

    @Test
    void rejectsVersionThatDoesNotCarryItsStoredDefinitionIdentity() {
        EvaluatorVersionBinding incomplete = new EvaluatorVersionBinding(
                VERSION_ID,
                3,
                DIGEST,
                model()
        );

        assertThatThrownBy(() -> compiler.compile(
                validDraft(),
                Map.of(CODE, incomplete)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exact stored definition");
    }

    @Test
    void rejectsBindingForAnEvaluatorNotSelectedByTheDraft() {
        assertThatThrownBy(() -> compiler.compile(
                validDraft(),
                Map.of("ANOTHER_CHECK", exactBinding())
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Evaluator version pins must match exact selection");
    }

    private ProfileDraft validDraft() {
        ConfigurableProfileForm source = PushProfileCatalogContracts
                .recommendedPreset();
        ConfigurableProfileForm form = new ConfigurableProfileForm(
                source.schemaVersion(),
                "Профиль с проектной проверкой",
                "Точная версия одной проверки.",
                source.preset(),
                source.scope(),
                source.allowances(),
                List.of(new EvaluatorSelection(CODE, VERSION_ID))
        );
        Instant now = Instant.parse("2026-08-05T08:00:00Z");
        return new ProfileDraft(
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                PROJECT_ID,
                UUID.fromString("40000000-0000-0000-0000-000000000001"),
                DraftStatus.DRAFT,
                1,
                form,
                ValidationState.VALID,
                List.of(),
                validator.fingerprint(form),
                "user-id",
                now,
                "user-id",
                now
        );
    }

    private static EvaluatorVersionBinding exactBinding() {
        return new EvaluatorVersionBinding(
                VERSION_ID,
                3,
                DIGEST,
                model(),
                "CUSTOM_FAMILY",
                7L
        );
    }

    private static ModelBinding model() {
        return new ModelBinding(
                ModelBindingMode.PROJECT_DEFAULT,
                null,
                "model-binding-v1"
        );
    }
}
