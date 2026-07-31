package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds exact evidence for the machine-verifiable subset of claim taxonomy.
 *
 * <p>The scanner supplies bounded grounding hints only. It cannot create a
 * model candidate, finding, severity, verdict or remediation.</p>
 */
public final class PushSemanticDeterministicClaimEvidenceScanner {

    public static final String VERSION =
            "push-semantic-deterministic-claim-evidence-v1";

    private static final int MAX_HINTS = 16;
    private static final Pattern DISCOUNT = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])скидк\\p{L}*\\s+"
                    + "(?<literal>\\d{1,2}\\s*%)"
                    + "(?![\\p{L}\\p{N}%])"
    );
    private static final Pattern NEGATED_PREFIX = Pattern.compile(
            "(?iu)(?<!\\p{L})(?:не|без)[\\s\\p{Z}]+$"
    );
    private static final Pattern FREE_DELIVERY = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}])(?:бесплатная\\s+доставка"
                    + "|доставка\\s+бесплатно"
                    + "|доставка\\s+за\\s+0\\s*₽"
                    + "|доставка\\s+без\\s+оплаты"
                    + "|нулевая\\s+стоимость\\s+доставки"
                    + "|бесплатно\\s+доставим"
                    + "|за\\s+доставку\\s+[—-]\\s+0\\s*₽"
                    + "|доставка\\s+с\\s+нулевой\\s+стоимостью)"
                    + "(?![\\p{L}\\p{N}])"
    );

    private PushSemanticDeterministicClaimEvidenceScanner() {
    }

    public static List<ClaimEvidenceHint> scan(
            SemanticContentItem item
    ) {
        SemanticContentItem required = Objects.requireNonNull(
                item,
                "item"
        );
        if (!"ru-RU".equalsIgnoreCase(required.locale())) {
            return List.of();
        }
        List<ClaimEvidenceHint> hints = new ArrayList<>();
        scanField(
                hints,
                SemanticContentField.TITLE,
                required.title()
        );
        scanField(
                hints,
                SemanticContentField.DESCRIPTION,
                required.description()
        );
        if (hints.size() > MAX_HINTS) {
            return List.of();
        }
        return List.copyOf(hints);
    }

    private static void scanField(
            List<ClaimEvidenceHint> target,
            SemanticContentField field,
            String source
    ) {
        String normalized = Normalizer.normalize(
                Objects.requireNonNull(source, "source"),
                Normalizer.Form.NFC
        );
        appendMatches(
                target,
                field,
                normalized,
                DISCOUNT,
                ClaimType.DISCOUNT,
                true
        );
        appendMatches(
                target,
                field,
                normalized,
                FREE_DELIVERY,
                ClaimType.FREE_DELIVERY,
                false
        );
    }

    private static void appendMatches(
            List<ClaimEvidenceHint> target,
            SemanticContentField field,
            String source,
            Pattern pattern,
            ClaimType claimType,
            boolean hasLiteral
    ) {
        Matcher matcher = pattern.matcher(source);
        while (matcher.find() && target.size() <= MAX_HINTS) {
            if (NEGATED_PREFIX.matcher(
                    source.substring(0, matcher.start())
            ).find()) {
                continue;
            }
            target.add(new ClaimEvidenceHint(
                    claimType,
                    new EvidenceSpan(
                            field,
                            source.codePointCount(0, matcher.start()),
                            source.codePointCount(0, matcher.end()),
                            matcher.group()
                    ),
                    hasLiteral ? matcher.group("literal") : null
            ));
        }
    }

    public record ClaimEvidenceHint(
            ClaimType claimType,
            EvidenceSpan evidence,
            String normalizedLiteral
    ) {

        public ClaimEvidenceHint {
            claimType = Objects.requireNonNull(claimType, "claimType");
            evidence = Objects.requireNonNull(evidence, "evidence");
            if (claimType == ClaimType.DISCOUNT
                    && (normalizedLiteral == null
                    || normalizedLiteral.isBlank())) {
                throw new IllegalArgumentException(
                        "discount evidence hint requires a literal"
                );
            }
            if (claimType == ClaimType.FREE_DELIVERY
                    && normalizedLiteral != null) {
                throw new IllegalArgumentException(
                        "free delivery hint cannot carry a literal"
                );
            }
        }

        @Override
        public String toString() {
            return "ClaimEvidenceHint[claimType=" + claimType
                    + ", field=" + evidence.field()
                    + ", startCodePoint=" + evidence.startCodePoint()
                    + ", endCodePoint=" + evidence.endCodePoint()
                    + ", privateExcerpt=[REDACTED]]";
        }
    }
}
