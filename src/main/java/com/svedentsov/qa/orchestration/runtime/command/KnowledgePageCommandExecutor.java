package com.svedentsov.qa.orchestration.runtime.command;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Описывает вложенный компонент Knowledge Page Command Executor, используемый в контуре детерминированных команд agent runtime.
 */
@Component
public class KnowledgePageCommandExecutor implements DeterministicCommandExecutor {

    private final KnowledgeBaseService knowledgeBaseService;

    public KnowledgePageCommandExecutor(KnowledgeBaseService knowledgeBaseService) {
        this.knowledgeBaseService = knowledgeBaseService;
    }

    @Override
    public boolean supports(DeterministicCommandExtraction command) {
        return command != null
                && command.domain() == DeterministicCommandDomain.KNOWLEDGE_BASE
                && "knowledgePage".equals(command.targetType())
                && (command.intent() == DeterministicCommandIntent.UPDATE_FIELD
                || command.intent() == DeterministicCommandIntent.DELETE);
    }

    @Override
    public DeterministicCommandValidationResult validate(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        if (!MultilingualCommandText.hasText(command.targetId())) {
            return DeterministicCommandValidationResult.invalid("Knowledge page id is required.");
        }
        if (parseId(command.targetId()) == null) {
            return DeterministicCommandValidationResult.invalid("Knowledge page id must be UUID.");
        }
        if (command.intent() == DeterministicCommandIntent.UPDATE_FIELD) {
            Optional<String> field = KnowledgePageCommandFields.canonical(command.field());
            if (field.isEmpty()) {
                return DeterministicCommandValidationResult.invalid("Unsupported knowledge page field: " + command.field() + ".");
            }
            if (!MultilingualCommandText.hasText(command.value())) {
                return DeterministicCommandValidationResult.invalid("Knowledge page value is required.");
            }
            if (KnowledgePageCommandFields.SPACE_ID.equals(field.get()) && parseId(command.value()) == null) {
                return DeterministicCommandValidationResult.invalid("Knowledge page spaceId value must be UUID.");
            }
        }
        return DeterministicCommandValidationResult.ok();
    }

    @Override
    public Mono<DeterministicCommandExecutionResult> execute(DeterministicCommandExecutionRequest request) {
        DeterministicCommandExtraction command = request.command();
        UUID id = parseId(command.targetId());
        if (command.intent() == DeterministicCommandIntent.UPDATE_FIELD) {
            return updateField(id, command);
        }
        if (command.intent() == DeterministicCommandIntent.DELETE) {
            return delete(id, command);
        }
        return Mono.just(DeterministicCommandExecutionResult.unsupported(
                "Unsupported knowledge page command: " + command.intent() + "."
        ));
    }

    private Mono<DeterministicCommandExecutionResult> updateField(UUID id, DeterministicCommandExtraction command) {
        String field = KnowledgePageCommandFields.canonical(command.field()).orElseThrow();
        String value = MultilingualCommandText.stripOuterQuotes(
                MultilingualCommandText.stripTrailingPoliteSuffix(command.value())
        );
        return knowledgeBaseService.getPage(id)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Knowledge page not found: " + id)))
                .flatMap(existing -> {
                    Object oldValue = fieldValue(existing, field);
                    Mono<KnowledgePage> update = switch (field) {
                        case KnowledgePageCommandFields.TITLE -> knowledgeBaseService.updatePageTitle(id, value);
                        case KnowledgePageCommandFields.SPACE_ID -> knowledgeBaseService.updatePageSpace(id, parseId(value));
                        case KnowledgePageCommandFields.CONTENT, KnowledgePageCommandFields.CHANGE_DESCRIPTION ->
                                knowledgeBaseService.savePage(mergedPage(existing, field, value));
                        default -> Mono.error(new IllegalArgumentException("Unsupported knowledge page field: " + field));
                    };
                    return update.map(updated -> DeterministicCommandExecutionResult.executed(
                            oldValue,
                            fieldValue(updated, field),
                            details(command, id, field, "update")
                    ));
                });
    }

    private Mono<DeterministicCommandExecutionResult> delete(UUID id, DeterministicCommandExtraction command) {
        return knowledgeBaseService.getPage(id)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Knowledge page not found: " + id)))
                .flatMap(existing -> knowledgeBaseService.deletePage(id)
                        .thenReturn(DeterministicCommandExecutionResult.executed(
                                snapshot(existing),
                                null,
                                details(command, id, "", "delete")
                        )));
    }

    private KnowledgePage mergedPage(KnowledgePage existing, String field, String value) {
        KnowledgePage page = new KnowledgePage();
        page.setId(existing.getId());
        page.setTitle(existing.getTitle());
        page.setContent(KnowledgePageCommandFields.CONTENT.equals(field) ? value : existing.getContent());
        page.setEditRevision(existing.getEditRevision());
        page.setChangeDescription(KnowledgePageCommandFields.CHANGE_DESCRIPTION.equals(field) ? value : existing.getChangeDescription());
        page.setSourceFileId(existing.getSourceFileId());
        page.setSpaceId(existing.getSpaceId());
        page.setArtifactPayloadJson(existing.getArtifactPayloadJson());
        return page;
    }

    private Object fieldValue(KnowledgePage page, String field) {
        return switch (field) {
            case KnowledgePageCommandFields.TITLE -> page.getTitle();
            case KnowledgePageCommandFields.CONTENT -> page.getContent();
            case KnowledgePageCommandFields.CHANGE_DESCRIPTION -> page.getChangeDescription();
            case KnowledgePageCommandFields.SPACE_ID -> page.getSpaceId();
            default -> null;
        };
    }

    private Map<String, Object> details(
            DeterministicCommandExtraction command,
            UUID id,
            String field,
            String action
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("domain", command.domain().name());
        details.put("intent", command.intent().name());
        details.put("targetType", command.targetType());
        details.put("knowledgePageId", id.toString());
        details.put("action", action);
        if (MultilingualCommandText.hasText(field)) {
            details.put("field", field);
        }
        return Map.copyOf(details);
    }

    private Map<String, Object> snapshot(KnowledgePage page) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("id", page.getId().toString());
        putIfPresent(snapshot, "title", page.getTitle());
        putIfPresent(snapshot, "spaceId", page.getSpaceId());
        return Map.copyOf(snapshot);
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private UUID parseId(String value) {
        if (!MultilingualCommandText.hasText(value)) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
