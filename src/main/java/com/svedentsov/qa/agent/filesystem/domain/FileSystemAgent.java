package com.svedentsov.qa.agent.filesystem.domain;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.filesystem.tools.FileOperations;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;

/**
 * L2 Tool Agent для операций с файловой системой.
 * ВНИМАНИЕ: Этот агент требует утверждения перед выполнением!
 */
@Slf4j
@Component
@Toolbox(name = "FileSystemTools", description = "Инструменты для работы с файловой системой.")
@AgentMetadata(
        level = AgentLevel.L2,
        category = AgentCategory.INFRASTRUCTURE,
        tags = {"filesystem", "file-operations", "io", "storage"},
        requiresApproval = true,
        permissions = {"PROJECT_FILE_WRITE"},
        writeScopes = {"workspace:files"},
        riskLevel = "HIGH"
)
@RequiredArgsConstructor
public class FileSystemAgent implements ToolAgent {

    public static final String OPERATION_KEY = "operation";
    public static final String PATH_KEY = "path";
    public static final String CONTENT_KEY = "content";
    public static final String SOURCE_KEY = "source";
    public static final String DESTINATION_KEY = "destination";
    public static final String RECURSIVE_KEY = "recursive";

    private final FileOperations fileOperations;

    @Override
    public String getName() {
        return "file-system";
    }

    @Override
    public String getDescription() {
        return "Выполняет безопасные операции чтения и записи файлов в рамках директории проекта. ТРЕБУЕТ УТВЕРЖДЕНИЯ!";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(OPERATION_KEY) && context.payload().containsKey(PATH_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();

        String operation = (String) payload.get(OPERATION_KEY);
        String path = (String) payload.get(PATH_KEY);
        String content = (String) payload.get(CONTENT_KEY);
        String source = (String) payload.get(SOURCE_KEY);
        String destination = (String) payload.get(DESTINATION_KEY);
        boolean recursive = parseBoolean(payload.get(RECURSIVE_KEY));
        boolean dryRun = parseBoolean(payload.get("dryRun"));

        log.warn("FileSystemAgent: запрос на операцию {} с путём {}", operation, path);
        log.warn("ВНИМАНИЕ: Этот агент выполняет операции с файлами!");
        if (dryRun) {
            Map<String, Object> details = new HashMap<>();
            details.put("operation", operation);
            details.put("path", path);
            details.put("recursive", recursive);
            details.put("dryRun", true);
            if (source != null) {
                details.put("source", source);
            }
            if (destination != null) {
                details.put("destination", destination);
            }
            if (content != null) {
                details.put("contentLength", content.length());
            }
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: file operation validated but not executed.",
                    details
            ));
        }

        return fileOperations.execute(operation, path, content, source, destination, recursive)
                .map(result -> {
                    String summary = String.format("Операция '%s' для '%s' выполнена: %s",
                            result.getOperation(),
                            result.getPath(),
                            result.getMessage());

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            result.isSuccess() ? AgentResult.Status.SUCCESS : AgentResult.Status.FAILURE,
                            summary,
                            Map.of(
                                    "operation", result.getOperation(),
                                    "path", result.getPath(),
                                    "message", result.getMessage(),
                                    "exists", result.isExists(),
                                    "isDirectory", result.isDirectory(),
                                    "size", result.getSize(),
                                    "content", result.getContent() != null ? result.getContent() : ""
                            )
                    );
                })
                .onErrorResume(error -> {
                    log.error("Ошибка при выполнении операции с файлом: {}", error.getMessage());
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка при выполнении операции: " + error.getMessage(),
                            Map.of("error", error.getMessage())
                    ));
                });
    }

    private boolean parseBoolean(Object value) {
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }
}
