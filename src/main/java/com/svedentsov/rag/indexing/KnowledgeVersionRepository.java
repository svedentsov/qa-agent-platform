package com.svedentsov.rag.indexing;

import com.svedentsov.rag.indexing.model.KnowledgeSourceVersion;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface KnowledgeVersionRepository extends ReactiveCrudRepository<KnowledgeSourceVersion, Integer> {
}
