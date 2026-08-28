import { useMutation, useQuery } from '@tanstack/react-query';
import {
  ArrowLeft,
  ClipboardList,
  FileUp,
  FolderPlus,
  PackageCheck,
  RefreshCw,
  ShieldCheck,
  XCircle,
} from 'lucide-react';
import React, {
  useEffect,
  useId,
  useMemo,
  useState,
} from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  listPushEvaluationProfiles,
  listPushEvaluationProjects,
} from './api';
import {
  createPushGoldenProgramDraft,
  decidePushGoldenReleaseCandidate,
  getPushGoldenProgramPreflight,
  getPushGoldenQualityPolicyPlan,
  getPushGoldenReleaseStatus,
  importPushGoldenCorpus,
  listPushGoldenOverlapCandidates,
  materializePushGoldenReleaseCandidate,
  publishPushGoldenQualityPolicies,
  reviewPushGoldenOverlapCandidate,
} from './pushGoldenProgramApi';
import type {
  PushQualityGoldenEvaluatorPreflightV1,
  PushQualityGoldenOverlapCandidateV1,
  PushQualityGoldenPolicyPlanV1,
  PushQualityGoldenPreflightV1,
  PushQualityGoldenReleaseStatusV1,
} from './pushEvaluatorQualityApiContract.generated';
import { getPushEvaluatorProfileV1Publication } from './pushEvaluatorProfileV1Api';
import { getPushEvaluatorQualityRuntimeCapabilities } from './pushEvaluatorQualityHttpClient';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushField,
  PushInput,
  PushPageState,
  PushSelect,
  PushStatusBadge,
  PushTextarea,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { PushGoldenWorkflowActions } from './PushGoldenWorkflowActions';
import { useIdempotentOperation } from './useIdempotentOperation';
import styles from './PushGoldenProgramPage.module.css';

type EvaluatorFilter = 'ALL' | 'ATTENTION' | 'READY';

const RISK_LABELS: Record<string, string> = {
  BALANCED: 'Сбалансированный',
  FN_SENSITIVE: 'Критичны пропуски',
  FP_SENSITIVE: 'Критичны ложные срабатывания',
};

const OVERLAP_SCOPE_LABELS: Record<
  PushQualityGoldenOverlapCandidateV1['candidateScope'],
  string
> = {
  WORK_SYSTEM: 'Рабочая система',
  EXISTING_DATASET: 'Существующий набор данных',
  PRODUCTION_RUN: 'Рабочий прогон',
  OTHER_GOLDEN_CORPUS: 'Другой Golden-набор',
  IMPORT_CORPUS: 'Текущая загрузка',
};

const PARTICIPANT_ROWS = [
  ['Независимые разметчики', 'annotators', 2],
  ['Арбитр', 'adjudicators', 1],
  ['QA-лид', 'qaLeads', 1],
  ['Куратор Golden', 'goldenCurators', 1],
] as const;

const evaluatorNeedsAttention = (
  evaluator: PushQualityGoldenEvaluatorPreflightV1,
): boolean => !evaluator.profileBindingExact || !evaluator.publishedPolicyAvailable;

const evaluatorStatus = (
  evaluator: PushQualityGoldenEvaluatorPreflightV1,
): { label: string; tone: PushStatusTone } => {
  if (!evaluator.profileBindingExact) {
    return { label: 'Версия расходится', tone: 'danger' };
  }
  if (!evaluator.publishedPolicyAvailable) {
    return { label: 'Нет политики', tone: 'warning' };
  }
  return { label: 'Готова к плану', tone: 'success' };
};

const compactHash = (value: string): string => `${value.slice(0, 10)}…${value.slice(-6)}`;

const errorText = (error: unknown): string => error instanceof Error
  ? error.message
  : 'Не удалось получить готовность Golden-программы.';

const evaluatorMatches = (
  evaluator: PushQualityGoldenEvaluatorPreflightV1,
  query: string,
): boolean => {
  const needle = query.trim().toLocaleLowerCase('ru-RU');
  if (!needle) return true;
  return [evaluator.label, evaluator.evaluatorCode, evaluator.familyCode]
    .some(value => value.toLocaleLowerCase('ru-RU').includes(needle));
};

const EvaluatorVersion = ({ evaluator }: {
  evaluator: PushQualityGoldenEvaluatorPreflightV1;
}) => (
  <div className={styles.versionCell}>
    <span>Текущая v{evaluator.currentVersionNumber}</span>
    <code title={evaluator.currentVersionId}>{compactHash(evaluator.currentVersionId)}</code>
    <span>Рабочая v{evaluator.productionVersionNumber ?? '—'}</span>
    <code title={evaluator.productionVersionId ?? 'Рабочая версия отсутствует'}>
      {evaluator.productionVersionId
        ? compactHash(evaluator.productionVersionId)
        : 'нет UUID'}
    </code>
  </div>
);

const GoldenSummary = ({ data }: { data: PushQualityGoldenPreflightV1 }) => {
  const summary = [
    ['LLM-проверки', String(data.activeLlmEvaluatorCount)],
    ['Точные версии профиля', `${data.exactProfileBindingCount}/${data.activeLlmEvaluatorCount}`],
    ['Опубликованные политики', `${data.publishedPolicyCount}/${data.activeLlmEvaluatorCount}`],
    ['Независимые участники', `${data.participants.activeHumanMembers} / минимум 5`],
    ['Чистые HELD_OUT', String(data.existingEvidence.cleanHeldOutRevisions)],
  ];
  return (
    <dl className={styles.summary} aria-label="Сводка готовности Golden-программы">
      {summary.map(([label, value]) => (
        <div key={label} className={styles.summaryItem}>
          <dt>{label}</dt>
          <dd>{value}</dd>
        </div>
      ))}
    </dl>
  );
};

const GoldenPolicy = ({ data }: { data: PushQualityGoldenPreflightV1 }) => {
  const policy = data.samplePolicy;
  return (
    <section className={styles.policySection} aria-labelledby="golden-policy-heading">
      <div className={styles.sectionHeading}>
        <h2 id="golden-policy-heading">План объёма</h2>
        <p>Порог рассчитывает сервер; недостаточные данные не получают статус готовности.</p>
      </div>
      <dl className={styles.policyValues}>
        <div><dt>Первая волна</dt><dd>{policy.initialTargetPerEvaluator} на проверку</dd></div>
        <div><dt>Следующая волна</dt><dd>+{policy.targetIncrement}</dd></div>
        <div><dt>Максимум</dt><dd>{policy.maximumTargetPerEvaluator}</dd></div>
        <div><dt>Классы</dt><dd>{policy.minimumOraclePositive} + / {policy.minimumOracleNegative} −</dd></div>
        <div><dt>Каждый срез</dt><dd>не менее {policy.minimumSliceSize}</dd></div>
        <div><dt>Согласие</dt><dd>α ≥ {policy.minimumAgreementAlpha.toFixed(2)}</dd></div>
      </dl>
    </section>
  );
};

const GoldenBlockers = ({ data }: { data: PushQualityGoldenPreflightV1 }) => (
  <section className={styles.blockersSection} aria-labelledby="golden-blockers-heading">
    <div className={styles.sectionHeading}>
      <h2 id="golden-blockers-heading">Что мешает начать</h2>
      <p>{data.blockers.length
        ? `Система нашла ${data.blockers.length} блокирующих условий.`
        : 'Блокирующих условий нет.'}</p>
    </div>
    {data.blockers.length > 0 && (
      <ul className={styles.blockerList}>
        {data.blockers.map(blocker => (
          <li key={blocker.code}>
            <div>
              <strong>{blocker.message}</strong>
              <code>{blocker.code}</code>
            </div>
            {blocker.evaluatorCodes.length > 0 && (
              <span title={blocker.evaluatorCodes.join(', ')}>
                {blocker.evaluatorCodes.slice(0, 3).join(', ')}
                {blocker.evaluatorCodes.length > 3
                  ? ` и ещё ${blocker.evaluatorCodes.length - 3}`
                  : ''}
              </span>
            )}
          </li>
        ))}
      </ul>
    )}
  </section>
);

const GoldenParticipants = ({ data }: { data: PushQualityGoldenPreflightV1 }) => (
  <section className={styles.participantsSection} aria-labelledby="golden-participants-heading">
    <div className={styles.sectionHeading}>
      <h2 id="golden-participants-heading">Независимые участники</h2>
      <p>Один человек не может заменить две независимые первичные оценки.</p>
    </div>
    <div className={styles.participantRows}>
      {PARTICIPANT_ROWS.map(([label, key, required]) => {
        const actual = data.participants[key];
        const ready = actual >= required;
        return (
          <div key={key} className={styles.participantRow}>
            <span>{label}</span>
            <strong>{actual}/{required}</strong>
            <PushStatusBadge tone={ready ? 'success' : 'warning'}>
              {ready ? 'Есть' : 'Нужен'}
            </PushStatusBadge>
          </div>
        );
      })}
    </div>
  </section>
);

const PROGRAM_STATUS_LABELS: Record<string, string> = {
  DRAFT: 'Черновик',
  REGISTRY_FROZEN: 'Состав проверок зафиксирован',
  CORPUS_FROZEN: 'Исходные примеры зафиксированы',
  LABELING: 'Идёт независимая разметка',
  READY_TO_PUBLISH: 'Кандидат ждёт решения QA-лида',
  PUBLISHED: 'Golden-набор опубликован',
  CANCELLED: 'Программа остановлена',
};

const RECOMMENDATION_LABELS: Record<string, string> = {
  READY_TO_PUBLISH: 'Данных достаточно — можно передать QA-лиду',
  EXPAND_BY_60: 'Добавить ещё 60 примеров на каждую проверку',
  NEW_CORPUS_REQUIRED: 'Нужен новый независимый корпус',
  MAXIMUM_REACHED: 'Достигнут предел, доказательств недостаточно',
};

type ReleaseActionCapabilities = {
  commandsEnabled: boolean;
  canCurateGolden: boolean;
  canDecide: boolean;
  canPinBaseline: boolean;
};

const commandErrorText = (error: unknown): string => error instanceof Error
  ? error.message
  : 'Команда не выполнена. Обновите состояние и повторите действие.';

const GOLDEN_CORPUS_MAX_BYTES = 10 * 1024 * 1024;

const GoldenQualityPolicyProgress = ({
  projectId,
  data,
  capabilities,
  onCommitted,
}: {
  projectId: string;
  data: PushQualityGoldenPreflightV1;
  capabilities?: ReleaseActionCapabilities;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [confirmed, setConfirmed] = useState(false);
  const [committedMessage, setCommittedMessage] = useState('');
  const plan = useQuery({
    queryKey: [
      'push-golden-quality-policy-plan',
      projectId,
      data.profile.id,
      data.activeCatalogDigest,
    ],
    queryFn: () => getPushGoldenQualityPolicyPlan(
      projectId,
      data.profile.id,
    ),
    enabled: Boolean(
      capabilities?.commandsEnabled && capabilities.canPinBaseline,
    ),
    retry: false,
    ...pushIdentityQuery,
  });
  const operation = useIdempotentOperation(
    'golden-policy-publish',
    [projectId, data.profile.id],
  );
  const publish = useMutation({
    mutationFn: async () => {
      if (!plan.data) {
        throw new Error('Серверный план политик ещё не получен.');
      }
      const attempt = await operation.prepare({
        projectId,
        profilePublicationId: data.profile.id,
        policySetHash: plan.data.policySetHash,
      }, {
        profilePublicationId: data.profile.id,
        activeCatalogDigest: plan.data.activeCatalogDigest,
        policySetHash: plan.data.policySetHash,
      });
      return publishPushGoldenQualityPolicies(
        projectId,
        data.profile.id,
        plan.data.policySetHash,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async (result) => {
      operation.complete();
      setConfirmed(false);
      setCommittedMessage(
        `Опубликовано сейчас: ${result.publishedNowCount}; `
        + `без изменений: ${result.unchangedCount}. Обновляем готовность.`,
      );
      await Promise.all([plan.refetch(), onCommitted()]);
    },
  });

  const missing = Math.max(
    0,
    data.activeLlmEvaluatorCount - data.publishedPolicyCount,
  );
  const exactPlan = plan.data;
  const riskCounts = exactPlan?.riskModeCounts ?? data.evaluators.reduce(
    (counts, evaluator) => ({
      ...counts,
      [evaluator.systemRiskRecommendation]:
        counts[evaluator.systemRiskRecommendation] + 1,
    }),
    { BALANCED: 0, FN_SENSITIVE: 0, FP_SENSITIVE: 0 },
  );
  const canPublish = Boolean(
    capabilities?.commandsEnabled
      && capabilities.canPinBaseline
      && exactPlan,
  );
  const ready = canPublish && confirmed && !publish.isPending;

  return (
    <section
      className={styles.qualityPolicySection}
      aria-labelledby="golden-quality-policy-heading"
    >
      <div className={styles.qualityPolicyHeading}>
        <div>
          <span className={styles.eyebrow}>Следующий обязательный шаг</span>
          <h2 id="golden-quality-policy-heading">
            Правила оценки для всех LLM-проверок
          </h2>
          <p>
            Один серверный стандарт задаёт метрики качества, технические
            блокировки и точность статистического вывода. Каждая проверка
            получает собственную неизменяемую версию правила.
          </p>
        </div>
        <PushStatusBadge tone={missing === 0 ? 'success' : 'warning'}>
          {data.publishedPolicyCount} из {data.activeLlmEvaluatorCount}
        </PushStatusBadge>
      </div>

      <div className={styles.qualityPolicyProgress}>
        <span
          style={{
            width: `${Math.min(100, Math.round(
              (data.publishedPolicyCount / data.activeLlmEvaluatorCount) * 100,
            ))}%`,
          }}
        />
      </div>

      <div className={styles.qualityPolicyFacts}>
        <div>
          <span>Качество</span>
          <strong>Accuracy, F1, precision, recall, FP и FN</strong>
          <small>95% интервал не шире ±5 п.п.</small>
        </div>
        <div>
          <span>Техническое здоровье</span>
          <strong>Coverage ≥ 95%</strong>
          <small>Любое падение coverage блокирует решение</small>
        </div>
        <div>
          <span>Ресурсы</span>
          <strong>Latency, tokens и стоимость</strong>
          <small>Жёсткие пределы входят в каждую версию</small>
        </div>
        <div>
          <span>Доказательность</span>
          <strong>10 000 bootstrap-повторов</strong>
          <small>Не менее 60 + и 60 − примеров</small>
        </div>
      </div>

      <div className={styles.qualityPolicyRiskSummary}>
        {Object.entries(RISK_LABELS).map(([code, label]) => (
          <div key={code}>
            <span>{label}</span>
            <strong>{riskCounts[code as keyof typeof riskCounts] ?? 0}</strong>
          </div>
        ))}
      </div>

      <div className={styles.qualityPolicyActionSummary}>
        {exactPlan ? (
          <p>
            Точный план сервера: создать <strong>{exactPlan.createCount}</strong>,
            {' '}обновить <strong>{exactPlan.replaceCount}</strong>, оставить без
            изменений <strong>{exactPlan.keepCount}</strong>.
          </p>
        ) : (
          <p>
            Сейчас отсутствуют <strong>{missing}</strong> правил. Имеющиеся
            версии будут повторно сверены сервером перед публикацией; проверка
            не запускает LLM и не меняет Golden-корпус.
          </p>
        )}
        {capabilities?.commandsEnabled && plan.isLoading && (
          <span role="status">Получаем точный план публикации…</span>
        )}
        {plan.error && (
          <span role="alert">{commandErrorText(plan.error)}</span>
        )}
      </div>

      <label className={styles.releaseConfirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canPublish || publish.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>
          Подтверждаю точный состав из {data.activeLlmEvaluatorCount} проверок и
          публикацию рекомендованных правил; существующие версии останутся в
          истории.
        </span>
      </label>
      <div className={styles.releaseActionFooter}>
        <PushButton
          appearance="primary"
          icon={<ShieldCheck />}
          disabled={!ready}
          onClick={() => publish.mutate()}
        >
          {publish.isPending
            ? 'Публикуем правила…'
            : `Опубликовать правила для ${data.activeLlmEvaluatorCount} проверок`}
        </PushButton>
        {!capabilities?.commandsEnabled ? (
          <span>Публикация станет доступна после отдельного включения команд.</span>
        ) : !capabilities.canPinBaseline ? (
          <span>Нужно право управления статистическими правилами.</span>
        ) : null}
      </div>
      {publish.error && (
        <p className={styles.releaseActionError} role="alert">
          {commandErrorText(publish.error)}
        </p>
      )}
      {committedMessage && (
        <p className={styles.releaseActionSuccess} role="status">
          {committedMessage}
        </p>
      )}
    </section>
  );
};

const sha256File = async (file: File): Promise<string> => {
  if (!globalThis.crypto?.subtle) {
    throw new Error('Браузер не поддерживает безопасный расчёт SHA-256 файла.');
  }
  const digest = await globalThis.crypto.subtle.digest(
    'SHA-256',
    await file.arrayBuffer(),
  );
  return Array.from(new Uint8Array(digest))
    .map(value => value.toString(16).padStart(2, '0'))
    .join('');
};

const CreateGoldenProgramAction = ({
  projectId,
  data,
  canCurateGolden,
  onCommitted,
}: {
  projectId: string;
  data: PushQualityGoldenPreflightV1;
  canCurateGolden: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [confirmed, setConfirmed] = useState(false);
  const [committedMessage, setCommittedMessage] = useState('');
  const operation = useIdempotentOperation(
    'golden-program-create',
    [projectId, data.profile.id],
  );
  const createDraft = useMutation({
    mutationFn: async () => {
      const attempt = await operation.prepare({
        projectId,
        profilePublicationId: data.profile.id,
        activeCatalogDigest: data.activeCatalogDigest,
        executionPlanDigest: data.profile.executionPlanDigest,
        evaluatorCount: data.activeLlmEvaluatorCount,
      }, {
        profilePublicationId: data.profile.id,
        activeCatalogDigest: data.activeCatalogDigest,
      });
      return createPushGoldenProgramDraft(
        projectId,
        data.profile.id,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async (draft) => {
      operation.complete();
      setConfirmed(false);
      setCommittedMessage(
        `Черновик ${compactHash(draft.id)} создан. Получаем актуальное состояние.`,
      );
      await onCommitted();
    },
  });

  return (
    <div className={styles.releaseAction} aria-labelledby="golden-create-heading">
      <div className={styles.releaseActionHeading}>
        <div>
          <h3 id="golden-create-heading">Создать черновик Golden-программы</h3>
          <p>
            Будут зафиксированы профиль v{data.profile.profileVersion}, точные
            версии {data.activeLlmEvaluatorCount} проверок и правила расчёта
            объёма. Реальные примеры на этом шаге не загружаются.
          </p>
        </div>
        <PushStatusBadge tone={canCurateGolden ? 'warning' : 'neutral'}>
          {canCurateGolden ? 'Нужно подтверждение' : 'Нет права куратора'}
        </PushStatusBadge>
      </div>
      <label className={styles.releaseConfirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canCurateGolden || createDraft.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>
          Подтверждаю выбранный профиль и состав всех активных LLM-проверок.
        </span>
      </label>
      <div className={styles.releaseActionFooter}>
        <PushButton
          appearance="primary"
          icon={<FolderPlus />}
          disabled={!canCurateGolden || !confirmed || createDraft.isPending}
          onClick={() => createDraft.mutate()}
        >
          {createDraft.isPending ? 'Создаём черновик…' : 'Создать программу'}
        </PushButton>
        {!canCurateGolden && (
          <span>Требуется действующее право куратора Golden для этого проекта.</span>
        )}
      </div>
      {createDraft.error && (
        <p className={styles.releaseActionError} role="alert">
          {commandErrorText(createDraft.error)}
        </p>
      )}
      {committedMessage && (
        <p className={styles.releaseActionSuccess} role="status">
          {committedMessage}
        </p>
      )}
    </div>
  );
};

const GoldenCorpusImportAction = ({
  projectId,
  data,
  canCurateGolden,
  onCommitted,
}: {
  projectId: string;
  data: PushQualityGoldenReleaseStatusV1;
  canCurateGolden: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const fileInputId = useId();
  const sourceCreatedAtInputId = useId();
  const [file, setFile] = useState<File | null>(null);
  const [fileInputKey, setFileInputKey] = useState(0);
  const [sourceCreatedAt, setSourceCreatedAt] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  const [committedMessage, setCommittedMessage] = useState('');
  const operation = useIdempotentOperation(
    'golden-corpus-import',
    [projectId, data.programId],
  );
  const fileError = file && !file.name.toLowerCase().endsWith('.csv')
    ? 'Выберите CSV-файл.'
    : file && file.size > GOLDEN_CORPUS_MAX_BYTES
      ? 'Файл превышает допустимый размер 10 МБ.'
      : '';
  const sourceInstant = sourceCreatedAt
    ? new Date(sourceCreatedAt)
    : null;
  const sourceTimeValid = Boolean(
    sourceInstant && !Number.isNaN(sourceInstant.valueOf()),
  );
  const ready = canCurateGolden && file && !fileError
    && sourceTimeValid && confirmed;
  const importCorpus = useMutation({
    mutationFn: async () => {
      if (!file || !sourceInstant || Number.isNaN(sourceInstant.valueOf())) {
        throw new Error('Выберите CSV-файл и укажите время создания источника.');
      }
      const fileSha256 = await sha256File(file);
      const sourceCreatedAtIso = sourceInstant.toISOString();
      const attempt = await operation.prepare({
        projectId,
        programId: data.programId,
        aggregateRevision: data.aggregateRevision,
        sourceCreatedAt: sourceCreatedAtIso,
        fileSha256,
        fileSize: file.size,
      }, {
        aggregateRevision: data.aggregateRevision,
        sourceCreatedAt: sourceCreatedAtIso,
        fileSha256,
      });
      return importPushGoldenCorpus(
        projectId,
        data.programId,
        data.aggregateRevision,
        file,
        sourceCreatedAtIso,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async (receipt) => {
      operation.complete();
      setFile(null);
      setFileInputKey(value => value + 1);
      setSourceCreatedAt('');
      setConfirmed(false);
      setCommittedMessage(
        `Импортировано ${receipt.rowCount} строк. К проверке пересечений: ${receipt.pendingNearSourceCount}.`,
      );
      await onCommitted();
    },
  });

  return (
    <div className={styles.releaseAction} aria-labelledby="golden-corpus-import-heading">
      <div className={styles.releaseActionHeading}>
        <div>
          <h3 id="golden-corpus-import-heading">Загрузить независимый корпус</h3>
          <p>
            CSV до 10 МБ с колонками id, insight_title, insight_description,
            push_title и push_text. Ответы проверок и эталонные метки в файл
            добавлять нельзя.
          </p>
        </div>
        <PushStatusBadge tone={canCurateGolden ? 'warning' : 'neutral'}>
          {canCurateGolden ? 'Файл будет зашифрован' : 'Нет права куратора'}
        </PushStatusBadge>
      </div>
      <div className={styles.releaseInputGrid}>
        <PushField
          label="CSV-файл"
          required
          validationState={fileError ? 'error' : 'none'}
          validationMessage={fileError || undefined}
          hint={file ? `${file.name} · ${Math.ceil(file.size / 1024)} КБ` : 'Максимум 10 МБ.'}
        >
          <input
            key={fileInputKey}
            id={fileInputId}
            className={styles.releaseNativeInput}
            type="file"
            accept=".csv,text/csv"
            disabled={!canCurateGolden || importCorpus.isPending}
            onChange={event => setFile(event.currentTarget.files?.[0] ?? null)}
          />
        </PushField>
        <PushField
          label="Время создания источника"
          required
          hint="Фактическое время, когда закрытый источник был сформирован."
        >
          <input
            id={sourceCreatedAtInputId}
            className={styles.releaseNativeInput}
            type="datetime-local"
            value={sourceCreatedAt}
            disabled={!canCurateGolden || importCorpus.isPending}
            onChange={event => setSourceCreatedAt(event.currentTarget.value)}
          />
        </PushField>
      </div>
      <label className={styles.releaseConfirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canCurateGolden || importCorpus.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>
          Подтверждаю, что источник новый, закрытый и не использовался при
          разработке проверок или в production-пилоте.
        </span>
      </label>
      <div className={styles.releaseActionFooter}>
        <PushButton
          appearance="primary"
          icon={<FileUp />}
          disabled={!ready || importCorpus.isPending}
          onClick={() => importCorpus.mutate()}
        >
          {importCorpus.isPending ? 'Проверяем и загружаем…' : 'Загрузить и проверить пересечения'}
        </PushButton>
      </div>
      {importCorpus.error && (
        <p className={styles.releaseActionError} role="alert">
          {commandErrorText(importCorpus.error)}
        </p>
      )}
      {committedMessage && (
        <p className={styles.releaseActionSuccess} role="status">
          {committedMessage}
        </p>
      )}
    </div>
  );
};

type GoldenOverlapDecision = 'ACCEPT_NOT_DUPLICATE' | 'EXCLUDE_DUPLICATE';

const GoldenOverlapReviewCard = ({
  projectId,
  programId,
  candidate,
  canReview,
  onCommitted,
}: {
  projectId: string;
  programId: string;
  candidate: PushQualityGoldenOverlapCandidateV1;
  canReview: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [decision, setDecision] = useState<GoldenOverlapDecision>(
    'ACCEPT_NOT_DUPLICATE',
  );
  const [rationale, setRationale] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  const operation = useIdempotentOperation(
    'golden-overlap-review',
    [projectId, programId, candidate.id],
  );
  const normalizedRationale = rationale.trim();
  const ready = canReview && confirmed && normalizedRationale.length >= 10;
  const review = useMutation({
    mutationFn: async () => {
      const attempt = await operation.prepare({
        projectId,
        programId,
        candidateId: candidate.id,
        candidateRevision: candidate.revision,
        decision,
        rationale: normalizedRationale,
      }, {
        candidateRevision: candidate.revision,
        decision,
      });
      return reviewPushGoldenOverlapCandidate(
        projectId,
        programId,
        candidate.id,
        candidate.revision,
        decision,
        normalizedRationale,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async () => {
      operation.complete();
      await onCommitted();
    },
  });
  const confirmation = decision === 'EXCLUDE_DUPLICATE'
    ? 'Подтверждаю, что строка является повтором и должна быть исключена из Golden-корпуса.'
    : 'Подтверждаю, что это самостоятельный пример и совпадение не означает повтор.';

  return (
    <article className={styles.overlapCard} aria-labelledby={`overlap-${candidate.id}`}>
      <div className={styles.overlapCardHeading}>
        <div>
          <h4 id={`overlap-${candidate.id}`}>
            Строка {candidate.sourceOrdinal}: {candidate.sourceKey}
          </h4>
          <span>{OVERLAP_SCOPE_LABELS[candidate.candidateScope]}</span>
        </div>
        <PushStatusBadge tone="warning">
          {(candidate.similarity * 100).toLocaleString('ru-RU', {
            maximumFractionDigits: 1,
          })}% сходства
        </PushStatusBadge>
      </div>
      <dl className={styles.overlapFacts}>
        <div>
          <dt>С чем найдено совпадение</dt>
          <dd>{candidate.candidateKey}</dd>
        </div>
        <div>
          <dt>Контрольная сумма</dt>
          <dd><code title={candidate.candidateHash}>{compactHash(candidate.candidateHash)}</code></dd>
        </div>
      </dl>
      <div className={styles.overlapDecisionGrid}>
        <PushField label="Решение" required>
          <PushSelect
            value={decision}
            disabled={!canReview || review.isPending}
            onChange={(_, value) => setDecision(value.value as GoldenOverlapDecision)}
          >
            <option value="ACCEPT_NOT_DUPLICATE">Оставить: это не повтор</option>
            <option value="EXCLUDE_DUPLICATE">Исключить как повтор</option>
          </PushSelect>
        </PushField>
        <PushField
          label="Обоснование"
          required
          hint="Не менее 10 символов; решение попадёт в неизменяемую историю."
          validationState={rationale.length > 0 && normalizedRationale.length < 10
            ? 'error' : 'none'}
          validationMessage={rationale.length > 0 && normalizedRationale.length < 10
            ? 'Добавьте конкретное обоснование длиной не менее 10 символов.'
            : undefined}
        >
          <PushTextarea
            rows={3}
            maxLength={2000}
            value={rationale}
            disabled={!canReview || review.isPending}
            onChange={(_, value) => setRationale(value.value)}
          />
        </PushField>
      </div>
      <label className={styles.releaseConfirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canReview || review.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>{confirmation}</span>
      </label>
      <div className={styles.releaseActionFooter}>
        <PushButton
          appearance={decision === 'EXCLUDE_DUPLICATE' ? 'secondary' : 'primary'}
          icon={decision === 'EXCLUDE_DUPLICATE' ? <XCircle /> : <ShieldCheck />}
          disabled={!ready || review.isPending}
          onClick={() => review.mutate()}
        >
          {review.isPending ? 'Сохраняем решение…' : 'Сохранить решение'}
        </PushButton>
      </div>
      {review.error && (
        <p className={styles.releaseActionError} role="alert">
          {commandErrorText(review.error)}
        </p>
      )}
    </article>
  );
};

const GoldenOverlapReviewQueue = ({
  projectId,
  programId,
  canReview,
  onCommitted,
}: {
  projectId: string;
  programId: string;
  canReview: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const candidates = useQuery({
    queryKey: ['push-quality', 'golden-overlap-candidates', projectId, programId],
    queryFn: () => listPushGoldenOverlapCandidates(projectId, programId),
  });
  const refresh = async () => {
    await candidates.refetch();
    await onCommitted();
  };
  const count = candidates.data?.length ?? 0;

  return (
    <div className={styles.releaseAction} aria-labelledby="golden-overlap-review-heading">
      <div className={styles.releaseActionHeading}>
        <div>
          <h3 id="golden-overlap-review-heading">Разобрать возможные совпадения</h3>
          <p>
            Система не показывает исходный текст и не принимает решение сама.
            Куратор проверяет только ссылки и контрольные суммы, затем явно
            оставляет пример или исключает его как повтор.
          </p>
        </div>
        <PushStatusBadge tone={count > 0 ? 'warning' : 'success'}>
          {candidates.isPending ? 'Загружаем…' : count > 0
            ? `${count} к решению` : 'Очередь пуста'}
        </PushStatusBadge>
      </div>
      {candidates.error && (
        <p className={styles.releaseActionError} role="alert">
          {commandErrorText(candidates.error)}
        </p>
      )}
      {!candidates.isPending && !candidates.error && count === 0 && (
        <p className={styles.overlapEmpty} role="status">
          Непроверенных совпадений нет. Корпус можно передавать на независимое
          подтверждение чистоты и последующую фиксацию.
        </p>
      )}
      {count > 0 && (
        <div className={styles.overlapList}>
          {candidates.data!.map(candidate => (
            <GoldenOverlapReviewCard
              key={candidate.id}
              projectId={projectId}
              programId={programId}
              candidate={candidate}
              canReview={canReview}
              onCommitted={refresh}
            />
          ))}
        </div>
      )}
      {!canReview && count > 0 && (
        <p className={styles.releaseActionError} role="status">
          Для решений требуется включённая серверная команда и действующее право
          куратора Golden.
        </p>
      )}
    </div>
  );
};

const MaterializeGoldenCandidateAction = ({
  projectId,
  data,
  canCurateGolden,
  onCommitted,
}: {
  projectId: string;
  data: PushQualityGoldenReleaseStatusV1;
  canCurateGolden: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [confirmed, setConfirmed] = useState(false);
  const [committedMessage, setCommittedMessage] = useState('');
  const operation = useIdempotentOperation(
    'golden-release-materialize',
    [projectId, data.programId],
  );
  const materialize = useMutation({
    mutationFn: async () => {
      const attempt = await operation.prepare({
        projectId,
        programId: data.programId,
        aggregateRevision: data.aggregateRevision,
        systemRecommendation: data.systemRecommendation,
        selectedItemCount: data.selectedItemCount,
        evaluatorCount: data.evaluatorCount,
      }, {
        aggregateRevision: data.aggregateRevision,
        systemRecommendation: data.systemRecommendation,
      });
      return materializePushGoldenReleaseCandidate(
        projectId,
        data.programId,
        data.aggregateRevision,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async (candidate) => {
      operation.complete();
      setConfirmed(false);
      setCommittedMessage(
        `Кандидат ${compactHash(candidate.candidateId)} создан. Получаем актуальный статус.`,
      );
      await onCommitted();
    },
  });

  return (
    <div className={styles.releaseAction} aria-labelledby="golden-materialize-heading">
      <div className={styles.releaseActionHeading}>
        <div>
          <h3 id="golden-materialize-heading">Создать неизменяемый кандидат</h3>
          <p>
            Система зафиксирует {data.selectedItemCount} примеров, итоговую разметку
            и точные версии {data.evaluatorCount} проверок. Изменить этот кандидат
            после создания нельзя.
          </p>
        </div>
        <PushStatusBadge tone={canCurateGolden ? 'warning' : 'neutral'}>
          {canCurateGolden ? 'Нужно подтверждение' : 'Нет права куратора'}
        </PushStatusBadge>
      </div>
      <label className={styles.releaseConfirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canCurateGolden || materialize.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>
          Подтверждаю, что общая волна закрыта и рекомендация системы относится
          к этой версии программы.
        </span>
      </label>
      <div className={styles.releaseActionFooter}>
        <PushButton
          appearance="primary"
          icon={<PackageCheck />}
          disabled={!canCurateGolden || !confirmed || materialize.isPending}
          onClick={() => materialize.mutate()}
        >
          {materialize.isPending ? 'Создаём кандидата…' : 'Создать кандидата'}
        </PushButton>
        {!canCurateGolden && (
          <span>Требуется действующее право куратора Golden для этого проекта.</span>
        )}
      </div>
      {materialize.error && (
        <p className={styles.releaseActionError} role="alert">
          {commandErrorText(materialize.error)}
        </p>
      )}
      {committedMessage && (
        <p className={styles.releaseActionSuccess} role="status">
          {committedMessage}
        </p>
      )}
    </div>
  );
};

const QaLeadGoldenDecisionAction = ({
  projectId,
  data,
  canDecide,
  onCommitted,
}: {
  projectId: string;
  data: PushQualityGoldenReleaseStatusV1;
  canDecide: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [rationale, setRationale] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  const [committedMessage, setCommittedMessage] = useState('');
  const candidateId = data.candidateId!;
  const operation = useIdempotentOperation(
    'golden-release-decision',
    [projectId, data.programId, candidateId],
  );
  const normalizedRationale = rationale.trim();
  const ready = canDecide && confirmed && normalizedRationale.length >= 10;
  const decision = useMutation({
    mutationFn: async (verdict: 'APPROVED' | 'REJECTED') => {
      const command = { verdict, rationale: normalizedRationale } as const;
      const attempt = await operation.prepare({
        projectId,
        programId: data.programId,
        candidateId,
        aggregateRevision: data.aggregateRevision,
        releaseHash: data.releaseHash,
        ...command,
      }, {
        candidateId,
        aggregateRevision: data.aggregateRevision,
        releaseHash: data.releaseHash,
      });
      return decidePushGoldenReleaseCandidate(
        projectId,
        data.programId,
        candidateId,
        data.aggregateRevision,
        command,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async (result) => {
      operation.complete();
      setConfirmed(false);
      setCommittedMessage(result.verdict === 'APPROVED'
        ? 'Решение сохранено: Golden-набор опубликован.'
        : 'Решение сохранено: кандидат отклонён, программа остановлена.');
      await onCommitted();
    },
  });

  return (
    <div className={styles.releaseAction} aria-labelledby="golden-decision-heading">
      <div className={styles.releaseActionHeading}>
        <div>
          <h3 id="golden-decision-heading">Окончательное решение QA-лида</h3>
          <p>
            Одобрение зафиксирует CLEAN и опубликует ровно этот кандидат.
            Отклонение остановит программу без изменения первичных голосов.
          </p>
        </div>
        <PushStatusBadge tone={canDecide ? 'warning' : 'neutral'}>
          {canDecide ? 'Решение необратимо' : 'Нет права QA-лида'}
        </PushStatusBadge>
      </div>
      <PushField
        label="Обоснование решения"
        required
        hint="Не менее 10 символов; текст сохранится в неизменяемой истории."
        validationState={rationale.length > 0 && normalizedRationale.length < 10
          ? 'error' : 'none'}
        validationMessage={rationale.length > 0 && normalizedRationale.length < 10
          ? 'Добавьте конкретное обоснование длиной не менее 10 символов.'
          : undefined}
      >
        <PushTextarea
          rows={3}
          maxLength={2000}
          value={rationale}
          disabled={!canDecide || decision.isPending}
          onChange={(_, value) => setRationale(value.value)}
        />
      </PushField>
      <label className={styles.releaseConfirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canDecide || decision.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>
          Подтверждаю, что проверил системную рекомендацию, состав, происхождение,
          разметку и контрольную сумму кандидата.
        </span>
      </label>
      <div className={styles.releaseActionFooter}>
        <PushButton
          appearance="primary"
          icon={<ShieldCheck />}
          disabled={!ready || decision.isPending}
          onClick={() => decision.mutate('APPROVED')}
        >
          {decision.isPending ? 'Сохраняем решение…' : 'Одобрить и опубликовать'}
        </PushButton>
        <PushButton
          appearance="secondary"
          icon={<XCircle />}
          disabled={!ready || decision.isPending}
          onClick={() => decision.mutate('REJECTED')}
        >
          Отклонить кандидат
        </PushButton>
        {!canDecide && (
          <span>Требуется действующее право QA-лида для этого проекта.</span>
        )}
      </div>
      {decision.error && (
        <p className={styles.releaseActionError} role="alert">
          {commandErrorText(decision.error)}
        </p>
      )}
      {committedMessage && (
        <p className={styles.releaseActionSuccess} role="status">
          {committedMessage}
        </p>
      )}
    </div>
  );
};

const GoldenReleaseActions = ({
  projectId,
  data,
  capabilities,
  onCommitted,
}: {
  projectId: string;
  data: PushQualityGoldenReleaseStatusV1;
  capabilities?: ReleaseActionCapabilities;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const canMaterialize = data.status === 'LABELING'
    && data.systemRecommendation === 'READY_TO_PUBLISH'
    && !data.candidateId;
  const canRecordDecision = data.status === 'READY_TO_PUBLISH'
    && Boolean(data.candidateId)
    && !data.qaLeadVerdict;
  if (!canMaterialize && !canRecordDecision) return null;

  if (!capabilities?.commandsEnabled) {
    return (
      <div className={styles.releaseActionsUnavailable} role="status">
        <strong>Записывающие действия пока выключены</strong>
        <span>
          Состояние можно проверять, но серверный флаг команд должен быть включён
          отдельным контролируемым развёртыванием.
        </span>
      </div>
    );
  }
  return canMaterialize ? (
    <MaterializeGoldenCandidateAction
      projectId={projectId}
      data={data}
      canCurateGolden={capabilities.canCurateGolden}
      onCommitted={onCommitted}
    />
  ) : (
    <QaLeadGoldenDecisionAction
      projectId={projectId}
      data={data}
      canDecide={capabilities.canDecide}
      onCommitted={onCommitted}
    />
  );
};

const GoldenReleaseProgress = ({
  projectId,
  programId,
  preflight,
  data,
  loading,
  error,
  capabilities,
  onCommitted,
}: {
  projectId: string;
  programId?: string | null;
  preflight: PushQualityGoldenPreflightV1;
  data?: PushQualityGoldenReleaseStatusV1;
  loading: boolean;
  error: unknown;
  capabilities?: ReleaseActionCapabilities;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const published = data?.status === 'PUBLISHED';
  const rejected = data?.qaLeadVerdict === 'REJECTED';
  const queuesAvailable = Boolean(data && [
    'LABELING', 'READY_TO_PUBLISH', 'PUBLISHED',
  ].includes(data.status));
  const corpusImportRequired = data?.status === 'REGISTRY_FROZEN'
    && data.sourceItemCount === 0
    && data.pendingNearDuplicateCount === 0;
  const corpusReadyForOverlapReview = data?.status === 'REGISTRY_FROZEN'
    && data.pendingNearDuplicateCount > 0;
  return (
    <section className={styles.releaseSection} aria-labelledby="golden-release-heading">
      <div className={styles.sectionHeading}>
        <h2 id="golden-release-heading">Путь к опубликованному Golden-набору</h2>
        <p>Рекомендация системы и решение QA-лида показаны раздельно.</p>
      </div>
      {!programId ? (
        <>
          <div className={styles.releaseEmpty}>
            <PushStatusBadge tone={preflight.draftStatus === 'READY_TO_CREATE'
              ? 'informative' : 'neutral'}>
              Не начато
            </PushStatusBadge>
            <span>{preflight.draftStatus === 'READY_TO_CREATE'
              ? 'Предварительные условия выполнены; можно зафиксировать черновик программы.'
              : 'Для выбранного профиля ещё нет программы. Сначала устраните условия создания черновика.'}</span>
          </div>
          {preflight.draftStatus === 'READY_TO_CREATE' && (
            capabilities?.commandsEnabled ? (
              <CreateGoldenProgramAction
                projectId={projectId}
                data={preflight}
                canCurateGolden={capabilities.canCurateGolden}
                onCommitted={onCommitted}
              />
            ) : (
              <div className={styles.releaseActionsUnavailable} role="status">
                <strong>Создание программы пока выключено</strong>
                <span>
                  Предварительные условия выполнены, но серверный флаг команд
                  включается только отдельным контролируемым развёртыванием.
                </span>
              </div>
            )
          )}
        </>
      ) : loading ? (
        <div className={styles.releaseEmpty} aria-live="polite">
          <PushStatusBadge tone="informative">Загрузка</PushStatusBadge>
          <span>Получаем фактическое состояние программы.</span>
        </div>
      ) : error || !data ? (
        <div className={styles.releaseEmpty} role="status">
          <PushStatusBadge tone="warning">Недоступно</PushStatusBadge>
          <span>{errorText(error)}</span>
        </div>
      ) : (
        <>
          <div className={styles.releaseHeadline}>
            <div>
              <span>Текущее состояние</span>
              <strong>{PROGRAM_STATUS_LABELS[data.status] ?? data.status}</strong>
            </div>
            <PushStatusBadge tone={published
              ? 'success'
              : rejected || data.status === 'CANCELLED' ? 'danger' : 'informative'}>
              {published ? 'Опубликовано' : rejected ? 'Отклонено' : 'В работе'}
            </PushStatusBadge>
          </div>
          <ol className={styles.releaseSteps}>
            <li data-complete={String(!['DRAFT', 'REGISTRY_FROZEN'].includes(data.status))}>
              <span>1</span>
              <div><strong>Независимый корпус</strong><small>Без пересечений, состав зафиксирован</small></div>
            </li>
            <li data-complete={String(['READY_TO_PUBLISH', 'PUBLISHED'].includes(data.status))}>
              <span>2</span>
              <div>
                <strong>Двойная разметка</strong>
                <small>{data.selectedItemCount || '—'} примеров × {data.evaluatorCount} проверок</small>
              </div>
            </li>
            <li data-complete={String(Boolean(data.candidateId))}>
              <span>3</span>
              <div>
                <strong>Неизменяемый кандидат</strong>
                <small>{data.candidateId ? compactHash(data.candidateId) : 'Ещё не создан'}</small>
              </div>
            </li>
            <li data-complete={String(Boolean(data.qaLeadVerdict))}>
              <span>4</span>
              <div>
                <strong>Решение QA-лида</strong>
                <small>{data.qaLeadVerdict === 'APPROVED'
                  ? 'Одобрено'
                  : data.qaLeadVerdict === 'REJECTED' ? 'Отклонено' : 'Ожидается'}</small>
              </div>
            </li>
          </ol>
          <dl className={styles.releaseFacts}>
            <div>
              <dt>Рекомендация системы</dt>
              <dd>{data.systemRecommendation
                ? RECOMMENDATION_LABELS[data.systemRecommendation] ?? data.systemRecommendation
                : 'Ещё не рассчитана'}</dd>
            </div>
            <div>
              <dt>Вердикт QA-лида</dt>
              <dd>{data.qaLeadVerdict === 'APPROVED'
                ? 'Одобрить и опубликовать'
                : data.qaLeadVerdict === 'REJECTED' ? 'Отклонить' : 'Ещё не вынесен'}</dd>
            </div>
            <div>
              <dt>Версия набора</dt>
              <dd>{data.revisionId ? compactHash(data.revisionId) : 'Ещё не создана'}</dd>
            </div>
            <div>
              <dt>Контрольная сумма</dt>
              <dd>{data.releaseHash ? compactHash(data.releaseHash) : 'Ещё не рассчитана'}</dd>
            </div>
          </dl>
          <PushGoldenWorkflowActions
            projectId={projectId}
            preflight={preflight}
            data={data}
            capabilities={capabilities}
            onCommitted={onCommitted}
          />
          {corpusImportRequired && (
            capabilities?.commandsEnabled ? (
              <GoldenCorpusImportAction
                projectId={projectId}
                data={data}
                canCurateGolden={capabilities.canCurateGolden}
                onCommitted={onCommitted}
              />
            ) : (
              <div className={styles.releaseActionsUnavailable} role="status">
                <strong>Загрузка корпуса пока выключена</strong>
                <span>
                  Реестр уже зафиксирован, но загрузка независимого CSV доступна
                  только после отдельного включения серверных команд.
                </span>
              </div>
            )
          )}
          {corpusReadyForOverlapReview && (
            <GoldenOverlapReviewQueue
              projectId={projectId}
              programId={data.programId}
              canReview={Boolean(
                capabilities?.commandsEnabled && capabilities.canCurateGolden,
              )}
              onCommitted={onCommitted}
            />
          )}
          {queuesAvailable && (
            <div className={styles.releaseQueueLink}>
              <div>
                <strong>Слепые очереди Golden-разметки</strong>
                <span>
                  Откройте только те задания, которые сервер назначил текущему
                  разметчику или арбитру для этой программы.
                </span>
              </div>
              <PushButton
                as="a"
                appearance="secondary"
                icon={<ClipboardList />}
                href={`/ai-agent-testing/push-quality/annotation-batches?${new URLSearchParams({
                  projectId,
                  goldenProgramId: data.programId,
                })}`}
              >
                Открыть очереди
              </PushButton>
            </div>
          )}
          <GoldenReleaseActions
            projectId={projectId}
            data={data}
            capabilities={capabilities}
            onCommitted={onCommitted}
          />
        </>
      )}
    </section>
  );
};

const GoldenEvaluatorTable = ({
  data,
  evaluators,
}: {
  data: PushQualityGoldenPreflightV1;
  evaluators: PushQualityGoldenEvaluatorPreflightV1[];
}) => (
  <section className={styles.evaluatorsSection} aria-labelledby="golden-evaluators-heading">
    <div className={styles.sectionHeading}>
      <h2 id="golden-evaluators-heading">Проверки в Golden-программе</h2>
      <p>{evaluators.length} из {data.activeLlmEvaluatorCount} проверок по текущему фильтру.</p>
    </div>
    <div className={styles.tableScroller}>
      <table>
        <caption>Точные версии и готовность активных LLM-проверок</caption>
        <thead>
          <tr>
            <th scope="col">Проверка</th>
            <th scope="col">Семейство</th>
            <th scope="col">Версия</th>
            <th scope="col">Профиль</th>
            <th scope="col">Политика</th>
            <th scope="col">План новых примеров</th>
            <th scope="col">Риск</th>
            <th scope="col">Готовность</th>
          </tr>
        </thead>
        <tbody>
          {evaluators.map(evaluator => {
            const status = evaluatorStatus(evaluator);
            return (
              <tr key={evaluator.evaluatorCode}>
                <th scope="row">
                  <span>{evaluator.label}</span>
                  <code>{evaluator.evaluatorCode}</code>
                </th>
                <td>{evaluator.familyCode}</td>
                <td><EvaluatorVersion evaluator={evaluator} /></td>
                <td>
                  <PushStatusBadge tone={evaluator.profileBindingExact ? 'success' : 'danger'}>
                    {evaluator.profileBindingExact ? 'Совпадает' : 'Расхождение'}
                  </PushStatusBadge>
                </td>
                <td>
                  <PushStatusBadge tone={evaluator.publishedPolicyAvailable ? 'success' : 'warning'}>
                    {evaluator.publishedPolicyAvailable ? 'Опубликована' : 'Отсутствует'}
                  </PushStatusBadge>
                </td>
                <td>
                  <span>{evaluator.requiredNewItems} из {evaluator.plannedTargetItems}</span>
                  <span className={styles.priorEvidence}>
                    Ранее: {evaluator.existingAdjudicatedItems}, не учитываются
                  </span>
                </td>
                <td>{RISK_LABELS[evaluator.systemRiskRecommendation]
                  ?? evaluator.systemRiskRecommendation}</td>
                <td><PushStatusBadge tone={status.tone}>{status.label}</PushStatusBadge></td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
    <div className={styles.mobileList} aria-label="Проверки в Golden-программе">
      {evaluators.map(evaluator => {
        const status = evaluatorStatus(evaluator);
        return (
          <article key={evaluator.evaluatorCode} className={styles.mobileEvaluator}>
            <div className={styles.mobileEvaluatorHeading}>
              <div><strong>{evaluator.label}</strong><code>{evaluator.evaluatorCode}</code></div>
              <PushStatusBadge tone={status.tone}>{status.label}</PushStatusBadge>
            </div>
            <dl>
              <div><dt>Семейство</dt><dd>{evaluator.familyCode}</dd></div>
              <div><dt>Текущая версия</dt><dd>v{evaluator.currentVersionNumber}</dd></div>
              <div><dt>Рабочая версия</dt><dd>v{evaluator.productionVersionNumber ?? '—'}</dd></div>
              <div><dt>Профиль</dt><dd>{evaluator.profileBindingExact ? 'Совпадает' : 'Расхождение'}</dd></div>
              <div><dt>Статистическая политика</dt><dd>{evaluator.publishedPolicyAvailable ? 'Опубликована' : 'Отсутствует'}</dd></div>
              <div><dt>Новые примеры</dt><dd>{evaluator.requiredNewItems} из {evaluator.plannedTargetItems}</dd></div>
              <div><dt>Риск</dt><dd>{RISK_LABELS[evaluator.systemRiskRecommendation]}</dd></div>
            </dl>
          </article>
        );
      })}
    </div>
  </section>
);

export const PushGoldenProgramPage: React.FC = () => {
  const { navigate, replace, search } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [selectedProfileKey, setSelectedProfileKey] = useState('');
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState<EvaluatorFilter>('ALL');

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });
  const profiles = useQuery({
    queryKey: ['push-golden-profiles', projectId],
    queryFn: () => listPushEvaluationProfiles(projectId),
    enabled: Boolean(projectId),
    retry: false,
    ...pushIdentityQuery,
  });
  const selectedProfile = profiles.data?.find(
    profile => `${profile.id}:${profile.version}` === selectedProfileKey,
  );
  const publication = useQuery({
    queryKey: [
      'push-golden-profile-publication',
      projectId,
      selectedProfile?.id,
      selectedProfile?.version,
    ],
    queryFn: () => getPushEvaluatorProfileV1Publication(
      projectId,
      selectedProfile!.id,
      selectedProfile!.version,
    ),
    enabled: Boolean(projectId && selectedProfile),
    retry: false,
    ...pushIdentityQuery,
  });
  const preflight = useQuery({
    queryKey: ['push-golden-program-preflight', projectId, publication.data?.id],
    queryFn: () => getPushGoldenProgramPreflight(projectId, publication.data!.id),
    enabled: Boolean(projectId && publication.data?.id),
    retry: false,
    ...pushIdentityQuery,
  });
  const latestProgramId = preflight.data?.existingEvidence.latestProgramId;
  const releaseStatus = useQuery({
    queryKey: ['push-golden-release-status', projectId, latestProgramId],
    queryFn: () => getPushGoldenReleaseStatus(projectId, latestProgramId!),
    enabled: Boolean(projectId && latestProgramId),
    retry: false,
    ...pushIdentityQuery,
  });
  const releaseCapabilities = useQuery({
    queryKey: ['push-golden-release-capabilities', projectId],
    queryFn: ({ signal }) => getPushEvaluatorQualityRuntimeCapabilities(
      projectId,
      signal,
    ),
    enabled: Boolean(projectId),
    retry: false,
    staleTime: 30_000,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) {
      setProjectId(next);
      setSelectedProfileKey('');
    }
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) {
      replace(`/ai-agent-testing/push-quality/datasets/golden?projectId=${encodeURIComponent(next)}`);
    }
  }, [
    projectId,
    projects.data,
    replace,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  useEffect(() => {
    if (!profiles.data?.length || selectedProfileKey) return;
    const initial = profiles.data.find(profile => profile.defaultProfile) ?? profiles.data[0];
    setSelectedProfileKey(`${initial.id}:${initial.version}`);
  }, [profiles.data, selectedProfileKey]);

  const visibleEvaluators = useMemo(() => (
    (preflight.data?.evaluators ?? [])
      .filter(evaluator => evaluatorMatches(evaluator, query))
      .filter(evaluator => filter === 'ALL'
        || (filter === 'ATTENTION' && evaluatorNeedsAttention(evaluator))
        || (filter === 'READY' && !evaluatorNeedsAttention(evaluator)))
      .sort((left, right) => {
        const attentionDelta = Number(evaluatorNeedsAttention(right))
          - Number(evaluatorNeedsAttention(left));
        return attentionDelta || left.evaluatorCode.localeCompare(right.evaluatorCode, 'en');
      })
  ), [filter, preflight.data?.evaluators, query]);

  const changeProject = (next: string) => {
    setProjectId(next);
    setSelectedProfileKey('');
    setStoredProjectId(next || null);
    navigate(`/ai-agent-testing/push-quality/datasets/golden${
      next ? `?projectId=${encodeURIComponent(next)}` : ''
    }`);
  };

  const retry = () => {
    void profiles.refetch();
    void publication.refetch();
    void preflight.refetch();
    void releaseCapabilities.refetch();
    if (latestProgramId) void releaseStatus.refetch();
  };

  const loading = projects.isLoading || profiles.isLoading
    || publication.isLoading || preflight.isLoading;
  const failure = projects.error ?? profiles.error ?? publication.error ?? preflight.error;
  const data = preflight.data;

  return (
    <PushQualitySectionShell
      activeSection="datasets"
      title="Golden-набор LLM-проверок"
      projectId={projectId}
      onProjectChange={changeProject}
      navigationActions={(
        <PushButton
          as="a"
          appearance="subtle"
          icon={<ArrowLeft />}
          href={`/ai-agent-testing/push-quality/datasets?projectId=${encodeURIComponent(projectId)}`}
        >
          К датасетам
        </PushButton>
      )}
      actions={(
        <PushButton
          appearance="secondary"
          icon={<RefreshCw />}
          disabled={!projectId || loading}
          onClick={retry}
        >
          Обновить
        </PushButton>
      )}
    >
      <main
        className={styles.workspace}
        data-push-golden-program={releaseCapabilities.data?.commandsEnabled
          ? 'commands-enabled' : 'read-only'}
      >
        <header className={styles.intro}>
          <div>
            <h2>Готовность независимого Golden-набора</h2>
            <p>
              Здесь собраны точные версии всех активных LLM-проверок, требования к
              разметке и условия, которые нужно выполнить до создания неизменяемой
              контрольной выборки.
            </p>
          </div>
          <PushStatusBadge tone={releaseCapabilities.data?.commandsEnabled
            ? 'success' : 'informative'}>
            {releaseCapabilities.data?.commandsEnabled
              ? 'Команды доступны' : 'Только чтение'}
          </PushStatusBadge>
        </header>

        {!projectId ? (
          <PushPageState
            kind="empty"
            title="Выберите проект"
            description="Golden-программа создаётся отдельно для каждого проекта."
          />
        ) : loading ? (
          <PushPageState
            kind="loading"
            title="Проверяем готовность Golden-программы"
            description="Сверяем профиль, версии, политики, участников и существующие данные."
          />
        ) : failure ? (
          <PushPageState
            kind="error"
            title="Не удалось проверить готовность"
            description={errorText(failure)}
            actionLabel="Повторить"
            onAction={retry}
          />
        ) : !profiles.data?.length ? (
          <PushPageState
            kind="empty"
            title="Нет опубликованного профиля"
            description="Сначала опубликуйте профиль с точными версиями проверок."
          />
        ) : data ? (
          <div className={styles.content}>
            <PushFeedbackBanner
              intent={data.status === 'READY_TO_CREATE' ? 'success' : 'warning'}
              title={data.status === 'READY_TO_CREATE'
                ? 'Программа готова к созданию'
                : 'Создание Golden-набора пока заблокировано'}
            >
              <PushFeedbackBody>
                {data.status === 'READY_TO_CREATE'
                  ? 'Все предварительные условия выполнены. Финальное решение остаётся за QA-лидом.'
                  : `Сначала устраните блокирующие условия: ${data.blockers.length}. Записывающие действия отключены.`}
              </PushFeedbackBody>
            </PushFeedbackBanner>

            <div className={styles.profileToolbar} aria-label="Параметры Golden-программы">
              <PushField label="Опубликованный профиль">
                <PushSelect
                  size="small"
                  value={selectedProfileKey}
                  onChange={(_, option) => setSelectedProfileKey(option.value)}
                >
                  {profiles.data.map(profile => (
                    <option key={`${profile.id}:${profile.version}`} value={`${profile.id}:${profile.version}`}>
                      {profile.name} · v{profile.version}{profile.defaultProfile ? ' · по умолчанию' : ''}
                    </option>
                  ))}
                </PushSelect>
              </PushField>
              <PushField label="Поиск проверки">
                <PushInput
                  size="small"
                  value={query}
                  placeholder="Название, код или семейство"
                  onChange={(_, input) => setQuery(input.value)}
                />
              </PushField>
              <PushField label="Готовность">
                <PushSelect
                  size="small"
                  value={filter}
                  onChange={(_, option) => setFilter(option.value as EvaluatorFilter)}
                >
                  <option value="ALL">Все проверки</option>
                  <option value="ATTENTION">Требуют внимания</option>
                  <option value="READY">Готовы к плану</option>
                </PushSelect>
              </PushField>
            </div>

            <GoldenSummary data={data} />

            <GoldenQualityPolicyProgress
              projectId={projectId}
              data={data}
              capabilities={releaseCapabilities.data}
              onCommitted={async () => {
                await preflight.refetch();
              }}
            />

            <GoldenReleaseProgress
              projectId={projectId}
              programId={data.existingEvidence.latestProgramId}
              preflight={data}
              data={releaseStatus.data}
              loading={releaseStatus.isLoading}
              error={releaseStatus.error}
              capabilities={releaseCapabilities.data}
              onCommitted={async () => {
                await preflight.refetch();
                if (latestProgramId) await releaseStatus.refetch();
              }}
            />

            <div className={styles.twoColumn}>
              <GoldenPolicy data={data} />
              <GoldenParticipants data={data} />
            </div>

            <GoldenBlockers data={data} />

            {visibleEvaluators.length ? (
              <GoldenEvaluatorTable data={data} evaluators={visibleEvaluators} />
            ) : (
              <PushPageState
                kind="no-results"
                title="Проверки не найдены"
                description="Измените запрос или фильтр готовности."
                variant="compact"
              />
            )}

            <footer className={styles.provenance}>
              <span>Профиль v{data.profile.profileVersion}</span>
              <code title={data.profile.executionPlanDigest}>
                план {compactHash(data.profile.executionPlanDigest)}
              </code>
              <code title={data.activeCatalogDigest}>
                каталог {compactHash(data.activeCatalogDigest)}
              </code>
              <span>Проверено {new Date(data.generatedAt).toLocaleString('ru-RU')}</span>
            </footer>
          </div>
        ) : null}
      </main>
    </PushQualitySectionShell>
  );
};
