package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .StoredPromptVersion;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .CheckType;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfilePromptSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Resolves an exact five-task prompt bundle without reading raw artifacts. */
@Component
public final class PushProfilePromptSnapshotResolver {

    private final PushProfilePromptPort prompts;
    private final PushProfilePromptCompiler compiler;
    private final PushProfileCalibrationQualityResolver quality;

    @Autowired
    public PushProfilePromptSnapshotResolver(
            PushProfilePromptPort prompts,
            PushProfilePromptCompiler compiler,
            PushProfileCalibrationQualityResolver quality
    ) {
        this.prompts = Objects.requireNonNull(prompts, "prompts");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.quality = Objects.requireNonNull(quality, "quality");
    }

    /** Test-only compatibility constructor without runtime quality lookup. */
    public PushProfilePromptSnapshotResolver(
            PushProfilePromptPort prompts,
            PushProfilePromptCompiler compiler
    ) {
        this.prompts = Objects.requireNonNull(prompts, "prompts");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.quality = null;
    }

    public Mono<List<ProfilePromptSnapshot>> resolve(
            UUID projectId,
            ProfileDraft draft
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(draft, "draft");
        return prompts.findCurrent(projectId, draft.id())
                .collectMap(StoredPromptVersion::taskType)
                .map(stored -> Arrays.stream(CheckType.values())
                        .map(check -> snapshot(check, stored))
                        .toList())
                .flatMap(snapshots -> quality == null
                        ? Mono.just(snapshots)
                        : quality.overlay(projectId, snapshots));
    }

    private ProfilePromptSnapshot snapshot(
            CheckType check,
            Map<SemanticTaskType, StoredPromptVersion> stored
    ) {
        SemanticTaskType taskType = SemanticTaskType.valueOf(
                check.taskType()
        );
        StoredPromptVersion version = stored.get(taskType);
        if (version == null) {
            String prompt = compiler.builtInPrompt(taskType);
            return new ProfilePromptSnapshot(
                    check,
                    PromptSource.BUILT_IN,
                    null,
                    null,
                    compiler.builtInPromptVersion(taskType),
                    compiler.digest(prompt),
                    PromptQualityState.NEEDS_CHECK,
                    compiler.protection(taskType)
            );
        }
        return new ProfilePromptSnapshot(
                check,
                PromptSource.DRAFT_VERSION,
                version.promptVersionId(),
                version.promptVersion(),
                null,
                version.promptDigest(),
                version.qualityState(),
                version.protection()
        );
    }
}
