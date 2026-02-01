package com.example.ragollama.shared.config;

import com.example.ragollama.rag.retrieval.search.DefaultVectorSearchService;
import com.example.ragollama.rag.retrieval.search.VectorSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
@RequiredArgsConstructor
public class VectorSearchConfig {

    private final DefaultVectorSearchService defaultVectorSearchService;

    @Bean
    @Primary
    public VectorSearchService vectorSearchService() {
        return defaultVectorSearchService;
    }
}
