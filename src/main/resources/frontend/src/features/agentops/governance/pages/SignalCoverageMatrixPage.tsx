import { cspClassName } from '../../../../security/cspDynamicStyles';
import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
  AlertTriangle,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  RefreshCw,
  Search,
  Send,
} from 'lucide-react';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { SectionPanel } from '../components/molecules/SectionPanel';
import { StatusPill } from '../components/atoms/StatusPill';
import { useRecordReviewerInput, useSignalCoverageMatrix } from '../hooks/useAgentOpsGovernanceQueries';
import {
  ReviewerInputRequest,
  SignalCoverageMatrixCellDto,
  SignalCoverageMatrixQuery,
  SignalCoverageMatrixRowDto,
  SignalCoverageSelectedGapDto,
} from '../types';
import { getCurrentActor } from '../utils/currentActor';
import { useRouter } from '../../../../hooks/useRouter';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Checkbox, Input, Label, Select, Textarea } from '../components/GovernanceControls';

const toDateInput = (date: Date): string => date.toISOString().slice(0, 10);
const startOfDayIso = (value: string): string | undefined => (value ? `${value}T00:00:00.000Z` : undefined);
const endOfDayIso = (value: string): string | undefined => (value ? `${value}T23:59:59.999Z` : undefined);
const normalizedOption = (value: string): string | undefined => (value && value !== 'all' ? value : undefined);

const statusPillValue = (status?: string | null): string | undefined => {
  if (status === 'good') {
    return 'success';
  }
  if (status === 'danger') {
    return 'critical';
  }
  return status ?? undefined;
};

const formatNumber = (value?: number | null, digits = 0): string => {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return '-';
  }
  return new Intl.NumberFormat('ru-RU', {
    maximumFractionDigits: digits,
    minimumFractionDigits: digits,
  }).format(value);
};

const formatDateTime = (value?: string | null): string => {
  if (!value) {
    return '-';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
};

const formatFreshness = (seconds?: number | null): string => {
  if (seconds === null || seconds === undefined) {
    return 'нет данных';
  }
  if (seconds < 60) {
    return `${seconds} с назад`;
  }
  if (seconds < 3600) {
    return `${Math.round(seconds / 60)} мин. назад`;
  }
  if (seconds < 86400) {
    return `${Math.round(seconds / 3600)} ч. назад`;
  }
  return `${Math.round(seconds / 86400)} дн. назад`;
};

const formatRunCount = (value: number): string => {
  const abs = Math.abs(value);
  const mod10 = abs % 10;
  const mod100 = abs % 100;
  if (mod10 === 1 && mod100 !== 11) {
    return `${value} запуск`;
  }
  if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) {
    return `${value} запуска`;
  }
  return `${value} запусков`;
};

const rowTypeLabel = (rowType: string): string => ({
  level: 'уровень',
  group: 'группа',
  agent: 'агент',
}[rowType] ?? rowType);

const runStatusLabel = (status?: string | null): string => {
  switch ((status ?? '').toLowerCase()) {
    case 'success':
    case 'succeeded':
    case 'completed':
    case 'passed':
      return 'успешно';
    case 'queued':
      return 'в очереди';
    case 'running':
    case 'in_progress':
      return 'в работе';
    case 'failed':
    case 'failure':
    case 'fail':
    case 'error':
      return 'ошибка';
    case 'blocked':
      return 'заблокировано';
    case 'timeout':
      return 'таймаут';
    default:
      return status || '-';
  }
};

const cellClassName = (cell: SignalCoverageMatrixCellDto, selectedGapId?: string): string => {
  const statusClass = {
    good: styles.signalCoverageCellGood,
    warning: styles.signalCoverageCellWarning,
    danger: styles.signalCoverageCellDanger,
    no_data: styles.signalCoverageCellNoData,
  }[cell.status] ?? styles.signalCoverageCellNoData;
  return [
    styles.signalCoverageCellButton,
    statusClass,
    selectedGapId === cell.gapId ? styles.signalCoverageCellSelected : '',
  ].filter(Boolean).join(' ');
};

const isDateRangeValid = (startDate: string, endDate: string): boolean => !startDate || !endDate || startDate <= endDate;

const visibleRows = (rows: SignalCoverageMatrixRowDto[], collapsedRows: Set<string>): SignalCoverageMatrixRowDto[] => {
  const byId = new Map(rows.map((row) => [row.rowId, row]));
  const isHidden = (row: SignalCoverageMatrixRowDto): boolean => {
    let parentId = row.parentRowId;
    while (parentId) {
      if (collapsedRows.has(parentId)) {
        return true;
      }
      parentId = byId.get(parentId)?.parentRowId ?? null;
    }
    return false;
  };
  return rows.filter((row) => !isHidden(row));
};

const cellTitle = (cell: SignalCoverageMatrixCellDto): string =>
  `${formatNumber(cell.coveragePercent, 1)}%, порог ${formatNumber(cell.thresholdPercent, 0)}%, сигнал есть в ${cell.runsWithSignal} из ${formatRunCount(cell.totalRuns)}`;

const SignalCoverageGapPanel: React.FC<{
  gap?: SignalCoverageSelectedGapDto | null;
  onOpenRun: (path?: string | null, runId?: string | null) => void;
}> = ({ gap, onOpenRun }) => {
  if (!gap) {
    return (
      <SectionPanel title="Выбранный разрыв">
        <div className={styles.emptyState}>Выберите ячейку матрицы, чтобы увидеть детали разрыва покрытия.</div>
      </SectionPanel>
    );
  }

  return (
    <>
      <SectionPanel title="Выбранный разрыв" subtitle={`${gap.rowName} · ${gap.categoryLabel}`}>
        <div className={styles.signalCoverageGapHero}>
          <span>{gap.status === 'good' ? <CheckCircle2 size={20} /> : <AlertTriangle size={20} />}</span>
          <div>
            <strong>{formatNumber(gap.coveragePercent, 1)}%</strong>
            <small>Требуется ≥ {formatNumber(gap.thresholdPercent, 0)}%, разрыв {formatNumber(gap.gapPercentPoints, 1)} п.п.</small>
          </div>
          <StatusPill value={statusPillValue(gap.status)} />
        </div>
        <div className={styles.metricRiskDetailList}>
          <div><span>Последний сигнал</span><strong>{formatDateTime(gap.lastSeenAt)}</strong></div>
          <div><span>Свежесть</span><strong>{formatFreshness(gap.freshnessSeconds)}</strong></div>
          <div><span>Сигналы</span><strong>{gap.signalCodes.length}</strong></div>
          <div><span>Метрики</span><strong>{gap.affectedMetricCodes.length}</strong></div>
        </div>
      </SectionPanel>

      <SectionPanel title="Затронутые метрики">
        <div className={styles.signalCoverageTagList}>
          {gap.affectedMetricCodes.length ? gap.affectedMetricCodes.map((metricCode) => (
            <span key={metricCode} className={styles.groupPill}>{metricCode}</span>
          )) : <div className={styles.emptyState}>Связанные метрики не найдены</div>}
        </div>
      </SectionPanel>

      <SectionPanel title="Затронутые профили">
        <div className={styles.signalCoverageTagList}>
          {gap.affectedProfiles.length ? gap.affectedProfiles.map((profile) => (
            <span key={profile} className={styles.groupPill}>{profile}</span>
          )) : <div className={styles.emptyState}>Профили не заданы</div>}
        </div>
      </SectionPanel>

      <SectionPanel title="Проблемные запуски">
        {gap.relatedRuns.length ? (
          <div className={styles.metricRiskRelatedList}>
            {gap.relatedRuns.map((run) => (
              <div key={run.runId}>
                <span>
                  <strong>{run.agentName ?? 'агент'}</strong>
                  <small>{formatDateTime(run.startedAt)} · {runStatusLabel(run.status)}</small>
                </span>
                <Button
                  className={styles.iconButton}
                  type="button"
                  title="Открыть инспектор"
                  onClick={() => onOpenRun(run.inspectorPath, run.runId)}
                >
                  <Search size={15} />
                </Button>
              </div>
            ))}
          </div>
        ) : (
          <div className={styles.emptyState}>Проблемные запуски для выбранной ячейки не найдены</div>
        )}
      </SectionPanel>

      <SectionPanel title="Рекомендации">
        {gap.recommendations.length ? (
          <div className={styles.metricRiskList}>
            {gap.recommendations.map((recommendation) => (
              <article key={recommendation.code}>
                <div>
                  <strong>{recommendation.title}</strong>
                  <StatusPill value={recommendation.priority ?? 'medium'} />
                </div>
                <p>{recommendation.description}</p>
              </article>
            ))}
          </div>
        ) : (
          <div className={styles.emptyState}>Рекомендаций нет</div>
        )}
      </SectionPanel>

      <ReviewerInputForm gap={gap} />
    </>
  );
};

const ReviewerInputForm: React.FC<{ gap: SignalCoverageSelectedGapDto }> = ({ gap }) => {
  const [runId, setRunId] = useState(gap.relatedRuns[0]?.runId ?? '');
  const [decision, setDecision] = useState<ReviewerInputRequest['decision']>('accepted');
  const [score, setScore] = useState('1');
  const [reviewerId, setReviewerId] = useState(() => getCurrentActor() ?? '');
  const [comment, setComment] = useState('');
  const mutation = useRecordReviewerInput();

  useEffect(() => {
    setRunId(gap.relatedRuns[0]?.runId ?? '');
  }, [gap.gapId, gap.relatedRuns]);

  const submit = (event: React.FormEvent) => {
    event.preventDefault();
    if (!runId) {
      toast.error('Выберите запуск для ввода ревьюера');
      return;
    }
    mutation.mutate(
      {
        runId,
        payload: {
          decision,
          score: score === '' ? undefined : Number(score),
          reviewerId: reviewerId.trim() || undefined,
          comment: comment.trim() || undefined,
          reviewedAt: new Date().toISOString(),
          qualityStatus: 'high',
          provenance: { sourceUi: 'signal_coverage_matrix', gapId: gap.gapId },
        },
      },
      {
        onSuccess: () => {
          toast.success('Ввод ревьюера сохранен');
          setComment('');
        },
        onError: () => toast.error('Не удалось сохранить ввод ревьюера'),
      }
    );
  };

  return (
    <SectionPanel title="Ввод ревьюера">
      <form className={styles.signalCoverageReviewerForm} onSubmit={submit}>
        <Label className={styles.filterControl}>
          Запуск
          <Select value={runId} onChange={(event) => setRunId(event.target.value)}>
            <option value="">Выберите запуск</option>
            {gap.relatedRuns.map((run) => (
              <option key={run.runId} value={run.runId}>
                {run.agentName ?? 'агент'} · {formatDateTime(run.startedAt)}
              </option>
            ))}
          </Select>
        </Label>
        <Label className={styles.filterControl}>
          Решение
          <Select value={decision} onChange={(event) => setDecision(event.target.value as ReviewerInputRequest['decision'])}>
            <option value="accepted">Принято</option>
            <option value="rejected">Отклонено</option>
            <option value="needs_changes">Нужны изменения</option>
            <option value="overridden">Переопределено</option>
          </Select>
        </Label>
        <Label className={styles.filterControl}>
          Оценка
          <Input className={styles.input} type="number" step="0.01" min="0" max="1" value={score} onChange={(event) => setScore(event.target.value)} />
        </Label>
        <Label className={styles.filterControl}>
          Ревьюер
          <Input className={styles.input} value={reviewerId} onChange={(event) => setReviewerId(event.target.value)} />
        </Label>
        <Label className={styles.signalCoverageCommentControl}>
          Комментарий
          <Textarea value={comment} onChange={(event) => setComment(event.target.value)} rows={3} />
        </Label>
        <Button className={styles.primaryButton} type="submit" disabled={mutation.isPending || !runId}>
          <Send size={16} />
          Сохранить
        </Button>
      </form>
    </SectionPanel>
  );
};

export const SignalCoverageMatrixPage: React.FC = () => {
  const { navigate } = useRouter();
  const [startDate, setStartDate] = useState(() => {
    const date = new Date();
    date.setDate(date.getDate() - 7);
    return toDateInput(date);
  });
  const [endDate, setEndDate] = useState(() => toDateInput(new Date()));
  const [environment, setEnvironment] = useState('all');
  const [profile, setProfile] = useState('all');
  const [agentLevel, setAgentLevel] = useState('all');
  const [agentName, setAgentName] = useState('');
  const [grouping, setGrouping] = useState('level_group_agent');
  const [problemOnly, setProblemOnly] = useState(false);
  const [selectedGapId, setSelectedGapId] = useState<string | undefined>();
  const [collapsedRows, setCollapsedRows] = useState<Set<string>>(() => new Set());
  const dateRangeValid = isDateRangeValid(startDate, endDate);
  const query: SignalCoverageMatrixQuery = useMemo(() => ({
    periodStart: dateRangeValid ? startOfDayIso(startDate) : undefined,
    periodEnd: dateRangeValid ? endOfDayIso(endDate) : undefined,
    environment: normalizedOption(environment),
    profile: normalizedOption(profile),
    agentLevel: normalizedOption(agentLevel),
    agentName: agentName.trim() || undefined,
    grouping,
    problemOnly,
    selectedGapId,
    limit: 5000,
  }), [agentLevel, agentName, dateRangeValid, endDate, environment, grouping, problemOnly, profile, selectedGapId, startDate]);
  const matrixQuery = useSignalCoverageMatrix(query);
  const rows = useMemo(() => visibleRows(matrixQuery.data?.rows ?? [], collapsedRows), [collapsedRows, matrixQuery.data?.rows]);
  const filters = matrixQuery.data?.filters;
  const selectedGap = matrixQuery.data?.selectedGap;
  const summary = matrixQuery.data?.summary;
  const errorMessage = matrixQuery.error instanceof Error ? matrixQuery.error.message : null;

  const toggleRow = (rowId: string) => {
    setCollapsedRows((current) => {
      const next = new Set(current);
      if (next.has(rowId)) {
        next.delete(rowId);
      } else {
        next.add(rowId);
      }
      return next;
    });
  };

  const openRunInspector = (path?: string | null, runId?: string | null) => {
    if (path) {
      navigate(path);
      return;
    }
    if (runId) {
      navigate(`/agentops/run-inspector?runId=${runId}`);
    }
  };

  const handleStartDateInput = (event: React.FormEvent<HTMLInputElement>) => setStartDate(event.currentTarget.value);
  const handleEndDateInput = (event: React.FormEvent<HTMLInputElement>) => setEndDate(event.currentTarget.value);

  return (
    <AgentOpsGovernanceTemplate
      title="Матрица покрытия сигналов"
      subtitle="Полнота, свежесть и проблемные разрывы сигналов по агентам и категориям"
      toolbar={
        <Button className={styles.secondaryButton} type="button" onClick={() => void matrixQuery.refetch()} disabled={matrixQuery.isFetching}>
          <RefreshCw size={16} />
          Обновить
        </Button>
      }
    >
      <SectionPanel title="Фильтры">
        <div className={styles.filterBar}>
          <Label className={styles.filterControl}>
            Начало
            <Input className={`${styles.input} ${!dateRangeValid ? styles.inputInvalid : ''}`} type="date" value={startDate} aria-invalid={!dateRangeValid} onChange={handleStartDateInput} onInput={handleStartDateInput} />
          </Label>
          <Label className={styles.filterControl}>
            Конец
            <Input className={`${styles.input} ${!dateRangeValid ? styles.inputInvalid : ''}`} type="date" value={endDate} aria-invalid={!dateRangeValid} onChange={handleEndDateInput} onInput={handleEndDateInput} />
          </Label>
          <Label className={styles.filterControl}>
            Среда
            <Select value={environment} onChange={(event) => setEnvironment(event.target.value)}>
              <option value="all">Все среды</option>
              {(filters?.environments ?? []).map((item) => <option key={item} value={item}>{item}</option>)}
            </Select>
          </Label>
          <Label className={styles.filterControl}>
            Профиль
            <Select value={profile} onChange={(event) => setProfile(event.target.value)}>
              <option value="all">Все профили</option>
              {(filters?.profiles ?? []).map((item) => <option key={item} value={item}>{item}</option>)}
            </Select>
          </Label>
          <Label className={styles.filterControl}>
            Уровень
            <Select value={agentLevel} onChange={(event) => setAgentLevel(event.target.value)}>
              <option value="all">Все уровни</option>
              {(filters?.agentLevels?.length ? filters.agentLevels : ['L6', 'L5', 'L4', 'L3', 'L2']).map((item) => <option key={item} value={item}>{item}</option>)}
            </Select>
          </Label>
          <Label className={styles.filterControl}>
            Агент
            <Input className={styles.input} value={agentName} onChange={(event) => setAgentName(event.target.value)} placeholder="root-cause-analyzer" />
          </Label>
          <Label className={styles.filterControl}>
            Группировка
            <Select value={grouping} onChange={(event) => setGrouping(event.target.value)}>
              <option value="level_group_agent">Уровни, группы и агенты</option>
              <option value="level">Только уровни</option>
              <option value="group">Только группы</option>
              <option value="agent">Только агенты</option>
            </Select>
          </Label>
          <Label className={styles.toggleLabel}>
            <Checkbox  checked={problemOnly} onChange={(event) => setProblemOnly(event.target.checked)} />
            Только проблемы
          </Label>
        </div>
        {!dateRangeValid ? <div className={styles.fieldHintError} role="alert" aria-live="polite">Дата начала не может быть позже даты окончания.</div> : null}
      </SectionPanel>

      {errorMessage ? <div className={styles.emptyState}>Не удалось загрузить матрицу покрытия: {errorMessage}</div> : null}

      <div className={styles.kpiGrid}>
        <article className={styles.kpiTile}><span className={styles.kpiTitle}>Запуски</span><strong className={styles.kpiValue}>{summary?.totalRuns ?? 0}</strong><small className={styles.kpiMeta}>за выбранный период</small></article>
        <article className={styles.kpiTile}><span className={styles.kpiTitle}>Агенты</span><strong className={styles.kpiValue}>{summary?.totalAgents ?? 0}</strong><small className={styles.kpiMeta}>в выборке</small></article>
        <article className={styles.kpiTile}><span className={styles.kpiTitle}>Проблемные строки</span><strong className={styles.kpiValue}>{summary?.problemRows ?? 0}</strong><small className={styles.kpiMeta}>предупреждение/критично</small></article>
        <article className={styles.kpiTile}><span className={styles.kpiTitle}>Среднее покрытие</span><strong className={styles.kpiValue}>{formatNumber(summary?.averageCoveragePercent, 1)}%</strong><small className={styles.kpiMeta}>{summary?.dangerCells ?? 0} критичных ячеек</small></article>
      </div>

      <div className={styles.signalCoverageLayout}>
        <div className={styles.signalCoverageMain}>
          <SectionPanel title="Матрица" subtitle={`${rows.length} строк · ${matrixQuery.data?.columns?.length ?? 0} категорий`}>
            {matrixQuery.isLoading ? <div className={styles.emptyState}>Загрузка матрицы...</div> : null}
            {!matrixQuery.isLoading && rows.length === 0 ? <div className={styles.emptyState}>По выбранным фильтрам данных нет</div> : null}
            {rows.length ? (
              <div className={styles.signalCoverageTableWrap}>
                <table className={styles.signalCoverageMatrix}>
                  <caption className={styles.visuallyHidden}>Покрытие сигналами по агентам и категориям</caption>
                  <thead>
                    <tr>
                      <th scope="col">Агенты и группы</th>
                      {(matrixQuery.data?.columns ?? []).map((column) => (
                        <th scope="col" key={column.key}>
                          <span>{column.label}</span>
                          <small>≥ {formatNumber(column.thresholdPercent, 0)}%</small>
                        </th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {rows.map((row) => {
                      const canCollapse = row.childCount > 0;
                      return (
                        <tr key={row.rowId}>
                          <th scope="row">
                            <Button
                              type="button"
                              aria-expanded={canCollapse ? !collapsedRows.has(row.rowId) : undefined}
                              aria-label={canCollapse ? `${collapsedRows.has(row.rowId) ? 'Развернуть' : 'Свернуть'} группу ${row.displayName}` : row.displayName}
                              onClick={() => canCollapse ? toggleRow(row.rowId) : undefined}
                              className={cspClassName({ paddingLeft: `${row.depth * 18}px` }, styles.signalCoverageRowLabel)}
                            >
                              {canCollapse ? (collapsedRows.has(row.rowId) ? <ChevronRight size={15} /> : <ChevronDown size={15} />) : <span className={styles.signalCoverageSpacer} />}
                              <span>
                                <strong>{row.displayName}</strong>
                                <small>{rowTypeLabel(row.rowType)} · {formatRunCount(row.totalRuns)}</small>
                              </span>
                            </Button>
                          </th>
                          {row.cells.map((cell) => (
                            <td key={cell.gapId}>
                              <Button
                                type="button"
                                className={cellClassName(cell, selectedGapId)}
                                title={cellTitle(cell)}
                                aria-label={`${row.displayName}, ${cellTitle(cell)}`}
                                aria-pressed={selectedGapId === cell.gapId}
                                onClick={() => setSelectedGapId(cell.gapId)}
                              >
                                <strong>{formatNumber(cell.coveragePercent, 0)}%</strong>
                                <span>{cell.runsWithSignal}/{cell.totalRuns}</span>
                                <small>{formatFreshness(cell.freshnessSeconds)}</small>
                              </Button>
                            </td>
                          ))}
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            ) : null}
          </SectionPanel>
        </div>

        <aside className={styles.signalCoverageRail}>
          <SignalCoverageGapPanel gap={selectedGap} onOpenRun={openRunInspector} />
        </aside>
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
