import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { EvaluationModelsWorkspace } from '../components/organisms/EvaluationModelsWorkspace';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  useEvaluationModels,
  useEvaluationModelHistory,
  useEvaluationModelRules,
  useEvaluationModelVersions,
  useMetricCatalog,
} from '../hooks/useAgentOpsGovernanceQueries';
import {
  EvaluationModelRuleResponse,
  EvaluationModelValidationResponse,
  MetricRuleRequest,
  ScoringSimulationResponse,
} from '../types';
import { buildDefaultRules, buildSampleMetricValues } from '../utils';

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
    hardGate: rule.hardGate,
    included: rule.included,
    sortOrder: rule.sortOrder,
  }));

export const EvaluationModelsPage: React.FC = () => {
  const queryClient = useQueryClient();
  const catalogQuery = useMetricCatalog();
  const modelsQuery = useEvaluationModels();
  const [selectedModelId, setSelectedModelId] = useState('');
  const [selectedVersionId, setSelectedVersionId] = useState('');
  const [rules, setRules] = useState<MetricRuleRequest[]>([]);
  const [rulesLoadedVersionId, setRulesLoadedVersionId] = useState('');
  const [validation, setValidation] = useState<EvaluationModelValidationResponse | null>(null);
  const [simulation, setSimulation] = useState<ScoringSimulationResponse | null>(null);

  const models = modelsQuery.data ?? [];
  const selectedModel = models.find((model) => model.id === selectedModelId) ?? null;
  const versionsQuery = useEvaluationModelVersions(selectedModelId);
  const versions = versionsQuery.data ?? [];
  const selectedVersion = versions.find((version) => version.id === selectedVersionId) ?? null;
  const rulesQuery = useEvaluationModelRules(selectedVersionId);
  const historyQuery = useEvaluationModelHistory(selectedVersionId);
  const metrics = catalogQuery.data?.metrics ?? [];

  useEffect(() => {
    if (!selectedModelId && models.length) {
      setSelectedModelId(models[0].id);
    }
  }, [models, selectedModelId]);

  useEffect(() => {
    const preferredVersion = versions.find((version) => version.status === 'DRAFT') ?? versions[0];
    if (!selectedVersionId && preferredVersion) {
      setSelectedVersionId(preferredVersion.id);
    }
  }, [versions, selectedVersionId]);

  useEffect(() => {
    if (!selectedVersionId || !metrics.length || rulesLoadedVersionId === selectedVersionId || rulesQuery.isLoading) {
      return;
    }
    const loadedRules = rulesQuery.data?.length ? toEditableRules(rulesQuery.data) : buildDefaultRules(metrics);
    setRules(loadedRules);
    setRulesLoadedVersionId(selectedVersionId);
  }, [metrics, rulesLoadedVersionId, rulesQuery.data, rulesQuery.isLoading, selectedVersionId]);

  const invalidateModels = async () => {
    await queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-models'] });
    await queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-versions'] });
  };

  const createModelMutation = useMutation({
    mutationFn: (payload: { name: string; description?: string }) =>
      agentOpsGovernanceApi.createEvaluationModel({ ...payload, createdBy: 'frontend' }),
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
        createdBy: 'frontend',
      }),
    onSuccess: async (version) => {
      toast.success('Черновая версия создана');
      setSelectedVersionId(version.id);
      setRulesLoadedVersionId('');
      await invalidateModels();
    },
  });

  const saveRulesMutation = useMutation({
    mutationFn: () => agentOpsGovernanceApi.updateEvaluationModelRules(selectedVersionId, rules),
    onSuccess: async (result) => {
      setValidation(result);
      setRulesLoadedVersionId('');
      await queryClient.invalidateQueries({
        queryKey: ['agentops', 'governance', 'evaluation-model-rules', selectedVersionId],
      });
      await queryClient.invalidateQueries({
        queryKey: ['agentops', 'governance', 'evaluation-model-history', selectedVersionId],
      });
      toast.success('Правила сохранены');
    },
  });

  const validateMutation = useMutation({
    mutationFn: () => agentOpsGovernanceApi.validateEvaluationModelVersion(selectedVersionId),
    onSuccess: (result) => {
      setValidation(result);
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-history', selectedVersionId] });
      toast.success(result.errors.length ? 'Валидация завершена с ошибками' : 'Модель валидна');
    },
  });

  const publishMutation = useMutation({
    mutationFn: () => agentOpsGovernanceApi.publishEvaluationModelVersion(selectedVersionId),
    onSuccess: async () => {
      toast.success('Версия опубликована');
      await queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-history', selectedVersionId] });
      await invalidateModels();
    },
  });

  const simulateMutation = useMutation({
    mutationFn: () =>
      agentOpsGovernanceApi.simulateScore(selectedVersionId, {
        projectId: selectedModel?.projectId ?? null,
        agentName: 'frontend-simulation-agent',
        agentLevel: 'L3',
        metricValues: buildSampleMetricValues(metrics),
      }),
    onSuccess: setSimulation,
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-model-history', selectedVersionId] });
    },
  });

  const isMutating = useMemo(
    () =>
      createModelMutation.isPending ||
      createVersionMutation.isPending ||
      saveRulesMutation.isPending ||
      validateMutation.isPending ||
      publishMutation.isPending ||
      simulateMutation.isPending,
    [
      createModelMutation.isPending,
      createVersionMutation.isPending,
      publishMutation.isPending,
      saveRulesMutation.isPending,
      simulateMutation.isPending,
      validateMutation.isPending,
    ]
  );

  return (
    <AgentOpsGovernanceTemplate
      title="Модели оценки"
      subtitle="Конфигурация весов, порогов, жестких правил и публикация моделей оценки."
    >
      <EvaluationModelsWorkspace
        models={models}
        versions={versions}
        metrics={metrics}
        rules={rules}
        selectedModel={selectedModel}
        selectedVersion={selectedVersion}
        validation={validation}
        simulation={simulation}
        history={historyQuery.data ?? null}
        isLoading={modelsQuery.isLoading || catalogQuery.isLoading || (Boolean(selectedVersionId) && rulesQuery.isLoading)}
        errorMessage={
          modelsQuery.error instanceof Error
            ? modelsQuery.error.message
            : catalogQuery.error instanceof Error
              ? catalogQuery.error.message
              : rulesQuery.error instanceof Error
                ? rulesQuery.error.message
                : null
        }
        isMutating={isMutating}
        onSelectModel={(modelId) => {
          setSelectedModelId(modelId);
          setSelectedVersionId('');
          setRules([]);
          setRulesLoadedVersionId('');
          setValidation(null);
          setSimulation(null);
        }}
        onSelectVersion={(versionId) => {
          setSelectedVersionId(versionId);
          setRules([]);
          setRulesLoadedVersionId('');
          setValidation(null);
          setSimulation(null);
        }}
        onRuleChange={(index, patch) =>
          setRules((current) => current.map((rule, ruleIndex) => (ruleIndex === index ? { ...rule, ...patch } : rule)))
        }
        onCreateModel={() => {
          const name = window.prompt('Название модели оценки', 'Корпоративная модель');
          if (name?.trim()) {
            createModelMutation.mutate({ name: name.trim(), description: 'Создано из интерфейса AgentOps' });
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
        onSimulate={() => simulateMutation.mutate()}
      />
    </AgentOpsGovernanceTemplate>
  );
};
