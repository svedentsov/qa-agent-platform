package com.svedentsov.qa.consciousness;

import com.svedentsov.qa.monitoring.domain.FeedbackLogRepository;
import com.svedentsov.qa.rag.postprocessing.RagPostProcessor;
import com.svedentsov.qa.rag.postprocessing.RagProcessingContext;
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
        Mono<Void> knowledgeGap = context.documents() == null || context.documents().isEmpty()
                ? emotionStateService.recordEvent(CoreEmotionStateService.EmotionEvent.KNOWLEDGE_GAP)
                : Mono.empty();

        Mono<Void> feedbackMono = feedbackLogRepository.findByRequestId(context.requestId())
                .flatMap(feedback -> {
                    log.debug("Найден фидбэк для requestId {}: isHelpful={}", context.requestId(), feedback.getIsHelpful());
                    CoreEmotionStateService.EmotionEvent event = feedback.getIsHelpful()
                            ? CoreEmotionStateService.EmotionEvent.POSITIVE_FEEDBACK
                            : CoreEmotionStateService.EmotionEvent.NEGATIVE_FEEDBACK;
                    return emotionStateService.recordEvent(event);
                });

        return knowledgeGap.then(feedbackMono).toFuture();
    }
}
