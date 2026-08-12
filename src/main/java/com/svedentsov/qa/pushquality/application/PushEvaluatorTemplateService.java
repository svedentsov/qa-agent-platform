package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.ActivateTemplateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.AppendTemplateVersionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.CreateTemplateDefinitionCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.MoveTemplateLabelCommand;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.StoredTemplateDefinition;
import com.svedentsov.qa.pushquality.application.PushEvaluatorTemplatePort.StoredTemplateVersion;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.PromptVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateCatalog;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateContent;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateDefinitionSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateDetail;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplatePreview;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateVersionSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateVersionView;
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
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROMPT_EDIT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_FAILED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_REQUIRED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.CONTRACT_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.evaluatorCode;

/** Administrative lifecycle for global evaluator prompt templates. */
@Service
public final class PushEvaluatorTemplateService {

    private static final Pattern ETAG = Pattern.compile(
            "\"push-evaluator-template-([A-Z][A-Z0-9_]{1,119})"
                    + "-([1-9][0-9]*)\""
    );
    private final PermissionDecisionService permissions;
    private final SecurityContextAccessor security;
    private final PushEvaluatorTemplatePort templates;
    private final PushEvaluatorTemplateRenderer renderer;
    private final PushEvaluatorPromptCompiler compiler;
    private final ObjectMapper canonicalJson;
    private final Clock clock;

    public PushEvaluatorTemplateService(
            PermissionDecisionService permissions,
            SecurityContextAccessor security,
            PushEvaluatorTemplatePort templates,
            PushEvaluatorTemplateRenderer renderer,
            PushEvaluatorPromptCompiler compiler,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.permissions = Objects.requireNonNull(
                permissions,
                "permissions"
        );
        this.security = Objects.requireNonNull(security, "security");
        this.templates = Objects.requireNonNull(templates, "templates");
        this.renderer = Objects.requireNonNull(renderer, "renderer");
        this.compiler = Objects.requireNonNull(compiler, "compiler");
        this.canonicalJson = Objects.requireNonNull(
                objectMapper,
                "objectMapper"
        ).copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Mono<TemplateCatalog> catalog() {
        return authorize().then(templates.listDefinitions()
                .map(PushEvaluatorTemplateService::summary)
                .collectList()
                .map(values -> new TemplateCatalog(
                        CONTRACT_VERSION,
                        values
                )));
    }

    public Mono<TemplateDetail> detail(String evaluatorCode) {
        String code = evaluatorCode(evaluatorCode);
        return authorize().then(detailAuthorized(code));
    }

    public Mono<TemplateVersionView> version(
            String evaluatorCode,
            UUID versionId
    ) {
        String code = evaluatorCode(evaluatorCode);
        Objects.requireNonNull(versionId, "versionId");
        return authorize().then(templates.findVersion(code, versionId)
                .map(PushEvaluatorTemplateService::view)
                .switchIfEmpty(notFound()));
    }

    public Mono<TemplatePreview> preview(
            String evaluatorCode,
            TemplateContent content
    ) {
        String code = evaluatorCode(evaluatorCode);
        Objects.requireNonNull(content, "content");
        return authorize().then(Mono.fromSupplier(() -> compile(
                code,
                content
        )).map(CompiledTemplate::preview));
    }

    public Mono<TemplateDetail> createDefinition(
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
                "create-template\n" + code + "\n" + familyCode + "\n"
                        + label + "\n" + description + "\n"
                        + lifecycleState
        );
        return authorizedIdentity().flatMap(identity -> templates
                .createDefinition(new CreateTemplateDefinitionCommand(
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

    public Mono<TemplateVersionView> createVersion(
            String evaluatorCode,
            UUID baseVersionId,
            String ifMatch,
            String idempotencyKey,
            TemplateContent content,
            ModelConfiguration modelConfiguration,
            RuntimeConfiguration runtimeConfiguration
    ) {
        String code = evaluatorCode(evaluatorCode);
        long revision = revision(code, ifMatch);
        String keyHash = idempotencyHash(idempotencyKey);
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(modelConfiguration, "modelConfiguration");
        requireSupportedRuntime(runtimeConfiguration);
        CompiledTemplate compiled = compile(code, content);
        if (compiled.hasErrors()) {
            return Mono.error(new PushQualityFailure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_EVALUATOR_TEMPLATE_LINT_FAILED"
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
        return authorizedIdentity().flatMap(identity -> templates
                .appendVersion(new AppendTemplateVersionCommand(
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
                .map(PushEvaluatorTemplateService::view)
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "PUSH_EVALUATOR_TEMPLATE_VERSION_NOT_CREATED"
                )));
    }

    public Mono<TemplateDetail> moveLabel(
            String evaluatorCode,
            PromptVersionLabel label,
            UUID versionId,
            String ifMatch
    ) {
        String code = evaluatorCode(evaluatorCode);
        long revision = revision(code, ifMatch);
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(versionId, "versionId");
        Instant now = clock.instant();
        return authorizedIdentity().flatMap(identity -> templates.moveLabel(
                        new MoveTemplateLabelCommand(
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
                        "PUSH_EVALUATOR_TEMPLATE_REVISION_CONFLICT"
                )))
                .then(detailAuthorized(code));
    }

    public Mono<TemplateDetail> activate(
            String evaluatorCode,
            UUID versionId,
            String ifMatch
    ) {
        String code = evaluatorCode(evaluatorCode);
        long revision = revision(code, ifMatch);
        Objects.requireNonNull(versionId, "versionId");
        Instant now = clock.instant();
        return authorizedIdentity().flatMap(identity -> templates.activate(
                        new ActivateTemplateDefinitionCommand(
                                code,
                                revision,
                                versionId,
                                actor(identity),
                                now
                        )
                ))
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                        PRECONDITION_FAILED,
                        "PUSH_EVALUATOR_TEMPLATE_ACTIVATION_CONFLICT"
                )))
                .then(detailAuthorized(code));
    }

    private Mono<TemplateDetail> detailAuthorized(String code) {
        return templates.findDefinition(code)
                .flatMap(definition -> templates.findHistory(code)
                        .map(PushEvaluatorTemplateService::versionSummary)
                        .collectList()
                        .map(history -> new TemplateDetail(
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
                        "PUSH_EVALUATOR_TEMPLATE_TRUSTED_ACTOR_REQUIRED"
                )));
    }

    private CompiledTemplate compile(
            String evaluatorCode,
            TemplateContent content
    ) {
        String prompt = renderer.render(evaluatorCode, content);
        List<EvaluatorPromptSlotLintIssue> lint = compiler.lint(prompt);
        byte[] encoded = compiler.encode(prompt);
        try {
            return new CompiledTemplate(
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
            CompiledTemplate compiled,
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
                    "Evaluator template cannot be canonicalized",
                    error
            );
        }
    }

    private static void requireSupportedRuntime(
            RuntimeConfiguration runtimeConfiguration
    ) {
        Objects.requireNonNull(runtimeConfiguration, "runtimeConfiguration");
        if (runtimeConfiguration.mechanism() != ExecutionMechanism.LLM) {
            throw new PushQualityFailure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_EVALUATOR_TEMPLATE_LLM_REQUIRED"
            );
        }
    }

    private static TemplateDefinitionSummary summary(
            StoredTemplateDefinition value
    ) {
        return new TemplateDefinitionSummary(
                value.evaluatorCode(),
                value.familyCode(),
                value.label(),
                value.description(),
                value.lifecycleState(),
                value.definitionRevision(),
                value.currentVersionId(),
                value.productionVersionId(),
                value.updatedAt()
        );
    }

    private static TemplateVersionSummary versionSummary(
            StoredTemplateVersion value
    ) {
        return new TemplateVersionSummary(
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

    private static TemplateVersionView view(StoredTemplateVersion value) {
        StoredTemplateDefinition definition = value.definition();
        return new TemplateVersionView(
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
                    "PUSH_EVALUATOR_TEMPLATE_TRUSTED_ACTOR_REQUIRED"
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
        return hash("push-evaluator-template-idempotency\n" + value.strip());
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
                    "Evaluator template digest is unavailable",
                    error
            );
        }
    }

    private static <T> Mono<T> notFound() {
        return Mono.error(new PushQualityFailure(
                NOT_FOUND,
                "PUSH_EVALUATOR_TEMPLATE_NOT_FOUND"
        ));
    }

    private record CompiledTemplate(
            TemplateContent content,
            String prompt,
            String contentDigest,
            String promptDigest,
            List<EvaluatorPromptSlotLintIssue> lintIssues
    ) {
        private CompiledTemplate {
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

        private TemplatePreview preview() {
            return new TemplatePreview(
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
