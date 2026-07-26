package com.svedentsov.qa.orchestration.source;

import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Минимальная граница авторизованного источника, доступная контуру свидетельств. */
public interface SourceEvidenceResolution {

    Mono<AuthorizedSource> resolveForEvidence(Request request);

    interface AuthorizedSource {
        UUID sourceId();

        UUID versionId();

        String displayName();

        String contentHash();

        boolean ready();

        default List<String> aliases() {
            return List.of();
        }
    }

    record Request(
            UUID sessionId,
            UUID activeBranchId,
            UUID acceptedTurnId,
            UUID explicitSourceId,
            UUID explicitVersionId,
            String exactNameOrAlias
    ) {
        public Request {
            sessionId = Objects.requireNonNull(sessionId, "sessionId");
            activeBranchId = Objects.requireNonNull(activeBranchId, "activeBranchId");
            exactNameOrAlias = exactNameOrAlias == null || exactNameOrAlias.isBlank()
                    ? null
                    : exactNameOrAlias.trim();
        }
    }
}
