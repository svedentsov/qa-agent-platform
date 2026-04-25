import React, { useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { useMutation } from '@tanstack/react-query';
import { RotateCw } from 'lucide-react';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { FilterBar } from '../components/molecules/FilterBar';
import { SourceHealthWorkspace } from '../components/organisms/SourceHealthWorkspace';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { useSourceHealth } from '../hooks/useAgentOpsGovernanceQueries';
import styles from '../styles/AgentOpsGovernance.module.css';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const SOURCE_ID_ERROR = 'UUID источника должен быть в формате 00000000-0000-0000-0000-000000000000';
const MIN_LIMIT = 1;
const MAX_LIMIT = 100;

export const SourceHealthPage: React.FC = () => {
  const [sourceId, setSourceId] = useState('');
  const [openOnly, setOpenOnly] = useState(true);
  const [limit, setLimit] = useState(25);
  const normalizedSourceId = sourceId.trim();
  const isSourceIdValid = normalizedSourceId === '' || UUID_PATTERN.test(normalizedSourceId);
  const normalizedLimit = Math.min(MAX_LIMIT, Math.max(MIN_LIMIT, Number.isFinite(limit) ? limit : 25));
  const query = useMemo(
    () => ({
      sourceId: isSourceIdValid && normalizedSourceId ? normalizedSourceId : undefined,
      openOnly,
      limit: normalizedLimit,
    }),
    [isSourceIdValid, normalizedLimit, normalizedSourceId, openOnly]
  );
  const sourceHealthQuery = useSourceHealth(query);
  const recalculateMutation = useMutation({
    mutationFn: agentOpsGovernanceApi.recalculateSourceHealth,
    onSuccess: async (count) => {
      toast.success(`Пересчитано источников: ${count}`);
      await sourceHealthQuery.refetch();
    },
  });
  const errorMessage = sourceHealthQuery.error instanceof Error ? sourceHealthQuery.error.message : null;

  return (
    <AgentOpsGovernanceTemplate
      title="Здоровье источников"
      subtitle="Качество сигналов, свежесть, полнота и события, влияющие на достоверность оценок."
      toolbar={
        <div className={styles.toolbar}>
          <button
            type="button"
            className={styles.secondaryButton}
            onClick={() => recalculateMutation.mutate()}
            disabled={recalculateMutation.isPending}
          >
            <RotateCw size={16} />
            Пересчитать
          </button>
        </div>
      }
    >
      <FilterBar isRefreshing={sourceHealthQuery.isFetching} onRefresh={() => void sourceHealthQuery.refetch()}>
        <label className={styles.filterControl}>
          UUID источника
          <input
            className={`${styles.input} ${!isSourceIdValid ? styles.inputInvalid : ''}`}
            value={sourceId}
            onChange={(event) => setSourceId(event.target.value)}
            placeholder="опционально"
            aria-invalid={!isSourceIdValid}
          />
          {!isSourceIdValid ? <span className={styles.fieldHintError}>{SOURCE_ID_ERROR}</span> : null}
        </label>
        <label className={styles.filterControl}>
          События
          <select className={styles.select} value={openOnly ? 'open' : 'all'} onChange={(event) => setOpenOnly(event.target.value === 'open')}>
            <option value="open">Только открытые</option>
            <option value="all">Все события</option>
          </select>
        </label>
        <label className={styles.filterControl}>
          Лимит
          <input
            className={styles.input}
            type="number"
            min={MIN_LIMIT}
            max={MAX_LIMIT}
            value={limit}
            onChange={(event) => setLimit(Math.min(MAX_LIMIT, Math.max(MIN_LIMIT, Number(event.target.value) || MIN_LIMIT)))}
          />
        </label>
      </FilterBar>

      <SourceHealthWorkspace data={sourceHealthQuery.data} isLoading={sourceHealthQuery.isLoading} errorMessage={errorMessage} />
    </AgentOpsGovernanceTemplate>
  );
};
