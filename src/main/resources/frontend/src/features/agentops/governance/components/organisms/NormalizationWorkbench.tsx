import { cspClassName } from '../../../../../security/cspDynamicStyles';
import React from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  CircleDashed,
  Info,
  RotateCcw,
  Save,
  Scale,
  SlidersHorizontal,
  Sparkles,
} from 'lucide-react';
import styles from '../../styles/AgentOpsGovernance.module.css';
import {
  NormalizationDistribution,
  NormalizationMetricRow,
  NormalizationWorkbenchResponse,
  NormalizationWorkbenchSimulationResponse,
} from '../../types';
import { Button, Input, Label, Select, Slider } from '../GovernanceControls';

interface NormalizationWorkbenchProps {
  workbench?: NormalizationWorkbenchResponse | null;
  simulation?: NormalizationWorkbenchSimulationResponse | null;
  metricInputs: Record<string, string>;
  ruleInputs: Record<string, NormalizationRuleInput>;
  isLoading: boolean;
  isRecalculating: boolean;
  isSaving: boolean;
  isDirty: boolean;
  isConfigDirty: boolean;
  errorMessage?: string | null;
  onVersionChange: (versionId: string) => void;
  onMetricInputChange: (metricCode: string, value: string) => void;
  onRuleInputChange: (ruleId: string, field: keyof NormalizationRuleInput, value: string) => void;
  onReset: () => void;
  onRecalculate: () => void;
  onSave: () => void;
}

export interface NormalizationRuleInput {
  minValue: string;
  targetValue: string;
  warnThreshold: string;
  failThreshold: string;
  weightPercent: string;
  normalizationOverride: string;
}

const formatNumber = (value?: number | null, digits = 2): string => {
  if (typeof value !== 'number' || !Number.isFinite(value)) {
    return '-';
  }
  return new Intl.NumberFormat('ru-RU', {
    maximumFractionDigits: digits,
  }).format(value);
};

const scoreClass = (score?: number | null): string => {
  if (typeof score !== 'number') {
    return styles.normalizationScoreNeutral;
  }
  if (score >= 80) {
    return styles.normalizationScoreGood;
  }
  if (score >= 60) {
    return styles.normalizationScoreWarn;
  }
  return styles.normalizationScoreBad;
};

const statusLabel = (status?: string | null): string => {
  switch ((status ?? '').toLowerCase()) {
    case 'pass':
    case 'passed':
      return 'Пройдено';
    case 'warn':
    case 'warning':
      return 'Риск';
    case 'fail':
    case 'failed':
    case 'blocked':
      return 'Провал';
    case 'no_data':
      return 'Нет данных';
    case 'excellent':
      return 'Отлично';
    case 'target':
      return 'Цель достигнута';
    default:
      return status ?? '-';
  }
};

const versionStatusLabel = (status?: string | null): string => {
  switch ((status ?? '').toLowerCase()) {
    case 'draft':
      return 'черновик';
    case 'published':
      return 'опубликована';
    case 'active':
      return 'активная';
    case 'archived':
      return 'архив';
    default:
      return status ?? '';
  }
};

const normalizationCodeLabel = (strategy?: string | null): string => {
  switch ((strategy ?? '').toLowerCase()) {
    case 'min_max_inverse':
      return 'обратная линейная';
    case 'min_max':
      return 'линейная';
    case 'log':
      return 'логарифмическая';
    case 'log_inverse':
      return 'обратная логарифмическая';
    case 'target_range':
      return 'целевой диапазон';
    case 'boolean_pass':
      return 'булев проход';
    case 'weighted_sum':
      return 'взвешенная сумма';
    default:
      return strategy ?? '-';
  }
};

const directionGlyph = (direction?: string | null): string => {
  const normalized = (direction ?? '').toLowerCase();
  if (normalized === 'lower_is_better') {
    return '↓';
  }
  if (normalized === 'target_range') {
    return '↔';
  }
  if (normalized === 'boolean_pass') {
    return '✓';
  }
  return '↑';
};

const metricCode = (row: NormalizationMetricRow): string => row.metricCode ?? `metric-${row.index}`;

const ruleKey = (row: NormalizationMetricRow): string => row.ruleId ?? row.metricCode ?? `rule-${row.index}`;

const inputText = (value?: number | string | null): string => {
  if (value === undefined || value === null) {
    return '';
  }
  return String(value);
};

const ruleInputValue = (
  row: NormalizationMetricRow,
  ruleInputs: Record<string, NormalizationRuleInput>,
  field: keyof NormalizationRuleInput,
  fallback?: number | string | null
): string => ruleInputs[ruleKey(row)]?.[field] ?? inputText(fallback);

const valueForRow = (row: NormalizationMetricRow, metricInputs: Record<string, string>): string => {
  const code = metricCode(row);
  if (metricInputs[code] !== undefined) {
    return metricInputs[code];
  }
  const fallback = row.controlRange?.defaultValue ?? row.exampleRawValue ?? row.minBound ?? 0;
  return String(fallback);
};

const normalizedScoreForRow = (
  row: NormalizationMetricRow,
  simulation?: NormalizationWorkbenchSimulationResponse | null
): number | null | undefined => {
  const code = row.metricCode;
  if (code && simulation?.metrics?.[code]) {
    return simulation.metrics[code].normalizedScore;
  }
  return row.normalizedScoreExample;
};

const contributionForRow = (
  row: NormalizationMetricRow,
  simulation?: NormalizationWorkbenchSimulationResponse | null
): number | null | undefined => {
  const code = row.metricCode;
  if (code && simulation?.metrics?.[code]) {
    return simulation.metrics[code].contribution;
  }
  return row.contributionExample;
};

const statusForRow = (
  row: NormalizationMetricRow,
  simulation?: NormalizationWorkbenchSimulationResponse | null
): string | null | undefined => {
  const code = row.metricCode;
  if (code && simulation?.metrics?.[code]) {
    return simulation.metrics[code].status;
  }
  return row.status;
};

const Histogram: React.FC<{ distribution: NormalizationDistribution }> = ({ distribution }) => {
  const maxCount = Math.max(1, ...distribution.bins.map((bin) => bin.count));
  return (
    <div className={styles.normalizationHistogram} aria-label={distribution.metricName ?? distribution.metricCode ?? 'гистограмма'}>
      {distribution.empty ? (
        <div className={styles.normalizationHistogramEmpty}>Нет данных</div>
      ) : (
        distribution.bins.map((bin, index) => (
          <span
            key={`${distribution.metricCode}-${index}`}
            className={cspClassName({ height: `${Math.max(8, (bin.count / maxCount) * 100)}%` })}
            title={`${formatNumber(bin.start)} - ${formatNumber(bin.end)}: ${bin.count}`}
          />
        ))
      )}
    </div>
  );
};

export const NormalizationWorkbench: React.FC<NormalizationWorkbenchProps> = ({
  workbench,
  simulation,
  metricInputs,
  ruleInputs,
  isLoading,
  isRecalculating,
  isSaving,
  isDirty,
  isConfigDirty,
  errorMessage,
  onVersionChange,
  onMetricInputChange,
  onRuleInputChange,
  onReset,
  onRecalculate,
  onSave,
}) => {
  const rows = workbench?.rows ?? [];
  const totalScore = simulation?.totalScore ?? workbench?.scoreSummary?.totalScore;
  const verdict = simulation?.verdict ?? workbench?.scoreSummary?.verdict;
  const title = simulation?.title ?? workbench?.scoreSummary?.title ?? 'Проверка нормализации';
  const message = simulation?.message ?? workbench?.scoreSummary?.message ?? 'Значения будут пересчитаны после загрузки модели.';
  const topNegative = simulation?.summary?.topNegativeContributors ?? workbench?.scoreSummary?.topNegativeContributors ?? [];
  const hardGateResults = simulation?.hardGateResults ?? [];

  if (isLoading && !workbench) {
    return (
      <div className={styles.normalizationNotice}>
        <CircleDashed className={styles.formulaLabSpin} size={18} />
        <span>Загрузка системы нормализации</span>
      </div>
    );
  }

  if (!workbench) {
    return (
      <div className={styles.normalizationNotice}>
        <AlertTriangle size={18} />
        <span>{errorMessage ?? 'Не удалось загрузить нормализацию.'}</span>
      </div>
    );
  }

  return (
    <div className={styles.normalizationShell}>
      <div className={styles.normalizationTopbar}>
        <div className={styles.normalizationBreadcrumbs}>
          <span>Оценки</span>
          <span>›</span>
          <span>Нормализация</span>
          <span>›</span>
          <strong>{workbench.modelVersion}</strong>
        </div>
        <div className={styles.normalizationActions}>
          <Select
            value={workbench.modelVersionId}
            onChange={(event) => onVersionChange(event.target.value)}
            aria-label="Версия модели"
          >
            {workbench.versions.map((version) => (
              <option key={version.id} value={version.id}>
                {version.version} {version.status ? `(${versionStatusLabel(version.status)})` : ''}
              </option>
            ))}
          </Select>
          <Button type="button" className={styles.secondaryButton} onClick={onRecalculate} disabled={isRecalculating}>
            <SlidersHorizontal size={16} />
            Пересчитать
          </Button>
          <Button type="button" className={styles.secondaryButton} onClick={onReset} disabled={!isDirty}>
            <RotateCcw size={16} />
            Сбросить
          </Button>
          <Button type="button" className={styles.primaryButton} onClick={onSave} disabled={isSaving || !isConfigDirty}>
            <Save size={16} />
            {isSaving ? 'Сохранение...' : 'Сохранить'}
          </Button>
        </div>
      </div>

      {errorMessage ? (
        <div className={styles.normalizationError}>
          <AlertTriangle size={16} />
          <span>{errorMessage}</span>
        </div>
      ) : null}

      <section className={styles.normalizationPrinciples}>
        <article>
          <CheckCircle2 size={22} />
          <div>
            <strong>Единая шкала</strong>
            <span>Все метрики приводятся к шкале 0-100.</span>
          </div>
        </article>
        <article>
          <Scale size={22} />
          <div>
            <strong>Сопоставимость</strong>
            <span>Нормализация учитывает направление и масштаб.</span>
          </div>
        </article>
        <article>
          <Sparkles size={22} />
          <div>
            <strong>Прозрачность</strong>
            <span>Каждая строка показывает формулу и границы.</span>
          </div>
        </article>
      </section>

      <div className={styles.normalizationGrid}>
        <div className={styles.normalizationMain}>
          <section className={styles.normalizationTablePanel}>
            <div className={styles.normalizationTableWrap}>
              <table className={styles.normalizationTable}>
                <thead>
                  <tr>
                    <th>#</th>
                    <th>Сырой сигнал / Метрика</th>
                    <th>Ед.</th>
                    <th>Направление</th>
                    <th>Нормализация</th>
                    <th>Формула</th>
                    <th>Мин.</th>
                    <th>Цель</th>
                    <th>Макс. / Провал</th>
                    <th>Обрезка</th>
                    <th>Инверсия</th>
                    <th>Вес</th>
                    <th>Оценка</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((row) => {
                    const score = normalizedScoreForRow(row, simulation);
                    const contribution = contributionForRow(row, simulation);
                    const status = statusForRow(row, simulation);
                    return (
                      <tr key={row.ruleId ?? row.metricCode ?? row.index}>
                        <td>{row.index}</td>
                        <td>
                          <strong>{row.metricName ?? row.metricCode}</strong>
                          <span>{row.metricCode}</span>
                          {row.rawSignalCode ? <small>{row.rawSignalName ?? row.rawSignalCode}</small> : null}
                        </td>
                        <td>{row.unit ?? '-'}</td>
                        <td>
                          <span className={styles.normalizationDirection}>
                            {row.directionLabel} <b>{directionGlyph(row.direction)}</b>
                          </span>
                        </td>
                        <td>
                          <strong>{row.normalizationLabel}</strong>
                          <span>{normalizationCodeLabel(row.normalization)}</span>
                          <Input
                            className={styles.normalizationRuleInput}
                            value={ruleInputValue(row, ruleInputs, 'normalizationOverride', row.normalization)}
                            onChange={(event) => onRuleInputChange(ruleKey(row), 'normalizationOverride', event.target.value)}
                            aria-label={`Нормализация ${row.metricName ?? row.metricCode ?? row.index}`}
                          />
                        </td>
                        <td>
                          <code>{row.displayFormula}</code>
                        </td>
                        <td>
                          <Input
                            className={styles.normalizationRuleInput}
                            type="number"
                            value={ruleInputValue(row, ruleInputs, 'minValue', row.minBound)}
                            onChange={(event) => onRuleInputChange(ruleKey(row), 'minValue', event.target.value)}
                            aria-label={`Минимум ${row.metricName ?? row.metricCode ?? row.index}`}
                          />
                        </td>
                        <td>
                          <Input
                            className={styles.normalizationRuleInput}
                            type="number"
                            value={ruleInputValue(row, ruleInputs, 'targetValue', row.targetValue)}
                            onChange={(event) => onRuleInputChange(ruleKey(row), 'targetValue', event.target.value)}
                            aria-label={`Цель ${row.metricName ?? row.metricCode ?? row.index}`}
                          />
                        </td>
                        <td>
                          <Input
                            className={styles.normalizationRuleInput}
                            type="number"
                            value={ruleInputValue(row, ruleInputs, 'failThreshold', row.failThreshold ?? row.maxBound)}
                            onChange={(event) => onRuleInputChange(ruleKey(row), 'failThreshold', event.target.value)}
                            aria-label={`Порог провала ${row.metricName ?? row.metricCode ?? row.index}`}
                          />
                        </td>
                        <td>{row.clampEnabled ? '✓' : '-'}</td>
                        <td>{row.invertEnabled ? '✓' : '-'}</td>
                        <td>
                          <Input
                            className={styles.normalizationRuleInput}
                            type="number"
                            value={ruleInputValue(row, ruleInputs, 'weightPercent', row.weightPercent)}
                            onChange={(event) => onRuleInputChange(ruleKey(row), 'weightPercent', event.target.value)}
                            aria-label={`Вес ${row.metricName ?? row.metricCode ?? row.index}`}
                          />
                        </td>
                        <td>
                          <strong className={scoreClass(score)}>{formatNumber(score, 1)}</strong>
                          <span>{statusLabel(status)}</span>
                          <small>{formatNumber(contribution, 2)} вклад</small>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </section>

          <section className={styles.normalizationDistributionPanel}>
            <div className={styles.normalizationSectionHeader}>
              <h2>Распределение сырых сигналов</h2>
              <span>Последние 30 дней</span>
            </div>
            <div className={styles.normalizationDistributionGrid}>
              {workbench.distributions.map((distribution) => (
                <article key={distribution.metricCode ?? distribution.metricName}>
                  <strong>{distribution.metricName ?? distribution.metricCode}</strong>
                  <Histogram distribution={distribution} />
                  <div>
                    <span>P50 {formatNumber(distribution.p50)}</span>
                    <span>P95 {formatNumber(distribution.p95)}</span>
                  </div>
                </article>
              ))}
            </div>
          </section>

          <section className={styles.normalizationBottomCards}>
            <article>
              <Info size={18} />
              <div>
                <strong>Покрытие</strong>
                <span>{workbench.summary?.metricCount ?? rows.length} метрик нормализовано</span>
              </div>
            </article>
            <article>
              <Scale size={18} />
              <div>
                <strong>Суммарный вес</strong>
                <span>{formatNumber(workbench.summary?.totalWeightPercent, 1)}%</span>
              </div>
            </article>
            <article>
              <AlertTriangle size={18} />
              <div>
                <strong>Жесткие пороги</strong>
                <span>{hardGateResults.filter((gate) => gate.passed).length} / {workbench.summary?.hardGateCount ?? 0}</span>
              </div>
            </article>
          </section>
        </div>

        <aside className={styles.normalizationInspector}>
          <section className={styles.normalizationInspectorCard}>
            <div className={styles.normalizationSectionHeader}>
              <h2>Проверка нормализации</h2>
              {isRecalculating ? <CircleDashed className={styles.formulaLabSpin} size={16} /> : null}
            </div>
            <div className={styles.normalizationControls}>
              {rows.map((row) => {
                const code = metricCode(row);
                const range = row.controlRange;
                const value = valueForRow(row, metricInputs);
                const score = normalizedScoreForRow(row, simulation);
                return (
                  <Label key={code}>
                    <span>
                      <strong>{row.metricName ?? code}</strong>
                      <small>{row.directionLabel}</small>
                    </span>
                    <div>
                      <Slider
                        min={range?.min ?? 0}
                        max={range?.max ?? 1}
                        step={range?.step ?? 0.01}
                        value={Number(value) || 0}
                        aria-label={`${row.metricName ?? code}: значение`}
                        onChange={(_, data) => onMetricInputChange(code, String(data.value))}
                      />
                      <Input
                        type="number"
                        min={range?.min ?? undefined}
                        max={range?.max ?? undefined}
                        step={range?.step ?? undefined}
                        value={value}
                        onChange={(event) => onMetricInputChange(code, event.target.value)}
                      />
                      <b className={scoreClass(score)}>{formatNumber(score, 0)}</b>
                    </div>
                  </Label>
                );
              })}
            </div>
          </section>

          <section className={styles.normalizationInspectorCard}>
            <div className={styles.normalizationScoreSummary}>
              <span>{title}</span>
              <strong className={scoreClass(totalScore)}>{formatNumber(totalScore, 1)} <small>/ 100</small></strong>
              <p>{message}</p>
              <em>{statusLabel(verdict)}</em>
            </div>
          </section>

          <section className={styles.normalizationInspectorCard}>
            <div className={styles.normalizationSectionHeader}>
              <h2>Как работает нормализация</h2>
            </div>
            <div className={styles.normalizationFormulaGuide}>
              <code>{workbench.formulaGuide?.lowerIsBetterFormula}</code>
              <code>{workbench.formulaGuide?.higherIsBetterFormula}</code>
              <code>{workbench.formulaGuide?.clampRule}</code>
              <code>{normalizationCodeLabel(workbench.formulaGuide?.finalFormula)}</code>
            </div>
          </section>

          <section className={styles.normalizationInspectorCard}>
            <div className={styles.normalizationSectionHeader}>
              <h2>Слабые места</h2>
            </div>
            <div className={styles.normalizationWeakList}>
              {topNegative.length ? (
                topNegative.map((item) => (
                  <div key={item.metricCode ?? item.metricName}>
                    <strong>{item.metricName ?? item.metricCode}</strong>
                    <span>{formatNumber(item.contributionLoss, 2)} потери</span>
                  </div>
                ))
              ) : (
                <p>Критичных потерь не найдено.</p>
              )}
            </div>
          </section>
        </aside>
      </div>
    </div>
  );
};
