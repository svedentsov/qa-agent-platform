package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.ClaimedEvent;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.ObservationProjection;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.ProjectionContext;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.RawItem;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.ReviewerVote;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.UsageAttempt;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricCode;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorQualityObservationProjectorTest {

    private static final Instant NOW = Instant.parse("2026-08-30T12:00:00Z");
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void projectsWeightedTruthTechnicalUsageAndExactRateCardCost() throws Exception {
        FakePort port = new FakePort();
        port.event = new ClaimedEvent(
            uuid(1), uuid(2), 4, sha('e'), 1, 1,
            "projector-test", NOW.plusSeconds(60)
        );
        port.context = context(port.event);
        port.items = List.of(
            item(10, "PASS", "PASS", 0.5, "campaign-a"),
            item(11, "BLOCK", "BLOCK", 0.5, "campaign-b")
        );
        port.usage = List.of(exactUsage(uuid(12), true));
        var projector = new PushEvaluatorQualityObservationProjector(
            port,
            new PushEvaluatorQualityStatistics(),
            new PushEvaluatorQualityCanonicalizer(mapper),
            Clock.fixed(NOW, ZoneOffset.UTC),
            "projector-test"
        );

        assertThat(projector.processOne().block()).isTrue();
        assertThat(port.failureCode).isNull();
        assertThat(port.stored).isNotNull();
        assertThat(port.stored.technicalStatus()).isEqualTo("HEALTHY");
        assertThat(port.stored.eligibleRows()).isEqualTo(2);
        assertThat(port.stored.decidedRows()).isEqualTo(2);
        assertThat(port.stored.metrics().stream()
            .filter(metric -> metric.metric() == MetricCode.MANUAL_AGREEMENT)
            .findFirst().orElseThrow().value()).isEqualTo(1.0);
        assertThat(port.stored.metrics().stream()
            .filter(metric -> metric.metric() == MetricCode.F_BETA)
            .findFirst().orElseThrow().value()).isEqualTo(1.0);
        assertThat(port.stored.metrics().stream()
            .filter(metric -> metric.metric() == MetricCode.COST)
            .findFirst().orElseThrow().value()).isEqualTo(0.00025);
        assertThat(port.stored.usageFacts()).singleElement().satisfies(usage -> {
            assertThat(usage.attributionStatus())
                .isEqualTo(CostAttributionStatus.EXACT);
            assertThat(usage.allocationFraction()).isEqualByComparingTo("1");
            assertThat(usage.attributedCost()).isEqualByComparingTo("0.00025");
        });
        assertThat(port.stored.evidenceDigest()).matches("[0-9a-f]{64}");
    }

    @Test
    void acceptsAuthoritativeAllocatedCostAndAppliesFraction() throws Exception {
        FakePort port = new FakePort();
        port.event = new ClaimedEvent(
            uuid(41), uuid(42), 3, sha('a'), 1, 1,
            "projector-test", NOW.plusSeconds(60)
        );
        port.context = context(port.event);
        port.items = List.of(
            item(43, "PASS", "PASS", 0.5, "campaign-a"),
            item(44, "BLOCK", "BLOCK", 0.5, "campaign-b")
        );
        port.usage = List.of(new UsageAttempt(
            uuid(20), uuid(12), CostAttributionStatus.ALLOCATED,
            "SHARED_EXCHANGE_TOKEN_SHARE_V1", new BigDecimal("0.25"),
            100, 50, 250, "OLLAMA", "llama-test", "USD", true,
            uuid(21), true, new BigDecimal("1.5"),
            new BigDecimal("2.0"), NOW.minusSeconds(5)
        ));
        var projector = projector(port);

        assertThat(projector.processOne().block()).isTrue();
        assertThat(port.failureCode).isNull();
        assertThat(port.stored.technicalStatus()).isEqualTo("HEALTHY");
        assertThat(metric(port, MetricCode.INPUT_TOKENS)).isEqualTo(25.0);
        assertThat(metric(port, MetricCode.OUTPUT_TOKENS)).isEqualTo(12.5);
        assertThat(metric(port, MetricCode.COST)).isEqualTo(0.0000625);
        assertThat(port.stored.usageFacts()).singleElement().satisfies(usage -> {
            assertThat(usage.attributionStatus())
                .isEqualTo(CostAttributionStatus.ALLOCATED);
            assertThat(usage.allocationFraction())
                .isEqualByComparingTo("0.25");
            assertThat(usage.attributedCost())
                .isEqualByComparingTo("0.000062500000");
        });
    }

    @Test
    void failsClosedWhenLoadedAttributionTargetsAnotherEvaluatorVersion()
        throws Exception {
        FakePort port = new FakePort();
        port.event = new ClaimedEvent(
            uuid(51), uuid(52), 2, sha('b'), 1, 1,
            "projector-test", NOW.plusSeconds(60)
        );
        port.context = context(port.event);
        port.items = List.of(
            item(53, "PASS", "PASS", 0.5, "campaign-a"),
            item(54, "BLOCK", "BLOCK", 0.5, "campaign-b")
        );
        port.usage = List.of(exactUsage(uuid(99), true));
        var projector = projector(port);

        assertThat(projector.processOne().block()).isTrue();
        assertThat(port.stored).isNull();
        assertThat(port.failureCode)
            .isEqualTo("USAGE_EVALUATOR_VERSION_MISMATCH");
    }

    @Test
    void modelMismatchMakesActualAttributionUnavailable() throws Exception {
        FakePort port = new FakePort();
        port.event = new ClaimedEvent(
            uuid(61), uuid(62), 2, sha('c'), 1, 1,
            "projector-test", NOW.plusSeconds(60)
        );
        port.context = context(port.event);
        port.items = List.of(
            item(63, "PASS", "PASS", 0.5, "campaign-a"),
            item(64, "BLOCK", "BLOCK", 0.5, "campaign-b")
        );
        port.usage = List.of(exactUsage(uuid(12), false));
        var projector = projector(port);

        assertThat(projector.processOne().block()).isTrue();
        assertThat(port.failureCode).isNull();
        assertThat(port.stored.technicalStatus())
            .isEqualTo("INSUFFICIENT_EVIDENCE");
        assertThat(port.stored.usageFacts()).singleElement()
            .satisfies(usage -> assertThat(usage.attributionStatus())
                .isEqualTo(CostAttributionStatus.UNAVAILABLE));
        assertThat(port.stored.metrics().stream()
            .filter(metric -> metric.metric() == MetricCode.COST)
            .findFirst().orElseThrow().reasonCode())
            .isEqualTo("USAGE_ATTRIBUTION_UNAVAILABLE");
    }

    @Test
    void partialAttributionCannotSatisfyTheCostGate() throws Exception {
        FakePort port = new FakePort();
        port.event = new ClaimedEvent(
            uuid(65), uuid(66), 2, sha('f'), 1, 1,
            "projector-test", NOW.plusSeconds(60)
        );
        port.context = context(port.event);
        port.items = List.of(
            item(67, "PASS", "PASS", 0.5, "campaign-a"),
            item(68, "BLOCK", "BLOCK", 0.5, "campaign-b")
        );
        port.usage = List.of(new UsageAttempt(
            uuid(20), uuid(12), CostAttributionStatus.PARTIAL,
            "SHARED_EXCHANGE_TOKEN_SHARE_V1", new BigDecimal("0.5"),
            100, 50, 250, "OLLAMA", "llama-test", "USD", true,
            null, true, null, null, NOW.minusSeconds(5)
        ));

        assertThat(projector(port).processOne().block()).isTrue();
        assertThat(port.stored.technicalStatus())
            .isEqualTo("INSUFFICIENT_EVIDENCE");
        assertThat(port.stored.usageFacts()).singleElement()
            .satisfies(usage -> assertThat(usage.attributionStatus())
                .isEqualTo(CostAttributionStatus.PARTIAL));
        assertThat(port.stored.metrics().stream()
            .filter(metric -> metric.metric() == MetricCode.COST)
            .findFirst().orElseThrow().reasonCode())
            .isEqualTo("PARTIAL_USAGE_ATTRIBUTION");
    }

    @Test
    void usageFactIdentityIncludesEvaluatorVersion() throws Exception {
        FakePort first = projectedPort(71, 72, uuid(12));
        FakePort second = projectedPort(73, 74, uuid(14));

        assertThat(projector(first).processOne().block()).isTrue();
        assertThat(projector(second).processOne().block()).isTrue();

        assertThat(first.stored.usageFacts().getFirst().attemptId())
            .isEqualTo(second.stored.usageFacts().getFirst().attemptId());
        assertThat(first.stored.usageFacts().getFirst().id())
            .isNotEqualTo(second.stored.usageFacts().getFirst().id());
    }

    @Test
    void rejectsProjectionWithoutFrozenTerminalCompletionTime() throws Exception {
        FakePort port = new FakePort();
        port.event = new ClaimedEvent(
            uuid(31), uuid(32), 1, sha('f'), 1, 1,
            "projector-test", NOW.plusSeconds(60)
        );
        port.context = context(port.event, null);
        var projector = new PushEvaluatorQualityObservationProjector(
            port,
            new PushEvaluatorQualityStatistics(),
            new PushEvaluatorQualityCanonicalizer(mapper),
            Clock.fixed(NOW, ZoneOffset.UTC),
            "projector-test"
        );

        assertThat(projector.processOne().block()).isTrue();
        assertThat(port.stored).isNull();
        assertThat(port.failureCode)
            .isEqualTo("COMPARISON_EVIDENCE_LINEAGE_INCOMPLETE");
    }

    private ProjectionContext context(ClaimedEvent event) throws Exception {
        return context(event, NOW.minusSeconds(1));
    }

    private ProjectionContext context(
        ClaimedEvent event,
        Instant runCompletedAt
    ) throws Exception {
        return context(event, runCompletedAt, uuid(12));
    }

    private ProjectionContext context(
        ClaimedEvent event,
        Instant runCompletedAt,
        UUID evaluatorVersionId
    ) throws Exception {
        return new ProjectionContext(
            event,
            "COMPLETED",
            "push-evaluator-quality-comparison-worker-v1",
            true,
            true,
            uuid(3),
            uuid(4),
            uuid(5),
            "READABILITY",
            EvidenceSource.PRODUCTION,
            ComparisonSide.CANDIDATE,
            uuid(6),
            uuid(7),
            uuid(8),
            uuid(9),
            sha('e'),
            evaluatorVersionId,
            3,
            sha('a'),
            sha('b'),
            sha('c'),
            sha('d'),
            "READY",
            2,
            2,
            0,
            2.0,
            uuid(13),
            mapper.readTree("""
                {
                  "riskMode": "FN_SENSITIVE",
                  "outcomeMapping": {
                    "PASS": "NEGATIVE",
                    "WARN": "POSITIVE",
                    "REVIEW": "POSITIVE",
                    "BLOCK": "POSITIVE",
                    "ABSTAIN": "ABSTAINED"
                  },
                  "numericOutcomeMapping": {
                    "threshold": 0.75,
                    "belowThreshold": "POSITIVE",
                    "atOrAboveThreshold": "NEGATIVE"
                  },
                  "technicalPolicy": {
                    "coverageFloor": 1.0,
                    "decisionCoverageFloor": 1.0,
                    "abstainRateCeiling": 0.0,
                    "unexpectedMissingCeiling": 0,
                    "unexpectedErrorCeiling": 0,
                    "hardSlos": {},
                    "costGateRequired": true
                  },
                  "statisticalPolicy": {
                    "confidenceLevel": 0.95,
                    "bootstrapReplications": 200,
                    "deterministicSeed": 731992
                  }
                }
                """),
            runCompletedAt
        );
    }

    private FakePort projectedPort(
        int eventSeed,
        int runSeed,
        UUID evaluatorVersionId
    ) throws Exception {
        FakePort port = new FakePort();
        port.event = new ClaimedEvent(
            uuid(eventSeed), uuid(runSeed), 2, sha('d'), 1, 1,
            "projector-test", NOW.plusSeconds(60)
        );
        port.context = context(
            port.event, NOW.minusSeconds(1), evaluatorVersionId
        );
        port.items = List.of(
            item(eventSeed + 10, "PASS", "PASS", 0.5, "campaign-a"),
            item(eventSeed + 11, "BLOCK", "BLOCK", 0.5, "campaign-b")
        );
        port.usage = List.of(exactUsage(evaluatorVersionId, true));
        return port;
    }

    private PushEvaluatorQualityObservationProjector projector(FakePort port) {
        return new PushEvaluatorQualityObservationProjector(
            port,
            new PushEvaluatorQualityStatistics(),
            new PushEvaluatorQualityCanonicalizer(mapper),
            Clock.fixed(NOW, ZoneOffset.UTC),
            "projector-test"
        );
    }

    private static UsageAttempt exactUsage(
        UUID evaluatorVersionId,
        boolean modelVerified
    ) {
        return new UsageAttempt(
            uuid(20), evaluatorVersionId, CostAttributionStatus.EXACT,
            "DIRECT_ATTEMPT_V1", BigDecimal.ONE,
            100, 50, 250, "OLLAMA", "llama-test", "USD",
            modelVerified, uuid(21), true, new BigDecimal("1.5"),
            new BigDecimal("2.0"), NOW.minusSeconds(5)
        );
    }

    private static double metric(FakePort port, MetricCode code) {
        return port.stored.metrics().stream()
            .filter(metric -> metric.metric() == code)
            .findFirst().orElseThrow().value();
    }

    private RawItem item(
        int seed,
        String expected,
        String actual,
        double probability,
        String cluster
    ) throws Exception {
        JsonNode oracle = mapper.readTree(("""
            {"evaluatorExpectations":{"READABILITY":{"decision":"%s"}}}
            """).formatted(expected));
        JsonNode prediction = mapper.readTree(("""
            {"READABILITY":{"decision":"ABSTAIN","score":%s,"findingCodes":[]}}
            """).formatted("PASS".equals(actual) ? "1.0" : "0.0"));
        return new RawItem(
            uuid(seed), seed, "COMPLETED", mapper.createObjectNode(), oracle,
            prediction, null, "transition-" + seed, cluster, probability
        );
    }

    private static String sha(char value) {
        return Character.toString(value).repeat(64);
    }

    private static UUID uuid(long value) {
        return new UUID(0, value);
    }

    private static final class FakePort
        implements PushEvaluatorQualityProjectionPort {
        private ClaimedEvent event;
        private ProjectionContext context;
        private List<RawItem> items = List.of();
        private List<UsageAttempt> usage = List.of();
        private ObservationProjection stored;
        private String failureCode;

        @Override
        public Mono<ClaimedEvent> claimNext(
            String workerId, Instant now, Instant leaseExpiresAt
        ) {
            return Mono.justOrEmpty(event);
        }

        @Override
        public Mono<ProjectionContext> loadContext(ClaimedEvent ignored) {
            return Mono.justOrEmpty(context);
        }

        @Override
        public Flux<RawItem> loadItems(ProjectionContext ignored) {
            return Flux.fromIterable(items);
        }

        @Override
        public Flux<UsageAttempt> loadUsage(ProjectionContext ignored) {
            return Flux.fromIterable(usage);
        }

        @Override
        public Flux<ReviewerVote> loadReviewerVotes(
            ProjectionContext ignored
        ) {
            return Flux.empty();
        }

        @Override
        public Mono<UUID> storeAndDeliver(
            ObservationProjection projection, String workerId, Instant now
        ) {
            stored = projection;
            return Mono.just(projection.id());
        }

        @Override
        public Mono<Void> deliverIgnored(
            ClaimedEvent ignored, String workerId, Instant now
        ) {
            return Mono.empty();
        }

        @Override
        public Mono<Void> fail(
            ClaimedEvent ignored, String workerId, String code,
            Instant now, Instant retryAt
        ) {
            failureCode = code;
            return Mono.empty();
        }
    }
}
