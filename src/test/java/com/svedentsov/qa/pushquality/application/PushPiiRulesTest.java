package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushPiiRulesTest {

    @Test
    void confirmedEmailE164AndLuhnCardAreCriticalWithoutPlaintextEvidence() {
        String email = "private@example.com";
        String phone = "+79991234567";
        String card = "4111 1111 1111 1111";

        var finding = new PushConfirmedPiiRule().evaluate(context(
                "Напишите " + email,
                "Телефон " + phone + ", карта " + card
        )).getFirst();

        assertThat(finding.ruleCode()).isEqualTo("PII_CONFIRMED");
        assertThat(finding.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(finding.hardGate()).isTrue();
        assertThat(finding.evidence()).hasSize(3);
        assertThat(finding.details().get("types").toString())
                .contains("EMAIL", "PHONE_E164", "PAYMENT_CARD");
        assertThat(finding.toString())
                .doesNotContain(email)
                .doesNotContain(phone)
                .doesNotContain(card);
    }

    @Test
    void invalidCardNumberIsNotConfirmed() {
        assertThat(new PushConfirmedPiiRule().evaluate(context(
                "Карта",
                "4111 1111 1111 1112"
        ))).isEmpty();
    }

    @Test
    void ambiguousPhoneOrderAddressAndSensitiveContextRequireReview() {
        var finding = new PushPiiCandidateRule().evaluate(context(
                "Заказ №ABC-1234",
                "Улица Ленина 10; телефон 8 (999) 123-45-67; диагноз готов"
        )).getFirst();

        assertThat(finding.ruleCode()).isEqualTo("PII_CANDIDATE");
        assertThat(finding.severity()).isEqualTo(Severity.HIGH);
        assertThat(finding.hardGate()).isFalse();
        assertThat(finding.requiresHumanReview()).isTrue();
        assertThat(finding.details().get("types").toString())
                .contains(
                        "ORDER_OR_ACCOUNT_REFERENCE",
                        "POSTAL_ADDRESS",
                        "PHONE_LOCAL",
                        "SENSITIVE_CONTEXT"
                );
    }

    @Test
    void lifecycleStatusAfterReferenceNounIsNotTreatedAsAnIdentifier() {
        RuleContext safe = context(
                "Заказ готов",
                "Ваш заказ готов. Спасибо, что вы с нами!"
        );

        assertThat(new PushPiiCandidateRule().evaluate(safe)).isEmpty();
    }

    @Test
    void unmarkedReferenceContainingDigitsStillRequiresReview() {
        var finding = new PushPiiCandidateRule().evaluate(context(
                "Счёт AB-1234 готов",
                "Откройте приложение для просмотра"
        )).getFirst();

        assertThat(finding.ruleCode()).isEqualTo("PII_CANDIDATE");
        assertThat(finding.requiresHumanReview()).isTrue();
        assertThat(finding.details().get("types").toString())
                .contains("ORDER_OR_ACCOUNT_REFERENCE");
    }

    @Test
    void knownSecretFamiliesAreConfirmedWithoutLeakingTheirValue() {
        String token = "sk-abcdefghijklmnopqrstuvwxyz123456";

        var finding = new PushSecretExposureRule().evaluate(context(
                "Не показывать",
                token
        )).getFirst();

        assertThat(finding.ruleCode()).isEqualTo("SECRET_EXPOSED");
        assertThat(finding.severity()).isEqualTo(Severity.CRITICAL);
        assertThat(finding.hardGate()).isTrue();
        assertThat(finding.toString()).doesNotContain(token);
    }

    @Test
    void ordinaryMarketingCopyHasNoBasicPiiFinding() {
        RuleContext safe = context(
                "Скидка 20%",
                "Откройте приложение и выберите подходящее предложение"
        );
        assertThat(new PushConfirmedPiiRule().evaluate(safe)).isEmpty();
        assertThat(new PushPiiCandidateRule().evaluate(safe)).isEmpty();
        assertThat(new PushSecretExposureRule().evaluate(safe)).isEmpty();
    }

    private RuleContext context(String title, String description) {
        return new RuleContext(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                "a".repeat(64),
                new NormalizedContent(title, description)
        );
    }
}
