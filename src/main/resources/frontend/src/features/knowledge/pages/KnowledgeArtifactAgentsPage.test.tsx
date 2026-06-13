import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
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
    getArtifactAgentReadinessReport: vi.fn(),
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
    outputContract: {
        payloadSchema: {
            type: 'object',
            properties: {
                sourceSystem: {
                    type: 'string',
                    description: 'Система-источник данных',
                },
            },
            required: ['sourceSystem'],
        },
    },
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
    jsonSchema: {
        type: 'object',
        properties: {
            tableName: {
                type: 'string',
            },
            businessPurpose: {
                type: 'string',
            },
        },
        required: ['tableName', 'businessPurpose'],
    },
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
    skillSnapshot: [{ key: 'table-description-writer' }],
    validatorSnapshot: [{ key: 'required-fields-validator' }],
    contractSnapshot: {
        schemaVersion: '1.0.0',
        jsonSchema: contract.jsonSchema,
    },
    requestOptions: {
        llm: {
            provider: 'OPENAI',
            model: 'gpt-4.1-mini',
        },
    },
    status: 'FAILED',
    qualityStatus: null,
    qualityScore: null,
    errorMessage: 'LLM timeout',
    requestedBy: 'qa-lead',
    createdAt: '2026-06-07T10:00:00+03:00',
    updatedAt: '2026-06-07T10:01:00+03:00',
};

const featureFlags = [
    {
        key: 'artifact-agents.strict-json-schema',
        enabled: true,
        description: 'Использовать Responses API json_schema для генерации артефактов',
    },
    {
        key: 'artifact-agents.publish-gate',
        enabled: false,
        description: 'Требовать publish gate перед публикацией артефакта',
    },
];

const readinessReport = {
    generatedAt: '2026-06-12T10:00:00+03:00',
    summary: {
        totalTemplates: 1,
        readyTemplates: 0,
        warningTemplates: 1,
        blockedTemplates: 0,
        missingContractSchemas: 0,
        missingSkillOutputContracts: 0,
        missingBlockingValidators: 0,
        missingDraftGates: 0,
        missingReviewGates: 1,
        missingPublishGates: 1,
        strictSchemaTemplates: 1,
    },
    templates: [
        {
            templateId: 'template-1',
            templateKey: 'table-description-page',
            templateName: template.name,
            artifactType: 'TABLE_DESCRIPTION_PAGE',
            status: 'WARNING',
            score: 90,
            strictSchemaReady: true,
            responseFormat: 'json_schema',
            contractFieldCount: 2,
            selectedSkillCount: 1,
            skillsWithOutputContract: 1,
            selectedValidatorCount: 1,
            blockingValidatorCount: 1,
            draftGateCount: 1,
            reviewGateCount: 0,
            publishGateCount: 0,
            issues: [],
            warnings: ['Template has no explicit review gate checks.'],
        },
    ],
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
    vi.mocked(knowledgeApi.getArtifactAgentReadinessReport).mockResolvedValue({
        generatedAt: '2026-06-12T10:00:00+03:00',
        summary: {
            totalTemplates: templates.length,
            readyTemplates: templates.length,
            warningTemplates: 0,
            blockedTemplates: 0,
            missingContractSchemas: 0,
            missingSkillOutputContracts: 0,
            missingBlockingValidators: 0,
            missingDraftGates: 0,
            missingReviewGates: 0,
            missingPublishGates: 0,
            strictSchemaTemplates: templates.length,
        },
        templates: templates.map(item => ({
            templateId: item.id,
            templateKey: item.key,
            templateName: item.name,
            artifactType: item.artifactType,
            status: 'READY',
            score: 100,
            strictSchemaReady: true,
            responseFormat: 'json_schema',
            contractFieldCount: 2,
            selectedSkillCount: 1,
            skillsWithOutputContract: 1,
            selectedValidatorCount: 1,
            blockingValidatorCount: 1,
            draftGateCount: 1,
            reviewGateCount: 1,
            publishGateCount: 1,
            issues: [],
            warnings: [],
        })),
    });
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
    vi.mocked(knowledgeApi.getArtifactAgentReadinessReport).mockResolvedValue(readinessReport);
    vi.mocked(knowledgeApi.getArtifactAgentSkills).mockResolvedValue([skill]);
    vi.mocked(knowledgeApi.getArtifactAgentSkillVersions).mockResolvedValue(versions);
    vi.mocked(knowledgeApi.getArtifactAgentValidators).mockResolvedValue([validator]);
    vi.mocked(knowledgeApi.getArtifactAgentContracts).mockResolvedValue([contract]);
    vi.mocked(knowledgeApi.getArtifactAgentFeatureFlags).mockResolvedValue([]);
    vi.mocked(knowledgeApi.getArtifactAgentRuns).mockResolvedValue([]);
    vi.mocked(knowledgeApi.updateArtifactAgentTemplate).mockResolvedValue(template);
};

describe('KnowledgeArtifactAgentsPage', () => {
    beforeEach(() => {
        window.history.replaceState({}, '', '/knowledge/artifact-agents');
    });

    afterEach(() => {
        cleanup();
        vi.clearAllMocks();
    });

    it('показывает историю ранее выполненных запусков артефактного агента', async () => {
        const user = userEvent.setup();
        setupCatalog();
        vi.mocked(knowledgeApi.getArtifactAgentRuns).mockResolvedValue([artifactRun]);

        render(<KnowledgeArtifactAgentsPage />);

        await user.click(await screen.findByRole('tab', { name: /История запусков/ }));
        expect(await screen.findByRole('heading', { name: /История запусков/ })).toBeTruthy();
        expect(await screen.findByText('Ошибка')).toBeTruthy();
        expect(screen.getByText('run-history-1')).toBeTruthy();
        expect(screen.getByText('Payments table')).toBeTruthy();
        expect(screen.getByText('LLM timeout')).toBeTruthy();
        const runCard = screen.getByText('run-history-1').closest('article');
        expect(runCard?.textContent).toContain('Provider OPENAI');
        expect(runCard?.textContent).toContain('Model gpt-4.1-mini');
        expect(runCard?.textContent).toContain('Mode json_schema strict');
        expect(runCard?.textContent).toContain('Contract 1.0.0');
        expect(runCard?.textContent).toContain('Skills 1');
        expect(runCard?.textContent).toContain('Checks 1');
        expect(knowledgeApi.getArtifactAgentRuns).toHaveBeenCalledWith(undefined, 30);
    });

    it('persists the selected page tab in the URL and restores it after reload', async () => {
        const user = userEvent.setup();
        window.history.replaceState({}, '', '/knowledge/artifact-agents?codex-cache-bust=test');
        setupCatalog();

        render(<KnowledgeArtifactAgentsPage />);

        await screen.findByDisplayValue(template.name);
        await user.click(await screen.findByRole('tab', { name: /Статистика/ }));

        const params = new URLSearchParams(window.location.search);
        expect(params.get('tab')).toBe('statistics');
        expect(params.get('codex-cache-bust')).toBe('test');

        cleanup();
        setupCatalog();
        render(<KnowledgeArtifactAgentsPage />);

        expect(await screen.findByText('Safety/readiness')).toBeTruthy();
        expect((await screen.findByRole('tab', { name: /Статистика/ })).getAttribute('aria-selected')).toBe('true');
    });

    it('separates templates, skills and validators into dedicated page tabs', async () => {
        const user = userEvent.setup();
        setupCatalog();

        render(<KnowledgeArtifactAgentsPage />);

        expect((await screen.findByRole('tab', { name: /Шаблоны/ })).getAttribute('aria-selected')).toBe('true');
        expect(await screen.findByRole('heading', { name: /Шаблоны/ })).toBeTruthy();
        expect(screen.queryByRole('heading', { name: /Навыки/ })).toBeNull();
        expect(screen.queryByRole('heading', { name: /Проверки/ })).toBeNull();

        await user.click(await screen.findByRole('tab', { name: /Навыки/ }));
        expect(await screen.findByRole('heading', { name: /Навыки/ })).toBeTruthy();
        expect(await screen.findByRole('heading', { name: 'Навык' })).toBeTruthy();
        expect(screen.queryByRole('heading', { name: /Шаблоны/ })).toBeNull();
        expect(new URLSearchParams(window.location.search).get('tab')).toBe('skills');

        await user.click(await screen.findByRole('tab', { name: /Проверки/ }));
        expect(await screen.findByRole('heading', { name: /Проверки/ })).toBeTruthy();
        expect(await screen.findByRole('heading', { name: 'Проверка' })).toBeTruthy();
        expect(screen.queryByRole('heading', { name: /Навыки/ })).toBeNull();
        expect(new URLSearchParams(window.location.search).get('tab')).toBe('validators');
    });

    it('shows OpenAI readiness, strict schema preview and quality gate for the selected template', async () => {
        const user = userEvent.setup();
        setupCatalog();

        render(<KnowledgeArtifactAgentsPage />);

        await screen.findByDisplayValue(template.name);

        expect(screen.queryByText('Safety/readiness')).toBeNull();
        expect(screen.getByText('OpenAI-readiness')).toBeTruthy();
        expect(screen.getAllByText('json_schema strict').length).toBeGreaterThan(0);
        expect(screen.getAllByText('Quality gate').length).toBeGreaterThan(0);
        expect(screen.getByText('DRAFT_PREVIEW')).toBeTruthy();
        expect(screen.getByText('BLOCKING')).toBeTruthy();
        expect(screen.getByText('payload schema')).toBeTruthy();
        expect(screen.getByText((content, element) => (
            element?.tagName.toLowerCase() === 'pre'
            && content.includes('"payload"')
            && content.includes('"sourceSystem"')
            && content.includes('"additionalProperties": false')
        ))).toBeTruthy();

        await user.click(await screen.findByRole('tab', { name: /Статистика/ }));

        expect(await screen.findByText('Safety/readiness')).toBeTruthy();
        expect(screen.getByText('Review gates')).toBeTruthy();
        expect(screen.getAllByText('0/1').length).toBeGreaterThan(0);
        expect(screen.getAllByText('WARNING / 90').length).toBeGreaterThan(0);
    });

    it('shows rollout flags inside the template workspace instead of a separate side pane', async () => {
        setupCatalog();
        vi.mocked(knowledgeApi.getArtifactAgentFeatureFlags).mockResolvedValue(featureFlags);

        render(<KnowledgeArtifactAgentsPage />);

        const rolloutTitle = await screen.findByText('Выкатка');
        const rolloutPanel = rolloutTitle.closest('section');

        expect(rolloutPanel?.textContent).toContain('1/2 включено');
        expect(rolloutPanel?.textContent).toContain('artifact-agents.strict-json-schema');
        expect(rolloutPanel?.textContent).toContain('Responses API json_schema');
        expect(rolloutPanel?.textContent).toContain('artifact-agents.publish-gate');
    });

    it('не показывает глобальную ошибку, если endpoint истории запусков недоступен', async () => {
        const user = userEvent.setup();
        setupCatalog();
        vi.mocked(knowledgeApi.getArtifactAgentRuns).mockRejectedValue(
            Object.assign(new Error('Ошибка HTTP при запросе /knowledge/artifact-agent/runs?limit=30'), { status: 404 }),
        );

        render(<KnowledgeArtifactAgentsPage />);

        await user.click(await screen.findByRole('tab', { name: /История запусков/ }));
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
        vi.mocked(knowledgeApi.getArtifactAgentReadinessReport).mockResolvedValue(readinessReport);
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

        await user.click(await screen.findByRole('tab', { name: /Навыки/ }));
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

        await user.click(await screen.findByRole('tab', { name: /Навыки/ }));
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

        await user.click(await screen.findByRole('tab', { name: /Навыки/ }));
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
        expect(screen.queryByText('Активные шаблоны')).toBeNull();

        await user.click(await screen.findByRole('tab', { name: /Статистика/ }));
        expect(screen.getByText('Активные шаблоны')).toBeTruthy();
        expect(screen.getByText('Стабильные навыки')).toBeTruthy();
        expect(screen.getByText('Блокирующие проверки')).toBeTruthy();

        await user.click(await screen.findByRole('tab', { name: /Шаблоны/ }));
        await user.type(screen.getByLabelText('Поиск по каталогу'), 'coverage');

        await waitFor(() => {
            expect(screen.getByRole('button', { name: `${templates[23].name} ${templates[23].artifactType}` })).toBeTruthy();
        });
        expect(screen.queryByRole('button', { name: `${templates[0].name} ${templates[0].artifactType}` })).toBeNull();
    });
});
