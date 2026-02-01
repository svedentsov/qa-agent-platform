package com.example.ragollama.consciousness;

import com.example.ragollama.monitoring.domain.FeedbackLogRepository;
import com.example.ragollama.rag.postprocessing.RagPostProcessor;
import com.example.ragollama.rag.postprocessing.RagProcessingContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.concurrent.CompletableFuture;

@Component
@Order(10)
@Slf4j
@RequiredArgsConstructor
public class EmotionPostProcessor implements RagPostProcessor {

    private final CoreEmotionStateService emotionStateService;
    private final FeedbackLogRepository feedbackLogRepository;

    @Override
    public CompletableFuture<Void> process(RagProcessingContext context) {
        if (context.documents() == null || context.documents().isEmpty()) {
            emotionStateService.recordEvent(CoreEmotionStateService.EmotionEvent.KNOWLEDGE_GAP).subscribe();
        }

        Mono<Void> feedbackMono = feedbackLogRepository.findByRequestId(context.requestId())
                .flatMap(feedback -> {
                    log.debug("Найден фидбэк для requestId {}: isHelpful={}", context.requestId(), feedback.getIsHelpful());
                    CoreEmotionStateService.EmotionEvent event = feedback.getIsHelpful()
                            ? CoreEmotionStateService.EmotionEvent.POSITIVE_FEEDBACK
                            : CoreEmotionStateService.EmotionEvent.NEGATIVE_FEEDBACK;
                    return emotionStateService.recordEvent(event);
                });

        return feedbackMono.toFuture().thenAccept(v -> {
        });
    }
}
