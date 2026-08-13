import {cleanup, fireEvent, screen, waitFor, within} from '@testing-library/react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {ConfirmationDialogHost} from '../../components/confirmation';
import {useUserStore} from '../../state/useUserStore';
import {useTestCasesStore} from '../tms/useTestCasesStore';
import {PushEvaluatorLibraryPage} from './PushEvaluatorLibraryPage';
import {PushEvaluatorLibraryWorkspace} from './PushEvaluatorLibraryWorkspace';
import {renderPushQualityTest} from './pushQualityTestHarness';
import evaluatorStyles from './PushEvaluatorLibraryWorkspace.module.css';

const mocks = vi.hoisted(() => ({
    listProjects: vi.fn(),
    listEvaluators: vi.fn(),
    getEvaluator: vi.fn(),
    getEvaluatorVersion: vi.fn(),
    getUsages: vi.fn(),
    getCapabilities: vi.fn(),
    getDefinition: vi.fn(),
    listExecutions: vi.fn(),
    getExecution: vi.fn(),
    createDefinition: vi.fn(),
    updateDefinition: vi.fn(),
    archiveDefinition: vi.fn(),
    activateDefinition: vi.fn(),
    restoreDefinition: vi.fn(),
    deleteDefinition: vi.fn(),
    listPromptVersions: vi.fn(),
    getPromptVersion: vi.fn(),
    createPromptVersion: vi.fn(),
    createInitialPromptVersion: vi.fn(),
    importTemplateVersion: vi.fn(),
    createIdempotencyKey: vi.fn(),
    listDictionaryVersions: vi.fn(),
    listTemplates: vi.fn(),
    getTemplate: vi.fn(),
    getTemplateVersion: vi.fn(),
    previewTemplate: vi.fn(),
    createTemplateVersion: vi.fn(),
    moveTemplateLabel: vi.fn(),
    activateTemplate: vi.fn(),
}));

vi.mock('./api', () => ({
    listPushEvaluationProjects: mocks.listProjects,
}));

vi.mock('./pushEvaluatorApi', () => ({
    listPushEvaluators: mocks.listEvaluators,
    getPushEvaluator: mocks.getEvaluator,
    getPushEvaluatorVersion: mocks.getEvaluatorVersion,
    getPushEvaluatorUsages: mocks.getUsages,
    getPushEvaluatorCapabilities: mocks.getCapabilities,
    getPushEvaluatorDefinition: mocks.getDefinition,
    listPushEvaluatorExecutions: mocks.listExecutions,
    getPushEvaluatorExecution: mocks.getExecution,
    createPushEvaluatorDefinition: mocks.createDefinition,
    updatePushEvaluatorDefinition: mocks.updateDefinition,
    archivePushEvaluatorDefinition: mocks.archiveDefinition,
    activatePushEvaluatorDefinition: mocks.activateDefinition,
    restorePushEvaluatorDefinition: mocks.restoreDefinition,
    deletePushEvaluatorDefinition: mocks.deleteDefinition,
    listPushEvaluatorPromptVersions: mocks.listPromptVersions,
    getPushEvaluatorPromptVersion: mocks.getPromptVersion,
    createPushEvaluatorPromptVersion: mocks.createPromptVersion,
    createInitialPushEvaluatorPromptVersion: mocks.createInitialPromptVersion,
    importPushEvaluatorTemplateVersion: mocks.importTemplateVersion,
    createPushEvaluatorIdempotencyKey: mocks.createIdempotencyKey,
}));

vi.mock('./pushEvaluatorTemplateApi', () => ({
    listPushEvaluatorTemplates: mocks.listTemplates,
    getPushEvaluatorTemplate: mocks.getTemplate,
    getPushEvaluatorTemplateVersion: mocks.getTemplateVersion,
    previewPushEvaluatorTemplate: mocks.previewTemplate,
    createPushEvaluatorTemplateVersion: mocks.createTemplateVersion,
    movePushEvaluatorTemplateLabel: mocks.moveTemplateLabel,
    activatePushEvaluatorTemplate: mocks.activateTemplate,
    createPushEvaluatorTemplateIdempotencyKey: (operation: string) => `template-${operation}`,
}));

vi.mock('./pushProfileApi', async (importOriginal) => ({
    ...await importOriginal<typeof import('./pushProfileApi')>(),
    listPushProjectDictionaryVersions: mocks.listDictionaryVersions,
}));

const projectId = '10000000-0000-0000-0000-000000000001';
const runtimeConfiguration = {
    configurationVersion: 'push-configurable-evaluator-runtime-v1' as const,
    mechanism: 'LLM' as const,
    inputs: [
        {name: 'title', source: 'TITLE' as const, required: true},
        {name: 'description', source: 'DESCRIPTION' as const, required: true},
        {name: 'locale', source: 'LOCALE' as const, required: true},
        {name: 'campaign_type', source: 'CAMPAIGN_TYPE' as const, required: false},
    ],
    output: {
        schemaVersion: 'configurable-evaluator-v1' as const,
        allowedOutcomes: [
            'COMPLIANT', 'MINOR_DEVIATION', 'MAJOR_DEVIATION',
            'VIOLATION', 'REVIEW', 'ABSTAIN',
        ],
        evidenceRequired: true,
    },
    failureAction: 'MARK_FAILED' as const,
};
const summary = {
    evaluatorCode: 'TOV_TITLE_LENGTH', familyCode: 'CUSTOM_FAMILY',
    definitionOwnership: 'PACKAGED', lifecycleState: 'ACTIVE',
    definitionRevision: 1,
    definitionEtag: '"push-evaluator-definition-TOV_TITLE_LENGTH-1"',
    label: 'Длина заголовка', description: 'Проверяет допустимую длину.',
    mechanisms: ['DETERMINISTIC'],
    resultContract: {
        valueKind: 'CATEGORICAL', direction: 'HIGHER_IS_BETTER',
        categories: ['COMPLIANT', 'VIOLATION'], specialStates: ['REVIEW'],
        outcomeMapping: 'BINARY_DETERMINISTIC_100_0',
        evidenceRequired: true, reasoningStored: false,
    },
    authority: 'DECISION_ELIGIBLE', applicability: 'ALWAYS',
    missingContextOutcome: 'NO_CONTEXT_REQUIRED', severity: 'LOW',
    referenceRequired: false,
    versionRef: {
        policyId: 'push-tov-policy-ru', policyVersion: 'push-tov-policy-ru-v1',
        policyDigest: 'a'.repeat(64), evaluatorCode: 'TOV_TITLE_LENGTH',
        definitionDigest: 'b'.repeat(64),
    },
    maintainer: 'EDITORIAL_POLICY_OWNER', sourceStatus: 'RULE_MAPPED',
    usageSummary: {
        available: true, publishedProfileCount: 1, activeDraftCount: 1,
        defaultProfileCount: 1, historicalPublishedProfileCount: 0,
        resolutionMode: 'EXPLICIT', reasonCode: 'AVAILABLE',
    },
    actions: [
        {code: 'VIEW_DETAIL', allowed: true, href: '#', reasonCode: 'AVAILABLE'},
    ],
};

const catalog = {
    contractVersion: 'push-evaluator-catalog-api-v1',
    catalogVersion: 'push-evaluator-catalog-ru-v1',
    projectId, locale: 'ru-RU', generatedAt: '2026-08-05T00:00:00Z',
    currentPolicyRef: {
        policyId: 'push-tov-policy-ru', policyVersion: 'push-tov-policy-ru-v1',
        policyDigest: 'a'.repeat(64), ruleCatalogDigest: 'c'.repeat(64),
    },
    total: 51, filteredTotal: 1, limit: 100, offset: 0, filters: {},
    facets: {
        families: [{value: 'CUSTOM_FAMILY', count: 1}],
        mechanisms: [{value: 'DETERMINISTIC', count: 1}],
        authorities: [{value: 'DECISION_ELIGIBLE', count: 1}],
        applicabilities: [{value: 'ALWAYS', count: 1}],
        sourceStatuses: [{value: 'RULE_MAPPED', count: 1}],
        lifecycleStates: [{value: 'ACTIVE', count: 1}],
    },
    items: [summary],
};

beforeEach(() => {
    vi.clearAllMocks();
    useUserStore.setState({
        user: null,
        status: 'anonymous',
        authIssue: null,
        isAuthenticated: false,
    });
    useTestCasesStore.getState().setSelectedProjectId(projectId);
    window.history.replaceState(
        {},
        '',
        `/ai-agent-testing/push-quality/evaluators?projectId=${projectId}`,
    );
    mocks.listProjects.mockResolvedValue([{id: projectId, name: 'Push project'}]);
    mocks.listEvaluators.mockResolvedValue(catalog);
    mocks.listTemplates.mockResolvedValue({
        contractVersion: 'push-evaluator-template-contract-v1',
        templates: [],
    });
    mocks.listPromptVersions.mockResolvedValue({
        resource: {
            contractVersion: 'push-evaluator-prompt-contract-v2',
            projectId,
            evaluatorCode: summary.evaluatorCode,
            definitionRevision: 1,
            versions: [],
        },
        etag: '"push-evaluator-TOV_TITLE_LENGTH-1"',
    });
    mocks.getTemplate.mockImplementation(async (evaluatorCode: string) => {
        const versionId = '62000000-0000-0000-0000-000000000002';
        return {
            etag: `"push-evaluator-template-${evaluatorCode}-4"`,
            resource: {
                contractVersion: 'push-evaluator-template-contract-v1',
                definition: {
                    evaluatorCode,
                    familyCode: summary.familyCode,
                    label: summary.label,
                    description: summary.description,
                    lifecycleState: 'ACTIVE',
                    definitionRevision: 4,
                    currentVersionId: versionId,
                    productionVersionId: versionId,
                    updatedAt: '2026-08-11T08:00:00Z',
                },
                versions: [{
                    versionId,
                    version: 2,
                    baseVersionId: null,
                    contentDigest: '8'.repeat(64),
                    promptDigest: '9'.repeat(64),
                    current: true,
                    production: true,
                    createdBy: 'template-editor',
                    createdAt: '2026-08-11T08:00:00Z',
                }],
            },
        };
    });
    mocks.getTemplateVersion.mockImplementation(async (
        evaluatorCode: string,
        versionId: string,
    ) => ({
        etag: `"push-evaluator-template-${evaluatorCode}-4"`,
        resource: {
            contractVersion: 'push-evaluator-template-contract-v1',
            evaluatorCode,
            familyCode: summary.familyCode,
            label: summary.label,
            description: summary.description,
            lifecycleState: 'ACTIVE',
            definitionRevision: 4,
            versionId,
            version: 2,
            baseVersionId: null,
            content: {
                contentVersion: 'push-evaluator-template-content-v2',
                objective: 'Проверить сообщение по явному правилу.',
                applicability: ['APPLICABLE'],
                violationCriteria: ['Найдено доказанное нарушение.'],
                compliantCriteria: ['Нарушение не найдено.'],
                exclusions: ['Не додумывать факты.'],
                exceptions: [],
                requiredContext: [],
                missingContextOutcome: 'NO_CONTEXT_REQUIRED',
                examples: [],
                rendererConfiguration: {
                    configurationVersion: 'push-evaluator-template-renderer-configuration-v1',
                    promptTemplate: '{{objective}}\n{{violationCriteria}}\n{{compliantCriteria}}',
                    listItemTemplate: '— {{item}}',
                    emptyListText: '— Нет.',
                    exampleTemplate: '{{kind}} {{title}} {{description}} {{context}} {{expectedOutcome}} {{reasonCodes}} {{evidence}}',
                    contextEntryTemplate: '{{key}}={{value}}',
                    evidenceTemplate: '{{field}}={{exactExcerpt}}',
                    missingContextDecisions: {
                        noContextRequired: 'Решить по сообщению',
                        notApplicable: 'COMPLIANT',
                        review: 'REVIEW',
                        reviewFactCheck: 'REVIEW',
                        deferred: 'REVIEW',
                    },
                },
            },
            compiledPrompt: 'Проверить сообщение по явному правилу.',
            contentDigest: '8'.repeat(64),
            promptDigest: '9'.repeat(64),
            modelConfiguration: {temperature: 0, maxOutputTokens: 512},
            runtimeConfiguration: {
                configurationVersion: 'push-configurable-evaluator-runtime-v1',
                mechanism: 'LLM',
                inputs: [
                    {name: 'title', source: 'TITLE', required: true},
                    {name: 'description', source: 'DESCRIPTION', required: true},
                ],
                output: {
                    schemaVersion: 'configurable-evaluator-v1',
                    allowedOutcomes: ['COMPLIANT', 'VIOLATION'],
                    evidenceRequired: true,
                },
                failureAction: 'MARK_FAILED',
            },
            lintIssues: [],
            current: true,
            production: true,
            createdBy: 'template-editor',
            createdAt: '2026-08-11T08:00:00Z',
        },
    }));
    mocks.previewTemplate.mockImplementation(async (_code: string, request: {
        content: unknown;
    }) => ({
        contractVersion: 'push-evaluator-template-contract-v1',
        content: request.content,
        compiledPrompt: 'Предпросмотр',
        contentDigest: 'a'.repeat(64),
        promptDigest: 'b'.repeat(64),
        lintIssues: [],
    }));
    mocks.getExecution.mockResolvedValue({
        contractVersion: 'push-evaluator-execution-history-v1',
        execution: null,
        rows: [],
        immutableSourceProjection: true,
        rawPushIncluded: false,
        providerPayloadIncluded: false,
        chainOfThoughtIncluded: false,
    });
    mocks.getCapabilities.mockResolvedValue({
        projectId, contractVersion: 'push-evaluator-catalog-api-v1',
        readOnly: false, operations: [],
    });
    mocks.getDefinition.mockImplementation((_project, code) => Promise.resolve({
        resource: {
            contractVersion: 'push-evaluator-definition-lifecycle-v1',
            projectId,
            evaluatorCode: code,
            familyCode: 'CUSTOM_FAMILY',
            ownership: 'PACKAGED',
            lifecycleState: 'ACTIVE',
            restoreState: null,
            label: code === summary.evaluatorCode ? summary.label : 'Проверка',
            description: 'Описание проверки.',
            definitionRevision: 1,
            etag: `"push-evaluator-definition-${code}-1"`,
            deletionBlockers: {
                packaged: true, notDraft: true, hasPromptDefinition: false,
                everBound: false, everExecuted: false, everCalibrated: false,
                usageProjectionUnavailable: false, activeDraftCount: 0,
                publishedProfileCount: 0, historicalPublishedProfileCount: 0,
            },
            actions: [
                {code: 'EDIT_METADATA', allowed: true, reasonCode: 'AVAILABLE'},
                {code: 'ARCHIVE', allowed: true, reasonCode: 'AVAILABLE'},
                {code: 'RESTORE', allowed: false, reasonCode: 'NOT_ARCHIVED'},
                {code: 'DELETE', allowed: false, reasonCode: 'ARCHIVE_REQUIRED'},
            ],
            createdBy: 'Платформа', createdAt: '1970-01-01T00:00:00Z',
            updatedBy: 'Платформа', updatedAt: '1970-01-01T00:00:00Z',
            archivedBy: null, archivedAt: null, archiveReason: null,
        },
        etag: `"push-evaluator-definition-${code}-1"`,
    }));
    mocks.listExecutions.mockResolvedValue({
        contractVersion: 'push-evaluator-execution-history-v1',
        projectId,
        evaluatorCode: summary.evaluatorCode,
        items: [],
        nextCursor: null,
        limit: 25,
    });
    mocks.createIdempotencyKey.mockImplementation(operation => `key-${operation}`);
    mocks.listDictionaryVersions.mockResolvedValue([{
        id: '65000000-0000-0000-0000-000000000001',
        projectId,
        type: 'BRAND_DICTIONARY',
        version: 3,
        status: 'PUBLISHED',
        entries: [],
        contentDigest: '6'.repeat(64),
        publishedBy: 'editor',
        publishedAt: '2026-08-05T09:00:00Z',
    }]);
    mocks.getEvaluator.mockResolvedValue({
        summary,
        contextRequirements: ['ALWAYS', 'NO_CONTEXT_REQUIRED'],
        referenceRequirements: [],
        ownership: {
            sourceDecisionOwner: 'EDITORIAL_POLICY_OWNER',
            findingOwner: 'CONFIGURABLE_EVALUATOR_EXECUTE', penaltyOwner: 'TONE_OF_VOICE',
        },
        sourceClauses: [{
            sourceClauseId: 'TOVSRC-RU-0001', positiveExampleRef: 'positive',
            negativeExampleRef: 'negative', exceptionRef: 'exception',
        }],
        implementation: {
            mechanisms: ['DETERMINISTIC'],
            deterministicImplementationVersion: 'push-tov-deterministic-v1',
            semanticTaskType: 'NOT_APPLICABLE', promptView: 'NOT_APPLICABLE',
            executableCodeExposed: false,
        },
        versionHistory: [summary.versionRef],
        securityDisclosure: {
            rawPromptIncluded: false, protectedEnvelopeIncluded: false,
            providerPayloadIncluded: false, chainOfThoughtIncluded: false,
        },
    });
    mocks.getEvaluatorVersion.mockImplementation(
        () => mocks.getEvaluator(),
    );
    mocks.getUsages.mockResolvedValue({
        projectId, evaluatorCode: summary.evaluatorCode,
        policyVersion: summary.versionRef.policyVersion,
        summary: summary.usageSummary,
        rows: [{
            kind: 'PUBLISHED', profileFamilyId: '20000000-0000-0000-0000-000000000001',
            profileId: '30000000-0000-0000-0000-000000000001', draftId: null,
            version: 1, profileName: 'Основной профиль', defaultProfile: true,
            resolutionMode: 'EXPLICIT',
            href: `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
        }],
    });
});

afterEach(() => {
    cleanup();
    window.history.replaceState({}, '', '/');
});

const openEvaluatorDrawer = async (label: string): Promise<void> => {
    const link = await screen.findByRole('link', {name: label});
    const cell = link.closest('[role="cell"]');
    if (!cell) throw new Error(`Не найдена ячейка проверки «${label}»`);
    fireEvent.click(cell);
};

describe('PushEvaluatorLibraryPage', () => {
    it('redirects the retired templates route into the unified workspace', async () => {
        const templateVersionId = '62000000-0000-0000-0000-000000000002';
        useUserStore.setState({
            user: {
                id: 'admin',
                name: 'Admin',
                email: 'admin@example.test',
                initials: 'AD',
                roles: ['ADMIN'],
                permissions: ['PUSH_QUALITY_PROMPT_EDIT'],
            },
            status: 'authenticated',
            authIssue: null,
            isAuthenticated: true,
        });
        window.history.replaceState(
            {},
            '',
            `/ai-agent-testing/push-quality/templates?projectId=${projectId}`
            + `&peek=${summary.evaluatorCode}&templateVersionId=${templateVersionId}`,
        );

        renderPushQualityTest(<PushEvaluatorLibraryPage/>);

        await waitFor(() => expect(window.location.pathname).toBe(
            '/ai-agent-testing/push-quality/evaluators',
        ));
        const redirected = new URLSearchParams(window.location.search);
        expect(redirected.get('projectId')).toBe(projectId);
        expect(redirected.get('scope')).toBe('templates');
        expect(redirected.get('peek')).toBe(summary.evaluatorCode);
        expect(redirected.get('templateVersionId')).toBe(templateVersionId);
    });

    it('shows the exact production-template relationship and imports it as a new project version', async () => {
        const currentVersionId = '61000000-0000-0000-0000-000000000001';
        const oldTemplateVersionId = '62000000-0000-0000-0000-000000000001';
        const productionTemplateVersionId = '62000000-0000-0000-0000-000000000002';
        const projectPromptEtag = '"push-evaluator-TOV_TITLE_LENGTH-3"';
        mocks.listTemplates.mockResolvedValue({
            contractVersion: 'push-evaluator-template-contract-v1',
            templates: [{
                evaluatorCode: summary.evaluatorCode,
                familyCode: summary.familyCode,
                label: summary.label,
                description: summary.description,
                lifecycleState: 'ACTIVE',
                definitionRevision: 4,
                currentVersionId: productionTemplateVersionId,
                productionVersionId: productionTemplateVersionId,
                updatedAt: '2026-08-11T08:00:00Z',
            }],
        });
        mocks.listPromptVersions.mockResolvedValue({
            resource: {
                contractVersion: 'push-evaluator-prompt-contract-v2',
                projectId,
                evaluatorCode: summary.evaluatorCode,
                definitionRevision: 3,
                versions: [{
                    evaluatorVersionId: currentVersionId,
                    version: 3,
                    baseVersionId: null,
                    sourceTemplateVersionId: oldTemplateVersionId,
                    promptDigest: '7'.repeat(64),
                    qualityState: 'NEEDS_CHECK',
                    modelBinding: {
                        mode: 'PROJECT_DEFAULT',
                        modelRef: null,
                        bindingVersion: 'binding-v1',
                    },
                    modelConfiguration: {
                        temperature: 0,
                        maxOutputTokens: 4_096,
                    },
                    labels: ['LATEST', 'PRODUCTION'],
                    current: true,
                    createdBy: 'editor',
                    createdAt: '2026-08-10T08:00:00Z',
                }],
            },
            etag: projectPromptEtag,
        });
        mocks.importTemplateVersion.mockResolvedValue({
            resource: {
                evaluatorVersionId: '61000000-0000-0000-0000-000000000002',
                sourceTemplateVersionId: productionTemplateVersionId,
            },
            etag: '"push-evaluator-TOV_TITLE_LENGTH-4"',
        });

        renderPushQualityTest(<>
            <ConfirmationDialogHost/>
            <PushEvaluatorLibraryWorkspace showTemplateMode/>
        </>);

        const evaluatorTable = await screen.findByRole('table', {name: 'Проверки'});
        expect(within(evaluatorTable).getByRole('columnheader', {name: 'Шаблон'}))
            .toBeTruthy();
        expect(within(evaluatorTable).getByText('Доступно обновление')).toBeTruthy();

        await openEvaluatorDrawer(summary.label);
        const templateRelation = await screen.findByRole('region', {
            name: 'Связь с глобальным шаблоном',
        });
        expect(templateRelation.textContent).toContain(oldTemplateVersionId);
        fireEvent.click(screen.getByRole('button', {
            name: 'Создать проектную версию из production-шаблона',
        }));
        const confirmation = await screen.findByRole('alertdialog', {
            name: 'Создать проектную версию из шаблона?',
        });
        expect(confirmation.textContent).toContain('Текущий профиль не изменится');
        fireEvent.click(within(confirmation).getByRole('button', {name: 'Создать версию'}));

        await waitFor(() => expect(mocks.importTemplateVersion).toHaveBeenCalledWith(
            projectId,
            summary.evaluatorCode,
            projectPromptEtag,
            'key-import-template-version',
            {
                templateVersionId: productionTemplateVersionId,
                baseEvaluatorVersionId: currentVersionId,
            },
        ));
    });

    it('shows a template-only check in the unified catalog without project fallback', async () => {
        const templateOnlyCode = 'QUALITY_TEMPLATE_ONLY';
        const templateOnlyLabel = 'Шаблон без проектной версии';
        const templateVersionId = '62000000-0000-0000-0000-000000000002';
        mocks.listTemplates.mockResolvedValue({
            contractVersion: 'push-evaluator-template-contract-v1',
            templates: [{
                evaluatorCode: summary.evaluatorCode,
                familyCode: summary.familyCode,
                label: summary.label,
                description: summary.description,
                lifecycleState: 'ACTIVE',
                definitionRevision: 4,
                currentVersionId: templateVersionId,
                productionVersionId: templateVersionId,
                updatedAt: '2026-08-11T08:00:00Z',
            }, {
                evaluatorCode: templateOnlyCode,
                familyCode: 'GENERAL',
                label: templateOnlyLabel,
                description: 'Глобальный шаблон ещё не добавлен в проект.',
                lifecycleState: 'ACTIVE',
                definitionRevision: 1,
                currentVersionId: templateVersionId,
                productionVersionId: templateVersionId,
                updatedAt: '2026-08-11T08:00:00Z',
            }],
        });

        renderPushQualityTest(<>
            <ConfirmationDialogHost/>
            <PushEvaluatorLibraryWorkspace showTemplateMode/>
        </>);

        const evaluatorTable = await screen.findByRole('table', {name: 'Проверки'});
        const catalogHeaderBeforeDrawer = within(evaluatorTable)
            .getAllByRole('row')[0] as HTMLElement;
        const gridBeforeDrawer = getComputedStyle(catalogHeaderBeforeDrawer)
            .gridTemplateColumns;
        expect(gridBeforeDrawer).toContain('minmax(220px, 1.8fr)');
        expect(gridBeforeDrawer).toContain('minmax(260px, 1.6fr)');
        expect(gridBeforeDrawer).toContain('minmax(176px, 1.25fr)');
        expect(gridBeforeDrawer).toContain('minmax(128px, 0.9fr)');
        expect(gridBeforeDrawer).toContain('minmax(136px, 0.85fr)');
        expect(gridBeforeDrawer).toContain('104px 148px 124px 128px');
        expect(within(evaluatorTable).getAllByRole('link', {name: summary.label}))
            .toHaveLength(1);
        const templateOnlyLink = within(evaluatorTable).getByRole('link', {
            name: templateOnlyLabel,
        });
        expect(templateOnlyLink.getAttribute('href')).toBe(
            `/ai-agent-testing/push-quality/evaluators?projectId=${projectId}`
            + `&scope=templates&peek=${templateOnlyCode}`,
        );

        const cell = templateOnlyLink.closest('[role="cell"]');
        if (!cell) throw new Error('Не найдена строка template-only проверки');
        fireEvent.click(cell);

        const templateDialog = await screen.findByRole('dialog', {
            name: templateOnlyLabel,
        });
        expect(templateDialog.classList.contains(
            evaluatorStyles.evaluatorWorkspaceDrawer,
        )).toBe(true);
        expect(document.querySelector('[data-push-evaluator-library="true"]')
            ?.hasAttribute('data-drawer-visible')).toBe(false);
        const catalogHeaderWithDrawer = within(evaluatorTable)
            .getAllByRole('row')[0] as HTMLElement;
        expect(getComputedStyle(catalogHeaderWithDrawer).gridTemplateColumns)
            .toBe(gridBeforeDrawer);
        expect(screen.getByLabelText('Параметры шаблона проверки')).toBeTruthy();
        expect(within(templateDialog).getByRole('tab', {
            name: 'Шаблон для новых проектов',
        }))
            .toBeTruthy();
        expect(within(templateDialog).queryByRole('tab', {name: 'В проекте'}))
            .toBeNull();
        expect(within(templateDialog).queryByRole('tab', {name: 'Запуски'}))
            .toBeNull();
        await screen.findByDisplayValue('Проверить сообщение по явному правилу.');
        expect(mocks.getTemplate).toHaveBeenCalledWith(templateOnlyCode);
        expect(mocks.getTemplateVersion).toHaveBeenCalledWith(
            templateOnlyCode,
            templateVersionId,
        );
        expect(mocks.getEvaluator).not.toHaveBeenCalledWith(projectId, templateOnlyCode);
        expect(window.location.search).toContain('scope=templates');
        expect(window.location.search).toContain(`peek=${templateOnlyCode}`);
    });

    it('renders the server catalog and opens safe detail with exact usage', async () => {
        renderPushQualityTest(<PushEvaluatorLibraryPage/>);

        const evaluatorTable = await screen.findByRole('table', {
            name: 'Проверки',
        });
        expect(document.querySelector('[data-push-evaluator-workspace-mode]'))
            .toBeNull();
        expect(screen.queryByRole('tablist', {name: 'Область проверок'}))
            .toBeNull();
        const evaluatorCheckboxes = within(evaluatorTable).getAllByRole('checkbox');
        expect(evaluatorCheckboxes).toHaveLength(2);
        fireEvent.click(evaluatorCheckboxes[1]);
        expect((evaluatorCheckboxes[1] as HTMLInputElement).checked).toBe(true);
        expect(within(evaluatorTable).getByTitle('Детерминированная')).toBeTruthy();
        expect(screen.getByRole('button', {
            name: 'Настройка колонок: 7 из 7',
        })).toBeTruthy();
        expect(within(evaluatorTable).getByRole('columnheader', {
            name: 'Описание',
        })).toBeTruthy();
        expect(within(evaluatorTable).getByTitle(summary.description)).toBeTruthy();
        expect(within(evaluatorTable).getByText('CUSTOM_FAMILY', {exact: true}))
            .toBeTruthy();
        const evaluatorLink = screen.getByRole('link', {name: 'Длина заголовка'});
        expect(evaluatorLink.getAttribute('href')).toBe(
            `/ai-agent-testing/push-quality/evaluators/TOV_TITLE_LENGTH?projectId=${projectId}`,
        );
        await openEvaluatorDrawer('Длина заголовка');

        const evaluatorDialog = await screen.findByRole('dialog', {
            name: 'Длина заголовка',
        });
        expect(evaluatorDialog).toBeTruthy();
        expect(evaluatorDialog.classList.contains(
            evaluatorStyles.evaluatorWorkspaceDrawer,
        )).toBe(true);
        expect(document.querySelector('[data-push-evaluator-library="true"]')
            ?.hasAttribute('data-drawer-visible')).toBe(false);
        expect(within(evaluatorDialog).getByText(summary.evaluatorCode, {
            exact: true,
        })).toBeTruthy();
        const headerParameters = screen.getByLabelText('Параметры проверки');
        expect(headerParameters.tagName).toBe('DL');
        expect(Array.from(headerParameters.querySelectorAll('dt, dd')).every(
            item => item.parentElement === headerParameters,
        )).toBe(true);
        expect(within(headerParameters).getByText('Роль результата')).toBeTruthy();
        expect(within(headerParameters).getByText('Состояние')).toBeTruthy();
        expect(within(headerParameters).getByText('Влияет на решение')).toBeTruthy();
        expect(within(headerParameters).getByText('Активна')).toBeTruthy();
        expect(screen.queryByText('Evaluator')).toBeNull();
        expect(screen.queryByText('Выбранная проверка')).toBeNull();
        expect(screen.getByText(/Опубликовано: 1/)).toBeTruthy();
        expect(screen.getByText('Низкая')).toBeTruthy();
        expect(screen.getByText('Владелец редакционной политики')).toBeTruthy();
        expect(screen.getByText(/Бинарная оценка: 100 или 0/)).toBeTruthy();
        expect(screen.queryByText('editorial policy owner')).toBeNull();
        const openInNewTab = vi.spyOn(window, 'open').mockImplementation(() => null);
        const openButton = screen.getByRole('button', {
            name: 'Открыть слой в новой вкладке',
        });
        expect(openButton.getAttribute('title')).toBe('Открыть слой в новой вкладке');
        fireEvent.click(openButton);
        expect(openInNewTab).toHaveBeenCalledWith(
            `/ai-agent-testing/push-quality/evaluators/TOV_TITLE_LENGTH?projectId=${projectId}`,
            '_blank',
            'noopener,noreferrer',
        );
        openInNewTab.mockRestore();
        expect(screen.getByRole('button', {
            name: 'Закрыть панель',
        }).getAttribute('title')).toBe('Закрыть панель');
        expect(screen.queryByText(/chain.of.thought/i)).toBeNull();
        expect(mocks.getEvaluator).toHaveBeenCalledWith(
            projectId,
            'TOV_TITLE_LENGTH',
        );
        expect(mocks.getUsages).toHaveBeenCalledWith(
            projectId,
            'TOV_TITLE_LENGTH',
        );
    });

    it('shows every evaluator row on the first page by default', async () => {
        const items = Array.from({length: 25}, (_, index) => {
            const position = index + 1;
            const evaluatorCode = `CHECK_${String(position).padStart(2, '0')}`;
            return {
                ...summary,
                evaluatorCode,
                label: `Проверка ${String(position).padStart(2, '0')}`,
                versionRef: {
                    ...summary.versionRef,
                    evaluatorCode,
                    definitionDigest: position.toString(16).padStart(64, '0'),
                },
            };
        });
        mocks.listEvaluators.mockResolvedValue({
            ...catalog,
            total: items.length,
            filteredTotal: items.length,
            items,
        });

        renderPushQualityTest(<PushEvaluatorLibraryPage/>);

        const table = await screen.findByRole('table', {name: 'Проверки'});
        expect(within(table).getByRole('link', {name: 'Проверка 25'}))
            .toBeTruthy();
        expect(within(table).getAllByRole('row')).toHaveLength(items.length + 1);
        expect(screen.getByRole('button', {
            name: 'Изменить количество отображаемых строк: '
                + '1–25 из 25 строк показано',
        })).toBeTruthy();
        expect(screen.getByText('Страница 1 из 1')).toBeTruthy();
    });

    it('sorts the catalog in both directions from accessible column headers', async () => {
        const alpha = {
            ...summary,
            evaluatorCode: 'Z_ALPHA_CHECK',
            label: 'Альфа-проверка',
            familyCode: 'FAMILY_Z',
            mechanisms: ['SEMANTIC'],
            authority: 'ADVISORY_ONLY',
            lifecycleState: 'ARCHIVED',
            versionRef: {
                ...summary.versionRef,
                evaluatorCode: 'Z_ALPHA_CHECK',
            },
        };
        const omega = {
            ...summary,
            evaluatorCode: 'A_OMEGA_CHECK',
            label: 'Яблочная проверка',
            familyCode: 'FAMILY_A',
            mechanisms: ['DETERMINISTIC'],
            authority: 'DECISION_ELIGIBLE',
            lifecycleState: 'ACTIVE',
            versionRef: {
                ...summary.versionRef,
                evaluatorCode: 'A_OMEGA_CHECK',
            },
        };
        mocks.listEvaluators.mockResolvedValue({
            ...catalog,
            total: 2,
            filteredTotal: 2,
            items: [omega, alpha],
        });
        const omegaTemplateVersion = '62000000-0000-0000-0000-000000000021';
        const alphaTemplateVersion = '62000000-0000-0000-0000-000000000022';
        mocks.listTemplates.mockResolvedValue({
            contractVersion: 'push-evaluator-template-contract-v1',
            templates: [
                {
                    evaluatorCode: omega.evaluatorCode,
                    familyCode: omega.familyCode,
                    label: omega.label,
                    description: omega.description,
                    lifecycleState: 'ACTIVE',
                    definitionRevision: 1,
                    currentVersionId: omegaTemplateVersion,
                    productionVersionId: omegaTemplateVersion,
                    updatedAt: '2026-08-11T08:00:00Z',
                },
                {
                    evaluatorCode: alpha.evaluatorCode,
                    familyCode: alpha.familyCode,
                    label: alpha.label,
                    description: alpha.description,
                    lifecycleState: 'ARCHIVED',
                    definitionRevision: 1,
                    currentVersionId: alphaTemplateVersion,
                    productionVersionId: null,
                    updatedAt: '2026-08-11T08:00:00Z',
                },
            ],
        });

        renderPushQualityTest(<PushEvaluatorLibraryWorkspace showTemplateMode/>);

        const table = await screen.findByRole('table', {name: 'Проверки'});
        const rowLabels = () => within(table).getAllByRole('link')
            .map(link => link.textContent);
        const labelHeader = within(table).getByRole('columnheader', {
            name: 'Проверка',
        });
        expect(labelHeader.getAttribute('aria-sort')).toBe('ascending');
        expect(rowLabels()).toEqual(['Альфа-проверка', 'Яблочная проверка']);

        fireEvent.click(within(labelHeader).getByRole('button', {name: 'Проверка'}));

        await waitFor(() => expect(rowLabels()).toEqual([
            'Яблочная проверка',
            'Альфа-проверка',
        ]));
        expect(labelHeader.getAttribute('aria-sort')).toBe('descending');

        const codeHeader = within(table).getByRole('columnheader', {name: 'Код'});
        fireEvent.click(within(codeHeader).getByRole('button', {name: 'Код'}));

        await waitFor(() => expect(rowLabels()).toEqual([
            'Яблочная проверка',
            'Альфа-проверка',
        ]));
        expect(codeHeader.getAttribute('aria-sort')).toBe('ascending');

        fireEvent.click(within(codeHeader).getByRole('button', {name: 'Код'}));
        await waitFor(() => expect(rowLabels()).toEqual([
            'Альфа-проверка',
            'Яблочная проверка',
        ]));
        expect(codeHeader.getAttribute('aria-sort')).toBe('descending');

        const templateHeader = within(table).getByRole('columnheader', {
            name: 'Шаблон',
        });
        fireEvent.click(within(templateHeader).getByRole('button', {
            name: 'Шаблон',
        }));
        await waitFor(() => expect(rowLabels()).toEqual([
            'Яблочная проверка',
            'Альфа-проверка',
        ]));
        expect(templateHeader.getAttribute('aria-sort')).toBe('ascending');

        fireEvent.click(within(templateHeader).getByRole('button', {
            name: 'Шаблон',
        }));
        await waitFor(() => expect(rowLabels()).toEqual([
            'Альфа-проверка',
            'Яблочная проверка',
        ]));
        expect(templateHeader.getAttribute('aria-sort')).toBe('descending');

        const projectStatusHeader = within(table).getByRole('columnheader', {
            name: 'Статус проекта',
        });
        fireEvent.click(within(projectStatusHeader).getByRole('button', {
            name: 'Статус проекта',
        }));
        await waitFor(() => expect(rowLabels()).toEqual([
            'Яблочная проверка',
            'Альфа-проверка',
        ]));
        expect(projectStatusHeader.getAttribute('aria-sort')).toBe('ascending');

        fireEvent.click(within(projectStatusHeader).getByRole('button', {
            name: 'Статус проекта',
        }));
        await waitFor(() => expect(rowLabels()).toEqual([
            'Альфа-проверка',
            'Яблочная проверка',
        ]));
        expect(projectStatusHeader.getAttribute('aria-sort')).toBe('descending');

        const templateStatusHeader = within(table).getByRole('columnheader', {
            name: 'Статус шаблона',
        });
        fireEvent.click(within(templateStatusHeader).getByRole('button', {
            name: 'Статус шаблона',
        }));
        await waitFor(() => expect(rowLabels()).toEqual([
            'Яблочная проверка',
            'Альфа-проверка',
        ]));
        expect(templateStatusHeader.getAttribute('aria-sort')).toBe('ascending');

        fireEvent.click(within(templateStatusHeader).getByRole('button', {
            name: 'Статус шаблона',
        }));
        await waitFor(() => expect(rowLabels()).toEqual([
            'Альфа-проверка',
            'Яблочная проверка',
        ]));
        expect(templateStatusHeader.getAttribute('aria-sort')).toBe('descending');
    });

    it('filters an unknown family by its exact server value', async () => {
        renderPushQualityTest(<PushEvaluatorLibraryPage/>);
        await screen.findByRole('table', {name: 'Проверки'});
        fireEvent.click(screen.getByRole('button', {name: 'Фильтры'}));
        fireEvent.change(screen.getByLabelText('Категория'), {
            target: {value: 'CUSTOM_FAMILY'},
        });

        await waitFor(() => expect(mocks.listEvaluators).toHaveBeenCalledWith(
            projectId,
            expect.objectContaining({
                familyCode: 'CUSTOM_FAMILY',
                lifecycle: 'CURRENT',
            }),
        ));
    });

    it('moves the open details panel with ArrowUp and ArrowDown outside form fields', async () => {
        const secondSummary = {
            ...summary,
            evaluatorCode: 'TOV_SUBTITLE_LENGTH_STANDARD',
            label: 'Стандартная длина подзаголовка',
            description: 'Проверяет длину подзаголовка.',
            versionRef: {
                ...summary.versionRef,
                evaluatorCode: 'TOV_SUBTITLE_LENGTH_STANDARD',
                definitionDigest: 'e'.repeat(64),
            },
        };
        const firstDetail = await mocks.getEvaluator();
        mocks.listEvaluators.mockResolvedValue({
            ...catalog,
            total: 2,
            filteredTotal: 2,
            items: [summary, secondSummary],
        });
        mocks.getEvaluator.mockImplementation((_project, code) => Promise.resolve({
            ...firstDetail,
            summary: code === secondSummary.evaluatorCode ? secondSummary : summary,
            versionHistory: [
                code === secondSummary.evaluatorCode
                    ? secondSummary.versionRef
                    : summary.versionRef,
            ],
        }));
        mocks.getUsages.mockImplementation((_project, code) => Promise.resolve({
            projectId,
            evaluatorCode: code,
            policyVersion: summary.versionRef.policyVersion,
            summary: summary.usageSummary,
            rows: [],
        }));

        const scrollIntoView = vi.fn();
        Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', {
            configurable: true,
            value: scrollIntoView,
        });
        const {container} = renderPushQualityTest(<PushEvaluatorLibraryPage/>);
        await openEvaluatorDrawer(summary.label);
        expect(await screen.findByRole('dialog', {name: summary.label})).toBeTruthy();
        expect(container.querySelector('#push-evaluator-section-definition')).toBeTruthy();
        expect(container.querySelector('#push-evaluator-section-executions')).toBeTruthy();

        fireEvent.click(screen.getByRole('tab', {name: 'Запуски'}));
        expect(scrollIntoView).toHaveBeenCalledWith({behavior: 'smooth', block: 'start'});
        expect(screen.getByRole('tab', {name: 'Запуски'}).getAttribute('aria-selected'))
            .toBe('true');

        fireEvent.keyDown(document, {key: 'ArrowDown'});
        expect(await screen.findByRole('dialog', {name: secondSummary.label})).toBeTruthy();
        expect(window.location.search).toContain(`peek=${secondSummary.evaluatorCode}`);
        expect(screen.getByRole('tab', {name: 'Запуски'}).getAttribute('aria-selected'))
            .toBe('true');

        const search = screen.getByRole('searchbox', {name: 'Поиск проверок'});
        search.focus();
        fireEvent.keyDown(search, {key: 'ArrowUp'});
        expect(screen.getByRole('dialog', {name: secondSummary.label})).toBeTruthy();

        search.blur();
        fireEvent.keyDown(document, {key: 'ArrowUp'});
        expect(await screen.findByRole('dialog', {name: summary.label})).toBeTruthy();
        expect(window.location.search).toContain(`peek=${summary.evaluatorCode}`);
        expect(screen.getByRole('tab', {name: 'Запуски'}).getAttribute('aria-selected'))
            .toBe('true');

        fireEvent.click(screen.getByRole('tab', {name: 'В проекте'}));
        fireEvent.keyDown(document, {key: 'ArrowDown'});
        expect(await screen.findByRole('dialog', {name: secondSummary.label})).toBeTruthy();
        expect(screen.getByRole('tab', {
            name: 'В проекте',
        }).getAttribute('aria-selected')).toBe('true');
    });

    it('does not show a focus ring on the restored row after closing with Escape', async () => {
        renderPushQualityTest(<PushEvaluatorLibraryPage/>);
        await openEvaluatorDrawer(summary.label);
        expect(await screen.findByRole('dialog', {name: summary.label})).toBeTruthy();

        fireEvent.keyDown(document, {key: 'Escape'});

        await waitFor(() => expect(screen.queryByRole('dialog', {name: summary.label})).toBeNull());
        await waitFor(() => expect(document.activeElement?.getAttribute(
            'data-suppress-restored-focus-ring',
        )).toBe('true'));

        const restoredTarget = document.activeElement as HTMLElement;
        screen.getByRole('searchbox', {name: 'Поиск проверок'}).focus();
        expect(restoredTarget.hasAttribute('data-suppress-restored-focus-ring')).toBe(false);
    });

    it('marks the catalog as read-only when mutation capabilities are absent', async () => {
        mocks.getCapabilities.mockResolvedValue({
            projectId,
            contractVersion: 'push-evaluator-catalog-api-v1',
            readOnly: true,
            operations: [],
        });

        renderPushQualityTest(<PushEvaluatorLibraryPage/>);

        await openEvaluatorDrawer(summary.label);
        expect(await screen.findByRole('dialog', {name: summary.label}))
            .toBeTruthy();
        expect(screen.getByText('Доступ только для чтения.')).toBeTruthy();
        expect(screen.queryByRole('button', {name: 'Настроить в профиле'}))
            .toBeNull();
    });

    it('does not expose profile configuration for a mandatory system evaluator', async () => {
        const mandatorySummary = {
            ...summary,
            evaluatorCode: 'RECIPIENT_ID_EXPOSED',
            label: 'Recipient identifier exposure',
            actions: [
                {code: 'VIEW_DETAIL', allowed: true, href: '#', reasonCode: 'AVAILABLE'},
            ],
        };
        mocks.listEvaluators.mockResolvedValue({
            ...catalog,
            items: [mandatorySummary],
        });
        mocks.getEvaluator.mockResolvedValue({
            ...(await mocks.getEvaluator()),
            summary: mandatorySummary,
        });

        renderPushQualityTest(<PushEvaluatorLibraryPage/>);

        await openEvaluatorDrawer(mandatorySummary.label);
        await screen.findByRole('dialog', {name: mandatorySummary.label});
        expect(screen.queryByRole('button', {
            name: 'Применяется автоматически',
        })).toBeNull();
        expect(screen.queryByRole('button', {
            name: 'Настроить в профиле',
        })).toBeNull();
    });

    it('edits evaluator settings directly in the details drawer', async () => {
        mocks.getCapabilities.mockResolvedValue({
            projectId,
            contractVersion: 'push-evaluator-catalog-api-v1',
            readOnly: false,
            operations: [{
                code: 'EDIT_EVALUATOR', allowed: true,
                requiredPermission: 'PUSH_QUALITY_EVALUATOR_EDIT',
                reasonCode: 'AVAILABLE',
            }],
        });
        mocks.updateDefinition.mockResolvedValue({
            resource: {
                ...(await mocks.getDefinition(projectId, summary.evaluatorCode)).resource,
                label: 'Новое название',
                description: 'Новое описание',
                definitionRevision: 2,
            },
            etag: '"push-evaluator-definition-TOV_TITLE_LENGTH-2"',
        });

        renderPushQualityTest(<PushEvaluatorLibraryPage/>);
        await openEvaluatorDrawer(summary.label);
        expect(screen.queryByRole('button', {name: 'Настроить в профиле'})).toBeNull();

        const label = await screen.findByRole('textbox', {name: 'Название проверки'});
        const description = screen.getByRole('textbox', {name: 'Описание проверки'});
        expect(screen.queryByRole('button', {name: 'Изменить'})).toBeNull();
        expect(screen.queryByRole('button', {name: 'Сохранить настройки'})).toBeNull();
        expect(screen.queryByRole('button', {name: 'Отмена'})).toBeNull();
        fireEvent.change(label, {target: {value: 'Новое название'}});
        fireEvent.change(description, {target: {value: 'Новое описание'}});
        expect(screen.getByRole('button', {name: 'Сохранить настройки'})).toBeTruthy();
        expect(screen.getByRole('button', {name: 'Отмена'})).toBeTruthy();
        fireEvent.click(screen.getByRole('button', {name: 'Сохранить настройки'}));

        await waitFor(() => expect(mocks.updateDefinition).toHaveBeenCalledWith(
            projectId,
            summary.evaluatorCode,
            `"push-evaluator-definition-${summary.evaluatorCode}-1"`,
            'key-update-definition',
            {label: 'Новое название', description: 'Новое описание'},
        ));
    });

    it('keeps deep-link identity in the URL and removes only peek on close', async () => {
        window.history.replaceState(
            {},
            '',
            `/ai-agent-testing/push-quality/evaluators?projectId=${projectId}&peek=TOV_TITLE_LENGTH`,
        );
        renderPushQualityTest(<PushEvaluatorLibraryPage/>);

        expect(await screen.findByRole('dialog', {
            name: 'Длина заголовка',
        })).toBeTruthy();
        fireEvent.click(screen.getByRole('button', {name: 'Закрыть панель'}));
        await waitFor(() => expect(window.location.search).toBe(
            `?projectId=${projectId}`,
        ));
    });

    it('loads the exact historical definition from a versioned deep link', async () => {
        window.history.replaceState(
            {},
            '',
            `/ai-agent-testing/push-quality/evaluators?projectId=${projectId}`
            + '&peek=TOV_TITLE_LENGTH&policyVersion=push-tov-policy-ru-v1',
        );
        renderPushQualityTest(<PushEvaluatorLibraryPage/>);

        expect(await screen.findByRole('dialog', {
            name: 'Длина заголовка',
        })).toBeTruthy();
        const historicalParameters = screen.getByLabelText('Параметры проверки');
        expect(within(historicalParameters).getByText('Версия')).toBeTruthy();
        expect(within(historicalParameters).getByText('Историческая')).toBeTruthy();
        expect(mocks.getEvaluatorVersion).toHaveBeenCalledWith(
            projectId,
            'TOV_TITLE_LENGTH',
            'push-tov-policy-ru-v1',
        );
    });

    it('archives a check with a required audited reason', async () => {
        mocks.getCapabilities.mockResolvedValue({
            projectId,
            contractVersion: 'push-evaluator-catalog-api-v1',
            readOnly: false,
            operations: [{
                code: 'ARCHIVE_EVALUATOR', allowed: true,
                requiredPermission: 'PUSH_QUALITY_EVALUATOR_ARCHIVE',
                reasonCode: 'AVAILABLE',
            }],
        });
        mocks.archiveDefinition.mockResolvedValue({
            resource: {
                ...(await mocks.getDefinition(projectId, summary.evaluatorCode)).resource,
                lifecycleState: 'ARCHIVED', restoreState: 'ACTIVE',
                definitionRevision: 2,
                etag: '"push-evaluator-definition-TOV_TITLE_LENGTH-2"',
            },
            etag: '"push-evaluator-definition-TOV_TITLE_LENGTH-2"',
        });

        renderPushQualityTest(<PushEvaluatorLibraryPage/>);
        await openEvaluatorDrawer(summary.label);
        fireEvent.click(await screen.findByRole('button', {name: 'В архив'}));
        const reason = await screen.findByRole('textbox', {name: /Причина/});
        fireEvent.change(reason, {target: {value: 'Заменена новой политикой'}});
        fireEvent.click(screen.getByRole('button', {name: 'Архивировать'}));

        await waitFor(() => expect(mocks.archiveDefinition).toHaveBeenCalledWith(
            projectId,
            summary.evaluatorCode,
            summary.definitionEtag,
            'key-archive-definition',
            'Заменена новой политикой',
        ));
    });

    it('shows safe exact execution history separately from prompt versions', async () => {
        mocks.listExecutions.mockResolvedValue({
            contractVersion: 'push-evaluator-execution-history-v1',
            projectId,
            evaluatorCode: summary.evaluatorCode,
            items: [{
                projectId, evaluatorCode: summary.evaluatorCode,
                evaluatorVersionId: '70000000-0000-0000-0000-000000000001',
                evaluatorVersion: 2,
                runId: '80000000-0000-0000-0000-000000000001',
                profileId: '90000000-0000-0000-0000-000000000001',
                profileFamilyId: 'a0000000-0000-0000-0000-000000000001',
                profileName: 'Профиль кампаний', profileVersion: 3,
                familyCode: 'CUSTOM_FAMILY', mechanisms: ['DETERMINISTIC'],
                runStatus: 'COMPLETED', sourceState: 'AVAILABLE', outcomeState: 'NO_VIOLATIONS',
                runVerdict: 'PASS', totalRows: 12, processedRows: 12,
                findingCount: 0, semanticAttemptCount: 0, inputTokens: 0,
                outputTokens: 0, latencyMillis: 42, latestSemanticAttemptId: null,
                sharedSemanticTrace: false, startedAt: '2026-08-05T10:00:00Z',
                completedAt: '2026-08-05T10:00:00Z',
                runHref: `/ai-agent-testing/push-quality/80000000-0000-0000-0000-000000000001?projectId=${projectId}`,
            }],
            nextCursor: null,
            limit: 25,
        });

        renderPushQualityTest(<PushEvaluatorLibraryPage/>);
        await openEvaluatorDrawer(summary.label);
        fireEvent.click(await screen.findByRole('tab', {name: 'Запуски'}));

        expect(await screen.findByText(/Профиль кампаний · v3/)).toBeTruthy();
        expect(screen.getByText('Без нарушений')).toBeTruthy();
        expect(screen.getByText(/12\/12 строк/)).toBeTruthy();
        expect(screen.queryByText(/не содержит текста push, provider payload/i))
            .toBeNull();
        expect(mocks.listExecutions).toHaveBeenCalledWith(
            projectId,
            summary.evaluatorCode,
            {
                version: undefined,
                status: undefined,
                profileId: undefined,
                runId: undefined,
                from: undefined,
                to: undefined,
                limit: 25,
                cursor: undefined,
            },
        );
    });

    it('loads used values and the normalized result when an execution is expanded', async () => {
        const execution = {
            projectId, evaluatorCode: summary.evaluatorCode,
            evaluatorVersionId: '70000000-0000-0000-0000-000000000001',
            evaluatorVersion: 2,
            runId: '80000000-0000-0000-0000-000000000001',
            profileId: '90000000-0000-0000-0000-000000000001',
            profileFamilyId: 'a0000000-0000-0000-0000-000000000001',
            profileName: 'Профиль кампаний', profileVersion: 3,
            familyCode: 'CUSTOM_FAMILY', mechanisms: ['DETERMINISTIC'],
            runStatus: 'COMPLETED', sourceState: 'AVAILABLE', outcomeState: 'NO_VIOLATIONS',
            runVerdict: 'PASS', totalRows: 1, processedRows: 1,
            findingCount: 0, semanticAttemptCount: 0, inputTokens: 0,
            outputTokens: 0, latencyMillis: 42, latestSemanticAttemptId: null,
            sharedSemanticTrace: false, startedAt: '2026-08-05T10:00:00Z',
            completedAt: '2026-08-05T10:00:00Z',
            runHref: `/ai-agent-testing/push-quality/80000000-0000-0000-0000-000000000001?projectId=${projectId}`,
        };
        mocks.listExecutions.mockResolvedValue({
            contractVersion: 'push-evaluator-execution-history-v1',
            projectId,
            evaluatorCode: summary.evaluatorCode,
            items: [execution],
            nextCursor: null,
            limit: 25,
        });
        mocks.getExecution.mockResolvedValue({
            contractVersion: 'push-evaluator-execution-history-v1',
            execution,
            rows: [{
                rowId: 'b0000000-0000-0000-0000-000000000001',
                rowNumber: 1,
                sourceState: 'AVAILABLE',
                inputValues: {titleCodePoints: 18, descriptionCodePoints: 36},
                result: {
                    status: 'COMPLETED', score: 100, safeSummaryCode: 'COMPLIANT',
                },
                findings: [],
            }],
            immutableSourceProjection: true,
            rawPushIncluded: false,
            providerPayloadIncluded: false,
            chainOfThoughtIncluded: false,
        });

        renderPushQualityTest(<PushEvaluatorLibraryPage/>);
        await openEvaluatorDrawer(summary.label);
        fireEvent.click(await screen.findByRole('tab', {name: 'Запуски'}));
        fireEvent.click(await screen.findByRole('button', {name: /Профиль кампаний/}));

        expect(await screen.findByText('Использованные значения')).toBeTruthy();
        expect(screen.getByText('Заголовок, символов')).toBeTruthy();
        expect(screen.getByText('18')).toBeTruthy();
        expect(screen.getByText('Полученный результат')).toBeTruthy();
        expect(screen.getByText('100')).toBeTruthy();
        expect(mocks.getExecution).toHaveBeenCalledWith(
            projectId,
            summary.evaluatorCode,
            execution.runId,
        );
    });

    it('applies execution profile, run and time filters server-side and resets them', async () => {
        mocks.listExecutions.mockResolvedValue({
            contractVersion: 'push-evaluator-execution-history-v1',
            projectId,
            evaluatorCode: summary.evaluatorCode,
            items: [],
            nextCursor: null,
            limit: 25,
        });

        renderPushQualityTest(<PushEvaluatorLibraryPage/>);
        await openEvaluatorDrawer(summary.label);
        fireEvent.click(await screen.findByRole('tab', {name: 'Запуски'}));
        await waitFor(() => expect(mocks.listExecutions).toHaveBeenCalled());

        fireEvent.change(screen.getByLabelText('Фильтр по версии evaluator'), {
            target: {value: '2'},
        });
        fireEvent.change(screen.getByRole('textbox', {
            name: 'Фильтр по ID профиля',
        }), {target: {value: '90000000-0000-0000-0000-000000000001'}});
        fireEvent.change(screen.getByRole('textbox', {
            name: 'Фильтр по ID запуска',
        }), {target: {value: '80000000-0000-0000-0000-000000000001'}});
        fireEvent.change(screen.getByLabelText('Фильтр запусков от'), {
            target: {value: '2026-08-05T09:00'},
        });
        fireEvent.change(screen.getByLabelText('Фильтр запусков до'), {
            target: {value: '2026-08-05T11:00'},
        });

        await waitFor(() => expect(mocks.listExecutions).toHaveBeenLastCalledWith(
            projectId,
            summary.evaluatorCode,
            expect.objectContaining({
                version: 2,
                status: undefined,
                profileId: '90000000-0000-0000-0000-000000000001',
                runId: '80000000-0000-0000-0000-000000000001',
                from: expect.any(String),
                to: expect.any(String),
                limit: 25,
                cursor: undefined,
            }),
        ));
        const reset = await screen.findByRole('button', {
            name: 'Сбросить фильтры',
        });
        fireEvent.click(reset);
        await waitFor(() => {
            expect(screen.getByRole('textbox', {
                name: 'Фильтр по ID профиля',
            })).toHaveProperty('value', '');
            expect(screen.getByLabelText('Фильтр по версии evaluator'))
                .toHaveProperty('value', '');
            expect(screen.getByRole('textbox', {
                name: 'Фильтр по ID запуска',
            })).toHaveProperty('value', '');
            expect(screen.getByLabelText('Фильтр запусков от'))
                .toHaveProperty('value', '');
            expect(screen.getByLabelText('Фильтр запусков до'))
                .toHaveProperty('value', '');
        });
    });

    it('creates a project check with an open custom family and no hidden template', async () => {
        mocks.getCapabilities.mockResolvedValue({
            projectId,
            contractVersion: 'push-evaluator-catalog-api-v1',
            readOnly: false,
            operations: [{
                code: 'CREATE_EVALUATOR', allowed: true,
                requiredPermission: 'PUSH_QUALITY_EVALUATOR_CREATE',
                reasonCode: 'AVAILABLE',
            }],
        });
        mocks.createDefinition.mockResolvedValue({
            resource: {
                contractVersion: 'push-evaluator-definition-lifecycle-v1',
                projectId,
                evaluatorCode: 'CUSTOM_BRAND_PROMISE',
                familyCode: 'CUSTOM_FAMILY_E2E',
                ownership: 'PROJECT', lifecycleState: 'DRAFT', restoreState: null,
                label: 'Обещания бренда', description: 'Проверяет обещания бренда.',
                definitionRevision: 1,
                etag: '"push-evaluator-definition-CUSTOM_BRAND_PROMISE-1"',
                deletionBlockers: {
                    packaged: false, notDraft: false, hasPromptDefinition: false,
                    everBound: false, everExecuted: false, everCalibrated: false,
                    usageProjectionUnavailable: false, activeDraftCount: 0,
                    publishedProfileCount: 0, historicalPublishedProfileCount: 0,
                },
                actions: [], createdBy: 'editor', createdAt: '2026-08-05T10:00:00Z',
                updatedBy: 'editor', updatedAt: '2026-08-05T10:00:00Z',
                archivedBy: null, archivedAt: null, archiveReason: null,
            },
            etag: '"push-evaluator-definition-CUSTOM_BRAND_PROMISE-1"',
        });

        renderPushQualityTest(<PushEvaluatorLibraryPage/>);
        fireEvent.click(await screen.findByRole('button', {name: 'Создать проверку'}));
        fireEvent.change(screen.getByRole('textbox', {name: /Код проверки/}), {
            target: {value: 'CUSTOM_BRAND_PROMISE'},
        });
        fireEvent.change(screen.getByRole('textbox', {name: 'Категория проверки'}), {
            target: {value: 'CUSTOM_FAMILY_E2E'},
        });
        fireEvent.change(screen.getByRole('textbox', {name: 'Название'}), {
            target: {value: 'Обещания бренда'},
        });
        fireEvent.change(screen.getByRole('textbox', {name: 'Описание'}), {
            target: {value: 'Проверяет обещания бренда.'},
        });
        const createButton = screen.getByRole('button', {name: 'Создать'});
        await waitFor(() => expect((createButton as HTMLButtonElement).disabled)
            .toBe(false));
        fireEvent.click(createButton);

        await waitFor(() => expect(mocks.createDefinition).toHaveBeenCalledWith(
            projectId,
            'key-create-definition',
            {
                evaluatorCode: 'CUSTOM_BRAND_PROMISE',
                familyCode: 'CUSTOM_FAMILY_E2E',
                label: 'Обещания бренда',
                description: 'Проверяет обещания бренда.',
            },
        ));
    });

    it('closes the evaluator details layer before opening the creation dialog', async () => {
        mocks.getCapabilities.mockResolvedValue({
            projectId,
            contractVersion: 'push-evaluator-catalog-api-v1',
            readOnly: false,
            operations: [{
                code: 'CREATE_EVALUATOR', allowed: true,
                requiredPermission: 'PUSH_QUALITY_EVALUATOR_CREATE',
                reasonCode: 'AVAILABLE',
            }],
        });

        renderPushQualityTest(<PushEvaluatorLibraryPage/>);
        await openEvaluatorDrawer(summary.label);
        expect(await screen.findByRole('dialog')).toBeTruthy();
        expect(screen.getAllByRole('dialog')).toHaveLength(1);

        fireEvent.click(screen.getByRole('button', {name: 'Создать проверку'}));

        expect(await screen.findByRole('dialog', {
            name: 'Создать проверку',
        })).toBeTruthy();
        expect(screen.getAllByRole('dialog')).toHaveLength(1);
        expect(window.location.search).not.toContain('peek=');
    });

    it('saves an evaluator-owned prompt version without creating a profile draft', async () => {
        const semanticSummary = {
            ...summary,
            evaluatorCode: 'TOV_FRIENDLY_TONE',
            label: 'Дружелюбный тон',
            mechanisms: ['SEMANTIC'],
            authority: 'ADVISORY_ONLY',
            usageSummary: {
                ...summary.usageSummary,
                publishedProfileCount: 0,
                activeDraftCount: 0,
                defaultProfileCount: 0,
            },
        };
        mocks.listEvaluators.mockResolvedValue({
            ...catalog,
            facets: {
                ...catalog.facets,
                mechanisms: [{value: 'SEMANTIC', count: 1}],
            },
            items: [semanticSummary],
        });
        mocks.getEvaluator.mockResolvedValue({
            summary: semanticSummary,
            contextRequirements: ['ALWAYS'],
            referenceRequirements: [],
            ownership: {
                sourceDecisionOwner: 'EDITORIAL_POLICY_OWNER',
                findingOwner: 'CONFIGURABLE_EVALUATOR_EXECUTE',
                penaltyOwner: 'TONE_OF_VOICE',
            },
            sourceClauses: [],
            implementation: {
                mechanisms: ['SEMANTIC'],
                deterministicImplementationVersion: 'NOT_APPLICABLE',
                semanticTaskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
                promptView: 'SAFE_SUMMARY',
                executableCodeExposed: false,
            },
            versionHistory: [semanticSummary.versionRef],
            securityDisclosure: {
                rawPromptIncluded: false, protectedEnvelopeIncluded: false,
                providerPayloadIncluded: false, chainOfThoughtIncluded: false,
            },
        });
        mocks.getUsages.mockResolvedValue({
            projectId,
            evaluatorCode: semanticSummary.evaluatorCode,
            policyVersion: semanticSummary.versionRef.policyVersion,
            summary: semanticSummary.usageSummary,
            rows: [],
        });
        mocks.getCapabilities.mockResolvedValue({
            projectId,
            contractVersion: 'push-evaluator-catalog-api-v1',
            readOnly: false,
            operations: [{
                code: 'VIEW_RAW_EVALUATOR_PROMPT', allowed: true,
                requiredPermission: 'PUSH_QUALITY_PROMPT_EDIT', reasonCode: 'AVAILABLE',
            }],
        });
        const firstVersionId = '60000000-0000-0000-0000-000000000001';
        const secondVersionId = '60000000-0000-0000-0000-000000000002';
        const firstSummary = {
            evaluatorVersionId: firstVersionId,
            version: 1,
            baseVersionId: null,
            promptDigest: '1'.repeat(64),
            qualityState: 'NEEDS_CHECK',
            modelBinding: {
                mode: 'PROJECT_DEFAULT', modelRef: null, bindingVersion: 'binding-v1',
            },
            modelConfiguration: {
                temperature: 0, maxOutputTokens: 4_096,
            },
            runtimeConfiguration,
            labels: ['LATEST'],
            current: true,
            createdBy: 'Платформа',
            createdAt: '1970-01-01T00:00:00Z',
        };
        const firstHistory = {
            resource: {
                contractVersion: 'push-evaluator-prompt-contract-v2',
                projectId,
                evaluatorCode: semanticSummary.evaluatorCode,
                definitionRevision: 1,
                versions: [firstSummary],
            },
            etag: '"push-evaluator-TOV_FRIENDLY_TONE-1"',
        };
        const promptResource = {
            contractVersion: 'push-evaluator-prompt-contract-v2', projectId,
            evaluatorCode: semanticSummary.evaluatorCode, familyCode: 'TONE_OF_VOICE',
            taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE', definitionRevision: 1,
            evaluatorVersionId: firstVersionId, version: 1, baseVersionId: null,
            sourceTemplateVersionId: null,
            promptTemplate: 'Исходный prompt: проверь {{title}}',
            promptDigest: '1'.repeat(64), qualityState: 'NEEDS_CHECK', lintIssues: [],
            protection: {
                safetyEnvelopeVersion: 'safety-v1', rubricVersion: 'rubric-v1',
                rubricDigest: '2'.repeat(64), outputSchemaVersion: 'schema-v1',
                outputSchemaDigest: '3'.repeat(64), modelBindingVersion: 'binding-v1',
                allowedVariables: ['title', 'description'], maximumCharacters: 4_000,
                tokenBudget: 1_000, immutableRules: ['typed-output'],
            },
            modelBinding: {
                mode: 'PROJECT_DEFAULT', modelRef: null, bindingVersion: 'binding-v1',
            },
            modelConfiguration: {
                temperature: 0, maxOutputTokens: 4_096,
            },
            runtimeConfiguration,
            labels: ['LATEST'],
            current: true, createdBy: 'Платформа', createdAt: '1970-01-01T00:00:00Z',
        };
        mocks.listPromptVersions
            .mockResolvedValueOnce(firstHistory)
            .mockResolvedValue({
                resource: {
                    ...firstHistory.resource,
                    definitionRevision: 2,
                    versions: [
                        {...firstSummary, current: false},
                        {
                            ...firstSummary,
                            evaluatorVersionId: secondVersionId,
                            version: 2,
                            baseVersionId: firstVersionId,
                            promptDigest: '5'.repeat(64),
                            current: true,
                            createdBy: 'editor',
                            createdAt: '2026-08-05T10:00:00Z',
                        },
                    ],
                },
                etag: '"push-evaluator-TOV_FRIENDLY_TONE-2"',
            });
        mocks.getPromptVersion.mockResolvedValue({
            resource: promptResource,
            etag: '"push-evaluator-TOV_FRIENDLY_TONE-1"',
        });
        mocks.createPromptVersion.mockImplementation(
            (_project, _code, _base, _etag, _key, update) => Promise.resolve({
                resource: {
                    ...promptResource,
                    definitionRevision: 2,
                    evaluatorVersionId: secondVersionId,
                    version: 2,
                    baseVersionId: firstVersionId,
                    sourceTemplateVersionId: firstVersionId,
                    promptTemplate: update.promptTemplate,
                    promptDigest: '5'.repeat(64),
                    modelBinding: update.modelBinding,
                    runtimeConfiguration: update.runtimeConfiguration,
                    createdBy: 'editor',
                    createdAt: '2026-08-05T10:00:00Z',
                },
                etag: '"push-evaluator-TOV_FRIENDLY_TONE-2"',
            }),
        );
        renderPushQualityTest(<PushEvaluatorLibraryPage/>);
        await openEvaluatorDrawer('Дружелюбный тон');
        const prompt = await screen.findByRole('textbox', {
            name: 'Prompt выбранной проверки',
        }, {timeout: 5_000});
        expect(screen.queryByRole('button', {name: 'Сохранить как новую версию'})).toBeNull();
        expect(screen.queryByRole('button', {name: 'Отменить изменения'})).toBeNull();
        expect(screen.queryByText('Итоговый prompt после защиты платформы')).toBeNull();
        expect(screen.queryByText('System message')).toBeNull();
        expect(screen.queryByText('User message template')).toBeNull();
        const versionSelector = screen.getByRole('combobox', {
            name: 'Версия промпта проверки',
        });
        expect(prompt.compareDocumentPosition(versionSelector)
            & Node.DOCUMENT_POSITION_FOLLOWING).not.toBe(0);
        const resultFormat = screen.getByRole('combobox', {
            name: 'Формат результата модели',
        });
        expect(within(resultFormat).getByRole('option', {
            name: 'Число 0–1 + объяснение + доказательства',
        })).toBeTruthy();
        fireEvent.change(resultFormat, {
            target: {value: 'configurable-evaluator-score-v2'},
        });
        expect(screen.getAllByRole('spinbutton', {name: /Значение якоря/})).toHaveLength(5);
        fireEvent.change(screen.getByRole('textbox', {
            name: 'Описание якоря 5',
        }), {target: {value: 'Критерий выполнен полностью и без отклонений.'}});
        const exactContract = screen.getByText('Точный контракт запроса и ответа')
            .closest('details');
        expect(exactContract?.textContent).toContain('configurable-evaluator-score-v2');
        expect(exactContract?.textContent).toContain('скрытого промпта нет');
        const applicability = screen.getByRole('combobox', {
            name: 'Применимость проверки',
        });
        expect(within(applicability).getByRole('option', {
            name: 'Всегда',
        })).toBeTruthy();
        fireEvent.change(applicability, {target: {value: 'CONDITIONAL'}});
        expect((screen.getByRole('combobox', {
            name: 'Вход условия применимости 1',
        }) as HTMLSelectElement).value).toBe('title');
        expect((screen.getByRole('combobox', {
            name: 'Оператор условия применимости 1',
        }) as HTMLSelectElement).value).toBe('PRESENT');
        expect(exactContract?.textContent)
            .toContain('push-evaluator-applicability-v1');

        const failureAction = screen.getByRole('combobox', {
            name: 'Действие при ошибке проверки',
        });
        expect((failureAction as HTMLSelectElement).value).toBe('MARK_FAILED');
        expect(within(failureAction).queryByRole('option', {
            name: 'Отправить на проверку человеком',
        })).toBeNull();
        const mechanism = screen.getByRole('combobox', {
            name: 'Механизм выполнения проверки',
        });
        expect(within(mechanism).queryByRole('option', {
            name: 'Детерминированная проверка',
        })).toBeNull();
        fireEvent.change(screen.getByRole('combobox', {
            name: 'Источник входной переменной 4',
        }), {target: {value: 'PROJECT_REFERENCE'}});
        fireEvent.change(await screen.findByRole('combobox', {
            name: 'Тип справочника входной переменной 4',
        }), {target: {value: 'BRAND_DICTIONARY'}});
        await waitFor(() => expect(mocks.listDictionaryVersions).toHaveBeenCalledWith(
            projectId,
            'BRAND_DICTIONARY',
        ));
        fireEvent.change(await screen.findByRole('combobox', {
            name: 'Версия справочника входной переменной 4',
        }), {target: {value: '65000000-0000-0000-0000-000000000001'}});
        fireEvent.change(prompt, {target: {value: 'Новый prompt {{title}}'}});
        expect(screen.getByRole('button', {name: 'Сохранить как новую версию'})).toBeTruthy();
        expect(screen.getByRole('button', {name: 'Отменить изменения'})).toBeTruthy();
        fireEvent.click(screen.getByRole('button', {name: 'Сохранить как новую версию'}));

        await waitFor(() => expect(mocks.createPromptVersion).toHaveBeenCalledWith(
            projectId,
            semanticSummary.evaluatorCode,
            firstVersionId,
            '"push-evaluator-TOV_FRIENDLY_TONE-1"',
            'key-prompt-save',
            {
                promptTemplate: 'Новый prompt {{title}}',
                modelBinding: {
                    mode: 'PROJECT_DEFAULT', modelRef: null, bindingVersion: 'binding-v1',
                },
                modelConfiguration: {
                    temperature: 0, maxOutputTokens: 4_096,
                },
                runtimeConfiguration: {
                    configurationVersion: 'push-configurable-evaluator-runtime-v2',
                    mechanism: 'LLM',
                    failureAction: 'MARK_FAILED',
                    applicabilityPolicy: {
                        policyVersion: 'push-evaluator-applicability-v1',
                        conditions: [{
                            inputName: 'title',
                            operator: 'PRESENT',
                            values: [],
                        }],
                    },
                    inputs: [
                        ...runtimeConfiguration.inputs.slice(0, 3),
                        {
                            name: 'campaign_type',
                            source: 'PROJECT_REFERENCE',
                            required: false,
                            referenceType: 'BRAND_DICTIONARY',
                            referenceVersionId: '65000000-0000-0000-0000-000000000001',
                        },
                    ],
                    output: {
                        schemaVersion: 'configurable-evaluator-score-v2',
                        evidenceRequired: true,
                        scoreScale: {
                            scaleVersion: 'push-evaluator-score-scale-v2',
                            direction: 'HIGHER_IS_BETTER',
                            mode: 'CONTINUOUS',
                            allowedValues: [],
                            anchors: [
                                {value: 0, label: 'Не соответствует', description: 'Критерий явно не выполнен.'},
                                {value: 0.25, label: 'Скорее не соответствует', description: 'Есть существенные отклонения от критерия.'},
                                {value: 0.5, label: 'Частично соответствует', description: 'Требование выполнено только частично.'},
                                {value: 0.75, label: 'В основном соответствует', description: 'Критерий выполнен с небольшими отклонениями.'},
                                {value: 1, label: 'Полностью соответствует', description: 'Критерий выполнен полностью и без отклонений.'},
                            ],
                        },
                    },
                },
            },
        ));
        expect(await screen.findByText(/Создана неизменяемая версия 2/)).toBeTruthy();
        expect(screen.queryByRole('button', {name: /development-check/i})).toBeNull();
        expect(screen.queryByRole('button', {name: /calibration|калибр/i})).toBeNull();
    });
});
