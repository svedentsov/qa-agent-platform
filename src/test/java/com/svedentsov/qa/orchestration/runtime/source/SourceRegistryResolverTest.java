package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceRegistryResolverTest {

    private static final Instant BASE = Instant.parse("2026-07-09T12:00:00Z");
    private static final UUID SESSION = id("session");
    private static final UUID OTHER_SESSION = id("other-session");
    private static final UUID BRANCH = id("branch");
    private static final UUID OTHER_BRANCH = id("other-branch");
    private static final String OWNER = "alice-id";
    private static final RequestIdentity ALICE = new RequestIdentity(
            "alice@example.test",
            OWNER,
            List.of(),
            List.of(),
            List.of(),
            List.of()
    );

    private final SourceRegistryResolver resolver = new SourceRegistryResolver();

    @Test
    void explicitSourceAndVersionBeatNameAndBranchAndKeepPinnedVersion() {
        AgentSourceVersionRecord oldVersion = readyVersion("alpha-v1", "alpha", 1);
        AgentSourceVersionRecord currentVersion = readyVersion("alpha-v2", "alpha", 2);
        AgentSourceRecord alpha = source(
                "alpha",
                OWNER,
                currentVersion.versionId(),
                List.of("alpha.txt"),
                null
        );
        AgentSourceVersionRecord betaVersion = readyVersion("beta-v1", "beta", 1);
        AgentSourceRecord beta = source("beta", OWNER, betaVersion.versionId(), List.of("target.txt"), null);
        AgentSourceBindingRecord oldAlphaBinding = binding(
                "alpha-old",
                SESSION,
                BRANCH,
                alpha,
                oldVersion,
                true,
                BASE,
                BASE.plusSeconds(1),
                OWNER
        );
        AgentSourceBindingRecord currentAlphaBinding = binding(
                "alpha-current",
                SESSION,
                BRANCH,
                alpha,
                currentVersion,
                true,
                BASE.plusSeconds(2),
                BASE.plusSeconds(2),
                OWNER
        );
        AgentSourceBindingRecord latestBeta = binding(
                "beta",
                SESSION,
                BRANCH,
                beta,
                betaVersion,
                true,
                BASE.plusSeconds(3),
                BASE.plusSeconds(3),
                OWNER
        );

        ResolvedSource result = resolver.resolve(
                request(alpha.sourceId(), oldVersion.versionId(), "target.txt"),
                ALICE,
                List.of(alpha, beta),
                List.of(oldVersion, currentVersion, betaVersion),
                List.of(currentAlphaBinding, latestBeta, oldAlphaBinding)
        );

        assertThat(result.source().sourceId()).isEqualTo(alpha.sourceId());
        assertThat(result.version().versionId()).isEqualTo(oldVersion.versionId());
        assertThat(result.binding().bindingId()).isEqualTo(oldAlphaBinding.bindingId());
        assertThat(result.basis()).isEqualTo(SourceResolutionBasis.EXPLICIT);
        assertThat(result.handle().versionId()).isEqualTo(oldVersion.versionId());
    }

    @Test
    void sourceOnlyExplicitSelectionPrefersItsCurrentBoundVersion() {
        AgentSourceVersionRecord oldVersion = readyVersion("alpha-old", "alpha", 1);
        AgentSourceVersionRecord currentVersion = readyVersion("alpha-current", "alpha", 2);
        AgentSourceRecord source = source("alpha", OWNER, currentVersion.versionId(), List.of(), null);
        AgentSourceBindingRecord newerOldBinding = binding(
                "newer-old",
                SESSION,
                BRANCH,
                source,
                oldVersion,
                true,
                BASE.plusSeconds(2),
                BASE.plusSeconds(4),
                OWNER
        );
        AgentSourceBindingRecord olderCurrentBinding = binding(
                "older-current",
                SESSION,
                BRANCH,
                source,
                currentVersion,
                true,
                BASE,
                BASE.plusSeconds(1),
                OWNER
        );

        ResolvedSource result = resolver.resolve(
                request(source.sourceId(), null, null),
                ALICE,
                List.of(source),
                List.of(oldVersion, currentVersion),
                List.of(newerOldBinding, olderCurrentBinding)
        );

        assertThat(result.version().versionId()).isEqualTo(currentVersion.versionId());
    }

    @Test
    void sourceOnlyExplicitSelectionNeverFallsBackToOlderBoundVersion() {
        AgentSourceVersionRecord oldVersion = readyVersion("alpha-old", "alpha", 1);
        AgentSourceVersionRecord currentVersion = readyVersion("alpha-current", "alpha", 2);
        AgentSourceRecord source = source("alpha", OWNER, currentVersion.versionId(), List.of(), null);
        AgentSourceBindingRecord oldBinding = binding(
                "only-old",
                SESSION,
                BRANCH,
                source,
                oldVersion,
                true,
                BASE,
                BASE.plusSeconds(5),
                OWNER
        );

        assertFailure(
                SourceFailureCode.SOURCE_NOT_BOUND,
                () -> resolver.resolve(
                        request(source.sourceId(), null, null),
                        ALICE,
                        List.of(source),
                        List.of(oldVersion, currentVersion),
                        List.of(oldBinding)
                )
        );
    }

    @Test
    void exactUnicodeNormalizedAliasBeatsNewerBranchBinding() {
        AgentSourceVersionRecord targetVersion = readyVersion("target-v1", "target", 1);
        AgentSourceRecord target = source(
                "target",
                OWNER,
                targetVersion.versionId(),
                List.of("  Release\u3000Plan.PDF "),
                null
        );
        AgentSourceVersionRecord latestVersion = readyVersion("latest-v1", "latest", 1);
        AgentSourceRecord latest = source("latest", OWNER, latestVersion.versionId(), List.of("latest.pdf"), null);
        AgentSourceBindingRecord targetBinding = binding(
                "target",
                SESSION,
                BRANCH,
                target,
                targetVersion,
                true,
                BASE,
                BASE,
                OWNER
        );
        AgentSourceBindingRecord latestBinding = binding(
                "latest",
                SESSION,
                BRANCH,
                latest,
                latestVersion,
                true,
                BASE.plusSeconds(10),
                BASE.plusSeconds(10),
                OWNER
        );

        ResolvedSource result = resolver.resolve(
                request(null, null, "release plan.pdf"),
                ALICE,
                List.of(target, latest),
                List.of(targetVersion, latestVersion),
                List.of(latestBinding, targetBinding)
        );

        assertThat(result.source().sourceId()).isEqualTo(target.sourceId());
        assertThat(result.basis()).isEqualTo(SourceResolutionBasis.EXACT_NAME_OR_ALIAS);
    }

    @Test
    void exactNameMissFailsClosedInsteadOfSubstitutingLatestBranchSource() {
        Fixture latest = fixture("latest", OWNER, SESSION, BRANCH, BASE.plusSeconds(5));

        assertFailure(
                SourceFailureCode.SOURCE_NOT_BOUND,
                () -> resolver.resolve(
                        request(null, null, "missing-file.txt"),
                        ALICE,
                        List.of(latest.source()),
                        List.of(latest.version()),
                        List.of(latest.binding())
                )
        );
    }

    @Test
    void exactNameCanResolveAUniqueAuthorizedSessionBindingOutsideActiveBranch() {
        Fixture sessionSource = fixture("session-guide", OWNER, SESSION, OTHER_BRANCH, BASE);

        ResolvedSource result = resolver.resolve(
                request(null, null, "session-guide.txt"),
                ALICE,
                List.of(sessionSource.source()),
                List.of(sessionSource.version()),
                List.of(sessionSource.binding())
        );

        assertThat(result.source().sourceId()).isEqualTo(sessionSource.source().sourceId());
        assertThat(result.basis()).isEqualTo(SourceResolutionBasis.EXACT_NAME_OR_ALIAS);
    }

    @Test
    void exactUnauthorizedMatchUsesCurrentAclAndMasksForbiddenDespitePermissiveSnapshot() {
        Fixture forbidden = fixture("secret", "bob-id", SESSION, BRANCH, BASE);
        AgentSourceBindingRecord misleadingSnapshot = binding(
                "secret-snapshot",
                SESSION,
                BRANCH,
                forbidden.source(),
                forbidden.version(),
                true,
                BASE,
                BASE,
                OWNER
        );

        assertThatThrownBy(() -> resolver.resolve(
                request(null, null, "secret.txt"),
                ALICE,
                List.of(forbidden.source()),
                List.of(forbidden.version()),
                List.of(misleadingSnapshot)
        )).isInstanceOfSatisfying(SourceResolutionException.class, error -> {
            assertThat(error.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
            assertThat(error.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
            assertThat(error.getMessage()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND.publicMessage());
        });
    }

    @Test
    void explicitForbiddenSourceIsAuditedAsForbiddenBeforeVersionValidation() {
        Fixture forbidden = fixture("secret-explicit", "bob-id", SESSION, BRANCH, BASE);

        assertThatThrownBy(() -> resolver.resolve(
                request(forbidden.source().sourceId(), id("unknown-version"), null),
                ALICE,
                List.of(forbidden.source()),
                List.of(forbidden.version()),
                List.of(forbidden.binding())
        )).isInstanceOfSatisfying(SourceResolutionException.class, error -> {
            assertThat(error.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
            assertThat(error.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
        });
    }

    @Test
    void unknownExplicitIdentityIsNotFoundButExistingUnboundIdentityIsNotBound() {
        Fixture existing = fixture("existing", OWNER, OTHER_SESSION, BRANCH, BASE);

        assertFailure(
                SourceFailureCode.SOURCE_NOT_FOUND,
                () -> resolver.resolve(
                        request(id("unknown-source"), null, null),
                        ALICE,
                        List.of(existing.source()),
                        List.of(existing.version()),
                        List.of(existing.binding())
                )
        );
        assertFailure(
                SourceFailureCode.SOURCE_NOT_FOUND,
                () -> resolver.resolve(
                        request(existing.source().sourceId(), id("unknown-version"), null),
                        ALICE,
                        List.of(existing.source()),
                        List.of(existing.version()),
                        List.of(existing.binding())
                )
        );
        assertFailure(
                SourceFailureCode.SOURCE_NOT_BOUND,
                () -> resolver.resolve(
                        request(existing.source().sourceId(), existing.version().versionId(), null),
                        ALICE,
                        List.of(existing.source()),
                        List.of(existing.version()),
                        List.of(existing.binding())
                )
        );
    }

    @Test
    void duplicateExactAliasInAnotherBranchDoesNotCreateAmbiguity() {
        Fixture first = fixture("first", OWNER, SESSION, OTHER_BRANCH, BASE);
        Fixture second = fixture("second", OWNER, SESSION, BRANCH, BASE.plusSeconds(1));
        AgentSourceRecord firstAliased = withAliases(first.source(), List.of("same.txt"));
        AgentSourceRecord secondAliased = withAliases(second.source(), List.of("same.txt"));

        ResolvedSource result = resolver.resolve(
                request(null, null, "same.txt"),
                ALICE,
                List.of(firstAliased, secondAliased),
                List.of(first.version(), second.version()),
                List.of(first.binding(), second.binding())
        );
        assertThat(result.source().sourceId()).isEqualTo(second.source().sourceId());
    }

    @Test
    void duplicateExactAliasInsideActiveBranchIsAmbiguous() {
        Fixture first = fixture("first-active", OWNER, SESSION, BRANCH, BASE);
        Fixture second = fixture("second-active", OWNER, SESSION, BRANCH, BASE.plusSeconds(1));

        assertFailure(SourceFailureCode.SOURCE_AMBIGUOUS, () -> resolver.resolve(
                request(null, null, "same.txt"),
                ALICE,
                List.of(
                        withAliases(first.source(), List.of("same.txt")),
                        withAliases(second.source(), List.of("same.txt"))
                ),
                List.of(first.version(), second.version()),
                List.of(first.binding(), second.binding())
        ));
    }

    @Test
    void multipleDifferentTargetsInActiveBranchRequireExplicitDisambiguation() {
        Fixture older = fixture("older", OWNER, SESSION, BRANCH, BASE.plusSeconds(1));
        Fixture newer = fixture("newer", OWNER, SESSION, BRANCH, BASE.plusSeconds(9));
        List<AgentSourceRecord> sources = List.of(older.source(), newer.source());
        List<AgentSourceVersionRecord> versions = List.of(older.version(), newer.version());
        List<AgentSourceBindingRecord> forward = List.of(older.binding(), newer.binding());
        List<AgentSourceBindingRecord> reverse = new ArrayList<>(forward);
        java.util.Collections.reverse(reverse);

        assertFailure(SourceFailureCode.SOURCE_AMBIGUOUS,
                () -> resolver.resolve(request(null, null, null), ALICE, sources, versions, forward));
        assertFailure(SourceFailureCode.SOURCE_AMBIGUOUS,
                () -> resolver.resolve(request(null, null, null), ALICE, sources, versions, reverse));
    }

    @Test
    void uniqueAuthorizedSessionSourceIsUsedWhenActiveBranchHasNoTarget() {
        Fixture inherited = fixture("inherited", OWNER, SESSION, OTHER_BRANCH, BASE);
        Fixture wrongSession = fixture("wrong-session", OWNER, OTHER_SESSION, BRANCH, BASE.plusSeconds(10));
        Fixture inactive = fixture("inactive", OWNER, SESSION, BRANCH, BASE.plusSeconds(20));
        AgentSourceBindingRecord inactiveBinding = inactive(inactive.binding(), BASE.plusSeconds(21));

        ResolvedSource result = resolver.resolve(
                request(null, null, null), ALICE,
                List.of(inherited.source(), wrongSession.source(), inactive.source()),
                List.of(inherited.version(), wrongSession.version(), inactive.version()),
                List.of(wrongSession.binding(), inactiveBinding, inherited.binding())
        );

        assertThat(result.source().sourceId()).isEqualTo(inherited.source().sourceId());
        assertThat(result.basis()).isEqualTo(SourceResolutionBasis.SESSION_UNIQUE);
    }

    @Test
    void exactAcceptedTurnCanResolveItsBindingAfterACompetingTurnDeactivatesIt() {
        Fixture accepted = fixture("accepted-history", OWNER, SESSION, BRANCH, BASE);
        AgentSourceBindingRecord deactivated = inactive(
                accepted.binding(),
                BASE.plusSeconds(1)
        );
        SourceResolutionRequest acceptedTurnRequest = new SourceResolutionRequest(
                SESSION,
                BRANCH,
                accepted.binding().turnId(),
                accepted.source().sourceId(),
                accepted.version().versionId(),
                null
        );

        ResolvedSource result = resolver.resolve(
                acceptedTurnRequest,
                ALICE,
                List.of(accepted.source()),
                List.of(accepted.version()),
                List.of(deactivated)
        );

        assertThat(result.source().sourceId()).isEqualTo(accepted.source().sourceId());
        assertThat(result.version().versionId()).isEqualTo(accepted.version().versionId());
        assertThat(result.binding().active()).isFalse();
    }

    @Test
    void explicitSourceBoundInTheSessionResolvesWhenActiveBranchHasNoMatch() {
        Fixture otherBranch = fixture("other-explicit", OWNER, SESSION, OTHER_BRANCH, BASE);

        ResolvedSource result = resolver.resolve(
                request(otherBranch.source().sourceId(), otherBranch.version().versionId(), null),
                ALICE,
                List.of(otherBranch.source()),
                List.of(otherBranch.version()),
                List.of(otherBranch.binding())
        );

        assertThat(result.source().sourceId()).isEqualTo(otherBranch.source().sourceId());
        assertThat(result.version().versionId()).isEqualTo(otherBranch.version().versionId());
        assertThat(result.basis()).isEqualTo(SourceResolutionBasis.EXPLICIT);
    }

    @Test
    void multipleSessionFallbackTargetsAreAmbiguousAndZeroTargetsAreNotBound() {
        Fixture first = fixture("first", OWNER, SESSION, OTHER_BRANCH, BASE);
        Fixture second = fixture("second", OWNER, SESSION, OTHER_BRANCH, BASE.plusSeconds(1));

        assertFailure(
                SourceFailureCode.SOURCE_AMBIGUOUS,
                () -> resolver.resolve(
                        request(null, null, null),
                        ALICE,
                        List.of(first.source(), second.source()),
                        List.of(first.version(), second.version()),
                        List.of(first.binding(), second.binding())
                )
        );
        assertFailure(
                SourceFailureCode.SOURCE_NOT_BOUND,
                () -> resolver.resolve(request(null, null, null), ALICE, List.of(), List.of(), List.of())
        );
    }

    @Test
    void selectedUploadedVersionIsNotReadyAndDeletedVersionIsGone() {
        Fixture uploaded = fixture("uploaded", OWNER, SESSION, BRANCH, BASE);
        AgentSourceVersionRecord uploadedVersion = version(
                uploaded.version(),
                SourceLifecycleStatus.UPLOADED,
                null,
                null
        );
        Fixture deleted = fixture("deleted", OWNER, SESSION, BRANCH, BASE.plusSeconds(2));
        AgentSourceVersionRecord deletedVersion = version(
                deleted.version(),
                SourceLifecycleStatus.DELETED,
                null,
                BASE.plusSeconds(3)
        );

        assertFailure(
                SourceFailureCode.SOURCE_NOT_READY,
                () -> resolver.resolve(
                        request(uploaded.source().sourceId(), uploadedVersion.versionId(), null),
                        ALICE,
                        List.of(uploaded.source()),
                        List.of(uploadedVersion),
                        List.of(uploaded.binding())
                )
        );
        assertFailure(
                SourceFailureCode.SOURCE_GONE,
                () -> resolver.resolve(
                        request(deleted.source().sourceId(), deletedVersion.versionId(), null),
                        ALICE,
                        List.of(deleted.source()),
                        List.of(deletedVersion),
                        List.of(deleted.binding())
                )
        );
    }

    @Test
    void unauthorizedBranchTargetIsExcludedAndUniqueAuthorizedSessionTargetCanResolve() {
        Fixture forbidden = fixture("forbidden", "bob-id", SESSION, BRANCH, BASE.plusSeconds(10));
        Fixture allowed = fixture("allowed", OWNER, SESSION, OTHER_BRANCH, BASE);

        ResolvedSource result = resolver.resolve(
                request(null, null, null), ALICE,
                List.of(forbidden.source(), allowed.source()),
                List.of(forbidden.version(), allowed.version()),
                List.of(forbidden.binding(), allowed.binding())
        );

        assertThat(result.source().sourceId()).isEqualTo(allowed.source().sourceId());
        assertThat(result.basis()).isEqualTo(SourceResolutionBasis.SESSION_UNIQUE);
    }

    private static SourceResolutionRequest request(UUID sourceId, UUID versionId, String name) {
        return new SourceResolutionRequest(SESSION, BRANCH, sourceId, versionId, name);
    }

    private static Fixture fixture(String label, String owner, UUID session, UUID branch, Instant usedAt) {
        AgentSourceVersionRecord version = readyVersion(label + "-v1", label, 1);
        AgentSourceRecord source = source(label, owner, version.versionId(), List.of(label + ".txt"), null);
        AgentSourceBindingRecord binding = binding(
                label,
                session,
                branch,
                source,
                version,
                true,
                usedAt,
                usedAt,
                owner
        );
        return new Fixture(source, version, binding);
    }

    private static AgentSourceRecord source(
            String label,
            String owner,
            UUID currentVersionId,
            List<String> aliases,
            Instant deletedAt
    ) {
        return new AgentSourceRecord(
                id("source-" + label),
                owner,
                null,
                null,
                null,
                SourceAccessScope.OWNER,
                label + ".txt",
                SourceNameNormalizer.normalize(label + ".txt"),
                aliases,
                List.of(),
                currentVersionId,
                BASE,
                BASE,
                deletedAt
        );
    }

    private static AgentSourceRecord withAliases(AgentSourceRecord source, List<String> aliases) {
        return new AgentSourceRecord(
                source.sourceId(),
                source.ownerId(),
                source.tenantId(),
                source.projectId(),
                source.spaceId(),
                source.accessScope(),
                source.displayName(),
                source.normalizedName(),
                aliases,
                source.readerIds(),
                source.currentVersionId(),
                source.createdAt(),
                source.updatedAt(),
                source.deletedAt()
        );
    }

    private static AgentSourceVersionRecord readyVersion(String versionLabel, String sourceLabel, long number) {
        UUID sourceId = id("source-" + sourceLabel);
        UUID versionId = id("version-" + versionLabel);
        return new AgentSourceVersionRecord(
                versionId,
                sourceId,
                number,
                "a".repeat(64),
                "SHA-256",
                "file:///registry/" + versionId,
                "text/plain",
                42,
                SourceLifecycleStatus.READY,
                null,
                null,
                BASE,
                BASE,
                BASE,
                null
        );
    }

    private static AgentSourceVersionRecord version(
            AgentSourceVersionRecord original,
            SourceLifecycleStatus status,
            SourceFailureCode failureCode,
            Instant deletedAt
    ) {
        return new AgentSourceVersionRecord(
                original.versionId(),
                original.sourceId(),
                original.versionNumber(),
                original.contentHash(),
                original.contentHashAlgorithm(),
                original.storageUri(),
                original.mimeType(),
                original.contentSizeBytes(),
                status,
                failureCode,
                failureCode == null ? null : "internal detail",
                original.createdAt(),
                deletedAt == null ? original.updatedAt() : deletedAt,
                status == SourceLifecycleStatus.READY ? original.readyAt() : null,
                deletedAt
        );
    }

    private static AgentSourceBindingRecord binding(
            String label,
            UUID session,
            UUID branch,
            AgentSourceRecord source,
            AgentSourceVersionRecord version,
            boolean active,
            Instant createdAt,
            Instant lastUsedAt,
            String snapshotOwner
    ) {
        return new AgentSourceBindingRecord(
                id("binding-" + label),
                session,
                branch,
                id("turn-" + label),
                source.sourceId(),
                version.versionId(),
                snapshotOwner,
                null,
                null,
                null,
                SourceAccessScope.OWNER,
                SourceBindingType.EXPLICIT,
                source.displayName(),
                SourceBindingActor.USER,
                OWNER,
                active,
                createdAt,
                lastUsedAt,
                active ? null : createdAt
        );
    }

    private static AgentSourceBindingRecord inactive(AgentSourceBindingRecord original, Instant deactivatedAt) {
        return new AgentSourceBindingRecord(
                original.bindingId(),
                original.sessionId(),
                original.branchId(),
                original.turnId(),
                original.sourceId(),
                original.versionId(),
                original.ownerId(),
                original.tenantId(),
                original.projectId(),
                original.spaceId(),
                original.accessScope(),
                original.bindingType(),
                original.aliasAtBindTime(),
                original.boundBy(),
                original.boundByActorId(),
                false,
                original.createdAt(),
                original.lastUsedAt(),
                deactivatedAt
        );
    }

    private static void assertFailure(SourceFailureCode expected, ThrowingAction action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(SourceResolutionException.class,
                        error -> assertThat(error.internalCode()).isEqualTo(expected));
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private record Fixture(
            AgentSourceRecord source,
            AgentSourceVersionRecord version,
            AgentSourceBindingRecord binding
    ) {
    }

    @FunctionalInterface
    private interface ThrowingAction {
        void run();
    }
}
