package com.svedentsov.qa.pushquality.evaluatorquality.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.Capabilities;

@RestController
@RequestMapping(
    "/api/v1/projects/{projectId}/push-quality/evaluator-quality"
)
public final class PushEvaluatorQualityCapabilitiesController {

    private final PushEvaluatorQualityCapabilitiesService capabilities;

    public PushEvaluatorQualityCapabilitiesController(
        PushEvaluatorQualityCapabilitiesService capabilities
    ) {
        this.capabilities = capabilities;
    }

    @GetMapping("/capabilities")
    public Mono<Capabilities> capabilities(
        @PathVariable UUID projectId
    ) {
        return capabilities.capabilities(projectId);
    }

}
