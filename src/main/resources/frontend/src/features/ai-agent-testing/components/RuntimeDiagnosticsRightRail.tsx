import React from 'react';
import { Button } from '../../../components';
import { cspClassName } from '../../../security/cspDynamicStyles';
import {
  ExternalLink,
  GitCompare,
  RotateCcw,
  Search,
} from 'lucide-react';
import type {
  RuntimeDiagnosticsAction,
  RuntimeDiagnosticsActionableRecommendation,
  RuntimeDiagnosticsDiagnosticInsight,
  RuntimeDiagnosticsEventFilter,
  RuntimeDiagnosticsResponse,
  RuntimeDiagnosticsTriggeredRule,
} from '../types';
import styles from '../AIAgentTestingRuntimeDiagnosticsPage.module.css';
import { hasEventFilter } from './runtimeDiagnosticsState';
import {
  formatDate,
  numberValue,
  statusIcon,
  toneClass,
} from './runtimeDiagnosticsUi';

const RulesList: React.FC<{ rules: RuntimeDiagnosticsTriggeredRule[] }> = ({ rules }) => (
  <div className={styles.rulesList}>
    {rules.length ? rules.map((rule) => (
      <div key={`${rule.code}-${rule.name}`} className={styles.ruleRow}>
        <span className={styles.mono}>{rule.code}</span>
        <span title={rule.name}>{rule.name}</span>
        {statusIcon(rule.tone)}
      </div>
    )) : <div className={styles.emptyInline}>Правила не срабатывали.</div>}
  </div>
);

const InsightCard: React.FC<{
  insight: RuntimeDiagnosticsDiagnosticInsight;
  onOpenPath: (path?: string | null) => void;
}> = ({ insight, onOpenPath }) => (
  <article className={`${styles.insightCard} ${toneClass(insight.tone)}`}>
    <div>
      <strong>{insight.title}</strong>
      <p>{insight.summary || 'Описание пока не передано источником диагностики.'}</p>
      <span>{[insight.source, insight.confidence].filter(Boolean).join(' · ')}</span>
    </div>
    {insight.actionPath ? (
      <Button type="button" className={styles.iconButton} onClick={() => onOpenPath(insight.actionPath)} aria-label={`Открыть ${insight.title}`}>
        <ExternalLink size={15} />
      </Button>
    ) : null}
  </article>
);

const RecommendationRow: React.FC<{
  recommendation: RuntimeDiagnosticsActionableRecommendation;
  onApplyFilter: (filter?: RuntimeDiagnosticsEventFilter | null) => void;
  onOpenPath: (path?: string | null) => void;
}> = ({ recommendation, onApplyFilter, onOpenPath }) => (
  <article className={styles.recommendationRow}>
    <div>
      <strong>{recommendation.title}</strong>
      <p>{recommendation.description || 'Рекомендация сформирована по диагностическим сигналам запуска.'}</p>
      <span className={toneClass(recommendation.tone)}>
        {recommendation.priority || 'medium'}{recommendation.expectedImpact ? ` · эффект ${recommendation.expectedImpact}` : ''}
      </span>
    </div>
    <div className={styles.rowActions}>
      {hasEventFilter(recommendation.eventFilter) ? (
        <Button type="button" className={styles.iconButton} onClick={() => onApplyFilter(recommendation.eventFilter)} aria-label="Показать связанные события">
          <Search size={15} />
        </Button>
      ) : null}
      {recommendation.actionPath ? (
        <Button type="button" className={styles.iconButton} onClick={() => onOpenPath(recommendation.actionPath)} aria-label="Открыть контекст рекомендации">
          <ExternalLink size={15} />
        </Button>
      ) : null}
    </div>
  </article>
);

export const RightRail: React.FC<{
  diagnostics: RuntimeDiagnosticsResponse;
  onAction: (action: RuntimeDiagnosticsAction) => void;
  onApplyFilter: (filter?: RuntimeDiagnosticsEventFilter | null) => void;
  onOpenPath: (path?: string | null) => void;
  actionPending: boolean;
}> = ({ diagnostics, onAction, onApplyFilter, onOpenPath, actionPending }) => {
  const rail = diagnostics.rightRail;
  const score = rail.qualityScore;
  const scorePercent = Math.max(0, Math.min(100, numberValue(score.value)));
  const baselineDeltas = rail.baselineDeltas || diagnostics.insights?.baselineDeltas || [];
  const anomalies = rail.anomalies || diagnostics.insights?.anomalies || [];
  const recommendations = rail.recommendations || diagnostics.insights?.recommendations || [];
  return (
    <aside className={styles.rightRail} id="quality">
      <section className={styles.railPanel}>
        <div className={`${styles.verdictIcon} ${toneClass(rail.finalVerdict.tone)}`}>{statusIcon(rail.finalVerdict.tone)}</div>
        <h2 className={toneClass(rail.finalVerdict.tone)}>{rail.finalVerdict.label}</h2>
        <p>{rail.finalVerdict.summary}</p>
        <dl className={styles.metaList}>
          <div><dt>Завершен</dt><dd>{formatDate(diagnostics.header.finishedAt)}</dd></div>
          <div><dt>Длительность</dt><dd>{diagnostics.header.durationText || 'н/д'}</dd></div>
          <div><dt>Среда</dt><dd>{diagnostics.header.environment || 'н/д'}</dd></div>
          <div><dt>Версия агента</dt><dd>{diagnostics.header.agentVersion || 'н/д'}</dd></div>
          <div><dt>Запущен пользователем</dt><dd>{diagnostics.header.triggeredBy || 'unknown'}</dd></div>
        </dl>
      </section>
      <section className={styles.railPanel}>
        <h3>Оценка качества</h3>
        <div className={styles.qualityScore}>
          <strong>{score.label}</strong>
          <div className={styles.scoreTrack}>
            <span className={cspClassName({ width: `${scorePercent}%` }, toneClass(score.tone))} />
          </div>
          <span>Порог прохождения: {score.threshold}</span>
        </div>
        {baselineDeltas.length ? (
          <div className={styles.deltaList}>
            {baselineDeltas.map((delta) => (
              <div key={delta.key}>
                <span>{delta.label}</span>
                <strong className={toneClass(delta.tone)}>{delta.deltaText}</strong>
              </div>
            ))}
          </div>
        ) : null}
      </section>
      {rail.rootCause ? (
        <section className={styles.railPanel}>
          <h3>Первопричина</h3>
          <InsightCard insight={rail.rootCause} onOpenPath={onOpenPath} />
        </section>
      ) : null}
      {anomalies.length ? (
        <section className={styles.railPanel}>
          <h3>Аномалии</h3>
          <div className={styles.insightStack}>
            {anomalies.slice(0, 3).map((insight) => (
              <InsightCard key={insight.code} insight={insight} onOpenPath={onOpenPath} />
            ))}
          </div>
        </section>
      ) : null}
      {recommendations.length ? (
        <section className={styles.railPanel}>
          <h3>Что сделать дальше</h3>
          <div className={styles.insightStack}>
            {recommendations.slice(0, 4).map((recommendation) => (
              <RecommendationRow
                key={recommendation.code}
                recommendation={recommendation}
                onApplyFilter={onApplyFilter}
                onOpenPath={onOpenPath}
              />
            ))}
          </div>
        </section>
      ) : null}
      <section className={styles.railPanel}>
        <div className={styles.railHeader}>
          <h3>Сработавшие правила ({diagnostics.qualityGate.rulesTotal})</h3>
          <span>{diagnostics.qualityGate.rulesPassed} пройдено</span>
        </div>
        <RulesList rules={rail.triggeredRules} />
      </section>
      <section className={styles.railPanel}>
        <h3>Диагностика</h3>
        <dl className={styles.summaryList}>
          {rail.diagnosticsSummary.items.slice(0, 8).map((item) => (
            <div key={item.key}>
              <dt>{item.label}</dt>
              <dd className={toneClass(item.tone)}>{item.value}</dd>
            </div>
          ))}
        </dl>
      </section>
      <section className={styles.actionStack}>
        {rail.primaryActions.map((action) => (
          <Button
            key={action.key}
            type="button"
            className={action.tone === 'primary' ? styles.primaryButton : styles.secondaryButton}
            disabled={!action.enabled || actionPending}
            onClick={() => onAction(action)}
            title={action.disabledReason || action.label}
          >
            {action.key === 'compareBaseline' ? <GitCompare size={16} /> : action.key === 'retryRun' ? <RotateCcw size={16} /> : <ExternalLink size={16} />}
            {action.label}
          </Button>
        ))}
      </section>
    </aside>
  );
};
