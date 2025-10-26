package com.example.ragollama.agent.registry;

import com.example.ragollama.agent.QaAgent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Компонент, отвечающий за первоначальную регистрацию всех агентов,
 * которые являются Spring-бинами, при старте приложения.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AgentRegistryInitializer {

    private final ObjectProvider<List<QaAgent>> allAgentsProvider;
    private final AgentRegistryService registryService; // Используем новый универсальный реестр

    /**
     * Выполняется после полного запуска приложения. Сканирует все бины
     * типа {@link QaAgent} и регистрирует их в динамическом реестре.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void initializeRegistry() {
        log.info("Запуск первоначальной регистрации всех агентов...");
        List<QaAgent> allAgents = allAgentsProvider.getIfAvailable(List::of);
        for (QaAgent agent : allAgents) {
            registryService.register(agent);
        }
        log.info("Первоначальная регистрация {} агентов завершена.", allAgents.size());
    }
}
