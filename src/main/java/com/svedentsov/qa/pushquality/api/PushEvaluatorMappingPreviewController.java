package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.svedentsov.qa.pushquality.application.PushEvaluatorMappingPreviewService;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorMappingPreviewContracts.Preview;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorMappingPreviewContracts.PreviewRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorMappingPreviewContracts.MAX_ITEMS;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/input-mapping-preview")
@Tag(name = "Push Evaluator Library")
public final class PushEvaluatorMappingPreviewController {
    /** Transport validation stays outside the framework-free domain. */
    public record Request(@NotNull UUID profileId, @Min(1) @Max(Integer.MAX_VALUE) long profileVersion,
                          @NotNull UUID datasetId, @NotNull UUID datasetRevisionId,
                          @NotNull @Size(min = 1, max = MAX_ITEMS) List<@NotNull UUID> itemIds) {
        @JsonAnySetter
        public void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("Unknown input mapping request field");
        }

        PreviewRequest toApplication() {
            return new PreviewRequest(profileId, profileVersion, datasetId, datasetRevisionId, itemIds);
        }
    }

    private final PushEvaluatorMappingPreviewService service;

    public PushEvaluatorMappingPreviewController(PushEvaluatorMappingPreviewService service) {
        this.service = Objects.requireNonNull(service);
    }

    @Operation(operationId = "previewPushEvaluatorInputMapping")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ResponseEntity<Preview>> preview(@PathVariable UUID projectId, @PathVariable String evaluatorCode,
        @PathVariable UUID versionId, @Valid @RequestBody Request request) {
        return service.preview(projectId, evaluatorCode, versionId, request.toApplication())
            .map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value));
    }
}
