import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { KnowledgeDecompositionProfilesPage } from './KnowledgeDecompositionProfilesPage';
import * as knowledgeApi from '../api/knowledgeApi';

vi.mock('react-hot-toast', () => ({
    default: {
        success: vi.fn(),
        error: vi.fn(),
    },
}));

vi.mock('../api/knowledgeApi', () => ({
    getKnowledgeDecompositionProfiles: vi.fn(),
    getKnowledgeDecompositionProfileVersions: vi.fn(),
    updateKnowledgeDecompositionProfile: vi.fn(),
    createKnowledgeDecompositionProfileVersion: vi.fn(),
    publishKnowledgeDecompositionProfileVersion: vi.fn(),
    cloneKnowledgeDecompositionProfile: vi.fn(),
    createKnowledgeDecompositionProfile: vi.fn(),
    deleteKnowledgeDecompositionProfile: vi.fn(),
}));

const profile = {
    id: 'profile-1',
    name: 'Продуктовая декомпозиция',
    description: 'Основной профиль',
    domain: 'Аналитика',
    status: 'ACTIVE' as const,
    publishedVersionId: 'version-1',
    publishedVersion: {
        id: 'version-1',
        profileId: 'profile-1',
        version: 1,
        status: 'ACTIVE' as const,
        config: {
            granularity: 'HYBRID',
            qualityGates: { minCoverageScore: 0.85 },
        },
    },
};

const versions = [
    profile.publishedVersion,
    {
        id: 'version-2',
        profileId: 'profile-1',
        version: 2,
        status: 'DRAFT' as const,
        config: {
            granularity: 'ATOMIC',
            qualityGates: { minCoverageScore: 0.92 },
        },
    },
];

const strictTemplateProfile = {
    ...profile,
    id: 'profile-strict',
    name: 'Строгий контроль качества',
    domain: 'QA',
    publishedVersionId: 'version-strict',
    publishedVersion: {
        id: 'version-strict',
        profileId: 'profile-strict',
        version: 1,
        status: 'ACTIVE' as const,
        config: {
            granularity: 'HYBRID',
            qualityGates: {
                minCoverageScore: 0.92,
                failOnBlockingOpenQuestions: true,
            },
        },
    },
};

describe('KnowledgeDecompositionProfilesPage', () => {
    afterEach(() => {
        cleanup();
        vi.clearAllMocks();
    });

    it('редактирует метаданные и создает версию профиля из шаблона', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.getKnowledgeDecompositionProfiles).mockResolvedValue([profile, strictTemplateProfile]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionProfileVersions).mockResolvedValue(versions);
        vi.mocked(knowledgeApi.updateKnowledgeDecompositionProfile).mockResolvedValue({
            ...profile,
            name: 'Продуктовая декомпозиция 2',
        });
        vi.mocked(knowledgeApi.createKnowledgeDecompositionProfileVersion).mockResolvedValue({
            ...profile,
            publishedVersion: versions[1],
            publishedVersionId: 'version-2',
        });

        render(<KnowledgeDecompositionProfilesPage />);

        await screen.findByDisplayValue('Продуктовая декомпозиция');
        await user.clear(screen.getByLabelText('Название'));
        await user.type(screen.getByLabelText('Название'), 'Продуктовая декомпозиция 2');
        await user.click(screen.getByRole('button', { name: 'Сохранить профиль' }));

        await waitFor(() => {
            expect(knowledgeApi.updateKnowledgeDecompositionProfile).toHaveBeenCalledWith(
                'profile-1',
                expect.objectContaining({ name: 'Продуктовая декомпозиция 2' }),
            );
        });

        await user.click(screen.getByRole('button', { name: 'Применить шаблон Строгий контроль качества' }));
        await user.click(screen.getByRole('button', { name: 'Создать и опубликовать' }));

        await waitFor(() => {
            expect(knowledgeApi.createKnowledgeDecompositionProfileVersion).toHaveBeenCalledWith(
                'profile-1',
                expect.objectContaining({
                    publish: true,
                    config: expect.objectContaining({
                        qualityGates: expect.objectContaining({
                            minCoverageScore: 0.92,
                            failOnBlockingOpenQuestions: true,
                        }),
                    }),
                }),
            );
        });
    });

    it('блокирует создание версии при невалидном JSON конфигурации', async () => {
        const user = userEvent.setup();
        vi.mocked(knowledgeApi.getKnowledgeDecompositionProfiles).mockResolvedValue([profile]);
        vi.mocked(knowledgeApi.getKnowledgeDecompositionProfileVersions).mockResolvedValue(versions);

        render(<KnowledgeDecompositionProfilesPage />);

        await screen.findByDisplayValue('Продуктовая декомпозиция');
        const configEditor = screen.getByLabelText('Конфигурация новой версии');
        fireEvent.change(configEditor, { target: { value: '{' } });
        await user.click(screen.getByRole('button', { name: 'Создать черновик' }));

        expect(await screen.findByText('JSON конфигурации невалиден')).toBeTruthy();
        expect(knowledgeApi.createKnowledgeDecompositionProfileVersion).not.toHaveBeenCalled();
    });
});
