package com.example.ragollama.tms.domain.testcase.entity;

import com.example.ragollama.tms.api.dto.DuplicateScanDtos.ActionType;
import com.example.ragollama.tms.domain.testcase.model.SimilarTestCase.SimilarityCategory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Table("test_case_pairs")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TestCasePair {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Id
    private UUID id;

    @Column("primary_test_case_id")
    private UUID primaryTestCaseId;

    @Column("paired_test_case_id")
    private UUID pairedTestCaseId;

    @Column("project_id")
    private UUID projectId;

    @Column("pair_type")
    private String pairType;

    @Column("similarity_score")
    private Float similarityScore;

    @Column("reason")
    private String reason;

    @Column("is_active")
    private Boolean isActive;

    @Column("created_by_agent")
    private String createdByAgent;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("scan_session_id")
    private UUID scanSessionId;

    @Column("category")
    private String category;

    @Column("differences")
    private Json differences;

    @Column("recommended_action")
    private String recommendedAction;

    public enum PairType {
        REGRESSION,
        DEPENDENCY,
        SIMILAR,
        COMPLEMENTARY,
        DUPLICATE
    }

    /**
     * Создаёт пару дубликатов.
     */
    public static TestCasePair createDuplicatePair(
            UUID primaryId,
            UUID pairedId,
            UUID projectId,
            UUID sessionId,
            float similarityScore,
            SimilarityCategory category,
            String reason,
            ActionType recommendedAction) {
        return TestCasePair.builder()
                .id(UUID.randomUUID())
                .primaryTestCaseId(primaryId)
                .pairedTestCaseId(pairedId)
                .projectId(projectId)
                .scanSessionId(sessionId)
                .pairType(PairType.DUPLICATE.name())
                .similarityScore(similarityScore)
                .category(category.name())
                .reason(reason)
                .recommendedAction(recommendedAction != null ? recommendedAction.name() : null)
                .isActive(true)
                .createdAt(OffsetDateTime.now())
                .build();
    }

    /**
     * Создаёт пару дубликатов с различиями.
     */
    public static TestCasePair createDuplicatePair(
            UUID primaryId,
            UUID pairedId,
            UUID projectId,
            UUID sessionId,
            float similarityScore,
            SimilarityCategory category,
            String reason,
            ActionType recommendedAction,
            List<String> differences) {
        return TestCasePair.builder()
                .id(UUID.randomUUID())
                .primaryTestCaseId(primaryId)
                .pairedTestCaseId(pairedId)
                .projectId(projectId)
                .scanSessionId(sessionId)
                .pairType(PairType.DUPLICATE.name())
                .similarityScore(similarityScore)
                .category(category.name())
                .reason(reason)
                .recommendedAction(recommendedAction != null ? recommendedAction.name() : null)
                .differences(toJson(differences))
                .isActive(true)
                .createdAt(OffsetDateTime.now())
                .build();
    }

    /**
     * Возвращает категорию схожести как enum.
     */
    public SimilarityCategory getSimilarityCategory() {
        return category != null ? SimilarityCategory.valueOf(category) : SimilarityCategory.RELATED;
    }

    /**
     * Возвращает рекомендуемое действие как enum.
     */
    public ActionType getActionType() {
        return recommendedAction != null ? ActionType.valueOf(recommendedAction) : ActionType.NEEDS_REVIEW;
    }

    /**
     * Возвращает список различий.
     */
    public List<String> getDifferencesList() {
        return parseJsonToList(differences);
    }

    /**
     * Устанавливает различия из списка строк.
     */
    public void setDifferencesList(List<String> differencesList) {
        this.differences = toJson(differencesList);
    }

    /**
     * Конвертирует список строк в Json.
     */
    public static Json toJson(List<String> list) {
        if (list == null || list.isEmpty()) {
            return null;
        }
        try {
            return Json.of(OBJECT_MAPPER.writeValueAsBytes(list));
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /**
     * Парсит Json в список строк.
     */
    public static List<String> parseJsonToList(Json json) {
        if (json == null) {
            return Collections.emptyList();
        }
        try {
            return OBJECT_MAPPER.readValue(json.asString(), new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            return Collections.emptyList();
        }
    }
}