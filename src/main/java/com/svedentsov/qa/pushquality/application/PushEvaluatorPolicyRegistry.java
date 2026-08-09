package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.Applicability;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.MissingContextOutcome;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.OutcomeMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.PenaltySeverity;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.PolicyAudit;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.PolicyStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.ReferenceVersionField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.ReferenceVersions;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleAuthorityStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleDefinition;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleGroup;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.RuleOwnership;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.SourceClauseStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.SourceExampleRefs;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts.EvaluatorPolicySnapshot;
import com.svedentsov.qa.pushquality.domain
        .PushEvaluatorRolloutReferenceVersions;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Loads one immutable evaluator bootstrap policy and reconciles it with the
 * exhaustive source-clause catalog before exposing it to seed code.
 */
@Component
public final class PushEvaluatorPolicyRegistry {

    public static final String SOURCE_CATALOG_RESOURCE =
            "pushquality/evaluators/bootstrap/ru-v1/"
                    + "tov-source-clause-catalog-ru-v1.json";
    public static final String POLICY_RESOURCE =
            "pushquality/evaluators/bootstrap/ru-v1/"
                    + "tov-policy-ru-RU-rollout-v1.json";
    public static final String NORMALIZED_DIGEST_ALGORITHM =
            "SHA-256/v1(sorted length-prefixed UTF-8 policy tuples)";

    private static final Map<String, RuleMechanism> SOURCE_MECHANISMS =
            Map.of(
                    "D", RuleMechanism.DETERMINISTIC,
                    "S", RuleMechanism.SEMANTIC,
                    "H", RuleMechanism.HYBRID,
                    "R", RuleMechanism.REFERENCE_CONTEXT
            );

    private final EvaluatorPolicySnapshot snapshot;
    private final Map<String, RuleDefinition> rulesByCode;

    public PushEvaluatorPolicyRegistry(ObjectMapper objectMapper) {
        this.snapshot = loadPackaged(
                Objects.requireNonNull(objectMapper, "objectMapper")
        );
        this.rulesByCode = snapshot.rulesByCode();
    }

    public EvaluatorPolicySnapshot snapshot() {
        return snapshot;
    }

    public RuleDefinition requireRule(String ruleCode) {
        RuleDefinition rule = rulesByCode.get(ruleCode);
        if (rule == null) {
            throw new IllegalArgumentException(
                    "Unknown evaluator rule: " + ruleCode
            );
        }
        return rule;
    }

    public String normalizedDigest() {
        return snapshot.normalizedPolicyDigest();
    }

    private static EvaluatorPolicySnapshot loadPackaged(
            ObjectMapper objectMapper
    ) {
        ClassLoader loader = PushEvaluatorPolicyRegistry.class
                .getClassLoader();
        try (InputStream source = requireResource(
                loader,
                SOURCE_CATALOG_RESOURCE
        ); InputStream policy = requireResource(loader, POLICY_RESOURCE)) {
            return load(objectMapper, source, policy);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Cannot load packaged evaluator policy",
                    exception
            );
        }
    }

    static EvaluatorPolicySnapshot load(
            ObjectMapper objectMapper,
            InputStream sourceCatalog,
            InputStream policyResource
    ) throws IOException {
        JsonNode source = objectMapper.readTree(
                Objects.requireNonNull(sourceCatalog, "sourceCatalog")
        );
        JsonNode policy = objectMapper.readTree(
                Objects.requireNonNull(policyResource, "policyResource")
        );
        requireObject(source, "source catalog");
        requireObject(policy, "policy");

        validateCatalogBinding(source, policy);
        Map<String, List<SourceClause>> sourceRules = sourceRules(source);
        JsonNode policyRules = policy.path("rules");
        if (!policyRules.isArray()) {
            throw new IllegalArgumentException("policy.rules must be an array");
        }

        List<RuleDefinition> rules = new ArrayList<>();
        Set<String> configuredCodes = new HashSet<>();
        for (JsonNode ruleNode : policyRules) {
            String ruleCode = text(ruleNode, "ruleCode");
            if (!configuredCodes.add(ruleCode)) {
                throw new IllegalArgumentException(
                        "duplicate policy ruleCode: " + ruleCode
                );
            }
            List<SourceClause> clauses = sourceRules.get(ruleCode);
            if (clauses == null || clauses.isEmpty()) {
                throw new IllegalArgumentException(
                        "policy rule has no mapped source clause: " + ruleCode
                );
            }
            rules.add(resolveRule(ruleNode, clauses));
        }
        if (!configuredCodes.equals(sourceRules.keySet())) {
            Set<String> missing = new HashSet<>(sourceRules.keySet());
            missing.removeAll(configuredCodes);
            Set<String> unexpected = new HashSet<>(configuredCodes);
            unexpected.removeAll(sourceRules.keySet());
            throw new IllegalArgumentException(
                    "policy/source rule mismatch; missing=" + missing
                            + ", unexpected=" + unexpected
            );
        }

        EvaluatorPolicySnapshot result = new EvaluatorPolicySnapshot(
                text(policy, "policyId"),
                text(policy, "version"),
                text(policy, "locale"),
                enumValue(
                        PolicyStatus.class,
                        text(policy, "status"),
                        "status"
                ),
                text(policy, "sourceDocumentUrl"),
                text(policy, "sourceRevisionLabel"),
                text(policy, "sourceDigest"),
                text(policy, "sourceCoverageDigest"),
                text(policy, "normalizedPolicyDigest"),
                text(policy, "normalizedPolicyDigestAlgorithm"),
                referenceVersions(policy.path("referenceVersions")),
                audit(policy.path("audit")),
                rules
        );
        PushEvaluatorRolloutReferenceVersions.requireExactRollout(
                result.referenceVersions()
        );
        if (!NORMALIZED_DIGEST_ALGORITHM.equals(
                result.normalizedPolicyDigestAlgorithm()
        )) {
            throw new IllegalArgumentException(
                    "unsupported normalized policy digest algorithm"
            );
        }
        String calculatedDigest = calculateNormalizedDigest(result);
        if (!calculatedDigest.equals(result.normalizedPolicyDigest())) {
            throw new IllegalArgumentException(
                    "normalized policy digest mismatch: expected "
                            + result.normalizedPolicyDigest()
                            + " but calculated " + calculatedDigest
            );
        }
        return result;
    }

    public static String calculateNormalizedDigest(
            EvaluatorPolicySnapshot snapshot
    ) {
        EvaluatorPolicySnapshot required = Objects.requireNonNull(
                snapshot,
                "snapshot"
        );
        StringBuilder canonical = new StringBuilder(32_768);
        tuple(
                canonical,
                "policy",
                required.policyId(),
                required.version(),
                required.locale(),
                required.status().name(),
                required.sourceDocumentUrl(),
                required.sourceRevisionLabel(),
                required.sourceDigest(),
                required.sourceCoverageDigest(),
                required.normalizedPolicyDigestAlgorithm()
        );
        required.referenceVersions().asMap().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> tuple(
                        canonical,
                        "reference",
                        entry.getKey().name(),
                        entry.getValue()
                ));
        tuple(
                canonical,
                "audit",
                required.audit().createdBy(),
                required.audit().createdAt().toString(),
                required.audit().publishedBy(),
                required.audit().publishedAt().toString()
        );
        required.rules().stream()
                .sorted(Comparator.comparing(RuleDefinition::ruleCode))
                .forEach(rule -> appendRule(canonical, rule));
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(
                    canonical.toString().getBytes(StandardCharsets.UTF_8)
            ));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static void appendRule(
            StringBuilder canonical,
            RuleDefinition rule
    ) {
        tuple(
                canonical,
                "rule",
                rule.ruleCode(),
                rule.group().name(),
                rule.authorityStatus().name(),
                rule.sourceStatus().name(),
                sortedNames(rule.mechanisms()),
                rule.applicability().name(),
                rule.missingContextOutcome().name(),
                rule.outcomeMapping().name(),
                Integer.toString(rule.weight()),
                Integer.toString(rule.maximumPenalty()),
                rule.severity().name(),
                Boolean.toString(rule.hardGateAuthority()),
                rule.ownership().sourceDecisionOwner(),
                rule.ownership().findingOwner(),
                rule.ownership().penaltyOwner(),
                sortedStrings(rule.sourceClauseIds()),
                sortedNames(rule.referenceVersionFields())
        );
        rule.sourceExamples().stream()
                .sorted(Comparator.comparing(
                        SourceExampleRefs::sourceClauseId
                ))
                .forEach(example -> tuple(
                        canonical,
                        "example",
                        rule.ruleCode(),
                        example.sourceClauseId(),
                        example.positiveRef(),
                        example.negativeRef(),
                        example.exceptionRef()
                ));
    }

    private static RuleDefinition resolveRule(
            JsonNode ruleNode,
            List<SourceClause> clauses
    ) {
        Set<SourceClauseStatus> statuses = new HashSet<>();
        Set<String> sourceOwners = new HashSet<>();
        EnumSet<RuleMechanism> mechanisms = EnumSet.noneOf(
                RuleMechanism.class
        );
        List<String> sourceClauseIds = new ArrayList<>();
        List<SourceExampleRefs> examples = new ArrayList<>();
        for (SourceClause clause : clauses) {
            statuses.add(clause.status());
            sourceOwners.add(clause.owner());
            mechanisms.addAll(clause.mechanisms());
            sourceClauseIds.add(clause.sourceClauseId());
            examples.add(clause.examples());
        }
        if (statuses.size() != 1) {
            throw new IllegalArgumentException(
                    "one rule cannot mix source statuses: "
                            + text(ruleNode, "ruleCode")
            );
        }
        if (sourceOwners.size() != 1) {
            throw new IllegalArgumentException(
                    "one rule cannot have duplicate decision owners: "
                            + text(ruleNode, "ruleCode")
            );
        }
        SourceClauseStatus sourceStatus = statuses.iterator().next();
        RuleOwnership ownership = new RuleOwnership(
                sourceOwners.iterator().next(),
                text(ruleNode, "findingOwner"),
                text(ruleNode, "penaltyOwner")
        );
        return new RuleDefinition(
                text(ruleNode, "ruleCode"),
                enumValue(
                        RuleGroup.class,
                        text(ruleNode, "group"),
                        "group"
                ),
                enumValue(
                        RuleAuthorityStatus.class,
                        text(ruleNode, "authorityStatus"),
                        "authorityStatus"
                ),
                sourceStatus,
                List.copyOf(mechanisms),
                enumValue(
                        Applicability.class,
                        text(ruleNode, "applicability"),
                        "applicability"
                ),
                enumValue(
                        MissingContextOutcome.class,
                        text(ruleNode, "missingContextOutcome"),
                        "missingContextOutcome"
                ),
                enumValue(
                        OutcomeMapping.class,
                        text(ruleNode, "outcomeMapping"),
                        "outcomeMapping"
                ),
                integer(ruleNode, "weight"),
                integer(ruleNode, "maximumPenalty"),
                enumValue(
                        PenaltySeverity.class,
                        text(ruleNode, "severity"),
                        "severity"
                ),
                bool(ruleNode, "hardGateAuthority"),
                ownership,
                sourceClauseIds.stream().sorted().toList(),
                examples,
                enumList(
                        ReferenceVersionField.class,
                        ruleNode.path("referenceVersionFields"),
                        "referenceVersionFields"
                )
        );
    }

    private static Map<String, List<SourceClause>> sourceRules(
            JsonNode source
    ) {
        JsonNode clauses = source.path("clauses");
        if (!clauses.isArray()) {
            throw new IllegalArgumentException(
                    "source catalog clauses must be an array"
            );
        }
        Map<String, List<SourceClause>> result = new LinkedHashMap<>();
        for (JsonNode clause : clauses) {
            String ruleCode = nullableText(clause.path("ruleCode"));
            SourceClauseStatus status = enumValue(
                    SourceClauseStatus.class,
                    text(clause, "status"),
                    "source status"
            );
            if (ruleCode == null) {
                if (status != SourceClauseStatus.CONFLICT
                        && status != SourceClauseStatus.SOURCE_GAP) {
                    throw new IllegalArgumentException(
                            "unmapped source clause must be conflict or gap"
                    );
                }
                continue;
            }
            if (status == SourceClauseStatus.CONFLICT
                    || status == SourceClauseStatus.SOURCE_GAP) {
                throw new IllegalArgumentException(
                        "conflict/source-gap clause cannot own a ruleCode"
                );
            }
            SourceClause mapped = new SourceClause(
                    text(clause, "sourceClauseId"),
                    ruleCode,
                    status,
                    sourceMechanisms(clause.path("mechanisms")),
                    text(clause, "owner"),
                    sourceExamples(clause)
            );
            result.computeIfAbsent(ruleCode, ignored -> new ArrayList<>())
                    .add(mapped);
        }
        Map<String, List<SourceClause>> immutable = new LinkedHashMap<>();
        result.forEach((ruleCode, sourceClauseList) -> immutable.put(
                ruleCode,
                List.copyOf(sourceClauseList)
        ));
        return Map.copyOf(immutable);
    }

    private static List<RuleMechanism> sourceMechanisms(JsonNode node) {
        if (!node.isArray() || node.isEmpty()) {
            throw new IllegalArgumentException(
                    "source mechanisms must be a non-empty array"
            );
        }
        EnumSet<RuleMechanism> mechanisms = EnumSet.noneOf(
                RuleMechanism.class
        );
        for (JsonNode value : node) {
            RuleMechanism mechanism = SOURCE_MECHANISMS.get(value.asText());
            if (mechanism == null || !mechanisms.add(mechanism)) {
                throw new IllegalArgumentException(
                        "unknown or duplicate source mechanism: " + value
                );
            }
        }
        return List.copyOf(mechanisms);
    }

    private static SourceExampleRefs sourceExamples(JsonNode clause) {
        JsonNode examples = clause.path("examples");
        requireObject(examples, "source examples");
        return new SourceExampleRefs(
                text(clause, "sourceClauseId"),
                text(examples, "positiveRef"),
                text(examples, "negativeRef"),
                text(examples, "exceptionRef")
        );
    }

    private static ReferenceVersions referenceVersions(JsonNode node) {
        requireObject(node, "referenceVersions");
        return new ReferenceVersions(
                text(node, "editorialLexiconVersion"),
                text(node, "painWordListVersion"),
                text(node, "brandDictionaryVersion"),
                text(node, "emojiPolicyVersion"),
                text(node, "holidayPolicyVersion"),
                text(node, "countryPolicyVersion"),
                text(node, "legalReferenceVersion"),
                text(node, "productCatalogSnapshotId")
        );
    }

    private static PolicyAudit audit(JsonNode node) {
        requireObject(node, "audit");
        return new PolicyAudit(
                text(node, "createdBy"),
                instant(node, "createdAt"),
                text(node, "publishedBy"),
                instant(node, "publishedAt")
        );
    }

    private static void validateCatalogBinding(
            JsonNode source,
            JsonNode policy
    ) {
        if (!SOURCE_CATALOG_RESOURCE.equals(
                text(policy, "sourceCatalogResource")
        )) {
            throw new IllegalArgumentException(
                    "policy must bind the packaged source catalog"
            );
        }
        if (!text(source, "locale").equals(text(policy, "locale"))) {
            throw new IllegalArgumentException("policy/source locale mismatch");
        }
        JsonNode sourceMetadata = source.path("source");
        JsonNode coverage = source.path("coverage");
        requireObject(sourceMetadata, "source metadata");
        requireObject(coverage, "source coverage");
        compare(
                policy,
                "sourceDocumentUrl",
                sourceMetadata,
                "uri"
        );
        compare(policy, "sourceDigest", sourceMetadata, "sha256");
        compare(
                policy,
                "sourceCoverageDigest",
                coverage,
                "coverageDigest"
        );
        if (coverage.path("normalizedRuleRowsCovered").asInt(-1) != 51) {
            throw new IllegalArgumentException(
                    "source catalog must cover exactly 51 normalized rules"
            );
        }
    }

    private static void compare(
            JsonNode left,
            String leftField,
            JsonNode right,
            String rightField
    ) {
        if (!text(left, leftField).equals(text(right, rightField))) {
            throw new IllegalArgumentException(
                    leftField + " does not match source catalog"
            );
        }
    }

    private static InputStream requireResource(
            ClassLoader loader,
            String resource
    ) {
        InputStream stream = loader.getResourceAsStream(resource);
        if (stream == null) {
            throw new IllegalStateException("Missing resource: " + resource);
        }
        return stream;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.asText();
    }

    private static String nullableText(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        if (!node.isTextual() || node.asText().isBlank()) {
            throw new IllegalArgumentException("optional text is invalid");
        }
        return node.asText();
    }

    private static int integer(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isIntegralNumber()) {
            throw new IllegalArgumentException(field + " must be an integer");
        }
        return value.intValue();
    }

    private static boolean bool(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isBoolean()) {
            throw new IllegalArgumentException(field + " must be boolean");
        }
        return value.booleanValue();
    }

    private static Instant instant(JsonNode node, String field) {
        try {
            return Instant.parse(text(node, field));
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(
                    field + " must be an ISO-8601 instant",
                    exception
            );
        }
    }

    private static <E extends Enum<E>> E enumValue(
            Class<E> type,
            String value,
            String field
    ) {
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    field + " has unsupported value " + value,
                    exception
            );
        }
    }

    private static <E extends Enum<E>> List<E> enumList(
            Class<E> type,
            JsonNode values,
            String field
    ) {
        if (!values.isArray()) {
            throw new IllegalArgumentException(field + " must be an array");
        }
        EnumSet<E> result = EnumSet.noneOf(type);
        for (JsonNode value : values) {
            if (!value.isTextual()) {
                throw new IllegalArgumentException(
                        field + " contains a non-text value"
                );
            }
            E parsed = enumValue(type, value.asText(), field);
            if (!result.add(parsed)) {
                throw new IllegalArgumentException(
                        field + " contains duplicate " + value.asText()
                );
            }
        }
        return List.copyOf(result);
    }

    private static void requireObject(JsonNode node, String field) {
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException(field + " must be an object");
        }
    }

    private static String sortedNames(List<? extends Enum<?>> values) {
        return values.stream()
                .map(Enum::name)
                .sorted()
                .reduce((left, right) -> left + "," + right)
                .orElse("");
    }

    private static String sortedStrings(List<String> values) {
        return values.stream()
                .sorted()
                .reduce((left, right) -> left + "," + right)
                .orElse("");
    }

    private static void tuple(StringBuilder target, String... values) {
        for (String value : values) {
            target.append(value.length())
                    .append(':')
                    .append(value)
                    .append('|');
        }
        target.append('\n');
    }

    private record SourceClause(
            String sourceClauseId,
            String ruleCode,
            SourceClauseStatus status,
            List<RuleMechanism> mechanisms,
            String owner,
            SourceExampleRefs examples
    ) {
    }
}
