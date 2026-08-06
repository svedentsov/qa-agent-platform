package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .Applicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .RuleAuthorityStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .RuleMechanism;

/** Strict allowlisted filters for the evaluator catalog read model. */
public record PushEvaluatorCatalogQuery(
        String q,
        String familyCode,
        RuleMechanism mechanism,
        RuleAuthorityStatus authority,
        Applicability applicability,
        Boolean referenceRequired,
        LifecycleScope lifecycle,
        Sort sort,
        int limit,
        int offset
) {

    public static final int DEFAULT_LIMIT = 100;
    public static final int MAX_LIMIT = 100;

    public PushEvaluatorCatalogQuery {
        q = normalizeQuery(q);
        familyCode = normalizeFamily(familyCode);
        lifecycle = lifecycle == null ? LifecycleScope.CURRENT : lifecycle;
        sort = sort == null ? Sort.POLICY_ORDER : sort;
        if (limit < 1 || limit > MAX_LIMIT || offset < 0) {
            throw new IllegalArgumentException(
                    "Evaluator catalog pagination is invalid"
            );
        }
    }

    public static PushEvaluatorCatalogQuery defaults() {
        return new PushEvaluatorCatalogQuery(
                null,
                null,
                null,
                null,
                null,
                null,
                LifecycleScope.CURRENT,
                Sort.POLICY_ORDER,
                DEFAULT_LIMIT,
                0
        );
    }

    public enum Sort {
        POLICY_ORDER,
        NAME,
        FAMILY,
        METHOD,
        SEVERITY_AUTHORITY
    }

    public enum LifecycleScope {
        CURRENT,
        ACTIVE,
        DRAFT,
        ARCHIVED,
        ALL
    }

    private static String normalizeQuery(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.isEmpty()) {
            return null;
        }
        if (normalized.length() > 160) {
            throw new IllegalArgumentException(
                    "Evaluator catalog query is too long"
            );
        }
        return normalized;
    }

    private static String normalizeFamily(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
        if (!normalized.matches("[A-Z][A-Z0-9_]{1,79}")) {
            throw new IllegalArgumentException("Evaluator family is invalid");
        }
        return normalized;
    }
}
