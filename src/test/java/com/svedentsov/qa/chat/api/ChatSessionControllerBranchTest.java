package com.svedentsov.qa.chat.api;

import com.svedentsov.qa.chat.api.dto.ChatSessionDto;
import com.svedentsov.qa.chat.domain.ChatSessionService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatSessionControllerBranchTest {

    @Test
    void selectedAssistantReturnsServerPersistedActiveBranchIdentity() {
        ChatSessionService service = mock(ChatSessionService.class);
        ChatSessionController controller = new ChatSessionController(service);
        UUID sessionId = UUID.randomUUID();
        UUID parentId = UUID.randomUUID();
        UUID assistantId = UUID.randomUUID();
        UUID activeBranchId = UUID.randomUUID();
        when(service.setActiveBranch(sessionId, parentId, assistantId))
                .thenReturn(Mono.just(activeBranchId));

        StepVerifier.create(controller.setActiveBranch(
                        sessionId,
                        new ChatSessionDto.UpdateActiveBranchRequest(parentId, assistantId)
                ))
                .assertNext(response -> {
                    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
                    assertThat(response.getBody()).isEqualTo(
                            new ChatSessionDto.ActiveBranchResponse(activeBranchId)
                    );
                })
                .verifyComplete();

        verify(service).setActiveBranch(sessionId, parentId, assistantId);
    }
}
