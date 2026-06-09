package com.svedentsov.qa.knowledge.agent.skills;

import com.svedentsov.qa.knowledge.agent.model.RequirementFragment;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class RequirementFragmentReviewSkill {

    public static final String NAME = "requirement-fragment-review-skill";
    private static final int MAX_TITLE_LENGTH = 255;
    private static final int MIN_CONTENT_LENGTH = 12;
    private static final Set<String> ALLOWED_REQUIREMENT_TYPES = Set.of(
            "FUNCTIONAL",
            "NON_FUNCTIONAL",
            "BUSINESS_RULE",
            "CONSTRAINT",
            "SECURITY",
            "PERFORMANCE",
            "USABILITY",
            "AVAILABILITY"
    );
    private static final Set<String> ALLOWED_FRAGMENT_TYPES = Set.of(
            "OVERVIEW",
            "FEATURE_GOAL",
            "BUSINESS_RULE",
            "WORKFLOW",
            "INTEGRATION_FLOW",
            "INTEGRATION_EVENT",
            "API_CONTRACT",
            "CONFIGURATION",
            "DATA_CONTRACT",
            "TEST_DATA",
            "DEPENDENCY",
            "NON_FUNCTIONAL_REQUIREMENT",
            "OPEN_QUESTION",
            "REFERENCE",
            "REQUIREMENT"
    );
    private static final Set<String> ALLOWED_PRIORITIES = Set.of(
            "CRITICAL",
            "HIGH",
            "MEDIUM",
            "LOW",
            "OPTIONAL"
    );

    public Mono<Result> execute(List<RequirementFragment> fragments) {
        List<RequirementFragment> accepted = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        for (RequirementFragment fragment : fragments == null ? List.<RequirementFragment>of() : fragments) {
            if (!hasText(fragment.title())) {
                errors.add("Пропущен фрагмент без заголовка с порядком " + fragment.order());
                continue;
            }
            if (!hasText(fragment.content()) || fragment.content().trim().length() < MIN_CONTENT_LENGTH) {
                errors.add("Пропущен фрагмент со слишком коротким содержимым: " + fragment.title());
                continue;
            }
            accepted.add(normalize(fragment));
        }

        return Mono.just(new Result(accepted, fragments == null ? 0 : fragments.size() - accepted.size(), errors));
    }

    private RequirementFragment normalize(RequirementFragment fragment) {
        String title = fragment.title().trim();
        if (title.length() > MAX_TITLE_LENGTH) {
            title = title.substring(0, MAX_TITLE_LENGTH).trim();
        }
        double confidence = Math.max(0.0, Math.min(1.0, fragment.confidence()));
        String requirementType = normalizeAllowed(fragment.requirementType(), ALLOWED_REQUIREMENT_TYPES, "FUNCTIONAL");
        return new RequirementFragment(
                fragment.sourceFragmentId(),
                fragment.categoryId(),
                normalizeNullableKey(fragment.categoryKey()),
                normalizeAllowed(fragment.fragmentType(), ALLOWED_FRAGMENT_TYPES, fragmentTypeFromRequirementType(requirementType)),
                title,
                fragment.content().trim(),
                requirementType,
                normalizeAllowed(fragment.priority(), ALLOWED_PRIORITIES, "MEDIUM"),
                confidence,
                normalizeNullableScore(fragment.testabilityScore()),
                normalizeNullableScore(fragment.riskScore()),
                trimToNull(fragment.classificationReason()),
                fragment.sourceSnippet(),
                fragment.sourcePath(),
                fragment.order(),
                fragment.tags(),
                fragment.contentHash(),
                fragment.artifactPayload()
        );
    }

    private String normalizeAllowed(String value, Set<String> allowedValues, String fallback) {
        if (!hasText(value)) {
            return fallback;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return allowedValues.contains(normalized) ? normalized : fallback;
    }

    private String normalizeNullableKey(String value) {
        return hasText(value)
                ? value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_')
                : null;
    }

    private String fragmentTypeFromRequirementType(String requirementType) {
        return switch (normalizeAllowed(requirementType, ALLOWED_REQUIREMENT_TYPES, "FUNCTIONAL")) {
            case "BUSINESS_RULE" -> "BUSINESS_RULE";
            case "NON_FUNCTIONAL", "SECURITY", "PERFORMANCE", "USABILITY", "AVAILABILITY" ->
                    "NON_FUNCTIONAL_REQUIREMENT";
            case "CONSTRAINT" -> "DEPENDENCY";
            default -> "REQUIREMENT";
        };
    }

    private Double normalizeNullableScore(Double value) {
        return value == null ? null : Math.max(0.0, Math.min(1.0, value));
    }

    private String trimToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record Result(
            List<RequirementFragment> acceptedFragments,
            int skippedCount,
            List<String> errors
    ) {
    }
}
