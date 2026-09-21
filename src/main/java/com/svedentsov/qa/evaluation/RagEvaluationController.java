package com.svedentsov.qa.evaluation;

import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.evaluation.api.dto.FeedbackToTestRequest;
import com.svedentsov.qa.evaluation.model.EvaluationResult;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@Component
@RestController
@RequestMapping("/api/v1/evaluation")
@Endpoint(id = "rageval")
@RequiredArgsConstructor
@Tag(name = "RAG Evaluation API", description = "API для оценки качества RAG и работы с фидбэком")
public class RagEvaluationController {

    private final RagEvaluationService evaluationService;
    private final AgentPipelineExecutionService orchestratorService;
    private final ProjectAccessPolicy projectAccessPolicy;
    private final PermissionDecisionService permissionDecisionService;

    @ReadOperation
    @GetMapping
    @Operation(summary = "Запустить оценку RAG по 'золотому датасету' (Actuator)")
    public Mono<EvaluationResult> evaluate(@RequestParam UUID projectId) {
        return authorize(projectId, IamPermissionCatalog.AGENTOPS_VIEW)
                .then(Mono.defer(() -> evaluationService.evaluate(projectId)));
    }

    @PostMapping("/generate-test-from-feedback")
    @Operation(summary = "Сгенерировать тест для 'золотого датасета' из фидбэка пользователя")
    public Mono<List<AgentResult>> generateTestFromFeedback(@Valid @RequestBody FeedbackToTestRequest request) {
        return authorize(request.projectId(), IamPermissionCatalog.AGENTOPS_MANAGE)
                .then(orchestratorService.runPipeline("feedback-to-test-pipeline", request.toAgentContext()));
    }

    private Mono<Void> authorize(UUID projectId, String permission) {
        return projectAccessPolicy.requireProjectAccess(projectId, "RAG_EVALUATION_PROJECT_SCOPE")
                .then(permissionDecisionService.require(permission));
    }
}
