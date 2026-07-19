package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspace;
import com.svedentsov.qa.orchestration.runtime.workspace.AgentTaskWorkspaceRepository;
import com.svedentsov.qa.orchestration.runtime.workspace.contextcapture.WorkspaceChangeSetCaptureHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.scm.WorkspaceCanonicalPathPolicy;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.filter.RevFilter;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

/** Trusted local SCM adapter: resolves and compares the exact commits frozen in J2 context. */
@Component
public final class LocalWorkspaceRegressionScmAdapter implements RegressionScmPort {

    private final AgentTaskWorkspaceRepository workspaces;
    private final WorkspaceCanonicalPathPolicy paths;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;

    public LocalWorkspaceRegressionScmAdapter(
            AgentTaskWorkspaceRepository workspaces,
            WorkspaceCanonicalPathPolicy paths,
            OrchestrationTimeSource timeSource,
            OrchestrationIdSource idSource
    ) {
        this.workspaces = Objects.requireNonNull(workspaces, "workspaces");
        this.paths = Objects.requireNonNull(paths, "paths");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
    }

    @Override
    public Mono<DiffSnapshot> freeze(ScmDiffRequest request) {
        Objects.requireNonNull(request, "request");
        return workspaces.findById(request.workspaceId())
                .switchIfEmpty(Mono.error(new IllegalStateException("J2_WORKSPACE_NOT_FOUND")))
                .flatMap(workspace -> Mono.fromCallable(() -> freezeBlocking(workspace, request))
                        .subscribeOn(Schedulers.boundedElastic()));
    }

    private DiffSnapshot freezeBlocking(AgentTaskWorkspace workspace, ScmDiffRequest request) throws Exception {
        Path repositoryRoot = paths.resolveRepositoryRoot(workspace.getRepoRoot());
        Path worktree = paths.resolveExistingWorktree(repositoryRoot, workspace.getWorktreePath());
        try (Repository repository = new FileRepositoryBuilder()
                .setWorkTree(worktree.toFile()).findGitDir(worktree.toFile()).build()) {
            verifyRepositoryId(repository, repositoryRoot, request.repositoryId());
            ObjectId base = requireExact(repository, request.baseRef(), request.baseCommit(), "BASE");
            ObjectId head = requireExact(repository, request.headRef(), request.headCommit(), "HEAD");
            Instant actualObservation = timeSource.now();
            if (actualObservation.isBefore(request.requestedAt())) {
                throw new IllegalStateException("J2_SCM_OBSERVATION_PRECEDES_REQUEST");
            }
            Instant observedAt = actualObservation;

            try (RevWalk walk = new RevWalk(repository)) {
                RevCommit baseCommit = walk.parseCommit(base);
                RevCommit headCommit = walk.parseCommit(head);
                String mergeBase = mergeBase(repository, baseCommit, headCommit);
                List<ChangedFile> files = changedFiles(repository, baseCommit, headCommit);
                String diffHash = fullDiffHash(repository, baseCommit, headCommit);
                EvidenceRef contextEvidence = new EvidenceRef(
                        stableId("j2-scm-context-evidence", request.contextEvidenceHash()), EvidenceKind.SCM_DIFF,
                        request.contextEvidenceHash(), EvidenceIntegrity.VERIFIED,
                        "workspace-context", request.repositoryId(), observedAt);
                EvidenceRef diffEvidence = new EvidenceRef(
                        stableId("j2-scm-diff-evidence", diffHash), EvidenceKind.SCM_DIFF,
                        diffHash, EvidenceIntegrity.VERIFIED,
                        "local-git-diff", base.name() + ".." + head.name(), observedAt);
                DiffSnapshot unhashed = new DiffSnapshot(
                        stableId("j2-diff-snapshot", request.workspaceId() + ":" + base.name() + ":" + head.name()),
                        request.workspaceId(), request.repositoryId(),
                        new CommitBinding(request.baseRef(), base.name()),
                        new CommitBinding(request.headRef(), head.name()),
                        mergeBase, diffHash, files, List.of(contextEvidence, diffEvidence),
                        observedAt, "0".repeat(64));
                return new DiffSnapshot(
                        unhashed.snapshotId(), unhashed.workspaceId(), unhashed.repositoryId(),
                        unhashed.base(), unhashed.head(), unhashed.mergeBaseCommit(), unhashed.diffHash(),
                        unhashed.changedFiles(), unhashed.evidence(), unhashed.observedAt(),
                        RegressionHashing.diffSnapshotHash(unhashed));
            }
        }
    }

    private void verifyRepositoryId(Repository repository, Path root, String expected) {
        String canonical = root.toString().replace('\\', '/');
        String opaqueLocalId = WorkspaceChangeSetCaptureHashing.repositoryId(root.toString());
        String remote = repository.getConfig().getString("remote", "origin", "url");
        if (!expected.equals(opaqueLocalId)
                && !expected.equals(canonical)
                && !expected.equals(remote)) {
            throw new SecurityException("J2_REPOSITORY_BINDING_MISMATCH");
        }
    }

    private ObjectId requireExact(Repository repository, String ref, String expected, String label) throws Exception {
        ObjectId resolved = repository.resolve(ref + "^{commit}");
        if (resolved == null || !resolved.name().equals(expected)) {
            throw new SecurityException("J2_" + label + "_REF_MOVED");
        }
        return resolved;
    }

    private String mergeBase(Repository repository, RevCommit base, RevCommit head) throws Exception {
        try (RevWalk walk = new RevWalk(repository)) {
            walk.setRevFilter(RevFilter.MERGE_BASE);
            walk.markStart(walk.parseCommit(base));
            walk.markStart(walk.parseCommit(head));
            RevCommit common = walk.next();
            if (common == null || walk.next() != null) {
                throw new IllegalStateException("J2_UNIQUE_MERGE_BASE_MISSING");
            }
            return common.name();
        }
    }

    private List<ChangedFile> changedFiles(Repository repository, RevCommit base, RevCommit head) throws Exception {
        List<DiffEntry> entries;
        try (DiffFormatter formatter = new DiffFormatter(new ByteArrayOutputStream())) {
            formatter.setRepository(repository);
            formatter.setDetectRenames(true);
            entries = formatter.scan(base.getTree(), head.getTree());
        }
        List<ChangedFile> result = new ArrayList<>(entries.size());
        for (DiffEntry entry : entries) {
            ByteArrayOutputStream patch = new ByteArrayOutputStream();
            int additions = 0;
            int deletions = 0;
            try (DiffFormatter formatter = new DiffFormatter(patch)) {
                formatter.setRepository(repository);
                formatter.format(entry);
                for (Edit edit : formatter.toFileHeader(entry).toEditList()) {
                    additions += edit.getEndB() - edit.getBeginB();
                    deletions += edit.getEndA() - edit.getBeginA();
                }
            }
            ChangeKind kind = switch (entry.getChangeType()) {
                case ADD -> ChangeKind.ADDED;
                case MODIFY -> ChangeKind.MODIFIED;
                case DELETE -> ChangeKind.DELETED;
                case RENAME -> ChangeKind.RENAMED;
                case COPY -> ChangeKind.COPIED;
            };
            String path = entry.getChangeType() == DiffEntry.ChangeType.DELETE
                    ? entry.getOldPath() : entry.getNewPath();
            String previous = kind == ChangeKind.RENAMED || kind == ChangeKind.COPIED
                    ? entry.getOldPath() : "";
            result.add(new ChangedFile(path, previous, kind, sha256(patch.toByteArray()), additions, deletions));
        }
        return List.copyOf(result);
    }

    private String fullDiffHash(Repository repository, RevCommit base, RevCommit head) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (DiffFormatter formatter = new DiffFormatter(output)) {
            formatter.setRepository(repository);
            formatter.setDetectRenames(true);
            for (DiffEntry entry : formatter.scan(base.getTree(), head.getTree())) {
                formatter.format(entry);
            }
        }
        return sha256(output.toByteArray());
    }

    private String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private java.util.UUID stableId(String namespace, String coordinate) {
        return java.util.UUID.nameUUIDFromBytes((namespace + "\n" + coordinate)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
