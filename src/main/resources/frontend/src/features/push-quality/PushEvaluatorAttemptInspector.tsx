import React from 'react';
import type { AttemptResultContext } from './pushEvaluatorAttemptResult';
import { PushEvaluatorAttemptResultInspector } from './PushEvaluatorAttemptResultInspector';
import { PushEvaluatorAttemptExchangeInspector } from './PushEvaluatorAttemptExchangeInspector';
import { PushGoldenExecutionIntake } from './PushGoldenExecutionIntake';

/** Both origins use the same result-first inspector and explicit trace permission boundary. */
export function PushEvaluatorAttemptInspector({ context, authScope, enabled, source = 'PROFILE', taskType, subjectCount }: {
  context: AttemptResultContext; authScope: string[]; enabled: boolean;
  source?: 'PROFILE' | 'EVALUATOR_TEST'; taskType: string; subjectCount: number;
}) {
  return <>
    <PushEvaluatorAttemptResultInspector context={context} authScope={authScope} enabled={enabled} source={source} />
    <PushEvaluatorAttemptExchangeInspector context={{ ...context, source, taskType, subjectCount }} authScope={authScope} enabled={enabled} />
    <PushGoldenExecutionIntake context={{ projectId: context.projectId, evaluatorCode: context.evaluatorCode,
      evaluatorVersionId: context.evaluatorVersionId, runId: context.runId, attemptId: context.attemptId,
      memberId: context.subject.itemRef, source }} authScope={authScope} enabled={enabled && context.subject.sourceState === 'AVAILABLE'} />
  </>;
}
