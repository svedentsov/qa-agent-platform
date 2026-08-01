package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .PublishPromptVersionCommand;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .PublishedPromptBinding;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .ReservePromptArtifactCommand;
import com.svedentsov.qa.pushquality.application.PushProfilePromptPort
        .StoredPromptVersion;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptBaseline;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptDraftView;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptLintIssue;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
        .PUSH_QUALITY_PROMPT_EDIT;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .MAX_PROMPT_BYTES;

/** Authorization, concurrency and encrypted-artifact orchestration for prompts. */
@Service
public final class PushProfilePromptService {

    private static final Pattern DRAFT_ETAG = Pattern.compile(
            "\"push-profile-draft-([1-9][0-9]*)\""
    );
    private static final String DRAFT_NOT_FOUND =
            "Push evaluation profile draft not found";

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushProfileBuilderPort drafts;
    private final PushProfilePromptPort prompts;
    private final PushProfilePromptArtifactPort artifacts;
    private final PushProfilePromptCompiler compiler;
    private final PushProfileCalibrationQualityResolver quality;
    private final Clock clock;

    @Autowired
    public PushProfilePromptService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions,
            PushProfileBuilderPort drafts,
            PushProfilePromptPort prompts,
            PushProfilePromptArtifactPort artifacts,
            PushProfilePromptCompiler compiler,
            PushProfileCalibrationQualityResolver quality,
            Clock clock
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
                projectAuthorizer,
                "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(
                permissions,
                "permissions"
        );
        this.drafts = Objects.requireNonNull(drafts, "drafts");
        this.prompts = Objects.requireNonNull(prompts, "prompts");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.quality = Objects.requireNonNull(quality, "quality");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Compatibility constructor used by isolated service tests. */
    public PushProfilePromptService(
            PushProjectScopeAuthorizer projectAuthorizer,
            PermissionDecisionService permissions,
            PushProfileBuilderPort drafts,
            PushProfilePromptPort prompts,
            PushProfilePromptArtifactPort artifacts,
            PushProfilePromptCompiler compiler,
            Clock clock
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
                projectAuthorizer,
                "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(
                permissions,
                "permissions"
        );
        this.drafts = Objects.requireNonNull(drafts, "drafts");
        this.prompts = Objects.requireNonNull(prompts, "prompts");
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.quality = null;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<PromptDraftView> getPrompt(
            UUID projectId,
            UUID draftId,
            SemanticTaskType taskType
    ) {
        Objects.requireNonNull(draftId, "draftId");
        Objects.requireNonNull(taskType, "taskType");
        return authorize(projectId)
                .then(requireDraft(projectId, draftId))
                .flatMap(draft -> prompts.findCurrent(
                        projectId,
                        draftId,
                        taskType
                        )
                        .flatMap(version -> readStored(draft, version))
                        .switchIfEmpty(Mono.defer(() -> builtIn(
                                draft,
                                taskType
                        )))
                        .flatMap(view -> withCurrentQuality(
                                projectId,
                                view
                        )));
    }

    public Mono<PromptDraftView> updatePrompt(
            UUID projectId,
            UUID draftId,
            SemanticTaskType taskType,
            String ifMatch,
            String promptText
    ) {
        Objects.requireNonNull(draftId, "draftId");
        Objects.requireNonNull(taskType, "taskType");
        long expectedRevision = revision(ifMatch);
        return authorize(projectId)
                .flatMap(identity -> {
                    String value = promptText == null ? "" : promptText;
                    byte[] plaintext = value.getBytes(StandardCharsets.UTF_8);
                    List<PromptLintIssue> lintIssues = compiler.lint(value);
                    if (plaintext.length < 1
                            || plaintext.length > MAX_PROMPT_BYTES
                            || lintIssues.stream().anyMatch(issue ->
                            issue.severity() == IssueSeverity.ERROR)) {
                        Arrays.fill(plaintext, (byte) 0);
                        return Mono.error(new PushQualityFailure(
                                FailureKind.UNPROCESSABLE_ENTITY,
                                "PROMPT_LINT_FAILED"
                        ));
                    }
                    return requireDraft(projectId, draftId)
                        .flatMap(draft -> {
                            if (draft.revision() != expectedRevision) {
                                return draftConflict();
                            }
                            String actorId = actor(identity);
                            return prompts.reserve(
                                            new ReservePromptArtifactCommand(
                                                    projectId,
                                                    draftId,
                                                    expectedRevision,
                                                    taskType,
                                                    compiler.digest(value),
                                                    plaintext.length,
                                                    UUID.randomUUID(),
                                                    UUID.randomUUID(),
                                                    actorId,
                                                    clock.instant()
                                            )
                                    )
                                    .switchIfEmpty(conflictOrMissing(
                                            projectId,
                                            draftId
                                    ))
                                    .flatMap(reservation -> artifacts.store(
                                                    reservation.coordinate(),
                                                    plaintext
                                            )
                                            .flatMap(stored -> prompts.publish(
                                                            new PublishPromptVersionCommand(
                                                                    reservation,
                                                                    stored,
                                                                    compiler.protection(
                                                                            taskType
                                                                    ),
                                                                    lintIssues,
                                                                    actorId,
                                                                    clock.instant()
                                                            )
                                                    )
                                                    .switchIfEmpty(
                                                            draftConflict()
                                                    )
                                                    .flatMap(version ->
                                                            readStored(
                                                                    draft,
                                                                    version
                                                            ))
                                                    .flatMap(view ->
                                                            withCurrentQuality(
                                                                    projectId,
                                                                    view
                                                            ))
                                                    .onErrorResume(error ->
                                                            cleanup(
                                                                    reservation,
                                                                    stored
                                                            ).then(Mono.error(
                                                                    error
                                                            ))
                                                    ))
                                            .onErrorResume(error -> prompts
                                                    .failReservation(
                                                            projectId,
                                                            reservation
                                                                    .reservationToken(),
                                                            clock.instant()
                                                    )
                                                    .onErrorResume(ignored ->
                                                            Mono.empty())
                                                    .then(Mono.error(error)))
                                    );
                        })
                            .doFinally(ignored -> Arrays.fill(
                                    plaintext,
                                    (byte) 0
                            ));
                });
    }

    private Mono<Void> cleanup(
            PushProfilePromptPort.PromptArtifactReservation reservation,
            PushProfilePromptArtifactPort.StoredPromptArtifact stored
    ) {
        return artifacts.delete(reservation.coordinate(), stored)
                .onErrorResume(ignored -> Mono.empty())
                .then(prompts.failReservation(
                        reservation.projectId(),
                        reservation.reservationToken(),
                        clock.instant()
                ).onErrorResume(ignored -> Mono.empty()));
    }

    private Mono<PromptDraftView> readStored(
            ProfileDraft draft,
            StoredPromptVersion version
    ) {
        Mono<String> promptText = readText(
                version.coordinate(),
                version.storedArtifact(),
                version.promptDigest()
        );
        return Mono.zip(promptText, baseline(draft, version.taskType()))
                .map(values -> new PromptDraftView(
                        version.draftId(),
                        version.profileFamilyId(),
                        version.taskType(),
                        version.draftRevision(),
                        version.promptVersionId(),
                        version.promptVersion(),
                        version.basePromptVersionId(),
                        PromptSource.DRAFT_VERSION,
                        values.getT1(),
                        version.promptDigest(),
                        version.qualityState(),
                        version.lintIssues(),
                        version.protection(),
                        values.getT2(),
                        compiler.compiledPrompt(
                                version.taskType(),
                                values.getT1()
                        ),
                        version.updatedBy(),
                        version.updatedAt()
                ));
    }

    private Mono<PromptDraftView> builtIn(
            ProfileDraft draft,
            SemanticTaskType taskType
    ) {
        String promptText = compiler.builtInPrompt(taskType);
        return baseline(draft, taskType).map(value -> new PromptDraftView(
                draft.id(),
                draft.profileFamilyId(),
                taskType,
                draft.revision(),
                null,
                null,
                null,
                PromptSource.BUILT_IN,
                promptText,
                compiler.digest(promptText),
                PromptQualityState.NEEDS_CHECK,
                compiler.lint(promptText),
                compiler.protection(taskType),
                value,
                compiler.compiledPrompt(taskType, promptText),
                "Платформа",
                draft.createdAt()
        ));
    }

    private Mono<PromptDraftView> withCurrentQuality(
            UUID projectId,
            PromptDraftView view
    ) {
        if (quality == null) {
            return Mono.just(view);
        }
        PromptBinding binding = new PromptBinding(
                view.taskType(),
                view.source(),
                view.promptVersionId(),
                view.promptVersion(),
                view.source() == PromptSource.BUILT_IN
                        ? compiler.builtInPromptVersion(view.taskType())
                        : null,
                view.promptDigest(),
                view.protection()
        );
        return quality.resolve(projectId, binding)
                .map(state -> new PromptDraftView(
                        view.draftId(),
                        view.profileFamilyId(),
                        view.taskType(),
                        view.draftRevision(),
                        view.promptVersionId(),
                        view.promptVersion(),
                        view.basePromptVersionId(),
                        view.source(),
                        view.promptText(),
                        view.promptDigest(),
                        state,
                        view.lintIssues(),
                        view.protection(),
                        view.baseline(),
                        view.compiledPrompt(),
                        view.updatedBy(),
                        view.updatedAt()
                ));
    }

    private Mono<PromptBaseline> baseline(
            ProfileDraft draft,
            SemanticTaskType taskType
    ) {
        if (draft.baseProfileId() == null) {
            return Mono.just(builtInBaseline(null, taskType));
        }
        return prompts.findPublishedBinding(
                        draft.projectId(),
                        draft.baseProfileId(),
                        taskType
                )
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Published prompt binding is missing"
                )))
                .flatMap(binding -> publishedBaseline(draft, binding));
    }

    private Mono<PromptBaseline> publishedBaseline(
            ProfileDraft draft,
            PublishedPromptBinding binding
    ) {
        if (binding.source() == PromptSource.BUILT_IN) {
            try {
                String promptText = compiler.builtInPrompt(
                        binding.taskType(),
                        binding.builtInVersion(),
                        binding.promptDigest()
                );
                return Mono.just(new PromptBaseline(
                        draft.baseProfileId(),
                        PromptSource.BUILT_IN,
                        null,
                        null,
                        binding.builtInVersion(),
                        promptText,
                        binding.promptDigest()
                ));
            } catch (IllegalArgumentException error) {
                return Mono.error(new IllegalStateException(
                        "Published built-in prompt binding is unavailable",
                        error
                ));
            }
        }
        return prompts.findMaterial(
                        draft.projectId(),
                        binding.promptVersionId()
                )
                .filter(material -> material.taskType() == binding.taskType())
                .filter(material -> material.promptVersion()
                        == binding.promptVersion())
                .filter(material -> material.storedArtifact()
                        .plaintextSha256().equals(binding.promptDigest()))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Published prompt material is missing"
                )))
                .flatMap(material -> readText(
                                material.coordinate(),
                                material.storedArtifact(),
                                binding.promptDigest()
                        )
                        .map(promptText -> new PromptBaseline(
                                draft.baseProfileId(),
                                PromptSource.DRAFT_VERSION,
                                binding.promptVersionId(),
                                binding.promptVersion(),
                                null,
                                promptText,
                                binding.promptDigest()
                        )));
    }

    private PromptBaseline builtInBaseline(
            UUID publishedProfileId,
            SemanticTaskType taskType
    ) {
        String promptText = compiler.builtInPrompt(taskType);
        return new PromptBaseline(
                publishedProfileId,
                PromptSource.BUILT_IN,
                null,
                null,
                compiler.builtInPromptVersion(taskType),
                promptText,
                compiler.digest(promptText)
        );
    }

    private Mono<String> readText(
            PushProfilePromptArtifactPort.PromptArtifactCoordinate coordinate,
            PushProfilePromptArtifactPort.StoredPromptArtifact stored,
            String expectedDigest
    ) {
        return artifacts.read(coordinate, stored)
                .map(plaintext -> {
                    try {
                        String promptText = new String(
                                plaintext,
                                StandardCharsets.UTF_8
                        );
                        if (!compiler.digest(promptText).equals(
                                expectedDigest
                        )) {
                            throw new IllegalStateException(
                                    "Stored prompt digest mismatch"
                            );
                        }
                        return promptText;
                    } finally {
                        Arrays.fill(plaintext, (byte) 0);
                    }
                });
    }

    private Mono<RequestIdentity> authorize(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
                .flatMap(identity -> permissions.require(
                                PUSH_QUALITY_PROMPT_EDIT
                        )
                        .thenReturn(identity));
    }

    private Mono<ProfileDraft> requireDraft(
            UUID projectId,
            UUID draftId
    ) {
        return drafts.findDraft(projectId, draftId)
                .switchIfEmpty(Mono.error(new NotFoundException(
                        DRAFT_NOT_FOUND
                )));
    }

    private <T> Mono<T> conflictOrMissing(
            UUID projectId,
            UUID draftId
    ) {
        return drafts.findDraft(projectId, draftId)
                .flatMap(ignored -> PushProfilePromptService.<T>draftConflict())
                .switchIfEmpty(Mono.error(new NotFoundException(
                        DRAFT_NOT_FOUND
                )));
    }

    private static <T> Mono<T> draftConflict() {
        return Mono.error(new PushQualityFailure(
                FailureKind.PRECONDITION_FAILED,
                "DRAFT_VERSION_CONFLICT"
        ));
    }

    private static long revision(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_REQUIRED,
                    "DRAFT_IF_MATCH_REQUIRED"
            );
        }
        Matcher matcher = DRAFT_ETAG.matcher(ifMatch.trim());
        if (!matcher.matches()) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_FAILED,
                    "DRAFT_IF_MATCH_INVALID"
            );
        }
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                    FailureKind.PRECONDITION_FAILED,
                    "DRAFT_IF_MATCH_INVALID",
                    error
            );
        }
    }

    private static String actor(RequestIdentity identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username() != null && !identity.username().isBlank()) {
            return identity.username().trim();
        }
        return "unknown";
    }
}
