package com.example.ragollama.knowledge.domain;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.util.UUID;

/**
 * Связующая сущность для множественной привязки файлов к коллекциям
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("knowledge_file_collections")
public class KnowledgeFileCollection {
    @Id
    private UUID id;
    private UUID fileId;
    private UUID collectionId;
}
