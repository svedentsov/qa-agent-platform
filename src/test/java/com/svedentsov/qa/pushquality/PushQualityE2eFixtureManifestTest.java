package com.svedentsov.qa.pushquality;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushMetricDefinitionRegistry;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushQualityE2eFixtureManifestTest {

    private static final Path REPOSITORY_ROOT = Path.of("").toAbsolutePath().normalize();
    private static final Path FIXTURE_DIRECTORY = REPOSITORY_ROOT.resolve(
            "src/main/resources/frontend/e2e-real/push-quality/fixtures/v1"
    );
    private static final Path MANIFEST = FIXTURE_DIRECTORY.resolve("manifest.json");
    private static final Set<String> EXPECTED_FIXTURE_IDS = Set.of(
            "UI-E2E-COMPLEX-PASS",
            "UI-E2E-CONTRACT-FIX",
            "UI-E2E-HARD-GATE",
            "UI-E2E-PRIVACY",
            "UI-E2E-DUPLICATES",
            "UI-E2E-SEMANTIC",
            "UI-E2E-CONFIGURABLE-EVALUATORS",
            "UI-E2E-SINGLE-PUSH",
            "UI-E2E-DASHBOARD",
            "UI-E2E-PROMPT-INJECTION",
            "UI-E2E-WEAK-MODEL",
            "UI-E2E-EXPORT",
            "UI-E2E-LARGE"
    );

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void manifestPinsVersionedFixturesToByteAndRowContracts() throws Exception {
        JsonNode manifest = objectMapper.readTree(MANIFEST.toFile());

        assertThat(manifest.toString()).doesNotContain(
                "improvementPlan",
                "remediationAction",
                "generatedRewriteAvailable",
                "recommendationPolicyVersion"
        );

        assertThat(manifest.path("schemaVersion").asText())
                .isEqualTo("push-quality-ui-e2e-fixtures-v1");
        assertThat(manifest.path("fixtureVersion").asText()).isEqualTo("1.1.0");
        assertThat(manifest.path("columnContract").path("canonicalHeaders"))
                .extracting(JsonNode::asText)
                .containsExactly("user_id", "title", "description");

        JsonNode fixtures = manifest.path("fixtures");
        assertThat(fixtures.isArray()).isTrue();
        assertThat(fixtures).hasSize(EXPECTED_FIXTURE_IDS.size());

        Set<String> actualIds = new HashSet<>();
        for (JsonNode fixture : fixtures) {
            String id = fixture.path("id").asText();
            assertThat(actualIds.add(id)).as("fixture id must be unique: %s", id).isTrue();
            assertThat(fixture.path("version").asText()).isEqualTo("1.0.0");

            Path fixturePath = resolveFixturePath(fixture);
            boolean generated = fixture.path("generated").asBoolean(false);
            if (generated && Files.notExists(fixturePath)) {
                verifyGeneratorContract(fixture);
                continue;
            }

            assertThat(fixturePath).as("fixture %s", id).isRegularFile();
            byte[] bytes = Files.readAllBytes(fixturePath);
            assertThat(bytes).as("fixture %s byte size", id)
                    .hasSize(fixture.path("bytes").asInt());
            assertThat(sha256(bytes)).as("fixture %s SHA-256", id)
                    .isEqualTo(fixture.path("sha256").asText());
            assertThat(countCsvRows(bytes)).as("fixture %s data rows", id)
                    .isEqualTo(fixture.path("rows").asInt());
            assertThat(new String(bytes, StandardCharsets.UTF_8))
                    .as("fixture %s must use LF line endings", id)
                    .doesNotContain("\r");

            if ("UTF-8-BOM".equals(fixture.path("encoding").asText())) {
                assertThat(bytes).as("fixture %s UTF-8 BOM", id)
                        .startsWith((byte) 0xef, (byte) 0xbb, (byte) 0xbf);
            }
            if (generated) {
                verifyGeneratorContract(fixture);
            }
        }

        assertThat(actualIds).containsExactlyInAnyOrderElementsOf(EXPECTED_FIXTURE_IDS);
    }

    @Test
    void environmentContractIsProjectScopedAndTargetsOnlyPort8080() throws IOException {
        JsonNode environment = objectMapper.readTree(MANIFEST.toFile()).path("environment");

        assertThat(environment.path("baseUrl").asText()).isEqualTo("http://127.0.0.1:8080");
        assertThat(environment.path("apiVersion").asText()).isEqualTo("/api/v1");
        assertThat(environment.path("runtimeManifest").asText())
                .isEqualTo(".codex-tmp/push-quality-e2e-runtime.json");
        assertThat(environment.path("runtimeManifestSchemaVersion").asText())
                .isEqualTo("push-quality-e2e-runtime-v2");
        JsonNode genericProfile = environment.path("genericEvaluatorProfile");
        assertThat(genericProfile.path("name").asText())
                .isEqualTo("PCQG E2E Configurable checks");
        assertThat(genericProfile.path("status").asText())
                .isEqualTo("PUBLISHED");
        assertThat(genericProfile.path("publishedProfilesPerProject").asInt())
                .isEqualTo(1);
        assertThat(genericProfile.path("configurableEvaluatorCount").asInt())
                .isEqualTo(1);
        assertThat(genericProfile.path("exactStoredEvaluatorBindings").asBoolean())
                .isTrue();
        assertThat(environment.has("publishedProfile")).isFalse();
        assertThat(environment.has("volumeProfile")).isFalse();
        assertThat(environment.has("incompatibleDashboardProfile")).isFalse();
        assertThat(environment.path("accounts"))
                .extracting(account -> account.path("username").asText())
                .containsExactly(
                        "pcqg-e2e-user-a",
                        "pcqg-e2e-user-b",
                        "pcqg-e2e-read-only"
                );
        assertThat(environment.path("accounts"))
                .extracting(account -> account.path("role").asText())
                .containsExactly(
                        "USER",
                        "USER",
                        "USER_READ_ONLY_PUSH_QUALITY"
                );
        assertThat(environment.path("accounts"))
                .allSatisfy(account -> {
                    assertThat(account.has("password")).isFalse();
                    assertThat(account.path("passwordSecretFile").asText()).startsWith(".secrets/");
                });
        assertThat(environment.path("isolationContract").path("ownProject").asInt())
                .isEqualTo(200);
        assertThat(environment.path("isolationContract").path("foreignProject").asInt())
                .isEqualTo(404);
        assertThat(environment.path("isolationContract")
                .path("readOnlyOwnProject").asInt()).isEqualTo(200);
        assertThat(environment.path("isolationContract")
                .path("readOnlyMutation").asInt()).isEqualTo(403);
    }

    @Test
    void duplicateFixtureUsesAThresholdContractWithoutCalibrationMetadata()
            throws IOException {
        JsonNode expected = fixture("UI-E2E-DUPLICATES").path("expected");

        assertThat(expected.path("semanticThreshold").asDouble())
                .isEqualTo(0.85d);
        assertThat(expected.path("semanticThresholdVersion").asText())
                .isEqualTo("push-semantic-cosine-ru-v1");
        assertThat(expected.has("calibrationManifest")).isFalse();
        assertThat(expected.has("calibrationManifestSha256")).isFalse();
    }

    @Test
    void localProvisionerUsesAnExactStoredEvaluatorWithoutFamilyHardcoding()
            throws IOException {
        String provisioner = Files.readString(REPOSITORY_ROOT.resolve(
                "scripts/push-quality-e2e/provision-local-e2e.ps1"
        ));

        assertThat(provisioner).contains(
                "push-evaluators?lifecycle=ACTIVE&limit=100&offset=0",
                "Select-E2eConfigurableEvaluator",
                "$form.evaluatorBindings",
                "evaluatorVersionId = $expectedVersionId",
                "'PUSH_QUALITY_PROMPT_EDIT'",
                "does not preserve its exact draft binding",
                "defaultPublicationId = [string]$profileA.defaultPublicationId",
                "defaultPublicationId = [string]$profileB.defaultPublicationId",
                "push-profile-draft-v1-"
        ).doesNotContain(
                "profileEvaluatorCodes",
                "evaluatorVersionId = $null",
                "push-profile-v3",
                "tone-of-voice",
                "TOV_"
        );
    }

    @Test
    void exportFixturePinsExactManualCorrectionAndFormulaContract()
            throws IOException {
        JsonNode fixture = fixture("UI-E2E-EXPORT");
        JsonNode expected = fixture.path("expected");

        assertThat(expected.path("formats"))
                .extracting(JsonNode::asText)
                .containsExactly(
                        "ANNOTATED_CSV",
                        "CORRECTED_CSV",
                        "STRUCTURED_JSON",
                        "SUMMARY_TEXT"
                );
        assertThat(expected.path("formulaPrefixes"))
                .extracting(JsonNode::asText)
                .containsExactly("=", "+", "-", "@");
        assertThat(expected.path("spreadsheetEscapingRequired").asBoolean())
                .isTrue();
        assertThat(expected.path("sourceArtifactMustRemainByteIdentical")
                .asBoolean()).isTrue();

        JsonNode selections = expected.path("correctedSelections");
        assertThat(selections).hasSize(1);
        JsonNode selection = selections.get(0);
        assertThat(selection.path("sourceRowNumber").asInt()).isEqualTo(3);
        assertThat(selection.path("sourceUserId").asText())
                .isEqualTo("export-003");
        assertThat(selection.path("title").asText())
                .isEqualTo("Скидка на выбранный товар");
        assertThat(selection.path("description").asText())
                .isEqualTo("Проверьте условия предложения в приложении");
        assertThat(selection.path("trigger").asText())
                .isEqualTo("EDITED_CONTENT");
    }

    @Test
    void dashboardExpectedMetricsManifestCoversTheStrictServerCatalog()
            throws IOException {
        JsonNode fixtureManifest = objectMapper.readTree(MANIFEST.toFile());
        JsonNode fixture = null;
        for (JsonNode candidate : fixtureManifest.path("fixtures")) {
            if ("UI-E2E-DASHBOARD".equals(candidate.path("id").asText())) {
                fixture = candidate;
                break;
            }
        }
        assertThat(fixture).isNotNull();
        String expectedFile = fixture.path("expected")
                .path("expectedMetricsManifest")
                .asText();
        assertThat(expectedFile)
                .isEqualTo("UI-E2E-DASHBOARD.expected.json");

        Path expectedPath = FIXTURE_DIRECTORY.resolve(expectedFile);
        assertThat(expectedPath).isRegularFile();
        JsonNode expected = objectMapper.readTree(expectedPath.toFile());
        assertThat(expected.path("schemaVersion").asText())
                .isEqualTo("push-quality-dashboard-expected-metrics-v2");
        assertThat(expected.path("fixtureId").asText())
                .isEqualTo("UI-E2E-DASHBOARD");
        assertThat(expected.path("fixtureSha256").asText())
                .isEqualTo(fixture.path("sha256").asText());
        assertThat(expected.path("snapshotContract")
                .path("totalPopulation").asInt()).isEqualTo(30);
        assertThat(expected.path("snapshotContract")
                .path("registeredMetricCount").asInt()).isEqualTo(30);

        PushMetricDefinitionRegistry registry =
                new PushMetricDefinitionRegistry();
        JsonNode metrics = expected.path("metricCatalog");
        assertThat(metrics.isArray()).isTrue();
        assertThat(metrics).hasSize(registry.size());
        assertThat(metrics)
                .extracting(metric -> metric.path("metricKey").asText())
                .containsExactlyElementsOf(registry.definitions().stream()
                        .map(definition -> definition.metricKey())
                        .toList());

        Map<String, Integer> presentationCounts = new LinkedHashMap<>();
        for (JsonNode metric : metrics) {
            var definition = registry.require(
                    metric.path("metricKey").asText()
            );
            String presentation = metric.path("presentation").asText();
            assertThat(presentation)
                    .isEqualTo(primaryPresentation(
                            definition.presentation()
                    ));
            assertThat(metric.path("valueType").asText())
                    .isEqualTo(definition.valueType().name());
            if (definition.denominatorCode() == null) {
                assertThat(metric.path("denominatorCode").isNull()).isTrue();
            } else {
                assertThat(metric.path("denominatorCode").asText())
                        .isEqualTo(definition.denominatorCode());
            }
            assertThat(metric.path("expectedStatus").asText())
                    .isIn("AVAILABLE", "PARTIAL", "N/A", "EMPTY");
            if ("N/A".equals(metric.path("expectedStatus").asText())) {
                assertThat(metric.path("expectedReasonCode").asText())
                        .isNotBlank();
            } else {
                assertThat(metric.path("expectedReasonCode").isNull())
                        .isTrue();
            }
            assertThat(metric.path("payloadFields").isArray()).isTrue();
            assertThat(metric.path("payloadFields")).isNotEmpty();
            presentationCounts.merge(presentation, 1, Integer::sum);
        }
        assertThat(presentationCounts).containsExactly(
                Map.entry("KPI", 12),
                Map.entry("CHART", 16),
                Map.entry("TABLE", 1)
        );

        JsonNode stateHashContract = expected.path("stateHashContract");
        assertThat(stateHashContract.path("schemaVersion").asText())
                .isEqualTo(
                        "push-quality-dashboard-stable-state-hash-v1"
                );
        List<String> liveSemanticVariantMetricKeys = new ArrayList<>();
        stateHashContract.path("liveSemanticVariantMetricKeys")
                .forEach(metric -> liveSemanticVariantMetricKeys.add(
                        metric.asText()
                ));
        assertThat(liveSemanticVariantMetricKeys).containsExactly(
                "finding_severity_distribution",
                "issue_code_distribution"
        );
        assertThat(metrics)
                .extracting(metric -> metric.path("metricKey").asText())
                .containsAll(liveSemanticVariantMetricKeys);

        for (String state : Set.of("initial", "postReview")) {
            JsonNode stateNode = expected.path("states").path(state);
            assertThat(stateNode.path("captureState").asText())
                    .isIn("PENDING_LIVE_CAPTURE", "VERIFIED");
            if ("VERIFIED".equals(
                    stateNode.path("captureState").asText()
            )) {
                assertThat(stateNode.path(
                        "stableMetricsCanonicalSha256"
                ).asText()).matches("[0-9a-f]{64}");
            }
        }

        assertThat(expected.path("uiContract")
                .path("requiredOperationalGroups")).hasSize(11);
        assertThat(expected.path("privacyContract")
                .path("forbiddenRawValues")).isNotEmpty();
    }

    private Path resolveFixturePath(JsonNode fixture) {
        String file = fixture.path("file").asText();
        return fixture.path("generated").asBoolean(false)
                ? REPOSITORY_ROOT.resolve(file).normalize()
                : FIXTURE_DIRECTORY.resolve(file).normalize();
    }

    private JsonNode fixture(String id) throws IOException {
        for (JsonNode fixture : objectMapper.readTree(MANIFEST.toFile())
                .path("fixtures")) {
            if (id.equals(fixture.path("id").asText())) {
                return fixture;
            }
        }
        throw new IllegalArgumentException("Unknown E2E fixture: " + id);
    }

    private void verifyGeneratorContract(JsonNode fixture) {
        Path generator = REPOSITORY_ROOT.resolve(fixture.path("generator").asText()).normalize();
        assertThat(generator).isRegularFile();
        assertThat(fixture.path("seed").asInt()).isEqualTo(7919);
        assertThat(fixture.path("rows").asInt()).isEqualTo(100_000);
    }

    private static String primaryPresentation(String presentation) {
        if (presentation.startsWith("KPI")) {
            return "KPI";
        }
        if (presentation.startsWith("CHART")) {
            return "CHART";
        }
        return "TABLE";
    }

    private static int countCsvRows(byte[] bytes) throws IOException {
        int offset = hasUtf8Bom(bytes) ? 3 : 0;
        try (InputStreamReader reader = new InputStreamReader(
                new ByteArrayInputStream(bytes, offset, bytes.length - offset),
                StandardCharsets.UTF_8
        );
             CSVParser parser = CSVFormat.DEFAULT.builder()
                     .setHeader()
                     .setSkipHeaderRecord(true)
                     .get()
                     .parse(reader)) {
            int count = 0;
            for (var ignored : parser) {
                count++;
            }
            return count;
        }
    }

    private static boolean hasUtf8Bom(byte[] bytes) {
        return bytes.length >= 3
                && bytes[0] == (byte) 0xef
                && bytes[1] == (byte) 0xbb
                && bytes[2] == (byte) 0xbf;
    }

    private static String sha256(byte[] bytes) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
