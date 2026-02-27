import React, { useState, useEffect } from 'react';
import { FolderPlus, Loader2, Link, Unlink } from 'lucide-react';
import toast from 'react-hot-toast';
import { UnifiedItem } from '../types';
import { TestCaseProject } from '../../testcases/types';
import * as testCaseApi from '../../testcases/api/testCaseApi';
import { api } from '../../../api';
import { ModalOverlay, Button } from '../../../components';
import styles from './GenerateTestsModal.module.css';

interface LinkToProjectModalProps {
  isOpen: boolean;
  onClose: () => void;
  item: UnifiedItem | null;
  onLinked: () => void;
}

export const LinkToProjectModal: React.FC<LinkToProjectModalProps> = ({
  isOpen,
  onClose,
  item,
  onLinked
}) => {
  const [projects, setProjects] = useState<TestCaseProject[]>([]);
  const [selectedProjectId, setSelectedProjectId] = useState<string>('');
  const [isLoading, setIsLoading] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);

  // Загрузка списка проектов
  useEffect(() => {
    if (isOpen) {
      loadProjects();
    }
  }, [isOpen]);

  // Сброс выбранного проекта при открытии
  useEffect(() => {
    if (item && item.type === 'file') {
      const file = item.originalItem as any;
      setSelectedProjectId(file.projectId || '');
    }
  }, [item]);

  const loadProjects = async () => {
    try {
      setIsLoading(true);
      const activeProjects = await testCaseApi.getActiveProjects();
      setProjects(activeProjects);
    } catch (error) {
      console.error('Failed to load projects:', error);
      toast.error('Не удалось загрузить список проектов');
    } finally {
      setIsLoading(false);
    }
  };

  const handleSubmit = async () => {
    if (!item || item.type !== 'file') {
      toast.error('Можно привязывать только файлы');
      return;
    }

    try {
      setIsSubmitting(true);
      
      await api.linkFileToProject(item.id, selectedProjectId || null);
      
      toast.success(
        selectedProjectId 
          ? `Файл "${item.title}" привязан к проекту` 
          : `Привязка файла "${item.title}" удалена`
      );
      
      onLinked();
      onClose();
    } catch (error) {
      console.error('Failed to link file to project:', error);
      toast.error('Ошибка при привязке файла к проекту');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleUnlink = async () => {
    if (!item || item.type !== 'file') return;

    try {
      setIsSubmitting(true);
      
      await api.linkFileToProject(item.id, null);
      
      toast.success(`Привязка файла "${item.title}" удалена`);
      setSelectedProjectId('');
      
      onLinked();
      onClose();
    } catch (error) {
      console.error('Failed to unlink file:', error);
      toast.error('Ошибка при отвязке файла');
    } finally {
      setIsSubmitting(false);
    }
  };

  if (!item) return null;

  const file = item.originalItem as any;
  const currentProjectId = file?.projectId;

  return (
    <ModalOverlay
      isOpen={isOpen}
      onClose={onClose}
      title="Привязка файла к проекту"
    >
      <div className={styles.body}>
        {/* File info */}
        <div className={styles.selectedInfo}>
          <h4 className={styles.sectionTitle}>Выбранный файл</h4>
          <div className={styles.itemsList}>
            <div className={styles.itemRow}>
              <span className={styles.itemTitle}>{item.title}</span>
              {currentProjectId && (
                <span className={styles.itemType}>
                  Уже привязан к проекту
                </span>
              )}
            </div>
          </div>
        </div>

        {/* Project selection */}
        <div className={styles.fieldGroup}>
          <label className={styles.label}>
            Проект для тест-кейсов
          </label>
          {isLoading ? (
            <div className={styles.loadingState}>
              <Loader2 className="animate-spin" size={16} />
              <span>Загрузка проектов...</span>
            </div>
          ) : projects.length === 0 ? (
            <div className={styles.emptyState}>
              <p>Нет активных проектов</p>
            </div>
          ) : (
            <select
              className={styles.select}
              value={selectedProjectId}
              onChange={(e) => setSelectedProjectId(e.target.value)}
              disabled={isSubmitting}
            >
              <option value="">Без привязки к проекту</option>
              {projects.map(project => (
                <option key={project.id} value={project.id}>
                  {project.name}
                </option>
              ))}
            </select>
          )}
        </div>

        {/* Info block */}
        <div className={styles.infoBlock}>
          <h4 className={styles.infoTitle}>Что это дает:</h4>
          <ul className={styles.infoList}>
            <li>Файл будет отображаться в источниках проекта</li>
            <li>Упрощенная генерация тест-кейсов из файла</li>
            <li>Связь файла с тест-кейсами проекта</li>
          </ul>
        </div>
      </div>

      <div className={styles.footer}>
        <Button
          variant="secondary"
          onClick={onClose}
          disabled={isSubmitting}
        >
          Отмена
        </Button>
        {currentProjectId && (
          <Button
            variant="secondary"
            onClick={handleUnlink}
            disabled={isSubmitting}
            icon={isSubmitting ? <Loader2 size={16} className="animate-spin" /> : <Unlink size={16} />}
          >
            Отвязать
          </Button>
        )}
        <Button
          variant="primary"
          onClick={handleSubmit}
          disabled={isSubmitting || isLoading}
          icon={isSubmitting ? <Loader2 size={16} className="animate-spin" /> : <Link size={16} />}
        >
          {selectedProjectId ? 'Привязать' : 'Сохранить'}
        </Button>
      </div>
    </ModalOverlay>
  );
};