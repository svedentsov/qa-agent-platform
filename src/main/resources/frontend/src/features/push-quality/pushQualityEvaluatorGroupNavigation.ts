export const PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT =
  'push-quality:evaluator-group-navigation';

export type PushEvaluatorGroupNavigationDetail = {
  runId: string;
  groupCode: string | null;
};

export const requestPushEvaluatorGroupNavigation = (
  detail: PushEvaluatorGroupNavigationDetail,
): void => {
  if (typeof window === 'undefined') return;
  window.dispatchEvent(new CustomEvent<PushEvaluatorGroupNavigationDetail>(
    PUSH_EVALUATOR_GROUP_NAVIGATION_EVENT,
    { detail },
  ));
};
