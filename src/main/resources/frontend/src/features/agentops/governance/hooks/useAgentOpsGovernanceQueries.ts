import { useQuery } from '@tanstack/react-query';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import {
  AgentEvaluationQuery,
  MetricCatalogQuery,
  MetricRelationsQuery,
  MetricsHubQuery,
  RecommendationQuery,
  RawSignalRegistryQuery,
  SignalMetricMappingQuery,
  SourceHealthQuery,
  SupportQualityQuery,
} from '../types';

export const useMetricCatalog = () =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-catalog'],
    queryFn: async () => {
      const [groups, metrics] = await Promise.all([
        agentOpsGovernanceApi.getMetricGroups(),
        agentOpsGovernanceApi.getMetricDefinitions(),
      ]);
      return { groups, metrics };
    },
  });

export const useMetricCatalogSearch = (query: MetricCatalogQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-catalog-search', query],
    queryFn: () => agentOpsGovernanceApi.searchMetricCatalog(query),
  });

export const useMetricDetail = (metricId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-detail', metricId],
    queryFn: () => agentOpsGovernanceApi.getMetricDetail(metricId as string),
    enabled: Boolean(metricId),
  });

export const useRawSignalRegistry = (query: RawSignalRegistryQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'raw-signals', query],
    queryFn: () => agentOpsGovernanceApi.getRawSignals(query),
  });

export const useRawSignalDetail = (signalId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'raw-signal-detail', signalId],
    queryFn: () => agentOpsGovernanceApi.getRawSignalDetail(signalId as string),
    enabled: Boolean(signalId),
  });

export const useRawSignalFilters = () =>
  useQuery({
    queryKey: ['agentops', 'governance', 'raw-signal-filters'],
    queryFn: () => agentOpsGovernanceApi.getRawSignalFilters(),
  });

export const useEvaluationModels = (projectId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-models', projectId ?? 'global'],
    queryFn: () => agentOpsGovernanceApi.getEvaluationModels(projectId),
  });

export const useEvaluationModelVersions = (modelId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-model-versions', modelId],
    queryFn: () => agentOpsGovernanceApi.getEvaluationModelVersions(modelId as string),
    enabled: Boolean(modelId),
    placeholderData: undefined,
  });

export const useEvaluationModelRules = (modelVersionId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-model-rules', modelVersionId],
    queryFn: () => agentOpsGovernanceApi.getEvaluationModelRules(modelVersionId as string),
    enabled: Boolean(modelVersionId),
    placeholderData: undefined,
  });

export const useEvaluationModelConfiguration = (modelVersionId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-model-configuration', modelVersionId],
    queryFn: () => agentOpsGovernanceApi.getEvaluationModelConfiguration(modelVersionId as string),
    enabled: Boolean(modelVersionId),
    placeholderData: undefined,
  });

export const useEvaluationModelHistory = (modelVersionId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'evaluation-model-history', modelVersionId],
    queryFn: () => agentOpsGovernanceApi.getEvaluationModelHistory(modelVersionId as string),
    enabled: Boolean(modelVersionId),
    placeholderData: undefined,
  });

export const useMetricsHub = (query: MetricsHubQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metrics-hub', query],
    queryFn: () => agentOpsGovernanceApi.getMetricsHub(query),
  });

export const useMetricRelations = (query: MetricRelationsQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-relations', query],
    queryFn: () => agentOpsGovernanceApi.getMetricRelations(query),
  });

export const useSignalMetricMappings = (query: SignalMetricMappingQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-metric-mappings', query],
    queryFn: () => agentOpsGovernanceApi.getSignalMetricMappings(query),
  });

export const useSignalMetricMappingFilters = (modelVersionId?: string) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'signal-metric-mapping-filters', modelVersionId ?? 'default'],
    queryFn: () => agentOpsGovernanceApi.getSignalMetricMappingFilters(modelVersionId),
  });

export const useSupportQuality = (query: SupportQualityQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'support-quality', query],
    queryFn: () => agentOpsGovernanceApi.getSupportQuality(query),
  });

export const useMetricLibraryTemplates = () =>
  useQuery({
    queryKey: ['agentops', 'governance', 'metric-library-templates'],
    queryFn: () => agentOpsGovernanceApi.getMetricLibraryTemplates(),
  });

export const useAgentEvaluationOverview = (query: AgentEvaluationQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'agent-evaluation-overview', query],
    queryFn: () => agentOpsGovernanceApi.getAgentEvaluationOverview(query),
  });

export const useSourceHealth = (query: SourceHealthQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'source-health', query],
    queryFn: () => agentOpsGovernanceApi.getSourceHealth(query),
  });

export const useAgentOpsRecommendations = (query: RecommendationQuery) =>
  useQuery({
    queryKey: ['agentops', 'governance', 'recommendations', query],
    queryFn: () => agentOpsGovernanceApi.getRecommendations(query),
  });
