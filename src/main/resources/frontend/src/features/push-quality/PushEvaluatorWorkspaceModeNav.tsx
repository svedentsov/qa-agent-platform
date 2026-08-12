export type PushEvaluatorWorkspaceScope = 'project' | 'templates';

export const pushEvaluatorWorkspaceHref = (
  scope: PushEvaluatorWorkspaceScope,
  projectId: string,
  selection?: { evaluatorCode?: string; templateVersionId?: string },
): string => {
  const search = new URLSearchParams();
  if (projectId) search.set('projectId', projectId);
  if (scope === 'templates') search.set('scope', 'templates');
  if (selection?.evaluatorCode) search.set('peek', selection.evaluatorCode);
  if (scope === 'templates' && selection?.templateVersionId) {
    search.set('templateVersionId', selection.templateVersionId);
  }
  const suffix = search.toString();
  return `/ai-agent-testing/push-quality/evaluators${suffix ? `?${suffix}` : ''}`;
};
