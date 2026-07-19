package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.source.tool.SourceToolDefinitions;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Описывает встроенные действия среды выполнения агентского режима.
 */
final class AgentRuntimeCoreCapabilityFactory {

    List<AgentCapability> build(CapabilityProfile profile) {
        List<AgentCapability> capabilities = new ArrayList<>(List.of(
                runtimeAction("FINAL_ANSWER", "Возвращает пользователю финальный ответ.", profile),
                runtimeAction("CONTROLLED_STOP", "Возвращает контролируемый runtime-ответ, когда запрос нельзя безопасно выполнить доступными возможностями.", profile),
                runtimeAction("ASK_CLARIFICATION", "Запрашивает у пользователя недостающую информацию перед действием.", profile),
                runtimeAction("CAPABILITY_SEARCH", "Ищет доступные возможности по запросу, типу или тегу в текущем контуре.", profile),
                runtimeAction("CAPABILITY_DESCRIBE", "Описывает одну доступную возможность перед вызовом.", profile),
                runtimeAction("SESSION_SEARCH", "Ищет историю текущей сессии как дополнительный контекст памяти.", profile),
                runtimeAction("SKILL_VIEW", "Загружает полное содержимое одного выбранного навыка среды выполнения по доступному ID.", profile),
                runtimeAction("MEMORY_PROPOSE", "Создает ожидающее предложение по обновлению долговременной памяти без прямой записи в память.", profile),
                runtimeAction("SKILL_UPDATE_PROPOSE", "Создает ожидающее предложение по обновлению навыка без изменения самого навыка.", profile),
                runtimeAction("CALL_RAG", "Извлекает контекст проекта, файлов, TMS test-case ссылок и базы знаний как доказательства.", profile)
        ));
        SourceToolDefinitions.all().stream()
                .map(definition -> sourceToolAction(definition, profile))
                .forEach(capabilities::add);
        if (profile == CapabilityProfile.TASK_WORKER) {
            capabilities.add(runtimeWorkerAction("TASK_BOARD_HEARTBEAT", "Обновляет пульс аренды текущей задачи исполнителя.", profile));
            capabilities.add(runtimeWorkerAction("TASK_BOARD_COMPLETE", "Завершает текущую задачу исполнителя и сохраняет неизменяемый результат.", profile));
            capabilities.add(runtimeWorkerAction("TASK_BOARD_FAIL", "Завершает текущую задачу исполнителя ошибкой с трассируемой причиной.", profile));
            capabilities.add(runtimeWorkerAction("TASK_BOARD_LINK_RESULT", "Привязывает результат задачи исполнителя к траектории, артефакту или источнику.", profile));
        }
        return capabilities;
    }

    private AgentCapability runtimeAction(String name, String description, CapabilityProfile profile) {
        return new AgentCapability(
                name,
                AgentCapabilityType.RUNTIME_ACTION,
                description,
                profile,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                AgentCapabilityRuntimeActionMetadata.runtimeCore().toMap(),
                List.of("core")
        );
    }

    private AgentCapability runtimeWorkerAction(String name, String description, CapabilityProfile profile) {
        return new AgentCapability(
                name,
                AgentCapabilityType.RUNTIME_ACTION,
                description,
                profile,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                AgentCapabilityRuntimeActionMetadata.taskBoardWorker().toMap(),
                List.of("core", "task-board-worker", "worker-only")
        );
    }

    private AgentCapability sourceToolAction(
            SourceToolDefinitions.Definition definition,
            CapabilityProfile profile
    ) {
        Map<String, Object> metadata = new LinkedHashMap<>(
                AgentCapabilityRuntimeActionMetadata.runtimeCore().toMap()
        );
        metadata.put("providerName", definition.providerName());
        metadata.put("contract", Map.of("inputSchema", definition.inputSchema()));
        return new AgentCapability(
                definition.runtimeDecisionType(),
                AgentCapabilityType.RUNTIME_ACTION,
                definition.description(),
                profile,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                metadata,
                definition.tags()
        );
    }
}
