package com.example.ragollama.rag.postprocessing;

import java.util.concurrent.CompletableFuture;

@FunctionalInterface
public interface RagPostProcessor {
    CompletableFuture<Void> process(RagProcessingContext context);
}
