import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useCitationAudit, useReviewCitationClaim } from '../hooks/useAgentOpsGovernanceQueries';
import type { CitationAuditResponse } from '../types';
import { CitationAuditPage } from './CitationAuditPage';

vi.mock('../hooks/useAgentOpsGovernanceQueries', () => ({
  useCitationAudit: vi.fn(),
  useReviewCitationClaim: vi.fn(),
}));

const baseResponse: CitationAuditResponse = {
  header: {
    title: 'Аудит цитирований и обоснованности',
    subtitle: 'Аудит утверждений в RAG-ответах',
    periodLabel: '19.05.2026 - 25.05.2026',
    updatedAt: '2026-05-25T10:00:00Z',
    dataFreshnessStatus: 'fresh',
    totalAnswers: 2,
    totalClaims: 2,
    modelName: 'gpt-4o',
    environment: 'stage',
  },
  filters: {
    answerOptions: [
      { value: 'all', label: 'Все ответы', count: 2 },
      { value: 'with_claims', label: 'С утверждениями', count: 2 },
    ],
    statusOptions: [
      { value: 'all', label: 'Все', count: 2 },
      { value: 'supported', label: 'Поддержано', count: 1 },
      { value: 'partial', label: 'Частично', count: 1 },
    ],
    reviewerOptions: [
      { value: 'all', label: 'Все', count: 2 },
      { value: 'qa.lead', label: 'qa.lead', count: 1 },
    ],
    environmentOptions: [
      { value: 'all', label: 'Все', count: 2 },
      { value: 'stage', label: 'stage', count: 2 },
    ],
    modelOptions: [
      { value: 'all', label: 'Все', count: 2 },
      { value: 'gpt-4o', label: 'gpt-4o', count: 2 },
    ],
    selected: {
      environment: 'stage',
      status: 'all',
      reviewerId: 'all',
      offset: 0,
      limit: 20,
      sort: 'risk_desc',
    },
  },
  scenarioTabs: [
    { code: 'all', label: 'Все сценарии', answerCount: 2, claimCount: 2, status: 'active', active: true, iconKey: 'file-search' },
    { code: 'policy_lookup', label: 'Поиск по политике', answerCount: 2, claimCount: 2, status: 'idle', active: false, iconKey: 'shield' },
  ],
  kpis: [
    { code: 'citation_coverage', label: 'Покрытие цитированием', value: 92, unit: '%', direction: 'higher', quality: 'good' },
    { code: 'unsupported_claim_rate', label: 'Доля неподтвержденных утверждений', value: 0, unit: '%', direction: 'lower', quality: 'good' },
  ],
  claimTable: {
    columns: [
      { key: 'claimText', label: 'Утверждение', width: '220px' },
      { key: 'sourceDocument', label: 'Документ-источник', width: '180px' },
    ],
    rows: [
      {
        index: 1,
        linkId: 'link-1',
        runId: 'run-1',
        claimText: 'Пароли сотрудников должны быть не короче 12 символов.',
        sourceDocument: 'Политика ИБ v3.2',
        sourceType: 'PDF',
        sourcePage: 'стр. 14',
        citationSpan: 'Пароли должны содержать не менее 12 символов.',
        citationCoverage: 98,
        supportStrength: 'Сильная',
        conflictRisk: 'Низкий',
        freshnessLabel: '2 дн. назад',
        freshnessDays: 2,
        reviewerDecision: 'Поддержано',
        decisionReason: 'Утверждение достаточно покрыто источником.',
        confidencePercent: 96,
        hallucinationRiskPercent: 4,
        riskLevel: 'low',
        suggestedAction: 'Можно принять.',
        selected: true,
        tone: 'supported',
      },
      {
        index: 2,
        linkId: 'link-2',
        runId: 'run-2',
        claimText: 'MFA обязательна для production-систем.',
        sourceDocument: 'Политика доступа v2.1',
        sourceType: 'DOCS',
        sourcePage: 'стр. 7',
        citationSpan: 'Многофакторная аутентификация обязательна для production.',
        citationCoverage: 76,
        supportStrength: 'Умеренная',
        conflictRisk: 'Средний',
        freshnessLabel: '5 дн. назад',
        freshnessDays: 5,
        reviewerDecision: 'Частично',
        decisionReason: 'Найдена частичная поддержка.',
        confidencePercent: 68,
        hallucinationRiskPercent: 28,
        riskLevel: 'medium',
        suggestedAction: 'Уточнить формулировку.',
        selected: false,
        tone: 'partial',
      },
    ],
    pagination: { offset: 0, limit: 20, returned: 2, total: 2, hasMore: false },
    legend: [
      { code: 'supported', label: 'Поддержано', tone: 'success' },
      { code: 'partial', label: 'Частично', tone: 'warning' },
    ],
  },
  selectedClaim: {
    positionLabel: '1 из 2',
    claim: {
      index: 1,
      linkId: 'link-1',
      runId: 'run-1',
      claimText: 'Пароли сотрудников должны быть не короче 12 символов.',
      sourceDocument: 'Политика ИБ v3.2',
      citationSpan: 'Пароли должны содержать не менее 12 символов.',
      citationCoverage: 98,
      reviewerDecision: 'Поддержано',
      decisionReason: 'Утверждение достаточно покрыто источником.',
      confidencePercent: 96,
      hallucinationRiskPercent: 4,
      riskLevel: 'low',
      suggestedAction: 'Можно принять.',
      selected: true,
      tone: 'supported',
    },
    answerFragment: 'Пароли сотрудников должны быть не короче 12 символов.',
    primaryCitation: {
      documentTitle: 'Политика ИБ v3.2',
      documentType: 'PDF',
      page: 'стр. 14',
      text: 'Пароли должны содержать не менее 12 символов.',
      coveragePercent: 98,
      sourceRole: 'Основной источник',
      diagnostics: {
        sourcePath: 'Политика ИБ v3.2 -> стр. 14 -> chunk-1',
        authorityLevel: 'high',
        version: '3.2',
        freshnessStatus: 'fresh',
        conflictReason: 'Явных конфликтов нет.',
      },
      highlightTerms: ['пароли', 'символов'],
      primary: true,
    },
    additionalSources: [],
    relatedDocuments: [],
    unsupportedParts: [],
    qualityImpact: {
      coverageContribution: 3.9,
      supportContribution: 2,
      conflictContribution: 0.4,
      freshnessContribution: 0.6,
      totalContribution: 6.9,
    },
    reviewer: {
      decision: 'Поддержано',
      reviewerId: 'qa.lead',
      reviewerName: 'qa.lead',
      reviewedAt: '2026-05-25T10:00:00Z',
      note: 'ok',
      history: [],
    },
    assessment: {
      decisionCode: 'supported',
      decisionLabel: 'Поддержано',
      confidencePercent: 96,
      hallucinationRiskPercent: 4,
      riskLevel: 'low',
      coverageReason: 'Цитата покрывает ключевые термины.',
      supportReason: 'Связь доказательства поддерживает утверждение.',
      conflictReason: 'Явных конфликтов нет.',
      freshnessReason: 'Источник свежий.',
      suggestedAction: 'Можно принять.',
      gateStatus: 'passed',
    },
    quickActions: [
      { code: 'supported', label: 'Поддержано', relationStatus: 'supports', verified: true, reasonTemplate: 'ok' },
      { code: 'unsupported', label: 'Не поддержано', relationStatus: 'missing', verified: false, reasonTemplate: 'missing' },
    ],
    conflictSources: [],
  },
  scoreSummary: {
    score: 91,
    label: 'Хорошо',
    quality: 'good',
    maxScore: 100,
    qualityGateStatus: 'passed',
    qualityGateReason: 'Гейт пройден.',
    contributions: [
      { code: 'coverage', label: 'Покрытие цитированием', value: 92, unit: '%', tone: 'info' },
    ],
  },
  pageMeta: {
    generatedAt: '2026-05-25T10:00:00Z',
    selectedClaimId: 'link-1',
    supportedCount: 1,
    partialCount: 1,
    unsupportedCount: 0,
    contradictedCount: 0,
    unverifiedCount: 0,
    problemCount: 1,
    waitingReviewCount: 0,
    staleSourceCount: 0,
    warnings: [],
    topProblemSources: [],
  },
};

const emptyResponse: CitationAuditResponse = {
  ...baseResponse,
  header: { ...baseResponse.header, totalAnswers: 1, totalClaims: 0, dataFreshnessStatus: 'empty' },
  claimTable: {
    ...baseResponse.claimTable,
    rows: [],
    pagination: { offset: 0, limit: 20, returned: 0, total: 0, hasMore: false },
  },
  selectedClaim: null,
  pageMeta: {
    ...baseResponse.pageMeta,
    selectedClaimId: null,
    supportedCount: 0,
    partialCount: 0,
    warnings: ['Для найденных прогонов пока нет связей доказательств на уровне утверждений.'],
  },
};

const mockCitationAudit = vi.mocked(useCitationAudit);
const mockReviewCitationClaim = vi.mocked(useReviewCitationClaim);
const mutate = vi.fn();

describe('CitationAuditPage', () => {
  beforeEach(() => {
    window.history.pushState(null, '', '/agentops/citation-audit?start=2026-05-19&end=2026-05-25');
    mockCitationAudit.mockReturnValue({
      data: baseResponse,
      isLoading: false,
      isError: false,
    } as ReturnType<typeof useCitationAudit>);
    mockReviewCitationClaim.mockReturnValue({
      mutate,
      isPending: false,
    } as unknown as ReturnType<typeof useReviewCitationClaim>);
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it('renders real audit data and sends review without hardcoded reviewer id', async () => {
    const user = userEvent.setup();

    render(<CitationAuditPage />);

    expect(screen.getByRole('heading', { name: 'Аудит цитирований и обоснованности' })).toBeTruthy();
    expect(screen.getByText('2 утверждений')).toBeTruthy();
    expect(screen.getAllByText('Пароли сотрудников должны быть не короче 12 символов.').length).toBeGreaterThan(0);
    expect(screen.getByText('MFA обязательна для production-систем.')).toBeTruthy();
    expect(screen.getByText('Покрытие цитированием')).toBeTruthy();

    await user.type(screen.getByPlaceholderText('Поиск по утверждению, источнику или цитате'), 'MFA');

    await waitFor(() => {
      expect(mockCitationAudit).toHaveBeenLastCalledWith(expect.objectContaining({ query: 'MFA' }));
    });

    await user.click(screen.getByText('MFA обязательна для production-систем.'));

    await waitFor(() => {
      expect(mockCitationAudit).toHaveBeenLastCalledWith(expect.objectContaining({ selectedClaimId: 'link-2' }));
    });

    const firstClaimRow = screen.getAllByText('Пароли сотрудников должны быть не короче 12 символов.')[0].closest('tr');
    expect(firstClaimRow).toBeTruthy();
    await user.selectOptions(within(firstClaimRow as HTMLTableRowElement).getByRole('combobox'), 'unsupported');

    expect(mutate).toHaveBeenCalledWith(expect.objectContaining({
      linkId: 'link-1',
      payload: expect.objectContaining({
        relationStatus: 'missing',
        verified: true,
        coveragePercent: 98,
        metadata: expect.objectContaining({
          reviewerSource: 'citation_audit_page',
          reviewerDecision: 'unsupported',
        }),
      }),
    }));
    expect(mutate.mock.calls[0][0].payload).not.toHaveProperty('reviewerId');
  });

  it('shows honest empty state when there are no claim-level links', () => {
    mockCitationAudit.mockReturnValue({
      data: emptyResponse,
      isLoading: false,
      isError: false,
    } as ReturnType<typeof useCitationAudit>);

    render(<CitationAuditPage />);

    expect(screen.getByText('0 утверждений')).toBeTruthy();
    expect(screen.getByText('Нет строк с утверждениями для выбранных фильтров')).toBeTruthy();
    expect(screen.getByText('Для найденных прогонов пока нет связей доказательств на уровне утверждений.')).toBeTruthy();
    expect(screen.queryByText('Пароли сотрудников должны быть не короче 12 символов.')).toBeNull();
  });
});
