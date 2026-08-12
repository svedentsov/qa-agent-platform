import {cleanup, fireEvent, screen, waitFor, within} from '@testing-library/react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {useTestCasesStore} from '../tms/useTestCasesStore';
import {PushEvaluatorLibraryPage} from './PushEvaluatorLibraryPage';
import {renderPushQualityTest} from './pushQualityTestHarness';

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
    createIdempotencyKey: vi.fn(),
    listDictionaryVersions: vi.fn(),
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
    createPushEvaluatorIdempotencyKey: mocks.createIdempotencyKey,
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
    useTestCasesStore.getState().setSelectedProjectId(projectId);
    window.history.replaceState(
        {},
        '',
        `/ai-agent-testing/push-quality/evaluators?projectId=${projectId}`,
    );
    mocks.listProjects.mockResolvedValue([{id: projectId, name: 'Push project'}]);
    mocks.listEvaluators.mockResolvedValue(catalog);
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
    it('renders the server catalog and opens safe detail with exact usage', async () => {
        renderPushQualityTest(<PushEvaluatorLibraryPage/>);

        const evaluatorTable = await screen.findByRole('table', {
            name: 'Проверки',
        });
        const evaluatorCheckboxes = within(evaluatorTable).getAllByRole('checkbox');
        expect(evaluatorCheckboxes).toHaveLength(2);
        fireEvent.click(evaluatorCheckboxes[1]);
        expect((evaluatorCheckboxes[1] as HTMLInputElement).checked).toBe(true);
        expect(within(evaluatorTable).getByTitle('Детерминированная')).toBeTruthy();
        expect(screen.getByRole('button', {
            name: 'Настройка колонок: 6 из 6',
        })).toBeTruthy();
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

        fireEvent.click(screen.getByRole('tab', {name: 'Определение и версии'}));
        fireEvent.keyDown(document, {key: 'ArrowDown'});
        expect(await screen.findByRole('dialog', {name: secondSummary.label})).toBeTruthy();
        expect(screen.getByRole('tab', {
            name: 'Определение и версии',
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
                rulePromptCard: {
                    cardVersion: 'v1', cardDigest: 'e'.repeat(64),
                    promptCompilerVersion: 'v1', developmentExampleSetDigest: 'f'.repeat(64),
                    objective: 'Проверить дружелюбность.', applicability: ['ALWAYS'],
                    violationCriteria: ['Грубый тон'], compliantCriteria: ['Нейтральный тон'],
                    exclusions: [], exceptions: [], requiredContext: [],
                    missingContextOutcome: 'NO_CONTEXT_REQUIRED', developmentExampleCount: 2,
                },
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
            source: 'PACKAGED_BUILT_IN', builtInVersion: 'prompt-v1',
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
                    source: 'STORED_VERSION',
                    builtInVersion: null,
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
        });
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
        fireEvent.change(screen.getByRole('combobox', {
            name: 'Действие при ошибке проверки',
        }), {target: {value: 'REVIEW'}});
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
                    ...runtimeConfiguration,
                    failureAction: 'REVIEW',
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
                },
            },
        ));
        expect(await screen.findByText(/Создана неизменяемая версия 2/)).toBeTruthy();
        expect(screen.queryByRole('button', {name: /development-check/i})).toBeNull();
        expect(screen.queryByRole('button', {name: /calibration|калибр/i})).toBeNull();
    });
});
