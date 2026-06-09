package com.svedentsov.qa.knowledge.agent.tools;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.agent.model.RequirementFragment;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class RequirementFragmentUpsertTool implements AgentTool<
        RequirementFragmentUpsertTool.Request,
        RequirementFragmentUpsertTool.Result> {

    public static final String NAME = "requirement-fragment-upsert-tool";

    private final KnowledgeBaseService knowledgeBaseService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Creates or updates a knowledge page for a decomposed requirement fragment.";
    }

    @Override
    public Mono<Result> execute(Request request) {
        RequirementFragment fragment = request.fragment().fragment();
        KnowledgePage existing = request.fragment().existingPage();
        boolean created = existing == null;

        KnowledgePage page = KnowledgePage.builder()
                .id(created ? null : existing.getId())
                .title(fragment.title())
                .content(buildPageContent(fragment))
                .spaceId(request.spaceId())
                .sourceFileId(KnowledgeDecompositionRun.SOURCE_TYPE_FILE.equals(request.sourceType())
                        ? request.sourceId()
                        : null)
                .sourcePageId(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE.equals(request.sourceType())
                        ? request.sourceId()
                        : null)
                .decompositionCategoryId(uuidValue(fragment.categoryId()))
                .decompositionCategoryKey(fragment.categoryKey())
                .sourceFragmentId(fragment.sourceFragmentId())
                .sourceFragmentType(fragment.fragmentType())
                .sourcePath(fragment.sourcePath())
                .sourceOrder(fragment.order())
                .sourceContentHash(fragment.contentHash())
                .decompositionRunId(request.runId())
                .testModelSource(true)
                .requirementType(fragment.requirementType())
                .requirementPriority(fragment.priority())
                .classificationConfidence(fragment.confidence())
                .classificationReason(fragment.classificationReason())
                .artifactPayloadJson(Json.of(toJson(fragment.artifactPayload() == null ? Map.of() : fragment.artifactPayload())))
                .changeDescription(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE.equals(request.sourceType())
                        ? "Сгенерировано декомпозицией knowledge-страницы"
                        : "Сгенерировано декомпозицией knowledge-файла")
                .build();

        return knowledgeBaseService.savePage(page)
                .map(saved -> new Result(saved.getId(), created, false, null));
    }

    private String buildPageContent(RequirementFragment fragment) {
        StringBuilder content = new StringBuilder();
        content.append(fragment.content().trim());
        if (hasText(fragment.requirementType()) || hasText(fragment.categoryKey()) || hasText(fragment.priority())) {
            content.append("\n\n");
            if (hasText(fragment.requirementType())) {
                content.append("Тип: ").append(fragment.requirementType()).append('\n');
            }
            if (hasText(fragment.categoryKey())) {
                content.append("Категория: ").append(fragment.categoryKey()).append('\n');
            }
            if (hasText(fragment.priority())) {
                content.append("Приоритет: ").append(fragment.priority()).append('\n');
            }
            content.append("Уверенность: ").append(String.format(java.util.Locale.ROOT, "%.2f", fragment.confidence()));
            if (hasText(fragment.classificationReason())) {
                content.append('\n').append("Причина классификации: ").append(fragment.classificationReason().trim());
            }
        }
        if (hasText(fragment.sourceSnippet())) {
            content.append("\n\nФрагмент источника:\n").append(fragment.sourceSnippet().trim());
        }
        return content.toString();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private UUID uuidValue(String value) {
        if (!hasText(value)) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось сериализовать payload артефакта фрагмента.", e);
        }
    }

    public record Request(
            UUID runId,
            String sourceType,
            UUID sourceId,
            UUID spaceId,
            RequirementFragmentDeduplicatorTool.DeduplicatedFragment fragment
    ) {
    }

    public record Result(
            UUID pageId,
            boolean created,
            boolean skipped,
            String errorMessage
    ) {

        public static Result error(String message) {
            return new Result(null, false, false, message);
        }
    }
}
