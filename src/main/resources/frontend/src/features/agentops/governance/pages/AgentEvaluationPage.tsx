import React, { useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { FilterBar } from '../components/molecules/FilterBar';
import { AgentEvaluationWorkspace } from '../components/organisms/AgentEvaluationWorkspace';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import {
  useAgentEvaluationOverview,
  useAgentOpsRecommendations,
  useEvaluationModels,
} from '../hooks/useAgentOpsGovernanceQueries';
import styles from '../styles/AgentOpsGovernance.module.css';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

const optionalUuid = (value: string): string | undefined => {
  const trimmed = value.trim();
  return trimmed && UUID_PATTERN.test(trimmed) ? trimmed : undefined;
};

export const AgentEvaluationPage: React.FC = () => {
  const queryClient = useQueryClient();
  const [projectId, setProjectId] = useState('');
  const [modelVersionId, setModelVersionId] = useState('');
  const [agentName, setAgentName] = useState('');
  const [verdict, setVerdict] = useState('');
  const [agentLevel, setAgentLevel] = useState('');
  const [offset, setOffset] = useState(0);
  const [limit, setLimit] = useState(50);
  const effectiveProjectId = optionalUuid(projectId);
  const isProjectIdValid = !projectId.trim() || Boolean(effectiveProjectId);
  const modelsQuery = useEvaluationModels(effectiveProjectId);

  const overviewParams = useMemo(
    () => ({
      projectId: effectiveProjectId,
      modelVersionId,
      verdict,
      agentLevel,
      offset,
      limit,
    }),
    [agentLevel, effectiveProjectId, limit, modelVersionId, offset, verdict]
  );
  const recommendationParams = useMemo(
    () => ({
      projectId: effectiveProjectId,
      agentName,
      status: 'open',
      limit: 10,
    }),
    [agentName, effectiveProjectId]
  );
  const overviewQuery = useAgentEvaluationOverview(overviewParams);
  const recommendationsQuery = useAgentOpsRecommendations(recommendationParams);
  const recommendationStatusMutation = useMutation({
    mutationFn: (payload: { recommendationId: string; status: 'in_progress' | 'done' | 'dismissed' }) =>
      agentOpsGovernanceApi.updateRecommendationStatus(payload.recommendationId, {
        status: payload.status,
        updatedBy: 'frontend',
      }),
    onSuccess: async () => {
      toast.success('Статус рекомендации обновлен');
      await queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'recommendations'] });
    },
  });

  return (
    <AgentOpsGovernanceTemplate
      title="Оценка агентов"
      subtitle="Производственный обзор баллов, вердиктов и открытых действий по AI-агентам."
    >
      <FilterBar isRefreshing={overviewQuery.isFetching} onRefresh={() => void overviewQuery.refetch()}>
        <label className={styles.filterControl}>
          UUID проекта
          <input
            className={`${styles.input} ${isProjectIdValid ? '' : styles.inputInvalid}`}
            value={projectId}
            onChange={(event) => {
              setProjectId(event.target.value);
              setOffset(0);
            }}
            placeholder="опционально"
          />
          {!isProjectIdValid ? <span className={styles.fieldHintError}>Введите корректный UUID проекта</span> : null}
        </label>
        <label className={styles.filterControl}>
          Модель
          <select
            className={styles.select}
            value={modelVersionId}
            onChange={(event) => {
              setModelVersionId(event.target.value);
              setOffset(0);
            }}
          >
            <option value="">Все модели</option>
            {(modelsQuery.data ?? [])
              .filter((model) => model.publishedVersionId || model.draftVersionId)
              .map((model) => (
                <option key={model.id} value={model.publishedVersionId ?? model.draftVersionId ?? ''}>
                  {model.name}
                </option>
              ))}
          </select>
        </label>
        <label className={styles.filterControl}>
          Агент для рекомендаций
          <input
            className={styles.input}
            value={agentName}
            onChange={(event) => setAgentName(event.target.value)}
            placeholder="agent-name"
          />
        </label>
        <label className={styles.filterControl}>
          Вердикт
          <select className={styles.select} value={verdict} onChange={(event) => { setVerdict(event.target.value); setOffset(0); }}>
            <option value="">Все</option>
            <option value="pass">Пройдено</option>
            <option value="warn">Предупреждение</option>
            <option value="fail">Провалено</option>
            <option value="blocked">Заблокировано</option>
          </select>
        </label>
        <label className={styles.filterControl}>
          Уровень
          <select className={styles.select} value={agentLevel} onChange={(event) => { setAgentLevel(event.target.value); setOffset(0); }}>
            <option value="">Все</option>
            <option value="L6">L6</option>
            <option value="L5">L5</option>
            <option value="L4">L4</option>
            <option value="L3">L3</option>
            <option value="L2">L2</option>
          </select>
        </label>
        <label className={styles.filterControl}>
          Лимит
          <input
            className={styles.input}
            type="number"
            min={1}
            max={200}
            value={limit}
            onChange={(event) => {
              const nextLimit = Number(event.target.value);
              setLimit(Number.isFinite(nextLimit) ? Math.min(200, Math.max(1, nextLimit)) : 50);
              setOffset(0);
            }}
          />
        </label>
      </FilterBar>

      <AgentEvaluationWorkspace
        overview={overviewQuery.data}
        recommendations={recommendationsQuery.data ?? []}
        isLoading={overviewQuery.isLoading}
        errorMessage={overviewQuery.error instanceof Error ? overviewQuery.error.message : null}
        onPageChange={setOffset}
        onRecommendationStatusChange={(recommendation, status) =>
          recommendationStatusMutation.mutate({ recommendationId: recommendation.id, status })
        }
      />
    </AgentOpsGovernanceTemplate>
  );
};
