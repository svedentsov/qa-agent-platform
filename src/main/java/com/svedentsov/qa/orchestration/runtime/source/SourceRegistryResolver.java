package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.shared.security.RequestIdentity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Pure, deterministic source resolution policy. Persistence supplies an immutable snapshot; this
 * class applies current ACL and branch/session precedence without consulting UI state.
 */
final class SourceRegistryResolver {

    private static final Comparator<Candidate> LATEST_BINDING = Comparator
            .comparing((Candidate candidate) -> candidate.binding().effectiveLastUsedAt(), Comparator.reverseOrder())
            .thenComparing(candidate -> candidate.binding().createdAt(), Comparator.reverseOrder())
            .thenComparing(candidate -> candidate.binding().bindingId());

    private final SourceAclEvaluator aclEvaluator;

    SourceRegistryResolver() {
        this(new SourceAclEvaluator());
    }

    SourceRegistryResolver(SourceAclEvaluator aclEvaluator) {
        this.aclEvaluator = Objects.requireNonNull(aclEvaluator, "aclEvaluator");
    }

    ResolvedSource resolve(
            SourceResolutionRequest request,
            RequestIdentity identity,
            Collection<AgentSourceRecord> sources,
            Collection<AgentSourceVersionRecord> versions,
            Collection<AgentSourceBindingRecord> bindings
    ) {
        Objects.requireNonNull(request, "request");
        List<AgentSourceRecord> sourceSnapshot = List.copyOf(Objects.requireNonNull(sources, "sources"));
        List<AgentSourceVersionRecord> versionSnapshot = List.copyOf(Objects.requireNonNull(versions, "versions"));
        List<AgentSourceBindingRecord> bindingSnapshot = List.copyOf(Objects.requireNonNull(bindings, "bindings"));

        Map<UUID, AgentSourceRecord> sourcesById = indexSources(sourceSnapshot);
        Map<UUID, AgentSourceVersionRecord> versionsById = indexVersions(versionSnapshot);
        List<Candidate> activeSessionCandidates = joinSessionBindings(
                request.sessionId(),
                bindingSnapshot,
                sourcesById,
                versionsById,
                request.acceptedTurnId() != null
        );
        List<Candidate> activeBranchCandidates = activeSessionCandidates.stream()
                .filter(candidate -> request.activeBranchId().equals(candidate.binding().branchId()))
                .toList();

        if (request.hasExplicitTarget()) {
            return resolveExplicit(
                    request,
                    identity,
                    sourcesById,
                    versionsById,
                    activeBranchCandidates,
                    activeSessionCandidates
            );
        }

        String requestedName = SourceNameNormalizer.normalize(request.exactNameOrAlias());
        if (requestedName != null) {
            ResolvedSource branchMatch = resolveExactNameOrNull(
                    requestedName,
                    identity,
                    activeBranchCandidates
            );
            if (branchMatch != null) {
                return branchMatch;
            }
            ResolvedSource sessionMatch = resolveExactNameOrNull(
                    requestedName,
                    identity,
                    activeSessionCandidates
            );
            if (sessionMatch != null) {
                return sessionMatch;
            }
            // A filename/alias is a source-selection intent. Falling through here could silently
            // substitute a different recent file from the branch.
            throw failure(SourceFailureCode.SOURCE_NOT_BOUND, null);
        }

        List<Candidate> authorized = activeBranchCandidates.stream()
                .filter(candidate -> aclEvaluator.canRead(identity, candidate.source()))
                .toList();

        List<Candidate> uniqueBranchTargets = uniqueTargets(authorized);
        if (uniqueBranchTargets.size() > 1) {
            throw failure(SourceFailureCode.SOURCE_AMBIGUOUS, null);
        }
        if (uniqueBranchTargets.size() == 1) {
            return validate(uniqueBranchTargets.getFirst(), SourceResolutionBasis.ACTIVE_BRANCH_LATEST);
        }

        List<Candidate> uniqueSessionTargets = uniqueTargets(activeSessionCandidates.stream()
                .filter(candidate -> aclEvaluator.canRead(identity, candidate.source()))
                .toList());
        if (uniqueSessionTargets.isEmpty()) {
            throw failure(SourceFailureCode.SOURCE_NOT_BOUND, null);
        }
        if (uniqueSessionTargets.size() > 1) {
            throw failure(SourceFailureCode.SOURCE_AMBIGUOUS, null);
        }
        return validate(uniqueSessionTargets.getFirst(), SourceResolutionBasis.SESSION_UNIQUE);
    }

    private ResolvedSource resolveExactNameOrNull(
            String requestedName,
            RequestIdentity identity,
            List<Candidate> candidates
    ) {
        List<Candidate> allExactMatches = uniqueTargets(candidates.stream()
                .filter(candidate -> matchesExactName(candidate, requestedName))
                .toList());
        List<Candidate> exactMatches = allExactMatches.stream()
                .filter(candidate -> aclEvaluator.canRead(identity, candidate.source()))
                .toList();
        if (exactMatches.size() > 1) {
            throw failure(SourceFailureCode.SOURCE_AMBIGUOUS, null);
        }
        if (exactMatches.size() == 1) {
            return validate(exactMatches.getFirst(), SourceResolutionBasis.EXACT_NAME_OR_ALIAS);
        }
        if (!allExactMatches.isEmpty()) {
            throw failure(SourceFailureCode.SOURCE_FORBIDDEN, allExactMatches.getFirst().source().sourceId());
        }
        return null;
    }

    private ResolvedSource resolveExplicit(
            SourceResolutionRequest request,
            RequestIdentity identity,
            Map<UUID, AgentSourceRecord> sourcesById,
            Map<UUID, AgentSourceVersionRecord> versionsById,
            List<Candidate> activeBranchCandidates,
            List<Candidate> activeSessionCandidates
    ) {
        AgentSourceRecord referencedSource = requireReferencedSource(request, sourcesById, versionsById);
        if (!aclEvaluator.canRead(identity, referencedSource)) {
            throw failure(SourceFailureCode.SOURCE_FORBIDDEN, referencedSource.sourceId());
        }
        requireExplicitVersionBelongsToSource(request, referencedSource, versionsById);
        if (referencedSource.deletedAt() != null) {
            throw failure(SourceFailureCode.SOURCE_GONE, referencedSource.sourceId());
        }
        AgentSourceVersionRecord referencedVersion = request.explicitVersionId() == null
                ? versionsById.get(referencedSource.currentVersionId())
                : versionsById.get(request.explicitVersionId());
        if (referencedVersion != null) {
            if (referencedVersion.status() == SourceLifecycleStatus.DELETED
                    || referencedVersion.deletedAt() != null) {
                throw failure(SourceFailureCode.SOURCE_GONE, referencedSource.sourceId());
            }
            if (referencedVersion.status() != SourceLifecycleStatus.READY) {
                throw failure(SourceFailureCode.SOURCE_NOT_READY, referencedSource.sourceId());
            }
        }

        Predicate<Candidate> sourceMatches = request.explicitSourceId() == null
                ? candidate -> true
                : candidate -> request.explicitSourceId().equals(candidate.source().sourceId());
        Predicate<Candidate> versionMatches = request.explicitVersionId() == null
                ? candidate -> true
                : candidate -> request.explicitVersionId().equals(candidate.version().versionId());

        List<Candidate> matches = explicitMatches(
                identity,
                sourceMatches,
                versionMatches,
                activeBranchCandidates
        );
        if (matches.isEmpty()) {
            matches = explicitMatches(
                    identity,
                    sourceMatches,
                    versionMatches,
                    activeSessionCandidates
            );
        }
        if (matches.isEmpty()) {
            throw failure(SourceFailureCode.SOURCE_NOT_BOUND, request.explicitSourceId());
        }

        if (request.explicitVersionId() == null) {
            if (referencedSource.currentVersionId() == null) {
                throw failure(SourceFailureCode.SOURCE_NOT_READY, referencedSource.sourceId());
            }
            List<Candidate> currentVersionMatches = matches.stream()
                    .filter(candidate -> referencedSource.currentVersionId().equals(candidate.version().versionId()))
                    .sorted(LATEST_BINDING)
                    .toList();
            if (currentVersionMatches.isEmpty()) {
                throw failure(SourceFailureCode.SOURCE_NOT_BOUND, referencedSource.sourceId());
            }
            return validate(currentVersionMatches.getFirst(), SourceResolutionBasis.EXPLICIT);
        }

        Candidate selected = matches.stream().sorted(LATEST_BINDING).findFirst().orElseThrow();
        return validate(selected, SourceResolutionBasis.EXPLICIT);
    }

    private List<Candidate> explicitMatches(
            RequestIdentity identity,
            Predicate<Candidate> sourceMatches,
            Predicate<Candidate> versionMatches,
            List<Candidate> candidates
    ) {
        return candidates.stream()
                .filter(sourceMatches.and(versionMatches))
                .filter(candidate -> aclEvaluator.canRead(identity, candidate.source()))
                .toList();
    }

    private static AgentSourceRecord requireReferencedSource(
            SourceResolutionRequest request,
            Map<UUID, AgentSourceRecord> sourcesById,
            Map<UUID, AgentSourceVersionRecord> versionsById
    ) {
        if (request.explicitSourceId() != null) {
            AgentSourceRecord source = sourcesById.get(request.explicitSourceId());
            if (source == null) {
                throw failure(SourceFailureCode.SOURCE_NOT_FOUND, request.explicitSourceId());
            }
            return source;
        }
        AgentSourceVersionRecord version = versionsById.get(request.explicitVersionId());
        if (version == null) {
            throw failure(SourceFailureCode.SOURCE_NOT_FOUND, null);
        }
        AgentSourceRecord source = sourcesById.get(version.sourceId());
        if (source == null) {
            throw failure(SourceFailureCode.SOURCE_NOT_FOUND, version.sourceId());
        }
        return source;
    }

    private static void requireExplicitVersionBelongsToSource(
            SourceResolutionRequest request,
            AgentSourceRecord source,
            Map<UUID, AgentSourceVersionRecord> versionsById
    ) {
        if (request.explicitVersionId() == null) {
            return;
        }
        AgentSourceVersionRecord version = versionsById.get(request.explicitVersionId());
        if (version == null || !source.sourceId().equals(version.sourceId())) {
            throw failure(SourceFailureCode.SOURCE_NOT_FOUND, source.sourceId());
        }
    }

    private static Map<UUID, AgentSourceRecord> indexSources(List<AgentSourceRecord> sources) {
        Map<UUID, AgentSourceRecord> result = new HashMap<>();
        for (AgentSourceRecord source : sources) {
            AgentSourceRecord previous = result.put(source.sourceId(), source);
            if (previous != null) {
                throw new IllegalArgumentException("duplicate sourceId in resolution snapshot: " + source.sourceId());
            }
        }
        return result;
    }

    private static Map<UUID, AgentSourceVersionRecord> indexVersions(List<AgentSourceVersionRecord> versions) {
        Map<UUID, AgentSourceVersionRecord> result = new HashMap<>();
        for (AgentSourceVersionRecord version : versions) {
            AgentSourceVersionRecord previous = result.put(version.versionId(), version);
            if (previous != null) {
                throw new IllegalArgumentException("duplicate versionId in resolution snapshot: " + version.versionId());
            }
        }
        return result;
    }

    private static List<Candidate> joinSessionBindings(
            UUID sessionId,
            List<AgentSourceBindingRecord> bindings,
            Map<UUID, AgentSourceRecord> sourcesById,
            Map<UUID, AgentSourceVersionRecord> versionsById,
            boolean includeInactiveAcceptedTurnBindings
    ) {
        List<Candidate> result = new ArrayList<>();
        for (AgentSourceBindingRecord binding : bindings) {
            if ((!includeInactiveAcceptedTurnBindings && !binding.active())
                    || !sessionId.equals(binding.sessionId())) {
                continue;
            }
            AgentSourceRecord source = sourcesById.get(binding.sourceId());
            AgentSourceVersionRecord version = versionsById.get(binding.versionId());
            if (source == null || version == null || !source.sourceId().equals(version.sourceId())) {
                continue;
            }
            result.add(new Candidate(source, version, binding));
        }
        return List.copyOf(result);
    }

    private static boolean matchesExactName(Candidate candidate, String requestedName) {
        if (requestedName.equals(SourceNameNormalizer.normalize(candidate.source().normalizedName()))
                || requestedName.equals(SourceNameNormalizer.normalize(candidate.source().displayName()))
                || requestedName.equals(SourceNameNormalizer.normalize(candidate.binding().aliasAtBindTime()))) {
            return true;
        }
        return candidate.source().aliases().stream()
                .map(SourceNameNormalizer::normalize)
                .anyMatch(requestedName::equals);
    }

    private static List<Candidate> uniqueTargets(List<Candidate> candidates) {
        Map<TargetKey, Candidate> result = new HashMap<>();
        for (Candidate candidate : candidates) {
            TargetKey key = new TargetKey(candidate.source().sourceId(), candidate.version().versionId());
            result.merge(key, candidate, SourceRegistryResolver::latest);
        }
        return result.values().stream().sorted(LATEST_BINDING).toList();
    }

    private static Candidate latest(Candidate left, Candidate right) {
        return LATEST_BINDING.compare(left, right) <= 0 ? left : right;
    }

    private static ResolvedSource validate(Candidate candidate, SourceResolutionBasis basis) {
        if (candidate.source().deletedAt() != null
                || candidate.version().status() == SourceLifecycleStatus.DELETED
                || candidate.version().deletedAt() != null) {
            throw failure(SourceFailureCode.SOURCE_GONE, candidate.source().sourceId());
        }
        if (candidate.version().status() != SourceLifecycleStatus.READY) {
            throw failure(SourceFailureCode.SOURCE_NOT_READY, candidate.source().sourceId());
        }
        return new ResolvedSource(candidate.source(), candidate.version(), candidate.binding(), basis);
    }

    private static SourceResolutionException failure(SourceFailureCode code, UUID sourceId) {
        return new SourceResolutionException(code, sourceId);
    }

    private record Candidate(
            AgentSourceRecord source,
            AgentSourceVersionRecord version,
            AgentSourceBindingRecord binding
    ) {
    }

    private record TargetKey(UUID sourceId, UUID versionId) {
    }
}
