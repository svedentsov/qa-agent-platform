package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

/** Conservative local impact analysis with explicit unknown areas for unresolved dependencies. */
@Component
public final class LocalRegressionImpactAnalyzerAdapter implements RegressionImpactAnalyzerPort {

    @Override
    public Mono<ChangeImpact> analyze(DiffSnapshot snapshot) {
        if (snapshot == null || snapshot.changedFiles().isEmpty()) {
            return Mono.empty();
        }
        List<ImpactTarget> targets = snapshot.changedFiles().stream()
                .map(file -> target(snapshot, file))
                .toList();
        List<UnknownArea> unknown = new ArrayList<>();
        snapshot.changedFiles().stream()
                .filter(file -> needsDependencyFallback(file.path()))
                .forEach(file -> unknown.add(new UnknownArea(
                        "DYNAMIC_DEPENDENCY_" + Integer.toHexString(file.path().hashCode()).toUpperCase(Locale.ROOT),
                        "Dynamic or runtime dependency propagation requires a mandatory regression fallback.",
                        List.of(file.path()))));
        ChangeImpact unhashed = new ChangeImpact(
                snapshot.snapshotHash(), targets, unknown, "0".repeat(64));
        return Mono.just(new ChangeImpact(
                unhashed.diffSnapshotHash(), unhashed.targets(), unhashed.unknownAreas(),
                RegressionHashing.impactHash(unhashed)));
    }

    private ImpactTarget target(DiffSnapshot snapshot, ChangedFile file) {
        String path = file.path().toLowerCase(Locale.ROOT);
        ImpactKind kind;
        RiskLevel risk;
        int confidence;
        if (path.contains("security") || path.contains("auth") || path.contains("permission")) {
            kind = ImpactKind.SECURITY_BOUNDARY;
            risk = RiskLevel.CRITICAL;
            confidence = 9000;
        } else if (path.contains("db/migration") || path.endsWith(".sql")) {
            kind = ImpactKind.DATA_SCHEMA;
            risk = RiskLevel.HIGH;
            confidence = 9500;
        } else if (path.contains("controller") || path.contains("/api/")
                || path.contains("dto") || path.endsWith("openapi.yml") || path.endsWith("openapi.yaml")) {
            kind = ImpactKind.API_CONTRACT;
            risk = RiskLevel.HIGH;
            confidence = 8500;
        } else if (isTest(path)) {
            kind = ImpactKind.TEST_INFRASTRUCTURE;
            risk = RiskLevel.MEDIUM;
            confidence = 9500;
        } else {
            kind = ImpactKind.COMPONENT;
            risk = file.kind() == ChangeKind.DELETED ? RiskLevel.HIGH : RiskLevel.MEDIUM;
            confidence = 7000;
        }
        String evidenceHash = sha256("j2-static-impact-v1\n" + snapshot.snapshotHash()
                + "\n" + file.path() + "\n" + kind + "\n" + risk);
        EvidenceRef evidence = new EvidenceRef(
                java.util.UUID.nameUUIDFromBytes(("j2-static-impact-evidence\n" + evidenceHash)
                        .getBytes(StandardCharsets.UTF_8)), EvidenceKind.STATIC_ANALYSIS,
                evidenceHash, EvidenceIntegrity.VERIFIED, "local-static-path-classifier",
                file.path(), snapshot.observedAt());
        return new ImpactTarget(
                "path:" + sha256(file.path()).substring(0, 24), kind, risk, confidence,
                List.of(file.path()), List.of(evidence));
    }

    private boolean needsDependencyFallback(String value) {
        String path = value.toLowerCase(Locale.ROOT);
        return !isTest(path);
    }

    private boolean isTest(String path) {
        return path.contains("/test/") || path.startsWith("src/test/")
                || path.endsWith("test.java") || path.endsWith("test.kt")
                || path.endsWith(".spec.ts") || path.endsWith(".test.ts")
                || path.endsWith(".spec.tsx") || path.endsWith(".test.tsx");
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }
}
