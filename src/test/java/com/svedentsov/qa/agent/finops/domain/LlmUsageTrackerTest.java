package com.svedentsov.qa.agent.finops.domain;

import com.svedentsov.qa.agent.finops.model.LlmUsageLog;
import com.svedentsov.qa.shared.llm.model.LlmResponse;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.metadata.Usage;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LlmUsageTrackerTest {

    @Mock
    private LlmUsageLogRepository usageLogRepository;

    @Mock
    private Usage usage;

    @Test
    void tracksUsageForActorFromReactorContext() {
        LlmUsageTracker tracker = new LlmUsageTracker(
                usageLogRepository,
                new SecurityContextAccessor("")
        );
        when(usage.getPromptTokens()).thenReturn(11);
        when(usage.getCompletionTokens()).thenReturn(7);
        when(usage.getTotalTokens()).thenReturn(18);
        when(usageLogRepository.save(any(LlmUsageLog.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        RequestIdentity identity = new RequestIdentity(
                "svedentsov@gmail.com",
                "user-1",
                List.of(),
                List.of()
        );

        StepVerifier.create(tracker.trackUsage("gpt-oss:20b", new LlmResponse(null, usage, null))
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .verifyComplete();

        ArgumentCaptor<LlmUsageLog> captor = ArgumentCaptor.forClass(LlmUsageLog.class);
        org.mockito.Mockito.verify(usageLogRepository).save(captor.capture());
        assertThat(captor.getValue().getUsername()).isEqualTo("svedentsov@gmail.com");
        assertThat(captor.getValue().getTotalTokens()).isEqualTo(18);
    }

    @Test
    void tracksUsageForSystemActorWhenContextIsMissing() {
        LlmUsageTracker tracker = new LlmUsageTracker(
                usageLogRepository,
                new SecurityContextAccessor("")
        );
        when(usage.getPromptTokens()).thenReturn(5);
        when(usage.getCompletionTokens()).thenReturn(3);
        when(usage.getTotalTokens()).thenReturn(8);
        when(usageLogRepository.save(any(LlmUsageLog.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(tracker.trackUsage("gpt-oss:20b", new LlmResponse(null, usage, null)))
                .verifyComplete();

        ArgumentCaptor<LlmUsageLog> captor = ArgumentCaptor.forClass(LlmUsageLog.class);
        org.mockito.Mockito.verify(usageLogRepository).save(captor.capture());
        assertThat(captor.getValue().getUsername()).isEqualTo("system");
        assertThat(captor.getValue().getTotalTokens()).isEqualTo(8);
    }
}
