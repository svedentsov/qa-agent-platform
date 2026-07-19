package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;

/**
 * Принимает прогон только после повторного чтения официальной записи и точной сверки.
 */
@Component
public final class DefectRunReceiptVerifier {

    public RunBinding binding(
        DataScope scope,
        RunPurpose purpose,
        String commitHash,
        List<String> testIds,
        String configurationHash,
        String sourceHash
    ) {
        RunBinding unhashed = new RunBinding(
            scope.scopeHash(),
            purpose,
            commitHash,
            DefectJourneyHashing.selectedTestSetHash(testIds),
            configurationHash,
            sourceHash,
            NO_HASH
        );
        return new RunBinding(
            unhashed.scopeHash(), unhashed.purpose(), unhashed.commitHash(),
            unhashed.selectedTestSetHash(), unhashed.configurationHash(), unhashed.sourceHash(),
            DefectJourneyHashing.runBindingHash(unhashed)
        );
    }

    public RunStartRequest request(
        UUID requestId,
        String idempotencyKey,
        RunBinding binding,
        List<String> orderedTestIds,
        RunExecutionSpec executionSpec,
        Instant requestedAt
    ) {
        if (!DefectJourneyHashing.runBindingHash(binding).equals(binding.bindingHash())
            || !DefectJourneyHashing.selectedTestSetHash(orderedTestIds)
            .equals(binding.selectedTestSetHash())) {
            throw mismatch("RUN_REQUEST_BINDING_INVALID");
        }
        return new RunStartRequest(
            requestId, idempotencyKey, binding, orderedTestIds,
            Objects.requireNonNull(executionSpec, "executionSpec"), requestedAt
        );
    }

    public VerifiedRunReceipt verifyExisting(
        UUID receiptId,
        DataScope scope,
        RunLocator expectedLocator,
        RunBinding expectedBinding,
        List<String> expectedTestIds,
        Instant requestedAt,
        AuthoritativeRun authoritative
    ) {
        Objects.requireNonNull(authoritative, "authoritative");
        if (!expectedLocator.equals(authoritative.locator())) {
            throw mismatch("RUN_IDENTITY_MISMATCH");
        }
        requireBinding(scope, expectedBinding, expectedTestIds, authoritative);
        if (authoritative.fetchedAt().isBefore(requestedAt)) {
            throw mismatch("RUN_OFFICIAL_READ_IS_STALE");
        }
        requireEvidenceAndOutcome(scope, authoritative);
        VerifiedRunReceipt unhashed = new VerifiedRunReceipt(
            receiptId,
            authoritative.locator(),
            authoritative.binding(),
            authoritative.executedTestIds(),
            authoritative.observations(),
            authoritative.outcome(),
            authoritative.exitCode(),
            authoritative.resultDigest(),
            authoritative.evidence(),
            authoritative.startedAt(),
            authoritative.finishedAt(),
            authoritative.fetchedAt(),
            NO_HASH
        );
        return withHash(unhashed);
    }

    public VerifiedRunReceipt verifyStarted(
        UUID receiptId,
        DataScope scope,
        RunStartRequest request,
        RunStartHandle handle,
        AuthoritativeRun authoritative
    ) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(handle, "handle");
        if (!handle.requestBindingHash().equals(request.binding().bindingHash())
            || handle.acceptedAt().isBefore(request.requestedAt())) {
            throw mismatch("RUN_START_HANDLE_BINDING_INVALID");
        }
        boolean completedSelection = "platform-tms-completed-selection"
            .equals(handle.locator().provider());
        boolean invalidTimeline = completedSelection
            ? authoritative.finishedAt().isAfter(handle.acceptedAt())
            : authoritative.startedAt().isBefore(handle.acceptedAt());
        if (!handle.locator().equals(authoritative.locator()) || invalidTimeline) {
            throw mismatch("RUN_STARTED_IDENTITY_INVALID");
        }
        return verifyExisting(
            receiptId,
            scope,
            handle.locator(),
            request.binding(),
            request.orderedTestIds(),
            request.requestedAt(),
            authoritative
        );
    }

    private void requireBinding(
        DataScope scope,
        RunBinding expected,
        List<String> expectedTestIds,
        AuthoritativeRun authoritative
    ) {
        if (!expected.scopeHash().equals(scope.scopeHash())
            || !DefectJourneyHashing.runBindingHash(expected).equals(expected.bindingHash())
            || !expected.equals(authoritative.binding())) {
            throw mismatch("RUN_AUTHORITATIVE_BINDING_MISMATCH");
        }
        String expectedSetHash = DefectJourneyHashing.selectedTestSetHash(expectedTestIds);
        String executedSetHash = DefectJourneyHashing.selectedTestSetHash(authoritative.executedTestIds());
        if (!expectedSetHash.equals(expected.selectedTestSetHash())
            || !executedSetHash.equals(expectedSetHash)) {
            throw mismatch("RUN_EXECUTED_TEST_SET_MISMATCH");
        }
        Set<String> executed = new HashSet<>(authoritative.executedTestIds());
        Set<String> observed = new HashSet<>();
        for (TestObservation observation : authoritative.observations()) {
            if (!executed.contains(observation.testId())) {
                throw mismatch("RUN_OBSERVATION_OUTSIDE_TEST_SET");
            }
            observed.add(observation.testId());
        }
        if (!observed.containsAll(executed)) {
            throw mismatch("RUN_OBSERVATION_SET_INCOMPLETE");
        }
    }

    private void requireEvidenceAndOutcome(DataScope scope, AuthoritativeRun run) {
        String scopeHash = scope.scopeHash();
        boolean officialEvidence = run.evidence().stream().anyMatch(item -> item.verified()
            && item.scopeHash().equals(scopeHash)
            && item.kind() == EvidenceKind.RUN_RESULT
            && item.contentHash().equals(run.resultDigest())
            && !item.observedAt().isBefore(run.finishedAt()));
        if (!officialEvidence || run.evidence().stream().anyMatch(item -> !item.scopeHash().equals(scopeHash))) {
            throw mismatch("RUN_RESULT_EVIDENCE_INVALID");
        }
        for (TestObservation observation : run.observations()) {
            if (observation.evidence().stream().anyMatch(item -> !item.scopeHash().equals(scopeHash))) {
                throw mismatch("RUN_OBSERVATION_SCOPE_MISMATCH");
            }
            if (observation.outcome() == TestOutcome.FAILED
                && observation.evidence().stream().noneMatch(item -> item.verified()
                && item.kind() == EvidenceKind.FAILURE_LOG
                && item.scopeHash().equals(scopeHash)
                && !item.observedAt().isAfter(run.fetchedAt()))) {
                throw mismatch("RUN_FAILURE_EVIDENCE_MISSING");
            }
        }
        boolean hasFailure = run.observations().stream().anyMatch(item -> item.outcome() == TestOutcome.FAILED);
        boolean everyTestPassed = run.executedTestIds().stream().allMatch(testId ->
            run.observations().stream().anyMatch(item -> item.testId().equals(testId)
                && item.outcome() == TestOutcome.PASSED)
        );
        if ((run.outcome() == RunOutcome.PASSED && (hasFailure || !everyTestPassed))
            || (run.outcome() == RunOutcome.FAILED && !hasFailure)) {
            throw mismatch("RUN_OUTCOME_SEMANTICS_INVALID");
        }
    }

    private VerifiedRunReceipt withHash(VerifiedRunReceipt value) {
        return new VerifiedRunReceipt(
            value.receiptId(), value.locator(), value.binding(), value.executedTestIds(),
            value.observations(), value.outcome(), value.exitCode(), value.resultDigest(),
            value.evidence(), value.startedAt(), value.finishedAt(), value.verifiedAt(),
            DefectJourneyHashing.runReceiptHash(value)
        );
    }

    private IllegalStateException mismatch(String code) {
        return new IllegalStateException(code);
    }
}
