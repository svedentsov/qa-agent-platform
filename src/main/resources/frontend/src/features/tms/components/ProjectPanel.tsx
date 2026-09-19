import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
  ProjectFormModal,
  toCreateProjectRequest,
  toPatchProjectRequest,
} from '../../projects/components/ProjectFormModal';
import { useProjectCommands } from '../../projects/hooks/useProjectCommands';
import type { Project as CatalogProject, ProjectFormData } from '../../projects/projectTypes';
import { getProjectApiError, type ProjectApiErrorInfo } from '../../projects/projectApi';
import { TestCaseProject } from '../types';

interface ProjectPanelProps {
  isOpen: boolean;
  onClose: () => void;
  mode: 'create' | 'edit';
  project?: TestCaseProject | null;
}

const toCatalogProject = (project: TestCaseProject): CatalogProject => ({
  id: project.id,
  name: project.name,
  description: project.description ?? null,
  confluenceUrl: project.confluenceUrl ?? null,
  jiraProjectKey: project.jiraProjectKey ?? null,
  status: project.status,
  createdBy: project.createdBy,
  createdAt: project.createdAt,
  updatedAt: project.updatedAt,
  totalTestCases: project.totalTestCases,
  activeTestCases: project.activeTestCases,
  draftTestCases: project.draftTestCases,
  capabilities: {
    view: true,
    edit: true,
    archive: true,
    restore: true,
    delete: false,
  },
});

/**
 * TMS keeps its historical modal entry point, but delegates the form and
 * mutations to the canonical project catalog contract.
 */
export const ProjectPanel: React.FC<ProjectPanelProps> = ({
  isOpen,
  onClose,
  mode,
  project = null,
}) => {
  const commands = useProjectCommands();
  const [submitError, setSubmitError] = useState<ProjectApiErrorInfo | null>(null);
  const catalogProject = useMemo(
    () => (project ? toCatalogProject(project) : null),
    [project],
  );

  useEffect(() => {
    if (isOpen) setSubmitError(null);
  }, [isOpen, mode, project?.id]);

  const handleSubmit = (form: ProjectFormData, initialForm: ProjectFormData) => {
    setSubmitError(null);

    if (mode === 'create') {
      commands.create.mutate(toCreateProjectRequest(form), {
        onSuccess: () => {
          toast.success('Проект создан');
          onClose();
        },
        onError: (error) => setSubmitError(getProjectApiError(error)),
      });
      return;
    }

    if (!catalogProject) return;
    const patch = toPatchProjectRequest(initialForm, form, catalogProject.updatedAt);
    if (Object.keys(patch).length === 1) {
      onClose();
      return;
    }

    commands.patch.mutate(
      { id: catalogProject.id, data: patch },
      {
        onSuccess: () => {
          toast.success('Проект обновлён');
          onClose();
        },
        onError: (error) => setSubmitError(getProjectApiError(error)),
      },
    );
  };

  return (
    <ProjectFormModal
      isOpen={isOpen}
      mode={mode}
      project={catalogProject}
      isSubmitting={commands.create.isPending || commands.patch.isPending}
      error={submitError}
      onClose={onClose}
      onSubmit={handleSubmit}
    />
  );
};
