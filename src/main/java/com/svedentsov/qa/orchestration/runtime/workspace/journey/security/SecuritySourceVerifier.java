package com.svedentsov.qa.orchestration.runtime.workspace.journey.security;

import org.springframework.stereotype.Component;

import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** Проверяет точные версии OpenAPI и кода до извлечения правил. */
@Component
public final class SecuritySourceVerifier {

    public AuthoritativeSourceBundle verify(
        SourceRequest request,
        AuthoritativeSourceBundle bundle
    ) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(bundle, "bundle");
        String scopeHash = request.scope().scopeHash();
        if (!request.scope().equals(bundle.scope())) {
            throw new SecurityException("SECURITY_SOURCE_SCOPE_MISMATCH");
        }
        OpenApiSnapshot openApi = bundle.openApi();
        CodeSnapshot code = bundle.code();
        if (!openApi.specificationId().equals(request.specificationId())
            || !openApi.version().equals(request.expectedSpecificationVersion())
            || !openApi.documentHash().equals(request.expectedOpenApiDocumentHash())
            || !code.repositoryId().equals(request.repositoryId())
            || !code.commitHash().equals(request.expectedCommitHash())
            || !code.treeHash().equals(request.expectedTreeHash())) {
            throw new IllegalArgumentException("SECURITY_SOURCE_VERSION_MISMATCH");
        }
        if (openApi.endpoints().isEmpty() || code.files().isEmpty()) {
            throw new IllegalArgumentException("SECURITY_SOURCE_CONTENT_EMPTY");
        }
        boolean endpointHashes = openApi.endpoints().stream().allMatch(endpoint ->
            SecurityJourneyHashing.endpointHash(endpoint).equals(endpoint.endpointHash()));
        if (!endpointHashes
            || !SecurityJourneyHashing.openApiSnapshotHash(openApi).equals(openApi.snapshotHash())
            || !SecurityJourneyHashing.codeSnapshotHash(code).equals(code.snapshotHash())
            || !SecurityJourneyHashing.sourceBundleHash(bundle).equals(bundle.bundleHash())) {
            throw new IllegalArgumentException("SECURITY_SOURCE_HASH_INVALID");
        }
        boolean openApiEvidence = openApi.evidence().stream().anyMatch(item -> item.verified()
            && item.scopeHash().equals(scopeHash)
            && item.kind() == EvidenceKind.OPENAPI_SOURCE
            && item.contentHash().equals(openApi.documentHash()));
        boolean codeEvidence = code.evidence().stream().anyMatch(item -> item.verified()
            && item.scopeHash().equals(scopeHash)
            && item.kind() == EvidenceKind.CODE_SOURCE
            && item.contentHash().equals(code.treeHash()));
        boolean scopeLeak = openApi.evidence().stream().anyMatch(item -> !item.scopeHash().equals(scopeHash))
            || code.evidence().stream().anyMatch(item -> !item.scopeHash().equals(scopeHash));
        if (!openApiEvidence || !codeEvidence || scopeLeak
            || bundle.fetchedAt().isBefore(request.requestedAt())
            || bundle.fetchedAt().isBefore(openApi.observedAt())
            || bundle.fetchedAt().isBefore(code.observedAt())) {
            throw new IllegalArgumentException("SECURITY_SOURCE_EVIDENCE_INVALID");
        }
        return bundle;
    }
}
