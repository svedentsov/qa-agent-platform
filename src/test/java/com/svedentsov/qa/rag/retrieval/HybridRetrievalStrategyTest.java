package com.svedentsov.qa.rag.retrieval;

import com.svedentsov.qa.monitoring.KnowledgeGapService;
import com.svedentsov.qa.rag.agent.ProcessedQueries;
import com.svedentsov.qa.rag.domain.security.RbacFilterBuilder;
import com.svedentsov.qa.rag.retrieval.fusion.FusionService;
import com.svedentsov.qa.shared.metrics.MetricService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.core.task.AsyncTaskExecutor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HybridRetrievalStrategyTest {

    @Mock
    private FusionService fusionService;

    @Mock
    private MetricService metricService;

    @Mock
    private KnowledgeGapService knowledgeGapService;

    @Mock
    private AsyncTaskExecutor applicationTaskExecutor;

    @Mock
    private RbacFilterBuilder rbacFilterBuilder;

    @Test
    void invalidProcessedQueryWaitsForKnowledgeGapPersistenceAndPropagatesItsFailure() {
        IllegalStateException failure = new IllegalStateException("gap persistence failed");
        HybridRetrievalStrategy strategy = strategy(List.of());
        when(knowledgeGapService.recordGap("original query")).thenReturn(Mono.error(failure));

        Mono<List<Document>> result = strategy.retrieve(null, "original query", 5, 0.7, null);

        verify(knowledgeGapService, never()).recordGap("original query");
        StepVerifier.create(result)
                .expectErrorSatisfies(error -> assertThat(error).isSameAs(failure))
                .verify();
        verify(knowledgeGapService).recordGap("original query");
        verifyNoInteractions(rbacFilterBuilder);
    }

    @Test
    void emptyRetrievalFailsWhenKnowledgeGapCannotBePersisted() {
        IllegalStateException failure = new IllegalStateException("gap persistence failed");
        Filter.Expression secureFilter = org.mockito.Mockito.mock(Filter.Expression.class);
        HybridRetrievalStrategy strategy = strategy(List.of());
        when(rbacFilterBuilder.buildSecureFilter(null)).thenReturn(Mono.just(secureFilter));
        when(knowledgeGapService.recordGap("original query")).thenReturn(Mono.error(failure));

        StepVerifier.create(strategy.retrieve(
                        new ProcessedQueries("primary", List.of()),
                        "original query",
                        5,
                        0.7,
                        null
                ))
                .expectErrorSatisfies(error -> assertThat(error).isSameAs(failure))
                .verify();

        verify(metricService).recordRetrievedDocumentsCount(0);
        verify(knowledgeGapService).recordGap("original query");
        verifyNoInteractions(fusionService);
    }

    private HybridRetrievalStrategy strategy(List<RetrievalSource> sources) {
        return new HybridRetrievalStrategy(
                sources,
                fusionService,
                metricService,
                knowledgeGapService,
                applicationTaskExecutor,
                rbacFilterBuilder
        );
    }
}
