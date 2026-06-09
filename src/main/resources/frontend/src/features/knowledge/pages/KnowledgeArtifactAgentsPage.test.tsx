import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import toast from 'react-hot-toast';
import { KnowledgeArtifactAgentsPage } from './KnowledgeArtifactAgentsPage';
import * as knowledgeApi from '../api/knowledgeApi';

vi.mock('react-hot-toast', () => ({
    default: {
        success: vi.fn(),
        error: vi.fn(),
    },
}));

vi.mock('../../../hooks/useRouter', () => ({
    useRouter: () => ({
        navigate: vi.fn(),
        pathname: '/knowledge/artifact-agents',
        search: '',
        sessionId: null,
    }),
}));

vi.mock('../api/knowledgeApi', () => ({
    getArtifactAgentTemplates: vi.fn(),
    createArtifactAgentTemplate: vi.fn(),
    updateArtifactAgentTemplate: vi.fn(),
    getArtifactAgentSkills: vi.fn(),
    getArtifactAgentSkillVersions: vi.fn(),
    getArtifactAgentSkillVersionReport: vi.fn(),
    createArtifactAgentSkill: vi.fn(),
    updateArtifactAgentSkill: vi.fn(),
    disableArtifactAgentSkill: vi.fn(),
    getArtifactAgentValidators: vi.fn(),
    createArtifactAgentValidator: vi.fn(),
    updateArtifactAgentValidator: vi.fn(),
    disableArtifactAgentValidator: vi.fn(),
    getArtifactAgentContracts: vi.fn(),
    getArtifactAgentFeatureFlags: vi.fn(),
    updateArtifactAgentFeatureFlag: vi.fn(),
    getArtifactAgentRuns: vi.fn(),
}));

const template = {
    id: 'template-1',
    key: 'table-description-page',
    name: 'Страница описания таблицы',
    description: 'Создает markdown-описание',
    artifactType: 'TABLE_DESCRIPTION_PAGE',
    artifactContractId: 'contract-1',
    inputPolicy: {
        sourceTypes: ['PAGE'],
        preferredFragmentTypes: ['DATA_CONTRACT'],
        decompositionConfig: {
            schema: 'knowledge-decomposition-config/v1',
            agents: {
                documentStructureAnalyst: true,
                sectionBoundaryDetector: false,
            },
        },
    },
    reviewPolicy: { requiresApproval: true },
    publishPolicy: { target: 'KNOWLEDGE_PAGE' },
    enabled: true,
};

const skill = {
    id: 'skill-1',
    key: 'table-description-writer',
    name: 'Автор описания таблицы',
    description: 'Пишет описание',
    skillType: 'FORMATION',
    inputContract: {},
    outputContract: {},
    status: 'STABLE',
    latestVersion: {
        id: 'skill-version-2',
        skillId: 'skill-1',
        version: '2.0.0',
        instruction: 'Новая инструкция навыка',
        examples: [{ input: 'table' }],
        tests: [{ name: 'golden' }],
        changelog: 'Уточнены формулировки.',
        status: 'STABLE',
    },
};

const versions = [
    skill.latestVersion,
    {
        id: 'skill-version-1',
        skillId: 'skill-1',
        version: '1.0.0',
        instruction: 'Старая инструкция навыка',
        examples: [],
        tests: [],
        changelog: 'Начальная версия.',
        status: 'STABLE',
    },
];

const skillVersionReport = {
    skillId: 'skill-1',
    fromVersionId: 'skill-version-1',
    toVersionId: 'skill-version-2',
    fromVersion: '1.0.0',
    toVersion: '2.0.0',
    instructionChanged: true,
    examplesChanged: true,
    testsChanged: false,
    statusChanged: false,
    changelogChanged: true,
    changeCategories: ['instruction', 'examples'],
    summary: {
        changedFieldCount: 3,
    },
};

const validator = {
    id: 'validator-1',
    key: 'required-fields-validator',
    name: 'Обязательные поля',
    validatorType: 'SCHEMA',
    severity: 'HIGH',
    blocking: true,
    ruleConfig: {},
    inputContract: {},
    status: 'STABLE',
};

const unboundSkill = {
    ...skill,
    id: 'skill-2',
    key: 'source-citation-builder',
    name: 'Построение ссылок на источники',
    latestVersion: {
        ...skill.latestVersion,
        id: 'skill-version-3',
        skillId: 'skill-2',
    },
};

const unboundValidator = {
    ...validator,
    id: 'validator-2',
    key: 'citation-coverage-validator',
    name: 'Покрытие ссылок',
};

const contract = {
    id: 'contract-1',
    artifactType: 'TABLE_DESCRIPTION_PAGE',
    schemaVersion: '1.0.0',
    status: 'STABLE',
};

const artifactRun = {
    id: 'run-history-1',
    templateId: 'template-1',
    artifactType: 'TABLE_DESCRIPTION_PAGE',
    sourceRefs: [
        {
            type: 'PAGE',
            id: 'page-1',
            title: 'Payments table',
        },
    ],
    status: 'FAILED',
    qualityStatus: null,
    qualityScore: null,
    errorMessage: 'LLM timeout',
    requestedBy: 'qa-lead',
    createdAt: '2026-06-07T10:00:00+03:00',
    updatedAt: '2026-06-07T10:01:00+03:00',
};

const artifactTemplateTypes = [
    'API_PAGE',
    'VERSION_DIFF_PAGE',
    'SECTION_BOUNDARIES_PAGE',
    'DEDUPLICATION_PAGE',
    'DOMAIN_ENTITIES_PAGE',
    'DEPENDENCIES_PAGE',
    'INTEGRATION_FLOWS_PAGE',
    'RULE_CLASSIFICATION_PAGE',
    'GENERATION_CONTEXT_PAGE',
    'DATA_CONTRACTS_PAGE',
    'CONFIGURATIONS_PAGE',
    'TITLES_PAGE',
    'TABLE_OF_CONTENTS_PAGE',
    'OPEN_QUESTIONS_PAGE',
    'OVERLAPS_PAGE',
    'REVIEW_ASSISTANT_PAGE',
    'PROCESSES_PAGE',
    'REGRESSION_IMPACT_PAGE',
    'EVENTS_PAGE',
    'CONSISTENCY_AUDIT_PAGE',
    'TABLE_DESCRIPTION_PAGE',
    'TESTABILITY_PAGE',
    'RISK_PRIORITY_PAGE',
    'COVERAGE_PAGE',
    'TEST_DATA_PAGE',
    'REQUIREMENTS_PAGE',
    'CITATION_AUDIT_PAGE',
    'LANGUAGE_DOMAIN_PAGE',
];

const setupFullArtifactAgentCatalog = () => {
    const skills = artifactTemplateTypes.map((artifactType, index) => ({
        ...skill,
        id: `skill-${index + 1}`,
        key: `skill-${artifactType.toLowerCase().replaceAll('_', '-')}`,
        name: `Skill ${index + 1} ${artifactType}`,
        latestVersion: {
            ...skill.latestVersion,
            id: `skill-version-${index + 1}`,
            skillId: `skill-${index + 1}`,
        },
    }));
    const validators = artifactTemplateTypes.map((artifactType, index) => ({
        ...validator,
        id: `validator-${index + 1}`,
        key: `validator-${artifactType.toLowerCase().replaceAll('_', '-')}`,
        name: `Validator ${index + 1} ${artifactType}`,
    }));
    const contracts = artifactTemplateTypes.map((artifactType, index) => ({
        ...contract,
        id: `contract-${index + 1}`,
        artifactType,
    }));
    const templates = artifactTemplateTypes.map((artifactType, index) => ({
        ...template,
        id: `template-${index + 1}`,
        key: `template-${artifactType.toLowerCase().replaceAll('_', '-')}`,
        name: `Agent ${index + 1} ${artifactType}`,
        artifactType,
        artifactContractId: contracts[index].id,
        skillKeys: [skills[index].key],
        validatorKeys: [validators[index].key],
    }));

    vi.mocked(knowledgeApi.getArtifactAgentTemplates).mockResolvedValue(templates);
    vi.mocked(knowledgeApi.getArtifactAgentSkills).mockResolvedValue(skills);
    vi.mocked(knowledgeApi.getArtifactAgentSkillVersions).mockResolvedValue([]);
    vi.mocked(knowledgeApi.getArtifactAgentValidators).mockResolvedValue(validators);
    vi.mocked(knowledgeApi.getArtifactAgentContracts).mockResolvedValue(contracts);
    vi.mocked(knowledgeApi.getArtifactAgentFeatureFlags).mockResolvedValue([]);
    vi.mocked(knowledgeApi.getArtifactAgentRuns).mockResolvedValue([]);

    return { templates, skills, validators };
};

const setupCatalog = () => {
    vi.mocked(knowledgeApi.getArtifactAgentTemplates).mockResolvedValue([template]);
    vi.mocked(knowledgeApi.getArtifactAgentSkills).mockResolvedValue([skill]);
    vi.mocked(knowledgeApi.getArtifactAgentSkillVersions).mockResolvedValue(versions);
    vi.mocked(knowledgeApi.getArtifactAgentValidators).mockResolvedValue([validator]);
    vi.mocked(knowledgeApi.getArtifactAgentContracts).mockResolvedValue([contract]);
    vi.mocked(knowledgeApi.getArtifactAgentFeatureFlags).mockResolvedValue([]);
    vi.mocked(knowledgeApi.getArtifactAgentRuns).mockResolvedValue([]);
    vi.mocked(knowledgeApi.updateArtifactAgentTemplate).mockResolvedValue(template);
};

describe('KnowledgeArtifactAgentsPage', () => {
    afterEach(() => {
        cleanup();
        vi.clearAllMocks();
    });

    it('показывает историю ранее выполненных запусков артефактного агента', async () => {
        setupCatalog();
        vi.mocked(knowledgeApi.getArtifactAgentRuns).mockResolvedValue([artifactRun]);

        render(<KnowledgeArtifactAgentsPage />);

        expect(await screen.findByText('История запусков')).toBeTruthy();
        expect(await screen.findByText('Ошибка')).toBeTruthy();
        expect(screen.getByText('run-history-1')).toBeTruthy();
        expect(screen.getByText('Payments table')).toBeTruthy();
        expect(screen.getByText('LLM timeout')).toBeTruthy();
        expect(knowledgeApi.getArtifactAgentRuns).toHaveBeenCalledWith(undefined, 30);
    });

    it('не показывает глобальную ошибку, если endpoint истории запусков недоступен', async () => {
        setupCatalog();
        vi.mocked(knowledgeApi.getArtifactAgentRuns).mockRejectedValue(
            Object.assign(new Error('Ошибка HTTP при запросе /knowledge/artifact-agent/runs?limit=30'), { status: 404 }),
        );

        render(<KnowledgeArtifactAgentsPage />);

        expect(await screen.findByText('Запусков пока нет.')).toBeTruthy();
        expect(toast.error).not.toHaveBeenCalledWith(
            'Ошибка HTTP при запросе /knowledge/artifact-agent/runs?limit=30',
        );
    });

    it('подсвечивает конкретное JSON-поле шаблона и не сохраняет невалидный JSON', async () => {
        const user = userEvent.setup();
        setupCatalog();

        render(<KnowledgeArtifactAgentsPage />);

        const inputPolicy = await screen.findByLabelText('Политика входных данных JSON');
        fireEvent.change(inputPolicy, { target: { value: '{' } });
        await user.click(screen.getByRole('button', { name: 'Сохранить шаблон' }));

        expect(await screen.findByText('Политика входных данных: некорректный JSON.')).toBeTruthy();
        expect(knowledgeApi.updateArtifactAgentTemplate).not.toHaveBeenCalled();
    });

    it('сохраняет выбор источников из быстрых контролов в inputPolicy', async () => {
        const user = userEvent.setup();
        setupCatalog();

        render(<KnowledgeArtifactAgentsPage />);

        await screen.findByDisplayValue('Страница описания таблицы');
        await user.click(screen.getByLabelText('Файл'));
        await user.click(screen.getByRole('button', { name: 'Сохранить шаблон' }));

        await waitFor(() => {
            expect(knowledgeApi.updateArtifactAgentTemplate).toHaveBeenCalledWith(
                'template-1',
                expect.objectContaining({
                    inputPolicy: expect.objectContaining({
                        sourceTypes: expect.arrayContaining(['PAGE', 'FILE']),
                    }),
                }),
            );
        });
    });

    it('сохраняет только навыки и проверки, привязанные к выбранному шаблону', async () => {
        const user = userEvent.setup();
        const boundTemplate = {
            ...template,
            skillKeys: [skill.key],
            validatorKeys: [validator.key],
        };
        vi.mocked(knowledgeApi.getArtifactAgentTemplates).mockResolvedValue([boundTemplate]);
        vi.mocked(knowledgeApi.getArtifactAgentSkills).mockResolvedValue([skill, unboundSkill]);
        vi.mocked(knowledgeApi.getArtifactAgentSkillVersions).mockResolvedValue(versions);
        vi.mocked(knowledgeApi.getArtifactAgentValidators).mockResolvedValue([validator, unboundValidator]);
        vi.mocked(knowledgeApi.getArtifactAgentContracts).mockResolvedValue([contract]);
        vi.mocked(knowledgeApi.getArtifactAgentFeatureFlags).mockResolvedValue([]);
        vi.mocked(knowledgeApi.getArtifactAgentRuns).mockResolvedValue([]);
        vi.mocked(knowledgeApi.updateArtifactAgentTemplate).mockResolvedValue(boundTemplate);

        render(<KnowledgeArtifactAgentsPage />);

        await screen.findByDisplayValue('Страница описания таблицы');
        await user.click(screen.getByRole('button', { name: 'Сохранить шаблон' }));

        await waitFor(() => {
            expect(knowledgeApi.updateArtifactAgentTemplate).toHaveBeenCalledWith(
                'template-1',
                expect.objectContaining({
                    skillKeys: [skill.key],
                    validatorKeys: [validator.key],
                }),
            );
        });
    });

    it('показывает версии навыка и открывает выбранную версию в редакторе', async () => {
        const user = userEvent.setup();
        setupCatalog();

        render(<KnowledgeArtifactAgentsPage />);

        await user.click(await screen.findByRole('button', { name: /Автор описания таблицы/ }));
        await user.click(await screen.findByRole('button', { name: /v1\.0\.0/ }));

        expect((screen.getByLabelText('Инструкция') as HTMLTextAreaElement).value).toBe('Старая инструкция навыка');
        expect((screen.getByLabelText('Журнал изменений') as HTMLTextAreaElement).value).toBe('Начальная версия.');
    });

    it('строит отчет по изменениям между версиями навыка', async () => {
        const user = userEvent.setup();
        setupCatalog();
        vi.mocked(knowledgeApi.getArtifactAgentSkillVersionReport).mockResolvedValue(skillVersionReport);

        render(<KnowledgeArtifactAgentsPage />);

        await user.click(await screen.findByRole('button', { name: /Автор описания таблицы/ }));
        await user.click(await screen.findByRole('button', { name: 'Сравнить версии' }));

        await waitFor(() => {
            expect(knowledgeApi.getArtifactAgentSkillVersionReport).toHaveBeenCalledWith('skill-1', '1.0.0', '2.0.0');
        });
        expect(await screen.findByText('v1.0.0 → v2.0.0')).toBeTruthy();
        expect(screen.getByText('Инструкция: изменено')).toBeTruthy();
        expect(screen.getByText('Тесты: без изменений')).toBeTruthy();
    });

    it('показывает недоступное сравнение версий навыка при одной версии', async () => {
        const user = userEvent.setup();
        setupCatalog();
        vi.mocked(knowledgeApi.getArtifactAgentSkillVersions).mockResolvedValue([skill.latestVersion]);

        render(<KnowledgeArtifactAgentsPage />);

        await user.click(await screen.findByRole('button', { name: /Автор описания таблицы/ }));

        const compareButton = await screen.findByRole('button', { name: 'Сравнить версии' });
        expect((compareButton as HTMLButtonElement).disabled).toBe(true);
        expect(screen.getByText('Для сравнения нужна минимум две версии навыка.')).toBeTruthy();
        expect(knowledgeApi.getArtifactAgentSkillVersionReport).not.toHaveBeenCalled();
    });

    it('opens every artifact agent template and shows only its bound skills and validators', async () => {
        const { templates, skills, validators } = setupFullArtifactAgentCatalog();

        render(<KnowledgeArtifactAgentsPage />);

        await screen.findByDisplayValue(templates[0].name);

        for (const [index, currentTemplate] of templates.entries()) {
            fireEvent.click(screen.getByRole('button', { name: `${currentTemplate.name} ${currentTemplate.artifactType}` }));

            expect(screen.getByDisplayValue(currentTemplate.name)).toBeTruthy();
            expect(screen.getByDisplayValue(currentTemplate.artifactType)).toBeTruthy();
            expect((screen.getByLabelText(skills[index].name) as HTMLInputElement).checked).toBe(true);
            expect((screen.getByLabelText(validators[index].name) as HTMLInputElement).checked).toBe(true);

            const nextIndex = (index + 1) % templates.length;
            expect((screen.getByLabelText(skills[nextIndex].name) as HTMLInputElement).checked).toBe(nextIndex === index);
            expect((screen.getByLabelText(validators[nextIndex].name) as HTMLInputElement).checked).toBe(nextIndex === index);
        }
    });

    it('filters long artifact agent catalog and shows operator summary', async () => {
        const user = userEvent.setup();
        const { templates } = setupFullArtifactAgentCatalog();

        render(<KnowledgeArtifactAgentsPage />);

        await screen.findByDisplayValue(templates[0].name);
        expect(screen.getByText('Активные шаблоны')).toBeTruthy();
        expect(screen.getByText('Стабильные навыки')).toBeTruthy();
        expect(screen.getByText('Блокирующие проверки')).toBeTruthy();

        await user.type(screen.getByLabelText('Поиск по каталогу'), 'coverage');

        await waitFor(() => {
            expect(screen.getByRole('button', { name: `${templates[23].name} ${templates[23].artifactType}` })).toBeTruthy();
        });
        expect(screen.queryByRole('button', { name: `${templates[0].name} ${templates[0].artifactType}` })).toBeNull();
    });
});
