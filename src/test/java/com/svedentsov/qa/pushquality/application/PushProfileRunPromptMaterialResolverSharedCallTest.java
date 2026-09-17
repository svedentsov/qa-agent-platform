package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
    .Publication;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushProfileRunPromptMaterialResolverSharedCallTest {

    @Test
    void sharedPromptMismatchFailsClosedInsteadOfSelectingOneEvaluator() {
        UUID projectId = UUID.fromString(
            "10000000-0000-4000-8000-000000000001"
        );
        UUID runId = UUID.fromString(
            "20000000-0000-4000-8000-000000000001"
        );
        String setDigest = "7".repeat(64);
        ConfigurableEvaluatorTaskInput input = sharedInput(setDigest);
        PushSemanticBatchAccess access = mock(PushSemanticBatchAccess.class);
        PrivateSemanticBatch batch = mock(PrivateSemanticBatch.class);
        Publication publication = mock(Publication.class);
        PushProfileRunPromptPort runs = mock(PushProfileRunPromptPort.class);
        PushEvaluatorPromptLineageCompiler compiler = mock(
            PushEvaluatorPromptLineageCompiler.class
        );
        when(access.projectId()).thenReturn(projectId);
        when(publication.projectId()).thenReturn(projectId);
        when(access.runId()).thenReturn(runId);
        when(access.taskType()).thenReturn(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        );
        when(access.configFingerprint()).thenReturn("4".repeat(64));
        when(batch.taskInput()).thenReturn(input);
        PushRunPromptSource source = new PushRunPromptSource(
            projectId,
            runId,
            "4".repeat(64),
            publication,
            null
        );
        when(runs.findSource(
            projectId,
            runId,
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            "4".repeat(64)
        )).thenReturn(Mono.just(source));
        when(compiler.resolveEvaluatorSet(projectId, publication, input))
            .thenReturn(Mono.error(new IllegalStateException(
                "Shared evaluator prompt identity changed"
            )));
        var resolver = new PushProfileRunPromptMaterialResolver(
            runs,
            compiler,
            mock(PushGlobalEvaluatorPromptMaterialResolver.class)
        );

        StepVerifier.create(resolver.resolve(access, batch))
            .expectErrorSatisfies(error -> assertThat(error)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Shared evaluator prompt identity changed"))
            .verify();
    }

    private static ConfigurableEvaluatorTaskInput sharedInput(
        String setDigest
    ) {
        EvaluatorRuleGroup group = EvaluatorRuleGroup.valueOf("STYLE");
        SemanticContentItem content = new SemanticContentItem(
            "row-1",
            "1".repeat(64),
            "Заголовок",
            "Описание",
            List.of(),
            List.of()
        );
        return new ConfigurableEvaluatorTaskInput(
            group,
            "evaluator-set:" + setDigest,
            List.of(
                item(content, group, "CHECK_CLARITY"),
                item(content, group, "CHECK_POLITENESS")
            ),
            setDigest,
            RuntimeConfiguration.DEFAULT_LLM
        );
    }

    private static ConfigurableEvaluatorItem item(
        SemanticContentItem content,
        EvaluatorRuleGroup group,
        String code
    ) {
        return new ConfigurableEvaluatorItem(
            "evaluator:" + code.toLowerCase(),
            content.contentHash(),
            EvaluatorRuleCode.of(code, group),
            content,
            List.of(new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                content.title().codePointCount(
                    0,
                    content.title().length()
                ),
                content.title()
            ))
        );
    }
}
