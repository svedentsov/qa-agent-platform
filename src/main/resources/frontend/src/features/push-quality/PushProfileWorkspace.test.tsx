import {
  cleanup,
  createEvent,
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { PushProfileBuilderPage } from './PushProfileBuilderPage';
import { renderPushQualityTest } from './pushQualityTestHarness';
import type {
  PushProfileCapabilities,
  PushProfileCatalog,
  PushProfileDraft,
  PushProfileForm,
  PushProfileVersionDetail,
} from './pushProfileApi';

const mocks = vi.hoisted(() => ({
  listProjects: vi.fn(),
  getCatalog: vi.fn(),
  getCapabilities: vi.fn(),
  listFamilies: vi.fn(),
  createDraft: vi.fn(),
  createVersionDraft: vi.fn(),
  getDraft: vi.fn(),
  updateDraft: vi.fn(),
  validateDraft: vi.fn(),
  abandonDraft: vi.fn(),
  publishDraft: vi.fn(),
  previewFormula: vi.fn(),
  listVersions: vi.fn(),
  getVersion: vi.fn(),
  makeDefault: vi.fn(),
  retire: vi.fn(),
  listReferenceState: vi.fn(),
  listReferenceVersions: vi.fn(),
  createReferenceDraft: vi.fn(),
  updateReferenceDraft: vi.fn(),
  publishReferenceDraft: vi.fn(),
  listEvaluators: vi.fn(),
  getEvaluator: vi.fn(),
  getPublication: vi.fn(),
  getDefault: vi.fn(),
  publish: vi.fn(),
  selectDefault: vi.fn(),
  confirmAction: vi.fn(),
}));

vi.mock('@/components/confirmation/confirmAction', () => ({
  confirmAction: mocks.confirmAction,
}));

vi.mock('./api', () => ({
  listPushEvaluationProjects: mocks.listProjects,
}));

vi.mock('./pushProfileApi', () => ({
  getPushProfileCatalog: mocks.getCatalog,
  getPushProfileCapabilities: mocks.getCapabilities,
  listPushProfileFamilies: mocks.listFamilies,
  createPushProfileDraft: mocks.createDraft,
  createPushProfileVersionDraft: mocks.createVersionDraft,
  getPushProfileDraft: mocks.getDraft,
  updatePushProfileDraft: mocks.updateDraft,
  validatePushProfileDraft: mocks.validateDraft,
  abandonPushProfileDraft: mocks.abandonDraft,
  publishPushProfileDraft: mocks.publishDraft,
  previewPushProfileScoreFormula: mocks.previewFormula,
  listPushProfileVersions: mocks.listVersions,
  getPushProfileVersion: mocks.getVersion,
  makeDefaultPushProfileVersion: mocks.makeDefault,
  retirePushProfileVersion: mocks.retire,
  listPushProjectDictionaries: mocks.listReferenceState,
  listPushProjectDictionaryVersions: mocks.listReferenceVersions,
  createPushProjectDictionaryDraft: mocks.createReferenceDraft,
  updatePushProjectDictionaryDraft: mocks.updateReferenceDraft,
  publishPushProjectDictionaryDraft: mocks.publishReferenceDraft,
  createPushProfileIdempotencyKey: (operation: string) => `test-${operation}`,
}));

vi.mock('./pushEvaluatorApi', () => ({
  listPushEvaluators: mocks.listEvaluators,
  getPushEvaluator: mocks.getEvaluator,
}));

vi.mock('./pushEvaluatorProfileV1Api', () => ({
  getPushEvaluatorProfileV1Publication: mocks.getPublication,
  getPushEvaluatorProfileV1Default: mocks.getDefault,
  publishPushEvaluatorProfileV1: mocks.publish,
  selectPushEvaluatorProfileV1Default: mocks.selectDefault,
}));

const projectId = '10000000-0000-0000-0000-000000000001';
const draftId = '20000000-0000-0000-0000-000000000001';
const familyId = '30000000-0000-0000-0000-000000000001';
const deterministicVersionId = '40000000-0000-4000-8000-000000000001';

const catalog: PushProfileCatalog = {
  contractVersion: 'push-quality-profile-api-v1',
  catalogVersion: 'push-profile-catalog-ru-v1',
  formSchemaVersion: 'push-profile-builder-form-v1',
  profileSchemaVersion: 'push-evaluation-profile-v1',
  readOnly: true,
  arbitraryJsonAccepted: false,
};

const capabilities: PushProfileCapabilities = {
  projectId,
  contractVersion: 'push-quality-profile-api-v1',
  profileSchemaVersion: 'push-evaluation-profile-v1',
  readOnly: false,
  operations: [
    ['READ_CATALOG', true], ['EDIT_PROFILE', true], ['PUBLISH_PROFILE', true],
    ['EDIT_PROJECT_DICTIONARIES', true],
  ].map(([code, allowed]) => ({
    code, implemented: true, permissionRegistered: true,
    authorized: Boolean(allowed), allowed: Boolean(allowed), requiredPermission: 'TEST',
    reasonCode: allowed ? 'AVAILABLE' : 'PERMISSION_REQUIRED',
  })) as PushProfileCapabilities['operations'],
};

const form: PushProfileForm = {
  schemaVersion: 'push-evaluation-profile-v1',
  name: 'Профиль проверок',
  description: 'Серверный профиль',
  preset: 'RECOMMENDED',
  allowances: {
    emojiAllowed: true, discountsAllowed: true, freeDeliveryAllowed: true, limitedUrgencyAllowed: false,
  },
  evaluatorBindings: [{
    evaluatorCode: 'TOV_TITLE_LENGTH',
    evaluatorVersionId: deterministicVersionId,
  }],
};

const evaluatorItem = (
  evaluatorCode: string,
  label: string,
  familyCode: string,
  mechanism: 'DETERMINISTIC' | 'SEMANTIC' = 'DETERMINISTIC',
) => ({
  evaluatorCode,
  familyCode,
  label,
  description: `${label}: описание`,
  mechanisms: [mechanism],
  resultContract: {
    valueKind: mechanism === 'SEMANTIC' ? 'ADVISORY' : 'CATEGORICAL',
    direction: mechanism === 'SEMANTIC' ? 'NEUTRAL' : 'HIGHER_IS_BETTER',
    categories: ['COMPLIANT'], specialStates: ['REVIEW'],
    outcomeMapping: mechanism === 'SEMANTIC' ? 'ADVISORY_NO_SCORE' : 'BINARY_DETERMINISTIC_100_0',
    evidenceRequired: true, reasoningStored: false,
  },
  authority: mechanism === 'SEMANTIC' ? 'ADVISORY_ONLY' : 'DECISION_ELIGIBLE',
  applicability: 'ALWAYS', missingContextOutcome: 'NO_CONTEXT_REQUIRED',
  severity: 'LOW', referenceRequired: false,
  versionRef: {
    policyId: 'push-tov-policy-ru', policyVersion: 'push-tov-policy-ru-v1',
    policyDigest: 'a'.repeat(64), evaluatorCode,
    evaluatorVersionId: null,
    definitionDigest: 'b'.repeat(64),
  },
  maintainer: 'EDITORIAL_POLICY_OWNER', sourceStatus: 'RULE_MAPPED',
  usageSummary: {
    available: true, publishedProfileCount: 0, activeDraftCount: 0,
    defaultProfileCount: 0, historicalPublishedProfileCount: 0,
    resolutionMode: 'INHERITED_FROM_GROUP', reasonCode: 'AVAILABLE',
  },
  actions: [],
});

const evaluatorCatalog = {
  contractVersion: 'push-evaluator-catalog-api-v1',
  catalogVersion: 'push-evaluator-catalog-ru-v1',
  projectId,
  locale: 'ru-RU',
  generatedAt: '2026-08-05T00:00:00Z',
  currentPolicyRef: {
    policyId: 'push-tov-policy-ru',
    policyVersion: 'push-tov-policy-ru-v1',
    policyDigest: 'a'.repeat(64),
    ruleCatalogDigest: 'c'.repeat(64),
  },
  total: 7, filteredTotal: 7, limit: 100, offset: 0,
  filters: {},
  facets: {
    families: [], mechanisms: [], authorities: [],
    applicabilities: [], sourceStatuses: [],
    lifecycleStates: [],
  },
  items: [
    evaluatorItem('TOV_TITLE_LENGTH', 'Длина заголовка', 'TEXT_COMPOSITION'),
    evaluatorItem('TOV_QUESTION_MARK', 'Вопросительный знак', 'TEXT_COMPOSITION'),
    evaluatorItem('TOV_FRIENDLY_TONE', 'Дружелюбный тон', 'ADDRESS_STYLE', 'SEMANTIC'),
    evaluatorItem('TOV_PROMO_MECHANIC_CLARITY', 'Промо-механика', 'PROMO'),
    evaluatorItem('TOV_BRAND_SPELLING', 'Название бренда', 'BRAND_WORDS'),
    evaluatorItem('TOV_EMOJI_COUNT', 'Количество эмодзи', 'EMOJI'),
    evaluatorItem('TOV_HEALTH_CLAIM', 'Утверждения о здоровье', 'LEGAL_SENSITIVE'),
  ],
};

const draft = (revision = 1): PushProfileDraft => ({
  id: draftId,
  projectId,
  profileFamilyId: familyId,
  status: 'DRAFT',
  revision,
  form,
  validationState: 'DIRTY',
  validationIssues: [],
  configFingerprint: null,
  createdBy: 'owner',
  createdAt: '2026-08-04T00:00:00Z',
  updatedBy: 'owner',
  updatedAt: '2026-08-04T00:00:00Z',
});

const versionDetail = (): PushProfileVersionDetail => ({
  version: {
    profileFamilyId: familyId,
    profileId: '50000000-0000-0000-0000-000000000001',
    version: 1,
    name: 'Опубликованный Tone of Voice',
    description: null,
    availabilityStatus: 'PUBLISHED',
    defaultProfile: true,
    configFingerprint: '4'.repeat(64),
    policy: {},
    score: {
      definitionVersion: 'score-v1', reducerVersion: 'reducer-v1',
      formulaCode: 'TONE_OF_VOICE_WEIGHTED_PENALTY',
      weights: {}, rowThreshold: 70, batchThreshold: 80,
      reaction: 'SHOW', requestedAiMode: 'ADVISORY',
    },
    publishedBy: 'owner',
    publishedAt: '2026-08-04T00:00:00Z',
    retiredBy: null,
    retiredAt: null,
    retirementReasonCode: null,
  },
  form,
  formFingerprint: '5'.repeat(64),
  centralReferences: [],
  projectReferences: [],
});

describe('PushProfileWorkspace', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    Object.defineProperty(HTMLElement.prototype, 'scrollIntoView', {
      configurable: true,
      value: vi.fn(),
    });
    Object.defineProperty(HTMLElement.prototype, 'scrollTo', {
      configurable: true,
      value: vi.fn(),
    });
    window.localStorage.removeItem('push-quality-profile-editor-rail-width-v1');
    window.localStorage.removeItem('push-profile-draft-evaluators-page-size-v1');
    useTestCasesStore.getState().setSelectedProjectId(projectId);
    mocks.listProjects.mockResolvedValue([{ id: projectId, name: 'Проект' }]);
    mocks.getCatalog.mockResolvedValue(catalog);
    mocks.getCapabilities.mockResolvedValue(capabilities);
    mocks.listFamilies.mockResolvedValue([]);
    mocks.getDraft.mockResolvedValue({ resource: draft(), etag: '"push-profile-draft-v1-1"' });
    mocks.listReferenceState.mockResolvedValue([]);
    mocks.listReferenceVersions.mockResolvedValue([]);
    mocks.listVersions.mockResolvedValue([]);
    mocks.listEvaluators.mockResolvedValue(evaluatorCatalog);
    mocks.getEvaluator.mockResolvedValue({ versionHistory: [] });
    mocks.getPublication.mockRejectedValue({ status: 404 });
    mocks.getDefault.mockRejectedValue({ status: 404 });
    mocks.confirmAction.mockResolvedValue(false);
    mocks.previewFormula.mockImplementation((
      _project: string,
      formula: NonNullable<PushProfileForm['scoreFormula']>,
      evaluatorScores: Record<string, number>,
    ) => Promise.resolve({
      contractVersion: 'push-score-formula-preview-v1',
      engineVersion: 'push-weighted-group-score-v1',
      formulaDigest: 'a'.repeat(64),
      score: evaluatorScores.TOV_TITLE_LENGTH ?? 0.75,
      displayScore: (evaluatorScores.TOV_TITLE_LENGTH ?? 0.75) * 100,
      bandCode: 'HIGH',
      groups: formula.groups.map(group => ({
        groupId: group.groupId,
        label: group.label,
        configuredWeight: group.weight,
        score: evaluatorScores.TOV_TITLE_LENGTH ?? 0.75,
        displayScore: (evaluatorScores.TOV_TITLE_LENGTH ?? 0.75) * 100,
        weightedContribution: evaluatorScores.TOV_TITLE_LENGTH ?? 0.75,
      })),
      evaluators: formula.evaluatorWeights.map(weight => ({
        evaluatorCode: weight.evaluatorCode,
        evaluatorVersionId: weight.evaluatorVersionId,
        groupId: weight.groupId,
        rawScore: evaluatorScores[weight.evaluatorCode] ?? 0.75,
        effectiveWeight: 1,
        weightedContribution: evaluatorScores[weight.evaluatorCode] ?? 0.75,
      })),
    }));
  });

  afterEach(() => {
    cleanup();
    vi.restoreAllMocks();
    delete (HTMLElement.prototype as { scrollIntoView?: unknown }).scrollIntoView;
    delete (HTMLElement.prototype as { scrollTo?: unknown }).scrollTo;
    window.history.replaceState({}, '', '/');
  });

  it('creates a recommended draft from the catalog and opens the unified editor', async () => {
    mocks.createDraft.mockResolvedValue({ resource: draft(), etag: '"push-profile-draft-v1-1"' });
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Tone of Voice профиль',
      description: 'Серверный профиль',
      status: 'PUBLISHED',
      draftId: null,
      draftRevision: null,
      latestProfileId: '50000000-0000-0000-0000-000000000001',
      latestVersion: 1,
      defaultProfile: true,
      createdAt: '2026-08-03T23:59:58Z',
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    }]);
    localStorage.setItem('table-settings-push-profile-v1-catalog', JSON.stringify({
      columns: [
        { key: 'checkbox', visible: true, order: 0 },
        { key: 'name', visible: true, order: 1 },
        { key: 'status', visible: true, order: 2 },
        { key: 'updatedAt', visible: true, order: 3 },
        { key: 'actions', visible: true, order: 4 },
      ],
    }));
    window.history.replaceState({}, '', `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`);
    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByRole('heading', { name: 'Профили проверок' })).toBeTruthy();
    const profileTable = screen.getByRole('table', {
      name: 'Профили проверок',
    });
    const profileTimes = profileTable.querySelectorAll('time');
    expect(profileTimes).toHaveLength(2);
    expect(Array.from(profileTimes).every(time => (
      /^0[34]\.08\.2026 \d{2}:\d{2}:\d{2}$/.test(time.textContent ?? '')
    ))).toBe(true);
    const profileHeader = within(profileTable).getByRole('columnheader', {
      name: 'Профиль',
    });
    expect(profileHeader.querySelector('button')).toBeTruthy();
    expect(profileHeader.getAttribute('aria-sort')).toBe('ascending');
    expect(within(profileTable).getAllByRole('columnheader').map(
      header => header.textContent,
    )).toEqual([
      '',
      'Профиль',
      'Описание',
      'Статус',
      'Версия',
      'Назначение',
      'Создано',
      'Обновлено',
      '',
    ]);
    expect(within(profileTable).getByRole('columnheader', { name: 'Статус' })
      .querySelector('button')).toBeTruthy();
    expect(within(profileTable).getByRole('columnheader', { name: 'Обновлено' })
      .querySelector('button')).toBeTruthy();
    const publishedStatus = within(profileTable).getByText('Опубликован').closest(
      '[data-table-status-badge="true"]',
    ) as HTMLElement;
    expect(publishedStatus.getAttribute('data-tone')).toBe('success');
    expect(publishedStatus.closest('[role="cell"]')?.textContent)
      .toBe('Опубликован');
    expect(within(profileTable).getByText('Серверный профиль')).toBeTruthy();
    expect(within(profileTable).getByText('v1')).toBeTruthy();
    expect(within(profileTable).getByText('По умолчанию')).toBeTruthy();
    const profileCheckboxes = within(profileTable).getAllByRole('checkbox');
    expect(profileCheckboxes).toHaveLength(2);
    fireEvent.click(profileCheckboxes[1]);
    expect((profileCheckboxes[1] as HTMLInputElement).checked).toBe(true);
    expect(screen.getByRole('navigation', {
      name: 'Навигация по страницам таблицы',
    })).toBeTruthy();
    expect(screen.queryByText(/Произвольный JSON отключён/)).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Создать профиль' }));
    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}`,
    ));
    expect(window.location.search).toContain(`projectId=${projectId}`);
    expect(mocks.createDraft).toHaveBeenCalledWith(projectId, 'RECOMMENDED', 'test-create');
    expect(await screen.findByRole('heading', { name: 'Проверки' })).toBeTruthy();
    expect(screen.queryByRole('heading', { name: 'Создать профиль проверки' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Создать рекомендуемый черновик' })).toBeNull();
  });

  it('keeps cached profiles visible when every active profile request fails', async () => {
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Кешированный Tone of Voice профиль',
      description: 'Данные должны пережить потерю связи',
      status: 'PUBLISHED',
      draftId: null,
      draftRevision: null,
      latestProfileId: '50000000-0000-0000-0000-000000000001',
      latestVersion: 1,
      defaultProfile: true,
      createdAt: '2026-08-03T23:59:58Z',
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    }]);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );
    const { queryClient } = renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByText('Кешированный Tone of Voice профиль'))
      .toBeTruthy();

    const offline = new Error('network unavailable');
    mocks.getCatalog.mockRejectedValue(offline);
    mocks.getCapabilities.mockRejectedValue(offline);
    mocks.listFamilies.mockRejectedValue(offline);
    await queryClient.refetchQueries({ type: 'active' });

    await waitFor(() => expect(screen.getByText(
      'Показаны ранее загруженные профили. Обновление временно недоступно.',
    )).toBeTruthy());
    expect(screen.getByText('Кешированный Tone of Voice профиль')).toBeTruthy();
    expect(screen.getByRole('table', {
      name: 'Профили проверок',
    })).toBeTruthy();
  });

  it('shows 50 profiles on the first page by default', async () => {
    mocks.listFamilies.mockResolvedValue(Array.from({ length: 51 }, (_, index) => ({
      profileFamilyId: `30000000-0000-0000-0000-${String(index + 1).padStart(12, '0')}`,
      name: `Профиль ${index + 1}`,
      description: `Описание профиля ${index + 1}`,
      status: 'PUBLISHED',
      draftId: null,
      draftRevision: null,
      latestProfileId: `50000000-0000-0000-0000-${String(index + 1).padStart(12, '0')}`,
      latestVersion: 1,
      defaultProfile: index === 0,
      createdAt: '2026-08-03T23:59:58Z',
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    })));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByRole('button', {
      name: 'Изменить количество отображаемых строк: Показано 1-50 из 51',
    })).toBeTruthy();
    expect(within(screen.getByRole('table', {
      name: 'Профили проверок',
    })).getAllByRole('row')).toHaveLength(51);
  });

  it('opens an existing draft when the profile name is clicked', async () => {
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Профиль с черновиком',
      description: 'Редактируемая версия',
      status: 'DRAFT',
      draftId,
      draftRevision: 1,
      latestProfileId: null,
      latestVersion: null,
      defaultProfile: false,
      createdAt: '2026-08-03T23:59:58Z',
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    }]);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);
    const profileLink = await screen.findByRole('link', {
      name: 'Профиль с черновиком',
    });
    const profileRow = profileLink.closest<HTMLElement>(
      '[data-table-row="true"]',
    );
    const statusCell = profileRow?.querySelector<HTMLElement>(
      '[data-column-key="status"]',
    );
    expect(profileRow).toBeTruthy();
    expect(statusCell).toBeTruthy();
    expect(profileLink.className).toContain('profileNameLink');

    fireEvent.click(statusCell as HTMLElement);
    expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/profiles',
    );

    fireEvent.click(profileLink);

    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}`,
    ));
    expect(window.location.search).toContain(`projectId=${projectId}`);
  });

  it('redirects the retired new-profile route without creating data', async () => {
    window.history.replaceState({}, '', `/ai-agent-testing/push-quality/profiles/new?projectId=${projectId}`);
    renderPushQualityTest(<PushProfileBuilderPage />);

    await waitFor(() => expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/profiles',
    ));
    expect(window.location.search).toContain(`projectId=${projectId}`);
    expect(mocks.createDraft).not.toHaveBeenCalled();
    expect(await screen.findByRole('heading', { name: 'Профили проверок' })).toBeTruthy();
  });

  it('keeps the profile catalog available when draft creation fails', async () => {
    mocks.createDraft.mockRejectedValue(new Error('draft service unavailable'));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const createButton = await screen.findByRole('button', { name: 'Создать профиль' });
    fireEvent.click(createButton);

    expect(await screen.findByText('Не удалось создать профиль')).toBeTruthy();
    expect(screen.getByText(/draft service unavailable.*Повторите попытку/)).toBeTruthy();
    expect(window.location.pathname).toBe('/ai-agent-testing/push-quality/profiles');
    expect(screen.getByRole('table', { name: 'Профили проверок' })).toBeTruthy();
    expect((screen.getByRole('button', { name: 'Создать профиль' }) as HTMLButtonElement).disabled)
      .toBe(false);
  });

  it('keeps evaluator configuration in the library and removes legacy profile sections', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByRole('heading', {
      name: 'Проверки',
    })).toBeTruthy();
    const splitLayout = document.querySelector<HTMLElement>(
      '[data-push-profile-draft-layout="split"]',
    );
    expect(splitLayout).not.toBeNull();
    expect(within(splitLayout!).getByRole('complementary', {
      name: 'Сводка профиля',
    })).toBeTruthy();
    expect(await within(splitLayout!).findByRole('table', {
      name: 'Проверки профиля',
    })).toBeTruthy();
    const railSeparator = within(splitLayout!).getByRole('separator', {
      name: 'Изменить ширину сводки профиля',
    });
    expect(railSeparator.getAttribute('aria-orientation')).toBe('vertical');
    expect(railSeparator.getAttribute('aria-valuenow')).toBe('304');
    fireEvent.keyDown(railSeparator, { key: 'ArrowLeft' });
    expect(railSeparator.getAttribute('aria-valuenow')).toBe('328');
    const draftActions = await screen.findByRole('group', { name: 'Действия с черновиком' });
    expect(within(draftActions).getByRole('button', { name: 'Проверить черновик' })).toBeTruthy();
    expect(within(draftActions).getByRole('button', { name: 'Опубликовать профиль' })).toBeTruthy();
    expect(draftActions.closest('[data-push-quality-navigation-row="true"]')).toBeTruthy();
    const draftNavigation = screen.getByRole('navigation', {
      name: 'Разделы черновика профиля',
    });
    expect(draftNavigation.closest('[data-push-quality-layout]')
      ?.getAttribute('data-push-quality-layout')).toBe('detail-first');
    expect(within(draftNavigation).getAllByRole('link')).toHaveLength(4);
    expect(within(draftNavigation).queryByRole('link', { name: 'Оценки' })).toBeNull();
    for (const [name, panelId] of [
      ['Название и область применения', 'profile-draft-section-identity'],
      ['Проверки', 'profile-draft-section-evaluators'],
      ['Расчёт оценки', 'profile-draft-section-formula'],
      ['Проверка и публикация', 'profile-draft-section-publication'],
    ] as const) {
      expect(document.getElementById(panelId)).toBeTruthy();
      fireEvent.click(within(draftNavigation).getByRole('link', { name }));
      await waitFor(() => expect(window.location.hash).toBe(`#${panelId}`));
      expect(within(draftNavigation).getByRole('link', {
        name,
        current: 'location',
      })).toBeTruthy();
    }
    for (const heading of [
      'Название профиля',
      'Проверки',
      'Расчёт оценки',
      'Проверка и публикация',
    ] as const) {
      expect(screen.getByRole('heading', { name: heading })).toBeTruthy();
    }
    expect(within(draftNavigation).queryByRole('link', { name: /Tone of Voice/i })).toBeNull();
    expect(within(draftNavigation).queryByRole('link', { name: /Калибровка|Проверка точности/i })).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Правила Tone of Voice' })).toBeNull();
    expect(screen.queryByRole('button', { name: /Быстрая проверка|Полная калибровка/i })).toBeNull();
    expect(screen.getByText(/выберите проверки и версии, которые войдут в профиль/i)).toBeTruthy();
    expect(screen.getByText(/после публикации эта версия станет неизменяемой/i)).toBeTruthy();
    expect(screen.queryByText(/advisory|backend|coverage/i)).toBeNull();
  });

  it('explains the consequence before abandoning a draft', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    fireEvent.click(await screen.findByRole('button', {
      name: 'Отказаться от черновика',
    }));

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledWith({
      title: 'Отказаться от черновика?',
      message: 'Черновик станет недоступен для редактирования. Опубликованные версии профиля не изменятся.',
      confirmLabel: 'Отказаться от черновика',
      cancelLabel: 'Остаться в редакторе',
      tone: 'warning',
    }));
    expect(mocks.abandonDraft).not.toHaveBeenCalled();
  });

  it('keeps shared table selection synchronized with evaluator bindings', async () => {
    mocks.getDraft.mockResolvedValue({
      resource: {
        ...draft(),
        form: { ...form, evaluatorBindings: [] },
      },
      etag: '"push-profile-draft-v1-1"',
    });
    mocks.listEvaluators.mockResolvedValue({
      ...evaluatorCatalog,
      items: evaluatorCatalog.items.map((evaluator, index) => ({
        ...evaluator,
        versionRef: {
          ...evaluator.versionRef,
          evaluatorVersionId: `40000000-0000-4000-8000-${String(index + 1).padStart(12, '0')}`,
        },
      })),
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const table = await screen.findByRole('table', { name: 'Проверки профиля' });
    expect(screen.getByText('Выбрано 0 проверок')).toBeTruthy();

    fireEvent.click(within(table).getByRole('checkbox', { name: 'Выбрать все строки' }));

    await waitFor(() => expect(screen.getByText('Выбрано 7 проверок')).toBeTruthy());
    expect(within(table).getAllByRole('checkbox').slice(1).every(checkbox => (
      (checkbox as HTMLInputElement).checked
    ))).toBe(true);

    fireEvent.click(within(table).getByRole('checkbox', {
      name: 'Выбрать строку TOV_FRIENDLY_TONE',
    }));

    await waitFor(() => expect(screen.getByText('Выбрано 6 проверок')).toBeTruthy());
  });

  it('drops hidden inactive evaluator bindings when table selection changes', async () => {
    mocks.getDraft.mockResolvedValue({
      resource: {
        ...draft(),
        form: {
          ...form,
          evaluatorBindings: [
            ...form.evaluatorBindings,
            {
              evaluatorCode: 'TOV_QUESTION_MARK',
              evaluatorVersionId: '43000000-0000-4000-8000-000000000002',
            },
            {
              evaluatorCode: 'TOV_RETIRED_EVALUATOR',
              evaluatorVersionId: '43000000-0000-4000-8000-000000000001',
            },
          ],
        },
      },
      etag: '"push-profile-draft-v1-1"',
    });
    mocks.updateDraft.mockImplementation((
      _project: string,
      _draft: string,
      _etag: string,
      submittedForm: PushProfileForm,
    ) => Promise.resolve({
      resource: { ...draft(2), form: submittedForm },
      etag: '"push-profile-draft-v1-2"',
    }));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const table = await screen.findByRole('table', { name: 'Проверки профиля' });
    fireEvent.click(within(table).getByRole('checkbox', {
      name: 'Выбрать строку TOV_QUESTION_MARK',
    }));
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить черновик' }));

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1));
    const savedForm = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(savedForm.evaluatorBindings).toEqual(form.evaluatorBindings);
  });

  it('shows the draft profile name as the current breadcrumb', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const breadcrumbs = await screen.findByRole('navigation', {
      name: 'Хлебные крошки',
    });
    await within(breadcrumbs).findByRole('heading', {
      name: form.name,
      level: 1,
    });
    expect(within(breadcrumbs).getAllByRole('link').map(link => link.textContent))
      .toEqual(['Аудит push-контента', 'Профили проверки', form.name]);
    expect(within(breadcrumbs).getByRole('link', {
      name: form.name,
      current: 'page',
    })).toBeTruthy();
  });

  it('uses feature and global components for publication states', async () => {
    mocks.getDraft.mockResolvedValue({
      resource: {
        ...draft(),
        form: { ...form, name: '' },
        validationState: 'INVALID',
        validationIssues: [{
          severity: 'ERROR',
          code: 'PROFILE_EVALUATORS_REQUIRED',
          fieldPath: 'evaluatorBindings',
          message: 'В профиле не выбрано ни одной проверки.',
          correction: 'Выберите хотя бы одну проверку.',
        }],
      },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`
        + '#profile-draft-section-publication',
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const publication = await screen.findByRole('region', {
      name: 'Проверка и публикация',
    });
    expect(publication.querySelector('[data-app-status-badge="true"]')).toBeTruthy();
    expect(publication.querySelector('[data-profile-notice="warning"]')).toBeTruthy();
    expect(publication.querySelector('[data-profile-notice="informative"]')).toBeTruthy();
    expect(publication.querySelector(
      '[data-app-status-badge="true"][data-variant]',
    )).toBeTruthy();
    const nameInput = screen.getByRole('textbox', { name: 'Название профиля' });
    const nameErrorId = nameInput.getAttribute('aria-errormessage');
    const nameError = nameErrorId ? document.getElementById(nameErrorId) : null;
    expect(nameInput.getAttribute('aria-invalid')).toBe('true');
    expect(nameError?.textContent).toBe('Укажите название профиля.');
    expect(nameError?.getAttribute('role')).toBe('alert');
    expect(within(publication).getByText('Проверки')).toBeTruthy();
    expect(publication.textContent).not.toContain('evaluatorBindings');
  });

  it('realigns a formula deep link after evaluator content has loaded', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}#profile-draft-section-formula`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    await screen.findByRole('heading', { name: 'Расчёт оценки' });
    await waitFor(() => expect(HTMLElement.prototype.scrollTo).toHaveBeenCalledWith({
      behavior: 'auto',
      top: 0,
    }));
  });

  it('asks before leaving a draft with unsaved changes', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const nameInput = await screen.findByRole('textbox', { name: 'Название профиля' });
    fireEvent.change(nameInput, { target: { value: 'Локально изменённый профиль' } });
    const breadcrumbs = screen.getByRole('navigation', { name: 'Хлебные крошки' });
    const catalogLink = within(breadcrumbs).getByRole('link', { name: 'Профили проверки' });

    fireEvent.click(catalogLink);

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledOnce());
    expect(window.location.pathname).toContain(`/profiles/drafts/${draftId}`);

    mocks.confirmAction.mockResolvedValueOnce(true);
    fireEvent.click(catalogLink);

    await waitFor(() => expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/profiles',
    ));
  });

  it('removes stale reference bindings when the evaluator version changes', async () => {
    const previousVersionId = '41000000-0000-4000-8000-000000000013';
    const currentVersionId = '41000000-0000-4000-8000-000000000014';
    const evaluator = {
      ...evaluatorItem(
        'TOV_METAPHOR_NATURALNESS',
        'Естественность метафоры',
        'LEXICAL_STYLE',
        'SEMANTIC',
      ),
      lifecycleState: 'ACTIVE',
      definitionRevision: 14,
      definitionEtag: '"push-evaluator-definition-v1-14"',
      requiredReferenceTypes: [],
      versionRef: {
        policyId: 'push-tov-policy-ru',
        policyVersion: 'stored-evaluator-version-14',
        policyDigest: 'a'.repeat(64),
        evaluatorCode: 'TOV_METAPHOR_NATURALNESS',
        evaluatorVersionId: currentVersionId,
        definitionDigest: 'b'.repeat(64),
      },
    };
    const staleForm: PushProfileForm = {
      ...form,
      evaluatorBindings: [{
        evaluatorCode: evaluator.evaluatorCode,
        evaluatorVersionId: previousVersionId,
        referenceBindings: {
          EDITORIAL_LEXICON: '42000000-0000-4000-8000-000000000001',
        },
      }],
    };
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: staleForm },
      etag: '"push-profile-draft-v1-1"',
    });
    mocks.listEvaluators.mockResolvedValue({
      ...evaluatorCatalog,
      total: 1,
      filteredTotal: 1,
      items: [evaluator],
    });
    mocks.getEvaluator.mockResolvedValue({
      summary: evaluator,
      contextRequirements: [],
      referenceRequirements: [],
      ownership: {
        sourceDecisionOwner: 'EDITORIAL_POLICY_OWNER',
        findingOwner: 'EDITORIAL_POLICY_OWNER',
        penaltyOwner: 'EDITORIAL_POLICY_OWNER',
      },
      sourceClauses: [],
      implementation: {
        mechanisms: ['SEMANTIC'],
        deterministicImplementationVersion: '',
        semanticTaskType: 'METAPHOR_NATURALNESS',
        promptView: '',
        executableCodeExposed: false,
      },
      versionHistory: [
        evaluator.versionRef,
        {
          ...evaluator.versionRef,
          policyVersion: 'stored-evaluator-version-13',
          evaluatorVersionId: previousVersionId,
        },
      ],
      securityDisclosure: {
        rawPromptIncluded: false,
        protectedEnvelopeIncluded: false,
        providerPayloadIncluded: false,
        chainOfThoughtIncluded: false,
      },
    });
    mocks.updateDraft.mockImplementation((
      _project: string,
      _draft: string,
      _etag: string,
      submittedForm: PushProfileForm,
    ) => Promise.resolve({
      resource: { ...draft(2), form: submittedForm },
      etag: '"push-profile-draft-v1-2"',
    }));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    fireEvent.change(await screen.findByRole('combobox', {
      name: 'Версия проверки «Естественность метафоры»',
    }), { target: { value: currentVersionId } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить черновик' }));

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1));
    const savedForm = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(savedForm.evaluatorBindings).toEqual([{
      evaluatorCode: evaluator.evaluatorCode,
      evaluatorVersionId: currentVersionId,
      referenceBindings: {},
    }]);
  });

  it('builds and saves a typed numeric score formula with exact evaluator pins', async () => {
    mocks.updateDraft.mockImplementation((
      _project: string,
      _draft: string,
      _etag: string,
      submittedForm: PushProfileForm,
    ) => Promise.resolve({
      resource: { ...draft(2), form: submittedForm },
      etag: '"push-profile-draft-v1-2"',
    }));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    fireEvent.click(await screen.findByRole('button', {
      name: 'Настроить расчёт оценки',
    }));

    expect(screen.getByText(/Итог зависит от веса проверок внутри групп/)).toBeTruthy();
    expect(screen.getAllByText('100%', { selector: 'strong' })).toHaveLength(2);
    expect(screen.getByRole('table', {
      name: 'Проверки группы Общее качество',
    })).toBeTruthy();
    expect(screen.getByRole('searchbox', {
      name: 'Поиск проверок в группе Общее качество',
    })).toBeTruthy();
    const workspace = document.querySelector<HTMLElement>(
      '[data-push-profile-v1-ui="api-backed-v1"]',
    );
    expect(workspace).not.toBeNull();
    workspace!.style.overflowY = 'auto';
    Object.defineProperties(workspace!, {
      clientHeight: { configurable: true, value: 600 },
      scrollHeight: { configurable: true, value: 1600 },
      scrollTop: { configurable: true, value: 0, writable: true },
    });
    const formulaTable = screen.getByRole('table', {
      name: 'Проверки группы Общее качество',
    });
    const verticalWheel = createEvent.wheel(formulaTable, { cancelable: true });
    Object.defineProperties(verticalWheel, {
      deltaMode: { configurable: true, value: 0 },
      deltaX: { configurable: true, value: 0 },
      deltaY: { configurable: true, value: 120 },
    });
    fireEvent(formulaTable, verticalWheel);
    expect(workspace!.scrollTop).toBe(120);
    expect(verticalWheel.defaultPrevented).toBe(true);
    expect(screen.getByText('TOV_TITLE_LENGTH', { selector: 'code' })).toBeTruthy();
    expect((screen.getByRole('spinbutton', {
      name: 'Вес проверки TOV_TITLE_LENGTH',
    }) as HTMLInputElement).value).toBe('100');
    await waitFor(() => expect(mocks.previewFormula).toHaveBeenCalledWith(
      projectId,
      expect.objectContaining({ schemaVersion: 'push-profile-score-formula-v2' }),
      { TOV_TITLE_LENGTH: 0.75 },
    ));
    expect(await screen.findByText('Итоговая оценка: 75')).toBeTruthy();
    expect(screen.getByText(`Контрольная сумма: ${'a'.repeat(64)}`)).toBeTruthy();

    fireEvent.change(screen.getByRole('spinbutton', {
      name: 'Минимальное покрытие расчёта оценки',
    }), { target: { value: '0.8' } });
    fireEvent.change(screen.getByRole('textbox', {
      name: 'Название группы QUALITY',
    }), { target: { value: 'Качество сообщения' } });
    fireEvent.click(screen.getByRole('button', { name: 'Сохранить черновик' }));

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1));
    const savedForm = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(savedForm.scoreFormula).toEqual(expect.objectContaining({
      schemaVersion: 'push-profile-score-formula-v2',
      reducer: 'WEIGHTED_MEAN',
      minimumCoverage: 0.8,
      missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
    }));
    expect(savedForm.scoreFormula?.groups).toEqual([{
      groupId: 'QUALITY', label: 'Качество сообщения', weight: 100, order: 0,
    }]);
    expect(savedForm.scoreFormula?.evaluatorWeights).toEqual([{
      evaluatorCode: 'TOV_TITLE_LENGTH',
      evaluatorVersionId: deterministicVersionId,
      groupId: 'QUALITY',
      weight: 100,
    }]);
    expect(savedForm.scoreFormula?.displayBands.map(band => band.bandCode))
      .toEqual(['LOW', 'MEDIUM', 'HIGH']);
  });

  it('allows editing but blocks publication without the separate publication permission', async () => {
    mocks.getCapabilities.mockResolvedValue({
      ...capabilities,
      operations: capabilities.operations.map((operation) => (
        operation.code === 'PUBLISH_PROFILE'
          ? {
            ...operation,
            authorized: false,
            allowed: false,
            requiredPermission: 'PUSH_QUALITY_PROFILE_PUBLISH',
            reasonCode: 'PERMISSION_REQUIRED',
          }
          : operation
      )),
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    const draftActions = await screen.findByRole('group', {
      name: 'Действия с черновиком',
    });
    const validateButton = await within(draftActions).findByRole(
      'button',
      { name: 'Проверить черновик' },
      { timeout: 5_000 },
    ) as HTMLButtonElement;
    const publishButton = await within(draftActions).findByRole(
      'button',
      { name: 'Опубликовать профиль' },
      { timeout: 5_000 },
    ) as HTMLButtonElement;

    expect(validateButton.disabled).toBe(false);
    expect(publishButton.disabled).toBe(true);
    expect(screen.getByText(
      'У вас нет права на публикацию профиля. Черновик можно сохранить и проверить.',
    ).closest('[role="note"]')).toBeTruthy();
  });

  it('shows published evaluator bindings in a readable table', async () => {
    const detail = versionDetail();
    mocks.getVersion.mockResolvedValue(detail);
    mocks.listVersions.mockResolvedValue([detail.version]);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}/versions/1?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    const table = await screen.findByRole('table', { name: 'Проверки и версии' });
    const backButton = screen.getByRole('link', { name: 'К профилям' });
    const sectionNavigation = screen.getByRole('navigation', {
      name: 'Разделы аудита push-контента',
    });
    expect(sectionNavigation.closest('[data-push-quality-layout]')
      ?.getAttribute('data-push-quality-layout')).toBe('detail-first');
    expect(sectionNavigation.parentElement?.contains(backButton)).toBe(true);
    expect(screen.getByText('Сохранённая конфигурация · только чтение')
      .closest('header')?.contains(backButton)).toBe(false);
    expect(within(table).getByText('Длина заголовка')).toBeTruthy();
    expect(within(table).getByText('Длина заголовка: описание')).toBeTruthy();
    expect(within(table).getByText('TOV_TITLE_LENGTH')).toBeTruthy();
    expect(within(table).getByText('TEXT_COMPOSITION')).toBeTruthy();
    expect(within(table).getByText(deterministicVersionId)).toBeTruthy();
  });

  it('keeps exact published binding data when evaluator names are unavailable', async () => {
    const detail = versionDetail();
    mocks.getVersion.mockResolvedValue(detail);
    mocks.listVersions.mockResolvedValue([detail.version]);
    mocks.listEvaluators.mockRejectedValue(new Error('catalog unavailable'));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}/versions/1?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    const table = await screen.findByRole('table', { name: 'Проверки и версии' });
    expect(within(table).getAllByText('TOV_TITLE_LENGTH')).toHaveLength(2);
    expect(within(table).getByText(deterministicVersionId)).toBeTruthy();
    expect(await screen.findByText(/точные коды и версии сохранены ниже без потери данных/i))
      .toBeTruthy();
  });

  it('creates the next mutable version from the immutable publication', async () => {
    const detail = versionDetail();
    mocks.getVersion.mockResolvedValue(detail);
    mocks.listVersions.mockResolvedValue([detail.version]);
    mocks.createVersionDraft.mockResolvedValue({
      resource: draft(),
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}/versions/1?projectId=${projectId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    fireEvent.click(await screen.findByRole('button', {
      name: 'Создать следующую версию',
    }));

    await waitFor(() => expect(mocks.createVersionDraft).toHaveBeenCalledWith(
      projectId,
      familyId,
      1,
      'test-new-version',
    ));
    expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/drafts/${draftId}`,
    );
  });

});
