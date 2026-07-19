package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Disabled-by-default startup recovery, bounded retention, and sanitized operational diagnostics.
 */
@Slf4j
@Component
public class AgentRuntimeTranscriptOperations {

    private final AgentRuntimeRecoveryCoordinator recoveryCoordinator;
    private final AgentRuntimeTranscriptService transcript;
    private final AgentWorkflowProperties properties;
    private final AgentRuntimeTranscriptMetrics metrics;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;

    AgentRuntimeTranscriptOperations(
        AgentRuntimeRecoveryCoordinator recoveryCoordinator,
        AgentRuntimeTranscriptService transcript,
        AgentWorkflowProperties properties,
        AgentRuntimeTranscriptMetrics metrics,
        OrchestrationTimeSource timeSource,
        OrchestrationBackgroundProcessSupervisor backgroundSupervisor
    ) {
        this(
            recoveryCoordinator, transcript, properties, metrics, timeSource,
            backgroundSupervisor, new SystemOrchestrationIdSource());
    }

    @org.springframework.beans.factory.annotation.Autowired
    AgentRuntimeTranscriptOperations(
        AgentRuntimeRecoveryCoordinator recoveryCoordinator,
        AgentRuntimeTranscriptService transcript,
        AgentWorkflowProperties properties,
        AgentRuntimeTranscriptMetrics metrics,
        OrchestrationTimeSource timeSource,
        OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
        OrchestrationIdSource idSource
    ) {
        this.recoveryCoordinator = Objects.requireNonNull(recoveryCoordinator, "recoveryCoordinator");
        this.transcript = Objects.requireNonNull(transcript, "transcript");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.metrics = Objects.requireNonNull(metrics, "metrics");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
        this.backgroundSupervisor = Objects.requireNonNull(
            backgroundSupervisor, "backgroundSupervisor"
        );
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        if (!transcript.enabled() || !properties.isNativeToolTranscriptStartupRecoveryEnabled()) {
            return;
        }
        backgroundSupervisor.launch(
                "native-transcript-startup-recovery",
                recoverBatch("startup-" + idSource.next("agent-runtime-native-startup-recovery"))
                        .collectList()
                        .doOnNext(outcomes -> log.info(
                                "Native transcript startup recovery inspected {} run(s)", outcomes.size()))
                        .then()
        );
    }

    public Flux<AgentRuntimeRecoveryOutcome> recoverBatch(String workerId) {
        return recoveryCoordinator.recoverBatch(
            workerId,
            Math.max(1, properties.getNativeToolTranscriptRecoveryBatchSize())
        );
    }

    public Mono<AgentRuntimeRecoveryOutcome> recoverOne(UUID runId, String workerId) {
        return recoveryCoordinator.recoverOne(runId, workerId);
    }

    public Mono<Map<String, Object>> diagnostics() {
        if (!transcript.enabled()) {
            return Mono.just(Map.of("enabled", false));
        }
        return Flux.fromArray(AgentRuntimeNativeRunStatus.values())
            .concatMap(status -> transcript.count(status).map(count -> Map.entry(status.name(), count)))
            .collectMap(Map.Entry::getKey, Map.Entry::getValue, LinkedHashMap::new)
            .map(counts -> {
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("enabled", true);
                result.put("startupRecoveryEnabled", properties.isNativeToolTranscriptStartupRecoveryEnabled());
                result.put("runCounts", Map.copyOf(counts));
                result.put("recoveryBatchSize", Math.max(1, properties.getNativeToolTranscriptRecoveryBatchSize()));
                result.put("recoveryLeaseSeconds", transcript.effectiveRecoveryLeaseSeconds());
                result.put("recoveryStaleSeconds", transcript.effectiveRecoveryStaleSeconds());
                result.put("retentionDays", Math.max(1, properties.getNativeToolTranscriptRetentionDays()));
                return Map.copyOf(result);
            });
    }

    @Scheduled(cron = "${app.agent-workflow.native-tool-transcript-cleanup-cron:0 37 3 * * *}")
    public void cleanupTerminalRuns() {
        if (!transcript.enabled()) {
            return;
        }
        Instant cutoff = timeSource.now().minus(
            Math.max(1, properties.getNativeToolTranscriptRetentionDays()),
            ChronoUnit.DAYS
        );
        backgroundSupervisor.launch(
                "native-transcript-retention",
                transcript.deleteTerminalBefore(cutoff)
                        .doOnNext(deleted -> {
                            metrics.recordRetention(deleted);
                            if (deleted > 0) {
                                log.info("Native transcript retention deleted {} terminal run(s)", deleted);
                            }
                        })
                        .then()
        );
    }
}
