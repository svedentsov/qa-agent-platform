import React, { useEffect, useMemo } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import {
  createPushEvaluatorQualityClient,
} from './pushEvaluatorQualityRuntime';
import { PushQualityAnnotationWorkspace } from './PushQualityAnnotationWorkspace';
import { usePushEvaluatorQualityRuntime } from './usePushEvaluatorQualityRuntime';
import { PushPageState } from './PushQualityPlatformUi';

export interface PushQualityAnnotationPageProps {
  batchId: string;
}

export const PushQualityAnnotationPage: React.FC<
PushQualityAnnotationPageProps
> = ({ batchId }) => {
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

  return (
    <PushQualityAnnotationWorkspace
      batchId={batchId}
      runtime={runtime}
      client={client}
    />
  );
};

export default PushQualityAnnotationPage;
