import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
  useNormalizationWorkbench,
  useRunNormalizationWorkbenchSimulation,
  useSaveNormalizationWorkbench,
} from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { NormalizationRuleInput, NormalizationWorkbench } from '../components/organisms/NormalizationWorkbench';
import { useRouter } from '../../../../hooks/useRouter';
import { getCurrentActor } from '../utils/currentActor';

const inputSeed = (value?: number | null): string => {
  if (typeof value !== 'number' || !Number.isFinite(value)) {
    return '0';
  }
  return String(value);
};

const optionalInput = (value?: number | null): string =>
  typeof value === 'number' && Number.isFinite(value) ? String(value) : '';

const numericMetricValues = (inputs: Record<string, string>): Record<string, number> =>
  Object.fromEntries(
    Object.entries(inputs)
      .map(([code, value]) => [code, Number(value)])
      .filter(([, value]) => typeof value === 'number' && Number.isFinite(value))
  ) as Record<string, number>;

const numberOrNull = (value: string): number | null => {
  const trimmed = value.trim();
  if (!trimmed) {
    return null;
  }
  const parsed = Number(trimmed);
  return Number.isFinite(parsed) ? parsed : null;
};

export const NormalizationWorkbenchPage: React.FC = () => {
  const { search, navigate } = useRouter();
  const queryParams = useMemo(() => new URLSearchParams(search), [search]);
  const requestedProjectId = queryParams.get('projectId') ?? undefined;
  const requestedVersionId = queryParams.get('modelVersionId') ?? undefined;
  const requestedRunId = queryParams.get('runId') ?? undefined;

  const workbenchQuery = useNormalizationWorkbench({
    modelVersionId: requestedVersionId,
    projectId: requestedProjectId,
    distributionDays: 30,
  });
  const {
    data: simulation,
    isPending: isSimulationPending,
    mutate: runSimulation,
    reset: resetSimulation,
  } = useRunNormalizationWorkbenchSimulation();
  const saveWorkbench = useSaveNormalizationWorkbench();

  const workbench = workbenchQuery.data ?? null;
  const [metricInputs, setMetricInputs] = useState<Record<string, string>>({});
  const [ruleInputs, setRuleInputs] = useState<Record<string, NormalizationRuleInput>>({});
  const [loadedVersionId, setLoadedVersionId] = useState('');
  const [simulationError, setSimulationError] = useState<string | null>(null);
  const [isDirty, setIsDirty] = useState(false);
  const [isConfigDirty, setIsConfigDirty] = useState(false);

  const metricValues = useMemo(() => numericMetricValues(metricInputs), [metricInputs]);

  useEffect(() => {
    if (!workbench || loadedVersionId === workbench.modelVersionId) {
      return;
    }
    const nextInputs = Object.fromEntries(
      workbench.rows
        .filter((row) => row.metricCode)
        .map((row) => [
          row.metricCode as string,
          inputSeed(row.controlRange?.defaultValue ?? row.exampleRawValue ?? row.minBound),
        ])
    );
    const nextRuleInputs = Object.fromEntries(
      workbench.rows
        .filter((row) => row.ruleId)
        .map((row) => [
          row.ruleId as string,
          {
            minValue: optionalInput(row.minBound),
            targetValue: optionalInput(row.targetValue),
            warnThreshold: optionalInput(row.warnThreshold),
            failThreshold: optionalInput(row.failThreshold ?? row.maxBound),
            weightPercent: optionalInput(row.weightPercent),
            normalizationOverride: row.normalization ?? '',
          },
        ])
    );
    setMetricInputs(nextInputs);
    setRuleInputs(nextRuleInputs);
    setLoadedVersionId(workbench.modelVersionId);
    setIsDirty(false);
    setIsConfigDirty(false);
    setSimulationError(null);
    resetSimulation();
  }, [loadedVersionId, resetSimulation, workbench]);

  const changeVersion = (versionId: string) => {
    const params = new URLSearchParams(search);
    params.set('modelVersionId', versionId);
    navigate(`/agentops/normalization?${params.toString()}`);
  };

  const resetInputs = () => {
    if (!workbench) {
      return;
    }
    setMetricInputs(Object.fromEntries(
      workbench.rows
        .filter((row) => row.metricCode)
        .map((row) => [
          row.metricCode as string,
          inputSeed(row.controlRange?.defaultValue ?? row.exampleRawValue ?? row.minBound),
        ])
    ));
    setRuleInputs(Object.fromEntries(
      workbench.rows
        .filter((row) => row.ruleId)
        .map((row) => [
          row.ruleId as string,
          {
            minValue: optionalInput(row.minBound),
            targetValue: optionalInput(row.targetValue),
            warnThreshold: optionalInput(row.warnThreshold),
            failThreshold: optionalInput(row.failThreshold ?? row.maxBound),
            weightPercent: optionalInput(row.weightPercent),
            normalizationOverride: row.normalization ?? '',
          },
        ])
    ));
    setIsDirty(false);
    setIsConfigDirty(false);
    setSimulationError(null);
    resetSimulation();
  };

  const recalculate = () => {
    if (!workbench) {
      return;
    }
    runSimulation(
      {
        modelVersionId: workbench.modelVersionId,
        projectId: requestedProjectId ?? null,
        runId: requestedRunId ?? null,
        metricValues,
        createdBy: getCurrentActor(),
      },
      {
        onSuccess: () => setSimulationError(null),
        onError: (error) => {
          setSimulationError(error instanceof Error ? error.message : 'Не удалось пересчитать нормализацию.');
        },
      }
    );
  };

  const saveNormalization = async () => {
    if (!workbench) {
      return;
    }
    const rules = workbench.rows
      .filter((row) => row.ruleId)
      .map((row) => {
        const input = ruleInputs[row.ruleId as string];
        return {
          ruleId: row.ruleId as string,
          minValue: numberOrNull(input?.minValue ?? optionalInput(row.minBound)),
          targetValue: numberOrNull(input?.targetValue ?? optionalInput(row.targetValue)),
          warnThreshold: numberOrNull(input?.warnThreshold ?? optionalInput(row.warnThreshold)),
          failThreshold: numberOrNull(input?.failThreshold ?? optionalInput(row.failThreshold ?? row.maxBound)),
          weightPercent: numberOrNull(input?.weightPercent ?? optionalInput(row.weightPercent)),
          normalizationEnabled: true,
          normalizationOverride: input?.normalizationOverride?.trim() || null,
        };
      });

    if (!rules.length) {
      toast.error('Нет правил нормализации для сохранения.');
      return;
    }
    if (rules.some((rule) => rule.weightPercent === null)) {
      toast.error('Проверьте числовые значения веса перед сохранением.');
      return;
    }

    try {
      const saved = await saveWorkbench.mutateAsync({
        modelVersionId: workbench.modelVersionId,
        projectId: requestedProjectId ?? null,
        distributionDays: 30,
        updatedBy: getCurrentActor(),
        rules,
      });
      setIsConfigDirty(false);
      toast.success(saved.modelVersionId === workbench.modelVersionId
        ? 'Настройки нормализации сохранены.'
        : 'Создан черновик версии и сохранены настройки нормализации.');
      if (saved.modelVersionId !== workbench.modelVersionId) {
        const params = new URLSearchParams(search);
        params.set('modelVersionId', saved.modelVersionId);
        navigate(`/agentops/normalization?${params.toString()}`);
      }
    } catch {
      toast.error('Не удалось сохранить настройки нормализации.');
    }
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Система нормализации метрик"
      subtitle="Преобразование разнородных сырых сигналов в сопоставимые оценки по единой шкале 0-100."
    >
      <NormalizationWorkbench
        workbench={workbench}
        simulation={simulation ?? null}
        metricInputs={metricInputs}
        ruleInputs={ruleInputs}
        isLoading={workbenchQuery.isLoading}
        isRecalculating={isSimulationPending}
        isSaving={saveWorkbench.isPending}
        isDirty={isDirty || isConfigDirty}
        isConfigDirty={isConfigDirty}
        errorMessage={
          simulationError ??
          (workbenchQuery.error instanceof Error ? workbenchQuery.error.message : null)
        }
        onVersionChange={changeVersion}
        onMetricInputChange={(metricCode, value) => {
          setMetricInputs((current) => ({ ...current, [metricCode]: value }));
          setIsDirty(true);
        }}
        onRuleInputChange={(ruleId, field, value) => {
          setRuleInputs((current) => ({
            ...current,
            [ruleId]: {
              minValue: '',
              targetValue: '',
              warnThreshold: '',
              failThreshold: '',
              weightPercent: '',
              normalizationOverride: '',
              ...current[ruleId],
              [field]: value,
            },
          }));
          setIsConfigDirty(true);
        }}
        onReset={resetInputs}
        onRecalculate={recalculate}
        onSave={saveNormalization}
      />
    </AgentOpsGovernanceTemplate>
  );
};
