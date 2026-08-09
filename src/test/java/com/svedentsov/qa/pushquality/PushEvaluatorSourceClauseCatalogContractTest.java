package com.svedentsov.qa.pushquality;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorSourceClauseCatalogContractTest {

    private static final String RESOURCE =
            "/pushquality/evaluators/bootstrap/ru-v1/"
                    + "tov-source-clause-catalog-ru-v1.json";
    private static final String SOURCE_SHA256 =
            "46f86895a8e7bb6d0d26f0b279b44163"
                    + "f707307c4b88691086c842489fa5032d";
    private static final String COVERAGE_SHA256 =
            "fc88acfc6e878c6573e3f9ea3e5a0eb7"
                    + "8f4c8753c2bfa3b6d98c342bb793eb66";
    private static final Set<String> STATUSES = Set.of(
            "RULE_MAPPED",
            "ADVISORY_ONLY",
            "DEFERRED",
            "CONFLICT",
            "SOURCE_GAP"
    );
    private static final Set<String> MECHANISMS = Set.of(
            "D",
            "S",
            "H",
            "R"
    );
    private static final Set<String> EXPECTED_RULE_CODES = Set.of(
            "TOV_TITLE_LENGTH",
            "TOV_SUBTITLE_LENGTH_STANDARD",
            "TOV_SUBTITLE_LENGTH_EXTENDED",
            "TOV_FORMAT_FIT",
            "TOV_INFORMATION_ORDER",
            "TOV_RELATIVE_LENGTH",
            "TOV_POLITE_YOU",
            "TOV_SIMPLE_LANGUAGE",
            "TOV_CONCISE_STYLE",
            "TOV_FRIENDLY_TONE",
            "TOV_USER_BENEFIT",
            "TOV_UNFAMILIAR_EXPLANATION",
            "TOV_NO_DECEPTION",
            "TOV_QUESTION_MARK",
            "TOV_EXCLAMATION",
            "TOV_WORD_REPETITION",
            "TOV_PART_INDEPENDENCE",
            "TOV_PROMO_HYPE",
            "TOV_PROMO_SUPERLATIVE",
            "TOV_PROMO_RHYME",
            "TOV_PROMO_CLICHE",
            "TOV_PROMO_FOMO",
            "TOV_DISCOUNT_PLACEMENT",
            "TOV_EDITORIAL_LEXICON",
            "TOV_CTA_WITH_DISCOUNT",
            "TOV_AGE_RATING",
            "TOV_RAW_EXTERNAL_LINK",
            "TOV_NUMBER_BELOW_TEN",
            "TOV_NUMBER_TEN_PLUS",
            "TOV_DISCOUNT_NUMBER",
            "TOV_CRM_NUMBER_EXCEPTION",
            "TOV_KEYCAP_DIGIT",
            "TOV_PAIN_WORD_POSITION",
            "TOV_BRAND_CAPS",
            "TOV_BRAND_QUOTES",
            "TOV_OWN_BRAND_NAMING",
            "TOV_EMOJI_SPACING",
            "TOV_EMOJI_COUNT",
            "TOV_EMOJI_SEMANTIC_FIT",
            "TOV_EMOJI_PROHIBITED_CLASS",
            "TOV_EMOJI_DEVICE_COMPATIBILITY",
            "TOV_EMOJI_OMISSION_CONTEXT",
            "TOV_COUNTRY_CONTEXT",
            "TOV_FLAG_EMOJI",
            "TOV_HOLIDAY_REFERENCE",
            "TOV_HEALTH_PROMISE",
            "TOV_HEALTH_FACT_GROUNDING",
            "TOV_ALCOHOL_REFERENCE",
            "TOV_CULTURAL_REFERENCE_CLARITY",
            "TOV_CULTURAL_REFERENCE_FREQUENCY",
            "TOV_DISPUTED_WORD"
    );

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void pinsTheExactRussianSourceAndHonestCoverageBoundary()
            throws Exception {
        JsonNode catalog = loadCatalog();
        JsonNode source = catalog.path("source");
        JsonNode coverage = catalog.path("coverage");

        assertThat(catalog.path("schemaVersion").asText())
                .isEqualTo("pcqg-tov-source-clause-catalog-v1");
        assertThat(catalog.path("catalogVersion").asText())
                .isEqualTo("tov-source-clauses-ru-RU-v1");
        assertThat(catalog.path("locale").asText()).isEqualTo("ru-RU");
        assertThat(catalog.path("clauseDefaults")
                .path("locale").asText()).isEqualTo("ru-RU");
        assertThat(catalog.path("clauseDefaults")
                .path("localeInheritance").asText())
                .isEqualTo("EVERY_CLAUSE_INHERITS_CATALOG_LOCALE");
        assertThat(source.path("documentId").asText())
                .isEqualTo(
                        "15OI1PSz3-RDMMLWB8fAZPDoHaa8ZKqv0w5qTyeysLtk"
                );
        assertThat(source.path("snapshotBytes").asInt()).isEqualTo(39_732);
        assertThat(source.path("sha256").asText())
                .isEqualTo(SOURCE_SHA256);

        assertThat(coverage.path("scope").asText())
                .isEqualTo("NORMALIZED_PLAN_TABLE_V1");
        assertThat(coverage.path(
                "manualVisibleTextClauseSplitComplete"
        ).asBoolean()).isTrue();
        assertThat(coverage.path("normalizedRuleRowsExpected").asInt())
                .isEqualTo(51);
        assertThat(coverage.path("normalizedRuleRowsCovered").asInt())
                .isEqualTo(51);
        assertThat(coverage.path("specialRecordsExpected").asInt())
                .isEqualTo(3);
        assertThat(coverage.path("specialRecordsCovered").asInt())
                .isEqualTo(3);
        assertThat(coverage.path("recordCount").asInt()).isEqualTo(54);
        assertThat(coverage.path("limitations"))
                .extracting(JsonNode::asText)
                .contains(
                        "ATOMIC_SOURCE_COVERAGE_IS_PROVEN_BY_THE_LINKED_"
                                + "VISIBLE_TEXT_CATALOG",
                        "TXT_EXPORT_DOES_NOT_PRESERVE_HIDDEN_LINK_TARGETS_OR_"
                                + "EMBEDDED_IMAGE_CONTENT"
                );
        assertThat(coverage.path(
                "visibleTextCatalogResource"
        ).asText()).isEqualTo(
                "pushquality/evaluators/bootstrap/ru-v1/"
                        + "tov-visible-text-clause-catalog-ru-v1.json"
        );
        assertThat(coverage.path("visibleTextPhysicalLineCount").asInt())
                .isEqualTo(526);
        assertThat(coverage.path("visibleTextNonBlankLineCount").asInt())
                .isEqualTo(516);
        assertThat(coverage.path("visibleTextClauseCount").asInt())
                .isEqualTo(502);
    }

    @Test
    void everyNormalizedClauseIsAtomicOwnedAndExampleBacked()
            throws Exception {
        JsonNode catalog = loadCatalog();
        JsonNode clauses = catalog.path("clauses");
        Set<String> clauseIds = new HashSet<>();
        Set<String> ruleCodes = new HashSet<>();
        Set<String> precedenceCodes = new HashSet<>();
        int normalizedRows = 0;

        for (JsonNode policy : catalog.path("precedencePolicy")) {
            precedenceCodes.add(policy.path("code").asText());
        }

        for (JsonNode clause : clauses) {
            String clauseId = clause.path("sourceClauseId").asText();
            String status = clause.path("status").asText();
            String ruleCode = nullableText(clause.path("ruleCode"));

            assertThat(clauseId).matches("TOVSRC-RU-[A-Z0-9-]+?");
            assertThat(clauseIds.add(clauseId))
                    .as("duplicate sourceClauseId %s", clauseId)
                    .isTrue();
            assertThat(clause.path("sourceDigest").asText())
                    .as("source digest of %s", clauseId)
                    .isEqualTo(SOURCE_SHA256);
            assertThat(status).isIn(STATUSES);
            assertThat(clause.path("owner").asText()).isNotBlank();
            assertThat(clause.path("reason").asText()).isNotBlank();
            assertThat(clause.path("sourceLocator").asText()).isNotBlank();
            assertThat(clause.path("sourceExcerpt").asText()).isNotBlank();
            assertThat(precedenceCodes)
                    .contains(clause.path("precedence").asText());
            assertMechanisms(clauseId, clause.path("mechanisms"));
            assertExamples(clauseId, clause.path("examples"));

            if (ruleCode == null) {
                assertThat(status).isIn("CONFLICT", "SOURCE_GAP");
                assertThat(clause.path(
                        "excludedFromOracle"
                ).asBoolean()).isTrue();
            } else {
                assertThat(status).isNotIn("CONFLICT", "SOURCE_GAP");
            }
            if ("RULE_MAPPED".equals(status)) {
                assertThat(clause.path(
                        "excludedFromOracle"
                ).asBoolean()).isFalse();
            } else {
                assertThat(clause.path(
                        "excludedFromOracle"
                ).asBoolean()).isTrue();
            }

            if ("NORMALIZED_PLAN_TABLE_ROW".equals(
                    clause.path("normalization").asText()
            )) {
                normalizedRows++;
                assertThat(ruleCode)
                        .as("atomic ruleCode of %s", clauseId)
                        .isNotNull()
                        .matches("TOV_[A-Z0-9_]+");
                assertThat(ruleCodes.add(ruleCode))
                        .as("duplicate atomic ruleCode %s", ruleCode)
                        .isTrue();
            }
        }

        assertThat(clauses).hasSize(54);
        assertThat(normalizedRows).isEqualTo(51);
        assertThat(ruleCodes).isEqualTo(EXPECTED_RULE_CODES);
        assertThat(clauseIds).hasSize(54);
    }

    @Test
    void preservesCtaConflictAndUnavailableSourceObjects()
            throws Exception {
        JsonNode clauses = loadCatalog().path("clauses");
        JsonNode conflict = findClause(
                clauses,
                "TOVSRC-RU-CTA-CONFLICT-001"
        );

        assertThat(conflict.path("status").asText()).isEqualTo("CONFLICT");
        assertThat(conflict.path("ruleCode").isNull()).isTrue();
        assertThat(conflict.path("excludedFromOracle").asBoolean()).isTrue();
        assertThat(conflict.path("relatedRuleCodes"))
                .extracting(JsonNode::asText)
                .containsExactly("TOV_CTA_WITH_DISCOUNT");
        assertThat(conflict.path("sourceExcerpt").asText())
                .contains("Заказать рыбу со скидкой 50%")
                .contains("CTA разрешён только без скидки");

        List<JsonNode> gaps = new ArrayList<>();
        for (JsonNode clause : clauses) {
            if ("SOURCE_GAP".equals(clause.path("status").asText())) {
                gaps.add(clause);
            }
        }
        assertThat(gaps).hasSize(2);
        assertThat(gaps)
                .allSatisfy(gap -> {
                    assertThat(gap.path("ruleCode").isNull()).isTrue();
                    assertThat(gap.path(
                            "excludedFromOracle"
                    ).asBoolean()).isTrue();
                    assertThat(gap.path("precedence").asText())
                            .isEqualTo("NO_INFERENCE_FROM_EXPORT");
                });
        assertThat(gaps)
                .extracting(gap -> gap.path("sourceGapKind").asText())
                .containsExactlyInAnyOrder(
                        "HIDDEN_LINK_TARGETS",
                        "EMBEDDED_IMAGES"
                );
    }

    @Test
    void coverageDigestIsCanonicalAndOrderIndependent()
            throws Exception {
        JsonNode catalog = loadCatalog();
        List<String> tuples = new ArrayList<>();
        String effectiveLocale = catalog.path("clauseDefaults")
                .path("locale").asText();

        for (JsonNode clause : catalog.path("clauses")) {
            List<String> mechanisms = new ArrayList<>();
            clause.path("mechanisms").forEach(
                    mechanism -> mechanisms.add(mechanism.asText())
            );
            tuples.add(String.join(
                    "|",
                    clause.path("sourceClauseId").asText(),
                    clause.path("sourceDigest").asText(),
                    effectiveLocale,
                    clause.path("status").asText(),
                    valueOrEmpty(clause.path("ruleCode")),
                    String.join(",", mechanisms),
                    clause.path("precedence").asText(),
                    clause.path("owner").asText(),
                    Boolean.toString(
                            clause.path("excludedFromOracle").asBoolean()
                    )
            ));
        }
        tuples.sort(String::compareTo);
        String digest = sha256(String.join("\n", tuples));

        assertThat(digest).isEqualTo(COVERAGE_SHA256);
        assertThat(catalog.path("coverage")
                .path("coverageDigest").asText())
                .isEqualTo(COVERAGE_SHA256);
    }

    private static void assertMechanisms(
            String clauseId,
            JsonNode mechanisms
    ) {
        assertThat(mechanisms.isArray()).isTrue();
        assertThat(mechanisms).as("mechanisms of %s", clauseId).isNotEmpty();
        Set<String> unique = new HashSet<>();
        for (JsonNode mechanism : mechanisms) {
            assertThat(mechanism.asText()).isIn(MECHANISMS);
            assertThat(unique.add(mechanism.asText()))
                    .as("duplicate mechanism of %s", clauseId)
                    .isTrue();
        }
    }

    private static void assertExamples(
            String clauseId,
            JsonNode examples
    ) {
        assertThat(examples.path("positiveRef").asText())
                .as("positive example metadata of %s", clauseId)
                .isNotBlank();
        assertThat(examples.path("negativeRef").asText())
                .as("negative example metadata of %s", clauseId)
                .isNotBlank();
        assertThat(examples.path("exceptionRef").asText())
                .as("exception example metadata of %s", clauseId)
                .isNotBlank();
    }

    private JsonNode loadCatalog() throws IOException {
        try (InputStream input = getClass().getResourceAsStream(RESOURCE)) {
            assertThat(input).as("classpath resource %s", RESOURCE).isNotNull();
            return json.readTree(input);
        }
    }

    private static JsonNode findClause(
            JsonNode clauses,
            String sourceClauseId
    ) {
        for (JsonNode clause : clauses) {
            if (sourceClauseId.equals(
                    clause.path("sourceClauseId").asText()
            )) {
                return clause;
            }
        }
        throw new AssertionError("missing source clause " + sourceClauseId);
    }

    private static String nullableText(JsonNode node) {
        return node.isMissingNode() || node.isNull() ? null : node.asText();
    }

    private static String valueOrEmpty(JsonNode node) {
        String value = nullableText(node);
        return value == null ? "" : value;
    }

    private static String sha256(String value)
            throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                        value.getBytes(StandardCharsets.UTF_8)
                )
        );
    }
}
