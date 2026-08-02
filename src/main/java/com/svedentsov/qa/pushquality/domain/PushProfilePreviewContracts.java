package com.svedentsov.qa.pushquality.domain;

import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Public, raw-content-safe contracts for profile example previews. */
public final class PushProfilePreviewContracts {

    public static final String CONTRACT_VERSION =
            "push-profile-preview-v1";
    public static final String CATALOG_VERSION =
            "push-profile-preview-catalog-v1";
    public static final String ANALYSIS_COVERAGE =
            "RULES_AND_PROFILE_SETTINGS";
    public static final String DISCLAIMER =
            "Это пример результата, а не доказательство качества профиля";
    public static final Duration PRIVATE_RETENTION = Duration.ofHours(1);
    public static final int MAX_PRIVATE_TITLE_CHARACTERS = 200;
    public static final int MAX_PRIVATE_DESCRIPTION_CHARACTERS = 1_000;
    public static final int MAX_PRIVATE_PAYLOAD_BYTES = 4_096;

    private PushProfilePreviewContracts() {
    }

    public enum PreviewMode {
        SYNTHETIC,
        PRIVATE
    }

    public enum PreviewSeverity {
        INFO,
        WARNING,
        IMPORTANT
    }

    public enum DifferenceDirection {
        MORE_ATTENTION,
        LESS_ATTENTION,
        NO_CHANGE
    }

    public record PreviewRequest(
            PreviewMode mode,
            String syntheticExampleId,
            String title,
            String description
    ) implements StrictJsonInput {

        public PreviewRequest {
            mode = Objects.requireNonNull(mode, "mode");
            if (mode == PreviewMode.SYNTHETIC) {
                syntheticExampleId = exampleId(syntheticExampleId);
                if (hasText(title) || hasText(description)) {
                    throw new IllegalArgumentException(
                            "Synthetic preview cannot contain private text"
                    );
                }
                title = null;
                description = null;
            } else {
                if (hasText(syntheticExampleId)) {
                    throw new IllegalArgumentException(
                            "Private preview cannot select a synthetic example"
                    );
                }
                syntheticExampleId = null;
                title = privateText(
                        title,
                        "title",
                        MAX_PRIVATE_TITLE_CHARACTERS
                );
                description = privateText(
                        description,
                        "description",
                        MAX_PRIVATE_DESCRIPTION_CHARACTERS
                );
            }
        }

        @Override
        public String toString() {
            return "PreviewRequest[mode=" + mode
                    + ", syntheticExampleId=" + syntheticExampleId
                    + ", content=[PRIVATE_PUSH_CONTENT]]";
        }
    }

    public record PreviewSource(String title, String description) {

        public PreviewSource {
            title = required(title, "title", 500);
            description = required(description, "description", 2_000);
        }

        @Override
        public String toString() {
            return "PreviewSource[REDACTED_PUSH_CONTENT]";
        }
    }

    public record ExpectedFinding(String code, String label) {

        public ExpectedFinding {
            code = PushProfilePreviewContracts.code(code, "code");
            label = required(label, "label", 240);
        }
    }

    public record SyntheticExample(
            String id,
            String name,
            PreviewSource source,
            List<ExpectedFinding> expectedFindings
    ) {

        public SyntheticExample {
            id = exampleId(id);
            name = required(name, "name", 160);
            source = Objects.requireNonNull(source, "source");
            expectedFindings = List.copyOf(Objects.requireNonNull(
                    expectedFindings,
                    "expectedFindings"
            ));
        }
    }

    public record SyntheticPreviewCatalog(
            String contractVersion,
            String catalogVersion,
            UUID draftId,
            long draftRevision,
            List<SyntheticExample> examples,
            String disclaimer
    ) {

        public SyntheticPreviewCatalog {
            contractVersion = required(
                    contractVersion,
                    "contractVersion",
                    80
            );
            catalogVersion = required(
                    catalogVersion,
                    "catalogVersion",
                    80
            );
            Objects.requireNonNull(draftId, "draftId");
            positiveRevision(draftRevision);
            examples = List.copyOf(Objects.requireNonNull(
                    examples,
                    "examples"
            ));
            disclaimer = required(disclaimer, "disclaimer", 240);
        }
    }

    public record PreviewFinding(
            String code,
            String label,
            PreviewSeverity severity,
            String explanation,
            String settingPath,
            String settingLabel
    ) {

        public PreviewFinding {
            code = PushProfilePreviewContracts.code(code, "code");
            label = required(label, "label", 240);
            severity = Objects.requireNonNull(severity, "severity");
            explanation = required(
                    explanation,
                    "explanation",
                    800
            );
            settingPath = required(
                    settingPath,
                    "settingPath",
                    240
            );
            settingLabel = required(
                    settingLabel,
                    "settingLabel",
                    300
            );
        }
    }

    public record SettingEffect(
            String settingPath,
            String label,
            String explanation
    ) {

        public SettingEffect {
            settingPath = required(
                    settingPath,
                    "settingPath",
                    240
            );
            label = required(label, "label", 300);
            explanation = required(
                    explanation,
                    "explanation",
                    800
            );
        }
    }

    public record PreviewDifference(
            DifferenceDirection direction,
            int scoreDelta,
            int findingCountDelta,
            String summary
    ) {

        public PreviewDifference {
            direction = Objects.requireNonNull(direction, "direction");
            if (scoreDelta < -100 || scoreDelta > 100) {
                throw new IllegalArgumentException(
                        "Preview score delta is invalid"
                );
            }
            if (findingCountDelta < -100 || findingCountDelta > 100) {
                throw new IllegalArgumentException(
                        "Preview finding delta is invalid"
                );
            }
            summary = required(summary, "summary", 500);
        }
    }

    public record PrivateInputLifecycle(
            boolean encrypted,
            Instant expiresAt,
            Instant deletedAt
    ) {

        public PrivateInputLifecycle {
            if (!encrypted) {
                throw new IllegalArgumentException(
                        "Private preview input must be encrypted"
                );
            }
            Objects.requireNonNull(expiresAt, "expiresAt");
            Objects.requireNonNull(deletedAt, "deletedAt");
            if (deletedAt.isAfter(expiresAt)) {
                throw new IllegalArgumentException(
                        "Private preview input was retained beyond expiry"
                );
            }
        }
    }

    public record ProfilePreview(
            String contractVersion,
            UUID id,
            PreviewMode mode,
            String catalogVersion,
            String syntheticExampleId,
            UUID draftId,
            long draftRevision,
            PreviewSource source,
            List<ExpectedFinding> expectedFindings,
            int score,
            boolean needsAttention,
            String resultLabel,
            List<PreviewFinding> findings,
            List<SettingEffect> settingEffects,
            PreviewDifference differenceFromBase,
            String analysisCoverage,
            boolean aiPromptExecution,
            PrivateInputLifecycle privateInput,
            String disclaimer,
            Instant evaluatedAt
    ) {

        public ProfilePreview {
            contractVersion = required(
                    contractVersion,
                    "contractVersion",
                    80
            );
            Objects.requireNonNull(id, "id");
            mode = Objects.requireNonNull(mode, "mode");
            catalogVersion = required(
                    catalogVersion,
                    "catalogVersion",
                    80
            );
            Objects.requireNonNull(draftId, "draftId");
            positiveRevision(draftRevision);
            expectedFindings = List.copyOf(Objects.requireNonNull(
                    expectedFindings,
                    "expectedFindings"
            ));
            if (score < 0 || score > 100) {
                throw new IllegalArgumentException(
                        "Preview score must be within [0, 100]"
                );
            }
            resultLabel = required(resultLabel, "resultLabel", 240);
            findings = List.copyOf(Objects.requireNonNull(
                    findings,
                    "findings"
            ));
            settingEffects = List.copyOf(Objects.requireNonNull(
                    settingEffects,
                    "settingEffects"
            ));
            differenceFromBase = Objects.requireNonNull(
                    differenceFromBase,
                    "differenceFromBase"
            );
            analysisCoverage = required(
                    analysisCoverage,
                    "analysisCoverage",
                    120
            );
            disclaimer = required(disclaimer, "disclaimer", 240);
            evaluatedAt = Objects.requireNonNull(
                    evaluatedAt,
                    "evaluatedAt"
            );
            if (mode == PreviewMode.SYNTHETIC) {
                syntheticExampleId = exampleId(syntheticExampleId);
                source = Objects.requireNonNull(source, "source");
                if (privateInput != null) {
                    throw new IllegalArgumentException(
                            "Synthetic preview cannot expose private lifecycle"
                    );
                }
            } else {
                if (syntheticExampleId != null || source != null
                        || !expectedFindings.isEmpty()) {
                    throw new IllegalArgumentException(
                            "Private preview response must not echo source data"
                    );
                }
                privateInput = Objects.requireNonNull(
                        privateInput,
                        "privateInput"
                );
            }
        }
    }

    private static String privateText(
            String value,
            String name,
            int maximumCodePoints
    ) {
        String normalized = Normalizer.normalize(
                value == null ? "" : value,
                Normalizer.Form.NFC
        ).trim();
        int codePoints = normalized.codePointCount(0, normalized.length());
        if (codePoints < 1 || codePoints > maximumCodePoints) {
            throw new IllegalArgumentException(
                    name + " length is outside the allowed preview range"
            );
        }
        return normalized;
    }

    private static String exampleId(String value) {
        if (value == null || !value.matches("[a-z][a-z0-9-]{2,79}")) {
            throw new IllegalArgumentException(
                    "Synthetic preview example id is invalid"
            );
        }
        return value;
    }

    private static String code(String value, String name) {
        if (value == null || !value.matches("[A-Z][A-Z0-9_]{1,95}")) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return value;
    }

    private static String required(
            String value,
            String name,
            int maximumLength
    ) {
        if (value == null || value.isBlank()
                || value.trim().length() > maximumLength) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return value.trim();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static void positiveRevision(long revision) {
        if (revision < 1) {
            throw new IllegalArgumentException(
                    "Preview draft revision must be positive"
            );
        }
    }
}
