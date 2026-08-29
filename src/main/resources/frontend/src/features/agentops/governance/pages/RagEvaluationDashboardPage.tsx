import { cspClassName } from '../../../../security/cspDynamicStyles';
import React, { useEffect, useMemo, useState } from 'react';
import {
  AlertTriangle,
  ArrowUpRight,
  BookOpen,
  Box,
  FileQuestion,
  FileSearch,
  Network,
  Search,
  ShieldCheck,
  SlidersHorizontal,
  Zap,
} from 'lucide-react';
import { useRagEvaluationDashboard } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import type { RagEvaluationDashboardResponse } from '../types';
import { useRouter } from '../../../../hooks/useRouter';
import styles from './RagEvaluationDashboardPage.module.css';
import { Button, Input, Label, Select } from '../components/GovernanceControls';

const toDateInput = (date: Date): string => date.toISOString().slice(0, 10);
const startOfDayIso = (value: string): string | undefined => (value ? `${value}T00:00:00.000Z` : undefined);
const endOfDayIso = (value: string): string | undefined => (value ? `${value}T23:59:59.999Z` : undefined);
const readParam = (name: string, fallback = ''): string => {
  if (typeof window === 'undefined') {
    return fallback;
  }
  return new URLSearchParams(window.location.search).get(name) ?? fallback;
};
const readOptionalParam = (name: string): string | undefined => readParam(name, '') || undefined;
const readDateParam = (name: string, fallback: string): string => {
  const value = readParam(name, fallback);
  return /^\d{4}-\d{2}-\d{2}/.test(value) ? value.slice(0, 10) : fallback;
};
const defaultStartDate = (): string => {
  const date = new Date();
  date.setDate(date.getDate() - 6);
  return toDateInput(date);
};
const defaultCompareStartDate = (): string => {
  const date = new Date();
  date.setDate(date.getDate() - 13);
  return toDateInput(date);
};
const defaultCompareEndDate = (): string => {
  const date = new Date();
  date.setDate(date.getDate() - 7);
  return toDateInput(date);
};

const iconByKey: Record<string, React.ReactNode> = {
  'file-search': <FileSearch size={16} />,
  'shield-search': <ShieldCheck size={16} />,
  box: <Box size={16} />,
  network: <Network size={16} />,
  'file-x': <FileQuestion size={16} />,
  alert: <AlertTriangle size={16} />,
  search: <Search size={16} />,
  shield: <ShieldCheck size={16} />,
  book: <BookOpen size={16} />,
  bolt: <Zap size={16} />,
  'shield-check': <ShieldCheck size={16} />,
};

const statusClass = (status?: string | null): string => {
  const value = (status ?? '').toLowerCase();
  if (['ok', 'pass', 'passed', 'success'].includes(value)) {
    return styles.statusOk;
  }
  if (['warn', 'warning'].includes(value)) {
    return styles.statusWarn;
  }
  if (['fail', 'failed', 'critical'].includes(value)) {
    return styles.statusFail;
  }
  return styles.statusNoData;
};

const statusLabel = (status?: string | null): string => {
  const value = (status ?? '').toLowerCase();
  if (['ok', 'pass', 'passed', 'success'].includes(value)) {
    return 'Норма';
  }
  if (['warn', 'warning'].includes(value)) {
    return 'Внимание';
  }
  if (['fail', 'failed', 'critical'].includes(value)) {
    return 'Провал';
  }
  return 'Нет данных';
};

const formatScore = (value?: number | null): string => (value === null || value === undefined ? '-' : value.toFixed(2));
const formatPercent = (value?: number | null): string => (value === null || value === undefined ? '-' : `${Math.round(value * 100)}%`);
const formatValue = (value?: number | null, unit?: string | null): string => {
  if (value === null || value === undefined) {
    return '-';
  }
  if (unit === 'мс') {
    return Math.round(value).toLocaleString('ru-RU');
  }
  if (unit === '$') {
    return value.toFixed(3);
  }
  return value >= 10 ? value.toFixed(0) : value.toFixed(2);
};
const formatDelta = (value?: number | null): string => {
  if (value === null || value === undefined) {
    return '—';
  }
  const sign = value > 0 ? '+' : '';
  return `${sign}${value >= 10 || value <= -10 ? value.toFixed(0) : value.toFixed(2)}`;
};

const groupRows = (data?: RagEvaluationDashboardResponse) =>
  (data?.metrics.groups ?? []).map((group) => ({
    group,
    rows: (data?.metrics.rows ?? []).filter((row) => row.groupCode === group.code),
  }));

export const RagEvaluationDashboardPage: React.FC = () => {
  const { navigate } = useRouter();
  const [agentName, setAgentName] = useState(() => readParam('agentName'));
  const [scenarioPackageCode, setScenarioPackageCode] = useState(() => readParam('scenarioPackageCode', 'all'));
  const [segment, setSegment] = useState(() => readParam('segment', 'all'));
  const [environment, setEnvironment] = useState(() => readParam('environment', 'all'));
  const [selectedMetricCode, setSelectedMetricCode] = useState<string | undefined>(() => readOptionalParam('selectedMetricCode'));
  const [activeRailTab, setActiveRailTab] = useState(() => readParam('railTab', 'answer'));
  const [activeMetricTab, setActiveMetricTab] = useState(() => readParam('metricTab', 'metrics'));
  const [startDate, setStartDate] = useState(() => readDateParam('start', defaultStartDate()));
  const [endDate, setEndDate] = useState(() => readDateParam('end', toDateInput(new Date())));
  const [compareStartDate, setCompareStartDate] = useState(() => readDateParam('compareStart', defaultCompareStartDate()));
  const [compareEndDate, setCompareEndDate] = useState(() => readDateParam('compareEnd', defaultCompareEndDate()));

  const query = useMemo(
    () => ({
      agentName: agentName || undefined,
      scenarioPackageCode: scenarioPackageCode === 'all' ? undefined : scenarioPackageCode,
      segment: segment === 'all' ? undefined : segment,
      environment: environment === 'all' ? undefined : environment,
      start: startOfDayIso(startDate),
      end: endOfDayIso(endDate),
      compareStart: startOfDayIso(compareStartDate),
      compareEnd: endOfDayIso(compareEndDate),
      selectedMetricCode,
    }),
    [agentName, compareEndDate, compareStartDate, endDate, environment, scenarioPackageCode, segment, selectedMetricCode, startDate]
  );

  useEffect(() => {
    if (typeof window === 'undefined') {
      return;
    }
    const params = new URLSearchParams();
    const setParam = (name: string, value?: string, omitValue?: string) => {
      const normalized = value?.trim();
      if (normalized && normalized !== omitValue) {
        params.set(name, normalized);
      }
    };

    setParam('agentName', agentName);
    setParam('scenarioPackageCode', scenarioPackageCode, 'all');
    setParam('segment', segment, 'all');
    setParam('environment', environment, 'all');
    setParam('start', startDate);
    setParam('end', endDate);
    setParam('compareStart', compareStartDate);
    setParam('compareEnd', compareEndDate);
    setParam('selectedMetricCode', selectedMetricCode);
    setParam('railTab', activeRailTab, 'answer');
    setParam('metricTab', activeMetricTab, 'metrics');

    const search = params.toString();
    const nextUrl = `${window.location.pathname}${search ? `?${search}` : ''}${window.location.hash}`;
    const currentUrl = `${window.location.pathname}${window.location.search}${window.location.hash}`;
    if (nextUrl !== currentUrl) {
      window.history.replaceState(null, '', nextUrl);
    }
  }, [activeMetricTab, activeRailTab, agentName, compareEndDate, compareStartDate, endDate, environment, scenarioPackageCode, segment, selectedMetricCode, startDate]);

  const dashboardQuery = useRagEvaluationDashboard(query);
  const data = dashboardQuery.data;
  const score = data?.scoreSummary.weightedScore ?? 0;
  const donutScore = Math.max(0, Math.min(100, Math.round(score * 100)));

  const agentOptions = data?.filters.agents ?? [];
  const packageOptions = data?.filters.scenarioPackages ?? [{ value: 'all', label: 'Все сценарии' }];
  const segmentOptions = data?.filters.segments ?? [{ value: 'all', label: 'Все' }];
  const environmentOptions = data?.filters.environments ?? [{ value: 'all', label: 'Все окружения' }];
  const showSegmentFilter = segmentOptions.length > 1 || segment !== 'all';
  const metricTabs = [
    { code: 'metrics', label: `Метрики (${data?.metrics.rows.length ?? 19})` },
    { code: 'trends', label: 'Тренды' },
    { code: 'versions', label: 'Сравнение версий' },
    { code: 'slices', label: 'Срезы' },
    { code: 'calibration', label: 'Калибровка аудиторов' },
    { code: 'settings', label: 'Настройки метрик' },
  ];

  return (
    <AgentOpsGovernanceTemplate title="RAG Оценка" subtitle="" hideHeader>
      <div className={styles.page}>
        <header className={styles.header}>
          <div>
            <nav className={styles.breadcrumbs} aria-label="AgentOps breadcrumbs">
              <span>Агенты</span>
              <span>›</span>
              <span>{data?.filters.selected.agentName ?? (agentName || 'Агент не выбран')}</span>
              <span>›</span>
              <span>Оценка</span>
              <span>›</span>
              <span className={styles.breadcrumbActive}>RAG Оценка</span>
            </nav>
            <h1 className={styles.title}>{data?.header.title ?? 'RAG Оценка - как измеряются агенты'}</h1>
            <p className={styles.subtitle}>
              {data?.header.subtitle ??
                'Набор метрик для комплексной оценки качества RAG-агентов: ретривал, цитаты, трассировки ответов, аудит источников и свежесть знаний.'}
            </p>
          </div>
          <div className={styles.periodControls}>
            <Input className={styles.dateInput} type="date" value={startDate} onChange={(event) => setStartDate(event.target.value)} aria-label="Начало периода" />
            <Input className={styles.dateInput} type="date" value={endDate} onChange={(event) => setEndDate(event.target.value)} aria-label="Конец периода" />
            <Input
              className={styles.dateInput}
              type="date"
              value={compareStartDate}
              onChange={(event) => setCompareStartDate(event.target.value)}
              aria-label="Начало периода сравнения"
            />
            <Input
              className={styles.dateInput}
              type="date"
              value={compareEndDate}
              onChange={(event) => setCompareEndDate(event.target.value)}
              aria-label="Конец периода сравнения"
            />
          </div>
        </header>

        <section className={styles.filterBar} aria-label="Фильтры RAG оценки">
          <Label className={styles.field}>
            <span className={styles.fieldLabel}>Агент</span>
            <Input
              className={styles.input}
              list="rag-agent-options"
              value={agentName}
              onChange={(event) => setAgentName(event.target.value)}
              placeholder={agentOptions[0]?.label ?? 'Введите имя агента'}
            />
            <datalist id="rag-agent-options">
              {agentOptions.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </datalist>
          </Label>
          <Label className={styles.field}>
            <span className={styles.fieldLabel}>Версия</span>
            <Select className={styles.select} disabled>
              <option>{data?.filters.selected.modelVersionId ?? 'Авто'}</option>
            </Select>
          </Label>
          <Label className={styles.field}>
            <span className={styles.fieldLabel}>Датасет / Сценарный пак</span>
            <Select className={styles.select} value={scenarioPackageCode} onChange={(event) => setScenarioPackageCode(event.target.value)}>
              {packageOptions.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </Select>
          </Label>
          {showSegmentFilter ? (
            <Label className={styles.field}>
              <span className={styles.fieldLabel}>Сегмент запросов</span>
              <Select className={styles.select} value={segment} onChange={(event) => setSegment(event.target.value)}>
                {segmentOptions.map((option) => (
                  <option key={option.value} value={option.value}>
                    {option.label}
                  </option>
                ))}
              </Select>
            </Label>
          ) : null}
          <Label className={styles.field}>
            <span className={styles.fieldLabel}>Окружение</span>
            <Select className={styles.select} value={environment} onChange={(event) => setEnvironment(event.target.value)}>
              {environmentOptions.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </Select>
          </Label>
          <Button className={styles.iconButton} type="button" title="Настройки фильтров" aria-label="Настройки фильтров">
            <SlidersHorizontal size={16} />
          </Button>
        </section>

        {dashboardQuery.isLoading ? (
          <div className={styles.loading}>Загрузка RAG оценки</div>
        ) : dashboardQuery.isError ? (
          <div className={styles.emptyState}>Не удалось загрузить RAG оценку</div>
        ) : (
          <>
            {(data?.scenarioPackages.length ?? 0) > 0 ? (
              <section className={styles.scenarioGrid} aria-label="Пакеты сценариев">
                {(data?.scenarioPackages ?? []).map((card) => (
                <article key={card.code} className={styles.scenarioCard}>
                  <div className={styles.scenarioTop}>
                    <span className={styles.scenarioIcon}>{iconByKey[card.iconKey ?? ''] ?? <FileSearch size={16} />}</span>
                    <span className={styles.scenarioText}>
                      <span className={styles.scenarioTitle}>{card.title}</span>
                      <span className={styles.scenarioCount}>{card.questionCount} вопросов</span>
                    </span>
                  </div>
                  <div className={styles.scenarioBottom}>
                    <span>
                      <span className={styles.cardLabel}>Оценка</span>
                      <span className={styles.scenarioScore}>{formatScore(card.score)}</span>
                    </span>
                    <span className={`${styles.delta} ${card.delta && card.delta < 0 ? styles.deltaDown : card.delta && card.delta > 0 ? styles.deltaUp : ''}`}>
                      {card.delta && card.delta < 0 ? '↓' : card.delta && card.delta > 0 ? '↑' : '→'} {formatDelta(card.delta)}
                    </span>
                  </div>
                </article>
                ))}
              </section>
            ) : (
              <div className={styles.emptyState}>В базе AgentOps нет активных RAG-пакетов сценариев</div>
            )}

            <section className={styles.mainGrid}>
              <div className={styles.panel}>
                <div className={styles.tabs}>
                  {metricTabs.map((tab) => (
                    <Button
                      key={tab.code}
                      className={`${styles.tabButton} ${activeMetricTab === tab.code ? styles.tabButtonActive : ''}`}
                      type="button"
                      onClick={() => setActiveMetricTab(tab.code)}
                    >
                      {tab.label}
                    </Button>
                  ))}
                </div>
                {activeMetricTab === 'metrics' ? (
                  <>
                    <div className={styles.tableWrap}>
                      <table className={styles.metricTable}>
                        <colgroup>
                          <col className={cspClassName({ width: 116 })} />
                          <col className={cspClassName({ width: 220 })} />
                          <col className={cspClassName({ width: 220 })} />
                          <col className={cspClassName({ width: 200 })} />
                          <col className={cspClassName({ width: 64 })} />
                          <col className={cspClassName({ width: 92 })} />
                          <col className={cspClassName({ width: 92 })} />
                          <col className={cspClassName({ width: 90 })} />
                        </colgroup>
                        <thead>
                          <tr>
                            <th>Группа</th>
                            <th>Метрика</th>
                            <th>Формула / Определение</th>
                            <th>Источник сигналов</th>
                            <th>Тип</th>
                            <th>Цель</th>
                            <th>Значение</th>
                            <th>Δ к пред.</th>
                          </tr>
                        </thead>
                        <tbody>
                          {groupRows(data).map(({ group, rows }) =>
                            rows.map((row, index) => (
                              <tr key={row.metricCode} className={row.selected ? styles.selectedMetric : undefined}>
                                {index === 0 ? (
                                  <td className={styles.groupCell} rowSpan={Math.max(rows.length, 1)}>
                                    {group.title}
                                  </td>
                                ) : null}
                                <td>
                                  <Button className={styles.metricNameButton} type="button" onClick={() => setSelectedMetricCode(row.metricCode)}>
                                    {row.metricName}
                                  </Button>
                                </td>
                                <td className={styles.ellipsis} title={row.formulaLabel ?? undefined}>{row.formulaLabel}</td>
                                <td className={styles.ellipsis} title={row.sourceLabel ?? undefined}>{row.sourceLabel}</td>
                                <td className={styles.centerCell}>{row.type}</td>
                                <td className={styles.centerCell}>{row.targetLabel}</td>
                                <td className={styles.numberCell}>{formatValue(row.value, row.type)}</td>
                                <td className={`${styles.numberCell} ${row.quality === 'DEGRADED' ? styles.deltaDown : row.quality === 'IMPROVED' ? styles.deltaUp : ''}`}>
                                  {row.direction === 'DOWN' ? '↓ ' : row.direction === 'UP' ? '↑ ' : ''}
                                  {formatDelta(row.delta)}
                                </td>
                              </tr>
                            ))
                          )}
                        </tbody>
                      </table>
                    </div>
                    <div className={styles.tableFooter}>
                      {(data?.metrics.legend ?? []).map((item) => (
                        <span key={item.code} className={styles.legendItem}>
                          <span className={styles.legendDot} />
                          {item.label}
                        </span>
                      ))}
                    </div>
                    <section className={styles.drilldownPanel}>
                      <div className={styles.panelHeader}>
                        <span className={styles.sectionLabel}>Диагностика выбранной метрики</span>
                        <strong>{data?.metricDrilldown?.metricName ?? 'Метрика не выбрана'}</strong>
                      </div>
                      {(data?.metricDrilldown?.insights ?? []).length > 0 ? (
                        <div className={styles.insightList}>
                          {(data?.metricDrilldown?.insights ?? []).map((insight) => (
                            <span key={insight}>{insight}</span>
                          ))}
                        </div>
                      ) : null}
                      {(data?.metricDrilldown?.worstRuns.length ?? 0) > 0 ? (
                        <div className={styles.runList}>
                          {(data?.metricDrilldown?.worstRuns ?? []).map((run) => (
                            <article key={run.runId ?? `${run.scenarioCode}-${run.startedAt}`} className={styles.runItem}>
                              <span className={styles.ellipsis}>{run.scenarioName ?? run.scenarioCode ?? 'Сценарий без имени'}</span>
                              <span>{run.environment ?? '—'}</span>
                              <span className={statusClass(run.status)}>{statusLabel(run.status)}</span>
                              <strong>{formatValue(run.value)}</strong>
                              <span className={styles.runDetails}>{run.details ?? '—'}</span>
                              <span className={styles.runActions}>
                                {run.inspectorPath ? (
                                  <Button type="button" className={styles.iconButton} onClick={() => navigate(run.inspectorPath ?? '')} title="Инспектор">
                                    <ArrowUpRight size={14} />
                                  </Button>
                                ) : null}
                                {run.evidenceTracePath ? (
                                  <Button type="button" className={styles.iconButton} onClick={() => navigate(run.evidenceTracePath ?? '')} title="Доказательства">
                                    <FileSearch size={14} />
                                  </Button>
                                ) : null}
                              </span>
                            </article>
                          ))}
                        </div>
                      ) : (
                        <div className={styles.compactEmpty}>Нет run-level сигналов для выбранной метрики</div>
                      )}
                    </section>
                  </>
                ) : null}

                {activeMetricTab === 'versions' ? (
                  <section className={styles.comparisonPanel}>
                    {(data?.versionComparison.length ?? 0) > 0 ? (
                      (data?.versionComparison ?? []).map((version) => (
                        <article key={version.modelVersionId ?? version.versionLabel} className={styles.versionRow}>
                          <span className={styles.ellipsis}>{version.versionLabel ?? version.modelVersionId}</span>
                          <strong>{formatScore(version.score)}</strong>
                          <span className={version.delta && version.delta < 0 ? styles.deltaDown : styles.deltaUp}>{formatDelta(version.delta)}</span>
                          <span>{version.runCount} прогонов</span>
                          <span className={statusClass(version.status)}>{statusLabel(version.status)}</span>
                        </article>
                      ))
                    ) : (
                      <div className={styles.compactEmpty}>Нет scorecard-ов с версиями модели за выбранный период</div>
                    )}
                  </section>
                ) : null}

                {activeMetricTab === 'trends' ? (
                  <section className={styles.summaryPanel}>
                    {(data?.metrics.rows ?? []).map((row) => (
                      <article key={`trend-${row.metricCode}`} className={styles.summaryRow}>
                        <span className={styles.ellipsis}>{row.metricName}</span>
                        <strong className={row.quality === 'DEGRADED' ? styles.deltaDown : row.quality === 'IMPROVED' ? styles.deltaUp : ''}>{formatDelta(row.delta)}</strong>
                        <span>{row.quality === 'DEGRADED' ? 'ухудшение' : row.quality === 'IMPROVED' ? 'улучшение' : 'без базы'}</span>
                      </article>
                    ))}
                  </section>
                ) : null}

                {activeMetricTab === 'slices' ? (
                  <section className={styles.summaryPanel}>
                    {segmentOptions.map((option) => (
                      <article key={option.value} className={styles.summaryRow}>
                        <span>{option.label}</span>
                        <strong>{option.value === (data?.filters.selected.segment ?? 'all') ? 'выбран' : 'доступен'}</strong>
                        <span>{option.value}</span>
                      </article>
                    ))}
                  </section>
                ) : null}

                {activeMetricTab === 'calibration' ? (
                  <section className={styles.summaryPanel}>
                    <div className={styles.compactEmpty}>Данных аудиторской калибровки за выбранный период нет</div>
                  </section>
                ) : null}

                {activeMetricTab === 'settings' ? (
                  <section className={styles.summaryPanel}>
                    {(data?.metrics.rows ?? []).map((row) => (
                      <article key={`setting-${row.metricCode}`} className={styles.summaryRow}>
                        <span className={styles.ellipsis}>{row.metricName}</span>
                        <strong>{row.targetLabel ?? '—'}</strong>
                        <span>{row.sourceSignalCode ?? row.sourceLabel ?? '—'}</span>
                      </article>
                    ))}
                  </section>
                ) : null}
              </div>

              <aside className={styles.rightRail}>
                <div className={styles.tabs}>
                  {(data?.answerPanel.tabs ?? []).map((tab) => (
                    <Button
                      key={tab.code}
                      className={`${styles.tabButton} ${activeRailTab === tab.code ? styles.tabButtonActive : ''}`}
                      type="button"
                      onClick={() => setActiveRailTab(tab.code)}
                    >
                      {tab.label}
                    </Button>
                  ))}
                </div>
                <div className={styles.rightBody}>
                  {activeRailTab === 'answer' ? (
                    <>
                      <div className={styles.queryBlock}>
                        <span className={styles.sectionLabel}>Запрос</span>
                        <p className={styles.queryText}>{data?.answerPanel.request}</p>
                        <span className={styles.pill}>Сценарий: {data?.answerPanel.scenario ?? 'Нет выбранного сценария'}</span>
                      </div>
                      <div className={styles.answerHeader}>
                        <span className={styles.sectionLabel}>Ответ агента (заземлённый)</span>
                        <span className={styles.statusPill}>Заземлён</span>
                      </div>
                      {data?.answerPanel.evidenceSummary ? (
                        <div className={styles.evidenceSummary}>
                          <span>{data.answerPanel.evidenceSummary.artifactCount ?? 0} артефактов</span>
                          <span>{data.answerPanel.evidenceSummary.evidenceLinkCount ?? 0} связей</span>
                          <span>{data.answerPanel.evidenceSummary.traceEventCount ?? 0} событий</span>
                          {data.answerPanel.evidenceSummary.inspectorPath ? (
                            <Button type="button" className={styles.iconButton} onClick={() => navigate(data.answerPanel.evidenceSummary?.inspectorPath ?? '')} title="Инспектор">
                              <ArrowUpRight size={14} />
                            </Button>
                          ) : null}
                          {data.answerPanel.evidenceSummary.evidenceTracePath ? (
                            <Button type="button" className={styles.iconButton} onClick={() => navigate(data.answerPanel.evidenceSummary?.evidenceTracePath ?? '')} title="Доказательства">
                              <FileSearch size={14} />
                            </Button>
                          ) : null}
                        </div>
                      ) : null}
                      <p className={styles.answerText}>{data?.answerPanel.answer}</p>
                      <div className={styles.citationList}>
                        <span className={styles.sectionLabel}>Цитаты ({data?.answerPanel.citations.length ?? 0})</span>
                        {(data?.answerPanel.citations ?? []).map((citation) => (
                          <article key={`${citation.rank}-${citation.title}`} className={styles.citation}>
                            <span className={styles.rank}>{citation.rank}</span>
                            <span>
                              <span className={styles.citationTitle}>{citation.title ?? 'Источник'}</span>
                              <span className={styles.citationMeta}>
                                {citation.sourceType ?? 'Источник'} {citation.version ? `· ${citation.version}` : ''} {citation.page ? `· стр. ${citation.page}` : ''}
                              </span>
                            </span>
                            <span className={styles.supportPill}>{citation.supportStatus ?? 'Подтверждает'}</span>
                          </article>
                        ))}
                      </div>
                    </>
                  ) : null}

                  {activeRailTab === 'trace' ? (
                    <div className={styles.traceList}>
                      {(data?.answerPanel.trace ?? []).map((event) => (
                        <article key={event.id ?? `${event.name}-${event.offsetMs}`} className={styles.traceItem}>
                          <strong>{event.name ?? event.eventType}</strong>
                          <div>{event.durationMs ? `${event.durationMs} мс` : '—'} · {event.status ?? 'unknown'}</div>
                          {event.summary ? <div>{event.summary}</div> : null}
                        </article>
                      ))}
                    </div>
                  ) : null}

                  {activeRailTab === 'signals' ? (
                    <div className={styles.signalList}>
                      {(data?.answerPanel.signals ?? []).map((signal) => (
                        <article key={signal.id ?? signal.code} className={styles.signalItem}>
                          <strong>{signal.code}</strong>
                          <div>
                            {signal.numericValue ?? (typeof signal.value === 'string' ? signal.value : 'данные')} {signal.unit ?? ''}
                          </div>
                          <div>{signal.source ?? signal.signalType}</div>
                        </article>
                      ))}
                    </div>
                  ) : null}

                  {activeRailTab === 'json' ? (
                    <pre className={styles.jsonPreview}>{JSON.stringify(data?.answerPanel.jsonPreview ?? {}, null, 2)}</pre>
                  ) : null}
                </div>

                <section className={styles.scorePanel}>
                  <div className={styles.scoreGrid}>
                    <div  className={cspClassName({ '--score': `${donutScore}%` } as React.CSSProperties, styles.donut)}>
                      <div className={styles.donutInner}>
                        <span className={styles.scoreValue}>{formatScore(data?.scoreSummary.weightedScore)}</span>
                      </div>
                    </div>
                    <div>
                      <div className={styles.gradeRow}>
                        <span className={styles.grade}>{data?.scoreSummary.grade ?? '-'}</span>
                        <span>
                          <strong>{data?.scoreSummary.gradeLabel ?? 'Нет данных'}</strong>
                          <br />
                          <span className={data?.scoreSummary.scoreDelta && data.scoreSummary.scoreDelta < 0 ? styles.deltaDown : styles.deltaUp}>
                            {formatDelta(data?.scoreSummary.scoreDelta)} к прошлому периоду
                          </span>
                        </span>
                      </div>
                      <div className={styles.reasonList}>
                        {(data?.scoreSummary.mainReasons.length ? data.scoreSummary.mainReasons : ['Основные причины снижения не найдены']).map((reason) => (
                          <span key={reason}>
                            <AlertTriangle size={12} /> {reason}
                          </span>
                        ))}
                      </div>
                    </div>
                  </div>
                </section>

                <section className={styles.contributionPanel}>
                  <span className={styles.sectionLabel}>Вклад метрик в оценку</span>
                  <div className={styles.contributionRows}>
                    {(data?.metricContributions ?? []).map((item) => (
                      <div key={item.groupCode} className={styles.contributionRow}>
                        <span className={styles.ellipsis}>{item.groupName}</span>
                        <span>{formatPercent(item.weight)}</span>
                        <span className={styles.barTrack}>
                          <span  className={cspClassName({ width: `${Math.round((item.score ?? 0) * 100)}%` }, styles.barFill)} />
                        </span>
                        <span>{formatScore(item.score)}</span>
                        <span className={item.delta && item.delta < 0 ? styles.deltaDown : styles.deltaUp}>{formatDelta(item.delta)}</span>
                      </div>
                    ))}
                  </div>
                </section>

                <section className={styles.checksPanel}>
                  <span className={styles.sectionLabel}>Проверки и фейлы</span>
                  <table className={styles.checksTable}>
                    <thead>
                      <tr>
                        <th>Проверка</th>
                        <th>Статус</th>
                        <th>Детали</th>
                      </tr>
                    </thead>
                    <tbody>
                      {(data?.checks ?? []).map((check) => (
                        <tr key={check.checkCode}>
                          <td>{check.title}</td>
                          <td>
                            <span className={statusClass(check.status)}>{statusLabel(check.status)}</span>
                          </td>
                          <td>{check.details ?? '—'}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </section>
              </aside>
            </section>
          </>
        )}

        {(data?.pageMeta.emptyReasons.length ?? 0) > 0 ? (
          <div className={styles.emptyReasons}>
            <span className={styles.sectionLabel}>Почему данных может быть недостаточно</span>
            {data?.pageMeta.emptyReasons.map((reason) => (
              <span key={reason}>{reason}</span>
            ))}
          </div>
        ) : null}

        {data?.pageMeta.warnings.length ? (
          <div className={styles.emptyState}>
            {data.pageMeta.warnings.map((warning) => (
              <span key={warning}>{warning}</span>
            ))}
          </div>
        ) : null}
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
