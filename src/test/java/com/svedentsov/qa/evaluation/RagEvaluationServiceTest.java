package com.svedentsov.qa.evaluation;

import com.svedentsov.qa.evaluation.domain.GoldenRecordRepository;
import com.svedentsov.qa.rag.agent.QueryProcessingPipeline;
import com.svedentsov.qa.rag.retrieval.HybridRetrievalStrategy;
import com.svedentsov.qa.rag.retrieval.RetrievalProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RagEvaluationServiceTest {

    @Mock
    private GoldenRecordRepository goldenRecordRepository;
    @Mock
    private QueryProcessingPipeline queryProcessingPipeline;
    @Mock
    private HybridRetrievalStrategy retrievalStrategy;
    @Mock
    private RetrievalProperties retrievalProperties;

    private RagEvaluationService service;

    @BeforeEach
    void setUp() {
        service = new RagEvaluationService(
                goldenRecordRepository,
                queryProcessingPipeline,
                retrievalStrategy,
                retrievalProperties
        );
    }

    @Test
    void rejectsEvaluationWithoutProjectScope() {
        StepVerifier.create(service.evaluate())
                .expectErrorSatisfies(error -> {
                    if (!(error instanceof RagEvaluationDataUnavailableException)) {
                        throw new AssertionError("Expected a fail-closed RAG evaluation error", error);
                    }
                    if (!"RAG_EVALUATION_PROJECT_REQUIRED".equals(error.getMessage())) {
                        throw new AssertionError("Unexpected error code: " + error.getMessage());
                    }
                })
                .verify();
    }

    @Test
    void emptyProjectDatasetIsAnExplicitFailure() {
        UUID projectId = UUID.randomUUID();
        when(goldenRecordRepository.findAll(projectId)).thenReturn(Flux.empty());

        StepVerifier.create(service.evaluate(projectId))
                .expectErrorSatisfies(error -> {
                    if (!(error instanceof RagEvaluationDataUnavailableException)) {
                        throw new AssertionError("Expected a fail-closed empty-dataset error", error);
                    }
                    if (!"RAG_GOLDEN_DATASET_EMPTY_FOR_PROJECT".equals(error.getMessage())) {
                        throw new AssertionError("Unexpected error code: " + error.getMessage());
                    }
                })
                .verify();

        verify(goldenRecordRepository).findAll(projectId);
    }
}
