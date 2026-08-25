package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticDeterministicSignalEnricherTest {

    @Test
    void addsUnresolvedDemonstrativeWithoutChangingExistingSignals() {
        assertThat(PushSemanticDeterministicSignalEnricher.enrich(
                List.of("SAFE_EXISTING_SIGNAL"),
                "Сделайте это сейчас · пример 3",
                "Перейдите в приложение для продолжения."
        )).containsExactly(
                "SAFE_EXISTING_SIGNAL",
                PushSemanticDeterministicSignalEnricher
                        .UNRESOLVED_DEMONSTRATIVE
        );
    }

    @Test
    void addsExplicitTemporalContradictionOnlyForOpposingFields() {
        assertThat(PushSemanticDeterministicSignalEnricher.enrich(
                List.of(),
                "Мероприятие уже началось · пример 4",
                "Мероприятие начнётся завтра."
        )).containsExactly(
                PushSemanticDeterministicSignalEnricher
                        .EXPLICIT_TEMPORAL_CONTRADICTION
        );
        assertThat(PushSemanticDeterministicSignalEnricher.enrich(
                List.of(),
                "Подборка готова",
                "Подборка готова: в ней собраны новые материалы."
        )).isEmpty();
    }

    @Test
    void appliesRussianLexicalSignalsWithoutLaunchLocale() {
        assertThat(PushSemanticDeterministicSignalEnricher.enrich(
                List.of(),
                "Сделайте это сейчас",
                "Перейдите в приложение для продолжения."
        )).containsExactly(
                PushSemanticDeterministicSignalEnricher
                        .UNRESOLVED_DEMONSTRATIVE
        );
    }

    @Test
    void suppliesExactBoundedEvidenceForRecognizedSignals() {
        assertThat(PushSemanticDeterministicSignalEnricher.evidenceHints(
                List.of(
                        PushSemanticDeterministicSignalEnricher
                                .UNRESOLVED_DEMONSTRATIVE,
                        PushSemanticDeterministicSignalEnricher
                                .EXPLICIT_TEMPORAL_CONTRADICTION
                ),
                "Мероприятие уже началось",
                "Сделайте это: мероприятие начнётся завтра."
        )).containsExactly(
                new PushSemanticDeterministicSignalEnricher
                        .DeterministicEvidenceHint(
                        PushSemanticDeterministicSignalEnricher
                                .UNRESOLVED_DEMONSTRATIVE,
                        com.svedentsov.qa.pushquality.domain
                                .PushSemanticOutputContracts
                                .SemanticContentField.DESCRIPTION,
                        0,
                        12,
                        "Сделайте это"
                ),
                new PushSemanticDeterministicSignalEnricher
                        .DeterministicEvidenceHint(
                        PushSemanticDeterministicSignalEnricher
                                .EXPLICIT_TEMPORAL_CONTRADICTION,
                        com.svedentsov.qa.pushquality.domain
                                .PushSemanticOutputContracts
                                .SemanticContentField.DESCRIPTION,
                        26,
                        41,
                        "начнётся завтра"
                )
        );
    }
}
