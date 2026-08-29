import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import { useMutation } from '@tanstack/react-query';
import { RotateCw } from 'lucide-react';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { FilterBar } from '../components/molecules/FilterBar';
import { SourceHealthWorkspace } from '../components/organisms/SourceHealthWorkspace';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { useDomainProfilesWorkspace, useSourceHealth } from '../hooks/useAgentOpsGovernanceQueries';
import { formatDomainLabel, formatEnvironmentLabel, formatRiskLabel, formatSourceLabel } from '../sourceHealthLabels';
import { canonicalDomainCode, displayDomainName } from '../utils/metricDomains';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Checkbox, Input, Label, Select } from '../components/GovernanceControls';

const MIN_LIMIT = 50;
const MAX_LIMIT = 100;

const toIsoDateTime = (value: string): string | undefined => {
  if (!value) {
    return undefined;
  }
  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime()) ? undefined : parsed.toISOString();
};

const normalizedOption = (value: string): string | undefined => (value && value !== 'all' ? value : undefined);

export const SourceHealthPage: React.FC = () => {
  const [sourceId, setSourceId] = useState('');
  const [environment, setEnvironment] = useState('all');
  const [domain, setDomain] = useState('all');
  const [riskLevel, setRiskLevel] = useState('all');
  const [problemOnly, setProblemOnly] = useState(false);
  const [openOnly, setOpenOnly] = useState(true);
  const [periodStart, setPeriodStart] = useState('');
  const [periodEnd, setPeriodEnd] = useState('');
  const [limit, setLimit] = useState(50);
  const normalizedLimit = Math.min(MAX_LIMIT, Math.max(MIN_LIMIT, Number.isFinite(limit) ? limit : 50));
  const query = useMemo(
    () => ({
      sourceId: sourceId || undefined,
      openOnly,
      limit: normalizedLimit,
      environment: normalizedOption(environment),
      periodStart: toIsoDateTime(periodStart),
      periodEnd: toIsoDateTime(periodEnd),
      domain: normalizedOption(canonicalDomainCode(domain)),
      riskLevel: normalizedOption(riskLevel),
      problemOnly,
    }),
    [domain, environment, limit, normalizedLimit, openOnly, periodEnd, periodStart, problemOnly, riskLevel, sourceId]
  );
  const sourceHealthQuery = useSourceHealth(query);
  const domainProfilesQuery = useDomainProfilesWorkspace();
  const filters = sourceHealthQuery.data?.filters;
  const domainLabelByCode = useMemo(() => {
    const labels = new Map<string, string>();
    (domainProfilesQuery.data?.domains ?? []).forEach((item) => {
      const code = canonicalDomainCode(item.code);
      if (code) {
        labels.set(code, displayDomainName(code, item.name));
      }
    });
    return labels;
  }, [domainProfilesQuery.data?.domains]);
  const domainOptions = useMemo(() => {
    return Array.from(domainLabelByCode, ([code, label]) => ({ code, label })).sort((left, right) =>
      left.label.localeCompare(right.label, 'ru')
    );
  }, [domainLabelByCode]);
  const hasDomainProfiles = Boolean(domainProfilesQuery.data);
  useEffect(() => {
    if (domain === 'all' || !hasDomainProfiles) {
      return;
    }
    if (!domainLabelByCode.has(canonicalDomainCode(domain))) {
      setDomain('all');
    }
  }, [domain, domainLabelByCode, hasDomainProfiles]);
  const formatDomain = (value: string): string => {
    const code = canonicalDomainCode(value);
    return domainLabelByCode.get(code) ?? (value.trim() || formatDomainLabel(value));
  };
  const isKnownDomain = (value: string): boolean =>
    !hasDomainProfiles || domainLabelByCode.has(canonicalDomainCode(value));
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
          <Button
            type="button"
            className={styles.secondaryButton}
            onClick={() => recalculateMutation.mutate()}
            disabled={recalculateMutation.isPending}
          >
            <RotateCw size={16} />
            Пересчитать
          </Button>
        </div>
      }
    >
      <FilterBar isRefreshing={sourceHealthQuery.isFetching} onRefresh={() => void sourceHealthQuery.refetch()}>
        <Label className={styles.filterControl}>
          Окружение
          <Select value={environment} onChange={(event) => setEnvironment(event.target.value)}>
            {(filters?.environments?.length ? filters.environments : ['all']).map((item) => (
              <option key={item} value={item}>
                {formatEnvironmentLabel(item)}
              </option>
            ))}
          </Select>
        </Label>
        <Label className={styles.filterControl}>
          Источник
          <Select value={sourceId} onChange={(event) => setSourceId(event.target.value)}>
            <option value="">Все источники</option>
            {(filters?.sources ?? []).map((source) => (
              <option key={source.sourceId} value={source.sourceId}>
                {formatSourceLabel(source.code, source.name)}
              </option>
            ))}
          </Select>
        </Label>
        <Label className={styles.filterControl}>
          Домен
          <Select value={domain} onChange={(event) => setDomain(event.target.value)}>
            <option value="all">Все домены</option>
            {domainOptions.map((item) => (
              <option key={item.code} value={item.code}>
                {item.label}
              </option>
            ))}
          </Select>
        </Label>
        <Label className={styles.filterControl}>
          Риск
          <Select value={riskLevel} onChange={(event) => setRiskLevel(event.target.value)}>
            {(filters?.riskLevels?.length ? filters.riskLevels : ['all']).map((item) => (
              <option key={item} value={item}>
                {formatRiskLabel(item)}
              </option>
            ))}
          </Select>
        </Label>
        <Label className={styles.filterControl}>
          Начало периода
          <Input className={styles.input} type="datetime-local" value={periodStart} onChange={(event) => setPeriodStart(event.target.value)} />
        </Label>
        <Label className={styles.filterControl}>
          Конец периода
          <Input className={styles.input} type="datetime-local" value={periodEnd} onChange={(event) => setPeriodEnd(event.target.value)} />
        </Label>
        <Label className={styles.filterControl}>
          События
          <Select value={openOnly ? 'open' : 'all'} onChange={(event) => setOpenOnly(event.target.value === 'open')}>
            <option value="open">Только открытые</option>
            <option value="all">Все события</option>
          </Select>
        </Label>
        <Label className={styles.filterControl}>
          Лимит
          <Input
            className={styles.input}
            type="number"
            min={MIN_LIMIT}
            max={MAX_LIMIT}
            value={String(limit)}
            onChange={(event) => setLimit(Math.min(MAX_LIMIT, Math.max(MIN_LIMIT, Number(event.target.value) || MIN_LIMIT)))}
          />
        </Label>
        <Label className={styles.toggleLabel}>
          <Checkbox  checked={problemOnly} onChange={(event) => setProblemOnly(event.target.checked)} />
          Только с проблемами
        </Label>
      </FilterBar>

      <SourceHealthWorkspace
        data={sourceHealthQuery.data}
        isLoading={sourceHealthQuery.isLoading}
        errorMessage={errorMessage}
        selectedSourceId={sourceId || sourceHealthQuery.data?.summary?.selectedSourceId || null}
        onSelectSource={setSourceId}
        formatDomain={formatDomain}
        isKnownDomain={isKnownDomain}
      />
    </AgentOpsGovernanceTemplate>
  );
};
