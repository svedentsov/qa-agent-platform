import React from 'react';
import { FlaskConical, Plus, Rocket, Save, ShieldCheck } from 'lucide-react';
import {
  EvaluationModelSummaryResponse,
  EvaluationModelHistoryResponse,
  EvaluationModelValidationResponse,
  EvaluationModelVersionResponse,
  MetricDefinitionResponse,
  MetricRuleRequest,
  ScoringSimulationResponse,
} from '../../types';
import { formatDateTime, formatPercent, formatScore } from '../../utils';
import { ScoreBadge } from '../atoms/ScoreBadge';
import { StatusPill } from '../atoms/StatusPill';
import { KpiTile } from '../molecules/KpiTile';
import { SectionPanel } from '../molecules/SectionPanel';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface EvaluationModelsWorkspaceProps {
  models: EvaluationModelSummaryResponse[];
  versions: EvaluationModelVersionResponse[];
  metrics: MetricDefinitionResponse[];
  rules: MetricRuleRequest[];
  selectedModel?: EvaluationModelSummaryResponse | null;
  selectedVersion?: EvaluationModelVersionResponse | null;
  validation?: EvaluationModelValidationResponse | null;
  simulation?: ScoringSimulationResponse | null;
  history?: EvaluationModelHistoryResponse | null;
  isLoading?: boolean;
  errorMessage?: string | null;
  isMutating?: boolean;
  onSelectModel: (modelId: string) => void;
  onSelectVersion: (versionId: string) => void;
  onRuleChange: (index: number, patch: Partial<MetricRuleRequest>) => void;
  onCreateModel: () => void;
  onCreateVersion: () => void;
  onSaveRules: () => void;
  onValidate: () => void;
  onPublish: () => void;
  onSimulate: () => void;
}

const byMetricId = (metrics: MetricDefinitionResponse[]): Record<string, MetricDefinitionResponse> =>
  Object.fromEntries(metrics.map((metric) => [metric.id, metric]));

const totalWeight = (rules: MetricRuleRequest[]): number =>
  rules.filter((rule) => rule.included).reduce((sum, rule) => sum + Number(rule.weightPercent || 0), 0);

export const EvaluationModelsWorkspace: React.FC<EvaluationModelsWorkspaceProps> = ({
  models,
  versions,
  metrics,
  rules,
  selectedModel,
  selectedVersion,
  validation,
  simulation,
  history,
  isLoading = false,
  errorMessage,
  isMutating = false,
  onSelectModel,
  onSelectVersion,
  onRuleChange,
  onCreateModel,
  onCreateVersion,
  onSaveRules,
  onValidate,
  onPublish,
  onSimulate,
}) => {
  if (isLoading && models.length === 0) {
    return <div className={styles.loadingState}>Загружаем модели оценки...</div>;
  }

  if (errorMessage) {
    return <div className={styles.errorState}>Не удалось загрузить модели оценки: {errorMessage}</div>;
  }

  const metricLookup = byMetricId(metrics);
  const weight = totalWeight(rules);

  return (
    <div className={styles.layout}>
      <div className={styles.mainColumn}>
        <div className={styles.kpiGrid}>
          <KpiTile title="Моделей" value={String(models.length)} meta="доступно" seed={models.length + 4} />
          <KpiTile title="Версий" value={String(versions.length)} meta={selectedModel?.name ?? 'модель не выбрана'} seed={versions.length + 8} />
          <KpiTile title="Вес метрик" value={formatPercent(weight, 0)} meta={weight === 100 ? 'модель валидна по весам' : 'нужно 100%'} tone={weight === 100 ? 'green' : 'orange'} seed={Math.round(weight)} />
          <KpiTile title="Симуляция" value={simulation ? formatScore(simulation.totalScore, 1) : '-'} meta={simulation?.verdict ? 'вердикт рассчитан' : 'не запускалась'} tone={simulation?.verdict === 'PASS' ? 'green' : 'orange'} seed={Math.round(simulation?.totalScore ?? 19)} />
        </div>

        <SectionPanel
          title="Модели оценки"
          subtitle="Выберите модель и рабочую версию для настройки весов, порогов и жестких правил."
          actions={
            <button type="button" className={styles.secondaryButton} onClick={onCreateModel}>
              <Plus size={16} />
              Новая модель
            </button>
          }
        >
          <div className={styles.modelGrid}>
            {models.map((model) => (
              <button
                type="button"
                key={model.id}
                className={`${styles.selectableCard} ${selectedModel?.id === model.id ? styles.selectableCardActive : ''}`}
                onClick={() => onSelectModel(model.id)}
              >
                <div className={styles.cardHeaderRow}>
                  <h3 className={styles.cardTitle}>{model.name}</h3>
                  <StatusPill value={model.status} />
                </div>
                <p className={styles.cardDescription}>{model.description}</p>
                <div className={styles.cardMeta}>
                  {model.draftVersionId ? <span className={styles.groupPill}>Черновик</span> : null}
                  {model.publishedVersionId ? <span className={styles.groupPill}>Опубликована</span> : null}
                  <span className={styles.groupPill}>{formatDateTime(model.updatedAt)}</span>
                </div>
              </button>
            ))}
          </div>
        </SectionPanel>

        <SectionPanel
          title="Правила оценки"
          subtitle="Базовый редактор правил собирает запрос для обновления правил на бэке."
          actions={
            <div className={styles.toolbar}>
              <button type="button" className={styles.secondaryButton} onClick={onCreateVersion} disabled={!selectedModel || isMutating}>
                <Plus size={16} />
                Черновая версия
              </button>
              <button type="button" className={styles.secondaryButton} onClick={onSaveRules} disabled={!selectedVersion || isMutating}>
                <Save size={16} />
                Сохранить
              </button>
              <button type="button" className={styles.secondaryButton} onClick={onValidate} disabled={!selectedVersion || isMutating}>
                <ShieldCheck size={16} />
                Валидировать
              </button>
              <button type="button" className={styles.primaryButton} onClick={onPublish} disabled={!selectedVersion || isMutating}>
                <Rocket size={16} />
                Опубликовать
              </button>
            </div>
          }
        >
          <div className={styles.filterBar}>
            <label className={styles.filterControl}>
              Версия
              <select
                className={styles.select}
                value={selectedVersion?.id ?? ''}
                onChange={(event) => onSelectVersion(event.target.value)}
                disabled={!selectedModel}
              >
                <option value="">Выберите версию</option>
                {versions.map((version) => (
                  <option key={version.id} value={version.id}>
                    {version.version} / {version.status}
                  </option>
                ))}
              </select>
            </label>
            <button type="button" className={styles.secondaryButton} onClick={onSimulate} disabled={!selectedVersion || isMutating}>
              <FlaskConical size={16} />
              Симуляция
            </button>
          </div>

          <div className={styles.tableWrap}>
            <div className={`${styles.ruleGrid} ${styles.ruleHeader}`}>
              <span>Метрика</span>
              <span>Вес %</span>
              <span>Мин.</span>
              <span>Цель</span>
              <span>Предупр.</span>
              <span>Провал</span>
              <span>Правило</span>
            </div>
            {rules.map((rule, index) => {
              const metric = metricLookup[rule.metricId];
              return (
                <div className={`${styles.ruleGrid} ${styles.ruleRow}`} key={rule.metricId}>
                  <div className={styles.metricNameCell}>
                    <span className={styles.metricName}>{metric?.name ?? rule.metricId}</span>
                    <span className={styles.metricCode}>{metric?.groupName ?? '-'} / {metric?.defaultAggregation ?? rule.aggregation}</span>
                  </div>
                  <input
                    className={styles.numericInput}
                    type="number"
                    value={rule.weightPercent}
                    onChange={(event) => onRuleChange(index, { weightPercent: Number(event.target.value) })}
                  />
                  <input
                    className={styles.numericInput}
                    type="number"
                    value={rule.minValue}
                    onChange={(event) => onRuleChange(index, { minValue: Number(event.target.value) })}
                  />
                  <input
                    className={styles.numericInput}
                    type="number"
                    value={rule.targetValue}
                    onChange={(event) => onRuleChange(index, { targetValue: Number(event.target.value) })}
                  />
                  <input
                    className={styles.numericInput}
                    type="number"
                    value={rule.warnThreshold}
                    onChange={(event) => onRuleChange(index, { warnThreshold: Number(event.target.value) })}
                  />
                  <input
                    className={styles.numericInput}
                    type="number"
                    value={rule.failThreshold}
                    onChange={(event) => onRuleChange(index, { failThreshold: Number(event.target.value) })}
                  />
                  <label className={styles.switchLabel}>
                    <input
                      type="checkbox"
                      checked={rule.hardGate}
                      onChange={(event) => onRuleChange(index, { hardGate: event.target.checked })}
                    />
                    Жесткое
                  </label>
                </div>
              );
            })}
          </div>
        </SectionPanel>
      </div>

      <aside className={styles.sideColumn}>
        <SectionPanel title="Версия модели" subtitle={selectedVersion?.formula ?? 'Формула появится после выбора версии.'}>
          {selectedVersion ? (
            <div className={styles.stack}>
              <div className={styles.cardHeaderRow}>
                <span className={styles.insightTitle}>{selectedVersion.version}</span>
                <StatusPill value={selectedVersion.status} />
              </div>
              <div className={styles.formulaBox}>{selectedVersion.formula ?? 'Итоговый балл = сумма(вес * нормализованный балл)'}</div>
            </div>
          ) : (
            <div className={styles.emptyState}>Выберите версию модели.</div>
          )}
        </SectionPanel>

        <SectionPanel title="Валидация">
          {validation ? (
            <div className={styles.stack}>
              <div className={styles.cardHeaderRow}>
                <span className={styles.insightTitle}>Вес: {formatPercent(validation.totalWeightPercent, 0)}</span>
                <ScoreBadge value={validation.status} />
              </div>
              {(validation.errors ?? []).map((error) => (
                <div className={styles.eventCard} key={error}>{error}</div>
              ))}
              {(validation.warnings ?? []).map((warning) => (
                <div className={styles.formulaBox} key={warning}>{warning}</div>
              ))}
              {!validation.errors?.length && !validation.warnings?.length ? (
                <div className={styles.formulaBox}>Ошибок и предупреждений нет.</div>
              ) : null}
            </div>
          ) : (
            <div className={styles.emptyState}>Запустите валидацию, чтобы увидеть результат.</div>
          )}
        </SectionPanel>

        <SectionPanel title="Симуляция запуска">
          {simulation ? (
            <div className={styles.stack}>
              <div className={styles.scoreHero}>
                <span className={styles.scoreNumber}>{formatScore(simulation.totalScore, 1)}</span>
                <ScoreBadge value={simulation.verdict} />
              </div>
              {simulation.metricScores.slice(0, 4).map((metric) => (
                <div className={styles.contributorRow} key={metric.metricCode}>
                  <span>{metric.metricName}</span>
                  <strong>{formatScore(metric.contribution, 2)}</strong>
                </div>
              ))}
            </div>
          ) : (
            <div className={styles.emptyState}>Симуляция покажет итоговый балл на тестовом наборе метрик.</div>
          )}
        </SectionPanel>

        <SectionPanel title="История изменений">
          <div className={styles.eventList}>
            {(history?.auditEvents ?? []).slice(0, 4).map((event) => (
              <article className={styles.eventCard} key={event.id}>
                <div className={styles.eventHeader}>
                  <span className={styles.insightTitle}>{event.action}</span>
                  <StatusPill value={event.actor} />
                </div>
                <div className={styles.insightDescription}>{formatDateTime(event.createdAt)}</div>
              </article>
            ))}
            {(history?.runs ?? []).slice(0, 3).map((run) => (
              <article className={styles.formulaBox} key={run.id}>
                {run.runType}: {run.status} · {run.totalScore ? formatScore(run.totalScore, 1) : formatPercent(run.totalWeightPercent, 0)}
              </article>
            ))}
            {!history?.auditEvents?.length && !history?.runs?.length ? (
              <div className={styles.emptyState}>История появится после валидации, симуляции, публикации или применения.</div>
            ) : null}
          </div>
        </SectionPanel>
      </aside>
    </div>
  );
};
