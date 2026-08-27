import { useInfiniteQuery } from '@tanstack/react-query';
import { ExternalLink, RefreshCw } from 'lucide-react';
import React, {
  useEffect, useMemo, useRef, useState,
} from 'react';
import { useRouter } from '../../hooks/useRouter';
import type {
  PushEvaluatorQualityMatrixMetricV1,
  PushEvaluatorQualityRunScopeV1,
} from './pushEvaluatorQualityApiContract.generated';
import type { PushEvaluatorQualityClient } from './pushEvaluatorQualityClient';
import {
  PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID,
  type PushEvaluatorQualityFixtureScenario,
} from './pushEvaluatorQualityContractFixtures';
import { PushEvaluatorQualityFixtureBanner } from './PushEvaluatorQualityFixtureBanner';
import { PushEvaluatorQualityMigrationNotice } from './PushEvaluatorQualityMigrationNotice';
import {
  formatPushEvaluatorQualityDateTime,
  pushEvaluatorQualityHumanVerdictLabel,
  pushEvaluatorQualityRecommendationLabel,
  pushEvaluatorQualityRecommendationTone,
} from './pushEvaluatorQualityPresentation';
import { pushEvaluatorQualityKeys } from './pushEvaluatorQualityQueryKeys';
import type { PushEvaluatorQualityRuntime } from './pushEvaluatorQualityRuntime';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { PushQualityEvidenceRail } from './PushQualityEvidenceRail';
import {
  PushSemanticButton,
  PushButton,
  PushField,
  PushInput,
  PushPageState,
  PushSelect,
  PushStatusBadge,
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushEvaluatorQualityMatrixWorkspace.module.css';

export interface PushEvaluatorQualityMatrixWorkspaceProps {
  runtime: PushEvaluatorQualityRuntime;
  client: PushEvaluatorQualityClient;
}

const metricFromSearch = (search: string): PushEvaluatorQualityMatrixMetricV1 => {
  const value = new URLSearchParams(search).get('metric');
  return ['OPERATIONAL_DELTA', 'COVERAGE', 'ERROR_RATE'].includes(value ?? '')
    ? value as PushEvaluatorQualityMatrixMetricV1
    : 'OPERATIONAL_SCORE';
};

const runScopeFromSearch = (search: string): PushEvaluatorQualityRunScopeV1 => {
  const value = new URLSearchParams(search).get('runScope');
  return value === 'all' || value === 'corrections' ? value : 'batch';
};

const percent = (value: number | null | undefined): string => value == null
  ? '—'
  : new Intl.NumberFormat('ru-RU', {
    style: 'percent',
    maximumFractionDigits: 1,
  }).format(value > 1 ? value / 100 : value);

const cellValue = (
  state: string,
  value: number | null | undefined,
  delta: number | null | undefined,
  metric: PushEvaluatorQualityMatrixMetricV1,
): string => {
  if (state === 'INCOMPARABLE') return 'н/с';
  if (state === 'MISSING') return 'нет';
  if (state === 'ERROR') return 'ошибка';
  if (metric === 'OPERATIONAL_DELTA') {
    if (delta == null) return '—';
    return `${delta > 0 ? '+' : ''}${new Intl.NumberFormat('ru-RU', {
      maximumFractionDigits: 1,
    }).format(delta)}`;
  }
  return metric === 'OPERATIONAL_SCORE' ? percent(value) : percent(value);
};

const errorText = (error: unknown): string => error instanceof Error
  ? error.message
  : 'Не удалось загрузить evaluator × audit-run Matrix.';

const MOBILE_PREVIEW_QUERY = '(max-width: 767px)';

const mobilePreviewViewport = (): boolean => (
  typeof window !== 'undefined'
  && typeof window.matchMedia === 'function'
  && window.matchMedia(MOBILE_PREVIEW_QUERY).matches
);

export const PushEvaluatorQualityMatrixWorkspace: React.FC<
PushEvaluatorQualityMatrixWorkspaceProps
> = ({ client, runtime }) => {
  const { pathname, replace, search } = useRouter();
  const parameters = useMemo(() => new URLSearchParams(search), [search]);
  const requestedProjectId = parameters.get('projectId') ?? '';
  const projectId = requestedProjectId
    || (runtime.fixtureMode ? PUSH_EVALUATOR_QUALITY_FIXTURE_PROJECT_ID : '');
  const metric = metricFromSearch(search);
  const runScope = runScopeFromSearch(search);
  const windowDays = Number(parameters.get('windowDays') ?? 30);
  const queryText = parameters.get('q') ?? '';
  const changesOnly = parameters.get('changesOnly') === 'true';
  const selectedEvaluatorCode = parameters.get('evaluator') ?? '';
  const selectedOperationalRunId = parameters.get('operationalRunId') ?? '';
  const scenario = runtime.fixtureMode ? runtime.fixtureScenario : null;
  const [focusCell, setFocusCell] = useState({ row: 0, column: 0 });
  const [mobilePreview, setMobilePreview] = useState(mobilePreviewViewport);
  const cellRefs = useRef(new Map<string, HTMLButtonElement>());
  const previewReturnFocusRef = useRef<HTMLButtonElement | null>(null);

  const matrix = useInfiniteQuery({
    queryKey: pushEvaluatorQualityKeys.matrix({
      projectId,
      windowDays,
      runScope,
      metric,
      query: queryText,
      changesOnly,
      limit: 100,
    }, scenario),
    queryFn: ({ pageParam, signal }) => client.getMatrix({
      projectId,
      windowDays,
      runScope,
      metric,
      query: queryText,
      changesOnly,
      cursor: pageParam?.cursor,
      limit: 100,
      snapshotToken: pageParam?.snapshotToken,
    }, { signal }),
    initialPageParam: null as { cursor: string; snapshotToken: string } | null,
    getNextPageParam: lastPage => lastPage.hasMore && lastPage.nextCursor
      ? {
        cursor: lastPage.nextCursor,
        snapshotToken: lastPage.snapshotToken,
      }
      : undefined,
    enabled: Boolean(projectId),
    retry: false,
  });
  const matrixPages = matrix.data?.pages ?? [];
  const firstMatrixPage = matrixPages[0];
  const lastMatrixPage = matrixPages[matrixPages.length - 1];
  const matrixData = firstMatrixPage ? {
    ...firstMatrixPage,
    rows: matrixPages.flatMap(page => page.rows),
    nextCursor: lastMatrixPage?.nextCursor ?? null,
    hasMore: lastMatrixPage?.hasMore ?? false,
  } : undefined;

  const replaceParameters = (updates: Record<string, string | null>) => {
    const next = new URLSearchParams(search);
    Object.entries(updates).forEach(([name, value]) => {
      if (value) next.set(name, value);
      else next.delete(name);
    });
    replace(`${pathname}?${next}`);
  };

  const closePreview = () => {
    replaceParameters({ evaluator: null, operationalRunId: null });
    window.requestAnimationFrame(() => previewReturnFocusRef.current?.focus());
  };

  const selectedRow = matrixData?.rows.find(row => (
    row.evaluatorCode === selectedEvaluatorCode
  ));
  const selectedCell = selectedRow?.cells.find(cell => (
    cell.operationalRunId === selectedOperationalRunId
  ));
  const selectedColumn = matrixData?.columns.find(column => (
    column.operationalRunId === selectedOperationalRunId
  ));

  useEffect(() => {
    if (typeof window.matchMedia !== 'function') return undefined;
    const media = window.matchMedia(MOBILE_PREVIEW_QUERY);
    const update = () => setMobilePreview(media.matches);
    update();
    media.addEventListener('change', update);
    return () => media.removeEventListener('change', update);
  }, []);

  useEffect(() => {
    if (!matrixData || !selectedEvaluatorCode || !selectedOperationalRunId) return;
    const row = matrixData.rows.findIndex(item => item.evaluatorCode === selectedEvaluatorCode);
    const column = matrixData.columns.findIndex(
      item => item.operationalRunId === selectedOperationalRunId,
    );
    if (row >= 0 && column >= 0) {
      setFocusCell(current => current.row === row && current.column === column
        ? current
        : { row, column });
    }
  }, [
    matrixData?.snapshotToken,
    matrixData?.rows.length,
    selectedEvaluatorCode,
    selectedOperationalRunId,
  ]);

  const moveMatrixFocus = (
    event: React.KeyboardEvent<HTMLButtonElement>,
    row: number,
    column: number,
  ) => {
    if (!matrixData) return;
    let nextRow = row;
    let nextColumn = column;
    if (event.key === 'ArrowDown') nextRow += 1;
    else if (event.key === 'ArrowUp') nextRow -= 1;
    else if (event.key === 'ArrowRight') nextColumn += 1;
    else if (event.key === 'ArrowLeft') nextColumn -= 1;
    else if (event.key === 'Home') nextColumn = 0;
    else if (event.key === 'End') nextColumn = matrixData.columns.length - 1;
    else return;
    event.preventDefault();
    nextRow = Math.max(0, Math.min(nextRow, matrixData.rows.length - 1));
    nextColumn = Math.max(0, Math.min(nextColumn, matrixData.columns.length - 1));
    setFocusCell({ row: nextRow, column: nextColumn });
    const targetRow = matrixData.rows[nextRow];
    const targetColumn = matrixData.columns[nextColumn];
    if (!targetRow || !targetColumn) return;
    cellRefs.current
      .get(`${targetRow.evaluatorCode}:${targetColumn.operationalRunId}`)
      ?.focus();
  };

  const qualityContextParameters = () => {
    const query = new URLSearchParams({ projectId });
    ['windowDays', 'runScope', 'metric', 'q', 'changesOnly'].forEach(name => {
      const value = parameters.get(name);
      if (value) query.set(name, value);
    });
    if (runtime.fixtureMode) query.set('fixtureScenario', runtime.fixtureScenario);
    return query;
  };

  const evaluatorHref = selectedRow ? (() => {
    const query = qualityContextParameters();
    query.set('tab', 'quality');
    query.set('operationalRunId', selectedOperationalRunId);
    query.set('windowDays', String(windowDays));
    return `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(selectedRow.evaluatorCode)}?${query}`;
  })() : '';
  const comparisonHref = selectedRow?.latestComparisonId ? (() => {
    const query = qualityContextParameters();
    query.set('operationalRunId', selectedOperationalRunId);
    return `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(selectedRow.evaluatorCode)}`
      + `/quality-comparisons/${encodeURIComponent(selectedRow.latestComparisonId)}?${query}`;
  })() : '';

  return (
    <PushQualitySectionShell
      activeSection="matrix"
      layout="detail-first"
      title="Проверки"
      projectId={projectId}
      onProjectChange={nextProjectId => replaceParameters({ projectId: nextProjectId })}
    >
      <div className={styles.page} data-push-evaluator-quality-matrix>
        {runtime.fixtureMode && (
          <PushEvaluatorQualityFixtureBanner
            scenario={runtime.fixtureScenario}
            onScenarioChange={(nextScenario: PushEvaluatorQualityFixtureScenario) => (
              replaceParameters({ fixtureScenario: nextScenario })
            )}
          />
        )}
        <PushEvaluatorQualityMigrationNotice />
        <section className={styles.toolbar} aria-label="Параметры Matrix">
          <div className={styles.filters}>
            <PushField label="Период">
              <PushSelect
                size="small"
                value={String(windowDays)}
                onChange={(_, data) => replaceParameters({ windowDays: data.value })}
              >
                <option value="7">7 дней</option>
                <option value="30">30 дней</option>
                <option value="90">90 дней</option>
              </PushSelect>
            </PushField>
            <PushField label="Показатель">
              <PushSelect
                size="small"
                value={metric}
                onChange={(_, data) => replaceParameters({ metric: data.value })}
              >
                <option value="OPERATIONAL_SCORE">Operational score</option>
                <option value="OPERATIONAL_DELTA">Operational delta</option>
                <option value="COVERAGE">Coverage</option>
                <option value="ERROR_RATE">Error rate</option>
              </PushSelect>
            </PushField>
            <PushField label="Поиск">
              <PushInput
                size="small"
                value={queryText}
                placeholder="Название или код"
                onChange={(_, data) => replaceParameters({ q: data.value || null })}
              />
            </PushField>
            <label className={styles.checkbox}>
              <input
                type="checkbox"
                checked={changesOnly}
                onChange={event => replaceParameters({
                  changesOnly: event.currentTarget.checked ? 'true' : null,
                })}
              />
              Только изменения
            </label>
          </div>
          <PushButton
            appearance="secondary"
            className={styles.refreshAction}
            data-button-height="auto"
            icon={<RefreshCw />}
            aria-label="Обновить Matrix"
            title="Обновить Matrix"
            disabled={matrix.isFetching}
            onClick={() => void matrix.refetch()}
          />
        </section>

        {matrix.isPending && (
          <PushPageState
            kind="loading"
            title="Строим Matrix"
            description="Фиксируем cohort и audit-run columns одним snapshot."
          />
        )}
        {matrix.isError && (
          <PushPageState
            kind="error"
            title="Matrix недоступна"
            description={errorText(matrix.error)}
            actionLabel="Повторить"
            onAction={() => void matrix.refetch()}
          />
        )}
        {matrixData && matrixData.rows.length === 0 && (
          <PushPageState
            kind="empty"
            title="Нет проверок в cohort"
            description="Снимите фильтры или выберите другой тестовый сценарий."
          />
        )}
        {matrixData && matrixData.rows.length > 0 && (
          <div className={styles.matrixLayout} data-preview-open={Boolean(selectedCell)}>
            <main className={styles.matrixPane}>
              <div className={styles.snapshotLine}>
                <span>{matrixData.totalRows} проверок · {matrixData.columns.length} запусков</span>
                <span>snapshot {matrixData.snapshotToken} · {formatPushEvaluatorQualityDateTime(matrixData.asOf)}</span>
              </div>
              <div className={styles.tableScroll}>
                <table>
                  <thead>
                    <tr>
                      <th className={styles.evaluatorColumn}>Проверка</th>
                      {matrixData.columns.map(column => (
                        <th key={column.operationalRunId}>
                          <span>{column.label}</span>
                          <time dateTime={column.startedAt}>
                            {formatPushEvaluatorQualityDateTime(column.startedAt)}
                          </time>
                        </th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {matrixData.rows.map((row, rowIndex) => (
                      <tr key={row.evaluatorCode}>
                        <th scope="row" className={styles.evaluatorColumn}>
                          <div className={styles.evaluatorIdentity}>
                            <span>{row.evaluatorName}</span>
                            <code>{row.evaluatorCode}</code>
                            {row.latestRecommendation && (
                              <PushQualityNavigationLink
                                href={(() => {
                                  const query = qualityContextParameters();
                                  return `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(row.evaluatorCode)}`
                                    + `/quality-comparisons/${encodeURIComponent(row.latestComparisonId ?? '')}?${query}`;
                                })()}
                                className={styles.rowRecommendation}
                              >
                                <PushStatusBadge tone={pushEvaluatorQualityRecommendationTone(row.latestRecommendation)}>
                                  {pushEvaluatorQualityRecommendationLabel(row.latestRecommendation)}
                                </PushStatusBadge>
                              </PushQualityNavigationLink>
                            )}
                          </div>
                        </th>
                        {row.cells.map((cell, columnIndex) => {
                          const selected = row.evaluatorCode === selectedEvaluatorCode
                            && cell.operationalRunId === selectedOperationalRunId;
                          const primary = cellValue(cell.state, cell.value, cell.delta, metric);
                          return (
                            <td key={cell.operationalRunId}>
                              <PushSemanticButton
                                ref={element => {
                                  const key = `${row.evaluatorCode}:${cell.operationalRunId}`;
                                  if (element) cellRefs.current.set(key, element);
                                  else cellRefs.current.delete(key);
                                }}
                                type="button"
                                className={styles.cellButton}
                                data-selected={selected}
                                data-state={cell.state}
                                aria-pressed={selected}
                                tabIndex={focusCell.row === rowIndex
                                  && focusCell.column === columnIndex ? 0 : -1}
                                aria-label={`${row.evaluatorName}: ${primary}${cell.blocker ? ', техническая блокировка' : ''}`}
                                onFocus={() => setFocusCell({
                                  row: rowIndex,
                                  column: columnIndex,
                                })}
                                onKeyDown={event => moveMatrixFocus(
                                  event,
                                  rowIndex,
                                  columnIndex,
                                )}
                                onClick={(event) => {
                                  previewReturnFocusRef.current = event.currentTarget;
                                  replaceParameters({
                                    evaluator: row.evaluatorCode,
                                    operationalRunId: cell.operationalRunId,
                                  });
                                }}
                              >
                                <strong>{primary}</strong>
                                <span className={styles.cellMarkers}>
                                  {cell.blocker && <span>Блок</span>}
                                  {cell.technicalState !== 'HEALTHY' && <span>{cell.technicalState}</span>}
                                </span>
                              </PushSemanticButton>
                            </td>
                          );
                        })}
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              {(matrixPages.length > 1 || lastMatrixPage?.hasMore) && (
                <div className={styles.paginationActions}>
                  <span role="status">
                    Показано {matrixData.rows.length} из {matrixData.totalRows} проверок.
                  </span>
                  {lastMatrixPage?.hasMore && (
                    <PushButton
                      appearance="secondary"
                      disabled={!matrix.hasNextPage || matrix.isFetchingNextPage}
                      onClick={() => void matrix.fetchNextPage()}
                    >
                      {matrix.isFetchingNextPage ? 'Загружаем…' : 'Показать ещё'}
                    </PushButton>
                  )}
                </div>
              )}
            </main>

            {selectedRow && selectedCell && selectedColumn && (
              <PushQualityEvidenceRail
                headingId="matrix-preview-title"
                focusKey={`${selectedRow.evaluatorCode}:${selectedCell.operationalRunId}`}
                title={selectedRow.evaluatorName}
                subtitle={<code>{selectedRow.evaluatorCode}</code>}
                modal={mobilePreview}
                classNames={{
                  rail: styles.preview,
                  header: styles.previewHeader,
                  scroll: styles.previewScroll,
                  footer: styles.previewActions,
                }}
                closeLabel="Закрыть preview"
                testId="push-evaluator-quality-matrix-preview"
                onClose={closePreview}
                footer={(
                  <>
                    <PushButton
                      as="a"
                      appearance="primary"
                      href={evaluatorHref}
                      icon={<ExternalLink />}
                    >
                      Открыть проверку
                    </PushButton>
                    {comparisonHref && (
                      <PushButton as="a" appearance="secondary" href={comparisonHref}>
                        Последний comparison
                      </PushButton>
                    )}
                  </>
                )}
              >
                <dl>
                  <div><dt>Operational run</dt><dd><code>{selectedColumn.operationalRunId}</code></dd></div>
                  <div><dt>Запуск</dt><dd>{selectedColumn.label}</dd></div>
                  <div><dt>Значение</dt><dd>{cellValue(selectedCell.state, selectedCell.value, selectedCell.delta, metric)}</dd></div>
                  <div><dt>Сопоставимость</dt><dd>{selectedCell.comparable ? 'Да' : 'Нет'}</dd></div>
                  <div><dt>Technical state</dt><dd>{selectedCell.technicalState}</dd></div>
                  <div><dt>Причина</dt><dd>{selectedCell.reasonCode ?? 'Нет блокирующей причины'}</dd></div>
                  {selectedRow.latestHumanVerdict && (
                    <div><dt>Последний вердикт</dt><dd>{pushEvaluatorQualityHumanVerdictLabel(selectedRow.latestHumanVerdict)}</dd></div>
                  )}
                </dl>
              </PushQualityEvidenceRail>
            )}
          </div>
        )}
      </div>
    </PushQualitySectionShell>
  );
};

export default PushEvaluatorQualityMatrixWorkspace;
