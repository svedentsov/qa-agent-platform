import React, { useEffect, useMemo } from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useUserStore } from '../../state/useUserStore';
import {
  canUseAdminControlPlane,
  PERMISSIONS,
} from '../iam/permissions/permissionSelectors';
import { PushEvaluatorLibraryWorkspace } from './PushEvaluatorLibraryWorkspace';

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

  useEffect(() => {
    if (legacyTemplateRoute || params.has('scope')) {
      const next = new URLSearchParams();
      if (projectId) next.set('projectId', projectId);
      const evaluatorCode = params.get('peek');
      const versionId = params.get('evaluatorVersionId');
      if (evaluatorCode) next.set('peek', evaluatorCode);
      if (versionId) next.set('evaluatorVersionId', versionId);
      replace(`/ai-agent-testing/push-quality/evaluators?${next}`);
    }
  }, [legacyTemplateRoute, params, projectId, replace]);

  return (
    <PushEvaluatorLibraryWorkspace
      canManageGlobalCatalog={canManageTemplates}
    />
  );
};

export default PushEvaluatorLibraryPage;
