import React, { useEffect, useMemo } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorDetailWorkspace } from './PushEvaluatorDetailWorkspace';
import { PushEvaluatorLibraryPage } from './PushEvaluatorLibraryPage';
import {
  createPushEvaluatorQualityClient,
} from './pushEvaluatorQualityRuntime';
import { usePushEvaluatorQualityRuntime } from './usePushEvaluatorQualityRuntime';
import { PushPageState } from './PushQualityPlatformUi';

export interface PushEvaluatorDetailPageProps {
  evaluatorCode: string;
}

export const PushEvaluatorDetailPage: React.FC<PushEvaluatorDetailPageProps> = ({
  evaluatorCode,
}) => {
  const { replace, search } = useRouter();
  const user = useUserStore(state => state.user);
  const { runtime, isResolving } = usePushEvaluatorQualityRuntime(user, search);
  const client = useMemo(
    () => createPushEvaluatorQualityClient(runtime),
    [runtime.fixtureMode, runtime.fixtureScenario],
  );
  const target = useMemo(() => {
    const parameters = new URLSearchParams(search);
    parameters.set('peek', evaluatorCode);
    return `/ai-agent-testing/push-quality/evaluators?${parameters}`;
  }, [evaluatorCode, search]);

  useEffect(() => {
    if (!isResolving && !runtime.earlyUiEnabled) replace(target);
  }, [isResolving, replace, runtime.earlyUiEnabled, target]);

  if (isResolving) {
    return <PushPageState kind="loading" title="Проверяем доступ к динамике проверки" />;
  }

  if (!runtime.earlyUiEnabled) return <PushEvaluatorLibraryPage />;

  return (
    <PushEvaluatorDetailWorkspace
      evaluatorCode={evaluatorCode}
      runtime={runtime}
      client={client}
    />
  );
};

export default PushEvaluatorDetailPage;
