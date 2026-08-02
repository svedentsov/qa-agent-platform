package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.PushProfilePromptService;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptDraftView;
import com.svedentsov.qa.pushquality.domain.StrictJsonInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Separate plain-text command boundary for the five editable raw prompts. */
@RestController
@RequestMapping(
        "/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}"
)
@Tag(name = "Push Quality Profile Builder")
public final class PushProfilePromptController {

    private final PushProfilePromptService service;

    public PushProfilePromptController(PushProfilePromptService service) {
        this.service = service;
    }

    @Operation(operationId = "getPushEvaluationProfileDraftPrompt")
    @GetMapping(
            value = "/semantic-tasks/{taskType}/prompt",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PromptDraftView>> getPrompt(
            @PathVariable UUID projectId,
            @PathVariable UUID draftId,
            @PathVariable SemanticTaskType taskType
    ) {
        return service.getPrompt(projectId, draftId, taskType)
                .map(prompt -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .eTag(prompt.etag())
                        .body(prompt));
    }

    @Operation(operationId = "updatePushEvaluationProfileDraftPrompt")
    @PutMapping(
            value = "/semantic-tasks/{taskType}/prompt",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public Mono<ResponseEntity<PromptDraftView>> updatePrompt(
            @PathVariable UUID projectId,
            @PathVariable UUID draftId,
            @PathVariable SemanticTaskType taskType,
            @RequestHeader(
                    value = HttpHeaders.IF_MATCH,
                    required = false
            ) String ifMatch,
            @Valid @RequestBody UpdatePromptRequest request
    ) {
        return service.updatePrompt(
                        projectId,
                        draftId,
                        taskType,
                        ifMatch,
                        request.promptText()
                )
                .map(prompt -> ResponseEntity.ok()
                        .cacheControl(CacheControl.noStore())
                        .eTag(prompt.etag())
                        .body(prompt));
    }

    public record UpdatePromptRequest(
            @NotNull @Size(max = 4_000) String promptText
    ) implements StrictJsonInput {
    }
}
