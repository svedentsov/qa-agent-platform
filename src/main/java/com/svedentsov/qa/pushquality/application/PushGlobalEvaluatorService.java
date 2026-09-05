package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.ActivateGlobalEvaluatorDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.AppendGlobalEvaluatorVersionCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.CreateGlobalEvaluatorDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.DeleteGlobalEvaluatorDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.MoveGlobalEvaluatorLabelCommand;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.UpdateGlobalEvaluatorDefinitionCommand;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.GlobalEvaluatorVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorCatalog;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorDefinitionSummary;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorDetail;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorPreview;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorVersionSummary;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorVersionView;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;

import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROMPT_EDIT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_FAILED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_REQUIRED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.CONTRACT_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.evaluatorCode;

/**
 * Administrative lifecycle for global evaluators and immutable prompt versions.
 */
@Service
public final class PushGlobalEvaluatorService {

    private static final Set<String> ROW_SCOPE_UNSUPPORTED_EVALUATORS = Set.of(
        "TOV_CULTURAL_REFERENCE_FREQUENCY"
    );
    private static final Pattern ETAG = Pattern.compile(
        "\"push-global-evaluator-([A-Z][A-Z0-9_]{1,119})"
            + "-([1-9][0-9]*)\""
    );
    private final PermissionDecisionService permissions;
    private final SecurityContextAccessor security;
    private final PushGlobalEvaluatorPort evaluators;
    private final PushGlobalEvaluatorRenderer renderer;
    private final PushEvaluatorPromptCompiler compiler;
    private final ObjectMapper canonicalJson;
    private final Clock clock;

    public PushGlobalEvaluatorService(
        PermissionDecisionService permissions,
        SecurityContextAccessor security,
        PushGlobalEvaluatorPort evaluators,
        PushGlobalEvaluatorRenderer renderer,
        PushEvaluatorPromptCompiler compiler,
        ObjectMapper objectMapper,
        Clock clock
    ) {
        this.permissions = Objects.requireNonNull(
            permissions,
            "permissions"
        );
        this.security = Objects.requireNonNull(security, "security");
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
        this.renderer = Objects.requireNonNull(renderer, "renderer");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.canonicalJson = Objects.requireNonNull(
            objectMapper,
            "objectMapper"
        ).copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<GlobalEvaluatorCatalog> catalog() {
        return authorize().then(evaluators.listDefinitions()
            .map(PushGlobalEvaluatorService::summary)
            .collectList()
            .map(values -> new GlobalEvaluatorCatalog(
                CONTRACT_VERSION,
                values
            )));
    }

    public Mono<GlobalEvaluatorDetail> detail(String evaluatorCode) {
        String code = evaluatorCode(evaluatorCode);
        return authorize().then(detailAuthorized(code));
    }

    public Mono<GlobalEvaluatorVersionView> version(
        String evaluatorCode,
        UUID versionId
    ) {
        String code = evaluatorCode(evaluatorCode);
        Objects.requireNonNull(versionId, "versionId");
        return authorize().then(evaluators.findVersion(code, versionId)
            .map(PushGlobalEvaluatorService::view)
            .switchIfEmpty(notFound()));
    }

    public Mono<GlobalEvaluatorPreview> preview(
        String evaluatorCode,
        GlobalEvaluatorContent content,
        RuntimeConfiguration runtimeConfiguration
    ) {
        String code = evaluatorCode(evaluatorCode);
        Objects.requireNonNull(content, "content");
        requireSupportedRuntime(runtimeConfiguration);
        PushEvaluatorRuntimePolicy.requirePublishable(
            code,
            runtimeConfiguration
        );
        requireWritablePromptComposition(content, runtimeConfiguration);
        return authorize().then(Mono.fromSupplier(() -> compile(
            code,
            content,
            runtimeConfiguration
        )).map(CompiledGlobalEvaluator::preview));
    }

    public Mono<GlobalEvaluatorPreview> preview(
        String evaluatorCode,
        GlobalEvaluatorContent content
    ) {
        return preview(
            evaluatorCode,
            content,
            RuntimeConfiguration.DEFAULT_LLM
        );
    }

    public Mono<GlobalEvaluatorDetail> createDefinition(
        String evaluatorCode,
        String familyCode,
        String label,
        String description,
        LifecycleState lifecycleState,
        String idempotencyKey
    ) {
        String code = evaluatorCode(evaluatorCode);
        String keyHash = idempotencyHash(idempotencyKey);
        Instant now = clock.instant();
        String requestFingerprint = hash(
            "create-global-evaluator\n" + code + "\n" + familyCode + "\n"
                + label + "\n" + description + "\n"
                + lifecycleState
        );
        return authorizedIdentity().flatMap(identity -> evaluators
                .createDefinition(new CreateGlobalEvaluatorDefinitionCommand(
                    code,
                    familyCode,
                    label,
                    description,
                    lifecycleState,
                    actor(identity),
                    now,
                    keyHash,
                    requestFingerprint
                )))
            .then(detailAuthorized(code));
    }

    public Mono<GlobalEvaluatorVersionView> createVersion(
        String evaluatorCode,
        UUID baseVersionId,
        String ifMatch,
        String idempotencyKey,
        GlobalEvaluatorContent content,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration
    ) {
        String code = evaluatorCode(evaluatorCode);
        long revision = revision(code, ifMatch);
        String keyHash = idempotencyHash(idempotencyKey);
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(modelConfiguration, "modelConfiguration");
        requireSupportedRuntime(runtimeConfiguration);
        PushEvaluatorRuntimePolicy.requirePublishable(
            code,
            runtimeConfiguration
        );
        requireWritablePromptComposition(content, runtimeConfiguration);
        CompiledGlobalEvaluator compiled = compile(
            code,
            content,
            runtimeConfiguration
        );
        if (compiled.hasErrors()) {
            return Mono.error(new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "PUSH_GLOBAL_EVALUATOR_LINT_FAILED"
            ));
        }
        String requestFingerprint = fingerprint(
            code,
            baseVersionId,
            revision,
            compiled,
            modelConfiguration,
            runtimeConfiguration
        );
        Instant now = clock.instant();
        return authorizedIdentity().flatMap(identity -> evaluators
                .appendVersion(new AppendGlobalEvaluatorVersionCommand(
                    code,
                    revision,
                    baseVersionId,
                    UUID.randomUUID(),
                    content,
                    compiled.prompt(),
                    compiled.contentDigest(),
                    compiled.promptDigest(),
                    modelConfiguration,
                    runtimeConfiguration,
                    compiled.lintIssues(),
                    actor(identity),
                    now,
                    keyHash,
                    requestFingerprint
                )))
            .map(PushGlobalEvaluatorService::view)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT,
                "PUSH_GLOBAL_EVALUATOR_VERSION_NOT_CREATED"
            )));
    }

    public Mono<GlobalEvaluatorDetail> moveLabel(
        String evaluatorCode,
        GlobalEvaluatorVersionLabel label,
        UUID versionId,
        String ifMatch
    ) {
        String code = evaluatorCode(evaluatorCode);
        long revision = revision(code, ifMatch);
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(versionId, "versionId");
        Instant now = clock.instant();
        return authorizedIdentity().flatMap(identity -> evaluators.moveLabel(
                new MoveGlobalEvaluatorLabelCommand(
                    code,
                    revision,
                    label,
                    versionId,
                    actor(identity),
                    now
                )
            ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                PRECONDITION_FAILED,
                "PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT"
            )))
            .then(detailAuthorized(code));
    }

    public Mono<GlobalEvaluatorDetail> activate(
        String evaluatorCode,
        UUID versionId,
        String ifMatch
    ) {
        String code = evaluatorCode(evaluatorCode);
        long revision = revision(code, ifMatch);
        Objects.requireNonNull(versionId, "versionId");
        if (ROW_SCOPE_UNSUPPORTED_EVALUATORS.contains(code)) {
            throw new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "PUSH_GLOBAL_EVALUATOR_ROW_SCOPE_UNSUPPORTED"
            );
        }
        Instant now = clock.instant();
        return authorizedIdentity().flatMap(identity -> evaluators.activate(
                new ActivateGlobalEvaluatorDefinitionCommand(
                    code,
                    revision,
                    versionId,
                    actor(identity),
                    now
                )
            ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                PRECONDITION_FAILED,
                "PUSH_GLOBAL_EVALUATOR_ACTIVATION_CONFLICT"
            )))
            .then(detailAuthorized(code));
    }

    public Mono<GlobalEvaluatorDetail> updateDefinition(
        String evaluatorCode,
        String label,
        String description,
        String ifMatch
    ) {
        String code = evaluatorCode(evaluatorCode);
        long revision = revision(code, ifMatch);
        Instant now = clock.instant();
        return authorizedIdentity().flatMap(identity -> evaluators
                .updateDefinition(new UpdateGlobalEvaluatorDefinitionCommand(
                    code,
                    revision,
                    label,
                    description,
                    actor(identity),
                    now
                )))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                PRECONDITION_FAILED,
                "PUSH_GLOBAL_EVALUATOR_REVISION_CONFLICT"
            )))
            .then(detailAuthorized(code));
    }

    public Mono<String> deleteDefinition(
        String evaluatorCode,
        String ifMatch
    ) {
        String code = evaluatorCode(evaluatorCode);
        long revision = revision(code, ifMatch);
        return authorizedIdentity().then(evaluators.deleteDefinition(
                new DeleteGlobalEvaluatorDefinitionCommand(
                    code,
                    revision
                )))
            .thenReturn(code);
    }

    private Mono<GlobalEvaluatorDetail> detailAuthorized(String code) {
        return evaluators.findDefinition(code)
            .flatMap(definition -> evaluators.findHistory(code)
                .map(PushGlobalEvaluatorService::versionSummary)
                .collectList()
                .map(history -> new GlobalEvaluatorDetail(
                    CONTRACT_VERSION,
                    summary(definition),
                    history
                )))
            .switchIfEmpty(notFound());
    }

    private Mono<Void> authorize() {
        return permissions.requireAdminControlPlane(
            PUSH_QUALITY_PROMPT_EDIT
        );
    }

    private Mono<RequestIdentity> authorizedIdentity() {
        return authorize().then(security.getCurrentTrustedIdentity())
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.UNAUTHORIZED,
                "PUSH_GLOBAL_EVALUATOR_TRUSTED_ACTOR_REQUIRED"
            )));
    }

    private CompiledGlobalEvaluator compile(
        String evaluatorCode,
        GlobalEvaluatorContent content,
        RuntimeConfiguration runtimeConfiguration
    ) {
        String prompt = renderer.render(
            evaluatorCode,
            content,
            runtimeConfiguration
        );
        List<EvaluatorPromptSlotLintIssue> lint = compiler.lint(
            prompt,
            content.requiredReferenceTypes(),
            runtimeConfiguration
        );
        byte[] encoded = compiler.encode(prompt);
        try {
            return new CompiledGlobalEvaluator(
                content,
                prompt,
                hash(canonicalBytes(content)),
                compiler.digest(encoded),
                lint
            );
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
    }

    private String fingerprint(
        String evaluatorCode,
        UUID baseVersionId,
        long revision,
        CompiledGlobalEvaluator compiled,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration
    ) {
        return hash(canonicalBytes(List.of(
            evaluatorCode,
            baseVersionId == null ? "v1" : baseVersionId.toString(),
            revision,
            compiled.contentDigest(),
            compiled.promptDigest(),
            modelConfiguration,
            runtimeConfiguration
        )));
    }

    private byte[] canonicalBytes(Object value) {
        try {
            return canonicalJson.writeValueAsBytes(value);
        } catch (Exception error) {
            throw new IllegalStateException(
                "Global evaluator cannot be canonicalized",
                error
            );
        }
    }

    private static void requireSupportedRuntime(
        RuntimeConfiguration runtimeConfiguration
    ) {
        Objects.requireNonNull(runtimeConfiguration, "runtimeConfiguration");
        if (runtimeConfiguration.mechanism() != ExecutionMechanism.LLM
            && runtimeConfiguration.mechanism()
            != ExecutionMechanism.DETERMINISTIC) {
            throw new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "PUSH_GLOBAL_EVALUATOR_RUNTIME_UNSUPPORTED"
            );
        }
    }

    private static void requireWritablePromptComposition(
        GlobalEvaluatorContent content,
        RuntimeConfiguration runtimeConfiguration
    ) {
        if (runtimeConfiguration.mechanism() == ExecutionMechanism.LLM
            && (content.rendererConfiguration() == null
                || !content.rendererConfiguration()
                    .linksEveryModelFacingField(content.numeric()))) {
            throw new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "PUSH_GLOBAL_EVALUATOR_STRUCTURED_COMPOSITION_REQUIRED"
            );
        }
    }

    private static GlobalEvaluatorDefinitionSummary summary(
        StoredGlobalEvaluatorDefinition value
    ) {
        return new GlobalEvaluatorDefinitionSummary(
            value.evaluatorCode(),
            value.familyCode(),
            value.label(),
            value.description(),
            value.executionMechanism(),
            value.lifecycleState(),
            value.definitionRevision(),
            value.currentVersionId(),
            value.productionVersionId(),
            value.createdAt(),
            value.updatedAt()
        );
    }

    private static GlobalEvaluatorVersionSummary versionSummary(
        StoredGlobalEvaluatorVersion value
    ) {
        return new GlobalEvaluatorVersionSummary(
            value.versionId(),
            value.version(),
            value.baseVersionId(),
            value.contentDigest(),
            value.promptDigest(),
            value.current(),
            value.production(),
            value.createdBy(),
            value.createdAt()
        );
    }

    private static GlobalEvaluatorVersionView view(StoredGlobalEvaluatorVersion value) {
        StoredGlobalEvaluatorDefinition definition = value.definition();
        return new GlobalEvaluatorVersionView(
            CONTRACT_VERSION,
            definition.evaluatorCode(),
            definition.familyCode(),
            definition.label(),
            definition.description(),
            definition.lifecycleState(),
            definition.definitionRevision(),
            value.versionId(),
            value.version(),
            value.baseVersionId(),
            value.content(),
            value.compiledPrompt(),
            value.contentDigest(),
            value.promptDigest(),
            value.modelConfiguration(),
            value.runtimeConfiguration(),
            value.lintIssues(),
            value.current(),
            value.production(),
            value.createdBy(),
            value.createdAt()
        );
    }

    private static String actor(RequestIdentity identity) {
        String actor = identity.userId();
        if (actor == null || actor.isBlank()) {
            actor = identity.username();
        }
        if (actor == null || actor.isBlank()) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.UNAUTHORIZED,
                "PUSH_GLOBAL_EVALUATOR_TRUSTED_ACTOR_REQUIRED"
            );
        }
        return actor;
    }

    private static long revision(String evaluatorCode, String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PushQualityFailure(
                PRECONDITION_REQUIRED,
                "IF_MATCH_REQUIRED"
            );
        }
        Matcher matcher = ETAG.matcher(ifMatch.strip());
        if (!matcher.matches() || !matcher.group(1).equals(evaluatorCode)) {
            throw new PushQualityFailure(
                PRECONDITION_FAILED,
                "IF_MATCH_INVALID"
            );
        }
        try {
            return Long.parseLong(matcher.group(2));
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                PRECONDITION_FAILED,
                "IF_MATCH_INVALID",
                error
            );
        }
    }

    private static String idempotencyHash(String value) {
        if (value == null || value.isBlank() || value.length() > 200) {
            throw new PushQualityFailure(
                PushQualityFailure.FailureKind.BAD_REQUEST,
                "IDEMPOTENCY_KEY_REQUIRED"
            );
        }
        return hash("push-global-evaluator-idempotency\n" + value.strip());
    }

    private static String hash(String value) {
        return hash(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String hash(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Global evaluator digest is unavailable",
                error
            );
        }
    }

    private static <T> Mono<T> notFound() {
        return Mono.error(new PushQualityFailure(
            NOT_FOUND,
            "PUSH_GLOBAL_EVALUATOR_NOT_FOUND"
        ));
    }

    private record CompiledGlobalEvaluator(
        GlobalEvaluatorContent content,
        String prompt,
        String contentDigest,
        String promptDigest,
        List<EvaluatorPromptSlotLintIssue> lintIssues
    ) {
        private CompiledGlobalEvaluator {
            Objects.requireNonNull(content, "content");
            Objects.requireNonNull(prompt, "prompt");
            Objects.requireNonNull(contentDigest, "contentDigest");
            Objects.requireNonNull(promptDigest, "promptDigest");
            lintIssues = List.copyOf(lintIssues);
        }

        private boolean hasErrors() {
            return lintIssues.stream().anyMatch(issue ->
                issue.severity() == IssueSeverity.ERROR);
        }

        private GlobalEvaluatorPreview preview() {
            return new GlobalEvaluatorPreview(
                CONTRACT_VERSION,
                content,
                prompt,
                contentDigest,
                promptDigest,
                lintIssues
            );
        }
    }
}
