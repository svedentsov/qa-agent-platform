package com.svedentsov.qa.pushquality;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticClusteringCalibrationManifestTest {

    private static final Path CALIBRATION = Path.of(
            "src/main/resources/pushquality/calibration/"
                    + "push-semantic-clustering-ru-mxbai-v1.manifest.json"
    );
    private static final Path FIXTURE = Path.of(
            "src/main/resources/frontend/e2e-real/push-quality/"
                    + "fixtures/v1/UI-E2E-DUPLICATES.csv"
    );
    private static final Path FIXTURE_MANIFEST = FIXTURE
            .getParent()
            .resolve("manifest.json");
    private static final String CALIBRATION_DIGEST =
            "3949e0f187b0c32cbf71020675215255"
                    + "f06997a24b75d2c2eeca4c92f8a140f9";
    private static final String MODEL_DIGEST =
            "468836162de7f81e041c43663fedbbba9"
                    + "21dcea9b9fefea135685a39b2d83dd8";
    private static final String CONFIG_FINGERPRINT =
            "298ab13915530d28abd45e2146233b5c"
                    + "7b6ca113b23ee2cea5fe9c9f8524270d";
    private static final Pattern THRESHOLDS_ASSIGNMENT = Pattern.compile(
            "\\$semanticClusteringThresholdsJson = '([^']+)'"
    );
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void approvedRussianCalibrationSeparatesEveryLabelledPair()
            throws Exception {
        byte[] calibrationBytes = Files.readAllBytes(CALIBRATION);
        JsonNode calibration = objectMapper.readTree(calibrationBytes);
        double threshold = calibration.path("threshold")
                .path("cosine")
                .asDouble();

        assertThat(sha256(calibrationBytes)).isEqualTo(CALIBRATION_DIGEST);
        assertThat(calibration.path("status").asText())
                .isEqualTo("APPROVED");
        assertThat(calibration.path("locale").asText())
                .isEqualTo("ru-RU");
        assertThat(calibration.path("projection").path("version").asText())
                .isEqualTo("push-title-body-nfc-l2-v1");
        assertThat(calibration.path("embeddingModel")
                .path("manifestDigest").asText()).isEqualTo(MODEL_DIGEST);
        assertThat(calibration.path("embeddingModel")
                .path("dimensions").asInt()).isEqualTo(1_024);
        assertThat(threshold).isEqualTo(0.85);

        int positiveCount = 0;
        int negativeCount = 0;
        for (JsonNode observation
                : calibration.path("pairObservations")) {
            double cosine = observation.path("cosine").asDouble();
            if ("NEAR_DUPLICATE".equals(
                    observation.path("label").asText()
            )) {
                assertThat(cosine).isGreaterThanOrEqualTo(threshold);
                positiveCount++;
            } else {
                assertThat(observation.path("label").asText())
                        .isEqualTo("NOT_NEAR_DUPLICATE");
                assertThat(cosine).isLessThan(threshold);
                negativeCount++;
            }
        }
        assertThat(positiveCount).isEqualTo(2);
        assertThat(negativeCount).isEqualTo(4);
        assertThat(calibration.path("acceptance")
                .path("falsePositiveCount").asInt()).isZero();
        assertThat(calibration.path("acceptance")
                .path("falseNegativeCount").asInt()).isZero();
    }

    @Test
    void calibrationAndFixtureManifestsPinTheSameImmutableInput()
            throws Exception {
        JsonNode calibration = objectMapper.readTree(
                CALIBRATION.toFile()
        );
        JsonNode fixtureManifest = objectMapper.readTree(
                FIXTURE_MANIFEST.toFile()
        );
        JsonNode duplicateFixture = findFixture(
                fixtureManifest,
                "UI-E2E-DUPLICATES"
        );

        String fixtureDigest = sha256(Files.readAllBytes(FIXTURE));
        assertThat(calibration.path("sourceFixture")
                .path("sha256").asText()).isEqualTo(fixtureDigest);
        assertThat(duplicateFixture.path("sha256").asText())
                .isEqualTo(fixtureDigest);
        JsonNode expected = duplicateFixture.path("expected");
        assertThat(expected.path(
                "semanticPairsRemainAdvisoryUntilVerified"
        ).asBoolean()).isFalse();
        assertThat(expected.path("semanticThreshold").asDouble())
                .isEqualTo(0.85);
        assertThat(expected.path(
                "calibrationManifestSha256"
        ).asText()).isEqualTo(CALIBRATION_DIGEST);
        assertThat(expected.path("semanticClusters")).hasSize(2);
    }

    @Test
    void e2eProfileUsesOnlyTheApprovedCalibrationConfiguration()
            throws Exception {
        String provisioner = Files.readString(
                Path.of(
                        "scripts/push-quality-e2e/"
                                + "provision-local-e2e.ps1"
                ),
                StandardCharsets.UTF_8
        );
        Matcher matcher = THRESHOLDS_ASSIGNMENT.matcher(provisioner);
        assertThat(matcher.find()).isTrue();
        String thresholdsJson = matcher.group(1);
        JsonNode clustering = objectMapper.readTree(thresholdsJson)
                .path("semanticClustering");

        assertThat(sha256(thresholdsJson.getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(CONFIG_FINGERPRINT);
        assertThat(clustering.path("enabled").asBoolean()).isTrue();
        assertThat(clustering.path("cosineThreshold").asDouble())
                .isEqualTo(0.85);
        assertThat(clustering.path("embeddingModelDigest").asText())
                .isEqualTo(MODEL_DIGEST);
        assertThat(clustering.path(
                "calibrationManifestDigest"
        ).asText()).isEqualTo(CALIBRATION_DIGEST);
        assertThat(provisioner)
                .contains("$profileVersion = 2")
                .contains("$profileConfigFingerprint = '"
                        + CONFIG_FINGERPRINT
                        + "'");
    }

    private static JsonNode findFixture(
            JsonNode manifest,
            String id
    ) {
        for (JsonNode fixture : manifest.path("fixtures")) {
            if (id.equals(fixture.path("id").asText())) {
                return fixture;
            }
        }
        throw new AssertionError("fixture is missing: " + id);
    }

    private static String sha256(byte[] bytes)
            throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes)
        );
    }
}
