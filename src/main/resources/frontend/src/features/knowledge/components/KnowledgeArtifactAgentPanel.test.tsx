import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { KnowledgeArtifactAgentPanel } from './KnowledgeArtifactAgentPanel';
import * as knowledgeApi from '../api/knowledgeApi';

vi.mock('react-hot-toast', () => ({
    default: {
        success: vi.fn(),
        error: vi.fn(),
    },
}));

vi.mock('../api/knowledgeApi', () => ({
    getArtifactAgentTemplates: vi.fn(),
    getArtifactAgentSkills: vi.fn(),
    getArtifactAgentValidators: vi.fn(),
    getArtifactAgentWorkerSettings: vi.fn(),
    getKnowledgeDecompositionProfiles: vi.fn(),
    previewArtifactAgentRun: vi.fn(),
    enqueueArtifactAgentRun: vi.fn(),
    startArtifactDecompositionBatch: vi.fn(),
    getArtifactDecompositionBatches: vi.fn(),
    getArtifactDecompositionBatch: vi.fn(),
    getArtifactDecompositionBatchQualityReport: vi.fn(),
    cancelArtifactDecompositionBatch: vi.fn(),
    resumeArtifactDecompositionBatch: vi.fn(),
    retryFailedArtifactDecompositionBatch: vi.fn(),
    getArtifactAgentRun: vi.fn(),
    getArtifactAgentRunEvents: vi.fn(),
    getArtifactAgentRunPreview: vi.fn(),
    compareArtifactAgentRuns: vi.fn(),
    approveArtifactAgentRun: vi.fn(),
    requestArtifactAgentRunChanges: vi.fn(),
    rejectArtifactAgentRun: vi.fn(),
    publishArtifactAgentRun: vi.fn(),
    updateArtifactAgentDraft: vi.fn(),
    getArtifactAgentRevisions: vi.fn(),
    getArtifactAgentRevisionDiff: vi.fn(),
    getArtifactAgentPublishedPageDiff: vi.fn(),
    validateArtifactAgentRun: vi.fn(),
    retryArtifactAgentRun: vi.fn(),
    resumeArtifactAgentRun: vi.fn(),
    cancelArtifactAgentRunState: vi.fn(),
    cancelArtifactAgentRun: vi.fn(),
    getKnowledgePageTree: vi.fn(),
    createKnowledgePageTreeNode: vi.fn(),
}));

const templates = [
    {
        id: 'template-1',
        key: 'table-description-page',
        name: 'Страница описания таблицы',
        artifactType: 'TABLE_DESCRIPTION_PAGE',
        enabled: true,
    },
];

const skills = [
    {
        id: 'skill-1',
        key: 'table-structure-extractor',
        name: 'Извлечение структуры таблицы',
        skillType: 'EXTRACTION',
        status: 'STABLE',
    },
    {
        id: 'skill-2',
        key: 'formatting-corporate-md',
        name: 'Корпоративное Markdown-форматирование',
        skillType: 'FORMATTING',
        status: 'STABLE',
    },
];

const validators = [
    {
        id: 'validator-1',
        key: 'required-fields-validator',
        name: 'Проверка обязательных полей',
        validatorType: 'SCHEMA',
        severity: 'HIGH',
        blocking: true,
        status: 'STABLE',
    },
];

const decompositionProfiles = [
    {
        id: 'profile-1',
        name: 'Базовый профиль',
        status: 'ACTIVE',
        publishedVersionId: 'profile-version-1',
        publishedVersion: {
            id: 'profile-version-1',
            profileId: 'profile-1',
            version: 1,
            status: 'ACTIVE',
            config: {
                granularity: 'HYBRID',
            },
        },
    },
    {
        id: 'profile-2',
        name: 'OpenAI профиль',
        status: 'ACTIVE',
        publishedVersionId: 'profile-version-2',
        publishedVersion: {
            id: 'profile-version-2',
            profileId: 'profile-2',
            version: 3,
            status: 'ACTIVE',
            config: {
                provider: 'openai',
            },
        },
    },
];

const previewResponse = {
    run: {
        id: 'run-1',
        templateId: 'template-1',
        artifactType: 'TABLE_DESCRIPTION_PAGE',
        status: 'PREVIEW_READY',
        qualityStatus: 'PASS',
        qualityScore: 0.91,
    },
    artifact: {
        id: 'artifact-1',
        runId: 'run-1',
        templateId: 'template-1',
        artifactType: 'TABLE_DESCRIPTION_PAGE',
        title: 'Описание таблицы: payments',
        status: 'DRAFT',
        payload: {
            tableName: 'payments',
            businessPurpose: 'Хранит платежи.',
            columns: [],
            openQuestions: [],
            sourceCitationIds: [],
        },
        renderedMarkdown: '# Описание таблицы: payments\n\n## Назначение\n\nХранит платежи.\n',
    },
    validationResults: [
        {
            id: 'validation-1',
            runId: 'run-1',
            artifactId: 'artifact-1',
            validatorKey: 'required-fields-validator',
            status: 'PASS',
            severity: 'HIGH',
            blocking: true,
            message: 'Обязательные поля заполнены.',
        },
    ],
    citations: [
        {
            id: 'citation-1',
            artifactId: 'artifact-1',
            artifactFieldPath: 'columns[0].description',
            sourceType: 'FRAGMENT',
            sourcePageId: 'source-page-1',
            sourceFragmentKey: 'fragment-1',
            sourcePath: 'Платежи / Таблица',
            sourceSnippet: 'payment_id идентифицирует платеж',
            confidence: 0.72,
        },
    ],
    events: [
        {
            id: 'event-1',
            runId: 'run-1',
            stage: 'RUN_CREATED',
            status: 'COMPLETED',
            message: 'Запуск предпросмотра артефакта создан.',
        },
    ],
};

const approvedPreviewResponse = {
    ...previewResponse,
    run: {
        ...previewResponse.run,
        status: 'APPROVED',
    },
    artifact: {
        ...previewResponse.artifact,
        status: 'APPROVED',
    },
};

const publishedPreviewResponse = {
    ...approvedPreviewResponse,
    run: {
        ...approvedPreviewResponse.run,
        status: 'PUBLISHED',
    },
    artifact: {
        ...approvedPreviewResponse.artifact,
        status: 'PUBLISHED',
        targetKnowledgePageId: 'target-page-1',
    },
};

const revisions = [
    {
        id: 'revision-2',
        artifactId: 'artifact-1',
        runId: 'run-1',
        revisionNumber: 2,
        changeType: 'MANUAL_EDIT',
        title: 'Описание таблицы: payments v2',
        payload: { tableName: 'payments' },
    },
    {
        id: 'revision-1',
        artifactId: 'artifact-1',
        runId: 'run-1',
        revisionNumber: 1,
        changeType: 'GENERATED',
        title: 'Описание таблицы: payments',
        payload: { tableName: 'payments' },
    },
];

const revisionDiff = {
    artifactId: 'artifact-1',
    fromRevision: 1,
    toRevision: 2,
    titleChanged: true,
    markdownChanged: true,
    payloadAddedKeys: [],
    payloadRemovedKeys: [],
    payloadChangedKeys: ['businessPurpose'],
};

const publishedPageDiff = {
    artifactId: 'artifact-1',
    knowledgePageId: 'target-page-1',
    titleChanged: false,
    markdownChanged: true,
    payloadChanged: true,
    payloadAddedKeys: [],
    payloadRemovedKeys: [],
    payloadChangedKeys: ['businessPurpose'],
    summary: {
        comparisonMode: 'ARTIFACT_TO_PUBLISHED_PAGE',
        changeCount: 2,
    },
};

const runComparison = {
    fromRunId: 'run-old',
    toRunId: 'run-1',
    fromArtifactId: 'artifact-old',
    toArtifactId: 'artifact-1',
    titleChanged: true,
    markdownChanged: false,
    payloadAddedKeys: [],
    payloadRemovedKeys: [],
    payloadChangedKeys: ['businessPurpose'],
    validationChangedKeys: ['citation-coverage-validator'],
    newValidationIssueKeys: ['format-contract-validator:WARN'],
    resolvedValidationIssueKeys: [],
    skillSnapshotChangedKeys: ['table-description-writer'],
    validatorSnapshotChangedKeys: [],
};

const tree = [
    {
        id: 'node-root',
        spaceId: 'space-1',
        itemType: 'FOLDER',
        itemId: null,
        title: 'Область платежей',
        sortOrder: 10,
        children: [
            {
                id: 'node-target',
                spaceId: 'space-1',
                parentId: 'node-root',
                itemType: 'PAGE',
                itemId: 'target-page-1',
                title: 'Существующая страница платежей',
                sortOrder: 10,
                children: [],
            },
            {
                id: 'node-archive',
                spaceId: 'space-1',
                parentId: 'node-root',
                itemType: 'FOLDER',
                itemId: null,
                title: 'Архив публикаций',
                sortOrder: 20,
                children: [],
            },
        ],
    },
];

const renderPanel = () => render(
    <KnowledgeArtifactAgentPanel
        pageId="page-1"
        isOpen
        onClose={vi.fn()}
    />
);

const mockQueuedPreview = (response: any = previewResponse) => {
    vi.mocked(knowledgeApi.enqueueArtifactAgentRun).mockResolvedValue({
        ...response.run,
        status: 'QUEUED',
        qualityStatus: null,
        qualityScore: null,
    });
    vi.mocked(knowledgeApi.getArtifactAgentRun).mockResolvedValue(response.run);
    vi.mocked(knowledgeApi.getArtifactAgentRunEvents).mockResolvedValue(response.events);
    vi.mocked(knowledgeApi.getArtifactAgentRunPreview).mockResolvedValue(response);
};

describe('KnowledgeArtifactAgentPanel', () => {
    beforeEach(() => {
        vi.mocked(knowledgeApi.getArtifactAgentTemplates).mockResolvedValue(templates);
        vi.mocked(knowledgeApi.getArtifactAgentSkills).mockResolvedValue(skills);
        vi.mocked(knowledgeApi.getArtifactAgentValidators).mockResolvedValue(validators);
        vi.mocked(knowledgeApi.getArtifactAgentWorkerSettings).mockResolvedValue({
            enabled: true,
            legacyBatchSize: 2,
            configuredStageDispatchSize: 2,
            effectiveStageDispatchSize: 2,
            configuredRunFetchSize: 3,
            effectiveRunFetchSize: 3,
            configuredRunConcurrency: 2,
            effectiveRunConcurrency: 2,
            dispatchInProgress: false,
            pollDelayMs: 5000,
            staleRecoveryEnabled: true,
            staleRecoveryTimeoutMs: 600000,
            staleRecoveryTimeoutSeconds: 600,
            staleRecoveryDelayMs: 60000,
            staleRecoveryBatchSize: 10,
            recoveryInProgress: false,
        });
        vi.mocked(knowledgeApi.getKnowledgeDecompositionProfiles).mockResolvedValue(decompositionProfiles);
        vi.mocked(knowledgeApi.getArtifactDecompositionBatches).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getArtifactDecompositionBatchQualityReport).mockResolvedValue({
            batchId: 'batch-empty',
            sourcePageId: 'page-1',
            status: 'COMPLETED',
            stage: 'FINALIZE',
            totalRuns: 0,
            previewReadyRuns: 0,
            needsReviewRuns: 0,
            failedRuns: 0,
            averageQualityScore: 0,
            statusCounts: [],
            topValidators: [],
            topTemplates: [],
            reviewReasons: [],
            runReasons: [],
            recoveryIssues: [],
            sourcePrepWarnings: [],
            comparison: null,
            markdown: '',
        });
        vi.mocked(knowledgeApi.getArtifactAgentRunEvents).mockResolvedValue([]);
        vi.mocked(knowledgeApi.cancelArtifactAgentRunState).mockResolvedValue({
            ...previewResponse.run,
            status: 'CANCELLED',
        });
        vi.mocked(knowledgeApi.getArtifactAgentRevisions).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getArtifactAgentRevisionDiff).mockResolvedValue(revisionDiff);
        vi.mocked(knowledgeApi.getArtifactAgentPublishedPageDiff).mockResolvedValue(publishedPageDiff);
        vi.mocked(knowledgeApi.getKnowledgePageTree).mockResolvedValue(tree);
        vi.mocked(knowledgeApi.createKnowledgePageTreeNode).mockResolvedValue(tree[0]);
    });

    afterEach(() => {
        cleanup();
        vi.clearAllMocks();
    });

    it('запускает предпросмотр и показывает ссылки на источники', async () => {
        const user = userEvent.setup();
        mockQueuedPreview(previewResponse);

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        await user.click(screen.getByRole('button', { name: 'Запустить предпросмотр' }));

        await waitFor(() => {
            expect(knowledgeApi.enqueueArtifactAgentRun).toHaveBeenCalledWith('template-1', {
                sourcePageIds: ['page-1'],
                sourceMode: 'PAGE',
                options: {
                    skillKeys: ['table-structure-extractor', 'formatting-corporate-md'],
                    validatorKeys: ['required-fields-validator'],
                    forceDecomposition: false,
                },
            });
        });

        await user.click(screen.getByRole('tab', { name: 'Источники' }));

        expect(screen.getByText('columns[0].description')).toBeTruthy();
        expect(screen.getByText('Платежи / Таблица')).toBeTruthy();
        expect(screen.getByText('payment_id идентифицирует платеж')).toBeTruthy();
        expect(screen.getByRole('button', { name: 'Открыть источник' })).toBeTruthy();
    });

    it('скрывает декомпозицию и передает только связку standalone-шаблона', async () => {
        const user = userEvent.setup();
        mockQueuedPreview(previewResponse);
        vi.mocked(knowledgeApi.getArtifactAgentTemplates).mockResolvedValue([{
            ...templates[0],
            inputPolicy: {
                skipDecomposition: true,
                useDecomposition: false,
            },
            skillKeys: ['table-structure-extractor'],
            validatorKeys: ['required-fields-validator'],
        }]);

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        expect(screen.queryByRole('checkbox', { name: 'Пересобрать декомпозицию источника' })).toBeNull();
        expect(screen.queryByLabelText('Профиль декомпозиции')).toBeNull();
        await user.click(screen.getByRole('button', { name: 'Запустить предпросмотр' }));

        await waitFor(() => {
            expect(knowledgeApi.enqueueArtifactAgentRun).toHaveBeenCalled();
        });
        const request = vi.mocked(knowledgeApi.enqueueArtifactAgentRun).mock.calls[0][1];
        expect(request).toEqual({
            sourcePageIds: ['page-1'],
            sourceMode: 'PAGE',
            options: {
                skillKeys: ['table-structure-extractor'],
                validatorKeys: ['required-fields-validator'],
                skipDecomposition: true,
                useDecomposition: false,
            },
        });
    });

    it('ставит в очередь полный набор артефактной декомпозиции без ручной подмены навыков и проверок', async () => {
        const user = userEvent.setup();
        const batchTemplates = [
            {
                ...templates[0],
                inputPolicy: {
                    skipDecomposition: true,
                    useDecomposition: false,
                },
            },
            {
                id: 'template-2',
                key: 'requirements-page',
                name: 'Требования',
                artifactType: 'REQUIREMENTS_PAGE',
                enabled: true,
                inputPolicy: {
                    skipDecomposition: true,
                    useDecomposition: false,
                },
            },
        ];
        vi.mocked(knowledgeApi.getArtifactAgentTemplates).mockResolvedValue(batchTemplates);
        vi.mocked(knowledgeApi.startArtifactDecompositionBatch).mockResolvedValue({
            id: 'batch-1',
            sourcePageId: 'page-1',
            status: 'RUNNING',
            totalRuns: 2,
            queuedRuns: 2,
            runningRuns: 0,
            previewReadyRuns: 0,
            needsReviewRuns: 0,
            failedRuns: 0,
            cancelledRuns: 0,
            runIds: ['run-template-1', 'run-template-2'],
            items: [
                {
                    id: 'batch-item-1',
                    batchId: 'batch-1',
                    templateId: 'template-1',
                    templateKey: 'table-description-page',
                    templateName: 'Страница описания таблицы',
                    artifactType: 'TABLE_DESCRIPTION_PAGE',
                    ordinal: 0,
                    runId: 'run-template-1',
                    status: 'QUEUED',
                    errorMessage: null,
                },
                {
                    id: 'batch-item-2',
                    batchId: 'batch-1',
                    templateId: 'template-2',
                    templateKey: 'requirements-page',
                    templateName: 'Требования',
                    artifactType: 'REQUIREMENTS_PAGE',
                    ordinal: 1,
                    runId: 'run-template-2',
                    status: 'QUEUED',
                    errorMessage: null,
                },
            ],
            runs: [
                {
                    id: 'run-template-1',
                    templateId: 'template-1',
                    artifactType: 'TABLE_DESCRIPTION_PAGE',
                    status: 'QUEUED',
                    qualityStatus: null,
                    qualityScore: null,
                },
                {
                    id: 'run-template-2',
                    templateId: 'template-2',
                    artifactType: 'REQUIREMENTS_PAGE',
                    status: 'QUEUED',
                    qualityStatus: null,
                    qualityScore: null,
                },
            ],
        });
        vi.mocked(knowledgeApi.getArtifactDecompositionBatch).mockResolvedValue({
            id: 'batch-1',
            sourcePageId: 'page-1',
            status: 'COMPLETED',
            totalRuns: 2,
            queuedRuns: 0,
            runningRuns: 0,
            previewReadyRuns: 2,
            needsReviewRuns: 0,
            failedRuns: 0,
            cancelledRuns: 0,
            runIds: ['run-template-1', 'run-template-2'],
            items: [
                {
                    id: 'batch-item-1',
                    batchId: 'batch-1',
                    templateId: 'template-1',
                    templateKey: 'table-description-page',
                    templateName: 'Страница описания таблицы',
                    artifactType: 'TABLE_DESCRIPTION_PAGE',
                    ordinal: 0,
                    runId: 'run-template-1',
                    status: 'PREVIEW_READY',
                    errorMessage: null,
                },
                {
                    id: 'batch-item-2',
                    batchId: 'batch-1',
                    templateId: 'template-2',
                    templateKey: 'requirements-page',
                    templateName: 'Требования',
                    artifactType: 'REQUIREMENTS_PAGE',
                    ordinal: 1,
                    runId: 'run-template-2',
                    status: 'PREVIEW_READY',
                    errorMessage: null,
                },
            ],
            runs: [
                {
                    id: 'run-template-1',
                    templateId: 'template-1',
                    artifactType: 'TABLE_DESCRIPTION_PAGE',
                    status: 'PREVIEW_READY',
                    qualityStatus: 'PASS',
                    qualityScore: 0.9,
                },
                {
                    id: 'run-template-2',
                    templateId: 'template-2',
                    artifactType: 'REQUIREMENTS_PAGE',
                    status: 'PREVIEW_READY',
                    qualityStatus: 'PASS',
                    qualityScore: 0.9,
                },
            ],
        });

        renderPanel();

        await screen.findByText('Требования');
        await user.click(screen.getByRole('button', { name: 'Запустить весь набор' }));

        await waitFor(() => {
            expect(knowledgeApi.startArtifactDecompositionBatch).toHaveBeenCalledTimes(1);
        });
        expect(knowledgeApi.enqueueArtifactAgentRun).not.toHaveBeenCalled();
        expect(knowledgeApi.startArtifactDecompositionBatch).toHaveBeenCalledWith(expect.objectContaining({
            sourcePageId: 'page-1',
            templateIds: ['template-1', 'template-2'],
            options: expect.objectContaining({
                batchLaunchId: expect.any(String),
            }),
        }));
        await waitFor(() => {
            expect(knowledgeApi.getArtifactDecompositionBatch).toHaveBeenCalledWith('batch-1');
        });
        expect(knowledgeApi.getArtifactAgentRun).not.toHaveBeenCalled();
        await waitFor(() => {
            expect(screen.getByText('2/2 готово')).toBeTruthy();
        });
    });

    it('фильтрует строки batch по причине ревью из quality report', async () => {
        const user = userEvent.setup();
        const batchTemplates = [
            templates[0],
            {
                id: 'template-2',
                key: 'requirements-page',
                name: 'Требования',
                artifactType: 'REQUIREMENTS_PAGE',
                enabled: true,
            },
        ];
        const batch = {
            id: 'batch-filter',
            sourcePageId: 'page-1',
            status: 'COMPLETED',
            stage: 'FINALIZE',
            totalRuns: 2,
            queuedRuns: 0,
            runningRuns: 0,
            previewReadyRuns: 1,
            needsReviewRuns: 1,
            failedRuns: 0,
            cancelledRuns: 0,
            completedRuns: 2,
            progressPercent: 100,
            runIds: ['run-review', 'run-ready'],
            items: [
                {
                    id: 'batch-item-1',
                    batchId: 'batch-filter',
                    templateId: 'template-1',
                    templateKey: 'table-description-page',
                    templateName: 'Страница описания таблицы',
                    artifactType: 'TABLE_DESCRIPTION_PAGE',
                    ordinal: 0,
                    runId: 'run-review',
                    status: 'NEEDS_REVIEW',
                    errorMessage: null,
                },
                {
                    id: 'batch-item-2',
                    batchId: 'batch-filter',
                    templateId: 'template-2',
                    templateKey: 'requirements-page',
                    templateName: 'Требования',
                    artifactType: 'REQUIREMENTS_PAGE',
                    ordinal: 1,
                    runId: 'run-ready',
                    status: 'PREVIEW_READY',
                    errorMessage: null,
                },
            ],
            runs: [
                {
                    id: 'run-review',
                    templateId: 'template-1',
                    artifactType: 'TABLE_DESCRIPTION_PAGE',
                    status: 'NEEDS_REVIEW',
                    qualityStatus: 'REQUIRES_REVIEW',
                    qualityScore: 0.62,
                },
                {
                    id: 'run-ready',
                    templateId: 'template-2',
                    artifactType: 'REQUIREMENTS_PAGE',
                    status: 'PREVIEW_READY',
                    qualityStatus: 'PASS',
                    qualityScore: 0.94,
                },
            ],
        };
        vi.mocked(knowledgeApi.getArtifactAgentTemplates).mockResolvedValue(batchTemplates);
        vi.mocked(knowledgeApi.getArtifactDecompositionBatches).mockResolvedValue([batch]);
        vi.mocked(knowledgeApi.getArtifactDecompositionBatchQualityReport).mockResolvedValue({
            batchId: 'batch-filter',
            sourcePageId: 'page-1',
            status: 'COMPLETED',
            stage: 'FINALIZE',
            totalRuns: 2,
            previewReadyRuns: 1,
            needsReviewRuns: 1,
            failedRuns: 0,
            averageQualityScore: 0.75,
            statusCounts: [],
            topValidators: [],
            topTemplates: [],
            reviewReasons: [
                {
                    reasonKey: 'missing_required_fields',
                    label: 'Не заполнены обязательные поля',
                    severity: 'HIGH',
                    count: 1,
                    validatorKeys: ['required-fields-validator'],
                },
            ],
            runReasons: [
                {
                    runId: 'run-review',
                    templateKey: 'table-description-page',
                    artifactType: 'TABLE_DESCRIPTION_PAGE',
                    reasonKeys: ['missing_required_fields'],
                },
            ],
            recoveryIssues: [],
            sourcePrepWarnings: [],
            comparison: null,
            markdown: '',
        });

        renderPanel();

        await screen.findByText('2/2 готово');
        expect(screen.getAllByText('Страница описания таблицы').length).toBeGreaterThan(0);
        expect(screen.getAllByText('Требования').length).toBeGreaterThan(0);
        const reasonButtons = await screen.findAllByRole('button', { name: /Не заполнены обязательные поля/ });
        await user.click(reasonButtons[0]);

        expect(screen.getAllByText('Страница описания таблицы').length).toBeGreaterThan(0);
        expect(screen.queryByText('REQUIREMENTS_PAGE')).toBeNull();
    });

    it('resumes failed batch rows from the history panel', async () => {
        const user = userEvent.setup();
        const failedBatch = {
            id: 'batch-failed',
            sourcePageId: 'page-1',
            status: 'COMPLETED_WITH_ERRORS',
            stage: 'FINALIZE',
            totalRuns: 1,
            queuedRuns: 0,
            runningRuns: 0,
            previewReadyRuns: 0,
            needsReviewRuns: 0,
            failedRuns: 1,
            cancelledRuns: 0,
            runIds: ['run-failed'],
            items: [
                {
                    id: 'batch-item-1',
                    batchId: 'batch-failed',
                    templateId: 'template-1',
                    templateKey: 'table-description-page',
                    templateName: 'Страница описания таблицы',
                    artifactType: 'TABLE_DESCRIPTION_PAGE',
                    ordinal: 0,
                    runId: 'run-failed',
                    status: 'FAILED',
                    errorMessage: 'identity error',
                },
            ],
            runs: [],
        };
        const resumedBatch = {
            ...failedBatch,
            status: 'COMPLETED',
            failedRuns: 0,
            previewReadyRuns: 1,
            items: [
                {
                    ...failedBatch.items[0],
                    runId: 'run-resumed',
                    status: 'PREVIEW_READY',
                    errorMessage: null,
                },
            ],
            runs: [
                {
                    id: 'run-resumed',
                    templateId: 'template-1',
                    artifactType: 'TABLE_DESCRIPTION_PAGE',
                    status: 'PREVIEW_READY',
                    qualityStatus: 'PASS',
                    qualityScore: 1,
                },
            ],
        };
        vi.mocked(knowledgeApi.getArtifactDecompositionBatches).mockResolvedValue([failedBatch]);
        vi.mocked(knowledgeApi.resumeArtifactDecompositionBatch).mockResolvedValue(resumedBatch);

        renderPanel();

        await screen.findByText('identity error');
        await user.click(screen.getByRole('button', { name: 'Продолжить ошибочные и отмененные строки' }));

        await waitFor(() => {
            expect(knowledgeApi.resumeArtifactDecompositionBatch).toHaveBeenCalledWith('batch-failed');
        });
        await waitFor(() => {
            expect(screen.getByText('1/1 готово')).toBeTruthy();
        });
        expect(screen.getByText('run-resumed')).toBeTruthy();
    });

    it('передает выбранный профиль декомпозиции для принудительной декомпозиции источника', async () => {
        const user = userEvent.setup();
        mockQueuedPreview(previewResponse);

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        await user.click(screen.getByRole('checkbox', { name: 'Пересобрать декомпозицию источника' }));
        await user.selectOptions(screen.getByLabelText('Профиль декомпозиции'), 'profile-2');
        await user.click(screen.getByRole('button', { name: 'Запустить предпросмотр' }));

        await waitFor(() => {
            expect(knowledgeApi.enqueueArtifactAgentRun).toHaveBeenCalledWith('template-1', {
                sourcePageIds: ['page-1'],
                sourceMode: 'PAGE',
                options: {
                    skillKeys: ['table-structure-extractor', 'formatting-corporate-md'],
                    validatorKeys: ['required-fields-validator'],
                    forceDecomposition: true,
                    decompositionProfileId: 'profile-2',
                },
            });
        });
    });

    it('ставит предпросмотр в очередь и загружает готовый фоновый запуск', async () => {
        const user = userEvent.setup();
        const queuedRun = {
            ...previewResponse.run,
            id: 'run-queued',
            status: 'QUEUED',
            qualityStatus: null,
            qualityScore: null,
        };
        const readyPreview = {
            ...previewResponse,
            run: {
                ...previewResponse.run,
                id: 'run-queued',
            },
        };
        vi.mocked(knowledgeApi.enqueueArtifactAgentRun).mockResolvedValue(queuedRun);
        vi.mocked(knowledgeApi.getArtifactAgentRun).mockResolvedValue(readyPreview.run);
        vi.mocked(knowledgeApi.getArtifactAgentRunPreview).mockResolvedValue(readyPreview);

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        await user.click(screen.getByRole('button', { name: 'Поставить в очередь' }));

        await waitFor(() => {
            expect(knowledgeApi.enqueueArtifactAgentRun).toHaveBeenCalledWith('template-1', {
                sourcePageIds: ['page-1'],
                sourceMode: 'PAGE',
                options: {
                    skillKeys: ['table-structure-extractor', 'formatting-corporate-md'],
                    validatorKeys: ['required-fields-validator'],
                    forceDecomposition: false,
                },
            });
            expect(knowledgeApi.getArtifactAgentRun).toHaveBeenCalledWith('run-queued');
            expect(knowledgeApi.getArtifactAgentRunPreview).toHaveBeenCalledWith('run-queued');
        });
        expect(await screen.findByText('91%')).toBeTruthy();
        expect((screen.getByLabelText('ID фонового запуска') as HTMLInputElement).value).toBe('run-queued');
    });

    it('публикует согласованный артефакт с выбранным идентификатором целевой страницы', async () => {
        const user = userEvent.setup();
        mockQueuedPreview(approvedPreviewResponse);
        vi.mocked(knowledgeApi.publishArtifactAgentRun).mockResolvedValue(publishedPreviewResponse);
        vi.mocked(knowledgeApi.getArtifactAgentRevisions).mockResolvedValue(revisions);

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        await user.click(screen.getByRole('button', { name: 'Запустить предпросмотр' }));
        await screen.findByText('91%');

        const publishButtons = screen.getAllByRole('button', { name: 'Опубликовать' });
        await user.click(publishButtons[publishButtons.length - 1]);
        await user.clear(screen.getByLabelText('Заголовок'));
        await user.type(screen.getByLabelText('Заголовок'), 'Опубликованная таблица платежей');
        await user.selectOptions(screen.getByLabelText('Куда публиковать'), 'existing');
        await waitFor(() => {
            expect(knowledgeApi.getKnowledgePageTree).toHaveBeenCalledTimes(1);
            expect(screen.getByLabelText('Целевая страница').querySelector('option[value="target-page-1"]')).toBeTruthy();
        });
        await user.type(screen.getByLabelText('Поиск целевой страницы'), 'существующая');
        await user.selectOptions(screen.getByLabelText('Целевая страница'), 'target-page-1');
        expect(screen.getByText('Выбрано: Область платежей / Существующая страница платежей · Страница')).toBeTruthy();
        const dialogPublishButtons = screen.getAllByRole('button', { name: 'Опубликовать' });
        await user.click(dialogPublishButtons[dialogPublishButtons.length - 1]);

        await waitFor(() => {
            expect(knowledgeApi.publishArtifactAgentRun).toHaveBeenCalledWith('run-1', {
                title: 'Опубликованная таблица платежей',
                approveIfNeeded: false,
                targetKnowledgePageId: 'target-page-1',
                metadata: {
                    source: 'artifact-agent-panel',
                    targetMode: 'existing',
                    targetPagePath: 'Область платежей / Существующая страница платежей',
                },
            });
        });

        await waitFor(() => {
            expect(knowledgeApi.getArtifactAgentPublishedPageDiff).toHaveBeenCalledWith('artifact-1');
        });
        await user.click(screen.getByRole('tab', { name: 'Версии' }));
        expect(await screen.findByText('Артефакт ↔ опубликованная страница')).toBeTruthy();
        expect(screen.getByText('Открыть опубликованную страницу')).toBeTruthy();
    });

    it('покрывает поток предпросмотр-рассмотрение-публикация из черновика артефакта', async () => {
        const user = userEvent.setup();
        mockQueuedPreview(previewResponse);
        vi.mocked(knowledgeApi.approveArtifactAgentRun).mockResolvedValue(approvedPreviewResponse);
        vi.mocked(knowledgeApi.publishArtifactAgentRun).mockResolvedValue(publishedPreviewResponse);

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        await user.click(screen.getByRole('button', { name: 'Запустить предпросмотр' }));
        await screen.findByText('91%');
        await user.click(screen.getByRole('button', { name: 'Согласовать' }));

        await waitFor(() => {
            expect(knowledgeApi.approveArtifactAgentRun).toHaveBeenCalledWith('run-1', {
                comment: "Действие 'approve' из панели артефактного агента.",
            });
        });

        const publishButtons = screen.getAllByRole('button', { name: 'Опубликовать' });
        await user.click(publishButtons[publishButtons.length - 1]);
        const dialogPublishButtons = screen.getAllByRole('button', { name: 'Опубликовать' });
        await user.click(dialogPublishButtons[dialogPublishButtons.length - 1]);

        await waitFor(() => {
            expect(knowledgeApi.publishArtifactAgentRun).toHaveBeenCalledWith('run-1', {
                title: 'Описание таблицы: payments',
                approveIfNeeded: false,
                targetKnowledgePageId: null,
                metadata: {
                    source: 'artifact-agent-panel',
                    targetMode: 'new',
                },
            });
        });
    });

    it('не открывает публикацию при блокирующей ошибке качества', async () => {
        const user = userEvent.setup();
        const failedPreviewResponse = {
            ...previewResponse,
            run: {
                ...previewResponse.run,
                status: 'NEEDS_REVIEW',
                qualityStatus: 'FAIL',
                qualityScore: 0.42,
            },
            validationResults: [
                {
                    id: 'validation-blocking',
                    runId: 'run-1',
                    artifactId: 'artifact-1',
                    validatorKey: 'citation-coverage-validator',
                    status: 'FAIL',
                    severity: 'HIGH',
                    blocking: true,
                    fieldPath: 'columns[0].description',
                    message: 'Описание колонки не подтверждено ссылкой на источник.',
                    suggestedFix: 'Добавить ссылку на источник или перенести утверждение в открытые вопросы.',
                },
            ],
        };
        mockQueuedPreview(failedPreviewResponse);

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        await user.click(screen.getByRole('button', { name: 'Запустить предпросмотр' }));
        await screen.findByText('42%');

        const publishButton = screen.getByRole('button', { name: 'Опубликовать' }) as HTMLButtonElement;
        expect(publishButton.disabled).toBe(true);

        await user.click(screen.getByRole('tab', { name: 'Проверки' }));
        expect(screen.getAllByText('columns[0].description').length).toBeGreaterThan(0);
        expect(screen.getByText('Добавить ссылку на источник или перенести утверждение в открытые вопросы.')).toBeTruthy();
        expect(knowledgeApi.publishArtifactAgentRun).not.toHaveBeenCalled();
    });

    it('разделяет причины ревью и publish-only проверки', async () => {
        const user = userEvent.setup();
        const diagnosticPreviewResponse = {
            ...previewResponse,
            run: {
                ...previewResponse.run,
                qualityStatus: 'PASS_WITH_WARNINGS',
                qualityScore: 0.88,
            },
            validationResults: [
                {
                    id: 'validation-required',
                    runId: 'run-1',
                    artifactId: 'artifact-1',
                    validatorKey: 'required-fields-validator',
                    status: 'WARN',
                    severity: 'HIGH',
                    blocking: false,
                    fieldPath: 'columns[0].description',
                    message: 'Не заполнено описание колонки.',
                    suggestedFix: 'Заполнить описание из источника.',
                    evidence: {
                        missingFields: ['columns[0].description'],
                    },
                    metadata: {
                        validationMode: 'DRAFT_PREVIEW',
                        publishOnly: false,
                    },
                },
                {
                    id: 'validation-publish',
                    runId: 'run-1',
                    artifactId: 'artifact-1',
                    validatorKey: 'publish-policy-validator',
                    status: 'FAIL',
                    severity: 'CRITICAL',
                    blocking: true,
                    fieldPath: 'artifact.status',
                    message: 'Публикация требует согласования.',
                    metadata: {
                        validationMode: 'PUBLISH_GATE',
                        publishOnly: true,
                    },
                    evidence: {
                        validationMode: 'PUBLISH_GATE',
                        publishOnly: true,
                    },
                },
            ],
        };
        mockQueuedPreview(diagnosticPreviewResponse);

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        await user.click(screen.getByRole('button', { name: 'Запустить предпросмотр' }));
        await screen.findByText('88%');

        expect(screen.getAllByText('Проверки публикации').length).toBeGreaterThan(0);
        expect(screen.getAllByText(/1 ошибок \/ 0 предупреждений/).length).toBeGreaterThan(0);
        expect(screen.getAllByText('Не заполнены обязательные поля').length).toBeGreaterThan(0);

        await user.click(screen.getAllByRole('button', { name: /Не заполнены обязательные поля/ })[0]);
        await user.click(screen.getByRole('tab', { name: 'Проверки' }));

        expect(screen.getByText('Фильтр: Не заполнены обязательные поля')).toBeTruthy();
        expect(screen.getByText('required-fields-validator')).toBeTruthy();
        expect(screen.getAllByText('Черновик').length).toBeGreaterThan(0);
        expect(screen.getAllByText('columns[0].description').length).toBeGreaterThan(0);
        expect(screen.queryByText('publish-policy-validator')).toBeNull();
    });

    it('сравнивает текущий предпросмотр с другим запуском из вкладки версий', async () => {
        const user = userEvent.setup();
        mockQueuedPreview(previewResponse);
        vi.mocked(knowledgeApi.compareArtifactAgentRuns).mockResolvedValue(runComparison);

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        await user.click(screen.getByRole('button', { name: 'Запустить предпросмотр' }));
        await screen.findByText('91%');
        await user.click(screen.getByRole('tab', { name: 'Версии' }));
        await user.type(screen.getByPlaceholderText('ID предыдущего запуска'), 'run-old');
        await user.click(screen.getByRole('button', { name: 'Сравнить' }));

        await waitFor(() => {
            expect(knowledgeApi.compareArtifactAgentRuns).toHaveBeenCalledWith('run-old', 'run-1');
        });
        expect(await screen.findByText('Новые проблемы: 1')).toBeTruthy();
        expect(screen.getByText('Навыки Δ1')).toBeTruthy();
    });

    it('продолжает упавший запуск тем же run id без создания нового запуска', async () => {
        const user = userEvent.setup();
        const failedRun = {
            ...previewResponse.run,
            id: 'run-failed',
            status: 'FAILED',
            qualityStatus: null,
            qualityScore: null,
            errorMessage: 'LLM timeout',
        };
        const resumedRun = {
            ...failedRun,
            status: 'QUEUED',
            errorMessage: null,
        };
        const failedEvents = [
            {
                id: 'event-failed',
                runId: 'run-failed',
                stage: 'ARTIFACT_BUILD_FAILED',
                status: 'FAILED',
                message: 'LLM timeout',
            },
        ];
        const resumedEvents = [
            ...failedEvents,
            {
                id: 'event-resume',
                runId: 'run-failed',
                stage: 'RESUME_REQUESTED',
                status: 'COMPLETED',
                message: 'Запуск возвращен в очередь для продолжения.',
            },
        ];
        vi.mocked(knowledgeApi.enqueueArtifactAgentRun).mockResolvedValue({
            ...failedRun,
            status: 'QUEUED',
        });
        vi.mocked(knowledgeApi.getArtifactAgentRun)
            .mockResolvedValueOnce(failedRun)
            .mockResolvedValue(resumedRun);
        vi.mocked(knowledgeApi.getArtifactAgentRunEvents)
            .mockResolvedValueOnce(failedEvents)
            .mockResolvedValue(resumedEvents);
        vi.mocked(knowledgeApi.resumeArtifactAgentRun).mockResolvedValue(resumedRun);

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        await user.click(screen.getByRole('button', { name: 'Запустить предпросмотр' }));

        await screen.findByText('Продолжить запуск');
        await user.click(screen.getByRole('button', { name: 'Продолжить запуск' }));

        await waitFor(() => {
            expect(knowledgeApi.resumeArtifactAgentRun).toHaveBeenCalledWith('run-failed');
        });
        expect(knowledgeApi.enqueueArtifactAgentRun).toHaveBeenCalledTimes(1);
        expect((screen.getByLabelText('ID фонового запуска') as HTMLInputElement).value).toBe('run-failed');
        await waitFor(() => {
            const progressText = screen.getByRole('status').textContent ?? '';
            expect(progressText).toContain('8%');
            expect(progressText).not.toContain('100%');
        });
    });

    it('cancels active background run before preview is ready', async () => {
        const user = userEvent.setup();
        const runningRun = {
            ...previewResponse.run,
            id: 'run-active',
            status: 'RUNNING',
            qualityStatus: null,
            qualityScore: null,
        };
        const cancelledRun = {
            ...runningRun,
            status: 'CANCELLED',
            errorMessage: 'Cancelled by user.',
        };
        vi.mocked(knowledgeApi.enqueueArtifactAgentRun).mockResolvedValue(runningRun);
        vi.mocked(knowledgeApi.getArtifactAgentRun).mockResolvedValue(runningRun);
        vi.mocked(knowledgeApi.getArtifactAgentRunEvents).mockResolvedValue([]);
        vi.mocked(knowledgeApi.cancelArtifactAgentRunState).mockResolvedValue(cancelledRun);

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        await user.click(screen.getByRole('button', { name: 'Поставить в очередь' }));
        await user.click(await screen.findByRole('button', { name: /Отменить|РћС‚РјРµРЅРёС‚СЊ/ }));

        await waitFor(() => {
            expect(knowledgeApi.cancelArtifactAgentRunState).toHaveBeenCalledWith('run-active');
        });
        expect((screen.getByLabelText('ID фонового запуска') as HTMLInputElement).value).toBe('run-active');
    });

    it('создает узел дерева для нового опубликованного артефакта в выбранном месте', async () => {
        const user = userEvent.setup();
        mockQueuedPreview(approvedPreviewResponse);
        vi.mocked(knowledgeApi.publishArtifactAgentRun).mockResolvedValue({
            ...publishedPreviewResponse,
            artifact: {
                ...publishedPreviewResponse.artifact,
                targetKnowledgePageId: 'new-page-1',
            },
        });

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        await user.click(screen.getByRole('button', { name: 'Запустить предпросмотр' }));
        await screen.findByText('91%');

        const publishButtons = screen.getAllByRole('button', { name: 'Опубликовать' });
        await user.click(publishButtons[publishButtons.length - 1]);
        await user.click(screen.getByLabelText('Добавить в дерево после публикации'));
        await waitFor(() => {
            expect(knowledgeApi.getKnowledgePageTree).toHaveBeenCalledTimes(1);
            expect(screen.getByLabelText('Место в дереве').querySelector('option[value="node-archive"]')).toBeTruthy();
        });
        await user.type(screen.getByLabelText('Поиск места публикации'), 'архив');
        await user.selectOptions(screen.getByLabelText('Место в дереве'), 'node-archive');
        expect(screen.getByText('Будет добавлено в: Область платежей / Архив публикаций · Папка')).toBeTruthy();

        const dialogPublishButtons = screen.getAllByRole('button', { name: 'Опубликовать' });
        await user.click(dialogPublishButtons[dialogPublishButtons.length - 1]);

        await waitFor(() => {
            expect(knowledgeApi.publishArtifactAgentRun).toHaveBeenCalledWith('run-1', expect.objectContaining({
                targetKnowledgePageId: null,
                metadata: {
                    source: 'artifact-agent-panel',
                    targetMode: 'new',
                    targetTreeLocation: 'Область платежей / Архив публикаций · Папка',
                },
            }));
            expect(knowledgeApi.createKnowledgePageTreeNode).toHaveBeenCalledWith({
                spaceId: 'space-1',
                parentId: 'node-archive',
                itemType: 'PAGE',
                itemId: 'new-page-1',
                title: 'Описание таблицы: payments',
            });
        });
    });

    it('сохраняет ручные правки черновика артефакта и перезагружает проверки качества', async () => {
        const user = userEvent.setup();
        const editedResponse = {
            ...previewResponse,
            artifact: {
                ...previewResponse.artifact,
                title: 'Описание таблицы: payments, правка',
                renderedMarkdown: '# Описание таблицы: payments, правка\n\n## Назначение\n\nОбновлено.\n',
                updatedAt: '2026-06-06T00:00:00Z',
            },
        };
        mockQueuedPreview(previewResponse);
        vi.mocked(knowledgeApi.updateArtifactAgentDraft).mockResolvedValue(editedResponse);

        renderPanel();

        await screen.findByText('Страница описания таблицы');
        await user.click(screen.getByRole('button', { name: 'Запустить предпросмотр' }));
        await screen.findByText('91%');

        await user.click(screen.getByRole('button', { name: 'Править' }));
        await user.clear(screen.getByLabelText('Заголовок'));
        await user.type(screen.getByLabelText('Заголовок'), 'Описание таблицы: payments, правка');
        fireEvent.change(screen.getByLabelText('Данные JSON'), {
            target: {
                value: JSON.stringify({
                    tableName: 'payments',
                    businessPurpose: 'Обновлено.',
                    columns: [],
                    openQuestions: [],
                    sourceCitationIds: [],
                }, null, 2),
            },
        });
        fireEvent.change(screen.getByLabelText('Текст Markdown'), {
            target: {
                value: '# Описание таблицы: payments, правка\n\n## Назначение\n\nОбновлено.\n',
            },
        });
        await user.click(screen.getByRole('button', { name: 'Сохранить черновик' }));

        await waitFor(() => {
            expect(knowledgeApi.updateArtifactAgentDraft).toHaveBeenCalledWith('run-1', expect.objectContaining({
                title: 'Описание таблицы: payments, правка',
                renderedMarkdown: '# Описание таблицы: payments, правка\n\n## Назначение\n\nОбновлено.\n',
                changeDescription: 'Ручная правка из панели артефактного агента.',
            }));
        });
        expect(await screen.findByText('Описание таблицы: payments, правка')).toBeTruthy();
    });

    it('polls active batch loaded from history when panel opens', async () => {
        vi.mocked(knowledgeApi.getArtifactDecompositionBatches).mockResolvedValue([{
            id: 'batch-history',
            sourcePageId: 'page-1',
            status: 'RUNNING',
            totalRuns: 1,
            queuedRuns: 0,
            runningRuns: 1,
            previewReadyRuns: 0,
            needsReviewRuns: 0,
            failedRuns: 0,
            cancelledRuns: 0,
            runIds: ['run-template-1'],
            items: [{
                id: 'batch-item-1',
                batchId: 'batch-history',
                templateId: 'template-1',
                templateKey: 'table-description-page',
                templateName: 'Table description',
                artifactType: 'TABLE_DESCRIPTION_PAGE',
                ordinal: 0,
                runId: 'run-template-1',
                status: 'RUNNING',
                errorMessage: null,
            }],
            runs: [{
                id: 'run-template-1',
                templateId: 'template-1',
                artifactType: 'TABLE_DESCRIPTION_PAGE',
                status: 'RUNNING',
                qualityStatus: null,
                qualityScore: null,
            }],
        }]);
        vi.mocked(knowledgeApi.getArtifactDecompositionBatch).mockResolvedValue({
            id: 'batch-history',
            sourcePageId: 'page-1',
            status: 'COMPLETED',
            totalRuns: 1,
            queuedRuns: 0,
            runningRuns: 0,
            previewReadyRuns: 1,
            needsReviewRuns: 0,
            failedRuns: 0,
            cancelledRuns: 0,
            runIds: ['run-template-1'],
            items: [{
                id: 'batch-item-1',
                batchId: 'batch-history',
                templateId: 'template-1',
                templateKey: 'table-description-page',
                templateName: 'Table description',
                artifactType: 'TABLE_DESCRIPTION_PAGE',
                ordinal: 0,
                runId: 'run-template-1',
                status: 'PREVIEW_READY',
                errorMessage: null,
            }],
            runs: [{
                id: 'run-template-1',
                templateId: 'template-1',
                artifactType: 'TABLE_DESCRIPTION_PAGE',
                status: 'PREVIEW_READY',
                qualityStatus: 'PASS',
                qualityScore: 0.91,
            }],
        });

        renderPanel();

        await waitFor(() => {
            expect(knowledgeApi.getArtifactDecompositionBatch).toHaveBeenCalledWith('batch-history');
        });
        await waitFor(() => {
            expect(screen.getAllByText(/1\/1/).length).toBeGreaterThan(0);
        });
        expect(screen.getByText('run-template-1')).toBeTruthy();
    });

    it('shows observable progress for active artifact batch', async () => {
        vi.mocked(knowledgeApi.getArtifactDecompositionBatches).mockResolvedValue([{
            id: 'batch-observed',
            sourcePageId: 'page-1',
            status: 'RUNNING',
            stage: 'ARTIFACT_EXECUTION',
            totalRuns: 2,
            queuedRuns: 1,
            runningRuns: 1,
            previewReadyRuns: 0,
            needsReviewRuns: 0,
            failedRuns: 0,
            cancelledRuns: 0,
            completedRuns: 1,
            progressPercent: 50,
            activeRunId: 'run-template-1',
            activeTemplateKey: 'table-description-page',
            activeTemplateName: 'Table description',
            activeArtifactType: 'TABLE_DESCRIPTION_PAGE',
            lastActivityAt: '2026-06-08T15:20:30Z',
            elapsedSeconds: 125,
            stale: true,
            staleSeconds: 725,
            staleThresholdSeconds: 600,
            averageRunSeconds: 75,
            maxRunSeconds: 90,
            stageTimings: [
                {
                    stage: 'SOURCE_PREPARE',
                    label: 'Source prepare',
                    startedAt: '2026-06-08T15:18:00Z',
                    completedAt: '2026-06-08T15:18:20Z',
                    durationSeconds: 20,
                    running: false,
                },
                {
                    stage: 'ARTIFACT_EXECUTION',
                    label: 'Execution',
                    startedAt: '2026-06-08T15:18:20Z',
                    completedAt: null,
                    durationSeconds: 105,
                    running: true,
                },
            ],
            templateTimings: [
                {
                    runId: 'run-template-1',
                    templateKey: 'table-description-page',
                    templateName: 'Table description',
                    artifactType: 'TABLE_DESCRIPTION_PAGE',
                    status: 'RUNNING',
                    queuedAt: '2026-06-08T15:18:00Z',
                    startedAt: '2026-06-08T15:18:20Z',
                    completedAt: null,
                    queuedSeconds: 20,
                    durationSeconds: 105,
                    running: true,
                },
            ],
            activityLabel: 'Выполняется: Table description',
            runIds: ['run-template-1'],
            items: [{
                id: 'batch-item-1',
                batchId: 'batch-observed',
                templateId: 'template-1',
                templateKey: 'table-description-page',
                templateName: 'Table description',
                artifactType: 'TABLE_DESCRIPTION_PAGE',
                ordinal: 0,
                runId: 'run-template-1',
                status: 'RUNNING',
                errorMessage: null,
            }],
            runs: [{
                id: 'run-template-1',
                templateId: 'template-1',
                artifactType: 'TABLE_DESCRIPTION_PAGE',
                status: 'RUNNING',
                qualityStatus: null,
                qualityScore: null,
            }],
        }]);
        vi.mocked(knowledgeApi.getArtifactDecompositionBatch).mockReturnValue(new Promise(() => undefined) as never);

        renderPanel();

        expect(await screen.findByText('1/2 готово')).toBeTruthy();
        expect(screen.getByText('Выполняется: Table description')).toBeTruthy();
        expect(screen.getByText('50%')).toBeTruthy();
        expect(screen.getByText('Throughput')).toBeTruthy();
        expect(screen.getByText('Source prepare')).toBeTruthy();
        expect(screen.getByText('Execution')).toBeTruthy();
        expect(screen.getByText('Генерация артефактов')).toBeTruthy();
        expect(screen.getByText('Текущий: Table description')).toBeTruthy();
        expect(screen.getByText('Время: 2 мин 05 сек')).toBeTruthy();
        expect(screen.getByText('Без активности: 12 мин 05 сек')).toBeTruthy();
        await waitFor(() => {
            expect(screen.getByText('Параллельность: 2')).toBeTruthy();
        });
    });
});
