import React, { FC, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { Check, CheckCircle2, Clock, Edit3, ExternalLink, FileText, GitCompare, Loader2, Play, RefreshCcw, Save, Send, ShieldCheck, Sparkles, TriangleAlert, X } from 'lucide-react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import toast from 'react-hot-toast';
import { Button } from '../../../components';
import type {
    ArtifactAgentPreviewResponse,
    ArtifactAgentPreviewRequest,
    ArtifactAgentRevision,
    ArtifactAgentDiff,
    ArtifactAgentPublishedPageDiff,
    ArtifactAgentRun,
    ArtifactAgentRunComparison,
    ArtifactAgentRunEvent,
    ArtifactAgentSkill,
    ArtifactAgentTemplate,
    ArtifactAgentValidationResult,
    ArtifactAgentValidator,
    ArtifactBatchQualityReport,
    ArtifactDecompositionBatch,
    ArtifactDecompositionBatchRun,
    ArtifactWorkerSettings,
    KnowledgeDecompositionProfile,
    KnowledgePageTreeNode,
    PublishArtifactRequest,
} from '../../../types';
import * as knowledgeApi from '../api/knowledgeApi';
import styles from './KnowledgeArtifactAgentPanel.module.css';

interface KnowledgeArtifactAgentPanelProps {
    pageId: string;
    isOpen: boolean;
    onClose: () => void;
}

type ResultTab = 'artifact' | 'checks' | 'citations' | 'timeline' | 'history';
type WorkspaceTab = 'overview' | 'artifact' | 'quality' | 'settings';
type PublishTargetMode = 'new' | 'source' | 'existing';
type FlatTreeNode = KnowledgePageTreeNode & {
    depth: number;
    path: string;
    searchText: string;
};

type BatchRunState = {
    templateId: string;
    templateKey: string;
    templateName: string;
    artifactType: string;
    runId?: string;
    status: string;
    qualityStatus?: string | null;
    qualityScore?: number | null;
    errorMessage?: string | null;
};

type ReviewReason = {
    key: string;
    label: string;
    count: number;
    severity: string;
    mode: ValidationMode;
    details: string[];
    fieldPaths: string[];
    validatorKeys: string[];
};

type ValidationMode = 'DRAFT_PREVIEW' | 'REVIEW_GATE' | 'PUBLISH_GATE' | 'UNKNOWN';

const QUALITY_LABELS: Record<string, string> = {
    PASS: 'Пройдено',
    PASS_WITH_WARNINGS: 'Есть предупреждения',
    REQUIRES_REVIEW: 'Нужно рассмотрение',
    FAIL: 'Провалено',
};

const CHECK_STATUS_LABELS: Record<string, string> = {
    PASS: 'Пройдено',
    WARN: 'Предупреждение',
    FAIL: 'Ошибка',
    SKIPPED: 'Пропущено',
    ERROR: 'Сбой',
};

const TAB_LABELS: Record<ResultTab, string> = {
    artifact: 'Содержимое',
    checks: 'Проверки',
    citations: 'Источники',
    timeline: 'Трассировка',
    history: 'Версии',
};

const WORKSPACE_TAB_LABELS: Record<WorkspaceTab, string> = {
    overview: 'Запуск',
    artifact: 'Артефакт',
    quality: 'Качество',
    settings: 'Настройки',
};

const STATUS_CLASS_BY_CHECK: Record<string, string> = {
    PASS: styles.checkPass,
    WARN: styles.checkWarn,
    FAIL: styles.checkFail,
    SKIPPED: styles.checkMuted,
    ERROR: styles.checkFail,
};

const VALIDATION_MODE_LABELS: Record<ValidationMode, string> = {
    DRAFT_PREVIEW: 'Черновик',
    REVIEW_GATE: 'Ревью',
    PUBLISH_GATE: 'Публикация',
    UNKNOWN: 'Проверка',
};

const VALIDATION_MODE_CLASS: Record<ValidationMode, string> = {
    DRAFT_PREVIEW: styles.checkModeDraft,
    REVIEW_GATE: styles.checkModeReview,
    PUBLISH_GATE: styles.checkModePublish,
    UNKNOWN: styles.checkModeUnknown,
};

const DEFAULT_TEMPLATE_KEY = 'table-description-page';
const DECOMPOSITION_TEMPLATE_KEYS = [
    'table-description-page',
    'table-of-contents-page',
    'section-boundaries-page',
    'requirements-page',
    'processes-page',
    'integration-flows-page',
    'events-page',
    'api-page',
    'configurations-page',
    'data-contracts-page',
    'test-data-page',
    'rule-classification-page',
    'domain-entities-page',
    'dependencies-page',
    'citation-audit-page',
    'deduplication-page',
    'overlaps-page',
    'consistency-audit-page',
    'open-questions-page',
    'testability-page',
    'generation-context-page',
    'titles-page',
    'language-domain-page',
    'version-diff-page',
    'regression-impact-page',
    'review-assistant-page',
    'risk-priority-page',
    'coverage-page',
];
const DECOMPOSITION_TEMPLATE_ORDER = new Map(DECOMPOSITION_TEMPLATE_KEYS.map((key, index) => [key, index]));
const ROOT_TREE_LOCATION = '__root__';
const RUN_PENDING_STATUSES = new Set(['QUEUED', 'RUNNING']);
const RUN_PREVIEW_STATUSES = new Set(['PREVIEW_READY', 'NEEDS_REVIEW', 'APPROVED', 'NEEDS_CHANGES', 'REJECTED', 'PUBLISHED']);
const RUN_FINAL_STATUSES = new Set(['PREVIEW_READY', 'NEEDS_REVIEW', 'APPROVED', 'NEEDS_CHANGES', 'REJECTED', 'PUBLISHED', 'FAILED', 'CANCELLED']);
const BATCH_FINAL_STATUSES = new Set(['COMPLETED', 'NEEDS_REVIEW', 'COMPLETED_WITH_ERRORS', 'CANCELLED']);
const RUN_POLL_DELAY_MS = 2000;
const RUN_POLL_MAX_ATTEMPTS = 360;

const RUN_STATUS_LABELS: Record<string, string> = {
    QUEUED: 'В очереди',
    RUNNING: 'Выполняется',
    PREVIEW_READY: 'Предпросмотр готов',
    NEEDS_REVIEW: 'Ожидает проверки',
    APPROVED: 'Согласован',
    NEEDS_CHANGES: 'Нужны правки',
    REJECTED: 'Отклонен',
    PUBLISHED: 'Опубликован',
    FAILED: 'Ошибка',
    CANCELLED: 'Отменен',
};

const BATCH_STATUS_LABELS: Record<string, string> = {
    PENDING: 'Ожидает постановки',
    QUEUEING: 'Постановка в очередь',
    QUEUED: 'В очереди',
    RUNNING: 'Выполняется',
    COMPLETED: 'Завершен',
    NEEDS_REVIEW: 'Ожидает проверки',
    COMPLETED_WITH_ERRORS: 'Завершен с ошибками',
    CANCELLED: 'Отменен',
    ERROR: 'Ошибка',
};

const EVENT_STATUS_LABELS: Record<string, string> = {
    RUNNING: 'В работе',
    COMPLETED: 'Готово',
    FAILED: 'Ошибка',
};

const BATCH_STAGE_LABELS: Record<string, string> = {
    SOURCE_PREPARE: 'Подготовка источника',
    ARTIFACT_QUEUE: 'Постановка артефактов',
    ARTIFACT_EXECUTION: 'Генерация артефактов',
    FINALIZE: 'Финализация',
    CANCELLED: 'Отменено',
};

const RUN_STAGE_LABELS: Record<string, string> = {
    RUN_CREATED: 'Создание запуска',
    SOURCE_REQUESTED: 'Фиксация источника',
    SOURCE_SELECTION: 'Выбор фрагментов',
    DECOMPOSITION_REUSED: 'Декомпозиция источника',
    SKILL_SELECTION: 'Выбор навыков',
    CONTRACT_BINDING: 'Контракт артефакта',
    QUEUE_DISPATCHED: 'Запуск worker',
    ARTIFACT_SKILL_PIPELINE: 'Генерация артефакта',
    ARTIFACT_BUILD: 'Сборка черновика',
    VALIDATION_REQUESTED: 'Запуск проверок',
    VALIDATION: 'Проверки качества',
    MANUAL_VALIDATION: 'Повторная проверка',
    MANUAL_EDIT: 'Ручная правка',
    REVIEW_APPROVED: 'Согласование',
    REVIEW_NEEDS_CHANGES: 'Запрошены правки',
    REVIEW_REJECTED: 'Отклонение',
    PUBLISHED: 'Публикация',
    CANCELLED: 'Отмена',
    RUN_FAILED: 'Сбой запуска',
    BATCH_STAGE_ARTIFACT_EXECUTION: 'Стадия batch',
    ARTIFACT_BUILD_FAILED: 'Сбой генерации',
    RETRY_REQUESTED: 'Повторный запуск',
    RESUME_REQUESTED: 'Продолжение запуска',
    RESUME_OBSERVED: 'Запуск уже активен',
};

const RUN_STAGE_DESCRIPTIONS: Record<string, string> = {
    RUN_CREATED: 'Создаем run id и сохраняем выбранный шаблон.',
    SOURCE_REQUESTED: 'Закрепляем исходную страницу для фоновой обработки.',
    SOURCE_SELECTION: 'Собираем релевантные фрагменты базы знаний.',
    DECOMPOSITION_REUSED: 'Проверяем, можно ли использовать готовую декомпозицию.',
    SKILL_SELECTION: 'Фиксируем версии навыков, которые будут строить артефакт.',
    CONTRACT_BINDING: 'Привязываем схему артефакта и набор валидаторов.',
    QUEUE_DISPATCHED: 'Worker взял запуск из очереди.',
    ARTIFACT_SKILL_PIPELINE: 'LLM и навыки формируют payload, markdown и ссылки.',
    ARTIFACT_BUILD: 'Сохраняем черновик артефакта и цитаты.',
    VALIDATION: 'Запускаем обязательные проверки качества.',
    MANUAL_VALIDATION: 'Пересчитываем проверки после ручной правки.',
    PUBLISHED: 'Создаем или обновляем страницу базы знаний.',
    RESUME_REQUESTED: 'Возвращаем тот же run в очередь и продолжаем с сохраненными snapshot/options.',
    RESUME_OBSERVED: 'Run уже стоит в очереди или выполняется, продолжаем наблюдение.',
};

const RUN_PROGRESS_STAGE_ORDER = [
    'RUN_CREATED',
    'SOURCE_REQUESTED',
    'SKILL_SELECTION',
    'CONTRACT_BINDING',
    'QUEUE_DISPATCHED',
    'SOURCE_SELECTION',
    'DECOMPOSITION_REUSED',
    'ARTIFACT_SKILL_PIPELINE',
    'ARTIFACT_BUILD',
    'VALIDATION',
];
const RUN_STAGE_INDEX = new Map(RUN_PROGRESS_STAGE_ORDER.map((stage, index) => [stage, index]));
const RUN_ATTEMPT_RESET_STAGES = new Set(['RUN_CREATED', 'RESUME_REQUESTED']);

const TREE_ITEM_TYPE_LABELS: Record<string, string> = {
    PAGE: 'Страница',
    FILE: 'Файл',
    FOLDER: 'Папка',
};

const scoreLabel = (score?: number | null) => `${Math.round((score ?? 0) * 100)}%`;

const toggleKey = (keys: string[], key: string) => (
    keys.includes(key) ? keys.filter(item => item !== key) : [...keys, key]
);

const validationModeForResult = (result: ArtifactAgentValidationResult): ValidationMode => {
    const rawMode = result.metadata?.validationMode ?? result.evidence?.validationMode ?? result.metadata?.phase;
    if (rawMode === 'DRAFT_PREVIEW' || rawMode === 'REVIEW_GATE' || rawMode === 'PUBLISH_GATE') {
        return rawMode;
    }
    const validatorKey = result.validatorKey.toLocaleLowerCase('en-US');
    if (result.metadata?.publishOnly === true || result.evidence?.publishOnly === true || validatorKey.includes('publish-policy')) {
        return 'PUBLISH_GATE';
    }
    if (validatorKey.includes('manual-edit-conflict') || validatorKey.includes('open-questions')
        || validatorKey.includes('manual') || validatorKey.includes('review')) {
        return 'REVIEW_GATE';
    }
    return 'DRAFT_PREVIEW';
};

const isPublishOnlyValidation = (result: ArtifactAgentValidationResult) => validationModeForResult(result) === 'PUBLISH_GATE';

const checkSummary = (results: ArtifactAgentValidationResult[], includePublishOnly = false) => {
    const relevantResults = includePublishOnly ? results : results.filter(result => !isPublishOnlyValidation(result));
    return {
        failed: relevantResults.filter(result => result.status === 'FAIL' || result.status === 'ERROR').length,
        warned: relevantResults.filter(result => result.status === 'WARN').length,
        passed: relevantResults.filter(result => result.status === 'PASS').length,
    };
};

const REVIEW_REASON_LABELS: Record<string, string> = {
    missing_required_fields: 'Не заполнены обязательные поля',
    source_coverage_gap: 'Не хватает покрытия источниками',
    source_conflict: 'Есть конфликт с источником',
    invalid_structure: 'Нарушена структура артефакта',
    publish_policy: 'Проверка публикации',
    manual_review_required: 'Нужно ручное решение',
    validation_issue: 'Другие замечания проверок',
};

const REVIEW_REASON_RANK: Record<string, number> = {
    CRITICAL: 4,
    HIGH: 3,
    MEDIUM: 2,
    LOW: 1,
};

const reviewReasonKey = (result: ArtifactAgentValidationResult) => {
    const validatorKey = result.validatorKey.toLocaleLowerCase('en-US');
    if (isPublishOnlyValidation(result)) {
        return null;
    }
    if (!['FAIL', 'WARN', 'ERROR'].includes(result.status)) {
        return null;
    }
    if (validatorKey.includes('required-fields')) {
        return 'missing_required_fields';
    }
    if (validatorKey.includes('source-coverage') || validatorKey.includes('citation-coverage') || validatorKey.includes('unsupported-facts')) {
        return 'source_coverage_gap';
    }
    if (validatorKey.includes('conflict-with-source') || validatorKey.includes('grounded-citation')) {
        return 'source_conflict';
    }
    if (validatorKey.includes('format') || validatorKey.includes('contract') || validatorKey.includes('structure') || validatorKey.includes('order')) {
        return 'invalid_structure';
    }
    if (validatorKey.includes('open-questions') || validatorKey.includes('manual')) {
        return 'manual_review_required';
    }
    if (validatorKey.includes('publish-policy')) {
        return 'publish_policy';
    }
    return 'validation_issue';
};

const compactEvidenceText = (value: unknown): string => {
    if (typeof value === 'string') {
        return value.trim();
    }
    if (typeof value === 'number' || typeof value === 'boolean') {
        return String(value);
    }
    return '';
};

const validationEvidenceDetails = (result: ArtifactAgentValidationResult, limit = 4): string[] => {
    const details: string[] = [];
    const add = (value: unknown) => {
        const text = compactEvidenceText(value);
        if (text && !details.includes(text) && details.length < limit) {
            details.push(text);
        }
    };
    const addObject = (value: Record<string, any>) => {
        const field = compactEvidenceText(value.fieldPath ?? value.path ?? value.sourcePath ?? value.sourceFragmentKey);
        const message = compactEvidenceText(value.message ?? value.reason ?? value.issue ?? value.sourceSnippet ?? value.snippet);
        add([field, message].filter(Boolean).join(': '));
    };

    if (result.fieldPath) {
        add(result.fieldPath);
    }
    const evidence = result.evidence ?? {};
    [
        'missingFields',
        'missingFieldPaths',
        'uncoveredFields',
        'uncoveredItems',
        'unsupportedFacts',
        'ungroundedCitations',
        'conflicts',
        'duplicates',
        'openQuestions',
        'affectedFields',
        'sourcePaths',
    ].forEach(key => {
        const value = evidence[key];
        if (Array.isArray(value)) {
            value.forEach(item => {
                if (typeof item === 'string') {
                    add(item);
                } else if (item && typeof item === 'object') {
                    addObject(item as Record<string, any>);
                }
            });
        } else if (typeof value === 'string') {
            add(value);
        }
    });
    return details;
};

const reviewReasons = (results: ArtifactAgentValidationResult[]): ReviewReason[] => {
    const grouped = new Map<string, ReviewReason>();
    results.forEach(result => {
        const key = reviewReasonKey(result);
        if (!key) {
            return;
        }
        const existing = grouped.get(key);
        const fieldDetails = validationEvidenceDetails(result, 3);
        const detail = [fieldDetails[0] ?? result.fieldPath, result.message].filter(Boolean).join(': ');
        if (existing) {
            existing.count += 1;
            if ((REVIEW_REASON_RANK[result.severity] ?? 0) > (REVIEW_REASON_RANK[existing.severity] ?? 0)) {
                existing.severity = result.severity;
            }
            if (detail && existing.details.length < 3) {
                existing.details.push(detail);
            }
            fieldDetails.forEach(fieldPath => {
                if (!existing.fieldPaths.includes(fieldPath) && existing.fieldPaths.length < 5) {
                    existing.fieldPaths.push(fieldPath);
                }
            });
            if (!existing.validatorKeys.includes(result.validatorKey)) {
                existing.validatorKeys.push(result.validatorKey);
            }
            return;
        }
        grouped.set(key, {
            key,
            label: REVIEW_REASON_LABELS[key] ?? key,
            count: 1,
            severity: result.severity,
            mode: validationModeForResult(result),
            details: detail ? [detail] : [],
            fieldPaths: fieldDetails,
            validatorKeys: [result.validatorKey],
        });
    });
    return [...grouped.values()]
        .sort((left, right) => (REVIEW_REASON_RANK[right.severity] ?? 0) - (REVIEW_REASON_RANK[left.severity] ?? 0));
};

const normalizeTreeSearch = (value: string) => value.trim().toLocaleLowerCase('ru-RU');

const flattenTree = (
    nodes: KnowledgePageTreeNode[],
    depth = 0,
    parentPath: string[] = [],
): FlatTreeNode[] => nodes.flatMap(node => {
    const pathParts = [...parentPath, node.title].filter(Boolean);
    const path = pathParts.join(' / ');
    const flatNode: FlatTreeNode = {
        ...node,
        depth,
        path,
        searchText: normalizeTreeSearch(`${path} ${node.itemType} ${node.itemId ?? ''}`),
    };
    return [
        flatNode,
        ...flattenTree(node.children ?? [], depth + 1, pathParts),
    ];
});

const matchesTreeSearch = (node: FlatTreeNode, search: string) => {
    const query = normalizeTreeSearch(search);
    return !query || node.searchText.includes(query);
};

const treeOptionLabel = (node: FlatTreeNode) => `${node.path} · ${TREE_ITEM_TYPE_LABELS[node.itemType] ?? node.itemType}`;

const jsonText = (value: unknown) => JSON.stringify(value ?? {}, null, 2);
const wait = (ms: number) => new Promise(resolve => window.setTimeout(resolve, ms));

const createBatchLaunchId = (): string => {
    if (typeof globalThis.crypto?.randomUUID === 'function') {
        return globalThis.crypto.randomUUID();
    }
    return `${Date.now()}-${Math.random().toString(36).slice(2)}`;
};

const templateSortRank = (template: ArtifactAgentTemplate) => (
    DECOMPOSITION_TEMPLATE_ORDER.get(template.key) ?? Number.MAX_SAFE_INTEGER
);

const batchRunFromTemplate = (template: ArtifactAgentTemplate, status = 'PENDING'): BatchRunState => ({
    templateId: template.id,
    templateKey: template.key,
    templateName: template.name,
    artifactType: template.artifactType,
    status,
});

const batchRunFromRun = (template: ArtifactAgentTemplate, run: ArtifactAgentRun): BatchRunState => ({
    ...batchRunFromTemplate(template, run.status),
    runId: run.id,
    qualityStatus: run.qualityStatus,
    qualityScore: run.qualityScore,
    errorMessage: run.errorMessage,
});

const batchRunFromItem = (
    template: ArtifactAgentTemplate,
    item: ArtifactDecompositionBatchRun,
    run?: ArtifactAgentRun,
): BatchRunState => {
    if (run) {
        return batchRunFromRun(template, run);
    }
    return {
        ...batchRunFromTemplate(template, item.status),
        runId: item.runId ?? undefined,
        errorMessage: item.errorMessage ?? null,
    };
};

const templateFromBatchItem = (item: ArtifactDecompositionBatchRun): ArtifactAgentTemplate => ({
    id: item.templateId,
    key: item.templateKey ?? item.templateId,
    name: item.templateName ?? item.templateKey ?? item.artifactType ?? 'Шаблон',
    artifactType: item.artifactType ?? 'UNKNOWN',
    enabled: true,
});

const batchRunsFromBatch = (
    batch: ArtifactDecompositionBatch,
    templates: ArtifactAgentTemplate[],
): BatchRunState[] => {
    const templatesById = new Map(templates.map(template => [template.id, template]));
    const runsByTemplateId = new Map(batch.runs.map(run => [run.templateId, run]));
    const itemsByTemplateId = new Map((batch.items ?? []).map(item => [item.templateId, item]));
    const batchTemplateIds = [
        ...(batch.items ?? []).map(item => item.templateId),
        ...batch.runs.map(run => run.templateId),
    ].filter((templateId, index, all) => templateId && all.indexOf(templateId) === index);
    const orderedTemplateIds = batchTemplateIds.length > 0
        ? batchTemplateIds
        : templates.map(template => template.id);

    return orderedTemplateIds.map(templateId => {
        const item = itemsByTemplateId.get(templateId);
        const template = templatesById.get(templateId) ?? (item ? templateFromBatchItem(item) : null);
        const run = runsByTemplateId.get(templateId);
        if (template && item) {
            return batchRunFromItem(template, item, run);
        }
        if (template && run) {
            return batchRunFromRun(template, run);
        }
        return {
            templateId,
            templateKey: templateId,
            templateName: templateId,
            artifactType: 'UNKNOWN',
            status: 'ERROR',
            errorMessage: 'Batch response did not include this run.',
        };
    });
};

const formatBatchOption = (batch: ArtifactDecompositionBatch) => {
    const createdAt = batch.createdAt ?? batch.startedAt;
    const time = createdAt ? formatRunTime(createdAt) : 'без времени';
    const status = BATCH_STATUS_LABELS[batch.status] ?? RUN_STATUS_LABELS[batch.status] ?? batch.status;
    const stage = batch.stage ?? (typeof batch.options?.pipelineStage === 'string' ? batch.options.pipelineStage : '');
    const stageLabel = stage ? BATCH_STAGE_LABELS[stage] ?? stage : status;
    return `${time} · ${stageLabel} · ${batch.totalRuns} шабл.`;
};

const upsertBatchHistory = (
    history: ArtifactDecompositionBatch[],
    batch: ArtifactDecompositionBatch,
) => [
    batch,
    ...history.filter(item => item.id !== batch.id),
].slice(0, 10);

interface RunProgressState {
    percent: number;
    title: string;
    description: string;
    currentStageLabel: string;
    completedSteps: number;
    totalSteps: number;
    isActive: boolean;
    hasFailure: boolean;
}

const eventTime = (event: ArtifactAgentRunEvent) => (
    event.createdAt ? new Date(event.createdAt).getTime() : 0
);

const mergeRunEvents = (
    current: ArtifactAgentRunEvent[],
    next: ArtifactAgentRunEvent[],
) => {
    const byId = new Map<string, ArtifactAgentRunEvent>();
    [...current, ...next].forEach(event => byId.set(event.id, event));
    return [...byId.values()].sort((left, right) => eventTime(left) - eventTime(right));
};

const shortList = (items: unknown, limit = 3) => (
    Array.isArray(items)
        ? items.map(String).filter(Boolean).slice(0, limit).join(', ')
        : ''
);

const payloadNumber = (payload: Record<string, any> | undefined | null, key: string) => {
    const value = payload?.[key];
    return typeof value === 'number' ? value : null;
};

const objectValue = (value: unknown): Record<string, any> => (
    value && !Array.isArray(value) && typeof value === 'object'
        ? value as Record<string, any>
        : {}
);

const templateDisablesDecomposition = (template: ArtifactAgentTemplate | null | undefined) => {
    const inputPolicy = template?.inputPolicy ?? {};
    return inputPolicy.skipDecomposition === true || inputPolicy.useDecomposition === false;
};

const eventPayloadSummary = (event: ArtifactAgentRunEvent) => {
    const payload = event.payload ?? {};
    const details: string[] = [];
    const fragmentCount = payloadNumber(payload, 'fragmentCount');
    const citationCount = payloadNumber(payload, 'citationCount');
    const markdownLength = payloadNumber(payload, 'markdownLength');
    const inputTokens = payloadNumber(payload, 'inputTokens');
    const outputTokens = payloadNumber(payload, 'outputTokens');
    const qualityScore = payloadNumber(payload, 'qualityScore');

    if (payload.artifactType) {
        details.push(`Тип: ${payload.artifactType}`);
    }
    if (payload.schemaVersion) {
        details.push(`Схема: ${payload.schemaVersion}`);
    }
    if (fragmentCount !== null) {
        details.push(`Фрагменты: ${fragmentCount}`);
    }
    if (payload.forcedDecomposition) {
        details.push('Декомпозиция собрана заново');
    } else if (payload.reusedDecomposition === true) {
        details.push('Декомпозиция переиспользована');
    } else if (payload.reusedDecomposition === false) {
        details.push('Источник использован напрямую');
    }
    if (payload.generationMode) {
        details.push(`Режим: ${payload.generationMode}`);
    }
    const skillKeys = shortList(payload.skillKeys);
    if (skillKeys) {
        details.push(`Навыки: ${skillKeys}${Array.isArray(payload.skillKeys) && payload.skillKeys.length > 3 ? '...' : ''}`);
    }
    const skillVersions = shortList(payload.skillVersions);
    if (skillVersions) {
        details.push(`Версии: ${skillVersions}${Array.isArray(payload.skillVersions) && payload.skillVersions.length > 3 ? '...' : ''}`);
    }
    const validatorKeys = shortList(payload.validatorKeys);
    if (validatorKeys) {
        details.push(`Проверки: ${validatorKeys}${Array.isArray(payload.validatorKeys) && payload.validatorKeys.length > 3 ? '...' : ''}`);
    }
    if (citationCount !== null) {
        details.push(`Цитаты: ${citationCount}`);
    }
    if (markdownLength !== null) {
        details.push(`Markdown: ${markdownLength} симв.`);
    }
    if (inputTokens !== null || outputTokens !== null) {
        details.push(`Токены: ${inputTokens ?? 0}/${outputTokens ?? 0}`);
    }
    if (payload.qualityStatus) {
        details.push(`Quality gate: ${payload.qualityStatus}${qualityScore !== null ? ` ${scoreLabel(qualityScore)}` : ''}`);
    }
    if (payload.responseFormat) {
        details.push(`Response: ${payload.responseFormat}`);
    }
    if (payload.contractFieldCount) {
        details.push(`Schema fields: ${payload.contractFieldCount}`);
    }
    if (payload.skillOutputContractCount) {
        details.push(`Skill schemas: ${payload.skillOutputContractCount}`);
    }
    if (payload.datasetId) {
        details.push(`Golden: ${payload.datasetId}`);
    }
    if (payload.verdict) {
        details.push(`Verdict: ${payload.verdict}${typeof payload.score === 'number' ? ` ${scoreLabel(payload.score)}` : ''}`);
    }
    if (payload.reason) {
        details.push(`Причина: ${payload.reason}`);
    }
    return details;
};

const formatRunTime = (value?: string | null) => {
    if (!value) {
        return '';
    }
    return new Date(value).toLocaleTimeString('ru-RU', {
        hour: '2-digit',
        minute: '2-digit',
        second: '2-digit',
    });
};

const formatElapsedSeconds = (value?: number | null) => {
    if (typeof value !== 'number' || Number.isNaN(value) || value < 0) {
        return '';
    }
    const totalSeconds = Math.floor(value);
    const minutes = Math.floor(totalSeconds / 60);
    const seconds = totalSeconds % 60;
    if (minutes <= 0) {
        return `${seconds} сек`;
    }
    const hours = Math.floor(minutes / 60);
    const restMinutes = minutes % 60;
    if (hours <= 0) {
        return `${minutes} мин ${seconds.toString().padStart(2, '0')} сек`;
    }
    return `${hours} ч ${restMinutes.toString().padStart(2, '0')} мин`;
};

const buildRunProgressState = (
    run: ArtifactAgentRun | null,
    events: ArtifactAgentRunEvent[],
): RunProgressState => {
    const isFinal = Boolean(run?.status && RUN_FINAL_STATUSES.has(run.status));
    const isActive = Boolean(run?.status && RUN_PENDING_STATUSES.has(run.status));
    const attemptStartIndex = events.reduce(
        (latestIndex, event, index) => RUN_ATTEMPT_RESET_STAGES.has(event.stage) ? index : latestIndex,
        -1,
    );
    const attemptEvents = attemptStartIndex >= 0 ? events.slice(attemptStartIndex) : events;
    const lastEvent = attemptEvents[attemptEvents.length - 1];
    const attemptHasFailure = attemptEvents.some(event => event.status === 'FAILED' || event.stage.endsWith('_FAILED'));
    const hasFailure = run?.status === 'FAILED' || (!isActive && attemptHasFailure);
    const completedIndexes = attemptEvents
        .filter(event => event.status === 'COMPLETED')
        .map(event => RUN_STAGE_INDEX.get(event.stage))
        .filter((index): index is number => index !== undefined);
    const currentIndex = lastEvent ? RUN_STAGE_INDEX.get(lastEvent.stage) : undefined;
    const maxIndex = Math.max(-1, ...completedIndexes, currentIndex ?? -1);
    const percent = isFinal && !hasFailure
        ? 100
        : hasFailure
            ? 100
            : Math.min(96, Math.max(run ? 8 : 0, Math.round(((maxIndex + 1) / RUN_PROGRESS_STAGE_ORDER.length) * 100)));
    const currentStageLabel = lastEvent
        ? RUN_STAGE_LABELS[lastEvent.stage] ?? lastEvent.stage
        : run?.status
            ? RUN_STATUS_LABELS[run.status] ?? run.status
            : 'Ожидание запуска';
    const title = hasFailure
        ? 'Запуск завершился ошибкой'
        : isFinal
            ? 'Задача завершена'
            : isActive
                ? 'Задача выполняется'
                : 'Запуск готовится';
    const description = lastEvent?.message
        || RUN_STAGE_DESCRIPTIONS[lastEvent?.stage ?? '']
        || (run?.status ? RUN_STATUS_LABELS[run.status] ?? run.status : 'После старта здесь появятся шаги агента.');

    return {
        percent,
        title,
        description,
        currentStageLabel,
        completedSteps: Math.min(RUN_PROGRESS_STAGE_ORDER.length, Math.max(0, maxIndex + 1)),
        totalSteps: RUN_PROGRESS_STAGE_ORDER.length,
        isActive,
        hasFailure,
    };
};

const RunEventRow: FC<{ event: ArtifactAgentRunEvent; compact?: boolean }> = ({ event, compact = false }) => {
    const details = eventPayloadSummary(event);
    return (
        <article className={`${styles.timelineRow} ${compact ? styles.timelineRowCompact : ''}`}>
            <div className={styles.timelineHeader}>
                <strong>{RUN_STAGE_LABELS[event.stage] ?? event.stage}</strong>
                <span className={`${styles.eventStatus} ${event.status === 'FAILED' ? styles.eventStatusFailed : event.status === 'RUNNING' ? styles.eventStatusRunning : styles.eventStatusDone}`}>
                    {EVENT_STATUS_LABELS[event.status] ?? event.status}
                </span>
                {event.createdAt && <small>{formatRunTime(event.createdAt)}</small>}
            </div>
            <p>{event.message || RUN_STAGE_DESCRIPTIONS[event.stage] || event.stage}</p>
            {details.length > 0 && (
                <div className={styles.eventDetails}>
                    {details.map(detail => <span key={detail}>{detail}</span>)}
                </div>
            )}
        </article>
    );
};

const RunProgressPanel: FC<{
    run: ArtifactAgentRun | null;
    events: ArtifactAgentRunEvent[];
    progress: RunProgressState;
    canResume?: boolean;
    isResuming?: boolean;
    onResume?: () => void;
    canCancel?: boolean;
    isCancelling?: boolean;
    onCancel?: () => void;
}> = ({
    run,
    events,
    progress,
    canResume = false,
    isResuming = false,
    onResume,
    canCancel = false,
    isCancelling = false,
    onCancel,
}) => {
    const recentEvents = events.slice(-5).reverse();
    return (
        <section className={`${styles.progressPanel} ${progress.hasFailure ? styles.progressPanelFailed : ''}`} role="status" aria-live="polite">
            <div className={styles.progressHeader}>
                <div>
                    <span>Ход выполнения</span>
                    <strong>{progress.title}</strong>
                </div>
                <div className={styles.progressMeta}>
                    <span>{run ? RUN_STATUS_LABELS[run.status] ?? run.status : 'Нет запуска'}</span>
                    <strong>{progress.percent}%</strong>
                    {canResume && onResume && (
                        <Button
                            variant="secondary"
                            size="small"
                            icon={isResuming ? <Loader2 size={14} className={styles.spinner} /> : <RefreshCcw size={14} />}
                            onClick={onResume}
                            disabled={isResuming}
                        >
                            Продолжить запуск
                        </Button>
                    )}
                    {canCancel && onCancel && (
                        <Button
                            variant="secondary"
                            size="small"
                            icon={isCancelling ? <Loader2 size={14} className={styles.spinner} /> : <X size={14} />}
                            onClick={onCancel}
                            disabled={isCancelling}
                        >
                            Отменить
                        </Button>
                    )}
                </div>
            </div>
            <div className={styles.progressTrack} aria-hidden="true">
                <div className={styles.progressFill} style={{ width: `${progress.percent}%` }} />
            </div>
            <div className={styles.progressBody}>
                <div className={styles.progressCurrent}>
                    <Clock size={15} />
                    <div>
                        <strong>{progress.currentStageLabel}</strong>
                        <p>{progress.description}</p>
                    </div>
                </div>
                <div className={styles.progressCounters}>
                    <span>{progress.completedSteps}/{progress.totalSteps} этапов</span>
                    {run?.startedAt && <span>Старт: {formatRunTime(run.startedAt)}</span>}
                    {run?.completedAt && <span>Финиш: {formatRunTime(run.completedAt)}</span>}
                </div>
            </div>
            <div className={styles.progressEvents}>
                {recentEvents.length === 0 ? (
                    <div className={styles.progressEmpty}>Ждем первые события запуска...</div>
                ) : recentEvents.map(event => <RunEventRow key={event.id} event={event} compact />)}
            </div>
        </section>
    );
};

export const KnowledgeArtifactAgentPanel: FC<KnowledgeArtifactAgentPanelProps> = ({ pageId, isOpen, onClose }) => {
    const [templates, setTemplates] = useState<ArtifactAgentTemplate[]>([]);
    const [skills, setSkills] = useState<ArtifactAgentSkill[]>([]);
    const [validators, setValidators] = useState<ArtifactAgentValidator[]>([]);
    const [decompositionProfiles, setDecompositionProfiles] = useState<KnowledgeDecompositionProfile[]>([]);
    const [selectedTemplateId, setSelectedTemplateId] = useState('');
    const [selectedSkillKeys, setSelectedSkillKeys] = useState<string[]>([]);
    const [selectedValidatorKeys, setSelectedValidatorKeys] = useState<string[]>([]);
    const [selectedDecompositionProfileId, setSelectedDecompositionProfileId] = useState('');
    const [forceDecomposition, setForceDecomposition] = useState(false);
    const [isCatalogLoading, setIsCatalogLoading] = useState(false);
    const [isRunning, setIsRunning] = useState(false);
    const [isQueueing, setIsQueueing] = useState(false);
    const [isPollingQueuedRun, setIsPollingQueuedRun] = useState(false);
    const [isBatchQueueing, setIsBatchQueueing] = useState(false);
    const [isBatchPolling, setIsBatchPolling] = useState(false);
    const [queuedRun, setQueuedRun] = useState<ArtifactAgentRun | null>(null);
    const [queuedRunIdInput, setQueuedRunIdInput] = useState('');
    const [activeBatchId, setActiveBatchId] = useState('');
    const [batchHistory, setBatchHistory] = useState<ArtifactDecompositionBatch[]>([]);
    const [batchRuns, setBatchRuns] = useState<BatchRunState[]>([]);
    const [isBatchHistoryLoading, setIsBatchHistoryLoading] = useState(false);
    const [batchQualityReport, setBatchQualityReport] = useState<ArtifactBatchQualityReport | null>(null);
    const [batchReviewReasonFilter, setBatchReviewReasonFilter] = useState('');
    const [isBatchQualityLoading, setIsBatchQualityLoading] = useState(false);
    const [workerSettings, setWorkerSettings] = useState<ArtifactWorkerSettings | null>(null);
    const [isWorkerSettingsLoading, setIsWorkerSettingsLoading] = useState(false);
    const batchPollingRef = useRef<string | null>(null);
    const [batchActionBusy, setBatchActionBusy] = useState<string | null>(null);
    const [actionBusy, setActionBusy] = useState<string | null>(null);
    const [error, setError] = useState<string | null>(null);
    const [preview, setPreview] = useState<ArtifactAgentPreviewResponse | null>(null);
    const [runEvents, setRunEvents] = useState<ArtifactAgentRunEvent[]>([]);
    const [activeWorkspaceTab, setActiveWorkspaceTab] = useState<WorkspaceTab>('overview');
    const [activeTab, setActiveTab] = useState<ResultTab>('artifact');
    const [selectedReviewReasonKey, setSelectedReviewReasonKey] = useState('');
    const [isPublishDialogOpen, setIsPublishDialogOpen] = useState(false);
    const [publishTitle, setPublishTitle] = useState('');
    const [publishTargetMode, setPublishTargetMode] = useState<PublishTargetMode>('new');
    const [publishTargetPageId, setPublishTargetPageId] = useState('');
    const [publishParentNodeId, setPublishParentNodeId] = useState('');
    const [publishExistingSearch, setPublishExistingSearch] = useState('');
    const [publishParentSearch, setPublishParentSearch] = useState('');
    const [publishCreateTreeNode, setPublishCreateTreeNode] = useState(false);
    const [approveIfNeeded, setApproveIfNeeded] = useState(false);
    const [knowledgeTree, setKnowledgeTree] = useState<KnowledgePageTreeNode[]>([]);
    const [isTreeLoading, setIsTreeLoading] = useState(false);
    const [isEditingArtifact, setIsEditingArtifact] = useState(false);
    const [draftTitle, setDraftTitle] = useState('');
    const [draftMarkdown, setDraftMarkdown] = useState('');
    const [draftPayloadText, setDraftPayloadText] = useState('{}');
    const [draftError, setDraftError] = useState<string | null>(null);
    const [revisions, setRevisions] = useState<ArtifactAgentRevision[]>([]);
    const [revisionDiff, setRevisionDiff] = useState<ArtifactAgentDiff | null>(null);
    const [publishedPageDiff, setPublishedPageDiff] = useState<ArtifactAgentPublishedPageDiff | null>(null);
    const [isRevisionLoading, setIsRevisionLoading] = useState(false);
    const [isPublishedDiffLoading, setIsPublishedDiffLoading] = useState(false);
    const [compareRunId, setCompareRunId] = useState('');
    const [runComparison, setRunComparison] = useState<ArtifactAgentRunComparison | null>(null);
    const [isRunComparisonLoading, setIsRunComparisonLoading] = useState(false);

    useEffect(() => {
        if (!isOpen) {
            return;
        }

        let cancelled = false;
        setIsCatalogLoading(true);
        setError(null);

        Promise.all([
            knowledgeApi.getArtifactAgentTemplates(),
            knowledgeApi.getArtifactAgentSkills(),
            knowledgeApi.getArtifactAgentValidators(),
            knowledgeApi.getKnowledgeDecompositionProfiles(),
        ])
            .then(([loadedTemplates, loadedSkills, loadedValidators, loadedProfiles]) => {
                if (cancelled) {
                    return;
                }
                const defaultTemplate = loadedTemplates.find(template => template.key === DEFAULT_TEMPLATE_KEY) ?? loadedTemplates[0];
                const defaultProfile = loadedProfiles.find(profile => profile.status === 'ACTIVE' && profile.publishedVersionId)
                    ?? loadedProfiles.find(profile => profile.publishedVersionId)
                    ?? loadedProfiles[0];
                const defaultSkillKeys = Array.isArray(defaultTemplate?.skillKeys)
                    ? defaultTemplate.skillKeys
                    : loadedSkills.map(skill => skill.key);
                const defaultValidatorKeys = Array.isArray(defaultTemplate?.validatorKeys)
                    ? defaultTemplate.validatorKeys
                    : loadedValidators.map(validator => validator.key);
                setTemplates(loadedTemplates);
                setSkills(loadedSkills);
                setValidators(loadedValidators);
                setDecompositionProfiles(loadedProfiles);
                setSelectedTemplateId(current => current || defaultTemplate?.id || '');
                setSelectedSkillKeys(current => current.length > 0 ? current : defaultSkillKeys);
                setSelectedValidatorKeys(current => current.length > 0 ? current : defaultValidatorKeys);
                setSelectedDecompositionProfileId(current => {
                    if (current || templateDisablesDecomposition(defaultTemplate)) {
                        return current;
                    }
                    return defaultProfile?.id || '';
                });
            })
            .catch(reason => {
                const message = reason instanceof Error ? reason.message : 'Не удалось загрузить каталог артефактных агентов';
                setError(message);
                toast.error(message);
            })
            .finally(() => {
                if (!cancelled) {
                    setIsCatalogLoading(false);
                }
            });

        return () => {
            cancelled = true;
        };
    }, [isOpen]);

    useEffect(() => {
        if (!isOpen) {
            setWorkerSettings(null);
            return;
        }

        let cancelled = false;
        setIsWorkerSettingsLoading(true);
        knowledgeApi.getArtifactAgentWorkerSettings()
            .then(settings => {
                if (!cancelled) {
                    setWorkerSettings(settings);
                }
            })
            .catch(() => {
                if (!cancelled) {
                    setWorkerSettings(null);
                }
            })
            .finally(() => {
                if (!cancelled) {
                    setIsWorkerSettingsLoading(false);
                }
            });

        return () => {
            cancelled = true;
        };
    }, [isOpen]);

    useEffect(() => {
        if (!preview?.artifact.id) {
            setRevisions([]);
            setRevisionDiff(null);
            setPublishedPageDiff(null);
            return;
        }

        let cancelled = false;
        setIsRevisionLoading(true);
        knowledgeApi.getArtifactAgentRevisions(preview.artifact.id)
            .then(async loadedRevisions => {
                if (cancelled) {
                    return;
                }
                setRevisions(loadedRevisions);
                if (loadedRevisions.length >= 2) {
                    const [latest, previous] = loadedRevisions;
                    const diff = await knowledgeApi.getArtifactAgentRevisionDiff(
                        preview.artifact.id,
                        previous.revisionNumber,
                        latest.revisionNumber,
                    );
                    if (!cancelled) {
                        setRevisionDiff(diff);
                    }
                } else {
                    setRevisionDiff(null);
                }
            })
            .catch(() => {
                if (!cancelled) {
                    setRevisions([]);
                    setRevisionDiff(null);
                }
            })
            .finally(() => {
                if (!cancelled) {
                    setIsRevisionLoading(false);
                }
            });

        return () => {
            cancelled = true;
        };
    }, [preview?.artifact.id, preview?.artifact.updatedAt]);

    useEffect(() => {
        if (!preview?.artifact.id || !preview.artifact.targetKnowledgePageId) {
            setPublishedPageDiff(null);
            setIsPublishedDiffLoading(false);
            return;
        }

        let cancelled = false;
        setIsPublishedDiffLoading(true);
        knowledgeApi.getArtifactAgentPublishedPageDiff(preview.artifact.id)
            .then(diff => {
                if (!cancelled) {
                    setPublishedPageDiff(diff);
                }
            })
            .catch(() => {
                if (!cancelled) {
                    setPublishedPageDiff(null);
                }
            })
            .finally(() => {
                if (!cancelled) {
                    setIsPublishedDiffLoading(false);
                }
            });

        return () => {
            cancelled = true;
        };
    }, [preview?.artifact.id, preview?.artifact.targetKnowledgePageId, preview?.artifact.updatedAt]);

    useEffect(() => {
        setRunComparison(null);
        setCompareRunId('');
    }, [preview?.run.id]);

    useEffect(() => {
        if (!isPublishDialogOpen) {
            return;
        }
        let cancelled = false;
        setIsTreeLoading(true);
        knowledgeApi.getKnowledgePageTree()
            .then(tree => {
                if (!cancelled) {
                    setKnowledgeTree(tree);
                }
            })
            .catch(() => {
                if (!cancelled) {
                    setKnowledgeTree([]);
                }
            })
            .finally(() => {
                if (!cancelled) {
                    setIsTreeLoading(false);
                }
            });

        return () => {
            cancelled = true;
        };
    }, [isPublishDialogOpen]);

    const selectedTemplate = useMemo(
        () => templates.find(template => template.id === selectedTemplateId) ?? null,
        [selectedTemplateId, templates],
    );

    const selectedTemplateAllowsDecomposition = useMemo(
        () => selectedTemplate ? !templateDisablesDecomposition(selectedTemplate) : false,
        [selectedTemplate],
    );

    const decompositionTemplates = useMemo(() => {
        const enabledTemplates = templates.filter(template => template.enabled !== false);
        const knownDecompositionTemplates = enabledTemplates
            .filter(template => DECOMPOSITION_TEMPLATE_ORDER.has(template.key));
        return [...(knownDecompositionTemplates.length > 0 ? knownDecompositionTemplates : enabledTemplates)]
            .sort((left, right) => {
                const orderDiff = templateSortRank(left) - templateSortRank(right);
                return orderDiff !== 0 ? orderDiff : left.name.localeCompare(right.name, 'ru');
            });
    }, [templates]);

    useEffect(() => {
        if (!isOpen || decompositionTemplates.length === 0) {
            return;
        }

        let cancelled = false;
        setIsBatchHistoryLoading(true);
        knowledgeApi.getArtifactDecompositionBatches(pageId, 10)
            .then(history => {
                if (cancelled) {
                    return;
                }
                setBatchHistory(history);
                const latestBatch = history[0];
                if (latestBatch && !activeBatchId && batchRuns.length === 0) {
                    setActiveBatchId(latestBatch.id);
                    setBatchRuns(batchRunsFromBatch(latestBatch, decompositionTemplates));
                }
            })
            .catch(() => {
                if (!cancelled) {
                    setBatchHistory([]);
                }
            })
            .finally(() => {
                if (!cancelled) {
                    setIsBatchHistoryLoading(false);
                }
            });

        return () => {
            cancelled = true;
        };
    }, [activeBatchId, batchRuns.length, decompositionTemplates, isOpen, pageId]);

    useEffect(() => {
        const inputPolicy = selectedTemplate?.inputPolicy ?? {};
        setSelectedSkillKeys(Array.isArray(selectedTemplate?.skillKeys)
            ? selectedTemplate.skillKeys
            : skills.map(skill => skill.key));
        setSelectedValidatorKeys(Array.isArray(selectedTemplate?.validatorKeys)
            ? selectedTemplate.validatorKeys
            : validators.map(validator => validator.key));
        if (templateDisablesDecomposition(selectedTemplate)) {
            setForceDecomposition(false);
            setSelectedDecompositionProfileId('');
            return;
        }
        const templateProfileId = typeof inputPolicy.decompositionProfileId === 'string'
            ? inputPolicy.decompositionProfileId
            : '';
        if (templateProfileId) {
            setSelectedDecompositionProfileId(templateProfileId);
        }
        if (typeof inputPolicy.forceDecomposition === 'boolean') {
            setForceDecomposition(inputPolicy.forceDecomposition);
        }
    }, [selectedTemplate?.id, skills, validators]);

    const treeOptions = useMemo(
        () => flattenTree(knowledgeTree),
        [knowledgeTree],
    );

    const targetPageOptions = useMemo(
        () => treeOptions
            .filter(node => node.itemType === 'PAGE' && node.itemId && node.itemId !== pageId)
            .filter(node => matchesTreeSearch(node, publishExistingSearch)),
        [pageId, publishExistingSearch, treeOptions],
    );

    const publishLocationOptions = useMemo(
        () => treeOptions
            .filter(node => node.itemType === 'PAGE' || node.itemType === 'FOLDER')
            .filter(node => matchesTreeSearch(node, publishParentSearch)),
        [publishParentSearch, treeOptions],
    );

    const selectedTargetPageNode = useMemo(
        () => treeOptions.find(node => node.itemId === publishTargetPageId) ?? null,
        [publishTargetPageId, treeOptions],
    );

    const selectedPublishLocation = useMemo(
        () => publishParentNodeId && publishParentNodeId !== ROOT_TREE_LOCATION
            ? treeOptions.find(node => node.id === publishParentNodeId) ?? null
            : null,
        [publishParentNodeId, treeOptions],
    );

    const selectedPublishLocationLabel = useMemo(
        () => selectedPublishLocation ? treeOptionLabel(selectedPublishLocation) : 'Корень дерева',
        [selectedPublishLocation],
    );

    const selectedParentNode = useMemo(
        () => selectedPublishLocation,
        [selectedPublishLocation],
    );

    const validationSummary = useMemo(
        () => checkSummary(preview?.validationResults ?? []),
        [preview?.validationResults],
    );
    const validationReviewReasons = useMemo(
        () => reviewReasons(preview?.validationResults ?? []),
        [preview?.validationResults],
    );
    const publishOnlyValidationResults = useMemo(
        () => (preview?.validationResults ?? []).filter(isPublishOnlyValidation),
        [preview?.validationResults],
    );
    const publishOnlySummary = useMemo(
        () => checkSummary(publishOnlyValidationResults, true),
        [publishOnlyValidationResults],
    );
    const selectedReviewReason = useMemo(
        () => validationReviewReasons.find(reason => reason.key === selectedReviewReasonKey) ?? null,
        [selectedReviewReasonKey, validationReviewReasons],
    );
    const visibleValidationResults = useMemo(() => {
        const results = preview?.validationResults ?? [];
        if (!selectedReviewReasonKey) {
            return results;
        }
        return results.filter(result => reviewReasonKey(result) === selectedReviewReasonKey);
    }, [preview?.validationResults, selectedReviewReasonKey]);
    const visibleRunEvents = preview?.events?.length ? preview.events : runEvents;
    const currentRun = preview?.run ?? queuedRun;
    const progressState = useMemo(
        () => buildRunProgressState(currentRun, visibleRunEvents),
        [currentRun, visibleRunEvents],
    );
    const hasRunProgress = Boolean(currentRun || visibleRunEvents.length > 0 || isRunning || isQueueing || isPollingQueuedRun);
    const batchCompletedCount = batchRuns.filter(item => RUN_FINAL_STATUSES.has(item.status)).length;
    const batchFailedCount = batchRuns.filter(item => item.status === 'ERROR' || item.status === 'FAILED').length;
    const batchResumableCount = batchRuns.filter(item => item.status === 'FAILED' || item.status === 'CANCELLED').length;
    const hasActiveBatchRuns = batchRuns.some(item => RUN_PENDING_STATUSES.has(item.status));
    const activeBatch = batchHistory.find(batch => batch.id === activeBatchId) ?? null;
    const activeBatchStage = activeBatch?.stage
        ?? (typeof activeBatch?.options?.pipelineStage === 'string' ? activeBatch.options.pipelineStage : '');
    const activeBatchStageLabel = activeBatchStage
        ? BATCH_STAGE_LABELS[activeBatchStage] ?? activeBatchStage
        : '';
    const activeBatchTotalCount = activeBatch?.totalRuns ?? batchRuns.length;
    const activeBatchCompletedCount = activeBatch?.completedRuns ?? batchCompletedCount;
    const activeBatchProgressPercent = typeof activeBatch?.progressPercent === 'number'
        ? activeBatch.progressPercent
        : activeBatchTotalCount > 0
            ? Math.round((activeBatchCompletedCount / activeBatchTotalCount) * 100)
            : 0;
    const activeBatchActivityLabel = activeBatch?.activityLabel
        ?? (activeBatchStageLabel
            || (batchFailedCount > 0 ? `${batchFailedCount} с ошибкой` : 'Очередь артефактных запусков'));
    const activeBatchElapsedLabel = formatElapsedSeconds(activeBatch?.elapsedSeconds);
    const activeBatchStaleLabel = activeBatch?.stale ? formatElapsedSeconds(activeBatch.staleSeconds) : '';
    const activeBatchLastActivityLabel = activeBatch?.lastActivityAt ? formatRunTime(activeBatch.lastActivityAt) : '';
    const activeBatchCurrentLabel = activeBatch?.activeTemplateName
        ?? activeBatch?.activeTemplateKey
        ?? '';
    const activeBatchAverageRunLabel = formatElapsedSeconds(activeBatch?.averageRunSeconds);
    const activeBatchMaxRunLabel = formatElapsedSeconds(activeBatch?.maxRunSeconds);
    const activeBatchStatusLabel = activeBatch
        ? BATCH_STATUS_LABELS[activeBatch.status] ?? RUN_STATUS_LABELS[activeBatch.status] ?? activeBatch.status
        : 'Запуск не выбран';
    const batchStageTimings = activeBatch?.stageTimings ?? [];
    const slowestTemplateTimings = useMemo(
        () => [...(activeBatch?.templateTimings ?? [])]
            .filter(timing => typeof timing.durationSeconds === 'number' || typeof timing.queuedSeconds === 'number')
            .sort((left, right) => {
                const leftDuration = (left.durationSeconds ?? 0) + Math.min(left.queuedSeconds ?? 0, 300);
                const rightDuration = (right.durationSeconds ?? 0) + Math.min(right.queuedSeconds ?? 0, 300);
                return rightDuration - leftDuration;
            })
            .slice(0, 5),
        [activeBatch?.templateTimings],
    );
    const workerConcurrencyLabel = workerSettings
        ? `Параллельность: ${workerSettings.effectiveRunConcurrency ?? '—'}`
        : (isWorkerSettingsLoading ? 'Worker: загрузка...' : 'Worker: нет данных');
    const workerDispatchLabel = workerSettings
        ? `Dispatch: ${workerSettings.effectiveStageDispatchSize ?? '—'} / fetch ${workerSettings.effectiveRunFetchSize ?? '—'}`
        : '';
    const workerRecoveryLabel = workerSettings
        ? `Recovery: ${workerSettings.staleRecoveryEnabled ? formatElapsedSeconds(workerSettings.staleRecoveryTimeoutSeconds) || 'включен' : 'выключен'}`
        : '';
    const batchNeedsReviewCount = batchRuns.filter(item => item.status === 'NEEDS_REVIEW' || item.qualityStatus === 'REQUIRES_REVIEW').length;
    const batchReadyCount = batchRuns.filter(item => RUN_PREVIEW_STATUSES.has(item.status)).length;
    const batchActiveCount = batchRuns.filter(item => RUN_PENDING_STATUSES.has(item.status)).length;
    const batchReasonLabelByKey = useMemo(() => new Map(
        (batchQualityReport?.reviewReasons ?? []).map(reason => [reason.reasonKey, reason.label]),
    ), [batchQualityReport?.reviewReasons]);
    const batchReasonKeysByRunId = useMemo(() => new Map(
        (batchQualityReport?.runReasons ?? []).map(item => [item.runId, item.reasonKeys ?? []]),
    ), [batchQualityReport?.runReasons]);
    const filteredBatchRuns = useMemo(() => {
        if (!batchReviewReasonFilter) {
            return batchRuns;
        }
        return batchRuns.filter(item => {
            if (!item.runId) {
                return false;
            }
            return (batchReasonKeysByRunId.get(item.runId) ?? []).includes(batchReviewReasonFilter);
        });
    }, [batchReasonKeysByRunId, batchReviewReasonFilter, batchRuns]);
    const activeBatchReviewReasons = batchQualityReport?.reviewReasons ?? [];

    useEffect(() => {
        if (selectedReviewReasonKey && !validationReviewReasons.some(reason => reason.key === selectedReviewReasonKey)) {
            setSelectedReviewReasonKey('');
        }
    }, [selectedReviewReasonKey, validationReviewReasons]);

    useEffect(() => {
        if (batchReviewReasonFilter && !activeBatchReviewReasons.some(reason => reason.reasonKey === batchReviewReasonFilter)) {
            setBatchReviewReasonFilter('');
        }
    }, [activeBatchReviewReasons, batchReviewReasonFilter]);

    useEffect(() => {
        if (!isOpen || !activeBatchId || batchRuns.length === 0) {
            setBatchQualityReport(null);
            setBatchReviewReasonFilter('');
            return;
        }
        let active = true;
        setIsBatchQualityLoading(true);
        knowledgeApi.getArtifactDecompositionBatchQualityReport(activeBatchId)
            .then(report => {
                if (active) {
                    setBatchQualityReport(report);
                }
            })
            .catch(() => {
                if (active) {
                    setBatchQualityReport(null);
                    setBatchReviewReasonFilter('');
                }
            })
            .finally(() => {
                if (active) {
                    setIsBatchQualityLoading(false);
                }
            });
        return () => {
            active = false;
        };
    }, [activeBatch?.status, activeBatch?.updatedAt, activeBatchId, batchRuns.length, isOpen]);

    const buildPreviewRequest = useCallback((): ArtifactAgentPreviewRequest => {
        const options: Record<string, unknown> = {
            skillKeys: selectedSkillKeys,
            validatorKeys: selectedValidatorKeys,
        };
        const inputPolicy = selectedTemplate?.inputPolicy ?? {};
        if (inputPolicy.skipDecomposition === true) {
            options.skipDecomposition = true;
        }
        if (inputPolicy.useDecomposition === false) {
            options.useDecomposition = false;
        }
        if (selectedTemplateAllowsDecomposition) {
            options.forceDecomposition = forceDecomposition;
            const templateDecompositionConfig = objectValue(inputPolicy.decompositionConfig);
            const templateProfileVersionId = typeof inputPolicy.decompositionProfileVersionId === 'string'
                ? inputPolicy.decompositionProfileVersionId
                : '';
            if (Object.keys(templateDecompositionConfig).length > 0) {
                options.decompositionConfig = templateDecompositionConfig;
            }
            if (forceDecomposition && selectedDecompositionProfileId) {
                options.decompositionProfileId = selectedDecompositionProfileId;
            }
            if (templateProfileVersionId) {
                options.decompositionProfileVersionId = templateProfileVersionId;
            }
        }
        return {
            sourcePageIds: [pageId],
            sourceMode: 'PAGE',
            options,
        };
    }, [forceDecomposition, pageId, selectedDecompositionProfileId, selectedSkillKeys, selectedTemplate?.inputPolicy, selectedTemplateAllowsDecomposition, selectedValidatorKeys]);

    const pollQueuedRun = useCallback(async (runId: string) => {
        const normalizedRunId = runId.trim();
        if (!normalizedRunId) {
            setError('Укажите идентификатор запуска');
            return;
        }

        setIsPollingQueuedRun(true);
        setError(null);
        try {
            for (let attempt = 0; attempt < RUN_POLL_MAX_ATTEMPTS; attempt += 1) {
                const [run, events] = await Promise.all([
                    knowledgeApi.getArtifactAgentRun(normalizedRunId),
                    knowledgeApi.getArtifactAgentRunEvents(normalizedRunId).catch(() => [] as ArtifactAgentRunEvent[]),
                ]);
                setQueuedRun(run);
                setQueuedRunIdInput(run.id);
                setRunEvents(current => mergeRunEvents(current, events));

                if (RUN_PREVIEW_STATUSES.has(run.status)) {
                    const response = await knowledgeApi.getArtifactAgentRunPreview(run.id);
                    setPreview(response);
                    setQueuedRun(response.run);
                    setRunEvents(response.events);
                    setActiveWorkspaceTab('artifact');
                    setActiveTab('artifact');
                    setIsPublishDialogOpen(false);
                    setIsEditingArtifact(false);
                    toast.success('Фоновый запуск готов');
                    return;
                }

                if (!RUN_PENDING_STATUSES.has(run.status)) {
                    toast.success(`Запуск завершен со статусом ${run.status}`);
                    return;
                }

                await wait(RUN_POLL_DELAY_MS);
            }
            toast.success('Запуск еще выполняется в фоне');
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось загрузить фоновый запуск';
            setError(message);
            toast.error(message);
        } finally {
            setIsPollingQueuedRun(false);
        }
    }, []);

    const pollBatchRuns = useCallback(async (batchId: string, templatesToPoll: ArtifactAgentTemplate[]) => {
        if (batchPollingRef.current) {
            return;
        }

        batchPollingRef.current = batchId;
        setIsBatchPolling(true);
        setError(null);
        try {
            for (let attempt = 0; attempt < RUN_POLL_MAX_ATTEMPTS; attempt += 1) {
                const batch = await knowledgeApi.getArtifactDecompositionBatch(batchId);
                setActiveBatchId(batch.id);
                setBatchHistory(current => upsertBatchHistory(current, batch));
                setBatchRuns(batchRunsFromBatch(batch, templatesToPoll));

                if (BATCH_FINAL_STATUSES.has(batch.status)) {
                    toast.success('Батч завершен');
                    return;
                }

                await wait(RUN_POLL_DELAY_MS);
            }

            toast.success('Батч продолжает выполняться в фоне');
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось обновить статус батча';
            setError(message);
            toast.error(message);
        } finally {
            if (batchPollingRef.current === batchId) {
                batchPollingRef.current = null;
                setIsBatchPolling(false);
            }
        }
    }, []);

    useEffect(() => {
        if (!isOpen || !activeBatchId || decompositionTemplates.length === 0 || batchPollingRef.current) {
            return;
        }

        const activeBatch = batchHistory.find(batch => batch.id === activeBatchId);
        if (!activeBatch || BATCH_FINAL_STATUSES.has(activeBatch.status)) {
            return;
        }

        void pollBatchRuns(activeBatch.id, decompositionTemplates);
    }, [activeBatchId, batchHistory, decompositionTemplates, isOpen, pollBatchRuns]);

    const enqueueDecompositionBatch = useCallback(async () => {
        if (decompositionTemplates.length === 0) {
            setError('Нет активных шаблонов для артефактной декомпозиции');
            return;
        }

        setIsBatchQueueing(true);
        setError(null);
        setPreview(null);
        setQueuedRun(null);
        setQueuedRunIdInput('');
        setRunEvents([]);
        setActiveWorkspaceTab('overview');
        setActiveTab('timeline');
        setBatchRuns(decompositionTemplates.map(template => ({
            ...batchRunFromTemplate(template),
            status: 'QUEUEING',
            errorMessage: null,
        })));
        try {
            const options: Record<string, unknown> = {
                batchLaunchId: createBatchLaunchId(),
            };
            if (selectedDecompositionProfileId) {
                options.decompositionProfileId = selectedDecompositionProfileId;
            }
            const batch = await knowledgeApi.startArtifactDecompositionBatch({
                sourcePageId: pageId,
                templateIds: decompositionTemplates.map(template => template.id),
                options,
            });
            setActiveBatchId(batch.id);
            setBatchHistory(current => upsertBatchHistory(current, batch));
            const queued = batchRunsFromBatch(batch, decompositionTemplates);
            setBatchRuns(queued);
            const pollableRuns = queued.filter(item => item.runId && item.status !== 'ERROR');
            const queuedItems = queued.filter(item => item.status !== 'ERROR');
            if (queued.length > 0) {
                toast.success(`Поставлено в очередь: ${queuedItems.length}/${decompositionTemplates.length}`);
                if (!BATCH_FINAL_STATUSES.has(batch.status)) {
                    void pollBatchRuns(batch.id, decompositionTemplates);
                }
                return;
            } else {
                toast.error('Не удалось поставить шаблоны в очередь');
                return;
            }
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось запустить батч артефактной декомпозиции';
            setError(message);
            setBatchRuns(current => current.map(item => ({
                ...item,
                status: 'ERROR',
                errorMessage: message,
            })));
            toast.error(message);
        } finally {
            setIsBatchQueueing(false);
        }
    }, [decompositionTemplates, pageId, pollBatchRuns, selectedDecompositionProfileId]);

    const applyBatchResponse = useCallback((batch: ArtifactDecompositionBatch, shouldPoll = false) => {
        setActiveBatchId(batch.id);
        setBatchHistory(current => upsertBatchHistory(current, batch));
        setBatchRuns(batchRunsFromBatch(batch, decompositionTemplates));
        if (shouldPoll && !BATCH_FINAL_STATUSES.has(batch.status)) {
            void pollBatchRuns(batch.id, decompositionTemplates);
        }
    }, [decompositionTemplates, pollBatchRuns]);

    const refreshBatchHistory = useCallback(async () => {
        setIsBatchHistoryLoading(true);
        setError(null);
        try {
            const history = await knowledgeApi.getArtifactDecompositionBatches(pageId, 10);
            setBatchHistory(history);
            const selectedBatch = history.find(batch => batch.id === activeBatchId) ?? history[0];
            if (selectedBatch) {
                setActiveBatchId(selectedBatch.id);
                setBatchRuns(batchRunsFromBatch(selectedBatch, decompositionTemplates));
            }
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось загрузить историю батчей';
            setError(message);
            toast.error(message);
        } finally {
            setIsBatchHistoryLoading(false);
        }
    }, [activeBatchId, decompositionTemplates, pageId]);

    const selectBatchFromHistory = useCallback(async (batchId: string) => {
        setActiveBatchId(batchId);
        const cachedBatch = batchHistory.find(batch => batch.id === batchId);
        if (cachedBatch) {
            setBatchRuns(batchRunsFromBatch(cachedBatch, decompositionTemplates));
        }
        setBatchActionBusy('select');
        setError(null);
        try {
            const batch = await knowledgeApi.getArtifactDecompositionBatch(batchId);
            applyBatchResponse(batch, false);
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось загрузить выбранный батч';
            setError(message);
            toast.error(message);
        } finally {
            setBatchActionBusy(null);
        }
    }, [applyBatchResponse, batchHistory, decompositionTemplates]);

    const refreshActiveBatch = useCallback(async () => {
        if (!activeBatchId) {
            await refreshBatchHistory();
            return;
        }
        setBatchActionBusy('refresh');
        setError(null);
        try {
            const batch = await knowledgeApi.getArtifactDecompositionBatch(activeBatchId);
            applyBatchResponse(batch, false);
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось обновить батч';
            setError(message);
            toast.error(message);
        } finally {
            setBatchActionBusy(null);
        }
    }, [activeBatchId, applyBatchResponse, refreshBatchHistory]);

    const runBatchAction = useCallback(async (action: 'cancel' | 'resume' | 'retryFailed') => {
        if (!activeBatchId) {
            return;
        }
        setBatchActionBusy(action);
        setError(null);
        try {
            const batch = action === 'cancel'
                ? await knowledgeApi.cancelArtifactDecompositionBatch(activeBatchId)
                : action === 'resume'
                    ? await knowledgeApi.resumeArtifactDecompositionBatch(activeBatchId)
                    : await knowledgeApi.retryFailedArtifactDecompositionBatch(activeBatchId);
            applyBatchResponse(batch, action !== 'cancel');
            toast.success(action === 'cancel'
                ? 'Батч отменен'
                : action === 'resume'
                    ? 'Батч возвращен в очередь'
                    : 'Ошибочные строки возвращены в очередь');
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось выполнить действие с батчем';
            setError(message);
            toast.error(message);
        } finally {
            setBatchActionBusy(null);
        }
    }, [activeBatchId, applyBatchResponse]);

    const runPreview = useCallback(async () => {
        if (!selectedTemplateId) {
            setError('Сначала выберите шаблон');
            return;
        }

        setIsRunning(true);
        setError(null);
        try {
            const run = await knowledgeApi.enqueueArtifactAgentRun(selectedTemplateId, buildPreviewRequest());
            setQueuedRun(run);
            setQueuedRunIdInput(run.id);
            setRunEvents([]);
            setPreview(null);
            setActiveWorkspaceTab('overview');
            setActiveTab('timeline');
            setIsPublishDialogOpen(false);
            setIsEditingArtifact(false);
            void pollQueuedRun(run.id);
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось запустить артефактного агента';
            setError(message);
            toast.error(message);
        } finally {
            setIsRunning(false);
        }
    }, [buildPreviewRequest, pollQueuedRun, selectedTemplateId]);

    const enqueuePreview = useCallback(async () => {
        if (!selectedTemplateId) {
            setError('Сначала выберите шаблон');
            return;
        }

        setIsQueueing(true);
        setError(null);
        try {
            const run = await knowledgeApi.enqueueArtifactAgentRun(selectedTemplateId, buildPreviewRequest());
            setQueuedRun(run);
            setQueuedRunIdInput(run.id);
            setPreview(null);
            setRunEvents([]);
            setActiveWorkspaceTab('overview');
            setActiveTab('timeline');
            toast.success('Запуск поставлен в очередь');
            void pollQueuedRun(run.id);
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось поставить запуск в очередь';
            setError(message);
            toast.error(message);
        } finally {
            setIsQueueing(false);
        }
    }, [buildPreviewRequest, pollQueuedRun, selectedTemplateId]);

    const loadQueuedRun = useCallback(() => {
        void pollQueuedRun(queuedRunIdInput);
    }, [pollQueuedRun, queuedRunIdInput]);

    const resumeRun = useCallback(async () => {
        const targetRunId = currentRun?.id ?? queuedRunIdInput.trim();
        if (!targetRunId) {
            setError('Укажите идентификатор запуска для продолжения');
            return;
        }

        setActionBusy('resume');
        setError(null);
        try {
            const run = await knowledgeApi.resumeArtifactAgentRun(targetRunId);
            const events = await knowledgeApi.getArtifactAgentRunEvents(run.id).catch(() => [] as ArtifactAgentRunEvent[]);
            setQueuedRun(run);
            setQueuedRunIdInput(run.id);
            setRunEvents(current => mergeRunEvents(current, events));
            setPreview(null);
            setActiveWorkspaceTab('overview');
            setActiveTab('timeline');
            setIsPublishDialogOpen(false);
            setIsEditingArtifact(false);
            toast.success('Запуск возвращен в очередь для продолжения');
            void pollQueuedRun(run.id);
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось продолжить запуск';
            setError(message);
            toast.error(message);
        } finally {
            setActionBusy(null);
        }
    }, [currentRun?.id, pollQueuedRun, queuedRunIdInput]);

    const cancelRun = useCallback(async () => {
        const targetRunId = currentRun?.id ?? queuedRunIdInput.trim();
        if (!targetRunId) {
            setError('Укажите идентификатор запуска для отмены');
            return;
        }

        setActionBusy('cancelRun');
        setError(null);
        try {
            const run = await knowledgeApi.cancelArtifactAgentRunState(targetRunId);
            const events = await knowledgeApi.getArtifactAgentRunEvents(run.id).catch(() => [] as ArtifactAgentRunEvent[]);
            setQueuedRun(run);
            setQueuedRunIdInput(run.id);
            setRunEvents(current => mergeRunEvents(current, events));
            setPreview(current => current && current.run.id === run.id ? { ...current, run } : current);
            setActiveWorkspaceTab('overview');
            setActiveTab('timeline');
            setIsPublishDialogOpen(false);
            setIsEditingArtifact(false);
            toast.success('Запуск отменен');
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось отменить запуск';
            setError(message);
            toast.error(message);
        } finally {
            setActionBusy(null);
        }
    }, [currentRun?.id, queuedRunIdInput]);

    const runLifecycleAction = useCallback(async (
        action: 'approve' | 'changes' | 'reject' | 'publish',
    ) => {
        if (!preview) {
            return;
        }

        setActionBusy(action);
        setError(null);
        try {
            const comment = `Действие '${action}' из панели артефактного агента.`;
            const response = action === 'approve'
                ? await knowledgeApi.approveArtifactAgentRun(preview.run.id, { comment })
                : action === 'changes'
                    ? await knowledgeApi.requestArtifactAgentRunChanges(preview.run.id, { comment })
                    : action === 'reject'
                        ? await knowledgeApi.rejectArtifactAgentRun(preview.run.id, { comment })
                        : await knowledgeApi.publishArtifactAgentRun(preview.run.id);
            setPreview(response);
            setRunEvents(response.events);
            if (action !== 'publish') {
                setIsPublishDialogOpen(false);
            }
            toast.success(action === 'publish' ? 'Артефакт опубликован' : 'Статус рассмотрения обновлен');
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось обновить артефакт';
            setError(message);
            toast.error(message);
        } finally {
            setActionBusy(null);
        }
    }, [preview]);

    const runControlAction = useCallback(async (action: 'validate' | 'retry' | 'cancel') => {
        if (!preview) {
            return;
        }

        setActionBusy(action);
        setError(null);
        try {
            const response = action === 'validate'
                ? await knowledgeApi.validateArtifactAgentRun(preview.run.id)
                : action === 'retry'
                    ? await knowledgeApi.retryArtifactAgentRun(preview.run.id)
                    : await knowledgeApi.cancelArtifactAgentRun(preview.run.id);
            setPreview(response);
            setRunEvents(response.events);
            setIsEditingArtifact(false);
            setIsPublishDialogOpen(false);
            toast.success(action === 'validate'
                ? 'Проверки выполнены'
                : action === 'retry'
                    ? 'Повторный запуск выполнен'
                    : 'Запуск отменен');
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось выполнить действие запуска';
            setError(message);
            toast.error(message);
        } finally {
            setActionBusy(null);
        }
    }, [preview]);

    const openPublishDialog = useCallback(() => {
        if (!preview) {
            return;
        }
        setPublishTitle(preview.artifact.title ?? '');
        setPublishTargetMode(preview.artifact.targetKnowledgePageId ? 'existing' : 'new');
        setPublishTargetPageId(preview.artifact.targetKnowledgePageId ?? '');
        setPublishParentNodeId(ROOT_TREE_LOCATION);
        setPublishExistingSearch('');
        setPublishParentSearch('');
        setPublishCreateTreeNode(false);
        setApproveIfNeeded(false);
        setIsPublishDialogOpen(true);
    }, [preview]);

    const startEditingArtifact = useCallback(() => {
        if (!preview) {
            return;
        }
        setDraftTitle(preview.artifact.title ?? '');
        setDraftMarkdown(preview.artifact.renderedMarkdown ?? '');
        setDraftPayloadText(jsonText(preview.artifact.payload ?? {}));
        setDraftError(null);
        setIsEditingArtifact(true);
        setActiveWorkspaceTab('artifact');
        setActiveTab('artifact');
    }, [preview]);

    const cancelEditingArtifact = useCallback(() => {
        setDraftError(null);
        setIsEditingArtifact(false);
    }, []);

    const saveArtifactDraft = useCallback(async () => {
        if (!preview) {
            return;
        }
        let payload: Record<string, any>;
        try {
            payload = JSON.parse(draftPayloadText) as Record<string, any>;
            if (!payload || Array.isArray(payload) || typeof payload !== 'object') {
            throw new Error('Данные артефакта должны быть JSON-объектом.');
            }
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Полезная нагрузка должна быть валидным JSON.';
            setDraftError(message);
            return;
        }

        setActionBusy('edit');
        setError(null);
        setDraftError(null);
        try {
            const response = await knowledgeApi.updateArtifactAgentDraft(preview.run.id, {
                title: draftTitle.trim() || preview.artifact.title,
                payload,
                renderedMarkdown: draftMarkdown,
                changeDescription: 'Ручная правка из панели артефактного агента.',
            });
            setPreview(response);
            setRunEvents(response.events);
            setIsEditingArtifact(false);
            toast.success('Черновик артефакта сохранен');
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось сохранить черновик артефакта';
            setError(message);
            toast.error(message);
        } finally {
            setActionBusy(null);
        }
    }, [draftMarkdown, draftPayloadText, draftTitle, preview]);

    const publishArtifact = useCallback(async () => {
        if (!preview) {
            return;
        }
        setActionBusy('publish');
        setError(null);
        try {
            const metadata: Record<string, any> = {
                source: 'artifact-agent-panel',
                targetMode: publishTargetMode,
            };
            if (publishTargetMode === 'existing' && selectedTargetPageNode) {
                metadata.targetPagePath = selectedTargetPageNode.path;
            }
            if (publishTargetMode === 'new' && publishCreateTreeNode) {
                metadata.targetTreeLocation = selectedPublishLocationLabel;
            }
            const request: PublishArtifactRequest = {
                title: publishTitle.trim() || preview.artifact.title,
                approveIfNeeded,
                targetKnowledgePageId: publishTargetMode === 'source'
                    ? pageId
                    : publishTargetMode === 'existing' && publishTargetPageId.trim()
                        ? publishTargetPageId.trim()
                        : null,
                metadata,
            };
            const response = await knowledgeApi.publishArtifactAgentRun(preview.run.id, request);
            if (
                publishTargetMode === 'new'
                && publishCreateTreeNode
                && response.artifact.targetKnowledgePageId
            ) {
                await knowledgeApi.createKnowledgePageTreeNode({
                    spaceId: selectedParentNode?.spaceId ?? undefined,
                    parentId: publishParentNodeId === ROOT_TREE_LOCATION ? null : publishParentNodeId,
                    itemType: 'PAGE',
                    itemId: response.artifact.targetKnowledgePageId,
                    title: request.title ?? response.artifact.title,
                });
            }
            setPreview(response);
            setRunEvents(response.events);
            setIsPublishDialogOpen(false);
            toast.success('Артефакт опубликован');
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось опубликовать артефакт';
            setError(message);
            toast.error(message);
        } finally {
            setActionBusy(null);
        }
    }, [approveIfNeeded, pageId, preview, publishCreateTreeNode, publishParentNodeId, publishTargetMode, publishTargetPageId, publishTitle, selectedParentNode, selectedPublishLocationLabel, selectedTargetPageNode]);

    const compareWithCurrentRun = useCallback(async (runId?: string | null) => {
        if (!preview) {
            return;
        }
        const fromRunId = (runId ?? compareRunId).trim();
        if (!fromRunId) {
            setError('Укажите идентификатор запуска для сравнения');
            return;
        }
        if (fromRunId === preview.run.id) {
            setError('Выберите другой запуск для сравнения');
            return;
        }

        setIsRunComparisonLoading(true);
        setError(null);
        try {
            const comparison = await knowledgeApi.compareArtifactAgentRuns(fromRunId, preview.run.id);
            setRunComparison(comparison);
            setCompareRunId(fromRunId);
            toast.success('Запуски сравнены');
        } catch (reason) {
            const message = reason instanceof Error ? reason.message : 'Не удалось сравнить запуски';
            setError(message);
            toast.error(message);
        } finally {
            setIsRunComparisonLoading(false);
        }
    }, [compareRunId, preview]);

    const openKnowledgePage = useCallback((targetPageId?: string | null) => {
        if (!targetPageId) {
            return;
        }
        window.location.assign(`/knowledge/${targetPageId}`);
    }, []);

    const renderReviewReasonsPanel = () => {
        if (validationReviewReasons.length === 0) {
            return null;
        }
        return (
            <section className={styles.reviewReasons}>
                <div className={styles.reviewReasonsHeader}>
                    <TriangleAlert size={16} />
                    <strong>Причины ревью</strong>
                    {selectedReviewReason && (
                        <button
                            type="button"
                            className={styles.clearFilterButton}
                            onClick={() => setSelectedReviewReasonKey('')}
                        >
                            Сбросить фильтр
                        </button>
                    )}
                </div>
                <div className={styles.reviewReasonList}>
                    {validationReviewReasons.map(reason => {
                        const isActive = selectedReviewReasonKey === reason.key;
                        return (
                            <button
                                type="button"
                                className={`${styles.reviewReason} ${isActive ? styles.reviewReasonActive : ''}`}
                                key={reason.key}
                                onClick={() => setSelectedReviewReasonKey(current => current === reason.key ? '' : reason.key)}
                            >
                                <div>
                                    <strong>{reason.label}</strong>
                                    <span>{reason.count} · {reason.severity}</span>
                                </div>
                                <small>{VALIDATION_MODE_LABELS[reason.mode] ?? reason.mode}</small>
                                {reason.details.length > 0 && <p>{reason.details[0]}</p>}
                                {reason.fieldPaths.length > 0 && (
                                    <div className={styles.reviewReasonFields}>
                                        {reason.fieldPaths.slice(0, 3).map(fieldPath => (
                                            <span key={fieldPath}>{fieldPath}</span>
                                        ))}
                                    </div>
                                )}
                            </button>
                        );
                    })}
                </div>
            </section>
        );
    };

    const renderPublishGateSummary = () => {
        if (publishOnlyValidationResults.length === 0) {
            return null;
        }
        return (
            <section className={styles.publishGateSummary}>
                <div>
                    <ShieldCheck size={15} />
                    <strong>Проверки публикации</strong>
                    <span>{publishOnlyValidationResults.length}</span>
                </div>
                <p>
                    {publishOnlySummary.failed} ошибок / {publishOnlySummary.warned} предупреждений.
                    Эти проверки не меняют качество черновика и применяются перед публикацией.
                </p>
            </section>
        );
    };

    const renderValidationCheckRow = (result: ArtifactAgentValidationResult) => {
        const mode = validationModeForResult(result);
        const details = validationEvidenceDetails(result);
        return (
            <article className={styles.checkRow} key={result.id}>
                <div className={styles.checkHeader}>
                    <span className={`${styles.checkStatus} ${STATUS_CLASS_BY_CHECK[result.status] ?? styles.checkMuted}`}>
                        {CHECK_STATUS_LABELS[result.status] ?? result.status}
                    </span>
                    <span className={`${styles.checkMode} ${VALIDATION_MODE_CLASS[mode] ?? styles.checkModeUnknown}`}>
                        {VALIDATION_MODE_LABELS[mode] ?? mode}
                    </span>
                    <strong>{result.validatorKey}</strong>
                    {result.fieldPath && <small>{result.fieldPath}</small>}
                    {result.blocking && <small>блокирует</small>}
                </div>
                <p>{result.message}</p>
                {result.suggestedFix && <small>{result.suggestedFix}</small>}
                {details.length > 0 && (
                    <div className={styles.checkDetails}>
                        {details.map(detail => (
                            <span key={detail}>{detail}</span>
                        ))}
                    </div>
                )}
            </article>
        );
    };

    const renderBatchReasonFilters = () => {
        if (activeBatchReviewReasons.length === 0 && !isBatchQualityLoading) {
            return null;
        }
        return (
            <div className={styles.batchReasonFilters}>
                <button
                    type="button"
                    className={!batchReviewReasonFilter ? styles.batchReasonFilterActive : ''}
                    onClick={() => setBatchReviewReasonFilter('')}
                    disabled={isBatchQualityLoading}
                >
                    Все
                </button>
                {activeBatchReviewReasons.map(reason => (
                    <button
                        type="button"
                        key={reason.reasonKey}
                        className={batchReviewReasonFilter === reason.reasonKey ? styles.batchReasonFilterActive : ''}
                        onClick={() => setBatchReviewReasonFilter(current => current === reason.reasonKey ? '' : reason.reasonKey)}
                        disabled={isBatchQualityLoading}
                    >
                        {reason.label}
                        <span>{reason.count}</span>
                    </button>
                ))}
                {isBatchQualityLoading && <span>Загрузка причин...</span>}
            </div>
        );
    };

    const batchReasonTagsFor = (item: BatchRunState) => {
        if (!item.runId) {
            return [];
        }
        return (batchReasonKeysByRunId.get(item.runId) ?? [])
            .map(reasonKey => ({
                key: reasonKey,
                label: batchReasonLabelByKey.get(reasonKey) ?? reasonKey,
            }));
    };

    if (!isOpen) {
        return null;
    }

    const isLifecycleBusy = Boolean(actionBusy);
    const isRunLaunchBusy = isRunning || isQueueing || isPollingQueuedRun || isBatchQueueing || isBatchPolling || Boolean(batchActionBusy);
    const canReview = Boolean(preview) && !['PUBLISHED', 'REJECTED'].includes(preview.artifact.status);
    const canEdit = Boolean(preview) && !['PUBLISHED', 'REJECTED', 'DEPRECATED'].includes(preview.artifact.status);
    const canApprove = canReview && preview?.run.qualityStatus !== 'FAIL';
    const canOpenPublishDialog = canReview && preview?.run.qualityStatus !== 'FAIL';
    const canPublish = Boolean(preview)
        && (approveIfNeeded || (preview.artifact.status === 'APPROVED' && preview.run.status === 'APPROVED'))
        && preview.run.qualityStatus !== 'FAIL';
    const canResumeRun = Boolean(currentRun)
        && ['FAILED', 'CANCELLED'].includes(currentRun.status)
        && !isLifecycleBusy
        && !isRunLaunchBusy;
    const canCancelRun = Boolean(currentRun)
        && ['QUEUED', 'RUNNING'].includes(currentRun.status)
        && !isLifecycleBusy
        && !isRunning
        && !isQueueing
        && !isBatchQueueing
        && !isBatchPolling
        && !Boolean(batchActionBusy);
    const publishedPageId = preview?.artifact.targetKnowledgePageId;
    const publishDialogCanSubmit = canPublish
        && (publishTargetMode !== 'existing' || Boolean(publishTargetPageId.trim()))
        && (publishTargetMode !== 'new' || !publishCreateTreeNode || Boolean(publishParentNodeId));
    const isArtifactReadMode = activeWorkspaceTab === 'artifact' && Boolean(preview) && !isEditingArtifact;
    const catalogTemplateLabel = isCatalogLoading
        ? 'Каталог загружается'
        : `${decompositionTemplates.length} шаблонов`;
    const activeBatchTotalLabel = activeBatchTotalCount || decompositionTemplates.length;
    const selectedTemplateLabel = selectedTemplate?.artifactType ?? (isCatalogLoading ? 'Загрузка каталога' : 'TABLE_DESCRIPTION_PAGE');
    const artifactTitle = preview?.artifact.title || selectedTemplate?.name || 'Артефакт';

    const body = (
        <div className={styles.modalOverlay} role="dialog" aria-modal="true" aria-label="Артефактный агент">
            <div className={styles.panel}>
                <div className={styles.header}>
                    <div className={styles.headerTitle}>
                        <Sparkles size={18} />
                        <div>
                            <h2>Артефактный агент</h2>
                            <span>{selectedTemplateLabel}</span>
                        </div>
                    </div>
                    <button className={styles.iconButton} type="button" onClick={onClose} aria-label="Закрыть">
                        <X size={16} />
                    </button>
                </div>

                <div className={`${styles.content} ${isArtifactReadMode ? styles.contentReadMode : ''}`}>
                    <aside className={`${styles.configColumn} ${isArtifactReadMode ? styles.configColumnReadMode : ''}`}>
                        <section className={styles.operatorPanel}>
                            <div className={styles.operatorHeader}>
                                <div>
                                    <h3>Декомпозиция документа</h3>
                                    <span>{catalogTemplateLabel} · {activeBatchStatusLabel}</span>
                                </div>
                                <strong>Прогресс {activeBatchProgressPercent}%</strong>
                            </div>
                            <div className={styles.progressTrack} aria-hidden="true">
                                <div className={styles.progressFill} style={{ width: `${activeBatchProgressPercent}%` }} />
                            </div>
                            <div className={styles.operatorMetrics}>
                                <span>Готово: {activeBatchCompletedCount} из {activeBatchTotalLabel}</span>
                                <span>Ревью: {batchNeedsReviewCount}</span>
                                <span>Ошибки: {batchFailedCount}</span>
                                {batchActiveCount > 0 && <span>В работе: {batchActiveCount}</span>}
                                {activeBatchElapsedLabel && <span>Длительность: {activeBatchElapsedLabel}</span>}
                                <span>{workerConcurrencyLabel}</span>
                                {workerDispatchLabel && <span>{workerDispatchLabel}</span>}
                                {workerRecoveryLabel && <span>{workerRecoveryLabel}</span>}
                                {workerSettings?.dispatchInProgress && <span>Worker выполняет dispatch</span>}
                                {workerSettings?.recoveryInProgress && <span>Recovery выполняется</span>}
                            </div>
                            <Button
                                variant="primary"
                                icon={isBatchQueueing || isBatchPolling ? <Loader2 size={16} className={styles.spinner} /> : <Play size={16} />}
                                onClick={() => {
                                    setActiveWorkspaceTab('overview');
                                    void enqueueDecompositionBatch();
                                }}
                                disabled={isRunLaunchBusy || isCatalogLoading || decompositionTemplates.length === 0}
                                fullWidth
                            >
                                {isBatchQueueing ? 'Постановка в очередь...' : isBatchPolling ? 'Декомпозиция выполняется...' : 'Запустить декомпозицию'}
                            </Button>
                            <div className={styles.operatorActions}>
                                <Button
                                    variant="secondary"
                                    size="small"
                                    icon={isRunning || isCatalogLoading ? <Loader2 size={14} className={styles.spinner} /> : <FileText size={14} />}
                                    onClick={() => void runPreview()}
                                    disabled={isRunLaunchBusy || isCatalogLoading || !selectedTemplateId}
                                >
                                    Предпросмотр шаблона
                                </Button>
                                <Button
                                    variant="secondary"
                                    size="small"
                                    icon={isQueueing || isPollingQueuedRun ? <Loader2 size={14} className={styles.spinner} /> : <Clock size={14} />}
                                    onClick={() => void enqueuePreview()}
                                    disabled={isRunLaunchBusy || isCatalogLoading || !selectedTemplateId}
                                >
                                    В очередь по шаблону
                                </Button>
                            </div>
                            {(batchHistory.length > 0 || activeBatchId || isBatchHistoryLoading) && (
                                <div className={styles.operatorHistory}>
                                    <label className={styles.batchHistorySelect}>
                                        <span>Последние запуски</span>
                                        <select
                                            className={styles.select}
                                            value={activeBatchId}
                                            onChange={(event) => {
                                                setActiveWorkspaceTab('overview');
                                                void selectBatchFromHistory(event.target.value);
                                            }}
                                            disabled={isRunLaunchBusy || isBatchHistoryLoading || batchHistory.length === 0}
                                        >
                                            {batchHistory.length === 0 ? (
                                                <option value="">{isBatchHistoryLoading ? 'Загрузка...' : 'История пуста'}</option>
                                            ) : batchHistory.map(batch => (
                                                <option key={batch.id} value={batch.id}>
                                                    {formatBatchOption(batch)}
                                                </option>
                                            ))}
                                        </select>
                                    </label>
                                    <button
                                        className={styles.inlineIconButton}
                                        type="button"
                                        title="Обновить текущий batch"
                                        aria-label="Обновить текущий batch"
                                        onClick={() => void refreshActiveBatch()}
                                        disabled={Boolean(batchActionBusy) || isBatchHistoryLoading || (!activeBatchId && batchHistory.length === 0)}
                                    >
                                        {batchActionBusy === 'refresh' || isBatchHistoryLoading
                                            ? <Loader2 size={14} className={styles.spinner} />
                                            : <RefreshCcw size={14} />}
                                    </button>
                                </div>
                            )}
                            {currentRun && (
                                <div className={styles.operatorRun}>
                                    <span>Текущий run</span>
                                    <strong>{RUN_STATUS_LABELS[currentRun.status] ?? currentRun.status}</strong>
                                    <small>{currentRun.id}</small>
                                </div>
                            )}
                        </section>

                        {error && <div className={styles.errorBanner}>{error}</div>}

                        <section className={styles.section}>
                            <div className={styles.sectionHeader}>
                                <h3>Шаблон</h3>
                            </div>
                            <select
                                className={styles.select}
                                value={selectedTemplateId}
                                onChange={(event) => {
                                    setSelectedTemplateId(event.target.value);
                                    setPreview(null);
                                    setQueuedRun(null);
                                    setQueuedRunIdInput('');
                                }}
                                disabled={isCatalogLoading || isRunLaunchBusy}
                            >
                                {templates.length === 0 && (
                                    <option value="">
                                        {isCatalogLoading ? 'Каталог загружается...' : 'Шаблоны не найдены'}
                                    </option>
                                )}
                                {templates.map(template => (
                                    <option key={template.id} value={template.id}>
                                        {template.name}
                                    </option>
                                ))}
                            </select>
                        </section>

                        {selectedTemplateAllowsDecomposition && (
                            <section className={styles.section}>
                                <label className={styles.checkboxRow}>
                                    <input
                                        type="checkbox"
                                        checked={forceDecomposition}
                                        onChange={(event) => setForceDecomposition(event.target.checked)}
                                        disabled={isRunLaunchBusy}
                                    />
                                    Пересобрать декомпозицию источника
                                </label>
                                <label className={styles.fieldLabel}>
                                    Профиль декомпозиции
                                    <select
                                        className={styles.select}
                                        value={selectedDecompositionProfileId}
                                        onChange={(event) => setSelectedDecompositionProfileId(event.target.value)}
                                        disabled={isRunLaunchBusy || !forceDecomposition || decompositionProfiles.length === 0}
                                    >
                                        <option value="">
                                            {decompositionProfiles.length === 0 ? 'Профили не настроены' : 'Профиль по умолчанию'}
                                        </option>
                                        {decompositionProfiles.map(profile => (
                                            <option key={profile.id} value={profile.id}>
                                                {profile.name}{profile.publishedVersion?.version ? ` · v${profile.publishedVersion.version}` : ''}
                                            </option>
                                        ))}
                                    </select>
                                </label>
                            </section>
                        )}

                        <section className={styles.section}>
                            <div className={styles.sectionHeader}>
                                <h3>Декомпозиция артефактами</h3>
                                <span>{catalogTemplateLabel}</span>
                            </div>
                            <Button
                                variant="secondary"
                                icon={isBatchQueueing || isBatchPolling ? <Loader2 size={16} className={styles.spinner} /> : <Play size={16} />}
                                onClick={() => void enqueueDecompositionBatch()}
                                disabled={isRunLaunchBusy || isCatalogLoading || decompositionTemplates.length === 0}
                                fullWidth
                            >
                                {isBatchQueueing ? 'Постановка в очередь...' : isBatchPolling ? 'Выполняется...' : 'Запустить весь набор'}
                            </Button>
                            {(batchHistory.length > 0 || activeBatchId || isBatchHistoryLoading) && (
                                <div className={styles.batchToolbar}>
                                    <label className={styles.batchHistorySelect}>
                                        <span>История запусков</span>
                                        <select
                                            className={styles.select}
                                            value={activeBatchId}
                                            onChange={(event) => void selectBatchFromHistory(event.target.value)}
                                            disabled={isRunLaunchBusy || isBatchHistoryLoading || batchHistory.length === 0}
                                        >
                                            {batchHistory.length === 0 ? (
                                                <option value="">{isBatchHistoryLoading ? 'Загрузка...' : 'История пуста'}</option>
                                            ) : batchHistory.map(batch => (
                                                <option key={batch.id} value={batch.id}>
                                                    {formatBatchOption(batch)}
                                                </option>
                                            ))}
                                        </select>
                                    </label>
                                    <div className={styles.batchToolbarActions}>
                                        <button
                                            className={styles.inlineIconButton}
                                            type="button"
                                            title="Обновить батч"
                                            aria-label="Обновить батч"
                                            onClick={() => void refreshActiveBatch()}
                                            disabled={Boolean(batchActionBusy) || isBatchHistoryLoading || (!activeBatchId && batchHistory.length === 0)}
                                        >
                                            {batchActionBusy === 'refresh' || isBatchHistoryLoading
                                                ? <Loader2 size={14} className={styles.spinner} />
                                                : <RefreshCcw size={14} />}
                                        </button>
                                        <button
                                            className={styles.inlineIconButton}
                                            type="button"
                                            title="Отменить активные строки батча"
                                            aria-label="Отменить активные строки батча"
                                            onClick={() => void runBatchAction('cancel')}
                                            disabled={Boolean(batchActionBusy) || !activeBatchId || !hasActiveBatchRuns || Boolean(activeBatch && BATCH_FINAL_STATUSES.has(activeBatch.status))}
                                        >
                                            {batchActionBusy === 'cancel'
                                                ? <Loader2 size={14} className={styles.spinner} />
                                                : <X size={14} />}
                                        </button>
                                        <button
                                            className={styles.inlineIconButton}
                                            type="button"
                                            title="Продолжить ошибочные и отмененные строки"
                                            aria-label="Продолжить ошибочные и отмененные строки"
                                            onClick={() => void runBatchAction('resume')}
                                            disabled={Boolean(batchActionBusy) || !activeBatchId || batchResumableCount === 0}
                                        >
                                            {batchActionBusy === 'resume'
                                                ? <Loader2 size={14} className={styles.spinner} />
                                                : <Play size={14} />}
                                        </button>
                                        <button
                                            className={styles.inlineIconButton}
                                            type="button"
                                            title="Повторить строки с ошибкой"
                                            aria-label="Повторить строки с ошибкой"
                                            onClick={() => void runBatchAction('retryFailed')}
                                            disabled={Boolean(batchActionBusy) || !activeBatchId || batchFailedCount === 0}
                                        >
                                            {batchActionBusy === 'retryFailed'
                                                ? <Loader2 size={14} className={styles.spinner} />
                                                : <RefreshCcw size={14} />}
                                        </button>
                                    </div>
                                </div>
                            )}
                            {batchRuns.length > 0 && (
                                <div className={styles.batchPanel}>
                                    <div className={styles.batchSummary}>
                                        <strong>{activeBatchCompletedCount}/{activeBatchTotalCount} готово</strong>
                                        <span>{activeBatchActivityLabel}</span>
                                    </div>
                                    {renderBatchReasonFilters()}
                                    <div className={styles.batchProgress}>
                                        <div className={styles.progressTrack} aria-hidden="true">
                                            <div className={styles.progressFill} style={{ width: `${activeBatchProgressPercent}%` }} />
                                        </div>
                                        <div className={styles.batchTelemetry}>
                                            <span>{activeBatchProgressPercent}%</span>
                                            {activeBatchStageLabel && <span>{activeBatchStageLabel}</span>}
                                            {activeBatchCurrentLabel && <span>Текущий: {activeBatchCurrentLabel}</span>}
                                            {activeBatchLastActivityLabel && <span>Активность: {activeBatchLastActivityLabel}</span>}
                                            {activeBatchElapsedLabel && <span>Время: {activeBatchElapsedLabel}</span>}
                                            {activeBatchStaleLabel && <span className={styles.batchTelemetryWarn}>Без активности: {activeBatchStaleLabel}</span>}
                                        </div>
                                    </div>
                                    <div className={styles.batchRunList}>
                                        {filteredBatchRuns.length === 0 ? (
                                            <div className={styles.emptyInline}>
                                                {batchReviewReasonFilter ? 'Нет строк batch с выбранной причиной ревью.' : 'Строки batch пока не получены.'}
                                            </div>
                                        ) : filteredBatchRuns.map(item => (
                                            <article className={styles.batchRunRow} key={item.templateId}>
                                                <div>
                                                    <strong>{item.templateName}</strong>
                                                    <small>{item.artifactType}</small>
                                                    <small>{item.runId ?? item.templateKey}</small>
                                                </div>
                                                <div className={styles.batchRunActions}>
                                                    <span className={`${styles.batchRunStatus} ${
                                                        item.status === 'ERROR' || item.status === 'FAILED'
                                                            ? styles.batchRunStatusFailed
                                                            : RUN_FINAL_STATUSES.has(item.status)
                                                                ? styles.batchRunStatusDone
                                                                : styles.batchRunStatusActive
                                                    }`}>
                                                        {BATCH_STATUS_LABELS[item.status] ?? RUN_STATUS_LABELS[item.status] ?? item.status}
                                                        {typeof item.qualityScore === 'number' ? ` · ${scoreLabel(item.qualityScore)}` : ''}
                                                    </span>
                                                    {item.runId && (
                                                        <button
                                                            className={styles.inlineIconButton}
                                                            type="button"
                                                            title="Открыть запуск"
                                                            aria-label={`Открыть запуск ${item.templateName}`}
                                                            onClick={() => void pollQueuedRun(item.runId ?? '')}
                                                            disabled={isPollingQueuedRun}
                                                        >
                                                            <ExternalLink size={14} />
                                                        </button>
                                                    )}
                                                </div>
                                                {batchReasonTagsFor(item).length > 0 && (
                                                    <div className={styles.batchReasonTags}>
                                                        {batchReasonTagsFor(item).map(reason => (
                                                            <span key={reason.key}>{reason.label}</span>
                                                        ))}
                                                    </div>
                                                )}
                                                {item.errorMessage && <p>{item.errorMessage}</p>}
                                            </article>
                                        ))}
                                    </div>
                                </div>
                            )}
                        </section>

                        <div className={styles.launchActions}>
                            <Button
                                variant="primary"
                                icon={isRunning || isCatalogLoading ? <Loader2 size={16} className={styles.spinner} /> : <Play size={16} />}
                                onClick={() => void runPreview()}
                                disabled={isRunLaunchBusy || isCatalogLoading || !selectedTemplateId}
                                fullWidth
                            >
                                {isRunning ? 'Запуск...' : 'Запустить предпросмотр'}
                            </Button>
                            <Button
                                variant="secondary"
                                icon={isQueueing || isPollingQueuedRun ? <Loader2 size={16} className={styles.spinner} /> : <Clock size={16} />}
                                onClick={() => void enqueuePreview()}
                                disabled={isRunLaunchBusy || isCatalogLoading || !selectedTemplateId}
                                fullWidth
                            >
                                {isQueueing ? 'Очередь...' : 'Поставить в очередь'}
                            </Button>
                        </div>

                        <section className={styles.runLookupPanel}>
                            <label className={styles.fieldLabel}>
                                ID фонового запуска
                                <input
                                    className={styles.input}
                                    value={queuedRunIdInput}
                                    onChange={(event) => setQueuedRunIdInput(event.target.value)}
                                    placeholder="run id"
                                    disabled={isPollingQueuedRun}
                                />
                            </label>
                            <Button
                                variant="secondary"
                                size="small"
                                icon={isPollingQueuedRun ? <Loader2 size={14} className={styles.spinner} /> : <RefreshCcw size={14} />}
                                onClick={loadQueuedRun}
                                disabled={isPollingQueuedRun || !queuedRunIdInput.trim()}
                                fullWidth
                            >
                                Загрузить запуск
                            </Button>
                            {queuedRun && (
                                <div className={styles.runStatusBox}>
                                    <div>
                                        <strong>{queuedRun.status}</strong>
                                        <small>{queuedRun.id}</small>
                                    </div>
                                    <span>{queuedRun.qualityStatus ?? 'качество ожидается'}</span>
                                </div>
                            )}
                        </section>
                    </aside>

                    <main className={styles.resultColumn}>
                        <div className={styles.workspaceSwitcher}>
                            <span className={styles.workspaceSwitcherLabel}>Режим окна</span>
                            <div className={styles.workspaceTabs} aria-label="Рабочие режимы артефактного агента">
                                {(['overview', 'artifact', 'quality', 'settings'] as WorkspaceTab[]).map(tab => (
                                    <button
                                        key={tab}
                                        type="button"
                                        className={activeWorkspaceTab === tab ? styles.workspaceTabActive : styles.workspaceTab}
                                        aria-pressed={activeWorkspaceTab === tab}
                                        onClick={() => setActiveWorkspaceTab(tab)}
                                    >
                                        {WORKSPACE_TAB_LABELS[tab]}
                                    </button>
                                ))}
                            </div>
                        </div>

                        {activeWorkspaceTab === 'overview' && (
                            <div className={styles.overviewPane}>
                                <section className={styles.overviewHero}>
                                    <div>
                                        <span>Рабочий запуск</span>
                                        <h3>{activeBatch ? `Batch: ${activeBatchStatusLabel}` : 'Готово к декомпозиции документа'}</h3>
                                        <p>{activeBatchCurrentLabel ? `Текущий шаблон: ${activeBatchCurrentLabel}` : 'Запустите весь набор шаблонов или откройте готовый запуск из истории.'}</p>
                                    </div>
                                    <div className={styles.overviewProgress}>
                                        <strong>{activeBatchProgressPercent}% выполнено</strong>
                                        <span>{activeBatchStatusLabel}</span>
                                    </div>
                                </section>
                                <section className={styles.metricGrid}>
                                    <article className={styles.metricCard}>
                                        <span>Артефакты</span>
                                        <strong>{activeBatchCompletedCount}/{activeBatchTotalCount || decompositionTemplates.length}</strong>
                                        <small>готово</small>
                                    </article>
                                    <article className={styles.metricCard}>
                                        <span>Ревью</span>
                                        <strong>{batchNeedsReviewCount}</strong>
                                        <small>ожидают решения</small>
                                    </article>
                                    <article className={styles.metricCard}>
                                        <span>Ошибки</span>
                                        <strong>{batchFailedCount}</strong>
                                        <small>можно повторить</small>
                                    </article>
                                    <article className={styles.metricCard}>
                                        <span>Активность</span>
                                        <strong>{activeBatchLastActivityLabel || '—'}</strong>
                                        <small>{activeBatchElapsedLabel || 'время появится после запуска'}</small>
                                    </article>
                                </section>
                                {(batchStageTimings.length > 0 || slowestTemplateTimings.length > 0 || activeBatchAverageRunLabel || activeBatchMaxRunLabel) && (
                                    <section className={styles.throughputPanel}>
                                        <div className={styles.sectionHeader}>
                                            <h3>Throughput</h3>
                                            <span>
                                                {activeBatchAverageRunLabel ? `средний run ${activeBatchAverageRunLabel}` : 'derived timing'}
                                                {activeBatchMaxRunLabel ? ` · максимум ${activeBatchMaxRunLabel}` : ''}
                                            </span>
                                        </div>
                                        {batchStageTimings.length > 0 && (
                                            <div className={styles.stageTimingGrid}>
                                                {batchStageTimings.map(timing => (
                                                    <article className={timing.running ? styles.stageTimingActive : styles.stageTimingCard} key={timing.stage}>
                                                        <span>{timing.label || BATCH_STAGE_LABELS[timing.stage] || timing.stage}</span>
                                                        <strong>{formatElapsedSeconds(timing.durationSeconds) || '—'}</strong>
                                                        <small>{timing.running ? 'сейчас выполняется' : timing.completedAt ? `до ${formatRunTime(timing.completedAt)}` : 'ожидает данных'}</small>
                                                    </article>
                                                ))}
                                            </div>
                                        )}
                                        {slowestTemplateTimings.length > 0 && (
                                            <div className={styles.templateTimingList}>
                                                {slowestTemplateTimings.map(timing => (
                                                    <div key={`${timing.runId ?? timing.templateKey}-${timing.templateName}`}>
                                                        <span>{timing.templateName || timing.templateKey || timing.artifactType || 'Шаблон'}</span>
                                                        <strong>{formatElapsedSeconds(timing.durationSeconds) || formatElapsedSeconds(timing.queuedSeconds) || '—'}</strong>
                                                        <small>{timing.running ? 'в работе' : BATCH_STATUS_LABELS[timing.status ?? ''] ?? RUN_STATUS_LABELS[timing.status ?? ''] ?? timing.status}</small>
                                                    </div>
                                                ))}
                                            </div>
                                        )}
                                    </section>
                                )}
                                {hasRunProgress && (
                                    <RunProgressPanel
                                        run={currentRun}
                                        events={visibleRunEvents}
                                        progress={progressState}
                                        canResume={canResumeRun}
                                        isResuming={actionBusy === 'resume'}
                                        onResume={() => void resumeRun()}
                                        canCancel={canCancelRun}
                                        isCancelling={actionBusy === 'cancelRun'}
                                        onCancel={() => void cancelRun()}
                                    />
                                )}
                                <section className={styles.artifactQueuePanel}>
                                    <div className={styles.sectionHeader}>
                                        <h3>Артефакты batch</h3>
                                        <span>
                                            {batchReadyCount}/{batchRuns.length || decompositionTemplates.length} готовы
                                            {batchReviewReasonFilter ? ` · ${filteredBatchRuns.length}/${batchRuns.length}` : ''}
                                        </span>
                                    </div>
                                    {renderBatchReasonFilters()}
                                    {batchRuns.length === 0 ? (
                                        <div className={styles.emptyInline}>История артефактной декомпозиции пока пуста.</div>
                                    ) : filteredBatchRuns.length === 0 ? (
                                        <div className={styles.emptyInline}>Нет артефактов batch с выбранной причиной ревью.</div>
                                    ) : (
                                        <div className={styles.artifactRunGrid}>
                                            {filteredBatchRuns.map(item => (
                                                <article className={styles.artifactRunCard} key={item.templateId}>
                                                    <div>
                                                        <strong>{item.templateName}</strong>
                                                        <small>{item.artifactType}</small>
                                                    </div>
                                                    <span className={`${styles.batchRunStatus} ${
                                                        item.status === 'ERROR' || item.status === 'FAILED'
                                                            ? styles.batchRunStatusFailed
                                                            : RUN_FINAL_STATUSES.has(item.status)
                                                                ? styles.batchRunStatusDone
                                                                : styles.batchRunStatusActive
                                                    }`}>
                                                        {BATCH_STATUS_LABELS[item.status] ?? RUN_STATUS_LABELS[item.status] ?? item.status}
                                                        {typeof item.qualityScore === 'number' ? ` · ${scoreLabel(item.qualityScore)}` : ''}
                                                    </span>
                                                    {item.runId && (
                                                        <button
                                                            className={styles.linkButton}
                                                            type="button"
                                                            onClick={() => void pollQueuedRun(item.runId ?? '')}
                                                            disabled={isPollingQueuedRun}
                                                        >
                                                            <ExternalLink size={13} />
                                                            Открыть артефакт
                                                        </button>
                                                    )}
                                                    {batchReasonTagsFor(item).length > 0 && (
                                                        <div className={styles.batchReasonTags}>
                                                            {batchReasonTagsFor(item).map(reason => (
                                                                <span key={reason.key}>{reason.label}</span>
                                                            ))}
                                                        </div>
                                                    )}
                                                    {item.errorMessage && <p>Ошибка: {item.errorMessage}</p>}
                                                </article>
                                            ))}
                                        </div>
                                    )}
                                </section>
                            </div>
                        )}

                        {activeWorkspaceTab === 'quality' && (
                            <div className={styles.qualityWorkspace}>
                                {preview ? (
                                    <>
                                        <div className={styles.summaryBar}>
                                            <div className={styles.summaryItem}>
                                                <ShieldCheck size={16} />
                                                <span>{QUALITY_LABELS[preview.run.qualityStatus ?? ''] ?? preview.run.qualityStatus ?? 'Неизвестно'}</span>
                                            </div>
                                            <div className={styles.summaryItem}>
                                                <CheckCircle2 size={16} />
                                                <span>{scoreLabel(preview.run.qualityScore)}</span>
                                            </div>
                                            <div className={styles.summaryItem}>
                                                <TriangleAlert size={16} />
                                                <span>{validationSummary.failed} ошибок / {validationSummary.warned} предупреждений</span>
                                            </div>
                                            <div className={styles.summaryItem}>
                                                <FileText size={16} />
                                                <span>{preview.citations.length} источников</span>
                                            </div>
                                        </div>
                                        {renderReviewReasonsPanel()}
                                        {renderPublishGateSummary()}
                                        <div className={styles.qualityColumns}>
                                            <section className={styles.checkList}>
                                                <div className={styles.sectionHeader}>
                                                    <h3>Проверки</h3>
                                                    <span>
                                                        {visibleValidationResults.length}
                                                        {selectedReviewReason ? `/${preview.validationResults.length}` : ''}
                                                    </span>
                                                </div>
                                                {selectedReviewReason && (
                                                    <div className={styles.checkFilterNotice}>
                                                        Фильтр: {selectedReviewReason.label}
                                                    </div>
                                                )}
                                                {visibleValidationResults.map(renderValidationCheckRow)}
                                            </section>
                                            <section className={styles.citationList}>
                                                <div className={styles.sectionHeader}>
                                                    <h3>Связь с источником</h3>
                                                    <span>{preview.citations.length}</span>
                                                </div>
                                                {preview.citations.length === 0 ? (
                                                    <div className={styles.emptyInline}>Источники не приложены.</div>
                                                ) : preview.citations.map(citation => (
                                                    <article className={styles.citationRow} key={citation.id}>
                                                        <div className={styles.citationHeader}>
                                                            <strong>{citation.artifactFieldPath}</strong>
                                                            <span>{citation.sourceType}</span>
                                                            {citation.confidence !== undefined && citation.confidence !== null && (
                                                                <small>{scoreLabel(citation.confidence)}</small>
                                                            )}
                                                        </div>
                                                        <div className={styles.citationMeta}>
                                                            {citation.sourcePath || citation.sourceFragmentKey || 'Фрагмент источника'}
                                                        </div>
                                                        {citation.sourceSnippet && <p className={styles.citationSnippet}>{citation.sourceSnippet}</p>}
                                                    </article>
                                                ))}
                                            </section>
                                        </div>
                                    </>
                                ) : (
                                    <div className={styles.emptyState}>
                                        <ShieldCheck size={30} />
                                        <span>Качество появится после открытия готового артефакта.</span>
                                    </div>
                                )}
                            </div>
                        )}

                        {activeWorkspaceTab === 'settings' && (
                            <div className={styles.settingsWorkspace}>
                                <section className={styles.section}>
                                    <div className={styles.sectionHeader}>
                                        <h3>Worker</h3>
                                        <span>{isWorkerSettingsLoading ? 'загрузка' : workerSettings?.enabled === false ? 'выключен' : 'активен'}</span>
                                    </div>
                                    {workerSettings ? (
                                        <div className={styles.workerSettingsGrid}>
                                            <span>Run concurrency</span>
                                            <strong>{workerSettings.effectiveRunConcurrency ?? '—'}</strong>
                                            <span>Run fetch</span>
                                            <strong>{workerSettings.effectiveRunFetchSize ?? '—'}</strong>
                                            <span>Stage dispatch</span>
                                            <strong>{workerSettings.effectiveStageDispatchSize ?? '—'}</strong>
                                            <span>Legacy batch</span>
                                            <strong>{workerSettings.legacyBatchSize ?? '—'}</strong>
                                            <span>Poll delay</span>
                                            <strong>{formatElapsedSeconds(Math.round((workerSettings.pollDelayMs ?? 0) / 1000)) || '—'}</strong>
                                            <span>Recovery timeout</span>
                                            <strong>{workerSettings.staleRecoveryEnabled ? formatElapsedSeconds(workerSettings.staleRecoveryTimeoutSeconds) || '—' : 'выключен'}</strong>
                                            <span>Recovery batch</span>
                                            <strong>{workerSettings.staleRecoveryBatchSize ?? '—'}</strong>
                                            <span>Состояние</span>
                                            <strong>{workerSettings.dispatchInProgress ? 'dispatch' : workerSettings.recoveryInProgress ? 'recovery' : 'idle'}</strong>
                                        </div>
                                    ) : (
                                        <div className={styles.emptyInline}>
                                            {isWorkerSettingsLoading ? 'Загружаем worker-настройки...' : 'Worker-настройки недоступны.'}
                                        </div>
                                    )}
                                </section>
                                <section className={styles.section}>
                                    <div className={styles.sectionHeader}>
                                        <h3>Навыки</h3>
                                        <span>{selectedSkillKeys.length}/{skills.length}</span>
                                    </div>
                                    <div className={styles.optionListCompact}>
                                        {skills.map(skill => (
                                            <label className={styles.optionRow} key={skill.id}>
                                                <input
                                                    type="checkbox"
                                                    checked={selectedSkillKeys.includes(skill.key)}
                                                    onChange={() => setSelectedSkillKeys(current => toggleKey(current, skill.key))}
                                                    disabled={isRunLaunchBusy}
                                                />
                                                <span>
                                                    <strong>{skill.name}</strong>
                                                    <small>{skill.skillType}</small>
                                                </span>
                                            </label>
                                        ))}
                                    </div>
                                </section>
                                <section className={styles.section}>
                                    <div className={styles.sectionHeader}>
                                        <h3>Проверки</h3>
                                        <span>{selectedValidatorKeys.length}/{validators.length}</span>
                                    </div>
                                    <div className={styles.optionListCompact}>
                                        {validators.map(validator => (
                                            <label className={styles.optionRow} key={validator.id}>
                                                <input
                                                    type="checkbox"
                                                    checked={selectedValidatorKeys.includes(validator.key)}
                                                    onChange={() => setSelectedValidatorKeys(current => toggleKey(current, validator.key))}
                                                    disabled={isRunLaunchBusy}
                                                />
                                                <span>
                                                    <strong>{validator.name}</strong>
                                                    <small>{validator.severity}{validator.blocking ? ' / блокирует' : ''}</small>
                                                </span>
                                            </label>
                                        ))}
                                    </div>
                                </section>
                            </div>
                        )}

                        {activeWorkspaceTab === 'artifact' && (
                        !preview ? (
                            hasRunProgress ? (
                                <div className={styles.progressOnlyPane}>
                                    <RunProgressPanel
                                        run={currentRun}
                                        events={visibleRunEvents}
                                        progress={progressState}
                                        canResume={canResumeRun}
                                        isResuming={actionBusy === 'resume'}
                                        onResume={() => void resumeRun()}
                                        canCancel={canCancelRun}
                                        isCancelling={actionBusy === 'cancelRun'}
                                        onCancel={() => void cancelRun()}
                                    />
                                </div>
                            ) : (
                                <div className={styles.emptyState}>
                                    {isCatalogLoading ? <Loader2 size={28} className={styles.spinner} /> : <FileText size={30} />}
                                    <span>{isCatalogLoading ? 'Каталог загружается...' : 'Предпросмотр появится здесь'}</span>
                                </div>
                            )
                        ) : (
                            <div className={styles.artifactReaderShell}>
                                <section className={styles.artifactReaderHeader}>
                                    <div className={styles.artifactReaderTitle}>
                                        <span>{RUN_STATUS_LABELS[preview.run.status] ?? preview.run.status}</span>
                                        <strong>Черновик: {artifactTitle}</strong>
                                    </div>
                                    <div className={styles.artifactReaderStats}>
                                        <span>
                                            <ShieldCheck size={14} />
                                            {QUALITY_LABELS[preview.run.qualityStatus ?? ''] ?? preview.run.qualityStatus ?? 'Неизвестно'}
                                        </span>
                                        <span>
                                            <CheckCircle2 size={14} />
                                            {scoreLabel(preview.run.qualityScore)}
                                        </span>
                                        <span>
                                            <TriangleAlert size={14} />
                                            {validationSummary.failed}/{validationSummary.warned}
                                        </span>
                                        <span>
                                            <FileText size={14} />
                                            {preview.citations.length}
                                        </span>
                                    </div>
                                </section>
                                {renderReviewReasonsPanel()}
                                {renderPublishGateSummary()}

                                <div className={styles.actionBar}>
                                    <Button
                                        variant="secondary"
                                        size="small"
                                        icon={actionBusy === 'edit' ? <Loader2 size={14} className={styles.spinner} /> : <Edit3 size={14} />}
                                        onClick={startEditingArtifact}
                                        disabled={!canEdit || isLifecycleBusy || isEditingArtifact}
                                    >
                                        Править
                                    </Button>
                                    <Button
                                        variant="secondary"
                                        size="small"
                                        icon={actionBusy === 'approve' ? <Loader2 size={14} className={styles.spinner} /> : <Check size={14} />}
                                        onClick={() => void runLifecycleAction('approve')}
                                        disabled={!canApprove || isLifecycleBusy}
                                    >
                                        Согласовать
                                    </Button>
                                    <Button
                                        variant="secondary"
                                        size="small"
                                        icon={actionBusy === 'validate' ? <Loader2 size={14} className={styles.spinner} /> : <ShieldCheck size={14} />}
                                        onClick={() => void runControlAction('validate')}
                                        disabled={!canEdit || isLifecycleBusy}
                                    >
                                        Проверить
                                    </Button>
                                    <Button
                                        variant="secondary"
                                        size="small"
                                        icon={actionBusy === 'retry' ? <Loader2 size={14} className={styles.spinner} /> : <RefreshCcw size={14} />}
                                        onClick={() => void runControlAction('retry')}
                                        disabled={isLifecycleBusy || preview.run.status === 'PUBLISHED'}
                                    >
                                        Повторить
                                    </Button>
                                    <Button
                                        variant="secondary"
                                        size="small"
                                        icon={actionBusy === 'resume' ? <Loader2 size={14} className={styles.spinner} /> : <RefreshCcw size={14} />}
                                        onClick={() => void resumeRun()}
                                        disabled={!canResumeRun}
                                    >
                                        Продолжить
                                    </Button>
                                    <Button
                                        variant="secondary"
                                        size="small"
                                        icon={actionBusy === 'changes' ? <Loader2 size={14} className={styles.spinner} /> : <TriangleAlert size={14} />}
                                        onClick={() => void runLifecycleAction('changes')}
                                        disabled={!canReview || isLifecycleBusy}
                                    >
                                        Правки
                                    </Button>
                                    <Button
                                        variant="danger"
                                        size="small"
                                        icon={actionBusy === 'reject' ? <Loader2 size={14} className={styles.spinner} /> : <X size={14} />}
                                        onClick={() => void runLifecycleAction('reject')}
                                        disabled={!canReview || isLifecycleBusy}
                                    >
                                        Отклонить
                                    </Button>
                                    <Button
                                        variant="danger"
                                        size="small"
                                        icon={actionBusy === 'cancel' ? <Loader2 size={14} className={styles.spinner} /> : <X size={14} />}
                                        onClick={() => void runControlAction('cancel')}
                                        disabled={isLifecycleBusy || preview.run.status === 'PUBLISHED'}
                                    >
                                        Отменить
                                    </Button>
                                    <Button
                                        variant="primary"
                                        size="small"
                                        icon={<Send size={14} />}
                                        onClick={openPublishDialog}
                                        disabled={!canOpenPublishDialog || isLifecycleBusy}
                                    >
                                        Опубликовать
                                    </Button>
                                    {publishedPageId && (
                                        <Button
                                            variant="secondary"
                                            size="small"
                                            icon={<ExternalLink size={14} />}
                                            onClick={() => openKnowledgePage(publishedPageId)}
                                        >
                                            Открыть страницу
                                        </Button>
                                    )}
                                </div>

                                {isPublishDialogOpen && (
                                    <div className={styles.publishPanel}>
                                        <div className={styles.publishHeader}>
                                            <strong>Публикация артефакта</strong>
                                            <button
                                                type="button"
                                                className={styles.inlineIconButton}
                                                onClick={() => setIsPublishDialogOpen(false)}
                                                aria-label="Закрыть диалог публикации"
                                            >
                                                <X size={14} />
                                            </button>
                                        </div>
                                        <div className={styles.publishGrid}>
                                            <label className={styles.fieldLabel}>
                                                Заголовок
                                                <input
                                                    className={styles.input}
                                                    value={publishTitle}
                                                    onChange={(event) => setPublishTitle(event.target.value)}
                                                />
                                            </label>
                                            <label className={styles.fieldLabel}>
                                                Куда публиковать
                                                <select
                                                    className={styles.select}
                                                    value={publishTargetMode}
                                                    onChange={(event) => setPublishTargetMode(event.target.value as PublishTargetMode)}
                                                >
                            <option value="new">Новая страница базы знаний</option>
                                                    <option value="source">Обновить текущую страницу</option>
                                                    <option value="existing">Обновить существующую страницу</option>
                                                </select>
                                            </label>
                                            {publishTargetMode === 'existing' && (
                                                <>
                                                    <label className={styles.fieldLabel}>
                                                        Поиск целевой страницы
                                                        <input
                                                            className={styles.input}
                                                            value={publishExistingSearch}
                                                            onChange={(event) => setPublishExistingSearch(event.target.value)}
                                                            placeholder="Название или путь в дереве"
                                                            disabled={isTreeLoading}
                                                        />
                                                    </label>
                                                    <label className={styles.fieldLabel}>
                                                        Целевая страница
                                                        <select
                                                            className={styles.select}
                                                            value={publishTargetPageId}
                                                            onChange={(event) => setPublishTargetPageId(event.target.value)}
                                                            disabled={isTreeLoading}
                                                        >
                                                            <option value="">{isTreeLoading ? 'Страницы загружаются...' : 'Выберите страницу'}</option>
                                                            {targetPageOptions.map(node => (
                                                                <option key={node.id} value={node.itemId ?? ''}>
                                                                    {treeOptionLabel(node)}
                                                                </option>
                                                            ))}
                                                        </select>
                                                    </label>
                                                    {!isTreeLoading && targetPageOptions.length === 0 && (
                                                        <div className={styles.emptyInline}>Страницы по этому поиску не найдены.</div>
                                                    )}
                                                    {selectedTargetPageNode && (
                                                        <div className={styles.treeHint}>Выбрано: {treeOptionLabel(selectedTargetPageNode)}</div>
                                                    )}
                                                </>
                                            )}
                                            {publishTargetMode === 'new' && (
                                                <>
                                                    <label className={styles.checkboxRow}>
                                                        <input
                                                            type="checkbox"
                                                            checked={publishCreateTreeNode}
                                                            onChange={(event) => setPublishCreateTreeNode(event.target.checked)}
                                                        />
                                                        Добавить в дерево после публикации
                                                    </label>
                                                    {publishCreateTreeNode && (
                                                        <>
                                                            <label className={styles.fieldLabel}>
                                                                Поиск места публикации
                                                                <input
                                                                    className={styles.input}
                                                                    value={publishParentSearch}
                                                                    onChange={(event) => setPublishParentSearch(event.target.value)}
                                                                    placeholder="Папка, страница или путь"
                                                                    disabled={isTreeLoading}
                                                                />
                                                            </label>
                                                            <label className={styles.fieldLabel}>
                                                                Место в дереве
                                                                <select
                                                                    className={styles.select}
                                                                    value={publishParentNodeId}
                                                                    onChange={(event) => setPublishParentNodeId(event.target.value)}
                                                                >
                                                                    <option value={ROOT_TREE_LOCATION}>
                                                                        {isTreeLoading ? 'Корень дерева, дерево загружается...' : 'Корень дерева'}
                                                                    </option>
                                                                    {publishLocationOptions.map(node => (
                                                                        <option key={node.id} value={node.id}>
                                                                            {treeOptionLabel(node)}
                                                                        </option>
                                                                    ))}
                                                                </select>
                                                            </label>
                                                            {!isTreeLoading && publishLocationOptions.length === 0 && publishParentSearch.trim() && (
                                                                <div className={styles.emptyInline}>Место публикации по этому поиску не найдено.</div>
                                                            )}
                                                            <div className={styles.treeHint}>Будет добавлено в: {selectedPublishLocationLabel}</div>
                                                        </>
                                                    )}
                                                </>
                                            )}
                                            <label className={styles.checkboxRow}>
                                                <input
                                                    type="checkbox"
                                                    checked={approveIfNeeded}
                                                    onChange={(event) => setApproveIfNeeded(event.target.checked)}
                                                />
                                                Согласовать перед публикацией, если нужно
                                            </label>
                                        </div>
                                        <div className={styles.publishActions}>
                                            <Button
                                                variant="secondary"
                                                size="small"
                                                onClick={() => setIsPublishDialogOpen(false)}
                                                disabled={isLifecycleBusy}
                                            >
                                                Отмена
                                            </Button>
                                            <Button
                                                variant="primary"
                                                size="small"
                                                icon={actionBusy === 'publish' ? <Loader2 size={14} className={styles.spinner} /> : <Send size={14} />}
                                                onClick={() => void publishArtifact()}
                                                disabled={!publishDialogCanSubmit || isLifecycleBusy}
                                            >
                                                Опубликовать
                                            </Button>
                                        </div>
                                    </div>
                                )}

                                <div className={styles.artifactReaderBody}>
                                    <nav className={styles.artifactSectionRail} aria-label="Разделы предпросмотра артефакта">
                                        <div className={styles.artifactSectionRailTitle}>
                                            <span>Раздел артефакта</span>
                                            <strong>{TAB_LABELS[activeTab]}</strong>
                                        </div>
                                        <div className={styles.artifactSectionTabs} role="tablist" aria-label="Разделы предпросмотра артефакта">
                                            {(['artifact', 'checks', 'citations', 'timeline', 'history'] as ResultTab[]).map(tab => (
                                                <button
                                                    key={tab}
                                                    type="button"
                                                    role="tab"
                                                    aria-selected={activeTab === tab}
                                                    className={activeTab === tab ? styles.artifactSectionTabActive : styles.artifactSectionTab}
                                                    onClick={() => setActiveTab(tab)}
                                                >
                                                    {TAB_LABELS[tab]}
                                                </button>
                                            ))}
                                        </div>
                                    </nav>
                                    <section className={styles.artifactSectionBody}>

                                {activeTab === 'artifact' && (
                                    isEditingArtifact ? (
                                        <div className={styles.editorPane}>
                                            <label className={styles.fieldLabel}>
                                                Заголовок
                                                <input
                                                    className={styles.input}
                                                    value={draftTitle}
                                                    onChange={(event) => setDraftTitle(event.target.value)}
                                                />
                                            </label>
                                            <label className={styles.fieldLabel}>
                                Текст Markdown
                                                <textarea
                                                    className={styles.textarea}
                                                    value={draftMarkdown}
                                                    onChange={(event) => setDraftMarkdown(event.target.value)}
                                                    rows={10}
                                                />
                                            </label>
                                            <label className={styles.fieldLabel}>
                                Данные JSON
                                                <textarea
                                                    className={styles.codeTextarea}
                                                    value={draftPayloadText}
                                                    onChange={(event) => setDraftPayloadText(event.target.value)}
                                                    rows={12}
                                                />
                                            </label>
                                            {draftError && <div className={styles.errorBanner}>{draftError}</div>}
                                            <div className={styles.editorActions}>
                                                <Button
                                                    variant="secondary"
                                                    size="small"
                                                    onClick={cancelEditingArtifact}
                                                    disabled={isLifecycleBusy}
                                                >
                                                    Отмена
                                                </Button>
                                                <Button
                                                    variant="primary"
                                                    size="small"
                                                    icon={actionBusy === 'edit' ? <Loader2 size={14} className={styles.spinner} /> : <Save size={14} />}
                                                    onClick={() => void saveArtifactDraft()}
                                                    disabled={isLifecycleBusy}
                                                >
                                                    Сохранить черновик
                                                </Button>
                                            </div>
                                        </div>
                                    ) : (
                                        <div className={styles.markdownPane}>
                                            <ReactMarkdown remarkPlugins={[remarkGfm]}>
                                                {preview.artifact.renderedMarkdown ?? ''}
                                            </ReactMarkdown>
                                        </div>
                                    )
                                )}

                                {activeTab === 'checks' && (
                                    <div className={styles.checkList}>
                                        {selectedReviewReason && (
                                            <div className={styles.checkFilterNotice}>
                                                Фильтр: {selectedReviewReason.label}
                                            </div>
                                        )}
                                        {visibleValidationResults.length === 0 ? (
                                            <div className={styles.emptyState}>Нет проверок для выбранного фильтра.</div>
                                        ) : visibleValidationResults.map(renderValidationCheckRow)}
                                    </div>
                                )}

                                {activeTab === 'citations' && (
                                    <div className={styles.citationList}>
                                        {preview.citations.length === 0 ? (
                                            <div className={styles.emptyState}>Источники не приложены.</div>
                                        ) : preview.citations.map(citation => (
                                            <article className={styles.citationRow} key={citation.id}>
                                                <div className={styles.citationHeader}>
                                                    <strong>{citation.artifactFieldPath}</strong>
                                                    <span>{citation.sourceType}</span>
                                                    {citation.confidence !== undefined && citation.confidence !== null && (
                                                        <small>{scoreLabel(citation.confidence)}</small>
                                                    )}
                                                </div>
                                                <div className={styles.citationMeta}>
                                                    {citation.sourcePath || citation.sourceFragmentKey || 'Фрагмент источника'}
                                                </div>
                                                {citation.sourceSnippet && (
                                                    <p className={styles.citationSnippet}>{citation.sourceSnippet}</p>
                                                )}
                                                {citation.sourcePageId && (
                                                    <button
                                                        type="button"
                                                        className={styles.linkButton}
                                                        onClick={() => openKnowledgePage(citation.sourcePageId)}
                                                    >
                                                        <ExternalLink size={13} />
                                                        Открыть источник
                                                    </button>
                                                )}
                                            </article>
                                        ))}
                                    </div>
                                )}

                                {activeTab === 'timeline' && (
                                    <div className={styles.timeline}>
                                        {visibleRunEvents.length === 0 ? (
                                            <div className={styles.emptyState}>События запуска еще не получены.</div>
                                        ) : visibleRunEvents.map(event => <RunEventRow key={event.id} event={event} />)}
                                    </div>
                                )}

                                {activeTab === 'history' && (
                                    <div className={styles.historyPane}>
                                        {isRevisionLoading ? (
                                            <div className={styles.emptyState}>
                                                <Loader2 size={24} className={styles.spinner} />
                                                <span>Версии загружаются...</span>
                                            </div>
                                        ) : (
                                            <>
                                                {revisionDiff && (
                                                    <section className={styles.diffSummary}>
                                                        <div className={styles.diffTitle}>
                                                            <GitCompare size={15} />
                                                            <strong>Версии {revisionDiff.fromRevision} до {revisionDiff.toRevision}</strong>
                                                        </div>
                                                        <div className={styles.diffGrid}>
                                                            <span>Заголовок: {revisionDiff.titleChanged ? 'изменен' : 'без изменений'}</span>
                                                            <span>Текст Markdown: {revisionDiff.markdownChanged ? 'изменен' : 'без изменений'}</span>
                                                            <span>Данные JSON +{revisionDiff.payloadAddedKeys?.length ?? 0} / -{revisionDiff.payloadRemovedKeys?.length ?? 0} / Δ{revisionDiff.payloadChangedKeys?.length ?? 0}</span>
                                                        </div>
                                                    </section>
                                                )}
                                                {isPublishedDiffLoading && (
                                                    <section className={styles.diffSummary}>
                                                        <div className={styles.diffTitle}>
                                                            <Loader2 size={15} className={styles.spinner} />
                                                            <strong>Сравнение с опубликованной страницей загружается...</strong>
                                                        </div>
                                                    </section>
                                                )}
                                                {publishedPageDiff && (
                                                    <section className={styles.diffSummary}>
                                                        <div className={styles.diffTitle}>
                                                            <GitCompare size={15} />
                                                            <strong>Артефакт ↔ опубликованная страница</strong>
                                                        </div>
                                                        <div className={styles.diffGrid}>
                                                            <span>Заголовок: {publishedPageDiff.titleChanged ? 'изменен' : 'без изменений'}</span>
                                                            <span>Текст Markdown: {publishedPageDiff.markdownChanged ? 'изменен' : 'без изменений'}</span>
                                                            <span>Данные JSON +{publishedPageDiff.payloadAddedKeys?.length ?? 0} / -{publishedPageDiff.payloadRemovedKeys?.length ?? 0} / Δ{publishedPageDiff.payloadChangedKeys?.length ?? 0}</span>
                                                        </div>
                                                        <button
                                                            type="button"
                                                            className={styles.linkButton}
                                                            onClick={() => openKnowledgePage(publishedPageDiff.knowledgePageId)}
                                                        >
                                                            <ExternalLink size={13} />
                                                            Открыть опубликованную страницу
                                                        </button>
                                                    </section>
                                                )}
                                                <section className={styles.diffSummary}>
                                                    <div className={styles.diffTitle}>
                                                        <GitCompare size={15} />
                                                        <strong>Сравнение запусков</strong>
                                                    </div>
                                                    <div className={styles.inlineForm}>
                                                        <input
                                                            className={styles.input}
                                                            value={compareRunId}
                                                            onChange={(event) => setCompareRunId(event.target.value)}
                                                            placeholder="ID предыдущего запуска"
                                                        />
                                                        <Button
                                                            variant="secondary"
                                                            size="small"
                                                            icon={isRunComparisonLoading ? <Loader2 size={14} className={styles.spinner} /> : <GitCompare size={14} />}
                                                            onClick={() => void compareWithCurrentRun()}
                                                            disabled={isRunComparisonLoading || !compareRunId.trim()}
                                                        >
                                                            Сравнить
                                                        </Button>
                                                    </div>
                                                    {runComparison && (
                                                        <div className={styles.diffGrid}>
                                                            <span>Заголовок: {runComparison.titleChanged ? 'изменен' : 'без изменений'}</span>
                                                            <span>Markdown: {runComparison.markdownChanged ? 'изменен' : 'без изменений'}</span>
                                                            <span>Проверки Δ{runComparison.validationChangedKeys?.length ?? 0}</span>
                                                            <span>Новые проблемы: {runComparison.newValidationIssueKeys?.length ?? 0}</span>
                                                            <span>Исправлено: {runComparison.resolvedValidationIssueKeys?.length ?? 0}</span>
                                                            <span>Навыки Δ{runComparison.skillSnapshotChangedKeys?.length ?? 0}</span>
                                                        </div>
                                                    )}
                                                </section>
                                                <div className={styles.revisionList}>
                                                    {revisions.length === 0 ? (
                                                        <div className={styles.emptyState}>Версий пока нет.</div>
                                                    ) : revisions.map(revision => (
                                                        <article className={styles.revisionRow} key={revision.id}>
                                                            <div className={styles.revisionHeader}>
                                                                <strong>Версия {revision.revisionNumber}</strong>
                                                                <span>{revision.changeType}</span>
                                                            </div>
                                                            <p>{revision.title}</p>
                                                            {revision.createdAt && <small>{new Date(revision.createdAt).toLocaleString()}</small>}
                                                            {revision.runId && revision.runId !== preview.run.id && (
                                                                <button
                                                                    type="button"
                                                                    className={styles.linkButton}
                                                                    onClick={() => void compareWithCurrentRun(revision.runId)}
                                                                    disabled={isRunComparisonLoading}
                                                                >
                                                                    <GitCompare size={13} />
                                                                    Сравнить с этим запуском
                                                                </button>
                                                            )}
                                                        </article>
                                                    ))}
                                                </div>
                                            </>
                                        )}
                                    </div>
                                )}
                                    </section>
                                </div>
                            </div>
                        )
                        )}
                    </main>
                </div>
            </div>
        </div>
    );

    return createPortal(body, document.body);
};

export default KnowledgeArtifactAgentPanel;
