import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import { useQuery } from '@tanstack/react-query';
import React, { useMemo, useState } from 'react';
import type { ColumnDef } from '../../components/table';
import { comparePushEvaluationRuns } from './api';
import { PushDataTable } from './PushDataTable';
import {
  isPushMetricVisible,
  pushMetricPresentation,
} from './PushMetricPresentationRegistry';
import type { PushMetricComparison, PushMetricResult } from './types';
import {
  pushErrorText,
  pushMachineValueLabel,
  pushReasonLabel,
} from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import styles from './PushQualityPage.module.css';

type Props = {
  projectId: string;
  candidateRunId: string;
};

type ComparisonRequest = {
  baselineRunId: string;
  candidateRunId: string;
};

const metricValue = (metric: PushMetricResult): string => {
  if (metric.status === 'N/A' || metric.status === 'EMPTY') {
    return pushMachineValueLabel(metric.status);
  }
  for (const key of ['value', 'count', 'rate', 'mean', 'p50']) {
    const value = metric[key];
    if (typeof value === 'number') {
      return value.toLocaleString('ru-RU', {
        maximumFractionDigits: metric.precision,
      });
    }
    if (typeof value === 'string') return value;
  }
  return pushMachineValueLabel(metric.status);
};

const errorText = (error: unknown): string => pushErrorText(
  error,
  'Не удалось сравнить запуски проверки',
);

export const PushRunComparison: React.FC<Props> = ({
  projectId,
  candidateRunId,
}) => {
  const [baselineRunId, setBaselineRunId] = useState('');
  const [request, setRequest] = useState<ComparisonRequest | null>(null);
  const comparison = useQuery({
    queryKey: pushQualityKeys.compare(
      projectId,
      request?.baselineRunId,
      request?.candidateRunId,
    ),
    queryFn: () => {
      if (!request) throw new Error('Параметры сравнения не заданы');
      return comparePushEvaluationRuns(
        projectId,
        request.baselineRunId,
        request.candidateRunId,
      );
    },
    enabled: Boolean(request),
    ...pushIdentityQuery,
  });
  const sameRun = baselineRunId.trim() === candidateRunId;
  const comparisonColumns = useMemo<ColumnDef<PushMetricComparison>[]>(() => [
    {
      key: 'metricLabel',
      label: 'Метрика',
      width: 'minmax(220px, 1.4fr)',
      sortable: true,
      visible: true,
      order: 0,
      render: metric => pushMetricPresentation({
        metricKey: metric.metricKey,
      }).label,
    },
    {
      key: 'metricKey',
      label: 'Код метрики',
      width: 'minmax(220px, 1fr)',
      sortable: true,
      visible: false,
      order: 1,
      render: metric => (
        <code className={styles.tableCellLine} title={metric.metricKey}>
          {metric.metricKey}
        </code>
      ),
    },
    {
      key: 'comparabilityStatus',
      label: 'Сопоставимость',
      width: '184px',
      sortable: true,
      visible: true,
      order: 2,
      render: metric => pushMachineValueLabel(metric.comparabilityStatus),
    },
    {
      key: 'comparabilityReasons',
      label: 'Причины',
      width: 'minmax(260px, 1.4fr)',
      sortable: false,
      visible: false,
      order: 3,
      render: metric => metric.reasons.length > 0
        ? metric.reasons.map(pushReasonLabel).join(', ')
        : '—',
    },
    {
      key: 'comparabilityReasonCodes',
      label: 'Коды причин',
      width: 'minmax(240px, 1.2fr)',
      sortable: false,
      visible: false,
      order: 4,
      render: metric => metric.reasons.length > 0
        ? <code>{metric.reasons.join(', ')}</code>
        : '—',
    },
    {
      key: 'baseline',
      label: 'Базовый запуск',
      width: 'minmax(160px, 0.9fr)',
      sortable: false,
      visible: true,
      order: 5,
      render: metric => metricValue(metric.baseline),
    },
    {
      key: 'baselineStatus',
      label: 'Статус базового',
      width: '160px',
      sortable: false,
      visible: false,
      order: 6,
      render: metric => pushMachineValueLabel(metric.baseline.status),
    },
    {
      key: 'candidate',
      label: 'Проверяемый запуск',
      width: 'minmax(180px, 0.9fr)',
      sortable: false,
      visible: true,
      order: 7,
      render: metric => metricValue(metric.candidate),
    },
    {
      key: 'candidateStatus',
      label: 'Статус проверяемого',
      width: '184px',
      sortable: false,
      visible: false,
      order: 8,
      render: metric => pushMachineValueLabel(metric.candidate.status),
    },
    {
      key: 'delta',
      label: 'Изменение',
      width: 'minmax(140px, 0.7fr)',
      sortable: true,
      visible: true,
      order: 9,
      render: metric => metric.delta ?? 'Нет данных',
    },
  ], []);

  return (
    <section className={styles.card} aria-labelledby="push-compare-title">
      <div className={styles.sectionHeading}>
        <div>
          <h2 id="push-compare-title">Сравнение запусков</h2>
          <p>
            Совместимость выборок и изменения рассчитывает сервер по
            каноническому каталогу метрик.
          </p>
        </div>
        {comparison.isFetching && <PushSpinner size="small" />}
      </div>

      <form
        className={styles.compareForm}
        onSubmit={(event) => {
          event.preventDefault();
          const baseline = baselineRunId.trim();
          if (!baseline || baseline === candidateRunId) return;
          setRequest({
            baselineRunId: baseline,
            candidateRunId,
          });
        }}
      >
        <label>
          <span>Идентификатор базового запуска</span>
          <input
            aria-label="Идентификатор базового запуска"
            value={baselineRunId}
            placeholder="UUID завершённого базового запуска"
            required
            onChange={(event) => setBaselineRunId(event.target.value)}
          />
        </label>
        <label>
          <span>Идентификатор проверяемого запуска</span>
          <input
            aria-label="Идентификатор проверяемого запуска"
            value={candidateRunId}
            readOnly
          />
        </label>
        <PushButton
          appearance="primary"
          type="submit"
          disabled={!baselineRunId.trim()
            || sameRun
            || comparison.isFetching}
        >
          Сравнить
        </PushButton>
      </form>

      {sameRun && baselineRunId.trim() && (
        <PushFeedbackBanner intent="warning">
          <PushFeedbackBody>
            Базовый и проверяемый запуски должны различаться.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {comparison.isError && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>{errorText(comparison.error)}</PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {comparison.data && (
        <>
          <PushFeedbackBanner
            intent={comparison.data.populationCompatibilityStatus
              === 'COMPATIBLE' ? 'success' : 'warning'}
          >
            <PushFeedbackBody>
              Совместимость выборок:{' '}
              {pushMachineValueLabel(
                comparison.data.populationCompatibilityStatus,
              )}
              {comparison.data.populationReasons.length > 0
                ? ` · ${comparison.data.populationReasons.map(
                  (code) => `${pushReasonLabel(code)} (${code})`,
                ).join(', ')}`
                : ''}
            </PushFeedbackBody>
          </PushFeedbackBanner>
          <PushDataTable<PushMetricComparison>
            framed
            tableId="push-quality-run-comparison-v2"
            ariaLabel="Сравнение метрик двух запусков проверки"
            data={comparison.data.metrics.filter(
              metric => isPushMetricVisible(metric.candidate),
            )}
            defaultColumns={comparisonColumns}
            getItemId={metric => metric.metricKey}
            pagination={{ initialPageSize: 50, pageSizeOptions: [50, 100, 200] }}
            emptyMessage="Сопоставимые метрики не найдены"
          />
        </>
      )}
    </section>
  );
};
