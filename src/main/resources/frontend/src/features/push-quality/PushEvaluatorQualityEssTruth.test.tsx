import { cleanup, screen } from '@testing-library/react';
import { afterEach, describe, expect, it } from 'vitest';
import {
  PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID,
  PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE,
  PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
} from './pushEvaluatorQualityContractFixtures';
import { ContractFixtureClient } from './pushEvaluatorQualityFixtureClient';
import { PushEvaluatorQualityComparisonWorkspace } from './PushEvaluatorQualityComparisonWorkspace';
import { renderPushQualityTest } from './pushQualityTestHarness';

afterEach(() => {
  cleanup();
  window.history.replaceState({}, '', '/');
});

describe('evaluator-quality ESS presentation', () => {
  it('labels and formats the statistically authoritative PSU design ESS', async () => {
    window.history.replaceState({}, '',
      `/ai-agent-testing/push-quality/evaluators/${PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}`
      + `/quality-comparisons/${PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID}`
      + `?projectId=${PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID}`,
    );

    renderPushQualityTest(
      <PushEvaluatorQualityComparisonWorkspace
        evaluatorCode={PUSH_EVALUATOR_QUALITY_FIXTURE_EVALUATOR_CODE}
        comparisonId={PUSH_EVALUATOR_QUALITY_FIXTURE_COMPARISON_ID}
        runtime={{
          earlyUiEnabled: true,
          fixtureMode: true,
          fixtureScenario: 'normal-pair',
          source: 'LOCAL_TEST',
        }}
        client={new ContractFixtureClient('normal-pair')}
      />,
    );

    expect(await screen.findByRole('heading', { name: 'Готовность к сравнению' })).toBeTruthy();
    const labels = screen.getAllByText('ESS по дизайну (PSU)');
    expect(labels).toHaveLength(2);
    expect(labels[0]?.getAttribute('title')).toBe(
      'Эффективное число первичных единиц выборки с учётом страт и весов',
    );
    expect(screen.getByText('274,6')).toBeTruthy();
  });
});
