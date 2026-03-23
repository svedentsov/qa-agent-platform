package com.example.ragollama.tms.agent.config;

import com.example.ragollama.tms.agent.skills.AgentSkill;
import com.example.ragollama.tms.agent.skills.AgentSkillRegistry;
import com.example.ragollama.tms.agent.tools.AgentTool;
import com.example.ragollama.tms.agent.tools.AgentToolRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;

import java.util.Map;

/**
 * Константы порядка инициализации для EventListener.
 */
final class AgentInitializationOrder {

    /**
     * Регистрация Tools выполняется первой
     */
    public static final int TOOLS_REGISTRATION = 1;

    /**
     * Регистрация Skills выполняется после Tools
     */
    public static final int SKILLS_REGISTRATION = 2;

    /**
     * Валидация зависимостей выполняется после Skills
     */
    public static final int DEPENDENCY_VALIDATION = 3;

    /**
     * Регистрация Agents выполняется после валидации зависимостей
     */
    public static final int AGENT_REGISTRATION = 4;

    private AgentInitializationOrder() {
        // Utility class
    }
}

/**
 * Конфигурация для регистрации Tools и Skills.
 * <p>
 * Предоставляет:
 * - Автоматическую регистрацию инструментов и навыков
 * - Валидацию зависимостей
 * <p>
 * Порядок инициализации:
 * 1. Регистрация Tools (AgentInitializationOrder.TOOLS_REGISTRATION)
 * 2. Регистрация Skills (AgentInitializationOrder.SKILLS_REGISTRATION)
 * 3. Валидация зависимостей (AgentInitializationOrder.DEPENDENCY_VALIDATION)
 * <p>
 * Примечание: AgentToolRegistry и AgentSkillRegistry создаются как @Component,
 * здесь только выполняется их автоматическое заполнение.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class AgentToolsConfig {

    private final AgentToolRegistry toolRegistry;
    private final AgentSkillRegistry skillRegistry;
    private final ApplicationContext applicationContext;

    /**
     * Автоматически регистрирует все инструменты при готовности приложения.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Order(AgentInitializationOrder.TOOLS_REGISTRATION)
    @SuppressWarnings("rawtypes")
    public void registerTools() {
        log.info("Starting automatic tool registration...");

        Map<String, AgentTool> tools = applicationContext.getBeansOfType(AgentTool.class);

        int registered = 0;
        for (Map.Entry<String, AgentTool> entry : tools.entrySet()) {
            try {
                AgentTool<?, ?> tool = entry.getValue();
                toolRegistry.register(tool);
                registered++;
                log.debug("Registered tool: {} -> {}", entry.getKey(), tool.getName());
            } catch (Exception e) {
                log.error("Failed to register tool: {}", entry.getKey(), e);
            }
        }

        log.info("Tool registration complete. Registered {} tools: {}",
                registered, toolRegistry.getToolNames());
    }

    /**
     * Автоматически регистрирует все навыки при готовности приложения.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Order(AgentInitializationOrder.SKILLS_REGISTRATION)
    @SuppressWarnings("rawtypes")
    public void registerSkills() {
        log.info("Starting automatic skill registration...");

        Map<String, AgentSkill> skills = applicationContext.getBeansOfType(AgentSkill.class);

        int registered = 0;
        for (Map.Entry<String, AgentSkill> entry : skills.entrySet()) {
            try {
                AgentSkill<?> skill = entry.getValue();
                skillRegistry.register(skill);
                registered++;
                log.debug("Registered skill: {} -> {}", entry.getKey(), skill.getName());
            } catch (Exception e) {
                log.error("Failed to register skill: {}", entry.getKey(), e);
            }
        }

        log.info("Skill registration complete. Registered {} skills: {}",
                registered, skillRegistry.getSkillNames());
    }

    /**
     * Валидирует зависимости Skills от Tools при старте.
     * Выполняется после регистрации Skills.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Order(AgentInitializationOrder.DEPENDENCY_VALIDATION)
    public void validateDependencies() {
        log.info("Validating skill dependencies...");

        var skillInfoList = skillRegistry.getSkillInfoList();
        long validSkills = skillInfoList.stream().filter(AgentSkillRegistry.SkillInfo::isReady).count();
        long invalidSkills = skillInfoList.size() - validSkills;

        for (AgentSkillRegistry.SkillInfo info : skillInfoList) {
            if (!info.isReady()) {
                log.warn("Skill '{}' missing required tools: {}. Required: {}", info.name(), info.missingTools(), info.requiredTools());
            }
        }

        log.info("Dependency validation complete. Valid: {}, Invalid: {}", validSkills, invalidSkills);

        if (invalidSkills > 0) {
            log.warn("Some skills have missing dependencies. Check the logs above for details.");
        }
    }
}