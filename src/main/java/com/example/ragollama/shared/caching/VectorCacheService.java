package com.example.ragollama.shared.caching;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class VectorCacheService {
    @CacheEvict(value = "vector_search_results", allEntries = true)
    public void evictAll() {
        log.info("Декларативная очистка кэша 'vector_search_results' инициирована.");
    }
}
