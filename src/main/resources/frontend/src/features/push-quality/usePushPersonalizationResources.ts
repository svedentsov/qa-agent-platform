import { useQuery } from '@tanstack/react-query';
import {
  getPushBanditReadiness,
  getPushIncrementalLift,
  getPushPersonalizationExperiment,
  getPushPersonalizationShuffleTest,
  listPushEvaluationProjects,
  listPushPersonalizationActions,
  listPushPersonalizationExperiments,
  listPushUserContexts,
} from './api';
import {
  pushIdentityQuery,
  pushQualityKeys,
} from './pushQualityQueryKeys';

export const usePushPersonalizationResources = (
  projectId: string,
  experimentId: string,
) => {
  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });
  const contexts = useQuery({
    queryKey: pushQualityKeys.personalizationContexts(projectId),
    queryFn: () => listPushUserContexts(projectId),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const actions = useQuery({
    queryKey: pushQualityKeys.personalizationActions(projectId),
    queryFn: () => listPushPersonalizationActions(projectId),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const experiments = useQuery({
    queryKey: pushQualityKeys.personalizationExperiments(projectId),
    queryFn: () => listPushPersonalizationExperiments(projectId),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const selectedExperiment = experiments.data?.find(
    (item) => item.id === experimentId,
  );
  const selectedExperimentDetails = useQuery({
    queryKey: pushQualityKeys.personalizationExperiment(
      projectId,
      experimentId,
    ),
    queryFn: () => getPushPersonalizationExperiment(
      projectId,
      experimentId,
    ),
    enabled: Boolean(projectId && experimentId),
    ...pushIdentityQuery,
  });
  const readiness = useQuery({
    queryKey: pushQualityKeys.banditReadiness(projectId, experimentId),
    queryFn: () => getPushBanditReadiness(projectId, experimentId),
    enabled: Boolean(projectId && experimentId),
    ...pushIdentityQuery,
  });
  const shuffle = useQuery({
    queryKey: pushQualityKeys.shuffleTest(projectId, experimentId),
    queryFn: () => getPushPersonalizationShuffleTest(
      projectId,
      experimentId,
    ),
    enabled: Boolean(projectId && experimentId),
    ...pushIdentityQuery,
  });
  const lift = useQuery({
    queryKey: pushQualityKeys.incrementalLift(
      projectId,
      experimentId,
      selectedExperiment?.primaryOutcome,
    ),
    queryFn: () => getPushIncrementalLift(
      projectId,
      experimentId,
      selectedExperiment?.primaryOutcome ?? 'CONVERSION',
    ),
    enabled: Boolean(projectId && experimentId && selectedExperiment),
    ...pushIdentityQuery,
  });

  return {
    actions,
    contexts,
    experiments,
    lift,
    projects,
    readiness,
    selectedExperiment,
    selectedExperimentDetails,
    shuffle,
  };
};
