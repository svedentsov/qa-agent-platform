package com.svedentsov.qa.knowledge.agent.model;

import java.util.List;

public record RequirementFragment(
        String sourceFragmentId,
        String title,
        String content,
        String requirementType,
        String priority,
        double confidence,
        String classificationReason,
        String sourceSnippet,
        String sourcePath,
        int order,
        List<String> tags,
        String contentHash
) {

    public RequirementFragment {
        tags = tags == null ? List.of() : List.copyOf(tags);
    }

    public RequirementFragment withIdentity(int newOrder, String newSourceFragmentId, String newContentHash) {
        return new RequirementFragment(
                newSourceFragmentId,
                title,
                content,
                requirementType,
                priority,
                confidence,
                classificationReason,
                sourceSnippet,
                sourcePath,
                newOrder,
                tags,
                newContentHash
        );
    }
}
