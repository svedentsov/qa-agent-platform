import React, { useEffect, useMemo } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import { PushQualityAnnotationBatchesWorkspace } from './PushQualityAnnotationBatchesWorkspace';
import { PushPageState } from './PushQualityPlatformUi';
import { createPushEvaluatorQualityClient } from './pushEvaluatorQualityRuntime';
import { usePushEvaluatorQualityRuntime } from './usePushEvaluatorQualityRuntime';

export const PushQualityAnnotationBatchesPage: React.FC = () => {
  const { replace, search } = useRouter();
  const user = useUserStore(state => state.user);
  const { runtime, isResolving } = usePushEvaluatorQualityRuntime(user, search);
  const client = useMemo(
    () => createPushEvaluatorQualityClient(runtime),
    [runtime.fixtureMode, runtime.fixtureScenario],
  );

  useEffect(() => {
    if (isResolving || runtime.earlyUiEnabled) return;
    replace(`/ai-agent-testing/push-quality/datasets${search}`);
  }, [isResolving, replace, runtime.earlyUiEnabled, search]);

  if (isResolving) {
    return <PushPageState kind="loading" title="Проверяем доступ к разметке" />;
  }
  if (!runtime.earlyUiEnabled) return null;

  return <PushQualityAnnotationBatchesWorkspace runtime={runtime} client={client} />;
};

export default PushQualityAnnotationBatchesPage;
