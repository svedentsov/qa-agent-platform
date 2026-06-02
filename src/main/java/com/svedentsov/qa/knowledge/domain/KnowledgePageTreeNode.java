package com.svedentsov.qa.knowledge.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("knowledge_page_tree_nodes")
public class KnowledgePageTreeNode {
    @Id
    private UUID id;

    @Column("space_id")
    private UUID spaceId;

    @Column("parent_id")
    private UUID parentId;

    @Column("item_type")
    private String itemType;

    @Column("item_id")
    private UUID itemId;

    private String title;

    @Column("sort_order")
    private Integer sortOrder;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
