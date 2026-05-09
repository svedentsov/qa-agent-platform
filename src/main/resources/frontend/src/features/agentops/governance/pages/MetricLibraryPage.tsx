import React, { useEffect, useState } from 'react';
import toast from 'react-hot-toast';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { X } from 'lucide-react';
import { agentOpsGovernanceApi } from '../api/agentOpsGovernanceApi';
import { MetricLibraryWorkspace } from '../components/organisms/MetricLibraryWorkspace';
import { useMetricLibraryTemplates } from '../hooks/useAgentOpsGovernanceQueries';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { MetricLibraryTemplateComparisonResponse, MetricLibraryTemplateResponse } from '../types';
import { withCreatedBy } from '../utils/currentActor';
import styles from '../styles/AgentOpsGovernance.module.css';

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
        <div className={styles.modalBackdrop} role="presentation" onMouseDown={(event) => event.target === event.currentTarget && closeDialog()}>
          <form className={styles.metricFormModal} onSubmit={handleApplySubmit}>
            <div className={styles.modalHeader}>
              <div>
                <h2>Применить шаблон</h2>
                <p>{dialogTemplate.name}</p>
              </div>
              <button type="button" className={styles.iconButton} onClick={closeDialog} aria-label="Закрыть окно" disabled={isDialogBusy}>
                <X size={16} />
              </button>
            </div>
            <div className={styles.metricFormGrid}>
              <label className={styles.formWide}>
                Название модели
                <input
                  className={styles.input}
                  value={applyForm.modelName}
                  onChange={(event) => setApplyForm((form) => ({ ...form, modelName: event.target.value }))}
                  autoFocus
                  required
                />
              </label>
              <label className={styles.formWide}>
                UUID проекта
                <input
                  className={`${styles.input} ${isProjectIdValid ? '' : styles.inputInvalid}`}
                  placeholder="Можно оставить пустым"
                  value={applyForm.projectId}
                  onChange={(event) => setApplyForm((form) => ({ ...form, projectId: event.target.value }))}
                />
                {!isProjectIdValid ? <span className={styles.fieldHintError}>Введите корректный UUID проекта</span> : null}
              </label>
              <label className={styles.checkboxLine}>
                <input
                  type="checkbox"
                  checked={applyForm.publish}
                  onChange={(event) => setApplyForm((form) => ({ ...form, publish: event.target.checked }))}
                />
                <span>Опубликовать модель сразу после применения</span>
              </label>
            </div>
            <div className={styles.modalFooter}>
              <button type="button" className={styles.secondaryButton} onClick={closeDialog} disabled={isDialogBusy}>
                Отмена
              </button>
              <button type="submit" className={styles.primaryButton} disabled={isDialogBusy || !applyForm.modelName.trim() || !isProjectIdValid}>
                Применить
              </button>
            </div>
          </form>
        </div>
      ) : null}

      {dialogMode === 'clone' && dialogTemplate ? (
        <div className={styles.modalBackdrop} role="presentation" onMouseDown={(event) => event.target === event.currentTarget && closeDialog()}>
          <form className={styles.metricFormModal} onSubmit={handleCloneSubmit}>
            <div className={styles.modalHeader}>
              <div>
                <h2>Клонировать шаблон</h2>
                <p>{dialogTemplate.name}</p>
              </div>
              <button type="button" className={styles.iconButton} onClick={closeDialog} aria-label="Закрыть окно" disabled={isDialogBusy}>
                <X size={16} />
              </button>
            </div>
            <div className={styles.metricFormGrid}>
              <label className={styles.formWide}>
                Название копии
                <input
                  className={styles.input}
                  value={cloneName}
                  onChange={(event) => setCloneName(event.target.value)}
                  autoFocus
                  required
                />
              </label>
            </div>
            <div className={styles.modalFooter}>
              <button type="button" className={styles.secondaryButton} onClick={closeDialog} disabled={isDialogBusy}>
                Отмена
              </button>
              <button type="submit" className={styles.primaryButton} disabled={isDialogBusy || !cloneName.trim()}>
                Клонировать
              </button>
            </div>
          </form>
        </div>
      ) : null}

      {dialogMode === 'compare' && dialogTemplate ? (
        <div className={styles.modalBackdrop} role="presentation" onMouseDown={(event) => event.target === event.currentTarget && closeDialog()}>
          <form className={styles.metricFormModal} onSubmit={handleCompareSubmit}>
            <div className={styles.modalHeader}>
              <div>
                <h2>Сравнить шаблоны</h2>
                <p>{dialogTemplate.name}</p>
              </div>
              <button type="button" className={styles.iconButton} onClick={closeDialog} aria-label="Закрыть окно" disabled={isDialogBusy}>
                <X size={16} />
              </button>
            </div>
            <div className={styles.metricFormGrid}>
              <label className={styles.formWide}>
                Второй шаблон
                <select
                  className={styles.select}
                  value={comparisonTemplateId}
                  onChange={(event) => setComparisonTemplateId(event.target.value)}
                  autoFocus
                  required
                >
                  {compareOptions.map((template) => (
                    <option key={template.id} value={template.id}>
                      {template.name} v{template.version}
                    </option>
                  ))}
                </select>
              </label>
            </div>
            <div className={styles.modalFooter}>
              <button type="button" className={styles.secondaryButton} onClick={closeDialog} disabled={isDialogBusy}>
                Отмена
              </button>
              <button type="submit" className={styles.primaryButton} disabled={isDialogBusy || !comparisonTemplateId}>
                Сравнить
              </button>
            </div>
          </form>
        </div>
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};
