package com.svedentsov.qa.rag.fast;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FastRagFactAnswerBuilderTest {

    private final FastRagFactAnswerBuilder builder = new FastRagFactAnswerBuilder(null);

    @Test
    void treatsRussianCodeOnlyInstructionAsTokenOutputFormat() {
        assertThat(builder.requestedFactAttributes(
            "Какое точное значение поля Canonical shared token? Ответь только кодом."
        )).containsExactly("token");
    }

    @Test
    void treatsEnglishCodeOnlyInstructionAsTokenOutputFormat() {
        assertThat(builder.requestedFactAttributes(
            "What exact token is configured? Respond with code only."
        )).containsExactly("token");
    }

    @Test
    void keepsTokenAndRollbackCodeAsTwoDistinctRequestedFacts() {
        assertThat(builder.requestedFactAttributes(
            "What token and rollback code are configured?"
        )).containsExactly("rollback_code", "token");
    }

    @Test
    void keepsTokenAndGenericCodeAsTwoDistinctRequestedFacts() {
        assertThat(builder.requestedFactAttributes(
            "Верни токен и код проекта."
        )).containsExactly("code", "token");
    }

    @Test
    void treatsOwnerAsPartOfNamedTokenFieldInsteadOfSecondRequestedFact() {
        assertThat(builder.requestedFactAttributes(
            "Какое точное значение поля Canonical owner token? Ответь только кодом."
        )).containsExactly("token");

        assertThat(builder.requestedFactAttributes(
            "Верни токен владельца."
        )).containsExactly("token");
    }

    @Test
    void stillRequestsOwnerWhenTheQuestionActuallyAsksForOwnerAndToken() {
        assertThat(builder.requestedFactAttributes(
            "Who is the owner and what token is configured?"
        )).containsExactly("owner", "token");
    }

    @Test
    void doesNotTreatBusinessQuantityLimitAsApiRateLimit() {
        assertThat(builder.requestedFactAttributes(
            "Назови действующий лимит количества товаров, допустимое и отклоняемое значения "
                + "и код текущей редакции."
        )).containsExactly("code");
    }
}
