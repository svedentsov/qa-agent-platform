package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

/** Сквозной J7 без зависимости от реализаций отдельных источников и механизма готовности к слиянию. */
public final class ReleaseGateService {

    private final List<ReleaseEvidencePort> evidencePorts;
    private final ReleaseGateReviewVerifier reviewVerifier;
    private final ReleaseExceptionVerifier exceptionVerifier;
    private final ReleaseGateRepository repository;
    private final ReleaseHashing hashing;
    private final ReleaseGatePolicy policy;
    private final ReleaseIntegrity integrity;

    public ReleaseGateService(
        List<ReleaseEvidencePort> evidencePorts,
        ReleaseGateReviewVerifier reviewVerifier,
        ReleaseExceptionVerifier exceptionVerifier,
        ReleaseGateRepository repository,
        ReleaseHashing hashing
    ) {
        this.evidencePorts = requirePorts(evidencePorts);
        this.reviewVerifier = Objects.requireNonNull(reviewVerifier, "reviewVerifier");
        this.exceptionVerifier = Objects.requireNonNull(exceptionVerifier, "exceptionVerifier");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.hashing = Objects.requireNonNull(hashing, "hashing");
        this.policy = new ReleaseGatePolicy(hashing);
        this.integrity = new ReleaseIntegrity(hashing);
    }

    public Mono<ReleaseGateAssessment> assess(AssessCommand command) {
        AssessCommand value = Objects.requireNonNull(command, "command");
        EvidenceQuery draft = new EvidenceQuery(
            value.scope(), value.asOf(), value.policyVersion(), ZERO_SHA256);
        EvidenceQuery query = new EvidenceQuery(
            draft.scope(), draft.asOf(), draft.policyVersion(), hashing.queryHash(draft));
        integrity.requireQuery(query);
        return Flux.fromIterable(evidencePorts)
            .concatMap(port -> safeRead(port, query))
            .collectList()
            .map(reads -> {
                ReleaseEvidenceSnapshot snapshot = policy.snapshot(value, reads);
                ReleaseGateDecision decision = policy.decide(value.decisionId(), snapshot);
                ReleaseGateAssessment assessment = new ReleaseGateAssessment(snapshot, decision);
                integrity.requireAssessment(assessment);
                return assessment;
            })
            .flatMap(expected -> repository.appendAssessment(expected)
                .switchIfEmpty(storageError("Снимок и решение не были сохранены"))
                .map(stored -> requireSame(expected, stored, "Хранилище вернуло другое решение")));
    }

    public Mono<VerifiedDecisionReview> review(
        ReleaseGateAssessment assessment,
        DecisionReviewClaim claim
    ) {
        ReleaseGateAssessment value = Objects.requireNonNull(assessment, "assessment");
        DecisionReviewClaim reviewClaim = Objects.requireNonNull(claim, "claim");
        integrity.requireAssessment(value);
        return reviewVerifier.verify(value.decision(), reviewClaim)
            .switchIfEmpty(Mono.error(new ReleaseGateException(
                ReleaseFailureCode.REVIEW_MISSING,
                "Сервер не подтвердил обзор решения QA lead")))
            .map(verified -> {
                integrity.requireReview(value.decision(), reviewClaim, verified);
                return verified;
            })
            .flatMap(expected -> repository.appendReview(expected)
                .switchIfEmpty(storageError("Обзор решения не был сохранён"))
                .map(stored -> requireSame(expected, stored, "Хранилище вернуло другой обзор")));
    }

    public Mono<VerifiedReleaseException> authorizeException(
        ReleaseGateAssessment assessment,
        ReleaseExceptionClaim claim
    ) {
        ReleaseGateAssessment value = Objects.requireNonNull(assessment, "assessment");
        ReleaseExceptionClaim exceptionClaim = Objects.requireNonNull(claim, "claim");
        integrity.requireAssessment(value);
        policy.requireExceptionAllowed(value.snapshot(), value.decision(), exceptionClaim.request());
        return exceptionVerifier.verify(value.snapshot(), value.decision(), exceptionClaim)
            .switchIfEmpty(Mono.error(new ReleaseGateException(
                ReleaseFailureCode.EXCEPTION_SIGNATURE_MISSING,
                "Сервер не подтвердил временное разрешение")))
            .map(verified -> {
                integrity.requireException(
                    value.snapshot(), value.decision(), exceptionClaim, verified);
                return verified;
            })
            .flatMap(expected -> repository.appendException(expected)
                .switchIfEmpty(storageError("Временное разрешение не было сохранено"))
                .map(stored -> requireSame(
                    expected, stored, "Хранилище вернуло другое временное разрешение")));
    }

    private Mono<EvidenceReadResult> safeRead(ReleaseEvidencePort port, EvidenceQuery query) {
        JourneySource expected = port.source();
        EvidenceReadResult unavailable = EvidenceReadResult.unavailable(expected, query.asOf());
        return Mono.defer(() -> {
            Mono<EvidenceReadResult> read = port.read(query);
            if (read == null) {
                return Mono.just(unavailable);
            }
            return read
                .switchIfEmpty(Mono.just(EvidenceReadResult.missing(expected, query.asOf())))
                .map(result -> result.source() == expected ? result : unavailable);
        }).onErrorReturn(unavailable);
    }

    private List<ReleaseEvidencePort> requirePorts(List<ReleaseEvidencePort> supplied) {
        List<ReleaseEvidencePort> ports = List.copyOf(supplied == null ? List.of() : supplied);
        if (ports.stream().anyMatch(Objects::isNull)) {
            throw new ReleaseGateException(
                ReleaseFailureCode.PORT_SET_INVALID, "Набор источников содержит пустой порт");
        }
        Set<JourneySource> sources = new HashSet<>();
        for (ReleaseEvidencePort port : ports) {
            if (port.source() == null || !sources.add(port.source())) {
                throw new ReleaseGateException(
                    ReleaseFailureCode.PORT_SET_INVALID, "Каждый источник должен быть задан ровно один раз");
            }
        }
        if (!sources.equals(EnumSet.allOf(JourneySource.class))) {
            throw new ReleaseGateException(
                ReleaseFailureCode.PORT_SET_INVALID, "Нужны все пять поддерживаемых нейтральных источников");
        }
        List<ReleaseEvidencePort> sorted = new ArrayList<>(ports);
        sorted.sort(Comparator.comparing(port -> port.source().name()));
        return List.copyOf(sorted);
    }

    private <T> T requireSame(T expected, T stored, String message) {
        if (!Objects.equals(expected, stored)) {
            throw new ReleaseGateException(ReleaseFailureCode.STORAGE_REJECTED, message);
        }
        return stored;
    }

    private <T> Mono<T> storageError(String message) {
        return Mono.error(new ReleaseGateException(ReleaseFailureCode.STORAGE_REJECTED, message));
    }
}
