import {
  act,
  cleanup,
  createEvent,
  fireEvent,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useUserStore } from '../../state/useUserStore';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import { useRouter } from '../../hooks/useRouter';
import { ApiError } from '../../api';
import { PushProfileBuilderPage } from './PushProfileBuilderPage';
import { formatPushEvaluatorCount } from './profile/PushProfileDraftEditor';
import { renderPushQualityTest } from './pushQualityTestHarness';
import type {
  PushProfileCapabilities,
  PushProfileCatalog,
  PushProfileDraft,
  PushProfileForm,
  PushProfileVersionDetail,
} from './pushProfileApi';
import {
  defaultPushScoreDecisionPolicy,
  matchesPushScoreThreshold,
} from './pushProfileDecisionPolicy';
import type { PushDecisionScenarioPreviewRequest } from './pushProfileDecisionPreview';

const mocks = vi.hoisted(() => ({
  listProjects: vi.fn(),
  getCatalog: vi.fn(),
  getCapabilities: vi.fn(),
  listFamilies: vi.fn(),
  createDraft: vi.fn(),
  createVersionDraft: vi.fn(),
  reopenAbandonedDraft: vi.fn(),
  getDraft: vi.fn(),
  updateDraft: vi.fn(),
  validateDraft: vi.fn(),
  abandonDraft: vi.fn(),
  removeFamily: vi.fn(),
  publishDraft: vi.fn(),
  previewDecisionScenario: vi.fn(),
  listVersions: vi.fn(),
  listAudits: vi.fn(),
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
  createIdempotencyKey: vi.fn(),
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
  reopenPushProfileAbandonedDraft: mocks.reopenAbandonedDraft,
  getPushProfileDraft: mocks.getDraft,
  updatePushProfileDraft: mocks.updateDraft,
  validatePushProfileDraft: mocks.validateDraft,
  abandonPushProfileDraft: mocks.abandonDraft,
  deletePushProfileFamily: mocks.removeFamily,
  publishPushProfileDraft: mocks.publishDraft,
  previewPushProfileDecisionScenario: mocks.previewDecisionScenario,
  listPushProfileVersions: mocks.listVersions,
  listAllPushProfileVersions: mocks.listVersions,
  listPushProfileAudits: mocks.listAudits,
  getPushProfileVersion: mocks.getVersion,
  makeDefaultPushProfileVersion: mocks.makeDefault,
  retirePushProfileVersion: mocks.retire,
  listPushProjectDictionaries: mocks.listReferenceState,
  listPushProjectDictionaryVersions: mocks.listReferenceVersions,
  createPushProjectDictionaryDraft: mocks.createReferenceDraft,
  updatePushProjectDictionaryDraft: mocks.updateReferenceDraft,
  publishPushProjectDictionaryDraft: mocks.publishReferenceDraft,
  createPushProfileIdempotencyKey: mocks.createIdempotencyKey,
}));

vi.mock('./pushEvaluatorApi', () => ({
  listPushEvaluators: mocks.listEvaluators,
  getPushEvaluator: mocks.getEvaluator,
}));

vi.mock('./PushGlobalEvaluatorCatalogPage', () => ({
  PushGlobalEvaluatorEditor: ({
    evaluatorCode,
    readOnly,
  }: {
    evaluatorCode: string;
    readOnly?: boolean;
  }) => (
    <div data-editor-read-only={readOnly ? 'true' : 'false'}>
      <span>Редактор {evaluatorCode}</span>
    </div>
  ),
}));

vi.mock('./PushEvaluatorReviewComments', () => ({
  PushEvaluatorReviewComments: ({ evaluatorCode }: { evaluatorCode: string }) => (
    <div>Отзывы для {evaluatorCode}</div>
  ),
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
  lifecycleState: 'ACTIVE' as const,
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

const weightedConfiguredForm = (): PushProfileForm => {
  const evaluatorBindings = [
    {
      evaluatorCode: 'TOV_TITLE_LENGTH',
      evaluatorVersionId: deterministicVersionId,
      referenceBindings: { BRAND_DICTIONARY: '74000000-0000-4000-8000-000000000007' },
    },
    {
      evaluatorCode: 'TOV_QUESTION_MARK',
      evaluatorVersionId: '44000000-0000-4000-8000-000000000002',
      referenceBindings: {},
    },
    {
      evaluatorCode: 'TOV_PROMO_MECHANIC_CLARITY',
      evaluatorVersionId: '44000000-0000-4000-8000-000000000003',
      referenceBindings: { EXCEPTIONS: '74000000-0000-4000-8000-000000000008' },
    },
  ];
  const scoreFormula: NonNullable<PushProfileForm['scoreFormula']> = {
    schemaVersion: 'push-profile-score-formula-v2',
    reducer: 'WEIGHTED_MEAN',
    groups: [
      { groupId: 'QUALITY', label: 'Качество', weight: 70, order: 0 },
      { groupId: 'PROMO', label: 'Промо', weight: 30, order: 1 },
    ],
    evaluatorWeights: [
      {
        evaluatorCode: evaluatorBindings[0].evaluatorCode,
        evaluatorVersionId: evaluatorBindings[0].evaluatorVersionId,
        groupId: 'QUALITY',
        weight: 60,
      },
      {
        evaluatorCode: evaluatorBindings[1].evaluatorCode,
        evaluatorVersionId: evaluatorBindings[1].evaluatorVersionId,
        groupId: 'QUALITY',
        weight: 40,
      },
      {
        evaluatorCode: evaluatorBindings[2].evaluatorCode,
        evaluatorVersionId: evaluatorBindings[2].evaluatorVersionId,
        groupId: 'PROMO',
        weight: 100,
      },
    ],
    missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
    minimumCoverage: 0.9,
    displayBands: [
      { bandCode: 'LOW', label: 'Низкое качество', lowerInclusive: 0, upperExclusive: 0.5, colorToken: 'danger' },
      { bandCode: 'MEDIUM', label: 'Требует внимания', lowerInclusive: 0.5, upperExclusive: 0.8, colorToken: 'warning' },
      { bandCode: 'HIGH', label: 'Высокое качество', lowerInclusive: 0.8, upperExclusive: 1, colorToken: 'success' },
    ],
    roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
  };
  const decisionPolicy: NonNullable<PushProfileForm['decisionPolicy']> = {
    ...defaultPushScoreDecisionPolicy({ scoreFormula, evaluatorBindings }),
    floorRules: [
      {
        scope: 'EVALUATOR',
        targets: ['TOV_PROMO_MECHANIC_CLARITY'],
        minimumScore: 0.75,
        operator: 'GREATER_THAN_OR_EQUAL',
        onBreach: 'REVIEW',
        allowAdvisory: false,
        hardGate: false,
      },
      {
        scope: 'GROUP',
        targets: ['PROMO'],
        minimumScore: 0.75,
        operator: 'GREATER_THAN_OR_EQUAL',
        onBreach: 'REVIEW',
        allowAdvisory: false,
        hardGate: false,
      },
    ],
  };
  return { ...form, evaluatorBindings, scoreFormula, decisionPolicy };
};

const draft = (revision = 1): PushProfileDraft => ({
  id: draftId,
  projectId,
  profileFamilyId: familyId,
  baseProfileId: null,
  baseProfileVersion: null,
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

const DraftRouteControl = ({ target }: { target: string }) => {
  const { navigate } = useRouter();
  return <button type="button" onClick={() => navigate(target)}>Открыть другой черновик</button>;
};

describe('PushProfileWorkspace', () => {
  it('uses Russian word forms for the count of checks in a group', () => {
    expect(formatPushEvaluatorCount(0)).toBe('0 проверок');
    expect(formatPushEvaluatorCount(1)).toBe('1 проверка');
    expect(formatPushEvaluatorCount(2)).toBe('2 проверки');
    expect(formatPushEvaluatorCount(5)).toBe('5 проверок');
    expect(formatPushEvaluatorCount(21)).toBe('21 проверка');
    expect(formatPushEvaluatorCount(12)).toBe('12 проверок');
  });

  beforeEach(() => {
    vi.clearAllMocks();
    const tooltipRoot = document.createElement('div');
    tooltipRoot.id = 'tooltip-root';
    document.body.appendChild(tooltipRoot);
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
    window.localStorage.removeItem('push-profile-draft-evaluators-grouping');
    useTestCasesStore.getState().setSelectedProjectId(projectId);
    mocks.listProjects.mockResolvedValue([{ id: projectId, name: 'Проект' }]);
    mocks.getCatalog.mockResolvedValue(catalog);
    mocks.getCapabilities.mockResolvedValue(capabilities);
    mocks.listFamilies.mockResolvedValue([]);
    mocks.getDraft.mockResolvedValue({ resource: draft(), etag: '"push-profile-draft-v1-1"' });
    mocks.listReferenceState.mockResolvedValue([]);
    mocks.listReferenceVersions.mockResolvedValue([]);
    mocks.listVersions.mockResolvedValue([]);
    mocks.listAudits.mockResolvedValue({
      projectId, profileFamilyId: familyId, page: 0, size: 20,
      totalItems: 0, totalPages: 0, items: [],
    });
    mocks.listEvaluators.mockResolvedValue(evaluatorCatalog);
    mocks.getEvaluator.mockResolvedValue({ versionHistory: [] });
    mocks.getPublication.mockRejectedValue({ status: 404 });
    mocks.getDefault.mockRejectedValue({ status: 404 });
    mocks.createIdempotencyKey.mockImplementation((operation: string) => `test-${operation}`);
    mocks.confirmAction.mockResolvedValue(false);
    mocks.previewDecisionScenario.mockImplementation((
      _project: string,
      request: PushDecisionScenarioPreviewRequest,
    ) => {
      const applicable = request.scenario.evaluatorResults.filter(cell => (
        cell.executionState !== 'NOT_APPLICABLE'
      ));
      const completed = applicable.filter(cell => cell.executionState === 'COMPLETED');
      const coverage = applicable.length === 0 ? null : completed.length / applicable.length;
      const score = completed.length === 0
        ? null
        : completed.reduce((sum, cell) => sum + (cell.rawScore ?? 0), 0) / completed.length;
      const scoreState = score === null
        ? 'UNAVAILABLE'
        : (coverage ?? 0) < request.formula.minimumCoverage ? 'INCOMPLETE' : 'COMPLETE';
      const band = score === null ? null : request.formula.displayBands.find(candidate => (
        score >= candidate.lowerInclusive
        && (score < candidate.upperExclusive || candidate.upperExclusive === 1)
      ));
      const policyBand = score === null ? null : request.decisionPolicy.rowVerdictBands.find(candidate => (
        score >= candidate.minInclusive
        && (candidate.maxExclusive !== undefined
          ? score < candidate.maxExclusive
          : score <= (candidate.maxInclusive ?? -1))
      ))?.verdict ?? 'REVIEW';
      const floorEvaluations = request.decisionPolicy.floorRules.flatMap(rule => (
        rule.targets.map(target => {
          const cell = request.scenario.evaluatorResults.find(candidate => (
            candidate.evaluatorCode === target
          ));
          const observedScore = cell?.executionState === 'COMPLETED'
            ? cell.rawScore ?? null
            : null;
          const state = observedScore === null
            ? 'UNAVAILABLE'
            : matchesPushScoreThreshold(
              observedScore,
              rule.minimumScore,
              rule.operator,
            ) ? 'SATISFIED' : 'BREACHED';
          return {
            scope: rule.scope,
            target,
            evaluatorVersionId: cell?.evaluatorVersionId ?? null,
            minimumScore: rule.minimumScore,
            operator: rule.operator,
            observedScore,
            action: 'REVIEW' as const,
            state: state as 'SATISFIED' | 'BREACHED' | 'UNAVAILABLE',
            advisory: rule.allowAdvisory,
            hardGate: rule.hardGate,
          };
        })
      ));
      const firedFloors = floorEvaluations.filter(floor => (
        floor.state === 'BREACHED' || floor.state === 'UNAVAILABLE'
      ));
      const policyVerdict = scoreState !== 'COMPLETE' || firedFloors.length > 0
        ? 'REVIEW'
        : policyBand;
      const finalVerdict = request.scenario.signals.deterministicCriticalHardGate
        ? 'BLOCK'
        : policyVerdict;
      const decisionSources = [
        ...(policyBand ? ['SCORE_BAND' as const] : []),
        ...(scoreState !== 'COMPLETE' ? ['INCOMPLETE_RESULT' as const] : []),
        ...firedFloors.map(floor => (
          floor.scope === 'GROUP' ? 'GROUP_FLOOR' as const : 'EVALUATOR_FLOOR' as const
        )),
      ];
      return Promise.resolve({
        contractVersion: 'push-score-decision-policy-preview-v1' as const,
        engineVersion: 'push-weighted-group-score-v1' as const,
        formulaDigest: 'd'.repeat(64),
        score,
        displayScore: score === null ? null : score * 100,
        bandCode: band?.bandCode ?? null,
        groups: request.formula.groups.map(group => ({
          groupId: group.groupId,
          label: group.label,
          configuredWeight: group.weight,
          score,
          displayScore: score === null ? null : score * 100,
          weightedContribution: score === null ? null : score * group.weight / 100,
          coverage,
        })),
        evaluators: request.scenario.evaluatorResults.map(cell => ({
          evaluatorCode: cell.evaluatorCode,
          evaluatorVersionId: cell.evaluatorVersionId,
          groupId: request.formula.evaluatorWeights.find(weight => (
            weight.evaluatorCode === cell.evaluatorCode
          ))?.groupId ?? 'ADVISORY',
          rawScore: cell.rawScore ?? null,
          effectiveWeight: cell.executionState === 'COMPLETED' ? 1 / completed.length : null,
          weightedContribution: cell.executionState === 'COMPLETED'
            ? (cell.rawScore ?? 0) / completed.length
            : null,
          applicability: cell.executionState === 'NOT_APPLICABLE'
            ? 'NOT_APPLICABLE' as const
            : 'APPLICABLE' as const,
          executionStatus: cell.executionState === 'NOT_APPLICABLE'
            ? 'NOT_CALLED' as const
            : cell.executionState,
        })),
        scoreState,
        coverage,
        finalVerdict,
        decisionPolicyOutcome: {
          policySnapshotVersion: 'push-score-decision-policy-snapshot-v1' as const,
          policyDigest: 'e'.repeat(64),
          observedScore: score,
          scoreBandVerdict: policyBand,
          policyVerdict,
          incompleteActionApplied: scoreState !== 'COMPLETE',
          floorEvaluations,
          firedFloors,
          decisionSources,
        },
        reasonCodes: request.scenario.signals.deterministicCriticalHardGate
          ? ['DETERMINISTIC_CRITICAL_HARD_GATE']
          : firedFloors.length > 0 ? ['FLOOR_BREACHED'] : [`POLICY_BAND_${policyVerdict}`],
        decisionPolicyVersion: 'push-score-decision-policy-v1' as const,
        decisionPolicyDigest: 'e'.repeat(64),
      });
    });
  });

  afterEach(() => {
    cleanup();
    document.getElementById('tooltip-root')?.remove();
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
    ]);
    expect(profileTable.querySelector('[data-column-key="actions"]')).toBeNull();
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
      `/ai-agent-testing/push-quality/profiles/${familyId}`,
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
      `/ai-agent-testing/push-quality/profiles/${familyId}`,
    ));
    expect(window.location.search).toContain(`projectId=${projectId}`);
  });

  it('rejects a removed standalone draft URL without loading or redirecting it', async () => {
    const removedPath = `/ai-agent-testing/push-quality/profiles/drafts/${draftId}`;
    window.history.replaceState(
      {},
      '',
      `${removedPath}?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByRole('heading', {
      name: 'Ссылка на профиль не поддерживается',
    })).toBeTruthy();
    expect(mocks.getDraft).not.toHaveBeenCalled();
    expect(window.location.pathname).toBe(removedPath);
    expect(window.location.search).toBe(`?projectId=${projectId}`);
  });

  it.each([
    [
      'duplicate projectId',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&projectId=10000000-0000-0000-0000-000000000002&version=1`,
    ],
    [
      'blank projectId',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=&version=1`,
    ],
    [
      'missing projectId',
      `/ai-agent-testing/push-quality/profiles/${familyId}?version=1`,
    ],
  ])('rejects a %s on a profile route without using the stored project', async (_case, target) => {
    window.history.replaceState({}, '', target);

    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByRole('heading', {
      name: 'Ссылка на профиль не поддерживается',
    })).toBeTruthy();
    expect(mocks.getCatalog).not.toHaveBeenCalled();
    expect(mocks.getCapabilities).not.toHaveBeenCalled();
    expect(mocks.getDraft).not.toHaveBeenCalled();
    expect(mocks.listFamilies).not.toHaveBeenCalled();
  });

  it('resolves a bare family URL to its active draft in the same workspace', async () => {
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Профиль с активным черновиком',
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    await waitFor(() => expect(`${window.location.pathname}${window.location.search}`).toBe(
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    ));
    expect(await screen.findByDisplayValue(form.name)).toBeTruthy();
  });

  it('does not allow a draft from one family to render under another family URL', async () => {
    const foreignFamilyId = '30000000-0000-0000-0000-000000000002';
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${foreignFamilyId}?projectId=${projectId}&draftId=${draftId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByText(
      'Черновик не относится к выбранному профилю. Откройте его из списка профилей.',
    )).toBeTruthy();
    expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/${foreignFamilyId}`,
    );
    expect(window.location.search).toBe(`?projectId=${projectId}&draftId=${draftId}`);
  });

  it('continues work from an active draft in a new tab', async () => {
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Профиль с активным черновиком',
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
    const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);
    const row = (await screen.findByText('Профиль с активным черновиком'))
      .closest<HTMLElement>('[data-table-row="true"]');
    expect(row).toBeTruthy();

    fireEvent.contextMenu(row as HTMLElement, { clientX: 120, clientY: 120 });
    fireEvent.click(await screen.findByRole('menuitem', {
      name: 'Продолжить работу',
    }));

    expect(openSpy).toHaveBeenCalledWith(
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
      '_blank',
      'noopener,noreferrer',
    );
  });

  it('opens an abandoned draft in a read-only view', async () => {
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Отменённый профиль для просмотра',
      description: 'Сохранённый отменённый черновик',
      status: 'ABANDONED',
      draftId,
      draftRevision: 1,
      latestProfileId: null,
      latestVersion: null,
      defaultProfile: false,
      createdAt: '2026-08-03T23:59:58Z',
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    }]);
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), status: 'ABANDONED' },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);
    fireEvent.click(await screen.findByRole('link', {
      name: 'Отменённый профиль для просмотра',
      exact: true,
    }));

    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/${familyId}`,
    ));
    expect(await screen.findByText(
      'Черновик отменён. Профиль доступен только для просмотра.',
    )).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Сохранить черновик' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Опубликовать профиль' })).toBeNull();
  });

  it('shows the selected published profile name after navigating from the catalog', async () => {
    const detail = versionDetail();
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: form.name,
      description: form.description,
      status: 'PUBLISHED',
      draftId: null,
      draftRevision: null,
      latestProfileId: detail.version.profileId,
      latestVersion: detail.version.version,
      defaultProfile: true,
      createdAt: '2026-08-03T23:59:58Z',
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    }]);
    mocks.getVersion.mockResolvedValue(detail);
    mocks.listVersions.mockResolvedValue([detail.version]);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);
    fireEvent.click(await screen.findByRole('link', { name: form.name, exact: true }));

    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/${familyId}`,
    ));
    const breadcrumbs = screen.getByRole('navigation', { name: 'Хлебные крошки' });
    await within(breadcrumbs).findByRole('heading', {
      name: form.name,
      level: 1,
    });
  });

  it.each(['PUBLISHED', 'RETIRED'] as const)(
    'continues work from a %s profile by creating a draft',
    async (status) => {
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Профиль для новой вкладки',
      description: 'Профиль с опубликованной версией',
      status,
      draftId: null,
      draftRevision: null,
      latestProfileId: '50000000-0000-0000-0000-000000000001',
      latestVersion: 1,
      defaultProfile: false,
      createdAt: '2026-08-03T23:59:58Z',
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    }]);
    mocks.confirmAction.mockResolvedValue(true);
    mocks.createVersionDraft.mockResolvedValue({
      resource: draft(),
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );
    const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);

    renderPushQualityTest(<PushProfileBuilderPage />);
    const profileLink = await screen.findByRole('link', {
      name: 'Профиль для новой вкладки',
    });
    const profileRow = profileLink.closest<HTMLElement>('[data-table-row="true"]');
    expect(profileRow).toBeTruthy();

    fireEvent.contextMenu(profileRow as HTMLElement, { clientX: 120, clientY: 120 });

    fireEvent.click(await screen.findByRole('menuitem', {
      name: 'Продолжить работу',
    }));

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledWith({
      title: 'Продолжить работу с профилем?',
      message: 'Будет создан новый рабочий черновик профиля «Профиль для новой вкладки» на основе версии v1. Исходная версия останется без изменений.',
      confirmLabel: 'Продолжить работу',
      cancelLabel: 'Отмена',
      tone: 'warning',
    }));
    await waitFor(() => expect(mocks.createVersionDraft).toHaveBeenCalledWith(
      projectId,
      familyId,
      1,
      'test-create-version-draft',
    ));
    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/${familyId}`,
    ));
    expect(openSpy).toHaveBeenCalledWith(
      'about:blank',
      '_blank',
      'noopener,noreferrer',
    );
    },
  );

  it('resumes an abandoned profile by creating a working draft and opening it', async () => {
    const reopenedDraftId = '21000000-0000-0000-0000-000000000001';
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Отменённый профиль',
      description: 'Профиль с отменённым черновиком',
      status: 'ABANDONED',
      draftId: null,
      draftRevision: null,
      latestProfileId: null,
      latestVersion: null,
      defaultProfile: false,
      createdAt: '2026-08-03T23:59:58Z',
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    }]);
    mocks.confirmAction.mockResolvedValue(true);
    mocks.reopenAbandonedDraft.mockResolvedValue({
      resource: { ...draft(), id: reopenedDraftId },
      etag: '"push-profile-draft-v1-1"',
    });
    vi.spyOn(window, 'open').mockImplementation(() => null);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);
    const row = (await screen.findByText('Отменённый профиль'))
      .closest<HTMLElement>('[data-table-row="true"]');
    expect(row).toBeTruthy();

    fireEvent.contextMenu(row as HTMLElement, { clientX: 120, clientY: 120 });
    fireEvent.click(await screen.findByRole('menuitem', {
      name: 'Продолжить работу',
    }));

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledWith({
      title: 'Продолжить работу с профилем?',
      message: 'Будет создан новый рабочий черновик профиля «Отменённый профиль» на основе последней сохранённой формы. Отменённый черновик останется в истории.',
      confirmLabel: 'Продолжить работу',
      cancelLabel: 'Отмена',
      tone: 'warning',
    }));
    await waitFor(() => expect(mocks.reopenAbandonedDraft).toHaveBeenCalledWith(
      projectId,
      familyId,
      'test-reopen-abandoned-draft',
    ));
    await waitFor(() => expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/${familyId}`,
    ));
    expect(window.location.search).toContain(`projectId=${projectId}`);
  });

  it('confirms draft removal and abandons it from the row context menu', async () => {
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Профиль с черновиком для удаления',
      description: 'Черновик профиля',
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
    mocks.confirmAction.mockResolvedValue(true);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);
    const profileLink = await screen.findByRole('link', {
      name: 'Профиль с черновиком для удаления',
    });
    const profileRow = profileLink.closest<HTMLElement>('[data-table-row="true"]');
    expect(profileRow).toBeTruthy();

    fireEvent.contextMenu(profileRow as HTMLElement, { clientX: 120, clientY: 120 });
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Удалить' }));

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledWith({
      title: 'Удалить черновик профиля?',
      message: 'Черновик «Профиль с черновиком для удаления» станет недоступен для редактирования. Опубликованные версии профиля не изменятся.',
      confirmLabel: 'Удалить черновик',
      cancelLabel: 'Отмена',
      tone: 'danger',
    }));
    await waitFor(() => expect(mocks.abandonDraft).toHaveBeenCalledWith(
      projectId,
      draftId,
      '"push-profile-draft-v1-1"',
      'test-delete-draft',
    ));
    await waitFor(() => expect(mocks.removeFamily).toHaveBeenCalledWith(
      projectId,
      familyId,
      'test-delete-family',
    ));
  });

  it('offers one bulk delete action for multiple selected profiles', async () => {
    const secondFamilyId = '30000000-0000-0000-0000-000000000002';
    const secondDraftId = '20000000-0000-0000-0000-000000000002';
    mocks.listFamilies.mockResolvedValue([
      {
        profileFamilyId: familyId,
        name: 'Первый профиль для удаления',
        description: 'Первый выбранный профиль',
        status: 'DRAFT',
        draftId,
        draftRevision: 1,
        latestProfileId: null,
        latestVersion: null,
        defaultProfile: false,
        createdAt: '2026-08-03T23:59:58Z',
        updatedAt: '2026-08-04T00:00:00Z',
        updatedBy: 'owner',
      },
      {
        profileFamilyId: secondFamilyId,
        name: 'Второй профиль для удаления',
        description: 'Второй выбранный профиль',
        status: 'DRAFT',
        draftId: secondDraftId,
        draftRevision: 1,
        latestProfileId: null,
        latestVersion: null,
        defaultProfile: false,
        createdAt: '2026-08-03T23:59:58Z',
        updatedAt: '2026-08-04T00:00:00Z',
        updatedBy: 'owner',
      },
    ]);
    mocks.confirmAction.mockResolvedValue(true);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);
    const table = await screen.findByRole('table', { name: 'Профили проверок' });
    const firstCheckbox = within(table).getByRole('checkbox', {
      name: `Выбрать строку ${familyId}`,
    });
    const secondCheckbox = within(table).getByRole('checkbox', {
      name: `Выбрать строку ${secondFamilyId}`,
    });
    fireEvent.click(firstCheckbox);
    fireEvent.click(secondCheckbox);

    const secondRow = (within(table).getByText('Второй профиль для удаления'))
      .closest<HTMLElement>('[data-table-row="true"]');
    expect(secondRow).toBeTruthy();
    fireEvent.contextMenu(secondRow as HTMLElement, { clientX: 120, clientY: 120 });

    const bulkDeleteItem = await screen.findByRole('menuitem', {
      name: 'Удалить выбранные (2)',
    });
    fireEvent.click(bulkDeleteItem);

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledWith({
      title: 'Удалить выбранные профили (2)?',
      message: 'Будут обработаны выбранные профили: «Второй профиль для удаления», «Первый профиль для удаления». Для каждого профиля выполнится действие удаления согласно его статусу, история сохранится.',
      confirmLabel: 'Удалить 2',
      cancelLabel: 'Отмена',
      tone: 'danger',
    }));
    await waitFor(() => expect(mocks.abandonDraft).toHaveBeenCalledTimes(2));
    expect(mocks.abandonDraft).toHaveBeenNthCalledWith(
      1,
      projectId,
      secondDraftId,
      '"push-profile-draft-v1-1"',
      'test-delete-draft',
    );
    expect(mocks.abandonDraft).toHaveBeenNthCalledWith(
      2,
      projectId,
      draftId,
      '"push-profile-draft-v1-1"',
      'test-delete-draft',
    );
    expect(screen.queryByRole('menuitem', { name: 'Удалить' })).toBeNull();
  });

  it('removes an abandoned profile from the catalog while keeping history', async () => {
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Отменённый профиль для удаления',
      description: 'История профиля должна сохраниться',
      status: 'ABANDONED',
      draftId: null,
      draftRevision: null,
      latestProfileId: null,
      latestVersion: null,
      defaultProfile: false,
      createdAt: '2026-08-03T23:59:58Z',
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    }]);
    mocks.confirmAction.mockResolvedValue(true);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles?projectId=${projectId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);
    const row = (await screen.findByText('Отменённый профиль для удаления'))
      .closest<HTMLElement>('[data-table-row="true"]');
    expect(row).toBeTruthy();

    fireEvent.contextMenu(row as HTMLElement, { clientX: 120, clientY: 120 });
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Удалить' }));

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledWith({
      title: 'Удалить профиль из списка?',
      message: 'Профиль «Отменённый профиль для удаления» будет удалён из рабочего списка. История профиля сохранится.',
      confirmLabel: 'Удалить профиль',
      cancelLabel: 'Отмена',
      tone: 'danger',
    }));
    await waitFor(() => expect(mocks.removeFamily).toHaveBeenCalledWith(
      projectId,
      familyId,
      'test-delete-family',
    ));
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

  it('shows draft actions when the draft finishes loading after the workspace mounts', async () => {
    let resolveDraft: ((value: { resource: PushProfileDraft; etag: string }) => void) | undefined;
    mocks.getDraft.mockImplementation(() => new Promise(resolve => { resolveDraft = resolve; }));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    await waitFor(() => expect(mocks.getDraft).toHaveBeenCalled());
    expect(screen.queryByRole('group', { name: 'Действия с черновиком' })).toBeNull();
    await act(async () => {
      resolveDraft?.({ resource: draft(), etag: '"push-profile-draft-v1-1"' });
    });

    const actions = await screen.findByRole('group', { name: 'Действия с черновиком' });
    expect(within(actions).getByRole('button', { name: 'Опубликовать' })).toBeTruthy();
    expect(within(actions).getByRole('button', {
      name: 'Дополнительные действия с черновиком',
    })).toBeTruthy();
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByRole('heading', {
      name: 'Проверки',
    })).toBeTruthy();
    const splitLayout = document.querySelector<HTMLElement>(
      '[data-push-profile-draft-layout="split"]',
    );
    expect(splitLayout).not.toBeNull();
    const profileRail = within(splitLayout!).getByRole('complementary', {
      name: 'Правая область профиля',
    });
    expect(profileRail.className).toContain('draftSummaryRail');
    const profileRailNavigation = within(profileRail).getByRole('navigation', {
      name: 'Навигация правой области профиля',
    });
    expect(profileRailNavigation.closest('[data-section-navigation]')
      ?.getAttribute('data-section-navigation-density')).toBe('default');
    expect(within(profileRailNavigation).getByRole('tab', { name: 'Сводка' })
      .getAttribute('aria-selected')).toBe('true');
    expect(within(profileRailNavigation).getByRole('tab', { name: 'Формула' })
      .getAttribute('aria-selected')).toBe('false');
    expect(within(profileRailNavigation).getByRole('tab', { name: 'Версии' })
      .getAttribute('aria-selected')).toBe('false');
    fireEvent.click(within(profileRailNavigation).getByRole('tab', { name: 'Формула' }));
    expect(await within(profileRail).findByRole('tabpanel', { name: 'Формула' })).toBeTruthy();
    expect(within(profileRail).getByRole('heading', { name: 'Формула расчёта' })).toBeTruthy();
    fireEvent.click(within(profileRailNavigation).getByRole('tab', { name: 'Версии' }));
    expect(await within(profileRail).findByRole('tabpanel', { name: 'Версии' })).toBeTruthy();
    expect(within(profileRail).getByText('Черновик · редакция 1')).toBeTruthy();
    expect(within(profileRail).queryByRole('tabpanel', { name: 'Сводка' })).toBeNull();
    fireEvent.click(within(profileRailNavigation).getByRole('tab', { name: 'Сводка' }));
    expect(within(profileRail).getByRole('tabpanel', { name: 'Сводка' })).toBeTruthy();
    const evaluatorTable = await within(splitLayout!).findByRole('table', {
      name: 'Проверки профиля',
    });
    const evaluatorScrollRoot = evaluatorTable.closest<HTMLElement>(
      '[data-storybook-scroll-area="true"]',
    );
    expect(evaluatorScrollRoot?.className).not.toMatch(/stablePaginationHeight/);
    expect(evaluatorScrollRoot?.className).not.toMatch(/responsiveCards/);
    const evaluatorFooterPagination = splitLayout!.querySelector<HTMLElement>(
      '[data-table-pagination-variant="compact"][data-table-pagination-placement="footer"]',
    );
    const evaluatorHeaderPagination = splitLayout!.querySelector<HTMLElement>(
      '[data-table-pagination-variant="numbered"][data-table-pagination-placement="header"]',
    );
    expect(screen.getByRole('heading', { name: 'Проверки' }).textContent)
      .toBe('Проверки');
    expect(evaluatorHeaderPagination).not.toBeNull();
    expect(evaluatorHeaderPagination?.textContent).toContain('1-7 из 7');
    expect(evaluatorHeaderPagination?.textContent).not.toContain('Показано');
    expect(evaluatorHeaderPagination?.querySelector('[data-table-pagination-navigation="true"]'))
      .toBeNull();
    expect(evaluatorFooterPagination).not.toBeNull();
    expect(evaluatorFooterPagination?.textContent).toContain('Показано 1-7 из 7');
    expect(evaluatorFooterPagination?.querySelector('[data-table-pagination-navigation="true"]'))
      .toBeTruthy();
    expect(evaluatorTable.compareDocumentPosition(evaluatorFooterPagination!)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    const evaluatorFooterContainer = evaluatorFooterPagination?.closest<HTMLElement>(
      '[data-table-footer="true"]',
    );
    expect(evaluatorFooterContainer?.parentElement?.matches('[data-storybook-scroll-area="true"]'))
      .toBe(true);
    expect(evaluatorFooterContainer?.hasAttribute('data-table-footer-placement')).toBe(false);
    expect(within(evaluatorTable).queryByRole('columnheader', { name: 'Версия' }))
      .toBeNull();
    expect(within(evaluatorTable).queryByRole('columnheader', {
      name: 'Связанные справочники',
    })).toBeNull();
    for (const [label, width] of [
      ['Название проверки', '240'],
      ['Описание проверки', '240'],
      ['Способ учёта', '110'],
      ['Статус', '86'],
      ['Вес', '54'],
      ['Агрегация', '80'],
      ['Пороги', '166'],
      ['Блокирующая', '104'],
    ] as const) {
      expect(within(evaluatorTable).getByRole('slider', {
        name: `Изменить ширину столбца «${label}»`,
      }).getAttribute('aria-valuenow')).toBe(width);
    }
    expect(screen.queryByText(/Выбрано \d+ из \d+/)).toBeNull();
    const railSeparator = within(splitLayout!).getByRole('separator', {
      name: 'Изменить ширину правой области профиля',
    });
    expect(railSeparator.getAttribute('aria-orientation')).toBe('vertical');
    expect(railSeparator.getAttribute('aria-valuenow')).toBe('260');
    fireEvent.keyDown(railSeparator, { key: 'ArrowLeft' });
    expect(railSeparator.getAttribute('aria-valuenow')).toBe('284');
    const draftActions = await screen.findByRole('group', { name: 'Действия с черновиком' });
    expect(within(draftActions).queryByRole('button', { name: 'Сохранить черновик' })).toBeNull();
    expect(within(draftActions).getByRole('button', { name: 'Опубликовать' })).toBeTruthy();
    const actionMenuTrigger = within(draftActions).getByRole('button', {
      name: 'Дополнительные действия с черновиком',
    });
    actionMenuTrigger.focus();
    fireEvent.click(actionMenuTrigger);
    const actionMenu = await screen.findByRole('menu', {
      name: 'Дополнительные действия с черновиком',
    });
    expect(within(actionMenu).getByRole('menuitem', { name: 'Посмотреть изменения' })).toBeTruthy();
    expect(within(actionMenu).getByRole('menuitem', { name: 'Проверить настройки' })).toBeTruthy();
    expect(within(actionMenu).getByRole('menuitem', { name: 'История версий' })).toBeTruthy();
    expect(within(actionMenu).getByRole('menuitem', { name: 'Отказаться от черновика…' })).toBeTruthy();
    fireEvent.keyDown(actionMenu, { key: 'Escape' });
    await waitFor(() => expect(screen.queryByRole('menu', {
      name: 'Дополнительные действия с черновиком',
    })).toBeNull());
    expect(document.activeElement).toBe(actionMenuTrigger);
    expect(screen.queryByRole('heading', { name: 'Черновик' })).toBeNull();
    expect(draftActions.closest('[data-push-quality-navigation-row="true"]')).toBeTruthy();
    const draftNavigation = screen.getByRole('navigation', {
      name: 'Разделы профиля',
    });
    expect(draftNavigation.closest('[data-push-quality-layout]')
      ?.getAttribute('data-push-quality-layout')).toBe('detail-first');
    expect(draftNavigation.closest('[data-push-profile-v1-ui]')).toBeNull();
    expect(within(draftNavigation).getAllByRole('link')).toHaveLength(4);
    const profileWorkspace = document.querySelector<HTMLElement>(
      '[data-push-profile-v1-ui][data-push-quality-scroll-container="true"]',
    );
    const profileSummary = document.querySelector<HTMLElement>(
      '[data-push-quality-scroll-region="summary"]',
    );
    expect(profileWorkspace).not.toBeNull();
    expect(profileSummary).not.toBeNull();
    const workspaceScrollTo = vi.fn();
    const summaryScrollTo = vi.fn();
    Object.defineProperty(profileWorkspace, 'scrollTo', {
      configurable: true,
      value: workspaceScrollTo,
    });
    Object.defineProperty(profileSummary, 'scrollTo', {
      configurable: true,
      value: summaryScrollTo,
    });
    Object.defineProperty(profileSummary, 'scrollHeight', {
      configurable: true,
      value: 2_000,
    });
    Object.defineProperty(profileSummary, 'clientHeight', {
      configurable: true,
      value: 800,
    });
    workspaceScrollTo.mockClear();
    summaryScrollTo.mockClear();
    expect(within(draftNavigation).queryByRole('link', { name: 'Оценки' })).toBeNull();
    expect(within(draftNavigation).getAllByRole('link').map(link => link.textContent)).toEqual([
      'Обзор',
      'Группы',
      'Проверки',
      'Параметры расчёта',
    ]);
    for (const [name, panelId] of [
      ['Обзор', 'profile-draft-section-identity'],
      ['Группы', 'profile-draft-section-groups'],
      ['Проверки', 'profile-draft-section-checks'],
      ['Параметры расчёта', 'profile-draft-section-evaluators'],
    ] as const) {
      expect(document.getElementById(panelId)).toBeTruthy();
      fireEvent.click(within(draftNavigation).getByRole('link', { name }));
      await waitFor(() => expect(window.location.hash).toBe(`#${panelId}`));
      expect(within(draftNavigation).getByRole('link', {
        name,
        current: 'location',
      })).toBeTruthy();
      expect(workspaceScrollTo).toHaveBeenCalled();
      expect(summaryScrollTo).not.toHaveBeenCalled();
      workspaceScrollTo.mockClear();
      summaryScrollTo.mockClear();
    }
    for (const heading of ['Проверки'] as const) {
      expect(screen.getByRole('heading', { name: heading })).toBeTruthy();
    }
    expect(screen.queryByRole('heading', { name: 'Расчёт оценки', exact: true })).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Проверка и публикация' })).toBeNull();
    expect(screen.queryByText(
      'Укажите понятное название и описание набора проверок.',
    )).toBeNull();
    const identityPanel = document.getElementById('profile-draft-section-identity');
    expect(identityPanel).toBeTruthy();
    const profileNameInput = within(identityPanel!).getByRole('textbox', {
      name: 'Название профиля',
    });
    const profileDescriptionInput = within(identityPanel!).getByRole('textbox', {
      name: 'Описание',
    });
    expect(screen.queryByRole('heading', { name: 'Основные настройки' })).toBeNull();
    expect(identityPanel?.getAttribute('aria-label')).toBe('Обзор');
    expect(profileDescriptionInput.tagName).toBe('TEXTAREA');
    expect(profileDescriptionInput.getAttribute('rows')).toBe('1');
    expect(profileDescriptionInput.getAttribute('data-resize')).toBe('none');
    expect(profileDescriptionInput.className).toContain('textareaAutoResize');
    expect(profileNameInput.compareDocumentPosition(profileDescriptionInput)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(within(draftNavigation).queryByRole('link', { name: /Tone of Voice/i })).toBeNull();
    expect(within(draftNavigation).queryByRole('link', { name: /Калибровка|Проверка точности/i })).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Правила Tone of Voice' })).toBeNull();
    expect(screen.queryByRole('button', { name: /Быстрая проверка|Полная калибровка/i })).toBeNull();
    const evaluatorHeading = screen.getByRole('heading', { name: 'Проверки' });
    expect(evaluatorHeading.getAttribute('title')).toBe(
      'Выберите проверки и версии, которые войдут в профиль. Настройки каждой проверки берутся из выбранной версии.',
    );
    expect(screen.queryByText(/выберите проверки и версии, которые войдут в профиль/i)).toBeNull();
    expect(screen.queryByText(/backend/i)).toBeNull();
  });

  it('shows published profile links in the right rail versions section', async () => {
    const publishedVersion = versionDetail().version;
    mocks.listVersions.mockResolvedValue([publishedVersion]);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const profileRail = await screen.findByRole('complementary', {
      name: 'Правая область профиля',
    });
    fireEvent.click(within(profileRail).getByRole('tab', { name: 'Версии' }));

    const versionLink = await within(profileRail).findByRole('link', {
      name: /Версия 1/,
    });
    expect(versionLink.getAttribute('href')).toBe(
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&version=1`,
    );
    expect(within(profileRail).getByText('Опубликован')).toBeTruthy();
    expect(within(profileRail).getByText('По умолчанию')).toBeTruthy();
  });

  it('marks the selected immutable version and compares two exact history snapshots', async () => {
    const first = versionDetail();
    first.version.defaultProfile = false;
    const second: PushProfileVersionDetail = {
      ...versionDetail(),
      version: {
        ...first.version,
        profileId: '50000000-0000-0000-0000-000000000002',
        version: 2,
        name: 'Опубликованный Tone of Voice v2',
        defaultProfile: true,
        publishedBy: 'reviewer',
        publishedAt: '2026-08-05T00:00:00Z',
      },
      form: { ...first.form, name: 'Опубликованный Tone of Voice v2' },
      formFingerprint: 'b'.repeat(64),
    };
    mocks.listVersions.mockResolvedValue([second.version, first.version]);
    mocks.getVersion.mockImplementation((_project: string, _family: string, selectedVersion: number) => (
      Promise.resolve(selectedVersion === 1 ? first : second)
    ));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&version=2`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const rail = await screen.findByRole('complementary', { name: 'Правая область профиля' });
    fireEvent.click(within(rail).getByRole('tab', { name: 'Версии' }));

    expect(await within(rail).findByText('Опубликовал reviewer')).toBeTruthy();
    expect(within(rail).getByText('Выбрана')).toBeTruthy();
    expect(within(rail).getByText('По умолчанию')).toBeTruthy();
    fireEvent.click(within(rail).getByRole('checkbox', {
      name: 'Выбрать версию 1 для сравнения',
    }));
    fireEvent.click(within(rail).getByRole('checkbox', {
      name: 'Выбрать версию 2 для сравнения',
    }));
    fireEvent.click(within(rail).getByRole('button', {
      name: 'Сравнить выбранные версии',
    }));

    const dialog = await screen.findByRole('dialog', { name: 'Сравнение версий профиля' });
    expect(within(dialog).getByText('Версия 1 → Версия 2')).toBeTruthy();
    expect(await within(dialog).findByText('Название')).toBeTruthy();
    expect(within(dialog).getByText('Изменено')).toBeTruthy();
    expect(mocks.getVersion).toHaveBeenCalledWith(projectId, familyId, 1);
    expect(mocks.getVersion).toHaveBeenCalledWith(projectId, familyId, 2);
  });

  it('creates a draft from the exact selected historical version in the shared workspace', async () => {
    const first = versionDetail();
    const second: PushProfileVersionDetail = {
      ...versionDetail(),
      version: {
        ...first.version,
        profileId: '50000000-0000-0000-0000-000000000002',
        version: 2,
        name: 'Опубликованный Tone of Voice v2',
      },
    };
    mocks.listVersions.mockResolvedValue([second.version, first.version]);
    mocks.getVersion.mockImplementation((_project: string, _family: string, selectedVersion: number) => (
      Promise.resolve(selectedVersion === 1 ? first : second)
    ));
    mocks.createVersionDraft.mockResolvedValue({
      resource: draft(),
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&version=2`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const rail = await screen.findByRole('complementary', { name: 'Правая область профиля' });
    fireEvent.click(within(rail).getByRole('tab', { name: 'Версии' }));
    const firstVersion = (await within(rail).findByText('Версия 1')).closest('li');
    expect(firstVersion).toBeTruthy();
    fireEvent.click(within(firstVersion!).getByRole('button', {
      name: 'Создать черновик из этой версии',
    }));

    await waitFor(() => expect(mocks.createVersionDraft).toHaveBeenCalledWith(
      projectId,
      familyId,
      1,
      'test-new-version',
    ));
    await waitFor(() => expect(`${window.location.pathname}${window.location.search}`).toBe(
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    ));
    expect(mocks.makeDefault).not.toHaveBeenCalled();
    expect(mocks.retire).not.toHaveBeenCalled();
  });

  it.each(['draft', 'published'] as const)('loads profile audits only when the %s sidebar tab is opened', async mode => {
    mocks.getVersion.mockResolvedValue(versionDetail());
    window.history.replaceState({}, '', mode === 'draft'
      ? `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`
      : `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&version=1`);
    renderPushQualityTest(<PushProfileBuilderPage />);
    const rail = await screen.findByRole('complementary', { name: 'Правая область профиля' });
    expect(mocks.listAudits).not.toHaveBeenCalled();
    fireEvent.click(within(rail).getByRole('tab', { name: 'Аудиты' }));
    expect(await within(rail).findByText('Этот профиль ещё не использовался в аудитах.')).toBeTruthy();
    expect(within(rail).getByRole('tabpanel', { name: 'Аудиты' })).toBeTruthy();
    expect(mocks.listAudits).toHaveBeenCalledWith(projectId, familyId, 0, 20, expect.any(AbortSignal));
    fireEvent.click(within(rail).getByRole('tab', { name: 'Сводка' }));
    expect(within(rail).getByRole('tabpanel', { name: 'Сводка' })).toBeTruthy();
    expect(within(rail).queryByRole('tabpanel', { name: 'Аудиты' })).toBeNull();
    expect(mocks.updateDraft).not.toHaveBeenCalled();
  });

  it('renders the group metrics table above checks with working controls', async () => {
    const configuredForm = weightedConfiguredForm();
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: configuredForm },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const groupTable = await screen.findByRole('table', {
      name: 'Группы проверок',
    });
    const groupSection = groupTable.closest<HTMLElement>(
      '[data-profile-group-table="true"]',
    );
    expect(groupSection).not.toBeNull();
    const evaluatorTable = await screen.findByRole('table', {
      name: 'Проверки профиля',
    });

    expect(groupTable.compareDocumentPosition(evaluatorTable)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(within(evaluatorTable).queryByText('Вне расчёта', { exact: true })).toBeNull();
    expect(within(evaluatorTable).queryByText('Сначала выберите проверку', { exact: true }))
      .toBeNull();
    expect(within(evaluatorTable).getAllByText('—', { exact: true }).length).toBeGreaterThan(0);
    expect(within(evaluatorTable).getAllByText('Качество (группа)', { exact: true })).toHaveLength(2);
    expect(within(evaluatorTable).getByText('Промо (группа)', { exact: true })).toBeTruthy();
    expect(within(evaluatorTable).queryByText('TEXT_COMPOSITION', { exact: true })).toBeNull();
    expect(within(evaluatorTable).getByRole('columnheader', {
      name: 'Агрегация',
    })).toBeTruthy();
    expect(within(evaluatorTable).getByRole('columnheader', {
      name: 'Статус',
    })).toBeTruthy();
    expect(screen.queryByRole('heading', {
      name: 'Расчёт итоговой оценки',
      exact: true,
    })).toBeNull();
    expect(screen.queryByRole('heading', {
      name: 'Расчёт оценки',
      exact: true,
    })).toBeNull();
    const evaluatorEnabledHeader = within(evaluatorTable).getByRole('columnheader', {
      name: 'Статус',
    });
    const evaluatorDescriptionHeader = within(evaluatorTable).getByRole('columnheader', {
      name: 'Описание проверки',
    });
    const evaluatorAccountingModeHeader = within(evaluatorTable).getByRole('columnheader', {
      name: 'Способ учёта',
    });
    const evaluatorWeightHeader = within(evaluatorTable).getByRole('columnheader', {
      name: 'Вес',
    });
    const evaluatorAggregationHeader = within(evaluatorTable).getByRole('columnheader', {
      name: 'Агрегация',
    });
    const evaluatorBoundariesHeader = within(evaluatorTable).getByRole('columnheader', {
      name: 'Пороги',
    });
    const evaluatorBlockingHeader = within(evaluatorTable).getByRole('columnheader', {
      name: 'Блокирующая',
    });
    for (const label of [
      'Название проверки',
      'Описание проверки',
      'Способ учёта',
      'Статус',
      'Вес',
      'Агрегация',
      'Пороги',
      'Блокирующая',
    ]) {
      expect(within(evaluatorTable).getByRole('columnheader', { name: label })
        .querySelector('[class*="tooltipContainer"]')).not.toBeNull();
    }
    const assertHeaderTooltip = (header: HTMLElement, content: string) => {
      const trigger = header.querySelector<HTMLElement>('[class*="tooltipContainer"]');
      expect(trigger).not.toBeNull();
      fireEvent.mouseEnter(trigger!);
      expect(screen.getByRole('tooltip').textContent).toContain(content);
      fireEvent.mouseLeave(trigger!);
    };
    assertHeaderTooltip(
      evaluatorBoundariesHeader,
      'Критический (красный) — ниже первой границы\nПредупреждение (жёлтый) — между границами\nЦель (зелёный) — от второй границы',
    );
    assertHeaderTooltip(
      evaluatorBlockingHeader,
      'переключатель включает или выключает его, а число от 0,00 до 1,00 задаёт минимальный порог оценки',
    );
    expect(evaluatorDescriptionHeader.compareDocumentPosition(evaluatorEnabledHeader)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(evaluatorEnabledHeader.compareDocumentPosition(evaluatorAccountingModeHeader)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(evaluatorEnabledHeader.compareDocumentPosition(evaluatorWeightHeader)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(evaluatorWeightHeader.compareDocumentPosition(evaluatorAggregationHeader)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(evaluatorAggregationHeader.compareDocumentPosition(evaluatorBlockingHeader)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    const titleWeight = within(evaluatorTable).getByRole('textbox', {
      name: 'Вклад проверки «Длина заголовка»',
    }) as HTMLInputElement;
    expect(titleWeight.value).toBe('60%');
    expect(titleWeight.getAttribute('data-tone')).toBeNull();
    expect(titleWeight.getAttribute('data-table-cell-display')).toBeNull();
    fireEvent.focus(titleWeight);
    fireEvent.change(titleWeight, { target: { value: '55' } });
    expect(titleWeight.value).toBe('55');
    fireEvent.blur(titleWeight);
    expect(titleWeight.value).toBe('55%');
    expect(titleWeight.getAttribute('data-tone')).toBe('danger');
    const titleThreshold = within(evaluatorTable).getByRole('textbox', {
      name: 'Порог проверки «Длина заголовка»',
    }) as HTMLInputElement;
    expect(titleThreshold.value).toBe('0,75');
    fireEvent.change(titleThreshold, { target: { value: '0.8' } });
    expect(titleThreshold.value).toBe('0,80');
    const titleEnabled = within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Включена',
    }) as HTMLButtonElement;
    expect(titleEnabled.getAttribute('aria-pressed')).toBe('true');
    expect(within(evaluatorTable).queryByRole('switch', {
      name: 'Статус — проверка «Длина заголовка»: Включена',
    })).toBeNull();
    expect(titleEnabled.closest('[data-column-key="status"]')
      ?.querySelector('[data-table-status-badge="true"]')?.textContent).toBe('Включена');
    expect(titleEnabled.closest('[data-column-key="status"]')
      ?.querySelector('[data-table-status-badge="true"]')?.getAttribute('data-tone'))
      .toBe('info');
    const titleAccountingMode = within(evaluatorTable).getByRole('button', {
      name: 'Способ учёта проверки «Длина заголовка»: качество (группа)',
    });
    expect(titleAccountingMode.querySelector('[data-table-status-badge="true"]')
      ?.getAttribute('data-tone')).toBe('info');
    expect(titleAccountingMode.parentElement?.getAttribute('data-table-cell-control'))
      .toBe('true');
    fireEvent.click(titleAccountingMode.parentElement!);
    const accountingModeOptions = screen.getByRole('listbox');
    expect(within(accountingModeOptions).getAllByRole('option').map(option => option.textContent))
      .toEqual([
        'Учитывается',
        'Не учитывается',
        'Качество (группа)',
        'Промо (группа)',
      ]);
    fireEvent.click(within(accountingModeOptions).getByRole('option', {
      name: 'Не учитывается',
    }));
    const excludedTitleAccountingMode = within(evaluatorTable).getByRole('button', {
      name: 'Способ учёта проверки «Длина заголовка»: не учитывается',
    });
    expect(excludedTitleAccountingMode.querySelector('[data-table-status-badge="true"]')
      ?.getAttribute('data-tone')).toBe('neutral');
    await waitFor(() => expect(excludedTitleAccountingMode.className).not.toMatch(/loading/));
    expect((within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Включена',
    }) as HTMLButtonElement).getAttribute('aria-pressed')).toBe('true');
    const excludedTitleRow = evaluatorTable.querySelector('[data-row-id="TOV_TITLE_LENGTH"]');
    expect(excludedTitleRow).not.toBeNull();
    expect(within(excludedTitleRow!).getAllByText('—', { exact: true }).length)
      .toBeGreaterThan(0);
    expect(titleThreshold.value).toBe('0,80');
    fireEvent.click(excludedTitleAccountingMode);
    const restoredAccountingModeOptions = screen.getByRole('listbox');
    fireEvent.click(within(restoredAccountingModeOptions).getByRole('option', {
      name: 'Промо (группа)',
    }));
    const titleAccountingModeInPromo = within(evaluatorTable).getByRole('button', {
      name: 'Способ учёта проверки «Длина заголовка»: промо (группа)',
    });
    await waitFor(() => expect(titleAccountingModeInPromo.className).not.toMatch(/loading/));
    expect(titleAccountingModeInPromo.querySelector('[data-table-status-badge="true"]'))
      .not.toBeNull();
    expect(titleAccountingModeInPromo.querySelector('[data-table-status-badge="true"]')
      ?.getAttribute('data-tone')).toBe('info');
    const titleHardGate = within(evaluatorTable).getByRole('switch', {
      name: 'Длина заголовка: блокировка выключена',
    });
    expect((titleHardGate as HTMLInputElement).disabled).toBe(false);
    const titleRow = evaluatorTable.querySelector('[data-row-id="TOV_TITLE_LENGTH"]');
    const titleDescriptionCell = titleRow?.querySelector('[data-column-key="description"]');
    expect(titleDescriptionCell).not.toBeNull();
    fireEvent.click(titleDescriptionCell!);
    expect((within(evaluatorTable).getByRole('checkbox', {
      name: 'Выбрать строку TOV_TITLE_LENGTH',
    }) as HTMLInputElement).checked).toBe(false);
    expect(within(evaluatorTable).getAllByText('Включена', { exact: true }).length)
      .toBeGreaterThan(0);
    expect(within(evaluatorTable).getAllByText('Выключена', { exact: true }).length)
      .toBeGreaterThan(0);
    fireEvent.click(titleHardGate);
    expect(within(evaluatorTable).getByRole('switch', {
      name: 'Длина заголовка: блокировка включена',
    })).toBeTruthy();
    const titleRowSelection = within(evaluatorTable).getByRole('checkbox', {
      name: 'Выбрать строку TOV_TITLE_LENGTH',
    });
    fireEvent.click(titleRowSelection);
    expect((titleRowSelection as HTMLInputElement).checked).toBe(true);
    expect((within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Включена',
    }) as HTMLButtonElement).getAttribute('aria-pressed')).toBe('true');
    fireEvent.click(titleAccountingModeInPromo);
    const reopenedAccountingModeOptions = screen.getByRole('listbox');
    fireEvent.click(within(reopenedAccountingModeOptions).getByRole('option', {
      name: 'Качество (группа)',
    }));
    const restoredTitleRowSelection = within(evaluatorTable).getByRole('checkbox', {
      name: 'Выбрать строку TOV_TITLE_LENGTH',
    });
    fireEvent.click(restoredTitleRowSelection);
    expect((restoredTitleRowSelection as HTMLInputElement).checked).toBe(false);
    const evaluatorAggregation = within(evaluatorTable).getByRole('button', {
      name: 'Агрегация проверки «Длина заголовка»',
    });
    expect(evaluatorAggregation.parentElement?.getAttribute('data-table-cell-control'))
      .toBe('true');
    expect(evaluatorAggregation.textContent).toContain('Среднее');
    expect(evaluatorAggregation.querySelector('[data-table-status-badge="true"]')
      ?.getAttribute('data-tone')).toBe('info');
    fireEvent.click(evaluatorAggregation.parentElement!);
    const evaluatorAggregationOptions = screen.getAllByRole('listbox').find(listbox => (
      within(listbox).queryByRole('option', { name: 'Максимум' })
    )) as HTMLElement;
    expect(evaluatorAggregationOptions).toBeTruthy();
    expect(within(evaluatorAggregationOptions).getAllByRole('option').map(option => option.textContent))
      .toEqual(['Максимум', 'Среднее', 'Минимум', 'P50', 'P95', 'P99']);
    fireEvent.click(within(evaluatorAggregationOptions).getByRole('option', { name: 'Максимум' }));
    expect(evaluatorAggregation.textContent).toContain('Максимум');

    fireEvent.click(within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Включена',
    }));
    const inactiveTitleEnabled = within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Выключена',
    }) as HTMLButtonElement;
    expect(inactiveTitleEnabled.getAttribute('aria-pressed')).toBe('false');
    const inactiveTitleRow = evaluatorTable.querySelector('[data-row-id="TOV_TITLE_LENGTH"]');
    expect(inactiveTitleRow?.querySelector('[data-column-key="weight"]')?.textContent).toBe('—');
    expect(within(evaluatorTable).queryByRole('textbox', {
      name: 'Вклад проверки «Длина заголовка»',
    })).toBeNull();
    expect(titleThreshold.value).toBe('0,80');
    expect(within(evaluatorTable).getByRole('button', {
      name: 'Способ учёта проверки «Длина заголовка»: качество (группа)',
    }).textContent).toContain('Качество (группа)');
    expect((within(evaluatorTable).getByRole('button', {
      name: 'Способ учёта проверки «Длина заголовка»: качество (группа)',
    }) as HTMLButtonElement).getAttribute('aria-disabled')).toBe('true');
    expect(within(evaluatorTable).getByRole('button', {
      name: 'Агрегация проверки «Длина заголовка»',
    }).getAttribute('aria-disabled')).toBe('true');
    expect((within(evaluatorTable).getByRole('switch', {
      name: 'Длина заголовка: блокировка включена',
    }) as HTMLInputElement).disabled).toBe(true);

    fireEvent.click(inactiveTitleEnabled);
    expect((within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Включена',
    }) as HTMLButtonElement).getAttribute('aria-pressed')).toBe('true');
    const restoredTitleWeight = within(evaluatorTable).getByRole('textbox', {
      name: 'Вклад проверки «Длина заголовка»',
    }) as HTMLInputElement;
    expect(restoredTitleWeight.disabled).toBe(false);
    expect(restoredTitleWeight.value).toMatch(/^\d+%$/);
    expect(titleThreshold.disabled).toBe(false);
    expect(within(evaluatorTable).getByRole('button', {
      name: 'Агрегация проверки «Длина заголовка»',
    }).getAttribute('aria-disabled')).toBeNull();
    expect(within(evaluatorTable).getByRole('switch', {
      name: 'Длина заголовка: блокировка включена',
    })).toBeTruthy();

    expect(within(groupTable).getByRole('columnheader', {
      name: 'Выбор строк',
    })).toBeTruthy();
    const groupEnabledHeader = within(groupTable).getByRole('columnheader', {
      name: 'Статус',
    });
    const groupDescriptionHeader = within(groupTable).getByRole('columnheader', {
      name: 'Описание группы',
    });
    const groupEvaluatorCountHeader = within(groupTable).getByRole('columnheader', {
      name: 'Проверок',
    });
    const groupAccountingModeHeader = within(groupTable).getByRole('columnheader', {
      name: 'Способ учёта',
    });
    const groupWeightHeader = within(groupTable).getByRole('columnheader', {
      name: 'Вес',
    });
    const groupAggregationHeader = within(groupTable).getByRole('columnheader', {
      name: 'Агрегация',
    });
    const groupBoundariesHeader = within(groupTable).getByRole('columnheader', {
      name: 'Пороги',
    });
    const groupBlockingHeader = within(groupTable).getByRole('columnheader', {
      name: 'Блокирующая',
    });
    expect(groupEnabledHeader.compareDocumentPosition(groupAccountingModeHeader)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(groupDescriptionHeader.compareDocumentPosition(groupEnabledHeader)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(groupEvaluatorCountHeader.compareDocumentPosition(groupEnabledHeader)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(groupWeightHeader.compareDocumentPosition(groupAggregationHeader)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(groupAggregationHeader.compareDocumentPosition(groupBlockingHeader)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(groupAccountingModeHeader.compareDocumentPosition(groupWeightHeader)
      & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    for (const label of [
      'Название группы',
      'Описание группы',
      'Проверок',
      'Статус',
      'Способ учёта',
      'Вес',
      'Агрегация',
      'Пороги',
      'Блокирующая',
    ]) {
      const header = within(groupTable).getByRole('columnheader', { name: label });
      expect(header).toBeTruthy();
      expect(header.querySelector('[class*="tooltipContainer"]')).not.toBeNull();
    }
    assertHeaderTooltip(
      groupBoundariesHeader,
      'Критический (красный)\nПредупреждение (жёлтый)\nЦель (зелёный)',
    );
    assertHeaderTooltip(
      groupBlockingHeader,
      'переключатель включает или выключает его, а число от 0,00 до 1,00 задаёт минимальный порог оценки',
    );
    assertHeaderTooltip(
      groupWeightHeader,
      'Сумма весов групп и самостоятельных проверок должна быть 100%; при отклонении значение подсвечивается красным.',
    );
    expect(within(groupSection!).getByRole('searchbox', {
      name: 'Поиск групп проверок по названию или описанию',
    })).toBeTruthy();
    expect(within(groupSection!).getByRole('button', {
      name: 'Фильтры групп',
    })).toBeTruthy();
    expect(within(groupSection!).getByRole('group', {
      name: /Сортировка таблицы:/,
    })).toBeTruthy();
    expect(within(groupSection!).getByRole('button', {
      name: /Настройка колонок: 9 из 9/,
    })).toBeTruthy();
    expect(within(groupSection!).getByRole('button', {
      name: 'Добавить группу',
    })).toBeTruthy();
    for (const [label, width] of [
      ['Название группы', '162'],
      ['Описание группы', '240'],
      ['Проверок', '96'],
      ['Статус', '86'],
      ['Способ учёта', '110'],
      ['Вес', '54'],
      ['Агрегация', '80'],
      ['Пороги', '166'],
      ['Блокирующая', '104'],
    ] as const) {
      expect(within(groupTable).getByRole('slider', {
        name: `Изменить ширину столбца «${label}»`,
      }).getAttribute('aria-valuenow')).toBe(width);
    }
    const evaluatorHeading = screen.getByRole('heading', { name: 'Проверки' });
    expect(within(evaluatorHeading.parentElement!).queryByRole('button', {
      name: 'Распределить веса поровну',
    })).toBeNull();
    expect(screen.getByText(
      'Настройте состав групп, их вес и минимальный показатель перед выбором отдельных проверок.',
    )).toBeTruthy();
    expect(screen.queryByText('Служебный код группы')).toBeNull();

    let qualityRow = within(groupTable).getByRole('row', { name: 'Качество' });
    const qualityNameLink = within(qualityRow).getByRole('button', {
      name: 'Качество',
    });
    expect(qualityNameLink.className).toContain('profileNameLink');
    fireEvent.click(qualityRow.querySelector('[data-column-key="description"]')!);
    expect(screen.queryByRole('dialog', {
      name: 'Группа Качество',
    })).toBeNull();
    // The table keeps the row mounted while its interaction state changes, but
    // replaces cell controls during the render. Re-read the explicit trigger
    // to model the user clicking the visible group name after a row click.
    const qualityNameLinkAfterRowClick = within(
      within(groupTable).getByRole('row', { name: 'Качество' }),
    ).getByRole('button', { name: 'Качество' });
    fireEvent.click(qualityNameLinkAfterRowClick);
    const groupNameDrawer = await screen.findByRole('dialog', {
      name: 'Группа Качество',
    });
    expect(within(groupNameDrawer).getByRole('textbox', {
      name: 'Название группы «Качество»',
    })).toBeTruthy();
    expect((within(groupNameDrawer).getByRole('button', {
      name: 'Сохранить сведения',
    }) as HTMLButtonElement).disabled).toBe(true);
    expect((within(groupNameDrawer).getByRole('button', {
      name: 'Отменить изменения',
    }) as HTMLButtonElement).disabled).toBe(true);
    fireEvent.change(within(groupNameDrawer).getByRole('textbox', {
      name: 'Название группы «Качество»',
    }), { target: { value: 'Несохранённое имя' } });
    expect((within(groupNameDrawer).getByRole('button', {
      name: 'Сохранить сведения',
    }) as HTMLButtonElement).disabled).toBe(false);
    fireEvent.click(within(groupNameDrawer).getByRole('button', {
      name: 'Отменить изменения',
    }));
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Группа Качество',
    })).toBeNull());
    fireEvent.click(within(
      within(groupTable).getByRole('row', { name: 'Качество' }),
    ).getByRole('button', { name: 'Качество' }));
    const reopenedGroupDrawer = await screen.findByRole('dialog', {
      name: 'Группа Качество',
    });
    expect((within(reopenedGroupDrawer).getByRole('textbox', {
      name: 'Название группы «Качество»',
    }) as HTMLInputElement).value).toBe('Качество');
    fireEvent.click(within(reopenedGroupDrawer).getByRole('button', {
      name: 'Закрыть панель',
    }));
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Группа Качество',
    })).toBeNull());
    qualityRow = within(groupTable).getByRole('row', { name: 'Качество' });
    const qualityChecksCell = qualityRow.querySelector<HTMLElement>(
      '[data-column-key="evaluatorCount"]',
    );
    expect(qualityChecksCell).not.toBeNull();
    expect(qualityChecksCell?.textContent).toContain('2(41%)');
    expect(qualityChecksCell?.querySelector('[data-group-weight-sum="true"]')
      ?.getAttribute('data-tone')).toBe('danger');
    const qualityChecksLink = within(qualityRow).getByRole('button', {
      name: 'Показать проверки группы «Качество»: 2 (41%)',
    });
    expect(qualityChecksLink.className).toContain('groupTableCountLink');
    expect(qualityChecksLink.className).toContain('groupChecksSummary');
    expect(qualityChecksLink.textContent).toBe('2(41%)');
    expect(qualityChecksLink.querySelector('[data-group-weight-sum="true"]')?.textContent)
      .toBe('41%');
    expect(qualityChecksCell?.querySelector('[data-group-weight-sum="true"]')
      ?.getAttribute('class')).toContain('groupWeightSumInvalid');
    expect(qualityChecksLink.getAttribute('data-tone')).toBeNull();
    fireEvent.click(qualityChecksLink);
    await waitFor(() => expect(within(evaluatorTable).queryByText('Промо-механика'))
      .toBeNull());
    expect(within(groupTable).queryByRole('row', { name: 'Промо' })).toBeNull();
    expect(within(groupSection!).getByRole('button', {
      name: 'Фильтр по группе: Качество',
    })).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Фильтр по способу учёта: Качество',
    })).toBeTruthy();
    fireEvent.click(qualityChecksLink);
    await waitFor(() => expect(within(evaluatorTable).getByText('Промо-механика'))
      .toBeTruthy());
    expect(screen.getByRole('button', {
      name: 'Фильтр по способу учёта: Все способы учёта',
    })).toBeTruthy();
    expect(titleWeight.getAttribute('data-tone')).toBe('danger');
    const qualityWeightInput = within(qualityRow).getByRole('textbox', {
      name: 'Вес группы «Качество»',
    });
    expect(qualityWeightInput.getAttribute('data-tone')).toBeNull();
    const promoRow = within(groupTable).getByRole('row', { name: 'Промо' });
    const promoChecksCell = promoRow.querySelector<HTMLElement>(
      '[data-column-key="evaluatorCount"]',
    );
    expect(promoChecksCell?.textContent).toContain('1(100%)');
    expect(promoChecksCell?.querySelector('[data-group-weight-sum="true"]')
      ?.getAttribute('data-tone')).toBeNull();
    const promoWeightInput = within(promoRow).getByRole('textbox', {
      name: 'Вес группы «Промо»',
    });
    expect(promoWeightInput.getAttribute('data-tone')).toBeNull();
    const groupBoundariesCell = qualityRow.querySelector<HTMLElement>(
      '[data-column-key="boundaries"]',
    );
    expect(groupBoundariesCell).not.toBeNull();
    expect(Array.from(groupBoundariesCell!.querySelectorAll(
      '[data-table-status-badge="true"]',
    )).map(badge => badge.getAttribute('data-tone'))).toEqual([
      'danger',
      'warning',
      'success',
    ]);
    expect(groupBoundariesCell!.querySelectorAll('input')).toHaveLength(0);
    expect(groupBoundariesCell!.querySelector(
      '[data-table-boundaries-editor-mode="popover"]',
    )).not.toBeNull();
    const groupBoundariesTrigger = within(groupBoundariesCell!).getByRole('button', {
      name: 'Настроить Границы группы «Качество»',
    });
    expect(groupBoundariesTrigger.textContent).toContain('<0,50');
    expect(groupBoundariesTrigger.textContent).toContain('0,50-0,80');
    expect(groupBoundariesTrigger.textContent).toContain('≥0,80');
    expect(within(groupBoundariesCell!).queryByText('З', { exact: true })).toBeNull();
    expect(within(groupBoundariesCell!).queryByText('Ж', { exact: true })).toBeNull();
    expect(within(groupBoundariesCell!).queryByText('К', { exact: true })).toBeNull();
    const evaluatorBoundariesCell = within(
      within(evaluatorTable).getByRole('row', { name: /Длина заголовка/ }),
    ).getByRole('cell', { name: 'Пороги проверки «Длина заголовка»' });
    expect(Array.from(evaluatorBoundariesCell.querySelectorAll(
      '[data-table-status-badge="true"]',
    )).map(badge => badge.getAttribute('data-tone'))).toEqual([
      'danger',
      'warning',
      'success',
    ]);
    expect(evaluatorBoundariesCell.querySelectorAll('input')).toHaveLength(0);
    const evaluatorBoundariesTrigger = within(evaluatorBoundariesCell).getByRole('button', {
      name: 'Настроить Пороги проверки «Длина заголовка»',
    });
    expect(evaluatorBoundariesTrigger.textContent).toContain('<0,50');
    expect(evaluatorBoundariesTrigger.textContent).toContain('0,50-0,80');
    expect(evaluatorBoundariesTrigger.textContent).toContain('≥0,80');
    expect(within(evaluatorBoundariesCell).queryByText('З', { exact: true })).toBeNull();
    expect(within(evaluatorBoundariesCell).queryByText('Ж', { exact: true })).toBeNull();
    expect(within(evaluatorBoundariesCell).queryByText('К', { exact: true })).toBeNull();
    fireEvent.contextMenu(qualityRow, { clientX: 160, clientY: 120 });
    expect(screen.getByRole('menuitem', { name: 'Редактировать' })).toBeTruthy();
    expect(screen.getByRole('menuitem', { name: 'Удалить' })).toBeTruthy();
    expect(within(groupTable).queryByRole('textbox', {
      name: 'Название группы в таблице «Качество»',
    })).toBeNull();
    fireEvent.click(screen.getByRole('menuitem', { name: 'Редактировать' }));
    const groupDrawer = await screen.findByRole('dialog', {
      name: 'Группа Качество',
    });
    expect(within(groupDrawer).getByRole('textbox', {
      name: 'Название группы «Качество»',
    })).toBeTruthy();
    expect(within(groupDrawer).getByRole('textbox', {
      name: 'Описание группы «Качество»',
    })).toBeTruthy();
    fireEvent.click(within(groupDrawer).getByRole('button', {
      name: 'Закрыть панель',
    }));
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Группа Качество',
    })).toBeNull());

    const groupHeaderPagination = groupSection!.querySelector(
      '[data-table-pagination-variant="numbered"][data-table-pagination-placement="header"]',
    );
    expect(groupHeaderPagination).not.toBeNull();
    expect(groupHeaderPagination?.textContent).toContain('1-2 из 2');
    expect(groupHeaderPagination?.textContent).not.toContain('Показано');
    expect(groupHeaderPagination?.querySelector('[data-table-pagination-navigation="true"]'))
      .toBeNull();
    const groupFooter = groupSection!.querySelector(
      '[data-table-pagination-variant="compact"][data-table-pagination-placement="footer"]',
    );
    expect(groupFooter).not.toBeNull();
    expect(groupFooter?.textContent).toContain('Показано 1-2 из 2');
    expect(groupFooter?.querySelector('[data-table-pagination-page-number="true"]')?.textContent)
      .toBe('Страница 1 из 1');
    const groupFooterContainer = groupFooter?.closest<HTMLElement>(
      '[data-table-footer="true"]',
    );
    expect(groupFooterContainer?.parentElement?.matches('[data-storybook-scroll-area="true"]'))
      .toBe(true);
    expect(groupFooterContainer?.hasAttribute('data-table-footer-placement')).toBe(false);

    const qualityCountLink = within(groupTable).getByRole('button', {
      name: 'Показать проверки группы «Качество»: 2 (41%)',
    });
    const promoCountLink = within(groupTable).getByRole('button', {
      name: 'Показать проверки группы «Промо»: 1 (100%)',
    });
    expect(qualityCountLink.className).toContain('groupTableCountLink');
    expect(qualityCountLink.textContent).toBe('2(41%)');
    expect(qualityCountLink.querySelector('[data-group-weight-sum="true"]')?.textContent)
      .toBe('41%');
    expect(promoCountLink.textContent).toBe('1(100%)');
    expect(promoCountLink.querySelector('[data-group-weight-sum="true"]')?.textContent)
      .toBe('100%');
    fireEvent.click(qualityCountLink);
    await waitFor(() => {
      expect(within(evaluatorTable).getByText('Длина заголовка')).toBeTruthy();
      expect(within(evaluatorTable).getByText('Вопросительный знак')).toBeTruthy();
      expect(within(evaluatorTable).queryByText('Промо-механика')).toBeNull();
    });
    expect(within(groupTable).queryByRole('row', { name: 'Промо' })).toBeNull();
    fireEvent.click(qualityCountLink);
    await waitFor(() => expect(within(evaluatorTable).getByText('Промо-механика'))
      .toBeTruthy());
    expect(screen.getByRole('button', {
      name: 'Фильтр по способу учёта: Все способы учёта',
    })).toBeTruthy();
    fireEvent.click(qualityCountLink);
    await waitFor(() => expect(within(evaluatorTable).queryByText('Промо-механика'))
      .toBeNull());
    fireEvent.click(within(groupSection!).getByRole('button', {
      name: 'Сбросить фильтр по группе',
    }));
    await waitFor(() => expect(within(evaluatorTable).getByText('Промо-механика'))
      .toBeTruthy());

    const rowSelection = within(groupTable).getByRole('checkbox', {
      name: 'Выбрать строку QUALITY',
    });
    const qualityParticipationCell = qualityRow.querySelector(
      '[data-column-key="participation"]',
    );
    expect(qualityParticipationCell).not.toBeNull();
    fireEvent.click(qualityParticipationCell!);
    expect((rowSelection as HTMLInputElement).checked).toBe(false);
    expect(within(groupTable).getAllByText('Включена', { exact: true }).length)
      .toBeGreaterThan(0);
    const qualityEnabled = within(groupTable).getByRole('button', {
      name: 'Статус — группа «Качество»: Включена',
    }) as HTMLButtonElement;
    const qualityWeight = within(groupTable).getByRole('textbox', {
      name: 'Вес группы «Качество»',
    });
    const qualityHardGate = within(groupTable).getByRole('switch', {
      name: 'Качество: блокировка выключена',
    });
    const qualityAccountingMode = within(groupTable).getByRole('button', {
      name: 'Способ учёта группы «Качество»: учитывается',
    });
    expect(qualityAccountingMode.textContent).toContain('Учитывается');
    expect(qualityAccountingMode.querySelector('[data-table-status-badge="true"]')
      ?.getAttribute('data-tone')).toBe('info');
    expect(qualityAccountingMode.parentElement?.getAttribute('data-table-cell-control'))
      .toBe('true');
    expect(qualityAccountingMode.getAttribute('aria-pressed')).toBe('true');
    fireEvent.click(qualityAccountingMode);
    expect(screen.queryByRole('listbox')).toBeNull();
    const excludedQualityAccountingMode = within(groupTable).getByRole('button', {
      name: 'Способ учёта группы «Качество»: не учитывается',
    });
    expect(excludedQualityAccountingMode.textContent).toContain('Не учитывается');
    expect(excludedQualityAccountingMode.querySelector('[data-table-status-badge="true"]')
      ?.getAttribute('data-tone')).toBe('neutral');
    expect(excludedQualityAccountingMode.getAttribute('aria-pressed')).toBe('false');
    fireEvent.click(excludedQualityAccountingMode);
    const restoredQualityAccountingMode = within(groupTable).getByRole('button', {
      name: 'Способ учёта группы «Качество»: учитывается',
    });
    expect(restoredQualityAccountingMode.getAttribute('aria-pressed')).toBe('true');
    expect(screen.queryByRole('listbox')).toBeNull();
    expect(qualityEnabled.getAttribute('aria-pressed')).toBe('true');
    expect((qualityWeight as HTMLInputElement).value).toBe('70%');
    const qualityAggregation = within(groupTable).getByRole('button', {
      name: 'Агрегация группы «Качество»',
    });
    const qualityThresholdOperator = within(groupTable).getByRole('button', {
      name: 'Условие порога группы «Качество»',
    });
    const qualityThresholdCell = qualityRow.querySelector<HTMLElement>(
      '[data-column-key="hardGate"]',
    );
    expect(qualityThresholdCell).not.toBeNull();
    expect(qualityHardGate.closest('[data-column-key="hardGate"]'))
      .toBe(qualityThresholdCell);
    expect(qualityThresholdCell?.querySelector('[role="button"]'))
      .toBe(qualityThresholdOperator);
    expect(qualityThresholdOperator.textContent?.trim()).toBe('≥');
    expect(qualityThresholdOperator.getAttribute('data-button-height')).toBe('auto');
    const qualityThreshold = within(groupTable).getByRole('textbox', {
      name: 'Порог группы «Качество»',
    });
    expect((qualityThreshold as HTMLInputElement).value).toBe('0,75');
    expect((rowSelection as HTMLInputElement).checked).toBe(false);
    expect(qualityEnabled.getAttribute('aria-pressed')).toBe('true');
    expect((qualityWeight as HTMLInputElement).disabled).toBe(false);
    expect((qualityHardGate as HTMLInputElement).disabled).toBe(false);
    expect(qualityAggregation.textContent?.trim()).toBe('Среднее');
    expect(qualityAggregation.parentElement?.className).toContain('evaluatorTableSelect');
    expect(qualityAggregation.parentElement?.getAttribute('data-table-cell-control'))
      .toBe('true');
    expect(qualityAggregation.querySelector('[data-table-status-badge="true"]'))
      .not.toBeNull();
    fireEvent.click(qualityThresholdOperator);
    const qualityThresholdOptions = screen.getByRole('listbox');
    expect(within(qualityThresholdOptions).getAllByRole('option').map(option => option.textContent))
      .toEqual([
        'Равно (=)',
        'Больше (>)',
        'Больше или равно (≥)',
        'Меньше (<)',
        'Меньше или равно (≤)',
      ]);
    fireEvent.click(within(qualityThresholdOptions).getByRole('option', {
      name: 'Меньше (<)',
    }));
    expect(qualityThresholdOperator.textContent?.trim()).toBe('<');
    expect((qualityThreshold as HTMLInputElement).value).toBe('0,75');
    fireEvent.click(qualityAggregation.parentElement!);
    const qualityAggregationOptions = screen.getAllByRole('listbox').find(listbox => (
      [...listbox.querySelectorAll('[role="option"]')]
        .map(option => option.textContent?.trim())
        .join('|') === 'Максимум|Среднее|Минимум|P50|P95|P99'
    ));
    expect(qualityAggregationOptions).toBeTruthy();
    expect(within(qualityAggregationOptions!).getAllByRole('option').map(option => option.textContent))
      .toEqual(['Максимум', 'Среднее', 'Минимум', 'P50', 'P95', 'P99']);
    fireEvent.click(within(qualityAggregationOptions!).getByRole('option', {
      name: 'Максимум',
    }));
    expect(qualityAggregation.textContent?.trim()).toBe('Максимум');

    fireEvent.click(rowSelection);
    expect((rowSelection as HTMLInputElement).checked).toBe(true);
    expect((qualityWeight as HTMLInputElement).disabled).toBe(false);
    expect((qualityHardGate as HTMLInputElement).disabled).toBe(false);

    fireEvent.click(qualityEnabled);
    const inactiveQualityEnabled = within(groupTable).getByRole('button', {
      name: 'Статус — группа «Качество»: Выключена',
    }) as HTMLButtonElement;
    expect(inactiveQualityEnabled.getAttribute('aria-pressed')).toBe('false');
    expect(within(groupTable).getAllByText('Выключена', { exact: true }).length)
      .toBeGreaterThan(0);
    const inactiveQualityRow = within(groupTable).getByRole('row', { name: 'Качество' });
    expect(inactiveQualityRow.querySelector('[data-column-key="weight"]')?.textContent)
      .toBe('—');
    expect(within(inactiveQualityRow).queryByRole('textbox', {
      name: 'Вес группы «Качество»',
    })).toBeNull();
    expect((within(inactiveQualityRow).getByRole('button', {
      name: 'Способ учёта группы «Качество»: учитывается',
    }) as HTMLButtonElement).disabled).toBe(true);
    expect(within(inactiveQualityRow).getByRole('button', {
      name: 'Агрегация группы «Качество»',
    }).getAttribute('aria-disabled')).toBe('true');
    const inactiveQualityBoundaries = inactiveQualityRow.querySelector<HTMLElement>(
      '[data-column-key="boundaries"]',
    );
    expect(inactiveQualityBoundaries).not.toBeNull();
    expect((within(inactiveQualityBoundaries!).getByRole('button', {
      name: 'Настроить Границы группы «Качество»',
    }) as HTMLButtonElement).disabled).toBe(true);
    expect((within(inactiveQualityRow).getByRole('switch', {
      name: 'Качество: блокировка выключена',
    }) as HTMLButtonElement).disabled).toBe(true);
    expect((within(inactiveQualityRow).getByRole('textbox', {
      name: 'Порог группы «Качество»',
    }) as HTMLInputElement).disabled).toBe(true);
    expect(within(inactiveQualityRow).getByRole('button', {
      name: 'Условие порога группы «Качество»',
    }).getAttribute('aria-disabled')).toBe('true');
  });

  it('autosaves enabled statuses with an unbalanced budget and restores own child status on reload', async () => {
    const baseForm = weightedConfiguredForm();
    const configuredForm = {
      ...baseForm,
      schemaVersion: 'push-evaluation-profile-v2',
      evaluatorBindings: baseForm.evaluatorBindings.map(binding => ({
        ...binding,
        enabled: true,
      })),
      scoreFormula: {
        ...baseForm.scoreFormula!,
        schemaVersion: 'push-profile-score-formula-v3',
        groups: baseForm.scoreFormula!.groups.map(group => ({ ...group, enabled: true })),
        evaluatorWeights: baseForm.scoreFormula!.evaluatorWeights.map(member => ({
          ...member,
          enabled: true,
        })),
      },
      decisionPolicy: {
        ...baseForm.decisionPolicy!,
        floorRules: [
          ...baseForm.decisionPolicy!.floorRules,
          {
            scope: 'EVALUATOR' as const,
            targets: ['TOV_TITLE_LENGTH'],
            minimumScore: 0.84,
            operator: 'GREATER_THAN_OR_EQUAL' as const,
            onBreach: 'REVIEW' as const,
            allowAdvisory: false,
            hardGate: true,
          },
          {
            scope: 'GROUP' as const,
            targets: ['PROMO'],
            minimumScore: 0.82,
            operator: 'LESS_THAN' as const,
            onBreach: 'REVIEW' as const,
            allowAdvisory: false,
            hardGate: true,
          },
        ],
      },
    } as unknown as PushProfileForm;
    let savedForm = configuredForm;
    let revision = 1;
    mocks.getDraft.mockImplementation(() => Promise.resolve({
      resource: { ...draft(revision), form: savedForm },
      etag: `"push-profile-draft-v1-${revision}"`,
    }));
    mocks.updateDraft.mockImplementation((
      _project: string,
      _draft: string,
      _etag: string,
      submittedForm: PushProfileForm,
    ) => {
      savedForm = submittedForm;
      revision += 1;
      return Promise.resolve({
        resource: { ...draft(revision), form: submittedForm },
        etag: `"push-profile-draft-v1-${revision}"`,
      });
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    let evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });
    fireEvent.click(within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Включена',
    }));
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1));

    const firstSaved = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(firstSaved).toEqual(expect.objectContaining({
      schemaVersion: 'push-evaluation-profile-v2',
      scoreFormula: expect.objectContaining({
        schemaVersion: 'push-profile-score-formula-v3',
      }),
    }));
    expect(firstSaved.evaluatorBindings.find(binding => (
      binding.evaluatorCode === 'TOV_TITLE_LENGTH'
    ))).toEqual(expect.objectContaining({ enabled: false }));
    expect(firstSaved.scoreFormula?.evaluatorWeights.find(member => (
      member.evaluatorCode === 'TOV_TITLE_LENGTH'
    ))).toEqual(expect.objectContaining({ enabled: false, weight: 60 }));
    expect(firstSaved.scoreFormula?.groups.map(group => group.weight)).toEqual([70, 30]);
    expect(firstSaved.decisionPolicy?.floorRules.find(rule => (
      rule.scope === 'EVALUATOR' && rule.targets.includes('TOV_TITLE_LENGTH')
    ))).toEqual(expect.objectContaining({ minimumScore: 0.84, hardGate: true }));

    cleanup();
    renderPushQualityTest(<PushProfileBuilderPage />);
    evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });
    expect(within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Выключена',
    }).getAttribute('aria-pressed')).toBe('false');
    const restoredTitleThreshold = within(evaluatorTable).getByRole('textbox', {
      name: 'Порог проверки «Длина заголовка»',
    }) as HTMLInputElement;
    expect(restoredTitleThreshold.value).toBe('0,84');
    expect(restoredTitleThreshold.disabled).toBe(true);
    expect((within(evaluatorTable).getByRole('switch', {
      name: 'Длина заголовка: блокировка включена',
    }) as HTMLButtonElement).disabled).toBe(true);

    const groupTable = await screen.findByRole('table', { name: 'Группы проверок' });
    fireEvent.click(within(groupTable).getByRole('button', {
      name: 'Статус — группа «Промо»: Включена',
    }));
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(2));
    const secondSaved = mocks.updateDraft.mock.calls[1][3] as PushProfileForm;
    expect(secondSaved.scoreFormula?.groups.find(group => group.groupId === 'PROMO'))
      .toEqual(expect.objectContaining({ enabled: false, weight: 30 }));
    expect(secondSaved.scoreFormula?.evaluatorWeights.find(member => (
      member.evaluatorCode === 'TOV_PROMO_MECHANIC_CLARITY'
    ))).toEqual(expect.objectContaining({ enabled: true, weight: 100 }));
    expect(secondSaved.decisionPolicy?.floorRules).toContainEqual(
      expect.objectContaining({
        scope: 'GROUP',
        targets: ['PROMO'],
        minimumScore: 0.82,
        hardGate: true,
      }),
    );

    cleanup();
    renderPushQualityTest(<PushProfileBuilderPage />);
    const reloadedGroups = await screen.findByRole('table', { name: 'Группы проверок' });
    const promoStatus = within(reloadedGroups).getByRole('button', {
      name: 'Статус — группа «Промо»: Выключена',
    }) as HTMLButtonElement;
    expect(promoStatus.getAttribute('aria-pressed')).toBe('false');
    const reloadedChecks = await screen.findByRole('table', { name: 'Проверки профиля' });
    const promoCheckStatus = within(reloadedChecks).getByRole('button', {
      name: 'Статус — проверка «Промо-механика»: Включена',
    }) as HTMLButtonElement;
    expect(promoCheckStatus.getAttribute('aria-pressed')).toBe('true');
    expect(promoCheckStatus.disabled).toBe(true);
    expect(document.querySelector('[data-weight-rebalance-notice="true"]')).not.toBeNull();
    expect(mocks.updateDraft).toHaveBeenCalledTimes(2);
  });

  it('applies the group field-state matrix and round-trips excluded settings and composition', async () => {
    const configuredForm = weightedConfiguredForm();
    configuredForm.scoreFormula = {
      ...configuredForm.scoreFormula!,
      groups: configuredForm.scoreFormula!.groups.map(group => ({
        ...group,
        aggregation: group.groupId === 'QUALITY' ? 'P95' : 'AVERAGE',
        participatesInCalculation: true,
      })),
      scoreBandOverrides: [
        { scope: 'GROUP', target: 'QUALITY', redLowerInclusive: 0, yellowLowerInclusive: 0.4, greenLowerInclusive: 0.7 },
      ],
    };
    configuredForm.decisionPolicy = {
      ...configuredForm.decisionPolicy!,
      floorRules: [
        ...configuredForm.decisionPolicy!.floorRules,
        {
          scope: 'GROUP',
          targets: ['QUALITY'],
          minimumScore: 0.82,
          operator: 'LESS_THAN',
          onBreach: 'REVIEW',
          allowAdvisory: false,
          hardGate: false,
        },
      ],
    };
    let savedForm = configuredForm;
    mocks.getDraft.mockImplementation(() => Promise.resolve({
      resource: { ...draft(), form: savedForm },
      etag: '"push-profile-draft-v1-1"',
    }));
    mocks.updateDraft.mockImplementation((
      _project: string,
      _draft: string,
      _etag: string,
      submittedForm: PushProfileForm,
    ) => {
      savedForm = submittedForm;
      return Promise.resolve({
        resource: { ...draft(2), form: submittedForm },
        etag: '"push-profile-draft-v1-2"',
      });
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    let groupTable = await screen.findByRole('table', { name: 'Группы проверок' });
    const getQualityRow = () => within(groupTable).getByRole('row', { name: 'Качество' });
    const getQualityAccounting = () => within(getQualityRow()).getByRole('button', {
      name: /Способ учёта группы «Качество»:/,
    }) as HTMLButtonElement;
    const getQualityAggregation = () => within(getQualityRow()).getByRole('button', {
      name: 'Агрегация группы «Качество»',
    });
    const getQualityBoundariesCell = () => getQualityRow().querySelector<HTMLElement>(
      '[data-column-key="boundaries"]',
    )!;
    const getQualityHardGate = () => within(getQualityRow()).getByRole('switch', {
      name: /Качество: блокировка /,
    }) as HTMLButtonElement;
    const getQualityThreshold = () => within(getQualityRow()).getByRole('textbox', {
      name: 'Порог группы «Качество»',
    }) as HTMLInputElement;
    const getQualityThresholdOperator = () => within(getQualityRow()).getByRole('button', {
      name: 'Условие порога группы «Качество»',
    });
    const assertGroupState = ({
      enabled,
      participating,
      hardGate,
    }: {
      enabled: boolean;
      participating: boolean;
      hardGate: boolean;
    }) => {
      const row = getQualityRow();
      const weightCell = row.querySelector<HTMLElement>('[data-column-key="weight"]');
      expect(weightCell).not.toBeNull();
      if (enabled && participating) {
        expect((within(row).getByRole('textbox', {
          name: 'Вес группы «Качество»',
        }) as HTMLInputElement).value).toBe('70%');
      } else {
        expect(weightCell?.textContent).toBe('—');
        expect(within(row).queryByRole('textbox', {
          name: 'Вес группы «Качество»',
        })).toBeNull();
      }

      const accounting = getQualityAccounting();
      expect(accounting.getAttribute('aria-pressed')).toBe(String(participating));
      expect(accounting.disabled).toBe(!enabled);

      const aggregation = getQualityAggregation();
      expect(aggregation.getAttribute('aria-disabled')).toBe(
        enabled && participating ? null : 'true',
      );
      const aggregationContainer = aggregation.parentElement;
      expect(aggregationContainer?.className).toContain('tableAggregationValue');
      expect(aggregationContainer?.className.includes('tableAggregationHardGateActive'))
        .toBe(enabled && !participating && hardGate);

      const boundariesCell = getQualityBoundariesCell();
      const boundaries = boundariesCell.querySelector<HTMLElement>(
        '[data-table-boundaries-muted="true"]',
      );
      expect(Boolean(boundaries)).toBe(!participating);
      expect(Array.from(boundariesCell.querySelectorAll('[data-table-status-badge="true"]'))
        .map(badge => badge.getAttribute('data-tone'))).toEqual([
        'danger',
        'warning',
        'success',
      ]);
      expect((within(boundariesCell).getByRole('button', {
        name: 'Настроить Границы группы «Качество»',
      }) as HTMLButtonElement).disabled).toBe(!enabled || !participating);

      expect(getQualityHardGate().disabled).toBe(!enabled);
      expect(getQualityThreshold().disabled).toBe(!enabled);
      expect(getQualityThresholdOperator().getAttribute('aria-disabled')).toBe(
        enabled ? null : 'true',
      );
    };

    assertGroupState({ enabled: true, participating: true, hardGate: false });
    expect(getQualityAggregation().textContent?.trim()).toBe('P95');
    expect(getQualityThresholdOperator().textContent?.trim()).toBe('<');
    expect(getQualityThreshold().value).toBe('0,82');
    expect(getQualityAccounting().getAttribute('aria-pressed')).toBe('true');
    expect(screen.queryByRole('listbox')).toBeNull();

    fireEvent.click(getQualityAccounting());
    assertGroupState({ enabled: true, participating: false, hardGate: false });
    expect(getQualityAggregation().textContent?.trim()).toBe('P95');

    fireEvent.click(getQualityHardGate());
    assertGroupState({ enabled: true, participating: false, hardGate: true });
    expect(getQualityAggregation().textContent?.trim()).toBe('P95');
    expect(getQualityHardGate().getAttribute('aria-checked')).toBe('true');

    fireEvent.click(within(getQualityRow()).getByRole('button', {
      name: 'Статус — группа «Качество»: Включена',
    }));
    assertGroupState({ enabled: false, participating: false, hardGate: true });

    fireEvent.click(within(getQualityRow()).getByRole('button', {
      name: 'Статус — группа «Качество»: Выключена',
    }));
    assertGroupState({ enabled: true, participating: false, hardGate: true });

    fireEvent.click(getQualityAccounting());
    assertGroupState({ enabled: true, participating: true, hardGate: true });
    expect(getQualityAggregation().textContent?.trim()).toBe('P95');
    expect(getQualityThreshold().value).toBe('0,82');
    expect(getQualityHardGate().getAttribute('aria-checked')).toBe('true');

    fireEvent.click(getQualityAccounting());
    assertGroupState({ enabled: true, participating: false, hardGate: true });
    fireEvent.click(within(document.querySelector<HTMLElement>('[data-weight-rebalance-notice="true"]')!)
      .getByRole('button', { name: 'Применить все' }));
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1));

    const savedGroup = savedForm.scoreFormula!.groups.find(group => group.groupId === 'QUALITY');
    expect(savedGroup).toEqual(expect.objectContaining({
      groupId: 'QUALITY',
      weight: 70,
      aggregation: 'P95',
      participatesInCalculation: false,
    }));
    expect(savedForm.scoreFormula?.evaluatorWeights.filter(member => member.groupId === 'QUALITY'))
      .toEqual(expect.arrayContaining([
        expect.objectContaining({
          evaluatorCode: 'TOV_TITLE_LENGTH',
          groupId: 'QUALITY',
          weight: 60,
          participatesInCalculation: true,
        }),
        expect.objectContaining({
          evaluatorCode: 'TOV_QUESTION_MARK',
          groupId: 'QUALITY',
          weight: 40,
          participatesInCalculation: true,
        }),
      ]));
    expect(savedForm.scoreFormula?.scoreBandOverrides).toEqual(expect.arrayContaining([
      expect.objectContaining({
        scope: 'GROUP',
        target: 'QUALITY',
        redLowerInclusive: 0,
        yellowLowerInclusive: 0.4,
        greenLowerInclusive: 0.7,
      }),
    ]));
    expect(savedForm.decisionPolicy?.floorRules.find(rule => (
      rule.scope === 'GROUP' && rule.targets.includes('QUALITY')
    ))).toEqual(expect.objectContaining({
      minimumScore: 0.82,
      operator: 'LESS_THAN',
      hardGate: true,
    }));

    cleanup();
    renderPushQualityTest(<PushProfileBuilderPage />);
    groupTable = await screen.findByRole('table', { name: 'Группы проверок' });
    assertGroupState({ enabled: true, participating: false, hardGate: true });
    expect(getQualityAggregation().textContent?.trim()).toBe('P95');
    expect(getQualityHardGate().getAttribute('aria-checked')).toBe('true');
  });

  it('offers confirmed redistribution and marks the remaining group weight after exclusion', async () => {
    let savedForm = weightedConfiguredForm();
    mocks.getDraft.mockImplementation(() => Promise.resolve({
      resource: { ...draft(), form: savedForm }, etag: '"push-profile-draft-v1-1"',
    }));
    mocks.updateDraft.mockImplementation((_project: string, _draft: string, _etag: string, submitted: PushProfileForm) => {
      savedForm = submitted;
      return Promise.resolve({ resource: { ...draft(2), form: submitted }, etag: '"push-profile-draft-v1-2"' });
    });
    window.history.replaceState({}, '', `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`);
    renderPushQualityTest(<PushProfileBuilderPage />);
    const table = await screen.findByRole('table', { name: 'Группы проверок' });
    fireEvent.click(within(table).getByRole('button', { name: 'Способ учёта группы «Качество»: учитывается' }));
    expect(within(table).queryByRole('textbox', { name: 'Вес группы «Качество»' })).toBeNull();
    const remainingWeight = within(table).getByRole('textbox', { name: 'Вес группы «Промо»' });
    expect(remainingWeight.closest('[data-tone="danger"]')).not.toBeNull();
    const notice = document.querySelector<HTMLElement>('[data-weight-rebalance-notice="true"]')!;
    expect(notice).not.toBeNull();
    await new Promise(resolve => window.setTimeout(resolve, 750));
    expect(mocks.updateDraft).toHaveBeenCalledTimes(1);
    expect(savedForm.scoreFormula!.groups.map(group => group.weight)).toEqual([70, 30]);
    expect(savedForm.scoreFormula!.groups[0].participatesInCalculation).toBe(false);
    fireEvent.click(within(notice).getByRole('button', { name: 'Применить все' }));
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(2));
    expect(savedForm.scoreFormula!.groups.map(group => group.weight)).toEqual([70, 100]);
    expect(savedForm.scoreFormula!.groups[0].participatesInCalculation).toBe(false);
    await waitFor(() => expect(document.querySelector(
      '[data-weight-rebalance-notice="true"]',
    )).toBeNull());
    cleanup();
    renderPushQualityTest(<PushProfileBuilderPage />);
    const reloaded = await screen.findByRole('table', { name: 'Группы проверок' });
    expect(within(reloaded).queryByRole('textbox', { name: 'Вес группы «Качество»' })).toBeNull();
    expect((within(reloaded).getByRole('textbox', { name: 'Вес группы «Промо»' }) as HTMLInputElement).value).toBe('100%');
  });

  it('hydrates an excluded group hard gate from the saved group floor rule', async () => {
    const configuredForm = weightedConfiguredForm();
    configuredForm.scoreFormula = {
      ...configuredForm.scoreFormula!,
      groups: configuredForm.scoreFormula!.groups.map(group => ({
        ...group,
        aggregation: 'P95',
        participatesInCalculation: group.groupId === 'QUALITY' ? false : true,
      })),
    };
    configuredForm.decisionPolicy = {
      ...configuredForm.decisionPolicy!,
      floorRules: [
        ...configuredForm.decisionPolicy!.floorRules,
        {
          scope: 'GROUP',
          targets: ['QUALITY'],
          minimumScore: 0.82,
          operator: 'LESS_THAN',
          onBreach: 'REVIEW',
          allowAdvisory: false,
          hardGate: true,
        },
      ],
    };
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: configuredForm },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const groupTable = await screen.findByRole('table', { name: 'Группы проверок' });
    const qualityRow = within(groupTable).getByRole('row', { name: 'Качество' });
    const accounting = within(qualityRow).getByRole('button', {
      name: 'Способ учёта группы «Качество»: не учитывается',
    }) as HTMLButtonElement;
    expect(accounting.getAttribute('aria-pressed')).toBe('false');
    expect(accounting.disabled).toBe(false);

    const hardGate = within(qualityRow).getByRole('switch', {
      name: 'Качество: блокировка включена',
    }) as HTMLInputElement;
    expect(hardGate.checked).toBe(true);
    expect(hardGate.disabled).toBe(false);

    const aggregation = within(qualityRow).getByRole('button', {
      name: 'Агрегация группы «Качество»',
    });
    expect(aggregation.getAttribute('aria-disabled')).toBe('true');
    expect(aggregation.parentElement?.className)
      .toContain('tableAggregationHardGateActive');
    expect(aggregation.getAttribute('title')).toContain(
      'сохранено включённое блокирующее правило',
    );
  });

  it('formats evaluator boundaries as readable ranges for custom thresholds', async () => {
    const configuredForm = weightedConfiguredForm();
    const displayBands = [
      { bandCode: 'LOW', label: 'Низкое качество', lowerInclusive: 0, upperExclusive: 0.1, colorToken: 'danger' },
      { bandCode: 'MEDIUM', label: 'Требует внимания', lowerInclusive: 0.1, upperExclusive: 0.5, colorToken: 'warning' },
      { bandCode: 'HIGH', label: 'Высокое качество', lowerInclusive: 0.5, upperExclusive: 1, colorToken: 'success' },
    ] as NonNullable<NonNullable<PushProfileForm['scoreFormula']>['displayBands']>;
    mocks.getDraft.mockResolvedValue({
      resource: {
        ...draft(),
        form: {
          ...configuredForm,
          scoreFormula: {
            ...configuredForm.scoreFormula!,
            displayBands,
          },
        },
      },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });
    const evaluatorBoundariesCell = within(
      within(evaluatorTable).getByRole('row', { name: /Длина заголовка/ }),
    ).getByRole('cell', { name: 'Пороги проверки «Длина заголовка»' });
    const evaluatorBoundariesTrigger = within(evaluatorBoundariesCell).getByRole('button', {
      name: 'Настроить Пороги проверки «Длина заголовка»',
    });
    expect(evaluatorBoundariesTrigger.textContent).toContain('<0,10');
    expect(evaluatorBoundariesTrigger.textContent).toContain('0,10-0,50');
    expect(evaluatorBoundariesTrigger.textContent).toContain('≥0,50');
  });

  it('selects group and evaluator rows with Ctrl-click without selecting on plain click', async () => {
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: weightedConfiguredForm() },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const groupTable = await screen.findByRole('table', { name: 'Группы проверок' });
    const evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });
    const groupRow = within(groupTable).getByRole('row', { name: 'Качество' });
    const evaluatorRow = within(evaluatorTable).getByRole('row', {
      name: /Длина заголовка/,
    });
    const groupCheckbox = within(groupRow).getByRole('checkbox', {
      name: /Выбрать строку/,
    }) as HTMLInputElement;
    const evaluatorCheckbox = within(evaluatorRow).getByRole('checkbox', {
      name: /Выбрать строку/,
    }) as HTMLInputElement;

    fireEvent.click(groupRow);
    fireEvent.click(evaluatorRow);
    expect(groupCheckbox.checked).toBe(false);
    expect(evaluatorCheckbox.checked).toBe(false);

    fireEvent.click(groupRow, { ctrlKey: true });
    fireEvent.click(evaluatorRow, { ctrlKey: true });
    expect(groupCheckbox.checked).toBe(true);
    expect(evaluatorCheckbox.checked).toBe(true);

    fireEvent.click(groupRow, { ctrlKey: true });
    fireEvent.click(evaluatorRow, { ctrlKey: true });
    expect(groupCheckbox.checked).toBe(false);
    expect(evaluatorCheckbox.checked).toBe(false);
  });

  it('uses native numeric controls for focused editable table cells', async () => {
    const configuredForm = weightedConfiguredForm();
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: configuredForm },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const groupTable = await screen.findByRole('table', { name: 'Группы проверок' });
    const evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });

    const evaluatorWeight = within(evaluatorTable).getByRole('textbox', {
      name: 'Вклад проверки «Длина заголовка»',
    }) as HTMLInputElement;
    expect(evaluatorWeight.value).toBe('60%');
    expect(evaluatorWeight.getAttribute('data-table-cell-display')).toBeNull();
    evaluatorWeight.focus();
    fireEvent.focus(evaluatorWeight);
    expect(evaluatorWeight.type).toBe('number');
    expect(evaluatorWeight.value).toBe('60');
    expect(evaluatorWeight.min).toBe('0');
    expect(evaluatorWeight.max).toBe('100');
    expect(evaluatorWeight.step).toBe('1');
    fireEvent.wheel(evaluatorWeight, { deltaY: -1 });
    expect(evaluatorWeight.value).toBe('61');
    fireEvent.change(evaluatorWeight, { target: { value: '61' } });
    expect(evaluatorWeight.value).toBe('61');
    fireEvent.change(evaluatorWeight, { target: { value: '60' } });
    expect(evaluatorWeight.value).toBe('60');
    fireEvent.change(evaluatorWeight, { target: { value: '60.5' } });
    expect(evaluatorWeight.value).toBe('60.5');
    fireEvent.blur(evaluatorWeight);
    expect(evaluatorWeight.type).toBe('text');
    expect(evaluatorWeight.value).toBe('60%');

    const evaluatorThreshold = within(evaluatorTable).getByRole('textbox', {
      name: 'Порог проверки «Длина заголовка»',
    }) as HTMLInputElement;
    evaluatorThreshold.focus();
    fireEvent.focus(evaluatorThreshold);
    expect(evaluatorThreshold.type).toBe('number');
    expect(evaluatorThreshold.value).toBe('0.75');
    expect(evaluatorThreshold.min).toBe('0');
    expect(evaluatorThreshold.max).toBe('1');
    expect(evaluatorThreshold.step).toBe('0.01');
    fireEvent.wheel(evaluatorThreshold, { deltaY: -1 });
    expect(evaluatorThreshold.value).toBe('0.76');
    fireEvent.change(evaluatorThreshold, { target: { value: '0.76' } });
    expect(evaluatorThreshold.value).toBe('0.76');
    fireEvent.change(evaluatorThreshold, { target: { value: '0.75' } });
    expect(evaluatorThreshold.value).toBe('0.75');
    fireEvent.blur(evaluatorThreshold);
    expect(evaluatorThreshold.type).toBe('text');
    expect(evaluatorThreshold.value).toBe('0,75');

    const evaluatorRow = within(evaluatorTable).getByRole('row', { name: /Длина заголовка/ });
    const evaluatorBoundariesCell = evaluatorRow.querySelector(
      '[data-column-key="boundaries"]',
    ) as HTMLElement;
    expect(evaluatorBoundariesCell.querySelectorAll('input')).toHaveLength(0);
    const evaluatorBoundariesTrigger = within(evaluatorBoundariesCell).getByRole('button', {
      name: 'Настроить Пороги проверки «Длина заголовка»',
    });
    fireEvent.click(evaluatorBoundariesTrigger);
    const evaluatorBoundariesEditor = await screen.findByRole('dialog', {
      name: 'Настройка Пороги проверки «Длина заголовка»',
    });
    const evaluatorYellowBoundary = within(evaluatorBoundariesEditor).getByLabelText(
      'Граница жёлтой зоны Пороги проверки «Длина заголовка»',
    ) as HTMLInputElement;
    expect(evaluatorYellowBoundary.type).toBe('number');
    expect(evaluatorYellowBoundary.value).toBe('0.50');
    expect(evaluatorYellowBoundary.min).toBe('0');
    expect(evaluatorYellowBoundary.max).toBe('0.8');
    expect(evaluatorYellowBoundary.step).toBe('0.01');
    evaluatorYellowBoundary.focus();
    fireEvent.focus(evaluatorYellowBoundary);
    fireEvent.wheel(evaluatorYellowBoundary, { deltaY: -1 });
    expect(evaluatorYellowBoundary.value).toBe('0.51');
    fireEvent.change(evaluatorYellowBoundary, { target: { value: '0.5' } });
    expect(evaluatorYellowBoundary.value).toBe('0.5');
    const evaluatorGreenBoundary = within(evaluatorBoundariesEditor).getByLabelText(
      'Граница зелёной зоны Пороги проверки «Длина заголовка»',
    ) as HTMLInputElement;
    expect(evaluatorGreenBoundary.type).toBe('number');
    expect(evaluatorGreenBoundary.value).toBe('0.80');
    expect(evaluatorGreenBoundary.min).toBe('0.5');
    expect(evaluatorGreenBoundary.max).toBe('0.99');
    expect(evaluatorGreenBoundary.step).toBe('0.01');
    fireEvent.change(evaluatorGreenBoundary, { target: { value: '0.50' } });
    expect(evaluatorGreenBoundary.value).toBe('0.80');
    expect(within(evaluatorBoundariesEditor).queryByLabelText(
      /Красная граница/,
    )).toBeNull();
    fireEvent.keyDown(document, { key: 'Escape' });
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Настройка Пороги проверки «Длина заголовка»',
    })).toBeNull());
    expect(evaluatorBoundariesTrigger.textContent).toContain('<0,50');

    const groupWeight = within(groupTable).getByRole('textbox', {
      name: 'Вес группы «Качество»',
    }) as HTMLInputElement;
    groupWeight.focus();
    fireEvent.focus(groupWeight);
    expect(groupWeight.type).toBe('number');
    expect(groupWeight.value).toBe('70');
    expect(groupWeight.min).toBe('0');
    expect(groupWeight.max).toBe('100');
    expect(groupWeight.step).toBe('1');
    fireEvent.wheel(groupWeight, { deltaY: -1 });
    expect(groupWeight.value).toBe('71');
    fireEvent.change(groupWeight, { target: { value: '71' } });
    expect(groupWeight.value).toBe('71');
    expect(groupWeight.getAttribute('data-tone')).toBe('danger');
    fireEvent.change(groupWeight, { target: { value: '70' } });
    expect(groupWeight.value).toBe('70');
    expect(groupWeight.getAttribute('data-tone')).toBeNull();
    fireEvent.blur(groupWeight);
    expect(groupWeight.type).toBe('text');
    expect(groupWeight.value).toBe('70%');

    const groupThreshold = within(groupTable).getByRole('textbox', {
      name: 'Порог группы «Качество»',
    }) as HTMLInputElement;
    groupThreshold.focus();
    fireEvent.focus(groupThreshold);
    expect(groupThreshold.type).toBe('number');
    expect(groupThreshold.value).toBe('0.75');
    expect(groupThreshold.min).toBe('0');
    expect(groupThreshold.max).toBe('1');
    expect(groupThreshold.step).toBe('0.01');
    fireEvent.wheel(groupThreshold, { deltaY: -1 });
    expect(groupThreshold.value).toBe('0.76');
    fireEvent.change(groupThreshold, { target: { value: '0.76' } });
    expect(groupThreshold.value).toBe('0.76');
    fireEvent.change(groupThreshold, { target: { value: '0.75' } });
    expect(groupThreshold.value).toBe('0.75');
    fireEvent.blur(groupThreshold);
    expect(groupThreshold.type).toBe('text');
    expect(groupThreshold.value).toBe('0,75');

    const groupRow = within(groupTable).getByRole('row', { name: /Качество/ });
    const groupBoundariesCell = groupRow.querySelector(
      '[data-column-key="boundaries"]',
    ) as HTMLElement;
    expect(groupBoundariesCell.querySelectorAll('input')).toHaveLength(0);
    fireEvent.click(within(groupBoundariesCell).getByRole('button', {
      name: 'Настроить Границы группы «Качество»',
    }));
    const groupBoundariesEditor = await screen.findByRole('dialog', {
      name: 'Настройка Границы группы «Качество»',
    });
    expect(groupBoundariesEditor.querySelector(
      '[data-table-boundaries-editor-columns="2"]',
    )).not.toBeNull();
    expect(within(groupBoundariesEditor).queryByLabelText(
      /Красная граница/,
    )).toBeNull();

    const groupYellowBoundary = within(groupBoundariesEditor).getByRole('spinbutton', {
      name: 'Граница жёлтой зоны Границы группы «Качество»',
    }) as HTMLInputElement;
    groupYellowBoundary.focus();
    fireEvent.focus(groupYellowBoundary);
    expect(groupYellowBoundary.type).toBe('number');
    expect(groupYellowBoundary.value).toBe('0.50');
    expect(groupYellowBoundary.min).toBe('0');
    expect(groupYellowBoundary.max).toBe('0.8');
    expect(groupYellowBoundary.step).toBe('0.01');
    fireEvent.wheel(groupYellowBoundary, { deltaY: -1 });
    expect(groupYellowBoundary.value).toBe('0.51');
    fireEvent.change(groupYellowBoundary, { target: { value: '0.5' } });
    expect(groupYellowBoundary.value).toBe('0.5');

    const groupGreenBoundary = within(groupBoundariesEditor).getByRole('spinbutton', {
      name: 'Граница зелёной зоны Границы группы «Качество»',
    }) as HTMLInputElement;
    expect(groupGreenBoundary.type).toBe('number');
    expect(groupGreenBoundary.value).toBe('0.80');
    expect(groupGreenBoundary.min).toBe('0.5');
    expect(groupGreenBoundary.max).toBe('0.99');
    expect(groupGreenBoundary.step).toBe('0.01');
    fireEvent.change(groupYellowBoundary, { target: { value: '0.80' } });
    expect(groupYellowBoundary.value).toBe('0.50');
    fireEvent.blur(groupYellowBoundary);
    expect(groupYellowBoundary.type).toBe('number');
    expect(groupYellowBoundary.value).toBe('0.50');
    fireEvent.keyDown(document, { key: 'Escape' });
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Настройка Границы группы «Качество»',
    })).toBeNull());
  }, 30_000);

  it('saves the enabled state of a group check from the details drawer', async () => {
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: weightedConfiguredForm() },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const groupTable = await screen.findByRole('table', {
      name: 'Группы проверок',
    });
    const evaluatorTable = await screen.findByRole('table', {
      name: 'Проверки профиля',
    });
    fireEvent.click(within(groupTable).getByRole('button', { name: 'Качество' }));

    const groupDrawer = await screen.findByRole('dialog', {
      name: 'Группа Качество',
    });
    const titleCheck = within(groupDrawer).getByRole('switch', {
      name: 'Длина заголовка: Включена',
    }) as HTMLInputElement;
    expect(titleCheck.checked).toBe(true);
    fireEvent.click(titleCheck);
    expect(within(groupDrawer).getByRole('switch', {
      name: 'Длина заголовка: Выключена',
    })).toBeTruthy();
    expect((within(groupDrawer).getByRole('button', {
      name: 'Сохранить сведения',
    }) as HTMLButtonElement).disabled).toBe(false);

    fireEvent.click(within(groupDrawer).getByRole('button', {
      name: 'Сохранить сведения',
    }));
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Группа Качество',
    })).toBeNull());
    expect(within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Выключена',
    })).toBeTruthy();
  });

  it('opens the shared evaluator peek drawer from a profile evaluator name', async () => {
    useUserStore.getState().markAnonymous();
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const table = await screen.findByRole('table', { name: 'Проверки профиля' });
    const evaluatorTrigger = within(table).getByRole('button', {
      name: 'Длина заголовка',
    });
    expect(screen.queryByRole('dialog')).toBeNull();

    fireEvent.click(evaluatorTrigger);

    const drawer = await screen.findByRole('dialog', {
      name: 'Длина заголовка',
    });
    expect(window.location.pathname).toBe(
      `/ai-agent-testing/push-quality/profiles/${familyId}`,
    );
    expect(within(drawer).getByRole('region', {
      name: 'Редактор выбранной проверки',
    })).toBeTruthy();
    expect(within(drawer).getByText('Редактор TOV_TITLE_LENGTH')
      .closest('[data-editor-read-only]')?.getAttribute('data-editor-read-only'))
      .toBe('true');
    expect(within(drawer).getByRole('tab', { name: 'Инструкция' })).toBeTruthy();
    expect(within(drawer).getByRole('tab', { name: 'Комментарии' })).toBeTruthy();

    fireEvent.click(within(drawer).getByRole('button', { name: 'Закрыть панель' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  });

  it('explains the consequence before abandoning a draft', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    fireEvent.click(await screen.findByRole('button', {
      name: 'Дополнительные действия с черновиком',
    }));
    fireEvent.click(await screen.findByRole('menuitem', {
      name: 'Отказаться от черновика…',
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

  it('reuses the validate idempotency key after an uncertain response for the same ETag', async () => {
    let keySequence = 0;
    mocks.createIdempotencyKey.mockImplementation((operation: string) => (
      `test-${operation}-${++keySequence}`
    ));
    mocks.validateDraft
      .mockRejectedValueOnce(new Error('Ответ проверки потерян.'))
      .mockResolvedValueOnce({
        resource: { ...draft(2), validationState: 'VALID' },
        etag: '"push-profile-draft-v1-2"',
      });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    fireEvent.click(await screen.findByRole('button', {
      name: 'Дополнительные действия с черновиком',
    }));
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Проверить настройки' }));
    await screen.findByText('Ответ проверки потерян.');

    fireEvent.click(screen.getByRole('button', {
      name: 'Дополнительные действия с черновиком',
    }));
    fireEvent.click(await screen.findByRole('menuitem', { name: 'Проверить настройки' }));

    await waitFor(() => expect(mocks.validateDraft).toHaveBeenCalledTimes(2));
    expect(mocks.validateDraft.mock.calls).toEqual([
      [projectId, draftId, '"push-profile-draft-v1-1"', 'test-validate-1'],
      [projectId, draftId, '"push-profile-draft-v1-1"', 'test-validate-1'],
    ]);
    expect(mocks.createIdempotencyKey.mock.calls).toEqual([['validate']]);
  });

  it('reuses the abandon idempotency key after an uncertain response for the same ETag', async () => {
    let keySequence = 0;
    mocks.createIdempotencyKey.mockImplementation((operation: string) => (
      `test-${operation}-${++keySequence}`
    ));
    mocks.abandonDraft
      .mockRejectedValueOnce(new Error('Ответ отмены черновика потерян.'))
      .mockResolvedValueOnce(undefined);
    mocks.confirmAction.mockResolvedValue(true);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const openActions = async () => {
      fireEvent.click(screen.getByRole('button', {
        name: 'Дополнительные действия с черновиком',
      }));
      fireEvent.click(await screen.findByRole('menuitem', {
        name: 'Отказаться от черновика…',
      }));
    };
    await screen.findByRole('button', { name: 'Дополнительные действия с черновиком' });
    await openActions();
    await screen.findByText('Ответ отмены черновика потерян.');
    await openActions();

    await waitFor(() => expect(mocks.abandonDraft).toHaveBeenCalledTimes(2));
    expect(mocks.abandonDraft.mock.calls).toEqual([
      [projectId, draftId, '"push-profile-draft-v1-1"', 'test-abandon-1'],
      [projectId, draftId, '"push-profile-draft-v1-1"', 'test-abandon-1'],
    ]);
    expect(mocks.createIdempotencyKey.mock.calls).toEqual([['abandon']]);
    await waitFor(() => expect(window.location.pathname).toBe('/ai-agent-testing/push-quality/profiles'));
  });

  it('allows adding the first score group before the formula is configured', async () => {
    mocks.getDraft.mockResolvedValue({
      resource: {
        ...draft(),
        form: { ...form, evaluatorBindings: [] },
      },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const groupTable = await screen.findByRole('table', {
      name: 'Группы проверок',
    });
    const groupSection = groupTable.closest<HTMLElement>(
      '[data-profile-group-table="true"]',
    );
    expect(groupSection).not.toBeNull();
    const addGroupButton = within(groupSection!).getByRole('button', {
      name: 'Добавить группу',
    }) as HTMLButtonElement;
    expect(addGroupButton.disabled).toBe(false);
    expect(addGroupButton.getAttribute('data-table-toolbar-button')).toBe('true');
    expect(within(groupTable).getByText('Формула оценки ещё не содержит групп.')).toBeTruthy();

    fireEvent.click(addGroupButton);

    expect(await within(groupTable).findByRole('row', {
      name: 'Общее качество',
    })).toBeTruthy();
    expect(within(groupTable).getByRole('row', {
      name: 'Общее качество',
    })).toBeTruthy();
    fireEvent.click(within(groupSection!).getByRole('button', {
      name: 'Добавить группу',
    }));
    expect(await within(groupTable).findByRole('row', {
      name: 'Группа 2',
    })).toBeTruthy();
    expect((within(groupSection!).getByRole('button', {
      name: 'Добавить группу',
    }) as HTMLButtonElement).disabled).toBe(false);
  });

  it('keeps an active evaluator standalone when a new empty group exists', async () => {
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
          evaluatorVersionId: `41000000-0000-4000-8000-${String(index + 1).padStart(12, '0')}`,
        },
      })),
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const groupTable = await screen.findByRole('table', {
      name: 'Группы проверок',
    });
    const groupSection = groupTable.closest<HTMLElement>(
      '[data-profile-group-table="true"]',
    );
    expect(groupSection).not.toBeNull();
    fireEvent.click(within(groupSection!).getByRole('button', {
      name: 'Добавить группу',
    }));

    const evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });
    fireEvent.click(within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Выключена',
    }));

    expect(within(groupTable).getByRole('row', { name: /Общее качество/ })).toBeTruthy();
    expect(within(evaluatorTable).getByRole('button', {
      name: 'Способ учёта проверки «Длина заголовка»: не учитывается',
    })).toBeTruthy();
    expect(within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Включена',
    })).toBeTruthy();
  });

  it('keeps a newly created group when a new evaluator is added', async () => {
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
          evaluatorVersionId: `42000000-0000-4000-8000-${String(index + 1).padStart(12, '0')}`,
        },
      })),
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const groupTable = await screen.findByRole('table', {
      name: 'Группы проверок',
    });
    const groupSection = groupTable.closest<HTMLElement>(
      '[data-profile-group-table="true"]',
    );
    expect(groupSection).not.toBeNull();
    fireEvent.click(within(groupSection!).getByRole('button', {
      name: 'Добавить группу',
    }));

    const evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });
    fireEvent.click(within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Выключена',
    }));
    expect(within(groupTable).getByRole('row', { name: /Общее качество/ })).toBeTruthy();

    fireEvent.click(within(groupSection!).getByRole('button', {
      name: 'Добавить группу',
    }));
    expect(await within(groupTable).findByRole('row', {
      name: 'Группа 2',
    })).toBeTruthy();

    fireEvent.click(within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Вопросительный знак»: Выключена',
    }));
    expect(await within(groupTable).findByRole('row', {
      name: 'Группа 2',
    })).toBeTruthy();
    expect(within(groupTable).queryByRole('button', {
      name: 'Показать проверки группы «Группа 2»: 1 проверка',
    })).toBeNull();
    expect(screen.queryByRole('table', {
      name: 'Проверки группы Группа 2',
    })).toBeNull();
    expect(screen.queryByRole('table', {
      name: 'Самостоятельные проверки в формуле',
    })).toBeNull();
    expect(screen.queryByRole('textbox', {
      name: 'Название группы «Группа 2»',
    })).toBeNull();
    expect(screen.queryByRole('button', {
      name: 'Оставить TOV_QUESTION_MARK вне расчёта',
    })).toBeNull();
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const table = await screen.findByRole('table', { name: 'Проверки профиля' });
    expect(screen.queryByText('Выбрано 0 проверок')).toBeNull();

    fireEvent.click(within(table).getByRole('checkbox', { name: 'Выбрать все строки' }));

    await waitFor(() => expect(within(table).getAllByRole('checkbox').slice(1).every(checkbox => (
      (checkbox as HTMLInputElement).checked
    ))).toBe(true));
    expect(screen.getByRole('button', {
      name: /Управление выбором: Выбрано \d+ из \d+/,
    })).toBeTruthy();
    expect(within(table).getAllByRole('checkbox').slice(1).every(checkbox => (
      (checkbox as HTMLInputElement).checked
    ))).toBe(true);

    fireEvent.click(within(table).getByRole('checkbox', {
      name: 'Выбрать строку TOV_FRIENDLY_TONE',
    }));

    expect(screen.getByRole('button', {
      name: /Управление выбором: Выбрано \d+ из \d+/,
    })).toBeTruthy();
  });

  it('supports evaluator table filters, sorting and grouping', async () => {
    const configuredForm = weightedConfiguredForm();
    const aggregationByIndex = ['MAXIMUM', 'AVERAGE', 'MINIMUM'] as const;
    configuredForm.scoreFormula = {
      ...configuredForm.scoreFormula!,
      evaluatorWeights: configuredForm.scoreFormula!.evaluatorWeights.map((member, index) => ({
        ...member,
        aggregation: aggregationByIndex[index] ?? 'AVERAGE',
      })),
    };
    configuredForm.decisionPolicy = {
      ...configuredForm.decisionPolicy!,
      floorRules: configuredForm.decisionPolicy!.floorRules.map(rule => (
        rule.scope === 'EVALUATOR'
          ? { ...rule, hardGate: true }
          : rule
      )),
    };
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: configuredForm },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const table = await screen.findByRole('table', { name: 'Проверки профиля' });
    expect(screen.getByRole('group', {
      name: 'Сортировка таблицы: Название проверки, по возрастанию',
    })).toBeTruthy();
    const nameHeader = within(table).getByRole('columnheader', {
      name: 'Название проверки',
    });
    expect(nameHeader.getAttribute('aria-sort')).toBe('ascending');

    fireEvent.click(within(nameHeader).getByRole('button', {
      name: 'Название проверки',
    }));
    expect(nameHeader.getAttribute('aria-sort')).toBe('descending');

    fireEvent.click(screen.getByRole('button', { name: 'Фильтры проверок' }));
    const visibilityDialog = screen.getByRole('dialog', {
      name: 'Отображаемые фильтры',
    });
    expect(within(visibilityDialog).getAllByRole('switch').map(item => (
      item.getAttribute('aria-label')
    ))).toEqual(['Статус', 'Способ учёта', 'Агрегация', 'Блокирующая']);
    expect(within(visibilityDialog).queryByRole('switch', { name: 'Выбор' })).toBeNull();
    expect(within(visibilityDialog).queryByRole('switch', { name: 'Справочники' })).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Фильтры проверок' }));

    expect(screen.getByRole('group', {
      name: 'Фильтр по статусу: Все статусы',
    })).toBeTruthy();
    expect(screen.getByRole('group', {
      name: 'Фильтр по способу учёта: Все способы учёта',
    })).toBeTruthy();
    expect(screen.getByRole('group', {
      name: 'Фильтр по агрегации: Все агрегации',
    })).toBeTruthy();
    expect(screen.getByRole('group', {
      name: 'Фильтр по блокирующей: Все состояния блокировки',
    })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по статусу: Все статусы',
    }));
    fireEvent.click(screen.getByRole('radio', { name: 'Выключены' }));
    expect(within(table).queryByText('Длина заголовка')).toBeNull();
    expect(within(table).getByText('Дружелюбный тон')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', {
      name: 'Сбросить фильтр по статусу',
    }));

    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по агрегации: Все агрегации',
    }));
    fireEvent.click(screen.getByRole('radio', { name: 'Максимум' }));
    expect(within(table).getByText('Длина заголовка')).toBeTruthy();
    expect(within(table).queryByText('Вопросительный знак')).toBeNull();
    fireEvent.click(screen.getByRole('button', {
      name: 'Сбросить фильтр по агрегации',
    }));

    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по блокирующей: Все состояния блокировки',
    }));
    fireEvent.click(screen.getByRole('radio', { name: 'Блокирующие' }));
    expect(within(table).getByText('Промо-механика')).toBeTruthy();
    expect(within(table).queryByText('Длина заголовка')).toBeNull();
    fireEvent.click(screen.getByRole('button', {
      name: 'Сбросить фильтр по блокирующей',
    }));

    expect(within(table).getByText('Промо-механика')).toBeTruthy();
    expect(within(table).getByText('Длина заголовка')).toBeTruthy();

    fireEvent.click(screen.getByRole('button', {
      name: 'Группировка по группе: выключена',
    }));
    expect(screen.getByRole('button', {
      name: 'Группировка по группе: включена',
    })).toBeTruthy();
    expect(within(table).getByRole('rowheader', {
      name: /Группа · Промо/,
    })).toBeTruthy();
  });

  it('keeps evaluator bindings unchanged when table selection changes', async () => {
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const table = await screen.findByRole('table', { name: 'Проверки профиля' });
    fireEvent.click(within(table).getByRole('checkbox', {
      name: 'Выбрать строку TOV_QUESTION_MARK',
    }));
    expect((within(table).getByRole('checkbox', {
      name: 'Выбрать строку TOV_QUESTION_MARK',
    }) as HTMLInputElement).checked).toBe(true);

    await new Promise<void>(resolve => window.setTimeout(resolve, 700));
    expect(mocks.updateDraft).not.toHaveBeenCalled();
  });

  it('keeps a newly selected evaluator outside the formula until its accounting mode is chosen', async () => {
    const questionVersionId = '44000000-0000-4000-8000-000000000002';
    const scoreFormula: NonNullable<PushProfileForm['scoreFormula']> = {
      schemaVersion: 'push-profile-score-formula-v2',
      reducer: 'WEIGHTED_MEAN',
      groups: [{ groupId: 'QUALITY', label: 'Общее качество', weight: 100, order: 0 }],
      evaluatorWeights: [{
        evaluatorCode: 'TOV_TITLE_LENGTH',
        evaluatorVersionId: deterministicVersionId,
        groupId: 'QUALITY',
        weight: 100,
      }],
      missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
      minimumCoverage: 0.9,
      displayBands: [
        { bandCode: 'LOW', label: 'Низкое качество', lowerInclusive: 0, upperExclusive: 0.5, colorToken: 'danger' },
        { bandCode: 'MEDIUM', label: 'Требует внимания', lowerInclusive: 0.5, upperExclusive: 0.8, colorToken: 'warning' },
        { bandCode: 'HIGH', label: 'Высокое качество', lowerInclusive: 0.8, upperExclusive: 1, colorToken: 'success' },
      ],
      roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
    };
    const configuredForm: PushProfileForm = {
      ...form,
      scoreFormula,
      decisionPolicy: defaultPushScoreDecisionPolicy({
        scoreFormula,
        evaluatorBindings: form.evaluatorBindings,
      }),
    };
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: configuredForm },
      etag: '"push-profile-draft-v1-1"',
    });
    mocks.listEvaluators.mockResolvedValue({
      ...evaluatorCatalog,
      items: evaluatorCatalog.items.map((item, index) => ({
        ...item,
        versionRef: {
          ...item.versionRef,
          evaluatorVersionId: item.evaluatorCode === 'TOV_TITLE_LENGTH'
            ? deterministicVersionId
            : item.evaluatorCode === 'TOV_QUESTION_MARK'
              ? questionVersionId
              : `45000000-0000-4000-8000-${String(index + 1).padStart(12, '0')}`,
        },
      })),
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });
    fireEvent.click(within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Вопросительный знак»: Выключена',
    }));

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1));
    const saved = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(saved.scoreFormula?.groups).toHaveLength(1);
    expect(saved.scoreFormula?.groups[0]).toEqual(expect.objectContaining({
      groupId: 'QUALITY',
      weight: 100,
    }));
    expect(saved.scoreFormula?.evaluatorWeights.find(member => (
      member.evaluatorCode === 'TOV_QUESTION_MARK'
    ))).toBeUndefined();
    expect(saved.decisionPolicy?.floorRules.find(rule => (
      rule.scope === 'EVALUATOR' && rule.targets.includes('TOV_QUESTION_MARK')
    ))).toEqual(expect.objectContaining({
      allowAdvisory: true,
      hardGate: false,
    }));
  });

  it('validates calculation settings without rendering the removed formula section', async () => {
    const configuredForm = weightedConfiguredForm();
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: configuredForm },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const calculationSettingsHeading = await screen.findByRole('heading', {
      name: 'Параметры расчёта',
    });
    expect(calculationSettingsHeading).toBeTruthy();
    const scoreCalculationSettings = document.querySelector<HTMLElement>(
      '[data-score-calculation-settings="editable"]',
    );
    expect(scoreCalculationSettings).not.toBeNull();
    expect(scoreCalculationSettings?.querySelectorAll('details')).toHaveLength(0);
    expect(scoreCalculationSettings?.querySelectorAll('summary')).toHaveLength(0);
    for (const tableName of [
      'Диапазоны итоговой оценки',
      'Диапазоны решений по строкам',
      'Пакетная политика',
    ] as const) {
      const table = within(scoreCalculationSettings!).getByRole('table', { name: tableName });
      expect(table.tagName).toBe('TABLE');
      expect(table).toBeTruthy();
      expect(within(scoreCalculationSettings!).getAllByRole('heading', { name: tableName }))
        .toHaveLength(1);
    }
    const displayTable = within(scoreCalculationSettings!).getByRole('table', {
      name: 'Диапазоны итоговой оценки',
    });
    for (const bandCode of ['LOW', 'MEDIUM', 'HIGH'] as const) {
      expect(within(displayTable).getByRole('textbox', {
        name: `Название диапазона ${bandCode}`,
      })).toBeTruthy();
      expect(within(displayTable).getByRole('spinbutton', {
        name: `Верхняя граница диапазона ${bandCode}`,
      })).toBeTruthy();
    }
    const verdictTable = within(scoreCalculationSettings!).getByRole('table', {
      name: 'Диапазоны решений по строкам',
    });
    for (const verdict of ['REVIEW', 'WARN', 'PASS'] as const) {
      expect(within(verdictTable).getByRole('spinbutton', {
        name: `Верхняя граница решения ${verdict}`,
      })).toBeTruthy();
    }
    const batchTable = within(scoreCalculationSettings!).getByRole('table', {
      name: 'Пакетная политика',
    });
    expect(within(batchTable).getByRole('spinbutton', {
      name: 'Минимальная оценка пакета',
    })).toBeTruthy();
    for (const actionControl of [
      'Действие при частичном сбое пакета',
      'Действие при незавершённом аудите',
      'Действие при оценке пакета ниже минимума',
    ]) {
      expect((within(batchTable).getByRole('combobox', {
        name: actionControl,
      }) as HTMLSelectElement).value).toBe('REVIEW');
    }
    const terminalDisplayBoundary = within(displayTable).getByRole('spinbutton', {
      name: 'Верхняя граница диапазона HIGH',
    }) as HTMLInputElement;
    expect(terminalDisplayBoundary.value).toBe('1');
    expect(terminalDisplayBoundary.readOnly).toBe(true);
    const terminalVerdictBoundary = within(verdictTable).getByRole('spinbutton', {
      name: 'Верхняя граница решения PASS',
    }) as HTMLInputElement;
    expect(terminalVerdictBoundary.value).toBe('1');
    expect(terminalVerdictBoundary.readOnly).toBe(true);
    const systemRules = scoreCalculationSettings.querySelector<HTMLElement>(
      '[data-score-calculation-system-rules="true"]',
    );
    expect(systemRules).not.toBeNull();
    expect(systemRules?.textContent).toContain('могут только ужесточить итог.');
    const formulaSection = document.getElementById('profile-draft-section-formula');
    expect(formulaSection).toBeNull();
    const evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });
    expect(evaluatorTable).toBeTruthy();
    expect(screen.queryByRole('heading', { name: 'Политика решения' })).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Расчёт оценки', exact: true })).toBeNull();

    const lowDisplayBoundary = within(displayTable).getByRole('spinbutton', {
      name: 'Верхняя граница диапазона LOW',
    });
    fireEvent.change(lowDisplayBoundary, { target: { value: '0.55' } });
    await waitFor(() => expect((lowDisplayBoundary as HTMLInputElement).value).toBe('0.55'));

    fireEvent.change(screen.getByRole('spinbutton', {
      name: 'Минимальное покрытие расчёта оценки',
    }), { target: { value: '0' } });
    await screen.findAllByText(/Укажите минимальное покрытие от 0,01 до 1/);

    fireEvent.change(screen.getByRole('spinbutton', {
      name: 'Минимальное покрытие расчёта оценки',
    }), { target: { value: '0.9' } });
    await waitFor(() => expect(screen.queryAllByText(/Укажите минимальное покрытие от 0,01 до 1/))
      .toHaveLength(0));

    fireEvent.change(screen.getByRole('textbox', { name: 'Название диапазона LOW' }), {
      target: { value: '' },
    });
    await screen.findAllByText(/корректные код, название и color token/);

    fireEvent.change(screen.getByRole('textbox', { name: 'Название диапазона LOW' }), {
      target: { value: 'Низкое качество' },
    });

    const promoThreshold = within(evaluatorTable).getByRole('textbox', {
      name: 'Порог проверки «Промо-механика»',
    });
    fireEvent.change(promoThreshold, {
      target: { value: '1' },
    });
    await screen.findAllByText(/Нижний порог непрерывной проверки должен быть от 0 до значения меньше 1/);

    fireEvent.change(promoThreshold, {
      target: { value: '0.75' },
    });

    fireEvent.change(screen.getByRole('spinbutton', {
      name: 'Верхняя граница решения REVIEW',
    }), { target: { value: '0.650001' } });
    await screen.findAllByText(/не более 5 знаков после запятой/);

    fireEvent.change(screen.getByRole('spinbutton', {
      name: 'Верхняя граница решения REVIEW',
    }), { target: { value: '0.65' } });
  });

  it('shows formula validation warnings above the calculation settings and profile tables', async () => {
    const baseForm = weightedConfiguredForm();
    const invalidForm: PushProfileForm = {
      ...baseForm,
      scoreFormula: {
        ...baseForm.scoreFormula!,
        groups: baseForm.scoreFormula!.groups.map((group, index) => (
          index === 0 ? { ...group, weight: 60 } : { ...group, weight: 30 }
        )),
        evaluatorWeights: baseForm.scoreFormula!.evaluatorWeights.map(member => (
          member.groupId === 'PROMO' ? { ...member, weight: 80 } : member
        )),
      },
      decisionPolicy: {
        ...baseForm.decisionPolicy!,
        floorRules: baseForm.decisionPolicy!.floorRules.map(rule => (
          rule.scope === 'GROUP' ? { ...rule, targets: ['MISSING_GROUP'] } : rule
        )),
      },
    };
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: invalidForm },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    await screen.findByRole('heading', { name: 'Группы проверок' });
    const evaluatorSection = document.getElementById('profile-draft-section-evaluators');
    const formulaSection = document.getElementById('profile-draft-section-formula');
    const banner = evaluatorSection?.querySelector<HTMLElement>(
      '[data-formula-validation-banner="true"]',
    );

    expect(evaluatorSection).not.toBeNull();
    expect(formulaSection).toBeNull();
    expect(banner).not.toBeNull();
    expect(evaluatorSection?.firstElementChild).toBe(banner);
    expect(banner?.textContent).toContain('Исправьте расчёт оценки');
    expect(banner?.textContent).toContain(
      'Сумма весов групп и самостоятельных проверок должна быть равна 100%.',
    );
    expect(banner?.textContent).toContain(
      'Сумма весов проверок в группе «Промо» должна быть равна 100%.',
    );
    expect(banner?.textContent).toContain('Группа нижнего порога MISSING_GROUP отсутствует в формуле.');
    expect(evaluatorSection?.querySelector('[data-formula-validation-banner="true"]')).toBe(banner);
  });

  it('keeps selected scorers in the calculation and preserves their floor', async () => {
    const configuredForm = weightedConfiguredForm();
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: configuredForm },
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const groupTable = await screen.findByRole('table', {
      name: 'Группы проверок',
    });
    expect(screen.queryByRole('heading', {
      name: 'Пороговые условия проверок и групп',
    })).toBeNull();
    expect(within(screen.getByRole('table', {
      name: 'Проверки профиля',
    })).getByRole('textbox', {
      name: 'Порог проверки «Длина заголовка»',
    })).toBeTruthy();
    const promoRow = Array.from(document.querySelectorAll<HTMLElement>('[data-table-row="true"]'))
      .find(row => row.textContent?.includes('Промо-механика'));
    expect(promoRow).not.toBeUndefined();
    expect(promoRow?.textContent).not.toContain('Вне расчёта');
    expect(screen.queryByRole('button', {
      name: 'Оставить TOV_PROMO_MECHANIC_CLARITY вне расчёта',
    })).toBeNull();
    expect(within(groupTable).getByRole('row', { name: 'Промо' })).toBeTruthy();
    expect(within(groupTable).getByRole('button', {
      name: 'Показать проверки группы «Промо»: 1 (100%)',
    })).toBeTruthy();
    expect(screen.queryByRole('table', { name: 'Проверки группы Промо' })).toBeNull();
  });

  it('moves the weight rebalance proposal into the summary rail and applies it', async () => {
    const baseForm = weightedConfiguredForm();
    const configuredForm: PushProfileForm = {
      ...baseForm,
      scoreFormula: {
        ...baseForm.scoreFormula!,
        groups: baseForm.scoreFormula!.groups.map((group, index) => (
          index === 1 ? { ...group, weight: 20 } : group
        )),
      },
    };
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: configuredForm },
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const groupTableSection = await screen.findByRole('table', {
      name: 'Группы проверок',
    });
    const groupSection = groupTableSection.closest<HTMLElement>('[data-profile-group-table="true"]');
    const notice = groupSection?.querySelector<HTMLElement>(
      '[data-weight-rebalance-notice="true"]',
    );
    expect(groupSection).not.toBeNull();
    expect(notice).toBeNull();
    const summaryNotice = document.querySelector<HTMLElement>(
      '[data-weight-rebalance-notice="true"]',
    );
    expect(summaryNotice).not.toBeNull();
    expect(summaryNotice?.closest('[data-push-quality-scroll-region="summary"]'))
      .not.toBeNull();
    expect(summaryNotice?.closest('[data-push-quality-scroll-region="main"]'))
      .toBeNull();
    expect(summaryNotice?.textContent).toContain('Группа Качество');
    expect(summaryNotice?.textContent).not.toContain('GROUP_');
    expect(groupSection?.querySelector('[data-weight-summary="true"]')).toBeNull();
    expect(document.getElementById('profile-draft-section-formula')).toBeNull();

    fireEvent.click(within(summaryNotice!).getByRole('button', {
      name: 'Применить все',
    }));
    await waitFor(() => expect(document.querySelector('[data-weight-rebalance-notice="true"]'))
      .toBeNull());

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1));
    const saved = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(saved.scoreFormula?.groups.map(group => group.weight)).toEqual([78, 22]);
    expect(saved.scoreFormula?.evaluatorWeights.map(member => member.weight))
      .toEqual([60, 40, 100]);
  });

  it('shows a recoverable error when a group exceeds the positive integer weight budget', async () => {
    const crowdedBindings = Array.from({ length: 101 }, (_, index) => ({
      evaluatorCode: `CHECK_${String(index).padStart(3, '0')}`,
      evaluatorVersionId: `46000000-0000-4000-8000-${String(index + 1).padStart(12, '0')}`,
    }));
    const scoreFormula: NonNullable<PushProfileForm['scoreFormula']> = {
      schemaVersion: 'push-profile-score-formula-v2',
      reducer: 'WEIGHTED_MEAN',
      groups: [{ groupId: 'QUALITY', label: 'Качество', weight: 100, order: 0 }],
      evaluatorWeights: crowdedBindings.map((binding, index) => ({
        ...binding,
        groupId: 'QUALITY',
        weight: index < 100 ? 1 : 0,
      })),
      missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
      minimumCoverage: 0.9,
      displayBands: [{
        bandCode: 'ALL',
        label: 'Весь диапазон',
        lowerInclusive: 0,
        upperExclusive: 1,
        colorToken: 'success',
      }],
      roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
    };
    const crowdedForm: PushProfileForm = {
      ...form,
      evaluatorBindings: crowdedBindings,
      scoreFormula,
      decisionPolicy: defaultPushScoreDecisionPolicy({
        scoreFormula,
        evaluatorBindings: crowdedBindings,
      }),
    };
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: crowdedForm },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    const capacityTitle = await screen.findByText('Невозможно распределить положительные веса');
    const capacityBanner = capacityTitle.closest<HTMLElement>('[data-push-feedback-banner="true"]');
    expect(capacityBanner).not.toBeNull();
    expect(within(capacityBanner!).getByText(/В группе «Качество» 101 проверок/)).toBeTruthy();
    expect(within(capacityBanner!).getByText(
      /распределите проверки между группами/i,
    ))
      .toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Применить все' }))
      .toBeNull();
    expect(screen.queryByRole('button', {
      name: 'Распределить веса поровну',
    })).toBeNull();
    expect(mocks.previewDecisionScenario).not.toHaveBeenCalled();
  });

  it('shows the draft profile name as the current breadcrumb', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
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

  it('keeps draft actions in the navigation without a publication section', async () => {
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
        `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const draftActions = await screen.findByRole('group', { name: 'Действия с черновиком' });
    expect(within(draftActions).getByRole('button', { name: 'Опубликовать' })).toBeTruthy();
    fireEvent.click(within(draftActions).getByRole('button', {
      name: 'Дополнительные действия с черновиком',
    }));
    expect(await screen.findByRole('menuitem', { name: 'Проверить настройки' })).toBeTruthy();
    expect(within(draftActions).getByRole('status').textContent).toContain('Требуются исправления');
    expect(screen.queryByRole('heading', { name: 'Проверка и публикация' })).toBeNull();
    expect(screen.queryByRole('region', { name: 'Проверка и публикация' })).toBeNull();
    const nameInput = screen.getByRole('textbox', { name: 'Название профиля' });
    const nameErrorId = nameInput.getAttribute('aria-errormessage');
    const nameError = nameErrorId ? document.getElementById(nameErrorId) : null;
    expect(nameInput.getAttribute('aria-invalid')).toBe('true');
    expect(nameError?.textContent).toBe('Укажите название профиля.');
    expect(nameError?.getAttribute('role')).toBe('alert');
  });

  it('shows a typed exact-base comparison before publishing a successor draft', async () => {
    const base = versionDetail();
    const sourcedDraft: PushProfileDraft = {
      ...draft(2),
      baseProfileId: base.version.profileId,
      baseProfileVersion: base.version.version,
      form: {
        ...form,
        name: 'Изменённый профиль',
        evaluatorBindings: [{
          ...form.evaluatorBindings[0],
          evaluatorVersionId: '40000000-0000-4000-8000-000000000002',
        }],
      },
    };
    mocks.getDraft.mockResolvedValue({
      resource: sourcedDraft,
      etag: '"push-profile-draft-v1-2"',
    });
    mocks.getVersion.mockResolvedValue(base);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const actions = await screen.findByRole('group', { name: 'Действия с черновиком' });
    fireEvent.click(within(actions).getByRole('button', { name: 'Опубликовать' }));

    const dialog = await screen.findByRole('dialog', { name: 'Изменения перед публикацией' });
    expect(within(dialog).getByText('Исходная версия 1 → Черновик, редакция 2')).toBeTruthy();
    expect(await within(dialog).findByText('Название')).toBeTruthy();
    expect((await within(dialog).findAllByText('Изменено')).length).toBeGreaterThan(0);
    expect(await within(dialog).findByText('Проверка Длина заголовка')).toBeTruthy();
    expect(within(dialog).queryByText('Проверка TOV_TITLE_LENGTH')).toBeNull();
    expect(within(dialog).getByText('Технические сведения')).toBeTruthy();
    expect(mocks.updateDraft).not.toHaveBeenCalled();
    expect(mocks.validateDraft).not.toHaveBeenCalled();
    expect(mocks.publishDraft).not.toHaveBeenCalled();

    fireEvent.click(within(dialog).getByRole('button', { name: 'Отмена' }));
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Изменения перед публикацией',
    })).toBeNull());
    expect(mocks.publishDraft).not.toHaveBeenCalled();
  });

  it('publishes only the ETag shown in the comparison and stays in the shared workspace', async () => {
    const base = versionDetail();
    const sourcedDraft: PushProfileDraft = {
      ...draft(2),
      baseProfileId: base.version.profileId,
      baseProfileVersion: base.version.version,
    };
    mocks.getDraft.mockResolvedValue({
      resource: sourcedDraft,
      etag: '"push-profile-draft-v1-2"',
    });
    mocks.getVersion.mockResolvedValue(base);
    mocks.validateDraft.mockResolvedValue({
      resource: {
        ...sourcedDraft,
        revision: 3,
        validationState: 'VALID',
        configFingerprint: 'a'.repeat(64),
      },
      etag: '"push-profile-draft-v1-3"',
    });
    mocks.publishDraft.mockResolvedValue({
      ...base.version,
      profileId: '50000000-0000-0000-0000-000000000002',
      version: 2,
      defaultProfile: false,
    });
    mocks.confirmAction.mockResolvedValue(true);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const actions = await screen.findByRole('group', { name: 'Действия с черновиком' });
    fireEvent.click(within(actions).getByRole('button', { name: 'Опубликовать' }));
    const dialog = await screen.findByRole('dialog', { name: 'Изменения перед публикацией' });
    const publishConfirmation = within(dialog).getByRole('button', { name: 'Подтвердить публикацию' }) as HTMLButtonElement;
    await waitFor(() => expect(publishConfirmation.disabled).toBe(false));
    fireEvent.click(publishConfirmation);

    await waitFor(() => expect(mocks.validateDraft).toHaveBeenCalledWith(
      projectId,
      draftId,
      '"push-profile-draft-v1-2"',
      'test-validate-before-publish',
    ));
    await waitFor(() => expect(mocks.publishDraft).toHaveBeenCalledWith(
      projectId,
      draftId,
      '"push-profile-draft-v1-3"',
      'test-publish',
    ));
    await waitFor(() => expect(`${window.location.pathname}${window.location.search}`).toBe(
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&version=2`,
    ));
  });

  it('reuses the same idempotency key after dismissing and reopening an uncertain publication', async () => {
    const base = versionDetail();
    let keySequence = 0;
    mocks.createIdempotencyKey.mockImplementation((operation: string) => (
      `test-${operation}-${++keySequence}`
    ));
    const sourcedDraft: PushProfileDraft = {
      ...draft(2),
      baseProfileId: base.version.profileId,
      baseProfileVersion: base.version.version,
    };
    const publishedVersion: PushProfileVersion = {
      ...base.version,
      profileId: '50000000-0000-0000-0000-000000000002',
      version: 2,
      defaultProfile: false,
    };
    mocks.getDraft.mockResolvedValue({
      resource: sourcedDraft,
      etag: '"push-profile-draft-v1-2"',
    });
    mocks.getVersion.mockResolvedValue(base);
    mocks.validateDraft.mockResolvedValue({
      resource: {
        ...sourcedDraft,
        revision: 3,
        validationState: 'VALID',
        configFingerprint: 'a'.repeat(64),
      },
      etag: '"push-profile-draft-v1-3"',
    });
    mocks.publishDraft
      .mockRejectedValueOnce(new Error('Потерян ответ после отправки команды публикации.'))
      .mockResolvedValueOnce(publishedVersion);
    mocks.confirmAction.mockResolvedValue(true);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const actions = await screen.findByRole('group', { name: 'Действия с черновиком' });
    fireEvent.click(within(actions).getByRole('button', { name: 'Опубликовать' }));
    const dialog = await screen.findByRole('dialog', { name: 'Изменения перед публикацией' });
    const publishConfirmation = within(dialog).getByRole('button', {
      name: 'Подтвердить публикацию',
    }) as HTMLButtonElement;
    await waitFor(() => expect(publishConfirmation.disabled).toBe(false));
    fireEvent.click(publishConfirmation);

    await screen.findByText('Потерян ответ после отправки команды публикации.');
    fireEvent.click(within(dialog).getByRole('button', { name: 'Отмена' }));
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Изменения перед публикацией',
    })).toBeNull());

    fireEvent.click(within(actions).getByRole('button', { name: 'Опубликовать' }));
    const reopenedDialog = await screen.findByRole('dialog', { name: 'Изменения перед публикацией' });
    const reopenedPublishConfirmation = within(reopenedDialog).getByRole('button', {
      name: 'Подтвердить публикацию',
    }) as HTMLButtonElement;
    await waitFor(() => expect(reopenedPublishConfirmation.disabled).toBe(false));
    fireEvent.click(reopenedPublishConfirmation);

    await waitFor(() => expect(mocks.publishDraft).toHaveBeenCalledTimes(2));
    expect(mocks.validateDraft).toHaveBeenCalledTimes(1);
    expect(mocks.validateDraft).toHaveBeenCalledWith(
      projectId,
      draftId,
      '"push-profile-draft-v1-2"',
      'test-validate-before-publish-1',
    );
    expect(mocks.publishDraft.mock.calls).toEqual([
      [projectId, draftId, '"push-profile-draft-v1-3"', 'test-publish-2'],
      [projectId, draftId, '"push-profile-draft-v1-3"', 'test-publish-2'],
    ]);
    expect(mocks.createIdempotencyKey.mock.calls).toEqual([
      ['validate-before-publish'],
      ['publish'],
    ]);
    await waitFor(() => expect(`${window.location.pathname}${window.location.search}`).toBe(
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&version=2`,
    ));
  });

  it('refreshes the shared versions history before navigating after publication', async () => {
    const first = versionDetail();
    const second: PushProfileVersionDetail = {
      ...versionDetail(),
      version: {
        ...first.version,
        profileId: '50000000-0000-0000-0000-000000000002',
        version: 2,
        name: 'Опубликованный Tone of Voice v2',
        defaultProfile: false,
        publishedBy: 'reviewer',
        publishedAt: '2026-08-05T00:00:00Z',
      },
      form: { ...first.form, name: 'Опубликованный Tone of Voice v2' },
      formFingerprint: 'b'.repeat(64),
    };
    let publishedVersions = [first.version];
    mocks.listVersions.mockImplementation(() => Promise.resolve(publishedVersions));
    mocks.getDraft.mockResolvedValue({
      resource: {
        ...draft(2),
        baseProfileId: first.version.profileId,
        baseProfileVersion: first.version.version,
      },
      etag: '"push-profile-draft-v1-2"',
    });
    mocks.getVersion.mockImplementation((
      _project: string,
      _family: string,
      selectedVersion: number,
    ) => Promise.resolve(selectedVersion === 1 ? first : second));
    mocks.validateDraft.mockResolvedValue({
      resource: {
        ...draft(3),
        baseProfileId: first.version.profileId,
        baseProfileVersion: first.version.version,
        validationState: 'VALID',
        configFingerprint: 'a'.repeat(64),
      },
      etag: '"push-profile-draft-v1-3"',
    });
    mocks.publishDraft.mockImplementation(async () => {
      publishedVersions = [second.version, first.version];
      return second.version;
    });
    mocks.confirmAction.mockResolvedValue(true);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const actions = await screen.findByRole('group', { name: 'Действия с черновиком' });
    await waitFor(() => expect(mocks.listVersions).toHaveBeenCalled());
    fireEvent.click(within(actions).getByRole('button', { name: 'Опубликовать' }));
    const dialog = await screen.findByRole('dialog', { name: 'Изменения перед публикацией' });
    const publishConfirmation = within(dialog).getByRole('button', {
      name: 'Подтвердить публикацию',
    }) as HTMLButtonElement;
    await waitFor(() => expect(publishConfirmation.disabled).toBe(false));
    fireEvent.click(publishConfirmation);
    await waitFor(() => expect(mocks.publishDraft).toHaveBeenCalled());

    await waitFor(() => expect(`${window.location.pathname}${window.location.search}`).toBe(
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&version=2`,
    ));
    const rail = await screen.findByRole('complementary', { name: 'Правая область профиля' });
    fireEvent.click(within(rail).getByRole('tab', { name: 'Версии' }));

    const selectedVersionLink = await within(rail).findByRole('link', {
      name: /Версия 2/,
    });
    expect(selectedVersionLink.getAttribute('aria-current')).toBe('page');
    expect(within(rail).getByRole('link', { name: /Версия 1/ })).toBeTruthy();
    expect(mocks.listVersions.mock.calls.length).toBeGreaterThanOrEqual(2);
  });

  it('refuses a confirmation after the reviewed draft is changed', async () => {
    const base = versionDetail();
    const sourcedDraft: PushProfileDraft = {
      ...draft(2),
      baseProfileId: base.version.profileId,
      baseProfileVersion: base.version.version,
    };
    mocks.getDraft.mockResolvedValue({
      resource: sourcedDraft,
      etag: '"push-profile-draft-v1-2"',
    });
    mocks.getVersion.mockResolvedValue(base);
    mocks.confirmAction.mockResolvedValue(true);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const actions = await screen.findByRole('group', { name: 'Действия с черновиком' });
    fireEvent.click(within(actions).getByRole('button', { name: 'Опубликовать' }));
    const dialog = await screen.findByRole('dialog', { name: 'Изменения перед публикацией' });
    const publishConfirmation = within(dialog).getByRole('button', { name: 'Подтвердить публикацию' }) as HTMLButtonElement;
    await waitFor(() => expect(publishConfirmation.disabled).toBe(false));
    fireEvent.change(screen.getByRole('textbox', { name: 'Название профиля' }), {
      target: { value: 'Изменено после сравнения' },
    });
    fireEvent.click(publishConfirmation);

    expect(await screen.findByText(
      'Черновик изменился после просмотра. Откройте сравнение заново перед публикацией.',
    )).toBeTruthy();
    expect(mocks.validateDraft).not.toHaveBeenCalled();
    expect(mocks.publishDraft).not.toHaveBeenCalled();
  });

  it('preserves a local edit made while validation is pending and never publishes the reviewed revision', async () => {
    const base = versionDetail();
    const sourcedDraft: PushProfileDraft = {
      ...draft(2),
      baseProfileId: base.version.profileId,
      baseProfileVersion: base.version.version,
    };
    let finishValidation: ((value: PushProfileEnvelope<PushProfileDraft>) => void) | undefined;
    mocks.getDraft.mockResolvedValue({
      resource: sourcedDraft,
      etag: '"push-profile-draft-v1-2"',
    });
    mocks.getVersion.mockResolvedValue(base);
    mocks.validateDraft.mockImplementation(() => new Promise(resolve => {
      finishValidation = resolve;
    }));
    mocks.confirmAction.mockResolvedValue(true);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const actions = await screen.findByRole('group', { name: 'Действия с черновиком' });
    fireEvent.click(within(actions).getByRole('button', { name: 'Опубликовать' }));
    const dialog = await screen.findByRole('dialog', { name: 'Изменения перед публикацией' });
    const publishConfirmation = within(dialog).getByRole('button', {
      name: 'Подтвердить публикацию',
    }) as HTMLButtonElement;
    await waitFor(() => expect(publishConfirmation.disabled).toBe(false));
    fireEvent.click(publishConfirmation);
    await waitFor(() => expect(mocks.validateDraft).toHaveBeenCalledTimes(1));

    const nameInput = screen.getByRole('textbox', { name: 'Название профиля' });
    fireEvent.change(nameInput, { target: { value: 'Изменено во время проверки' } });
    finishValidation?.({
      resource: {
        ...sourcedDraft,
        revision: 3,
        validationState: 'VALID',
        configFingerprint: 'a'.repeat(64),
      },
      etag: '"push-profile-draft-v1-3"',
    });

    expect(await screen.findByText(
      'Черновик изменился во время проверки. Публикация остановлена; откройте сравнение заново после сохранения.',
    )).toBeTruthy();
    expect((nameInput as HTMLInputElement).value).toBe('Изменено во время проверки');
    expect(mocks.publishDraft).not.toHaveBeenCalled();
  });

  it('automatically saves a changed draft when the server reorders form fields', async () => {
    mocks.updateDraft.mockImplementation((
      _project: string,
      _draft: string,
      _etag: string,
      submittedForm: PushProfileForm,
    ) => Promise.resolve({
      resource: { ...draft(2), form: Object.fromEntries(
        Object.entries(submittedForm).reverse(),
      ) as PushProfileForm },
      etag: '"push-profile-draft-v1-2"',
    }));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const nameInput = await screen.findByRole('textbox', { name: 'Название профиля' });
    fireEvent.change(nameInput, { target: { value: 'Автосохранённый профиль' } });

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1), {
      timeout: 2_000,
    });
    expect(mocks.updateDraft.mock.calls[0][3]).toEqual(expect.objectContaining({
      name: 'Автосохранённый профиль',
    }));
    expect(screen.getAllByText('Изменения сохранены')).not.toHaveLength(0);
  });

  it.each([409, 412])('keeps a draft conflict visible for HTTP %i until the server version is loaded', async status => {
    mocks.updateDraft.mockRejectedValue(new ApiError(
      status,
      { detail: 'Черновик уже изменён в другой сессии.' },
    ));
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const nameInput = await screen.findByRole('textbox', { name: 'Название профиля' }) as HTMLInputElement;
    fireEvent.change(nameInput, { target: { value: 'Локальная правка при конфликте' } });

    const reloadButton = await screen.findByRole('button', { name: 'Загрузить версию с сервера' }, {
      timeout: 2_000,
    });
    expect(screen.getByText('Черновик уже изменён')).toBeTruthy();
    expect(nameInput.value).toBe('Локальная правка при конфликте');

    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(2), form: { ...form, name: 'Версия с сервера' } },
      etag: '"push-profile-draft-v1-2"',
    });
    fireEvent.click(reloadButton);

    await waitFor(() => expect(nameInput.value).toBe('Версия с сервера'));
    expect(mocks.updateDraft).toHaveBeenCalledTimes(1);
  });

  it('serializes autosaves in edit order and uses the acknowledged ETag for the queued save', async () => {
    let finishFirstSave: ((value: PushProfileEnvelope<PushProfileDraft>) => void) | undefined;
    mocks.updateDraft.mockImplementation((
      _project: string,
      _draft: string,
      _etag: string,
      submittedForm: PushProfileForm,
    ) => {
      if (mocks.updateDraft.mock.calls.length === 1) {
        return new Promise(resolve => {
          finishFirstSave = resolve;
        });
      }
      return Promise.resolve({
        resource: { ...draft(3), form: submittedForm },
        etag: '"push-profile-draft-v1-3"',
      });
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const nameInput = await screen.findByRole('textbox', { name: 'Название профиля' });
    const descriptionInput = screen.getByRole('textbox', { name: 'Описание' });
    fireEvent.change(nameInput, { target: { value: 'Первая редакция' } });
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1), { timeout: 2_000 });
    const firstSubmittedForm = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;

    fireEvent.change(descriptionInput, { target: { value: 'Следующая редакция' } });
    await act(async () => {
      await new Promise(resolve => window.setTimeout(resolve, 700));
    });
    expect(mocks.updateDraft).toHaveBeenCalledTimes(1);

    finishFirstSave?.({
      resource: { ...draft(2), form: firstSubmittedForm },
      etag: '"push-profile-draft-v1-2"',
    });
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(2), { timeout: 2_000 });

    expect(mocks.updateDraft.mock.calls.map(call => call[2])).toEqual([
      '"push-profile-draft-v1-1"',
      '"push-profile-draft-v1-2"',
    ]);
    expect(mocks.updateDraft.mock.calls[0][3]).toEqual(expect.objectContaining({
      name: 'Первая редакция',
    }));
    expect(mocks.updateDraft.mock.calls[1][3]).toEqual(expect.objectContaining({
      name: 'Первая редакция',
      description: 'Следующая редакция',
    }));
  });

  it('publishes a new profile with one enabled check in one click after canonical server save', async () => {
    let savedForm: PushProfileForm = { ...form, evaluatorBindings: [] };
    mocks.listEvaluators.mockResolvedValue({
      ...evaluatorCatalog,
      items: evaluatorCatalog.items.map((evaluator, index) => ({
        ...evaluator,
        versionRef: {
          ...evaluator.versionRef,
          evaluatorVersionId: index === 0
            ? deterministicVersionId
            : `41000000-0000-4000-8000-${String(index + 1).padStart(12, '0')}`,
        },
      })),
    });
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: savedForm }, etag: '"push-profile-draft-v1-1"',
    });
    mocks.updateDraft.mockImplementation((
      _project: string, _draft: string, _etag: string, submitted: PushProfileForm,
    ) => {
      savedForm = { ...submitted, evaluatorBindings: submitted.evaluatorBindings.map(binding => ({
        evaluatorCode: binding.evaluatorCode,
        evaluatorVersionId: binding.evaluatorVersionId,
        referenceBindings: binding.referenceBindings ?? {},
        referenceEntryBindings: binding.referenceEntryBindings ?? {},
        enabled: binding.enabled,
      })) };
      return Promise.resolve({
        resource: { ...draft(2), form: savedForm }, etag: '"push-profile-draft-v1-2"',
      });
    });
    mocks.validateDraft.mockImplementation(() => Promise.resolve({
      resource: { ...draft(3), form: savedForm, validationState: 'VALID' },
      etag: '"push-profile-draft-v1-3"',
    }));
    mocks.publishDraft.mockResolvedValue(versionDetail().version);
    mocks.getVersion.mockResolvedValue(versionDetail());
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`);
    renderPushQualityTest(<PushProfileBuilderPage />);
    fireEvent.click(await screen.findByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Выключена',
    }));
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1), {
      timeout: 2_000,
    });
    const publishButton = screen.getByRole('button', {
      name: 'Опубликовать',
      exact: true,
    }) as HTMLButtonElement;
    await waitFor(() => expect(publishButton.disabled).toBe(false));
    fireEvent.click(publishButton);
    await waitFor(() => expect(mocks.publishDraft).toHaveBeenCalledWith(
      projectId, draftId, '"push-profile-draft-v1-3"', 'test-publish',
    ));
    expect(savedForm.evaluatorBindings).toHaveLength(1);
    expect(savedForm.evaluatorBindings[0].enabled).toBe(true);
    expect(mocks.updateDraft).toHaveBeenCalledTimes(1);
    expect(mocks.confirmAction).not.toHaveBeenCalled();
    expect(screen.queryByRole('dialog')).toBeNull();
    await waitFor(() => expect(window.location.search).toContain('version=1'));
  });

  it('preserves newer local edits when a pending autosave returns an older canonical form', async () => {
    let finishFirstSave: ((value: { resource: PushProfileDraft; etag: string }) => void) | undefined;
    let saveCount = 0;
    mocks.updateDraft.mockImplementation((
      _project: string,
      _draft: string,
      _etag: string,
      submittedForm: PushProfileForm,
    ) => {
      saveCount += 1;
      if (saveCount === 1) {
        return new Promise(resolve => {
          finishFirstSave = resolve;
        });
      }
      return Promise.resolve({
        resource: { ...draft(3), form: submittedForm },
        etag: '"push-profile-draft-v1-3"',
      });
    });
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const nameInput = await screen.findByRole('textbox', { name: 'Название профиля' }) as HTMLInputElement;
    const descriptionInput = screen.getByRole('textbox', { name: 'Описание' }) as HTMLInputElement;
    fireEvent.change(nameInput, { target: { value: 'Первое локальное имя' } });
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1), {
      timeout: 2_000,
    });

    fireEvent.change(descriptionInput, { target: { value: 'Более новое локальное описание' } });
    const firstSubmittedForm = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    finishFirstSave?.({
      resource: {
        ...draft(2),
        form: {
          ...firstSubmittedForm,
          name: 'Имя после серверной нормализации',
          description: 'Описание после серверной нормализации',
        },
      },
      etag: '"push-profile-draft-v1-2"',
    });

    expect(nameInput.value).toBe('Первое локальное имя');
    expect(descriptionInput.value).toBe('Более новое локальное описание');
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(2), {
      timeout: 3_000,
    });
    expect(mocks.updateDraft.mock.calls[1][3]).toEqual(expect.objectContaining({
      name: 'Первое локальное имя',
      description: 'Более новое локальное описание',
    }));
  });

  it('does not publish a new profile when direct publication validation fails', async () => {
    let savedForm: PushProfileForm = { ...form, evaluatorBindings: [] };
    mocks.listEvaluators.mockResolvedValue({
      ...evaluatorCatalog,
      items: evaluatorCatalog.items.map((evaluator, index) => ({
        ...evaluator,
        versionRef: {
          ...evaluator.versionRef,
          evaluatorVersionId: index === 0
            ? deterministicVersionId
            : `42000000-0000-4000-8000-${String(index + 1).padStart(12, '0')}`,
        },
      })),
    });
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: savedForm },
      etag: '"push-profile-draft-v1-1"',
    });
    mocks.updateDraft.mockImplementation((
      _project: string,
      _draft: string,
      _etag: string,
      submitted: PushProfileForm,
    ) => {
      savedForm = { ...submitted, evaluatorBindings: submitted.evaluatorBindings.map(binding => ({
        evaluatorCode: binding.evaluatorCode,
        evaluatorVersionId: binding.evaluatorVersionId,
        referenceBindings: binding.referenceBindings ?? {},
        referenceEntryBindings: binding.referenceEntryBindings ?? {},
        enabled: binding.enabled,
      })) };
      return Promise.resolve({
        resource: { ...draft(2), form: savedForm },
        etag: '"push-profile-draft-v1-2"',
      });
    });
    mocks.validateDraft.mockResolvedValue({
      resource: {
        ...draft(3),
        form: savedForm,
        validationState: 'INVALID',
        validationIssues: [{
          fieldPath: 'evaluatorBindings',
          message: 'Профиль должен содержать хотя бы одну включённую проверку.',
          correction: 'Включите проверку.',
        }],
      },
      etag: '"push-profile-draft-v1-3"',
    });
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`);
    renderPushQualityTest(<PushProfileBuilderPage />);
    fireEvent.click(await screen.findByRole('button', {
      name: 'Статус — проверка «Длина заголовка»: Выключена',
    }));
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1), {
      timeout: 2_000,
    });
    const publishButton = screen.getByRole('button', {
      name: 'Опубликовать',
      exact: true,
    }) as HTMLButtonElement;
    await waitFor(() => expect(publishButton.disabled).toBe(false));

    fireEvent.click(publishButton);

    await waitFor(() => expect(mocks.validateDraft).toHaveBeenCalledWith(
      projectId,
      draftId,
      '"push-profile-draft-v1-2"',
      'test-validate-before-publish',
    ));
    expect(await screen.findByText(
      'Профиль не опубликован: проверка нашла ошибки. Исправьте отмеченные настройки.',
    )).toBeTruthy();
    expect(mocks.publishDraft).not.toHaveBeenCalled();
    expect(mocks.confirmAction).not.toHaveBeenCalled();
    expect(screen.queryByRole('dialog')).toBeNull();
  });

  it('autosaves zone actions and restores them when reopening the draft', async () => {
    let savedForm = weightedConfiguredForm();
    mocks.getDraft.mockImplementation(() => Promise.resolve({
      resource: { ...draft(), form: savedForm },
      etag: '"push-profile-draft-v1-1"',
    }));
    mocks.updateDraft.mockImplementation((
      _project: string, _draft: string, _etag: string, submittedForm: PushProfileForm,
    ) => {
      savedForm = submittedForm;
      return Promise.resolve({
        resource: { ...draft(2), form: submittedForm },
        etag: '"push-profile-draft-v1-2"',
      });
    });
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`);
    renderPushQualityTest(<PushProfileBuilderPage />);

    fireEvent.change(await screen.findByRole('combobox', { name: 'Итоговая оценка — красная зона' }), {
      target: { value: 'BLOCK' },
    });
    await waitFor(() => expect(savedForm.decisionPolicy?.zoneRules).toEqual([
      { scope: 'ROW', zone: 'LOW', action: 'BLOCK' },
    ]), { timeout: 2_000 });
    expect(mocks.previewDecisionScenario).not.toHaveBeenCalled();
    expect(screen.queryByText('Объяснимый предварительный расчёт · локальная иллюстрация')).toBeNull();

    cleanup();
    renderPushQualityTest(<PushProfileBuilderPage />);
    const restored = await screen.findByRole('combobox', { name: 'Итоговая оценка — красная зона' });
    expect((restored as HTMLSelectElement).value).toBe('BLOCK');
    fireEvent.change(restored, { target: { value: 'NONE' } });
    await waitFor(() => expect(savedForm.decisionPolicy?.zoneRules).toBeUndefined(), { timeout: 2_000 });
  });

  it('automatically saves a newly added group without pressing the save button', async () => {
    const configuredForm = weightedConfiguredForm();
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: configuredForm },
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const groupTable = await screen.findByRole('table', { name: 'Группы проверок' });
    fireEvent.click(within(groupTable.closest<HTMLElement>('[data-profile-group-table="true"]')!)
      .getByRole('button', { name: 'Добавить группу' }));

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1), {
      timeout: 2_000,
    });
    const savedForm = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(savedForm.scoreFormula?.groups).toHaveLength(3);
    expect(screen.getAllByText('Изменения сохранены')).not.toHaveLength(0);
  });

  it('automatically saves moving a check between groups without pressing the save button', async () => {
    const configuredForm = weightedConfiguredForm();
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: configuredForm },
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });
    const accountingMode = within(evaluatorTable).getByRole('button', {
      name: 'Способ учёта проверки «Длина заголовка»: качество (группа)',
    });
    fireEvent.click(accountingMode.parentElement!);
    const accountingModeOptions = screen.getByRole('listbox');
    fireEvent.click(within(accountingModeOptions).getByRole('option', {
      name: 'Промо (группа)',
    }));

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1), {
      timeout: 2_000,
    });
    const savedForm = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(savedForm.scoreFormula?.evaluatorWeights.find(weight => (
      weight.evaluatorCode === 'TOV_TITLE_LENGTH'
    ))?.groupId).toBe('PROMO');
    expect(screen.getAllByText('Изменения сохранены')).not.toHaveLength(0);
  });

  it('keeps the clicked section selected during smooth scrolling and resumes scroll tracking afterwards', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);
    await screen.findByRole('heading', { name: 'Группы проверок' });
    const navigation = screen.getByRole('navigation', { name: 'Разделы профиля' });
    const workspace = document.querySelector<HTMLElement>(
      '[data-push-profile-v1-ui][data-push-quality-scroll-container="true"]',
    )!;
    const sectionOffsets: Record<string, number> = {
      'profile-draft-section-identity': 0,
      'profile-draft-section-groups': 200,
      'profile-draft-section-checks': 600,
      'profile-draft-section-evaluators': 1000,
    };
    Object.defineProperties(workspace, {
      clientHeight: { configurable: true, value: 600 },
      scrollHeight: { configurable: true, value: 2200 },
      scrollTop: { configurable: true, value: 0, writable: true },
      scrollTo: { configurable: true, value: vi.fn() },
    });
    const geometry = vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect')
      .mockImplementation(function (this: HTMLElement) {
        if (this === workspace) return new DOMRect(0, 96, 1000, 600);
        const offset = sectionOffsets[this.id];
        return offset === undefined
          ? new DOMRect(0, 0, 100, 32)
          : new DOMRect(0, 96 + offset - workspace.scrollTop, 1000, 200);
      });
    const nextFrame = () => act(async () => {
      await new Promise<void>(resolve => window.requestAnimationFrame(() => resolve()));
    });
    const expectActive = (name: string) => expect(
      within(navigation).getByRole('link', { name, exact: true }).getAttribute('aria-current'),
    ).toBe('location');
    const scrollTo = async (top: number) => {
      workspace.scrollTop = top;
      fireEvent.scroll(workspace);
      await nextFrame();
    };

    try {
      // Only the last click before the next paint should initiate a scroll.
      fireEvent.click(within(navigation).getByRole('link', { name: 'Группы', exact: true }));
      fireEvent.click(within(navigation).getByRole('link', { name: 'Проверки', exact: true }));
      fireEvent.click(within(navigation).getByRole('link', { name: 'Параметры расчёта', exact: true }));
      await nextFrame();
      expect(workspace.scrollTo).toHaveBeenCalledExactlyOnceWith({ top: 992, behavior: 'smooth' });
      await scrollTo(300);
      expectActive('Параметры расчёта');
      await scrollTo(900);
      expectActive('Параметры расчёта');

      // A scrollend from a superseded animation must not release the new target.
      fireEvent(workspace, new Event('scrollend'));
      await scrollTo(950);
      expectActive('Параметры расчёта');

      await scrollTo(992);
      fireEvent(workspace, new Event('scrollend'));
      await scrollTo(500);
      expectActive('Группы');

      // An explicit wheel gesture interrupts the navigation lock immediately.
      fireEvent.click(within(navigation).getByRole('link', { name: 'Обзор', exact: true }));
      await nextFrame();
      await scrollTo(300);
      expectActive('Обзор');
      fireEvent.wheel(workspace, { deltaY: 200 });
      await scrollTo(500);
      expectActive('Группы');

      // Clicking a section already at the destination must not leave a lock.
      await scrollTo(0);
      fireEvent.click(within(navigation).getByRole('link', { name: 'Обзор', exact: true }));
      await nextFrame();
      await scrollTo(900);
      expectActive('Проверки');
    } finally {
      geometry.mockRestore();
    }
  });

  it('removes the obsolete formula deep link without rendering its section', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}#profile-draft-section-formula`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    await screen.findByRole('heading', { name: 'Группы проверок' });
    await waitFor(() => expect(window.location.hash).toBe(''));
    expect(document.getElementById('profile-draft-section-formula')).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Расчёт оценки' })).toBeNull();
  });

  it('asks before leaving a draft with unsaved changes', async () => {
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const nameInput = await screen.findByRole('textbox', { name: 'Название профиля' });
    fireEvent.change(nameInput, { target: { value: 'Локально изменённый профиль' } });
    const breadcrumbs = screen.getByRole('navigation', { name: 'Хлебные крошки' });
    const catalogLink = within(breadcrumbs).getByRole('link', { name: 'Профили проверки' });

    fireEvent.click(catalogLink);

    await waitFor(() => expect(mocks.confirmAction).toHaveBeenCalledOnce());
    expect(window.location.pathname).toContain(`/profiles/${familyId}`);

    mocks.confirmAction.mockResolvedValueOnce(true);
    fireEvent.click(catalogLink);

    await waitFor(() => expect(window.location.pathname).toBe(
      '/ai-agent-testing/push-quality/profiles',
    ));
  });

  it('starts a clean draft session after confirming navigation to another draft route', async () => {
    const nextDraftId = '20000000-0000-0000-0000-000000000002';
    const nextForm = { ...form, name: 'Содержимое другого черновика' };
    mocks.getDraft.mockImplementation((_project: string, requestedDraftId: string) => (
      Promise.resolve(requestedDraftId === nextDraftId
        ? {
          resource: { ...draft(4), id: nextDraftId, form: nextForm },
          etag: '"push-profile-draft-v1-4"',
        }
        : { resource: draft(), etag: '"push-profile-draft-v1-1"' })
    ));
    mocks.confirmAction.mockResolvedValue(true);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(
      <>
        <PushProfileBuilderPage />
        <DraftRouteControl target={
          `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${nextDraftId}`
        } />
      </>,
    );

    const nameInput = await screen.findByRole('textbox', { name: 'Название профиля' }) as HTMLInputElement;
    fireEvent.change(nameInput, { target: { value: 'Несохранённое имя первого черновика' } });
    fireEvent.click(screen.getByRole('button', { name: 'Открыть другой черновик' }));

    await waitFor(() => expect(window.location.search).toContain(`draftId=${nextDraftId}`));
    const nextNameInput = await screen.findByRole('textbox', { name: 'Название профиля' }) as HTMLInputElement;
    await waitFor(() => expect(nextNameInput.value).toBe(nextForm.name));
    expect(mocks.confirmAction).toHaveBeenCalledOnce();
    expect(mocks.getDraft).toHaveBeenCalledWith(projectId, nextDraftId);
    expect(mocks.updateDraft).not.toHaveBeenCalled();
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const versionSelector = await screen.findByRole('button', {
      name: 'Версия проверки «Естественность метафоры»',
    });
    expect(versionSelector.querySelector('[data-table-status-badge="true"]')).toBeTruthy();
    fireEvent.click(versionSelector);
    fireEvent.click(await screen.findByRole('option', {
      name: 'stored-evaluator-version-14 · текущая',
    }));

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1));
    const savedForm = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(savedForm.evaluatorBindings).toEqual([{
      evaluatorCode: evaluator.evaluatorCode,
      evaluatorVersionId: currentVersionId,
      referenceBindings: {},
      enabled: true,
    }]);
  });

  it('uses the TMS status-cell badge pattern for evaluator selectors', async () => {
    const evaluatorVersionId = '41000000-0000-4000-8000-000000000014';
    const referenceVersionId = '42000000-0000-4000-8000-000000000014';
    const evaluator = {
      ...evaluatorItem('TOV_METAPHOR_NATURALNESS', 'Естественность метафоры', 'LEXICAL_STYLE', 'SEMANTIC'),
      requiredReferenceTypes: ['BRAND_DICTIONARY'],
      referenceRequired: true,
      versionRef: {
        ...evaluatorItem('TOV_METAPHOR_NATURALNESS', 'Естественность метафоры', 'LEXICAL_STYLE', 'SEMANTIC').versionRef,
        policyVersion: 'stored-evaluator-version-32',
        evaluatorVersionId,
      },
    };
    mocks.getDraft.mockResolvedValue({
      resource: {
        ...draft(),
        form: {
          ...form,
          evaluatorBindings: [{
            evaluatorCode: evaluator.evaluatorCode,
            evaluatorVersionId,
            referenceBindings: { BRAND_DICTIONARY: referenceVersionId },
          }],
        },
      },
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
      versionHistory: [evaluator.versionRef],
    });
    mocks.listReferenceVersions.mockResolvedValue([{ id: referenceVersionId, version: 23 }]);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });
    const versionSelector = await within(evaluatorTable).findByRole('button', {
      name: 'Версия проверки «Естественность метафоры»',
    });
    const versionBadge = versionSelector.querySelector('[data-table-status-badge="true"]');
    expect(versionBadge).toBeTruthy();
    expect(versionBadge?.getAttribute('data-size')).toBe('sm');
    expect(versionSelector.getAttribute('aria-haspopup')).toBe('listbox');
    expect(versionSelector.textContent).toContain('v32');

    fireEvent.click(within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Естественность метафоры»: Включена',
    }));
    expect(within(evaluatorTable).getByRole('button', {
      name: 'Версия проверки «Естественность метафоры»',
    }).textContent).toContain('v32');
    expect(within(evaluatorTable).getByRole('button', {
      name: 'Версия проверки «Естественность метафоры»',
    }).getAttribute('aria-disabled')).toBe('true');
    fireEvent.click(within(evaluatorTable).getByRole('button', {
      name: 'Статус — проверка «Естественность метафоры»: Выключена',
    }));

    fireEvent.click(within(evaluatorTable).getByRole('button', {
      name: 'Естественность метафоры',
    }));
    const drawer = await screen.findByRole('dialog', {
      name: 'Естественность метафоры',
    });
    const referenceSelector = within(drawer).getByRole('button', {
      name: 'Естественность метафоры: BRAND_DICTIONARY',
    });
    const referenceBadge = referenceSelector.querySelector('[data-table-status-badge="true"]');
    expect(referenceBadge).toBeTruthy();
    expect(referenceBadge?.getAttribute('data-size')).toBe('sm');
    expect(referenceSelector.getAttribute('aria-haspopup')).toBe('listbox');
    expect(referenceSelector.textContent).toContain('23');
    fireEvent.click(within(drawer).getByRole('button', { name: 'Закрыть панель' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByRole('link', { name: 'Обзор' })).toBeTruthy();
    expect(screen.queryByRole('heading', { name: 'Основные настройки' })).toBeNull();
    expect(screen.queryByText('Допустимый контент')).toBeNull();
    expect(screen.queryByRole('button', {
      name: 'Настроить расчёт оценки',
    })).toBeNull();
    expect(screen.queryByRole('heading', {
      name: 'Расчёт итоговой оценки',
    })).toBeNull();
    fireEvent.click(await screen.findByRole('button', {
      name: 'Добавить группу',
    }));
    const groupTable = screen.getByRole('table', { name: 'Группы проверок' });
    const evaluatorTable = screen.getByRole('table', { name: 'Проверки профиля' });
    expect(screen.queryByText('Проверка на примере и технические данные')).toBeNull();
    expect(screen.queryByText('Технические данные расчёта')).toBeNull();
    expect(screen.queryByRole('complementary', {
      name: 'Предпросмотр итоговой оценки',
    })).toBeNull();
    expect(within(groupTable).getByRole('row', { name: /Общее качество/ })).toBeTruthy();
    expect(screen.queryByRole('button', {
      name: 'Оставить TOV_TITLE_LENGTH вне расчёта',
    })).toBeNull();
    expect(screen.queryByRole('table', {
      name: 'Проверки группы Общее качество',
    })).toBeNull();
    expect(screen.queryByRole('table', {
      name: 'Самостоятельные проверки в формуле',
    })).toBeNull();
    expect(within(groupTable).getByRole('row', {
      name: 'Общее качество',
    })).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Действия по цветовым зонам' })).toBeTruthy();
    expect(document.querySelector('[data-policy-editor="true"]')).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Параметры политики' })).toBeNull();
    expect(screen.getByText(/Измените поля ниже: они сохраняются в черновике/)).toBeTruthy();
    const scoreCalculationSettings = document.querySelector<HTMLElement>(
      '[data-score-calculation-settings="editable"]',
    );
    expect(scoreCalculationSettings).not.toBeNull();
    expect(scoreCalculationSettings?.querySelectorAll('details')).toHaveLength(0);
    expect(scoreCalculationSettings?.querySelectorAll('summary')).toHaveLength(0);
    expect(within(scoreCalculationSettings!).getByRole('table', {
      name: 'Диапазоны итоговой оценки',
    })).toBeTruthy();
    const verdictTable = within(scoreCalculationSettings!).getByRole('table', {
      name: 'Диапазоны решений по строкам',
    });
    expect(verdictTable).toBeTruthy();
    const batchTable = within(scoreCalculationSettings!).getByRole('table', {
      name: 'Пакетная политика',
    });
    expect(batchTable).toBeTruthy();
    expect(within(scoreCalculationSettings!).getAllByRole('heading').map(heading => heading.textContent))
      .toEqual([
        'Действия по цветовым зонам',
        'Диапазоны итоговой оценки',
        'Диапазоны решений по строкам',
        'Пакетная политика',
      ]);
    expect(scoreCalculationSettings!.querySelector<HTMLElement>(
      '[data-score-calculation-system-rules="true"]',
    )?.textContent).toContain('могут только ужесточить итог.');
    for (const verdict of ['REVIEW', 'WARN', 'PASS'] as const) {
      expect(within(verdictTable).getByRole('spinbutton', {
        name: `Верхняя граница решения ${verdict}`,
      })).toBeTruthy();
    }
    expect(within(batchTable).getByRole('spinbutton', {
      name: 'Минимальная оценка пакета',
    })).toBeTruthy();
    for (const actionControl of [
      'Действие при частичном сбое пакета',
      'Действие при незавершённом аудите',
      'Действие при оценке пакета ниже минимума',
    ]) {
      expect((within(batchTable).getByRole('combobox', {
        name: actionControl,
      }) as HTMLSelectElement).value).toBe('REVIEW');
    }
    fireEvent.change(screen.getByRole('spinbutton', {
      name: 'Верхняя граница решения REVIEW',
    }), { target: { value: '0.7' } });
    fireEvent.change(screen.getByRole('spinbutton', {
      name: 'Минимальная оценка пакета',
    }), { target: { value: '0.2' } });
    fireEvent.change(within(batchTable).getByRole('combobox', {
      name: 'Действие при частичном сбое пакета',
    }), { target: { value: 'WARN' } });
    fireEvent.change(within(batchTable).getByRole('combobox', {
      name: 'Действие при незавершённом аудите',
    }), { target: { value: 'BLOCK' } });
    fireEvent.change(within(batchTable).getByRole('combobox', {
      name: 'Действие при оценке пакета ниже минимума',
    }), { target: { value: 'WARN' } });
    expect(screen.queryByRole('heading', {
      name: 'Пороговые условия проверок и групп',
    })).toBeNull();
    expect(within(groupTable).getByRole('textbox', {
      name: 'Порог группы «Общее качество»',
    })).toBeTruthy();
    expect(within(evaluatorTable).getByRole('textbox', {
      name: 'Порог проверки «Длина заголовка»',
    })).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Диапазоны решений по строкам' })).toBeTruthy();
    expect(screen.queryByRole('heading', {
      name: 'Обязательные системные ограничения · только чтение',
    })).toBeNull();
    expect(screen.queryByRole('heading', {
      name: 'Объяснимый предварительный расчёт · локальная иллюстрация',
    })).toBeNull();
    expect(screen.queryByRole('heading', {
      name: 'Авторитетный серверный расчёт сценариев',
    })).toBeNull();
    expect(document.querySelector('[data-policy-preview-authority]')).toBeNull();
    expect(mocks.previewDecisionScenario).not.toHaveBeenCalled();
    expect(within(evaluatorTable).getByRole('textbox', {
      name: 'Вклад проверки «Длина заголовка»',
    })).toBeTruthy();
    fireEvent.change(screen.getByRole('spinbutton', {
      name: 'Минимальное покрытие расчёта оценки',
    }), { target: { value: '0.8' } });
    expect(screen.queryByText('Изменено · нужна проверка на исторических аудитах')).toBeNull();
    expect(screen.queryByText('Нужна проверка на исторических аудитах')).toBeNull();
    expect(document.querySelector('[data-shadow-calibration-explanation="true"]')).toBeNull();
    expect(screen.queryByText(/перенос действующего поведения v46/i)).toBeNull();
    const groupRow = within(groupTable).getByRole('row', {
      name: /Общее качество/,
    });
    fireEvent.click(within(groupRow).getByRole('button', {
      name: 'Общее качество',
    }));
    const groupDrawer = await screen.findByRole('dialog', {
      name: 'Группа Общее качество',
    });
    fireEvent.change(within(groupDrawer).getByRole('textbox', {
      name: 'Название группы «Общее качество»',
    }), { target: { value: 'Качество сообщения' } });
    fireEvent.click(within(groupDrawer).getByRole('button', {
      name: 'Сохранить сведения',
    }));
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Группа Общее качество',
    })).toBeNull());

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1));
    const savedForm = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(savedForm.scoreFormula).toEqual(expect.objectContaining({
      schemaVersion: 'push-profile-score-formula-v3',
      reducer: 'WEIGHTED_MEAN',
      minimumCoverage: 0.8,
      missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
    }));
    const savedGroupId = savedForm.scoreFormula!.groups[0].groupId;
    expect(savedGroupId).toMatch(/^GROUP_[A-Z0-9]+$/);
    expect(savedForm.scoreFormula?.groups).toEqual([{
      groupId: savedGroupId,
      label: 'Качество сообщения',
      weight: 100,
      order: 0,
      aggregation: 'AVERAGE',
      participatesInCalculation: true,
      enabled: true,
    }]);
    expect(savedForm.scoreFormula?.evaluatorWeights).toEqual([{
      evaluatorCode: 'TOV_TITLE_LENGTH',
      evaluatorVersionId: deterministicVersionId,
      groupId: savedGroupId,
      weight: 100,
      aggregation: 'AVERAGE',
      participatesInCalculation: true,
      enabled: true,
    }]);
    expect(savedForm.scoreFormula?.displayBands.map(band => band.bandCode))
      .toEqual(['LOW', 'MEDIUM', 'HIGH']);
    expect(savedForm.decisionPolicy).toEqual(expect.objectContaining({
      schemaVersion: 'push-score-decision-policy-v1',
      incompleteResultAction: 'REVIEW',
      platformHardGatePolicyVersion: 'push-hard-gates-v1',
      batchPolicy: expect.objectContaining({
        inheritWorstRowVerdict: true,
        partialFailureAction: 'WARN',
        incompleteAuditAction: 'BLOCK',
        belowMinimumAction: 'WARN',
      }),
    }));
    expect(savedForm.decisionPolicy?.rowVerdictBands.map(band => band.verdict))
      .toEqual(['REVIEW', 'WARN', 'PASS']);
    expect(savedForm.decisionPolicy?.rowVerdictBands[0].maxExclusive).toBe(0.7);
    expect(savedForm.decisionPolicy?.batchPolicy.minimumScore).toBe(0.2);
  });

  it('keeps an excluded check outside the formula and permits only an optional blocking rule', async () => {
    const configuredForm = weightedConfiguredForm();
    configuredForm.scoreFormula = {
      ...configuredForm.scoreFormula!,
      groups: [...configuredForm.scoreFormula!.groups].reverse(),
    };
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: configuredForm },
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });
    expect(screen.queryByRole('heading', {
      name: 'Нижние пороги проверок и групп',
    })).toBeNull();
    expect(document.querySelector('[data-policy-floor-rule]')).toBeNull();

    const chooseAccountingMode = async (optionName: string) => {
      const control = within(evaluatorTable).getByRole('button', {
        name: /Способ учёта проверки «Длина заголовка»:/,
      });
      await waitFor(() => expect(control.className).not.toMatch(/loading/));
      fireEvent.click(control);
      fireEvent.click(within(screen.getByRole('listbox')).getByRole('option', {
        name: optionName,
      }));
    };

    await chooseAccountingMode('Не учитывается');
    const excludedAccountingMode = within(evaluatorTable).getByRole('button', {
      name: 'Способ учёта проверки «Длина заголовка»: не учитывается',
    });
    expect(excludedAccountingMode.textContent).toContain('Не учитывается');
    const excludedTitleRow = evaluatorTable.querySelector('[data-row-id="TOV_TITLE_LENGTH"]');
    expect(excludedTitleRow).not.toBeNull();
    expect(within(excludedTitleRow!).getAllByText('—', { exact: true }).length)
      .toBeGreaterThan(0);
    const excludedAggregation = within(excludedTitleRow!).getByRole('button', {
      name: 'Агрегация проверки «Длина заголовка»',
    });
    expect(excludedAggregation.getAttribute('aria-disabled')).toBe('true');
    expect(excludedAggregation.parentElement?.className)
      .not.toContain('tableAggregationHardGateActive');
    const excludedBoundaries = within(excludedTitleRow!).getByRole('cell', {
      name: 'Пороги проверки «Длина заголовка»',
    });
    const mutedBoundaries = excludedBoundaries.querySelector<HTMLElement>(
  '[data-table-boundaries-muted="true"]',
    );
    expect(mutedBoundaries).not.toBeNull();
    expect(mutedBoundaries?.getAttribute('title')).toContain(
      'Проверка не учитывается: цветовые пороги не участвуют в расчёте и решении.',
    );
    expect(within(excludedBoundaries).getByRole('button', {
      name: 'Настроить Пороги проверки «Длина заголовка»',
    }).hasAttribute('disabled')).toBe(true);
    const excludedThreshold = within(evaluatorTable).getByRole('textbox', {
      name: 'Порог проверки «Длина заголовка»',
    }) as HTMLInputElement;
    expect(excludedThreshold.disabled).toBe(false);
    fireEvent.change(excludedThreshold, { target: { value: '0.8' } });
    fireEvent.blur(excludedThreshold);
    fireEvent.click(within(evaluatorTable).getByRole('switch', {
      name: 'Длина заголовка: блокировка выключена',
    }));
    expect(within(excludedTitleRow!).getByRole('button', {
      name: 'Агрегация проверки «Длина заголовка»',
    }).parentElement?.className).toContain('tableAggregationHardGateActive');
    await new Promise(resolve => window.setTimeout(resolve, 700));
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1));
    const autosavedExcludedForm = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(autosavedExcludedForm.scoreFormula?.groups.map(group => group.weight))
      .toEqual([30, 70]);
    expect(autosavedExcludedForm.scoreFormula?.evaluatorWeights.some(member => (
      member.evaluatorCode === 'TOV_TITLE_LENGTH'
    ))).toBe(false);
    const rebalanceNotice = document.querySelector<HTMLElement>(
      '[data-weight-rebalance-notice="true"]',
    );
    expect(rebalanceNotice).not.toBeNull();
    expect(rebalanceNotice?.textContent).toContain('Вопросительный знак (Качество)');
    expect(rebalanceNotice?.textContent).not.toContain('TOV_TITLE_LENGTH');
    fireEvent.click(within(rebalanceNotice!).getByRole('button', {
      name: 'Применить все',
    }));

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(2));

    const excludedForm = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(excludedForm.scoreFormula?.evaluatorWeights.some(member => (
      member.evaluatorCode === 'TOV_TITLE_LENGTH'
    ))).toBe(false);
    expect(excludedForm.scoreFormula?.groups.map(group => group.groupId)).toContain('QUALITY');
    expect(excludedForm.decisionPolicy?.floorRules.find(rule => (
      rule.scope === 'EVALUATOR'
        && rule.targets.includes('TOV_TITLE_LENGTH')
    ))).toEqual(expect.objectContaining({
      allowAdvisory: true,
      minimumScore: 0.8,
      hardGate: true,
    }));

    await chooseAccountingMode('Учитывается');
    const standaloneAccountingMode = within(evaluatorTable).getByRole('button', {
      name: 'Способ учёта проверки «Длина заголовка»: учитывается',
    });
    expect(standaloneAccountingMode.textContent).toContain('Учитывается');
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(3));

    const standaloneForm = mocks.updateDraft.mock.calls[2][3] as PushProfileForm;
    expect(standaloneForm.scoreFormula?.evaluatorWeights).toEqual(expect.arrayContaining([
      expect.objectContaining({
        evaluatorCode: 'TOV_TITLE_LENGTH',
        groupId: null,
        participatesInCalculation: true,
      }),
    ]));
    expect(standaloneForm.decisionPolicy?.floorRules.find(rule => (
      rule.scope === 'EVALUATOR' && rule.targets.includes('TOV_TITLE_LENGTH')
    ))).toEqual(expect.objectContaining({
      allowAdvisory: false,
      minimumScore: 0.8,
      hardGate: true,
    }));

    await chooseAccountingMode('Промо (группа)');
    const groupedAccountingMode = within(evaluatorTable).getByRole('button', {
      name: 'Способ учёта проверки «Длина заголовка»: промо (группа)',
    });
    expect(groupedAccountingMode.textContent).toContain('Промо (группа)');
    const groupRebalanceNotice = document.querySelector<HTMLElement>(
      '[data-weight-rebalance-notice="true"]',
    );
    expect(groupRebalanceNotice).not.toBeNull();
    fireEvent.click(within(groupRebalanceNotice!).getByRole('button', {
      name: 'Применить все',
    }));
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(4));

    const groupedForm = mocks.updateDraft.mock.calls[3][3] as PushProfileForm;
    const groupedTitle = groupedForm.scoreFormula?.evaluatorWeights.find(member => (
      member.evaluatorCode === 'TOV_TITLE_LENGTH'
    ));
    expect(groupedTitle).toEqual(expect.objectContaining({
      groupId: 'PROMO',
      participatesInCalculation: true,
    }));

    await chooseAccountingMode('Не учитывается');
    expect(within(evaluatorTable).getByRole('button', {
      name: 'Способ учёта проверки «Длина заголовка»: не учитывается',
    })).toBeTruthy();
    const excludedAgainRebalanceNotice = document.querySelector<HTMLElement>(
      '[data-weight-rebalance-notice="true"]',
    );
    expect(excludedAgainRebalanceNotice).not.toBeNull();
    fireEvent.click(within(excludedAgainRebalanceNotice!).getByRole('button', {
      name: 'Применить все',
    }));
    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(5));

    const excludedAgainForm = mocks.updateDraft.mock.calls[4][3] as PushProfileForm;
    expect(excludedAgainForm.scoreFormula?.evaluatorWeights.find(member => (
      member.evaluatorCode === 'TOV_TITLE_LENGTH'
    ))).toBeUndefined();
    expect(excludedAgainForm.decisionPolicy?.floorRules.find(rule => (
      rule.scope === 'EVALUATOR' && rule.targets.includes('TOV_TITLE_LENGTH')
    ))).toEqual(expect.objectContaining({
      allowAdvisory: true,
      minimumScore: 0.8,
      hardGate: true,
    }));
  });

  it('keeps weights after an exact-version rebind', async () => {
    const oldTitleVersion = '41000000-0000-4000-8000-000000000001';
    const newTitleVersion = '41000000-0000-4000-8000-000000000002';
    const questionVersion = '42000000-0000-4000-8000-000000000001';
    const promoVersion = '43000000-0000-4000-8000-000000000001';
    const evaluatorBindings = [
      { evaluatorCode: 'TOV_TITLE_LENGTH', evaluatorVersionId: oldTitleVersion },
      { evaluatorCode: 'TOV_QUESTION_MARK', evaluatorVersionId: questionVersion },
      { evaluatorCode: 'TOV_PROMO_MECHANIC_CLARITY', evaluatorVersionId: promoVersion },
    ];
    const scoreFormula: NonNullable<PushProfileForm['scoreFormula']> = {
      schemaVersion: 'push-profile-score-formula-v2',
      reducer: 'WEIGHTED_MEAN',
      groups: [
        { groupId: 'QUALITY', label: 'Качество', weight: 70, order: 0 },
        { groupId: 'PROMO', label: 'Промо', weight: 30, order: 1 },
      ],
      evaluatorWeights: [
        { ...evaluatorBindings[0], groupId: 'QUALITY', weight: 60 },
        { ...evaluatorBindings[1], groupId: 'QUALITY', weight: 40 },
        { ...evaluatorBindings[2], groupId: 'PROMO', weight: 100 },
      ],
      missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
      minimumCoverage: 0.9,
      displayBands: [
        { bandCode: 'LOW', label: 'Низкое качество', lowerInclusive: 0, upperExclusive: 0.5, colorToken: 'danger' },
        { bandCode: 'MEDIUM', label: 'Требует внимания', lowerInclusive: 0.5, upperExclusive: 0.8, colorToken: 'warning' },
        { bandCode: 'HIGH', label: 'Высокое качество', lowerInclusive: 0.8, upperExclusive: 1, colorToken: 'success' },
      ],
      roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
    };
    const weightedForm: PushProfileForm = {
      ...form,
      evaluatorBindings,
      scoreFormula,
      decisionPolicy: defaultPushScoreDecisionPolicy({ scoreFormula, evaluatorBindings }),
    };
    const titleEvaluator = {
      ...evaluatorItem('TOV_TITLE_LENGTH', 'Длина заголовка', 'TEXT_COMPOSITION'),
      versionRef: {
        ...evaluatorItem('TOV_TITLE_LENGTH', 'Длина заголовка', 'TEXT_COMPOSITION').versionRef,
        evaluatorVersionId: newTitleVersion,
      },
    };
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: weightedForm },
      etag: '"push-profile-draft-v1-1"',
    });
    mocks.listEvaluators.mockResolvedValue({
      ...evaluatorCatalog,
      total: 3,
      filteredTotal: 3,
      items: [
        titleEvaluator,
        {
          ...evaluatorItem('TOV_QUESTION_MARK', 'Вопросительный знак', 'TEXT_COMPOSITION'),
          versionRef: {
            ...evaluatorItem('TOV_QUESTION_MARK', 'Вопросительный знак', 'TEXT_COMPOSITION').versionRef,
            evaluatorVersionId: questionVersion,
          },
        },
        {
          ...evaluatorItem('TOV_PROMO_MECHANIC_CLARITY', 'Промо-механика', 'PROMO'),
          versionRef: {
            ...evaluatorItem('TOV_PROMO_MECHANIC_CLARITY', 'Промо-механика', 'PROMO').versionRef,
            evaluatorVersionId: promoVersion,
          },
        },
      ],
    });
    mocks.getEvaluator.mockImplementation((_project: string, evaluatorCode: string) => (
      Promise.resolve({
        versionHistory: evaluatorCode === 'TOV_TITLE_LENGTH'
          ? [
            { ...titleEvaluator.versionRef, policyVersion: 'new', evaluatorVersionId: newTitleVersion },
            { ...titleEvaluator.versionRef, policyVersion: 'old', evaluatorVersionId: oldTitleVersion },
          ]
          : [{
            ...titleEvaluator.versionRef,
            evaluatorCode,
            policyVersion: 'current',
            evaluatorVersionId: evaluatorCode === 'TOV_QUESTION_MARK'
              ? questionVersion
              : promoVersion,
          }],
      })
    ));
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const evaluatorTable = await screen.findByRole('table', { name: 'Проверки профиля' });
    const versionSelector = await within(evaluatorTable).findByRole('button', {
      name: 'Версия проверки «Длина заголовка»',
    });
    expect(within(evaluatorTable).queryByRole('columnheader', { name: 'Версия' })).toBeNull();
    const versionCell = versionSelector.closest('[role="cell"]');
    expect(versionCell).not.toBeNull();
    expect(versionCell?.querySelector('[data-evaluator-name-cell="true"]')).toBeTruthy();
    const evaluatorNameButton = within(evaluatorTable).getByRole('button', {
      name: 'Длина заголовка',
    });
    expect(versionCell?.contains(evaluatorNameButton)).toBe(true);
    expect(versionSelector.querySelector('[data-table-status-badge="true"]')).toBeTruthy();
    fireEvent.click(versionSelector);
    fireEvent.click(await screen.findByRole('option', { name: /^new/ }));
    expect(screen.queryByText('Нужно подтвердить перераспределение весов')).toBeNull();

    await waitFor(() => expect(mocks.updateDraft).toHaveBeenCalledTimes(1));
    const saved = mocks.updateDraft.mock.calls[0][3] as PushProfileForm;
    expect(saved.evaluatorBindings[0]).toMatchObject({
      evaluatorCode: 'TOV_TITLE_LENGTH', evaluatorVersionId: newTitleVersion,
    });
    expect(saved.scoreFormula?.groups.map(group => group.weight)).toEqual([70, 30]);
    expect(saved.scoreFormula?.evaluatorWeights.map(member => member.weight))
      .toEqual([60, 40, 100]);
    expect(saved.scoreFormula?.evaluatorWeights[0]).toMatchObject({
      evaluatorCode: 'TOV_TITLE_LENGTH', evaluatorVersionId: newTitleVersion,
    });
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    );

    renderPushQualityTest(<PushProfileBuilderPage />);

    const draftActions = await screen.findByRole('group', {
      name: 'Действия с черновиком',
    });
    fireEvent.click(within(draftActions).getByRole('button', {
      name: 'Дополнительные действия с черновиком',
    }));
    const validateButton = await screen.findByRole(
      'menuitem',
      { name: 'Проверить настройки' },
      { timeout: 5_000 },
    ) as HTMLButtonElement;
    const publishButton = within(draftActions).getByRole(
      'button',
      { name: 'Опубликовать' },
    ) as HTMLButtonElement;

    expect(validateButton.disabled).toBe(false);
    expect(publishButton.disabled).toBe(true);
    expect(screen.getByText(
      'У вас нет права на публикацию профиля. Изменения сохраняются автоматически; настройки можно проверить.',
    ).closest('[role="note"]')).toBeTruthy();
  });

  it('uses the shared sections and table columns for an immutable published profile', async () => {
    const detail = versionDetail();
    detail.form = weightedConfiguredForm();
    detail.form.scoreFormula!.groups.forEach(group => {
      group.aggregation = 'AVERAGE';
      group.participatesInCalculation = true;
    });
    detail.form.scoreFormula!.evaluatorWeights.forEach(member => {
      member.aggregation = 'AVERAGE';
      member.participatesInCalculation = true;
    });
    const snapshot = JSON.stringify(detail.form);
    mocks.getVersion.mockResolvedValue(detail);
    mocks.listVersions.mockResolvedValue([detail.version]);
    mocks.getEvaluator.mockImplementation((_project: string, code: string) => Promise.resolve({
      versionHistory: [{
        evaluatorVersionId: detail.form.evaluatorBindings.find(binding => binding.evaluatorCode === code)?.evaluatorVersionId,
        policyVersion: '32',
      }],
    }));
    window.history.replaceState({}, '',
      '/ai-agent-testing/push-quality/profiles/' + familyId + '?projectId=' + projectId + '&version=1');
    renderPushQualityTest(<PushProfileBuilderPage />);

    const table = await screen.findByRole('table', { name: 'Проверки профиля' });
    await within(table).findByRole('button', { name: 'Длина заголовка' });
    const groups = screen.getByRole('table', { name: 'Группы проверок' });
    const headers = (target: HTMLElement) => within(target).getAllByRole('columnheader')
      .map(header => header.getAttribute('data-column-key'));
    expect(headers(groups)).toEqual([
      null, 'label', 'description', 'evaluatorCount', 'status',
      'participation', 'weight', 'aggregation', 'boundaries', 'hardGate',
    ]);
    expect(headers(table)).toEqual([
      null, 'label', 'description', 'status', 'accountingMode',
      'weight', 'aggregation', 'boundaries', 'hardGate',
    ]);
    const sectionIds = Array.from(document.querySelectorAll(
      '[data-push-quality-scroll-region="main"] [id^="profile-draft-section-"]',
    )).map(element => element.id);
    expect(sectionIds).toEqual([
      'profile-draft-section-identity', 'profile-draft-section-groups',
      'profile-draft-section-checks', 'profile-draft-section-evaluators',
    ]);
    expect(document.getElementById('profile-draft-section-formula')).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Расчёт оценки', exact: true })).toBeNull();
    expect(screen.getByRole('textbox', { name: 'Название профиля' })).toHaveProperty('readOnly', true);
    expect(screen.getByRole('textbox', { name: 'Описание' })).toHaveProperty('readOnly', true);
    expect(screen.getByText('Опубликованная версия неизменяема')).toBeTruthy();
    const publishedBatchTable = screen.getByRole('table', {
      name: 'Пакетная политика',
    });
    for (const actionControl of [
      'Действие при частичном сбое пакета',
      'Действие при незавершённом аудите',
      'Действие при оценке пакета ниже минимума',
    ]) {
      expect(within(publishedBatchTable).queryByRole('combobox', {
        name: actionControl,
      })).toBeNull();
    }
    expect(within(publishedBatchTable).getAllByText('Требует проверки')).toHaveLength(3);
    expect(screen.queryByRole('button', { name: 'Добавить группу' })).toBeNull();
    expect(screen.queryByRole('table', { name: 'Проверки и версии' })).toBeNull();
    expect(screen.queryByRole('table', { name: /Проверки группы/ })).toBeNull();
    expect(within(table).queryByText('Количество эмодзи')).toBeNull();
    expect(within(table).getByText('Длина заголовка: описание')).toBeTruthy();
    const nameCell = within(table).getByRole('button', { name: 'Длина заголовка' }).closest('[data-column-key="label"]')!;
    expect(await within(nameCell as HTMLElement).findByText('v32')).toBeTruthy();
    expect(nameCell.querySelector('[data-evaluator-version-id]')?.getAttribute('data-evaluator-version-id'))
      .toBe(deterministicVersionId);
    expect(within(table).getByRole('textbox', { name: 'Вклад проверки «Длина заголовка»' })
      .matches(':disabled')).toBe(true);
    expect(within(groups).getByRole('button', { name: /Статус — группа «Качество»/ })
      .matches(':disabled')).toBe(true);
    expect(within(groups).getByRole('button', { name: /Статус — группа «Качество»/ })
      .closest('fieldset')?.getAttribute('data-table-cell-control')).toBe('true');
    expect(document.querySelector('[data-table-pagination-variant="compact"]')).toBeTruthy();
    const railTablist = screen.getByRole('tablist', {
      name: 'Навигация правой области профиля',
    });
    expect(within(railTablist).getByRole('tab', { name: 'Формула' })).toBeTruthy();

    const groupAggregation = within(groups).getByRole('button', { name: 'Агрегация группы «Качество»' });
    expect(groupAggregation.getAttribute('aria-disabled')).toBe('true');
    expect(within(table).getByRole('button', { name: 'Агрегация проверки «Длина заголовка»' })
      .getAttribute('aria-disabled')).toBe('true');
    fireEvent.click(groupAggregation);
    expect(screen.queryByRole('listbox')).toBeNull();

    // Non-mutating controls still work in read-only mode.
    fireEvent.click(within(groups).getByRole('button', { name: /Показать проверки группы «Промо»/ }));
    await waitFor(() => expect(within(table).queryByRole('button', { name: 'Длина заголовка' })).toBeNull());
    expect(within(table).getByRole('button', { name: 'Промо-механика' })).toBeTruthy();
    fireEvent.click(within(groups).getByRole('button', { name: /Показать проверки группы «Промо»/ }));
    await within(table).findByRole('button', { name: 'Длина заголовка' });
    fireEvent.click(within(groups).getByRole('button', { name: 'Качество', exact: true }));
    const drawer = await screen.findByRole('dialog', { name: 'Группа Качество' });
    expect(within(drawer).getByRole('textbox', { name: 'Название группы «Качество»' }))
      .toHaveProperty('readOnly', true);
    expect(within(drawer).queryByRole('button', { name: 'Сохранить сведения' })).toBeNull();
    expect(JSON.stringify(detail.form)).toBe(snapshot);
    expect(mocks.updateDraft).not.toHaveBeenCalled();
    expect(mocks.publishDraft).not.toHaveBeenCalled();
  });

  it('keeps saved bindings and version IDs when catalogue metadata is unavailable', async () => {
    const detail = versionDetail();
    mocks.getVersion.mockResolvedValue(detail);
    mocks.listVersions.mockResolvedValue([detail.version]);
    mocks.listEvaluators.mockRejectedValue(new Error('catalog unavailable'));
    mocks.getEvaluator.mockRejectedValue(new Error('metadata unavailable'));
    window.history.replaceState({}, '',
      '/ai-agent-testing/push-quality/profiles/' + familyId + '?projectId=' + projectId + '&version=1');
    renderPushQualityTest(<PushProfileBuilderPage />);

    const table = await screen.findByRole('table', { name: 'Проверки профиля' });
    expect(within(table).getByRole('button', { name: 'TOV_TITLE_LENGTH' })).toBeTruthy();
    expect(table.querySelector('[data-evaluator-version-id]')?.getAttribute('data-evaluator-version-id'))
      .toBe(deterministicVersionId);
    expect(await screen.findByText(/Сохранённые коды, версии и параметры профиля показаны без изменений/))
      .toBeTruthy();
    expect(screen.queryByRole('table', { name: 'Группы проверок' })).toBeNull();
    expect(mocks.updateDraft).not.toHaveBeenCalled();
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
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&version=1`,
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
      `/ai-agent-testing/push-quality/profiles/${familyId}`,
    );
  });

  it('uses the header action slot to continue an active draft and keeps version actions in its menu', async () => {
    const detail = versionDetail();
    mocks.getVersion.mockResolvedValue(detail);
    mocks.listVersions.mockResolvedValue([detail.version]);
    mocks.listFamilies.mockResolvedValue([{
      profileFamilyId: familyId,
      name: 'Tone of Voice профиль',
      description: 'Серверный профиль',
      status: 'PUBLISHED',
      draftId,
      draftRevision: 7,
      latestProfileId: detail.version.profileId,
      latestVersion: detail.version.version,
      defaultProfile: detail.version.defaultProfile,
      createdAt: '2026-08-03T23:59:58Z',
      updatedAt: '2026-08-04T00:00:00Z',
      updatedBy: 'owner',
    }]);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&version=1`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    const continueButton = await screen.findByRole('button', {
      name: 'Продолжить редактирование',
    });
    expect(screen.queryByRole('button', { name: 'Создать следующую версию' })).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Управление версией' })).toBeNull();

    fireEvent.click(screen.getByRole('button', {
      name: 'Действия с опубликованной версией',
    }));
    expect(await screen.findByRole('menuitem', {
      name: 'Использовать по умолчанию',
    })).toBeTruthy();
    expect(screen.getByRole('menuitem', {
      name: 'Вывести из использования',
    })).toBeTruthy();

    const rail = screen.getByRole('complementary', { name: 'Правая область профиля' });
    fireEvent.click(within(rail).getByRole('tab', { name: 'Версии' }));
    expect(await within(rail).findByText('Черновик · редакция 7')).toBeTruthy();
    expect(within(rail).queryByRole('button', {
      name: 'Создать черновик из этой версии',
    })).toBeNull();

    fireEvent.click(continueButton);
    await waitFor(() => expect(`${window.location.pathname}${window.location.search}`).toBe(
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`,
    ));
    expect(mocks.createVersionDraft).not.toHaveBeenCalled();
  });

  it('keeps default and retire actions unavailable for a retired version', async () => {
    const detail = versionDetail();
    detail.version = {
      ...detail.version,
      availabilityStatus: 'RETIRED',
      defaultProfile: false,
      retiredBy: 'owner',
      retiredAt: '2026-08-05T00:00:00Z',
      retirementReasonCode: 'SUPERSEDED',
    };
    mocks.getVersion.mockResolvedValue(detail);
    mocks.listVersions.mockResolvedValue([detail.version]);
    window.history.replaceState(
      {},
      '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&version=1`,
    );
    renderPushQualityTest(<PushProfileBuilderPage />);

    expect(await screen.findByRole('button', { name: 'Создать следующую версию' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Использовать по умолчанию' })).toBeNull();
    fireEvent.click(screen.getByRole('button', {
      name: 'Действия с опубликованной версией',
    }));

    const defaultButton = await screen.findByRole('menuitem', {
      name: 'Использовать по умолчанию',
    }) as HTMLButtonElement;
    const retireButton = screen.getByRole('menuitem', {
      name: 'Вывести из использования',
    }) as HTMLButtonElement;
    expect(defaultButton.disabled).toBe(true);
    expect(retireButton.disabled).toBe(true);
    expect(screen.getByRole('textbox', {
      name: 'Код причины вывода',
    })).toHaveProperty('disabled', true);

    fireEvent.click(defaultButton);
    fireEvent.click(retireButton);
    expect(mocks.makeDefault).not.toHaveBeenCalled();
    expect(mocks.retire).not.toHaveBeenCalled();
  });

  it('filters both profile tables from one group selection without saving the draft', async () => {
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: weightedConfiguredForm() },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`);
    renderPushQualityTest(<PushProfileBuilderPage />);

    const groups = await screen.findByRole('table', { name: 'Группы проверок' });
    const checks = await screen.findByRole('table', { name: 'Проверки профиля' });
    const qualityCountLink = within(groups).getByRole('button', {
      name: /Показать проверки группы «Качество»/,
    });
    fireEvent.click(screen.getByRole('button', {
      name: 'Фильтр по способу учёта: Все способы учёта',
    }));
    const accountingModeFilter = await screen.findByRole('dialog', {
      name: 'Выбор способа учёта',
    });
    fireEvent.click(within(accountingModeFilter).getByRole('radio', {
      name: 'Учитываются',
    }));
    await waitFor(() => expect(within(checks).queryByRole('button', {
      name: 'Длина заголовка',
    })).toBeNull());
    fireEvent.click(qualityCountLink);
    await waitFor(() => {
      expect(within(groups).getByRole('row', { name: 'Качество' })).toBeTruthy();
      expect(within(groups).queryByRole('row', { name: 'Промо' })).toBeNull();
      expect(within(checks).getByRole('button', { name: 'Длина заголовка' })).toBeTruthy();
      expect(within(checks).queryByRole('button', { name: 'Промо-механика' })).toBeNull();
    });

    fireEvent.change(screen.getByRole('searchbox', {
      name: 'Поиск проверок по названию, описанию или коду',
    }), { target: { value: 'Промо-механика' } });
    await waitFor(() => expect(within(checks).queryByRole('button', {
      name: 'Длина заголовка',
    })).toBeNull());
    fireEvent.click(screen.getByRole('button', {
      name: 'Очистить поиск',
    }));
    await waitFor(() => expect(within(checks).getByRole('button', {
      name: 'Длина заголовка',
    })).toBeTruthy());
    expect(within(groups).queryByRole('row', { name: 'Промо' })).toBeNull();

    const groupSection = groups.closest<HTMLElement>('[data-profile-group-table="true"]');
    fireEvent.click(within(groupSection!).getByRole('button', {
      name: 'Сбросить фильтр по группе',
    }));
    await waitFor(() => {
      expect(within(groups).getByRole('row', { name: 'Промо' })).toBeTruthy();
      expect(within(checks).getByRole('button', { name: 'Промо-механика' })).toBeTruthy();
    });

    fireEvent.click(within(groupSection!).getByRole('button', {
      name: 'Фильтр по группе: Все группы',
    }));
    const groupFilter = await screen.findByRole('dialog', {
      name: 'Выбор группы проверок',
    });
    fireEvent.click(within(groupFilter).getByRole('radio', { name: /Промо/ }));
    await waitFor(() => {
      expect(within(groups).getByRole('row', { name: 'Промо' })).toBeTruthy();
      expect(within(groups).queryByRole('row', { name: 'Качество' })).toBeNull();
      expect(within(checks).getByRole('button', { name: 'Промо-механика' })).toBeTruthy();
      expect(within(checks).queryByRole('button', { name: 'Длина заголовка' })).toBeNull();
    });
    fireEvent.click(within(checks.closest<HTMLElement>('#profile-draft-section-checks')!)
      .getByRole('button', { name: 'Сбросить фильтры' }));
    await waitFor(() => {
      expect(within(groups).getByRole('row', { name: 'Качество' })).toBeTruthy();
      expect(within(checks).getByRole('button', { name: 'Длина заголовка' })).toBeTruthy();
    });
    expect(mocks.updateDraft).not.toHaveBeenCalled();
  });

  it('shows a standalone check without attributing it to a group', async () => {
    const standaloneForm = weightedConfiguredForm();
    standaloneForm.scoreFormula!.groups[1].participatesInCalculation = false;
    standaloneForm.scoreFormula!.evaluatorWeights[2].groupId = null;
    standaloneForm.scoreFormula!.evaluatorWeights[2].weight = 30;
    mocks.getDraft.mockResolvedValue({
      resource: { ...draft(), form: standaloneForm },
      etag: '"push-profile-draft-v1-1"',
    });
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/profiles/${familyId}?projectId=${projectId}&draftId=${draftId}`);
    renderPushQualityTest(<PushProfileBuilderPage />);

    const rail = await screen.findByRole('complementary', { name: 'Правая область профиля' });
    fireEvent.click(within(rail).getByRole('tab', { name: 'Формула' }));
    const standalone = await within(rail).findByRole('button', {
      name: /Самостоятельная проверка «Промо-механика»/,
    });
    fireEvent.click(standalone);

    const groups = screen.getByRole('table', { name: 'Группы проверок' });
    const checks = screen.getByRole('table', { name: 'Проверки профиля' });
    await waitFor(() => {
      expect(within(groups).queryByRole('row', { name: 'Качество' })).toBeNull();
      expect(within(checks).getByRole('button', { name: 'Промо-механика' })).toBeTruthy();
      expect(within(checks).queryByRole('button', { name: 'Длина заголовка' })).toBeNull();
    });
    expect(screen.getByText('Эта проверка входит в итог напрямую и не принадлежит группе.')).toBeTruthy();
    expect(screen.getByRole('button', {
      name: 'Фильтр по проверке формулы: Промо-механика',
    })).toBeTruthy();
    expect(screen.queryByText(/По формуле:/)).toBeNull();
    fireEvent.click(screen.getByRole('button', {
      name: 'Сбросить фильтр по проверке формулы',
    }));
    await waitFor(() => {
      expect(within(groups).getByRole('row', { name: 'Качество' })).toBeTruthy();
      expect(within(checks).getByRole('button', { name: 'Длина заголовка' })).toBeTruthy();
    });
    expect(mocks.updateDraft).not.toHaveBeenCalled();
  });

});
