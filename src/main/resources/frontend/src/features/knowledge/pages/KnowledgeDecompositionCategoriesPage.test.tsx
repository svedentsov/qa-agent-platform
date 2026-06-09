import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import KnowledgeDecompositionCategoriesPage from './KnowledgeDecompositionCategoriesPage';
import * as knowledgeApi from '../api/knowledgeApi';

vi.mock('react-hot-toast', () => ({
    default: {
        error: vi.fn(),
        success: vi.fn(),
    },
}));

vi.mock('../../../hooks/useRouter', () => ({
    useRouter: () => ({
        navigate: vi.fn(),
    }),
}));

vi.mock('../store/useKnowledgeStore', () => ({
    useKnowledgeStore: (selector: (state: unknown) => unknown) => selector({
        selectedSpaceId: null,
    }),
}));

vi.mock('../api/knowledgeApi', () => ({
    getKnowledgeDecompositionCategories: vi.fn(),
    getKnowledgeDecompositionCategoryMetadata: vi.fn(),
    getKnowledgeDecompositionCategoryVersions: vi.fn(),
    suggestKnowledgeDecompositionCategory: vi.fn(),
    rollbackKnowledgeDecompositionCategory: vi.fn(),
    validateKnowledgeDecompositionCategory: vi.fn(),
    createKnowledgeDecompositionCategory: vi.fn(),
    updateKnowledgeDecompositionCategory: vi.fn(),
    updateKnowledgeDecompositionCategoryEnabled: vi.fn(),
    deleteKnowledgeDecompositionCategory: vi.fn(),
    reorderKnowledgeDecompositionCategories: vi.fn(),
    simulateKnowledgeDecompositionCategory: vi.fn(),
}));

class ResizeObserverMock {
    observe() {}
    unobserve() {}
    disconnect() {}
}

const originalResizeObserver = globalThis.ResizeObserver;

const category = {
    id: 'cat-api',
    key: 'API_CONTRACT',
    name: 'API контракт',
    description: 'Методы, запросы и ответы API',
    formationRules: 'Извлекать endpoint, метод, request/response и статусы.',
    outputTemplate: { method: 'HTTP метод' },
    validationRules: { requiredAny: ['method'] },
    matchingHints: { keywords: ['api'] },
    examples: ['POST /api/payments возвращает 201'],
    defaultFragmentType: 'API_CONTRACT',
    defaultRequirementType: 'FUNCTIONAL',
    defaultPriority: 'HIGH',
    enabled: true,
    sortOrder: 10,
    scopeType: 'GLOBAL' as const,
    updatedAt: '2026-06-05T00:00:00Z',
};

const workflowCategory = {
    ...category,
    id: 'cat-workflow',
    key: 'WORKFLOW_STEP',
    name: 'Workflow step',
    description: 'Workflow category description',
    defaultFragmentType: 'WORKFLOW',
    sortOrder: 20,
};

const metadata = {
    fragmentTypes: ['API_CONTRACT', 'WORKFLOW', 'BUSINESS_RULE'],
    requirementTypes: ['FUNCTIONAL', 'SECURITY'],
    priorities: ['CRITICAL', 'HIGH', 'MEDIUM'],
    scopeTypes: ['GLOBAL', 'SPACE', 'PROJECT'] as const,
};

const versions = {
    categoryId: 'cat-api',
    categoryKey: 'API_CONTRACT',
    currentSpecHash: 'current-hash',
    versions: [{
        versionId: 'current',
        runId: null,
        source: 'CURRENT',
        label: 'Текущая версия',
        specVersion: '2026-06-05T00:00:00Z',
        specHash: 'current-hash',
        capturedAt: '2026-06-05T00:00:00Z',
        spec: {},
        diffFromCurrent: [],
    }, {
        versionId: 'run-1:snapshot-1',
        runId: 'run-1',
        source: 'RUN_SNAPSHOT',
        label: 'Run run-1',
        specVersion: '2026-06-04T00:00:00Z',
        specHash: 'snapshot-1',
        capturedAt: '2026-06-04T00:00:00Z',
        spec: {},
        diffFromCurrent: [{
            field: 'description',
            currentValue: 'current',
            snapshotValue: 'snapshot',
            changeType: 'CHANGED',
        }],
    }],
};

describe('KnowledgeDecompositionCategoriesPage', () => {
    beforeEach(() => {
        globalThis.ResizeObserver = ResizeObserverMock as unknown as typeof ResizeObserver;
        vi.mocked(knowledgeApi.getKnowledgeDecompositionCategories).mockResolvedValue([category]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionCategoryMetadata).mockResolvedValue(metadata);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionCategoryVersions).mockResolvedValue(versions);
    });

    afterEach(() => {
        cleanup();
        vi.clearAllMocks();
        if (originalResizeObserver) {
            globalThis.ResizeObserver = originalResizeObserver;
        } else {
            delete (globalThis as Partial<typeof globalThis>).ResizeObserver;
        }
    });

    it('keeps the create form open instead of reselecting the first category', async () => {
        const user = userEvent.setup();

        render(<KnowledgeDecompositionCategoriesPage />);

        await screen.findByText('API контракт');
        expect(knowledgeApi.getKnowledgeDecompositionCategories).toHaveBeenCalledTimes(1);

        await user.click(screen.getByRole('button', { name: 'Создать' }));

        await waitFor(() => {
            expect(screen.getByRole('heading', { name: 'Новая категория' })).toBeTruthy();
            expect((screen.getByLabelText('Key') as HTMLInputElement).value).toBe('');
        });
        expect(knowledgeApi.getKnowledgeDecompositionCategories).toHaveBeenCalledTimes(1);
    });

    it('switches the opened category with arrow keys', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.getKnowledgeDecompositionCategories).mockResolvedValue([category, workflowCategory]);

        render(<KnowledgeDecompositionCategoriesPage />);

        await screen.findByText(category.name);
        await screen.findByText(workflowCategory.name);

        await user.keyboard('{ArrowDown}');

        await waitFor(() => {
            expect((screen.getByLabelText('Key') as HTMLInputElement).value).toBe(workflowCategory.key);
        });

        await user.keyboard('{ArrowUp}');

        await waitFor(() => {
            expect((screen.getByLabelText('Key') as HTMLInputElement).value).toBe(category.key);
        });
    });

    it('sends a create request from the new category form', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.createKnowledgeDecompositionCategory).mockResolvedValue({
            ...category,
            id: 'cat-security',
            key: 'SECURITY_RULE',
            name: 'Правило безопасности',
        });

        render(<KnowledgeDecompositionCategoriesPage />);

        await screen.findByText('API контракт');
        await user.click(screen.getByRole('button', { name: 'Создать' }));
        await user.type(screen.getByLabelText('Key'), 'security rule');
        await user.type(screen.getByLabelText('Название'), 'Правило безопасности');
        await user.type(screen.getByLabelText('Назначение'), 'Правила авторизации и отказа доступа.');
        await user.type(screen.getByLabelText('Правила формирования'), 'Выделять отдельное правило доступа в один фрагмент.');
        await user.click(screen.getByRole('button', { name: 'Сохранить' }));

        await waitFor(() => {
            expect(knowledgeApi.createKnowledgeDecompositionCategory).toHaveBeenCalledTimes(1);
        });
        expect(knowledgeApi.createKnowledgeDecompositionCategory).toHaveBeenCalledWith(expect.objectContaining({
            key: 'SECURITY_RULE',
            name: 'Правило безопасности',
            defaultFragmentType: 'API_CONTRACT',
            defaultRequirementType: 'FUNCTIONAL',
            defaultPriority: 'CRITICAL',
        }));
    });

    it('blocks save near the field when required category data is missing', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.createKnowledgeDecompositionCategory).mockResolvedValue({
            ...category,
            id: 'cat-security',
            key: 'SECURITY_RULE',
            name: 'Правило безопасности',
        });

        render(<KnowledgeDecompositionCategoriesPage />);

        await screen.findByText('API контракт');
        await user.click(screen.getByRole('button', { name: 'Создать' }));
        await user.type(screen.getByLabelText('Key'), 'security rule');
        await user.type(screen.getByLabelText('Название'), 'Правило безопасности');
        await user.click(screen.getByRole('button', { name: 'Сохранить' }));

        expect(knowledgeApi.createKnowledgeDecompositionCategory).not.toHaveBeenCalled();
        expect(screen.getByText('Описание обязательно.')).toBeTruthy();

        await user.type(screen.getByLabelText('Назначение'), 'Правила авторизации и отказа доступа.');
        await user.type(screen.getByLabelText('Правила формирования'), 'Выделять отдельное правило доступа в один фрагмент.');
        await user.click(screen.getByRole('button', { name: 'Сохранить' }));

        await waitFor(() => {
            expect(knowledgeApi.createKnowledgeDecompositionCategory).toHaveBeenCalledTimes(1);
        });
        expect(screen.queryByText('Исправьте ошибки в полях категории.')).toBeNull();
    });

    it('runs category simulation and renders matched diagnostics', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.simulateKnowledgeDecompositionCategory).mockResolvedValue({
            categoryKey: 'API_CONTRACT',
            categoryName: 'API контракт',
            score: 0.86,
            reason: 'Найдены ключевые слова и endpoint.',
            matchedKeywords: ['api'],
            matchedPatterns: [],
            missingRequiredFields: ['method'],
            extractedPayload: {
                method: '',
            },
            warnings: ['Не заполнено обязательное поле method.'],
            conflicts: [],
        });

        render(<KnowledgeDecompositionCategoriesPage />);

        await screen.findByText('API контракт');
        await user.click(screen.getByRole('button', { name: category.name }));
        await user.type(screen.getByLabelText('Фрагмент аналитики'), 'POST /api/payments возвращает 201');
        await user.click(screen.getByRole('button', { name: 'Симулировать' }));

        await waitFor(() => {
            expect(knowledgeApi.simulateKnowledgeDecompositionCategory).toHaveBeenCalledWith({
                text: 'POST /api/payments возвращает 201',
                spaceId: null,
            });
        });
        expect(screen.getByText('API контракт · 86%')).toBeTruthy();
        expect(screen.getByText('kw: api')).toBeTruthy();
        expect(screen.getByText('нет: method')).toBeTruthy();
    });
    it('applies assistant suggestion to the edit form', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.suggestKnowledgeDecompositionCategory).mockResolvedValue({
            suggestion: {
                key: 'KAFKA_EVENT',
                name: 'Kafka event',
                description: 'Событие интеграции',
                formationRules: 'Один topic на фрагмент.',
                outputTemplate: { topic: '', eventName: '', payload: {} },
                validationRules: { requiredAny: ['topic', 'eventName'] },
                matchingHints: { keywords: ['kafka', 'topic'] },
                examples: ['topic payment.created'],
                defaultFragmentType: 'INTEGRATION_EVENT',
                defaultRequirementType: 'FUNCTIONAL',
                defaultPriority: 'HIGH',
                enabled: true,
                sortOrder: 10,
                scopeType: 'GLOBAL',
            },
            rationale: ['keywords: kafka, topic'],
            warnings: [],
            conflicts: [],
        });

        render(<KnowledgeDecompositionCategoriesPage />);

        await screen.findByText(category.name);
        await user.click(screen.getByRole('button', { name: category.name }));
        await user.type(screen.getByLabelText('Текст для AI-помощника'), 'Kafka topic payment.created');
        await user.click(screen.getByRole('button', { name: 'Предложить улучшения' }));

        await waitFor(() => {
            expect(knowledgeApi.suggestKnowledgeDecompositionCategory).toHaveBeenCalledWith(expect.objectContaining({
                categoryId: 'cat-api',
                seedText: 'Kafka topic payment.created',
            }));
        });

        await user.click(await screen.findByRole('button', { name: 'Применить к форме' }));
        expect((screen.getByLabelText('Key') as HTMLInputElement).value).toBe('KAFKA_EVENT');
        expect((screen.getByLabelText('Название') as HTMLInputElement).value).toBe('Kafka event');
    });

    it('rolls category back to a stored run snapshot', async () => {
        const user = userEvent.setup();
        const confirmSpy = vi.spyOn(window, 'confirm').mockReturnValue(true);
        vi.mocked(knowledgeApi.rollbackKnowledgeDecompositionCategory).mockResolvedValue({
            ...category,
            name: 'Snapshot API',
            description: 'snapshot',
        });

        render(<KnowledgeDecompositionCategoriesPage />);

        await screen.findByText(category.name);
        await user.click(screen.getByRole('button', { name: category.name }));
        await screen.findByText('Run run-1');
        await user.click(screen.getByRole('button', { name: 'Откатить' }));

        await waitFor(() => {
            expect(knowledgeApi.rollbackKnowledgeDecompositionCategory).toHaveBeenCalledWith('cat-api', {
                runId: 'run-1',
                specHash: 'snapshot-1',
            });
        });
        confirmSpy.mockRestore();
    });
});
