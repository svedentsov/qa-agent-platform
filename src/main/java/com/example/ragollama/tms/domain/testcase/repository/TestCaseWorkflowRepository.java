package com.example.ragollama.tms.domain.testcase.repository;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseWorkflow;
import org.springframework.data.r2dbc.repository.R2dbcRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface TestCaseWorkflowRepository extends R2dbcRepository<TestCaseWorkflow, UUID> {

    Flux<TestCaseWorkflow> findAllByTestCaseIdOrderByCreatedAtDesc(UUID testCaseId);

    Flux<TestCaseWorkflow> findAllByDraftIdOrderByCreatedAtDesc(UUID draftId);

    Flux<TestCaseWorkflow> findAllByAssignedToAndStageStatusOrderByCreatedAtDesc(
            String assignedTo, TestCaseWorkflow.StageStatus stageStatus);

    Flux<TestCaseWorkflow> findAllByStageStatusOrderByCreatedAtDesc(TestCaseWorkflow.StageStatus stageStatus);

    Flux<TestCaseWorkflow> findAllByWorkflowTypeOrderByCreatedAtDesc(TestCaseWorkflow.WorkflowType workflowType);

    Mono<TestCaseWorkflow> findFirstByTestCaseIdOrderByCreatedAtDesc(UUID testCaseId);

    Mono<TestCaseWorkflow> findFirstByDraftIdOrderByCreatedAtDesc(UUID draftId);

    Mono<Long> countByAssignedToAndStageStatus(String assignedTo, TestCaseWorkflow.StageStatus stageStatus);

    Flux<TestCaseWorkflow> findAllByPipelineExecutionId(UUID pipelineExecutionId);
}
