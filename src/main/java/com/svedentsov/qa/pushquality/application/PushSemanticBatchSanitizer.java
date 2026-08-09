package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Last fail-closed boundary before source-derived content enters a semantic
 * artifact. Sensitive rows are excluded instead of being partially masked.
 */
@Component
public final class PushSemanticBatchSanitizer {

    public static final String VERSION = "push-semantic-sanitizer-v1";

    private static final Set<String> SENSITIVE_SIGNALS = Set.of(
            PushConfirmedPiiRule.CODE,
            PushSecretExposureRule.CODE,
            PushRecipientIdLeakageRule.CODE
    );
    private static final Pattern EMAIL = Pattern.compile(
            "(?iu)[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}.-]+\\.[\\p{L}]{2,}"
    );
    private static final Pattern SECRET = Pattern.compile(
            "(?i)(?:bearer\\s+[a-z0-9._~+/=-]{12,}"
                    + "|(?:api[_-]?key|secret|token)\\s*[:=]\\s*"
                    + "[a-z0-9._~+/=-]{12,})"
    );
    private static final Pattern PHONE = Pattern.compile(
            "(?<!\\p{N})\\+?[1-9]\\d{9,14}(?!\\p{N})"
    );

    public SemanticTaskInput requireSafe(SemanticTaskInput input) {
        for (SemanticContentItem item : items(input)) {
            if (item.deterministicSignals().stream()
                    .anyMatch(SENSITIVE_SIGNALS::contains)
                    || containsSensitiveLiteral(item.title())
                    || containsSensitiveLiteral(item.description())
                    || item.referenceEvidence().stream().anyMatch(
                    evidence -> containsSensitiveLiteral(
                            evidence.factValue()
                    )
            )) {
                throw new SemanticBatchRejectedException(
                        RejectionReason.SENSITIVE_CONTENT
                );
            }
        }
        if (input instanceof ConfigurableEvaluatorTaskInput evaluator
                && evaluator.items().stream().anyMatch(ruleItem ->
                        ruleItem.referenceMaterials().stream()
                                .flatMap(material -> material.entries().stream())
                                .anyMatch(entry ->
                                        containsSensitiveLiteral(entry.term())
                                                || (entry.value() != null
                                                && containsSensitiveLiteral(entry.value()))
                                                || (entry.note() != null
                                                && containsSensitiveLiteral(entry.note()))
                                )
                )) {
            throw new SemanticBatchRejectedException(
                    RejectionReason.SENSITIVE_CONTENT
            );
        }
        return input;
    }

    private static List<SemanticContentItem> items(
            SemanticTaskInput input
    ) {
        return switch (input) {
            case ContentTaskInput content -> content.items();
            case ConfigurableEvaluatorTaskInput evaluator ->
                    evaluator.items().stream()
                            .map(item -> item.content())
                            .distinct()
                            .toList();
            case FindingVerifyTaskInput verification ->
                    List.of(verification.item());
            case RemediationTaskInput remediation ->
                    List.of(remediation.item());
        };
    }

    private static boolean containsSensitiveLiteral(String value) {
        return EMAIL.matcher(value).find()
                || SECRET.matcher(value).find()
                || PHONE.matcher(value).find();
    }

    public enum RejectionReason {
        SENSITIVE_CONTENT
    }

    public static final class SemanticBatchRejectedException
            extends IllegalArgumentException {

        private final RejectionReason reason;

        private SemanticBatchRejectedException(RejectionReason reason) {
            super("semantic batch rejected: " + reason.name());
            this.reason = reason;
        }

        public RejectionReason reason() {
            return reason;
        }
    }
}
