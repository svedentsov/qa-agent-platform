import React, { useEffect, useState } from 'react';
import toast from 'react-hot-toast';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Button, Checkbox, Field, Input, Select } from '../components/GovernanceControls';
import { GovernanceDialog } from '../components/GovernanceSurfaces';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { MetricLibraryWorkspace } from '../components/organisms/MetricLibraryWorkspace';
import { useMetricLibraryTemplates } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { MetricLibraryTemplateComparisonResponse, MetricLibraryTemplateResponse } from '../types';
import { withCreatedBy } from '../utils/currentActor';

type LibraryDialogMode = 'apply' | 'clone' | 'compare' | null;

const PROJECT_UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

const errorMessage = (error: unknown, fallback: string): string => (error instanceof Error ? error.message : fallback);

export const MetricLibraryPage: React.FC = () => {
  const queryClient = useQueryClient();
  const templatesQuery = useMetricLibraryTemplates();
  const templates = templatesQuery.data ?? [];
  const [selectedTemplateId, setSelectedTemplateId] = useState('');
  const [comparisonTemplateId, setComparisonTemplateId] = useState('');
  const [comparison, setComparison] = useState<MetricLibraryTemplateComparisonResponse | null>(null);
  const [dialogMode, setDialogMode] = useState<LibraryDialogMode>(null);
  const [dialogTemplate, setDialogTemplate] = useState<MetricLibraryTemplateResponse | null>(null);
  const [applyForm, setApplyForm] = useState({ modelName: '', projectId: '', publish: false });
  const [cloneName, setCloneName] = useState('');

  const selectedTemplate = templates.find((template) => template.id === selectedTemplateId) ?? templates[0] ?? null;
  const compareOptions = dialogTemplate ? templates.filter((template) => template.id !== dialogTemplate.id) : [];
  const trimmedProjectId = applyForm.projectId.trim();
  const isProjectIdValid = !trimmedProjectId || PROJECT_UUID_PATTERN.test(trimmedProjectId);

  useEffect(() => {
    if (!templates.length) {
      return;
    }
    if (!selectedTemplateId || !templates.some((template) => template.id === selectedTemplateId)) {
      setSelectedTemplateId(templates[0].id);
    }
  }, [selectedTemplateId, templates]);

  useEffect(() => {
    if (comparison && selectedTemplateId && comparison.leftTemplate.id !== selectedTemplateId) {
      setComparison(null);
    }
  }, [comparison, selectedTemplateId]);

  const closeDialog = () => {
    setDialogMode(null);
    setDialogTemplate(null);
  };

  const applyMutation = useMutation({
    mutationFn: (payload: { templateId: string; modelName: string; projectId?: string | null; publish: boolean }) =>
      agentOpsGovernanceApi.applyMetricLibraryTemplate(payload.templateId, withCreatedBy({
        modelName: payload.modelName,
        projectId: payload.projectId ?? null,
        publish: payload.publish,
      })),
    onSuccess: async () => {
      toast.success('Шаблон применен к проекту');
      closeDialog();
      await queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'evaluation-models'] });
    },
    onError: (error) => {
      toast.error(errorMessage(error, 'Не удалось применить шаблон'));
    },
  });

  const cloneMutation = useMutation({
    mutationFn: (payload: { templateId: string; name: string }) =>
      agentOpsGovernanceApi.cloneMetricLibraryTemplate(payload.templateId, withCreatedBy({
        name: payload.name,
      })),
    onSuccess: async (template) => {
      toast.success('Шаблон склонирован');
      closeDialog();
      setSelectedTemplateId(template.id);
      await queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'metric-library-templates'] });
    },
    onError: (error) => {
      toast.error(errorMessage(error, 'Не удалось клонировать шаблон'));
    },
  });

  const compareMutation = useMutation({
    mutationFn: (payload: { leftTemplateId: string; rightTemplateId: string }) =>
      agentOpsGovernanceApi.compareMetricLibraryTemplates(payload.leftTemplateId, payload.rightTemplateId),
    onSuccess: (result) => {
      setComparison(result);
      closeDialog();
      toast.success('Сравнение шаблонов готово');
    },
    onError: (error) => {
      toast.error(errorMessage(error, 'Не удалось сравнить шаблоны'));
    },
  });

  const isDialogBusy = applyMutation.isPending || cloneMutation.isPending || compareMutation.isPending;

  const openApplyDialog = (template: MetricLibraryTemplateResponse) => {
    setDialogTemplate(template);
    setApplyForm({ modelName: template.name, projectId: '', publish: false });
    setDialogMode('apply');
  };

  const openCloneDialog = (template: MetricLibraryTemplateResponse) => {
    setDialogTemplate(template);
    setCloneName(`${template.name} копия`);
    setDialogMode('clone');
  };

  const openCompareDialog = (template: MetricLibraryTemplateResponse) => {
    const defaultTemplateId =
      (comparisonTemplateId && comparisonTemplateId !== template.id ? comparisonTemplateId : '') ||
      templates.find((candidate) => candidate.id !== template.id)?.id ||
      '';
    if (!defaultTemplateId) {
      toast.error('Для сравнения нужен еще один шаблон');
      return;
    }
    setDialogTemplate(template);
    setComparisonTemplateId(defaultTemplateId);
    setDialogMode('compare');
  };

  const handleApplySubmit = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!dialogTemplate || !applyForm.modelName.trim() || !isProjectIdValid) {
      return;
    }
    applyMutation.mutate({
      templateId: dialogTemplate.id,
      modelName: applyForm.modelName.trim(),
      projectId: trimmedProjectId || null,
      publish: applyForm.publish,
    });
  };

  const handleCloneSubmit = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!dialogTemplate || !cloneName.trim()) {
      return;
    }
    cloneMutation.mutate({ templateId: dialogTemplate.id, name: cloneName.trim() });
  };

  const handleCompareSubmit = (event: React.FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!dialogTemplate || !comparisonTemplateId || comparisonTemplateId === dialogTemplate.id) {
      toast.error('Выберите другой шаблон для сравнения');
      return;
    }
    compareMutation.mutate({ leftTemplateId: dialogTemplate.id, rightTemplateId: comparisonTemplateId });
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Библиотека метрик"
      subtitle="Каталог готовых конфигураций оценки для корпоративных, безопасных и чувствительных к стоимости сценариев."
    >
      <MetricLibraryWorkspace
        templates={templates}
        selectedTemplate={selectedTemplate}
        isLoading={templatesQuery.isLoading}
        errorMessage={templatesQuery.error instanceof Error ? templatesQuery.error.message : null}
        isApplying={isDialogBusy}
        comparison={comparison}
        onSelectTemplate={(template) => setSelectedTemplateId(template.id)}
        onApplyTemplate={openApplyDialog}
        onCloneTemplate={openCloneDialog}
        onCompareTemplate={openCompareDialog}
      />

      {dialogMode === 'apply' && dialogTemplate ? (
        <GovernanceDialog
          open
          onOpenChange={(open) => !open && !isDialogBusy && closeDialog()}
          title="Применить шаблон"
          actions={(
            <>
              <Button appearance="secondary" onClick={closeDialog} disabled={isDialogBusy}>Отмена</Button>
              <Button appearance="primary" type="submit" form="metric-library-apply-form" disabled={isDialogBusy || !applyForm.modelName.trim() || !isProjectIdValid}>Применить</Button>
            </>
          )}
        >
          <form id="metric-library-apply-form" onSubmit={handleApplySubmit}>
            <p>{dialogTemplate.name}</p>
            <Field label="Название модели" required>
                <Input
                  value={applyForm.modelName}
                  onChange={(_, data) => setApplyForm((form) => ({ ...form, modelName: data.value }))}
                  autoFocus
                  required
                />
            </Field>
            <Field
              label="UUID проекта"
              validationState={isProjectIdValid ? 'none' : 'error'}
              validationMessage={isProjectIdValid ? undefined : 'Введите корректный UUID проекта'}
            >
                <Input
                  placeholder="Можно оставить пустым"
                  value={applyForm.projectId}
                  aria-invalid={!isProjectIdValid}
                  onChange={(_, data) => setApplyForm((form) => ({ ...form, projectId: data.value }))}
                />
            </Field>
            <Checkbox
              checked={applyForm.publish}
              onChange={(_, data) => setApplyForm((form) => ({ ...form, publish: data.checked === true }))}
              label="Опубликовать модель сразу после применения"
            />
          </form>
        </GovernanceDialog>
      ) : null}

      {dialogMode === 'clone' && dialogTemplate ? (
        <GovernanceDialog
          open
          onOpenChange={(open) => !open && !isDialogBusy && closeDialog()}
          title="Клонировать шаблон"
          actions={(
            <>
              <Button appearance="secondary" onClick={closeDialog} disabled={isDialogBusy}>Отмена</Button>
              <Button appearance="primary" type="submit" form="metric-library-clone-form" disabled={isDialogBusy || !cloneName.trim()}>Клонировать</Button>
            </>
          )}
        >
          <form id="metric-library-clone-form" onSubmit={handleCloneSubmit}>
            <p>{dialogTemplate.name}</p>
            <Field label="Название копии" required>
                <Input
                  value={cloneName}
                  onChange={(_, data) => setCloneName(data.value)}
                  autoFocus
                  required
                />
            </Field>
          </form>
        </GovernanceDialog>
      ) : null}

      {dialogMode === 'compare' && dialogTemplate ? (
        <GovernanceDialog
          open
          onOpenChange={(open) => !open && !isDialogBusy && closeDialog()}
          title="Сравнить шаблоны"
          actions={(
            <>
              <Button appearance="secondary" onClick={closeDialog} disabled={isDialogBusy}>Отмена</Button>
              <Button appearance="primary" type="submit" form="metric-library-compare-form" disabled={isDialogBusy || !comparisonTemplateId}>Сравнить</Button>
            </>
          )}
        >
          <form id="metric-library-compare-form" onSubmit={handleCompareSubmit}>
            <p>{dialogTemplate.name}</p>
            <Field label="Второй шаблон" required>
                <Select
                  value={comparisonTemplateId}
                  onChange={(_, data) => setComparisonTemplateId(data.value)}
                  autoFocus
                  required
                >
                  {compareOptions.map((template) => (
                    <option key={template.id} value={template.id}>
                      {template.name} v{template.version}
                    </option>
                  ))}
                </Select>
            </Field>
          </form>
        </GovernanceDialog>
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};
