import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { EvaluationModelsWorkspace } from '../components/organisms/EvaluationModelsWorkspace';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  useEvaluationModels,
  useEvaluationModelConfiguration,
  useEvaluationModelVersions,
  useMetricCatalog,
  useRawSignalRegistry,
  useRunWhatIfSimulation,
} from '../hooks/useAgentOpsGovernanceQueries';
import {
  EvaluationModelGroupRuleResponse,
  EvaluationModelRuleResponse,
  EvaluationModelValidationResponse,
  EvaluationModelVersionParametersDraft,
  MetricDefinitionResponse,
  MetricGroupRuleRequest,
  MetricRuleRequest,
  ScoringSimulationResponse,
  WhatIfSimulationResponse,
} from '../types';
import { buildDefaultRules } from '../utils';

const toEditableRules = (serverRules: EvaluationModelRuleResponse[]): MetricRuleRequest[] =>
  serverRules.map((rule) => ({
    metricId: rule.metricId,
    groupId: rule.groupId,
    weightPercent: rule.weightPercent,
    minValue: rule.minValue,
    targetValue: rule.targetValue,
    warnThreshold: rule.warnThreshold,
    failThreshold: rule.failThreshold,
    aggregation: rule.aggregation,
    scenarioTypes: rule.scenarioTypes ?? [],
    impactMode: rule.impactMode ?? 'FULL',
    impactWeightFactor: rule.impactWeightFactor ?? 1,
    normalizationEnabled: rule.normalizationEnabled ?? true,
    normalizationOverride: rule.normalizationOverride ?? null,
    hardGate: rule.hardGate,
    gateMode: rule.gateMode ?? 'blocking',
    included: rule.included,
    sortOrder: rule.sortOrder,
  }));

const toEditableGroupRules = (serverRules: EvaluationModelGroupRuleResponse[]): MetricGroupRuleRequest[] =>
  serverRules.map((rule) => ({
    groupId: rule.groupId,
    weightPercent: rule.weightPercent,
    minValue: rule.minValue ?? 0,
    targetValue: rule.targetValue ?? 1,
    warnThreshold: rule.warnThreshold ?? 0.8,
    failThreshold: rule.failThreshold ?? 0.6,
    aggregation: rule.aggregation ?? 'average',
    scenarioTypes: rule.scenarioTypes ?? [],
    impactMode: rule.impactMode ?? 'FULL',
    impactWeightFactor: rule.impactWeightFactor ?? 1,
    normalizationEnabled: rule.normalizationEnabled ?? true,
    normalizationOverride: rule.normalizationOverride ?? null,
    hardGate: rule.hardGate,
    gateMode: rule.gateMode ?? 'blocking',
    included: rule.included,
    sortOrder: rule.sortOrder,
  }));

const renumberRules = (rules: MetricRuleRequest[]): MetricRuleRequest[] =>
  rules.map((rule, index) => ({ ...rule, sortOrder: (index + 1) * 10 }));

const renumberGroupRules = (rules: MetricGroupRuleRequest[]): MetricGroupRuleRequest[] =>
  rules.map((rule, index) => ({ ...rule, sortOrder: (index + 1) * 10 }));

const normalizeMetricWeightsWithinGroups = (rules: MetricRuleRequest[]): MetricRuleRequest[] => {
  const groupCounts = rules.reduce<Record<string, number>>((counts, rule) => {
    counts[rule.groupId] = (counts[rule.groupId] ?? 0) + (rule.included ? 1 : 0);
    return counts;
  }, {});
  return rules.map((rule) => ({
    ...rule,
    weightPercent: rule.included && groupCounts[rule.groupId]
      ? Number((100 / groupCounts[rule.groupId]).toFixed(3))
      : rule.weightPercent,
  }));
};

const buildDefaultGroupRules = (metrics: MetricDefinitionResponse[]): MetricGroupRuleRequest[] => {
  const groups = new Map<string, MetricDefinitionResponse>();
  metrics.filter((metric) => metric.active).forEach((metric) => {
    if (!groups.has(metric.groupId)) {
      groups.set(metric.groupId, metric);
    }
  });
  const groupWeight = groups.size ? Number((100 / groups.size).toFixed(3)) : 0;
  return Array.from(groups.values()).map((metric, index) => ({
    groupId: metric.groupId,
    weightPercent: groupWeight,
    minValue: 0,
    targetValue: 1,
    warnThreshold: 0.8,
    failThreshold: 0.6,
    aggregation: metric.defaultAggregation ?? 'average',
    scenarioTypes: metric.profiles?.slice(0, 2) ?? [],
    impactMode: 'FULL',
    impactWeightFactor: 1,
    normalizationEnabled: true,
    normalizationOverride: null,
    hardGate: metric.groupCode === 'safety' || metric.groupCode === 'compliance',
    gateMode: 'blocking',
    included: true,
    sortOrder: (index + 1) * 10,
  }));
};

const buildGroupRuleFromMetric = (
  metric: MetricDefinitionResponse,
  currentGroupRules: MetricGroupRuleRequest[]
): MetricGroupRuleRequest => {
  const includedWeight = currentGroupRules
    .filter((rule) => rule.included)
    .reduce((sum, rule) => sum + Number(rule.weightPercent || 0), 0);
  const remainingWeight = Math.max(0, Number((100 - includedWeight).toFixed(3)));
  return {
    groupId: metric.groupId,
    weightPercent: remainingWeight,
    minValue: 0,
    targetValue: 1,
    warnThreshold: 0.8,
    failThreshold: 0.6,
    aggregation: metric.defaultAggregation ?? 'average',
    scenarioTypes: metric.profiles?.slice(0, 2) ?? [],
    impactMode: 'FULL',
    impactWeightFactor: 1,
    normalizationEnabled: true,
    normalizationOverride: null,
    hardGate: metric.groupCode === 'safety' || metric.groupCode === 'compliance',
    gateMode: 'blocking',
    included: true,
    sortOrder: (currentGroupRules.length + 1) * 10,
  };
};

const defaultVersionParameters: EvaluationModelVersionParametersDraft = {
  formula: 'weighted_sum',
  verdictPassThreshold: '80',
  verdictWarnThreshold: '60',
  verdictFailThreshold: '40',
  normalizationEnabled: true,
  weightingEnabled: true,
  missingDataPolicy: 'zero_score',
  roundingScale: '2',
  partialImpactFactor: '0.5',
  updatedBy: '',
};

const toVersionParametersDraft = (version?: {
  formula?: string | null;
  verdictPassThreshold?: number | null;
  verdictWarnThreshold?: number | null;
  verdictFailThreshold?: number | null;
  scoringSettings?: {
    normalizationEnabled: boolean;
    weightingEnabled: boolean;
    missingDataPolicy: string;
    roundingScale: number;
    partialImpactFactor: number;
  } | null;
} | null): EvaluationModelVersionParametersDraft => ({
  formula: version?.formula || defaultVersionParameters.formula,
  verdictPassThreshold: String(version?.verdictPassThreshold ?? defaultVersionParameters.verdictPassThreshold),
  verdictWarnThreshold: String(version?.verdictWarnThreshold ?? defaultVersionParameters.verdictWarnThreshold),
  verdictFailThreshold: String(version?.verdictFailThreshold ?? defaultVersionParameters.verdictFailThreshold),
  normalizationEnabled: version?.scoringSettings?.normalizationEnabled ?? defaultVersionParameters.normalizationEnabled,
  weightingEnabled: version?.scoringSettings?.weightingEnabled ?? defaultVersionParameters.weightingEnabled,
  missingDataPolicy: version?.scoringSettings?.missingDataPolicy ?? defaultVersionParameters.missingDataPolicy,
  roundingScale: String(version?.scoringSettings?.roundingScale ?? defaultVersionParameters.roundingScale),
  partialImpactFactor: String(version?.scoringSettings?.partialImpactFactor ?? defaultVersionParameters.partialImpactFactor),
  updatedBy: '',
});

const validateVersionParameters = (draft: EvaluationModelVersionParametersDraft): string[] => {
  const passText = draft.verdictPassThreshold.trim();
  const warnText = draft.verdictWarnThreshold.trim();
  const failText = draft.verdictFailThreshold.trim();
  const pass = Number(passText);
  const warn = Number(warnText);
  const fail = Number(failText);
  const roundingScale = Number(draft.roundingScale);
  const partialImpactFactor = Number(draft.partialImpactFactor);
  const errors: string[] = [];

  if (draft.formula !== 'weighted_sum') {
    errors.push('Сейчас механизм оценки поддерживает только формулу weighted_sum.');
  }
  if (!passText || !warnText || !failText || ![pass, warn, fail].every(Number.isFinite)) {
    errors.push('Пороги вердикта должны быть числами.');
  } else {
    if (fail < 0 || pass > 100) {
      errors.push('Пороги вердикта должны быть в шкале 0..100.');
    }
    if (!(pass > warn && warn > fail)) {
      errors.push('Пороги вердикта должны соблюдать порядок: прохождение > предупреждение > критический.');
    }
  }
  if (!Number.isInteger(roundingScale) || roundingScale < 0 || roundingScale > 6) {
    errors.push('Округление должно быть целым числом от 0 до 6.');
  }
  if (!Number.isFinite(partialImpactFactor) || partialImpactFactor < 0 || partialImpactFactor > 1) {
    errors.push('Коэффициент частичного влияния должен быть в диапазоне 0..1.');
  }

  return errors;
};

const buildRuleFromMetric = (
  metric: MetricDefinitionResponse,
  currentRules: MetricRuleRequest[]
): MetricRuleRequest => {
  const direction = String(metric.direction ?? '').toLowerCase();
  const lowerIsBetter = direction === 'lower_is_better';
  const includedWeight = currentRules
    .filter((rule) => rule.included)
    .reduce((sum, rule) => sum + Number(rule.weightPercent || 0), 0);
  const remainingWeight = Math.max(0, Number((100 - includedWeight).toFixed(2)));

  return {
    metricId: metric.id,
    groupId: metric.groupId,
    weightPercent: remainingWeight,
    minValue: lowerIsBetter ? 0 : Number(metric.failThreshold ?? 0),
    targetValue: Number(metric.passThreshold ?? (lowerIsBetter ? 0.1 : 0.9)),
    warnThreshold: Number(metric.warnThreshold ?? (lowerIsBetter ? 0.2 : 0.7)),
    failThreshold: Number(metric.failThreshold ?? (lowerIsBetter ? 0.4 : 0.5)),
    aggregation: metric.defaultAggregation ?? 'average',
    scenarioTypes: metric.profiles?.slice(0, 2) ?? [],
    impactMode: 'FULL',
    impactWeightFactor: 1,
    normalizationEnabled: true,
    normalizationOverride: null,
    hardGate: Boolean(metric.defaultHardGate),
    gateMode: 'blocking',
    included: true,
    sortOrder: (currentRules.length + 1) * 10,
  };
};

export const EvaluationModelsPage: React.FC = () => {
  const queryClient = useQueryClient();
  const catalogQuery = useMetricCatalog();
  const modelsQuery = useEvaluationModels();
  const [selectedModelId, setSelectedModelId] = useState('');
  const [selectedVersionId, setSelectedVersionId] = useState('');
  const [groupRules, setGroupRules] = useState<MetricGroupRuleRequest[]>([]);
  const [rules, setRules] = useState<MetricRuleRequest[]>([]);
  const [rulesLoadedVersionId, setRulesLoadedVersionId] = useState('');
  const [validation, setValidation] = useState<EvaluationModelValidationResponse | null>(null);
  const [simulation, setSimulation] = useState<ScoringSimulationResponse | null>(null);
  const [whatIfSimulation, setWhatIfSimulation] = useState<WhatIfSimulationResponse | null>(null);
  const [simulationInputs, setSimulationInputs] = useState<Record<string, string>>({});
  const [whatIfSignalInputs, setWhatIfSignalInputs] = useState<Record<string, string>>({});
  const [simulationRunId, setSimulationRunId] = useState('');
  const [collectMissingSimulationValues, setCollectMissingSimulationValues] = useState(false);
  const [whatIfScenarioName, setWhatIfScenarioName] = useState('');
  const [saveWhatIfScenario, setSaveWhatIfScenario] = useState(false);
  const [whatIfSensitivityPercent, setWhatIfSensitivityPercent] = useState('10');
  const [versionParameters, setVersionParameters] =
    useState<EvaluationModelVersionParametersDraft>(defaultVersionParameters);

  const models = modelsQuery.data ?? [];
  const selectedModel = models.find((model) => model.id === selectedModelId) ?? null;
  const versionsQuery = useEvaluationModelVersions(selectedModelId);
  const versions = versionsQuery.data ?? [];
  const selectedVersion = versions.find((version) => version.id === selectedVersionId) ?? null;
  const configurationQuery = useEvaluationModelConfiguration(selectedVersionId);
  const whatIfSignalCatalogQuery = useRawSignalRegistry({
    signalType: 'raw',
    status: 'active',
    usedInMetrics: true,
    limit: 100,
    sort: 'code',
  });
  const whatIfMutation = useRunWhatIfSimulation();
  const metrics = catalogQuery.data?.metrics ?? [];
  const versionParameterErrors = useMemo(() => validateVersionParameters(versionParameters), [versionParameters]);
  const actionActor = versionParameters.updatedBy.trim() || undefined;
  const simulationMetricValues = useMemo(
    () =>
      Object.fromEntries(
        Object.entries(simulationInputs)
          .map(([code, value]) => [code, Number(value)])
          .filter(([, value]) => Number.isFinite(value))
      ) as Record<string, number>,
    [simulationInputs]
  );
  const whatIfSignalValues = useMemo(
    () =>
      Object.fromEntries(
        Object.entries(whatIfSignalInputs)
          .map(([code, value]) => [code, Number(value)])
          .filter(([, value]) => Number.isFinite(value))
      ) as Record<string, number>,
    [whatIfSignalInputs]
  );
  const simulationParametersPayload = useMemo(
    () => ({
      verdictPassThreshold: Number(versionParameters.verdictPassThreshold),
      verdictWarnThreshold: Number(versionParameters.verdictWarnThreshold),
      verdictFailThreshold: Number(versionParameters.verdictFailThreshold),
      normalizationConfig: {
        normalizationEnabled: versionParameters.normalizationEnabled,
        weightingEnabled: versionParameters.weightingEnabled,
        missingDataPolicy: versionParameters.missingDataPolicy,
        roundingScale: Number(versionParameters.roundingScale),
        partialImpactFactor: Number(versionParameters.partialImpactFactor),
      },
    }),
    [versionParameters]
  );

  useEffect(() => {
    if (!selectedModelId && models.length) {
      setSelectedModelId(models[0].id);
    }
  }, [models, selectedModelId]);

  useEffect(() => {
    const preferredVersion = versions.find((version) => version.status === 'DRAFT') ?? versions[0];
    const selectedVersionBelongsToModel = versions.some((version) => version.id === selectedVersionId);
    if (preferredVersion && (!selectedVersionId || !selectedVersionBelongsToModel)) {
      setSelectedVersionId(preferredVersion.id);
    }
    if (!preferredVersion && selectedVersionId) {
      setSelectedVersionId('');
    }
  }, [versions, selectedVersionId]);

  useEffect(() => {
    if (!selectedVersionId || !metrics.length || rulesLoadedVersionId === selectedVersionId || configurationQuery.isLoading) {
      return;
    }
    const loadedRules = configurationQuery.data?.rules?.length
      ? toEditableRules(configurationQuery.data.rules)
      : normalizeMetricWeightsWithinGroups(buildDefaultRules(metrics));
    const loadedGroupRules = configurationQuery.data?.groupRules?.length
      ? toEditableGroupRules(configurationQuery.data.groupRules)
      : buildDefaultGroupRules(metrics);
    setGroupRules(loadedGroupRules);
    setRules(loadedRules);
    setRulesLoadedVersionId(selectedVersionId);
  }, [configurationQuery.data, configurationQuery.isLoading, metrics, rulesLoadedVersionId, selectedVersionId]);

  useEffect(() => {
    if (!configurationQuery.data?.version || configurationQuery.data.version.id !== selectedVersionId) {
      return;
    }
    setVersionParameters(toVersionParametersDraft(configurationQuery.data.version));
  }, [configurationQuery.data?.version, selectedVersionId]);

  const invalidateModels = async () => {
    await queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-models'] });
    await queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-versions'] });
  };

  const invalidateSelectedConfiguration = () =>
    queryClient.invalidateQueries({
      queryKey: ['agentops', 'governance', 'evaluation-model-configuration', selectedVersionId],
    });

  const createModelMutation = useMutation({
    mutationFn: (payload: { name: string; description?: string }) =>
      agentOpsGovernanceApi.createEvaluationModel(payload),
    onSuccess: async (model) => {
      toast.success('Модель оценки создана');
      setSelectedModelId(model.id);
      setSelectedVersionId(model.draftVersionId ?? '');
      setRulesLoadedVersionId('');
      await invalidateModels();
    },
  });

  const createVersionMutation = useMutation({
    mutationFn: (payload: { version: string }) =>
      agentOpsGovernanceApi.createEvaluationModelVersion(selectedModelId, {
        version: payload.version,
        sourceVersionId: selectedVersionId || null,
      }),
    onSuccess: async (version) => {
      toast.success('Черновая версия создана');
      setSelectedVersionId(version.id);
      setRulesLoadedVersionId('');
      await invalidateModels();
    },
  });

  const saveRulesMutation = useMutation({
    mutationFn: async () => {
      await agentOpsGovernanceApi.updateEvaluationModelGroupRules(selectedVersionId, groupRules, actionActor);
      return agentOpsGovernanceApi.updateEvaluationModelRules(selectedVersionId, rules, actionActor);
    },
    onSuccess: async (result) => {
      setValidation(result);
      setRulesLoadedVersionId('');
      await invalidateSelectedConfiguration();
      toast.success('Правила сохранены');
    },
  });

  const saveVersionParametersMutation = useMutation({
    mutationFn: () => agentOpsGovernanceApi.updateEvaluationModelVersion(selectedVersionId, versionParameters),
    onSuccess: async (version) => {
      toast.success('Параметры версии сохранены');
      setVersionParameters(toVersionParametersDraft(version));
      setValidation(null);
      setSimulation(null);
      setWhatIfSimulation(null);
      await invalidateSelectedConfiguration();
      await invalidateModels();
    },
  });

  const validateMutation = useMutation({
    mutationFn: () => agentOpsGovernanceApi.validateEvaluationModelVersion(selectedVersionId, actionActor),
    onSuccess: (result) => {
      setValidation(result);
      void invalidateSelectedConfiguration();
      toast.success(result.errors.length ? 'Валидация завершена с ошибками' : 'Модель валидна');
    },
  });

  const publishMutation = useMutation({
    mutationFn: () => agentOpsGovernanceApi.publishEvaluationModelVersion(selectedVersionId, actionActor),
    onSuccess: async () => {
      toast.success('Версия опубликована');
      await invalidateSelectedConfiguration();
      await invalidateModels();
    },
  });

  const simulateMutation = useMutation({
    mutationFn: () =>
      agentOpsGovernanceApi.simulateScore(selectedVersionId, {
        projectId: selectedModel?.projectId ?? null,
        agentName: selectedModel?.name ?? '',
        runId: simulationRunId.trim() || undefined,
        metricValues: simulationMetricValues,
        groupRules,
        rules,
        ...simulationParametersPayload,
        collectMissingValues: collectMissingSimulationValues,
        createdBy: actionActor,
      }),
    onSuccess: setSimulation,
    onSettled: () => {
      void invalidateSelectedConfiguration();
    },
  });

  const bulkUpdateRulesMutation = useMutation({
    mutationFn: (payload: {
      metricIds: string[];
      included?: boolean;
      hardGate?: boolean;
      aggregation?: string;
      impactMode?: string;
      normalizationEnabled?: boolean;
    }) =>
      agentOpsGovernanceApi.bulkUpdateEvaluationModelRules(selectedVersionId, {
        ...payload,
        updatedBy: actionActor,
      }),
    onSuccess: async (result) => {
      setValidation(result);
      setRulesLoadedVersionId('');
      await invalidateSelectedConfiguration();
      toast.success('Массовое действие выполнено');
    },
  });

  const bulkUpdateGroupRulesMutation = useMutation({
    mutationFn: (payload: {
      groupIds: string[];
      included?: boolean;
      hardGate?: boolean;
      aggregation?: string;
      impactMode?: string;
      normalizationEnabled?: boolean;
    }) =>
      agentOpsGovernanceApi.bulkUpdateEvaluationModelGroupRules(selectedVersionId, {
        ...payload,
        updatedBy: actionActor,
      }),
    onSuccess: async (result) => {
      setValidation(result);
      setRulesLoadedVersionId('');
      await invalidateSelectedConfiguration();
      toast.success('Массовое действие над группами выполнено');
    },
  });

  const isMutating = useMemo(
    () =>
      createModelMutation.isPending ||
      createVersionMutation.isPending ||
      saveRulesMutation.isPending ||
      saveVersionParametersMutation.isPending ||
      validateMutation.isPending ||
      publishMutation.isPending ||
      simulateMutation.isPending ||
      whatIfMutation.isPending ||
      bulkUpdateRulesMutation.isPending ||
      bulkUpdateGroupRulesMutation.isPending,
    [
      createModelMutation.isPending,
      createVersionMutation.isPending,
      publishMutation.isPending,
      saveRulesMutation.isPending,
      saveVersionParametersMutation.isPending,
      simulateMutation.isPending,
      whatIfMutation.isPending,
      validateMutation.isPending,
      bulkUpdateRulesMutation.isPending,
      bulkUpdateGroupRulesMutation.isPending,
    ]
  );

  const markRulesDirty = () => {
    setValidation(null);
    setSimulation(null);
    setWhatIfSimulation(null);
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Модели оценки"
      subtitle="Конфигурация весов, порогов, жестких правил и публикация моделей оценки."
    >
      <EvaluationModelsWorkspace
        models={models}
        versions={versions}
        metrics={metrics}
        groupRules={groupRules}
        rules={rules}
        configuration={configurationQuery.data ?? null}
        selectedModel={selectedModel}
        selectedVersion={selectedVersion}
        validation={validation ?? configurationQuery.data?.validation ?? null}
        simulation={simulation}
        whatIfSimulation={whatIfSimulation}
        whatIfSignalCatalog={whatIfSignalCatalogQuery.data?.items ?? []}
        isWhatIfSignalCatalogLoading={whatIfSignalCatalogQuery.isLoading}
        history={configurationQuery.data?.historySummary ?? null}
        isLoading={modelsQuery.isLoading || catalogQuery.isLoading || (Boolean(selectedVersionId) && configurationQuery.isLoading)}
        errorMessage={
          modelsQuery.error instanceof Error
            ? modelsQuery.error.message
            : catalogQuery.error instanceof Error
              ? catalogQuery.error.message
              : configurationQuery.error instanceof Error
                ? configurationQuery.error.message
                : null
        }
        isMutating={isMutating}
        onSelectModel={(modelId) => {
          setSelectedModelId(modelId);
          setSelectedVersionId('');
          setGroupRules([]);
          setRules([]);
          setRulesLoadedVersionId('');
          setValidation(null);
          setSimulation(null);
          setWhatIfSimulation(null);
          setWhatIfSignalInputs({});
          setWhatIfScenarioName('');
        }}
        onSelectVersion={(versionId) => {
          setSelectedVersionId(versionId);
          setRules([]);
          setGroupRules([]);
          setRulesLoadedVersionId('');
          setValidation(null);
          setSimulation(null);
          setWhatIfSimulation(null);
          setSimulationInputs({});
          setWhatIfSignalInputs({});
          setSimulationRunId('');
          setWhatIfScenarioName('');
        }}
        onRuleChange={(index, patch) => {
          setRules((current) => current.map((rule, ruleIndex) => (ruleIndex === index ? { ...rule, ...patch } : rule)));
          markRulesDirty();
        }}
        onGroupRuleChange={(index, patch) => {
          setGroupRules((current) => current.map((rule, ruleIndex) => (ruleIndex === index ? { ...rule, ...patch } : rule)));
          markRulesDirty();
        }}
        onAddGroup={(groupId) => {
          const groupMetric = metrics.find((metric) => metric.groupId === groupId);
          if (!groupMetric) {
            toast.error('Группа не найдена в каталоге');
            return;
          }
          setGroupRules((current) => {
            if (current.some((rule) => rule.groupId === groupId)) {
              return current;
            }
            return renumberGroupRules([...current, buildGroupRuleFromMetric(groupMetric, current)]);
          });
          setRules((current) => {
            const existingMetricIds = new Set(current.map((rule) => rule.metricId));
            const nextRules = metrics
              .filter((metric) => metric.groupId === groupId && metric.active && !existingMetricIds.has(metric.id))
              .reduce<MetricRuleRequest[]>((next, metric) => [...next, buildRuleFromMetric(metric, next)], current);
            return normalizeMetricWeightsWithinGroups(renumberRules(nextRules));
          });
          markRulesDirty();
        }}
        onRemoveGroupRule={(index) => {
          const groupId = groupRules[index]?.groupId;
          if (!groupId) {
            return;
          }
          setGroupRules((current) => renumberGroupRules(current.filter((_, ruleIndex) => ruleIndex !== index)));
          setRules((current) => normalizeMetricWeightsWithinGroups(renumberRules(current.filter((rule) => rule.groupId !== groupId))));
          markRulesDirty();
        }}
        onMoveGroupRule={(index, direction) => {
          setGroupRules((current) => {
            const targetIndex = index + direction;
            if (targetIndex < 0 || targetIndex >= current.length) {
              return current;
            }
            const next = [...current];
            [next[index], next[targetIndex]] = [next[targetIndex], next[index]];
            return renumberGroupRules(next);
          });
          markRulesDirty();
        }}
        onReorderGroupRule={(sourceIndex, targetIndex) => {
          setGroupRules((current) => {
            if (
              sourceIndex === targetIndex ||
              sourceIndex < 0 ||
              targetIndex < 0 ||
              sourceIndex >= current.length ||
              targetIndex >= current.length
            ) {
              return current;
            }
            const next = [...current];
            const [movedRule] = next.splice(sourceIndex, 1);
            next.splice(targetIndex, 0, movedRule);
            return renumberGroupRules(next);
          });
          markRulesDirty();
        }}
        onAddRule={(metricId) => {
          const metric = metrics.find((item) => item.id === metricId);
          if (!metric) {
            toast.error('Метрика не найдена в каталоге');
            return;
          }
          setRules((current) => {
            if (current.some((rule) => rule.metricId === metricId)) {
              return current;
            }
            return normalizeMetricWeightsWithinGroups(renumberRules([...current, buildRuleFromMetric(metric, current)]));
          });
          setGroupRules((current) => {
            if (current.some((rule) => rule.groupId === metric.groupId)) {
              return current;
            }
            return renumberGroupRules([...current, buildGroupRuleFromMetric(metric, current)]);
          });
          markRulesDirty();
        }}
        onRemoveRule={(index) => {
          setRules((current) => normalizeMetricWeightsWithinGroups(renumberRules(current.filter((_, ruleIndex) => ruleIndex !== index))));
          markRulesDirty();
        }}
        onMoveRule={(index, direction) => {
          setRules((current) => {
            const targetIndex = index + direction;
            if (targetIndex < 0 || targetIndex >= current.length) {
              return current;
            }
            const next = [...current];
            [next[index], next[targetIndex]] = [next[targetIndex], next[index]];
            return normalizeMetricWeightsWithinGroups(renumberRules(next));
          });
          markRulesDirty();
        }}
        onReorderRule={(sourceIndex, targetIndex) => {
          setRules((current) => {
            if (
              sourceIndex === targetIndex ||
              sourceIndex < 0 ||
              targetIndex < 0 ||
              sourceIndex >= current.length ||
              targetIndex >= current.length
            ) {
              return current;
            }
            const next = [...current];
            const [movedRule] = next.splice(sourceIndex, 1);
            next.splice(targetIndex, 0, movedRule);
            return normalizeMetricWeightsWithinGroups(renumberRules(next));
          });
          markRulesDirty();
        }}
        versionParameters={versionParameters}
        versionParameterErrors={versionParameterErrors}
        onVersionParameterChange={(patch) => {
          setVersionParameters((current) => ({ ...current, ...patch }));
          markRulesDirty();
        }}
        onSaveVersionParameters={() => {
          if (versionParameterErrors.length) {
            toast.error(versionParameterErrors[0]);
            return;
          }
          saveVersionParametersMutation.mutate();
        }}
        onCreateModel={() => {
          const name = window.prompt('Название модели оценки', '');
          if (name?.trim()) {
            createModelMutation.mutate({ name: name.trim() });
          }
        }}
        onCreateVersion={() => {
          const version = window.prompt('Номер версии', `v${versions.length + 1}.0`);
          if (version?.trim()) {
            createVersionMutation.mutate({ version: version.trim() });
          }
        }}
        onSaveRules={() => saveRulesMutation.mutate()}
        onValidate={() => validateMutation.mutate()}
        onPublish={() => publishMutation.mutate()}
        onSimulate={() => {
          if (versionParameterErrors.length) {
            toast.error(versionParameterErrors[0]);
            return;
          }
          simulateMutation.mutate();
        }}
        onRunWhatIf={() => {
          if (versionParameterErrors.length) {
            toast.error(versionParameterErrors[0]);
            return;
          }
          const sensitivityPercent = Number(whatIfSensitivityPercent);
          if (!Number.isFinite(sensitivityPercent) || sensitivityPercent <= 0 || sensitivityPercent > 50) {
            toast.error('Процент чувствительности должен быть числом от 1 до 50.');
            return;
          }
          if (saveWhatIfScenario && !whatIfScenarioName.trim()) {
            toast.error('Введите название сценария "что-если" перед сохранением.');
            return;
          }
          whatIfMutation.mutate(
            {
              modelVersionId: selectedVersionId,
              payload: {
                projectId: selectedModel?.projectId ?? null,
                agentName: selectedModel?.name ?? null,
                runId: simulationRunId.trim() || null,
                signalValues: whatIfSignalValues,
                metricValues: simulationMetricValues,
                groupRules,
                rules,
                ...simulationParametersPayload,
                baselineMode: simulationRunId.trim() ? 'run' : 'latest_scorecard',
                sensitivityPercent,
                includeSensitivity: true,
                scenarioName: whatIfScenarioName.trim() || undefined,
                saveScenario: saveWhatIfScenario,
                createdBy: actionActor,
              },
            },
            {
              onSuccess: (result) => {
                setWhatIfSimulation(result);
                setWhatIfSignalInputs(
                  Object.fromEntries(
                    result.signals
                      .filter((signal) => signal.editable && signal.simulatedValue !== undefined && signal.simulatedValue !== null)
                      .map((signal) => [signal.signalCode, String(signal.simulatedValue)])
                  )
                );
                toast.success(result.savedScenarioId ? 'Сценарий "что-если" сохранен' : 'Результат "что-если" пересчитан');
              },
              onError: (error) => {
                toast.error(error instanceof Error ? error.message : 'Не удалось пересчитать сценарий "что-если".');
              },
            }
          );
        }}
        onBulkRuleUpdate={(metricIds, patch) => bulkUpdateRulesMutation.mutate({ metricIds, ...patch })}
        onBulkGroupRuleUpdate={(groupIds, patch) => bulkUpdateGroupRulesMutation.mutate({ groupIds, ...patch })}
        simulationInputs={simulationInputs}
        onSimulationValueChange={(metricCode, value) => {
          setSimulationInputs((current) => {
            if (!value.trim()) {
              const next = { ...current };
              delete next[metricCode];
              return next;
            }
            return { ...current, [metricCode]: value };
          });
        }}
        simulationRunId={simulationRunId}
        onSimulationRunIdChange={setSimulationRunId}
        collectMissingSimulationValues={collectMissingSimulationValues}
        onCollectMissingSimulationValuesChange={setCollectMissingSimulationValues}
        whatIfSignalInputs={whatIfSignalInputs}
        onWhatIfSignalValueChange={(signalCode, value) => {
          setWhatIfSignalInputs((current) => {
            if (!value.trim()) {
              const next = { ...current };
              delete next[signalCode];
              return next;
            }
            return { ...current, [signalCode]: value };
          });
          setWhatIfSimulation(null);
        }}
        onResetWhatIfChanges={() => {
          if (whatIfSimulation?.signals?.length) {
            setWhatIfSignalInputs(
              Object.fromEntries(
                whatIfSimulation.signals
                  .filter((signal) => signal.editable && signal.currentValue !== undefined && signal.currentValue !== null)
                  .map((signal) => [signal.signalCode, String(signal.currentValue)])
              )
            );
          } else {
            setWhatIfSignalInputs({});
          }
          setWhatIfSimulation(null);
        }}
        whatIfScenarioName={whatIfScenarioName}
        onWhatIfScenarioNameChange={setWhatIfScenarioName}
        saveWhatIfScenario={saveWhatIfScenario}
        onSaveWhatIfScenarioChange={setSaveWhatIfScenario}
        whatIfSensitivityPercent={whatIfSensitivityPercent}
        onWhatIfSensitivityPercentChange={setWhatIfSensitivityPercent}
        canSimulate={Object.keys(simulationMetricValues).length > 0 || Boolean(simulationRunId.trim())}
        canRunWhatIf={Object.keys(whatIfSignalValues).length > 0 || Boolean(simulationRunId.trim())}
      />
    </AgentOpsGovernanceTemplate>
  );
};
