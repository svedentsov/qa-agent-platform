import React from 'react';
import type {
  PushEvaluatorQualityOperationalPointV1,
  PushEvaluatorQualityMetricCodeV1,
  PushEvaluatorQualityTimelinePointV1,
  PushEvaluatorQualityTruthPointV1,
} from './pushEvaluatorQualityApiContract.generated';
import {
  formatPushEvaluatorQualityDateTime,
  formatPushEvaluatorQualityMetric,
  PUSH_EVALUATOR_QUALITY_METRIC_LABELS,
  pushEvaluatorQualityHumanVerdictLabel,
  pushEvaluatorQualityRecommendationLabel,
  pushEvaluatorQualityRecommendationTone,
} from './pushEvaluatorQualityPresentation';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { PushStatusBadge } from './PushQualityPlatformUi';
import styles from './PushEvaluatorTimeline.module.css';

export interface PushEvaluatorTimelineProps {
  evaluatorCode: string;
  projectId: string;
  fixtureScenario?: string;
  contextQuery?: string;
  metric?: PushEvaluatorQualityMetricCodeV1;
  selectedOperationalRunId?: string;
  points: PushEvaluatorQualityTimelinePointV1[];
}

const percent = (value: number | null): string => value == null
  ? '—'
  : new Intl.NumberFormat('ru-RU', {
    style: 'percent',
    maximumFractionDigits: 1,
  }).format(value);

const technicalTone = (state: string) => ({
  HEALTHY: 'success',
  WARNING: 'warning',
  BLOCKED: 'danger',
  UNKNOWN: 'neutral',
}[state] as 'success' | 'warning' | 'danger' | 'neutral');

const groupBySegment = <T extends { comparabilitySegmentId: string }>(
  points: T[],
): Array<{ segmentId: string; points: T[] }> => {
  const groups = new Map<string, T[]>();
  points.forEach(point => {
    const current = groups.get(point.comparabilitySegmentId) ?? [];
    current.push(point);
    groups.set(point.comparabilitySegmentId, current);
  });
  return [...groups.entries()].map(([segmentId, segmentPoints]) => ({
    segmentId,
    points: segmentPoints,
  }));
};

export const PushEvaluatorTimeline: React.FC<PushEvaluatorTimelineProps> = ({
  evaluatorCode,
  contextQuery,
  fixtureScenario,
  metric = 'F1',
  points,
  projectId,
  selectedOperationalRunId,
}) => {
  const operational = points.filter(
    (point): point is PushEvaluatorQualityOperationalPointV1 => (
      point.pointKind === 'OPERATIONAL' && point.comparable
    ),
  );
  const truth = points.filter(
    (point): point is PushEvaluatorQualityTruthPointV1 => (
      point.pointKind === 'TRUTH_BASED_QUALITY' && point.comparable
    ),
  );
  const operationalSegments = groupBySegment(operational);
  const truthSegments = groupBySegment(truth);
  const excludedCount = points.length - operational.length - truth.length;

  return (
    <section className={styles.section} aria-labelledby="quality-timeline-title">
      <div className={styles.sectionHeading}>
        <div>
          <h2 id="quality-timeline-title">Сопоставимая динамика</h2>
          <p>
            Операционные сигналы и качество по ручной разметке разделены:
            они отвечают на разные вопросы и не образуют общий delta.
          </p>
        </div>
      </div>
      {excludedCount > 0 && (
        <p className={styles.excludedNotice} role="status">
          Несопоставимые точки скрыты: {excludedCount}. Они доступны только в
          evidence конкретного запуска или comparison.
        </p>
      )}
      <div className={styles.lanes}>
        <section className={styles.lane} aria-labelledby="operational-timeline-title">
          <header>
            <h3 id="operational-timeline-title">Операционные запуски</h3>
            <span>Без oracle-метрик</span>
          </header>
          {operationalSegments.length === 0 ? (
            <p className={styles.empty}>За выбранный период запусков нет.</p>
          ) : (
            <div className={styles.segments}>
              {operationalSegments.map((segment, index) => (
                <section className={styles.segment} key={segment.segmentId}>
                  <header className={styles.segmentHeader}>
                    <h4>Сегмент {index + 1}</h4>
                    <code>{segment.segmentId}</code>
                  </header>
                  <div className={styles.tableScroll}>
                    <table>
                      <thead>
                        <tr>
                          <th>Запуск</th>
                          <th>Score</th>
                          <th>Coverage</th>
                          <th>Состояние</th>
                        </tr>
                      </thead>
                      <tbody>
                        {segment.points.map(point => (
                          <tr
                            key={point.operationalRunId}
                            data-selected={point.operationalRunId === selectedOperationalRunId}
                            aria-current={point.operationalRunId === selectedOperationalRunId
                              ? 'true'
                              : undefined}
                          >
                            <td>
                              <span>{formatPushEvaluatorQualityDateTime(point.occurredAt)}</span>
                              <code>{point.operationalRunId.slice(0, 8)}</code>
                              {point.operationalRunId === selectedOperationalRunId && (
                                <em className={styles.selectedRun}>Выбран в Matrix</em>
                              )}
                            </td>
                            <td>{percent(point.score)}</td>
                            <td>{percent(point.coverage)}</td>
                            <td>
                              <PushStatusBadge tone={technicalTone(point.technicalState)}>
                                {point.technicalState === 'HEALTHY' ? 'Здорово'
                                  : point.technicalState === 'BLOCKED' ? 'Блок'
                                    : point.technicalState === 'WARNING' ? 'Риск' : 'Нет данных'}
                              </PushStatusBadge>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </section>
              ))}
            </div>
          )}
        </section>
        <section className={styles.lane} aria-labelledby="truth-timeline-title">
          <header>
            <h3 id="truth-timeline-title">Качество по разметке</h3>
            <span>Эталонные данные + рабочая версия</span>
          </header>
          {truthSegments.length === 0 ? (
            <p className={styles.empty}>Approval-grade сравнений ещё нет.</p>
          ) : (
            <div className={styles.segments}>
              {truthSegments.map((segment, index) => (
                <section className={styles.segment} key={segment.segmentId}>
                  <header className={styles.segmentHeader}>
                    <h4>Сегмент {index + 1}</h4>
                    <code>{segment.segmentId}</code>
                  </header>
                  <ol className={styles.truthList}>
                    {segment.points.map(point => {
                      const selectedMetric = point.metrics.find(item => item.code === metric);
                      const query = new URLSearchParams(contextQuery);
                      query.set('projectId', projectId);
                      if (fixtureScenario) query.set('fixtureScenario', fixtureScenario);
                      const href = `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(evaluatorCode)}`
                        + `/quality-comparisons/${encodeURIComponent(point.comparisonId)}?${query}`;
                      return (
                        <li key={point.comparisonId}>
                          <div className={styles.truthHeader}>
                            <PushQualityNavigationLink href={href}>
                              {formatPushEvaluatorQualityDateTime(point.occurredAt)}
                            </PushQualityNavigationLink>
                            <PushStatusBadge tone={pushEvaluatorQualityRecommendationTone(point.recommendation)}>
                              {pushEvaluatorQualityRecommendationLabel(point.recommendation)}
                            </PushStatusBadge>
                          </div>
                          <dl>
                            <div>
                              <dt>{PUSH_EVALUATOR_QUALITY_METRIC_LABELS[metric]} кандидата</dt>
                              <dd>{formatPushEvaluatorQualityMetric(selectedMetric)}</dd>
                            </div>
                            <div><dt>Источники</dt><dd>{point.sourceRevisions.length}</dd></div>
                            <div>
                              <dt>Вердикт</dt>
                              <dd>{point.humanDecision
                                ? pushEvaluatorQualityHumanVerdictLabel(point.humanDecision.verdict)
                                : 'Не вынесен'}</dd>
                            </div>
                          </dl>
                        </li>
                      );
                    })}
                  </ol>
                </section>
              ))}
            </div>
          )}
        </section>
      </div>
    </section>
  );
};

export default PushEvaluatorTimeline;
