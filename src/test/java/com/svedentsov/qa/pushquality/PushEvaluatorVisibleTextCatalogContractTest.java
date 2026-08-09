package com.svedentsov.qa.pushquality;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorVisibleTextCatalogContractTest {

    private static final String RESOURCE =
            "/pushquality/evaluators/bootstrap/ru-v1/"
                    + "tov-visible-text-clause-catalog-ru-v1.json";
    private static final String NORMALIZED_RESOURCE =
            "/pushquality/evaluators/bootstrap/ru-v1/"
                    + "tov-source-clause-catalog-ru-v1.json";
    private static final String SOURCE_SHA256 =
            "46f86895a8e7bb6d0d26f0b279b44163"
                    + "f707307c4b88691086c842489fa5032d";
    private static final String LINE_MANIFEST_SHA256 =
            "5fdafa273c5da70f3826fcd114d162ce"
                    + "49f7b527d576c968038be770295248a6";
    private static final String CLAUSE_COVERAGE_SHA256 =
            "c23f001a588dbfd16d7baed5e1c3ac82"
                    + "bf681d9ae13650dec4636b99813f8e69";
    private static final Set<String> STATUSES = Set.of(
            "RULE_MAPPED",
            "ADVISORY_ONLY",
            "DEFERRED",
            "EXAMPLE",
            "REFERENCE_LIST",
            "NON_NORMATIVE",
            "CONFLICT",
            "SOURCE_GAP"
    );
    private static final Set<String> MECHANISMS = Set.of(
            "D",
            "S",
            "H",
            "R"
    );
    private static final Set<String> EXAMPLE_POLARITIES = Set.of(
            "POSITIVE",
            "NEGATIVE",
            "EXCEPTION"
    );

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void reconstructsEveryPinnedSourceByteFromThePhysicalLineManifest()
            throws Exception {
        JsonNode catalog = load(RESOURCE);
        JsonNode source = catalog.path("source");
        JsonNode sourceLines = catalog.path("sourceLines");
        List<String> texts = new ArrayList<>();
        List<String> digestTuples = new ArrayList<>();
        Set<String> lineIds = new HashSet<>();
        int nonBlank = 0;

        assertThat(source.path("encoding").asText())
                .isEqualTo("UTF-8-BOM");
        assertThat(source.path("lineEnding").asText()).isEqualTo("CRLF");
        assertThat(source.path("physicalLineCount").asInt())
                .isEqualTo(526);
        assertThat(source.path("nonBlankLineCount").asInt())
                .isEqualTo(516);
        assertThat(source.path("snapshotBytes").asInt()).isEqualTo(39_732);
        assertThat(source.path("sha256").asText())
                .isEqualTo(SOURCE_SHA256);
        assertThat(sourceLines).hasSize(526);

        int expectedLineNumber = 1;
        for (JsonNode line : sourceLines) {
            int lineNumber = line.path("lineNumber").asInt();
            String lineId = line.path("sourceLineId").asText();
            String text = line.path("text").asText();
            boolean blank = line.path("blank").asBoolean();

            assertThat(lineNumber).isEqualTo(expectedLineNumber);
            assertThat(lineId).isEqualTo(
                    "TOVTXT-RU-L%04d".formatted(lineNumber)
            );
            assertThat(lineIds.add(lineId)).isTrue();
            assertThat(blank).isEqualTo(text.isBlank());
            assertThat(line.path("textSha256").asText())
                    .isEqualTo(sha256(text));
            if (!blank) {
                nonBlank++;
            }
            texts.add(text);
            digestTuples.add(String.join(
                    "|",
                    lineId,
                    Integer.toString(lineNumber),
                    Boolean.toString(blank),
                    line.path("textSha256").asText()
            ));
            expectedLineNumber++;
        }

        byte[] visibleText = String.join("\r\n", texts)
                .getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream reconstructed = new ByteArrayOutputStream();
        reconstructed.write(new byte[]{
                (byte) 0xef,
                (byte) 0xbb,
                (byte) 0xbf
        });
        reconstructed.write(visibleText);

        assertThat(nonBlank).isEqualTo(516);
        assertThat(reconstructed.size()).isEqualTo(39_732);
        assertThat(sha256(reconstructed.toByteArray()))
                .isEqualTo(SOURCE_SHA256);
        assertThat(sha256(String.join("\n", digestTuples)))
                .isEqualTo(LINE_MANIFEST_SHA256);
        assertThat(catalog.path("coverage")
                .path("lineManifestDigest").asText())
                .isEqualTo(LINE_MANIFEST_SHA256);
    }

    @Test
    void everyVisibleLineHasAnExplicitAtomicOrNonNormativeDisposition()
            throws Exception {
        JsonNode catalog = load(RESOURCE);
        JsonNode clauses = catalog.path("clauses");
        Map<String, String> lineTexts = sourceLineTexts(catalog);
        Set<String> nonBlankLineIds = nonBlankLineIds(catalog);
        Set<String> coveredLineIds = new HashSet<>();
        Set<String> clauseIds = new HashSet<>();
        Set<String> ruleCodes = normalizedRuleCodes();
        Set<String> visibleRuleCodes = new HashSet<>();
        Set<String> sourceGapKinds = new HashSet<>();
        Map<String, Integer> statusCounts = new HashMap<>();
        int unmappedNormative = 0;
        int sourceGaps = 0;

        assertThat(catalog.path("coverage")
                .path("manualVisibleTextClauseSplitComplete").asBoolean())
                .isTrue();
        assertThat(catalog.path("coverage")
                .path("physicalLineCoverageComplete").asBoolean())
                .isTrue();
        assertThat(clauses).hasSize(502);

        for (JsonNode clause : clauses) {
            String clauseId = clause.path("sourceClauseId").asText();
            String status = clause.path("status").asText();
            String role = clause.path("sourceRole").asText();
            String ruleCode = valueOrEmpty(clause.path("ruleCode"));
            if (!ruleCode.isBlank()) {
                visibleRuleCodes.add(ruleCode);
            }

            assertThat(clauseIds.add(clauseId))
                    .as("duplicate sourceClauseId %s", clauseId)
                    .isTrue();
            assertThat(status).isIn(STATUSES);
            assertThat(clause.path("sourceDigest").asText())
                    .isEqualTo(SOURCE_SHA256);
            assertThat(clause.path("locale").asText()).isEqualTo("ru-RU");
            assertThat(clause.path("locator").asText()).isNotBlank();
            assertThat(clause.path("excerptSha256").asText())
                    .matches("[0-9a-f]{64}");
            assertThat(clause.path("owner").asText()).isNotBlank();
            assertThat(clause.path("reason").asText()).isNotBlank();
            assertMechanisms(clauseId, clause.path("mechanisms"));
            statusCounts.merge(status, 1, Integer::sum);

            if (!"SOURCE_GAP".equals(role)) {
                List<String> sourceLineIds = textValues(
                        clause.path("sourceLineIds")
                );
                assertThat(sourceLineIds).isNotEmpty();
                List<String> excerptLines = new ArrayList<>();
                for (String sourceLineId : sourceLineIds) {
                    assertThat(lineTexts).containsKey(sourceLineId);
                    assertThat(nonBlankLineIds).contains(sourceLineId);
                    excerptLines.add(lineTexts.get(sourceLineId));
                    coveredLineIds.add(sourceLineId);
                }
                assertThat(sha256(String.join("\r\n", excerptLines)))
                        .as("excerpt digest of %s", clauseId)
                        .isEqualTo(clause.path(
                                "excerptSha256"
                        ).asText());
            }

            switch (status) {
                case "RULE_MAPPED" -> {
                    assertThat(role).isEqualTo("NORMATIVE_STATEMENT");
                    assertThat(ruleCode).isIn(ruleCodes);
                    assertThat(clause.path(
                            "excludedFromOracle"
                    ).asBoolean()).isFalse();
                }
                case "ADVISORY_ONLY" -> {
                    assertThat(role).isEqualTo("NORMATIVE_STATEMENT");
                    assertThat(ruleCode).isIn(ruleCodes);
                    assertThat(clause.path(
                            "excludedFromOracle"
                    ).asBoolean()).isTrue();
                }
                case "DEFERRED" -> {
                    assertThat(role).isEqualTo("NORMATIVE_STATEMENT");
                    assertThat(clause.path(
                            "excludedFromOracle"
                    ).asBoolean()).isTrue();
                    if (ruleCode.isBlank()) {
                        assertThat(clause.path(
                                "unmappedAtomicClause"
                        ).asBoolean()).isTrue();
                        assertThat(clause.path("relatedRuleCodes"))
                                .extracting(JsonNode::asText)
                                .containsExactly("TOV_CTA_WITH_DISCOUNT");
                        unmappedNormative++;
                    } else {
                        assertThat(ruleCode).isIn(ruleCodes);
                    }
                }
                case "EXAMPLE" -> {
                    assertThat(role).isEqualTo("EXAMPLE_BLOCK");
                    assertThat(ruleCode).isIn(ruleCodes);
                    assertThat(clause.path("examplePolarity").asText())
                            .isIn(EXAMPLE_POLARITIES);
                }
                case "REFERENCE_LIST" -> {
                    assertThat(role).isEqualTo("REFERENCE_BLOCK");
                    assertThat(ruleCode).isIn(ruleCodes);
                    assertThat(clause.path(
                            "excludedFromOracle"
                    ).asBoolean()).isTrue();
                }
                case "NON_NORMATIVE" -> {
                    assertThat(role).isEqualTo("NON_NORMATIVE");
                    assertThat(ruleCode).isBlank();
                    assertThat(clause.path(
                            "nonNormativeKind"
                    ).asText()).isIn(
                            "HEADING",
                            "MARKER",
                            "RATIONALE_OR_TRANSITION"
                    );
                    assertThat(clause.path(
                            "excludedFromOracle"
                    ).asBoolean()).isTrue();
                }
                case "CONFLICT" -> {
                    assertThat(clauseId)
                            .isEqualTo("TOVTXT-RU-L0103-L0104-C01");
                    assertThat(clause.path(
                            "excludedFromOracle"
                    ).asBoolean()).isTrue();
                    assertThat(clause.path("relatedRuleCodes"))
                            .extracting(JsonNode::asText)
                            .containsExactly("TOV_CTA_WITH_DISCOUNT");
                }
                case "SOURCE_GAP" -> {
                    assertThat(role).isEqualTo("SOURCE_GAP");
                    assertThat(clause.path(
                            "excludedFromOracle"
                    ).asBoolean()).isTrue();
                    sourceGapKinds.add(clause.path(
                            "sourceGapKind"
                    ).asText());
                    sourceGaps++;
                }
                default -> throw new AssertionError(
                        "unhandled status " + status
                );
            }
        }

        assertThat(coveredLineIds).isEqualTo(nonBlankLineIds);
        assertThat(visibleRuleCodes).isEqualTo(ruleCodes);
        assertThat(unmappedNormative).isEqualTo(2);
        assertThat(sourceGaps).isEqualTo(2);
        assertThat(sourceGapKinds).containsExactlyInAnyOrder(
                "HIDDEN_LINK_TARGETS",
                "EMBEDDED_IMAGES"
        );
        assertThat(statusCounts).containsExactlyInAnyOrderEntriesOf(Map.of(
                "RULE_MAPPED", 54,
                "ADVISORY_ONLY", 21,
                "DEFERRED", 13,
                "EXAMPLE", 174,
                "REFERENCE_LIST", 164,
                "NON_NORMATIVE", 73,
                "CONFLICT", 1,
                "SOURCE_GAP", 2
        ));
        assertClassificationCounts(catalog, statusCounts);
    }

    @Test
    void clauseDigestAndNormalizedCatalogCrossLinkAreDeterministic()
            throws Exception {
        JsonNode visible = load(RESOURCE);
        JsonNode normalized = load(NORMALIZED_RESOURCE);
        List<String> tuples = new ArrayList<>();

        for (JsonNode clause : visible.path("clauses")) {
            tuples.add(String.join(
                    "|",
                    clause.path("sourceClauseId").asText(),
                    clause.path("excerptSha256").asText(),
                    String.join(",", textValues(
                            clause.path("sourceLineIds")
                    )),
                    clause.path("status").asText(),
                    valueOrEmpty(clause.path("ruleCode")),
                    String.join(",", textValues(
                            clause.path("mechanisms")
                    )),
                    clause.path("owner").asText(),
                    Boolean.toString(clause.path(
                            "excludedFromOracle"
                    ).asBoolean())
            ));
        }
        tuples.sort(String::compareTo);
        String digest = sha256(String.join("\n", tuples));

        assertThat(digest).isEqualTo(CLAUSE_COVERAGE_SHA256);
        assertThat(visible.path("coverage")
                .path("clauseCoverageDigest").asText())
                .isEqualTo(CLAUSE_COVERAGE_SHA256);
        JsonNode normalizedCoverage = normalized.path("coverage");
        assertThat(normalizedCoverage.path(
                "manualVisibleTextClauseSplitComplete"
        ).asBoolean()).isTrue();
        assertThat(normalizedCoverage.path(
                "visibleTextLineManifestDigest"
        ).asText()).isEqualTo(LINE_MANIFEST_SHA256);
        assertThat(normalizedCoverage.path(
                "visibleTextClauseCoverageDigest"
        ).asText()).isEqualTo(CLAUSE_COVERAGE_SHA256);
        assertThat(normalizedCoverage.path(
                "visibleTextPhysicalLineCount"
        ).asInt()).isEqualTo(526);
        assertThat(normalizedCoverage.path(
                "visibleTextNonBlankLineCount"
        ).asInt()).isEqualTo(516);
        assertThat(normalizedCoverage.path(
                "visibleTextClauseCount"
        ).asInt()).isEqualTo(502);
    }

    private void assertClassificationCounts(
            JsonNode catalog,
            Map<String, Integer> expected
    ) {
        Map<String, Integer> actual = new LinkedHashMap<>();
        catalog.path("coverage").path("classificationCounts")
                .fields()
                .forEachRemaining(entry -> actual.put(
                        entry.getKey(),
                        entry.getValue().asInt()
                ));
        assertThat(actual).containsExactlyInAnyOrderEntriesOf(expected);
    }

    private Set<String> normalizedRuleCodes() throws IOException {
        Set<String> codes = new HashSet<>();
        for (JsonNode clause : load(NORMALIZED_RESOURCE).path("clauses")) {
            JsonNode ruleCode = clause.path("ruleCode");
            if (ruleCode.isTextual() && !ruleCode.asText().isBlank()) {
                codes.add(ruleCode.asText());
            }
        }
        assertThat(codes).hasSize(51);
        return codes;
    }

    private static Map<String, String> sourceLineTexts(JsonNode catalog) {
        Map<String, String> result = new LinkedHashMap<>();
        for (JsonNode line : catalog.path("sourceLines")) {
            String previous = result.put(
                    line.path("sourceLineId").asText(),
                    line.path("text").asText()
            );
            assertThat(previous).isNull();
        }
        return result;
    }

    private static Set<String> nonBlankLineIds(JsonNode catalog) {
        Set<String> result = new HashSet<>();
        for (JsonNode line : catalog.path("sourceLines")) {
            if (!line.path("blank").asBoolean()) {
                result.add(line.path("sourceLineId").asText());
            }
        }
        assertThat(result).hasSize(516);
        return result;
    }

    private static List<String> textValues(JsonNode values) {
        List<String> result = new ArrayList<>();
        values.forEach(value -> result.add(value.asText()));
        return result;
    }

    private static String valueOrEmpty(JsonNode value) {
        return value.isMissingNode() || value.isNull()
                ? ""
                : value.asText();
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
            assertThat(unique.add(mechanism.asText())).isTrue();
        }
    }

    private JsonNode load(String resource) throws IOException {
        try (InputStream input = getClass().getResourceAsStream(resource)) {
            assertThat(input).as("classpath resource %s", resource).isNotNull();
            return json.readTree(input);
        }
    }

    private static String sha256(String value)
            throws NoSuchAlgorithmException {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] value)
            throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
        );
    }
}
