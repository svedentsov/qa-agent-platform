import { screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import {
  completed,
  getPushApi,
  project,
  renderPage,
  sourceRowsPage,
} from './PushQualityPage.testHarness';

const pushApi = getPushApi();

describe('PushQualityPage numeric score explanation', () => {
  it('shows group contributions and incomplete coverage without zero', async () => {
    vi.mocked(pushApi.getPushScoreExplanation).mockResolvedValue({
      contractVersion: 'push-score-explanation-v2',
      runId: completed.runId,
      projectId: project.id,
      runStatus: 'COMPLETED',
      totalScore: 68.5,
      recomputedTotalScore: 68.5,
      totalsMatch: true,
      verdict: 'REVIEW',
      formulaCode: 'push-weighted-group-score-v1',
      roundingScale: 3,
      roundingMode: 'HALF_UP',
      scoreSum: 68.5,
      includedRowCount: 1,
      excludedRowCount: 0,
      totalRowCount: 2,
      partialFailureCount: 1,
      minimumRowScore: 68.5,
      maximumRowScore: 68.5,
      verdicts: [{ verdict: 'REVIEW', rowCount: 2 }],
      dimensions: [],
      scoreDefinitionVersion: 'push-profile-score-formula-v2',
      thresholdVersion: 'profile-display-bands-v2',
      hardGatePolicyVersion: 'push-hard-gate-policy-v1',
      versionsConsistent: true,
      semanticUsage: {
        attemptCount: 2,
        completedAttemptCount: 1,
        inputTokens: 80_000,
        outputTokens: 20_000,
        latencyMillis: 300,
      },
      llmTraceAccess: true,
      numericScore: {
        breakdownVersion: 'push-numeric-score-breakdown-v1',
        formulaSchemaVersion: 'push-profile-score-formula-v2',
        formulaSnapshotVersion: 'push-profile-score-formula-snapshot-v1',
        engineVersion: 'push-weighted-group-score-v1',
        formulaDigest: 'd'.repeat(64),
        scoreState: 'INCOMPLETE',
        score: 0.685,
        displayScore: 68.5,
        coverage: 0.75,
        expectedWeight: 2,
        applicableWeight: 2,
        completedWeight: 1.5,
        failedWeight: 0.5,
        notApplicableWeight: 0,
        bandCode: null,
        missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
        minimumCoverage: 0.9,
        totalRowCount: 2,
        scoredRowCount: 1,
        incompleteRowCount: 1,
        unavailableRowCount: 0,
        groups: [{
          groupId: 'CONTENT',
          label: 'Качество содержания',
          configuredWeightPercent: 100,
          effectiveWeight: 1,
          score: 0.685,
          displayScore: 68.5,
          weightedContribution: 0.685,
          coverage: 0.75,
          applicableWeight: 2,
          completedWeight: 1.5,
          failedWeight: 0.5,
          notApplicableWeight: 0,
          scoredRowCount: 1,
        }],
      },
    });
    vi.mocked(pushApi.getPushEvaluationStatus).mockResolvedValue(completed);
    vi.mocked(pushApi.getPushEvaluationRows).mockResolvedValue(sourceRowsPage);
    renderPage(completed.runId);

    expect(await screen.findByText('75%')).toBeTruthy();
    expect(screen.getByText('Строк с оценкой').nextElementSibling?.textContent)
      .toBe('1');
    expect(screen.getByText('Покрытие расчёта')).toBeTruthy();
    expect(screen.getByText('Качество содержания')).toBeTruthy();
    expect(screen.getByText('68,5 / 100')).toBeTruthy();
    expect(screen.getByText(
      /технически незавершённых проверок.*не означает низкое качество текста/i,
    )).toBeTruthy();
    expect(screen.getByText('push-weighted-group-score-v1')).toBeTruthy();
    expect(screen.getByText('EXCLUDE_WITH_COVERAGE')).toBeTruthy();
    expect(screen.getAllByText('80.00K').length).toBeGreaterThan(0);
    expect(screen.getAllByText('20.00K').length).toBeGreaterThan(0);
    expect(screen.getAllByTitle(/Токены: 80\.00K/).length)
      .toBeGreaterThan(0);
  });
});
