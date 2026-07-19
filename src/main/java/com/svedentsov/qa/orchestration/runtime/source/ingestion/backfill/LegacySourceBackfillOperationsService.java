package com.svedentsov.qa.orchestration.runtime.source.ingestion.backfill;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillDiagnostics;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillExecution;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.LegacySourceBackfillOperations;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillRun;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceBackfillStatus;
import com.svedentsov.qa.orchestration.runtime.source.ingestion.SourceIngestionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeoutException;

@Service
@Slf4j
public class LegacySourceBackfillOperationsService implements LegacySourceBackfillOperations {

    private final LegacySourceBackfillCoordinator coordinator;
    private final LegacySourceBackfillAdvisoryLock advisoryLock;
    private final SourceIngestionRepository ingestionRepository;
    private final LegacySourceBackfillDiagnosticsRepository diagnosticsRepository;
    private final LegacySourceBackfillProperties properties;
    private final ObjectMapper objectMapper;

    public LegacySourceBackfillOperationsService(
            LegacySourceBackfillCoordinator coordinator,
            LegacySourceBackfillAdvisoryLock advisoryLock,
            SourceIngestionRepository ingestionRepository,
            LegacySourceBackfillDiagnosticsRepository diagnosticsRepository,
            LegacySourceBackfillProperties properties,
            ObjectMapper objectMapper
    ) {
        this.coordinator = coordinator;
        this.advisoryLock = advisoryLock;
        this.ingestionRepository = ingestionRepository;
        this.diagnosticsRepository = diagnosticsRepository;
        this.properties = properties;
        this.objectMapper = objectMapper;
        properties.validate();
    }

    @Override
    public Mono<LegacySourceBackfillExecution> triggerStartup() {
        return executeBounded();
    }

    @Override
    public Mono<LegacySourceBackfillExecution> triggerManual() {
        if (!properties.isManualEnabled()) {
            return status().map(diagnostics -> new LegacySourceBackfillExecution(
                    LegacySourceBackfillExecution.Outcome.MANUAL_DISABLED,
                    diagnostics
            ));
        }
        return executeBounded();
    }

    @Override
    public Mono<LegacySourceBackfillDiagnostics> status() {
        Mono<Optional<SourceBackfillRun>> run = ingestionRepository
                .findBackfillByRunKey(properties.getRunKey())
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty());
        return Mono.zip(run, diagnosticsRepository.queueStats())
                .map(tuple -> new LegacySourceBackfillDiagnostics(
                        properties.isStartupEnabled(),
                        properties.isManualEnabled(),
                        properties.getRunKey(),
                        properties.getBatchSize(),
                        properties.getMaxBatchesPerInvocation(),
                        properties.getTimeout().toSeconds(),
                        tuple.getT1().map(this::toStatus).orElse(null),
                        tuple.getT2()
                ));
    }

    private Mono<LegacySourceBackfillExecution> executeBounded() {
        Duration timeout = properties.getTimeout();
        return advisoryLock.withLock(
                        properties.getAdvisoryLockKey(),
                        () -> runBatches(properties.getMaxBatchesPerInvocation())
                )
                .timeout(timeout)
                .flatMap(run -> execution(LegacySourceBackfillExecution.Outcome.EXECUTED))
                .switchIfEmpty(Mono.defer(() -> execution(
                        LegacySourceBackfillExecution.Outcome.LOCK_UNAVAILABLE
                )))
                .onErrorResume(TimeoutException.class, ignored -> execution(
                        LegacySourceBackfillExecution.Outcome.TIMED_OUT
                ))
                .doOnNext(this::structuredLog);
    }

    private Mono<SourceBackfillRun> runBatches(int remaining) {
        return coordinator.runBatch(properties.getRunKey(), properties.getBatchSize())
                .flatMap(run -> run.status() == SourceBackfillStatus.RUNNING && remaining > 1
                        ? runBatches(remaining - 1)
                        : Mono.just(run));
    }

    private Mono<LegacySourceBackfillExecution> execution(
            LegacySourceBackfillExecution.Outcome outcome
    ) {
        return status().map(diagnostics -> new LegacySourceBackfillExecution(outcome, diagnostics));
    }

    private LegacySourceBackfillDiagnostics.RunStatus toStatus(SourceBackfillRun run) {
        return new LegacySourceBackfillDiagnostics.RunStatus(
                run.runId(),
                run.status(),
                run.counters(),
                checkpointFileId(run.checkpointJson()),
                run.errorCode(),
                run.startedAt(),
                run.updatedAt(),
                run.finishedAt()
        );
    }

    private UUID checkpointFileId(String checkpointJson) {
        try {
            JsonNode checkpoint = objectMapper.readTree(checkpointJson);
            JsonNode lastFileId = checkpoint.path("lastFileId");
            return lastFileId.isMissingNode() || lastFileId.isNull() || lastFileId.asText().isBlank()
                    ? null
                    : UUID.fromString(lastFileId.asText());
        } catch (Exception error) {
            log.warn("Legacy source backfill checkpoint could not be rendered in diagnostics");
            return null;
        }
    }

    private void structuredLog(LegacySourceBackfillExecution execution) {
        LegacySourceBackfillDiagnostics.RunStatus run = execution.diagnostics().run();
        if (run == null) {
            log.info("legacy_source_backfill outcome={} runKey={} runStatus=NOT_STARTED",
                    execution.outcome(), execution.diagnostics().runKey());
            return;
        }
        log.info(
                "legacy_source_backfill outcome={} runKey={} runId={} runStatus={} discovered={} migrated={} reconciled={} quarantined={} failed={} extractionPending={} indexingPending={} deadLettered={}",
                execution.outcome(),
                execution.diagnostics().runKey(),
                run.runId(),
                run.status(),
                run.counters().discovered(),
                run.counters().migrated(),
                run.counters().reconciled(),
                run.counters().quarantined(),
                run.counters().failed(),
                execution.diagnostics().queue().extractionPending(),
                execution.diagnostics().queue().indexingPending(),
                execution.diagnostics().queue().deadLettered()
        );
    }
}
