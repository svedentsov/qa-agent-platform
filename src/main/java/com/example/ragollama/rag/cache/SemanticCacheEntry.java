package com.example.ragollama.rag.cache;

import com.example.ragollama.rag.domain.model.SourceCitation;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Сущность для записи в семантическом кеше.
 */
@Table("semantic_cache")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SemanticCacheEntry {

    @Id
    private UUID id;

    @Column("query_text")
    private String queryText;

    @Column("answer_text")
    private String answerText;

    @Column("source_citations")
    private List<SourceCitation> sourceCitations;

    @Column("hit_count")
    private int hitCount;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("last_accessed_at")
    private OffsetDateTime lastAccessedAt;
}
