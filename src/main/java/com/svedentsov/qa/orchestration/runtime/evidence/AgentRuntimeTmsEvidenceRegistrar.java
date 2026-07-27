package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.source.SourceBindingRequest;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionService;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;
import com.svedentsov.qa.tms.api.dto.TestCaseResponse;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Trusted TMS read adapter that captures only Source Registry-backed snapshots in the
 * per-tool-call evidence collector.
 */
@Service
public class AgentRuntimeTmsEvidenceRegistrar {

    private final AgentRuntimeTmsSourceRegistry sourceRegistry;
    private final SourceResolutionService sourceResolutionService;

    public AgentRuntimeTmsEvidenceRegistrar(
            AgentRuntimeTmsSourceRegistry sourceRegistry,
            SourceResolutionService sourceResolutionService
    ) {
        this.sourceRegistry = Objects.requireNonNull(sourceRegistry, "sourceRegistry");
        this.sourceResolutionService = Objects.requireNonNull(
                sourceResolutionService,
                "sourceResolutionService"
        );
    }

    public Mono<Void> register(
            AgentRuntimeState state,
            TestCaseResponse testCase,
            String excerpt
    ) {
        return register(state, testCase, excerpt, "CALL_RAG");
    }

    public Mono<Void> register(
            AgentRuntimeState state,
            TestCaseResponse testCase,
            String excerpt,
            String retrievalPath
    ) {
        if (AgentRuntimeValidatedEvidenceCollector.from(state) == null) {
            return Mono.empty();
        }
        TestCaseResponse value = Objects.requireNonNull(testCase, "testCase");
        String evidenceExcerpt = requireText(excerpt, "excerpt");
        String trustedRetrievalPath = trustedRetrievalPath(retrievalPath);
        return sourceRegistry.authorizeAndRegister(value)
                .flatMap(source -> bindExactUserReference(state, value, source))
                .flatMap(source -> {
                    boolean recorded = AgentRuntimeValidatedEvidenceCollector.recordAuthorized(
                            state,
                            source,
                            "tms:test-case:" + value.id() + ":" + source.versionId(),
                            evidenceExcerpt,
                            EvidenceRetrievalMethod.RAW,
                            null,
                             Map.of(
                                     "validatedBy", "TMS_SOURCE_REGISTRY",
                                     "retrievalPath", trustedRetrievalPath,
                                     "evidenceType", "TMS_TEST_CASE",
                                    "sourceUri", "tms:test-case:" + value.id(),
                                    "testCaseId", value.id().toString(),
                                    "webPath", "/tms/" + value.id() + "/edit"
                            )
                    );
                    return recorded
                            ? Mono.empty()
                            : Mono.error(new IllegalStateException(
                                    "TMS evidence collector disappeared during registration"
                            ));
                });
    }

    public Mono<Void> registerTitleLookup(
            AgentRuntimeState state,
            List<TestCaseResponse> testCases
    ) {
        return registerTitleLookup(state, testCases, "CALL_RAG");
    }

    public Mono<Void> registerTitleLookup(
            AgentRuntimeState state,
            List<TestCaseResponse> testCases,
            String retrievalPath
    ) {
        if (AgentRuntimeValidatedEvidenceCollector.from(state) == null) {
            return Mono.empty();
        }
        List<TestCaseResponse> values = List.copyOf(testCases == null ? List.of() : testCases);
        String trustedRetrievalPath = trustedRetrievalPath(retrievalPath);
        return Flux.fromIterable(values)
                .concatMap(testCase -> register(
                        state,
                        Objects.requireNonNull(testCase, "testCase"),
                        requireText(testCase.title(), "testCase.title"),
                        trustedRetrievalPath
                ))
                .then();
    }

    private String trustedRetrievalPath(String retrievalPath) {
        String normalized = requireText(retrievalPath, "retrievalPath")
                .toUpperCase(Locale.ROOT);
        if (!normalized.equals("CALL_RAG") && !normalized.equals("DETERMINISTIC_COMMAND")) {
            throw new IllegalArgumentException("Unsupported trusted TMS retrieval path");
        }
        return normalized;
    }

    /**
     * A planner/tool-selected id is authorization evidence, but it is not proof that the user
     * selected that source. Only the immutable original request can promote a TMS snapshot to an
     * EXPLICIT/USER turn binding. This binding is persisted before the evidence ledger append so
     * the database-derived trust assessment can classify it as USER_BOUND.
     */
    private Mono<AuthorizedSource> bindExactUserReference(
            AgentRuntimeState state,
            TestCaseResponse testCase,
            AuthorizedSource registeredSource
    ) {
        UUID testCaseId = Objects.requireNonNull(testCase.id(), "testCase.id");
        if (!explicitlyReferencesTestCase(state == null ? null : state.request(), testCaseId)) {
            return Mono.just(registeredSource);
        }
        AgentRuntimeCorrelationIds correlation = state == null
                ? null
                : AgentRuntimeCorrelationIds.from(state.context());
        if (correlation == null) {
            return Mono.error(new IllegalStateException(
                    "Exact TMS user reference has no accepted-turn correlation"
            ));
        }
        SourceBindingRequest binding = new SourceBindingRequest(
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId(),
                registeredSource.sourceId(),
                registeredSource.versionId(),
                registeredSource.displayName()
        );
        return sourceResolutionService.bind(binding)
                .map(bound -> requireSameRegisteredSource(registeredSource, bound));
    }

    private static AuthorizedSource requireSameRegisteredSource(
            AuthorizedSource registered,
            SourceHandle bound
    ) {
        if (!registered.sourceId().equals(bound.sourceId())
                || !registered.versionId().equals(bound.versionId())
                || !registered.contentHash().equals(bound.contentHash())
                || !bound.ready()) {
            throw new IllegalStateException(
                    "TMS user binding does not match the registered immutable snapshot"
            );
        }
        return bound;
    }

    static boolean explicitlyReferencesTestCase(UniversalRequest request, UUID testCaseId) {
        if (request == null || request.query() == null || request.query().isBlank()) {
            return false;
        }
        String query = request.query();
        String id = Objects.requireNonNull(testCaseId, "testCaseId")
                .toString()
                .toLowerCase(Locale.ROOT);
        String lower = query.toLowerCase(Locale.ROOT);
        if (lower.contains("tms:test-case:" + id)) {
            return true;
        }
        Pattern path = Pattern.compile(
                "(?i)(?:/api/v1/tms/test-cases|/tms)/"
                        + Pattern.quote(id)
                        + "(?:/(?:edit|view))?(?=$|[/?#\\s)\\],;])"
        );
        if (path.matcher(query).find()) {
            return true;
        }

        int idOffset = lower.indexOf(id);
        if (idOffset < 0) {
            return false;
        }
        int contextStart = Math.max(0, idOffset - 64);
        int contextEnd = Math.min(lower.length(), idOffset + id.length() + 64);
        String referenceContext = lower.substring(contextStart, contextEnd);
        return referenceContext.contains("tms")
                || referenceContext.contains("test case")
                || referenceContext.contains("test-case")
                || referenceContext.contains("тест-кейс")
                || referenceContext.contains("тест кейс");
    }

    private static String requireText(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
