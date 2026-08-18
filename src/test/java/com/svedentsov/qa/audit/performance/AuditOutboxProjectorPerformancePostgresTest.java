package com.svedentsov.qa.audit.performance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.application.AuditIngestionMetrics;
import com.svedentsov.qa.audit.application.AuditOutboxProjector;
import com.svedentsov.qa.audit.application.DefaultAuditOutboxWriter;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditEventEnvelope;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxHealthSnapshot;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRecord;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditEventStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Flux;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in synthetic acceptance/performance profile for the production Audit outbox path.
 * The generated report is deliberately labelled as non-production evidence.
 */
@EnabledIfSystemProperty(named = "audit.outbox.performance.enabled", matches = "true")
class AuditOutboxProjectorPerformancePostgresTest {

    private static final String IMAGE = "postgres:16-alpine";
    private static final String SOURCE_SYSTEM = "audit-outbox-performance";
    private static final String BURST_RECORD_TYPE = "synthetic_settings_burst";
    private static final String CRASH_RECORD_TYPE = "synthetic_lease_handoff";
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(IMAGE)
            .withDatabaseName("qa_agent_platform_audit_outbox_performance")
            .withUsername("qa")
            .withPassword("qa");

    private static DatabaseClient databaseClient;
    private static DefaultAuditOutboxWriter outboxWriter;
    private static AuditOutboxRepository outboxRepository;
    private static PostgresAuditEventStore eventStore;
    private static AuditOutboxProjector projector;
    private static Profile profile;
    private static String executionId;

    @BeforeAll
    static void setUp() throws Exception {
        profile = Profile.fromSystemProperties();
        executionId = UUID.randomUUID().toString();
        POSTGRES.start();
        try (Connection connection = POSTGRES.createConnection("");
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_query NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention NOLOGIN");
            statement.execute("CREATE ROLE qa_audit_retention_operator NOLOGIN");
            statement.execute("""
                    CREATE TABLE async_tasks (
                        id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                        session_id UUID,
                        status VARCHAR(50) NOT NULL,
                        error_message TEXT,
                        created_at TIMESTAMPTZ NOT NULL,
                        updated_at TIMESTAMPTZ NOT NULL
                    )
                    """);
            createSchedulerSourceTables(statement);
        }
        Flyway flyway = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .baselineVersion("410")
                .target("430")
                .load();
        flyway.baseline();
        flyway.migrate();

        String r2dbcUrl = "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                POSTGRES.getUsername(), POSTGRES.getPassword(), POSTGRES.getHost(),
                POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), POSTGRES.getDatabaseName()
        );
        ConnectionFactory connectionFactory = ConnectionFactories.get(r2dbcUrl);
        databaseClient = DatabaseClient.create(connectionFactory);
        AuditEventFactory eventFactory = new AuditEventFactory(MAPPER, "synthetic-performance");
        outboxRepository = new AuditOutboxRepository(databaseClient, eventFactory);
        outboxWriter = new DefaultAuditOutboxWriter(eventFactory, outboxRepository);
        eventStore = new PostgresAuditEventStore(databaseClient, MAPPER, eventFactory);
        projector = new AuditOutboxProjector(
                outboxRepository,
                eventStore,
                eventFactory,
                MAPPER,
                new AuditIngestionMetrics(new SimpleMeterRegistry()),
                5
        );
    }

    @AfterAll
    static void tearDown() {
        POSTGRES.stop();
    }

    @Test
    void projectsBoundedBurstWithinFreshnessSloWithoutLossAndRecoversExpiredLease() throws Exception {
        Instant startedAt = Instant.now();
        long enqueueStarted = System.nanoTime();
        Flux.range(0, profile.burstRows())
                .flatMap(index -> outboxWriter.enqueue(
                        burstDraft(index), trustedContext("burst-" + index)
                ), profile.enqueueConcurrency())
                .then()
                .block(profile.timeout());
        double enqueueMillis = elapsedMillis(enqueueStarted);

        assertThat(count("audit_event_outbox", "status = 'PENDING'"))
                .as("all valid burst events are durable while the projector is unavailable")
                .isEqualTo(profile.burstRows());
        AuditOutboxHealthSnapshot backlogBeforeProjection = outboxRepository.healthSnapshot()
                .block(profile.timeout());
        assertThat(backlogBeforeProjection).isNotNull();
        assertThat(backlogBeforeProjection.claimable()).isEqualTo(profile.burstRows());
        assertThat(backlogBeforeProjection.quarantined()).isZero();
        assertThat(count("audit_events", "source_system = '" + SOURCE_SYSTEM + "'"))
                .as("the disabled projector cannot make async events visible prematurely")
                .isZero();

        long projectionStarted = System.nanoTime();
        long projected = drainBurst();
        double projectionMillis = elapsedMillis(projectionStarted);
        List<FreshnessSample> freshness = freshnessSamples();
        double endToEndP95Millis = percentile95(
                freshness.stream().map(FreshnessSample::endToEndMillis).toList()
        );
        double queueP95Millis = percentile95(
                freshness.stream().map(FreshnessSample::queueMillis).toList()
        );

        assertThat(projected).isEqualTo(profile.burstRows());
        assertThat(freshness).hasSize(profile.burstRows());
        assertThat(endToEndP95Millis)
                .as("PERF-005 end-to-end outbox freshness p95")
                .isLessThanOrEqualTo(profile.freshnessBudgetMillis());
        assertThat(count("audit_events", "source_system = '" + SOURCE_SYSTEM
                + "' AND source_record_type = '" + BURST_RECORD_TYPE + "'"))
                .isEqualTo(profile.burstRows());
        assertThat(countDistinctEventIds(BURST_RECORD_TYPE)).isEqualTo(profile.burstRows());
        assertThat(count("audit_event_outbox", "status = 'PUBLISHED'"))
                .isEqualTo(profile.burstRows());
        assertThat(count("audit_event_outbox", "status = 'QUARANTINED'"))
                .isZero();
        assertThat(projector.projectBatch("post-burst-empty-probe", 100, Duration.ofSeconds(10)).block())
                .isZero();
        AuditOutboxHealthSnapshot backlogAfterProjection = outboxRepository.healthSnapshot()
                .block(profile.timeout());
        assertThat(backlogAfterProjection).isNotNull();
        assertThat(backlogAfterProjection.claimable()).isZero();
        assertThat(backlogAfterProjection.processing()).isZero();
        assertThat(backlogAfterProjection.quarantined()).isZero();

        LeaseHandoffEvidence leaseHandoff = exerciseLeaseHandoff();
        Path reportDirectory = writeEvidence(
                startedAt,
                enqueueMillis,
                projectionMillis,
                freshness,
                endToEndP95Millis,
                queueP95Millis,
                backlogBeforeProjection,
                backlogAfterProjection,
                leaseHandoff
        );
        assertThat(reportDirectory.resolve("summary.json")).exists();
        assertThat(reportDirectory.resolve("freshness-samples.json")).exists();
    }

    private static long drainBurst() {
        long projected = 0L;
        int rounds = 0;
        int maximumRounds = Math.max(4,
                (int) Math.ceil((double) profile.burstRows()
                        / (profile.projectorWorkers() * profile.claimBatchSize())) + 4);
        while (projected < profile.burstRows() && rounds++ < maximumRounds) {
            List<Long> counts = Flux.range(0, profile.projectorWorkers())
                    .flatMap(worker -> projector.projectBatch(
                            "burst-projector-" + worker,
                            profile.claimBatchSize(),
                            Duration.ofSeconds(30)
                    ), profile.projectorWorkers())
                    .collectList()
                    .block(profile.timeout());
            assertThat(counts).isNotNull();
            long round = counts.stream().mapToLong(Long::longValue).sum();
            projected += round;
            if (round == 0L) {
                break;
            }
        }
        return projected;
    }

    private static LeaseHandoffEvidence exerciseLeaseHandoff() throws Exception {
        String sourceRecordId = "lease-handoff-" + executionId;
        outboxWriter.enqueue(
                settingsDraft(CRASH_RECORD_TYPE, sourceRecordId, 0, "synthetic.lease-handoff"),
                trustedContext("lease-handoff")
        ).block(profile.timeout());

        AuditOutboxRecord staleClaim = outboxRepository
                .claimBatch("projector-before-crash", 10, Duration.ofSeconds(30))
                .single()
                .block(profile.timeout());
        assertThat(staleClaim).isNotNull();
        AuditEventEnvelope insertedBeforeCrash = MAPPER.readValue(
                staleClaim.payloadJson(), AuditEventEnvelope.class
        );
        assertThat(insertedBeforeCrash.eventId()).isEqualTo(staleClaim.eventId());
        // Model the sharp crash point: canonical INSERT committed, outbox status did not.
        // The next owner must replay the same envelope idempotently and fence this stale claim.
        eventStore.append(insertedBeforeCrash).block(profile.timeout());
        databaseClient.sql("""
                        UPDATE audit_event_outbox
                           SET lease_until = now() - interval '1 second'
                         WHERE outbox_id = :outboxId
                        """)
                .bind("outboxId", staleClaim.outboxId())
                .then()
                .block(profile.timeout());

        Long recovered = projector.projectBatch(
                "projector-after-crash", 10, Duration.ofSeconds(30)
        ).block(profile.timeout());
        assertThat(recovered).isEqualTo(1L);
        assertThat(outboxRepository.markPublished(staleClaim).block(profile.timeout())).isFalse();
        assertThat(count("audit_events", "source_system = '" + SOURCE_SYSTEM
                + "' AND source_record_type = '" + CRASH_RECORD_TYPE + "'"))
                .isEqualTo(1L);
        assertThat(count("audit_event_outbox", "outbox_id = '" + staleClaim.outboxId()
                + "' AND status = 'PUBLISHED' AND attempt_count = 2"))
                .isEqualTo(1L);
        assertThat(count("audit_event_outbox", "status = 'QUARANTINED'"))
                .isZero();
        return new LeaseHandoffEvidence(
                2, "AFTER_CANONICAL_INSERT_BEFORE_OUTBOX_PUBLISH", true, true
        );
    }

    private static AuditEventDraft burstDraft(int index) {
        return settingsDraft(
                BURST_RECORD_TYPE,
                "burst-" + executionId + '-' + index,
                index,
                "synthetic.burst." + index
        );
    }

    private static AuditEventDraft settingsDraft(
            String recordType,
            String sourceRecordId,
            long sequence,
            String settingKey
    ) {
        return new AuditEventDraft(
                "system.settings.updated",
                (short) 1,
                Instant.now(),
                AuditOutcome.SUCCESS,
                null,
                null,
                new AuditTarget("SYSTEM_SETTING", settingKey, null),
                new AuditSource(
                        SOURCE_SYSTEM, recordType, sourceRecordId, sequence, AuditProvenance.NATIVE
                ),
                List.of(Map.of(
                        "field", "policyState",
                        "before", "UNSET",
                        "after", "CONFIGURED"
                )),
                Map.of("configurationKeys", List.of(settingKey))
        );
    }

    private static TrustedAuditContext trustedContext(String correlationId) {
        return new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.SYSTEM, "audit-performance-projector", null),
                null,
                null,
                null,
                "internal",
                null,
                "127.0.0.1",
                "audit-outbox-performance-test",
                AuditResourceScope.instance(),
                new AuditCorrelation(
                        "request-" + correlationId,
                        correlationId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                )
        );
    }

    private static List<FreshnessSample> freshnessSamples() {
        return databaseClient.sql("""
                        SELECT event.source_sequence,
                               GREATEST(
                                   0,
                                   EXTRACT(EPOCH FROM (outbox.published_at - event.recorded_at)) * 1000
                               ) AS end_to_end_millis,
                               GREATEST(
                                   0,
                                   EXTRACT(EPOCH FROM (outbox.published_at - outbox.created_at)) * 1000
                               ) AS queue_millis
                          FROM audit_event_outbox outbox
                          JOIN audit_events event ON event.event_id = outbox.event_id
                         WHERE event.source_system = :sourceSystem
                           AND event.source_record_type = :recordType
                           AND outbox.status = 'PUBLISHED'
                         ORDER BY event.source_sequence
                        """)
                .bind("sourceSystem", SOURCE_SYSTEM)
                .bind("recordType", BURST_RECORD_TYPE)
                .map((row, metadata) -> new FreshnessSample(
                        row.get("source_sequence", Long.class),
                        number(row.get("end_to_end_millis", Number.class)),
                        number(row.get("queue_millis", Number.class))
                ))
                .all()
                .collectList()
                .block(profile.timeout());
    }

    private static long countDistinctEventIds(String recordType) {
        Long value = databaseClient.sql("""
                        SELECT count(DISTINCT event.event_id) AS value
                          FROM audit_events event
                         WHERE event.source_system = :sourceSystem
                           AND event.source_record_type = :recordType
                        """)
                .bind("sourceSystem", SOURCE_SYSTEM)
                .bind("recordType", recordType)
                .map((row, metadata) -> row.get("value", Long.class))
                .one()
                .block(profile.timeout());
        return value == null ? 0L : value;
    }

    private static long count(String table, String predicate) {
        Long value = databaseClient.sql(
                        "SELECT count(*) AS value FROM " + table + " WHERE " + predicate
                )
                .map((row, metadata) -> row.get("value", Long.class))
                .one()
                .block(profile.timeout());
        return value == null ? 0L : value;
    }

    private static Path writeEvidence(
            Instant startedAt,
            double enqueueMillis,
            double projectionMillis,
            List<FreshnessSample> freshness,
            double endToEndP95Millis,
            double queueP95Millis,
            AuditOutboxHealthSnapshot backlogBeforeProjection,
            AuditOutboxHealthSnapshot backlogAfterProjection,
            LeaseHandoffEvidence leaseHandoff
    ) throws Exception {
        Path directory = Path.of(System.getProperty(
                "audit.outbox.performance.reportDir",
                "build/reports/audit-outbox-performance"
        ));
        Files.createDirectories(directory);
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(
                directory.resolve("freshness-samples.json").toFile(), freshness
        );

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("evidenceType", "SYNTHETIC_AUDIT_OUTBOX_PROJECTOR_PERFORMANCE");
        evidence.put("synthetic", true);
        evidence.put("productionMeasurement", false);
        evidence.put("limitation",
                "Testcontainers PostgreSQL evidence; it is not a stage soak, alert drill or production observation.");
        evidence.put("coveredAssertions", List.of(
                "PERF-005",
                "RES-002_DURABLE_OUTBOX_AND_BACKLOG_PORTION",
                "RES-003",
                "RES-005"
        ));
        evidence.put("buildId", System.getProperty("audit.outbox.performance.buildId", "local-unassigned"));
        evidence.put("startedAt", startedAt.toString());
        evidence.put("finishedAt", Instant.now().toString());
        evidence.put("postgresImage", IMAGE);
        evidence.put("burstRows", profile.burstRows());
        evidence.put("enqueueConcurrency", profile.enqueueConcurrency());
        evidence.put("projectorWorkers", profile.projectorWorkers());
        evidence.put("claimBatchSize", profile.claimBatchSize());
        evidence.put("enqueueMillis", enqueueMillis);
        evidence.put("projectionMillis", projectionMillis);
        evidence.put("freshnessSampleCount", freshness.size());
        evidence.put("endToEndFreshnessP95Millis", endToEndP95Millis);
        evidence.put("queueFreshnessP95Millis", queueP95Millis);
        evidence.put("endToEndFreshnessMaxMillis", freshness.stream()
                .map(FreshnessSample::endToEndMillis)
                .max(Comparator.naturalOrder())
                .orElse(0.0d));
        evidence.put("freshnessBudgetMillis", profile.freshnessBudgetMillis());
        evidence.put("backlogBeforeProjection", backlogBeforeProjection);
        evidence.put("backlogAfterProjection", backlogAfterProjection);
        evidence.put("publishedRows", count("audit_event_outbox", "status = 'PUBLISHED'"));
        evidence.put("quarantinedRows", count("audit_event_outbox", "status = 'QUARANTINED'"));
        evidence.put("leaseHandoff", leaseHandoff);
        evidence.put("freshnessSamplesFile", "freshness-samples.json");
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(
                directory.resolve("summary.json").toFile(), evidence
        );
        return directory;
    }

    private static double percentile95(List<Double> values) {
        assertThat(values).isNotEmpty();
        List<Double> sorted = values.stream().sorted().toList();
        int index = Math.max(0, (int) Math.ceil(sorted.size() * 0.95d) - 1);
        return sorted.get(index);
    }

    private static double number(Number value) {
        return value == null ? 0.0d : value.doubleValue();
    }

    private static double elapsedMillis(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000.0d;
    }

    private record FreshnessSample(
            long syntheticSequence,
            double endToEndMillis,
            double queueMillis
    ) {
    }

    private record LeaseHandoffEvidence(
            int finalAttemptCount,
            String simulatedCrashPoint,
            boolean staleClaimFenced,
            boolean canonicalExactlyOnce
    ) {
    }

    private record Profile(
            int burstRows,
            int enqueueConcurrency,
            int projectorWorkers,
            int claimBatchSize,
            double freshnessBudgetMillis,
            Duration timeout
    ) {
        static Profile fromSystemProperties() {
            int burstRows = integer("audit.outbox.performance.burstRows", 1_000);
            if (burstRows < 1_000 || burstRows > 100_000) {
                throw new IllegalArgumentException(
                        "audit.outbox.performance.burstRows must be between 1000 and 100000"
                );
            }
            int enqueueConcurrency = integer("audit.outbox.performance.enqueueConcurrency", 32);
            int projectorWorkers = integer("audit.outbox.performance.projectorWorkers", 4);
            int claimBatchSize = integer("audit.outbox.performance.claimBatchSize", 250);
            if (enqueueConcurrency > 128 || projectorWorkers > 16 || claimBatchSize > 500) {
                throw new IllegalArgumentException("Audit outbox performance concurrency is unbounded");
            }
            double freshnessBudgetMillis = decimal(
                    "audit.outbox.performance.freshnessBudgetMillis", 30_000.0d
            );
            return new Profile(
                    burstRows,
                    enqueueConcurrency,
                    projectorWorkers,
                    claimBatchSize,
                    freshnessBudgetMillis,
                    Duration.ofMinutes(integer("audit.outbox.performance.timeoutMinutes", 5))
            );
        }

        private static int integer(String property, int defaultValue) {
            int value = Integer.parseInt(System.getProperty(property, Integer.toString(defaultValue)));
            if (value < 1) {
                throw new IllegalArgumentException(property + " must be positive");
            }
            return value;
        }

        private static double decimal(String property, double defaultValue) {
            double value = Double.parseDouble(System.getProperty(property, Double.toString(defaultValue)));
            if (!Double.isFinite(value) || value <= 0.0d) {
                throw new IllegalArgumentException(property + " must be a positive finite number");
            }
            return value;
        }
    }
}
