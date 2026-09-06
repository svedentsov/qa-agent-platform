package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import com.svedentsov.qa.pushquality.application.PushEvaluatorForecastPort.Population;
import com.svedentsov.qa.pushquality.application.PushEvaluatorForecastPort.Price;
import com.svedentsov.qa.pushquality.application.PushEvaluatorForecastPort.Source;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort.StoredGlobalEvaluatorVersion;
import com.svedentsov.qa.pushquality.application.PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import com.svedentsov.qa.pushquality.application.port.artifact.PushArtifactStorePort;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.DraftStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts.ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.*;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorForecastContracts.*;

/**
 * Prospective input-only projection: deliberately has no probe, dispatch, reservation or evidence writer.
 */
@Service
public final class PushEvaluatorForecastService {
    private static final Encoding ENCODING = Encodings.newDefaultEncodingRegistry().getEncoding(EncodingType.O200K_BASE);
    private static final UUID ESTIMATE_ENVELOPE_ID = new UUID(0, 1);
    private final PushProjectScopeAuthorizer projects;
    private final PushPermissionPort permissions;
    private final PushProfileDraftPort drafts;
    private final PushGlobalEvaluatorPort versions;
    private final PushEvaluatorSavedVersionMaterialFactory materials;
    private final PushEvaluatorForecastPort population;
    private final PushArtifactStorePort artifacts;
    private final PushEvaluatorProjectReferenceResolver references;
    private final PushConfigurableEvaluatorSelector selector;
    private final PushSemanticPromptEnvelopeFactory envelopes;
    private final ObjectMapper mapper;

    public PushEvaluatorForecastService(PushProjectScopeAuthorizer projects, PushPermissionPort permissions,
                                        PushProfileDraftPort drafts, PushGlobalEvaluatorPort versions, PushEvaluatorSavedVersionMaterialFactory materials,
                                        PushEvaluatorForecastPort population, PushArtifactStorePort artifacts, PushEvaluatorProjectReferenceResolver references,
                                        PushConfigurableEvaluatorSelector selector, PushSemanticPromptEnvelopeFactory envelopes, ObjectMapper mapper) {
        this.projects = projects;
        this.permissions = permissions;
        this.drafts = drafts;
        this.versions = versions;
        this.materials = materials;
        this.population = population;
        this.artifacts = artifacts;
        this.references = references;
        this.selector = selector;
        this.envelopes = envelopes;
        this.mapper = mapper;
    }

    public Mono<Forecast> forecast(UUID projectId, String code, UUID versionId, UUID draftId, long revision,
                                   Instant from, Instant to, int limit) {
        return Mono.defer(() -> {
            Instant asOf = Instant.now();
            if (projectId == null || versionId == null || draftId == null || code == null
                || !code.matches("[A-Z][A-Z0-9_]{0,119}") || revision < 1 || from == null || to == null
                || !from.isBefore(to) || Duration.between(from, to).compareTo(Duration.ofDays(90)) > 0
                || from.isAfter(asOf) || to.isAfter(asOf.plus(Duration.ofDays(1))) || limit < 1 || limit > MAX_SAMPLE) {
                return Mono.error(failure(BAD_REQUEST, "FORECAST_SELECTION_INVALID"));
            }
            return authorize(projectId).then(Mono.defer(() -> exactDraft(projectId, draftId, revision))).flatMap(draft -> {
                var selected = draft.form().evaluatorBindings().stream()
                    .filter(value -> code.equals(value.evaluatorCode()) && versionId.equals(value.evaluatorVersionId())).toList();
                if (selected.size() != 1) return Mono.error(failure(NOT_FOUND, "FORECAST_EXACT_VERSION_NOT_FOUND"));
                var binding = selected.getFirst();
                return versions.findVersion(code, versionId)
                    .filter(version -> code.equals(version.definition().evaluatorCode()) && versionId.equals(version.versionId()))
                    .switchIfEmpty(Mono.error(failure(NOT_FOUND, "FORECAST_EXACT_VERSION_NOT_FOUND")))
                    .flatMap(version -> materials.freeze(projectId, version, binding.referenceBindings(), binding.referenceEntryBindings())
                        .onErrorMap(IllegalArgumentException.class, error -> failure(UNPROCESSABLE_ENTITY, "FORECAST_CONFIGURATION_UNAVAILABLE"))
                        .onErrorMap(IllegalStateException.class, error -> failure(UNPROCESSABLE_ENTITY, "FORECAST_CONFIGURATION_UNAVAILABLE"))
                        .flatMap(material -> population.population(projectId, from, to, asOf, limit)
                            .flatMap(sample -> assess(material, version, sample).flatMap(rows ->
                                price(material, version, asOf).flatMap(price ->
                                    verifyUnchanged(projectId, draft, sample, from, to, limit)
                                        .thenReturn(view(draft, material, version, sample, rows, price, from, to)))))));
            });
        }).timeout(Duration.ofSeconds(30)).onErrorMap(java.util.concurrent.TimeoutException.class,
            error -> failure(SERVICE_UNAVAILABLE, "FORECAST_TIMED_OUT"));
    }

    private Mono<Void> authorize(UUID projectId) {
        return projects.requireProjectAccess(projectId).switchIfEmpty(Mono.error(failure(NOT_FOUND, "FORECAST_PROJECT_NOT_FOUND")))
            .flatMap(identity -> permissions.require(PROFILE_READ)).then();
    }

    private Mono<ProfileDraft> exactDraft(UUID projectId, UUID draftId, long revision) {
        return drafts.findDraft(projectId, draftId)
            .filter(draft -> projectId.equals(draft.projectId()) && draftId.equals(draft.id()))
            .switchIfEmpty(Mono.error(failure(NOT_FOUND, "FORECAST_PROFILE_DRAFT_NOT_FOUND")))
            .flatMap(draft -> draft.status() == DraftStatus.DRAFT && draft.revision() == revision ? Mono.just(draft)
                : Mono.error(failure(PRECONDITION_FAILED, "FORECAST_DRAFT_CHANGED")));
    }

    private Mono<Void> verifyUnchanged(UUID projectId, ProfileDraft before, Population sample, Instant from, Instant to, int limit) {
        return authorize(projectId).then(Mono.defer(() -> exactDraft(projectId, before.id(), before.revision())))
            .filter(after -> before.form().equals(after.form()) && before.profileFamilyId().equals(after.profileFamilyId()))
            .switchIfEmpty(Mono.error(failure(PRECONDITION_FAILED, "FORECAST_DRAFT_CHANGED")))
            .then(Mono.defer(() -> population.population(projectId, from, to, sample.asOf(), limit)))
            .filter(sample::equals)
            .switchIfEmpty(Mono.error(failure(PRECONDITION_FAILED, "FORECAST_SOURCE_CHANGED"))).then();
    }

    private Mono<List<Assessed>> assess(PushEvaluatorExecutionMaterial material, StoredGlobalEvaluatorVersion version, Population sample) {
        if (!material.projectId().equals(sample.projectId()) || sample.total() < sample.rows().size()
            || sample.rows().size() > MAX_SAMPLE || sample.rows().stream().map(Source::rowId).distinct().count() != sample.rows().size()) {
            return Mono.error(failure(UNPROCESSABLE_ENTITY, "FORECAST_SOURCE_SCOPE_INVALID"));
        }
        return references.resolveMaterialManifest(sample.projectId(), material).flatMap(before ->
            Flux.fromIterable(sample.rows()).concatMap(source -> {
                if (!source.available()) return Mono.just(Assessed.unknown("SOURCE_UNAVAILABLE"));
                return artifacts.readNormalizedRow(sample.projectId(), source.runId(), source.originRowId())
                    .filter(content -> source.contentHash().equals(PushContentFingerprints.normalizedContentHash(content)))
                    .map(content -> new SemanticContentItem("forecast:" + source.rowId(), source.contentHash(),
                        content.title(), content.description(), List.of(), List.of(), source.campaignContext(),
                        content.insightTitle(), content.insightDescription()))
                    .flatMap(content -> references.resolveMaterial(sample.projectId(), material, content)
                        .flatMap(resolved -> Mono.fromCallable(() -> assess(material, version, content, resolved))
                            .subscribeOn(Schedulers.boundedElastic())))
                    .switchIfEmpty(Mono.just(Assessed.unknown("SOURCE_UNAVAILABLE")))
                    .onErrorReturn(Assessed.unknown("SOURCE_OR_REFERENCE_UNAVAILABLE"));
            }).collectList().flatMap(rows -> references.resolveMaterialManifest(sample.projectId(), material)
                .filter(before::equals).switchIfEmpty(Mono.error(failure(PRECONDITION_FAILED, "FORECAST_REFERENCES_CHANGED")))
                .thenReturn(rows)));
    }

    private Assessed assess(PushEvaluatorExecutionMaterial material, StoredGlobalEvaluatorVersion version,
                            SemanticContentItem content, PushEvaluatorProjectReferenceResolver.ResolvedReferences resolved) {
        var binding = material.bindings().getFirst();
        var input = PushEvaluatorInputResolver.resolve(binding.executionConfiguration(), content, resolved);
        if (input.inputs().stream().anyMatch(value -> value.reason() == PushEvaluatorInputResolver.Reason.EXACT_REFERENCE_UNAVAILABLE)) {
            return Assessed.unknown("REFERENCE_UNAVAILABLE");
        }
        if (input.invocationState() != PushEvaluatorInputResolver.InvocationState.CALLABLE) {
            return switch (input.invocationState()) {
                case NOT_APPLICABLE, BLOCKED_REQUIRED, NO_EVIDENCE_WINDOWS ->
                    new Assessed("INELIGIBLE", input.invocationState().name(), null);
                default -> Assessed.unknown(input.invocationState().name());
            };
        }
        if (binding.executionConfiguration().mechanism() == ExecutionMechanism.DETERMINISTIC) {
            return new Assessed("APPLICABLE", "NONE", 0L);
        }
        try {
            var calls = selector.selectMaterial(material, content, resolved).calls();
            if (calls.size() != 1) return new Assessed("APPLICABLE", "TOKEN_ESTIMATE_UNAVAILABLE", null);
            var instruction = new ProfileTaskInstruction(binding.taskType(), binding.promptVersion(), version.compiledPrompt(),
                null, version.promptDigest(), version.modelConfiguration());
            var envelope = envelopes.create(ESTIMATE_ENVELOPE_ID, calls.getFirst(), instruction);
            long tokens = 256L + ENCODING.countTokens(envelope.systemMessage()) + ENCODING.countTokens(envelope.userMessage())
                + ENCODING.countTokens(envelope.responseFormat().schema().toString());
            return new Assessed("APPLICABLE", "NONE", tokens);
        } catch (IllegalArgumentException | IllegalStateException unavailable) {
            return new Assessed("APPLICABLE", "TOKEN_ESTIMATE_UNAVAILABLE", null);
        }
    }

    private Mono<java.util.Optional<Price>> price(PushEvaluatorExecutionMaterial material, StoredGlobalEvaluatorVersion version, Instant asOf) {
        var binding = material.bindings().getFirst();
        if (binding.executionConfiguration().mechanism() == ExecutionMechanism.DETERMINISTIC)
            return Mono.just(java.util.Optional.empty());
        var inference = PushSemanticResolvedInferenceManifest.resolve(binding.taskType(), version.modelConfiguration());
        return population.price(inference.provider().name(), inference.modelName(), "USD", asOf)
            .map(java.util.Optional::of).defaultIfEmpty(java.util.Optional.empty());
    }

    private Forecast view(ProfileDraft draft, PushEvaluatorExecutionMaterial material, StoredGlobalEvaluatorVersion version,
                          Population sample, List<Assessed> rows, java.util.Optional<Price> price, Instant from, Instant to) {
        var binding = material.bindings().getFirst();
        boolean llm = binding.executionConfiguration().mechanism() == ExecutionMechanism.LLM;
        int applicable = (int) rows.stream().filter(row -> row.state().equals("APPLICABLE")).count();
        int ineligible = (int) rows.stream().filter(row -> row.state().equals("INELIGIBLE")).count();
        int unknown = rows.size() - applicable - ineligible;
        long unscanned = sample.total() - rows.size();
        int estimated = (int) rows.stream().filter(row -> row.state().equals("APPLICABLE") && row.inputTokens() != null).count();
        int tokenUnknown = applicable - estimated;
        long input = rows.stream().filter(row -> row.inputTokens() != null).mapToLong(Assessed::inputTokens).sum();
        long outputMax = llm ? (long) estimated * version.modelConfiguration().maxOutputTokens() : 0;
        String state = sample.total() == 0 ? "NO_DATA" : unknown > 0 || unscanned > 0 ? "PARTIAL"
                                                         : applicable == 0 ? "ZERO_COVERAGE" : "READY";
        var reasons = new TreeMap<String, Integer>();
        rows.stream().filter(row -> !row.reason().equals("NONE")).forEach(row -> reasons.merge(row.reason(), 1, Integer::sum));
        var coverage = new Coverage(sample.total(), rows.size(), applicable, ineligible, unknown, unscanned, unscanned > 0,
            percent(applicable, sample.total()), percent(applicable + unknown + unscanned, sample.total()), state);
        var tokens = new Tokens(llm && tokenUnknown > 0 ? null : input, llm && tokenUnknown > 0 ? null : 0L,
            llm && tokenUnknown > 0 ? null : outputMax, estimated, tokenUnknown,
            llm ? "O200K_ENVELOPE_PLUS_256_OUTPUT_0_TO_CONFIGURED_MAX" : "NO_MODEL_CALL");
        String populationHash = digest(sample.rows());
        var selection = new Selection(draft.projectId(), binding.evaluatorCode(), version.versionId(), version.version(), draft.id(),
            draft.profileFamilyId(), draft.revision(), digest(List.of(draft.form(), PushEvaluatorTestDependencies.materialFingerprint(material))),
            version.promptDigest(), llm ? PushSemanticTaskRuntimePolicy.VERSION : "DETERMINISTIC",
            binding.executionConfiguration().inputs().stream()
                .filter(inputVariable -> inputVariable.source() == com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource.PROJECT_REFERENCE)
                .map(inputVariable -> new Reference(inputVariable.referenceType().name(), inputVariable.referenceVersionId(), inputVariable.referenceEntryIds()))
                .distinct().toList());
        Instant expires = sample.asOf().plus(Duration.ofMinutes(5));
        if (price.isPresent() && price.orElseThrow().effectiveUntil() != null && price.orElseThrow().effectiveUntil().isBefore(expires))
            expires = price.orElseThrow().effectiveUntil();
        return new Forecast(VERSION, selection, from, to, sample.asOf(), expires, populationHash,
            coverage, new Calls(binding.executionConfiguration().mechanism().name(), applicable, llm ? applicable : 0,
            "SCANNED_APPLICABLE_ROWS_INDEPENDENT_CALL_UPPER_BOUND", false, false), tokens,
            cost(llm, applicable, tokenUnknown, input, outputMax, price, version),
            reasons.entrySet().stream().map(entry -> new ReasonCount(entry.getKey(), entry.getValue())).toList(),
            List.of("HISTORICAL_INPUTS_REEVALUATED_WITH_SELECTED_DRAFT", "ORIGINAL_OPERATIONAL_ROWS_ONLY",
                "NO_EXTRAPOLATION_TO_UNSCANNED_ROWS", "NO_PROVIDER_AVAILABILITY_PROBE", "NO_RETRY_OR_CACHE_PREDICTION",
                "NOT_PUBLICATION_READINESS_EVIDENCE", "PRICE_CURRENCY_USD", "CONFIGURATION_EXPIRES_AFTER_FIVE_MINUTES",
                "NORMALIZED_INPUTS_WITHOUT_RAW_CELL_PROVENANCE"),
            false, false, false);
    }

    private Cost cost(boolean llm, int applicable, int tokenUnknown, long input, long output,
                      java.util.Optional<Price> price, StoredGlobalEvaluatorVersion version) {
        String basis = "SCANNED_APPLICABLE_ROWS_ONLY";
        if (!llm)
            return new Cost("NO_MODEL_CALL", null, BigDecimal.ZERO, BigDecimal.ZERO, null, null, null, null, null, basis);
        var inference = PushSemanticResolvedInferenceManifest.resolve(
            com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            version.modelConfiguration());
        if (applicable == 0) return new Cost("NO_APPLICABLE_ROWS_IN_SAMPLE", "USD", null, null, null, null, null,
            inference.provider().name(), inference.modelName(), basis);
        if (price.isEmpty() || tokenUnknown > 0)
            return new Cost(price.isEmpty() ? "PRICE_UNAVAILABLE" : "TOKENS_UNAVAILABLE",
                "USD", null, null, price.map(Price::versionId).orElse(null), price.map(Price::effectiveFrom).orElse(null),
                price.map(Price::effectiveUntil).orElse(null), inference.provider().name(), inference.modelName(), basis);
        Price value = price.orElseThrow();
        BigDecimal minimum = value.inputPerMillion().multiply(BigDecimal.valueOf(input)).movePointLeft(6);
        BigDecimal maximum = minimum.add(value.outputPerMillion().multiply(BigDecimal.valueOf(output)).movePointLeft(6));
        return new Cost("ESTIMATED", value.currency(), minimum, maximum, value.versionId(), value.effectiveFrom(), value.effectiveUntil(),
            value.provider(), value.model(), basis);
    }

    private String digest(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(mapper.writer().with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).writeValueAsBytes(value)));
        } catch (Exception error) {
            throw new IllegalStateException("Forecast fingerprint unavailable", error);
        }
    }

    private static BigDecimal percent(long count, long total) {
        return total == 0 ? null : BigDecimal.valueOf(count).multiply(BigDecimal.valueOf(100))
            .divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP);
    }

    private static PushQualityFailure failure(PushQualityFailure.FailureKind kind, String code) {
        return new PushQualityFailure(kind, code);
    }

    private record Assessed(String state, String reason, Long inputTokens) {
        private static Assessed unknown(String reason) {
            return new Assessed("UNKNOWN", reason, null);
        }
    }
}
