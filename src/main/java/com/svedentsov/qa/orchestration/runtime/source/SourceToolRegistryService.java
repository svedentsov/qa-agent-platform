package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.source.tool.SourceToolException;
import com.svedentsov.qa.orchestration.runtime.source.tool.SourceToolSelector;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Branch/session registry view used only by core source tools. */
@Service
public class SourceToolRegistryService {

    private static final String CURSOR_PREFIX = "v1:";
    private static final int MAX_LIST_LIMIT = 50;
    private static final Comparator<ListCandidate> LIST_ORDER = Comparator
            .comparing(ListCandidate::activeBranch).reversed()
            .thenComparing(candidate -> SourceNameNormalizer.normalize(candidate.source().displayName()),
                    Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing((ListCandidate candidate) -> candidate.version().createdAt(), Comparator.reverseOrder())
            .thenComparing(candidate -> candidate.source().sourceId())
            .thenComparing(candidate -> candidate.version().versionId());

    private final SourceResolutionService resolutionService;
    private final SourceRegistryRepository repository;
    private final ChatSessionService chatSessionService;
    private final AgentWorkflowProperties properties;
    private final SourceAclEvaluator aclEvaluator = new SourceAclEvaluator();

    SourceToolRegistryService(
            SourceResolutionService resolutionService,
            SourceRegistryRepository repository,
            ChatSessionService chatSessionService,
            AgentWorkflowProperties properties
    ) {
        this.resolutionService = Objects.requireNonNull(resolutionService, "resolutionService");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.chatSessionService = Objects.requireNonNull(chatSessionService, "chatSessionService");
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Mono<SourceHandle> resolve(
            AgentRuntimeCorrelationIds correlation,
            SourceToolSelector selector
    ) {
        AgentRuntimeCorrelationIds ids = requireCorrelation(correlation);
        SourceToolSelector requested = selector == null
                ? new SourceToolSelector(null, null, null, null)
                : selector;
        return resolutionService.resolve(new SourceResolutionRequest(
                        ids.sessionId(),
                        ids.branchId(),
                        ids.turnId(),
                        requested.sourceId(),
                        requested.versionId(),
                        requested.exactNameOrAlias()
                ))
                .flatMap(handle -> expectedHashMatches(handle, requested.expectedContentHash())
                        ? Mono.just(handle)
                        : Mono.error(new SourceResolutionException(
                                SourceFailureCode.STALE_SOURCE_VERSION,
                                null
                        )));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Mono<SourceToolRegistryPage> list(
            AgentRuntimeCorrelationIds correlation,
            String cursor,
            int limit
    ) {
        AgentRuntimeCorrelationIds ids = requireCorrelation(correlation);
        if (limit < 1 || limit > MAX_LIST_LIMIT) {
            return Mono.error(SourceToolException.invalidArguments(
                    "limit",
                    "limit must be between 1 and " + MAX_LIST_LIMIT + "."
            ));
        }
        int offset = decodeCursor(cursor);
        return whenEnabled(() -> currentIdentity().flatMap(identity -> verifyOwnedSession(ids.sessionId())
                .then(repository.registeredBranchReadOnly(ids.sessionId(), ids.branchId()))
                .flatMap(branchExists -> branchExists
                        ? repository.loadAcceptedTurnSnapshot(ids.sessionId(), ids.branchId(), ids.turnId())
                        : Mono.error(new SourceResolutionException(
                                SourceFailureCode.SOURCE_NOT_BOUND,
                                null
                        )))
                .map(snapshot -> page(snapshot, identity, ids.branchId(), offset, limit))));
    }

    private SourceToolRegistryPage page(
            SourceRegistrySnapshot snapshot,
            RequestIdentity identity,
            UUID activeBranchId,
            int offset,
            int limit
    ) {
        Map<UUID, AgentSourceRecord> sources = new HashMap<>();
        snapshot.sources().forEach(source -> sources.put(source.sourceId(), source));
        Map<UUID, AgentSourceVersionRecord> versions = new HashMap<>();
        snapshot.versions().forEach(version -> versions.put(version.versionId(), version));

        Map<TargetKey, ListCandidate> unique = new LinkedHashMap<>();
        for (AgentSourceBindingRecord binding : snapshot.bindings()) {
            AgentSourceRecord source = sources.get(binding.sourceId());
            AgentSourceVersionRecord version = versions.get(binding.versionId());
            if (source == null || version == null || !source.sourceId().equals(version.sourceId())) {
                continue;
            }
            if (!aclEvaluator.canRead(identity, source)
                    || source.deletedAt() != null
                    || version.deletedAt() != null
                    || version.status() == SourceLifecycleStatus.DELETED) {
                continue;
            }
            TargetKey key = new TargetKey(source.sourceId(), version.versionId());
            boolean activeBranch = activeBranchId.equals(binding.branchId());
            unique.merge(
                    key,
                    new ListCandidate(source, version, activeBranch),
                    (left, right) -> new ListCandidate(
                            left.source(),
                            left.version(),
                            left.activeBranch() || right.activeBranch()
                    )
            );
        }
        List<ListCandidate> ordered = unique.values().stream().sorted(LIST_ORDER).toList();
        if (offset > ordered.size()) {
            throw SourceToolException.invalidArguments("cursor", "cursor is outside the current source list.");
        }
        int end = Math.min(ordered.size(), offset + limit);
        List<SourceToolRegistryItem> items = new ArrayList<>(Math.max(0, end - offset));
        for (int index = offset; index < end; index++) {
            ListCandidate candidate = ordered.get(index);
            items.add(SourceToolRegistryItem.from(
                    candidate.version().toHandle(candidate.source()),
                    candidate.activeBranch()
            ));
        }
        return new SourceToolRegistryPage(
                items,
                end < ordered.size() ? encodeCursor(end) : null
        );
    }

    private Mono<Void> verifyOwnedSession(UUID sessionId) {
        return chatSessionService.findAndVerifyOwnership(sessionId)
                .then()
                .onErrorMap(
                        AccessDeniedException.class,
                        error -> new SourceResolutionException(SourceFailureCode.SOURCE_FORBIDDEN, null)
                )
                .onErrorMap(
                        ResourceNotFoundException.class,
                        error -> new SourceResolutionException(SourceFailureCode.SOURCE_NOT_FOUND, null)
                );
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

    private <T> Mono<T> whenEnabled(java.util.function.Supplier<Mono<T>> operation) {
        return Mono.defer(() -> properties.isSourceRegistryEnabled()
                ? operation.get()
                : Mono.error(new IllegalStateException("Source Registry is disabled")));
    }

    private static AgentRuntimeCorrelationIds requireCorrelation(AgentRuntimeCorrelationIds correlation) {
        if (correlation == null) {
            throw new SourceToolException(
                    com.svedentsov.qa.orchestration.runtime.source.tool.SourceToolFailureCode.CORRELATION_REQUIRED,
                    "Authoritative runtime correlation is required.",
                    "correlation"
            );
        }
        return correlation;
    }

    private static boolean expectedHashMatches(SourceHandle handle, String expectedHash) {
        return expectedHash == null || expectedHash.equals(handle.contentHash());
    }

    private static String encodeCursor(int offset) {
        String value = CURSOR_PREFIX + offset;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.US_ASCII));
    }

    private static int decodeCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return 0;
        }
        try {
            String decoded = new String(
                    Base64.getUrlDecoder().decode(cursor.trim()),
                    StandardCharsets.US_ASCII
            );
            if (!decoded.startsWith(CURSOR_PREFIX)) {
                throw new IllegalArgumentException("prefix");
            }
            int offset = Integer.parseInt(decoded.substring(CURSOR_PREFIX.length()));
            if (offset < 0 || offset > 1_000_000) {
                throw new IllegalArgumentException("offset");
            }
            return offset;
        } catch (IllegalArgumentException error) {
            throw SourceToolException.invalidArguments("cursor", "cursor is invalid.");
        }
    }

    private record TargetKey(UUID sourceId, UUID versionId) {
    }

    private record ListCandidate(
            AgentSourceRecord source,
            AgentSourceVersionRecord version,
            boolean activeBranch
    ) {
    }
}
