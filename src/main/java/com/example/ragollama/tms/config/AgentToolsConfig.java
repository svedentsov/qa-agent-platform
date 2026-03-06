package com.example.ragollama.tms.config;

import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.AgentToolRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Константы порядка инициализации для EventListener.
 */
final class AgentInitializationOrder {
    
    /** Регистрация Tools выполняется первой */
    public static final int TOOLS_REGISTRATION = 1;
    
    /** Регистрация Skills выполняется после Tools */
    public static final int SKILLS_REGISTRATION = 2;
    
    /** Валидация зависимостей выполняется после Skills */
    public static final int DEPENDENCY_VALIDATION = 3;
    
    /** Регистрация агентов выполняется после Skills */
    public static final int AGENT_REGISTRATION = 4;
    
    private AgentInitializationOrder() {
        // Utility class
    }
}

/**
 * Конфигурация для регистрации Tools и Skills.
 * 
 * Предоставляет:
 * - AgentToolRegistry для управления инструментами
 * - Map<String, AgentTool<?, ?>> для инъекции в агенты
 * - Map<String, AgentSkill<?, ?>> для инъекции в агенты
 * - Автоматическую регистрацию и валидацию зависимостей
 *
 * Порядок инициализации:
 * 1. Регистрация Tools (AgentInitializationOrder.TOOLS_REGISTRATION)
 * 2. Регистрация Skills (AgentInitializationOrder.SKILLS_REGISTRATION)
 * 3. Валидация зависимостей (AgentInitializationOrder.DEPENDENCY_VALIDATION)
 * 4. Регистрация агентов (AgentInitializationOrder.AGENT_REGISTRATION)
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class AgentToolsConfig {

    private final ApplicationContext applicationContext;

    /**
     * Создаёт реестр инструментов.
     */
    @Bean
    public AgentToolRegistry agentToolRegistry() {
        return new AgentToolRegistry();
    }

    /**
     * Создаёт Map всех инструментов для инъекции в агенты.
     * @Primary указывает Spring использовать этот бин по умолчанию
     * вместо автоматического Map из всех AgentTool бинов.
     */
    @Bean
    @Primary
    public Map<String, AgentTool<?, ?>> toolRegistry() {
        return new HashMap<>();
    }

    /**
     * Создаёт Map всех навыков для инъекции в агенты.
     * ВАЖНО: Этот бин используется для авто-регистрации Skills.
     * Регистрация происходит в методе registerSkills().
     * @Primary указывает Spring использовать этот бин по умолчанию
     * вместо автоматического Map из всех AgentSkill бинов.
     */
    @Bean
    @Primary
    public Map<String, AgentSkill<?, ?>> skillRegistry() {
        return new HashMap<>();
    }

    /**
     * Автоматически регистрирует все инструменты при готовности приложения.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Order(AgentInitializationOrder.TOOLS_REGISTRATION)  // Регистрация Tools выполняется первой
    public void registerTools() {
        log.info("Starting automatic tool registration...");

        AgentToolRegistry registry = applicationContext.getBean(AgentToolRegistry.class);
        Map<String, AgentTool<?, ?>> toolMap = applicationContext.getBean("toolRegistry", Map.class);

        Map<String, AgentTool> tools = applicationContext.getBeansOfType(AgentTool.class);

        int registered = 0;
        for (Map.Entry<String, AgentTool> entry : tools.entrySet()) {
            try {
                AgentTool<?, ?> tool = entry.getValue();
                registry.register(tool);
                toolMap.put(tool.getName(), tool);
                registered++;
                log.debug("Registered tool: {} -> {}", entry.getKey(), tool.getName());
            } catch (Exception e) {
                log.error("Failed to register tool: {}", entry.getKey(), e);
            }
        }

        log.info("Tool registration complete. Registered {} tools: {}",
                registered, registry.getToolNames());
    }

    /**
     * Автоматически регистрирует все навыки при готовности приложения.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Order(AgentInitializationOrder.SKILLS_REGISTRATION)  // Регистрация Skills выполняется после Tools
    public void registerSkills() {
        log.info("Starting automatic skill registration...");

        Map<String, AgentSkill<?, ?>> skillMap = applicationContext.getBean("skillRegistry", Map.class);
        Map<String, AgentSkill> skills = applicationContext.getBeansOfType(AgentSkill.class);

        int registered = 0;
        for (Map.Entry<String, AgentSkill> entry : skills.entrySet()) {
            try {
                AgentSkill<?, ?> skill = entry.getValue();
                skillMap.put(skill.getName(), skill);
                registered++;
                log.debug("Registered skill: {} -> {}", entry.getKey(), skill.getName());
            } catch (Exception e) {
                log.error("Failed to register skill: {}", entry.getKey(), e);
            }
        }

        log.info("Skill registration complete. Registered {} skills: {}",
                registered, skillMap.keySet());
    }

    /**
     * Валидирует зависимости Skills от Tools при старте.
     * Выполняется после регистрации Skills.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Order(AgentInitializationOrder.DEPENDENCY_VALIDATION)  // Валидация выполняется последней
    public void validateDependencies() {
        log.info("Validating skill dependencies...");

        Map<String, AgentSkill<?, ?>> skillMap = applicationContext.getBean("skillRegistry", Map.class);
        Map<String, AgentTool<?, ?>> toolMap = applicationContext.getBean("toolRegistry", Map.class);

        int validSkills = 0;
        int invalidSkills = 0;

        for (Map.Entry<String, AgentSkill<?, ?>> entry : skillMap.entrySet()) {
            AgentSkill<?, ?> skill = entry.getValue();
            Set<String> requiredTools = skill.getRequiredTools();
            Set<String> missingTools = skill.getMissingTools(toolMap);

            if (missingTools.isEmpty()) {
                validSkills++;
                log.debug("Skill '{}' has all required tools: {}", entry.getKey(), requiredTools);
            } else {
                invalidSkills++;
                log.warn("Skill '{}' missing required tools: {}. Required: {}, Available: {}",
                        entry.getKey(), missingTools, requiredTools, toolMap.keySet());
            }
        }

        log.info("Dependency validation complete. Valid: {}, Invalid: {}", validSkills, invalidSkills);

        if (invalidSkills > 0) {
            log.warn("Some skills have missing dependencies. Check the logs above for details.");
        }
    }
}