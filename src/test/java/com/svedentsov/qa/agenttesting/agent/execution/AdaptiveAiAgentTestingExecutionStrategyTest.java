package com.svedentsov.qa.agenttesting.agent.execution;

import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingContext;
import com.svedentsov.qa.agenttesting.agent.core.AiAgentTestingExecutionReport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdaptiveAiAgentTestingExecutionStrategyTest {

    @Mock
    private SequentialAiAgentTestingExecutionStrategy sequential;

    @Mock
    private CombinedAiAgentTestingExecutionStrategy combined;

    @Mock
    private SingleAiAgentTestingExecutionStrategy single;

    @Mock
    private AutoAiAgentTestingExecutionStrategy auto;

    @Mock
    private BatchAiAgentTestingExecutionStrategy batch;

    private AdaptiveAiAgentTestingExecutionStrategy strategy;

    @BeforeEach
    void setUp() {
        strategy = new AdaptiveAiAgentTestingExecutionStrategy(
                sequential,
                combined,
                single,
                auto,
                batch,
                new com.svedentsov.qa.agenttesting.agent.config.AiAgentTestingExecutionProperties(
                        null,
                        null,
                        null,
                        null,
                        true,
                        null,
                        12
                )
        );
    }

    @Test
    void fallsBackToSequentialWhenContextIsNull() {
        AiAgentTestingExecutionPlan plan = new AiAgentTestingExecutionPlan(
                AiAgentTestingExecutionMode.ADAPTIVE,
                List.of(),
                false
        );
        AiAgentTestingExecutionReport sequentialReport = report(AiAgentTestingExecutionMode.SEQUENTIAL);
        when(sequential.execute(any(), any())).thenReturn(Mono.just(sequentialReport));

        StepVerifier.create(strategy.execute(null, plan))
                .assertNext(result -> assertThat(result.mode()).isEqualTo(AiAgentTestingExecutionMode.SEQUENTIAL))
                .verifyComplete();

        ArgumentCaptor<AiAgentTestingExecutionPlan> delegatedPlan = ArgumentCaptor.forClass(AiAgentTestingExecutionPlan.class);
        verify(sequential).execute(any(), delegatedPlan.capture());
        assertThat(delegatedPlan.getValue().mode()).isEqualTo(AiAgentTestingExecutionMode.SEQUENTIAL);
        verifyNoInteractions(combined, single, auto, batch);
    }

    @Test
    void routesToBatchWhenContextContainsBatchHint() {
        AiAgentTestingContext context = contextWithMetadata(Map.of("query", "Run in batch mode"));
        AiAgentTestingExecutionPlan plan = new AiAgentTestingExecutionPlan(
                AiAgentTestingExecutionMode.ADAPTIVE,
                List.of(),
                false
        );
        AiAgentTestingExecutionReport batchReport = report(AiAgentTestingExecutionMode.BATCH);
        when(batch.execute(any(), any())).thenReturn(Mono.just(batchReport));

        StepVerifier.create(strategy.execute(context, plan))
                .assertNext(result -> assertThat(result.mode()).isEqualTo(AiAgentTestingExecutionMode.BATCH))
                .verifyComplete();

        verify(batch).execute(any(), any());
        verifyNoInteractions(combined, single, auto, sequential);
    }

    @Test
    void routesToCombinedForQualitySignalsWithoutModeHint() {
        AiAgentTestingContext context = new AiAgentTestingContext(
                null,
                "agent-x",
                null,
                null,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of("qualityProfile", "strict"),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of()
        );
        AiAgentTestingExecutionPlan plan = new AiAgentTestingExecutionPlan(
                AiAgentTestingExecutionMode.ADAPTIVE,
                List.of(),
                false
        );
        AiAgentTestingExecutionReport combinedReport = report(AiAgentTestingExecutionMode.COMBINED);
        when(combined.execute(any(), any())).thenReturn(Mono.just(combinedReport));

        StepVerifier.create(strategy.execute(context, plan))
                .assertNext(result -> assertThat(result.mode()).isEqualTo(AiAgentTestingExecutionMode.COMBINED))
                .verifyComplete();

        verify(combined).execute(any(), any());
        verifyNoInteractions(sequential, single, auto, batch);
    }

    @Test
    void routesToSingleWhenOnlyOneCandidateAndNoHints() {
        AiAgentTestingContext context = contextWithMetadata(Map.of("agentHint", "default run"));
        AiAgentTestingExecutionPlan plan = new AiAgentTestingExecutionPlan(
                AiAgentTestingExecutionMode.ADAPTIVE,
                List.of("risk-signal-synthesis"),
                false
        );
        AiAgentTestingExecutionReport singleReport = report(AiAgentTestingExecutionMode.SINGLE);
        when(single.execute(any(), any())).thenReturn(Mono.just(singleReport));

        StepVerifier.create(strategy.execute(context, plan))
                .assertNext(result -> assertThat(result.mode()).isEqualTo(AiAgentTestingExecutionMode.SINGLE))
                .verifyComplete();

        verify(single).execute(any(), any());
        verifyNoInteractions(sequential, combined, auto, batch);
    }

    @Test
    void routesToSequentialWhenNoHintsAndManyCandidates() {
        AiAgentTestingContext context = contextWithMetadata(Map.of("agentHint", "full scan"));
        AiAgentTestingExecutionPlan plan = new AiAgentTestingExecutionPlan(
                AiAgentTestingExecutionMode.ADAPTIVE,
                List.of("alpha-skill", "beta-skill", "gamma-skill"),
                false
        );
        AiAgentTestingExecutionReport sequentialReport = report(AiAgentTestingExecutionMode.SEQUENTIAL);
        when(sequential.execute(any(), any())).thenReturn(Mono.just(sequentialReport));

        StepVerifier.create(strategy.execute(context, plan))
                .assertNext(result -> assertThat(result.mode()).isEqualTo(AiAgentTestingExecutionMode.SEQUENTIAL))
                .verifyComplete();

        verify(sequential).execute(any(), any());
        verifyNoInteractions(combined, single, auto, batch);
    }

    private AiAgentTestingContext contextWithMetadata(Map<String, Object> metadata) {
        return new AiAgentTestingContext(
                null,
                "agent-x",
                null,
                null,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                metadata
        );
    }

    private AiAgentTestingExecutionReport report(AiAgentTestingExecutionMode mode) {
        return new AiAgentTestingExecutionReport(
                mode,
                List.of(),
                0,
                0,
                0.0,
                OffsetDateTime.parse("2026-05-30T10:00:00Z")
        );
    }
}