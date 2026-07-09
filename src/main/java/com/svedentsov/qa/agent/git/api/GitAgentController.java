package com.svedentsov.qa.agent.git.api;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.git.api.dto.GitInspectRequest;
import com.svedentsov.qa.agent.git.api.dto.ReleaseNotesRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/agents/git")
@RequiredArgsConstructor
@Tag(name = "Git Agents", description = "API для запуска AI-агентов для анализа Git-репозиториев")
public class GitAgentController {

    private final AgentPipelineExecutionService orchestratorService;

    @PostMapping("/inspect")
    @Operation(summary = "Проанализировать изменения между двумя Git-ссылками",
            description = "Запускает 'git-inspector-pipeline' для получения списка измененных файлов.")
    public Mono<List<AgentResult>> inspectChanges(@Valid @RequestBody GitInspectRequest request) {
        AgentContext context = new AgentContext(Map.of(
                "oldRef", request.oldRef(),
                "newRef", request.newRef()
        ));
        return orchestratorService.runPipeline("git-inspector-pipeline", context);
    }

    @PostMapping("/analyze-test-gaps")
    @Operation(summary = "Найти пробелы в тестовом покрытии для изменений",
            description = "Запускает 'test-coverage-pipeline', который сначала находит измененные файлы, " +
                    "а затем ищет исходные файлы без соответствующих изменений в тестах.")
    public Mono<List<AgentResult>> analyzeTestGaps(@Valid @RequestBody GitInspectRequest request) {
        AgentContext context = new AgentContext(Map.of(
                "oldRef", request.oldRef(),
                "newRef", request.newRef()
        ));
        return orchestratorService.runPipeline("test-coverage-pipeline", context);
    }

    @PostMapping("/deep-security-audit")
    @Operation(summary = "Провести глубокий аудит безопасности изменений",
            description = "Запускает 'deep-security-audit-pipeline', который находит измененные файлы, " +
                    "извлекает из них правила RBAC и анализирует их на предмет рисков.")
    public Mono<List<AgentResult>> deepSecurityAudit(@Valid @RequestBody GitInspectRequest request) {
        AgentContext context = new AgentContext(Map.of(
                "oldRef", request.oldRef(),
                "newRef", request.newRef()
        ));
        return orchestratorService.runPipeline("deep-security-audit-pipeline", context);
    }

    @PostMapping("/analyze-impact")
    @Operation(summary = "Проанализировать влияние изменений в коде",
            description = "Запускает 'impact-analysis-pipeline', который сначала находит измененные файлы, " +
                    "а затем с помощью LLM прогнозирует их влияние на другие части системы.")
    public Mono<List<AgentResult>> analyzeImpact(@Valid @RequestBody GitInspectRequest request) {
        AgentContext context = new AgentContext(Map.of(
                "oldRef", request.oldRef(),
                "newRef", request.newRef()
        ));
        return orchestratorService.runPipeline("impact-analysis-pipeline", context);
    }

    @PostMapping("/generate-auth-tests")
    @Operation(summary = "Сгенерировать тесты безопасности для измененных правил",
            description = "Запускает 'auth-test-generation-pipeline', который находит изменения, " +
                    "извлекает правила RBAC и генерирует для них код тестов.")
    public Mono<List<AgentResult>> generateAuthTests(@Valid @RequestBody GitInspectRequest request) {
        AgentContext context = new AgentContext(Map.of(
                "oldRef", request.oldRef(),
                "newRef", request.newRef()
        ));
        return orchestratorService.runPipeline("auth-test-generation-pipeline", context);
    }

    @PostMapping("/generate-release-notes")
    @Operation(summary = "Сгенерировать заметки о выпуске (release notes)",
            description = "Запускает 'release-notes-generation-pipeline', который анализирует " +
                    "коммиты между двумя Git-ссылками и генерирует из них человекочитаемый отчет.")
    public Mono<List<AgentResult>> generateReleaseNotes(@Valid @RequestBody ReleaseNotesRequest request) {
        AgentContext context = request.toAgentContext();
        return orchestratorService.runPipeline("release-notes-generation-pipeline", context);
    }
}
