package com.svedentsov.qa.orchestration.runtime.mode;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Реестр встроенных режимов агентской среды.
 *
 * <p>Реестр является серверным источником допустимых mode ids. На первом этапе он хранит
 * immutable built-in режимы в коде; позже поверх него можно добавить валидируемую YAML
 * конфигурацию без изменения контрактов resolver и executor.</p>
 */
@Component
public class AgentRuntimeModeRegistry {

    public static final String CHAT_READONLY = "CHAT_READONLY";
    public static final String AGENT_DEFAULT = "AGENT_DEFAULT";
    public static final String ARCHITECT_PLAN = "ARCHITECT_PLAN";
    public static final String TMS_WORKER = "TMS_WORKER";
    public static final String SECURITY_REVIEW = "SECURITY_REVIEW";
    public static final String CI_CD_SAFE = "CI_CD_SAFE";
    public static final String WEBHOOK_SAFE = "WEBHOOK_SAFE";
    public static final String TASK_WORKER = "TASK_WORKER";
    public static final String POST_RUN_REVIEWER = "POST_RUN_REVIEWER";

    private final Map<String, AgentRuntimeModeSpec> modes;

    public AgentRuntimeModeRegistry() {
        this(new AgentWorkflowProperties(), null);
    }

    @Autowired
    public AgentRuntimeModeRegistry(
        AgentWorkflowProperties workflowProperties,
        ResourceLoader resourceLoader
    ) {
        Map<String, AgentRuntimeModeSpec> configuredModes = new LinkedHashMap<>(builtIns());
        AgentRuntimeModeCustomConfigLoader
            .load(workflowProperties, resourceLoader, configuredModes)
            .forEach((id, spec) -> configuredModes.put(spec.id(), spec));
        this.modes = Map.copyOf(configuredModes);
    }

    public Optional<AgentRuntimeModeSpec> find(String id) {
        String normalized = normalize(id);
        if (normalized.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(modes.get(normalized));
    }

    public AgentRuntimeModeSpec required(String id) {
        return find(id).orElseThrow(() -> new IllegalArgumentException("Неизвестный режим агентской среды: " + id));
    }

    public AgentRuntimeModeSpec defaultForProfile(CapabilityProfile profile) {
        CapabilityProfile resolved = profile == null ? CapabilityProfile.CHAT : profile;
        return switch (resolved) {
            case CHAT -> required(CHAT_READONLY);
            case TASK_WORKER -> required(TASK_WORKER);
            case WEBHOOK_SAFE -> required(WEBHOOK_SAFE);
            case TMS -> required(TMS_WORKER);
            case CI_CD -> required(CI_CD_SAFE);
            case ADMIN, AGENT -> required(AGENT_DEFAULT);
        };
    }

    public List<AgentRuntimeModeSpec> all() {
        return List.copyOf(modes.values());
    }

    public boolean isReservedForInternalSource(String id) {
        return isInternalReservedModeId(id);
    }

    static boolean isInternalReservedModeId(String id) {
        String normalized = normalize(id);
        return WEBHOOK_SAFE.equals(normalized)
            || TASK_WORKER.equals(normalized)
            || POST_RUN_REVIEWER.equals(normalized);
    }

    private static Map<String, AgentRuntimeModeSpec> builtIns() {
        Map<String, AgentRuntimeModeSpec> result = new LinkedHashMap<>();
        put(result, chatReadonly());
        put(result, agentDefault());
        put(result, architectPlan());
        put(result, tmsWorker());
        put(result, securityReview());
        put(result, ciCdSafe());
        put(result, webhookSafe());
        put(result, taskWorker());
        put(result, postRunReviewer());
        return Map.copyOf(result);
    }

    private static void put(Map<String, AgentRuntimeModeSpec> modes, AgentRuntimeModeSpec spec) {
        modes.put(spec.id(), spec);
    }

    private static AgentRuntimeModeSpec chatReadonly() {
        return new AgentRuntimeModeSpec(
            CHAT_READONLY,
            "Chat Readonly",
            "Безопасный режим ответа и чтения контекста без вызова агентов.",
            CapabilityProfile.CHAT,
            ModePersona.of("readonly chat assistant", "Отвечает и ищет контекст без побочных эффектов.", true),
            ModeDecisionPolicy.allow(EnumSet.of(
                AgentRuntimeDecisionType.FINAL_ANSWER,
                AgentRuntimeDecisionType.CONTROLLED_STOP,
                AgentRuntimeDecisionType.SESSION_SEARCH,
                AgentRuntimeDecisionType.SOURCE_LIST,
                AgentRuntimeDecisionType.SOURCE_RESOLVE,
                AgentRuntimeDecisionType.SOURCE_READ,
                AgentRuntimeDecisionType.SOURCE_SEARCH,
                AgentRuntimeDecisionType.CALL_RAG
            )),
            ModeCapabilityPolicy.readOnlyCore(),
            ModeApprovalPolicy.denySideEffectsByDefault(),
            ModeDelegationPolicy.disabled(),
            ModeMutationPolicy.disabled(),
            ModeTaskBoardPolicy.disabled(),
            ModeTracePolicy.standard(),
            Map.of("builtIn", true)
        );
    }

    private static AgentRuntimeModeSpec agentDefault() {
        return new AgentRuntimeModeSpec(
            AGENT_DEFAULT,
            "Agent Default",
            "Совместимый режим текущего agent runtime без расширения пользовательских прав.",
            CapabilityProfile.AGENT,
            ModePersona.of("default autonomous QA/SDLC agent", "Решает задачу через доступные capabilities и approval-gates.", false),
            ModeDecisionPolicy.allowAll(),
            ModeCapabilityPolicy.unrestricted(),
            ModeApprovalPolicy.standardAgent(),
            ModeDelegationPolicy.standardAgent(),
            ModeMutationPolicy.proposalsOnly(),
            ModeTaskBoardPolicy.disabled(),
            ModeTracePolicy.standard(),
            Map.of("builtIn", true, "compatibilityMode", true)
        );
    }

    private static AgentRuntimeModeSpec architectPlan() {
        return new AgentRuntimeModeSpec(
            ARCHITECT_PLAN,
            "Architect Plan",
            "Архитектурное планирование и анализ без write/external side effects.",
            CapabilityProfile.AGENT,
            ModePersona.of("architecture planner", "Планирует, анализирует и предлагает изменения без прямой мутации систем.", true),
            ModeDecisionPolicy.allow(EnumSet.of(
                AgentRuntimeDecisionType.FINAL_ANSWER,
                AgentRuntimeDecisionType.CONTROLLED_STOP,
                AgentRuntimeDecisionType.CAPABILITY_SEARCH,
                AgentRuntimeDecisionType.CAPABILITY_DESCRIBE,
                AgentRuntimeDecisionType.SESSION_SEARCH,
                AgentRuntimeDecisionType.SKILL_VIEW,
                AgentRuntimeDecisionType.MEMORY_PROPOSE,
                AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE,
                AgentRuntimeDecisionType.CALL_AGENT,
                AgentRuntimeDecisionType.DELEGATE_TASK,
                AgentRuntimeDecisionType.SOURCE_LIST,
                AgentRuntimeDecisionType.SOURCE_RESOLVE,
                AgentRuntimeDecisionType.SOURCE_READ,
                AgentRuntimeDecisionType.SOURCE_SEARCH,
                AgentRuntimeDecisionType.CALL_RAG
            )),
            new ModeCapabilityPolicy(
                Set.of(
                    "RUNTIME_ACTION",
                    "SYSTEM_AGENT",
                    "TOOL_AGENT",
                    "SKILL",
                    "RAG"
                ),
                Set.of("L6", "L5", "L4"),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(),
                false,
                false,
                false,
                false,
                false
            ),
            ModeApprovalPolicy.denySideEffectsByDefault(),
            ModeDelegationPolicy.planningOnly(3),
            ModeMutationPolicy.proposalsOnly(),
            ModeTaskBoardPolicy.disabled(),
            ModeTracePolicy.standard(),
            Map.of("builtIn", true)
        );
    }

    private static AgentRuntimeModeSpec tmsWorker() {
        return new AgentRuntimeModeSpec(
            TMS_WORKER,
            "TMS Worker",
            "Режим работы с TMS и тестовыми capabilities в ограниченном проектном контуре.",
            CapabilityProfile.TMS,
            ModePersona.of("TMS workflow agent", "Работает с тест-кейсами, качеством тестирования и TMS-интеграциями.", false),
            ModeDecisionPolicy.allow(EnumSet.of(
                AgentRuntimeDecisionType.FINAL_ANSWER,
                AgentRuntimeDecisionType.CONTROLLED_STOP,
                AgentRuntimeDecisionType.CAPABILITY_SEARCH,
                AgentRuntimeDecisionType.CAPABILITY_DESCRIBE,
                AgentRuntimeDecisionType.CALL_AGENT,
                AgentRuntimeDecisionType.CALL_PIPELINE,
                AgentRuntimeDecisionType.DETERMINISTIC_COMMAND,
                AgentRuntimeDecisionType.SOURCE_LIST,
                AgentRuntimeDecisionType.SOURCE_RESOLVE,
                AgentRuntimeDecisionType.SOURCE_READ,
                AgentRuntimeDecisionType.SOURCE_SEARCH,
                AgentRuntimeDecisionType.CALL_RAG
            )),
            new ModeCapabilityPolicy(
                ModeCapabilityPolicy.allTypes(),
                Set.of("L4", "L3", "L2"),
                Set.of("TESTING", "INTEGRATIONS", "XAI"),
                Set.of(),
                Set.of(),
                Set.of(),
                false,
                true,
                true,
                true,
                false
            ),
            ModeApprovalPolicy.standardAgent(),
            ModeDelegationPolicy.planningOnly(2),
            ModeMutationPolicy.disabled(),
            ModeTaskBoardPolicy.disabled(),
            ModeTracePolicy.standard(),
            Map.of("builtIn", true)
        );
    }

    private static AgentRuntimeModeSpec securityReview() {
        return new AgentRuntimeModeSpec(
            SECURITY_REVIEW,
            "Security Review",
            "Режим анализа security и compliance без неявных мутаций.",
            CapabilityProfile.AGENT,
            ModePersona.of("security reviewer", "Проверяет риски, RBAC, SAST и compliance как read-only reviewer.", true),
            ModeDecisionPolicy.allow(EnumSet.of(
                AgentRuntimeDecisionType.FINAL_ANSWER,
                AgentRuntimeDecisionType.CONTROLLED_STOP,
                AgentRuntimeDecisionType.CAPABILITY_SEARCH,
                AgentRuntimeDecisionType.CAPABILITY_DESCRIBE,
                AgentRuntimeDecisionType.CALL_AGENT,
                AgentRuntimeDecisionType.SOURCE_LIST,
                AgentRuntimeDecisionType.SOURCE_RESOLVE,
                AgentRuntimeDecisionType.SOURCE_READ,
                AgentRuntimeDecisionType.SOURCE_SEARCH,
                AgentRuntimeDecisionType.CALL_RAG
            )),
            new ModeCapabilityPolicy(
                Set.of(
                    "RUNTIME_ACTION",
                    "SYSTEM_AGENT",
                    "TOOL_AGENT",
                    "RAG"
                ),
                Set.of("L4", "L3", "L2"),
                Set.of("SECURITY", "COMPLIANCE", "XAI"),
                Set.of(),
                Set.of(),
                Set.of(),
                false,
                false,
                false,
                false,
                false
            ),
            ModeApprovalPolicy.denySideEffectsByDefault(),
            ModeDelegationPolicy.planningOnly(2),
            ModeMutationPolicy.disabled(),
            ModeTaskBoardPolicy.disabled(),
            ModeTracePolicy.standard(),
            Map.of("builtIn", true)
        );
    }

    private static AgentRuntimeModeSpec ciCdSafe() {
        return new AgentRuntimeModeSpec(
            CI_CD_SAFE,
            "CI/CD Safe",
            "Режим анализа CI/CD, где любые мутации требуют явного approval.",
            CapabilityProfile.CI_CD,
            ModePersona.of("CI/CD safety agent", "Анализирует pipeline и интеграции, не выполняя опасные действия без approval.", false),
            ModeDecisionPolicy.allow(EnumSet.of(
                AgentRuntimeDecisionType.FINAL_ANSWER,
                AgentRuntimeDecisionType.CONTROLLED_STOP,
                AgentRuntimeDecisionType.CAPABILITY_SEARCH,
                AgentRuntimeDecisionType.CAPABILITY_DESCRIBE,
                AgentRuntimeDecisionType.CALL_AGENT,
                AgentRuntimeDecisionType.CALL_PIPELINE,
                AgentRuntimeDecisionType.DETERMINISTIC_COMMAND,
                AgentRuntimeDecisionType.SOURCE_LIST,
                AgentRuntimeDecisionType.SOURCE_RESOLVE,
                AgentRuntimeDecisionType.SOURCE_READ,
                AgentRuntimeDecisionType.SOURCE_SEARCH
            )),
            new ModeCapabilityPolicy(
                ModeCapabilityPolicy.allTypes(),
                Set.of("L4", "L3", "L2"),
                Set.of("INTEGRATIONS", "INFRASTRUCTURE", "ANALYTICS"),
                Set.of(),
                Set.of(),
                Set.of(),
                false,
                true,
                true,
                true,
                false
            ),
            ModeApprovalPolicy.denySideEffectsByDefault(),
            ModeDelegationPolicy.disabled(),
            ModeMutationPolicy.disabled(),
            ModeTaskBoardPolicy.disabled(),
            ModeTracePolicy.standard(),
            Map.of("builtIn", true)
        );
    }

    private static AgentRuntimeModeSpec webhookSafe() {
        return new AgentRuntimeModeSpec(
            WEBHOOK_SAFE,
            "Webhook Safe",
            "Минимальный read-only режим для обработки внешних webhook payloads.",
            CapabilityProfile.WEBHOOK_SAFE,
            ModePersona.of("webhook intake reviewer", "Классифицирует внешнее событие и готовит безопасный ответ или handoff.", true),
            ModeDecisionPolicy.allow(EnumSet.of(
                AgentRuntimeDecisionType.FINAL_ANSWER,
                AgentRuntimeDecisionType.CONTROLLED_STOP,
                AgentRuntimeDecisionType.CAPABILITY_SEARCH,
                AgentRuntimeDecisionType.CAPABILITY_DESCRIBE,
                AgentRuntimeDecisionType.SESSION_SEARCH,
                AgentRuntimeDecisionType.SOURCE_LIST,
                AgentRuntimeDecisionType.SOURCE_RESOLVE,
                AgentRuntimeDecisionType.SOURCE_READ,
                AgentRuntimeDecisionType.SOURCE_SEARCH,
                AgentRuntimeDecisionType.CALL_RAG
            )),
            ModeCapabilityPolicy.readOnlyCore(),
            ModeApprovalPolicy.denySideEffectsByDefault(),
            ModeDelegationPolicy.disabled(),
            ModeMutationPolicy.disabled(),
            ModeTaskBoardPolicy.disabled(),
            ModeTracePolicy.standard(),
            Map.of("builtIn", true, "reservedForSource", "WEBHOOK")
        );
    }

    private static AgentRuntimeModeSpec taskWorker() {
        return new AgentRuntimeModeSpec(
            TASK_WORKER,
            "Task Worker",
            "Служебный режим фонового исполнителя task board.",
            CapabilityProfile.TASK_WORKER,
            ModePersona.of("task board worker", "Исполняет уже поставленную задачу с heartbeat и завершением результата.", false),
            ModeDecisionPolicy.allow(EnumSet.allOf(AgentRuntimeDecisionType.class)),
            ModeCapabilityPolicy.unrestricted(),
            ModeApprovalPolicy.standardAgent(),
            ModeDelegationPolicy.disabled(),
            ModeMutationPolicy.disabled(),
            ModeTaskBoardPolicy.worker(),
            ModeTracePolicy.standard(),
            Map.of("builtIn", true, "reservedForSource", "TASK_BOARD")
        );
    }

    private static AgentRuntimeModeSpec postRunReviewer() {
        return new AgentRuntimeModeSpec(
            POST_RUN_REVIEWER,
            "Post-run Reviewer",
            "Internal review-only mode for post-run learning analysis. It can produce final notes and proposals only.",
            CapabilityProfile.AGENT,
            ModePersona.of(
                "post-run learning reviewer",
                "Reviews a completed trajectory using sanitized evidence and proposes only auditable learning candidates.",
                true
            ),
            ModeDecisionPolicy.allow(EnumSet.of(
                AgentRuntimeDecisionType.FINAL_ANSWER,
                AgentRuntimeDecisionType.MEMORY_PROPOSE,
                AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE
            )),
            new ModeCapabilityPolicy(
                Set.of(
                    "RUNTIME_ACTION",
                    "SKILL"
                ),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(),
                Set.of(),
                false,
                false,
                false,
                false,
                false
            ),
            ModeApprovalPolicy.denySideEffectsByDefault(),
            ModeDelegationPolicy.disabled(),
            ModeMutationPolicy.proposalsOnly(),
            ModeTaskBoardPolicy.disabled(),
            ModeTracePolicy.standard(),
            Map.of("builtIn", true, "reservedForSource", "POST_RUN_REVIEW")
        );
    }

    private static String normalize(String id) {
        return id == null ? "" : id.trim().toUpperCase(Locale.ROOT);
    }
}
