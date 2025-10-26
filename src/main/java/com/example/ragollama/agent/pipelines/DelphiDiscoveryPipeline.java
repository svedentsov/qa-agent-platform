package com.example.ragollama.agent.pipelines;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentPipeline;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.QaAgent;
import com.example.ragollama.iac.BlackboardEvent;
import com.example.ragollama.iac.BlackboardService;
import com.example.ragollama.prometheus.AnalogyEngineAgent;
import com.example.ragollama.prometheus.ConceptPairSamplerAgent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Конвейер "Открытий Дельфи", который генерирует провокационный вопрос
 * и публикует его на "Классную доску" для дальнейшего исследования.
 */
@Component("delphi-provocation-pipeline") // Сохраняем старое имя для обратной совместимости
@RequiredArgsConstructor
public class DelphiDiscoveryPipeline implements AgentPipeline {

    private final ConceptPairSamplerAgent conceptPairSamplerAgent;
    private final AnalogyEngineAgent analogyEngineAgent;
    private final BlackboardService blackboard;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "delphi-provocation-pipeline";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<List<QaAgent>> getStages() {
        /**
         * Анонимный агент-шаг, который публикует результат работы AnalogyEngineAgent
         * на "Классную доску" в виде события NewDiscoveryQuestionEvent.
         * Является финальным шагом в этом конвейере.
         */
        QaAgent publisherAgent = new QaAgent() {
            @Override
            public String getName() {
                return "delphi-event-publisher";
            }

            @Override
            public String getDescription() {
                return "Публикует сгенерированный исследовательский вопрос на Blackboard.";
            }

            @Override
            public boolean canHandle(AgentContext context) {
                // Агент готов к работе, если предыдущий шаг предоставил "solution"
                return context.payload().containsKey("solution");
            }

            @Override
            public Mono<AgentResult> execute(AgentContext context) {
                String question = (String) context.payload().get("solution");
                if (question != null && !question.isBlank() && question.contains("Что если")) {
                    blackboard.postEvent(new BlackboardEvent.NewDiscoveryQuestionEvent(
                            UUID.randomUUID(), Instant.now(), "DelphiDiscoveryPipeline", question
                    ));
                    return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Исследовательский вопрос успешно опубликован.", Map.of()));
                }
                return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Провокационный вопрос не был сгенерирован, публикация пропущена.", Map.of()));
            }
        };

        return List.of(
                List.of(conceptPairSamplerAgent),
                List.of(analogyEngineAgent),
                List.of(publisherAgent)
        );
    }
}
