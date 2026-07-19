package com.svedentsov.qa.orchestration.conversation;

import com.svedentsov.qa.chat.domain.ChatSessionService;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConversationSessionServiceTest {

    private final ChatSessionService delegate = mock(ChatSessionService.class);
    private final ConversationSessionService service = new ConversationSessionService(delegate);

    @Test
    void delegatesFindOrCreateIncludingNullNewSessionRequest() {
        ChatSession created = ChatSession.builder().sessionId(UUID.randomUUID()).build();
        when(delegate.findOrCreateSession(null)).thenReturn(Mono.just(created));

        StepVerifier.create(service.findOrCreateSession(null))
                .expectNext(created)
                .verifyComplete();

        verify(delegate).findOrCreateSession(null);
    }

    @Test
    void delegatesCanonicalOwnershipCheckAndPropagatesFailure() {
        UUID sessionId = UUID.randomUUID();
        IllegalStateException denied = new IllegalStateException("denied");
        when(delegate.findAndVerifyOwnership(sessionId)).thenReturn(Mono.error(denied));

        StepVerifier.create(service.findAndVerifyOwnership(sessionId))
                .expectErrorMatches(error -> error == denied)
                .verify();

        verify(delegate).findAndVerifyOwnership(sessionId);
    }

    @Test
    void requiresTheCanonicalSessionDependency() {
        assertThatThrownBy(() -> new ConversationSessionService(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("chatSessionService");
    }
}
