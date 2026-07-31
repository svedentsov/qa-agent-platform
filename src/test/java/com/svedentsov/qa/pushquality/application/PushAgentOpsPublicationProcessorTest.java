package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushAgentOpsPublicationPort.ClaimedPublication;
import com.svedentsov.qa.pushquality.application
        .PushAgentOpsScorecardAdapter.CanonicalRunDecision;
import com.svedentsov.qa.pushquality.domain
        .PushEvaluationAggregationContracts.Verdict;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushAgentOpsPublicationProcessorTest {

    private static final Duration LEASE = Duration.ofMinutes(2);
    private static final Duration RETRY = Duration.ofSeconds(10);

    @Test
    void publishesExactAdapterProjection() {
        PushAgentOpsPublicationPort port = mock(
                PushAgentOpsPublicationPort.class
        );
        ClaimedPublication claim = claim();
        when(port.claimNext("worker", LEASE))
                .thenReturn(Mono.just(claim));
        when(port.publish(eq(claim), any()))
                .thenReturn(Mono.just(true));
        PushAgentOpsPublicationProcessor processor =
                new PushAgentOpsPublicationProcessor(
                        port,
                        new PushAgentOpsScorecardAdapter()
                );

        StepVerifier.create(processor.processNext(
                        "worker",
                        LEASE,
                        RETRY,
                        5
                ))
                .expectNext(true)
                .verifyComplete();

        verify(port).publish(
                eq(claim),
                org.mockito.ArgumentMatchers.argThat(projection ->
                        projection.totalScore().compareTo(
                                new BigDecimal("91.500")
                        ) == 0
                                && "BLOCK".equals(
                                projection.verdict()
                        )
                                && projection.runId().equals(
                                claim.decision().runId()
                        ))
        );
    }

    @Test
    void convertsPublisherFailureToBoundedRetryState() {
        PushAgentOpsPublicationPort port = mock(
                PushAgentOpsPublicationPort.class
        );
        ClaimedPublication claim = claim();
        when(port.claimNext("worker", LEASE))
                .thenReturn(Mono.just(claim));
        when(port.publish(eq(claim), any()))
                .thenReturn(Mono.error(new IllegalStateException(
                        "raw database detail must not become failure code"
                )));
        when(port.retryOrFail(
                claim,
                PushAgentOpsPublicationProcessor.PUBLICATION_FAILED,
                RETRY,
                5
        )).thenReturn(Mono.just(true));
        PushAgentOpsPublicationProcessor processor =
                new PushAgentOpsPublicationProcessor(
                        port,
                        new PushAgentOpsScorecardAdapter()
                );

        StepVerifier.create(processor.processNext(
                        "worker",
                        LEASE,
                        RETRY,
                        5
                ))
                .expectNext(false)
                .verifyComplete();

        verify(port).retryOrFail(
                claim,
                "AGENTOPS_PUBLICATION_FAILED",
                RETRY,
                5
        );
    }

    private static ClaimedPublication claim() {
        UUID runId = UUID.fromString(
                "10000000-0000-0000-0000-000000000001"
        );
        return new ClaimedPublication(
                UUID.fromString(
                        "20000000-0000-0000-0000-000000000001"
                ),
                UUID.fromString(
                        "30000000-0000-0000-0000-000000000001"
                ),
                "worker",
                Instant.parse("2026-07-29T20:02:00Z"),
                1,
                new CanonicalRunDecision(
                        UUID.fromString(
                                "40000000-0000-0000-0000-000000000001"
                        ),
                        runId,
                        runId,
                        null,
                        1,
                        new BigDecimal("91.500"),
                        Verdict.BLOCK,
                        4,
                        1,
                        0,
                        0,
                        3,
                        0,
                        "push-thresholds-v1",
                        "push-hard-gates-v1",
                        Instant.parse("2026-07-29T20:00:00Z")
                )
        );
    }
}
