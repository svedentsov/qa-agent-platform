package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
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
        assertThat(compiler.validStoredSnapshot(
            mapper.valueToTree(publication)
        )).isTrue();
    }

    @Test
    void verifiesHistoricalStoredJsonBeforeRecoveringFamilyLineage()
        throws Exception {
        var publication = compiler.compile(
            validDraft(),
            Map.of(CODE, exactBinding())
        );
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        ObjectNode stored = mapper.valueToTree(publication);
        ObjectNode historicalEvaluator = (ObjectNode) stored
            .withArray("resolvedEvaluators")
            .get(0);
        historicalEvaluator.remove("familyCode");
        ObjectNode unsigned = stored.deepCopy();
        unsigned.remove("snapshotFingerprint");
        String historicalFingerprint = canonicalDigest(unsigned, mapper);
        stored.put("snapshotFingerprint", historicalFingerprint);

        assertThat(compiler.validStoredSnapshot(stored)).isTrue();
        var restored = mapper.treeToValue(
            stored,
            com.svedentsov.qa.pushquality.domain
                .PushProfilePublicationContracts.PublicationSnapshot.class
        );
        assertThat(restored.resolvedEvaluators())
            .singleElement()
            .extracting(resolved -> resolved.familyCode())
            .isEqualTo("CUSTOM_FAMILY");

        ((ObjectNode) stored.get("form")).put("name", "tampered");
        assertThat(compiler.validStoredSnapshot(stored)).isFalse();
    }

    @Test
    void freezesTypedNumericFormulaAndItsCanonicalDigest() throws Exception {
        var publication = compiler.compile(
            validNumericDraft(),
            Map.of(CODE, exactBinding())
        );

        assertThat(publication.score().scoreFormula()).isNotNull();
        assertThat(publication.score().definitionVersion())
            .isEqualTo(com.svedentsov.qa.pushquality.domain
                .PushNumericScoringContracts.FORMULA_SCHEMA_VERSION);
        assertThat(publication.score().definitionDigest())
            .isEqualTo(publication.score().scoreFormula().formulaDigest());
        assertThat(compiler.thresholds(publication))
            .containsKey("scoreFormula");

        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        var restored = mapper.readValue(
            mapper.writeValueAsBytes(publication),
            com.svedentsov.qa.pushquality.domain
                .PushProfilePublicationContracts.PublicationSnapshot.class
        );
        assertThat(restored).isEqualTo(publication);
        assertThat(compiler.valid(restored)).isTrue();
        assertThat(compiler.validStoredSnapshot(
            mapper.valueToTree(publication)
        )).isTrue();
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
        return draft(form);
    }

    private ProfileDraft validNumericDraft() {
        ConfigurableProfileForm source = PushProfileCatalogContracts
            .recommendedPreset();
        ScoreFormulaDefinition formula = new ScoreFormulaDefinition(
            com.svedentsov.qa.pushquality.domain
                .PushNumericScoringContracts.FORMULA_SCHEMA_VERSION,
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(new EvaluatorWeight(CODE, VERSION_ID, "QUALITY", 100)),
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            new BigDecimal("0.8"),
            List.of(new DisplayBand(
                "QUALITY",
                "Quality",
                BigDecimal.ZERO,
                BigDecimal.ONE,
                "quality-neutral"
            )),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1)
        );
        ConfigurableProfileForm form = new ConfigurableProfileForm(
            source.schemaVersion(),
            "Числовой профиль",
            "Профиль с воспроизводимой формулой.",
            source.preset(),
            source.scope(),
            source.allowances(),
            List.of(new EvaluatorSelection(CODE, VERSION_ID)),
            formula
        );
        return draft(form);
    }

    private ProfileDraft draft(ConfigurableProfileForm form) {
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

    private static String canonicalDigest(
        Object value,
        ObjectMapper sourceMapper
    ) throws Exception {
        ObjectMapper canonical = sourceMapper.copy()
            .configure(
                com.fasterxml.jackson.databind.MapperFeature
                    .SORT_PROPERTIES_ALPHABETICALLY,
                true
            )
            .configure(
                com.fasterxml.jackson.databind.SerializationFeature
                    .ORDER_MAP_ENTRIES_BY_KEYS,
                true
            );
        return java.util.HexFormat.of().formatHex(
            java.security.MessageDigest.getInstance("SHA-256").digest(
                canonical.writeValueAsBytes(canonicalTree(
                    sourceMapper.valueToTree(value),
                    canonical
                ))
            )
        );
    }

    private static com.fasterxml.jackson.databind.JsonNode canonicalTree(
        com.fasterxml.jackson.databind.JsonNode value,
        ObjectMapper mapper
    ) {
        if (value.isObject()) {
            var result = mapper.createObjectNode();
            java.util.stream.StreamSupport.stream(
                    java.util.Spliterators.spliteratorUnknownSize(
                        value.fieldNames(),
                        java.util.Spliterator.ORDERED
                    ),
                    false
                )
                .sorted()
                .forEach(name -> result.set(
                    name,
                    canonicalTree(value.get(name), mapper)
                ));
            return result;
        }
        if (value.isArray()) {
            var result = mapper.createArrayNode();
            value.forEach(item -> result.add(canonicalTree(item, mapper)));
            return result;
        }
        return value.deepCopy();
    }
}
