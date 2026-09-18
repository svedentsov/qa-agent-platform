import React from 'react';
import type { PushProjectOption } from './types';
import { PushEvaluationHistoryTable } from './PushEvaluationHistoryTable';
import { usePushEvaluationHistoryResources } from './usePushEvaluationHistoryResources';

type Props = {
  projectId: string;
  allProjects?: boolean;
  projects?: readonly PushProjectOption[];
  projectsLoading?: boolean;
  onOpen: (runId: string, projectId?: string) => void;
  onOpenScore: (runId: string, projectId?: string) => void;
};

export const PushEvaluationHistory: React.FC<Props> = ({
  projectId,
  allProjects = false,
  projects = [],
  projectsLoading = false,
  onOpen,
  onOpenScore,
}) => {
  const resources = usePushEvaluationHistoryResources({
    projectId,
    allProjects,
    projects,
    projectsLoading,
  });

  return (
    <PushEvaluationHistoryTable
      projectId={projectId}
      allProjects={allProjects}
      projects={projects}
      projectsLoading={projectsLoading}
      onOpen={onOpen}
      onOpenScore={onOpenScore}
      resources={resources}
    />
  );
};
