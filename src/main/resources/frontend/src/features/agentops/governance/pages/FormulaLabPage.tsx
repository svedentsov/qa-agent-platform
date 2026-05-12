import React, { useCallback, useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
  useEvaluationModelConfiguration,
  useEvaluationModels,
  useEvaluationModelVersions,
  useRunScoringSimulation,
  useSaveWhatIfScenario,
  useWhatIfScenario,
  useWhatIfScenarios,
} from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { FormulaLabWorkspace } from '../components/organisms/FormulaLabWorkspace';
import { useRouter } from '../../../../hooks/useRouter';
import {
  EvaluationModelRuleResponse,
  ScoringSimulationResponse,
  WhatIfScenarioResponse,
} from '../types';

const DEFAULT_SENSITIVITY_PERCENT = 10;

const clampMetricInputValue = (value: string): string => {
  if (value.trim() === '') {
    return '';
  }
  const numeric = Number(value);
  if (!Number.isFinite(numeric)) {
    return value;
  }
  return String(Math.min(1, Math.max(0, numeric)));
};

const metricSeedValue = (rule: EvaluationModelRuleResponse): string => {
  const candidate = rule.targetValue ?? rule.warnThreshold ?? rule.failThreshold ?? rule.minValue ?? 0;
  return clampMetricInputValue(String(candidate));
};

const buildSeedInputs = (rules: EvaluationModelRuleResponse[]): Record<string, string> =>
  Object.fromEntries(
    rules
      .filter((rule) => rule.metricCode)
      .map((rule) => [rule.metricCode as string, metricSeedValue(rule)])
  );

const numericMetricValues = (inputs: Record<string, string>): Record<string, number> =>
  Object.fromEntries(
    Object.entries(inputs)
      .map(([code, value]) => [code, Number(clampMetricInputValue(value))])
      .filter(([, value]) => Number.isFinite(value))
  ) as Record<string, number>;

const metricValuesFromScenario = (scenario?: WhatIfScenarioResponse | null): Record<string, string> | null => {
  const metricValues = scenario?.request?.metricValues;
  if (!metricValues || typeof metricValues !== 'object' || Array.isArray(metricValues)) {
    return null;
  }
  return Object.fromEntries(
    Object.entries(metricValues as Record<string, unknown>)
      .map(([code, value]) => [code, clampMetricInputValue(typeof value === 'number' ? String(value) : String(value ?? ''))])
      .filter(([, value]) => value !== '')
  );
};

const metricValuesFromSimulation = (simulation?: ScoringSimulationResponse | null): Record<string, string> | null => {
  const entries = (simulation?.metricScores ?? [])
    .filter((score) => score.metricCode && typeof score.rawValue === 'number' && Number.isFinite(score.rawValue))
    .map((score) => [score.metricCode, clampMetricInputValue(String(score.rawValue))] as const);
  return entries.length ? Object.fromEntries(entries) : null;
};

export const FormulaLabPage: React.FC = () => {
  const { search, navigate } = useRouter();
  const queryParams = useMemo(() => new URLSearchParams(search), [search]);
  const requestedProjectId = queryParams.get('projectId') ?? undefined;
  const requestedModelId = queryParams.get('modelId') ?? '';
  const requestedVersionId = queryParams.get('modelVersionId') ?? '';
  const requestedScenarioId = queryParams.get('scenarioId') ?? '';
  const requestedRunId = queryParams.get('runId') ?? '';

  const modelsQuery = useEvaluationModels(requestedProjectId);
  const models = modelsQuery.data ?? [];
  const [selectedModelId, setSelectedModelId] = useState(requestedModelId);
  const selectedModel = models.find((model) => model.id === selectedModelId) ?? null;
  const versionsQuery = useEvaluationModelVersions(selectedModelId);
  const versions = versionsQuery.data ?? [];
  const [selectedVersionId, setSelectedVersionId] = useState(requestedVersionId);
  const selectedVersion = versions.find((version) => version.id === selectedVersionId) ?? null;
  const configurationQuery = useEvaluationModelConfiguration(selectedVersionId);
  const openedScenarioQuery = useWhatIfScenario(requestedScenarioId || undefined);
  const scenariosQuery = useWhatIfScenarios(selectedVersionId, {
    projectId: selectedModel?.projectId ?? requestedProjectId,
    agentName: selectedModel?.name,
  });
  const { mutate: runScoringSimulation, isPending: isSimulationPending } = useRunScoringSimulation();
  const { mutate: saveWhatIfScenario, isPending: isSaveScenarioPending } = useSaveWhatIfScenario();

  const [metricInputs, setMetricInputs] = useState<Record<string, string>>({});
  const [loadedInputVersionId, setLoadedInputVersionId] = useState('');
  const [simulation, setSimulation] = useState<ScoringSimulationResponse | null>(null);
  const [simulationError, setSimulationError] = useState<string | null>(null);
  const [scenarioName, setScenarioName] = useState('');
  const [manualTick, setManualTick] = useState(0);

  const rules = configurationQuery.data?.rules ?? [];
  const metricValues = useMemo(() => numericMetricValues(metricInputs), [metricInputs]);
  const metricValuesKey = useMemo(() => JSON.stringify(metricValues), [metricValues]);
  const activeRunId = requestedRunId || openedScenarioQuery.data?.sourceRunId || '';

  useEffect(() => {
    if (!selectedModelId && models.length) {
      setSelectedModelId(requestedModelId && models.some((model) => model.id === requestedModelId) ? requestedModelId : models[0].id);
    }
  }, [models, requestedModelId, selectedModelId]);

  useEffect(() => {
    if (!versions.length) {
      if (selectedVersionId) {
        setSelectedVersionId('');
      }
      return;
    }
    const requested = requestedVersionId ? versions.find((version) => version.id === requestedVersionId) : undefined;
    const preferred = requested ?? versions.find((version) => version.status === 'DRAFT') ?? versions[0];
    if (!selectedVersionId || !versions.some((version) => version.id === selectedVersionId)) {
      setSelectedVersionId(preferred.id);
    }
  }, [requestedVersionId, selectedVersionId, versions]);

  useEffect(() => {
    if (!selectedVersionId || !rules.length || loadedInputVersionId === selectedVersionId) {
      return;
    }
    setMetricInputs(activeRunId ? {} : buildSeedInputs(rules));
    setLoadedInputVersionId(selectedVersionId);
    setSimulation(null);
    setSimulationError(null);
    if (activeRunId) {
      setManualTick((value) => value + 1);
    }
  }, [activeRunId, loadedInputVersionId, rules, selectedVersionId]);

  useEffect(() => {
    const scenarioInputs = metricValuesFromScenario(openedScenarioQuery.data);
    if (!scenarioInputs || !requestedScenarioId) {
      return;
    }
    setMetricInputs((current) => ({ ...current, ...scenarioInputs }));
    setScenarioName(openedScenarioQuery.data?.name ?? '');
    setManualTick((value) => value + 1);
  }, [openedScenarioQuery.data, requestedScenarioId]);

  const runSimulation = useCallback(() => {
    const hasMetricValues = Object.keys(metricValues).length > 0;
    if (!selectedVersionId || (!hasMetricValues && !activeRunId)) {
      return;
    }
    setSimulationError(null);
    runScoringSimulation(
      {
        modelVersionId: selectedVersionId,
        payload: {
          projectId: selectedModel?.projectId ?? requestedProjectId ?? null,
          agentName: selectedModel?.name ?? null,
          runId: activeRunId || null,
          metricValues: hasMetricValues ? metricValues : undefined,
          includeDecisionSummary: true,
          includeMetricSensitivity: true,
          metricSensitivityPercent: DEFAULT_SENSITIVITY_PERCENT,
          includeFormulaExplanation: true,
          collectMissingValues: Boolean(activeRunId),
          createdBy: 'formula-lab',
        },
      },
      {
        onSuccess: (response) => {
          setSimulation(response);
          if (activeRunId && !hasMetricValues) {
            const collectedInputs = metricValuesFromSimulation(response);
            if (collectedInputs) {
              setMetricInputs((current) => (Object.keys(current).length ? current : collectedInputs));
            }
          }
        },
        onError: (error) => {
          setSimulation(null);
          setSimulationError(error instanceof Error ? error.message : 'Не удалось выполнить пересчет.');
        },
      }
    );
  }, [activeRunId, metricValues, requestedProjectId, runScoringSimulation, selectedModel?.name, selectedModel?.projectId, selectedVersionId]);

  useEffect(() => {
    if (!selectedVersionId || !rules.length || (!activeRunId && !Object.keys(metricValues).length)) {
      return;
    }
    const handle = window.setTimeout(runSimulation, 450);
    return () => window.clearTimeout(handle);
  }, [activeRunId, metricValuesKey, manualTick, rules.length, runSimulation, selectedVersionId]);

  const resetInputs = () => {
    setMetricInputs(activeRunId ? {} : buildSeedInputs(rules));
    setScenarioName('');
    setManualTick((value) => value + 1);
  };

  const saveScenario = () => {
    if (!selectedVersionId || (!Object.keys(metricValues).length && !activeRunId)) {
      return;
    }
    const name = scenarioName.trim() || `${selectedModel?.name ?? 'Формула'}: базовый сценарий`;
    saveWhatIfScenario(
      {
        modelVersionId: selectedVersionId,
        payload: {
          name,
          simulation: {
            projectId: selectedModel?.projectId ?? requestedProjectId ?? null,
            agentName: selectedModel?.name ?? null,
            runId: activeRunId || null,
            metricValues,
            includeSensitivity: false,
            scenarioName: name,
            createdBy: 'formula-lab',
          },
          createdBy: 'formula-lab',
        },
      },
      {
        onSuccess: () => {
          toast.success('Сценарий сохранен');
          void scenariosQuery.refetch();
        },
        onError: (error) => {
          toast.error(error instanceof Error ? error.message : 'Не удалось сохранить сценарий');
        },
      }
    );
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Лаборатория формул"
      subtitle="Экспериментальный стенд для входных значений, нормализации, весов, жестких ограничений и чувствительности скоринговой модели."
    >
      <FormulaLabWorkspace
        models={models}
        versions={versions}
        selectedModel={selectedModel}
        selectedVersion={selectedVersion}
        configuration={configurationQuery.data ?? null}
        scenarios={scenariosQuery.data ?? []}
        openedScenario={openedScenarioQuery.data ?? null}
        metricInputs={metricInputs}
        simulation={simulation}
        scenarioName={scenarioName}
        isLoading={modelsQuery.isLoading || versionsQuery.isLoading || configurationQuery.isLoading}
        isRecalculating={isSimulationPending}
        isSavingScenario={isSaveScenarioPending}
        errorMessage={
          simulationError ??
          (modelsQuery.error instanceof Error
            ? modelsQuery.error.message
            : versionsQuery.error instanceof Error
              ? versionsQuery.error.message
              : configurationQuery.error instanceof Error
                ? configurationQuery.error.message
                : openedScenarioQuery.error instanceof Error
                  ? openedScenarioQuery.error.message
                  : null)
        }
        onSelectModel={(modelId) => {
          setSelectedModelId(modelId);
          setSelectedVersionId('');
          setLoadedInputVersionId('');
          setMetricInputs({});
          setSimulation(null);
          setScenarioName('');
        }}
        onSelectVersion={(versionId) => {
          setSelectedVersionId(versionId);
          setLoadedInputVersionId('');
          setMetricInputs({});
          setSimulation(null);
          setScenarioName('');
        }}
        onMetricInputChange={(metricCode, value) => {
          setMetricInputs((current) => ({ ...current, [metricCode]: clampMetricInputValue(value) }));
        }}
        onScenarioNameChange={setScenarioName}
        onReset={resetInputs}
        onRecalculate={() => {
          setManualTick((value) => value + 1);
          runSimulation();
        }}
        onSaveScenario={saveScenario}
        onOpenRunInspector={(runId) => navigate(`/agentops/run-inspector?runId=${encodeURIComponent(runId)}`)}
        onOpenRunLineage={(runId) => navigate(`/agentops/run-lineage?runId=${encodeURIComponent(runId)}`)}
      />
    </AgentOpsGovernanceTemplate>
  );
};
