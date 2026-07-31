package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.CalibrationManifest;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.CalibrationSplit;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.OracleExpectation;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.OracleScenario;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Generates the frozen synthetic corpus from deterministic scenario templates.
 */
@Component
public final class PushSemanticCalibrationCorpusGenerator {

    public static final String CORPUS_VERSION =
            "push-semantic-ru-oracle-corpus-v5";
    public static final String GENERATOR_VERSION =
            "push-semantic-calibration-generator-v5";
    public static final String ACCEPTANCE_POLICY_VERSION =
            "push-semantic-one-shot-acceptance-v1";
    public static final long SEED = 1_337_021L;
    public static final int DEVELOPMENT_CASES = 200;
    public static final int HELD_OUT_CASES = 600;
    public static final String PRIVACY_CLASSIFICATION =
            "SYNTHETIC_NO_RECIPIENT_DATA";

    private final PushSemanticCalibrationOracle oracle;

    public PushSemanticCalibrationCorpusGenerator(
            PushSemanticCalibrationOracle oracle
    ) {
        this.oracle = Objects.requireNonNull(oracle, "oracle");
    }

    public PushSemanticCalibrationCorpus generate() {
        List<CalibrationCase> cases = new ArrayList<>(
                DEVELOPMENT_CASES + HELD_OUT_CASES
        );
        generateDevelopment(cases);
        generateHeldOut(cases);
        List<CalibrationCase> frozen = List.copyOf(cases);
        String inputDigest = PushSemanticCanonicalTreeDigest.digest(
                "push-semantic-calibration-inputs-v1",
                frozen.stream().map(
                        PushSemanticCalibrationCorpusGenerator
                                ::inputTree
                ).toList()
        );
        String expectedDigest = PushSemanticCanonicalTreeDigest.digest(
                "push-semantic-calibration-expected-v1",
                frozen.stream().map(
                        PushSemanticCalibrationCorpusGenerator
                                ::expectedTree
                ).toList()
        );
        Map<String, Object> manifestTree = new LinkedHashMap<>();
        manifestTree.put("corpusVersion", CORPUS_VERSION);
        manifestTree.put("generatorVersion", GENERATOR_VERSION);
        manifestTree.put(
                "oracleVersion",
                PushSemanticCalibrationOracle.VERSION
        );
        manifestTree.put("seed", SEED);
        manifestTree.put("locale", "ru-RU");
        manifestTree.put(
                "modelCapabilityProfileVersion",
                PushSemanticOllamaCapabilityProbe.PROFILE_VERSION
        );
        manifestTree.put(
                "rubricRegistryVersion",
                PushSemanticRubricContracts.REGISTRY_VERSION
        );
        manifestTree.put(
                "privacyClassification",
                PRIVACY_CLASSIFICATION
        );
        manifestTree.put(
                "templateCatalogVersion",
                PushSemanticCalibrationFreshAcceptanceCatalog.VERSION
        );
        manifestTree.put(
                "splitPolicyVersion",
                PushSemanticCalibrationFreshAcceptanceCatalog
                        .SPLIT_POLICY_VERSION
        );
        manifestTree.put(
                "acceptancePolicyVersion",
                ACCEPTANCE_POLICY_VERSION
        );
        manifestTree.put("totalCaseCount", frozen.size());
        manifestTree.put(
                "developmentCaseCount",
                DEVELOPMENT_CASES
        );
        manifestTree.put("heldOutCaseCount", HELD_OUT_CASES);
        int developmentFamilyCount =
                PushSemanticCalibrationTemplateCatalog.familyCount(
                        CalibrationSplit.DEVELOPMENT
                );
        int heldOutFamilyCount =
                PushSemanticCalibrationFreshAcceptanceCatalog
                        .familyCount();
        String templateFamilyDigest =
                PushSemanticCalibrationFreshAcceptanceCatalog
                        .familyDigest();
        String structuralFingerprintDigest =
                PushSemanticCalibrationFreshAcceptanceCatalog
                        .structuralFingerprintDigest();
        manifestTree.put(
                "developmentTemplateFamilyCount",
                developmentFamilyCount
        );
        manifestTree.put(
                "heldOutTemplateFamilyCount",
                heldOutFamilyCount
        );
        manifestTree.put(
                "templateFamilyDigest",
                templateFamilyDigest
        );
        manifestTree.put(
                "structuralFingerprintDigest",
                structuralFingerprintDigest
        );
        manifestTree.put("inputDigest", inputDigest);
        manifestTree.put("expectedOutputDigest", expectedDigest);
        String manifestDigest = PushSemanticCanonicalTreeDigest.digest(
                "push-semantic-calibration-manifest-v1",
                manifestTree
        );
        return new PushSemanticCalibrationCorpus(
                new CalibrationManifest(
                        CORPUS_VERSION,
                        GENERATOR_VERSION,
                        PushSemanticCalibrationOracle.VERSION,
                        SEED,
                        "ru-RU",
                        PushSemanticOllamaCapabilityProbe
                                .PROFILE_VERSION,
                        PushSemanticRubricContracts.REGISTRY_VERSION,
                        PRIVACY_CLASSIFICATION,
                        PushSemanticCalibrationFreshAcceptanceCatalog
                                .VERSION,
                        PushSemanticCalibrationFreshAcceptanceCatalog
                                .SPLIT_POLICY_VERSION,
                        ACCEPTANCE_POLICY_VERSION,
                        frozen.size(),
                        DEVELOPMENT_CASES,
                        HELD_OUT_CASES,
                        developmentFamilyCount,
                        heldOutFamilyCount,
                        templateFamilyDigest,
                        structuralFingerprintDigest,
                        inputDigest,
                        expectedDigest,
                        manifestDigest
                ),
                frozen
        );
    }

    private void generateDevelopment(
            List<CalibrationCase> target
    ) {
        OracleScenario[] scenarios = OracleScenario.values();
        EnumMap<OracleScenario, Integer> scenarioOrdinals =
                new EnumMap<>(OracleScenario.class);
        for (int index = 0; index < DEVELOPMENT_CASES; index++) {
            OracleScenario scenario =
                    scenarios[(int) ((index + SEED)
                            % scenarios.length)];
            int scenarioOrdinal = scenarioOrdinals.merge(
                    scenario,
                    1,
                    Integer::sum
            );
            target.add(generateCase(
                    CalibrationSplit.DEVELOPMENT,
                    scenario,
                    scenarioOrdinal,
                    index + 1
            ));
        }
    }

    private void generateHeldOut(
            List<CalibrationCase> target
    ) {
        List<OracleScenario> schedule = new ArrayList<>();
        for (OracleScenario scenario : OracleScenario.values()) {
            for (int index = 0; index < 50; index++) {
                schedule.add(scenario);
            }
        }
        schedule.sort(Comparator.comparingInt(scenario ->
                stableOrder(scenario, SEED)));
        EnumMap<OracleScenario, Integer> scenarioOrdinals =
                new EnumMap<>(OracleScenario.class);
        for (int index = 0; index < schedule.size(); index++) {
            OracleScenario scenario = schedule.get(index);
            int scenarioOrdinal = scenarioOrdinals.merge(
                    scenario,
                    1,
                    Integer::sum
            );
            target.add(generateCase(
                    CalibrationSplit.HELD_OUT,
                    scenario,
                    scenarioOrdinal,
                    DEVELOPMENT_CASES + index + 1
            ));
        }
    }

    private CalibrationCase generateCase(
            CalibrationSplit split,
            OracleScenario scenario,
            int splitOrdinal,
            int globalOrdinal
    ) {
        String caseId = "cal-" + String.format(
                java.util.Locale.ROOT,
                "%04d",
                globalOrdinal
        );
        PushSemanticCalibrationTemplateCatalog.GeneratedMessage text =
                split == CalibrationSplit.HELD_OUT
                        ? PushSemanticCalibrationFreshAcceptanceCatalog
                        .generate(scenario, splitOrdinal)
                        : PushSemanticCalibrationTemplateCatalog.generate(
                                split,
                                scenario,
                                splitOrdinal
                        );
        String contentHash = PushSemanticCanonicalTreeDigest.digest(
                "push-semantic-calibration-content-v1",
                Map.of(
                        "title",
                        text.title(),
                        "description",
                        text.description()
                )
        );
        SemanticContentItem item = new SemanticContentItem(
                caseId,
                contentHash,
                "ru-RU",
                campaignType(scenario),
                "android-v1",
                text.title(),
                text.description(),
                PushSemanticDeterministicSignalEnricher.enrich(
                        List.of(),
                        "ru-RU",
                        text.title(),
                        text.description()
                )
        );
        OracleExpectation expected = oracle.evaluate(scenario, item);
        return new CalibrationCase(
                caseId,
                text.templateFamilyId(),
                text.templateFamilyId(),
                text.structuralFingerprint(),
                split,
                scenario,
                item,
                expected
        );
    }

    private static String campaignType(OracleScenario scenario) {
        return switch (scenario) {
            case HARD_NEGATIVE_SERVICE -> "SERVICE";
            default -> "PROMO";
        };
    }

    private static int stableOrder(
            OracleScenario scenario,
            long seed
    ) {
        return Integer.rotateLeft(
                scenario.name().hashCode() ^ Long.hashCode(seed),
                scenario.ordinal()
        );
    }

    private static Map<String, Object> inputTree(
            CalibrationCase value
    ) {
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("caseId", value.caseId());
        tree.put("templateClusterId", value.templateClusterId());
        tree.put("templateFamilyId", value.templateFamilyId());
        tree.put(
                "structuralFingerprint",
                value.structuralFingerprint()
        );
        tree.put("split", value.split().name());
        tree.put("scenario", value.scenario().name());
        tree.put("itemRef", value.item().itemRef());
        tree.put("contentHash", value.item().contentHash());
        tree.put("locale", value.item().locale());
        tree.put("campaignType", value.item().campaignType());
        tree.put(
                "platformProfileVersion",
                value.item().platformProfileVersion()
        );
        tree.put("title", value.item().title());
        tree.put("description", value.item().description());
        return tree;
    }

    private static Map<String, Object> expectedTree(
            CalibrationCase value
    ) {
        OracleExpectation expected = value.expected();
        Map<String, Object> tree = new LinkedHashMap<>();
        tree.put("caseId", value.caseId());
        tree.put("status", expected.status().name());
        tree.put(
                "claimTypes",
                expected.claimTypes().stream().sorted().toList()
        );
        tree.put(
                "languageRules",
                expected.languageRules().stream()
                        .map(Enum::name).sorted().toList()
        );
        tree.put(
                "toneCategories",
                expected.toneCategories().stream()
                        .map(Enum::name).sorted().toList()
        );
        tree.put(
                "primaryEvidence",
                expected.primaryEvidence() == null
                        ? null
                        : Map.of(
                        "field",
                        expected.primaryEvidence().field().name(),
                        "startCodePoint",
                        expected.primaryEvidence().startCodePoint(),
                        "endCodePoint",
                        expected.primaryEvidence().endCodePoint(),
                        "excerpt",
                        expected.primaryEvidence().excerpt()
                )
        );
        tree.put(
                "verificationDecision",
                expected.verificationDecision() == null
                        ? null
                        : expected.verificationDecision().name()
        );
        tree.put(
                "remediationAction",
                expected.remediationAction() == null
                        ? null
                        : expected.remediationAction().name()
        );
        tree.put(
                "remediationStatus",
                expected.remediationStatus().name()
        );
        tree.put("hardNegative", expected.hardNegative());
        tree.put("ambiguousOrOod", expected.ambiguousOrOod());
        tree.put("releaseAffecting", expected.releaseAffecting());
        return tree;
    }

}
