package com.svedentsov.qa.shared.config;

import com.svedentsov.qa.rag.retrieval.search.DefaultVectorSearchService;
import com.svedentsov.qa.rag.retrieval.search.VectorSearchService;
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
