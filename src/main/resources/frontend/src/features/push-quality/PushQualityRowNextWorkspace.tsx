import {
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import { useQuery } from '@tanstack/react-query';
import React, {
  useEffect,
  useMemo,
  useState,
} from 'react';
import { Button } from '../../components/elements';
import { useRouter } from '../../hooks/useRouter';
import {
  getPushEvaluationStatus,
  getPushRowDetail,
} from './api';
import { pushMachineValueLabel } from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import {
  buildPushQualityRowNextRoute,
} from './pushQualityRowNextRoute';
import {
  countV2EvaluatorCategories,
  formatV2Date,
  matchV2EvaluatorStages,
  parseV2EvaluatorResultsWithDiagnostics,
  sortV2EvaluatorResults,
  V2_EVALUATOR_CATEGORY_LABELS,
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
import styles from './PushQualityRowNextPage.module.css';

type Props = {
  runId: string;
  rowId: string;
  rowEvaluationId?: string;
};

type MatrixFilter = 'all' | 'attention' | V2EvaluatorCategory;
type SectionId = 'source' | 'matrix' | 'evidence' | 'technical';

const NEXT_SURFACE_CONTRACT = `
THESIS: Evidence Matrix connects one push message, 51 evaluator results, and the final verdict; it refuses the classic long undifferentiated result stream.
OWN-WORLD: Existing Fluent legacy shell, white and quiet-gray surfaces, graphite text, 8px density, hairline data rows, semantic red/amber/green only for status.
STORY: A tester reads the source, scans grouped evidence, filters exceptions, selects a check, and verifies the exact basis without losing the verdict.
FIRST VIEWPORT: Sticky source pane left, grouped evidence matrix center, sticky verdict/filter/evidence rail right; the matrix is the dominant working surface.
FORM: Evidence Matrix, ranked sixth and assigned by seed 9f76820e; signature interaction is synchronized row selection and evidence inspection.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

const FILTERS: Array<{ id: MatrixFilter; label: string }> = [
  { id: 'attention', label: 'Требуют внимания' },
  { id: 'scored', label: 'Числовая оценка' },
  { id: 'violation', label: 'Нарушения' },
  { id: 'review', label: 'Ручная проверка' },
  { id: 'abstain', label: 'Без решения' },
  { id: 'compliant', label: 'Соответствуют' },
  { id: 'all', label: 'Все проверки' },
];

const SECTIONS: Array<{ id: SectionId; label: string; panelId: string }> = [
  { id: 'source', label: 'Сообщение', panelId: 'push-row-next-source' },
  { id: 'matrix', label: 'Матрица', panelId: 'push-row-next-matrix' },
  { id: 'evidence', label: 'Доказательство', panelId: 'push-row-next-evidence' },
  { id: 'technical', label: 'Технические данные', panelId: 'push-row-next-technical' },
];

const errorText = (error: unknown): string => (
  error instanceof Error && error.message
    ? error.message
    : 'Не удалось загрузить данные строки аудита.'
);

const matchesFilter = (
  result: V2EvaluatorResult,
  filter: MatrixFilter,
): boolean => {
  if (filter === 'all') return true;
  if (filter === 'attention') return matrixNeedsAttention(result);
  return v2EvaluatorCategory(result) === filter;
};

const matrixNeedsAttention = (result: V2EvaluatorResult): boolean => (
  v2EvaluatorNeedsAttention(result)
  || result.resultSchemaVersion === 'push-evaluator-result-envelope-v2'
    && result.status === 'COMPLETED'
    && result.effectiveFormulaWeight !== null
    && result.weightedFormulaContribution !== null
    && result.weightedFormulaContribution + Number.EPSILON
      < result.effectiveFormulaWeight
);

const percentText = (value: number | null): string => (
  value === null
    ? '—'
    : `${(value * 100).toLocaleString('ru-RU', { maximumFractionDigits: 2 })}%`
);

const platformLabel = (value: string): string => ({
  ANDROID: 'Android',
  IOS: 'iOS',
}[value.toUpperCase()] ?? pushMachineValueLabel(value));

const filterCount = (
  filter: MatrixFilter,
  counts: ReturnType<typeof countV2EvaluatorCategories>,
): number => {
  if (filter === 'all') return counts.total;
  if (filter === 'attention') return counts.attention;
  return counts[filter];
};

const groupByFamily = (
  results: V2EvaluatorResult[],
): Array<{ family: string; results: V2EvaluatorResult[] }> => {
  const groups = new Map<string, V2EvaluatorResult[]>();
  results.forEach((result) => {
    const family = result.familyCode || 'OTHER';
    groups.set(family, [...(groups.get(family) ?? []), result]);
  });
  return [...groups.entries()]
    .sort(([left], [right]) => left.localeCompare(right, 'en'))
    .map(([family, familyResults]) => ({ family, results: familyResults }));
};

export const PushQualityRowNextWorkspace: React.FC<Props> = ({
  runId,
  rowId,
  rowEvaluationId,
}) => {
  const { navigate } = useRouter();
  const [filter, setFilter] = useState<MatrixFilter>('attention');
  const [selectedKey, setSelectedKey] = useState<string | null>(null);
  const [selectedSection, setSelectedSection] = useState<SectionId>('matrix');

  useEffect(() => {
    const existing = [...document.body.childNodes].find(
      node => node.nodeType === Node.COMMENT_NODE
        && node.nodeValue?.includes('seed 9f76820e'),
    );
    if (existing) return undefined;
    const contract = document.createComment(`\n${NEXT_SURFACE_CONTRACT}\n`);
    document.body.insertBefore(contract, document.body.firstChild);
    return () => contract.remove();
  }, []);

  const detailQuery = useQuery({
    queryKey: pushQualityKeys.row(runId, rowId, rowEvaluationId),
    queryFn: () => getPushRowDetail(runId, rowId, rowEvaluationId),
    retry: false,
    refetchInterval: (query) => {
      if (query.state.status !== 'success') return false;
      const status = query.state.data?.evaluationStatus;
      return status && ['COMPLETED', 'FAILED', 'CANCELLED'].includes(status)
        ? false
        : 2000;
    },
    ...pushIdentityQuery,
  });
  const detail = detailQuery.data;
  const runStatusQuery = useQuery({
    queryKey: pushQualityKeys.run(detail?.runId),
    queryFn: () => getPushEvaluationStatus(detail?.runId ?? ''),
    enabled: Boolean(detail),
    retry: false,
    ...pushIdentityQuery,
  });

  const parsed = useMemo(
    () => parseV2EvaluatorResultsWithDiagnostics(detail?.displayMetrics),
    [detail?.displayMetrics],
  );
  const results = useMemo(
    () => sortV2EvaluatorResults(parsed.results),
    [parsed.results],
  );
  const counts = useMemo(() => ({
    ...countV2EvaluatorCategories(results),
    attention: results.filter(matrixNeedsAttention).length,
  }), [results]);
  const visibleResults = useMemo(
    () => results.filter((result) => matchesFilter(result, filter)),
    [filter, results],
  );
  const groups = useMemo(
    () => groupByFamily(visibleResults),
    [visibleResults],
  );

  useEffect(() => {
    if (selectedKey && results.some(result => v2EvaluatorKey(result) === selectedKey)) {
      return;
    }
    const initial = results.find(matrixNeedsAttention) ?? results[0];
    setSelectedKey(initial ? v2EvaluatorKey(initial) : null);
  }, [results, selectedKey]);

  const selectedResult = results.find(
    result => v2EvaluatorKey(result) === selectedKey,
  ) ?? null;
  const selectedStages = selectedResult && detail
    ? matchV2EvaluatorStages(selectedResult, detail.semanticStages)
    : [];
  const verdict = detail ? v2VerdictPresentation(detail) : null;

  const selectSection = (id: string) => {
    const next = SECTIONS.find(section => section.id === id);
    if (!next) return;
    setSelectedSection(next.id);
    window.history.replaceState(null, '', `#${next.panelId}`);
    const prefersReducedMotion = typeof window.matchMedia === 'function'
      && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    document.getElementById(next.panelId)?.scrollIntoView({
      behavior: prefersReducedMotion
        ? 'auto'
        : 'smooth',
      block: 'start',
    });
  };

  const selectEvidence = (key: string) => {
    setSelectedKey(key);
    selectSection('evidence');
  };

  const classicHref = `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}`
    + `/rows/${encodeURIComponent(rowId)}`
    + (rowEvaluationId
      ? `/evaluations/${encodeURIComponent(rowEvaluationId)}`
      : '');
  const runHref = `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}`
    + (runStatusQuery.data?.projectId
      ? `?projectId=${encodeURIComponent(runStatusQuery.data.projectId)}`
      : '')
    + '#push-quality-section-score';

  return (
    <PushQualitySectionShell
      activeSection="audits"
      layout="detail-first"
      title={detail
        ? `Строка #${detail.rowNumber} · ${detail.maskedUserId}`
        : 'Матрица доказательств'}
      projectId={runStatusQuery.data?.projectId ?? ''}
      breadcrumbFileName={runStatusQuery.data?.sourceFilename ?? null}
      breadcrumbFileHref={
        `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}?view=overview`
        + (runStatusQuery.data?.projectId
          ? `&projectId=${encodeURIComponent(runStatusQuery.data.projectId)}`
          : '')
      }
      onProjectChange={(projectId) => navigate(
        `/ai-agent-testing/push-quality/audits${projectId
          ? `?projectId=${encodeURIComponent(projectId)}`
          : ''}`,
      )}
      actions={(
        <div className={styles.shellActions}>
          <a className={styles.headerLink} href={classicHref}>Текущая версия</a>
          <a className={styles.headerLink} href={runHref}>К оценке файла</a>
        </div>
      )}
      contextNavigation={{
        kind: 'anchors',
        ariaLabel: 'Разделы матрицы доказательств',
        selectedValue: selectedSection,
        items: SECTIONS,
        onSelect: selectSection,
      }}
    >
      <div className={styles.page} data-push-quality-row-next-page>
        <div className={styles.body}>
          {detailQuery.isLoading && !detailQuery.isError && (
            <div className={styles.loading}>
              <Spinner size="large" label="Загружаем матрицу доказательств" />
            </div>
          )}
          {detailQuery.isError && (
            <MessageBar intent="error">
              <MessageBarBody>
                <div className={styles.errorState}>
                  <span>{errorText(detailQuery.error)}</span>
                  <Button appearance="secondary" onClick={() => void detailQuery.refetch()}>
                    Повторить загрузку
                  </Button>
                </div>
              </MessageBarBody>
            </MessageBar>
          )}

          {detail && verdict && (
            <>
              <div className={styles.matrixLayout} id="push-row-next-matrix">
                <aside
                  className={styles.sourcePane}
                  id="push-row-next-source"
                  aria-labelledby="push-row-next-source-title"
                >
                  <div className={styles.paneHeading}>
                    <h2 id="push-row-next-source-title">Сообщение</h2>
                    <span>Строка {detail.rowNumber}</span>
                  </div>
                  {detail.content ? (
                    <div className={styles.messageContent}>
                      <strong>{detail.content.title || 'Без заголовка'}</strong>
                      <p>{detail.content.description || 'Без описания'}</p>
                    </div>
                  ) : (
                    <p className={styles.emptyCopy}>Содержимое недоступно.</p>
                  )}
                  <dl className={styles.sourceFacts}>
                    <div><dt>Пользователь</dt><dd>{detail.maskedUserId}</dd></div>
                    <div><dt>Платформа</dt><dd>{platformLabel(detail.platform)}</dd></div>
                    <div><dt>Версия строки</dt><dd>{detail.rowVersion}</dd></div>
                    <div><dt>Проверено</dt><dd>{formatV2Date(detail.lineage.evaluatedAt)}</dd></div>
                  </dl>
                  <div className={styles.sourceSummary}>
                    <span>Покрытие</span>
                    <strong>{counts.total}</strong>
                    <small>результатов evaluators</small>
                  </div>
                </aside>

                <section className={styles.matrixPane} aria-labelledby="push-row-next-matrix-title">
                  <header className={styles.matrixHeading}>
                    <div>
                      <h2 id="push-row-next-matrix-title">Матрица доказательств</h2>
                      <p>Проверки сгруппированы по семействам. Выберите строку, чтобы увидеть основание решения.</p>
                    </div>
                    <strong>{visibleResults.length} из {counts.total}</strong>
                  </header>

                  {groups.length > 0 ? (
                    <div className={styles.tableScroller}>
                      <table className={styles.matrixTable}>
                        <thead>
                          <tr>
                            <th scope="col">Проверка</th>
                            <th scope="col">Статус</th>
                            <th scope="col">Балл</th>
                          </tr>
                        </thead>
                        {groups.map(group => (
                          <tbody key={group.family}>
                            <tr className={styles.familyRow}>
                              <th colSpan={3} scope="rowgroup">
                                <span>{pushMachineValueLabel(group.family)}</span>
                                <strong>{group.results.length}</strong>
                              </th>
                            </tr>
                            {group.results.map(result => {
                              const key = v2EvaluatorKey(result);
                              const selected = key === selectedKey;
                              return (
                                <tr
                                  key={key}
                                  className={styles.resultRow}
                                  data-category={v2EvaluatorCategory(result)}
                                  data-attention={matrixNeedsAttention(result) || undefined}
                                  data-selected={selected || undefined}
                                >
                                  <td>
                                    <button
                                      type="button"
                                      className={styles.resultTrigger}
                                      aria-pressed={selected}
                                      onClick={() => selectEvidence(key)}
                                    >
                                      <strong>{result.evaluatorCode}</strong>
                                      <span>{result.familyCode} · v{result.evaluatorVersion}</span>
                                    </button>
                                  </td>
                                  <td>
                                    <span className={styles.statusCell}>
                                      <i aria-hidden="true" />
                                      {v2EvaluatorStatusLabel(result)}
                                    </span>
                                  </td>
                                  <td className={styles.scoreCell}>{v2EvaluatorScore(result)}</td>
                                </tr>
                              );
                            })}
                          </tbody>
                        ))}
                      </table>
                    </div>
                  ) : (
                    <div className={styles.matrixEmpty}>
                      <strong>В этой группе нет результатов</strong>
                      <p>Выберите другой фильтр, чтобы продолжить проверку.</p>
                      <Button appearance="secondary" onClick={() => setFilter('all')}>
                        Показать все проверки
                      </Button>
                    </div>
                  )}
                </section>

                <aside className={styles.decisionRail} aria-label="Итог и фильтры">
                  <section className={styles.verdictPanel} data-tone={verdict.tone}>
                    <div className={styles.verdictScore}>
                      <span>Балл качества</span>
                      <strong>{detail.qualityScore ?? '—'}<small>/100</small></strong>
                    </div>
                    <h2>{verdict.title}</h2>
                    <p>{verdict.summary}</p>
                    <strong className={styles.nextStep}>{verdict.nextStep}</strong>
                  </section>

                  <section className={styles.filterPanel} aria-labelledby="push-row-next-filters-title">
                    <div className={styles.paneHeading}>
                      <h2 id="push-row-next-filters-title">Фильтры</h2>
                      <span>{counts.attention} требуют внимания</span>
                    </div>
                    <div className={styles.filterList}>
                      {FILTERS.map(item => (
                        <Button
                          key={item.id}
                          size="small"
                          appearance={filter === item.id ? 'secondary' : 'subtle'}
                          aria-pressed={filter === item.id}
                          onClick={() => setFilter(item.id)}
                        >
                          <span>{item.label}</span>
                          <strong>{filterCount(item.id, counts)}</strong>
                        </Button>
                      ))}
                    </div>
                  </section>

                  <section
                    className={styles.evidencePanel}
                    id="push-row-next-evidence"
                    aria-labelledby="push-row-next-evidence-title"
                  >
                    <div className={styles.paneHeading}>
                      <h2 id="push-row-next-evidence-title">Доказательство</h2>
                      <span>{selectedResult ? V2_EVALUATOR_CATEGORY_LABELS[v2EvaluatorCategory(selectedResult)] : 'Не выбрано'}</span>
                    </div>
                    {selectedResult ? (
                      <div className={styles.evidenceContent}>
                        <div className={styles.evidenceTitle}>
                          <strong>{selectedResult.evaluatorCode}</strong>
                          <span>{v2EvaluatorOutcomeLabel(selectedResult)}</span>
                        </div>
                        <p>{v2EvaluatorSummary(selectedResult)}</p>
                        {selectedResult.evidence.length > 0 && (
                          <div className={styles.quotes}>
                            {selectedResult.evidence.map((evidence, index) => (
                              <blockquote key={`${evidence.field}-${evidence.occurrence}-${index}`}>
                                <span>{pushMachineValueLabel(evidence.field)}</span>
                                <p>{evidence.quote}</p>
                              </blockquote>
                            ))}
                          </div>
                        )}
                        <dl className={styles.evidenceFacts}>
                          <div><dt>Статус</dt><dd>{v2EvaluatorStatusLabel(selectedResult)}</dd></div>
                          <div><dt>Балл</dt><dd>{v2EvaluatorScore(selectedResult)}</dd></div>
                          {selectedResult.resultSchemaVersion === 'push-evaluator-result-envelope-v2' && (
                            <>
                              <div><dt>Вес в формуле</dt><dd>{percentText(selectedResult.effectiveFormulaWeight)}</dd></div>
                              <div><dt>Вклад в итог</dt><dd>{percentText(selectedResult.weightedFormulaContribution)}</dd></div>
                            </>
                          )}
                          <div><dt>Запусков LLM</dt><dd>{selectedStages.length}</dd></div>
                        </dl>
                      </div>
                    ) : (
                      <p className={styles.emptyCopy}>Выберите проверку в матрице.</p>
                    )}
                  </section>
                </aside>
              </div>

              <section className={styles.technicalPanel} id="push-row-next-technical">
                <details>
                  <summary>Технические данные и происхождение</summary>
                  <dl>
                    <div><dt>Evaluation ID</dt><dd><code>{detail.rowEvaluationId}</code></dd></div>
                    <div><dt>Профиль</dt><dd>{detail.lineage.profileVersion ?? '—'}</dd></div>
                    <div><dt>Модель</dt><dd>{detail.lineage.modelFingerprint ?? '—'}</dd></div>
                    <div><dt>Отклонено результатов</dt><dd>{parsed.rejectedCount}</dd></div>
                  </dl>
                  {detail.revisionHistory.length > 1 && (
                    <div className={styles.revisions}>
                      <h3>Версии строки</h3>
                      {detail.revisionHistory.map(revision => (
                        <a
                          key={revision.rowEvaluationId}
                          aria-current={revision.rowEvaluationId === detail.rowEvaluationId ? 'page' : undefined}
                          href={buildPushQualityRowNextRoute({
                            runId,
                            rowId,
                            rowEvaluationId: revision.rowEvaluationId,
                          })}
                        >
                          Версия {revision.revisionNumber}
                        </a>
                      ))}
                    </div>
                  )}
                </details>
              </section>
            </>
          )}
        </div>
      </div>
    </PushQualitySectionShell>
  );
};
