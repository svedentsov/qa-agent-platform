package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.scoring.PushNumericAuditScoreCalculator;
import com.svedentsov.qa.pushquality.application.scoring.PushNumericRowScoreCalculator;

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
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts
        .ScoreBinding;
import com.svedentsov.qa.pushquality.domain.PushSemanticClusteringContracts
        .RuntimeProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts
        .ClusteringProfile;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts.*;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.*;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts;

import static com.svedentsov.qa.pushquality.domain
        .PushSemanticDuplicateContracts.ANALYSIS_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
        .PushScoreDecisionPolicyContracts.DECISION_POLICY_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.numeric
        .PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION;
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
        assertThat(publication.semanticClustering()).isNull();
        assertThat(compiler.thresholds(publication))
                .doesNotContainKey("semanticClustering");
    }

    @Test
    void freezesConfiguredSemanticClusteringIntoSnapshotAndThresholds()
            throws Exception {
        RuntimeProfile clustering = clusteringProfile();
        PushProfilePublicationCompiler configuredCompiler =
                new PushProfilePublicationCompiler(
                        new ObjectMapper().findAndRegisterModules(),
                        validator,
                        () -> Optional.of(clustering)
                );

        var publication = configuredCompiler.compile(
                validDraft(),
                Map.of(CODE, exactBinding())
        );

        assertThat(publication.semanticClustering()).isEqualTo(clustering);
        assertThat(configuredCompiler.valid(publication)).isTrue();
        assertThat(configuredCompiler.thresholds(publication))
                .containsKey("semanticClustering");
        @SuppressWarnings("unchecked")
        Map<String, Object> thresholds = (Map<String, Object>) configuredCompiler
                .thresholds(publication)
                .get("semanticClustering");
        assertThat(thresholds)
                .containsEntry("enabled", true)
                .containsEntry("profileVersion", "push-semantic-clustering-v1")
                .containsEntry("algorithmVersion", ANALYSIS_VERSION)
                .containsEntry("candidateIndexVersion", "pgvector-hnsw-cosine-v1")
                .containsEntry("embeddingVersion", "mxbai-embed-large:1.0.0")
                .containsEntry("thresholdVersion", "push-near-duplicate-ru-v1")
                .containsEntry("cosineThreshold", 0.82)
                .containsEntry("maxCandidatesPerContent", 32)
                .containsEntry("embeddingModelDigest", "d".repeat(64))
                .containsEntry("normalizationVersion", "push-title-body-nfc-l2-v1")
                .containsEntry("dimensions", 1_024)
                .containsEntry("embeddingBatchSize", 64)
                .containsEntry("candidatePageSize", 2_048)
                .containsEntry("minimumEffectiveVariants", 2.0);

        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        var restored = mapper.readValue(
                mapper.writeValueAsBytes(publication),
                com.svedentsov.qa.pushquality.domain
                        .PushProfilePublicationContracts
                        .PublicationSnapshot.class
        );
        assertThat(restored).isEqualTo(publication);
        assertThat(configuredCompiler.valid(restored)).isTrue();
        assertThat(configuredCompiler.validStoredSnapshot(
                mapper.valueToTree(publication)
        )).isTrue();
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
    void acceptsHistoricalFormFingerprintAfterAdditiveNumericFields()
        throws Exception {
        var publication = compiler.compile(
            validNumericDraft(),
            Map.of(CODE, exactBinding())
        );
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        ObjectNode stored = mapper.valueToTree(publication);
        ObjectNode form = (ObjectNode) stored.path("form");
        form.with("scoreFormula").withArray("groups").forEach(value ->
            ((ObjectNode) value).remove("participatesInCalculation")
        );
        form.with("scoreFormula").withArray("evaluatorWeights")
            .forEach(value ->
                ((ObjectNode) value).remove("participatesInCalculation")
            );
        form.with("decisionPolicy").withArray("floorRules")
            .forEach(value -> {
                ObjectNode rule = (ObjectNode) value;
                rule.remove("operator");
                rule.remove("hardGate");
            });
        stored.put("formFingerprint", "b".repeat(64));
        ObjectNode unsigned = stored.deepCopy();
        unsigned.remove("snapshotFingerprint");
        stored.put("snapshotFingerprint", canonicalDigest(unsigned, mapper));

        assertThat(compiler.validStoredSnapshot(stored)).isTrue();
        var restored = mapper.treeToValue(
            stored,
            com.svedentsov.qa.pushquality.domain
                .PushProfilePublicationContracts.PublicationSnapshot.class
        );
        assertThat(restored.form().scoreFormula().groups())
            .singleElement()
            .extracting(ScoreGroup::participatesInCalculation)
            .isEqualTo(true);
        assertThat(restored.form().scoreFormula().evaluatorWeights())
            .singleElement()
            .extracting(EvaluatorWeight::participatesInCalculation)
            .isEqualTo(true);
    }

    @Test
    void freezesZoneRulesWithTheirOwnDigestAndPreservesTheOriginalPublication() throws Exception {
        var source = validNumericDraft().form();
        var previous = source.scoreFormula();
        var formula = new ScoreFormulaDefinition(previous.schemaVersion(), previous.reducer(), previous.groups(),
            previous.evaluatorWeights(), previous.missingResultPolicy(), previous.minimumCoverage(), List.of(
                new DisplayBand("LOW", "Low", BigDecimal.ZERO, new BigDecimal("0.5"), "danger"),
                new DisplayBand("MEDIUM", "Medium", new BigDecimal("0.5"), new BigDecimal("0.8"), "warning"),
                new DisplayBand("HIGH", "High", new BigDecimal("0.8"), BigDecimal.ONE, "success")),
            previous.roundingPolicy(), previous.scoreBandOverrides());
        var base = source.decisionPolicy();
        var rules = List.of(new ScoreZoneRule(ScoreZoneScope.ROW, ScoreQualityZone.LOW, ScoreZoneAction.BLOCK));
        var changed = new ScoreDecisionPolicy(base.schemaVersion(), base.rowVerdictBands(), base.floorRules(),
            base.incompleteResultAction(), base.batchPolicy(), base.platformHardGatePolicyVersion(), rules);
        var original = compiler.compile(draft(new ConfigurableProfileForm(source.schemaVersion(), source.name(),
            source.description(), source.preset(), source.evaluatorBindings(), formula, base)), Map.of(CODE, exactBinding()));
        var publication = compiler.compile(draft(new ConfigurableProfileForm(source.schemaVersion(), source.name(),
            source.description(), source.preset(), source.evaluatorBindings(), formula, changed)), Map.of(CODE, exactBinding()));
        assertThat(publication.score().decisionPolicy().definition().zoneRules()).isEqualTo(rules);
        assertThat(original.score().decisionPolicy().definition().zoneRules()).isEmpty();
        assertThat(publication.score().scorePolicyDigest()).isNotEqualTo(original.score().scorePolicyDigest());
        assertThat(publication.score().scoreFormula().formulaDigest()).isEqualTo(original.score().scoreFormula().formulaDigest());
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        var restored = mapper.readValue(mapper.writeValueAsBytes(publication),
            com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PublicationSnapshot.class);
        assertThat(restored).isEqualTo(publication);
        assertThat(compiler.valid(restored)).isTrue();
        assertThat(compiler.validStoredSnapshot(mapper.valueToTree(publication))).isTrue();
    }

    @Test
    void verifiesPersistedFormulaBeforeAddingCurrentDomainDefaults() throws Exception {
        ObjectNode stored = snapshotWithoutAddedNumericFields("scoreFormula");

        assertThat(compiler.validStoredSnapshot(stored)).isTrue();
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        ScoreFormulaSnapshot restored = mapper.treeToValue(
            stored.path("score").path("scoreFormula"), ScoreFormulaSnapshot.class
        );
        assertThat(restored.definition().groups().getFirst().participatesInCalculation())
            .isTrue();
        assertThat(restored.definition().evaluatorWeights().getFirst().participatesInCalculation())
            .isTrue();
    }

    @Test
    void verifiesPersistedPolicyBeforeAddingCurrentDomainDefaults() throws Exception {
        ObjectNode stored = snapshotWithoutAddedNumericFields("decisionPolicy");

        assertThat(compiler.validStoredSnapshot(stored)).isTrue();
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        ScoreDecisionPolicySnapshot restored = mapper.treeToValue(
            stored.path("score").path("decisionPolicy"), ScoreDecisionPolicySnapshot.class
        );
        assertThat(restored.definition().zoneRules()).isEmpty();
        assertThat(restored.definition().floorRules()).singleElement().satisfies(rule -> {
            assertThat(rule.operator()).isEqualTo(ScoreThresholdOperator.GREATER_THAN_OR_EQUAL);
            assertThat(rule.hardGate()).isFalse();
        });
    }

    @Test
    void rejectsChangedStoredFormulaEvenWithMatchingFormAndOuterFingerprint() throws Exception {
        ObjectNode stored = snapshotWithoutAddedNumericFields("scoreFormula");
        ObjectNode definition = (ObjectNode) stored.path("score").path("scoreFormula").path("definition");
        definition.put("minimumCoverage", new BigDecimal("0.7"));
        ((ObjectNode) stored.path("form")).set("scoreFormula", definition.deepCopy());
        signOuterSnapshot(stored);

        assertThat(compiler.validStoredSnapshot(stored)).isFalse();
    }

    @Test
    void rejectsChangedStoredPolicyEvenWithMatchingFormAndOuterFingerprint() throws Exception {
        ObjectNode stored = snapshotWithoutAddedNumericFields("decisionPolicy");
        ObjectNode definition = (ObjectNode) stored.path("score").path("decisionPolicy").path("definition");
        ((ObjectNode) definition.path("batchPolicy")).put("minimumScore", new BigDecimal("0.1"));
        ((ObjectNode) stored.path("form")).set("decisionPolicy", definition.deepCopy());
        signOuterSnapshot(stored);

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
            .isEqualTo(com.svedentsov.qa.pushquality.domain.numeric
                .PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION);
        assertThat(publication.score().definitionDigest())
            .isEqualTo(publication.score().scoreFormula().formulaDigest());
        assertThat(publication.score().decisionPolicy()).isNotNull();
        assertThat(publication.score().scorePolicyVersion())
            .isEqualTo(DECISION_POLICY_SCHEMA_VERSION);
        assertThat(publication.score().scorePolicyDigest())
            .isEqualTo(publication.score().decisionPolicy().policyDigest());
        assertThat(compiler.thresholds(publication))
            .containsKeys("scoreFormula", "decisionPolicy");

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
    void capturesR01NumericContractDigests() throws Exception {
        var publication = compiler.compile(
            validNumericDraft(),
            Map.of(CODE, exactBinding())
        );
        var score = publication.score();
        var formulaSnapshot = score.scoreFormula();
        var policySnapshot = score.decisionPolicy();
        var rowSnapshot = PushNumericRowScoreCalculator.calculatePreview(
            formulaSnapshot,
            Map.of(CODE, new BigDecimal("0.73"))
        );
        var auditSnapshot = PushNumericAuditScoreCalculator.calculateAudit(
            formulaSnapshot,
            List.of(new AuditRowScore(
                UUID.fromString("50000000-0000-0000-0000-000000000001"),
                rowSnapshot
            ))
        );
        var preview = new ScoreFormulaPreview(
            com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.FORMULA_PREVIEW_VERSION,
            com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts.FORMULA_ENGINE_VERSION,
            formulaSnapshot.formulaDigest(),
            rowSnapshot.score(),
            rowSnapshot.displayScore(),
            rowSnapshot.bandCode(),
            rowSnapshot.localBandCodes(),
            List.of(),
            rowSnapshot.evaluatorContributions().stream()
                .map(contribution -> new FormulaPreviewEvaluator(
                    contribution.evaluatorCode(),
                    contribution.evaluatorVersionId(),
                    contribution.groupId(),
                    contribution.rawScore(),
                    contribution.effectiveWeight(),
                    contribution.weightedContribution()
                ))
                .toList()
        );
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

        assertThat(canonicalDigest(
            mapper.valueToTree(formulaSnapshot.definition()), mapper
        )).isEqualTo(
            "8802ffe5c33ff997fbdcf0a786c168696980885ec041170faeef973d0d9209a6"
        );
        assertThat(canonicalDigest(
            mapper.valueToTree(policySnapshot.definition()), mapper
        )).isEqualTo(
            "1437d8c3134357bcfdff9094af35c175dd905ab53023bd30c0d2c605a5535a1c"
        );
        assertThat(canonicalDigest(
            mapper.valueToTree(formulaSnapshot), mapper
        )).isEqualTo(
            "4ca3ce2d25ab86c7b3bfb95a798a4f62c6b9ff7856ce98180018b78391eae8b0"
        );
        assertThat(canonicalDigest(
            mapper.valueToTree(policySnapshot), mapper
        )).isEqualTo(
            "17df6984e413535062b74343f89e047eb22054bb7781392549f293abe06eb688"
        );
        assertThat(canonicalDigest(
            mapper.valueToTree(score), mapper
        )).isEqualTo(
            "5987f3a78958393e8d621fc67b62a60651b854c5221b169989eec0000186da9d"
        );
        assertThat(canonicalDigest(
            mapper.valueToTree(preview), mapper
        )).isEqualTo(
            "0dbc018dde136be6eefc1670ae1c465094118b37f1fd3e4a58dbd9b78e6ddce8"
        );
        assertThat(canonicalDigest(
            mapper.valueToTree(rowSnapshot), mapper
        )).isEqualTo(
            "168090e0f4ee452e76196fb71b0025b3c8c21f616fc8da1988664b7b2fd11f05"
        );
        assertThat(canonicalDigest(
            mapper.valueToTree(auditSnapshot), mapper
        )).isEqualTo(
            "35032c2737f2f4b5324b6810f65a84250650adbcd1c95d45583f942386d704ac"
        );
    }

    @Test
    void rejectsScoreBindingWhenPolicyMetadataDoesNotMatchSnapshot() {
        var publication = compiler.compile(
            validNumericDraft(),
            Map.of(CODE, exactBinding())
        );
        ScoreBinding score = publication.score();
        String mismatchedDigest = "0".repeat(64);
        if (mismatchedDigest.equals(score.scorePolicyDigest())) {
            mismatchedDigest = "1".repeat(64);
        }
        String wrongDigest = mismatchedDigest;

        assertThatThrownBy(() -> new ScoreBinding(
            score.definitionVersion(),
            score.definitionDigest(),
            score.reducerVersion(),
            score.formulaCode(),
            score.scorePolicyVersion(),
            wrongDigest,
            score.weights(),
            score.rowThreshold(),
            score.batchThreshold(),
            score.reaction(),
            score.scoreFormula(),
            score.decisionPolicy()
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Score binding decision policy lineage mismatch");
    }

    @Test
    void rejectsPolicyFormTamperingEvenWhenOuterSnapshotFingerprintIsRecomputed()
        throws Exception {
        var publication = compiler.compile(
            validNumericDraft(),
            Map.of(CODE, exactBinding())
        );
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        ObjectNode stored = mapper.valueToTree(publication);
        ((ObjectNode) stored.path("form").path("decisionPolicy")
            .path("batchPolicy"))
            .put("minimumScore", new BigDecimal("0.10"));
        ObjectNode unsigned = stored.deepCopy();
        unsigned.remove("snapshotFingerprint");
        stored.put("snapshotFingerprint", canonicalDigest(unsigned, mapper));

        assertThat(compiler.validStoredSnapshot(stored)).isFalse();
    }

    @Test
    void keepsSelectedEvaluatorOutsideExplicitGroupsAsStandaloneParticipant() {
        UUID outsideVersion = UUID.fromString(
            "20000000-0000-0000-0000-000000000002"
        );
        String outsideCode = "PROJECT_COPY_CHECK";
        ScoreFormulaDefinition formula = new ScoreFormulaDefinition(
            FORMULA_SCHEMA_VERSION,
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup(
                "QUALITY",
                "Quality",
                100,
                0,
                GroupAggregation.AVERAGE,
                true,
                true
            )),
            List.of(new EvaluatorWeight(
                CODE,
                VERSION_ID,
                "QUALITY",
                100,
                EvaluatorAggregation.AVERAGE,
                true,
                true
            )),
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            new BigDecimal("0.8"),
            List.of(new DisplayBand(
                "QUALITY",
                "Quality",
                BigDecimal.ZERO,
                BigDecimal.ONE,
                "quality-neutral"
            )),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1),
            List.of()
        );
        ConfigurableProfileForm source = PushProfileCatalogContracts
            .recommendedPreset();
        ConfigurableProfileForm form = new ConfigurableProfileForm(
            source.schemaVersion(),
            "Числовой профиль с самостоятельной проверкой",
            "Проверка вне явной группы должна влиять на итог.",
            source.preset(),
            List.of(
                new EvaluatorSelection(
                    CODE, VERSION_ID, Map.of(), Map.of(), true
                ),
                new EvaluatorSelection(
                    outsideCode, outsideVersion, Map.of(), Map.of(), true
                )
            ),
            formula,
            decisionPolicy()
        );

        var publication = compiler.compile(
            draft(form),
            Map.of(
                CODE, exactBinding(),
                outsideCode, new EvaluatorVersionBinding(
                    outsideVersion,
                    4,
                    DIGEST,
                    model(),
                    "CUSTOM_FAMILY",
                    8L
                )
            )
        );

        assertThat(publication.form().scoreFormula().groups())
            .extracting(ScoreGroup::groupId)
            .containsExactly("QUALITY");
        assertThat(publication.form().scoreFormula().groups())
            .extracting(ScoreGroup::weight)
            .containsExactly(99);
        assertThat(publication.form().scoreFormula().evaluatorWeights())
            .filteredOn(weight -> weight.evaluatorCode().equals(outsideCode))
            .singleElement()
            .satisfies(weight -> {
                assertThat(weight.groupId()).isNull();
                assertThat(weight.weight()).isEqualTo(1);
            });
        assertThat(publication.score().scoreFormula().definition())
            .isEqualTo(publication.form().scoreFormula());
        assertThat(publication.formFingerprint())
            .isEqualTo(validator.fingerprint(publication.form()));
        assertThat(compiler.valid(publication)).isTrue();
    }

    @Test
    void publishesDisabledGroupSettingsWithoutDispatchingItsEnabledCheck() {
        String pausedCode = "PROJECT_PAUSED_CHECK";
        UUID pausedVersion = UUID.fromString(
            "20000000-0000-0000-0000-000000000004"
        );
        ConfigurableProfileForm baseline = validNumericDraft().form();
        ScoreFormulaDefinition baseFormula = baseline.scoreFormula();
        ScoreFormulaDefinition formula = new ScoreFormulaDefinition(
            baseFormula.schemaVersion(),
            baseFormula.reducer(),
            List.of(
                baseFormula.groups().get(0),
                new ScoreGroup(
                    "PAUSED", "Paused", 25, 1,
                    GroupAggregation.AVERAGE, true, false
                )
            ),
            List.of(
                baseFormula.evaluatorWeights().get(0),
                new EvaluatorWeight(
                    pausedCode, pausedVersion, "PAUSED", 100,
                    EvaluatorAggregation.AVERAGE, true, true
                )
            ),
            baseFormula.missingResultPolicy(),
            baseFormula.minimumCoverage(),
            baseFormula.displayBands(),
            baseFormula.roundingPolicy(),
            baseFormula.scoreBandOverrides()
        );
        ConfigurableProfileForm form = new ConfigurableProfileForm(
            baseline.schemaVersion(), baseline.name(), baseline.description(),
            baseline.preset(),
            List.of(
                baseline.evaluatorBindings().get(0),
                new EvaluatorSelection(
                    pausedCode, pausedVersion, Map.of(), Map.of(), true
                )
            ),
            formula,
            baseline.decisionPolicy()
        );

        var publication = compiler.compile(
            draft(form),
            Map.of(
                CODE, exactBinding(),
                pausedCode, new EvaluatorVersionBinding(
                    pausedVersion, 4, DIGEST, model(), "CUSTOM_FAMILY", 8L
                )
            )
        );

        assertThat(publication.resolvedEvaluators())
            .extracting(resolved -> resolved.evaluatorCode())
            .containsExactly(CODE);
        assertThat(publication.form().evaluatorBindings().get(1).enabled())
            .isTrue();
        assertThat(publication.form().scoreFormula().groups().get(1).enabled())
            .isFalse();
        assertThat(publication.form().scoreFormula().evaluatorWeights().get(1)
            .enabled()).isTrue();
        assertThat(compiler.valid(publication)).isTrue();
    }

    @Test
    void keepsSelectedNonScoringEvaluatorOutsideFormulaWithoutWeight() {
        UUID excludedVersion = UUID.fromString(
            "20000000-0000-0000-0000-000000000003"
        );
        String excludedCode = "PROJECT_REVIEW_CHECK";
        ConfigurableProfileForm source = PushProfileCatalogContracts
            .recommendedPreset();
        ScoreDecisionPolicy baseline = decisionPolicy();
        ScoreDecisionPolicy policy = new ScoreDecisionPolicy(
            baseline.schemaVersion(),
            baseline.rowVerdictBands(),
            List.of(new ScoreFloorRule(
                ScoreFloorScope.EVALUATOR,
                List.of(excludedCode),
                new BigDecimal("0.75"),
                ScoreThresholdOperator.GREATER_THAN_OR_EQUAL,
                ReviewAction.REVIEW,
                true,
                false
            )),
            baseline.incompleteResultAction(),
            baseline.batchPolicy(),
            baseline.platformHardGatePolicyVersion(),
            baseline.zoneRules()
        );
        ConfigurableProfileForm form = new ConfigurableProfileForm(
            source.schemaVersion(),
            "Числовой профиль с неучитываемой проверкой",
            "Проверка запускается отдельно от формулы.",
            source.preset(),
            List.of(
                new EvaluatorSelection(
                    CODE, VERSION_ID, Map.of(), Map.of(), true
                ),
                new EvaluatorSelection(
                    excludedCode, excludedVersion, Map.of(), Map.of(), true
                )
            ),
            validNumericDraft().form().scoreFormula(),
            policy
        );

        var publication = compiler.compile(
            draft(form),
            Map.of(
                CODE, exactBinding(),
                excludedCode, new EvaluatorVersionBinding(
                    excludedVersion,
                    5,
                    DIGEST,
                    model(),
                    "CUSTOM_FAMILY",
                    9L
                )
            )
        );

        assertThat(publication.form().scoreFormula().evaluatorWeights())
            .extracting(EvaluatorWeight::evaluatorCode)
            .containsExactly(CODE);
        assertThat(publication.form().scoreFormula().groups())
            .extracting(ScoreGroup::weight)
            .containsExactly(100);
        assertThat(publication.score().scoreFormula().definition())
            .isEqualTo(publication.form().scoreFormula());
        assertThat(publication.score().decisionPolicy().definition()
            .floorRules())
            .singleElement()
            .satisfies(rule -> {
                assertThat(rule.targets()).containsExactly(excludedCode);
                assertThat(rule.allowAdvisory()).isTrue();
                assertThat(rule.hardGate()).isFalse();
            });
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
                List.of(new EvaluatorSelection(
                    CODE, VERSION_ID, Map.of(), Map.of(), true
                ))
        );
        return draft(form);
    }

    private ObjectNode snapshotWithoutAddedNumericFields(String component) throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        ObjectNode stored = mapper.valueToTree(compiler.compile(
            validNumericDraft(), Map.of(CODE, exactBinding())
        ));
        ObjectNode score = (ObjectNode) stored.path("score");
        ObjectNode nested = (ObjectNode) score.path(component);
        ObjectNode definition = (ObjectNode) nested.path("definition");
        if ("scoreFormula".equals(component)) {
            definition.withArray("groups").forEach(node ->
                ((ObjectNode) node).remove("participatesInCalculation")
            );
            definition.withArray("evaluatorWeights").forEach(node ->
                ((ObjectNode) node).remove("participatesInCalculation")
            );
            String digest = canonicalDigest(definition, mapper);
            nested.put("formulaDigest", digest);
            score.put("definitionDigest", digest);
        } else {
            definition.remove("zoneRules");
            ObjectNode rule = definition.withArray("floorRules").addObject();
            rule.put("scope", "EVALUATOR");
            rule.putArray("targets").add(CODE);
            rule.put("minimumScore", new BigDecimal("0.75"));
            rule.put("onBreach", "REVIEW");
            rule.put("allowAdvisory", false);
            String digest = canonicalDigest(definition, mapper);
            nested.put("policyDigest", digest);
            score.put("scorePolicyDigest", digest);
        }
        ((ObjectNode) stored.path("form")).set(component, definition.deepCopy());
        stored.put("formFingerprint", canonicalDigest(stored.path("form"), mapper));
        signOuterSnapshot(stored);
        return stored;
    }

    private static void signOuterSnapshot(ObjectNode stored) throws Exception {
        ObjectNode unsigned = stored.deepCopy();
        unsigned.remove("snapshotFingerprint");
        stored.put("snapshotFingerprint", canonicalDigest(
            unsigned, new ObjectMapper().findAndRegisterModules()
        ));
    }

    private ProfileDraft validNumericDraft() {
        ConfigurableProfileForm source = PushProfileCatalogContracts
            .recommendedPreset();
        ScoreFormulaDefinition formula = new ScoreFormulaDefinition(
            com.svedentsov.qa.pushquality.domain.numeric
                .PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION,
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0, GroupAggregation.AVERAGE, true, true)),
            List.of(new EvaluatorWeight(CODE, VERSION_ID, "QUALITY", 100, EvaluatorAggregation.AVERAGE, true, true)),
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            new BigDecimal("0.8"),
            List.of(new DisplayBand(
                "QUALITY",
                "Quality",
                BigDecimal.ZERO,
                BigDecimal.ONE,
                "quality-neutral"
            )),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1),
            List.of()
        );
        ConfigurableProfileForm form = new ConfigurableProfileForm(
            source.schemaVersion(),
            "Числовой профиль",
            "Профиль с воспроизводимой формулой.",
            source.preset(),
            List.of(new EvaluatorSelection(
                CODE, VERSION_ID, Map.of(), Map.of(), true
            )),
            formula,
            decisionPolicy()
        );
        return draft(form);
    }

    private static ScoreDecisionPolicy decisionPolicy() {
        return new ScoreDecisionPolicy(
            DECISION_POLICY_SCHEMA_VERSION,
            List.of(
                new RowVerdictBand(
                    ScoreDecisionVerdict.REVIEW,
                    BigDecimal.ZERO,
                    new BigDecimal("0.65"),
                    null
                ),
                new RowVerdictBand(
                    ScoreDecisionVerdict.WARN,
                    new BigDecimal("0.65"),
                    new BigDecimal("0.80"),
                    null
                ),
                new RowVerdictBand(
                    ScoreDecisionVerdict.PASS,
                    new BigDecimal("0.80"),
                    null,
                    BigDecimal.ONE
                )
            ),
            List.of(),
            ReviewAction.REVIEW,
            new BatchDecisionPolicy(
                true,
                com.svedentsov.qa.pushquality.domain
                    .PushEvaluationAggregationContracts.Verdict.REVIEW,
                com.svedentsov.qa.pushquality.domain
                    .PushEvaluationAggregationContracts.Verdict.REVIEW,
                BigDecimal.ZERO,
                com.svedentsov.qa.pushquality.domain
                    .PushEvaluationAggregationContracts.Verdict.REVIEW
            ),
            com.svedentsov.qa.pushquality.domain
                .PushEvaluationAggregationContracts.HARD_GATE_POLICY_VERSION,
            List.of()
        );
    }

    private ProfileDraft draft(ConfigurableProfileForm form) {
        Instant now = Instant.parse("2026-08-05T08:00:00Z");
        return new ProfileDraft(
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                PROJECT_ID,
                UUID.fromString("40000000-0000-0000-0000-000000000001"),
                null,
                null,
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

    private static RuntimeProfile clusteringProfile() {
        return new RuntimeProfile(
                "push-semantic-clustering-v1",
                new ClusteringProfile(
                        ANALYSIS_VERSION,
                        "pgvector-hnsw-cosine-v1",
                        "mxbai-embed-large:1.0.0",
                        "push-near-duplicate-ru-v1",
                        0.82,
                        32
                ),
                "d".repeat(64),
                "push-title-body-nfc-l2-v1",
                1_024,
                64,
                2_048,
                2.0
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
