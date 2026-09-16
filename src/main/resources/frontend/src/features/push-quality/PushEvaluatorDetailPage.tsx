import React, { useMemo } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorDetailWorkspace } from './PushEvaluatorDetailWorkspace';
import { PushEvaluatorStandaloneWorkspace } from './PushEvaluatorStandaloneWorkspace';
import {
  createPushEvaluatorQualityClient,
} from './pushEvaluatorQualityRuntime';
import { usePushEvaluatorQualityRuntime } from './usePushEvaluatorQualityRuntime';

export interface PushEvaluatorDetailPageProps {
  evaluatorCode: string;
}

export const PushEvaluatorDetailPage: React.FC<PushEvaluatorDetailPageProps> = ({
  evaluatorCode,
}) => {
  const { search } = useRouter();
  const user = useUserStore(state => state.user);
  const { runtime, isResolving } = usePushEvaluatorQualityRuntime(user, search);
  const client = useMemo(
    () => createPushEvaluatorQualityClient(runtime),
    [runtime.fixtureMode, runtime.fixtureScenario],
  );
  // Preserve the existing isolated quality fixtures. Real definition routes do
  // not depend on the rollout flag of the quality read model.
  if (runtime.fixtureMode || (!new URLSearchParams(search).has('tab') && runtime.earlyUiEnabled)) return (
    <PushEvaluatorDetailWorkspace
      evaluatorCode={evaluatorCode}
      runtime={runtime}
      client={client}
    />
  );
  return <PushEvaluatorStandaloneWorkspace evaluatorCode={evaluatorCode}
    runtime={runtime} client={client} isResolvingQuality={isResolving} />;
};

export default PushEvaluatorDetailPage;
