package com.example.ragollama.knowledge.service;

import com.example.ragollama.knowledge.domain.KnowledgePage;
import com.example.ragollama.knowledge.repository.KnowledgePageRepository;
import com.example.ragollama.knowledge.traceability.KnowledgeTestRelation;
import com.example.ragollama.knowledge.traceability.KnowledgeTestRelationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Сервис для версионирования документов базы знаний.
 * Поддерживает создание версий, сравнение и откат.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class KnowledgeVersioningService {

    private final KnowledgePageRepository knowledgePageRepository;
    private final KnowledgeTestRelationRepository relationRepository;
    private final KnowledgeChangeDetector changeDetector;

    /**
     * Создаёт новую версию документа.
     *
     * @param pageId      ID страницы
     * @param newContent  новое содержимое
     * @param changeDescription описание изменений
     * @param userName    имя пользователя
     * @return обновлённая страница
     */
    @Transactional
    public Mono<KnowledgePage> createNewVersion(
            UUID pageId,
            String newContent,
            String changeDescription,
            String userName
    ) {
        log.info("Создание новой версии документа {}", pageId);

        return knowledgePageRepository.findById(pageId)
                .flatMap(currentPage -> {
                    // Создаём версию текущего состояния
                    KnowledgePage previousVersion = createVersionSnapshot(currentPage);
                    previousVersion.setId(null); // Новый ID для снапшота

                    // Увеличиваем версию текущей страницы
                    int newVersion = (currentPage.getVersion() != null ? currentPage.getVersion() : 0) + 1;
                    currentPage.setVersion(newVersion);
                    currentPage.setPreviousVersionId(currentPage.getId());
                    currentPage.setContent(newContent);
                    currentPage.setUpdatedAt(OffsetDateTime.now());
                    currentPage.setChangeDescription(changeDescription);

                    // Сохраняем снапшот и обновлённую страницу
                    return knowledgePageRepository.save(previousVersion)
                            .then(knowledgePageRepository.save(currentPage))
                            .doOnSuccess(updated -> {
                                // Анализируем влияние изменений на тесты
                                changeDetector.analyzeChangeImpact(pageId, newContent)
                                        .subscribe(impact -> log.info(
                                                "Влияние изменений: {} устаревших тестов",
                                                impact.getOutdatedTestsCount()
                                        ));
                            });
                });
    }

    /**
     * Получает историю версий документа.
     *
     * @param pageId ID страницы
     * @return список версий
     */
    public Flux<KnowledgePage> getVersionHistory(UUID pageId) {
        return knowledgePageRepository.findById(pageId)
                .flatMapMany(currentPage -> {
                    // Возвращаем текущую версию и все предыдущие
                    return Flux.just(currentPage)
                            .concatWith(getPreviousVersions(currentPage));
                });
    }

    /**
     * Получает конкретную версию документа.
     *
     * @param pageId  ID страницы
     * @param version номер версии
     * @return версия документа
     */
    public Mono<KnowledgePage> getVersion(UUID pageId, int version) {
        return knowledgePageRepository.findById(pageId)
                .flatMap(currentPage -> {
                    if (currentPage.getVersion() != null && currentPage.getVersion() == version) {
                        return Mono.just(currentPage);
                    }
                    return findVersionByNumber(currentPage, version);
                });
    }

    /**
     * Сравнивает две версии документа.
     *
     * @param pageId     ID страницы
     * @param version1   первая версия
     * @param version2   вторая версия
     * @return результат сравнения
     */
    public Mono<VersionDiff> compareVersions(UUID pageId, int version1, int version2) {
        return Mono.zip(
                getVersion(pageId, version1),
                getVersion(pageId, version2)
        ).map(tuple -> {
            KnowledgePage v1 = tuple.getT1();
            KnowledgePage v2 = tuple.getT2();

            return VersionDiff.builder()
                    .pageId(pageId)
                    .version1(version1)
                    .version2(version2)
                    .contentDiff(computeDiff(v1.getContent(), v2.getContent()))
                    .titleChanged(!v1.getTitle().equals(v2.getTitle()))
                    .oldTitle(v1.getTitle())
                    .newTitle(v2.getTitle())
                    .addedLines(computeAddedLines(v1.getContent(), v2.getContent()))
                    .removedLines(computeRemovedLines(v1.getContent(), v2.getContent()))
                    .build();
        });
    }

    /**
     * Откатывает документ к указанной версии.
     *
     * @param pageId  ID страницы
     * @param version версия для отката
     * @param userName имя пользователя
     * @return откаченная страница
     */
    @Transactional
    public Mono<KnowledgePage> rollbackToVersion(UUID pageId, int version, String userName) {
        log.info("Откат документа {} к версии {}", pageId, version);

        return getVersion(pageId, version)
                .flatMap(targetVersion -> {
                    return knowledgePageRepository.findById(pageId)
                            .flatMap(currentPage -> {
                                // Создаём новую версию с содержимым целевой версии
                                return createNewVersion(
                                        pageId,
                                        targetVersion.getContent(),
                                        "Откат к версии " + version,
                                        userName
                                );
                            });
                });
    }

    /**
     * Проверяет, есть ли устаревшие тесты для документа.
     *
     * @param pageId ID страницы
     * @return список устаревших связей
     */
    public Flux<KnowledgeTestRelation> findOutdatedTestRelations(UUID pageId) {
        return relationRepository.findByKnowledgePageId(pageId)
                .filterWhen(relation -> isRelationOutdated(relation));
    }

    /**
     * Создаёт снапшот текущего состояния страницы.
     */
    private KnowledgePage createVersionSnapshot(KnowledgePage page) {
        KnowledgePage snapshot = new KnowledgePage();
        snapshot.setTitle(page.getTitle());
        snapshot.setContent(page.getContent());
        snapshot.setCollectionId(page.getCollectionId());
        snapshot.setStatus(page.getStatus());
        snapshot.setVersion(page.getVersion());
        snapshot.setPreviousVersionId(page.getPreviousVersionId());
        snapshot.setCreatedAt(page.getCreatedAt());
        snapshot.setUpdatedAt(page.getUpdatedAt());
        snapshot.setChangeDescription(page.getChangeDescription());
        return snapshot;
    }

    /**
     * Получает все предыдущие версии.
     */
    private Flux<KnowledgePage> getPreviousVersions(KnowledgePage page) {
        if (page.getPreviousVersionId() == null) {
            return Flux.empty();
        }

        return knowledgePageRepository.findById(page.getPreviousVersionId())
                .flatMapMany(previous -> {
                    return Flux.just(previous)
                            .concatWith(getPreviousVersions(previous));
                });
    }

    /**
     * Находит версию по номеру.
     */
    private Mono<KnowledgePage> findVersionByNumber(KnowledgePage currentPage, int targetVersion) {
        return getPreviousVersions(currentPage)
                .filter(page -> page.getVersion() != null && page.getVersion() == targetVersion)
                .next();
    }

    /**
     * Вычисляет разницу между содержимым.
     */
    private String computeDiff(String content1, String content2) {
        if (content1 == null) content1 = "";
        if (content2 == null) content2 = "";

        // Простой diff на уровне строк
        StringBuilder diff = new StringBuilder();
        String[] lines1 = content1.split("\n");
        String[] lines2 = content2.split("\n");

        java.util.Set<String> set1 = new java.util.HashSet<>(java.util.Arrays.asList(lines1));
        java.util.Set<String> set2 = new java.util.HashSet<>(java.util.Arrays.asList(lines2));

        for (String line : lines2) {
            if (!set1.contains(line)) {
                diff.append("+ ").append(line).append("\n");
            }
        }

        for (String line : lines1) {
            if (!set2.contains(line)) {
                diff.append("- ").append(line).append("\n");
            }
        }

        return diff.toString();
    }

    /**
     * Вычисляет добавленные строки.
     */
    private List<String> computeAddedLines(String oldContent, String newContent) {
        if (oldContent == null) oldContent = "";
        if (newContent == null) newContent = "";

        java.util.Set<String> oldLines = new java.util.HashSet<>(java.util.Arrays.asList(oldContent.split("\n")));
        return java.util.Arrays.stream(newContent.split("\n"))
                .filter(line -> !oldLines.contains(line))
                .toList();
    }

    /**
     * Вычисляет удалённые строки.
     */
    private List<String> computeRemovedLines(String oldContent, String newContent) {
        if (oldContent == null) oldContent = "";
        if (newContent == null) newContent = "";

        java.util.Set<String> newLines = new java.util.HashSet<>(java.util.Arrays.asList(newContent.split("\n")));
        return java.util.Arrays.stream(oldContent.split("\n"))
                .filter(line -> !newLines.contains(line))
                .toList();
    }

    /**
     * Проверяет, устарела ли связь.
     */
    private Mono<Boolean> isRelationOutdated(KnowledgeTestRelation relation) {
        // Связь считается устаревшей, если документ изменился после её создания
        return knowledgePageRepository.findById(relation.getKnowledgePageId())
                .map(page -> {
                    if (page.getUpdatedAt() == null || relation.getCreatedAt() == null) {
                        return false;
                    }
                    return page.getUpdatedAt().toLocalDateTime().isAfter(relation.getCreatedAt());
                })
                .defaultIfEmpty(false);
    }

    /**
     * Результат сравнения версий.
     */
    @lombok.Builder
    @lombok.Data
    public static class VersionDiff {
        private UUID pageId;
        private int version1;
        private int version2;
        private String contentDiff;
        private boolean titleChanged;
        private String oldTitle;
        private String newTitle;
        private List<String> addedLines;
        private List<String> removedLines;
    }
}