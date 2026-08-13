package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.Request;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Bridges the direct RAG route used by explicit AGENT source requests to the authoritative
 * Evidence Ledger. Direct RAG has no native agent transcript, but it still must re-authorize the
 * pinned source version and commit citations through the same immutable evidence boundary.
 */
@Service
public class DirectRagEvidenceCommitService {

    private static final String PROVENANCE = AgentRuntimeCitationProjector.PROVENANCE;
    private static final String PROVENANCE_FOLLOW_UP = "PROVENANCE_FOLLOW_UP";

    private final SourceEvidenceResolution sourceResolution;
    private final AgentRuntimeEvidenceLedgerService evidenceLedger;
    private final OrchestrationIdSource idSource;

    public DirectRagEvidenceCommitService(
            SourceEvidenceResolution sourceResolution,
            AgentRuntimeEvidenceLedgerService evidenceLedger,
            OrchestrationIdSource idSource
    ) {
        this.sourceResolution = Objects.requireNonNull(sourceResolution, "sourceResolution");
        this.evidenceLedger = Objects.requireNonNull(evidenceLedger, "evidenceLedger");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    /**
     * Returns empty for ordinary CHAT/compatibility turns. Eligible AGENT turns either produce a
     * complete authoritative evidence manifest or fail; silently falling back to JSON citations
     * would recreate the evidence gap this boundary exists to prevent.
     */
    public Mono<PreparedEvidenceCommit> prepare(
            AcceptedUserTurn acceptedTurn,
            UUID taskId,
            List<SourceCitation> sourceCitations
    ) {
        return prepareEligible(acceptedTurn, taskId, sourceCitations, false);
    }

    /**
     * Reuses a prior answer's canonical lineage for an explicit provenance follow-up. The source
     * is re-authorized for the current accepted turn before a new immutable evidence record is
     * appended; prior evidence IDs are never trusted as authorization.
     */
    public Mono<PreparedEvidenceCommit> prepareFollowUp(
            AcceptedUserTurn acceptedTurn,
            UUID taskId,
            List<SourceCitation> sourceCitations
    ) {
        return prepareEligible(acceptedTurn, taskId, sourceCitations, true);
    }

    private Mono<PreparedEvidenceCommit> prepareEligible(
            AcceptedUserTurn acceptedTurn,
            UUID taskId,
            List<SourceCitation> sourceCitations,
            boolean followUp
    ) {
        return Mono.defer(() -> {
            AcceptedUserTurn accepted = Objects.requireNonNull(acceptedTurn, "acceptedTurn");
            List<SourceCitation> citations = List.copyOf(
                    sourceCitations == null ? List.of() : sourceCitations
            );
            boolean supported = followUp
                    ? supportsFollowUp(accepted, citations)
                    : supports(accepted, citations);
            if (!supported) {
                return Mono.empty();
            }
            UUID task = Objects.requireNonNull(taskId, "taskId");
            AgentRuntimeCorrelationIds correlation = correlation(accepted, task);
            AgentRuntimeCorrelationIds toolCorrelation = correlation.withToolCallId(
                    new AgentRuntimeCorrelationIds.ToolCallId(nextDistinct(
                            "direct-rag-tool-call",
                            correlationCoordinates(correlation)
                    ))
            );

            return Flux.fromIterable(evidenceInputCitations(citations))
                    .concatMap(citation -> resolveCitation(accepted, citation)
                            .map(source -> new ResolvedCitation(source, citation)))
                    .collectList()
                    .map(DirectRagEvidenceCommitService::distinctCitations)
                    .flatMap(resolved -> append(toolCorrelation, resolved))
                    .map(appended -> prepared(correlation, appended));
        });
    }

    public static boolean supports(
            AcceptedUserTurn acceptedTurn,
            List<SourceCitation> sourceCitations
    ) {
        return acceptedTurn != null
                && acceptedTurn.interactionMode() == AssistantInteractionMode.AGENT
                && acceptedTurn.sourceRegistryApplied()
                && sourceCitations != null
                && !sourceCitations.isEmpty();
    }

    public static boolean supportsFollowUp(
            AcceptedUserTurn acceptedTurn,
            List<SourceCitation> sourceCitations
    ) {
        return acceptedTurn != null
                && acceptedTurn.interactionMode() == AssistantInteractionMode.AGENT
                && sourceCitations != null
                && !sourceCitations.isEmpty()
                && sourceCitations.stream().allMatch(DirectRagEvidenceCommitService::isProvenanceFollowUpCitation);
    }

    private static boolean isProvenanceFollowUpCitation(SourceCitation citation) {
        if (citation == null || citation.metadata() == null) {
            return false;
        }
        Object path = citation.metadata().get("retrievalPath");
        return path != null && PROVENANCE_FOLLOW_UP.equalsIgnoreCase(String.valueOf(path).trim());
    }

    private AgentRuntimeCorrelationIds correlation(AcceptedUserTurn accepted, UUID taskId) {
        Set<UUID> used = new LinkedHashSet<>(List.of(
                accepted.sessionId(),
                accepted.branchId(),
                accepted.turnId(),
                taskId
        ));
        UUID runId = nextDistinct("direct-rag-run", used);
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(accepted.sessionId()),
                        new AgentRuntimeCorrelationIds.BranchId(accepted.branchId()),
                        new AgentRuntimeCorrelationIds.TurnId(accepted.turnId())
                ),
                new AgentRuntimeCorrelationIds.TaskId(taskId),
                new AgentRuntimeCorrelationIds.RunId(runId),
                null,
                null
        );
    }

    private UUID nextDistinct(String purpose, Set<UUID> used) {
        for (int attempt = 0; attempt < 32; attempt++) {
            UUID candidate = Objects.requireNonNull(idSource.next(purpose), purpose);
            if (!used.contains(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to allocate a distinct " + purpose + " coordinate");
    }

    private static Set<UUID> correlationCoordinates(AgentRuntimeCorrelationIds correlation) {
        return new LinkedHashSet<>(List.of(
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId(),
                correlation.taskId(),
                correlation.runId()
        ));
    }

    private Mono<AuthorizedSource> resolveCitation(
            AcceptedUserTurn accepted,
            SourceCitation citation
    ) {
        SourceCitation value = Objects.requireNonNull(citation, "source citation");
        LineageMetadata lineage = LineageMetadata.from(value.metadata());
        AuthorizedSource pinned = lineage.present()
                ? pinnedByLineage(accepted.authorizedSources(), lineage)
                : pinnedByName(accepted.authorizedSources(), value.sourceName());

        UUID sourceId = pinned == null ? lineage.sourceId() : pinned.sourceId();
        UUID versionId = pinned == null ? lineage.versionId() : pinned.versionId();
        String exactName = sourceId == null && versionId == null ? requiredText(
                value.sourceName(),
                "sourceName"
        ) : null;

        Request request = new Request(
                accepted.sessionId(),
                accepted.branchId(),
                accepted.turnId(),
                sourceId,
                versionId,
                exactName
        );
        return sourceResolution.resolveForEvidence(request)
                .map(authorized -> validateLineage(authorized, lineage));
    }

    private static AuthorizedSource validateLineage(
            AuthorizedSource source,
            LineageMetadata lineage
    ) {
        AuthorizedSource authorized = Objects.requireNonNull(source, "authorized source");
        if (!authorized.ready()) {
            throw new IllegalArgumentException(
                    "Direct RAG evidence requires a READY Source Registry version"
            );
        }
        if (lineage.present() && (!lineage.sourceId().equals(authorized.sourceId())
                || !lineage.versionId().equals(authorized.versionId())
                || !lineage.contentHash().equalsIgnoreCase(authorized.contentHash()))) {
            throw new IllegalArgumentException(
                    "RAG citation lineage does not match the authorized Source Registry version"
            );
        }
        return authorized;
    }

    private Mono<AppendedEvidence> append(
            AgentRuntimeCorrelationIds correlation,
            List<ResolvedCitation> citations
    ) {
        List<AgentRuntimeAuthorizedEvidenceAppend> batch = citations.stream()
                .map(citation -> new AgentRuntimeAuthorizedEvidenceAppend(
                        citation.source(),
                        AgentRuntimeEvidenceDraft.forToolCall(
                                correlation,
                                0,
                                requiredText(citation.citation().chunkId(), "chunkId"),
                                requiredText(citation.citation().textSnippet(), "textSnippet"),
                                citation.citation().similarityScore() == null
                                        ? EvidenceRetrievalMethod.FTS
                                        : EvidenceRetrievalMethod.VECTOR,
                                citation.citation().similarityScore() == null
                                        ? null
                                        : citation.citation().similarityScore().doubleValue(),
                                evidenceMetadata(citation.citation())
                        )
                ))
                .toList();
        return evidenceLedger.appendAuthorizedBatch(batch)
                .map(records -> new AppendedEvidence(citations, records));
    }

    private static Map<String, Object> evidenceMetadata(SourceCitation citation) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (citation.metadata() != null) {
            metadata.putAll(citation.metadata());
        }
        removeClaimedLineage(metadata);
        metadata.put("validatedBy", "SOURCE_REGISTRY");
        metadata.putIfAbsent("retrievalPath", "DIRECT_RAG");
        return Map.copyOf(metadata);
    }

    private static void removeClaimedLineage(Map<String, Object> metadata) {
        List.of(
                "sourceId", "source_id",
                "versionId", "version_id",
                "contentHash", "content_hash",
                "evidenceId", "evidence_id",
                "citationId", "citation_id",
                "assistantMessageId", "assistant_message_id",
                "provenance", "ordinal"
        ).forEach(metadata::remove);
    }

    private static PreparedEvidenceCommit prepared(
            AgentRuntimeCorrelationIds correlation,
            AppendedEvidence appended
    ) {
        if (appended.citations().size() != appended.records().size()) {
            throw new IllegalStateException("Direct RAG evidence batch returned the wrong cardinality");
        }
        List<SourceCitation> projected = new ArrayList<>(appended.records().size());
        for (int index = 0; index < appended.records().size(); index++) {
            ResolvedCitation resolved = appended.citations().get(index);
            AgentRuntimeEvidenceRecord record = appended.records().get(index);
            Map<String, Object> metadata = new LinkedHashMap<>();
            if (resolved.citation().metadata() != null) {
                metadata.putAll(resolved.citation().metadata());
            }
            removeClaimedLineage(metadata);
            metadata.put("provenance", PROVENANCE);
            metadata.put("evidenceId", record.evidenceId().toString());
            metadata.put("sourceId", record.sourceId().toString());
            metadata.put("versionId", record.versionId().toString());
            metadata.put("contentHash", record.contentHash());
            projected.add(new SourceCitation(
                    resolved.source().displayName(),
                    record.excerpt(),
                    metadata,
                    record.chunkId(),
                    record.score() == null ? null : record.score().floatValue()
            ));
        }
        return new PreparedEvidenceCommit(
                correlation,
                appended.records().stream().map(AgentRuntimeEvidenceRecord::evidenceId).toList(),
                projected
        );
    }

    private static List<ResolvedCitation> distinctCitations(List<ResolvedCitation> citations) {
        Map<EvidenceKey, ResolvedCitation> unique = new LinkedHashMap<>();
        for (ResolvedCitation citation : citations) {
            EvidenceKey key = new EvidenceKey(
                    citation.source().sourceId(),
                    citation.source().versionId(),
                    requiredText(citation.citation().chunkId(), "chunkId"),
                    requiredText(citation.citation().textSnippet(), "textSnippet")
            );
            unique.putIfAbsent(key, citation);
        }
        return List.copyOf(unique.values());
    }

    private static List<SourceCitation> distinctInputCitations(List<SourceCitation> citations) {
        Map<RawCitationKey, SourceCitation> unique = new LinkedHashMap<>();
        for (SourceCitation citation : citations) {
            SourceCitation value = Objects.requireNonNull(citation, "source citation");
            RawCitationKey key = new RawCitationKey(
                    value.sourceName(),
                    value.chunkId(),
                    value.textSnippet(),
                    value.similarityScore(),
                    value.metadata()
            );
            unique.putIfAbsent(key, value);
        }
        return List.copyOf(unique.values());
    }

    private static List<SourceCitation> evidenceInputCitations(List<SourceCitation> citations) {
        return distinctInputCitations(citations).stream()
                .filter(citation -> !isSessionMemoryCitation(citation))
                .toList();
    }

    private static boolean isSessionMemoryCitation(SourceCitation citation) {
        if (citation == null || citation.metadata() == null) {
            return false;
        }
        Object docType = citation.metadata().get("doc_type");
        if (docType != null && "agent_session_memory".equalsIgnoreCase(String.valueOf(docType).trim())) {
            return true;
        }
        Object source = citation.metadata().get("source");
        return "chat_message".equalsIgnoreCase(citation.sourceName())
                && source != null
                && "chat_message".equalsIgnoreCase(String.valueOf(source).trim());
    }

    private static AuthorizedSource pinnedByLineage(
            List<AuthorizedSource> handles,
            LineageMetadata lineage
    ) {
        if (!lineage.present()) {
            return null;
        }
        return safeHandles(handles).stream()
                .filter(handle -> lineage.sourceId().equals(handle.sourceId())
                        && lineage.versionId().equals(handle.versionId()))
                .findFirst()
                .orElse(null);
    }

    private static AuthorizedSource pinnedByName(List<AuthorizedSource> handles, String sourceName) {
        List<AuthorizedSource> values = safeHandles(handles);
        String requested = normalizeName(sourceName);
        if (requested != null) {
            List<AuthorizedSource> matches = values.stream()
                    .filter(handle -> requested.equals(normalizeName(handle.displayName()))
                            || handle.aliases().stream()
                            .map(DirectRagEvidenceCommitService::normalizeName)
                            .anyMatch(requested::equals))
                    .toList();
            if (matches.size() == 1) {
                return matches.getFirst();
            }
            if (matches.size() > 1) {
                throw new IllegalArgumentException("RAG citation source name is ambiguous");
            }
        }
        return values.size() == 1 ? values.getFirst() : null;
    }

    private static List<AuthorizedSource> safeHandles(List<AuthorizedSource> handles) {
        return handles == null ? List.of() : handles;
    }

    private static String normalizeName(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().replace('\\', '/').toLowerCase(Locale.ROOT);
    }

    private static String requiredText(String value, String name) {
        String text = value == null ? null : value.trim();
        if (text == null || text.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return text;
    }

    public record PreparedEvidenceCommit(
            AgentRuntimeCorrelationIds correlation,
            List<UUID> evidenceIds,
            List<SourceCitation> sourceCitations
    ) {
        public PreparedEvidenceCommit {
            correlation = Objects.requireNonNull(correlation, "correlation");
            evidenceIds = List.copyOf(Objects.requireNonNull(evidenceIds, "evidenceIds"));
            sourceCitations = List.copyOf(Objects.requireNonNull(sourceCitations, "sourceCitations"));
            if (evidenceIds.isEmpty() || sourceCitations.isEmpty()
                    || evidenceIds.size() != sourceCitations.size()) {
                throw new IllegalArgumentException(
                        "Direct RAG evidence commit must contain matching evidence and citations"
                );
            }
        }
    }

    private record ResolvedCitation(AuthorizedSource source, SourceCitation citation) {
        private ResolvedCitation {
            source = Objects.requireNonNull(source, "source");
            citation = Objects.requireNonNull(citation, "citation");
        }
    }

    private record AppendedEvidence(
            List<ResolvedCitation> citations,
            List<AgentRuntimeEvidenceRecord> records
    ) {
        private AppendedEvidence {
            citations = List.copyOf(Objects.requireNonNull(citations, "citations"));
            records = List.copyOf(Objects.requireNonNull(records, "records"));
        }
    }

    private record EvidenceKey(
            UUID sourceId,
            UUID versionId,
            String chunkId,
            String excerpt
    ) {
    }

    private record RawCitationKey(
            String sourceName,
            String chunkId,
            String excerpt,
            Float score,
            Map<String, Object> metadata
    ) {
    }

    private record LineageMetadata(
            UUID sourceId,
            UUID versionId,
            String contentHash,
            boolean present
    ) {
        private static LineageMetadata from(Map<String, Object> metadata) {
            Object source = value(metadata, "sourceId", "source_id");
            Object version = value(metadata, "versionId", "version_id");
            Object hash = value(metadata, "contentHash", "content_hash");
            if (isLegacyIndexVersionOnly(metadata, source, version, hash)) {
                return new LineageMetadata(null, null, null, false);
            }
            int present = (source == null ? 0 : 1) + (version == null ? 0 : 1) + (hash == null ? 0 : 1);
            if (present == 0) {
                return new LineageMetadata(null, null, null, false);
            }
            if (present != 3) {
                throw new IllegalArgumentException("RAG citation lineage metadata is incomplete");
            }
            String contentHash = requiredText(String.valueOf(hash), "contentHash").toLowerCase(Locale.ROOT);
            if (!contentHash.matches("^[0-9a-f]{64}$")) {
                throw new IllegalArgumentException("contentHash must be a SHA-256 hash");
            }
            return new LineageMetadata(
                    uuid(source, "sourceId"),
                    uuid(version, "versionId"),
                    contentHash,
                    true
            );
        }

        /**
         * The legacy indexing pipeline stores its numeric audit revision under {@code version_id},
         * {@code source_version}, and {@code index_version_id}. That value is not a Source Registry
         * version UUID and must not masquerade as a partial canonical lineage claim. The citation is
         * still re-authorized against the pinned Source Registry source before evidence is appended.
         */
        private static boolean isLegacyIndexVersionOnly(
                Map<String, Object> metadata,
                Object source,
                Object version,
                Object hash
        ) {
            if (metadata == null
                    || source != null
                    || hash != null
                    || version == null
                    || metadata.containsKey("versionId")) {
                return false;
            }
            return sameLegacyIndexVersion(version, metadata.get("source_version"))
                    && sameLegacyIndexVersion(version, metadata.get("index_version_id"));
        }

        private static boolean sameLegacyIndexVersion(Object first, Object second) {
            String left = normalizedLegacyIndexVersion(first);
            String right = normalizedLegacyIndexVersion(second);
            return left != null && left.equals(right);
        }

        private static String normalizedLegacyIndexVersion(Object value) {
            String text = value == null ? null : String.valueOf(value).trim();
            if (text == null || !text.matches("^[0-9]+$")) {
                return null;
            }
            return text.replaceFirst("^0+(?!$)", "");
        }

        private static Object value(Map<String, Object> metadata, String first, String second) {
            if (metadata == null) {
                return null;
            }
            Object value = metadata.get(first);
            return value == null ? metadata.get(second) : value;
        }

        private static UUID uuid(Object value, String name) {
            if (value instanceof UUID uuid) {
                return uuid;
            }
            try {
                return UUID.fromString(requiredText(String.valueOf(value), name));
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException(name + " must be a UUID", error);
            }
        }
    }
}
