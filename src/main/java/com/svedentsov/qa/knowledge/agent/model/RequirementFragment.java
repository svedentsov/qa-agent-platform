package com.svedentsov.qa.knowledge.agent.model;

import java.util.List;
import java.util.Map;

public record RequirementFragment(
        String sourceFragmentId,
        String categoryId,
        String categoryKey,
        String fragmentType,
        String title,
        String content,
        String requirementType,
        String priority,
        double confidence,
        Double testabilityScore,
        Double riskScore,
        String classificationReason,
        String sourceSnippet,
        String sourcePath,
        int order,
        List<String> tags,
        String contentHash,
        Map<String, Object> artifactPayload
) {

    public RequirementFragment(
            String sourceFragmentId,
            String fragmentType,
            String title,
            String content,
            String requirementType,
            String priority,
            double confidence,
            Double testabilityScore,
            Double riskScore,
            String classificationReason,
            String sourceSnippet,
            String sourcePath,
            int order,
            List<String> tags,
            String contentHash) {

        this(
                sourceFragmentId,
                null,
                null,
                fragmentType,
                title,
                content,
                requirementType,
                priority,
                confidence,
                testabilityScore,
                riskScore,
                classificationReason,
                sourceSnippet,
                sourcePath,
                order,
                tags,
                contentHash,
                Map.of());
    }

    public RequirementFragment(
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
            String contentHash) {

        this(
                sourceFragmentId,
                null,
                null,
                fragmentTypeFromRequirementType(requirementType),
                title,
                content,
                requirementType,
                priority,
                confidence,
                null,
                null,
                classificationReason,
                sourceSnippet,
                sourcePath,
                order,
                tags,
                contentHash,
                Map.of());
    }

    public RequirementFragment {
        tags = tags == null ? List.of() : List.copyOf(tags);
        artifactPayload = artifactPayload == null ? Map.of() : Map.copyOf(artifactPayload);
        categoryKey = hasText(categoryKey)
                ? categoryKey.trim().toUpperCase(java.util.Locale.ROOT).replace('-', '_').replace(' ', '_')
                : categoryKey;
        fragmentType = hasText(fragmentType)
                ? fragmentType.trim().toUpperCase(java.util.Locale.ROOT).replace('-', '_').replace(' ', '_')
                : fragmentTypeFromRequirementType(requirementType);
    }

    public RequirementFragment withIdentity(int newOrder, String newSourceFragmentId, String newContentHash) {
        return new RequirementFragment(
                newSourceFragmentId,
                categoryId,
                categoryKey,
                fragmentType,
                title,
                content,
                requirementType,
                priority,
                confidence,
                testabilityScore,
                riskScore,
                classificationReason,
                sourceSnippet,
                sourcePath,
                newOrder,
                tags,
                newContentHash,
                artifactPayload
        );
    }

    private static String fragmentTypeFromRequirementType(String requirementType) {
        if (!hasText(requirementType)) {
            return "REQUIREMENT";
        }
        return switch (requirementType.trim().toUpperCase(java.util.Locale.ROOT).replace('-', '_').replace(' ', '_')) {
            case "BUSINESS_RULE" -> "BUSINESS_RULE";
            case "NON_FUNCTIONAL", "NON_FUNCTIONAL_REQUIREMENT", "SECURITY", "PERFORMANCE", "USABILITY", "AVAILABILITY" ->
                    "NON_FUNCTIONAL_REQUIREMENT";
            case "CONSTRAINT" -> "DEPENDENCY";
            default -> "REQUIREMENT";
        };
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
