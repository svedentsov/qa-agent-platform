package com.example.ragollama.knowledge.domain;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.util.UUID;

/**
 * Связующая сущность для множественной привязки страниц к коллекциям
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("knowledge_page_collections")
public class KnowledgePageCollection {
    @Id
    private UUID id;
    private UUID pageId;
    private UUID collectionId;
}
