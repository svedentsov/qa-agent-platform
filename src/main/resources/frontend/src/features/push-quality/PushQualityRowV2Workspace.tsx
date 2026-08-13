import {
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import { useQuery } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useState,
} from 'react';
import { Button } from '../../components/elements';
import { useRouter } from '../../hooks/useRouter';
import {
  getPushEvaluationStatus,
  getPushRowDetail,
  getPushSemanticExchange,
} from './api';
import {
  pushErrorText,
  pushMachineValueLabel,
  pushReasonLabel,
} from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import {
  buildPushQualityRowRoute,
} from './pushQualityRowRoute';
import {
  formatV2Date,
  formatV2Metric,
  jsonV2,
  matchV2EvaluatorStages,
  parseV2EvaluatorResultsWithDiagnostics,
  shortV2Fingerprint,
  sortV2EvaluatorResults,
  v2EvaluatorCategory,
  v2EvaluatorKey,
  v2EvaluatorNeedsAttention,
  v2EvaluatorOutcomeLabel,
  v2EvaluatorScore,
  v2EvaluatorStatusLabel,
  v2EvaluatorSummary,
  v2VerdictPresentation,
  type V2EvaluatorCategory,
  type V2EvaluatorResult,
} from './pushQualityRowV2Presentation';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import type {
  PushFindingDetail,
  PushRowDetail,
  PushSemanticStageDetail,
} from './types';
import styles from './PushQualityRowV2Page.module.css';

type Props = {
  runId: string;
  rowId: string;
  rowEvaluationId?: string;
};

type EvaluatorFilter = 'attention' | V2EvaluatorCategory | 'all';
type InspectorTab = 'summary' | 'request' | 'response' | 'metadata';
type SectionId = 'overview' | 'evaluators' | 'versions' | 'diagnostics';

const V2_SECTIONS: Array<{
  id: SectionId;
  label: string;
  panelId: string;
}> = [
  { id: 'overview', label: 'Решение', panelId: 'push-quality-row-v2-overview' },
  { id: 'evaluators', label: 'Проверки', panelId: 'push-quality-row-v2-evaluators' },
  { id: 'versions', label: 'Версии', panelId: 'push-quality-row-v2-versions' },
  { id: 'diagnostics', label: 'Диагностика', panelId: 'push-quality-row-v2-diagnostics' },
];

const FILTERS: Array<{ id: EvaluatorFilter; label: string }> = [
  { id: 'attention', label: 'Требуют внимания' },
  { id: 'scored', label: 'Числовая оценка' },
  { id: 'violation', label: 'Нарушения' },
  { id: 'review', label: 'Ручная проверка' },
  { id: 'abstain', label: 'Без решения' },
  { id: 'compliant', label: 'Соответствуют' },
  { id: 'all', label: 'Все' },
];

const TAB_LABELS: Record<InspectorTab, string> = {
  summary: 'Итог',
  request: 'Запрос LLM',
  response: 'Ответ LLM',
  metadata: 'Метаданные',
};

const sectionFromHash = (hash: string): SectionId => {
  const section = V2_SECTIONS.find(item => `#${item.panelId}` === hash);
  return section?.id ?? 'overview';
};

const categoryCount = (
  results: V2EvaluatorResult[],
  filter: EvaluatorFilter,
): number => {
  if (filter === 'all') return results.length;
  if (filter === 'attention') {
    return results.filter(v2EvaluatorNeedsAttention).length;
  }
  return results.filter(result => v2EvaluatorCategory(result) === filter).length;
};

const resultMatchesFilter = (
  result: V2EvaluatorResult,
  filter: EvaluatorFilter,
): boolean => {
  const category = v2EvaluatorCategory(result);
  if (filter === 'all') return true;
  if (filter === 'attention') return v2EvaluatorNeedsAttention(result);
  return category === filter;
};

const traceStageLabel = (stage: PushSemanticStageDetail): string => (
  stage.attemptNumber > 1
    ? `Попытка ${stage.attemptNumber} · ${pushMachineValueLabel(stage.status)}`
    : `Попытка ${stage.attemptNumber}`
);

const traceReasonText = (reasonCode: string | null | undefined): string => {
  const code = reasonCode ?? 'NOT_AVAILABLE';
  const label = pushReasonLabel(code);
  return label === code ? code : `${label} · ${code}`;
};

const preferredV2Stage = (
  stages: readonly PushSemanticStageDetail[],
): PushSemanticStageDetail | null => [...stages].sort((left, right) => {
  const completedDelta = Number(right.status === 'COMPLETED')
    - Number(left.status === 'COMPLETED');
  return completedDelta || right.attemptNumber - left.attemptNumber;
})[0] ?? null;

const OutcomeMark = ({ category }: { category: V2EvaluatorCategory }) => (
  <span
    className={styles.outcome}
    data-outcome={category}
    aria-hidden="true"
  />
);

const EvaluatorRow = ({
  result,
  selected,
  onSelect,
}: {
  result: V2EvaluatorResult;
  selected: boolean;
  onSelect: () => void;
}) => {
  const category = v2EvaluatorCategory(result);
  return (
    <li>
      <button
        type="button"
        className={styles.evaluatorRow}
        data-outcome={category}
        data-selected={selected ? 'true' : 'false'}
        aria-pressed={selected}
        onClick={onSelect}
      >
        <span className={styles.evaluatorRowMain}>
          <OutcomeMark category={category} />
          <span className={styles.evaluatorIdentity}>
            <strong>{result.evaluatorCode}</strong>
            <span className={styles.evaluatorMeta}>
              {result.familyCode} · v{result.evaluatorVersion}
            </span>
          </span>
          <span className={styles.evaluatorScore}>
            {v2EvaluatorScore(result)}
          </span>
        </span>
        <span className={styles.evaluatorSummary}>
          <strong>{v2EvaluatorOutcomeLabel(result)}</strong>
          <span>{v2EvaluatorSummary(result)}</span>
        </span>
      </button>
    </li>
  );
};

type Exchange = Awaited<ReturnType<typeof getPushSemanticExchange>>;

const InspectorTrace = ({
  tab,
  exchange,
  isLoading,
  error,
  onRetry,
}: {
  tab: Exclude<InspectorTab, 'summary'>;
  exchange: Exchange | undefined;
  isLoading: boolean;
  error: unknown;
  onRetry: () => void;
}) => {
  if (isLoading) {
    return (
      <div className={styles.loading} role="status">
        <Spinner label="Загружаем сохранённый обмен с LLM" />
      </div>
    );
  }
  if (error) {
    return (
      <div className={styles.localError} role="status">
        <p>{pushErrorText(error, 'Не удалось загрузить обмен с LLM')}</p>
        <Button className={styles.retryButton} appearance="secondary" onClick={onRetry}>
          Повторить загрузку
        </Button>
      </div>
    );
  }
  if (!exchange) return null;

  if (tab === 'request') {
    const exactBody = exchange.request?.body
      ? jsonV2(exchange.request.body)
      : exchange.llmRequestText;
    return (
      <div className={styles.tabPanel}>
        <div className={styles.traceState}>
          <strong>Тело запроса к LLM</strong>
          <span>{exactBody
            ? exchange.request?.body
              ? 'Сохранённое точное тело запроса'
              : 'Сохранённые видимые сообщения запроса'
            : traceReasonText(exchange.requestReasonCode)}
          </span>
        </div>
        {exactBody ? (
          <pre
            className={styles.codeBlock}
            role="region"
            aria-label="Тело запроса к LLM"
            tabIndex={0}
          >
            {exactBody}
          </pre>
        ) : (
          <p className={styles.emptyState}>
            Точное тело запроса для этой попытки не было сохранено.
          </p>
        )}
      </div>
    );
  }

  if (tab === 'response') {
    return (
      <div className={styles.tabPanel}>
        <div className={styles.traceState}>
          <strong>Тело ответа LLM</strong>
          <span>{exchange.llmResponseText
            ? 'Сохранённый финальный ответ модели'
            : traceReasonText(
              exchange.llmResponseUnavailableReason
              ?? exchange.responseReasonCode
            )}
          </span>
        </div>
        {exchange.llmResponseText ? (
          <pre
            className={styles.codeBlock}
            role="region"
            aria-label="Тело ответа LLM"
            tabIndex={0}
          >
            {exchange.llmResponseText}
          </pre>
        ) : (
          <p className={styles.emptyState}>
            Финальный текст ответа для этой попытки не был сохранён.
          </p>
        )}
        {exchange.response?.payload && (
          <details className={styles.rawDetails}>
            <summary>Нормализованный результат</summary>
            <pre className={styles.rawPre} tabIndex={0}>
              {jsonV2(exchange.response.payload)}
            </pre>
          </details>
        )}
      </div>
    );
  }

  return (
    <div className={styles.tabPanel}>
      <dl className={styles.summaryGrid}>
        <div className={styles.summaryItem}>
          <dt>Статус попытки</dt>
          <dd>{pushMachineValueLabel(exchange.attemptStatus)}</dd>
        </div>
        <div className={styles.summaryItem}>
          <dt>Начало</dt>
          <dd>{formatV2Date(exchange.startedAt)}</dd>
        </div>
        <div className={styles.summaryItem}>
          <dt>Завершение</dt>
          <dd>{formatV2Date(exchange.completedAt)}</dd>
        </div>
        <div className={styles.summaryItem}>
          <dt>Хранение до</dt>
          <dd>{formatV2Date(exchange.retentionDeadline)}</dd>
        </div>
        <div className={styles.summaryItem}>
          <dt>Raw HTTP-ответ</dt>
          <dd>{exchange.rawProviderResponseStored ? 'Сохранён' : 'Не сохраняется'}</dd>
        </div>
        <div className={styles.summaryItem}>
          <dt>Внутреннее reasoning</dt>
          <dd>{exchange.reasoningStored ? 'Сохранено' : 'Не сохраняется'}</dd>
        </div>
        <div className={styles.summaryItem}>
          <dt>Причина ошибки попытки</dt>
          <dd>{exchange.failureReasonCode
            ? traceReasonText(exchange.failureReasonCode)
            : 'Нет'}</dd>
        </div>
        <div className={styles.summaryItem}>
          <dt>Доступность запроса</dt>
          <dd>{exchange.requestReasonCode
            ? traceReasonText(exchange.requestReasonCode)
            : pushMachineValueLabel(exchange.requestState)}</dd>
        </div>
        <div className={styles.summaryItem}>
          <dt>Доступность ответа</dt>
          <dd>{exchange.llmResponseUnavailableReason || exchange.responseReasonCode
            ? traceReasonText(
              exchange.llmResponseUnavailableReason ?? exchange.responseReasonCode,
            )
            : pushMachineValueLabel(exchange.responseState)}</dd>
        </div>
      </dl>
    </div>
  );
};

const EvaluatorInspector = ({
  detail,
  result,
}: {
  detail: PushRowDetail;
  result: V2EvaluatorResult | null;
}) => {
  const [tab, setTab] = useState<InspectorTab>('summary');
  const stages = useMemo(
    () => result ? matchV2EvaluatorStages(result, detail.semanticStages) : [],
    [detail.semanticStages, result],
  );
  const preferredStage = useMemo(() => preferredV2Stage(stages), [stages]);
  const [selectedAttemptId, setSelectedAttemptId] = useState<string | null>(null);
  const selectedStage = stages.find(
    stage => stage.stageAttemptId === selectedAttemptId,
  ) ?? preferredStage;

  useEffect(() => {
    setSelectedAttemptId(preferredStage?.stageAttemptId ?? null);
    setTab('summary');
  }, [preferredStage?.stageAttemptId, result ? v2EvaluatorKey(result) : null]);

  const exchangeQuery = useQuery({
    queryKey: pushQualityKeys.semanticExchange(
      detail.runId,
      detail.rowId,
      detail.rowEvaluationId,
      selectedStage?.stageAttemptId ?? 'unselected',
    ),
    queryFn: () => {
      if (!selectedStage) throw new Error('Попытка LLM не выбрана');
      return getPushSemanticExchange(
        detail.runId,
        detail.rowId,
        detail.rowEvaluationId,
        selectedStage.stageAttemptId,
      );
    },
    enabled: Boolean(selectedStage && tab !== 'summary'),
    retry: false,
    placeholderData: undefined,
    gcTime: 0,
    staleTime: 0,
  });
  const availableTabs = (Object.keys(TAB_LABELS) as InspectorTab[])
    .filter(tabId => tabId === 'summary' || selectedStage);
  const selectAdjacentTab = (
    event: React.KeyboardEvent<HTMLButtonElement>,
    tabId: InspectorTab,
  ) => {
    const direction = event.key === 'ArrowRight' || event.key === 'ArrowDown'
      ? 1
      : event.key === 'ArrowLeft' || event.key === 'ArrowUp'
        ? -1
        : 0;
    const targetIndex = event.key === 'Home'
      ? 0
      : event.key === 'End'
        ? availableTabs.length - 1
        : direction === 0
          ? -1
          : (availableTabs.indexOf(tabId) + direction + availableTabs.length)
            % availableTabs.length;
    if (targetIndex < 0) return;
    event.preventDefault();
    const targetTab = availableTabs[targetIndex];
    setTab(targetTab);
    window.requestAnimationFrame(() => {
      document.getElementById(`v2-inspector-tab-${targetTab}`)?.focus();
    });
  };

  if (!result) {
    return (
      <section className={styles.inspector} aria-label="Инспектор проверки">
        <p className={styles.emptyState}>Выберите проверку, чтобы увидеть детали.</p>
      </section>
    );
  }

  return (
    <section className={styles.inspector} aria-labelledby="v2-inspector-title">
      <header className={styles.inspectorHeader}>
        <h3 id="v2-inspector-title">{result.evaluatorCode}</h3>
        <p>Выбранная проверка · {result.familyCode} · версия {result.evaluatorVersion}</p>
        {stages.length > 1 && (
          <label className={styles.attemptPicker}>
            <span>Попытка LLM</span>
            <select
              value={selectedStage?.stageAttemptId ?? ''}
              onChange={event => setSelectedAttemptId(event.target.value)}
            >
              {stages.map(stage => (
                <option key={stage.stageAttemptId} value={stage.stageAttemptId}>
                  {traceStageLabel(stage)}
                </option>
              ))}
            </select>
          </label>
        )}
      </header>

      <div className={styles.tabs} role="tablist" aria-label="Детали проверки">
        {(Object.keys(TAB_LABELS) as InspectorTab[]).map(tabId => {
          const unavailable = tabId !== 'summary' && !selectedStage;
          return (
            <button
              key={tabId}
              type="button"
              className={styles.tab}
              role="tab"
              id={`v2-inspector-tab-${tabId}`}
              aria-selected={tab === tabId}
              aria-controls="v2-inspector-panel"
              tabIndex={tab === tabId ? 0 : -1}
              disabled={unavailable}
              title={unavailable ? 'Для этой проверки нет сохранённой попытки LLM' : undefined}
              onClick={() => setTab(tabId)}
              onKeyDown={event => selectAdjacentTab(event, tabId)}
            >
              {TAB_LABELS[tabId]}
            </button>
          );
        })}
      </div>

      <div
        id="v2-inspector-panel"
        role="tabpanel"
        aria-labelledby={`v2-inspector-tab-${tab}`}
      >
        {tab === 'summary' ? (
          <div className={styles.tabPanel}>
            <dl className={styles.summaryGrid}>
              <div className={styles.summaryItem}>
                <dt>Итог</dt>
                <dd>{v2EvaluatorOutcomeLabel(result)}</dd>
              </div>
              <div className={styles.summaryItem}>
                <dt>Статус</dt>
                <dd>{v2EvaluatorStatusLabel(result)}</dd>
              </div>
              <div className={styles.summaryItem}>
                <dt>Балл</dt>
                <dd>{v2EvaluatorScore(result)}</dd>
              </div>
              <div className={styles.summaryItem}>
                <dt>Вклад в балл</dt>
                <dd>{formatV2Metric(
                  result.resultSchemaVersion === 'push-evaluator-result-envelope-v2'
                    ? result.weightedFormulaContribution
                    : result.scoreContribution,
                )}</dd>
              </div>
              <div className={styles.summaryItem}>
                <dt>Штраф</dt>
                <dd>{formatV2Metric(result.penaltyContribution)}</dd>
              </div>
              <div className={styles.summaryItem}>
                <dt>Роль в решении</dt>
                <dd>{pushMachineValueLabel(result.decisionAuthority)}</dd>
              </div>
            </dl>
            <div className={styles.traceState}>
              <strong>{v2EvaluatorSummary(result)}</strong>
              <span>
                {result.resultSchemaVersion === 'push-evaluator-result-envelope-v2'
                  ? `Шкала: ${result.scoreScaleVersion ?? '—'} · группа: ${result.scoreGroupId ?? 'не назначена'}`
                  : `Код результата: ${result.outcomeCode ?? result.safeSummaryCode}`}
              </span>
            </div>
            {result.resultSchemaVersion === 'push-evaluator-result-envelope-v2'
              && result.evidence.length > 0 && (
              <div className={styles.findingPayloads}>
                <div>
                  <strong>Доказательства оценки</strong>
                  <ul>
                    {result.evidence.map(evidence => (
                      <li key={`${evidence.field}:${evidence.occurrence}:${evidence.quote}`}>
                        <code>{evidence.field}</code>: «{evidence.quote}»
                      </li>
                    ))}
                  </ul>
                </div>
              </div>
            )}
            {!selectedStage && (
              <p className={styles.emptyState}>
                Для этой проверки нет отдельной LLM-попытки. Итог остаётся доступен,
                а вкладки трассы отключены.
              </p>
            )}
          </div>
        ) : (
          <InspectorTrace
            tab={tab}
            exchange={exchangeQuery.data}
            isLoading={exchangeQuery.isLoading}
            error={exchangeQuery.error}
            onRetry={() => void exchangeQuery.refetch()}
          />
        )}
      </div>
    </section>
  );
};

const FindingRow = ({ finding }: { finding: PushFindingDetail }) => (
  <li className={styles.finding} data-severity={finding.severity.toLowerCase()}>
    <div>
      <strong>{pushMachineValueLabel(finding.ruleCode)}</strong>
      <span>{pushMachineValueLabel(finding.severity)} · {pushMachineValueLabel(finding.source)}</span>
    </div>
    <span>{finding.blocksRelease ? 'Блокирует выпуск' : pushMachineValueLabel(finding.resolution)}</span>
    <details className={styles.findingEvidence}>
      <summary>Доказательства и диагностика</summary>
      <dl className={styles.findingFacts}>
        <div>
          <dt>Код обоснования</dt>
          <dd>{finding.rationaleCode ?? '—'}</dd>
        </div>
        <div>
          <dt>Проверка доказательства</dt>
          <dd>{pushMachineValueLabel(finding.verificationStatus)}</dd>
        </div>
      </dl>
      <div className={styles.findingPayloads}>
        <div>
          <strong>Evidence</strong>
          <pre className={styles.rawPre} tabIndex={0}>{jsonV2(finding.evidence)}</pre>
        </div>
        <div>
          <strong>Details</strong>
          <pre className={styles.rawPre} tabIndex={0}>{jsonV2(finding.details)}</pre>
        </div>
      </div>
    </details>
  </li>
);

export const PushQualityRowV2Workspace: React.FC<Props> = ({
  runId,
  rowId,
  rowEvaluationId,
}) => {
  const { navigate } = useRouter();
  const [filter, setFilter] = useState<EvaluatorFilter>('attention');
  const [search, setSearch] = useState('');
  const [selectedResultKey, setSelectedResultKey] = useState<string | null>(null);
  const [selectedSection, setSelectedSection] = useState<SectionId>(
    () => sectionFromHash(window.location.hash),
  );

  const detailQuery = useQuery({
    queryKey: pushQualityKeys.row(runId, rowId, rowEvaluationId),
    queryFn: () => getPushRowDetail(runId, rowId, rowEvaluationId),
    retry: false,
    refetchInterval: query => {
      if (query.state.status !== 'success') return false;
      const status = query.state.data?.evaluationStatus;
      return status && ['COMPLETED', 'FAILED', 'CANCELLED'].includes(status)
        ? false
        : 2000;
    },
    ...pushIdentityQuery,
  });
  const runQuery = useQuery({
    queryKey: pushQualityKeys.run(runId),
    queryFn: () => getPushEvaluationStatus(runId),
    retry: false,
    ...pushIdentityQuery,
  });
  const detail = detailQuery.data;
  const parsedResults = useMemo(
    () => parseV2EvaluatorResultsWithDiagnostics(detail?.displayMetrics ?? {}),
    [detail?.displayMetrics],
  );
  const results = useMemo(
    () => sortV2EvaluatorResults(parsedResults.results),
    [parsedResults.results],
  );
  const normalizedSearch = search.trim().toLocaleLowerCase('ru-RU');
  const visibleResults = useMemo(() => results.filter(result => {
    if (!resultMatchesFilter(result, filter)) return false;
    if (!normalizedSearch) return true;
    return [
      result.evaluatorCode,
      result.familyCode,
      result.safeSummaryCode,
      result.outcomeCode ?? '',
      result.reason ?? '',
    ].some(value => value.toLocaleLowerCase('ru-RU').includes(normalizedSearch));
  }), [filter, normalizedSearch, results]);
  const selectedResult = results.find(
    result => visibleResults.includes(result)
      && v2EvaluatorKey(result) === selectedResultKey,
  ) ?? visibleResults[0] ?? null;

  const selectedKey = selectedResult ? v2EvaluatorKey(selectedResult) : null;
  useEffect(() => {
    setSelectedResultKey(selectedKey);
  }, [selectedKey]);

  const selectSection = useCallback((sectionId: string) => {
    const section = V2_SECTIONS.find(item => item.id === sectionId);
    if (!section) return;
    setSelectedSection(section.id);
    navigate(`${window.location.pathname}${window.location.search}#${section.panelId}`);
    window.requestAnimationFrame(() => {
      const target = document.getElementById(section.panelId);
      if (target instanceof HTMLDetailsElement) target.open = true;
      target?.scrollIntoView?.({
        behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches
          ? 'auto'
          : 'smooth',
        block: 'start',
      });
    });
  }, [navigate]);

  useEffect(() => {
    const sync = () => setSelectedSection(sectionFromHash(window.location.hash));
    window.addEventListener('hashchange', sync);
    return () => window.removeEventListener('hashchange', sync);
  }, []);

  useEffect(() => {
    if (!detail || !window.location.hash) return;
    const section = V2_SECTIONS.find(item => `#${item.panelId}` === window.location.hash);
    if (!section) return;
    const target = document.getElementById(section.panelId);
    if (target instanceof HTMLDetailsElement) target.open = true;
    target?.scrollIntoView?.({
      behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches
        ? 'auto'
        : 'smooth',
      block: 'start',
    });
  }, [detail?.rowEvaluationId]);

  const classicPath = buildPushQualityRowRoute({
    version: 'legacy',
    runId,
    rowId,
    rowEvaluationId: detail?.rowEvaluationId ?? rowEvaluationId,
  });
  const filePath = `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}`
    + `${runQuery.data?.projectId
      ? `?projectId=${encodeURIComponent(runQuery.data.projectId)}`
      : ''}#push-quality-section-score`;
  const verdict = detail ? v2VerdictPresentation(detail) : null;
  const attentionCount = categoryCount(results, 'attention');
  const totalInputTokens = detail?.semanticStages.reduce(
    (sum, stage) => sum + stage.inputTokens,
    0,
  ) ?? 0;
  const totalOutputTokens = detail?.semanticStages.reduce(
    (sum, stage) => sum + stage.outputTokens,
    0,
  ) ?? 0;
  const totalLatencyMillis = detail?.semanticStages.reduce(
    (sum, stage) => sum + stage.latencyMillis,
    0,
  ) ?? 0;

  return (
    <PushQualitySectionShell
      activeSection="audits"
      layout="detail-first"
      title={detail
        ? `Строка #${detail.rowNumber} · новая версия`
        : 'Новая версия оценки строки'}
      projectId={runQuery.data?.projectId ?? ''}
      breadcrumbFileName={
        runQuery.data?.sourceFilename
        ?? (runQuery.data?.sourceSha256
          ? `CSV · ${runQuery.data.sourceSha256.slice(0, 12)}`
          : null)
      }
      breadcrumbFileHref={`/ai-agent-testing/push-quality/${encodeURIComponent(runId)}?view=overview`}
      onProjectChange={projectId => navigate(
        `/ai-agent-testing/push-quality/audits${projectId
          ? `?projectId=${encodeURIComponent(projectId)}`
          : ''}`,
      )}
      navigationActions={(
        <div className={styles.shellActions}>
          <div className={styles.viewSwitch} aria-label="Версия интерфейса">
            <a href={classicPath}>Классический</a>
            <span className={styles.viewSwitchCurrent} aria-current="page">V2</span>
          </div>
          <a className={styles.classicLink} href={filePath}>К оценке файла</a>
        </div>
      )}
      contextNavigation={{
        kind: 'anchors',
        ariaLabel: 'Разделы новой версии оценки строки',
        selectedValue: selectedSection,
        items: V2_SECTIONS,
        onSelect: selectSection,
      }}
    >
      <div className={styles.page} data-push-quality-row-v2-page>
        <div className={styles.body}>
          {detailQuery.isLoading && !detailQuery.isError && (
            <div className={styles.loading} role="status">
              <Spinner size="large" label="Загружаем новую версию оценки строки" />
            </div>
          )}
          {detailQuery.isError && (
            <MessageBar intent="error" className={styles.errorState}>
              <MessageBarBody>
                <p>{pushErrorText(detailQuery.error, 'Не удалось загрузить оценку строки')}</p>
                <Button
                  className={styles.retryButton}
                  appearance="secondary"
                  onClick={() => void detailQuery.refetch()}
                >
                  Повторить загрузку
                </Button>
              </MessageBarBody>
            </MessageBar>
          )}

          {detail && (
            <>
              <section
                id="push-quality-row-v2-overview"
                className={`${styles.hero} ${styles.sectionAnchor}`}
                data-tone={verdict?.tone ?? 'neutral'}
                aria-labelledby="v2-verdict-title"
              >
                <div className={styles.heroCopy}>
                  <h2 id="v2-verdict-title">{verdict?.title}</h2>
                  <span className={styles.readonlyBadge}>Новая версия · только просмотр</span>
                  <p className={styles.heroSummary}>{verdict?.summary}</p>
                  <p className={styles.heroNextStep}>{verdict?.nextStep}</p>
                </div>
                <dl className={styles.heroMetrics}>
                  <div className={styles.heroMetric}>
                    <dt>Балл</dt>
                    <dd>{formatV2Metric(detail.qualityScore)}</dd>
                  </div>
                  {verdict?.isOverridden && (
                    <div className={styles.heroMetric}>
                      <dt>Системный вердикт</dt>
                      <dd>{pushMachineValueLabel(detail.systemVerdict)}</dd>
                    </div>
                  )}
                  <div className={styles.heroMetric}>
                    <dt>Ручное решение</dt>
                    <dd>{pushMachineValueLabel(detail.reviewState)}</dd>
                  </div>
                  <div className={styles.heroMetric}>
                    <dt>Требуют внимания</dt>
                    <dd>{attentionCount} из {results.length}</dd>
                  </div>
                </dl>
              </section>

              <div className={styles.layout}>
                <aside className={styles.dossier} aria-labelledby="v2-dossier-title">
                  <header className={styles.dossierHeader}>
                    <div>
                      <h2 id="v2-dossier-title">Исходное сообщение</h2>
                      <p>Досье строки и версия источника</p>
                    </div>
                    <span className={styles.readonlyBadge}>read-only</span>
                  </header>

                  {detail.content ? (
                    <div className={styles.messageBlock}>
                      <strong>{detail.content.title || 'Без заголовка'}</strong>
                      <p>{detail.content.description || 'Без текста'}</p>
                    </div>
                  ) : (
                    <p className={styles.expiredNotice}>
                      Исходный текст недоступен по политике хранения. Сохранённые
                      результаты проверок и история ниже остаются доступны.
                    </p>
                  )}

                  <dl className={styles.facts}>
                    <div className={styles.fact}>
                      <dt>Строка</dt><dd>#{detail.rowNumber}</dd>
                    </div>
                    <div className={styles.fact}>
                      <dt>Пользователь</dt><dd>{detail.maskedUserId}</dd>
                    </div>
                    <div className={styles.fact}>
                      <dt>Версия</dt><dd>#{detail.revisionNumber}</dd>
                    </div>
                    <div className={styles.fact}>
                      <dt>Канал</dt><dd>{detail.platform} · {detail.provider}</dd>
                    </div>
                    <div className={styles.fact}>
                      <dt>Кеш</dt><dd>{pushMachineValueLabel(detail.cacheStatus)}</dd>
                    </div>
                    <div className={styles.fact}>
                      <dt>Вклад в файл</dt>
                      <dd>{detail.contributesToBatchVerdict ? 'Учитывается' : 'Отдельная версия'}</dd>
                    </div>
                  </dl>

                  <a className={styles.dossierLink} href={classicPath}>
                    Перейти к действиям в классическом виде
                  </a>
                </aside>

                <main className={styles.main}>
                  <section
                    id="push-quality-row-v2-evaluators"
                    className={`${styles.workbench} ${styles.sectionAnchor}`}
                    aria-labelledby="v2-evaluators-title"
                  >
                    <header className={styles.workbenchHeader}>
                      <div>
                        <h2 id="v2-evaluators-title">Результаты проверок</h2>
                        <p className={styles.workbenchIntro}>
                          Сначала показаны сигналы, которые требуют решения.
                          Выберите проверку, чтобы увидеть её результат и обмен с LLM.
                        </p>
                      </div>
                      <label className={styles.search}>
                        <span>Найти проверку</span>
                        <input
                          type="search"
                          value={search}
                          placeholder="Код или семейство"
                          onChange={event => setSearch(event.target.value)}
                        />
                      </label>
                    </header>

                    <div className={styles.filterRow} aria-label="Фильтр результатов">
                      {FILTERS.map(item => (
                        <button
                          key={item.id}
                          type="button"
                          className={styles.filterChip}
                          data-active={filter === item.id ? 'true' : 'false'}
                          aria-pressed={filter === item.id}
                          onClick={() => setFilter(item.id)}
                        >
                          <span>{item.label}</span>
                          <span className={styles.filterCount}>
                            {categoryCount(results, item.id)}
                          </span>
                        </button>
                      ))}
                    </div>

                    {parsedResults.rejectedCount > 0 && (
                      <MessageBar intent="warning">
                        <MessageBarBody>
                          {parsedResults.rejectedCount === 1
                            ? 'Один результат проверки отклонён: формат данных не соответствует контракту.'
                            : `${parsedResults.rejectedCount} результатов проверок отклонены: формат данных не соответствует контракту.`}
                        </MessageBarBody>
                      </MessageBar>
                    )}

                    {results.length === 0 ? (
                      <p className={styles.emptyState}>
                        {parsedResults.rejectedCount > 0
                          ? 'Ни один результат проверки не прошёл проверку контракта.'
                          : 'Закреплённые проверки не вернули результатов.'}
                      </p>
                    ) : (
                      <div className={styles.workbenchBody}>
                        <section className={styles.evaluatorPane} aria-label="Список проверок">
                          {visibleResults.length > 0 ? (
                            <ul className={styles.evaluatorList}>
                              {visibleResults.map(result => (
                                <EvaluatorRow
                                  key={v2EvaluatorKey(result)}
                                  result={result}
                                  selected={selectedResult
                                    ? v2EvaluatorKey(result) === v2EvaluatorKey(selectedResult)
                                    : false}
                                  onSelect={() => setSelectedResultKey(v2EvaluatorKey(result))}
                                />
                              ))}
                            </ul>
                          ) : (
                            <p className={styles.emptyState}>
                              По выбранному фильтру проверок нет.
                            </p>
                          )}
                        </section>
                        <EvaluatorInspector detail={detail} result={selectedResult} />
                      </div>
                    )}
                  </section>

                  <section className={styles.manualSection} aria-labelledby="v2-manual-title">
                    <header className={styles.sectionHeading}>
                      <div>
                        <h2 id="v2-manual-title">Ручное решение</h2>
                      </div>
                      <a href={classicPath}>Открыть действия</a>
                    </header>
                    {detail.findings.length > 0 ? (
                      <ul className={styles.findingsList}>
                        {detail.findings.map(finding => (
                          <FindingRow key={finding.id} finding={finding} />
                        ))}
                      </ul>
                    ) : attentionCount > 0 ? (
                      <p>
                        Отдельных замечаний нет, но {attentionCount} из {results.length}
                        проверок требуют внимания. Решение принимается по результатам
                        evaluators, показанным выше.
                      </p>
                    ) : (
                      <p>Открытых замечаний и сигналов ручной проверки нет.</p>
                    )}
                  </section>

                  <section
                    id="push-quality-row-v2-versions"
                    className={`${styles.historySection} ${styles.sectionAnchor}`}
                    aria-labelledby="v2-versions-title"
                  >
                    <header className={styles.sectionHeading}>
                      <div>
                        <h2 id="v2-versions-title">Версии оценки</h2>
                      </div>
                    </header>
                    <ol className={styles.revisions}>
                      {detail.revisionHistory.map(revision => {
                        const current = revision.rowEvaluationId === detail.rowEvaluationId;
                        return (
                          <li
                            key={revision.rowEvaluationId}
                            className={`${styles.revision} ${current ? styles.revisionCurrent : ''}`}
                          >
                            <div>
                              <strong>Версия #{revision.revisionNumber}</strong>
                              <span>
                                {pushMachineValueLabel(revision.effectiveVerdict ?? revision.status)}
                                {' · '}{formatV2Date(revision.completedAt ?? revision.createdAt)}
                              </span>
                            </div>
                            <div className={styles.revisionLinks}>
                              {current ? (
                                <span aria-current="page">Текущая</span>
                              ) : (
                                <a href={buildPushQualityRowRoute({
                                  version: 'v2',
                                  runId,
                                  rowId,
                                  rowEvaluationId: revision.rowEvaluationId,
                                })}>
                                  Открыть в V2
                                </a>
                              )}
                            </div>
                          </li>
                        );
                      })}
                    </ol>
                  </section>

                  <details
                    id="push-quality-row-v2-diagnostics"
                    className={`${styles.diagnostics} ${styles.sectionAnchor}`}
                  >
                    <summary>
                      <span>
                        <strong>Диагностика</strong>
                        <small>Трасса выполнения, lineage и сырые показатели</small>
                      </span>
                    </summary>
                    <dl className={styles.diagnosticsGrid}>
                      <div className={styles.summaryItem}>
                        <dt>LLM-попыток</dt><dd>{detail.semanticStages.length}</dd>
                      </div>
                      <div className={styles.summaryItem}>
                        <dt>Входные токены</dt><dd>{totalInputTokens.toLocaleString('ru-RU')}</dd>
                      </div>
                      <div className={styles.summaryItem}>
                        <dt>Выходные токены</dt><dd>{totalOutputTokens.toLocaleString('ru-RU')}</dd>
                      </div>
                      <div className={styles.summaryItem}>
                        <dt>Суммарная задержка</dt><dd>{formatV2Metric(totalLatencyMillis / 1000)} сек</dd>
                      </div>
                      <div className={styles.summaryItem}>
                        <dt>Модель</dt><dd>{shortV2Fingerprint(detail.lineage.modelFingerprint)}</dd>
                      </div>
                      <div className={styles.summaryItem}>
                        <dt>Профиль</dt><dd>{detail.lineage.profileVersion ?? '—'}</dd>
                      </div>
                    </dl>
                    <details className={styles.rawDetails}>
                      <summary>Dimensions и corpus</summary>
                      <pre className={styles.rawPre} tabIndex={0}>
                        {jsonV2({ dimensions: detail.dimensions, corpus: detail.corpus })}
                      </pre>
                    </details>
                    <details className={styles.rawDetails}>
                      <summary>Lineage</summary>
                      <pre className={styles.rawPre} tabIndex={0}>
                        {jsonV2(detail.lineage)}
                      </pre>
                    </details>
                    <details className={styles.rawDetails}>
                      <summary>Сырые display metrics</summary>
                      <pre className={styles.rawPre} tabIndex={0}>
                        {jsonV2(detail.displayMetrics)}
                      </pre>
                    </details>
                  </details>
                </main>
              </div>
            </>
          )}
        </div>
      </div>
    </PushQualitySectionShell>
  );
};
