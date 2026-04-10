package com.svedentsov.qa.indexing;

import com.svedentsov.qa.indexing.model.KnowledgeSourceVersion;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface KnowledgeVersionRepository extends ReactiveCrudRepository<KnowledgeSourceVersion, Integer> {
}
