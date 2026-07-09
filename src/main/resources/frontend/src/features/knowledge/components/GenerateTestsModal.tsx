import React, { useState, useEffect } from 'react';
import { FolderInput, Loader2, FileText, File, Link } from 'lucide-react';
import toast from 'react-hot-toast';
import { getUnifiedFileProjectId, UnifiedItem } from '../types';
import { TestCaseProject } from '../../tms/types';
import * as testCaseApi from '../../tms/api/testCaseApi';
import { api } from '../../../api';
import { useRouter } from '../../../hooks/useRouter';
import { 
  ModalOverlay, 
  Button, 
  Select, 
  Checkbox,
  FormGroup,
} from '../../../components';
import styles from './GenerateTestsModal.module.css';

interface GenerateTestsModalProps {
  isOpen: boolean;
  onClose: () => void;
  items: UnifiedItem[];
}

export const GenerateTestsModal: React.FC<GenerateTestsModalProps> = ({
  isOpen,
  onClose,
  items,
}) => {
  const { navigate } = useRouter();
  const [projects, setProjects] = useState<TestCaseProject[]>([]);
  const [selectedProjectId, setSelectedProjectId] = useState<string>('');
  const [isLoading, setIsLoading] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);
  
  const [linkFilesToProject, setLinkFilesToProject] = useState(true);

  // Загрузка списка проектов
  useEffect(() => {
    if (isOpen) {
      loadProjects();
      setLinkFilesToProject(true);
    }
  }, [isOpen]);

  const loadProjects = async () => {
    try {
      setIsLoading(true);
      const activeProjects = await testCaseApi.getActiveProjects();
      setProjects(activeProjects);
      if (activeProjects.length > 0) {
        setSelectedProjectId(activeProjects[0].id);
      }
    } catch (error) {
      console.error('Не удалось загрузить проекты:', error);
      toast.error('Не удалось загрузить список проектов');
    } finally {
      setIsLoading(false);
    }
  };

  const handleSubmit = async () => {
    const pageItems = items.filter(item => item.type === 'page');
    const fileItems = items.filter(item => item.type === 'file');

    if (pageItems.length === 0 && fileItems.length === 0) {
      toast.error('Выберите хотя бы один элемент для импорта');
      return;
    }

    if (!selectedProjectId) {
      toast.error('Выберите проект для импорта источников');
      return;
    }

    try {
      setIsSubmitting(true);

      // Обрабатываем страницы базы знаний
      if (pageItems.length > 0) {
        for (const item of pageItems) {
          try {
            await testCaseApi.importFromKnowledge({
              projectId: selectedProjectId,
              knowledgePageId: item.id,
              title: item.title,
              content: item.content,
            });
            
            toast.success(`Страница "${item.title}" импортирована как источник проекта`);
          } catch (error) {
            console.error(`Не удалось обработать страницу ${item.title}:`, error);
            toast.error(`Ошибка обработки страницы "${item.title}": ${error instanceof Error ? error.message : 'Неизвестная ошибка'}`);
          }
        }
      }

      // Обрабатываем файлы
      if (fileItems.length > 0) {
        for (const item of fileItems) {
          try {
            if (linkFilesToProject) {
              const currentProjectId = getUnifiedFileProjectId(item);
              
              if (currentProjectId !== selectedProjectId) {
                await api.linkFileToProject(item.id, selectedProjectId);
              }
            }
            
            toast.success(`Файл "${item.fileName || item.title}" привязан к источникам проекта`);
          } catch (error) {
            console.error(`Не удалось привязать файл ${item.title}:`, error);
            toast.error(`Ошибка привязки файла "${item.title}": ${error instanceof Error ? error.message : 'Неизвестная ошибка'}`);
          }
        }
      }

      onClose();

      if (selectedProjectId) {
        navigate(`/tms/projects/${selectedProjectId}`);
      }
    } catch (error) {
      console.error('Не удалось обработать элементы:', error);
      toast.error('Ошибка: ' + (error instanceof Error ? error.message : 'Неизвестная ошибка'));
    } finally {
      setIsSubmitting(false);
    }
  };

  const pageItems = items.filter(item => item.type === 'page');
  const fileItems = items.filter(item => item.type === 'file');
  const hasFiles = fileItems.length > 0;
  const hasItems = pageItems.length > 0 || fileItems.length > 0;
  const submitLabel = 'Импортировать источники';

  const projectOptions = projects.map(project => ({
    value: project.id,
    label: project.name,
  }));

  return (
    <ModalOverlay
      isOpen={isOpen}
      onClose={onClose}
      title="Импорт источников"
    >
      <div className={styles.body}>
        {/* Selected items info */}
        <div className={styles.selectedInfo}>
          <h4 className={styles.sectionTitle}>Выбрано элементов</h4>
          <div className={styles.statsRow}>
            {pageItems.length > 0 && (
              <span className={styles.statItem}>
                <FileText size={14} />
                {pageItems.length} {pageItems.length === 1 ? 'страница' : 'страниц'}
              </span>
            )}
            {fileItems.length > 0 && (
              <span className={styles.statItem}>
                <File size={14} />
                {fileItems.length} {fileItems.length === 1 ? 'файл' : 'файлов'}
              </span>
            )}
          </div>

          {hasItems && (
            <div className={styles.itemsList}>
              {pageItems.map(item => (
                <div key={item.id} className={styles.itemRow}>
                  <FileText size={14} />
                  <span className={styles.itemTitle}>{item.title}</span>
                  <span className={styles.itemType}>страница</span>
                </div>
              ))}
              {fileItems.map(item => (
                <div key={item.id} className={styles.itemRow}>
                  <File size={14} />
                  <span className={styles.itemTitle}>{item.fileName || item.title}</span>
                  <span className={styles.itemType}>файл</span>
                </div>
              ))}
            </div>
          )}
        </div>

        {/* Project selection */}
        <FormGroup label="Проект для тест-кейсов" required>
          {isLoading ? (
            <div className={styles.loadingState}>
              <Loader2 className="animate-spin" size={16} />
              <span>Загрузка проектов...</span>
            </div>
          ) : projects.length === 0 ? (
            <div className={styles.emptyState}>
              <p>Нет активных проектов</p>
              <button
                className={styles.linkButton}
                onClick={() => {
                  onClose();
                  navigate('/tms');
                }}
              >
                Создать проект
              </button>
            </div>
          ) : (
            <Select
              options={projectOptions}
              placeholder="Выберите проект..."
              value={selectedProjectId}
              onChange={(e) => setSelectedProjectId(e.target.value)}
              disabled={isSubmitting}
            />
          )}
        </FormGroup>

        {/* Link files to project option */}
        {hasFiles && selectedProjectId && (
          <FormGroup hint="Файлы будут отображаться в источниках проекта">
            <Checkbox
              checked={linkFilesToProject}
              onChange={(e) => setLinkFilesToProject(e.target.checked)}
              disabled={isSubmitting}
              icon={<Link size={14} />}
            >
              Привязать файлы к проекту
            </Checkbox>
          </FormGroup>
        )}

        {/* Info block */}
        <div className={styles.infoBlock}>
          <h4 className={styles.infoTitle}>Что будет сделано:</h4>
          <ul className={styles.infoList}>
            {pageItems.length > 0 && (
              <li>Страницы базы знаний импортированы как источники проекта</li>
            )}
            {hasFiles && (
              <li>Файлы привязаны к источникам выбранного проекта</li>
            )}
            {hasItems && (
              <li>Тест-кейсы создаются из списка тест-кейсов проекта или через агентный режим чата</li>
            )}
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
        <Button
          variant="primary"
          onClick={handleSubmit}
          disabled={isSubmitting || !hasItems || !selectedProjectId}
          loading={isSubmitting}
          icon={<FolderInput size={16} />}
        >
          {submitLabel}
        </Button>
      </div>
    </ModalOverlay>
  );
};
