package com.svedentsov.qa.prompt.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("prompt_categories")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromptCategory {

    @Id
    private UUID id;

    @Column("user_id")
    private String userId;

    @Column("name")
    private String name;

    @Column("description")
    private String description;

    @Column("code")
    private String code;

    @Builder.Default
    @Column("sort_order")
    private Integer sortOrder = 0;

    @Builder.Default
    @Column("is_system")
    private Boolean isSystem = false;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    @LastModifiedDate
    @Column("updated_at")
    private OffsetDateTime updatedAt;

    public static PromptCategory createSystem(
            String name,
            String code,
            String description,
            int sortOrder) {
        return PromptCategory.builder()
                .name(name)
                .code(code)
                .description(description)
                .sortOrder(sortOrder)
                .isSystem(true)
                .build();
    }

    public static PromptCategory createUserCategory(
            String userId,
            String name,
            String description) {
        return PromptCategory.builder()
                .userId(userId)
                .name(name)
                .description(description)
                .isSystem(false)
                .build();
    }

    public boolean canBeDeleted() {
        return !Boolean.TRUE.equals(isSystem);
    }
}
