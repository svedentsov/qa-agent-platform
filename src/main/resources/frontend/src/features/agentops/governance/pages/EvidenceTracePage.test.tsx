import { cleanup, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { useRouter } from '../../../../hooks/useRouter';
import { useBulkUpdateEvidenceLinkReview, useEvidenceTrace, useUpdateEvidenceLinkReview } from '../hooks/useAgentOpsGovernanceQueries';
import { EvidenceTraceResponse } from '../types';
import { EvidenceTracePage } from './EvidenceTracePage';

vi.mock('react-hot-toast', () => ({
  default: {
    success: vi.fn(),
    error: vi.fn(),
  },
}));

vi.mock('../../../../hooks/useRouter', () => ({
  useRouter: vi.fn(),
}));

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useBulkUpdateEvidenceLinkReview: vi.fn(),
  useEvidenceTrace: vi.fn(),
  useUpdateEvidenceLinkReview: vi.fn(),
}));

const response: EvidenceTraceResponse = {
  header: {
    runId: 'run-1',
    displayEvaluationId: 'scorecard-1',
    displayRunId: 'RUN-2025-05-12-0847',
    scorecardId: 'scorecard-1',
    modelVersionId: 'version-1',
    projectId: 'project-1',
    agentName: 'Кредитный ассистент',
    scenario: 'Сценарий соответствия v3.2.1',
    scenarioVersion: 'v3.2.1',
    modelName: 'gpt-4.1',
    status: 'completed',
    verdict: 'PASS',
    score: 0.876,
    scorePercent: 87.6,
    startedAt: '2026-05-12T08:47:00Z',
    durationMs: 852000,
    initiator: 'qa.lead@example.test',
  },
  tabs: [
    { code: 'overview', label: 'Обзор', count: 1, active: false },
    { code: 'metrics', label: 'Метрики', count: 3, active: false },
    { code: 'evidence_trace', label: 'Доказательства и трассировка', count: 2, active: true },
  ],
  graph: {
    detailLevel: 'standard',
    linkedOnly: false,
    edges: [],
    stages: [
      { code: 'run', label: 'Запуск', description: 'Запуск оценки', count: 1, tone: 'run', icon: 'play', examples: ['RUN-1'] },
      { code: 'signals', label: 'Сигналы', description: 'Сырые сигналы', count: 12, tone: 'signals', icon: 'activity', examples: ['agent_answer'] },
      { code: 'derived_signals', label: 'Производные сигналы', description: 'Нормализованные и извлеченные сигналы', count: 4, tone: 'derived', icon: 'workflow', examples: ['citation_count'] },
      { code: 'metrics', label: 'Метрики', description: 'Метрики оценки', count: 3, tone: 'metrics', icon: 'gauge', examples: ['traceability_completeness'] },
      { code: 'verdicts', label: 'Вердикты', description: 'Итоговые решения', count: 1, tone: 'verdict', icon: 'shield', examples: ['PASS'] },
      { code: 'source_evidence', label: 'Исходные доказательства', description: 'Первичные документы, ссылки и события', count: 2, tone: 'evidence', icon: 'file-text', examples: ['policy.pdf'], filterObjectType: 'document' },
    ],
  },
  objectGraph: {
    columns: [
      { code: 'run', label: 'Запуск', count: 1, visibleCount: 1 },
      { code: 'requirement', label: 'Требования', count: 1, visibleCount: 1 },
      { code: 'test_case', label: 'Тест-кейсы', count: 0, visibleCount: 0 },
      { code: 'source', label: 'Источники', count: 1, visibleCount: 1 },
      { code: 'tool_call', label: 'Инструменты', count: 0, visibleCount: 0 },
      { code: 'review', label: 'Ревью', count: 0, visibleCount: 0 },
      { code: 'metric', label: 'Метрики', count: 1, visibleCount: 1 },
    ],
    nodes: [
      { id: 'run:run_1', objectRef: 'RUN-1', objectType: 'run', label: 'RUN-1', column: 'run', status: 'completed', coveragePercent: 87.6, confidence: 0.9, synthetic: false },
      { id: 'requirement:req_8_1_2', objectRef: 'req_8.1.2', objectType: 'requirement', label: 'req_8.1.2', subtitle: 'Требование', column: 'requirement', status: 'missing', coveragePercent: 0, confidence: 0.2, synthetic: false, metadata: { metricCode: 'traceability_completeness' } },
      { id: 'source:doc_loan_policy_v3_2_pdf', objectRef: 'doc_loan_policy_v3.2.pdf', objectType: 'document', label: 'doc_loan_policy_v3.2.pdf', subtitle: 'Страница 4.2', column: 'source', status: 'supports', coveragePercent: 100, confidence: 0.95, synthetic: false, metadata: { metricCode: 'traceability_completeness' } },
      { id: 'metric:traceability_completeness', objectRef: 'traceability_completeness', objectType: 'metric_result', label: 'Полнота трассируемости', column: 'metric', status: 'pass', coveragePercent: 82.4, confidence: 0.89, synthetic: false, metadata: { metricCode: 'traceability_completeness' } },
    ],
    edges: [
      { id: 'source:doc->metric:traceability', sourceNodeId: 'source:doc_loan_policy_v3_2_pdf', targetNodeId: 'metric:traceability_completeness', linkId: 'link-1', relationType: 'evidences_metric', relationStatus: 'supports', label: 'Доказательство метрики', coveragePercent: 100, required: true, verified: true, impact: 'low' },
      { id: 'requirement:req->metric:traceability', sourceNodeId: 'requirement:req_8_1_2', targetNodeId: 'metric:traceability_completeness', linkId: 'link-2', relationType: 'requires', relationStatus: 'missing', label: 'Требует', coveragePercent: 0, required: true, verified: false, impact: 'high' },
    ],
    selectedPathNodeIds: ['requirement:req_8_1_2', 'metric:traceability_completeness'],
    selectedPathEdgeIds: ['requirement:req->metric:traceability'],
    viewport: { layout: 'columns', maxVisiblePerColumn: 8, truncated: false },
  },
  selectedMetric: {
    metricCode: 'traceability_completeness',
    metricName: 'Полнота трассируемости',
    groupCode: 'traceability',
    groupName: 'Трассируемость',
    rawValue: 0.824,
    normalizedScore: 0.824,
    scorePercent: 82.4,
    weightPercent: 20,
    contribution: 16.48,
    confidence: 0.89,
    status: 'pass',
    statusLabel: 'Хорошо',
    formula: 'covered_links / required_links',
    formulaBreakdown: {
      expression: 'covered_links / required_links x 100',
      numerator: 142,
      denominator: 172,
      resultPercent: 82.4,
      explanation: 'Метрика показывает покрытие обязательных связей доказательствами.',
      source: 'scorecard_metric',
      sourceLabel: 'Метрика скоркарты',
    },
    calculationSources: [
      {
        code: 'required_links',
        label: 'Требуемые связи',
        value: 2,
        source: 'scorecard_metric',
        sourceLabel: 'Метрика скоркарты',
        confidence: 0.95,
      },
    ],
    relationCoverage: [
      { relationType: 'supports', label: 'Поддерживает', total: 1, supports: 1, partial: 0, missing: 0, coveragePercent: 100, status: 'pass' },
      { relationType: 'requires', label: 'Требует', total: 1, supports: 0, partial: 0, missing: 1, coveragePercent: 0, status: 'fail' },
    ],
    problemLinks: [
      {
        linkId: 'link-2',
        sourceRef: 'База политик',
        targetRef: 'req_8.1.2',
        relationType: 'requires',
        relationStatus: 'missing',
        impact: 'high',
        coveragePercent: 0,
        reason: 'missing_source',
        suggestedAction: 'Связать источник с объектом или отметить связь как нерелевантную.',
      },
    ],
    supportedCount: 1,
    requiredCount: 2,
    missingCount: 1,
    ambiguousCount: 0,
    supportedEvidence: [
      {
        linkId: 'link-1',
        objectId: 'doc_loan_policy_v3.2.pdf',
        label: 'doc_loan_policy_v3.2.pdf',
        subtitle: 'Страница 4.2',
        objectType: 'document',
        relationStatus: 'supports',
        relationLabel: 'Поддерживает',
        coveragePercent: 100,
        verified: true,
        metricCode: 'traceability_completeness',
        lastUpdated: '2026-05-12T08:51:00Z',
      },
    ],
    missingLinks: [
      {
        objectId: 'req_8.1.2',
        label: 'req_8.1.2',
        subtitle: 'Требование',
        objectType: 'requirement',
        relationStatus: 'missing',
        relationLabel: 'Нет доказательства',
        coveragePercent: 0,
        verified: false,
        metricCode: 'traceability_completeness',
      },
    ],
    ambiguities: [],
  },
  relatedObjects: [
    {
      linkId: 'link-1',
      objectId: 'doc_loan_policy_v3.2.pdf',
      objectLabel: 'doc_loan_policy_v3.2.pdf',
      objectSubtitle: 'Страница 4.2',
      objectType: 'document',
      source: 'RAG-поиск',
      metricCode: 'traceability_completeness',
      metricName: 'Полнота трассируемости',
      signalCode: 'citation_count',
      relationType: 'supports',
      relationStatus: 'supports',
      relationLabel: 'Поддерживает',
      coveragePercent: 100,
      required: true,
      verified: true,
      reviewerId: 'AK',
      reviewerNote: 'Использована для ответа',
      reviewerReason: 'source_confirmed',
      owner: 'Compliance',
      evidenceSource: 'stored_link_override',
      evidenceSourceLabel: 'Сохраненная связь',
      lastUpdated: '2026-05-12T08:51:00Z',
      metadata: {},
    },
    {
      linkId: 'link-2',
      objectId: 'req_8.1.2',
      objectLabel: 'req_8.1.2',
      objectSubtitle: 'Требование',
      objectType: 'requirement',
      source: 'База политик',
      metricCode: 'traceability_completeness',
      metricName: 'Полнота трассируемости',
      relationType: 'requires',
      relationStatus: 'missing',
      relationLabel: 'Нет доказательства',
      coveragePercent: 0,
      required: true,
      verified: false,
      reviewerNote: 'Нет ссылки',
      reviewerReason: 'missing_source',
      owner: 'Policy',
      evidenceSource: 'stored_link',
      evidenceSourceLabel: 'Сохраненная связь',
      lastUpdated: '2026-05-12T08:52:00Z',
      metadata: {},
    },
  ],
  inspector: {
    selectedTab: 'overview',
    evidence: [],
    missing: [],
    ambiguous: [],
    actions: [],
  },
  auditStatus: {
    status: 'verified',
    label: 'Проверено',
    lastReviewedAt: '2026-05-12T08:53:00Z',
    reviewerId: 'AK',
    reviewerName: 'AK',
    comment: 'Проверено',
    reviewerInputAvailable: true,
    reviewCoveragePercent: 50,
  },
  qualityMetrics: {
    totalLinks: 2,
    storedLinkCount: 1,
    computedLinkCount: 0,
    issueCount: 1,
    unresolvedIssueCount: 1,
    reviewCoveragePercent: 50,
    averageCoveragePercent: 50,
  },
  dataHealth: {
    status: 'warning',
    label: 'Есть предупреждения по данным',
    totalLinks: 2,
    storedLinks: 2,
    graphNodeCount: 4,
    graphEdgeCount: 2,
    orphanLinkCount: 0,
    linksWithoutMetricCount: 0,
    linksWithoutObjectRefCount: 0,
    linksWithoutSourceRefCount: 1,
    linksWithoutTargetRefCount: 0,
    staleLinkCount: 0,
    issues: [
      {
        code: 'links_without_source',
        label: 'Связи без исходного объекта',
        severity: 'info',
        count: 1,
        suggestedAction: 'Добавьте sourceRef/sourceType в metadata.',
      },
    ],
  },
  reviewHistory: [
    {
      eventId: 'audit-1',
      linkId: 'link-1',
      objectRef: 'doc_loan_policy_v3.2.pdf',
      metricCode: 'traceability_completeness',
      previousStatus: 'missing',
      newStatus: 'supports',
      actor: 'AK',
      reason: 'source_confirmed',
      createdAt: '2026-05-12T08:53:00Z',
    },
  ],
  deepLinks: [
    {
      code: 'run_review',
      label: 'Ревью запуска',
      description: 'Открыть карточку ручного ревью',
      path: '/agentops/runs/run-1/review',
      disabled: false,
    },
  ],
  pageMeta: {
    generatedAt: '2026-05-12T08:54:00Z',
    selectedMetricCode: 'traceability_completeness',
    relationStatus: 'all',
    objectType: 'all',
    offset: 0,
    limit: 25,
    returned: 2,
    total: 2,
    supportedCount: 1,
    partialCount: 0,
    missingCount: 1,
    ambiguousCount: 0,
    unverifiedCount: 0,
    artifactCount: 2,
    metricCount: 3,
    traceEventCount: 4,
    storedLinkCount: 1,
    computedLinkCount: 0,
    issueCount: 1,
    unresolvedIssueCount: 1,
    reviewCoveragePercent: 50,
    averageCoveragePercent: 50,
    serverFiltered: true,
  },
};

const mockPage = (search = '?runId=run-1') => {
  const navigate = vi.fn();
  const mutate = vi.fn();
  const bulkMutate = vi.fn();
  vi.mocked(useRouter).mockReturnValue({
    pathname: '/agentops/evidence-trace',
    search,
    sessionId: null,
    navigate,
  });
  vi.mocked(useEvidenceTrace).mockReturnValue({
    data: response,
    isLoading: false,
    isFetching: false,
    isError: false,
    error: null,
    refetch: vi.fn(),
  } as unknown as ReturnType<typeof useEvidenceTrace>);
  vi.mocked(useUpdateEvidenceLinkReview).mockReturnValue({
    mutate,
    isPending: false,
  } as unknown as ReturnType<typeof useUpdateEvidenceLinkReview>);
  vi.mocked(useBulkUpdateEvidenceLinkReview).mockReturnValue({
    mutate: bulkMutate,
    isPending: false,
  } as unknown as ReturnType<typeof useBulkUpdateEvidenceLinkReview>);
  return { navigate, mutate, bulkMutate };
};

describe('EvidenceTracePage', () => {
  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('отображает трассировку доказательств без элементов экспорта и импорта', () => {
    mockPage();

    render(<EvidenceTracePage />);

    expect(screen.getByRole('heading', { name: /Оценка: Кредитный ассистент/i })).toBeTruthy();
    expect(screen.getAllByText('Завершено').length).toBeGreaterThan(0);
    expect(screen.getByText('Граф связей доказательств')).toBeTruthy();
    expect(screen.getByText('Покрытие по типам связей')).toBeTruthy();
    expect(screen.getByText('Слабые и отсутствующие связи')).toBeTruthy();
    expect(screen.getAllByText('Полнота трассируемости').length).toBeGreaterThan(0);
    expect(screen.getAllByText('doc_loan_policy_v3.2.pdf').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Метрика скоркарты').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Сохраненная связь').length).toBeGreaterThan(0);
    expect(screen.getByText('История ревью')).toBeTruthy();
    expect(screen.getByText('Ревью запуска')).toBeTruthy();
    expect(screen.queryByText(/Export|Import|Download|Upload|Экспорт|Импорт|Скачать|Загрузить/i)).toBeNull();
  });

  it('отрисовывает узлы графа по колонкам и выбранный путь', () => {
    mockPage('?runId=run-1&selectedEvidenceId=link-2&graphMode=path');

    render(<EvidenceTracePage />);

    expect(screen.getAllByText('RUN-1').length).toBeGreaterThan(0);
    expect(screen.getAllByText('req_8.1.2').length).toBeGreaterThan(0);
    expect(screen.getAllByText('doc_loan_policy_v3.2.pdf').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Полнота трассируемости').length).toBeGreaterThan(0);
  });

  it('показывает счетчики и формулу выбранной метрики в правой панели', () => {
    mockPage();

    render(<EvidenceTracePage />);

    expect(screen.getByText(/142 \/ 172/)).toBeTruthy();
    expect(screen.getAllByText('82,4').length).toBeGreaterThan(0);
    expect(screen.getByText('1 / 0 / 0 из 1')).toBeTruthy();
    expect(screen.getByText('0 / 0 / 1 из 1')).toBeTruthy();
    expect(screen.getAllByText('req_8.1.2').length).toBeGreaterThan(0);
  });

  it('keeps the inline inspector nonmodal and clears the selected evidence on close', async () => {
    const user = userEvent.setup();
    const { navigate } = mockPage('?runId=run-1&selectedEvidenceId=link-2');

    render(<EvidenceTracePage />);

    const inspector = screen.getByRole('complementary', {
      name: 'Инспектор доказательств',
    });
    expect(inspector.getAttribute('data-inline')).toBe('true');
    expect(document.querySelector('[data-details-drawer-backdrop="true"]')).toBeNull();
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(false);
    expect(within(inspector).getByText('Покрытие по типам связей')).toBeTruthy();

    await user.click(within(inspector).getByRole('button', { name: 'Закрыть выбор' }));

    const navigatedPath = navigate.mock.calls.at(-1)?.[0];
    expect(navigatedPath).toContain('/agentops/evidence-trace');
    expect(navigatedPath).not.toContain('selectedEvidenceId=');
    expect(screen.getByRole('complementary', {
      name: 'Инспектор доказательств',
    })).toBeTruthy();
  });

  it('обновляет выбранное доказательство при клике по проблемной связи', async () => {
    const user = userEvent.setup();
    const { navigate } = mockPage();

    render(<EvidenceTracePage />);

    const problemButton = screen.getAllByRole('button')
      .find((button) => button.textContent?.includes('req_8.1.2') && button.textContent?.includes('Высокое'));

    expect(problemButton).toBeTruthy();
    await user.click(problemButton!);

    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('selectedEvidenceId=link-2'));
  });

  it('обновляет URL при изменении фильтра статуса связи', async () => {
    const user = userEvent.setup();
    const { navigate } = mockPage();

    render(<EvidenceTracePage />);

    await user.selectOptions(screen.getByDisplayValue('Все связи'), 'missing');

    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('relationStatus=missing'));
  });

  it('применяет фильтры графа при выборе стадии исходных доказательств', async () => {
    const user = userEvent.setup();
    const { navigate } = mockPage();

    render(<EvidenceTracePage />);

    await user.click(screen.getByRole('button', { name: /Исходные доказательства 2/i }));

    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('objectType=document'));
  });

  it('отправляет статус ревьюера для выбранной связи доказательства', async () => {
    const user = userEvent.setup();
    const { mutate } = mockPage();

    render(<EvidenceTracePage />);

    await user.click(screen.getByRole('button', { name: 'Проверено' }));

    expect(mutate).toHaveBeenCalledWith(
      expect.objectContaining({
        runId: 'run-1',
        linkId: 'link-1',
        payload: expect.objectContaining({
          relationStatus: 'supports',
          verified: true,
          reviewerReason: 'source_confirmed',
          owner: 'Compliance',
        }),
      }),
      expect.any(Object)
    );
  });

  it('показывает диагностику данных и переключает режим графа на путь', async () => {
    const user = userEvent.setup();
    const { navigate } = mockPage('?runId=run-1&selectedEvidenceId=link-2');

    render(<EvidenceTracePage />);

    expect(screen.getByText('Здоровье данных')).toBeTruthy();
    expect(screen.getByText(/Связи без исходного объекта/i)).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Путь' }));

    expect(navigate).toHaveBeenCalledWith(expect.stringContaining('graphMode=path'));
  });

  it('отправляет массовое ревью проблемных связей', async () => {
    const user = userEvent.setup();
    const { bulkMutate } = mockPage();

    render(<EvidenceTracePage />);

    await user.click(screen.getByRole('button', { name: /Проверить проблемы/i }));

    expect(bulkMutate).not.toHaveBeenCalled();
    await user.click(screen.getByRole('button', { name: /Подтвердить массовое ревью/i }));

    expect(bulkMutate).toHaveBeenCalledWith(
      expect.objectContaining({
        runId: 'run-1',
        payload: expect.objectContaining({
          linkIds: ['link-2'],
          relationStatus: 'supports',
          verified: true,
        }),
      }),
      expect.any(Object)
    );
  });
});
