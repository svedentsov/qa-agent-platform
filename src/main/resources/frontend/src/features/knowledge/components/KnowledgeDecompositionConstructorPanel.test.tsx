import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { KnowledgeDecompositionConstructorPanel } from './KnowledgeDecompositionConstructorPanel';
import * as knowledgeApi from '../api/knowledgeApi';

vi.mock('react-hot-toast', () => ({
    default: {
        success: vi.fn(),
        error: vi.fn(),
    },
}));

vi.mock('../api/knowledgeApi', () => ({
    getPageDecompositionRuns: vi.fn(),
    getKnowledgeDecompositionRunRelations: vi.fn(),
    getKnowledgeDecompositionCategories: vi.fn(),
    getKnowledgeAgentCatalog: vi.fn(),
    previewPageDecompositionRun: vi.fn(),
    updateKnowledgeDecompositionFragmentReview: vi.fn(),
    bulkReviewKnowledgeDecompositionFragments: vi.fn(),
    mergeKnowledgeDecompositionFragments: vi.fn(),
    splitKnowledgeDecompositionFragment: vi.fn(),
    generateKnowledgeDecompositionDrafts: vi.fn(),
    retryKnowledgeDecompositionRun: vi.fn(),
    persistPreviewDecompositionRun: vi.fn(),
}));

const previewResponse = {
    run: {
        id: 'run-1',
        sourceType: 'PAGE' as const,
        sourceId: 'page-1',
        spaceId: 'space-1',
        runMode: 'PREVIEW' as const,
        previewOnly: true,
        generateDrafts: false,
        status: 'COMPLETED' as const,
        totalFragments: 1,
        createdCount: 1,
        updatedCount: 0,
        skippedCount: 0,
        errorCount: 0,
    },
    quality: {
        qualityStatus: 'PASS' as const,
        qualityScore: 0.93,
        totalFragments: 1,
        testModelSourceCount: 1,
        averageConfidence: 0.94,
        averageTestability: 0.88,
        averageRisk: 0.73,
        countsByType: {
            API_CONTRACT: 1,
        },
        warnings: [],
    },
    fragments: [
        {
            id: 'fragment-1',
            runId: 'run-1',
            fragmentId: 'req-0001-payments',
            fragmentType: 'API_CONTRACT',
            title: 'Create payment API',
            content: 'POST /api/payments creates a payment.',
            sourcePath: 'Payments / API',
            sourceOrder: 1,
            sourceSnippet: 'POST /api/payments',
            contentHash: 'hash-1',
            categoryId: 'category-api',
            categoryKey: 'API_CONTRACT',
            testModelSource: true,
            priority: 'P1',
            confidence: 0.94,
            testabilityScore: 0.88,
            riskScore: 0.73,
            reviewStatus: 'PENDING' as const,
            metadata: {
                classificationReason: 'Совпали endpoint и keyword api.',
            },
            artifactPayload: {
                method: 'POST',
                path: '/api/payments',
            },
        },
    ],
    events: [
        {
            id: 'event-1',
            runId: 'run-1',
            stage: 'AGENT_EXTRACTION',
            status: 'COMPLETED',
            payload: {
                extractionMode: 'AGENTIC',
            },
        },
    ],
};

const persistedRun = {
    ...previewResponse.run,
    createdCount: 1,
    updatedCount: 0,
    skippedCount: 0,
    approvedBy: 'qa-user',
};

const categoryCatalog = [
    {
        id: 'category-api',
        key: 'API_CONTRACT',
        name: 'API',
        description: 'API contracts',
        formationRules: 'Keep one endpoint per fragment.',
        outputTemplate: { method: '', path: '', request: {}, response: {} },
        validationRules: { requiredAny: ['method', 'path'] },
        matchingHints: { keywords: ['api', 'endpoint'] },
        examples: [],
        defaultFragmentType: 'API_CONTRACT',
        defaultRequirementType: 'FUNCTIONAL',
        defaultPriority: 'HIGH',
        enabled: true,
        sortOrder: 10,
        scopeType: 'GLOBAL' as const,
    },
];

const agentCatalog = [
    {
        id: 'document-structure-analyst',
        configKey: 'documentStructureAnalyst',
        level: 'L3_SPECIALIST' as const,
        category: 'Специалист',
        name: 'Структура',
        purpose: 'Анализирует структуру документа',
        output: 'Структурное дерево',
        instruction: 'Preserve structure.',
        enabledByDefault: true,
    },
    {
        id: 'human-review-assistant',
        configKey: 'humanReviewAssistant',
        level: 'L3_SPECIALIST' as const,
        category: 'Специалист',
        name: 'Ревью',
        purpose: 'Помогает ревьюеру',
        output: 'Подсказки ревью',
        instruction: 'Suggest review actions.',
        enabledByDefault: true,
    },
];

const multiFragmentPreviewResponse = {
    ...previewResponse,
    quality: {
        ...previewResponse.quality,
        totalFragments: 2,
        countsByType: {
            API_CONTRACT: 1,
            BUSINESS_RULE: 1,
        },
    },
    fragments: [
        {
            ...previewResponse.fragments[0],
            content: 'POST /api/payments creates a payment.\n\nThe response contains the created payment identifier and status.',
        },
        {
            ...previewResponse.fragments[0],
            id: 'fragment-2',
            fragmentId: 'req-0002-payment-limit',
            fragmentType: 'BUSINESS_RULE',
            title: 'Payment limit rule',
            content: 'Payment amount must be less than the configured daily limit.',
            sourcePath: 'Payments / Rules',
            sourceOrder: 2,
            sourceSnippet: 'daily limit',
            contentHash: 'hash-2',
            priority: 'P2',
            riskScore: 0.64,
        },
    ],
};

const renderPanel = (overrides = {}) => {
    return render(
        <KnowledgeDecompositionConstructorPanel
            pageId="page-1"
            spaceId="space-1"
            isOpen
            onClose={vi.fn()}
            onPersist={vi.fn()}
            {...overrides}
        />
    );
};

describe('KnowledgeDecompositionConstructorPanel', () => {
    beforeEach(() => {
        vi.mocked(knowledgeApi.getPageDecompositionRuns).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionRunRelations).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionCategories).mockResolvedValue(categoryCatalog);
        vi.mocked(knowledgeApi.getKnowledgeAgentCatalog).mockResolvedValue(agentCatalog);
    });

    afterEach(() => {
        cleanup();
        vi.clearAllMocks();
    });

    it('renders the constructor dialog in the document body portal', async () => {
        vi.mocked(knowledgeApi.getPageDecompositionRuns).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionRunRelations).mockResolvedValue([]);

        const { container } = renderPanel();

        const dialog = await screen.findByRole('dialog');

        expect(container.querySelector('[role="dialog"]')).toBeNull();
        expect(dialog.parentElement?.parentElement).toBe(document.body);
    });

    it('builds preview and persists preview run from the constructor', async () => {
        const user = userEvent.setup();
        const onPersistedPreview = vi.fn();
        vi.mocked(knowledgeApi.getPageDecompositionRuns).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionRunRelations).mockResolvedValue([]);
        vi.mocked(knowledgeApi.previewPageDecompositionRun).mockResolvedValue(previewResponse);
        vi.mocked(knowledgeApi.persistPreviewDecompositionRun).mockResolvedValue(persistedRun);

        renderPanel({ onPersistedPreview });

        await screen.findByRole('dialog', { name: 'Декомпозиция' });
        expect(screen.getByRole('dialog', { name: 'Декомпозиция' })).toBeTruthy();

        await user.click(screen.getByRole('button', { name: 'Предпросмотр' }));

        await waitFor(() => {
            expect(knowledgeApi.previewPageDecompositionRun).toHaveBeenCalledWith(
                'page-1',
                expect.objectContaining({
                    spaceId: 'space-1',
                    generateDrafts: false,
                    overrideConfig: expect.objectContaining({
                        schema: 'knowledge-decomposition-config/v1',
                        granularity: 'HYBRID',
                    }),
                })
            );
        });
        expect(await screen.findByText('Create payment API')).toBeTruthy();
        expect(screen.getAllByText('API: 1').length).toBeGreaterThan(0);

        await user.click(screen.getByTestId('decomposition-save-preview'));

        await waitFor(() => {
            expect(knowledgeApi.persistPreviewDecompositionRun).toHaveBeenCalledWith('run-1');
            expect(onPersistedPreview).toHaveBeenCalledWith(persistedRun);
        });
    });

    it('toggles selection for all constructor agents', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.getPageDecompositionRuns).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionRunRelations).mockResolvedValue([]);
        vi.mocked(knowledgeApi.previewPageDecompositionRun).mockResolvedValue(previewResponse);

        renderPanel();

        await screen.findByRole('dialog', { name: 'Декомпозиция' });
        await user.click(await screen.findByRole('button', { name: 'Снять выбор всех агентов' }));
        await user.click(screen.getByRole('button', { name: 'Предпросмотр' }));

        await waitFor(() => {
            expect(knowledgeApi.previewPageDecompositionRun).toHaveBeenCalledWith(
                'page-1',
                expect.objectContaining({
                    overrideConfig: expect.objectContaining({
                        agents: expect.objectContaining({
                            documentStructureAnalyst: false,
                            humanReviewAssistant: false,
                        }),
                    }),
                }),
            );
        });

        await user.click(screen.getByRole('button', { name: 'Выбрать всех агентов' }));
        await user.click(screen.getByRole('button', { name: 'Предпросмотр' }));

        await waitFor(() => {
            expect(knowledgeApi.previewPageDecompositionRun).toHaveBeenLastCalledWith(
                'page-1',
                expect.objectContaining({
                    overrideConfig: expect.objectContaining({
                        agents: expect.objectContaining({
                            documentStructureAnalyst: true,
                            humanReviewAssistant: true,
                        }),
                    }),
                }),
            );
        });
    });

    it('reviews preview fragments and generates draft report', async () => {
        const user = userEvent.setup();
        const reviewedPreview = {
            ...previewResponse,
            quality: {
                ...previewResponse.quality,
                reviewAcceptedCount: 1,
            },
            fragments: previewResponse.fragments.map((fragment) => ({
                ...fragment,
                reviewStatus: 'ACCEPTED' as const,
            })),
        };
        vi.mocked(knowledgeApi.getPageDecompositionRuns).mockResolvedValue([previewResponse.run]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionRunRelations).mockResolvedValue([]);
        vi.mocked(knowledgeApi.previewPageDecompositionRun).mockResolvedValue(previewResponse);
        vi.mocked(knowledgeApi.updateKnowledgeDecompositionFragmentReview).mockResolvedValue(reviewedPreview);
        vi.mocked(knowledgeApi.generateKnowledgeDecompositionDrafts).mockResolvedValue({
            runId: 'run-1',
            draftId: null,
            projectId: null,
            sourceFragmentCount: 1,
            draftItemCount: 1,
            fullTestCaseCount: 1,
            countsByFragmentType: { API_CONTRACT: 1 },
            warnings: ['projectId не передан'],
            draftItems: [{
                id: 'req-0001-payments-positive',
                sourceFragmentId: 'fragment-1',
                sourceFragmentKey: 'req-0001-payments',
                fragmentType: 'API_CONTRACT',
                sourcePath: 'Payments / API',
                title: 'Проверить основной сценарий: Create payment API',
                description: 'Позитивный сценарий',
                priority: 'HIGH',
            }],
            testCases: [{
                id: 'req-0001-payments-positive',
                sourceFragmentId: 'fragment-1',
                sourceFragmentKey: 'req-0001-payments',
                fragmentType: 'API_CONTRACT',
                sourcePath: 'Payments / API',
                title: 'Проверить основной сценарий: Create payment API',
                description: 'Позитивный сценарий',
                type: 'API',
                priority: 'HIGH',
                preconditions: 'Подготовлена тестовая среда',
                steps: [
                    { order: 1, action: 'Выполнить POST /api/payments', expectedResult: 'Ответ 200' },
                ],
                expectedResult: 'Платеж создан',
                testData: {},
                review: {
                    verdict: 'PASS',
                    score: 0.9,
                    issues: [],
                    recommendations: [],
                },
                duplicateGroupId: null,
            }],
            duplicateGroups: [],
            coverageMatrix: {
                sourceFragmentCount: 1,
                coveredFragmentCount: 1,
                uncoveredFragmentCount: 0,
                coveragePercentage: 100,
                rows: [],
            },
            createdTestCaseIds: [],
        });

        renderPanel();

        await screen.findByRole('dialog', { name: 'Декомпозиция' });
        await user.click(screen.getByRole('button', { name: 'Предпросмотр' }));
        expect(await screen.findByText('Create payment API')).toBeTruthy();

        const acceptButtons = screen.getAllByRole('button', { name: 'Принять' });
        await user.click(acceptButtons[acceptButtons.length - 1]);

        await waitFor(() => {
            expect(knowledgeApi.updateKnowledgeDecompositionFragmentReview).toHaveBeenCalledWith(
                'run-1',
                'fragment-1',
                expect.objectContaining({ reviewStatus: 'ACCEPTED' }),
            );
        });

        await user.click(screen.getByRole('button', { name: 'Черновики' }));

        await waitFor(() => {
            expect(knowledgeApi.generateKnowledgeDecompositionDrafts).toHaveBeenCalledWith(
                'run-1',
                expect.objectContaining({ includePending: false }),
            );
        });
        expect(await screen.findByText('Тест-кейсов: 1')).toBeTruthy();
    });

    it('merges selected fragments and blocks split for too-short content', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.getPageDecompositionRuns).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionRunRelations).mockResolvedValue([]);
        vi.mocked(knowledgeApi.previewPageDecompositionRun).mockResolvedValue(multiFragmentPreviewResponse);
        vi.mocked(knowledgeApi.mergeKnowledgeDecompositionFragments).mockResolvedValue({
            ...multiFragmentPreviewResponse,
            fragments: [
                {
                    ...multiFragmentPreviewResponse.fragments[0],
                    title: 'Create payment API + Payment limit rule',
                    reviewStatus: 'ACCEPTED' as const,
                },
                {
                    ...multiFragmentPreviewResponse.fragments[1],
                    reviewStatus: 'REJECTED' as const,
                    testModelSource: false,
                },
            ],
        });

        renderPanel();

        await screen.findByRole('dialog', { name: 'Декомпозиция' });
        await user.click(screen.getByRole('button', { name: 'Предпросмотр' }));
        expect(await screen.findByText('Payment limit rule')).toBeTruthy();

        await user.click(screen.getByRole('checkbox', { name: 'API' }));
        await user.click(screen.getByRole('checkbox', { name: 'Правило' }));
        await user.click(screen.getByRole('button', { name: /Объединить 2/ }));

        await waitFor(() => {
            expect(knowledgeApi.mergeKnowledgeDecompositionFragments).toHaveBeenCalledWith(
                'run-1',
                expect.objectContaining({
                    fragmentIds: ['fragment-1', 'fragment-2'],
                    reviewStatus: 'ACCEPTED',
                }),
            );
        });
    });

    it('shows classification explanation for preview fragments', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.getPageDecompositionRuns).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionRunRelations).mockResolvedValue([]);
        vi.mocked(knowledgeApi.previewPageDecompositionRun).mockResolvedValue(previewResponse);

        renderPanel();

        await screen.findByRole('dialog', { name: 'Декомпозиция' });
        await user.click(screen.getByRole('button', { name: 'Предпросмотр' }));

        expect(await screen.findByText(/Почему: Совпали endpoint/)).toBeTruthy();
        expect(screen.getByText('Объяснение классификации')).toBeTruthy();
    });

    it('bulk applies selected category to filtered fragments', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.getPageDecompositionRuns).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionRunRelations).mockResolvedValue([]);
        vi.mocked(knowledgeApi.previewPageDecompositionRun).mockResolvedValue(multiFragmentPreviewResponse);
        vi.mocked(knowledgeApi.bulkReviewKnowledgeDecompositionFragments).mockResolvedValue(multiFragmentPreviewResponse);

        renderPanel();

        await screen.findByRole('dialog', { name: 'Декомпозиция' });
        await user.click(screen.getByRole('button', { name: 'Предпросмотр' }));
        await screen.findByText('Payment limit rule');
        await user.selectOptions(screen.getByLabelText('Массовая категория'), 'API_CONTRACT');
        await user.click(screen.getByRole('button', { name: 'Категоризовать' }));

        await waitFor(() => {
            expect(knowledgeApi.bulkReviewKnowledgeDecompositionFragments).toHaveBeenCalledWith(
                'run-1',
                expect.objectContaining({
                    fragmentIds: ['fragment-1', 'fragment-2'],
                    reviewStatus: 'PENDING',
                    categoryId: 'category-api',
                    categoryKey: 'API_CONTRACT',
                    fragmentType: 'API_CONTRACT',
                    priority: 'HIGH',
                }),
            );
        });
    });

    it('does not split a fragment when content is too short', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.getPageDecompositionRuns).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionRunRelations).mockResolvedValue([]);
        vi.mocked(knowledgeApi.previewPageDecompositionRun).mockResolvedValue(previewResponse);

        renderPanel();

        await screen.findByRole('dialog', { name: 'Декомпозиция' });
        await user.click(screen.getByRole('button', { name: 'Предпросмотр' }));
        expect(await screen.findByText('Create payment API')).toBeTruthy();

        await user.click(screen.getByRole('button', { name: 'Разделить' }));

        await waitFor(() => {
            expect(screen.getByText('Для разделения нужен содержательный фрагмент')).toBeTruthy();
        });
        expect(knowledgeApi.splitKnowledgeDecompositionFragment).not.toHaveBeenCalled();
    });

    it('passes createTestCases flag during draft generation boundary flow', async () => {
        const user = userEvent.setup();
        const reviewedPreview = {
            ...previewResponse,
            fragments: previewResponse.fragments.map((fragment) => ({
                ...fragment,
                reviewStatus: 'ACCEPTED' as const,
            })),
        };
        vi.mocked(knowledgeApi.getPageDecompositionRuns).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionRunRelations).mockResolvedValue([]);
        vi.mocked(knowledgeApi.previewPageDecompositionRun).mockResolvedValue(reviewedPreview);
        vi.mocked(knowledgeApi.generateKnowledgeDecompositionDrafts).mockResolvedValue({
            runId: 'run-1',
            draftId: 'draft-1',
            projectId: '11111111-1111-1111-1111-111111111111',
            sourceFragmentCount: 1,
            draftItemCount: 1,
            fullTestCaseCount: 1,
            countsByFragmentType: { API_CONTRACT: 1 },
            draftItems: [],
            testCases: [{
                id: 'req-0001-payments-positive',
                sourceFragmentId: 'fragment-1',
                sourceFragmentKey: 'req-0001-payments',
                fragmentType: 'API_CONTRACT',
                sourcePath: 'Payments / API',
                title: 'Проверить основной сценарий: Create payment API',
                description: 'Позитивный сценарий',
                type: 'API',
                priority: 'HIGH',
                preconditions: 'Подготовлена тестовая среда',
                steps: [],
                expectedResult: 'Платеж создан',
                testData: {},
                review: { verdict: 'PASS', score: 1, issues: [], recommendations: [] },
                duplicateGroupId: null,
            }],
            duplicateGroups: [],
            coverageMatrix: {
                sourceFragmentCount: 1,
                coveredFragmentCount: 1,
                uncoveredFragmentCount: 0,
                coveragePercentage: 100,
                rows: [],
            },
            createdTestCaseIds: ['tc-1'],
            warnings: [],
        });

        renderPanel();

        await screen.findByRole('dialog', { name: 'Декомпозиция' });
        await user.click(screen.getByRole('button', { name: 'Предпросмотр' }));
        await screen.findByText('Create payment API');
        await user.type(screen.getByPlaceholderText('projectId для TMS draft'), '11111111-1111-1111-1111-111111111111');
        await user.click(screen.getByRole('checkbox', { name: 'Создать TMS test cases' }));
        await user.click(screen.getByRole('button', { name: 'Черновики' }));

        await waitFor(() => {
            expect(knowledgeApi.generateKnowledgeDecompositionDrafts).toHaveBeenCalledWith(
                'run-1',
                expect.objectContaining({
                    projectId: '11111111-1111-1111-1111-111111111111',
                    createTestCases: true,
                    includePending: false,
                    includeRejected: false,
                }),
            );
        });
        expect(within(screen.getByText('Тест-кейсов: 1').closest('div')!).getByText('Создано TMS test cases: 1')).toBeTruthy();
    });
});
