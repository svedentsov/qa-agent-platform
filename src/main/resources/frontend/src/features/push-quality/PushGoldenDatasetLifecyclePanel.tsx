import { useMutation, useQuery } from '@tanstack/react-query';
import {
  ClipboardList,
  FileUp,
  PackageCheck,
  ShieldCheck,
  XCircle,
} from 'lucide-react';
import { useId, useState } from 'react';
import {
  attestPushGoldenDatasetCorpus,
  assessPushGoldenDatasetReadiness,
  claimPushGoldenDatasetAssignment,
  freezePushGoldenDatasetCorpus,
  getCurrentPushGoldenDatasetWave,
  importPushGoldenDatasetCorpus,
  listPushGoldenDatasetOverlapCandidates,
  reviewPushGoldenDatasetOverlapCandidate,
  startPushGoldenDatasetWave,
  submitPushGoldenDatasetVote,
} from './pushGoldenProgramApi';
import type {
  PushQualityGoldenDatasetV1,
  PushQualityGoldenDatasetAssignmentV1,
  PushQualityGoldenDatasetReadinessV1,
  PushQualityGoldenDatasetWaveV1,
  PushQualityGoldenDatasetOverlapCandidateV1,
} from './pushEvaluatorQualityApiContract.generated';
import { pushIdentityQuery } from './pushQualityQueryKeys';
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
} from './PushQualityPlatformUi';
import {
  PushGoldenDatasetRegistryAction,
} from './PushGoldenWorkflowActions';
import { PushGoldenAiDatasetRegistryAction } from './PushGoldenAiDatasetRegistryAction';
import { useIdempotentOperation } from './useIdempotentOperation';
import styles from './PushGoldenDatasetLifecyclePanel.module.css';
import { PushGoldenPublicationPanel } from './PushGoldenPublicationPanel';

const DATASET_STATUS_LABELS: Record<string, string> = {
  DRAFT: 'Черновик',
  REGISTRY_FROZEN: 'Роли зафиксированы',
  CORPUS_IMPORTED: 'Источник загружен',
  CORPUS_FROZEN: 'Корпус зафиксирован',
  LABELING: 'Разметка',
  INSUFFICIENT_EVIDENCE: 'Нужно больше данных',
  READY_TO_PUBLISH: 'Готов к публикации',
  PUBLISHED: 'Опубликован',
  BLOCKED: 'Заблокирован',
  CANCELLED: 'Отменён',
  SUPERSEDED: 'Заменён',
};

const DATASET_PROGRESS_TIME = new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
});

const formatDatasetProgressTime = (value: string): string => {
  const timestamp = new Date(value);
  return Number.isNaN(timestamp.getTime())
    ? 'Время не указано'
    : DATASET_PROGRESS_TIME.format(timestamp);
};

const datasetProgressGuidance = (
  dataset: PushQualityGoldenDatasetV1,
): { reason: string; nextStep: string } => {
  switch (dataset.status) {
    case 'DRAFT':
      return {
        reason: 'Роли и границы набора ещё не зафиксированы.',
        nextStep: 'Зафиксировать независимых участников и версию проверки.',
      };
    case 'REGISTRY_FROZEN':
      return {
        reason: dataset.sourceItemCount === 0
          ? 'Источник ещё не загружен.'
          : 'Импорт источника ещё не подтверждён сервером.',
        nextStep: 'Импортировать проверенный источник этой проверки.',
      };
    case 'CORPUS_IMPORTED':
      if (dataset.pendingOverlapCount > 0) {
        return {
          reason: `Ожидают решения пересечения: ${dataset.pendingOverlapCount}.`,
          nextStep: 'Завершить проверку пересечений.',
        };
      }
      if (dataset.sourceItemCount < dataset.requiredTarget) {
        return {
          reason: `Не хватает ${dataset.requiredTarget - dataset.sourceItemCount} уникальных строк.`,
          nextStep: 'Добавить новые уникальные строки.',
        };
      }
      if (dataset.contaminationStatus !== 'CLEAN') {
        return {
          reason: 'Нет актуального подтверждения чистоты источника.',
          nextStep: 'Проверить изоляцию и записать подтверждение чистоты.',
        };
      }
      return {
        reason: 'Корпус проверен, но ещё не зафиксирован.',
        nextStep: 'Зафиксировать корпус для слепой разметки.',
      };
    case 'CORPUS_FROZEN':
      return {
        reason: 'Первая волна разметки ещё не запущена.',
        nextStep: 'Запустить независимую слепую A/B-разметку.',
      };
    case 'LABELING':
      return {
        reason: dataset.labeledCount < dataset.requiredTarget
          ? `Готово ${dataset.labeledCount} из ${dataset.requiredTarget} эталонных меток.`
          : 'Текущая волна размечена, готовность ещё не зафиксирована.',
        nextStep: dataset.labeledCount < dataset.requiredTarget
          ? 'Завершить A/B-разметку и арбитраж текущей волны.'
          : 'Рассчитать готовность по зафиксированной политике.',
      };
    case 'INSUFFICIENT_EVIDENCE':
      return {
        reason: 'Готовность ниже зафиксированного порога.',
        nextStep: dataset.labeledCount < dataset.maximumTarget
          ? 'Добавить следующую независимую волну без сброса прогресса.'
          : 'Сохранить отрицательный результат или создать новую ревизию источника.',
      };
    case 'READY_TO_PUBLISH':
      return {
        reason: 'Ожидаются неизменяемая ревизия, контроль и решение.',
        nextStep: 'Создать ревизию и выполнить независимый контроль на отложенной выборке.',
      };
    case 'PUBLISHED':
      return {
        reason: 'Задержек нет — набор опубликован.',
        nextStep: 'Следить за изменением версии, данных и подтверждений качества.',
      };
    case 'BLOCKED':
      return {
        reason: 'Конвейер остановлен серверным защитным условием.',
        nextStep: 'Устранить точную причину из подтверждений и продолжить с контрольной точки.',
      };
    case 'CANCELLED':
      return {
        reason: 'Работа с набором отменена.',
        nextStep: 'Создать новый набор только при подтверждённой необходимости.',
      };
    case 'SUPERSEDED':
      return {
        reason: 'Набор заменён более новой ревизией.',
        nextStep: 'Открыть актуальный набор этой проверки.',
      };
    default:
      return {
        reason: 'Состояние требует уточнения по API.',
        nextStep: 'Обновить данные и проверить серверные подтверждения.',
      };
  }
};

const GoldenDatasetProgressGuidance = ({ dataset }: {
  dataset: PushQualityGoldenDatasetV1;
}) => {
  const guidance = datasetProgressGuidance(dataset);
  return (
    <div
      className={styles.datasetProgressGuidance}
      aria-label={`Ход работы ${dataset.evaluatorCode}`}
    >
      <span>Последнее изменение</span>
      <time dateTime={dataset.updatedAt}>
        {formatDatasetProgressTime(dataset.updatedAt)}
      </time>
      <span>Причина ожидания</span>
      <p>{guidance.reason}</p>
      <span>Следующий шаг</span>
      <strong>{guidance.nextStep}</strong>
    </div>
  );
};

const OVERLAP_SCOPE_LABELS: Record<string, string> = {
  WORK_SYSTEM: 'Рабочая система',
  EXISTING_DATASET: 'Существующий набор данных',
  PRODUCTION_RUN: 'Рабочий прогон',
  OTHER_GOLDEN_CORPUS: 'Другой Golden-набор',
  IMPORT_CORPUS: 'Текущая загрузка',
  LEGACY_GOLDEN: 'Ранее созданный общий Golden-корпус',
  OTHER_GOLDEN_DATASET: 'Другой независимый Golden-набор',
  IMPORT_ARTIFACT: 'Предыдущая загрузка этого набора',
};

const compactHash = (value: string): string => `${value.slice(0, 10)}…${value.slice(-6)}`;

export type ReleaseActionCapabilities = {
  commandsEnabled: boolean;
  canCurateGolden: boolean;
  canDecide: boolean;
  canPinBaseline: boolean;
  canAnnotate: boolean;
  canAdjudicate: boolean;
};

const commandErrorText = (error: unknown): string => error instanceof Error
  ? error.message
  : 'Команда не выполнена. Обновите состояние и повторите действие.';

const GOLDEN_CORPUS_MAX_BYTES = 10 * 1024 * 1024;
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

const GoldenCorpusImportAction = ({
  projectId,
  dataset,
  canCurateGolden,
  onCommitted,
}: {
  projectId: string;
  dataset: PushQualityGoldenDatasetV1;
  canCurateGolden: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const headingId = useId();
  const fileInputId = useId();
  const sourceCreatedAtInputId = useId();
  const [file, setFile] = useState<File | null>(null);
  const [fileInputKey, setFileInputKey] = useState(0);
  const [sourceCreatedAt, setSourceCreatedAt] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  const [committedMessage, setCommittedMessage] = useState('');
  const ownerId = dataset.id;
  const aggregateRevision = dataset.aggregateRevision;
  const operation = useIdempotentOperation(
    'golden-dataset-corpus-import',
    [projectId, ownerId],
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
  const sourceCutoff = dataset?.sourceCutoffAt
    ? new Date(dataset.sourceCutoffAt)
    : null;
  const sourceCutoffValid = Boolean(
    sourceCutoff && !Number.isNaN(sourceCutoff.valueOf()),
  );
  const sourceTimeAfterCutoff = sourceTimeValid && (
    !dataset
    || Boolean(
      sourceCutoffValid
      && sourceInstant!.valueOf() > sourceCutoff!.valueOf(),
    )
  );
  const sourceTimeIssue = dataset && !sourceCutoffValid
    ? 'Точная точка заморозки недоступна. Обновите реестр перед импортом.'
    : sourceCreatedAt && !sourceTimeValid
      ? 'Укажите корректное время создания источника.'
      : dataset && sourceTimeValid && !sourceTimeAfterCutoff
        ? `Время источника должно быть позже точки заморозки ${
          sourceCutoff!.toLocaleString('ru-RU')
        }.`
        : '';
  const ready = canCurateGolden && file && !fileError
    && sourceTimeAfterCutoff && confirmed;
  const importCorpus = useMutation({
    mutationFn: async () => {
      if (!ready || !file || !sourceInstant) {
        throw new Error(
          'Выберите CSV-файл и укажите время создания источника после точки заморозки.',
        );
      }
      const fileSha256 = await sha256File(file);
      const sourceCreatedAtIso = sourceInstant.toISOString();
      const attempt = await operation.prepare({
        projectId,
        goldenDatasetId: dataset.id,
        evaluatorCode: dataset.evaluatorCode,
        aggregateRevision,
        sourceCreatedAt: sourceCreatedAtIso,
        fileSha256,
        fileSize: file.size,
      }, {
        aggregateRevision,
        sourceCreatedAt: sourceCreatedAtIso,
        fileSha256,
      });
      return importPushGoldenDatasetCorpus(
            projectId,
            dataset.id,
            dataset.aggregateRevision,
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
    <div className={styles.releaseAction} aria-labelledby={headingId}>
      <div className={styles.releaseActionHeading}>
        <div>
          <h3 id={headingId}>
            {dataset
              ? `Загрузить корпус ${dataset.evaluatorCode}`
              : 'Загрузить независимый корпус'}
          </h3>
          <p>
            CSV до 10 МБ с колонками id, insight_title, insight_description,
            push_title и push_text. Ответы проверок и эталонные метки в файл
            добавлять нельзя.{dataset
              ? ' Файл и все его строки будут принадлежать только выбранному dataset.'
              : ''}
          </p>
        </div>
        <PushStatusBadge tone={canCurateGolden ? 'warning' : 'neutral'}>
          {canCurateGolden
            ? 'Содержимое будет сохранено без изменений'
            : 'Нет права куратора'}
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
            onChange={event => {
              setFile(event.currentTarget.files?.[0] ?? null);
              setConfirmed(false);
              setCommittedMessage('');
            }}
          />
        </PushField>
        <PushField
          label="Время создания источника"
          required
          validationState={sourceTimeIssue ? 'error' : 'none'}
          validationMessage={sourceTimeIssue || undefined}
          hint={dataset && sourceCutoffValid
            ? `Должно быть строго позже ${sourceCutoff!.toLocaleString('ru-RU')}.`
            : 'Фактическое время, когда закрытый источник был сформирован.'}
        >
          <input
            id={sourceCreatedAtInputId}
            className={styles.releaseNativeInput}
            type="datetime-local"
            value={sourceCreatedAt}
            disabled={!canCurateGolden || importCorpus.isPending}
            onChange={event => {
              setSourceCreatedAt(event.currentTarget.value);
              setConfirmed(false);
              setCommittedMessage('');
            }}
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
          разработке проверок или в рабочем пилоте.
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
type GoldenOverlapCandidate = PushQualityGoldenDatasetOverlapCandidateV1;

const GoldenOverlapReviewCard = ({
  projectId,
  dataset,
  candidate,
  canReview,
  onCommitted,
}: {
  projectId: string;
  dataset: PushQualityGoldenDatasetV1;
  candidate: GoldenOverlapCandidate;
  canReview: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [decision, setDecision] = useState<GoldenOverlapDecision>(
    'ACCEPT_NOT_DUPLICATE',
  );
  const [rationale, setRationale] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  const operation = useIdempotentOperation(
    'golden-dataset-overlap-review',
    [projectId, dataset.id, candidate.id],
  );
  const normalizedRationale = rationale.trim();
  const ready = canReview && confirmed && normalizedRationale.length >= 10;
  const review = useMutation({
    mutationFn: async () => {
      const attempt = await operation.prepare({
        projectId,
        goldenDatasetId: dataset.id,
        evaluatorCode: dataset.evaluatorCode,
        candidateId: candidate.id,
        candidateRevision: candidate.revision,
        decision,
        rationale: normalizedRationale,
      }, {
        candidateRevision: candidate.revision,
        decision,
      });
      return reviewPushGoldenDatasetOverlapCandidate(
        projectId,
        dataset.id,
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
          <span>{OVERLAP_SCOPE_LABELS[candidate.candidateScope]
            ?? candidate.candidateScope}</span>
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
  dataset,
  canReview,
  onCommitted,
}: {
  projectId: string;
  dataset: PushQualityGoldenDatasetV1;
  canReview: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const candidates = useQuery<GoldenOverlapCandidate[]>({
    queryKey: [
      'push-quality',
      'golden-dataset-overlap-candidates',
      projectId,
      dataset.id,
    ],
    queryFn: () => listPushGoldenDatasetOverlapCandidates(projectId, dataset.id),
  });
  const refresh = async () => {
    await candidates.refetch();
    await onCommitted();
  };
  const count = candidates.data?.length ?? 0;

  return (
    <div
      className={styles.releaseAction}
      aria-labelledby={`golden-dataset-overlap-review-${dataset.id}`}
      data-golden-overlap-scope={dataset.id}
    >
      <div className={styles.releaseActionHeading}>
        <div>
          <h3 id={`golden-dataset-overlap-review-${dataset.id}`}>
            Совпадения · {dataset.evaluatorCode}
          </h3>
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
              dataset={dataset}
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

type GoldenDatasetAttestationStatus = 'CLEAN' | 'CONTAMINATED';

const GoldenDatasetCorpusAttestationAction = ({
  projectId,
  dataset,
  canCurate,
  onCommitted,
}: {
  projectId: string;
  dataset: PushQualityGoldenDatasetV1;
  canCurate: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [targetStatus, setTargetStatus] = useState<GoldenDatasetAttestationStatus>('CLEAN');
  const [rationale, setRationale] = useState('');
  const [evidenceReference, setEvidenceReference] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  const operation = useIdempotentOperation(
    'golden-dataset-corpus-attest',
    [projectId, dataset.id],
  );
  const normalizedRationale = rationale.trim();
  const normalizedEvidence = evidenceReference.trim();
  const reasonCode = targetStatus === 'CLEAN'
    ? 'NO_OVERLAP_DETECTED'
    : 'CONTAMINATION_CONFIRMED';
  const ready = canCurate
    && confirmed
    && normalizedRationale.length >= 10
    && normalizedEvidence.length >= 3;
  const attest = useMutation({
    mutationFn: async () => {
      const command = {
        targetStatus,
        reasonCode,
        rationale: normalizedRationale,
        evidence: { curatorEvidenceReference: normalizedEvidence },
      } as const;
      const attempt = await operation.prepare({
        projectId,
        goldenDatasetId: dataset.id,
        evaluatorCode: dataset.evaluatorCode,
        datasetRevision: dataset.aggregateRevision,
        ...command,
      }, {
        datasetRevision: dataset.aggregateRevision,
        sourceItemCount: dataset.sourceItemCount,
        pendingOverlapCount: dataset.pendingOverlapCount,
      });
      return attestPushGoldenDatasetCorpus(
        projectId,
        dataset.id,
        dataset.aggregateRevision,
        command,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async () => {
      operation.complete();
      await onCommitted();
    },
  });

  return (
    <div
      className={styles.releaseAction}
      aria-labelledby={`golden-dataset-attestation-${dataset.id}`}
    >
      <div className={styles.releaseActionHeading}>
        <div>
          <h3 id={`golden-dataset-attestation-${dataset.id}`}>
            Подтвердить чистоту · {dataset.evaluatorCode}
          </h3>
          <p>
            Решение и evidence будут связаны с source manifest только этого
            dataset. Содержимое и oracle в ответ не возвращаются.
          </p>
        </div>
        <PushStatusBadge tone={targetStatus === 'CLEAN' ? 'success' : 'danger'}>
          {targetStatus}
        </PushStatusBadge>
      </div>
      <div className={styles.overlapDecisionGrid}>
        <PushField label="Вердикт по корпусу" required>
          <PushSelect
            value={targetStatus}
            disabled={!canCurate || attest.isPending}
            onChange={(_, value) => setTargetStatus(
              value.value as GoldenDatasetAttestationStatus,
            )}
          >
            <option value="CLEAN">CLEAN — пересечений нет</option>
            <option value="CONTAMINATED">CONTAMINATED — найдено загрязнение</option>
          </PushSelect>
        </PushField>
        <PushField
          label="Ссылка на evidence"
          required
          hint="Тикет, протокол или неизменяемый идентификатор проверки."
        >
          <PushInput
            value={evidenceReference}
            maxLength={500}
            disabled={!canCurate || attest.isPending}
            onChange={(_, value) => setEvidenceReference(value.value)}
          />
        </PushField>
      </div>
      <PushField
        label="Обоснование attestation"
        required
        hint="Не менее 10 символов."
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
          disabled={!canCurate || attest.isPending}
          onChange={(_, value) => setRationale(value.value)}
        />
      </PushField>
      <label className={styles.releaseConfirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canCurate || attest.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>
          Подтверждаю, что evidence относится только к dataset{' '}
          <code>{compactHash(dataset.id)}</code> и проверке{' '}
          <code>{dataset.evaluatorCode}</code>.
        </span>
      </label>
      <div className={styles.releaseActionFooter}>
        <PushButton
          appearance="primary"
          icon={<ShieldCheck />}
          disabled={!ready || attest.isPending}
          onClick={() => attest.mutate()}
        >
          {attest.isPending ? 'Фиксируем attestation…' : 'Зафиксировать attestation'}
        </PushButton>
      </div>
      {attest.error && (
        <p className={styles.releaseActionError} role="alert">
          {commandErrorText(attest.error)}
        </p>
      )}
    </div>
  );
};

const GoldenDatasetCorpusFreezeAction = ({
  projectId,
  dataset,
  canCurate,
  onCommitted,
}: {
  projectId: string;
  dataset: PushQualityGoldenDatasetV1;
  canCurate: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [confirmed, setConfirmed] = useState(false);
  const operation = useIdempotentOperation(
    'golden-dataset-corpus-freeze',
    [projectId, dataset.id],
  );
  const freeze = useMutation({
    mutationFn: async () => {
      const attempt = await operation.prepare({
        projectId,
        goldenDatasetId: dataset.id,
        evaluatorCode: dataset.evaluatorCode,
        datasetRevision: dataset.aggregateRevision,
      }, {
        datasetRevision: dataset.aggregateRevision,
        contaminationStatus: dataset.contaminationStatus,
        pendingOverlapCount: dataset.pendingOverlapCount,
      });
      return freezePushGoldenDatasetCorpus(
        projectId,
        dataset.id,
        dataset.aggregateRevision,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async () => {
      operation.complete();
      await onCommitted();
    },
  });

  return (
    <div
      className={styles.releaseAction}
      aria-labelledby={`golden-dataset-freeze-${dataset.id}`}
    >
      <div className={styles.releaseActionHeading}>
        <div>
          <h3 id={`golden-dataset-freeze-${dataset.id}`}>
            Зафиксировать корпус · {dataset.evaluatorCode}
          </h3>
          <p>
            После freeze входы этого dataset станут неизменяемой основой его
            собственной слепой разметки.
          </p>
        </div>
        <PushStatusBadge tone="success">CLEAN</PushStatusBadge>
      </div>
      <label className={styles.releaseConfirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canCurate || freeze.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>
          Подтверждаю freeze только dataset {compactHash(dataset.id)};
          остальные проверки продолжат независимый lifecycle.
        </span>
      </label>
      <div className={styles.releaseActionFooter}>
        <PushButton
          appearance="primary"
          icon={<PackageCheck />}
          disabled={!canCurate || !confirmed || freeze.isPending}
          onClick={() => freeze.mutate()}
        >
          {freeze.isPending ? 'Фиксируем корпус…' : 'Зафиксировать CLEAN-корпус'}
        </PushButton>
      </div>
      {freeze.error && (
        <p className={styles.releaseActionError} role="alert">
          {commandErrorText(freeze.error)}
        </p>
      )}
    </div>
  );
};

const GoldenDatasetStartWaveAction = ({
  projectId,
  dataset,
  canCurate,
  onCommitted,
}: {
  projectId: string;
  dataset: PushQualityGoldenDatasetV1;
  canCurate: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [confirmed, setConfirmed] = useState(false);
  const [committedWave, setCommittedWave] = useState<
    PushQualityGoldenDatasetWaveV1 | null
  >(null);
  const operation = useIdempotentOperation(
    'golden-dataset-wave-start',
    [projectId, dataset.id],
  );
  const targetSize = dataset.currentWaveNumber === 0
    ? dataset.requiredTarget : 60;
  const availableSourceCount = Math.max(
    0,
    dataset.sourceItemCount - dataset.labeledCount,
  );
  const remainingCapacity = Math.max(
    0,
    dataset.maximumTarget - dataset.labeledCount,
  );
  const targetValid = targetSize <= availableSourceCount
    && targetSize <= remainingCapacity;
  const start = useMutation({
    mutationFn: async () => {
      const attempt = await operation.prepare({
        projectId,
        goldenDatasetId: dataset.id,
        evaluatorCode: dataset.evaluatorCode,
        datasetRevision: dataset.aggregateRevision,
        targetSize,
      }, {
        datasetRevision: dataset.aggregateRevision,
        currentWaveNumber: dataset.currentWaveNumber,
        targetSize,
      });
      return startPushGoldenDatasetWave(
        projectId,
        dataset.id,
        dataset.aggregateRevision,
        targetSize,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async wave => {
      operation.complete();
      setConfirmed(false);
      setCommittedWave(wave);
      await onCommitted();
    },
  });

  return (
    <div
      className={styles.releaseAction}
      aria-labelledby={`golden-dataset-wave-start-${dataset.id}`}
    >
      <div className={styles.releaseActionHeading}>
        <div>
          <h3 id={`golden-dataset-wave-start-${dataset.id}`}>
            Запустить волну · {dataset.evaluatorCode}
          </h3>
          <p>
            Сервер выберет только ещё не размеченные строки этого dataset и
            создаст три независимых назначения на каждый input. Selection
            manifest не содержит oracle или ответов проверки.
          </p>
        </div>
        <PushStatusBadge tone="informative">
          Волна {dataset.currentWaveNumber + 1}
        </PushStatusBadge>
      </div>
      <div className={styles.waveTargetRow}>
        <PushField
          label="Размер новой волны"
          required
          hint={`Политика фиксирована: первая волна — ${dataset.requiredTarget}, каждая следующая — +60. Доступно новых строк: ${availableSourceCount}; остаток лимита: ${remainingCapacity}.`}
          validationState={!targetValid ? 'error' : 'none'}
          validationMessage={!targetValid
            ? `Для волны нужно ровно ${targetSize} новых независимых строк.`
            : undefined}
        >
          <PushInput
            type="number"
            min={targetSize}
            max={targetSize}
            step={60}
            value={String(targetSize)}
            readOnly
            disabled={!canCurate || start.isPending}
          />
        </PushField>
      </div>
      <label className={styles.releaseConfirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canCurate || start.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>
          Подтверждаю закрытую выборку только из dataset{' '}
          <code>{compactHash(dataset.id)}</code> для версии v
          {dataset.anchorEvaluatorVersionNumber}.
        </span>
      </label>
      <div className={styles.releaseActionFooter}>
        <PushButton
          appearance="primary"
          icon={<ClipboardList />}
          disabled={!canCurate || !confirmed || !targetValid || start.isPending}
          onClick={() => start.mutate()}
        >
          {start.isPending ? 'Создаём назначения…' : 'Запустить слепую разметку'}
        </PushButton>
      </div>
      {start.error && (
        <p className={styles.releaseActionError} role="alert">
          {commandErrorText(start.error)}
        </p>
      )}
      {committedWave && (
        <p className={styles.releaseActionSuccess} role="status">
          Волна {committedWave.waveNumber} создана: {committedWave.selectedSize}
          {' '}input, {committedWave.selectedSize * 3} назначений.
        </p>
      )}
    </div>
  );
};

const formatReadinessMetric = (value: number | null): string => value == null
  ? '—'
  : value.toFixed(3);

const GoldenDatasetReadinessResult = ({
  result,
}: {
  result: PushQualityGoldenDatasetReadinessV1;
}) => (
  <div className={styles.readinessResult} role="status">
    <div className={styles.releaseActionHeading}>
      <div>
        <strong>Readiness #{result.assessmentSequence}</strong>
        <p>Evidence зафиксирован только для {result.evaluatorCode}.</p>
      </div>
      <PushStatusBadge tone={result.status === 'READY' ? 'success' : 'warning'}>
        {result.status}
      </PushStatusBadge>
    </div>
    <dl className={styles.annotationFacts}>
      <div><dt>Oracle + / −</dt><dd>{result.oraclePositiveCount} / {result.oracleNegativeCount}</dd></div>
      <div><dt>Минимальный срез</dt><dd>{result.minimumSliceCount}</dd></div>
      <div><dt>Alpha</dt><dd>{formatReadinessMetric(result.agreementAlpha)}</dd></div>
      <div><dt>Нижняя граница</dt><dd>{formatReadinessMetric(result.agreementAlphaLower)}</dd></div>
      <div><dt>Полуширина CI</dt><dd>{formatReadinessMetric(result.agreementCiHalfWidth)}</dd></div>
    </dl>
    {result.reasonCodes.length > 0 && (
      <p className={styles.readinessReasons}>
        Причины: {result.reasonCodes.join(', ')}
      </p>
    )}
    <code title={result.readinessHash}>{compactHash(result.readinessHash)}</code>
  </div>
);

const GoldenDatasetLabelingAction = ({
  projectId,
  dataset,
  capabilities,
  onCommitted,
}: {
  projectId: string;
  dataset: PushQualityGoldenDatasetV1;
  capabilities?: ReleaseActionCapabilities;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [assignment, setAssignment] = useState<
    PushQualityGoldenDatasetAssignmentV1 | null
  >(null);
  const [label, setLabel] = useState<'PASS' | 'FAIL'>('PASS');
  const [rationale, setRationale] = useState('');
  const [readinessConfirmed, setReadinessConfirmed] = useState(false);
  const [readinessResult, setReadinessResult] = useState<
    PushQualityGoldenDatasetReadinessV1 | null
  >(null);
  const wave = useQuery({
    queryKey: ['push-golden-dataset-wave', projectId, dataset.id],
    queryFn: () => getCurrentPushGoldenDatasetWave(projectId, dataset.id),
    retry: false,
    ...pushIdentityQuery,
  });
  const claim = useMutation({
    mutationFn: async (stage: 'REVIEW' | 'ADJUDICATION') => {
      const next = await claimPushGoldenDatasetAssignment(
        projectId,
        dataset.id,
        stage,
      );
      if (next.blind && next.primaryVotes.length > 0) {
        throw new Error('Сервер нарушил blind-контракт: первичные голоса раскрыты.');
      }
      if (!next.blind && next.primaryVotes.length !== 2) {
        throw new Error('Арбитраж доступен только с двумя первичными голосами.');
      }
      return next;
    },
    onSuccess: next => {
      setAssignment(next);
      setLabel('PASS');
      setRationale('');
    },
  });
  const operationScope = [
    projectId,
    dataset.id,
    assignment?.waveId ?? 'no-wave',
    assignment?.unitId ?? 'no-unit',
  ];
  const reviewVoteOperation = useIdempotentOperation(
    'golden-dataset-review-vote',
    operationScope,
  );
  const adjudicationVoteOperation = useIdempotentOperation(
    'golden-dataset-adjudication-vote',
    operationScope,
  );
  const submit = useMutation({
    mutationFn: async () => {
      if (!assignment) throw new Error('Сначала получите назначение.');
      const operation = assignment.role === 'ADJUDICATOR'
        ? adjudicationVoteOperation
        : reviewVoteOperation;
      const normalizedRationale = rationale.trim();
      const attempt = await operation.prepare({
        projectId,
        goldenDatasetId: dataset.id,
        evaluatorCode: dataset.evaluatorCode,
        waveId: assignment.waveId,
        unitId: assignment.unitId,
        assignmentRevision: assignment.assignmentRevision,
        role: assignment.role,
        label,
        rationale: normalizedRationale,
      }, {
        assignmentRevision: assignment.assignmentRevision,
        leaseToken: assignment.leaseToken,
        label,
      });
      return submitPushGoldenDatasetVote(
        projectId,
        dataset.id,
        assignment,
        label,
        normalizedRationale,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async result => {
      const operation = assignment?.role === 'ADJUDICATOR'
        ? adjudicationVoteOperation
        : reviewVoteOperation;
      operation.complete();
      setAssignment(null);
      setRationale('');
      await Promise.all([wave.refetch(), onCommitted()]);
      return result;
    },
  });
  const readinessOperation = useIdempotentOperation(
    'golden-dataset-readiness-assess',
    [projectId, dataset.id, wave.data?.id ?? 'no-wave'],
  );
  const assess = useMutation({
    mutationFn: async () => {
      if (!wave.data) throw new Error('Текущая волна не получена.');
      const attempt = await readinessOperation.prepare({
        projectId,
        goldenDatasetId: dataset.id,
        evaluatorCode: dataset.evaluatorCode,
        datasetRevision: dataset.aggregateRevision,
        waveId: wave.data.id,
        waveRevision: wave.data.waveRevision,
      }, {
        datasetRevision: dataset.aggregateRevision,
        waveRevision: wave.data.waveRevision,
        adjudicatedSize: wave.data.adjudicatedSize,
      });
      return assessPushGoldenDatasetReadiness(
        projectId,
        dataset.id,
        wave.data.id,
        dataset.aggregateRevision,
        wave.data.waveRevision,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async result => {
      readinessOperation.complete();
      setReadinessConfirmed(false);
      setReadinessResult(result);
      await Promise.all([wave.refetch(), onCommitted()]);
    },
  });
  const normalizedRationale = rationale.trim();
  const waveClosed = Boolean(
    wave.data
      && wave.data.selectedSize > 0
      && wave.data.adjudicatedSize === wave.data.selectedSize,
  );
  const canReview = Boolean(
    capabilities?.commandsEnabled && capabilities.canAnnotate,
  );
  const canAdjudicate = Boolean(
    capabilities?.commandsEnabled && capabilities.canAdjudicate,
  );
  const canAssess = Boolean(
    capabilities?.commandsEnabled
      && capabilities.canCurateGolden
      && waveClosed,
  );
  return (
    <div
      className={styles.releaseAction}
      aria-labelledby={`golden-dataset-labeling-${dataset.id}`}
    >
      <div className={styles.releaseActionHeading}>
        <div>
          <h3 id={`golden-dataset-labeling-${dataset.id}`}>
            Слепая разметка · {dataset.evaluatorCode}
          </h3>
          <p>
            Очередь, критерий и прогресс относятся только к выбранному dataset.
            Ответ целевой проверки и итоговый oracle скрыты.
          </p>
        </div>
        <PushStatusBadge tone={waveClosed ? 'success' : 'informative'}>
          {wave.data
            ? `${wave.data.adjudicatedSize}/${wave.data.selectedSize}`
            : 'Получаем wave'}
        </PushStatusBadge>
      </div>

      {wave.isLoading && <p role="status">Получаем текущую волну…</p>}
      {wave.error && (
        <p className={styles.releaseActionError} role="alert">
          {commandErrorText(wave.error)}
        </p>
      )}
      {wave.data && (
        <dl className={styles.annotationFacts}>
          <div><dt>Волна</dt><dd>{wave.data.waveNumber}</dd></div>
          <div><dt>Статус</dt><dd>{wave.data.status}</dd></div>
          <div><dt>Выбрано</dt><dd>{wave.data.selectedSize}</dd></div>
          <div><dt>Oracle готов</dt><dd>{wave.data.adjudicatedSize}</dd></div>
          <div><dt>Selection hash</dt><dd title={wave.data.selectionHash}>{compactHash(wave.data.selectionHash)}</dd></div>
        </dl>
      )}

      {!assignment && wave.data && !waveClosed && (
        <div className={styles.annotationClaimActions}>
          <PushButton
            appearance="primary"
            disabled={!canReview || claim.isPending}
            onClick={() => claim.mutate('REVIEW')}
          >
            {claim.isPending ? 'Получаем назначение…' : 'Взять пример на оценку'}
          </PushButton>
          <PushButton
            appearance="secondary"
            disabled={!canAdjudicate || claim.isPending}
            onClick={() => claim.mutate('ADJUDICATION')}
          >
            Взять расхождение
          </PushButton>
        </div>
      )}
      {claim.error && (
        <p className={styles.releaseActionError} role="alert">
          {commandErrorText(claim.error)}
        </p>
      )}

      {assignment && (
        <section
          className={styles.annotationAssignment}
          aria-label={`Назначение ${assignment.role}`}
        >
          <div className={styles.annotationAssignmentHeading}>
            <div>
              <strong>{assignment.role}</strong>
              <span>
                Выполнено вами: {assignment.completedByActor}/
                {assignment.totalInDataset}
              </span>
            </div>
            <PushStatusBadge tone={assignment.blind ? 'informative' : 'warning'}>
              {assignment.blind ? 'Слепая оценка' : 'Арбитраж расхождения'}
            </PushStatusBadge>
          </div>
          <div className={styles.annotationPrompt}>
            <span>Вход</span>
            <p>{assignment.inputPreview}</p>
          </div>
          <div className={styles.annotationRubric}>
            <span>Критерий</span>
            <p>{assignment.rubric}</p>
          </div>
          {!assignment.blind && (
            <div className={styles.primaryVotes}>
              {assignment.primaryVotes.map(vote => (
                <article key={vote.role}>
                  <strong>{vote.role}: {vote.label}</strong>
                  <p>{vote.rationale}</p>
                </article>
              ))}
            </div>
          )}
          <div className={styles.overlapDecisionGrid}>
            <PushField label="Итог" required>
              <PushSelect
                value={label}
                disabled={submit.isPending}
                onChange={(_, value) => setLabel(value.value as 'PASS' | 'FAIL')}
              >
                <option value="PASS">PASS — критерий выполнен</option>
                <option value="FAIL">FAIL — критерий нарушен</option>
              </PushSelect>
            </PushField>
            <PushField
              label="Обоснование"
              required
              hint="Не менее 10 символов; ответ модели не упоминайте."
              validationState={rationale.length > 0
                && normalizedRationale.length < 10 ? 'error' : 'none'}
              validationMessage={rationale.length > 0
                && normalizedRationale.length < 10
                ? 'Добавьте конкретное обоснование длиной не менее 10 символов.'
                : undefined}
            >
              <PushTextarea
                rows={3}
                maxLength={2000}
                value={rationale}
                disabled={submit.isPending}
                onChange={(_, value) => setRationale(value.value)}
              />
            </PushField>
          </div>
          <div className={styles.releaseActionFooter}>
            <PushButton
              appearance="primary"
              disabled={normalizedRationale.length < 10 || submit.isPending}
              onClick={() => submit.mutate()}
            >
              {submit.isPending
                ? 'Фиксируем голос…'
                : assignment.role === 'ADJUDICATOR'
                  ? 'Зафиксировать решение арбитра'
                  : 'Зафиксировать слепой голос'}
            </PushButton>
            <span>Lease до {new Date(assignment.leaseExpiresAt).toLocaleTimeString('ru-RU')}</span>
          </div>
          {submit.error && (
            <p className={styles.releaseActionError} role="alert">
              {commandErrorText(submit.error)}
            </p>
          )}
        </section>
      )}

      {waveClosed && !readinessResult && (
        <div className={styles.readinessAction}>
          <label className={styles.releaseConfirmation}>
            <input
              type="checkbox"
              checked={readinessConfirmed}
              disabled={!canAssess || assess.isPending}
              onChange={event => setReadinessConfirmed(event.currentTarget.checked)}
            />
            <span>
              Подтверждаю расчёт readiness только по oracle dataset{' '}
              <code>{compactHash(dataset.id)}</code>.
            </span>
          </label>
          <div className={styles.releaseActionFooter}>
            <PushButton
              appearance="primary"
              icon={<ShieldCheck />}
              disabled={!canAssess || !readinessConfirmed || assess.isPending}
              onClick={() => assess.mutate()}
            >
              {assess.isPending ? 'Считаем readiness…' : 'Рассчитать readiness'}
            </PushButton>
          </div>
          {assess.error && (
            <p className={styles.releaseActionError} role="alert">
              {commandErrorText(assess.error)}
            </p>
          )}
        </div>
      )}
      {readinessResult && <GoldenDatasetReadinessResult result={readinessResult} />}
    </div>
  );
};



export const GoldenDatasetLifecyclePanel = ({
  dataset,
  projectId,
  capabilities,
  onCommitted,
}: {
  dataset: PushQualityGoldenDatasetV1;
  projectId: string;
  capabilities?: ReleaseActionCapabilities;
  onCommitted: () => void | Promise<unknown>;
}) => (
  <div
    className={styles.datasetControl}
    data-golden-dataset-lifecycle={dataset.id}
  >
    <GoldenDatasetProgressGuidance dataset={dataset} />
    {dataset.authorityModel === 'AI_OPERATED' && (
      <PushFeedbackBanner intent="warning" title="Машинная разметка">
        <PushFeedbackBody>
          Человеческая проверка не проводилась. Пять независимых AI-ролей и
          отдельный контрольный набор фиксируются в неизменяемых подтверждениях
          этого набора.
        </PushFeedbackBody>
      </PushFeedbackBanner>
    )}
    {dataset.status === 'DRAFT'
      && capabilities?.commandsEnabled
      && capabilities.canCurateGolden ? (
        <div className={styles.datasetControlFlow}>
          <PushGoldenAiDatasetRegistryAction
            key={`ai-authority-${dataset.id}`}
            projectId={projectId}
            dataset={dataset}
            canCurate
            onCommitted={onCommitted}
          />
          <PushGoldenDatasetRegistryAction
            key={`human-authority-${dataset.id}`}
            projectId={projectId}
            dataset={dataset}
            canCurate
            onCommitted={onCommitted}
          />
        </div>
      ) : dataset.status === 'REGISTRY_FROZEN'
        && capabilities?.commandsEnabled
        && capabilities.canCurateGolden ? (
        <GoldenCorpusImportAction
          key={dataset.id}
          projectId={projectId}
          dataset={dataset}
          canCurateGolden
          onCommitted={onCommitted}
        />
      ) : dataset.status === 'CORPUS_IMPORTED' ? (
        <div className={styles.datasetControlFlow}>
          <GoldenOverlapReviewQueue
            key={`overlap-${dataset.id}`}
            projectId={projectId}
            dataset={dataset}
            canReview={Boolean(
              capabilities?.commandsEnabled && capabilities.canCurateGolden
            )}
            onCommitted={onCommitted}
          />
          {dataset.pendingOverlapCount === 0
            && dataset.sourceItemCount < dataset.requiredTarget
            && capabilities?.commandsEnabled
            && capabilities.canCurateGolden && (
            <GoldenCorpusImportAction
              key={`supplement-${dataset.id}`}
              projectId={projectId}
              dataset={dataset}
              canCurateGolden
              onCommitted={onCommitted}
            />
          )}
          {dataset.pendingOverlapCount === 0
            && dataset.sourceItemCount >= dataset.requiredTarget
            && dataset.contaminationStatus !== 'CLEAN' && (
            <GoldenDatasetCorpusAttestationAction
              key={`attest-${dataset.id}`}
              projectId={projectId}
              dataset={dataset}
              canCurate={Boolean(
                capabilities?.commandsEnabled && capabilities.canCurateGolden
              )}
              onCommitted={onCommitted}
            />
          )}
          {dataset.pendingOverlapCount === 0
            && dataset.sourceItemCount >= dataset.requiredTarget
            && dataset.contaminationStatus === 'CLEAN' && (
            <GoldenDatasetCorpusFreezeAction
              key={`freeze-${dataset.id}`}
              projectId={projectId}
              dataset={dataset}
              canCurate={Boolean(
                capabilities?.commandsEnabled && capabilities.canCurateGolden
              )}
              onCommitted={onCommitted}
            />
          )}
        </div>
      ) : dataset.status === 'CORPUS_FROZEN' ? (
        <GoldenDatasetStartWaveAction
          key={`wave-start-${dataset.id}`}
          projectId={projectId}
          dataset={dataset}
          canCurate={Boolean(
            capabilities?.commandsEnabled && capabilities.canCurateGolden
          )}
          onCommitted={onCommitted}
        />
      ) : dataset.status === 'LABELING' ? (
        <GoldenDatasetLabelingAction
          key={`labeling-${dataset.id}`}
          projectId={projectId}
          dataset={dataset}
          capabilities={capabilities}
          onCommitted={onCommitted}
        />
      ) : dataset.status === 'READY_TO_PUBLISH'
        || dataset.status === 'PUBLISHED'
        || dataset.status === 'CANCELLED' ? (
        <PushGoldenPublicationPanel
          key={`release-${dataset.id}-${dataset.aggregateRevision}`}
          projectId={projectId}
          datasetId={dataset.id}
        />
      ) : dataset.status === 'INSUFFICIENT_EVIDENCE'
        && capabilities?.commandsEnabled
        && capabilities.canCurateGolden ? (
        <div className={styles.datasetControlFlow}>
          <div className={styles.datasetControlSummary} role="status">
            <strong>{dataset.evaluatorCode}</strong>
            <span>
              Готовность этого набора недостаточна. Загрузите новые уникальные
              входы; старые строки и эталонные метки не переносятся в следующую
              волну.
            </span>
          </div>
          <GoldenCorpusImportAction
            key={`expand-source-${dataset.id}`}
            projectId={projectId}
            dataset={dataset}
            canCurateGolden
            onCommitted={onCommitted}
          />
        </div>
      ) : (
        <div className={styles.datasetControlSummary} role="status">
          <strong>{dataset.evaluatorCode}</strong>
          <span>
            {dataset.status === 'DRAFT'
              ? 'Для фиксации пяти ролей нужна включённая команда и право куратора.'
              : `Текущий этап: ${DATASET_STATUS_LABELS[dataset.status]
                ?? dataset.status}. Все дальнейшие операции привязаны только к этому набору.`}
          </span>
        </div>
      )}
  </div>
);
