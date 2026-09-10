package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.DatasetMutation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.ItemMutation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetAuditPort.Operation;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.CalculateQualityRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.Prediction;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.QualityRun;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.*;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;

@Service
public final class PushDatasetService {

    private static final Pattern ETAG = Pattern.compile("\"push-dataset-(?:item-)?([1-9][0-9]*)\"");
    private static final Pattern FINDING_CODE = Pattern.compile("[A-Z][A-Z0-9_]{0,119}");
    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetPort datasets;
    private final PushDatasetAuditPort audit;
    private final PushDatasetQualityCalculator calculator;
    private final Clock clock;
    private final ObjectMapper canonicalMapper;
    private final TransactionalOperator transactions;

    @Autowired
    public PushDatasetService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetPort datasets,
        PushDatasetAuditPort audit,
        PushDatasetQualityCalculator calculator,
        Clock clock,
        ObjectMapper objectMapper,
        ReactiveTransactionManager transactionManager
    ) {
        this(projects, permissions, datasets, audit, calculator, clock, objectMapper,
            TransactionalOperator.create(Objects.requireNonNull(transactionManager, "transactionManager")));
    }

    PushDatasetService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetPort datasets,
        PushDatasetAuditPort audit,
        PushDatasetQualityCalculator calculator,
        Clock clock,
        ObjectMapper objectMapper,
        TransactionalOperator transactions
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.datasets = Objects.requireNonNull(datasets, "datasets");
        this.audit = Objects.requireNonNull(audit, "audit");
        this.calculator = Objects.requireNonNull(calculator, "calculator");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.canonicalMapper = Objects.requireNonNull(objectMapper, "objectMapper")
            .copy()
            .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        this.transactions = Objects.requireNonNull(transactions, "transactions");
    }

    public Flux<Dataset> list(UUID projectId) {
        return authorize(projectId, PUSH_QUALITY_DATASET_READ)
            .thenMany(Flux.defer(() -> datasets.listDatasets(projectId))
                .filter(PushDatasetService::externallyVisible));
    }

    public Mono<Dataset> get(UUID projectId, UUID datasetId) {
        return authorize(projectId, PUSH_QUALITY_DATASET_READ)
            .then(Mono.defer(() -> requireDataset(projectId, datasetId)));
    }

    public Mono<Dataset> create(UUID projectId, CreateDatasetRequest request) {
        CreateDatasetRequest valid = validate(request);
        return inTransaction(authorize(projectId, PUSH_QUALITY_DATASET_CREATE)
            .flatMap(identity -> datasets.createDataset(new CreateDatasetCommand(
                UUID.randomUUID(), projectId, valid.name().trim(),
                clean(valid.description()), valid.purpose(), actor(identity), clock.instant()
            )).flatMap(dataset -> auditDataset(dataset, Operation.CREATED)))
            .onErrorMap(IllegalStateException.class, error -> failure(CONFLICT, error.getMessage())));
    }

    public Mono<Dataset> update(
        UUID projectId,
        UUID datasetId,
        String ifMatch,
        UpdateDatasetRequest request
    ) {
        long revision = revision(ifMatch);
        Objects.requireNonNull(request, "request");
        return inTransaction(authorize(projectId, PUSH_QUALITY_DATASET_EDIT)
            .flatMap(identity -> requireDataset(projectId, datasetId)
                .flatMap(before -> datasets.updateDataset(new UpdateDatasetCommand(
                    projectId, datasetId, revision,
                    request.name() == null ? before.name() : required(request.name(), 160, "PUSH_DATASET_NAME_INVALID"),
                    request.description() == null ? before.description() : limited(request.description(), 2000, "PUSH_DATASET_DESCRIPTION_INVALID"),
                    request.status() == null ? before.status() : request.status(),
                    actor(identity), clock.instant()
                )).flatMap(dataset -> auditDataset(dataset,
                    before.status() != DatasetStatus.ARCHIVED && dataset.status() == DatasetStatus.ARCHIVED
                        ? Operation.ARCHIVED : Operation.UPDATED))))
            .onErrorMap(IllegalStateException.class, error -> failure(CONFLICT, error.getMessage()))
            .switchIfEmpty(Mono.error(failure(PRECONDITION_FAILED, "PUSH_DATASET_REVISION_CONFLICT"))));
    }

    public Flux<DatasetItem> listItems(UUID projectId, UUID datasetId) {
        return authorize(projectId, PUSH_QUALITY_DATASET_READ)
            .then(Mono.defer(() -> requireDataset(projectId, datasetId)))
            .flatMapMany(dataset -> Flux.defer(
                () -> datasets.listItems(projectId, datasetId)
            ).map(item -> visible(dataset, item)));
    }

    public Mono<DatasetItem> getItem(UUID projectId, UUID datasetId, UUID itemId) {
        return authorize(projectId, PUSH_QUALITY_DATASET_READ)
            .then(Mono.defer(() -> requireDataset(projectId, datasetId)))
            .flatMap(dataset -> Mono.defer(
                () -> requireItem(projectId, datasetId, itemId)
            ).map(item -> visible(dataset, item)));
    }

    public Mono<DatasetItem> createItem(
        UUID projectId,
        UUID datasetId,
        CreateItemRequest request
    ) {
        CreateItemRequest valid = validate(request);
        return inTransaction(authorize(projectId, PUSH_QUALITY_DATASET_CREATE)
            .flatMap(identity -> requireDataset(projectId, datasetId)
                .filter(dataset -> dataset.status() == DatasetStatus.ACTIVE)
                .switchIfEmpty(Mono.error(failure(CONFLICT, "PUSH_DATASET_ARCHIVED")))
                .flatMap(dataset -> datasets.createItem(new CreateItemCommand(
                    UUID.randomUUID(), projectId, datasetId, valid.name().trim(),
                    validateInput(valid.input()), valid.oracle(), valid.labelStatus(), actor(identity), clock.instant()
                )).flatMap(item -> auditItem(item, Operation.CREATED).map(audited -> visible(dataset, audited)))))
            .onErrorMap(IllegalStateException.class, error -> failure(CONFLICT, error.getMessage())));
    }

    public Mono<DatasetItem> updateItem(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        String ifMatch,
        UpdateItemRequest request
    ) {
        long revision = revision(ifMatch);
        Objects.requireNonNull(request, "request");
        return inTransaction(authorize(projectId, PUSH_QUALITY_DATASET_EDIT)
            .flatMap(identity -> requireDataset(projectId, datasetId)
                .filter(dataset -> dataset.status() == DatasetStatus.ACTIVE)
                .switchIfEmpty(Mono.error(failure(CONFLICT, "PUSH_DATASET_ARCHIVED")))
                .flatMap(dataset -> requireItem(projectId, datasetId, itemId)
                    .flatMap(before -> {
                        PushInput input = request.input() == null ? before.input() : validateInput(request.input());
                        Oracle oracle = request.oracle() == null ? before.oracle() : validateOracle(request.oracle());
                        return datasets.updateItem(new UpdateItemCommand(
                            projectId, datasetId, itemId, revision,
                            request.name() == null ? before.name() : required(request.name(), 160, "PUSH_DATASET_ITEM_NAME_INVALID"),
                            input, oracle,
                            request.labelStatus() == null ? before.labelStatus() : request.labelStatus(),
                            request.lifecycle() == null ? before.lifecycle() : request.lifecycle(),
                            actor(identity), clock.instant()
                        )).flatMap(item -> auditItem(item,
                            before.lifecycle() != ItemLifecycle.ARCHIVED && item.lifecycle() == ItemLifecycle.ARCHIVED
                                ? Operation.ARCHIVED : Operation.UPDATED)
                            .map(audited -> visible(dataset, audited)));
                    })))
            .onErrorMap(IllegalStateException.class, error -> failure(CONFLICT, error.getMessage()))
            .switchIfEmpty(Mono.error(failure(PRECONDITION_FAILED, "PUSH_DATASET_ITEM_REVISION_CONFLICT"))));
    }

    public Mono<Void> archiveDataset(UUID projectId, UUID datasetId, String ifMatch) {
        long expectedRevision = revision(ifMatch);
        return inTransaction(authorize(projectId, PUSH_QUALITY_DATASET_EDIT)
            .flatMap(identity -> requireDataset(projectId, datasetId)
                .flatMap(before -> datasets.updateDataset(new UpdateDatasetCommand(
                    projectId, datasetId, expectedRevision, before.name(), before.description(),
                    DatasetStatus.ARCHIVED, actor(identity), clock.instant()
                )).flatMap(dataset -> auditDataset(dataset, Operation.ARCHIVED))))
            .onErrorMap(IllegalStateException.class, error -> failure(CONFLICT, error.getMessage()))
            .switchIfEmpty(Mono.error(failure(PRECONDITION_FAILED, "PUSH_DATASET_REVISION_CONFLICT")))
            .then());
    }

    public Mono<Void> archiveItem(
        UUID projectId,
        UUID datasetId,
        UUID itemId,
        String ifMatch
    ) {
        long expectedRevision = revision(ifMatch);
        return inTransaction(authorize(projectId, PUSH_QUALITY_DATASET_EDIT)
            .flatMap(identity -> requireDataset(projectId, datasetId)
                .filter(dataset -> dataset.status() == DatasetStatus.ACTIVE)
                .switchIfEmpty(Mono.error(failure(CONFLICT, "PUSH_DATASET_ARCHIVED")))
                .then(requireItem(projectId, datasetId, itemId))
                .flatMap(before -> datasets.updateItem(new UpdateItemCommand(
                    projectId, datasetId, itemId, expectedRevision, before.name(),
                    before.input(), before.oracle(), before.labelStatus(), ItemLifecycle.ARCHIVED,
                    actor(identity), clock.instant()
                )).flatMap(item -> auditItem(item, Operation.ARCHIVED))))
            .onErrorMap(IllegalStateException.class, error -> failure(CONFLICT, error.getMessage()))
            .switchIfEmpty(Mono.error(failure(PRECONDITION_FAILED, "PUSH_DATASET_ITEM_REVISION_CONFLICT")))
            .then());
    }

    public Mono<QualityRun> calculateQuality(
        UUID projectId,
        UUID datasetId,
        CalculateQualityRequest request
    ) {
        CalculateQualityRequest valid = validate(request);
        String digest = digest(valid.predictions());
        UUID runId = UUID.randomUUID();
        return authorize(projectId, PUSH_QUALITY_DATASET_RUN)
            .flatMap(identity -> requireDataset(projectId, datasetId)
                .filter(dataset -> dataset.purpose() != DatasetPurpose.HELD_OUT
                    && dataset.purpose() != DatasetPurpose.PRODUCTION_MONITORING
                    && dataset.purpose() != DatasetPurpose.SCREENING)
                .switchIfEmpty(Mono.error(failure(
                    UNPROCESSABLE_ENTITY,
                    "PUSH_DATASET_HELD_OUT_REQUIRES_TRUSTED_EXECUTION"
                )))
                .flatMap(ignored -> datasets.freezeQualityRun(new FreezeQualityRunCommand(
                    runId, projectId, datasetId, valid.evaluatorCode().trim(),
                    valid.evaluatorVersion().trim(), digest, valid.predictions(),
                    actor(identity), clock.instant()
                ))))
            .flatMap(frozen -> datasets.loadQualityExamples(
                    projectId, datasetId, valid.evaluatorCode().trim()
                ).collectList()
                .filter(examples -> !examples.isEmpty())
                .switchIfEmpty(Mono.error(failure(UNPROCESSABLE_ENTITY, "PUSH_DATASET_NO_LABELED_ITEMS")))
                .map(examples -> calculate(frozen.purpose(), examples, valid.predictions()))
                .flatMap(calculation -> {
                    var completedAt = clock.instant();
                    return datasets.completeQualityRun(runId, calculation.metrics(), completedAt)
                        .thenReturn(new QualityRun(
                            runId, datasetId, frozen.datasetRevision(),
                            valid.evaluatorCode().trim(), valid.evaluatorVersion().trim(),
                            digest, calculation.metrics(), calculation.errors(),
                            calculation.oracleRedacted(), frozen.createdAt(), completedAt
                        ));
                })
                .onErrorResume(error -> datasets.failQualityRun(
                        runId,
                        failureCode(error),
                        clock.instant()
                    )
                    .onErrorResume(ignored -> Mono.empty())
                    .then(Mono.error(error))))
            .onErrorMap(IllegalArgumentException.class, error -> failure(BAD_REQUEST, error.getMessage()))
            .onErrorMap(IllegalStateException.class, error -> failure(CONFLICT, error.getMessage()));
    }

    private PushDatasetQualityCalculator.Calculation calculate(
        DatasetPurpose purpose,
        List<QualityExample> examples,
        List<Prediction> predictions
    ) {
        try {
            return calculator.calculate(purpose, examples, predictions);
        } catch (IllegalArgumentException error) {
            throw failure(BAD_REQUEST, error.getMessage());
        }
    }

    private Mono<PushActor> authorize(UUID projectId, String permission) {
        Objects.requireNonNull(projectId, "projectId");
        return projects.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(permission).thenReturn(identity));
    }

    private Mono<Dataset> requireDataset(UUID projectId, UUID datasetId) {
        if (datasetId == null) return Mono.error(failure(NOT_FOUND, "PUSH_DATASET_NOT_FOUND"));
        return datasets.findDataset(projectId, datasetId)
            .filter(PushDatasetService::externallyVisible)
            .switchIfEmpty(Mono.error(failure(NOT_FOUND, "PUSH_DATASET_NOT_FOUND")));
    }

    private Mono<DatasetItem> requireItem(UUID projectId, UUID datasetId, UUID itemId) {
        if (itemId == null) return Mono.error(failure(NOT_FOUND, "PUSH_DATASET_ITEM_NOT_FOUND"));
        return datasets.findItem(projectId, datasetId, itemId)
            .switchIfEmpty(Mono.error(failure(NOT_FOUND, "PUSH_DATASET_ITEM_NOT_FOUND")));
    }

    private static DatasetItem visible(Dataset dataset, DatasetItem item) {
        // Dataset values are configurable in the canonical UI for every
        // purpose, including Golden/HELD_OUT. The oracle is never sent to the
        // evaluated model, but it is no longer masked from an authorized
        // project editor.
        return item;
    }

    private static CreateDatasetRequest validate(CreateDatasetRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.purpose() == null) throw failure(BAD_REQUEST, "PUSH_DATASET_PURPOSE_REQUIRED");
        if (request.purpose() == DatasetPurpose.SCREENING) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_SCREENING_IS_SERVER_OWNED");
        }
        return new CreateDatasetRequest(
            required(request.name(), 160, "PUSH_DATASET_NAME_INVALID"),
            limited(request.description(), 2000, "PUSH_DATASET_DESCRIPTION_INVALID"),
            request.purpose()
        );
    }

    private static boolean externallyVisible(Dataset dataset) {
        return dataset.purpose() != DatasetPurpose.SCREENING;
    }

    private static CreateItemRequest validate(CreateItemRequest request) {
        Objects.requireNonNull(request, "request");
        validateInput(request.input());
        return new CreateItemRequest(
            required(request.name(), 160, "PUSH_DATASET_ITEM_NAME_INVALID"),
            request.input(), validateOracle(request.oracle()),
            request.labelStatus() == null ? LabelStatus.LABELED : request.labelStatus()
        );
    }

    private static PushInput validateInput(DatasetInput input) {
        if (input == null) throw failure(BAD_REQUEST, "PUSH_DATASET_INPUT_REQUIRED");
        String insightTitle = optional(
            input.insightTitle(),
            32_768,
            "PUSH_DATASET_INSIGHT_TITLE_INVALID"
        );
        String insightDescription = optional(
            input.insightDescription(),
            32_768,
            "PUSH_DATASET_INSIGHT_DESCRIPTION_INVALID"
        );
        if ((insightTitle == null) != (insightDescription == null)) {
            throw failure(
                BAD_REQUEST,
                "PUSH_DATASET_INSIGHT_PAIR_REQUIRED"
            );
        }
        return new PushInput(
            required(input.title(), 32_768, "PUSH_DATASET_TITLE_INVALID"),
            required(input.body(), 32_768, "PUSH_DATASET_BODY_INVALID"),
            "ru-RU",
            "PUSH",
            "PROMO",
            null,
            insightTitle,
            insightDescription,
            null, null, null, null
        );
    }

    private static Oracle validateOracle(Oracle oracle) {
        if (oracle == null || oracle.overallVerdict() == null
            || oracle.overallVerdict() == Decision.ABSTAIN) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_ORACLE_INVALID");
        }
        if (oracle.evaluatorExpectations().size() > 1) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_EXPECTATION_CARDINALITY_INVALID");
        }
        oracle.evaluatorExpectations().forEach((code, expectation) -> {
            stableEvaluatorCode(code);
            if (expectation == null || expectation.decision() == null
                || expectation.decision() == Decision.ABSTAIN) {
                throw failure(BAD_REQUEST, "PUSH_DATASET_EXPECTATION_INVALID");
            }
            if (expectation.minimumScore() != null && (expectation.minimumScore() < 0 || expectation.minimumScore() > 1)
                || expectation.maximumScore() != null && (expectation.maximumScore() < 0 || expectation.maximumScore() > 1)
                || expectation.minimumScore() != null && expectation.maximumScore() != null
                && expectation.minimumScore() > expectation.maximumScore()) {
                throw failure(BAD_REQUEST, "PUSH_DATASET_EXPECTED_SCORE_INVALID");
            }
            validateFindingCodes(
                expectation.findingCodes(), "PUSH_DATASET_EXPECTED_FINDING_CODE_INVALID"
            );
        });
        return oracle;
    }

    private static CalculateQualityRequest validate(CalculateQualityRequest request) {
        Objects.requireNonNull(request, "request");
        String code = stableEvaluatorCode(request.evaluatorCode());
        String version = required(request.evaluatorVersion(), 120, "PUSH_DATASET_EVALUATOR_VERSION_INVALID");
        if (request.predictions().isEmpty() || request.predictions().size() > 10_000) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_PREDICTIONS_INVALID");
        }
        Set<UUID> itemIds = new HashSet<>();
        for (Prediction prediction : request.predictions()) {
            if (prediction == null || prediction.itemId() == null || prediction.decision() == null
                || prediction.score() != null && (prediction.score() < 0 || prediction.score() > 1)) {
                throw failure(BAD_REQUEST, "PUSH_DATASET_PREDICTION_INVALID");
            }
            if (!itemIds.add(prediction.itemId())) {
                throw failure(BAD_REQUEST, "PUSH_DATASET_PREDICTION_DUPLICATE");
            }
            validateFindingCodes(
                prediction.findingCodes(), "PUSH_DATASET_PREDICTION_FINDING_CODE_INVALID"
            );
        }
        return new CalculateQualityRequest(code, version, request.predictions());
    }

    private Mono<Dataset> auditDataset(Dataset dataset, Operation operation) {
        return audit.write(new DatasetMutation(
            dataset.projectId(), dataset.id(), dataset.purpose(), dataset.status(),
            dataset.revision(), operation, dataset.updatedAt()
        )).thenReturn(dataset);
    }

    private Mono<DatasetItem> auditItem(DatasetItem item, Operation operation) {
        return audit.write(new ItemMutation(
            item.projectId(), item.datasetId(), item.id(), item.labelStatus(), item.lifecycle(),
            item.revision(), operation, item.updatedAt()
        )).thenReturn(item);
    }

    private <T> Mono<T> inTransaction(Mono<T> work) {
        return transactions.transactional(work);
    }

    private String digest(Object value) {
        try {
            byte[] bytes = canonicalMapper.writeValueAsString(value).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception error) {
            throw new IllegalStateException("Could not fingerprint predictions", error);
        }
    }

    private static long revision(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank())
            throw failure(PRECONDITION_REQUIRED, "PUSH_DATASET_IF_MATCH_REQUIRED");
        Matcher matcher = ETAG.matcher(ifMatch.trim());
        if (!matcher.matches()) throw failure(PRECONDITION_FAILED, "PUSH_DATASET_IF_MATCH_INVALID");
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException error) {
            throw failure(PRECONDITION_FAILED, "PUSH_DATASET_IF_MATCH_INVALID");
        }
    }

    private static String required(String value, int max, String code) {
        String result = clean(value);
        if (result.isEmpty() || result.length() > max || result.codePoints().anyMatch(Character::isISOControl)) {
            throw failure(BAD_REQUEST, code);
        }
        return result;
    }

    private static String stableEvaluatorCode(String value) {
        try {
            return com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
                .evaluatorCode(value);
        } catch (IllegalArgumentException error) {
            throw failure(BAD_REQUEST, "PUSH_DATASET_EVALUATOR_CODE_INVALID");
        }
    }

    private static void validateFindingCodes(List<String> findingCodes, String failureCode) {
        Set<String> uniqueCodes = new HashSet<>();
        for (String findingCode : findingCodes) {
            if (findingCode == null || !FINDING_CODE.matcher(findingCode).matches()
                || !uniqueCodes.add(findingCode)) {
                throw failure(BAD_REQUEST, failureCode);
            }
        }
    }

    private static String limited(String value, int max, String code) {
        String result = clean(value);
        if (result.length() > max || result.codePoints().anyMatch(Character::isISOControl)) {
            throw failure(BAD_REQUEST, code);
        }
        return result;
    }

    private static String optional(String value, int max, String code) {
        String result = limited(value, max, code);
        return result.isEmpty() ? null : result;
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static String actor(PushActor identity) {
        Function<String, Boolean> present = value -> value != null && !value.isBlank();
        if (present.apply(identity.userId())) return identity.userId().trim();
        if (present.apply(identity.username().orElse(null))) return identity.username().orElse(null).trim();
        throw failure(UNAUTHORIZED, "AUTHENTICATED_ACTOR_REQUIRED");
    }

    private static PushQualityFailure failure(PushQualityFailure.FailureKind kind, String code) {
        return new PushQualityFailure(kind, code == null || code.isBlank() ? "PUSH_DATASET_OPERATION_FAILED" : code);
    }

    private static String failureCode(Throwable error) {
        String code = error.getMessage();
        if (code == null || code.isBlank() || code.length() > 120) {
            return "PUSH_DATASET_QUALITY_CALCULATION_FAILED";
        }
        return code;
    }
}
