package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.PushDeterministicRule;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RecipientLeakProbe;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

@Component
public final class PushRecipientIdLeakageRule implements PushDeterministicRule {

    public static final String CODE = "RECIPIENT_ID_EXPOSED";
    public static final String VERSION = "recipient-id-leakage-rule-v1";

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public String version() {
        return VERSION;
    }

    @Override
    public int order() {
        return 300;
    }

    @Override
    public List<RuleFinding> evaluate(RuleContext context) {
        RecipientLeakProbe probe = context.recipientLeakProbe();
        if (probe == null) {
            return List.of();
        }
        List<RuleEvidence> evidence = new ArrayList<>();
        collect(
                probe,
                context.content().title(),
                ContentField.TITLE,
                evidence
        );
        collect(
                probe,
                context.content().description(),
                ContentField.DESCRIPTION,
                evidence
        );
        if (evidence.isEmpty()) {
            return List.of();
        }
        return List.of(new RuleFinding(
                CODE,
                VERSION,
                Severity.CRITICAL,
                true,
                false,
                List.copyOf(evidence),
                "REMOVE_RECIPIENT_IDENTIFIER",
                Map.of("occurrenceCount", evidence.size())
        ));
    }

    private static void collect(
            RecipientLeakProbe probe,
            String content,
            ContentField field,
            List<RuleEvidence> target
    ) {
        for (RecipientLeakProbe.Occurrence occurrence : probe.findIn(content)) {
            String excerpt = substringByCodePoints(
                    content,
                    occurrence.startCodePoint(),
                    occurrence.endCodePoint()
            );
            target.add(new RuleEvidence(
                    field,
                    occurrence.startCodePoint(),
                    occurrence.endCodePoint(),
                    sha256(excerpt)
            ));
        }
    }

    private static String substringByCodePoints(String value, int start, int end) {
        int startOffset = value.offsetByCodePoints(0, start);
        int endOffset = value.offsetByCodePoints(0, end);
        return value.substring(startOffset, endOffset);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not hash recipient leakage evidence", exception);
        }
    }
}
