import {
  MessageBar,
  MessageBarBody,
  Popover,
  PopoverSurface,
  PopoverTrigger,
  Spinner,
} from '@fluentui/react-components';
import {
  ChevronRight16Regular,
} from '@fluentui/react-icons';
import {
  useMutation,
  useQuery,
  useQueryClient,
} from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useRef,
  useState,
} from 'react';
import { ApiError } from '../../api';
import { Button, Textarea } from '../../components/elements';
import type { ColumnDef } from '../../components/table';
import {
  AppDetailsDrawer,
  AppDialog,
} from '../../components/fluent';
import { useRouter } from '../../hooks/useRouter';
import {
  createCorrectedPushRun,
  createPushRowEvaluation,
  createCorrectedPushExport,
  downloadPushExport,
  getPushEvaluationStatus,
  getPushExportStatus,
  getPushRowDetail,
  getPushSemanticExchange,
  retryPushRowEvaluation,
  reviewPushRow,
} from './api';
import { PushDataTable } from './PushDataTable';
import type { PushSemanticExchange } from './pushQualityApiContract.generated';
import type {
  PushSemanticExchangeV1,
} from './pushQualityAuditApiContract.generated';
import { savePushDownload } from './pushQualityDownloads';
import {
  formatPushDateTime,
} from './pushQualityFormatting';
import type {
  PushAllowedAction,
  PushFindingDetail,
  PushReviewAction,
  PushRowDetail,
  PushRowEvaluationRequest,
  PushSemanticCachePolicy,
  PushSemanticStageDetail,
} from './types';
import {
  clearPendingCorrectedRunKey,
  clearPendingPushRowCommand,
  clearPendingPushRowRetryKey,
  ensurePendingCorrectedRunKey,
  ensurePendingPushRowCommand,
  ensurePendingPushRowRetryKey,
  fingerprintPushCorrectedRunRequest,
  fingerprintPushRowEvaluationRequest,
  loadPendingPushRowCommand,
  markPendingPushRowCommandCreated,
} from './pushQualityPendingCommandStore';
import {
  pushErrorText,
  pushMachineValueLabel,
  pushReasonLabel,
} from './pushQualityLabels';
import {
  invalidatePushQualityMutation,
  pushIdentityQuery,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { useIdempotentOperation } from './useIdempotentOperation';
import styles from './PushQualityRowPage.module.css';

type Props = {
  runId: string;
  rowId: string;
  rowEvaluationId?: string;
};

const ROW_DETAIL_SECTIONS = [
  {
    id: 'overview',
    label: 'Решение',
    panelId: 'push-quality-row-section-overview',
  },
  {
    id: 'checks',
    label: 'Результаты проверок',
    panelId: 'push-quality-row-section-checks',
  },
  {
    id: 'review',
    label: 'Действия и замечания',
    panelId: 'push-quality-row-section-review',
  },
  {
    id: 'versions',
    label: 'Версии',
    panelId: 'push-quality-row-section-versions',
  },
  {
    id: 'exchanges',
    label: 'Технические данные',
    panelId: 'llm-exchanges',
  },
] as const;

type RowDetailSection = (typeof ROW_DETAIL_SECTIONS)[number]['id'];

const rowDetailSectionFromHash = (hash: string): RowDetailSection => {
  const panelId = decodeURIComponent(hash.replace(/^#/, ''));
  return ROW_DETAIL_SECTIONS.find((section) => section.panelId === panelId)?.id
    ?? 'overview';
};

const jsonText = (value: unknown): string => {
  try {
    return JSON.stringify(value ?? {}, null, 2);
  } catch {
    return '{}';
  }
};

const action = (
  detail: PushRowDetail,
  code: string,
): PushAllowedAction | undefined => detail.allowedActions
  .find((candidate) => candidate.code === code);

const shortFingerprint = (value: string | null): string => (
  value ? `${value.slice(0, 12)}…${value.slice(-8)}` : 'Нет данных'
);

const reasonText = (value: string | null | undefined): string => (
  value ? pushReasonLabel(value) : 'Причина не указана'
);

const technicalReasonText = (value: string | null | undefined): string => (
  value ? `${pushReasonLabel(value)} (${value})` : 'Причина не указана'
);

const traceStateText = (state: string): string => ({
  AVAILABLE: 'Доступно',
  NOT_PRODUCED: 'Не было сформировано',
  EXPIRED: 'Срок хранения истёк',
  UNAVAILABLE: 'Недоступно',
}[state] ?? pushMachineValueLabel(state));

const exactLlmResponseState = (exchange: {
  llmResponseText: string | null;
  responseState: string;
}): string => {
  if (exchange.llmResponseText !== null) return 'AVAILABLE';
  return exchange.responseState === 'AVAILABLE'
    ? 'UNAVAILABLE'
    : exchange.responseState;
};

const metricNumber = (value: unknown): number | null => (
  typeof value === 'number' && Number.isFinite(value) ? value : null
);

const metricText = (value: unknown): string | null => (
  typeof value === 'string' && value.length > 0 ? value : null
);

const metricRecord = (value: unknown): Record<string, unknown> | null => (
  typeof value === 'object' && value !== null && !Array.isArray(value)
    ? value as Record<string, unknown>
    : null
);

type PushEvaluatorResult = {
  evaluatorCode: string;
  evaluatorVersionId: string;
  evaluatorVersion: number;
  definitionDigest: string;
  familyCode: string;
  taskType: string;
  status: 'COMPLETED' | 'ABSTAINED' | 'SKIPPED' | 'UNAVAILABLE' | 'FAILED';
  applicable: boolean;
  resultSchemaVersion: 'push-evaluator-result-envelope-v1';
  outcomeCode: string | null;
  safeSummaryCode: string;
  score: number | null;
  scoreContribution: number | null;
  penaltyContribution: number | null;
  decisionAuthority: string;
};

const evaluatorResultEnvelopes = (
  displayMetrics: Record<string, unknown>,
): PushEvaluatorResult[] => {
  const raw = displayMetrics.evaluatorResults;
  if (!Array.isArray(raw)) return [];
  return raw.flatMap((value): PushEvaluatorResult[] => {
    const item = metricRecord(value);
    if (!item) return [];
    const evaluatorCode = metricText(item.evaluatorCode);
    const evaluatorVersionId = metricText(item.evaluatorVersionId);
    const evaluatorVersion = metricNumber(item.evaluatorVersion);
    const definitionDigest = metricText(item.definitionDigest);
    const familyCode = metricText(item.familyCode);
    const taskType = metricText(item.taskType);
    const status = metricText(item.status);
    const resultSchemaVersion = metricText(item.resultSchemaVersion);
    const safeSummaryCode = metricText(item.safeSummaryCode);
    const decisionAuthority = metricText(item.decisionAuthority);
    if (!evaluatorCode || !evaluatorVersionId || evaluatorVersion == null
      || !Number.isInteger(evaluatorVersion) || evaluatorVersion < 1
      || !definitionDigest || !familyCode || !taskType || !status
      || resultSchemaVersion !== 'push-evaluator-result-envelope-v1'
      || !safeSummaryCode || !decisionAuthority
      || typeof item.applicable !== 'boolean') return [];
    if (!['COMPLETED', 'ABSTAINED', 'SKIPPED', 'UNAVAILABLE', 'FAILED']
      .includes(status)) return [];
    return [{
      evaluatorCode,
      evaluatorVersionId,
      evaluatorVersion,
      definitionDigest,
      familyCode,
      taskType,
      status: status as PushEvaluatorResult['status'],
      applicable: item.applicable,
      resultSchemaVersion,
      outcomeCode: metricText(item.outcomeCode),
      safeSummaryCode,
      score: metricNumber(item.score),
      scoreContribution: metricNumber(item.scoreContribution),
      penaltyContribution: metricNumber(item.penaltyContribution),
      decisionAuthority,
    }];
  });
};

const profileNumberText = (value: number | null): string => value == null
  ? 'Не участвует'
  : value.toLocaleString('ru-RU', { maximumFractionDigits: 3 });

const evaluatorScoreText = (result: PushEvaluatorResult): string => {
  if (result.score != null) return profileNumberText(result.score);
  return !result.applicable || result.status === 'SKIPPED'
    ? 'Не участвует'
    : 'Не рассчитан';
};

const EVALUATOR_RESULT_STATUS_LABELS: Record<PushEvaluatorResult['status'], string> = {
  COMPLETED: 'Рассчитано',
  ABSTAINED: 'Модель воздержалась',
  SKIPPED: 'Неприменимо',
  UNAVAILABLE: 'Нет результата',
  FAILED: 'Ошибка выполнения',
};

type RowVerdictTone = 'ready' | 'limited' | 'attention' | 'empty';

type RowVerdictPresentation = {
  title: string;
  tone: RowVerdictTone;
  summary: string;
  nextStep: string;
};

const findingCountText = (count: number): string => {
  const mod100 = count % 100;
  const mod10 = count % 10;
  if (mod100 >= 11 && mod100 <= 14) return `${count} замечаний`;
  if (mod10 === 1) return `${count} замечание`;
  if (mod10 >= 2 && mod10 <= 4) return `${count} замечания`;
  return `${count} замечаний`;
};

const rowVerdictPresentation = (
  detail: PushRowDetail | null | undefined,
): RowVerdictPresentation => {
  if (!detail) {
    return {
      title: 'Решение по строке ещё не готово',
      tone: 'empty',
      summary: 'Данные оценки ещё загружаются.',
      nextStep: 'Дождитесь завершения загрузки.',
    };
  }
  const batchImpact = detail.contributesToBatchVerdict
    ? 'Результат учитывается в итоговой оценке файла.'
    : 'Эта отдельная версия не меняет вердикт исходного файла.';
  const blockingFindingCount = detail.findings.filter(
    (finding) => finding.blocksRelease,
  ).length;
  const canEdit = action(detail, 'EDIT_AND_REEVALUATE')?.enabled === true;
  const canReview = action(detail, 'APPROVE_ROW')?.enabled === true
    || action(detail, 'BLOCK_ROW')?.enabled === true;
  const evaluationStatus = detail.evaluationStatus.toUpperCase();
  const effectiveVerdict = (detail.effectiveVerdict ?? '').toUpperCase();
  const needsManualReview = effectiveVerdict === 'REVIEW'
    || detail.requiresManualReview;

  if (evaluationStatus === 'FAILED') {
    return {
      title: 'Оценку строки не удалось завершить',
      tone: 'attention',
      summary: `Технический этап завершился с ошибкой. ${batchImpact}`,
      nextStep: action(detail, 'RETRY_TECHNICAL_FAILURE')?.enabled
        ? 'Повторите технический этап.'
        : 'Просмотрите причину ошибки и доступные действия ниже.',
    };
  }
  if (evaluationStatus === 'CANCELLED') {
    return {
      title: 'Оценка строки отменена',
      tone: 'empty',
      summary: `Расчёт для этой версии остановлен. ${batchImpact}`,
      nextStep: canEdit
        ? 'Создайте новую версию оценки, если строку нужно проверить снова.'
        : 'Просмотрите доступные действия ниже.',
    };
  }
  if (evaluationStatus !== 'COMPLETED') {
    return {
      title: 'Оценка строки ещё выполняется',
      tone: 'empty',
      summary: `Итоговый вердикт появится после завершения расчёта. ${batchImpact}`,
      nextStep: 'Дождитесь завершения оценки.',
    };
  }
  if (['BLOCK', 'BLOCKED', 'FAIL'].includes(effectiveVerdict)) {
    const blockingSummary = blockingFindingCount === 1
      ? 'Обнаружено 1 блокирующее замечание. Оно действует независимо от балла качества.'
      : blockingFindingCount > 1
        ? `Обнаружены ${findingCountText(blockingFindingCount)}. Они действуют независимо от балла качества.`
        : 'Система вынесла блокирующий вердикт.';
    return {
      title: 'Строка заблокирована',
      tone: 'attention',
      summary: `${blockingSummary} ${batchImpact}`,
      nextStep: canEdit
        ? 'Просмотрите причины ниже. Чтобы исправить результат, измените текст и создайте новую версию оценки.'
        : detail.sourceState === 'EXPIRED'
          ? 'Просмотрите сохранённые результаты и историю аудита: исходный текст уже удалён, поэтому новая оценка недоступна.'
          : 'Просмотрите результаты проверок и замечания ниже.',
    };
  }
  if (needsManualReview) {
    const reviewSummary = detail.findings.length === 0
      ? 'Отдельных замечаний правил нет, но для этой версии требуется ручное решение. Балл качества и количество замечаний — разные показатели.'
      : detail.findings.length === 1
        ? 'Ручного решения ожидает 1 замечание.'
        : `Ручного решения ожидают ${findingCountText(detail.findings.length)}.`;
    return {
      title: 'Строка требует ручной проверки',
      tone: 'limited',
      summary: `${reviewSummary} ${batchImpact}`,
      nextStep: canReview
        ? 'Проверьте результаты ниже, укажите обоснование и одобрите или заблокируйте строку.'
        : 'Проверьте результаты и причины недоступности действий ниже.',
    };
  }

  switch (effectiveVerdict) {
    case 'PASS':
    case 'READY':
    case 'APPROVED':
      return {
        title: 'Строка прошла проверку',
        tone: 'ready',
        summary: `Проверка завершена без блокировки этой версии. ${batchImpact}`,
        nextStep: 'Дополнительных действий по этой версии не требуется.',
      };
    case 'WARN':
      return {
        title: 'В строке есть предупреждения',
        tone: 'limited',
        summary: `Проверка завершена без блокировки, но есть результаты, требующие внимания. ${batchImpact}`,
        nextStep: 'Просмотрите результаты проверок и замечания ниже.',
      };
    default:
      return {
        title: 'Итоговый вердикт не сформирован',
        tone: 'empty',
        summary: `Расчёт завершён без итогового решения. ${batchImpact}`,
        nextStep: 'Просмотрите результаты и доступные действия ниже.',
      };
  }
};

const evaluatorSummaryText = (result: PushEvaluatorResult): string => {
  const summary = pushReasonLabel(result.safeSummaryCode);
  if (summary !== 'Диагностическая причина') return summary;
  return result.outcomeCode
    ? `Результат: ${pushMachineValueLabel(result.outcomeCode)}`
    : 'Открыть детали результата';
};

const EvaluatorAuditPopover: React.FC<{ result: PushEvaluatorResult }> = ({
  result,
}) => (
  <Popover
    inline
    positioning={{ position: 'below', align: 'end', strategy: 'fixed' }}
  >
    <PopoverTrigger disableButtonEnhancement>
      <button
        type="button"
        className={styles.evaluatorAuditTrigger}
        aria-label={`Детали результата ${result.evaluatorCode}: ${
          evaluatorSummaryText(result)
        }`}
      >
        <ChevronRight16Regular aria-hidden="true" />
        <span>{evaluatorSummaryText(result)}</span>
      </button>
    </PopoverTrigger>
    <PopoverSurface
      className={styles.evaluatorAuditPopover}
      aria-label={`Детали результата ${result.evaluatorCode}`}
    >
      <dl className={styles.evaluatorAuditFacts}>
        <div>
          <dt>Тип проверки</dt>
          <dd>{pushMachineValueLabel(result.taskType)}</dd>
        </div>
        <div>
          <dt>Результат</dt>
          <dd>
            {result.outcomeCode
              ? pushMachineValueLabel(result.outcomeCode)
              : 'Нет ответа'}
          </dd>
        </div>
        <div>
          <dt>Участвует в оценке</dt>
          <dd>{result.applicable ? 'Да' : 'Нет'}</dd>
        </div>
        <div>
          <dt>Семейство / версия</dt>
          <dd>{result.familyCode} · v{result.evaluatorVersion}</dd>
        </div>
        <div>
          <dt>Вклад / штраф</dt>
          <dd>
            {profileNumberText(result.scoreContribution)} / {
              profileNumberText(result.penaltyContribution)
            }
          </dd>
        </div>
        <div>
          <dt>Роль в итоговом решении</dt>
          <dd>{pushMachineValueLabel(result.decisionAuthority)}</dd>
        </div>
        <div>
          <dt>Версия определения</dt>
          <dd><code>{shortFingerprint(result.definitionDigest)}</code></dd>
        </div>
        <div>
          <dt>Идентификатор версии</dt>
          <dd><code>{result.evaluatorVersionId}</code></dd>
        </div>
        <div>
          <dt>Код краткого итога</dt>
          <dd><code>{result.safeSummaryCode}</code></dd>
        </div>
      </dl>
    </PopoverSurface>
  </Popover>
);

const EvaluatorResultBreakdown: React.FC<{
  detail: PushRowDetail;
  onOpenEvaluator: (evaluatorCode: string) => void;
}> = ({ detail, onOpenEvaluator }) => {
  const results = evaluatorResultEnvelopes(detail.displayMetrics);
  if (results.length === 0) return null;
  return (
    <section
      className={`${styles.panel} ${styles.tableSection}`}
      aria-labelledby="evaluator-result-breakdown-title"
      data-evaluator-result-breakdown
    >
      <div className={styles.panelHeading}>
        <div>
          <h2 id="evaluator-result-breakdown-title">
            Результаты закреплённого набора проверок
          </h2>
        </div>
        <strong>{results.length}</strong>
      </div>
      <p className={styles.sectionNote}>
        Версии проверок зафиксированы при запуске; отсутствующие результаты
        не заменяются.
      </p>
      <PushDataTable<PushEvaluatorResult>
        ariaLabel="Результаты конфигурируемых проверок"
        tableId="push-quality-evaluator-results"
        configurable={false}
        compact
        framed={false}
        className={`${styles.embeddedDataTable} ${styles.evaluatorResultsTable}`}
        data={results}
        getItemId={(result) => result.evaluatorCode}
        pagination={false}
        defaultColumns={[
          {
            key: 'evaluator', label: 'Проверка', width: 'minmax(250px, 1.4fr)',
            sortable: false, visible: true, order: 0,
            render: (result) => (
              <div
                className={styles.evaluatorCell}
                data-evaluator-result={result.evaluatorCode}
                data-evaluator-result-status={result.status}
                data-evaluator-version={result.evaluatorVersion}
              >
                <button
                  type="button"
                  className={styles.evaluatorRuleLink}
                  aria-label={`Открыть проверку ${result.evaluatorCode}`}
                  onClick={() => onOpenEvaluator(result.evaluatorCode)}
                >
                  {result.evaluatorCode}
                </button>
                <small>{result.familyCode} · v{result.evaluatorVersion}</small>
              </div>
            ),
          },
          {
            key: 'status', label: 'Статус', width: '140px',
            sortable: false, visible: true, order: 1,
            render: (result) => EVALUATOR_RESULT_STATUS_LABELS[result.status],
          },
          {
            key: 'score', label: 'Балл', width: '90px', align: 'right',
            sortable: false, visible: true, order: 2,
            render: evaluatorScoreText,
          },
          {
            key: 'details', label: 'Итог', width: 'minmax(210px, 1.2fr)',
            sortable: false, visible: true, order: 3,
            render: (result) => <EvaluatorAuditPopover result={result} />,
          },
        ]}
      />
    </section>
  );
};

const semanticStageName = (stage: PushSemanticStageDetail): string => (
  stage.evaluatorCode ?? pushMachineValueLabel(stage.taskType)
);

const semanticStageVersion = (stage: PushSemanticStageDetail): string | null => (
  typeof stage.evaluatorVersion === 'number'
    ? `v${stage.evaluatorVersion}`
    : null
);

const semanticStagePromptVersion = (
  stage: PushSemanticStageDetail,
): string => stage.evaluatorPromptVersion ?? stage.promptVersion;

const semanticStageLabel = (stage: PushSemanticStageDetail): string => [
  semanticStageName(stage),
  semanticStageVersion(stage),
].filter(Boolean).join(' · ');

const SEMANTIC_STAGE_COLUMNS: ColumnDef<PushSemanticStageDetail>[] = [
  {
    key: 'evaluatorCode',
    label: 'Проверка / задача',
    width: 'minmax(220px, 1.1fr)',
    sortable: true,
    visible: true,
    order: 0,
    render: stage => stage.evaluatorCode ? (
      <span>
        <code>{stage.evaluatorCode}</code>
        {semanticStageVersion(stage)
          ? ` · ${semanticStageVersion(stage)}`
          : ''}
      </span>
    ) : pushMachineValueLabel(stage.taskType),
  },
  {
    key: 'attemptNumber',
    label: 'Попытка',
    width: '96px',
    sortable: true,
    visible: true,
    order: 1,
    align: 'right',
    render: stage => `№ ${stage.attemptNumber}`,
  },
  {
    key: 'status',
    label: 'Статус',
    width: '152px',
    sortable: true,
    visible: true,
    order: 2,
    render: stage => (
      <strong data-stage-status={stage.status}>
        {pushMachineValueLabel(stage.status)}
      </strong>
    ),
  },
  {
    key: 'failureReason',
    label: 'Причина',
    width: 'minmax(220px, 1.2fr)',
    sortable: false,
    visible: true,
    order: 3,
    render: stage => stage.failureReasonCode
      ? pushReasonLabel(stage.failureReasonCode)
      : '—',
  },
  {
    key: 'failureReasonCode',
    label: 'Код причины',
    width: 'minmax(220px, 1fr)',
    sortable: false,
    visible: false,
    order: 4,
    render: stage => stage.failureReasonCode
      ? <code>{stage.failureReasonCode}</code>
      : '—',
  },
  {
    key: 'completedAt',
    label: 'Завершено',
    width: '168px',
    sortable: true,
    visible: true,
    order: 5,
    render: stage => formatPushDateTime(stage.completedAt),
  },
  {
    key: 'promptVersion',
    label: 'Версия промпта',
    width: 'minmax(220px, 1.25fr)',
    sortable: true,
    visible: true,
    order: 6,
    render: stage => (
      <code>{semanticStagePromptVersion(stage)}</code>
    ),
  },
  {
    key: 'rubricVersion',
    label: 'Версия рубрики',
    width: '160px',
    sortable: true,
    visible: false,
    order: 7,
  },
  {
    key: 'outputSchemaVersion',
    label: 'Версия схемы',
    width: '168px',
    sortable: true,
    visible: false,
    order: 8,
  },
  {
    key: 'inputTokens',
    label: 'Входные токены',
    width: '128px',
    sortable: true,
    visible: true,
    order: 10,
    align: 'right',
    render: stage => stage.inputTokens.toLocaleString('ru-RU'),
  },
  {
    key: 'outputTokens',
    label: 'Выходные токены',
    width: '136px',
    sortable: true,
    visible: true,
    order: 11,
    align: 'right',
    render: stage => stage.outputTokens.toLocaleString('ru-RU'),
  },
  {
    key: 'latencyMillis',
    label: 'Время',
    width: '112px',
    sortable: true,
    visible: true,
    order: 12,
    align: 'right',
    render: stage => `${stage.latencyMillis.toLocaleString('ru-RU')} мс`,
  },
  {
    key: 'modelFingerprint',
    label: 'Отпечаток модели',
    width: 'minmax(200px, 1fr)',
    sortable: false,
    visible: false,
    order: 13,
    render: stage => (
      <code title={stage.modelFingerprint ?? undefined}>
        {shortFingerprint(stage.modelFingerprint)}
      </code>
    ),
  },
  {
    key: 'actions',
    label: 'Действие',
    width: '104px',
    sortable: false,
    visible: true,
    order: 14,
  },
];

const errorText = (error: unknown): string => {
  const text = pushErrorText(error, 'Не удалось выполнить запрос');
  return text.includes('Техническая причина:')
    ? 'Не удалось выполнить запрос. Обновите данные и повторите попытку.'
    : text;
};

const idempotencyKey = (): string => (
  typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `push-row-${Date.now()}-${Math.random().toString(16).slice(2)}`
);

const TERMINAL_ROW_STATUSES = new Set([
  'COMPLETED',
  'FAILED',
  'CANCELLED',
]);
const EMPTY_SCOPE_ID = '00000000-0000-0000-0000-000000000000';

const commandErrorStatus = (error: unknown): number | null => {
  if (error instanceof ApiError) return error.status;
  if (
    typeof error === 'object'
    && error !== null
    && 'status' in error
    && typeof error.status === 'number'
  ) {
    return error.status;
  }
  return null;
};

const commandErrorCode = (error: unknown): string | null => {
  if (typeof error !== 'object' || error === null
    || !('responseBody' in error)
    || typeof error.responseBody !== 'object'
    || error.responseBody === null) {
    return null;
  }
  const body = error.responseBody as Record<string, unknown>;
  for (const field of ['code', 'errorCode', 'reasonCode']) {
    const value = body[field];
    if (typeof value === 'string' && value.trim()) return value.trim();
  }
  return null;
};

const commandErrorText = (error: unknown): string => {
  const status = commandErrorStatus(error);
  const code = commandErrorCode(error);
  if (status === 409) {
    return code === 'IDEMPOTENCY_CONFLICT'
      ? 'Параметры повторной команды отличаются от сохранённых. Обновите '
        + 'данные и повторите действие.'
      : 'Для этой строки уже выполняется или завершилась другая переоценка. '
        + 'Обновите данные, чтобы увидеть актуальную версию.';
  }
  if (status === 410) {
    return 'Исходный текст удалён по политике хранения, поэтому переоценка '
      + 'недоступна.';
  }
  if (status === 412) {
    return 'После открытия страницы строка изменилась. Обновите данные и '
      + 'повторите действие.';
  }
  return errorText(error);
};

const CachePolicySelector: React.FC<{
  name: string;
  value: PushSemanticCachePolicy | null;
  disabled: boolean;
  onChange: (value: PushSemanticCachePolicy) => void;
}> = ({
  name,
  value,
  disabled,
  onChange,
}) => (
  <fieldset className={styles.cachePolicy}>
    <legend>Использование результата семантической проверки</legend>
    <label>
      <input
        type="radio"
        name={name}
        value="ALLOW_REUSE"
        checked={value === 'ALLOW_REUSE'}
        disabled={disabled}
        onChange={() => onChange('ALLOW_REUSE')}
      />
      <span>
        <strong>Использовать совместимый результат из кеша</strong>
        <small>
          Существующий результат будет использован только при полном
          совпадении конфигурации; иначе система выполнит новый расчёт.
        </small>
      </span>
    </label>
    <label>
      <input
        type="radio"
        name={name}
        value="BYPASS"
        checked={value === 'BYPASS'}
        disabled={disabled}
        onChange={() => onChange('BYPASS')}
      />
      <span>
        <strong>Выполнить новый семантический расчёт</strong>
        <small>
          Система не будет читать кеш и выполнит новый доступный расчёт.
        </small>
      </span>
    </label>
    {value === 'BYPASS' && (
      <MessageBar intent="warning">
        <MessageBarBody>
          Если семантическая оценка для строки не требуется, обращение к
          модели не выполняется. Отключение кеша не обходит очистку данных,
          права доступа к проекту или проверку применимости этапа.
        </MessageBarBody>
      </MessageBar>
    )}
  </fieldset>
);

const CommandError: React.FC<{
  error: unknown;
  onRecover: () => void;
}> = ({ error, onRecover }) => {
  const recoverable = [409, 410, 412].includes(
    commandErrorStatus(error) ?? -1,
  );
  return (
    <MessageBar intent="error">
      <MessageBarBody>
        <div className={styles.commandError}>
          <span>{commandErrorText(error)}</span>
          {recoverable && (
            <Button appearance="secondary" onClick={onRecover}>
              Обновить данные
            </Button>
          )}
        </div>
      </MessageBarBody>
    </MessageBar>
  );
};

const FindingCard: React.FC<{
  detail: PushRowDetail;
  finding: PushFindingDetail;
  reasonReady: boolean;
  pending: boolean;
  pendingActionCode: PushReviewAction | null;
  pendingFindingId: string | null;
  onReview: (
    actionCode: PushReviewAction,
    findingId: string | null,
  ) => void;
}> = ({
  detail,
  finding,
  reasonReady,
  pending,
  pendingActionCode,
  pendingFindingId,
  onReview,
}) => {
  const accept = action(detail, 'ACCEPT_FINDING');
  const dismiss = action(detail, 'DISMISS_FINDING');
  const actionAvailabilityId = `finding-actions-${finding.id}`;
  const actionAvailability = [
    !accept?.enabled
      ? `Подтверждение замечания недоступно: ${reasonText(
        accept?.disabledReason,
      )}.`
      : null,
    !dismiss?.enabled
      ? `Отклонение замечания недоступно: ${reasonText(
        dismiss?.disabledReason,
      )}.`
      : null,
  ].filter(Boolean).join(' ');
  const reviewDescription = !reasonReady
    ? 'row-review-reason-help'
    : undefined;
  const acceptPending = pending
    && pendingActionCode === 'ACCEPT_FINDING'
    && pendingFindingId === finding.id;
  const dismissPending = pending
    && pendingActionCode === 'DISMISS_FINDING'
    && pendingFindingId === finding.id;
  return (
    <article className={styles.findingCard}>
      <div className={styles.findingHeading}>
        <div>
          <strong>
            {pushMachineValueLabel(finding.severity)}
            {' · '}{finding.ruleCode}
          </strong>
          <span>
            {pushMachineValueLabel(finding.source)}
            {' · '}{pushMachineValueLabel(finding.verificationStatus)}
          </span>
        </div>
        <span data-resolution={finding.resolution}>
          {pushMachineValueLabel(finding.resolution)}
        </span>
      </div>
      {finding.blocksRelease && (
        <strong className={styles.hardGate}>Блокирует выпуск</strong>
      )}
      {finding.rationaleCode && (
        <p>Причина: {reasonText(finding.rationaleCode)}</p>
      )}
      <details>
        <summary>Доказательства</summary>
        <pre>{jsonText(finding.evidence)}</pre>
      </details>
      {(accept?.enabled || dismiss?.enabled) && (
        <div className={styles.inlineActions}>
          {accept?.enabled && (
            <Button
              appearance="secondary"
              loading={acceptPending}
              disabled={!reasonReady || pending}
              aria-label={acceptPending
                ? 'Сохраняем подтверждение замечания'
                : 'Подтвердить замечание'}
              aria-describedby={reviewDescription}
              onClick={() => onReview('ACCEPT_FINDING', finding.id)}
            >
              Подтвердить замечание
            </Button>
          )}
          {dismiss?.enabled && (
            <Button
              appearance="secondary"
              loading={dismissPending}
              disabled={!reasonReady || pending}
              aria-label={dismissPending
                ? 'Сохраняем отклонение замечания'
                : 'Отклонить замечание'}
              aria-describedby={reviewDescription}
              onClick={() => onReview('DISMISS_FINDING', finding.id)}
            >
              Отклонить замечание
            </Button>
          )}
        </div>
      )}
      {actionAvailability && (
        <p id={actionAvailabilityId} className={styles.actionAvailability}>
          {actionAvailability}
        </p>
      )}
    </article>
  );
};

const SemanticExchangeContent: React.FC<{
  exchange: PushSemanticExchange | PushSemanticExchangeV1;
  stage: PushSemanticStageDetail | null;
}> = ({ exchange, stage }) => (
  <section className={styles.traceViewer}>
    <div className={styles.traceHeading}>
      <div>
        <span>
          {stage
            ? semanticStageLabel(stage)
            : pushMachineValueLabel(exchange.taskType)} · попытка №{
            exchange.attemptNumber
          }
        </span>
        <h3>Промпт и ответ LLM</h3>
      </div>
      <strong>{pushMachineValueLabel(exchange.attemptStatus)}</strong>
    </div>

    <MessageBar intent="info">
      <MessageBarBody>
        Ниже показаны точные сохранённые system/user-сообщения запроса и
        финальное видимое содержимое ответа модели. HTTP-заголовки, секреты
        подключения, служебный конверт провайдера и внутреннее reasoning не
        сохраняются.
      </MessageBarBody>
    </MessageBar>

    <dl className={styles.traceMetadata}>
      <div>
        <dt>Начало</dt>
        <dd>{formatPushDateTime(exchange.startedAt)}</dd>
      </div>
      <div>
        <dt>Завершение</dt>
        <dd>{formatPushDateTime(exchange.completedAt)}</dd>
      </div>
      <div>
        <dt>Хранение до</dt>
        <dd>{formatPushDateTime(exchange.retentionDeadline)}</dd>
      </div>
      <div>
        <dt>Код ошибки</dt>
        <dd>{exchange.failureReasonCode ?? '—'}</dd>
      </div>
    </dl>

    <div className={styles.traceColumns}>
      <section className={styles.tracePayload}>
        <div className={styles.tracePayloadHeading}>
          <h3>Тело запроса к LLM</h3>
          <strong data-trace-state={exchange.requestState}>
            {traceStateText(exchange.requestState)}
          </strong>
        </div>
        {exchange.request ? (
          <pre
            role="region"
            tabIndex={0}
            aria-label="Тело запроса к LLM"
          >
            {jsonText(exchange.request.body)}
          </pre>
        ) : exchange.llmRequestText !== null ? (
          <pre
            role="region"
            tabIndex={0}
            aria-label="Сохранённые сообщения запроса к LLM"
          >
            {exchange.llmRequestText}
          </pre>
        ) : (
          <MessageBar intent="warning">
            <MessageBarBody>
              {exchange.requestReasonCode
                ? technicalReasonText(exchange.requestReasonCode)
                : 'Тело запроса и сохранённые сообщения недоступны.'}
            </MessageBarBody>
          </MessageBar>
        )}
        {exchange.request && (
          <details>
            <summary>Метаданные запроса</summary>
            <dl className={styles.traceMetadata}>
              <div>
                <dt>Провайдер / модель</dt>
                <dd>{exchange.request.provider} / {exchange.request.model}</dd>
              </div>
              <div>
                <dt>Лимит ответа</dt>
                <dd>{exchange.request.maximumOutputTokens} токенов</dd>
              </div>
              <div>
                <dt>Схема ответа</dt>
                <dd><code>{exchange.request.responseSchemaName}</code></dd>
              </div>
              <div>
                <dt>Хранение у провайдера</dt>
                <dd>{exchange.request.providerStorageEnabled ? 'включено' : 'выключено'}</dd>
              </div>
            </dl>
            <pre>{jsonText({
              responseSchema: exchange.request.responseSchema,
              runtimeOptions: exchange.request.runtimeOptions,
              toolsEnabled: exchange.request.toolsEnabled,
              inputDigest: exchange.request.inputDigest,
              envelopeDigest: exchange.request.envelopeDigest,
              securedRequestDigest: exchange.request.securedRequestDigest,
            })}</pre>
          </details>
        )}
      </section>

      <section className={styles.tracePayload}>
        <div className={styles.tracePayloadHeading}>
          <h3>Тело ответа LLM</h3>
          <strong data-trace-state={exactLlmResponseState(exchange)}>
            {traceStateText(exactLlmResponseState(exchange))}
          </strong>
        </div>
        {exchange.llmResponseText !== null ? (
          <pre
            role="region"
            tabIndex={0}
            aria-label="Тело ответа LLM"
          >
            {exchange.llmResponseText}
          </pre>
        ) : (
          <MessageBar intent="warning">
            <MessageBarBody>
              {exchange.llmResponseUnavailableReason
                ? technicalReasonText(exchange.llmResponseUnavailableReason)
                : exchange.responseReasonCode
                  ? technicalReasonText(exchange.responseReasonCode)
                  : 'Точное сохранённое тело ответа недоступно.'}
            </MessageBarBody>
          </MessageBar>
        )}
        {exchange.response && (
          <details>
            <summary>Нормализованный результат</summary>
            <MessageBar intent="info">
              <MessageBarBody>
                Этот дополнительный объект прошёл проверку типизированной
                схемы{' '}
                <code>{exchange.response.schemaVersion}</code>.
              </MessageBarBody>
            </MessageBar>
            <pre>{jsonText(exchange.response.payload)}</pre>
            <dl className={styles.traceMetadata}>
              <div>
                <dt>Формат</dt>
                <dd>{pushMachineValueLabel(exchange.response.representation)}</dd>
              </div>
              <div>
                <dt>Отпечаток ответа</dt>
                <dd><code>{exchange.response.outputFingerprint}</code></dd>
              </div>
            </dl>
          </details>
        )}
      </section>
    </div>
  </section>
);

const SemanticProvenance: React.FC<{ detail: PushRowDetail }> = ({
  detail,
}) => {
  const [selectedAttemptId, setSelectedAttemptId] = useState<string | null>(
    () => detail.semanticStages[0]?.stageAttemptId ?? null,
  );
  useEffect(() => {
    setSelectedAttemptId((current) => (
      current != null && detail.semanticStages.some(
        stage => stage.stageAttemptId === current,
      )
        ? current
        : detail.semanticStages[0]?.stageAttemptId ?? null
    ));
  }, [detail.rowEvaluationId, detail.semanticStages]);
  const exchangeQuery = useQuery({
    queryKey: pushQualityKeys.semanticExchange(
      detail.runId,
      detail.rowId,
      detail.rowEvaluationId,
      selectedAttemptId ?? 'not-selected',
    ),
    queryFn: () => getPushSemanticExchange(
      detail.runId,
      detail.rowId,
      detail.rowEvaluationId,
      selectedAttemptId!,
    ),
    enabled: Boolean(selectedAttemptId),
    retry: false,
    placeholderData: undefined,
    gcTime: 0,
    staleTime: 0,
    refetchOnWindowFocus: false,
  });
  const selectedStage = detail.semanticStages.find(
    stage => stage.stageAttemptId === selectedAttemptId,
  ) ?? null;

  return (
  <section className={styles.technicalSection}>
    <div className={styles.panelHeading}>
      <div>
        <span>LLM-проверки этой строки</span>
        <h2>Какие промпты и ответы использовались</h2>
      </div>
      <strong data-semantic-state={detail.semanticState}>
        {pushMachineValueLabel(detail.semanticState)}
      </strong>
    </div>
    <p className={styles.sectionNote}>
      Первый вызов открыт автоматически. Выберите другую попытку в таблице,
      чтобы сравнить её запрос и ответ. Повторные попытки одной модели не
      считаются независимыми экспертами.
    </p>
    <dl className={styles.definitionList}>
      <div>
        <dt>Профиль возможностей</dt>
        <dd>
          {detail.lineage.modelCapabilityProfileVersion
            ?? 'Профиль не зафиксирован'}
        </dd>
      </div>
      <div>
        <dt>Отпечаток модели</dt>
        <dd title={detail.lineage.modelFingerprint ?? undefined}>
          <code>{shortFingerprint(detail.lineage.modelFingerprint)}</code>
        </dd>
      </div>
      <div>
        <dt>Политика кеша / результат</dt>
        <dd>
          {pushMachineValueLabel(detail.semanticCachePolicy)}
          {' / '}{pushMachineValueLabel(detail.cacheStatus)}
        </dd>
      </div>
    </dl>

    <div className={styles.provenanceBlock}>
      <h3>
        LLM-вызовы · {detail.semanticStages.length}
      </h3>
      {detail.semanticStages.length === 0 ? (
        <p className={styles.empty}>
          {detail.semanticState === 'NOT_REQUIRED'
            ? 'LLM для этой строки не запускалась: промптов и ответов нет.'
            : 'Ограниченные метаданные попыток для этой версии недоступны.'}
        </p>
      ) : (
        <PushDataTable<PushSemanticStageDetail>
          tableId="push-quality-row-semantic-stages-v2"
          ariaLabel="Попытки семантических задач"
          className={`${styles.embeddedDataTable} ${styles.semanticStageTable}`}
          data={detail.semanticStages}
          defaultColumns={SEMANTIC_STAGE_COLUMNS}
          framed={false}
          getItemId={stage => stage.stageAttemptId}
          pagination={false}
          renderActions={(stage) => (
            <Button
              appearance="subtle"
              aria-pressed={selectedAttemptId === stage.stageAttemptId}
              aria-label={`Показать промпт и ответ: ${
                semanticStageLabel(stage)
              } · попытка №${stage.attemptNumber} · версия промпта ${
                semanticStagePromptVersion(stage)
              }`}
              onClick={() => setSelectedAttemptId(stage.stageAttemptId)}
            >
              {selectedAttemptId === stage.stageAttemptId
                ? 'Открыт'
                : 'Открыть'}
            </Button>
          )}
        />
      )}
      {exchangeQuery.isLoading && (
        <Spinner label="Расшифровываем запрос и результат…" />
      )}
      {exchangeQuery.isError && (
        <MessageBar intent={commandErrorStatus(exchangeQuery.error) === 403
          ? 'warning'
          : 'error'}>
          <MessageBarBody>
            {commandErrorStatus(exchangeQuery.error) === 403
              ? 'Нет доступа к данным этого проекта.'
              : pushErrorText(
                exchangeQuery.error,
                'Не удалось загрузить LLM-трассировку',
              )}
            {commandErrorStatus(exchangeQuery.error) !== 403 && (
              <Button
                appearance="secondary"
                size="small"
                onClick={() => void exchangeQuery.refetch()}
              >
                Повторить загрузку
              </Button>
            )}
          </MessageBarBody>
        </MessageBar>
      )}
      {exchangeQuery.data && (
        <SemanticExchangeContent
          exchange={exchangeQuery.data}
          stage={selectedStage}
        />
      )}
    </div>
  </section>
  );
};

export const PushQualityRowWorkspace: React.FC<Props> = ({
  runId,
  rowId,
  rowEvaluationId,
}) => {
  const { navigate } = useRouter();
  const queryClient = useQueryClient();
  const [reason, setReason] = useState('');
  const [sameDialogOpen, setSameDialogOpen] = useState(false);
  const [sameReason, setSameReason] = useState('');
  const [sameCachePolicy, setSameCachePolicy] =
    useState<PushSemanticCachePolicy | null>(null);
  const [editDrawerOpen, setEditDrawerOpen] = useState(false);
  const [editTitle, setEditTitle] = useState('');
  const [editDescription, setEditDescription] = useState('');
  const [editReason, setEditReason] = useState('');
  const [editCachePolicy, setEditCachePolicy] =
    useState<PushSemanticCachePolicy | null>(null);
  const [correctedRunDialogOpen, setCorrectedRunDialogOpen] =
    useState(false);
  const [correctedRunReason, setCorrectedRunReason] = useState('');
  const [hasPendingCommand, setHasPendingCommand] = useState(false);
  const [createdExport, setCreatedExport] = useState<Awaited<
    ReturnType<typeof createCorrectedPushExport>
  > | null>(null);
  const [selectedSection, setSelectedSection] = useState<RowDetailSection>(
    () => rowDetailSectionFromHash(window.location.hash),
  );
  const pendingRecoveryScope = useRef<string | null>(null);
  const queryKey = pushQualityKeys.row(runId, rowId, rowEvaluationId);
  const detailQuery = useQuery({
    queryKey,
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
  const reviewMutation = useMutation({
    mutationFn: async ({
      detail,
      actionCode,
      findingId,
      reviewReason,
    }: {
      detail: PushRowDetail;
      actionCode: PushReviewAction;
      findingId: string | null;
      reviewReason: string;
    }) => {
      const run = await queryClient.ensureQueryData({
        queryKey: pushQualityKeys.run(detail.runId),
        queryFn: () => getPushEvaluationStatus(detail.runId),
      });
      await reviewPushRow(
        detail,
        actionCode,
        reviewReason,
        findingId,
      );
      return { projectId: run.projectId };
    },
    onSuccess: async ({ projectId }, variables) => {
      setReason('');
      await invalidatePushQualityMutation(queryClient, {
        type: 'ROW_REVIEWED',
        projectId,
        runId: variables.detail.runId,
        rowId: variables.detail.rowId,
      });
    },
  });
  const detail = detailQuery.data;
  const pendingReviewActionCode = reviewMutation.isPending
    ? reviewMutation.variables?.actionCode ?? null
    : null;
  const pendingReviewFindingId = reviewMutation.isPending
    ? reviewMutation.variables?.findingId ?? null
    : null;
  const correctedExportOperation = useIdempotentOperation(
    'corrected-export',
    [
      detail?.runId ?? runId,
      detail?.rowEvaluationId ?? rowEvaluationId ?? EMPTY_SCOPE_ID,
    ],
  );
  const runStatusQuery = useQuery({
    queryKey: pushQualityKeys.run(detail?.runId),
    queryFn: () => getPushEvaluationStatus(detail?.runId ?? ''),
    enabled: Boolean(detail),
    retry: false,
    ...pushIdentityQuery,
  });
  const evaluatorProjectIdRef = useRef('');
  if (runStatusQuery.data?.projectId) {
    evaluatorProjectIdRef.current = runStatusQuery.data.projectId;
  }
  const selectedRevision = detail?.revisionHistory.find(
    (revision) => revision.rowEvaluationId === detail.rowEvaluationId,
  );
  const parentEvaluationId = detail?.trigger === 'EDITED_CONTENT'
    && detail.evaluationStatus === 'COMPLETED'
    ? selectedRevision?.parentRowEvaluationId ?? null
    : null;
  const parentDetailQuery = useQuery({
    queryKey: pushQualityKeys.row(
      runId,
      rowId,
      parentEvaluationId ?? 'parent-unselected',
    ),
    queryFn: () => {
      if (!parentEvaluationId) {
        throw new Error('Не выбрана родительская оценка строки');
      }
      return getPushRowDetail(runId, rowId, parentEvaluationId);
    },
    enabled: Boolean(parentEvaluationId),
    ...pushIdentityQuery,
  });
  const evaluationMutation = useMutation({
    mutationFn: ({
      source,
      request,
    }: {
      source: PushRowDetail;
      request: PushRowEvaluationRequest;
    }) => fingerprintPushRowEvaluationRequest(request).then(
      (requestFingerprint) => {
        const pending = ensurePendingPushRowCommand({
          runId: source.runId,
          rowId: source.rowId,
          sourceRowEvaluationId: source.rowEvaluationId,
          sourceEtag: source.etag,
          mode: request.mode,
          semanticCachePolicy: request.semanticCachePolicy,
          requestFingerprint,
        }, idempotencyKey);
        setHasPendingCommand(true);
        return createPushRowEvaluation(
          source,
          request,
          pending.idempotencyKey,
        );
      },
    ),
    onSuccess: (created, variables) => {
      markPendingPushRowCommandCreated(
        variables.source.runId,
        variables.source.rowId,
        created,
      );
      setHasPendingCommand(true);
      setSameDialogOpen(false);
      setEditDrawerOpen(false);
      navigate(
        `/ai-agent-testing/push-quality/${
          encodeURIComponent(created.sourceRunId)
        }/rows/${encodeURIComponent(created.sourceRowId)}/evaluations/${
          encodeURIComponent(created.rowEvaluationId)
        }`,
      );
    },
  });
  const retryEvaluationMutation = useMutation({
    mutationFn: async (source: PushRowDetail) => {
      const run = await queryClient.ensureQueryData({
        queryKey: pushQualityKeys.run(source.runId),
        queryFn: () => getPushEvaluationStatus(source.runId),
      });
      await retryPushRowEvaluation(
        source,
        ensurePendingPushRowRetryKey(
          source.runId,
          source.rowId,
          source.rowEvaluationId,
          idempotencyKey,
        ),
      );
      return { projectId: run.projectId };
    },
    onSuccess: async ({ projectId }, source) => {
      clearPendingPushRowRetryKey(
        source.runId,
        source.rowId,
        source.rowEvaluationId,
      );
      await invalidatePushQualityMutation(queryClient, {
        type: 'ROW_CHANGED',
        projectId,
        runId: source.runId,
        rowId: source.rowId,
      });
    },
  });
  const correctedRunMutation = useMutation({
    mutationFn: async ({
      source,
      parentDecisionVersion,
      commandReason,
    }: {
      source: PushRowDetail;
      parentDecisionVersion: number;
      commandReason: string;
    }) => {
      const requestFingerprint = await fingerprintPushCorrectedRunRequest(
        source.rowEvaluationId,
        parentDecisionVersion,
        commandReason,
      );
      const key = ensurePendingCorrectedRunKey(
        source.runId,
        source.rowId,
        source.rowEvaluationId,
        parentDecisionVersion,
        requestFingerprint,
        idempotencyKey,
      );
      return createCorrectedPushRun(
        source,
        parentDecisionVersion,
        commandReason,
        key,
      );
    },
    onSuccess: (created, variables) => {
      clearPendingCorrectedRunKey(
        variables.source.runId,
        variables.source.rowId,
        variables.source.rowEvaluationId,
      );
      setCorrectedRunDialogOpen(false);
      setCorrectedRunReason('');
      navigate(
        `/ai-agent-testing/push-quality/${encodeURIComponent(created.runId)}`,
      );
    },
  });

  useEffect(() => {
    if (!detail) return;
    const pending = loadPendingPushRowCommand(detail.runId, detail.rowId);
    if (!pending) {
      setHasPendingCommand(false);
      return;
    }
    const currentRevision = detail.revisionHistory.find(
      (revision) => revision.rowEvaluationId === detail.rowEvaluationId,
    );
    const isCreatedRevision = (
      pending.createdRowEvaluationId === detail.rowEvaluationId
      || (
        detail.rowEvaluationId !== pending.sourceRowEvaluationId
        && currentRevision?.parentRowEvaluationId
          === pending.sourceRowEvaluationId
      )
    );
    if (isCreatedRevision
      && TERMINAL_ROW_STATUSES.has(detail.evaluationStatus)) {
      clearPendingPushRowCommand(detail.runId, detail.rowId);
      setHasPendingCommand(false);
      return;
    }
    setHasPendingCommand(true);
    if (isCreatedRevision) return;
    const recoveryScope = [
      pending.idempotencyKey,
      pending.createdAt,
      pending.createdRowEvaluationId ?? 'unacknowledged',
    ].join(':');
    if (pendingRecoveryScope.current === recoveryScope) return;
    pendingRecoveryScope.current = recoveryScope;
    if (pending.createdRowEvaluationId) {
      navigate(
        `/ai-agent-testing/push-quality/${
          encodeURIComponent(detail.runId)
        }/rows/${encodeURIComponent(detail.rowId)}/evaluations/${
          encodeURIComponent(pending.createdRowEvaluationId)
        }`,
      );
      return;
    }
    if (pending.sourceRowEvaluationId !== detail.rowEvaluationId
      || pending.sourceEtag !== detail.etag) {
      return;
    }
    void detailQuery.refetch();
  }, [detail?.etag, detail?.evaluationStatus, detail?.rowEvaluationId]);

  const exportStatusQuery = useQuery({
    queryKey: pushQualityKeys.correctedExport(
      detail?.runId ?? runId,
      createdExport?.exportId,
    ),
    queryFn: () => {
      if (!detail || !createdExport) {
        throw new Error('Выгрузка исправленной версии не создана');
      }
      return getPushExportStatus(detail.runId, createdExport.exportId);
    },
    enabled: Boolean(detail && createdExport),
    refetchInterval: (query) => {
      const status = query.state.data?.status ?? createdExport?.status;
      return status && ['COMPLETED', 'FAILED', 'EXPIRED'].includes(status)
        ? false
        : 1500;
    },
    ...pushIdentityQuery,
  });
  const correctedExportMutation = useMutation({
    mutationFn: async () => {
      if (!detail) throw new Error('Карточка строки не загружена');
      const operation = await correctedExportOperation.prepare({
        format: 'CORRECTED_CSV',
        selections: [{
          rowId: detail.rowId,
          rowEvaluationId: detail.rowEvaluationId,
        }],
      }, {
        runId: detail.runId,
        rowEvaluationId: detail.rowEvaluationId,
        contentHash: detail.contentHash,
      });
      return createCorrectedPushExport(detail, operation.idempotencyKey);
    },
    onSuccess: (created) => {
      correctedExportOperation.acknowledge();
      setCreatedExport(created);
    },
  });
  const exportStatus = exportStatusQuery.data?.status
    ?? createdExport?.status;
  useEffect(() => {
    if (exportStatus
      && ['COMPLETED', 'FAILED', 'EXPIRED', 'CANCELLED'].includes(
        exportStatus,
      )) {
      correctedExportOperation.complete();
    }
  }, [correctedExportOperation, exportStatus]);
  const downloadMutation = useMutation({
    mutationFn: () => {
      if (!detail || !createdExport) {
        throw new Error('Выгрузка исправленной версии ещё не готова');
      }
      return downloadPushExport(
        detail.runId,
        createdExport.exportId,
        createdExport.downloadToken,
      );
    },
    onSuccess: ({ blob, filename }) => savePushDownload(blob, filename),
  });
  const submitReview = (
    actionCode: PushReviewAction,
    findingId: string | null,
  ) => {
    if (!detail || !reason.trim()) return;
    reviewMutation.mutate({
      detail,
      actionCode,
      findingId,
      reviewReason: reason.trim(),
    });
  };
  const closeSameDialog = () => {
    if (evaluationMutation.isPending) return;
    if (detail) {
      clearPendingPushRowCommand(detail.runId, detail.rowId);
      setHasPendingCommand(false);
    }
    evaluationMutation.reset();
    setSameDialogOpen(false);
  };
  const closeEditDrawer = () => {
    if (evaluationMutation.isPending) return;
    if (detail) {
      clearPendingPushRowCommand(detail.runId, detail.rowId);
      setHasPendingCommand(false);
    }
    evaluationMutation.reset();
    setEditDrawerOpen(false);
  };
  const recoverCommand = () => {
    if (detail) {
      clearPendingPushRowCommand(detail.runId, detail.rowId);
      setHasPendingCommand(false);
    }
    evaluationMutation.reset();
    setSameDialogOpen(false);
    setEditDrawerOpen(false);
    void detailQuery.refetch();
  };
  const openSameDialog = () => {
    if (!detail) return;
    evaluationMutation.reset();
    setSameReason('');
    setSameCachePolicy(null);
    setSameDialogOpen(true);
  };
  const openEditDrawer = () => {
    if (!detail?.content) return;
    evaluationMutation.reset();
    setEditTitle(detail.content.title);
    setEditDescription(detail.content.description);
    setEditReason('');
    setEditCachePolicy(null);
    setEditDrawerOpen(true);
  };
  const submitSameEvaluation = () => {
    if (!detail || !sameCachePolicy || !sameReason.trim()) return;
    evaluationMutation.mutate({
      source: detail,
      request: {
        mode: 'SAME_CONTENT',
        semanticCachePolicy: sameCachePolicy,
        reason: sameReason.trim(),
      },
    });
  };
  const submitEditedEvaluation = () => {
    if (!detail?.content || !editCachePolicy || !editReason.trim()) return;
    if (editTitle === detail.content.title
      && editDescription === detail.content.description) {
      return;
    }
    evaluationMutation.mutate({
      source: detail,
      request: {
        mode: 'EDITED_CONTENT',
        title: editTitle,
        description: editDescription,
        semanticCachePolicy: editCachePolicy,
        reason: editReason.trim(),
      },
    });
  };
  const submitCorrectedRun = async () => {
    if (!detail || !correctedRunReason.trim()) return;
    const refreshedStatus = await runStatusQuery.refetch();
    const parentDecisionVersion = refreshedStatus.data?.decisionVersion;
    if (parentDecisionVersion == null) return;
    correctedRunMutation.mutate({
      source: detail,
      parentDecisionVersion,
      commandReason: correctedRunReason.trim(),
    });
  };
  const sameEvaluationReady = Boolean(
    sameCachePolicy && sameReason.trim(),
  );
  const editedContentChanged = Boolean(
    detail?.content
    && (
      editTitle !== detail.content.title
      || editDescription !== detail.content.description
    ),
  );
  const editedEvaluationReady = Boolean(
    editCachePolicy && editReason.trim() && editedContentChanged,
  );
  const correctedRunReady = Boolean(
    correctedRunReason.trim()
      && runStatusQuery.data?.decisionVersion != null,
  );
  const sameContentAction = detail
    ? action(detail, 'REEVALUATE_SAME_CONTENT')
    : undefined;
  const editContentAction = detail
    ? action(detail, 'EDIT_AND_REEVALUATE')
    : undefined;
  const correctedRunAction = detail
    ? action(detail, 'CREATE_CORRECTED_RUN')
    : undefined;
  const technicalRetryAction = detail
    ? action(detail, 'RETRY_TECHNICAL_FAILURE')
    : undefined;
  const hasEnabledReviewAction = detail
    ? [
      'ACCEPT_FINDING',
      'DISMISS_FINDING',
      'APPROVE_ROW',
      'BLOCK_ROW',
    ].some((code) => action(detail, code)?.enabled)
    : false;
  const hasRowReviewAction = detail
    ? ['APPROVE_ROW', 'BLOCK_ROW'].some(
      (code) => action(detail, code)?.enabled,
    )
    : false;
  const verdictPresentation = rowVerdictPresentation(detail);
  const showAutomaticVerdict = Boolean(
    detail && detail.systemVerdict !== detail.effectiveVerdict,
  );
  const primaryRevisionAction = detail?.evaluationStatus === 'FAILED'
    && technicalRetryAction?.enabled
    ? 'technical'
    : detail?.trigger === 'EDITED_CONTENT' && correctedRunAction?.enabled
      ? 'corrected-run'
      : ['BLOCK', 'BLOCKED', 'FAIL'].includes(
        (detail?.effectiveVerdict ?? '').toUpperCase(),
      ) && editContentAction?.enabled
        ? 'edit'
        : null;
  const secondaryRevisionActionCount = [
    sameContentAction?.enabled,
    editContentAction?.enabled && primaryRevisionAction !== 'edit',
    correctedRunAction?.enabled && primaryRevisionAction !== 'corrected-run',
  ].filter(Boolean).length;

  const selectRowDetailSection = useCallback((sectionId: string) => {
    const section = ROW_DETAIL_SECTIONS.find((item) => item.id === sectionId);
    if (!section) return;
    setSelectedSection(section.id);
    navigate(
      `${window.location.pathname}${window.location.search}#${section.panelId}`,
    );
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
    const syncSectionFromHash = () => {
      const nextSection = rowDetailSectionFromHash(window.location.hash);
      setSelectedSection(nextSection);
      if (!window.location.hash) return;
      const panelId = ROW_DETAIL_SECTIONS.find(
        (section) => section.id === nextSection,
      )?.panelId;
      window.requestAnimationFrame(() => {
        if (panelId) {
          const target = document.getElementById(panelId);
          if (target instanceof HTMLDetailsElement) target.open = true;
          target?.scrollIntoView?.({
            behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches
              ? 'auto'
              : 'smooth',
            block: 'start',
          });
        }
      });
    };
    syncSectionFromHash();
    window.addEventListener('hashchange', syncSectionFromHash);
    return () => window.removeEventListener('hashchange', syncSectionFromHash);
  }, [detail?.rowEvaluationId]);

  return (
    <PushQualitySectionShell
      activeSection="audits"
      layout="detail-first"
      title={detail
        ? `Строка #${detail.rowNumber} · ${detail.maskedUserId}`
        : 'Оценка push-сообщения'}
      projectId={runStatusQuery.data?.projectId ?? ''}
      breadcrumbFileName={
        runStatusQuery.data?.sourceFilename
        ?? (runStatusQuery.data?.sourceSha256
          ? `CSV · ${runStatusQuery.data.sourceSha256.slice(0, 12)}`
          : null)
      }
      breadcrumbFileHref={`/ai-agent-testing/push-quality/${encodeURIComponent(runId)}?view=overview`}
      onProjectChange={(nextProjectId) => navigate(
        `/ai-agent-testing/push-quality/audits${
          nextProjectId
            ? `?projectId=${encodeURIComponent(nextProjectId)}`
            : ''
        }`,
      )}
      actions={(
        <a
          className={styles.backLink}
          href={`/ai-agent-testing/push-quality/${encodeURIComponent(runId)}${
            runStatusQuery.data?.projectId
              ? `?projectId=${encodeURIComponent(
                runStatusQuery.data.projectId,
              )}`
              : ''
          }#push-quality-section-score`}
        >
          Вернуться к оценке файла
        </a>
      )}
      contextNavigation={{
        ariaLabel: 'Разделы строки аудита',
        selectedValue: selectedSection,
        items: [...ROW_DETAIL_SECTIONS],
        onSelect: selectRowDetailSection,
      }}
    >
      <div className={styles.page} data-push-quality-row-page>
      <div
        className={styles.body}
        role="region"
        aria-label="Детали строки аудита push-контента"
      >
        {detailQuery.isLoading && !detailQuery.isError && (
          <div className={styles.loading}>
            <Spinner size="large" label="Загружаем оценку строки" />
          </div>
        )}
        {detailQuery.isError && (
          <MessageBar intent="error">
            <MessageBarBody>
              <div className={styles.commandError}>
                <span>{errorText(detailQuery.error)}</span>
                <Button
                  appearance="secondary"
                  onClick={() => void detailQuery.refetch()}
                >
                  Повторить загрузку
                </Button>
              </div>
            </MessageBarBody>
          </MessageBar>
        )}

        {detail && (
          <>
            <section
              className={`${styles.verdictBand} ${styles.sectionAnchor}`}
              id="push-quality-row-section-overview"
              data-tone={verdictPresentation.tone}
              aria-labelledby="push-quality-row-verdict-title"
            >
              <div className={styles.verdictCopy}>
                <h2 id="push-quality-row-verdict-title">
                  {verdictPresentation.title}
                </h2>
                <p className={styles.verdictSummary}>
                  {verdictPresentation.summary}
                </p>
                <p className={styles.verdictNextStep}>
                  {verdictPresentation.nextStep}
                </p>
              </div>
              <dl className={styles.verdictMetrics}>
                <div>
                  <dt>Балл качества</dt>
                  <dd>
                    {detail.qualityScore == null
                      ? 'Не рассчитан'
                      : <>{detail.qualityScore}<span>/100</span></>}
                  </dd>
                </div>
                <div>
                  <dt>Максимальная критичность</dt>
                  <dd>
                    {detail.maxSeverity
                      ? pushMachineValueLabel(detail.maxSeverity)
                      : 'Не определена'}
                  </dd>
                </div>
                <div>
                  <dt>Статус ручной проверки</dt>
                  <dd>{pushMachineValueLabel(detail.reviewState)}</dd>
                </div>
              </dl>
            </section>

            {showAutomaticVerdict && (
              <p className={styles.automaticVerdict}>
                Автоматический вердикт: <strong>{
                  pushMachineValueLabel(detail.systemVerdict)
                }</strong>
              </p>
            )}

            {detail.sourceState === 'EXPIRED' && (
              <MessageBar intent="warning">
                <MessageBarBody>
                  Срок хранения исходника истёк: текст и предпросмотр удалены.
                  Замечания и разрешённая история аудита сохранены.
                </MessageBarBody>
              </MessageBar>
            )}

            {detail.content && detail.sourceState !== 'EXPIRED' && (
              <section
                className={`${styles.panel} ${styles.messagePanel}`}
                aria-labelledby="push-quality-row-content-title"
              >
                <div className={styles.panelHeading}>
                  <div>
                    <span>Оцениваемое сообщение</span>
                    <h2 id="push-quality-row-content-title">{detail.content.title}</h2>
                  </div>
                  <span>
                    {pushMachineValueLabel(detail.contentVisibility)}
                  </span>
                </div>
                <p className={styles.messageBody}>
                  {detail.content.description}
                </p>
              </section>
            )}

            <section
              className={`${styles.sectionStack} ${styles.sectionAnchor}`}
              id="push-quality-row-section-checks"
              aria-label="Результаты проверок"
            >
              <EvaluatorResultBreakdown
                detail={detail}
                onOpenEvaluator={(evaluatorCode) => navigate(
                  '/ai-agent-testing/push-quality/evaluators?'
                    + new URLSearchParams({
                      projectId: evaluatorProjectIdRef.current,
                      peek: evaluatorCode,
                    }).toString(),
                )}
              />
            </section>

            <section
              className={`${styles.panel} ${styles.sectionAnchor}`}
              id="push-quality-row-section-review"
              aria-labelledby="row-review-title"
            >
              <div className={styles.panelHeading}>
                <div>
                  <h2 id="row-review-title">
                    {detail.findings.length > 0
                      ? `Замечания по строке · ${detail.findings.length}`
                      : 'Решение по строке'}
                  </h2>
                </div>
              </div>
              {hasEnabledReviewAction && (
                <label className={styles.reasonField}>
                  <span>Обоснование решения</span>
                  <small id="row-review-reason-help">
                    Обязательно перед одобрением, блокировкой или изменением
                    статуса замечания.
                  </small>
                  <Textarea
                    className={styles.reviewReasonInput}
                    aria-label="Обоснование решения"
                    aria-describedby="row-review-reason-help"
                    value={reason}
                    maxLength={2000}
                    disabled={reviewMutation.isPending}
                    onChange={(event) => setReason(event.target.value)}
                    placeholder="Например: результат проверен по политике проекта"
                  />
                </label>
              )}
              {reviewMutation.isError && (
                <MessageBar intent="error">
                  <MessageBarBody>
                    {errorText(reviewMutation.error)}
                  </MessageBarBody>
                </MessageBar>
              )}
              {detail.findings.length > 0 && (
                <div className={styles.findingsList}>
                {detail.findings.map((finding) => (
                  <FindingCard
                    key={finding.id}
                    detail={detail}
                    finding={finding}
                    reasonReady={Boolean(reason.trim())}
                    pending={reviewMutation.isPending}
                    pendingActionCode={pendingReviewActionCode}
                    pendingFindingId={pendingReviewFindingId}
                    onReview={submitReview}
                  />
                ))}
                </div>
              )}

              {hasRowReviewAction && (
                <div className={styles.rowReviewActions}>
                {(['APPROVE_ROW', 'BLOCK_ROW'] as const).flatMap((code) => {
                  const allowed = action(detail, code);
                  if (!allowed?.enabled) return [];
                  const describedBy = [
                    !reason.trim() ? 'row-review-reason-help' : null,
                  ].filter(Boolean).join(' ') || undefined;
                  return [(
                    <div key={code} className={styles.reviewAction}>
                      <Button
                        appearance="secondary"
                        loading={reviewMutation.isPending
                          && pendingReviewActionCode === code
                          && pendingReviewFindingId == null}
                        disabled={!reason.trim()
                          || reviewMutation.isPending}
                        aria-label={reviewMutation.isPending
                          && pendingReviewActionCode === code
                          && pendingReviewFindingId == null
                          ? 'Сохраняем решение по строке'
                          : code === 'APPROVE_ROW'
                            ? 'Одобрить строку'
                            : 'Заблокировать строку'}
                        aria-describedby={describedBy}
                        onClick={() => submitReview(code, null)}
                      >
                        {code === 'APPROVE_ROW'
                          ? 'Одобрить строку'
                          : 'Заблокировать строку'}
                      </Button>
                    </div>
                  )];
                })}
                </div>
              )}
              {hasPendingCommand && (
                <MessageBar intent="warning">
                  <MessageBarBody>
                    Предыдущая команда могла не завершиться. Данные обновлены;
                    повторный ввод не создаст дубликат.
                  </MessageBarBody>
                </MessageBar>
              )}
              {retryEvaluationMutation.isError && (
                <CommandError
                  error={retryEvaluationMutation.error}
                  onRecover={() => {
                    retryEvaluationMutation.reset();
                    void detailQuery.refetch();
                  }}
                />
              )}
              {primaryRevisionAction === 'technical' && (
                <div className={styles.primaryAction}>
                  <Button
                    appearance="primary"
                    disabled={retryEvaluationMutation.isPending}
                    onClick={() => retryEvaluationMutation.mutate(detail)}
                  >
                    {retryEvaluationMutation.isPending
                      ? 'Повторяем технический этап…'
                      : 'Повторить технический этап'}
                  </Button>
                </div>
              )}
              {primaryRevisionAction === 'edit' && (
                <div className={styles.primaryAction}>
                  <Button
                    appearance="primary"
                    disabled={evaluationMutation.isPending}
                    onClick={openEditDrawer}
                  >
                    Изменить текст и оценить новую версию
                  </Button>
                </div>
              )}
              {primaryRevisionAction === 'corrected-run' && (
                <div className={styles.primaryAction}>
                  <Button
                    appearance="primary"
                    disabled={runStatusQuery.isLoading
                      || correctedRunMutation.isPending}
                    onClick={() => {
                      correctedRunMutation.reset();
                      setCorrectedRunReason('');
                      void runStatusQuery.refetch();
                      setCorrectedRunDialogOpen(true);
                    }}
                  >
                    Проверить весь файл с этой версией
                  </Button>
                </div>
              )}
              {secondaryRevisionActionCount > 0 && (
                <details className={styles.secondaryActions}>
                  <summary>Другие действия с версией</summary>
                  <p className={styles.sectionNote}>
                    Эти действия создают новую версию строки, не меняя
                    исходный файл.
                  </p>
                  <div className={styles.revisionActions}>
                    {sameContentAction?.enabled && (
                      <Button
                        appearance="secondary"
                        disabled={evaluationMutation.isPending}
                        onClick={openSameDialog}
                      >
                        Повторно оценить тот же текст
                      </Button>
                    )}
                    {editContentAction?.enabled
                      && primaryRevisionAction !== 'edit' && (
                      <Button
                        appearance="secondary"
                        disabled={!detail.content || evaluationMutation.isPending}
                        onClick={openEditDrawer}
                      >
                        Изменить текст и оценить новую версию
                      </Button>
                    )}
                    {correctedRunAction?.enabled
                      && primaryRevisionAction !== 'corrected-run' && (
                      <Button
                        appearance="secondary"
                        disabled={runStatusQuery.isLoading
                          || correctedRunMutation.isPending}
                        onClick={() => {
                          correctedRunMutation.reset();
                          setCorrectedRunReason('');
                          void runStatusQuery.refetch();
                          setCorrectedRunDialogOpen(true);
                        }}
                      >
                        Проверить весь файл с этой версией
                      </Button>
                    )}
                  </div>
                </details>
              )}
              {detail.allowedActions.some((allowed) => !allowed.enabled) && (
                <details className={styles.secondaryActions}>
                  <summary>Почему другие действия недоступны</summary>
                  <ul className={styles.actionPolicyList}>
                    {detail.allowedActions.filter((allowed) => (
                      !allowed.enabled
                    )).map((allowed) => (
                      <li key={allowed.code}>
                        <code>{allowed.code}</code>
                        <span>{reasonText(allowed.disabledReason)}</span>
                      </li>
                    ))}
                  </ul>
                </details>
              )}
            </section>

            {parentEvaluationId && (
              <section
                className={`${styles.panel} ${styles.quietPanel}`}
                aria-labelledby="parent-comparison-title"
              >
                <div className={styles.panelHeading}>
                  <div>
                    <span>Неизменяемая связь с исходной версией</span>
                    <h2 id="parent-comparison-title">
                      Исходная и исправленная копия
                    </h2>
                  </div>
                  <a
                    href={`/ai-agent-testing/push-quality/${
                      encodeURIComponent(runId)
                    }/rows/${encodeURIComponent(rowId)}/evaluations/${
                      encodeURIComponent(parentEvaluationId)
                    }`}
                  >
                    Открыть исходную версию
                  </a>
                </div>
                {parentDetailQuery.isLoading && (
                  <Spinner size="small" label="Загружаем исходную версию" />
                )}
                {parentDetailQuery.isError && (
                  <MessageBar intent="warning">
                    <MessageBarBody>
                      Исходная версия временно недоступна: {
                        errorText(parentDetailQuery.error)
                      }
                    </MessageBarBody>
                  </MessageBar>
                )}
                {parentDetailQuery.data && (
                  <>
                    <div className={styles.contentComparison}>
                      <article>
                        <span>
                          Исходная версия № {
                            parentDetailQuery.data.revisionNumber
                          }
                        </span>
                        <h3>
                          {parentDetailQuery.data.content?.title
                            ?? 'Текст недоступен'}
                        </h3>
                        <p>
                          {parentDetailQuery.data.content?.description
                            ?? pushMachineValueLabel(
                              parentDetailQuery.data.contentVisibility,
                            )}
                        </p>
                      </article>
                      <article>
                        <span>Исправленная версия № {detail.revisionNumber}</span>
                        <h3
                          data-changed={
                            parentDetailQuery.data.content?.title
                              !== detail.content?.title
                          }
                        >
                          {detail.content?.title ?? 'Текст недоступен'}
                        </h3>
                        <p
                          data-changed={
                            parentDetailQuery.data.content?.description
                              !== detail.content?.description
                          }
                        >
                          {detail.content?.description
                            ?? pushMachineValueLabel(
                              detail.contentVisibility,
                            )}
                        </p>
                      </article>
                    </div>
                    <dl className={styles.comparisonDelta}>
                      <div>
                        <dt>Изменение вердикта</dt>
                        <dd>
                          {pushMachineValueLabel(
                            parentDetailQuery.data.effectiveVerdict,
                          )}
                          {' → '}
                          {pushMachineValueLabel(detail.effectiveVerdict)}
                        </dd>
                      </div>
                      <div>
                        <dt>Изменение оценки</dt>
                        <dd>
                          {parentDetailQuery.data.qualityScore == null
                            || detail.qualityScore == null
                            ? 'Нет данных'
                            : (() => {
                              const delta = detail.qualityScore
                                - parentDetailQuery.data.qualityScore;
                              return `${delta >= 0 ? '+' : ''}${delta}`;
                            })()}
                        </dd>
                      </div>
                      <div>
                        <dt>Хеш содержимого</dt>
                        <dd>
                          <code>
                            {shortFingerprint(
                              parentDetailQuery.data.contentHash,
                            )}
                          </code>
                          {' → '}
                          <code>{shortFingerprint(detail.contentHash)}</code>
                        </dd>
                      </div>
                    </dl>
                  </>
                )}
              </section>
            )}

            {detail.trigger === 'EDITED_CONTENT' && (
              <section className={styles.panel}>
              <div className={styles.panelHeading}>
                <div>
                  <span>Без изменения исходной партии</span>
                  <h2>Исправленный CSV</h2>
                </div>
                {(exportStatusQuery.data?.status
                  ?? createdExport?.status) && (
                  <strong>
                    {pushMachineValueLabel(
                      exportStatusQuery.data?.status
                        ?? createdExport?.status,
                    )}
                  </strong>
                )}
              </div>
              {detail.trigger === 'EDITED_CONTENT'
                && detail.evaluationStatus !== 'COMPLETED' && (
                  <p className={styles.empty}>
                    Дождитесь завершения оценки исправленной версии.
                  </p>
                )}
              {detail.trigger === 'EDITED_CONTENT'
                && detail.sourceState === 'EXPIRED' && (
                <p className={styles.empty}>
                  Срок хранения исходника истёк: защищённое содержимое уже
                  недоступно для экспорта.
                  </p>
                )}
              {(correctedExportMutation.isError
                || exportStatusQuery.isError
                || downloadMutation.isError) && (
                <MessageBar intent="error">
                  <MessageBarBody>
                    {errorText(
                      correctedExportMutation.error
                        ?? exportStatusQuery.error
                        ?? downloadMutation.error,
                    )}
                  </MessageBarBody>
                </MessageBar>
              )}
              <div className={styles.inlineActions}>
                <Button
                  appearance="secondary"
                  disabled={detail.trigger !== 'EDITED_CONTENT'
                    || detail.evaluationStatus !== 'COMPLETED'
                    || detail.sourceState === 'EXPIRED'
                    || correctedExportMutation.isPending}
                  onClick={() => correctedExportMutation.mutate()}
                >
                  Подготовить исправленный CSV
                </Button>
                <Button
                  appearance="primary"
                  disabled={(exportStatusQuery.data?.status
                    ?? createdExport?.status) !== 'COMPLETED'
                    || downloadMutation.isPending}
                  onClick={() => downloadMutation.mutate()}
                >
                  Скачать исправленный CSV
                </Button>
              </div>
              </section>
            )}

            <section
              className={`${styles.panel} ${styles.quietPanel} ${styles.sectionAnchor}`}
              id="push-quality-row-section-versions"
            >
              <div className={styles.panelHeading}>
                <div>
                  <span>Неизменяемая история</span>
                  <h2>Версии</h2>
                </div>
              </div>
              <ol className={styles.revisions}>
                {detail.revisionHistory.map((revision) => (
                  <li
                    key={revision.rowEvaluationId}
                    data-current={
                      revision.rowEvaluationId === detail.rowEvaluationId
                    }
                  >
                    <div>
                      <strong>
                        Версия № {revision.revisionNumber}
                        {' · '}{pushMachineValueLabel(revision.trigger)}
                      </strong>
                      <span>
                        {pushMachineValueLabel(revision.status)}
                        {' · '}
                        {pushMachineValueLabel(revision.effectiveVerdict)}
                        {' · оценка '}
                        {revision.qualityScore ?? 'нет данных'}
                      </span>
                    </div>
                    <a
                      href={`/ai-agent-testing/push-quality/${
                        encodeURIComponent(runId)
                      }/rows/${encodeURIComponent(rowId)}/evaluations/${
                        encodeURIComponent(revision.rowEvaluationId)
                      }`}
                    >
                      {revision.rowEvaluationId === detail.rowEvaluationId
                        ? 'Текущая'
                        : 'Открыть'}
                    </a>
                  </li>
                ))}
              </ol>
            </section>

            <details
              className={`${styles.panel} ${styles.quietPanel} ${styles.technicalDisclosure} ${styles.sectionAnchor}`}
              id="llm-exchanges"
              open
            >
              <summary>Технические данные оценки</summary>
              <div className={styles.technicalStack}>
                <SemanticProvenance detail={detail} />
                <details>
                  <summary>Показатели и политика действий</summary>
                  <pre>{jsonText(detail.displayMetrics)}</pre>
                  <ul className={styles.actionPolicyList}>
                    {detail.allowedActions.map((allowed) => (
                      <li key={allowed.code}>
                        <code>{allowed.code}</code>
                        <span>
                          {allowed.enabled
                            ? 'доступно'
                            : allowed.disabledReason
                              ? reasonText(allowed.disabledReason)
                              : 'недоступно'}
                          {!allowed.enabled && allowed.disabledReason && (
                            <code>{allowed.disabledReason}</code>
                          )}
                        </span>
                      </li>
                    ))}
                  </ul>
                </details>
                <div className={styles.twoColumns}>
                  <article className={styles.technicalSection}>
                    <div className={styles.panelHeading}>
                      <h2>Измерения</h2>
                    </div>
                    <pre>{jsonText(detail.dimensions)}</pre>
                  </article>
                  <article className={styles.technicalSection}>
                    <div className={styles.panelHeading}>
                      <h2>Корпус</h2>
                    </div>
                    <dl className={styles.definitionList}>
                      <div>
                        <dt>Статус</dt>
                        <dd>{pushMachineValueLabel(detail.corpus.status)}</dd>
                      </div>
                      <div>
                        <dt>Дубликат</dt>
                        <dd>{detail.corpus.duplicateType
                          ? pushMachineValueLabel(detail.corpus.duplicateType)
                          : 'нет'}</dd>
                      </div>
                      <div>
                        <dt>Кластер</dt>
                        <dd>{detail.corpus.clusterId == null
                          ? 'нет'
                          : `${detail.corpus.clusterId} · ${detail.corpus.clusterSize}`}</dd>
                      </div>
                      <div>
                        <dt>Семантический дубликат</dt>
                        <dd data-semantic-near-duplicate={
                          detail.corpus.semanticNearDuplicate
                        }>
                          {detail.corpus.semanticNearDuplicate ? 'да' : 'нет'}
                        </dd>
                      </div>
                    </dl>
                  </article>
                </div>
                <details>
                  <summary>Происхождение и версии</summary>
                  <dl className={styles.definitionList}>
                    <div>
                      <dt>Профиль / правила</dt>
                      <dd>{detail.lineage.profileVersion ?? 'Нет данных'}
                        {' / '}{detail.lineage.ruleVersion ?? 'Нет данных'}</dd>
                    </div>
                    <div>
                      <dt>Промпт / рубрика</dt>
                      <dd>{detail.lineage.promptVersion ?? 'Нет данных'}
                        {' / '}{detail.lineage.rubricVersion ?? 'Нет данных'}</dd>
                    </div>
                    <div>
                      <dt>Отпечаток модели</dt>
                      <dd>{detail.lineage.modelFingerprint ?? 'Нет данных'}</dd>
                    </div>
                    <div>
                      <dt>Оценено</dt>
                      <dd>{formatPushDateTime(detail.lineage.evaluatedAt)}</dd>
                    </div>
                    <div>
                      <dt>Маркер версии данных</dt>
                      <dd><code>{detail.etag}</code></dd>
                    </div>
                  </dl>
                </details>
              </div>
            </details>
          </>
        )}
      </div>
      <AppDialog
        open={correctedRunDialogOpen}
        onOpenChange={(open) => {
          if (!open && !correctedRunMutation.isPending) {
            setCorrectedRunDialogOpen(false);
          }
        }}
        title="Проверить весь файл с этой версией"
        width={720}
        actions={(
          <>
            <Button
              appearance="secondary"
              disabled={correctedRunMutation.isPending}
              onClick={() => setCorrectedRunDialogOpen(false)}
            >
              Отмена
            </Button>
            <Button
              appearance="primary"
              type="submit"
              form="push-corrected-run"
              disabled={!correctedRunReady
                || correctedRunMutation.isPending}
            >
              {correctedRunMutation.isPending
                ? 'Создаём запуск и проверяем файл…'
                : 'Создать запуск и проверить файл'}
            </Button>
          </>
        )}
      >
        <form
          id="push-corrected-run"
          className={styles.commandForm}
          onSubmit={(event) => {
            event.preventDefault();
            void submitCorrectedRun();
          }}
        >
          <MessageBar intent="info">
            <MessageBarBody>
              В новом запуске выбранная версия заменит только эту строку.
              Исходный запуск, CSV, вердикт и показатели не изменятся.
            </MessageBarBody>
          </MessageBar>
          <label className={styles.reasonField}>
            <span>Причина создания исправленного запуска</span>
            <textarea
              aria-label="Причина создания исправленного запуска"
              value={correctedRunReason}
              maxLength={500}
              disabled={correctedRunMutation.isPending}
              placeholder="Например: исправление готово к проверке всего файла"
              onChange={(event) => setCorrectedRunReason(
                event.target.value,
              )}
            />
          </label>
          {runStatusQuery.isError && (
            <MessageBar intent="error">
              <MessageBarBody>
                Не удалось зафиксировать версию решения родительского
                запуска.
              </MessageBarBody>
            </MessageBar>
          )}
          {correctedRunMutation.isError && (
            <CommandError
              error={correctedRunMutation.error}
              onRecover={() => {
                if (detail) {
                  clearPendingCorrectedRunKey(
                    detail.runId,
                    detail.rowId,
                    detail.rowEvaluationId,
                  );
                }
                correctedRunMutation.reset();
                void runStatusQuery.refetch();
              }}
            />
          )}
        </form>
      </AppDialog>

      <AppDialog
        open={sameDialogOpen}
        onOpenChange={(open) => {
          if (!open) closeSameDialog();
        }}
        title="Повторно оценить тот же текст"
        width={720}
        actions={(
          <>
            <Button
              appearance="secondary"
              disabled={evaluationMutation.isPending}
              onClick={closeSameDialog}
            >
              Отмена
            </Button>
            <Button
              appearance="primary"
              type="submit"
              form="push-same-content-evaluation"
              disabled={!sameEvaluationReady
                || evaluationMutation.isPending}
            >
              {evaluationMutation.isPending
                ? 'Создаём версию…'
                : 'Повторно оценить текст'}
            </Button>
          </>
        )}
      >
        <form
          id="push-same-content-evaluation"
          className={styles.commandForm}
          onSubmit={(event) => {
            event.preventDefault();
            submitSameEvaluation();
          }}
        >
          <MessageBar intent="info">
            <MessageBarBody>
              Детерминированные правила выполнятся заново. Профиль, правила,
              рубрика и исходный файл останутся прежними. В журнале аудита
              сохранится только цифровой отпечаток причины, а не её текст.
            </MessageBarBody>
          </MessageBar>
          <CachePolicySelector
            name="same-content-cache-policy"
            value={sameCachePolicy}
            disabled={evaluationMutation.isPending}
            onChange={setSameCachePolicy}
          />
          <label className={styles.reasonField}>
            <span>Причина повторной оценки</span>
            <textarea
              aria-label="Причина повторной оценки"
              value={sameReason}
              maxLength={500}
              disabled={evaluationMutation.isPending}
              placeholder="Например: проверить после обновления правил"
              onChange={(event) => setSameReason(event.target.value)}
            />
          </label>
          {evaluationMutation.isError && (
            <CommandError
              error={evaluationMutation.error}
              onRecover={recoverCommand}
            />
          )}
        </form>
      </AppDialog>

      <AppDetailsDrawer
        open={editDrawerOpen}
        onOpenChange={(open) => {
          if (!open) closeEditDrawer();
        }}
        title="Изменить текст и оценить новую версию"
        size="large"
        ariaLabel="Редактирование копии push-сообщения"
        actions={(
          <>
            <Button
              appearance="secondary"
              disabled={evaluationMutation.isPending}
              onClick={closeEditDrawer}
            >
              Отмена
            </Button>
            <Button
              appearance="primary"
              type="submit"
              form="push-edited-content-evaluation"
              disabled={!editedEvaluationReady
                || evaluationMutation.isPending}
            >
              {evaluationMutation.isPending
                ? 'Создаём версию…'
                : 'Оценить изменённый текст'}
            </Button>
          </>
        )}
      >
        <form
          id="push-edited-content-evaluation"
          className={styles.commandForm}
          onSubmit={(event) => {
            event.preventDefault();
            submitEditedEvaluation();
          }}
        >
          <MessageBar intent="warning">
            <MessageBarBody>
              Поля заполнены текстом текущей версии. Рекомендации не
              применяются автоматически; исходный CSV и предыдущая версия не
              изменятся. В журнале аудита сохранится только цифровой отпечаток
              причины.
            </MessageBarBody>
          </MessageBar>
          <label className={styles.editField}>
            <span>Заголовок</span>
            <textarea
              aria-label="Заголовок исправленной копии"
              value={editTitle}
              maxLength={10_000}
              disabled={evaluationMutation.isPending}
              onChange={(event) => setEditTitle(event.target.value)}
            />
          </label>
          <label className={styles.editField}>
            <span>Описание</span>
            <textarea
              aria-label="Описание исправленной копии"
              value={editDescription}
              maxLength={20_000}
              disabled={evaluationMutation.isPending}
              onChange={(event) => setEditDescription(event.target.value)}
            />
          </label>
          {!editedContentChanged && (
            <p className={styles.editHint}>
              Измените заголовок или описание: оценка того же текста
              запускается отдельным действием.
            </p>
          )}
          <CachePolicySelector
            name="edited-content-cache-policy"
            value={editCachePolicy}
            disabled={evaluationMutation.isPending}
            onChange={setEditCachePolicy}
          />
          <label className={styles.reasonField}>
            <span>Причина изменения</span>
            <textarea
              aria-label="Причина изменения копии"
              value={editReason}
              maxLength={500}
              disabled={evaluationMutation.isPending}
              placeholder="Что исправлено и почему"
              onChange={(event) => setEditReason(event.target.value)}
            />
          </label>
          {evaluationMutation.isError && (
            <CommandError
              error={evaluationMutation.error}
              onRecover={recoverCommand}
            />
          )}
        </form>
      </AppDetailsDrawer>
      </div>
    </PushQualitySectionShell>
  );
};
