package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushScoreFormulaPreviewService;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .DisplayBand;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .DisplayRoundingMode;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .EvaluatorWeight;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .FormulaPreviewEvaluator;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .FormulaPreviewGroup;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .MissingResultPolicy;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .Reducer;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .RoundingPolicy;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaDefinition;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaPreview;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreGroup;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.FORMULA_ENGINE_VERSION;
import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.FORMULA_PREVIEW_VERSION;
import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.FORMULA_SCHEMA_VERSION;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushScoreFormulaPreviewControllerTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );

    @Test
    void exposesNoStoreServerCalculatedPreview() {
        var definition = definition();
        Map<String, BigDecimal> scores = Map.of(
            "CHECK_A", BigDecimal.ONE,
            "CHECK_B", new BigDecimal("0.25")
        );
        var preview = new ScoreFormulaPreview(
            FORMULA_PREVIEW_VERSION,
            FORMULA_ENGINE_VERSION,
            "a".repeat(64),
            new BigDecimal("0.625"),
            new BigDecimal("62.5"),
            "GOOD",
            List.of(new FormulaPreviewGroup(
                "QUALITY",
                "Quality",
                100,
                new BigDecimal("0.625"),
                new BigDecimal("62.5"),
                new BigDecimal("0.625")
            )),
            List.of(
                new FormulaPreviewEvaluator(
                    "CHECK_A",
                    UUID.fromString(
                        "20000000-0000-0000-0000-000000000001"
                    ),
                    "QUALITY",
                    BigDecimal.ONE,
                    new BigDecimal("0.5"),
                    new BigDecimal("0.5")
                ),
                new FormulaPreviewEvaluator(
                    "CHECK_B",
                    UUID.fromString(
                        "20000000-0000-0000-0000-000000000002"
                    ),
                    "QUALITY",
                    new BigDecimal("0.25"),
                    new BigDecimal("0.5"),
                    new BigDecimal("0.125")
                )
            )
        );
        PushScoreFormulaPreviewService service = mock(
            PushScoreFormulaPreviewService.class
        );
        when(service.preview(PROJECT_ID, definition, scores))
            .thenReturn(Mono.just(preview));
        WebTestClient client = WebTestClient.bindToController(
            new PushScoreFormulaPreviewController(service)
        ).build();

        client.post()
            .uri("/api/v1/projects/{projectId}"
                + "/push-evaluation-profile-score-formula/preview", PROJECT_ID)
            .bodyValue(new PushScoreFormulaPreviewController
                .PreviewScoreFormulaRequest(definition, scores))
            .exchange()
            .expectStatus().isOk()
            .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store")
            .expectBody()
            .jsonPath("$.contractVersion")
            .isEqualTo(FORMULA_PREVIEW_VERSION)
            .jsonPath("$.formulaDigest").isEqualTo("a".repeat(64))
            .jsonPath("$.score").isEqualTo(0.625)
            .jsonPath("$.groups[0].score").isEqualTo(0.625)
            .jsonPath("$.evaluators[1].weightedContribution")
            .isEqualTo(0.125);

        verify(service).preview(PROJECT_ID, definition, scores);
    }

    private static ScoreFormulaDefinition definition() {
        UUID versionA = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
        );
        UUID versionB = UUID.fromString(
            "20000000-0000-0000-0000-000000000002"
        );
        return new ScoreFormulaDefinition(
            FORMULA_SCHEMA_VERSION,
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(
                new EvaluatorWeight("CHECK_A", versionA, "QUALITY", 50),
                new EvaluatorWeight("CHECK_B", versionB, "QUALITY", 50)
            ),
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            BigDecimal.ONE,
            List.of(
                new DisplayBand(
                    "LOW", "Low", BigDecimal.ZERO,
                    new BigDecimal("0.5"), "quality-low"
                ),
                new DisplayBand(
                    "GOOD", "Good", new BigDecimal("0.5"),
                    BigDecimal.ONE, "quality-good"
                )
            ),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1)
        );
    }
}
