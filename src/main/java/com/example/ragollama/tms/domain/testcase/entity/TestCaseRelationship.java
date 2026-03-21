package com.example.ragollama.tms.domain.testcase.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("test_case_relationships")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestCaseRelationship {

    @Id
    private UUID id;

    @Column("source_test_case_id")
    private UUID sourceTestCaseId;

    @Column("target_test_case_id")
    private UUID targetTestCaseId;

    @Column("relationship_type")
    private RelationshipType relationshipType;

    @Column("strength")
    private Float strength;

    @CreatedDate
    @Column("created_at")
    private OffsetDateTime createdAt;

    public enum RelationshipType {
        DEPENDS_ON,
        RELATED,
        DUPLICATE,
        PARENT_CHILD
    }
}
