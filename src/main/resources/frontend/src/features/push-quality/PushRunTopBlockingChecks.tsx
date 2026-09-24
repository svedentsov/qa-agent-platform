import { useQuery } from '@tanstack/react-query';
import React, { useEffect, useMemo, useState } from 'react';
import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
  PushText,
} from './PushQualityPlatformUi';
import type { ColumnDef } from '../../components/table';
import { Tooltip } from '../../components/Tooltip';
import { PushDataTable } from './PushDataTable';
import { getPushEvaluatorResultsSummary } from './api';
import type {
  PushEvaluatorResultSummary,
  PushEvaluatorResultSummaryItem,
} from './types';
import {
  PUSH_STALE_DATA_MESSAGE,
  pushErrorText,
} from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import {
  currentPushQualityVisibility,
  pushQualityPollInterval,
  subscribeToPushQualityVisibility,
} from './pushQualityPolling';
import {
  pushEvaluatorRerunProgressLabel,
  usePushEvaluatorRerunAction,
} from './usePushEvaluatorRerunAction';
import styles from './PushQualityPage.module.css';

export type PushBlockingAttributionStatus =
  PushEvaluatorResultSummary['blockedRowsCompleteness'];

export type PushRunTopBlockingItem = PushEvaluatorResultSummaryItem;

/**
 * Selects the server-attributed blocking checks without applying the central
 * table filters. The evaluator code tie-break keeps the result deterministic.
 */
export const selectTopBlockingChecks = (
  items: readonly PushRunTopBlockingItem[],
): PushRunTopBlockingItem[] => (
  [...items]
    .filter(item => (
      item.blockedRows != null
      && Number.isFinite(item.blockedRows)
      && item.blockedRows > 0
    ))
    .sort((left, right) => {
      const countDifference = right.blockedRows! - left.blockedRows!;
      if (countDifference !== 0) return countDifference;
      if (left.evaluatorCode === right.evaluatorCode) return 0;
      return left.evaluatorCode < right.evaluatorCode ? -1 : 1;
    })
    .slice(0, 10)
);

export type PushRunTopBlockingChecksProps = {
  runId: string;
  live: boolean;
  active: boolean;
  selectedEvaluatorCode?: string;
  onEvaluatorSelect?: (evaluatorCode: string) => void;
};

const blockingRowsText = (count: number): string => {
  const remainder100 = Math.abs(count) % 100;
  const remainder10 = remainder100 % 10;
  const noun = remainder100 >= 11 && remainder100 <= 14
    ? 'строк'
    : remainder10 === 1
      ? 'строка'
      : remainder10 >= 2 && remainder10 <= 4
        ? 'строки'
        : 'строк';
  return `${count.toLocaleString('ru-RU')} ${noun}`;
};

export const PushRunTopBlockingChecks: React.FC<
  PushRunTopBlockingChecksProps
> = ({
  runId,
  live,
  active,
  selectedEvaluatorCode,
  onEvaluatorSelect,
}) => {
  const { getRerunActionItems } = usePushEvaluatorRerunAction(runId);
  const [visibility, setVisibility] = useState<DocumentVisibilityState>(
    currentPushQualityVisibility,
  );
  useEffect(() => {
    if (!active) return undefined;
    setVisibility(currentPushQualityVisibility());
    return subscribeToPushQualityVisibility(() => {
      setVisibility(currentPushQualityVisibility());
    });
  }, [active]);
  const summaryQuery = useQuery({
    queryKey: pushQualityKeys.evaluatorResultsSummary(runId),
    queryFn: () => getPushEvaluatorResultsSummary(runId),
    enabled: active,
    refetchInterval: state => {
      if (!active || state.state.error) return false;
      return pushQualityPollInterval(live, visibility);
    },
    refetchIntervalInBackground: true,
    ...pushIdentityQuery,
  });

  const summary = summaryQuery.data;
  const topChecks = useMemo(
    () => selectTopBlockingChecks(summary?.items ?? []),
    [summary?.items],
  );
  const selectedIds = useMemo(
    () => selectedEvaluatorCode
      ? new Set([selectedEvaluatorCode])
      : undefined,
    [selectedEvaluatorCode],
  );
  const tableColumns = useMemo<ColumnDef<PushRunTopBlockingItem>[]>(() => [
    {
      key: 'evaluatorName',
      label: 'Проверка',
      width: 'minmax(0, 1fr)',
      stretch: false,
      sortable: false,
      visible: true,
      order: 0,
      render: item => {
        const rerunProgress = item.latestRerun
          ? pushEvaluatorRerunProgressLabel(item.latestRerun)
          : null;
        const rerunDescription = rerunProgress
          ? `Повторная проверка: ${rerunProgress}`
          : undefined;

        return (
          <span className={styles.runRailTableCellContent}>
            <PushButton
              type="button"
              appearance="transparent"
              className={styles.runRailTableAction}
              title={rerunDescription
                ? `${item.evaluatorName}\n${rerunDescription}`
                : item.evaluatorName}
              aria-label={`Показать строки с прямой блокировкой: ${item.evaluatorName}`}
              aria-description={rerunDescription}
              onClick={() => onEvaluatorSelect?.(item.evaluatorCode)}
            >
              <span className={styles.runRailTableActionLabel}>
                {item.evaluatorName}
              </span>
            </PushButton>
            {rerunDescription && (
              <small
                className={styles.visuallyHidden}
                role="status"
                aria-label={rerunDescription}
              >
                {rerunDescription}
              </small>
            )}
          </span>
        );
      },
    },
    {
      key: 'blockedRows',
      label: 'Строк',
      width: '56px',
      sortable: false,
      visible: true,
      order: 1,
      align: 'right',
      stretch: false,
      render: item => (
        <strong
          className={styles.runRailTableCount}
          aria-label={blockingRowsText(item.blockedRows!)}
        >
          {item.blockedRows!.toLocaleString('ru-RU')}
        </strong>
      ),
    },
  ], [onEvaluatorSelect]);
  const attributionStatus = summary?.blockedRowsCompleteness;
  const hasKnownAttribution = Boolean(summary?.items.some(item => (
    item.blockedRows != null && Number.isFinite(item.blockedRows)
  )));
  const completeEmpty = attributionStatus === 'COMPLETE'
    && summary != null
    && summary.items.length === 0;
  const unavailable = attributionStatus == null
    || attributionStatus === 'UNAVAILABLE'
    || (attributionStatus === 'COMPLETE'
      && !completeEmpty
      && !hasKnownAttribution);
  const partial = attributionStatus === 'PARTIAL';
  const showEmpty = attributionStatus === 'COMPLETE'
    && !unavailable
    && topChecks.length === 0;
  const showPartialEmpty = partial && topChecks.length === 0;

  return (
    <section
      className={`${styles.runSummarySection} ${styles.runTopBlockingChecks}`}
      aria-labelledby="push-run-top-blocking-heading"
      data-top-blocking-checks="true"
      aria-busy={summaryQuery.isPending || undefined}
    >
      <div className={styles.runTopBlockingChecksHeading}>
        <PushText
          as="h3"
          weight="semibold"
          id="push-run-top-blocking-heading"
        >
          <Tooltip
            inline
            content={partial ? (
              <>
                Показан предварительный рейтинг по доступным причинам блокировки.
                <br />
                <br />
                Одна строка может учитываться у нескольких проверок, поэтому сумма
                значений может быть выше числа заблокированных строк аудита.
              </>
            ) : (
              'Одна строка может учитываться у нескольких проверок, поэтому сумма значений может быть выше числа заблокированных строк аудита.'
            )}
          >
            <span
              className={styles.runTopBlockingChecksTooltipTrigger}
              tabIndex={0}
            >
              Блокирующие проверки
            </span>
          </Tooltip>
        </PushText>
      </div>

      {summaryQuery.isPending && (
        <div className={styles.runTopBlockingChecksState}>
          <PushSpinner size="small" label="Загружаем блокирующие проверки…" />
        </div>
      )}

      {summaryQuery.isError && (
        <PushFeedbackBanner
          intent={summaryQuery.data ? 'warning' : 'error'}
          className={styles.runTopBlockingChecksFeedback}
        >
          <PushFeedbackBody>
            {summaryQuery.data
              ? PUSH_STALE_DATA_MESSAGE
              : pushErrorText(
                summaryQuery.error,
                'Не удалось загрузить рейтинг блокирующих проверок',
              )}
            <PushButton
              appearance="transparent"
              onClick={() => void summaryQuery.refetch()}
            >
              Повторить
            </PushButton>
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {!summaryQuery.isPending && !summaryQuery.isError && unavailable && (
        <p className={styles.runTopBlockingChecksState} role="status">
          Причины блокировки для этого аудита недоступны. Числа не показываем.
        </p>
      )}

      {!summaryQuery.isPending && !summaryQuery.isError && showEmpty && (
        <p className={styles.runTopBlockingChecksState} role="status">
          Блокирующих проверок нет.
        </p>
      )}

      {!summaryQuery.isPending && !summaryQuery.isError && showPartialEmpty && (
        <p className={styles.runTopBlockingChecksState} role="status">
          Пока нет проверок с подтверждённым числом блокирующих строк.
        </p>
      )}

      {!summaryQuery.isPending && topChecks.length > 0 && (
        <PushDataTable<PushRunTopBlockingItem>
          tableId="push-run-top-blocking-checks-v2"
          ariaLabel="Топ-10 блокирующих проверок"
          data={topChecks}
          defaultColumns={tableColumns}
          getItemId={item => item.evaluatorCode}
          getAdditionalContextMenuItems={item => (
            getRerunActionItems(item.evaluatorCode)
          )}
          getRowLabel={item => (
            `${item.evaluatorName}: ${blockingRowsText(item.blockedRows!)}`
          )}
          selectedIds={selectedIds}
          onRowClick={item => onEvaluatorSelect?.(item.evaluatorCode)}
          configurable={false}
          compact
          enableColumnResizing={false}
          framed={false}
          pagination={false}
          className={styles.runRailDataTable}
        />
      )}

    </section>
  );
};
