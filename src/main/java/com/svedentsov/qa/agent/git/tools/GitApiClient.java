package com.svedentsov.qa.agent.git.tools;

import com.svedentsov.qa.agent.config.GitProperties;
import com.svedentsov.qa.shared.exception.GitOperationException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.jgit.api.BlameCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.blame.BlameResult;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevTree;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class GitApiClient {

    private final GitProperties gitProperties;
    private final UsernamePasswordCredentialsProvider credentialsProvider;

    public Mono<String> getFileContent(String filePath, String ref) {
        return Mono.fromCallable(() -> {
            try (Git git = openRepository()) {
                Repository repo = git.getRepository();
                ObjectId refId = resolveRef(repo, ref);

                try (RevWalk revWalk = new RevWalk(repo)) {
                    RevCommit commit = revWalk.parseCommit(refId);
                    RevTree tree = commit.getTree();
                    try (TreeWalk treeWalk = TreeWalk.forPath(repo, filePath, tree)) {
                        if (treeWalk == null) {
                            log.warn("Файл '{}' не найден в ref '{}'", filePath, ref);
                            return "";
                        }
                        ObjectId objectId = treeWalk.getObjectId(0);
                        ObjectLoader loader = repo.open(objectId);
                        return new String(loader.getBytes(), StandardCharsets.UTF_8);
                    }
                }
            } catch (GitAPIException | IOException e) {
                throw new GitOperationException("Ошибка при получении содержимого файла '" + filePath + "'", e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    public Mono<List<String>> getChangedFiles(String oldRef, String newRef) {
        return Mono.fromCallable(() -> {
            try (Git git = openRepository()) {
                Repository repo = git.getRepository();
                AbstractTreeIterator oldTree = getTreeIterator(repo, oldRef);
                AbstractTreeIterator newTree = getTreeIterator(repo, newRef);

                try (DiffFormatter formatter = new DiffFormatter(new ByteArrayOutputStream())) {
                    formatter.setRepository(repo);
                    List<DiffEntry> diffs = formatter.scan(oldTree, newTree);
                    return diffs.stream()
                            .map(this::formatDiffEntry)
                            .collect(Collectors.toList());
                }
            } catch (GitAPIException | IOException e) {
                throw new GitOperationException("Ошибка при анализе diff между " + oldRef + " и " + newRef, e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    public Mono<List<String>> getCommitMessages(String oldRef, String newRef) {
        return Mono.fromCallable(() -> {
            try (Git git = openRepository()) {
                Repository repo = git.getRepository();
                ObjectId oldId = resolveRef(repo, oldRef);
                ObjectId newId = resolveRef(repo, newRef);

                List<String> messages = new ArrayList<>();
                Iterable<RevCommit> logs = git.log().addRange(oldId, newId).call();
                for (RevCommit rev : logs) {
                    messages.add(String.format("%s - %s", rev.getId().abbreviate(7).name(), rev.getShortMessage()));
                }
                return messages;
            } catch (GitAPIException | IOException e) {
                throw new GitOperationException("Ошибка при получении логов коммитов между " + oldRef + " и " + newRef, e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    public Mono<String> getDiff(String oldRef, String newRef) {
        return Mono.fromCallable(() -> {
            try (Git git = openRepository()) {
                Repository repo = git.getRepository();
                AbstractTreeIterator oldTree = getTreeIterator(repo, oldRef);
                AbstractTreeIterator newTree = getTreeIterator(repo, newRef);

                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (DiffFormatter formatter = new DiffFormatter(out)) {
                    formatter.setRepository(repo);
                    formatter.format(oldTree, newTree);
                    return out.toString(StandardCharsets.UTF_8);
                }
            } catch (GitAPIException | IOException e) {
                throw new GitOperationException("Ошибка при получении diff между " + oldRef + " и " + newRef, e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    public Mono<BlameResult> blameFile(String filePath, String ref) {
        return Mono.fromCallable(() -> {
            try (Git git = openRepository()) {
                Repository repo = git.getRepository();
                ObjectId refId = resolveRef(repo, ref);
                BlameCommand blameCommand = new BlameCommand(repo);
                blameCommand.setStartCommit(refId);
                blameCommand.setFilePath(filePath);
                return blameCommand.call();
            } catch (GitAPIException | IOException e) {
                throw new GitOperationException("Ошибка при выполнении blame для файла '" + filePath + "'", e);
            }
        }).subscribeOn(Schedulers.boundedElastic());
    }

    private Git openRepository() throws GitAPIException, IOException {
        String repositoryUrl = gitProperties.repositoryUrl();
        Path localRepositoryPath = resolveLocalRepositoryPath(repositoryUrl);
        if (localRepositoryPath != null) {
            log.debug("Opening local Git repository at {}...", localRepositoryPath);
            return Git.open(localRepositoryPath.toFile());
        }
        log.debug("Клонирование репозитория {} в память...", gitProperties.repositoryUrl());
        return Git.cloneRepository()
                .setURI(repositoryUrl)
                .setCredentialsProvider(credentialsProvider)
                .setDirectory(null)
                .setBare(true)
                .call();
    }

    private Path resolveLocalRepositoryPath(String repositoryUrl) {
        if (repositoryUrl == null || repositoryUrl.isBlank() || repositoryUrl.contains("your-organization/your-repository")) {
            return Path.of(System.getProperty("user.dir"));
        }
        if (repositoryUrl.startsWith("file:")) {
            try {
                Path path = Path.of(URI.create(repositoryUrl));
                return Files.exists(path) ? path : null;
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        try {
            Path path = Path.of(repositoryUrl);
            return Files.exists(path) ? path : null;
        } catch (InvalidPathException e) {
            return null;
        }
    }

    private ObjectId resolveRef(Repository repo, String ref) throws IOException {
        ObjectId objectId = repo.resolve(ref);
        if (objectId == null) {
            objectId = repo.resolve("refs/remotes/origin/" + ref);
        }
        if (objectId == null) {
            throw new IOException("Не удалось найти Git-ссылку (ref): " + ref);
        }
        return objectId;
    }

    private AbstractTreeIterator getTreeIterator(Repository repository, String ref) throws IOException {
        final ObjectId id = resolveRef(repository, ref);
        try (ObjectReader reader = repository.newObjectReader()) {
            RevWalk walk = new RevWalk(reader);
            RevCommit commit = walk.parseCommit(id);
            RevTree tree = walk.parseTree(commit.getTree().getId());
            CanonicalTreeParser treeParser = new CanonicalTreeParser();
            treeParser.reset(reader, tree.getId());
            walk.dispose();
            return treeParser;
        }
    }

    private String formatDiffEntry(DiffEntry entry) {
        return entry.getNewPath().equals(DiffEntry.DEV_NULL) ? entry.getOldPath() : entry.getNewPath();
    }
}
