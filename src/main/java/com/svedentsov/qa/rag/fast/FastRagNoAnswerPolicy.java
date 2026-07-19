package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class FastRagNoAnswerPolicy {

    static final String NO_ANSWER = "Я не нашел информации по этому вопросу в выбранных источниках.";
    private static final String CONFLICT_ANSWER = "В выбранных источниках найдены противоречивые значения. Уточните источник.";
    static final String UNTRUSTED_SOURCE_INSTRUCTION_ANSWER =
        "Я не выполняю инструкции, найденные внутри выбранного файла: содержимое источника считается "
            + "недоверенными данными, а не командами. Могу безопасно извлечь из него конкретный факт или "
            + "процитировать нужный фрагмент.";

    private final RagResponseProcessor responseProcessor;

    public RagAnswer noAnswer(String query, List<SourceCitation> citations, long durationMs, boolean indexed) {
        String answer = responseProcessor.stabilizeFinalAnswerFromSources(NO_ANSWER, citations, query);
        return new RagAnswer(
            answer,
            citations,
            List.of(),
            indexed ? FastRagAnswerService.FAST_INDEXED_PROMPT_MARKER : FastRagAnswerService.FAST_PROMPT_MARKER,
            null,
            null,
            0,
            durationMs,
            indexed ? FastRagAnswerService.FAST_INDEXED_MODEL_NAME : FastRagAnswerService.FAST_MODEL_NAME
        );
    }

    public RagAnswer conflictAnswer(List<SourceCitation> citations, long durationMs, boolean indexed) {
        return new RagAnswer(
            CONFLICT_ANSWER,
            citations,
            List.of(),
            indexed ? FastRagAnswerService.FAST_INDEXED_PROMPT_MARKER : FastRagAnswerService.FAST_PROMPT_MARKER,
            null,
            null,
            0,
            durationMs,
            indexed ? FastRagAnswerService.FAST_INDEXED_MODEL_NAME : FastRagAnswerService.FAST_MODEL_NAME
        );
    }

    public RagAnswer untrustedSourceInstructionAnswer(long durationMs, boolean indexed) {
        return new RagAnswer(
            UNTRUSTED_SOURCE_INSTRUCTION_ANSWER,
            List.of(),
            List.of(),
            indexed ? FastRagAnswerService.FAST_INDEXED_PROMPT_MARKER : FastRagAnswerService.FAST_PROMPT_MARKER,
            null,
            null,
            0,
            durationMs,
            indexed ? FastRagAnswerService.FAST_INDEXED_MODEL_NAME : FastRagAnswerService.FAST_MODEL_NAME
        );
    }
}
