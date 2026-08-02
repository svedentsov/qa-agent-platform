import {
  Button,
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import {
  useMutation,
  useQuery,
  useQueryClient,
} from '@tanstack/react-query';
import React, { useEffect, useRef, useState } from 'react';
import { ApiError } from '../../api';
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
import { PushDevicePreview } from './PushDevicePreview';
import type { PushSemanticExchange } from './pushQualityApiContract.generated';
import { savePushDownload } from './pushQualityDownloads';
import {
  formatPushDateTime,
  formatPushReliability,
} from './pushQualityFormatting';
import type {
  PushAllowedAction,
  PushFindingDetail,
  PushProfileEvaluationResult,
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
  value ? `${pushReasonLabel(value)} (${value})` : 'Причина не указана'
);

const traceStateText = (state: string): string => ({
  AVAILABLE: 'Доступно',
  NOT_PRODUCED: 'Не было сформировано',
  EXPIRED: 'Срок хранения истёк',
  UNAVAILABLE: 'Недоступно',
}[state] ?? pushMachineValueLabel(state));

const PROFILE_EVALUATION_LABELS: Record<string, {
  title: string;
  description: string;
}> = {
  claims: {
    title: 'Факты и обещания',
    description: 'Неподтверждённые утверждения и обещания',
  },
  language: {
    title: 'Ясность и язык',
    description: 'Понятность, естественность и связь заголовка с текстом',
  },
  tone: {
    title: 'Давление и срочность',
    description: 'Манипуляции, искусственная срочность и навязчивость',
  },
  verification: {
    title: 'Подтверждение замечаний',
    description: 'Насколько полно перепроверены найденные проблемы',
  },
  remediation: {
    title: 'Рекомендации',
    description: 'Наличие безопасного и применимого способа исправления',
  },
};

const PROFILE_EVALUATION_EXPLANATIONS: Record<string, string> = {
  NO_VERIFIED_DEFECTS: 'Подтверждённых проблем не найдено.',
  VERIFIED_DEFECTS_REDUCED_SCORE:
    'Подтверждённые проблемы снизили оценку этой проверки.',
  MODEL_ABSTAINED:
    'Модель не смогла дать надёжный результат; проверка не включена в итог.',
  PROMPT_BINDING_MISMATCH:
    'Использованный промпт не совпал с профилем; результат исключён.',
  NO_CANDIDATES_TO_VERIFY:
    'Проблем для дополнительного подтверждения не найдено.',
  ALL_CANDIDATES_VERIFIED: 'Все найденные проблемы были перепроверены.',
  VERIFIER_ABSTAINED_FOR_SOME_CANDIDATES:
    'По части найденных проблем модель не дала надёжного ответа.',
  NO_ACCEPTED_FINDINGS_TO_REMEDIATE:
    'Подтверждённых проблем, для которых нужен совет, нет.',
  SAFE_REMEDIATION_AVAILABLE:
    'Для подтверждённых проблем подготовлены безопасные рекомендации.',
};

const PROFILE_EVALUATION_FORMULAS: Record<string, string> = {
  VERIFIED_FINDING_PENALTY_V1:
    '100 минус штрафы за подтверждённые проблемы',
  VERIFIER_TERMINAL_COVERAGE_V1:
    'Доля проблем, по которым удалось завершить перепроверку',
  SAFE_REMEDIATION_COVERAGE_V1:
    'Доля проблем с безопасной и применимой рекомендацией',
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

const profileEvaluationResults = (
  displayMetrics: Record<string, unknown>,
): PushProfileEvaluationResult[] => {
  const raw = displayMetrics.profileEvaluations;
  if (!Array.isArray(raw)) return [];
  return raw.flatMap((value): PushProfileEvaluationResult[] => {
    const item = metricRecord(value);
    if (!item) return [];
    const code = metricText(item.code);
    const taskType = metricText(item.taskType);
    const status = metricText(item.status);
    const configuredWeight = metricNumber(item.configuredWeightPercent);
    const effectiveWeight = metricNumber(item.effectiveWeightPercent);
    const formulaCode = metricText(item.formulaCode);
    const explanationCode = metricText(item.explanationCode);
    const expectedPromptVersion = metricText(item.expectedPromptVersion);
    const expectedPromptDigest = metricText(item.expectedPromptDigest);
    const bindingStatus = metricText(item.promptBindingStatus);
    if (!code || !taskType || !status
      || configuredWeight == null
      || !formulaCode || !explanationCode
      || !expectedPromptVersion || !expectedPromptDigest
      || !bindingStatus) return [];
    if (!['CALCULATED', 'NOT_APPLICABLE', 'UNAVAILABLE'].includes(status)
      || !['MATCH', 'MISMATCH', 'NOT_CALLED'].includes(bindingStatus)) {
      return [];
    }
    if (status === 'CALCULATED' && effectiveWeight == null) return [];
    return [{
      code,
      taskType,
      status: status as PushProfileEvaluationResult['status'],
      score: metricNumber(item.score),
      configuredWeightPercent: configuredWeight,
      effectiveWeightPercent: effectiveWeight,
      contribution: metricNumber(item.contribution),
      acceptedFindingCount: metricNumber(item.acceptedFindingCount) ?? 0,
      candidateCount: metricNumber(item.candidateCount) ?? 0,
      formulaCode,
      explanationCode,
      expectedPromptVersion,
      expectedPromptDigest,
      actualPromptVersion: metricText(item.actualPromptVersion),
      actualPromptDigest: metricText(item.actualPromptDigest),
      promptBindingStatus:
        bindingStatus as PushProfileEvaluationResult['promptBindingStatus'],
    }];
  });
};

const profileNumberText = (value: number | null): string => value == null
  ? 'Не участвует'
  : value.toLocaleString('ru-RU', { maximumFractionDigits: 3 });

const ProfileEvaluationBreakdown: React.FC<{
  detail: PushRowDetail;
}> = ({ detail }) => {
  const results = profileEvaluationResults(detail.displayMetrics);
  const scoreDefinition = metricText(
    detail.displayMetrics.scoreDefinitionVersion,
  );
  if (results.length === 0 && scoreDefinition !== 'push-profile-soft-score-v1') {
    return null;
  }
  return (
    <section
      className={styles.panel}
      aria-labelledby="profile-evaluation-breakdown-title"
      data-profile-evaluation-breakdown
    >
      <div className={styles.panelHeading}>
        <div>
          <span>Оценки выбранного профиля</span>
          <h2 id="profile-evaluation-breakdown-title">
            Как посчитана оценка строки
          </h2>
        </div>
        <strong>{profileNumberText(detail.qualityScore)} из 100</strong>
      </div>
      <MessageBar intent="info">
        <MessageBarBody>
          Каждая проверка получает свою оценку и вес. Если проверка здесь
          неприменима или модель не дала надёжный ответ, она не подменяется
          числом 100: её вес распределяется между рассчитанными проверками.
        </MessageBarBody>
      </MessageBar>
      {results.length === 0 ? (
        <MessageBar intent="warning">
          <MessageBarBody>
            Этот запуск не сохранил детализацию пяти профильных проверок.
            Повторите аудит актуальной версией, чтобы увидеть расчёт.
          </MessageBarBody>
        </MessageBar>
      ) : (
        <div className={styles.profileEvaluationGrid}>
          {results.map((result) => {
            const label = PROFILE_EVALUATION_LABELS[result.code] ?? {
              title: result.code,
              description: pushMachineValueLabel(result.taskType),
            };
            const calculated = result.status === 'CALCULATED';
            return (
              <article
                key={result.code}
                className={styles.profileEvaluationCard}
                data-profile-evaluation={result.code}
                data-evaluation-status={result.status}
              >
                <header>
                  <div>
                    <span>{label.description}</span>
                    <h3>{label.title}</h3>
                  </div>
                  <strong>
                    {result.status === 'CALCULATED'
                      ? 'Рассчитано'
                      : result.status === 'NOT_APPLICABLE'
                        ? 'Не применимо'
                        : 'Нет результата'}
                  </strong>
                </header>
                <div className={styles.profileEvaluationFormula}>
                  <strong>{profileNumberText(result.score)}</strong>
                  {calculated && (
                    <>
                      <span>
                        × {profileNumberText(result.effectiveWeightPercent)}%
                      </span>
                      <span>=</span>
                      <strong>
                        {profileNumberText(result.contribution)} балла
                      </strong>
                    </>
                  )}
                </div>
                <p>
                  {PROFILE_EVALUATION_EXPLANATIONS[result.explanationCode]
                    ?? pushReasonLabel(result.explanationCode)}
                </p>
                <dl className={styles.profileEvaluationFacts}>
                  <div>
                    <dt>Вес в профиле</dt>
                    <dd>{profileNumberText(
                      result.configuredWeightPercent,
                    )}%</dd>
                  </div>
                  <div>
                    <dt>Фактический вес</dt>
                    <dd>{profileNumberText(result.effectiveWeightPercent)}%</dd>
                  </div>
                  <div>
                    <dt>Проверено проблем</dt>
                    <dd>
                      {result.acceptedFindingCount.toLocaleString('ru-RU')}
                      {' из '}
                      {result.candidateCount.toLocaleString('ru-RU')}
                    </dd>
                  </div>
                </dl>
                <small className={styles.profileFormulaDescription}>
                  {PROFILE_EVALUATION_FORMULAS[result.formulaCode]
                    ?? result.formulaCode}
                </small>
                <details className={styles.profilePromptBinding}>
                  <summary>Какой промпт использован</summary>
                  <dl>
                    <div>
                      <dt>Ожидался из профиля</dt>
                      <dd><code>{result.expectedPromptVersion}</code></dd>
                    </div>
                    <div>
                      <dt>Фактически использован</dt>
                      <dd>
                        {result.actualPromptVersion
                          ? <code>{result.actualPromptVersion}</code>
                          : 'Вызова не было'}
                      </dd>
                    </div>
                    <div>
                      <dt>Сверка</dt>
                      <dd data-prompt-binding={result.promptBindingStatus}>
                        {result.promptBindingStatus === 'MATCH'
                          ? 'Совпадает с профилем'
                          : result.promptBindingStatus === 'MISMATCH'
                            ? 'Не совпадает — результат исключён'
                            : 'Вызова не было'}
                      </dd>
                    </div>
                    <div>
                      <dt>Отпечаток в профиле</dt>
                      <dd title={result.expectedPromptDigest}>
                        <code>{shortFingerprint(
                          result.expectedPromptDigest,
                        )}</code>
                      </dd>
                    </div>
                    <div>
                      <dt>Отпечаток вызова</dt>
                      <dd title={result.actualPromptDigest ?? undefined}>
                        <code>{shortFingerprint(result.actualPromptDigest)}</code>
                      </dd>
                    </div>
                  </dl>
                  <a href="#llm-exchanges">
                    Открыть полный отправленный запрос и ответ ниже
                  </a>
                </details>
              </article>
            );
          })}
        </div>
      )}
    </section>
  );
};

const SEMANTIC_STAGE_COLUMNS: ColumnDef<PushSemanticStageDetail>[] = [
  {
    key: 'taskType',
    label: 'Задача',
    width: 'minmax(220px, 1.1fr)',
    sortable: true,
    visible: true,
    order: 0,
    render: stage => pushMachineValueLabel(stage.taskType),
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
    width: '160px',
    sortable: true,
    visible: true,
    order: 6,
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
    key: 'calibrationProfileVersion',
    label: 'Профиль калибровки',
    width: '190px',
    sortable: true,
    visible: false,
    order: 9,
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
];

const errorText = (error: unknown): string => pushErrorText(
  error,
  'Не удалось выполнить запрос',
);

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
      ? 'Сохранённая команда отличается от запроса. Обновите карточку '
        + 'перед новой попыткой (IDEMPOTENCY_CONFLICT).'
      : 'Для этой строки уже существует конфликтующая или активная '
        + 'переоценка. Обновите карточку: последняя версия останется '
        + 'единственным источником состояния.';
  }
  if (status === 410) {
    return 'Срок хранения исходника истёк: защищённая копия больше '
      + 'недоступна для переоценки (SOURCE_EXPIRED).';
  }
  if (status === 412) {
    return 'Строка изменилась после открытия карточки. Обновите данные '
      + 'и повторите осознанное действие (REVISION_MISMATCH).';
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
    <legend>Кеш семантической оценки</legend>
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
        <strong>Разрешить семантический кеш</strong>
        <small>
          Режим <code>ALLOW_REUSE</code> использует только существующий
          полностью совместимый семантический результат; иначе будет
          выполнен новый расчёт.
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
        <strong>Не использовать семантический кеш</strong>
        <small>
          Режим <code>BYPASS</code> не читает семантический кеш и выполняет
          новый доступный расчёт.
        </small>
      </span>
    </label>
    {value === 'BYPASS' && (
      <MessageBar intent="warning">
        <MessageBarBody>
          Если семантическая оценка не требуется
          (<code>NOT_REQUIRED</code>), вызов модели для этой версии не
          выполняется. <code>BYPASS</code> не обходит очистку данных,
          авторизацию проекта или проверку применимости этапа.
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
              Обновить карточку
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
  onReview: (
    actionCode: PushReviewAction,
    findingId: string | null,
  ) => void;
}> = ({
  detail,
  finding,
  reasonReady,
  pending,
  onReview,
}) => {
  const accept = action(detail, 'ACCEPT_FINDING');
  const dismiss = action(detail, 'DISMISS_FINDING');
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
            {' · '}{pushMachineValueLabel(finding.calibrationStatus)}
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
      <details open>
        <summary>Доказательства</summary>
        <pre>{jsonText(finding.evidence)}</pre>
      </details>
      <div className={styles.remediation}>
        <h3>Как улучшить?</h3>
        <p>
          {finding.remediation.guidance
            ?? (finding.remediation.reasonCode
              ? reasonText(finding.remediation.reasonCode)
              : null)
            ?? 'Рекомендация недоступна'}
        </p>
        {finding.remediation.actionCode && (
          <code>{finding.remediation.actionCode}</code>
        )}
        {finding.remediation.requiresExternalFact && (
          <span>Нужен внешний подтверждённый факт</span>
        )}
      </div>
      <div className={styles.inlineActions}>
        <Button
          appearance="secondary"
          disabled={!accept?.enabled || !reasonReady || pending}
          title={accept?.disabledReason
            ? reasonText(accept.disabledReason)
            : undefined}
          onClick={() => onReview('ACCEPT_FINDING', finding.id)}
        >
          Подтвердить замечание
        </Button>
        <Button
          appearance="secondary"
          disabled={!dismiss?.enabled || !reasonReady || pending}
          title={dismiss?.disabledReason
            ? reasonText(dismiss.disabledReason)
            : undefined}
          onClick={() => onReview('DISMISS_FINDING', finding.id)}
        >
          Отклонить замечание
        </Button>
      </div>
    </article>
  );
};

const SemanticExchangeContent: React.FC<{
  exchange: PushSemanticExchange;
}> = ({ exchange }) => (
  <section className={styles.traceViewer} aria-live="polite">
    <div className={styles.traceHeading}>
      <div>
        <span>
          {pushMachineValueLabel(exchange.taskType)} · попытка №{
            exchange.attemptNumber
          }
        </span>
        <h3>Промпт и ответ LLM</h3>
      </div>
      <strong>{pushMachineValueLabel(exchange.attemptStatus)}</strong>
    </div>

    <MessageBar intent="warning">
      <MessageBarBody>
        Необработанный HTTP-ответ провайдера и скрытые внутренние
        рассуждения модели не хранятся. Ниже показаны сформированный
        платформой запрос и нормализованный структурированный результат,
        принятый платформой.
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
          <h3>Отправленный промпт (полный запрос)</h3>
          <strong data-trace-state={exchange.requestState}>
            {traceStateText(exchange.requestState)}
          </strong>
        </div>
        {exchange.request ? (
          <>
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
            {exchange.request.messages.map((message, index) => (
              <details key={`${message.role}:${index}`} open>
                <summary>
                  {message.role === 'system'
                    ? 'Системная инструкция'
                    : 'Данные пользователя'}
                </summary>
                <pre>{message.content}</pre>
              </details>
            ))}
            <details>
              <summary>Схема ответа и параметры</summary>
              <pre>{jsonText({
                responseSchema: exchange.request.responseSchema,
                runtimeOptions: exchange.request.runtimeOptions,
                toolsEnabled: exchange.request.toolsEnabled,
              })}</pre>
            </details>
            <details>
              <summary>Контрольные отпечатки</summary>
              <pre>{jsonText({
                inputDigest: exchange.request.inputDigest,
                envelopeDigest: exchange.request.envelopeDigest,
                securedRequestDigest: exchange.request.securedRequestDigest,
              })}</pre>
            </details>
          </>
        ) : (
          <MessageBar intent="warning">
            <MessageBarBody>
              {exchange.requestReasonCode
                ? reasonText(exchange.requestReasonCode)
                : 'Содержимое запроса недоступно.'}
            </MessageBarBody>
          </MessageBar>
        )}
      </section>

      <section className={styles.tracePayload}>
        <div className={styles.tracePayloadHeading}>
          <h3>Принятый ответ LLM</h3>
          <strong data-trace-state={exchange.responseState}>
            {traceStateText(exchange.responseState)}
          </strong>
        </div>
        {exchange.response ? (
          <>
            <MessageBar intent="info">
              <MessageBarBody>
                Это не HTTP-ответ провайдера, а прошедший проверку
                типизированный результат схемы{' '}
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
          </>
        ) : (
          <MessageBar intent="warning">
            <MessageBarBody>
              {exchange.responseReasonCode
                ? reasonText(exchange.responseReasonCode)
                : 'Принятый результат недоступен.'}
            </MessageBarBody>
          </MessageBar>
        )}
      </section>
    </div>
  </section>
);

const SemanticProvenance: React.FC<{ detail: PushRowDetail }> = ({
  detail,
}) => {
  const [selectedAttemptId, setSelectedAttemptId] = useState<string | null>(
    null,
  );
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
    ...pushIdentityQuery,
  });

  return (
  <article className={styles.panel} id="llm-exchanges">
    <div className={styles.panelHeading}>
      <div>
        <span>LLM-проверки этой строки</span>
        <h2>Какие промпты и ответы использовались</h2>
      </div>
      <strong data-semantic-state={detail.semanticState}>
        {pushMachineValueLabel(detail.semanticState)}
      </strong>
    </div>
    <MessageBar intent="info">
      <MessageBarBody>
        Каждый LLM-вызов использует отдельный промпт. Выберите вызов ниже,
        чтобы увидеть полный отправленный запрос и принятый ответ. Содержимое
        открывается только по запросу и при наличии отдельного права.
        Несколько попыток одной модели не считаются независимыми экспертами.
      </MessageBarBody>
    </MessageBar>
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
        <dt>Калибровка</dt>
        <dd>
          {detail.lineage.calibrationStatus
            ? pushMachineValueLabel(detail.lineage.calibrationStatus)
            : 'Статус калибровки недоступен'}
          {' · '}
          {detail.lineage.calibrationProfileVersion
            ?? 'профиль не указан'}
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
      <h3>Проверка и откалиброванная надёжность</h3>
      {detail.findings.length === 0 ? (
        <p className={styles.empty}>
          Число недоступно: замечания для этой версии отсутствуют.
        </p>
      ) : (
        <ul className={styles.provenanceList}>
          {detail.findings.map((finding) => (
            <li key={finding.id}>
              <div>
                <strong>{finding.ruleCode}</strong>
                <span>
                  Проверка: {
                    pushMachineValueLabel(finding.verificationStatus)
                  }
                  {' · калибровка: '}
                  {pushMachineValueLabel(finding.calibrationStatus)}
                </span>
              </div>
              <strong>
                {formatPushReliability(finding.calibratedReliability)}
              </strong>
            </li>
          ))}
        </ul>
      )}
    </div>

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
          data={detail.semanticStages}
          defaultColumns={SEMANTIC_STAGE_COLUMNS}
          getItemId={stage => stage.stageAttemptId}
          pagination={false}
        />
      )}
      {detail.semanticStages.length > 0 && (
        <div className={styles.traceAttemptActions}>
          <p>
            Нажмите на вызов, чтобы открыть использованный промпт и ответ:
          </p>
          <div className={styles.inlineActions}>
            {detail.semanticStages.map((stage) => (
              <Button
                key={stage.stageAttemptId}
                appearance={selectedAttemptId === stage.stageAttemptId
                  ? 'primary'
                  : 'secondary'}
                aria-pressed={selectedAttemptId === stage.stageAttemptId}
                aria-label={`Показать промпт и ответ: ${
                  pushMachineValueLabel(stage.taskType)
                } · попытка №${stage.attemptNumber} · версия промпта ${
                  stage.promptVersion ?? 'не зафиксирована'
                }`}
                onClick={() => setSelectedAttemptId(stage.stageAttemptId)}
              >
                <span className={styles.traceAttemptButtonContent}>
                  <span>{pushMachineValueLabel(stage.taskType)} · №{stage.attemptNumber}</span>
                  <small>
                    Промпт: {stage.promptVersion ?? 'версия не зафиксирована'}
                  </small>
                </span>
              </Button>
            ))}
          </div>
        </div>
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
              ? 'Нет права на просмотр чувствительной LLM-трассировки. Обратитесь к администратору.'
              : pushErrorText(
                exchangeQuery.error,
                'Не удалось загрузить LLM-трассировку',
              )}
          </MessageBarBody>
        </MessageBar>
      )}
      {exchangeQuery.data && (
        <SemanticExchangeContent exchange={exchangeQuery.data} />
      )}
    </div>
  </article>
  );
};

const ImprovementPlanSection: React.FC<{ detail: PushRowDetail }> = ({
  detail,
}) => {
  const plan = detail.improvementPlan;
  const byId = new Map(detail.findings.map((finding) => [
    finding.id,
    finding,
  ]));
  return (
    <article className={styles.panel}>
      <div className={styles.panelHeading}>
        <div>
          <span>Только ручное исправление</span>
          <h2>Как улучшить</h2>
        </div>
        <strong data-plan-status={plan.status}>
          {pushMachineValueLabel(plan.status)}
        </strong>
      </div>
      {plan.summary && <p className={styles.planSummary}>{plan.summary}</p>}
      {plan.reasonCode && (
        <p className={styles.planReason}>
          Причина: {reasonText(plan.reasonCode)}
        </p>
      )}
      <MessageBar intent="warning">
        <MessageBarBody>
          Готовый переписанный текст не генерируется и не применяется
          автоматически. Текст меняет человек, после чего нужна новая
          неизменяемая оценка.
        </MessageBarBody>
      </MessageBar>
      {plan.orderedFindingIds.length === 0 ? (
        <p className={styles.empty}>
          {plan.status === 'NOT_APPLICABLE'
            ? 'Изменения для этой версии не требуются.'
            : 'Безопасные шаги недоступны; используйте код причины и ручную проверку.'}
        </p>
      ) : (
        <ol className={styles.planList}>
          {plan.orderedFindingIds.map((findingId) => {
            const finding = byId.get(findingId);
            if (!finding) {
              return (
                <li key={findingId}>
                  <strong>Замечание недоступно в текущей проекции</strong>
                  <code>{findingId}</code>
                </li>
              );
            }
            const remediation = finding.remediation;
            return (
              <li key={findingId}>
                <div className={styles.planItemHeading}>
                  <div>
                    <strong>{finding.ruleCode}</strong>
                    <span>
                      {pushMachineValueLabel(finding.severity)}
                      {' · '}{pushMachineValueLabel(remediation.status)}
                    </span>
                  </div>
                  <code>{remediation.actionCode ?? 'NO_SAFE_ACTION'}</code>
                </div>
                <p>
                  {remediation.guidance
                    ?? (remediation.reasonCode
                      ? reasonText(remediation.reasonCode)
                      : null)
                    ?? 'Рекомендация недоступна'}
                </p>
                {remediation.reasonCode && (
                  <p className={styles.planReason}>
                    Причина: {reasonText(remediation.reasonCode)}
                  </p>
                )}
                <dl className={styles.definitionList}>
                  <div>
                    <dt>Поля</dt>
                    <dd>
                      {remediation.targetFields.length > 0
                        ? remediation.targetFields.join(', ')
                        : 'не указаны'}
                    </dd>
                  </div>
                  <div>
                    <dt>Внешний факт</dt>
                    <dd>
                      {remediation.requiresExternalFact
                        ? 'требуется подтверждение'
                        : 'не требуется'}
                    </dd>
                  </div>
                  <div>
                    <dt>Источник / проверка</dt>
                    <dd>
                      {remediation.source
                        ? pushMachineValueLabel(remediation.source)
                        : 'Нет данных'}
                      {' / '}
                      {remediation.validationStatus
                        ? pushMachineValueLabel(
                          remediation.validationStatus,
                        )
                        : 'Нет данных'}
                    </dd>
                  </div>
                  <div>
                    <dt>Историческая точность</dt>
                    <dd>
                      {pushMachineValueLabel(finding.calibrationStatus)}
                      {' · '}
                      {finding.calibratedReliability == null
                        ? 'число недоступно'
                        : `нижняя граница ${
                          formatPushReliability(
                            finding.calibratedReliability,
                          )
                        }`}
                      {' · '}
                      {finding.calibrationProfileVersion
                        ?? 'профиль не указан'}
                    </dd>
                  </div>
                  <div>
                    <dt>Версия определения</dt>
                    <dd>
                      {remediation.definitionVersion ?? 'Нет данных'}
                    </dd>
                  </div>
                </dl>
                <details>
                  <summary>Ограничения действия</summary>
                  <pre>{jsonText(remediation.constraints)}</pre>
                </details>
              </li>
            );
          })}
        </ol>
      )}
      <span className={styles.contractVersion}>
        Контракт {plan.definitionVersion}
        {' · готовый текст: '}{plan.generatedRewriteAvailable
          ? 'доступен'
          : 'запрещён'}
      </span>
    </article>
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

  return (
    <PushQualitySectionShell
      activeSection="audits"
      title={detail
        ? `Строка #${detail.rowNumber} · ${detail.maskedUserId}`
        : 'Оценка push-сообщения'}
      projectId={runStatusQuery.data?.projectId ?? ''}
      onProjectChange={(nextProjectId) => navigate(
        `/ai-agent-testing/push-quality${
          nextProjectId
            ? `?projectId=${encodeURIComponent(nextProjectId)}`
            : ''
        }`,
      )}
      actions={(
        <Button
          as="a"
          href={`/ai-agent-testing/push-quality/${encodeURIComponent(runId)}?${
            runStatusQuery.data?.projectId
              ? `projectId=${encodeURIComponent(
                runStatusQuery.data.projectId,
              )}&`
              : ''
          }view=score`}
          appearance="secondary"
        >
          К общей оценке
        </Button>
      )}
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
            <MessageBarBody>{errorText(detailQuery.error)}</MessageBarBody>
          </MessageBar>
        )}

        {detail && (
          <>
            {!detail.contributesToBatchVerdict && (
              <MessageBar intent="info">
                <MessageBarBody>
                  Проверка отдельной копии не влияет на вердикт выпуска
                  исходной партии.
                </MessageBarBody>
              </MessageBar>
            )}
            {detail.sourceState === 'EXPIRED' && (
              <MessageBar intent="warning">
                <MessageBarBody>
                  Срок хранения исходника истёк: текст и предпросмотр
                  удалены согласно политике хранения. Замечания и разрешённая
                  история аудита сохранены (<code>SOURCE_EXPIRED</code>).
                </MessageBarBody>
              </MessageBar>
            )}
            {detail.effectiveVerdict === 'BLOCK' && (
              <MessageBar intent="error">
                <MessageBarBody>
                  Блокировка — высокая оценка качества не отменяет
                  блокирующее правило.
                </MessageBarBody>
              </MessageBar>
            )}

            <section
              className={styles.decisionGrid}
              aria-label="Решение по этой строке"
            >
              <article>
                <span>Системный вердикт</span>
                <strong>
                  {pushMachineValueLabel(detail.systemVerdict)}
                </strong>
              </article>
              <article>
                <span>Итоговый вердикт</span>
                <strong>
                  {pushMachineValueLabel(detail.effectiveVerdict)}
                </strong>
              </article>
              <article>
                <span>Оценка этой строки</span>
                <strong>
                  {detail.qualityScore == null
                    ? 'Нет данных'
                    : `${detail.qualityScore} из 100`}
                </strong>
              </article>
              <article>
                <span>Максимальная критичность</span>
                <strong>{pushMachineValueLabel(detail.maxSeverity)}</strong>
              </article>
              <article>
                <span>Семантическая оценка</span>
                <strong>
                  {pushMachineValueLabel(detail.semanticState)}
                </strong>
              </article>
              <article>
                <span>Ручная проверка</span>
                <strong>{pushMachineValueLabel(detail.reviewState)}</strong>
              </article>
            </section>

            <ProfileEvaluationBreakdown detail={detail} />

            {detail.content && detail.sourceState !== 'EXPIRED' && (
              <section className={styles.panel}>
                <div className={styles.panelHeading}>
                  <div>
                    <span>Сообщение</span>
                    <h2>{detail.content.title}</h2>
                  </div>
                  <span>
                    {pushMachineValueLabel(detail.contentVisibility)}
                  </span>
                </div>
                <p className={styles.messageBody}>
                  {detail.content.description}
                </p>
                <PushDevicePreview
                  title={detail.content.title}
                  description={detail.content.description}
                  initialPlatform={detail.platform === 'IOS'
                    ? 'IOS'
                    : 'ANDROID'}
                />
              </section>
            )}

            <section className={styles.panel} aria-labelledby="row-actions-title">
              <div className={styles.panelHeading}>
                <div>
                  <span>Действия, разрешённые сервером</span>
                  <h2 id="row-actions-title">Действия с версией</h2>
                </div>
                <span>ETag {detail.etag}</span>
              </div>
              <MessageBar intent="info">
                <MessageBarBody>
                  Отдельная оценка создаёт неизменяемую версию, не влияющую
                  на выпуск. Исходная партия, CSV, оценка качества и карточка
                  показателей AgentOps не меняются.
                </MessageBarBody>
              </MessageBar>
              {hasPendingCommand && (
                <MessageBar intent="warning">
                  <MessageBarBody>
                    Найдена незавершённая команда. Последняя версия запрошена
                    повторно. Если сервер не создал её, введите значения
                    заново: сохранённый ключ идемпотентности будет
                    переиспользован только при совпадении отпечатка SHA-256
                    запроса.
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
              <div className={styles.revisionActions}>
                {(detail.evaluationStatus === 'FAILED'
                  || technicalRetryAction?.enabled) && (
                  <div>
                    <Button
                      appearance="primary"
                      disabled={!technicalRetryAction?.enabled
                        || retryEvaluationMutation.isPending}
                      title={technicalRetryAction?.disabledReason
                        ? reasonText(technicalRetryAction.disabledReason)
                        : undefined}
                      onClick={() => retryEvaluationMutation.mutate(detail)}
                    >
                      {retryEvaluationMutation.isPending
                        ? 'Повторяем технический этап…'
                        : 'Повторить после технической ошибки'}
                    </Button>
                    {!technicalRetryAction?.enabled && (
                      <small>
                        {technicalRetryAction?.disabledReason
                          ? reasonText(technicalRetryAction.disabledReason)
                          : 'Доступно только для отдельной версии с ошибкой'}
                      </small>
                    )}
                  </div>
                )}
                <div>
                  <Button
                    appearance="primary"
                    disabled={!sameContentAction?.enabled
                      || evaluationMutation.isPending}
                    title={sameContentAction?.disabledReason
                      ? reasonText(sameContentAction.disabledReason)
                      : undefined}
                    onClick={openSameDialog}
                  >
                    Повторить оценку
                  </Button>
                  {!sameContentAction?.enabled && (
                    <small>
                      {sameContentAction?.disabledReason
                        ? reasonText(sameContentAction.disabledReason)
                        : 'Действие не разрешено сервером'}
                    </small>
                  )}
                </div>
                <div>
                  <Button
                    appearance="secondary"
                    disabled={!editContentAction?.enabled
                      || !detail.content
                      || evaluationMutation.isPending}
                    title={editContentAction?.disabledReason
                      ? reasonText(editContentAction.disabledReason)
                      : undefined}
                    onClick={openEditDrawer}
                  >
                    Изменить копию и оценить
                  </Button>
                  {!editContentAction?.enabled && (
                    <small>
                      {editContentAction?.disabledReason
                        ? reasonText(editContentAction.disabledReason)
                        : 'Действие не разрешено сервером'}
                    </small>
                  )}
                </div>
                <div>
                  <Button
                    appearance="secondary"
                    disabled={!correctedRunAction?.enabled
                      || runStatusQuery.isLoading
                      || correctedRunMutation.isPending}
                    title={correctedRunAction?.disabledReason
                      ? reasonText(correctedRunAction.disabledReason)
                      : undefined}
                    onClick={() => {
                      correctedRunMutation.reset();
                      setCorrectedRunReason('');
                      void runStatusQuery.refetch();
                      setCorrectedRunDialogOpen(true);
                    }}
                  >
                    Создать исправленный пакетный запуск
                  </Button>
                  {!correctedRunAction?.enabled && (
                    <small>
                      {reasonText(correctedRunAction?.disabledReason
                        ?? 'CORRECTED_RUN_NOT_AVAILABLE')}
                    </small>
                  )}
                </div>
              </div>
            </section>

            <section className={styles.panel}>
              <div className={styles.panelHeading}>
                <div>
                  <span>Почему такой результат?</span>
                  <h2>Замечания · {detail.findings.length}</h2>
                </div>
                <span>Версия № {detail.revisionNumber}</span>
              </div>
              <label className={styles.reasonField}>
                <span>Причина действия ручной проверки</span>
                <textarea
                  value={reason}
                  maxLength={2000}
                  onChange={(event) => setReason(event.target.value)}
                  placeholder="Обязательное обоснование для журнала аудита"
                />
              </label>
              {reviewMutation.isError && (
                <MessageBar intent="error">
                  <MessageBarBody>
                    {errorText(reviewMutation.error)}
                  </MessageBarBody>
                </MessageBar>
              )}
              <div className={styles.findingsList}>
                {detail.findings.map((finding) => (
                  <FindingCard
                    key={finding.id}
                    detail={detail}
                    finding={finding}
                    reasonReady={Boolean(reason.trim())}
                    pending={reviewMutation.isPending}
                    onReview={submitReview}
                  />
                ))}
                {detail.findings.length === 0 && (
                  <p className={styles.empty}>Замечания не обнаружены.</p>
                )}
              </div>

              <div className={styles.rowReviewActions}>
                {(['APPROVE_ROW', 'BLOCK_ROW'] as const).map((code) => {
                  const allowed = action(detail, code);
                  return (
                    <Button
                      key={code}
                      appearance={code === 'BLOCK_ROW'
                        ? 'primary'
                        : 'secondary'}
                      disabled={!allowed?.enabled
                        || !reason.trim()
                        || reviewMutation.isPending}
                      title={allowed?.disabledReason
                        ? reasonText(allowed.disabledReason)
                        : undefined}
                      onClick={() => submitReview(code, null)}
                    >
                      {code === 'APPROVE_ROW'
                        ? 'Подтвердить строку'
                        : 'Заблокировать строку'}
                    </Button>
                  );
                })}
              </div>
            </section>

            <section className={styles.contentRichColumns}>
              <SemanticProvenance detail={detail} />
              <ImprovementPlanSection detail={detail} />
            </section>

            {parentEvaluationId && (
              <section
                className={styles.panel}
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

            <details className={styles.panel}>
              <summary>Показатели отображения и политика проверки</summary>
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
                    </span>
                  </li>
                ))}
              </ul>
            </details>

            <section className={styles.twoColumns}>
              <article className={styles.panel}>
                <div className={styles.panelHeading}>
                  <h2>Измерения</h2>
                </div>
                <pre>{jsonText(detail.dimensions)}</pre>
              </article>
              <article className={styles.panel}>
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
                    <dd>
                      {detail.corpus.duplicateType
                        ? pushMachineValueLabel(detail.corpus.duplicateType)
                        : 'нет'}
                    </dd>
                  </div>
                  <div>
                    <dt>Кластер</dt>
                    <dd>
                      {detail.corpus.clusterId == null
                        ? 'нет'
                        : `${detail.corpus.clusterId} · ${
                          detail.corpus.clusterSize
                        }`}
                    </dd>
                  </div>
                  <div>
                    <dt>Семантический дубликат</dt>
                    <dd
                      data-semantic-near-duplicate={
                        detail.corpus.semanticNearDuplicate
                      }
                    >
                      {detail.corpus.semanticNearDuplicate ? 'да' : 'нет'}
                    </dd>
                  </div>
                </dl>
              </article>
            </section>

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
              {detail.trigger !== 'EDITED_CONTENT' && (
                <p className={styles.empty}>
                  Выгрузка доступна только для завершённой неизменяемой
                  версии, созданной через ручное редактирование текста.
                </p>
              )}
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
                    недоступно для экспорта (<code>SOURCE_EXPIRED</code>).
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

            <section className={styles.panel}>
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

            <details className={styles.panel}>
              <summary>Происхождение и версии</summary>
              <dl className={styles.definitionList}>
                <div>
                  <dt>Профиль / правила</dt>
                  <dd>
                    {detail.lineage.profileVersion ?? 'Нет данных'}
                    {' / '}{detail.lineage.ruleVersion ?? 'Нет данных'}
                  </dd>
                </div>
                <div>
                  <dt>Промпт / рубрика</dt>
                  <dd>
                    {detail.lineage.promptVersion ?? 'Нет данных'}
                    {' / '}{detail.lineage.rubricVersion ?? 'Нет данных'}
                  </dd>
                </div>
                <div>
                  <dt>Отпечаток модели</dt>
                  <dd>
                    {detail.lineage.modelFingerprint ?? 'Нет данных'}
                  </dd>
                </div>
                <div>
                  <dt>Оценено</dt>
                  <dd>{formatPushDateTime(detail.lineage.evaluatedAt)}</dd>
                </div>
              </dl>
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
        title="Создать исправленный пакетный запуск"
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
                ? 'Создаём дочерний запуск…'
                : 'Проверить всю партию'}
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
              Выбранная ручная версия заменит ровно одну строку в новом
              полном снимке. Исходный запуск, CSV, вердикт и карточка
              показателей не изменятся.
            </MessageBarBody>
          </MessageBar>
          <label className={styles.reasonField}>
            <span>Причина создания исправленного запуска</span>
            <textarea
              aria-label="Причина создания исправленного запуска"
              value={correctedRunReason}
              maxLength={500}
              disabled={correctedRunMutation.isPending}
              placeholder="Обязательное обоснование для журнала аудита"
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
        title="Повторить оценку того же текста"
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
                : 'Создать неизменяемую версию'}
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
              рубрика и исходная партия останутся неизменными. В
              долговременном аудите сохраняется только SHA-256-ссылка на
              причину, а не её текст.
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
              placeholder="Обязательное обоснование для журнала аудита"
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
        title="Изменить защищённую копию и оценить"
        size="large"
        ariaLabel="Редактирование защищённой копии push"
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
                : 'Оценить ручную копию'}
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
              Поля заполнены только выбранной защищённой копией.
              Рекомендации не применяются автоматически, а исходный CSV и
              родительская версия не изменяются. В долговременном аудите
              сохраняется только SHA-256-ссылка на причину.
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
            <p className={styles.planReason}>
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
          {detail && <ImprovementPlanSection detail={detail} />}
        </form>
      </AppDetailsDrawer>
      </div>
    </PushQualitySectionShell>
  );
};
