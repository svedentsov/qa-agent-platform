package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Strict identities and admission receipts for semantic-result caching.
 *
 * <p>The component registry is deliberately exhaustive. It prevents callers
 * from silently constructing a weak key from an arbitrary subset of runtime
 * settings. Source text, recipient identity, manual state and verdicts are not
 * valid fingerprint components.</p>
 */
public final class PushSemanticCacheContracts {

    public static final String FINGERPRINT_VERSION =
            "push-semantic-evaluation-fingerprint-v2";
    public static final String OUTPUT_FINGERPRINT_VERSION =
            "push-semantic-output-fingerprint-v1";

    private PushSemanticCacheContracts() {
    }

    public enum FingerprintValueKind {
        LOCALE,
        CODE,
        VERSION,
        SHA256,
        UNSIGNED_INTEGER,
        SIGNED_INTEGER,
        DECIMAL,
        BOOLEAN
    }

    /**
     * Every value that can change semantic execution or validation behavior.
     */
    public enum FingerprintComponent {
        LOCALE(FingerprintValueKind.LOCALE),
        CAMPAIGN_TYPE(FingerprintValueKind.CODE),
        PLATFORM(FingerprintValueKind.CODE),
        PROVIDER(FingerprintValueKind.CODE),
        PLATFORM_PROFILE_VERSION(FingerprintValueKind.VERSION),
        PROVIDER_PROFILE_VERSION(FingerprintValueKind.VERSION),
        CAMPAIGN_CONTEXT_FINGERPRINT(FingerprintValueKind.SHA256),
        TASK_INPUT_FINGERPRINT(FingerprintValueKind.SHA256),
        CONFIG_FINGERPRINT(FingerprintValueKind.SHA256),
        EVALUATION_PROFILE_VERSION(FingerprintValueKind.VERSION),
        DETERMINISTIC_RULE_SET_VERSION(FingerprintValueKind.VERSION),
        PROMPT_VERSION(FingerprintValueKind.VERSION),
        PROMPT_DIGEST(FingerprintValueKind.SHA256),
        RUBRIC_VERSION(FingerprintValueKind.VERSION),
        RUBRIC_DIGEST(FingerprintValueKind.SHA256),
        OUTPUT_SCHEMA_VERSION(FingerprintValueKind.VERSION),
        OUTPUT_SCHEMA_DIGEST(FingerprintValueKind.SHA256),
        TAXONOMY_VERSION(FingerprintValueKind.VERSION),
        TAXONOMY_DIGEST(FingerprintValueKind.SHA256),
        MODEL_PROVIDER(FingerprintValueKind.CODE),
        MODEL_VERSION(FingerprintValueKind.VERSION),
        MODEL_CAPABILITY_PROFILE_VERSION(FingerprintValueKind.VERSION),
        INFERENCE_RUNTIME(FingerprintValueKind.CODE),
        RUNTIME_VERSION(FingerprintValueKind.VERSION),
        RUNTIME_CONTAINER_IMAGE_DIGEST(FingerprintValueKind.SHA256),
        RUNTIME_PARALLELISM(FingerprintValueKind.UNSIGNED_INTEGER),
        MODEL_MANIFEST_DIGEST(FingerprintValueKind.SHA256),
        MODEL_WEIGHTS_DIGEST(FingerprintValueKind.SHA256),
        MODEL_CONFIG_DIGEST(FingerprintValueKind.SHA256),
        CHAT_TEMPLATE_DIGEST(FingerprintValueKind.SHA256),
        PARAMETERS_DIGEST(FingerprintValueKind.SHA256),
        QUANTIZATION(FingerprintValueKind.CODE),
        CHAT_TEMPLATE_VERSION(FingerprintValueKind.VERSION),
        REASONING_TEMPLATE_VERSION(FingerprintValueKind.VERSION),
        TEMPLATE_RENDERER_VERSION(FingerprintValueKind.VERSION),
        STRUCTURED_OUTPUT_MODE(FingerprintValueKind.CODE),
        SAMPLER_VERSION(FingerprintValueKind.VERSION),
        SEED(FingerprintValueKind.SIGNED_INTEGER),
        SEED_CONTROLLABLE(FingerprintValueKind.BOOLEAN),
        TEMPERATURE(FingerprintValueKind.DECIMAL),
        TOP_P(FingerprintValueKind.DECIMAL),
        TOP_K(FingerprintValueKind.UNSIGNED_INTEGER),
        MIN_P(FingerprintValueKind.DECIMAL),
        REPEAT_PENALTY(FingerprintValueKind.DECIMAL),
        CONTEXT_WINDOW(FingerprintValueKind.UNSIGNED_INTEGER),
        MAX_OUTPUT_TOKENS(FingerprintValueKind.UNSIGNED_INTEGER),
        REASONING_EFFORT(FingerprintValueKind.CODE),
        TOOLS_ENABLED(FingerprintValueKind.BOOLEAN),
        STREAM_ENABLED(FingerprintValueKind.BOOLEAN),
        TIMEOUT_MILLIS(FingerprintValueKind.UNSIGNED_INTEGER),
        MAX_ITEMS_PER_CALL(FingerprintValueKind.UNSIGNED_INTEGER),
        MAX_CANDIDATES_PER_ITEM(FingerprintValueKind.UNSIGNED_INTEGER),
        MAX_VERIFIER_CALLS_PER_ITEM(FingerprintValueKind.UNSIGNED_INTEGER),
        MAX_REMEDIATION_CALLS_PER_ITEM(
                FingerprintValueKind.UNSIGNED_INTEGER
        ),
        MAX_ATTEMPTS(FingerprintValueKind.UNSIGNED_INTEGER),
        ROW_CALL_BUDGET(FingerprintValueKind.UNSIGNED_INTEGER),
        RUN_CALL_BUDGET(FingerprintValueKind.UNSIGNED_INTEGER),
        ROW_TOKEN_BUDGET(FingerprintValueKind.UNSIGNED_INTEGER),
        RUN_TOKEN_BUDGET(FingerprintValueKind.UNSIGNED_INTEGER),
        RUN_WALL_TIME_MILLIS(FingerprintValueKind.UNSIGNED_INTEGER),
        QUEUE_CONCURRENCY(FingerprintValueKind.UNSIGNED_INTEGER),
        QUEUE_HIGH_WATERMARK(FingerprintValueKind.UNSIGNED_INTEGER),
        QUEUE_LOW_WATERMARK(FingerprintValueKind.UNSIGNED_INTEGER),
        BACKPRESSURE_POLICY_VERSION(FingerprintValueKind.VERSION),
        STAGE_PLANNER_VERSION(FingerprintValueKind.VERSION),
        SCHEMA_VALIDATOR_VERSION(FingerprintValueKind.VERSION),
        OUTPUT_VALIDATOR_VERSION(FingerprintValueKind.VERSION),
        EVIDENCE_VALIDATOR_VERSION(FingerprintValueKind.VERSION),
        REFERENCE_VALIDATOR_VERSION(FingerprintValueKind.VERSION),
        TAXONOMY_VALIDATOR_VERSION(FingerprintValueKind.VERSION),
        REDUCER_VERSION(FingerprintValueKind.VERSION),
        RETRY_POLICY_VERSION(FingerprintValueKind.VERSION),
        CIRCUIT_BREAKER_POLICY_VERSION(FingerprintValueKind.VERSION),
        FALLBACK_POLICY_VERSION(FingerprintValueKind.VERSION),
        FAIL_CLOSED_POLICY_VERSION(FingerprintValueKind.VERSION),
        CALIBRATION_PROFILE_VERSION(FingerprintValueKind.VERSION),
        CALIBRATION_THRESHOLD_VERSION(FingerprintValueKind.VERSION),
        REMEDIATION_POLICY_VERSION(FingerprintValueKind.VERSION),
        REMEDIATION_TEMPLATE_VERSION(FingerprintValueKind.VERSION),
        SANITIZER_VERSION(FingerprintValueKind.VERSION),
        REFERENCE_SNAPSHOT_VERSION(FingerprintValueKind.VERSION);

        private final FingerprintValueKind valueKind;

        FingerprintComponent(FingerprintValueKind valueKind) {
            this.valueKind = valueKind;
        }

        public FingerprintValueKind valueKind() {
            return valueKind;
        }

        String normalize(String value) {
            return switch (valueKind) {
                case LOCALE -> canonicalLocale(value);
                case CODE -> canonicalCode(value);
                case VERSION -> canonicalVersion(value);
                case SHA256 -> canonicalHash(value, name());
                case UNSIGNED_INTEGER -> canonicalUnsignedInteger(
                        value,
                        name()
                );
                case SIGNED_INTEGER -> canonicalSignedInteger(value, name());
                case DECIMAL -> canonicalDecimal(value, name());
                case BOOLEAN -> canonicalBoolean(value, name());
            };
        }
    }

    public record FullEvaluationFingerprint(
            UUID projectId,
            String contentHash,
            SemanticTaskType taskType,
            Map<FingerprintComponent, String> components
    ) {

        public FullEvaluationFingerprint {
            projectId = Objects.requireNonNull(projectId, "projectId");
            contentHash = canonicalHash(contentHash, "contentHash");
            taskType = Objects.requireNonNull(taskType, "taskType");
            components = canonicalComponents(components);
        }

        public String digest() {
            MessageDigest digest = sha256();
            update(digest, FINGERPRINT_VERSION);
            update(digest, "PROJECT_NAMESPACE");
            update(digest, projectId.toString());
            update(digest, "CONTENT_HASH");
            update(digest, contentHash);
            update(digest, "SEMANTIC_TASK_TYPE");
            update(digest, taskType.name());
            components.forEach((component, value) -> {
                update(digest, component.name());
                update(digest, value);
            });
            return HexFormat.of().formatHex(digest.digest());
        }

        public String outputSchemaVersion() {
            return components.get(FingerprintComponent.OUTPUT_SCHEMA_VERSION);
        }

        @Override
        public String toString() {
            return "FullEvaluationFingerprint[projectId=" + projectId
                    + ", taskType=" + taskType
                    + ", digest=" + digest()
                    + ", content=[HASH_REDACTED]"
                    + ", components=[VERSIONED_MANIFEST_REDACTED]]";
        }
    }

    public enum SemanticTerminalOutcome {
        COMPLETED,
        NO_FINDINGS,
        ABSTAIN,
        INVALID_OUTPUT,
        RETRYABLE_FAILURE,
        PARTIAL,
        INCOMPLETE,
        BUDGET_EXHAUSTED,
        UNAVAILABLE,
        REJECTED_BY_VALIDATOR,
        FAILED
    }

    private static Map<FingerprintComponent, String> canonicalComponents(
            Map<FingerprintComponent, String> source
    ) {
        if (source == null) {
            throw new IllegalArgumentException(
                    "fingerprint components are required"
            );
        }
        EnumMap<FingerprintComponent, String> canonical =
                new EnumMap<>(FingerprintComponent.class);
        for (FingerprintComponent component : FingerprintComponent.values()) {
            if (!source.containsKey(component)) {
                throw new IllegalArgumentException(
                        "missing fingerprint component " + component
                );
            }
            canonical.put(component, component.normalize(source.get(component)));
        }
        if (source.size() != FingerprintComponent.values().length
                || source.keySet().stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "fingerprint component registry must be exact"
            );
        }
        return Collections.unmodifiableMap(canonical);
    }

    private static String canonicalLocale(String value) {
        String token = requiredToken(value, "locale", 35);
        if (token.contains("_")) {
            throw new IllegalArgumentException(
                    "locale must use a BCP 47 language tag"
            );
        }
        try {
            Locale locale = new Locale.Builder()
                    .setLanguageTag(token)
                    .build();
            String canonical = locale.toLanguageTag();
            if (canonical.equals("und") || locale.getLanguage().isEmpty()) {
                throw new IllegalArgumentException(
                        "locale must use a supported BCP 47 language tag"
                );
            }
            return canonical;
        } catch (java.util.IllformedLocaleException exception) {
            throw new IllegalArgumentException(
                    "locale must use a strict BCP 47 language tag",
                    exception
            );
        }
    }

    private static String canonicalCode(String value) {
        String source = requiredToken(value, "code", 80);
        if (!source.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,79}")) {
            throw new IllegalArgumentException(
                    "fingerprint code is invalid"
            );
        }
        String token = source.toUpperCase(Locale.ROOT);
        if (!token.matches("[A-Z0-9][A-Z0-9_.:-]{0,79}")) {
            throw new IllegalArgumentException(
                    "fingerprint code is invalid"
            );
        }
        return token;
    }

    private static String canonicalVersion(String value) {
        String token = requiredToken(value, "version", 160);
        if (!token.matches("[A-Za-z0-9][A-Za-z0-9._:+/@-]{0,159}")) {
            throw new IllegalArgumentException(
                    "fingerprint version is invalid"
            );
        }
        return token;
    }

    private static String canonicalHash(String value, String field) {
        String token = requiredToken(value, field, 71).toLowerCase(
                Locale.ROOT
        );
        if (token.startsWith("sha256:")) {
            token = token.substring("sha256:".length());
        }
        if (!token.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256 digest"
            );
        }
        return token;
    }

    private static String canonicalUnsignedInteger(
            String value,
            String field
    ) {
        try {
            long parsed = Long.parseLong(requiredToken(value, field, 20));
            if (parsed < 0) {
                throw new IllegalArgumentException(
                        field + " must be unsigned"
                );
            }
            return Long.toString(parsed);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    field + " must be an integer",
                    exception
            );
        }
    }

    private static String canonicalSignedInteger(
            String value,
            String field
    ) {
        try {
            return Long.toString(Long.parseLong(
                    requiredToken(value, field, 20)
            ));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    field + " must be an integer",
                    exception
            );
        }
    }

    private static String canonicalDecimal(String value, String field) {
        try {
            java.math.BigDecimal parsed = new java.math.BigDecimal(
                    requiredToken(value, field, 40)
            ).stripTrailingZeros();
            if (parsed.precision() > 24
                    || Math.abs((long) parsed.scale()) > 18) {
                throw new IllegalArgumentException(
                        field + " exceeds the bounded decimal contract"
                );
            }
            return parsed.signum() == 0 ? "0" : parsed.toPlainString();
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    field + " must be a decimal",
                    exception
            );
        }
    }

    private static String canonicalBoolean(String value, String field) {
        String token = requiredToken(value, field, 5).toLowerCase(
                Locale.ROOT
        );
        if (!token.equals("true") && !token.equals("false")) {
            throw new IllegalArgumentException(
                    field + " must be a boolean"
            );
        }
        return token;
    }

    private static String requiredToken(
            String value,
            String field,
            int maximum
    ) {
        if (value == null
                || value.isBlank()
                || !value.equals(value.trim())
                || value.length() > maximum
                || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(
                    field + " is required and bounded"
            );
        }
        return value;
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(
                ByteBuffer.allocate(Integer.BYTES)
                        .putInt(bytes.length)
                        .array()
        );
        digest.update(bytes);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "SHA-256 is unavailable",
                    exception
            );
        }
    }
}
