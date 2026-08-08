package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .RuleMechanism;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Server-owned identities for mandatory checks that are not configurable
 * profile evaluators.
 */
public final class PushPackagedEvaluatorRegistry {

    public static final String VERSION = "push-system-evaluator-registry-v1";

    /**
     * Checks that are always executed by deterministic, corpus or reference
     * engines. They deliberately stay outside evaluator profile bindings.
     */
    private static final List<SystemDefinition> SYSTEM_DEFINITIONS = List.of(
            system("UNRESOLVED_PLACEHOLDER", "CONTENT_INTEGRITY",
                    "Unresolved placeholder",
                    "Detects unresolved template placeholders.",
                    RuleMechanism.DETERMINISTIC),
            system("UNICODE_INTEGRITY_VIOLATION", "CONTENT_INTEGRITY",
                    "Unicode integrity",
                    "Detects unsafe Unicode content.",
                    RuleMechanism.DETERMINISTIC),
            system("PROVIDER_HARD_LIMIT_EXCEEDED", "PROVIDER_CONSTRAINTS",
                    "Provider hard limit",
                    "Detects content that exceeds a provider hard limit.",
                    RuleMechanism.DETERMINISTIC),
            system("PROVIDER_SAFE_ZONE_EXCEEDED", "PROVIDER_CONSTRAINTS",
                    "Provider safe zone",
                    "Warns when content leaves the provider safe zone.",
                    RuleMechanism.DETERMINISTIC),
            system("RECIPIENT_ID_EXPOSED", "PRIVACY",
                    "Recipient identifier exposure",
                    "Detects a recipient identifier in push content.",
                    RuleMechanism.DETERMINISTIC),
            system("PII_CONFIRMED", "PRIVACY", "Confirmed PII",
                    "Detects confirmed personally identifiable information.",
                    RuleMechanism.DETERMINISTIC),
            system("PII_CANDIDATE", "PRIVACY", "Possible PII",
                    "Flags a possible personal-data disclosure for review.",
                    RuleMechanism.DETERMINISTIC),
            system("SECRET_EXPOSED", "PRIVACY", "Secret exposure",
                    "Detects credentials and secret-like material.",
                    RuleMechanism.DETERMINISTIC),
            system("EXACT_CONTENT_DUPLICATE", "CORPUS_INTEGRITY",
                    "Exact content duplicate",
                    "Detects duplicate normalized push content in a run.",
                    RuleMechanism.DETERMINISTIC),
            system("DUPLICATE_RECIPIENT", "CORPUS_INTEGRITY",
                    "Duplicate recipient",
                    "Detects duplicate recipient delivery in a run.",
                    RuleMechanism.DETERMINISTIC),
            reference("BRAND_GUIDE_FORBIDDEN_PHRASE", "BRAND_GUIDELINES",
                    "Brand-guide forbidden phrase"),
            reference("TERMINOLOGY_DENYLIST_MATCH", "TERMINOLOGY",
                    "Terminology denylist match"),
            reference("PRODUCT_CATALOG_INACTIVE_REFERENCE", "PRODUCT_REFERENCE",
                    "Inactive product reference"),
            reference("PRODUCT_AVAILABILITY_MISMATCH", "PRODUCT_REFERENCE",
                    "Product availability mismatch"),
            reference("PRODUCT_PRICE_MISMATCH", "PRODUCT_REFERENCE",
                    "Product price mismatch"),
            reference("PROMOTION_MINIMUM_ORDER_MISMATCH", "PROMOTION_REFERENCE",
                    "Promotion minimum-order mismatch"),
            reference("PROMOTION_PRODUCT_MISMATCH", "PROMOTION_REFERENCE",
                    "Promotion product mismatch"),
            reference("PROMOTION_NOT_EFFECTIVE", "PROMOTION_REFERENCE",
                    "Inactive promotion claim"),
            reference("PROMOTION_DISCOUNT_MISMATCH", "PROMOTION_REFERENCE",
                    "Promotion discount mismatch"),
            reference("PROMOTION_QUALIFIER_MISSING", "PROMOTION_REFERENCE",
                    "Promotion qualifier missing"),
            reference("ELIGIBILITY_QUALIFIER_MISSING", "ELIGIBILITY_REFERENCE",
                    "Eligibility qualifier missing"),
            reference("CAMPAIGN_OBJECTIVE_CTA_MISSING", "CAMPAIGN_OBJECTIVE",
                    "Campaign objective CTA missing"),
            reference("CAMPAIGN_OBJECTIVE_CLAIM_NOT_ALLOWED", "CAMPAIGN_OBJECTIVE",
                    "Campaign objective claim not allowed"),
            reference("DELIVERY_SLA_MISMATCH", "DELIVERY_REFERENCE",
                    "Delivery SLA mismatch"),
            reference("DELIVERY_FEE_MISMATCH", "DELIVERY_REFERENCE",
                    "Delivery fee mismatch"),
            reference("DELIVERY_FEE_AMOUNT_MISMATCH", "DELIVERY_REFERENCE",
                    "Delivery fee amount mismatch"),
            reference("DELIVERY_SLA_QUALIFIER_MISSING", "DELIVERY_REFERENCE",
                    "Delivery SLA qualifier missing")
    );
    private static final Map<String, SystemDefinition> SYSTEM_BY_CODE =
            SYSTEM_DEFINITIONS.stream().collect(Collectors.toUnmodifiableMap(
                    SystemDefinition::evaluatorCode,
                    definition -> definition
            ));

    private PushPackagedEvaluatorRegistry() {
    }

    public static List<SystemDefinition> systemDefinitions() {
        return SYSTEM_DEFINITIONS;
    }

    public static Optional<SystemDefinition> findSystem(String evaluatorCode) {
        return Optional.ofNullable(SYSTEM_BY_CODE.get(evaluatorCode));
    }

    private static SystemDefinition system(
            String evaluatorCode,
            String familyCode,
            String label,
            String description,
            RuleMechanism mechanism
    ) {
        return new SystemDefinition(
                evaluatorCode,
                familyCode,
                label,
                description,
                mechanism,
                digest(evaluatorCode, familyCode, mechanism.name(),
                        "MANDATORY_SYSTEM")
        );
    }

    private static SystemDefinition reference(
            String evaluatorCode,
            String familyCode,
            String label
    ) {
        return system(
                evaluatorCode,
                familyCode,
                label,
                "Checks a claim against an immutable reference snapshot.",
                RuleMechanism.REFERENCE_CONTEXT
        );
    }

    private static String digest(String... values) {
        try {
            String value = String.join("\n", values);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not digest system evaluator",
                    error
            );
        }
    }

    private static String machineCode(
            String value,
            String field,
            int maximum
    ) {
        String normalized = required(value, field, maximum);
        if (!normalized.matches("[A-Z][A-Z0-9_]*")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String required(
            String value,
            String field,
            int maximum
    ) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isEmpty() || normalized.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    /** Immutable catalog identity for an always-on non-profile evaluator. */
    public record SystemDefinition(
            String evaluatorCode,
            String familyCode,
            String label,
            String description,
            RuleMechanism mechanism,
            String definitionDigest
    ) {

        public SystemDefinition {
            evaluatorCode = machineCode(evaluatorCode, "evaluatorCode", 120);
            familyCode = machineCode(familyCode, "familyCode", 80);
            label = required(label, "label", 200);
            description = required(description, "description", 2000);
            mechanism = Objects.requireNonNull(mechanism, "mechanism");
            if (mechanism != RuleMechanism.DETERMINISTIC
                    && mechanism != RuleMechanism.REFERENCE_CONTEXT) {
                throw new IllegalArgumentException(
                        "system evaluator mechanism is invalid"
                );
            }
            if (!definitionDigest.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "definitionDigest is invalid"
                );
            }
        }
    }
}
