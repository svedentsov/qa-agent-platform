import { useQuery } from '@tanstack/react-query';
import {
  AlertTriangle,
  ArrowLeft,
  ArrowRight,
  ChevronDown,
  ChevronRight,
  Copy,
  ExternalLink,
  Info,
  PanelRightClose,
  RefreshCw,
  RotateCcw,
  TableProperties,
  X,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type KeyboardEvent,
  type MouseEvent,
} from 'react';
import { SearchInput } from '../../components/SearchInput';
import type { ColumnDef } from '../../components/table';
import { FilterField, FilterSelect } from '../../components/table-toolbar';
import { ToggleGroup } from '../../components/toggle-group';
import { useDebounce } from '../../hooks/useDebounce';
import { useRouter } from '../../hooks/useRouter';
import { cspClassName } from '../../security/cspDynamicStyles';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushRowDetail,
  listPushEvaluationProjects,
} from './api';
import {
  buildPushQualityInvestigationExportUrl,
  getPushQualityInvestigation,
  getPushQualityInvestigationAffectedRows,
  PushQualityInvestigationApiError,
  pushQualityInvestigationQueryKey,
  pushQualityInvestigationRowsQueryKey,
} from './pushQualityInvestigationApi';
import {
  buildPushInvestigationTimelineLines,
  defaultPushInvestigationExpandedRows,
  filterPushInvestigationRuns,
  formatPushInvestigationDenominator,
  formatPushInvestigationDate,
  formatPushInvestigationDelta,
  formatPushInvestigationNumber,
  pushInvestigationAnomalyExplanation,
  pushInvestigationAnomalyTitle,
  pushInvestigationCellAccessibleName,
  pushInvestigationCellText,
  pushInvestigationCellTone,
  pushInvestigationEvaluatorScorePresentation,
  pushInvestigationHasVersionMismatch,
  pushInvestigationSeverityTone,
  pushInvestigationStatusTone,
  pushInvestigationSummaryFactText,
  pushInvestigationVerdictTone,
  visiblePushInvestigationHierarchyRows,
} from './pushQualityInvestigationModel';
import {
  closePushInvestigationEvidence,
  pushInvestigationAnomalySelection,
  pushInvestigationCellSelection,
  pushInvestigationExactDetailMatches,
  pushInvestigationResultSelection,
  pushInvestigationRunSelection,
  resolvePushInvestigationAggregateSelection,
  resolvePushInvestigationExactResult,
} from './pushQualityInvestigationSelection';
import {
  parsePushQualityInvestigationRoute,
  updatePushQualityInvestigationLocation,
  type PushQualityInvestigationRouteUpdates,
} from './pushQualityInvestigationRoute';
import type {
  PushInvestigationAffectedRow,
  PushInvestigationAnomaly,
  PushInvestigationExactResultSelection,
  PushInvestigationHierarchyRow,
  PushInvestigationMetric,
  PushInvestigationRun,
} from './pushQualityInvestigationTypes';
import { pushErrorText } from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import {
  buildPushQualityEvaluatorAnalysisRoute,
  buildPushQualityRowNextRoute,
} from './pushQualityRowNextRoute';
import {
  matchV2EvaluatorStages,
  parseV2EvaluatorResults,
} from './pushQualityRowV2Presentation';
import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushPageState,
  PushProgressBar,
  PushSpinner,
  PushStatusBadge,
} from './PushQualityPlatformUi';
import { PushQualityEvidenceRail } from './PushQualityEvidenceRail';
import { PushDataTable } from './PushDataTable';
import { PushQualityResizableRailLayout } from './PushQualityResizableRailLayout';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import type { PushRowDetail } from './types';
import styles from './PushQualityInvestigation.module.css';

const WINDOW_OPTIONS = [7, 30, 90] as const;
const AFFECTED_PAGE_SIZE = 25;
const COMPACT_EVIDENCE_QUERY = '(max-width: 1279px)';
let pendingEvidenceReturnKey: string | null = null;

const exactResultTriggerKey = (
  rowId: string,
  rowEvaluationId: string,
  evaluatorCode: string,
): string => `${rowId}:${rowEvaluationId}:${evaluatorCode}`;

const WINDOW_TOGGLE_OPTIONS = WINDOW_OPTIONS.map(value => ({
  id: String(value),
  label: String(value),
}));

const METRIC_OPTIONS: Array<{ id: PushInvestigationMetric; label: string }> = [
  { id: 'delta', label: 'Δ' },
  { id: 'score', label: 'Оценка' },
  { id: 'coverage', label: 'Coverage' },
  { id: 'state', label: 'Состояние' },
];

const HIERARCHY_OPTIONS = [
  { id: 'macro', label: 'UI-группы' },
  { id: 'formula', label: 'Группы формулы' },
];

type AnomalyFilter = 'all' | 'regression' | 'coverage' | 'version';

const useMediaQuery = (query: string): boolean => {
  const [matches, setMatches] = useState(() => (
    typeof window !== 'undefined'
    && typeof window.matchMedia === 'function'
    && window.matchMedia(query).matches
  ));

  useEffect(() => {
    if (typeof window.matchMedia !== 'function') return undefined;
    const media = window.matchMedia(query);
    const update = () => setMatches(media.matches);
    update();
    media.addEventListener('change', update);
    return () => media.removeEventListener('change', update);
  }, [query]);

  return matches;
};

const anomalyMatchesFilter = (
  anomaly: PushInvestigationAnomaly,
  filter: AnomalyFilter,
): boolean => {
  if (filter === 'all') return true;
  if (filter === 'regression') {
    return anomaly.type === 'REGRESSION' || anomaly.type === 'NEW_HARD_GATE';
  }
  if (filter === 'coverage') {
    return anomaly.type === 'COVERAGE_LOSS'
      || anomaly.type === 'EXECUTION_INCOMPLETE';
  }
  return anomaly.type === 'VERSION_CHANGE';
};

const anomalyFilterOptions = (
  anomalies: readonly PushInvestigationAnomaly[],
): Array<{ id: AnomalyFilter; label: string }> => {
  const options: Array<{ id: AnomalyFilter; label: string }> = [
    { id: 'all', label: `Все ${anomalies.length}` },
  ];
  const counts: Array<{ id: AnomalyFilter; label: string }> = [
    { id: 'regression', label: 'Регрессии' },
    { id: 'coverage', label: 'Coverage' },
    { id: 'version', label: 'Версии' },
  ];
  counts.forEach(option => {
    const count = anomalies.filter(item => anomalyMatchesFilter(item, option.id)).length;
    if (count > 0) options.push({ ...option, label: `${option.label} ${count}` });
  });
  return options;
};

const runStatusLabel = (status: string): string => ({
  UPLOADED: 'Загружен',
  VALIDATING: 'Проверка',
  EVALUATING: 'Оценка',
  AGGREGATING: 'Агрегация',
  COMPLETED: 'Завершён',
  FAILED: 'Ошибка',
  CANCELLED: 'Отменён',
}[status] ?? status);

const sourcePreview = (row: PushInvestigationAffectedRow): string => {
  if (row.sourceState === 'EXPIRED') return 'Источник удалён по retention policy';
  if (row.sourceState === 'DELETED') return 'Источник удалён';
  if (!row.sourcePreviewAllowed) return 'Предпросмотр скрыт политикой доступа';
  return row.sourcePreview?.trim() || 'Текст строки не записан';
};

const Timeline = ({
  runs,
  candidateRunId,
  baselineRunId,
  showTable,
  navigationBlocked,
  onToggleTable,
  onSelectRun,
}: {
  runs: readonly PushInvestigationRun[];
  candidateRunId: string | null;
  baselineRunId: string | null;
  showTable: boolean;
  navigationBlocked: boolean;
  onToggleTable: () => void;
  onSelectRun: (run: PushInvestigationRun, explicitBaseline: boolean) => void;
}) => {
  const lines = useMemo(() => buildPushInvestigationTimelineLines(runs), [runs]);
  const runStrip = (
    <div className={styles.runStrip} role="group" aria-label="Запуски на временной шкале">
      {runs.map(run => (
        <PushButton
          key={run.runId}
          className={styles.runButton}
          appearance="transparent"
          size="small"
          data-selected={run.runId === candidateRunId || undefined}
          data-baseline={run.runId === baselineRunId || undefined}
          aria-pressed={run.runId === candidateRunId}
          disabled={navigationBlocked}
          title="Выбрать запуск; baseline задаётся в поле «Baseline»"
          onClick={(event: MouseEvent<HTMLButtonElement>) => onSelectRun(run, event.shiftKey)}
        >
          <strong>{run.shortLabel}</strong>
          <span>{formatPushInvestigationDate(run.occurredAt)}</span>
          <span>{run.score.status === 'AVAILABLE' ? formatPushInvestigationNumber(run.score.value, 1) : run.score.status}</span>
          <small>{formatPushInvestigationDenominator(run.formulaCoverage)} / {formatPushInvestigationDenominator(run.executionCompleteness)}</small>
          <PushStatusBadge tone={pushInvestigationVerdictTone(run.effectiveBatchVerdict)}>{run.effectiveBatchVerdict ?? runStatusLabel(run.status)}</PushStatusBadge>
        </PushButton>
      ))}
    </div>
  );
  return (
    <section className={styles.timelinePanel} aria-labelledby="push-investigation-timeline-title">
      <header className={styles.sectionHeading}>
        <div>
          <h2 id="push-investigation-timeline-title">Динамика качества</h2>
          <p>Оценка, полнота и verdict синхронизированы по запуску.</p>
        </div>
        <PushButton
          appearance="transparent"
          size="small"
          icon={<TableProperties aria-hidden="true" />}
          aria-expanded={showTable}
          onClick={onToggleTable}
        >
          {showTable ? 'График' : 'Таблица'}
        </PushButton>
      </header>

      {showTable ? (
        <>
          <div className={styles.timelineTableScroller}>
            <table className={styles.timelineTable}>
              <caption>История качества и выполнения по запускам</caption>
              <thead>
                <tr>
                  <th scope="col">Запуск</th>
                  <th scope="col">Дата</th>
                  <th scope="col">Оценка</th>
                  <th scope="col">Coverage</th>
                  <th scope="col">Выполнение</th>
                  <th scope="col">Verdict</th>
                </tr>
              </thead>
              <tbody>
                {runs.map(run => (
                  <tr key={run.runId} data-selected={run.runId === candidateRunId || undefined}>
                    <th scope="row">
                      <PushButton
                        appearance="transparent"
                        size="small"
                        aria-pressed={run.runId === candidateRunId}
                        disabled={navigationBlocked}
                        onClick={(event: MouseEvent<HTMLButtonElement>) => onSelectRun(run, event.shiftKey)}
                      >
                        {run.shortLabel}
                      </PushButton>
                    </th>
                    <td>{formatPushInvestigationDate(run.occurredAt)}</td>
                    <td>{run.score.status === 'AVAILABLE' ? formatPushInvestigationNumber(run.score.value, 1) : run.score.status}</td>
                    <td>{formatPushInvestigationDenominator(run.formulaCoverage)}</td>
                    <td>{formatPushInvestigationDenominator(run.executionCompleteness)}</td>
                    <td><PushStatusBadge tone={pushInvestigationVerdictTone(run.effectiveBatchVerdict)}>{run.effectiveBatchVerdict ?? '—'}</PushStatusBadge></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className={styles.timelineTableMobileFallback}>{runStrip}</div>
        </>
      ) : (
        <figure className={styles.timelineFigure}>
          <svg
            className={styles.timelineChart}
            viewBox="0 0 1000 120"
            preserveAspectRatio="none"
            role="img"
            aria-labelledby="push-investigation-chart-title push-investigation-chart-description"
          >
            <title id="push-investigation-chart-title">Итоговая оценка по запускам</title>
            <desc id="push-investigation-chart-description">Линии соединяют только доступные оценки внутри одного совместимого сегмента.</desc>
            <line className={styles.chartGuide} x1="40" y1="20" x2="960" y2="20" />
            <line className={styles.chartGuide} x1="40" y1="62" x2="960" y2="62" />
            <line className={styles.chartGuide} x1="40" y1="104" x2="960" y2="104" />
            {lines.map(line => (
              <g key={line.id}>
                <path className={styles.chartLine} d={line.path} />
                {line.points.map(point => (
                  <circle
                    key={point.run.runId}
                    className={styles.chartPoint}
                    data-selected={point.run.runId === candidateRunId || undefined}
                    data-baseline={point.run.runId === baselineRunId || undefined}
                    cx={point.x}
                    cy={point.y}
                    r={point.run.runId === candidateRunId ? 5 : 3.5}
                  />
                ))}
              </g>
            ))}
          </svg>
          {runStrip}
        </figure>
      )}
    </section>
  );
};

const CopyableFact = ({
  label,
  value,
  onCopy,
}: {
  label: string;
  value: string;
  onCopy: (label: string, value: string) => void;
}) => (
  <div>
    <dt>{label}</dt>
    <dd className={styles.copyableFact}>
      <code>{value}</code>
      <PushButton
        appearance="transparent"
        size="small"
        icon={<Copy aria-hidden="true" />}
        aria-label={`Копировать ${label}`}
        title={`Копировать ${label}`}
        onClick={() => onCopy(label, value)}
      />
    </dd>
  </div>
);

const EvidenceRail = ({
  projectId,
  aggregateName,
  exact,
  detail,
  detailPending,
  detailError,
  snapshotWatermark,
  frozenVersion,
  modal,
  navigationBlocked,
  position,
  total,
  onRetry,
  onPrevious,
  onNext,
  onClose,
}: {
  projectId: string;
  aggregateName: string | null;
  exact: PushInvestigationExactResultSelection;
  detail: PushRowDetail | undefined;
  detailPending: boolean;
  detailError: unknown;
  snapshotWatermark: string;
  frozenVersion: string | null;
  modal: boolean;
  navigationBlocked: boolean;
  position: number;
  total: number;
  onRetry: () => void;
  onPrevious: () => void;
  onNext: () => void;
  onClose: () => void;
}) => {
  const [copyStatus, setCopyStatus] = useState('');
  const result = useMemo(() => parseV2EvaluatorResults(detail?.displayMetrics).find(
    item => item.evaluatorCode === exact.evaluatorCode,
  ) ?? null, [detail?.displayMetrics, exact.evaluatorCode]);
  const stage = useMemo(() => result
    ? matchV2EvaluatorStages(result, detail?.semanticStages ?? []).at(-1) ?? null
    : null, [detail?.semanticStages, result]);
  const sourceAvailable = detail?.sourceState === 'AVAILABLE'
    && detail.contentVisibility === 'FULL'
    && Boolean(detail.content);
  const staleVersion = pushInvestigationHasVersionMismatch(
    frozenVersion,
    result?.evaluatorVersion,
  );
  const rowBase = buildPushQualityRowNextRoute({
    runId: exact.runId,
    rowId: exact.rowId,
    rowEvaluationId: exact.rowEvaluationId,
  });
  const rowUrl = new URL(rowBase, 'http://localhost');
  rowUrl.searchParams.set('projectId', projectId);
  const rowHref = buildPushQualityEvaluatorAnalysisRoute(
    `${rowUrl.pathname}${rowUrl.search}`,
    exact.evaluatorCode,
  );
  const evaluatorHref = `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(exact.evaluatorCode)}?projectId=${encodeURIComponent(projectId)}`;
  const auditHref = `/ai-agent-testing/push-quality/${encodeURIComponent(exact.runId)}?projectId=${encodeURIComponent(projectId)}`;
  const scorePresentation = pushInvestigationEvaluatorScorePresentation(
    exact.result.score,
  );
  const copyMachineValue = (label: string, value: string) => {
    if (!navigator.clipboard?.writeText) {
      setCopyStatus(`Не удалось скопировать ${label}.`);
      return;
    }
    void navigator.clipboard.writeText(value).then(
      () => setCopyStatus(`${label} скопирован.`),
      () => setCopyStatus(`Не удалось скопировать ${label}.`),
    );
  };

  return (
    <PushQualityEvidenceRail
      headingId="push-investigation-evidence-title"
      focusKey={`${exact.rowEvaluationId}:${exact.evaluatorCode}`}
      title="Доказательства"
      subtitle={<>Строка {exact.rowNumber} × <code>{exact.evaluatorCode}</code></>}
      modal={modal}
      classNames={{
        rail: styles.evidenceRail,
        header: styles.evidenceHeader,
        scroll: styles.evidenceScroll,
        footer: styles.evidenceActions,
      }}
      closeLabel="Закрыть доказательства"
      footer={(
        <>
          <PushButton as="a" href={rowHref} appearance="primary" icon={<ExternalLink aria-hidden="true" />}>Открыть строку</PushButton>
          <PushButton as="a" href={evaluatorHref} appearance="secondary">Проверка</PushButton>
          <PushButton as="a" href={auditHref} appearance="transparent">Аудит</PushButton>
        </>
      )}
      onClose={onClose}
    >
        <section className={styles.evidenceSection} aria-labelledby="push-investigation-source-title">
          <div className={styles.evidenceSectionHeading}>
            <h3 id="push-investigation-source-title">Исходная строка</h3>
            <PushStatusBadge tone={detail?.sourceState === 'AVAILABLE' ? 'success' : 'warning'}>{detail?.sourceState ?? exact.row.sourceState}</PushStatusBadge>
          </div>
          {sourceAvailable ? (
            <div className={styles.sourceCopy}>
              <strong>{detail?.content?.title || 'Без заголовка'}</strong>
              <p>{detail?.content?.description || 'Описание не задано'}</p>
              {detail?.content?.insightTitle && <strong>{detail.content.insightTitle}</strong>}
              {detail?.content?.insightDescription && <p>{detail.content.insightDescription}</p>}
            </div>
          ) : (
            <PushFeedbackBanner intent="warning" title={detail?.sourceState === 'EXPIRED' ? 'Исходный текст удалён по retention policy' : 'Содержимое строки скрыто'}>
              <PushFeedbackBody>Сохранённый результат доступен; клиент не восстанавливает исходный текст.</PushFeedbackBody>
            </PushFeedbackBanner>
          )}
        </section>

        <section className={styles.evidenceSection} aria-labelledby="push-investigation-evaluator-title">
          <h3 id="push-investigation-evaluator-title">Проверка</h3>
          <dl className={styles.factList}>
            <div><dt>Код</dt><dd><code>{exact.evaluatorCode}</code></dd></div>
            <div><dt>Контекст</dt><dd>{aggregateName ?? 'Выбранная проверка'}</dd></div>
            <div><dt>Family</dt><dd><code>{result?.familyCode ?? '—'}</code></dd></div>
            <div><dt>Score group</dt><dd><code>{result?.scoreGroupId ?? '—'}</code></dd></div>
            <div><dt>Frozen version</dt><dd>{frozenVersion ?? (result ? `v${result.evaluatorVersion}` : '—')}</dd></div>
            <div><dt>Profile</dt><dd>{detail?.lineage.profileVersion ?? '—'}</dd></div>
          </dl>
          {staleVersion && (
            <PushFeedbackBanner intent="warning" title="Версия результата отличается от frozen snapshot">
              <PushFeedbackBody>Сверьте lineage перед использованием результата как актуального.</PushFeedbackBody>
            </PushFeedbackBanner>
          )}
        </section>

        <section className={styles.evidenceSection} aria-labelledby="push-investigation-result-title">
          <div className={styles.evidenceSectionHeading}>
            <h3 id="push-investigation-result-title">Результат</h3>
            <PushStatusBadge tone={pushInvestigationStatusTone(exact.result.status)}>{exact.result.status}</PushStatusBadge>
          </div>
          <div className={styles.resultSummary}>
            <strong>{scorePresentation.value}</strong>
            <span>{scorePresentation.context}</span>
          </div>
          {detailPending && <PushSpinner label="Загружаем точный результат" />}
          {detailError && (
            <PushFeedbackBanner intent="error" title="Доказательства недоступны">
              <PushFeedbackBody>
                <span>{pushErrorText(detailError, 'Aggregate-контекст сохранён')}</span>
                <PushButton appearance="secondary" size="small" disabled={navigationBlocked} onClick={onRetry}>Повторить</PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {!detailPending && !detailError && (
            <>
              <dl className={styles.factList}>
                <div><dt>System verdict</dt><dd>{detail?.systemVerdict ?? '—'}</dd></div>
                <div><dt>Effective verdict</dt><dd>{detail?.effectiveVerdict ?? '—'}</dd></div>
                <div><dt>Applicability</dt><dd><code>{result?.applicability ?? '—'}</code></dd></div>
                <div><dt>Outcome</dt><dd><code>{result?.outcomeCode ?? '—'}</code></dd></div>
                <div><dt>Execution</dt><dd><code>{result?.executionStatus ?? exact.result.status}</code></dd></div>
              </dl>
              <p className={styles.reasonText}>{result?.reason ?? exact.result.reasonSummary ?? 'Причина не записана.'}</p>
              {result?.evidence.length ? (
                <ul className={styles.evidenceList}>
                  {result.evidence.map((item, index) => (
                    <li key={`${item.field}-${item.occurrence}-${index}`}>
                      <code>{item.field}</code>
                      <q>{item.quote}</q>
                    </li>
                  ))}
                </ul>
              ) : (
                <p className={styles.mutedCopy}>Evidence excerpt для этого результата отсутствует.</p>
              )}
            </>
          )}
        </section>

        <section className={styles.evidenceSection} aria-labelledby="push-investigation-context-title">
          <div className={styles.evidenceSectionHeading}>
            <h3 id="push-investigation-context-title">Затронутый контекст</h3>
            <span>{position + 1} / {total}</span>
          </div>
          <p className={styles.mutedCopy}>{aggregateName ?? 'Агрегированная выборка'} · rank {exact.result.rank}</p>
          <div className={styles.previousNext} role="group" aria-label="Переход между результатами">
            <PushButton appearance="secondary" size="small" icon={<ArrowLeft aria-hidden="true" />} disabled={navigationBlocked || position <= 0} onClick={onPrevious}>Предыдущий</PushButton>
            <PushButton appearance="secondary" size="small" icon={<ArrowRight aria-hidden="true" />} disabled={navigationBlocked || position < 0 || position >= total - 1} onClick={onNext}>Следующий</PushButton>
          </div>
        </section>

        <section className={styles.evidenceSection} aria-labelledby="push-investigation-reproducibility-title">
          <h3 id="push-investigation-reproducibility-title">Воспроизводимость</h3>
          <dl className={styles.factList}>
            <CopyableFact label="Run ID" value={exact.runId} onCopy={copyMachineValue} />
            <CopyableFact label="Row ID" value={exact.rowId} onCopy={copyMachineValue} />
            <CopyableFact label="Row evaluation ID" value={exact.rowEvaluationId} onCopy={copyMachineValue} />
            <div><dt>Evaluated at</dt><dd>{formatPushInvestigationDate(detail?.lineage.evaluatedAt, true)}</dd></div>
            <div><dt>Rule / formula version</dt><dd>{detail?.lineage.ruleVersion ?? '—'}</dd></div>
          </dl>
          <p className={styles.liveRegion} aria-live="polite">{copyStatus}</p>
        </section>

        <section className={styles.evidenceSection} aria-labelledby="push-investigation-lineage-title">
          <h3 id="push-investigation-lineage-title">Выполнение и lineage</h3>
          <dl className={styles.factList}>
            <div><dt>Модель</dt><dd>{stage?.modelFingerprint ?? detail?.lineage.modelFingerprint ?? '—'}</dd></div>
            <div><dt>Токены</dt><dd>{stage ? `${stage.inputTokens.toLocaleString('ru-RU')} + ${stage.outputTokens.toLocaleString('ru-RU')}` : '—'}</dd></div>
            <div><dt>Задержка</dt><dd>{stage ? `${stage.latencyMillis.toLocaleString('ru-RU')} мс` : '—'}</dd></div>
            <div><dt>Попытка</dt><dd>{stage?.attemptNumber ?? '—'}</dd></div>
            <div><dt>Execution ID</dt><dd><code>{stage?.semanticExecutionId ?? detail?.semanticExecutionRef ?? '—'}</code></dd></div>
            <div><dt>Row revision</dt><dd>{detail?.revisionNumber ?? '—'}</dd></div>
            <div><dt>Prompt / rubric</dt><dd>{detail ? `${detail.lineage.promptVersion ?? '—'} / ${detail.lineage.rubricVersion ?? '—'}` : '—'}</dd></div>
            <div><dt>Watermark</dt><dd>{formatPushInvestigationDate(snapshotWatermark, true)}</dd></div>
          </dl>
        </section>
    </PushQualityEvidenceRail>
  );
};

export const PushQualityInvestigationWorkspace: React.FC = () => {
  const { pathname, search, navigate, replace } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const route = useMemo(() => parsePushQualityInvestigationRoute(search), [search]);
  const [projectId, setProjectId] = useState(route.projectId || storedProjectId || '');
  const [searchDraft, setSearchDraft] = useState(route.query);
  const [anomalyFilter, setAnomalyFilter] = useState<AnomalyFilter>('all');
  const [timelineTable, setTimelineTable] = useState(false);
  const [expandedRows, setExpandedRows] = useState<Set<string>>(new Set());
  const [affectedPage, setAffectedPage] = useState(0);
  const [announcement, setAnnouncement] = useState('');
  const compactEvidence = useMediaQuery(COMPACT_EVIDENCE_QUERY);
  const matrixRef = useRef<HTMLDivElement>(null);
  const matrixCellRefs = useRef(new Map<string, HTMLButtonElement>());
  const [activeCellKey, setActiveCellKey] = useState<string | null>(null);
  const debouncedSearch = useDebounce(searchDraft, 250);

  const routeTo = useCallback((
    updates: PushQualityInvestigationRouteUpdates,
    history: 'push' | 'replace' = 'push',
  ) => {
    const target = updatePushQualityInvestigationLocation(pathname, search, updates);
    if (history === 'replace') replace(target);
    else navigate(target);
  }, [navigate, pathname, replace, search]);

  useEffect(() => setSearchDraft(route.query), [route.query]);
  useEffect(() => {
    if (debouncedSearch === route.query) return;
    routeTo({ query: debouncedSearch || null }, 'replace');
  }, [debouncedSearch, route.query, routeTo]);

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      route.projectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) setProjectId(next);
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== route.projectId) routeTo({ projectId: next }, 'replace');
  }, [
    projectId,
    projects.data,
    route.projectId,
    routeTo,
    setStoredProjectId,
    storedProjectId,
  ]);

  const filters = useMemo(() => ({
    windowDays: route.windowDays,
    runScope: route.runScope,
    candidateRunId: route.candidateRunId,
    baselineMode: route.baselineMode,
    baselineRunId: route.baselineRunId,
    hierarchy: route.hierarchy,
    metric: route.metric,
  }), [
    route.baselineMode,
    route.baselineRunId,
    route.candidateRunId,
    route.hierarchy,
    route.metric,
    route.runScope,
    route.windowDays,
  ]);

  const investigation = useQuery({
    queryKey: pushQualityInvestigationQueryKey(projectId, filters),
    queryFn: () => getPushQualityInvestigation(projectId, filters),
    enabled: Boolean(projectId),
    placeholderData: previous => previous,
    retry: false,
    ...pushIdentityQuery,
  });
  const aggregateNavigationBlocked = Boolean(
    investigation.data
    && (investigation.isError || !investigation.data.snapshot.isCurrent),
  );

  useEffect(() => {
    const selected = investigation.data?.selection.candidateRunId;
    if (!route.candidateRunId && selected) {
      routeTo({ candidateRunId: selected }, 'replace');
    }
  }, [investigation.data?.selection.candidateRunId, route.candidateRunId, routeTo]);

  useEffect(() => {
    if (!investigation.data) return;
    setExpandedRows(current => {
      const next = new Set(current);
      defaultPushInvestigationExpandedRows(investigation.data.hierarchyRows).forEach(
        nodeId => next.add(nodeId),
      );
      return next;
    });
  }, [investigation.data]);

  const aggregateSelection = useMemo(() => investigation.data
    ? resolvePushInvestigationAggregateSelection(investigation.data, route)
    : null, [investigation.data, route]);
  const selectedSelectionId = aggregateSelection?.selectionId ?? null;

  useEffect(() => setAffectedPage(0), [selectedSelectionId]);

  const affectedRows = useQuery({
    queryKey: pushQualityInvestigationRowsQueryKey(
      projectId,
      selectedSelectionId ?? 'not-selected',
      investigation.data?.snapshot.token ?? 'no-snapshot',
      affectedPage,
      AFFECTED_PAGE_SIZE,
    ),
    queryFn: () => getPushQualityInvestigationAffectedRows(
      projectId,
      selectedSelectionId!,
      investigation.data!.snapshot.token,
      affectedPage,
      AFFECTED_PAGE_SIZE,
    ),
    enabled: Boolean(
      projectId
      && selectedSelectionId
      && investigation.data?.snapshot.token
      && !aggregateNavigationBlocked
    ),
    placeholderData: previous => previous,
    retry: false,
    ...pushIdentityQuery,
  });

  const exactSelection = useMemo(() => resolvePushInvestigationExactResult(
    affectedRows.data,
    route,
  ), [affectedRows.data, route]);

  useEffect(() => {
    if (route.evidenceOpen || !pendingEvidenceReturnKey) return undefined;
    let frame = 0;
    let attempts = 0;
    const focusTrigger = () => {
      const returnKey = pendingEvidenceReturnKey;
      if (!returnKey) return;
      const trigger = Array.from(document.querySelectorAll<HTMLButtonElement>(
        '[data-evidence-trigger-key]',
      )).find(button => button.dataset.evidenceTriggerKey === returnKey);
      if (trigger) {
        trigger.focus();
        pendingEvidenceReturnKey = null;
        return;
      }
      attempts += 1;
      if (attempts < 8) frame = window.requestAnimationFrame(focusTrigger);
    };
    frame = window.requestAnimationFrame(focusTrigger);
    return () => window.cancelAnimationFrame(frame);
  }, [affectedRows.data?.items, route.evidenceOpen]);

  useEffect(() => {
    if (!route.evidenceOpen || affectedRows.isPending || exactSelection) return;
    routeTo(closePushInvestigationEvidence(), 'replace');
    setAnnouncement('Точный результат не входит в текущий snapshot. Панель доказательств закрыта.');
  }, [affectedRows.isPending, exactSelection, route.evidenceOpen, routeTo]);

  const detailQuery = useQuery({
    queryKey: [
      'push-quality',
      'investigation',
      'evidence',
      exactSelection?.runId,
      exactSelection?.rowId,
      exactSelection?.rowEvaluationId,
      exactSelection?.evaluatorCode,
    ],
    queryFn: async () => {
      const detail = await getPushRowDetail(
        exactSelection!.runId,
        exactSelection!.rowId,
        exactSelection!.rowEvaluationId,
      );
      if (!pushInvestigationExactDetailMatches(detail, exactSelection!)) {
        throw new Error('Identity ответа row detail не совпадает с выбранным evaluator result.');
      }
      return detail;
    },
    enabled: Boolean(
      exactSelection
      && route.evidenceOpen
      && !aggregateNavigationBlocked,
    ),
    retry: false,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (
      !aggregateNavigationBlocked
      || !route.evidenceOpen
      || detailQuery.data
    ) return;
    routeTo(closePushInvestigationEvidence(), 'replace');
    setAnnouncement('Snapshot устарел, требуется обновление. Новые доказательства не открыты.');
  }, [
    aggregateNavigationBlocked,
    detailQuery.data,
    route.evidenceOpen,
    routeTo,
  ]);

  const runs = investigation.data?.runs ?? [];
  const candidateRunId = investigation.data?.selection.candidateRunId
    ?? route.candidateRunId;
  const baselineRunId = investigation.data?.selection.baselineRunId
    ?? route.baselineRunId;
  const hierarchySearchRows = useMemo(() => visiblePushInvestigationHierarchyRows(
    investigation.data?.hierarchyRows ?? [],
    expandedRows,
    route.query,
  ), [expandedRows, investigation.data?.hierarchyRows, route.query]);
  const matchingRuns = useMemo(
    () => filterPushInvestigationRuns(runs, route.query),
    [route.query, runs],
  );
  const hasSearch = Boolean(route.query.trim());
  const visibleRuns = hasSearch && matchingRuns.length > 0
    ? matchingRuns
    : runs;
  const visibleHierarchyRows = useMemo(() => (
    hasSearch && hierarchySearchRows.length === 0 && matchingRuns.length > 0
      ? visiblePushInvestigationHierarchyRows(
          investigation.data?.hierarchyRows ?? [],
          expandedRows,
          '',
        )
      : hierarchySearchRows
  ), [
    expandedRows,
    hasSearch,
    hierarchySearchRows,
    investigation.data?.hierarchyRows,
    matchingRuns.length,
  ]);
  const visibleMatrixCellKeys = useMemo(() => {
    const keys = new Set<string>();
    visibleHierarchyRows.forEach(row => {
      visibleRuns.forEach(run => {
        if (row.cells.some(cell => cell.runId === run.runId)) {
          keys.add(`${row.nodeId}:${run.runId}`);
        }
      });
    });
    return keys;
  }, [visibleHierarchyRows, visibleRuns]);
  const firstVisibleCellKey = visibleMatrixCellKeys.values().next().value ?? null;
  const matrixTabStopKey = activeCellKey && visibleMatrixCellKeys.has(activeCellKey)
    ? activeCellKey
    : firstVisibleCellKey;

  useEffect(() => {
    setActiveCellKey(current => current && visibleMatrixCellKeys.has(current)
      ? current
      : firstVisibleCellKey);
  }, [firstVisibleCellKey, visibleMatrixCellKeys]);
  const runById = useMemo(
    () => new Map(runs.map(run => [run.runId, run] as const)),
    [runs],
  );
  const anomalyOptions = useMemo(
    () => anomalyFilterOptions(investigation.data?.anomalies ?? []),
    [investigation.data?.anomalies],
  );
  const visibleAnomalies = useMemo(() => (investigation.data?.anomalies ?? [])
    .filter(item => anomalyMatchesFilter(item, anomalyFilter)), [
    anomalyFilter,
    investigation.data?.anomalies,
  ]);
  const exactResults = useMemo(() => (affectedRows.data?.items ?? []).flatMap(row => (
    row.results.map(result => ({ row, result }))
  )), [affectedRows.data?.items]);
  const exactPosition = exactSelection
    ? exactResults.findIndex(item => (
        item.row.rowId === exactSelection.rowId
        && item.result.rowEvaluationId === exactSelection.rowEvaluationId
        && item.result.evaluatorCode === exactSelection.evaluatorCode
      ))
    : -1;

  const announceNavigationBlocked = () => {
    setAnnouncement('Snapshot устарел, требуется обновление перед новой навигацией.');
  };

  const changeProject = (next: string) => {
    setProjectId(next);
    if (next) setStoredProjectId(next);
    routeTo({
      projectId: next,
      candidateRunId: null,
      baselineRunId: null,
      anomalyId: null,
      group: null,
      family: null,
      evaluatorCode: null,
      rowId: null,
      rowEvaluationId: null,
      evidenceOpen: null,
    }, 'replace');
  };

  const resetFilters = () => routeTo({
    windowDays: 90,
    runScope: 'batch',
    baselineMode: 'previous-compatible',
    baselineRunId: null,
    metric: 'delta',
    hierarchy: 'macro',
    group: null,
    family: null,
    evaluatorCode: null,
    anomalyId: null,
    rowId: null,
    rowEvaluationId: null,
    evidenceOpen: null,
    query: null,
  }, 'replace');

  const selectRun = (
    run: PushInvestigationRun,
    explicitBaseline: boolean,
  ) => {
    if (aggregateNavigationBlocked) {
      announceNavigationBlocked();
      return;
    }
    if (explicitBaseline && candidateRunId && run.runId !== candidateRunId) {
      routeTo({ baselineMode: 'explicit', baselineRunId: run.runId });
      setAnnouncement(`Baseline назначен: ${run.shortLabel}. Совместимость проверяет сервер.`);
      return;
    }
    routeTo(pushInvestigationRunSelection(run.runId));
    setAnnouncement(`Выбран запуск ${run.shortLabel}.`);
  };

  const selectAnomaly = (anomaly: PushInvestigationAnomaly) => {
    if (aggregateNavigationBlocked) {
      announceNavigationBlocked();
      return;
    }
    routeTo(pushInvestigationAnomalySelection(
      anomaly,
      investigation.data?.hierarchyRows ?? [],
    ));
    setAnnouncement(`Выбрана аномалия: ${pushInvestigationAnomalyTitle(anomaly)}.`);
  };

  useEffect(() => {
    if (!aggregateSelection?.row || !route.anomalyId) return;
    const frame = window.requestAnimationFrame(() => {
      matrixRef.current?.querySelector<HTMLElement>(
        `[data-node-id="${CSS.escape(aggregateSelection.row!.nodeId)}"]`,
      )?.scrollIntoView({
        block: 'nearest',
        inline: 'nearest',
        behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches
          ? 'auto'
          : 'smooth',
      });
    });
    return () => window.cancelAnimationFrame(frame);
  }, [aggregateSelection?.row, route.anomalyId]);

  const selectCell = (
    row: PushInvestigationHierarchyRow,
    run: PushInvestigationRun,
  ) => {
    if (aggregateNavigationBlocked) {
      announceNavigationBlocked();
      return;
    }
    routeTo(pushInvestigationCellSelection(
      row,
      run.runId,
      investigation.data?.hierarchyRows ?? [],
    ));
    setAnnouncement(`Выбрана проверка ${row.code}, запуск ${run.shortLabel}.`);
  };

  const selectExactResult = (
    row: PushInvestigationAffectedRow,
    evaluatorCode: string,
    rowEvaluationId: string | null,
  ) => {
    if (aggregateNavigationBlocked) {
      announceNavigationBlocked();
      return;
    }
    if (!rowEvaluationId) {
      setAnnouncement(`Для проверки ${evaluatorCode} в строке ${row.rowNumber} точные доказательства недоступны.`);
      return;
    }
    const runId = affectedRows.data?.selection.runId ?? candidateRunId;
    if (!runId) return;
    routeTo(pushInvestigationResultSelection(
      runId,
      row.rowId,
      rowEvaluationId,
      evaluatorCode,
    ));
    setAnnouncement(`Открыты доказательства строки ${row.rowNumber}.`);
  };

  const closeEvidence = useCallback(() => {
    const returnKey = exactSelection
      ? exactResultTriggerKey(
          exactSelection.rowId,
          exactSelection.rowEvaluationId,
          exactSelection.evaluatorCode,
        )
      : null;
    pendingEvidenceReturnKey = returnKey;
    routeTo(closePushInvestigationEvidence());
  }, [exactSelection, routeTo]);

  const moveExactResult = (offset: number) => {
    if (aggregateNavigationBlocked) {
      announceNavigationBlocked();
      return;
    }
    const next = exactResults[exactPosition + offset];
    const runId = affectedRows.data?.selection.runId;
    if (!next?.result.rowEvaluationId || !runId) return;
    routeTo(pushInvestigationResultSelection(
      runId,
      next.row.rowId,
      next.result.rowEvaluationId,
      next.result.evaluatorCode,
    ));
  };

  const clearAggregateSelection = () => routeTo({
    anomalyId: null,
    group: null,
    family: null,
    evaluatorCode: null,
    rowId: null,
    rowEvaluationId: null,
    evidenceOpen: null,
  });

  const affectedColumns: ColumnDef<PushInvestigationAffectedRow>[] = [
    {
      key: 'rowNumber',
      label: 'Строка',
      width: '76px',
      sortable: false,
      visible: true,
      order: 0,
      stretch: false,
      render: row => <strong className={styles.affectedRowNumber}>#{row.rowNumber}</strong>,
    },
    {
      key: 'verdict',
      label: 'Verdict',
      width: '156px',
      sortable: false,
      visible: true,
      order: 1,
      stretch: false,
      render: row => (
        <PushStatusBadge tone={pushInvestigationVerdictTone(row.effectiveVerdict)}>
          {row.systemVerdict === row.effectiveVerdict || !row.systemVerdict
            ? row.effectiveVerdict ?? '—'
            : `${row.systemVerdict} → ${row.effectiveVerdict}`}
        </PushStatusBadge>
      ),
    },
    {
      key: 'sourcePreview',
      label: 'Текст',
      width: 'minmax(240px, 0.8fr)',
      sortable: false,
      visible: true,
      order: 2,
      render: row => (
        <span className={styles.affectedPreview} title={sourcePreview(row)}>
          {sourcePreview(row)}
        </span>
      ),
    },
    {
      key: 'results',
      label: 'Результаты проверок',
      width: 'minmax(320px, 1.2fr)',
      sortable: false,
      visible: true,
      order: 3,
      render: row => (
        <div className={styles.resultButtons}>
          {row.results.map(result => {
            const evidenceUnavailable = !result.rowEvaluationId;
            const evidenceDisabled = evidenceUnavailable || aggregateNavigationBlocked;
            const triggerKey = result.rowEvaluationId
              ? exactResultTriggerKey(
                  row.rowId,
                  result.rowEvaluationId,
                  result.evaluatorCode,
                )
              : null;
            return (
              <PushButton
                key={`${result.evaluatorCode}-${result.rowEvaluationId ?? 'unavailable'}`}
                data-evidence-trigger-key={triggerKey ?? undefined}
                appearance="transparent"
                size="small"
                data-selected={exactSelection?.rowId === row.rowId
                  && exactSelection.evaluatorCode === result.evaluatorCode
                  || undefined}
                disabled={evidenceDisabled}
                title={aggregateNavigationBlocked
                  ? 'Обновите snapshot перед открытием новых доказательств'
                  : evidenceUnavailable
                  ? 'Точный результат не сохранён; Evidence Drawer недоступен'
                  : `Открыть доказательства ${result.evaluatorCode}`}
                onClick={() => selectExactResult(
                  row,
                  result.evaluatorCode,
                  result.rowEvaluationId,
                )}
              >
                <code>{result.evaluatorCode}</code>
                <span>{result.score == null
                  ? result.status
                  : formatPushInvestigationNumber(result.score, 1)}</span>
                <small>{result.reasonSummary
                  ?? (result.hasEvidence ? 'evidence' : 'без evidence')}</small>
              </PushButton>
            );
          })}
        </div>
      ),
    },
  ];

  const handleMatrixKeyDown = (
    event: KeyboardEvent<HTMLButtonElement>,
    rowIndex: number,
    runIndex: number,
  ) => {
    let nextRow = rowIndex;
    let nextRun = runIndex;
    if (event.key === 'ArrowLeft') nextRun -= 1;
    else if (event.key === 'ArrowRight') nextRun += 1;
    else if (event.key === 'ArrowUp') nextRow -= 1;
    else if (event.key === 'ArrowDown') nextRow += 1;
    else if (event.key === 'Home') {
      if (event.ctrlKey) nextRow = 0;
      nextRun = 0;
    } else if (event.key === 'End') {
      if (event.ctrlKey) nextRow = visibleHierarchyRows.length - 1;
      nextRun = visibleRuns.length - 1;
    } else if (event.key === 'Escape') {
      event.preventDefault();
      if (route.evidenceOpen) closeEvidence();
      else clearAggregateSelection();
      return;
    } else return;
    event.preventDefault();
    nextRow = Math.max(0, Math.min(visibleHierarchyRows.length - 1, nextRow));
    nextRun = Math.max(0, Math.min(visibleRuns.length - 1, nextRun));
    const nextKey = `${visibleHierarchyRows[nextRow]?.nodeId}:${visibleRuns[nextRun]?.runId}`;
    matrixCellRefs.current.get(nextKey)?.focus();
  };

  const summaryFacts = investigation.data?.summaryFacts.slice(0, 4) ?? [];
  const snapshotExpired = investigation.error instanceof PushQualityInvestigationApiError
    && (investigation.error.status === 410 || investigation.error.code === 'SNAPSHOT_EXPIRED');
  const forbidden = investigation.error instanceof PushQualityInvestigationApiError
    && investigation.error.status === 403;
  const selectedAggregateName = aggregateSelection?.row?.name
    ?? (aggregateSelection?.anomaly
      ? pushInvestigationAnomalyTitle(aggregateSelection.anomaly)
      : null);

  const content = (
    <div className={styles.inner}>
      <div className={styles.introRow}>
        <div>
          <p className={styles.lead}>От изменения в истории — к точному результату проверки</p>
          {investigation.data && (
            <p className={styles.watermark}>Snapshot {formatPushInvestigationDate(investigation.data.snapshot.dataWatermark, true)} · {investigation.data.runs.length} запусков</p>
          )}
        </div>
        {candidateRunId && (
          <p className={styles.selectionSummary}>
            Candidate: <strong>{runById.get(candidateRunId)?.shortLabel ?? candidateRunId}</strong>
            {baselineRunId && <> · baseline: <strong>{runById.get(baselineRunId)?.shortLabel ?? baselineRunId}</strong></>}
          </p>
        )}
      </div>

      {projectId && (
        <section className={styles.commandBar} aria-label="Параметры исследования">
          <div className={styles.primaryFilters}>
            <FilterField label="Период">
              <ToggleGroup
                options={WINDOW_TOGGLE_OPTIONS}
                activeOption={String(route.windowDays)}
                onChange={value => routeTo({
                  windowDays: Number(value) as 7 | 30 | 90,
                  candidateRunId: null,
                  baselineRunId: null,
                  anomalyId: null,
                  rowId: null,
                  rowEvaluationId: null,
                  evidenceOpen: null,
                }, 'replace')}
                size="sm"
                persistState={false}
                ariaLabel="Период в днях"
              />
            </FilterField>
            <FilterField label="Запуски">
              <FilterSelect
                value={route.runScope}
                aria-label="Область запусков"
                onChange={event => routeTo({
                  runScope: event.target.value as 'batch' | 'all' | 'corrections',
                  candidateRunId: null,
                  baselineRunId: null,
                  anomalyId: null,
                  rowId: null,
                  rowEvaluationId: null,
                  evidenceOpen: null,
                }, 'replace')}
              >
                <option value="batch">Основные</option>
                <option value="all">Все</option>
                <option value="corrections">Коррекции</option>
              </FilterSelect>
            </FilterField>
            <FilterField label="Baseline" wide>
              <FilterSelect
                value={route.baselineMode === 'explicit' ? route.baselineRunId ?? 'previous-compatible' : 'previous-compatible'}
                aria-label="Базовый запуск"
                disabled={!investigation.data}
                onChange={event => routeTo(event.target.value === 'previous-compatible' ? {
                  baselineMode: 'previous-compatible',
                  baselineRunId: null,
                } : {
                  baselineMode: 'explicit',
                  baselineRunId: event.target.value,
                })}
              >
                <option value="previous-compatible">Предыдущий совместимый</option>
                {runs.filter(run => run.runId !== candidateRunId).map(run => (
                  <option key={run.runId} value={run.runId}>{run.shortLabel} · {formatPushInvestigationDate(run.occurredAt)}</option>
                ))}
              </FilterSelect>
            </FilterField>
          </div>
          <div className={styles.commandActions}>
            <ToggleGroup options={METRIC_OPTIONS} activeOption={route.metric} onChange={value => routeTo({ metric: value as PushInvestigationMetric }, 'replace')} size="sm" persistState={false} ariaLabel="Режим значений матрицы" />
            <SearchInput
              value={searchDraft}
              onChange={setSearchDraft}
              placeholder="Найти группу, проверку или запуск"
              aria-label="Поиск по загруженным группам, проверкам и запускам"
              wrapperClassName={styles.search}
            />
            <PushButton appearance="transparent" size="small" icon={<RotateCcw aria-hidden="true" />} onClick={resetFilters}>Сбросить</PushButton>
          </div>
        </section>
      )}

      {!projectId && projects.isPending && <div className={styles.pageState}><PushSpinner label="Загружаем проекты" /></div>}
      {!projectId && projects.isError && <PushPageState className={styles.pageState} kind="error" title="Не удалось загрузить проекты" description={pushErrorText(projects.error, 'Повторите запрос')} actionLabel="Повторить" onAction={() => void projects.refetch()} />}
      {!projectId && projects.isSuccess && projects.data.length === 0 && <PushPageState className={styles.pageState} kind="empty" title="Нет доступных проектов" description="Исследование появится после подключения проекта push-аудита." />}

      {projectId && investigation.isPending && (
        <div className={styles.skeleton} aria-busy="true" aria-label="Загрузка исследования качества">
          <span className={styles.skeletonSummary} />
          <div className={styles.skeletonScene}><span /><span /></div>
          <span className={styles.skeletonMatrix} />
        </div>
      )}
      {projectId && investigation.isError && !investigation.data && (
        <PushPageState
          className={styles.pageState}
          kind="error"
          title={snapshotExpired ? 'Snapshot устарел' : forbidden ? 'Доступ к исследованию запрещён' : 'Не удалось загрузить исследование'}
          description={snapshotExpired ? 'Обновите данные: старый snapshot не будет подменён незаметно.' : forbidden ? 'Данные другого проекта не раскрыты. Проверьте права доступа.' : pushErrorText(investigation.error, 'Сохраните параметры и повторите запрос.')}
          actionLabel="Обновить данные"
          onAction={() => void investigation.refetch()}
        />
      )}

      {investigation.data && investigation.isError && (
        <PushFeedbackBanner className={styles.staleBanner} intent="warning" title="Показан последний согласованный snapshot">
          <PushFeedbackBody>
            <span>Фоновое обновление не удалось. Новые доказательства не открываются до успешного refresh.</span>
            <PushButton appearance="secondary" size="small" onClick={() => void investigation.refetch()}>Повторить</PushButton>
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {investigation.data && !investigation.data.snapshot.isCurrent && (
        <PushFeedbackBanner className={styles.staleBanner} intent="warning" title="Snapshot больше не является текущим">
          <PushFeedbackBody>Открытая детализация сохранена, но новая навигация требует обновления и повторной валидации.</PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {investigation.data && summaryFacts.length > 0 && (
        <section className={styles.changeSummary} aria-labelledby="push-investigation-summary-title" aria-live="polite">
          <Info aria-hidden="true" />
          <div>
            <h2 id="push-investigation-summary-title">Что изменилось</h2>
            <p>{summaryFacts.map(fact => pushInvestigationSummaryFactText(fact, runs)).join(' ')}</p>
          </div>
        </section>
      )}

      {investigation.data && investigation.data.runs.length === 0 && (
        <PushPageState className={styles.pageState} kind="empty" title="В выбранном периоде нет запусков" description="Расширьте период или включите другие типы запусков." actionLabel="Показать 90 дней" onAction={() => routeTo({ windowDays: 90, runScope: 'all' }, 'replace')} />
      )}

      {investigation.data && investigation.data.runs.length > 0 && (
        <div
          className={cspClassName({
            '--investigation-run-count': Math.max(1, runs.length),
          }, styles.workspace)}
          aria-busy={investigation.isFetching || undefined}
        >
          <div className={styles.analysisGrid}>
            <div className={styles.mainScene}>
              <Timeline
                runs={runs}
                candidateRunId={candidateRunId}
                baselineRunId={baselineRunId}
                showTable={timelineTable}
                navigationBlocked={aggregateNavigationBlocked}
                onToggleTable={() => setTimelineTable(value => !value)}
                onSelectRun={selectRun}
              />

              <section className={styles.matrixPanel} aria-labelledby="push-investigation-matrix-title">
                <header className={styles.matrixHeader}>
                  <div>
                    <h2 id="push-investigation-matrix-title">Группа / проверка × запуск</h2>
                    <p>{route.metric === 'delta' ? 'Δ показана только для server-confirmed compatible comparison.' : 'Значения принадлежат согласованному snapshot.'}</p>
                  </div>
                  <ToggleGroup options={HIERARCHY_OPTIONS} activeOption={route.hierarchy} onChange={value => routeTo({ hierarchy: value as 'macro' | 'formula', group: null, family: null, evaluatorCode: null, anomalyId: null }, 'replace')} size="sm" persistState={false} ariaLabel="Иерархия проверок" />
                </header>

                {visibleHierarchyRows.length === 0 ? (
                  <PushPageState className={styles.matrixEmpty} kind="no-results" title="Группы и проверки не найдены" description="Поиск действует только по загруженной иерархии и метаданным запусков." actionLabel="Очистить поиск" onAction={() => setSearchDraft('')} />
                ) : (
                  <div ref={matrixRef} className={styles.matrixScroller}>
                    <table className={styles.matrixTable}>
                      <caption>Матрица {route.metric} за {route.windowDays} дней, иерархия {route.hierarchy}</caption>
                      <thead>
                        <tr>
                          <th className={styles.matrixCorner} scope="col">Группа / проверка</th>
                          {visibleRuns.map(run => (
                            <th key={run.runId} scope="col" data-candidate={run.runId === candidateRunId || undefined} data-baseline={run.runId === baselineRunId || undefined}>
                              <span>{run.shortLabel}</span>
                              <small>{formatPushInvestigationDate(run.occurredAt)}</small>
                            </th>
                          ))}
                        </tr>
                      </thead>
                      <tbody>
                        {visibleHierarchyRows.map((row, rowIndex) => (
                          <tr key={row.nodeId} data-node-id={row.nodeId}>
                            <th scope="row" className={styles.matrixRowHeader} data-depth={row.depth}>
                              {row.hasChildren ? (
                                <PushButton
                                  appearance="transparent"
                                  size="small"
                                  className={styles.rowDisclosure}
                                  icon={expandedRows.has(row.nodeId) ? <ChevronDown aria-hidden="true" /> : <ChevronRight aria-hidden="true" />}
                                  aria-expanded={expandedRows.has(row.nodeId)}
                                  onClick={() => setExpandedRows(current => {
                                    const next = new Set(current);
                                    if (next.has(row.nodeId)) next.delete(row.nodeId);
                                    else next.add(row.nodeId);
                                    return next;
                                  })}
                                >
                                  <span><strong>{row.name}</strong><code>{row.code}</code></span>
                                </PushButton>
                              ) : (
                                <div className={`${styles.rowDisclosure} ${styles.rowLabel}`}>
                                  <span><strong>{row.name}</strong><code>{row.code}</code></span>
                                </div>
                              )}
                            </th>
                            {visibleRuns.map((run, runIndex) => {
                              const cell = row.cells.find(item => item.runId === run.runId);
                              if (!cell) return <td key={run.runId} className={styles.missingCell}><span aria-label={`${row.name}, ${run.shortLabel}: данных нет`}>—</span></td>;
                              const cellKey = `${row.nodeId}:${run.runId}`;
                              const selected = aggregateSelection?.row?.nodeId === row.nodeId
                                && aggregateSelection.runId === run.runId;
                              return (
                                <td key={run.runId}>
                                  <PushButton
                                    ref={element => {
                                      if (element) matrixCellRefs.current.set(cellKey, element);
                                      else matrixCellRefs.current.delete(cellKey);
                                    }}
                                    appearance="transparent"
                                    size="small"
                                    className={styles.matrixCell}
                                    data-tone={pushInvestigationCellTone(cell, route.metric)}
                                    data-selected={selected || undefined}
                                    data-anomaly={cell.anomalyIds.length > 0 || undefined}
                                    aria-label={pushInvestigationCellAccessibleName(row, run, cell, route.metric)}
                                    aria-pressed={selected}
                                    disabled={aggregateNavigationBlocked}
                                    tabIndex={matrixTabStopKey === cellKey ? 0 : -1}
                                    onFocus={() => setActiveCellKey(cellKey)}
                                    onKeyDown={event => handleMatrixKeyDown(event, rowIndex, runIndex)}
                                    onClick={() => selectCell(row, run)}
                                  >
                                    <strong>{pushInvestigationCellText(cell, route.metric)}</strong>
                                    {cell.affectedRowCount > 0 && <small>{cell.affectedRowCount}</small>}
                                    {cell.frozenVersion && <i aria-label={`Версия ${cell.frozenVersion}`}>{cell.frozenVersion}</i>}
                                  </PushButton>
                                </td>
                              );
                            })}
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
                <footer className={styles.matrixLegend}>
                  <span><i data-tone="positive" /> улучшение / высокий score</span>
                  <span><i data-tone="neutral" /> без значимого изменения</span>
                  <span><i data-tone="warning" /> требует внимания</span>
                  <span><i data-tone="danger" /> регрессия / ошибка</span>
                  <span><i data-tone="missing" /> N/A / нет baseline / несовместимо</span>
                </footer>

                <div className={styles.mobileHierarchy}>
                  {visibleHierarchyRows.map(row => {
                    const cell = row.cells.find(item => item.runId === candidateRunId);
                    if (!cell) return null;
                    const run = runById.get(cell.runId);
                    if (!run) return null;
                    const selected = aggregateSelection?.row?.nodeId === row.nodeId
                      && aggregateSelection.runId === run.runId;
                    return (
                      <PushButton
                        key={row.nodeId}
                        appearance="transparent"
                        className={styles.mobileHierarchyRow}
                        data-depth={row.depth}
                        data-tone={pushInvestigationCellTone(cell, route.metric)}
                        data-selected={selected || undefined}
                        aria-pressed={selected}
                        disabled={aggregateNavigationBlocked}
                        onClick={() => selectCell(row, run)}
                      >
                        <span><strong>{row.name}</strong><code>{row.code}</code></span>
                        <span>
                          <strong>{pushInvestigationCellText(cell, route.metric)}</strong>
                          <small>{cell.affectedRowCount == null
                            ? 'число строк недоступно'
                            : cell.affectedRowCount > 0
                              ? `${cell.affectedRowCount} строк`
                              : 'нет строк'}</small>
                        </span>
                      </PushButton>
                    );
                  })}
                </div>
              </section>
            </div>

            <aside className={styles.anomalyPanel} aria-labelledby="push-investigation-anomalies-title">
              <header className={styles.sectionHeading}>
                <div>
                  <h2 id="push-investigation-anomalies-title">Аномалии</h2>
                  <p>Ранг и причина принадлежат серверу.</p>
                </div>
                <span>{investigation.data.anomalies.length}</span>
              </header>
              {anomalyOptions.length > 1 && (
                <ToggleGroup className={styles.anomalyTabs} options={anomalyOptions} activeOption={anomalyFilter} onChange={value => setAnomalyFilter(value as AnomalyFilter)} size="sm" persistState={false} ariaLabel="Тип аномалии" />
              )}
              {visibleAnomalies.length === 0 ? (
                <p className={styles.anomalyEmpty}>Для выбранного типа сервер не вернул аномалий.</p>
              ) : (
                <ol className={styles.anomalyList}>
                  {visibleAnomalies.map(anomaly => {
                    const selected = route.anomalyId === anomaly.anomalyId;
                    return (
                      <li key={anomaly.anomalyId}>
                        <PushButton
                          appearance="transparent"
                          className={styles.anomalyButton}
                          data-selected={selected || undefined}
                          aria-pressed={selected}
                          disabled={aggregateNavigationBlocked}
                          onClick={() => selectAnomaly(anomaly)}
                        >
                          <span className={styles.anomalyTitle}>
                            <AlertTriangle aria-hidden="true" />
                            <strong>{pushInvestigationAnomalyTitle(anomaly)}</strong>
                            <PushStatusBadge tone={pushInvestigationSeverityTone(anomaly.severity)}>{anomaly.type}</PushStatusBadge>
                          </span>
                          <span className={styles.anomalyValue}>
                            {anomaly.delta != null ? formatPushInvestigationDelta(anomaly.delta) : anomaly.value != null ? formatPushInvestigationNumber(anomaly.value, 1) : 'Факт'}
                            {anomaly.affectedRowCount > 0 && <small>{anomaly.affectedRowCount} строк</small>}
                          </span>
                          <span className={styles.anomalyMeta}>{runById.get(anomaly.runId)?.shortLabel ?? anomaly.runId}{anomaly.evaluatorCode ? ` · ${anomaly.evaluatorCode}` : ''}</span>
                          <span className={styles.anomalyReason}>{pushInvestigationAnomalyExplanation(anomaly)}</span>
                        </PushButton>
                      </li>
                    );
                  })}
                </ol>
              )}
            </aside>
          </div>

          {selectedSelectionId && (
            <section className={styles.affectedPanel} aria-labelledby="push-investigation-affected-title">
              <header className={styles.affectedHeader}>
                <div>
                  <h2 id="push-investigation-affected-title">Затронутые строки</h2>
                  <p>{selectedAggregateName ?? 'Выбранный срез'} · точный evaluator result открывает доказательства.</p>
                </div>
                <PushButton appearance="transparent" size="small" icon={<X aria-hidden="true" />} onClick={clearAggregateSelection}>Закрыть список</PushButton>
              </header>
              {aggregateNavigationBlocked && !affectedRows.data && (
                <PushPageState className={styles.affectedState} kind="error" title="Навигация приостановлена" description="Обновите snapshot перед загрузкой нового списка строк." actionLabel="Обновить snapshot" onAction={() => void investigation.refetch()} />
              )}
              {!aggregateNavigationBlocked && affectedRows.isPending && <div className={styles.affectedState}><PushSpinner label="Загружаем затронутые строки" /></div>}
              {!aggregateNavigationBlocked && affectedRows.isError && (
                <PushPageState className={styles.affectedState} kind="error" title={affectedRows.error instanceof PushQualityInvestigationApiError && affectedRows.error.status === 410 ? 'Snapshot устарел' : 'Не удалось загрузить строки'} description="Aggregate selection сохранён. Обновите snapshot или повторите запрос." actionLabel="Повторить" onAction={() => void affectedRows.refetch()} />
              )}
              {affectedRows.data && affectedRows.data.totalItems === 0 && <PushPageState className={styles.affectedState} kind="empty" title="Затронутых строк нет" description="Нулевое количество принадлежит выбранному server-owned selection." />}
              {affectedRows.data && affectedRows.data.totalItems > 0 && (
                <>
                  <PushDataTable<PushInvestigationAffectedRow>
                    tableId="push-quality-investigation-affected-rows-v1"
                    ariaLabel="Строки, затронутые выбранной аномалией или ячейкой матрицы"
                    data={affectedRows.data.items}
                    defaultColumns={affectedColumns}
                    getItemId={row => row.rowId}
                    getRowLabel={row => `Строка ${row.rowNumber}`}
                    pagination={false}
                    framed={false}
                    responsiveCards
                    routeVerticalWheelToAncestor={false}
                    className={styles.affectedDataTable}
                  />
                  {affectedRows.data.totalPages > 1 && (
                    <footer className={styles.affectedPagination}>
                      <span>Страница {affectedRows.data.page + 1} из {affectedRows.data.totalPages} · {affectedRows.data.totalItems.toLocaleString('ru-RU')} строк</span>
                      <div role="group" aria-label="Пагинация затронутых строк">
                        <PushButton appearance="secondary" size="small" icon={<ArrowLeft aria-hidden="true" />} disabled={aggregateNavigationBlocked || affectedPage <= 0} onClick={() => setAffectedPage(page => Math.max(0, page - 1))}>Назад</PushButton>
                        <PushButton appearance="secondary" size="small" icon={<ArrowRight aria-hidden="true" />} disabled={aggregateNavigationBlocked || affectedPage >= affectedRows.data.totalPages - 1} onClick={() => setAffectedPage(page => page + 1)}>Далее</PushButton>
                      </div>
                    </footer>
                  )}
                </>
              )}
            </section>
          )}
        </div>
      )}

      <p className={styles.liveRegion} aria-live="polite">{announcement}</p>
    </div>
  );

  const evidence = exactSelection && route.evidenceOpen ? (
    <EvidenceRail
      projectId={projectId}
      aggregateName={selectedAggregateName}
      exact={exactSelection}
      detail={detailQuery.data}
      detailPending={detailQuery.isPending}
      detailError={detailQuery.error}
      snapshotWatermark={investigation.data?.snapshot.dataWatermark ?? ''}
      frozenVersion={aggregateSelection?.cell?.frozenVersion ?? null}
      modal={compactEvidence}
      navigationBlocked={aggregateNavigationBlocked}
      position={exactPosition}
      total={exactResults.length}
      onRetry={() => void detailQuery.refetch()}
      onPrevious={() => moveExactResult(-1)}
      onNext={() => moveExactResult(1)}
      onClose={closeEvidence}
    />
  ) : null;

  const exportHref = !aggregateNavigationBlocked
    && investigation.data?.capabilities.export
    && investigation.data.snapshot.token
    && selectedSelectionId
    ? buildPushQualityInvestigationExportUrl(
        projectId,
        investigation.data.snapshot.token,
        selectedSelectionId,
      )
    : null;

  return (
    <PushQualitySectionShell
      activeSection="investigation"
      layout="detail-first"
      title="Исследование качества"
      projectId={projectId}
      onProjectChange={changeProject}
      actions={(
        <div className={styles.headerActions}>
          {exportHref && (
            <PushButton as="a" href={exportHref} appearance="secondary">Экспорт</PushButton>
          )}
          <PushButton
            appearance="primary"
            icon={<RefreshCw aria-hidden="true" />}
            loading={investigation.isFetching && !investigation.isPending}
            disabled={!projectId || investigation.isPending}
            onClick={() => void investigation.refetch()}
          >
            Обновить
          </PushButton>
        </div>
      )}
    >
      <main className={styles.page} data-push-quality-investigation>
        {evidence ? (
          <>
            <PushQualityResizableRailLayout
              className={styles.resizableLayout}
              mainClassName={styles.resizableMain}
              railClassName={styles.resizableRail}
              main={content}
              rail={evidence}
              railAriaLabel="Доказательства выбранного результата"
              resizeAriaLabel="Изменить ширину панели доказательств"
              storageKey="push-quality-investigation-evidence-rail-width"
              defaultRailWidth={376}
              minimumRailWidth={320}
              minimumMainWidth={720}
              maximumRailWidth={520}
            />
            {compactEvidence && (
              <PushButton
                className={styles.evidenceBackdrop}
                appearance="transparent"
                icon={<PanelRightClose aria-hidden="true" />}
                tabIndex={-1}
                aria-label="Закрыть панель доказательств"
                onClick={closeEvidence}
              />
            )}
          </>
        ) : content}
      </main>
    </PushQualitySectionShell>
  );
};
