package com.svedentsov.qa.ingestion.domain;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.indexing.IndexingPipelineService;
import com.svedentsov.qa.indexing.IndexingRequest;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationService;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationLease;
import com.svedentsov.qa.ingestion.domain.model.DocumentJob;
import com.svedentsov.qa.optimization.DocumentEnhancerAgent;
import com.svedentsov.qa.optimization.model.EnhancedMetadata;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.tokenization.TokenizationService;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.reactor.bulkhead.operator.BulkheadOperator;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.util.context.Context;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentProcessingWorker {

    private final DocumentJobRepository jobRepository;
    private final IndexingPipelineService indexingPipelineService;
    private final DocumentEnhancerAgent enhancerAgent;
    private final BulkheadRegistry bulkheadRegistry;
    private final TokenizationService tokenizationService;
    private final BackgroundAuthorizationService backgroundAuthorizationService;

    private static final String MDC_REQUEST_ID_KEY = "requestId";
    private static final String BULKHEAD_NAME = "documentIngestion";
    private static final int MAX_CONTEXT_TOKENS_FOR_ANALYSIS = 15_000;

    private static final int MAX_CONCURRENT_JOBS = 2;
    private static final long MAX_WAIT_DURATION_MILLIS = 5000;

    private Bulkhead bulkhead;

    @PostConstruct
    public void init() {
        // Используем существующую конфигурацию или создаем дефолтную, если в yaml нет настроек
        this.bulkhead = bulkheadRegistry.bulkhead(BULKHEAD_NAME, BulkheadConfig.custom()
                .maxConcurrentCalls(MAX_CONCURRENT_JOBS)
                .maxWaitDuration(Duration.ofMillis(MAX_WAIT_DURATION_MILLIS))
                .build());

        this.bulkhead.getEventPublisher()
                .onCallRejected(event -> log.warn("Ingestion job rejected due to high load: {}", event));
    }

    public Mono<Void> processDocument(UUID jobId) {
        return processDocument(jobId, null);
    }

    public Mono<Void> processDocument(
            UUID jobId,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        return Mono.defer(() -> executeProcessing(jobId, authorizationSnapshot))
                .transformDeferred(BulkheadOperator.of(bulkhead))
                .subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(e -> {
                    log.error("Failed to schedule document processing for Job ID {}: {}", jobId, e.getMessage());
                    return Mono.empty();
                });
    }

    private Mono<Void> executeProcessing(
            UUID jobId,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        String requestId = "ingest-" + jobId.toString().substring(0, 8);

        return jobRepository.findById(jobId)
                .switchIfEmpty(Mono.error(new ProcessingException("Job not found: " + jobId)))
                .doOnNext(job -> log.info("Starting processing for document: {}", job.getSourceName()))
                .flatMap(job -> processJobLogic(job, authorizationSnapshot))
                .flatMap(job -> updateJobStatus(job, null))
                .onErrorResume(e -> handleProcessingError(jobId, e))
                .contextWrite(Context.of(MDC_REQUEST_ID_KEY, requestId));
    }

    private Mono<DocumentJob> processJobLogic(
            DocumentJob job,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        // Безопасное усечение текста с использованием токенизатора
        String textForAgent = tokenizationService.truncate(
                job.getTextContent(),
                MAX_CONTEXT_TOKENS_FOR_ANALYSIS
        );

        log.debug("Calling AI Agent for metadata enhancement...");

        Mono<AgentResult> enhancement = authorizationSnapshot == null
                ? enhancerAgent.execute(new AgentContext(Map.of("document_text", textForAgent)))
                : backgroundAuthorizationService.authorizeSideEffect(
                        authorizationSnapshot,
                        () -> enhancerAgent.execute(new AgentContext(Map.of(
                                "document_text", textForAgent))));

        return enhancement
                .map(this::extractEnhancedMetadata)
                .flatMap(enhancedMetadata -> runIndexingPipeline(
                        job,
                        enhancedMetadata,
                        authorizationSnapshot))
                .thenReturn(job);
    }

    private Mono<Void> runIndexingPipeline(
            DocumentJob job,
            EnhancedMetadata enhancedMetadata,
            BackgroundAuthorizationLease authorizationSnapshot
    ) {
        Map<String, Object> finalMetadata = new HashMap<>(job.getMetadata());
        finalMetadata.put("summary", enhancedMetadata.summary());
        finalMetadata.put("keywords", enhancedMetadata.keywords());

        IndexingRequest indexingRequest = new IndexingRequest(
                job.getId().toString(),
                job.getSourceName(),
                job.getTextContent(),
                finalMetadata
        );

        log.debug("Enhancement complete. Starting indexing pipeline...");
        return authorizationSnapshot == null
                ? indexingPipelineService.process(indexingRequest)
                : backgroundAuthorizationService.authorizeSideEffect(
                        authorizationSnapshot,
                        () -> indexingPipelineService.process(indexingRequest));
    }

    private Mono<Void> handleProcessingError(UUID jobId, Throwable error) {
        log.error("Critical error processing job {}: {}", jobId, error.getMessage(), error);
        return jobRepository.findById(jobId)
                .flatMap(job -> updateJobStatus(job, error.getMessage()));
    }

    private Mono<Void> updateJobStatus(DocumentJob job, String errorMessage) {
        if (errorMessage == null) {
            job.markAsCompleted();
            log.info("Job {} completed successfully.", job.getId());
        } else {
            job.markAsFailed(errorMessage);
        }
        return jobRepository.save(job).then();
    }

    private EnhancedMetadata extractEnhancedMetadata(AgentResult result) {
        if (result.details().get("enhancedMetadata") instanceof EnhancedMetadata meta) {
            return meta;
        }
        throw new ProcessingException("Invalid response from DocumentEnhancer agent: missing metadata payload.");
    }
}
