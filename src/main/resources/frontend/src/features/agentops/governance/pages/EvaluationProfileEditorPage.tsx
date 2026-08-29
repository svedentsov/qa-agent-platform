import { cspClassName } from '../../../../security/cspDynamicStyles';
import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
  AlertCircle,
  CheckCircle2,
  Code2,
  Crown,
  Globe2,
  Network,
  Save,
  Send,
  Settings2,
  ShieldCheck,
  UserRoundCheck,
  Wrench,
} from 'lucide-react';
import { useRouter } from '../../../../hooks/useRouter';
import {
  useApplyEvaluationProfilePreset,
  useCreateEvaluationProfileDraft,
  useEvaluationProfileEditorWorkspace,
  usePublishEvaluationProfileDraft,
  useSaveEvaluationProfileDraft,
} from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  EvaluationProfileDraftSaveRequest,
  EvaluationProfileGroupEditorRow,
  EvaluationProfileMetricEditorRow,
  EvaluationProfilePolicySettings,
  EvaluationProfilePresetDto,
  EvaluationProfileScenarioPackageDto,
  MetricGroupRuleRequest,
  MetricRuleRequest,
} from '../types';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Checkbox, Input, Label, Select, Textarea } from '../components/GovernanceControls';

type EditorTab = 'metrics' | 'weights' | 'thresholds' | 'scenarios' | 'exclusions' | 'tracing' | 'cost' | 'approval';

const tabs: Array<{ id: EditorTab; label: string }> = [
  { id: 'metrics', label: 'Метрики' },
  { id: 'weights', label: 'Веса' },
  { id: 'thresholds', label: 'Пороги' },
  { id: 'scenarios', label: 'Сценарии' },
  { id: 'exclusions', label: 'Исключения' },
  { id: 'tracing', label: 'Трассировка' },
  { id: 'cost', label: 'Стоимость' },
  { id: 'approval', label: 'Логика одобрения' },
];

const presetIcons: Record<string, React.ReactNode> = {
  universal: <Globe2 size={24} />,
  'security-agent': <ShieldCheck size={24} />,
  orchestrator: <Network size={24} />,
  specialist: <UserRoundCheck size={24} />,
  'tool-agent': <Wrench size={24} />,
  'test-generation-agent': <Code2 size={24} />,
  'executive-governor': <Crown size={24} />,
};

const defaultPolicy: EvaluationProfilePolicySettings = {
  tracingMode: 'full',
  evidencePolicy: 'required',
  costMode: 'optimized',
  maxCostPerRunUsd: null,
  approvalLogic: 'weighted',
  hardGateAction: 'block',
  exclusions: [],
  additionalSettings: {},
};

const asNumber = (value: unknown, fallback = 0): number => {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : fallback;
};

const numericInput = (value: number | null | undefined): string => (
  value === null || value === undefined ? '' : String(value)
);

const verdictLabel = (value?: string | null): string => {
  switch ((value ?? '').toLowerCase()) {
    case 'excellent':
      return 'Отлично';
    case 'good':
    case 'pass':
      return 'Хорошо';
    case 'review':
    case 'warn':
      return 'Условно';
    case 'risk':
    case 'fail':
      return 'Плохо';
    case 'blocked':
      return 'Блокер';
    default:
      return 'Нет данных';
  }
};

const statusLabel = (value?: string | null): string => {
  switch ((value ?? '').toLowerCase()) {
    case 'new':
      return 'Новый';
    case 'draft':
      return 'Черновик';
    case 'published':
    case 'active':
      return 'Опубликован';
    case 'archived':
      return 'Архивирован';
    default:
      return value || 'Новый';
  }
};

const sourceTypeLabel = (value?: string | null): string => {
  switch ((value ?? '').toLowerCase()) {
    case 'automatic':
      return 'Автоматическая';
    case 'llm':
    case 'llm-evaluation':
    case 'llm_evaluation':
      return 'Оценка языковой модели';
    case 'rules':
    case 'rule':
      return 'Правила';
    case 'system':
      return 'Системная';
    default:
      return value || 'Системная';
  }
};

const domainLabel = (value?: string | null): string => {
  switch ((value ?? '').toLowerCase()) {
    case 'universal':
      return 'Универсальный';
    case 'security':
      return 'Безопасность';
    case 'workflow':
      return 'Рабочие процессы';
    case 'tms-qa':
      return 'Управление тестированием';
    case 'portfolio':
      return 'Портфель';
    default:
      return value || 'Универсальный';
  }
};

const policyModeLabel = (kind: 'approval' | 'tracing' | 'cost', value?: string | null): string => {
  const normalized = (value ?? '').toLowerCase();
  if (kind === 'approval') {
    switch (normalized) {
      case 'weighted':
        return 'Взвешенная';
      case 'hard_gate_first':
      case 'hard_gate':
        return 'Сначала жесткие правила';
      case 'hybrid':
        return 'Гибридная';
      default:
        return value || 'Взвешенная';
    }
  }
  if (kind === 'tracing') {
    switch (normalized) {
      case 'full':
        return 'Полная';
      case 'partial':
      case 'standard':
        return 'Частичная';
      case 'minimal':
        return 'Минимальная';
      case 'off':
        return 'Отключена';
      default:
        return value || 'Полная';
    }
  }
  switch (normalized) {
    case 'optimized':
      return 'Оптимизированная';
    case 'balanced':
      return 'Сбалансированная';
    case 'guarded':
      return 'Контролируемая';
    case 'governed':
      return 'Управляемая';
    case 'strict':
      return 'Строгий бюджет';
    default:
      return value || 'Оптимизированная';
  }
};

const summaryStatusLabel = (value?: string | null): string => {
  switch ((value ?? '').toLowerCase()) {
    case 'configured':
      return 'Настроены';
    case 'invalid':
      return 'Требуют исправления';
    default:
      return value || 'Настроены';
  }
};

const toMetricRule = (row: EvaluationProfileMetricEditorRow): MetricRuleRequest => ({
  metricId: row.metricId,
  groupId: row.groupId,
  weightPercent: asNumber(row.weightPercent),
  minValue: asNumber(row.minValue),
  targetValue: asNumber(row.targetValue),
  warnThreshold: asNumber(row.warnThreshold),
  failThreshold: asNumber(row.failThreshold),
  aggregation: row.aggregation ?? 'average',
  scenarioTypes: row.scenarioTypes ?? [],
  impactMode: row.impactMode ?? 'FULL',
  impactWeightFactor: asNumber(row.impactWeightFactor, 1),
  normalizationEnabled: row.normalizationEnabled ?? true,
  normalizationOverride: row.normalizationOverride ?? null,
  hardGate: Boolean(row.hardGate),
  gateMode: row.gateMode ?? 'blocking',
  hardGateAction: row.hardGateAction ?? 'block',
  severity: row.severity ?? (row.hardGate ? 'critical' : 'medium'),
  included: row.required ? true : Boolean(row.included),
  required: Boolean(row.required),
  requiredReason: row.requiredReason ?? null,
  sortOrder: row.sortOrder,
});

const toGroupRule = (row: EvaluationProfileGroupEditorRow): MetricGroupRuleRequest => ({
  groupId: row.groupId,
  weightPercent: asNumber(row.weightPercent),
  minValue: asNumber(row.minValue),
  targetValue: asNumber(row.targetValue),
  warnThreshold: asNumber(row.warnThreshold),
  failThreshold: asNumber(row.failThreshold),
  aggregation: row.aggregation ?? 'average',
  scenarioTypes: row.scenarioTypes ?? [],
  impactMode: row.impactMode ?? 'FULL',
  impactWeightFactor: asNumber(row.impactWeightFactor, 1),
  normalizationEnabled: row.normalizationEnabled ?? true,
  normalizationOverride: row.normalizationOverride ?? null,
  hardGate: Boolean(row.hardGate),
  gateMode: row.gateMode ?? 'blocking',
  hardGateAction: row.hardGateAction ?? 'block',
  severity: row.severity ?? (row.hardGate ? 'critical' : 'medium'),
  included: Boolean(row.included),
  sortOrder: row.sortOrder,
});

const PresetCard: React.FC<{
  preset: EvaluationProfilePresetDto;
  active: boolean;
  disabled: boolean;
  onSelect: () => void;
}> = ({ preset, active, disabled, onSelect }) => (
  <Button
    type="button"
    className={`${styles.profileEditorPresetCard} ${active ? styles.profileEditorPresetCardActive : ''}`}
    onClick={onSelect}
    disabled={disabled}
  >
    <span  className={cspClassName({ color: preset.color ?? undefined }, styles.profileEditorPresetIcon)}>
      {presetIcons[preset.code] ?? <Settings2 size={24} />}
    </span>
    <strong>{preset.name}</strong>
    <small>{preset.subtitle ?? preset.agentClass}</small>
  </Button>
);

const SummaryLine: React.FC<{ label: string; value: React.ReactNode }> = ({ label, value }) => (
  <div className={styles.profileEditorSummaryLine}>
    <span>{label}</span>
    <strong>{value}</strong>
  </div>
);

export const EvaluationProfileEditorPage: React.FC = () => {
  const { search, navigate } = useRouter();
  const params = useMemo(() => new URLSearchParams(search), [search]);
  const [modelVersionId, setModelVersionId] = useState(params.get('modelVersionId') ?? '');
  const [selectedPresetCode, setSelectedPresetCode] = useState(params.get('presetCode') ?? 'universal');
  const [activeTab, setActiveTab] = useState<EditorTab>('metrics');
  const [profileName, setProfileName] = useState('');
  const [profileDescription, setProfileDescription] = useState('');
  const [domainCode, setDomainCode] = useState('universal');
  const [applicabilityScope, setApplicabilityScope] = useState('all_projects');
  const [metrics, setMetrics] = useState<EvaluationProfileMetricEditorRow[]>([]);
  const [groups, setGroups] = useState<EvaluationProfileGroupEditorRow[]>([]);
  const [packages, setPackages] = useState<EvaluationProfileScenarioPackageDto[]>([]);
  const [policy, setPolicy] = useState<EvaluationProfilePolicySettings>(defaultPolicy);
  const [actor, setActor] = useState('');

  const workspaceQuery = useEvaluationProfileEditorWorkspace({
    modelVersionId: modelVersionId || undefined,
    presetCode: !modelVersionId ? selectedPresetCode : undefined,
  });
  const createDraft = useCreateEvaluationProfileDraft();
  const saveDraft = useSaveEvaluationProfileDraft();
  const applyPreset = useApplyEvaluationProfilePreset();
  const publishDraft = usePublishEvaluationProfileDraft();

  const workspace = workspaceQuery.data;
  const selectedPreset = workspace?.presets.find((preset) => preset.code === selectedPresetCode)
    ?? workspace?.presets[0]
    ?? null;
  const blockers = workspace?.blockers ?? workspace?.validation?.errors ?? [];
  const warnings = workspace?.warnings ?? workspace?.validation?.warnings ?? [];
  const summary = workspace?.configurationSummary;
  const expected = workspace?.expectedVerdict;
  const isBusy = createDraft.isPending || saveDraft.isPending || applyPreset.isPending || publishDraft.isPending;

  useEffect(() => {
    setModelVersionId(params.get('modelVersionId') ?? '');
    setSelectedPresetCode(params.get('presetCode') ?? 'universal');
  }, [params]);

  useEffect(() => {
    if (!workspace) {
      return;
    }
    const draft = workspace.draft;
    setProfileName(draft?.name ?? selectedPreset?.name ?? '');
    setProfileDescription(draft?.description ?? selectedPreset?.description ?? '');
    setDomainCode(draft?.domainCode ?? selectedPreset?.domainCode ?? 'universal');
    setApplicabilityScope(draft?.applicabilityScope ?? 'all_projects');
    setSelectedPresetCode(draft?.presetCode ?? selectedPreset?.code ?? 'universal');
    setMetrics(workspace.metrics ?? []);
    setGroups(workspace.groups ?? []);
    setPackages(workspace.scenarioPackages ?? []);
    setPolicy(draft?.policySettings ?? defaultPolicy);
  }, [workspace, selectedPreset?.code, selectedPreset?.description, selectedPreset?.domainCode, selectedPreset?.name]);

  const updateMetric = (index: number, patch: Partial<EvaluationProfileMetricEditorRow>) => {
    setMetrics((current) => current.map((row, rowIndex) => (
      rowIndex === index ? { ...row, ...patch, included: patch.included === false && row.required ? true : patch.included ?? row.included } : row
    )));
  };

  const updateGroup = (index: number, patch: Partial<EvaluationProfileGroupEditorRow>) => {
    setGroups((current) => current.map((row, rowIndex) => (rowIndex === index ? { ...row, ...patch } : row)));
  };

  const updatePackage = (packageId: string, selected: boolean) => {
    setPackages((current) => current.map((item) => (
      item.id === packageId ? { ...item, selected: item.required ? true : selected } : item
    )));
  };

  const payload = (): EvaluationProfileDraftSaveRequest => ({
    name: profileName.trim(),
    description: profileDescription.trim() || null,
    presetCode: selectedPresetCode,
    agentClass: selectedPreset?.agentClass ?? workspace?.draft?.agentClass ?? null,
    domainCode,
    applicabilityScope,
    responseLanguage: workspace?.draft?.responseLanguage ?? 'any',
    metricRules: metrics.map(toMetricRule),
    groupRules: groups.map(toGroupRule),
    scenarioPackageIds: packages.filter((item) => item.selected).map((item) => item.id),
    policySettings: policy,
    versionParameters: {
      formula: workspace?.draft?.formula ?? undefined,
      verdictPassThreshold: workspace?.draft?.verdictPassThreshold ?? undefined,
      verdictWarnThreshold: workspace?.draft?.verdictWarnThreshold ?? undefined,
      verdictFailThreshold: workspace?.draft?.verdictFailThreshold ?? undefined,
      verdictTargetThreshold: workspace?.draft?.verdictTargetThreshold ?? undefined,
      verdictExcellentThreshold: workspace?.draft?.verdictExcellentThreshold ?? undefined,
      normalizationConfig: workspace?.draft?.scoringSettings as Record<string, unknown> | undefined,
    },
    updatedBy: actor.trim() || undefined,
  });

  const save = () => {
    if (!profileName.trim()) {
      toast.error('Укажите имя профиля');
      return;
    }
    if (modelVersionId) {
      saveDraft.mutate(
        { modelVersionId, payload: payload() },
        {
          onSuccess: (result) => {
            toast.success('Черновик сохранен');
            setModelVersionId(result.draft?.modelVersionId ?? modelVersionId);
          },
          onError: (error) => toast.error(error instanceof Error ? error.message : 'Не удалось сохранить черновик'),
        }
      );
      return;
    }
    createDraft.mutate(payload(), {
      onSuccess: (result) => {
        const createdVersionId = result.draft?.modelVersionId ?? '';
        setModelVersionId(createdVersionId);
        if (createdVersionId) {
          navigate(`/agentops/evaluation-profiles/new?modelVersionId=${createdVersionId}`);
        }
        toast.success('Черновик создан');
      },
      onError: (error) => toast.error(error instanceof Error ? error.message : 'Не удалось создать черновик'),
    });
  };

  const publish = () => {
    if (!modelVersionId) {
      toast.error('Сначала сохраните черновик');
      return;
    }
    if (blockers.length) {
      toast.error(blockers[0]);
      return;
    }
    publishDraft.mutate(
      { modelVersionId, requestedBy: actor.trim() || undefined },
      {
        onSuccess: () => toast.success('Профиль опубликован'),
        onError: (error) => toast.error(error instanceof Error ? error.message : 'Не удалось опубликовать профиль'),
      }
    );
  };

  const choosePreset = (preset: EvaluationProfilePresetDto) => {
    setSelectedPresetCode(preset.code);
    if (!modelVersionId) {
      navigate(`/agentops/evaluation-profiles/new?presetCode=${preset.code}`);
      return;
    }
    applyPreset.mutate(
      { modelVersionId, presetCode: preset.code, requestedBy: actor.trim() || undefined },
      {
        onSuccess: () => toast.success('Пресет применен'),
        onError: (error) => toast.error(error instanceof Error ? error.message : 'Не удалось применить пресет'),
      }
    );
  };

  const renderMetrics = () => (
    <div className={styles.profileEditorTableWrap}>
      <table className={styles.profileEditorTable}>
        <thead>
          <tr>
            <th>Вкл.</th>
            <th>Метрика</th>
            <th>Описание</th>
            <th>Направление</th>
            <th>Тип</th>
            <th>Обяз.</th>
          </tr>
        </thead>
        <tbody>
          {metrics.map((metric, index) => (
            <tr key={metric.metricId}>
              <td>
                <Checkbox

                  checked={metric.required || metric.included}
                  disabled={metric.required}
                  onChange={(event) => updateMetric(index, { included: event.target.checked })}
                />
              </td>
              <td>
                <strong>{metric.metricName ?? metric.metricCode}</strong>
                <span>{metric.groupName ?? metric.groupCode}</span>
              </td>
              <td>{metric.metricDescription}</td>
              <td>{metric.metricDirection === 'lower_is_better' ? 'Меньше лучше' : 'Больше лучше'}</td>
              <td>{sourceTypeLabel(metric.sourceType)}</td>
              <td>{metric.required ? <span className={styles.profileEditorLock}>Закреплена</span> : 'Нет'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );

  const renderWeights = () => (
    <div className={styles.profileEditorRows}>
      {groups.map((group, index) => (
        <Label key={group.groupId} className={styles.profileEditorFieldRow}>
          <span>{group.groupName ?? group.groupCode}</span>
          <Input
            type="number"
            min="0"
            max="100"
            step="0.001"
            value={numericInput(group.weightPercent)}
            onChange={(event) => updateGroup(index, { weightPercent: asNumber(event.target.value) })}
          />
        </Label>
      ))}
      <div className={styles.profileEditorHint}>Сумма весов групп: {summary?.totalGroupWeight ?? 0}%</div>
    </div>
  );

  const renderThresholds = () => (
    <div className={styles.profileEditorTableWrap}>
      <table className={styles.profileEditorTable}>
        <thead>
          <tr>
            <th>Метрика</th>
            <th>Цель</th>
            <th>Предупреждение</th>
            <th>Критический</th>
            <th>Жесткое правило</th>
          </tr>
        </thead>
        <tbody>
          {metrics.map((metric, index) => (
            <tr key={metric.metricId}>
              <td>{metric.metricName ?? metric.metricCode}</td>
              <td>
                <Input type="number" value={numericInput(metric.targetValue)} onChange={(event) => updateMetric(index, { targetValue: asNumber(event.target.value) })} />
              </td>
              <td>
                <Input type="number" value={numericInput(metric.warnThreshold)} onChange={(event) => updateMetric(index, { warnThreshold: asNumber(event.target.value) })} />
              </td>
              <td>
                <Input type="number" value={numericInput(metric.failThreshold)} onChange={(event) => updateMetric(index, { failThreshold: asNumber(event.target.value) })} />
              </td>
              <td>
                <Checkbox  checked={metric.hardGate} onChange={(event) => updateMetric(index, { hardGate: event.target.checked })} />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );

  const renderScenarios = () => (
    <div className={styles.profileEditorScenarioGrid}>
      {packages.map((item) => (
        <Label key={item.id} className={styles.profileEditorScenarioItem}>
          <Checkbox

            checked={item.selected}
            disabled={item.required}
            onChange={(event) => updatePackage(item.id, event.target.checked)}
          />
          <span>
            <strong>{item.name}</strong>
            <small>{item.scenarioCount} сценариев · {domainLabel(item.domainCode)}</small>
          </span>
        </Label>
      ))}
    </div>
  );

  const renderPolicy = () => {
    if (activeTab === 'exclusions') {
      return (
        <div className={styles.profileEditorRows}>
          <Label className={styles.profileEditorFieldRow}>
            <span>Исключения</span>
            <Input
              value={policy.exclusions.join(', ')}
              onChange={(event) => setPolicy((current) => ({
                ...current,
                exclusions: event.target.value.split(',').map((item) => item.trim()).filter(Boolean),
              }))}
            />
          </Label>
        </div>
      );
    }
    if (activeTab === 'tracing') {
      return (
        <div className={styles.profileEditorRows}>
          <Label className={styles.profileEditorFieldRow}>
            <span>Режим трассировки</span>
            <Select value={policy.tracingMode} onChange={(event) => setPolicy((current) => ({ ...current, tracingMode: event.target.value }))}>
              <option value="full">Полная</option>
              <option value="partial">Частичная</option>
              <option value="off">Отключена</option>
            </Select>
          </Label>
          <Label className={styles.profileEditorFieldRow}>
            <span>Политика доказательств</span>
            <Select value={policy.evidencePolicy} onChange={(event) => setPolicy((current) => ({ ...current, evidencePolicy: event.target.value }))}>
              <option value="strict">Строгая</option>
              <option value="required">Обязательная</option>
              <option value="sampled">Выборочная</option>
            </Select>
          </Label>
        </div>
      );
    }
    if (activeTab === 'cost') {
      return (
        <div className={styles.profileEditorRows}>
          <Label className={styles.profileEditorFieldRow}>
            <span>Режим стоимости</span>
            <Select value={policy.costMode} onChange={(event) => setPolicy((current) => ({ ...current, costMode: event.target.value }))}>
              <option value="optimized">Оптимизированная</option>
              <option value="balanced">Сбалансированная</option>
              <option value="guarded">Контролируемая</option>
              <option value="governed">Управляемая</option>
            </Select>
          </Label>
          <Label className={styles.profileEditorFieldRow}>
            <span>Макс. стоимость запуска, USD</span>
            <Input
              type="number"
              min="0"
              step="0.01"
              value={numericInput(policy.maxCostPerRunUsd)}
              onChange={(event) => setPolicy((current) => ({ ...current, maxCostPerRunUsd: asNumber(event.target.value) }))}
            />
          </Label>
        </div>
      );
    }
    return (
      <div className={styles.profileEditorRows}>
        <Label className={styles.profileEditorFieldRow}>
          <span>Логика одобрения</span>
          <Select value={policy.approvalLogic} onChange={(event) => setPolicy((current) => ({ ...current, approvalLogic: event.target.value }))}>
            <option value="weighted">Взвешенная</option>
            <option value="hard_gate_first">Сначала жесткие правила</option>
            <option value="hybrid">Гибридная</option>
          </Select>
        </Label>
        <Label className={styles.profileEditorFieldRow}>
          <span>Действие жесткого правила</span>
          <Select value={policy.hardGateAction} onChange={(event) => setPolicy((current) => ({ ...current, hardGateAction: event.target.value }))}>
            <option value="block">Блокировать</option>
            <option value="review">На ревью</option>
            <option value="escalate">Эскалировать</option>
          </Select>
        </Label>
      </div>
    );
  };

  const renderActiveTab = () => {
    if (activeTab === 'metrics') {
      return renderMetrics();
    }
    if (activeTab === 'weights') {
      return renderWeights();
    }
    if (activeTab === 'thresholds') {
      return renderThresholds();
    }
    if (activeTab === 'scenarios') {
      return renderScenarios();
    }
    return renderPolicy();
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Новый профиль оценки"
      subtitle="Профиль определяет метрики, веса, пороги, сценарии и правила принятия решения."
      toolbar={(
        <div className={styles.profileEditorActions}>
          <Input
            className={styles.profileEditorActor}
            placeholder="Автор изменения"
            value={actor}
            onChange={(event) => setActor(event.target.value)}
          />
          <Button type="button" className={styles.secondaryButton} onClick={save} disabled={isBusy}>
            <Save size={16} />
            <span>Сохранить черновик</span>
          </Button>
          <Button type="button" className={styles.primaryButton} onClick={publish} disabled={isBusy || !modelVersionId || blockers.length > 0}>
            <Send size={16} />
            <span>Опубликовать профиль</span>
          </Button>
        </div>
      )}
    >
      <div className={styles.profileEditorRoot}>
        <div className={styles.profileEditorMain}>
          <section className={styles.profileEditorIntro}>
            <div className={styles.profileEditorTitleRow}>
              <Input
                className={styles.profileEditorNameInput}
                value={profileName}
                onChange={(event) => setProfileName(event.target.value)}
                placeholder="Имя профиля"
              />
              <Select value={domainCode} onChange={(event) => setDomainCode(event.target.value)}>
                <option value="universal">Универсальный</option>
                <option value="security">Безопасность</option>
            <option value="workflow">Рабочие процессы</option>
            <option value="tms-qa">Управление тестированием</option>
                <option value="portfolio">Портфель</option>
              </Select>
              <Select value={applicabilityScope} onChange={(event) => setApplicabilityScope(event.target.value)}>
                <option value="all_projects">Все проекты</option>
                <option value="current_project">Текущий проект</option>
                <option value="selected_projects">Выбранные проекты</option>
              </Select>
            </div>
            <Textarea
              value={profileDescription}
              onChange={(event) => setProfileDescription(event.target.value)}
              placeholder="Описание профиля"
              rows={2}
            />
          </section>

          <section className={styles.profileEditorSection}>
            <div className={styles.profileEditorSectionHeader}>
              <h2>Пресеты профилей</h2>
              {workspaceQuery.isFetching ? <span>Обновление...</span> : null}
            </div>
            <div className={styles.profileEditorPresetGrid}>
              {(workspace?.presets ?? []).map((preset) => (
                <PresetCard
                  key={preset.code}
                  preset={preset}
                  active={preset.code === selectedPresetCode}
                  disabled={isBusy}
                  onSelect={() => choosePreset(preset)}
                />
              ))}
            </div>
          </section>

          <section className={styles.profileEditorSection}>
            <nav className={styles.profileEditorTabs}>
              {tabs.map((tab) => (
                <Button
                  type="button"
                  key={tab.id}
                  className={activeTab === tab.id ? styles.profileEditorTabActive : ''}
                  onClick={() => setActiveTab(tab.id)}
                >
                  {tab.label}
                </Button>
              ))}
            </nav>
            <div className={styles.profileEditorTabBody}>
              {workspaceQuery.isLoading ? (
                <div className={styles.profileEditorEmpty}>Загрузка редактора...</div>
              ) : renderActiveTab()}
            </div>
          </section>
        </div>

        <aside className={styles.profileEditorRail}>
          <section className={styles.profileEditorRailPanel}>
            <h2>Предпросмотр профиля</h2>
            <SummaryLine label="Имя профиля" value={profileName || 'Без имени'} />
            <SummaryLine label="Класс агента" value={selectedPreset?.agentClass ?? workspace?.draft?.agentClass ?? 'Универсальный'} />
            <SummaryLine label="Статус" value={statusLabel(workspace?.draft?.status)} />
          </section>

          <section className={styles.profileEditorRailPanel}>
            <h2>Сводка конфигурации</h2>
            <SummaryLine label="Метрики" value={`${summary?.includedMetricCount ?? metrics.filter((item) => item.included).length} из ${summary?.metricCount ?? metrics.length}`} />
            <SummaryLine label="Обязательные" value={summary?.requiredMetricCount ?? metrics.filter((item) => item.required).length} />
            <SummaryLine label="Сценарии" value={`${summary?.scenarioSetCount ?? packages.filter((item) => item.selected).length} набора`} />
            <SummaryLine label="Веса" value={summaryStatusLabel(summary?.weightsStatus)} />
            <SummaryLine label="Пороги" value={summary?.thresholdsStatus ?? '3 уровня'} />
            <SummaryLine label="Логика" value={policyModeLabel('approval', summary?.approvalLogic ?? policy.approvalLogic)} />
            <SummaryLine label="Трассировка" value={policyModeLabel('tracing', summary?.tracingMode ?? policy.tracingMode)} />
            <SummaryLine label="Стоимость" value={policyModeLabel('cost', summary?.costMode ?? policy.costMode)} />
          </section>

          <section className={styles.profileEditorRailPanel}>
            <h2>Ожидаемый вердикт</h2>
            <div className={styles.profileEditorScoreCard}>
              <strong>{expected?.score ?? '—'}</strong>
              {expected?.score === null || expected?.score === undefined ? null : <span>/100</span>}
              <small>{verdictLabel(expected?.label)}</small>
            </div>
            <div className={styles.profileEditorDistribution}>
              {expected?.distribution?.length ? (
                expected.distribution.map((item) => (
                  <SummaryLine key={item.verdict} label={verdictLabel(item.verdict)} value={`${item.percent}%`} />
                ))
              ) : (
                <div className={styles.profileEditorEmpty}>Нет исторических scorecards для расчета прогноза</div>
              )}
            </div>
          </section>

          <section className={styles.profileEditorRailPanel}>
            <h2>Готовность</h2>
            {blockers.length ? (
              <div className={styles.profileEditorValidationBad}>
                <AlertCircle size={18} />
                <span>{blockers[0]}</span>
              </div>
            ) : (
              <div className={styles.profileEditorValidationGood}>
                <CheckCircle2 size={18} />
                <span>Профиль готов к публикации</span>
              </div>
            )}
            {warnings.slice(0, 3).map((warning) => (
              <div key={warning} className={styles.profileEditorWarning}>{warning}</div>
            ))}
          </section>
        </aside>
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
