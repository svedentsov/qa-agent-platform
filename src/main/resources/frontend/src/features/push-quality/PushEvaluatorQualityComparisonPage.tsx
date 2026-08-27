import React, { useEffect, useMemo } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import { PushEvaluatorDetailPage } from './PushEvaluatorDetailPage';
import {
  createPushEvaluatorQualityClient,
} from './pushEvaluatorQualityRuntime';
import { PushEvaluatorQualityComparisonWorkspace } from './PushEvaluatorQualityComparisonWorkspace';
import { usePushEvaluatorQualityRuntime } from './usePushEvaluatorQualityRuntime';
import { PushPageState } from './PushQualityPlatformUi';

export interface PushEvaluatorQualityComparisonPageProps {
  evaluatorCode: string;
  comparisonId: string;
}

export const PushEvaluatorQualityComparisonPage: React.FC<
PushEvaluatorQualityComparisonPageProps
> = ({ comparisonId, evaluatorCode }) => {
  const { replace, search } = useRouter();
  const user = useUserStore(state => state.user);
  const { runtime, isResolving } = usePushEvaluatorQualityRuntime(user, search);
  const client = useMemo(
    () => createPushEvaluatorQualityClient(runtime),
    [runtime.fixtureMode, runtime.fixtureScenario],
  );

  useEffect(() => {
    if (isResolving || runtime.earlyUiEnabled) return;
    replace(
      `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(evaluatorCode)}${search}`,
    );
  }, [evaluatorCode, isResolving, replace, runtime.earlyUiEnabled, search]);

  if (isResolving) {
    return <PushPageState kind="loading" title="Проверяем доступ к сравнению" />;
  }

  if (!runtime.earlyUiEnabled) {
    return <PushEvaluatorDetailPage evaluatorCode={evaluatorCode} />;
  }

  return (
    <PushEvaluatorQualityComparisonWorkspace
      evaluatorCode={evaluatorCode}
      comparisonId={comparisonId}
      runtime={runtime}
      client={client}
    />
  );
};

export default PushEvaluatorQualityComparisonPage;
