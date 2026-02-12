import React, { useState, useEffect } from 'react';
import { X, Loader2, Save, Plus, FolderKanban } from 'lucide-react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as api from '../api/testCaseApi';
import { ProjectResponse } from '../types';
import styles from './ProjectPanel.module.css';

interface ProjectPanelProps {
  isOpen: boolean;
  onClose: () => void;
  mode: 'create' | 'edit';
  project?: ProjectResponse | null;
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

  // Handle escape key - закрытие панели по Esc
  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape' && isOpen) {
        e.preventDefault();
        e.stopPropagation();
        onClose();
      }
    };
    document.addEventListener('keydown', handleKeyDown, true);
    return () => document.removeEventListener('keydown', handleKeyDown, true);
  }, [isOpen, onClose]);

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

  const handleReset = () => {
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
  };

  const isLoading = createMutation.isPending || updateMutation.isPending;
  const isEdit = mode === 'edit';
  const title = isEdit ? 'Редактировать проект' : 'Создать новый проект';
  const category = 'Тест-кейсы';
  const submitLabel = isEdit ? 'Сохранить' : 'Создать';

  return (
    <>
      <div
        className={`${styles.overlay} ${isOpen ? styles.visible : ''}`}
        onClick={onClose}
      />
      <div className={`${styles.panel} ${isOpen ? styles.open : ''}`}>
        <div className={styles.header}>
          <div className={styles.headerLeft}>
            <div className={styles.iconBox}>
              {isEdit ? <FolderKanban size={20} strokeWidth={1.5} /> : <Plus size={20} strokeWidth={1.5} />}
            </div>
            <div className={styles.titleRow}>
              <h3 className={styles.title}>{title}</h3>
              <span className={styles.category}>{category}</span>
            </div>
          </div>
          <button className={styles.closeButton} onClick={onClose}>
            <X size={20} />
          </button>
        </div>

        <div className={`${styles.body} customScrollbar`}>
          <form id="project-form" onSubmit={handleSubmit} className={styles.formContent}>
            <div className={styles.fieldGroup}>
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
              />
            </div>

            <div className={styles.fieldGroup}>
              <label className={styles.label}>Описание</label>
              <textarea
                className={styles.textarea}
                value={formData.description}
                onChange={(e) => handleChange('description', e.target.value)}
                placeholder="Описание проекта..."
                rows={4}
              />
            </div>

            <div className={styles.fieldGroup}>
              <label className={styles.label}>URL Confluence</label>
              <input
                type="url"
                className={styles.input}
                value={formData.confluenceUrl}
                onChange={(e) => handleChange('confluenceUrl', e.target.value)}
                placeholder="https://wiki.company.com/..."
              />
            </div>

            <div className={styles.fieldGroup}>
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
        </div>

        <div className={styles.footer}>
          <button
            type="button"
            className={styles.resetButton}
            onClick={handleReset}
            disabled={isLoading}
          >
            Сбросить
          </button>
          <button
            type="submit"
            form="project-form"
            className={styles.submitButton}
            disabled={isLoading || !formData.name.trim()}
          >
            {isLoading ? (
              <Loader2 className="animate-spin" size={18} />
            ) : (
              <Save size={18} />
            )}
            {submitLabel}
          </button>
        </div>
      </div>
    </>
  );
};
