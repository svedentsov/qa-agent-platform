package com.svedentsov.qa.iam.config;

import com.svedentsov.qa.iam.domain.EffectiveAccess;
import com.svedentsov.qa.iam.domain.EffectivePermissionResolver;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.domain.IamRoleGrant;
import com.svedentsov.qa.iam.domain.IamUserRecord;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.domain.PermissionProvenance;
import com.svedentsov.qa.iam.domain.StoredPermissionGrant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

/**
 * A deliberately coarse, reproducible performance gate for the two IAM hot paths.
 * It is not a replacement for environment-specific capacity testing: the generous
 * budgets are intended to detect deadlocks and order-of-magnitude regressions while
 * remaining stable on shared CI workers.
 */
class IamSecurityLoadGateTest {

    private static final int LOGIN_MATCH_COUNT = Integer.getInteger("iam.load.login-match-count", 8);
    private static final int LOGIN_CONCURRENCY = Integer.getInteger("iam.load.login-concurrency", 4);
    private static final long LOGIN_BUDGET_SECONDS = Long.getLong("iam.load.login-budget-seconds", 45L);
    private static final int RESOLUTION_COUNT = Integer.getInteger("iam.load.permission-resolution-count", 25_000);
    private static final long RESOLUTION_BUDGET_SECONDS =
            Long.getLong("iam.load.permission-budget-seconds", 15L);

    @Test
    void productionArgon2ConfigurationHandlesConcurrentLoginBurst(TestReporter reporter) {
        assertThat(LOGIN_MATCH_COUNT).isPositive();
        assertThat(LOGIN_CONCURRENCY).isPositive();
        PasswordEncoder encoder = new IamSecurityConfiguration().iamPasswordEncoder();
        String password = "Load-gate-only!9Pencil-River";
        String encoded = assertTimeout(
                Duration.ofSeconds(LOGIN_BUDGET_SECONDS),
                () -> encoder.encode(password)
        );
        assertThat(encoded).startsWith("{argon2}");

        long startedAt = System.nanoTime();
        List<Boolean> results = assertTimeout(
                Duration.ofSeconds(LOGIN_BUDGET_SECONDS),
                () -> executeLoginBurst(encoder, password, encoded)
        );
        long elapsedMillis = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();

        assertThat(results.subList(0, LOGIN_MATCH_COUNT)).containsOnly(true);
        assertThat(results.getLast()).isFalse();
        reporter.publishEntry(Map.of(
                "argon2.matches", Integer.toString(LOGIN_MATCH_COUNT + 1),
                "argon2.concurrency", Integer.toString(Math.min(LOGIN_CONCURRENCY, LOGIN_MATCH_COUNT + 1)),
                "argon2.elapsed-ms", Long.toString(elapsedMillis),
                "argon2.budget-seconds", Long.toString(LOGIN_BUDGET_SECONDS)
        ));
    }

    @Test
    void effectivePermissionResolutionHandlesLargeUserBatch(TestReporter reporter) {
        assertThat(RESOLUTION_COUNT).isPositive();
        EffectivePermissionResolver resolver = new EffectivePermissionResolver();
        IamRoleGrant userRole = role("USER", 7);
        List<IamRoleGrant> roles = List.of(userRole);
        List<StoredPermissionGrant> grants = List.of(
                new StoredPermissionGrant(
                        IamPermissionCatalog.PLATFORM_USE,
                        PermissionProvenance.Source.ROLE,
                        userRole.id(),
                        userRole.code()
                ),
                new StoredPermissionGrant(
                        IamPermissionCatalog.AGENTOPS_MODEL_PUBLISH,
                        PermissionProvenance.Source.DIRECT,
                        UUID.fromString("70000000-0000-0000-0000-000000000001"),
                        "DIRECT"
                )
        );
        int expectedPermissions = resolver.resolve(user(0), roles, grants, 11).permissions().size();

        long startedAt = System.nanoTime();
        long resolvedPermissionCount = assertTimeout(
                Duration.ofSeconds(RESOLUTION_BUDGET_SECONDS),
                () -> resolveUserBatch(resolver, roles, grants)
        );
        long elapsedMillis = Duration.ofNanos(System.nanoTime() - startedAt).toMillis();

        assertThat(resolvedPermissionCount).isEqualTo((long) RESOLUTION_COUNT * expectedPermissions);
        reporter.publishEntry(Map.of(
                "permission-resolutions", Integer.toString(RESOLUTION_COUNT),
                "permission-resolution.elapsed-ms", Long.toString(elapsedMillis),
                "permission-resolution.budget-seconds", Long.toString(RESOLUTION_BUDGET_SECONDS)
        ));
    }

    private List<Boolean> executeLoginBurst(PasswordEncoder encoder, String password, String encoded)
            throws Exception {
        int workerCount = Math.min(LOGIN_CONCURRENCY, LOGIN_MATCH_COUNT + 1);
        ExecutorService executor = Executors.newFixedThreadPool(workerCount);
        try {
            List<Callable<Boolean>> attempts = new ArrayList<>(LOGIN_MATCH_COUNT + 1);
            for (int index = 0; index < LOGIN_MATCH_COUNT; index++) {
                attempts.add(() -> encoder.matches(password, encoded));
            }
            attempts.add(() -> encoder.matches(password + "-wrong", encoded));
            List<Future<Boolean>> futures = executor.invokeAll(attempts);
            List<Boolean> results = new ArrayList<>(futures.size());
            for (Future<Boolean> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private long resolveUserBatch(
            EffectivePermissionResolver resolver,
            List<IamRoleGrant> roles,
            List<StoredPermissionGrant> grants
    ) {
        long permissionCount = 0;
        for (int index = 0; index < RESOLUTION_COUNT; index++) {
            EffectiveAccess access = resolver.resolve(user(index), roles, grants, 11);
            permissionCount += access.permissions().size();
        }
        return permissionCount;
    }

    private IamRoleGrant role(String code, long securityVersion) {
        return new IamRoleGrant(
                UUID.nameUUIDFromBytes(code.getBytes()), code, code, true, true, securityVersion
        );
    }

    private IamUserRecord user(int index) {
        Instant now = Instant.parse("2026-07-16T00:00:00Z");
        return new IamUserRecord(
                new UUID(0x4000000000000000L, Integer.toUnsignedLong(index)),
                IamAccountType.HUMAN,
                IamIdentitySource.LOCAL,
                "load-user-" + index,
                "load-user-" + index,
                null,
                null,
                "Load user " + index,
                "{argon2}not-used-by-this-test",
                IamUserStatus.ACTIVE,
                true,
                false,
                null,
                null,
                index + 1L,
                now,
                null,
                null,
                now,
                now,
                0
        );
    }
}
