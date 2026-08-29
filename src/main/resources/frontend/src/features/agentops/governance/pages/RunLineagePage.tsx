import { cspClassName } from '../../../../security/cspDynamicStyles';
import React, { useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  Circle,
  FileText,
  GitBranch,
  Search,
  ShieldCheck,
  Star,
  XCircle,
} from 'lucide-react';
import { ScoreBadge } from '../components/atoms/ScoreBadge';
import { StatusPill } from '../components/atoms/StatusPill';
import { FilterBar } from '../components/molecules/FilterBar';
import { SectionPanel } from '../components/molecules/SectionPanel';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { useRunLineage } from '../hooks/useAgentOpsGovernanceQueries';
import { RunLineageContribution, RunLineageEventRow, RunLineageResponse } from '../types';
import { useRouter } from '../../../../hooks/useRouter';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Input, Label, SearchBox, Select } from '../components/GovernanceControls';

type ImpactFilter = 'all' | 'negative' | 'positive';
type StatusFilter = 'all' | 'failed';
type SortMode = 'time' | 'impact';

const stageLabels: Record<string, string> = {
  run_event: 'Событие запуска',
  raw_signal: 'Исходный сигнал',
  derived_signal: 'Производный сигнал',
  metric_score: 'Оценка метрики',
  group_score: 'Оценка группы',
  final_score: 'Итоговая оценка',
  verdict: 'Вердикт',
};

const legendLabels: Record<string, string> = {
  run_event: 'События',
  raw_signal: 'Исходные сигналы',
  derived_signal: 'Производные сигналы',
  metric: 'Метрики',
  group: 'Группы',
  score: 'Итоговая оценка',
  verdict: 'Вердикт',
};

const lineageTypeLabels: Record<string, string> = {
  run_event: 'событие запуска',
  raw_signal: 'исходный сигнал',
  transformation_rule: 'правило преобразования',
  derived_signal: 'производный сигнал',
  metric: 'метрика',
  group: 'группа',
  final_score: 'итоговая оценка',
  verdict: 'вердикт',
};

const eventTypeLabels: Record<string, string> = {
  prompt_sent: 'Отправка промпта',
  model_response: 'Ответ модели',
  tool_call: 'Вызов инструмента',
  tool_error: 'Ошибка инструмента',
  retry_attempt: 'Повторная попытка',
  citation_extraction: 'Извлечение цитат',
  scenario_assertion: 'Проверка сценария',
  reviewer_approval: 'Подтверждение ревьюера',
  metric_result: 'Результат метрики',
  trace: 'Трасса',
  traceability: 'Трассируемость',
};

const artifactTypeLabels: Record<string, string> = {
  trace: 'трасса',
  traceability: 'трассируемость',
  json: 'json-артефакт',
  requirement: 'требование',
  metric_result: 'результат метрики',
  audit_event: 'аудит-событие',
};

const verdictLabels: Record<string, string> = {
  pass: 'Пройдено',
  warn: 'Предупреждение',
  fail: 'Провалено',
  blocked: 'Заблокировано',
  no_data: 'Нет данных',
};

const textLabels: Record<string, string> = {
  'Run Event': 'Событие запуска',
  'Raw Signal': 'Исходный сигнал',
  'Derived Signal': 'Производный сигнал',
  'Metric Score': 'Оценка метрики',
  'Group Score': 'Оценка группы',
  'Final Score': 'Итоговая оценка',
  Verdict: 'Вердикт',
  'Raw signals': 'Исходные сигналы',
  Metrics: 'Метрики',
  'Trace evidence': 'Доказательство трассировки',
  'Trace Links': 'Связи трассировки',
  'Trace Coverage': 'Покрытие трассировки',
  Traceability: 'Трассируемость',
  Quality: 'Качество',
  'Traceability contribution kept the verdict above the pass threshold.':
    'Вклад трассируемости удержал вердикт выше порога прохождения.',
};

const display = (value?: string | null): string => (value && value.trim() ? value : '—');

const translateText = (value?: string | null): string => {
  const text = display(value);
  return textLabels[text] ?? text;
};

const formatNumber = (value?: number | null, digits = 2): string =>
  value === undefined || value === null
    ? '—'
    : new Intl.NumberFormat('ru-RU', {
      maximumFractionDigits: digits,
      minimumFractionDigits: value % 1 === 0 ? 0 : Math.min(2, digits),
    }).format(value);

const formatPercent = (value?: number | null): string => {
  if (value === undefined || value === null) {
    return '—';
  }
  const normalized = Math.abs(value) <= 1 ? value * 100 : value;
  return `${formatNumber(normalized, 1)}%`;
};

const formatDateTime = (value?: string | null): string =>
  value ? new Intl.DateTimeFormat('ru-RU', { dateStyle: 'short', timeStyle: 'medium' }).format(new Date(value)) : '—';

const formatDuration = (durationMs?: number | null): string => {
  if (!durationMs) {
    return '—';
  }
  const totalSeconds = Math.round(durationMs / 1000);
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return minutes > 0 ? `${minutes} мин ${seconds} с` : `${seconds} с`;
};

const normalizeKey = (value?: string | null): string => value?.trim().toLowerCase() ?? '';

const localized = (dictionary: Record<string, string>, value?: string | null): string =>
  dictionary[normalizeKey(value)] ?? display(value);

const stageValue = (stage: RunLineageResponse['pipelineStages'][number]): string => {
  if (stage.count !== undefined && stage.count !== null) {
    return `${stage.count}`;
  }
  if (stage.score !== undefined && stage.score !== null) {
    return formatNumber(stage.score, 2);
  }
  return localized(verdictLabels, stage.verdict);
};

const stringifyValue = (value: unknown): string => {
  if (value === undefined || value === null) {
    return '—';
  }
  if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') {
    return String(value);
  }
  try {
    return JSON.stringify(value);
  } catch {
    return String(value);
  }
};

const statusIcon = (status?: string | null) => {
  const normalized = (status ?? '').toLowerCase();
  if (normalized.includes('pass') || normalized.includes('completed')) {
    return <CheckCircle2 size={16} />;
  }
  if (normalized.includes('warn')) {
    return <AlertTriangle size={16} />;
  }
  if (normalized.includes('fail') || normalized.includes('block')) {
    return <XCircle size={16} />;
  }
  return <Circle size={16} />;
};

const impactClass = (value?: number | null): string => {
  if ((value ?? 0) < 0) {
    return styles.lineageImpactNegative;
  }
  if ((value ?? 0) > 0) {
    return styles.lineageImpactPositive;
  }
  return styles.lineageImpactNeutral;
};

const isFailedStatus = (status?: string | null): boolean => {
  const normalized = (status ?? '').toLowerCase();
  return normalized.includes('fail') || normalized.includes('warn') || normalized.includes('block') || normalized.includes('no_data');
};

const selectedMatchesRow = (row: RunLineageEventRow, selectedCode?: string | null): boolean => {
  const normalized = selectedCode?.toLowerCase();
  return Boolean(normalized && [row.rawSignalCode, row.derivedSignalCode, row.metricCode].some((value) => value?.toLowerCase() === normalized));
};

const buildSearch = (params: Record<string, string | undefined>): string => {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value?.trim()) {
      search.set(key, value.trim());
    }
  });
  const query = search.toString();
  return query ? `?${query}` : '';
};

export const RunLineagePage: React.FC = () => {
  const { search, navigate } = useRouter();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const appliedRunId = searchParams.get('runId')?.trim() ?? '';
  const appliedModelVersionId = searchParams.get('modelVersionId')?.trim() ?? '';
  const appliedProjectId = searchParams.get('projectId')?.trim() ?? '';
  const appliedSelectedSignalCode = searchParams.get('selectedSignalCode')?.trim() ?? '';
  const appliedSelectedMetricCode = searchParams.get('selectedMetricCode')?.trim() ?? '';

  const [runIdInput, setRunIdInput] = useState(appliedRunId);
  const [modelVersionIdInput, setModelVersionIdInput] = useState(appliedModelVersionId);
  const [projectIdInput, setProjectIdInput] = useState(appliedProjectId);
  const [selectedSignalInput, setSelectedSignalInput] = useState(appliedSelectedSignalCode);
  const [selectedMetricInput, setSelectedMetricInput] = useState(appliedSelectedMetricCode);
  const [impactFilter, setImpactFilter] = useState<ImpactFilter>('all');
  const [statusFilter, setStatusFilter] = useState<StatusFilter>('all');
  const [groupFilter, setGroupFilter] = useState('');
  const [sortMode, setSortMode] = useState<SortMode>('time');

  useEffect(() => {
    setRunIdInput(appliedRunId);
    setModelVersionIdInput(appliedModelVersionId);
    setProjectIdInput(appliedProjectId);
    setSelectedSignalInput(appliedSelectedSignalCode);
    setSelectedMetricInput(appliedSelectedMetricCode);
  }, [appliedRunId, appliedModelVersionId, appliedProjectId, appliedSelectedSignalCode, appliedSelectedMetricCode]);

  const query = useMemo(
    () => ({
      modelVersionId: appliedModelVersionId || undefined,
      projectId: appliedProjectId || undefined,
      selectedSignalCode: appliedSelectedSignalCode || undefined,
      selectedMetricCode: appliedSelectedMetricCode || undefined,
    }),
    [appliedModelVersionId, appliedProjectId, appliedSelectedSignalCode, appliedSelectedMetricCode]
  );

  const lineageQuery = useRunLineage(appliedRunId, query);
  const lineage = lineageQuery.data;

  const groups = useMemo(
    () => Array.from(new Set((lineage?.eventRows ?? []).map((row) => row.groupCode).filter(Boolean) as string[])).sort(),
    [lineage?.eventRows]
  );

  const visibleRows = useMemo(() => {
    const rows = [...(lineage?.eventRows ?? [])];
    return rows
      .filter((row) => {
        if (groupFilter && row.groupCode !== groupFilter) {
          return false;
        }
        if (impactFilter === 'negative' && !((row.verdictImpact ?? row.metricImpact ?? 0) < 0)) {
          return false;
        }
        if (impactFilter === 'positive' && !((row.verdictImpact ?? row.metricImpact ?? 0) > 0)) {
          return false;
        }
        if (statusFilter === 'failed' && !isFailedStatus(row.eventStatus)) {
          return false;
        }
        return true;
      })
      .sort((left, right) => {
        if (sortMode === 'impact') {
          return Math.abs(right.verdictImpact ?? right.metricImpact ?? 0) - Math.abs(left.verdictImpact ?? left.metricImpact ?? 0);
        }
        return new Date(left.eventTime ?? 0).getTime() - new Date(right.eventTime ?? 0).getTime();
      });
  }, [groupFilter, impactFilter, lineage?.eventRows, sortMode, statusFilter]);

  const applySearch = () => {
    navigate(`/agentops/run-lineage${buildSearch({
      runId: runIdInput,
      modelVersionId: modelVersionIdInput,
      projectId: projectIdInput,
      selectedSignalCode: selectedSignalInput,
      selectedMetricCode: selectedMetricInput,
    })}`);
  };

  const selectRow = (row: RunLineageEventRow) => {
    const selectedSignalCode = row.derivedSignalCode || row.rawSignalCode || '';
    const selectedMetricCode = row.metricCode || '';
    navigate(`/agentops/run-lineage${buildSearch({
      runId: appliedRunId,
      modelVersionId: appliedModelVersionId,
      projectId: appliedProjectId,
      selectedSignalCode,
      selectedMetricCode,
    })}`);
  };

  const selectedCode = lineage?.selectedSignal?.selectedCode;

  return (
    <AgentOpsGovernanceTemplate
      title="Трассируемость запуска"
      subtitle="Путь от событий запуска к сигналам, метрикам, итоговой оценке и вердикту."
    >
      <FilterBar isRefreshing={lineageQuery.isFetching} onRefresh={() => void lineageQuery.refetch()}>
        <Label className={styles.filterControl}>
          Идентификатор запуска
          <SearchBox
            className={styles.inputWithIcon}
            size="medium"
            value={runIdInput}
            onChange={(event) => setRunIdInput(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === 'Enter') {
                applySearch();
              }
            }}
            placeholder="UUID запуска"
            aria-label="Поиск запуска по UUID"
          />
        </Label>
        <Label className={styles.filterControl}>
          Версия модели
          <Input
            className={styles.input}
            value={modelVersionIdInput}
            onChange={(event) => setModelVersionIdInput(event.target.value)}
            placeholder="опционально"
          />
        </Label>
        <Label className={styles.filterControl}>
          Проект
          <Input
            className={styles.input}
            value={projectIdInput}
            onChange={(event) => setProjectIdInput(event.target.value)}
            placeholder="опционально"
          />
        </Label>
        <Label className={styles.filterControl}>
          Сигнал
          <Input
            className={styles.input}
            value={selectedSignalInput}
            onChange={(event) => setSelectedSignalInput(event.target.value)}
            placeholder="trace_coverage"
          />
        </Label>
        <Button type="button" className={styles.primaryButton} onClick={applySearch}>
          <Search size={16} />
          Открыть
        </Button>
        <Button
          type="button"
          className={styles.secondaryButton}
          onClick={() => navigate(`/agentops/run-inspector${buildSearch({
            runId: appliedRunId || runIdInput,
            modelVersionId: appliedModelVersionId || modelVersionIdInput,
            projectId: appliedProjectId || projectIdInput,
            selectedSignalCode: appliedSelectedSignalCode || selectedSignalInput,
            selectedMetricCode: appliedSelectedMetricCode || selectedMetricInput,
          })}`)}
          disabled={!appliedRunId && !runIdInput.trim()}
        >
          <Search size={16} />
          Инспектор
        </Button>
        <Button
          type="button"
          className={styles.secondaryButton}
          onClick={() => navigate(`/agentops/evidence-trace${buildSearch({
            runId: appliedRunId || runIdInput,
            modelVersionId: appliedModelVersionId || modelVersionIdInput,
            projectId: appliedProjectId || projectIdInput,
            selectedMetricCode: appliedSelectedMetricCode || selectedMetricInput,
          })}`)}
          disabled={!appliedRunId && !runIdInput.trim()}
        >
          <FileText size={16} />
          Доказательства
        </Button>
      </FilterBar>

      {!appliedRunId ? (
        <div className={styles.inspectorEmptyState}>
          <GitBranch size={28} />
          <strong>Укажите ID запуска</strong>
          <span>Трассируемость открывается из конкретного результата, где уже известен ID запуска.</span>
          <Button type="button" className={styles.secondaryButton} onClick={() => navigate('/ai-agent-testing')}>
            Открыть результаты запусков
          </Button>
        </div>
      ) : null}

      {appliedRunId && lineageQuery.isLoading ? <div className={styles.loadingState}>Загрузка трассируемости...</div> : null}
      {appliedRunId && lineageQuery.error instanceof Error ? (
        <div className={styles.errorState}>{lineageQuery.error.message}</div>
      ) : null}

      {lineage ? (
        <>
          <section className={styles.lineageHeaderStrip}>
            <div>
              <span className={styles.kpiTitle}>Статус</span>
              <StatusPill value={lineage.runHeader.status} />
            </div>
            <div>
              <span className={styles.kpiTitle}>Дата</span>
              <strong>{formatDateTime(lineage.runHeader.startedAt ?? lineage.runHeader.calculatedAt)}</strong>
            </div>
            <div>
              <span className={styles.kpiTitle}>Агент</span>
              <strong>{display(lineage.runHeader.agentName)}</strong>
            </div>
            <div>
              <span className={styles.kpiTitle}>Сценарий</span>
              <strong>{display(lineage.runHeader.scenario)}</strong>
            </div>
            <div>
              <span className={styles.kpiTitle}>Длительность</span>
              <strong>{formatDuration(lineage.runHeader.durationMs)}</strong>
            </div>
            <div>
              <span className={styles.kpiTitle}>Вердикт</span>
              <ScoreBadge value={lineage.runHeader.verdict ?? 'no_data'} />
            </div>
          </section>

          <div className={styles.lineagePipeline}>
            {lineage.pipelineStages.map((stage, index) => (
              <React.Fragment key={stage.code}>
                <div className={styles.lineageStage}>
                  <span className={styles.lineageStageIcon}>
                    {stage.code === 'final_score' ? <Star size={18} /> : stage.code === 'verdict' ? <ShieldCheck size={18} /> : <GitBranch size={18} />}
                  </span>
                  <strong>{stageLabels[stage.code] ?? translateText(stage.label)}</strong>
                  <span>{stageValue(stage)}</span>
                </div>
                {index < lineage.pipelineStages.length - 1 ? <span className={styles.lineageStageConnector}>→</span> : null}
              </React.Fragment>
            ))}
          </div>

          <div className={styles.legendRow}>
            {lineage.legend.map((item) => (
              <span key={item.code} className={styles.legendItem}>
                <span  className={cspClassName({ backgroundColor: item.color }, styles.legendDot)} />
                {legendLabels[item.code] ?? translateText(item.label)}
              </span>
            ))}
          </div>

          <div className={styles.layout}>
            <div className={styles.mainColumn}>
              <FilterBar>
                <Label className={styles.filterControl}>
                  Вклад
                  <Select value={impactFilter} onChange={(event) => setImpactFilter(event.target.value as ImpactFilter)}>
                    <option value="all">Все</option>
                    <option value="negative">Отрицательный</option>
                    <option value="positive">Положительный</option>
                  </Select>
                </Label>
                <Label className={styles.filterControl}>
                  Статус
                  <Select value={statusFilter} onChange={(event) => setStatusFilter(event.target.value as StatusFilter)}>
                    <option value="all">Все</option>
                    <option value="failed">Риски</option>
                  </Select>
                </Label>
                <Label className={styles.filterControl}>
                  Группа
                  <Select value={groupFilter} onChange={(event) => setGroupFilter(event.target.value)}>
                    <option value="">Все группы</option>
                    {groups.map((group) => (
                      <option key={group} value={group}>{group}</option>
                    ))}
                  </Select>
                </Label>
                <Label className={styles.filterControl}>
                  Сортировка
                  <Select value={sortMode} onChange={(event) => setSortMode(event.target.value as SortMode)}>
                    <option value="time">По времени</option>
                    <option value="impact">По вкладу</option>
                  </Select>
                </Label>
              </FilterBar>

              <SectionPanel title="Поток событий и вкладов" subtitle={`${visibleRows.length} из ${lineage.eventRows.length} строк`}>
                <div className={styles.tableWrap}>
                  <table className={`${styles.dataTable} ${styles.lineageTable}`}>
                    <thead>
                      <tr>
                        <th>#</th>
                        <th>Событие</th>
                        <th>Исходный сигнал</th>
                        <th>Преобразование</th>
                        <th>Производный сигнал</th>
                        <th>Вклад метрики</th>
                        <th>Вклад веса</th>
                        <th>Вклад в вердикт</th>
                        <th>Доказательство</th>
                      </tr>
                    </thead>
                    <tbody>
                      {visibleRows.map((row) => (
                        <tr
                          key={`${row.index}-${row.metricCode ?? row.derivedSignalCode ?? row.eventId}`}
                          className={selectedMatchesRow(row, selectedCode) ? styles.selectedTableRow : undefined}
                          onClick={() => selectRow(row)}
                        >
                          <td>{row.index}</td>
                          <td>
                            <div className={styles.lineageEventCell}>
                              <span className={styles.lineageStatusIcon}>{statusIcon(row.eventStatus)}</span>
                              <span>
                                <strong>{localized(eventTypeLabels, row.eventType)}</strong>
                                <small>{formatDateTime(row.eventTime)}</small>
                              </span>
                            </div>
                          </td>
                          <td>
                            <strong>{display(row.rawSignalCode)}</strong>
                            <small className={styles.emptyInline}>{stringifyValue(row.rawValue)}</small>
                          </td>
                          <td>{display(row.transformationRule)}</td>
                          <td>
                            <strong>{display(row.derivedSignalCode)}</strong>
                            <small className={styles.emptyInline}>{formatNumber(row.derivedValue, 4)}</small>
                          </td>
                          <td className={impactClass(row.metricImpact)}>{formatNumber(row.metricImpact, 3)}</td>
                          <td className={impactClass(row.weightImpact)}>{formatNumber(row.weightImpact, 3)}</td>
                          <td className={impactClass(row.verdictImpact)}>{formatNumber(row.verdictImpact, 3)}</td>
                          <td>{display(row.evidenceObjectLabel)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
                {visibleRows.length === 0 ? <span className={styles.emptyInline}>Нет строк под выбранные фильтры.</span> : null}
              </SectionPanel>
            </div>

            <aside className={styles.sideColumn}>
              <SectionPanel title="Линейка выбранного сигнала" subtitle={translateText(lineage.selectedSignal.label)}>
                <div className={styles.lineageSelectedSummary}>
                  <strong>{display(lineage.selectedSignal.selectedCode)}</strong>
                  <StatusPill value={lineage.selectedSignal.status ?? 'no_data'} />
                  <span>{formatNumber(lineage.selectedSignal.value, 4)}</span>
                  <span className={impactClass(lineage.selectedSignal.contribution)}>
                    {formatNumber(lineage.selectedSignal.contribution, 3)}
                  </span>
                </div>
                <div className={styles.lineageChain}>
                  {lineage.selectedSignal.chain.map((step, index) => (
                    <div key={`${step.type}-${step.code}-${index}`} className={styles.lineageChainStep}>
                      <span>{index + 1}</span>
                      <div>
                        <strong>{translateText(step.label)}</strong>
                        <small>{display(step.code)} · {localized(lineageTypeLabels, step.type)}</small>
                      </div>
                      {step.value !== undefined && step.value !== null ? <em>{formatNumber(step.value, 4)}</em> : null}
                    </div>
                  ))}
                </div>
              </SectionPanel>

              <SectionPanel title="Почему такой вердикт">
                <p className={styles.lineageExplanation}>
                  {lineage.scoreExplanation.explanation ? translateText(lineage.scoreExplanation.explanation) : 'Нет рассчитанного объяснения.'}
                </p>
                <div className={styles.drawerThresholdGrid}>
                  <div>
                    <span>Порог прохождения</span>
                    <strong>{formatNumber(lineage.scoreExplanation.thresholds?.pass, 2)}</strong>
                  </div>
                  <div>
                    <span>Порог предупреждения</span>
                    <strong>{formatNumber(lineage.scoreExplanation.thresholds?.warn, 2)}</strong>
                  </div>
                  <div>
                    <span>Итог</span>
                    <strong>{formatNumber(lineage.scoreExplanation.totalScore, 2)}</strong>
                  </div>
                  <div>
                    <span>Доля</span>
                    <strong>{formatPercent(lineage.scoreExplanation.totalScoreRatio)}</strong>
                  </div>
                </div>
                <ContributorList title="Позитивные драйверы" items={lineage.scoreExplanation.topPositiveDrivers} />
                <ContributorList title="Негативные драйверы" items={lineage.scoreExplanation.topNegativeDrivers} negative />
              </SectionPanel>

              <SectionPanel title="Связанные артефакты" subtitle={`${lineage.relatedArtifacts.length}`}>
                <div className={styles.artifactList}>
                  {lineage.relatedArtifacts.slice(0, 8).map((artifact, index) => (
                    <div key={`${artifact.uri ?? artifact.name}-${index}`} className={styles.artifactItem}>
                      <strong>{translateText(artifact.name)}</strong>
                      <span>{localized(artifactTypeLabels, artifact.artifactType)} · {display(artifact.uri)}</span>
                    </div>
                  ))}
                  {lineage.relatedArtifacts.length === 0 ? <span className={styles.emptyInline}>Нет связанных артефактов.</span> : null}
                </div>
              </SectionPanel>
            </aside>
          </div>
        </>
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};

const ContributorList: React.FC<{ title: string; items: RunLineageContribution[]; negative?: boolean }> = ({ title, items, negative = false }) => (
  <div className={styles.lineageContributorBlock}>
    <h3>{title}</h3>
    {items.length === 0 ? <span className={styles.emptyInline}>Нет данных.</span> : null}
    {items.map((item) => (
      <div key={`${title}-${item.metricCode}`} className={styles.lineageContributorRow}>
        <span>
          <strong>{translateText(item.metricName ?? item.metricCode)}</strong>
          <small>{translateText(item.groupName ?? item.groupCode)}</small>
        </span>
        <em className={impactClass(negative ? -(item.contributionLoss ?? 0) : item.contribution)}>
          {negative ? `-${formatNumber(item.contributionLoss, 3)}` : `+${formatNumber(item.contribution, 3)}`}
        </em>
      </div>
    ))}
  </div>
);
