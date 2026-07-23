package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SourceContinuationPolicyTest {

    private final SourceContinuationPolicy policy = new SourceContinuationPolicy();

    @Test
    void inheritsTopicalPronounAndExplicitSourceFollowUps() {
        assertThat(policy.shouldInherit(
                "Какой из них является canonical safe token?",
                AssistantInteractionMode.AGENT
        )).isTrue();
        assertThat(policy.shouldInherit(
                "Верни точную формулировку из этой страницы",
                AssistantInteractionMode.AGENT
        )).isTrue();
        assertThat(policy.shouldInherit(
                "Покажи содержимое policy.txt",
                AssistantInteractionMode.AGENT
        )).isTrue();
    }

    @Test
    void independentOrChatTurnBreaksImplicitContinuation() {
        assertThat(policy.shouldInherit(
                "Составь список рисков релиза",
                AssistantInteractionMode.AGENT
        )).isFalse();
        assertThat(policy.shouldInherit(
                "Какой canonical token?",
                AssistantInteractionMode.CHAT
        )).isFalse();
        assertThat(policy.shouldInherit(
                "Повтори token без источника",
                AssistantInteractionMode.AGENT
        )).isFalse();
    }
}
