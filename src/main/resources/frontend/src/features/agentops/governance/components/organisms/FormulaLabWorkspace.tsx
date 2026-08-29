import { cspClassName } from '../../../../../security/cspDynamicStyles';
import React, { useMemo } from 'react';
import {
  Activity,
  AlertTriangle,
  CheckCircle2,
  FlaskConical,
  GitBranch,
  RefreshCw,
  RotateCcw,
  Save,
  SlidersHorizontal,
} from 'lucide-react';
import { StatusPill } from '../atoms/StatusPill';
import {
  EvaluationModelConfigurationResponse,
  EvaluationModelRuleResponse,
  EvaluationModelSummaryResponse,
  EvaluationModelVersionResponse,
  ScoringFormulaExplanationDto,
  ScoringSimulationResponse,
  WhatIfScenarioResponse,
} from '../../types';
import styles from '../../styles/AgentOpsGovernance.module.css';
import { Button, Input, Label, Select, Slider } from '../GovernanceControls';

interface FormulaLabWorkspaceProps {
  models: EvaluationModelSummaryResponse[];
  versions: EvaluationModelVersionResponse[];
  selectedModel: EvaluationModelSummaryResponse | null;
  selectedVersion: EvaluationModelVersionResponse | null;
  configuration: EvaluationModelConfigurationResponse | null;
  scenarios: WhatIfScenarioResponse[];
  openedScenario: WhatIfScenarioResponse | null;
  metricInputs: Record<string, string>;
  simulation: ScoringSimulationResponse | null;
  scenarioName: string;
  isLoading: boolean;
  isRecalculating: boolean;
  isSavingScenario: boolean;
  errorMessage?: string | null;
  onSelectModel: (modelId: string) => void;
  onSelectVersion: (versionId: string) => void;
  onMetricInputChange: (metricCode: string, value: string) => void;
  onScenarioNameChange: (value: string) => void;
  onReset: () => void;
  onRecalculate: () => void;
  onSaveScenario: () => void;
  onOpenRunInspector: (runId: string) => void;
  onOpenRunLineage: (runId: string) => void;
}

const formatNumber = (value?: number | null, digits = 2): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '—';
  }
  return new Intl.NumberFormat('ru-RU', {
    maximumFractionDigits: digits,
    minimumFractionDigits: Math.abs(value) > 0 && Math.abs(value) < 1 ? Math.min(digits, 2) : 0,
  }).format(value);
};

const formatSigned = (value?: number | null): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '—';
  }
  const sign = value > 0 ? '+' : '';
  return `${sign}${formatNumber(value, 3)}`;
};

const normalizeStatus = (value?: string | null): string => (value ?? '').toLowerCase().replace(/_/g, '-');

const scoreToneClass = (verdict?: string | null): string => {
  const normalized = normalizeStatus(verdict);
  if (!normalized) {
    return '';
  }
  if (normalized.includes('pass') && !normalized.includes('conditional')) {
    return styles.formulaLabScoreGood;
  }
  if (normalized.includes('warn') || normalized.includes('conditional')) {
    return styles.formulaLabScoreWarn;
  }
  return styles.formulaLabScoreBad;
};

const DISCRETE_METRIC_UNITS = new Set(['boolean', 'bool', 'flag', 'count', 'integer']);

const ruleBounds = (rule: EvaluationModelRuleResponse): { min: number; max: number; step: number } => {
  const configuredValues = [
    rule.minValue,
    rule.targetValue,
    rule.warnThreshold,
    rule.failThreshold,
  ].filter((value): value is number => typeof value === 'number' && Number.isFinite(value));
  const normalizedUnit = rule.metricUnit?.trim().toLowerCase() ?? '';
  const isDiscrete = DISCRETE_METRIC_UNITS.has(normalizedUnit);
  const unitMaximum = isDiscrete ? 1 : 0;
  const min = Math.min(0, ...configuredValues);
  let max = Math.max(unitMaximum, 0, ...configuredValues);
  if (max <= min) {
    max = min + 1;
  }
  const span = max - min;
  const step = isDiscrete
    ? 1
    : Math.max(0.001, 10 ** (Math.floor(Math.log10(span)) - 2));
  return { min, max, step };
};

const clampSliderValue = (value: string, min: number, max: number): number => {
  const numeric = Number(value);
  if (!Number.isFinite(numeric)) {
    return min;
  }
  return Math.min(max, Math.max(min, numeric));
};

const directionLabel = (direction?: string | null): string => {
  switch (direction) {
    case 'higher_is_better':
      return 'Больше лучше';
    case 'lower_is_better':
      return 'Меньше лучше';
    case 'target_range':
      return 'Целевой диапазон';
    case 'boolean_pass':
      return 'Да/нет';
    default:
      return direction ?? '—';
  }
};

const sensitivityLabel = (direction?: string | null): string => {
  switch (direction) {
    case 'higher_improves':
      return 'Рост улучшает';
    case 'higher_degrades':
      return 'Рост ухудшает';
    case 'lower_improves':
      return 'Снижение улучшает';
    case 'lower_degrades':
      return 'Снижение ухудшает';
    default:
      return 'Нейтрально';
  }
};

const impactModeLabel = (mode?: string | null): string => {
  switch ((mode ?? 'FULL').toUpperCase()) {
    case 'FULL':
      return 'Полное';
    case 'PARTIAL':
      return 'Частичное';
    case 'OBSERVABILITY_ONLY':
      return 'Только наблюдение';
    default:
      return mode ?? '—';
  }
};

const hardGateTone = (passed: boolean): string => (passed ? styles.formulaLabGateOk : styles.formulaLabGateBad);

const formulaRows = (
  formulaExplanation: ScoringFormulaExplanationDto | null | undefined,
  rules: EvaluationModelRuleResponse[]
) => {
  if (formulaExplanation?.normalizationRules?.length) {
    return formulaExplanation.normalizationRules;
  }
  return rules.map((rule) => ({
    metricId: rule.metricId,
    metricCode: rule.metricCode ?? rule.metricId,
    metricName: rule.metricName ?? rule.metricCode ?? rule.metricId,
    groupCode: rule.groupCode,
    groupName: rule.groupName,
    type: rule.normalizationOverride ?? rule.normalization ?? 'min_max',
    direction: rule.metricDirection,
    formula: rule.metricDirection === 'lower_is_better' ? '1 - ((x - target) / (fail - target))' : '(x - min) / (target - min)',
    minValue: rule.minValue,
    targetValue: rule.targetValue,
    warnThreshold: rule.warnThreshold,
    failThreshold: rule.failThreshold,
    unit: rule.metricUnit,
    normalizationApplied: rule.normalizationEnabled !== false,
  }));
};

export const FormulaLabWorkspace: React.FC<FormulaLabWorkspaceProps> = ({
  models,
  versions,
  selectedModel,
  selectedVersion,
  configuration,
  scenarios,
  openedScenario,
  metricInputs,
  simulation,
  scenarioName,
  isLoading,
  isRecalculating,
  isSavingScenario,
  errorMessage,
  onSelectModel,
  onSelectVersion,
  onMetricInputChange,
  onScenarioNameChange,
  onReset,
  onRecalculate,
  onSaveScenario,
  onOpenRunInspector,
  onOpenRunLineage,
}) => {
  const rules = configuration?.rules ?? [];
  const normalizationRows = useMemo(
    () => formulaRows(simulation?.formulaExplanation, rules),
    [rules, simulation?.formulaExplanation]
  );
  const weightRows = simulation?.formulaExplanation?.weights ?? [];
  const sensitivityRows = simulation?.metricSensitivity ?? [];
  const maxSensitivityImpact = sensitivityRows.reduce((max, row) => Math.max(max, Math.abs(row.maxAbsImpact ?? 0)), 0);
  const verdict = simulation?.decisionSummary?.status ?? simulation?.verdict ?? 'no_data';
  const sourceRunId = simulation?.sourceRunId ?? openedScenario?.sourceRunId ?? null;

  if (isLoading) {
    return (
      <section className={styles.emptyState}>
        <RefreshCw size={18} />
        Загружаем модели, правила и последнюю конфигурацию скоринга.
      </section>
    );
  }

  if (!models.length) {
    return (
      <section className={styles.emptyState}>
        <FlaskConical size={18} />
        Нет доступных моделей оценки для лаборатории формул.
      </section>
    );
  }

  return (
    <div className={styles.formulaLabShell}>
      <div className={styles.formulaLabTopbar}>
        <Label className={styles.filterControl}>
          Рабочий сценарий
          <Select
            value={selectedModel?.id ?? ''}
            onChange={(event) => onSelectModel(event.target.value)}
          >
            {models.map((model) => (
              <option key={model.id} value={model.id}>
                {model.name}
              </option>
            ))}
          </Select>
        </Label>
        <Label className={styles.filterControl}>
          Версия модели
          <Select
            value={selectedVersion?.id ?? ''}
            onChange={(event) => onSelectVersion(event.target.value)}
          >
            {versions.map((version) => (
              <option key={version.id} value={version.id}>
                {version.version} · {version.status}
              </option>
            ))}
          </Select>
        </Label>
        <div className={styles.formulaLabSavedState}>
          {isRecalculating ? <RefreshCw size={16} className={styles.formulaLabSpin} /> : <CheckCircle2 size={16} />}
          <span>{isRecalculating ? 'Пересчет...' : 'Автообновление'}</span>
        </div>
        <Button type="button" className={styles.formulaLabIconButton} onClick={onReset} title="Сбросить к базовому сценарию">
          <RotateCcw size={16} />
        </Button>
        <Button type="button" className={styles.formulaLabIconButton} onClick={onRecalculate} title="Пересчитать">
          <RefreshCw size={16} />
        </Button>
        <Button
          type="button"
          className={styles.formulaLabPrimaryButton}
          onClick={onSaveScenario}
          disabled={isSavingScenario || !simulation}
        >
          <Save size={16} />
          Сохранить сценарий
        </Button>
      </div>

      {errorMessage ? (
        <div className={styles.errorState}>
          <AlertTriangle size={18} />
          {errorMessage}
        </div>
      ) : null}

      {openedScenario ? (
        <div className={styles.formulaLabNotice}>
          Открыт сохраненный сценарий: <strong>{openedScenario.name}</strong>
        </div>
      ) : null}

      <div className={styles.formulaLabGrid}>
        <section className={styles.formulaLabPanel}>
          <div className={styles.panelHeader}>
            <div>
              <h2 className={styles.panelTitle}>1. Исходные входные значения</h2>
              <p className={styles.panelSubtitle}>Сырые значения метрик для моментального пересчета балла и жестких ограничений.</p>
            </div>
            <SlidersHorizontal size={18} />
          </div>
          <div className={styles.formulaLabMetricList}>
            {rules.map((rule, index) => {
              const metricCode = rule.metricCode ?? rule.metricId;
              const value = metricInputs[metricCode] ?? '';
              const bounds = ruleBounds(rule);
              const sliderValue = clampSliderValue(value, bounds.min, bounds.max);
              return (
                <div key={rule.id ?? metricCode} className={styles.formulaLabMetricRow}>
                  <span className={styles.formulaLabMetricIndex}>{index + 1}</span>
                  <div className={styles.formulaLabMetricBody}>
                    <div className={styles.formulaLabMetricTitle}>{rule.metricName ?? metricCode}</div>
                    <div className={styles.formulaLabMetricHint}>{rule.metricDescription ?? rule.groupName ?? rule.groupCode ?? '—'}</div>
                    <Slider
                      className={styles.formulaLabSlider}
                      min={bounds.min}
                      max={bounds.max}
                      step={bounds.step}
                      value={sliderValue}
                      aria-label={`${rule.metricName ?? metricCode}: значение`}
                      onChange={(_, data) => onMetricInputChange(metricCode, String(data.value))}
                    />
                  </div>
                  <div className={styles.formulaLabMetricControls}>
                    <Input
                      className={styles.input}
                      type="number"
                      min={bounds.min}
                      max={bounds.max}
                      step={bounds.step}
                      value={value}
                      onChange={(event) => onMetricInputChange(metricCode, event.target.value)}
                    />
                  </div>
                </div>
              );
            })}
          </div>
          <Label className={styles.formulaLabScenarioName}>
            Имя сценария
            <Input
              className={styles.input}
              value={scenarioName}
              onChange={(event) => onScenarioNameChange(event.target.value)}
              placeholder="Например: базовый сценарий Q2"
            />
          </Label>
        </section>

        <section className={styles.formulaLabPanel}>
          <div className={styles.panelHeader}>
            <div>
              <h2 className={styles.panelTitle}>2. Формулы и настройки расчета</h2>
              <p className={styles.panelSubtitle}>Нормализация, веса и итоговая формула приходят из активной модели оценки.</p>
            </div>
          </div>

          <div className={styles.formulaLabBlockTitle}>Нормализация метрик</div>
          <div className={styles.formulaLabTableWrap}>
            <table className={styles.formulaLabTable}>
              <thead>
                <tr>
                  <th>#</th>
                  <th>Метрика</th>
                  <th>Тип</th>
                  <th>Направление</th>
                  <th>Формула</th>
                </tr>
              </thead>
              <tbody>
                {normalizationRows.map((row, index) => (
                  <tr key={`${row.metricCode}-${index}`}>
                    <td>{index + 1}</td>
                    <td>
                      <strong>{row.metricName ?? row.metricCode}</strong>
                      <span>{row.groupName ?? row.groupCode ?? '—'}</span>
                    </td>
                    <td>{row.type ?? '—'}</td>
                    <td>{directionLabel(row.direction)}</td>
                    <td><code>{row.formula ?? '—'}</code></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className={styles.formulaLabBlockTitle}>Веса метрик и агрегирование</div>
          <div className={styles.formulaLabTableWrap}>
            <table className={styles.formulaLabTable}>
              <thead>
                <tr>
                  <th>Тип</th>
                  <th>Код</th>
                  <th>Вес</th>
                  <th>Эффективный вес</th>
                  <th>Влияние</th>
                </tr>
              </thead>
              <tbody>
                {(weightRows.length ? weightRows : rules.map((rule) => ({
                  scope: 'metric',
                  code: rule.metricCode,
                  name: rule.metricName,
                  groupCode: rule.groupCode,
                  weightPercent: rule.weightPercent,
                  effectiveWeightPercent: rule.weightPercent,
                  impactMode: rule.impactMode,
                  impactWeightFactor: rule.impactWeightFactor,
                  aggregation: rule.aggregation,
                  included: rule.included,
                }))).map((row, index) => (
                  <tr key={`${row.scope}-${row.code ?? index}`}>
                    <td>{row.scope === 'group' ? 'Группа' : 'Метрика'}</td>
                    <td>
                      <strong>{row.name ?? row.code ?? '—'}</strong>
                      <span>{row.groupCode ?? row.aggregation ?? '—'}</span>
                    </td>
                    <td>{formatNumber(row.weightPercent, 2)}</td>
                    <td>{formatNumber(row.effectiveWeightPercent, 2)}</td>
                    <td>{impactModeLabel(row.impactMode)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className={styles.formulaLabFormulaBox}>
            <strong>Формула итогового балла</strong>
            <code>{simulation?.formulaExplanation?.finalFormula ?? configuration?.formulaPreview?.expression ?? 'Итоговый балл = Σ(вес × нормализованное значение)'}</code>
            <span>{simulation?.formulaExplanation?.verdictFormula ?? configuration?.formulaPreview?.description ?? 'Вердикт определяется порогами версии и переопределением жестких ограничений.'}</span>
          </div>
        </section>

        <section className={styles.formulaLabPanel}>
          <div className={styles.panelHeader}>
            <div>
              <h2 className={styles.panelTitle}>3. Результаты и анализ чувствительности</h2>
              <p className={styles.panelSubtitle}>Итог, группы, жесткие ограничения, чувствительность и сравнение сценариев.</p>
            </div>
          </div>

          <div className={styles.formulaLabResultCards}>
            <div className={styles.formulaLabScoreCard}>
              <span>Итоговый балл</span>
              <strong className={scoreToneClass(verdict)}>{formatNumber(simulation?.totalScore, 2)}</strong>
              <small>{simulation?.decisionSummary?.message ?? 'Ожидаем входные значения для пересчета.'}</small>
            </div>
            <div className={styles.formulaLabVerdictCard}>
              <span>Вердикт</span>
              <StatusPill value={verdict} />
              <small>{simulation?.decisionSummary?.title ?? 'Нет данных'}</small>
            </div>
          </div>

          <div className={styles.formulaLabGroupScores}>
            {(simulation?.summary?.groupBreakdown ?? simulation?.groupScores ?? []).slice(0, 6).map((group, index) => (
              <div key={group.groupCode ?? index}>
                <span>{group.groupName ?? group.groupCode ?? 'Группа'}</span>
                <strong>{formatNumber(group.normalizedScore, 2)}</strong>
              </div>
            ))}
          </div>

          {sourceRunId ? (
            <div className={styles.formulaLabRunLinks}>
              <span>ID запуска: {sourceRunId}</span>
              <Button type="button" onClick={() => onOpenRunInspector(sourceRunId)}>
                <Activity size={15} />
                Инспектор запуска
              </Button>
              <Button type="button" onClick={() => onOpenRunLineage(sourceRunId)}>
                <GitBranch size={15} />
                Связи запуска
              </Button>
            </div>
          ) : null}

          <div className={styles.formulaLabBlockTitle}>Срабатывания жестких ограничений</div>
          <div className={styles.formulaLabGateList}>
            {(simulation?.hardGateResults ?? []).length ? (
              simulation?.hardGateResults.map((gate, index) => (
                <div key={`${gate.metricCode ?? gate.groupCode}-${index}`} className={styles.formulaLabGateRow}>
                  <span>{gate.metricName ?? gate.groupName ?? gate.metricCode ?? gate.groupCode ?? 'Жесткое ограничение'}</span>
                  <span>{gate.operator ?? '<='} {formatNumber(gate.failThreshold, 3)}</span>
                  <span>{formatNumber(gate.actualValue ?? gate.rawValue, 3)}</span>
                  <strong className={hardGateTone(gate.passed)}>{gate.passed ? 'ОК' : gate.statusLabel ?? 'Нарушено'}</strong>
                </div>
              ))
            ) : (
              <div className={styles.emptyInline}>Жесткие ограничения не заданы или не сработали.</div>
            )}
          </div>

          <div className={styles.formulaLabBlockTitle}>Анализ чувствительности</div>
          <div className={styles.formulaLabSensitivityList}>
            {sensitivityRows.length ? (
              sensitivityRows.slice(0, 10).map((row) => {
                const width = maxSensitivityImpact ? Math.max(4, Math.round(((row.maxAbsImpact ?? 0) / maxSensitivityImpact) * 100)) : 0;
                const positive = (row.plusScoreDelta ?? row.minusScoreDelta ?? 0) >= 0;
                return (
                  <div key={row.metricCode} className={styles.formulaLabSensitivityRow}>
                    <span>{row.metricName ?? row.metricCode}</span>
                    <div className={styles.formulaLabSensitivityTrack}>
                      <i
                        className={cspClassName({ width: `${width}%` }, positive ? styles.formulaLabSensitivityPositive : styles.formulaLabSensitivityNegative)}
                      />
                    </div>
                    <strong>{formatSigned(row.maxAbsImpact)}</strong>
                    <small>{sensitivityLabel(row.direction)}</small>
                  </div>
                );
              })
            ) : (
              <div className={styles.emptyInline}>Чувствительность появится после первого успешного пересчета.</div>
            )}
          </div>

          <div className={styles.formulaLabBlockTitle}>Сравнение сценариев</div>
          <div className={styles.formulaLabScenarioList}>
            <div className={styles.formulaLabScenarioRow}>
              <span>Текущий расчет</span>
              <strong>{formatNumber(simulation?.totalScore, 2)}</strong>
              <small>—</small>
              <StatusPill value={verdict} />
            </div>
            {scenarios.slice(0, 5).map((scenario) => {
              const delta = scenario.totalScore != null && simulation?.totalScore != null
                ? scenario.totalScore - simulation.totalScore
                : null;
              return (
                <div key={scenario.id} className={styles.formulaLabScenarioRow}>
                  <span>{scenario.name}</span>
                  <strong>{formatNumber(scenario.totalScore, 2)}</strong>
                  <small>{formatSigned(delta)}</small>
                  <StatusPill value={String(scenario.verdict ?? 'no_data')} />
                </div>
              );
            })}
          </div>
        </section>
      </div>
    </div>
  );
};
