package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.QaAgent;
import com.svedentsov.qa.pushquality.application.PushLanguageSignalPort;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.ExpectedScript;
import com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.LanguageSignalRequest;
import com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.ObservedScript;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Component;

import static com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.LanguageRelation.INSUFFICIENT_TEXT;
import static com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.LanguageRelation.MATCH;
import static com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.LanguageRelation.MIXED_SCRIPT;
import static com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.LanguageRelation.POSSIBLE_MISMATCH;
import static com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.LanguageRelation.UNSUPPORTED_LOCALE;
import static com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.ObservedScript.MIXED_CYRILLIC_LATIN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UnicodeScriptPushLanguageSignalAdapterTest {

    private final PushLanguageSignalPort analyzer =
            new UnicodeScriptPushLanguageSignalAdapter();

    @Test
    void emitsBoundedRussianScriptSignalWithoutSourceContent() {
        var result = analyzer.analyze(request(
                "ru-ru",
                "Скидка сегодня",
                "Откройте приложение"
        ));

        assertThat(result.signalVersion()).isEqualTo("language-signal-v1");
        assertThat(result.semanticTaskType())
                .isEqualTo("LANGUAGE_RELATION_EVALUATE");
        assertThat(result.expectedLocale()).isEqualTo("ru-RU");
        assertThat(result.expectedScript()).isEqualTo(ExpectedScript.CYRILLIC);
        assertThat(result.aggregate().observedScript())
                .isEqualTo(ObservedScript.CYRILLIC);
        assertThat(result.aggregate().relation()).isEqualTo(MATCH);
        assertThat(result.fields())
                .extracting(signal -> signal.relation())
                .containsExactly(MATCH, MATCH);
        assertThat(result.toString())
                .doesNotContain("Скидка", "Откройте");
    }

    @Test
    void keepsMismatchAdvisoryAndDoesNotInventLanguageIdentity() {
        var result = analyzer.analyze(request(
                "ru",
                "Summer sale",
                "Open the application"
        ));

        assertThat(result.aggregate().relation())
                .isEqualTo(POSSIBLE_MISMATCH);
        assertThat(result.getClass().getRecordComponents())
                .extracting(component -> component.getName())
                .doesNotContain(
                        "finding",
                        "severity",
                        "score",
                        "verdict",
                        "remediation",
                        "confidence",
                        "detectedLanguage"
                );
    }

    @Test
    void catchesSingleCrossScriptConfusableInsideToken() {
        var result = analyzer.analyze(request(
                "ru",
                "Скидкa сегодня",
                "Откройте приложение"
        ));

        assertThat(result.fields().get(0).observedScript())
                .isEqualTo(MIXED_CYRILLIC_LATIN);
        assertThat(result.fields().get(0).relation())
                .isEqualTo(MIXED_SCRIPT);
        assertThat(result.fields().get(0).mixedScriptTokenCount())
                .isEqualTo(1);
        assertThat(result.aggregate().relation()).isEqualTo(MIXED_SCRIPT);
    }

    @Test
    void treatsEmojiDigitsAndVeryShortCopyAsInsufficient() {
        var result = analyzer.analyze(request("ru", "Да 🎉 20%", ""));

        assertThat(result.aggregate().relation())
                .isEqualTo(INSUFFICIENT_TEXT);
        assertThat(result.aggregate().letterCount()).isEqualTo(2);
        assertThat(result.aggregate().otherLetterCount()).isZero();
    }

    @Test
    void marksUnsupportedLocaleWithoutPretendingToUnderstandItsLanguage() {
        var result = analyzer.analyze(request(
                "de-DE",
                "Angebot heute",
                "App öffnen"
        ));

        assertThat(result.aggregate().relation())
                .isEqualTo(UNSUPPORTED_LOCALE);
        assertThat(result.fields())
                .allSatisfy(signal -> assertThat(signal.relation())
                        .isEqualTo(UNSUPPORTED_LOCALE));
    }

    @Test
    void normalizesUnicodeAndRejectsUnboundedOrMalformedInput() {
        var normalized = analyzer.analyze(request(
                "ru",
                "е\u0308лка",
                "предложение"
        ));
        assertThat(normalized.fields().get(0).observedScript())
                .isEqualTo(ObservedScript.CYRILLIC);

        assertThatThrownBy(() -> request(
                "not_a_locale",
                "текст",
                "описание"
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> request(
                "ru",
                "a".repeat(32_769),
                ""
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void isAPlainSpringAlgorithmPortAndNotAPlatformAgent() {
        Class<?> type = UnicodeScriptPushLanguageSignalAdapter.class;

        assertThat(PushLanguageSignalPort.class.isAssignableFrom(type)).isTrue();
        assertThat(QaAgent.class.isAssignableFrom(type)).isFalse();
        assertThat(type.isAnnotationPresent(AgentMetadata.class)).isFalse();
        assertThat(type.isAnnotationPresent(Component.class)).isTrue();
    }

    private static LanguageSignalRequest request(
            String locale,
            String title,
            String description
    ) {
        return new LanguageSignalRequest(
                locale,
                new NormalizedContent(title, description)
        );
    }
}
