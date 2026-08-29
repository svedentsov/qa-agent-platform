import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
  AlertTriangle,
  CheckCircle2,
  Code2,
  DatabaseZap,
  FileJson,
  GitCompare,
  RefreshCw,
  ShieldCheck,
  UsersRound,
} from 'lucide-react';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  SignalContractConsumerDto,
  SignalContractFieldDto,
  SignalContractQuery,
  SignalContractSummaryDto,
} from '../types';
import {
  useSignalContractDetail,
  useSignalContracts,
  useValidateSignalContractPayload,
} from '../hooks/useAgentOpsGovernanceQueries';
import { formatDateTime } from '../utils';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Checkbox, Input, Label, SearchBox, Select, Textarea } from '../components/GovernanceControls';

type InspectorTab = 'schema' | 'json' | 'checks' | 'consumers' | 'impact';

const TAB_LABELS: Record<InspectorTab, string> = {
  schema: 'Схема',
  json: 'JSON',
  checks: 'Проверки',
  consumers: 'Потребители',
  impact: 'Влияние',
};

const statusLabel = (value?: string | null): string => {
  const labels: Record<string, string> = {
    active: 'Текущая',
    archived: 'Архив',
    compatible: 'Совместимо',
    current: 'Текущая',
    deprecated: 'Устарела',
    draft: 'Черновик',
    error: 'Ошибки',
    failed: 'Ошибки',
    passed: 'Валидно',
    valid: 'Валидно',
    warning: 'Предупреждения',
    unknown: 'Неизвестно',
  };
  return value ? labels[value] ?? value : 'Неизвестно';
};

const statusTone = (value?: string | null): string => {
  const normalized = (value ?? '').toLowerCase();
  if (['valid', 'passed', 'compatible', 'active', 'current'].includes(normalized)) {
    return styles.signalContractBadgeSuccess;
  }
  if (['warning', 'draft', 'unknown'].includes(normalized)) {
    return styles.signalContractBadgeWarning;
  }
  if (['error', 'failed', 'breaking', 'deprecated', 'archived'].includes(normalized)) {
    return styles.signalContractBadgeDanger;
  }
  return styles.signalContractBadgeMuted;
};

const consumerTypeLabel = (value?: string | null): string => {
  const labels: Record<string, string> = {
    evaluation_profile: 'Профиль',
    metric: 'Метрика',
    quality_rule: 'Проверка',
    runtime_extractor: 'Экстрактор',
    source_health: 'Источник',
  };
  return value ? labels[value] ?? value : 'Потребитель';
};

const fieldTypeLabel = (field: SignalContractFieldDto): string =>
  field.format ? `${field.jsonType} (${field.format})` : field.jsonType;

const emptyImpact = {
  total: 0,
  requireUpdate: 0,
  compatible: 0,
};

export const SignalContractsPage: React.FC = () => {
  const [search, setSearch] = useState('');
  const [sourceId, setSourceId] = useState('');
  const [status, setStatus] = useState('');
  const [validationStatus, setValidationStatus] = useState('');
  const [showDeprecated, setShowDeprecated] = useState(false);
  const [selectedId, setSelectedId] = useState<string | undefined>();
  const [activeTab, setActiveTab] = useState<InspectorTab>('schema');
  const [validationPayload, setValidationPayload] = useState('');

  const query: SignalContractQuery = useMemo(
    () => ({
      query: search.trim() || undefined,
      sourceId: sourceId || undefined,
      status: status || undefined,
      validationStatus: validationStatus || undefined,
      showDeprecated,
      limit: 100,
      sort: 'code',
    }),
    [search, showDeprecated, sourceId, status, validationStatus]
  );

  const registryQuery = useSignalContracts(query);
  const contracts = registryQuery.data?.items ?? [];
  const selectedContract = contracts.find((contract) => contract.id === selectedId) ?? contracts[0];
  const detailQuery = useSignalContractDetail(selectedContract?.id);
  const detail = detailQuery.data;
  const validateMutation = useValidateSignalContractPayload();

  useEffect(() => {
    if (!selectedId && contracts.length > 0) {
      setSelectedId(contracts[0].id);
    }
    if (selectedId && contracts.length > 0 && !contracts.some((contract) => contract.id === selectedId)) {
      setSelectedId(contracts[0].id);
    }
  }, [contracts, selectedId]);

  useEffect(() => {
    setValidationPayload('');
  }, [selectedId]);

  const jsonSchema = useMemo(() => JSON.stringify(detail?.jsonSchema ?? {}, null, 2), [detail?.jsonSchema]);
  const compare = detail?.compare;
  const latestValidation = detail?.latestValidation;
  const impact = detail?.impact;

  const runValidation = () => {
    const versionId = detail?.contract.currentVersionId;
    if (!versionId) {
      return;
    }
    const payloadText = validationPayload.trim();
    if (!payloadText) {
      toast.error('Вставьте JSON события для проверки');
      return;
    }
    let payload: Record<string, unknown>;
    try {
      const parsed = JSON.parse(payloadText) as unknown;
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        toast.error('JSON события должен быть объектом');
        return;
      }
      payload = parsed as Record<string, unknown>;
    } catch {
      toast.error('JSON события содержит ошибку');
      return;
    }
    validateMutation.mutate(
      {
        versionId,
        payload: {
          payload,
          context: {
            source: 'signal-contracts-ui',
            contractCode: detail?.contract.code,
            version: detail?.contract.version,
          },
        },
      },
      {
        onSuccess: () => {
          toast.success('Проверка выполнена');
          void detailQuery.refetch();
          void registryQuery.refetch();
        },
        onError: () => toast.error('Не удалось выполнить проверку'),
      }
    );
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Схемы и контракты сигналов"
      subtitle="Версии событий, поля JSON Schema, проверки качества, потребители и влияние изменений."
      toolbar={
        <Button type="button" className={styles.signalContractIconButton} onClick={() => void registryQuery.refetch()} aria-label="Обновить">
          <RefreshCw size={16} />
        </Button>
      }
    >
      <section className={styles.signalContractsShell}>
        <div className={styles.signalContractsToolbar}>
          <SearchBox
            className={styles.signalContractSearch}
            size="medium"
            value={search}
            onChange={(event) => setSearch(event.target.value)}
            placeholder="Фильтр по названию..."
            aria-label="Поиск по названию контракта"
          />
          <Select value={sourceId} onChange={(event) => setSourceId(event.target.value)} className={styles.platformSignalContractSelect}>
            <option value="">Все источники</option>
            {(registryQuery.data?.sources ?? []).map((source) => (
              <option key={source.id} value={source.id}>
                {source.name ?? source.code}
              </option>
            ))}
          </Select>
          <Select value={status} onChange={(event) => setStatus(event.target.value)} className={styles.platformSignalContractSelect}>
            <option value="">Статус: все</option>
            <option value="active">Текущие</option>
            <option value="draft">Черновики</option>
            <option value="deprecated">Устаревшие</option>
          </Select>
          <Select value={validationStatus} onChange={(event) => setValidationStatus(event.target.value)} className={styles.platformSignalContractSelect}>
            <option value="">Проверки: все</option>
            <option value="valid">Валидно</option>
            <option value="warning">Предупреждения</option>
            <option value="error">Ошибки</option>
          </Select>
          <Label className={styles.signalContractToggle}>
            <Checkbox  checked={showDeprecated} onChange={(event) => setShowDeprecated(event.target.checked)} />
            <span>Показывать устаревшие</span>
          </Label>
        </div>

        <div className={styles.signalContractsWorkspace}>
          <div className={styles.signalContractMainPane}>
            <ContractTable
              contracts={contracts}
              selectedId={selectedContract?.id}
              loading={registryQuery.isLoading}
              onSelect={(contract) => {
                setSelectedId(contract.id);
                setActiveTab('schema');
              }}
            />

            <section className={styles.signalContractComparePanel}>
              <div className={styles.signalContractPanelHeader}>
                <div>
                  <h2>Сравнение версий</h2>
                  <p>
                    {compare?.fromVersion?.version ?? '—'} → {compare?.toVersion?.version ?? detail?.contract.version ?? '—'}
                  </p>
                </div>
                <div className={styles.signalContractDiffCounters}>
                  <span className={styles.signalContractDiffAdded}>Добавлено: {compare?.summary.added ?? 0}</span>
                  <span className={styles.signalContractDiffChanged}>Изменено: {compare?.summary.changed ?? 0}</span>
                  <span className={styles.signalContractDiffRemoved}>Удалено: {compare?.summary.removed ?? 0}</span>
                </div>
              </div>
              <div className={styles.signalContractDiffTable}>
                {(compare?.changes ?? []).slice(0, 8).map((change) => (
                  <div key={`${change.fieldPath}-${change.changeType}`} className={styles.signalContractDiffRow}>
                    <code>{change.fieldPath}</code>
                    <span>{change.changeType}</span>
                    <span>{change.fromType ?? '—'} → {change.toType ?? '—'}</span>
                    <span className={`${styles.signalContractBadge} ${statusTone(change.compatibility)}`}>
                      {change.breaking ? 'Ломающее изменение' : statusLabel(change.compatibility)}
                    </span>
                  </div>
                ))}
                {!compare?.changes?.length ? <div className={styles.signalContractEmptyState}>Нет отличий для выбранной пары версий</div> : null}
              </div>
            </section>
          </div>

          <aside className={styles.signalContractInspector}>
            {detail ? (
              <>
                <div className={styles.signalContractInspectorTitle}>
                  <div>
                    <h2>{detail.contract.code}</h2>
                    <p>{detail.contract.source?.name ?? detail.contract.domain ?? 'AgentOps'}</p>
                  </div>
                  <span className={`${styles.signalContractBadge} ${statusTone(detail.contract.status)}`}>
                    {detail.contract.version ?? 'v—'}
                  </span>
                </div>
                <div className={styles.signalContractTabs}>
                  {(Object.keys(TAB_LABELS) as InspectorTab[]).map((tab) => (
                    <Button
                      key={tab}
                      type="button"
                      className={activeTab === tab ? styles.signalContractTabActive : styles.signalContractTab}
                      onClick={() => setActiveTab(tab)}
                    >
                      {TAB_LABELS[tab]}
                    </Button>
                  ))}
                </div>
                {activeTab === 'schema' ? <SchemaTab fields={detail.fields} /> : null}
                {activeTab === 'json' ? (
                  <pre className={styles.signalContractJsonPanel}>
                    <code>{jsonSchema}</code>
                  </pre>
                ) : null}
                {activeTab === 'checks' ? (
                  <ChecksTab
                    validation={latestValidation}
                    onRunValidation={runValidation}
                    running={validateMutation.isPending}
                    payloadText={validationPayload}
                    onPayloadTextChange={setValidationPayload}
                  />
                ) : null}
                {activeTab === 'consumers' ? <ConsumersTab consumers={detail.consumers} /> : null}
                {activeTab === 'impact' ? (
                  <ImpactTab
                    metrics={impact?.metrics ?? emptyImpact}
                    profiles={impact?.profiles ?? emptyImpact}
                    checks={impact?.checks ?? emptyImpact}
                    impactedConsumers={impact?.impactedConsumers ?? []}
                  />
                ) : null}
              </>
            ) : (
              <div className={styles.signalContractEmptyState}>Выберите контракт</div>
            )}
          </aside>
        </div>
      </section>
    </AgentOpsGovernanceTemplate>
  );
};

interface ContractTableProps {
  contracts: SignalContractSummaryDto[];
  selectedId?: string;
  loading: boolean;
  onSelect: (contract: SignalContractSummaryDto) => void;
}

const ContractTable: React.FC<ContractTableProps> = ({ contracts, selectedId, loading, onSelect }) => (
  <section className={styles.signalContractTablePanel}>
    <div className={styles.signalContractTableHeader}>
      <span>Сигнальный контракт</span>
      <span>Версия</span>
      <span>Поля</span>
      <span>Обязательные</span>
      <span>Источник</span>
      <span>Метрики</span>
      <span>Ломающее</span>
      <span>Статус</span>
      <span>Владелец</span>
      <span>Обновлено</span>
    </div>
    <div className={styles.signalContractTableBody}>
      {contracts.map((contract) => (
        <Button
          key={contract.id}
          type="button"
          data-button-height="auto"
          className={`${styles.signalContractRow} ${selectedId === contract.id ? styles.signalContractRowSelected : ''}`}
          onClick={() => onSelect(contract)}
        >
          <span className={styles.signalContractNameCell}>
            <DatabaseZap size={15} />
            <span>
              <strong>{contract.code}</strong>
              <small>{contract.displayName ?? contract.description ?? '—'}</small>
            </span>
          </span>
          <span>{contract.version ?? '—'}</span>
          <span>{contract.fieldCount}</span>
          <span>{contract.requiredFieldCount}</span>
          <span>{contract.source?.name ?? contract.source?.code ?? '—'}</span>
          <span>{contract.compatibleMetricCount}</span>
          <span>{contract.breakingChangeCount || '—'}</span>
          <span className={`${styles.signalContractBadge} ${statusTone(contract.validationStatus)}`}>
            {statusLabel(contract.validationStatus)}
          </span>
          <span>{contract.owner ?? '—'}</span>
          <span>{formatDateTime(contract.updatedAt)}</span>
        </Button>
      ))}
      {loading ? <div className={styles.signalContractEmptyState}>Загрузка контрактов...</div> : null}
      {!loading && contracts.length === 0 ? <div className={styles.signalContractEmptyState}>Контракты не найдены</div> : null}
    </div>
  </section>
);

const SchemaTab: React.FC<{ fields: SignalContractFieldDto[] }> = ({ fields }) => (
  <div className={styles.signalContractFieldTable}>
    <div className={styles.signalContractFieldHeader}>
      <span>Поле</span>
      <span>Тип</span>
      <span>Обяз.</span>
      <span>Описание</span>
    </div>
    {fields.slice(0, 12).map((field) => (
      <div key={field.id} className={styles.signalContractFieldRow}>
        <code>{field.fieldPath}</code>
        <span>{fieldTypeLabel(field)}</span>
        <span>{field.required ? <CheckCircle2 size={15} /> : '—'}</span>
        <span>{field.description ?? field.sourceSignalCode ?? '—'}</span>
      </div>
    ))}
    {fields.length > 12 ? <div className={styles.signalContractShowMore}>Показано 12 из {fields.length}</div> : null}
  </div>
);

interface ChecksTabProps {
  validation?: {
    status: string;
    errorCount: number;
    warningCount: number;
    completedAt?: string | null;
    results: Array<{ id: string; severity: string; fieldPath?: string | null; message: string }>;
  } | null;
  running: boolean;
  onRunValidation: () => void;
  payloadText: string;
  onPayloadTextChange: (value: string) => void;
}

const ChecksTab: React.FC<ChecksTabProps> = ({ validation, running, onRunValidation, payloadText, onPayloadTextChange }) => (
  <div className={styles.signalContractChecks}>
    <Label className={styles.signalContractPayloadEditor}>
      <span>JSON события</span>
      <Textarea
        className={styles.textarea}
        rows={7}
        value={payloadText}
        onChange={(event) => onPayloadTextChange(event.target.value)}
      />
    </Label>
    <div className={styles.signalContractValidationSummary}>
      <span className={`${styles.signalContractBadge} ${statusTone(validation?.status)}`}>
        {statusLabel(validation?.status)}
      </span>
      <span>{validation?.errorCount ?? 0} ошибок</span>
      <span>{validation?.warningCount ?? 0} предупреждений</span>
      <Button type="button" className={styles.signalContractMiniButton} onClick={onRunValidation} disabled={running}>
        <ShieldCheck size={14} />
        Проверить событие
      </Button>
    </div>
    <div className={styles.signalContractValidationList}>
      {(validation?.results ?? []).slice(0, 5).map((result) => (
        <div key={result.id} className={styles.signalContractValidationRow}>
          {result.severity === 'error' ? <AlertTriangle size={15} /> : <ShieldCheck size={15} />}
          <span className={`${styles.signalContractBadge} ${statusTone(result.severity)}`}>{result.severity}</span>
          <strong>{result.fieldPath ?? 'payload'}</strong>
          <span>{result.message}</span>
        </div>
      ))}
      {!validation?.results?.length ? <div className={styles.signalContractEmptyState}>Нет ошибок проверки</div> : null}
    </div>
  </div>
);

const ConsumersTab: React.FC<{ consumers: SignalContractConsumerDto[] }> = ({ consumers }) => (
  <div className={styles.signalContractConsumerGrid}>
    {consumers.slice(0, 12).map((consumer) => (
      <div key={consumer.id} className={styles.signalContractConsumerCard}>
        <UsersRound size={17} />
        <div>
          <strong>{consumer.consumerName ?? consumer.consumerCode}</strong>
          <span>{consumerTypeLabel(consumer.consumerType)} · {consumer.relationRole ?? 'uses'}</span>
        </div>
        <span className={`${styles.signalContractBadge} ${consumer.requiresUpdate ? styles.signalContractBadgeWarning : styles.signalContractBadgeSuccess}`}>
          {consumer.requiresUpdate ? 'Нужно обновить' : 'Совместимо'}
        </span>
      </div>
    ))}
    {!consumers.length ? <div className={styles.signalContractEmptyState}>Потребители не связаны</div> : null}
  </div>
);

interface ImpactTabProps {
  metrics: typeof emptyImpact;
  profiles: typeof emptyImpact;
  checks: typeof emptyImpact;
  impactedConsumers: SignalContractConsumerDto[];
}

const ImpactTab: React.FC<ImpactTabProps> = ({ metrics, profiles, checks, impactedConsumers }) => (
  <div className={styles.signalContractImpact}>
    <div className={styles.signalContractImpactCards}>
      <ImpactCard icon={<Code2 size={18} />} label="Метрики" bucket={metrics} tone="danger" />
      <ImpactCard icon={<FileJson size={18} />} label="Профили" bucket={profiles} tone="warning" />
      <ImpactCard icon={<GitCompare size={18} />} label="Проверки" bucket={checks} tone="success" />
    </div>
    <div className={styles.signalContractImpactedList}>
      {impactedConsumers.slice(0, 6).map((consumer) => (
        <div key={consumer.id} className={styles.signalContractImpactedRow}>
          <strong>{consumer.consumerName ?? consumer.consumerCode}</strong>
          <span>{consumerTypeLabel(consumer.consumerType)}</span>
        </div>
      ))}
      {!impactedConsumers.length ? <div className={styles.signalContractEmptyState}>Обновления потребителей не требуются</div> : null}
    </div>
  </div>
);

const ImpactCard: React.FC<{
  icon: React.ReactNode;
  label: string;
  bucket: typeof emptyImpact;
  tone: 'danger' | 'warning' | 'success';
}> = ({ icon, label, bucket, tone }) => {
  const toneClass = {
    danger: styles.signalContractImpactCardDanger,
    success: styles.signalContractImpactCardSuccess,
    warning: styles.signalContractImpactCardWarning,
  }[tone];
  return (
    <div className={`${styles.signalContractImpactCard} ${toneClass}`}>
      <div>{icon}</div>
      <span>{label}</span>
      <strong>{bucket.requireUpdate}</strong>
      <small>из {bucket.total}</small>
    </div>
  );
};
