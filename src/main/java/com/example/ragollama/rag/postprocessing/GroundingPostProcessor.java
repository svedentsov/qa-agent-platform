package com.example.ragollama.rag.postprocessing;

import com.example.ragollama.monitoring.GroundingService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Component
@Order(30)
@RequiredArgsConstructor
public class GroundingPostProcessor implements RagPostProcessor {

    private final GroundingService groundingService;

    @Override
    public CompletableFuture<Void> process(RagProcessingContext context) {
        groundingService.verify(context.prompt().getContents(), context.response().answer());
        return CompletableFuture.completedFuture(null);
    }
}
