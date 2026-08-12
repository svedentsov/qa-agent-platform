import React, { useEffect, useMemo } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import {
  canUseAdminControlPlane,
  PERMISSIONS,
} from '../iam/permissions/permissionSelectors';
import { PushEvaluatorLibraryWorkspace } from './PushEvaluatorLibraryWorkspace';
import { pushEvaluatorWorkspaceHref } from './PushEvaluatorWorkspaceModeNav';

export const PushEvaluatorLibraryPage: React.FC = () => {
  const { pathname, replace, search } = useRouter();
  const user = useUserStore(state => state.user);
  const canManageTemplates = canUseAdminControlPlane(
    user,
    PERMISSIONS.PUSH_QUALITY_PROMPT_EDIT,
  );
  const params = useMemo(() => new URLSearchParams(search), [search]);
  const projectId = params.get('projectId') ?? '';
  const legacyTemplateRoute = pathname === '/ai-agent-testing/push-quality/templates';
  const templatesRequested = legacyTemplateRoute || params.get('scope') === 'templates';

  useEffect(() => {
    if (legacyTemplateRoute && canManageTemplates) {
      replace(pushEvaluatorWorkspaceHref('templates', projectId, {
        evaluatorCode: params.get('peek') ?? undefined,
        templateVersionId: params.get('templateVersionId') ?? undefined,
      }));
      return;
    }
    if (templatesRequested && !canManageTemplates) {
      replace(pushEvaluatorWorkspaceHref('project', projectId));
    }
  }, [canManageTemplates, legacyTemplateRoute, projectId, replace, templatesRequested]);

  return <PushEvaluatorLibraryWorkspace showTemplateMode={canManageTemplates} />;
};

export default PushEvaluatorLibraryPage;
