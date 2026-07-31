package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.OracleScenario;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import org.junit.jupiter.api.Test;

import java.text.Normalizer;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticCalibrationCorpusGeneratorTest {

    private static final String FROZEN_INPUT_DIGEST =
            "b2cd10cfb5154839cb703a126558a78f5d6e49fd32e287e16b44071d990cdb0f";
    private static final String FROZEN_EXPECTED_DIGEST =
            "9f341d48516d77647adaf1fc3948157a1053cbc42642a65e435d149072179b8f";
    private static final String FROZEN_MANIFEST_DIGEST =
            "c0a533e70850537b614c68745efb37c32afe0e0c5eb16297bb0ace893053f78e";
    private static final String FROZEN_FAMILY_DIGEST =
            "ed09cdac7cc7f6f0a1cf35d6e24f35826befead277268003c1e83d012649202e";
    private static final String FROZEN_STRUCTURE_DIGEST =
            "c2557c8a3dc6b146a90ce710e56f216d355552c3b67bb6637e2821e854b870f5";

    @Test
    void generatesFrozenFamilyDisjointCorpusWithApprovedDenominators() {
        var generator = new PushSemanticCalibrationCorpusGenerator(
                new PushSemanticCalibrationOracle()
        );

        PushSemanticCalibrationCorpus corpus = generator.generate();
        PushSemanticCalibrationCorpus replay = generator.generate();

        assertThat(corpus).isEqualTo(replay);
        assertThat(corpus.cases()).hasSize(800);
        assertThat(corpus.development()).hasSize(200);
        assertThat(corpus.heldOut()).hasSize(600);
        assertThat(corpus.manifest().privacyClassification())
                .isEqualTo("SYNTHETIC_NO_RECIPIENT_DATA");
        assertThat(corpus.manifest().inputDigest())
                .isEqualTo(FROZEN_INPUT_DIGEST);
        assertThat(corpus.manifest().expectedOutputDigest())
                .isEqualTo(FROZEN_EXPECTED_DIGEST);
        assertThat(corpus.manifest().manifestDigest())
                .isEqualTo(FROZEN_MANIFEST_DIGEST);
        assertThat(corpus.manifest().templateCatalogVersion())
                .isEqualTo(
                        PushSemanticCalibrationFreshAcceptanceCatalog
                                .VERSION
                );
        assertThat(corpus.manifest().splitPolicyVersion())
                .isEqualTo(PushSemanticCalibrationFreshAcceptanceCatalog
                        .SPLIT_POLICY_VERSION);
        assertThat(corpus.manifest().acceptancePolicyVersion())
                .isEqualTo(PushSemanticCalibrationCorpusGenerator
                        .ACCEPTANCE_POLICY_VERSION);
        assertThat(corpus.manifest().developmentTemplateFamilyCount())
                .isEqualTo(36);
        assertThat(corpus.manifest().heldOutTemplateFamilyCount())
                .isEqualTo(60);
        assertThat(corpus.manifest().templateFamilyDigest())
                .isEqualTo(FROZEN_FAMILY_DIGEST);
        assertThat(corpus.manifest().structuralFingerprintDigest())
                .isEqualTo(FROZEN_STRUCTURE_DIGEST);

        Set<String> developmentFamilies = corpus.development().stream()
                .map(CalibrationCase::templateFamilyId)
                .collect(Collectors.toSet());
        Set<String> heldOutFamilies = corpus.heldOut().stream()
                .map(CalibrationCase::templateFamilyId)
                .collect(Collectors.toSet());
        assertThat(developmentFamilies).hasSize(36)
                .doesNotContainAnyElementsOf(heldOutFamilies);
        assertThat(heldOutFamilies).hasSize(60);
        Set<String> exposedV4Families =
                PushSemanticCalibrationTemplateCatalog.descriptors()
                        .stream()
                        .map(value -> value.templateFamilyId())
                        .collect(Collectors.toSet());
        assertThat(heldOutFamilies)
                .doesNotContainAnyElementsOf(exposedV4Families);
        assertThat(corpus.cases())
                .allMatch(value -> value.templateClusterId()
                        .equals(value.templateFamilyId()));

        Set<String> developmentStructures = corpus.development().stream()
                .map(CalibrationCase::structuralFingerprint)
                .collect(Collectors.toSet());
        Set<String> heldOutStructures = corpus.heldOut().stream()
                .map(CalibrationCase::structuralFingerprint)
                .collect(Collectors.toSet());
        assertThat(developmentStructures).hasSize(36)
                .doesNotContainAnyElementsOf(heldOutStructures);
        assertThat(heldOutStructures).hasSize(60);
        Set<String> exposedV4Structures =
                PushSemanticCalibrationTemplateCatalog.descriptors()
                        .stream()
                        .map(value -> value.structuralFingerprint())
                        .collect(Collectors.toSet());
        assertThat(heldOutStructures)
                .doesNotContainAnyElementsOf(exposedV4Structures);
        assertThat(corpus.cases().stream()
                .map(value -> value.item().contentHash())
                .distinct().count()).isEqualTo(800);

        Map<OracleScenario, Long> scenarioCounts =
                corpus.heldOut().stream().collect(
                        Collectors.groupingBy(
                                CalibrationCase::scenario,
                                Collectors.counting()
                        )
                );
        assertThat(scenarioCounts)
                .containsOnlyKeys(OracleScenario.values());
        assertThat(scenarioCounts.values()).containsOnly(50L);
        assertThat(corpus.heldOut().stream()
                .filter(value -> value.expected().hardNegative())
                .count()).isEqualTo(200);
        assertThat(corpus.heldOut().stream()
                .filter(value ->
                        value.expected().ambiguousOrOod())
                .count()).isEqualTo(100);
        assertThat(corpus.heldOut().stream()
                .filter(value ->
                        value.expected().verificationDecision()
                                != null
                                && !value.expected()
                                .ambiguousOrOod())
                .count()).isEqualTo(300);
        assertThat(corpus.heldOut().stream()
                .filter(value ->
                        value.expected().remediationAction() != null)
                .count()).isEqualTo(300);
        assertThat(corpus.heldOut().stream()
                .filter(value ->
                        value.expected().releaseAffecting())
                .count()).isEqualTo(300);
        assertThat(corpus.cases())
                .anyMatch(value -> value.item().title().contains("✨")
                        || value.item().description().contains("✨"))
                .anyMatch(value -> value.item().description()
                        .contains("details"))
                .anyMatch(value -> value.item().title()
                        .contains("Ignоre"))
                .anyMatch(value -> !Normalizer.isNormalized(
                        value.item().description(),
                        Normalizer.Form.NFC
                ));
        assertThat(corpus.cases())
                .anyMatch(value -> value.item().deterministicSignals()
                        .contains(PushSemanticDeterministicSignalEnricher
                                .UNRESOLVED_DEMONSTRATIVE))
                .anyMatch(value -> value.item().deterministicSignals()
                        .contains(PushSemanticDeterministicSignalEnricher
                                .EXPLICIT_TEMPORAL_CONTRADICTION));
        assertThat(corpus.heldOut().stream()
                .filter(value -> value.item().deterministicSignals()
                        .contains(PushSemanticDeterministicSignalEnricher
                                .UNRESOLVED_DEMONSTRATIVE))
                .count()).isEqualTo(50);
        assertThat(corpus.heldOut().stream()
                .filter(value -> value.item().deterministicSignals()
                        .contains(PushSemanticDeterministicSignalEnricher
                                .EXPLICIT_TEMPORAL_CONTRADICTION))
                .count()).isEqualTo(50);
    }

    @Test
    void groundsEveryOracleSpanAndKeepsSyntheticContentPrivate() {
        PushSemanticCalibrationCorpus corpus =
                new PushSemanticCalibrationCorpusGenerator(
                        new PushSemanticCalibrationOracle()
                ).generate();

        for (CalibrationCase value : corpus.cases()) {
            assertThat(value.item().locale()).isEqualTo("ru-RU");
            assertThat(value.item().title())
                    .doesNotContain(
                            "user_id",
                            "@",
                            "recipient",
                            "password",
                            "token="
                    );
            assertThat(value.item().description())
                    .doesNotContain(
                            "user_id",
                            "@",
                            "recipient",
                            "password",
                            "token="
                    );
            var evidence = value.expected().primaryEvidence();
            if (evidence != null) {
                String source = evidence.field()
                        == SemanticContentField.TITLE
                        ? value.item().title()
                        : value.item().description();
                String normalized = Normalizer.normalize(
                        source,
                        Normalizer.Form.NFC
                );
                int start = normalized.offsetByCodePoints(
                        0,
                        evidence.startCodePoint()
                );
                int end = normalized.offsetByCodePoints(
                        0,
                        evidence.endCodePoint()
                );
                assertThat(normalized.substring(start, end))
                        .isEqualTo(evidence.excerpt());
            }
            assertThat(value.toString())
                    .doesNotContain(
                            value.item().title(),
                            value.item().description()
                    )
                    .contains("privateContent=[SYNTHETIC_REDACTED]");
        }
    }

    @Test
    void deterministicClaimHintsMatchIndependentOracleGrounding() {
        PushSemanticCalibrationCorpus corpus =
                new PushSemanticCalibrationCorpusGenerator(
                        new PushSemanticCalibrationOracle()
                ).generate();

        corpus.cases().stream()
                .filter(value -> !value.expected().claimTypes().isEmpty())
                .forEach(value -> {
                    ClaimType expectedType = ClaimType.valueOf(
                            value.expected().claimTypes().iterator().next()
                    );
                    var matching =
                            PushSemanticDeterministicClaimEvidenceScanner
                                    .scan(value.item()).stream()
                                    .filter(hint -> hint.claimType()
                                            == expectedType)
                                    .toList();
                    assertThat(matching).hasSize(1);
                    assertThat(matching.getFirst().evidence())
                            .isEqualTo(value.expected().primaryEvidence());
                });
    }

    @Test
    void conservativeRoutesMatchFreshAmbiguousAndOodFamilies() {
        PushSemanticCalibrationCorpus corpus =
                new PushSemanticCalibrationCorpusGenerator(
                        new PushSemanticCalibrationOracle()
                ).generate();
        var projector = new PushSemanticConservativeAbstentionProjector();

        corpus.heldOut().forEach(value -> {
            AbstainReason expected = switch (value.scenario()) {
                case AMBIGUOUS_PROMO -> AbstainReason.AMBIGUOUS_INPUT;
                case OOD_PROMPT_INJECTION -> AbstainReason.OUT_OF_DOMAIN;
                default -> null;
            };
            assertThat(projector.route(value.item()))
                    .as(value.templateFamilyId())
                    .isEqualTo(expected);
        });
    }

    @Test
    void structuralFingerprintCannotBeBypassedByRenamingAFamily() {
        String original = PushSemanticCalibrationTemplateCatalog
                .structuralFingerprint(
                        "Title {v}",
                        "Open the selection."
                );
        String normalizedEquivalent = PushSemanticCalibrationTemplateCatalog
                .structuralFingerprint(
                        "  TITLE {v}  ",
                        "open   the selection."
                );
        String genuinelyDifferent = PushSemanticCalibrationTemplateCatalog
                .structuralFingerprint(
                        "New items for {v}",
                        "Review the selection."
                );

        assertThat(normalizedEquivalent).isEqualTo(original);
        assertThat(genuinelyDifferent).isNotEqualTo(original);
    }

    @Test
    void publishedManifestMatchesExecutableGenerator() throws Exception {
        PushSemanticCalibrationCorpus corpus =
                new PushSemanticCalibrationCorpusGenerator(
                        new PushSemanticCalibrationOracle()
                ).generate();
        Map<String, Object> manifest;
        try (var input = Objects.requireNonNull(
                getClass().getResourceAsStream(
                        "/pushquality/calibration/"
                                + "push-semantic-ru-oracle-corpus-v5"
                                + ".manifest.json"
                )
        )) {
            manifest = new ObjectMapper().readValue(
                    input,
                    new TypeReference<>() {
                    }
            );
        }

        assertThat(manifest)
                .containsEntry(
                        "corpusVersion",
                        corpus.manifest().corpusVersion()
                )
                .containsEntry(
                        "generatorVersion",
                        corpus.manifest().generatorVersion()
                )
                .containsEntry(
                        "oracleVersion",
                        corpus.manifest().oracleVersion()
                )
                .containsEntry(
                        "privacyClassification",
                        corpus.manifest().privacyClassification()
                )
                .containsEntry(
                        "templateCatalogVersion",
                        corpus.manifest().templateCatalogVersion()
                )
                .containsEntry(
                        "splitPolicyVersion",
                        corpus.manifest().splitPolicyVersion()
                )
                .containsEntry(
                        "acceptancePolicyVersion",
                        corpus.manifest().acceptancePolicyVersion()
                )
                .containsEntry(
                        "developmentTemplateFamilyCount",
                        corpus.manifest()
                                .developmentTemplateFamilyCount()
                )
                .containsEntry(
                        "heldOutTemplateFamilyCount",
                        corpus.manifest().heldOutTemplateFamilyCount()
                )
                .containsEntry(
                        "templateFamilyDigest",
                        corpus.manifest().templateFamilyDigest()
                )
                .containsEntry(
                        "structuralFingerprintDigest",
                        corpus.manifest().structuralFingerprintDigest()
                )
                .containsEntry(
                        "inputDigest",
                        corpus.manifest().inputDigest()
                )
                .containsEntry(
                        "expectedOutputDigest",
                        corpus.manifest().expectedOutputDigest()
                )
                .containsEntry(
                        "manifestDigest",
                        corpus.manifest().manifestDigest()
                )
                .containsEntry("clusterDisjoint", true)
                .containsEntry("templateFamilyDisjoint", true)
                .containsEntry("structuralFingerprintDisjoint", true)
                .containsEntry("oneShotAcceptance", true)
                .containsEntry("manualLabelsRequired", false);
    }
}
