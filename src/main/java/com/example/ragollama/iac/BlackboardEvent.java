package com.example.ragollama.iac;

import com.example.ragollama.agent.AgentResult;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Базовый запечатанный (sealed) интерфейс для всех событий на "Классной доске".
 * Определяет общий контракт для всех сообщений в системе меж-агентной коммуникации.
 *
 * @param eventId     Уникальный ID события.
 * @param timestamp   Временная метка создания.
 * @param sourceAgent Имя агента-источника.
 */
public sealed interface BlackboardEvent {
    UUID eventId();

    Instant timestamp();

    String sourceAgent();

    /**
     * Начальное событие, публикуемое Контроллером для запуска процесса.
     *
     * @param eventId        Уникальный ID события.
     * @param timestamp      Временная метка.
     * @param sourceAgent    Имя агента-источника.
     * @param goal           Поставленная цель.
     * @param initialContext Начальный контекст.
     */
    record GoalPostedEvent(UUID eventId, Instant timestamp, String sourceAgent, String goal,
                           Map<String, Object> initialContext) implements BlackboardEvent {
    }

    /**
     * Событие, публикуемое агентом, когда он находит новый факт или "улику".
     *
     * @param eventId     Уникальный ID события.
     * @param timestamp   Временная метка.
     * @param sourceAgent Имя агента-источника.
     * @param factType    Тип факта.
     * @param factData    Данные.
     */
    record FactPostedEvent(UUID eventId, Instant timestamp, String sourceAgent, String factType,
                           Object factData) implements BlackboardEvent {
    }

    /**
     * Событие, когда агент формулирует промежуточную гипотезу.
     *
     * @param eventId     Уникальный ID события.
     * @param timestamp   Временная метка.
     * @param sourceAgent Имя агента-источника.
     * @param hypothesis  Текст гипотезы.
     */
    record HypothesisPostedEvent(UUID eventId, Instant timestamp, String sourceAgent,
                                 String hypothesis) implements BlackboardEvent {
    }

    /**
     * Событие, когда агент-синтезатор готов предоставить финальный ответ.
     *
     * @param eventId     Уникальный ID события.
     * @param timestamp   Временная метка.
     * @param sourceAgent Имя агента-источника.
     * @param finalResult Финальный результат.
     */
    record FinalAnswerReadyEvent(UUID eventId, Instant timestamp, String sourceAgent,
                                 AgentResult finalResult) implements BlackboardEvent {
    }

    /**
     * Событие, когда агент запрашивает помощь у других.
     *
     * @param eventId            Уникальный ID события.
     * @param timestamp          Временная метка.
     * @param sourceAgent        Имя агента-источника.
     * @param requiredCapability Требуемая возможность.
     */
    record HelpNeededEvent(UUID eventId, Instant timestamp, String sourceAgent,
                           String requiredCapability) implements BlackboardEvent {
    }
}
