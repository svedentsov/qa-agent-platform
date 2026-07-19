package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.Request;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/** Validates server retrieval lineage against the bound Source Registry version before capture. */
@Service
public class AgentRuntimeRagEvidenceRegistrar {

    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-fA-F]{64}$");
    private static final String SOURCE_ID = "source_id";
    private static final String VERSION_ID = "version_id";
    private static final String CONTENT_HASH = "content_hash";

    private final SourceEvidenceResolution sourceResolution;

    @Autowired
    public AgentRuntimeRagEvidenceRegistrar(SourceEvidenceResolution sourceResolution) {
        this.sourceResolution = Objects.requireNonNull(sourceResolution, "sourceResolution");
    }

    public Mono<Void> register(AgentRuntimeState state, RagAnswer answer) {
        AgentRuntimeValidatedEvidenceCollector collector = AgentRuntimeValidatedEvidenceCollector.from(state);
        if (collector == null) {
            return Mono.empty();
        }
        AgentRuntimeCorrelationIds correlation = state == null
                ? null
                : AgentRuntimeCorrelationIds.from(state.context());
        if (correlation == null || correlation.toolCallId() == null) {
            return Mono.error(new IllegalArgumentException(
                    "RAG evidence requires authoritative runtime/tool-call correlation"
            ));
        }
        List<SourceCitation> citations = answer == null || answer.sourceCitations() == null
                ? List.of()
                : answer.sourceCitations();
        if (citations.isEmpty()) {
            return Mono.empty();
        }
        return Flux.fromIterable(citations)
                .concatMap(citation -> validateAndRecord(state, correlation, citation))
                .then();
    }

    private Mono<Void> validateAndRecord(
            AgentRuntimeState state,
            AgentRuntimeCorrelationIds correlation,
            SourceCitation citation
    ) {
        return Mono.defer(() -> {
            SourceCitation serverCitation = Objects.requireNonNull(citation, "server citation");
            Map<String, Object> metadata = Objects.requireNonNull(
                    serverCitation.metadata(),
                    "server citation metadata"
            );
            UUID sourceId = requiredUuid(metadata.get(SOURCE_ID), SOURCE_ID);
            UUID versionId = requiredUuid(metadata.get(VERSION_ID), VERSION_ID);
            String contentHash = requiredHash(metadata.get(CONTENT_HASH));
            String chunkId = requiredText(serverCitation.chunkId(), "chunkId");
            String excerpt = requiredText(serverCitation.textSnippet(), "textSnippet");

            Request request = new Request(
                    correlation.sessionId(),
                    correlation.branchId(),
                    correlation.turnId(),
                    sourceId,
                    versionId,
                    null
            );
            return sourceResolution.resolveForEvidence(request)
                    .flatMap(handle -> recordIfExact(
                            state,
                            sourceId,
                            versionId,
                            contentHash,
                            chunkId,
                            excerpt,
                            serverCitation.similarityScore(),
                            handle
                    ));
        });
    }

    private Mono<Void> recordIfExact(
            AgentRuntimeState state,
            UUID sourceId,
            UUID versionId,
            String contentHash,
            String chunkId,
            String excerpt,
            Float similarityScore,
            AuthorizedSource handle
    ) {
        if (handle == null
                || !sourceId.equals(handle.sourceId())
                || !versionId.equals(handle.versionId())
                || !contentHash.equals(handle.contentHash())) {
            return Mono.error(new IllegalArgumentException(
                    "RAG citation lineage does not match the authorized Source Registry version"
            ));
        }
        EvidenceRetrievalMethod method = similarityScore == null
                ? EvidenceRetrievalMethod.FTS
                : EvidenceRetrievalMethod.VECTOR;
        AgentRuntimeValidatedEvidenceCollector.recordAuthorized(
                state,
                handle,
                chunkId,
                excerpt,
                method,
                similarityScore == null ? null : similarityScore.doubleValue(),
                Map.of(
                        "validatedBy", "SOURCE_REGISTRY",
                        "retrievalPath", "CALL_RAG"
                )
        );
        return Mono.empty();
    }

    private static UUID requiredUuid(Object value, String name) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        String text = requiredText(value, name);
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(name + " must be a UUID", error);
        }
    }

    private static String requiredHash(Object value) {
        String hash = requiredText(value, CONTENT_HASH).toLowerCase(Locale.ROOT);
        if (!SHA_256.matcher(hash).matches()) {
            throw new IllegalArgumentException(CONTENT_HASH + " must be a SHA-256 hash");
        }
        return hash;
    }

    private static String requiredText(Object value, String name) {
        String text = value == null ? null : value.toString().trim();
        if (text == null || text.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return text;
    }
}
