import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
  AlertTriangle,
  CheckCircle2,
  CircleDot,
  MinusCircle,
  Plus,
  RefreshCw,
  Save,
  Search,
  Settings2,
  ShieldCheck,
  X,
} from 'lucide-react';
import {
  useCreateDomainManagementDomain,
  useDomainManagementMatrix,
  useEvaluationModelConfiguration,
  useUpdateDomainManagementAgentTypes,
  useUpdateDomainManagementDomain,
  useUpdateDomainManagementFormulaSettings,
  useUpdateDomainManagementGroupRules,
  useUpdateDomainManagementMetricRules,
  useUpsertDomainManagementEnvironmentOverride,
} from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  DomainManagementCellDto,
  DomainManagementConflictDto,
  DomainManagementFormulaDto,
  DomainManagementFormulaSettingsRequest,
  DomainManagementDomainRowDto,
  DomainManagementMatrixResponse,
  DomainManagementProfileDto,
  MetricGroupRuleRequest,
  MetricRuleRequest,
} from '../types';
import { canonicalDomainCode, displayDomainName } from '../utils/metricDomains';
import styles from '../styles/AgentOpsGovernance.module.css';

interface MetricGroupRuleDraft extends MetricGroupRuleRequest {
  ruleId?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  groupDescription?: string | null;
}

interface MetricRuleDraft extends MetricRuleRequest {
  ruleId?: string | null;
  metricCode?: string | null;
  metricName?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
}

interface DomainManagementDomainFormPayload {
  code?: string;
  name: string;
  description?: string;
  sortOrder?: number;
  status?: string;
  createProfile?: boolean;
  profileCode?: string;
  profileName?: string;
  profileDescription?: string;
  supportedAgentTypes?: string[];
}

interface RuleFocusTarget {
  ruleKind: 'group' | 'metric';
  ruleId: string;
}

const STATUS_LABELS: Record<string, string> = {
  assigned: 'Назначено',
  partial: 'Частично',
  not_assigned: 'Не назначено',
  conflict: 'Конфликт',
};

const AGENT_STATUS_LABELS: Record<string, string> = {
  active: 'Активен',
  evaluated: 'Оценен',
  draft_profile: 'Черновик',
  no_recent_score: 'Нет оценки',
};

const PROFILE_STATUS_LABELS: Record<string, string> = {
  active: 'Активен',
  draft: 'Черновик',
  inactive: 'Неактивен',
  archived: 'В архиве',
};

const GATE_SCOPE_LABELS: Record<string, string> = {
  group: 'группа',
  metric: 'метрика',
};

const formatNumber = (value?: number | null, digits = 1): string => {
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return '—';
  }
  const formatted = Number(value).toFixed(digits);
  if (!formatted.includes('.')) {
    return formatted;
  }
  return formatted.replace(/0+$/, '').replace(/\.$/, '');
};

const formatPercent = (value?: number | null): string => `${formatNumber(value)}%`;

const clampPercent = (value?: number | null): number => {
  if (value === undefined || value === null || Number.isNaN(Number(value))) {
    return 0;
  }
  return Math.min(100, Math.max(0, Number(value)));
};

const initialParam = (key: string): string => {
  if (typeof window === 'undefined') {
    return '';
  }
  return new URLSearchParams(window.location.search).get(key) ?? '';
};

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

const isUuid = (value?: string | null): value is string => Boolean(value && UUID_PATTERN.test(value));

const isConcreteEnvironment = (environment?: string | null): environment is string =>
  Boolean(environment?.trim()) && environment!.trim().toLowerCase() !== 'unknown';

const statusIcon = (status: string) => {
  if (status === 'assigned') {
    return <CheckCircle2 size={18} />;
  }
  if (status === 'partial') {
    return <CircleDot size={18} />;
  }
  if (status === 'conflict') {
    return <AlertTriangle size={18} />;
  }
  return <MinusCircle size={18} />;
};

const statusClass = (status: string): string => {
  if (status === 'assigned') {
    return styles.domainManagementStatusAssigned;
  }
  if (status === 'partial') {
    return styles.domainManagementStatusPartial;
  }
  if (status === 'conflict') {
    return styles.domainManagementStatusConflict;
  }
  return styles.domainManagementStatusEmpty;
};

const cellTitle = (cell: {
  tooltip?: string | null;
  statusReason?: string | null;
  statusDetails?: string[];
  partialReasons?: string[];
}): string | undefined => {
  const details = [
    cell.statusReason,
    ...(cell.statusDetails ?? []),
    ...(cell.partialReasons ?? []),
  ].filter(Boolean);
  if (details.length > 0) {
    return Array.from(new Set(details)).join(' ');
  }
  return cell.tooltip ?? undefined;
};

const toGroupDraft = (rules?: MetricGroupRuleDraft[]): MetricGroupRuleDraft[] =>
  (rules ?? []).map((rule, index) => ({
    ruleId: rule.ruleId ?? (rule as MetricGroupRuleDraft & { id?: string | null }).id ?? null,
    groupId: rule.groupId,
    groupCode: rule.groupCode ?? null,
    groupName: rule.groupName ?? null,
    groupDescription: rule.groupDescription ?? null,
    weightPercent: Number(rule.weightPercent ?? 0),
    minValue: Number(rule.minValue ?? 0),
    targetValue: Number(rule.targetValue ?? 1),
    warnThreshold: Number(rule.warnThreshold ?? 0.7),
    failThreshold: Number(rule.failThreshold ?? 0.4),
    aggregation: rule.aggregation || 'average',
    scenarioTypes: rule.scenarioTypes ?? [],
    impactMode: rule.impactMode || 'FULL',
    impactWeightFactor: Number(rule.impactWeightFactor ?? 1),
    normalizationEnabled: rule.normalizationEnabled ?? true,
    normalizationOverride: rule.normalizationOverride ?? null,
    hardGate: Boolean(rule.hardGate),
    gateMode: rule.gateMode || 'blocking',
    hardGateAction: rule.hardGateAction || 'block',
    severity: rule.severity || 'medium',
    included: rule.included ?? true,
    sortOrder: rule.sortOrder ?? (index + 1) * 10,
  }));

const ruleLabel = (rule: MetricGroupRuleDraft): string => rule.groupName || rule.groupCode || rule.groupId;

const toMetricDraft = (rules?: MetricRuleDraft[]): MetricRuleDraft[] =>
  (rules ?? []).map((rule, index) => ({
    ruleId: rule.ruleId ?? (rule as MetricRuleDraft & { id?: string | null }).id ?? null,
    metricId: rule.metricId,
    groupId: rule.groupId,
    metricCode: rule.metricCode ?? null,
    metricName: rule.metricName ?? null,
    groupCode: rule.groupCode ?? null,
    groupName: rule.groupName ?? null,
    weightPercent: Number(rule.weightPercent ?? 0),
    minValue: Number(rule.minValue ?? 0),
    targetValue: Number(rule.targetValue ?? 1),
    warnThreshold: Number(rule.warnThreshold ?? 0.7),
    failThreshold: Number(rule.failThreshold ?? 0.4),
    aggregation: rule.aggregation || 'average',
    scenarioTypes: rule.scenarioTypes ?? [],
    impactMode: rule.impactMode || 'FULL',
    impactWeightFactor: Number(rule.impactWeightFactor ?? 1),
    normalizationEnabled: rule.normalizationEnabled ?? true,
    normalizationOverride: rule.normalizationOverride ?? null,
    hardGate: Boolean(rule.hardGate),
    gateMode: rule.gateMode || 'blocking',
    hardGateAction: rule.hardGateAction || 'block',
    severity: rule.severity || 'medium',
    included: rule.included ?? true,
    sortOrder: rule.sortOrder ?? (index + 1) * 10,
  }));

const metricLabel = (rule: MetricRuleDraft): string => rule.metricName || rule.metricCode || rule.metricId;

const formulaStatus = (
  profile: DomainManagementProfileDto | null | undefined,
  formula: DomainManagementFormulaDto | null | undefined
): { label: string; description: string; tone: 'ok' | 'draft' | 'warning' | 'danger' | 'muted' } => {
  if (!profile) {
    return {
      label: 'Нет профиля',
      description: 'Формула появится после привязки доменного профиля.',
      tone: 'muted',
    };
  }
  if (!formula?.expression) {
    return {
      label: 'Невалидная',
      description: 'Задайте выражение итогового балла в черновой версии.',
      tone: 'warning',
    };
  }
  if (!formula.balanced) {
    return {
      label: 'Несбалансирована',
      description: 'Проверьте сумму весов включенных групп.',
      tone: 'danger',
    };
  }
  if (profile.draftVersionId) {
    return {
      label: 'Черновая',
      description: 'Изменения применяются к черновой версии профиля.',
      tone: 'draft',
    };
  }
  return {
    label: 'Активна',
    description: 'Используется опубликованная версия профиля.',
    tone: 'ok',
  };
};

const conflictRuleTarget = (conflict: Pick<DomainManagementConflictDto, 'ruleKind' | 'ruleId'>): RuleFocusTarget | null => {
  if (!conflict.ruleId) {
    return null;
  }
  const ruleKind = conflict.ruleKind?.toLowerCase();
  if (ruleKind !== 'group' && ruleKind !== 'metric') {
    return null;
  }
  return { ruleKind, ruleId: conflict.ruleId };
};

interface DomainEditorProps {
  mode: 'create' | 'edit';
  matrix?: DomainManagementMatrixResponse;
  groupRules: MetricGroupRuleDraft[];
  metricRules: MetricRuleDraft[];
  initialRuleFocus?: RuleFocusTarget | null;
  onClose: () => void;
  onCreateDomain: (payload: DomainManagementDomainFormPayload) => Promise<void>;
  onUpdateDomain: (payload: DomainManagementDomainFormPayload) => Promise<void>;
  onUpdateGroupRules: (rules: MetricGroupRuleDraft[]) => Promise<void>;
  onUpdateMetricRules: (rules: MetricRuleDraft[]) => Promise<void>;
  onUpdateAgentTypes: (agentTypes: string[]) => Promise<void>;
  onUpdateFormulaSettings: (payload: DomainManagementFormulaSettingsRequest) => Promise<void>;
  onUpsertEnvironmentOverride: (payload: {
    ruleId: string;
    ruleKind: 'group' | 'metric';
    environment: string;
    weightPercent?: number | null;
    warnThreshold?: number | null;
    failThreshold?: number | null;
    hardGate?: boolean | null;
    gateMode?: string | null;
    hardGateAction?: string | null;
    severity?: string | null;
  }) => Promise<void>;
  isSaving: boolean;
}

const DomainEditor: React.FC<DomainEditorProps> = ({
  mode,
  matrix,
  groupRules,
  metricRules,
  initialRuleFocus,
  onClose,
  onCreateDomain,
  onUpdateDomain,
  onUpdateGroupRules,
  onUpdateMetricRules,
  onUpdateAgentTypes,
  onUpdateFormulaSettings,
  onUpsertEnvironmentOverride,
  isSaving,
}) => {
  const domain = matrix?.inspector?.domain;
  const thresholds = matrix?.inspector?.thresholds;
  const formula = matrix?.inspector?.formula;
  const [code, setCode] = useState(canonicalDomainCode(domain?.code));
  const [name, setName] = useState(displayDomainName(domain?.code, domain?.name));
  const [description, setDescription] = useState(domain?.description ?? '');
  const [sortOrder, setSortOrder] = useState(String(domain?.sortOrder ?? 0));
  const [domainStatus, setDomainStatus] = useState(domain?.status ?? 'active');
  const [createProfile, setCreateProfile] = useState(mode === 'create');
  const [profileName, setProfileName] = useState('');
  const [profileCode, setProfileCode] = useState('');
  const [formulaExpression, setFormulaExpression] = useState(formula?.sourceExpression ?? '');
  const [passThreshold, setPassThreshold] = useState(String(thresholds?.pass ?? 80));
  const [warnThreshold, setWarnThreshold] = useState(String(thresholds?.warn ?? 60));
  const [failThreshold, setFailThreshold] = useState(String(thresholds?.fail ?? 0));
  const [targetThreshold, setTargetThreshold] = useState(String(thresholds?.target ?? thresholds?.pass ?? 80));
  const [excellentThreshold, setExcellentThreshold] = useState(String(thresholds?.excellent ?? thresholds?.target ?? thresholds?.pass ?? 80));
  const [draftRules, setDraftRules] = useState<MetricGroupRuleDraft[]>(() => toGroupDraft(groupRules));
  const [draftMetricRules, setDraftMetricRules] = useState<MetricRuleDraft[]>(() => toMetricDraft(metricRules));
  const [agentTypes, setAgentTypes] = useState<string[]>(() =>
    (matrix?.inspector?.supportedAgentTypes ?? []).filter((agent) => agent.supported).map((agent) => agent.name)
  );
  const [overrideRuleId, setOverrideRuleId] = useState('');
  const [overrideEnvironment, setOverrideEnvironment] = useState('');
  const [overrideWeight, setOverrideWeight] = useState('');
  const [overrideWarn, setOverrideWarn] = useState('');
  const [overrideFail, setOverrideFail] = useState('');
  const [overrideHardGate, setOverrideHardGate] = useState(false);
  const [overrideGateMode, setOverrideGateMode] = useState('blocking');
  const [overrideAction, setOverrideAction] = useState('block');
  const [overrideSeverity, setOverrideSeverity] = useState('medium');
  const canEditProfileSettings = mode === 'edit' && Boolean(matrix?.inspector?.editable);

  useEffect(() => {
    setCode(mode === 'create' ? '' : canonicalDomainCode(domain?.code));
    setName(mode === 'create' ? '' : displayDomainName(domain?.code, domain?.name));
    setDescription(mode === 'create' ? '' : domain?.description ?? '');
    setSortOrder(String(mode === 'create' ? 0 : domain?.sortOrder ?? 0));
    setDomainStatus(mode === 'create' ? 'active' : domain?.status ?? 'active');
    setCreateProfile(mode === 'create');
    setProfileName('');
    setProfileCode('');
  }, [domain, mode]);

  useEffect(() => {
    setFormulaExpression(mode === 'create' ? '' : formula?.sourceExpression ?? '');
    setPassThreshold(String(mode === 'create' ? 80 : thresholds?.pass ?? 80));
    setWarnThreshold(String(mode === 'create' ? 60 : thresholds?.warn ?? 60));
    setFailThreshold(String(mode === 'create' ? 0 : thresholds?.fail ?? 0));
    setTargetThreshold(String(mode === 'create' ? 80 : thresholds?.target ?? thresholds?.pass ?? 80));
    setExcellentThreshold(String(mode === 'create' ? 80 : thresholds?.excellent ?? thresholds?.target ?? thresholds?.pass ?? 80));
  }, [formula, mode, thresholds]);

  useEffect(() => {
    setDraftRules(toGroupDraft(groupRules));
  }, [groupRules]);

  useEffect(() => {
    setDraftMetricRules(toMetricDraft(metricRules));
  }, [metricRules]);

  useEffect(() => {
    setAgentTypes((matrix?.inspector?.supportedAgentTypes ?? []).filter((agent) => agent.supported).map((agent) => agent.name));
  }, [matrix]);

  useEffect(() => {
    if (mode !== 'edit' || !initialRuleFocus?.ruleId) {
      return undefined;
    }
    const timer = window.setTimeout(() => {
      const target = Array.from(document.querySelectorAll<HTMLElement>('[data-domain-management-rule]'))
        .find((element) =>
          element.dataset.ruleKind === initialRuleFocus.ruleKind
          && element.dataset.ruleId === initialRuleFocus.ruleId
        );
      target?.scrollIntoView?.({ block: 'center' });
      target?.focus({ preventScroll: true });
    }, 0);
    return () => window.clearTimeout(timer);
  }, [draftMetricRules, draftRules, initialRuleFocus?.ruleId, initialRuleFocus?.ruleKind, mode]);

  const patchRule = (groupId: string, patch: Partial<MetricGroupRuleDraft>) => {
    setDraftRules((current) => current.map((rule) => (rule.groupId === groupId ? { ...rule, ...patch } : rule)));
  };

  const patchMetricRule = (metricId: string, patch: Partial<MetricRuleDraft>) => {
    setDraftMetricRules((current) => current.map((rule) => (rule.metricId === metricId ? { ...rule, ...patch } : rule)));
  };

  const toggleAgentType = (agentType: string, enabled: boolean) => {
    setAgentTypes((current) => {
      if (enabled) {
        return Array.from(new Set([...current, agentType]));
      }
      return current.filter((item) => item !== agentType);
    });
  };

  const includedWeightTotal = draftRules
    .filter((rule) => rule.included)
    .reduce((sum, rule) => sum + Number(rule.weightPercent ?? 0), 0);
  const hasWeightError = canEditProfileSettings && draftRules.some((rule) => rule.included) && Math.abs(includedWeightTotal - 100) > 0.01;
  const hasThresholdError = canEditProfileSettings && [...draftRules, ...draftMetricRules].some((rule) =>
    rule.included && Number(rule.failThreshold ?? 0) >= Number(rule.warnThreshold ?? 0)
  );
  const passThresholdValue = Number(passThreshold);
  const warnThresholdValue = Number(warnThreshold);
  const failThresholdValue = Number(failThreshold);
  const targetThresholdValue = Number(targetThreshold);
  const excellentThresholdValue = Number(excellentThreshold);
  const hasVerdictThresholdError = canEditProfileSettings
    && (
      Number.isNaN(passThresholdValue)
      || Number.isNaN(warnThresholdValue)
      || Number.isNaN(failThresholdValue)
      || Number.isNaN(targetThresholdValue)
      || Number.isNaN(excellentThresholdValue)
      || failThresholdValue >= warnThresholdValue
      || warnThresholdValue >= passThresholdValue
      || passThresholdValue > targetThresholdValue
      || targetThresholdValue > excellentThresholdValue
    );
  const overrideOptions = [
    ...draftRules
      .filter((rule) => rule.ruleId)
      .map((rule) => ({ value: `group:${rule.ruleId}`, label: `Группа · ${ruleLabel(rule)}` })),
    ...draftMetricRules
      .filter((rule) => rule.ruleId)
      .map((rule) => ({ value: `metric:${rule.ruleId}`, label: `Метрика · ${metricLabel(rule)}` })),
  ];
  const validationMessage = hasWeightError
    ? `Сумма весов включенных групп должна быть 100%, сейчас ${formatNumber(includedWeightTotal)}%.`
    : hasThresholdError
      ? 'Порог отказа должен быть ниже порога предупреждения для каждого включенного правила.'
      : hasVerdictThresholdError
        ? 'Пороги вердикта должны идти по возрастанию: Отказ < Предупреждение < Проходной <= Цель <= Отлично.'
      : `Сумма весов включенных групп: ${formatNumber(includedWeightTotal)}%.`;
  const isSubmitDisabled = isSaving || hasWeightError || hasThresholdError || hasVerdictThresholdError;

  const submit = async (event: React.FormEvent) => {
    event.preventDefault();
    if (!name.trim()) {
      toast.error('Укажите название домена');
      return;
    }
    const payload = {
      code: canonicalDomainCode(code) || undefined,
      name: name.trim(),
      description: description.trim() || undefined,
      sortOrder: Number(sortOrder) || 0,
      status: domainStatus,
      createProfile,
      profileName: profileName.trim() || undefined,
      profileCode: profileCode.trim() || undefined,
      profileDescription: description.trim() || undefined,
      supportedAgentTypes: agentTypes,
    };
    if (mode === 'create') {
      await onCreateDomain(payload);
      return;
    }
    await onUpdateDomain(payload);
    if (!canEditProfileSettings) {
      toast.success('Домен обновлен');
      onClose();
      return;
    }
    await onUpdateFormulaSettings({
      formula: formulaExpression.trim() || null,
      verdictPassThreshold: passThresholdValue,
      verdictWarnThreshold: warnThresholdValue,
      verdictFailThreshold: failThresholdValue,
      verdictTargetThreshold: targetThresholdValue,
      verdictExcellentThreshold: excellentThresholdValue,
    });
    await onUpdateGroupRules(draftRules);
    await onUpdateMetricRules(draftMetricRules);
    await onUpdateAgentTypes(agentTypes);
    if (overrideRuleId && overrideEnvironment.trim()) {
      const [ruleKind, ruleId] = overrideRuleId.split(':');
      await onUpsertEnvironmentOverride({
        ruleKind: ruleKind === 'group' ? 'group' : 'metric',
        ruleId,
        environment: overrideEnvironment.trim(),
        weightPercent: overrideWeight.trim() ? Number(overrideWeight) : null,
        warnThreshold: overrideWarn.trim() ? Number(overrideWarn) : null,
        failThreshold: overrideFail.trim() ? Number(overrideFail) : null,
        hardGate: overrideHardGate,
        gateMode: overrideGateMode,
        hardGateAction: overrideAction,
        severity: overrideSeverity,
      });
    }
    toast.success('Домен обновлен');
    onClose();
  };

  return (
    <div className={styles.domainManagementDrawerBackdrop} role="presentation">
      <form className={styles.domainManagementDrawer} onSubmit={submit}>
        <div className={styles.domainManagementDrawerHeader}>
          <div>
            <h2>{mode === 'create' ? 'Создать домен' : 'Редактировать домен'}</h2>
            <p>{mode === 'create' ? 'Добавьте домен оценивания.' : 'Обновите параметры и группы метрик.'}</p>
          </div>
          <button type="button" className={styles.iconButton} onClick={onClose} title="Закрыть">
            <X size={17} />
          </button>
        </div>

        <div className={styles.domainManagementFormGrid}>
          <label>
            <span>Код</span>
            <input className={styles.input} value={code} disabled={mode === 'edit'} onChange={(event) => setCode(event.target.value)} />
          </label>
          <label>
            <span>Название</span>
            <input className={styles.input} value={name} onChange={(event) => setName(event.target.value)} />
          </label>
          <label className={styles.domainManagementWideField}>
            <span>Описание</span>
            <textarea value={description} onChange={(event) => setDescription(event.target.value)} />
          </label>
          <label>
            <span>Порядок</span>
            <input className={styles.input} type="number" value={sortOrder} onChange={(event) => setSortOrder(event.target.value)} />
          </label>
          <label>
            <span>Статус</span>
            <select className={styles.select} value={domainStatus} onChange={(event) => setDomainStatus(event.target.value)}>
              <option value="active">Активен</option>
              <option value="inactive">Неактивен</option>
            </select>
          </label>
        </div>

        {mode === 'create' ? (
          <section className={styles.domainManagementEditorSection}>
            <label className={styles.domainManagementInlineCheck}>
              <input type="checkbox" checked={createProfile} onChange={(event) => setCreateProfile(event.target.checked)} />
              <span>Создать доменный профиль</span>
            </label>
            {createProfile ? (
              <div className={styles.domainManagementFormGrid}>
                <label>
                  <span>Код профиля</span>
                  <input className={styles.input} value={profileCode} onChange={(event) => setProfileCode(event.target.value)} />
                </label>
                <label>
                  <span>Название профиля</span>
                  <input
                    className={styles.input}
                    value={profileName}
                    placeholder={name ? `${name} — качество` : ''}
                    onChange={(event) => setProfileName(event.target.value)}
                  />
                </label>
              </div>
            ) : null}
          </section>
        ) : null}

        {mode === 'edit' ? (
          <>
          {!canEditProfileSettings ? (
            <div className={styles.domainManagementValidationBox}>
              <strong>Профиль опубликован и доступен только для просмотра.</strong>
              <span>Создайте или выберите черновую версию профиля, чтобы менять формулу, правила, типы агентов и переопределения окружений.</span>
            </div>
          ) : null}
          <section className={styles.domainManagementEditorSection}>
            <div className={styles.domainManagementSectionHeader}>
              <h3>Формула и пороги</h3>
              <span>{canEditProfileSettings ? 'Параметры итогового вердикта сохраняются в выбранной версии модели.' : 'Настройки опубликованного профиля защищены от изменения.'}</span>
            </div>
            <div className={styles.domainManagementFormGrid}>
              <label className={styles.domainManagementWideField}>
                <span>Формула</span>
                <input
                  className={styles.input}
                  aria-label="Формула итогового балла"
                  value={formulaExpression}
                  placeholder={formula?.expression ?? 'weighted_score'}
                  disabled={!canEditProfileSettings}
                  onChange={(event) => setFormulaExpression(event.target.value)}
                />
              </label>
              <label>
                <span>Отказ</span>
                <input
                  className={styles.input}
                  aria-label="Порог отказа вердикта"
                  type="number"
                  value={failThreshold}
                  min={0}
                  max={100}
                  step={0.1}
                  disabled={!canEditProfileSettings}
                  onChange={(event) => setFailThreshold(event.target.value)}
                />
              </label>
              <label>
                <span>Предупреждение</span>
                <input
                  className={styles.input}
                  aria-label="Порог предупреждения вердикта"
                  type="number"
                  value={warnThreshold}
                  min={0}
                  max={100}
                  step={0.1}
                  disabled={!canEditProfileSettings}
                  onChange={(event) => setWarnThreshold(event.target.value)}
                />
              </label>
              <label>
                <span>Проходной</span>
                <input
                  className={styles.input}
                  aria-label="Проходной порог вердикта"
                  type="number"
                  value={passThreshold}
                  min={0}
                  max={100}
                  step={0.1}
                  disabled={!canEditProfileSettings}
                  onChange={(event) => setPassThreshold(event.target.value)}
                />
              </label>
              <label>
                <span>Цель</span>
                <input
                  className={styles.input}
                  aria-label="Целевой порог вердикта"
                  type="number"
                  value={targetThreshold}
                  min={0}
                  max={100}
                  step={0.1}
                  disabled={!canEditProfileSettings}
                  onChange={(event) => setTargetThreshold(event.target.value)}
                />
              </label>
              <label>
                <span>Отлично</span>
                <input
                  className={styles.input}
                  aria-label="Порог отличного вердикта"
                  type="number"
                  value={excellentThreshold}
                  min={0}
                  max={100}
                  step={0.1}
                  disabled={!canEditProfileSettings}
                  onChange={(event) => setExcellentThreshold(event.target.value)}
                />
              </label>
            </div>
          </section>

          <section className={styles.domainManagementEditorSection}>
            <div className={styles.domainManagementSectionHeader}>
              <h3>Группы метрик</h3>
              <span>Сохранение доступно только для черновых версий профиля.</span>
            </div>
            <div className={`${styles.domainManagementValidationBox} ${hasWeightError || hasThresholdError ? styles.domainManagementValidationError : ''}`}>
              <strong>{validationMessage}</strong>
              <span>Проверка выполняется до сохранения, сервер повторно валидирует эти правила черновой модели.</span>
            </div>
            {draftRules.length > 0 ? (
              <div className={styles.domainManagementRuleList}>
                {draftRules.map((rule) => (
                  <div
                    key={rule.groupId}
                    className={`${styles.domainManagementRuleRow} ${
                      initialRuleFocus?.ruleKind === 'group' && initialRuleFocus.ruleId === rule.ruleId
                        ? styles.domainManagementRuleRowFocused
                        : ''
                    }`}
                    data-domain-management-rule
                    data-rule-kind="group"
                    data-rule-id={rule.ruleId ?? ''}
                    data-testid={`domain-management-rule-group-${rule.ruleId ?? rule.groupId}`}
                    tabIndex={-1}
                  >
                    <label className={styles.domainManagementRuleToggle}>
                      <input
                        type="checkbox"
                        checked={rule.included}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchRule(rule.groupId, { included: event.target.checked })}
                      />
                      <span className={styles.domainManagementRuleMain}>
                        <strong>{ruleLabel(rule)}</strong>
                        <small>{rule.groupCode ?? rule.groupId}</small>
                      </span>
                    </label>
                    <label className={styles.domainManagementRuleField}>
                      <span>Вес</span>
                      <input
                        className={styles.input}
                        aria-label={`Вес группы ${ruleLabel(rule)}`}
                        type="number"
                        value={rule.weightPercent}
                        min={0}
                        max={100}
                        step={0.1}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchRule(rule.groupId, { weightPercent: Number(event.target.value) || 0 })}
                      />
                    </label>
                    <label className={styles.domainManagementRuleField}>
                      <span>Отказ</span>
                      <input
                        className={styles.input}
                        aria-label={`Порог отказа группы ${ruleLabel(rule)}`}
                        type="number"
                        value={rule.failThreshold}
                        min={0}
                        max={1}
                        step={0.01}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchRule(rule.groupId, { failThreshold: Number(event.target.value) || 0 })}
                      />
                    </label>
                    <label className={styles.domainManagementRuleField}>
                      <span>Предупреждение</span>
                      <input
                        className={styles.input}
                        aria-label={`Порог предупреждения группы ${ruleLabel(rule)}`}
                        type="number"
                        value={rule.warnThreshold}
                        min={0}
                        max={1}
                        step={0.01}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchRule(rule.groupId, { warnThreshold: Number(event.target.value) || 0 })}
                      />
                    </label>
                    <label className={styles.domainManagementRuleField}>
                      <span>Цель</span>
                      <input
                        className={styles.input}
                        aria-label={`Целевое значение группы ${ruleLabel(rule)}`}
                        type="number"
                        value={rule.targetValue}
                        min={0}
                        step={0.01}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchRule(rule.groupId, { targetValue: Number(event.target.value) || 0 })}
                      />
                    </label>
                    <label className={styles.domainManagementRuleField}>
                      <span>Режим</span>
                      <select
                        className={styles.select}
                        aria-label={`Режим гейта ${ruleLabel(rule)}`}
                        value={rule.gateMode ?? 'blocking'}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchRule(rule.groupId, { gateMode: event.target.value })}
                      >
                        <option value="blocking">Блокирующий</option>
                        <option value="conditional">Условный</option>
                        <option value="warning">Предупреждение</option>
                      </select>
                    </label>
                    <label className={styles.domainManagementRuleField}>
                      <span>Действие</span>
                      <select
                        className={styles.select}
                        aria-label={`Действие жесткого условия ${ruleLabel(rule)}`}
                        value={rule.hardGateAction ?? 'block'}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchRule(rule.groupId, { hardGateAction: event.target.value })}
                      >
                        <option value="block">Блокировать</option>
                        <option value="review">На проверку</option>
                        <option value="fail">Отклонить</option>
                        <option value="escalate">Эскалировать</option>
                      </select>
                    </label>
                    <label className={styles.domainManagementRuleField}>
                      <span>Критичность</span>
                      <select
                        className={styles.select}
                        aria-label={`Критичность ${ruleLabel(rule)}`}
                        value={rule.severity ?? 'medium'}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchRule(rule.groupId, { severity: event.target.value })}
                      >
                        <option value="critical">Критическая</option>
                        <option value="high">Высокая</option>
                        <option value="medium">Средняя</option>
                        <option value="low">Низкая</option>
                      </select>
                    </label>
                    <label className={styles.domainManagementInlineCheck}>
                      <input
                        type="checkbox"
                        checked={rule.hardGate}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchRule(rule.groupId, { hardGate: event.target.checked })}
                      />
                      <span>Жесткое условие</span>
                    </label>
                  </div>
                ))}
              </div>
            ) : (
              <div className={styles.emptyState}>Для выбранного профиля нет доступных правил групп.</div>
            )}
          </section>

          <section className={styles.domainManagementEditorSection}>
            <div className={styles.domainManagementSectionHeader}>
              <h3>Метрики</h3>
              <span>Правила уровня метрик сохраняются в черновой версии модели.</span>
            </div>
            {draftMetricRules.length > 0 ? (
              <div className={styles.domainManagementRuleList}>
                {draftMetricRules.map((rule) => (
                  <div
                    key={rule.metricId}
                    className={`${styles.domainManagementRuleRow} ${
                      initialRuleFocus?.ruleKind === 'metric' && initialRuleFocus.ruleId === rule.ruleId
                        ? styles.domainManagementRuleRowFocused
                        : ''
                    }`}
                    data-domain-management-rule
                    data-rule-kind="metric"
                    data-rule-id={rule.ruleId ?? ''}
                    data-testid={`domain-management-rule-metric-${rule.ruleId ?? rule.metricId}`}
                    tabIndex={-1}
                  >
                    <label className={styles.domainManagementRuleToggle}>
                      <input
                        type="checkbox"
                        checked={rule.included}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchMetricRule(rule.metricId, { included: event.target.checked })}
                      />
                      <span className={styles.domainManagementRuleMain}>
                        <strong>{metricLabel(rule)}</strong>
                        <small>{rule.groupName ?? rule.groupCode ?? rule.groupId}</small>
                      </span>
                    </label>
                    <label className={styles.domainManagementRuleField}>
                      <span>Вес</span>
                      <input
                        className={styles.input}
                        aria-label={`Вес метрики ${metricLabel(rule)}`}
                        type="number"
                        value={rule.weightPercent}
                        min={0}
                        max={100}
                        step={0.1}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchMetricRule(rule.metricId, { weightPercent: Number(event.target.value) || 0 })}
                      />
                    </label>
                    <label className={styles.domainManagementRuleField}>
                      <span>Отказ</span>
                      <input
                        className={styles.input}
                        aria-label={`Порог отказа метрики ${metricLabel(rule)}`}
                        type="number"
                        value={rule.failThreshold}
                        min={0}
                        max={1}
                        step={0.01}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchMetricRule(rule.metricId, { failThreshold: Number(event.target.value) || 0 })}
                      />
                    </label>
                    <label className={styles.domainManagementRuleField}>
                      <span>Предупреждение</span>
                      <input
                        className={styles.input}
                        aria-label={`Порог предупреждения метрики ${metricLabel(rule)}`}
                        type="number"
                        value={rule.warnThreshold}
                        min={0}
                        max={1}
                        step={0.01}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchMetricRule(rule.metricId, { warnThreshold: Number(event.target.value) || 0 })}
                      />
                    </label>
                    <label className={styles.domainManagementRuleField}>
                      <span>Режим</span>
                      <select
                        className={styles.select}
                        aria-label={`Режим гейта метрики ${metricLabel(rule)}`}
                        value={rule.gateMode ?? 'blocking'}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchMetricRule(rule.metricId, { gateMode: event.target.value })}
                      >
                        <option value="blocking">Блокирующий</option>
                        <option value="conditional">Условный</option>
                        <option value="warning">Предупреждение</option>
                      </select>
                    </label>
                    <label className={styles.domainManagementRuleField}>
                      <span>Действие</span>
                      <select
                        className={styles.select}
                        aria-label={`Действие жесткого условия метрики ${metricLabel(rule)}`}
                        value={rule.hardGateAction ?? 'block'}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchMetricRule(rule.metricId, { hardGateAction: event.target.value })}
                      >
                        <option value="block">Блокировать</option>
                        <option value="review">На проверку</option>
                        <option value="fail">Отклонить</option>
                        <option value="escalate">Эскалировать</option>
                      </select>
                    </label>
                    <label className={styles.domainManagementInlineCheck}>
                      <input
                        type="checkbox"
                        checked={rule.hardGate}
                        disabled={!canEditProfileSettings}
                        onChange={(event) => patchMetricRule(rule.metricId, { hardGate: event.target.checked })}
                      />
                      <span>Жесткое условие</span>
                    </label>
                  </div>
                ))}
              </div>
            ) : (
              <div className={styles.emptyState}>Для выбранного профиля нет доступных правил метрик.</div>
            )}
          </section>

          <section className={styles.domainManagementEditorSection}>
            <div className={styles.domainManagementSectionHeader}>
              <h3>Типы агентов</h3>
              <span>Поддерживаемые агенты хранятся в доменном профиле.</span>
            </div>
            <div className={styles.domainManagementRuleList}>
              {(matrix?.inspector?.supportedAgentTypes ?? []).map((agent) => (
                <label key={agent.name} className={styles.domainManagementRuleToggle}>
                  <input
                    type="checkbox"
                    checked={agentTypes.includes(agent.name)}
                    disabled={!canEditProfileSettings}
                    onChange={(event) => toggleAgentType(agent.name, event.target.checked)}
                  />
                  <span className={styles.domainManagementRuleMain}>
                    <strong>{agent.name}</strong>
                    <small>{agent.level ?? agent.category ?? '—'}</small>
                  </span>
                </label>
              ))}
            </div>
          </section>

          <section className={styles.domainManagementEditorSection}>
            <div className={styles.domainManagementSectionHeader}>
              <h3>Переопределение окружения</h3>
              <span>Необязательное переопределение одного правила для окружения.</span>
            </div>
            <div className={styles.domainManagementFormGrid}>
              <label>
                <span>Правило</span>
                <select className={styles.select} value={overrideRuleId} disabled={!canEditProfileSettings} onChange={(event) => setOverrideRuleId(event.target.value)}>
                  <option value="">Не менять</option>
                  {overrideOptions.map((option) => (
                    <option key={option.value} value={option.value}>{option.label}</option>
                  ))}
                </select>
              </label>
              <label>
                <span>Окружение</span>
                <input className={styles.input} value={overrideEnvironment} disabled={!canEditProfileSettings} onChange={(event) => setOverrideEnvironment(event.target.value)} />
              </label>
              <label>
                <span>Вес</span>
                <input className={styles.input} type="number" value={overrideWeight} disabled={!canEditProfileSettings} onChange={(event) => setOverrideWeight(event.target.value)} />
              </label>
              <label>
                <span>Предупреждение</span>
                <input className={styles.input} type="number" step={0.01} value={overrideWarn} disabled={!canEditProfileSettings} onChange={(event) => setOverrideWarn(event.target.value)} />
              </label>
              <label>
                <span>Отказ</span>
                <input className={styles.input} type="number" step={0.01} value={overrideFail} disabled={!canEditProfileSettings} onChange={(event) => setOverrideFail(event.target.value)} />
              </label>
              <label>
                <span>Режим</span>
                <select className={styles.select} value={overrideGateMode} disabled={!canEditProfileSettings} onChange={(event) => setOverrideGateMode(event.target.value)}>
                  <option value="blocking">Блокирующий</option>
                  <option value="conditional">Условный</option>
                  <option value="warning">Предупреждение</option>
                </select>
              </label>
              <label>
                <span>Действие</span>
                <select className={styles.select} value={overrideAction} disabled={!canEditProfileSettings} onChange={(event) => setOverrideAction(event.target.value)}>
                  <option value="block">Блокировать</option>
                  <option value="review">На проверку</option>
                  <option value="fail">Отклонить</option>
                  <option value="escalate">Эскалировать</option>
                </select>
              </label>
              <label>
                <span>Критичность</span>
                <select className={styles.select} value={overrideSeverity} disabled={!canEditProfileSettings} onChange={(event) => setOverrideSeverity(event.target.value)}>
                  <option value="critical">Критическая</option>
                  <option value="high">Высокая</option>
                  <option value="medium">Средняя</option>
                  <option value="low">Низкая</option>
                </select>
              </label>
            </div>
            <label className={styles.domainManagementInlineCheck}>
              <input type="checkbox" checked={overrideHardGate} disabled={!canEditProfileSettings} onChange={(event) => setOverrideHardGate(event.target.checked)} />
              <span>Переопределить жесткое условие</span>
            </label>
          </section>
          </>
        ) : null}

        <div className={styles.domainManagementDrawerFooter}>
          <button type="button" className={styles.secondaryButton} onClick={onClose} disabled={isSaving}>
            Отмена
          </button>
          <button type="submit" className={styles.primaryButton} data-testid="domain-management-save" disabled={isSubmitDisabled}>
            <Save size={16} />
            {isSaving ? 'Сохранение...' : 'Сохранить'}
          </button>
        </div>
      </form>
    </div>
  );
};

export const DomainManagementPage: React.FC = () => {
  const [selectedDomain, setSelectedDomain] = useState(() => canonicalDomainCode(initialParam('domain')));
  const [selectedProfileId, setSelectedProfileId] = useState(() => initialParam('profile'));
  const [environment, setEnvironment] = useState(() => initialParam('environment'));
  const [query, setQuery] = useState(() => initialParam('query'));
  const [status, setStatus] = useState(() => initialParam('status'));
  const [conflictsOnly, setConflictsOnly] = useState(() => initialParam('conflictsOnly') === 'true');
  const [showAllAgents, setShowAllAgents] = useState(false);
  const [editorMode, setEditorMode] = useState<'create' | 'edit' | null>(null);
  const [editorRuleFocus, setEditorRuleFocus] = useState<RuleFocusTarget | null>(null);

  const matrixQuery = useDomainManagementMatrix({
    domainCode: selectedDomain || undefined,
    profileId: isUuid(selectedProfileId) ? selectedProfileId : undefined,
    environment: environment || undefined,
    query: query || undefined,
    status: status || undefined,
    conflictsOnly,
  });
  const matrix = matrixQuery.data;
  const selectedProfile = matrix?.inspector?.profile ?? null;
  const configurationQuery = useEvaluationModelConfiguration(selectedProfile?.selectedVersionId ?? undefined);
  const groupRules = configurationQuery.data?.groupRules ?? [];
  const metricRules = configurationQuery.data?.rules ?? [];

  const createDomainMutation = useCreateDomainManagementDomain();
  const updateDomainMutation = useUpdateDomainManagementDomain();
  const updateGroupRulesMutation = useUpdateDomainManagementGroupRules();
  const updateMetricRulesMutation = useUpdateDomainManagementMetricRules();
  const updateAgentTypesMutation = useUpdateDomainManagementAgentTypes();
  const updateFormulaSettingsMutation = useUpdateDomainManagementFormulaSettings();
  const upsertEnvironmentOverrideMutation = useUpsertDomainManagementEnvironmentOverride();

  useEffect(() => {
    if (!matrix || selectedDomain) {
      return;
    }
    if (matrix.selectedDomainCode) {
      setSelectedDomain(canonicalDomainCode(matrix.selectedDomainCode));
    }
  }, [matrix, selectedDomain]);

  useEffect(() => {
    if (!matrix || selectedProfileId) {
      return;
    }
    if (isUuid(matrix.selectedProfileId)) {
      setSelectedProfileId(matrix.selectedProfileId);
    }
  }, [matrix, selectedProfileId]);

  useEffect(() => {
    if (selectedProfileId && !isUuid(selectedProfileId)) {
      setSelectedProfileId('');
    }
  }, [selectedProfileId]);

  useEffect(() => {
    if (!matrix) {
      return;
    }
    if (environment.toLowerCase() === 'unknown') {
      setEnvironment('');
      return;
    }
    if (environment || !isConcreteEnvironment(matrix.selectedEnvironment)) {
      return;
    }
    setEnvironment(matrix.selectedEnvironment);
  }, [environment, matrix]);

  useEffect(() => {
    if (typeof window === 'undefined') {
      return;
    }
    const params = new URLSearchParams();
    if (selectedDomain) params.set('domain', selectedDomain);
    if (selectedProfileId) params.set('profile', selectedProfileId);
    if (environment) params.set('environment', environment);
    if (query) params.set('query', query);
    if (status) params.set('status', status);
    if (conflictsOnly) params.set('conflictsOnly', 'true');
    const next = params.toString() ? `${window.location.pathname}?${params}` : window.location.pathname;
    window.history.replaceState(null, '', next);
  }, [conflictsOnly, environment, query, selectedDomain, selectedProfileId, status]);

  const selectedRow = useMemo<DomainManagementDomainRowDto | null>(() => {
    if (!matrix) {
      return null;
    }
    const activeDomain = canonicalDomainCode(selectedDomain || matrix.selectedDomainCode);
    return matrix.domains.find((domain) => canonicalDomainCode(domain.domainCode) === activeDomain) ?? matrix.domains[0] ?? null;
  }, [matrix, selectedDomain]);
  const formulaWeightRows = useMemo<Array<DomainManagementCellDto & { groupName: string }>>(() => {
    if (!matrix || !selectedRow) {
      return [];
    }
    const groupNames = new Map(matrix.metricGroups.map((group) => [group.groupCode, group.groupName]));
    return selectedRow.cells
      .map((cell) => ({
        ...cell,
        groupName: groupNames.get(cell.groupCode) ?? cell.groupCode,
      }))
      .filter((cell) => cell.status !== 'not_assigned' || Number(cell.weightPercent ?? 0) > 0 || cell.includedMetricCount > 0);
  }, [matrix, selectedRow]);

  const saveCreateDomain = async (payload: DomainManagementDomainFormPayload) => {
    const response = await createDomainMutation.mutateAsync(payload);
    setSelectedDomain(canonicalDomainCode(response.selectedDomainCode ?? payload.code));
    setSelectedProfileId(response.selectedProfileId ?? '');
    setEditorMode(null);
    toast.success('Домен создан');
  };

  const saveUpdateDomain = async (payload: DomainManagementDomainFormPayload) => {
    const domainCode = canonicalDomainCode(matrix?.inspector?.domain?.code);
    if (!domainCode) {
      return;
    }
    await updateDomainMutation.mutateAsync({ domainCode, payload });
  };

  const saveGroupRules = async (rules: MetricGroupRuleDraft[]) => {
    const profileId = matrix?.inspector?.profile?.id;
    if (!profileId || !matrix?.inspector?.editable) {
      if (rules.length > 0) {
        toast('Группы можно менять только у чернового профиля');
      }
      return;
    }
    const groupRulesPayload = rules.map(({ ruleId, groupCode, groupName, groupDescription, ...rule }) => rule);
    await updateGroupRulesMutation.mutateAsync({
      profileId,
      payload: { environment: environment || undefined, groupRules: groupRulesPayload },
    });
  };

  const saveMetricRules = async (rules: MetricRuleDraft[]) => {
    const profileId = matrix?.inspector?.profile?.id;
    if (!profileId || !matrix?.inspector?.editable || rules.length === 0) {
      return;
    }
    const metricRulesPayload = rules.map(({ ruleId, metricCode, metricName, groupCode, groupName, ...rule }) => rule);
    await updateMetricRulesMutation.mutateAsync({
      profileId,
      payload: { environment: environment || undefined, rules: metricRulesPayload },
    });
  };

  const saveAgentTypes = async (agentTypes: string[]) => {
    const profileId = matrix?.inspector?.profile?.id;
    if (!profileId || !matrix?.inspector?.editable) {
      return;
    }
    await updateAgentTypesMutation.mutateAsync({
      profileId,
      payload: { agentTypes },
    });
  };

  const saveFormulaSettings = async (payload: DomainManagementFormulaSettingsRequest) => {
    const modelVersionId = matrix?.inspector?.profile?.selectedVersionId;
    if (!modelVersionId || !matrix?.inspector?.editable) {
      return;
    }
    await updateFormulaSettingsMutation.mutateAsync({
      modelVersionId,
      payload,
    });
  };

  const saveEnvironmentOverride = async (payload: {
    ruleId: string;
    ruleKind: 'group' | 'metric';
    environment: string;
    weightPercent?: number | null;
    warnThreshold?: number | null;
    failThreshold?: number | null;
    hardGate?: boolean | null;
    gateMode?: string | null;
    hardGateAction?: string | null;
    severity?: string | null;
  }) => {
    const modelVersionId = matrix?.inspector?.profile?.selectedVersionId;
    if (!modelVersionId || !matrix?.inspector?.editable) {
      return;
    }
    await upsertEnvironmentOverrideMutation.mutateAsync({
      modelVersionId,
      payload,
    });
  };

  const openEditor = (mode: 'create' | 'edit') => {
    setEditorRuleFocus(null);
    setEditorMode(mode);
  };

  const openEditorForConflict = (conflict: DomainManagementConflictDto) => {
    const target = conflictRuleTarget(conflict);
    if (!target) {
      return;
    }
    setEditorRuleFocus(target);
    setEditorMode('edit');
  };

  const isSaving = createDomainMutation.isPending
    || updateDomainMutation.isPending
    || updateGroupRulesMutation.isPending
    || updateMetricRulesMutation.isPending
    || updateAgentTypesMutation.isPending
    || updateFormulaSettingsMutation.isPending
    || upsertEnvironmentOverrideMutation.isPending;
  const availableEnvironments = (matrix?.environments ?? []).filter(isConcreteEnvironment);
  const affectedAgents = matrix?.inspector?.affectedAgents ?? [];
  const visibleAgents = showAllAgents ? affectedAgents : affectedAgents.slice(0, 6);
  const activeDomainCode = canonicalDomainCode(selectedDomain || matrix?.selectedDomainCode);
  const thresholds = matrix?.inspector?.thresholds;
  const targetThreshold = thresholds?.target ?? null;
  const excellentThreshold = thresholds?.excellent ?? null;
  const thresholdScaleStyle = {
    '--fail-threshold': `${clampPercent(thresholds?.fail)}%`,
    '--warn-threshold': `${clampPercent(thresholds?.warn)}%`,
    '--pass-threshold': `${clampPercent(thresholds?.pass)}%`,
    '--target-threshold': `${clampPercent(targetThreshold)}%`,
    '--excellent-threshold': `${clampPercent(excellentThreshold)}%`,
  } as React.CSSProperties;
  const matrixColumnStyle = {
    '--domain-management-columns': String(matrix?.metricGroups.length ?? 1),
  } as React.CSSProperties & Record<'--domain-management-columns', string>;
  const formulaState = formulaStatus(selectedProfile, matrix?.inspector?.formula);

  return (
    <AgentOpsGovernanceTemplate
      title="Управление по доменам"
      subtitle="Определите, какие группы метрик используются в каждом домене, и настройте модель расчета итогового балла."
      toolbar={
        <>
          <button type="button" className={styles.secondaryButton} onClick={() => { void matrixQuery.refetch(); }}>
            <RefreshCw size={16} />
            Обновить
          </button>
          <button
            type="button"
            className={styles.primaryButton}
            data-testid="domain-management-create"
            onClick={() => openEditor('create')}
          >
            <Plus size={16} />
            Создать домен
          </button>
        </>
      }
    >
      <div className={styles.domainManagementLayout}>
        <main className={styles.domainManagementMain}>
          <div className={styles.tabs}>
            <button type="button" className={`${styles.tabButton} ${styles.tabButtonActive}`}>
              <span className={styles.tabButtonLabel}>Матрица доменов</span>
            </button>
            <button type="button" className={styles.tabButton} onClick={() => { window.location.href = '/agentops/metric-library'; }}>
              <span className={styles.tabButtonLabel}>Библиотека метрик</span>
            </button>
          </div>

          <section className={styles.domainManagementToolbar}>
            <label className={styles.domainManagementSearch}>
              <Search size={16} />
              <input value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Поиск доменов..." />
            </label>
            <select className={styles.select} value={status} onChange={(event) => setStatus(event.target.value)}>
              <option value="">Все статусы</option>
              <option value="assigned">Назначено</option>
              <option value="partial">Частично</option>
              <option value="not_assigned">Не назначено</option>
              <option value="conflict">Конфликт</option>
            </select>
            {availableEnvironments.length > 0 ? (
              <select
                className={styles.select}
                data-testid="domain-management-environment"
                value={environment}
                onChange={(event) => setEnvironment(event.target.value)}
              >
                <option value="">Все окружения</option>
                {availableEnvironments.map((item) => (
                  <option key={item} value={item}>{item}</option>
                ))}
              </select>
            ) : null}
            <label className={styles.domainManagementCheck}>
              <input type="checkbox" checked={conflictsOnly} onChange={(event) => setConflictsOnly(event.target.checked)} />
              <span>Только конфликты</span>
            </label>
            <div className={styles.domainManagementLegend}>
              {Object.entries(STATUS_LABELS).map(([key, label]) => (
                <span key={key} className={statusClass(key)}>
                  {statusIcon(key)}
                  {label}
                </span>
              ))}
            </div>
          </section>

          {matrixQuery.isLoading ? (
            <div className={styles.loadingState}>Загружаем матрицу доменов...</div>
          ) : matrixQuery.error ? (
            <div className={styles.errorState}>
              <span>Не удалось загрузить матрицу доменов.</span>
              <button type="button" className={styles.secondaryButton} onClick={() => { void matrixQuery.refetch(); }}>
                <RefreshCw size={16} />
                Повторить
              </button>
            </div>
          ) : matrix && matrix.domains.length > 0 ? (
            <section className={styles.domainManagementTableWrap} style={matrixColumnStyle}>
              <table className={styles.domainManagementTable}>
                <thead>
                  <tr>
                    <th>Домены</th>
                    {matrix.metricGroups.map((group) => (
                      <th key={group.groupId} title={group.groupCode}>
                        {group.groupName}
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {matrix.domains.map((domain) => {
                    const domainCode = canonicalDomainCode(domain.domainCode);
                    return (
                    <tr
                      key={domainCode}
                      data-testid={`domain-management-row-${domainCode}`}
                      className={domainCode === activeDomainCode ? styles.domainManagementSelectedRow : ''}
                      onClick={() => {
                        setSelectedDomain(domainCode);
                        setSelectedProfileId(domain.profileId ?? '');
                        setShowAllAgents(false);
                        setEditorRuleFocus(null);
                      }}
                    >
                      <td>
                        <strong>{displayDomainName(domainCode, domain.domainName)}</strong>
                        <span>{domain.agentCount} агентов</span>
                      </td>
                      {domain.cells.map((cell) => (
                        <td key={`${domainCode}-${cell.groupCode}`}>
                          <span
                            className={statusClass(cell.status)}
                            title={cellTitle(cell)}
                            aria-label={`${cell.statusLabel ?? STATUS_LABELS[cell.status] ?? cell.status}: ${cell.statusReason ?? cell.tooltip ?? ''}`}
                          >
                            {statusIcon(cell.status)}
                            <span className={styles.domainManagementCellLabel}>
                              {cell.statusLabel ?? STATUS_LABELS[cell.status] ?? cell.status}
                            </span>
                            <b>{formatPercent(cell.weightPercent)}</b>
                          </span>
                        </td>
                      ))}
                    </tr>
                  );
                  })}
                </tbody>
              </table>
            </section>
          ) : (
            <div className={styles.emptyState}>Домены не найдены.</div>
          )}
        </main>

        <aside className={styles.domainManagementInspector}>
          <div className={styles.domainManagementInspectorHeader}>
            <div>
              <h2>{displayDomainName(matrix?.inspector?.domain?.code ?? selectedRow?.domainCode, matrix?.inspector?.domain?.name ?? selectedRow?.domainName ?? 'Домен')}</h2>
              <p>{matrix?.inspector?.domain?.description ?? selectedRow?.description ?? 'Нет описания'}</p>
              {selectedProfile ? (
                <span className={styles.domainManagementProfileStatus}>
                  {selectedProfile.name}
                  {selectedProfile.status ? ` · ${PROFILE_STATUS_LABELS[selectedProfile.status] ?? selectedProfile.status}` : ''}
                </span>
              ) : null}
            </div>
            <button
              type="button"
              className={styles.iconButton}
              data-testid="domain-management-edit"
              onClick={() => openEditor('edit')}
              disabled={!matrix?.inspector?.domain}
              title="Редактировать домен"
            >
              <Settings2 size={17} />
            </button>
          </div>

          {!selectedProfile ? (
            <div className={styles.emptyState}>Для домена еще не выбран профиль оценки. Создайте или привяжите профиль, чтобы настроить формулу, пороги и правила.</div>
          ) : null}

          <div className={styles.domainManagementScoreBox}>
            <span>Текущий балл</span>
            <strong>{formatNumber(matrix?.inspector?.latestScore?.score)}</strong>
            <b>{matrix?.inspector?.latestScore?.verdict ?? 'Нет оценочной карточки'}</b>
          </div>

          <section className={styles.domainManagementInspectorSection}>
            <h3>Модель итогового балла</h3>
            <div className={styles.domainManagementFormula}>
              <div className={styles.domainManagementFormulaHeader}>
                <span className={`${styles.domainManagementFormulaStatus} ${styles[`domainManagementFormulaStatus_${formulaState.tone}`]}`}>
                  {formulaState.label}
                </span>
                <small>{formulaState.description}</small>
              </div>
              <p>{matrix?.inspector?.formula?.expression ?? 'Формула не настроена'}</p>
              <small>Сумма весов: {formatPercent(matrix?.inspector?.formula?.totalWeightPercent)}</small>
              {formulaWeightRows.length > 0 ? (
                <div className={styles.domainManagementFormulaBreakdown}>
                  {formulaWeightRows.map((cell) => (
                    <div key={`${cell.groupId}-${cell.groupCode}`}>
                      <span>
                        <strong>{cell.groupName}</strong>
                        <small>
                          {cell.statusLabel ?? STATUS_LABELS[cell.status] ?? cell.status}
                          {' · '}
                          {cell.includedMetricCount}/{cell.totalMetricCount} метрик
                        </small>
                      </span>
                      <b>{formatPercent(cell.weightPercent)}</b>
                      <i aria-hidden="true">
                        <em style={{ width: `${clampPercent(cell.weightPercent)}%` }} />
                      </i>
                    </div>
                  ))}
                </div>
              ) : (
                <small>Нет включенных групп метрик для расчета.</small>
              )}
            </div>
          </section>

          <section className={styles.domainManagementInspectorSection}>
            <h3>Пороговые значения</h3>
            <div className={styles.domainManagementThresholds}>
              <div>
                <span>Критический</span>
                <strong>{formatNumber(matrix?.inspector?.thresholds?.fail, 0)}</strong>
              </div>
              <div>
                <span>Предупреждение</span>
                <strong>{formatNumber(matrix?.inspector?.thresholds?.warn, 0)}</strong>
              </div>
              <div>
                <span>Проходной</span>
                <strong>{formatNumber(matrix?.inspector?.thresholds?.pass, 0)}</strong>
              </div>
              {targetThreshold !== null && targetThreshold !== undefined ? (
                <div>
                  <span>Целевой</span>
                  <strong>{formatNumber(targetThreshold, 0)}</strong>
                </div>
              ) : null}
              {excellentThreshold !== null && excellentThreshold !== undefined ? (
                <div>
                  <span>Отличный</span>
                  <strong>{formatNumber(excellentThreshold, 0)}</strong>
                </div>
              ) : null}
            </div>
            <div className={styles.domainManagementThresholdScale} style={thresholdScaleStyle}>
              <div className={styles.domainManagementThresholdBar} />
              <span className={styles.domainManagementThresholdMarker} data-kind="fail" />
              <span className={styles.domainManagementThresholdMarker} data-kind="warn" />
              <span className={styles.domainManagementThresholdMarker} data-kind="pass" />
              {targetThreshold !== null && targetThreshold !== undefined ? (
                <span className={styles.domainManagementThresholdMarker} data-kind="target" />
              ) : null}
              {excellentThreshold !== null && excellentThreshold !== undefined ? (
                <span className={styles.domainManagementThresholdMarker} data-kind="excellent" />
              ) : null}
              <div className={styles.domainManagementThresholdLabels}>
                <span>0</span>
                <span>{formatNumber(thresholds?.fail, 0)}</span>
                <span>{formatNumber(thresholds?.warn, 0)}</span>
                <span>{formatNumber(thresholds?.pass, 0)}</span>
                {targetThreshold !== null && targetThreshold !== undefined ? (
                  <span>{formatNumber(targetThreshold, 0)}</span>
                ) : null}
                {excellentThreshold !== null && excellentThreshold !== undefined ? (
                  <span>{formatNumber(excellentThreshold, 0)}</span>
                ) : null}
                <span>100</span>
              </div>
            </div>
          </section>

          <section className={styles.domainManagementInspectorSection}>
            <h3>Жесткие условия</h3>
            {matrix?.inspector?.hardGates.length ? (
              <div className={styles.domainManagementGateList}>
                {matrix.inspector.hardGates.slice(0, 6).map((gate) => (
                  <div key={`${gate.scope}-${gate.ruleId ?? gate.code}`}>
                    <ShieldCheck size={15} />
                    <span>{gate.name ?? gate.code} · {GATE_SCOPE_LABELS[gate.scope] ?? gate.scope}</span>
                    <b>{gate.actualValue !== undefined && gate.actualValue !== null
                      ? `${formatNumber(gate.actualValue)} / ${gate.thresholdLabel ?? gate.hardGateAction}`
                      : gate.thresholdLabel ?? gate.hardGateAction}</b>
                  </div>
                ))}
              </div>
            ) : (
              <p className={styles.domainManagementMuted}>Жесткие условия не настроены.</p>
            )}
          </section>

          <section className={styles.domainManagementInspectorSection}>
            <h3>Конфликты</h3>
            {matrix?.inspector?.conflicts.length ? (
              <div className={styles.domainManagementConflictList}>
                {matrix.inspector.conflicts.map((conflict) => {
                  const target = conflictRuleTarget(conflict);
                  return (
                    <div key={`${conflict.code}-${conflict.ruleId ?? conflict.message}`}>
                      <AlertTriangle size={15} />
                      <span>
                        <strong>{conflict.title ?? conflict.code}</strong>
                        {conflict.message}
                        {conflict.suggestedFix ? <small>{conflict.suggestedFix}</small> : null}
                      </span>
                      {target ? (
                        <button
                          type="button"
                          className={styles.domainManagementConflictAction}
                          onClick={() => openEditorForConflict(conflict)}
                          aria-label={`Открыть правило ${conflict.title ?? conflict.code}`}
                        >
                          Открыть правило
                        </button>
                      ) : null}
                    </div>
                  );
                })}
              </div>
            ) : (
              <p className={styles.domainManagementMuted}>Конфликтов нет.</p>
            )}
          </section>

          <section className={styles.domainManagementInspectorSection}>
            <h3>Затронутые агенты ({matrix?.inspector?.affectedAgents.length ?? 0})</h3>
            {affectedAgents.length > 0 ? (
              <div className={styles.domainManagementAgentList}>
                {visibleAgents.map((agent) => (
                  <div key={agent.name}>
                    <span>
                      <strong>{agent.name}</strong>
                      <small>{agent.level ?? agent.category ?? '—'} · {agent.lastScore ? formatNumber(agent.lastScore) : 'нет оценки'}</small>
                    </span>
                    <b>{AGENT_STATUS_LABELS[agent.status] ?? agent.status}</b>
                  </div>
                ))}
              </div>
            ) : (
              <p className={styles.domainManagementMuted}>Нет оцененных агентов для выбранной версии профиля.</p>
            )}
            {affectedAgents.length > 6 ? (
              <button
                type="button"
                className={styles.domainManagementTextButton}
                onClick={() => setShowAllAgents((current) => !current)}
              >
                {showAllAgents ? 'Свернуть' : `Показать все (${affectedAgents.length})`}
              </button>
            ) : null}
          </section>
        </aside>
      </div>

      {editorMode ? (
        <DomainEditor
          mode={editorMode}
          matrix={matrix}
          groupRules={toGroupDraft(groupRules)}
          metricRules={toMetricDraft(metricRules)}
          initialRuleFocus={editorRuleFocus}
          onClose={() => {
            setEditorMode(null);
            setEditorRuleFocus(null);
          }}
          onCreateDomain={saveCreateDomain}
          onUpdateDomain={saveUpdateDomain}
          onUpdateGroupRules={saveGroupRules}
          onUpdateMetricRules={saveMetricRules}
          onUpdateAgentTypes={saveAgentTypes}
          onUpdateFormulaSettings={saveFormulaSettings}
          onUpsertEnvironmentOverride={saveEnvironmentOverride}
          isSaving={isSaving}
        />
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};
