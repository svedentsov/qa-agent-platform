package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .AggregateRate;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .BatchAggregates;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .Lineage;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .Metric;
import com.svedentsov.qa.pushquality.domain.PushAgentOpsScorecardContracts
        .Scorecard;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushAgentOpsScorecardQueryServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "e16e09eb-98c3-469a-b6c2-9353b9355e98"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "fbd9201c-2343-424a-b1ae-0441466c69cb"
    );

    @Test
    void authorizesProjectAndReadsOnlyTheExactRunBinding() {
        PushProjectScopeAuthorizer authorizer =
                mock(PushProjectScopeAuthorizer.class);
        PushAgentOpsScorecardQueryPort scorecards =
                mock(PushAgentOpsScorecardQueryPort.class);
        RequestIdentity identity = mock(RequestIdentity.class);
        Scorecard scorecard = scorecard();
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity));
        when(scorecards.find(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(scorecard));
        var service = new PushAgentOpsScorecardQueryService(
                authorizer,
                scorecards
        );

        StepVerifier.create(service.get(PROJECT_ID, RUN_ID))
                .expectNext(scorecard)
                .verifyComplete();

        verify(scorecards).find(PROJECT_ID, RUN_ID);
    }

    @Test
    void neverQueriesGlobalScorecardsWhenProjectAccessIsDenied() {
        PushProjectScopeAuthorizer authorizer =
                mock(PushProjectScopeAuthorizer.class);
        PushAgentOpsScorecardQueryPort scorecards =
                mock(PushAgentOpsScorecardQueryPort.class);
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.error(new NotFoundException(
                        "Project not found"
                )));
        var service = new PushAgentOpsScorecardQueryService(
                authorizer,
                scorecards
        );

        StepVerifier.create(service.get(PROJECT_ID, RUN_ID))
                .expectError(NotFoundException.class)
                .verify();

        verify(scorecards, never()).find(PROJECT_ID, RUN_ID);
    }

    @Test
    void hidesMissingRunScorecardBehindTheSameNotFoundBoundary() {
        PushProjectScopeAuthorizer authorizer =
                mock(PushProjectScopeAuthorizer.class);
        PushAgentOpsScorecardQueryPort scorecards =
                mock(PushAgentOpsScorecardQueryPort.class);
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(mock(RequestIdentity.class)));
        when(scorecards.find(PROJECT_ID, RUN_ID)).thenReturn(Mono.empty());
        var service = new PushAgentOpsScorecardQueryService(
                authorizer,
                scorecards
        );

        StepVerifier.create(service.get(PROJECT_ID, RUN_ID))
                .expectError(NotFoundException.class)
                .verify();
    }

    private static Scorecard scorecard() {
        return new Scorecard(
                UUID.fromString(
                        "48900000-0000-0000-0000-000000000003"
                ),
                PROJECT_ID,
                RUN_ID,
                new BigDecimal("91.500"),
                "REVIEW",
                List.of(new Metric(
                        UUID.randomUUID(),
                        "push_content_canonical_score",
                        "Push content canonical score",
                        "quality",
                        "Quality",
                        new BigDecimal("91.500"),
                        new BigDecimal("91.500"),
                        new BigDecimal("100.000"),
                        new BigDecimal("91.500"),
                        "WARN",
                        false
                )),
                List.of(),
                new BatchAggregates(
                        4,
                        0,
                        List.of(
                                rate("BLOCK", 1, 4, "0.2500"),
                                rate("REVIEW", 1, 4, "0.2500"),
                                rate("WARN", 0, 4, "0.0000"),
                                rate("PASS", 2, 4, "0.5000")
                        ),
                        List.of(rate(
                                "UNRESOLVED_PLACEHOLDER",
                                1,
                                1,
                                "1.0000"
                        ))
                ),
                new Lineage(
                        2,
                        "push-deterministic-rules-v1",
                        "push-semantic-initial-prompts-v1",
                        "push-semantic-rubrics-v1",
                        "gpt-oss-20b-local-v1",
                        "2531630ead84edeec59c117a8e9eb32a347dcc14873aef0f"
                                + "bdd8a15325e3ba1d",
                        "gpt-oss-20b-ru-v15",
                        "UNCALIBRATED",
                        "push-remediation-v1",
                        "7a764dd5d7a6531b6de152b6b4c6b1122dd20b582109308"
                                + "f5b46ba5a253dc9e5",
                        "c4bfe1af755e41f13012c4c609f2bd430aad484ceecbe80"
                                + "249eb46f87debe60d",
                        1,
                        RUN_ID,
                        null
                ),
                null,
                Instant.parse("2026-07-30T10:00:00Z")
        );
    }

    private static AggregateRate rate(
            String code,
            long count,
            long denominator,
            String value
    ) {
        return new AggregateRate(
                code,
                count,
                denominator,
                code.matches("PASS|WARN|REVIEW|BLOCK")
                        ? "FILTERED_ROWS"
                        : "FILTERED_FINDINGS",
                new BigDecimal(value)
        );
    }
}
