package com.svedentsov.rag.shared.prompts.domain;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface StoredPromptRepository extends ReactiveCrudRepository<StoredPrompt, String> {
}
