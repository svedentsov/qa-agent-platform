package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory
        .ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

/** Reads one exact encrypted prompt version only for private execution. */
@Component
public final class PushProfilePromptMaterialResolver {

    private final PushProfilePromptPort prompts;
    private final PushProfilePromptArtifactPort artifacts;
    private final PushProfilePromptCompiler compiler;

    public PushProfilePromptMaterialResolver(
            PushProfilePromptPort prompts,
            PushProfilePromptArtifactPort artifacts,
            PushProfilePromptCompiler compiler
    ) {
        this.prompts = Objects.requireNonNull(prompts, "prompts");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
    }

    public Mono<ProfileTaskInstruction> resolve(
            UUID projectId,
            PromptBinding binding
    ) {
        Objects.requireNonNull(projectId, "projectId");
        PromptBinding required = Objects.requireNonNull(
                binding,
                "binding"
        );
        if (required.source() == PromptSource.BUILT_IN) {
            try {
                String raw = compiler.builtInPrompt(
                        required.taskType(),
                        required.builtInVersion(),
                        required.promptDigest()
                );
                return Mono.just(new ProfileTaskInstruction(
                    required.taskType(),
                    required.versionBinding(),
                    raw,
                    required.promptDigest()
                ));
            } catch (IllegalArgumentException error) {
                return Mono.error(new IllegalStateException(
                        "Exact built-in profile prompt is unavailable",
                        error
                ));
            }
        }
        return prompts.findMaterial(projectId, required.promptVersionId())
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Exact profile prompt material is unavailable"
                )))
                .flatMap(material -> {
                    if (material.taskType() != required.taskType()
                            || material.promptVersion()
                            != required.promptVersion()
                            || !material.storedArtifact().plaintextSha256()
                            .equals(required.promptDigest())) {
                        return Mono.error(new IllegalStateException(
                                "Exact profile prompt binding changed"
                        ));
                    }
                    return artifacts.read(
                                    material.coordinate(),
                                    material.storedArtifact()
                            )
                            .map(plaintext -> {
                                try {
                                    String raw = new String(
                                            plaintext,
                                            StandardCharsets.UTF_8
                                    );
                                    if (!compiler.digest(raw).equals(
                                            required.promptDigest()
                                    )) {
                                        throw new IllegalStateException(
                                                "Stored profile prompt digest mismatch"
                                        );
                                    }
                                    return new ProfileTaskInstruction(
                                            required.taskType(),
                                            required.versionBinding(),
                                            raw,
                                            required.promptDigest()
                                    );
                                } finally {
                                    Arrays.fill(plaintext, (byte) 0);
                                }
                            });
                });
    }
}
