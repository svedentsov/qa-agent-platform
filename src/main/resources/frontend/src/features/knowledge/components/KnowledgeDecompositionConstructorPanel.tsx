import React, { FC, useCallback, useEffect, useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import { Check, CheckCircle, Edit3, GitBranch, ListChecks, Loader2, Play, RefreshCw, Scissors, X } from 'lucide-react';
import toast from 'react-hot-toast';
import { Button } from '../../../components';
import { Tooltip } from '../../../components/Tooltip';
import type {
    KnowledgeAgentDefinition,
    KnowledgeAnalysisFragment,
    KnowledgeAnalysisFragmentRelation,
    KnowledgeDecompositionCategory,
    KnowledgeDecompositionDraftGenerationResponse,
    KnowledgeDecompositionPreviewResponse,
    KnowledgeDecompositionRun,
    KnowledgeDecompositionRunMode,
    StartKnowledgeDecompositionRunRequest,
} from '../../../types';
import * as knowledgeApi from '../api/knowledgeApi';
import styles from './KnowledgeDecompositionConstructorPanel.module.css';

interface KnowledgeDecompositionConstructorPanelProps {
    pageId?: string;
    spaceId?: string | null;
    isOpen: boolean;
    isPersisting?: boolean;
    onClose: () => void;
    onPersist: (request: StartKnowledgeDecompositionRunRequest) => Promise<void>;
    onPersistedPreview?: (run: KnowledgeDecompositionRun) => Promise<void> | void;
}

type Granularity = 'SECTION' | 'HYBRID' | 'ATOMIC';

const FRAGMENT_TYPE_LABELS: Record<string, string> = {
    FEATURE_GOAL: 'Цель',
    BUSINESS_RULE: 'Правило',
    WORKFLOW: 'Процесс',
    INTEGRATION_FLOW: 'Интеграция',
    INTEGRATION_EVENT: 'Событие',
    API_CONTRACT: 'API',
    CONFIGURATION: 'Конфиг',
    DATA_CONTRACT: 'Данные',
    TEST_DATA: 'Набор данных',
    NON_FUNCTIONAL_REQUIREMENT: 'НФТ',
    OPEN_QUESTION: 'Вопрос',
    REFERENCE: 'Ссылка',
    REQUIREMENT: 'Требование',
};

const QUALITY_LABELS: Record<string, string> = {
    PASS: 'Пройдено',
    PASS_WITH_WARNINGS: 'Есть предупреждения',
    REQUIRES_REVIEW: 'Нужна проверка',
    FAIL: 'Не пройдено',
};

const GRANULARITY_LABELS: Record<Granularity, string> = {
    SECTION: 'Секции',
    HYBRID: 'Гибридно',
    ATOMIC: 'Атомарно',
};

const EVENT_STAGE_LABELS: Record<string, string> = {
    RUN_CREATED: 'Запуск создан',
    STRUCTURE_PARSE: 'Разбор структуры',
    FRAGMENT_BUILD: 'Сборка фрагментов',
    QUALITY_GATE: 'Проверка качества',
    PREVIEW_READY: 'Предпросмотр готов',
    PREVIEW_FAILED: 'Предпросмотр не выполнен',
};

const EVENT_STATUS_LABELS: Record<string, string> = {
    RUNNING: 'Выполняется',
    COMPLETED: 'Завершено',
    FAILED: 'Ошибка',
};

const REVIEW_STATUS_LABELS: Record<string, string> = {
    PENDING: 'На ревью',
    ACCEPTED: 'Принят',
    REJECTED: 'Отклонен',
    NEEDS_CHANGES: 'Нужны правки',
};

const RELATION_LABELS: Record<string, string> = {
    DEPENDS_ON: 'Зависит',
    REFINES: 'Уточняет',
    IMPLEMENTS: 'Реализует',
    PRODUCES_EVENT: 'Порождает событие',
    CONSUMES_EVENT: 'Потребляет событие',
    USES_CONFIGURATION: 'Использует конфиг',
    CALLS_API: 'Вызывает API',
    USES_TEST_DATA: 'Использует данные',
    CONFLICTS_WITH: 'Конфликтует',
    DUPLICATES: 'Дубликат',
    RELATED_TO: 'Связан',
};

type TooltipInfo = {
    name: string;
    description: string;
};

const DECOMPOSITION_TOOLTIP_INFO: Record<string, TooltipInfo> = {
    granularity: {
        name: 'Гранулярность',
        description: 'Определяет размер итоговых фрагментов аналитики. Секции подходят для крупных разделов, атомарный режим выделяет максимально мелкие требования, гибридный режим балансирует читаемость и детализацию.',
    },
    maxSectionChars: {
        name: 'Макс. символов в секции',
        description: 'Ограничивает размер блока, который агенты анализируют за один проход. Меньшее значение повышает точность границ, большее сохраняет широкий контекст для сложных разделов.',
    },
    preserveHeadingTree: {
        name: 'Дерево заголовков',
        description: 'Сохраняет иерархию исходного документа: разделы, подразделы и вложенные блоки. Это помогает связать фрагменты с местом в аналитике и упростить последующую генерацию тест-кейсов.',
    },
    generateDrafts: {
        name: 'Черновики тестов',
        description: 'Просит пайплайн сразу подготовить черновые тестовые идеи по найденным требованиям. Для чистой декомпозиции можно выключить, а черновики создать позже из предпросмотра.',
    },
    agents: {
        name: 'Агенты декомпозиции',
        description: 'Набор специализированных агентов, которые ищут структуру, требования, API, правила, риски, связи и данные. Чем больше агентов включено, тем богаче анализ, но тем выше стоимость и длительность запуска.',
    },
    toggleAllAgents: {
        name: 'Массовый выбор агентов',
        description: 'Быстро включает или отключает всех агентов. Удобно, если нужно собрать узкую конфигурацию вручную или вернуться к полному продуктовому анализу.',
    },
    preview: {
        name: 'Предпросмотр',
        description: 'Запускает декомпозицию без сохранения результата в базу знаний. Используйте для проверки качества фрагментов, цитат, дублей и рисков перед фиксацией.',
    },
    retry: {
        name: 'Повторить',
        description: 'Повторяет последний предпросмотр с текущими настройками и выбранным набором агентов. Доступно после успешного или ошибочного запуска предпросмотра.',
    },
    save: {
        name: 'Сохранить',
        description: 'Сохраняет подтверждённый предпросмотр в базу знаний или запускает постоянную декомпозицию, если предпросмотр ещё не создан.',
    },
};

const GRANULARITY_TOOLTIP_INFO: Record<Granularity, TooltipInfo> = {
    SECTION: {
        name: 'Секции',
        description: 'Создаёт крупные фрагменты по разделам документа. Подходит для первичного обзора аналитики и сохранения контекста больших блоков.',
    },
    HYBRID: {
        name: 'Гибридно',
        description: 'Комбинирует секции и атомарные требования. Обычно лучший режим для продуктовой аналитики: сохраняет структуру и выделяет проверяемые требования.',
    },
    ATOMIC: {
        name: 'Атомарно',
        description: 'Дробит аналитику на максимально маленькие проверяемые фрагменты. Полезно для генерации тест-кейсов, но может увеличить число элементов для ревью.',
    },
};

const TooltipBody: FC<{ info: TooltipInfo }> = ({ info }) => (
    <div className={styles.tooltipBody}>
        <div className={styles.tooltipName}>{info.name}</div>
        <div className={styles.tooltipDescription}>{info.description}</div>
    </div>
);

const DecompositionTooltip: FC<{
    info: TooltipInfo;
    children: React.ReactElement;
    position?: 'top' | 'bottom' | 'left' | 'right';
}> = ({ info, children, position = 'top' }) => (
    <Tooltip content={<TooltipBody info={info} />} position={position}>
        {children}
    </Tooltip>
);

const DecompositionLabel: FC<{ tooltipKey: keyof typeof DECOMPOSITION_TOOLTIP_INFO; children: React.ReactNode }> = ({
    tooltipKey,
    children,
}) => (
    <DecompositionTooltip info={DECOMPOSITION_TOOLTIP_INFO[tooltipKey]}>
        <span className={styles.labelWithTooltip}>{children}</span>
    </DecompositionTooltip>
);

const formatScore = (value?: number | null) => `${Math.round((value ?? 0) * 100)}%`;

const parseArtifactPayload = (value: string): Record<string, any> => {
    const trimmed = value.trim();
    if (!trimmed) {
        return {};
    }
    const parsed = JSON.parse(trimmed);
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? parsed : {};
};

const safeParseArtifactPayload = (value: string): Record<string, any> => {
    try {
        return parseArtifactPayload(value);
    } catch {
        return {};
    }
};

const mergePayloadWithTemplate = (
    currentPayloadText: string,
    category?: KnowledgeDecompositionCategory,
): Record<string, any> => {
    const currentPayload = safeParseArtifactPayload(currentPayloadText);
    const template = category?.outputTemplate ?? {};
    return Object.entries(template).reduce<Record<string, any>>((payload, [key, value]) => {
        if (payload[key] === undefined || payload[key] === null || payload[key] === '') {
            payload[key] = typeof value === 'string' ? '' : value;
        }
        return payload;
    }, { ...currentPayload });
};

const categoryRequiredFields = (category?: KnowledgeDecompositionCategory) => {
    const rules = category?.validationRules ?? {};
    const values = [
        ...(Array.isArray(rules.required) ? rules.required : []),
        ...(Array.isArray(rules.requiredAll) ? rules.requiredAll : []),
        ...(Array.isArray(rules.requiredAny) ? rules.requiredAny : []),
    ];
    return Array.from(new Set(values.map(String).filter(Boolean)));
};

const missingCategoryPayloadFields = (
    payloadText: string,
    category?: KnowledgeDecompositionCategory,
) => {
    const payload = safeParseArtifactPayload(payloadText);
    return categoryRequiredFields(category).filter((field) => {
        const value = payload[field];
        if (value === undefined || value === null) {
            return true;
        }
        if (typeof value === 'string') {
            return value.trim().length === 0;
        }
        if (Array.isArray(value)) {
            return value.length === 0;
        }
        if (typeof value === 'object') {
            return Object.keys(value).length === 0;
        }
        return false;
    });
};

const matchingHintValues = (category?: KnowledgeDecompositionCategory, key?: string) => {
    const value = key ? category?.matchingHints?.[key] : undefined;
    return Array.isArray(value) ? value.map(String).filter(Boolean) : [];
};

const fragmentClassificationReason = (fragment?: KnowledgeAnalysisFragment | null) => {
    if (!fragment) {
        return '';
    }
    const metadata = fragment.metadata ?? {};
    const payload = fragment.artifactPayload ?? {};
    const candidates = [
        metadata.classificationReason,
        metadata.categoryReason,
        metadata.categorySelectionReason,
        metadata.matchingReason,
        payload.classificationReason,
        payload.categoryReason,
    ];
    return candidates
        .map((value) => typeof value === 'string' ? value.trim() : '')
        .find(Boolean) ?? '';
};

const sortFragments = (fragments: KnowledgeAnalysisFragment[]) => {
    return [...fragments].sort((a, b) => (a.sourceOrder ?? 0) - (b.sourceOrder ?? 0));
};

const categoryToAgentSpec = (category: KnowledgeDecompositionCategory) => ({
    id: category.id,
    key: category.key,
    name: category.name,
    description: category.description,
    formationRules: category.formationRules,
    outputTemplate: category.outputTemplate ?? {},
    validationRules: category.validationRules ?? {},
    matchingHints: category.matchingHints ?? {},
    examples: category.examples ?? [],
    defaultFragmentType: category.defaultFragmentType,
    defaultRequirementType: category.defaultRequirementType,
    defaultPriority: category.defaultPriority,
});

const agentTooltipInfo = (definition: KnowledgeAgentDefinition): TooltipInfo => ({
    name: definition.name || definition.configKey,
    description: [definition.purpose, definition.instruction].filter(Boolean).join(' '),
});

const FRAGMENT_ROW_HEIGHT = 142;
const FRAGMENT_LIST_VIEWPORT = 560;

export const KnowledgeDecompositionConstructorPanel: FC<KnowledgeDecompositionConstructorPanelProps> = ({
    pageId,
    spaceId,
    isOpen,
    isPersisting = false,
    onClose,
    onPersist,
    onPersistedPreview,
}) => {
    const [granularity, setGranularity] = useState<Granularity>('HYBRID');
    const [maxSectionChars, setMaxSectionChars] = useState(9000);
    const [preserveHeadingTree, setPreserveHeadingTree] = useState(true);
    const [generateDrafts, setGenerateDrafts] = useState(false);
    const [agents, setAgents] = useState<Record<string, boolean>>({});
    const [agentDefinitions, setAgentDefinitions] = useState<KnowledgeAgentDefinition[]>([]);
    const [preview, setPreview] = useState<KnowledgeDecompositionPreviewResponse | null>(null);
    const [runHistory, setRunHistory] = useState<KnowledgeDecompositionRun[]>([]);
    const [relations, setRelations] = useState<KnowledgeAnalysisFragmentRelation[]>([]);
    const [categories, setCategories] = useState<KnowledgeDecompositionCategory[]>([]);
    const [selectedCategoryKeys, setSelectedCategoryKeys] = useState<string[]>([]);
    const [selectedFragmentId, setSelectedFragmentId] = useState<string | null>(null);
    const [selectedFragmentIds, setSelectedFragmentIds] = useState<string[]>([]);
    const [reviewFilter, setReviewFilter] = useState('ALL');
    const [typeFilter, setTypeFilter] = useState('ALL');
    const [categoryFilter, setCategoryFilter] = useState('ALL');
    const [bulkCategoryKey, setBulkCategoryKey] = useState('');
    const [fragmentListScrollTop, setFragmentListScrollTop] = useState(0);
    const [fragmentDraft, setFragmentDraft] = useState({
        title: '',
        content: '',
        sourcePath: '',
        sourceSnippet: '',
        categoryKey: '',
        artifactPayloadText: '{}',
        reviewStatus: 'PENDING',
        reviewComment: '',
    });
    const [draftProjectId, setDraftProjectId] = useState('');
    const [createFullTestCases, setCreateFullTestCases] = useState(false);
    const [draftReport, setDraftReport] = useState<KnowledgeDecompositionDraftGenerationResponse | null>(null);
    const [isPreviewing, setIsPreviewing] = useState(false);
    const [isSavingReview, setIsSavingReview] = useState(false);
    const [isMergingFragments, setIsMergingFragments] = useState(false);
    const [isSplittingFragment, setIsSplittingFragment] = useState(false);
    const [isPersistingPreview, setIsPersistingPreview] = useState(false);
    const [isGeneratingDrafts, setIsGeneratingDrafts] = useState(false);
    const [isRetrying, setIsRetrying] = useState(false);
    const [error, setError] = useState<string | null>(null);

    const loadRunHistory = useCallback(async () => {
        if (!pageId) {
            setRunHistory([]);
            return;
        }
        try {
            const runs = await knowledgeApi.getPageDecompositionRuns(pageId);
            setRunHistory(runs.slice(0, 8));
        } catch {
            setRunHistory([]);
        }
    }, [pageId]);

    const loadRelations = useCallback(async (runId: string) => {
        try {
            const loadedRelations = await knowledgeApi.getKnowledgeDecompositionRunRelations(runId);
            setRelations(loadedRelations);
        } catch {
            setRelations([]);
        }
    }, []);

    const loadCategories = useCallback(async () => {
        try {
            const loadedCategories = await knowledgeApi.getKnowledgeDecompositionCategories({
                spaceId: spaceId ?? null,
                includeDisabled: false,
            });
            setCategories(loadedCategories);
            setSelectedCategoryKeys((currentKeys) => {
                const enabledKeys = loadedCategories.map((category) => category.key);
                if (currentKeys.length === 0) {
                    return enabledKeys;
                }
                return currentKeys.filter((key) => enabledKeys.includes(key));
            });
        } catch {
            setCategories([]);
            setSelectedCategoryKeys([]);
        }
    }, [spaceId]);

    const loadAgentCatalog = useCallback(async () => {
        try {
            const loadedAgents = await knowledgeApi.getKnowledgeAgentCatalog('L3_SPECIALIST');
            setAgentDefinitions(loadedAgents);
            setAgents((currentAgents) => {
                const nextAgents: Record<string, boolean> = {};
                loadedAgents.forEach((definition) => {
                    nextAgents[definition.configKey] = currentAgents[definition.configKey] ?? definition.enabledByDefault;
                });
                return nextAgents;
            });
        } catch {
            setAgentDefinitions([]);
            setAgents({});
        }
    }, []);

    useEffect(() => {
        if (isOpen) {
            void loadRunHistory();
            void loadCategories();
            void loadAgentCatalog();
        }
    }, [isOpen, loadAgentCatalog, loadCategories, loadRunHistory]);

    const selectedCategorySpecs = useMemo(() => {
        const selected = categories.filter((category) => selectedCategoryKeys.includes(category.key));
        return selected.map(categoryToAgentSpec);
    }, [categories, selectedCategoryKeys]);

    const categoriesByKey = useMemo(() => {
        return categories.reduce<Record<string, KnowledgeDecompositionCategory>>((index, category) => {
            index[category.key] = category;
            return index;
        }, {});
    }, [categories]);

    const buildConfig = useCallback(() => {
        const fragmentTypes = Array.from(new Set(
            selectedCategorySpecs
                .map((category) => category.defaultFragmentType)
                .filter(Boolean),
        ));
        const config: Record<string, any> = {
            schema: 'knowledge-decomposition-config/v1',
            granularity,
            structure: {
                preserveHeadingTree,
                preserveTables: true,
                preserveCodeBlocks: true,
                maxSectionChars,
                chunkOverlapChars: Math.min(1200, Math.max(300, Math.round(maxSectionChars * 0.1))),
            },
            agents,
            qualityGates: {
                minCoverageScore: 0.85,
                minCitationIntegrity: 0.95,
                maxDuplicateRate: 0.08,
                minAverageTestability: 0.7,
                failOnBlockingOpenQuestions: false,
            },
            draftGeneration: {
                enabled: generateDrafts,
                generatePerFragment: generateDrafts,
                defaultMaxDraftsPerFragment: 6,
            },
            humanReview: {
                requiredBeforePersist: true,
                requiredForLowConfidence: true,
                lowConfidenceThreshold: 0.65,
            },
        };

        if (categories.length > 0) {
            config.decompositionCategories = selectedCategorySpecs;
            config.fragmentTypes = fragmentTypes;
        }

        return config;
    }, [agents, categories.length, generateDrafts, granularity, maxSectionChars, preserveHeadingTree, selectedCategorySpecs]);

    const buildRunRequest = useCallback((runMode: KnowledgeDecompositionRunMode): StartKnowledgeDecompositionRunRequest => ({
        spaceId: spaceId ?? null,
        generateDrafts,
        previewOnly: runMode === 'PREVIEW',
        runMode,
        overrideConfig: buildConfig(),
    }), [buildConfig, generateDrafts, spaceId]);

    const handlePreview = useCallback(async () => {
        if (!pageId) {
            return;
        }

        setIsPreviewing(true);
        setError(null);
        try {
            const response = await knowledgeApi.previewPageDecompositionRun(pageId, {
                spaceId: spaceId ?? null,
                overrideConfig: buildConfig(),
                generateDrafts,
            });
            setPreview(response);
            setSelectedFragmentId(response.fragments[0]?.id ?? null);
            setSelectedFragmentIds([]);
            await loadRelations(response.run.id);
            await loadRunHistory();
            toast.success(`Предпросмотр готов: фрагментов ${response.fragments.length}`);
        } catch (previewError) {
            const message = previewError instanceof Error ? previewError.message : 'Не удалось построить предпросмотр';
            setError(message);
            toast.error(message);
        } finally {
            setIsPreviewing(false);
        }
    }, [buildConfig, generateDrafts, loadRelations, loadRunHistory, pageId, spaceId]);

    const handlePersist = useCallback(async () => {
        if (preview?.run?.id) {
            setIsPersistingPreview(true);
            setError(null);
            try {
                const persistedRun = await knowledgeApi.persistPreviewDecompositionRun(preview.run.id);
                setPreview((currentPreview) => currentPreview
                    ? { ...currentPreview, run: persistedRun }
                    : currentPreview);
                await onPersistedPreview?.(persistedRun);
                await loadRunHistory();
                toast.success(
                    `Предпросмотр сохранен: создано ${persistedRun.createdCount}, обновлено ${persistedRun.updatedCount}, пропущено ${persistedRun.skippedCount}`,
                );
            } catch (persistError) {
                const message = persistError instanceof Error ? persistError.message : 'Не удалось сохранить предпросмотр';
                setError(message);
                toast.error(message);
            } finally {
                setIsPersistingPreview(false);
            }
            return;
        }
        await onPersist(buildRunRequest('PERSIST'));
    }, [buildRunRequest, loadRunHistory, onPersist, onPersistedPreview, preview?.run?.id]);

    const handleSaveFragmentReview = useCallback(async (reviewStatus?: string) => {
        if (!preview?.run?.id || !selectedFragment?.id) {
            return;
        }
        setIsSavingReview(true);
        setError(null);
        try {
            const response = await knowledgeApi.updateKnowledgeDecompositionFragmentReview(
                preview.run.id,
                selectedFragment.id,
                {
                    title: fragmentDraft.title,
                    content: fragmentDraft.content,
                    sourcePath: fragmentDraft.sourcePath || null,
                    sourceSnippet: fragmentDraft.sourceSnippet || null,
                    categoryKey: fragmentDraft.categoryKey || null,
                    categoryId: fragmentDraft.categoryKey ? categoriesByKey[fragmentDraft.categoryKey]?.id ?? null : null,
                    fragmentType: fragmentDraft.categoryKey
                        ? categoriesByKey[fragmentDraft.categoryKey]?.defaultFragmentType ?? selectedFragment.fragmentType
                        : selectedFragment.fragmentType,
                    artifactPayload: parseArtifactPayload(fragmentDraft.artifactPayloadText),
                    reviewStatus: (reviewStatus ?? fragmentDraft.reviewStatus) as any,
                    reviewComment: fragmentDraft.reviewComment || null,
                },
            );
            setPreview(response);
            setSelectedFragmentId(selectedFragment.id);
            await loadRelations(response.run.id);
            toast.success('Фрагмент обновлен');
        } catch (reviewError) {
            const message = reviewError instanceof Error ? reviewError.message : 'Не удалось обновить фрагмент';
            setError(message);
            toast.error(message);
        } finally {
            setIsSavingReview(false);
        }
    }, [categoriesByKey, fragmentDraft, loadRelations, preview?.run?.id, selectedFragmentId]);

    const handleBulkReview = useCallback(async (reviewStatus: 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'NEEDS_CHANGES') => {
        if (!preview?.run?.id || filteredFragments.length === 0) {
            return;
        }
        const targetIds = selectedFragmentIds.length > 0
            ? selectedFragmentIds
            : filteredFragments.map((fragment) => fragment.id);
        const bulkCategory = bulkCategoryKey ? categoriesByKey[bulkCategoryKey] : undefined;
        setIsSavingReview(true);
        setError(null);
        try {
            const response = await knowledgeApi.bulkReviewKnowledgeDecompositionFragments(preview.run.id, {
                fragmentIds: targetIds,
                reviewStatus,
                categoryId: bulkCategory?.id ?? undefined,
                categoryKey: bulkCategory?.key ?? undefined,
                fragmentType: bulkCategory?.defaultFragmentType ?? undefined,
                priority: bulkCategory?.defaultPriority ?? undefined,
                reviewComment: `Массовое действие из конструктора: ${REVIEW_STATUS_LABELS[reviewStatus]}`,
            });
            setPreview(response);
            await loadRelations(response.run.id);
            toast.success(`Обновлено фрагментов: ${targetIds.length}`);
        } catch (bulkError) {
            const message = bulkError instanceof Error ? bulkError.message : 'Не удалось выполнить массовое ревью';
            setError(message);
            toast.error(message);
        } finally {
            setIsSavingReview(false);
        }
    }, [bulkCategoryKey, categoriesByKey, categoryFilter, loadRelations, preview?.fragments, preview?.run?.id, reviewFilter, selectedFragmentIds, typeFilter]);

    const toggleFragmentSelection = useCallback((fragmentId: string) => {
        setSelectedFragmentIds((currentIds) => currentIds.includes(fragmentId)
            ? currentIds.filter((id) => id !== fragmentId)
            : [...currentIds, fragmentId]);
    }, []);

    const handleMergeFragments = useCallback(async () => {
        if (!preview?.run?.id || selectedFragmentIds.length < 2) {
            setError('Для объединения выберите минимум два фрагмента');
            return;
        }
        setIsMergingFragments(true);
        setError(null);
        try {
            const selectedFragments = sortedFragments.filter((fragment) => selectedFragmentIds.includes(fragment.id));
            const selectedTitles = selectedFragments.map((fragment) => fragment.title).filter(Boolean);
            const primaryFragment = selectedFragments[0];
            const response = await knowledgeApi.mergeKnowledgeDecompositionFragments(preview.run.id, {
                fragmentIds: selectedFragmentIds,
                title: selectedTitles.join(' + '),
                categoryId: primaryFragment?.categoryId ?? null,
                categoryKey: primaryFragment?.categoryKey ?? null,
                artifactPayload: primaryFragment?.artifactPayload ?? {},
                reviewStatus: 'ACCEPTED',
                reviewComment: 'Объединено в UI-конструкторе декомпозиции',
            });
            setPreview(response);
            setSelectedFragmentId(selectedFragmentIds[0] ?? response.fragments[0]?.id ?? null);
            setSelectedFragmentIds([]);
            await loadRelations(response.run.id);
            toast.success('Фрагменты объединены');
        } catch (mergeError) {
            const message = mergeError instanceof Error ? mergeError.message : 'Не удалось объединить фрагменты';
            setError(message);
            toast.error(message);
        } finally {
            setIsMergingFragments(false);
        }
    }, [loadRelations, preview?.fragments, preview?.run?.id, selectedFragmentIds]);

    const handleSplitFragment = useCallback(async () => {
        if (!preview?.run?.id || !selectedFragment?.id) {
            return;
        }
        const content = fragmentDraft.content.trim();
        if (content.length < 40) {
            setError('Для разделения нужен содержательный фрагмент');
            return;
        }
        const paragraphs = content.split(/\n{2,}/).filter((part) => part.trim());
        const midpoint = Math.max(1, Math.ceil(paragraphs.length / 2));
        const firstContent = paragraphs.length > 1
            ? paragraphs.slice(0, midpoint).join('\n\n')
            : content.slice(0, Math.ceil(content.length / 2)).trim();
        const secondContent = paragraphs.length > 1
            ? paragraphs.slice(midpoint).join('\n\n')
            : content.slice(Math.ceil(content.length / 2)).trim();
        if (!firstContent || !secondContent) {
            setError('Не удалось автоматически выделить две части фрагмента');
            return;
        }
        setIsSplittingFragment(true);
        setError(null);
        try {
            const response = await knowledgeApi.splitKnowledgeDecompositionFragment(
                preview.run.id,
                selectedFragment.id,
                {
                    reviewStatus: 'NEEDS_CHANGES',
                    reviewComment: 'Разделено в UI-конструкторе декомпозиции',
                    parts: [
                        {
                            title: `${fragmentDraft.title || selectedFragment.title} / часть 1`,
                            content: firstContent,
                            sourcePath: fragmentDraft.sourcePath || selectedFragment.sourcePath,
                            sourceSnippet: fragmentDraft.sourceSnippet || selectedFragment.sourceSnippet,
                            categoryId: selectedFragment.categoryId ?? null,
                            categoryKey: selectedFragment.categoryKey ?? null,
                            fragmentType: selectedFragment.fragmentType,
                            priority: selectedFragment.priority,
                            artifactPayload: selectedFragment.artifactPayload ?? {},
                        },
                        {
                            title: `${fragmentDraft.title || selectedFragment.title} / часть 2`,
                            content: secondContent,
                            sourcePath: fragmentDraft.sourcePath || selectedFragment.sourcePath,
                            sourceSnippet: fragmentDraft.sourceSnippet || selectedFragment.sourceSnippet,
                            categoryId: selectedFragment.categoryId ?? null,
                            categoryKey: selectedFragment.categoryKey ?? null,
                            fragmentType: selectedFragment.fragmentType,
                            priority: selectedFragment.priority,
                            artifactPayload: selectedFragment.artifactPayload ?? {},
                        },
                    ],
                },
            );
            setPreview(response);
            setSelectedFragmentId(selectedFragment.id);
            setSelectedFragmentIds([]);
            await loadRelations(response.run.id);
            toast.success('Фрагмент разделен');
        } catch (splitError) {
            const message = splitError instanceof Error ? splitError.message : 'Не удалось разделить фрагмент';
            setError(message);
            toast.error(message);
        } finally {
            setIsSplittingFragment(false);
        }
    }, [fragmentDraft, loadRelations, preview?.fragments, preview?.run?.id, selectedFragmentId]);

    const handleGenerateDrafts = useCallback(async () => {
        if (!preview?.run?.id) {
            return;
        }
        setIsGeneratingDrafts(true);
        setError(null);
        try {
            const response = await knowledgeApi.generateKnowledgeDecompositionDrafts(preview.run.id, {
                projectId: draftProjectId.trim() || null,
                fragmentIds: sortedFragments
                    .filter((fragment) => fragment.reviewStatus === 'ACCEPTED')
                    .map((fragment) => fragment.id),
                includePending: false,
                includeRejected: false,
                maxDraftsPerFragment: 4,
                createTestCases: createFullTestCases,
            });
            setDraftReport(response);
            toast.success(`Черновиков подготовлено: ${response.fullTestCaseCount}`);
        } catch (draftError) {
            const message = draftError instanceof Error ? draftError.message : 'Не удалось сгенерировать черновики тестов';
            setError(message);
            toast.error(message);
        } finally {
            setIsGeneratingDrafts(false);
        }
    }, [createFullTestCases, draftProjectId, preview?.fragments, preview?.run?.id]);

    const handleRetry = useCallback(async (runId?: string) => {
        const targetRunId = runId ?? preview?.run?.id;
        if (!targetRunId) {
            return;
        }
        setIsRetrying(true);
        setError(null);
        try {
            const response = await knowledgeApi.retryKnowledgeDecompositionRun(targetRunId);
            setPreview(response);
            setSelectedFragmentId(response.fragments[0]?.id ?? null);
            setSelectedFragmentIds([]);
            await loadRelations(response.run.id);
            await loadRunHistory();
            toast.success('Повторный предпросмотр выполнен');
        } catch (retryError) {
            const message = retryError instanceof Error ? retryError.message : 'Не удалось повторить предпросмотр';
            setError(message);
            toast.error(message);
        } finally {
            setIsRetrying(false);
        }
    }, [loadRelations, loadRunHistory, preview?.run?.id]);

    const toggleAgent = useCallback((key: string) => {
        setAgents((currentAgents) => ({
            ...currentAgents,
            [key]: !currentAgents[key],
        }));
    }, []);

    const allAgentsSelected = useMemo(
        () => agentDefinitions.length > 0 && agentDefinitions.every((definition) => agents[definition.configKey]),
        [agentDefinitions, agents],
    );

    const toggleAllAgents = useCallback(() => {
        setAgents(() => agentDefinitions.reduce<Record<string, boolean>>((nextAgents, definition) => {
            nextAgents[definition.configKey] = !allAgentsSelected;
            return nextAgents;
        }, {}));
    }, [agentDefinitions, allAgentsSelected]);

    const toggleCategory = useCallback((categoryKey: string) => {
        setSelectedCategoryKeys((currentKeys) => currentKeys.includes(categoryKey)
            ? currentKeys.filter((key) => key !== categoryKey)
            : [...currentKeys, categoryKey]);
    }, []);

    const allCategoriesSelected = useMemo(
        () => categories.length > 0 && categories.every((category) => selectedCategoryKeys.includes(category.key)),
        [categories, selectedCategoryKeys],
    );

    const toggleAllCategories = useCallback(() => {
        setSelectedCategoryKeys(allCategoriesSelected ? [] : categories.map((category) => category.key));
    }, [allCategoriesSelected, categories]);

    const sortedFragments = useMemo(() => sortFragments(preview?.fragments ?? []), [preview?.fragments]);
    const fragmentTypes = useMemo(() => {
        return Array.from(new Set(sortedFragments.map((fragment) => fragment.fragmentType).filter(Boolean))).sort();
    }, [sortedFragments]);
    const fragmentCategories = useMemo(() => {
        return Array.from(new Set(sortedFragments.map((fragment) => fragment.categoryKey).filter(Boolean) as string[])).sort();
    }, [sortedFragments]);
    const filteredFragments = useMemo(() => sortedFragments.filter((fragment) => {
        const reviewMatches = reviewFilter === 'ALL' || fragment.reviewStatus === reviewFilter;
        const typeMatches = typeFilter === 'ALL' || fragment.fragmentType === typeFilter;
        const categoryMatches = categoryFilter === 'ALL' || fragment.categoryKey === categoryFilter;
        return reviewMatches && typeMatches && categoryMatches;
    }), [categoryFilter, reviewFilter, sortedFragments, typeFilter]);
    const virtualizedFragments = useMemo(() => {
        const startIndex = Math.max(0, Math.floor(fragmentListScrollTop / FRAGMENT_ROW_HEIGHT) - 2);
        const visibleCount = Math.ceil(FRAGMENT_LIST_VIEWPORT / FRAGMENT_ROW_HEIGHT) + 5;
        const endIndex = Math.min(filteredFragments.length, startIndex + visibleCount);
        return {
            items: filteredFragments.slice(startIndex, endIndex),
            paddingTop: startIndex * FRAGMENT_ROW_HEIGHT,
            paddingBottom: Math.max(0, (filteredFragments.length - endIndex) * FRAGMENT_ROW_HEIGHT),
        };
    }, [filteredFragments, fragmentListScrollTop]);
    const selectedFragment = useMemo(() => {
        return sortedFragments.find((fragment) => fragment.id === selectedFragmentId)
            ?? filteredFragments[0]
            ?? null;
    }, [filteredFragments, selectedFragmentId, sortedFragments]);
    const selectedRelations = useMemo(() => {
        if (!selectedFragment?.id) {
            return [];
        }
        return relations.filter((relation) =>
            relation.sourceFragmentId === selectedFragment.id || relation.targetFragmentId === selectedFragment.id
        );
    }, [relations, selectedFragment?.id]);
    const selectedDraftCategory = useMemo(
        () => categoriesByKey[fragmentDraft.categoryKey],
        [categoriesByKey, fragmentDraft.categoryKey],
    );
    const selectedDraftRequiredFields = useMemo(
        () => categoryRequiredFields(selectedDraftCategory),
        [selectedDraftCategory],
    );
    const selectedDraftMissingFields = useMemo(
        () => missingCategoryPayloadFields(fragmentDraft.artifactPayloadText, selectedDraftCategory),
        [fragmentDraft.artifactPayloadText, selectedDraftCategory],
    );
    const selectedDraftKeywords = useMemo(
        () => matchingHintValues(selectedDraftCategory, 'keywords'),
        [selectedDraftCategory],
    );
    const selectedDraftPatterns = useMemo(
        () => matchingHintValues(selectedDraftCategory, 'patterns'),
        [selectedDraftCategory],
    );
    const handleFragmentCategoryChange = useCallback((categoryKey: string) => {
        setFragmentDraft((draft) => {
            const category = categoriesByKey[categoryKey];
            const nextPayload = category
                ? mergePayloadWithTemplate(draft.artifactPayloadText, category)
                : safeParseArtifactPayload(draft.artifactPayloadText);
            return {
                ...draft,
                categoryKey,
                artifactPayloadText: JSON.stringify(nextPayload, null, 2),
            };
        });
    }, [categoriesByKey]);

    useEffect(() => {
        if (!selectedFragment) {
            setSelectedFragmentId(null);
            return;
        }
        if (selectedFragment.id !== selectedFragmentId) {
            setSelectedFragmentId(selectedFragment.id);
        }
        setFragmentDraft({
            title: selectedFragment.title ?? '',
            content: selectedFragment.content ?? '',
            sourcePath: selectedFragment.sourcePath ?? '',
            sourceSnippet: selectedFragment.sourceSnippet ?? '',
            categoryKey: selectedFragment.categoryKey ?? '',
            artifactPayloadText: JSON.stringify(selectedFragment.artifactPayload ?? {}, null, 2),
            reviewStatus: selectedFragment.reviewStatus ?? 'PENDING',
            reviewComment: '',
        });
    }, [selectedFragment?.id]);

    useEffect(() => {
        setSelectedFragmentIds((currentIds) => currentIds.filter((id) =>
            sortedFragments.some((fragment) => fragment.id === id)
        ));
    }, [sortedFragments]);

    useEffect(() => {
        if (!isOpen) {
            return undefined;
        }

        const previousOverflow = document.body.style.overflow;
        document.body.style.overflow = 'hidden';

        const handleKeyDown = (event: KeyboardEvent) => {
            if (event.key === 'Escape') {
                onClose();
            }
        };

        window.addEventListener('keydown', handleKeyDown);

        return () => {
            document.body.style.overflow = previousOverflow;
            window.removeEventListener('keydown', handleKeyDown);
        };
    }, [isOpen, onClose]);

    if (!isOpen) {
        return null;
    }

    if (typeof document === 'undefined') {
        return null;
    }

    return createPortal(
        <div className={styles.modalOverlay}>
        <aside
            className={styles.panel}
            role="dialog"
            aria-modal="true"
            aria-labelledby="knowledge-decomposition-title"
        >
            <div className={styles.header}>
                <div>
                    <h2 id="knowledge-decomposition-title">Декомпозиция</h2>
                </div>
                <button className={styles.iconButton} type="button" onClick={onClose} aria-label="Закрыть">
                    <X size={16} />
                </button>
            </div>

            {error && <div className={styles.error}>{error}</div>}

            <section className={styles.section}>
                <h3>
                    <DecompositionLabel tooltipKey="granularity">Гранулярность</DecompositionLabel>
                </h3>
                <div className={styles.segmented}>
                    {(['SECTION', 'HYBRID', 'ATOMIC'] as Granularity[]).map((mode) => (
                        <DecompositionTooltip key={mode} info={GRANULARITY_TOOLTIP_INFO[mode]}>
                            <button
                                type="button"
                                className={mode === granularity ? styles.segmentActive : styles.segment}
                                onClick={() => setGranularity(mode)}
                            >
                                {GRANULARITY_LABELS[mode]}
                            </button>
                        </DecompositionTooltip>
                    ))}
                </div>

                <label className={styles.field}>
                    <span>
                        <DecompositionLabel tooltipKey="maxSectionChars">Макс. символов в секции</DecompositionLabel>
                    </span>
                    <input
                        className={styles.input}
                        type="number"
                        min={1500}
                        max={30000}
                        step={500}
                        value={maxSectionChars}
                        onChange={(event) => setMaxSectionChars(Number(event.target.value))}
                    />
                </label>

                <label className={styles.checkbox}>
                    <input
                        type="checkbox"
                        checked={preserveHeadingTree}
                        onChange={(event) => setPreserveHeadingTree(event.target.checked)}
                    />
                    <DecompositionLabel tooltipKey="preserveHeadingTree">Сохранять дерево заголовков</DecompositionLabel>
                </label>
                <label className={styles.checkbox}>
                    <input
                        type="checkbox"
                        checked={generateDrafts}
                        onChange={(event) => setGenerateDrafts(event.target.checked)}
                    />
                    <DecompositionLabel tooltipKey="generateDrafts">Генерировать черновики тестов</DecompositionLabel>
                </label>
            </section>

            <section className={styles.section}>
                <div className={styles.sectionHeader}>
                    <h3>Категории</h3>
                    <button
                        type="button"
                        className={styles.sectionHeaderAction}
                        onClick={toggleAllCategories}
                        disabled={categories.length === 0}
                    >
                        <CheckCircle size={14} />
                        <span>{allCategoriesSelected ? 'Снять все' : 'Выбрать все'}</span>
                    </button>
                </div>
                <div className={styles.categoryGrid}>
                    {categories.map((category) => {
                        const selected = selectedCategoryKeys.includes(category.key);
                        return (
                            <button
                                key={category.id}
                                type="button"
                                className={selected ? styles.categoryActive : styles.category}
                                onClick={() => toggleCategory(category.key)}
                            >
                                {selected && <Check size={12} />}
                                <span>{category.name}</span>
                                <code>{category.key}</code>
                            </button>
                        );
                    })}
                    {categories.length === 0 && <span className={styles.muted}>Активные категории не найдены</span>}
                </div>
            </section>

            <section className={styles.section}>
                <div className={styles.sectionHeader}>
                    <h3>
                        <DecompositionLabel tooltipKey="agents">Агенты</DecompositionLabel>
                    </h3>
                    <DecompositionTooltip info={DECOMPOSITION_TOOLTIP_INFO.toggleAllAgents}>
                        <button
                            type="button"
                            className={styles.sectionHeaderAction}
                            onClick={toggleAllAgents}
                            aria-label={allAgentsSelected ? 'Снять выбор всех агентов' : 'Выбрать всех агентов'}
                        >
                            <CheckCircle size={14} />
                            <span>{allAgentsSelected ? 'Снять все' : 'Выбрать все'}</span>
                        </button>
                    </DecompositionTooltip>
                </div>
                <div className={styles.agentGrid}>
                    {agentDefinitions.map((definition) => (
                        <DecompositionTooltip key={definition.configKey} info={agentTooltipInfo(definition)}>
                            <button
                                type="button"
                                className={agents[definition.configKey] ? styles.agentActive : styles.agent}
                                onClick={() => toggleAgent(definition.configKey)}
                            >
                                {agents[definition.configKey] && <Check size={12} />}
                                <span>{definition.name}</span>
                            </button>
                        </DecompositionTooltip>
                    ))}
                    {agentDefinitions.length === 0 && <span className={styles.muted}>Каталог агентов не загружен</span>}
                </div>
            </section>

            <div className={styles.actions}>
                <DecompositionTooltip info={DECOMPOSITION_TOOLTIP_INFO.preview}>
                    <Button
                        type="button"
                        variant="secondary"
                        icon={isPreviewing ? <Loader2 size={16} className={styles.spinner} /> : <Play size={16} />}
                        onClick={() => void handlePreview()}
                        disabled={!pageId || isPreviewing}
                    >
                        Предпросмотр
                    </Button>
                </DecompositionTooltip>
                <DecompositionTooltip info={DECOMPOSITION_TOOLTIP_INFO.retry}>
                    <Button
                        type="button"
                        variant="secondary"
                        icon={isRetrying ? <Loader2 size={16} className={styles.spinner} /> : <RefreshCw size={16} />}
                        onClick={() => void handleRetry()}
                        disabled={!preview?.run?.id || isRetrying}
                    >
                        Повторить
                    </Button>
                </DecompositionTooltip>
                <DecompositionTooltip info={DECOMPOSITION_TOOLTIP_INFO.save}>
                    <Button
                        type="button"
                        variant="primary"
                        icon={isPersisting || isPersistingPreview ? <Loader2 size={16} className={styles.spinner} /> : <GitBranch size={16} />}
                        onClick={() => void handlePersist()}
                        disabled={!pageId || isPersisting || isPersistingPreview}
                        title={preview?.run?.id ? 'Сохранить предпросмотр' : undefined}
                        data-testid="decomposition-save-preview"
                    >
                        Сохранить
                    </Button>
                </DecompositionTooltip>
            </div>

            {preview && (
                <section className={styles.preview}>
                    <div className={styles.qualityBar}>
                        <div>
                            <span className={styles.muted}>Качество</span>
                            <strong>{QUALITY_LABELS[preview.quality.qualityStatus] ?? preview.quality.qualityStatus}</strong>
                        </div>
                        <div>
                            <span className={styles.muted}>Оценка</span>
                            <strong>{formatScore(preview.quality.qualityScore)}</strong>
                        </div>
                        <div>
                            <span className={styles.muted}>Фрагменты</span>
                            <strong>{preview.quality.totalFragments}</strong>
                        </div>
                        <div>
                            <span className={styles.muted}>Ревью</span>
                            <strong>{preview.quality.reviewAcceptedCount ?? 0}/{preview.quality.totalFragments}</strong>
                        </div>
                        <div>
                            <span className={styles.muted}>Цитирование</span>
                            <strong>{formatScore(preview.quality.citationIntegrity)}</strong>
                        </div>
                        <div>
                            <span className={styles.muted}>Стоимость</span>
                            <strong>${(preview.quality.estimatedLlmCost ?? 0).toFixed(4)}</strong>
                        </div>
                    </div>

                    {Boolean(preview.quality.blockingIssues?.length) && (
                        <div className={styles.blockingList}>
                            {preview.quality.blockingIssues?.map((issue) => (
                                <span key={issue}>{issue}</span>
                            ))}
                        </div>
                    )}

                    {preview.quality.warnings.length > 0 && (
                        <div className={styles.warningList}>
                            {preview.quality.warnings.map((warning) => (
                                <span key={warning}>{warning}</span>
                            ))}
                        </div>
                    )}

                    <div className={styles.typeCounts}>
                        <span>Режим: {preview.quality.extractionMode ?? 'UNKNOWN'}</span>
                        <span>Fallback: {preview.quality.fallbackUsed ? 'да' : 'нет'}</span>
                        <span>High-risk: {preview.quality.highRiskCount ?? 0}</span>
                        <span>Low-testability: {preview.quality.lowTestabilityCount ?? 0}</span>
                        <span>Без категории: {preview.quality.missingCategoryCount ?? 0}</span>
                        <span>Category issues: {preview.quality.categoryValidationIssueCount ?? 0}</span>
                        <span>Дубли: {preview.quality.duplicateCount ?? 0}</span>
                        <span>Без источника: {preview.quality.missingCitationCount ?? 0}</span>
                        {Object.entries(preview.quality.countsByType).map(([type, count]) => (
                            <span key={type}>
                                {FRAGMENT_TYPE_LABELS[type] ?? type}: {count}
                            </span>
                        ))}
                        {fragmentCategories.map((categoryKey) => (
                            <span key={`category-${categoryKey}`}>
                                {categoriesByKey[categoryKey]?.name ?? categoryKey}: {sortedFragments.filter((fragment) => fragment.categoryKey === categoryKey).length}
                            </span>
                        ))}
                    </div>

                    {Boolean(preview.quality.categoryQuality?.length) && (
                        <div className={styles.categoryQualityGrid}>
                            {preview.quality.categoryQuality?.map((category) => (
                                <div key={category.categoryKey} className={styles.categoryQualityItem}>
                                    <strong>{category.categoryName}</strong>
                                    <span>{category.fragmentCount} фр. · conf {formatScore(category.averageConfidence)} · miss {category.missingRequiredFieldCount}</span>
                                    {category.issues.slice(0, 2).map((issue) => <small key={issue}>{issue}</small>)}
                                </div>
                            ))}
                        </div>
                    )}

                    {Boolean(preview.quality.recommendations?.length) && (
                        <div className={styles.warningList}>
                            {preview.quality.recommendations?.map((recommendation) => (
                                <span key={recommendation}>{recommendation}</span>
                            ))}
                        </div>
                    )}

                    <div className={styles.reviewToolbar}>
                        <select className={styles.select} value={reviewFilter} onChange={(event) => setReviewFilter(event.target.value)}>
                            <option value="ALL">Все статусы</option>
                            {Object.entries(REVIEW_STATUS_LABELS).map(([status, label]) => (
                                <option key={status} value={status}>{label}</option>
                            ))}
                        </select>
                        <select className={styles.select} value={typeFilter} onChange={(event) => setTypeFilter(event.target.value)}>
                            <option value="ALL">Все типы</option>
                            {fragmentTypes.map((type) => (
                                <option key={type} value={type}>{FRAGMENT_TYPE_LABELS[type] ?? type}</option>
                            ))}
                        </select>
                        <select className={styles.select} value={categoryFilter} onChange={(event) => setCategoryFilter(event.target.value)}>
                            <option value="ALL">Все категории</option>
                            {fragmentCategories.map((categoryKey) => (
                                <option key={categoryKey} value={categoryKey}>
                                    {categoriesByKey[categoryKey]?.name ?? categoryKey}
                                </option>
                            ))}
                        </select>
                        <select
                            aria-label="Массовая категория"
                            className={styles.select}
                            value={bulkCategoryKey}
                            onChange={(event) => setBulkCategoryKey(event.target.value)}
                        >
                            <option value="">Категорию не менять</option>
                            {categories.map((category) => (
                                <option key={category.id} value={category.key}>{category.name}</option>
                            ))}
                        </select>
                        <Button
                            type="button"
                            size="small"
                            variant="secondary"
                            icon={isSavingReview ? <Loader2 size={14} className={styles.spinner} /> : <ListChecks size={14} />}
                            onClick={() => void handleBulkReview('PENDING')}
                            disabled={isSavingReview || !bulkCategoryKey || filteredFragments.length === 0}
                        >
                            Категоризовать
                        </Button>
                        <Button
                            type="button"
                            size="small"
                            variant="secondary"
                            icon={isSavingReview ? <Loader2 size={14} className={styles.spinner} /> : <CheckCircle size={14} />}
                            onClick={() => void handleBulkReview('ACCEPTED')}
                            disabled={isSavingReview || filteredFragments.length === 0}
                        >
                            Принять
                        </Button>
                        <Button
                            type="button"
                            size="small"
                            variant="secondary"
                            icon={isSavingReview ? <Loader2 size={14} className={styles.spinner} /> : <X size={14} />}
                            onClick={() => void handleBulkReview('REJECTED')}
                            disabled={isSavingReview || filteredFragments.length === 0}
                        >
                            Отклонить
                        </Button>
                        <Button
                            type="button"
                            size="small"
                            variant="secondary"
                            icon={isMergingFragments ? <Loader2 size={14} className={styles.spinner} /> : <GitBranch size={14} />}
                            onClick={() => void handleMergeFragments()}
                            disabled={isMergingFragments || selectedFragmentIds.length < 2}
                        >
                            Объединить {selectedFragmentIds.length > 0 ? selectedFragmentIds.length : ''}
                        </Button>
                        <Button
                            type="button"
                            size="small"
                            variant="secondary"
                            icon={isSplittingFragment ? <Loader2 size={14} className={styles.spinner} /> : <Scissors size={14} />}
                            onClick={() => void handleSplitFragment()}
                            disabled={isSplittingFragment || !selectedFragment}
                        >
                            Разделить
                        </Button>
                    </div>

                    <div className={styles.reviewWorkspace}>
                        <div
                            className={styles.fragmentList}
                            onScroll={(event) => setFragmentListScrollTop(event.currentTarget.scrollTop)}
                        >
                            <div style={{ paddingTop: virtualizedFragments.paddingTop, paddingBottom: virtualizedFragments.paddingBottom }}>
                                {virtualizedFragments.items.map((fragment) => (
                                    <div
                                        className={fragment.id === selectedFragment?.id ? styles.fragmentSelected : styles.fragment}
                                        key={fragment.id ?? fragment.fragmentId}
                                    >
                                        <div className={styles.fragmentHeader}>
                                            <label className={styles.fragmentCheck}>
                                                <input
                                                    type="checkbox"
                                                    checked={selectedFragmentIds.includes(fragment.id)}
                                                    onChange={() => toggleFragmentSelection(fragment.id)}
                                                />
                                                <span>{FRAGMENT_TYPE_LABELS[fragment.fragmentType] ?? fragment.fragmentType}</span>
                                            </label>
                                            <span>{REVIEW_STATUS_LABELS[fragment.reviewStatus ?? 'PENDING'] ?? fragment.reviewStatus}</span>
                                        </div>
                                        <button
                                            type="button"
                                            className={styles.fragmentOpenButton}
                                            onClick={() => setSelectedFragmentId(fragment.id)}
                                        >
                                            <h4>{fragment.title}</h4>
                                            <p>{fragment.sourceSnippet || fragment.content}</p>
                                            <div className={styles.fragmentMeta}>
                                                <span>{categoriesByKey[fragment.categoryKey ?? '']?.name ?? fragment.categoryKey ?? 'Без категории'}</span>
                                                <span>{fragment.priority ?? 'P3'}</span>
                                                <span>Тест {formatScore(fragment.testabilityScore)}</span>
                                                <span>Риск {formatScore(fragment.riskScore)}</span>
                                                <span>Conf {formatScore(fragment.confidence)}</span>
                                            </div>
                                            {fragmentClassificationReason(fragment) && (
                                                <span className={styles.fragmentReason}>Почему: {fragmentClassificationReason(fragment)}</span>
                                            )}
                                        </button>
                                    </div>
                                ))}
                            </div>
                        </div>

                        {selectedFragment && (
                            <div className={styles.fragmentEditor}>
                                <div className={styles.editorHeader}>
                                    <h3>{FRAGMENT_TYPE_LABELS[selectedFragment.fragmentType] ?? selectedFragment.fragmentType}</h3>
                                    <span>{selectedFragment.sourcePath ?? 'Источник не указан'}</span>
                                </div>
                                <label className={styles.field}>
                                    <span>Заголовок</span>
                                    <input
                                        className={styles.input}
                                        value={fragmentDraft.title}
                                        onChange={(event) => setFragmentDraft((draft) => ({ ...draft, title: event.target.value }))}
                                    />
                                </label>
                                <label className={styles.field}>
                                    <span>Содержимое фрагмента</span>
                                    <textarea
                                        className={styles.textarea}
                                        value={fragmentDraft.content}
                                        onChange={(event) => setFragmentDraft((draft) => ({ ...draft, content: event.target.value }))}
                                    />
                                </label>
                                <label className={styles.field}>
                                    <span>Source path</span>
                                    <input
                                        className={styles.input}
                                        value={fragmentDraft.sourcePath}
                                        onChange={(event) => setFragmentDraft((draft) => ({ ...draft, sourcePath: event.target.value }))}
                                    />
                                </label>
                                <label className={styles.field}>
                                    <span>Категория</span>
                                    <select
                                        className={styles.input}
                                        value={fragmentDraft.categoryKey}
                                        onChange={(event) => handleFragmentCategoryChange(event.target.value)}
                                    >
                                        <option value="">Без категории</option>
                                        {categories.map((category) => (
                                            <option key={category.id} value={category.key}>{category.name}</option>
                                        ))}
                                    </select>
                                </label>
                                {selectedDraftCategory && (
                                    <div className={styles.categoryHintBox}>
                                        <strong>{selectedDraftCategory.name}</strong>
                                        {selectedDraftCategory.formationRules && <p>{selectedDraftCategory.formationRules}</p>}
                                        <div className={styles.typeCounts}>
                                            {selectedDraftRequiredFields.map((field) => (
                                                <span key={`required-${field}`}>
                                                    {selectedDraftMissingFields.includes(field) ? 'нет' : 'ok'}: {field}
                                                </span>
                                            ))}
                                            {selectedDraftKeywords.slice(0, 6).map((keyword) => (
                                                <span key={`hint-keyword-${keyword}`}>kw: {keyword}</span>
                                            ))}
                                            {selectedDraftPatterns.slice(0, 3).map((pattern) => (
                                                <span key={`hint-pattern-${pattern}`}>pattern: {pattern}</span>
                                            ))}
                                        </div>
                                    </div>
                                )}
                                <div className={styles.explainabilityBox}>
                                    <strong>Объяснение классификации</strong>
                                    <span>Категория: {selectedDraftCategory?.name ?? selectedFragment.categoryKey ?? 'Без категории'}</span>
                                    <span>Confidence: {formatScore(selectedFragment.confidence)}</span>
                                    <p>{fragmentClassificationReason(selectedFragment) || 'Причина не сохранена в metadata этого фрагмента.'}</p>
                                </div>
                                <label className={styles.field}>
                                    <span>Цитата источника</span>
                                    <textarea
                                        className={styles.sourceTextarea}
                                        value={fragmentDraft.sourceSnippet}
                                        onChange={(event) => setFragmentDraft((draft) => ({ ...draft, sourceSnippet: event.target.value }))}
                                    />
                                </label>
                                <label className={styles.field}>
                                    <span>Payload артефакта</span>
                                    <textarea
                                        className={`${styles.sourceTextarea} ${selectedDraftMissingFields.length > 0 ? styles.payloadWarning : ''}`}
                                        value={fragmentDraft.artifactPayloadText}
                                        onChange={(event) => setFragmentDraft((draft) => ({ ...draft, artifactPayloadText: event.target.value }))}
                                    />
                                    {selectedDraftMissingFields.length > 0 && (
                                        <span className={styles.fieldHint}>Не заполнены: {selectedDraftMissingFields.join(', ')}</span>
                                    )}
                                </label>
                                <label className={styles.field}>
                                    <span>Комментарий ревью</span>
                                    <input
                                        className={styles.input}
                                        value={fragmentDraft.reviewComment}
                                        onChange={(event) => setFragmentDraft((draft) => ({ ...draft, reviewComment: event.target.value }))}
                                    />
                                </label>
                                <div className={styles.reviewActions}>
                                    <Button
                                        type="button"
                                        size="small"
                                        variant="secondary"
                                        icon={isSavingReview ? <Loader2 size={14} className={styles.spinner} /> : <Edit3 size={14} />}
                                        onClick={() => void handleSaveFragmentReview()}
                                        disabled={isSavingReview}
                                    >
                                        Сохранить
                                    </Button>
                                    <Button type="button" size="small" variant="secondary" onClick={() => void handleSaveFragmentReview('ACCEPTED')} disabled={isSavingReview}>Принять</Button>
                                    <Button type="button" size="small" variant="secondary" onClick={() => void handleSaveFragmentReview('NEEDS_CHANGES')} disabled={isSavingReview}>На правку</Button>
                                    <Button type="button" size="small" variant="secondary" onClick={() => void handleSaveFragmentReview('REJECTED')} disabled={isSavingReview}>Отклонить</Button>
                                </div>
                                <div className={styles.sourceBox}>
                                    <strong>Источник</strong>
                                    <p>{selectedFragment.sourceSnippet || selectedFragment.content}</p>
                                </div>
                                <div className={styles.relationsBox}>
                                    <strong>Связи: {selectedRelations.length}</strong>
                                    {selectedRelations.length === 0 ? (
                                        <span className={styles.muted}>Нет связанных фрагментов</span>
                                    ) : selectedRelations.map((relation) => (
                                        <span key={relation.id}>
                                            {RELATION_LABELS[relation.relationType] ?? relation.relationType}
                                            {' '}({formatScore(relation.confidence)})
                                        </span>
                                    ))}
                                </div>
                            </div>
                        )}
                    </div>

                    <div className={styles.draftPanel}>
                        <div className={styles.inlineForm}>
                            <input
                                className={styles.input}
                                value={draftProjectId}
                                onChange={(event) => setDraftProjectId(event.target.value)}
                                placeholder="projectId для TMS draft"
                            />
                            <label className={styles.compactCheckbox}>
                                <input
                                    type="checkbox"
                                    checked={createFullTestCases}
                                    onChange={(event) => setCreateFullTestCases(event.target.checked)}
                                />
                                <span>Создать TMS test cases</span>
                            </label>
                            <Button
                                type="button"
                                size="small"
                                variant="secondary"
                                icon={isGeneratingDrafts ? <Loader2 size={14} className={styles.spinner} /> : <ListChecks size={14} />}
                                onClick={() => void handleGenerateDrafts()}
                                disabled={isGeneratingDrafts || !preview.run.id}
                            >
                                Черновики
                            </Button>
                        </div>
                        {draftReport && (
                            <div className={styles.draftReport}>
                                <strong>Тест-кейсов: {draftReport.fullTestCaseCount}</strong>
                                <span>Checklist items: {draftReport.draftItemCount}</span>
                                <span>Покрытие: {draftReport.coverageMatrix?.coveragePercentage ?? 0}% ({draftReport.coverageMatrix?.coveredFragmentCount ?? 0}/{draftReport.coverageMatrix?.sourceFragmentCount ?? 0})</span>
                                <span>Групп дублей: {draftReport.duplicateGroups?.length ?? 0}</span>
                                {draftReport.createdTestCaseIds.length > 0 && <span>Создано TMS test cases: {draftReport.createdTestCaseIds.length}</span>}
                                {draftReport.draftId && <span>Draft ID: {draftReport.draftId}</span>}
                                {draftReport.warnings.map((warning) => <span key={warning}>{warning}</span>)}
                                {draftReport.testCases.slice(0, 5).map((item) => (
                                    <span key={item.id}>
                                        {item.title} · {item.type} · {item.review?.verdict ?? 'без ревью'}
                                    </span>
                                ))}
                                {draftReport.coverageMatrix?.rows
                                    ?.filter((row) => row.gaps.length > 0)
                                    .slice(0, 4)
                                    .map((row) => (
                                        <span key={row.sourceFragmentId}>
                                            Gap: {row.sourceFragmentKey ?? row.sourceFragmentId} · {row.gaps.join('; ')}
                                        </span>
                                ))}
                            </div>
                        )}
                    </div>

                    {runHistory.length > 0 && (
                        <div className={styles.eventList}>
                            <strong>История запусков</strong>
                            {runHistory.map((run) => (
                                <div className={styles.event} key={run.id}>
                                    <span>{run.status} · {run.totalFragments} фр. · {run.qualityStatus ?? 'без оценки'}</span>
                                    <button type="button" className={styles.linkButton} onClick={() => void handleRetry(run.id)}>повторить</button>
                                </div>
                            ))}
                        </div>
                    )}

                    <div className={styles.eventList}>
                        <strong>Таймлайн</strong>
                        {preview.events.map((event) => (
                            <div className={styles.event} key={event.id}>
                                <span>{EVENT_STAGE_LABELS[event.stage] ?? event.stage}</span>
                                <strong>{EVENT_STATUS_LABELS[event.status] ?? event.status}</strong>
                            </div>
                        ))}
                    </div>
                </section>
            )}
        </aside>
        </div>,
        document.body
    );
};
