package com.example.ragollama.indexing;

import com.example.ragollama.indexing.model.KnowledgeSourceVersion;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface KnowledgeVersionRepository extends ReactiveCrudRepository<KnowledgeSourceVersion, Integer> {
}
