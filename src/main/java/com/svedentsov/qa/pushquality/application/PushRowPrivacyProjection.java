package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ContentProjection;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.DetailContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.FindingDetail;
import com.svedentsov.qa.pushquality.domain.PushSourceRowSummaryContracts.ContentField;

import java.util.List;
import java.util.Set;

/**
 * Shared exact-value projection for authorized detail and source-row views.
 */
final class PushRowPrivacyProjection {

    private PushRowPrivacyProjection() {
    }

    static ContentProjection contentProjection(
        NormalizedContent content,
        DetailContentVisibility visibility,
        Set<ContentField> sensitiveFields
    ) {
        if (visibility == DetailContentVisibility.EXPIRED
            || content == null) {
            return null;
        }
        return new ContentProjection(
            content.title(),
            content.description(),
            content.insightTitle(),
            content.insightDescription()
        );
    }

    static ContentProjection contentProjection(
        NormalizedContent content,
        DetailContentVisibility visibility,
        List<FindingDetail> findings
    ) {
        return contentProjection(content, visibility, Set.of());
    }

    /**
     * Keeps every uploaded value exact for authorized project users. Findings
     * remain explanatory metadata and never rewrite the source projection.
     */
    static ContentProjection contentProjection(
        NormalizedContent content,
        DetailContentVisibility visibility,
        JsonNode sensitiveEvidence
    ) {
        if (visibility == DetailContentVisibility.EXPIRED || content == null) {
            return null;
        }
        return new ContentProjection(
            content.title(),
            content.description(),
            content.insightTitle(),
            content.insightDescription()
        );
    }
}
