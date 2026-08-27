import { FlaskConical } from 'lucide-react';
import React from 'react';
import {
  PUSH_EVALUATOR_QUALITY_FIXTURE_SCENARIOS,
  PUSH_EVALUATOR_QUALITY_FIXTURE_SCENARIO_LABELS,
  PUSH_EVALUATOR_QUALITY_FIXTURE_VERSION,
  type PushEvaluatorQualityFixtureScenario,
} from './pushEvaluatorQualityContractFixtures';
import {
  PushFeedbackBanner,
  PushSelect,
} from './PushQualityPlatformUi';
import styles from './PushEvaluatorQualityFixtureBanner.module.css';

export interface PushEvaluatorQualityFixtureBannerProps {
  scenario: PushEvaluatorQualityFixtureScenario;
  onScenarioChange: (scenario: PushEvaluatorQualityFixtureScenario) => void;
}

export const PushEvaluatorQualityFixtureBanner: React.FC<
PushEvaluatorQualityFixtureBannerProps
> = ({ scenario, onScenarioChange }) => (
  <PushFeedbackBanner
    intent="info"
    className={styles.banner}
    data-push-evaluator-quality-fixture-banner
  >
    <div className={styles.content}>
      <div className={styles.message}>
        <FlaskConical size={16} aria-hidden="true" />
        <strong>Тестовый контур · данные fixtures · действия не сохраняются</strong>
        <span>{PUSH_EVALUATOR_QUALITY_FIXTURE_VERSION}</span>
      </div>
      <label className={styles.selector}>
        <span>Сценарий</span>
        <PushSelect
          size="small"
          value={scenario}
          aria-label="Тестовый сценарий качества проверки"
          onChange={(_, data) => onScenarioChange(
            data.value as PushEvaluatorQualityFixtureScenario,
          )}
        >
          {PUSH_EVALUATOR_QUALITY_FIXTURE_SCENARIOS.map(value => (
            <option key={value} value={value}>
              {PUSH_EVALUATOR_QUALITY_FIXTURE_SCENARIO_LABELS[value]}
            </option>
          ))}
        </PushSelect>
      </label>
    </div>
  </PushFeedbackBanner>
);

export default PushEvaluatorQualityFixtureBanner;
