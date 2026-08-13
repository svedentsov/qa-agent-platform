package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushScoreFormulaPreviewService;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaDefinition;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaPreview;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Calculates formula examples through the same backend authority as audits.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@Tag(name = "Push Quality Profile Builder")
public final class PushScoreFormulaPreviewController {

    private final PushScoreFormulaPreviewService service;

    public PushScoreFormulaPreviewController(
        PushScoreFormulaPreviewService service
    ) {
        this.service = Objects.requireNonNull(service, "service");
    }

    @Operation(operationId = "previewPushProfileScoreFormula")
    @PostMapping(
        value = "/push-evaluation-profile-score-formula/preview",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<ScoreFormulaPreview>> preview(
        @PathVariable UUID projectId,
        @Valid @RequestBody PreviewScoreFormulaRequest request
    ) {
        return service.preview(
                projectId,
                request.formula(),
                request.evaluatorScores()
            )
            .map(value -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value));
    }

    public record PreviewScoreFormulaRequest(
        @NotNull ScoreFormulaDefinition formula,
        @NotNull Map<String, BigDecimal> evaluatorScores
    ) implements StrictJsonInput {

        public PreviewScoreFormulaRequest {
            evaluatorScores = Map.copyOf(Objects.requireNonNull(
                evaluatorScores,
                "evaluatorScores"
            ));
        }
    }
}
