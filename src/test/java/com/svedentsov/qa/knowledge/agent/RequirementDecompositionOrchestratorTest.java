package com.svedentsov.qa.knowledge.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.agent.model.LoadedKnowledgeDocument;
import com.svedentsov.qa.knowledge.agent.model.RequirementFragment;
import com.svedentsov.qa.knowledge.agent.skills.KnowledgeRequirementExtractionSkill;
import com.svedentsov.qa.knowledge.agent.skills.RequirementFragmentReviewSkill;
import com.svedentsov.qa.knowledge.agent.tools.DocumentContentLoaderTool;
import com.svedentsov.qa.knowledge.agent.tools.RequirementFragmentDeduplicatorTool;
import com.svedentsov.qa.knowledge.agent.tools.RequirementFragmentUpsertTool;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunRepository;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionCategoryCatalogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RequirementDecompositionOrchestratorTest {

    @Mock
    private KnowledgeDecompositionRunRepository runRepository;

    @Mock
    private DocumentContentLoaderTool documentContentLoaderTool;

    @Mock
    private KnowledgeRequirementExtractionSkill extractionSkill;

    @Mock
    private RequirementFragmentReviewSkill reviewSkill;

    @Mock
    private RequirementFragmentDeduplicatorTool deduplicatorTool;

    @Mock
    private RequirementFragmentUpsertTool upsertTool;

    @Mock
    private KnowledgeDecompositionCategoryCatalogService categoryCatalogService;

    private RequirementDecompositionOrchestrator orchestrator;

    @BeforeEach
    void setUp() {
        orchestrator = new RequirementDecompositionOrchestrator(
                runRepository,
                documentContentLoaderTool,
                extractionSkill,
                reviewSkill,
                deduplicatorTool,
                upsertTool,
                categoryCatalogService,
                new ObjectMapper()
        );
        when(categoryCatalogService.enrichConfig(any(), any()))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(1)));
    }

    @Test
    void executeCompletesRunWithUpsertCounters() {
        UUID runId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        KnowledgeDecompositionRun run = KnowledgeDecompositionRun.builder()
                .id(runId)
                .fileId(fileId)
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_FILE)
                .sourceId(fileId)
                .build();
        RequirementFragment fragment = new RequirementFragment(
                "req-0001",
                "Login requirement",
                "User must be able to log in.",
                "FUNCTIONAL",
                "HIGH",
                0.9,
                "Mandatory user-visible authentication behavior",
                "log in",
                "Section 1",
                1,
                List.of("auth"),
                "hash"
        );
        RequirementFragmentDeduplicatorTool.DeduplicatedFragment deduplicated =
                new RequirementFragmentDeduplicatorTool.DeduplicatedFragment(fragment, null);
        KnowledgeDecompositionRun completed = KnowledgeDecompositionRun.builder()
                .id(runId)
                .fileId(fileId)
                .status(KnowledgeDecompositionRun.STATUS_COMPLETED)
                .totalFragments(1)
                .createdCount(1)
                .build();

        when(runRepository.markRunning(runId)).thenReturn(Mono.just(1));
        when(documentContentLoaderTool.execute(new DocumentContentLoaderTool.Request(
                KnowledgeDecompositionRun.SOURCE_TYPE_FILE,
                fileId))).thenReturn(Mono.just(new LoadedKnowledgeDocument(
                KnowledgeDecompositionRun.SOURCE_TYPE_FILE,
                fileId,
                fileId,
                null,
                null,
                "requirements.md",
                "User must be able to log in."
        )));
        when(extractionSkill.execute(org.mockito.ArgumentMatchers.any())).thenReturn(Mono.just(
                new KnowledgeRequirementExtractionSkill.Result(List.of(fragment), List.of(), 10, 20, 30)));
        when(reviewSkill.execute(List.of(fragment))).thenReturn(Mono.just(
                new RequirementFragmentReviewSkill.Result(List.of(fragment), 0, List.of())));
        when(deduplicatorTool.execute(new RequirementFragmentDeduplicatorTool.Request(
                KnowledgeDecompositionRun.SOURCE_TYPE_FILE,
                fileId,
                List.of(fragment))))
                .thenReturn(Mono.just(List.of(deduplicated)));
        when(upsertTool.execute(new RequirementFragmentUpsertTool.Request(
                runId,
                KnowledgeDecompositionRun.SOURCE_TYPE_FILE,
                fileId,
                null,
                deduplicated)))
                .thenReturn(Mono.just(new RequirementFragmentUpsertTool.Result(pageId, true, false, null)));
        when(runRepository.updateResult(
                eq(runId),
                eq(KnowledgeDecompositionRun.STATUS_COMPLETED),
                eq(1),
                eq(1),
                eq(0),
                eq(0),
                eq(0),
                isNull()
        )).thenReturn(Mono.just(1));
        when(runRepository.findById(runId)).thenReturn(Mono.just(completed));

        StepVerifier.create(orchestrator.execute(run))
                .expectNext(completed)
                .verifyComplete();

        verify(runRepository).markRunning(runId);
    }
}
