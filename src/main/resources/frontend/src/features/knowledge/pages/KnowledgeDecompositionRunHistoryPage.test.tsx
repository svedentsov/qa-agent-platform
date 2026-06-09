import { cleanup, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { KnowledgeDecompositionRunHistoryPage } from './KnowledgeDecompositionRunHistoryPage';
import * as knowledgeApi from '../api/knowledgeApi';

vi.mock('react-hot-toast', () => ({
    default: {
        success: vi.fn(),
        error: vi.fn(),
    },
}));

vi.mock('../api/knowledgeApi', () => ({
    getKnowledgeDecompositionRuns: vi.fn(),
    cancelKnowledgeDecompositionRun: vi.fn(),
    exportKnowledgeDecompositionRun: vi.fn(),
    compareKnowledgeDecompositionRuns: vi.fn(),
}));

const runs = [
    {
        id: 'run-1',
        sourceType: 'PAGE' as const,
        sourceId: 'page-1',
        status: 'RUNNING' as const,
        qualityStatus: 'PASS' as const,
        qualityScore: 0.9,
        totalFragments: 10,
        errorCount: 0,
        tokenInput: 100,
        tokenOutput: 50,
        llmCostEstimate: 0.01,
        createdAt: '2026-06-04T01:00:00Z',
    },
    {
        id: 'run-2',
        sourceType: 'PAGE' as const,
        sourceId: 'page-1',
        status: 'COMPLETED' as const,
        qualityStatus: 'REQUIRES_REVIEW' as const,
        qualityScore: 0.7,
        totalFragments: 8,
        errorCount: 0,
        tokenInput: 90,
        tokenOutput: 40,
        llmCostEstimate: 0.008,
        createdAt: '2026-06-04T00:50:00Z',
    },
];

describe('KnowledgeDecompositionRunHistoryPage', () => {
    beforeEach(() => {
        vi.stubGlobal('URL', {
            createObjectURL: vi.fn(() => 'blob:decomposition-export'),
            revokeObjectURL: vi.fn(),
        });
        vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    });

    afterEach(() => {
        cleanup();
        vi.clearAllMocks();
        vi.unstubAllGlobals();
    });

    it('cancels active runs, exports JSON and compares selected runs', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.getKnowledgeDecompositionRuns).mockResolvedValue(runs);
        vi.mocked(knowledgeApi.cancelKnowledgeDecompositionRun).mockResolvedValue({
            ...runs[0],
            status: 'CANCELLED' as const,
        });
        vi.mocked(knowledgeApi.exportKnowledgeDecompositionRun).mockResolvedValue({
            run: runs[0],
            quality: {
                qualityStatus: 'PASS',
                qualityScore: 0.9,
                totalFragments: 10,
                testModelSourceCount: 10,
                averageConfidence: 0.8,
                averageTestability: 0.8,
                averageRisk: 0.5,
                countsByType: {},
                warnings: [],
            },
            fragments: [],
            relations: [],
            events: [],
            exportMetadata: { schema: 'knowledge-decomposition-run-export/v1' },
        });
        vi.mocked(knowledgeApi.compareKnowledgeDecompositionRuns).mockResolvedValue({
            currentRunId: 'run-1',
            baselineRunId: 'run-2',
            currentFragmentCount: 10,
            baselineFragmentCount: 8,
            currentQualityScore: 0.9,
            baselineQualityScore: 0.7,
            qualityDelta: 0.2,
            addedCount: 2,
            removedCount: 0,
            changedCount: 1,
            unchangedCount: 7,
            added: [{ fragmentId: 'f-1', title: 'Новый API', fragmentType: 'API_CONTRACT', sourcePath: 'API', changeReason: 'Фрагмент появился' }],
            removed: [],
            changed: [],
            currentCountsByType: { API_CONTRACT: 3 },
            baselineCountsByType: { API_CONTRACT: 2 },
        });

        render(<KnowledgeDecompositionRunHistoryPage />);

        await screen.findByText('RUNNING · PASS');
        await user.click(screen.getByRole('button', { name: 'Отменить' }));

        await waitFor(() => {
            expect(knowledgeApi.cancelKnowledgeDecompositionRun).toHaveBeenCalledWith('run-1');
        });

        await user.click(screen.getByRole('button', { name: 'Экспорт JSON' }));
        await waitFor(() => {
            expect(knowledgeApi.exportKnowledgeDecompositionRun).toHaveBeenCalledWith('run-1');
        });

        await user.click(screen.getByRole('button', { name: 'Сравнить' }));
        await waitFor(() => {
            expect(knowledgeApi.compareKnowledgeDecompositionRuns).toHaveBeenCalledWith('run-1', 'run-2');
        });
        expect(await screen.findByText('Добавлено: 2')).toBeTruthy();
    });
});
