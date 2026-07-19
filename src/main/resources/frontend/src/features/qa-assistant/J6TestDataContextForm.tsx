import React, { useEffect, useRef, useState } from 'react';
import { Database, ListChecks, Plus, RefreshCw, ShieldCheck, Trash2 } from 'lucide-react';
import { v4 as uuidv4 } from 'uuid';
import type {
  ContextClaim,
  CreateJ6TestDataContextRequest,
  J6FieldDefinition,
  J6FieldType,
  J6TestDataContextCaptureView,
  J6TestDataPolicyView,
  J6TestDataStrategy,
  QaAssistantClient,
  QaAssistantScope,
} from './types';
import styles from './QaAssistantPanel.module.css';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ZERO_UUID = '00000000-0000-0000-0000-000000000000';
const FIELD_PATTERN = /^[A-Za-z_][A-Za-z0-9_]{0,127}$/;
const TEST_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:/-]{0,199}$/;
const FORBIDDEN_PURPOSE = /(jdbc:|https?:\/\/|\b(password|secret|token|api[_-]?key)\s*[:=]|\b(select|insert|update|delete)\s)/i;

const typeLabels: Record<J6FieldType, string> = {
  STRING: 'Текст',
  INTEGER: 'Целое число',
  DECIMAL: 'Дробное число',
  BOOLEAN: 'Да или нет',
  DATE: 'Дата',
  TIMESTAMP: 'Дата и время',
  UUID: 'UUID',
};

type EditableField = J6FieldDefinition & { editorId: string };

const createField = (name = ''): EditableField => ({
  editorId: uuidv4(),
  name,
  type: 'STRING',
  required: true,
  sensitive: false,
});

const finiteDate = (value?: string | null) => Boolean(
  value && Number.isFinite(Date.parse(value)),
);

const exactUuid = (value: string) => UUID_PATTERN.test(value) && value !== ZERO_UUID;

const validatePolicy = (policy: J6TestDataPolicyView, scope: QaAssistantScope) => {
  const strategies = Array.isArray(policy?.strategies) ? policy.strategies : [];
  const fieldTypes = Array.isArray(policy?.fieldTypes) ? policy.fieldTypes : [];
  const strategyNames = strategies.map((item) => item.strategy).sort();
  if (!policy || policy.workspaceId !== scope.workspaceId
    || !policy.environmentLabel?.trim()
    || !Number.isInteger(policy.maximumRows) || policy.maximumRows < 1
    || !Number.isInteger(policy.maximumRetentionSeconds)
    || policy.maximumRetentionSeconds < 3_600
    || policy.maximumRetentionSeconds > 2_592_000
    || strategies.length !== 3
    || new Set(strategies.map((item) => item.strategy)).size !== 3
    || strategyNames.join('|') !== 'MASKED|SUBSET|SYNTHETIC'
    || strategies.some((item) => !item.label?.trim()
      || (!item.available && !item.unavailableReason?.trim()))
    || fieldTypes.length === 0
    || new Set(fieldTypes).size !== fieldTypes.length
    || fieldTypes.some((type) => !Object.prototype.hasOwnProperty.call(typeLabels, type))
    || !policy.storageDescription?.trim()
    || (policy.available && (!policy.environmentId?.trim()
      || !policy.environmentClass?.trim()
      || !strategies.find((item) => item.strategy === 'SYNTHETIC')?.available))) {
    throw new Error('Сервер вернул неполные или противоречивые ограничения J6');
  }
  return policy;
};

const validateCapture = (
  capture: J6TestDataContextCaptureView,
  scope: QaAssistantScope,
  request: CreateJ6TestDataContextRequest,
  policy: J6TestDataPolicyView,
  expectedCaptureId?: string,
) => {
  const claims = capture?.contextClaims;
  const kinds = Array.isArray(claims) ? claims.map((claim) => claim.kind).sort() : [];
  const createdAt = Date.parse(capture?.createdAt || '');
  const completedAt = Date.parse(capture?.completedAt || '');
  if (!capture || !exactUuid(capture.captureId)
    || (expectedCaptureId && capture.captureId !== expectedCaptureId)
    || capture.workspaceId !== scope.workspaceId
    || capture.status !== 'SUCCEEDED'
    || capture.purpose !== request.purpose
    || capture.strategy !== request.strategy
    || capture.requestedRows !== request.requestedRows
    || capture.retentionSeconds !== request.retentionHours * 3_600
    || capture.testId !== request.testId
    || capture.environmentLabel !== policy.environmentLabel
    || !capture.requestedBy?.trim()
    || !finiteDate(capture.createdAt) || !finiteDate(capture.completedAt)
    || completedAt < createdAt
    || !Array.isArray(claims)
    || claims.length !== 3
    || kinds.join('|') !== 'ALLOWED_ENVIRONMENT|DATA_SCHEMA|PRIVACY_POLICY'
    || claims.some((claim) => claim.schemaVersion !== 1
      || !exactUuid(claim.artifactRef)
      || !exactUuid(claim.evidenceReceiptRef)
      || claim.artifactRef === claim.evidenceReceiptRef)
    || new Set(claims.flatMap((claim) => [
      claim.artifactRef, claim.evidenceReceiptRef,
    ])).size !== 6) {
    throw new Error('Сервер не подтвердил точные схему, политику и разрешённую среду J6');
  }
  return capture;
};

export interface J6TestDataContextFormProps {
  scope: QaAssistantScope;
  client: QaAssistantClient;
  disabled: boolean;
  onContextChange: (claims: ContextClaim[]) => void;
}

/** Пользователь задаёт только метаданные; правила, хеши и квитанции создаёт сервер. */
export const J6TestDataContextForm: React.FC<J6TestDataContextFormProps> = ({
  scope,
  client,
  disabled,
  onContextChange,
}) => {
  const [policy, setPolicy] = useState<J6TestDataPolicyView | null>(null);
  const [purpose, setPurpose] = useState('Подготовить данные для проверки выбранного сценария');
  const [strategy, setStrategy] = useState<J6TestDataStrategy>('SYNTHETIC');
  const [requestedRows, setRequestedRows] = useState(10);
  const [retentionHours, setRetentionHours] = useState(24);
  const [testId, setTestId] = useState('qa-test');
  const [fields, setFields] = useState<EditableField[]>([
    createField('record_id'),
    { ...createField('display_name'), sensitive: true },
  ]);
  const [capture, setCapture] = useState<J6TestDataContextCaptureView | null>(null);
  const [loadingPolicy, setLoadingPolicy] = useState(false);
  const [loadingCapture, setLoadingCapture] = useState(false);
  const [error, setError] = useState('');
  const pendingRequest = useRef<{
    fingerprint: string;
    request: CreateJ6TestDataContextRequest;
  } | null>(null);

  const invalidate = () => {
    setCapture(null);
    setError('');
    pendingRequest.current = null;
    onContextChange([]);
  };

  const loadPolicy = async () => {
    setLoadingPolicy(true);
    setError('');
    setCapture(null);
    pendingRequest.current = null;
    onContextChange([]);
    try {
      const exact = validatePolicy(await client.findJ6TestDataPolicy(scope), scope);
      setPolicy(exact);
      setRequestedRows((current) => Math.min(exact.maximumRows, Math.max(1, current)));
      setRetentionHours((current) => Math.min(
        Math.floor(exact.maximumRetentionSeconds / 3_600), Math.max(1, current),
      ));
      const synthetic = exact.strategies.find((item) => item.strategy === 'SYNTHETIC');
      if (synthetic?.available) setStrategy('SYNTHETIC');
    } catch (failure) {
      setPolicy(null);
      setError(failure instanceof Error ? failure.message : 'Не удалось проверить готовность J6');
    } finally {
      setLoadingPolicy(false);
    }
  };

  useEffect(() => {
    void loadPolicy();
    // Политика привязана к закреплённой сервером области.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [scope.workspaceId, scope.sessionId]);

  const updateField = (editorId: string, patch: Partial<J6FieldDefinition>) => {
    setFields((current) => current.map((field) => (
      field.editorId === editorId ? { ...field, ...patch } : field
    )));
    invalidate();
  };

  const removeField = (editorId: string) => {
    setFields((current) => current.filter((field) => field.editorId !== editorId));
    invalidate();
  };

  const prepare = async () => {
    const exactPurpose = purpose.trim();
    const exactTestId = testId.trim();
    const exactFields: J6FieldDefinition[] = fields.map(({ editorId: _editorId, ...field }) => ({
      ...field,
      name: field.name.trim(),
    }));
    const selected = policy?.strategies.find((item) => item.strategy === strategy);
    if (!policy?.available || !selected?.available) {
      setError(selected?.unavailableReason || policy?.unavailableReason
        || 'Безопасный контур J6 сейчас недоступен');
      return;
    }
    if (!exactPurpose || exactPurpose.length > 2_000 || FORBIDDEN_PURPOSE.test(exactPurpose)) {
      setError('Назначение не должно содержать SQL, адреса или реквизиты доступа');
      return;
    }
    if (!Number.isInteger(requestedRows)
      || requestedRows < 1 || requestedRows > policy.maximumRows) {
      setError(`Количество строк должно быть от 1 до ${policy.maximumRows}`);
      return;
    }
    const maximumHours = Math.floor(policy.maximumRetentionSeconds / 3_600);
    if (!Number.isInteger(retentionHours) || retentionHours < 1 || retentionHours > maximumHours) {
      setError(`Срок хранения должен быть от 1 до ${maximumHours} часов`);
      return;
    }
    if (!TEST_PATTERN.test(exactTestId)) {
      setError('Идентификатор теста может содержать буквы, цифры, точки, дефисы, подчёркивания, / и :');
      return;
    }
    if (exactFields.length < 1 || exactFields.length > 64
      || exactFields.some((field) => !FIELD_PATTERN.test(field.name)
        || !policy.fieldTypes.includes(field.type))
      || new Set(exactFields.map((field) => field.name)).size !== exactFields.length) {
      setError('Добавьте от 1 до 64 полей с уникальными техническими именами');
      return;
    }
    const fingerprint = JSON.stringify([
      exactPurpose, strategy, requestedRows, retentionHours, exactFields, exactTestId,
    ]);
    if (!pendingRequest.current || pendingRequest.current.fingerprint !== fingerprint) {
      pendingRequest.current = {
        fingerprint,
        request: {
          purpose: exactPurpose,
          strategy,
          requestedRows,
          retentionHours,
          fields: exactFields,
          testId: exactTestId,
          idempotencyKey: `j6-test-data-context-${uuidv4()}`,
        },
      };
    }
    const exactRequest = pendingRequest.current.request;
    setLoadingCapture(true);
    setError('');
    try {
      if (capture) {
        const exact = validateCapture(
          await client.findJ6TestDataContextCapture(scope, capture.captureId),
          scope, exactRequest, policy, capture.captureId,
        );
        setCapture(exact);
        onContextChange(exact.contextClaims);
        pendingRequest.current = null;
        return;
      }
      const exact = validateCapture(
        await client.createJ6TestDataContextCapture(scope, exactRequest),
        scope, exactRequest, policy,
      );
      setCapture(exact);
      onContextChange(exact.contextClaims);
      pendingRequest.current = null;
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Не удалось подготовить контексты J6');
    } finally {
      setLoadingCapture(false);
    }
  };

  return (
    <section className={styles.card} aria-label="Настройка тестовых данных J6">
      <div className={styles.cardTitle}>
        <Database size={18} />
        <div>
          <h3>Какие тестовые данные подготовить?</h3>
          <span>Укажите только структуру и назначение. SQL, адреса, пароли и готовые строки здесь не принимаются.</span>
        </div>
      </div>
      <div className={styles.approvalActions}>
        <button type="button" className={styles.secondary} onClick={loadPolicy} disabled={disabled || loadingPolicy}>
          <RefreshCw size={15} /> {loadingPolicy ? 'Проверяем хранилище…' : 'Обновить состояние J6'}
        </button>
      </div>
      {policy && (
        <div className={styles.approvalSummary} role="status">
          <strong>{policy.environmentLabel}</strong>
          <span>{policy.available ? 'Безопасный синтетический контур доступен' : 'Контур J6 недоступен'}</span>
          <span>Предел: {policy.maximumRows} строк, хранение до {Math.floor(policy.maximumRetentionSeconds / 3_600)} часов</span>
          <span>{policy.storageDescription}</span>
          {!policy.available && <em>{policy.unavailableReason || 'Сервер не подтвердил готовность'}</em>}
        </div>
      )}
      <label className={styles.field}>
        <span>Назначение набора</span>
        <textarea
          aria-label="Назначение тестовых данных"
          value={purpose}
          onChange={(event) => { setPurpose(event.target.value); invalidate(); }}
          disabled={disabled || loadingCapture}
        />
      </label>
      <label className={styles.field}>
        <span>Способ подготовки</span>
        <select
          aria-label="Способ подготовки тестовых данных"
          value={strategy}
          onChange={(event) => { setStrategy(event.target.value as J6TestDataStrategy); invalidate(); }}
          disabled={disabled || loadingCapture || !policy?.available}
        >
          {(policy?.strategies || []).map((item) => (
            <option key={item.strategy} value={item.strategy} disabled={!item.available}>
              {item.label}{item.available ? '' : ' — недоступно'}
            </option>
          ))}
        </select>
      </label>
      {policy?.strategies.filter((item) => !item.available).map((item) => (
        <p className={styles.note} key={item.strategy}>
          {item.label}: {item.unavailableReason}
        </p>
      ))}
      <div className={styles.question}>
        <label>
          <span>Количество строк</span>
          <input
            aria-label="Количество строк тестовых данных"
            type="number"
            min={1}
            max={policy?.maximumRows || 10_000}
            value={requestedRows}
            onChange={(event) => { setRequestedRows(Number(event.target.value)); invalidate(); }}
            disabled={disabled || loadingCapture}
          />
        </label>
        <label>
          <span>Срок хранения, часов</span>
          <input
            aria-label="Срок хранения тестовых данных"
            type="number"
            min={1}
            max={Math.floor((policy?.maximumRetentionSeconds || 604_800) / 3_600)}
            value={retentionHours}
            onChange={(event) => { setRetentionHours(Number(event.target.value)); invalidate(); }}
            disabled={disabled || loadingCapture}
          />
        </label>
      </div>
      <label className={styles.field}>
        <span>Идентификатор теста, которому выдаётся набор</span>
        <input
          aria-label="Идентификатор теста для привязки данных"
          value={testId}
          onChange={(event) => { setTestId(event.target.value); invalidate(); }}
          placeholder="checkout-api-test"
          disabled={disabled || loadingCapture}
        />
      </label>
      <div className={styles.cardTitle}>
        <ListChecks size={17} />
        <div><h3>Поля набора</h3><span>Чувствительность влияет на серверную политику, но реальные персональные данные не читаются.</span></div>
      </div>
      {fields.map((field, index) => (
        <div className={styles.question} key={field.editorId}>
          <label>
            <span>Имя поля {index + 1}</span>
            <input
              aria-label={`Имя поля ${index + 1}`}
              value={field.name}
              onChange={(event) => updateField(field.editorId, { name: event.target.value })}
              disabled={disabled || loadingCapture}
            />
          </label>
          <label>
            <span>Тип</span>
            <select
              aria-label={`Тип поля ${index + 1}`}
              value={field.type}
              onChange={(event) => updateField(field.editorId, { type: event.target.value as J6FieldType })}
              disabled={disabled || loadingCapture}
            >
              {(policy?.fieldTypes || (Object.keys(typeLabels) as J6FieldType[])).map((type) => (
                <option key={type} value={type}>{typeLabels[type]}</option>
              ))}
            </select>
          </label>
          <label>
            <span><input
              aria-label={`Обязательное поле ${index + 1}`}
              type="checkbox"
              checked={field.required}
              onChange={(event) => updateField(field.editorId, { required: event.target.checked })}
              disabled={disabled || loadingCapture}
            /> Обязательное</span>
          </label>
          <label>
            <span><input
              aria-label={`Чувствительное поле ${index + 1}`}
              type="checkbox"
              checked={field.sensitive}
              onChange={(event) => updateField(field.editorId, { sensitive: event.target.checked })}
              disabled={disabled || loadingCapture}
            /> Чувствительное</span>
          </label>
          <button
            type="button"
            className={styles.secondary}
            aria-label={`Удалить поле ${index + 1}`}
            onClick={() => removeField(field.editorId)}
            disabled={disabled || loadingCapture || fields.length === 1}
          >
            <Trash2 size={14} /> Удалить
          </button>
        </div>
      ))}
      <div className={styles.approvalActions}>
        <button
          type="button"
          className={styles.secondary}
          onClick={() => { setFields((current) => [...current, createField()]); invalidate(); }}
          disabled={disabled || loadingCapture || fields.length >= 64}
        >
          <Plus size={15} /> Добавить поле
        </button>
      </div>
      <button
        type="button"
        className={styles.secondary}
        onClick={prepare}
        disabled={disabled || loadingPolicy || loadingCapture || !policy?.available}
      >
        <ShieldCheck size={15} />
        {loadingCapture
          ? 'Сохраняем проверенные ограничения…'
          : capture
            ? 'Схема, политика и среда готовы'
            : 'Проверить и сохранить настройки данных'}
      </button>
      {capture && (
        <div className={styles.approvalSummary} role="status">
          <strong>Настройки J6 проверены и сохранены</strong>
          <span>{capture.requestedRows} строк для теста {capture.testId}</span>
          <span>После отдельного запуска помощник: проверит план → создаст и проверит данные → ограниченно выдаст их тесту → удалит набор и проверит отсутствие остатков.</span>
          <span>Три проверенные ссылки будут добавлены в план автоматически.</span>
        </div>
      )}
      {error && <div className={styles.error} role="alert">{error}</div>}
    </section>
  );
};

export default J6TestDataContextForm;
