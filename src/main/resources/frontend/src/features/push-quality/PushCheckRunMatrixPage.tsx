import React, { useLayoutEffect, useMemo } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import { PushCheckRunMatrixWorkspace } from './PushCheckRunMatrixWorkspace';
import { PushEvaluatorQualityMatrixWorkspace } from './PushEvaluatorQualityMatrixWorkspace';
import {
  createPushEvaluatorQualityClient,
} from './pushEvaluatorQualityRuntime';
import { usePushEvaluatorQualityRuntime } from './usePushEvaluatorQualityRuntime';
import { PushPageState } from './PushQualityPlatformUi';

const DESIGN_CONTRACT = `
THESIS: Make the evaluator-by-run matrix the workspace itself, refusing a dashboard of equal summary cards that hides individual checks.
OWN-WORLD: The incumbent operational dispatch room: paper-white and graphite planes, compact system type, ruled data geometry, and semantic color used only for quality state.
STORY: Choose a comparable run window, narrow the evaluator hierarchy, scan all cells, select one anomaly, inspect its exact coverage and affected rows, then open the source audit or evaluator.
FIRST VIEWPORT: A compact KPI and filter ledger sits above a full-height three-part field: hierarchy at left, locally scrolling 82-by-run matrix in the center, and a docked selected-cell rail at right.
FORM: User-pinned fullscreen check-by-run matrix, key user-pinned-fullscreen-check-run-matrix.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

export const PushCheckRunMatrixPage: React.FC = () => {
  const { search } = useRouter();
  const user = useUserStore(state => state.user);
  const { runtime, isResolving } = usePushEvaluatorQualityRuntime(user, search);
  const client = useMemo(
    () => createPushEvaluatorQualityClient(runtime),
    [runtime.fixtureMode, runtime.fixtureScenario],
  );

  useLayoutEffect(() => {
    const marker = document.createComment(DESIGN_CONTRACT);
    document.body.insertBefore(marker, document.body.firstChild);
    return () => marker.remove();
  }, []);

  if (isResolving) {
    return <PushPageState kind="loading" title="Проверяем доступ к динамике проверок" />;
  }

  return runtime.earlyUiEnabled
    ? <PushEvaluatorQualityMatrixWorkspace runtime={runtime} client={client} />
    : <PushCheckRunMatrixWorkspace />;
};

export default PushCheckRunMatrixPage;
