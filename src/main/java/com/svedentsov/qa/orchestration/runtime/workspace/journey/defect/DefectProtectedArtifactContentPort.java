package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import reactor.core.publisher.Mono;

import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.DataScope;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.EvidenceRef;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ProtectedArtifactRef;

/**
 * Доверенная серверная граница чтения уже очищенного текстового содержимого
 * защищённого артефакта. Переданная клиентом ссылка сама по себе не является
 * содержимым и не может использоваться для создания задачи.
 */
public interface DefectProtectedArtifactContentPort {

    Mono<ResolvedTextArtifact> readSanitizedText(
            DataScope scope,
            ProtectedArtifactRef reference,
            ContentRole role
    );

    enum ContentRole {
        TITLE,
        DESCRIPTION
    }

    /** Повторно прочитанное содержимое вместе с доказательством его происхождения. */
    record ResolvedTextArtifact(
            String artifactId,
            String contentHash,
            String mediaType,
            String sanitizedText,
            EvidenceRef evidence
    ) {
        public ResolvedTextArtifact {
            artifactId = Objects.requireNonNull(artifactId, "artifactId");
            contentHash = Objects.requireNonNull(contentHash, "contentHash");
            mediaType = Objects.requireNonNull(mediaType, "mediaType");
            sanitizedText = Objects.requireNonNull(sanitizedText, "sanitizedText");
            evidence = Objects.requireNonNull(evidence, "evidence");
        }
    }
}
