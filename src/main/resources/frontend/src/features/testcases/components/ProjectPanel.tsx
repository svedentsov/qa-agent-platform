import React, { useState, useEffect } from 'react';
import { Loader2, Save } from 'lucide-react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as api from '../api/testCaseApi';
import { TestCaseProject } from '../types';
import styles from './ProjectPanel.module.css';

interface ProjectPanelProps {
  isOpen: boolean;
  onClose: () => void;
  mode: 'create' | 'edit';
  project?: TestCaseProject | null;
}

export const ProjectPanel: React.FC<ProjectPanelProps> = ({
  isOpen,
  onClose,
  mode,
  project,
}) => {
  const queryClient = useQueryClient();
  const [formData, setFormData] = useState({
    name: '',
    description: '',
    confluenceUrl: '',
    jiraProjectKey: '',
  });

  // Initialize form when panel opens or project changes
  useEffect(() => {
    if (isOpen) {
      if (mode === 'edit' && project) {
        setFormData({
          name: project.name || '',
          description: project.description || '',
          confluenceUrl: project.confluenceUrl || '',
          jiraProjectKey: project.jiraProjectKey || '',
        });
      } else {
        setFormData({
          name: '',
          description: '',
          confluenceUrl: '',
          jiraProjectKey: '',
        });
      }
    }
  }, [isOpen, mode, project]);

  // Create project mutation
  const createMutation = useMutation({
    mutationFn: api.createProject,
    onSuccess: () => {
      toast.success('Проект создан');
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
      onClose();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка: ${error.message}`);
    },
  });

  // Update project mutation
  const updateMutation = useMutation({
    mutationFn: ({ id, data }: { id: string; data: Parameters<typeof api.updateProject>[1] }) =>
      api.updateProject(id, data),
    onSuccess: () => {
      toast.success('Проект обновлен');
      queryClient.invalidateQueries({ queryKey: ['testCaseProjects'] });
      onClose();
    },
    onError: (error: Error) => {
      toast.error(`Ошибка: ${error.message}`);
    },
  });

  const handleChange = (field: string, value: string) => {
    setFormData((prev) => ({ ...prev, [field]: value }));
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();

    if (mode === 'create') {
      createMutation.mutate({
        name: formData.name,
        description: formData.description || undefined,
        confluenceUrl: formData.confluenceUrl || undefined,
        jiraProjectKey: formData.jiraProjectKey || undefined,
      });
    } else if (mode === 'edit' && project) {
      updateMutation.mutate({
        id: project.id,
        data: {
          name: formData.name,
          description: formData.description || undefined,
          confluenceUrl: formData.confluenceUrl || undefined,
          jiraProjectKey: formData.jiraProjectKey || undefined,
        },
      });
    }
  };

  const handleClose = () => {
    if (createMutation.isPending || updateMutation.isPending) return;
    onClose();
  };

  const isLoading = createMutation.isPending || updateMutation.isPending;
  const title = mode === 'edit' ? 'Редактирование проекта' : 'Новый проект';
  const submitLabel = mode === 'edit' ? 'Сохранить' : 'Создать';

  if (!isOpen) return null;

  return (
    <div className={styles.overlay} onClick={handleClose}>
      <div className={styles.modal} onClick={(e) => e.stopPropagation()}>
        <h2 className={styles.title}>{title}</h2>

        <form onSubmit={handleSubmit}>
          <div className={styles.field}>
            <label className={styles.label}>
              Название <span className={styles.required}>*</span>
            </label>
            <input
              type="text"
              className={styles.input}
              value={formData.name}
              onChange={(e) => handleChange('name', e.target.value)}
              placeholder="Например: API Gateway Testing"
              required
              autoFocus
            />
          </div>

          <div className={styles.field}>
            <label className={styles.label}>Описание</label>
            <textarea
              className={styles.textarea}
              value={formData.description}
              onChange={(e) => handleChange('description', e.target.value)}
              placeholder="Описание проекта..."
              rows={3}
            />
          </div>

          <div className={styles.field}>
            <label className={styles.label}>URL Confluence</label>
            <input
              type="url"
              className={styles.input}
              value={formData.confluenceUrl}
              onChange={(e) => handleChange('confluenceUrl', e.target.value)}
              placeholder="https://wiki.company.com/..."
            />
          </div>

          <div className={styles.field}>
            <label className={styles.label}>Jira Project Key</label>
            <input
              type="text"
              className={styles.input}
              value={formData.jiraProjectKey}
              onChange={(e) => handleChange('jiraProjectKey', e.target.value)}
              placeholder="Например: APIGW"
            />
          </div>
        </form>

        <div className={styles.footer}>
          <button
            type="button"
            className={styles.cancelButton}
            onClick={handleClose}
            disabled={isLoading}
          >
            Отмена
          </button>
          <button
            type="submit"
            className={styles.submitButton}
            onClick={handleSubmit}
            disabled={isLoading || !formData.name.trim()}
          >
            {isLoading ? (
              <>
                <Loader2 size={16} className="spin" />
                <span>Сохранение...</span>
              </>
            ) : (
              <>
                <Save size={16} />
                <span>{submitLabel}</span>
              </>
            )}
          </button>
        </div>
      </div>
    </div>
  );
};
