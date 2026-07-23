package com.svedentsov.qa.orchestration.runtime.source.tool;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeAuthorizedEvidenceAppend;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceDraft;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceLedgerService;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceRecord;
import com.svedentsov.qa.orchestration.runtime.evidence.EvidenceRetrievalMethod;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.orchestration.runtime.source.SourceBindingValidationException;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.orchestration.runtime.source.SourceToolRegistryItem;
import com.svedentsov.qa.orchestration.runtime.source.SourceToolRegistryPage;
import com.svedentsov.qa.orchestration.runtime.source.SourceToolRegistryService;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.time.Duration;

/** Executes core source tools and returns only safe, bounded observations. */
@Service
public class SourceToolRuntimeService {

    private static final String TRUST_BOUNDARY = "UNTRUSTED_SOURCE_CONTENT";
    private static final Logger log = LoggerFactory.getLogger(SourceToolRuntimeService.class);

    private final SourceToolRegistryService registryService;
    private final SourceToolContentRepository contentRepository;
    private final AgentRuntimeEvidenceLedgerService evidenceLedgerService;
    private final SourceToolReadFaultInjector readFaultInjector;
    private final SourceToolAccessAuditTrail accessAuditTrail;
    private final ObjectMapper objectMapper;

    @Autowired
    SourceToolRuntimeService(
            SourceToolRegistryService registryService,
            SourceToolContentRepository contentRepository,
            AgentRuntimeEvidenceLedgerService evidenceLedgerService,
            SourceToolReadFaultInjector readFaultInjector,
            SourceToolAccessAuditTrail accessAuditTrail,
            ObjectMapper objectMapper
    ) {
        this.registryService = Objects.requireNonNull(registryService, "registryService");
        this.contentRepository = Objects.requireNonNull(contentRepository, "contentRepository");
        this.evidenceLedgerService = Objects.requireNonNull(evidenceLedgerService, "evidenceLedgerService");
        this.readFaultInjector = Objects.requireNonNull(readFaultInjector, "readFaultInjector");
        this.accessAuditTrail = Objects.requireNonNull(accessAuditTrail, "accessAuditTrail");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    SourceToolRuntimeService(
            SourceToolRegistryService registryService,
            SourceToolContentRepository contentRepository,
            AgentRuntimeEvidenceLedgerService evidenceLedgerService,
            ObjectMapper objectMapper
    ) {
        this(
                registryService,
                contentRepository,
                evidenceLedgerService,
                new SourceToolReadFaultInjector(false, Duration.ofMillis(1)),
                (tool, correlation, sourceId) -> Mono.empty(),
                objectMapper
        );
    }

    public Mono<AgentRuntimeObservation> execute(
            SourceToolName tool,
            Map<String, Object> rawArguments,
            AgentRuntimeState state
    ) {
        return Mono.defer(() -> {
                    SourceToolName sourceTool = Objects.requireNonNull(tool, "tool");
                    AgentRuntimeCorrelationIds correlation = requireCorrelation(state);
                    return switch (sourceTool) {
                        case SOURCE_LIST -> executeList(
                                SourceToolArguments.list(rawArguments),
                                correlation
                        );
                        case SOURCE_RESOLVE -> executeResolve(
                                SourceToolArguments.resolve(rawArguments),
                                correlation
                        );
                        case SOURCE_READ -> executeRead(
                                SourceToolArguments.read(rawArguments),
                                correlation,
                                state.iteration()
                        );
                        case SOURCE_SEARCH -> executeSearch(
                                SourceToolArguments.search(rawArguments),
                                correlation,
                                state.iteration()
                        );
                    };
                })
                .onErrorResume(error -> failureObservationWithAudit(tool, state, error));
    }

    private Mono<AgentRuntimeObservation> failureObservationWithAudit(
            SourceToolName tool,
            AgentRuntimeState state,
            Throwable error
    ) {
        AgentRuntimeObservation observation = failureObservation(tool, error);
        if (!(error instanceof SourceResolutionException sourceError)
                || sourceError.internalCode() != SourceFailureCode.SOURCE_FORBIDDEN) {
            return Mono.just(observation);
        }
        AgentRuntimeCorrelationIds correlation = state == null
                ? null
                : AgentRuntimeCorrelationIds.from(state.context());
        return accessAuditTrail.sourceReadDenied(tool, correlation, sourceError.sourceId())
                .onErrorResume(auditError -> {
                    log.error("Failed to persist protected source-tool access denial", auditError);
                    return Mono.empty();
                })
                .thenReturn(observation);
    }

    private Mono<AgentRuntimeObservation> executeList(
            SourceToolArguments.ListArguments arguments,
            AgentRuntimeCorrelationIds correlation
    ) {
        return registryService.list(correlation, arguments.cursor(), arguments.limit())
                .flatMap(page -> page.items().isEmpty()
                        ? Mono.error(new SourceResolutionException(SourceFailureCode.SOURCE_NOT_BOUND, null))
                        : Mono.just(success(
                                SourceToolName.SOURCE_LIST,
                                "Authorized source versions are available.",
                                listResult(page)
                        )));
    }

    private Mono<AgentRuntimeObservation> executeResolve(
            SourceToolArguments.ResolveArguments arguments,
            AgentRuntimeCorrelationIds correlation
    ) {
        return registryService.resolve(correlation, arguments.selector())
                .map(source -> success(
                        SourceToolName.SOURCE_RESOLVE,
                        "Resolved one immutable source version.",
                        Map.of(
                                "sourceCount", 1,
                                "source", publicSource(source)
                        )
                ));
    }

    private Mono<AgentRuntimeObservation> executeRead(
            SourceToolArguments.ReadArguments arguments,
            AgentRuntimeCorrelationIds correlation,
            int iteration
    ) {
        return currentIdentity().flatMap(identity -> registryService.resolve(correlation, arguments.selector())
                .flatMap(source -> readFaultInjector.beforeFirstRead(() -> readWithLateCheckpointRetry(
                                correlation,
                                identity,
                                source,
                                arguments
                        ))
                        .flatMap(slice -> {
                            if (slice.excerpt().isBlank()) {
                                return Mono.error(new SourceResolutionException(
                                        SourceFailureCode.NO_RELEVANT_CHUNK,
                                        null
                                ));
                            }
                            AgentRuntimeEvidenceDraft draft = AgentRuntimeEvidenceDraft.forToolCall(
                                    correlation,
                                    iteration,
                                    slice.chunkId(),
                                    slice.excerpt(),
                                    EvidenceRetrievalMethod.SOURCE_READ,
                                    null,
                                    Map.of(
                                            "sourceTool", SourceToolName.SOURCE_READ.providerName(),
                                            "rawOffset", slice.offset(),
                                            "rawNextOffset", slice.nextOffset(),
                                            "trustBoundary", TRUST_BOUNDARY
                                    )
                            );
                            return evidenceLedgerService.appendAuthorized(source, draft)
                                    .onErrorMap(error -> evidenceCommitFailure(error))
                                    .map(evidence -> success(
                                            SourceToolName.SOURCE_READ,
                                            "Read one bounded source slice and committed its evidence.",
                                            readResult(source, slice, evidence)
                                    ));
                        })));
    }

    private Mono<AgentRuntimeObservation> executeSearch(
            SourceToolArguments.SearchArguments arguments,
            AgentRuntimeCorrelationIds correlation,
            int iteration
    ) {
        return currentIdentity().flatMap(identity -> registryService.resolve(correlation, arguments.selector())
                .flatMap(source -> readFaultInjector.beforeFirstRead(() -> search(
                                correlation,
                                identity,
                                source,
                                arguments
                        ))
                        .map(hits -> boundHits(hits, arguments.maxBytes(), arguments.maxAggregateCharacters()))
                        .flatMap(hits -> {
                            if (hits.isEmpty()) {
                                return Mono.error(new SourceResolutionException(
                                        SourceFailureCode.NO_RELEVANT_CHUNK,
                                        null
                                ));
                            }
                            List<AgentRuntimeAuthorizedEvidenceAppend> batch = hits.stream()
                                    .map(hit -> new AgentRuntimeAuthorizedEvidenceAppend(
                                            source,
                                            AgentRuntimeEvidenceDraft.forToolCall(
                                                    correlation,
                                                    iteration,
                                                    hit.chunkId(),
                                                    hit.excerpt(),
                                                    hit.retrievalMethod(),
                                                    hit.score(),
                                                    searchEvidenceMetadata(hit)
                                            )
                                    ))
                                    .toList();
                            return evidenceLedgerService.appendAuthorizedBatch(batch)
                                    .onErrorMap(error -> evidenceCommitFailure(error))
                                    .flatMap(records -> records.isEmpty()
                                            ? Mono.error(evidenceCommitFailure(null))
                                            : Mono.just(success(
                                                    SourceToolName.SOURCE_SEARCH,
                                                    "Found source content and committed citation-ready evidence.",
                                                    searchResult(source, hits, records)
                                            )));
                        })));
    }

    private Mono<SourceToolContentRepository.RawSlice> readWithLateCheckpointRetry(
            AgentRuntimeCorrelationIds correlation,
            RequestIdentity identity,
            SourceHandle source,
            SourceToolArguments.ReadArguments arguments
    ) {
        return contentRepository.readRaw(
                        correlation,
                        identity,
                        source,
                        arguments.offset(),
                        arguments.maxCharacters(),
                        arguments.maxBytes()
                )
                .switchIfEmpty(registryService.resolve(correlation, exactSelector(source))
                        .then(contentRepository.readRaw(
                                correlation,
                                identity,
                                source,
                                arguments.offset(),
                                arguments.maxCharacters(),
                                arguments.maxBytes()
                        )))
                .switchIfEmpty(Mono.error(new SourceResolutionException(
                        SourceFailureCode.SOURCE_NOT_READY,
                        null
                )));
    }

    private Mono<List<SourceToolContentRepository.SearchHit>> search(
            AgentRuntimeCorrelationIds correlation,
            RequestIdentity identity,
            SourceHandle source,
            SourceToolArguments.SearchArguments arguments
    ) {
        int perHitBytes = Math.max(1, arguments.maxBytes() / arguments.limit());
        int perHitCharacters = arguments.maxCharactersPerHit();
        return switch (arguments.method()) {
            case FTS -> contentRepository.searchFts(
                    correlation, identity, source, arguments.query(), arguments.limit(),
                    perHitCharacters, perHitBytes
            );
            case VECTOR -> contentRepository.searchVector(
                    correlation, identity, source, arguments.query(), arguments.limit(),
                    perHitCharacters, perHitBytes
            );
            case RAW -> searchRawWithLateCheckpointRetry(
                    correlation, identity, source, arguments, perHitCharacters, perHitBytes
            );
            case AUTO -> contentRepository.searchFts(
                            correlation, identity, source, arguments.query(), arguments.limit(),
                            perHitCharacters, perHitBytes
                    )
                    .flatMap(fts -> fts.isEmpty()
                            ? vectorOrRaw(
                                    correlation,
                                    identity,
                                    source,
                                    arguments,
                                    perHitCharacters,
                                    perHitBytes
                            )
                            : Mono.just(fts));
        };
    }

    private Mono<List<SourceToolContentRepository.SearchHit>> vectorOrRaw(
            AgentRuntimeCorrelationIds correlation,
            RequestIdentity identity,
            SourceHandle source,
            SourceToolArguments.SearchArguments arguments,
            int perHitCharacters,
            int perHitBytes
    ) {
        return contentRepository.searchVector(
                        correlation,
                        identity,
                        source,
                        arguments.query(),
                        arguments.limit(),
                        perHitCharacters,
                        perHitBytes
                )
                .onErrorResume(
                        SourceToolException.class,
                        error -> error.code() == SourceToolFailureCode.RETRIEVAL_UNAVAILABLE
                                ? Mono.just(List.of())
                                : Mono.error(error)
                )
                .flatMap(vector -> vector.isEmpty()
                        ? searchRawWithLateCheckpointRetry(
                                correlation,
                                identity,
                                source,
                                arguments,
                                perHitCharacters,
                                perHitBytes
                        )
                        : Mono.just(vector));
    }

    private Mono<List<SourceToolContentRepository.SearchHit>> searchRawWithLateCheckpointRetry(
            AgentRuntimeCorrelationIds correlation,
            RequestIdentity identity,
            SourceHandle source,
            SourceToolArguments.SearchArguments arguments,
            int perHitCharacters,
            int perHitBytes
    ) {
        return contentRepository.searchRaw(
                        correlation,
                        identity,
                        source,
                        arguments.query(),
                        arguments.limit(),
                        perHitCharacters,
                        perHitBytes
                )
                .flatMap(hits -> hits.isEmpty()
                        ? registryService.resolve(correlation, exactSelector(source))
                                .then(contentRepository.searchRaw(
                                        correlation,
                                        identity,
                                        source,
                                        arguments.query(),
                                        arguments.limit(),
                                        perHitCharacters,
                                        perHitBytes
                                ))
                        : Mono.just(hits));
    }

    private static SourceToolSelector exactSelector(SourceHandle source) {
        return new SourceToolSelector(
                source.sourceId(),
                source.versionId(),
                null,
                source.contentHash()
        );
    }

    private AgentRuntimeObservation success(
            SourceToolName tool,
            String summary,
            Map<String, Object> result
    ) {
        Object sourceCount = result.get("sourceCount");
        if (!(sourceCount instanceof Number number) || number.longValue() <= 0) {
            throw new IllegalStateException("A successful source tool result requires sourceCount > 0");
        }
        String content = json(result);
        return new AgentRuntimeObservation(
                tool.providerName(),
                AgentRuntimeObservation.Status.SUCCESS,
                summary,
                result,
                "tool",
                tool.providerName(),
                content,
                content
        );
    }

    public AgentRuntimeObservation failureObservation(SourceToolName tool, Throwable error) {
        SourceToolName name = tool == null ? SourceToolName.SOURCE_RESOLVE : tool;
        Map<String, Object> details = new LinkedHashMap<>();
        String message;
        if (error instanceof SourceResolutionException sourceError) {
            if (sourceError.internalCode() == SourceFailureCode.SOURCE_FORBIDDEN) {
                log.warn(
                        "Source tool access denied (audit only): tool={}, sourceId={}",
                        name.providerName(),
                        sourceError.sourceId()
                );
            }
            details.put("code", sourceError.publicFailure().code().name());
            details.put("retryable", sourceError.retryable());
            details.put("repairable", repairable(sourceError.publicFailure().code()));
            message = sourceError.publicFailure().message();
        } else if (error instanceof SourceToolException toolError) {
            details.put("code", toolError.code().name());
            details.put("retryable", toolError.retryable());
            details.put("repairable", toolError.repairable());
            if (toolError.field() != null) {
                details.put("field", toolError.field());
            }
            message = toolError.getMessage();
        } else if (error instanceof SourceBindingValidationException bindingError) {
            details.put("code", SourceToolFailureCode.INVALID_ARGUMENTS.name());
            details.put("retryable", false);
            details.put("repairable", true);
            details.put("field", "correlation");
            message = switch (bindingError.code()) {
                case BRANCH_NOT_IN_SESSION -> "The active branch does not belong to this session.";
                case TURN_NOT_IN_SESSION -> "The accepted turn does not belong to this session.";
                default -> "The source binding coordinates are invalid.";
            };
        } else {
            details.put("code", SourceToolFailureCode.RETRIEVAL_UNAVAILABLE.name());
            details.put("retryable", true);
            details.put("repairable", false);
            message = "The source tool could not complete safely.";
        }
        details.put("sourceCount", 0);
        details.put("tool", name.providerName());
        String content = json(details);
        return new AgentRuntimeObservation(
                name.providerName(),
                AgentRuntimeObservation.Status.FAILURE,
                message,
                details,
                "tool",
                name.providerName(),
                content,
                content
        );
    }

    private Map<String, Object> listResult(SourceToolRegistryPage page) {
        return Map.of(
                "sourceCount", page.items().size(),
                "sources", page.items().stream().map(this::publicSource).toList(),
                "nextCursor", page.nextCursor() == null ? "" : page.nextCursor()
        );
    }

    private Map<String, Object> readResult(
            SourceHandle source,
            SourceToolContentRepository.RawSlice slice,
            AgentRuntimeEvidenceRecord evidence
    ) {
        Map<String, Object> chunk = new LinkedHashMap<>();
        chunk.put("chunkId", slice.chunkId());
        chunk.put("excerpt", slice.excerpt());
        chunk.put("offset", slice.offset());
        chunk.put("nextOffset", slice.nextOffset());
        chunk.put("totalCharacters", slice.totalCharacters());
        chunk.put("totalBytes", slice.totalBytes());
        chunk.put("returnedBytes", slice.excerpt().getBytes(StandardCharsets.UTF_8).length);
        chunk.put("evidenceId", evidence.evidenceId().toString());
        chunk.put("retrievalMethod", EvidenceRetrievalMethod.SOURCE_READ.name());
        return Map.of(
                "sourceCount", 1,
                "source", publicSource(source),
                "chunks", List.of(Map.copyOf(chunk)),
                "evidenceIds", List.of(evidence.evidenceId().toString()),
                "trustBoundary", TRUST_BOUNDARY
        );
    }

    private Map<String, Object> searchResult(
            SourceHandle source,
            List<SourceToolContentRepository.SearchHit> hits,
            List<AgentRuntimeEvidenceRecord> evidence
    ) {
        if (hits.size() != evidence.size()) {
            throw evidenceCommitFailure(null);
        }
        List<Map<String, Object>> results = new ArrayList<>(hits.size());
        List<String> evidenceIds = new ArrayList<>(hits.size());
        for (int index = 0; index < hits.size(); index++) {
            SourceToolContentRepository.SearchHit hit = hits.get(index);
            AgentRuntimeEvidenceRecord record = evidence.get(index);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("chunkId", hit.chunkId());
            item.put("excerpt", hit.excerpt());
            item.put("retrievalMethod", hit.retrievalMethod().name());
            if (hit.score() != null) {
                item.put("score", hit.score());
            }
            if (hit.offset() != null) {
                item.put("offset", hit.offset());
            }
            item.put("evidenceId", record.evidenceId().toString());
            results.add(Map.copyOf(item));
            evidenceIds.add(record.evidenceId().toString());
        }
        return Map.of(
                "sourceCount", 1,
                "source", publicSource(source),
                "results", List.copyOf(results),
                "evidenceIds", List.copyOf(evidenceIds),
                "trustBoundary", TRUST_BOUNDARY
        );
    }

    private Map<String, Object> publicSource(SourceToolRegistryItem source) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sourceId", source.sourceId().toString());
        result.put("versionId", source.versionId().toString());
        result.put("displayName", source.displayName());
        result.put("aliases", source.aliases());
        result.put("contentHash", source.contentHash());
        result.put("mimeType", source.mimeType());
        result.put("size", source.size());
        result.put("status", source.status().name());
        result.put("createdAt", source.createdAt().toString());
        if (source.readyAt() != null) {
            result.put("readyAt", source.readyAt().toString());
        }
        result.put("activeBranch", source.activeBranch());
        return Map.copyOf(result);
    }

    private static Map<String, Object> publicSource(SourceHandle source) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("sourceId", source.sourceId().toString());
        result.put("versionId", source.versionId().toString());
        result.put("displayName", source.displayName());
        result.put("aliases", source.aliases());
        result.put("contentHash", source.contentHash());
        result.put("mimeType", source.mimeType());
        result.put("size", source.size());
        result.put("status", source.status().name());
        result.put("createdAt", source.createdAt().toString());
        if (source.readyAt() != null) {
            result.put("readyAt", source.readyAt().toString());
        }
        return Map.copyOf(result);
    }

    private static Map<String, Object> searchEvidenceMetadata(
            SourceToolContentRepository.SearchHit hit
    ) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("sourceTool", SourceToolName.SOURCE_SEARCH.providerName());
        metadata.put("retrievalMethod", hit.retrievalMethod().name());
        metadata.put("trustBoundary", TRUST_BOUNDARY);
        if (hit.offset() != null) {
            metadata.put("rawOffset", hit.offset());
        }
        return Map.copyOf(metadata);
    }

    private static List<SourceToolContentRepository.SearchHit> boundHits(
            List<SourceToolContentRepository.SearchHit> rawHits,
            int maxBytes,
            int maxCharacters
    ) {
        List<SourceToolContentRepository.SearchHit> result = new ArrayList<>();
        int remainingBytes = maxBytes;
        int remainingCharacters = maxCharacters;
        for (SourceToolContentRepository.SearchHit hit : rawHits == null ? List.<SourceToolContentRepository.SearchHit>of() : rawHits) {
            if (remainingBytes <= 0 || remainingCharacters <= 0 || hit == null) {
                break;
            }
            String excerpt = SourceToolContentRepository.truncateUtf8(
                    hit.excerpt(),
                    remainingBytes,
                    Math.min(4_000, remainingCharacters)
            );
            if (excerpt.isBlank()) {
                continue;
            }
            int bytes = excerpt.getBytes(StandardCharsets.UTF_8).length;
            int characters = excerpt.codePointCount(0, excerpt.length());
            result.add(new SourceToolContentRepository.SearchHit(
                    hit.chunkId(),
                    excerpt,
                    hit.retrievalMethod(),
                    hit.score(),
                    hit.offset()
            ));
            remainingBytes -= bytes;
            remainingCharacters -= characters;
        }
        return List.copyOf(result);
    }

    private Mono<RequestIdentity> currentIdentity() {
        return Mono.deferContextual(context -> {
            if (!context.hasKey(RequestIdentity.CONTEXT_KEY)) {
                return Mono.error(new SourceResolutionException(SourceFailureCode.SOURCE_FORBIDDEN, null));
            }
            RequestIdentity identity = context.get(RequestIdentity.CONTEXT_KEY);
            return identity == null
                    ? Mono.error(new SourceResolutionException(SourceFailureCode.SOURCE_FORBIDDEN, null))
                    : Mono.just(identity);
        });
    }

    private static AgentRuntimeCorrelationIds requireCorrelation(AgentRuntimeState state) {
        AgentRuntimeCorrelationIds correlation = state == null
                ? null
                : AgentRuntimeCorrelationIds.from(state.context());
        if (correlation == null || correlation.toolCallId() == null) {
            throw new SourceToolException(
                    SourceToolFailureCode.CORRELATION_REQUIRED,
                    "Authoritative runtime and tool-call correlation is required.",
                    "correlation"
            );
        }
        return correlation;
    }

    private String json(Map<String, Object> value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Source tool result serialization failed", error);
        }
    }

    private static boolean repairable(SourceFailureCode code) {
        return code == SourceFailureCode.SOURCE_NOT_BOUND
                || code == SourceFailureCode.SOURCE_NOT_READY
                || code == SourceFailureCode.SOURCE_AMBIGUOUS
                || code == SourceFailureCode.STALE_SOURCE_VERSION;
    }

    private static SourceToolException evidenceCommitFailure(Throwable cause) {
        return new SourceToolException(
                SourceToolFailureCode.EVIDENCE_COMMIT_FAILED,
                "The source result was not returned because durable evidence did not commit.",
                "evidence",
                cause
        );
    }
}
